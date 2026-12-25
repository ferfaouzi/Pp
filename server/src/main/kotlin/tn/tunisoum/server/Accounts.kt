package tn.tunisoum.server

import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import tn.tunisoum.domain.*
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.sql.Connection
import java.sql.ResultSet
import java.time.Clock
import java.time.Duration
import java.util.UUID

interface SmsSender { suspend fun send(phone: String, text: String): Boolean }

/** Passerelle SMS par HTTPS : POST {"to","text"} avec un jeton. À raccorder au prestataire choisi. */
class HttpSmsSender(private val url: String, private val token: String?) : SmsSender {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()
    init { require(url.startsWith("https://")) { "TUNISOUM_SMS_URL doit être en https" } }
    override suspend fun send(phone: String, text: String) = withContext(Dispatchers.IO) {
        val body = buildJsonObject { put("to", phone); put("text", text) }.toString()
        val req = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(12)).header("Content-Type", "application/json").apply { if (!token.isNullOrBlank()) header("Authorization", "Bearer $token") }.POST(HttpRequest.BodyPublishers.ofString(body)).build()
        try { http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode() in 200..299 } catch (e: java.io.IOException) { false }
    }
}
/** Développement seulement (TUNISOUM_DEV_CODES=1) : le code est écrit dans le journal du serveur, aucun SMS ne part. */
class LogSmsSender : SmsSender { override suspend fun send(phone: String, text: String): Boolean { LoggerFactory.getLogger("sms").warn("DEV, aucun SMS envoyé à {} : {}", phone, text); return true } }

data class Caller(val id: UUID, val role: Role, val sessionId: UUID, val phone: String)

class Accounts(private val db: Db, private val config: Config, private val sms: SmsSender?, private val limits: RateLimiter, private val clock: Clock) {
    private fun phone(s: String) = ListingValidator.normalizePhone(s) ?: fail(HttpStatusCode.UnprocessableEntity, "invalid_phone")
    private fun codeHash(phone: String, code: String) = hmac(config.secret, "$phone:$code")

    suspend fun requestCode(rawPhone: String, ip: String) {
        val phone = phone(rawPhone)
        if (sms == null) fail(HttpStatusCode.ServiceUnavailable, "sms_not_configured")
        limits.check("otp-ip:$ip", 20, HOUR); limits.check("otp-min:$phone", 1, MINUTE); limits.check("otp-hour:$phone", 5, HOUR)
        val code = newCode()
        db.tx { exec("INSERT INTO otp_codes VALUES (?, ?, ?, 0) ON CONFLICT (phone) DO UPDATE SET code_hash = excluded.code_hash, expires_at = excluded.expires_at, attempts = 0", phone, codeHash(phone, code), clock.millis() + CODE_MS) }
        if (!sms.send(phone, "TUNISOUM : $code. Ne donnez ce code à personne.")) fail(HttpStatusCode.BadGateway, "sms_failed")
    }

    val smsReady get() = sms != null
    val openSignup get() = sms == null && config.openSignup

