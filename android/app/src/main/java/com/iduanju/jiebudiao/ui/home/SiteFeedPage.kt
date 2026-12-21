package com.iduanju.jiebudiao.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.cms.CMSCategory
import com.iduanju.jiebudiao.core.cms.CMSSite
import com.iduanju.jiebudiao.core.cms.MacCMS
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.ui.LocalChromeHeaderHeight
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
fun PluginFeedPage(p: com.iduanju.jiebudiao.plugin.PluginStore.Installed, onOpen: (String) -> Unit, isPrimary: Boolean = false) {
    val cacheKey = "plugin:" + p.id
    var cats by remember(p.id, p.version) { mutableStateOf(FeedGridCache.categories[cacheKey] ?: listOf("" to "推荐")) }
    var catTree by remember(p.id, p.version) { mutableStateOf(FeedGridCache.catTrees[cacheKey] ?: emptyList()) }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    FeedGrid(cacheKey, cats, { cat, page ->
        val v = IdjApp.instance.plugins.video(p.id)
        try {
            val r = v.list(cat, page)
            if (cat.isEmpty()) v.categories.takeIf { it.isNotEmpty() }?.let { cs ->
                val list = if (cs.any { it.isHome }) cs.map { it.id to it.name } else listOf("" to "推荐") + cs.map { it.id to it.name }
                FeedGridCache.categories[cacheKey] = list
                FeedGridCache.catTrees[cacheKey] = cs
                // Never mutate Compose snapshot state from Dispatchers.IO.
                mainHandler.post { if (cats != list) cats = list; if (catTree != cs) catTree = cs }
            }
            r
        } catch (e: com.iduanju.jiebudiao.core.plugin.PluginException) { throw Exception(e.friendly) }
    }, onOpen, isPrimary = isPrimary, showHero = !p.adult, catTree = catTree)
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

/** 最新/推荐 + category text tabs, landscape-card grid ([LayoutMetrics.posterCols]: 2 on phones) with in-memory cache, pull-to-refresh, and paging. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FeedGrid(key: String, cats: List<Pair<String, String>>, load: (String, Int) -> com.iduanju.jiebudiao.core.hongguo.HGPage, onOpen: (String) -> Unit, isPrimary: Boolean = false, showHero: Boolean = false, catTree: List<CMSCategory> = emptyList()) {
    val headerHeight = LocalChromeHeaderHeight.current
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
    ReportScrolled(grid)
    // Tap-首页-again scroll-to-top; re-registers when a category switch
    // swaps the grid state object. FeedGrid is shared by 采集站, plugin
    // grid pages, and 红果/黄果/AI pages, so all of them register here.
    RegisterFeedScrollToTop(grid)

    DisposableEffect(key, activeCat, grid) {
        onDispose {
            bucket.firstIndex = grid.firstVisibleItemIndex
            bucket.firstOffset = grid.firstVisibleItemScrollOffset
        }
    }

    suspend fun more(reset: Boolean = false) = vm.more(load, activeCat, reset)
    LaunchedEffect(key, activeCat, bucket) {
        if (!bucket.loaded && items.isEmpty()) more()
    }
    val nearEnd by remember(grid) { derivedStateOf { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= grid.layoutInfo.totalItemsCount - 6 } }
    LaunchedEffect(nearEnd, items.size) { if (nearEnd && items.isNotEmpty()) more() }

    // posterCols is 2 on phones (group1); no hardcoded column count here.
    val metrics = LocalLayoutMetrics.current
    val cols = metrics.posterCols
    // One margin line for hero, two-column cards and the category tabs:
    // LayoutMetrics.pagePadding, the same mechanism as the rest of the
    // home feed (22dp Compact / 24dp Medium / 28dp Expanded) — no
    // screen-width percentage, so every element sits on the 22dp line
    // on phones.
    val gutter = metrics.pagePadding
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    // Category text tabs as a sticky overlay strip: the whole 1-3 row block
    // translates up under the status bar with the chrome progress and
    // stays clickable there (ChromeCollapsingOverlayStrip). Fixed height
    // reserved once in the grid's top contentPadding, never changed by
    // progress, so the first grid row is not covered once sticky and
    // nothing jumps. One EditorialTextTabs row is a fixed 48dp; the
    // measured row height replaces the estimate after first layout so
    // adding a tree level never jumps the grid. The 0.75dp hairline
    // under the strip is reserved on top of the rows.
    val stripRows = when {
        treeMode -> 1 +
            (if (adaptivePath.getOrNull(0)?.children?.isNotEmpty() == true) 1 else 0) +
            (if (adaptivePath.getOrNull(1)?.children?.isNotEmpty() == true) 1 else 0)
        cats.size > 1 -> 1
        else -> 0
    }
    var chipRowHeight by remember { mutableStateOf(48.dp) }
    val stripHairline = 0.75.dp
    val reservedStrip = if (stripRows > 0) chipRowHeight * stripRows + stripHairline else 0.dp
    Box(Modifier.fillMaxSize()) {
        GlassPullToRefresh(
            isRefreshing = refreshing,
            onRefresh = { vm.launch { more(reset = true) } },
            modifier = Modifier.fillMaxSize(),
            topInset = headerHeight + reservedStrip,
        ) {
            LazyVerticalGrid(GridCells.Fixed(cols), state = grid, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = gutter, top = headerHeight + reservedStrip, end = gutter, bottom = rootBottomInset() + 56.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val heroVisible = showHero && isHomeCat && items.size >= 5
                val gridItems = if (heroVisible) items.drop(5) else items
                if (heroVisible) item("hero", full, "hero") {
                    // Zero own padding: the grid gutter already puts the
                    // hero edge on the same margin line as the cards.
                    PosterHero(adaptivePath.lastOrNull()?.name ?: cats.getOrNull(safeSel)?.second ?: "", items.take(5), onOpen, horizontalPadding = 0.dp)
                }
                if (isPrimary && isHomeCat) {
                    val watching = IdjApp.instance.library.continueWatching.take(10)
                    if (watching.isNotEmpty()) item("watching", full, "watching") {
                        Box(Modifier.padding(vertical = 6.dp)) { ContinueRow(watching, onOpen) }
                    }
                }
                items(gridItems, key = { it.seriesId }, contentType = { "poster" }) { HomePosterCard(it, onOpen) }
                if (items.isEmpty()) {
                    val v = verify
                    when {
                        v != null -> item("state", full, "state") { com.iduanju.jiebudiao.huangguo.VerifyRequiredState(v) { vm.launch { more() } } }
                        error != null -> item("state", full, "state") { ErrorState("加载失败", note = error) { vm.launch { more() } } }
                        loading || !bucket.loaded -> items(cols * 3, key = { "skeleton$it" }, contentType = { "skeleton" }) { PosterSkeleton() }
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
                            error != null -> GlassTextButton(error!! + " · 点击重试", color = c.secondary, fontSize = 13.sp) { vm.launch { more() } }
                        }
                    }
                }
            }
        }
        if (stripRows > 0) ChromeCollapsingOverlayStrip(
            solidBackground = true,
            headerHeight = headerHeight,
            // Full-width solid plate; the tabs carry the gutter inside
            // their own content padding so scrolled posters cannot show
            // at the sides of the sticky block.
            modifier = Modifier.align(Alignment.TopStart).padding(top = headerHeight),
            onHeightChanged = { measured ->
                if (stripRows > 0) {
                    val row = (measured - stripHairline) / stripRows
                    if (row != chipRowHeight) chipRowHeight = row
                }
            },
        ) { chipsEnabled ->
            Column(Modifier.fillMaxWidth()) {
            if (treeMode) {
                Column(Modifier.fillMaxWidth()) {
                    // Plugin-provided isHome node replaces the synthetic 推荐 chip (same rule as flat mode).
                    val homeNode = catTree.firstOrNull { it.isHome }
                    val tree0 = catTree.filterNot { it.isHome }
                    val level0 = listOf("" to (homeNode?.name ?: "推荐")) + tree0.map { it.id to it.name }
                    val sel0 = if (adaptivePath.isEmpty() || adaptivePath[0].isHome) 0 else (tree0.indexOfFirst { it.id == adaptivePath[0].id } + 1).coerceAtLeast(1)
                    CategoryChips(level0, sel0, gutter, enabled = chipsEnabled) { i ->
                        applyPath(if (i == 0) emptyList() else selectCatPath(key, emptyList(), tree0[i - 1]))
                    }
                    val lvl1Parent = adaptivePath.getOrNull(0)
                    if (lvl1Parent != null && lvl1Parent.children.isNotEmpty()) {
                        val sel1 = adaptivePath.getOrNull(1)?.let { n -> lvl1Parent.children.indexOfFirst { it.id == n.id } } ?: -1
                        CategoryChips(lvl1Parent.children.map { it.id to it.name }, sel1, gutter, enabled = chipsEnabled) { j ->
                            applyPath(selectCatPath(key, adaptivePath.take(1), lvl1Parent.children[j]))
                        }
                    }
                    val lvl2Parent = adaptivePath.getOrNull(1)
                    if (lvl2Parent != null && lvl2Parent.children.isNotEmpty()) {
                        val sel2 = adaptivePath.getOrNull(2)?.let { n -> lvl2Parent.children.indexOfFirst { it.id == n.id } } ?: -1
                        CategoryChips(lvl2Parent.children.map { it.id to it.name }, sel2, gutter, enabled = chipsEnabled) { k ->
                            applyPath(selectCatPath(key, adaptivePath.take(2), lvl2Parent.children[k]))
                        }
                    }
                }
            } else {
                CategoryChips(cats, safeSel, gutter, enabled = chipsEnabled) { i ->
                    sel = i
                    FeedGridCache.selectedTab[key] = i
                }
            }
            // Hairline under the whole category strip (below the last
            // tree row), on the paper surface; reserved in reservedStrip.
            Box(Modifier.fillMaxWidth().height(stripHairline).background(c.hairline))
            }
        }
        val showBackToTop by remember(grid, cols) {
            derivedStateOf {
                grid.firstVisibleItemIndex >= cols * 2 || (grid.firstVisibleItemIndex > 0 && grid.firstVisibleItemScrollOffset > 280)
            }
        }
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = rootBottomInset() + 12.dp),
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
            RefreshDisc(refreshing, !loading, Modifier) {
                scope.launch { grid.animateScrollToItem(0) }
                vm.launch { more(reset = true) }
            }
        }
    }
}

/**
 * Category row of a site / plugin as Editorial text tabs (serif label,
 * gold selected + sliding dot, no capsule fill); each tree level is its
 * own row with the same treatment. The component owns horizontal
 * scrolling, keeps the selection in view, and pins a › arrow at the
 * right end, always resident (this round's explicit requirement,
 * replacing the old while-overflowing / no-fake-entry gate). While the
 * row overflows, tapping it scrolls a screen and at the end it flips
 * back to the start; when everything fits it stays inert — no tap
 * target, no semantics — so it never acts as a fake expand entry.
 *
 * [gutter] is the page margin line shared with hero/cards; each tab
 * label carries 14dp of its own horizontal padding inside the
 * component, so the row content padding is gutter - 14dp to land the
 * first label's text exactly on that line.
 *
 * Known interface limit (group1 component, used as landed): it coerces
 * selectedIndex into range, so a tree child row with no selection yet
 * (selected = -1, selectable parent loading itself) shows the first
 * child highlighted. Supporting -1 = none belongs to the component.
 */
@Composable
private fun CategoryChips(cats: List<Pair<String, String>>, selected: Int, gutter: Dp, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    EditorialTextTabs(
        items = cats.map { it.second },
        selectedIndex = selected,
        // Guarded callback: keyboard / accessibility activation must not
        // select while chrome-collapsed (the strip is sticky-clickable,
        // so this is belt-and-braces, same as the old chip row).
        onSelect = { i -> if (enabled) onSelect(i) },
        trailingArrow = true,
        contentPadding = PaddingValues(horizontal = (gutter - 14.dp).coerceAtLeast(0.dp)),
    )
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
