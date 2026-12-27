package com.iduanju.jiebudiao.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.cms.CMSCategory
import com.iduanju.jiebudiao.core.cms.CMSSite
import com.iduanju.jiebudiao.core.cms.MacCMS
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * In-memory feed cache so navigating into DetailScreen and pressing Back never re-fetches the site/plugin
 * from scratch or loses the selected category and scroll position. Pull-to-refresh clears and reloads.
 */
internal object FeedGridCache {
    class Bucket(
        val items: MutableList<HGSeries> = mutableListOf(),
        var page: Int = 1,
        var hasMore: Boolean = true,
        var loaded: Boolean = false,
        var firstIndex: Int = 0,
        var firstOffset: Int = 0,
    )
    val categories = java.util.concurrent.ConcurrentHashMap<String, List<Pair<String, String>>>()
    val catTrees = java.util.concurrent.ConcurrentHashMap<String, List<CMSCategory>>()
    val selectedTab = java.util.concurrent.ConcurrentHashMap<String, Int>()
    val selectedPath = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    /** Per source+parent: last child the user picked, restored when switching back. */
    val selectedChild = java.util.concurrent.ConcurrentHashMap<String, String>()
    val buckets = java.util.concurrent.ConcurrentHashMap<String, Bucket>()
    /** Per-key invalidation generation; composables key `remember` on it so a stale bucket is dropped. */
    private val generations = java.util.concurrent.ConcurrentHashMap<String, Int>()

    fun bucket(key: String, cat: String): Bucket = buckets.computeIfAbsent("$key|$cat") { Bucket() }

    fun generation(key: String): Int = generations[key] ?: 0

    /** A plugin update invalidates its feed cache only when a previous version exists and differs. */
    fun shouldInvalidate(prevVersion: String?, newVersion: String): Boolean =
        prevVersion != null && prevVersion != newVersion

    /**
     * Drops every cached entry of one plugin (categories, tree, selection, child picks and page
     * buckets) and bumps its generation, so the next composition gets a fresh `loaded = false`
     * bucket and reloads categories through the empty-cat path. Other plugins are untouched.
     */
    fun invalidate(pluginId: String) {
        val key = "plugin:$pluginId"
        categories.remove(key)
        catTrees.remove(key)
        selectedTab.remove(key)
        selectedPath.remove(key)
        val prefix = "$key|"
        selectedChild.keys.filter { it.startsWith(prefix) }.forEach { selectedChild.remove(it) }
        buckets.keys.filter { it.startsWith(prefix) }.forEach { buckets.remove(it) }
        generations.compute(key) { _, v -> (v ?: 0) + 1 }
    }
}

/** iOS HomeFeedPage for `.site(cms)`. */
@Composable
fun SiteFeedPage(site: CMSSite, onOpen: (String) -> Unit, isPrimary: Boolean = false) {
    LaunchedEffect(site.key) {
        if (site.categories.isEmpty()) {
            val categories = withContext(Dispatchers.IO) { runCatching { MacCMS.fetchCategories(site.api) }.getOrNull() }
            if (!categories.isNullOrEmpty()) IdjApp.instance.cms.cacheCategories(site.key, categories)
        }
    }
    val cats = remember(site.categories) { listOf("" to "最新") + site.categories.map { it.id to it.name } }
    FeedGrid("cms:" + site.key, cats, { cat, page ->
        val o = MacCMS.fetch(site.api, buildMap { put("ac", "detail"); put("pg", page.toString()); if (cat.isNotEmpty()) put("t", cat) })
        if (cat.isEmpty() && page == 1) MacCMS.parseCategories(o).takeIf { it.isNotEmpty() }?.let { IdjApp.instance.cms.cacheCategories(site.key, it) }
        MacCMS.page(o, site.key, page)
    }, onOpen, isPrimary = isPrimary, showHero = !site.adult)
}