    suspend fun verify(rawPhone: String, code: String, device: String, ip: String, newPassword: String? = null): Tokens {
        val phone = phone(rawPhone); if (newPassword != null) Passwords.check(newPassword); limits.check("otp-try:$ip", 60, HOUR); limits.check("otp-try:$phone", 20, HOUR)
        val now = clock.millis()
        // L'essai est compté et validé avant la comparaison : des requêtes simultanées n'offrent pas d'essais en plus.
        val row = db.tx { one("UPDATE otp_codes SET attempts = attempts + 1 WHERE phone = ? AND expires_at > ? AND attempts < $MAX_TRIES RETURNING code_hash", phone, now) { it.getString(1) } }
        if (row == null || !sameHash(row, codeHash(phone, code.trim()))) fail(HttpStatusCode.Unauthorized, "wrong_code")
        val hash = newPassword?.let { Passwords.hash(it) }
        return db.tx {
            if (exec("DELETE FROM otp_codes WHERE phone = ? AND code_hash = ?", phone, row) == 0) fail(HttpStatusCode.Unauthorized, "wrong_code")
            exec("INSERT INTO users (id, phone, created_at) VALUES (?, ?, ?) ON CONFLICT (phone) DO NOTHING", UUID.randomUUID(), phone, now)
            if (phone in config.adminPhones) exec("UPDATE users SET role = 'SUPERADMIN' WHERE phone = ?", phone)
            val (id, blocked) = one("SELECT id, blocked FROM users WHERE phone = ?", phone) { it.uuid("id") to it.getBoolean("blocked") }!!
            if (blocked) fail(HttpStatusCode.Forbidden, "blocked")
            // Le SMS prouve à qui est le numéro : un mot de passe et des sessions créés sans cette preuve ne valent plus rien.
            if (exec("UPDATE users SET phone_verified = true, password_hash = NULL WHERE id = ? AND NOT phone_verified", id) == 1) exec("DELETE FROM sessions WHERE user_id = ?", id)
            if (hash != null) { exec("UPDATE users SET password_hash = ? WHERE id = ?", hash, id); exec("DELETE FROM sessions WHERE user_id = ?", id) }
            open(id, device, now)
        }
    }
    private fun Connection.open(user: UUID, device: String, now: Long): Tokens {
        val sid = UUID.randomUUID(); val t = tokens(user, sid, now)
        exec("INSERT INTO sessions VALUES (?, ?, ?, ?, NULL, ?, ?, ?, ?, ?)", sid, user, sha256(t.accessToken), sha256(t.refreshToken), now, t.expiresAt, now + REFRESH_MS, device.take(80), now)
        return t
    }
    private fun tokens(user: UUID, session: UUID, now: Long) = Tokens(jwt.issue(user, session, now, now + ACCESS_MS), newToken(), now + ACCESS_MS, user.toString())
    private val jwt = Jwt(config.secret)

    /** Inscription sans SMS, seulement si le serveur l'autorise. Le numéro reste marqué « non vérifié » partout où il compte. */
    suspend fun register(r: RegisterRequest, ip: String): Tokens {
        if (!openSignup) fail(HttpStatusCode.Forbidden, if (smsReady) "use_code" else "signup_closed")
        val phone = phone(r.phone); Passwords.check(r.password); if (r.name.isBlank() || r.name.length > 80) fail(HttpStatusCode.UnprocessableEntity, "invalid", listOf("name"))
        limits.check("register:$ip", 10, HOUR)
        // Un numéro d'administrateur ne se prend jamais sans preuve : il se crée depuis la console du serveur.
        if (phone in config.adminPhones) fail(HttpStatusCode.Conflict, "phone_taken")
        val hash = Passwords.hash(r.password); val now = clock.millis(); val id = UUID.randomUUID()
        return db.tx {
            if (exec("INSERT INTO users (id, phone, name, password_hash, phone_verified, created_at) VALUES (?, ?, ?, ?, false, ?) ON CONFLICT (phone) DO NOTHING", id, phone, r.name.trim(), hash, now) == 0) fail(HttpStatusCode.Conflict, "phone_taken")
            open(id, r.device, now)
        }
    }
    suspend fun login(r: LoginRequest, ip: String): Tokens {
        val phone = phone(r.phone); limits.check("login-ip:$ip", 60, HOUR); limits.check("login:$phone", 10, 15 * MINUTE)
        val user = db.tx { one("SELECT id, blocked, password_hash FROM users WHERE phone = ? AND deleted_at IS NULL", phone) { Triple(it.uuid("id"), it.getBoolean("blocked"), it.getString("password_hash")) } }
        // Un numéro inconnu prend le même temps et donne la même réponse : on ne peut pas savoir qui est inscrit.
        val ok = Passwords.verify(r.password.take(Api.MAX_PASSWORD), user?.third ?: Passwords.DUMMY)
        if (user?.third == null || !ok) fail(HttpStatusCode.Unauthorized, "wrong_password")
        if (user.second) fail(HttpStatusCode.Forbidden, "blocked")
        return db.tx { open(user.first, r.device, clock.millis()) }
    }
    /** Les autres appareils sont déconnectés : c'est le but quand on change un mot de passe connu d'un autre. */
    suspend fun setPassword(c: Caller, r: PasswordRequest) {
        Passwords.check(r.new); limits.check("password:${c.id}", 10, HOUR)
        val old = db.tx { one("SELECT password_hash FROM users WHERE id = ?", c.id) { it.getString(1).orEmpty() } }.orEmpty()
        if (old.isNotEmpty() && !Passwords.verify(r.current.orEmpty(), old)) fail(HttpStatusCode.Unauthorized, "wrong_password")
        val hash = Passwords.hash(r.new)
        db.tx { exec("UPDATE users SET password_hash = ? WHERE id = ?", hash, c.id); exec("DELETE FROM sessions WHERE user_id = ? AND id <> ?", c.id, c.sessionId) }
    }
    /** Depuis la console du serveur seulement : premier compte d'administration, sans dépendre d'un SMS. */
    suspend fun createAdmin(rawPhone: String, password: String) {
        val phone = phone(rawPhone); Passwords.check(password); val hash = Passwords.hash(password)
        db.tx {
            exec("INSERT INTO users (id, phone, name, role, password_hash, created_at) VALUES (?, ?, 'Administration', 'SUPERADMIN', ?, ?) ON CONFLICT (phone) DO UPDATE SET role = 'SUPERADMIN', password_hash = excluded.password_hash, blocked = false", UUID.randomUUID(), phone, hash, clock.millis())
            exec("DELETE FROM sessions WHERE user_id = (SELECT id FROM users WHERE phone = ?)", phone)
        }
    }

