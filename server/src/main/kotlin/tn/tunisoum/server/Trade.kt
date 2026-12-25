package tn.tunisoum.server

import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import tn.tunisoum.domain.*
import java.sql.Connection
import java.sql.ResultSet
import java.time.Clock
import java.util.UUID

/** Fil d'événements par personne : une seule source pour les notifications, la messagerie et les négociations. */
class Events(private val db: Db, private val notifier: Notifier, private val clock: Clock) {
    /** Le compteur par personne est verrouillé jusqu'à la validation : aucun numéro ne peut être sauté par un lecteur. */
    fun Connection.emit(user: UUID, type: EventType, ref: String, title: String) {
        if (one("SELECT 1 FROM users WHERE id = ? AND deleted_at IS NULL", user) { 1 } == null) return
        val id = one("INSERT INTO notification_counters VALUES (?, 1) ON CONFLICT (user_id) DO UPDATE SET last = notification_counters.last + 1 RETURNING last", user) { it.getLong(1) }!!
        exec("INSERT INTO notifications VALUES (?, ?, ?, ?, ?, ?)", user, id, type, ref, title.take(160), clock.millis())
    }
    fun wake(vararg users: UUID) = notifier.wake(users.toList())

    private suspend fun read(user: UUID, since: Long): EventPage = db.tx {
        val e = list("SELECT * FROM notifications WHERE user_id = ? AND id > ? ORDER BY id LIMIT 200", user, since) { UserEvent(it.getLong("id"), it.enum("type"), it.getString("ref"), it.getString("title"), it.getLong("created_at")) }
        // since = -1 : l'appareil démarre et veut seulement savoir où il en est.
        EventPage(if (since < 0) emptyList() else e, e.lastOrNull()?.id?.takeIf { since >= 0 } ?: if (since < 0) one("SELECT last FROM notification_counters WHERE user_id = ?", user) { it.getLong(1) } ?: 0 else since)
    }
    suspend fun last(user: UUID): Long = db.tx { one("SELECT last FROM notification_counters WHERE user_id = ?", user) { it.getLong(1) } ?: 0 }
    /** Attend un signal pour cette personne ; faux si rien n'est venu à temps (un autre serveur a pu écrire). */
    suspend fun await(user: UUID, ms: Long): Boolean = withTimeoutOrNull(ms) { notifier.signals.filter { it == user }.first() } != null

    suspend fun page(c: Caller, before: Long?, limit: Int): NotificationPage = db.tx {
        val l = list("SELECT * FROM notifications WHERE user_id = ? AND id < ? ORDER BY id DESC LIMIT ?", c.id, before ?: Long.MAX_VALUE, limit + 1) { NotificationItem(it.getLong("id"), it.enum("type"), it.getString("ref"), it.getString("title"), it.getLong("created_at"), it.longOrNull("read_at") != null) }
        NotificationPage(l.take(limit), one("SELECT count(*) FROM notifications WHERE user_id = ? AND read_at IS NULL", c.id) { it.getInt(1) }!!, if (l.size > limit) l[limit - 1].id else null)
    }
    suspend fun read(c: Caller, upTo: Long) = db.tx<Unit> { exec("UPDATE notifications SET read_at = ? WHERE user_id = ? AND id <= ? AND read_at IS NULL", clock.millis(), c.id, upTo) }

    suspend fun poll(c: Caller, since: Long, waitMs: Long): EventPage {
        val end = clock.millis() + waitMs
        while (true) {
            val page = read(c.id, since); val left = end - clock.millis()
            if (since < 0 || page.events.isNotEmpty() || left <= 0) return page
            withTimeoutOrNull(minOf(left, 5_000)) { notifier.signals.filter { it == c.id }.first() }
        }
    }
    suspend fun cleanup() = db.tx { exec("DELETE FROM notifications WHERE created_at < ?", clock.millis() - 60 * DAY); exec("DELETE FROM listing_hits WHERE day < ?", (clock.millis() / DAY).toInt() - 365); exec("DELETE FROM advertisement_hits WHERE day < ?", (clock.millis() / DAY).toInt() - 365); exec("DELETE FROM otp_codes WHERE expires_at < ?", clock.millis()); exec("DELETE FROM sessions WHERE refresh_expires_at < ?", clock.millis()) }
}

