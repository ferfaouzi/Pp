package tn.tunisoum.app.data

import android.net.Uri
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tn.tunisoum.domain.*
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Deux façons de négocier. Par le serveur, chacun répond depuis son compte. Sans serveur, l'utilisateur tient
 * un carnet personnel et note lui-même la réponse reçue ; l'écran le dit clairement.
 */
@Singleton
class TradeRepository @Inject constructor(private val dao: TradeDao, private val clock: Clock, private val backend: Backend) {
    private fun NegotiationRow.live() = copy(negotiation = NegotiationEngine.effective(negotiation, clock.millis()))
    val negotiations: Flow<List<NegotiationRow>> = dao.observeNegotiations().map { r -> r.map { it.live() } }
    val inquiries: Flow<List<InquiryRow>> = dao.observeInquiries()
    val orders: Flow<List<Order>> = dao.observeOrders().map { r -> r.map { it.order } }
    fun observe(id: String): Flow<NegotiationRow?> = dao.observeNegotiation(id).map { it?.live() }
    fun observeOrder(id: String): Flow<Order?> = dao.observeOrder(id).map { it?.order }

    /** Vrai si l'annonce d'une autre personne vient du serveur : l'offre lui est alors réellement envoyée. */
    fun isRemote(l: Listing) = !l.isMine && !l.isDemo

    suspend fun start(l: Listing, quantity: Int, unit: Long, conditions: String): Outcome<String> {
        if (isRemote(l)) return backend.call { negotiate(OfferBody(UUID.randomUUID().toString(), listingId = l.id, quantity = quantity, unitMillimes = unit, conditions = conditions.trim())) }.onOk { dao.upsert(it.row()) }.map { it.id }
        return local(NegotiationEngine.start(UUID.randomUUID().toString(), l, quantity, unit, conditions, clock.millis()).let {
            if (it is NegotiationResult.Ok && l.isMine) NegotiationResult.Ok(it.negotiation.copy(iAm = Party.SELLER)) else it
        })
    }
    suspend fun counter(r: NegotiationRow, by: Party, quantity: Int, unit: Long, conditions: String): Outcome<String> =
        if (r.remote) remote(r, OfferBody(r.negotiation.id, "COUNTER", quantity = quantity, unitMillimes = unit, conditions = conditions.trim())) else local(NegotiationEngine.counter(r.negotiation, by, quantity, unit, conditions, clock.millis()))
    /** À n'appeler qu'après la confirmation explicite de l'utilisateur. */
    suspend fun accept(r: NegotiationRow, by: Party) = if (r.remote) remote(r, OfferBody(r.negotiation.id, "ACCEPT", confirmed = true)) else local(NegotiationEngine.accept(r.negotiation, by, confirmed = true, now = clock.millis()))
    suspend fun refuse(r: NegotiationRow, by: Party) = if (r.remote) remote(r, OfferBody(r.negotiation.id, "REFUSE")) else local(NegotiationEngine.refuse(r.negotiation, by, clock.millis()))
    suspend fun cancel(r: NegotiationRow) = if (r.remote) remote(r, OfferBody(r.negotiation.id, "CANCEL")) else local(NegotiationEngine.cancel(r.negotiation, clock.millis()))
    /** Seules les notes personnelles s'effacent ; une vraie négociation appartient aux deux personnes. */
    suspend fun delete(r: NegotiationRow) { if (!r.remote) dao.deleteNegotiation(r.negotiation.id) }

    /** Le nombre d'offres affichées part avec la réponse : si une autre est arrivée entre-temps, rien n'est accepté à l'aveugle et l'écran se met à jour. */
    private suspend fun remote(r: NegotiationRow, b: OfferBody): Outcome<String> {
        val o = backend.call { answer(b.copy(seenOffers = r.negotiation.offers.size)) }.onOk { dao.upsert(it.row()) }
        if (o is Outcome.Failed && (o.code == "offer_changed" || o.code == "closed")) pullNegotiations()
        return o.map { it.id }
    }
    private suspend fun local(r: NegotiationResult): Outcome<String> = when (r) {
        is NegotiationResult.Ok -> { dao.upsert(NegotiationRow(r.negotiation)); Outcome.Ok(r.negotiation.id) }
        is NegotiationResult.Error -> Outcome.Failed(r.reason.name.lowercase())
    }

    suspend fun order(negotiation: String, r: OrderRequest): Outcome<String> = backend.call { order(args("offerId" to negotiation, "delivery" to r.delivery, "address" to r.address, "note" to r.note)) }.onOk { o -> dao.upsertOrders(listOf(o.row())); dao.negotiation(negotiation)?.let { dao.upsert(it.copy(orderId = o.id)) } }.map { it.id }
    suspend fun act(id: String, action: OrderAction, note: String): Outcome<String> = backend.call { act(args("id" to id, "action" to action.name, "note" to note.trim())) }.onOk { dao.upsertOrders(listOf(it.row())) }.map { it.id }
    suspend fun review(o: Order, rating: Int, comment: String): Outcome<Unit> = backend.call { review(args("id" to o.id, "rating" to rating, "comment" to comment.trim())) }.onOk { dao.upsertOrders(listOf(o.copy(reviewed = true).row())) }

    suspend fun pullNegotiations() = backend.call { negotiations() }.onOk { n -> dao.replaceRemote(n.map { it.row() }) }
    suspend fun pullOrders() = backend.call { orders() }.onOk { o -> dao.replaceOrders(o.map { it.row() }) }

