package tn.tunisoum.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import tn.tunisoum.app.R
import tn.tunisoum.app.util.Contact
import tn.tunisoum.app.util.Location
import tn.tunisoum.app.ui.*
import tn.tunisoum.app.ui.components.*
import tn.tunisoum.domain.*

private enum class ViewMode { GRID, LIST, LARGE, TABLE }

@Composable
fun ExploreScreen(vm: BrowseViewModel, nav: Nav) {
    val filter by vm.filter.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val favs by vm.favorites.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val suggestions by vm.suggestions.collectAsStateWithLifecycle()
    val compared by vm.compareIds.collectAsStateWithLifecycle(); val feed by vm.feed.collectAsStateWithLifecycle()
    var mode by rememberSaveable { mutableStateOf(ViewMode.GRID) }
    var sheet by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }; val ads by vm.ads.collectAsStateWithLifecycle(); val catalog = LocalCatalog.current; val lang = lang(); val ctx = LocalContext.current; val base = LocalServer.current.url
    val focus = LocalFocusManager.current
    fun submit(q: String) { vm.update { it.copy(query = q) }; vm.remember(q); focus.clearFocus() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(filter.query, { q -> vm.update { it.copy(query = q.take(120)) } }, Modifier.weight(1f).onFocusChanged { focused = it.isFocused }, placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, trailingIcon = { if (filter.query.isNotEmpty()) IconButton({ vm.update { it.copy(query = "") } }) { Icon(Icons.Rounded.Close, stringResource(R.string.clear)) } },
                shape = MaterialTheme.shapes.large, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { submit(filter.query) }))
            IconButton({ sheet = true }) { BadgedBox({ if (filter.activeCount > 0) Badge { Text("${filter.activeCount}") } }) { Icon(Icons.Rounded.Tune, stringResource(R.string.filters)) } }
        }
        val hints = if (!focused) emptyList() else if (filter.query.isBlank()) history.map { Suggestion(Suggestion.Kind.HISTORY, it) } else suggestions.filter { it.text != filter.query }
        if (hints.isNotEmpty()) Panel(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()) {
            hints.forEach { h -> val category = h.categoryId; Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { if (category != null) { vm.update { it.copy(query = "", categoryId = category, subcategoryId = h.subcategoryId) }; focus.clearFocus() } else submit(h.text) }.heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(when (h.kind) { Suggestion.Kind.HISTORY -> Icons.Rounded.History; Suggestion.Kind.CATEGORY -> Icons.Rounded.Category; else -> Icons.Rounded.Search }, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(12.dp)); Text(if (category == null) h.text else (catalog.subcategory(category, h.subcategoryId)?.name ?: catalog.category(category)?.name)?.get(lang) ?: h.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } }
            if (filter.query.isBlank()) TextButton({ vm.clearHistory() }) { Text(stringResource(R.string.clear_history)) }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(filter.kinds.isEmpty(), { vm.update { it.copy(kinds = emptySet()) } }, { Text(stringResource(R.string.all)) }) }
            items(ListingKind.entries.toList()) { k -> FilterChip(k in filter.kinds, { vm.update { f -> f.copy(kinds = if (k in f.kinds) f.kinds - k else f.kinds + k) } }, { Text(stringResource(k.label)) }, leadingIcon = { Icon(kindIcon(k), null, Modifier.size(18.dp)) }) }
        }
        Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(results?.let { pluralStringResource(R.plurals.results, it.size, it.size) } ?: "", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            val modes = listOf(ViewMode.GRID to (Icons.Rounded.GridView to R.string.view_grid), ViewMode.LIST to (Icons.AutoMirrored.Rounded.ViewList to R.string.view_list), ViewMode.LARGE to (Icons.Rounded.ViewDay to R.string.view_large), ViewMode.TABLE to (Icons.Rounded.TableRows to R.string.view_table))
            modes.forEach { (m, v) -> IconButton({ mode = m }) { Icon(v.first, stringResource(v.second), tint = if (m == mode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) } }
        }
        val list = results
        if (feed.loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
        feed.error?.let { Notice(stringResource(R.string.feed_failed), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), NoticeTone.WARNING, Icons.Rounded.CloudOff) { TextButton({ vm.refresh() }) { Text(stringResource(R.string.retry)) } } }
        val more: (@Composable () -> Unit)? = if (feed.next == null) null else ({ SecondaryButton(stringResource(R.string.load_more), { vm.loadMore() }, Modifier.fillMaxWidth(), enabled = !feed.loading) })
        ads.firstOrNull()?.let { ad -> AdBanner(ad, base, { vm.adClick(ad.id); if (!Contact.web(ctx, ad.url)) ctx.toast(R.string.no_app) }, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        CompositionLocalProvider(LocalNear provides filter.near) { Box(Modifier.weight(1f)) {
            when {
                list == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                list.isEmpty() -> EmptyState(Icons.Rounded.SearchOff, stringResource(R.string.no_results), stringResource(R.string.no_results_body), Modifier.verticalScroll(rememberScrollState()), stringResource(R.string.publish_wanted), { nav.publish(kind = ListingKind.WANTED) })
                mode == ViewMode.GRID -> LazyVerticalGrid(GridCells.Adaptive(160.dp), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(list, key = { it.id }) { l -> ListingCard(l, l.id in favs, { vm.remember(filter.query); nav.listing(l.id) }, { vm.toggleFavorite(l) }) }
                    if (more != null) item(span = { GridItemSpan(maxLineSpan) }) { more() } }
                mode == ViewMode.TABLE -> WholesaleTable(list, more) { nav.listing(it) }
                else -> LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(list, key = { it.id }) { l -> if (mode == ViewMode.LARGE) ListingCard(l, l.id in favs, { nav.listing(l.id) }, { vm.toggleFavorite(l) }, large = true) else ListingLine(l, { nav.listing(l.id) }) }
                    if (more != null) item { more() } }
            }
            if (compared.isNotEmpty()) ExtendedFloatingActionButton(onClick = { nav.open("compare") }, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp), icon = { Icon(Icons.Rounded.Compare, null) }, text = { Text(stringResource(R.string.compare_n, compared.size)) })
        } }
    }
    if (sheet) FilterSheet(filter, { vm.update { _ -> it } }) { sheet = false }
}

