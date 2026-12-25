package tn.tunisoum.server

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import tn.tunisoum.domain.*
import java.net.URI
import java.sql.Connection
import java.sql.ResultSet
import java.time.Clock
import java.util.UUID

/** Permissions lues en base : changer un droit ne demande pas de nouvelle version du serveur. */
enum class Permission { STATS, LISTINGS_READ, USERS_READ, REPORTS, ORDERS_READ, LISTINGS_MODERATE, USERS_BLOCK, LISTINGS_PROMOTE, USERS_VERIFY, ORDERS_SETTLE, AUDIT, EXPORT, CATEGORIES, ADS, SETTINGS, ROLES }

/** Réglages, catalogue et permissions : gardés en mémoire, relus après chaque modification et chaque minute (autre serveur). */
class Content(private val db: Db, private val packaged: Catalog, private val clock: Clock) {
    @Volatile var catalog: Catalog = packaged; private set
    @Volatile private var settings: Map<String, String> = emptyMap()
    @Volatile private var granted: Map<Role, Set<Permission>> = emptyMap()

    val listingDays get() = settings["listing_days"]?.toIntOrNull() ?: 60
    val moderateAll get() = settings["moderate_all"] == "1"
    val maxListings get() = settings["max_listings"]?.toIntOrNull() ?: 200
    val announcement get() = settings["announcement"].orEmpty()
    fun can(role: Role, p: Permission) = role == Role.SUPERADMIN || p in granted[role].orEmpty()

    /** Lieux et rubriques d'origine. Les noms changés par l'administration ne sont pas remplacés au redémarrage. */
    suspend fun seed() = db.tx<Unit> {
        lock(727275)
        Governorates.all.forEach { (id, n) -> val c = Delegations.governorateCenter(id)!!; exec("INSERT INTO governorates VALUES (?,?,?,?,?,?) ON CONFLICT (id) DO UPDATE SET lat = excluded.lat, lon = excluded.lon", id, n.fr, n.ar, n.en, c.lat, c.lon) }
        Delegations.all.forEach { d -> exec("INSERT INTO delegations VALUES (?,?,?,?,?,?) ON CONFLICT (id) DO UPDATE SET name_fr = excluded.name_fr, name_ar = excluded.name_ar, lat = excluded.lat, lon = excluded.lon", d.id, d.governorate, d.fr, d.ar, d.center.lat, d.center.lon) }
        packaged.categories.forEachIndexed { i, c ->
            exec("INSERT INTO categories VALUES (?,?,?,?,?,?::jsonb,?,?,false,?) ON CONFLICT (id) DO NOTHING", c.id, c.icon, c.name.fr, c.name.ar, c.name.en, strings(c.attributes), c.photoGuide, i, clock.millis())
            c.subcategories.forEachIndexed { j, s -> exec("INSERT INTO subcategories VALUES (?,?,?,?,?,?::jsonb,?,?,false,?) ON CONFLICT (category_id, id) DO NOTHING", c.id, s.id, s.name.fr, s.name.ar, s.name.en, strings(s.attributes), s.photoGuide, j, clock.millis()) }
        }
    }
    private val texts = ListSerializer(String.serializer())
    private fun strings(l: List<String>) = json.encodeToString(texts, l)
    private fun ResultSet.name() = LocalizedText(getString("name_fr"), getString("name_ar"), getString("name_en"))

    suspend fun load() = db.tx<Unit> {
        settings = list("SELECT key, value FROM settings") { it.getString(1) to it.getString(2) }.toMap()
        granted = list("SELECT role_id, permission_id FROM role_permissions") { it.getString(1) to it.getString(2) }.mapNotNull { (r, p) -> Permission.entries.find { it.name == p }?.let { Role.valueOf(r) to it } }.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
        val subs = list("SELECT * FROM subcategories ORDER BY position, id") { it.getString("category_id") to Subcategory(it.getString("id"), it.name(), json.decodeFromString(texts, it.getString("attributes")), it.getString("photo_guide"), it.getBoolean("hidden")) }.groupBy({ it.first }, { it.second })
        val cats = list("SELECT * FROM categories ORDER BY position, id") { val id = it.getString("id"); Category(id, it.getString("icon"), it.name(), subs[id].orEmpty(), json.decodeFromString(texts, it.getString("attributes")), it.getString("photo_guide"), it.getBoolean("hidden")) }
        this@Content.catalog = packaged.copy(version = packaged.version * 100_000 + (settings["catalog_version"]?.toIntOrNull() ?: 0), categories = cats)
    }

