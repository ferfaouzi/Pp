package tn.tunisoum.app.ui.screens

import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tn.tunisoum.app.R
import tn.tunisoum.app.ui.*
import tn.tunisoum.app.ui.components.*
import tn.tunisoum.app.ui.theme.ArchShape
import tn.tunisoum.app.ui.theme.ThemePreset
import tn.tunisoum.domain.*

/** L'arabe de Tunisie écrit les nombres 1, 2, 3 ; l'arabe sans pays donnerait ١، ٢، ٣ à côté des prix. */
fun setLanguage(tag: String) = AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(if (tag == "ar") "ar-TN" else tag))
val languages = listOf("ar" to "العربية", "fr" to "Français", "en" to "English")

@Composable
fun Logo(modifier: Modifier = Modifier) = Box(modifier.size(56.dp).clip(MaterialTheme.shapes.medium).background(Color(0xFF0B4A7F)), Alignment.Center) {
    // Agrandi : le dessin n'occupe que la zone centrale de l'icône adaptative.
    Icon(painterResource(R.drawable.ic_logo_foreground), null, Modifier.fillMaxSize().scale(1.25f), tint = Color.Unspecified)
}

@Composable
fun OnboardingScreen(theme: ThemePreset, onTheme: (ThemePreset) -> Unit, onDone: () -> Unit) {
    val lang = lang()
    // « Commencer » reste visible sous le contenu, quelle que soit la hauteur de l'écran.
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp)) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 24.dp)) {
        Logo(Modifier.size(76.dp)); Spacer(Modifier.height(18.dp))
        Text(stringResource(R.string.app_title), style = MaterialTheme.typography.displaySmall)
        Text(stringResource(R.string.slogan), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(28.dp)); Text(stringResource(R.string.choose_language), style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { languages.forEach { (tag, name) ->
            val on = lang == tag
            Surface({ setLanguage(tag) }, Modifier.weight(1f), shape = MaterialTheme.shapes.medium, color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Text(name, Modifier.padding(vertical = 15.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
            }
        } }
        Spacer(Modifier.height(24.dp)); Text(stringResource(R.string.choose_theme), style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(10.dp))
        ThemePicker(theme, onTheme)
        Spacer(Modifier.height(24.dp)); Notice(stringResource(R.string.onboarding_note))
    }
    PrimaryButton(stringResource(R.string.start), { if (lang == "ar") setLanguage(lang); onDone() }, Modifier.fillMaxWidth().padding(vertical = 12.dp))
    }
}

@Composable
fun ThemePicker(selected: ThemePreset, onSelect: (ThemePreset) -> Unit) {
    val sys = isSystemInDarkTheme()
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(ThemePreset.entries) { t ->
        val p = t.palette(sys)
        Column(Modifier.width(92.dp).clip(MaterialTheme.shapes.medium).clickable { onSelect(t) }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(84.dp, 96.dp).clip(ArchShape).background(p.background).border(if (t == selected) 3.dp else 1.dp, if (t == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, ArchShape).padding(12.dp)) {
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().clip(MaterialTheme.shapes.extraSmall).background(p.surface).padding(7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.fillMaxWidth().height(14.dp).background(p.primary, MaterialTheme.shapes.extraSmall)); Box(Modifier.fillMaxWidth(.75f).height(5.dp).background(p.text)); Box(Modifier.fillMaxWidth(.5f).height(5.dp).background(p.accent))
                }
            }
            Text(stringResource(t.label), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, minLines = 2, maxLines = 2, modifier = Modifier.padding(top = 5.dp))
        }
    } }
}

