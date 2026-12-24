package tn.tunisoum.app.ui

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import tn.tunisoum.app.data.*
import tn.tunisoum.app.ui.theme.ThemePreset
import tn.tunisoum.domain.*
import java.io.IOException
import javax.inject.Inject

/** Le `map` neutre évite que `flowOn` et `stateIn` fusionnent : la valeur est toujours posée depuis le fil principal. */
fun <T> Flow<T>.hot(vm: ViewModel, initial: T): StateFlow<T> = map { it }.stateIn(vm.viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

@HiltViewModel
class AppViewModel @Inject constructor(private val settingsRepo: SettingsRepository, private val listings: ListingRepository, private val rates: RatesRepository,
    private val seeder: DemoSeeder, catalogRepo: CatalogRepository, private val network: NetworkMonitor) : ViewModel() {
    val catalog = catalogRepo.catalog
    /** Null tant que les préférences ne sont pas lues : l'écran de démarrage reste affiché. */
    val settings: StateFlow<Settings?> = settingsRepo.settings.hot<Settings?>(this, null)
    val rateTable = rates.table.hot(this, null)
    val online = network.online.hot(this, true)
    val pendingSync = listings.pendingSync.hot(this, 0)

    fun start(lang: String) = viewModelScope.launch {
        // Les textes DEMO suivent la langue : ils sont régénérés quand elle change.
        val wanted = DemoSeeder.VERSION * 10 + listOf("fr", "ar", "en").indexOf(lang)
        if (settingsRepo.current().seedVersion != wanted) { seeder.seed(lang); settingsRepo.setSeedVersion(wanted) }
        rates.refresh(force = false)
    }
    fun setTheme(t: ThemePreset) = viewModelScope.launch { settingsRepo.setTheme(t) }
    fun setShowDemo(v: Boolean) = viewModelScope.launch { settingsRepo.setShowDemo(v) }
    fun setSecondCurrency(c: String?) = viewModelScope.launch { settingsRepo.setSecondCurrency(c) }
    fun finishOnboarding() = viewModelScope.launch { settingsRepo.setOnboarded() }
    fun saveProfile(p: Profile, done: () -> Unit) = viewModelScope.launch { settingsRepo.saveProfile(p); done() }

    private val _refresh = MutableStateFlow<RefreshResult?>(null)
    val refreshResult: StateFlow<RefreshResult?> = _refresh
    val refreshing = MutableStateFlow(false)
    fun refreshRates() = viewModelScope.launch { refreshing.value = true; _refresh.value = rates.refresh(force = true); refreshing.value = false }
}

@OptIn(FlowPreview::class)
@HiltViewModel
class BrowseViewModel @Inject constructor(private val listings: ListingRepository, private val catalogRepo: CatalogRepository, private val settings: SettingsRepository, private val compare: CompareStore) : ViewModel() {
    /** Null pendant le premier chargement. */
    val all: StateFlow<List<Listing>?> = listings.visible.hot<List<Listing>?>(this, null)
    val favorites: StateFlow<Map<String, FavoriteRow>> = listings.favorites.map { f -> f.associateBy { it.listingId } }.hot(this, emptyMap())
    val history = settings.settings.map { it.history }.distinctUntilChanged().hot(this, emptyList())
    val filter = MutableStateFlow(SearchFilter())
    val results: StateFlow<List<Listing>?> = combine(all, filter.debounce { if (it.query.isEmpty()) 0L else 180L }) { l, f -> l?.let { catalogRepo.search.search(it, f) } }
        .flowOn(Dispatchers.Default).hot(this, null)
    val suggestions: StateFlow<List<String>> = combine(all, filter.map { it.query }.distinctUntilChanged()) { l, q -> catalogRepo.search.suggestions(l.orEmpty(), q) }.flowOn(Dispatchers.Default).hot(this, emptyList())

    fun update(f: (SearchFilter) -> SearchFilter) = filter.update(f)
    fun remember(q: String) = viewModelScope.launch { settings.addHistory(q) }
    fun clearHistory() = viewModelScope.launch { settings.clearHistory() }
    fun toggleFavorite(l: Listing) = viewModelScope.launch { listings.toggleFavorite(l) }

    val compareIds = compare.ids
    val compared: StateFlow<List<Listing>> = combine(all, compare.ids) { l, ids -> ids.mapNotNull { id -> l?.find { it.id == id } } }.hot(this, emptyList())
    fun toggleCompare(id: String) = compare.toggle(id)
    fun clearCompare() = compare.clear()
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ListingViewModel @Inject constructor(handle: SavedStateHandle, private val repo: ListingRepository, private val trade: TradeRepository, private val compare: CompareStore,
    private val media: MediaRepository, catalogRepo: CatalogRepository) : ViewModel() {
    private val id: String = checkNotNull(handle["id"])
    sealed interface State { data object Loading : State; data object Missing : State; data class Ready(val listing: Listing) : State }
    val state: StateFlow<State> = repo.observe(id).map { if (it == null) State.Missing else State.Ready(it) }.hot(this, State.Loading)
    val favorite = repo.favorites.map { f -> f.any { it.listingId == id } }.hot(this, false)
    val inCompare = compare.ids.map { id in it }.hot(this, id in compare.ids.value)
    val similar: StateFlow<List<Listing>> = combine(repo.visible, state) { all, s ->
        val l = (s as? State.Ready)?.listing ?: return@combine emptyList()
        all.filter { it.id != l.id && it.kind == l.kind && it.categoryId == l.categoryId }.sortedByDescending { it.subcategoryId == l.subcategoryId }.take(8)
    }.hot(this, emptyList())

    init { viewModelScope.launch { repo.addView(id) } }
    fun toggleFavorite(l: Listing) = viewModelScope.launch { repo.toggleFavorite(l) }
    fun toggleCompare() = compare.toggle(id)
    fun shareImage(l: Listing): Uri? = l.cover?.let(media::shareUri)
    fun startNegotiation(l: Listing, qty: Int, unit: Long, conditions: String, onDone: (String?) -> Unit) = viewModelScope.launch {
        onDone((trade.start(l, qty, unit, conditions) as? NegotiationResult.Ok)?.negotiation?.id)
    }
    fun recordInquiry(l: Listing, kind: InquiryKind, message: String) = viewModelScope.launch { trade.recordInquiry(l, kind, message) }
    fun setPaused(l: Listing, paused: Boolean) = viewModelScope.launch { repo.setPaused(l, paused) }
    fun delete(l: Listing, done: () -> Unit) = viewModelScope.launch { repo.delete(l); done() }
}

@HiltViewModel
class RadarViewModel @Inject constructor(handle: SavedStateHandle, private val listings: ListingRepository, private val radar: PriceRadarRepository, private val catalogRepo: CatalogRepository) : ViewModel() {
    val selectedId = MutableStateFlow<String?>(handle["id"])
    val query = MutableStateFlow("")
    val candidates: StateFlow<List<Listing>?> = combine(listings.visible, query) { l, q ->
        catalogRepo.search.search(l.filter { it.hasPrice }, SearchFilter(q, kinds = setOf(ListingKind.SELL)))
    }.flowOn(Dispatchers.Default).hot<List<Listing>?>(this, null)
    val imported = radar.importedCount.hot(this, 0)
    val result = MutableStateFlow<RadarResult?>(null)
    val loading = MutableStateFlow(false)
    val importReport = MutableStateFlow<PriceCsv.Result?>(null)

    init { viewModelScope.launch { selectedId.collectLatest { load(it) } } }
    fun select(id: String?) { selectedId.value = id }
    fun refresh() = viewModelScope.launch { load(selectedId.value) }
    private suspend fun load(id: String?) {
        if (id == null) { result.value = null; return }
        loading.value = true
        result.value = listings.get(id)?.let { radar.compare(it) }
        loading.value = false
    }
    fun importCsv(read: () -> String?) = viewModelScope.launch(Dispatchers.IO) {
        val text = try { read() } catch (e: IOException) { null }
        importReport.value = if (text == null) PriceCsv.Result(emptyList(), listOf(0)) else radar.importCsv(text)
        load(selectedId.value)
    }
    fun clearImported() = viewModelScope.launch { radar.clearImported(); load(selectedId.value) }
}

@HiltViewModel
class TradeViewModel @Inject constructor(private val trade: TradeRepository, private val listings: ListingRepository) : ViewModel() {
    val negotiations: StateFlow<List<Negotiation>?> = trade.negotiations.hot<List<Negotiation>?>(this, null)
    val inquiries = trade.inquiries.hot(this, emptyList())
    fun observe(id: String) = trade.observe(id)
    fun listing(id: String) = listings.observe(id)
    fun counter(n: Negotiation, by: Party, qty: Int, unit: Long, conditions: String, done: (NegotiationResult) -> Unit) = viewModelScope.launch { done(trade.counter(n, by, qty, unit, conditions)) }
    fun accept(n: Negotiation, by: Party) = viewModelScope.launch { trade.accept(n, by) }
    fun refuse(n: Negotiation, by: Party) = viewModelScope.launch { trade.refuse(n, by) }
    fun cancel(n: Negotiation) = viewModelScope.launch { trade.cancel(n) }
    fun delete(n: Negotiation, done: () -> Unit) = viewModelScope.launch { trade.delete(n); done() }
    fun deleteInquiry(id: String) = viewModelScope.launch { trade.deleteInquiry(id) }
}

@HiltViewModel
class MineViewModel @Inject constructor(private val listings: ListingRepository, trade: TradeRepository) : ViewModel() {
    val mine: StateFlow<List<Listing>> = listings.mine.hot(this, emptyList())
    val favoriteCount = listings.favorites.map { it.size }.hot(this, 0)
    val favorites: StateFlow<Map<String, FavoriteRow>> = listings.favorites.map { f -> f.associateBy { it.listingId } }.hot(this, emptyMap())
    val negotiations = trade.negotiations.hot(this, emptyList())
    fun delete(l: Listing) = viewModelScope.launch { listings.delete(l) }
    fun setPaused(l: Listing, p: Boolean) = viewModelScope.launch { listings.setPaused(l, p) }
}

@OptIn(FlowPreview::class)
@HiltViewModel
class PublishViewModel @Inject constructor(handle: SavedStateHandle, private val repo: ListingRepository, private val media: MediaRepository, private val settings: SettingsRepository) : ViewModel() {
    private val editId: String? = handle["id"]
    private val _draft = MutableStateFlow<Listing?>(null)
    val draft: StateFlow<Listing?> = _draft
    val issues = MutableStateFlow<List<ListingIssue>>(emptyList())
    val busyPhotos = MutableStateFlow(0)
    val photoMessage = MutableStateFlow<PhotoMessage?>(null)
    val savedAt = MutableStateFlow(0L)
    private var finished = false

    init {
        viewModelScope.launch {
            val existing = editId?.let { repo.get(it) }?.takeIf { it.isMine }
            _draft.value = existing ?: settings.current().profile.let { p ->
                repo.newDraft(handle.get<String>("kind")?.let { k -> ListingKind.entries.find { it.name == k } } ?: ListingKind.SELL)
                    .copy(sellerId = p.id, sellerName = p.displayName, phone = p.phone, whatsapp = p.whatsapp, governorate = p.governorate, city = p.city)
            }
        }
        // Sauvegarde automatique, dès que le brouillon contient quelque chose. Une annonce déjà publiée n'est modifiée qu'à la confirmation.
        viewModelScope.launch { _draft.filterNotNull().drop(1).debounce(500).collect { save(it) } }
    }

    private suspend fun save(l: Listing) { if (!finished && l.status == ListingStatus.DRAFT) { repo.saveDraft(l); savedAt.value = System.currentTimeMillis() } }
    fun update(f: (Listing) -> Listing) { _draft.update { it?.let(f) }; if (issues.value.isNotEmpty()) issues.value = _draft.value?.let(ListingValidator::validate).orEmpty().filter { it in issues.value } }
    fun saveNow(done: () -> Unit) = viewModelScope.launch { _draft.value?.let { save(it) }; done() }

    fun publish(done: (String) -> Unit) = viewModelScope.launch {
        val l = _draft.value ?: return@launch
        val problems = repo.publish(l)
        if (problems.isEmpty()) {
            finished = true
            val p = settings.current().profile
            if (p.phone.isBlank()) settings.saveProfile(p.copy(name = p.name.ifBlank { l.sellerName }, phone = l.phone, whatsapp = l.whatsapp, governorate = p.governorate.ifBlank { l.governorate }, city = p.city.ifBlank { l.city }))
            done(l.id)
        } else issues.value = problems
    }

    enum class PhotoMessage { DUPLICATE, UNREADABLE, BLURRY, LIMIT, VIDEO_TOO_LARGE }
    fun addPhotos(uris: List<Uri>) = viewModelScope.launch {
        busyPhotos.value += uris.size
        for (u in uris) {
            val cur = _draft.value?.media.orEmpty()
            if (cur.count { !it.video } >= MediaRepository.MAX_PHOTOS) photoMessage.value = PhotoMessage.LIMIT
            else when (val r = media.importPhoto(u, cur)) {
                is ImportResult.Added -> { update { it.copy(media = it.media + r.item) }; if (r.blurry) photoMessage.value = PhotoMessage.BLURRY }
                ImportResult.Duplicate -> photoMessage.value = PhotoMessage.DUPLICATE
                else -> photoMessage.value = PhotoMessage.UNREADABLE
            }
            busyPhotos.value--
        }
    }
    fun addVideo(uri: Uri) = viewModelScope.launch {
        busyPhotos.value++
        when (val r = media.importVideo(uri)) {
            is ImportResult.Added -> update { l -> discard(l.media.filter { it.video }); l.copy(media = l.media.filterNot { it.video } + r.item) }
            ImportResult.TooLarge -> photoMessage.value = PhotoMessage.VIDEO_TOO_LARGE
            else -> photoMessage.value = PhotoMessage.UNREADABLE
        }
        busyPhotos.value--
    }
    fun newCameraFile() = media.newCameraFile()
    fun removeMedia(m: MediaItem) { update { l -> l.copy(media = l.media.filterNot { it.id == m.id }) }; discard(listOf(m)) }
    /** Les fichiers d'une annonce déjà publiée restent tant que la modification n'est pas confirmée. */
    private fun discard(items: List<MediaItem>) { if (_draft.value?.status == ListingStatus.DRAFT) items.forEach(media::delete) }
    fun moveMedia(from: String, to: String) = update { l ->
        val list = l.media.toMutableList(); val a = list.indexOfFirst { it.id == from }; val b = list.indexOfFirst { it.id == to }
        if (a < 0 || b < 0) l else { list.add(b, list.removeAt(a)); l.copy(media = list) }
    }
    fun makeCover(m: MediaItem) = update { l -> l.copy(media = listOf(m) + l.media.filterNot { it.id == m.id }) }
    fun editPhoto(m: MediaItem, e: PhotoEdit) = viewModelScope.launch { busyPhotos.value++; val r = media.edit(m, e); update { l -> l.copy(media = l.media.map { if (it.id == m.id) r else it }) }; if (r.id != m.id) discard(listOf(m)); busyPhotos.value-- }
}
