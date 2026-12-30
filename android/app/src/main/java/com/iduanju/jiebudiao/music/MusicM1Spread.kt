package com.iduanju.jiebudiao.music

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.GlassSpinner
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin
import kotlinx.coroutines.launch

internal data class MusicM1SpreadLayout(val page: Dp, val height: Dp) {
    val narrow = page <= 352.dp
    val short = height <= 660.dp
    val shelfGap = (page * .05f).coerceIn(16.dp, 20.dp)
    val inset = if (short || narrow) 14.dp else shelfGap
    val sectionGap = if (short) 24.dp else 30.dp
    val art = when {
        height <= 440.dp -> minOf(page * .35f, 124.dp)
        narrow -> page * .41f
        short -> page * .39f
        else -> page * .4f
    }
    val edge = page * .08f
    val lead = art / 1.44f
}

internal fun Modifier.spreadShadow(shape: Shape, offset: Dp = 3.dp, radius: Dp = 9.dp, alpha: Float = .11f): Modifier =
    dropShadow(shape, Shadow(radius = radius, color = Color(0xFF1D3D54).copy(alpha), offset = DpOffset(0.dp, offset)))

@Composable
internal fun Modifier.spreadSurface(radius: Dp): Modifier {
    val colors = IdjThemeColors
    val skin = homeSkin
    val shape = RoundedCornerShape(radius)
    return spreadShadow(shape, 6.dp, 18.dp, .13f)
        .background(skin.sleeve, shape)
        .drawWithCache {
            val glow = Brush.radialGradient(listOf(skin.blush, skin.blush.copy(alpha = 0f)),
                center = Offset(size.width * .92f, 0f), radius = size.width * .72f)
            val corner = androidx.compose.ui.geometry.CornerRadius(radius.toPx())
            onDrawBehind { if (skin.blush.alpha > 0f) drawRoundRect(glow, cornerRadius = corner) }
        }
        .border(1.dp, Color.White.copy(if (colors.dark) .08f else .65f), shape)
}

@Composable
internal fun MusicM1Spread(
    source: MusicCatalogSource, tracks: List<MusicTrack>, pager: PagerState, date: String, layout: MusicM1SpreadLayout,
) {
    val count = pager.pageCount
    val index = pager.currentPage.coerceIn(0, count - 1)
    val albums = remember(source) {
        !source.isNas && (source.supportsSearch || IdjApp.instance.plugins.hasCapability(source.id, "album"))
    }
    Column(Modifier.fillMaxWidth().padding(top = if (layout.short) 10.dp else 16.dp)
        .spreadSurface(23.dp).padding(top = layout.inset, bottom = if (layout.narrow && count > 1) 0.dp else 15.dp)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth(), pageSpacing = 12.dp) { page ->
            Row(Modifier.fillMaxWidth().padding(start = layout.inset), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SpreadCredits(tracks[page], source.name, albums, date, layout)
                    if (layout.narrow) Row { SpreadControls(tracks[page], tracks, layout) }
                }
                SpreadRecord(tracks[page].coverURL, layout)
            }
        }
        if (layout.narrow) {
            if (count > 1) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { SpreadStops(tracks, pager, index) }
        } else {
            val end = (layout.edge + layout.art / 2 - 96.dp).coerceAtLeast(0.dp)
            Row(Modifier.fillMaxWidth().padding(start = layout.inset, top = if (layout.short) 4.dp else 10.dp, end = end),
                verticalAlignment = Alignment.CenterVertically) {
                SpreadControls(tracks[index], tracks, layout)
                Spacer(Modifier.weight(1f))
                if (count > 1) Box(Modifier.width(192.dp), contentAlignment = Alignment.Center) { SpreadStops(tracks, pager, index) }
            }
        }
    }
}

