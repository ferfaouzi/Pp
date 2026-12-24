package tn.tunisoum.app.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tn.tunisoum.app.R
import tn.tunisoum.app.ui.*
import tn.tunisoum.app.ui.components.*
import tn.tunisoum.domain.*
import java.math.BigDecimal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NegotiationSheet(l: Listing, onClose: () -> Unit, onSubmit: (Int, Long, String) -> Unit) =
    OfferSheet(stringResource(if (l.isMine) R.string.record_offer else R.string.make_offer), l, l.tiers.firstOrNull()?.minQty ?: 1, null, onClose, onSubmit)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OfferSheet(title: String, l: Listing?, startQty: Int, startUnit: Long?, onClose: () -> Unit, onSubmit: (Int, Long, String) -> Unit) {
    var qty by remember { mutableIntStateOf(startQty) }; var price by remember { mutableStateOf(startUnit?.let(Money::toInput).orEmpty()) }; var conditions by remember { mutableStateOf("") }
    val listed = if (l?.hasPrice == true && qty > 0) runCatching { Pricing.quote(l.priceMillimes!!, l.tiers, qty).unitMillimes }.getOrNull() else null
    val unit = Money.parse(price)?.takeIf { it > 0 }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (listed != null) KeyValue(stringResource(R.string.listed_price), money(listed))
            Text(stringResource(R.string.quantity), style = MaterialTheme.typography.titleSmall); QuantityStepper(qty, { qty = it })
            Field(price, { price = it }, stringResource(R.string.offer_unit), suffix = "DT", keyboard = KeyboardType.Decimal, error = if (price.isNotBlank() && unit == null) stringResource(R.string.invalid_amount) else null)
            if (listed != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(5, 10, 15, 20).forEach { p -> SuggestionChip({ price = Money.toInput(Calculators.discount(listed, BigDecimal(p))) }, { Text(ltr("−$p %")) }) } }
            Text(stringResource(R.string.quick_requests), style = MaterialTheme.typography.titleSmall)
            val quick = listOf(R.string.ask_delivery, R.string.ask_delay, R.string.ask_warranty, R.string.ask_invoice).map { stringResource(it) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { quick.forEach { q -> val on = q in conditions; FilterChip(on, { conditions = if (on) conditions.replace(q, "").replace("\n\n", "\n").trim() else (conditions.trim() + "\n" + q).trim() }, { Text(q) }) } }
            Field(conditions, { conditions = it }, stringResource(R.string.conditions), minLines = 2, maxLength = 500)
            val total = if (unit != null && qty > 0) runCatching { Math.multiplyExact(unit, qty.toLong()) }.getOrNull() else null
            if (total != null) Panel(Modifier.fillMaxWidth()) {
                KeyValue(stringResource(R.string.total), money(total), strong = true)
                if (listed != null && listed > unit!!) KeyValue(stringResource(R.string.saving_vs_listed), money((listed - unit) * qty), color = MaterialTheme.colorScheme.tertiary)
            }
            PrimaryButton(stringResource(R.string.save_offer), { onSubmit(qty, unit!!, conditions) }, Modifier.fillMaxWidth(), enabled = total != null)
        }
    }
}

@Composable
private fun statusTag(s: NegotiationStatus) { val c = MaterialTheme.colorScheme
    when (s) { NegotiationStatus.ACCEPTED -> Tag(stringResource(s.label), c.primary, c.onPrimary, Icons.Rounded.Check); NegotiationStatus.PENDING, NegotiationStatus.COUNTERED -> Tag(stringResource(s.label), c.primaryContainer, c.onPrimaryContainer); else -> Tag(stringResource(s.label)) }
}

@Composable
fun MessagesScreen(nav: Nav, vm: TradeViewModel = hiltViewModel()) {
    val negs by vm.negotiations.collectAsStateWithLifecycle(); val inq by vm.inquiries.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(stringResource(R.string.tab_messages), style = MaterialTheme.typography.headlineMedium) }
        item { Notice(stringResource(R.string.messages_note)) }
        val n = negs
        if (n != null && n.isEmpty() && inq.isEmpty()) item { EmptyState(Icons.Rounded.Forum, stringResource(R.string.no_messages), stringResource(R.string.no_messages_body), action = stringResource(R.string.tab_explore), onAction = { nav.tab("explore") }) }
        if (!n.isNullOrEmpty()) { item { Text(stringResource(R.string.negotiations), style = MaterialTheme.typography.titleLarge) }
            items(n, key = { it.id }) { g -> Panel(Modifier.fillMaxWidth(), onClick = { nav.negotiation(g.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) { statusTag(g.status); Spacer(Modifier.weight(1f)); Text(date(g.updatedAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text(g.listingTitle, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 6.dp), maxLines = 2)
                Text(ltr("${g.last.quantity} × ${Money.format(g.last.unitMillimes)} = ${Money.format(g.last.totalMillimes)}"), style = MaterialTheme.typography.bodyMedium)
            } } }
        if (inq.isNotEmpty()) { item { Text(stringResource(R.string.prepared_requests), style = MaterialTheme.typography.titleLarge) }
            items(inq, key = { it.id }) { q -> Panel(Modifier.fillMaxWidth(), onClick = { nav.listing(q.listingId) }) {
                Row(verticalAlignment = Alignment.CenterVertically) { Tag(stringResource(q.kind.label)); Spacer(Modifier.weight(1f)); Text(date(q.createdAt), style = MaterialTheme.typography.bodySmall); IconButton({ vm.deleteInquiry(q.id) }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.delete)) } }
                Text(q.message, style = MaterialTheme.typography.bodyMedium, maxLines = 5)
            } } }
    }
}

