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
import tn.tunisoum.app.data.TestServer.ok
import tn.tunisoum.app.data.TestServer.phones
import tn.tunisoum.app.data.TestServer.port
import tn.tunisoum.app.data.TestServer.key
import tn.tunisoum.domain.*
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.sql.DriverManager
import java.time.Clock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/** Un vrai Supabase local (`supabase start`) : base, comptes, stockage et temps réel. Jamais la base en ligne : ces essais effacent tous les comptes. */
object TestServer {
    private lateinit var db: java.sql.Connection
    val key: String? = System.getenv("TUNISOUM_TEST_SUPABASE_KEY"); val port = (System.getenv("TUNISOUM_TEST_SUPABASE_PORT") ?: "54321").toInt(); val phones = mutableListOf<Phone>()
    fun <T> ok(r: Outcome<T>): T = when (r) { is Outcome.Ok -> r.value; is Outcome.Failed -> throw AssertionError("échec : $r") }
    fun failed(r: Outcome<*>) = (r as Outcome.Failed).code
    fun sql(q: String) { db.createStatement().use { it.execute(q) } }

    fun start() {
        Assume.assumeTrue("TUNISOUM_TEST_SUPABASE_KEY absent : tests de bout en bout ignorés", key != null)
        // Une seule classe de tests à la fois sur cette base, même si Gradle en lance plusieurs en parallèle.
        db = DriverManager.getConnection("jdbc:postgresql://127.0.0.1:${System.getenv("TUNISOUM_TEST_SUPABASE_DB_PORT") ?: "54322"}/postgres", "postgres", "postgres")
        sql("SELECT pg_advisory_lock(2027)"); sql("DELETE FROM auth.users")
    }
    fun stop() { if (key != null) db.close() }
    fun reset() { phones.forEach { it.close() }; phones.clear() }
    /** Dernier code de récupération reçu par cette adresse, lu dans la boîte d'essai. */
    fun mailCode(email: String): String { repeat(40) {
        val list = java.net.URI("http://127.0.0.1:54324/api/v1/search?query=to:$email").toURL().readText(); val id = Regex("\"ID\":\"([^\"]+)\"").find(list)?.groupValues?.get(1)
        if (id != null) return Regex("\\b\\d{6}\\b").find(java.net.URI("http://127.0.0.1:54324/view/$id.txt").toURL().readText())!!.value
        Thread.sleep(250) }; throw AssertionError("aucun e-mail pour $email") }
}

enum class Net { UP, DOWN, LOSE_ANSWERS }

class Relay(private val target: Int) {
    private val socket = ServerSocket(0); val url = "http://127.0.0.1:${socket.localPort}"; private val open = ConcurrentHashMap.newKeySet<Socket>()
    @Volatile var net = Net.UP; set(v) { field = v; if (v != Net.UP) open.forEach { it.close() } }
    init { thread(isDaemon = true) { while (true) { val c = try { socket.accept() } catch (e: IOException) { return@thread }; if (net == Net.DOWN) { c.close(); continue }
        val s = Socket("127.0.0.1", target); open += c; pump(c, s) { true }; pump(s, c) { net == Net.UP } } } }
    private fun pump(a: Socket, b: Socket, pass: () -> Boolean) = thread(isDaemon = true) { try { val buf = ByteArray(65536); while (true) { val n = a.getInputStream().read(buf); if (n < 0) break; if (!pass()) { a.close(); b.close(); break }; b.getOutputStream().write(buf, 0, n); b.getOutputStream().flush() } } catch (e: IOException) { } finally { runCatching { a.close() }; runCatching { b.close() }; open -= a } }
    fun close() = socket.close()
}

const val PASSWORD = "Essai12345"
object PlainBox : SecretBox { override fun seal(plain: ByteArray) = plain; override fun open(sealed: ByteArray) = sealed }
/** Un téléphone : ses fichiers, sa base, son compte, sa connexion. */
class Phone {
    private val app: Context = ApplicationProvider.getApplicationContext()
    private val root = File(app.cacheDir, "phone-${UUID.randomUUID()}").apply { mkdirs() }
    val ctx = object : ContextWrapper(app) { override fun getApplicationContext(): Context = this; private fun d(n: String) = File(root, n).apply { mkdirs() }; override fun getFilesDir() = d("files"); override fun getNoBackupFilesDir() = d("nobackup"); override fun getCacheDir() = d("cache") }
    val relay = Relay(port); val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build(); val settings = SettingsRepository(ctx).also { runBlocking { it.setTestServer(relay.url, key!!); it.setShowDemo(false) } }
    val session = SessionStore(ctx, PlainBox); val backend = Backend(session, settings); private val scheduler = SyncScheduler(app); val media = MediaRepository(ctx); private val clock = Clock.systemUTC(); val catalog = CatalogRepository(ctx, backend, settings)
    val listings = ListingRepository(db.listings(), db.sync(), settings, media, clock, scheduler, backend); val trade = TradeRepository(db.trade(), clock, backend); val chat = ChatRepository(db.chat(), backend, media, clock, scheduler)
    val account = AccountRepository(ctx, backend, session, settings, db.listings(), db.sync(), db.trade(), db.chat(), scheduler); val engine = SyncEngine(db.sync(), db.listings(), backend, chat, trade, account, settings, media, catalog)
    init { phones += this }

    /** Sans adresse : un compte neuf. Avec : un autre appareil du même compte. */
    suspend fun login(email: String? = null, name: String = "Personne") = also { TestServer.sql("DELETE FROM app.rate_limits"); ok(if (email == null) account.signUp("t-${UUID.randomUUID()}@example.test", PASSWORD, name) else account.signIn(email, PASSWORD)) }
    val email get() = session.current!!.email
    suspend fun photo(color: Int): MediaItem { val f = File(root, "src-$color.png"); val b = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888); Canvas(b).apply { drawColor(color); drawCircle(200f + (color and 255), 300f, 150f, android.graphics.Paint().apply { this.color = Color.WHITE }) }; f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; return (media.importPhoto(Uri.fromFile(f), emptyList()) as ImportResult.Added).item }
    fun draft(title: String, price: Long = 500_000) = listings.newDraft().copy(title = title, categoryId = "electricity", subcategoryId = "motors", priceMillimes = price, quantity = 20, governorate = "sfax", sellerName = "Atelier", phone = "20123456", showPhone = true, condition = Condition.GOOD)
    suspend fun publish(l: Listing): Listing { assertEquals(emptyList<ListingIssue>(), listings.publish(l)); assertEquals(SyncOutcome.CONFIRMED, engine.push()); assertEquals(emptyMap<String, String>(), listings.refused.first()); return listings.get(l.id)!! }
    suspend fun find(q: String): List<Listing> { ok(listings.search(SearchFilter(q))); return listings.visible.first().filter { !it.isMine && it.title.contains(q, true) } }
    /** Lit une image comme le fait l'écran, avec le compte de ce téléphone : code HTTP et taille. */
    fun image(url: String): Pair<Int, Int> = backend.images.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { it.code to it.body!!.bytes().size }
    fun close() { db.close(); relay.close() }
}
