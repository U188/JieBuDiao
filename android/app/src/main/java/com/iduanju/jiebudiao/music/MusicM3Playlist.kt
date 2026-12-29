package com.iduanju.jiebudiao.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive

internal fun MusicTrack.samePlaylistRecording(other: MusicTrack?) = id == other?.id && catalogId == other.catalogId

internal fun MusicPlaylist.partialResult(tracks: List<MusicTrack>) = isCloud && tracks.isNotEmpty() && tracks.size < trackCountHint

@Composable
internal fun MusicM3PlaylistScreen(playlist: MusicPlaylist?, origin: String = "返回", onBack: () -> Unit) {
    val colors = IdjThemeColors
    val pad = LocalLayoutMetrics.current.editorialPadding
    val owner = playlist?.pluginId?.takeIf { it.isNotBlank() } ?: playlist?.source?.legacyMusicPluginId
    val source = owner?.let(::catalogForDetail)
    val initialSource = remember(playlist?.id, owner, playlist?.remoteId) { source }
    val store = IdjApp.instance.musicStore
    val accountList = playlist?.id?.startsWith("cloud:") == true
    val missing = accountList && (store.cloudPlaylists.none { it.id == playlist.id } || (owner != null && source?.account == null))
    Box(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 540.dp).fillMaxSize()) {
            if (playlist == null || missing || source != initialSource || (owner != null && source == null)) {
                PlaylistBar(origin, pad, onBack)
                EmptyState("歌单已失效", actionText = "返回", onAction = onBack)
                return@Column
            }
            key(playlist.id, playlist.remoteId, source) {
                val label = if (!playlist.isCloud) "本机歌单" else source?.name
                    ?: playlist.tracks.firstOrNull()?.sourceDisplayLabel ?: playlist.source?.label.orEmpty()
                val canLoad = playlist.isCloud && source != null && (source.isMusicFree ||
                    IdjApp.instance.plugins.hasCapability(source.id, "playlistDetail"))
                var tracks by remember(playlist.tracks) { mutableStateOf(playlist.tracks) }
                var loading by remember { mutableStateOf(canLoad && tracks.isEmpty()) }
                var failed by remember { mutableStateOf(false) }
                LaunchedEffect(loading, playlist.tracks) {
                    if (!loading) return@LaunchedEffect
                    failed = false
                    try {
                        val result = MusicProviderHub.fetchRemotePlaylistTracks(playlist.source ?: MusicSourceKind.PLUGIN,
                            playlist.remoteId.orEmpty(), null, owner)
                        ensureActive()
                        if (owner == null || catalogForDetail(owner) != source) return@LaunchedEffect
                        if (result.isNotEmpty() && result.size >= tracks.size) {
                            tracks = result
                            if (accountList) store.updateCloudPlaylistTracks(playlist.id, result)
                        } else if (tracks.isNotEmpty()) failed = true
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        loading = false
                    }
                }
                key(tracks) {
                    PlaylistContent(playlist, label, tracks, origin, pad, loading, failed,
                        retry = if (canLoad) ({ loading = true }) else null, onBack = onBack)
                }
            }
        }
    }
}

