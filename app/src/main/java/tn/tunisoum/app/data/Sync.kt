package tn.tunisoum.app.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.*
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import tn.tunisoum.app.MainActivity
import tn.tunisoum.app.R
import tn.tunisoum.domain.*
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    /** Réveille aussi la boucle active quand l'application est ouverte : l'envoi est immédiat. */
    val kicks = Channel<Unit>(Channel.CONFLATED)

    fun schedule() {
        kicks.trySend(Unit)
        val req = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        // REPLACE : un nouvel envoi ne doit pas attendre la fin d'une longue pause de l'ancien. Les opérations sont en base, rien n'est perdu.
        WorkManager.getInstance(context).enqueueUniqueWork("listing-sync", ExistingWorkPolicy.REPLACE, req)
    }
    /** Relève périodique quand l'application est fermée. Android impose 15 minutes au minimum. */
    fun background(on: Boolean) {
        val wm = WorkManager.getInstance(context)
        if (on) wm.enqueueUniquePeriodicWork("events", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(online).addTag("events").build())
        else wm.cancelUniqueWork("events")
    }
}

@Singleton
class SyncEngine @Inject constructor(private val sync: SyncDao, private val listings: ListingDao, private val backend: Backend, private val chat: ChatRepository, private val trade: TradeRepository,
    private val account: AccountRepository, private val settings: SettingsRepository) {
    private val pushing = Mutex(); private val pulling = Mutex()
    val stats = MutableStateFlow<Map<String, ListingStats>>(emptyMap())

    /** CONFIRMED si plus rien n'attend ; sinon la raison de l'attente. Un refus n'arrête pas les autres envois. */
    suspend fun push(): SyncOutcome = pushing.withLock {
        val tried = mutableSetOf<String>(); var result = SyncOutcome.CONFIRMED
        while (true) {
            val op = sync.pending().firstOrNull { !it.rejected && it.key !in tried } ?: break
            tried += op.key
            when (val r = run(op)) {
                null -> Unit
                SyncOutcome.SERVER_NOT_CONFIGURED, SyncOutcome.SIGN_IN_REQUIRED -> return@withLock r
                SyncOutcome.RETRY -> result = r
                else -> Unit
            }
        }
        val messages = chat.push { path -> upload(File(path)) }
        if (messages == SyncOutcome.CONFIRMED) result else messages
    }

    private suspend fun run(op: SyncOpRow): SyncOutcome? {
        val row = listings.get(op.listingId)
        if (op.type != SyncOpType.DELETE && row == null) { sync.delete(op.key); return null }
        if (backend.currentUrl().isEmpty()) return SyncOutcome.SERVER_NOT_CONFIGURED
        if (backend.signedIn() == null) return SyncOutcome.SIGN_IN_REQUIRED
        // Noté avant l'envoi : si l'application est tuée pendant, une suppression saura que le serveur a pu recevoir l'annonce.
        sync.upsert(op.copy(attempts = op.attempts + 1))
        val r = when (op.type) {
            SyncOpType.PUBLISH -> publish(row!!.listing, op)
            SyncOpType.PAUSE -> backend.call { pause(op.listingId, PausedRequest(true)) }
            SyncOpType.DELETE -> backend.call { delete(op.listingId) }
        }
        if (r is Outcome.Ok || (r is Outcome.Failed && r.http == 404 && op.type != SyncOpType.PUBLISH)) { sync.delete(op.key); return SyncOutcome.CONFIRMED }
        val f = r as Outcome.Failed
        // L'utilisateur a pu annuler ou remplacer cette opération pendant l'envoi : ne pas la recréer.
        if (sync.of(op.listingId).any { it.key == op.key }) sync.upsert(op.copy(attempts = op.attempts + 1, lastError = (listOf(f.code) + f.details).joinToString(":"), rejected = f.sync == SyncOutcome.REJECTED))
        return f.sync
    }

    private suspend fun publish(l: Listing, op: SyncOpRow): Outcome<Unit> {
        repeat(2) { attempt ->
            val ids = mutableListOf<String>()
            for (m in l.media.filterNot { it.video }) when (val u = mediaId(m)) { is Outcome.Ok -> ids += u.value; is Outcome.Failed -> return u }
            when (val r = backend.call { put(l.id, ListingPayload.of(l, op.version, ids)) }) {
                is Outcome.Ok -> {
                    // Une modification faite pendant l'envoi garde sa propre opération : ne pas la marquer en ligne.
                    listings.get(l.id)?.let { now -> listings.upsert(now.copy(onServer = true, listing = if (now.listing.updatedAt != op.version || now.listing.status != ListingStatus.QUEUED) now.listing
                        else now.listing.copy(status = SyncPolicy.status(r.value.moderation, r.value.paused), statusNote = r.value.moderationNote, sellerId = r.value.sellerId, sellerVerified = r.value.sellerVerified, promoted = r.value.promoted))) }
                    return Outcome.Ok(Unit)
                }
                // Le serveur efface les photos restées inutilisées : on les renvoie une fois.
                is Outcome.Failed -> if (attempt == 0 && r.code == "invalid_listing" && r.details == listOf("media")) sync.forgetUploads(l.media.map { it.id }) else return r
            }
        }
        return Outcome.Failed("invalid_listing", 422, listOf("media"))
    }
    private suspend fun mediaId(m: MediaItem): Outcome<String> {
        if (m.hd.startsWith("http")) return Outcome.Ok(m.id)
        sync.uploaded(m.id)?.let { return Outcome.Ok(it) }
        return upload(File(m.hd)).onOk { sync.saveUpload(UploadRow(m.id, it)) }
    }
    private suspend fun upload(f: File): Outcome<String> = if (!f.isFile) Outcome.Failed("photo_missing", 422) else backend.call { upload(f.asRequestBody("image/jpeg".toMediaType())) }.map { it.id }

    suspend fun pullAll(): Outcome<*> = pulling.withLock { listOf(account.pull(), mine(), trade.pullNegotiations(), trade.pullOrders(), chat.pull()).failure() ?: Outcome.Ok(Unit) }
    /** Un échec passager : ce qui n'a pas pu être lu devra l'être de nouveau. */
    private fun List<Outcome<*>>.failure() = filterIsInstance<Outcome.Failed>().firstOrNull { it.sync != SyncOutcome.REJECTED }

    /** Rapproche « mes annonces » du serveur. Une opération en attente sur ce téléphone l'emporte toujours. */
    private suspend fun mine(): Outcome<*> {
        val me = backend.signedIn() ?: return Outcome.Ok(Unit); val base = backend.currentUrl()
        val remote = when (val r = backend.call { myListings() }) { is Outcome.Ok -> r.value; is Outcome.Failed -> return r }
        val pending = sync.pending().map { it.listingId }.toSet()
        for (r in remote) {
            val id = r.listing.id; if (id in pending) continue
            val row = listings.get(id); val local = r.toLocal(base).copy(isMine = true, updatedAt = r.listing.version)
            when {
                row == null || !row.listing.isMine || r.listing.version > row.listing.updatedAt -> listings.upsert(ListingRow(local, onServer = true))
                row.listing.status != ListingStatus.DRAFT -> listings.upsert(row.copy(onServer = true, listing = row.listing.copy(status = local.status, statusNote = local.statusNote, sellerId = me.userId, sellerVerified = local.sellerVerified, promoted = local.promoted, quantity = local.quantity)))
            }
        }
        val known = remote.map { it.listing.id }.toSet()
        // Supprimée depuis un autre appareil ou retirée : elle n'est plus en ligne, et le téléphone le dit.
        listings.mine().filter { it.onServer && it.listing.id !in known && it.listing.id !in pending }.forEach { listings.setStatus(it.listing.id, ListingStatus.REJECTED, "removed") }
        (backend.call { myStats() } as? Outcome.Ok)?.let { s -> stats.value = s.value.associateBy { it.listingId } }
        return Outcome.Ok(Unit)
    }

    /**
     * Lit les nouveaux événements, met à jour ce qu'ils concernent, et renvoie ceux à annoncer.
     * Le curseur n'avance que si tout a été relu : une coupure à cet instant ne fait rien manquer.
     */
    suspend fun events(waitSeconds: Int): Outcome<List<UserEvent>> {
        val since = settings.current().eventCursor
        val page = when (val r = backend.call { events(since, waitSeconds) }) { is Outcome.Failed -> return r; is Outcome.Ok -> r.value }
        val types = page.events.map { it.type }.toSet()
        // Première lecture : le serveur donne seulement la position actuelle ; tout ce qui précède se lit après l'avoir obtenue.
        val failed = if (since < 0) pullAll() as? Outcome.Failed else pulling.withLock {
            buildList {
                if (EventType.MESSAGE in types) add(chat.pull())
                if (EventType.NEGOTIATION in types || EventType.ORDER in types) add(trade.pullNegotiations())
                if (EventType.ORDER in types) add(trade.pullOrders())
                if (EventType.LISTING in types || EventType.ORDER in types) add(mine())
                if (EventType.ACCOUNT in types) add(account.pull())
            }.failure()
        }
        if (failed != null) return failed
        settings.setEventCursor(page.last); return Outcome.Ok(page.events)
    }
}

