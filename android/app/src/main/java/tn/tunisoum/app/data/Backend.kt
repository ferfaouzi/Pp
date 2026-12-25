package tn.tunisoum.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.*
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import retrofit2.HttpException
import retrofit2.http.*
import tn.tunisoum.app.BuildConfig
import tn.tunisoum.domain.*
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Ce qui n'est pas dans le contrat partagé : comptes Supabase et appels à paramètres nommés. */
@Serializable data class Credentials(val email: String, val password: String, val data: Map<String, String> = emptyMap())
@Serializable data class EmailBody(val email: String)
@Serializable data class RecoveryCode(val email: String, val token: String, val type: String)
@Serializable data class NewPassword(val password: String)
@Serializable data class RefreshBody(@SerialName("refresh_token") val refreshToken: String)
@Serializable data class AuthUser(val id: String = "", val email: String = "")
@Serializable data class AuthSession(@SerialName("access_token") val access: String = "", @SerialName("refresh_token") val refresh: String = "", @SerialName("expires_at") val expiresAt: Long = 0, val user: AuthUser? = null)
@Serializable data class Prefixes(val prefixes: List<String>)
fun args(vararg p: Pair<String, Any?>) = JsonObject(p.associate { (k, v) -> k to when (v) { null -> JsonNull; is Boolean -> JsonPrimitive(v); is Number -> JsonPrimitive(v); else -> JsonPrimitive(v.toString()) } })

/** API du projet Supabase. Les fonctions `rpc` sont écrites dans supabase/migrations ; chacune vérifie les droits dans la base. */
interface TunisoumApi {
    @POST("auth/v1/signup") suspend fun signUp(@Body b: Credentials): AuthSession
    @POST("auth/v1/token?grant_type=password") suspend fun signIn(@Body b: Credentials): AuthSession
    @POST("auth/v1/logout") suspend fun logout(@Query("scope") scope: String)
    @POST("auth/v1/recover") suspend fun recover(@Body b: EmailBody)
    @POST("auth/v1/verify") suspend fun verify(@Body b: RecoveryCode): AuthSession
    @PUT("auth/v1/user") suspend fun password(@Body b: NewPassword, @Header("Authorization") bearer: String? = null): AuthUser

    @GET("$RPC/me") suspend fun me(): Me
    @POST("$RPC/save_me") suspend fun saveMe(@Body b: AccountProfile): Me
    @Streaming @POST("$RPC/export_me") suspend fun export(@Body b: JsonObject = args()): ResponseBody
    @POST("$RPC/delete_me") suspend fun deleteAccount(@Body b: JsonObject = args())
    @GET("$RPC/my_files") suspend fun myFiles(): List<StoredFile>
    @GET("$RPC/my_orphans") suspend fun myOrphans(): List<StoredFile>
    @GET("$RPC/my_listings") suspend fun myListings(): List<RemoteListing>
    @GET("$RPC/my_stats") suspend fun myStats(): List<ListingStats>
    @GET("$RPC/events") suspend fun events(@Query("since") since: Long): EventPage
    @GET("$RPC/my_notifications") suspend fun notifications(): NotificationPage
    @POST("$RPC/read_notifications") suspend fun readNotifications(@Body b: JsonObject)
    @GET("$RPC/info") suspend fun info(): ServerInfo
    @GET("$RPC/catalog") suspend fun catalog(): Catalog
    @POST("$RPC/current_ads") suspend fun ads(@Body b: JsonObject): List<Ad>
    @POST("$RPC/ad_click") suspend fun adClick(@Body b: JsonObject)

    @GET("$RPC/public_user") suspend fun user(@Query("id") id: String): PublicUser
    @GET("$RPC/user_reviews") suspend fun reviews(@Query("id") id: String): List<Review>
    @Headers("Prefer: return=minimal,resolution=ignore-duplicates") @POST("rest/v1/blocks") suspend fun block(@Body b: JsonObject)
    @DELETE("rest/v1/blocks") suspend fun unblock(@Query("blocked_id") filter: String)
    @POST("$RPC/report") suspend fun report(@Body b: ReportRequest)
    @GET("$RPC/my_favorites") suspend fun favorites(): FavoritePage
    @Headers("Prefer: return=minimal,resolution=ignore-duplicates") @POST("rest/v1/favorites") suspend fun addFavorite(@Body b: JsonObject)
    @DELETE("rest/v1/favorites") suspend fun removeFavorite(@Query("listing_id") filter: String)

