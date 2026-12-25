package tn.tunisoum.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import tn.tunisoum.app.R
import tn.tunisoum.app.data.MediaRepository
import tn.tunisoum.app.data.PhotoEdit
import tn.tunisoum.app.ui.*
import tn.tunisoum.app.ui.PublishViewModel.PhotoMessage
import tn.tunisoum.app.ui.components.*
import tn.tunisoum.domain.*

private val stepTitles = listOf(R.string.step_kind, R.string.step_category, R.string.step_photos, R.string.step_title, R.string.step_price, R.string.step_quantity, R.string.step_location, R.string.step_contact, R.string.step_preview)
private val transportKinds = setOf(ListingKind.TRANSPORT_OFFER, ListingKind.TRANSPORT_REQUEST)

/** Les étapes sans objet pour un type d'annonce sont sautées : un service n'a pas de stock. */
private fun stepsFor(k: ListingKind): List<Int> = (0..8).filterNot { it == 5 && k !in setOf(ListingKind.SELL, ListingKind.WANTED) }

private fun attributeIds(l: Listing, c: Catalog): List<AttributeDef> = when (l.kind) {
    ListingKind.TRANSPORT_REQUEST -> listOf("from", "to", "goods", "weight", "dimensions", "date").mapNotNull(c::attribute)
    ListingKind.TRANSPORT_OFFER -> listOf("vehicle", "payload", "zones", "availability").mapNotNull(c::attribute)
    ListingKind.CONSULTATION -> listOf("skills", "duration", "languages", "availability").mapNotNull(c::attribute)
    ListingKind.SERVICE -> listOf("skills", "zones", "availability").mapNotNull(c::attribute)
    else -> c.attributesFor(l.categoryId, l.subcategoryId)
}

