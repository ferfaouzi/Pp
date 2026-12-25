package tn.tunisoum.app.ui.screens

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import tn.tunisoum.app.R
import tn.tunisoum.app.data.CompareStore
import tn.tunisoum.app.data.InquiryKind
import tn.tunisoum.app.data.Outcome
import tn.tunisoum.app.ui.*
import tn.tunisoum.app.ui.components.*
import tn.tunisoum.app.util.Contact
import tn.tunisoum.domain.*
import java.text.DateFormat
import java.util.Date

fun Context.toast(id: Int) = Toast.makeText(this, id, Toast.LENGTH_LONG).show()
@Composable fun date(millis: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM, androidx.compose.ui.platform.LocalConfiguration.current.locales[0]).format(Date(millis))
@Composable fun dateTime(millis: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, androidx.compose.ui.platform.LocalConfiguration.current.locales[0]).format(Date(millis))

@Composable
fun ListingScreen(nav: Nav, vm: ListingViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    when (val s = state) {
        ListingViewModel.State.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        ListingViewModel.State.Missing -> AppScreen("", { nav.back() }) { EmptyState(Icons.Rounded.SearchOff, stringResource(R.string.listing_missing), stringResource(R.string.listing_missing_body), Modifier.padding(it)) }
        is ListingViewModel.State.Ready -> ListingContent(s.listing, vm, nav)
    }
}

private enum class Sheet { NEGOTIATE, CONTACT, REPORT }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListingContent(l: Listing, vm: ListingViewModel, nav: Nav) {
    val fav by vm.favorite.collectAsStateWithLifecycle(); val inCompare by vm.inCompare.collectAsStateWithLifecycle(); val similar by vm.similar.collectAsStateWithLifecycle()
    val catalog = LocalCatalog.current; val lang = lang(); val ctx = LocalContext.current; val snack = remember { SnackbarHostState() }; val scope = rememberCoroutineScope()
    var fullscreen by remember { mutableStateOf<Int?>(null) }; var sheet by remember { mutableStateOf<Sheet?>(null) }; var confirmDelete by remember { mutableStateOf(false) }
    val refused by vm.refused.collectAsStateWithLifecycle(); val contact by vm.contact.collectAsStateWithLifecycle(); val server = LocalServer.current; val remote = !l.isMine && !l.isDemo
    fun fail(code: String) { ctx.toast(errorText(code)); if (code == Outcome.SIGNED_OUT) nav.login() }
    /** Une offre ou un message part d'un compte ; sans compte, l'écran de connexion s'ouvre d'abord. */
    fun trade(s: Sheet) { if (remote && s == Sheet.NEGOTIATE && !server.signedIn) fail(Outcome.SIGNED_OUT) else sheet = s }
    var missing by remember { mutableStateOf<List<ListingIssue>>(emptyList()) }
    val shareText = shareText(l)
    val compareFull = stringResource(R.string.compare_full, CompareStore.MAX); val compareAdded = stringResource(R.string.compare_added); val see = stringResource(R.string.see)
    val tradable = l.kind == ListingKind.SELL || l.kind == ListingKind.SERVICE || l.kind == ListingKind.TRANSPORT_OFFER || (l.kind == ListingKind.CONSULTATION && l.priceMode != PriceMode.FREE)

