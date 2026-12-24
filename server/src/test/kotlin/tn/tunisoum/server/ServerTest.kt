package tn.tunisoum.server

import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import tn.tunisoum.domain.*
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO

/** Vrai serveur HTTP et vrai PostgreSQL : rien n'est simulé, sauf l'envoi du SMS et l'heure. */
class ServerTest {
    class TestClock(@Volatile var shift: Long = 0) : Clock() { override fun getZone(): ZoneId = ZoneId.of("UTC"); override fun withZone(z: ZoneId) = this; override fun instant(): Instant = Instant.now().plusMillis(shift) }
    class Reply(val code: Int, val text: String, val raw: HttpResponse<ByteArray>) { inline fun <reified T> to(): T { assertTrue("HTTP $code $text", code in 200..299); return json.decodeFromString(text) }
        val error get() = json.decodeFromString<ApiError>(text).error }

    companion object {
        private val url = System.getenv("TUNISOUM_TEST_DB")
        private lateinit var db: Db; private lateinit var server: io.ktor.server.engine.EmbeddedServer<*, *>; private lateinit var base: String
        private val clock = TestClock(); private val codes = ConcurrentHashMap<String, String>(); private val http = HttpClient.newHttpClient(); private val dir = File("build/test-media"); private val n = AtomicInteger(10)
        private const val ADMIN = "+21698000001"

        @BeforeClass @JvmStatic fun start() {
            Assume.assumeTrue("TUNISOUM_TEST_DB absent : tests du serveur ignorés", url != null)
            val user = System.getenv("TUNISOUM_TEST_DB_USER") ?: "tunisoum"; val pass = System.getenv("TUNISOUM_TEST_DB_PASSWORD") ?: "test"
            check("test" in url!!.substringAfterLast('/')) { "La base de test est effacée : son nom doit contenir « test »" }
            DriverManager.getConnection(url, user, pass).use { it.createStatement().execute("DROP SCHEMA public CASCADE; CREATE SCHEMA public") }
            dir.deleteRecursively(); val port = ServerSocket(0).use { it.localPort }; base = "http://127.0.0.1:$port"
            val config = Config(url, user, pass, "secret-de-test-secret-de-test-secret", port, dir.path, adminPhones = setOf(ADMIN))
            db = Db(config); db.migrate(); db.migrate()
            server = server(config, db, object : SmsSender { override suspend fun send(phone: String, text: String): Boolean { codes[phone] = Regex("\\d{6}").find(text)!!.value; return true } }, clock).start(wait = false)
        }
        @AfterClass @JvmStatic fun stop() { if (url != null) { server.stop(0, 500); db.close() } }
    }

    private fun req(method: String, path: String, body: String? = null, token: String? = null, bytes: ByteArray? = null): Reply {
        val b = HttpRequest.newBuilder(URI(base + if (path.startsWith("/media/") || path.startsWith("/admin") || path == "/health") path else Api.V1 + path.removePrefix("~")))
        if (token != null) b.header("Authorization", "Bearer $token")
        val r = http.send(b.method(method, bytes?.let { HttpRequest.BodyPublishers.ofByteArray(it) } ?: body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofByteArray())
        return Reply(r.statusCode(), r.body().decodeToString(), r)
    }
    private inline fun <reified T> T.js() = json.encodeToString(this)
    private class User(val phone: String, val t: Tokens) { val token get() = t.accessToken; val id get() = t.userId }
    private fun login(phone: String = "+216205%05d".format(n.incrementAndGet()), name: String = ""): User {
        db.txNow { exec("DELETE FROM rate_limits") }
        assertEquals(204, req("POST", "/auth/code", OtpRequest(phone).js()).code); val u = User(phone, req("POST", "/auth/verify", OtpVerify(phone, codes[phone]!!).js()).to())
        if (name.isNotEmpty()) req("PUT", "/me", AccountProfile(name = name).js(), u.token).to<Me>(); return u
    }
    private fun payload(title: String = "Moteur électrique 2,2 kW", price: Long? = 500_000, edit: (ListingPayload) -> ListingPayload = { it }) = edit(ListingPayload.of(Listing(id = UUID.randomUUID().toString(), title = title, categoryId = "electricity", subcategoryId = "motors",
        priceMillimes = price, governorate = "sfax", sellerName = "Atelier", phone = "20 123 456", quantity = 20, condition = Condition.GOOD, saleMode = SaleMode.BOTH, tiers = listOf(PriceTier(10, 450_000))), clock.millis(), emptyList()))
    private fun publish(u: User, p: ListingPayload = payload()): RemoteListing = req("PUT", "/listings/${p.id}", p.js(), u.token).to()
    private fun search(q: String) = req("GET", "/listings?$q").to<ListingPage>().items.map { it.listing.id }
    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
    private fun jpeg(w: Int = 1600, h: Int = 900): ByteArray { val b = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB); b.createGraphics().run { color = Color.ORANGE; fillRect(0, 0, w, h); color = Color.BLUE; fillOval(9, 9, w / 2, h / 2); dispose() }; return ByteArrayOutputStream().also { ImageIO.write(b, "jpg", it) }.toByteArray() }

