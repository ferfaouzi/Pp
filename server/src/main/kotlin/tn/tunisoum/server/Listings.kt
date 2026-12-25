package tn.tunisoum.server

import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tn.tunisoum.domain.*
import tn.tunisoum.server.Accounts.Companion.PUBLIC_LISTING
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.sql.Connection
import java.sql.ResultSet
import java.time.Clock
import java.util.UUID
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.max
import kotlin.math.roundToInt

class Listings(private val db: Db, private val limits: RateLimiter, private val events: Events, private val content: Content, private val clock: Clock, private val secret: String) {

    suspend fun put(c: Caller, p: ListingPayload): RemoteListing {
        val id = uuid(p.id); val l = p.toListing(); val catalog = content.catalog
        val problems = ListingValidator.validate(l).map { it.name } + buildList {
            fun long(name: String, v: String, max: Int) { if (v.length > max) add(name) }
            long("title", p.title, Api.MAX_TITLE); long("description", p.description, Api.MAX_DESCRIPTION); long("defects", p.defects, 500)
            mapOf("brand" to p.brand, "model" to p.model, "reference" to p.reference, "city" to p.city, "warranty" to p.warranty, "sellerName" to p.sellerName).forEach { (k, v) -> long(k, v, Api.MAX_SHORT) }
            if (p.attributes.size > 30 || p.attributes.any { catalog.attribute(it.key) == null || it.value.length > Api.MAX_SHORT }) add("attributes")
            if (p.tiers.size > 6) add("tiers"); if (p.media.size > Api.MAX_PHOTOS || p.media.toSet().size != p.media.size) add("media")
            if (catalog.category(p.categoryId) == null || (p.subcategoryId.isNotEmpty() && catalog.subcategory(p.categoryId, p.subcategoryId) == null)) add("category")
            if (Governorates.all.none { it.first == p.governorate }) add("governorate")
            if (p.delegation.isNotEmpty() && Delegations.find(p.delegation)?.governorate != p.governorate) add("delegation")
            if ((p.priceMillimes ?: 0) > Money.MAX_MILLIMES || (p.oldPriceMillimes ?: 0) > Money.MAX_MILLIMES) add("price")
            if ((p.quantity ?: 0) > 999_999) add("quantity"); if (p.version <= 0 || p.version > clock.millis() + DAY) add("version")
            if (p.whatsapp.isNotBlank() && ListingValidator.normalizePhone(p.whatsapp) == null) add("whatsapp")
        }
        if (problems.isNotEmpty()) fail(HttpStatusCode.UnprocessableEntity, "invalid_listing", problems)
        limits.check("listing:${c.id}", 200, DAY)
        val media = p.media.map(::uuid); val signals = RiskChecker.signals(l).map { it.name }
        val clean = p.copy(baseVersion = 0, phone = ListingValidator.normalizePhone(p.phone).orEmpty(), whatsapp = ListingValidator.normalizePhone(p.whatsapp).orEmpty())
        val cat = catalog.category(p.categoryId); val sub = catalog.subcategory(p.categoryId, p.subcategoryId)
        val words = TextNormalizer.normalize(listOf(p.title, p.brand, p.model, p.reference, cat?.name?.all, sub?.name?.all, p.description, p.city, Delegations.find(p.delegation)?.all, p.attributes.values.joinToString(" ")).joinToString(" "))
        val now = clock.millis()
        return db.tx {
            val old = one("SELECT owner_id, version, removed_at, moderation, moderation_note, quantity FROM listings WHERE id = ? FOR UPDATE", id) { Old(it.uuid("owner_id"), it.getLong("version"), it.longOrNull("removed_at") != null, it.enum("moderation"), it.getString("moderation_note"), it.longOrNull("quantity")) }
            if (old != null && old.owner != c.id) fail(HttpStatusCode.Forbidden, "not_owner")
            if (old?.removed == true) fail(HttpStatusCode.Gone, "removed")
            // Écrite sur un autre appareil depuis que cette modification a commencé : la personne choisit, rien n'est écrasé ni ignoré en silence.
            if (old != null && p.version != old.version && (p.version < old.version || (p.baseVersion != 0L && p.baseVersion != old.version))) fail(HttpStatusCode.Conflict, SyncPolicy.CONFLICT, listOf("${old.version}"))
            if (old == null) {
                if (cat?.hidden == true || sub?.hidden == true) fail(HttpStatusCode.UnprocessableEntity, "invalid_listing", listOf("category"))
                one("SELECT 1 FROM users WHERE id = ? FOR UPDATE", c.id) { 1 }
                if (one("SELECT count(*) FROM listings WHERE owner_id = ? AND removed_at IS NULL AND NOT expired", c.id) { it.getInt(1) }!! >= content.maxListings) fail(HttpStatusCode.Conflict, "too_many_listings", listOf("${content.maxListings}"))
            }
            // Renvoyer une version déjà reçue ne change rien : c'est ce qui rend les nouveaux essais sans danger.
            if (old == null || p.version > old.version) {
                if (media.isNotEmpty() && one("SELECT count(*) FROM media WHERE owner_id = ? AND id = ANY(?)", c.id, createArrayOf("uuid", media.toTypedArray())) { it.getInt(1) } != media.size) fail(HttpStatusCode.UnprocessableEntity, "invalid_listing", listOf("media"))
                val twin = one("SELECT 1 FROM listings WHERE owner_id = ? AND id <> ? AND removed_at IS NULL AND NOT expired AND NOT paused AND kind = ? AND category = ? AND search_title = ? AND price IS NOT DISTINCT FROM ?::bigint AND governorate = ? LIMIT 1", c.id, id, p.kind, p.categoryId, TextNormalizer.normalize(p.title), clean.priceMillimes.takeIf { l.hasPrice }, p.governorate) { 1 } != null
                val reasons = signals + listOfNotNull("DUPLICATE".takeIf { twin }, "ALL".takeIf { content.moderateAll && c.role < Role.MODERATOR })
                val moderation = if (reasons.isNotEmpty() || old?.moderation == Moderation.REJECTED || (old?.moderation == Moderation.PENDING && old.note == "reported")) Moderation.PENDING else Moderation.APPROVED
                val note = if (old?.note == "reported" && old.moderation == Moderation.PENDING) "reported" else reasons.joinToString(",")
                val price = clean.priceMillimes.takeIf { l.hasPrice }
                exec("""INSERT INTO listings (id, owner_id, version, kind, title, category, subcategory, governorate, condition, price_mode, sale_mode, price, old_price, quantity, delivery, warranty, payload, search_title, search_text, moderation, moderation_note, created_at, updated_at, delegation, min_quantity, expires_at)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?,?,?,?,?,?,?,?,?) ON CONFLICT (id) DO UPDATE SET version=excluded.version, kind=excluded.kind, title=excluded.title, category=excluded.category, subcategory=excluded.subcategory, governorate=excluded.governorate,
                    condition=excluded.condition, price_mode=excluded.price_mode, sale_mode=excluded.sale_mode, price=excluded.price, old_price=excluded.old_price, quantity=excluded.quantity, delivery=excluded.delivery, warranty=excluded.warranty, payload=excluded.payload,
                    search_title=excluded.search_title, search_text=excluded.search_text, moderation=excluded.moderation, moderation_note=excluded.moderation_note, paused=false, updated_at=excluded.updated_at, delegation=excluded.delegation, min_quantity=excluded.min_quantity, expires_at=excluded.expires_at, expired=false""",
                    id, c.id, p.version, p.kind, clean.title.trim(), p.categoryId, p.subcategoryId, p.governorate, p.condition, p.priceMode, p.saleMode, price, clean.oldPriceMillimes.takeIf { l.hasPrice }, p.quantity, p.delivery, p.warranty.isNotBlank(),
                    json.encodeToString(clean), TextNormalizer.normalize(p.title), words, moderation, note, now, now, p.delegation.ifEmpty { null }, p.minQuantity, now + content.listingDays * DAY)
                moved(id, (p.quantity ?: 0) - (old?.quantity ?: 0), p.quantity, if (old == null) "PUBLISH" else "EDIT", c.id)
                exec("DELETE FROM listing_media WHERE listing_id = ?", id); media.forEachIndexed { i, m -> exec("INSERT INTO listing_media VALUES (?, ?, ?)", id, m, i) }
            }
            one("$SELECT WHERE l.id = ?", now, id) { map(it, owner = true) }!!
        }
    }
    private class Old(val owner: UUID, val version: Long, val removed: Boolean, val moderation: Moderation, val note: String, val quantity: Long?)
    private fun Connection.moved(listing: UUID, delta: Long, after: Int?, reason: String, actor: UUID) { if (delta != 0L) exec("INSERT INTO inventory_movements (listing_id, delta, quantity_after, reason, actor_id, created_at) VALUES (?,?,?,?,?,?)", listing, delta.toInt(), after, reason, actor, clock.millis()) }

