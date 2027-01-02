package com.iduanju.jiebudiao.music

import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.homeBackground
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

@Composable
internal fun rememberMusicDate(): State<LocalDate> {
    val date = remember { mutableStateOf(LocalDate.now()) }
    LifecycleResumeEffect(Unit) {
        date.value = LocalDate.now()
        onPauseOrDispose { }
    }
    LaunchedEffect(date.value) {
        val now = ZonedDateTime.now()
        val midnight = date.value.plusDays(1).atStartOfDay(now.zone)
        delay(Duration.between(now, midnight).toMillis() + 1)
        date.value = LocalDate.now()
    }
    return date
}

internal class MusicM1DailyState {
    private val pages = mutableMapOf<String, MusicM1DailyPage>()

    fun page(source: MusicCatalogSource, date: LocalDate, home: MusicProviderHub.DailyRecResult?): MusicM1DailyPage {
        val previous = pages[source.id]
        if (previous != null && previous.source == source && previous.date == date) return previous
        return MusicM1DailyPage(source, date, home).also { pages[source.id] = it }
    }
}

internal class MusicM1DailyPage(
    val source: MusicCatalogSource,
    val date: LocalDate,
    var home: MusicProviderHub.DailyRecResult?,
) {
    var result by mutableStateOf(home)
        private set
    var focusId by mutableStateOf(result?.tracks?.firstOrNull()?.id)
    var shuffled by mutableStateOf<List<MusicTrack>?>(null)
        private set
    var saved by mutableStateOf(false)
    var hook by mutableStateOf<String?>(null)
    var firstVisible = 0
    var offset = 0
    var batch = 1
        private set
    private val seen = home?.tracks.orEmpty().mapTo(hashSetOf()) { it.id }

    fun update(fresh: MusicProviderHub.DailyRecResult?, number: Int = 1) {
        if (number == 1 && fresh != null) seen.clear()
        val tracks = fresh?.tracks.orEmpty().filter { seen.add(it.id) }
        if (fresh == null || tracks.isEmpty()) {
            if (number > 1) result = result?.copy(hasMore = false)
            if (result != null) GlassToast.show(if (number > 1) "已经到底了" else "暂无新推荐")
            return
        }
        batch = number
        if (result?.tracks?.firstOrNull()?.id != tracks.first().id) hook = null
        if (tracks.none { it.id == focusId }) focusId = tracks.first().id
        if (result?.tracks != tracks) {
            saved = false
            shuffled = null
        }
        result = fresh.copy(tracks = tracks, subtitle = "${source.name} · ${tracks.size} 首")
    }

    fun toggleOrder(original: List<MusicTrack>) {
        shuffled = if (shuffled != null) null else original.shuffled().let { order ->
            if (order.first() == original.first()) order.drop(1) + order.first() else order
        }
    }
}

@Composable
internal fun MusicM1DailyScreen(
    model: MusicHomeViewModel, sourceId: String, state: MusicM1DailyState, onBack: () -> Unit,
) {
    val app = IdjApp.instance
    var selectedId by rememberSaveable(sourceId) { mutableStateOf(sourceId.ifBlank { app.musicStore.catalogId.orEmpty() }) }
    val sources = musicCatalogs(app).filter { source ->
        when {
            source.isNas -> false
            source.isMusicFree -> app.musicFreeStore.plugin(source.id)?.supports("topLists") == true
            else -> app.plugins.knownCapability(source.id, "daily") || app.plugins.knownCapability(source.id, "charts")
        }
    }
    val source = sources.firstOrNull { it.id == selectedId }
    val date by rememberMusicDate()
    val cached = source?.let { model.dailyFor(it, date) }?.takeIf { it.tracks.isNotEmpty() }
    val page = remember(state, source, date) { source?.let { state.page(it, date, cached) } }
    var picker by remember { mutableStateOf(false) }
    val select: (String) -> Unit = { id ->
        picker = false
        selectedId = id
        app.musicStore.selectCatalog(id)
    }
    Box(Modifier.fillMaxSize().homeBackground(IdjThemeColors.bg).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        key(page) {
            var requested by remember { mutableIntStateOf(if (page != null && page.result == null) 1 else 0) }
            val loading = requested > 0
            var failed by remember { mutableStateOf(false) }
            val refresh: () -> Unit = { requested = 1 }
            LaunchedEffect(cached) {
                if (page != null && cached != null && cached != page.home) {
                    page.home = cached
                    page.update(cached)
                }
            }
            LaunchedEffect(requested) {
                if (!loading || page == null) return@LaunchedEffect
                failed = false
                try {
                    val catalog = page.source
                    val fresh = catalog.daily(requested) ?: if (requested == 1) catalog.chartDaily(catalog.charts()) else null
                    ensureActive()
                    page.update(fresh, requested)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                    if (page.result != null) GlassToast.show("曲单更新失败")
                } finally {
                    requested = 0
                }
            }
            Column(Modifier.widthIn(max = 540.dp).fillMaxSize()) {
                val result = page?.result
                MusicM1DailyBar(result?.origin?.title ?: "每日推荐", sources, source, loading, picker, onBack,
                    onPick = { picker = true }, onSelect = select, onRefresh = refresh,
                    swap = if (page != null && result?.hasMore == true) ({ requested = page.batch + 1 }) else null)
                when {
                    page != null && result != null -> DailyList(page, result, loading, refresh)
                    loading -> DailyLoading()
                    else -> DailyUnavailable(page == null, failed, sources.any { it != source }, { picker = true }, refresh, onBack)
                }
            }
            if (picker) MusicM1DailySources(sources, source, page?.result?.origin?.title, select) { picker = false }
        }
    }
}