class Trade(private val db: Db, private val limits: RateLimiter, private val events: Events, private val clock: Clock) {
    private class Neg(val n: Negotiation, val buyer: UUID, val seller: UUID, val order: UUID?, val buyerName: String, val sellerName: String) {
        fun party(u: UUID): Party? = when (u) { buyer -> Party.BUYER; seller -> Party.SELLER; else -> null }
        fun forUser(u: UUID): RemoteNegotiation { val me = party(u)!!; val buying = me == Party.BUYER
            return RemoteNegotiation(n.id, n.listingId, n.listingTitle, n.initialUnitMillimes, n.offers, n.status, n.expiresAt, n.updatedAt, me, (if (buying) seller else buyer).toString(), if (buying) sellerName else buyerName, order?.toString()) }
    }
    private val negSql = """SELECT n.*, (SELECT json_agg(json_build_object('by', f.by_party, 'quantity', f.quantity, 'unitMillimes', f.unit, 'conditions', f.conditions, 'at', f.created_at) ORDER BY f.position) FROM offers f WHERE f.negotiation_id = n.id) AS offers, o.id AS order_id, b.name AS bn, b.shop AS bs, s.name AS sn, s.shop AS ss FROM negotiations n JOIN users b ON b.id = n.buyer_id JOIN users s ON s.id = n.seller_id LEFT JOIN orders o ON o.negotiation_id = n.id"""
    private fun neg(r: ResultSet) = Neg(NegotiationEngine.effective(Negotiation(r.uuid("id").toString(), r.uuid("listing_id").toString(), r.getString("listing_title"), r.longOrNull("initial_unit"), json.decodeFromString(r.getString("offers")),
        r.enum("status"), r.getLong("expires_at"), r.getLong("updated_at")), clock.millis()), r.uuid("buyer_id"), r.uuid("seller_id"), r.getObject("order_id", UUID::class.java), r.getString("bs").ifBlank { r.getString("bn") }, r.getString("ss").ifBlank { r.getString("sn") })
    /** Verrouille d'abord, lit ensuite : dans une seule requête, les offres seraient celles d'avant l'attente du verrou. */
    private fun Connection.neg(id: UUID, c: Caller): Neg {
        one("SELECT 1 FROM negotiations WHERE id = ? AND (buyer_id = ? OR seller_id = ?) FOR UPDATE", id, c.id, c.id) { 1 } ?: notFound()
        return one("$negSql WHERE n.id = ?", id, map = ::neg)!!
    }

    private fun Connection.openListing(id: UUID, c: Caller): Pair<UUID, Listing> {
        val l = one("SELECT l.owner_id, l.payload FROM listings l JOIN users u ON u.id = l.owner_id WHERE l.id = ? AND ${Accounts.PUBLIC_LISTING} AND NOT u.blocked", id) { it.uuid("owner_id") to json.decodeFromString<ListingPayload>(it.getString("payload")).toListing() } ?: notFound()
        if (l.first == c.id) fail(HttpStatusCode.Conflict, "own_listing")
        with(Accounts) { if (areBlocked(c.id, l.first)) fail(HttpStatusCode.Forbidden, "blocked_user") }
        return l
    }

    suspend fun negotiations(c: Caller): List<RemoteNegotiation> = db.tx { list("$negSql WHERE n.buyer_id = ? OR n.seller_id = ? ORDER BY n.updated_at DESC LIMIT 300", c.id, c.id, map = ::neg).map { it.forUser(c.id) } }
    suspend fun negotiation(c: Caller, id: UUID): RemoteNegotiation = db.tx { neg(id, c).forUser(c.id) }