    suspend fun remove(c: Caller, id: UUID) = db.tx<Unit> {
        // Déjà supprimée ou jamais arrivée : le résultat voulu est atteint, un nouvel essai ne doit pas échouer.
        val owner = one("SELECT owner_id FROM listings WHERE id = ?", id) { it.uuid("owner_id") } ?: return@tx
        if (owner != c.id) fail(HttpStatusCode.Forbidden, "not_owner")
        exec("UPDATE listings SET removed_at = coalesce(removed_at, ?), updated_at = ? WHERE id = ?", clock.millis(), clock.millis(), id)
    }
    suspend fun pause(c: Caller, id: UUID, paused: Boolean) = db.tx<Unit> {
        if (exec("UPDATE listings SET paused = ?, updated_at = ? WHERE id = ? AND owner_id = ? AND removed_at IS NULL", paused, clock.millis(), id, c.id) == 0) notFound()
    }

    suspend fun search(q: SearchFilter, seller: UUID?, offset: Int, limit: Int): ListingPage {
        val now = clock.millis(); val where = StringBuilder(); val args = mutableListOf<Any?>()
        fun and(sql: String, vararg a: Any?) { where.append(" AND ").append(sql); args.addAll(a) }
        // La recherche normalise comme l'application : accents, hamza, chiffres arabes et article « ال ».
        val words = TextNormalizer.tokens(q.query).take(8).map(Synonyms::bare)
        for (w in words) {
            val same = Synonyms.of(w).map { "% $it %" }.toTypedArray(); val extra = " OR (' ' || l.search_text || ' ') LIKE ?".repeat(same.size)
            if (w.length >= 4 && w.none(Char::isDigit)) and("(l.search_text LIKE ? OR word_similarity(?, l.search_text) >= 0.5$extra)", "%$w%", w, *same) else and("((' ' || l.search_text) LIKE ?$extra)", "% $w%", *same)
        }
        if (q.kinds.isNotEmpty()) and("l.kind IN (${q.kinds.joinToString(",") { "?" }})", *q.kinds.toTypedArray())
        q.categoryId?.let { and("l.category = ?", it) }; q.subcategoryId?.let { and("l.subcategory = ?", it) }; q.governorate?.let { and("l.governorate = ?", it) }; q.delegation?.let { and("l.delegation = ?", it) }; if (q.inStockOnly) and("coalesce(l.quantity, 1) > 0")
        q.near?.let { p -> q.maxKm?.let { and("$KM <= ?", p.lat, p.lat, p.lon, it) } }; seller?.let { and("l.owner_id = ?", it) }
        q.minMillimes?.let { and("$PRICE >= ?", it) }; q.maxMillimes?.let { and("$PRICE <= ?", it) }
        when (q.condition) { SearchFilter.ConditionFilter.NEW -> and("l.condition = 'NEW'"); SearchFilter.ConditionFilter.USED -> and("l.condition <> 'NEW'"); else -> Unit }
        if (q.wholesaleOnly) and("l.sale_mode <> 'RETAIL'"); if (q.freeOnly) and("l.price_mode = 'FREE'"); if (q.negotiableOnly) and("l.price_mode = 'NEGOTIABLE'")
        if (q.deliveryOnly) and("l.delivery"); if (q.warrantyOnly) and("l.warranty"); if (q.promoOnly) and("l.old_price IS NOT NULL")
        val order = when (q.sort) {
            SortBy.PRICE_ASC -> "$PRICE ASC NULLS LAST, "; SortBy.PRICE_DESC -> "$PRICE DESC NULLS LAST, "; SortBy.NEWEST -> ""; SortBy.DISTANCE -> if (q.near == null) "" else "$KM ASC NULLS LAST, "
            SortBy.RELEVANCE -> "(l.promoted_until > ?) DESC, " + if (words.isEmpty()) "" else "word_similarity(?, l.search_title) DESC, "
        }
        if (q.sort == SortBy.RELEVANCE) { args += now; if (words.isNotEmpty()) args += words.joinToString(" ") }
        if (q.sort == SortBy.DISTANCE) q.near?.let { args.addAll(listOf(it.lat, it.lat, it.lon)) }
        val items = db.tx { list("$SELECT WHERE $PUBLIC_LISTING AND NOT u.blocked$where ORDER BY ${order}l.created_at DESC, l.id LIMIT ? OFFSET ?", now, *args.toTypedArray(), limit + 1, offset) { map(it) } }
        return ListingPage(items.take(limit), if (items.size > limit && offset + limit < MAX_OFFSET) offset + limit else null)
    }