/** iOS HomeFeedPage for `.site(plugin)` (JSVideoProvider): 推荐 + the categories `home()` returned. */
@Composable
fun PluginFeedPage(
    p: com.iduanju.jiebudiao.plugin.PluginStore.Installed,
    onOpen: (String) -> Unit,
    isPrimary: Boolean = false,
    onPlayLive: ((String) -> Unit)? = null,
) {
    val cacheKey = "plugin:" + p.id
    val generation = FeedGridCache.generation(cacheKey)
    var cats by remember(p.id, p.version) { mutableStateOf(FeedGridCache.categories[cacheKey] ?: listOf("" to "推荐")) }
    var catTree by remember(p.id, p.version) { mutableStateOf(FeedGridCache.catTrees[cacheKey] ?: emptyList()) }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    FeedGrid(cacheKey, cats, { cat, page ->
        val v = IdjApp.instance.plugins.video(p.id)
        try {
            val r = v.list(cat, page)
            if (cat.isEmpty()) v.categories.takeIf { it.isNotEmpty() }?.let { cs ->
                val list = if (cs.any { it.isHome }) cs.map { it.id to it.name } else listOf("" to "推荐") + cs.map { it.id to it.name }
                mainHandler.post {
                    if (generation != FeedGridCache.generation(cacheKey)) return@post
                    FeedGridCache.categories[cacheKey] = list
                    FeedGridCache.catTrees[cacheKey] = cs
                    cats = list
                    catTree = cs
                }
            }
            r
        } catch (e: com.iduanju.jiebudiao.core.plugin.PluginException) { throw Exception(e.friendly) }
    }, onOpen, isPrimary = isPrimary, showHero = !p.adult, catTree = catTree,
        liveSource = IdjApp.instance.settings.displayLabel(cacheKey, p.name), onPlayLive = onPlayLive)
}

/** Last child the user picked under [parent], remembered per source so switching back restores it. */
private fun rememberedChild(key: String, parent: CMSCategory): CMSCategory? {
    val id = FeedGridCache.selectedChild["$key|${parent.id}"] ?: return null
    return parent.children.firstOrNull { it.id == id }
}

/**
 * Children to auto-open below a group-only node: the remembered child, else the first one,
 * descending while those children are themselves group-only. Stops at a selectable node or the depth cap.
 */
private fun autoChildChain(key: String, node: CMSCategory, room: Int): List<CMSCategory> {
    val out = mutableListOf<CMSCategory>()
    var cur = node
    while (cur.children.isNotEmpty() && out.size < room) {
        val next = rememberedChild(key, cur) ?: cur.children.first()
        out.add(next)
        cur = next
        if (next.selectable) break
    }
    return out
}

/**
 * Resolve a saved id path to the displayed chain (host cap 3 levels). A group-only node
 * (`selectable = false`) always resolves down to a loadable child so the page never goes blank.
 */
private fun resolveCatPath(key: String, tree: List<CMSCategory>, saved: List<String>): List<CMSCategory> {
    if (tree.isEmpty() || saved.isEmpty()) return emptyList()
    val out = mutableListOf<CMSCategory>()
    var level: List<CMSCategory> = tree
    for (depth in 0 until CMSCategory.MAX_CATEGORY_DEPTH) {
        val node = level.firstOrNull { it.id == saved.getOrNull(depth) } ?: break
        out.add(node)
        if (node.children.isEmpty()) break
        if (!node.selectable) {
            out.addAll(autoChildChain(key, node, CMSCategory.MAX_CATEGORY_DEPTH - out.size))
            break
        }
        val deeper = saved.getOrNull(depth + 1) ?: break
        level = node.children
        if (level.none { it.id == deeper }) break
    }
    return out
}

/**
 * New saved path after tapping [node] under [ancestors]:
 * leaf or selectable node loads itself; a group-only node expands and auto-selects a child.
 */
private fun selectCatPath(key: String, ancestors: List<CMSCategory>, node: CMSCategory): List<String> {
    val base = ancestors + node
    val path = if (node.children.isEmpty() || node.selectable) base
        else base + autoChildChain(key, node, CMSCategory.MAX_CATEGORY_DEPTH - base.size)
    path.getOrNull(path.size - 2)?.let { parent -> FeedGridCache.selectedChild["$key|${parent.id}"] = path.last().id }
    return path.map { it.id }
}

