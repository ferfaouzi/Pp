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
    private val clock: Clock, private val scheduler: SyncScheduler,
) {
    /** Tout ce que l'utilisateur peut voir, annonces DEMO comprises si elles sont activées. */
    val visible: Flow<List<Listing>> = combine(dao.observeAll(), settings.settings.map { it.showDemo }.distinctUntilChanged()) { rows, demo ->
        rows.map { it.listing }.filter { it.isPublic && (demo || !it.isDemo) }
    }.flowOn(Dispatchers.Default)
    val mine: Flow<List<Listing>> = dao.observeAll().map { rows -> rows.map { it.listing }.filter { it.isMine }.sortedByDescending { it.updatedAt } }
    val favorites: Flow<List<FavoriteRow>> = dao.observeFavorites()
    val pendingSync: Flow<Int> = sync.observeCount()

    fun observe(id: String): Flow<Listing?> = dao.observe(id).map { it?.listing }
    suspend fun get(id: String): Listing? = dao.get(id)?.listing
    suspend fun addView(id: String) = dao.addView(id)

    fun newDraft(kind: ListingKind = ListingKind.SELL): Listing = clock.millis().let { now ->
        Listing(id = UUID.randomUUID().toString(), kind = kind, isMine = true, createdAt = now, updatedAt = now)
    }

    suspend fun saveDraft(l: Listing) = dao.upsert(ListingRow(l.copy(updatedAt = clock.millis(), isMine = true, isDemo = false)))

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
        val now = clock.millis()
        dao.upsert(ListingRow(clean.copy(status = ListingStatus.QUEUED, isMine = true, isDemo = false, updatedAt = now, wizardStep = 0)))
        sync.deleteFor(l.id)
        sync.upsert(SyncOpRow(SyncPolicy.idempotencyKey(l.id, now), l.id, now, createdAt = now))
        scheduler.schedule()
        return emptyList()
    }

    suspend fun setPaused(l: Listing, paused: Boolean) {
        if (paused) { dao.setStatus(l.id, ListingStatus.PAUSED); sync.deleteFor(l.id) } else publish(l)
    }

    suspend fun delete(l: Listing) {
        dao.delete(l.id); dao.removeFavorite(l.id); sync.deleteFor(l.id)
        l.media.forEach { media.delete(it) }
    }

    suspend fun toggleFavorite(l: Listing) {
        if (dao.favorite(l.id) != null) dao.removeFavorite(l.id) else dao.addFavorite(FavoriteRow(l.id, clock.millis(), l.priceMillimes))
    }
}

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

@Singleton
class TradeRepository @Inject constructor(private val dao: TradeDao, private val clock: Clock) {
    val negotiations: Flow<List<Negotiation>> = dao.observeNegotiations().map { r -> r.map { NegotiationEngine.effective(it.negotiation, clock.millis()) } }
    val inquiries: Flow<List<InquiryRow>> = dao.observeInquiries()
    fun observe(id: String): Flow<Negotiation?> = dao.observeNegotiation(id).map { r -> r?.let { NegotiationEngine.effective(it.negotiation, clock.millis()) } }

    suspend fun start(l: Listing, quantity: Int, unit: Long, conditions: String): NegotiationResult =
        store(NegotiationEngine.start(UUID.randomUUID().toString(), l, quantity, unit, conditions, clock.millis()).let {
            if (it is NegotiationResult.Ok && l.isMine) NegotiationResult.Ok(it.negotiation.copy(iAm = Party.SELLER)) else it
        })
    suspend fun counter(n: Negotiation, by: Party, quantity: Int, unit: Long, conditions: String) = store(NegotiationEngine.counter(n, by, quantity, unit, conditions, clock.millis()))
    suspend fun accept(n: Negotiation, by: Party) = store(NegotiationEngine.accept(n, by, confirmed = true, now = clock.millis()))
    suspend fun refuse(n: Negotiation, by: Party) = store(NegotiationEngine.refuse(n, by, clock.millis()))
    suspend fun cancel(n: Negotiation) = store(NegotiationEngine.cancel(n, clock.millis()))
    suspend fun delete(n: Negotiation) = dao.deleteNegotiation(n.id)
    private suspend fun store(r: NegotiationResult): NegotiationResult { if (r is NegotiationResult.Ok) dao.upsert(NegotiationRow(r.negotiation)); return r }

    suspend fun recordInquiry(l: Listing, kind: InquiryKind, message: String) =
        dao.insert(InquiryRow(UUID.randomUUID().toString(), l.id, l.title, kind, message.trim(), clock.millis()))
    suspend fun deleteInquiry(id: String) = dao.deleteInquiry(id)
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

class SyncScheduler @Inject constructor(@ApplicationContext private val context: Context) {
    fun schedule() {
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork("listing-sync", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }
}
