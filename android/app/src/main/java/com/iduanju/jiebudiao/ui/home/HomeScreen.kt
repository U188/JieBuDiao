package com.iduanju.jiebudiao.ui.home

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.iduanju.jiebudiao.ui.components.*
import dev.chrisbanes.haze.hazeSource

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.runtime.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.cms.CMSSite
import com.iduanju.jiebudiao.core.hongguo.HGRankGenre
import com.iduanju.jiebudiao.core.hongguo.HGRankSub
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.Routes
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Mirrors iOS HomeSource / HomeTab (HomeView.swift). */
enum class HomeSource(val label: String) { hongguo("红果"), huangguo("黄果"), ai("AI剧"), manga("漫画"), novel("小说") }

sealed class HomeTab(val subLabel: String) {
    data class Hongguo(val g: HGRankGenre) : HomeTab(
        when (g) { HGRankGenre.all -> "全部榜单"; HGRankGenre.ai -> "红果 AI剧"; else -> g.label }
    )
    data object ActorRank : HomeTab("剧星榜")
}

fun HomeSource.subs(): List<HomeTab> = when (this) {
    HomeSource.hongguo -> listOf(HomeTab.Hongguo(HGRankGenre.all), HomeTab.Hongguo(HGRankGenre.human), HomeTab.Hongguo(HGRankGenre.comic), HomeTab.ActorRank)
    HomeSource.ai -> listOf(HomeTab.Hongguo(HGRankGenre.ai))
    else -> emptyList()
}

sealed interface BoardSpec {
    val id: String
    val title: String
    val isRank: Boolean
    val route: String
    fun fetch(page: Int = 1, offset: Int = 0, sessionId: String? = null, seenIds: List<String> = emptyList()): com.iduanju.jiebudiao.core.hongguo.HGPage

    data class Hongguo(val genre: HGRankGenre, val sub: HGRankSub) : BoardSpec {
        override val id get() = "hg-${genre.name}-${sub.name}"
        override val title get() = (if (genre == HGRankGenre.all) "" else genre.label) + sub.label + "榜"
        override val isRank get() = true
        override val route get() = "board/${genre.name}/${sub.name}"
        override fun fetch(page: Int, offset: Int, sessionId: String?, seenIds: List<String>) =
            IdjApp.instance.hongguo.rank(sub, genre, offset, seenIds)
    }

    data class Plugin(val pluginId: String, val catId: String, override val title: String, override val isRank: Boolean = false) : BoardSpec {
        override val id get() = "pl-$pluginId-$catId"
        override val route get() = "plugin-board/${android.net.Uri.encode(pluginId)}/${android.net.Uri.encode(catId)}/${android.net.Uri.encode(title)}/$isRank"
        override fun fetch(page: Int, offset: Int, sessionId: String?, seenIds: List<String>) =
            IdjApp.instance.plugins.video(pluginId).listBoard(catId, page = page, offset = if (seenIds.isEmpty()) null else offset, sessionId = sessionId, seenIds = seenIds)
    }
}

/** First-page cache per board (iOS BoardCache). */
object BoardCache {
    val items = mutableStateMapOf<String, List<HGSeries>>()
    val failed = mutableStateMapOf<String, String>()
    private val loading = HashSet<String>()
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)

    fun seed(boardId: String, list: List<HGSeries>) {
        if (list.isNotEmpty() && !items.containsKey(boardId)) {
            items[boardId] = list.distinctBy { it.seriesId }
            failed.remove(boardId)
        }
    }

    fun invalidate(pluginId: String) {
        val prefix = "pl-$pluginId-"
        items.keys.filter { it.startsWith(prefix) }.forEach { items.remove(it) }
        failed.keys.filter { it.startsWith(prefix) }.forEach { failed.remove(it) }
    }

    /** 清空缓存并把「加载中」标记一起复位；重建后由调用方推进 [HomeCacheRevision] 触发首页重载。 */
    fun clearAll() {
        synchronized(loading) { loading.clear() }
        items.clear()
        failed.clear()
    }

    /** The running request (null when there is nothing to load), for callers that show its progress. */
    fun load(b: BoardSpec, force: Boolean = false): kotlinx.coroutines.Job? {
        synchronized(loading) { if (b.id in loading || (!force && items.containsKey(b.id))) return null; loading.add(b.id) }
        // Repository lifetime, not the current composition: even an early navigation away keeps the result.
        return scope.launch {
            try {
                android.util.Log.i("IDJ", "board fetch ${b.id}")
                val r = withContext(Dispatchers.IO) { b.fetch(page = 1).items }
                items[b.id] = r.distinctBy { it.seriesId }; failed.remove(b.id)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { failed[b.id] = e.message ?: "加载失败"; android.util.Log.w("IDJ", "board ${b.id} failed: $e") }
            finally { synchronized(loading) { loading.remove(b.id) } }
        }
    }
}

object HomeFmt {
    fun count(n: Long): String = when {
        n >= 100_000_000 -> String.format("%.1f亿", n / 100_000_000.0)
        n >= 10_000 -> String.format("%.1f万", n / 10_000.0)
        else -> n.toString()
    }
    fun metaLine(s: HGSeries): String = when {
        s.episodeCount > 0 && s.playCount > 0 -> "${s.episodeCount}集 · ${count(s.playCount)}热度"
        s.episodeCount > 0 -> "${s.episodeCount}集"
        s.playCount > 0 -> count(s.playCount) + "热度"
        else -> s.subtitle ?: ""
    }
    fun meta(s: HGSeries): String {
        val genres = s.tags.take(2).joinToString(" · ")
        val parts = listOfNotNull(genres.ifEmpty { null }, if (s.episodeCount > 0) "${s.episodeCount}集" else null)
        return if (parts.isEmpty()) metaLine(s) else parts.joinToString(" · ")
    }
    /** Only 「更新至N集 / 全N集」. */
    fun progress(s: HGSeries): String? {
        s.subtitle?.let { if (it.contains("更新至") || it.startsWith("全")) return it }
        return if (s.episodeCount > 0) "全${s.episodeCount}集" else null
    }
}