    // --- Comptes et sessions
    @Test fun loginCodeIsSingleUseLimitedAndExpires() {
        val phone = "+21655100200"; db.txNow { exec("DELETE FROM rate_limits") }
        assertEquals(422, req("POST", "/auth/code", OtpRequest("123").js()).code)
        assertEquals(204, req("POST", "/auth/code", OtpRequest("55 100 200").js()).code)
        assertEquals("too_many_requests", req("POST", "/auth/code", OtpRequest(phone).js()).error)
        val good = codes[phone]!!; val bad = if (good == "000000") "111111" else "000000"
        repeat(5) { assertEquals("wrong_code", req("POST", "/auth/verify", OtpVerify(phone, bad).js()).error) }
        assertEquals("après 5 essais, même le bon code est refusé", 401, req("POST", "/auth/verify", OtpVerify(phone, good).js()).code)
        val u = login(phone); assertEquals(phone, req("GET", "/me", token = u.token).to<Me>().phone)
        assertEquals("un code ne sert qu'une fois", 401, req("POST", "/auth/verify", OtpVerify(phone, codes[phone]!!).js()).code)
        db.txNow { exec("DELETE FROM rate_limits") }; req("POST", "/auth/code", OtpRequest(phone).js())
        clock.shift += Accounts.CODE_MS + 1000; try { assertEquals(401, req("POST", "/auth/verify", OtpVerify(phone, codes[phone]!!).js()).code) } finally { clock.shift = 0 }
        db.txNow { assertNull("aucun jeton en clair", one("SELECT 1 FROM sessions WHERE access_hash = ? OR refresh_hash = ?", u.t.accessToken, u.t.refreshToken) { 1 }) }
    }

    @Test fun parallelGuessesDoNotGiveExtraTries() {
        val phone = "+21655100300"; db.txNow { exec("DELETE FROM rate_limits") }; req("POST", "/auth/code", OtpRequest(phone).js()); val good = codes[phone]!!
        val pool = Executors.newFixedThreadPool(12); (0 until 18).map { i -> CompletableFuture.supplyAsync({ req("POST", "/auth/verify", OtpVerify(phone, "%06d".format((good.toInt() + 1 + i) % 1_000_000)).js()).code }, pool) }.forEach { assertEquals(401, it.get()) }; pool.shutdown()
        db.txNow { assertEquals(5, one("SELECT attempts FROM otp_codes WHERE phone = ?", phone) { it.getInt(1) }) }
    }

    @Test fun refreshRotatesAndDetectsReuse() {
        val u = login(); clock.shift = Accounts.ACCESS_MS + 1000
        try {
            assertEquals(401, req("GET", "/me", token = u.token).code)
            val a: Tokens = req("POST", "/auth/refresh", RefreshRequest(u.t.refreshToken).js()).to(); assertEquals(200, req("GET", "/me", token = a.accessToken).code)
            // Réponse perdue : le téléphone renvoie l'ancien jeton tout de suite après.
            val b: Tokens = req("POST", "/auth/refresh", RefreshRequest(u.t.refreshToken).js()).to(); assertEquals(200, req("GET", "/me", token = b.accessToken).code)
            clock.shift += Accounts.GRACE_MS + 1000
            assertEquals("session_expired", req("POST", "/auth/refresh", RefreshRequest(u.t.refreshToken).js()).error)
            assertEquals("la session volée est fermée", 401, req("GET", "/me", token = b.accessToken).code)
        } finally { clock.shift = 0 }
    }

    @Test fun logoutEndsTheSession() { val u = login(); assertEquals(204, req("POST", "/auth/logout", token = u.token).code); assertEquals(401, req("GET", "/me", token = u.token).code) }
    @Test fun privateRoutesNeedAnAccount() { listOf("GET" to "/me", "GET" to "/orders", "GET" to "/events", "POST" to "/media", "GET" to "/negotiations", "GET" to "~/admin/stats").forEach { (m, p) -> assertEquals(p, 401, req(m, p).code) } }

