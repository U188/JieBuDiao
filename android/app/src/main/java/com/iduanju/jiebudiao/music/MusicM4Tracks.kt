package com.iduanju.jiebudiao.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

@Composable
internal fun rememberLibraryResults(
    state: MusicM4LibraryState, store: MusicStore, tracks: List<MusicTrack>, files: LibraryFiles?, network: LibraryNetwork,
    sources: List<MusicCatalogSource>,
): LibraryResults? {
    val tab = state.tab
    val page = state.page
    val configs = store.nasConfigs
    val devices = remember(configs) { configs.associateBy { it.id } }
    val hasNas = remember(tracks) { tab != LibraryTabKind.Nas && tracks.any { it.source.isNAS } }
    val nas = if (hasNas) store.nasTracks else emptyList()
    val failed = store.nasSyncs.filterValues { it == NasSync.Unavailable }.keys
    val history = if (tab == LibraryTabKind.Recent) {
        val today by rememberMusicDate()
        val times = store.syncMeta.recentsPlayedAt
        remember(tracks, times, today) { libraryHistory(tracks, times, today) }
    } else emptyMap()
    val stems = if (tab == LibraryTabKind.Local) emptySet() else store.cachedStems
    val lx = IdjApp.instance.lxMusicStore
    val local = files?.tracks
    val fileError = files?.error
    val songs by produceState<List<LibrarySong>?>(null, tracks, local, fileError, configs, nas, network, failed,
        stems, sources, history, store.loginFingerprint, lx.sources, lx.preferLXSource) {
        val enabled = sources.mapTo(HashSet()) { it.id }
        value = withContext(Dispatchers.Default) {
            val digest = if (stems.isEmpty()) null else MessageDigest.getInstance("SHA-256")
            val directory = nas.associateBy { it.id }
            tracks.map { original ->
                val track = local?.get(original.id) ?: directory[original.id] ?: original
                val file = track.libraryLocal
                val device = if (track.source.isNAS) track.libraryDevice else null
                val folder = track.extraMeta?.get("folder")
                val plugin = track.routedToInstalledPlugin().pluginId
                val source = when {
                    tab == LibraryTabKind.Local -> folder.orEmpty()
                    file -> "local"
                    device != null -> device
                    else -> plugin ?: track.sourceId
                }
                val label = when {
                    tab == LibraryTabKind.Local -> folder.orEmpty()
                    file -> "本地"
                    device != null -> devices[device]?.name ?: track.sourceDisplayLabel
                    else -> track.sourceDisplayLabel
                }
                val cached = !file && digest != null && musicCacheStem(track, digest, preferredLxSource(track))?.let(stems::contains) == true
                val blocked = when {
                    file -> when {
                        fileError != null -> fileError
                        local?.containsKey(track.id) == true -> null
                        else -> "原文件不可用"
                    }
                    cached -> null
                    device != null -> when {
                        device !in devices -> "设备已移除"
                        devices[device]?.enabled == false -> "已停用"
                        !network.connected -> "未连接"
                        device in failed -> "待重试"
                        else -> null
                    }
                    plugin != null && plugin !in enabled -> "音源不可用"
                    !network.online -> "需联网"
                    else -> null
                }
                val played = history[track.id]
                LibrarySong(track, source, label, played?.first, played?.second.orEmpty(), cached, blocked)
            }
        }
    }
    val rows = songs ?: return null
    val query = page.query
    val filter = page.filter
    val day = page.day
    val labels = remember(tab, devices) {
        if (tab != LibraryTabKind.Nas) return@remember emptyMap()
        val names = configs.groupingBy { it.name }.eachCount()
        devices.mapValues { (_, config) ->
            if (names[config.name] == 1) config.name else "${config.name} · ${config.kind.label} · ${config.id.takeLast(6)}"
        }
    }
    val results by produceState<LibraryResults?>(null, rows, query, filter, day, labels) {
        value = withContext(Dispatchers.Default) { libraryResults(rows, query, filter, day, labels) }
    }
    return results
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MusicM4TrackList(
    list: LazyListState, bottom: Dp, state: MusicM4LibraryState, results: LibraryResults, network: LibraryNetwork,
    onSave: (List<MusicTrack>, MusicSyncMeta) -> Unit, onDiscover: () -> Unit, onNas: () -> Unit, onRecover: (LibrarySong) -> Unit,
) {
    val app = IdjApp.instance
    val store = app.musicStore
    val player = app.musicPlayer
    val colors = IdjThemeColors
    val scope = rememberCoroutineScope()
    val page = state.page
    val tab = state.tab
    val songs = results.songs
    val queue = results.queue
    val likes = remember(store.favorites) { store.favorites.mapTo(HashSet()) { it.id } }
    val messages = remember { SnackbarHostState() }
    var selected by remember(page.query, page.filter, page.day) { mutableStateOf<Set<String>?>(null) }
    var deleting by remember(tab) { mutableStateOf<Set<String>?>(null) }
    deleting?.let { ids ->
        GlassConfirm(onDismissRequest = { deleting = null }, title = "删除 ${ids.size} 条播放记录？",
            message = "同步后，其他设备上的对应记录也会删除。播放、喜欢和本地文件不受影响。", confirmText = "删除", destructive = true,
            onConfirm = {
                store.removeRecents(ids)
                deleting = null
                selected = null
            })
    }
    LaunchedEffect(songs) {
        selected?.let { ids -> selected = songs.mapNotNullTo(HashSet()) { it.track.id.takeIf(ids::contains) } }
    }
    LaunchedEffect(page.query, page.filter, page.day) { messages.currentSnackbarData?.dismiss() }
    val selecting = selected != null
    BackHandler(selecting && !app.audioOverlayOpen) { selected = null }

    fun changeLikes(targets: List<MusicTrack>, remove: Boolean) {
        selected = null
        val edit = LibraryFavoriteEdit.create(store.favorites, targets, remove)
        if (edit.ids.isEmpty()) {
            GlassToast.show("所选歌曲都已在喜欢中")
            return
        }
        val index = list.firstVisibleItemIndex
        val offset = list.firstVisibleItemScrollOffset
        onSave(edit.after, edit.metadata(store.syncMeta))
        val message = if (remove) "已取消喜欢" else "已加入喜欢"
        messages.currentSnackbarData?.dismiss()
        scope.launch {
            val action = messages.showSnackbar("$message · ${edit.ids.size} 首", "撤销", duration = SnackbarDuration.Short)
            if (action != SnackbarResult.ActionPerformed) return@launch
            if (store.favorites != edit.after) {
                GlassToast.show("收藏已更新，未覆盖新的更改")
                return@launch
            }
            onSave(edit.before, edit.metadata(store.syncMeta, undo = true))
            list.requestScrollToItem(index, offset)
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = bottom)) {
            if (!network.online && (tab == LibraryTabKind.Recent || tab == LibraryTabKind.Liked)) {
                item("offline") { LibraryOffline() }
            }
            if (results.slices.isNotEmpty()) item("tape") {
                MusicM4Tape(results.slices, page.day) { state.refine(list, day = it) }
            }
            if (tab == LibraryTabKind.Nas && store.nasConfigs.isNotEmpty()) item("nas") {
                LibraryNasStatus(state, network, onNas) { device ->
                    scope.launch { store.syncLibraryNas(device) }
                }
            }
            if (songs.isEmpty()) item("empty") {
                when {
                    page.query.isNotBlank() || page.filter.isNotEmpty() || page.day != null -> LibraryNoMatch(state, list)
                    tab == LibraryTabKind.Liked -> EmptyState("还没有喜欢的歌",
                        actionText = "查看最近播放") { state.select(LibraryTabKind.Recent, list) }
                    tab == LibraryTabKind.Local -> EmptyState("未找到本地音乐")
                    tab == LibraryTabKind.Nas -> if (store.nasConfigs.isEmpty()) {
                        EmptyState("还没有连接 NAS", actionText = "添加 NAS", onAction = onNas)
                    } else EmptyState("暂无 NAS 歌曲")
                    else -> EmptyState("还没有播放记录", actionText = "去发现", onAction = onDiscover)
                }
            } else {
                stickyHeader(key = "actions") {
                    Row(Modifier.fillMaxWidth().background(colors.bg).heightIn(min = 52.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        val ids = selected
                        if (ids == null) {
                            Row(Modifier.heightIn(min = 48.dp).clickable(enabled = queue.isNotEmpty()) {
                                player.playInOrder(queue)
                            }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Filled.PlayArrow, null, Modifier.size(30.dp).background(colors.accent, CircleShape)
                                    .padding(5.dp), tint = colors.onAccent)
                                Text(if (queue.size == songs.size) "全部播放" else "可播放", style = IdjType.category,
                                    color = colors.text, fontWeight = FontWeight.Bold)
                                Text("${queue.size} 首", style = IdjType.meta, color = colors.secondary)
                            }
                            if (page.day != null) LibraryAction("全部日期") { state.refine(list) }
                            LibraryAction("多选") { selected = emptySet() }
                        } else {
                            val all = ids.size == songs.size
                            val remove = tab == LibraryTabKind.Liked
                            Text("已选 ${ids.size}", style = IdjType.action, color = colors.text)
                            LibraryAction(if (all) "清空" else "全选") {
                                selected = if (all) emptySet() else songs.mapTo(HashSet()) { it.track.id }
                            }
                            LibraryAction(if (remove) "取消喜欢" else "加入喜欢", ids.isNotEmpty()) {
                                changeLikes(songs.mapNotNull { it.track.takeIf { track -> track.id in ids } }, remove)
                            }
                            if (tab == LibraryTabKind.Recent) LibraryAction("删除记录", ids.isNotEmpty()) { deleting = ids }
                            LibraryAction("取消") { selected = null }
                        }
                    }
                }
                itemsIndexed(songs, key = { _, song -> "song:${song.track.id}" }) { index, song ->
                    if (song.day != null && song.day != songs.getOrNull(index - 1)?.day) {
                        Row(Modifier.padding(top = if (index == 0) 12.dp else 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(song.day.label, Modifier.semantics { heading() }, style = MusicType.section, color = colors.text)
                            Hairline(Modifier.padding(start = 12.dp))
                        }
                    }
                    val id = song.track.id
                    LibraryTrackRow(song, queue, id in likes, selected?.contains(id), tab == LibraryTabKind.Local,
                        onRecover = { onRecover(song) }, onToggle = { changeLikes(listOf(song.track), id in likes) }, onSelect = {
                            selected = selected?.let { if (id in it) it - id else it + id }
                        })
                }
            }
        }
        SnackbarHost(messages, Modifier.align(Alignment.BottomCenter).padding(bottom = bottom))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryTrackRow(
    song: LibrarySong, queue: List<MusicTrack>, liked: Boolean, checked: Boolean?, local: Boolean,
    onRecover: () -> Unit, onToggle: () -> Unit, onSelect: () -> Unit,
) {
    val colors = IdjThemeColors
    val player = IdjApp.instance.musicPlayer
    val track = song.track
    val active = player.hasActiveSession && player.currentTrack?.id == track.id
    var menu by remember(track.id) { mutableStateOf(false) }
    val large = LocalDensity.current.fontScale > 1.18f
    val narrow = LocalLayoutMetrics.current.widthDp < 350
    Row(Modifier.fillMaxWidth().heightIn(min = 65.dp), verticalAlignment = Alignment.CenterVertically) {
        val action = if (checked != null) Modifier.clickable(onClick = onSelect).semantics { selected = checked }
            else Modifier.pressLongClick(.985f, longLabel = "歌曲操作", onLongClick = { menu = true }) {
                when {
                    song.blocked != null -> menu = true
                    active && player.matchesQueue(queue) -> player.togglePlayPause()
                    else -> player.play(track, queue)
                }
            }
        Row(Modifier.weight(1f).then(action).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (narrow) 6.dp else 9.dp)) {
            if (checked != null) Icon(if (checked) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                null, tint = if (checked) colors.accent else colors.tertiary)
            val shape = RoundedCornerShape(11.dp)
            Box(Modifier.size(if (large || narrow) 42.dp else 48.dp).spreadShadow(shape).clip(shape), contentAlignment = Alignment.Center) {
                YMCoverImage(track.coverURL, Modifier.fillMaxSize(), corner = 11.dp)
                if (active) {
                    Box(Modifier.matchParentSize().background(colors.mediaBase.copy(alpha = .6f)))
                    Icon(if (player.isPlaying) Icons.Filled.GraphicEq else Icons.Filled.Pause, "当前曲目", tint = colors.mediaInk)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                WallCaption(track.title, role = if (active) null else WallRole.Title, style = MusicType.row, color = if (active) colors.accent else colors.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val credit = listOfNotNull(track.artist, track.extraMeta?.get("fileName")?.takeIf { local })
                    .filter(String::isNotBlank).joinToString(" · ")
                if (credit.isNotEmpty()) WallCaption(credit, style = MusicType.credit, color = colors.secondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    WallCaption(song.label, style = IdjType.meta, color = colors.tertiary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (song.cached) Text("临时缓存", Modifier.background(colors.selectionFill, RoundedCornerShape(6.dp))
                        .padding(horizontal = 5.dp), color = colors.accent, style = IdjType.dockLabel, maxLines = 1)
                    if (song.blocked != null || !narrow && song.stamp.isNotBlank()) {
                        WallCaption(song.blocked ?: song.stamp, role = if (song.blocked == null) WallRole.Detail else null, style = IdjType.meta,
                            color = if (song.blocked == null) colors.tertiary else colors.danger)
                    }
                }
            }
        }
        if (checked == null) IconButton({ menu = true }) {
            Icon(Icons.Filled.Info, "歌曲操作，${track.title}", Modifier.size(20.dp), tint = colors.secondary)
        }
        if (checked == null) IconButton(onToggle) {
            Icon(if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                "${if (liked) "取消喜欢" else "喜欢"} ${track.title} · ${song.label}", Modifier.size(21.dp),
                tint = if (liked) colors.favorite else colors.secondary)
        }
    }
    if (menu) M4TrackPanel(track, queue, blocked = song.blocked, retry = onRecover) { menu = false }
}
