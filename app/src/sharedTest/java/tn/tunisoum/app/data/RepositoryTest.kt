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
    private val server = MockWebServer()
    /** DataStore refuse deux instances sur le même fichier : sur un vrai appareil, les tests partagent le processus. */
    private companion object { var shared: SettingsRepository? = null }

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        settings = shared ?: SettingsRepository(context).also { shared = it }
        runBlocking { settings.setShowDemo(true) }
        repo = ListingRepository(db.listings(), db.sync(), settings, MediaRepository(context), clock, SyncScheduler(context))
        server.start()
    }
    @After fun tearDown() { db.close(); server.shutdown() }

    private fun valid() = repo.newDraft().copy(title = "Moteur électrique 2,2 kW", categoryId = "electricity", priceMillimes = 500_000, governorate = "sfax", sellerName = "Test", phone = "20 123 456",
        brand = "Nova", model = "M1", condition = Condition.GOOD, saleMode = SaleMode.BOTH, tiers = listOf(PriceTier(10, 450_000)), attributes = mapOf("power" to "2,2 kW"))
    private fun runSync(gateway: RemoteGateway) = runBlocking {
        TestListenableWorkerBuilder<SyncWorker>(context).setWorkerFactory(object : WorkerFactory() {
            override fun createWorker(c: Context, name: String, p: WorkerParameters): ListenableWorker = SyncWorker(c, p, db.sync(), db.listings(), gateway)
        }).build().doWork()
    }
    private fun gateway() = HttpGateway(AppModule.retrofit(server.url("/").toString()).create(ListingApi::class.java))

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
        assertEquals(ListenableWorker.Result.success(), runSync(HttpGateway(null)))
        val saved = repo.get(l.id)!!
        assertEquals(ListingStatus.QUEUED, saved.status); assertEquals("+21620123456", saved.phone); assertEquals(1, repo.pendingSync.first())
    }

    @Test fun serverConfirmationMarksItOnlineWithIdempotencyKey() = runBlocking {
        val l = valid(); repo.publish(l); server.enqueue(MockResponse().setResponseCode(201).setBody("{}"))
        assertEquals(ListenableWorker.Result.success(), runSync(gateway()))
        assertEquals(ListingStatus.SYNCED, repo.get(l.id)!!.status); assertEquals(0, repo.pendingSync.first())
        val r = server.takeRequest(); assertEquals("/api/v1/listings/${l.id}", r.path); assertEquals("${l.id}:${clock.millis()}", r.getHeader("Idempotency-Key"))
        assertFalse("le numéro ne part pas tant que l'API d'authentification n'existe pas", r.body.readUtf8().contains("20123456"))
    }

    @Test fun serverErrorIsRetriedNeverConfirmed() = runBlocking {
        val l = valid(); repo.publish(l); server.enqueue(MockResponse().setResponseCode(503))
        assertEquals(ListenableWorker.Result.retry(), runSync(gateway()))
        assertEquals(ListingStatus.QUEUED, repo.get(l.id)!!.status); assertEquals(1, db.sync().pending().single().attempts)
    }

    @Test fun republishingKeepsOneOperation() = runBlocking { val l = valid(); repo.publish(l); repo.publish(l.copy(title = "Moteur électrique modifié")); assertEquals(1, repo.pendingSync.first()) }

    @Test fun pausingRemovesFromMarketAndQueue() = runBlocking {
        val l = valid(); repo.publish(l); repo.setPaused(repo.get(l.id)!!, true)
        assertTrue(repo.visible.first().isEmpty()); assertEquals(0, repo.pendingSync.first())
        repo.setPaused(repo.get(l.id)!!, false); assertEquals(1, repo.visible.first().size)
    }

    @Test fun demoDataIsLabelledHasNoPhoneAndCanBeHidden() = runBlocking {
        for (lang in listOf("fr", "ar", "en")) DemoSeeder(context, db.listings(), db.prices(), clock).seed(lang)
        val catalog = CatalogRepository(context).catalog; val all = repo.visible.first()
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

    @Test fun catalogIsConsistent() { val c = CatalogRepository(context).catalog; assertEquals(emptyList<String>(), c.problems()); assertTrue(c.categories.size >= 20)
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
        val trade = TradeRepository(db.trade(), clock); val l = valid(); repo.publish(l)
        val n = (trade.start(repo.get(l.id)!!, 10, 440_000, "Livraison") as NegotiationResult.Ok).negotiation
        assertEquals(Party.SELLER, n.iAm); assertEquals(450_000L, n.initialUnitMillimes); trade.accept(n, Party.SELLER)
        assertEquals(NegotiationStatus.ACCEPTED, trade.observe(n.id).first()!!.status)
    }

    @Test fun favoriteRemembersPrice() = runBlocking { val l = valid(); repo.publish(l); repo.toggleFavorite(repo.get(l.id)!!); assertEquals(500_000L, repo.favorites.first().single().priceWhenAdded); repo.toggleFavorite(l); assertTrue(repo.favorites.first().isEmpty()) }
}
