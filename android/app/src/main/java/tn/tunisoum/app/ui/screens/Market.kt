package tn.tunisoum.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import tn.tunisoum.app.R
import tn.tunisoum.app.data.*
import tn.tunisoum.app.ui.*
import tn.tunisoum.app.ui.components.*
import tn.tunisoum.domain.*
import java.util.Locale

// --- Connexion

@Composable
fun LoginScreen(app: AppViewModel, nav: Nav, vm: LoginViewModel = hiltViewModel()) {
    val step by vm.step.collectAsStateWithLifecycle(); val email by vm.email.collectAsStateWithLifecycle(); val name by vm.name.collectAsStateWithLifecycle(); val busy by vm.busy.collectAsStateWithLifecycle(); val error by vm.error.collectAsStateWithLifecycle(); val settings by app.settings.collectAsStateWithLifecycle()
    // Le mot de passe reste en mémoire : il n'est jamais enregistré, ni par l'application, ni dans l'état sauvegardé par Android.
    var password by remember { mutableStateOf("") }; var code by rememberSaveable { mutableStateOf("") }; val ctx = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { nav.back() }
    LaunchedEffect(step) { if (step == LoginViewModel.Step.DONE) {
        // Demandée une seule fois, au moment où elle devient utile.
        if (Build.VERSION.SDK_INT >= 33 && !Notifications.allowed(ctx) && settings?.askedNotifications == false) { app.notificationsAsked(); permission.launch(Manifest.permission.POST_NOTIFICATIONS) } else nav.back()
    } }
    val title = stringResource(when (step) { LoginViewModel.Step.SIGN_UP -> R.string.create_account; LoginViewModel.Step.RECOVER, LoginViewModel.Step.RESET -> R.string.forgot_password; else -> R.string.sign_in })
    AppScreen(title, { if (step == LoginViewModel.Step.SIGN_IN || step == LoginViewModel.Step.DONE) nav.back() else vm.go(LoginViewModel.Step.SIGN_IN) }) { pad -> Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).imePadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        @Composable fun mail() = Field(email, { vm.email.value = it }, stringResource(R.string.email), hint = "nom@exemple.tn", keyboard = KeyboardType.Email, maxLength = 200)
        @Composable fun link(text: Int, to: LoginViewModel.Step) = TextButton({ vm.go(to) }, Modifier.fillMaxWidth(), enabled = !busy) { Text(stringResource(text)) }
        val ready = !busy && email.isNotBlank()
        when (step) {
            LoginViewModel.Step.SIGN_IN, LoginViewModel.Step.DONE -> {
                Text(stringResource(R.string.sign_in_title), style = MaterialTheme.typography.headlineSmall); Text(stringResource(R.string.sign_in_body), style = MaterialTheme.typography.bodyLarge)
                mail(); PasswordField(password, { password = it }, stringResource(R.string.password))
                PrimaryButton(stringResource(R.string.sign_in), { vm.signIn(password) }, Modifier.fillMaxWidth(), Icons.Rounded.Check, ready && password.isNotEmpty())
                SecondaryButton(stringResource(R.string.create_account), { vm.go(LoginViewModel.Step.SIGN_UP) }, Modifier.fillMaxWidth(), Icons.Rounded.PersonAdd, !busy)
                link(R.string.forgot_password, LoginViewModel.Step.RECOVER)
            }
            LoginViewModel.Step.SIGN_UP -> {
                Text(stringResource(R.string.create_account_body), style = MaterialTheme.typography.bodyLarge)
                Field(name, { vm.name.value = it }, stringResource(R.string.name_or_shop), maxLength = 80); mail(); PasswordField(password, { password = it }, stringResource(R.string.password), stringResource(R.string.password_help))
                PrimaryButton(stringResource(R.string.create_account), { vm.signUp(password) }, Modifier.fillMaxWidth(), Icons.Rounded.PersonAdd, ready && password.isNotEmpty() && name.trim().length >= 2)
                link(R.string.have_account, LoginViewModel.Step.SIGN_IN)
            }
            LoginViewModel.Step.RECOVER -> {
                Text(stringResource(R.string.recover_body), style = MaterialTheme.typography.bodyLarge); mail()
                PrimaryButton(stringResource(R.string.send_code), { vm.recover() }, Modifier.fillMaxWidth(), Icons.Rounded.Email, ready); link(R.string.have_code, LoginViewModel.Step.RESET)
            }
            LoginViewModel.Step.RESET -> {
                Text(stringResource(R.string.recover_sent, ltr(email.trim())), style = MaterialTheme.typography.bodyLarge); if (email.isBlank()) mail()
                Field(code, { code = it }, stringResource(R.string.code_label), keyboard = KeyboardType.Number, maxLength = 10); PasswordField(password, { password = it }, stringResource(R.string.new_password), stringResource(R.string.password_help))
                PrimaryButton(stringResource(R.string.save), { vm.reset(code, password) }, Modifier.fillMaxWidth(), Icons.Rounded.Check, ready && code.length >= 6 && password.isNotEmpty())
                Notice(stringResource(R.string.code_warning), tone = NoticeTone.WARNING, icon = Icons.Rounded.Shield)
            }
        }
        error?.let { Notice(stringResource(errorText(it)), tone = NoticeTone.WARNING) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    } }
}

