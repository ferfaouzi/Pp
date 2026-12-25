package tn.tunisoum.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.HttpException
import retrofit2.http.*
import tn.tunisoum.app.BuildConfig
import tn.tunisoum.domain.*
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

interface TunisoumApi {
    @POST("auth/code") suspend fun requestCode(@Body b: OtpRequest)
    @POST("auth/verify") suspend fun verify(@Body b: OtpVerify): Tokens
    @POST("auth/logout") suspend fun logout(@Query("everywhere") everywhere: Int)
    @GET("me") suspend fun me(): Me
    @PUT("me") suspend fun saveMe(@Body b: AccountProfile): Me
    @Streaming @GET("me/export") suspend fun export(): ResponseBody
    @DELETE("me") suspend fun deleteAccount()
    @GET("me/listings") suspend fun myListings(): List<RemoteListing>
    @GET("me/stats") suspend fun myStats(): List<ListingStats>
    @GET("events") suspend fun events(@Query("since") since: Long, @Query("wait") waitSeconds: Int): EventPage

    @GET("users/{id}") suspend fun user(@Path("id") id: String): PublicUser
    @GET("users/{id}/reviews") suspend fun reviews(@Path("id") id: String): List<Review>
    @PUT("blocks/{id}") suspend fun block(@Path("id") id: String)
    @DELETE("blocks/{id}") suspend fun unblock(@Path("id") id: String)
    @POST("reports") suspend fun report(@Body b: ReportRequest)

    @GET("listings") suspend fun search(@Query("kind") kinds: List<String>, @QueryMap filter: Map<String, String>): ListingPage
    @GET("listings/{id}") suspend fun listing(@Path("id") id: String): RemoteListing
    @PUT("listings/{id}") suspend fun put(@Path("id") id: String, @Body b: ListingPayload): RemoteListing
    @DELETE("listings/{id}") suspend fun delete(@Path("id") id: String)
    @PUT("listings/{id}/paused") suspend fun pause(@Path("id") id: String, @Body b: PausedRequest)
    @GET("listings/{id}/contact") suspend fun contact(@Path("id") id: String): ContactInfo
    @POST("media") suspend fun upload(@Body image: RequestBody): MediaUploaded

    @POST("listings/{id}/negotiations") suspend fun negotiate(@Path("id") listing: String, @Body b: OfferRequest): RemoteNegotiation
    @GET("negotiations") suspend fun negotiations(): List<RemoteNegotiation>
    @POST("negotiations/{id}/counter") suspend fun counter(@Path("id") id: String, @Body b: OfferRequest): RemoteNegotiation
    @POST("negotiations/{id}/accept") suspend fun accept(@Path("id") id: String, @Body b: AnswerRequest): RemoteNegotiation
    @POST("negotiations/{id}/refuse") suspend fun refuse(@Path("id") id: String): RemoteNegotiation
    @POST("negotiations/{id}/cancel") suspend fun cancel(@Path("id") id: String): RemoteNegotiation
    @POST("negotiations/{id}/order") suspend fun order(@Path("id") negotiation: String, @Body b: OrderRequest): Order
    @GET("orders") suspend fun orders(): List<Order>
    @POST("orders/{id}/action") suspend fun act(@Path("id") id: String, @Body b: OrderActionRequest): Order
    @POST("orders/{id}/review") suspend fun review(@Path("id") id: String, @Body b: ReviewRequest)

    @GET("conversations") suspend fun conversations(): List<Conversation>
    @POST("conversations") suspend fun converse(@Body b: ConversationRequest): Conversation
    @GET("conversations/{id}/messages") suspend fun messages(@Path("id") id: String, @Query("after") after: Long): List<ChatMessage>
    @POST("conversations/{id}/messages") suspend fun send(@Path("id") id: String, @Body b: MessageRequest): ChatMessage
    @PUT("conversations/{id}/read/{seq}") suspend fun read(@Path("id") id: String, @Path("seq") seq: Long)
}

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
data class Session(val server: String, val userId: String, val phone: String, val access: String, val refresh: String, val expiresAt: Long)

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

/** Accès au serveur. L'application reste utilisable quand il est absent, coupé, ou que l'utilisateur n'a pas de compte. */
@Singleton
class Backend @Inject constructor(private val session: SessionStore, private val settings: SettingsRepository) {
    private class Client(val url: String, val api: TunisoumApi)
    @Volatile private var client: Client? = null