    suspend fun start(c: Caller, listing: UUID, r: OfferRequest): RemoteNegotiation {
        limits.check("nego:${c.id}", 60, DAY); val id = uuid(r.id)
        val done = db.tx {
            // Même identifiant envoyé deux fois (réponse perdue) : la première négociation est renvoyée.
            one("$negSql WHERE n.id = ?", id, map = ::neg)?.let { if (it.buyer != c.id) notFound(); return@tx it }
            val (seller, l) = openListing(listing, c)
            // Deux envois simultanés du même acheteur passent l'un après l'autre.
            one("SELECT 1 FROM users WHERE id = ? FOR UPDATE", c.id) { 1 }
            if (one("SELECT 1 FROM negotiations WHERE listing_id = ? AND buyer_id = ? AND status IN ('PENDING','COUNTERED') AND expires_at > ?", listing, c.id, clock.millis()) { 1 } != null) fail(HttpStatusCode.Conflict, "already_negotiating")
            val n = NegotiationEngine.start(r.id, l, r.quantity, r.unitMillimes, text(r.conditions), clock.millis()).orFail()
            exec("INSERT INTO negotiations (id, listing_id, listing_title, buyer_id, seller_id, initial_unit, status, expires_at, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?)", id, listing, l.title, c.id, seller, n.initialUnitMillimes, n.status, n.expiresAt, clock.millis(), clock.millis())
            offer(id, n); trace(id, c, "START", null, n)
            with(events) { emit(seller, EventType.NEGOTIATION, r.id, l.title) }
            neg(id, c)
        }
        events.wake(done.seller, done.buyer); return done.forUser(c.id)
    }
    private fun Connection.offer(id: UUID, n: Negotiation) = n.last.let { exec("INSERT INTO offers (negotiation_id, position, by_party, quantity, unit, conditions, created_at) VALUES (?,?,?,?,?,?,?)", id, n.offers.size, it.by, it.quantity, it.unitMillimes, it.conditions, it.at) }
    private fun Connection.trace(id: UUID, c: Caller, action: String, from: NegotiationStatus?, n: Negotiation) = exec("INSERT INTO offer_history (negotiation_id, actor_id, action, from_status, to_status, offers, created_at) VALUES (?,?,?,?,?,?,?)", id, c.id, action, from, n.status, n.offers.size, clock.millis())
    private fun text(s: String) = s.trim().also { if (it.length > 500) fail(HttpStatusCode.UnprocessableEntity, "invalid", listOf("conditions")) }
    private fun NegotiationResult.orFail(): Negotiation = when (this) { is NegotiationResult.Ok -> negotiation
        is NegotiationResult.Error -> fail(if (reason == NegotiationResult.Reason.INVALID_OFFER) HttpStatusCode.UnprocessableEntity else HttpStatusCode.Conflict, reason.name.lowercase()) }

    enum class Answer { COUNTER, ACCEPT, REFUSE, CANCEL }
    suspend fun answer(c: Caller, id: UUID, a: Answer, offer: OfferRequest?, confirmed: Boolean, seen: Int? = null): RemoteNegotiation {
        limits.check("nego:${c.id}", 300, DAY); val now = clock.millis()
        val done = db.tx {
            val g = neg(id, c); val me = g.party(c.id)!!
            with(Accounts) { if ((a == Answer.COUNTER || a == Answer.ACCEPT) && areBlocked(g.buyer, g.seller)) fail(HttpStatusCode.Forbidden, "blocked_user") }
            // Répondre à une offre que l'écran n'a pas encore montrée serait un accord sur un autre prix.
            if (seen != null && seen != g.n.offers.size) fail(HttpStatusCode.Conflict, "offer_changed")
            val n = when (a) {
                Answer.COUNTER -> NegotiationEngine.counter(g.n, me, offer!!.quantity, offer.unitMillimes, text(offer.conditions), now)
                Answer.ACCEPT -> NegotiationEngine.accept(g.n, me, confirmed, now); Answer.REFUSE -> NegotiationEngine.refuse(g.n, me, now); Answer.CANCEL -> NegotiationEngine.cancel(g.n, now)
            }.orFail()
            if (n.offers.size > 60) fail(HttpStatusCode.Conflict, "too_many_offers")
            if (a == Answer.COUNTER) offer(id, n); trace(id, c, a.name, g.n.status, n)
            exec("UPDATE negotiations SET status = ?, expires_at = ?, updated_at = ? WHERE id = ?", n.status, n.expiresAt, now, id)
            with(events) { emit(if (me == Party.BUYER) g.seller else g.buyer, EventType.NEGOTIATION, id.toString(), n.listingTitle) }
            neg(id, c)
        }
        events.wake(done.buyer, done.seller); return done.forUser(c.id)
    }