    @POST("$RPC/search_listings") suspend fun search(@Body b: JsonObject): ListingPage
    @POST("$RPC/get_listing") suspend fun listing(@Body b: JsonObject): RemoteListing
    @POST("$RPC/publish_listing") suspend fun put(@Body b: ListingPayload): RemoteListing
    @POST("$RPC/delete_listing") suspend fun delete(@Body b: JsonObject): List<StoredFile>
    @POST("$RPC/pause_listing") suspend fun pause(@Body b: JsonObject)
    @POST("$RPC/listing_contact") suspend fun contact(@Body b: JsonObject): ContactInfo
    @Headers("Cache-Control: max-age=31536000") @POST("storage/v1/object/{bucket}/{name}") suspend fun upload(@Path("bucket") bucket: String, @Path("name", encoded = true) name: String, @Body image: RequestBody): ResponseBody
    @HTTP(method = "DELETE", path = "storage/v1/object/{bucket}", hasBody = true) suspend fun removeFiles(@Path("bucket") bucket: String, @Body b: Prefixes): ResponseBody

    @POST("$RPC/make_offer") suspend fun negotiate(@Body b: OfferBody): RemoteNegotiation
    @POST("$RPC/answer_offer") suspend fun answer(@Body b: OfferBody): RemoteNegotiation
    @GET("$RPC/my_offers") suspend fun negotiations(): List<RemoteNegotiation>
    @POST("$RPC/place_order") suspend fun order(@Body b: JsonObject): Order
    @GET("$RPC/my_orders") suspend fun orders(): List<Order>
    @POST("$RPC/act_order") suspend fun act(@Body b: JsonObject): Order
    @POST("$RPC/review_order") suspend fun review(@Body b: JsonObject)

    @GET("$RPC/my_conversations") suspend fun conversations(): List<Conversation>
    @POST("$RPC/open_conversation") suspend fun converse(@Body b: ConversationRequest): Conversation
    @GET("$RPC/conversation_messages") suspend fun messages(@Query("id") id: String, @Query("after") after: Long): List<ChatMessage>
    @POST("$RPC/send_message") suspend fun send(@Body b: JsonObject): ChatMessage
    @POST("$RPC/read_conversation") suspend fun read(@Body b: JsonObject)

    companion object { const val RPC = "rest/v1/rpc" }
}
@Serializable data class OfferBody(val id: String, val action: String? = null, val listingId: String? = null, val quantity: Int? = null, val unitMillimes: Long? = null, val conditions: String = "", val seenOffers: Int? = null, val confirmed: Boolean = false)

sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    /** [code] : code d'erreur du serveur, ou l'un des codes ci-dessous. */
    data class Failed(val code: String, val http: Int = 0, val details: List<String> = emptyList()) : Outcome<Nothing> {
        val sync get() = when { code == OFFLINE -> SyncOutcome.RETRY; code == NO_SERVER -> SyncOutcome.SERVER_NOT_CONFIGURED; code == SIGNED_OUT -> SyncOutcome.SIGN_IN_REQUIRED; else -> SyncPolicy.fromHttp(http) }
    }
    companion object { const val OFFLINE = "offline"; const val NO_SERVER = "no_server"; const val SIGNED_OUT = "unauthorized"; const val BROKEN = "server_error" }
}
inline fun <T, R> Outcome<T>.map(f: (T) -> R): Outcome<R> = when (this) { is Outcome.Ok -> Outcome.Ok(f(value)); is Outcome.Failed -> this }
inline fun <T> Outcome<T>.onOk(f: (T) -> Unit): Outcome<T> { if (this is Outcome.Ok) f(value); return this }

