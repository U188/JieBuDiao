package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.data.SearchHistoryStore
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.launch

@Composable
internal fun MusicSearchTab(
    listState: LazyListState, pad: Dp, bottom: Dp, masthead: @Composable () -> Unit,
    session: MusicCatalogSession, history: SearchHistoryStore, onPlaylist: (MusicPlaylist) -> Unit,
) {
    val go = LocalNavigate.current
    val focus = LocalFocusManager.current
    val source = session.source
    val search = session.search
    val tracks = search.results
    val sheets = search.playlists
    fun submit(query: String) {
        val term = query.trim()
        if (term.isEmpty()) return
        focus.clearFocus()
        session.query = term
        history.add(term)
        listState.requestScrollToItem(0)
        search.submit(term)
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = pad, end = pad, bottom = bottom)) {
        item("masthead") { masthead() }
        if (source == null) {
            item("install") { EmptyState("暂无音乐音源", actionText = "添加音乐音源") { go("plugins") } }
            return@LazyColumn
        }
        if (!source.searchable) {
            item("unsupported") {
                if (source.isNas) EmptyState("尚未同步歌曲", actionText = "前往 NAS 设置") { go(MusicSourcePage.NAS.route) }
                else EmptyState("当前音源不支持搜索", note = "切换音源后再试")
            }
            return@LazyColumn
        }
        item("query") {
            val hint = when {
                !source.supportsSearch -> "搜索歌单"
                source.supportsPlaylistSearch -> "搜索歌曲、歌手或歌单"
                else -> "搜索歌曲或歌手"
            }
            GlassSearchField(session.query, { session.query = it; search.clear() },
                Modifier.fillMaxWidth().padding(top = 16.dp), placeholder = hint,
                onSearch = { submit(session.query) })
        }
        if (session.query.isBlank()) item("history") {
            SearchHistorySection(history.entries, "music", ::submit, history::remove, history::clear,
                Modifier.padding(top = 16.dp), chipColor = IdjThemeColors.surface)
        }
        if (search.searching) item("progress") { GlassLoadingBar(Modifier.padding(top = 12.dp)) }
        search.error?.let { message ->
            item("message") {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(message, Modifier.weight(1f), style = IdjType.meta, color = IdjThemeColors.secondary)
                    TextButton(onClick = { submit(session.query) }) { Text("重试") }
                }
            }
        }
        if (sheets.isNotEmpty()) item("sheets") {
            Column {
                EditorialSectionHeader("歌单 · ${sheets.size}")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(sheets, key = { it.id }) { PlaylistCover(it, 112.dp, onPlaylist, compact = true) }
                }
            }
        }
        if (tracks.isNotEmpty()) {
            item("tracks") { EditorialSectionHeader("歌曲 · ${tracks.size}") }
            itemsIndexed(tracks, key = { _, track -> track.id }) { index, track -> TrackRowItem(index + 1, track, tracks) }
        }
    }
}

