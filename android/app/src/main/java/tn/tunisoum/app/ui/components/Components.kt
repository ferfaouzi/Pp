package tn.tunisoum.app.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tn.tunisoum.app.R
import tn.tunisoum.app.ui.*
import tn.tunisoum.domain.*
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScreen(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}, bottomBar: @Composable () -> Unit = {},
    snackbar: SnackbarHostState? = null, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(natural(title), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } }, actions = actions)
        },
        bottomBar = bottomBar, snackbarHost = { snackbar?.let { SnackbarHost(it) } }, content = content)
}

@Composable
fun SectionHeader(title: String, onAll: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 22.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
        if (onAll != null) TextButton(onAll) { Text(stringResource(R.string.see_all)) }
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.surfaceContainer, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    if (onClick != null) Surface(onClick, modifier, shape = MaterialTheme.shapes.large, color = color, border = border) { Column(Modifier.padding(16.dp), content = content) }
    else Surface(modifier, shape = MaterialTheme.shapes.large, color = color, border = border) { Column(Modifier.padding(16.dp), content = content) }
}

@Composable
fun Tag(text: String, container: Color = MaterialTheme.colorScheme.surfaceVariant, content: Color = MaterialTheme.colorScheme.onSurface, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.extraSmall, color = container, contentColor = content) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, null, Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)) }
            Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}
@Composable fun DemoTag(modifier: Modifier = Modifier) = Tag(stringResource(R.string.demo), Color(0xE6FFE08A), Color(0xFF3A2A00), modifier = modifier)

enum class NoticeTone { INFO, WARNING }
@Composable
fun Notice(text: String, modifier: Modifier = Modifier, tone: NoticeTone = NoticeTone.INFO, icon: ImageVector = if (tone == NoticeTone.INFO) Icons.Rounded.Info else Icons.Rounded.WarningAmber,
    action: (@Composable () -> Unit)? = null) {
    val warn = tone == NoticeTone.WARNING
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = if (warn) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer,
        contentColor = if (warn) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Icon(icon, null, Modifier.size(22.dp)); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text(text, style = MaterialTheme.typography.bodyMedium); action?.invoke() }
        }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp, 96.dp).clip(tn.tunisoum.app.ui.theme.ArchShape).background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) {
            Icon(icon, null, Modifier.size(38.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 360.dp))
        if (action != null) { Spacer(Modifier.height(18.dp)); PrimaryButton(action, onAction) }
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) =
    Button(onClick, modifier.heightIn(min = 52.dp), enabled = enabled, shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 18.dp)) { ButtonContent(text, icon) }
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) =
    OutlinedButton(onClick, modifier.heightIn(min = 52.dp), enabled = enabled, shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 14.dp)) { ButtonContent(text, icon) }
@Composable private fun ButtonContent(text: String, icon: ImageVector?) {
    if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
    Text(text, maxLines = 2, textAlign = TextAlign.Center)
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, hint: String = "", help: String? = null, error: String? = null, suffix: String? = null,
    keyboard: KeyboardType = KeyboardType.Text, minLines: Int = 1, maxLength: Int = 200) =
    OutlinedTextField(value, { onChange(it.take(maxLength)) }, modifier.fillMaxWidth(), label = { Text(label) }, placeholder = if (hint.isNotBlank()) ({ Text(hint) }) else null,
        supportingText = (error ?: help)?.let { { Text(it) } }, isError = error != null, suffix = suffix?.let { { Text(it) } }, singleLine = minLines == 1, minLines = minLines,
        shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = keyboard))

@Composable
fun PasswordField(value: String, onChange: (String) -> Unit, label: String, help: String? = null, error: String? = null) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(value, { onChange(it.take(Api.MAX_PASSWORD)) }, Modifier.fillMaxWidth(), label = { Text(label) }, supportingText = (error ?: help)?.let { { Text(it) } }, isError = error != null, singleLine = true, shape = MaterialTheme.shapes.medium,
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = { IconButton({ shown = !shown }) { Icon(if (shown) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, stringResource(if (shown) R.string.hide_password else R.string.show_password)) } })
}