@Composable
fun NegotiationScreen(id: String, nav: Nav, vm: TradeViewModel = hiltViewModel()) {
    val n by remember(id) { vm.observe(id) }.collectAsStateWithLifecycle(null); val g = n
    val listing by remember(g?.listingId) { vm.listing(g?.listingId.orEmpty()) }.collectAsStateWithLifecycle(null)
    var sheetFor by remember { mutableStateOf<Party?>(null) }; var accept by remember { mutableStateOf(false) }; var menu by remember { mutableStateOf(false) }; val ctx = LocalContext.current
    AppScreen(stringResource(R.string.negotiation), { nav.back() }, actions = { if (g != null) IconButton({ menu = true }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.delete)) } }) { pad ->
        if (g == null) return@AppScreen
        val mine = g.last.by == g.iAm; val other = g.iAm.other()
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { listing?.let { ListingLine(it, { nav.listing(it.id) }) } ?: Text(g.listingTitle, style = MaterialTheme.typography.titleMedium) }
            item { Panel(Modifier.fillMaxWidth()) {
                statusTag(g.status); Spacer(Modifier.height(6.dp))
                g.initialUnitMillimes?.let { KeyValue(stringResource(R.string.listed_price), money(it)) }
                KeyValue(stringResource(R.string.last_offer), money(g.last.unitMillimes)); KeyValue(stringResource(R.string.quantity), "${g.last.quantity}"); KeyValue(stringResource(R.string.total), money(g.last.totalMillimes), strong = true)
                g.savingsMillimes?.takeIf { it > 0 }?.let { KeyValue(stringResource(R.string.saving_vs_listed), money(it), color = MaterialTheme.colorScheme.tertiary) }
                if (g.status.isOpen) KeyValue(stringResource(R.string.valid_until), date(g.expiresAt))
            } }
            if (g.status == NegotiationStatus.ACCEPTED) item { Notice(stringResource(R.string.accepted_note), icon = Icons.Rounded.Handshake) }
            item { Text(stringResource(R.string.history), style = MaterialTheme.typography.titleMedium) }
            items(g.offers.size) { i -> val o = g.offers[i]; val me = o.by == g.iAm
                Box(Modifier.fillMaxWidth(), if (me) Alignment.CenterEnd else Alignment.CenterStart) {
                    Surface(Modifier.fillMaxWidth(.84f), shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (me) 18.dp else 4.dp, bottomEnd = if (me) 4.dp else 18.dp), color = if (me) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer, border = if (me) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                        Column(Modifier.padding(14.dp)) {
                            Text(stringResource(if (me) R.string.me else if (o.by == Party.SELLER) R.string.seller else R.string.buyer) + " · " + dateTime(o.at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(ltr("${o.quantity} × ${Money.format(o.unitMillimes)}"), style = MaterialTheme.typography.titleMedium); if (o.conditions.isNotBlank()) Text(o.conditions, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            if (g.status.isOpen || g.status == NegotiationStatus.ACCEPTED) item {
                val msg = offerMessage(g); val phone = listing?.takeIf { !it.isMine }?.phone.orEmpty()
                if (mine || g.status == NegotiationStatus.ACCEPTED) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.send_offer), style = MaterialTheme.typography.titleMedium)
                    if (listing?.isDemo == true) Notice(stringResource(R.string.demo_no_phone))
                    SendButtons(listing?.takeIf { !it.isMine }?.whatsapp?.ifBlank { phone }.orEmpty(), phone, msg) { open -> if (!open()) ctx.toast(R.string.no_app) }
                }
            }
            if (g.status.isOpen) item { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val actor = if (mine) other else g.iAm
                Text(stringResource(if (!mine) R.string.your_answer else if (other == Party.SELLER) R.string.seller_answered else R.string.buyer_answered), style = MaterialTheme.typography.titleMedium)
                if (mine) Text(stringResource(R.string.record_answer_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PrimaryButton(stringResource(if (mine) R.string.they_accepted else R.string.accept), { accept = true }, Modifier.fillMaxWidth(), Icons.Rounded.Check)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton(stringResource(R.string.counter_offer), { sheetFor = actor }, Modifier.weight(1f)); SecondaryButton(stringResource(if (mine) R.string.they_refused else R.string.refuse), { vm.refuse(g, actor) }, Modifier.weight(1f))
                }
                TextButton({ vm.cancel(g) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel_negotiation)) }
                if (accept) ConfirmDialog(stringResource(R.string.confirm_deal), stringResource(R.string.confirm_deal_body, g.last.quantity, money(g.last.unitMillimes), money(g.last.totalMillimes)), stringResource(R.string.confirm), { accept = false }) { vm.accept(g, actor) }
            } }
        }
        sheetFor?.let { p -> OfferSheet(stringResource(R.string.counter_offer), listing, g.last.quantity, g.last.unitMillimes, { sheetFor = null }) { q, u, c -> vm.counter(g, p, q, u, c) { sheetFor = null } } }
        if (menu) ConfirmDialog(stringResource(R.string.delete_negotiation), stringResource(R.string.delete_negotiation_body), stringResource(R.string.delete), { menu = false }) { vm.delete(g) { nav.back() } }
    }
}

@Composable
private fun offerMessage(g: Negotiation): String {
    val colon = stringResource(R.string.colon)
    return listOfNotNull(stringResource(if (g.status == NegotiationStatus.ACCEPTED) R.string.msg_accept else R.string.msg_offer, g.listingTitle), stringResource(R.string.quantity) + colon + g.last.quantity,
        stringResource(R.string.unit_price) + colon + Money.format(g.last.unitMillimes), stringResource(R.string.total) + colon + Money.format(g.last.totalMillimes), g.last.conditions.ifBlank { null }).joinToString("\n")
}
