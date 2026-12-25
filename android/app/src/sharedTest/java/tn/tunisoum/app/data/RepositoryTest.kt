package tn.tunisoum.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import tn.tunisoum.domain.*
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class RepositoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val clock = Clock.fixed(Instant.parse("2026-12-24T12:00:00Z"), ZoneOffset.UTC)
    private lateinit var db: AppDatabase; private lateinit var settings: SettingsRepository; private lateinit var repo: ListingRepository
    private lateinit var session: SessionStore; private lateinit var backend: Backend; private lateinit var engine: SyncEngine; private lateinit var trade: TradeRepository
    private val server = MockWebServer()
    /** Le coffre Android Keystore n'existe pas dans Robolectric ; il est vérifié à part sur un appareil. */
    private object PlainBox : SecretBox { override fun seal(plain: ByteArray) = plain.reversedArray(); override fun open(sealed: ByteArray) = sealed.reversedArray() }
    /** DataStore refuse deux instances sur le même fichier : sur un vrai appareil, les tests partagent le processus. */
    private companion object { var shared: SettingsRepository? = null }

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        settings = shared ?: SettingsRepository(context).also { shared = it }
        runBlocking { settings.setShowDemo(true); settings.setTestServer("", "") }
        val scheduler = SyncScheduler(context); val media = MediaRepository(context)
        session = SessionStore(context, PlainBox).also { it.clear() }; backend = Backend(session, settings); trade = TradeRepository(db.trade(), clock, backend)
        repo = ListingRepository(db.listings(), db.sync(), settings, media, clock, scheduler, backend)
        val chat = ChatRepository(db.chat(), backend, media, clock, scheduler)
        engine = SyncEngine(db.sync(), db.listings(), backend, chat, trade, AccountRepository(context, backend, session, settings, db.listings(), db.sync(), db.trade(), db.chat(), scheduler), settings, media, CatalogRepository(context, backend, settings))
        server.start()
    }
    @After fun tearDown() { db.close(); server.shutdown() }

    private fun valid() = repo.newDraft().copy(title = "Moteur électrique 2,2 kW", categoryId = "electricity", priceMillimes = 500_000, governorate = "sfax", sellerName = "Test", phone = "20 123 456",
        brand = "Nova", model = "M1", condition = Condition.GOOD, saleMode = SaleMode.BOTH, tiers = listOf(PriceTier(10, 450_000)), attributes = mapOf("power" to "2,2 kW"))
    private fun runSync() = runBlocking {
        TestListenableWorkerBuilder<SyncWorker>(context).setWorkerFactory(object : WorkerFactory() {
            override fun createWorker(c: Context, name: String, p: WorkerParameters): ListenableWorker = SyncWorker(c, p, engine, backend)
        }).build().doWork()
    }
    private suspend fun connect(signedIn: Boolean = true) { server.dispatcher = dispatcher; val url = server.url("/").toString().trimEnd('/'); settings.setTestServer(url, "sb_publishable_essai"); if (signedIn) session.save(Session(url, "me", "moi@example.test", "jeton", "renouveler", Long.MAX_VALUE)) }
    /** Réponses aux écritures, dans l'ordre. Les lectures répondent toujours : aucun événement, rien à lire. */
    private val answers = java.util.concurrent.LinkedBlockingQueue<MockResponse>(); private val writes = java.util.concurrent.LinkedBlockingQueue<okhttp3.mockwebserver.RecordedRequest>()
    private fun answer(code: Int, body: String = "") { answers += MockResponse().setResponseCode(code).setBody(body) }
    private fun nextWrite() = checkNotNull(writes.poll()) { "aucun envoi" }
    private val dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
        override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
            if (request.method == "GET") return if (request.path!!.startsWith("/rest/v1/rpc/events")) MockResponse().setBody("""{"events":[],"last":0}""") else MockResponse().setResponseCode(404)
            writes += request; return answers.poll() ?: MockResponse().setResponseCode(500)
        }
    }
    private fun accepted(l: Listing, moderation: Moderation = Moderation.APPROVED, note: String = "") = AppModule.json.encodeToString(RemoteListing(ListingPayload.of(l, 1, emptyList()), "me", false, moderation, note, createdAt = 1, updatedAt = 1))

    @Test fun draftSurvivesAndIsNotVisibleToBuyers() = runBlocking {
        val d = valid().copy(wizardStep = 4); repo.saveDraft(d)
        assertEquals(d.copy(updatedAt = clock.millis()), repo.get(d.id)); assertTrue(repo.visible.first().isEmpty()); assertEquals(1, repo.mine.first().size)
    }

    @Test fun incompleteListingIsNotPublished() = runBlocking {
        val issues = repo.publish(valid().copy(title = "", phone = "12"))
        assertEquals(listOf(ListingIssue.TITLE_TOO_SHORT, ListingIssue.PHONE_INVALID), issues); assertEquals(0, repo.pendingSync.first())
    }

    @Test fun withoutServerTheListingStaysQueued() = runBlocking {
        val l = valid(); assertTrue(repo.publish(l).isEmpty())
        assertEquals(ListenableWorker.Result.success(), runSync())
        val saved = repo.get(l.id)!!
        assertEquals(ListingStatus.QUEUED, saved.status); assertEquals("+21620123456", saved.phone); assertEquals(1, repo.pendingSync.first())
    }

    @Test fun withoutAccountNothingIsSent() = runBlocking {
        connect(signedIn = false); val l = valid(); repo.publish(l); assertEquals(ListenableWorker.Result.success(), runSync())
        assertEquals(0, server.requestCount); assertEquals(ListingStatus.QUEUED, repo.get(l.id)!!.status); assertEquals(1, repo.pendingSync.first())
    }

    @Test fun serverConfirmationMarksItOnline() = runBlocking {
        connect(); val l = valid(); repo.publish(l); answer(200, accepted(l))
        assertEquals(ListenableWorker.Result.success(), runSync()); assertEquals(ListingStatus.SYNCED, repo.get(l.id)!!.status); assertEquals(0, repo.pendingSync.first())
        val r = nextWrite(); assertEquals("/rest/v1/rpc/publish_listing", r.path); assertEquals("Bearer jeton", r.getHeader("Authorization")); assertEquals("sb_publishable_essai", r.getHeader("apikey")); assertTrue(l.id in r.body.readUtf8())
    }

    @Test fun listingUnderReviewIsNotCalledOnline() = runBlocking { connect(); val l = valid(); repo.publish(l); answer(200, accepted(l, Moderation.PENDING, "ADVANCE_PAYMENT")); runSync()
        repo.get(l.id)!!.let { assertEquals(ListingStatus.REVIEW, it.status); assertEquals("ADVANCE_PAYMENT", it.statusNote); assertFalse(it.isPublic) } }

    @Test fun serverErrorIsRetriedNeverConfirmed() = runBlocking {
        connect(); val l = valid(); repo.publish(l); answer(503)
        assertEquals(ListenableWorker.Result.retry(), runSync())
        assertEquals(ListingStatus.QUEUED, repo.get(l.id)!!.status); assertEquals(1, db.sync().pending().single().attempts)
    }

    @Test fun conflictIsARefusalTheUserSeesAndCanRetry() = runBlocking {
        connect(); val l = valid(); repo.publish(l); answer(409, """{"code":"PT409","message":"not_allowed","details":null,"hint":null}"""); runSync()
        assertEquals(ListingStatus.QUEUED, repo.get(l.id)!!.status); assertEquals(mapOf(l.id to "not_allowed"), repo.refused.first()); assertEquals(0, repo.pendingSync.first())
        runSync(); assertEquals("une annonce refusée n'est pas renvoyée en boucle", 1, writes.size)
        repo.retry(l.id); assertEquals(1, repo.pendingSync.first()); answer(200, accepted(l)); runSync(); assertEquals(ListingStatus.SYNCED, repo.get(l.id)!!.status); assertTrue(repo.refused.first().isEmpty())
    }

    @Test fun pauseAndDeletionAreToldToTheServer() = runBlocking {
        connect(); val l = valid(); repo.publish(l); answer(200, accepted(l)); runSync(); nextWrite()
        repo.setPaused(repo.get(l.id)!!, true); answer(204); runSync(); nextWrite().let { assertEquals("/rest/v1/rpc/pause_listing", it.path); assertTrue(it.body.readUtf8().contains("true")) }
        repo.delete(repo.get(l.id)!!); answer(503); assertEquals(ListenableWorker.Result.retry(), runSync()); nextWrite()
        answer(200, "[]"); runSync(); nextWrite().let { assertEquals("/rest/v1/rpc/delete_listing", it.path); assertTrue(l.id in it.body.readUtf8()) }; assertEquals(0, repo.pendingSync.first())
    }

    @Test fun neverSentListingIsDeletedWithoutCallingTheServer() = runBlocking { connect(); val l = valid(); repo.publish(l); repo.delete(repo.get(l.id)!!); assertEquals(0, repo.pendingSync.first()) }

    @Test fun resumingAnIncompleteListingSaysWhy() = runBlocking { val l = valid(); repo.publish(l); val p = repo.get(l.id)!!; repo.setPaused(p, true); assertEquals(listOf(ListingIssue.NAME_MISSING), repo.setPaused(p.copy(sellerName = "", status = ListingStatus.PAUSED), false)); assertEquals(ListingStatus.PAUSED, repo.get(l.id)!!.status) }

    @Test fun editingAPublishedListingIsKeptApartUntilConfirmed() = runBlocking {
        val l = valid(); repo.publish(l); val live = repo.get(l.id)!!; repo.saveEdit(live.copy(title = "Titre en cours de modification"))
        assertEquals(l.title, repo.get(l.id)!!.title); assertEquals("Titre en cours de modification", repo.edit(l.id)!!.title)
        repo.publish(repo.edit(l.id)!!); assertEquals("Titre en cours de modification", repo.get(l.id)!!.title); assertNull(repo.edit(l.id))
        repo.saveEdit(live); repo.discardEdit(l.id); assertNull(repo.edit(l.id))
    }

    @Test fun session_isRestoredAndUnreadableFileMeansSignedOut() { val s = Session("https://a.tn", "u", "+216", "a", "r", 1); session.save(s); assertEquals(s, SessionStore(context, PlainBox).current)
        java.io.File(context.noBackupFilesDir, "session").writeText("abîmé"); assertNull(SessionStore(context, PlainBox).current); session.clear(); assertNull(SessionStore(context, PlainBox).current) }

    @Test fun publishedVersionOnlyTalksHttps() { listOf("http://192.168.1.10:8080", "https://a.tn", "").forEach { assertTrue(it, Backend.validTestServer(it)) }; listOf("ftp://a", "javascript:x", "http://a b", "https://a.tn/x?y").forEach { assertFalse(it, Backend.validTestServer(it)) } }

    @Test fun onlyAPublicKeyIsAccepted() { listOf("", "sb_publishable_abc_-9").forEach { assertTrue(it, Backend.validTestKey(it)) }; listOf("sb_secret_abc", "eyJhbGciOi", "sb_publishable_").forEach { assertFalse(it, Backend.validTestKey(it)) } }

    @Test fun approximatePositionIsRounded() = assertEquals(GeoPoint(36.81, 10.18), tn.tunisoum.app.util.Location.round(36.80649, 10.18153))

    @Test fun passwordRules() { assertTrue(tn.tunisoum.app.ui.LoginViewModel.strong("Essai123")); listOf("court1", "sanschiffre", "12345678").forEach { assertFalse(it, tn.tunisoum.app.ui.LoginViewModel.strong(it)) } }

    @Test fun notificationsOnlyOpenOurOwnScreens() { val id = "00000000-0000-0000-0000-000000000001"; assertEquals("order/$id", Notifications.route("order/$id")); listOf(null, "publish?id=$id", "order/../settings", "https://x", "order/$id/x").forEach { assertNull(it, Notifications.route(it)) } }

    @Test fun republishingKeepsOneOperation() = runBlocking { val l = valid(); repo.publish(l); repo.publish(l.copy(title = "Moteur électrique modifié")); assertEquals(1, repo.pendingSync.first()) }

    @Test fun pausingRemovesFromMarketAndQueue() = runBlocking {
        val l = valid(); repo.publish(l); repo.setPaused(repo.get(l.id)!!, true)
        assertTrue(repo.visible.first().isEmpty()); assertEquals(0, repo.pendingSync.first())
        repo.setPaused(repo.get(l.id)!!, false); assertEquals(1, repo.visible.first().size)
    }

    @Test fun demoDataIsLabelledHasNoPhoneAndCanBeHidden() = runBlocking {
        for (lang in listOf("fr", "ar", "en")) DemoSeeder(context, db.listings(), db.prices(), clock).seed(lang)
        val catalog = CatalogRepository(context, backend, settings).catalog; val all = repo.visible.first()
        assertTrue(all.size >= 25)
        all.forEach { l ->
            assertTrue(l.isDemo); assertTrue("${l.id} a un numéro", l.phone.isEmpty() && l.whatsapp.isEmpty()); assertTrue(l.sellerName.contains("DEMO"))
            assertNotNull(l.id, catalog.subcategory(l.categoryId, l.subcategoryId)); assertTrue(l.id, Governorates.all.any { it.first == l.governorate })
            l.attributes.keys.forEach { assertNotNull("${l.id}: $it", catalog.attribute(it)) }
            if (l.hasPrice) assertNull(l.id, Pricing.validateTiers(l.priceMillimes!!, l.tiers))
            l.media.forEach { m -> listOf(m.hd, m.thumb).forEach { context.assets.open(it.removePrefix("file:///android_asset/")).close() } }
        }
        settings.setShowDemo(false); assertTrue(repo.visible.first().isEmpty())
    }

    @Test fun catalogIsConsistent() { val c = CatalogRepository(context, backend, settings).catalog; assertEquals(emptyList<String>(), c.problems()); assertTrue(c.categories.size >= 20)
        c.categories.forEach { assertNotEquals(it.icon, tn.tunisoum.app.ui.categoryIcon("?"), tn.tunisoum.app.ui.categoryIcon(it.icon).takeIf { _ -> it.icon != "misc" }) } }

    private fun rates(body: String, code: Int = 200): RatesRepository { server.enqueue(MockResponse().setResponseCode(code).setBody(body)); return RatesRepository(AppModule.retrofit(server.url("/").toString()).create(RatesApi::class.java), db.prices(), clock) }
    private val good = """{"result":"success","provider":"x","time_last_update_unix":1766534400,"base_code":"TND","rates":{"TND":1,"EUR":0.25,"USD":0.5,"GBP":0.2,"CAD":0.4,"CHF":0.3,"MAD":3,"DZD":40,"LYD":1.5,"EGP":15,"SAR":1.2,"AED":1.1}}"""

    @Test fun ratesAreStoredExactlyAndKeptWhenRefreshFails() = runBlocking {
        val r = rates(good); assertNull(r.table.first()); assertEquals(RefreshResult.UPDATED, r.refresh(true))
        val t = r.table.first()!!; assertEquals(BigDecimal("0.25"), t.rates["EUR"]); assertEquals(1766534400000L, t.publishedAtMillis)
        server.enqueue(MockResponse().setResponseCode(500)); assertEquals(RefreshResult.FAILED, r.refresh(true)); assertEquals(t, r.table.first())
        server.enqueue(MockResponse().setBody("<html>")); assertEquals(RefreshResult.FAILED, r.refresh(true)); assertEquals(t, r.table.first())
    }
    @Test fun wrongBaseIsRejected() = runBlocking { val r = rates(good.replace("\"TND\",\"rates\"", "\"USD\",\"rates\"")); assertEquals(RefreshResult.FAILED, r.refresh(true)); assertNull(r.table.first()) }

    @Test fun radarNeverMixesDemoAndRealPrices() = runBlocking {
        DemoSeeder(context, db.listings(), db.prices(), clock).seed("fr"); val radar = PriceRadarRepository(repo, db.prices(), rates(good), settings)
        val demo = radar.compare(repo.get("demo-ssd1")!!)!!
        assertTrue(demo.externalAvailable); assertTrue(demo.comparison.offers.all { it.offer.isDemo }); assertEquals(29_000L, demo.comparison.stats!!.spread)
        assertNull("sans taux, le prix en euros n'est pas converti", demo.comparison.offers.first { it.offer.currency == "EUR" }.unitMillimes)
        val mine = valid().copy(brand = "Nova", model = "S1", reference = "NV-S1-1T"); repo.publish(mine)
        val real = radar.compare(repo.get(mine.id)!!)!!
        assertFalse(real.externalAvailable); assertTrue(real.comparison.offers.isEmpty())
        radar.importCsv(PriceCsv.HEADER + "\nSite,Moteur,Nova,S1,NV-S1-1T,GOOD,480,TND,,,https://example.com,2026-12-20,\n")
        assertEquals(1, radar.compare(repo.get(mine.id)!!)!!.comparison.offers.size)
        radar.clearImported(); assertFalse(radar.compare(repo.get(mine.id)!!)!!.externalAvailable); assertTrue(radar.compare(repo.get("demo-ssd1")!!)!!.externalAvailable)
    }

    @Test fun negotiationIsStoredWithRole() = runBlocking {
        val l = valid(); repo.publish(l); val id = (trade.start(repo.get(l.id)!!, 10, 440_000, "Livraison") as Outcome.Ok).value; val row = trade.observe(id).first()!!; val n = row.negotiation
        assertFalse("sans serveur, c'est un carnet personnel", row.remote); assertEquals(Party.SELLER, n.iAm); assertEquals(450_000L, n.initialUnitMillimes); trade.accept(row, Party.SELLER)
        assertEquals(NegotiationStatus.ACCEPTED, trade.observe(id).first()!!.negotiation.status)
    }

    @Test fun favoriteRemembersPrice() = runBlocking { val l = valid(); repo.publish(l); repo.toggleFavorite(repo.get(l.id)!!); assertEquals(500_000L, repo.favorites.first().single().priceWhenAdded); repo.toggleFavorite(l); assertTrue(repo.favorites.first().isEmpty()) }
}