/** Tableau professionnel : référence, stock et prix par palier, à faire défiler horizontalement. */
@Composable
private fun WholesaleTable(list: List<Listing>, more: (@Composable () -> Unit)?, onOpen: (String) -> Unit) {
    val scroll = rememberScrollState()
    @Composable fun RowScope.cell(t: String, w: Int, bold: Boolean = false) = Text(t, Modifier.width(w.dp).padding(horizontal = 6.dp), style = MaterialTheme.typography.bodySmall, fontWeight = if (bold) FontWeight.Bold else null, maxLines = 2, overflow = TextOverflow.Ellipsis)
    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
        item { Row(Modifier.background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(74.dp)); Row(Modifier.horizontalScroll(scroll)) { cell(stringResource(R.string.product), 190, true); cell(stringResource(R.string.reference), 100, true); cell(stringResource(R.string.unit_price), 116, true); cell(stringResource(R.string.wholesale_price), 160, true); cell(stringResource(R.string.stock), 70, true); cell(stringResource(R.string.seller), 130, true) }
        } }
        items(list, key = { it.id }) { l ->
            Row(Modifier.fillMaxWidth().clickable { onOpen(l.id) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ListingImage(l, Modifier.padding(start = 12.dp, end = 6.dp).size(56.dp).clip(MaterialTheme.shapes.small))
                Row(Modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
                    cell((if (l.isDemo) stringResource(R.string.demo) + " · " else "") + l.title, 190); cell(l.reference.ifBlank { "—" }, 100); cell(priceLabel(l), 116, true)
                    cell(l.tiers.joinToString("\n") { ltr("≥ ${it.minQty} : ${Money.format(it.unitMillimes)}") }.ifBlank { "—" }, 160); cell(l.quantity?.toString() ?: "—", 70); cell(l.sellerName, 130)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        if (more != null) item { Box(Modifier.padding(16.dp)) { more() } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterSheet(initial: SearchFilter, onApply: (SearchFilter) -> Unit, onClose: () -> Unit) {
    var f by remember { mutableStateOf(initial) }
    var min by remember { mutableStateOf(initial.minMillimes?.let(Money::toInput).orEmpty()) }
    var max by remember { mutableStateOf(initial.maxMillimes?.let(Money::toInput).orEmpty()) }
    val catalog = LocalCatalog.current; val lang = lang(); val any = stringResource(R.string.any); val ctx = LocalContext.current; val scope = rememberCoroutineScope(); var locating by remember { mutableStateOf(false) }
    fun locate() { locating = true; scope.launch { val p = Location.approximate(ctx); locating = false; if (p == null) ctx.toast(R.string.near_unknown) else f = f.copy(near = p, sort = SortBy.DISTANCE) } }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) locate() else ctx.toast(R.string.near_unknown) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.filters), style = MaterialTheme.typography.titleLarge)
            SelectField(stringResource(R.string.sort_by), f.sort, SortBy.entries.filter { it != SortBy.DISTANCE || f.near != null }, { stringResource(it.label) }, { f = f.copy(sort = it) })
            SelectField(stringResource(R.string.category), f.categoryId ?: "", listOf("") + catalog.shown.map { it.id }, { catalog.category(it)?.name?.get(lang) ?: any }, { f = f.copy(categoryId = it.ifEmpty { null }, subcategoryId = null) })
            catalog.category(f.categoryId)?.let { c -> SelectField(stringResource(R.string.subcategory), f.subcategoryId ?: "", listOf("") + c.subcategories.map { it.id }, { id -> c.subcategories.find { it.id == id }?.name?.get(lang) ?: any }, { f = f.copy(subcategoryId = it.ifEmpty { null }) }) }
            SelectField(stringResource(R.string.governorate), f.governorate ?: "", listOf("") + Governorates.all.map { it.first }, { if (it.isEmpty()) any else Governorates.name(it, lang) }, { f = f.copy(governorate = it.ifEmpty { null }, delegation = null) })
            f.governorate?.let { g -> SelectField(stringResource(R.string.delegation), f.delegation ?: "", listOf("") + Delegations.of(g).map { it.id }.sortedBy { Delegations.name(it, lang) }, { if (it.isEmpty()) any else Delegations.name(it, lang) }, { f = f.copy(delegation = it.ifEmpty { null }) }) }
            SwitchRow(stringResource(R.string.near_me), f.near != null, { on -> if (!on) f = f.copy(near = null, maxKm = null, sort = if (f.sort == SortBy.DISTANCE) SortBy.RELEVANCE else f.sort) else if (Location.allowed(ctx)) locate() else permission.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION) }, body = stringResource(R.string.near_me_body))
            if (locating) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (f.near != null) ChoiceChips(listOf(null, 10, 25, 50, 100), f.maxKm, { if (it == null) stringResource(R.string.any_distance) else stringResource(R.string.within_km, it) }, { f = f.copy(maxKm = it) })
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(min, { min = it }, stringResource(R.string.price_min), Modifier.weight(1f), suffix = "DT", keyboard = KeyboardType.Decimal, error = if (min.isNotBlank() && Money.parse(min) == null) stringResource(R.string.invalid_amount) else null)
                Field(max, { max = it }, stringResource(R.string.price_max), Modifier.weight(1f), suffix = "DT", keyboard = KeyboardType.Decimal, error = if (max.isNotBlank() && Money.parse(max) == null) stringResource(R.string.invalid_amount) else null)
            }
            ChoiceChips(SearchFilter.ConditionFilter.entries, f.condition, { stringResource(when (it) { SearchFilter.ConditionFilter.ANY -> R.string.any_condition; SearchFilter.ConditionFilter.NEW -> R.string.cond_new; else -> R.string.used }) }, { f = f.copy(condition = it) })
            Column {
                SwitchRow(stringResource(R.string.in_stock), f.inStockOnly, { f = f.copy(inStockOnly = it) })
                SwitchRow(stringResource(R.string.f_wholesale), f.wholesaleOnly, { f = f.copy(wholesaleOnly = it) }); SwitchRow(stringResource(R.string.f_promo), f.promoOnly, { f = f.copy(promoOnly = it) })
                SwitchRow(stringResource(R.string.f_negotiable), f.negotiableOnly, { f = f.copy(negotiableOnly = it) }); SwitchRow(stringResource(R.string.f_free), f.freeOnly, { f = f.copy(freeOnly = it) })
                SwitchRow(stringResource(R.string.f_delivery), f.deliveryOnly, { f = f.copy(deliveryOnly = it) }); SwitchRow(stringResource(R.string.f_warranty), f.warrantyOnly, { f = f.copy(warrantyOnly = it) })
            }
        }
        Row(Modifier.padding(20.dp).navigationBarsPadding(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(stringResource(R.string.reset), { onApply(SearchFilter(query = initial.query, kinds = initial.kinds)); onClose() }, Modifier.weight(1f))
            PrimaryButton(stringResource(R.string.apply), { onApply(f.copy(minMillimes = Money.parse(min), maxMillimes = Money.parse(max))); onClose() }, Modifier.weight(1f))
        }
    }
}