    suspend fun refresh(refreshToken: String): Tokens {
        val hash = sha256(refreshToken); val now = clock.millis()
        val result = db.tx {
            val s = one("""SELECT s.*, u.blocked FROM sessions s JOIN users u ON u.id = s.user_id WHERE refresh_hash = ? OR previous_refresh_hash = ? FOR UPDATE OF s""", hash, hash) {
                Row(it.uuid("id"), it.uuid("user_id"), it.getString("refresh_hash"), it.getLong("rotated_at"), it.getLong("refresh_expires_at"), it.getBoolean("blocked")) } ?: return@tx null
            // Un ancien jeton n'est repris que si la réponse précédente vient de se perdre. Plus tard, c'est un jeton volé : la session est fermée.
            if (s.expires < now || s.blocked || (s.current != hash && now - s.rotatedAt > GRACE_MS)) { exec("DELETE FROM sessions WHERE id = ?", s.id); return@tx null }
            val t = tokens(s.user, s.id, now)
            exec("UPDATE sessions SET access_hash = ?, refresh_hash = ?, previous_refresh_hash = ?, rotated_at = ?, expires_at = ?, refresh_expires_at = ? WHERE id = ?", sha256(t.accessToken), sha256(t.refreshToken), hash, now, t.expiresAt, now + REFRESH_MS, s.id)
            t
        }
        return result ?: fail(HttpStatusCode.Unauthorized, "session_expired")
    }
    private class Row(val id: UUID, val user: UUID, val current: String, val rotatedAt: Long, val expires: Long, val blocked: Boolean)

    /** La signature et la date sont vérifiées sans toucher à la base ; la session, elle, y est relue, pour qu'un blocage ou une déconnexion agisse tout de suite. */
    suspend fun authenticate(token: String): Caller? = if (!jwt.valid(token, clock.millis())) null else db.tx {
        one("SELECT u.id, u.role, u.phone, s.id AS sid FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.access_hash = ? AND s.expires_at > ? AND NOT u.blocked AND u.deleted_at IS NULL", sha256(token), clock.millis()) { Caller(it.uuid("id"), it.enum("role"), it.uuid("sid"), it.getString("phone")) }
    }
    suspend fun logout(c: Caller, everywhere: Boolean) = db.tx { if (everywhere) exec("DELETE FROM sessions WHERE user_id = ?", c.id) else exec("DELETE FROM sessions WHERE id = ?", c.sessionId) }

    suspend fun me(c: Caller): Me = db.tx { one("SELECT * FROM users WHERE id = ?", c.id, map = ::meOf)!! }
    suspend fun update(c: Caller, p: AccountProfile): Me {
        val bad = buildList {
            if (p.name.length > 80) add("name"); if (p.shop.length > 80) add("shop"); if (p.about.length > 600) add("about"); if (p.city.length > 60) add("city"); if (p.hours.length > 100) add("hours")
            if (p.whatsapp.isNotBlank() && ListingValidator.normalizePhone(p.whatsapp) == null) add("whatsapp")
            if (p.governorate.isNotBlank() && Governorates.all.none { it.first == p.governorate }) add("governorate")
        }
        if (bad.isNotEmpty()) fail(HttpStatusCode.UnprocessableEntity, "invalid", bad)
        return db.tx { one("UPDATE users SET name=?, shop=?, about=?, whatsapp=?, governorate=?, city=?, hours=?, type=? WHERE id=? RETURNING *", p.name.trim(), p.shop.trim(), p.about.trim(), ListingValidator.normalizePhone(p.whatsapp).orEmpty(),
            p.governorate, p.city.trim(), p.hours.trim(), p.type, c.id, map = ::meOf)!! }
    }

