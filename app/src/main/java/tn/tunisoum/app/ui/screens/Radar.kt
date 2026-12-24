package tn.tunisoum.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tn.tunisoum.app.R
import tn.tunisoum.app.data.RadarResult
import tn.tunisoum.app.ui.*
import tn.tunisoum.app.ui.components.*
import tn.tunisoum.app.util.Contact
import tn.tunisoum.domain.*

private const val MAX_CSV_CHARS = 5_000_000

@Composable
fun RadarScreen(nav: Nav, vm: RadarViewModel = hiltViewModel()) {
    val id by vm.selectedId.collectAsStateWithLifecycle(); val result by vm.result.collectAsStateWithLifecycle(); val loading by vm.loading.collectAsStateWithLifecycle()
    val opened = remember { id != null }
    fun back() { if (id != null && !opened) vm.select(null) else nav.back() }
    androidx.activity.compose.BackHandler { back() }
    AppScreen(stringResource(R.string.radar), { back() }, actions = { if (id != null) IconButton({ vm.refresh() }) { Icon(Icons.Rounded.Refresh, stringResource(R.string.refresh)) } }) { pad ->
        val r = result
        when { id == null -> Picker(vm, Modifier.padding(pad)); loading && r == null -> Box(Modifier.padding(pad).fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            r == null -> EmptyState(Icons.Rounded.Radar, stringResource(R.string.radar_no_price), stringResource(R.string.radar_no_price_body), Modifier.padding(pad)); else -> Result(r, nav, Modifier.padding(pad)) }
    }
}

@Composable
private fun Picker(vm: RadarViewModel, modifier: Modifier) {
    val q by vm.query.collectAsStateWithLifecycle(); val list by vm.candidates.collectAsStateWithLifecycle(); val imported by vm.imported.collectAsStateWithLifecycle(); val report by vm.importReport.collectAsStateWithLifecycle(); val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> if (uri != null) vm.importCsv { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { r -> val buf = CharArray(MAX_CSV_CHARS + 1); var n = 0; while (n < buf.size) { val k = r.read(buf, n, buf.size - n); if (k < 0) break; n += k }; if (n > MAX_CSV_CHARS) null else String(buf, 0, n) } } }
    LazyColumn(modifier, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(stringResource(R.string.radar_choose), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Field(q, { vm.query.value = it }, stringResource(R.string.search_product)) }
        items(list.orEmpty(), key = { it.id }) { l -> ListingLine(l, { vm.select(l.id) }) }
        if (list?.isEmpty() == true) item { EmptyState(Icons.Rounded.SearchOff, stringResource(R.string.no_results), stringResource(R.string.radar_none_body)) }
        item { Panel(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.external_sources), style = MaterialTheme.typography.titleMedium); Text(stringResource(R.string.external_sources_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.imported_count, imported), style = MaterialTheme.typography.titleSmall)
            report?.let { r -> Text(stringResource(R.string.import_report, r.offers.size, r.rejectedLines.size) + (if (r.rejectedLines.any { it > 0 }) " (" + ltr(r.rejectedLines.take(8).joinToString(", ")) + ")" else ""), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
            Spacer(Modifier.height(8.dp)); SecondaryButton(stringResource(R.string.import_csv), { pick.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel")) }, Modifier.fillMaxWidth(), Icons.Rounded.UploadFile)
            TextButton({ Contact.share(ctx, PriceCsv.HEADER) }) { Text(stringResource(R.string.share_csv_header)) }; if (imported > 0) TextButton({ vm.clearImported() }) { Text(stringResource(R.string.clear_imported)) }
        } }
    }
}

@Composable
private fun Result(r: RadarResult, nav: Nav, modifier: Modifier) {
    val c = r.comparison; val s = c.stats
    LazyColumn(modifier, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ListingLine(r.reference, { nav.listing(r.reference.id) }) }
        if (r.reference.isDemo) item { Notice(stringResource(R.string.radar_demo)) }
        if (s != null) item { Panel(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.verified_offers, s.count), style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(14.dp)); RangeBar(s, c.referenceMillimes!!); Spacer(Modifier.height(10.dp))
            KeyValue(stringResource(R.string.lowest), money(s.lowest), strong = true, color = MaterialTheme.colorScheme.primary); KeyValue(stringResource(R.string.median), money(s.median)); KeyValue(stringResource(R.string.highest), money(s.highest)); KeyValue(stringResource(R.string.spread), money(s.spread)); KeyValue(stringResource(R.string.last_update), date(s.lastCollectedAt))
            Text(stringResource(R.string.coverage_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } } else item { Notice(stringResource(R.string.no_exact_match)) }
        if (!r.externalAvailable) item { Notice(stringResource(R.string.external_unavailable), tone = NoticeTone.WARNING, icon = Icons.Rounded.CloudOff) }
        items(c.offers, key = { it.offer.id }) { OfferCard(it, r.ratesDate) { id -> nav.listing(id) } }
        if (c.offers.isEmpty()) item { EmptyState(Icons.Rounded.Radar, stringResource(R.string.nothing_comparable), stringResource(R.string.nothing_comparable_body)) }
    }
}

@Composable
private fun RangeBar(s: ComparisonStats, ref: Long) {
    val track = MaterialTheme.colorScheme.surfaceVariant; val main = MaterialTheme.colorScheme.primary; val accent = MaterialTheme.colorScheme.tertiary; val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(Modifier.fillMaxWidth().height(26.dp)) {
        fun x(v: Long): Float { val f = if (s.spread == 0L) .5f else (v - s.lowest).toFloat() / s.spread; val m = 13.dp.toPx(); return m + (size.width - 2 * m) * (if (rtl) 1 - f else f) }
        drawRoundRect(track, Offset(0f, size.height / 2 - 5.dp.toPx()), Size(size.width, 10.dp.toPx()), CornerRadius(5.dp.toPx())); drawRect(main, Offset(x(s.median) - 1.5.dp.toPx(), 0f), Size(3.dp.toPx(), size.height)); drawCircle(accent, 11.dp.toPx(), Offset(x(ref), size.height / 2)); drawCircle(androidx.compose.ui.graphics.Color.White, 4.dp.toPx(), Offset(x(ref), size.height / 2))
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.SpaceBetween) { Text(stringResource(R.string.legend_ref), style = MaterialTheme.typography.labelSmall, color = accent); Text(stringResource(R.string.legend_median), style = MaterialTheme.typography.labelSmall, color = main) }
}

@Composable
private fun OfferCard(o: ComparedOffer, ratesDate: Long?, onListing: (String) -> Unit) {
    val ctx = LocalContext.current; val c = MaterialTheme.colorScheme
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) { Icon(if (o.offer.external) Icons.Rounded.Language else Icons.Rounded.Storefront, null, Modifier.size(18.dp), tint = c.onSurfaceVariant); Spacer(Modifier.width(6.dp)); Text(o.offer.source, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge); if (o.offer.isDemo) DemoTag() }
        Text(o.offer.title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(o.unitMillimes?.let(::money) ?: ltr(CurrencyConverter.format(o.offer.price, o.offer.currency)), style = MaterialTheme.typography.titleLarge)
                if (o.offer.currency != "TND") Text(if (o.unitMillimes != null && ratesDate != null) stringResource(R.string.original_price, ltr(CurrencyConverter.format(o.offer.price, o.offer.currency)), date(ratesDate)) else stringResource(R.string.no_rate_for_offer), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            val d = o.deltaMillimes
            if (d != null && d != 0L) Column(horizontalAlignment = Alignment.End) { Text(ltr((if (d > 0) "+" else "−") + Money.format(kotlin.math.abs(d))), style = MaterialTheme.typography.titleSmall, color = if (d < 0) c.primary else c.tertiary); o.deltaPercent?.let { Text(ltr((if (d > 0) "+" else "−") + Money.formatDecimal(it.abs(), 1) + " %"), style = MaterialTheme.typography.bodySmall) } }
        }
        Spacer(Modifier.height(8.dp))
        val strong = o.match.level <= MatchLevel.PROBABLE
        Tag(stringResource(o.match.level.label) + " · " + ltr("${o.match.score} %"), if (strong) c.primaryContainer else c.tertiaryContainer, if (strong) c.onPrimaryContainer else c.onTertiaryContainer)
        o.match.differences.forEach { (k, v) -> Text("• " + stringResource(k.label) + if (v.isNotBlank()) " (${ltr(v)})" else "", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
        val info = listOfNotNull(o.deliveryMillimes?.let { stringResource(R.string.delivery) + stringResource(R.string.colon) + if (it == 0L) stringResource(R.string.price_free) else money(it) } ?: if (o.offer.external) stringResource(R.string.delivery_unknown) else null, o.offer.warranty.ifBlank { null }?.let { stringResource(R.string.warranty) + stringResource(R.string.colon) + it }, stringResource(R.string.collected_on, date(o.offer.collectedAt)))
        Text(info.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        if (!o.offer.external) TextButton({ onListing(o.offer.id) }) { Text(stringResource(R.string.see_listing)) } else if (o.offer.url.isNotBlank()) TextButton({ if (!Contact.web(ctx, o.offer.url)) ctx.toast(R.string.no_app) }) { Text(stringResource(R.string.open_site)) }
    }
}
