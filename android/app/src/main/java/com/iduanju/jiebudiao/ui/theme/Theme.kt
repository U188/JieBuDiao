package com.iduanju.jiebudiao.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import com.iduanju.jiebudiao.R
import com.iduanju.jiebudiao.ui.components.DesignTokens

/**
 * Editorial (dark) / Porcelain (light) transcription of the ScreenBench guides
 * and tokens (workspace/proactivity/screenbench-20261220/repo/styles) checked
 * against the imagine_media mockups. Dark is a warm-black magazine page —
 * ivory text, champagne gold as the only accent; light is cream porcelain
 * with translucent-white cards and a deepened gold that stays readable on
 * cream. Screens use these tokens instead of ad-hoc colours.
 */
@androidx.compose.runtime.Immutable
data class IdjColors(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val elevated: Color,
    val text: Color,
    val secondary: Color,
    val accent: Color,
    val accentWarm: Color,
    val tertiary: Color,
    val glass: Color,
    val glassBorder: Color,
    val hairline: Color,
    val accentSoft: Color,
    val accentLine: Color,
    val onAccent: Color,
    val warmSoft: Color,
    val ok: Color,
    val okSoft: Color,
    val card: Color,
    val cardBorder: Color,
    val thumb: Color,
    val bar: Color,
    val sheet: Color,
    val rail: Color,
    val gold: Color,
    val silver: Color,
    val bronze: Color,
    val pin: Color,
    val dim: Color,
    val shadowSoft: Color,
    val shadowThumb: Color,
    val barShadow: Color,
    val ambientWarm: List<Color>,
    val ambientCool: List<Color>,
    /** Destructive actions, failures and the LIVE dot; semantic red stays small-area. */
    val danger: Color,
    val dangerSoft: Color,
    /** Favorited marker, converged from pink to the theme gold. */
    val favorite: Color,
    val chip: Color,
    val chipBorder: Color,
    val chipSelected: Color,
    val onChipSelected: Color,
    /** Theme-dependent card-surface parameters (Editorial 3–14 / Porcelain 24–26). */
    val radiusCard: Dp,
    val radiusThumb: Dp,
    val radiusSheet: Dp,
    val radiusControl: Dp,
    val radiusChip: Dp,
    val cardElevation: Dp,
) {
    fun rankColor(r: Int): Color = when (r) { 1 -> gold; 2 -> silver; 3 -> bronze; else -> tertiary }
}

private val DarkRadii = DesignTokens.Radii.editorial
private val LightRadii = DesignTokens.Radii.porcelain

private val Dark = IdjColors(
    dark = true,
    bg = Color(0xFF14120F),
    surface = Color(0xFF1D1A16),
    elevated = Color(0xFF2A2620),
    text = Color(0xFFEFE8DC),
    secondary = Color(0xFF998F82),
    accent = Color(0xFFD9B98C),
    accentWarm = Color(0xFFD9B98C),
    tertiary = Color(0xA3998F82),
    glass = Color(0xB31D1A16),
    glassBorder = Color(0x21EFE8DC),
    hairline = Color(0x29EFE8DC),
    accentSoft = Color(0x26D9B98C),
    accentLine = Color(0x70D9B98C),
    onAccent = Color(0xFF14120F),
    warmSoft = Color(0x26D9B98C),
    ok = Color(0xFF5FD08A),
    okSoft = Color(0x245FD08A),
    card = Color(0x14EFE8DC),
    cardBorder = Color(0x1FEFE8DC),
    thumb = Color(0xFF2A2620),
    bar = Color(0xE014120F),
    sheet = Color(0xF21D1A16),
    rail = Color(0x0FEFE8DC),
    gold = Color(0xFFD9B98C),
    silver = Color(0xFFC9BFAE),
    bronze = Color(0xFFB07A4F),
    pin = Color(0xD914120F),
    dim = Color(0x8F0D0B09),
    shadowSoft = Color(0x00000000),
    shadowThumb = Color(0x00000000),
    barShadow = Color(0x57000000),
    ambientWarm = listOf(Color(0x14D9B98C), Color(0x08D9B98C)),
    ambientCool = listOf(Color(0x00000000), Color(0x00000000)),
    danger = Color(0xFFFF6B6B),
    dangerSoft = Color(0x29FF6B6B),
    favorite = Color(0xFFD9B98C),
    chip = Color(0x00000000),
    chipBorder = Color(0x40EFE8DC),
    chipSelected = Color(0xFFEFE8DC),
    onChipSelected = Color(0xFF14120F),
    radiusCard = DarkRadii.card,
    radiusThumb = DarkRadii.thumb,
    radiusSheet = DarkRadii.sheet,
    radiusControl = DarkRadii.control,
    radiusChip = DarkRadii.chip,
    cardElevation = DarkRadii.cardElevation,
)

