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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.cms.CMSCategory
import com.iduanju.jiebudiao.core.cms.CMSSite
import com.iduanju.jiebudiao.core.cms.MacCMS
import com.iduanju.jiebudiao.core.hongguo.HGPage
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * In-memory feed cache so navigating into DetailScreen and pressing Back never re-fetches the site/plugin
 * from scratch or loses the selected category and scroll position. Pull-to-refresh clears and reloads.
 */
internal object FeedGridCache {
    class Bucket {
        val binding = Any()
        val items = mutableStateListOf<HGSeries>()
        private val seen = HashSet<String>()
        var readers = 0
        var page = 1
        var hasMore = true
        var loaded by mutableStateOf(false)
        var firstIndex = 0
        var firstOffset = 0

        fun append(result: HGPage, nextPage: Int, reset: Boolean = false) {
            if (reset) {
                seen.clear()
                items.clear()
                firstIndex = 0
                firstOffset = 0
            }
            val fresh = result.items.filter { seen.add(it.seriesId) }
            items.addAll(fresh)
            page = nextPage
            hasMore = result.hasMore && fresh.isNotEmpty()
            loaded = true
        }
    }
    val selectedTab = mutableMapOf<String, Int>()
    val selectedPath = mutableMapOf<String, List<String>>()
    /** Per source+parent: last child the user picked, restored when switching back. */
    val selectedChild = mutableMapOf<String, String>()
    private val buckets = LinkedHashMap<String, Bucket>(32, .75f, true)
    /** Per-key invalidation generation; composables key `remember` on it so a stale bucket is dropped. */
    private val generations = mutableStateMapOf<String, Int>()

    fun bucket(key: String, cat: String): Bucket = buckets.getOrPut("$key|$cat") { Bucket() }.also {
        if (buckets.size > 32) trim(32)
    }

    fun trim(limit: Int) {
        val iterator = buckets.values.iterator()
        while (buckets.size > limit && iterator.hasNext()) {
            if (iterator.next().readers == 0) iterator.remove()
        }
    }

    fun dropInactivePages(key: String) {
        val prefix = "$key|"
        buckets.entries.removeAll { it.key.startsWith(prefix) && it.value.readers == 0 }
    }

    fun seedPluginHome(key: String, page: HGPage) {
        val home = bucket(key, "")
        if (home.loaded) return
        home.append(page, 2)
    }

    fun generation(key: String) = "$key:${HomeCacheRevision.value}:${generations[key] ?: 0}"

    fun clearAll() {
        selectedTab.clear()
        selectedPath.clear()
        selectedChild.clear()
        buckets.clear()
        generations.clear()
    }

    /**
     * Drops every cached entry of one plugin (categories, tree, selection, child picks and page
     * buckets) and bumps its generation, so the next composition gets a fresh `loaded = false`
     * bucket and reloads categories through the empty-cat path. Other plugins are untouched.
     */
    fun invalidate(key: String) {
        selectedTab.remove(key)
        selectedPath.remove(key)
        val prefix = "$key|"
        selectedChild.keys.filter { it.startsWith(prefix) }.forEach { selectedChild.remove(it) }
        buckets.keys.filter { it.startsWith(prefix) }.forEach { buckets.remove(it) }
        generations[key] = (generations[key] ?: 0) + 1
    }
}

/** iOS HomeFeedPage for `.site(cms)`. */
@Composable
fun SiteFeedPage(site: CMSSite, onOpen: (String) -> Unit, isPrimary: Boolean = false) {
    val key = "cms:${site.key}"
    val generation = FeedGridCache.generation(key)
    var homeReady by remember(generation) { mutableStateOf(FeedGridCache.bucket(key, "").loaded) }
    LaunchedEffect(generation, homeReady, site.categories.isEmpty()) {
        if (homeReady && site.categories.isEmpty() && IdjApp.instance.cms.site(site.key)?.enabled == true) {
            val categories = withContext(Dispatchers.IO) { runCatching { MacCMS.fetchCategories(site.api) }.getOrNull() }
            if (!categories.isNullOrEmpty()) IdjApp.instance.cms.cacheCategories(site.key, categories)
        }
    }
    val cats = remember(site.categories) { listOf("" to "最新") + site.categories.map { it.id to it.name } }
    FeedGrid(key, cats, { cat, page ->
        val home = cat.isEmpty() && page == 1
        try {
            check(IdjApp.instance.cms.site(site.key)?.enabled == true) { "该来源已停用或移除" }
            val result = MacCMS.fetch(site.api, buildMap { put("ac", "detail"); put("pg", page.toString()); if (cat.isNotEmpty()) put("t", cat) })
            if (home && generation == FeedGridCache.generation(key)) {
                MacCMS.parseCategories(result).takeIf { it.isNotEmpty() }?.let { IdjApp.instance.cms.cacheCategories(site.key, it) }
            }
            MacCMS.page(result, site.key, page)
        } finally {
            if (home) homeReady = true
        }
    }, onOpen, isPrimary = isPrimary, showHero = !site.adult,
        sourceLabel = IdjApp.instance.settings.displayLabel("cms:${site.key}", site.name))
}