@Composable
fun FavoritesScreen(vm: BrowseViewModel, nav: Nav) {
    val list by vm.favoriteListings.collectAsStateWithLifecycle(); val favs by vm.favorites.collectAsStateWithLifecycle()
    AppScreen(stringResource(R.string.favorites), { nav.back() }) { pad ->
        if (list.isEmpty()) EmptyState(Icons.Rounded.FavoriteBorder, stringResource(R.string.no_favorites), stringResource(R.string.no_favorites_body), Modifier.padding(pad))
        else LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list, key = { it.id }) { l -> Column {
                ListingLine(l, { nav.listing(l.id) }, trailing = { FavoriteButton(true, { vm.toggleFavorite(l) }) })
                if (!l.isPublic && !l.isMine) Notice(stringResource(R.string.gone), Modifier.padding(top = 6.dp))
                val before = favs[l.id]?.priceWhenAdded; val now = l.priceMillimes
                if (before != null && now != null && now < before) Notice(stringResource(R.string.price_dropped, money(before - now)), Modifier.padding(top = 6.dp), NoticeTone.WARNING, Icons.AutoMirrored.Rounded.TrendingDown)
            } }
        }
    }
}

@Composable
fun CompareScreen(vm: BrowseViewModel, nav: Nav) {
    val list by vm.compared.collectAsStateWithLifecycle()
    val lang = lang(); val catalog = LocalCatalog.current
    AppScreen(stringResource(R.string.comparator), { nav.back() }, actions = { if (list.isNotEmpty()) TextButton({ vm.clearCompare() }) { Text(stringResource(R.string.clear)) } }) { pad ->
        if (list.isEmpty()) EmptyState(Icons.Rounded.Compare, stringResource(R.string.compare_empty), stringResource(R.string.compare_empty_body), Modifier.padding(pad), stringResource(R.string.tab_explore), { nav.tab("explore") })
        else {
            val attrs = list.flatMap { it.attributes.keys }.distinct()
            val rows: List<Pair<String, List<String>>> = listOf(
                stringResource(R.string.price) to list.map { priceLabel(it) }, stringResource(R.string.price_per) to list.map { stringResource(it.unit.label) },
                stringResource(R.string.condition) to list.map { l -> l.condition?.let { stringResource(it.label) } ?: "—" }, stringResource(R.string.brand) to list.map { it.brand.ifBlank { "—" } }, stringResource(R.string.model) to list.map { it.model.ifBlank { "—" } },
                stringResource(R.string.reference) to list.map { it.reference.ifBlank { "—" } }) +
                attrs.map { a -> (catalog.attribute(a)?.name?.get(lang) ?: a) to list.map { l -> l.attributes[a]?.let(::ltr) ?: "—" } } + listOf(
                stringResource(R.string.quantity) to list.map { it.quantity?.toString() ?: "—" }, stringResource(R.string.warranty) to list.map { it.warranty.ifBlank { "—" } },
                stringResource(R.string.delivery) to list.map { stringResource(if (it.delivery) R.string.yes else R.string.no) }, stringResource(R.string.location) to list.map { placeName(it) }, stringResource(R.string.seller) to list.map { it.sellerName })
            Column(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
                Notice(stringResource(R.string.compare_note), Modifier.padding(16.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                    Column {
                        Row { Spacer(Modifier.width(104.dp)); list.forEach { l -> Column(Modifier.width(150.dp).padding(end = 10.dp)) {
                            Box { ListingImage(l, Modifier.size(140.dp).clip(MaterialTheme.shapes.medium).clickable { nav.listing(l.id) }); FilledTonalIconButton({ vm.toggleCompare(l.id) }, Modifier.align(Alignment.TopEnd)) { Icon(Icons.Rounded.Close, stringResource(R.string.remove)) } }
                            Text(natural(l.title), style = MaterialTheme.typography.bodySmall, minLines = 3, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 8.dp))
                        } } }
                        rows.filter { r -> r.second.any { it != "—" } }.forEach { (k, v) ->
                            val differs = v.toSet().size > 1
                            Row(Modifier.background(if (differs) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background).padding(vertical = 11.dp)) {
                                Text(k, Modifier.width(104.dp).padding(horizontal = 8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                v.forEach { Text(it, Modifier.width(150.dp).padding(end = 10.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = if (differs) FontWeight.SemiBold else null) }
                            }
                            HorizontalDivider(Modifier.width((104 + 150 * list.size).dp), color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}
