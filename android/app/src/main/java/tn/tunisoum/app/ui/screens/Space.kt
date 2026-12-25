package tn.tunisoum.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tn.tunisoum.app.BuildConfig
import tn.tunisoum.app.R
import tn.tunisoum.app.data.Backend
import tn.tunisoum.app.data.Outcome
import tn.tunisoum.app.data.Profile
import tn.tunisoum.app.ui.*
import tn.tunisoum.app.ui.components.*
import tn.tunisoum.app.util.Contact
import tn.tunisoum.domain.*

@Composable
private fun MenuRow(icon: ImageVector, label: String, value: String? = null, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(16.dp)); Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall); if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}
@Composable private fun Group(content: @Composable ColumnScope.() -> Unit) = Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) { Column(content = content) }

@Composable
fun SpaceScreen(app: AppViewModel, nav: Nav, vm: MineViewModel = hiltViewModel()) {
    val s by app.settings.collectAsStateWithLifecycle(); val mine by vm.mine.collectAsStateWithLifecycle(); val fav by vm.favoriteCount.collectAsStateWithLifecycle(); val negs by vm.negotiations.collectAsStateWithLifecycle(); val stats by vm.stats.collectAsStateWithLifecycle(); val orders by vm.openOrders.collectAsStateWithLifecycle(); val server = LocalServer.current; val me by app.me.collectAsStateWithLifecycle(); val p = s?.profile ?: Profile()
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.tab_space), style = MaterialTheme.typography.headlineMedium)
        Panel(Modifier.fillMaxWidth(), onClick = { nav.open("profile") }) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.AccountCircle, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(natural(p.displayName).ifBlank { stringResource(R.string.create_profile) }, Modifier.weight(1f, false), style = MaterialTheme.typography.titleMedium); if (me?.verified == true) { Spacer(Modifier.width(6.dp)); Icon(Icons.Rounded.Verified, stringResource(R.string.verified), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) } }; Text(server.account?.email?.let(::ltr) ?: if (p.phone.isBlank()) stringResource(R.string.profile_hint) else ltr(p.phone), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } ; Icon(Icons.Rounded.Edit, stringResource(R.string.edit)) } }
        if (server.configured && !server.signedIn) Panel(Modifier.fillMaxWidth(), MaterialTheme.colorScheme.primaryContainer) { Text(stringResource(R.string.sign_in_title), style = MaterialTheme.typography.titleMedium); Text(stringResource(R.string.sign_in_body), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp)); PrimaryButton(stringResource(R.string.sign_in), { nav.login() }, Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.Login) }
        val live = mine.filter { it.isPublic }
        Panel(Modifier.fillMaxWidth()) { Text(stringResource(R.string.dashboard), style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Stat(live.size, R.string.stat_active, Modifier.weight(1f)); Stat(mine.count { it.status == ListingStatus.DRAFT }, R.string.stat_drafts, Modifier.weight(1f)); Stat(negs.count { it.status.isOpen }, R.string.stat_negotiations, Modifier.weight(1f)) }
            if (server.signedIn) Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Stat(stats.values.sumOf { it.views }, R.string.stat_views, Modifier.weight(1f)); Stat(stats.values.sumOf { it.contacts }, R.string.stat_contacts, Modifier.weight(1f)); Stat(stats.values.sumOf { it.negotiations }, R.string.stat_offers, Modifier.weight(1f)) }
            Text(stringResource(if (server.signedIn) R.string.dashboard_online else R.string.dashboard_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp)) }
        Group { MenuRow(Icons.Rounded.Sell, stringResource(R.string.my_listings), "${mine.size}") { nav.open("mine") }; if (server.signedIn) MenuRow(Icons.Rounded.Notifications, stringResource(R.string.notifications)) { nav.open("notifications") }; if (server.signedIn) MenuRow(Icons.Rounded.Inventory2, stringResource(R.string.my_orders), "$orders") { nav.open("orders") }; MenuRow(Icons.Rounded.Favorite, stringResource(R.string.favorites), "$fav") { nav.open("favorites") }; MenuRow(Icons.Rounded.Compare, stringResource(R.string.comparator)) { nav.open("compare") } }
        Group { MenuRow(Icons.Rounded.Radar, stringResource(R.string.radar)) { nav.radar() }; MenuRow(Icons.Rounded.CurrencyExchange, stringResource(R.string.converter)) { nav.open("converter") }; MenuRow(Icons.Rounded.Calculate, stringResource(R.string.calculators)) { nav.open("calculators") } }
        Group { MenuRow(Icons.Rounded.Settings, stringResource(R.string.settings)) { nav.open("settings") }; MenuRow(Icons.Rounded.Gavel, stringResource(R.string.policy)) { nav.open("policy") } }
        Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable private fun Stat(n: Int, label: Int, modifier: Modifier) = Column(modifier) { Text("$n", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary); Text(stringResource(label), style = MaterialTheme.typography.bodySmall) }

