package com.iduanju.jiebudiao.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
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
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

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
    fun side(width: Dp) = (width * .37f).coerceIn(107.dp, 155.dp).coerceAtMost((width - pad * 2) * .45f)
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
        val same = player.hasActiveSession && page.seriesRequest == player.playRequestId &&
            player.queue.map { it.id } == queue.map { it.id }
        MusicM1ChartLeaders(queue.size, same, same && player.isPlaying, same && player.isLoading) {
            if (same) player.togglePlayPause() else {
                player.play(queue.first(), queue)
                page.seriesRequest = player.playRequestId
            }
        }
    }
    when {
        session.loading -> MusicM1Notice("正在刷新")
        CatalogSection.Charts in session.failures -> MusicM1Notice("榜单刷新失败", refresh)
    }
    GlassPullToRefresh(session.refreshing, refresh, Modifier.fillMaxSize()) {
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
            item("charts-footer") {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("共 ${charts.size} 个榜单", Modifier.weight(1f), style = IdjType.action, color = IdjThemeColors.secondary)
                    TextButton(refresh, enabled = !session.loading) {
                        Icon(Icons.Filled.Refresh, null, Modifier.size(17.dp))
                        Text("刷新", Modifier.padding(start = 5.dp), style = IdjType.action)
                    }
                }
            }
        }
    }
}
