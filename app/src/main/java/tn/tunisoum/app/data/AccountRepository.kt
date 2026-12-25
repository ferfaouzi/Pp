package tn.tunisoum.app.data

import android.content.Context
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

    suspend fun requestCode(phone: String) = backend.call { requestCode(OtpRequest(phone)) }

    suspend fun verify(phone: String, code: String): Outcome<Unit> {
        val server = backend.currentUrl()
        return backend.call { verify(OtpVerify(phone, code.filter(Char::isDigit), android.os.Build.MODEL.take(60))) }.onOk { t ->
            // Des annonces préparées par une autre personne sur ce téléphone ne partent jamais avec ce compte.
            val last = settings.current().lastUser
            if (last.isNotEmpty() && last != t.userId) sync.pending().forEach { op -> sync.delete(op.key); if (listings.get(op.listingId)?.listing?.isMine == true) listings.setStatus(op.listingId, ListingStatus.DRAFT) }
            settings.setEventCursor(-1); settings.setLastUser(t.userId)
            session.save(Session(server, t.userId, phone, t.accessToken, t.refreshToken, t.expiresAt))
            pull(); scheduler.schedule(); scheduler.background(true)
        }.map { }
    }

    /** Le profil du compte l'emporte ; un compte neuf reçoit celui déjà rempli sur le téléphone. */
    suspend fun pull(): Outcome<Unit> = backend.call { me() }.onOk { m ->
        me.value = m; val local = settings.current().profile
        if (m.profile.displayName.isBlank() && local.displayName.isNotBlank()) save(local)
        else if (m.profile.displayName.isNotBlank()) settings.saveProfile(m.profile.let { Profile(local.id, it.name, it.shop, it.about, local.phone.ifBlank { m.phone }, it.whatsapp.ifBlank { local.whatsapp }, it.governorate, it.city, it.hours, it.type) })
    }.map { }

    /** Enregistre sur le téléphone puis, si un compte est ouvert, sur le serveur. */
    suspend fun save(p: Profile): Outcome<Unit> {
        settings.saveProfile(p)
        if (backend.signedIn() == null) return Outcome.Ok(Unit)
        return backend.call { saveMe(AccountProfile(p.name.trim(), p.shop.trim(), p.about.trim(), ListingValidator.normalizePhone(p.whatsapp).orEmpty(), p.governorate, p.city.trim(), p.hours.trim(), p.type)) }.onOk { me.value = it }.map { }
    }

    suspend fun signOut(everywhere: Boolean): Outcome<Unit> {
        val r = backend.call { logout(if (everywhere) 1 else 0) }
        // « Partout » n'a de sens que si le serveur a répondu ; sinon la personne croirait ses autres appareils fermés.
        if (everywhere && r is Outcome.Failed && r.code == Outcome.OFFLINE) return r
        forget(); return Outcome.Ok(Unit)
    }
    suspend fun deleteAccount(): Outcome<Unit> = backend.call { deleteAccount() }.onOk { forget(); settings.setLastUser(""); settings.saveProfile(Profile()) }

    /** Ce qui vient du compte quitte le téléphone ; brouillons, favoris et carnet personnel restent. */
    private suspend fun forget() {
        session.clear(); me.value = null; scheduler.background(false); settings.setEventCursor(-1)
        listings.mine().filter { it.onServer }.forEach { sync.deleteFor(it.listing.id); listings.deleteEdit(it.listing.id) }
        listings.deleteMineOnServer(); sync.clearUploads(); trade.clearRemoteNegotiations(); trade.clearOrders(); chat.clearMessages(); chat.clearConversations()
        Notifications.clear(context)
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
    suspend fun block(id: String, on: Boolean) = backend.call { if (on) block(id) else unblock(id) }.onOk { if (on) listings.deleteSeller(id) }
    suspend fun report(r: ReportRequest) = backend.call { report(r) }
}
