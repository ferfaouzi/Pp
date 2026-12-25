package tn.tunisoum.app.ui.theme

import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tn.tunisoum.app.R

/** Couleurs de base d'un thème ; le reste du schéma Material en est dérivé. [accent] sert aux promotions et alertes commerciales. */
data class Palette(val dark: Boolean, val primary: Color, val accent: Color, val background: Color, val surface: Color, val text: Color, val muted: Color)

private val DoorBlue = Color(0xFF0B4A7F)
private val Coral = Color(0xFFC7371B)
private val lightBase = Palette(false, DoorBlue, Coral, Color(0xFFF4F6F9), Color.White, Color(0xFF10202E), Color(0xFF50606E))
private val darkBase = Palette(true, Color(0xFF8CC4F2), Color(0xFFFF9A80), Color(0xFF0C1319), Color(0xFF151F28), Color(0xFFEAF1F7), Color(0xFFA6B5C2))

enum class ThemePreset(@StringRes val label: Int, private val light: Palette, private val dark: Palette = light) {
    SYSTEM(R.string.theme_system, lightBase, darkBase),
    PREMIUM_LIGHT(R.string.theme_premium_light, lightBase),
    PREMIUM_DARK(R.string.theme_premium_dark, darkBase),
    EMERALD(R.string.theme_emerald, Palette(false, Color(0xFF0A6447), Color(0xFFB3401D), Color(0xFFF1F7F4), Color.White, Color(0xFF0E241C), Color(0xFF4C6259))),
    ROYAL_BLUE(R.string.theme_royal_blue, Palette(false, Color(0xFF2440B8), Color(0xFFBB2D55), Color(0xFFF2F4FC), Color.White, Color(0xFF12183A), Color(0xFF545C80))),
    GOLD_BLACK(R.string.theme_gold_black, Palette(true, Color(0xFFE4BE66), Color(0xFFFF9E7A), Color(0xFF0B0A08), Color(0xFF1A1814), Color(0xFFF5F0E4), Color(0xFFB9AF9B))),
    GRAPHITE(R.string.theme_graphite, Palette(true, Color(0xFFFFB35C), Color(0xFF7FD1E8), Color(0xFF17191C), Color(0xFF22262A), Color(0xFFEDEFF1), Color(0xFFADB4BB))),
    SAND(R.string.theme_sand, Palette(false, Color(0xFF7A4A1E), Color(0xFF0E6377), Color(0xFFF5EDDF), Color(0xFFFFFAF1), Color(0xFF2E2114), Color(0xFF6B5A47))),
    VIOLET(R.string.theme_violet, Palette(true, Color(0xFFC3B2FF), Color(0xFF6FE0C4), Color(0xFF110E1F), Color(0xFF1C1830), Color(0xFFF0EDFB), Color(0xFFB0A9CC))),
    MINIMAL(R.string.theme_minimal, Palette(false, Color(0xFF1A1A1A), Color(0xFFB3261E), Color.White, Color.White, Color(0xFF111111), Color(0xFF595959)));

    fun palette(systemDark: Boolean) = if (systemDark) dark else light
    fun scheme(systemDark: Boolean): ColorScheme = palette(systemDark).toScheme()
}

private fun Palette.toScheme(): ColorScheme {
    val onStrong = if (dark) background else Color.White
    fun tint(c: Color, f: Float) = lerp(surface, c, f)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = primary, onPrimary = onStrong, primaryContainer = tint(primary, if (dark) .24f else .11f), onPrimaryContainer = if (dark) text else lerp(primary, Color.Black, .25f),
        secondary = primary, onSecondary = onStrong, secondaryContainer = tint(primary, if (dark) .24f else .11f), onSecondaryContainer = if (dark) text else lerp(primary, Color.Black, .25f),
        tertiary = accent, onTertiary = onStrong, tertiaryContainer = tint(accent, if (dark) .22f else .10f), onTertiaryContainer = if (dark) text else lerp(accent, Color.Black, .3f),
        background = background, onBackground = text, surface = background, onSurface = text, surfaceVariant = tint(text, .07f), onSurfaceVariant = muted,
        surfaceContainerLowest = surface, surfaceContainerLow = surface, surfaceContainer = surface, surfaceContainerHigh = surface, surfaceContainerHighest = tint(text, .07f),
        surfaceBright = surface, surfaceDim = background, surfaceTint = Color.Transparent, outline = lerp(surface, muted, .75f), outlineVariant = tint(text, .13f),
        inverseSurface = text, inverseOnSurface = background, inversePrimary = tint(primary, .6f),
        error = if (dark) Color(0xFFFFB4AB) else Color(0xFFB3261E), onError = if (dark) Color(0xFF410002) else Color.White,
    )
}

private val Plex = FontFamily(
    Font(R.font.plex_regular, FontWeight.Normal), Font(R.font.plex_medium, FontWeight.Medium),
    Font(R.font.plex_semibold, FontWeight.SemiBold), Font(R.font.plex_bold, FontWeight.Bold),
)
private fun style(size: Int, line: Int, w: FontWeight) = TextStyle(fontFamily = Plex, fontSize = size.sp, lineHeight = line.sp, fontWeight = w, platformStyle = PlatformTextStyle(includeFontPadding = false))
private val AppTypography = Typography(
    displaySmall = style(34, 44, FontWeight.Bold), headlineLarge = style(30, 40, FontWeight.Bold), headlineMedium = style(26, 36, FontWeight.Bold), headlineSmall = style(22, 32, FontWeight.Bold),
    titleLarge = style(20, 30, FontWeight.Bold), titleMedium = style(17, 26, FontWeight.SemiBold), titleSmall = style(15, 23, FontWeight.SemiBold),
    bodyLarge = style(16, 26, FontWeight.Normal), bodyMedium = style(15, 23, FontWeight.Normal), bodySmall = style(13, 20, FontWeight.Normal),
    labelLarge = style(15, 22, FontWeight.SemiBold), labelMedium = style(13, 19, FontWeight.Medium), labelSmall = style(12, 17, FontWeight.Medium),
)
private val AppShapes = Shapes(extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(18.dp), extraLarge = RoundedCornerShape(26.dp))

/** Silhouette de porte à arc, motif récurrent de l'identité TUNISOUM. */
val ArchShape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp, bottomStart = 10.dp, bottomEnd = 10.dp)

@Composable
fun TunisoumTheme(preset: ThemePreset = ThemePreset.SYSTEM, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val view = LocalView.current
    // Les barres du système suivent le thème choisi dans l'application, pas celui du téléphone.
    val dark = preset.palette(systemDark).dark
    if (!view.isInEditMode) DisposableEffect(dark) {
        (view.context as? ComponentActivity)?.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(0xE6FFFFFF.toInt(), 0x801B1B1B.toInt()) { dark },
        )
        onDispose {}
    }
    MaterialTheme(colorScheme = preset.scheme(systemDark), typography = AppTypography, shapes = AppShapes, content = content)
}
