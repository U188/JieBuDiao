package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

internal class MusicM1RecommendationsState {
    private val pages = mutableMapOf<String, MusicM1RecommendationsPage>()

    fun page(source: MusicCatalogSource): MusicM1RecommendationsPage {
        val previous = pages[source.id]
        if (previous?.source == source) return previous
        return MusicM1RecommendationsPage(source).also { pages[source.id] = it }
    }
}

internal class MusicM1RecommendationsPage(val source: MusicCatalogSource) {
    var listMode by mutableStateOf(false)
        private set
    var openedId by mutableStateOf<String?>(null)
        private set
    var firstVisible = 0
    var offset = 0
    private val expanded = mutableStateMapOf<Int, String>()
    private var batch = 0

    fun showBatch(number: Int, list: LazyListState) {
        if (batch == number) return
        batch = number
        openedId = null
        expanded.clear()
        list.requestScrollToItem(0)
    }

    fun selection(row: Int, group: List<MusicPlaylist>): Int =
        group.indexOfFirst { it.id == expanded[row] }.coerceAtLeast(0)

    fun expand(row: Int, item: MusicPlaylist) {
        expanded[row] = item.id
    }

    fun open(row: Int, item: MusicPlaylist) {
        expand(row, item)
        openedId = item.id
    }

    fun changeView(toList: Boolean, groups: List<List<MusicPlaylist>>, first: Int, scrolled: Boolean): Int {
        listMode = toList
        if (!scrolled) return 0
        val row = if (toList) first else first / 3
        val group = groups[row]
        if (toList) return row * 3 + selection(row, group)
        if (group.none { it.id == expanded[row] }) expand(row, group[first % 3])
        return row
    }
}

@Composable
internal fun MusicM1RecommendationsScreen(
    model: MusicHomeViewModel, sourceId: String, state: MusicM1RecommendationsState,
    onBack: () -> Unit, onSearch: () -> Unit, onOpenPlaylist: (MusicPlaylist) -> Unit, onOpenPlugins: () -> Unit,
) {
    val pad = LocalLayoutMetrics.current.editorialPadding
    MusicM1Overview(model, sourceId, CatalogSection.Playlists, onBack, onSearch, onOpenPlugins, placeholder = { width ->
        RecommendationPlaceholder(width - pad * 2, pad)
    }) { source, session, width, refresh ->
        val page = remember(state, source) { state.page(source) }
        RecommendationList(page, session, width - pad * 2, pad, refresh, onOpenPlaylist)
    }
}

@Composable
private fun RecommendationList(
    page: MusicM1RecommendationsPage, session: MusicCatalogSession, width: Dp, pad: Dp,
    refresh: () -> Unit, onOpen: (MusicPlaylist) -> Unit,
) {
    val result = session.recommendations
    val sheets = result.items
    val groups = remember(sheets) { sheets.chunked(3) }
    val list = remember(page) { LazyListState(page.firstVisible, page.offset) }
    LaunchedEffect(session.playlistBatch) { page.showBatch(session.playlistBatch, list) }
    val bottom = rootBottomInset() + 12.dp
    DisposableEffect(list) {
        onDispose {
            page.firstVisible = list.firstVisibleItemIndex
            page.offset = list.firstVisibleItemScrollOffset
        }
    }
    RecommendationToolbar(page.listMode, result, pad, {
        if (result.hasMore) session.nextPlaylists(replace = true) else refresh()
    }) { toList ->
        if (page.listMode != toList) {
            val first = list.firstVisibleItemIndex.coerceAtMost(if (page.listMode) sheets.lastIndex else groups.lastIndex)
            val target = page.changeView(toList, groups, first, list.canScrollBackward)
            list.requestScrollToItem(target)
        }
    }
    when {
        result.loading && session.refreshing(CatalogSection.Playlists) -> MusicM1Notice("正在刷新")
        CatalogSection.Playlists in session.failures -> MusicM1Notice("刷新失败，已保留上次推荐", refresh)
    }
    fun open(row: Int, item: MusicPlaylist) {
        page.open(row, item)
        onOpen(item)
    }
    GlassPullToRefresh(session.refreshing(CatalogSection.Playlists), refresh, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().musicM2Scroll(list, true), state = list,
            contentPadding = PaddingValues(start = pad, end = pad, bottom = bottom)) {
            if (page.listMode) {
                itemsIndexed(sheets, key = { _, item -> "playlist:${item.id}" }) { index, item ->
                    if (index > 0) Hairline()
                    RecommendationRow(item, (width * .21f).coerceIn(60.dp, 83.dp), page.openedId == item.id) {
                        open(index / 3, item)
                    }
                }
            } else {
                itemsIndexed(groups, key = { _, group -> "sleeves:${group.first().id}" }) { row, group ->
                    RecommendationGroup(page, row, group, width) { open(row, it) }
                }
            }
            if (CatalogSection.Playlists !in session.failures) item("recommendations-footer") {
                MusicPageFooter(result, list) { session.nextPlaylists() }
            }
        }
    }
}