    suspend fun publicUser(id: UUID): PublicUser = db.tx {
        one("""SELECT u.*, (SELECT count(*) FROM listings l WHERE l.owner_id = u.id AND $PUBLIC_LISTING) AS listings, (SELECT avg(rating) FROM reviews r WHERE r.target_id = u.id AND NOT hidden) AS rating,
            (SELECT count(*) FROM reviews r WHERE r.target_id = u.id AND NOT hidden) AS reviews FROM users u WHERE u.id = ? AND deleted_at IS NULL AND NOT blocked""", id) {
            PublicUser(id.toString(), nameOf(it), it.getString("about"), it.getString("governorate"), it.getString("city"), it.getString("hours"), it.enum("type"), it.getBoolean("verified"), it.getLong("created_at"),
                it.getInt("listings"), it.getBigDecimal("rating")?.setScale(1, java.math.RoundingMode.HALF_UP)?.toDouble(), it.getInt("reviews"), it.getBoolean("phone_verified")) } ?: notFound()
    }
    suspend fun reviews(id: UUID): List<Review> = db.tx { list("SELECT r.*, u.name, u.shop FROM reviews r JOIN users u ON u.id = r.author_id WHERE target_id = ? AND NOT hidden ORDER BY r.created_at DESC LIMIT 100", id) { Review(nameOf(it), it.getInt("rating"), it.getString("comment"), it.getLong("created_at")) } }

    /** Toutes les données de la personne, en un fichier JSON lisible. */
    suspend fun export(c: Caller): String = db.tx {
        fun rows(sql: String) = one("SELECT coalesce(json_agg(t), '[]')::text FROM ($sql) t", c.id) { it.getString(1) }!!
        """{"account":${rows("SELECT id, phone, name, shop, about, whatsapp, governorate, city, hours, type, created_at FROM users WHERE id = ?")},"listings":${rows("SELECT payload, created_at, updated_at, removed_at FROM listings WHERE owner_id = ?")},
"messages_sent":${rows("SELECT conversation_id, body, created_at FROM messages WHERE sender_id = ? ORDER BY created_at")},"purchases":${rows("SELECT listing_title, quantity, unit, status, delivery, address, created_at FROM orders WHERE buyer_id = ?")},
"sales":${rows("SELECT listing_title, quantity, unit, status, created_at FROM orders WHERE seller_id = ?")},"offers":${rows("SELECT n.listing_title, o.by_party, o.quantity, o.unit, o.conditions, o.created_at FROM users u JOIN negotiations n ON u.id IN (n.buyer_id, n.seller_id) JOIN offers o ON o.negotiation_id = n.id AND o.by_party = CASE WHEN n.buyer_id = u.id THEN 'BUYER' ELSE 'SELLER' END WHERE u.id = ?")},
"favorites":${rows("SELECT listing_id, price_when_added, created_at FROM favorites WHERE user_id = ?")},"reviews_written":${rows("SELECT rating, comment, created_at FROM reviews WHERE author_id = ?")}}"""
    }