@Composable
fun HomeScreen(vm: BrowseViewModel, app: AppViewModel, nav: Nav) {
    val all by vm.all.collectAsStateWithLifecycle()
    val favs by vm.favorites.collectAsStateWithLifecycle()
    val pending by app.pendingSync.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current
    fun explore(f: SearchFilter) { vm.update { f }; nav.tab("explore") }
    val items = all
    val sells = remember(items) { items.orEmpty().filter { it.kind == ListingKind.SELL }.sortedByDescending { it.createdAt } }
    val feed by vm.feed.collectAsStateWithLifecycle(); val refused by app.refused.collectAsStateWithLifecycle(); val server = LocalServer.current; val ctx = androidx.compose.ui.platform.LocalContext.current
    val notifications by app.notifications.collectAsStateWithLifecycle(); val news = notifications.count { !it.read }; val settings by app.settings.collectAsStateWithLifecycle(); val announcement = if (server.configured) settings?.info?.announcement.orEmpty() else ""
    val viewed by vm.viewed.collectAsStateWithLifecycle(); val ads by vm.ads.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item("header") {
            Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(Modifier.size(46.dp)); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge); Text(stringResource(R.string.tagline), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (server.signedIn) IconButton({ nav.open("notifications") }) { BadgedBox({ if (news > 0) Badge { Text("$news") } }) { Icon(Icons.Rounded.NotificationsNone, stringResource(R.string.notifications)) } }
                IconButton({ nav.open("favorites") }) { Icon(Icons.Rounded.FavoriteBorder, stringResource(R.string.favorites)) }
            }
        }
        item("search") {
            Surface({ explore(SearchFilter()) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(12.dp)); Text(stringResource(R.string.search_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        if (announcement.isNotBlank()) item("announcement") { Notice(stringResource(R.string.announcement) + stringResource(R.string.colon) + announcement, Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp), icon = Icons.Rounded.Campaign) }
        if (pending > 0) item("pending") { Notice(stringResource(R.string.pending_notice, pending), Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp), icon = Icons.Rounded.CloudUpload) {
            if (server.configured && !server.signedIn) { Text(stringResource(R.string.need_account_publish), style = MaterialTheme.typography.bodyMedium); TextButton({ nav.login() }) { Text(stringResource(R.string.sign_in)) } } } }
        if (refused.isNotEmpty()) item("refused") { Notice(stringResource(R.string.send_failed) + " " + stringResource(errorText(refused.values.first())), Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp), NoticeTone.WARNING) { TextButton({ nav.open("mine") }) { Text(stringResource(R.string.my_listings)) } } }
        if (feed.error != null) item("feed") { Notice(stringResource(R.string.feed_failed), Modifier.padding(horizontal = 20.dp).padding(bottom = 10.dp), NoticeTone.WARNING, Icons.Rounded.CloudOff) { TextButton({ vm.refresh() }) { Text(stringResource(R.string.retry)) } } }
        item("services") {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface({ nav.radar() }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primary) {
                    Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Radar, null, Modifier.size(38.dp)); Spacer(Modifier.width(16.dp))
                        Column { Text(stringResource(R.string.radar), style = MaterialTheme.typography.titleLarge); Text(stringResource(R.string.radar_pitch), style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ServiceTile(Icons.Rounded.SupportAgent, stringResource(R.string.consultation), Modifier.weight(1f)) { nav.open("consultation") }
                    ServiceTile(Icons.Rounded.LocalShipping, stringResource(R.string.transport), Modifier.weight(1f)) { nav.open("transport") }
                    ServiceTile(Icons.Rounded.CurrencyExchange, stringResource(R.string.converter), Modifier.weight(1f)) { nav.open("converter") }
                }
            }
        }
        ads.firstOrNull()?.let { ad -> item("ad") { AdBanner(ad, server.url, { vm.adClick(ad.id); if (!tn.tunisoum.app.util.Contact.web(ctx, ad.url)) ctx.toast(R.string.no_app) }, Modifier.padding(horizontal = 20.dp).padding(top = 14.dp)) } }
        item("cats") {
            SectionHeader(stringResource(R.string.categories), { nav.open("categories") })
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(catalog.shown, key = { it.id }) { c -> CategoryDoor(c) { explore(SearchFilter(categoryId = c.id)) } }
            }
        }
        if (items == null) item("loading") { Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { CircularProgressIndicator() } }
        else if (items.isEmpty()) item("empty") { EmptyState(Icons.Rounded.Storefront, stringResource(R.string.home_empty_title), stringResource(R.string.home_empty_body), action = stringResource(R.string.publish_first), onAction = { nav.publish() }) }
        else {
            section(R.string.promoted_section, items.filter { it.promoted }, favs.keys, vm, nav) { explore(SearchFilter()) }
            section(R.string.recently_viewed, viewed, favs.keys, vm, nav, null)
            section(R.string.promos, sells.filter { it.oldPriceMillimes != null }, favs.keys, vm, nav) { explore(SearchFilter(promoOnly = true)) }
            section(R.string.latest, sells.take(10), favs.keys, vm, nav) { explore(SearchFilter(sort = SortBy.NEWEST)) }
            section(R.string.wholesale, sells.filter { it.saleMode != SaleMode.RETAIL }, favs.keys, vm, nav) { explore(SearchFilter(wholesaleOnly = true)) }
            section(R.string.used_section, sells.filter { it.condition?.isUsed == true }, favs.keys, vm, nav) { explore(SearchFilter(condition = SearchFilter.ConditionFilter.USED)) }
            val wanted = items.filter { it.kind == ListingKind.WANTED }
            item("wanted") {
                SectionHeader(stringResource(R.string.wanted_section), { explore(SearchFilter(kinds = setOf(ListingKind.WANTED))) })
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    wanted.take(3).forEach { l -> ListingLine(l, { nav.listing(l.id) }) }
                    SecondaryButton(stringResource(R.string.publish_wanted), { nav.publish(kind = ListingKind.WANTED) }, Modifier.fillMaxWidth(), Icons.Rounded.Campaign)
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(title: Int, list: List<Listing>, favs: Set<String>, vm: BrowseViewModel, nav: Nav, onAll: (() -> Unit)?) {
    if (list.isEmpty()) return
    item(title) {
        SectionHeader(stringResource(title), onAll)
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list.take(10), key = { it.id }) { l -> ListingCard(l, l.id in favs, { nav.listing(l.id) }, { vm.toggleFavorite(l) }, Modifier.width(184.dp)) }
        }
    }
}