    @Serializable data class CategoryEdit(val name: LocalizedText, val icon: String = "", val attributes: List<String> = emptyList(), val hidden: Boolean = false, val position: Int = 0)
    fun checkEdit(id: String, e: CategoryEdit) {
        val bad = buildList { if (!Regex("[a-z0-9_]{2,30}").matches(id)) add("id"); if (listOf(e.name.fr, e.name.ar, e.name.en).any { it.isBlank() || it.length > 60 }) add("name"); if (e.attributes.size > 15 || e.attributes.any { packaged.attribute(it) == null }) add("attributes"); if (e.position !in 0..999) add("position"); if (e.icon.length > 30) add("icon") }
        if (bad.isNotEmpty()) fail(HttpStatusCode.UnprocessableEntity, "invalid", bad)
    }
    fun Connection.saveCategory(id: String, e: CategoryEdit) { exec("""INSERT INTO categories VALUES (?,?,?,?,?,?::jsonb,'default',?,?,?) ON CONFLICT (id) DO UPDATE SET icon = excluded.icon, name_fr = excluded.name_fr, name_ar = excluded.name_ar, name_en = excluded.name_en, attributes = excluded.attributes,
        position = excluded.position, hidden = excluded.hidden, updated_at = excluded.updated_at""", id, e.icon.ifBlank { "misc" }, e.name.fr.trim(), e.name.ar.trim(), e.name.en.trim(), strings(e.attributes), e.position, e.hidden, clock.millis()); bump() }
    fun Connection.saveSubcategory(category: String, id: String, e: CategoryEdit) {
        one("SELECT 1 FROM categories WHERE id = ?", category) { 1 } ?: notFound()
        exec("""INSERT INTO subcategories VALUES (?,?,?,?,?,?::jsonb,NULL,?,?,?) ON CONFLICT (category_id, id) DO UPDATE SET name_fr = excluded.name_fr, name_ar = excluded.name_ar, name_en = excluded.name_en, attributes = excluded.attributes,
            position = excluded.position, hidden = excluded.hidden, updated_at = excluded.updated_at""", category, id, e.name.fr.trim(), e.name.ar.trim(), e.name.en.trim(), strings(e.attributes), e.position, e.hidden, clock.millis()); bump() }
    private fun Connection.bump() { exec("INSERT INTO settings (key, value, updated_at) VALUES ('catalog_version', '1', ?) ON CONFLICT (key) DO UPDATE SET value = (settings.value::int + 1)::text, updated_at = excluded.updated_at", clock.millis()) }

    @Serializable data class SettingsEdit(val listingDays: Int, val moderateAll: Boolean, val maxListings: Int, val announcement: String = "")
    fun current() = SettingsEdit(listingDays, moderateAll, maxListings, announcement)
    fun Connection.saveSettings(c: Caller, s: SettingsEdit) {
        val bad = buildList { if (s.listingDays !in 7..365) add("listingDays"); if (s.maxListings !in 1..10_000) add("maxListings"); if (s.announcement.length > 300) add("announcement") }
        if (bad.isNotEmpty()) fail(HttpStatusCode.UnprocessableEntity, "invalid", bad)
        mapOf("listing_days" to "${s.listingDays}", "moderate_all" to if (s.moderateAll) "1" else "0", "max_listings" to "${s.maxListings}", "announcement" to s.announcement.trim()).forEach { (k, v) ->
            exec("INSERT INTO settings VALUES (?,?,?,?) ON CONFLICT (key) DO UPDATE SET value = excluded.value, updated_by = excluded.updated_by, updated_at = excluded.updated_at", k, v, c.id, clock.millis()) }
    }
}