    // --- Commandes : elles naissent d'un accord, sur demande de l'acheteur, et n'engagent le vendeur qu'après sa confirmation.
    private val orderSql = """SELECT o.*, b.name AS bn, b.shop AS bs, s.name AS sn, s.shop AS ss, EXISTS (SELECT 1 FROM reviews r WHERE r.order_id = o.id AND r.author_id = ?) AS reviewed FROM orders o JOIN users b ON b.id = o.buyer_id JOIN users s ON s.id = o.seller_id"""
    private fun order(r: ResultSet, me: UUID): Order { val buying = r.uuid("buyer_id") == me; val unit = r.getLong("unit"); val q = r.getInt("quantity")
        return Order(r.uuid("id").toString(), r.uuid("negotiation_id").toString(), r.uuid("listing_id").toString(), r.getString("listing_title"), q, unit, Math.multiplyExact(unit, q.toLong()), r.enum("status"), r.getBoolean("delivery"), r.getString("address"), r.getString("note"),
            if (buying) Party.BUYER else Party.SELLER, r.uuid(if (buying) "seller_id" else "buyer_id").toString(), if (buying) r.getString("ss").ifBlank { r.getString("sn") } else r.getString("bs").ifBlank { r.getString("bn") }, json.decodeFromString(r.getString("events")), r.getBoolean("reviewed"), r.getLong("created_at"), r.getLong("updated_at")) }
    private fun Connection.order(id: UUID, me: UUID) = one("$orderSql WHERE o.id = ? AND (o.buyer_id = ? OR o.seller_id = ?) FOR UPDATE OF o", me, id, me, me) { order(it, me) } ?: notFound()
    suspend fun orders(c: Caller): List<Order> = db.tx { list("$orderSql WHERE o.buyer_id = ? OR o.seller_id = ? ORDER BY o.updated_at DESC LIMIT 300", c.id, c.id, c.id) { order(it, c.id) } }

    suspend fun place(c: Caller, negotiation: UUID, r: OrderRequest): Order {
        if (r.delivery && r.address.trim().length < 5) fail(HttpStatusCode.UnprocessableEntity, "invalid", listOf("address"))
        if (r.address.length > 300 || r.note.length > 500) fail(HttpStatusCode.UnprocessableEntity, "invalid", listOf("address", "note"))
        val now = clock.millis()
        val (o, seller) = db.tx {
            val g = neg(negotiation, c)
            if (g.buyer != c.id) fail(HttpStatusCode.Forbidden, "buyer_only")
            if (g.n.status != NegotiationStatus.ACCEPTED) fail(HttpStatusCode.Conflict, "not_accepted")
            val id = g.order ?: UUID.randomUUID().also { id ->
                exec("INSERT INTO orders VALUES (?,?,?,?,?,?,?,?,'PLACED',?,?,?,?::jsonb,?,?)", id, negotiation, uuid(g.n.listingId), g.n.listingTitle, g.buyer, g.seller, g.n.last.quantity, g.n.last.unitMillimes, r.delivery, r.address.trim(), r.note.trim(),
                    json.encodeToString(listOf(OrderEvent("PLACED", Party.BUYER, "", now))), now, now)
                with(events) { emit(g.seller, EventType.ORDER, id.toString(), g.n.listingTitle) }
            }
            order(id, c.id) to g.seller
        }
        events.wake(seller, c.id); return o
    }

