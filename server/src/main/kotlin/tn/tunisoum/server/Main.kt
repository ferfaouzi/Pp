package tn.tunisoum.server

import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.*
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import org.slf4j.LoggerFactory
import tn.tunisoum.domain.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Clock
import java.util.UUID

private val logger = LoggerFactory.getLogger("tunisoum")

fun main() {
    val config = Config.fromEnv(); val db = Db(config); db.migrate()
    val sms = config.smsUrl?.let { HttpSmsSender(it, config.smsToken) } ?: if (config.devCodes) LogSmsSender() else null
    if (sms == null) logger.warn("Aucune passerelle SMS : personne ne pourra se connecter tant que TUNISOUM_SMS_URL n'est pas défini")
    if (config.devCodes) logger.warn("TUNISOUM_DEV_CODES=1 : les codes sont écrits dans le journal. À ne jamais activer en production")
    server(config, db, sms).also { s -> Runtime.getRuntime().addShutdownHook(Thread { s.stop(1_000, 5_000); db.close() }) }.start(wait = true)
}

fun server(config: Config, db: Db, sms: SmsSender?, clock: Clock = Clock.systemUTC()): EmbeddedServer<*, *> = embeddedServer(CIO, port = config.port, host = "0.0.0.0") { tunisoum(config, db, sms, clock) }

/** Corps lu avec une limite stricte, même si l'en-tête Content-Length ment ou manque. */
private suspend fun ApplicationCall.bytes(max: Int): ByteArray {
    if ((request.contentLength() ?: 0) > max) fail(HttpStatusCode.PayloadTooLarge, "too_large")
    val ch = receiveChannel(); val out = ByteArrayOutputStream(); val buf = ByteArray(1 shl 14)
    while (true) { val n = ch.readAvailable(buf, 0, buf.size); if (n < 0) break; if (out.size() + n > max) fail(HttpStatusCode.PayloadTooLarge, "too_large"); out.write(buf, 0, n) }
    return out.toByteArray()
}
private suspend inline fun <reified T> ApplicationCall.body(): T = tn.tunisoum.server.json.decodeFromString(bytes(200_000).decodeToString())
private inline fun <reified E : Enum<E>> choice(q: Parameters, k: String): E? = q[k]?.let { v -> enumValues<E>().find { it.name == v } ?: fail(HttpStatusCode.BadRequest, "bad_$k") }
private fun ApplicationCall.id(name: String = "id"): UUID = uuid(parameters[name])

