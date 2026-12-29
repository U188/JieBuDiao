package com.iduanju.jiebudiao.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.data.SearchHistoryStore
import com.iduanju.jiebudiao.music.MusicSearchGroup.Playlists
import com.iduanju.jiebudiao.music.MusicSearchGroup.Songs
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

internal class MusicM3SearchPosition {
    var index = 0
    var offset = 0
    var focus: String? = null
    var sleeve = 0
}

internal class MusicM3SearchState {
    var query by mutableStateOf("")
        private set
    var preferred by mutableStateOf(Songs)
    var comparing by mutableStateOf(false)
        private set
    var reference by mutableStateOf<MusicM3Recording?>(null)
        private set
    private val positions = mutableMapOf<Pair<MusicCatalogSource, MusicSearchGroup>, MusicM3SearchPosition>()

    fun position(source: MusicCatalogSource, group: MusicSearchGroup) =
        positions.getOrPut(source to group) { MusicM3SearchPosition() }

    fun updateSources(sources: List<MusicCatalogSource>) {
        positions.keys.removeAll { it.first !in sources }
        if (reference?.source?.let { it !in sources } == true) compare(false)
    }

    fun edit(value: String) {
        if (query.trim() != value.trim()) {
            compare(false)
            positions.clear()
        }
        query = value
    }

    fun compare(enabled: Boolean, recording: MusicM3Recording? = null) {
        comparing = enabled
        reference = recording
    }
}

@Composable
internal fun MusicM3SearchTab(
    listState: LazyListState, pad: Dp, bottom: Dp, session: MusicCatalogSession,
    sources: List<MusicCatalogSource>, history: SearchHistoryStore, state: MusicM3SearchState,
    onSource: (String) -> Unit, onPlaylist: (MusicPlaylist) -> Unit, onBack: (() -> Unit)?,
) {
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    val focus = LocalFocusManager.current
    val source = session.source
    val search = session.search
    val withSongs = source?.supportsSearch == true
    val withLists = source?.supportsPlaylistSearch == true
    val term = state.query.trim()
    val group = when {
        !withLists -> Songs
        !withSongs -> Playlists
        else -> state.preferred
    }
    val comparing = state.comparing && group == Songs && withSongs
    val app = IdjApp.instance
    BackHandler(comparing && !app.musicPlayer.showFullPlayer && !app.audiobookPlayer.showPlayer) {
        state.compare(false)
    }
    fun manageSources() {
        focus.clearFocus()
        go(MusicSourcePage.Accounts.route)
    }
    fun change(text: String, submit: Boolean) {
        val value = if (submit) text.trim() else text
        if (submit) {
            if (value.isEmpty()) return
            focus.clearFocus()
            history.add(value)
        }
        if (value.isBlank() && state.query.isNotBlank()) listState.requestScrollToItem(0)
        state.edit(value)
        if (search.term != value.trim() || (submit && (search.searching || search.error != null))) {
            search.request(value, withSongs, withLists, if (submit) 0L else 450L)
        }
    }
    LaunchedEffect(sources) { state.updateSources(sources) }
    LaunchedEffect(session, withSongs, withLists) {
        if (search.term != state.query.trim() || (state.query.isNotBlank() &&
                (withSongs != (search.status(Songs) != MusicSearchStatus.Idle) ||
                    withLists != (search.status(Playlists) != MusicSearchStatus.Idle)))) {
            search.request(state.query, withSongs, withLists)
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = pad)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (onBack != null) IconButton({
                focus.clearFocus()
                if (comparing) state.compare(false) else onBack()
            }) {
                Icon(Icons.Filled.ChevronLeft, if (comparing) "结束对照" else "返回推荐歌单", tint = colors.text)
            }
            Text("搜索", Modifier.semantics { heading() }, color = colors.text,
                style = MusicType.page)
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                DiscoverSourcePicker(sources, session, { focus.clearFocus(); onSource(it) }, ::manageSources)
            }
        }
        if (source == null) {
            EmptyState("暂无音乐音源", actionText = "添加音乐音源", onAction = ::manageSources)
            return@Column
        }
        if (!withSongs && !withLists) {
            if (source.isNas) EmptyState("尚未同步歌曲", actionText = "管理音源与账号", onAction = ::manageSources)
            else EmptyState("当前音源不支持搜索")
            return@Column
        }
        val hint = when {
            !withSongs -> "搜索歌单"
            !withLists -> "歌曲或歌手"
            else -> "歌曲、歌手或歌单"
        }
        M3Field(state.query, hint, { change(it, false) }) { change(state.query, true) }
        if (term.isEmpty()) {
            LazyColumn(Modifier.weight(1f), state = listState, contentPadding = PaddingValues(top = 14.dp, bottom = bottom)) {
                item {
                    SearchHistorySection(history.entries, "music", { change(it, true) }, history::remove,
                        history::clear, chipColor = colors.surface, headingStyle = MusicType.section, chipHeight = 48.dp)
                }
            }
            return@Column
        }
        if (term != search.term) return@Column
        val reference = state.reference?.takeIf { it.source in sources }
        M3Tabs(group, search, withSongs, withLists, comparing,
            onSelect = { state.preferred = it }, onCompare = { state.compare(!comparing) })
        if (comparing) {
            Row(Modifier.fillMaxWidth().padding(top = 7.dp).background(colors.selectionFill, RoundedCornerShape(12.dp))
                .heightIn(min = 48.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (reference == null) Text("选择参照歌曲", style = IdjType.action, color = colors.accent)
                else {
                    Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
                        Text(reference.label, color = colors.accent, style = MusicType.row, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("参照 · ${reference.source.name}", color = colors.secondary,
                            style = IdjType.meta, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton({ state.compare(true) }) { Icon(Icons.Filled.Close, "重新选择参照", tint = colors.secondary) }
                }
            }
        }
        val count = if (group == Songs) search.results.size else search.playlists.size
        val other = if (group == Songs) Playlists else Songs
        val otherCount = if (other == Songs) search.results.size else search.playlists.size
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (search.status(group)) {
                MusicSearchStatus.Idle, MusicSearchStatus.Loading -> Column {
                    GlassLoadingBar(Modifier.padding(top = 12.dp))
                    Text("正在搜索${group.label}…", Modifier.padding(vertical = 12.dp), style = IdjType.action, color = colors.secondary)
                }
                MusicSearchStatus.Failed -> EmptyState("${group.label}搜索失败", note = source.name,
                    actionText = "重试${group.label}") { search.retry(group) }
                MusicSearchStatus.Ready -> if (count == 0) {
                    EmptyState("未找到相关${group.label}",
                        actionText = if (otherCount > 0) "查看 $otherCount 条${other.label}结果" else null) { state.preferred = other }
                } else key(source, term, group) {
                    M3Results(listState, bottom, source, group, search, state, reference, onPlaylist)
                }
            }
        }
    }
}

