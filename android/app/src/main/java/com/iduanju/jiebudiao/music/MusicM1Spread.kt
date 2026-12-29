package com.iduanju.jiebudiao.music

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.GlassSpinner
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.launch

internal data class MusicM1SpreadLayout(val width: Dp, val pad: Dp) {
    val page = width + pad * 2
    val narrow = page <= 348.dp
    val art = page * .47f
    val edge = page * .06f
    val shelfGap = (page * .04f).coerceIn(12.dp, 22.dp)
    val lead = width * .44f
}

@Composable
internal fun MusicM1Spread(
    source: MusicCatalogSource, tracks: List<MusicTrack>, pager: PagerState, date: String, layout: MusicM1SpreadLayout,
) {
    val count = pager.pageCount
    val index = pager.currentPage.coerceIn(0, count - 1)
    val short = LocalLayoutMetrics.current.heightDp <= 608
    val albums = remember(source) {
        !source.isNas && (source.supportsSearch || IdjApp.instance.plugins.hasCapability(source.id, "album"))
    }
    Column(Modifier.fillMaxWidth().wrapContentWidth(Alignment.Start, unbounded = true)
        .width(layout.width + layout.pad).padding(top = if (short) 11.dp else 17.dp, bottom = 5.dp)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth(), pageSpacing = 12.dp) { page ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SpreadCredits(tracks[page], source.name, albums, date, layout, Modifier.weight(1f))
                SpreadRecord(tracks[page].coverURL, layout)
            }
        }
        Row(Modifier.fillMaxWidth().height(if (short) 54.dp else 60.dp)
            .padding(end = if (layout.narrow) layout.pad - 4.dp else layout.edge),
            verticalAlignment = Alignment.CenterVertically) {
            SpreadControls(tracks[index], tracks, layout)
            if (count > 1) {
                Box(Modifier.weight(1f).padding(start = 8.dp), contentAlignment = Alignment.CenterEnd) {
                    Box(Modifier.width(maxOf(176.dp, layout.art)), contentAlignment = Alignment.Center) {
                        SpreadStops(tracks, pager, index)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpreadCredits(
    track: MusicTrack, sourceName: String, albums: Boolean, date: String, layout: MusicM1SpreadLayout, modifier: Modifier,
) {
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    val artist = track.artist.ifBlank { sourceName }
    val album = albums && track.album.isNotBlank()
    val density = LocalDensity.current
    val titleSize = with(density) {
        when {
            track.title.length > 5 -> minOf(26f, (layout.page * .0685f).toSp().value)
            track.title.length == 5 -> minOf(31f, (layout.page * .0735f).toSp().value)
            else -> minOf(36f, (layout.page * .0865f).toSp().value)
        }
    }
    Column(modifier.padding(end = layout.page * .0325f)) {
        Row(Modifier.heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (layout.narrow) 5.dp else 7.dp)) {
            Spacer(Modifier.size(if (layout.narrow) 11.dp else 17.dp, 1.5.dp).background(colors.accent))
            Text(date, style = IdjType.meta.copy(fontSize = if (density.fontScale > 1.25f) 12.sp else 13.sp,
                letterSpacing = if (layout.narrow) .8.sp else 1.3.sp, fontWeight = FontWeight.SemiBold),
                color = colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.heightIn(min = layout.art - 28.dp).padding(top = 7.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.Center) {
            Text(track.title, color = colors.text, style = IdjType.heroTitle.copy(fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Medium, fontSize = titleSize.sp, lineHeight = (titleSize * 1.28f).sp,
                letterSpacing = (titleSize * .035f).sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(7.dp))
            val link = if (album) Modifier.heightIn(min = 48.dp).pressClick(label = "查看专辑：$artist · ${track.album}") {
                go(track.albumRoute())
            } else Modifier
            Column(link, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                Text(artist, style = IdjType.category, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (track.album.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(track.album, Modifier.weight(1f, fill = false), style = IdjType.body.copy(lineHeight = 19.sp),
                            color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (album) Icon(Icons.Filled.ChevronRight, null, Modifier.size(15.dp), tint = colors.secondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpreadRecord(cover: String, layout: MusicM1SpreadLayout) {
    Box(Modifier.size(layout.art + layout.edge, layout.art).drawWithCache {
        val center = Offset(size.height * .7f, size.height / 2f)
        val radius = size.height * .48f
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
        Box(Modifier.size(layout.art).shadow(5.dp, RoundedCornerShape(9.dp))) {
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
    Box(Modifier.size(48.dp).shadow(4.dp, CircleShape).background(colors.accent)
        .pressClick(enabled = !loading, label = (if (playing) "暂停" else "播放") + track.title) {
            if (matches) player.togglePlayPause() else player.play(track, queue)
        }, contentAlignment = Alignment.Center) {
        if (loading) GlassSpinner(size = 20.dp, color = colors.onAccent)
        else Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.size(26.dp), tint = colors.onAccent)
    }
    Spacer(Modifier.width(if (layout.narrow) 4.dp else (layout.page * .034f).coerceIn(8.dp, 20.dp)))
    MusicM1FavoriteButton(track, cover = true)
}

@Composable
internal fun MusicM1FavoriteButton(track: MusicTrack, cover: Boolean = false) {
    val store = IdjApp.instance.musicStore
    val favorite = store.isFavorite(track)
    val colors = IdjThemeColors
    AudioFavoriteButton(favorite, (if (favorite) "取消喜欢" else "喜欢") + track.title,
        activeColor = if (cover) colors.accent else colors.favorite, iconSize = if (cover) 23.dp else 21.dp) {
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
    Row(Modifier.width(44.dp * visible)) {
        repeat(visible) { offset ->
            val page = first + offset
            val active = page == index
            val track = tracks[page]
            val label = "选看第${page + 1}首 ${track.title}" + if (track.artist.isBlank()) "" else "，${track.artist}"
            val width by animateDpAsState(if (active) 34.dp else 20.dp, tween(if (reduced) 0 else 180), label = "spreadStop")
            Box(Modifier.weight(1f).height(48.dp).semantics { selected = active }.pressClick(label = label) {
                scope.launch { if (reduced) pager.scrollToPage(page) else pager.animateScrollToPage(page) }
            }, contentAlignment = Alignment.Center) {
                Spacer(Modifier.size(width, 4.dp).background(if (active) colors.accent else colors.tertiary.copy(.4f), CircleShape))
            }
        }
    }
}