    suspend fun get(id: UUID, viewer: Caller?, ip: String): RemoteListing = db.tx {
        val now = clock.millis()
        val (l, open) = one("$SELECT WHERE l.id = ? AND l.removed_at IS NULL AND NOT u.blocked", now, id) { map(it, owner = viewer?.id == it.uuid("owner_id")) to (!it.getBoolean("paused") && !it.getBoolean("expired") && it.getString("moderation") == "APPROVED") } ?: notFound()
        val mine = viewer?.id?.toString() == l.sellerId
        if (!open && !mine && (viewer?.role ?: Role.USER) < Role.SUPPORT) notFound()
        if (open && !mine) hit(id, "VIEW", viewer?.id?.toString() ?: ip)
        l
    }
    private fun Connection.hit(id: UUID, kind: String, viewer: String) { val day = (clock.millis() / DAY).toInt(); exec("INSERT INTO listing_hits VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING", id, kind, hmac(secret, "$viewer:$day").take(24), day) }

    suspend fun contact(c: Caller, id: UUID): ContactInfo {
        limits.check("contact:${c.id}", 40, DAY)
        return db.tx {
            val (owner, info) = one("SELECT l.owner_id, l.payload->>'phone' AS phone, l.payload->>'whatsapp' AS whatsapp FROM listings l JOIN users u ON u.id = l.owner_id WHERE l.id = ? AND $PUBLIC_LISTING AND NOT u.blocked", id) { it.uuid("owner_id") to ContactInfo(it.getString("phone"), it.getString("whatsapp")) } ?: notFound()
            with(Accounts) { if (areBlocked(c.id, owner)) fail(HttpStatusCode.Forbidden, "blocked_user") }
            if (owner != c.id) hit(id, "CONTACT", c.id.toString()); info
        }
    }

