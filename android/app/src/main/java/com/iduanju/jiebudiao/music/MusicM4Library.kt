package com.iduanju.jiebudiao.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun MusicM4LibraryTab(
    listState: LazyListState, pad: Dp, bottom: Dp, state: MusicM4LibraryState, sources: List<MusicCatalogSource>,
    onSaveFavorites: (List<MusicTrack>, MusicSyncMeta) -> Unit,
    onDiscover: () -> Unit, onPlaylist: (MusicPlaylist) -> Unit,
) {
    val app = IdjApp.instance
    val store = app.musicStore
    val go = LocalNavigate.current
    val focus = LocalFocusManager.current
    val network = rememberLibraryNetwork()
    val tab = state.tab
    val page = state.page
    var filtersOpen by remember(tab) { mutableStateOf(false) }
    val sourceTracks = when (tab) {
        LibraryTabKind.Recent -> store.recents
        LibraryTabKind.Liked -> store.favorites
        LibraryTabKind.Nas -> store.nasTracks
        else -> emptyList()
    }
    val localIds = remember(sourceTracks) { sourceTracks.filter { it.libraryLocal }.map { it.sourceTrackId } }
    val files = if (tab == LibraryTabKind.Local || localIds.isNotEmpty()) key(tab) { rememberLibraryFiles(localIds) } else null
    val tracks = if (tab == LibraryTabKind.Local) remember(files) { files?.tracks?.values?.toList().orEmpty() } else sourceTracks
    val results = if (tab != LibraryTabKind.Lists && files?.loading != true) key(tab) {
        rememberLibraryResults(state, store, tracks, files, network, sources)
    } else null
    LaunchedEffect(tab, store.nasConfigs, page.filter) {
        if (tab == LibraryTabKind.Nas && page.filter.isNotEmpty() && store.nasConfigs.none { it.id == page.filter }) {
            state.refine(listState, filter = "")
        }
    }
    val filters = if (tab == LibraryTabKind.Lists) mapOf("own" to "自建歌单", "cloud" to "云端歌单")
        else results?.filters.orEmpty()
    BackHandler((page.query.isNotEmpty() || page.filter.isNotEmpty() || page.day != null) &&
        !app.musicPlayer.showFullPlayer && !app.audiobookPlayer.showPlayer) {
        focus.clearFocus()
        when {
            page.day != null -> state.refine(listState)
            page.query.isNotEmpty() -> state.refine(listState, query = "")
            else -> state.refine(listState, filter = "")
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = pad)) {
        LibraryHeader(tab, page.query, filters[page.filter] ?: tab.all,
            onArchive = { focus.clearFocus(); go("music/archive") },
            onTab = { focus.clearFocus(); state.select(it, listState) },
            onQuery = { state.refine(listState, query = it) },
            onFilters = { focus.clearFocus(); filtersOpen = true })
        key(tab) {
            when {
                tab == LibraryTabKind.Lists -> LibraryPlaylists(listState, bottom, state, network, onPlaylist)
                tab == LibraryTabKind.Local && files?.error != null -> EmptyState(files.error,
                    actionText = files.action, onAction = files.retry)
                results == null -> LoadingState(text = "正在读取曲库…")
                else -> MusicM4TrackList(listState, bottom, state, results, network, onSaveFavorites,
                    onDiscover = onDiscover, onNas = { go(MusicSourcePage.NAS.route) },
                    onRecover = { song ->
                        when {
                            song.track.libraryLocal && files?.error != null -> files.retry()
                            song.track.source.isNAS -> go(MusicSourcePage.NAS.route)
                            song.blocked == "音源不可用" -> go(MusicSourcePage.Accounts.route)
                            else -> GlassToast.show(song.blocked.orEmpty())
                        }
                    })
            }
        }
    }
    if (filtersOpen) PlayerBottomSheet(tab.filterTitle, { filtersOpen = false }, scroll = false) {
        val options = linkedMapOf("" to tab.all) + filters
        MusicChoiceGrid(options.keys.toList(), page.filter, { options.getValue(it) },
            modifier = Modifier.weight(1f, fill = false), onDismiss = { filtersOpen = false }) {
            state.refine(listState, filter = it)
        }
    }
}