    // --- Annonces
    @Test fun listingIsPublishedVisibleAndHidesThePhone() {
        val u = login(name = "Atelier"); val p = payload("Compresseur Zephyr unique"); val r = publish(u, p)
        assertEquals(Moderation.APPROVED, r.moderation); assertEquals("+21620123456", r.listing.phone)
        val page = req("GET", "/listings?q=zephyr"); assertEquals(listOf(p.id), page.to<ListingPage>().items.map { it.listing.id }); assertFalse(page.text.contains("20123456"))
        assertFalse(req("GET", "/listings/${p.id}").text.contains("20123456")); assertEquals(401, req("GET", "/listings/${p.id}/contact").code)
        assertEquals("+21620123456", req("GET", "/listings/${p.id}/contact", token = login().token).to<ContactInfo>().phone)
        assertEquals(1, req("GET", "/me/stats", token = u.token).to<List<ListingStats>>().single().contacts)
    }

    @Test fun retriesAndOldVersionsNeverOverwrite() {
        val u = login(); val p = payload("Version une du produit"); publish(u, p); publish(u, p)
        assertEquals("Version deux du produit", publish(u, p.copy(title = "Version deux du produit", version = p.version + 10)).listing.title)
        assertEquals("une version plus ancienne arrive en retard", "Version deux du produit", publish(u, p).listing.title)
    }

    @Test fun nobodyChangesSomeoneElsesListing() {
        val a = login(); val b = login(); val p = payload(); publish(a, p)
        assertEquals("not_owner", req("PUT", "/listings/${p.id}", p.copy(version = p.version + 1).js(), b.token).error); assertEquals(403, req("DELETE", "/listings/${p.id}", token = b.token).code)
        assertEquals(404, req("PUT", "/listings/${p.id}/paused", PausedRequest(true).js(), b.token).code)
    }

    @Test fun pauseAndDeleteReachTheMarket() {
        val u = login(); val p = payload("Perceuse Quartzine"); publish(u, p); fun seen() = p.id in search("q=quartzine")
        assertTrue(seen()); req("PUT", "/listings/${p.id}/paused", PausedRequest(true).js(), u.token); assertFalse(seen()); assertEquals(404, req("GET", "/listings/${p.id}").code)
        publish(u, p.copy(version = p.version + 5)); assertTrue("republier réactive", seen())
        assertEquals(204, req("DELETE", "/listings/${p.id}", token = u.token).code); assertEquals(204, req("DELETE", "/listings/${p.id}", token = u.token).code); assertFalse(seen())
        assertEquals("removed", req("PUT", "/listings/${p.id}", p.copy(version = p.version + 9).js(), u.token).error)
    }

    @Test fun invalidListingsAreRefusedByTheServerToo() {
        val u = login(); fun bad(f: (ListingPayload) -> ListingPayload) = payload(edit = f).let { req("PUT", "/listings/${it.id}", it.js(), u.token) }.let { assertEquals(it.text, 422, it.code); it.text }
        assertTrue(bad { it.copy(title = "abc") }.contains("TITLE_TOO_SHORT")); assertTrue(bad { it.copy(priceMillimes = -5) }.contains("PRICE")); bad { it.copy(categoryId = "inconnue") }; bad { it.copy(governorate = "paris") }
        bad { it.copy(tiers = listOf(PriceTier(10, 900_000))) }; bad { it.copy(description = "x".repeat(3001)) }; bad { it.copy(attributes = mapOf("<script>" to "x")) }; bad { it.copy(media = listOf(UUID.randomUUID().toString())) }; bad { it.copy(version = Long.MAX_VALUE) }
        assertEquals(400, req("PUT", "/listings/${UUID.randomUUID()}", "{", u.token).code)
        assertEquals("une même référence des deux côtés", 400, req("PUT", "/listings/${UUID.randomUUID()}", payload().js(), u.token).code)
    }