@Serializable
data class Session(val server: String, val userId: String, val email: String, val access: String, val refresh: String, val expiresAt: Long)

interface SecretBox { fun seal(plain: ByteArray): ByteArray; fun open(sealed: ByteArray): ByteArray }

/** Clé AES gardée par Android Keystore : elle ne quitte jamais l'appareil et n'est dans aucune sauvegarde. */
class KeystoreBox : SecretBox {
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
    override fun seal(plain: ByteArray): ByteArray = Cipher.getInstance(MODE).run { init(Cipher.ENCRYPT_MODE, key()); iv + doFinal(plain) }
    override fun open(sealed: ByteArray): ByteArray = Cipher.getInstance(MODE).run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, 12)); doFinal(sealed, 12, sealed.size - 12) }
    private companion object { const val ALIAS = "tunisoum.session"; const val MODE = "AES/GCM/NoPadding" }
}

/** Jetons de connexion, chiffrés, hors des sauvegardes Android. */
@Singleton
class SessionStore @Inject constructor(@ApplicationContext context: Context, private val box: SecretBox) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "session"))
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Session?> = _state
    val current get() = _state.value

    @Synchronized fun save(s: Session) {
        val data = Base64.encode(box.seal(AppModule.json.encodeToString(s).toByteArray()), Base64.NO_WRAP)
        val out = file.startWrite(); try { out.write(data); file.finishWrite(out) } catch (e: IOException) { file.failWrite(out); throw e }
        _state.value = s
    }
    @Synchronized fun clear() { file.delete(); _state.value = null }

    // Clé perdue ou fichier abîmé : l'utilisateur se reconnecte, rien d'autre n'est touché.
    private fun read(): Session? = if (!file.baseFile.exists()) null else try { AppModule.json.decodeFromString<Session>(String(box.open(Base64.decode(file.readFully(), Base64.NO_WRAP)))) }
        catch (e: IOException) { null } catch (e: GeneralSecurityException) { null } catch (e: IllegalArgumentException) { null }
}

/** Adresse et clé publique. La clé publique ne donne aucun droit : ce sont les règles de la base qui protègent les données. */
data class Endpoint(val url: String = "", val key: String = "") { val ok get() = url.isNotEmpty() }

/** Accès au serveur. L'application reste utilisable quand il est absent, coupé, ou que l'utilisateur n'a pas de compte. */
@Singleton
class Backend @Inject constructor(private val session: SessionStore, private val settings: SettingsRepository) {
    private class Client(val at: Endpoint, val http: OkHttpClient, val api: TunisoumApi)
    @Volatile private var client: Client? = null

    private val endpoint: Flow<Endpoint> = settings.settings.map { endpoint(it) }.distinctUntilChanged()
    val url: Flow<String> = endpoint.map { it.url }.distinctUntilChanged()
    val configured: Flow<Boolean> = url.map { it.isNotEmpty() }
    /** Compte connecté sur le serveur actuel. */
    val account: Flow<Session?> = combine(session.state, url) { s, u -> s?.takeIf { it.server == u && u.isNotEmpty() } }.distinctUntilChanged()

    suspend fun currentUrl() = endpoint(settings.current()).url
    suspend fun signedIn(): Session? = session.current?.takeIf { it.server == currentUrl() && it.server.isNotEmpty() }

    private suspend fun client(): Client? {
        val e = endpoint(settings.current()); if (!e.ok) return null
        return client?.takeIf { it.at == e } ?: http(e).let { Client(e, it, AppModule.retrofit("${e.url}/", it).create(TunisoumApi::class.java)) }.also { client = it }
    }

    /** Le dernier appel a reçu une réponse. Android peut dire « sans Internet » alors que le serveur répond. */
    val reachable: StateFlow<Boolean> get() = _reachable
    private val _reachable = MutableStateFlow(false)

    suspend fun <T> call(block: suspend TunisoumApi.() -> T): Outcome<T> = attempt(block).also { _reachable.value = it is Outcome.Ok || it is Outcome.Failed && it.http != 0 }