    suspend fun act(c: Caller, id: UUID, r: OrderActionRequest): Order {
        val now = clock.millis(); if (r.note.length > 500) fail(HttpStatusCode.UnprocessableEntity, "invalid", listOf("note"))
        if (r.action == OrderAction.DISPUTE && r.note.isBlank()) fail(HttpStatusCode.UnprocessableEntity, "reason_required")
        val o = db.tx {
            val o = order(id, c.id); val next = OrderEngine.next(o.status, r.action, o.iAm) ?: fail(HttpStatusCode.Conflict, "not_allowed")
            if (r.action == OrderAction.CONFIRM) stock(uuid(o.listingId), -o.quantity, id, c.id)
            if (r.action == OrderAction.CANCEL && o.status == OrderStatus.CONFIRMED) stock(uuid(o.listingId), o.quantity, id, c.id)
            exec("UPDATE orders SET status = ?, events = ?::jsonb, updated_at = ? WHERE id = ?", next, json.encodeToString(o.events + OrderEvent(r.action.name, o.iAm, r.note.trim(), now)), now, id)
            with(events) { emit(uuid(o.peerId), EventType.ORDER, id.toString(), o.listingTitle) }
            order(id, c.id)
        }
        events.wake(uuid(o.peerId), c.id); return o
    }
    /** Le stock n'est réservé qu'à la confirmation du vendeur. Une annonce sans quantité n'est pas suivie. */
    private fun Connection.stock(listing: UUID, delta: Int, order: UUID, actor: UUID) {
        val q = one("SELECT quantity FROM listings WHERE id = ? FOR UPDATE", listing) { it.longOrNull("quantity") } ?: return
        if (q + delta < 0) fail(HttpStatusCode.Conflict, "not_enough_stock")
        exec("UPDATE listings SET quantity = ?, payload = jsonb_set(payload, '{quantity}', to_jsonb(?::int)), updated_at = ? WHERE id = ? AND removed_at IS NULL", (q + delta).toInt(), (q + delta).toInt(), clock.millis(), listing)
        exec("INSERT INTO inventory_movements (listing_id, delta, quantity_after, reason, order_id, actor_id, created_at) VALUES (?,?,?,?,?,?,?)", listing, delta, (q + delta).toInt(), if (delta < 0) "ORDER" else "ORDER_CANCELLED", order, actor, clock.millis())
    }

    suspend fun review(c: Caller, id: UUID, r: ReviewRequest) {
        if (r.rating !in 1..5 || r.comment.length > 600) fail(HttpStatusCode.UnprocessableEntity, "invalid", listOf("rating"))
        db.tx { val o = order(id, c.id); if (o.status != OrderStatus.RECEIVED) fail(HttpStatusCode.Conflict, "not_received")
            if (exec("INSERT INTO reviews (order_id, author_id, target_id, rating, comment, created_at) VALUES (?,?,?,?,?,?) ON CONFLICT DO NOTHING", id, c.id, uuid(o.peerId), r.rating, r.comment.trim(), clock.millis()) == 0) fail(HttpStatusCode.Conflict, "already_reviewed") }
    }

    // --- Messagerie
    private val convSql = """SELECT c.*, b.name AS bn, b.shop AS bs, s.name AS sn, s.shop AS ss, (SELECT count(*) FROM messages m WHERE m.conversation_id = c.id AND m.sender_id <> ? AND m.seq > CASE WHEN c.buyer_id = ? THEN c.buyer_read ELSE c.seller_read END) AS unread,
        EXISTS (SELECT 1 FROM blocks k WHERE (k.user_id = c.buyer_id AND k.blocked_id = c.seller_id) OR (k.user_id = c.seller_id AND k.blocked_id = c.buyer_id)) AS blocked FROM conversations c JOIN users b ON b.id = c.buyer_id JOIN users s ON s.id = c.seller_id"""
    private fun conv(r: ResultSet, me: UUID): Conversation { val buying = r.uuid("buyer_id") == me
        return Conversation(r.uuid("id").toString(), r.uuid("listing_id").toString(), r.getString("listing_title"), r.uuid(if (buying) "seller_id" else "buyer_id").toString(), if (buying) r.getString("ss").ifBlank { r.getString("sn") } else r.getString("bs").ifBlank { r.getString("bn") },
            r.getString("last_text"), r.getLong("last_at"), r.getInt("unread"), r.getBoolean("blocked")) }
    private fun Connection.conv(id: UUID, me: UUID) = one("$convSql WHERE c.id = ? AND (c.buyer_id = ? OR c.seller_id = ?)", me, me, id, me, me) { conv(it, me) } ?: notFound()
    suspend fun conversations(c: Caller): List<Conversation> = db.tx { list("$convSql WHERE (c.buyer_id = ? OR c.seller_id = ?) AND c.last_seq > 0 ORDER BY c.last_at DESC LIMIT 300", c.id, c.id, c.id, c.id) { conv(it, c.id) } }