@Composable
private fun SpreadCredits(
    track: MusicTrack, sourceName: String, albums: Boolean, date: String, layout: MusicM1SpreadLayout,
) {
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    val artist = track.artist.ifBlank { sourceName }
    val album = albums && track.album.isNotBlank()
    Column(Modifier.padding(end = layout.page * .03f)) {
        Row(Modifier.heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (layout.narrow) 5.dp else 7.dp)) {
            Spacer(Modifier.size(if (layout.narrow) 11.dp else 15.dp, 1.5.dp).background(colors.accent))
            Text(date, style = IdjType.meta.copy(letterSpacing = if (layout.narrow) .4.sp else .7.sp),
                color = colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val minimum = layout.art - if (layout.narrow) 68.dp else 20.dp
        Column(Modifier.heightIn(min = minimum.coerceAtLeast(0.dp)).padding(top = 9.dp, bottom = if (layout.short || layout.narrow) 10.dp else 16.dp),
            verticalArrangement = Arrangement.Center) {
            Text(track.title, color = colors.text, style = IdjType.heroTitle.copy(fontWeight = FontWeight(750),
                fontSize = 24.sp, lineHeight = 32.sp, letterSpacing = (-.5).sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(5.dp))
            val link = if (album) Modifier.fillMaxWidth().heightIn(min = 48.dp).pressClick(label = "查看专辑：$artist · ${track.album}") {
                go(track.albumRoute())
            } else Modifier
            Column(link, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                Text(artist, style = IdjType.category.copy(fontSize = 13.sp, lineHeight = 18.sp), color = colors.secondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (track.album.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(track.album, Modifier.weight(1f, fill = false), style = IdjType.meta,
                            color = colors.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (album) Icon(Icons.Filled.ChevronRight, null, Modifier.padding(start = 6.dp).size(13.dp), tint = colors.tertiary)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpreadRecord(cover: String, layout: MusicM1SpreadLayout) {
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.size(layout.art + layout.edge, layout.art).drawWithCache {
        val center = Offset(size.height * .68f, size.height / 2f)
        val radius = size.height * .47f
        val groove = Stroke(.65.dp.toPx())
        val step = 3.dp.toPx()
        val surface = Brush.sweepGradient(listOf(Color(0xFF0D1921), Color(0xFF435366), Color(0xFF101921),
            Color(0xFF0C151C), Color(0xFF263641), Color(0xFF13202B), Color(0xFF4E6476), Color(0xFF0D1921)), center)
        onDrawBehind {
            drawCircle(surface, radius, center)
            repeat((radius * .4f / step).toInt()) { ring ->
                drawCircle(Color(0x40E8F6FF), radius - step * (ring + 1), center, style = groove)
            }
            drawCircle(Color(0xFF121D27), radius, center, style = Stroke(2.dp.toPx()))
        }
    }) {
        Box(Modifier.size(layout.art).spreadShadow(shape, 12.dp, 28.dp, .19f).spreadShadow(shape).clip(shape)) {
            SpreadArtwork(cover, Modifier.matchParentSize())
            Spacer(Modifier.matchParentSize().background(Brush.horizontalGradient(0f to Color(0x330C1D2E),
                .02f to Color(0x33FFFFFF), .03f to Color(0x26091929), .04f to Color.Transparent,
                .98f to Color.Transparent, 1f to Color(0x1C122534))))
        }
    }
}

@Composable
internal fun SpreadArtwork(cover: String, modifier: Modifier) {
    Box(modifier.background(Brush.linearGradient(listOf(Color(0xFF577E93), Color(0xFF284050)))),
        contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.Album, null, Modifier.fillMaxSize(.66f), tint = Color(0x52E4F4FF))
        if (cover.isNotBlank()) {
            AsyncImage(model = cover, imageLoader = DirectMusicCoil.get(LocalContext.current), contentDescription = null,
                contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
    }
}

@Composable
private fun SpreadControls(track: MusicTrack, queue: List<MusicTrack>, layout: MusicM1SpreadLayout) {
    val app = IdjApp.instance
    val colors = IdjThemeColors
    val player = app.musicPlayer
    val current = player.currentTrack?.id == track.id
    val matches = current && player.hasActiveSession
    val playing = matches && player.isPlaying
    val loading = current && player.isLoading
    Box(Modifier.size(48.dp).spreadShadow(CircleShape, 8.dp, 22.dp, .18f).background(colors.accent, CircleShape)
        .pressClick(enabled = !loading, label = (if (playing) "暂停" else "播放") + track.title) {
            if (matches) player.togglePlayPause() else player.play(track, queue)
        }, contentAlignment = Alignment.Center) {
        if (loading) GlassSpinner(size = 20.dp, color = colors.onAccent)
        else Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.size(26.dp), tint = colors.onAccent)
    }
    Spacer(Modifier.width(if (layout.narrow) 4.dp else 10.dp))
    MusicM1FavoriteButton(track, cover = true, inactiveColor = homeSkin.petal)
}

@Composable
internal fun MusicM1FavoriteButton(track: MusicTrack, cover: Boolean = false, inactiveColor: Color = IdjThemeColors.secondary) {
    val store = IdjApp.instance.musicStore
    val favorite = store.isFavorite(track)
    val colors = IdjThemeColors
    AudioFavoriteButton(favorite, (if (favorite) "取消喜欢" else "喜欢") + track.title,
        activeColor = colors.favorite, inactiveColor = inactiveColor, iconSize = if (cover) 23.dp else 21.dp) {
        store.toggleFavorite(track)
    }
}

@Composable
private fun SpreadStops(tracks: List<MusicTrack>, pager: PagerState, index: Int) {
    val colors = IdjThemeColors
    val reduced = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val count = pager.pageCount
    val visible = minOf(4, count)
    val first = (index - 1).coerceIn(0, count - visible)
    Row(Modifier.width(48.dp * visible)) {
        repeat(visible) { offset ->
            val page = first + offset
            val active = page == index
            val track = tracks[page]
            val label = "选看第${page + 1}首 ${track.title}" + if (track.artist.isBlank()) "" else "，${track.artist}"
            val width by animateDpAsState(if (active) 29.dp else 17.dp, tween(if (reduced) 0 else 200), label = "spreadStop")
            Box(Modifier.weight(1f).height(48.dp).semantics { selected = active }.pressClick(label = label) {
                scope.launch { if (reduced) pager.scrollToPage(page) else pager.animateScrollToPage(page, animationSpec = tween(300)) }
            }, contentAlignment = Alignment.Center) {
                Spacer(Modifier.size(width, 3.dp).background(if (active) colors.accent else colors.tertiary.copy(.27f), CircleShape))
            }
        }
    }
}