/** 最新/推荐 + category chips, 3-column poster grid with in-memory cache, pull-to-refresh, and paging. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FeedGrid(
    key: String, cats: List<Pair<String, String>>,
    load: (String, Int) -> com.iduanju.jiebudiao.core.hongguo.HGPage,
    onOpen: (String) -> Unit, isPrimary: Boolean = false, showHero: Boolean = false,
    catTree: List<CMSCategory> = emptyList(), liveSource: String = "", onPlayLive: ((String) -> Unit)? = null,
) {
    val c = IdjThemeColors
    val scope = rememberCoroutineScope()
    var sel by remember(key) { mutableIntStateOf((FeedGridCache.selectedTab[key] ?: 0).coerceIn(0, (cats.size - 1).coerceAtLeast(0))) }
    val safeSel = sel.coerceIn(0, (cats.size - 1).coerceAtLeast(0))
    // Adaptive categories: plugins may nest children (host caps at 3 levels); flat cats remain the fallback.
    val treeMode = catTree.any { it.children.isNotEmpty() }
    var selPath by remember(key) { mutableStateOf(FeedGridCache.selectedPath[key] ?: emptyList()) }
    val adaptivePath = remember(catTree, selPath) { if (treeMode) resolveCatPath(key, catTree, selPath) else emptyList() }
    fun applyPath(p: List<String>) {
        selPath = p
        FeedGridCache.selectedPath[key] = p
    }
    val activeCat = if (treeMode) adaptivePath.lastOrNull()?.id ?: "" else cats.getOrNull(safeSel)?.first ?: ""
    val isHomeCat = if (treeMode) adaptivePath.isEmpty() else safeSel == 0
    // Generation in the key: after a plugin update invalidates the cache this yields a fresh
    // loaded=false bucket (and bind re-seeds the ViewModel), so the empty-cat load below refetches
    // categories and the existing write-back refreshes cats/catTree.
    val cacheGeneration = FeedGridCache.generation(key)
    val bucket = remember(key, activeCat, cacheGeneration) { FeedGridCache.bucket(key, activeCat) }
    val vm: FeedGridViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "feedgrid-$key")
    remember(vm, bucket) { vm.bind(bucket) }
    val items = vm.items
    val loading = vm.loading
    val refreshing = vm.refreshing
    val error = vm.error
    val verify = vm.verify
    // One scroll position per category; the chip row keeps its own across them.
    val grid = rememberSaveable(key, activeCat, cacheGeneration, saver = LazyGridState.Saver) { LazyGridState(bucket.firstIndex, bucket.firstOffset) }
    val chips = rememberLazyListState()
    val chips2 = rememberLazyListState()
    val chips3 = rememberLazyListState()
    ReportScrolled(grid)

    DisposableEffect(key, activeCat, grid) {
        onDispose {
            bucket.firstIndex = grid.firstVisibleItemIndex
            bucket.firstOffset = grid.firstVisibleItemScrollOffset
        }
    }

    suspend fun more(reset: Boolean = false) = vm.more(bucket, load, activeCat, reset)
    LaunchedEffect(key, activeCat, bucket) {
        if (!bucket.loaded && items.isEmpty()) more()
    }
    val nearEnd by remember(grid) { derivedStateOf { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= grid.layoutInfo.totalItemsCount - 6 } }
    LaunchedEffect(bucket, nearEnd, items.size) { if (nearEnd && items.isNotEmpty() && error == null) more() }

    val metrics = LocalLayoutMetrics.current
    var liveList by rememberSaveable(key) { mutableStateOf(false) }
    val liveDesk = onPlayLive != null && showHero && items.size >= 4
    val sideDesk = liveDesk && items.size > 4 && metrics.widthDp >= 840 && metrics.heightDp >= 600
    val category = adaptivePath.lastOrNull()?.name ?: cats.getOrNull(safeSel)?.second.orEmpty()
    val cols = when {
        onPlayLive == null -> metrics.posterCols
        sideDesk -> if (liveList) 1 else 2
        liveList -> metrics.listCols
        else -> metrics.wideCardCols
    }
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val hasCategoryRow = treeMode || cats.size > 1
    Column(Modifier.fillMaxSize()) {
        if (hasCategoryRow) {
            Column(Modifier.fillMaxWidth().homeHeaderMotion().padding(horizontal = metrics.pagePadding).padding(top = homeCategoryTopGap(), bottom = HomeHeaderSpacing.categoryToContent)) {
                if (treeMode) {
                    // Plugin-provided isHome node replaces the synthetic 推荐 chip (same rule as flat mode).
                    val homeNode = catTree.firstOrNull { it.isHome }
                    val tree0 = catTree.filterNot { it.isHome }
                    val level0 = listOf("" to (homeNode?.name ?: "推荐")) + tree0.map { it.id to it.name }
                    val sel0 = if (adaptivePath.isEmpty() || adaptivePath[0].isHome) 0 else (tree0.indexOfFirst { it.id == adaptivePath[0].id } + 1).coerceAtLeast(1)
                    CategoryChips(level0, sel0, chips) { i ->
                        applyPath(if (i == 0) emptyList() else selectCatPath(key, emptyList(), tree0[i - 1]))
                    }
                    val lvl1Parent = adaptivePath.getOrNull(0)
                    if (lvl1Parent != null && lvl1Parent.children.isNotEmpty()) {
                        val sel1 = adaptivePath.getOrNull(1)?.let { n -> lvl1Parent.children.indexOfFirst { it.id == n.id } } ?: -1
                        CategoryChips(lvl1Parent.children.map { it.id to it.name }, sel1, chips2) { j ->
                            applyPath(selectCatPath(key, adaptivePath.take(1), lvl1Parent.children[j]))
                        }
                    }
                    val lvl2Parent = adaptivePath.getOrNull(1)
                    if (lvl2Parent != null && lvl2Parent.children.isNotEmpty()) {
                        val sel2 = adaptivePath.getOrNull(2)?.let { n -> lvl2Parent.children.indexOfFirst { it.id == n.id } } ?: -1
                        CategoryChips(lvl2Parent.children.map { it.id to it.name }, sel2, chips3) { k ->
                            applyPath(selectCatPath(key, adaptivePath.take(2), lvl2Parent.children[k]))
                        }
                    }
                } else {
                    CategoryChips(cats, safeSel, chips) { i ->
                        sel = i
                        FeedGridCache.selectedTab[key] = i
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            GlassPullToRefresh(
                isRefreshing = refreshing,
                onRefresh = { vm.launch { more(reset = true) } },
                modifier = Modifier.fillMaxSize(),
            ) {
                if (sideDesk) {
                    LiveSwitchboard(items.take(4), liveSource, category, onPlayLive, onOpen,
                        Modifier.fillMaxWidth(.53f).padding(start = metrics.pagePadding, top = HomeHeaderSpacing.contentTop(hasCategoryRow)))
                }
                LazyVerticalGrid(GridCells.Fixed(cols), state = grid,
                    modifier = Modifier.align(Alignment.TopEnd).fillMaxHeight().fillMaxWidth(if (sideDesk) .47f else 1f),
                    contentPadding = PaddingValues(
                        start = metrics.pagePadding,
                        end = metrics.pagePadding,
                        top = HomeHeaderSpacing.contentTop(hasCategoryRow),
                        bottom = rootBottomInset() + 56.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (onPlayLive != null) {
                        if (liveDesk && !sideDesk) {
                            val featured = items.take(4)
                            item("live-desk", full, "live-desk") { LiveSwitchboard(featured, liveSource, category, onPlayLive, onOpen) }
                        }
                        liveRooms(items.toList(), category, liveDesk, liveList, loading, onPlayLive, onOpen,
                            onLayout = { liveList = !liveList }, onRefresh = { vm.launch { more(reset = true) } })
                    } else {
                        val heroVisible = showHero && isHomeCat && items.size >= 5
                        val gridItems = if (heroVisible) items.drop(5) else items
                        if (heroVisible) item("hero", full, "hero") {
                            PosterHero(category, items.take(5), onOpen, horizontalPadding = 0.dp)
                        }
                        if (isPrimary && isHomeCat) {
                            val watching = IdjApp.instance.library.continueWatching.take(10)
                            if (watching.isNotEmpty()) item("watching", full, "watching") {
                                Box(Modifier.padding(vertical = 6.dp)) { ContinueRow(watching, onOpen) }
                            }
                        }
                        items(gridItems, key = { it.seriesId }, contentType = { "poster" }) { HomePosterCard(it, onOpen) }
                    }
                    if (items.isEmpty()) {
                        val v = verify
                        when {
                            v != null -> item("state", full, "state") { com.iduanju.jiebudiao.huangguo.VerifyRequiredState(v) { vm.launch { more() } } }
                            error != null -> item("state", full, "state") { ErrorState("加载失败", note = error) { vm.launch { more() } } }
                            loading || !bucket.loaded -> items(cols * 3, key = { "skeleton$it" }, contentType = { "skeleton" }) {
                                if (onPlayLive == null) PosterSkeleton() else PosterSkeleton(aspect = 16f / 9f)
                            }
                            onPlayLive != null -> item("state", full, "state") {
                                EmptyState("这里还没有开播的房间", note = "$liveSource · $category", actionText = "刷新") {
                                    vm.launch { more(reset = true) }
                                }
                            }
                            else -> item("state", full, "state") {
                                EmptyState("该分类暂无内容", note = "部分采集站的父分类不直接提供资源，请选择动作片、国产剧等具体分类。", icon = Icons.Rounded.VideoLibrary)
                            }
                        }
                    } else item("footer", full, "footer") {
                        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            val v = verify
                            when {
                                loading && !refreshing -> GlassSpinner(size = 24.dp)
                                v != null -> com.iduanju.jiebudiao.huangguo.VerifyRequiredState(v) { vm.launch { more() } }
                                error != null -> GlassTextButton(error + " · 点击重试", color = c.secondary, fontSize = 13.sp) { vm.launch { more() } }
                            }
                        }
                    }
                }
            }
            val showBackToTop by remember(grid, cols) {
                derivedStateOf {
                    grid.firstVisibleItemIndex >= cols * 2 || (grid.firstVisibleItemIndex > 0 && grid.firstVisibleItemScrollOffset > 280)
                }
            }
            Column(
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = rootBottomInset()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AnimatedVisibility(
                    visible = showBackToTop,
                    enter = fadeIn() + scaleIn(initialScale = 0.85f),
                    exit = fadeOut() + scaleOut(targetScale = 0.85f),
                ) {
                    BackToTopDisc(Modifier.testTag("home.dynamic.backToTop")) {
                        scope.launch { grid.animateScrollToItem(0) }
                    }
                }
                if (onPlayLive == null) RefreshDisc(refreshing, !loading, Modifier) {
                    scope.launch { grid.animateScrollToItem(0) }
                    vm.launch { more(reset = true) }
                }
            }
        }
    }
}

/** Module chips of a site / plugin; the selected one is scrolled into view. */
@Composable
private fun CategoryChips(cats: List<Pair<String, String>>, selected: Int, state: LazyListState, onSelect: (Int) -> Unit) {
    LaunchedEffect(selected) {
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.isEmpty() || selected <= visible.first().index || selected >= visible.last().index) state.animateScrollToItem((selected - 1).coerceAtLeast(0))
    }
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        itemsIndexed(cats, contentType = { _, _ -> "chip" }) { i, (_, name) -> OptionChip(name, i == selected, minHeight = 34.dp) { onSelect(i) } }
    }
}

/** Floating 返回顶部 disc (iOS `home.dynamic.backToTop`). */
@Composable
internal fun BackToTopDisc(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(46.dp).ymControlSurface(CircleShape, floating = true)
            .pressClick(0.92f, true, "返回顶部", onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.VerticalAlignTop, null, Modifier.size(20.dp), tint = IdjThemeColors.text)
    }
}

/** Floating 刷新 disc (iOS `home.dynamic.refresh`). */
@Composable
private fun RefreshDisc(refreshing: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(46.dp).ymControlSurface(CircleShape, floating = true)
            .pressClick(0.92f, enabled, "刷新列表", onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (refreshing) GlassSpinner(size = 20.dp, stroke = 2.dp)
        else Icon(Icons.Rounded.Refresh, null, Modifier.size(20.dp), tint = IdjThemeColors.text)
    }
}