fun Application.tunisoum(config: Config, db: Db, sms: SmsSender?, clock: Clock) {
    val limits = RateLimiter(db, clock); val notifier = Notifier(); val events = Events(db, notifier, clock); val accounts = Accounts(db, config, sms, limits, clock)
    val catalog = Catalog.parse(Db::class.java.getResource("/catalog.json")!!.readText()); val listings = Listings(db, limits, events, catalog, clock, config.secret)
    val media = MediaStore(db, File(config.mediaDir), limits, clock); val trade = Trade(db, limits, events, clock); val admin = Admin(db, listings, events, clock)
    val catalogJson = Db::class.java.getResource("/catalog.json")!!.readText(); val adminPage = Db::class.java.getResource("/admin/index.html")!!.readText(); val adminJs = Db::class.java.getResource("/admin/admin.js")!!.readText()

    install(ContentNegotiation) { json(tn.tunisoum.server.json) }
    install(DefaultHeaders) { header("X-Content-Type-Options", "nosniff"); header("Referrer-Policy", "no-referrer"); header("X-Frame-Options", "DENY"); header("Strict-Transport-Security", "max-age=31536000") }
    install(StatusPages) {
        exception<ApiException> { call, e -> call.respond(e.status, ApiError(e.code, e.details)) }
        exception<SerializationException> { call, _ -> call.respond(HttpStatusCode.BadRequest, ApiError("bad_json")) }
        exception<Throwable> { call, e -> if (e is CancellationException) throw e
            // Le détail reste dans le journal ; l'extérieur ne reçoit qu'un numéro à communiquer au support.
            val ref = newToken().take(8); logger.error("Erreur $ref ${call.request.httpMethod.value} ${call.request.path()}", e); call.respond(HttpStatusCode.InternalServerError, ApiError("server_error", listOf(ref))) }
        status(HttpStatusCode.NotFound) { call, s -> call.respond(s, ApiError("not_found")) }
    }
    launch { while (true) { try { media.cleanup(); events.cleanup() } catch (e: CancellationException) { throw e } catch (e: Exception) { logger.error("Nettoyage", e) }; delay(6 * HOUR) } }

    // Derrière un proxy, seule la dernière adresse de X-Forwarded-For, ajoutée par lui, est fiable.
    fun ip(c: ApplicationCall) = (if (config.trustProxy) c.request.header("X-Forwarded-For")?.substringAfterLast(',')?.trim() else null) ?: c.request.local.remoteAddress
    suspend fun maybe(c: ApplicationCall): Caller? = c.request.header(HttpHeaders.Authorization)?.takeIf { it.startsWith("Bearer ") }?.let { accounts.authenticate(it.removePrefix("Bearer ").trim()) }
    suspend fun caller(c: ApplicationCall): Caller { c.response.header(HttpHeaders.CacheControl, "no-store"); return maybe(c) ?: fail(HttpStatusCode.Unauthorized, "unauthorized") }

    routing {
        get("/health") { db.tx { one("SELECT 1") { 1 } }; call.respondText("ok") }
        get("/admin") { call.response.header("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'unsafe-inline'; img-src 'self'; connect-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'"); call.respondText(adminPage, ContentType.Text.Html) }
        get("/admin/admin.js") { call.respondText(adminJs, ContentType.Text.JavaScript) }
        get("/media/{id}/{size}") { val size = call.parameters["size"]!!.removeSuffix(".jpg"); if (size !in MediaStore.NAMES) notFound(); val f = media.file(call.id(), size); if (!f.isFile) notFound()
            call.response.header(HttpHeaders.CacheControl, "public, max-age=31536000, immutable"); call.respondFile(f) }
        route(Api.V1) {
            get("/catalog") { call.respondText(catalogJson, ContentType.Application.Json) }
            post("/auth/code") { accounts.requestCode(call.body<OtpRequest>().phone, ip(call)); call.respond(HttpStatusCode.NoContent) }
            post("/auth/verify") { val r = call.body<OtpVerify>(); call.respond(accounts.verify(r.phone, r.code, r.device, ip(call))) }
            post("/auth/refresh") { limits.check("refresh:${ip(call)}", 300, HOUR); call.respond(accounts.refresh(call.body<RefreshRequest>().refreshToken)) }
            post("/auth/logout") { accounts.logout(caller(call), call.request.queryParameters["everywhere"] == "1"); call.respond(HttpStatusCode.NoContent) }

            get("/me") { call.respond(accounts.me(caller(call))) }
            put("/me") { val c = caller(call); call.respond(accounts.update(c, call.body())) }
            get("/me/export") { val c = caller(call); limits.check("export:${c.id}", 5, DAY); call.respondText(accounts.export(c), ContentType.Application.Json) }
            delete("/me") { media.delete(accounts.delete(caller(call))); call.respond(HttpStatusCode.NoContent) }
            get("/me/listings") { call.respond(listings.mine(caller(call))) }
            get("/me/stats") { call.respond(listings.stats(caller(call))) }
            get("/events") { val c = caller(call); val q = call.request.queryParameters; call.respond(events.poll(c, q["since"]?.toLongOrNull() ?: -1, (q["wait"]?.toLongOrNull() ?: 0).coerceIn(0, 25) * 1000)) }

            get("/users/{id}") { call.respond(accounts.publicUser(call.id())) }
            get("/users/{id}/reviews") { call.respond(accounts.reviews(call.id())) }
            put("/blocks/{id}") { accounts.block(caller(call), call.id(), true); call.respond(HttpStatusCode.NoContent) }
            delete("/blocks/{id}") { accounts.block(caller(call), call.id(), false); call.respond(HttpStatusCode.NoContent) }
            post("/reports") { val c = caller(call); accounts.report(c, call.body()); call.respond(HttpStatusCode.NoContent) }

            get("/listings") { limits.check("search:${ip(call)}", 240, MINUTE); val q = call.request.queryParameters
                val f = SearchFilter(q["q"].orEmpty().take(120), q.getAll("kind").orEmpty().map { v -> ListingKind.entries.find { it.name == v } ?: fail(HttpStatusCode.BadRequest, "bad_kind") }.toSet(), q["category"], q["subcategory"], q["governorate"], q["min"]?.toLongOrNull(), q["max"]?.toLongOrNull(),
                    choice<SearchFilter.ConditionFilter>(q, "condition") ?: SearchFilter.ConditionFilter.ANY, q["wholesale"] == "1", q["free"] == "1", q["negotiable"] == "1", q["delivery"] == "1", q["warranty"] == "1", q["promo"] == "1", choice<SortBy>(q, "sort") ?: SortBy.RELEVANCE)
                call.respond(listings.search(f, q["seller"]?.let(::uuid), (q["offset"]?.toIntOrNull() ?: 0).coerceIn(0, Listings.MAX_OFFSET), (q["limit"]?.toIntOrNull() ?: 40).coerceIn(1, 100))) }
            get("/listings/{id}") { call.respond(listings.get(call.id(), maybe(call), ip(call))) }
            put("/listings/{id}") { val c = caller(call); val p = call.body<ListingPayload>(); if (uuid(p.id) != call.id()) fail(HttpStatusCode.BadRequest, "bad_id"); call.respond(listings.put(c, p)) }
            delete("/listings/{id}") { listings.remove(caller(call), call.id()); call.respond(HttpStatusCode.NoContent) }
            put("/listings/{id}/paused") { val c = caller(call); listings.pause(c, call.id(), call.body<PausedRequest>().paused); call.respond(HttpStatusCode.NoContent) }
            get("/listings/{id}/contact") { call.respond(listings.contact(caller(call), call.id())) }
            post("/media") { val c = caller(call); call.respond(HttpStatusCode.Created, media.save(c, call.bytes(MediaStore.MAX_BYTES))) }

            post("/listings/{id}/negotiations") { val c = caller(call); call.respond(trade.start(c, call.id(), call.body())) }
            get("/negotiations") { call.respond(trade.negotiations(caller(call))) }
            get("/negotiations/{id}") { call.respond(trade.negotiation(caller(call), call.id())) }
            post("/negotiations/{id}/counter") { val c = caller(call); call.respond(trade.answer(c, call.id(), Trade.Answer.COUNTER, call.body(), false)) }
            post("/negotiations/{id}/accept") { val c = caller(call); call.respond(trade.answer(c, call.id(), Trade.Answer.ACCEPT, null, call.body<AnswerRequest>().confirmed)) }
            post("/negotiations/{id}/refuse") { call.respond(trade.answer(caller(call), call.id(), Trade.Answer.REFUSE, null, false)) }
            post("/negotiations/{id}/cancel") { call.respond(trade.answer(caller(call), call.id(), Trade.Answer.CANCEL, null, false)) }
            post("/negotiations/{id}/order") { val c = caller(call); call.respond(trade.place(c, call.id(), call.body())) }
            get("/orders") { call.respond(trade.orders(caller(call))) }
            post("/orders/{id}/action") { val c = caller(call); call.respond(trade.act(c, call.id(), call.body())) }
            post("/orders/{id}/review") { val c = caller(call); trade.review(c, call.id(), call.body()); call.respond(HttpStatusCode.NoContent) }

            get("/conversations") { call.respond(trade.conversations(caller(call))) }
            post("/conversations") { val c = caller(call); call.respond(trade.open(c, uuid(call.body<ConversationRequest>().listingId))) }
            get("/conversations/{id}/messages") { call.respond(trade.messages(caller(call), call.id(), call.request.queryParameters["after"]?.toLongOrNull() ?: 0)) }
            post("/conversations/{id}/messages") { val c = caller(call); call.respond(trade.send(c, call.id(), call.body())) }
            put("/conversations/{id}/read/{seq}") { trade.read(caller(call), call.id(), call.parameters["seq"]?.toLongOrNull() ?: 0); call.respond(HttpStatusCode.NoContent) }

            route("/admin") {
                get("/stats") { call.respond(admin.stats(caller(call))) }
                get("/listings") { val c = caller(call); call.respond(admin.listings(c, Moderation.entries.find { it.name == call.request.queryParameters["moderation"] }, call.request.queryParameters["q"].orEmpty())) }
                post("/listings/{id}/moderate") { val c = caller(call); admin.moderate(c, call.id(), call.body()); call.respond(HttpStatusCode.NoContent) }
                post("/listings/{id}/promote") { val c = caller(call); admin.promote(c, call.id(), call.body()); call.respond(HttpStatusCode.NoContent) }
                get("/users") { call.respond(admin.users(caller(call), call.request.queryParameters["q"].orEmpty().trim())) }
                post("/users/{id}/block") { val c = caller(call); admin.block(c, call.id(), call.body()); call.respond(HttpStatusCode.NoContent) }
                post("/users/{id}/verify") { val c = caller(call); admin.verify(c, call.id(), call.body()); call.respond(HttpStatusCode.NoContent) }
                post("/users/{id}/role") { val c = caller(call); admin.role(c, call.id(), call.body()); call.respond(HttpStatusCode.NoContent) }
                get("/reports") { call.respond(admin.reports(caller(call))) }
                post("/reports/{id}/resolve") { val c = caller(call); admin.resolve(c, call.id(), call.body()); call.respond(HttpStatusCode.NoContent) }
                get("/orders") { val c = caller(call); call.respond(admin.orders(c, OrderStatus.entries.find { it.name == call.request.queryParameters["status"] })) }
                post("/orders/{id}/settle") { val c = caller(call); admin.settle(c, call.id(), call.body()); call.respond(HttpStatusCode.NoContent) }
                get("/audit") { call.respond(admin.audit(caller(call))) }
                get("/export/{what}") { val c = caller(call); call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"tunisoum-${call.parameters["what"]!!.filter(Char::isLetter)}.csv\""); call.respondText(admin.csv(c, call.parameters["what"]!!), ContentType.Text.CSV.withCharset(Charsets.UTF_8)) }
            }
        }
    }
}