@Composable
internal fun PlaylistCover(playlist: MusicPlaylist, width: Dp, onOpen: (MusicPlaylist) -> Unit, compact: Boolean = false) {
    Column(Modifier.width(width).pressClick { onOpen(playlist) }) {
        Box {
            YMCoverImage(playlist.displayCoverURL, Modifier.fillMaxWidth().aspectRatio(1f), corner = 14.dp)
            if (playlist.displayTrackCount > 0) {
                Text("${playlist.displayTrackCount} 首", Modifier.align(Alignment.BottomStart).padding(7.dp)
                    .background(IdjThemeColors.mediaBase.copy(alpha = .68f), CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
                    style = IdjType.meta, color = IdjThemeColors.mediaInk, maxLines = 1)
            }
        }
        Text(playlist.name, Modifier.padding(top = 7.dp), style = if (compact) IdjType.action else IdjType.workTitle.copy(fontSize = 16.sp, lineHeight = 22.sp),
            color = IdjThemeColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val detail = playlist.subtitle.ifBlank { playlist.playCountText.orEmpty() }
        if (!compact && detail.isNotBlank()) Text(detail, style = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 18.sp), color = IdjThemeColors.secondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ChartsTab(
    session: MusicCatalogSession, onRefresh: () -> Unit, onOpenChart: (MusicChart) -> Unit, onOpenPlugins: () -> Unit,
) {
    val colors = IdjThemeColors
    val charts = session.charts
    if (session.source == null) {
        EmptyState("音源已停用或移除", actionText = "管理插件", onAction = onOpenPlugins)
        return
    }
    GlassPullToRefresh(session.refreshing, onRefresh, Modifier.fillMaxSize()) {
        DetailList {
            item("header") {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${charts.size} 个榜单", Modifier.weight(1f), color = colors.secondary, style = IdjType.action)
                    if (session.loading) GlassSpinner(size = 20.dp)
                    else TextButton(onRefresh) {
                        Icon(Icons.Filled.Refresh, null, Modifier.size(17.dp))
                        Text("刷新", Modifier.padding(start = 4.dp), style = IdjType.action)
                    }
                }
                if (!session.loading && (charts.isEmpty() || CatalogSection.Charts in session.failures)) {
                    EmptyState(if (CatalogSection.Charts in session.failures) "榜单加载失败" else "当前音源暂无榜单",
                        actionText = "重试", onAction = onRefresh)
                }
            }
            items(charts, key = { it.id }) { chart ->
                var cloned by rememberSaveable(chart.tracks) { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().heightIn(min = 126.dp).pressClick(.985f) { onOpenChart(chart) }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    YMCoverImage(chart.coverURLs.firstOrNull().orEmpty(), Modifier.size(88.dp), corner = 13.dp)
                    Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(chart.name, style = IdjType.navigationTitle.copy(fontSize = 17.sp), color = colors.text,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        chart.tracks.take(3).forEachIndexed { index, track ->
                            Row {
                                Text("${index + 1}", Modifier.width(18.dp), color = colors.accent, style = IdjType.meta.copy(fontWeight = FontWeight.Bold))
                                Text("${track.title} · ${track.artist}", style = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 18.sp),
                                    color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    IconButton(onClick = {
                        if (!cloned) cloneMusicList(chart.name, chart.tracks) else GlassToast.show("已保存到本机歌单")
                        cloned = true
                    }) {
                        Icon(if (cloned) Icons.Filled.Check else Icons.Filled.Add, if (cloned) "已存歌单" else "克隆歌单", tint = colors.accent)
                    }
                }
                Hairline()
            }
        }
    }
}

@Composable
internal fun LibraryTab(
    listState: LazyListState, pad: Dp, bottom: Dp, masthead: @Composable () -> Unit,
    segment: Int, onSegment: (Int) -> Unit, onDiscover: () -> Unit,
) {
    val store = IdjApp.instance.musicStore
    val player = IdjApp.instance.musicPlayer
    val go = LocalNavigate.current
    val scope = rememberCoroutineScope()
    val segments = listOf("喜欢", "歌单", "最近", "NAS")
    var creating by remember { mutableStateOf(false) }
    var addingNas by remember { mutableStateOf(false) }
    var syncingNas by remember { mutableStateOf(false) }
    fun syncNas(configs: List<MusicNASConfig>) {
        scope.launch {
            syncingNas = true
            var count = 0
            for (config in configs) {
                val songs = MusicProviderHub.fetchNASTracks(config)
                if (songs.isNotEmpty() && config in store.nasConfigs) {
                    store.updateNASTracks(songs, config.id)
                    count += songs.size
                }
            }
            syncingNas = false
            GlassToast.show(if (count > 0) "已同步 $count 首" else "未获取到歌曲，请检查 NAS 设置")
        }
    }
    val tracks = when (segment) {
        0 -> store.favorites
        2 -> store.recents
        3 -> store.nasTracks
        else -> emptyList()
    }
    val first = store.favorites.firstOrNull() ?: store.recents.firstOrNull()
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = pad, end = pad, bottom = bottom)) {
        item("masthead") { masthead() }
        item("archive") {
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp).clip(RoundedCornerShape(20.dp))
                .pressClick(.98f) { go("music/archive") }.background(IdjThemeColors.surface).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                YMVinylTurntable(first?.coverURL.orEmpty(), false, size = 64.dp)
                Column(Modifier.weight(1f)) {
                    Text("典藏唱片架", style = IdjType.navigationTitle, color = IdjThemeColors.text)
                    Text(if (first == null) "收藏第一首喜欢的歌" else "喜欢 ${store.favorites.size} 首 · 最近 ${store.recents.size} 首",
                        Modifier.padding(top = 4.dp), style = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 18.sp), color = IdjThemeColors.secondary)
                }
                Icon(Icons.Filled.ChevronRight, null, tint = IdjThemeColors.secondary)
            }
        }
        item("sections") { CategoryStrip(segments.indices.toList(), segment, { segments[it] }, onSegment) }
        if (segment == 1) {
            item("local") { EditorialSectionHeader("本机歌单 · ${store.playlists.size}", action = "新建") { creating = true } }
            items(store.playlists, key = { it.id }) { PlaylistRow(it, "本机") }
            item("cloud") {
                val loggedIn = store.hasAnyLoggedInSource
                val syncing = store.syncingCloudPlaylists
                EditorialSectionHeader("云端歌单 · ${store.cloudPlaylists.size}",
                    action = if (loggedIn) "立即同步" else "登录同步", onMore = if (syncing) null else ({
                        if (!loggedIn) go(MusicSourcePage.Accounts.route) else scope.launch {
                            val count = store.syncCloudPlaylists()
                            GlassToast.show(if (count > 0) "已同步 $count 个云端歌单" else "未获取到云端歌单")
                        }
                    }))
                if (syncing) GlassLoadingBar()
            }
            items(store.cloudPlaylists, key = { it.id }) { sheet ->
                val label = sheet.pluginId?.let { IdjApp.instance.plugins.manifest(it)?.name ?: it } ?: sheet.source?.label.orEmpty()
                PlaylistRow(sheet, label)
            }
        } else {
            if (segment == 3) item("nas") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("已同步 ${tracks.size} 首", Modifier.weight(1f), color = IdjThemeColors.secondary, style = IdjType.meta)
                    if (store.nasConfigs.isEmpty()) TextButton({ addingNas = true }) { Text("添加 NAS") }
                    else TextButton({ syncNas(store.nasConfigs) }, enabled = !syncingNas) { Text(if (syncingNas) "同步中…" else "立即同步") }
                    IconButton({ go(MusicSourcePage.NAS.route) }) { Icon(Icons.Filled.Settings, "NAS 设置", tint = IdjThemeColors.secondary) }
                }
            }
            if (tracks.isNotEmpty()) {
                if (segment != 3) item("all") {
                    Button({ player.play(tracks.first(), tracks) }, Modifier.fillMaxWidth().padding(vertical = 8.dp).heightIn(min = 48.dp)) {
                        Icon(Icons.Filled.PlayArrow, null)
                        Text("全部播放 · ${tracks.size} 首")
                    }
                }
                itemsIndexed(tracks, key = { _, track -> track.id }) { index, track ->
                    TrackRowItem(index + 1, track, tracks, shared = true)
                }
            } else if (segment != 3) item("empty") {
                EmptyState(if (segment == 0) "在播放页点喜欢即可收藏" else "还没有播放记录", actionText = "去发现", onAction = onDiscover)
            }
        }
    }
    if (creating) NewPlaylistDialog { creating = false }
    if (addingNas) MusicAddNASDialog({ addingNas = false }) { config ->
        store.saveNAS(config)
        addingNas = false
        syncNas(listOf(config))
    }
}

