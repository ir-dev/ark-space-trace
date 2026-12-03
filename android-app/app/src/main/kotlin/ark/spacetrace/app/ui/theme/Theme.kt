package ark.spacetrace.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ark.spacetrace.app.R

/**
 * Ark Space Trace look: a deep-blue space background, warm readable text, a few restrained bright
 * accents. Two themes:
 * - Space (default): deep blue, cream text.
 * - Night viewing: dimmer everything (not just red), for use outdoors in the dark. It is still a
 *   lit screen; the parent area suggests turning screen brightness down too.
 * Contrast: body text on background is ≥ 7:1 in both themes (docs/accessibility.md).
 */
@Immutable
data class SpacePalette(
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val text: Color,
    val textMuted: Color,
    val accent: Color,       // warm yellow: primary actions
    val accent2: Color,      // teal: Sky
    val accent3: Color,      // coral: Explore
    val accent4: Color,      // lavender: Learn
    val outline: Color,
    val good: Color,
    val caution: Color,
    val skyTop: Color,
    val skyHorizon: Color,
    val ground: Color,
    /** Two soft colour clouds in the backdrop behind every screen (kept faint: no glow effects). */
    val nebulaA: Color,
    val nebulaB: Color,
    /** Text and icons drawn on an accent-coloured button face. */
    val onAccent: Color,
    val isNight: Boolean,
) {
    /** The darker "lip" under a chunky button face, so it reads as something to press. */
    fun shade(c: Color, amount: Float = 0.38f): Color = lerp(c, Color.Black, amount)

    /** A lighter top for a button face. */
    fun light(c: Color, amount: Float = 0.18f): Color = lerp(c, Color.White, if (isNight) amount * 0.4f else amount)
}

val SpaceColors = SpacePalette(
    background = Color(0xFF0B1630),
    surface = Color(0xFF15264D),
    surfaceHigh = Color(0xFF1E3363),
    text = Color(0xFFFFF4E0),
    textMuted = Color(0xFFD5CCBA),
    accent = Color(0xFFFFC94D),
    accent2 = Color(0xFF5ED6C9),
    accent3 = Color(0xFFFF9A76),
    accent4 = Color(0xFFC3A8F0),
    outline = Color(0xFF4A5E8C),
    good = Color(0xFF8FE3A0),
    caution = Color(0xFFFFC94D),
    skyTop = Color(0xFF060C1F),
    skyHorizon = Color(0xFF1A2E5C),
    ground = Color(0xFF1B2416),
    nebulaA = Color(0xFF4A2F8F),
    nebulaB = Color(0xFF0F5A73),
    onAccent = Color(0xFF1A1400),
    isNight = false,
)

val NightColors = SpacePalette(
    background = Color(0xFF05070D),
    surface = Color(0xFF0E1220),
    surfaceHigh = Color(0xFF151A2C),
    text = Color(0xFFC9B99A),
    textMuted = Color(0xFF9C8F78),
    accent = Color(0xFFB08A3A),
    accent2 = Color(0xFF3F8F87),
    accent3 = Color(0xFFA8664F),
    accent4 = Color(0xFF7F6EA3),
    outline = Color(0xFF2E3550),
    good = Color(0xFF6A9F75),
    caution = Color(0xFFB08A3A),
    skyTop = Color(0xFF020308),
    skyHorizon = Color(0xFF0A1020),
    ground = Color(0xFF0B0F0A),
    nebulaA = Color(0xFF1A1430),
    nebulaB = Color(0xFF0A1E26),
    onAccent = Color(0xFF1A1400),
    isNight = true,
)

val LocalSpace = staticCompositionLocalOf { SpaceColors }

private fun scheme(p: SpacePalette): ColorScheme = darkColorScheme(
    primary = p.accent,
    onPrimary = p.onAccent,
    secondary = p.accent2,
    onSecondary = Color(0xFF00201D),
    tertiary = p.accent4,
    background = p.background,
    onBackground = p.text,
    surface = p.surface,
    onSurface = p.text,
    surfaceVariant = p.surfaceHigh,
    onSurfaceVariant = p.textMuted,
    surfaceContainer = p.surface,
    surfaceContainerHigh = p.surfaceHigh,
    surfaceContainerHighest = p.surfaceHigh,
    outline = p.outline,
    error = Color(0xFFFFB4A8),
)

// Fonts, both bundled (no download, works offline) under the SIL Open Font License 1.1:
// Fredoka (rounded, friendly) for headings and buttons, Nunito (rounded, very readable) for reading
// text. Each is one variable font file; the weights below are instances of it (API 26+).
private fun variable(res: Int, weight: Int) =
    Font(res, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

val Fredoka = FontFamily(variable(R.font.fredoka, 400), variable(R.font.fredoka, 500), variable(R.font.fredoka, 600), variable(R.font.fredoka, 700))
val Nunito = FontFamily(
    variable(R.font.nunito, 400), variable(R.font.nunito, 500), variable(R.font.nunito, 600),
    variable(R.font.nunito, 700), variable(R.font.nunito, 800), variable(R.font.nunito, 900),
)

/** Larger than Material defaults: primary reading text is 18 sp. All sizes scale with the font setting. */
// Headings wrap in balanced lines ("Explore / around Earth", not "Explore around / Earth").
private val ArkTypography = Typography(
    displayMedium = TextStyle(fontFamily = Fredoka, lineBreak = LineBreak.Heading, fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.SemiBold),
    displaySmall = TextStyle(fontFamily = Fredoka, lineBreak = LineBreak.Heading, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = TextStyle(fontFamily = Fredoka, lineBreak = LineBreak.Heading, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontFamily = Fredoka, lineBreak = LineBreak.Heading, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontFamily = Fredoka, lineBreak = LineBreak.Heading, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontFamily = Fredoka, lineBreak = LineBreak.Heading, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontFamily = Nunito, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold),
    bodyLarge = TextStyle(fontFamily = Nunito, fontSize = 18.sp, lineHeight = 27.sp, fontWeight = FontWeight.Medium),
    bodyMedium = TextStyle(fontFamily = Nunito, fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium),
    bodySmall = TextStyle(fontFamily = Nunito, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelLarge = TextStyle(fontFamily = Fredoka, fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontFamily = Nunito, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold),
    labelSmall = TextStyle(fontFamily = Nunito, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold),
)

/** Big soft corners everywhere: text fields, menus and dialogs follow these. */
private val ArkShapes = Shapes(
    extraSmall = RoundedCornerShape(16.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ArkTheme(night: Boolean = false, content: @Composable () -> Unit) {
    val palette = if (night) NightColors else SpaceColors
    androidx.compose.runtime.CompositionLocalProvider(LocalSpace provides palette) {
        MaterialTheme(colorScheme = scheme(palette), typography = ArkTypography, shapes = ArkShapes, content = content)
    }
}