@Composable
fun PasswordScreen(app: AppViewModel, nav: Nav) {
    var old by remember { mutableStateOf("") }; var new by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<String?>(null) }; val ctx = LocalContext.current
    AppScreen(stringResource(R.string.change_password), { nav.back() }) { pad -> Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).imePadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PasswordField(old, { old = it }, stringResource(R.string.old_password)); PasswordField(new, { new = it }, stringResource(R.string.new_password), stringResource(R.string.password_help))
        error?.let { Notice(stringResource(errorText(it)), tone = NoticeTone.WARNING) }
        PrimaryButton(stringResource(R.string.save), { if (!LoginViewModel.strong(new)) error = "weak_password" else { busy = true; app.changePassword(old, new) { r -> busy = false; if (r is Outcome.Failed) error = r.code else { ctx.toast(R.string.done_ok); nav.back() } } } }, Modifier.fillMaxWidth(), Icons.Rounded.Check, !busy && old.isNotEmpty() && new.isNotEmpty())
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    } }
}

@Composable
fun NotificationsScreen(app: AppViewModel, nav: Nav) {
    val list by app.notifications.collectAsStateWithLifecycle()
    // « Lu » quand la personne quitte l'écran : ce qui est nouveau reste visible pendant la lecture.
    DisposableEffect(Unit) { onDispose { app.readNotifications() } }
    AppScreen(stringResource(R.string.notifications), { nav.back() }) { pad ->
        if (list.isEmpty()) EmptyState(Icons.Rounded.NotificationsNone, stringResource(R.string.no_notifications), stringResource(R.string.no_notifications_body), Modifier.padding(pad))
        else LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(list, key = { it.id }) { n ->
            val (title, icon) = when (n.type) { EventType.MESSAGE -> R.string.notif_message to Icons.Rounded.Forum; EventType.NEGOTIATION -> R.string.notif_negotiation to Icons.Rounded.Handshake; EventType.ORDER -> R.string.notif_order to Icons.Rounded.Inventory2; EventType.LISTING -> R.string.notif_listing to Icons.Rounded.Sell; EventType.ACCOUNT -> R.string.notif_account to Icons.Rounded.Person }
            Panel(Modifier.fillMaxWidth(), if (n.read) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.primaryContainer, { Notifications.target(n.type, n.ref)?.let(nav::go) }) { Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) { Text(stringResource(title), style = MaterialTheme.typography.titleSmall); Text(natural(n.title), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(dateTime(n.at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } }
        } }
    }
}

// --- Conversations

@Composable
fun ConversationLine(c: Conversation, onClick: () -> Unit) = Panel(Modifier.fillMaxWidth(), onClick = onClick) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(natural(c.peerName), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = if (c.unread > 0) FontWeight.Bold else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (c.unread > 0) Badge { Text("${c.unread}") }; Spacer(Modifier.width(8.dp)); Text(date(c.lastAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(natural(c.listingTitle), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(natural(c.lastMessage).ifBlank { stringResource(R.string.photo_message) }, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
}

@Composable
fun ChatScreen(nav: Nav, vm: ChatViewModel = hiltViewModel()) {
    val conversation by vm.conversation.collectAsStateWithLifecycle(); val messages by vm.messages.collectAsStateWithLifecycle(); val base by vm.base.collectAsStateWithLifecycle(); val importing by vm.importing.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }; var menu by remember { mutableStateOf(false) }; var report by remember { mutableStateOf(false) }; var block by remember { mutableStateOf(false) }; var photo by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val c = conversation
    LifecycleResumeEffect(Unit) { val job = scope.launch { vm.keepRead() }; onPauseOrDispose { job.cancel() } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) vm.sendPhoto(u) { ctx.toast(R.string.photo_unreadable) } }
    AppScreen(c?.peerName.orEmpty(), { nav.back() }, actions = {
        IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more)) }
        DropdownMenu(menu, { menu = false }) {
            if (c != null) DropdownMenuItem({ Text(stringResource(R.string.see_seller)) }, { menu = false; nav.seller(c.peerId) })
            DropdownMenuItem({ Text(stringResource(R.string.report_user)) }, { menu = false; report = true })
            DropdownMenuItem({ Text(stringResource(if (c?.blocked == true) R.string.unblock else R.string.block)) }, { menu = false; if (c?.blocked == true) vm.block(false) { if (it is Outcome.Failed) ctx.toast(errorText(it.code)) } else block = true })
        }
    }, bottomBar = {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            if (c?.blocked == true) Text(stringResource(R.string.chat_blocked), Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp), style = MaterialTheme.typography.bodyMedium)
            else Row(Modifier.navigationBarsPadding().imePadding().padding(8.dp), verticalAlignment = Alignment.Bottom) {
                IconButton({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.size(52.dp), enabled = !importing) { Icon(Icons.Rounded.AddAPhoto, stringResource(R.string.add_photo)) }
                OutlinedTextField(text, { text = it.take(Api.MAX_MESSAGE) }, Modifier.weight(1f), placeholder = { Text(stringResource(R.string.write_message)) }, maxLines = 5, shape = MaterialTheme.shapes.large)
                IconButton({ vm.send(text); text = "" }, Modifier.size(52.dp), enabled = text.isNotBlank()) { Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.send), tint = if (text.isNotBlank()) MaterialTheme.colorScheme.primary else LocalContentColor.current) }
            }
        }
    }) { pad ->
        val list = messages.orEmpty(); val state = rememberLazyListState()
        LaunchedEffect(list.lastOrNull()?.id) { if (list.isNotEmpty()) state.animateScrollToItem(0) }
        LazyColumn(Modifier.padding(pad).fillMaxSize(), state, contentPadding = PaddingValues(16.dp), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (importing) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            items(list.asReversed(), key = { it.id }) { m -> Bubble(m, base, { photo = it }, { vm.retry(m) }, { vm.discard(m) }) }
            item { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { c?.let { TextButton({ nav.listing(it.listingId) }) { Text(natural(it.listingTitle)) } }; Notice(stringResource(R.string.chat_safety), icon = Icons.Rounded.Shield) } }
        }
    }
    photo?.let { FullscreenGallery(listOf(MediaItem("message", it)), 0, stringResource(R.string.photo_message)) { photo = null } }
    if (report) ReportDialog(R.string.report_user, { report = false }) { r, d -> vm.report(r, d) { o -> report = false; ctx.toast(if (o is Outcome.Failed) errorText(o.code) else R.string.report_sent) } }
    if (block) ConfirmDialog(stringResource(R.string.block), stringResource(R.string.block_body), stringResource(R.string.block), { block = false }) { vm.block(true) { if (it is Outcome.Failed) ctx.toast(errorText(it.code)) } }
}