/** Toujours présentée comme une publicité, jamais mélangée aux annonces. */
@Composable
fun AdBanner(ad: Ad, base: String, onClick: () -> Unit, modifier: Modifier = Modifier) = Panel(modifier.fillMaxWidth(), MaterialTheme.colorScheme.secondaryContainer, if (ad.url.startsWith("https://")) onClick else null) { Row(verticalAlignment = Alignment.CenterVertically) {
    ad.mediaId?.let { AsyncImage(tn.tunisoum.app.data.remoteMedia(base, it).thumb, null, Modifier.size(64.dp).clip(MaterialTheme.shapes.small), contentScale = ContentScale.Crop); Spacer(Modifier.width(12.dp)) }
    Column { Text(stringResource(R.string.ad_label), style = MaterialTheme.typography.labelSmall); Text(natural(ad.title), style = MaterialTheme.typography.titleSmall); if (ad.body.isNotBlank()) Text(natural(ad.body), style = MaterialTheme.typography.bodySmall) }
} }

/** Champ à choix : ouvre une liste plein écran lisible plutôt qu'un petit menu. */
@Composable
fun <T> SelectField(label: String, selected: T?, options: List<T>, text: @Composable (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier, error: String? = null) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        Surface({ open = true }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = Color.Transparent,
            border = BorderStroke(1.dp, if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline)) {
            Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = if (selected == null) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (selected != null) Text(text(selected), style = MaterialTheme.typography.bodyLarge)
                }
                Icon(Icons.Rounded.ExpandMore, null)
            }
        }
        if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
    }
    if (open) AlertDialog({ open = false }, confirmButton = { TextButton({ open = false }) { Text(stringResource(R.string.close)) } }, title = { Text(label) }, text = {
        LazyColumn { items(options) { o ->
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.RadioButton) { onSelect(o); open = false }.heightIn(min = 50.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(text(o), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (o == selected) FontWeight.Bold else null)
                if (o == selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
            }
        } }
    })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceChips(options: List<T>, selected: T?, text: @Composable (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) =
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        options.forEach { o -> FilterChip(o == selected, { onSelect(o) }, { Text(text(o), Modifier.padding(vertical = 8.dp)) }, shape = MaterialTheme.shapes.small) }
    }

@Composable
fun QuantityStepper(value: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    FilledTonalIconButton({ onChange((value - 1).coerceAtLeast(1)) }, Modifier.size(48.dp), enabled = value > 1) { Icon(Icons.Rounded.Remove, stringResource(R.string.less)) }
    OutlinedTextField(if (value == 0) "" else value.toString(), { s -> if (s.length <= 6 && s.all(Char::isDigit)) onChange(s.toIntOrNull() ?: 0) }, Modifier.padding(horizontal = 8.dp).width(96.dp),
        singleLine = true, textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center), shape = MaterialTheme.shapes.medium, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    FilledTonalIconButton({ onChange((value + 1).coerceAtMost(999_999)) }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Add, stringResource(R.string.more)) }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, body: String? = null) =
    Row(modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!checked) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.titleSmall); if (body != null) Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Spacer(Modifier.width(12.dp)); Switch(checked, null)
    }

@Composable
fun KeyValue(key: String, value: String, strong: Boolean = false, color: Color = MaterialTheme.colorScheme.onSurface) =
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Text(key, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(12.dp))
        Text(natural(value), Modifier.weight(1.2f), style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium, fontWeight = if (strong) FontWeight.Bold else FontWeight.Medium, color = color, textAlign = TextAlign.End)
    }

