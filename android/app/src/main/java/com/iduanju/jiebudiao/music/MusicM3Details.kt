package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CancellationException

@Composable
internal fun <Detail : Any> M3RemoteDetail(
    title: String, name: String, sourceId: String, onBack: () -> Unit,
    load: suspend (MusicCatalogSource) -> Detail, content: @Composable (MusicCatalogSource, Detail) -> Unit,
) {
    val source = catalogForDetail(sourceId)
    val original = remember(sourceId) { source }
    if (source == null || source != original) {
        M3DetailList(title, onBack) {
            EmptyState("来源已变更", actionText = "返回", onAction = onBack)
        }
        return
    }
    var data by remember { mutableStateOf<Detail?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        failed = false
        try {
            val result = load(source)
            if (catalogForDetail(sourceId) == source) data = result else failed = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val result = data
    if (result != null) content(source, result)
    else M3DetailList(title, onBack) {
        M3DetailTitle(source.name, name)
        if (failed) EmptyState("暂时无法读取$title", actionText = "重试") { attempt++ }
        else {
            GlassLoadingBar(Modifier.padding(top = 16.dp))
            Text("正在读取$title", Modifier.padding(vertical = 12.dp), style = IdjType.action, color = IdjThemeColors.secondary)
        }
    }
}

@Composable
internal fun M3DetailTitle(source: String, name: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (source.isNotBlank()) Text(source, style = IdjType.action, color = IdjThemeColors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(name, color = IdjThemeColors.text, style = IdjType.masthead.copy(fontSize = 26.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun M3DetailList(
    title: String, onBack: () -> Unit, tracks: List<MusicTrack> = emptyList(), style: TrackStyle = TrackStyle.Standard,
    limit: Int = tracks.size, expand: () -> Unit = {}, header: @Composable () -> Unit,
) {
    val colors = IdjThemeColors
    val pad = LocalLayoutMetrics.current.editorialPadding
    val bottom = rootBottomInset() + 16.dp
    val list = rememberLazyListState()
    val player = IdjApp.instance.musicPlayer
    val active = player.currentTrack?.takeIf { player.hasActiveSession }
    val current = remember(active, tracks) { tracks.indexOfFirst { it.samePlaylistRecording(active) } }
    var info by remember { mutableStateOf<Int?>(null) }
    var actions by remember { mutableStateOf<MusicTrack?>(null) }
    fun play(index: Int) {
        if (index == current) player.togglePlayPause() else player.play(tracks[index], tracks)
    }
    Box(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 540.dp).fillMaxSize()) {
            Box(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = pad - 6.dp), contentAlignment = Alignment.Center) {
                Row(Modifier.align(Alignment.CenterStart).heightIn(min = 48.dp).pressClick(onClick = onBack),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.ChevronLeft, null, tint = colors.accent)
                    Text("返回", color = colors.accent, style = IdjType.category)
                }
                Text(title, Modifier.semantics { heading() }, style = IdjType.navigationTitle, color = colors.text)
                if (current >= 0) IconButton({
                    if (current >= limit) expand()
                    list.requestScrollToItem(current + 1)
                }, Modifier.align(Alignment.CenterEnd)) {
                    Icon(Icons.Filled.MyLocation, "定位当前播放", tint = colors.accent)
                }
            }
            LazyColumn(Modifier.fillMaxSize().musicM2Scroll(list, true), state = list,
                contentPadding = PaddingValues(start = pad, top = 6.dp, end = pad, bottom = bottom)) {
                item("header") { Column(Modifier.fillMaxWidth()) { header() } }
                itemsIndexed(tracks.take(limit), key = { index, track -> "$index:${track.id}" }) { index, track ->
                    DetailTrack(track, index, style, current == index, onPlay = { play(index) },
                        onInfo = { info = index }, onActions = { actions = track })
                }
            }
        }
    }
    actions?.let { TrackMenu(it, tracks) { actions = null } }
    info?.let { index ->
        val track = tracks[index]
        val pause = index == current && player.isPlaying
        GlassBottomSheet({ info = null }, title = "歌曲信息", doneText = "完成", scroll = true) {
            M3PlaylistSummary(track.coverURL, track.m3Title, track.artist)
            val time = if (track.duration.isFinite() && track.duration > 0) track.formattedDuration else ""
            Text(listOf(track.album, track.sourceDisplayLabel, time).filter(String::isNotBlank).joinToString(" · "),
                style = IdjType.body, color = colors.secondary)
            val label = when { pause -> "暂停"; index == current -> "继续播放"; else -> "从这首播放" }
            M3ListenButton(label, Modifier.fillMaxWidth().padding(top = 14.dp), pause = pause) { info = null; play(index) }
        }
    }
}

@Composable
private fun DetailTrack(
    track: MusicTrack, index: Int, style: TrackStyle, active: Boolean,
    onPlay: () -> Unit, onInfo: () -> Unit, onActions: () -> Unit,
) {
    val colors = IdjThemeColors
    val album = style == TrackStyle.Album
    val ranking = style == TrackStyle.Ranking
    val credit = listOf(track.artist, track.album).filter(String::isNotBlank).joinToString(" · ")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = if (album) 63.dp else 73.dp)
            .pressLongClick(.99f, onClick = onPlay, onLongClick = onActions).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ranking || album) Text((index + 1).toString().padStart(2, '0'), Modifier.widthIn(min = 27.dp),
                color = if (active || ranking && index < 3) colors.accent else colors.secondary,
                style = IdjType.action, fontWeight = if (ranking) FontWeight.Bold else FontWeight.Medium)
            if (!album) YMCoverImage(track.coverURL, Modifier.size(44.dp), corner = 8.dp)
            M3PlaylistLabel(track.m3Title, credit, Modifier.weight(1f), active)
            if (LocalDensity.current.fontScale < 1.25f && track.duration.isFinite() && track.duration > 0) {
                Text(track.formattedDuration, style = IdjType.meta, color = colors.secondary)
            }
        }
        IconButton(onInfo) { Icon(Icons.Filled.Info, "歌曲信息，${track.m3Title}", Modifier.size(19.dp), tint = colors.secondary) }
    }
    Hairline(Modifier.padding(start = when { album -> 35.dp; ranking -> 87.dp; else -> 52.dp }))
}

