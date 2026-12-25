package tn.tunisoum.server

import io.ktor.http.HttpStatusCode
import kotlinx.serialization.Serializable
import tn.tunisoum.domain.*
import java.sql.Connection
import java.time.Clock
import java.util.UUID

@Serializable data class AdminUser(val id: String, val phone: String?, val name: String, val role: Role, val type: AccountType, val verified: Boolean, val blocked: Boolean, val listings: Int, val reports: Int, val createdAt: Long, val phoneVerified: Boolean = true)
@Serializable data class AdminReport(val id: String, val target: ReportTarget, val targetId: String, val label: String, val reason: ReportReason, val details: String, val reporter: String, val createdAt: Long)
@Serializable data class AdminOrder(val id: String, val title: String, val quantity: Int, val totalMillimes: Long, val status: OrderStatus, val buyer: String, val seller: String, val events: List<OrderEvent>, val updatedAt: Long)
@Serializable data class AuditEntry(val actor: String, val action: String, val target: String, val details: String, val at: Long)
@Serializable data class AdminStats(val users: Int, val newUsers7d: Int, val blockedUsers: Int, val activeListings: Int, val pendingListings: Int, val openReports: Int, val negotiations: Int, val acceptedNegotiations: Int, val orders: Int, val disputes: Int, val receivedMillimes: Long, val messages: Int,
    val expiredListings: Int = 0, val openNegotiations: Int = 0, val favorites: Int = 0, val activeAds: Int = 0, val unverifiedPhones: Int = 0)
@Serializable data class RoleRights(val role: Role, val permissions: List<Permission>)
class Page(val limit: Int = 100, val offset: Int = 0)
@Serializable data class ModerateRequest(val decision: Moderation, val note: String = "")
@Serializable data class BlockRequest(val blocked: Boolean, val reason: String = "")
@Serializable data class VerifyRequest(val verified: Boolean)
@Serializable data class RoleRequest(val role: Role)
@Serializable data class PromoteRequest(val days: Int, val note: String = "")
@Serializable data class ResolveRequest(val resolution: String)
@Serializable data class DisputeRequest(val status: OrderStatus, val note: String)

/** Chaque action d'administration vérifie le rôle et laisse une trace dans audit_log, dans la même transaction. */
class Admin(private val db: Db, private val listings: Listings, private val events: Events, private val content: Content, private val ads: Ads, private val clock: Clock) {
    private fun need(c: Caller, p: Permission) { if (!content.can(c.role, p)) fail(HttpStatusCode.Forbidden, "forbidden") }
    private fun Connection.audit(c: Caller, action: String, target: Any, details: String = "") = exec("INSERT INTO audit_logs (actor_id, action, target, details, created_at) VALUES (?,?,?,?,?)", c.id, action, target.toString(), details.take(500), clock.millis())

