package com.iduanju.jiebudiao.music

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
import androidx.compose.material3.TextButton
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
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.LocalDate

internal class MusicM1DailyState {
    private val pages = mutableMapOf<String, MusicM1DailyPage>()

    fun page(source: MusicCatalogSource, date: LocalDate, home: MusicProviderHub.DailyRecResult?): MusicM1DailyPage {
        val previous = pages[source.id]
        if (previous != null && previous.source == source && previous.date == date) return previous
        val stale = previous != null && previous.date != date && previous.home === home
        return MusicM1DailyPage(source, date, home, stale).also { pages[source.id] = it }
    }
}

internal class MusicM1DailyPage(
    val source: MusicCatalogSource,
    val date: LocalDate,
    var home: MusicProviderHub.DailyRecResult?,
    stale: Boolean,
) {
    var result by mutableStateOf(home.takeUnless { stale })
        private set
    var focusId by mutableStateOf(result?.tracks?.firstOrNull()?.id)
    var shuffled by mutableStateOf<List<MusicTrack>?>(null)
        private set
    var saved by mutableStateOf(false)
    var hook by mutableStateOf<String?>(null)
    var firstVisible = 0
    var offset = 0

    fun update(fresh: MusicProviderHub.DailyRecResult) {
        val tracks = fresh.tracks
        if (result?.tracks?.firstOrNull()?.id != tracks.first().id) hook = null
        if (tracks.none { it.id == focusId }) focusId = tracks.first().id
        if (result?.tracks != tracks) {
            saved = false
            shuffled = null
        }
        result = fresh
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
            else -> app.plugins.hasCapability(source.id, "daily") || app.plugins.hasCapability(source.id, "charts")
        }
    }
    val source = sources.firstOrNull { it.id == selectedId }
    var date by remember { mutableStateOf(LocalDate.now()) }
    val cached = source?.let(model::dailyFor)?.takeIf { it.tracks.isNotEmpty() }
    val page = remember(state, source, date) { source?.let { state.page(it, date, cached) } }
    var picker by remember { mutableStateOf(false) }
    val select: (String) -> Unit = { id ->
        picker = false
        date = LocalDate.now()
        selectedId = id
        app.musicStore.selectCatalog(id)
    }
    Box(Modifier.fillMaxSize().background(IdjThemeColors.bg).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        key(page) {
            var loading by remember { mutableStateOf(page != null && page.result == null) }
            var failed by remember { mutableStateOf(false) }
            val refresh: () -> Unit = {
                date = LocalDate.now()
                loading = true
            }
            LaunchedEffect(cached) {
                if (page != null && cached != null && cached != page.home) {
                    page.home = cached
                    page.update(cached)
                }
            }
            LaunchedEffect(loading) {
                if (!loading || page == null) return@LaunchedEffect
                failed = false
                try {
                    val catalog = page.source
                    val fresh = catalog.daily() ?: catalog.chartDaily(catalog.charts())
                    ensureActive()
                    if (fresh != null && fresh.tracks.isNotEmpty()) page.update(fresh)
                    else if (page.result != null) GlassToast.show("暂无新推荐")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                    if (page.result != null) GlassToast.show("曲单更新失败")
                } finally {
                    loading = false
                }
            }
            Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                val result = page?.result
                MusicM1DailyBar(result?.origin?.title ?: "每日推荐", sources, source, loading, onBack,
                    onPick = { picker = true }, onSelect = select, onRefresh = refresh)
                when {
                    page != null && result != null -> DailyList(page, result, loading, refresh)
                    loading -> DailyLoading()
                    else -> DailyUnavailable(page == null, failed, sources.isNotEmpty(), { picker = true }, refresh, onBack)
                }
            }
            if (picker) MusicM1DailySources(sources, source, page?.result?.origin?.title, loading, select, refresh) { picker = false }
        }
    }
}