@Composable
private fun DailyLoading() {
    val colors = IdjThemeColors
    Column(Modifier.padding(horizontal = dailyPadding()).padding(top = 4.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Spacer(Modifier.fillMaxWidth().height(dailyCoverHeight(maxWidth)).background(colors.placeholder, dailyShape))
        }
        GlassLoadingBar(Modifier.padding(top = 12.dp))
        Text("正在加载曲单…", Modifier.padding(vertical = 12.dp), style = IdjType.action, color = colors.secondary)
        repeat(5) {
            Row(Modifier.height(70.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(46.dp).background(colors.placeholder, RoundedCornerShape(11.dp)))
                Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.fillMaxWidth(.55f).height(16.dp).background(colors.placeholder))
                    Spacer(Modifier.fillMaxWidth(.35f).height(12.dp).background(colors.placeholder))
                }
            }
        }
    }
}

@Composable
private fun DailyUnavailable(
    missing: Boolean, failed: Boolean, canSwitch: Boolean, switch: () -> Unit, retry: () -> Unit, back: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 42.dp, bottom = rootBottomInset()),
        horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            missing -> EmptyState("音源已停用或移除", actionText = if (canSwitch) "切换音源" else "返回发现",
                onAction = if (canSwitch) switch else back)
            failed -> ErrorState("曲单加载失败", retryText = "重新加载", onRetry = retry)
            else -> EmptyState("今天还没有推荐", icon = Icons.Filled.Album,
                actionText = if (canSwitch) "切换音源" else "重新加载", onAction = if (canSwitch) switch else retry)
        }
    }
}