@Serializable data class AdEdit(val title: String, val body: String = "", val url: String = "", val mediaId: String? = null, val category: String = "", val governorate: String = "", val startsAt: Long, val endsAt: Long, val active: Boolean = true)
@Serializable data class AdminAd(val id: String, val ad: AdEdit, val views: Int, val clicks: Int, val updatedAt: Long)

/** Publicités placées par l'administration. Aucun ciblage par personne : seulement une rubrique ou un gouvernorat. */
class Ads(private val db: Db, private val content: Content, private val clock: Clock, private val secret: String) {
    private fun Connection.hit(id: UUID, kind: String, viewer: String) { val day = (clock.millis() / DAY).toInt(); exec("INSERT INTO advertisement_hits VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING", id, kind, hmac(secret, "ad:$viewer:$day").take(24), day) }

    suspend fun shown(category: String?, governorate: String?, viewer: String): List<Ad> = db.tx {
        val now = clock.millis()
        list("SELECT * FROM advertisements WHERE active AND starts_at <= ? AND ends_at > ? AND (category IS NULL OR category = ?) AND (governorate IS NULL OR governorate = ?) ORDER BY created_at DESC LIMIT 5", now, now, category, governorate) {
            Ad(it.uuid("id").toString(), it.getString("title"), it.getString("body"), it.getString("url"), it.getString("media_id"), it.getString("category").orEmpty(), it.getString("governorate").orEmpty()) }.onEach { hit(uuid(it.id), "VIEW", viewer) }
    }
    suspend fun click(id: UUID, viewer: String) = db.tx<Unit> { one("SELECT 1 FROM advertisements WHERE id = ?", id) { 1 } ?: notFound(); hit(id, "CLICK", viewer) }

    suspend fun all(offset: Int): List<AdminAd> = db.tx {
        list("SELECT a.*, (SELECT count(*) FROM advertisement_hits h WHERE h.advertisement_id = a.id AND kind = 'VIEW') AS v, (SELECT count(*) FROM advertisement_hits h WHERE h.advertisement_id = a.id AND kind = 'CLICK') AS c FROM advertisements a ORDER BY created_at DESC LIMIT 100 OFFSET ?", offset) {
            AdminAd(it.uuid("id").toString(), AdEdit(it.getString("title"), it.getString("body"), it.getString("url"), it.getString("media_id"), it.getString("category").orEmpty(), it.getString("governorate").orEmpty(), it.getLong("starts_at"), it.getLong("ends_at"), it.getBoolean("active")), it.getInt("v"), it.getInt("c"), it.getLong("updated_at")) }
    }
    fun Connection.save(c: Caller, id: UUID, a: AdEdit) {
        val bad = buildList {
            if (a.title.isBlank() || a.title.length > 80) add("title"); if (a.body.length > 200) add("body"); if (a.endsAt <= a.startsAt) add("dates")
            if (a.url.isNotBlank() && (a.url.length > 300 || !a.url.startsWith("https://") || runCatching { URI(a.url).host }.getOrNull().isNullOrBlank())) add("url")
            if (a.category.isNotBlank() && content.catalog.category(a.category) == null) add("category"); if (a.governorate.isNotBlank() && Governorates.all.none { it.first == a.governorate }) add("governorate")
        }
        if (bad.isNotEmpty()) fail(HttpStatusCode.UnprocessableEntity, "invalid", bad)
        val m = a.mediaId?.ifBlank { null }?.let(::uuid); if (m != null && one("SELECT 1 FROM media WHERE id = ?", m) { 1 } == null) fail(HttpStatusCode.UnprocessableEntity, "invalid", listOf("media"))
        exec("""INSERT INTO advertisements VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT (id) DO UPDATE SET title = excluded.title, body = excluded.body, url = excluded.url, media_id = excluded.media_id, category = excluded.category, governorate = excluded.governorate,
            starts_at = excluded.starts_at, ends_at = excluded.ends_at, active = excluded.active, updated_at = excluded.updated_at""", id, a.title.trim(), a.body.trim(), a.url.trim(), m, a.category.ifBlank { null }, a.governorate.ifBlank { null }, a.startsAt, a.endsAt, a.active, c.id, clock.millis(), clock.millis())
    }
}