@Composable
private fun PlaylistContent(
    playlist: MusicPlaylist, source: String, tracks: List<MusicTrack>, origin: String, pad: Dp,
    loading: Boolean, failed: Boolean, retry: (() -> Unit)?, onBack: () -> Unit,
) {
    val player = IdjApp.instance.musicPlayer
    val list = rememberLazyListState()
    val focus = LocalFocusManager.current
    val choices = remember { M3PlaylistSelection() }
    val find = remember { M3PlaylistFind(list, tracks) }
    var group by rememberSaveable { mutableIntStateOf(0) }
    var showOrder by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
    var saved by rememberSaveable { mutableStateOf(false) }
    val partial = playlist.partialResult(tracks)
    val duration = remember(tracks, partial) { if (partial) null else m3Seconds(tracks, tracks.indices) }
    val active = player.currentTrack?.takeIf { player.hasActiveSession }
    val playingIndex = remember(active, tracks) { tracks.indexOfFirst { it.samePlaylistRecording(active) } }
    val colors = IdjThemeColors

    fun back() {
        when {
            find.open -> { focus.clearFocus(); find.close() }
            choices.picking -> choices.cancel()
            else -> onBack()
        }
    }
    fun listen() {
        val queue = choices.order.map(tracks::get)
        if (queue.isEmpty()) return
        showOrder = false
        choices.cancel()
        focus.clearFocus()
        player.playMode = MusicPlayMode.LOOP_ALL
        player.play(queue.first(), queue)
        GlassToast.show("按选曲顺序播放 ${queue.size} 首")
    }
    BackHandler((choices.picking || find.open) && !player.showFullPlayer && !IdjApp.instance.audiobookPlayer.showPlayer, ::back)
    PlaylistBar(when { find.open -> "完成"; choices.picking -> "退出"; else -> origin }, pad, ::back,
        locate = if (playingIndex < 0) null else ({
            focus.clearFocus()
            find.locate(playingIndex)
        }))
    LazyColumn(Modifier.fillMaxSize().musicM2Scroll(list, true), state = list,
        contentPadding = PaddingValues(start = pad, end = pad, bottom = rootBottomInset() + 16.dp)) {
        item("poster") {
            PlaylistHeading(playlist, source, duration, tracks, partial, choices, saved, { about = true }) {
                if (!saved) {
                    cloneMusicList(playlist.name, tracks)
                    saved = true
                } else GlassToast.show("已保存到曲库 · 自建歌单")
            }
            if (partial) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val note = when { loading -> "正在重新加载"; failed -> "重试失败"; else -> "曲目不完整" }
                Text("仅载入 ${tracks.size} 首，$note", Modifier.weight(1f), style = IdjType.action, color = colors.secondary)
                if (retry != null) Text("重新加载", Modifier.heightIn(min = 48.dp).pressClick(enabled = !loading, onClick = retry)
                    .padding(vertical = 13.dp), color = colors.accent, style = IdjType.action)
            }
            when {
                tracks.isNotEmpty() -> M3PlaylistPoster(tracks, group, { group = it }, choices)
                loading -> PlaylistLoading()
                !playlist.isCloud -> EmptyState("歌单暂无曲目", actionText = "返回", onAction = onBack)
                retry == null -> EmptyState("当前来源不支持读取曲目", actionText = "返回", onAction = onBack)
                failed -> EmptyState("未能载入曲目", actionText = "重新加载", onAction = retry)
                else -> EmptyState("暂无曲目", actionText = "重新加载", onAction = retry)
            }
        }
        if (tracks.isNotEmpty()) {
            stickyHeader(key = "tools") {
                M3PlaylistTools(tracks, choices, find, { focus.clearFocus(); showOrder = true }, ::listen)
            }
            items(find.visible, key = { it }, contentType = { "track" }) { index ->
                M3PlaylistRow(tracks, index, !playlist.isCloud, choices, index == playingIndex)
            }
        }
    }
    if (about) GlassBottomSheet({ about = false }, title = "歌单信息", doneText = "完成", scroll = true) {
        val cover = playlist.displayCoverURL.ifBlank { tracks.firstOrNull { it.coverURL.isNotBlank() }?.coverURL.orEmpty() }
        M3PlaylistSummary(cover, playlist.name, listOf(source, playlist.subtitle, playlist.playCountText.orEmpty())
            .filter(String::isNotBlank).distinct().joinToString(" · "))
        val count = playlist.trackCountHint.takeIf { it > 0 }?.let { "歌单标注 $it 首" }
        val status = when { tracks.isNotEmpty() -> "已载入 ${tracks.size} 首"; playlist.isCloud -> "暂未载入曲目"; else -> "没有曲目" }
        val length = duration?.let { "${it / 60} 分 ${it % 60} 秒" }
        Text(listOfNotNull(count, status, length).joinToString(" · "), color = colors.secondary, style = IdjType.body)
    }
    if (showOrder) M3PlaylistOrder(tracks, choices, { showOrder = false }, ::listen)
}