// Contrast tradeoff, explicit: the light accent is NOT the champagne
// original. Champagne #D9B98C (the dark theme's only accent, kept as-is,
// no vermilion anywhere in the app theme) is 1.71:1 on warm white
// #FAF5EB, so light uses deep gold #856228 — same hue family, 5.12:1.
// Light surfaces are solid warm white (not translucent white over cream,
// which read grey); card borders are a low-alpha gold-brown so card
// edges stay visible on the pale ground.
private val DeepGold = Color(0xFF856228)

private val Light = IdjColors(
    dark = false,
    bg = Color(0xFFFAF5EB),
    surface = Color(0xFFFFFDF8),
    elevated = Color(0xFFF5EDDE),
    text = Color(0xFF161514),
    secondary = Color(0xFF8A7F72),
    accent = DeepGold,
    accentWarm = DeepGold,
    tertiary = Color(0xAD8A7F72),
    glass = Color(0x8CFFFFFF),
    glassBorder = Color(0xE6FFFFFF),
    hairline = Color(0x1F2A2118),
    accentSoft = Color(0x1F856228),
    accentLine = Color(0x5C856228),
    onAccent = Color(0xFFFAF5EB),
    warmSoft = Color(0x1F856228),
    ok = Color(0xFF1E9E57),
    okSoft = Color(0x1F1E9E57),
    card = Color(0xFFFFFDF8),
    cardBorder = Color(0x2E8C6D3F),
    thumb = Color(0xFFF7F0E0),
    bar = Color(0xD9FBF7EE),
    sheet = Color(0xFFF9F4EA),
    rail = Color(0x0D161514),
    gold = DeepGold,
    silver = Color(0xFF9A8F7D),
    bronze = Color(0xFFA9713F),
    pin = Color(0xD6FAF5EB),
    dim = Color(0x57161514),
    shadowSoft = Color(0x2E483022),
    shadowThumb = Color(0x24483022),
    barShadow = Color(0x1F483022),
    ambientWarm = listOf(Color(0x26FFE3D3), Color(0x14F5E2C9)),
    ambientCool = listOf(Color(0x00000000), Color(0x00000000)),
    danger = Color(0xFFE5484D),
    dangerSoft = Color(0x1AE5484D),
    favorite = DeepGold,
    chip = Color(0xC7FFFFFF),
    chipBorder = Color(0xE6FFFFFF),
    chipSelected = Color(0xFFEAD9B8),
    onChipSelected = Color(0xFF161514),
    radiusCard = LightRadii.card,
    radiusThumb = LightRadii.thumb,
    radiusSheet = LightRadii.sheet,
    radiusControl = LightRadii.control,
    radiusChip = LightRadii.chip,
    cardElevation = LightRadii.cardElevation,
)

val LocalIdjColors = staticCompositionLocalOf { Dark }

/**
 * Bundled Source Han Serif (Noto Serif CJK SC Regular, subset in
 * res/font/source_han_serif_regular.otf: GB2312 hanzi/symbols + Latin,
 * digits and punctuation) for every Editorial serif voice. The system
 * "serif" device family stays in the same FontFamily list after the
 * bundled face (normal and italic) as the missing-glyph fallback, so a
 * character outside the subset renders in system serif instead of a
 * tofu box. Only weight 400 exists: Editorial titles are never Bold
 * (tokens.css --display-weight/--heading-weight/--strong-weight: 400).
 */
val IdjSerifFamily = FontFamily(
    listOf(
        Font(R.font.source_han_serif_regular, FontWeight.Normal, FontStyle.Normal),
        Font(R.font.source_han_serif_regular, FontWeight.Normal, FontStyle.Italic),
        Font(DeviceFontFamilyName("serif"), FontWeight.Normal, FontStyle.Normal),
        Font(DeviceFontFamilyName("serif"), FontWeight.Normal, FontStyle.Italic),
    ),
)

