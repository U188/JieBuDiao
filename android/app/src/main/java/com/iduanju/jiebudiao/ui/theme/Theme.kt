package com.iduanju.jiebudiao.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

@Immutable
data class IdjColors(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val elevated: Color,
    val text: Color,
    val secondary: Color,
    val tertiary: Color,
    val accent: Color,
    val onAccent: Color,
    val ornamentGold: Color,
    val selectionFill: Color,
    val hairline: Color,
    val placeholder: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val liveDot: Color,
    val favorite: Color,
    val accentSoft: Color = accent.copy(alpha = if (dark) .16f else .10f),
    val accentLine: Color = accent.copy(alpha = if (dark) .40f else .32f),
    val glass: Color = surface.copy(alpha = if (dark) .86f else .82f),
    val glassBorder: Color = Color.White.copy(alpha = if (dark) .12f else .56f),
    val card: Color = surface,
    val cardBorder: Color = hairline,
    val thumb: Color = elevated,
    val sheet: Color = surface,
) {
    val mediaInk = Color.White
    val mediaBase = Color(0xFF0D0C0B)
    val disabled = text.copy(alpha = .38f)
    val heroShadow = if (dark) Color.Black.copy(alpha = .22f) else Color(0xFF402A12).copy(alpha = .12f)
    val accentWarm = warning
    val warmSoft = warning.copy(alpha = accentSoft.alpha)
    val ok = success
    val okSoft = success.copy(alpha = accentSoft.alpha)
    val dangerSoft = danger.copy(alpha = accentSoft.alpha)
    val bar = glass
    val rail = bg
    val pin = bg.copy(alpha = glass.alpha)
    val dim = Color.Black.copy(alpha = if (dark) .56f else .34f)
    val shadowSoft = heroShadow.copy(alpha = .06f)
    val shadowThumb = heroShadow.copy(alpha = .10f)
    val barShadow = heroShadow
    val ambientWarm = listOf(ornamentGold.copy(alpha = .06f), Color.Transparent)
    val ambientCool = ambientWarm
    val gold = if (dark) Color(0xFFFFC740) else Color(0xFFDB9A00)
    val silver = if (dark) Color(0xFFC7D1E6) else Color(0xFF8793AD)
    val bronze = if (dark) Color(0xFFDB8C52) else Color(0xFFC5733A)

    fun rankColor(r: Int): Color = when (r) { 1 -> gold; 2 -> silver; 3 -> bronze; else -> tertiary }

    fun mediaScrim(strong: Boolean = false) = Brush.verticalGradient(
        0f to mediaBase.copy(alpha = 0f), .45f to mediaBase.copy(alpha = .10f),
        1f to mediaBase.copy(alpha = if (strong) .85f else .72f),
    )
}

internal val IdjLightColors = IdjColors(
    dark = false,
    bg = Color(0xFFF8F3EA), surface = Color(0xFFFFFAF3), elevated = Color(0xFFFFFDF8),
    text = Color(0xFF211D17), secondary = Color(0xFF70665A), tertiary = Color(0xFF776A57),
    accent = Color(0xFF89642E), onAccent = Color(0xFFFFFAF3), ornamentGold = Color(0xFFC5A06A),
    selectionFill = Color(0xFFEBD3AC), hairline = Color(0xFFE8DDCD), placeholder = Color(0xFFECE4D8),
    success = Color(0xFF366849), warning = Color(0xFF875F1C), danger = Color(0xFFAA372D),
    liveDot = Color(0xFFD85C52), favorite = Color(0xFFAD4146),
)

val IdjDarkColors = IdjColors(
    dark = true,
    bg = Color(0xFF14120F), surface = Color(0xFF211E19), elevated = Color(0xFF2B261F),
    text = Color(0xFFF3EBDD), secondary = Color(0xFFB6A995), tertiary = Color(0xFFA69785),
    accent = Color(0xFFD9B98C), onAccent = Color(0xFF211D17), ornamentGold = Color(0xFFCDA871),
    selectionFill = Color(0xFF58442D), hairline = Color(0xFF39332A), placeholder = Color(0xFF302A22),
    success = Color(0xFF91C9A0), warning = Color(0xFFE9B975), danger = Color(0xFFFF8A7B),
    liveDot = Color(0xFFFF8A7B), favorite = Color(0xFFF69B9E),
)

internal fun IdjColors.materialScheme() = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    primary = accent, onPrimary = onAccent, primaryContainer = selectionFill, onPrimaryContainer = text,
    secondary = secondary, onSecondary = bg, secondaryContainer = selectionFill, onSecondaryContainer = text,
    tertiary = warning, onTertiary = bg, tertiaryContainer = selectionFill, onTertiaryContainer = text,
    background = bg, onBackground = text, surface = surface, onSurface = text,
    surfaceVariant = placeholder, onSurfaceVariant = secondary, surfaceTint = accent,
    surfaceDim = bg, surfaceBright = elevated, surfaceContainerLowest = bg,
    surfaceContainerLow = surface, surfaceContainer = surface, surfaceContainerHigh = elevated,
    surfaceContainerHighest = elevated, outline = secondary, outlineVariant = hairline,
    error = danger, onError = bg, errorContainer = elevated, onErrorContainer = danger,
    inverseSurface = text, inverseOnSurface = bg, inversePrimary = if (dark) IdjLightColors.accent else IdjDarkColors.accent,
)

val LocalIdjColors = staticCompositionLocalOf { IdjDarkColors }
val IdjThemeColors: IdjColors @Composable get() = LocalIdjColors.current

private val lightScheme = IdjLightColors.materialScheme()
private val darkScheme = IdjDarkColors.materialScheme()

@Composable
fun IdjTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalIdjColors provides if (dark) IdjDarkColors else IdjLightColors) {
        MaterialTheme(colorScheme = if (dark) darkScheme else lightScheme, content = content)
    }
}