@Composable
private fun PlaylistRow(sheet: MusicPlaylist, source: String) {
    val go = LocalNavigate.current
    Row(Modifier.fillMaxWidth().pressClick(.985f) { go(MusicRoutes.playlist(sheet.id)) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        YMCoverImage(sheet.displayCoverURL, Modifier.size(56.dp))
        Column(Modifier.weight(1f)) {
            Text(sheet.name, style = IdjType.workTitle, color = IdjThemeColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val count = if (sheet.isCloud && sheet.displayTrackCount == 0) "" else " · ${sheet.displayTrackCount} 首"
            Text(source + count, style = IdjType.meta, color = IdjThemeColors.secondary)
        }
    }
}

internal enum class TrackStyle { Standard, Ranking, Artist, Album }

@Composable
internal fun TrackRowItem(rank: Int, track: MusicTrack, queue: List<MusicTrack>, shared: Boolean = false, style: TrackStyle = TrackStyle.Standard) {
    val player = IdjApp.instance.musicPlayer
    val colors = IdjThemeColors
    val active = player.hasActiveSession && player.currentTrack?.id == track.id
    val compact = style == TrackStyle.Album
    val highlight by animateColorAsState(if (active) colors.selectionFill else colors.selectionFill.copy(alpha = 0f),
        tween(if (LocalReduceMotion.current) 0 else 200), label = "currentSong")
    var menu by remember(track.id) { mutableStateOf(false) }
    val scale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val duration = maxWidth >= (if (compact) 220.dp else 300.dp) * scale && track.duration > 0
        val sourceWidth = maxWidth * .30f
        Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 56.dp else 68.dp).clip(RoundedCornerShape(12.dp))
            .background(highlight).pressLongClick(scale = .985f,
            onClick = { if (active && player.queue == queue) player.togglePlayPause() else player.play(track, queue) },
            onLongClick = { menu = true }), verticalAlignment = Alignment.CenterVertically) {
            if (active) {
                val playing = player.isPlaying && !player.isLoading
                Icon(if (playing) Icons.Filled.GraphicEq else Icons.Filled.Pause, if (playing) "正在播放" else "当前曲目",
                    Modifier.size(24.dp).padding(2.dp), tint = colors.accent)
            } else if (style == TrackStyle.Ranking && rank <= 3) {
                Text(rank.toString(), Modifier.width(24.dp), style = IdjType.score.copy(fontSize = 17.sp), color = colors.accent)
            } else YMRankBadge(rank)
            if (style == TrackStyle.Ranking) Box(Modifier.size(44.dp).background(colors.mediaBase, CircleShape), contentAlignment = Alignment.Center) {
                YMCoverImage(track.coverURL, Modifier.size(34.dp), isCircle = true)
            } else if (!compact) YMCoverImage(track.coverURL, Modifier.size(44.dp), corner = 8.dp)
            Column(Modifier.weight(1f).padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(track.title, Modifier.weight(1f, fill = false), style = IdjType.workTitle.copy(fontSize = 16.sp, lineHeight = 23.sp),
                        color = if (active) colors.accent else colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (IdjApp.instance.musicStore.isFavorite(track)) Icon(Icons.Filled.Favorite, "已喜欢",
                        Modifier.padding(start = 5.dp).size(13.dp), tint = colors.favorite)
                }
                if (!compact) Row(verticalAlignment = Alignment.CenterVertically) {
                    val subtitle = if (style == TrackStyle.Artist) track.album.ifBlank { track.artist } else track.artist
                    Text(subtitle, Modifier.weight(1f, fill = false), style = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 19.sp), color = colors.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (shared) Text(" · ${track.sourceDisplayLabel}", Modifier.widthIn(max = sourceWidth), style = IdjType.meta, color = colors.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (duration) Text(track.formattedDuration, style = IdjType.meta, color = colors.tertiary)
            Box {
                IconButton({ menu = true }, Modifier.size(48.dp)) { Icon(Icons.Filled.MoreHoriz, "更多操作", tint = colors.secondary) }
                if (menu) TrackMenu(track, queue) { menu = false }
            }
        }
    }
}