@Composable
private fun ServiceTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) =
    Surface(onClick, modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.heightIn(min = 88.dp).padding(horizontal = 6.dp, vertical = 8.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.height(6.dp)); Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
        }
    }

@Composable
fun CategoryDoor(c: Category, modifier: Modifier = Modifier, onClick: () -> Unit) = Column(modifier.width(82.dp).clip(MaterialTheme.shapes.medium).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(74.dp, 80.dp).clip(ArchShape).background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) { Icon(categoryIcon(c.icon), null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary) }
    Text(c.name[lang()], style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
}

@Composable
fun CategoriesScreen(vm: BrowseViewModel, nav: Nav) {
    var openId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val catalog = LocalCatalog.current; val open = catalog.category(openId)
    androidx.activity.compose.BackHandler(open != null) { openId = null }
    fun go(cat: String, sub: String?) { vm.update { SearchFilter(categoryId = cat, subcategoryId = sub) }; nav.tab("explore") }
    AppScreen(open?.name?.get(lang()) ?: stringResource(R.string.categories), { if (open != null) openId = null else nav.back() }) { pad ->
        if (open == null) LazyVerticalGrid(GridCells.Adaptive(100.dp), Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(catalog.shown, key = { it.id }) { c -> Box(contentAlignment = Alignment.Center) { CategoryDoor(c, Modifier.width(100.dp)) { openId = c.id } } }
        } else LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { PrimaryButton(stringResource(R.string.all_in_category), { go(open.id, null) }, Modifier.fillMaxWidth()) }
            items(open.subcategories.filterNot { it.hidden }, key = { it.id }) { s -> Panel(Modifier.fillMaxWidth(), onClick = { go(open.id, s.id) }) { Text(s.name[lang()], style = MaterialTheme.typography.titleSmall) } }
        }
    }
}

@Composable
fun ConsultationScreen(vm: BrowseViewModel, nav: Nav) = KindScreen(vm, nav, stringResource(R.string.consultation), stringResource(R.string.consultation_intro), Icons.Rounded.SupportAgent,
    listOf(R.string.filter_free to { l: Listing -> l.kind == ListingKind.CONSULTATION && l.priceMode == PriceMode.FREE }, R.string.filter_paid to { l: Listing -> l.kind == ListingKind.CONSULTATION && l.priceMode != PriceMode.FREE }),
    listOf(ListingKind.CONSULTATION to R.string.offer_consultation))

@Composable
fun TransportScreen(vm: BrowseViewModel, nav: Nav) = KindScreen(vm, nav, stringResource(R.string.transport), stringResource(R.string.transport_intro), Icons.Rounded.LocalShipping,
    listOf(R.string.carriers to { l: Listing -> l.kind == ListingKind.TRANSPORT_OFFER }, R.string.transport_requests to { l: Listing -> l.kind == ListingKind.TRANSPORT_REQUEST }),
    listOf(ListingKind.TRANSPORT_REQUEST to R.string.ask_transport, ListingKind.TRANSPORT_OFFER to R.string.offer_transport))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KindScreen(vm: BrowseViewModel, nav: Nav, title: String, intro: String, icon: ImageVector, groups: List<Pair<Int, (Listing) -> Boolean>>, actions: List<Pair<ListingKind, Int>>) {
    val all by vm.all.collectAsStateWithLifecycle()
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    val list = all.orEmpty().filter(groups[tab].second)
    AppScreen(title, { nav.back() }) { pad ->
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text(intro, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { actions.forEachIndexed { i, (k, label) ->
                if (i == 0) PrimaryButton(stringResource(label), { nav.publish(kind = k) }, Modifier.weight(1f)) else SecondaryButton(stringResource(label), { nav.publish(kind = k) }, Modifier.weight(1f))
            } } }
            item { SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { groups.forEachIndexed { i, g -> SegmentedButton(i == tab, { tab = i }, SegmentedButtonDefaults.itemShape(i, groups.size)) { Text(stringResource(g.first), maxLines = 1) } } } }
            if (all != null && list.isEmpty()) item { EmptyState(icon, stringResource(R.string.nothing_here), stringResource(R.string.nothing_here_body)) }
            items(list, key = { it.id }) { l -> ListingLine(l, { nav.listing(l.id) }) }
        }
    }
}