@Composable
private fun DailyLoading() {
    val colors = IdjThemeColors
    Column(Modifier.padding(horizontal = LocalLayoutMetrics.current.editorialPadding)) {
        Spacer(Modifier.fillMaxWidth().height(172.dp).background(colors.placeholder, RoundedCornerShape(18.dp)))
        GlassLoadingBar(Modifier.padding(top = 12.dp))
        Text("正在加载曲单…", Modifier.padding(vertical = 12.dp), style = IdjType.action, color = colors.secondary)
        repeat(5) {
            Row(Modifier.height(70.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.size(46.dp).background(colors.placeholder, RoundedCornerShape(9.dp)))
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
                actionText = "重新加载", onAction = retry)
        }
        if (canSwitch && missing) TextButton(onClick = back) { Text("返回发现") }
        if (canSwitch && !missing) TextButton(onClick = switch) { Text("切换音源") }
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
    val sameQueue = player.hasActiveSession && player.queue == tracks
    val currentId = player.currentTrack?.id?.takeIf { player.hasActiveSession }
    val list = rememberLazyListState(page.firstVisible, page.offset)
    val scope = rememberCoroutineScope()
    val pad = LocalLayoutMetrics.current.editorialPadding
    val bottom = rootBottomInset() + 12.dp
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
            contentPadding = PaddingValues(start = pad, end = pad, bottom = bottom)) {
            item("daily-cover") {
                val song = tracks[focus]
                MusicM1DailyCover(song, page.date, page.hook.takeIf { song.id == first.id }, focus, tracks.size,
                    playing = sameQueue && currentId == song.id && player.isPlaying,
                    loading = currentId == song.id && player.isLoading,
                    onBrowse = { step -> page.focusId = tracks[(focus + step + tracks.size) % tracks.size].id },
                    onPlay = { listen(song) })
            }
            stickyHeader(key = "daily-actions") {
                DailyActions(page, tracks.size, sameQueue, onPlay = {
                    if (sameQueue) player.togglePlayPause() else listen(tracks.first())
                }, onOrder = {
                    page.toggleOrder(result.tracks)
                    if (list.firstVisibleItemIndex > 1) scope.launch { list.scrollToItem(1) }
                    GlassToast.show(if (page.shuffled == null) "已还原顺序" else "已打乱曲单")
                }, onSave = {
                    if (page.saved) GlassToast.show("已保存到本机歌单") else {
                        val day = page.date.dayOfMonth.toString().padStart(2, '0')
                        cloneMusicList("${result.origin.title} ${page.date.monthValue}/$day", tracks)
                        page.saved = true
                    }
                })
            }
            itemsIndexed(tracks, key = { _, track -> "daily-song:${track.id}" }) { index, track ->
                if (index > 0) Hairline(Modifier.padding(start = 86.dp))
                DailyTrack(index, track, tracks, focus == index, currentId == track.id, onPick = {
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
    val playing = sameQueue && player.isPlaying
    val busy = sameQueue && player.isLoading
    val shuffled = page.shuffled != null
    val save = if (page.saved) "已存歌单" else "存为歌单"
    Column(Modifier.background(colors.bg)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale
            val compact = maxWidth < 268.dp * scale
            val showCount = maxWidth >= 290.dp * scale
            val divider = maxWidth >= 310.dp * scale
            Row(Modifier.fillMaxWidth().heightIn(min = 66.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp).pressClick(enabled = !busy, onClick = onPlay),
                    horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(33.dp).background(colors.accent, CircleShape), contentAlignment = Alignment.Center) {
                        if (busy) GlassSpinner(size = 17.dp, color = colors.onAccent)
                        else Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.size(21.dp), tint = colors.onAccent)
                    }
                    Text(if (playing) "暂停播放" else if (sameQueue) "继续播放" else "全部播放",
                        style = IdjType.navigationTitle.copy(fontSize = 16.sp), color = colors.text, maxLines = 1)
                    if (showCount) Text("$count 首", style = IdjType.meta, color = colors.secondary, maxLines = 1)
                }
                if (count > 1) {
                    Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressClick(label = if (shuffled) "还原列表顺序" else "打乱列表顺序", onClick = onOrder),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Icon(if (shuffled) Icons.Filled.Restore else Icons.Filled.Shuffle, null,
                            Modifier.size(20.dp), tint = if (shuffled) colors.accent else colors.secondary)
                        if (shuffled && !compact) Text("还原", Modifier.padding(start = 4.dp), color = colors.accent, style = IdjType.action)
                    }
                    if (divider) Spacer(Modifier.padding(horizontal = 9.dp).size(1.dp, 15.dp).background(colors.hairline))
                }
                val saveColor = if (page.saved) colors.accent else colors.secondary
                Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressClick(label = save, onClick = onSave),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (page.saved) Icons.Filled.Check else Icons.AutoMirrored.Filled.PlaylistAdd, null, Modifier.size(21.dp), tint = saveColor)
                    if (!compact) Text(save, Modifier.padding(start = 4.dp), style = IdjType.action, color = saveColor)
                }
            }
        }
        Hairline()
    }
}

@Composable
private fun DailyTrack(
    index: Int, track: MusicTrack, tracks: List<MusicTrack>, focused: Boolean, current: Boolean,
    onPick: () -> Unit, onListen: () -> Unit,
) {
    val app = IdjApp.instance
    val colors = IdjThemeColors
    val number = (index + 1).toString().padStart(2, '0')
    val credit = track.dailyCredit()
    var menu by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val duration = maxWidth >= 358.dp * LocalDensity.current.fontScale && track.duration > 0 && track.duration.isFinite()
        Row(Modifier.fillMaxWidth().heightIn(min = 71.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.heightIn(min = 62.dp).semantics { selected = focused }
                .pressClick(label = "查看第${index + 1}首乐签 ${track.title}", onClick = onPick), verticalAlignment = Alignment.CenterVertically) {
                Text(number, Modifier.widthIn(min = 27.dp), color = if (focused) colors.accent else colors.tertiary,
                    style = IdjType.action.copy(fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium))
                val ring = if (focused) Modifier.border(1.5.dp, colors.accent, RoundedCornerShape(12.dp)) else Modifier
                YMCoverImage(track.coverURL, Modifier.size(52.dp).then(ring).padding(3.dp), corner = 9.dp)
            }
            Row(Modifier.weight(1f).heightIn(min = 62.dp).pressLongClick(.985f, longLabel = "歌曲操作", onLongClick = { menu = true }, onClick = onListen)
                .padding(start = 9.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (current) {
                            if (app.musicPlayer.isLoading) GlassSpinner(size = 15.dp)
                            else Icon(if (app.musicPlayer.isPlaying) Icons.Filled.GraphicEq else Icons.Filled.Pause,
                                "当前曲目", Modifier.size(16.dp), tint = colors.accent)
                        }
                        Text(track.title, Modifier.weight(1f, fill = false), color = if (current) colors.accent else colors.text,
                            style = IdjType.workTitle.copy(fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(credit, color = colors.secondary, style = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 20.sp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (duration) Text(track.formattedDuration, style = IdjType.meta, color = colors.tertiary)
            }
            MusicM1FavoriteButton(track)
            IconButton({ menu = true }) {
                Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "添加${track.title}到队列或歌单", Modifier.size(23.dp), tint = colors.secondary)
            }
        }
    }
    if (menu) TrackMenu(track, tracks) { menu = false }
}

internal fun MusicTrack.dailyCredit(): String = listOf(artist, album).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { sourceDisplayLabel }