    suspend fun mine(c: Caller): List<RemoteListing> = db.tx { list("$SELECT WHERE l.owner_id = ? AND l.removed_at IS NULL ORDER BY l.updated_at DESC LIMIT 1000", clock.millis(), c.id) { map(it, owner = true) } }
    suspend fun stats(c: Caller): List<ListingStats> = db.tx {
        list("""SELECT l.id, (SELECT count(*) FROM listing_hits h WHERE h.listing_id = l.id AND kind = 'VIEW') AS v, (SELECT count(*) FROM listing_hits h WHERE h.listing_id = l.id AND kind = 'CONTACT') AS c,
            (SELECT count(*) FROM negotiations n WHERE n.listing_id = l.id) AS n FROM listings l WHERE owner_id = ? AND removed_at IS NULL""", c.id) { ListingStats(it.uuid("id").toString(), it.getInt("v"), it.getInt("c"), it.getInt("n")) }
    }

    suspend fun moderate(id: UUID, decision: Moderation, note: String): UUID = db.tx {
        val owner = one("UPDATE listings SET moderation = ?, moderation_note = ?, updated_at = ? WHERE id = ? AND removed_at IS NULL RETURNING owner_id, title", decision, note, clock.millis(), id) { it.uuid("owner_id") to it.getString("title") } ?: notFound()
        with(events) { emit(owner.first, EventType.LISTING, id.toString(), owner.second) }; owner.first
    }