    /** Efface les données personnelles. Les commandes restent, sans nom ni numéro, car l'autre partie en a besoin. Renvoie les images à supprimer du disque. */
    suspend fun delete(c: Caller): List<UUID> = db.tx {
        if (one("SELECT 1 FROM orders WHERE (buyer_id = ? OR seller_id = ?) AND status IN ('PLACED','CONFIRMED','SHIPPED','DISPUTED') LIMIT 1", c.id, c.id) { 1 } != null) fail(HttpStatusCode.Conflict, "open_orders")
        val media = list("SELECT id FROM media WHERE owner_id = ?", c.id) { it.uuid("id") }
        exec("UPDATE messages SET body = '', media_id = NULL WHERE sender_id = ?", c.id)
        exec("UPDATE conversations SET last_text = '' WHERE buyer_id = ? OR seller_id = ?", c.id, c.id)
        exec("UPDATE advertisements SET media_id = NULL WHERE media_id IN (SELECT id FROM media WHERE owner_id = ?)", c.id)
        exec("DELETE FROM listing_media WHERE media_id IN (SELECT id FROM media WHERE owner_id = ?)", c.id); exec("DELETE FROM media WHERE owner_id = ?", c.id)
        exec("""UPDATE listings SET removed_at = coalesce(removed_at, ?), title = '', search_title = '', search_text = '', payload = '{}' WHERE owner_id = ?""", clock.millis(), c.id)
        exec("UPDATE negotiations SET status = 'CANCELLED' WHERE (buyer_id = ? OR seller_id = ?) AND status IN ('PENDING','COUNTERED')", c.id, c.id)
        exec("UPDATE orders SET address = '' WHERE buyer_id = ?", c.id); exec("DELETE FROM sessions WHERE user_id = ?", c.id); exec("DELETE FROM notifications WHERE user_id = ?", c.id); exec("DELETE FROM favorites WHERE user_id = ?", c.id)
        exec("UPDATE offers o SET conditions = '' FROM negotiations n WHERE n.id = o.negotiation_id AND ((n.buyer_id = ? AND by_party = 'BUYER') OR (n.seller_id = ? AND by_party = 'SELLER'))", c.id, c.id)
        exec("DELETE FROM otp_codes WHERE phone = ?", c.phone)
        exec("UPDATE users SET phone = NULL, name = '', shop = '', about = '', whatsapp = '', governorate = '', city = '', hours = '', role = 'USER', verified = false, password_hash = NULL, deleted_at = ? WHERE id = ?", clock.millis(), c.id)
        media
    }

    suspend fun block(c: Caller, other: UUID, on: Boolean) = db.tx<Unit> {
        if (other == c.id) fail(HttpStatusCode.BadRequest, "self")
        one("SELECT 1 FROM users WHERE id = ?", other) { 1 } ?: notFound()
        if (on) exec("INSERT INTO blocks VALUES (?, ?, ?) ON CONFLICT DO NOTHING", c.id, other, clock.millis()) else exec("DELETE FROM blocks WHERE user_id = ? AND blocked_id = ?", c.id, other)
    }

    suspend fun report(c: Caller, r: ReportRequest) {
        limits.check("report:${c.id}", 20, DAY); val id = uuid(r.targetId)
        if (r.details.length > 1000) fail(HttpStatusCode.UnprocessableEntity, "invalid", listOf("details"))
        db.tx {
            one(if (r.target == ReportTarget.LISTING) "SELECT 1 FROM listings WHERE id = ?" else "SELECT 1 FROM users WHERE id = ?", id) { 1 } ?: notFound()
            exec("INSERT INTO reports (id, reporter_id, target, target_id, reason, details, created_at) VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (reporter_id, target, target_id) DO UPDATE SET reason = excluded.reason, details = excluded.details", UUID.randomUUID(), c.id, r.target, id, r.reason, r.details.trim(), clock.millis())
            // Trois personnes différentes : l'annonce est masquée jusqu'à la vérification par un modérateur.
            if (r.target == ReportTarget.LISTING && one("SELECT count(*) FROM reports WHERE target = 'LISTING' AND target_id = ? AND status = 'OPEN'", id) { it.getInt(1) }!! >= 3)
                exec("UPDATE listings SET moderation = 'PENDING', moderation_note = 'reported' WHERE id = ? AND moderation = 'APPROVED'", id)
        }
    }

    companion object {
        const val CODE_MS = 5 * MINUTE; const val MAX_TRIES = 5; const val ACCESS_MS = 15 * MINUTE; const val REFRESH_MS = 60 * DAY; const val GRACE_MS = 2 * MINUTE
        const val PUBLIC_LISTING = "l.removed_at IS NULL AND NOT l.paused AND l.moderation = 'APPROVED' AND NOT l.expired"
        fun nameOf(r: ResultSet): String = r.getString("shop").ifBlank { r.getString("name") }
        fun meOf(r: ResultSet) = Me(r.uuid("id").toString(), r.getString("phone"), r.enum("role"), r.getBoolean("verified"), AccountProfile(r.getString("name"), r.getString("shop"), r.getString("about"), r.getString("whatsapp"),
            r.getString("governorate"), r.getString("city"), r.getString("hours"), r.enum("type")), r.getLong("created_at"), r.getBoolean("phone_verified"), r.getString("password_hash") != null)
        fun Connection.areBlocked(a: UUID, b: UUID) = one("SELECT 1 FROM blocks WHERE (user_id = ? AND blocked_id = ?) OR (user_id = ? AND blocked_id = ?)", a, b, b, a) { 1 } != null
    }
}