@Composable
private fun DailyList(
    page: MusicM1DailyPage, result: MusicProviderHub.DailyRecResult, refreshing: Boolean, onRefresh: () -> Unit,
) {
    val player = IdjApp.instance.musicPlayer
    val tracks = page.shuffled ?: result.tracks
    val focus = tracks.indexOfFirst { it.id == page.focusId }.coerceAtLeast(0)
    val first = result.tracks.first()
    val sameQueue = player.matchesQueue(tracks)
    val currentId = player.currentTrack?.id?.takeIf { player.hasActiveSession }
    val list = rememberLazyListState(page.firstVisible, page.offset)
    var previousBatch by remember { mutableIntStateOf(page.batch) }
    LaunchedEffect(page.batch) {
        if (previousBatch != page.batch) list.requestScrollToItem(0)
        previousBatch = page.batch
    }
    val scope = rememberCoroutineScope()
    val pad = dailyPadding()
    val metrics = LocalLayoutMetrics.current
    val narrow = metrics.widthDp < 350
    val showDuration = metrics.widthDp >= 390 && LocalDensity.current.fontScale <= 1.15f
    val bottom = rootBottomInset() + 24.dp
    DisposableEffect(list) {
        onDispose {
            page.firstVisible = list.firstVisibleItemIndex
            page.offset = list.firstVisibleItemScrollOffset
        }
    }
    LaunchedEffect(first.id) {
        if (page.hook != null) return@LaunchedEffect
        page.hook = try {
            page.source.lyricPreview(first).orEmpty()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ""
        }
    }
    fun listen(track: MusicTrack) {
        if (sameQueue && currentId == track.id) player.togglePlayPause() else player.play(track, tracks)
    }
    if (refreshing) {
        val colors = IdjThemeColors
        Text("正在更新", Modifier.fillMaxWidth().background(colors.selectionFill).padding(vertical = 7.dp),
            color = colors.accent, style = IdjType.meta, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
    GlassPullToRefresh(refreshing, onRefresh, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().musicM2Scroll(list, true), state = list,
            contentPadding = PaddingValues(bottom = bottom)) {
            item("daily-cover") {
                val song = tracks[focus]
                Box(Modifier.padding(horizontal = pad)) {
                    MusicM1DailyCover(song, page.date, page.hook.takeIf { song.id == first.id }, focus, tracks.size,
                        playing = sameQueue && currentId == song.id && player.canPause,
                        loading = currentId == song.id && player.isLoading,
                        onBrowse = { step -> page.focusId = tracks[(focus + step + tracks.size) % tracks.size].id },
                        onPlay = { listen(song) })
                }
            }
            stickyHeader(key = "daily-actions") {
                DailyActions(page, tracks.size, sameQueue, onPlay = {
                    if (sameQueue) player.togglePlayPause() else player.playInOrder(tracks)
                }, onOrder = {
                    page.toggleOrder(result.tracks)
                    if (list.firstVisibleItemIndex > 1) scope.launch { list.scrollToItem(1) }
                    val message = if (page.shuffled == null) "已还原顺序" else "已打乱曲单"
                    GlassToast.show(if (player.hasActiveSession) "$message，播放队列不变" else message)
                }, onSave = {
                    if (page.saved) GlassToast.show("已保存到本机歌单") else {
                        val day = page.date.dayOfMonth.toString().padStart(2, '0')
                        cloneMusicList("${result.origin.title} ${page.date.monthValue}/$day", tracks)
                        page.saved = true
                    }
                })
            }
            itemsIndexed(tracks, key = { _, track -> "daily-song:${track.id}" }) { index, track ->
                if (index > 0) Hairline(Modifier.padding(start = pad + (if (narrow) 75.dp else 86.dp), end = pad))
                DailyTrack(index, track, tracks, focus == index, currentId == track.id, narrow, showDuration, onPick = {
                    page.focusId = track.id
                    scope.launch { list.scrollToItem(0) }
                }, onListen = { listen(track) })
            }
        }
    }
}

@Composable
private fun DailyActions(
    page: MusicM1DailyPage, count: Int, sameQueue: Boolean, onPlay: () -> Unit, onOrder: () -> Unit, onSave: () -> Unit,
) {
    val colors = IdjThemeColors
    val player = IdjApp.instance.musicPlayer
    val playing = sameQueue && player.canPause
    val busy = sameQueue && player.isLoading
    val shuffled = page.shuffled != null
    val save = if (page.saved) "已存歌单" else "存为歌单"
    val short = LocalLayoutMetrics.current.heightDp <= 440
    Column(Modifier.background(colors.bg).padding(horizontal = dailyPadding())) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale
            val compact = maxWidth < 314.dp * scale
            val wide = maxWidth >= 354.dp * scale
            val showCount = scale <= 1.15f && maxWidth >= 262.dp * scale
            val toolStyle = IdjType.action.copy(fontSize = 13.sp, lineHeight = 18.sp)
            val playLabel = if (playing) "暂停播放" else if (sameQueue) "继续播放" else "全部播放"
            Row(Modifier.fillMaxWidth().padding(vertical = if (short) 6.dp else 12.dp),
                horizontalArrangement = Arrangement.spacedBy(if (wide) 6.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Row(Modifier.heightIn(min = 48.dp)
                        .pressClick(enabled = !busy, label = "$playLabel，$count 首", onClick = onPlay)
                        .spreadShadow(CircleShape, 7.dp, 16.dp, .16f).background(colors.accent, CircleShape)
                        .padding(horizontal = if (wide) 15.dp else if (compact) 9.dp else 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (busy) GlassSpinner(size = 17.dp, color = colors.onAccent)
                        else Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.size(18.dp), tint = colors.onAccent)
                        Text(playLabel, style = IdjType.navigationTitle.copy(fontSize = 16.sp, lineHeight = 22.sp), color = colors.onAccent)
                        if (showCount) Text("$count 首", style = IdjType.meta, color = colors.onAccent.copy(.9f), maxLines = 1)
                    }
                }
                if (count > 1) {
                    Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { selected = shuffled }
                        .pressClick(label = if (shuffled) "还原列表顺序" else "打乱列表顺序", onClick = onOrder),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Icon(if (shuffled) Icons.Filled.Restore else Icons.Filled.Shuffle, null,
                            Modifier.size(19.dp), tint = if (shuffled) colors.accent else colors.secondary)
                        if (shuffled && wide) Text("还原", Modifier.padding(start = 6.dp), color = colors.accent, style = toolStyle)
                    }
                    if (wide) Spacer(Modifier.padding(start = 2.dp, end = 6.dp).size(1.dp, 15.dp).background(colors.hairline))
                }
                val saveColor = if (page.saved) colors.accent else colors.secondary
                Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { selected = page.saved }.pressClick(label = save, onClick = onSave),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (page.saved) Icons.Filled.Check else Icons.AutoMirrored.Filled.PlaylistAdd, null, Modifier.size(19.dp), tint = saveColor)
                    if (!compact) Text(save, Modifier.padding(start = 6.dp), style = toolStyle, color = saveColor)
                }
            }
        }
        Hairline()
    }
}

