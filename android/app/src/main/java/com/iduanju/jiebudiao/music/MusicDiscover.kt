package com.iduanju.jiebudiao.music

import com.iduanju.jiebudiao.ui.theme.LocalHomeWallpaper
import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.wallGlass
import com.iduanju.jiebudiao.ui.theme.wallGlassColors
import com.iduanju.jiebudiao.ui.theme.wallInk

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import com.iduanju.jiebudiao.ui.theme.homeSkin
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.ensureActive

@Composable
internal fun DiscoverTab(
    listState: LazyListState, bottom: Dp, masthead: @Composable () -> Unit,
    session: MusicCatalogSession, isCurrent: () -> Boolean, onOpenCharts: () -> Unit, onOpenDaily: () -> Unit,
    onOpenPlaylists: () -> Unit, onOpenPlaylist: (MusicPlaylist) -> Unit, onOpenChart: (MusicChart) -> Unit,
) {
    val source = session.source
    val go = LocalNavigate.current
    val player = IdjApp.instance.musicPlayer
    val store = IdjApp.instance.musicStore
    val today by rememberMusicDate()
    LaunchedEffect(session, today) { if (isCurrent()) session.refreshIfNeeded() }
    val charts = session.charts
    val hot = charts.firstOrNull { it.name.contains("热歌") || it.name.contains("热榜") || it.name.contains("热门") }
    val chart = hot ?: charts.firstOrNull()
    val daily = session.daily?.takeIf { session.dailyDate == today }?.tracks.orEmpty()
    val radar = session.fm?.tracks.orEmpty()
    val local = if (source?.isNas == true) store.nasTracks else emptyList()
    val quick = daily.isNotEmpty() || radar.isNotEmpty() || local.isNotEmpty()
    val recommendations = session.recommendations
    val sheets = recommendations.items
    val moods = source != null && !source.isNas && source.supportsSearch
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
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val width = minOf(maxWidth, 540.dp)
        val spread = MusicM1SpreadLayout(width, LocalLayoutMetrics.current.heightDp.dp)
        val pad = spread.shelfGap
        val hasPlaylists = sheets.isNotEmpty() || CatalogSection.Playlists in session.failures
        Column(Modifier.width(width).fillMaxHeight()) {
            GlassPullToRefresh(session.refreshing, { session.refreshIfNeeded(force = true) }, Modifier.fillMaxSize()) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = pad, end = pad, bottom = bottom + 16.dp)) {
                    item("masthead") { masthead() }
                    if (session.refreshing && (quick || chart != null || sheets.isNotEmpty())) item("refresh") {
                        Text("正在刷新", Modifier.fillMaxWidth().background(IdjThemeColors.selectionFill).padding(7.dp),
                            style = IdjType.meta, color = IdjThemeColors.accent, textAlign = TextAlign.Center)
                    }
                    if (source == null) item("install") {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            EmptyState("添加音乐音源", note = "安装音乐插件，或连接个人 NAS", actionText = "管理插件") { go("plugins") }
                            TextButton({ go(MusicRoutes.NAS) }) { WallCaption("连接个人 NAS", color = Color.Unspecified, role = WallRole.Action) }
                        }
                    }
                    val loading = session.loading && !quick && chart == null && sheets.isEmpty()
                    if (loading) {
                        item("loading") { MusicM1SpreadLoading(spread) }
                    }
                    if (quick && source != null) item("cover") {
                        DiscoverCover(source, daily, radar, local, spread, today, onOpenDaily)
                    }
                    items(session.failures.filterNot { it == CatalogSection.Playlists }, key = { "retry:${it.name}" }) { section ->
                        RetrySection(session, section)
                    }
                    if (hasPlaylists) item("playlists") {
                        if (quick) Spacer(Modifier.height(spread.sectionGap))
                        if (sheets.isNotEmpty()) {
                            ShelfHeading("推荐歌单", onOpen = onOpenPlaylists,
                                note = if (recommendations.loading) "加载中…" else null,
                                shuffle = if (!recommendations.loading && recommendations.hasMore) {
                                    { session.nextPlaylists(replace = true) }
                                } else null)
                            MusicM1SpreadPlaylists(sheets.take(3), spread, onOpenPlaylist)
                        } else ShelfHeading("推荐歌单")
                        if (CatalogSection.Playlists in session.failures) RetrySection(session, CatalogSection.Playlists)
                    }
                    if (moods && !loading) item("moods") {
                        if (hasPlaylists || quick) Spacer(Modifier.height(spread.sectionGap))
                        BatchShelf("心情频道", curatedMusicMoods, 6) { batch ->
                            val columns = if (width < 320.dp || scale > 1.15f) 3 else 6
                            batch.chunked(columns).forEachIndexed { rowIndex, row ->
                                if (rowIndex > 0) Spacer(Modifier.height(20.dp))
                                Row(Modifier.fillMaxWidth()) {
                                    row.forEachIndexed { index, scene ->
                                        MoodButton(scene, index, scene == mood, spread.narrow, Modifier.weight(1f)) { mood = scene }
                                    }
                                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                    if (source?.isNas == true) {
                        if (local.isEmpty()) item("sync") {
                            EmptyState("尚未同步歌曲", actionText = "前往 NAS 设置") { go(MusicRoutes.NAS) }
                        } else {
                            item("nas") {
                                Spacer(Modifier.height(spread.sectionGap))
                                ShelfHeading("个人 NAS", note = "${local.size} 首")
                            }
                            items(local.size) { index -> DiscoverSong(local, index, local.size, spread.narrow) }
                        }
                    } else if (source != null && !session.loading && session.failures.isEmpty() && !quick && sheets.isEmpty() && chart == null && !moods) {
                        item("empty") { EmptyState("当前音源暂无发现内容", actionText = "刷新") { session.refreshIfNeeded(true) } }
                    }
                    if (chart != null) {
                        val count = minOf(5, chart.tracks.size)
                        item("songs") {
                            if (quick || hasPlaylists || moods) Spacer(Modifier.height(spread.sectionGap))
                            ShelfHeading(if (hot != null) "热门歌曲" else chart.name, action = "完整榜单", onOpen = { onOpenChart(chart) })
                        }
                        items(count, key = { "hot:$it" }) { index -> DiscoverSong(chart.tracks, index, count, spread.narrow) }
                    }
                    if (charts.size > 1 || session.hasMoreCharts) item("charts") {
                        Spacer(Modifier.height(spread.sectionGap))
                        ShelfHeading("精品榜单", action = "全部榜单", onOpen = onOpenCharts)
                        val tileWidth = (width - pad * 2 - spread.shelfGap * 2) / 3
                        LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spread.shelfGap)) {
                            itemsIndexed(charts, key = { _, chart -> chart.id }) { index, entry ->
                                ChartLink(entry, index, Modifier.width(tileWidth)) { onOpenChart(entry) }
                            }
                        }
                    }
                }
            }
        }
    }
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
private fun RetrySection(session: MusicCatalogSession, section: CatalogSection) {
    Row(Modifier.fillMaxWidth().background(IdjThemeColors.surface, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("${section.label}加载失败", Modifier.weight(1f), style = IdjType.action, color = IdjThemeColors.secondary)
        TextButton(enabled = !session.loading(section), onClick = { session.refreshIfNeeded(force = true, only = section) }) {
            Icon(Icons.Filled.Refresh, null, Modifier.size(16.dp))
            Text(if (session.loading(section)) "重试中" else "重试")
        }
    }
}

@Composable
private fun Modifier.spreadTitle(): Modifier {
    val ink = IdjThemeColors.accent.copy(.65f)
    return drawBehind {
        val mark = Path().apply {
            moveTo(0f, size.height + 4.dp.toPx())
            quadraticTo(13.dp.toPx(), size.height, 37.dp.toPx(), size.height + 2.dp.toPx())
        }
        drawPath(mark, ink, style = Stroke(1.6.dp.toPx()))
    }
}

@Composable
private fun ShelfHeading(title: String, shuffle: (() -> Unit)? = null, action: String = "全部", onOpen: (() -> Unit)? = null,
    note: String? = null) {
    val colors = IdjThemeColors
    val gap = if (LocalLayoutMetrics.current.heightDp <= 660) 12.dp else 16.dp
    Row(Modifier.fillMaxWidth().padding(bottom = if (onOpen != null || shuffle != null) gap - 8.dp else gap).heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        WallCaption(title, Modifier.weight(1f).spreadTitle().semantics { heading() }, role = WallRole.Section, start = true,
            style = IdjType.sectionTitle, color = colors.text, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (note != null) WallCaption(note, style = IdjType.meta, color = colors.tertiary)
        if (shuffle != null) Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressClick(onClick = shuffle),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.Refresh, null, Modifier.size(14.dp), tint = colors.secondary.wallInk(WallRole.Action))
            WallCaption("换一批", style = IdjType.meta, color = colors.secondary, role = WallRole.Action)
        }
        if (onOpen != null) Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .pressClick(label = if (action == "全部") "全部$title" else action, onClick = onOpen),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
            val ink = if (action == "全部") colors.accent else colors.secondary
            if (action != "全部") Icon(Icons.AutoMirrored.Filled.QueueMusic, null, Modifier.padding(end = 6.dp).size(14.dp), tint = ink.wallInk(WallRole.Action))
            WallCaption(action, style = IdjType.meta, color = ink, role = WallRole.Action)
        }
    }
}