fun formatCount(n: Long) = HomeFmt.count(n)

/** Cross-screen handoff when user picks "仅搜此文件夹" from a Home folder long-press menu. */
object SearchFolderJump {
    var folderId: String? = null
}

internal fun folderIconVector(icon: String, locked: Boolean): ImageVector = when {
    locked -> Icons.Outlined.Lock
    icon == "bolt" -> Icons.Outlined.Bolt
    icon == "film" -> Icons.Outlined.Movie
    icon == "server" -> Icons.Outlined.Dns
    icon == "live" -> Icons.Outlined.LiveTv
    icon == "comic" -> Icons.Outlined.MenuBook
    else -> Icons.Outlined.Folder
}

/** A feed tells the home header whether it is scrolled; the header then pins (iOS `onScrolled`). */
internal val LocalFeedScrolled = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/**
 * A feed registers how to scroll itself back to the top; registration returns
 * an identity-safe unregister (disposing a stale feed cannot remove the
 * callback a successor feed just registered for the same pager page).
 * HomeScreen keeps one callback per pager page and hands the current page's
 * to RootScreen, whose collapsed dock button invokes it.
 */
internal val LocalFeedScrollToTop = staticCompositionLocalOf<(() -> Unit) -> () -> Unit> { { {} } }

/**
 * Height of the floating home header (status inset + title row + member strip),
 * provided by HomeScreen to every pager feed. Immersion model (spec §三.3):
 * the pager fills the screen and content scrolls under the status bar; the
 * header overlays it and slides away with the feed scroll, while each feed
 * pads its top by this inset so nothing starts underneath the title row.
 * 0 outside the home pager (standalone screens keep their own insets).
 */
internal val LocalHomeTopInset = staticCompositionLocalOf { 0.dp }

/**
 * The header's current hide offset in px (0 = fully shown), shared so strips
 * that travel with the title row (AI source switch) can translate in lockstep
 * from their graphicsLayer without recomposing on every scroll frame.
 */
internal val LocalHomeHeaderOffset = staticCompositionLocalOf<androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>?> { null }

/**
 * Top content padding for a home feed. With a sticky category strip, the
 * strip itself carries the status-bar spacer (see [HomeCategorySticky]), so
 * the list pads only the header height below the status bar and the strip
 * lands exactly under the title row at rest, then sticks at the very top
 * with its chips below the status bar. Without a strip the first item pads
 * the full header height.
 */
@Composable
internal fun homeFeedTopPadding(hasStickyStrip: Boolean): Dp {
    val inset = LocalHomeTopInset.current
    if (!hasStickyStrip || inset == 0.dp) return inset
    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    return (inset - status).coerceAtLeast(0.dp)
}

/**
 * Sticky category strip shell: a transparent status-bar spacer above the
 * liquid-glass chip bar. At rest the spacer is invisible (page ground shows
 * through, strip sits under the title row); once stuck at the viewport top,
 * feed content scrolls through the spacer under HomeScreen's status scrim
 * and beneath the glass, chips clear of the status icons. Glass fades in
 * only when [pinned] (dsPinned), so the strip is bare serif text at rest.
 */
@Composable
internal fun HomeCategorySticky(pinned: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val inset = LocalHomeTopInset.current
    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Column(modifier.fillMaxWidth()) {
        if (inset > 0.dp && status > 0.dp) Spacer(Modifier.height(status))
        Box(Modifier.fillMaxWidth().dsPinned(pinned, LocalHazeState.current)) { content() }
    }
}

@Composable
internal fun ReportScrolled(scrolled: () -> Boolean) {
    val report = LocalFeedScrolled.current
    val latest by rememberUpdatedState(scrolled)
    LaunchedEffect(report) { snapshotFlow { latest() }.collect { report(it) } }
}

@Composable
internal fun ReportScrolled(list: LazyListState) {
    ReportScrolled { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 12 }
    // The list state is right here, so this feed can also serve the collapsed
    // dock's tap-to-top. Registration is keyed by pager page in HomeScreen,
    // so a neighbouring page composing during a swipe cannot steal the tap.
    val register = LocalFeedScrollToTop.current
    val scope = rememberCoroutineScope()
    DisposableEffect(list, register) {
        val unregister = register { scope.launch { list.animateScrollToItem(0) } }
        onDispose { unregister() }
    }
}

/** Grid feeds (CMS / plugin FeedGrid, manga): same report + tap-to-top registration as lists. */
@Composable
internal fun ReportScrolled(grid: LazyGridState) {
    ReportScrolled { grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 12 }
    val register = LocalFeedScrollToTop.current
    val scope = rememberCoroutineScope()
    DisposableEffect(grid, register) {
        val unregister = register { scope.launch { grid.animateScrollToItem(0) } }
        onDispose { unregister() }
    }
}

/** Space the floating tab bar (beside the tablet rail: only the system bar) covers at the bottom of a root page. */
@Composable
internal fun rootBottomInset(): Dp =
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (LocalLayoutMetrics.current.useRail) 8.dp else 72.dp