    suspend fun stats(c: Caller): AdminStats { need(c, Permission.STATS); return db.tx {
        fun n(sql: String, vararg a: Any?) = one("SELECT count(*) FROM $sql", *a) { it.getInt(1) }!!
        AdminStats(n("users WHERE deleted_at IS NULL"), n("users WHERE created_at > ?", clock.millis() - 7 * DAY), n("users WHERE blocked"), n("listings l WHERE ${Accounts.PUBLIC_LISTING}"), n("listings WHERE moderation = 'PENDING' AND removed_at IS NULL"), n("reports WHERE status = 'OPEN'"),
            n("negotiations"), n("negotiations WHERE status = 'ACCEPTED'"), n("orders"), n("orders WHERE status = 'DISPUTED'"), one("SELECT coalesce(sum(unit * quantity), 0) FROM orders WHERE status = 'RECEIVED'") { it.getLong(1) }!!, n("messages"),
            n("listings WHERE expired AND removed_at IS NULL"), n("negotiations WHERE status IN ('PENDING', 'COUNTERED') AND expires_at > ?", clock.millis()), n("favorites"), n("advertisements WHERE active AND starts_at <= ? AND ends_at > ?", clock.millis(), clock.millis()), n("users WHERE NOT phone_verified AND deleted_at IS NULL"))
    } }
    suspend fun listings(c: Caller, m: Moderation?, q: String, expired: Boolean = false, page: Page = Page()): List<RemoteListing> { need(c, Permission.LISTINGS_READ); return db.tx {
        list("${Listings.SELECT} WHERE l.removed_at IS NULL AND (?::text IS NULL OR l.moderation = ?) AND (? = '' OR l.search_text LIKE ?) AND (NOT ? OR l.expired) ORDER BY l.updated_at DESC LIMIT ? OFFSET ?", clock.millis(), m?.name, m?.name, q, "%${TextNormalizer.normalize(q)}%", expired, page.limit, page.offset) { Listings.map(it, owner = true) } } }
    suspend fun moderate(c: Caller, id: UUID, r: ModerateRequest) { need(c, Permission.LISTINGS_MODERATE)
        if (r.decision == Moderation.REJECTED && r.note.isBlank()) fail(HttpStatusCode.UnprocessableEntity, "reason_required")
        val owner = listings.moderate(id, r.decision, r.note.trim().take(300)); db.tx { audit(c, "MODERATE_${r.decision}", id, r.note) }; events.wake(owner) }
    /** Mise en avant accordée par l'administration. Aucun paiement n'est encaissé ni supposé ici. */
    suspend fun promote(c: Caller, id: UUID, r: PromoteRequest) { need(c, Permission.LISTINGS_PROMOTE); if (r.days !in setOf(0, 7, 15, 30)) fail(HttpStatusCode.UnprocessableEntity, "invalid", listOf("days"))
        db.tx { if (exec("UPDATE listings SET promoted_until = ? WHERE id = ? AND removed_at IS NULL", if (r.days == 0) 0L else clock.millis() + r.days * DAY, id) == 0) notFound(); audit(c, "PROMOTE_${r.days}", id, r.note) } }

    suspend fun users(c: Caller, q: String, page: Page = Page()): List<AdminUser> { need(c, Permission.USERS_READ); return db.tx {
        list("""SELECT u.*, (SELECT count(*) FROM listings l WHERE l.owner_id = u.id AND removed_at IS NULL) AS listings, (SELECT count(*) FROM reports r WHERE status = 'OPEN' AND ((target = 'USER' AND target_id = u.id) OR (target = 'LISTING' AND target_id IN (SELECT id FROM listings WHERE owner_id = u.id)))) AS reports
            FROM users u WHERE deleted_at IS NULL AND (? = '' OR strpos(coalesce(phone, ''), ?) > 0 OR strpos(lower(name || ' ' || shop), lower(?)) > 0) ORDER BY created_at DESC LIMIT ? OFFSET ?""", q, q, q, page.limit, page.offset) {
            AdminUser(it.uuid("id").toString(), it.getString("phone"), Accounts.nameOf(it), it.enum("role"), it.enum("type"), it.getBoolean("verified"), it.getBoolean("blocked"), it.getInt("listings"), it.getInt("reports"), it.getLong("created_at"), it.getBoolean("phone_verified")) } } }
    private fun Connection.target(c: Caller, id: UUID): Role { val r = one("SELECT role FROM users WHERE id = ? AND deleted_at IS NULL FOR UPDATE", id) { it.enum<Role>("role") } ?: notFound(); if (id == c.id || r >= c.role) fail(HttpStatusCode.Forbidden, "forbidden"); return r }
    suspend fun block(c: Caller, id: UUID, r: BlockRequest) { need(c, Permission.USERS_BLOCK); db.tx { target(c, id); exec("UPDATE users SET blocked = ? WHERE id = ?", r.blocked, id); if (r.blocked) exec("DELETE FROM sessions WHERE user_id = ?", id); audit(c, if (r.blocked) "BLOCK" else "UNBLOCK", id, r.reason) } }
    suspend fun verify(c: Caller, id: UUID, r: VerifyRequest) { need(c, Permission.USERS_VERIFY); db.tx { if (exec("UPDATE users SET verified = ? WHERE id = ? AND deleted_at IS NULL", r.verified, id) == 0) notFound(); audit(c, if (r.verified) "VERIFY" else "UNVERIFY", id) } }
    suspend fun role(c: Caller, id: UUID, r: RoleRequest) { need(c, Permission.ROLES); if (r.role == Role.SUPERADMIN) fail(HttpStatusCode.Forbidden, "forbidden"); db.tx { target(c, id); exec("UPDATE users SET role = ? WHERE id = ?", r.role, id); audit(c, "ROLE_${r.role}", id) } }

