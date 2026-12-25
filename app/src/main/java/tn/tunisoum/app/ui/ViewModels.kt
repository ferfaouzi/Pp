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

/** Adresse vide : aucun serveur. Sans compte : lecture seule. */
data class ServerState(val url: String = "", val account: Session? = null) { val configured get() = url.isNotEmpty(); val signedIn get() = account != null }

/** Le `map` neutre évite que `flowOn` et `stateIn` fusionnent : la valeur est toujours posée depuis le fil principal. */
fun <T> Flow<T>.hot(vm: ViewModel, initial: T): StateFlow<T> = map { it }.stateIn(vm.viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

@HiltViewModel
class AppViewModel @Inject constructor(private val settingsRepo: SettingsRepository, private val listings: ListingRepository, private val rates: RatesRepository,
    private val seeder: DemoSeeder, catalogRepo: CatalogRepository, private val network: NetworkMonitor, private val accounts: AccountRepository, backend: Backend, chat: ChatRepository, private val chatDao: ChatDao) : ViewModel() {
    val catalog = catalogRepo.catalog
    /** Null tant que les préférences ne sont pas lues : l'écran de démarrage reste affiché. */
    val settings: StateFlow<Settings?> = settingsRepo.settings.hot<Settings?>(this, null)
    val rateTable = rates.table.hot(this, null)
    val online = combine(network.online, backend.reachable) { internet, server -> internet || server }.hot(this, true)
    val pendingSync = listings.pendingSync.hot(this, 0)

    val refused = listings.refused.hot(this, emptyMap())
    val server: StateFlow<ServerState> = combine(backend.url, backend.account) { u, a -> ServerState(u, a) }.hot(this, ServerState())
    val me: StateFlow<Me?> = accounts.me
    val unread: StateFlow<Int> = chat.conversations.map { c -> c.sumOf { it.unread } }.hot(this, 0)
    /** Destination demandée par une notification, consommée une fois. */
    val route = MutableStateFlow<String?>(null)

    init { viewModelScope.launch { listings.housekeeping(chatDao) } }

    fun signOut(everywhere: Boolean, done: (Outcome<Unit>) -> Unit) = viewModelScope.launch { done(accounts.signOut(everywhere)) }
    fun deleteAccount(done: (Outcome<Unit>) -> Unit) = viewModelScope.launch { done(accounts.deleteAccount()) }
    fun export(done: (Outcome<java.io.File>) -> Unit) = viewModelScope.launch { done(accounts.export()) }
    fun setTestServer(v: String) = viewModelScope.launch { settingsRepo.setTestServer(v) }
    fun notificationsAsked() = viewModelScope.launch { settingsRepo.setAskedNotifications() }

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
    fun saveProfile(p: Profile, done: (Outcome<Unit>) -> Unit) = viewModelScope.launch { done(accounts.save(p)) }

    private val _refresh = MutableStateFlow<RefreshResult?>(null)
    val refreshResult: StateFlow<RefreshResult?> = _refresh
    val refreshing = MutableStateFlow(false)
    fun refreshRates() = viewModelScope.launch { refreshing.value = true; _refresh.value = rates.refresh(force = true); refreshing.value = false }
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class BrowseViewModel @Inject constructor(private val backend: Backend, private val listings: ListingRepository, private val catalogRepo: CatalogRepository, private val settings: SettingsRepository, private val compare: CompareStore) : ViewModel() {
    /** Null pendant le premier chargement. */
    val all: StateFlow<List<Listing>?> = listings.visible.hot<List<Listing>?>(this, null)
    val favorites: StateFlow<Map<String, FavoriteRow>> = listings.favorites.map { f -> f.associateBy { it.listingId } }.hot(this, emptyMap())
    val history = settings.settings.map { it.history }.distinctUntilChanged().hot(this, emptyList())
    val filter = MutableStateFlow(SearchFilter())
    val results: StateFlow<List<Listing>?> = combine(all, filter.debounce { if (it.query.isEmpty()) 0L else 180L }) { l, f -> l?.let { catalogRepo.search.search(it, f) } }
        .flowOn(Dispatchers.Default).hot(this, null)
    val suggestions: StateFlow<List<String>> = combine(all, filter.map { it.query }.distinctUntilChanged()) { l, q -> catalogRepo.search.suggestions(l.orEmpty(), q) }.flowOn(Dispatchers.Default).hot(this, emptyList())

    val favoriteListings: StateFlow<List<Listing>> = listings.favoriteListings.hot(this, emptyList())

    /** Le serveur remplit le cache que [results] lit déjà : sans réseau, la recherche continue sur les annonces enregistrées. */
    data class Feed(val loading: Boolean = false, val next: Int? = null, val error: String? = null)
    val feed = MutableStateFlow(Feed())
    init { viewModelScope.launch { combine(backend.url, filter.debounce { if (it.query.isEmpty()) 0L else 400L }) { u, f -> u to f }.distinctUntilChanged().collectLatest { (u, f) -> if (u.isEmpty()) feed.value = Feed() else load(f, 0) } } }
    private suspend fun load(f: SearchFilter, offset: Int) {
        feed.update { it.copy(loading = true, error = null) }
        try { feed.value = when (val r = listings.search(f, offset = offset)) { is Outcome.Ok -> Feed(next = r.value); is Outcome.Failed -> Feed(error = r.code, next = offset.takeIf { it > 0 }) } } finally { feed.update { it.copy(loading = false) } }
    }
    fun refresh() = viewModelScope.launch { load(filter.value, 0) }
    fun loadMore() { val n = feed.value.next; if (n != null && !feed.value.loading) viewModelScope.launch { load(filter.value, n) } }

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
    private val media: MediaRepository, private val chat: ChatRepository, private val accounts: AccountRepository) : ViewModel() {
    private val id: String = checkNotNull(handle["id"])
    sealed interface State { data object Loading : State; data object Missing : State; data class Ready(val listing: Listing) : State }
    /** Une annonce ouverte par une notification peut ne pas être encore dans le téléphone : attendre le serveur avant de dire « introuvable ». */
    private val asked = MutableStateFlow(false)
    val state: StateFlow<State> = combine(repo.observe(id), asked) { l, done -> if (l != null) State.Ready(l) else if (done) State.Missing else State.Loading }.hot(this, State.Loading)
    val refused: StateFlow<String?> = repo.refused.map { it[id] }.hot(this, null)
    val contact = MutableStateFlow<ContactInfo?>(null)
    val favorite = repo.favorites.map { f -> f.any { it.listingId == id } }.hot(this, false)
    val inCompare = compare.ids.map { id in it }.hot(this, id in compare.ids.value)
    val similar: StateFlow<List<Listing>> = combine(repo.visible, state) { all, s ->
        val l = (s as? State.Ready)?.listing ?: return@combine emptyList()
        all.filter { it.id != l.id && it.kind == l.kind && it.categoryId == l.categoryId }.sortedByDescending { it.subcategoryId == l.subcategoryId }.take(8)
    }.hot(this, emptyList())

    init { viewModelScope.launch { repo.refresh(id); asked.value = true } }
    private var sending = false
    fun revealContact(fail: (String) -> Unit) = viewModelScope.launch { when (val r = repo.contact(id)) { is Outcome.Ok -> contact.value = r.value; is Outcome.Failed -> fail(r.code) } }
    /** Ouvre la conversation et y dépose le message préparé, s'il y en a un. */
    fun discuss(message: String?, done: (Outcome<String>) -> Unit) { if (sending) return; sending = true; viewModelScope.launch { val r = chat.open(id).onOk { if (message != null) chat.send(it, message) }; sending = false; done(r) } }
    fun report(reason: ReportReason, details: String, done: (Outcome<Unit>) -> Unit) = viewModelScope.launch { done(accounts.report(ReportRequest(ReportTarget.LISTING, id, reason, details))) }
    fun retry() = viewModelScope.launch { repo.retry(id) }
    fun toggleFavorite(l: Listing) = viewModelScope.launch { repo.toggleFavorite(l) }
    fun toggleCompare() = compare.toggle(id)
    fun shareImage(l: Listing): Uri? = l.cover?.let(media::shareUri)
    fun startNegotiation(l: Listing, qty: Int, unit: Long, conditions: String, onDone: (Outcome<String>) -> Unit) { if (sending) return; sending = true; viewModelScope.launch { val r = trade.start(l, qty, unit, conditions); sending = false; onDone(r) } }
    fun recordInquiry(l: Listing, kind: InquiryKind, message: String) = viewModelScope.launch { trade.recordInquiry(l, kind, message) }
    fun setPaused(l: Listing, paused: Boolean, problems: (List<ListingIssue>) -> Unit) = viewModelScope.launch { repo.setPaused(l, paused).takeIf { it.isNotEmpty() }?.let(problems) }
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
class TradeViewModel @Inject constructor(private val trade: TradeRepository, private val listings: ListingRepository, private val chat: ChatRepository) : ViewModel() {
    val negotiations: StateFlow<List<NegotiationRow>?> = trade.negotiations.hot<List<NegotiationRow>?>(this, null)
    val inquiries = trade.inquiries.hot(this, emptyList())
    val conversations = chat.conversations.hot(this, emptyList())
    val orders = trade.orders.hot(this, emptyList())
    val busy = MutableStateFlow(false)
    fun observe(id: String) = trade.observe(id)
    fun observeOrder(id: String) = trade.observeOrder(id)
    fun listing(id: String) = listings.observe(id)
    /** Une seule action à la fois : un double appui n'envoie pas deux offres. */
    private fun <T> run(done: (Outcome<T>) -> Unit, block: suspend () -> Outcome<T>) { if (busy.value) return; busy.value = true; viewModelScope.launch { val r = try { block() } finally { busy.value = false }; done(r) } }
    fun counter(n: NegotiationRow, by: Party, qty: Int, unit: Long, conditions: String, done: (Outcome<String>) -> Unit) = run(done) { trade.counter(n, by, qty, unit, conditions) }
    fun accept(n: NegotiationRow, by: Party, done: (Outcome<String>) -> Unit) = run(done) { trade.accept(n, by) }
    fun refuse(n: NegotiationRow, by: Party, done: (Outcome<String>) -> Unit) = run(done) { trade.refuse(n, by) }
    fun cancel(n: NegotiationRow, done: (Outcome<String>) -> Unit) = run(done) { trade.cancel(n) }
    fun delete(n: NegotiationRow, done: () -> Unit) = viewModelScope.launch { trade.delete(n); done() }
    fun deleteInquiry(id: String) = viewModelScope.launch { trade.deleteInquiry(id) }
    fun discuss(listingId: String, done: (Outcome<String>) -> Unit) = run(done) { chat.open(listingId) }
    fun order(negotiation: String, r: OrderRequest, done: (Outcome<String>) -> Unit) = run(done) { trade.order(negotiation, r) }
    fun act(o: Order, a: OrderAction, note: String, done: (Outcome<String>) -> Unit) = run(done) { trade.act(o.id, a, note) }
    fun review(o: Order, rating: Int, comment: String, done: (Outcome<Unit>) -> Unit) = run(done) { trade.review(o, rating, comment) }
    fun refresh() = viewModelScope.launch { trade.pullNegotiations(); trade.pullOrders(); chat.pull() }
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ChatViewModel @Inject constructor(handle: SavedStateHandle, private val chat: ChatRepository, private val accounts: AccountRepository, backend: Backend) : ViewModel() {
    private val id: String = checkNotNull(handle["id"])
    val conversation: StateFlow<Conversation?> = chat.observe(id).hot(this, null)
    val messages: StateFlow<List<MessageRow>?> = chat.messages(id).hot<List<MessageRow>?>(this, null)
    val base: StateFlow<String> = backend.url.hot(this, "")
    val importing = MutableStateFlow(false)
    init { viewModelScope.launch { if (chat.observe(id).first() == null) chat.pull(); chat.pullMessages(id) } }
    /** Appelée seulement quand la conversation est à l'écran. */
    suspend fun keepRead() { conversation.map { (it?.unread ?: 0) to it?.lastAt }.distinctUntilChanged().collectLatest { (unread, _) -> if (unread > 0) chat.markRead(id) } }
    fun send(text: String) = viewModelScope.launch { chat.send(id, text) }
    fun sendPhoto(uri: Uri, bad: () -> Unit) = viewModelScope.launch { importing.value = true; val p = chat.importPhoto(uri); importing.value = false; if (p == null) bad() else chat.send(id, "", p) }
    fun retry(m: MessageRow) = viewModelScope.launch { chat.retry(m) }
    fun discard(m: MessageRow) = viewModelScope.launch { chat.discard(m) }
    fun block(on: Boolean, done: (Outcome<Unit>) -> Unit) = viewModelScope.launch { val c = conversation.value ?: return@launch; done(accounts.block(c.peerId, on)); chat.pull() }
    fun report(reason: ReportReason, details: String, done: (Outcome<Unit>) -> Unit) = viewModelScope.launch { val c = conversation.value ?: return@launch; done(accounts.report(ReportRequest(ReportTarget.USER, c.peerId, reason, details))) }
}

@HiltViewModel
class SellerViewModel @Inject constructor(handle: SavedStateHandle, private val accounts: AccountRepository, private val listings: ListingRepository) : ViewModel() {
    val id: String = checkNotNull(handle["id"])
    val user = MutableStateFlow<Outcome<PublicUser>?>(null); val reviews = MutableStateFlow<List<Review>>(emptyList())
    val items: StateFlow<List<Listing>> = listings.visible.map { l -> l.filter { it.sellerId == id && !it.isDemo } }.hot(this, emptyList())
    init { load() }
    fun load() = viewModelScope.launch { user.value = null; user.value = accounts.seller(id); accounts.reviews(id).onOk { reviews.value = it }; listings.search(SearchFilter(sort = SortBy.NEWEST), seller = id) }
    fun block(done: (Outcome<Unit>) -> Unit) = viewModelScope.launch { done(accounts.block(id, true)) }
    fun report(reason: ReportReason, details: String, done: (Outcome<Unit>) -> Unit) = viewModelScope.launch { done(accounts.report(ReportRequest(ReportTarget.USER, id, reason, details))) }
}

@HiltViewModel
class LoginViewModel @Inject constructor(private val accounts: AccountRepository, private val settings: SettingsRepository) : ViewModel() {
    enum class Step { PHONE, CODE, NAME, DONE }
    val step = MutableStateFlow(Step.PHONE); val phone = MutableStateFlow(""); val busy = MutableStateFlow(false); val error = MutableStateFlow<String?>(null)
    init { viewModelScope.launch { val p = settings.current().profile.phone; if (phone.value.isEmpty()) phone.value = p } }
    private fun run(block: suspend () -> Outcome<Step>) { if (busy.value) return; busy.value = true; error.value = null; viewModelScope.launch { when (val r = block()) { is Outcome.Ok -> step.value = r.value; is Outcome.Failed -> error.value = r.code }; busy.value = false } }
    fun requestCode() = run { val p = ListingValidator.normalizePhone(phone.value) ?: return@run Outcome.Failed("invalid_phone"); phone.value = p; accounts.requestCode(p).map { Step.CODE } }
    fun verify(code: String) = run { accounts.verify(phone.value, code).map { if (settings.current().profile.displayName.isBlank()) Step.NAME else Step.DONE } }
    fun saveName(name: String) = run { val p = settings.current().profile; accounts.save(p.copy(name = name, phone = p.phone.ifBlank { phone.value })).map { Step.DONE } }
    fun changeNumber() { step.value = Step.PHONE; error.value = null }
}

@HiltViewModel
class MineViewModel @Inject constructor(private val listings: ListingRepository, trade: TradeRepository, engine: SyncEngine) : ViewModel() {
    val stats: StateFlow<Map<String, ListingStats>> = engine.stats
    val refused = listings.refused.hot(this, emptyMap())
    val openOrders = trade.orders.map { o -> o.count { it.status.isOpen } }.hot(this, 0)
    val mine: StateFlow<List<Listing>> = listings.mine.hot(this, emptyList())
    val favoriteCount = listings.favorites.map { it.size }.hot(this, 0)
    val favorites: StateFlow<Map<String, FavoriteRow>> = listings.favorites.map { f -> f.associateBy { it.listingId } }.hot(this, emptyMap())
    val negotiations = trade.negotiations.map { n -> n.map { it.negotiation } }.hot(this, emptyList())
    fun delete(l: Listing) = viewModelScope.launch { listings.delete(l) }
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
    private var finished = false; private var original: Listing? = null
    /** Vrai si une modification commencée plus tôt a été retrouvée. */
    val resumed = MutableStateFlow(false)

    init {
        viewModelScope.launch {
            val saved = editId?.let { repo.get(it) }?.takeIf { it.isMine }
            val existing = saved?.let { l -> if (l.status == ListingStatus.DRAFT) l else { val e = repo.edit(l.id); resumed.value = e != null; original = l; (e ?: l).copy(status = l.status) } }
            _draft.value = existing ?: settings.current().profile.let { p ->
                repo.newDraft(handle.get<String>("kind")?.let { k -> ListingKind.entries.find { it.name == k } } ?: ListingKind.SELL)
                    .copy(sellerId = p.id, sellerName = p.displayName, phone = p.phone, whatsapp = p.whatsapp, governorate = p.governorate, city = p.city)
            }
        }
        // Sauvegarde automatique, dès que le brouillon contient quelque chose. Une annonce déjà publiée est modifiée à part, et ne change qu'à la confirmation.
        viewModelScope.launch { _draft.filterNotNull().drop(1).debounce(500).collect { save(it) } }
    }

    private suspend fun save(l: Listing) {
        if (finished) return
        if (l.status == ListingStatus.DRAFT) repo.saveDraft(l) else if (l.copy(wizardStep = 0) != original?.copy(wizardStep = 0)) repo.saveEdit(l) else return
        savedAt.value = System.currentTimeMillis()
    }
    fun discardEdit(done: () -> Unit) = viewModelScope.launch { finished = true; _draft.value?.let { repo.discardEdit(it.id) }; done() }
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
            media.discardCamera(u); busyPhotos.value--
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
