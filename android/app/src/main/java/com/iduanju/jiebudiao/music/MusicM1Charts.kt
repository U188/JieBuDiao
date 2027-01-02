package com.iduanju.jiebudiao.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import kotlinx.coroutines.flow.first

internal class MusicM1ChartsState {
    private val pages = mutableMapOf<String, MusicM1ChartsPage>()

    fun page(source: MusicCatalogSource): MusicM1ChartsPage {
        val previous = pages[source.id]
        if (previous?.source == source) return previous
        return MusicM1ChartsPage(source).also { pages[source.id] = it }
    }
}

internal class MusicM1ChartsPage(val source: MusicCatalogSource) {
    val picks = mutableStateMapOf<String, Int>()
    var firstVisible = 0
    var offset = 0
    val saved = mutableStateMapOf<String, List<String>>()
    var seriesRequest by mutableIntStateOf(-1)
}

@Composable
internal fun MusicM1ChartsScreen(
    model: MusicHomeViewModel, sourceId: String, state: MusicM1ChartsState,
    onBack: () -> Unit, onOpenChart: (MusicChart) -> Unit, onOpenPlugins: () -> Unit,
) {
    val pad = LocalLayoutMetrics.current.editorialPadding
    fun side(width: Dp) = (width * .39f).coerceIn(108.dp, 174.dp).coerceAtMost((width - pad * 2) * .45f)
    MusicM1Overview(model, sourceId, CatalogSection.Charts, onBack, null, onOpenPlugins, placeholder = { width ->
        LazyColumn(contentPadding = PaddingValues(horizontal = pad)) {
            items(3) { MusicM1ChartsPlaceholder(side(width)) }
        }
    }) { source, session, width, refresh ->
        val page = remember(state, source) { state.page(source) }
        ChartsList(page, session, side(width), pad, rootBottomInset() + 12.dp, refresh, onOpenChart)
    }
}

@Composable
private fun ChartsList(
    page: MusicM1ChartsPage, session: MusicCatalogSession, side: Dp, pad: Dp, bottom: Dp,
    refresh: () -> Unit, openChart: (MusicChart) -> Unit,
) {
    val player = IdjApp.instance.musicPlayer
    val charts = session.charts
    val list = remember(page) { LazyListState(page.firstVisible, page.offset) }
    DisposableEffect(list) {
        onDispose {
            page.firstVisible = list.firstVisibleItemIndex
            page.offset = list.firstVisibleItemScrollOffset
        }
    }
    if (charts.size > 1) {
        val queue = remember(charts) { charts.map { it.tracks.first() }.distinctBy { it.id } }
        val same = page.seriesRequest == player.playRequestId && player.matchesQueue(queue)
        MusicM1ChartLeaders(charts.size, queue, player.currentIndex.takeIf { same },
            same && player.canPause, same && player.isLoading) {
            if (same) player.togglePlayPause() else {
                player.playInOrder(queue)
                page.seriesRequest = player.playRequestId
            }
        }
    }
    when {
        session.refreshing(CatalogSection.Charts) -> MusicM1Notice("正在刷新")
        CatalogSection.Charts in session.failures -> MusicM1Notice("刷新失败，已保留上次榜单", refresh)
    }
    GlassPullToRefresh(session.refreshing(CatalogSection.Charts), refresh, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().musicM2Scroll(list, true), state = list,
            contentPadding = PaddingValues(start = pad, end = pad, bottom = bottom)) {
            items(charts, key = { it.id }) { chart ->
                val trackIds = remember(chart.tracks) { chart.tracks.map { it.id } }
                MusicM1ChartsBoard(chart, side, page.picks[chart.id] ?: 0, page.saved[chart.id] == trackIds,
                    pick = { page.picks[chart.id] = it },
                    onOpen = { openChart(chart) }, onSave = {
                        if (page.saved[chart.id] == trackIds) GlassToast.show("已存为本机歌单") else {
                            cloneMusicList(chart.name, chart.tracks)
                            page.saved[chart.id] = trackIds
                        }
                    })
            }
            if (session.hasMoreCharts) item("charts-more") {
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                    when {
                        session.loading(CatalogSection.Charts) -> GlassSpinner(size = 18.dp)
                        session.moreChartsFailed -> TextButton(session::nextCharts) { Text("加载失败，点击重试") }
                        else -> {
                            LaunchedEffect(list, charts.size) {
                                snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.key == "charts-more" } }.first { it }
                                session.nextCharts()
                            }
                            TextButton(session::nextCharts) { Text("加载更多") }
                        }
                    }
                }
            }
        }
    }
}