@Composable
private fun Bubble(m: MessageRow, base: String, onPhoto: (String) -> Unit, onRetry: () -> Unit, onDiscard: () -> Unit) = Box(Modifier.fillMaxWidth(), if (m.mine) Alignment.CenterEnd else Alignment.CenterStart) {
    Surface(Modifier.widthIn(max = 320.dp), shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (m.mine) 18.dp else 4.dp, bottomEnd = if (m.mine) 4.dp else 18.dp), color = if (m.mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(12.dp)) {
            val local = m.localPhoto; val url = if (local != null) local else m.mediaId?.let { chatPhoto(base, it, "t") }
            if (url != null) AsyncImage(url, stringResource(R.string.photo_message), Modifier.size(220.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant).clickable { onPhoto(if (local != null) local else chatPhoto(base, m.mediaId!!)) }, contentScale = ContentScale.Crop)
            if (m.body.isNotBlank()) Text(natural(m.body), style = MaterialTheme.typography.bodyLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (m.state == MessageState.PENDING) Icon(Icons.Rounded.Schedule, null, Modifier.size(13.dp)); if (m.state == MessageState.PENDING) Spacer(Modifier.width(4.dp))
                Text(when (m.state) { MessageState.SENT -> dateTime(m.at); MessageState.PENDING -> stringResource(R.string.msg_pending); MessageState.FAILED -> stringResource(R.string.msg_failed) + stringResource(R.string.colon) + stringResource(errorText(m.error)) }, style = MaterialTheme.typography.labelSmall, color = if (m.state == MessageState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (m.state == MessageState.FAILED) Row { TextButton(onRetry) { Text(stringResource(R.string.retry)) }; TextButton(onDiscard) { Text(stringResource(R.string.delete)) } }
        }
    }
}

// --- Commandes

@Composable private fun orderTag(s: OrderStatus) { val c = MaterialTheme.colorScheme
    when (s) { OrderStatus.RECEIVED -> Tag(stringResource(s.label), c.primary, c.onPrimary, Icons.Rounded.Check); OrderStatus.DISPUTED -> Tag(stringResource(s.label), c.tertiary, c.onTertiary); OrderStatus.CANCELLED -> Tag(stringResource(s.label)); else -> Tag(stringResource(s.label), c.primaryContainer, c.onPrimaryContainer) } }

@Composable
fun OrderLine(o: Order, onClick: () -> Unit) = Panel(Modifier.fillMaxWidth(), onClick = onClick) {
    Row(verticalAlignment = Alignment.CenterVertically) { orderTag(o.status); Spacer(Modifier.weight(1f)); Text(date(o.updatedAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    Text(natural(o.listingTitle), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 6.dp), maxLines = 2)
    Text(ltr("${o.quantity} × ${Money.format(o.unitMillimes)} = ${Money.format(o.totalMillimes)}"), style = MaterialTheme.typography.bodyMedium)
    Text(stringResource(if (o.iAm == Party.BUYER) R.string.seller else R.string.buyer) + stringResource(R.string.colon) + natural(o.peerName), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun OrdersScreen(nav: Nav, vm: TradeViewModel = hiltViewModel()) {
    val orders by vm.orders.collectAsStateWithLifecycle(); LaunchedEffect(Unit) { vm.refresh() }
    AppScreen(stringResource(R.string.my_orders), { nav.back() }) { pad ->
        if (orders.isEmpty()) EmptyState(Icons.Rounded.Inventory2, stringResource(R.string.no_orders), stringResource(R.string.no_orders_body), Modifier.padding(pad))
        else LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { items(orders, key = { it.id }) { o -> OrderLine(o) { nav.order(o.id) } } }
    }
}

@Composable
fun OrderScreen(id: String, nav: Nav, vm: TradeViewModel = hiltViewModel()) {
    val loaded by remember(id) { vm.observeOrder(id).map { listOf(it) } }.collectAsStateWithLifecycle(emptyList()); val o = loaded.firstOrNull(); val busy by vm.busy.collectAsStateWithLifecycle(); val ctx = LocalContext.current
    var ask by remember { mutableStateOf<OrderAction?>(null) }; var rate by remember { mutableStateOf(false) }
    fun check(r: Outcome<*>) { if (r is Outcome.Failed) ctx.toast(errorText(r.code)) }
    LaunchedEffect(Unit) { vm.refresh() }
    AppScreen(stringResource(R.string.order), { nav.back() }) { pad ->
        if (o == null) { if (loaded.isNotEmpty()) EmptyState(Icons.Rounded.SearchOff, stringResource(R.string.no_orders), stringResource(R.string.err_not_found), Modifier.padding(pad)); return@AppScreen }
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            orderTag(o.status); Text(natural(o.listingTitle), style = MaterialTheme.typography.titleLarge)
            Panel(Modifier.fillMaxWidth()) {
                KeyValue(stringResource(if (o.iAm == Party.BUYER) R.string.seller else R.string.buyer), o.peerName); KeyValue(stringResource(R.string.quantity), "${o.quantity}"); KeyValue(stringResource(R.string.unit_price), money(o.unitMillimes)); KeyValue(stringResource(R.string.total), money(o.totalMillimes), strong = true)
                KeyValue(stringResource(R.string.delivery), if (o.delivery) o.address else stringResource(R.string.pickup_only)); if (o.note.isNotBlank()) KeyValue(stringResource(R.string.order_note), o.note)
            }
            Notice(stringResource(R.string.order_no_payment), icon = Icons.Rounded.Payments)
            Text(stringResource(R.string.history), style = MaterialTheme.typography.titleMedium)
            Panel(Modifier.fillMaxWidth()) { o.events.forEach { e -> Row(Modifier.padding(vertical = 6.dp)) { Column {
                val status = OrderAction.entries.find { it.name == e.action }?.let { a -> OrderStatus.entries.find { s -> s == when (a) { OrderAction.CONFIRM -> OrderStatus.CONFIRMED; OrderAction.SHIP -> OrderStatus.SHIPPED; OrderAction.RECEIVE -> OrderStatus.RECEIVED; OrderAction.CANCEL -> OrderStatus.CANCELLED; OrderAction.DISPUTE -> OrderStatus.DISPUTED } } } ?: OrderStatus.entries.find { it.name == e.action }
                val who = when (e.by) { null -> stringResource(R.string.settled_by_admin); o.iAm -> stringResource(R.string.me); else -> natural(o.peerName) }
                Text((status?.let { stringResource(it.label) } ?: e.action) + " · " + who, style = MaterialTheme.typography.titleSmall); Text(dateTime(e.at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); if (e.note.isNotBlank()) Text(natural(e.note), style = MaterialTheme.typography.bodyMedium)
            } } } }
            OrderEngine.allowed(o.status, o.iAm).forEach { a -> if (a == OrderAction.CANCEL || a == OrderAction.DISPUTE) SecondaryButton(stringResource(a.label), { ask = a }, Modifier.fillMaxWidth(), enabled = !busy) else PrimaryButton(stringResource(a.label), { ask = a }, Modifier.fillMaxWidth(), Icons.Rounded.Check, !busy) }
            if (o.status == OrderStatus.RECEIVED && !o.reviewed) PrimaryButton(stringResource(R.string.rate), { rate = true }, Modifier.fillMaxWidth(), Icons.Rounded.Star, !busy)
        }
        ask?.let { a -> NoteDialog(a.label, if (a == OrderAction.DISPUTE) stringResource(R.string.dispute_body) else null, R.string.comment, a == OrderAction.DISPUTE, { ask = null }) { note -> ask = null; vm.act(o, a, note, ::check) } }
        if (rate) RateDialog({ rate = false }) { n, t -> rate = false; vm.review(o, n, t, ::check) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderSheet(n: NegotiationRow, busy: Boolean, onClose: () -> Unit, onSubmit: (OrderRequest) -> Unit) {
    var delivery by rememberSaveable { mutableStateOf(false) }; var address by rememberSaveable { mutableStateOf("") }; var note by rememberSaveable { mutableStateOf("") }; val g = n.negotiation
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.place_order), style = MaterialTheme.typography.titleLarge); KeyValue(stringResource(R.string.quantity), "${g.last.quantity}"); KeyValue(stringResource(R.string.total), money(g.last.totalMillimes), strong = true)
            SwitchRow(stringResource(R.string.order_delivery), delivery, { delivery = it }); if (delivery) Field(address, { address = it }, stringResource(R.string.order_address), minLines = 2, maxLength = 300)
            Field(note, { note = it }, stringResource(R.string.order_note), minLines = 2, maxLength = 500); Notice(stringResource(R.string.order_no_payment), icon = Icons.Rounded.Payments)
            PrimaryButton(stringResource(R.string.place_order), { onSubmit(OrderRequest(delivery, if (delivery) address.trim() else "", note.trim())) }, Modifier.fillMaxWidth(), Icons.Rounded.Check, !busy && (!delivery || address.trim().length >= 5))
        }
    }
}

@Composable
private fun NoteDialog(title: Int, body: String?, label: Int, required: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var note by remember { mutableStateOf("") }
    AlertDialog(onDismiss, confirmButton = { TextButton({ onConfirm(note.trim()) }, enabled = !required || note.isNotBlank()) { Text(stringResource(R.string.confirm)) } }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(title)) }, text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { if (body != null) Text(body); Field(note, { note = it }, stringResource(label), minLines = 2, maxLength = 500) } })
}

@Composable
private fun RateDialog(onDismiss: () -> Unit, onConfirm: (Int, String) -> Unit) {
    var stars by remember { mutableIntStateOf(0) }; var text by remember { mutableStateOf("") }
    AlertDialog(onDismiss, confirmButton = { TextButton({ onConfirm(stars, text) }, enabled = stars > 0) { Text(stringResource(R.string.send)) } }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } }, title = { Text(stringResource(R.string.rate)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Row { (1..5).forEach { i -> IconButton({ stars = i }) { Icon(if (i <= stars) Icons.Rounded.Star else Icons.Rounded.StarBorder, stringResource(R.string.rate_n, i), tint = MaterialTheme.colorScheme.tertiary) } } }; Field(text, { text = it }, stringResource(R.string.comment), minLines = 2, maxLength = 500) } })
}