    private suspend fun <T> attempt(block: suspend TunisoumApi.() -> T): Outcome<T> {
        val api = client()?.api ?: return Outcome.Failed(Outcome.NO_SERVER)
        return try { Outcome.Ok(api.block()) } catch (e: HttpException) {
            val (code, details) = errorOf(try { e.response()?.errorBody()?.string() } catch (x: IOException) { null })
            when {
                // Le renouvellement n'a pas abouti faute de réseau : la session existe encore, on réessaiera.
                e.code() == 401 -> if (signedIn() != null) Outcome.Failed(Outcome.OFFLINE) else Outcome.Failed(Outcome.SIGNED_OUT, 401)
                else -> Outcome.Failed(code, e.code(), details)
            }
        } catch (e: IOException) { Outcome.Failed(Outcome.OFFLINE) } catch (e: SerializationException) { Outcome.Failed(Outcome.BROKEN, 500) }
    }

    /** Une photo déjà reçue (réponse perdue) compte comme envoyée : son nom est unique et elle ne se remplace pas. */
    suspend fun upload(bucket: String, name: String, webp: ByteArray): Outcome<Unit> = when (val r = call { upload(bucket, name, webp.toRequestBody(WEBP)) }) {
        is Outcome.Ok -> Outcome.Ok(Unit); is Outcome.Failed -> if (r.code == "Duplicate") Outcome.Ok(Unit) else r }
    suspend fun removeFiles(files: List<StoredFile>): Outcome<Unit> {
        for ((bucket, list) in files.groupBy { it.bucket }) for (part in list.chunked(100)) call { removeFiles(bucket, Prefixes(part.map { it.name })) }.let { if (it is Outcome.Failed) return it }
        return Outcome.Ok(Unit)
    }

    /** Pour les images : les photos d'une conversation ne se lisent qu'avec le compte d'une des deux personnes. */
    val images: Call.Factory = Call.Factory { r -> (client?.takeIf { r.url.toString().startsWith("${it.at.url}/storage/v1/object/authenticated/") }?.http ?: plainImages).newCall(r) }
    private val plainImages by lazy { OkHttpClient() }