/** Présence en direct pendant que l'application est à l'écran : envois immédiats et attente longue des événements. */
@Singleton
class LiveSync @Inject constructor(private val engine: SyncEngine, private val backend: Backend, private val scheduler: SyncScheduler, private val network: NetworkMonitor) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            launch { backend.account.collectLatest { s -> if (s != null) { scheduler.background(true); engine.pullAll(); listen() } } }
            launch { merge(scheduler.kicks.receiveAsFlow(), network.online.filter { it }.map { }, backend.account.filterNotNull().map { }).collect { engine.push() } }
        }
    }
    fun stop() { job?.cancel(); job = null }

    private suspend fun listen() {
        var pause = 2_000L; var down = false
        while (true) {
            // Après une panne, une lecture sans attente dit tout de suite que le serveur est revenu.
            val r = engine.events(if (down) 0 else 25)
            if (r is Outcome.Ok) { if (down) scheduler.kicks.trySend(Unit); down = false; pause = 2_000L; continue }
            down = true
            if ((r as Outcome.Failed).code == Outcome.SIGNED_OUT) return
            // Attend le retour du réseau, ou réessaie de plus en plus rarement.
            withTimeoutOrNull(pause) { network.online.drop(1).filter { it }.first() }; pause = (pause * 2).coerceAtMost(60_000)
        }
    }
}

