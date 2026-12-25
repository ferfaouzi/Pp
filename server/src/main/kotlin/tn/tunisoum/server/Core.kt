package tn.tunisoum.server

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types
import java.time.Clock
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.absoluteValue

val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

class ApiException(val status: HttpStatusCode, val code: String, val details: List<String> = emptyList()) : RuntimeException(code)
fun fail(status: HttpStatusCode, code: String, details: List<String> = emptyList()): Nothing = throw ApiException(status, code, details)
fun notFound(): Nothing = fail(HttpStatusCode.NotFound, "not_found")
fun uuid(s: String?): UUID = try { UUID.fromString(s!!).also { if (it.toString() != s.lowercase()) notFound() } } catch (e: IllegalArgumentException) { fail(HttpStatusCode.BadRequest, "bad_id") } catch (e: NullPointerException) { fail(HttpStatusCode.BadRequest, "bad_id") }

/** Toute la configuration vient de l'environnement : aucun secret dans le dépôt. */
data class Config(
    val dbUrl: String, val dbUser: String, val dbPassword: String, val secret: String, val port: Int = 8080, val mediaDir: String = "media",
    val adminPhones: Set<String> = emptySet(), val smsUrl: String? = null, val smsToken: String? = null, val devCodes: Boolean = false, val trustProxy: Boolean = false,
    /** Sans passerelle SMS : inscription par mot de passe, numéro affiché comme non vérifié. */
    val openSignup: Boolean = false, val environment: String = "development", val maxPerMinute: Int = 1200,
) {
    init { require(secret.length >= 32) { "TUNISOUM_SECRET doit contenir au moins 32 caractères" }; require(!(environment == "production" && devCodes)) { "TUNISOUM_DEV_CODES est interdit en production" } }
    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()): Config {
            fun need(k: String) = env[k]?.takeIf { it.isNotBlank() } ?: error("Variable d'environnement manquante : $k")
            return Config(need("TUNISOUM_DB_URL"), need("TUNISOUM_DB_USER"), need("TUNISOUM_DB_PASSWORD"), need("TUNISOUM_SECRET"), env["PORT"]?.toInt() ?: 8080, env["TUNISOUM_MEDIA_DIR"] ?: "media",
                env["TUNISOUM_ADMIN_PHONES"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet(), env["TUNISOUM_SMS_URL"]?.ifBlank { null }, env["TUNISOUM_SMS_TOKEN"], env["TUNISOUM_DEV_CODES"] == "1", env["TUNISOUM_TRUST_PROXY"] == "1",
                env["TUNISOUM_OPEN_SIGNUP"] == "1", env["TUNISOUM_ENV"]?.ifBlank { null } ?: "development", env["TUNISOUM_MAX_PER_MINUTE"]?.toIntOrNull() ?: 1200)
        }
    }
}

class Db(config: Config) : AutoCloseable {
    private val ds = HikariDataSource(HikariConfig().apply {
        jdbcUrl = config.dbUrl; username = config.dbUser; password = config.dbPassword; maximumPoolSize = 12; isAutoCommit = false; connectionTimeout = 8_000
        addDataSourceProperty("options", "-c statement_timeout=10000 -c idle_in_transaction_session_timeout=15000")
    })
    suspend fun <T> tx(block: Connection.() -> T): T = withContext(Dispatchers.IO) { txNow(block) }
    fun <T> txNow(block: Connection.() -> T): T = ds.connection.use { c -> try { c.block().also { c.commit() } } catch (e: Throwable) { runCatching { c.rollback() }; throw e } }

    /** Migrations numérotées, appliquées une seule fois chacune, sous verrou si plusieurs serveurs démarrent ensemble. */
    fun migrate() = txNow {
        lock(727274); run("CREATE TABLE IF NOT EXISTS schema_migrations (version int PRIMARY KEY, checksum text NOT NULL)")
        val done = list("SELECT version, checksum FROM schema_migrations") { it.getInt(1) to it.getString(2) }.toMap()
        MIGRATIONS.forEachIndexed { i, name ->
            val sql = Db::class.java.getResource("/db/$name")!!.readText(); val sum = sha256(sql)
            if (i + 1 in done) check(done[i + 1] == sum) { "La migration $name a été modifiée après avoir été appliquée" }
            else { createStatement().use { it.execute(sql) }; exec("INSERT INTO schema_migrations VALUES (?, ?)", i + 1, sum) }
        }
    }
    override fun close() = ds.close()
    private companion object { val MIGRATIONS = listOf("V1__init.sql", "V2__premium.sql") }
}

private fun Connection.run(sql: String) = createStatement().use { it.execute(sql) }
fun Connection.lock(key: Int) = run("SELECT pg_advisory_xact_lock($key)")
private fun PreparedStatement.bind(args: Array<out Any?>) = args.forEachIndexed { i, a -> when (a) { null -> setNull(i + 1, Types.NULL); is Enum<*> -> setString(i + 1, a.name); else -> setObject(i + 1, a) } }
/** Toutes les valeurs passent par des paramètres liés, jamais par concaténation. */
fun <T> Connection.list(sql: String, vararg args: Any?, map: (ResultSet) -> T): List<T> = prepareStatement(sql).use { s -> s.bind(args); s.executeQuery().use { r -> buildList { while (r.next()) add(map(r)) } } }
fun <T> Connection.one(sql: String, vararg args: Any?, map: (ResultSet) -> T): T? = list(sql, *args, map = map).firstOrNull()
fun Connection.exec(sql: String, vararg args: Any?): Int = prepareStatement(sql).use { s -> s.bind(args); s.executeUpdate() }
fun ResultSet.uuid(c: String): UUID = getObject(c, UUID::class.java)
fun ResultSet.longOrNull(c: String): Long? = getLong(c).takeUnless { wasNull() }
inline fun <reified E : Enum<E>> ResultSet.enum(c: String): E = enumValueOf(getString(c))

private val random = SecureRandom()
fun newToken(): String = ByteArray(32).also(random::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
fun newCode(): String = "%06d".format(random.nextInt(1_000_000))
fun sha256(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
fun hmac(secret: String, s: String): String = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(secret.toByteArray(), "HmacSHA256")); doFinal(s.toByteArray()) }.joinToString("") { "%02x".format(it) }
fun sameHash(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

/** Compteur partagé en base : la limite tient même avec plusieurs serveurs. Renvoie false quand elle est dépassée. */
class RateLimiter(private val db: Db, private val clock: Clock) {
    suspend fun allow(key: String, max: Int, windowMs: Long): Boolean = db.tx {
        val now = clock.millis(); val slot = now / windowMs
        if (key.hashCode().absoluteValue % 50 == (now % 50).toInt()) exec("DELETE FROM rate_limits WHERE expires_at < ?", now)
        one("INSERT INTO rate_limits VALUES (?, ?, 1, ?) ON CONFLICT (key, slot) DO UPDATE SET hits = rate_limits.hits + 1 RETURNING hits", key, slot, (slot + 1) * windowMs) { it.getInt(1) }!! <= max
    }
    suspend fun check(key: String, max: Int, windowMs: Long) { if (!allow(key, max, windowMs)) fail(HttpStatusCode.TooManyRequests, "too_many_requests") }
}

/** Réveille les attentes longues de /events. Avec plusieurs serveurs, la relecture périodique prend le relais. */
class Notifier { val signals = MutableSharedFlow<UUID>(extraBufferCapacity = 1024, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    fun wake(users: Collection<UUID>) { users.forEach(signals::tryEmit) } }
const val MINUTE = 60_000L; const val HOUR = 60 * MINUTE; const val DAY = 24 * HOUR