    suspend fun open(c: Caller, listing: UUID): Conversation {
        limits.check("conv:${c.id}", 60, DAY)
        return db.tx {
            one("$convSql WHERE c.listing_id = ? AND c.buyer_id = ?", c.id, c.id, listing, c.id) { conv(it, c.id) } ?: run {
                val (seller, l) = openListing(listing, c)
                exec("INSERT INTO conversations (id, listing_id, listing_title, buyer_id, seller_id, last_at) VALUES (?,?,?,?,?,?) ON CONFLICT DO NOTHING", UUID.randomUUID(), listing, l.title, c.id, seller, clock.millis())
                one("$convSql WHERE c.listing_id = ? AND c.buyer_id = ?", c.id, c.id, listing, c.id) { conv(it, c.id) }!!
            }
        }
    }
    suspend fun send(c: Caller, conversation: UUID, r: MessageRequest): ChatMessage {
        limits.check("msg:${c.id}", 40, MINUTE); val id = uuid(r.id); val body = r.body.trim(); val media = r.mediaId?.let(::uuid)
        if ((body.isEmpty() && media == null) || body.length > Api.MAX_MESSAGE) fail(HttpStatusCode.UnprocessableEntity, "invalid", listOf("body"))
        val (m, peer) = db.tx {
            one("SELECT * FROM messages WHERE id = ?", id) { it.uuid("sender_id") to message(it, c.id) }?.let { (s, m) -> if (s != c.id || m.conversationId != conversation.toString()) notFound(); return@tx m to null }
            val v = conv(conversation, c.id); if (v.blocked) fail(HttpStatusCode.Forbidden, "blocked_user")
            if (media != null && one("SELECT 1 FROM media WHERE id = ? AND owner_id = ?", media, c.id) { 1 } == null) fail(HttpStatusCode.UnprocessableEntity, "invalid", listOf("media"))
            val now = clock.millis()
            val seq = one("UPDATE conversations SET last_seq = last_seq + 1, last_text = ?, last_at = ? WHERE id = ? RETURNING last_seq", body.take(140), now, conversation) { it.getLong(1) }!!
            exec("INSERT INTO messages VALUES (?,?,?,?,?,?,?)", id, conversation, seq, c.id, body, media, now)
            with(events) { emit(uuid(v.peerId), EventType.MESSAGE, conversation.toString(), v.listingTitle) }
            ChatMessage(r.id, seq, conversation.toString(), true, body, r.mediaId, now) to uuid(v.peerId)
        }
        if (peer != null) events.wake(peer); return m
    }
    private fun message(r: ResultSet, me: UUID) = ChatMessage(r.uuid("id").toString(), r.getLong("seq"), r.uuid("conversation_id").toString(), r.uuid("sender_id") == me, r.getString("body"), r.getString("media_id"), r.getLong("created_at"))
    suspend fun messages(c: Caller, conversation: UUID, after: Long): List<ChatMessage> = db.tx {
        conv(conversation, c.id)
        // Première ouverture : les plus récents. Ensuite : la suite, dans l'ordre, sans trou.
        if (after <= 0) list("SELECT * FROM messages WHERE conversation_id = ? ORDER BY seq DESC LIMIT 200", conversation) { message(it, c.id) }.reversed()
        else list("SELECT * FROM messages WHERE conversation_id = ? AND seq > ? ORDER BY seq LIMIT 200", conversation, after) { message(it, c.id) }
    }
    suspend fun read(c: Caller, conversation: UUID, seq: Long) = db.tx<Unit> {
        conv(conversation, c.id)
        exec("UPDATE conversations SET buyer_read = CASE WHEN buyer_id = ? THEN greatest(buyer_read, least(?, last_seq)) ELSE buyer_read END, seller_read = CASE WHEN seller_id = ? THEN greatest(seller_read, least(?, last_seq)) ELSE seller_read END WHERE id = ?", c.id, seq, c.id, seq, conversation)
    }
}
