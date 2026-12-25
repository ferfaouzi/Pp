package tn.tunisoum.app.data

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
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

/**
 * Le code de l'application face au vrai serveur et à un vrai PostgreSQL, sur plusieurs « téléphones » séparés.
 * Un relais réseau coupe la connexion ou perd les réponses comme le ferait un mauvais réseau mobile.
 */
@RunWith(AndroidJUnit4::class)
class EndToEndTest {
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

    private object PlainBox : SecretBox { override fun seal(plain: ByteArray) = plain; override fun open(sealed: ByteArray) = sealed }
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

    companion object {
        private val dbUrl = System.getenv("TUNISOUM_TEST_APP_DB"); private lateinit var serverDb: Db; private lateinit var server: io.ktor.server.engine.EmbeddedServer<*, *>; private var port = 0
        private val clock = ShiftClock(); private val codes = ConcurrentHashMap<String, String>(); private val next = AtomicInteger(10); private val phones = mutableListOf<Phone>()
        private fun <T> ok(r: Outcome<T>): T = when (r) { is Outcome.Ok -> r.value; is Outcome.Failed -> throw AssertionError("échec : $r") }
        private fun failed(r: Outcome<*>) = (r as Outcome.Failed).code

        @BeforeClass @JvmStatic fun start() {
            Assume.assumeTrue("TUNISOUM_TEST_APP_DB absent : tests de bout en bout ignorés", dbUrl != null); check("test" in dbUrl!!.substringAfterLast('/'))
            val user = System.getenv("TUNISOUM_TEST_DB_USER") ?: "tunisoum"; val pass = System.getenv("TUNISOUM_TEST_DB_PASSWORD") ?: "test"
            DriverManager.getConnection(dbUrl, user, pass).use { it.createStatement().execute("DROP SCHEMA public CASCADE; CREATE SCHEMA public") }
            port = ServerSocket(0).use { it.localPort }; val config = Config(dbUrl, user, pass, "secret-de-test-secret-de-test-secret", port, "build/e2e-media", adminPhones = emptySet()); serverDb = Db(config); serverDb.migrate()
            server = server(config, serverDb, object : SmsSender { override suspend fun send(phone: String, text: String): Boolean { codes[phone] = Regex("\\d{6}").find(text)!!.value; return true } }, clock).start(wait = false)
        }
        @AfterClass @JvmStatic fun stop() { if (dbUrl != null) { server.stop(0, 500); serverDb.close() } }
    }
    @Before fun setUp() { WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext()) }
    @After fun tearDown() { clock.shift = 0; phones.forEach { it.close() }; phones.clear() }

    @Test fun listingWrittenOfflineReachesAnotherPhoneWithItsPhotos() = runBlocking {
        val a = Phone(); a.relay.net = Net.DOWN; val l = a.draft("Pompe Hydrafix").copy(media = listOf(a.photo(Color.RED), a.photo(Color.BLUE))); a.listings.publish(l)
        assertEquals(SyncOutcome.SIGN_IN_REQUIRED, a.engine.push()); a.relay.net = Net.UP; a.login(); a.relay.net = Net.DOWN
        assertEquals(SyncOutcome.RETRY, a.engine.push()); assertEquals(ListingStatus.QUEUED, a.listings.get(l.id)!!.status); a.relay.net = Net.UP; assertEquals(SyncOutcome.CONFIRMED, a.engine.push()); assertEquals(ListingStatus.SYNCED, a.listings.get(l.id)!!.status)

        val b = Phone(); val seen = b.find("hydrafix").single(); assertEquals(l.id, seen.id); assertEquals(2, seen.media.size); assertEquals("le numéro n'est pas public", "", seen.phone)
        assertTrue(URI(seen.media[0].thumb).toURL().readBytes().size > 500)
        b.relay.net = Net.DOWN; assertEquals(Outcome.OFFLINE, failed(b.listings.search(SearchFilter("hydrafix")))); assertEquals("hors connexion, l'annonce reste lisible", 1, b.listings.visible.first().size); b.relay.net = Net.UP

        assertEquals(Outcome.SIGNED_OUT, failed(b.listings.contact(l.id))); b.login(); assertEquals("+21620123456", ok(b.listings.contact(l.id)).phone)
        a.publish(a.listings.get(l.id)!!.copy(title = "Pompe Hydrafix révisée")); ok(b.listings.refresh(l.id)); assertEquals("Pompe Hydrafix révisée", b.listings.get(l.id)!!.title)
        b.listings.toggleFavorite(seen); a.listings.delete(a.listings.get(l.id)!!); assertEquals(SyncOutcome.CONFIRMED, a.engine.push()); assertEquals("not_found", failed(b.listings.refresh(l.id)))
        assertTrue(b.listings.visible.first().isEmpty()); assertEquals("un favori retiré reste visible dans les favoris", 1, b.listings.favoriteListings.first().size)
    }

    @Test fun lostAnswersNeverCreateDuplicates() = runBlocking {
        val a = Phone().login(); val b = Phone().login(); val l = a.draft("Tour Duplix").copy(media = listOf(a.photo(Color.GREEN))); a.listings.publish(l); a.relay.net = Net.LOSE_ANSWERS
        assertEquals(SyncOutcome.RETRY, a.engine.push()); assertEquals("sans réponse, rien n'est annoncé en ligne", ListingStatus.QUEUED, a.listings.get(l.id)!!.status); a.relay.net = Net.UP; assertEquals(SyncOutcome.CONFIRMED, a.engine.push()); b.find("duplix").single()
        val c = ok(b.chat.open(l.id)); b.chat.send(c, "un"); b.chat.send(c, "deux"); b.relay.net = Net.LOSE_ANSWERS; assertEquals(SyncOutcome.RETRY, b.engine.push()); b.relay.net = Net.UP; assertEquals(SyncOutcome.CONFIRMED, b.engine.push())
        ok(a.chat.pull()); assertEquals(listOf("un", "deux"), a.chat.messages(c).first().map { it.body })
        // Une suppression dont la réponse se perd aboutit aussi au nouvel essai.
        a.listings.delete(a.listings.get(l.id)!!); a.relay.net = Net.LOSE_ANSWERS; assertEquals(SyncOutcome.RETRY, a.engine.push()); a.relay.net = Net.UP; assertEquals(SyncOutcome.CONFIRMED, a.engine.push())
    }

    @Test fun twoPhonesNegotiateOrderAndReview() = runBlocking {
        val seller = Phone().login(name = "Vendeuse"); val buyer = Phone().login(name = "Acheteur"); val l = seller.publish(seller.draft("Groupe Négofort", 1_000_000)); val seen = buyer.find("négofort").single()
        ok(seller.engine.events(0)); val id = ok(buyer.trade.start(seen, 10, 750_000, "Livraison ?")); assertEquals("already_negotiating", failed(buyer.trade.start(seen, 10, 700_000, "")))
        assertEquals(listOf(EventType.NEGOTIATION), ok(seller.engine.events(0)).map { it.type }); val s = seller.trade.observe(id).first()!!; assertEquals(Party.SELLER, s.negotiation.iAm); assertEquals("Acheteur", s.peerName); assertTrue(s.remote)
        ok(seller.trade.counter(s, Party.SELLER, 10, 850_000, "")); assertEquals("not_your_turn", failed(seller.trade.accept(seller.trade.observe(id).first()!!, Party.SELLER)))
        ok(buyer.engine.events(0)); val b = buyer.trade.observe(id).first()!!; assertEquals(850_000L, b.negotiation.last.unitMillimes); buyer.relay.net = Net.DOWN; assertEquals(Outcome.OFFLINE, failed(buyer.trade.accept(b, Party.BUYER))); assertEquals("un accord hors connexion n'est pas prétendu", NegotiationStatus.COUNTERED, buyer.trade.observe(id).first()!!.negotiation.status)
        buyer.relay.net = Net.UP; ok(buyer.trade.accept(b, Party.BUYER)); val o = ok(buyer.trade.order(id, OrderRequest(true, "12 rue de Sfax"))); assertEquals(o, buyer.trade.observe(id).first()!!.orderId)
        ok(seller.engine.events(0)); assertEquals(8_500_000L, seller.trade.orders.first().single().totalMillimes); ok(seller.trade.act(o, OrderAction.CONFIRM, "")); seller.engine.pullAll(); assertEquals("le stock du vendeur suit", 10, seller.listings.get(l.id)!!.quantity)
        ok(seller.trade.act(o, OrderAction.SHIP, "")); ok(buyer.engine.events(0)); ok(buyer.trade.act(o, OrderAction.RECEIVE, "")); val done = buyer.trade.orders.first().single(); ok(buyer.trade.review(done, 5, "Parfait")); assertTrue(buyer.trade.orders.first().single().reviewed)
        assertEquals(5.0, ok(buyer.account.seller(seen.sellerId)).rating!!, 0.0); assertEquals("Parfait", ok(buyer.account.reviews(seen.sellerId)).single().comment)
    }

    @Test fun chatWorksOfflineInOrderAndCanBeBlocked() = runBlocking {
        val a = Phone().login(name = "Vendeur"); val b = Phone().login(name = "Client"); val l = a.publish(a.draft("Scie Discutix")); b.find("discutix"); val c = ok(b.chat.open(l.id)); ok(a.engine.events(0))
        b.relay.net = Net.DOWN; b.chat.send(c, "Bonjour"); b.chat.send(c, "", b.photo(Color.MAGENTA)); b.chat.send(c, "Toujours disponible ?"); assertEquals(SyncOutcome.RETRY, b.engine.push()); assertEquals(3, b.chat.messages(c).first().count { it.state == MessageState.PENDING })
        b.relay.net = Net.UP; assertEquals(SyncOutcome.CONFIRMED, b.engine.push()); assertTrue(b.chat.messages(c).first().all { it.state == MessageState.SENT })
        ok(a.engine.events(0)); val got = a.chat.messages(c).first(); assertEquals(listOf("Bonjour", "", "Toujours disponible ?"), got.map { it.body }); assertTrue(URI("${a.relay.url}/media/${got[1].mediaId}/m.jpg").toURL().readBytes().size > 500)
        assertEquals(3, a.chat.conversations.first().single().unread); a.chat.markRead(c); assertEquals(0, a.chat.conversations.first().single().unread)
        // Le vendeur répond pendant que le client écrit : rien ne se perd, l'ordre est celui du serveur.
        a.chat.send(c, "Oui"); a.engine.push(); b.chat.send(c, "Merci"); b.engine.push(); ok(b.chat.pullMessages(c)); assertEquals(listOf("Bonjour", "", "Toujours disponible ?", "Oui", "Merci"), b.chat.messages(c).first().map { it.body })
        ok(a.account.block(a.chat.conversations.first().single().peerId, true)); b.chat.send(c, "encore"); b.engine.push(); val last = b.chat.messages(c).first().last(); assertEquals(MessageState.FAILED, last.state); assertEquals("blocked_user", last.error)
    }

    @Test fun expiredSessionRenewsItselfAndARevokedOneAsksToSignIn() = runBlocking {
        val a = Phone().login(); val first = a.session.current!!.access; clock.shift = 2 * 3600_000L; ok(a.account.pull()); assertNotEquals(first, a.session.current!!.access)
        clock.shift = 4 * 3600_000L; val r = (1..6).map { thread { runBlocking { ok(a.trade.pullOrders()) } } }; r.forEach { it.join() }; assertNotNull(a.session.current)
        clock.shift = 5 * 3600_000L + 1; clock.shift = 6 * 3600_000L; a.relay.net = Net.DOWN; assertEquals(Outcome.OFFLINE, failed(a.account.pull())); assertNotNull("une coupure ne déconnecte pas", a.session.current); a.relay.net = Net.UP; ok(a.account.pull())
        val other = Phone().login(a.session.current!!.phone); ok(other.account.signOut(everywhere = true)); assertEquals(Outcome.SIGNED_OUT, failed(a.account.pull())); assertNull(a.session.current)
    }

    @Test fun newPhoneGetsTheListingsBackAndSignOutCleansUp() = runBlocking {
        val a = Phone().login(name = "Karim"); val number = a.session.current!!.phone; val l = a.publish(a.draft("Four Restaurix").copy(media = listOf(a.photo(Color.CYAN)))); val draft = a.draft("Brouillon gardé"); a.listings.saveDraft(draft)
        val c = Phone().login(number); c.engine.pullAll(); val back = c.listings.get(l.id)!!; assertTrue(back.isMine); assertEquals(ListingStatus.SYNCED, back.status); assertTrue(back.media.single().hd.startsWith("http")); assertEquals("Karim", c.settings.current().profile.name)
        c.publish(back.copy(title = "Four Restaurix modifié")); a.engine.pullAll(); a.listings.get(l.id)!!.let { assertEquals("Four Restaurix modifié", it.title); assertEquals(1, it.media.size) }
        ok(a.account.signOut(false)); assertNull("l'annonce en ligne quitte ce téléphone", a.listings.get(l.id)); assertNotNull("le brouillon reste", a.listings.get(draft.id)); assertEquals(1, Phone().find("restaurix").size)
    }

    @Test fun anotherPersonNeverPublishesTheFirstOnesListings() = runBlocking {
        val a = Phone().login(); a.relay.net = Net.DOWN; val l = a.draft("Vélo Autruix"); a.listings.publish(l); a.engine.push(); ok(a.account.signOut(false)); a.relay.net = Net.UP
        a.login(); assertEquals(SyncOutcome.CONFIRMED, a.engine.push()); assertEquals(ListingStatus.DRAFT, a.listings.get(l.id)!!.status); assertTrue(Phone().find("autruix").isEmpty())
    }

    @Test fun nothingIsMissedAroundTheFirstReadingOrACut() = runBlocking {
        val a = Phone().login(); val b = Phone().login(); val l = a.publish(a.draft("Banc Curseurix")); b.find("curseurix"); val c = ok(b.chat.open(l.id)); b.chat.send(c, "avant"); b.engine.push()
        a.relay.net = Net.DOWN; assertEquals(Outcome.OFFLINE, failed(a.engine.events(0))); a.relay.net = Net.UP
        ok(a.engine.events(0)); assertEquals(listOf("avant"), a.chat.messages(c).first().map { it.body })
        b.chat.send(c, "pendant"); b.engine.push(); a.relay.net = Net.LOSE_ANSWERS; assertEquals(Outcome.OFFLINE, failed(a.engine.events(0))); a.relay.net = Net.UP
        assertEquals(listOf(EventType.MESSAGE), ok(a.engine.events(0)).map { it.type }); assertEquals(listOf("avant", "pendant"), a.chat.messages(c).first().map { it.body })
    }

    @Test fun suspiciousListingTellsItsAuthorWhy() = runBlocking { val a = Phone().login(); val l = a.publish(a.draft("Téléphone neuf scellé").copy(description = "Paiement à l'avance par Western Union")); assertEquals(ListingStatus.REVIEW, l.status); assertEquals("ADVANCE_PAYMENT", l.statusNote); assertTrue(Phone().find("scellé").isEmpty()) }

    @Test fun exportAndErasureWork() = runBlocking { val a = Phone().login(name = "Nom à effacer"); val l = a.publish(a.draft("Chaise Effacix")); val f = ok(a.account.export()).readText(); assertTrue("Nom à effacer" in f && "Chaise Effacix" in f)
        ok(a.account.deleteAccount()); assertNull(a.session.current); assertNull(a.listings.get(l.id)); assertEquals("", a.settings.current().profile.name); assertTrue(Phone().find("effacix").isEmpty()) }
}