@HiltWorker
class SyncWorker @AssistedInject constructor(@Assisted private val context: Context, @Assisted params: WorkerParameters, private val engine: SyncEngine, private val backend: Backend) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val pushed = engine.push()
        if (backend.signedIn() != null && !Notifications.foreground) (engine.events(0) as? Outcome.Ok)?.let { Notifications.show(context, it.value) }
        return if (pushed == SyncOutcome.RETRY && tags.none { it == "events" }) Result.retry() else Result.success()
    }
}

object Notifications {
    @Volatile var foreground = false
    const val ROUTE = "route"
    private const val CHANNEL = "activity"

    fun allowed(c: Context) = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    fun clear(c: Context) = NotificationManagerCompat.from(c).cancelAll()

    /** Une notification par sujet : dix messages d'une conversation n'en font qu'une. */
    fun show(c: Context, events: List<UserEvent>) {
        if (events.isEmpty() || !allowed(c)) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_DEFAULT))
        events.groupBy { it.type to it.ref }.forEach { (k, list) ->
            val (type, ref) = k
            val (title, route) = when (type) { EventType.MESSAGE -> R.string.notif_message to "conversation/$ref"; EventType.NEGOTIATION -> R.string.notif_negotiation to "negotiation/$ref"; EventType.ORDER -> R.string.notif_order to "order/$ref"
                EventType.LISTING -> R.string.notif_listing to "listing/$ref"; EventType.ACCOUNT -> R.string.notif_account to "space" }
            val open = PendingIntent.getActivity(c, route.hashCode(), Intent(c, MainActivity::class.java).putExtra(ROUTE, route).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(route, 1, NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_logo_mono).setContentTitle(c.getString(title)).setContentText(list.last().title).setNumber(list.size)
                .setContentIntent(open).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setCategory(if (type == EventType.MESSAGE) NotificationCompat.CATEGORY_MESSAGE else NotificationCompat.CATEGORY_STATUS).build())
        }
    }
    /** L'activité est ouverte aux autres applications : seules nos propres destinations sont acceptées. */
    fun route(v: String?): String? = v?.takeIf { it == "space" || Regex("(conversation|negotiation|order|listing)/[0-9a-f-]{36}").matches(it) }
}
