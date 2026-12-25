package tn.tunisoum.server

import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import tn.tunisoum.domain.Api
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Argon2id, réglage recommandé par l'OWASP : 19 Mio, 2 passes, 1 voie. Le format garde ses réglages pour pouvoir les durcir plus tard. */
object Passwords {
    private const val MEMORY = 19_456; private const val PASSES = 2; private const val LANES = 1
    private val random = SecureRandom(); private val b64 = Base64.getEncoder().withoutPadding()
    /** Quatre calculs à la fois : une rafale de connexions ne peut pas épuiser la mémoire. */
    private val gate = Semaphore(4)
    private val common = setOf("12345678", "123456789", "1234567890", "password", "motdepasse", "azertyui", "azerty123", "qwerty123", "00000000", "11111111", "tunisoum", "tunisie1", "tunisia1", "20272027")
    val DUMMY = encode(ByteArray(16), ByteArray(32), MEMORY, PASSES, LANES)

    fun check(p: String) { if (p.length !in Api.MIN_PASSWORD..Api.MAX_PASSWORD || p.lowercase() in common || p.toSet().size < 3) fail(HttpStatusCode.UnprocessableEntity, "weak_password") }
    suspend fun hash(p: String): String { val salt = ByteArray(16).also(random::nextBytes); return encode(salt, derive(p, salt, MEMORY, PASSES, LANES), MEMORY, PASSES, LANES) }
    suspend fun verify(p: String, stored: String): Boolean {
        val parts = stored.split('$'); val (m, t, l) = parts[3].split(',').map { it.substring(2).toInt() }
        return MessageDigest.isEqual(derive(p, Base64.getDecoder().decode(parts[4]), m, t, l), Base64.getDecoder().decode(parts[5]))
    }
    private fun encode(salt: ByteArray, hash: ByteArray, m: Int, t: Int, l: Int) = "\$argon2id\$v=19\$m=$m,t=$t,p=$l\$${b64.encodeToString(salt)}\$${b64.encodeToString(hash)}"
    private suspend fun derive(p: String, salt: ByteArray, m: Int, t: Int, l: Int) = gate.withPermit { withContext(Dispatchers.Default) {
        ByteArray(32).also { out -> Argon2BytesGenerator().apply { init(Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13).withMemoryAsKB(m).withIterations(t).withParallelism(l).withSalt(salt).build()) }.generateBytes(p.toByteArray(), out) }
    } }
}

/** Jeton d'accès JWT signé HS256, valable 15 minutes. Un seul algorithme est accepté : l'en-tête du jeton n'est jamais cru. */
class Jwt(secret: String) {
    private val key = SecretKeySpec(hmac(secret, "jwt").toByteArray(), "HmacSHA256")
    private val enc = Base64.getUrlEncoder().withoutPadding(); private val header = enc.encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray())
    private fun sign(s: String): String = enc.encodeToString(Mac.getInstance("HmacSHA256").run { init(key); doFinal(s.toByteArray()) })

    fun issue(user: UUID, session: UUID, now: Long, expires: Long): String {
        val body = "$header." + enc.encodeToString("""{"iss":"tunisoum","sub":"$user","sid":"$session","jti":"${UUID.randomUUID()}","iat":${now / 1000},"exp":${expires / 1000}}""".toByteArray())
        return "$body.${sign(body)}"
    }
    fun valid(token: String, now: Long): Boolean {
        if (token.length > 1000) return false
        val p = token.split('.'); if (p.size != 3 || p[0] != header || !sameHash(sign("${p[0]}.${p[1]}"), p[2])) return false
        return try { Regex("\"exp\":(\\d+)").find(String(Base64.getUrlDecoder().decode(p[1])))!!.groupValues[1].toLong() * 1000 > now } catch (e: IllegalArgumentException) { false }
    }
}

/** Premier filtre, en mémoire et par serveur : il arrête une rafale avant qu'elle n'atteigne la base. Les limites fines restent dans [RateLimiter]. */
class Flood(private val max: Int) {
    private val hits = ConcurrentHashMap<String, AtomicInteger>(); @Volatile private var slot = 0L
    fun allow(ip: String, now: Long): Boolean {
        val s = now / MINUTE; if (s != slot) { hits.clear(); slot = s }
        return hits.computeIfAbsent(ip) { AtomicInteger() }.incrementAndGet() <= max
    }
}
