package tn.tunisoum.app.data

import android.content.Context
import androidx.work.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import retrofit2.http.GET
import tn.tunisoum.domain.*
import java.math.BigDecimal
import java.time.Clock
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CatalogRepository @Inject constructor(@ApplicationContext context: Context) {
    val catalog: Catalog by lazy { context.assets.open("catalog.json").bufferedReader().use { Catalog.parse(it.readText()) } }
    val search by lazy {
        SearchEngine { l -> catalog.category(l.categoryId)?.name?.all.orEmpty() + " " + catalog.subcategory(l.categoryId, l.subcategoryId)?.name?.all.orEmpty() }
    }
}

@Singleton
class ListingRepository @Inject constructor(
    private val dao: ListingDao, private val sync: SyncDao, settings: SettingsRepository, private val media: MediaRepository,
    private val clock: Clock, private val scheduler: SyncScheduler, private val backend: Backend,
) {
    /** Tout ce que l'utilisateur peut voir, annonces DEMO comprises si elles sont activées. */
    val visible: Flow<List<Listing>> = combine(dao.observeAll(), settings.settings.map { it.showDemo }.distinctUntilChanged()) { rows, demo ->
        rows.map { it.listing }.filter { it.isPublic && (demo || !it.isDemo) }
    }.flowOn(Dispatchers.Default)
    val mine: Flow<List<Listing>> = dao.observeAll().map { rows -> rows.map { it.listing }.filter { it.isMine }.sortedByDescending { it.updatedAt } }
    val favorites: Flow<List<FavoriteRow>> = dao.observeFavorites()
    /** Un favori reste dans la liste même si l'annonce n'est plus en ligne. */
    val favoriteListings: Flow<List<Listing>> = combine(dao.observeAll(), favorites) { rows, f -> val at = f.associate { it.listingId to it.addedAt }; rows.map { it.listing }.filter { it.id in at }.sortedByDescending { at[it.id] } }.flowOn(Dispatchers.Default)
    val pendingSync: Flow<Int> = sync.observe().map { ops -> ops.count { !it.rejected } }
    /** Annonces dont l'envoi a été refusé, avec le code d'erreur du serveur. */
    val refused: Flow<Map<String, String>> = sync.observe().map { ops -> ops.filter { it.rejected }.associate { it.listingId to it.lastError.orEmpty() } }

    fun observe(id: String): Flow<Listing?> = dao.observe(id).map { it?.listing }
    suspend fun get(id: String): Listing? = dao.get(id)?.listing

    fun newDraft(kind: ListingKind = ListingKind.SELL): Listing = clock.millis().let { now ->
        Listing(id = UUID.randomUUID().toString(), kind = kind, isMine = true, createdAt = now, updatedAt = now)
    }

    suspend fun saveDraft(l: Listing) = dao.upsert(ListingRow(l.copy(updatedAt = clock.millis(), isMine = true, isDemo = false)))

    /** Modification d'une annonce publiée : gardée à part jusqu'à la confirmation. */
    suspend fun edit(id: String): Listing? = dao.edit(id)?.listing
    suspend fun saveEdit(l: Listing) = dao.saveEdit(ListingEditRow(l))
    suspend fun discardEdit(id: String) {
        val edit = dao.edit(id)?.listing ?: return; dao.deleteEdit(id)
        val kept = dao.get(id)?.listing?.media.orEmpty().map { it.id }.toSet(); deleteFiles(edit.media.filter { it.id !in kept })
    }

    /** Enregistre l'annonce et la met en file d'attente. Elle ne devient « en ligne » qu'après confirmation du serveur. */
    suspend fun publish(l: Listing): List<ListingIssue> {
        val clean = l.copy(
            title = l.title.trim(), description = l.description.trim(),
            tiers = if (l.saleMode == SaleMode.RETAIL) emptyList() else l.tiers.sortedBy { it.minQty },
            priceMillimes = l.priceMillimes.takeIf { l.priceMode == PriceMode.FIXED || l.priceMode == PriceMode.NEGOTIABLE },
            oldPriceMillimes = l.oldPriceMillimes.takeIf { l.priceMode == PriceMode.FIXED || l.priceMode == PriceMode.NEGOTIABLE },
            phone = ListingValidator.normalizePhone(l.phone) ?: l.phone, whatsapp = ListingValidator.normalizePhone(l.whatsapp).orEmpty(),
        )
        val issues = ListingValidator.validate(clean)
        if (issues.isNotEmpty()) return issues
        val old = dao.get(l.id)
        // Toujours plus récent que la version précédente, même si l'horloge du téléphone a reculé.
        val now = maxOf(clock.millis(), (old?.listing?.updatedAt ?: 0) + if (old?.onServer == true) 1 else 0)
        dao.upsert(ListingRow(clean.copy(status = ListingStatus.QUEUED, statusNote = "", isMine = true, isDemo = false, updatedAt = now, wizardStep = 0), onServer = old?.onServer ?: false))
        dao.deleteEdit(l.id)
        deleteFiles(old?.listing?.media.orEmpty().filter { o -> clean.media.none { it.id == o.id } })
        sync.deleteFor(l.id)
        enqueue(SyncOpType.PUBLISH, l.id, now)
        return emptyList()
    }
    private suspend fun enqueue(type: SyncOpType, id: String, version: Long) { sync.upsert(SyncOpRow(SyncPolicy.key(type, id, version), id, version, createdAt = clock.millis(), type = type)); scheduler.schedule() }

    /** Renvoie ce qui empêche la remise en ligne ; vide si tout va bien. */
    suspend fun setPaused(l: Listing, paused: Boolean): List<ListingIssue> {
        if (!paused) return publish(l)
        val sent = isSent(l.id); sync.deleteFor(l.id); dao.setStatus(l.id, ListingStatus.PAUSED)
        if (sent) enqueue(SyncOpType.PAUSE, l.id, clock.millis())
        return emptyList()
    }

    suspend fun delete(l: Listing) {
        val sent = isSent(l.id); val edit = dao.edit(l.id)?.listing
        dao.delete(l.id); dao.deleteEdit(l.id); dao.removeFavorite(l.id); sync.deleteFor(l.id)
        if (sent) enqueue(SyncOpType.DELETE, l.id, clock.millis())
        deleteFiles(l.media + edit?.media.orEmpty())
    }
    /** Un envoi commencé a pu aboutir sans que la réponse revienne : dans le doute, le serveur est prévenu. */
    private suspend fun isSent(id: String) = dao.get(id)?.onServer == true || sync.of(id).any { it.attempts > 0 }
    private suspend fun deleteFiles(items: List<MediaItem>) = withContext(Dispatchers.IO) { items.forEach(media::delete) }

    suspend fun retry(id: String) { sync.retry(id); scheduler.schedule() }

    suspend fun toggleFavorite(l: Listing) {
        if (dao.favorite(l.id) != null) dao.removeFavorite(l.id) else dao.addFavorite(FavoriteRow(l.id, clock.millis(), l.priceMillimes))
    }

    // --- Annonces des autres : le serveur remplit le cache, les écrans lisent toujours le cache.
    /** Renvoie la position de la page suivante, ou null. */
    suspend fun search(f: SearchFilter, seller: String? = null, offset: Int = 0): Outcome<Int?> {
        val q = buildMap {
            fun put(k: String, v: Any?) { if (v != null && v != "") this[k] = v.toString() }; fun flag(k: String, v: Boolean) { if (v) this[k] = "1" }
            put("q", f.query.trim()); put("category", f.categoryId); put("subcategory", f.subcategoryId); put("governorate", f.governorate); put("min", f.minMillimes); put("max", f.maxMillimes); put("seller", seller)
            put("condition", f.condition.name); put("sort", f.sort.name); put("offset", offset); flag("wholesale", f.wholesaleOnly); flag("free", f.freeOnly); flag("negotiable", f.negotiableOnly); flag("delivery", f.deliveryOnly); flag("warranty", f.warrantyOnly); flag("promo", f.promoOnly)
        }
        return backend.call { search(f.kinds.map { it.name }, q) }.onOk { store(it.items) }.map { it.next }
    }
    private suspend fun store(items: List<RemoteListing>) {
        val base = backend.currentUrl(); val me = backend.signedIn()?.userId; val now = clock.millis()
        dao.upsertAll(items.filter { it.sellerId != me && dao.get(it.listing.id)?.listing?.isMine != true }.map { ListingRow(it.toLocal(base), onServer = true, seenAt = now) })
        dao.trimCache(now - TimeUnit.DAYS.toMillis(30), 1500)
    }
    /** Met à jour une annonce ouverte. Retirée du serveur, elle quitte la recherche mais reste lisible dans les favoris. */
    suspend fun refresh(id: String): Outcome<Unit> {
        val row = dao.get(id); if (row != null && (row.listing.isDemo || row.listing.isMine)) return Outcome.Ok(Unit)
        return when (val r = backend.call { listing(id) }) {
            is Outcome.Ok -> { if (r.value.sellerId != backend.signedIn()?.userId) store(listOf(r.value)); Outcome.Ok(Unit) }
            is Outcome.Failed -> { if (r.http == 404 && row != null) dao.setStatus(id, ListingStatus.PAUSED); r }
        }
    }
    suspend fun contact(id: String) = backend.call { contact(id) }
    suspend fun forgetSeller(id: String) = dao.deleteSeller(id)

    /** Au démarrage : retire du stockage ce que plus rien n'utilise, et répare les photos perdues par une restauration. */
    suspend fun housekeeping(chat: ChatDao) {
        val uploads = sync.uploads().associate { it.localId to it.remoteId }; val base = backend.currentUrl()
        val broken = withContext(Dispatchers.IO) { dao.mine().filter { r -> r.listing.media.any(media::missing) } }
        broken.forEach { r -> dao.upsert(r.copy(listing = r.listing.copy(media = r.listing.media.mapNotNull { m -> if (!media.missing(m)) m else uploads[m.id]?.takeIf { base.isNotEmpty() }?.let { remoteMedia(base, it) } }))) }
        val used = (dao.mine().flatMap { it.listing.media } + dao.edits().flatMap { it.listing.media }).flatMap { listOf(it.hd, it.medium, it.thumb) } + chat.localPhotos()
        media.cleanup(used.toSet())
    }
}

