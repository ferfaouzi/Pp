package tn.tunisoum.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tn.tunisoum.app.R
import tn.tunisoum.app.data.RefreshResult
import tn.tunisoum.app.ui.*
import tn.tunisoum.app.ui.components.*
import tn.tunisoum.app.util.Contact
import tn.tunisoum.domain.*
import java.math.BigDecimal

@Composable
fun ConverterScreen(vm: AppViewModel, nav: Nav) {
    val table by vm.rateTable.collectAsStateWithLifecycle(); val refreshing by vm.refreshing.collectAsStateWithLifecycle(); val outcome by vm.refreshResult.collectAsStateWithLifecycle(); val online by vm.online.collectAsStateWithLifecycle()
    var amount by rememberSaveable { mutableStateOf("1000") }; var from by rememberSaveable { mutableStateOf("TND") }; var to by rememberSaveable { mutableStateOf("EUR") }
    val lang = lang(); val ctx = LocalContext.current; val value = Money.parseDecimal(amount); val t = table
    AppScreen(stringResource(R.string.converter), { nav.back() }) { pad -> Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Field(amount, { amount = it }, stringResource(R.string.amount), suffix = Currencies[from]?.symbol, keyboard = KeyboardType.Decimal, maxLength = 15, error = if (amount.isNotBlank() && value == null) stringResource(R.string.invalid_amount) else null)
        val name: @Composable (CurrencyInfo) -> String = { ltr(it.code) + " · " + it.name(lang) }
        SelectField(stringResource(R.string.currency_from), Currencies[from], Currencies.all, name, { from = it.code })
        FilledTonalIconButton({ val f = from; from = to; to = f }, Modifier.align(Alignment.CenterHorizontally).size(52.dp)) { Icon(Icons.Rounded.SwapVert, stringResource(R.string.swap)) }
        SelectField(stringResource(R.string.currency_to), Currencies[to], Currencies.all, name, { to = it.code })
        if (t == null) Notice(stringResource(R.string.no_rates), tone = NoticeTone.WARNING, icon = Icons.Rounded.CloudOff)
        else {
            val result = value?.let { CurrencyConverter.convert(t, it, from, to) }
            Panel(Modifier.fillMaxWidth(), MaterialTheme.colorScheme.primaryContainer) {
                if (value != null) Text(ltr(CurrencyConverter.format(value, from)) + " =", style = MaterialTheme.typography.bodyLarge)
                Text(result?.let { ltr(CurrencyConverter.format(it, to)) } ?: "—", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
                CurrencyConverter.rate(t, from, to)?.let { Text(ltr("1 $from = ${it.round(java.math.MathContext(6)).stripTrailingZeros().toPlainString()} $to"), style = MaterialTheme.typography.bodyMedium) } ?: Text(stringResource(R.string.rate_missing))
            }
            Text(stringResource(if (online) R.string.rate_of else R.string.rate_of_offline, dateTime(t.publishedAtMillis)), style = MaterialTheme.typography.bodyMedium)
        }
        SecondaryButton(stringResource(if (refreshing) R.string.refreshing else R.string.refresh_rates), { vm.refreshRates() }, Modifier.fillMaxWidth(), Icons.Rounded.Refresh, enabled = !refreshing)
        if (outcome == RefreshResult.FAILED && !refreshing) Text(stringResource(R.string.refresh_failed), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.rate_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton({ Contact.web(ctx, "https://www.exchangerate-api.com") }) { Text(ltr("Rates By Exchange Rate API"), style = MaterialTheme.typography.bodySmall) }
    } }
}

private fun percent(s: String): BigDecimal? = Money.parseDecimal(s.ifBlank { "0" })?.takeIf { it <= BigDecimal(100) }

@Composable
fun CalculatorsScreen(nav: Nav) = AppScreen(stringResource(R.string.calculators), { nav.back() }) { pad ->
    Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).imePadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) { QuoteCalc(); MarginCalc(); LotCalc(); DiffCalc() }
}