/**
 * Editorial type at the ScreenBench workbench originals (tokens.css):
 * display 40sp / title 28sp / heading 19sp, all Source Han Serif weight
 * 400, display tracking -0.02em, title/heading tracking -0.01em; Sans
 * body with loose leading; labels 11sp weight 500 tracked 0.16em for
 * uppercase column names (callers uppercase: Compose has no
 * text-transform). Sizes come from DesignTokens.Type.
 */
private val IdjTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = IdjSerifFamily, fontWeight = FontWeight.Normal,
        fontSize = DesignTokens.Type.display, lineHeight = DesignTokens.Type.displayLineHeight,
        letterSpacing = DesignTokens.Type.displayTracking,
    ),
    titleLarge = TextStyle(
        fontFamily = IdjSerifFamily, fontWeight = FontWeight.Normal,
        fontSize = DesignTokens.Type.title, lineHeight = DesignTokens.Type.titleLineHeight,
        letterSpacing = DesignTokens.Type.titleTracking,
    ),
    headlineMedium = TextStyle(
        fontFamily = IdjSerifFamily, fontWeight = FontWeight.Normal,
        fontSize = DesignTokens.Type.heading, lineHeight = DesignTokens.Type.headingLineHeight,
        letterSpacing = DesignTokens.Type.headingTracking,
    ),
    titleMedium = TextStyle(
        fontFamily = IdjSerifFamily, fontWeight = FontWeight.Normal,
        fontSize = DesignTokens.Type.listTitle, lineHeight = DesignTokens.Type.listTitleLineHeight,
        letterSpacing = DesignTokens.Type.listTitleTracking,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
        fontSize = DesignTokens.Type.bodyMedium, lineHeight = DesignTokens.Type.bodyMediumLineHeight,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        fontSize = DesignTokens.Type.body, lineHeight = DesignTokens.Type.bodyLineHeight,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        fontSize = DesignTokens.Type.bodyMedium, lineHeight = DesignTokens.Type.bodyMediumLineHeight,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal,
        fontSize = DesignTokens.Type.bodySmall, lineHeight = DesignTokens.Type.bodySmallLineHeight,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
        fontSize = DesignTokens.Type.label, lineHeight = DesignTokens.Type.labelLineHeight,
        letterSpacing = DesignTokens.Type.labelTracking,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
        fontSize = DesignTokens.Type.label, lineHeight = DesignTokens.Type.labelLineHeight,
        letterSpacing = DesignTokens.Type.labelTracking,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium,
        fontSize = DesignTokens.Type.labelSmall, lineHeight = DesignTokens.Type.labelLineHeight,
        letterSpacing = DesignTokens.Type.labelTracking,
    ),
)

/** Signature rating: serif italic in theme gold (Editorial price/rating voice). */
val IdjRatingStyle: TextStyle
    @Composable get() = TextStyle(
        fontFamily = IdjSerifFamily, fontStyle = FontStyle.Italic,
        fontWeight = FontWeight.Normal, fontSize = DesignTokens.Type.rating,
        lineHeight = DesignTokens.Type.ratingLineHeight, color = LocalIdjColors.current.gold,
    )

/** The player, image viewer and readers stay dark: wrap them in `IdjTheme(dark = true)`. */
@Composable
fun IdjTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) Dark else Light
    val scheme = if (dark) darkColorScheme(
        primary = colors.accent, onPrimary = colors.onAccent, background = colors.bg,
        surface = colors.surface, onBackground = colors.text, onSurface = colors.text,
        secondary = colors.secondary, error = colors.danger, surfaceContainer = colors.sheet, surfaceContainerLow = colors.sheet,
        surfaceContainerHigh = colors.sheet, outline = colors.glassBorder, outlineVariant = colors.hairline,
    ) else lightColorScheme(
        primary = colors.accent, onPrimary = colors.onAccent, background = colors.bg,
        surface = colors.surface, onBackground = colors.text, onSurface = colors.text,
        secondary = colors.secondary, error = colors.danger, surfaceContainer = colors.sheet, surfaceContainerLow = colors.sheet,
        surfaceContainerHigh = colors.sheet, outline = colors.glassBorder, outlineVariant = colors.hairline,
    )
    CompositionLocalProvider(LocalIdjColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = IdjTypography, content = content)
    }
}

val IdjThemeColors: IdjColors
    @Composable get() = LocalIdjColors.current

/** The player always renders on black with the dark palette (spec `.pl`), whatever the app theme is. */
val IdjDarkColors: IdjColors get() = Dark
