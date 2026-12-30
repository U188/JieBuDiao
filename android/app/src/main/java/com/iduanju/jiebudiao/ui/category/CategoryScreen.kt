package com.iduanju.jiebudiao.ui.category

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material3.Icon
import com.iduanju.jiebudiao.core.hongguo.HGFilterRow
import com.iduanju.jiebudiao.ui.components.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGPanel
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.ui.home.FeedGridCache
import com.iduanju.jiebudiao.ui.home.HomeFeedState
import com.iduanju.jiebudiao.ui.home.HomeFmt
import com.iduanju.jiebudiao.ui.home.PluginEditorialCache
import com.iduanju.jiebudiao.ui.home.distinctFrom
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.viewModelScope

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun CategoryScreen(onOpenDetail: (String) -> Unit, onSearch: () -> Unit, onBack: () -> Unit) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
    val vm: CategoryState = androidx.lifecycle.viewmodel.compose.viewModel()
    val feed: HomeFeedState = androidx.lifecycle.viewmodel.compose.viewModel()
    val scope = vm.scope
    var filterMode by vm.filterMode
    var selectedRankPluginId by vm.rankPluginId
    var selectedFilterPluginId by vm.filterPluginId
    var selectedGroup by vm.selectedGroup
    var selectedCatId by vm.selectedCatId
    val rankCats = vm.rankCats
    var panel by vm.panel
    var panelErr by vm.panelErr
    val selected = vm.selected
    var showFilters by remember { mutableStateOf(false) }
    var panelRetry by remember { mutableIntStateOf(0) }
    val items = vm.items.toList()
    var nextOffset by vm.nextOffset
    var session by vm.session
    var hasMore by vm.hasMore
    var loading by vm.loading
    var err by vm.err
    var gen by vm.gen

    val adult = ia.cms.adultUnlocked
    val available by remember(adult) { derivedStateOf { ia.plugins.videoPlugins(adult) } }
    var checked by remember(available) { mutableStateOf(false) }
    val sources = available
    LaunchedEffect(sources) {
        withContext(Dispatchers.IO) {
            sources.forEach { ia.plugins.hasCapability(it.id, "filterPanel") }
        }
        checked = true
    }
    val videoPlugins by remember(adult) {
        derivedStateOf {
            available.sortedByDescending { p ->
                (if (!p.adult) 4 else 0) + (if (ia.plugins.knownCapability(p, "peopleRank")) 2 else 0) + (if (p.type == "shortdrama") 1 else 0)
            }
        }
    }
    val rankPlugins by remember(adult) {
        derivedStateOf {
            val ranked = videoPlugins.filter { p ->
                val cats = PluginEditorialCache.categories[p.id].orEmpty()
                cats.any { it.isRank }
            }
            if (ranked.isNotEmpty()) ranked else videoPlugins
        }
    }
    val filterPlugins by remember(adult) {
        derivedStateOf { available.filter { ia.plugins.knownCapability(it, "filterPanel") }.sortedBy { it.adult } }
    }
    val activeRankPlugin = rankPlugins.firstOrNull { it.id == selectedRankPluginId } ?: rankPlugins.firstOrNull()
    val activeFilterPlugin = filterPlugins.firstOrNull { it.id == selectedFilterPluginId }
        ?: filterPlugins.firstOrNull()?.takeIf { checked || selectedFilterPluginId.isEmpty() }

    val effectiveRankCats by remember {
        derivedStateOf {
            val ranked = rankCats.filter { it.isRank }
            if (ranked.isNotEmpty()) ranked else rankCats.toList()
        }
    }
    val rankGroups by remember {
        derivedStateOf {
            val cats = effectiveRankCats
            val hasExplicit = cats.any { !it.group.isNullOrBlank() }
            val out = ArrayList<String>()
            if (hasExplicit) {
                for (cat in cats) {
                    val g = cat.group?.trim().orEmpty()
                    if (g.isNotEmpty() && g !in out) out.add(g)
                }
            } else {
                for (cat in cats) {
                    val dot = cat.name.indexOf('·')
                    if (dot > 0) {
                        val g = cat.name.substring(0, dot)
                        if (g !in out) out.add(g)
                    }
                }
            }
            out
        }
    }
    val visibleRankSubs by remember {
        derivedStateOf {
            val cats = effectiveRankCats
            if (rankGroups.isEmpty()) cats
            else {
                val g = if (selectedGroup in rankGroups) selectedGroup else rankGroups.first()
                if (cats.any { !it.group.isNullOrBlank() }) cats.filter { it.group?.trim() == g }
                else cats.filter { it.name.startsWith("$g·") }
            }
        }
    }
    val activeRankCat by remember { derivedStateOf {
        visibleRankSubs.firstOrNull { it.id == selectedCatId } ?: visibleRankSubs.firstOrNull()
    } }
    fun shortLabel(cat: com.iduanju.jiebudiao.core.cms.CMSCategory): String =
        if (rankGroups.isNotEmpty() && '·' in cat.name) cat.name.substringAfter('·') else cat.name

    val selectedIds by remember { derivedStateOf { FilterSelection.flatten(selected) } }
    fun load(reset: Boolean) {
        if (!reset && (loading || !hasMore)) return
        if (reset) vm.request?.cancel()
        if (reset) { vm.items.clear(); nextOffset = 0; session = null; hasMore = false; gen++ }
        val myGen = gen
        val isFilter = filterMode
        val filters = selectedIds
        val previous = vm.items.toList()
        val requestOffset = nextOffset
        val requestPage = if (reset) 1 else vm.nextPage
        val requestSession = session
        val rPid = activeRankPlugin?.id
        val fPid = activeFilterPlugin?.id
        val catId = activeRankCat?.id.orEmpty()
        if (!isFilter && rPid == null) return
        if (isFilter && fPid == null) return
        loading = true; err = null
        vm.request = scope.launch {
            try {
                val (page, fresh) = withContext(Dispatchers.IO) {
                    val seenIds = previous.mapNotNull { com.iduanju.jiebudiao.core.plugin.PluginVideo.parseSid(it.seriesId)?.second }
                    val result = if (!isFilter) {
                        ia.plugins.video(rPid!!).listBoard(catId, page = requestPage, offset = if (reset) null else requestOffset,
                            sessionId = requestSession, seenIds = seenIds)
                    } else {
                        ia.plugins.video(fPid!!).filteredList(filters, requestOffset, requestSession, seenIds, requestPage)
                    }
                    result to result.distinctFrom(previous).items
                }
                if (myGen != gen) return@launch
                vm.items.addAll(fresh)
                vm.nextPage = requestPage + 1
                nextOffset = page.nextOffset ?: (requestOffset + page.items.size)
                session = page.sessionId ?: requestSession
                hasMore = page.hasMore && fresh.isNotEmpty()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (myGen == gen) err = error.message ?: "加载失败"
            } finally {
                if (myGen == gen) loading = false
            }
        }
    }

    fun selectRankCategories(pid: String) {
        val loaded = PluginEditorialCache.categories[pid].orEmpty()
        rankCats.clear()
        rankCats.addAll(loaded)
        if (selectedGroup !in rankGroups) selectedGroup = rankGroups.firstOrNull().orEmpty()
        selectedCatId = activeRankCat?.id.orEmpty()
    }

    fun chooseFilterSource(id: String) {
        selectedFilterPluginId = id
        selected.clear()
        panel = null
        panelErr = null
    }

    fun selectOption(row: HGFilterRow, value: String) {
        val current = selected[row.type].orEmpty()
        val next = FilterSelection.toggle(current, value, FilterSelection.isMulti(row.selectType, row.type))
        if (current == next) return
        if (row.type == "genre") {
            selected.clear()
            panel = null
        }
        if (next.isEmpty()) selected.remove(row.type) else selected[row.type] = next
    }

    fun resetAll() {
        if (selected.containsKey("genre")) panel = null
        selected.clear()
    }

    val grid = vm.grid
    val activeId = if (filterMode) activeFilterPlugin?.id else activeRankPlugin?.id
    val genre = selected["genre"]?.firstOrNull().orEmpty()
    val sourceKey = activeId?.let { FeedGridCache.generation("plugin:$it") }
    fun rankRequestKey() = listOf("rank", sourceKey, selectedGroup, activeRankCat?.id)
    val requestKey = if (filterMode) listOf("filter", sourceKey, genre) + selectedIds else rankRequestKey()
    LaunchedEffect(requestKey, panelRetry) {
        if (vm.loadedKey == requestKey) return@LaunchedEffect
        gen++
        vm.request?.cancel()
        vm.loadedKey = null
        vm.items.clear()
        loading = activeId != null && filterMode && panel != null
        hasMore = false
        err = null
        panelErr = null
        vm.frame.intValue = 0
        grid.scrollToItem(0)
        if (activeId == null) return@LaunchedEffect
        if (filterMode) {
            if (selectedFilterPluginId != activeId || vm.filterKey != sourceKey) {
                vm.filterKey = sourceKey
                vm.panels.evictAll()
                chooseFilterSource(activeId)
                if (selectedIds.isNotEmpty()) return@LaunchedEffect
            }
            if (panel == null) {
                try {
                    panel = vm.panels.get(genre) ?: withContext(Dispatchers.IO) {
                        ia.plugins.video(activeId).filterPanel(genre)
                    }.also { vm.panels.put(genre, it) }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    panelErr = error.message ?: "筛选条件加载失败"
                    showFilters = false
                    return@LaunchedEffect
                }
            }
        } else {
            if (selectedRankPluginId != activeId || vm.rankKey != sourceKey) {
                vm.rankKey = sourceKey
                selectedRankPluginId = activeId
                selectedGroup = ""
                selectedCatId = ""
                rankCats.clear()
            }
            if (rankCats.isEmpty()) {
                val plugin = activeRankPlugin ?: return@LaunchedEffect
                err = feed.bootstrap(plugin, force = false)
                if (err != null) return@LaunchedEffect
                selectRankCategories(activeId)
                if (rankRequestKey() != requestKey) return@LaunchedEffect
                if (rankCats.isEmpty()) {
                    val home = FeedGridCache.bucket("plugin:$activeId", "")
                    if (home.loaded) {
                        vm.items.addAll(home.items)
                        vm.loadedKey = requestKey
                        return@LaunchedEffect
                    }
                }
            }
        }
        vm.loadedKey = requestKey
        load(true)
    }
    LaunchedEffect(grid, requestKey) {
        snapshotFlow {
            val layout = grid.layoutInfo
            hasMore && !loading && err == null && layout.visibleItemsInfo.isNotEmpty() &&
                layout.visibleItemsInfo.last().index >= layout.totalItemsCount - 4
        }.collect { nearEnd -> if (nearEnd && vm.loadedKey == requestKey) load(false) }
    }
    val scrolled by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 6 } }
    val picks by remember { derivedStateOf {
        panel?.rows.orEmpty().flatMap { row ->
            selected[row.type].orEmpty().mapNotNull { id ->
                row.items.firstOrNull { it.id == id }?.name
            }
        }
    } }
    val metrics = LocalLayoutMetrics.current
    val cols = metrics.posterCols
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val edge = if (filterMode) metrics.editorialPadding else metrics.pagePadding
    val gap = when {
        !filterMode -> 10.dp
        metrics.widthDp < 360 -> 8.dp
        metrics.widthDp < 600 -> 11.dp
        else -> 14.dp
    }
    DSPage(glow = !filterMode && !scrolled) {
        LazyVerticalGrid(GridCells.Fixed(cols), Modifier.fillMaxSize().statusBarsPadding(), state = grid,
            contentPadding = PaddingValues(start = edge, end = edge, bottom = rootBottomInset()),
            horizontalArrangement = Arrangement.spacedBy(gap)) {
            item("tabs", full, "tabs") {
                CategoryHeader(
                    filtering = filterMode,
                    sources = if (filterMode) filterPlugins else rankPlugins,
                    current = if (filterMode) activeFilterPlugin else activeRankPlugin,
                    onSource = { id ->
                        if (id != activeId) {
                            if (filterMode) chooseFilterSource(id)
                            else { selectedRankPluginId = id; rankCats.clear() }
                        }
                    },
                    onSwitch = { filterMode = !filterMode },
                    onBack = onBack,
                    onSearch = onSearch,
                )
            }
            val count = items.size
            if (!filterMode) {
                if (rankPlugins.isEmpty()) {
                    item("emptyPlugins", full, "empty") {
                        Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            EmptyState("暂未安装片源插件", note = "App 不再内置第三方片源，请先到「我的 → 插件」安装视频或短剧插件。", icon = Icons.Rounded.FilterList)
                            GlassButton("前往插件管理") { go("plugins") }
                        }
                    }
                } else {
                    stickyHeader(key = "rankhead", contentType = "rankhead") {
                        Column(Modifier.fillMaxWidth().background(c.bg)) {
                            if (rankGroups.isNotEmpty()) {
                                SegmentedTabs(rankGroups, if (selectedGroup in rankGroups) selectedGroup else rankGroups.first(), { it }, { g ->
                                    selectedGroup = g
                                    val eff = effectiveRankCats
                                    val subs = if (eff.any { !it.group.isNullOrBlank() }) eff.filter { it.group?.trim() == g } else eff.filter { it.name.startsWith("$g·") }
                                    if (subs.isNotEmpty()) selectedCatId = subs.first().id
                                }, Modifier.padding(top = 22.dp))
                            }
                            if (visibleRankSubs.isNotEmpty()) {
                                ChipRow(visibleRankSubs, activeRankCat ?: visibleRankSubs.first(), { shortLabel(it) }, { selectedCatId = it.id }, start = 0.dp, modifier = Modifier.padding(top = if (rankGroups.isEmpty()) 18.dp else 12.dp))
                            }
                            Spacer(Modifier.height(18.dp))
                        }
                    }
                    if (count > 0) {
                        item("top3", full, "top3") {
                            val topCount = minOf(count, 3)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                for (i in 0 until topCount) {
                                    Box(Modifier.weight(1f)) { PosterCell(items[i], i + 1, onOpen = onOpenDetail) }
                                }
                                repeat(3 - topCount) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    items((count - 3).coerceAtLeast(0), key = { items[it + 3].seriesId }, span = { full() }, contentType = { "rank" }) { i ->
                        Column(Modifier.padding(top = if (i == 0) 12.dp else 0.dp)) {
                            if (i > 0) Hairline()
                            RankRow(items[i + 3], i + 4, onOpenDetail)
                        }
                    }
                    if (count == 0 && err == null && (loading || vm.loadedKey == null)) {
                        items(cols, key = { "skeleton$it" }, contentType = { "skeleton" }) { PosterSkeleton(Modifier.padding(bottom = 12.dp)) }
                        items(5, key = { "rowSkeleton$it" }, span = { full() }, contentType = { "rowSkeleton" }) { RowSkeleton(thumb = 62.dp) }
                    }
                }
            } else {
                if (checked && filterPlugins.isEmpty()) {
                    item("emptyFilterPlugins", full, "empty") {
                        Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            EmptyState("暂无支持筛选找片的插件", note = "安装支持多维筛选（filterPanel）的插件后即可在此按题材找片。", icon = Icons.Rounded.FilterList)
                            GlassButton("前往插件管理") { go("plugins") }
                        }
                    }
                } else {
                    val currentPanel = panel
                    if (currentPanel == null) {
                        item("panel", full, "panel") {
                            if (panelErr != null) ErrorState("筛选条件加载失败", note = panelErr) { panelRetry++ }
                            else SkeletonBlock(Modifier.fillMaxWidth().height(230.dp), 20.dp)
                        }
                    } else {
                        if (err == null || count > 0) {
                            item("viewfinder", full, "viewfinder") {
                                CategoryViewfinder(items, vm.frame.intValue, loading,
                                    onStep = { shift -> vm.frame.intValue = (vm.frame.intValue + shift).mod(count) },
                                    onReset = ::resetAll, onOpen = onOpenDetail)
                            }
                        }
                        stickyHeader(key = "filters", contentType = "filters") { headerIndex ->
                            val pinned by remember(grid, headerIndex) { derivedStateOf { grid.firstVisibleItemIndex >= headerIndex } }
                            CategoryFilters(picks, currentPanel.rows.isNotEmpty(), pinned,
                                onTop = { scope.launch { grid.scrollToItem(0) } }, onExpand = { showFilters = true })
                        }
                    }
                    items(count, key = { items[it].seriesId }, contentType = { "poster" }) { i ->
                        val s = items[i]
                        PosterCell(s, null, s.tags.take(2).joinToString(" · ").ifEmpty { null }, onOpenDetail, Modifier.padding(bottom = 16.dp))
                    }
                    if (count == 0 && loading) items(cols * 2, key = { "skeleton$it" }, contentType = { "skeleton" }) { PosterSkeleton(Modifier.padding(bottom = 16.dp)) }
                }
            }
            item("footer", full, "footer") {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    when {
                        err != null && items.isEmpty() -> ErrorState("加载失败", note = err) {
                            if (vm.loadedKey == null) panelRetry++ else load(true)
                        }
                        loading -> if (items.isNotEmpty()) GlassSpinner(size = 24.dp)
                        err != null -> GlassTextButton("$err · 点击重试", color = c.secondary, fontSize = 13.sp) { load(false) }
                        !hasMore && items.isNotEmpty() -> Text("没有更多了", color = c.tertiary, fontSize = 12.sp)
                    }
                }
            }
        }
        if (!filterMode && scrolled) {
            Box(Modifier.statusBarsPadding().fillMaxWidth().height(24.dp)
                .background(remember(c.bg) { Brush.verticalGradient(0f to c.bg, 0.42f to c.bg, 1f to c.bg.copy(alpha = 0f)) }))
        }
    }
    if (showFilters) {
        val noMatches = panel != null && !loading && err == null && items.isEmpty()
        val resultLabel = when {
            noMatches -> "暂无匹配影片"
            panel == null || loading || hasMore || err != null -> "查看片单"
            else -> "查看 " + items.size + " 部"
        }
        CategoryFilterSheet(panel, selected, ::selectOption, ::resetAll, resultLabel, !noMatches) { showFilters = false }
    }
}

