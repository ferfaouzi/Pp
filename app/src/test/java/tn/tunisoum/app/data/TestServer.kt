package tn.tunisoum.app.data

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assume
import org.junit.Assert.assertEquals
import tn.tunisoum.app.data.TestServer.codes
import tn.tunisoum.app.data.TestServer.next
import tn.tunisoum.app.data.TestServer.ok
import tn.tunisoum.app.data.TestServer.phones
import tn.tunisoum.app.data.TestServer.port
import tn.tunisoum.app.data.TestServer.serverDb
import tn.tunisoum.domain.*
import tn.tunisoum.server.*
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Le vrai serveur sur un vrai PostgreSQL. Les SMS sont lus ici au lieu de partir. */
object TestServer {
    private lateinit var lock: java.sql.Connection
    val dbUrl = System.getenv("TUNISOUM_TEST_APP_DB"); lateinit var serverDb: Db; lateinit var server: io.ktor.server.engine.EmbeddedServer<*, *>; var port = 0
    val clock = ShiftClock(); val codes = ConcurrentHashMap<String, String>(); val next = AtomicInteger(10); val phones = mutableListOf<Phone>()
    fun <T> ok(r: Outcome<T>): T = when (r) { is Outcome.Ok -> r.value; is Outcome.Failed -> throw AssertionError("échec : $r") }
    fun failed(r: Outcome<*>) = (r as Outcome.Failed).code

    fun start() {
        Assume.assumeTrue("TUNISOUM_TEST_APP_DB absent : tests de bout en bout ignorés", dbUrl != null); check("test" in dbUrl!!.substringAfterLast('/'))
        val user = System.getenv("TUNISOUM_TEST_DB_USER") ?: "tunisoum"; val pass = System.getenv("TUNISOUM_TEST_DB_PASSWORD") ?: "test"
        // Une seule classe de tests à la fois sur cette base, même si Gradle en lance plusieurs en parallèle.
        lock = DriverManager.getConnection(dbUrl, user, pass).apply { createStatement().execute("SELECT pg_advisory_lock(2027)"); createStatement().execute("DROP SCHEMA public CASCADE; CREATE SCHEMA public") }
        port = ServerSocket(0).use { it.localPort }; val config = Config(dbUrl, user, pass, "secret-de-test-secret-de-test-secret", port, "build/e2e-media", adminPhones = emptySet()); serverDb = Db(config); serverDb.migrate()
        server = server(config, serverDb, object : SmsSender { override suspend fun send(phone: String, text: String): Boolean { codes[phone] = Regex("\\d{6}").find(text)!!.value; return true } }, clock).start(wait = false)
    }
    fun stop() { if (dbUrl != null) { server.stop(0, 500); serverDb.close(); lock.close() } }
    fun reset() { clock.shift = 0; phones.forEach { it.close() }; phones.clear() }
}

class ShiftClock(@Volatile var shift: Long = 0) : Clock() { override fun getZone(): ZoneId = ZoneId.of("UTC"); override fun withZone(z: ZoneId) = this; override fun instant(): Instant = Instant.now().plusMillis(shift) }
enum class Net { UP, DOWN, LOSE_ANSWERS }

class Relay(private val target: Int) {
    private val socket = ServerSocket(0); val url = "http://127.0.0.1:${socket.localPort}"; private val open = ConcurrentHashMap.newKeySet<Socket>()
    @Volatile var net = Net.UP; set(v) { field = v; if (v != Net.UP) open.forEach { it.close() } }
    init { thread(isDaemon = true) { while (true) { val c = try { socket.accept() } catch (e: IOException) { return@thread }; if (net == Net.DOWN) { c.close(); continue }
        val s = Socket("127.0.0.1", target); open += c; pump(c, s) { true }; pump(s, c) { net == Net.UP } } } }
    private fun pump(a: Socket, b: Socket, pass: () -> Boolean) = thread(isDaemon = true) { try { val buf = ByteArray(65536); while (true) { val n = a.getInputStream().read(buf); if (n < 0) break; if (!pass()) { a.close(); b.close(); break }; b.getOutputStream().write(buf, 0, n); b.getOutputStream().flush() } } catch (e: IOException) { } finally { runCatching { a.close() }; runCatching { b.close() }; open -= a } }
    fun close() = socket.close()
}

object PlainBox : SecretBox { override fun seal(plain: ByteArray) = plain; override fun open(sealed: ByteArray) = sealed }
/** Un téléphone : ses fichiers, sa base, son compte, sa connexion. */
class Phone {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val root = File(app.cacheDir, "phone-${UUID.randomUUID()}").apply { mkdirs() }
    val ctx = object : ContextWrapper(app) { override fun getApplicationContext(): Context = this; private fun d(n: String) = File(root, n).apply { mkdirs() }; override fun getFilesDir() = d("files"); override fun getNoBackupFilesDir() = d("nobackup"); override fun getCacheDir() = d("cache") }
    val relay = Relay(port); val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build(); val settings = SettingsRepository(ctx).also { runBlocking { it.setTestServer(relay.url); it.setShowDemo(false) } }
    val session = SessionStore(ctx, PlainBox); val backend = Backend(session, settings); private val scheduler = SyncScheduler(app); val media = MediaRepository(ctx); private val clock = Clock.systemUTC()
    val listings = ListingRepository(db.listings(), db.sync(), settings, media, clock, scheduler, backend); val trade = TradeRepository(db.trade(), clock, backend); val chat = ChatRepository(db.chat(), backend, media, clock, scheduler)
    val account = AccountRepository(ctx, backend, session, settings, db.listings(), db.sync(), db.trade(), db.chat(), scheduler); val engine = SyncEngine(db.sync(), db.listings(), backend, chat, trade, account, settings)
    init { phones += this }

    suspend fun login(number: String = "+216225%05d".format(next.incrementAndGet()), name: String = "Personne") = also { serverDb.tx { exec("DELETE FROM rate_limits") }; ok(account.requestCode(number)); ok(account.verify(number, codes[number]!!)); if (settings.current().profile.displayName.isBlank()) ok(account.save(settings.current().profile.copy(name = name, phone = number))) }
    suspend fun photo(color: Int): MediaItem { val f = File(root, "src-$color.png"); val b = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888); Canvas(b).apply { drawColor(color); drawCircle(200f + (color and 255), 300f, 150f, android.graphics.Paint().apply { this.color = Color.WHITE }) }; f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; return (media.importPhoto(Uri.fromFile(f), emptyList()) as ImportResult.Added).item }
    fun draft(title: String, price: Long = 500_000) = listings.newDraft().copy(title = title, categoryId = "electricity", subcategoryId = "motors", priceMillimes = price, quantity = 20, governorate = "sfax", sellerName = "Atelier", phone = "20123456", condition = Condition.GOOD)
    suspend fun publish(l: Listing): Listing { assertEquals(emptyList<ListingIssue>(), listings.publish(l)); assertEquals(SyncOutcome.CONFIRMED, engine.push()); assertEquals(emptyMap<String, String>(), listings.refused.first()); return listings.get(l.id)!! }
    suspend fun find(q: String): List<Listing> { ok(listings.search(SearchFilter(q))); return listings.visible.first().filter { !it.isMine && it.title.contains(q, true) } }
    fun close() { db.close(); relay.close() }
}