    Scaffold(snackbarHost = { SnackbarHost(snack) }, contentWindowInsets = WindowInsets(0), bottomBar = {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Row(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (l.isMine) {
                    SecondaryButton(stringResource(R.string.edit), { nav.publish(l.id) }, Modifier.weight(1f), Icons.Rounded.Edit)
                    if (l.isPublic && tradable) PrimaryButton(stringResource(R.string.record_offer), { sheet = Sheet.NEGOTIATE }, Modifier.weight(1.3f), Icons.Rounded.Handshake)
                    else PrimaryButton(stringResource(R.string.share), { Contact.share(ctx, shareText, vm.shareImage(l)) }, Modifier.weight(1f), Icons.Rounded.Share)
                } else {
                    if (tradable) { SecondaryButton(stringResource(R.string.contact), { sheet = Sheet.CONTACT }, Modifier.weight(1f), Icons.Rounded.Call); PrimaryButton(stringResource(R.string.negotiate), { trade(Sheet.NEGOTIATE) }, Modifier.weight(1f), Icons.Rounded.Handshake) }
                    else PrimaryButton(stringResource(when (l.kind) { ListingKind.CONSULTATION -> R.string.book_consultation; else -> R.string.answer_request }), { sheet = Sheet.CONTACT }, Modifier.weight(1f), kindIcon(l.kind))
                }
            }
        }
    }) { pad ->
        val scroll = rememberScrollState()
        // Retour, partage et favori restent accessibles ; la barre devient pleine quand la photo est passée.
        val passed = with(LocalDensity.current) { 240.dp.toPx() }
        val solid by remember { derivedStateOf { scroll.value > passed } }
        Box(Modifier.padding(pad)) {
        Column(Modifier.verticalScroll(scroll)) {
            Gallery(l) { fullscreen = it }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (l.isDemo) DemoTag(); if (l.promoted) Tag(stringResource(R.string.promoted), MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary)
                    if (!l.isMine && !l.isPublic) Tag(stringResource(R.string.gone), MaterialTheme.colorScheme.inverseSurface, MaterialTheme.colorScheme.inverseOnSurface)
                    if (l.isMine) Tag(stringResource(l.status.label), MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                    if (l.kind != ListingKind.SELL) Tag(stringResource(l.kind.label)) else Tag(stringResource(l.saleMode.label))
                    l.condition?.let { Tag(stringResource(it.label)) }
                    if (l.priceMode == PriceMode.NEGOTIABLE) Tag(stringResource(R.string.price_negotiable), icon = Icons.Rounded.Handshake)
                    if (l.delivery) Tag(stringResource(R.string.delivery), icon = Icons.Rounded.LocalShipping)
                }
                Text(natural(l.title), style = MaterialTheme.typography.headlineSmall)
                if (l.kind == ListingKind.WANTED && l.hasPrice) Text(stringResource(R.string.budget), style = MaterialTheme.typography.labelMedium)
                PriceBlock(l, big = true)
                Place(l)
                if (l.isMine) StatusNotice(l, refused, server, missing, { vm.retry() }, { vm.keepMine() }, { vm.takeServer(::fail) }, { vm.setPaused(l, false) { missing = it } }) { nav.login() }
                if (l.tiers.isNotEmpty() && l.hasPrice) Tiers(l)
                if (l.kind == ListingKind.SELL) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), maxItemsInEachRow = 2) {
                    if (l.hasPrice) SecondaryButton(stringResource(R.string.compare_prices), { nav.radar(l.id) }, Modifier.weight(1f), Icons.Rounded.Radar)
                    SecondaryButton(stringResource(if (inCompare) R.string.in_comparator else R.string.add_comparator), {
                        val ok = vm.toggleCompare(); scope.launch { if (!ok) snack.showSnackbar(compareFull) else if (!inCompare && snack.showSnackbar(compareAdded, see, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) nav.open("compare") }
                    }, Modifier.weight(1f), if (inCompare) Icons.Rounded.CheckCircle else Icons.Rounded.Compare)
                }
                if (l.description.isNotBlank()) Column { Text(stringResource(R.string.description), style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(6.dp)); Text(natural(l.description), style = MaterialTheme.typography.bodyLarge) }
                if (l.defects.isNotBlank()) Notice(stringResource(R.string.defects) + stringResource(R.string.colon) + l.defects, tone = NoticeTone.WARNING)
                Panel(Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.characteristics), style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(4.dp))
                    KeyValue(stringResource(R.string.category), listOfNotNull(catalog.category(l.categoryId)?.name?.get(lang), catalog.subcategory(l.categoryId, l.subcategoryId)?.name?.get(lang)).joinToString(" · "))
                    if (l.brand.isNotBlank()) KeyValue(stringResource(R.string.brand), l.brand); if (l.model.isNotBlank()) KeyValue(stringResource(R.string.model), l.model); if (l.reference.isNotBlank()) KeyValue(stringResource(R.string.reference), ltr(l.reference))
                    l.attributes.filter { it.value.isNotBlank() }.forEach { (k, v) -> KeyValue(catalog.attribute(k)?.name?.get(lang) ?: k, v) }
                    l.quantity?.let { KeyValue(stringResource(R.string.quantity), "$it") }; if (l.minQuantity > 1) KeyValue(stringResource(R.string.min_quantity), "${l.minQuantity}"); if (l.warranty.isNotBlank()) KeyValue(stringResource(R.string.warranty), l.warranty)
                    if (l.kind == ListingKind.SELL) KeyValue(stringResource(R.string.delivery), stringResource(if (l.delivery) R.string.delivery_possible else R.string.pickup_only))
                    KeyValue(stringResource(R.string.published_on), date(l.createdAt))
                }
                Panel(Modifier.fillMaxWidth(), onClick = if (remote && server.configured) ({ nav.seller(l.sellerId) }) else null) { Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) { Icon(Icons.Rounded.Storefront, null, tint = MaterialTheme.colorScheme.primary) }
                    Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Row(verticalAlignment = Alignment.CenterVertically) { Text(natural(l.sellerName), Modifier.weight(1f, false), style = MaterialTheme.typography.titleSmall); if (l.sellerVerified) { Spacer(Modifier.width(6.dp)); Icon(Icons.Rounded.Verified, stringResource(R.string.verified), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary) } }
                        Text(stringResource(if (l.isDemo) R.string.demo_seller else if (l.sellerVerified) R.string.verified_seller else if (remote) R.string.see_seller else R.string.phone_not_verified), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (remote && server.configured) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                } }
                if (l.isMine) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (l.status != ListingStatus.DRAFT) SecondaryButton(stringResource(if (l.status == ListingStatus.PAUSED) R.string.resume else R.string.pause), { vm.setPaused(l, l.status != ListingStatus.PAUSED) { missing = it } }, Modifier.weight(1f))
                    SecondaryButton(stringResource(R.string.delete), { confirmDelete = true }, Modifier.weight(1f), Icons.Rounded.DeleteOutline)
                } else if (!l.isDemo) { Notice(stringResource(R.string.safety_tip), icon = Icons.Rounded.Shield)
                    if (server.configured) TextButton({ if (server.signedIn) sheet = Sheet.REPORT else fail(Outcome.SIGNED_OUT) }) { Icon(Icons.Rounded.Flag, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.report_listing)) } }
            }
            if (similar.isNotEmpty()) { SectionHeader(stringResource(R.string.similar)); LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { items(similar, key = { it.id }) { s -> ListingCard(s, false, { nav.listing(s.id) }, { vm.toggleFavorite(s) }, Modifier.width(170.dp)) } } }
            Spacer(Modifier.height(24.dp))
        }
        Surface(Modifier.fillMaxWidth(), color = if (solid) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent, shadowElevation = if (solid) 3.dp else 0.dp) {
            Row(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = if (solid) 4.dp else 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, R.string.back) { nav.back() }
                Text(if (solid) l.title else "", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                RoundIcon(Icons.Rounded.Share, R.string.share) { Contact.share(ctx, shareText, vm.shareImage(l)) }
                RoundIcon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (fav) R.string.remove_favorite else R.string.add_favorite, if (fav) MaterialTheme.colorScheme.tertiary else null) { vm.toggleFavorite(l) }
            }
        }
        }
    }
    fullscreen?.let { FullscreenGallery(l.media, it, l.title) { fullscreen = null } }
    when (sheet) {
        Sheet.NEGOTIATE -> NegotiationSheet(l, { sheet = null }) { q, u, c -> vm.startNegotiation(l, q, u, c) { r -> when (r) { is Outcome.Ok -> { sheet = null; nav.negotiation(r.value) }; is Outcome.Failed -> fail(r.code) } } }
        Sheet.CONTACT -> ContactSheet(l, contact, { vm.revealContact(::fail) }, { m -> vm.discuss(m) { r -> when (r) { is Outcome.Ok -> { sheet = null; nav.conversation(r.value) }; is Outcome.Failed -> fail(r.code) } } }, { k, m -> vm.recordInquiry(l, k, m) }) { sheet = null }
        Sheet.REPORT -> ReportDialog(R.string.report_listing, { sheet = null }) { r, d -> vm.report(r, d) { o -> sheet = null; ctx.toast(if (o is Outcome.Failed) errorText(o.code) else R.string.report_sent) } }
        null -> Unit
    }
    if (confirmDelete) ConfirmDialog(stringResource(R.string.delete_listing), stringResource(R.string.delete_listing_body), stringResource(R.string.delete), { confirmDelete = false }) { vm.delete(l) { nav.back() } }
}