@Composable
fun PublishScreen(nav: Nav, vm: PublishViewModel = hiltViewModel()) {
    val draft by vm.draft.collectAsStateWithLifecycle(); val issues by vm.issues.collectAsStateWithLifecycle(); val savedAt by vm.savedAt.collectAsStateWithLifecycle(); val busy by vm.busyPhotos.collectAsStateWithLifecycle()
    val duplicate by vm.duplicate.collectAsStateWithLifecycle(); val resumed by vm.resumed.collectAsStateWithLifecycle(); val l = draft
    if (l == null) { Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }; return }
    val steps = stepsFor(l.kind); val pos = steps.indexOf(l.wizardStep).coerceAtLeast(0); val step = steps[pos]
    fun go(p: Int) = vm.update { it.copy(wizardStep = steps[p]) }
    fun leave() { vm.saveNow { nav.back() } }
    fun back() { if (pos > 0) go(pos - 1) else leave() }
    BackHandler { back() }
    AppScreen(stringResource(if (l.status == ListingStatus.DRAFT) R.string.publish_title else R.string.edit_listing), { back() }, actions = { TextButton({ leave() }) { Text(stringResource(R.string.save_quit)) } }, bottomBar = {
        if (step == 0) Spacer(Modifier.navigationBarsPadding()) else Surface(color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Row(Modifier.navigationBarsPadding().imePadding().padding(16.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (pos > 0) SecondaryButton(stringResource(R.string.previous), { go(pos - 1) }, Modifier.weight(1f))
                if (step == 8) PrimaryButton(stringResource(R.string.publish), { vm.publish { nav.published(it) } }, Modifier.weight(1.4f), Icons.Rounded.Check, enabled = busy == 0)
                else PrimaryButton(stringResource(R.string.next), { go(pos + 1) }, Modifier.weight(1.4f), enabled = step != 1 || l.categoryId.isNotEmpty())
            }
        }
    }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            LinearProgressIndicator({ (pos + 1f) / steps.size }, Modifier.fillMaxWidth().height(6.dp).clip(MaterialTheme.shapes.small))
            Row(verticalAlignment = Alignment.CenterVertically) { Text(stringResource(R.string.step_of, pos + 1, steps.size), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (savedAt > 0) { Icon(Icons.Rounded.Save, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Text(" " + stringResource(R.string.draft_saved), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
            Text(stringResource(stepTitles[step]), style = MaterialTheme.typography.headlineSmall)
            if (l.status != ListingStatus.DRAFT && (resumed || savedAt > 0)) Notice(stringResource(R.string.edit_resumed), icon = Icons.Rounded.Edit) { TextButton({ vm.discardEdit { nav.back() } }) { Text(stringResource(R.string.discard_edit)) } }
            if (issues.isNotEmpty()) Panel(Modifier.fillMaxWidth(), MaterialTheme.colorScheme.tertiaryContainer) {
                Text(stringResource(R.string.missing_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                issues.forEach { i -> TextButton({ steps.indexOf(i.step).takeIf { it >= 0 }?.let(::go) }) { Text("• " + stringResource(i.label)) } }
            }
            when (step) { 0 -> KindStep(l) { k -> vm.update { it.forKind(k) }; vm.update { it.copy(wizardStep = 1) } }; 1 -> CategoryStep(l, vm::update); 2 -> PhotoStep(l, vm); 3 -> TextStep(l, vm::update); 4 -> PriceStep(l, vm::update)
                5 -> QuantityStep(l, vm::update); 6 -> LocationStep(l, vm::update); 7 -> ContactStep(l, vm::update); 8 -> { duplicate?.let { Notice(stringResource(R.string.duplicate_warning, it.title), tone = NoticeTone.WARNING) }; PreviewStep(l) } }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun Listing.forKind(k: ListingKind): Listing = if (k == kind) this else copy(kind = k, attributes = emptyMap(),
    categoryId = if (k in transportKinds) "transport" else if (kind in transportKinds) "" else categoryId, subcategoryId = if (k in transportKinds || kind in transportKinds) "" else subcategoryId,
    priceMode = when (k) { ListingKind.CONSULTATION -> PriceMode.FREE; ListingKind.SELL -> PriceMode.FIXED; else -> PriceMode.QUOTE }, saleMode = SaleMode.RETAIL, tiers = emptyList(),
    unit = when (k) { ListingKind.SELL, ListingKind.WANTED -> PriceUnit.PIECE; else -> PriceUnit.JOB }, quantity = if (k == ListingKind.SELL || k == ListingKind.WANTED) 1 else null, condition = null)

@Composable
private fun KindStep(l: Listing, onSelect: (ListingKind) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val text = mapOf(ListingKind.SELL to R.string.i_sell, ListingKind.WANTED to R.string.i_look_for, ListingKind.SERVICE to R.string.i_offer_service, ListingKind.CONSULTATION to R.string.i_offer_consultation, ListingKind.TRANSPORT_OFFER to R.string.i_offer_transport, ListingKind.TRANSPORT_REQUEST to R.string.i_need_transport)
    ListingKind.entries.forEach { k -> val on = k == l.kind
        Panel(Modifier.fillMaxWidth(), if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer, onClick = { onSelect(k) }) { Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(kindIcon(k), null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(16.dp)); Text(stringResource(text.getValue(k)), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
        } } }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryStep(l: Listing, update: ((Listing) -> Listing) -> Unit) {
    val catalog = LocalCatalog.current; val lang = lang(); val cat = catalog.category(l.categoryId)
    if (cat == null) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalArrangement = Arrangement.spacedBy(14.dp)) { catalog.shown.forEach { c -> CategoryDoor(c, Modifier.width(100.dp)) { update { it.copy(categoryId = c.id, subcategoryId = "", attributes = emptyMap()) } } } }
    else {
        Panel(Modifier.fillMaxWidth(), MaterialTheme.colorScheme.primaryContainer) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(categoryIcon(cat.icon), null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(12.dp)); Text(cat.name[lang], Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (l.kind !in transportKinds) TextButton({ update { it.copy(categoryId = "", subcategoryId = "", attributes = emptyMap()) } }) { Text(stringResource(R.string.change)) } } }
        Text(stringResource(R.string.subcategory), style = MaterialTheme.typography.titleMedium)
        ChoiceChips(cat.subcategories.filter { !it.hidden || it.id == l.subcategoryId }, cat.subcategories.find { it.id == l.subcategoryId }, { it.name[lang] }, { s -> update { d -> d.copy(subcategoryId = s.id, attributes = if (d.kind == ListingKind.SELL || d.kind == ListingKind.WANTED) emptyMap() else d.attributes) } })
    }
}

@Composable
private fun PhotoStep(l: Listing, vm: PublishViewModel) {
    val info by vm.info.collectAsStateWithLifecycle(); val busy by vm.busyPhotos.collectAsStateWithLifecycle(); val message by vm.photoMessage.collectAsStateWithLifecycle()
    val lang = lang(); val guide = LocalCatalog.current.photoGuide(l.categoryId, l.subcategoryId); var editing by remember { mutableStateOf<MediaItem?>(null) }; var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(info.maxPhotos.coerceAtLeast(2))) { if (it.isNotEmpty()) vm.addPhotos(it) }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) vm.addVideo(it) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> cameraPath?.let { p -> if (ok) vm.addPhotos(listOf(Uri.parse(p))) } }
    val ctx = androidx.compose.ui.platform.LocalContext.current; val photos = l.media.count { !it.video }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PrimaryButton(stringResource(R.string.take_photo), { val (_, uri) = vm.newCameraFile(); cameraPath = uri.toString(); try { camera.launch(uri) } catch (e: android.content.ActivityNotFoundException) { ctx.toast(R.string.no_app) } }, Modifier.weight(1f), Icons.Rounded.PhotoCamera, photos < info.maxPhotos)
        SecondaryButton(stringResource(R.string.gallery), { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.weight(1f), Icons.Rounded.PhotoLibrary, photos < info.maxPhotos)
    }
    Text(stringResource(R.string.photo_count, photos, info.maxPhotos), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (busy > 0) LinearProgressIndicator(Modifier.fillMaxWidth())
    message?.let { m -> Notice(stringResource(when (m) { PhotoMessage.DUPLICATE -> R.string.photo_duplicate; PhotoMessage.UNREADABLE -> R.string.photo_unreadable; PhotoMessage.BLURRY -> R.string.photo_blurry; PhotoMessage.LIMIT -> R.string.photo_limit; PhotoMessage.VIDEO_TOO_LARGE -> R.string.video_too_large }), tone = NoticeTone.WARNING) }
    if (l.media.isNotEmpty()) {
        val state = rememberLazyListState(); val reorder = rememberReorderableLazyListState(state) { a, b -> vm.moveMedia(a.key as String, b.key as String) }
        LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(l.media, key = { it.id }) { m -> ReorderableItem(reorder, m.id) { dragging ->
            Surface(Modifier.width(150.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = if (dragging) 8.dp else 0.dp, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) { Column {
                Box { AsyncImage(m.thumb, stringResource(R.string.photo_n, l.media.indexOf(m) + 1), Modifier.fillMaxWidth().aspectRatio(1f), contentScale = ContentScale.Crop)
                    if (m == l.cover) Tag(stringResource(R.string.main_photo), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, modifier = Modifier.padding(8.dp)); if (m.video) Icon(Icons.Rounded.PlayCircle, null, Modifier.align(Alignment.Center).size(44.dp), tint = Color.White)
                    Icon(Icons.Rounded.DragIndicator, stringResource(R.string.move), Modifier.align(Alignment.TopEnd).padding(6.dp).clip(MaterialTheme.shapes.extraSmall).background(Color(0x99000000)).padding(4.dp).draggableHandle(), tint = Color.White) }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                    if (!m.video) IconButton({ editing = m }) { Icon(Icons.Rounded.Tune, stringResource(R.string.edit_photo)) }
                    if (!m.video && m != l.cover) IconButton({ vm.makeCover(m) }) { Icon(Icons.Rounded.StarBorder, stringResource(R.string.set_main)) }
                    IconButton({ vm.removeMedia(m) }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.remove)) }
                }
            } }
        } } }
        Text(stringResource(R.string.reorder_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    // La vidéo pèse trop pour l'offre gratuite : elle reste coupée tant que l'administration ne l'active pas.
    if (info.video && l.media.none { it.video }) TextButton({ pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }) { Icon(Icons.Rounded.Videocam, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.add_video)) }
    Panel(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.photo_pro), style = MaterialTheme.typography.titleMedium); Text(stringResource(R.string.photo_pro_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(8.dp))
        guide.forEachIndexed { i, g -> Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(Modifier.size(28.dp), shape = MaterialTheme.shapes.extraSmall, color = MaterialTheme.colorScheme.primaryContainer) { Box(contentAlignment = Alignment.Center) { Text("${i + 1}", style = MaterialTheme.typography.labelMedium) } }; Spacer(Modifier.width(12.dp)); Text(g[lang], style = MaterialTheme.typography.bodyMedium)
        } }
    }
    editing?.let { m -> PhotoEditor(m, { editing = null }) { e -> editing = null; vm.editPhoto(m, e) } }
}

/** Retouche honnête : cadrer, tourner, éclaircir. Aucun outil n'efface les défauts du produit. */
@Composable
fun PhotoEditor(item: MediaItem, onClose: () -> Unit, onApply: (PhotoEdit) -> Unit) {
    var e by remember { mutableStateOf(PhotoEdit()) }
    val src by produceState<Bitmap?>(null, item.id) { value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(item.medium) } }
    val rotated = remember(src, e.rotation) { src?.let { MediaRepository.applyEdit(it, PhotoEdit(rotation = e.rotation)) } }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) { Surface(Modifier.fillMaxSize()) { Column(Modifier.safeDrawingPadding()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) { IconButton(onClose) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }; Text(stringResource(R.string.edit_photo), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge); Button({ onApply(e) }) { Text(stringResource(R.string.apply)) } }
        // Le recadrage se fait en coordonnées d'image : l'interface reste de gauche à droite même en arabe.
        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides LayoutDirection.Ltr) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(24.dp), Alignment.Center) { rotated?.let { b ->
                val ratio = b.width.toFloat() / b.height; val w = minOf(maxWidth, maxHeight * ratio)
                Box(Modifier.width(w).aspectRatio(ratio)) {
                    Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), colorFilter = ColorFilter.colorMatrix(ColorMatrix(e.matrix().array)))
                    var corner by remember { mutableIntStateOf(-1) }
                    Canvas(Modifier.fillMaxSize().pointerInput(e.rotation) {
                        detectDragGestures(onDragStart = { p -> val c = e.crop; val pts = listOf(Offset(c.left, c.top), Offset(c.right, c.top), Offset(c.left, c.bottom), Offset(c.right, c.bottom)).map { Offset(it.x * size.width, it.y * size.height) }
                            corner = pts.indices.minBy { (pts[it] - p).getDistance() }.takeIf { (pts[it] - p).getDistance() < 60.dp.toPx() } ?: 4 }) { ch, d ->
                            ch.consume(); e = e.copy(crop = dragCrop(e.crop, corner, d.x / size.width, d.y / size.height))
                        }
                    }) {
                        val c = e.crop; val l = c.left * size.width; val t = c.top * size.height; val r = c.right * size.width; val bt = c.bottom * size.height; val dim = Color(0x99000000)
                        drawRect(dim, Offset.Zero, Size(size.width, t)); drawRect(dim, Offset(0f, bt), Size(size.width, size.height - bt)); drawRect(dim, Offset(0f, t), Size(l, bt - t)); drawRect(dim, Offset(r, t), Size(size.width - r, bt - t))
                        drawRect(Color.White, Offset(l, t), Size(r - l, bt - t), style = Stroke(2.dp.toPx())); listOf(Offset(l, t), Offset(r, t), Offset(l, bt), Offset(r, bt)).forEach { drawCircle(Color.White, 10.dp.toPx(), it) }
                    }
                }
            } }
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(stringResource(R.string.brightness), style = MaterialTheme.typography.labelMedium); Slider(e.brightness, { e = e.copy(brightness = it) }, valueRange = -.25f..0.25f)
            Text(stringResource(R.string.contrast), style = MaterialTheme.typography.labelMedium); Slider(e.contrast, { e = e.copy(contrast = it) }, valueRange = .8f..1.3f)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { SecondaryButton(stringResource(R.string.rotate), { e = e.copy(rotation = (e.rotation + 90) % 360, crop = RectF(0f, 0f, 1f, 1f)) }, Modifier.weight(1f), Icons.AutoMirrored.Rounded.RotateRight); SecondaryButton(stringResource(R.string.reset), { e = PhotoEdit() }, Modifier.weight(1f)) }
        }
    } } }
}