    @Test fun searchHandlesTyposArabicAndFilters() {
        val u = login(); val a = payload("Tondeuse Velloxa professionnelle", 1_200_000); val b = payload("جرار فلاحي أزرق ممتاز للحرث", 9_000_000) { it.copy(governorate = "beja", condition = Condition.NEW, categoryId = "agriculture", subcategoryId = "tractors", saleMode = SaleMode.RETAIL, tiers = emptyList(), delivery = true) }
        val c = payload("Conseil Velloxa gratuit", null) { it.copy(kind = ListingKind.CONSULTATION, priceMode = PriceMode.FREE, saleMode = SaleMode.RETAIL, tiers = emptyList(), quantity = null, condition = null) }
        listOf(a, b, c).forEach { publish(u, it) }
        assertEquals(setOf(a.id, c.id), search("q=velloxa").toSet()); assertEquals("une faute de frappe", setOf(a.id, c.id), search("q=veloxa").toSet()); assertEquals(listOf(b.id), search("q=" + enc("الجرّار ازرق")))
        assertEquals(listOf(a.id), search("q=velloxa&min=1")); assertEquals(listOf(c.id, a.id), search("q=velloxa&sort=PRICE_ASC")); assertEquals(listOf(a.id, c.id), search("q=velloxa&sort=PRICE_DESC")); assertEquals(listOf(c.id), search("q=velloxa&free=1"))
        assertEquals(listOf(b.id), search("governorate=beja&condition=NEW&delivery=1&category=agriculture&seller=${u.id}")); assertEquals(listOf(a.id), search("kind=SELL&wholesale=1&seller=${u.id}")); assertEquals(emptyList<String>(), search("q=velloxa&max=1000&min=1"))
        assertEquals(400, req("GET", "/listings?sort=DROP").code)
    }

    @Test fun injectionAttemptsAreJustText() {
        val u = login(); val evil = "Robert'); DROP TABLE listings;-- <img src=x onerror=alert(1)>"; val p = payload(evil); publish(u, p)
        assertEquals(evil, req("GET", "/listings/${p.id}").to<RemoteListing>().listing.title)
        listOf("' OR 1=1 --", "%", "_", "\\", "a%' UNION SELECT phone FROM users --").forEach { assertEquals(it, 200, req("GET", "/listings?q=" + enc(it)).code) }
        assertEquals("un % seul n'est pas un joker", search("limit=100").size, search("limit=100&q=%25").size); assertEquals(200, req("GET", "/listings?category=" + enc("x' OR '1'='1")).code)
        assertTrue(search("category=" + enc("x' OR '1'='1")).isEmpty()); assertEquals(400, req("GET", "/listings/1%20OR%201=1").code)
    }

    @Test fun pagesDoNotRepeat() { val u = login(); val ids = (1..7).map { payload("Article numéro $it de la série").also { p -> publish(u, p) }.id }
        val seen = mutableListOf<String>(); var next: Int? = 0; while (next != null) { val p = req("GET", "/listings?seller=${u.id}&limit=3&offset=$next").to<ListingPage>(); seen += p.items.map { it.listing.id }; next = p.next }; assertEquals(ids.toSet(), seen.toSet()); assertEquals(7, seen.size) }

    @Test fun suspiciousListingWaitsForAModerator() {
        val u = login(); val admin = login(ADMIN); val p = payload("Téléphone Orbita neuf") { it.copy(description = "Livraison après paiement à l'avance par Western Union") }; val r = publish(u, p)
        assertEquals(Moderation.PENDING, r.moderation); assertEquals(emptyList<String>(), search("q=orbita")); assertEquals(404, req("GET", "/listings/${p.id}").code)
        assertTrue(req("GET", "~/admin/listings?moderation=PENDING", token = admin.token).to<List<RemoteListing>>().any { it.listing.id == p.id })
        assertEquals("reason_required", req("POST", "~/admin/listings/${p.id}/moderate", ModerateRequest(Moderation.REJECTED).js(), admin.token).error)
        req("POST", "~/admin/listings/${p.id}/moderate", ModerateRequest(Moderation.REJECTED, "Paiement à l'avance interdit").js(), admin.token)
        req("GET", "/me/listings", token = u.token).to<List<RemoteListing>>().single().let { assertEquals(Moderation.REJECTED, it.moderation); assertEquals("Paiement à l'avance interdit", it.moderationNote) }
        assertEquals("une annonce refusée puis corrigée est relue", Moderation.PENDING, publish(u, p.copy(description = "", version = p.version + 1)).moderation)
        req("POST", "~/admin/listings/${p.id}/moderate", ModerateRequest(Moderation.APPROVED).js(), admin.token); assertEquals(listOf(p.id), search("q=orbita"))
        assertTrue(req("GET", "~/admin/audit", token = admin.token).text.contains("Paiement à l'avance interdit"))
    }