@Composable
fun MyListingsScreen(nav: Nav, vm: MineViewModel = hiltViewModel()) {
    val mine by vm.mine.collectAsStateWithLifecycle(); val stats by vm.stats.collectAsStateWithLifecycle(); val refused by vm.refused.collectAsStateWithLifecycle(); var remove by remember { mutableStateOf<Listing?>(null) }
    AppScreen(stringResource(R.string.my_listings), { nav.back() }, actions = { IconButton({ nav.publish() }) { Icon(Icons.Rounded.Add, stringResource(R.string.publish)) } }) { pad ->
        if (mine.isEmpty()) EmptyState(Icons.Rounded.Sell, stringResource(R.string.no_listings), stringResource(R.string.no_listings_body), Modifier.padding(pad), stringResource(R.string.publish_first), { nav.publish() })
        else LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { items(mine, key = { it.id }) { l -> val untitled = stringResource(R.string.untitled); Column {
            ListingLine(if (l.title.isBlank()) l.copy(title = untitled) else l, { if (l.status == ListingStatus.DRAFT) nav.publish(l.id) else nav.listing(l.id) }, trailing = { Column(horizontalAlignment = Alignment.End) { Tag(stringResource(l.status.label)); IconButton({ remove = l }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.delete)) } } })
            stats[l.id]?.let { st -> Text(listOf(R.string.stat_views to st.views, R.string.stat_contacts to st.contacts, R.string.stat_offers to st.negotiations).map { (k, n) -> stringResource(k) + stringResource(R.string.colon) + n }.joinToString("   "), Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            refused[l.id]?.let { Text(stringResource(R.string.send_failed) + " " + stringResource(errorText(it)), Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) } } } }
        remove?.let { l -> ConfirmDialog(stringResource(R.string.delete_listing), stringResource(R.string.delete_listing_body), stringResource(R.string.delete), { remove = null }) { vm.delete(l) } }
    }
}

@Composable
fun ProfileScreen(app: AppViewModel, nav: Nav) {
    val s by app.settings.collectAsStateWithLifecycle(); val initial = s?.profile ?: return; var p by remember { mutableStateOf(initial) }; val lang = lang(); val bad = stringResource(R.string.issue_phone); val ctx = LocalContext.current; val server = LocalServer.current; var busy by remember { mutableStateOf(false) }
    fun ok(v: String) = v.isBlank() || ListingValidator.normalizePhone(v) != null
    AppScreen(stringResource(R.string.profile), { nav.back() }) { pad -> Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).imePadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Field(p.name, { p = p.copy(name = it) }, stringResource(R.string.full_name), maxLength = 80); Field(p.shop, { p = p.copy(shop = it) }, stringResource(R.string.shop_name), maxLength = 80); Field(p.about, { p = p.copy(about = it) }, stringResource(R.string.about), minLines = 3, maxLength = 600)
        Field(p.phone, { p = p.copy(phone = it) }, stringResource(R.string.phone), hint = "20 123 456", keyboard = KeyboardType.Phone, maxLength = 20, error = if (ok(p.phone)) null else bad); Field(p.whatsapp, { p = p.copy(whatsapp = it) }, stringResource(R.string.whatsapp_optional), keyboard = KeyboardType.Phone, maxLength = 20, error = if (ok(p.whatsapp)) null else bad)
        SelectField(stringResource(R.string.governorate), p.governorate.ifEmpty { null }, Governorates.all.map { it.first }, { Governorates.name(it, lang) }, { p = p.copy(governorate = it) }); Field(p.city, { p = p.copy(city = it) }, stringResource(R.string.city_optional), maxLength = 60); Field(p.hours, { p = p.copy(hours = it) }, stringResource(R.string.hours), maxLength = 100)
        Text(stringResource(R.string.account_type), style = MaterialTheme.typography.titleSmall); ChoiceChips(AccountType.entries, p.type, { stringResource(it.label) }, { p = p.copy(type = it) })
        Notice(stringResource(if (server.configured) R.string.profile_note_online else R.string.profile_note), icon = Icons.Rounded.Shield)
        PrimaryButton(stringResource(R.string.save), { busy = true; app.saveProfile(p) { r -> busy = false; if (r is Outcome.Failed) ctx.toast(errorText(r.code)) else nav.back() } }, Modifier.fillMaxWidth(), enabled = !busy && ok(p.phone) && ok(p.whatsapp))
    } }
}

