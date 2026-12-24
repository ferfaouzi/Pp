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

class Listings(private val db: Db, private val limits: RateLimiter, private val events: Events, private val catalog: Catalog, private val clock: Clock, private val secret: String) {

    suspend fun put(c: Caller, p: ListingPayload): RemoteListing {
        val id = uuid(p.id); val l = p.toListing()
        val problems = ListingValidator.validate(l).map { it.name } + buildList {
            fun long(name: String, v: String, max: Int) { if (v.length > max) add(name) }
            long("title", p.title, Api.MAX_TITLE); long("description", p.description, Api.MAX_DESCRIPTION); long("defects", p.defects, 500)
            mapOf("brand" to p.brand, "model" to p.model, "reference" to p.reference, "city" to p.city, "warranty" to p.warranty, "sellerName" to p.sellerName).forEach { (k, v) -> long(k, v, Api.MAX_SHORT) }
            if (p.attributes.size > 30 || p.attributes.any { catalog.attribute(it.key) == null || it.value.length > Api.MAX_SHORT }) add("attributes")
            if (p.tiers.size > 6) add("tiers"); if (p.media.size > Api.MAX_PHOTOS || p.media.toSet().size != p.media.size) add("media")
            if (catalog.category(p.categoryId) == null || (p.subcategoryId.isNotEmpty() && catalog.subcategory(p.categoryId, p.subcategoryId) == null)) add("category")
            if (Governorates.all.none { it.first == p.governorate }) add("governorate")
            if ((p.priceMillimes ?: 0) > Money.MAX_MILLIMES || (p.oldPriceMillimes ?: 0) > Money.MAX_MILLIMES) add("price")
            if ((p.quantity ?: 0) > 999_999) add("quantity"); if (p.version <= 0 || p.version > clock.millis() + DAY) add("version")
            if (p.whatsapp.isNotBlank() && ListingValidator.normalizePhone(p.whatsapp) == null) add("whatsapp")
        }
        if (problems.isNotEmpty()) fail(HttpStatusCode.UnprocessableEntity, "invalid_listing", problems)
        limits.check("listing:${c.id}", 200, DAY)
        val media = p.media.map(::uuid); val signals = RiskChecker.signals(l)
        val clean = p.copy(phone = ListingValidator.normalizePhone(p.phone)!!, whatsapp = ListingValidator.normalizePhone(p.whatsapp).orEmpty())
        val cat = catalog.category(p.categoryId); val sub = catalog.subcategory(p.categoryId, p.subcategoryId)
        val words = TextNormalizer.normalize(listOf(p.title, p.brand, p.model, p.reference, cat?.name?.all, sub?.name?.all, p.description, p.city, p.attributes.values.joinToString(" ")).joinToString(" "))
        val now = clock.millis()
        return db.tx {
            val old = one("SELECT owner_id, version, removed_at, moderation, moderation_note FROM listings WHERE id = ? FOR UPDATE", id) { Old(it.uuid("owner_id"), it.getLong("version"), it.longOrNull("removed_at") != null, it.enum("moderation"), it.getString("moderation_note")) }
            if (old != null && old.owner != c.id) fail(HttpStatusCode.Forbidden, "not_owner")
            if (old?.removed == true) fail(HttpStatusCode.Gone, "removed")
            // Renvoyer une version déjà reçue ne change rien : c'est ce qui rend les nouveaux essais sans danger.
            if (old == null || p.version > old.version) {
                if (media.isNotEmpty() && one("SELECT count(*) FROM media WHERE owner_id = ? AND id = ANY(?)", c.id, createArrayOf("uuid", media.toTypedArray())) { it.getInt(1) } != media.size) fail(HttpStatusCode.UnprocessableEntity, "invalid_listing", listOf("media"))
                val moderation = if (signals.isNotEmpty() || old?.moderation == Moderation.REJECTED || (old?.moderation == Moderation.PENDING && old.note == "reported")) Moderation.PENDING else Moderation.APPROVED
                val note = if (old?.note == "reported" && old.moderation == Moderation.PENDING) "reported" else signals.joinToString(",") { it.name }
                val price = clean.priceMillimes.takeIf { l.hasPrice }
                exec("""INSERT INTO listings (id, owner_id, version, kind, title, category, subcategory, governorate, condition, price_mode, sale_mode, price, old_price, quantity, delivery, warranty, payload, search_title, search_text, moderation, moderation_note, created_at, updated_at)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?,?,?,?,?,?) ON CONFLICT (id) DO UPDATE SET version=excluded.version, kind=excluded.kind, title=excluded.title, category=excluded.category, subcategory=excluded.subcategory, governorate=excluded.governorate,
                    condition=excluded.condition, price_mode=excluded.price_mode, sale_mode=excluded.sale_mode, price=excluded.price, old_price=excluded.old_price, quantity=excluded.quantity, delivery=excluded.delivery, warranty=excluded.warranty, payload=excluded.payload,
                    search_title=excluded.search_title, search_text=excluded.search_text, moderation=excluded.moderation, moderation_note=excluded.moderation_note, paused=false, updated_at=excluded.updated_at""",
                    id, c.id, p.version, p.kind, clean.title.trim(), p.categoryId, p.subcategoryId, p.governorate, p.condition, p.priceMode, p.saleMode, price, clean.oldPriceMillimes.takeIf { l.hasPrice }, p.quantity, p.delivery, p.warranty.isNotBlank(),
                    json.encodeToString(clean), TextNormalizer.normalize(p.title), words, moderation, note, now, now)
                exec("DELETE FROM listing_media WHERE listing_id = ?", id); media.forEachIndexed { i, m -> exec("INSERT INTO listing_media VALUES (?, ?, ?)", id, m, i) }
            }
            one("$SELECT WHERE l.id = ?", now, id) { map(it, owner = true) }!!
        }
    }
    private class Old(val owner: UUID, val version: Long, val removed: Boolean, val moderation: Moderation, val note: String)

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
        val words = TextNormalizer.tokens(q.query).take(8).map { if (it.startsWith("ال") && it.length > 4) it.drop(2) else it }
        for (w in words) if (w.length >= 4 && w.none(Char::isDigit)) and("(l.search_text LIKE ? OR word_similarity(?, l.search_text) >= 0.5)", "%$w%", w) else and("(' ' || l.search_text) LIKE ?", "% $w%")
        if (q.kinds.isNotEmpty()) and("l.kind IN (${q.kinds.joinToString(",") { "?" }})", *q.kinds.toTypedArray())
        q.categoryId?.let { and("l.category = ?", it) }; q.subcategoryId?.let { and("l.subcategory = ?", it) }; q.governorate?.let { and("l.governorate = ?", it) }; seller?.let { and("l.owner_id = ?", it) }
        q.minMillimes?.let { and("$PRICE >= ?", it) }; q.maxMillimes?.let { and("$PRICE <= ?", it) }
        when (q.condition) { SearchFilter.ConditionFilter.NEW -> and("l.condition = 'NEW'"); SearchFilter.ConditionFilter.USED -> and("l.condition <> 'NEW'"); else -> Unit }
        if (q.wholesaleOnly) and("l.sale_mode <> 'RETAIL'"); if (q.freeOnly) and("l.price_mode = 'FREE'"); if (q.negotiableOnly) and("l.price_mode = 'NEGOTIABLE'")
        if (q.deliveryOnly) and("l.delivery"); if (q.warrantyOnly) and("l.warranty"); if (q.promoOnly) and("l.old_price IS NOT NULL")
        val order = when (q.sort) {
            SortBy.PRICE_ASC -> "$PRICE ASC NULLS LAST, "; SortBy.PRICE_DESC -> "$PRICE DESC NULLS LAST, "; SortBy.NEWEST -> ""
            SortBy.RELEVANCE -> "(l.promoted_until > ?) DESC, " + if (words.isEmpty()) "" else "word_similarity(?, l.search_title) DESC, "
        }
        if (q.sort == SortBy.RELEVANCE) { args += now; if (words.isNotEmpty()) args += words.joinToString(" ") }
        val items = db.tx { list("$SELECT WHERE $PUBLIC_LISTING AND NOT u.blocked$where ORDER BY ${order}l.created_at DESC, l.id LIMIT ? OFFSET ?", now, *args.toTypedArray(), limit + 1, offset) { map(it) } }
        return ListingPage(items.take(limit), if (items.size > limit && offset + limit < MAX_OFFSET) offset + limit else null)
    }

    suspend fun get(id: UUID, viewer: Caller?, ip: String): RemoteListing = db.tx {
        val now = clock.millis()
        val (l, open) = one("$SELECT WHERE l.id = ? AND l.removed_at IS NULL AND NOT u.blocked", now, id) { map(it, owner = viewer?.id == it.uuid("owner_id")) to (!it.getBoolean("paused") && it.getString("moderation") == "APPROVED") } ?: notFound()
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

    companion object {
        const val MAX_OFFSET = 5000
        private const val PRICE = "(CASE WHEN l.price_mode = 'FREE' THEN 0 ELSE l.price END)"
        const val SELECT = """SELECT l.*, l.promoted_until > ? AS promoted, u.verified, u.phone AS owner_phone, u.blocked, (SELECT array_agg(media_id ORDER BY position) FROM listing_media m WHERE m.listing_id = l.id) AS media FROM listings l JOIN users u ON u.id = l.owner_id"""
        fun map(r: ResultSet, owner: Boolean = false): RemoteListing {
            val p = json.decodeFromString<ListingPayload>(r.getString("payload")).let { p ->
                val media = (r.getArray("media")?.array as? Array<*>)?.map { it.toString() }.orEmpty()
                if (owner) p.copy(media = media) else p.copy(phone = "", whatsapp = "", media = media) }
            return RemoteListing(p, r.uuid("owner_id").toString(), r.getBoolean("verified"), r.enum("moderation"), if (owner) r.getString("moderation_note") else "", r.getBoolean("paused"), r.getBoolean("promoted"), r.getLong("created_at"), r.getLong("updated_at"))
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
            list("DELETE FROM media m WHERE created_at < ? AND NOT EXISTS (SELECT 1 FROM listing_media x WHERE x.media_id = m.id) AND NOT EXISTS (SELECT 1 FROM messages g WHERE g.media_id = m.id) RETURNING id", now - 2 * DAY) { it.uuid("id") }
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