@Composable
fun HomeScreen(
    onOpenDetail: (String) -> Unit,
    onSearch: () -> Unit = {},
    onPlay: (String) -> Unit = {},
    onOpenManga: (String) -> Unit = {},
    onImmersiveChanged: (Boolean) -> Unit = {},
    // Dock collapse signal for RootScreen (spec §三.4): true only while the
    // current feed is actively scrolling down away from the top. Scrolling
    // back up, settling, or returning to the top expands the full dock even
    // though the title row stays pinned. RootScreen gates it on
    // route == "home"; disposal also reports false.
    onFeedScrolledChanged: (Boolean) -> Unit = {},
    // Registers (or with null, unregisters) the current feed's scroll-to-top
    // for RootScreen's collapsed dock button.
    onRegisterScrollToTop: ((() -> Unit)?) -> Unit = {},
) {
    val c = IdjThemeColors
    val settings = IdjApp.instance.settings
    val allManageable by remember { derivedStateOf { allManageableHomePages() } }
    val topEntries by remember { derivedStateOf { homeTopBarEntries(allManageable) } }
    val pages by remember { derivedStateOf { homePages() } }
    val pager = rememberPagerState { pages.size }
    var editingFolder by remember { mutableStateOf<com.iduanju.jiebudiao.data.HomeFolder?>(null) }
    var showCreateFolder by remember { mutableStateOf(false) }
    var createFolderSeedKey by remember { mutableStateOf<String?>(null) }
    var renamingPage by remember { mutableStateOf<HomePageRef?>(null) }
    var homeToast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(homeToast) {
        if (homeToast != null) { delay(2200); homeToast = null }
    }
    LaunchedEffect(pages.size) {
        if (pages.isNotEmpty() && pager.currentPage >= pages.size) {
            pager.scrollToPage(pages.lastIndex)
        }
    }
    LaunchedEffect(HomeJump.label, pages.size) {
        val label = HomeJump.label ?: return@LaunchedEffect
        val i = pages.indexOfFirst { it.label == label }
        if (i >= 0) { pager.scrollToPage(i); HomeJump.label = null }
    }
    val scope = rememberCoroutineScope()
    var tabScrollJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val jumpToPage: (Int) -> Unit = { target ->
        val clamped = target.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        tabScrollJob?.cancel()
        tabScrollJob = scope.launch {
            // Direct jump across >1 tab prevents sweeping intermediate plugin tabs and cancelled-animation snap-backs.
            if (kotlin.math.abs(clamped - pager.currentPage) <= 1) {
                pager.animateScrollToPage(clamped)
            } else {
                pager.scrollToPage(clamped)
            }
        }
    }
    val scrolled = remember { mutableStateMapOf<String, Boolean>() }
    val current by remember { derivedStateOf { pages[pager.currentPage.coerceIn(0, pages.size - 1)] } }
    LaunchedEffect(current.key) {
        val f = settings.homeFolders.firstOrNull { current.key in it.sourceKeys }
        if (f != null) settings.setFolderLastActive(f.id, current.key)
        topEntries.filterIsInstance<HomeTopEntry.Group>().firstOrNull { e -> e.members.any { it.key == current.key } }
            ?.let { HomeTypeGroupLastActive.map[it.group.type] = current.key }
    }
    val activeFolderEntry by remember {
        derivedStateOf {
            topEntries.filterIsInstance<HomeTopEntry.Folder>().firstOrNull { e ->
                (!e.folder.locked || e.folder.id in settings.unlockedFolderIds) && e.members.any { it.key == current.key }
            }
        }
    }
    val activeGroupEntry by remember {
        derivedStateOf {
            topEntries.filterIsInstance<HomeTopEntry.Group>().firstOrNull { e ->
                e.members.any { it.key == current.key }
            }
        }
    }
    val density = LocalDensity.current
    // Dock collapse (spec §三.4) is driven by scroll direction + settle, not
    // by pinned alone: every feed reports its own pinned/scroll-to-top via
    // ReportScrolled (list, grid, manga and novel alike), while this nested
    // connection watches the current page's vertical scroll. Scrolling down
    // (consumed.y < 0) past a small accumulated threshold collapses the dock
    // to the circle; scrolling back up past the threshold, or 700ms without
    // scroll movement (fling included: it keeps reporting), expands it again
    // so the other tabs stay reachable mid-feed.
    // True immersion (spec §三.3): the pager fills the screen, content
    // scrolls under the status bar, and the floating header (title row +
    // member strip) translates away glued 1:1 to the feed scroll — no
    // in-place fold. Per-page offsets are remembered so switching back to a
    // scrolled page restores its header state. Manga/novel keep a fixed
    // header (own search / bookshelf chrome); their content pads the header
    // height and scrolls under its glass instead.
    val immersivePage by remember {
        derivedStateOf {
            current.target != HomeSource.manga && current.target != HomeSource.novel &&
                current.target != "empty-plugins"
        }
    }
    val headerAnim = remember { androidx.compose.animation.core.Animatable(0f) }
    val headerOffsetByKey = remember { HashMap<String, Float>() }
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val dockCollapsedState = remember { mutableStateOf(false) }
    var dockCollapsed by dockCollapsedState
    val dockScrollAcc = remember { floatArrayOf(0f) }
    val feedScrollConnection = remember(density) {
        val threshold = with(density) { 24.dp.toPx() }
        var settleJob: kotlinx.coroutines.Job? = null
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                if (consumed.y == 0f) return Offset.Zero
                // Reset the accumulator on direction change so jitter at a
                // standstill cannot creep over the threshold.
                if ((dockScrollAcc[0] < 0f) != (consumed.y < 0f)) dockScrollAcc[0] = 0f
                dockScrollAcc[0] += consumed.y
                if (immersivePage && headerHeightPx > 0) {
                    // Glued 1:1 (snap, never tweened) so the title row moves
                    // exactly with the content edge it overlays.
                    val next = ((headerOffsetByKey[current.key] ?: 0f) - consumed.y)
                        .coerceIn(0f, headerHeightPx.toFloat())
                    headerOffsetByKey[current.key] = next
                    scope.launch { headerAnim.snapTo(next) }
                }
                when {
                    dockScrollAcc[0] < -threshold && scrolled[current.key] == true -> dockCollapsedState.value = true
                    dockScrollAcc[0] > threshold -> dockCollapsedState.value = false
                }
                settleJob?.cancel()
                settleJob = scope.launch {
                    delay(700)
                    dockCollapsedState.value = false
                    dockScrollAcc[0] = 0f
                }
                return Offset.Zero
            }
        }
    }
    // A page switch starts expanded; the new page's own scroll re-collapses.
    LaunchedEffect(current.key) { dockCollapsed = false; dockScrollAcc[0] = 0f }
    var novelFullScreen by remember { mutableStateOf(false) }
    val immersive by remember { derivedStateOf { current.target == HomeSource.novel && novelFullScreen } }
    LaunchedEffect(immersive) { onImmersiveChanged(immersive) }
    DisposableEffect(Unit) { onDispose { onImmersiveChanged(false) } }
    val pinned by remember { derivedStateOf { scrolled[current.key] == true } }
    // Page switch / fixed-header page: settle the header to that page's
    // remembered offset (a page restored mid-scroll starts hidden).
    LaunchedEffect(current.key, immersivePage) {
        if (!immersivePage) {
            headerAnim.animateTo(0f, DS.panel())
        } else {
            val target = headerOffsetByKey[current.key]
                ?: if (scrolled[current.key] == true) headerHeightPx.toFloat() else 0f
            headerOffsetByKey[current.key] = target
            headerAnim.animateTo(target, DS.panel())
        }
    }
    // Back at the top the header is fully shown, whatever the delta math left.
    LaunchedEffect(pinned, current.key) {
        if (!pinned && immersivePage) {
            headerOffsetByKey[current.key] = 0f
            if (headerAnim.value > 0f) headerAnim.animateTo(0f, DS.panel())
        }
    }
    // Member strip appearing/disappearing changes the header height; clamp
    // remembered offsets so the header never reappears late.
    LaunchedEffect(headerHeightPx) {
        if (headerHeightPx > 0) {
            for ((k, v) in headerOffsetByKey) {
                if (v > headerHeightPx) headerOffsetByKey[k] = headerHeightPx.toFloat()
            }
            if (headerAnim.value > headerHeightPx) headerAnim.snapTo(headerHeightPx.toFloat())
        }
    }
    // Report collapse upward: collapsed only while pinned AND actively
    // scrolling down (see feedScrollConnection). At the top the dock is
    // always expanded, whatever the last scroll direction was.
    val latestOnFeedScrolledChanged by rememberUpdatedState(onFeedScrolledChanged)
    val latestOnRegisterScrollToTop by rememberUpdatedState(onRegisterScrollToTop)
    LaunchedEffect(pinned, dockCollapsed) {
        if (!pinned) dockCollapsed = false
        latestOnFeedScrolledChanged(pinned && dockCollapsed)
    }
    val scrollToTopByKey = remember { HashMap<String, () -> Unit>() }
    val latestCurrent by rememberUpdatedState(current)
    // Keyed on Unit, not the callbacks: a fresh lambda identity from the
    // parent must not unregister / report false mid-scroll.
    DisposableEffect(Unit) {
        latestOnRegisterScrollToTop {
            val key = latestCurrent.key
            val feedScrollToTop = scrollToTopByKey[key]
            if (feedScrollToTop != null) {
                feedScrollToTop()
            } else {
                // No feed registered a scroll-to-top for this page (e.g. the
                // empty-plugins page): expand the dock only. Never clear
                // scrolled[key] here — that desynced pinned from the real
                // scroll position, and snapshotFlow would not re-report an
                // unchanged value until the user manually returned to top.
                dockCollapsedState.value = false
            }
        }
        onDispose {
            latestOnRegisterScrollToTop(null)
            latestOnFeedScrolledChanged(false)
        }
    }
    val ctx = LocalContext.current
    var folderUnlockInProgress by remember { mutableStateOf(false) }
    var pendingFolderUnlock by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showFallbackDialog by remember { mutableStateOf(false) }
    var fallbackSetup by remember { mutableStateOf(false) }
    var pendingSensitiveAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingAuthFolderId by remember { mutableStateOf<String?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) settings.relockFolders()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val legacyFolderAuthLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val onSuccess = pendingFolderUnlock
        pendingFolderUnlock = null
        folderUnlockInProgress = false
        if (result.resultCode == android.app.Activity.RESULT_OK) onSuccess?.invoke()
        else { pendingSensitiveAction = null; pendingAuthFolderId = null }
    }
    val navGo = com.iduanju.jiebudiao.ui.LocalNavigate.current
    fun withFolderAuth(folder: com.iduanju.jiebudiao.data.HomeFolder, action: () -> Unit) {
        if (!folder.locked || folder.id in settings.unlockedFolderIds) { action(); return }
        val activity = ctx.findActivity() ?: return
        pendingSensitiveAction = action
        pendingAuthFolderId = folder.id
        when (FolderUnlockAuth.preflight(activity, FolderFallbackPassword.isSet(ctx))) {
            FolderUnlockAuth.Preflight.FALLBACK_PASSWORD -> { fallbackSetup = false; showFallbackDialog = true }
            FolderUnlockAuth.Preflight.NONE -> {
                // One-time migration for folders created before auth requirements existed.
                // Set the fallback password first, then continue this exact gated action.
                fallbackSetup = true
                showFallbackDialog = true
            }
            else -> {
                pendingFolderUnlock = {
                    settings.markFolderUnlocked(folder.id, true)
                    pendingSensitiveAction?.invoke()
                    pendingSensitiveAction = null
                }
                val started = FolderUnlockAuth.authenticate(activity, folder.name, { legacyFolderAuthLauncher.launch(it) }) { result ->
                    val done = pendingFolderUnlock; pendingFolderUnlock = null
                    when (result) {
                        FolderUnlockAuth.Result.Success -> done?.invoke()
                        FolderUnlockAuth.Result.FallbackToPassword -> {
                            if (!FolderFallbackPassword.isSet(ctx) && android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.P && FolderUnlockAuth.preflight(activity, false) == FolderUnlockAuth.Preflight.DEVICE_CREDENTIAL) {
                                val keyguard = activity.getSystemService(android.content.Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
                                val intent = try { @Suppress("DEPRECATION") keyguard?.createConfirmDeviceCredentialIntent("解锁私密文件夹", "验证身份以打开「${folder.name}」") } catch (_: Exception) { null }
                                if (intent != null) { pendingFolderUnlock = { settings.markFolderUnlocked(folder.id, true); pendingSensitiveAction?.invoke(); pendingSensitiveAction = null }; legacyFolderAuthLauncher.launch(intent) }
                                else { fallbackSetup = true; showFallbackDialog = true }
                            } else if (FolderFallbackPassword.isSet(ctx)) {
                                fallbackSetup = false
                                showFallbackDialog = true
                            } else { fallbackSetup = true; showFallbackDialog = true }
                        }
                        else -> pendingSensitiveAction = null
                    }
                }
                if (!started) { pendingFolderUnlock = null; pendingSensitiveAction = null }
            }
        }
    }
    fun withLockPrerequisite(folder: com.iduanju.jiebudiao.data.HomeFolder, action: () -> Unit) {
        if (FolderFallbackPassword.isSet(ctx)) { action(); return }
        val activity = ctx.findActivity()
        if (activity != null && FolderUnlockAuth.preflight(activity, false) != FolderUnlockAuth.Preflight.NONE) {
            action()
            return
        }
        pendingSensitiveAction = action
        pendingAuthFolderId = null
        fallbackSetup = true
        showFallbackDialog = true
    }
    var showOnboarding by remember {
        val sp = ctx.getSharedPreferences("idj", android.content.Context.MODE_PRIVATE)
        val done = sp.getBoolean("stv.onboarding.done", false)
        val empty = IdjApp.instance.plugins.plugins.isEmpty() && IdjApp.instance.cms.sites.isEmpty()
        if (!done && !empty) sp.edit().putBoolean("stv.onboarding.done", true).apply()
        mutableStateOf(!done && empty)
    }
    fun dismissOnboarding() {
        ctx.getSharedPreferences("idj", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("stv.onboarding.done", true).apply()
        showOnboarding = false
    }

    val haze = remember { dev.chrisbanes.haze.HazeState() }
    val statusInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // Header height feeds LocalHomeTopInset; estimate until first measure so
    // feeds never start under the title row. The row is min-height and grows
    // with font scale, hence the sp-derived term (jk-better-layout: plan for
    // growth, min-height over fixed height).
    val titleRowEstimate = maxOf(60.dp, with(density) { (30.sp * 1.12f).toDp() } + 7.dp)
    val headerInset = if (headerHeightPx > 0) with(density) { headerHeightPx.toDp() }
        else statusInset + 6.dp + titleRowEstimate +
            if (activeFolderEntry != null || activeGroupEntry != null) 34.dp else 0.dp
    Box(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.fillMaxSize()) { AmbientGlow(visible = !pinned) }
        val metrics = LocalLayoutMetrics.current
        // Immersion: pager fills the screen (content under the status bar),
        // the header overlays it. Content bleeds, controls float
        // (jk-better-layout); feeds pad their tops by headerInset.
            HorizontalPager(
                pager,
                Modifier.fillMaxSize()
                    .then(if (GlassRenderSafety.canUseHazeBlur) Modifier.hazeSource(haze) else Modifier)
                    .nestedScroll(feedScrollConnection),
                userScrollEnabled = !immersive,
                beyondViewportPageCount = 0,
                key = { pages.getOrNull(it)?.key ?: it },
            ) { index ->
                val page = pages.getOrElse(index) { pages.first() }
                val primaryKey = pages.firstOrNull { it.kind != HomePageKind.FEATURE }?.key
                val isPrimary = page.key == primaryKey
                val report = remember(page.key) { { on: Boolean -> if ((scrolled[page.key] == true) != on) scrolled[page.key] = on } }
                val registerScrollToTop = remember(page.key) {
                    { cb: () -> Unit ->
                        scrollToTopByKey[page.key] = cb
                        val unregister: () -> Unit = {
                            if (scrollToTopByKey[page.key] === cb) scrollToTopByKey.remove(page.key)
                        }
                        unregister
                    }
                }
                CompositionLocalProvider(
                        LocalFeedScrolled provides report,
                        LocalFeedScrollToTop provides registerScrollToTop,
                        LocalHazeState provides haze,
                        LocalHomeTopInset provides headerInset,
                        LocalHomeHeaderOffset provides headerAnim,
                    ) {
                    when (val target = page.target) {
                        "empty-plugins" -> HomePluginsEmptyPage()
                        is CMSSite -> SiteFeedPage(target, onOpenDetail, isPrimary = isPrimary)
                        is PluginStore.Installed -> PluginEditorialPage(target, isPrimary = isPrimary, onOpen = onOpenDetail)
                        HomeSource.huangguo -> com.iduanju.jiebudiao.huangguo.HuangguoFeedPage(onOpenDetail)
                        HomeSource.manga -> com.iduanju.jiebudiao.manga.MangaHomePage(onOpenManga)
                        HomeSource.novel -> com.iduanju.jiebudiao.novel.NovelScreen(onBack = {}, embedded = true, onFullScreenChange = { novelFullScreen = it })
                        HomeSource.ai -> AiPage(onOpenDetail)
                        else -> FeedPage(target as HomeSource, onOpenDetail)
                    }
                }
            }
        // Status-bar scrim: once the title row has scrolled away, this glass
        // strip keeps status icons readable over arbitrary posters and joins
        // the sticky category strip into one surface (no hairline between).
        if (!immersive && immersivePage && statusInset > 0.dp) {
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().height(statusInset)
                    .dsPinned(pinned, haze, hairline = false),
            )
        }
        // Floating header: title row + member strip. On immersive pages it
        // translates away glued to the feed scroll and fades as it leaves;
        // manga/novel keep it fixed over their content with pinned glass.
        if (!immersive) Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .graphicsLayer {
                    translationY = if (immersivePage) -headerAnim.value else 0f
                    alpha = if (immersivePage && headerHeightPx > 0)
                        (1f - headerAnim.value / headerHeightPx).coerceIn(0f, 1f) else 1f
                }
                .onSizeChanged { headerHeightPx = it.height }
                .then(if (immersivePage) Modifier else Modifier.dsPinned(pinned, haze))
                .statusBarsPadding()
                .padding(top = 6.dp),
        ) {
                val selectedPage = pager.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                val hasCustomChannels = allManageable.size > 7 || allManageable.size > pages.size || settings.homeFolders.isNotEmpty()
                val channelBtnLabel = if (hasCustomChannels) "频道 · ${allManageable.size}" else "频道"
                val continueFolderSelection: (com.iduanju.jiebudiao.data.HomeFolder, List<HomePageRef>) -> Unit = { f, members ->
                    if (members.any { it.key == current.key }) {
                        editingFolder = f
                    } else {
                        val targetKey = f.lastActiveKey
                        val targetPage = members.firstOrNull { it.key == targetKey } ?: members.firstOrNull()
                        if (targetPage != null) {
                            settings.setFolderLastActive(f.id, targetPage.key)
                            val updated = homePages()
                            val idx = updated.indexOfFirst { it.key == targetPage.key }
                            if (idx >= 0) jumpToPage(idx)
                        }
                    }
                }
                val selectFolderAction: (com.iduanju.jiebudiao.data.HomeFolder, List<HomePageRef>) -> Unit = { f, members ->
                    if (f.locked && f.id !in settings.unlockedFolderIds) {
                        withFolderAuth(f) { homeToast = "已解锁「${f.name}」文件夹"; continueFolderSelection(f, members) }
                    } else continueFolderSelection(f, members)
                }
                val selectGroupAction: (HomeTopEntry.Group) -> Unit = { g ->
                    if (g.members.none { it.key == current.key }) {
                        val last = HomeTypeGroupLastActive.map[g.group.type]
                        val target = g.members.firstOrNull { it.key == last } ?: g.members.firstOrNull()
                        if (target != null) {
                            HomeTypeGroupLastActive.map[g.group.type] = target.key
                            val idx = pages.indexOfFirst { it.key == target.key }
                            if (idx >= 0) jumpToPage(idx)
                        }
                    }
                }
                // Title row: the channel titles themselves (selected = big Serif
                // title, the rest superscript capsules) scroll horizontally in
                // the space left of the fixed search / channel buttons. The
                // whole header scrolls away with the feed (see headerAnim);
                // min-height so large font scales grow instead of clipping.
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 60.dp)
                            .padding(end = metrics.pagePadding),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            ChannelBar(
                                entries = topEntries,
                                activeKey = current.key,
                                superscript = !metrics.useRail,
                                startPadding = metrics.pagePadding,
                                onSelectSource = { p ->
                                    val idx = pages.indexOfFirst { it.key == p.key }
                                    if (idx >= 0) jumpToPage(idx)
                                },
                                onSelectFolder = selectFolderAction,
                                onSelectGroup = selectGroupAction,
                                onEditFolder = { f -> withFolderAuth(f) { editingFolder = f } },
                                onNewFolderWithSource = { seedKey -> createFolderSeedKey = seedKey; showCreateFolder = true },
                                onRenameSource = { renamingPage = it },
                                onSearchFolder = { fid -> SearchFolderJump.folderId = fid; onSearch() },
                                onToast = { homeToast = it },
                                onFolderSensitive = { folder, action -> withFolderAuth(folder, action) },
                                onFolderEnableLock = { folder, action -> withLockPrerequisite(folder, action) },
                            )
                        }
                        // The tablet rail already carries a search entry, so the
                        // magnifier circle only joins the title row off-rail.
                        if (!metrics.useRail) {
                            Box(
                                Modifier.size(40.dp)
                                    .continuitySharedBounds(
                                        key = "search-bar-capsule",
                                        durationMs = Motion.MENU_DRAWER,
                                    )
                                    .clip(CircleShape)
                                    .background(c.glass)
                                    .border(1.dp, c.hairline, CircleShape)
                                    .testTag("home.search")
                                    .pressClick(
                                        0.96f,
                                        label = activeFolderEntry?.let { "在「${it.folder.name}」${it.members.size} 个片源中搜索" }
                                            ?: activeGroupEntry?.let { "在「${it.group.label}」${it.members.size} 个片源中搜索" }
                                            ?: "搜索",
                                    ) {
                                        activeFolderEntry?.let { SearchFolderJump.folderId = it.folder.id }
                                            ?: activeGroupEntry?.let { SearchFolderJump.folderId = it.token }
                                        onSearch()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.Search, null, tint = c.text, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        Row(
                            Modifier.height(40.dp)
                                .clip(CircleShape)
                                .background(c.glass)
                                .border(1.dp, c.hairline, CircleShape)
                                .testTag("home.filter")
                                .pressClick(label = "筛选与全部频道") { HomeChannelSheetOpen.value = true }
                                .padding(horizontal = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Widgets, null, tint = if (hasCustomChannels) c.accent else c.secondary, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(channelBtnLabel, color = c.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                activeFolderEntry?.let { fe ->
                    FolderMemberStrip(
                        folder = fe.folder,
                        members = fe.members,
                        activeKey = current.key,
                        horizontalPadding = metrics.pagePadding,
                        onSelectMember = { m ->
                            settings.setFolderLastActive(fe.folder.id, m.key)
                            val idx = pages.indexOfFirst { it.key == m.key }
                            if (idx >= 0) jumpToPage(idx)
                        },
                        onManageFolder = { editingFolder = fe.folder },
                        onRenameSource = { renamingPage = it },
                        onToast = { homeToast = it },
                    )
                }
                activeGroupEntry?.let { ge ->
                    FolderMemberStrip(
                        folder = com.iduanju.jiebudiao.data.HomeFolder(id = "type:" + ge.group.type, name = ge.group.label, icon = ge.group.icon, sourceKeys = ge.members.map { it.key }),
                        members = ge.members,
                        activeKey = current.key,
                        horizontalPadding = metrics.pagePadding,
                        onSelectMember = { m ->
                            HomeTypeGroupLastActive.map[ge.group.type] = m.key
                            val idx = pages.indexOfFirst { it.key == m.key }
                            if (idx >= 0) jumpToPage(idx)
                        },
                        onManageFolder = {},
                        onRenameSource = { renamingPage = it },
                        onToast = { homeToast = it },
                        manageable = false,
                    )
                }
                editingFolder?.let { f ->
                    HomeFolderEditorDialog(
                        initialFolder = f,
                        allSources = allManageable,
                        onDismiss = { editingFolder = null },
                        onSave = { updated ->
                            val save = {
                                settings.updateFolder(updated)
                                if (!updated.locked) settings.markFolderUnlocked(f.id, false)
                                editingFolder = null
                                homeToast = "已保存「${updated.name}」文件夹"
                            }
                            when {
                                f.locked && !updated.locked -> withFolderAuth(f, save)
                                !f.locked && updated.locked -> withLockPrerequisite(f, save)
                                else -> save()
                            }
                        },
                        onDissolve = { withFolderAuth(f) { settings.dissolveFolder(f.id); editingFolder = null; homeToast = "已解散「${f.name}」文件夹" } },
                        fallbackPasswordSet = FolderFallbackPassword.isSet(ctx),
                        onManageFallbackPassword = { fallbackSetup = true; pendingAuthFolderId = null; showFallbackDialog = true },
                        onBeforeDisableLock = { action -> withFolderAuth(f, action) },
                    )
                }
                if (showCreateFolder) {
                    HomeFolderEditorDialog(
                        initialFolder = null,
                        seedSourceKey = createFolderSeedKey,
                        allSources = allManageable,
                        onDismiss = { showCreateFolder = false; createFolderSeedKey = null },
                        onSave = { created ->
                            val save = {
                                val nf = settings.createFolder(
                                name = created.name,
                                icon = created.icon,
                                sourceKeys = created.sourceKeys,
                                locked = created.locked,
                                insertNearKey = createFolderSeedKey,
                                )
                                showCreateFolder = false
                                createFolderSeedKey = null
                                homeToast = "已新建「${nf.name}」文件夹"
                            }
                            if (created.locked) withLockPrerequisite(created, save) else save()
                        },
                        fallbackPasswordSet = FolderFallbackPassword.isSet(ctx),
                        onManageFallbackPassword = { fallbackSetup = true; pendingAuthFolderId = null; showFallbackDialog = true },
                    )
                }
                renamingPage?.let { rp ->
                    var draft by remember(rp.key) { mutableStateOf(settings.homeAliases[rp.key] ?: rp.rawLabel) }
                    GlassDialog({ renamingPage = null }, title = "修改顶栏短别名") {
                        Text("修改顶栏短别名", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("原名：${rp.rawLabel}（留空可恢复原名）", color = c.secondary, fontSize = 12.5.sp)
                        Spacer(Modifier.height(10.dp))
                        GlassTextField(draft, { draft = it }, placeholder = "输入顶栏短别名…")
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            GlassButton("恢复原名", Modifier.weight(1f), ButtonTone.Glass) {
                                settings.setSourceAlias(rp.key, null)
                                renamingPage = null
                            }
                            GlassButton("保存", Modifier.weight(1f), ButtonTone.Tinted) {
                                settings.setSourceAlias(rp.key, draft)
                                renamingPage = null
                            }
                        }
                    }
                }
                if (HomeChannelSheetOpen.value) ChannelSheet(
                    allItems = allManageable,
                    visibleItems = pages,
                    currentKey = pages.getOrNull(selectedPage)?.key.orEmpty(),
                    onDismiss = { HomeChannelSheetOpen.value = false },
                    onPickKey = { key, sub ->
                        val settings = IdjApp.instance.settings
                        if (settings.isHiddenOnHome(key)) settings.setHomeHidden(key, false)
                        HomeChannelSheetOpen.value = false
                        val updated = homePages()
                        val idx = updated.indexOfFirst { it.key == key }
                        if (idx >= 0) {
                            if (sub != null) HomeSubSel.map[updated[idx].label] = sub
                            jumpToPage(idx)
                        }
                    },
                    onFolderSensitive = { folder, action -> withFolderAuth(folder, action) },
                    onFolderEnableLock = { folder, action -> withLockPrerequisite(folder, action) },
                    fallbackPasswordSet = FolderFallbackPassword.isSet(ctx),
                    onManageFallbackPassword = { fallbackSetup = true; pendingAuthFolderId = null; showFallbackDialog = true },
                )
                if (showOnboarding) MobileOnboardingSheet(
                    onDismiss = { dismissOnboarding() },
                    onGoPlugins = { dismissOnboarding(); navGo("plugins") },
                    onGoBackup = { dismissOnboarding(); navGo("webdav") },
                )
                if (showFallbackDialog) FolderFallbackPasswordDialog(ctx, fallbackSetup, onDismiss = { showFallbackDialog = false; pendingSensitiveAction = null; pendingAuthFolderId = null }, onSuccess = {
                    showFallbackDialog = false
                    pendingAuthFolderId?.let { settings.markFolderUnlocked(it, true) }
                    pendingSensitiveAction?.invoke(); pendingSensitiveAction = null
                    pendingAuthFolderId = null
                })
            }

        // Toast floats below the header, outside its measured height so it
        // never shifts feed insets while visible.
        if (homeToast != null) {
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .padding(top = headerInset + 8.dp, start = 24.dp, end = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    homeToast!!,
                    color = c.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(CircleShape).background(c.accentSoft)
                        .padding(horizontal = 14.dp, vertical = 5.dp),
                )
            }
        }
    }
}

/** Empty onboarding page shown on 发现 when no video/shortdrama plugins or CMS sites are installed yet. */
@Composable
private fun HomePluginsEmptyPage() {
    val c = IdjThemeColors
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
    Box(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = LocalHomeTopInset.current), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EmptyState(
                "暂未安装片源插件",
                note = "App 保持纯净，不内置第三方片源与插件。请前往「我的 → 插件」导入 .idjplugin 插件包或添加订阅，也可使用漫画与小说。",
                icon = Icons.Filled.FilterList,
            )
            GlassButton("前往安装插件") { go("plugins") }
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(c.accentSoft)
                    .pressClick(label = "从备份还原") { go("webdav") }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.Download, null, tint = c.accent, modifier = Modifier.size(16.dp))
                Text("从 Android 备份还原 (.idjbackup)", color = c.accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** First-launch welcome sheet shown once on a fresh install with no plugins/sites yet. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun MobileOnboardingSheet(
    onDismiss: () -> Unit,
    onGoPlugins: () -> Unit,
    onGoBackup: () -> Unit,
) {
    val c = IdjThemeColors
    val items = remember {
        listOf(
            Triple(Icons.Rounded.Add, "零内置纯净空壳", "不内置任何第三方源，支持导入 .idjplugin 沙箱插件、订阅链接与苹果 CMS 采集站。"),
            Triple(Icons.Rounded.Refresh, "与 Android 备份与 WebDAV 互通", "支持导出或导入 .idjbackup 备份与 WebDAV 双向同步，一键复刻片源、进度与音乐库。"),
            Triple(Icons.Rounded.DragHandle, "频道拖动排序与收起", "点击首页右上角「频道」，长按行或直接按住右侧 ≡ 拖动排序、收起不常用频道。"),
            Triple(Icons.Rounded.Tune, "全局播放偏好与影音体验", "可在设置中固定默认倍速与弹幕外观，同时畅享漫画、小说与译梦聚合音乐。"),
        )
    }
    GlassBottomSheet(onDismiss, title = "欢迎使用 i短剧", doneText = "跳过", scroll = true) {
        Column(
            Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "几步接入你的插件订阅，或直接导入 Android 备份文件即可开始追剧听歌。",
                color = c.secondary,
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
            )
            items.forEach { (icon, title, detail) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.surface)
                        .border(0.75.dp, c.hairline, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(c.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, null, tint = c.accent, modifier = Modifier.size(18.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(detail, color = c.secondary, fontSize = 12.5.sp, lineHeight = 18.sp)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            GlassButton("去导入插件 / 订阅", Modifier.fillMaxWidth()) { onGoPlugins() }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(c.surface)
                    .border(0.75.dp, c.hairline, CircleShape)
                    .pressClick(label = "从备份还原") { onGoBackup() },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Download, null, tint = c.text, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("从 Android 备份还原 (.idjbackup)", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .pressClick(label = "先自己逛逛") { onDismiss() }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                Text("先自己逛逛", color = c.secondary, fontSize = 13.5.sp)
            }
        }
    }
}

/** iOS AI剧: 红果 AI剧 | 黄果 AI 站 (the latter only behind the adult gate). */
@Composable
private fun AiPage(onOpen: (String) -> Unit) {
    if (!IdjApp.instance.cms.adultUnlocked) { FeedPage(HomeSource.ai, onOpen); return }
    val aiTabs = remember { listOf("红果 AI剧", "黄果 AI 站") }
    val sel = (HomeSubSel.map[HomeSource.ai.label] ?: 0).coerceIn(0, 1)
    val metrics = LocalLayoutMetrics.current
    val reduceMotion = LocalReduceMotion.current
    // Source switch in the same serif category-strip style as every feed.
    // It overlays at the header's bottom edge and travels with the title row
    // (lockstep via LocalHomeHeaderOffset, like the folder member strip);
    // the feed's own category strip is the one that sticks under the status
    // bar — two stacked sticky strips would need a sticky offset LazyColumn
    // does not offer, and the source switch is chrome, not content filter.
    val headerInset = LocalHomeTopInset.current
    val headerAnim = LocalHomeHeaderOffset.current
    var stripHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val stripInset = if (stripHeightPx > 0) with(density) { stripHeightPx.toDp() } else 46.dp
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalHomeTopInset provides headerInset + stripInset) {
        AnimatedContent(
            targetState = sel,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val dir = (targetState - initialState).coerceIn(-1, 1)
                Motion.tabEnter(dir, reduceMotion) togetherWith Motion.tabExit(dir, reduceMotion)
            },
            label = "aiSubTab",
        ) { activeIdx ->
            if (activeIdx == 1) com.iduanju.jiebudiao.huangguo.HuangguoFeedPage(onOpen, aiOnly = true)
            else FeedPage(HomeSource.ai, onOpen)
        }
        }
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .padding(top = headerInset)
                .graphicsLayer { translationY = -(headerAnim?.value ?: 0f) }
                .onSizeChanged { stripHeightPx = it.height },
        ) {
            HomeCategoryRow(
                items = aiTabs,
                selected = aiTabs[sel],
                label = { it },
                onSelect = { HomeSubSel.map[HomeSource.ai.label] = aiTabs.indexOf(it) },
                modifier = Modifier.padding(horizontal = metrics.pagePadding).padding(top = 4.dp, bottom = 10.dp),
            )
        }
    }
}