@Composable
private fun CalcCard(title: Int, content: @Composable ColumnScope.() -> Unit) = Panel(Modifier.fillMaxWidth()) { Text(stringResource(title), style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(8.dp)); content() }
@Composable private fun Amount(v: String, set: (String) -> Unit, label: Int, modifier: Modifier = Modifier, suffix: String = "DT") = Field(v, set, stringResource(label), modifier, suffix = suffix, keyboard = KeyboardType.Decimal, maxLength = 15, error = if (v.isNotBlank() && Money.parseDecimal(v) == null) stringResource(R.string.invalid_amount) else null)

@Composable
private fun QuoteCalc() = CalcCard(R.string.calc_quote) {
    var unit by rememberSaveable { mutableStateOf("") }; var qty by rememberSaveable { mutableIntStateOf(1) }; var disc by rememberSaveable { mutableStateOf("") }; var vat by rememberSaveable { mutableStateOf("") }; var trans by rememberSaveable { mutableStateOf("") }
    Amount(unit, { unit = it }, R.string.unit_price); QuantityStepper(qty, { qty = it }, Modifier.padding(vertical = 8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Amount(disc, { disc = it }, R.string.discount, Modifier.weight(1f), "%"); Amount(vat, { vat = it }, R.string.vat, Modifier.weight(1f), "%") }
    Amount(trans, { trans = it }, R.string.transport_cost)
    val u = Money.parse(unit); val d = percent(disc); val v = percent(vat); val t = Money.parse(trans.ifBlank { "0" })
    val r = if (u != null && d != null && v != null && t != null && qty > 0) runCatching { Calculators.quoteTotal(u, qty, d, v, t) }.getOrNull() else null
    if (r != null) { KeyValue(stringResource(R.string.subtotal), money(r.goods)); if (r.discount > 0) KeyValue(stringResource(R.string.discount), money(-r.discount)); if (r.vat > 0) KeyValue(stringResource(R.string.vat), money(r.vat)); if (r.transport > 0) KeyValue(stringResource(R.string.transport_cost), money(r.transport)); KeyValue(stringResource(R.string.total), money(r.total), strong = true, color = MaterialTheme.colorScheme.primary) }
}
@Composable
private fun MarginCalc() = CalcCard(R.string.calc_margin) {
    var cost by rememberSaveable { mutableStateOf("") }; var sale by rememberSaveable { mutableStateOf("") }; Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Amount(cost, { cost = it }, R.string.cost_price, Modifier.weight(1f)); Amount(sale, { sale = it }, R.string.sale_price, Modifier.weight(1f)) }
    val c = Money.parse(cost); val s = Money.parse(sale); if (c != null && s != null) { KeyValue(stringResource(R.string.gross_margin), money(s - c), strong = true); Calculators.marginPercent(c, s)?.let { KeyValue(stringResource(R.string.margin_rate), ltr(Money.formatDecimal(it, 1) + " %")) } }
}
@Composable
private fun LotCalc() = CalcCard(R.string.calc_lot) {
    var lot by rememberSaveable { mutableStateOf("") }; var n by rememberSaveable { mutableIntStateOf(12) }; Amount(lot, { lot = it }, R.string.lot_price); Text(stringResource(R.string.units_per_lot), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp)); QuantityStepper(n, { n = it }, Modifier.padding(vertical = 6.dp))
    Money.parse(lot)?.takeIf { n > 0 }?.let { KeyValue(stringResource(R.string.unit_price), money(Calculators.unitPrice(it, n)), strong = true) }
}
@Composable
private fun DiffCalc() = CalcCard(R.string.calc_diff) {
    var a by rememberSaveable { mutableStateOf("") }; var b by rememberSaveable { mutableStateOf("") }; Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Amount(a, { a = it }, R.string.offer_a, Modifier.weight(1f)); Amount(b, { b = it }, R.string.offer_b, Modifier.weight(1f)) }
    val x = Money.parse(a); val y = Money.parse(b); if (x != null && y != null && x > 0) { KeyValue(stringResource(R.string.difference), money(y - x), strong = true); KeyValue(stringResource(R.string.gap_percent), ltr(Money.formatDecimal(Calculators.percentChange(y - x, x), 1) + " %")) }
}
