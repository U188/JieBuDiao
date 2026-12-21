package com.iduanju.jiebudiao.ui.category

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.graphicsLayer
import com.iduanju.jiebudiao.core.hongguo.HGFilterOption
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import com.iduanju.jiebudiao.ui.LocalChromeCollapseProgress
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGPanel
import com.iduanju.jiebudiao.core.hongguo.HGRankGenre
import com.iduanju.jiebudiao.core.hongguo.HGRankSub
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.ui.home.HomeFmt
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjSerifFamily
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.viewModelScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.offset

/** 找剧 tab: 榜单 = segmented 剧种 + chips + top-3 posters + ranked rows;
 *  筛选找片 = card panel in the grid. Both share one overlay header that
 *  collapses with Root's chrome progress into search / sticky title /
 *  plugin switcher (see overlay chrome setup below). */
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun CategoryScreen(
    onOpenDetail: (String) -> Unit,
    onSearch: (() -> Unit)? = null,
    // Chrome collapse wiring, same contract as HomeScreen: Root holds the
    // one progress (read here via LocalChromeCollapseProgress, deferred)
    // and this screen reports grid scroll / finger / fling through these
    // callbacks. Defaults are no-ops so the screen renders expanded until
    // Root provides the progress and passes the callbacks (route=category
    // gate is Root's slice; no new Root API is invented here).
    /** (consumedYDp, distanceFromTopDp, headerHeightDp, fingerDown) */
    onChromeScroll: (Float, Float, Float, Boolean) -> Unit = { _, _, _, _ -> },
    onChromeFingerDown: () -> Unit = {},
    /** (distanceFromTopDp, headerHeightDp); settle trigger for slow drags. */
    onChromeFingerUp: (Float, Float) -> Unit = { _, _ -> },
    /** (browseVelocityDpPerSec, distanceFromTopDp, headerHeightDp) */
    onChromeFlingStart: (Float, Float, Float) -> Unit = { _, _, _ -> },
    /** (distanceFromTopDp, headerHeightDp); settle now. */
    onChromeFlingEnd: (Float, Float) -> Unit = { _, _ -> },
    /** Sticky-title tap: ask Root to animate progress to 0. */
    onChromeExpandRequest: () -> Unit = {},
) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
    val vm: CategoryState = androidx.lifecycle.viewmodel.compose.viewModel()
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
    val names = vm.names
    val items = vm.items
    var nextOffset by vm.nextOffset
    var session by vm.session
    var hasMore by vm.hasMore
    var loading by vm.loading
    var err by vm.err
    var gen by vm.gen
    var panelGen by vm.panelGen

    val adult = ia.cms.adultUnlocked
    val videoPlugins by remember(adult) {
        derivedStateOf {
            ia.plugins.videoPlugins(adult).sortedByDescending { p ->
                (if (!p.adult) 4 else 0) + (if (ia.plugins.hasCapability(p.id, "peopleRank")) 2 else 0) + (if (p.type == "shortdrama") 1 else 0)
            }
        }
    }
    val rankPlugins by remember(adult) {
        derivedStateOf {
            val ranked = videoPlugins.filter { p ->
                val cats = com.iduanju.jiebudiao.ui.home.PluginEditorialCache.categories[p.id].orEmpty()
                cats.any { it.isRank }
            }
            if (ranked.isNotEmpty()) ranked else videoPlugins
        }
    }
    val filterPlugins by remember(adult) {
        derivedStateOf { ia.plugins.videoPlugins(adult, "filterPanel").sortedBy { it.adult } }
    }
    val activeRankPlugin = rankPlugins.firstOrNull { it.id == selectedRankPluginId } ?: rankPlugins.firstOrNull()
    val activeFilterPlugin = filterPlugins.firstOrNull { it.id == selectedFilterPluginId } ?: filterPlugins.firstOrNull()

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
    val activeRankCat = visibleRankSubs.firstOrNull { it.id == selectedCatId } ?: visibleRankSubs.firstOrNull()
    fun shortLabel(cat: com.iduanju.jiebudiao.core.cms.CMSCategory): String =
        if (rankGroups.isNotEmpty() && '·' in cat.name) cat.name.substringAfter('·') else cat.name

    fun load(reset: Boolean) {
        if (loading && !reset) return
        if (reset) { items.clear(); nextOffset = 0; session = null; hasMore = false; gen++ }
        val myGen = gen
        val isFilter = filterMode
        val selectedIds = FilterSelection.flatten(selected)
        val seenIds = items.mapNotNull { com.iduanju.jiebudiao.core.plugin.PluginVideo.parseSid(it.seriesId)?.second }
        val requestOffset = nextOffset
        val requestSession = session
        val rPid = activeRankPlugin?.id
        val fPid = activeFilterPlugin?.id
        val catId = activeRankCat?.id.orEmpty()
        if (!isFilter && rPid == null) return
        if (isFilter && fPid == null) return
        loading = true; err = null
        scope.launch {
            try {
                val p = withContext(Dispatchers.IO) {
                    if (!isFilter) {
                        val prov = ia.plugins.video(rPid!!)
                        val pageNo = if (reset) 1 else maxOf(2, seenIds.size / 12 + 1)
                        val res = prov.listBoard(catId, page = pageNo, offset = if (reset) null else requestOffset, sessionId = requestSession, seenIds = seenIds)
                        if (rankCats.isEmpty() && prov.categories.isNotEmpty()) {
                            withContext(Dispatchers.Main) {
                                rankCats.clear()
                                rankCats.addAll(prov.categories)
                            }
                        }
                        res
                    } else {
                        ia.plugins.video(fPid!!).filteredList(selectedIds, requestOffset, requestSession, seenIds)
                    }
                }
                if (myGen != gen) return@launch
                val seen = items.mapTo(HashSet()) { it.seriesId }
                val fresh = p.items.filter { seen.add(it.seriesId) }
                items.addAll(fresh)
                nextOffset = p.nextOffset ?: (nextOffset + fresh.size)
                session = p.sessionId
                hasMore = p.hasMore && fresh.isNotEmpty()
            } catch (e: Exception) { if (myGen == gen) err = e.message ?: "加载失败" }
            if (myGen == gen) loading = false
        }
    }

    suspend fun ensureRankCategories(pid: String) {
        val loaded = withContext(Dispatchers.IO) {
            val prov = ia.plugins.video(pid)
            if (prov.categories.isEmpty()) runCatching { prov.list("", 1) }
            prov.categories
        }
        rankCats.clear()
        rankCats.addAll(loaded)
        if (loaded.isNotEmpty()) com.iduanju.jiebudiao.ui.home.PluginEditorialCache.categories[pid] = loaded
        val eff = loaded.filter { it.isRank }.ifEmpty { loaded }
        val hasExplicit = eff.any { !it.group.isNullOrBlank() }
        val groups = ArrayList<String>()
        if (hasExplicit) {
            for (cat in eff) {
                val g = cat.group?.trim().orEmpty()
                if (g.isNotEmpty() && g !in groups) groups.add(g)
            }
        } else {
            for (cat in eff) {
                val dot = cat.name.indexOf('·')
                if (dot > 0) {
                    val g = cat.name.substring(0, dot)
                    if (g !in groups) groups.add(g)
                }
            }
        }
        if (groups.isNotEmpty() && selectedGroup !in groups) selectedGroup = groups.first()
        val subs = if (groups.isEmpty()) eff else if (hasExplicit) eff.filter { it.group?.trim() == selectedGroup } else eff.filter { it.name.startsWith("${selectedGroup}·") }
        if (subs.isNotEmpty() && subs.none { it.id == selectedCatId }) selectedCatId = subs.first().id
    }

    suspend fun loadPanel() {
        val fPid = activeFilterPlugin?.id ?: run { panel = null; return }
        val selectedGenre = selected["genre"]?.firstOrNull().orEmpty()
        val token = ++panelGen
        panelErr = null
        try {
            val fresh = withContext(Dispatchers.IO) { ia.plugins.video(fPid).filterPanel(selectedGenre) }
            if (token == panelGen && selectedGenre == selected["genre"]?.firstOrNull().orEmpty()) panel = fresh
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { if (token == panelGen) panelErr = e.message }
    }

    LaunchedEffect(activeRankPlugin?.id) {
        val pid = activeRankPlugin?.id ?: return@LaunchedEffect
        if (selectedRankPluginId != pid) {
            selectedRankPluginId = pid
            selectedGroup = ""
            selectedCatId = ""
            rankCats.clear()
            vm.loadedKey = null
        }
        if (rankCats.isEmpty()) ensureRankCategories(pid)
    }

    LaunchedEffect(activeFilterPlugin?.id) {
        val pid = activeFilterPlugin?.id ?: return@LaunchedEffect
        if (selectedFilterPluginId != pid) {
            selectedFilterPluginId = pid
            selected.clear(); names.clear(); panel = null
            vm.loadedKey = null
        }
    }

    LaunchedEffect(filterMode, activeRankPlugin?.id, activeFilterPlugin?.id, selectedGroup, activeRankCat?.id) {
        val activePid = if (filterMode) activeFilterPlugin?.id else activeRankPlugin?.id
        if (activePid == null) return@LaunchedEffect
        val key = "$filterMode/$activePid/$selectedGroup/${activeRankCat?.id}"
        if (vm.loadedKey == key && (items.isNotEmpty() || loading)) return@LaunchedEffect
        if (!filterMode && rankCats.isEmpty()) ensureRankCategories(activePid)
        if (filterMode && panel == null) loadPanel()
        if (!filterMode || panel != null) {
            vm.loadedKey = "$filterMode/$activePid/$selectedGroup/${activeRankCat?.id}"
            load(true)
        }
    }
    val grid = vm.grid
    LaunchedEffect(grid) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (hasMore && !loading && last >= grid.layoutInfo.totalItemsCount - 4) load(false)
        }
    }
    val scrolled by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 6 } }

    fun selectOption(row: HGFilterRow, value: String) {
        val current = selected[row.type].orEmpty()
        val next = FilterSelection.toggle(current, value, FilterSelection.isMulti(row.selectType, row.type))
        if (row.type == "genre") {
            if (current == next && selected.size <= 1) return
            selected.clear(); names.clear()
            if (next.isNotEmpty()) { selected["genre"] = next; names["genre"] = row.items.firstOrNull { it.id == value }?.name ?: "" }
            gen++; items.clear(); hasMore = false; panel = null
            scope.launch { loadPanel(); if (panel != null) load(true) }
        } else {
            if (current == next) return
            if (next.isEmpty()) { selected.remove(row.type); names.remove(row.type) }
            else {
                selected[row.type] = next
                names[row.type] = next.mapNotNull { id -> row.items.firstOrNull { it.id == id }?.name }.joinToString(" · ")
            }
            load(true)
        }
    }
    fun resetAll() { selected.clear(); names.clear(); gen++; items.clear(); panel = null; scope.launch { loadPanel(); if (panel != null) load(true) } }
    val picks by remember { derivedStateOf {
        panel?.rows?.flatMap { r -> selected[r.type].orEmpty().mapNotNull { id -> r.items.firstOrNull { it.id == id }?.name?.let { (r.type to id) to it } } } ?: emptyList()
    } }
    val metrics = LocalLayoutMetrics.current
    val cols = metrics.posterCols
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val pageColor = c.bg
    val gridBackdrop = rememberGlassBackdrop(pageColor)

    // --- Overlay chrome collapse (progress-driven, fixed layout height) ---
    // Design basis: apple-design HIG toolbars.md (large/expanded header ->
    // compact title bar on scroll, reliable way back: title tap / scroll
    // up), motion.md (feedback follows the gesture 1:1, cancellable),
    // liquid-glass.md (glass only on the functional layer, sparingly);
    // emil-apple-design §1/§2/§3 (continuous feedback, 1:1 tracking,
    // interruptible), §11/§12 (transform/opacity only, translucent chrome
    // over scrolling content), §14 (reduced motion = cross-fade, no
    // travel); emil-emil-design-eng Performance Rules (animate transform
    // and opacity only, never layout height/padding per frame).
    // The overlay keeps its expanded layout height at all times; collapse
    // is alpha + translation + a draw-phase clip rect, all pure functions
    // of the one Root progress. Grid top contentPadding is the fixed
    // expanded height and never follows progress, so content slides under
    // the shrinking clip instead of the viewport jumping. Expanded rank
    // header is ~148dp (48 top row + ~100 rankhead) collapsing to the
    // 48dp compact bar: ~100dp of compression, not a padding trim.
    val density = LocalDensity.current
    val reduceMotion = LocalReduceMotion.current
    val progressState = LocalChromeCollapseProgress.current
    val latestUseRail by rememberUpdatedState(metrics.useRail)
    val latestReduceMotion by rememberUpdatedState(reduceMotion)
    // Deferred read: only invoked inside graphicsLayer/layout/draw
    // lambdas and derivedStateOf booleans, never per frame in composition.
    // Rail tablets never collapse (HomeScreen parity).
    val progress: () -> Float = {
        if (latestUseRail) 0f else progressState.value.coerceIn(0f, 1f)
    }
    // Reduced motion: no travel/morph, progress itself is Root's 150ms
    // cross-fade between expanded header and compact bar.
    val morph: () -> Float = { if (latestReduceMotion) 0f else progress() }
    val fontScale = density.fontScale.coerceIn(1f, 1.6f)
    val topRowH = 48.dp
    val rankHeadH = if (!filterMode && rankPlugins.isNotEmpty()) {
        val groupsPart = if (rankGroups.isNotEmpty()) 12f + 34f * fontScale else 0f
        val subsPart = if (visibleRankSubs.isNotEmpty()) {
            (if (rankGroups.isNotEmpty()) 8f else 12f) + 36f
        } else 0f
        val spacerPart = if (rankGroups.isNotEmpty() || visibleRankSubs.isNotEmpty()) 10f else 0f
        (groupsPart + subsPart + spacerPart).dp
    } else 0.dp
    val expandedHeaderH = topRowH + rankHeadH
    val switcherPlugins = if (filterMode) filterPlugins else rankPlugins
    val currentPlugin = if (filterMode) activeFilterPlugin else activeRankPlugin
    var pluginMenuOpen by remember { mutableStateOf(false) }
    var headerRowWidthPx by remember { mutableStateOf(0) }
    // Measured plugin-switcher width: the sticky title's symmetric safe
    // zone is derived from it (see title below), so a long plugin name
    // can neither push the title off-centre nor overlap it.
    var switcherWidthPx by remember { mutableStateOf(0) }
    // Selected rank chip's label centre x (root px), keyed by category id:
    // the resident title element starts exactly there expanded and morphs
    // to screen centre collapsed (HomeScreen activeTabCenter parity).
    // Snapshot state read only inside the title's graphicsLayer, written
    // from onGloballyPositioned with an epsilon guard, so chip-row
    // scrolling moves the title without recomposing the screen.
    var chipCenter by remember { mutableStateOf<Pair<String, Float>?>(null) }
    var titleCenterXPx by remember { mutableStateOf(Float.NaN) }
    // Threshold decisions only: recompose on flips, never per frame.
    val controlsEnabled by remember { derivedStateOf { progress() <= 0.5f } }
    // Fully collapsed: uncompose tabs/rankhead so the invisible expanded
    // header never swallows taps or scrolls meant for the grid beneath
    // (mid-morph a release-consume gate covers the fading controls).
    val expandedComposed by remember { derivedStateOf { progress() < 0.99f } }
    // No titleComposed threshold: the title is one resident element,
    // composed at every progress. Expanded it IS the selected rank chip
    // (capsule + label over the chip's layout slot, whose own visuals are
    // suppressed in RankChipRow); collapse is that same element travelling
    // to screen centre, scaling 13.5sp -> 17sp and dissolving its capsule
    // — never a second label mounting/fading against the chip (清单§三;
    // apple-design motion.md gesture-following feedback, toolbars.md
    // large -> compact title; emil-apple-design §7 spatial consistency).
    val titleClickable by remember { derivedStateOf { progress() > 0.5f } }
    val searchEnabled by remember {
        derivedStateOf {
            val p = progress()
            if (latestReduceMotion) p < 0.25f || p > 0.75f else p <= 0.16f || p >= 0.81f
        }
    }
    // Rank mode: the resident title shows the chip's short label in both
    // states — one element cannot swap text mid-morph, and the group
    // prefix is already carried by the segmented control expanded.
    val stickyTitle = if (filterMode) {
        picks.map { it.second }.joinToString(" · ").ifEmpty { "全部剧集" }
    } else {
        activeRankCat?.let { shortLabel(it) } ?: "榜单"
    }

    // Grid scroll reporting, mirroring HomeScreen's feed connection:
    // accumulate distance-from-top from consumed deltas, calibrate exact
    // near the top from the first item's layout offset (forced zone).
    val scrollTrack = remember {
        object {
            var offsetPx = 0f
            var suppress = false // programmatic scroll-to-top in flight
        }
    }
    val latestExpandedHeaderDp by rememberUpdatedState(expandedHeaderH.value)
    val latestOnChromeScroll by rememberUpdatedState(onChromeScroll)
    val latestOnChromeFingerDown by rememberUpdatedState(onChromeFingerDown)
    val latestOnChromeFingerUp by rememberUpdatedState(onChromeFingerUp)
    val latestOnChromeFlingStart by rememberUpdatedState(onChromeFlingStart)
    val latestOnChromeFlingEnd by rememberUpdatedState(onChromeFlingEnd)
    val gridScrollConnection = remember(density, grid) {
        object : NestedScrollConnection {
            fun distanceDp(): Float = with(density) { scrollTrack.offsetPx.toDp().value }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y == 0f) return Offset.Zero
                var v = (scrollTrack.offsetPx - consumed.y).coerceAtLeast(0f)
                // Exact calibration while the first item is visible:
                // distance = top contentPadding - first item offset.
                val first = grid.layoutInfo.visibleItemsInfo.firstOrNull()
                if (first != null && first.index == 0) {
                    val paddingPx = with(density) { latestExpandedHeaderDp.dp.toPx() }
                    v = (paddingPx - first.offset.y).coerceAtLeast(0f)
                }
                scrollTrack.offsetPx = v
                if (!latestUseRail && !scrollTrack.suppress) {
                    latestOnChromeScroll(
                        with(density) { consumed.y.toDp().value },
                        with(density) { v.toDp().value },
                        latestExpandedHeaderDp,
                        source == NestedScrollSource.Drag,
                    )
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!latestUseRail && !scrollTrack.suppress) {
                    // Browse velocity positive = collapse direction
                    // (HomeScreen parity; sign not device-verified there).
                    latestOnChromeFlingStart(
                        with(density) { -available.y.toDp().value },
                        distanceDp(),
                        latestExpandedHeaderDp,
                    )
                }
                return Velocity.Zero
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (!latestUseRail && !scrollTrack.suppress) {
                    latestOnChromeFlingEnd(distanceDp(), latestExpandedHeaderDp)
                }
                return Velocity.Zero
            }
        }
    }
    fun expandAndScrollTop() {
        onChromeExpandRequest()
        scope.launch {
            scrollTrack.suppress = true
            try {
                grid.animateScrollToItem(0)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // User drag took over; reporting resumes below.
            } finally {
                scrollTrack.suppress = false
                scrollTrack.offsetPx = 0f
            }
        }
    }

    DSPage(glow = !scrolled) {
        LazyVerticalGrid(
            GridCells.Fixed(cols),
            Modifier.fillMaxSize().statusBarsPadding()
                .nestedScroll(gridScrollConnection)
                // Finger down/up observer for settle triggering: Initial
                // pass, never consumes, so the grid sees every event
                // untouched (HomeScreen pager parity).
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        var wasDown = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val anyDown = event.changes.any { it.pressed }
                            if (anyDown && !wasDown) {
                                if (!latestUseRail) latestOnChromeFingerDown()
                            } else if (!anyDown && wasDown) {
                                if (!latestUseRail) {
                                    latestOnChromeFingerUp(
                                        with(density) { scrollTrack.offsetPx.toDp().value },
                                        latestExpandedHeaderDp,
                                    )
                                }
                            }
                            wasDown = anyDown
                        }
                    }
                }
                // Backdrop recording pauses while the grid is scrolling:
                // glass consumers keep the last recorded frame instead of
                // resampling every scroll frame (liquid-glass.md: glass
                // sparingly on the functional layer; emil §11 frame
                // smoothness). The collapsed picks bar is now the sticky
                // title (no glass surface), so no glass samples at all
                // during scroll on this page.
                .then(
                    if (filterMode) Modifier.glassBackdropSource(
                        gridBackdrop,
                        degraded = { grid.isScrollInProgress },
                    ) else Modifier
                ),
            state = grid,
            // Fixed expanded header height, never a function of progress.
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = expandedHeaderH, bottom = rootBottomInset() + 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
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
                    item("rankHead", full, "head") {
                        CategorySectionHead("榜单", "THE CHART", Modifier.padding(top = 18.dp, bottom = 14.dp))
                    }
                    if (count > 0) {
                        item("top3", full, "top3") {
                            val topCount = minOf(count, 3)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                for (i in 0 until topCount) {
                                    Box(Modifier.weight(1f)) { PosterCell(items[i], i + 1, onOpen = onOpenDetail, coverAspect = 3f / 4f) }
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
                        items(cols, key = { "skeleton$it" }, contentType = { "skeleton" }) { PosterSkeleton(Modifier.padding(bottom = 12.dp), aspect = 3f / 4f) }
                        items(5, key = { "rowSkeleton$it" }, span = { full() }, contentType = { "rowSkeleton" }) { RowSkeleton(thumb = 62.dp) }
                    }
                }
            } else {
                if (filterPlugins.isEmpty()) {
                    item("emptyFilterPlugins", full, "empty") {
                        Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            EmptyState("暂无支持筛选找片的插件", note = "安装支持多维筛选（filterPanel）的插件后即可在此按题材找片。", icon = Icons.Rounded.FilterList)
                            GlassButton("前往插件管理") { go("plugins") }
                        }
                    }
                } else {
                    item("panel", full, "panel") {
                        Column(Modifier.padding(top = 18.dp, bottom = 16.dp)) {
                            val p = panel
                            when {
                            p != null -> FilterPanel(p, selected, picks, ::selectOption, onRemove = { type, id ->
                                p.rows.firstOrNull { it.type == type }?.let { row ->
                                    if (type == "genre") {
                                        selectOption(row, "")
                                    } else {
                                        val remaining = selected[type].orEmpty() - id
                                        if (remaining.isEmpty()) { selected.remove(type); names.remove(type) }
                                        else { selected[type] = remaining; names[type] = row.items.filter { it.id in remaining }.joinToString(" · ") { it.name } }
                                        load(true)
                                    }
                                }
                            }, onReset = ::resetAll)
                                panelErr != null -> ErrorState("加载失败", note = panelErr) { scope.launch { loadPanel(); if (panel != null) load(true) } }
                                else -> SkeletonBlock(Modifier.fillMaxWidth().height(230.dp), 20.dp)
                            }
                        }
                    }
                    if (panel != null) {
                        item("filterHead", full, "head") {
                            CategorySectionHead("筛选结果", "RESULTS", Modifier.padding(top = 2.dp, bottom = 14.dp))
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
                        err != null && items.isEmpty() -> ErrorState("加载失败", note = err) { load(true) }
                        loading -> if (items.isNotEmpty()) GlassSpinner(size = 24.dp)
                        err != null -> GlassTextButton("$err · 点击重试", color = c.secondary, fontSize = 13.sp) { load(false) }
                        !hasMore && items.isNotEmpty() -> Text("没有更多了", color = c.tertiary, fontSize = 12.sp)
                    }
                }
            }
        }
        // Overlay header: fixed expanded layout height, collapse is
        // alpha + translation + draw clip only (see chrome setup above).
        // One instance of each control morphs between states — search
        // fades out at the trailing end, teleports while invisible, then
        // fades/slides in at the leading end; the plugin switcher slides
        // into search's trailing spot; tabs/rankhead fade and rise under
        // the shrinking clip while the centred sticky title (active rank
        // category, or the filter picks) emerges. No second collapsed UI
        // cross-fades against the expanded one (HomeScreen parity).
        val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val fadeH = 18.dp
        Box(Modifier.fillMaxWidth().height(statusBarTop + expandedHeaderH + fadeH)) {
            // Solid plate + scroll-edge fade, drawn to the clip bottom
            // that shrinks with progress. Sibling under the controls and
            // over the grid: release is consumed only inside the visible
            // plate so taps cannot reach cards hidden beneath it, while
            // press/move stay free so a grid scroll can start from the
            // header blank area (HomeScreen plate rule). Below the clip
            // bottom the release passes through to the visible grid.
            Box(
                Modifier.matchParentSize()
                    .drawBehind {
                        val clipBottom = with(density) {
                            (statusBarTop + expandedHeaderH +
                                (topRowH - expandedHeaderH) * progress()).toPx()
                        }
                        drawRect(c.bg, size = androidx.compose.ui.geometry.Size(size.width, clipBottom))
                        val fadePx = fadeH.toPx()
                        drawRect(
                            Brush.verticalGradient(
                                0f to c.bg,
                                1f to c.bg.copy(alpha = 0f),
                                startY = clipBottom,
                                endY = clipBottom + fadePx,
                            ),
                            topLeft = Offset(0f, clipBottom),
                            size = androidx.compose.ui.geometry.Size(size.width, fadePx),
                        )
                    }
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                if (event.type == PointerEventType.Release) {
                                    val clipBottomPx = with(density) {
                                        (statusBarTop + expandedHeaderH +
                                            (topRowH - expandedHeaderH) * progress()).toPx()
                                    }
                                    event.changes.forEach { change ->
                                        if (change.position.y < clipBottomPx) change.consume()
                                    }
                                }
                            }
                        }
                    },
            )
            Column(
                Modifier.fillMaxWidth().statusBarsPadding().height(expandedHeaderH)
                    .drawWithContent {
                        // Continuous clip collapse: the visible header
                        // window shrinks from expanded height to the
                        // compact bar; layout height never changes.
                        val clipBottom = with(density) {
                            (expandedHeaderH + (topRowH - expandedHeaderH) * progress()).toPx()
                        }
                        clipRect(bottom = clipBottom) { this@drawWithContent.drawContent() }
                    },
            ) {
                // Top row: tabs left, plugin switcher + search right
                // expanded; search left, sticky title centre, plugin
                // switcher right collapsed — same elements throughout.
                Box(
                    Modifier.fillMaxWidth().height(topRowH)
                        .onSizeChanged { if (it.width != headerRowWidthPx) headerRowWidthPx = it.width }
                        .padding(top = 4.dp),
                ) {
                    if (expandedComposed) {
                        Box(
                            Modifier.align(Alignment.CenterStart).padding(start = 20.dp)
                                .graphicsLayer {
                                    alpha = if (reduceMotion) 1f - progress()
                                    else 1f - categorySmoothStep(progress() / 0.45f)
                                    translationY = with(density) { -8.dp.toPx() } * morph()
                                }
                                .then(if (controlsEnabled) Modifier else releaseGate()),
                        ) {
                            UnderlineTabs(listOf(false, true), filterMode, { if (it) "筛选找片" else "榜单" }, small = true,
                                onSelect = { if (it != filterMode) filterMode = it })
                        }
                    }
                    // Resident title element (always composed, see
                    // titleClickable setup): expanded it sits exactly on
                    // the selected rank chip — same capsule, label, size
                    // (17sp box scaled by 13.5/17 = chip geometry) — and
                    // the one progress carries it to screen centre at
                    // 17sp while the capsule dissolves in a narrow
                    // mid-window and the ink lerps chip-ink -> title-ink
                    // (inverted endpoints must cross; the window is kept
                    // short and both states either side are full
                    // contrast). Alpha stays 1 throughout normal motion:
                    // the category name never fades against a second
                    // copy. Filter mode / no chip yet has no expanded
                    // counterpart in the header (picks live in the grid
                    // panel), so there the same resident element emerges
                    // continuously from progress 0 instead of mounting
                    // at a threshold. Reduced motion: alpha dips to 0 at
                    // the midpoint while position/scale switch, no travel
                    // (emil-apple-design §14, HomeScreen parity).
                    // Centring: symmetric safe zones on both sides —
                    // leading search zone (16+36+8) vs trailing switcher
                    // zone (measured switcher width + 16 margin + 8 gap),
                    // the larger applied to both — so the title centre is
                    // the screen centre at any plugin-name length, and
                    // long titles ellipsise inside the zone instead of
                    // pressing on search (left) or switcher (right).
                    val hasChipSource = !filterMode && activeRankCat != null && visibleRankSubs.isNotEmpty()
                    val chipCatId = activeRankCat?.id
                    val switcherPresent = switcherPlugins.size > 1 && currentPlugin != null
                    val titleSafePad = maxOf(
                        if (onSearch != null) 60.dp else 16.dp,
                        if (switcherPresent) with(density) { switcherWidthPx.toDp() } + 24.dp else 16.dp,
                    )
                    // Chip label centre Y from header top: top row 48 +
                    // rankhead (segmented 12+34*fontScale + chip row top
                    // 8, or chip row top 12 alone) + chip half height 16.
                    // Title centre Y is the top row's padded centre (26).
                    val chipTravelYDp = topRowH + (if (rankGroups.isNotEmpty()) {
                        (12f + 34f * fontScale + 8f + 16f).dp
                    } else {
                        28.dp
                    }) - 26.dp
                    Box(
                        Modifier.align(Alignment.Center).fillMaxWidth()
                            .padding(horizontal = titleSafePad)
                            .onGloballyPositioned { coords ->
                                val centerX = coords.positionInRoot().x + coords.size.width / 2f
                                if (titleCenterXPx.isNaN() || kotlin.math.abs(centerX - titleCenterXPx) > 0.5f) {
                                    titleCenterXPx = centerX
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .graphicsLayer {
                                    val p = progress()
                                    val mp = if (reduceMotion) (if (p >= 0.5f) 1f else 0f) else p
                                    if (hasChipSource) {
                                        val reported = chipCenter
                                        val startX = if (reported != null && reported.first == chipCatId &&
                                            !titleCenterXPx.isNaN()
                                        ) {
                                            reported.second - titleCenterXPx
                                        } else {
                                            Float.NaN
                                        }
                                        // Until the chip reports its centre
                                        // (first layout / category switch)
                                        // stay invisible rather than flash
                                        // at screen centre expanded.
                                        alpha = when {
                                            startX.isNaN() -> 0f
                                            reduceMotion -> categoryIconDip(p)
                                            else -> 1f
                                        }
                                        translationX = if (startX.isNaN()) 0f else startX * (1f - mp)
                                        translationY = with(density) { chipTravelYDp.toPx() } * (1f - mp)
                                        val sc = (13.5f + 3.5f * mp) / 17f
                                        scaleX = sc; scaleY = sc
                                    } else {
                                        val t = categorySmoothStep(p / 0.55f)
                                        alpha = if (reduceMotion) p else t
                                        translationX = 0f
                                        translationY = if (reduceMotion) 0f
                                        else with(density) { 10.dp.toPx() } * (1f - t)
                                        val sc = if (reduceMotion) 1f else 0.94f + 0.06f * t
                                        scaleX = sc; scaleY = sc
                                    }
                                }
                                .drawBehind {
                                    if (hasChipSource) {
                                        val p = progress()
                                        val mp = if (reduceMotion) (if (p >= 0.5f) 1f else 0f) else p
                                        val capsuleAlpha = if (reduceMotion) {
                                            if (mp < 0.5f) 1f else 0f
                                        } else {
                                            1f - categorySmoothStep((p - 0.42f) / 0.18f)
                                        }
                                        if (capsuleAlpha > 0.003f) {
                                            val radius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
                                            drawRoundRect(
                                                color = (if (c.dark) c.accent else c.chipSelected).copy(alpha = capsuleAlpha),
                                                cornerRadius = radius,
                                            )
                                            val sc = (13.5f + 3.5f * mp) / 17f
                                            drawRoundRect(
                                                color = c.accent.copy(alpha = 0.55f * capsuleAlpha),
                                                cornerRadius = radius,
                                                style = Stroke(width = 0.9.dp.toPx() / sc),
                                            )
                                        }
                                    }
                                }
                                .then(
                                    if (titleClickable) {
                                        Modifier.pressClick(label = "展开顶栏") { expandAndScrollTop() }
                                    } else {
                                        Modifier.clearAndSetSemantics {}
                                    }
                                )
                                .heightIn(min = 40.dp)
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            // Expanded, this element is the selected rank
                            // chip: gold capsule, black ink, gold-italic
                            // serif number once collapsed. The number
                            // rides the same morph (ink black -> gold)
                            // so the chip slot and the sticky title are
                            // one element, never two labels.
                            val chipIndex = if (hasChipSource) {
                                visibleRankSubs.indexOfFirst { it.id == chipCatId } + 1
                            } else 0
                            val chipInk = if (c.dark) c.onAccent else c.onChipSelected
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (chipIndex > 0) {
                                    Text(
                                        "%02d".format(chipIndex), color = chipInk,
                                        fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
                                        fontSize = 15.sp, maxLines = 1,
                                        modifier = Modifier.graphicsLayer {
                                            val inkT = if (reduceMotion) {
                                                if (progress() >= 0.5f) 1f else 0f
                                            } else {
                                                categorySmoothStep((progress() - 0.45f) / 0.15f)
                                            }
                                            colorFilter = ColorFilter.tint(
                                                lerp(chipInk, c.accent, inkT),
                                                BlendMode.SrcIn,
                                            )
                                        },
                                    )
                                }
                                Text(
                                    stickyTitle, color = chipInk, fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.graphicsLayer {
                                        // Ink morph in the layer phase only:
                                        // tint the glyphs chip-ink (black on
                                        // gold) -> title-ink (c.text); no
                                        // second text, no per-frame
                                        // recomposition. Filter mode has no
                                        // capsule, ink is title ink throughout.
                                        val inkT = if (!hasChipSource) {
                                            1f
                                        } else if (reduceMotion) {
                                            if (progress() >= 0.5f) 1f else 0f
                                        } else {
                                            categorySmoothStep((progress() - 0.45f) / 0.15f)
                                        }
                                        colorFilter = ColorFilter.tint(
                                            lerp(chipInk, c.text, inkT),
                                            BlendMode.SrcIn,
                                        )
                                    },
                                )
                            }
                        }
                    }
                    if (switcherPlugins.size > 1 && currentPlugin != null) {
                        Box(
                            Modifier.align(Alignment.CenterEnd)
                                .padding(end = if (onSearch != null) 60.dp else 16.dp)
                                .offset {
                                    val slide = if (onSearch == null) 0f
                                    else if (reduceMotion) if (progress() >= 0.5f) 1f else 0f
                                    else categorySmoothStep((progress() - 0.28f) / 0.60f)
                                    IntOffset(with(density) { (44.dp * slide).roundToPx() }, 0)
                                }
                                .graphicsLayer {
                                    alpha = if (reduceMotion) categoryIconDip(progress()) else 1f
                                }
                                // Cap the switcher so a long plugin name
                                // wraps inside its own zone instead of
                                // invading the centred title's; the
                                // measured width feeds the title's
                                // symmetric safe pad above.
                                .widthIn(max = 112.dp)
                                .onSizeChanged {
                                    if (it.width != switcherWidthPx) switcherWidthPx = it.width
                                },
                        ) {
                            GlassButton(currentPlugin.name + " ▾", tone = ButtonTone.Glass, size = ButtonSize.Small) { pluginMenuOpen = true }
                            androidx.compose.material3.DropdownMenu(expanded = pluginMenuOpen, onDismissRequest = { pluginMenuOpen = false }) {
                                switcherPlugins.forEach { plugin ->
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(if (plugin.id == currentPlugin.id) "✓ ${plugin.name}" else plugin.name) },
                                        onClick = {
                                            pluginMenuOpen = false
                                            if (filterMode) selectedFilterPluginId = plugin.id
                                            else { selectedRankPluginId = plugin.id; rankCats.clear() }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (onSearch != null) {
                        Box(
                            Modifier.align(Alignment.CenterEnd).padding(end = 16.dp)
                                .offset {
                                    val p = progress()
                                    val onLeft = if (reduceMotion) p >= 0.5f else p >= 0.47f
                                    if (!onLeft) {
                                        IntOffset.Zero
                                    } else {
                                        val deltaPx = (headerRowWidthPx -
                                            with(density) { (16.dp * 2 + 36.dp).toPx() }).coerceAtLeast(0f)
                                        val slideInPx = if (reduceMotion) 0f
                                        else with(density) { -14.dp.toPx() } *
                                            (1f - categorySmoothStep((p - 0.62f) / 0.38f))
                                        IntOffset((-deltaPx + slideInPx).toInt(), 0)
                                    }
                                }
                                .graphicsLayer {
                                    val p = progress()
                                    alpha = if (reduceMotion) categoryIconDip(p) else when {
                                        p < 0.32f -> 1f - categorySmoothStep(p / 0.32f)
                                        p < 0.62f -> 0f
                                        else -> categorySmoothStep((p - 0.62f) / 0.38f)
                                    }
                                    val sc = 0.82f + 0.18f * alpha
                                    scaleX = sc; scaleY = sc
                                }
                                .then(if (searchEnabled) Modifier else releaseGate()),
                        ) {
                            RoundIconButton(Icons.Rounded.Search, "搜索", size = 36.dp, onClick = onSearch)
                        }
                    }
                }
                // Rankhead (剧种 segmented + category chips), formerly the
                // grid stickyHeader: now part of the overlay morph, fading
                // and rising under the shrinking clip. Filter mode has no
                // rankhead; its panel stays in the grid and scrolls under
                // the bar, with the picks carried by the sticky title
                // (the old binary AnimatedVisibility strip is merged into
                // that title, so no second bar stacks over the morph).
                if (!filterMode && rankPlugins.isNotEmpty() && expandedComposed) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                            .graphicsLayer {
                                alpha = if (reduceMotion) 1f - progress()
                                else 1f - categorySmoothStep(progress() / 0.5f)
                                translationY = with(density) { -18.dp.toPx() } * morph()
                            }
                            .then(if (controlsEnabled) Modifier else releaseGate()),
                    ) {
                        if (rankGroups.isNotEmpty()) {
                            SegmentedTabs(rankGroups, if (selectedGroup in rankGroups) selectedGroup else rankGroups.first(), { it }, { g ->
                                selectedGroup = g
                                val eff = effectiveRankCats
                                val subs = if (eff.any { !it.group.isNullOrBlank() }) eff.filter { it.group?.trim() == g } else eff.filter { it.name.startsWith("$g·") }
                                if (subs.isNotEmpty()) selectedCatId = subs.first().id
                            }, Modifier.padding(top = 12.dp), compact = true)
                        }
                        if (visibleRankSubs.isNotEmpty()) {
                            RankChipRow(
                                visibleRankSubs,
                                activeRankCat ?: visibleRankSubs.first(),
                                { shortLabel(it) },
                                { selectedCatId = it.id },
                                onSelectedCenterChanged = { id, centerX ->
                                    val prev = chipCenter
                                    if (prev == null || prev.first != id ||
                                        kotlin.math.abs(prev.second - centerX) > 0.5f
                                    ) {
                                        chipCenter = id to centerX
                                    }
                                },
                                modifier = Modifier.padding(top = if (rankGroups.isEmpty()) 12.dp else 8.dp),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }
    }
}

/**
 * Rank category chips: ChipRow/ToneChip geometry and visuals, except the
 * selected chip keeps only its layout slot (transparent capsule, label
 * alpha 0) and reports its label centre — the visible selected capsule +
 * label is the resident title element in the top row, which morphs from
 * exactly this spot to the centred sticky title (HomeScreen ChannelTab
 * parity). One category name on screen at every progress; the rest of the
 * rankhead fading/rising is the container leaving, not a second label.
 */
@Composable
internal fun RankChipRow(
    items: List<com.iduanju.jiebudiao.core.cms.CMSCategory>,
    selectedCat: com.iduanju.jiebudiao.core.cms.CMSCategory,
    label: (com.iduanju.jiebudiao.core.cms.CMSCategory) -> String,
    onSelect: (com.iduanju.jiebudiao.core.cms.CMSCategory) -> Unit,
    onSelectedCenterChanged: (String, Float) -> Unit,
    modifier: Modifier = Modifier,
    // Preview only: production hides the selected chip under the resident
    // sticky-title element; with no overlay (screenshot preview) the chip
    // must paint that same gold capsule itself or the slot reads empty.
    showSelected: Boolean = false,
) {
    val c = IdjThemeColors
    Row(
        modifier.fillMaxWidth().categoryVerticalBleed(6.dp).fadeEnd()
            .horizontalScroll(rememberScrollState())
            .padding(end = 24.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEachIndexed { index, cat ->
            val on = cat.id == selectedCat.id
            val fill by animateColorAsState(
                when {
                    on && showSelected -> if (c.dark) c.accent else c.chipSelected
                    on -> Color.Transparent
                    c.dark -> Color.Transparent
                    else -> c.chip
                },
                label = "rankChip",
            )
            val ink by animateColorAsState(
                if (on && showSelected) (if (c.dark) c.onAccent else c.onChipSelected)
                else if (on) c.bg else c.secondary,
                label = "rankChipInk",
            )
            Row(
                Modifier
                    .clip(CircleShape).background(fill)
                    .border(
                        0.8.dp,
                        when {
                            on && showSelected -> c.accent.copy(alpha = 0.55f)
                            on -> Color.Transparent
                            else -> c.accent.copy(alpha = if (c.dark) 0.45f else 0.55f)
                        },
                        CircleShape,
                    )
                    .pressClick(0.97f) { onSelect(cat) }
                    .semantics { selected = on }
                    .testTag("chip.${label(cat)}")
                    .heightIn(min = 32.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .graphicsLayer { alpha = if (on && !showSelected) 0f else 1f }
                        .then(
                            if (on) {
                                Modifier.onGloballyPositioned { coords ->
                                    onSelectedCenterChanged(
                                        cat.id,
                                        coords.positionInRoot().x + coords.size.width / 2f,
                                    )
                                }
                            } else {
                                Modifier
                            }
                        ),
                ) {
                    Text(
                        "%02d".format(index + 1), color = if (on && showSelected) ink else c.accent,
                        fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
                        fontSize = 12.5.sp, maxLines = 1,
                    )
                    Text(
                        label(cat), color = ink, fontSize = 13.5.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** ChipRow's vertical bleed (DesignKit's is private): report [by] less
 *  height on each side than measured, so the row's reported height stays
 *  the chip height while shadows/fade have room. */
private fun Modifier.categoryVerticalBleed(by: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val px = by.roundToPx()
    val placeable = measurable.measure(constraints.offset(vertical = 2 * px))
    layout(placeable.width, (placeable.height - 2 * px).coerceAtLeast(0)) { placeable.place(0, -px) }
}

@Composable
private fun FilterPanel(p: HGPanel, selected: Map<String, List<String>>, picks: List<Pair<Pair<String, String>, String>>, onSelect: (HGFilterRow, String) -> Unit,
                        onRemove: (String, String) -> Unit, onReset: () -> Unit) {
    val c = IdjThemeColors
    Column(Modifier.fillMaxWidth().dsCard(20.dp).padding(start = 14.dp, top = 14.dp)) {
        CategorySectionHead("筛选", "FILTER", Modifier.padding(end = 14.dp, bottom = 6.dp))
        p.rows.firstOrNull { it.type == "genre" }?.let { row ->
            val opts = listOf(HGFilterOption("", "全部")) + row.items
            val genreId = selected["genre"]?.firstOrNull().orEmpty()
            FilterChipRow(opts, { it.name }, { it.id == genreId }) { onSelect(row, it.id) }
        }
        p.rows.filter { it.type != "genre" }.forEach { row ->
            val opts = listOf(HGFilterOption("", "全部")) + row.items
            Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(row.name, color = c.secondary, fontFamily = FontFamily.Serif, fontSize = 13.sp, maxLines = 1, modifier = Modifier.widthIn(min = 40.dp).padding(end = 6.dp))
                if (FilterSelection.isMulti(row.selectType, row.type)) {
                    FilterChipRow(opts, { it.name }, { option ->
                        if (option.id.isEmpty()) selected[row.type].isNullOrEmpty() else option.id in selected[row.type].orEmpty()
                    }) { onSelect(row, it.id) }
                } else {
                    val selectedId = selected[row.type]?.firstOrNull().orEmpty()
                    FilterChipRow(opts, { it.name }, { it.id == selectedId }) { onSelect(row, it.id) }
                }
            }
        }
        Hairline(Modifier.padding(top = 6.dp))
        Row(Modifier.heightIn(min = 48.dp).padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("已选", color = c.tertiary, fontSize = 13.sp)
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (picks.isEmpty()) Text("全部剧集", color = c.tertiary, fontSize = 13.sp)
                picks.forEach { (key, name) ->
                    val (type, id) = key
                    Row(Modifier.heightIn(min = 28.dp).clip(CircleShape).background(c.accentSoft).border(0.8.dp, c.accentLine, CircleShape).testTag("filter.pick.$name").pressClick(label = "移除 $name") { onRemove(type, id) }
                        .padding(start = 9.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(name, color = c.text, fontSize = 12.sp)
                        Icon(Icons.Rounded.Close, null, Modifier.size(10.dp), tint = c.accent)
                    }
                }
            }
            Row(Modifier.graphicsLayer { alpha = if (picks.isEmpty()) 0.4f else 1f }.testTag("filter.reset").pressClick(enabled = picks.isNotEmpty(), label = "重置", onClick = onReset)
                .heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Rounded.Refresh, null, Modifier.size(14.dp), tint = c.accent)
                Text("重置", color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Editorial column head: serif title, tracked English kicker in gold, and a
 * hairline running out to the edge (SectionHeader2 voice, local so the
 * category page keeps its own insets).
 */
@Composable
internal fun CategorySectionHead(title: String, kicker: String, modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = c.text, fontFamily = IdjSerifFamily, fontSize = 19.sp, fontWeight = FontWeight.Normal, maxLines = 1)
        Text(
            kicker, color = c.accent, fontSize = 10.sp, fontWeight = FontWeight.Medium,
            letterSpacing = 0.16.em, maxLines = 1, modifier = Modifier.padding(start = 10.dp),
        )
        Box(Modifier.weight(1f).padding(start = 12.dp).height(0.7.dp).background(c.hairline))
    }
}

/**
 * Filter chip: gold outline at rest, solid gold with black ink when
 * selected (both themes — light uses the porcelain pale-gold fill so black
 * ink stays readable). Local to the filter panel; the shared ToneChip
 * keeps its softer accent-soft selected state elsewhere.
 */
@Composable
private fun FilterChip(title: String, on: Boolean, onClick: () -> Unit) {
    val c = IdjThemeColors
    val fill by animateColorAsState(
        when {
            on -> if (c.dark) c.accent else c.chipSelected
            else -> if (c.dark) Color.Transparent else c.chip
        },
        label = "filterChip",
    )
    val ink by animateColorAsState(
        if (on) (if (c.dark) c.onAccent else c.onChipSelected) else c.secondary,
        label = "filterChipInk",
    )
    Row(
        Modifier
            .clip(CircleShape).background(fill)
            .border(0.8.dp, if (on) c.accent else c.accent.copy(alpha = if (c.dark) 0.45f else 0.55f), CircleShape)
            .pressClick(0.97f, onClick = onClick)
            .semantics { selected = on }
            .testTag("chip.$title")
            .heightIn(min = 32.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = ink, fontSize = 13.5.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
    }
}

/** One horizontally scrolling filter-chip row; right edge fades. */
@Composable
private fun <T> FilterChipRow(
    items: List<T>,
    label: (T) -> String,
    isSelected: (T) -> Boolean,
    onSelect: (T) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().fadeEnd().horizontalScroll(rememberScrollState())
            .padding(end = 24.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { item -> FilterChip(label(item), isSelected(item)) { onSelect(item) } }
    }
}

/** Real gold figure for a cell/row: heat when the source reports it, else episode count. Never a rating. */
private fun goldFigure(s: HGSeries): Pair<String, String>? = when {
    s.playCount > 0 -> DS.count(s.playCount) to "热度"
    s.episodeCount > 0 -> "${s.episodeCount}" to "集"
    else -> null
}

/**
 * Grid / shelf cell, shared by home shelves and this page: borderless
 * poster laid straight on the page ground (dark: small radius + hairline
 * rim; light: large radius, translucent-white rim, soft downward shadow),
 * serif title, weakened meta, and the real heat/episode figure in gold
 * serif italic at the meta line's trailing end.
 *
 * [editorialHome] is the home-shelf variant (reference two-column card):
 * in-image top-left tag label (first two tags, gold dot under it), the
 * episode count back on the title's meta line at the left
 * (分类 · 题材 · N集) instead of stripped into the gold figure, the real
 * heat/follow figure at the right — number 14sp gold italic serif,
 * 万/亿 unit and 热度/追剧 label split out at 10.5sp grey in the render
 * layer only (DS.count's output format is untouched; HGSeries has no
 * rating — never a star, never an invented number; no real heat/follow
 * count means no figure) — a 15sp Medium title, ~11sp meta, and a local
 * 12dp corner. Default false keeps the shared category/search/actor
 * look exactly as-is; the global radiusThumb token is untouched.
 *
 * [compact] is the home height-budget tier (home BoardShelf only, with
 * [editorialHome]): cover aspect 1.55 -> 1.72, title on an 18sp line
 * 6dp under the cover, meta row min 24 -> 20dp. At 390dp (19.5dp
 * margins, 10dp column gap, 170.5dp card) one row is
 * 170.5/1.72 + 6 + 18 + 2 + 20 = ~145dp, inside the 152dp row budget.
 * Default (`false`) keeps category/search/actor cells pixel-identical.
 */
@Composable
internal fun PosterCell(s: HGSeries, rank: Int?, subtitle: String? = null, onOpen: (String) -> Unit, modifier: Modifier = Modifier, coverAspect: Float = 1.55f, editorialHome: Boolean = false, compact: Boolean = false) {
    val c = IdjThemeColors
    Column(modifier.pressClick(0.97f, label = s.title) {
        com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
        onOpen(s.seriesId)
    }) {
        // Home figure is heat/follow only: episodes live on the left meta
        // line there, so they must not double as the right-hand figure.
        val figure = if (editorialHome) {
            when {
                s.playCount > 0 -> DS.count(s.playCount) to "热度"
                s.followCount > 0 -> DS.count(s.followCount) to "追剧"
                else -> null
            }
        } else {
            goldFigure(s)
        }
        val posterShape = RoundedCornerShape(if (editorialHome) 12.dp else c.radiusThumb)
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (compact) 1.72f else coverAspect)
                .then(
                    if (c.dark) {
                        Modifier.border(0.7.dp, c.hairline, posterShape)
                    } else {
                        Modifier
                            .shadow(c.cardElevation, posterShape, ambientColor = c.shadowSoft, spotColor = c.shadowSoft)
                            .border(0.7.dp, c.cardBorder, posterShape)
                    }
                ),
        ) {
            // Episode figure below already carries the count; the poster
            // badge only adds progress when heat is the gold figure. On
            // the home variant the count sits on the meta line, so no
            // in-image episode badge at all.
            PosterArt(
                s.cover, Modifier.fillMaxSize(), rank = rank,
                // Null = theme radiusThumb (shared path unchanged); the
                // home variant's true 12dp is honoured as-is.
                corner = if (editorialHome) 12.dp else null,
                badge = if (editorialHome || figure?.second == "集") null else HomeFmt.progress(s)?.let { DS.spaced(it) },
            )
            if (editorialHome && rank == null) {
                val tagLabel = s.tags.map { it.trim() }.filter { it.isNotEmpty() }
                    .distinct().take(2).joinToString(" · ")
                if (tagLabel.isNotEmpty()) {
                    // Reference label is bare ivory text over the cover
                    // with a neutral ivory dot beneath (gold reserved
                    // for wave + heat figure); a short top scrim keeps it
                    // legible on bright covers without a pill.
                    Box(
                        Modifier.align(Alignment.TopStart).fillMaxWidth().height(48.dp)
                            .clip(posterShape)
                            .background(
                                Brush.verticalGradient(
                                    0f to Color(0xFF0D0B09).copy(alpha = 0.36f),
                                    1f to Color.Transparent,
                                ),
                            ),
                    )
                    Column(Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 8.dp)) {
                        Text(
                            tagLabel, color = Color(0xFFEFE8DC), fontFamily = FontFamily.Serif,
                            fontSize = 11.sp, letterSpacing = 0.04.em, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(
                            Modifier.padding(top = 4.dp).size(3.dp)
                                .clip(CircleShape).background(Color(0xFFEFE8DC).copy(alpha = 0.85f)),
                        )
                    }
                }
            }
        }
        Text(
            s.title, color = c.text, fontFamily = IdjSerifFamily,
            // Home variant title 14 -> 15sp weight 400; the shared
            // category/search path keeps its exact sizes.
            fontSize = if (editorialHome) 15.sp else if (compact) 14.sp else 15.sp,
            lineHeight = if (compact) 18.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
            fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = if (compact) 6.dp else 8.dp),
        )
        // Meta stays weakened; strip the figure's own number out of a
        // caller-supplied subtitle so it is not printed twice. The home
        // variant instead derives its left line from the series itself
        // (分类 · 题材 · 集数, 更新至 kept when the source reports it), so
        // the episode count the default path strips into the figure is
        // back on the left and a caller subtitle cannot reintroduce it
        // as a duplicate.
        var meta: String
        if (editorialHome) {
            val episodeLabel = HomeFmt.progress(s)?.takeIf { it.contains("更新至") }
                ?: if (s.episodeCount > 0) "${s.episodeCount}集" else null
            // With a wide heat/follow figure on the right, two tags +
            // episodes ellipsise the episode count away at half-card
            // width (逆袭 · 复仇 · 7…); the in-image label already
            // carries both tags, so the meta line keeps one tag and
            // the full episode count. No figure: both tags fit.
            val metaTags = if (figure != null) 1 else 2
            meta = (s.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(metaTags) +
                listOfNotNull(episodeLabel)).joinToString(" · ")
            if (meta.isEmpty() && !subtitle.isNullOrBlank()) {
                meta = subtitle
                val dupes = listOf(
                    " · ${DS.count(s.playCount)}热度", "${DS.count(s.playCount)}热度",
                    " · ${DS.count(s.followCount)}追剧", "${DS.count(s.followCount)}追剧",
                )
                for (dupe in dupes) meta = meta.replace(dupe, "")
                meta = meta.trim().trim('·').trim()
            }
        } else {
            meta = subtitle ?: s.tags.take(2).joinToString(" · ")
            if (figure != null) {
                val dupes = listOf(
                    " · ${s.episodeCount} 集", "${s.episodeCount} 集",
                    " · ${s.episodeCount}集", "${s.episodeCount}集",
                    " · ${DS.count(s.playCount)}热度", "${DS.count(s.playCount)}热度",
                    " · ${HomeFmt.count(s.playCount)}热度", "${HomeFmt.count(s.playCount)}热度",
                )
                for (dupe in dupes) meta = meta.replace(dupe, "")
                meta = meta.trim().trim('·').trim()
            }
            if (meta.isEmpty()) meta = s.tags.take(2).joinToString(" · ")
        }
        if (meta.isNotEmpty() || figure != null) {
            Row(
                // Fixed minimum height on the home variant keeps shelf
                // rows on one baseline whether or not a real figure exists.
                Modifier.padding(top = if (compact) 2.dp else 3.dp)
                    .then(
                        when {
                            compact -> Modifier.heightIn(min = 20.dp)
                            editorialHome -> Modifier.heightIn(min = 24.dp)
                            else -> Modifier
                        },
                    ),
                // editorialHome children align by baseline below, so the
                // row's verticalAlignment only governs the other variants.
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    meta, color = c.tertiary, fontSize = 11.5.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                        .then(if (editorialHome) Modifier.alignByBaseline() else Modifier),
                )
                if (figure != null) {
                    if (editorialHome) {
                        // Figure stepped down 19 -> 14sp (title
                        // scale, no longer shouting over the card):
                        // split DS.count's "512.6 万" / "1.2 亿" /
                        // "1234" in the render layer only — the number
                        // alone is neutral-ink italic serif (gold on
                        // the home screen is reserved for exactly two
                        // instances: the masthead wave + the hero heat
                        // figure; repeated card figures stay neutral),
                        // the 万/亿 unit and the 热度/追剧 label are
                        // 10.5sp grey.
                        // No star, no rating.
                        // Number / 万 / 热度 share one text baseline
                        // (alignByBaseline), matching HomePosterCard.
                        val figureParts = figure.first.split(" ", limit = 2)
                        Text(
                            figureParts[0], color = c.text,
                            fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
                            fontSize = 14.sp, lineHeight = 17.sp, maxLines = 1,
                            modifier = Modifier.padding(start = 8.dp).alignByBaseline(),
                        )
                        if (figureParts.size > 1) Text(
                            figureParts[1], color = c.tertiary, fontSize = 10.5.sp,
                            maxLines = 1, modifier = Modifier.padding(start = 2.dp).alignByBaseline(),
                        )
                        Text(
                            figure.second, color = c.tertiary, fontSize = 10.5.sp,
                            maxLines = 1, modifier = Modifier.padding(start = 3.dp).alignByBaseline(),
                        )
                    } else {
                        Text(
                            "${figure.first} ${figure.second}", color = c.accent,
                            fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
                            fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Directory-style ranked row: gold italic serif numeral (01…), serif row
 * title over weakened tag meta, real heat/episode count at the trailing
 * end. Hairline separation is the caller's (between rows).
 */
@Composable
internal fun RankRow(s: HGSeries, rank: Int, onOpen: (String) -> Unit) {
    val c = IdjThemeColors
    Row(
        Modifier.fillMaxWidth().pressClick(0.98f, label = s.title) {
            com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
            onOpen(s.seriesId)
        }.padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            "%02d".format(rank), color = c.accent, fontFamily = FontFamily.Serif,
            fontStyle = FontStyle.Italic, fontSize = 20.sp, maxLines = 1,
            modifier = Modifier.widthIn(min = 36.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                s.title, color = c.text, fontFamily = IdjSerifFamily, fontSize = 17.sp,
                fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val meta = ((s.tags + if (s.isNew) listOf("新剧") else emptyList()).take(3) +
                listOfNotNull(if (s.playCount > 0) HomeFmt.progress(s)?.let { DS.spaced(it) } else null))
                .joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(
                    meta, color = c.tertiary, fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        goldFigure(s)?.let { (value, unit) ->
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    value, color = c.accent, fontFamily = FontFamily.Serif,
                    fontStyle = FontStyle.Italic, fontSize = 16.sp, maxLines = 1,
                )
                Text(unit, color = c.tertiary, fontSize = 10.sp, letterSpacing = 0.16.em, maxLines = 1)
            }
        }
    }
}

/** Board grids (BoardScreen) use the same redesigned cell. */
@Composable
internal fun NumberedPosterCell(s: HGSeries, rank: Int?, onOpen: (String) -> Unit) = PosterCell(s, rank, null, onOpen, Modifier.padding(bottom = 16.dp))


class CategoryState : androidx.lifecycle.ViewModel() {
    val scope get() = viewModelScope
    val filterMode = mutableStateOf(com.iduanju.jiebudiao.BuildConfig.DEBUG && com.iduanju.jiebudiao.ui.UiEvidence.page == "filter")
    val rankPluginId = mutableStateOf("")
    val filterPluginId = mutableStateOf("")
    val selectedGroup = mutableStateOf("")
    val selectedCatId = mutableStateOf("")
    val rankCats = androidx.compose.runtime.mutableStateListOf<com.iduanju.jiebudiao.core.cms.CMSCategory>()
    val panel = mutableStateOf<HGPanel?>(null)
    val panelErr = mutableStateOf<String?>(null)
    val selected = androidx.compose.runtime.mutableStateMapOf<String, List<String>>()
    val names = androidx.compose.runtime.mutableStateMapOf<String, String>()
    val items = androidx.compose.runtime.mutableStateListOf<HGSeries>()
    val nextOffset = androidx.compose.runtime.mutableIntStateOf(0)
    val session = mutableStateOf<String?>(null)
    val hasMore = mutableStateOf(false)
    val loading = mutableStateOf(false)
    val err = mutableStateOf<String?>(null)
    val gen = androidx.compose.runtime.mutableIntStateOf(0)
    val panelGen = androidx.compose.runtime.mutableIntStateOf(0)
    var loadedKey: String? = null
    val grid = androidx.compose.foundation.lazy.grid.LazyGridState()
}

/** Smoothstep 0..1 (HomeScreen channel-strip parity), clamped. */
private fun categorySmoothStep(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Reduced-motion icon cross-fade dip: out by half progress, back in after. */
private fun categoryIconDip(p: Float): Float =
    if (p < 0.5f) 1f - categorySmoothStep(p / 0.5f)
    else categorySmoothStep((p - 0.5f) / 0.5f)

/**
 * Mid-morph tap gate for fading chrome controls: consumes the release in
 * the Initial pass (before the child control's Main-pass click) so an
 * invisible control cannot fire, while press/move stay free for grid
 * scrolling. Applied only past half progress; at full collapse the
 * expanded controls are uncomposed and taps reach the grid.
 */
private fun releaseGate(): Modifier = Modifier.pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Release) {
                event.changes.forEach { it.consume() }
            }
        }
    }
}