@Composable
private fun RecommendationGroup(
    page: MusicM1RecommendationsPage, row: Int, group: List<MusicPlaylist>, width: Dp, open: (MusicPlaylist) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 11.dp, bottom = 10.dp)) {
        when (group.size) {
            1 -> RecommendationRow(group.first(), width * .42f, page.openedId == group.first().id) { open(group.first()) }
            2 -> Row(horizontalArrangement = Arrangement.spacedBy(width * .04f)) {
                group.forEach { item ->
                    Column(Modifier.weight(1f).pressClick(.985f) { open(item) }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        RecommendationArt(item, Modifier.fillMaxWidth().aspectRatio(1f))
                        RecommendationTitle(item, page.openedId == item.id, Modifier.fillMaxWidth())
                    }
                }
            }
            else -> {
                val selected = page.selection(row, group)
                val active = group[selected]
                MusicM1Sleeves(group, width, selected, { page.expand(row, group[it]) }) { open(active) }
                RecommendationCaption(active, page.openedId == active.id) { open(active) }
            }
        }
    }
}

@Composable
private fun RecommendationToolbar(
    listMode: Boolean, result: MusicPager<MusicPlaylist>, pad: Dp, swap: () -> Unit, change: (Boolean) -> Unit,
) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().padding(horizontal = pad), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(2) { index ->
            val active = listMode == (index == 1)
            Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { selected = active }
                .pressClick { change(index == 1) }, contentAlignment = Alignment.Center) {
                Text(if (index == 1) "列表" else "封套", color = if (active) colors.text else colors.secondary,
                    style = IdjType.category.copy(fontSize = 16.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium))
                if (active) Spacer(Modifier.align(Alignment.BottomCenter).size(21.dp, 3.dp).background(colors.accent, CircleShape))
            }
        }
        Text(if (result.personalized) "为你推荐" else "${result.items.size} 张", Modifier.weight(1f),
            color = colors.secondary, style = IdjType.meta,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton(swap, enabled = !result.loading) {
            if (result.loading) GlassSpinner(size = 17.dp) else Icon(Icons.Filled.Refresh, null, Modifier.size(17.dp))
            Text(if (result.hasMore) "换一批" else "刷新", Modifier.padding(start = 6.dp), style = IdjType.action)
        }
    }
}

@Composable
private fun RecommendationArt(item: MusicPlaylist, modifier: Modifier) {
    val shape = RoundedCornerShape(10.dp)
    SpreadArtwork(item.displayCoverURL, modifier.spreadShadow(shape).clip(shape))
}

@Composable
private fun RecommendationRow(item: MusicPlaylist, side: Dp, marked: Boolean, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().pressClick(.985f, onClick = open).padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        RecommendationArt(item, Modifier.size(side))
        RecommendationTitle(item, marked, Modifier.weight(1f), lines = 3)
    }
}

@Composable
private fun RecommendationCaption(item: MusicPlaylist, marked: Boolean, open: () -> Unit) {
    val colors = IdjThemeColors
    val compact = LocalLayoutMetrics.current.widthDp <= 356 || LocalDensity.current.fontScale > 1.15f
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).pressClick(.985f, onClick = open).padding(top = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp)) {
        RecommendationTitle(item, marked, Modifier.weight(1f), caption = true)
        Text("查看歌单", Modifier.background(colors.selectionFill, CircleShape)
            .padding(horizontal = if (compact) 10.dp else 14.dp, vertical = 8.dp), color = colors.accent,
            style = IdjType.action.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

@Composable
private fun RecommendationTitle(item: MusicPlaylist, marked: Boolean, modifier: Modifier, lines: Int = 2, caption: Boolean = false) {
    val colors = IdjThemeColors
    val count = item.displayTrackCount
    val credit = if (caption || count <= 0) item.subtitle else if (item.subtitle.isBlank()) "$count 首" else "$count 首 · ${item.subtitle}"
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        WallCaption(item.name, role = if (marked) null else WallRole.Title, color = if (marked) colors.accent else colors.text, style = if (caption) IdjType.sectionTitle else MusicType.row,
            maxLines = lines, overflow = TextOverflow.Ellipsis)
        if (credit.isNotBlank()) WallCaption(credit, color = colors.secondary, style = IdjType.meta,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RecommendationPlaceholder(width: Dp, pad: Dp) {
    LazyColumn(contentPadding = PaddingValues(horizontal = pad, vertical = 12.dp)) {
        items(2) {
            Row(Modifier.fillMaxWidth().height(width * .48f), horizontalArrangement = Arrangement.spacedBy(width * .02f)) {
                repeat(3) { slot -> SkeletonBlock(Modifier.weight(if (slot == 0) 2f else 1f).fillMaxHeight()) }
            }
            SkeletonBlock(Modifier.padding(top = 13.dp, bottom = 33.dp).fillMaxWidth(.46f).height(18.dp), 5.dp)
        }
    }
}