    /** Met de côté les annonces arrivées au bout de leur durée et prévient leur auteur, qui peut les remettre en ligne. */
    suspend fun expire(): Int {
        val gone = db.tx { list("UPDATE listings SET expired = true, updated_at = ? WHERE id IN (SELECT id FROM listings WHERE removed_at IS NULL AND NOT expired AND expires_at < ? LIMIT 500 FOR UPDATE SKIP LOCKED) RETURNING owner_id, id, title", clock.millis(), clock.millis()) { Triple(it.uuid("owner_id"), it.uuid("id"), it.getString("title")) }
            .onEach { (o, id, t) -> with(events) { emit(o, EventType.LISTING, id.toString(), t) } } }
        events.wake(*gone.map { it.first }.distinct().toTypedArray()); return gone.size
    }

    // --- Favoris : la même liste sur tous les appareils du compte.
    suspend fun favorites(c: Caller): FavoritePage = db.tx {
        val items = list("SELECT * FROM favorites WHERE user_id = ? ORDER BY created_at DESC LIMIT 500", c.id) { FavoriteItem(it.uuid("listing_id").toString(), it.longOrNull("price_when_added"), it.getLong("created_at")) }
        FavoritePage(items, list("$SELECT JOIN favorites f ON f.listing_id = l.id AND f.user_id = ? WHERE $PUBLIC_LISTING AND NOT u.blocked", clock.millis(), c.id) { map(it) })
    }
    suspend fun favorite(c: Caller, id: UUID, r: FavoriteRequest?) = db.tx<Unit> {
        if (r == null) { exec("DELETE FROM favorites WHERE user_id = ? AND listing_id = ?", c.id, id); return@tx }
        one("SELECT 1 FROM listings l WHERE id = ? AND removed_at IS NULL", id) { 1 } ?: notFound()
        if (one("SELECT count(*) FROM favorites WHERE user_id = ?", c.id) { it.getInt(1) }!! >= 500) fail(HttpStatusCode.Conflict, "too_many")
        exec("INSERT INTO favorites VALUES (?,?,?,?) ON CONFLICT DO NOTHING", c.id, id, r.priceWhenAdded, r.addedAt.coerceIn(0, clock.millis()))
    }

    companion object {
        /** Distance à vol d'oiseau jusqu'au centre de la délégation, ou du gouvernorat : ni l'un ni l'autre n'est une adresse. */
        private const val KM = "(12742 * asin(sqrt(least(1, power(sin(radians(coalesce(d.lat, g.lat) - ?) / 2), 2) + cos(radians(?)) * cos(radians(coalesce(d.lat, g.lat))) * power(sin(radians(coalesce(d.lon, g.lon) - ?) / 2), 2)))))"
        const val MAX_OFFSET = 5000
        private const val PRICE = "(CASE WHEN l.price_mode = 'FREE' THEN 0 ELSE l.price END)"
        const val SELECT = """SELECT l.*, l.promoted_until > ? AS promoted, u.verified, u.phone AS owner_phone, u.blocked, (SELECT array_agg(media_id ORDER BY position) FROM listing_media m WHERE m.listing_id = l.id) AS media FROM listings l JOIN users u ON u.id = l.owner_id LEFT JOIN delegations d ON d.id = l.delegation LEFT JOIN governorates g ON g.id = l.governorate"""
        fun map(r: ResultSet, owner: Boolean = false): RemoteListing {
            val p = json.decodeFromString<ListingPayload>(r.getString("payload")).let { p ->
                val media = (r.getArray("media")?.array as? Array<*>)?.map { it.toString() }.orEmpty()
                if (owner) p.copy(media = media) else p.copy(phone = "", whatsapp = "", media = media) }
            return RemoteListing(p, r.uuid("owner_id").toString(), r.getBoolean("verified"), r.enum("moderation"), if (owner) r.getString("moderation_note") else "", r.getBoolean("paused"), r.getBoolean("promoted"), r.getLong("created_at"), r.getLong("updated_at"), r.getLong("expires_at"), r.getBoolean("expired"))
        }
    }
}

/** Images : décodées puis réécrites en JPEG. Aucun octet envoyé par un utilisateur n'est servi tel quel. */
class MediaStore(private val db: Db, private val dir: File, private val limits: RateLimiter, private val clock: Clock) {
    init { dir.mkdirs(); ImageIO.setUseCache(false) }