@Composable
private fun <Entry> BatchShelf(
    title: String, entries: List<Entry>, count: Int, onOpen: (() -> Unit)? = null, content: @Composable (List<Entry>) -> Unit,
) {
    var batch by rememberSaveable(entries) { mutableIntStateOf(0) }
    val batches = (entries.size + count - 1) / count
    val next: (() -> Unit)? = if (batches > 1) ({ batch = (batch + 1) % batches }) else null
    ShelfHeading(title, next, onOpen = onOpen)
    val start = (batch % batches) * count
    content(entries.subList(start, minOf(start + count, entries.size)))
}

@Composable
internal fun RecommendedPlaylists(model: MusicHomeViewModel, sourceId: String, onBack: () -> Unit) {
    val go = LocalNavigate.current
    MusicM1RecommendationsScreen(model, sourceId, model.recommendationPages, onBack,
        onSearch = { go("music/search") },
        onOpenPlaylist = { playlist ->
            MusicProviderHub.rememberPlaylist(playlist)
            go(MusicRoutes.playlist(playlist.id))
        }, onOpenPlugins = { go("plugins") })
}

@Composable
private fun MoodButton(scene: MusicMood, index: Int, loading: Boolean, narrow: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = IdjThemeColors
    val tint = when (index % 3) {
        0 -> homeSkin.channelStart
        2 -> homeSkin.channel
        else -> colors.accent
    }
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
    Column(modifier.pressClick(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(if (narrow) 38.dp else 43.dp).spreadShadow(CircleShape).background(colors.surface, CircleShape),
            contentAlignment = Alignment.Center) {
            if (loading) GlassSpinner(size = 19.dp, color = colors.accent)
            else Icon(icon, null, Modifier.size(21.dp), tint = tint)
        }
        WallCaption(scene.title, role = WallRole.Title, style = IdjType.category.copy(fontSize = 13.sp, lineHeight = 18.sp), color = colors.text, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DiscoverSong(queue: List<MusicTrack>, index: Int, count: Int, narrow: Boolean) {
    val track = queue[index]
    val colors = wallGlassColors
    val player = IdjApp.instance.musicPlayer
    val active = player.hasActiveSession && player.currentTrack?.id == track.id
    val playing = active && player.canPause
    var menu by remember(track.id) { mutableStateOf(false) }
    val top = if (index == 0) 20.dp else 0.dp
    val bottom = if (index == count - 1) 20.dp else 0.dp
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    val leading = index < 3
    val duration = track.duration > 0 && track.duration.isFinite()
    val material = if (LocalHomeWallpaper.current == null) Modifier.background(colors.surface, shape)
        else Modifier.wallGlass(shape, joined = count > 1)
    Row(Modifier.fillMaxWidth().then(material)
        .padding(start = 14.dp, end = 4.dp, top = if (index == 0) 6.dp else 0.dp, bottom = if (index == count - 1) 6.dp else 0.dp)
        .heightIn(min = 72.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 56.dp).pressClick(label = "歌曲操作，${track.title}") { menu = true },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (narrow) 7.dp else 11.dp)) {
            Text((index + 1).toString().padStart(2, '0'), style = IdjType.score.copy(fontSize = if (leading) 18.sp else 15.sp),
                fontWeight = if (leading) FontWeight.Bold else FontWeight.Medium, color = if (leading) colors.accent else colors.tertiary)
            YMCoverImage(track.coverURL, Modifier.size(if (narrow) 42.dp else 46.dp).spreadShadow(RoundedCornerShape(10.dp)), corner = 10.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(track.title, style = IdjType.category.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (track.artist.isNotBlank() || duration) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (track.artist.isNotBlank()) Text(track.artist, Modifier.weight(1f, fill = false),
                        style = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 18.sp), color = colors.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (duration) Text(track.formattedDuration, style = IdjType.meta, color = colors.tertiary, maxLines = 1)
                }
            }
        }
        IconButton({ if (active) player.togglePlayPause() else player.play(track, queue) }, enabled = !active || !player.isLoading) {
            if (active && player.isLoading) GlassSpinner(size = 18.dp, color = colors.accent)
            else Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, (if (playing) "暂停" else "播放") + track.title,
                tint = colors.accent)
        }
        MusicM1FavoriteButton(track)
        if (menu) TrackMenu(track, queue) { menu = false }
    }
}

private val chartTones = listOf(Color(0xFF376280), Color(0xFF486C68), Color(0xFF7B5860))

@Composable
private fun ChartLink(chart: MusicChart, index: Int, modifier: Modifier, onClick: () -> Unit) {
    val colors = IdjThemeColors
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.pressClick(onClick = onClick), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.32f).spreadShadow(shape).clip(shape).background(chartTones[index % chartTones.size]).drawBehind {
            repeat(16) { ring -> drawCircle(Color.White.copy(.3f), (5 + ring * 6).dp.toPx(),
                Offset(size.width * .85f, size.height * 1.08f), style = Stroke(.8.dp.toPx())) }
        }.padding(10.dp), contentAlignment = Alignment.BottomStart) {
            Text((index + 1).toString().padStart(2, '0'), style = IdjType.score.copy(fontSize = 26.sp, lineHeight = 30.sp), color = Color.White)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            WallCaption(chart.name, role = WallRole.Title, style = IdjType.workTitle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            chart.tracks.firstOrNull()?.let { first ->
                WallCaption(listOf(first.title, first.artist).filter { it.isNotBlank() }.joinToString(" · "),
                    style = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 18.sp), color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