/** Photo d'annonce ; sans photo, une vignette de catégorie remplace l'image sans prétendre montrer le produit. */
@Composable
fun ListingImage(l: Listing, modifier: Modifier = Modifier, large: Boolean = false) {
    val cover = l.cover
    if (cover != null) AsyncImage(if (large) cover.medium else cover.thumb, l.title, modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
    else Box(modifier.background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) {
        val icon = if (l.kind == ListingKind.SELL) categoryIcon(LocalCatalog.current.category(l.categoryId)?.icon ?: "") else kindIcon(l.kind)
        Icon(icon, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun PriceBlock(l: Listing, modifier: Modifier = Modifier, big: Boolean = false) = Column(modifier) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(priceLabel(l), style = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1)
        if (l.hasPrice && (l.unit != PriceUnit.PIECE)) Text(" / " + stringResource(l.unit.label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(bottom = if (big) 5.dp else 2.dp))
    }
    if (l.hasPrice) {
        val second = LocalSecondPrice.current(l.priceMillimes!!)
        if (second != null) Text("≈ " + ltr(second), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (l.oldPriceMillimes != null) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(money(l.oldPriceMillimes!!), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textDecoration = TextDecoration.LineThrough, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Text(ltr("−" + Calculators.percentChange(l.oldPriceMillimes!! - l.priceMillimes!!, l.oldPriceMillimes!!).setScale(0, java.math.RoundingMode.DOWN) + " %"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
        }
    }
}

@Composable fun placeName(l: Listing): String = listOf(l.city, Delegations.name(l.delegation, lang()), Governorates.name(l.governorate, lang())).filter { it.isNotBlank() }.distinct().joinToString("، ".takeIf { lang() == "ar" } ?: ", ")

@Composable
private fun badges(l: Listing) { // au plus une information commerciale clé sur la photo
    when {
        l.promoted -> Tag(stringResource(R.string.promoted), MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary)
        l.kind != ListingKind.SELL -> Tag(stringResource(l.kind.label), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
        l.saleMode != SaleMode.RETAIL -> Tag(stringResource(l.saleMode.label), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
        l.condition?.isUsed == true -> Tag(stringResource(R.string.used), MaterialTheme.colorScheme.inverseSurface, MaterialTheme.colorScheme.inverseOnSurface)
    }
}

@Composable
fun FavoriteButton(on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) =
    Surface(onClick, modifier.size(42.dp), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .92f)) {
        Box(contentAlignment = Alignment.Center) { Icon(if (on) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, stringResource(if (on) R.string.remove_favorite else R.string.add_favorite), Modifier.size(22.dp),
            tint = if (on) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface) }
    }

@Composable
fun ListingCard(l: Listing, favorite: Boolean, onClick: () -> Unit, onFavorite: () -> Unit, modifier: Modifier = Modifier, large: Boolean = false) =
    Surface(onClick, modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column {
            Box {
                ListingImage(l, Modifier.fillMaxWidth().aspectRatio(if (large) 1.15f else 1f), large)
                Row(Modifier.padding(10.dp).align(Alignment.TopStart)) { if (l.isDemo) DemoTag() }
                Box(Modifier.padding(10.dp).align(Alignment.BottomStart)) { badges(l) }
                FavoriteButton(favorite, onFavorite, Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
                PriceBlock(l, big = large)
                Spacer(Modifier.height(4.dp))
                Text(natural(l.title), style = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium, minLines = if (large) 1 else 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Place(l)
            }
        }
    }

/** Position de la recherche en cours, pour écrire la distance sous le lieu. */
val LocalNear = compositionLocalOf<GeoPoint?> { null }
@Composable fun Place(l: Listing) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Rounded.Place, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(3.dp))
    val km = SearchEngine.distanceKm(l, LocalNear.current)
    Text(placeName(l) + (km?.let { " · " + stringResource(R.string.about_km, it.roundToInt()) } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun ListingLine(l: Listing, onClick: () -> Unit, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) =
    Surface(onClick, modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box { ListingImage(l, Modifier.size(104.dp).clip(MaterialTheme.shapes.medium)); if (l.isDemo) DemoTag(Modifier.padding(6.dp)) else if (l.promoted) Tag(stringResource(R.string.promoted), MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary, modifier = Modifier.padding(6.dp)) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(natural(l.title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp)); PriceBlock(l); Spacer(Modifier.height(3.dp)); Place(l)
            }
            trailing()
        }
    }
