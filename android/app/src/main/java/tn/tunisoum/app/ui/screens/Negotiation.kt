package tn.tunisoum.app.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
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
import kotlinx.coroutines.flow.map
import tn.tunisoum.app.R
import tn.tunisoum.app.data.NegotiationRow
import tn.tunisoum.app.data.Outcome
import tn.tunisoum.app.ui.*
import tn.tunisoum.app.ui.components.*
import tn.tunisoum.domain.*
import java.math.BigDecimal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NegotiationSheet(l: Listing, onClose: () -> Unit, onSubmit: (Int, Long, String) -> Unit) =
    OfferSheet(stringResource(if (l.isMine) R.string.record_offer else R.string.make_offer), l, l.minQuantity, null, onClose, !l.isMine && !l.isDemo, onSubmit)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OfferSheet(title: String, l: Listing?, startQty: Int, startUnit: Long?, onClose: () -> Unit, remote: Boolean = false, onSubmit: (Int, Long, String) -> Unit) {
    var qty by remember { mutableIntStateOf(startQty) }; var price by remember { mutableStateOf(startUnit?.let(Money::toInput).orEmpty()) }; var conditions by remember { mutableStateOf("") }
    val listed = if (l?.hasPrice == true && qty > 0) runCatching { Pricing.quote(l.priceMillimes!!, l.tiers, qty).unitMillimes }.getOrNull() else null
    val unit = Money.parse(price)?.takeIf { it > 0 }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (listed != null) KeyValue(stringResource(R.string.listed_price), money(listed))
            Text(stringResource(R.string.quantity), style = MaterialTheme.typography.titleSmall); QuantityStepper(qty, { qty = it }); if (remote && l != null && qty < l.minQuantity) Text(stringResource(R.string.err_below_minimum), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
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
            PrimaryButton(stringResource(if (remote) R.string.send_offer_online else R.string.save_offer), { onSubmit(qty, unit!!, conditions) }, Modifier.fillMaxWidth(), enabled = total != null)
        }
    }
}

@Composable
private fun statusTag(s: NegotiationStatus) { val c = MaterialTheme.colorScheme
    when (s) { NegotiationStatus.ACCEPTED -> Tag(stringResource(s.label), c.primary, c.onPrimary, Icons.Rounded.Check); NegotiationStatus.PENDING, NegotiationStatus.COUNTERED -> Tag(stringResource(s.label), c.primaryContainer, c.onPrimaryContainer); else -> Tag(stringResource(s.label)) }
}

@Composable
fun SignInCard(text: String, nav: Nav) = Panel(Modifier.fillMaxWidth(), MaterialTheme.colorScheme.primaryContainer) { Text(text, style = MaterialTheme.typography.bodyLarge); Spacer(Modifier.height(10.dp)); PrimaryButton(stringResource(R.string.sign_in), { nav.login() }, Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.Login) }