private fun pluginCategoryLabels(tree: List<CMSCategory>): List<Pair<String, String>> = buildList {
    if (tree.none { it.isHome }) add("" to "推荐")
    tree.forEach { add(it.id to it.name) }
}

@Composable
internal fun LiveCategoryScreen(
    pluginId: String, catId: String, onBack: () -> Unit, onOpen: (String) -> Unit, onPlay: (String) -> Unit,
) {
    val app = IdjApp.instance
    val plugin = app.plugins.visible(app.cms.adultUnlocked).firstOrNull { it.id == pluginId && it.type == "live" }
    val title = plugin?.let { app.settings.displayLabel("plugin:$pluginId", it.name) } ?: "直播"
    DSPage {
        Box(Modifier.fillMaxSize().statusBarsPadding()) {
            WithScrollingHeader(header = { SecondaryBar(title, onBack, Modifier.padding(horizontal = 8.dp)) }) {
                if (plugin == null) {
                    ScrollingHeader()
                    EmptyState("该来源已停用或移除", Modifier.align(Alignment.Center))
                } else WithPluginHome(plugin) { categories ->
                    val initial = catId.takeIf { liveShelfGroup(categories) != null && categories.any { it.id == catId } }
                    PluginFeedPage(plugin, onOpen, categories, onPlayLive = onPlay, initialCatId = initial)
                }
            }
        }
    }
}

/** iOS HomeFeedPage for `.site(plugin)` (JSVideoProvider): 推荐 + the categories `home()` returned. */
@Composable
fun PluginFeedPage(
    p: com.iduanju.jiebudiao.plugin.PluginStore.Installed,
    onOpen: (String) -> Unit,
    categories: List<CMSCategory>,
    isPrimary: Boolean = false,
    onPlayLive: ((String) -> Unit)? = null,
    initialCatId: String? = null,
) {
    val cacheKey = "plugin:" + p.id
    val generation = FeedGridCache.generation(cacheKey)
    val catTree = remember(categories, initialCatId) {
        if (initialCatId == null) categories else categories.map { if (it.selectable) it else it.copy(selectable = true) }
    }
    val cats = remember(catTree) { pluginCategoryLabels(catTree) }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    FeedGrid(cacheKey, cats, { cat, page ->
        val v = IdjApp.instance.plugins.video(p.id)
        try {
            val r = v.list(cat, page)
            if (cat.isEmpty() && page == 1) {
                val tree = v.categories
                mainHandler.post {
                    if (generation != FeedGridCache.generation(cacheKey)) return@post
                    PluginEditorialCache.categories[p.id] = tree
                }
            }
            r
        } catch (e: com.iduanju.jiebudiao.core.plugin.PluginException) { throw Exception(e.friendly) }
    }, onOpen, isPrimary = isPrimary, showHero = !p.adult, catTree = catTree,
        sourceLabel = IdjApp.instance.settings.displayLabel(cacheKey, p.name), onPlayLive = onPlayLive,
        initialCatId = initialCatId,
        hasDetail = onPlayLive != null || (p.enabled && IdjApp.instance.plugins.hasCapability(p.id, "detail")))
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
        val deeper = saved.getOrNull(depth + 1)
        if (node.children.none { it.id == deeper }) {
            if (!node.selectable) out.addAll(autoChildChain(key, node, CMSCategory.MAX_CATEGORY_DEPTH - out.size))
            break
        }
        level = node.children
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
    for (index in 1 until path.size) {
        FeedGridCache.selectedChild["$key|${path[index - 1].id}"] = path[index].id
    }
    return path.map { it.id }
}