@Composable
private fun M3Field(query: String, hint: String, change: (String) -> Unit, submit: () -> Unit) {
    val colors = IdjThemeColors
    val shape = CircleShape
    val requester = remember { FocusRequester() }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp).background(colors.surface, shape)
        .border(1.dp, colors.hairline, shape).padding(start = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Search, null, Modifier.size(21.dp), tint = colors.accent)
        BasicTextField(query, change, Modifier.weight(1f).padding(start = 9.dp).focusRequester(requester),
            textStyle = IdjType.body.copy(color = colors.text, fontSize = 16.sp), singleLine = true,
            cursorBrush = SolidColor(colors.accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }), decorationBox = { field ->
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) Text(hint, style = IdjType.action, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
            })
        if (query.isNotEmpty()) IconButton({ change(""); requester.requestFocus() }) {
            Icon(Icons.Filled.Cancel, "清空关键词", Modifier.size(19.dp), tint = colors.tertiary)
        }
        Box(Modifier.width(1.dp).height(20.dp).background(colors.hairline))
        TextButton(submit, enabled = query.isNotBlank()) {
            Text("搜索", style = IdjType.action, color = if (query.isBlank()) colors.tertiary else colors.accent)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun M3Tabs(
    active: MusicSearchGroup, search: MusicSearchController, withSongs: Boolean, withLists: Boolean,
    comparing: Boolean, onSelect: (MusicSearchGroup) -> Unit, onCompare: () -> Unit,
) {
    val colors = IdjThemeColors
    FlowRow(Modifier.fillMaxWidth()) {
        for (group in MusicSearchGroup.entries) {
            if (group == Songs && !withSongs || group == Playlists && !withLists) continue
            val current = active == group
            val count = when (search.status(group)) {
                MusicSearchStatus.Failed -> "!"
                MusicSearchStatus.Ready -> (if (group == Songs) search.results.size else search.playlists.size).toString()
                else -> "…"
            }
            Box(Modifier.padding(end = 14.dp).sizeIn(minWidth = 48.dp, minHeight = 50.dp).semantics { selected = current }
                .pressClick { onSelect(group) }, contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(group.label, style = MusicType.row, color = if (current) colors.text else colors.secondary,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Medium)
                    Text(count, style = IdjType.meta, color = if (count == "!") colors.danger else colors.secondary)
                }
                if (current) Box(Modifier.align(Alignment.BottomCenter).width(24.dp).height(3.dp).background(colors.accent, CircleShape))
            }
        }
        Spacer(Modifier.weight(1f))
        if (active == Songs && (search.results.isNotEmpty() || comparing)) {
            Row(Modifier.heightIn(min = 50.dp).pressClick(onClick = onCompare), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Icons.Filled.Compare, null, Modifier.size(18.dp), tint = colors.accent)
                Text(if (comparing) "结束对照" else "版本对照", style = IdjType.action, color = colors.accent)
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
}

@Composable
private fun M3Results(
    listState: LazyListState, bottom: Dp, source: MusicCatalogSource, group: MusicSearchGroup,
    search: MusicSearchController, state: MusicM3SearchState, reference: MusicM3Recording?,
    onPlaylist: (MusicPlaylist) -> Unit,
) {
    val mark = remember { state.position(source, group) }
    val tracks = search.results
    val records = remember(tracks, source) { tracks.map { MusicM3Recording(it, source) } }
    val editions = remember(records, search.term) { records.filter { it.title.equals(search.term, ignoreCase = true) } }
    var info by remember { mutableStateOf<MusicM3Recording?>(null) }
    var second by remember { mutableStateOf<MusicM3Recording?>(null) }
    var menu by remember { mutableStateOf<MusicTrack?>(null) }
    var browsing by remember { mutableStateOf(false) }
    DisposableEffect(mark, listState) {
        listState.requestScrollToItem(mark.index, mark.offset)
        onDispose {
            mark.index = listState.firstVisibleItemIndex
            mark.offset = listState.firstVisibleItemScrollOffset
        }
    }
    fun select(record: MusicM3Recording) {
        when {
            !state.comparing -> playM3Recording(record, tracks)
            reference == null -> state.compare(true, record)
            reference.matches(record) -> state.compare(true)
            else -> second = record
        }
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom)) {
        if (group == Playlists) {
            items(search.playlists, key = { "list:${it.id}" }) { playlist ->
                val id = "list:${playlist.id}"
                val requester = remember { FocusRequester() }
                LaunchedEffect(id) {
                    if (mark.focus == id) {
                        mark.focus = null
                        requester.requestFocus()
                    }
                }
                M3PlaylistRow(playlist, source.name, Modifier.focusRequester(requester)) {
                    mark.focus = id
                    onPlaylist(playlist)
                }
            }
        } else {
            if (editions.size > 1) item("folio") { M3Folio(editions) { browsing = true } }
            items(records, key = { "song:${it.track.id}" }) { record ->
                M3SongRow(record, state.comparing, reference?.matches(record) == true,
                    onSelect = { select(record) }, onInfo = { info = record }, onMenu = { menu = record.track })
            }
        }
    }
    if (browsing && editions.size > 1) M3FlipSheet(editions, mark, tracks, reference, onDismiss = { browsing = false }) {
        browsing = false
        if (reference == null) state.compare(true, it) else second = it
    }
    info?.let { record ->
        M3RecordingInfo(record, tracks, onDismiss = { info = null }, onMenu = { info = null; menu = record.track }) {
            info = null
            state.compare(true, record)
        }
    }
    second?.let { other ->
        if (reference != null) M3CompareSheet(reference, other) { second = null }
    }
    menu?.let { TrackMenu(it, tracks) { menu = null } }
}