@Composable
fun SettingsScreen(app: AppViewModel, nav: Nav) {
    val state by app.settings.collectAsStateWithLifecycle(); val s = state ?: return; val pending by app.pendingSync.collectAsStateWithLifecycle(); val rates by app.rateTable.collectAsStateWithLifecycle(); val lang = lang(); val none = stringResource(R.string.none); val server = LocalServer.current
    AppScreen(stringResource(R.string.settings), { nav.back() }) { pad -> Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.theme), style = MaterialTheme.typography.titleMedium); ThemePicker(s.theme) { app.setTheme(it) }
        Text(stringResource(R.string.language), style = MaterialTheme.typography.titleMedium); ChoiceChips(languages, languages.find { it.first == lang }, { it.second }, { setLanguage(it.first) })
        SelectField(stringResource(R.string.second_currency), s.secondCurrency ?: "", listOf("") + Currencies.all.map { it.code }.filter { it != "TND" }, { c -> Currencies[c]?.let { ltr(it.code) + " · " + it.name(lang) } ?: none }, { app.setSecondCurrency(it.ifEmpty { null }) })
        if (s.secondCurrency != null && rates == null) Text(stringResource(R.string.no_rates), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        Panel(Modifier.fillMaxWidth()) { SwitchRow(stringResource(R.string.show_demo), s.showDemo, { app.setShowDemo(it) }, body = stringResource(R.string.show_demo_body)) }
        Panel(Modifier.fillMaxWidth()) { Text(stringResource(R.string.sync), style = MaterialTheme.typography.titleMedium); KeyValue(stringResource(R.string.server), if (server.configured) ltr(server.url.substringAfter("://")) else stringResource(R.string.server_none)); KeyValue(stringResource(R.string.waiting), "$pending"); if (!server.configured) Text(stringResource(R.string.server_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (BuildConfig.DEBUG) TestServer(s.testServer, s.testKey) { u, k -> app.setTestServer(u, k) }
        if (server.signedIn) AccountPanel(app, pending) { nav.open("password") }
        Text(stringResource(R.string.osm_credit), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } }
}

@Composable
private fun TestServer(saved: String, savedKey: String, onSave: (String, String) -> Unit) = Panel(Modifier.fillMaxWidth()) {
    var v by remember(saved) { mutableStateOf(saved) }; var k by remember(savedKey) { mutableStateOf(savedKey) }; val ok = Backend.validTestServer(v); val okKey = Backend.validTestKey(k)
    Text(stringResource(R.string.test_server), style = MaterialTheme.typography.titleMedium); Text(stringResource(R.string.test_server_body), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
    Field(v, { v = it }, stringResource(R.string.server), hint = "https://abcd.supabase.co", keyboard = KeyboardType.Uri, error = if (ok) null else stringResource(R.string.test_server_bad))
    Field(k, { k = it }, stringResource(R.string.test_key), error = if (okKey) null else stringResource(R.string.test_key_bad))
    SecondaryButton(stringResource(R.string.save), { onSave(v, k) }, Modifier.fillMaxWidth().padding(top = 8.dp), enabled = ok && okKey && v.isBlank() == k.isBlank() && (v.trim().trimEnd('/') != saved || k.trim() != savedKey))
}

@Composable
private fun AccountPanel(app: AppViewModel, pending: Int, onPassword: () -> Unit) {
    val ctx = LocalContext.current; var ask by remember { mutableStateOf<Int?>(null) }; var busy by remember { mutableStateOf(false) }
    fun after(r: Outcome<*>) { busy = false; ctx.toast(if (r is Outcome.Failed) errorText(r.code) else R.string.done_ok) }
    Panel(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.account), style = MaterialTheme.typography.titleMedium); LocalServer.current.account?.let { KeyValue(stringResource(R.string.email), ltr(it.email)) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        TextButton({ busy = true; app.export { r -> busy = false; if (r is Outcome.Ok) Contact.shareFile(ctx, r.value) else after(r) } }, enabled = !busy) { Text(stringResource(R.string.export_data)) }
        TextButton(onPassword, enabled = !busy) { Text(stringResource(R.string.change_password)) }
        TextButton({ ask = R.string.sign_out }, enabled = !busy) { Text(stringResource(R.string.sign_out)) }
        TextButton({ ask = R.string.sign_out_all }, enabled = !busy) { Text(stringResource(R.string.sign_out_all)) }
        TextButton({ ask = R.string.delete_account }, enabled = !busy) { Text(stringResource(R.string.delete_account), color = MaterialTheme.colorScheme.error) }
    }
    ask?.let { a -> val lost = if (pending > 0) "\n" + stringResource(R.string.sign_out_pending, pending) else ""
        ConfirmDialog(stringResource(a), stringResource(if (a == R.string.delete_account) R.string.delete_account_body else R.string.sign_out_body) + lost, stringResource(a), { ask = null }) { busy = true; if (a == R.string.delete_account) app.deleteAccount(::after) else app.signOut(a == R.string.sign_out_all, ::after) } }
}

@Composable
fun PolicyScreen(nav: Nav) = AppScreen(stringResource(R.string.policy), { nav.back() }) { pad -> Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    listOf(R.string.policy_1, R.string.policy_2, R.string.policy_3, R.string.policy_4, R.string.policy_5, R.string.policy_6).forEach { Panel(Modifier.fillMaxWidth()) { Text(stringResource(it), style = MaterialTheme.typography.bodyLarge) } }
} }