@Composable
fun MessagesScreen(nav: Nav, vm: TradeViewModel = hiltViewModel()) {
    val negs by vm.negotiations.collectAsStateWithLifecycle(); val inq by vm.inquiries.collectAsStateWithLifecycle(); val chats by vm.conversations.collectAsStateWithLifecycle(); val orders by vm.orders.collectAsStateWithLifecycle(); val server = LocalServer.current
    LaunchedEffect(server.signedIn) { if (server.signedIn) vm.refresh() }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(stringResource(R.string.tab_messages), style = MaterialTheme.typography.headlineMedium) }
        if (!server.configured) item { Notice(stringResource(R.string.messages_note)) } else if (!server.signedIn) item { SignInCard(stringResource(R.string.need_account), nav) }
        val n = negs
        if (n != null && n.isEmpty() && inq.isEmpty() && chats.isEmpty() && orders.isEmpty()) item { EmptyState(Icons.Rounded.Forum, stringResource(R.string.no_messages), stringResource(if (server.configured) R.string.no_conversations_body else R.string.no_messages_body), action = stringResource(R.string.tab_explore), onAction = { nav.tab("explore") }) }
        if (chats.isNotEmpty()) { item { Text(stringResource(R.string.conversations), style = MaterialTheme.typography.titleLarge) }
            items(chats, key = { "c" + it.id }) { c -> ConversationLine(c) { nav.conversation(c.id) } } }
        val open = orders.filter { it.status.isOpen }
        if (open.isNotEmpty()) { item { Row(verticalAlignment = Alignment.CenterVertically) { Text(stringResource(R.string.orders), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge); TextButton({ nav.open("orders") }) { Text(stringResource(R.string.see_all)) } } }
            items(open, key = { "o" + it.id }) { o -> OrderLine(o) { nav.order(o.id) } } }
        if (!n.isNullOrEmpty()) { item { Text(stringResource(R.string.negotiations), style = MaterialTheme.typography.titleLarge) }
            items(n, key = { it.negotiation.id }) { r -> val g = r.negotiation; Panel(Modifier.fillMaxWidth(), onClick = { nav.negotiation(g.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) { statusTag(g.status); if (!r.remote) { Spacer(Modifier.width(6.dp)); Tag(stringResource(R.string.notebook)) }; Spacer(Modifier.weight(1f)); Text(date(g.updatedAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text(natural(g.listingTitle), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 6.dp), maxLines = 2)
                Text(ltr("${g.last.quantity} × ${Money.format(g.last.unitMillimes)} = ${Money.format(g.last.totalMillimes)}"), style = MaterialTheme.typography.bodyMedium)
                if (r.remote && g.status.isOpen) Text(if (g.last.by == g.iAm) stringResource(R.string.waiting_answer, natural(r.peerName)) else stringResource(R.string.your_answer), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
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
    // Vide tant que la base n'a pas répondu ; ensuite, null veut vraiment dire « introuvable ».
    val loaded by remember(id) { vm.observe(id).map { listOf(it) } }.collectAsStateWithLifecycle(emptyList()); val row = loaded.firstOrNull(); val g = row?.negotiation
    val listing by remember(g?.listingId) { vm.listing(g?.listingId.orEmpty()) }.collectAsStateWithLifecycle(null); val busy by vm.busy.collectAsStateWithLifecycle()
    var sheetFor by remember { mutableStateOf<Party?>(null) }; var accept by remember { mutableStateOf(false) }; var menu by remember { mutableStateOf(false) }; var ordering by remember { mutableStateOf(false) }; val ctx = LocalContext.current
    fun check(r: Outcome<String>, ok: (String) -> Unit = {}) { when (r) { is Outcome.Ok -> ok(r.value); is Outcome.Failed -> { ctx.toast(errorText(r.code)); if (r.code == Outcome.SIGNED_OUT) nav.login() } } }
    AppScreen(stringResource(R.string.negotiation), { nav.back() }, actions = { if (row?.remote == false) IconButton({ menu = true }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.delete)) } }) { pad ->
        if (row == null || g == null) { if (loaded.isNotEmpty()) EmptyState(Icons.Rounded.SearchOff, stringResource(R.string.negotiation_missing), stringResource(R.string.negotiation_missing_body), Modifier.padding(pad), stringResource(R.string.back), { nav.back() }); return@AppScreen }
        val mine = g.last.by == g.iAm; val other = g.iAm.other()
        LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { listing?.let { ListingLine(it, { nav.listing(it.id) }) } ?: Text(natural(g.listingTitle), style = MaterialTheme.typography.titleMedium) }
            if (!row.remote) item { Notice(stringResource(R.string.notebook_note)) }
            item { Panel(Modifier.fillMaxWidth()) {
                statusTag(g.status); Spacer(Modifier.height(6.dp))
                if (row.remote) KeyValue(stringResource(if (g.iAm == Party.BUYER) R.string.seller else R.string.buyer), row.peerName)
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
                            Text(ltr("${o.quantity} × ${Money.format(o.unitMillimes)}"), style = MaterialTheme.typography.titleMedium); if (o.conditions.isNotBlank()) Text(natural(o.conditions), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            if (row.remote) item { RemoteActions(row, mine, busy, { accept = true }, { sheetFor = g.iAm }, { vm.refuse(row, g.iAm, ::check) }, { vm.cancel(row, ::check) }, { vm.discuss(g.listingId) { r -> check(r) { nav.conversation(it) } } }, { row.orderId?.let(nav::order) ?: run { ordering = true } }) }
            else {
                if (g.status.isOpen || g.status == NegotiationStatus.ACCEPTED) item {
                    val msg = offerMessage(g)
                    if (mine || g.status == NegotiationStatus.ACCEPTED) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.send_offer), style = MaterialTheme.typography.titleMedium)
                        if (listing?.isDemo == true) Notice(stringResource(R.string.demo_no_phone))
                        SendButtons("", "", msg) { open -> if (!open()) ctx.toast(R.string.no_app) }
                    }
                }
                if (g.status.isOpen) item { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val actor = if (mine) other else g.iAm
                    Text(stringResource(if (!mine) R.string.your_answer else if (other == Party.SELLER) R.string.seller_answered else R.string.buyer_answered), style = MaterialTheme.typography.titleMedium)
                    if (mine) Text(stringResource(R.string.record_answer_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    PrimaryButton(stringResource(if (mine) R.string.they_accepted else R.string.accept), { accept = true }, Modifier.fillMaxWidth(), Icons.Rounded.Check)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SecondaryButton(stringResource(R.string.counter_offer), { sheetFor = actor }, Modifier.weight(1f)); SecondaryButton(stringResource(if (mine) R.string.they_refused else R.string.refuse), { vm.refuse(row, actor, ::check) }, Modifier.weight(1f))
                    }
                    TextButton({ vm.cancel(row, ::check) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel_negotiation)) }
                } }
            }
        }
        if (accept) ConfirmDialog(stringResource(R.string.confirm_deal), stringResource(R.string.confirm_deal_body, g.last.quantity, money(g.last.unitMillimes), money(g.last.totalMillimes)), stringResource(R.string.confirm), { accept = false }) { vm.accept(row, if (mine) other else g.iAm, ::check) }
        sheetFor?.let { p -> OfferSheet(stringResource(R.string.counter_offer), listing, g.last.quantity, g.last.unitMillimes, { sheetFor = null }, row.remote) { q, u, c -> vm.counter(row, p, q, u, c) { r -> check(r) { sheetFor = null } } } }
        if (menu) ConfirmDialog(stringResource(R.string.delete_negotiation), stringResource(R.string.delete_negotiation_body), stringResource(R.string.delete), { menu = false }) { vm.delete(row) { nav.back() } }
        if (ordering) OrderSheet(row, busy, { ordering = false }) { req -> vm.order(g.id, req) { r -> check(r) { ordering = false; nav.order(it) } } }
    }
}

/** Négociation par le serveur : chacun ne répond que pour lui-même. */
@Composable
private fun RemoteActions(row: NegotiationRow, waiting: Boolean, busy: Boolean, onAccept: () -> Unit, onCounter: () -> Unit, onRefuse: () -> Unit, onCancel: () -> Unit, onDiscuss: () -> Unit, onOrder: () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val g = row.negotiation
    if (g.status.isOpen && waiting) Notice(stringResource(R.string.waiting_answer, natural(row.peerName)), icon = Icons.Rounded.HourglassEmpty)
    if (g.status.isOpen && !waiting) {
        Text(stringResource(R.string.your_answer), style = MaterialTheme.typography.titleMedium)
        PrimaryButton(stringResource(R.string.accept), onAccept, Modifier.fillMaxWidth(), Icons.Rounded.Check, !busy)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { SecondaryButton(stringResource(R.string.counter_offer), onCounter, Modifier.weight(1f), enabled = !busy); SecondaryButton(stringResource(R.string.refuse), onRefuse, Modifier.weight(1f), enabled = !busy) }
    }
    if (row.orderId != null) PrimaryButton(stringResource(R.string.view_order), onOrder, Modifier.fillMaxWidth(), Icons.Rounded.Inventory2)
    else if (g.status == NegotiationStatus.ACCEPTED && g.iAm == Party.BUYER) PrimaryButton(stringResource(R.string.place_order), onOrder, Modifier.fillMaxWidth(), Icons.Rounded.Inventory2, !busy)
    if (g.iAm == Party.BUYER) SecondaryButton(stringResource(R.string.discuss), onDiscuss, Modifier.fillMaxWidth(), Icons.Rounded.Forum, !busy)
    if (g.status.isOpen) TextButton(onCancel, Modifier.fillMaxWidth(), enabled = !busy) { Text(stringResource(R.string.cancel_negotiation)) }
}

@Composable
private fun offerMessage(g: Negotiation): String {
    val colon = stringResource(R.string.colon)
    return listOfNotNull(stringResource(if (g.status == NegotiationStatus.ACCEPTED) R.string.msg_accept else R.string.msg_offer, g.listingTitle), stringResource(R.string.quantity) + colon + g.last.quantity,
        stringResource(R.string.unit_price) + colon + Money.format(g.last.unitMillimes), stringResource(R.string.total) + colon + Money.format(g.last.totalMillimes), g.last.conditions.ifBlank { null }).joinToString("\n")
}