/** Grid / shelf cell (`.cell`): poster + 14 sp title + 12 sp subtitle. */
@Composable
internal fun PosterCell(s: HGSeries, rank: Int?, subtitle: String? = null, onOpen: (String) -> Unit, modifier: Modifier = Modifier, artwork: Modifier = Modifier) {
    val c = IdjThemeColors
    Column(modifier.pressClick(0.97f, label = s.title) {
        com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
        onOpen(s.seriesId)
    }) {
        PosterArt(s.cover, Modifier.fillMaxWidth().aspectRatio(3f / 4f).then(artwork), rank = rank, badge = HomeFmt.progress(s)?.let { DS.spaced(it) })
        Text(s.title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
        val sub = subtitle ?: if (s.playCount > 0) DS.count(s.playCount) + "热度" else HomeFmt.meta(s)
        if (sub.isNotEmpty()) Text(sub, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Ranked row from #4 (`.rrow`): numeral · 62×84 poster · title, tags, episodes + heat. */
@Composable
internal fun RankRow(s: HGSeries, rank: Int, onOpen: (String) -> Unit) {
    val c = IdjThemeColors
    Row(Modifier.fillMaxWidth().pressClick(0.98f, label = s.title) {
        com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
        onOpen(s.seriesId)
    }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) { RankNumeral(rank) }
        Box(Modifier.size(62.dp, 84.dp).clip(RoundedCornerShape(9.dp)).background(c.glass)) {
            AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f)) {
            Text(s.title, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val tags = (s.tags + if (s.isNew) listOf("新剧") else emptyList()).take(3)
            if (tags.isNotEmpty()) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) { tags.forEach { DSTag(it) } }
            Row(Modifier.padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                HomeFmt.progress(s)?.let { Text(DS.spaced(it), color = c.secondary, fontSize = 12.sp) }
                if (s.playCount > 0) {
                    Icon(Icons.Rounded.LocalFireDepartment, null, Modifier.size(12.dp), tint = c.accentWarm)
                    Text(DS.count(s.playCount), color = c.accentWarm, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Board grids (BoardScreen) use the same redesigned cell. */
@Composable
internal fun NumberedPosterCell(s: HGSeries, rank: Int?, onOpen: (String) -> Unit) =
    PosterCell(s, rank, null, onOpen, Modifier.padding(bottom = 16.dp), Modifier.videoPosterTransition(s.seriesId))


class CategoryState(savedState: androidx.lifecycle.SavedStateHandle) : androidx.lifecycle.ViewModel() {
    val scope get() = viewModelScope
    val filterMode = mutableStateOf(true)
    val rankPluginId = mutableStateOf("")
    val filterPluginId = mutableStateOf(savedState.get<String>("source").orEmpty())
    val frame = mutableIntStateOf(0)
    val selectedGroup = mutableStateOf("")
    val selectedCatId = mutableStateOf("")
    val rankCats = androidx.compose.runtime.mutableStateListOf<com.iduanju.jiebudiao.core.cms.CMSCategory>()
    val panel = mutableStateOf<HGPanel?>(null)
    val panels = android.util.LruCache<String, HGPanel>(8)
    var filterKey: String? = null
    var rankKey: String? = null
    var request: kotlinx.coroutines.Job? = null
    val panelErr = mutableStateOf<String?>(null)
    val selected = androidx.compose.runtime.mutableStateMapOf<String, List<String>>()
    val items = androidx.compose.runtime.mutableStateListOf<HGSeries>()
    val nextOffset = androidx.compose.runtime.mutableIntStateOf(0)
    var nextPage = 1
    val session = mutableStateOf<String?>(null)
    val hasMore = mutableStateOf(false)
    val loading = mutableStateOf(false)
    val err = mutableStateOf<String?>(null)
    val gen = androidx.compose.runtime.mutableIntStateOf(0)
    var loadedKey by mutableStateOf<List<String?>?>(null)
    val grid = androidx.compose.foundation.lazy.grid.LazyGridState()
}