@Composable
private fun LibraryHeader(
    tab: LibraryTabKind, query: String, label: String, onArchive: () -> Unit, onTab: (LibraryTabKind) -> Unit,
    onQuery: (String) -> Unit, onFilters: () -> Unit,
) {
    val colors = IdjThemeColors
    val focus = LocalFocusManager.current
    val density = LocalDensity.current
    val compact = density.fontScale > 1.15f
    if (WindowInsets.ime.getBottom(density) == 0) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("我的曲库", Modifier.weight(1f).semantics { heading() }, color = colors.text,
                style = MusicType.page)
            LibraryAction("典藏", onClick = onArchive)
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(), horizontalArrangement = Arrangement.SpaceBetween) {
        LibraryTabKind.entries.forEach { item ->
            val active = item == tab
            Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .selectable(active, role = Role.Tab) { onTab(item) }, contentAlignment = Alignment.Center) {
                Text(item.label, color = if (active) colors.text else colors.secondary,
                    style = IdjType.category.copy(fontSize = if (compact) 14.sp else 16.sp),
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                if (active) Spacer(Modifier.align(Alignment.BottomCenter).size(22.dp, 3.dp).background(colors.accent, CircleShape))
            }
        }
    }
    val shape = CircleShape
    val hint = when (tab) {
        LibraryTabKind.Lists -> "找歌单名或单曲"
        LibraryTabKind.Local -> "找歌名、歌手或文件"
        else -> "找歌名、歌手或专辑"
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(shape).background(colors.surface)
        .border(1.dp, colors.hairline, shape).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Search, null, Modifier.size(19.dp), tint = colors.secondary)
        BasicTextField(query, onQuery, Modifier.weight(1f).padding(horizontal = 7.dp), singleLine = true,
            textStyle = IdjType.body.copy(color = colors.text), cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }), decorationBox = { field ->
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(hint, style = IdjType.action, color = colors.tertiary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
            })
        if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(Icons.Filled.Close, "清除查找词", tint = colors.secondary) }
        Box(Modifier.size(1.dp, 20.dp).background(colors.hairline))
        Row(Modifier.widthIn(min = 48.dp, max = if (compact) 96.dp else 128.dp).heightIn(min = 48.dp).clickable(onClick = onFilters).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            val tint = if (label == tab.all) colors.secondary else colors.accent
            if (!compact) Icon(Icons.Filled.Tune, tab.filterTitle, Modifier.size(17.dp), tint = tint)
            Text(label, style = IdjType.action, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun LibraryAction(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = IdjThemeColors
    Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Text(text, style = IdjType.action, color = if (enabled) colors.accent else colors.tertiary, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun LibraryOffline() {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Filled.Info, null, Modifier.size(17.dp), tint = colors.accent)
        Text("已离线", color = colors.secondary, style = IdjType.meta)
    }
}

@Composable
internal fun LibraryNoMatch(state: MusicM4LibraryState, list: LazyListState) {
    EmptyState("没有匹配的结果", actionText = "清除查找条件") {
        state.refine(list, query = "", filter = "")
    }
}

@Composable
internal fun LibraryNasStatus(
    state: MusicM4LibraryState, network: LibraryNetwork, onNas: () -> Unit, onSync: (String) -> Unit,
) {
    val store = IdjApp.instance.musicStore
    val colors = IdjThemeColors
    val device = state.page.filter
    val configs = store.nasConfigs.filter { device.isEmpty() || it.id == device }
    val syncing = configs.any { store.nasSyncs[it.id] == NasSync.Reading }
    val failed = configs.any { store.nasSyncs[it.id] == NasSync.Unavailable }
    val count = configs.sumOf { store.nasTrackCount(it.id) }
    val message = when {
        syncing -> "正在同步歌曲…"
        !network.connected -> if (count > 0) "NAS 未连接，保留 $count 首索引" else "NAS 未连接"
        failed -> if (count > 0) "同步未完成，保留 $count 首索引" else "同步未获取到歌曲"
        count == 0 -> "尚未同步"
        else -> "已同步 $count 首"
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message, Modifier.weight(1f), style = MusicType.credit,
            color = if (failed && network.connected && !syncing) colors.danger else colors.secondary)
        if (network.connected && configs.any { it.enabled }) {
            LibraryAction(if (syncing) "同步中…" else if (failed) "重试" else "立即同步", !syncing) {
                onSync(device)
            }
        }
        IconButton(onNas) { Icon(Icons.Filled.Settings, "NAS 设置", tint = colors.secondary) }
    }
}

@Composable
private fun LibraryPlaylists(
    list: LazyListState, bottom: Dp, state: MusicM4LibraryState, network: LibraryNetwork, onPlaylist: (MusicPlaylist) -> Unit,
) {
    val store = IdjApp.instance.musicStore
    val go = LocalNavigate.current
    val colors = IdjThemeColors
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    val query = state.page.query
    val filter = state.page.filter
    val local = if (filter == "cloud") emptyList() else store.playlists
    val remoteLists = if (filter == "own") emptyList() else store.cloudPlaylists
    val (own, cloud) = if (query.isBlank()) local to remoteLists else {
        val matches by produceState(local to remoteLists, local, remoteLists, query) {
            value = withContext(Dispatchers.Default) {
                val terms = query.libraryTerms()
                libraryPlaylists(local, terms) to libraryPlaylists(remoteLists, terms)
            }
        }
        matches
    }
    val loggedIn = store.hasAnyLoggedInSource
    val syncing = store.syncingCloudPlaylists
    val failed = store.cloudSyncFailures.isNotEmpty()
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = bottom)) {
        if (!network.online) item("offline") { LibraryOffline() }
        if (own.isEmpty() && cloud.isEmpty() && query.isNotBlank()) {
            item("no-match") { LibraryNoMatch(state, list) }
            item("create") { LibraryAction("新建歌单") { creating = true } }
        } else {
            fun group(remote: Boolean, playlists: List<MusicPlaylist>) {
                if (query.isNotBlank() && playlists.isEmpty()) return
                val name = if (remote) "云端歌单" else "自建歌单"
                item(name) {
                    Row(Modifier.fillMaxWidth().padding(top = if (remote && filter != "cloud") 24.dp else 8.dp)
                        .heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f, fill = false).semantics { heading() }, style = MusicType.section, color = colors.text)
                        if (playlists.isNotEmpty()) Text(playlists.size.toString(), Modifier.padding(horizontal = 8.dp),
                            style = IdjType.meta, color = colors.secondary)
                    }
                        if (!remote) LibraryAction("＋ 新建") { creating = true }
                        else LibraryAction(when {
                            syncing -> "同步中…"
                            loggedIn && failed -> "重试同步"
                            loggedIn -> "立即同步"
                            else -> "登录同步"
                        }, !syncing) {
                            when {
                                !loggedIn -> go(MusicSourcePage.Accounts.route)
                                !network.online -> GlassToast.show("当前离线，已保留上次同步的歌单")
                                else -> scope.launch {
                                    val count = store.syncCloudPlaylists()
                                    if (store.cloudSyncFailures.isEmpty()) {
                                        GlassToast.show(if (count > 0) "已同步 $count 个云端歌单" else "云端暂无歌单")
                                    }
                                }
                            }
                        }
                    }
                    if (remote && syncing) GlassLoadingBar()
                    else if (remote && loggedIn && failed) {
                        val kept = store.cloudPlaylists.any { it.pluginId in store.cloudSyncFailures }
                        Text(if (kept) "部分音源同步失败，已保留上次的歌单" else "同步失败，请检查网络或登录状态",
                            style = MusicType.credit, color = colors.danger)
                    }
                }
                items(playlists, key = { "$name:${it.id}" }) { item ->
                    val label = if (!remote) "本机" else item.pluginId?.let { IdjApp.instance.plugins.manifest(it)?.name }
                        ?: item.source?.label ?: "云端"
                    Row(Modifier.fillMaxWidth().pressClick(.985f) { onPlaylist(item) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        YMCoverImage(item.displayCoverURL, Modifier.size(59.dp), corner = 12.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(item.name, color = colors.text, style = MusicType.row,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val count = if (remote && item.displayTrackCount == 0) "" else " · ${item.displayTrackCount} 首"
                            Text(label + count, style = IdjType.meta, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (filter != "cloud") group(false, own)
            if (filter != "own") group(true, cloud)
        }
    }
    if (creating) {
        val first = remember { store.playlists.firstOrNull()?.id }
        NewPlaylistDialog {
            creating = false
            if (first != store.playlists.firstOrNull()?.id) state.refine(list, query = "", filter = "own")
        }
    }
}