    suspend fun reports(c: Caller, page: Page = Page()): List<AdminReport> { need(c, Permission.REPORTS); return db.tx {
        list("""SELECT r.*, u.phone, coalesce((SELECT title FROM listings l WHERE l.id = r.target_id), (SELECT name || ' ' || shop FROM users x WHERE x.id = r.target_id), '') AS label FROM reports r JOIN users u ON u.id = r.reporter_id WHERE status = 'OPEN' ORDER BY r.created_at LIMIT ? OFFSET ?""", page.limit, page.offset) {
            AdminReport(it.uuid("id").toString(), it.enum("target"), it.uuid("target_id").toString(), it.getString("label").trim(), it.enum("reason"), it.getString("details"), it.getString("phone").orEmpty(), it.getLong("created_at")) } } }
    suspend fun resolve(c: Caller, id: UUID, r: ResolveRequest) { need(c, Permission.REPORTS); if (r.resolution.isBlank()) fail(HttpStatusCode.UnprocessableEntity, "reason_required")
        db.tx { if (exec("UPDATE reports SET status = 'CLOSED', resolution = ?, handled_at = ? WHERE id = ? AND status = 'OPEN'", r.resolution.take(500), clock.millis(), id) == 0) notFound(); audit(c, "REPORT_CLOSED", id, r.resolution) } }

    suspend fun orders(c: Caller, status: OrderStatus?, page: Page = Page()): List<AdminOrder> { need(c, Permission.ORDERS_READ); return db.tx {
        list("SELECT o.*, b.phone AS bp, s.phone AS sp FROM orders o JOIN users b ON b.id = o.buyer_id JOIN users s ON s.id = o.seller_id WHERE (?::text IS NULL OR o.status = ?) ORDER BY o.updated_at DESC LIMIT ? OFFSET ?", status?.name, status?.name, page.limit, page.offset) {
            AdminOrder(it.uuid("id").toString(), it.getString("listing_title"), it.getInt("quantity"), it.getLong("unit") * it.getInt("quantity"), it.enum("status"), it.getString("bp").orEmpty(), it.getString("sp").orEmpty(), json.decodeFromString(it.getString("events")), it.getLong("updated_at")) } } }
    suspend fun settle(c: Caller, id: UUID, r: DisputeRequest) { need(c, Permission.ORDERS_SETTLE)
        if (r.status != OrderStatus.RECEIVED && r.status != OrderStatus.CANCELLED) fail(HttpStatusCode.UnprocessableEntity, "invalid", listOf("status")); if (r.note.isBlank()) fail(HttpStatusCode.UnprocessableEntity, "reason_required")
        val people = db.tx {
            val (ev, title, who) = one("SELECT * FROM orders WHERE id = ? AND status = 'DISPUTED' FOR UPDATE", id) { Triple(json.decodeFromString<List<OrderEvent>>(it.getString("events")), it.getString("listing_title"), listOf(it.uuid("buyer_id"), it.uuid("seller_id"))) } ?: notFound()
            exec("UPDATE orders SET status = ?, events = ?::jsonb, updated_at = ? WHERE id = ?", r.status, json.encodeToString(ev + OrderEvent("SETTLED_${r.status}", null, r.note.trim().take(500), clock.millis())), clock.millis(), id)
            who.forEach { with(events) { emit(it, EventType.ORDER, id.toString(), title) } }; audit(c, "DISPUTE_${r.status}", id, r.note); who
        }
        events.wake(*people.toTypedArray()) }
    suspend fun audit(c: Caller, page: Page = Page()): List<AuditEntry> { need(c, Permission.AUDIT); return db.tx { list("SELECT a.*, u.phone FROM audit_logs a JOIN users u ON u.id = a.actor_id ORDER BY id DESC LIMIT ? OFFSET ?", page.limit, page.offset) { AuditEntry(it.getString("phone").orEmpty(), it.getString("action"), it.getString("target"), it.getString("details"), it.getLong("created_at")) } } }