    suspend fun save(c: Caller, bytes: ByteArray): MediaUploaded {
        limits.check("media:${c.id}", 400, DAY)
        val id = UUID.randomUUID()
        val (w, h, size) = withContext(Dispatchers.IO) {
            val src = decode(bytes) ?: fail(HttpStatusCode.UnprocessableEntity, "bad_image")
            var total = 0L
            SIZES.forEach { (name, side, q) -> val f = file(id, name); f.parentFile.mkdirs(); val tmp = File(f.path + ".tmp"); write(scale(src, side), tmp, q); Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE); total += f.length() }
            Triple(src.width, src.height, total)
        }
        try { db.tx { exec("INSERT INTO media VALUES (?, ?, ?, ?, ?, ?)", id, c.id, size, w, h, clock.millis()) } } catch (e: Exception) { delete(listOf(id)); throw e }
        return MediaUploaded(id.toString())
    }
    fun file(id: UUID, size: String) = File(File(dir, id.toString().take(2)), "$id-$size.jpg")
    fun delete(ids: List<UUID>) = ids.forEach { id -> SIZES.forEach { file(id, it.first).delete() } }
    suspend fun owns(c: Caller, id: UUID) = db.tx { one("SELECT 1 FROM media WHERE id = ? AND owner_id = ?", id, c.id) { 1 } != null }

    /** Images envoyées mais jamais utilisées, ou dont l'annonce est supprimée depuis plus de 30 jours. */
    suspend fun cleanup() {
        val now = clock.millis()
        val ids = db.tx {
            exec("DELETE FROM listing_media WHERE listing_id IN (SELECT id FROM listings WHERE removed_at < ?)", now - 30 * DAY)
            list("DELETE FROM media m WHERE created_at < ? AND NOT EXISTS (SELECT 1 FROM listing_media x WHERE x.media_id = m.id) AND NOT EXISTS (SELECT 1 FROM messages g WHERE g.media_id = m.id) AND NOT EXISTS (SELECT 1 FROM advertisements a WHERE a.media_id = m.id) RETURNING id", now - 2 * DAY) { it.uuid("id") }
        }
        withContext(Dispatchers.IO) { delete(ids) }
    }

    private fun decode(bytes: ByteArray): BufferedImage? {
        val jpeg = bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte(); val png = bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()
        if (!jpeg && !png) return null
        return try {
            ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { s ->
                val r = ImageIO.getImageReaders(s).asSequence().firstOrNull() ?: return null
                try { r.input = s; val w = r.getWidth(0); val h = r.getHeight(0)
                    // Les dimensions sont lues avant le décodage : une « bombe » de quelques Ko ne remplit pas la mémoire.
                    if (w < 16 || h < 16 || w.toLong() * h > 40_000_000) null
                    else r.read(0, r.defaultReadParam.apply { val sub = max(1, max(w, h) / 4096); setSourceSubsampling(sub, sub, 0, 0) }) } finally { r.dispose() }
            }
        } catch (e: java.io.IOException) { null } catch (e: RuntimeException) { null }
    }
    private fun scale(b: BufferedImage, side: Int): BufferedImage {
        val k = minOf(1.0, side.toDouble() / max(b.width, b.height)); val w = (b.width * k).roundToInt().coerceAtLeast(1); val h = (b.height * k).roundToInt().coerceAtLeast(1)
        return BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also { o -> o.createGraphics().run { color = Color.WHITE; fillRect(0, 0, w, h); setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC); drawImage(b, 0, 0, w, h, null); dispose() } }
    }
    private fun write(b: BufferedImage, f: File, q: Float) { val w = ImageIO.getImageWritersByFormatName("jpeg").next(); try { ImageIO.createImageOutputStream(f.apply { delete() }).use { o -> w.output = o; w.write(null, IIOImage(b, null, null), w.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = q }) } } finally { w.dispose() } }

    companion object { const val MAX_BYTES = 12 * 1024 * 1024; private val SIZES = listOf(Triple("hd", 2048, .88f), Triple("m", 1200, .82f), Triple("t", 400, .78f)); val NAMES = SIZES.map { it.first }.toSet() }
}