    suspend fun recordInquiry(l: Listing, kind: InquiryKind, message: String) =
        dao.insert(InquiryRow(UUID.randomUUID().toString(), l.id, l.title, kind, message.trim(), clock.millis()))
    suspend fun deleteInquiry(id: String) = dao.deleteInquiry(id)

    private fun RemoteNegotiation.row() = NegotiationRow(Negotiation(id, listingId, listingTitle, initialUnitMillimes, offers, status, expiresAt, updatedAt, iAm), true, peerId, peerName, orderId)
    private fun Order.row() = OrderRow(id, updatedAt, this)
}

@Singleton
class ChatRepository @Inject constructor(private val dao: ChatDao, private val backend: Backend, private val media: MediaRepository, private val clock: Clock, private val scheduler: SyncScheduler) {
    val conversations: Flow<List<Conversation>> = dao.observeAll().map { r -> r.map { it.conversation } }
    fun observe(id: String): Flow<Conversation?> = dao.observe(id).map { it?.conversation }
    fun messages(id: String): Flow<List<MessageRow>> = dao.observeMessages(id)

    suspend fun open(listingId: String): Outcome<String> = backend.call { converse(ConversationRequest(listingId)) }.onOk { dao.merge(listOf(it)) }.map { it.id }

    /** Écrit d'abord dans le téléphone : le message part maintenant, ou au retour du réseau. */
    suspend fun send(conversation: String, body: String, photo: MediaItem? = null) {
        val text = body.trim().take(Api.MAX_MESSAGE); if (text.isEmpty() && photo == null) return
        dao.upsertMessages(listOf(MessageRow(UUID.randomUUID().toString(), conversation, MessageRow.UNSENT, true, text, null, photo?.hd, clock.millis(), MessageState.PENDING)))
        scheduler.schedule()
    }
    suspend fun importPhoto(uri: Uri): MediaItem? = (media.importPhoto(uri, emptyList()) as? ImportResult.Added)?.item
    suspend fun retry(m: MessageRow) { dao.upsertMessages(listOf(m.copy(state = MessageState.PENDING, error = ""))); scheduler.schedule() }
    suspend fun discard(m: MessageRow) { if (m.state != MessageState.SENT) dao.deleteMessage(m.id) }

    /** Une relève et une lecture ne se croisent pas : sinon une liste demandée avant la lecture remettrait « non lu ». */
    private val reading = Mutex()

    suspend fun pull(): Outcome<Unit> = reading.withLock { backend.call { conversations() }.let { r -> when (r) {
        is Outcome.Failed -> r
        is Outcome.Ok -> { dao.merge(r.value); r.value.filter { it.unread > 0 }.map { pullMessages(it.id) }.firstOrNull { it is Outcome.Failed } ?: Outcome.Ok(Unit) }
    } } }
    /** `syncedTo` n'avance que par lecture : une réponse à notre propre envoi ne peut pas cacher un message reçu juste avant. */
    suspend fun pullMessages(id: String): Outcome<Unit> {
        while (true) {
            val after = dao.get(id)?.syncedTo ?: 0
            when (val r = backend.call { messages(id, after) }) {
                is Outcome.Failed -> return r
                is Outcome.Ok -> {
                    dao.upsertMessages(r.value.map { m -> MessageRow(m.id, id, m.seq, m.mine, m.body, m.mediaId, null, m.at, MessageState.SENT) })
                    r.value.maxOfOrNull { it.seq }?.let { dao.setSynced(id, it) }
                    if (r.value.size < 200 || after == 0L) return Outcome.Ok(Unit)
                }
            }
        }
    }
    suspend fun markRead(id: String) = reading.withLock {
        if ((dao.get(id) ?: return@withLock).conversation.unread == 0) return@withLock
        // Seul ce qui est vraiment arrivé sur le téléphone est marqué comme lu.
        if (pullMessages(id) is Outcome.Failed) return@withLock
        val row = dao.get(id) ?: return@withLock
        backend.call { read(args("id" to id, "seq" to row.syncedTo)) }.onOk { dao.get(id)?.let { r -> dao.upsert(r.copy(conversation = r.conversation.copy(unread = 0))) } }
    }

    internal suspend fun push(uploader: suspend (String) -> Outcome<String>): SyncOutcome {
        var result = SyncOutcome.CONFIRMED; val stuck = mutableSetOf<String>()
        for (m in dao.pending()) {
            if (m.conversationId in stuck) continue
            val photo = m.mediaId ?: m.localPhoto?.let { path -> when (val u = uploader(path)) { is Outcome.Ok -> u.value.also { dao.upsertMessages(listOf(m.copy(mediaId = it))) }; is Outcome.Failed -> { if (!fail(m, u)) { stuck += m.conversationId; result = u.sync }; null } } ?: continue }
            when (val r = backend.call { send(args("id" to m.id, "conversationId" to m.conversationId, "body" to m.body, "mediaId" to photo)) }) {
                is Outcome.Ok -> dao.upsertMessages(listOf(m.copy(seq = r.value.seq, at = r.value.at, mediaId = photo, state = MessageState.SENT)))
                // L'ordre des messages est gardé : la suite de cette conversation attend aussi.
                is Outcome.Failed -> if (!fail(m, r)) { stuck += m.conversationId; result = r.sync }
            }
        }
        return result
    }
    /** Vrai si l'échec est définitif et a été noté sur le message. */
    private suspend fun fail(m: MessageRow, f: Outcome.Failed): Boolean = (f.sync == SyncOutcome.REJECTED).also { if (it) dao.upsertMessages(listOf(m.copy(state = MessageState.FAILED, error = f.code))) }
}