@Composable
private fun DailyTrack(
    index: Int, track: MusicTrack, tracks: List<MusicTrack>, focused: Boolean, current: Boolean,
    narrow: Boolean, showDuration: Boolean, onPick: () -> Unit, onListen: () -> Unit,
) {
    val app = IdjApp.instance
    val colors = IdjThemeColors
    val number = (index + 1).toString().padStart(2, '0')
    val credit = track.dailyCredit()
    var menu by remember { mutableStateOf(false) }
    val pad = dailyPadding()
    val duration = showDuration && track.duration > 0 && track.duration.isFinite()
    val art = RoundedCornerShape(11.dp)
    val height = if (LocalDensity.current.fontScale > 1.15f) 81.dp else 71.dp
    Row(Modifier.fillMaxWidth().padding(start = pad, end = pad - 9.dp).heightIn(min = height), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.heightIn(min = 62.dp).semantics { selected = focused }
            .pressClick(label = "查看第${index + 1}首乐签 ${track.title}", onClick = onPick), verticalAlignment = Alignment.CenterVertically) {
            Text(number, Modifier.widthIn(min = if (narrow) 20.dp else 27.dp), color = if (focused) colors.accent else colors.tertiary,
                style = IdjType.meta.copy(fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium))
            val ring = if (focused) Modifier.border(1.5.dp, colors.accent, RoundedCornerShape(14.dp)) else Modifier
            YMCoverImage(track.coverURL, Modifier.size(if (narrow) 48.dp else 52.dp).then(ring).padding(3.dp).spreadShadow(art), corner = 11.dp)
        }
        Row(Modifier.weight(1f).heightIn(min = height).pressLongClick(.985f, longLabel = "歌曲操作", onLongClick = { menu = true }, onClick = onListen)
            .padding(start = if (narrow) 7.dp else 9.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (current) {
                        if (app.musicPlayer.isLoading) GlassSpinner(size = 15.dp)
                        else Icon(if (app.musicPlayer.isPlaying) Icons.Filled.GraphicEq else Icons.Filled.Pause,
                            "当前曲目", Modifier.size(16.dp), tint = colors.accent)
                    }
                    WallCaption(track.title, Modifier.weight(1f, fill = false), role = if (current) null else WallRole.Title, color = if (current) colors.accent else colors.text,
                        style = IdjType.workTitle.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = if (current) FontWeight.Bold else FontWeight.SemiBold),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                WallCaption(credit, color = colors.secondary, style = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (duration) WallCaption(track.formattedDuration, style = IdjType.meta, color = colors.tertiary)
        }
        MusicM1FavoriteButton(track, cover = true)
        IconButton({ menu = true }, Modifier.size(48.dp)) {
            Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "添加${track.title}到队列或歌单", Modifier.size(21.dp), tint = colors.secondary)
        }
    }
    if (menu) TrackMenu(track, tracks) { menu = false }
}

internal fun MusicTrack.dailyCredit(): String = listOf(artist, album).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { sourceDisplayLabel }