    val url: Flow<String> = settings.settings.map { address(it.testServer) }.distinctUntilChanged()
    val configured: Flow<Boolean> = url.map { it.isNotEmpty() }
    /** Compte connecté sur le serveur actuel. */
    val account: Flow<Session?> = combine(session.state, url) { s, u -> s?.takeIf { it.server == u && u.isNotEmpty() } }.distinctUntilChanged()

    suspend fun currentUrl() = address(settings.current().testServer)
    suspend fun signedIn(): Session? = session.current?.takeIf { it.server == currentUrl() && it.server.isNotEmpty() }

    private suspend fun api(): TunisoumApi? {
        val u = currentUrl(); if (u.isEmpty()) return null
        return (client?.takeIf { it.url == u } ?: Client(u, AppModule.retrofit("$u${Api.V1}/", http(u)).create(TunisoumApi::class.java)).also { client = it }).api
    }

    /** Le dernier appel a reçu une réponse. Android peut dire « sans Internet » alors que le serveur répond. */
    val reachable: StateFlow<Boolean> get() = _reachable
    private val _reachable = MutableStateFlow(false)

    suspend fun <T> call(block: suspend TunisoumApi.() -> T): Outcome<T> = attempt(block).also { _reachable.value = it is Outcome.Ok || it is Outcome.Failed && it.http != 0 }

    private suspend fun <T> attempt(block: suspend TunisoumApi.() -> T): Outcome<T> {
        val api = api() ?: return Outcome.Failed(Outcome.NO_SERVER)
        return try { Outcome.Ok(api.block()) } catch (e: HttpException) {
            val body = try { e.response()?.errorBody()?.string()?.let { json.decodeFromString<ApiError>(it) } } catch (x: IOException) { null } catch (x: SerializationException) { null }
            when {
                // Le renouvellement n'a pas abouti faute de réseau : la session existe encore, on réessaiera.
                e.code() == 401 && body?.error != "wrong_code" -> if (signedIn() != null) Outcome.Failed(Outcome.OFFLINE) else Outcome.Failed(Outcome.SIGNED_OUT, 401)
                else -> Outcome.Failed(body?.error ?: Outcome.BROKEN, e.code(), body?.details.orEmpty())
            }
        } catch (e: IOException) { Outcome.Failed(Outcome.OFFLINE) } catch (e: SerializationException) { Outcome.Failed(Outcome.BROKEN, 500) }
    }

    private fun http(url: String): OkHttpClient {
        val plain = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).writeTimeout(40, TimeUnit.SECONDS).followRedirects(false).build()
        fun token() = session.current?.takeIf { it.server == url }
        return plain.newBuilder()
            .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("Accept", "application/json").apply { token()?.let { header("Authorization", "Bearer ${it.access}") } }.build()) }
            .authenticator(Authenticator { _, response ->
                val used = response.request.header("Authorization") ?: return@Authenticator null
                if (response.priorResponse != null) return@Authenticator null
                val fresh = synchronized(this) {
                    val s = token() ?: return@Authenticator null
                    // Un autre appel a déjà renouvelé le jeton pendant celui-ci.
                    if (used != "Bearer ${s.access}") s else renew(plain, url, s)
                } ?: return@Authenticator null
                response.request.newBuilder().header("Authorization", "Bearer ${fresh.access}").build()
            }).build()
    }
    /** Si la personne s'est déconnectée pendant le renouvellement, la session ne renaît pas. */
    private fun renew(http: OkHttpClient, url: String, s: Session): Session? = try {
        http.newCall(Request.Builder().url("$url${Api.V1}/auth/refresh").post(json.encodeToString(RefreshRequest(s.refresh)).toRequestBody(JSON)).build()).execute().use { r ->
            when {
                r.isSuccessful -> json.decodeFromString<Tokens>(r.body!!.string()).let { t -> s.copy(access = t.accessToken, refresh = t.refreshToken, expiresAt = t.expiresAt) }.takeIf { session.current?.refresh == s.refresh }?.also(session::save)
                r.code == 401 || r.code == 403 -> { session.clear(); null }
                else -> null
            }
        }
    } catch (e: IOException) { null } catch (e: SerializationException) { null }

    companion object {
        private val json: Json get() = AppModule.json
        private val JSON = "application/json".toMediaType()
        /** La version publiée n'accepte que l'adresse HTTPS fixée à la compilation. */
        fun address(test: String): String = if (BuildConfig.DEBUG && test.isNotEmpty()) test else BuildConfig.API_BASE_URL.trimEnd('/').takeIf { it.startsWith("https://") }.orEmpty()
        fun validTestServer(v: String) = v.isBlank() || Regex("https?://[A-Za-z0-9.-]+(:\\d{2,5})?/?").matches(v.trim())
    }
}