@Composable
fun ConfirmDialog(title: String, body: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) =
    AlertDialog(onDismiss, confirmButton = { TextButton({ onDismiss(); onConfirm() }) { Text(confirm) } }, dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } }, title = { Text(title) }, text = { Text(body) })

@Composable
private fun RoundIcon(icon: ImageVector, label: Int, tint: Color? = null, onClick: () -> Unit) = Surface(onClick, Modifier.size(46.dp), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .94f)) {
    Box(contentAlignment = Alignment.Center) { Icon(icon, stringResource(label), tint = tint ?: MaterialTheme.colorScheme.onSurface) }
}

@Composable
private fun Gallery(l: Listing, onOpen: (Int) -> Unit) {
    val pager = rememberPagerState { l.media.size.coerceAtLeast(1) }; val scope = rememberCoroutineScope()
    Box(Modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (l.media.isEmpty()) ListingImage(l, Modifier.fillMaxWidth().height(230.dp), true)
        else HorizontalPager(pager, Modifier.fillMaxWidth().aspectRatio(.95f).heightIn(max = 620.dp)) { i ->
            val m = l.media[i]
            Box(Modifier.fillMaxSize().clickable(onClickLabel = stringResource(R.string.zoom)) { onOpen(i) }, Alignment.Center) {
                AsyncImage(m.medium, "${l.title} ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                if (m.video) Icon(Icons.Rounded.PlayCircle, stringResource(R.string.play), Modifier.size(76.dp), tint = Color.White)
            }
        }
        if (l.media.isNotEmpty()) Surface(Modifier.align(Alignment.BottomEnd).padding(14.dp), shape = MaterialTheme.shapes.small, color = Color(0xB3000000), contentColor = Color.White) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.ZoomIn, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(ltr("${pager.currentPage + 1} / ${l.media.size}"), style = MaterialTheme.typography.labelMedium) }
        }
    }
    if (l.media.size > 1) LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(l.media, key = { _, m -> m.id }) { i, m ->
            val on = i == pager.currentPage
            Box(Modifier.size(66.dp).clip(MaterialTheme.shapes.small).border(if (on) 2.5.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small).clickable { scope.launch { pager.animateScrollToPage(i) } }, Alignment.Center) {
                AsyncImage(m.thumb, stringResource(R.string.photo_n, i + 1), Modifier.fillMaxSize(), contentScale = ContentScale.Crop); if (m.video) Icon(Icons.Rounded.PlayArrow, null, tint = Color.White)
            }
        }
    }
}

