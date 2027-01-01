package com.iduanju.jiebudiao.music

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.components.DesignTokens
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import coil.compose.AsyncImage

internal object MusicType {
    val page = IdjType.masthead.copy(fontSize = 28.sp, lineHeight = 36.sp)
    val section = IdjType.sectionTitle.copy(fontWeight = FontWeight.Bold)
    val row = IdjType.category.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    val cover = IdjType.workTitle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    val credit = IdjType.action.copy(fontSize = 13.sp, lineHeight = 18.sp)
    val body = IdjType.body.copy(lineHeight = 22.sp)
}

object YMColors {
    val dark: Boolean @Composable get() = IdjThemeColors.dark
    val base: Color @Composable get() = IdjThemeColors.bg
    val card: Color @Composable get() = IdjThemeColors.surface
    val fill: Color @Composable get() = IdjThemeColors.placeholder
    val fg: Color @Composable get() = IdjThemeColors.text
    val secondary: Color @Composable get() = IdjThemeColors.secondary
    val tertiary: Color @Composable get() = IdjThemeColors.tertiary
    val border: Color @Composable get() = IdjThemeColors.hairline
    val accent: Color @Composable get() = IdjThemeColors.accent
}

@Composable
internal fun MusicSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(IdjThemeColors.surface)) { content() }
}

@Composable
internal fun YMRankBadge(rank: Int, modifier: Modifier = Modifier) {
    Text(rank.toString(), modifier.width(24.dp), style = IdjType.action, maxLines = 1,
        color = if (rank <= 3) IdjThemeColors.accent else IdjThemeColors.tertiary)
}

internal object DirectMusicCoil {
    @Volatile
    var cached: coil.ImageLoader? = null
        private set

    fun get(ctx: android.content.Context): coil.ImageLoader =
        cached ?: synchronized(this) {
            cached ?: coil.ImageLoader.Builder(ctx.applicationContext)
                .memoryCache { com.iduanju.jiebudiao.IdjApp.instance.newCoverMemoryCache() }
                .okHttpClient { MusicProviderHub.directClient }
                // Spoken-audio covers retain plugin IDs, headers and domain permissions in idjimg refs.
                .components { add(com.iduanju.jiebudiao.plugin.PluginImageFetcher.Factory()) }
                .crossfade(true)
                .build()
                .also { cached = it }
        }
}

/** Cover image with direct no-proxy Coil loader and clean placeholder fallback. */
@Composable
fun YMCoverImage(
    url: String,
    modifier: Modifier = Modifier,
    corner: Dp = DesignTokens.Radii.cover,
    isCircle: Boolean = false,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val loader = androidx.compose.runtime.remember(ctx) { DirectMusicCoil.get(ctx) }
    var loaded by remember(url) { mutableStateOf(false) }
    val shape = if (isCircle) CircleShape else RoundedCornerShape(corner)
    Box(
        modifier = modifier
            .clip(shape)
            .background(YMColors.fill),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                imageLoader = loader,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onState = { loaded = it is coil.compose.AsyncImagePainter.State.Success },
            )
        }
        if (!loaded) {
            Icon(
                imageVector = Icons.Filled.MusicNote,
                contentDescription = null,
                tint = YMColors.tertiary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
fun YMVinylTurntable(coverURL: String, isPlaying: Boolean, size: Dp = 280.dp, coverModifier: Modifier = Modifier, spinGrooves: Boolean = false) {
    val colors = IdjThemeColors
    val reduced = LocalReduceMotion.current
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, reduced) {
        if (!isPlaying || reduced) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (true) {
            val frame = withFrameNanos { it }
            angle = (angle + (frame - previous).coerceAtMost(100_000_000L) / 50_000_000f) % 360f
            previous = frame
        }
    }
    val scale = animateFloatAsState(if (isPlaying || reduced || size < 120.dp) 1f else .94f, tween(320), label = "vinylLift")
    Box(Modifier.size(size).graphicsLayer { scaleX = scale.value; scaleY = scale.value }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().then(if (spinGrooves) Modifier.graphicsLayer { rotationZ = angle } else Modifier)) {
            val radius = this.size.minDimension / 2f
            val glint = colors.mediaInk.copy(alpha = .13f)
            drawCircle(colors.mediaBase)
            drawCircle(Brush.sweepGradient(listOf(Color.Transparent, glint, Color.Transparent, glint, Color.Transparent)))
            for (groove in 1..8) {
                drawCircle(colors.mediaInk.copy(alpha = .08f), radius * (.47f + groove * .06f),
                    style = Stroke(width = .7.dp.toPx()))
            }
            drawCircle(colors.ornamentGold.copy(alpha = .5f), radius * .46f, style = Stroke(width = 1.dp.toPx()))
        }
        Crossfade(coverURL, coverModifier.size(size * .44f).graphicsLayer { rotationZ = angle }, tween(260), label = "recordLabel") { url ->
            YMCoverImage(url, Modifier.fillMaxSize(), isCircle = true)
        }
        Box(Modifier.size(size * .045f).background(colors.mediaBase, CircleShape))
    }
}

@Composable
fun YMQualityPill(label: String, isLossless: Boolean = false) {
    val bg = if (isLossless) IdjThemeColors.selectionFill else YMColors.fill
    val fg = if (isLossless) YMColors.accent else YMColors.secondary
    Text(
        text = label,
        style = IdjType.dockLabel,
        color = fg,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
