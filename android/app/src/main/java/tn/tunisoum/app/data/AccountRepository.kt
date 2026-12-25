package tn.tunisoum.app.data

import android.content.Context
import coil3.SingletonImageLoader
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import tn.tunisoum.domain.*
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AccountRepository @Inject constructor(@ApplicationContext private val context: Context, private val backend: Backend, private val session: SessionStore, private val settings: SettingsRepository,
    private val listings: ListingDao, private val sync: SyncDao, private val trade: TradeDao, private val chat: ChatDao, private val scheduler: SyncScheduler) {
    val account: Flow<Session?> = backend.account
    val me = MutableStateFlow<Me?>(null)

    /** Crée le compte. Si l'administration exige la confirmation de l'adresse, aucune session n'est ouverte et la personne est prévenue. */
    suspend fun signUp(email: String, password: String, name: String): Outcome<Unit> = open(email) { signUp(Credentials(email, password, mapOf("name" to name.trim()))) }
    suspend fun signIn(email: String, password: String): Outcome<Unit> = open(email) { signIn(Credentials(email, password)) }
    suspend fun recover(email: String) = backend.call { recover(EmailBody(email)) }
    /** Le code reçu par e-mail prouve l'identité ; le nouveau mot de passe est enregistré avant d'ouvrir la session. */
    suspend fun reset(email: String, code: String, password: String): Outcome<Unit> = open(email) { verify(RecoveryCode(email, code.trim(), "recovery")).also { password(NewPassword(password), "Bearer ${it.access}") } }
    /** Demande d'abord l'ancien mot de passe : un téléphone resté ouvert ne suffit pas à prendre le compte. */
    suspend fun changePassword(old: String, new: String): Outcome<Unit> {
        val email = backend.signedIn()?.email ?: return Outcome.Failed(Outcome.SIGNED_OUT, 401)
        return when (val r = backend.call { signIn(Credentials(email, old)) }) { is Outcome.Failed -> r; is Outcome.Ok -> backend.call { password(NewPassword(new), "Bearer ${r.value.access}") }.map { } }
    }

    private suspend fun open(email: String, call: suspend TunisoumApi.() -> AuthSession): Outcome<Unit> {
        val server = backend.currentUrl(); val t = when (val r = backend.call(call)) { is Outcome.Failed -> return r; is Outcome.Ok -> r.value }
        val user = t.user?.id.orEmpty(); if (t.access.isEmpty() || user.isEmpty()) return Outcome.Failed("confirm_email", 403)
        // Des annonces préparées par une autre personne sur ce téléphone ne partent jamais avec ce compte.
        val last = settings.current().lastUser
        if (last.isNotEmpty() && last != user) sync.pending().forEach { op -> sync.delete(op.key); if (listings.get(op.listingId)?.listing?.isMine == true) listings.setStatus(op.listingId, ListingStatus.DRAFT) }
        settings.setEventCursor(-1); settings.setLastUser(user)
        session.save(Session(server, user, email, t.access, t.refresh, t.expiresAt))
        pull(); scheduler.schedule(); scheduler.background(true)
        return Outcome.Ok(Unit)
    }

    /** Le profil du compte l'emporte ; un compte neuf reçoit celui déjà rempli sur le téléphone. */
    suspend fun pull(): Outcome<Unit> = backend.call { me() }.onOk { m ->
        me.value = m; val local = settings.current().profile
        if (m.profile.displayName.isBlank() && local.displayName.isNotBlank()) save(local)
        else if (m.profile.displayName.isNotBlank()) settings.saveProfile(m.profile.let { Profile(local.id, it.name, it.shop, it.about, local.phone, it.whatsapp.ifBlank { local.whatsapp }, it.governorate, it.city, it.hours, it.type) })
    }.map { }

    /** Enregistre sur le téléphone puis, si un compte est ouvert, sur le serveur. */
    suspend fun save(p: Profile): Outcome<Unit> {
        settings.saveProfile(p)
        if (backend.signedIn() == null) return Outcome.Ok(Unit)
        return backend.call { saveMe(AccountProfile(p.name.trim(), p.shop.trim(), p.about.trim(), ListingValidator.normalizePhone(p.whatsapp).orEmpty(), p.governorate, p.city.trim(), p.hours.trim(), p.type)) }.onOk { me.value = it }.map { }
    }

    suspend fun signOut(everywhere: Boolean): Outcome<Unit> {
        val r = backend.call { logout(if (everywhere) "global" else "local") }
        // « Partout » n'a de sens que si le serveur a répondu ; sinon la personne croirait ses autres appareils fermés.
        if (everywhere && r is Outcome.Failed && r.code == Outcome.OFFLINE) return r
        forget(); return Outcome.Ok(Unit)
    }
    /** Le compte part d'abord, car le serveur peut refuser ; les photos suivent aussitôt. Celles qu'une coupure laisserait sont effacées par l'administration. */
    suspend fun deleteAccount(): Outcome<Unit> {
        val files = when (val r = backend.call { myFiles() }) { is Outcome.Failed -> return r; is Outcome.Ok -> r.value }
        return backend.call { deleteAccount() }.onOk { backend.removeFiles(files); forget(); settings.setLastUser(""); settings.saveProfile(Profile()) }
    }

    /** Ce qui vient du compte quitte le téléphone ; brouillons, favoris et carnet personnel restent. */
    private suspend fun forget() {
        session.clear(); me.value = null; scheduler.background(false); settings.setEventCursor(-1)
        listings.mine().filter { it.onServer }.forEach { sync.deleteFor(it.listing.id); listings.deleteEdit(it.listing.id) }
        listings.deleteMineOnServer(); sync.clearUploads(); listings.clearNotifications(); listings.allFavorites().forEach { if (it.state == FavoriteState.REMOVE) listings.removeFavorite(it.listingId) else listings.addFavorite(it.copy(state = FavoriteState.LOCAL)) }; trade.clearRemoteNegotiations(); trade.clearOrders(); chat.clearMessages(); chat.clearConversations()
        Notifications.clear(context)
        // Les photos des conversations ne restent pas sur un téléphone qui change de main.
        withContext(Dispatchers.IO) { SingletonImageLoader.get(context).run { memoryCache?.clear(); diskCache?.clear() } }
    }

    /** Fichier JSON à partager ; il est effacé à l'export suivant. */
    suspend fun export(): Outcome<File> = when (val r = backend.call { export() }) {
        is Outcome.Failed -> r
        is Outcome.Ok -> withContext(Dispatchers.IO) {
            val f = File(File(context.cacheDir, "camera").apply { mkdirs() }, "tunisoum-export.json")
            try { r.value.use { b -> f.outputStream().use { b.byteStream().copyTo(it) } }; Outcome.Ok(f) } catch (e: IOException) { Outcome.Failed(Outcome.OFFLINE) }
        }
    }

    suspend fun seller(id: String) = backend.call { user(id) }
    suspend fun reviews(id: String) = backend.call { reviews(id) }
    suspend fun block(id: String, on: Boolean) = backend.call { if (on) block(args("blocked_id" to id)) else unblock("eq.$id") }.onOk { if (on) listings.deleteSeller(id) }
    suspend fun report(r: ReportRequest) = backend.call { report(r) }

    // --- Notifications gardées sur le téléphone
    val notifications: Flow<List<NotificationRow>> = listings.observeNotifications()
    suspend fun pullNotifications() = backend.call { notifications() }.onOk { p -> listings.saveNotifications(p.items.map { NotificationRow(it.id, it.type, it.ref, it.title, it.at, it.read) }) }
    suspend fun readNotifications(upto: Long) { listings.readNotifications(upto); backend.call { readNotifications(args("upto" to upto)) } }
}