@Composable
private fun Tiers(l: Listing) {
    var qty by remember(l.id) { mutableIntStateOf(l.tiers.first().minQty) }
    val q = remember(l, qty) { runCatching { Pricing.quote(l.priceMillimes!!, l.tiers, qty.coerceAtLeast(1)) }.getOrNull() }
    Panel(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.price_by_quantity), style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(8.dp))
        val rows = listOf(1 to l.priceMillimes!!) + l.tiers.map { it.minQty to it.unitMillimes }
        rows.forEachIndexed { i, (from, unit) ->
            val to = rows.getOrNull(i + 1)?.first?.minus(1); val on = qty >= from && (to == null || qty <= to)
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).padding(horizontal = 10.dp, vertical = 9.dp)) {
                Text(if (to == null) stringResource(R.string.qty_and_more, from) else ltr("$from – $to"), Modifier.weight(1f)); Text(money(unit), style = MaterialTheme.typography.titleSmall)
            }
        }
        Spacer(Modifier.height(10.dp)); QuantityStepper(qty, { qty = it }); Spacer(Modifier.height(8.dp))
        if (q != null) { KeyValue(stringResource(R.string.total), money(q.totalMillimes), strong = true); if (q.savingsMillimes > 0) KeyValue(stringResource(R.string.you_save), money(q.savingsMillimes), color = MaterialTheme.colorScheme.tertiary)
            q.nextTier?.let { Text(stringResource(R.string.next_tier, it.minQty, money(it.unitMillimes)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
    }
}

@Composable
private fun shareText(l: Listing): String {
    val unit = if (l.hasPrice && l.unit != PriceUnit.PIECE) " / " + stringResource(l.unit.label) else ""
    return listOfNotNull(if (l.isDemo) stringResource(R.string.demo_share_prefix) else null, l.title, (if (l.priceMode == PriceMode.FREE) stringResource(R.string.price_free) else if (l.hasPrice) Money.format(l.priceMillimes!!) else stringResource(R.string.price_quote)) + unit,
        l.description.ifBlank { null }, placeName(l), l.phone.takeIf { l.showPhone && it.isNotBlank() }, "— " + stringResource(R.string.app_title)).joinToString("\n")
}

/** Dit où en est l'annonce de l'utilisateur, et quoi faire quand elle n'est pas en ligne. */
@Composable
private fun StatusNotice(l: Listing, refused: String?, server: ServerState, missing: List<ListingIssue>, onRetry: () -> Unit, onKeep: () -> Unit, onTake: () -> Unit, onRenew: () -> Unit, onLogin: () -> Unit) {
    if (missing.isNotEmpty()) Notice(stringResource(R.string.missing_title) + "\n" + missing.map { "• " + stringResource(it.label) }.joinToString("\n"), tone = NoticeTone.WARNING)
    if (refused?.startsWith(SyncPolicy.CONFLICT) == true) { Notice(stringResource(R.string.err_conflict) + " " + stringResource(R.string.conflict_body), tone = NoticeTone.WARNING) { Column { TextButton(onKeep) { Text(stringResource(R.string.keep_mine)) }; TextButton(onTake) { Text(stringResource(R.string.take_server)) } } }; return }
    if (refused != null) { Notice(stringResource(R.string.send_failed) + " " + stringResource(errorText(refused)), tone = NoticeTone.WARNING) { TextButton(onRetry) { Text(stringResource(R.string.retry)) } }; return }
    val colon = stringResource(R.string.colon); val why = l.statusNote.takeIf { it.isNotBlank() && it != "removed" }?.let { "\n" + stringResource(R.string.reason) + colon + statusNote(it) }.orEmpty()
    when (l.status) {
        ListingStatus.QUEUED -> Notice(stringResource(R.string.queued_explain), icon = Icons.Rounded.CloudUpload) { if (server.configured && !server.signedIn) { Text(stringResource(R.string.need_account_publish)); TextButton(onLogin) { Text(stringResource(R.string.sign_in)) } } }
        ListingStatus.REVIEW -> Notice(stringResource(R.string.review_explain) + why)
        ListingStatus.EXPIRED -> Notice(stringResource(R.string.expired_explain), icon = Icons.Rounded.Schedule) { TextButton(onRenew) { Text(stringResource(R.string.renew)) } }
        ListingStatus.SYNCED -> if (l.expiresAt > 0) Text(stringResource(R.string.online_until, date(l.expiresAt)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ListingStatus.REJECTED -> Notice(stringResource(if (l.statusNote == "removed") R.string.removed_explain else R.string.rejected_explain) + why, tone = NoticeTone.WARNING)
        else -> Unit
    }
}

/** Contact direct. Les messages sont confiés à une autre application, qui seule sait s'ils sont partis. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContactSheet(l: Listing, contact: ContactInfo?, onReveal: () -> Unit, onSend: (String) -> Unit, onRecord: (InquiryKind, String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val kinds = when (l.kind) {
        ListingKind.CONSULTATION -> listOf(InquiryKind.CONSULTATION, InquiryKind.CALLBACK); ListingKind.TRANSPORT_OFFER -> listOf(InquiryKind.TRANSPORT, InquiryKind.QUOTE, InquiryKind.CALLBACK)
        ListingKind.WANTED, ListingKind.TRANSPORT_REQUEST -> listOf(InquiryKind.ANSWER, InquiryKind.CALLBACK); else -> listOf(InquiryKind.MESSAGE, InquiryKind.QUOTE, InquiryKind.CALLBACK)
    }
    var kind by remember { mutableStateOf(kinds.first()) }
    var details by remember { mutableStateOf("") }; var whenText by remember { mutableStateOf("") }; var price by remember { mutableStateOf("") }
    val intro = stringResource(when (kind) { InquiryKind.CONSULTATION -> R.string.msg_consultation; InquiryKind.TRANSPORT -> R.string.msg_transport; InquiryKind.QUOTE -> R.string.msg_quote; InquiryKind.CALLBACK -> R.string.msg_callback; InquiryKind.ANSWER -> R.string.msg_answer; InquiryKind.MESSAGE -> R.string.msg_message }, l.title)
    val slotLabel = stringResource(R.string.wanted_slot); val offerLabel = stringResource(R.string.my_price); val colon = stringResource(R.string.colon)
    val message = listOfNotNull(intro, details.trim().ifBlank { null }, whenText.trim().ifBlank { null }?.let { slotLabel + colon + it }, Money.parse(price)?.let { offerLabel + colon + Money.format(it) }).joinToString("\n")
    fun go(open: () -> Boolean) { if (open()) onRecord(kind, message) else ctx.toast(R.string.no_app) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.contact_person, natural(l.sellerName)), style = MaterialTheme.typography.titleLarge)
            val remote = !l.isDemo && !l.isMine; val phone = (contact?.phone ?: l.phone).takeIf { it.isNotBlank() }
            if (l.isDemo) Notice(stringResource(R.string.demo_no_phone))
            if (phone != null) PrimaryButton(stringResource(R.string.call_number, ltr(phone)), { if (!Contact.dial(ctx, phone)) ctx.toast(R.string.no_app) }, Modifier.fillMaxWidth(), Icons.Rounded.Call)
            Text(stringResource(R.string.prepare_message), style = MaterialTheme.typography.titleMedium)
            ChoiceChips(kinds, kind, { stringResource(it.label) }, { kind = it })
            Field(details, { details = it }, stringResource(R.string.your_need), minLines = 3, maxLength = 800)
            if (kind == InquiryKind.CONSULTATION || kind == InquiryKind.CALLBACK || kind == InquiryKind.TRANSPORT) Field(whenText, { whenText = it }, slotLabel, hint = stringResource(R.string.slot_hint))
            if (kind == InquiryKind.ANSWER || kind == InquiryKind.TRANSPORT) Field(price, { price = it }, offerLabel, suffix = "DT", keyboard = KeyboardType.Decimal, error = if (price.isNotBlank() && Money.parse(price) == null) stringResource(R.string.invalid_amount) else null)
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) { Text(message, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium) }
            if (remote) { PrimaryButton(stringResource(R.string.send_in_app), { onSend(message) }, Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.Chat)
                if (phone == null) SecondaryButton(stringResource(R.string.show_number), onReveal, Modifier.fillMaxWidth(), Icons.Rounded.Call) }
            if (!remote || phone != null) SendButtons((contact?.whatsapp ?: l.whatsapp).ifBlank { phone.orEmpty() }, phone.orEmpty(), message, ::go)
        }
    }
}

@Composable
fun SendButtons(whatsapp: String, phone: String, message: String, go: (() -> Boolean) -> Unit) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (whatsapp.isNotBlank()) PrimaryButton("WhatsApp", { go { Contact.whatsapp(ctx, whatsapp, message) } }, Modifier.fillMaxWidth(), Icons.AutoMirrored.Rounded.Chat)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (phone.isNotBlank()) SecondaryButton(stringResource(R.string.sms), { go { Contact.sms(ctx, phone, message) } }, Modifier.weight(1f), Icons.Rounded.Sms)
            SecondaryButton(stringResource(R.string.other_app), { go { Contact.share(ctx, message) } }, Modifier.weight(1f), Icons.Rounded.Share)
        }
        Text(stringResource(R.string.send_disclaimer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
