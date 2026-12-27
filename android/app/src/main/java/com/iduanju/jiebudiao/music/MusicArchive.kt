package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
internal fun ArchiveTab(tracks: List<MusicTrack>, currentIndex: Int, onChangeIndex: (Int) -> Unit) {
    if (tracks.isEmpty()) {
        EmptyState("还没有典藏唱片", Modifier.fillMaxSize(), note = "在播放页点喜欢，收藏你的第一张唱片")
        return
    }
    val pager = rememberPagerState(initialPage = currentIndex.coerceIn(tracks.indices)) { tracks.size }
    val index = pager.currentPage.coerceIn(tracks.indices)
    val track = tracks[index]
    val player = IdjApp.instance.musicPlayer
    val colors = IdjThemeColors
    val reduced = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager.settledPage) { onChangeIndex(pager.settledPage) }
    fun jump(target: Int) {
        scope.launch { if (reduced) pager.scrollToPage(target) else pager.animateScrollToPage(target) }
    }
    fun play() {
        if (player.hasActiveSession && player.currentTrack?.id == track.id) player.togglePlayPause()
        else player.play(track, tracks)
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = rootBottomInset()).background(Brush.verticalGradient(
        listOf(colors.bg, colors.selectionFill.copy(alpha = .72f), colors.bg, colors.bg)))) {
        val wide = maxWidth >= 600.dp && maxHeight < 480.dp
        val size = if (wide) minOf(maxWidth * .44f, maxHeight.coerceAtLeast(210.dp))
            else minOf(maxWidth * .81f, (maxHeight * .6f).coerceAtLeast(226.dp), 420.dp)
        val sleeve: @Composable (Modifier) -> Unit = { modifier ->
            BoxWithConstraints(modifier) {
                HorizontalPager(pager, contentPadding = PaddingValues(horizontal = (maxWidth - size) / 2),
                    pageSize = PageSize.Fixed(size), pageSpacing = 14.dp, key = { tracks[it].id }) { page ->
                    val entry = tracks[page]
                    RecordSleeve(entry.coverURL, entry.album.ifBlank { entry.title }, size,
                        player.isPlaying && player.currentTrack?.id == entry.id,
                        Modifier.padding(vertical = 16.dp).graphicsLayer {
                            val distance = abs(pager.currentPage - page + pager.currentPageOffsetFraction).coerceAtMost(1f)
                            scaleX = if (reduced) 1f else 1f - distance * .14f
                            scaleY = scaleX
                            alpha = 1f - distance * .54f
                        }.pressClick { if (page == index) play() else jump(page) }, showTitle = true)
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                sleeve(Modifier.weight(1f))
                ArchiveControls(tracks, index, Modifier.weight(1f), ::jump, ::play)
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.SpaceEvenly) {
                sleeve(Modifier.fillMaxWidth())
                ArchiveControls(tracks, index, Modifier.fillMaxWidth(), ::jump, ::play)
            }
        }
    }
}

@Composable
private fun ArchiveControls(tracks: List<MusicTrack>, index: Int, modifier: Modifier, jump: (Int) -> Unit, play: () -> Unit) {
    val track = tracks[index]
    val store = IdjApp.instance.musicStore
    val player = IdjApp.instance.musicPlayer
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    val playing = player.isPlaying && player.currentTrack?.id == track.id
    val favorite = store.isFavorite(track)
    var menu by rememberSaveable(track.id) { mutableStateOf(false) }
    Column(modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("${index + 1} / ${tracks.size}  ·  ${track.sourceDisplayLabel}", style = IdjType.meta, color = colors.secondary)
        Row(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ store.toggleFavorite(track) }) {
                Icon(if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (favorite) "取消喜欢" else "喜欢",
                    tint = if (favorite) colors.favorite else colors.secondary)
            }
            Text(track.title, Modifier.weight(1f), style = IdjType.heroTitle, color = colors.text,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            IconButton({ menu = true }) { Icon(Icons.Filled.MoreHoriz, "更多操作", tint = colors.secondary) }
        }
        Row(Modifier.widthIn(max = 400.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (track.artist.isNotBlank()) TextButton({ go(track.artistRoute()) }, Modifier.weight(1f, fill = false)) {
                Text(track.artist, color = colors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (track.artist.isNotBlank() && track.album.isNotBlank()) Text("·", color = colors.secondary)
            if (track.album.isNotBlank()) TextButton({ go(track.albumRoute()) }, Modifier.weight(1f, fill = false)) {
                Text(track.album, color = colors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.widthIn(max = 286.dp).fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IconButton({ jump(index - 1) }, enabled = index > 0) { Icon(Icons.Filled.ChevronLeft, "上一张") }
            GlassButton(if (playing) "暂停" else "播放这张", Modifier.weight(1f).heightIn(min = 52.dp),
                icon = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, shape = CircleShape, onClick = play)
            IconButton({ jump(index + 1) }, enabled = index < tracks.lastIndex) { Icon(Icons.Filled.ChevronRight, "下一张") }
        }
        val strip = rememberLazyListState()
        LaunchedEffect(index) { strip.scrollToItem((index - 2).coerceAtLeast(0)) }
        LazyRow(Modifier.widthIn(max = 270.dp).padding(top = 10.dp), state = strip, horizontalArrangement = Arrangement.Center) {
            itemsIndexed(tracks, key = { _, entry -> entry.id }) { position, entry ->
                val selected = index == position
                Box(Modifier.size(54.dp).selectable(selected) { jump(position) }.semantics { contentDescription = entry.title }
                    .padding(2.dp).then(if (selected) Modifier.border(2.dp, colors.accent, RoundedCornerShape(11.dp)) else Modifier.alpha(.56f))) {
                    YMCoverImage(entry.coverURL, Modifier.padding(4.dp).fillMaxSize(), corner = 8.dp)
                }
            }
        }
    }
    if (menu) TrackMenu(track, tracks) { menu = false }
}