internal fun dragCrop(c: RectF, corner: Int, dx: Float, dy: Float): RectF {
    val min = .15f; val r = RectF(c)
    if (corner == 4) { r.offset(dx.coerceIn(-c.left, 1 - c.right), dy.coerceIn(-c.top, 1 - c.bottom)); return r }
    if (corner == 0 || corner == 2) r.left = (c.left + dx).coerceIn(0f, c.right - min) else r.right = (c.right + dx).coerceIn(c.left + min, 1f)
    if (corner == 0 || corner == 1) r.top = (c.top + dy).coerceIn(0f, c.bottom - min) else r.bottom = (c.bottom + dy).coerceIn(c.top + min, 1f)
    return r
}

@Composable
private fun TextStep(l: Listing, update: ((Listing) -> Listing) -> Unit) {
    val catalog = LocalCatalog.current; val lang = lang(); val goods = l.kind == ListingKind.SELL || l.kind == ListingKind.WANTED; val attrs = attributeIds(l, catalog)
    if (goods) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Field(l.brand, { v -> update { it.copy(brand = v) } }, stringResource(R.string.brand), Modifier.weight(1f), maxLength = 60); Field(l.model, { v -> update { it.copy(model = v) } }, stringResource(R.string.model), Modifier.weight(1f), maxLength = 60) }
        Field(l.reference, { v -> update { it.copy(reference = v) } }, stringResource(R.string.reference_optional), maxLength = 60)
        Text(stringResource(R.string.condition), style = MaterialTheme.typography.titleSmall); ChoiceChips(Condition.entries, l.condition, { stringResource(it.label) }, { c -> update { it.copy(condition = c) } })
    }
    attrs.forEach { a -> Field(l.attributes[a.id].orEmpty(), { v -> update { it.copy(attributes = if (v.isBlank()) it.attributes - a.id else it.attributes + (a.id to v)) } }, a.name[lang], hint = a.hint, keyboard = if (a.numeric) KeyboardType.Number else KeyboardType.Text, maxLength = 100) }
    val sub = catalog.subcategory(l.categoryId, l.subcategoryId)?.name?.get(lang) ?: catalog.category(l.categoryId)?.name?.get(lang).orEmpty()
    val suggestion = if (!goods) null else ListingAssistant.suggestTitle(sub, l, l.condition?.let { stringResource(it.label) }, attrs.filter { it.inTitle }.mapNotNull { l.attributes[it.id] })
    HorizontalDivider()
    Field(l.title, { v -> update { it.copy(title = v) } }, stringResource(R.string.title), help = stringResource(R.string.title_help), maxLength = 120)
    if (suggestion != null && suggestion != l.title) Panel(Modifier.fillMaxWidth(), MaterialTheme.colorScheme.primaryContainer) {
        Text(stringResource(R.string.annonce_pro), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary); Text(suggestion, style = MaterialTheme.typography.titleSmall); TextButton({ update { it.copy(title = suggestion) } }) { Text(stringResource(R.string.use_title)) }
    }
    Field(l.description, { v -> update { it.copy(description = v) } }, stringResource(R.string.description), hint = stringResource(R.string.description_hint), minLines = 4, maxLength = 3000)
    if (l.kind == ListingKind.SELL) {
        if (l.condition?.isUsed == true) Field(l.defects, { v -> update { it.copy(defects = v) } }, stringResource(R.string.defects), help = stringResource(R.string.defects_help), maxLength = 500)
        Field(l.warranty, { v -> update { it.copy(warranty = v) } }, stringResource(R.string.warranty_optional), maxLength = 60)
    }
    Quality(l)
}

