package com.iduanju.jiebudiao.music

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.*
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.ensureActive
import kotlin.math.abs

@Composable
internal fun DiscoverTab(
    listState: LazyListState, pad: Dp, bottom: Dp, masthead: @Composable () -> Unit,
    session: MusicCatalogSession, isCurrent: () -> Boolean, onOpenCharts: () -> Unit, onOpenDaily: () -> Unit,
    onOpenPlaylist: (MusicPlaylist) -> Unit, onOpenChart: (MusicChart) -> Unit,
) {
    val source = session.source
    val go = LocalNavigate.current
    val player = IdjApp.instance.musicPlayer
    val store = IdjApp.instance.musicStore
    val charts = session.charts
    val hot = charts.firstOrNull { it.name.contains("热歌") || it.name.contains("热榜") || it.name.contains("热门") }
    val chart = hot ?: charts.firstOrNull()
    val daily = session.daily?.takeIf { it.tracks.isNotEmpty() }
    val radar = session.fm?.takeIf { it.tracks.isNotEmpty() }
    val local = if (source?.isNas == true) store.nasTracks else emptyList()
    val quick = daily != null || radar != null || local.isNotEmpty()
    val sheets = session.recommendations?.playlists.orEmpty()
    val moods = source?.supportsSearch == true
    val owner = LocalLifecycleOwner.current
    val request = player.playRequestId
    val currentId = player.currentTrack?.id
    val playing = player.isPlaying
    var mood by remember(session, request, currentId, player.showFullPlayer, playing, isCurrent()) { mutableStateOf<MusicMood?>(null) }
    LaunchedEffect(mood) {
        val selected = mood ?: return@LaunchedEffect
        val tracks = runCatching { source?.search(selected.keyword).orEmpty() }.getOrDefault(emptyList())
        ensureActive()
        if (mood != selected) return@LaunchedEffect
        mood = null
        if (!isCurrent() || store.catalogId != source?.id || request != player.playRequestId || currentId != player.currentTrack?.id || playing != player.isPlaying ||
            player.showFullPlayer || !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        val queue = moodQueue(tracks)
        if (queue.isEmpty()) GlassToast.show("当前音源暂未找到这个场景的歌曲")
        else player.play(queue.first(), queue)
    }
    val scale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = pad)) {
        val width = maxWidth
        val wide = width >= 480.dp && scale < 1.6f
        val beside = width >= 740.dp && quick && sheets.isNotEmpty() && scale < 1.5f
        val playlists: @Composable () -> Unit = {
            BatchShelf("推荐歌单", sheets, 4, { it.id }) { sheet ->
                PlaylistCover(sheet, (width * .42f).coerceIn(128.dp, 192.dp), onOpenPlaylist)
            }
        }
        GlassPullToRefresh(session.refreshing, { session.refreshIfNeeded(force = true) }, Modifier.fillMaxSize()) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom)) {
                item("masthead") { masthead() }
                items(session.failures.toList(), key = { "retry:${it.name}" }) { section ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${section.label}加载失败", Modifier.weight(1f), style = IdjType.action, color = IdjThemeColors.secondary)
                        TextButton(enabled = !session.loading, onClick = { session.refreshIfNeeded(retry = section) }) { Text("重试") }
                    }
                }
                if (session.loading && !session.refreshing && !quick && chart == null && sheets.isEmpty()) {
                    item("loading") { GlassLoadingBar(Modifier.padding(top = 16.dp)) }
                }
                if (source == null) item("install") {
                    EmptyState("添加音乐音源", note = "安装音乐插件，或在音乐设置中连接个人 NAS", actionText = "管理插件") { go("plugins") }
                }
                if (quick) item("quick") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally)) {
                        Column(Modifier.width(minOf(width, 416.dp))) {
                            var radio by rememberSaveable { mutableStateOf(false) }
                            val useRadio = radar != null && (daily == null || radio)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                LazyRow(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                    if (local.isNotEmpty()) item { Text("本地唱片", Modifier.padding(vertical = 12.dp), style = IdjType.navigationTitle, color = IdjThemeColors.text) }
                                    if (daily != null) item { EditionTab(daily.origin.title, !useRadio) { radio = false } }
                                    if (radar != null) item { EditionTab(if (radar.isPersonalized) "私人雷达" else "听歌雷达", useRadio) { radio = true } }
                                }
                                if (daily != null && !useRadio) IconButton(onClick = onOpenDaily) {
                                    Icon(Icons.AutoMirrored.Filled.QueueMusic, "查看完整列表", tint = IdjThemeColors.accent)
                                }
                            }
                            val tracks = if (useRadio) radar.tracks else daily?.tracks ?: local
                            key(useRadio) { RecordBook(source, tracks) }
                        }
                        if (beside) Box(Modifier.weight(1f)) { playlists() }
                    }
                }
                if (sheets.isNotEmpty() && !beside) item("playlists") { playlists() }
                if (moods) item("moods") {
                    BatchShelf("心情频道", curatedMusicMoods, 6, { it.id }) { scene ->
                        MoodCard(scene, (width * .30f).coerceIn(96.dp, 136.dp), scene == mood) { mood = scene }
                    }
                }
                if (source?.isNas == true) {
                    val tracks = store.nasTracks
                    if (tracks.isEmpty()) item("sync") {
                        EmptyState("尚未同步歌曲", actionText = "前往 NAS 设置") { go(MusicSourcePage.NAS.route) }
                    } else {
                        item("nas") { EditorialSectionHeader("个人 NAS · ${tracks.size} 首") }
                        items(tracks.size) { index -> TrackRowItem(index + 1, tracks[index], tracks) }
                    }
                } else if (source != null && !session.loading && session.failures.isEmpty() && !quick && sheets.isEmpty() && chart == null && !moods) {
                    item("empty") { EmptyState("当前音源暂无发现内容", actionText = "刷新") { session.refreshIfNeeded(true) } }
                }
                if (chart != null) item("songs") {
                    Column {
                        EditorialSectionHeader(if (hot != null) "热门歌曲" else chart.name) { onOpenChart(chart) }
                        val columns = if (wide) 2 else 1
                        chart.tracks.take(5 * columns).chunked(columns).forEachIndexed { row, tracks ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                tracks.forEachIndexed { column, track ->
                                    Box(Modifier.weight(1f)) { TrackRowItem(row * columns + column + 1, track, chart.tracks, style = TrackStyle.Ranking) }
                                }
                                if (tracks.size < columns) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                if (charts.size > 1) item("charts") {
                    val columns = when {
                        width < 312.dp || scale >= 1.6f -> 2
                        width < 552.dp -> 3
                        width < 900.dp -> 4
                        else -> 6
                    }
                    Column {
                        EditorialSectionHeader("精品榜单", onMore = onOpenCharts)
                        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            charts.take(columns * 2).chunked(columns).forEach { group ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    group.forEach { entry ->
                                        Column(Modifier.weight(1f).pressClick { onOpenChart(entry) }) {
                                            YMCoverImage(entry.coverURLs.firstOrNull().orEmpty(), Modifier.fillMaxWidth().aspectRatio(1f))
                                            Text(entry.name, Modifier.padding(top = 7.dp), style = IdjType.workTitle.copy(fontSize = 15.sp, lineHeight = 21.sp),
                                                color = IdjThemeColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditionTab(title: String, selected: Boolean, onClick: () -> Unit) {
    val colors = IdjThemeColors
    Text(title, Modifier.pressClick(onClick = onClick).padding(end = 16.dp, top = 12.dp, bottom = 12.dp),
        style = if (selected) IdjType.navigationTitle else IdjType.body,
        color = if (selected) colors.text else colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun RecordSleeve(track: MusicTrack, size: Dp, playing: Boolean, modifier: Modifier = Modifier) {
    RecordSleeve(track.coverURL, track.album.ifBlank { track.title }, size, playing, modifier)
}

@Composable
internal fun RecordSleeve(cover: String, label: String, size: Dp, playing: Boolean, modifier: Modifier = Modifier, showTitle: Boolean = false) {
    val colors = IdjThemeColors
    val reduced = LocalReduceMotion.current
    val reveal = animateFloatAsState(if (playing && !reduced) 1f else 0f, tween(380, easing = Motion.ContinuityEase), label = "recordReveal")
    Box(modifier.width(size).height(size * .76f), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.align(Alignment.CenterEnd).graphicsLayer { translationX = -this.size.width * .06f * (1f - reveal.value) }) {
            YMVinylTurntable(cover, playing, size * .73f)
        }
        Box(Modifier.size(size * .76f).shadow(5.dp, RoundedCornerShape(9.dp)).clip(RoundedCornerShape(9.dp)).background(colors.surface)) {
            if (cover.isNotBlank()) {
                YMCoverImage(cover, Modifier.fillMaxSize(), corner = 0.dp)
                if (showTitle) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Transparent, Color.Black.copy(.72f))))) {
                    Text(label, Modifier.align(Alignment.BottomStart).padding(18.dp), style = IdjType.heroTitle,
                        color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            else {
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(colors.selectionFill, colors.surface))))
                Text(label, Modifier.align(Alignment.BottomStart).padding(20.dp),
                    style = IdjType.heroTitle, color = colors.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.fillMaxHeight().width(12.dp).background(Brush.horizontalGradient(listOf(
                Color.Black.copy(.22f), Color.White.copy(.12f), Color.Transparent))))
        }
    }
}

@Composable
private fun RecordBook(source: MusicCatalogSource?, tracks: List<MusicTrack>) {
    val player = IdjApp.instance.musicPlayer
    val store = IdjApp.instance.musicStore
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    val reduced = LocalReduceMotion.current
    val currentId = player.currentTrack?.id?.takeIf { player.hasActiveSession }
    val activePage = remember(tracks, currentId) {
        if (currentId == null) -1 else tracks.indexOfFirst { it.id == currentId }
    }
    val pager = rememberPagerState(initialPage = activePage.coerceAtLeast(0)) { tracks.size }
    LaunchedEffect(currentId, activePage) {
        if (activePage < 0 || pager.currentPage == activePage || pager.isScrollInProgress) return@LaunchedEffect
        if (reduced) pager.scrollToPage(activePage) else pager.animateScrollToPage(activePage)
    }
    val index = pager.currentPage.coerceIn(tracks.indices)
    val track = tracks[index]
    val favorite = store.isFavorite(track)
    val matches = currentId == track.id
    val playing = matches && player.isPlaying
    val loading = player.currentTrack?.id == track.id && player.isLoading
    val canOpenAlbum = track.album.isNotBlank() && source != null &&
        (source.supportsSearch || IdjApp.instance.plugins.hasCapability(source.id, "album"))
    fun play() {
        if (matches) player.togglePlayPause() else player.play(track, tracks)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth
        HorizontalPager(pager, pageSpacing = 8.dp) { page ->
            val entry = tracks[page]
            RecordSleeve(entry, width * .94f, page == index && playing, Modifier.padding(vertical = 8.dp)
                .graphicsLayer {
                    val offset = (pager.currentPage - page + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                    if (!reduced) {
                        rotationY = offset * 24f
                        cameraDistance = 14f * density
                        scaleX = 1f - abs(offset) * .08f
                        scaleY = scaleX
                    }
                    alpha = 1f - abs(offset) * .45f
                }.pressClick(enabled = page == index && !loading, label = if (playing) "暂停" else "播放", onClick = ::play))
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(track.title, style = IdjType.sectionTitle, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, style = IdjType.action, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { store.toggleFavorite(track) }) {
            Icon(if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (favorite) "取消喜欢" else "喜欢",
                tint = if (favorite) colors.favorite else colors.secondary)
        }
        Box(Modifier.size(48.dp).pressClick(.92f, enabled = !loading, label = if (playing) "暂停" else "播放", onClick = ::play)
            .background(colors.accent, CircleShape), contentAlignment = Alignment.Center) {
            if (loading) GlassSpinner(size = 20.dp, color = colors.onAccent)
            else if (playing) Equalizer() else Icon(Icons.Filled.PlayArrow, null, Modifier.size(26.dp), tint = colors.onAccent)
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${index + 1} / ${tracks.size}", style = IdjType.meta.copy(fontFeatureSettings = "tnum"), color = colors.secondary)
        if (track.album.isNotBlank()) {
            Spacer(Modifier.width(12.dp))
            Row(Modifier.weight(1f).pressClick(enabled = canOpenAlbum) {
                go(MusicRoutes.album(track.album, track.albumId, track.primaryArtistName, track.catalogId, track.coverURL))
            }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(track.album, Modifier.weight(1f, fill = false), style = IdjType.meta,
                    color = if (canOpenAlbum) colors.accent else colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (canOpenAlbum) Icon(Icons.Filled.ChevronRight, "查看专辑", Modifier.size(16.dp), tint = colors.accent)
            }
        }
    }
    Hairline()
}

@Composable
private fun Equalizer() {
    if (LocalReduceMotion.current) {
        Icon(Icons.Filled.Pause, null, Modifier.size(20.dp), tint = IdjThemeColors.onAccent)
        return
    }
    val animation = rememberInfiniteTransition(label = "listening")
    Row(Modifier.size(20.dp), horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        listOf(330, 490, 270).forEach { duration ->
            val level by animation.animateFloat(4f, 14f, infiniteRepeatable(tween(duration), RepeatMode.Reverse), label = "level")
            Spacer(Modifier.size(2.dp, level.dp).background(IdjThemeColors.onAccent, CircleShape))
        }
    }
}

@Composable
private fun <Entry> BatchShelf(title: String, entries: List<Entry>, count: Int,
    id: (Entry) -> String, cell: @Composable (Entry) -> Unit) {
    var start by rememberSaveable(entries.map(id)) { mutableIntStateOf(0) }
    val next: (() -> Unit)? = if (entries.size <= count) null else ({
        start = if (start + count < entries.size) start + count else 0
    })
    Column {
        EditorialSectionHeader(title, action = "换一批", onMore = next)
        val reduced = LocalReduceMotion.current
        AnimatedContent(start, transitionSpec = {
            Motion.tabEnter(1, reduced) togetherWith Motion.tabExit(1, reduced)
        }, label = "shelfBatch") { offset ->
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(entries.drop(if (offset in entries.indices) offset else 0).take(count), key = id) { cell(it) }
            }
        }
    }
}

@Composable
private fun MoodCard(scene: MusicMood, width: Dp, loading: Boolean, onClick: () -> Unit) {
    val colors = IdjThemeColors
    val icon = when (scene.id) {
        "focus" -> Icons.Filled.Headphones
        "emo", "sleep" -> Icons.Filled.Bedtime
        "drive" -> Icons.Filled.DirectionsCar
        "heal", "chinese" -> Icons.Filled.Spa
        "sport" -> Icons.AutoMirrored.Filled.DirectionsRun
        "nostalgic" -> Icons.Filled.Album
        "rain" -> Icons.Filled.WaterDrop
        "electronic" -> Icons.Filled.GraphicEq
        "happy" -> Icons.Filled.WbSunny
        "ktv" -> Icons.Filled.Mic
        else -> Icons.Filled.Coffee
    }
    val brush = Brush.linearGradient(scene.colors.map { lerp(Color(it), colors.mediaBase, .35f) })
    Column(Modifier.width(width).heightIn(min = width).pressClick(onClick = onClick).clip(RoundedCornerShape(10.dp)).background(brush),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        if (loading) GlassSpinner(size = 26.dp, color = colors.mediaInk)
        else Icon(icon, null, Modifier.size(26.dp), tint = colors.mediaInk)
        Text(scene.title, style = IdjType.workTitle.copy(lineHeight = 22.sp), color = colors.mediaInk,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