/** 最新/推荐 + category chips, 3-column poster grid with in-memory cache, pull-to-refresh, and paging. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FeedGrid(
    key: String, cats: List<Pair<String, String>>,
    load: (String, Int) -> com.iduanju.jiebudiao.core.hongguo.HGPage,
    onOpen: (String) -> Unit, isPrimary: Boolean = false, showHero: Boolean = false,
    catTree: List<CMSCategory> = emptyList(), sourceLabel: String = "", onPlayLive: ((String) -> Unit)? = null,
    hasDetail: Boolean = true, initialCatId: String? = null,
) {
    val c = IdjThemeColors
    val scope = rememberCoroutineScope()
    val cacheGeneration = FeedGridCache.generation(key)
    var sel by remember(key, cacheGeneration) { mutableIntStateOf((FeedGridCache.selectedTab[key] ?: 0).coerceIn(0, (cats.size - 1).coerceAtLeast(0))) }
    val safeSel = sel.coerceIn(0, (cats.size - 1).coerceAtLeast(0))
    // Adaptive categories: plugins may nest children (host caps at 3 levels); flat cats remain the fallback.
    val treeMode = initialCatId != null || catTree.any { it.children.isNotEmpty() }
    var selPath by if (initialCatId == null) {
        remember(key, cacheGeneration) { mutableStateOf(FeedGridCache.selectedPath[key] ?: emptyList()) }
    } else rememberSaveable(key, cacheGeneration, initialCatId) { mutableStateOf(listOf(initialCatId)) }
    val adaptivePath = remember(key, cacheGeneration, catTree, selPath) { if (treeMode) resolveCatPath(key, catTree, selPath) else emptyList() }
    fun applyPath(p: List<String>) {
        selPath = p
        if (initialCatId == null) FeedGridCache.selectedPath[key] = p
    }
    val activeCat = if (treeMode) adaptivePath.lastOrNull()?.id ?: "" else cats.getOrNull(safeSel)?.first ?: ""
    val isHomeCat = if (treeMode) adaptivePath.isEmpty() else safeSel == 0
    // Generation in the key: after a plugin update invalidates the cache this yields a fresh
    // loaded=false bucket (and bind re-seeds the ViewModel), so the empty-cat load below refetches
    // categories and the existing write-back refreshes cats/catTree.
    val bucket = remember(key, activeCat, cacheGeneration) { FeedGridCache.bucket(key, activeCat) }
    val vm: FeedGridViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "feedgrid-$key")
    remember(vm, bucket) { vm.bind(bucket) }
    val items = bucket.items.toList()
    val loading = vm.loading
    val refreshing = vm.refreshing
    val error = vm.error
    val verify = vm.verify
    // One scroll position per category; the chip row keeps its own across them.
    val grid = rememberSaveable(key, activeCat, cacheGeneration, saver = LazyGridState.Saver) {
        if (initialCatId != null) LazyGridState() else LazyGridState(bucket.firstIndex, bucket.firstOffset)
    }
    val chips = rememberLazyListState()
    val parentId = adaptivePath.getOrNull(0)?.id
    val chips2 = rememberSaveable(parentId, saver = LazyListState.Saver) { LazyListState() }
    val chips3 = rememberSaveable(parentId, adaptivePath.getOrNull(1)?.id, saver = LazyListState.Saver) { LazyListState() }
    ReportScrolled(grid)

    DisposableEffect(bucket, grid) {
        bucket.readers++
        onDispose {
            bucket.readers--
            if (initialCatId == null) {
                bucket.firstIndex = grid.firstVisibleItemIndex
                bucket.firstOffset = grid.firstVisibleItemScrollOffset
            }
        }
    }

    suspend fun more(reset: Boolean = false) = vm.more(bucket, load, activeCat, reset)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(grid, bucket, lifecycle) {
        if (!bucket.loaded) vm.launch { more() }
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                val layout = grid.layoutInfo
                val last = layout.visibleItemsInfo.lastOrNull()
                if (last != null && last.contentType != "skeleton" && last.index >= layout.totalItemsCount - 6) layout.totalItemsCount else 0
            }.collect { count ->
                if (count > 0 && bucket.items.isNotEmpty() && vm.error == null) vm.launch { more() }
            }
        }
    }

    val metrics = LocalLayoutMetrics.current
    var liveList by rememberSaveable(key) { mutableStateOf(false) }
    val liveDesk = onPlayLive != null && showHero && items.size >= LIVE_PICKS
    val sideDesk = liveDesk && items.size > LIVE_PICKS && metrics.widthDp >= 840 && metrics.heightDp >= 600
    val category = adaptivePath.lastOrNull()?.name ?: cats.getOrNull(safeSel)?.second.orEmpty()
    val cols = when {
        onPlayLive == null -> metrics.posterCols
        sideDesk -> if (liveList) 1 else 2
        liveList -> metrics.listCols
        else -> metrics.wideCardCols
    }
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val hasCategoryRow = treeMode || cats.size > 1
    val video = onPlayLive == null && showHero
    val featured = if (video && isHomeCat && items.size >= HERO_PICKS) items.subList(0, HERO_PICKS) else emptyList()
    val focus = rememberSaveable(key, cacheGeneration) { mutableStateOf<String?>(null) }
    var recommendationOffset by rememberSaveable(key, cacheGeneration) { mutableIntStateOf(0) }
    val rotateRecommendations = featured.isNotEmpty() && items.size > featured.size + 1
    val detail = onOpen.takeIf { hasDetail }
    val watching = if (isPrimary && isHomeCat && onPlayLive == null) IdjApp.instance.rememberLibrary()?.homeWatching.orEmpty() else emptyList()
    val headerArt = when {
        liveDesk && !sideDesk -> VideoHeaderArt.LIVE
        onPlayLive != null && !liveDesk && !liveList && items.isNotEmpty() -> VideoHeaderArt.LIVE_GRID
        onPlayLive != null -> VideoHeaderArt.COMPACT
        featured.isNotEmpty() -> VideoHeaderArt.FOLD
        items.isNotEmpty() || loading || !bucket.loaded -> VideoHeaderArt.POSTERS
        else -> VideoHeaderArt.COMPACT
    }
    HomeFeedFrame(headerModifier = videoCategoryBar(headerArt), header = {
        if (hasCategoryRow) {
            val inset = if (video) 0.dp else metrics.pagePadding
            Column(Modifier.fillMaxWidth().padding(horizontal = inset)
                .padding(top = if (video) 4.dp else homeCategoryTopGap(), bottom = HomeHeaderSpacing.categoryToContent)) {
                if (treeMode) {
                    // Plugin-provided isHome node replaces the synthetic 推荐 chip (same rule as flat mode).
                    val tree0 = remember(catTree, initialCatId) {
                        if (initialCatId != null) catTree else {
                            val home = CMSCategory("", catTree.firstOrNull { it.isHome }?.name ?: "推荐")
                            listOf(home) + catTree.filterNot { it.isHome }
                        }
                    }
                    val sel0 = tree0.indexOfFirst { it.id == adaptivePath.firstOrNull()?.id }.coerceAtLeast(0)
                    CategoryChips(tree0.map { it.id to it.name }, sel0, chips, video) { index ->
                        val node = tree0[index]
                        applyPath(if (node.id.isEmpty()) emptyList() else selectCatPath(key, emptyList(), node))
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
                    CategoryChips(cats, safeSel, chips, video) { i ->
                        sel = i
                        FeedGridCache.selectedTab[key] = i
                    }
                }
            }
        }
    }) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val leftPane = if (sideDesk) maxWidth * .53f else 0.dp
            GlassPullToRefresh(
                isRefreshing = refreshing,
                onRefresh = { vm.launch { more(reset = true) } },
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyVerticalGrid(GridCells.Fixed(cols), state = grid,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = metrics.pagePadding + leftPane,
                        end = metrics.pagePadding,
                        bottom = rootBottomInset() + 56.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    item("masthead", full, "masthead") {
                        ScrollingHeader(metrics.pagePadding, HomeHeaderSpacing.contentTop(hasCategoryRow) - 14.dp,
                            start = metrics.pagePadding + leftPane)
                    }
                    if (onPlayLive != null) {
                        if (liveDesk && !sideDesk) {
                            val featured = items.take(LIVE_PICKS)
                            item("live-desk", full, "live-desk") { LiveSwitchboard(featured, sourceLabel, category, onPlayLive, onOpen) }
                        }
                        liveRooms(items, category, liveDesk, liveList, loading, onPlayLive, onOpen,
                            onLayout = { liveList = !liveList }, onRefresh = { vm.launch { more(reset = true) } })
                    } else {
                        if (featured.isNotEmpty()) item("hero", full, "hero") {
                            PosterHero(featured, focus, detail, source = sourceLabel)
                        }
                        if (watching.isNotEmpty()) item("watching", full, "watching") {
                            ContinueRow(watching, onOpen, Modifier.padding(top = 6.dp))
                        }
                        val remaining = items.size - featured.size
                        val offset = if (rotateRecommendations) recommendationOffset % remaining else 0
                        if (rotateRecommendations) item("recommendations", full, "heading") {
                            HomeSectionHeader("更多推荐", "换一批") {
                                recommendationOffset = (offset + minOf(cols, remaining - 1)) % remaining
                            }
                        }
                        fun filmAt(index: Int) = items[featured.size + (offset + index) % remaining]
                        items(remaining, key = { filmAt(it).seriesId }, contentType = { "poster" }) { index ->
                            val film = filmAt(index)
                            if (video) FeedCard(film, sourceLabel.ifBlank { HomeFmt.meta(film) }, detail)
                            else HomePosterCard(film, onOpen)
                        }
                    }
                    if (items.isEmpty()) {
                        val v = verify
                        when {
                            v != null -> item("state", full, "state") { com.iduanju.jiebudiao.huangguo.VerifyRequiredState(v) { vm.launch { more() } } }
                            error != null -> item("state", full, "state") { ErrorState("加载失败", note = error) { vm.launch { more() } } }
                            loading || !bucket.loaded -> items(cols * 3, key = { "skeleton$it" }, contentType = { "skeleton" }) {
                                if (onPlayLive == null) PosterSkeleton() else PosterSkeleton(aspect = LIVE_ASPECT)
                            }
                            onPlayLive != null -> item("state", full, "state") {
                                EmptyState("这里还没有开播的房间", note = "$sourceLabel · $category", actionText = "刷新") {
                                    vm.launch { more(reset = true) }
                                }
                            }
                            else -> item("state", full, "state") {
                                EmptyState("这个栏目还没有内容", note = listOf(sourceLabel, category).filter { it.isNotBlank() }.joinToString(" · "),
                                    icon = Icons.Rounded.VideoLibrary, actionText = "刷新") { vm.launch { more(reset = true) } }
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
                if (sideDesk) {
                    LiveSwitchboard(items.take(LIVE_PICKS), sourceLabel, category, onPlayLive, onOpen,
                        Modifier.width(leftPane).padding(start = metrics.pagePadding).offset {
                            val title = grid.layoutInfo.visibleItemsInfo.firstOrNull()?.takeIf { it.key == "masthead" }
                            val top = if (title == null) 0 else title.offset.y + title.size.height + 14.dp.roundToPx()
                            androidx.compose.ui.unit.IntOffset(0, top.coerceAtLeast(0))
                        })
                }
            }
            val headers = if (onPlayLive != null) {
                if (liveDesk && !sideDesk) 2 else 1
            } else {
                listOf(featured.isNotEmpty(), watching.isNotEmpty(), rotateRecommendations).count { it }
            }
            val showBackToTop by grid.showBackToTop(cols, headers + 1)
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
                if (onPlayLive == null && !rotateRecommendations) RefreshDisc(refreshing, !loading, Modifier) {
                    scope.launch { grid.animateScrollToItem(0) }
                    vm.launch { more(reset = true) }
                }
            }
        }
    }
}

@Composable
internal fun LazyGridState.showBackToTop(columns: Int, headers: Int): State<Boolean> =
    remember(this, columns, headers) {
        derivedStateOf { firstVisibleItemIndex >= headers + columns * 2 }
    }

/** Module chips of a site / plugin; the selected one is scrolled into view. */
@Composable
private fun CategoryChips(cats: List<Pair<String, String>>, selected: Int, state: LazyListState, video: Boolean = false, onSelect: (Int) -> Unit) {
    if (video) {
        FeedTabs(cats.map { it.second }, selected, state, Modifier, onSelect)
        return
    }
    KeepFeedTabVisible(state, cats, selected)
    val onHeader = LocalVideoCategoryRow.current != null
    LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        itemsIndexed(cats, contentType = { _, _ -> "chip" }) { index, (_, name) ->
            OptionChip(name, index == selected, onMedia = onHeader && index != selected, minHeight = 34.dp) { onSelect(index) }
        }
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