fun remoteMedia(base: String, id: String) = MediaItem(id, "$base/media/$id/hd.jpg", "$base/media/$id/m.jpg", "$base/media/$id/t.jpg")
fun RemoteListing.toLocal(base: String) = listing.toListing().copy(media = listing.media.map { remoteMedia(base, it) }, sellerId = sellerId, sellerVerified = sellerVerified, promoted = promoted, statusNote = moderationNote,
    status = SyncPolicy.status(moderation, paused), createdAt = createdAt, updatedAt = updatedAt)

@Serializable
data class RatesResponse(
    val result: String, @SerialName("base_code") val base: String = "", @SerialName("time_last_update_unix") val updatedUnix: Long = 0,
    val rates: Map<String, JsonPrimitive> = emptyMap(),
)

/** Accès libre d'ExchangeRate-API : mention « Rates By Exchange Rate API » obligatoire, affichée dans le convertisseur. */
interface RatesApi {
    @GET("v6/latest/TND") suspend fun latest(): RatesResponse
    companion object { const val BASE_URL = "https://open.er-api.com/"; const val SOURCE = "ExchangeRate-API" }
}

enum class RefreshResult { UPDATED, FRESH, FAILED }

@Singleton
class RatesRepository @Inject constructor(private val api: RatesApi, private val dao: PriceDao, private val clock: Clock) {
    val table: Flow<RateTable?> = dao.observeRates().map { rows ->
        rows.firstOrNull()?.let { f -> RateTable(f.base, rows.associate { it.code to it.perBase }, f.publishedAt, f.source) }
    }