@Composable
internal fun M3DetailActions(tracks: List<MusicTrack>, play: String, saveName: String? = null, saveLabel: String = "收进歌单") {
    val colors = IdjThemeColors
    val player = IdjApp.instance.musicPlayer
    val queue = player.queue
    val same = player.hasActiveSession && remember(queue, tracks) {
        queue.size == tracks.size && tracks.indices.all { tracks[it].samePlaylistRecording(queue[it]) }
    }
    val pause = same && player.isPlaying
    val label = when { pause -> "暂停播放"; same -> "继续播放"; else -> play }
    var saved by rememberSaveable(saveName) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        M3ListenButton(label, Modifier.weight(1.12f), pause = pause) {
            if (same) player.togglePlayPause() else player.play(tracks.first(), tracks)
        }
        if (saveName != null || tracks.size > 1) {
            val icon = when {
                saveName == null -> Icons.Filled.Shuffle
                saved -> Icons.Filled.Check
                else -> Icons.AutoMirrored.Filled.PlaylistAdd
            }
            Row(Modifier.weight(1f).heightIn(min = 48.dp).background(colors.selectionFill, RoundedCornerShape(13.dp)).pressClick(.98f) {
                if (saveName == null) {
                    val shuffled = tracks.shuffled()
                    player.playMode = MusicPlayMode.SHUFFLE
                    player.play(shuffled.first(), shuffled)
                } else if (!saved) {
                    cloneMusicList(saveName, tracks)
                    saved = true
                } else GlassToast.show("已保存到本机歌单")
            }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
                Icon(icon, null, Modifier.size(19.dp), tint = colors.accent)
                Text(if (saveName == null) "随机播放" else if (saved) "已存歌单" else saveLabel, style = IdjType.action, color = colors.accent)
            }
        }
    }
}