// --- Personnes et signalements

@Composable
fun ReportDialog(title: Int, onDismiss: () -> Unit, onSend: (ReportReason, String) -> Unit) {
    var reason by remember { mutableStateOf<ReportReason?>(null) }; var details by remember { mutableStateOf("") }; var sent by remember { mutableStateOf(false) }
    AlertDialog(onDismiss, confirmButton = { TextButton({ sent = true; onSend(reason!!, details.trim()) }, enabled = reason != null && !sent) { Text(stringResource(R.string.report)) } }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } }, title = { Text(stringResource(title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { ReportReason.entries.forEach { r -> Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(r == reason, role = Role.RadioButton) { reason = r }, verticalAlignment = Alignment.CenterVertically) { RadioButton(r == reason, null); Spacer(Modifier.width(12.dp)); Text(stringResource(r.label)) } }
            Spacer(Modifier.height(8.dp)); Field(details, { details = it }, stringResource(R.string.report_details), minLines = 2, maxLength = 500) } })
}

@Composable
fun SellerScreen(browse: BrowseViewModel, nav: Nav, vm: SellerViewModel = hiltViewModel()) {
    val user by vm.user.collectAsStateWithLifecycle(); val reviews by vm.reviews.collectAsStateWithLifecycle(); val items by vm.items.collectAsStateWithLifecycle(); val favs by browse.favorites.collectAsStateWithLifecycle()
    val server = LocalServer.current; val ctx = LocalContext.current; var report by remember { mutableStateOf(false) }; var block by remember { mutableStateOf(false) }
    AppScreen(stringResource(R.string.seller), { nav.back() }) { pad ->
        when (val r = user) {
            null -> Box(Modifier.fillMaxSize().padding(pad), Alignment.Center) { CircularProgressIndicator() }
            is Outcome.Failed -> EmptyState(Icons.Rounded.CloudOff, stringResource(R.string.profile), stringResource(errorText(r.code)), Modifier.padding(pad), stringResource(R.string.retry), { vm.load() })
            is Outcome.Ok -> LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { val u = r.value
                item { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Text(natural(u.name), Modifier.weight(1f, false), style = MaterialTheme.typography.headlineSmall); if (u.verified) { Spacer(Modifier.width(8.dp)); Tag(stringResource(R.string.verified), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, Icons.Rounded.Verified) } }
                    Text(u.rating?.let { stringResource(R.string.rating_value, String.format(Locale.ROOT, "%.1f", it), u.reviews) } ?: stringResource(R.string.no_reviews), style = MaterialTheme.typography.titleSmall)
                    Text(listOf(stringResource(u.type.label), u.city, Governorates.name(u.governorate, lang())).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium); Text(stringResource(R.string.member_since, date(u.memberSince)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (u.about.isNotBlank()) Text(natural(u.about), style = MaterialTheme.typography.bodyLarge); if (u.hours.isNotBlank()) KeyValue(stringResource(R.string.hours), u.hours)
                } }
                if (items.isNotEmpty()) { item { Text(stringResource(R.string.seller_listings), style = MaterialTheme.typography.titleLarge) }; items(items, key = { it.id }) { l -> ListingLine(l, { nav.listing(l.id) }, trailing = { FavoriteButton(l.id in favs, { browse.toggleFavorite(l) }) }) } }
                if (reviews.isNotEmpty()) { item { Text(stringResource(R.string.reviews), style = MaterialTheme.typography.titleLarge) }; items(reviews.size) { i -> val v = reviews[i]; Panel(Modifier.fillMaxWidth()) { Row { val label = stringResource(R.string.rate_n, v.rating); repeat(5) { k -> Icon(if (k < v.rating) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (k == 0) label else null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.tertiary) } }
                    Text(natural(v.author) + " · " + date(v.at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); if (v.comment.isNotBlank()) Text(natural(v.comment), style = MaterialTheme.typography.bodyMedium) } } }
                if (server.account?.userId != u.id) item { Row { TextButton({ if (server.signedIn) report = true else nav.login() }) { Text(stringResource(R.string.report_user)) }; TextButton({ if (server.signedIn) block = true else nav.login() }) { Text(stringResource(R.string.block)) } } }
            }
        }
    }
    if (report) ReportDialog(R.string.report_user, { report = false }) { r, d -> vm.report(r, d) { o -> report = false; ctx.toast(if (o is Outcome.Failed) errorText(o.code) else R.string.report_sent) } }
    if (block) ConfirmDialog(stringResource(R.string.block), stringResource(R.string.block_body), stringResource(R.string.block), { block = false }) { vm.block { o -> ctx.toast(if (o is Outcome.Failed) errorText(o.code) else R.string.done_ok); if (o is Outcome.Ok) nav.back() } }
}