    suspend fun refresh(force: Boolean): RefreshResult {
        val known = table.first()
        if (!force && known != null && clock.millis() - known.publishedAtMillis < TimeUnit.HOURS.toMillis(24)) return RefreshResult.FRESH
        val r = try { api.latest() } catch (e: java.io.IOException) { return RefreshResult.FAILED } catch (e: retrofit2.HttpException) { return RefreshResult.FAILED }
            catch (e: kotlinx.serialization.SerializationException) { return RefreshResult.FAILED }
        val rows = r.rates.mapNotNull { (code, v) ->
            v.content.toBigDecimalOrNull()?.takeIf { it > BigDecimal.ZERO }?.let { RateRow(code, it, r.base, r.updatedUnix * 1000, RatesApi.SOURCE) }
        }
        if (r.result != "success" || r.base != "TND" || r.updatedUnix <= 0 || rows.size < 10) return RefreshResult.FAILED
        dao.replaceRates(rows)
        return RefreshResult.UPDATED
    }
}

fun Listing.toOffer(source: String): Offer? = if (!hasPrice) null else Offer(
    id, source, title, brand, model, reference, condition, attributes, Money.toDecimal(priceMillimes!!), "TND", 1, unit, null, warranty, "", updatedAt, external = false, isDemo = isDemo)