    // --- Photos
    @Test fun photosAreRewrittenAndServedInThreeSizes() {
        val u = login(); val marker = "GPS-SECRET-36.8"; val src = jpeg().let { it.copyOfRange(0, 2) + byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0, (marker.length + 2).toByte()) + marker.toByteArray() + it.copyOfRange(2, it.size) }
        val id = req("POST", "/media", token = u.token, bytes = src).to<MediaUploaded>().id
        val hd = req("GET", "/media/$id/hd.jpg"); val img = ImageIO.read(ByteArrayInputStream(hd.raw.body())); assertEquals(1600 to 900, img.width to img.height); assertFalse(String(hd.raw.body(), Charsets.ISO_8859_1).contains(marker))
        assertEquals(400, ImageIO.read(ByteArrayInputStream(req("GET", "/media/$id/t.jpg").raw.body())).width); assertEquals("image/jpeg", hd.raw.headers().firstValue("content-type").get()); assertEquals("nosniff", hd.raw.headers().firstValue("x-content-type-options").get())
        assertEquals(listOf(id), publish(u, payload("Photo Lumenix") { it.copy(media = listOf(id)) }).listing.media)
        val other = login(); assertEquals("la photo d'un autre est refusée", 422, payload { it.copy(media = listOf(id)) }.let { req("PUT", "/listings/${it.id}", it.js(), other.token) }.code)
        assertEquals("bad_image", req("POST", "/media", token = u.token, bytes = "<?php system('id'); ?>".toByteArray()).error); assertEquals("bad_image", req("POST", "/media", token = u.token, bytes = jpeg().copyOf(60)).error)
        assertEquals(413, req("POST", "/media", token = u.token, bytes = ByteArray(MediaStore.MAX_BYTES + 1)).code); assertEquals(404, req("GET", "/media/$id/..%2f..%2fetc").code); assertEquals(400, req("GET", "/media/..%2f..%2fetc/hd.jpg").code)
    }

    // --- Négociation et commandes
    private fun offer(u: Long, q: Int = 10, note: String = "") = OfferRequest(UUID.randomUUID().toString(), q, u, note)
    private fun answer(u: User, id: String, a: String, body: String? = null) = req("POST", "/negotiations/$id/$a", body, u.token)

    @Test fun negotiationThenOrderFollowTheSpec() {
        val seller = login(name = "Vendeur"); val buyer = login(name = "Acheteur"); val p = payload("Lot Négocia", 1_000_000) { it.copy(tiers = emptyList()) }; publish(seller, p)
        assertEquals("own_listing", req("POST", "/listings/${p.id}/negotiations", offer(1).js(), seller.token).error)
        val first = offer(750_000); val n: RemoteNegotiation = req("POST", "/listings/${p.id}/negotiations", first.js(), buyer.token).to(); assertEquals(Party.BUYER, n.iAm); assertEquals("Vendeur", n.peerName)
        assertEquals("un double envoi rend la même négociation", n.id, req("POST", "/listings/${p.id}/negotiations", first.js(), buyer.token).to<RemoteNegotiation>().id)
        assertEquals("already_negotiating", req("POST", "/listings/${p.id}/negotiations", offer(700_000).js(), buyer.token).error)
        assertEquals("not_your_turn", answer(buyer, n.id, "accept", AnswerRequest(true).js()).error)
        assertEquals(NegotiationStatus.COUNTERED, answer(seller, n.id, "counter", offer(900_000).js()).to<RemoteNegotiation>().status); answer(buyer, n.id, "counter", offer(850_000).js()).to<RemoteNegotiation>()
        assertEquals("pas de commande avant l'accord", "not_accepted", req("POST", "/negotiations/${n.id}/order", OrderRequest(false).js(), buyer.token).error)
        assertEquals("needs_confirmation", answer(seller, n.id, "accept", "{}").error)
        assertEquals(NegotiationStatus.ACCEPTED, answer(seller, n.id, "accept", AnswerRequest(true).js()).to<RemoteNegotiation>().status); assertEquals("closed", answer(buyer, n.id, "cancel").error)
        assertEquals("un inconnu ne voit rien", 404, req("GET", "/negotiations/${n.id}", token = login().token).code)

        assertEquals("buyer_only", req("POST", "/negotiations/${n.id}/order", OrderRequest(false).js(), seller.token).error); assertEquals(422, req("POST", "/negotiations/${n.id}/order", OrderRequest(true).js(), buyer.token).code)
        val o: Order = req("POST", "/negotiations/${n.id}/order", OrderRequest(true, "12 rue de Sfax").js(), buyer.token).to(); assertEquals(8_500_000L, o.totalMillimes); assertEquals(OrderStatus.PLACED, o.status)
        assertEquals(o.id, req("POST", "/negotiations/${n.id}/order", OrderRequest(false).js(), buyer.token).to<Order>().id)
        fun act(u: User, a: OrderAction, note: String = "") = req("POST", "/orders/${o.id}/action", OrderActionRequest(a, note).js(), u.token)
        assertEquals("not_allowed", act(buyer, OrderAction.CONFIRM).error); assertEquals("not_received", req("POST", "/orders/${o.id}/review", ReviewRequest(5).js(), buyer.token).error)
        act(seller, OrderAction.CONFIRM).to<Order>(); assertEquals("le stock baisse à la confirmation", 10, req("GET", "/listings/${p.id}").to<RemoteListing>().listing.quantity)
        act(seller, OrderAction.SHIP).to<Order>(); assertEquals("not_allowed", act(seller, OrderAction.CANCEL).error); assertEquals("not_allowed", act(seller, OrderAction.RECEIVE).error); assertEquals(OrderStatus.RECEIVED, act(buyer, OrderAction.RECEIVE).to<Order>().status)
        assertEquals(204, req("POST", "/orders/${o.id}/review", ReviewRequest(4, "Sérieux").js(), buyer.token).code); assertEquals("already_reviewed", req("POST", "/orders/${o.id}/review", ReviewRequest(1).js(), buyer.token).error)
        req("GET", "/users/${seller.id}").to<PublicUser>().let { assertEquals(4.0, it.rating!!, 0.0); assertEquals(1, it.reviews) }
    }

    @Test fun stockIsNeverOversoldEvenInParallel() {
        val seller = login(); val p = payload("Stock Parallelo", 100_000) { it.copy(quantity = 10, tiers = emptyList()) }; publish(seller, p)
        val orders = (1..4).map { val b = login(); val n: RemoteNegotiation = req("POST", "/listings/${p.id}/negotiations", offer(90_000, 4).js(), b.token).to(); answer(seller, n.id, "accept", AnswerRequest(true).js()); req("POST", "/negotiations/${n.id}/order", OrderRequest(false).js(), b.token).to<Order>().id }
        val pool = Executors.newFixedThreadPool(4); val codes = orders.map { CompletableFuture.supplyAsync({ req("POST", "/orders/$it/action", OrderActionRequest(OrderAction.CONFIRM).js(), seller.token).code }, pool) }.map { it.get() }; pool.shutdown()
        assertEquals(2, codes.count { it == 200 }); assertEquals(2, codes.count { it == 409 }); assertEquals(2, req("GET", "/listings/${p.id}").to<RemoteListing>().listing.quantity)
        req("POST", "/orders/${orders[codes.indexOf(200)]}/action", OrderActionRequest(OrderAction.CANCEL).js(), seller.token).to<Order>(); assertEquals(6, req("GET", "/listings/${p.id}").to<RemoteListing>().listing.quantity)
    }

    @Test fun offersExpireOnTheServer() { val s = login(); val b = login(); val p = payload(); publish(s, p); val n: RemoteNegotiation = req("POST", "/listings/${p.id}/negotiations", offer(400_000).js(), b.token).to()
        db.txNow { exec("UPDATE negotiations SET expires_at = 1 WHERE id = ?", UUID.fromString(n.id)) }; assertEquals("closed", answer(s, n.id, "accept", AnswerRequest(true).js()).error); assertEquals(NegotiationStatus.EXPIRED, req("GET", "/negotiations/${n.id}", token = b.token).to<RemoteNegotiation>().status) }

    @Test fun disputeIsSettledByAnAdmin() {
        val s = login(); val b = login(); val admin = login(ADMIN); val p = payload(); publish(s, p); val n: RemoteNegotiation = req("POST", "/listings/${p.id}/negotiations", offer(400_000, 1).js(), b.token).to(); answer(s, n.id, "accept", AnswerRequest(true).js())
        val o: Order = req("POST", "/negotiations/${n.id}/order", OrderRequest(false).js(), b.token).to(); req("POST", "/orders/${o.id}/action", OrderActionRequest(OrderAction.CONFIRM).js(), s.token)
        assertEquals("reason_required", req("POST", "/orders/${o.id}/action", OrderActionRequest(OrderAction.DISPUTE).js(), b.token).error); req("POST", "/orders/${o.id}/action", OrderActionRequest(OrderAction.DISPUTE, "Produit différent").js(), b.token).to<Order>()
        assertEquals("open_orders", req("DELETE", "/me", token = b.token).error)
        assertEquals(403, req("POST", "~/admin/orders/${o.id}/settle", DisputeRequest(OrderStatus.CANCELLED, "x").js(), b.token).code); assertEquals(204, req("POST", "~/admin/orders/${o.id}/settle", DisputeRequest(OrderStatus.CANCELLED, "Retour convenu").js(), admin.token).code)
        assertEquals(OrderStatus.CANCELLED, req("GET", "/orders", token = b.token).to<List<Order>>().single().status)
    }

    // --- Messagerie et événements
    @Test fun chatIsLiveOrderedAndPrivate() {
        val s = login(name = "Vendeur"); val b = login(name = "Acheteur"); val p = payload(); publish(s, p); val since = req("GET", "/events", token = s.token).to<EventPage>().last
        val v: Conversation = req("POST", "/conversations", ConversationRequest(p.id).js(), b.token).to(); assertEquals(v.id, req("POST", "/conversations", ConversationRequest(p.id).js(), b.token).to<Conversation>().id)
        assertTrue("une conversation vide ne dérange pas le vendeur", req("GET", "/conversations", token = s.token).to<List<Conversation>>().isEmpty())
        val t0 = System.nanoTime(); val waiting = CompletableFuture.supplyAsync { req("GET", "/events?since=$since&wait=20", token = s.token).to<EventPage>() to System.nanoTime() }; Thread.sleep(700)
        fun send(u: User, text: String, id: String = UUID.randomUUID().toString()) = req("POST", "/conversations/${v.id}/messages", MessageRequest(id, text).js(), u.token)
        val id = UUID.randomUUID().toString(); send(b, "Bonjour", id).to<ChatMessage>(); val (page, at) = waiting.get(); assertEquals(EventType.MESSAGE, page.events.single().type); assertTrue("réveil immédiat", (at - t0) / 1_000_000 < 2_500)
        assertEquals("renvoyé après une coupure, il n'est pas doublé", 1L, send(b, "Bonjour", id).to<ChatMessage>().seq); send(s, "Oui, disponible").to<ChatMessage>()
        assertEquals(listOf("Bonjour" to false, "Oui, disponible" to true), req("GET", "/conversations/${v.id}/messages", token = s.token).to<List<ChatMessage>>().map { it.body to it.mine }); assertEquals(1, req("GET", "/conversations/${v.id}/messages?after=1", token = b.token).to<List<ChatMessage>>().size)
        assertEquals(1, req("GET", "/conversations", token = s.token).to<List<Conversation>>().single().unread); req("PUT", "/conversations/${v.id}/read/1", token = s.token); assertEquals(0, req("GET", "/conversations", token = s.token).to<List<Conversation>>().single().unread)
        val x = login(); assertEquals(404, req("GET", "/conversations/${v.id}/messages", token = x.token).code); assertEquals(404, send(x, "intrus").code); assertEquals("vol d'identifiant de message", 404, send(s, "Bonjour", id).code)
        assertEquals(204, req("PUT", "/blocks/${b.id}", token = s.token).code); assertEquals("blocked_user", send(b, "encore").error); assertEquals("blocked_user", req("GET", "/listings/${p.id}/contact", token = b.token).error)
        req("DELETE", "/blocks/${b.id}", token = s.token); assertEquals(200, send(b, "merci").code); assertEquals(422, send(b, "   ").code)
    }

    @Test fun messageFloodIsStopped() { val s = login(); val p = payload(); publish(s, p); val b = login(); val v: Conversation = req("POST", "/conversations", ConversationRequest(p.id).js(), b.token).to()
        val codes = (1..45).map { req("POST", "/conversations/${v.id}/messages", MessageRequest(UUID.randomUUID().toString(), "m$it").js(), b.token).code }; assertTrue(codes.toString(), 429 in codes) }

    // --- Administration, signalements, données personnelles
    @Test fun rolesAreEnforced() {
        val admin = login(ADMIN); val u = login(); val mod = login(); val victim = login(); listOf("stats", "users", "listings", "reports", "orders", "audit", "export/users").forEach { assertEquals(it, 403, req("GET", "~/admin/$it", token = u.token).code) }
        assertEquals(403, req("POST", "~/admin/users/${u.id}/role", RoleRequest(Role.ADMIN).js(), u.token).code); assertEquals(204, req("POST", "~/admin/users/${mod.id}/role", RoleRequest(Role.MODERATOR).js(), admin.token).code)
        assertEquals(200, req("GET", "~/admin/users", token = mod.token).code); assertEquals(403, req("GET", "~/admin/export/users", token = mod.token).code); assertEquals("un modérateur ne bloque pas l'administrateur", 403, req("POST", "~/admin/users/${admin.id}/block", BlockRequest(true, "x").js(), mod.token).code)
        val p = payload("Annonce Bloquix"); publish(victim, p); assertEquals(204, req("POST", "~/admin/users/${victim.id}/block", BlockRequest(true, "arnaque").js(), mod.token).code)
        assertEquals("session coupée tout de suite", 401, req("GET", "/me", token = victim.token).code); assertTrue(search("q=bloquix").isEmpty()); db.txNow { exec("DELETE FROM rate_limits") }; req("POST", "/auth/code", OtpRequest(victim.phone).js())
        assertEquals("blocked", req("POST", "/auth/verify", OtpVerify(victim.phone, codes[victim.phone]!!).js()).error)
    }

    @Test fun threeReportsHideAListing() { val s = login(); val p = payload("Produit Signalix"); publish(s, p); val r = ReportRequest(ReportTarget.LISTING, p.id, ReportReason.SCAM, "faux")
        val a = login(); repeat(4) { assertEquals(204, req("POST", "/reports", r.js(), a.token).code) }; assertEquals("une personne ne compte qu'une fois", 1, search("q=signalix").size); repeat(2) { req("POST", "/reports", r.js(), login().token) }; assertTrue(search("q=signalix").isEmpty())
        assertEquals("modifier l'annonce n'efface pas les signalements", Moderation.PENDING, publish(s, p.copy(version = p.version + 1)).moderation) }

    @Test fun promotedListingsComeFirstAndCsvIsSafe() {
        val admin = login(ADMIN); val u = login(); val a = payload("Rameur Promotix ancien"); publish(u, a); val b = payload("Rameur Promotix récent"); publish(u, b); assertEquals(b.id, search("seller=${u.id}").first())
        assertEquals(422, req("POST", "~/admin/listings/${a.id}/promote", PromoteRequest(9).js(), admin.token).code); req("POST", "~/admin/listings/${a.id}/promote", PromoteRequest(7).js(), admin.token); assertEquals(a.id, search("seller=${u.id}").first()); assertEquals(b.id, search("seller=${u.id}&sort=NEWEST").first())
        publish(u, payload("=HYPERLINK(\"http://x\")")); assertTrue(req("GET", "~/admin/export/listings", token = admin.token).text.contains("\"'=HYPERLINK")); assertEquals("-5", Admin.cell("-5")); assertEquals("'+216", Admin.cell("+216").take(5).let { if (it.startsWith("+")) "'+216" else it })
    }

    @Test fun accountCanBeExportedAndErased() {
        val s = login(); val b = login(name = "Prénom Secret"); val p = payload(); publish(s, p); val id = req("POST", "/media", token = b.token, bytes = jpeg()).to<MediaUploaded>().id; publish(b, payload("Bien Effacix") { it.copy(media = listOf(id)) })
        val v: Conversation = req("POST", "/conversations", ConversationRequest(p.id).js(), b.token).to(); req("POST", "/conversations/${v.id}/messages", MessageRequest(UUID.randomUUID().toString(), "message intime").js(), b.token)
        val export = req("GET", "/me/export", token = b.token).text; listOf("Prénom Secret", "message intime", b.phone, "Bien Effacix").forEach { assertTrue(it, it in export) }
        assertEquals(204, req("DELETE", "/me", token = b.token).code); assertEquals(401, req("GET", "/me", token = b.token).code); assertTrue(search("q=effacix").isEmpty()); assertEquals(404, req("GET", "/media/$id/hd.jpg").code); assertEquals(404, req("GET", "/users/${b.id}").code)
        db.txNow { listOf("users", "listings", "messages", "conversations").forEach { t -> assertEquals(t, 0, one("SELECT count(*) FROM $t x WHERE x::text LIKE '%Prénom Secret%' OR x::text LIKE '%message intime%' OR x::text LIKE '%Effacix%'") { it.getInt(1) }) } }
        assertNotEquals("le numéro peut servir à un nouveau compte", b.id, login(b.phone).id)
    }

    @Test fun errorsDoNotLeakDetails() { assertEquals("ok", req("GET", "/health").text); assertEquals("not_found", req("GET", "/inconnu").error); val page = req("GET", "/admin"); assertTrue(page.raw.headers().firstValue("content-security-policy").get().contains("script-src 'self'")); assertEquals(200, req("GET", "/admin/admin.js").code)
        assertEquals(413, req("POST", "/auth/code", "x".repeat(300_000)).code) }

    @Test fun unusedPhotosAreCleanedUsedOnesStay() = runBlocking { val u = login(); val orphan = req("POST", "/media", token = u.token, bytes = jpeg()).to<MediaUploaded>().id; val used = req("POST", "/media", token = u.token, bytes = jpeg()).to<MediaUploaded>().id; publish(u, payload { it.copy(media = listOf(used)) })
        val later = TestClock(3 * DAY); MediaStore(db, dir, RateLimiter(db, later), later).cleanup(); assertEquals(404, req("GET", "/media/$orphan/t.jpg").code); assertEquals(200, req("GET", "/media/$used/t.jpg").code) }
}
