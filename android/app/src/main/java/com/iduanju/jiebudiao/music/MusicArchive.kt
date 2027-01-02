package com.iduanju.jiebudiao.music

import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.wallHeaderInk
import com.iduanju.jiebudiao.ui.theme.homeBackground
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.launch

private enum class RackTab(val label: String) { All("全部"), Liked("喜欢"), Recent("最近听过") }

@Composable
internal fun ArchiveTab(
    tracks: List<MusicTrack>, currentIndex: Int, onBack: (() -> Unit)? = null, onChangeIndex: (Int) -> Unit,
) {
    val app = IdjApp.instance
    app.rememberMusicFreePlugins() ?: return GlassLoadingBar()
    val store = app.musicStore
    val state = remember { MusicM4LibraryState(LibraryTabKind.Liked) }
    val recent = remember { store.recents }
    val snapshot = remember { (tracks + store.favorites + recent).distinctBy { it.id } }
    val localIds = remember { snapshot.filter { it.libraryLocal }.map { it.sourceTrackId } }
    val files = if (localIds.isEmpty()) null else rememberLibraryFiles(localIds)
    val network = rememberLibraryNetwork()
    val results = rememberLibraryResults(state, store, snapshot, files, network, musicCatalogs(app))
    val scope = rememberCoroutineScope()
    val go = LocalNavigate.current
    Box(Modifier.fillMaxSize().homeBackground(IdjThemeColors.bg)
        .then(if (onBack != null) Modifier.statusBarsPadding() else Modifier), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 540.dp).fillMaxSize().padding(horizontal = LocalLayoutMetrics.current.editorialPadding)
            .padding(bottom = rootBottomInset())) {
            if (results == null || files?.loading == true) {
                LoadingState(text = "正在整理唱片架")
            } else {
                ArchiveBrowser(results, recent, snapshot.getOrNull(currentIndex)?.id, onBack, onChangeIndex) { song ->
                    val device = song.track.libraryDevice
                    when {
                        song.track.libraryLocal && files?.error != null -> files.retry()
                        song.track.source.isNAS && store.nasConfigs.none { it.id == device && it.enabled } -> go(MusicRoutes.NAS)
                        song.track.source.isNAS && store.nasSyncs[device] == NasSync.Reading -> GlassToast.show("正在同步歌曲…")
                        song.track.source.isNAS && network.connected -> scope.launch {
                            store.syncLibraryNas(device)
                            when (store.nasSyncs[device]) {
                                NasSync.Unavailable -> GlassToast.show("暂时无法连接，已保留目录")
                                NasSync.Updated -> GlassToast.show("已更新设备目录")
                                else -> Unit
                            }
                        }
                        song.blocked == "音源不可用" -> go(MusicRoutes.ACCOUNTS)
                        else -> GlassToast.show(song.blocked ?: "暂时无法播放")
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ArchiveBrowser(
    results: LibraryResults, recent: List<MusicTrack>, initialId: String?, onBack: (() -> Unit)?,
    onChangeIndex: (Int) -> Unit, retry: (LibrarySong) -> Unit,
) {
    val app = IdjApp.instance
    val store = app.musicStore
    val colors = IdjThemeColors
    val focus = LocalFocusManager.current
    val likes = remember(store.favorites) { store.favorites.mapTo(HashSet()) { it.id } }
    val recentIds = remember(recent) { recent.mapTo(HashSet()) { it.id } }
    val positions = remember(results) { results.songs.mapIndexed { index, song -> song.track.id to index }.toMap() }
    var selectedId by rememberSaveable { mutableStateOf(initialId) }
    var savedTab by rememberSaveable { mutableStateOf(RackTab.All) }
    var savedSource by rememberSaveable { mutableStateOf("") }
    var searchTab by rememberSaveable { mutableStateOf(RackTab.All) }
    var searchSource by rememberSaveable { mutableStateOf("") }
    var list by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<LibrarySong?>(null) }
    var direct by remember { mutableStateOf(false) }
    val searching = query != null
    val tab = if (searching) searchTab else savedTab
    val source = if (searching) searchSource else savedSource
    val canFilter = results.filters.size > 1 || source.isNotEmpty()
    var filters by remember(canFilter) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val searchState = rememberLazyListState()
    val visible = remember(results, likes, tab, source, query) {
        val rows = when (tab) {
            RackTab.All -> results.songs.filter { it.track.id in likes || it.track.id in recentIds }
            RackTab.Liked -> results.songs.filter { it.track.id in likes }
            RackTab.Recent -> recent.mapNotNull { track -> positions[track.id]?.let(results.songs::get) }
        }
        libraryResults(rows, query.orEmpty(), source, null)
    }
    val songs = visible.songs
    val songPositions = remember(songs) { songs.mapIndexed { position, song -> song.track.id to position }.toMap() }
    val index = songPositions[selectedId] ?: 0
    fun pick(position: Int) {
        val id = songs[position].track.id
        if (searching) {
            savedTab = searchTab
            savedSource = searchSource
        }
        selectedId = id
        positions[id]?.let(onChangeIndex)
    }
    fun open(song: LibrarySong, playlists: Boolean) {
        direct = playlists
        menu = song
    }
    fun cancelSearch() {
        focus.clearFocus()
        query = null
    }
    BackHandler(searching && menu == null && !filters && !app.audioOverlayOpen) {
        cancelSearch()
    }
    val toolbar: @Composable RowScope.() -> Unit = {
        IconButton({
            searchTab = savedTab
            searchSource = savedSource
            query = ""
            searchState.requestScrollToItem(0)
        }) { Icon(Icons.Filled.Search, "查找典藏", tint = colors.text) }
        Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable(role = Role.Button) {
            if (!list && songs.isNotEmpty() && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                listState.requestScrollToItem((index - 2).coerceAtLeast(0))
            }
            list = !list
        }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(if (list) Icons.Filled.LibraryMusic else Icons.Filled.ViewHeadline, if (list) "唱片架" else "列表",
                Modifier.size(21.dp), tint = colors.accent)
            if (onBack != null) Text(if (list) "唱片架" else "列表", style = IdjType.action, color = colors.accent)
        }
    }
    if (searching) {
        val requester = remember { FocusRequester() }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassSearchField(query.orEmpty(), { query = it; searchState.requestScrollToItem(0) }, Modifier.weight(1f),
                placeholder = "歌名、歌手或专辑", fieldModifier = Modifier.focusRequester(requester), onSearch = { focus.clearFocus() })
            LibraryAction("取消", onClick = ::cancelSearch)
        }
        LaunchedEffect(Unit) { requester.requestFocus() }
    } else if (onBack != null) {
        Row(Modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.Filled.ChevronLeft, "返回曲库", tint = colors.text) }
            Text("典藏唱片架", Modifier.weight(1f), style = IdjType.navigationTitle, color = colors.text.wallHeaderInk(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            toolbar()
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RackTab.entries.forEach { entry ->
                val active = entry == tab
                Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).selectable(active, role = Role.Tab) {
                    if (searching) searchTab = entry else savedTab = entry
                    (if (searching) searchState else listState).requestScrollToItem(0)
                }, contentAlignment = Alignment.Center) {
                    Text(entry.label, style = IdjType.category, color = if (active) colors.text else colors.secondary,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                    if (active) Box(Modifier.align(Alignment.BottomCenter).size(22.dp, 3.dp).background(colors.accent, CircleShape))
                }
            }
        }
        if (canFilter) Row(Modifier.widthIn(min = 48.dp, max = 110.dp).heightIn(min = 48.dp).clickable { focus.clearFocus(); filters = true },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(Icons.Filled.Tune, "筛选来源", Modifier.size(19.dp), tint = colors.accent)
            if (onBack != null || searching || source.isNotEmpty()) Text(results.filters[source] ?: "来源", Modifier.padding(start = 4.dp),
                style = IdjType.action, color = colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!searching && onBack == null) toolbar()
    }
    when {
        results.songs.isEmpty() -> EmptyState("还没有典藏唱片")
        songs.isEmpty() -> EmptyState("没找到歌曲", actionText = "查看全部", onAction = {
            cancelSearch()
            savedSource = ""
            savedTab = RackTab.All
        })
        list || searching -> LazyColumn(Modifier.weight(1f), state = if (searching) searchState else listState,
            contentPadding = PaddingValues(vertical = 10.dp)) {
            itemsIndexed(songs, key = { _, song -> song.track.id }) { position, song ->
                val track = song.track
                val active = index == position
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).heightIn(min = 68.dp).clickable { pick(position); cancelSearch(); list = false },
                        horizontalArrangement = Arrangement.spacedBy(11.dp), verticalAlignment = Alignment.CenterVertically) {
                        val ring = if (active) Modifier.border(2.dp, colors.accent, RoundedCornerShape(11.dp)).padding(3.dp) else Modifier.padding(3.dp)
                        YMCoverImage(track.coverURL, Modifier.size(50.dp).then(ring), corner = 10.dp)
                        Column(Modifier.weight(1f)) {
                            WallCaption(track.title, role = if (active) null else WallRole.Title, style = MusicType.row, color = if (active) colors.accent else colors.text,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            WallCaption(song.rackLabel(), Modifier.padding(top = 5.dp), style = MusicType.credit, color = colors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    M4Heart(track, track.id in likes)
                    IconButton({ open(song, false) }) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "${track.title}歌曲操作", tint = colors.accent) }
                }
            }
        }
        else -> MusicM4Rack(visible, index, ::pick, ::open, retry)
    }
    if (filters) PlayerBottomSheet("筛选来源", { filters = false }, scroll = false) {
        val options = linkedMapOf("" to "全部来源") + results.filters
        MusicChoiceGrid(options.keys.toList(), source, { options.getValue(it) }, modifier = Modifier.weight(1f, fill = false),
            onDismiss = { filters = false }) {
            if (searching) searchSource = it else savedSource = it
            (if (searching) searchState else listState).requestScrollToItem(0)
        }
    }
    menu?.let { entry ->
        val song = positions[entry.track.id]?.let(results.songs::get) ?: entry
        M4TrackPanel(song.track, visible.queue, direct, song.blocked, { retry(song) }) { menu = null }
    }
}

internal fun LibrarySong.rackLabel(): String = listOfNotNull(track.artist.takeIf { it.isNotBlank() }, label, blocked).joinToString(" · ")