/** Source externe alimentée par import CSV. Une API partenaire autorisée implémentera la même interface. */
class ImportedPriceSource(private val dao: PriceDao, private val includeDemo: suspend () -> Boolean) : PriceSource {
    override val name = "csv"
    override suspend fun offersFor(reference: Offer): SourceResult {
        val demo = includeDemo()
        // Des prix DEMO ne sont jamais comparés à une annonce réelle, ni l'inverse.
        val rows = dao.observeExternal().first().map { it.offer }.filter { it.isDemo == reference.isDemo && (demo || !it.isDemo) }
        return if (rows.isEmpty()) SourceResult.NotConfigured else SourceResult.Available(rows)
    }
}

data class RadarResult(val reference: Listing, val comparison: Comparison, val externalAvailable: Boolean, val ratesDate: Long?)

@Singleton
class PriceRadarRepository @Inject constructor(private val listings: ListingRepository, private val dao: PriceDao, private val rates: RatesRepository, private val settings: SettingsRepository) {
    private val external: List<PriceSource> = listOf(ImportedPriceSource(dao) { settings.current().showDemo })
    val importedCount: Flow<Int> = dao.observeExternal().map { r -> r.count { !it.offer.isDemo } }

    suspend fun compare(reference: Listing): RadarResult? = withContext(Dispatchers.Default) {
        val ref = reference.toOffer("TUNISOUM") ?: return@withContext null
        val internal = listings.visible.first().filter { it.kind == ListingKind.SELL && it.isDemo == reference.isDemo }.mapNotNull { it.toOffer(it.sellerName) }
        val results = external.map { it.offersFor(ref) }
        val table = rates.table.first()
        RadarResult(reference, PriceComparisonEngine(PriceNormalizer(table)).compare(ref, internal + results.filterIsInstance<SourceResult.Available>().flatMap { it.offers }),
            results.any { it is SourceResult.Available }, table?.publishedAtMillis)
    }

    suspend fun importCsv(text: String): PriceCsv.Result = PriceCsv.parse(text, isDemo = false).also { r -> dao.upsertExternal(r.offers.map(::ExternalOfferRow)) }
    suspend fun clearImported() = dao.deleteExternal(demo = false)
}

/** Sélection du comparateur : quatre produits au maximum, gardée pendant la session. */
@Singleton
class CompareStore @Inject constructor() {
    private val _ids = MutableStateFlow<List<String>>(emptyList())
    val ids: StateFlow<List<String>> = _ids
    /** Renvoie false si la limite est atteinte. */
    fun toggle(id: String): Boolean {
        val cur = _ids.value
        return when { id in cur -> { _ids.value = cur - id; true }; cur.size >= MAX -> false; else -> { _ids.value = cur + id; true } }
    }
    fun clear() { _ids.value = emptyList() }
    companion object { const val MAX = 4 }
}