@Composable
private fun Quality(l: Listing) { val q = ListingAssistant.quality(l)
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text(stringResource(R.string.listing_quality), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall); Text(ltr("${q.score} %"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
        LinearProgressIndicator({ q.score / 100f }, Modifier.fillMaxWidth().padding(vertical = 8.dp)); q.tips.take(4).forEach { Text("• " + stringResource(it.label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp)) }
    }
}

/** Texte en cours de frappe conservé tel quel ; le montant n'est enregistré que s'il est valide. */
@Composable
fun MoneyField(value: Long?, onChange: (Long?) -> Unit, label: String, modifier: Modifier = Modifier, help: String? = null) {
    var text by rememberSaveable { mutableStateOf(value?.let(Money::toInput).orEmpty()) }
    LaunchedEffect(value) { if (Money.parse(text) != value && value != null) text = Money.toInput(value) }
    Field(text, { text = it; onChange(Money.parse(it)) }, label, modifier, suffix = "DT", help = help, keyboard = KeyboardType.Decimal, error = if (text.isNotBlank() && Money.parse(text) == null) stringResource(R.string.invalid_amount) else null)
}

@Composable
private fun PriceStep(l: Listing, update: ((Listing) -> Listing) -> Unit) {
    val modes = when (l.kind) { ListingKind.WANTED, ListingKind.TRANSPORT_REQUEST -> listOf(PriceMode.QUOTE, PriceMode.FIXED); else -> listOf(PriceMode.FIXED, PriceMode.NEGOTIABLE, PriceMode.QUOTE, PriceMode.FREE) }
    val buying = l.kind == ListingKind.WANTED || l.kind == ListingKind.TRANSPORT_REQUEST; val priced = l.priceMode == PriceMode.FIXED || l.priceMode == PriceMode.NEGOTIABLE
    ChoiceChips(modes, l.priceMode, { stringResource(if (buying) (if (it == PriceMode.QUOTE) R.string.best_offer else R.string.budget) else it.label) }, { m -> update { it.copy(priceMode = m) } })
    if (l.kind == ListingKind.CONSULTATION && l.priceMode == PriceMode.FREE) Notice(stringResource(R.string.free_means_free))
    if (l.kind == ListingKind.SELL) { Text(stringResource(R.string.sale_mode), style = MaterialTheme.typography.titleSmall); ChoiceChips(SaleMode.entries, l.saleMode, { stringResource(it.label) }, { m -> update { it.copy(saleMode = m) } }) }
    if (!priced) return
    MoneyField(l.priceMillimes, { v -> update { it.copy(priceMillimes = v) } }, stringResource(if (buying) R.string.budget else R.string.unit_price), help = l.priceMillimes?.let { money(it) })
    SelectField(stringResource(R.string.price_per), l.unit, PriceUnit.entries, { stringResource(it.label) }, { u -> update { it.copy(unit = u) } })
    if (l.kind != ListingKind.SELL) return
    MoneyField(l.oldPriceMillimes, { v -> update { it.copy(oldPriceMillimes = v) } }, stringResource(R.string.old_price), help = stringResource(R.string.old_price_help))
    if (l.saleMode == SaleMode.RETAIL) return
    Panel(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.price_by_quantity), style = MaterialTheme.typography.titleMedium); Text(stringResource(R.string.tiers_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(8.dp))
        l.tiers.forEachIndexed { i, t -> fun set(n: PriceTier) = update { d -> d.copy(tiers = d.tiers.mapIndexed { j, x -> if (j == i) n else x }) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(if (t.minQty == 0) "" else "${t.minQty}", { v -> if (v.all(Char::isDigit)) set(t.copy(minQty = v.toIntOrNull() ?: 0)) }, stringResource(R.string.from_qty), Modifier.weight(1f), keyboard = KeyboardType.Number, maxLength = 6)
                key(i, l.tiers.size) { MoneyField(t.unitMillimes.takeIf { it > 0 }, { v -> set(t.copy(unitMillimes = v ?: 0)) }, stringResource(R.string.unit_price), Modifier.weight(1.3f)) }
                IconButton({ update { d -> d.copy(tiers = d.tiers.filterIndexed { j, _ -> j != i }) } }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.remove)) }
            } }
        if (l.tiers.isNotEmpty() && l.priceMillimes != null && Pricing.validateTiers(l.priceMillimes!!, l.tiers) != null) Text(stringResource(R.string.issue_tiers), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        if (l.tiers.size < 6) TextButton({ update { d -> d.copy(tiers = d.tiers + PriceTier((d.tiers.lastOrNull()?.minQty ?: 1).let { if (it < 10) 10 else it * 2 }, 0)) } }) { Icon(Icons.Rounded.Add, null); Text(stringResource(R.string.add_tier)) }
    }
}

