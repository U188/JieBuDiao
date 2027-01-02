package com.iduanju.jiebudiao.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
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
    val inversePrimary: Color,
    val tabbar: Color,
    val miniSurface: Color,
    val dockSelection: Color,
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
    internal val overlayColors: IdjColors? = null,
) {
    val mediaInk = Color.White
    val mediaBase = Color(0xFF0D0C0B)
    val disabled = text.copy(alpha = if (dark) .46f else .55f)
    internal val textVeil = if (dark) .90f else .97f
    val heroShadow = if (dark) Color.Black.copy(alpha = .22f) else Color(0xFF203C55).copy(alpha = .12f)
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

internal val IdjLightColors get() = bundledSkins.original.branch(false).base
val IdjDarkColors get() = bundledSkins.original.branch(true).base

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
    inverseSurface = text, inverseOnSurface = bg, inversePrimary = inversePrimary,
)

val LocalIdjColors = staticCompositionLocalOf { IdjDarkColors }
val IdjThemeColors: IdjColors @Composable get() = LocalIdjColors.current

internal val LocalSkin = compositionLocalOf { bundledSkins.original }
internal val homeSkin: SkinBranch @Composable get() = LocalSkin.current.branch(IdjThemeColors.dark)
internal val mediaSkin: SkinBranch @Composable get() = LocalSkin.current.branch(true)
internal val mediaColors: IdjColors @Composable get() = mediaSkin.base

@Composable
internal fun WallpaperPageColors(enabled: Boolean, content: @Composable () -> Unit) {
    WallpaperColors(if (enabled) LocalHomeWallpaper.current?.lighting?.pageColors else null, content)
}

@Composable
internal fun WallpaperGlassContent(enabled: Boolean = true, content: @Composable () -> Unit) {
    WallpaperColors(if (enabled) LocalHomeWallpaper.current?.colors else null, content)
}

@Composable
private fun WallpaperColors(palette: IdjColors?, content: @Composable () -> Unit) {
    ProvideColors(palette ?: IdjThemeColors) {
        CompositionLocalProvider(LocalContentColor provides (palette?.text ?: LocalContentColor.current), content = content)
    }
}

@Composable
internal fun SharedOverlay(content: @Composable () -> Unit) {
    val colors = IdjThemeColors
    val wall = LocalHomeWallpaper.current
    val overlay = colors.overlayColors ?: colors
    val foreground = if (colors === wall?.lighting?.pageColors || colors === wall?.colors) overlay.text else LocalContentColor.current
    CompositionLocalProvider(LocalHomeWallpaper provides null, LocalContentColor provides foreground) {
        ProvideColors(overlay, content)
    }
}

@Composable
internal fun ProvideColors(colors: IdjColors, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalIdjColors provides colors) {
        MaterialTheme(colorScheme = remember(colors) { colors.materialScheme() }, content = content)
    }
}

@Composable
internal fun IdjTheme(dark: Boolean = isSystemInDarkTheme(), skin: SkinDefinition = bundledSkins.resolve(null), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSkin provides skin) {
        ProvideColors(skin.branch(dark).base, content)
    }
}