    // --- Catalogue, publicités, réglages et droits
    fun catalog(c: Caller): Catalog { need(c, Permission.CATEGORIES); return content.catalog }
    suspend fun category(c: Caller, id: String, sub: String?, e: Content.CategoryEdit) { need(c, Permission.CATEGORIES); content.checkEdit(sub ?: id, e)
        db.tx { with(content) { if (sub == null) saveCategory(id, e) else saveSubcategory(id, sub, e) }; audit(c, "CATEGORY", if (sub == null) id else "$id/$sub", e.name.fr + if (e.hidden) " (masquée)" else "") }; content.load() }
    suspend fun ads(c: Caller, page: Page): List<AdminAd> { need(c, Permission.ADS); return ads.all(page.offset) }
    suspend fun ad(c: Caller, id: UUID, a: AdEdit) { need(c, Permission.ADS); db.tx { with(ads) { save(c, id, a) }; audit(c, if (a.active) "AD" else "AD_STOPPED", id, a.title) } }
    fun settings(c: Caller): Content.SettingsEdit { need(c, Permission.SETTINGS); return content.current() }
    suspend fun settings(c: Caller, s: Content.SettingsEdit) { need(c, Permission.SETTINGS); db.tx { with(content) { saveSettings(c, s) }; audit(c, "SETTINGS", "settings", json.encodeToString(s)) }; content.load() }
    /** Ce que la personne connectée peut faire : la page n'affiche que cela, et le serveur le vérifie de toute façon. */
    fun rights(c: Caller): RoleRights { if (c.role == Role.USER) fail(HttpStatusCode.Forbidden, "forbidden"); return RoleRights(c.role, Permission.entries.filter { content.can(c.role, it) }) }
    fun roles(c: Caller): List<RoleRights> { need(c, Permission.ROLES); return Role.entries.filter { it != Role.USER }.map { r -> RoleRights(r, Permission.entries.filter { content.can(r, it) }) } }
    suspend fun roles(c: Caller, r: RoleRights) { need(c, Permission.ROLES); if (r.role == Role.USER || r.role == Role.SUPERADMIN || Permission.ROLES in r.permissions) fail(HttpStatusCode.Forbidden, "forbidden")
        db.tx { exec("DELETE FROM role_permissions WHERE role_id = ?", r.role); r.permissions.toSet().forEach { exec("INSERT INTO role_permissions VALUES (?, ?)", r.role, it) }; audit(c, "PERMISSIONS", r.role, r.permissions.joinToString(",")) }; content.load() }

    suspend fun csv(c: Caller, what: String): String { need(c, Permission.EXPORT)
        val sql = when (what) {
            "users" -> "SELECT id, phone, name, shop, type, role, verified, blocked, governorate, city, to_timestamp(created_at/1000) AS created FROM users WHERE deleted_at IS NULL ORDER BY created_at"
            "listings" -> "SELECT id, owner_id, kind, title, category, subcategory, governorate, price::numeric/1000 AS price_tnd, quantity, moderation, paused, to_timestamp(created_at/1000) AS created FROM listings WHERE removed_at IS NULL ORDER BY created_at"
            "orders" -> "SELECT id, listing_title, buyer_id, seller_id, quantity, unit::numeric/1000 AS unit_tnd, (unit*quantity)::numeric/1000 AS total_tnd, status, delivery, to_timestamp(created_at/1000) AS created FROM orders ORDER BY created_at"
            else -> notFound() }
        return db.tx { audit(c, "EXPORT", what)
            prepareStatement(sql).use { s -> s.executeQuery().use { r -> buildString {
                val n = r.metaData.columnCount; append('\uFEFF').append((1..n).joinToString(";") { r.metaData.getColumnLabel(it) }).append("\r\n")
                while (r.next()) append((1..n).joinToString(";") { cell(r.getString(it).orEmpty()) }).append("\r\n")
            } } } }
    }
    companion object {
        /** Excel exécute une cellule qui commence par = + - @ : une apostrophe la garde en texte. */
        fun cell(v: String): String { val safe = if (v.isNotEmpty() && v[0] in "=+-@\t\r" && v.toBigDecimalOrNull() == null) "'$v" else v; return if (safe.any { it in ";\"\n\r" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe }
    }
}