@Composable
private fun QuantityStep(l: Listing, update: ((Listing) -> Listing) -> Unit) {
    Text(stringResource(if (l.kind == ListingKind.WANTED) R.string.quantity_wanted else R.string.quantity_available), style = MaterialTheme.typography.titleSmall)
    QuantityStepper(l.quantity ?: 0, { q -> update { it.copy(quantity = q) } })
    if (l.kind == ListingKind.SELL && l.saleMode != SaleMode.RETAIL) { Text(stringResource(R.string.min_quantity), style = MaterialTheme.typography.titleSmall); QuantityStepper(l.minQuantity, { q -> update { it.copy(minQuantity = q) } })
        if (l.quantity != null && l.minQuantity > l.quantity!!) Text(stringResource(R.string.issue_min_quantity), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    SwitchRow(stringResource(if (l.kind == ListingKind.WANTED) R.string.delivery_wanted else R.string.delivery_possible), l.delivery, { v -> update { it.copy(delivery = v) } })
}

@Composable
private fun LocationStep(l: Listing, update: ((Listing) -> Listing) -> Unit) { val lang = lang()
    SelectField(stringResource(R.string.governorate), l.governorate.ifEmpty { null }, Governorates.all.map { it.first }, { Governorates.name(it, lang) }, { g -> update { it.copy(governorate = g, delegation = "") } })
    if (l.governorate.isNotEmpty()) SelectField(stringResource(R.string.delegation), l.delegation, listOf("") + Delegations.of(l.governorate).map { it.id }.sortedBy { Delegations.name(it, lang) }, { if (it.isEmpty()) stringResource(R.string.none) else Delegations.name(it, lang) }, { d -> update { it.copy(delegation = d) } })
    Field(l.city, { v -> update { it.copy(city = v) } }, stringResource(R.string.city_optional), maxLength = 60)
}

@Composable
private fun ContactStep(l: Listing, update: ((Listing) -> Listing) -> Unit) {
    Field(l.sellerName, { v -> update { it.copy(sellerName = v) } }, stringResource(R.string.name_or_shop), maxLength = 80)
    val bad = stringResource(R.string.issue_phone)
    Field(l.phone, { v -> update { it.copy(phone = v) } }, stringResource(R.string.phone_optional), hint = "20 123 456", keyboard = KeyboardType.Phone, maxLength = 20, error = if (l.phone.length >= 8 && ListingValidator.normalizePhone(l.phone) == null) bad else null)
    Field(l.whatsapp, { v -> update { it.copy(whatsapp = v) } }, stringResource(R.string.whatsapp_optional), keyboard = KeyboardType.Phone, maxLength = 20, error = if (l.whatsapp.length >= 8 && ListingValidator.normalizePhone(l.whatsapp) == null) bad else null)
    Panel(Modifier.fillMaxWidth()) { SwitchRow(stringResource(R.string.show_phone), l.showPhone, { v -> update { it.copy(showPhone = v) } }, body = stringResource(R.string.show_phone_body)) }
}

@Composable
private fun PreviewStep(l: Listing) {
    val server = LocalServer.current
    Notice(stringResource(if (!server.configured) R.string.publish_explain else if (server.signedIn) R.string.publish_online else R.string.need_account_publish), icon = Icons.Rounded.CloudUpload)
    if (server.configured && l.media.any { it.video }) Notice(stringResource(R.string.video_local))
    ListingCard(l, false, {}, {}, Modifier.fillMaxWidth(), large = true)
    if (l.description.isNotBlank()) Text(natural(l.description), style = MaterialTheme.typography.bodyLarge)
    if (l.tiers.isNotEmpty()) Panel(Modifier.fillMaxWidth()) { l.tiers.forEach { KeyValue(stringResource(R.string.qty_and_more, it.minQty), money(it.unitMillimes)) } }
    Quality(l)
}