@Composable
private fun PlaylistLoading() {
    val colors = IdjThemeColors
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.fillMaxWidth().padding(top = 30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("正在读取曲目", color = colors.text, style = IdjType.navigationTitle)
        Text("已显示歌单摘要", Modifier.padding(top = 6.dp, bottom = 12.dp), color = colors.secondary, style = IdjType.action)
        repeat(4) {
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(46.dp).background(colors.selectionFill, shape))
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Box(Modifier.fillMaxWidth(.64f).height(13.dp).background(colors.selectionFill, shape))
                    Box(Modifier.fillMaxWidth(.44f).height(10.dp).background(colors.selectionFill, shape))
                }
            }
        }
    }
}

@Composable
private fun PlaylistBar(label: String, pad: Dp, back: () -> Unit, locate: (() -> Unit)? = null) {
    val colors = IdjThemeColors
    Box(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = pad - 6.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.align(Alignment.CenterStart).fillMaxWidth(.38f).heightIn(min = 48.dp).pressClick(onClick = back),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ChevronLeft, null, tint = colors.accent)
            Text(label, color = colors.accent, style = IdjType.category, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("歌单", Modifier.semantics { heading() }, color = colors.text, style = IdjType.navigationTitle)
        if (locate != null) IconButton(locate, Modifier.align(Alignment.CenterEnd)) {
            Icon(Icons.Filled.MyLocation, "定位当前播放", tint = colors.accent)
        }
    }
}

@Composable
private fun PlaylistHeading(
    playlist: MusicPlaylist, source: String, duration: Long?, tracks: List<MusicTrack>, partial: Boolean,
    choices: M3PlaylistSelection, saved: Boolean, about: () -> Unit, save: () -> Unit,
) {
    val colors = IdjThemeColors
    val player = IdjApp.instance.musicPlayer
    val length = duration?.let { if (it < 60) "$it 秒" else "${it / 60} 分钟" }
        ?: playlist.trackCountHint.takeIf { it > 0 }?.let { "标注 $it 首" }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.weight(1f).pressClick(.99f, onClick = about)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(playlist.name, Modifier.weight(1f, fill = false), color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = if (LocalDensity.current.fontScale > 1.2f) IdjType.masthead else IdjType.masthead.copy(fontSize = 29.sp, lineHeight = 36.sp))
                Icon(Icons.Filled.Info, "歌单信息", Modifier.size(16.dp), tint = colors.secondary)
            }
            Text(listOfNotNull(source, length).joinToString(" · "), Modifier.padding(top = 5.dp), color = colors.secondary,
                style = IdjType.action, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (choices.picking) {
            if (choices.order.isNotEmpty()) Row(Modifier.heightIn(min = 48.dp).pressClick(onClick = choices::undo),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.size(20.dp), tint = colors.accent)
                Text("撤回一首", style = IdjType.action, color = colors.accent)
            }
        } else if (tracks.isNotEmpty()) {
            if (playlist.isCloud && !partial) Column(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressClick(onClick = save),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(if (saved) Icons.Filled.Check else Icons.AutoMirrored.Filled.PlaylistAdd, null, tint = colors.accent)
                Text(if (saved) "已保存" else "存歌单", color = colors.accent, style = IdjType.meta)
            }
            val same = player.hasActiveSession && remember(player.queue, tracks) {
                player.queue.size == tracks.size && tracks.indices.all { tracks[it].samePlaylistRecording(player.queue[it]) }
            }
            val playing = same && player.isPlaying
            val label = when { playing -> "暂停播放"; same -> "继续播放"; partial -> "播放这 ${tracks.size} 首"; else -> "全部播放" }
            Box(Modifier.size(50.dp).background(colors.accent, CircleShape).pressClick(label = label) {
                if (same) player.togglePlayPause() else player.play(tracks.first(), tracks)
            }, contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.size(26.dp), tint = colors.onAccent)
            }
        }
    }
}