    /**
     * Signal en direct : la base prévient de chaque nouvelle notification de cette personne. Le flux émet vrai quand l'écoute est active
     * ou qu'il y a du nouveau, faux quand elle est coupée. Le contenu se lit ensuite par `events`.
     */
    fun signals(): Flow<Boolean> = callbackFlow {
        val c = client(); val s = signedIn(); if (c == null || s == null) { close(); return@callbackFlow }
        var ref = 1; val answered = AtomicBoolean(true)
        fun frame(topic: String, event: String, payload: JsonElement) = JsonObject(mapOf("topic" to JsonPrimitive(topic), "event" to JsonPrimitive(event), "payload" to payload, "ref" to JsonPrimitive("${ref++}"))).toString()
        val ws = c.http.newBuilder().readTimeout(0, TimeUnit.SECONDS).build().newWebSocket(Request.Builder().url("${c.at.url}/realtime/v1/websocket?apikey=${c.at.key}&vsn=1.0.0").build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send(frame("realtime:notifications", "phx_join", buildJsonObject {
                putJsonObject("config") { putJsonArray("postgres_changes") { addJsonObject { put("event", "INSERT"); put("schema", "public"); put("table", "notifications"); put("filter", "user_id=eq.${s.userId}") } } }
                put("access_token", s.access)
            })) }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val m = try { json.parseToJsonElement(text).jsonObject } catch (e: IllegalArgumentException) { return }
                when (m["event"]?.jsonPrimitive?.contentOrNull) {
                    "postgres_changes" -> trySend(true)
                    "phx_reply" -> answered.set(true)
                    "system" -> trySend((m["payload"] as? JsonObject)?.get("status")?.jsonPrimitive?.contentOrNull == "ok")
                    "phx_error", "phx_close" -> webSocket.cancel()
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { trySend(false); close() }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { trySend(false); close() }
        })
        launch { while (true) { delay(25_000); if (!answered.getAndSet(false)) { ws.cancel(); break }; ws.send(frame("phoenix", "heartbeat", JsonObject(emptyMap()))) } }
        awaitClose { ws.cancel() }
    }.buffer(Channel.CONFLATED)

    private fun http(at: Endpoint): OkHttpClient {
        val plain = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS).followRedirects(false)
            .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("Accept", "application/json").header("apikey", at.key).build()) }.build()
        fun token() = session.current?.takeIf { it.server == at.url }
        return plain.newBuilder()
            .addInterceptor { chain -> chain.request().let { r -> chain.proceed(if (r.header("Authorization") != null) r else r.newBuilder().apply { token()?.let { header("Authorization", "Bearer ${it.access}") } }.build()) } }
            .authenticator(Authenticator { _, response ->
                val used = response.request.header("Authorization") ?: return@Authenticator null
                if (response.priorResponse != null) return@Authenticator null
                val fresh = synchronized(this) {
                    val s = token() ?: return@Authenticator null
                    // Un autre appel a déjà renouvelé le jeton pendant celui-ci.
                    if (used != "Bearer ${s.access}") s else renew(plain, s)
                } ?: return@Authenticator null
                response.request.newBuilder().header("Authorization", "Bearer ${fresh.access}").build()
            }).build()
    }
    /** Si la personne s'est déconnectée pendant le renouvellement, la session ne renaît pas. */
    private fun renew(http: OkHttpClient, s: Session): Session? = try {
        http.newCall(Request.Builder().url("${s.server}/auth/v1/token?grant_type=refresh_token").post(json.encodeToString(RefreshBody(s.refresh)).toRequestBody(JSON)).build()).execute().use { r ->
            when {
                r.isSuccessful -> json.decodeFromString<AuthSession>(r.body!!.string()).let { t -> s.copy(access = t.access, refresh = t.refresh, expiresAt = t.expiresAt) }.takeIf { it.access.isNotEmpty() && session.current?.refresh == s.refresh }?.also(session::save)
                r.code in listOf(400, 401, 403) -> { session.clear(); null }
                else -> null
            }
        }
    } catch (e: IOException) { null } catch (e: SerializationException) { null }

    companion object {
        private val json: Json get() = AppModule.json
        private val JSON = "application/json".toMediaType(); private val WEBP = "image/webp".toMediaType()

        /** Trois formes d'erreur : nos fonctions (« PTxxx », code dans `message`), les comptes (`error_code`) et le stockage (`error`). */
        internal fun errorOf(body: String?): Pair<String, List<String>> {
            val o = try { body?.let { json.parseToJsonElement(it) as? JsonObject } } catch (e: IllegalArgumentException) { null } ?: return Outcome.BROKEN to emptyList()
            fun text(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
            return when { text("code")?.startsWith("PT") == true -> text("message").orEmpty() to text("details").orEmpty().split(',').filter { it.isNotEmpty() }
                text("error_code") != null -> text("error_code")!! to emptyList(); text("error") == "Duplicate" -> "Duplicate" to emptyList(); text("statusCode") != null -> (if (text("statusCode") == "413") "too_large" else "upload_refused") to emptyList()
                else -> Outcome.BROKEN to emptyList() }
        }
        /** La version publiée n'accepte que l'adresse HTTPS et la clé publique fixées à la compilation. */
        fun endpoint(s: Settings): Endpoint = if (BuildConfig.DEBUG && s.testServer.isNotEmpty()) Endpoint(s.testServer, s.testKey)
            else if (BuildConfig.SUPABASE_URL.startsWith("https://") && BuildConfig.SUPABASE_KEY.isNotEmpty()) Endpoint(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY) else Endpoint()
        fun validTestServer(v: String) = v.isBlank() || Regex("https?://[A-Za-z0-9.-]+(:\\d{2,5})?/?").matches(v.trim())
        /** Une clé secrète n'a rien à faire dans un téléphone : elle est refusée. */
        fun validTestKey(v: String) = v.isBlank() || Regex("sb_publishable_[A-Za-z0-9_-]+").matches(v.trim())
    }
}
