package com.iduanju.jiebudiao.ui.home

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.iduanju.jiebudiao.ui.components.*

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.cms.CMSSite
import com.iduanju.jiebudiao.core.hongguo.HGRankGenre
import com.iduanju.jiebudiao.core.hongguo.HGRankSub
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.LocalChromeCollapseProgress
import com.iduanju.jiebudiao.ui.LocalChromeHeaderHeight
import com.iduanju.jiebudiao.ui.Routes
import com.iduanju.jiebudiao.ui.theme.IdjSerifFamily
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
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

/**
 * One feed scroll report. [identity] is the list/grid state object itself:
 * switching a page-internal sub-tab/category swaps in a different state
 * (restored to that category's own position), so an identity change is how
 * the header knows the accumulated offset must be recalibrated instead of
 * carrying the previous category's distance over. [firstIndex]/[firstOffsetPx]
 * plus the layout fields let the header derive the actual distance from top
 * near the top (index 0: the offset itself; index 1: first item's height +
 * how far the second item has moved past the content padding).
 */
internal data class FeedScrollReport(
    val identity: Any,
    val scrolled: Boolean,
    val firstIndex: Int,
    val firstOffsetPx: Int,
    val firstItemLayoutOffsetPx: Int?,
    val beforeContentPaddingPx: Int,
    val firstItemSizePx: Int?,
)

/**
 * Distance-from-top sentinel for a list restored deep (first index > 1),
 * where the exact pixel distance is not derivable from layout info. It only
 * has to stay outside the one-header-height force-expand zone while the
 * user scrolls around deep in the list; returning near the top recalibrates
 * to the exact value (see the feed report handler in [HomeScreen]).
 */
private const val DEEP_FEED_OFFSET_PX = 1_000_000f

/** A feed tells the home header whether/where it is scrolled; the header then pins (iOS `onScrolled`). */
internal val LocalFeedScrolled = staticCompositionLocalOf<(FeedScrollReport) -> Unit> { {} }

/**
 * Scroll-to-top registry for tap-首页-again (plan §5). List/grid states
 * live inside each feed page, so HomeScreen provides this register local
 * per pager page (keyed by page.key) and each feed registers an
 * `animateScrollToItem(0)` closure for its current state object:
 * FeedPage / PluginEditorialPage in HomeFeedViews.kt, FeedGrid in
 * SiteFeedPage.kt (采集站, plugin grid pages, and 红果/黄果/AI which
 * reuse FeedGrid). The Boolean is register/unregister; unregister only
 * removes the entry if it is still this exact handler, so an exiting
 * AiPage sub-tab cannot remove the entering one's registration.
 * Manga/novel pages live outside ui/ and never register (known gap:
 * reselecting 首页 there only expands the chrome, no scroll-to-top).
 */
internal val LocalFeedScrollToTopRegister =
    staticCompositionLocalOf<(suspend () -> Unit, Boolean) -> Unit> { { _, _ -> } }

@Composable
internal fun RegisterFeedScrollToTop(list: LazyListState) {
    val register = LocalFeedScrollToTopRegister.current
    // Keyed on the state object: a sub-tab/category switch swaps the
    // list, so the old handler unregisters and the new one takes its
    // place instead of scrolling a detached list.
    val handler = remember(list) { suspend { list.animateScrollToItem(0) } }
    DisposableEffect(register, handler) {
        register(handler, true)
        onDispose { register(handler, false) }
    }
}

@Composable
internal fun RegisterFeedScrollToTop(grid: LazyGridState) {
    val register = LocalFeedScrollToTopRegister.current
    val handler = remember(grid) { suspend { grid.animateScrollToItem(0) } }
    DisposableEffect(register, handler) {
        register(handler, true)
        onDispose { register(handler, false) }
    }
}

@Composable
internal fun ReportScrolled(list: LazyListState) {
    val report = LocalFeedScrolled.current
    // Keyed on the state object: a sub-tab/category switch restarts the
    // effect and immediately reports the new list's restored position even
    // when the scrolled boolean happens to be unchanged.
    LaunchedEffect(report, list) {
        snapshotFlow {
            val info = list.layoutInfo
            FeedScrollReport(
                identity = list,
                scrolled = list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 12,
                firstIndex = list.firstVisibleItemIndex,
                firstOffsetPx = list.firstVisibleItemScrollOffset,
                firstItemLayoutOffsetPx = info.visibleItemsInfo.firstOrNull { it.index == list.firstVisibleItemIndex }?.offset,
                beforeContentPaddingPx = info.beforeContentPadding,
                firstItemSizePx = info.visibleItemsInfo.firstOrNull { it.index == 0 }?.size,
            )
        }.collect { report(it) }
    }
}

@Composable
internal fun ReportScrolled(grid: LazyGridState) {
    val report = LocalFeedScrolled.current
    LaunchedEffect(report, grid) {
        snapshotFlow {
            val info = grid.layoutInfo
            FeedScrollReport(
                identity = grid,
                scrolled = grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 12,
                firstIndex = grid.firstVisibleItemIndex,
                firstOffsetPx = grid.firstVisibleItemScrollOffset,
                firstItemLayoutOffsetPx = info.visibleItemsInfo.firstOrNull { it.index == grid.firstVisibleItemIndex }?.offset?.y,
                beforeContentPaddingPx = info.beforeContentPadding,
                firstItemSizePx = info.visibleItemsInfo.firstOrNull { it.index == 0 }?.size?.height,
            )
        }.collect { report(it) }
    }
}

/** Space the floating tab bar (beside the tablet rail: only the system bar) covers at the bottom of a root page. */
@Composable
internal fun rootBottomInset(): Dp =
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + if (LocalLayoutMetrics.current.useRail) 8.dp else 62.dp

@Composable
fun HomeScreen(
    onOpenDetail: (String) -> Unit,
    onSearch: () -> Unit = {},
    onPlay: (String) -> Unit = {},
    onOpenManga: (String) -> Unit = {},
    onImmersiveChanged: (Boolean) -> Unit = {},
    /**
     * The one chrome collapse progress in [0,1] (0 expanded, 1 sticky),
     * held by RootScreen as snapshot state. Deferred read: this lambda is
     * only invoked inside graphicsLayer/layout/draw lambdas and
     * derivedStateOf booleans, never per frame in composition (structural
     * jank fix, no device profiling yet — code-suspicion ordering;
     * emil-emil-design-eng Performance Rules, emil-apple-design §1/§3/§11).
     * Rail/immersive arrive already forced to 0.
     */
    chromeProgress: () -> Float = { 0f },
    /** True while a dialog / channel sheet / onboarding locks the chrome expanded. */
    onChromeLockChanged: (Boolean) -> Unit = {},
    /**
     * Scroll feed for Root's progress machine:
     * (consumedYDp, distanceFromTopDp, headerHeightDp, fingerDown) where
     * fingerDown distinguishes NestedScrollSource.Drag from Fling inertia.
     */
    onChromeScroll: (Float, Float, Float, Boolean) -> Unit = { _, _, _, _ -> },
    /** Finger touched the pager (Initial pass, never consumed): take over any settle. */
    onChromeFingerDown: () -> Unit = {},
    /** Last finger lifted: (distanceFromTopDp, headerHeightDp); settle trigger for slow drags. */
    onChromeFingerUp: (Float, Float) -> Unit = { _, _ -> },
    /** Fling began: (browseVelocityDpPerSec, distanceFromTopDp, headerHeightDp). */
    onChromeFlingStart: (Float, Float, Float) -> Unit = { _, _, _ -> },
    /** Fling inertia ended: (distanceFromTopDp, headerHeightDp); settle now. */
    onChromeFlingEnd: (Float, Float) -> Unit = { _, _ -> },
    /** Sticky-title tap / channel switch: ask Root to animate progress to 0. */
    onChromeExpandRequest: () -> Unit = {},
    /**
     * Incremented by Root only when 首页 is tapped while already on the
     * home route: scroll the current channel to top and expand the
     * chrome in sync. Arriving from another tab never increments it.
     */
    homeReselectCount: Int = 0,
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
    // Pages whose feed reports its own scrolled boolean (ReportScrolled); only
    // those may calibrate the accumulated offset below (manga/novel/huangguo
    // never report, so their scrolled flag is maintained by the connection).
    val feedReportedKeys = remember { HashSet<String>() }
    var novelFullScreen by remember { mutableStateOf(false) }
    val immersive by remember { derivedStateOf { current.target == HomeSource.novel && novelFullScreen } }
    LaunchedEffect(immersive) { onImmersiveChanged(immersive) }
    DisposableEffect(Unit) { onDispose { onImmersiveChanged(false) } }
    val pinned by remember { derivedStateOf { scrolled[current.key] == true } }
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

    // --- Scroll chrome: Root holds the one progress; this screen reports
    // lock/scroll/finger/fling and renders header roll-away + sticky
    // category strip as its pure function.
    // Locking does NOT force the render expanded here: Root animates
    // progress to 0, so the header follows that animation with no jump.
    val metrics = LocalLayoutMetrics.current
    val reduceMotion = LocalReduceMotion.current
    val chromeLocked = editingFolder != null || showCreateFolder || renamingPage != null ||
        HomeChannelSheetOpen.value || showFallbackDialog || showOnboarding
    LaunchedEffect(chromeLocked) { onChromeLockChanged(chromeLocked) }
    // Rail tablets never collapse; immersive novel hides the whole bar.
    // collapseState is the State handed to feeds via
    // LocalChromeCollapseProgress; every other progress-derived value here
    // is a lambda read in layer/layout/draw phases, or a derivedStateOf
    // boolean that recomposes only when it flips.
    val latestChromeProgress by rememberUpdatedState(chromeProgress)
    val latestUseRailEarly by rememberUpdatedState(metrics.useRail)
    val latestImmersiveEarly by rememberUpdatedState(immersive)
    val collapseState = remember {
        derivedStateOf {
            if (latestUseRailEarly || latestImmersiveEarly) 0f
            else latestChromeProgress().coerceIn(0f, 1f)
        }
    }
    val collapseProgress: () -> Float = { collapseState.value }
    // Reference header behaviour: no shrink-to-centre morph. The whole
    // header block (big serif title + wave + kicker + member strips)
    // translates up off-screen and fades by the one progress, while the
    // category strip below it translates up to under the status bar and
    // sticks there clickable (ChromeCollapsingOverlayStrip). Reduced
    // motion fades the header out in the first half and steps it
    // off-screen while invisible (see HomeTopBar).
    // Over-half rolled-away controls stop taking taps.
    val chromeControlsEnabled by remember {
        derivedStateOf { collapseState.value <= 0.5f }
    }
    var measuredHeaderHeight by remember { mutableStateOf(91.dp) }
    var headerMeasuredOnce by remember { mutableStateOf(false) }
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // Feed top contentPadding uses the expanded header height, never the
    // shrinking measured height, so lists slide under the overlay header
    // without the viewport jumping through collapse/expand. The expanded
    // height is predicted from its parts (channel row + one member strip
    // per active folder/group) rather than captured at the end of the
    // roll-away: swiping to a folder/group channel while collapsed and
    // then expanding must grow the feed's top padding in sync with the
    // member strip's return, not jump by a strip height at the end.
    // Part heights are learned from fully-expanded measurements (defaults
    // are the code sizes at the preview title: 3 top + 52 title box +
    // 17 wave canvas (wave width = the ~156dp title width; canvas
    // height floored at 17dp, see WavyUnderline) + 2 gap + 13 kicker +
    // 4 bottom = 91 header block; the wave canvas follows the title
    // width, so other titles learn their own height after first sight,
    // fixed regardless of title font
    // size so channel switches never change the reserve; strip chips ~28
    // + 8 bottom padding) so font scaling is absorbed after first sight.
    val memberStripCount = (if (activeFolderEntry != null) 1 else 0) + (if (activeGroupEntry != null) 1 else 0)
    var learnedRowHeight by remember { mutableStateOf(91.dp) }
    var learnedStripHeight by remember { mutableStateOf(36.dp) }
    // snapshotFlow: measuredHeaderHeight is written by onSizeChanged only
    // from a fully expanded measurement (guarded there), never per
    // frame. Learn part heights only from a fully expanded
    // measurement (progress < 0.01): mid-roll heights are interpolations,
    // the reduced-motion collapsed spacer holds a stale height, and while
    // immersive the header is uncomposed and the measurement is stale.
    // The flow emits null while collapsing, so frames there cost nothing.
    LaunchedEffect(memberStripCount, immersive) {
        snapshotFlow {
            if (headerMeasuredOnce && !immersive && collapseProgress() < 0.01f) {
                measuredHeaderHeight
            } else {
                null
            }
        }.collect { measured ->
            if (measured == null) return@collect
            if (memberStripCount == 0) {
                learnedRowHeight = measured
            } else {
                learnedStripHeight = ((measured - learnedRowHeight) / memberStripCount)
                    .coerceAtLeast(0.dp)
            }
        }
    }
    val targetExpandedHeaderHeight = learnedRowHeight + learnedStripHeight * memberStripCount
    // Padding height actually provided to feeds. While collapsed it stays
    // frozen where the collapse caught it: channel swipes under the sticky
    // title must not move the feed. Expanding animates it to the predicted
    // expanded height with the chrome duration/easing, in sync with
    // the member strip. A strip appearing while already fully expanded
    // (channel switch) is instant in the header, so the padding snaps with
    // it instead of sliding under the strip; small learned corrections
    // still animate rather than jump.
    val expandedHeaderHeightAnim = remember { Animatable(targetExpandedHeaderHeight.value) }
    val expandedHeaderHeight = expandedHeaderHeightAnim.value.dp
    LaunchedEffect(targetExpandedHeaderHeight, chromeControlsEnabled) {
        // Frozen while collapsed past half: channel swipes under the
        // sticky strip must not move the feed's top padding.
        // chromeControlsEnabled is the past-half boolean flip; the exact
        // progress is read here in the effect, not in composition.
        if (collapseProgress() > 0.5f) return@LaunchedEffect
        val delta = kotlin.math.abs(targetExpandedHeaderHeight.value - expandedHeaderHeightAnim.value)
        if (collapseProgress() < 0.01f && delta > learnedStripHeight.value / 2f) {
            expandedHeaderHeightAnim.snapTo(targetExpandedHeaderHeight.value)
        } else if (delta > 0.01f) {
            expandedHeaderHeightAnim.animateTo(
                targetExpandedHeaderHeight.value,
                tween(
                    if (reduceMotion) Motion.REDUCED_FADE else Motion.CHROME,
                    easing = Motion.ChromeEase,
                ),
            )
        }
    }
    // Feed top padding must clear status bar + overlay header; immersive = 0.
    val providedHeaderHeight = if (immersive) 0.dp else statusBarTop + expandedHeaderHeight

    // Every feed reports through here (no manga/novel gate): horizontal pager
    // gestures and pull-refresh overscroll never reach onPostScroll consumed.y.
    val latestCurrent by rememberUpdatedState(current)
    val latestUseRail by rememberUpdatedState(metrics.useRail)
    val latestImmersive by rememberUpdatedState(immersive)
    // Force-expand zone is one expanded header height of the current
    // channel configuration, even while the padding is still animating to it.
    val latestHeaderHeightDp by rememberUpdatedState(targetExpandedHeaderHeight.value)
    val latestOnChromeScroll by rememberUpdatedState(onChromeScroll)
    val latestOnChromeFingerDown by rememberUpdatedState(onChromeFingerDown)
    val latestOnChromeFingerUp by rememberUpdatedState(onChromeFingerUp)
    val latestOnChromeFlingStart by rememberUpdatedState(onChromeFlingStart)
    val latestOnChromeFlingEnd by rememberUpdatedState(onChromeFlingEnd)
    // Accumulated distance-from-top per page, shared with the feed report
    // handler below, which recalibrates it when a page-internal
    // sub-tab/category switch swaps the underlying list (see FeedScrollReport).
    val feedOffsets = remember { HashMap<String, Float>() }
    // Scroll-to-top handlers by page.key (see LocalFeedScrollToTopRegister).
    val feedScrollToTopHandlers = remember { HashMap<String, suspend () -> Unit>() }
    // Programmatic scroll-to-top in flight: its nested-scroll deltas must
    // not drive Root's progress machine (they would cancel the expand
    // spring and fight it); progress returns to 0 via the expand request
    // instead, and the forced zone near the top only finishes the job.
    // Plain holder, not snapshot state: scroll callbacks read it without
    // recomposing. The token keeps a cancelled run's finally from
    // clearing a newer run's marker.
    val scrollToTopRun = remember {
        object {
            var active = false
            var token = 0
            var job: kotlinx.coroutines.Job? = null
        }
    }
    fun cancelScrollToTop() {
        if (!scrollToTopRun.active && scrollToTopRun.job == null) return
        // Clear the marker before cancelling so the user's own drag
        // deltas drive the progress machine again immediately
        // (motion.md: let people cancel motion, no waiting it out).
        scrollToTopRun.active = false
        scrollToTopRun.token++
        scrollToTopRun.job?.cancel()
        scrollToTopRun.job = null
    }
    val feedListIdentity = remember { HashMap<String, Any>() }
    val feedFirstItemSizePx = remember { HashMap<String, Int>() }
    val feedScrollConnection = remember(density) {
        val offsets = feedOffsets
        val threshold = with(density) { 8.dp.toPx() }
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            // Current page's distance-from-top in dp, for finger/fling events.
            fun distanceDp(): Float = with(density) {
                (offsets[latestCurrent.key] ?: 0f).toDp().value
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                if (consumed.y == 0f) return Offset.Zero
                val page = latestCurrent
                var v = ((offsets[page.key] ?: 0f) - consumed.y).coerceAtLeast(0f)
                // Self-reporting feeds are ground truth for "at top": calibrate
                // the accumulated offset to 0 so drift cannot accumulate.
                if (page.key in feedReportedKeys && scrolled[page.key] == false) v = 0f
                offsets[page.key] = v
                if ((scrolled[page.key] == true) != (v > threshold)) scrolled[page.key] = v > threshold
                // Rail tablets never collapse and immersive novel reading
                // must not drive the chrome machine at all: feeding it while
                // immersive would leave the chrome collapsed (header gone,
                // only, dock hidden) on exit. Offset/scrolled tracking above
                // still runs so the mechanism resumes from the real position.
                if (!latestUseRail && !latestImmersive && !scrollToTopRun.active) {
                    // Drag = finger tracking; Fling = inertia deltas keep
                    // feeding progress until onPostFling settles.
                    // Programmatic scroll-to-top deltas are excluded
                    // above: offset/scrolled tracking still runs, but
                    // progress is owned by the expand animation.
                    latestOnChromeScroll(
                        with(density) { consumed.y.toDp().value },
                        with(density) { v.toDp().value },
                        latestHeaderHeightDp,
                        source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.Drag,
                    )
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(
                available: androidx.compose.ui.unit.Velocity,
            ): androidx.compose.ui.unit.Velocity {
                if (!latestUseRail && !latestImmersive && !scrollToTopRun.active) {
                    // Browse velocity positive = collapse direction.
                    // TODO(真机核对): assumes fling velocity.y is negative
                    // while browsing forward (finger flicked up); sign and
                    // the dp/s unit conversion are not device-verified.
                    latestOnChromeFlingStart(
                        with(density) { -available.y.toDp().value },
                        distanceDp(),
                        latestHeaderHeightDp,
                    )
                }
                return androidx.compose.ui.unit.Velocity.Zero
            }

            override suspend fun onPostFling(
                consumed: androidx.compose.ui.unit.Velocity,
                available: androidx.compose.ui.unit.Velocity,
            ): androidx.compose.ui.unit.Velocity {
                if (!latestUseRail && !latestImmersive && !scrollToTopRun.active) {
                    latestOnChromeFlingEnd(distanceDp(), latestHeaderHeightDp)
                }
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }

    // Channel switch: animate progress back to 0 (Root owns the animation;
    // a switch mid-touch also suppresses that touch's release settle).
    // A scroll-to-top aimed at the previous channel is cancelled too.
    LaunchedEffect(current.key) {
        cancelScrollToTop()
        if (!immersive && !metrics.useRail) onChromeExpandRequest()
    }

    // Tap 首页 while already home (Root increments the count only then):
    // expand the chrome and animate the current channel's list to item 0
    // in sync. The baseline is the count at first composition, so
    // re-entering home after a tab switch never replays an old request.
    // No registered handler (manga/novel outside ui/, empty/skeleton
    // states) still expands the chrome only — the known gap, not faked.
    var handledReselectCount by remember { mutableIntStateOf(homeReselectCount) }
    LaunchedEffect(homeReselectCount) {
        if (homeReselectCount == handledReselectCount) return@LaunchedEffect
        handledReselectCount = homeReselectCount
        onChromeExpandRequest()
        val handler = feedScrollToTopHandlers[current.key] ?: return@LaunchedEffect
        cancelScrollToTop()
        val token = ++scrollToTopRun.token
        scrollToTopRun.active = true
        scrollToTopRun.job = scope.launch {
            try {
                handler()
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Touch / channel switch / a newer reselect took over.
            } finally {
                if (scrollToTopRun.token == token) {
                    scrollToTopRun.active = false
                    scrollToTopRun.job = null
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        // Pinned (scrolled): the glow is not composed at all, so no radial
        // brush is drawn under the solid plate while scrolling; expanding
        // back to the top recomposes it with a short fade-in.
        if (!pinned) {
            val glowFade = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                glowFade.animateTo(1f, tween(Motion.SHORT, easing = Motion.ChromeEase))
            }
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = glowFade.value },
            ) { AmbientGlow(visible = true) }
        }
        CompositionLocalProvider(
            LocalChromeHeaderHeight provides providedHeaderHeight,
            // Category strips in feeds follow the same one progress:
            // they translate up to under the status bar and stick.
            LocalChromeCollapseProgress provides collapseState,
        ) {
        HorizontalPager(
            pager,
            Modifier.fillMaxSize()
                .nestedScroll(feedScrollConnection)
                // Finger down/up observer for settle triggering: Initial
                // pass, never consumes, so lists/pager see every event
                // untouched. A slow drag released without any fling still
                // settles from the release; holding still simply stays in
                // the intermediate state (no debounce timer anywhere).
                // TODO(真机核对): slow-drag release may still produce
                // onPreFling/onPostFling on device; Root de-duplicates the
                // two settle paths either way.
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        var wasDown = false
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val anyDown = event.changes.any { it.pressed }
                            if (anyDown && !wasDown) {
                                // Touch interrupts a scroll-to-top at once;
                                // the list stays where the finger caught it.
                                cancelScrollToTop()
                                if (!latestUseRail && !latestImmersive) {
                                    latestOnChromeFingerDown()
                                }
                            } else if (!anyDown && wasDown) {
                                if (!latestUseRail && !latestImmersive) {
                                    latestOnChromeFingerUp(
                                        with(density) {
                                            (feedOffsets[latestCurrent.key] ?: 0f).toDp().value
                                        },
                                        latestHeaderHeightDp,
                                    )
                                }
                            }
                            wasDown = anyDown
                        }
                    }
                },
            userScrollEnabled = !immersive,
            beyondViewportPageCount = 0,
            key = { pages.getOrNull(it)?.key ?: it },
        ) { index ->
            val page = pages.getOrElse(index) { pages.first() }
            val primaryKey = pages.firstOrNull { it.kind != HomePageKind.FEATURE }?.key
            val isPrimary = page.key == primaryKey
            val report = remember(page.key) { { r: FeedScrollReport ->
                feedReportedKeys.add(page.key)
                if ((scrolled[page.key] == true) != r.scrolled) scrolled[page.key] = r.scrolled
                // Recalibrate the accumulated distance-from-top to the
                // list's actual position. Near the top it is exact (index 0:
                // the offset; index 1: first item's height, cached per page
                // since chips/tabs keep their height across categories, plus
                // the second item's travel past the content padding), so
                // keep pinning it there. A sub-tab/category switch swaps the
                // list identity: reset from the restored position instead of
                // the previous category's accumulated value, which could
                // allow collapsing inside the force-expand zone or misjudge
                // a deep list as at-top. Deep with no exact value (index > 1)
                // only needs to stay outside the force-expand zone until the
                // exact near-top calibration takes over on the way back.
                if (r.firstItemSizePx != null && r.firstItemSizePx > 0) {
                    feedFirstItemSizePx[page.key] = r.firstItemSizePx
                }
                val exactPx: Float? = when {
                    r.firstIndex == 0 -> r.firstOffsetPx.toFloat()
                    r.firstIndex == 1 && r.firstItemLayoutOffsetPx != null ->
                        feedFirstItemSizePx[page.key]?.let { size0 ->
                            (size0 + r.beforeContentPaddingPx - r.firstItemLayoutOffsetPx)
                                .toFloat().coerceAtLeast(0f)
                        }
                    else -> null
                }
                if (feedListIdentity[page.key] !== r.identity) {
                    feedListIdentity[page.key] = r.identity
                    feedOffsets[page.key] = exactPx
                        ?: maxOf(r.firstOffsetPx.toFloat(), DEEP_FEED_OFFSET_PX)
                } else if (exactPx != null) {
                    feedOffsets[page.key] = exactPx
                }
                // At-top report for the visible page force-expands even with
                // no scroll event (short content, shrink after load, pager
                // landing on a page whose stale flag said scrolled). Never
                // while immersive: this mechanism does not intervene there.
                if (!r.scrolled && !latestImmersive && latestCurrent.key == page.key) {
                    onChromeExpandRequest()
                }
            } }
            val registerScrollToTop = remember(page.key) {
                { handler: suspend () -> Unit, register: Boolean ->
                    if (register) {
                        feedScrollToTopHandlers[page.key] = handler
                    } else if (feedScrollToTopHandlers[page.key] === handler) {
                        feedScrollToTopHandlers.remove(page.key)
                    }
                    Unit
                }
            }
            CompositionLocalProvider(
                LocalFeedScrolled provides report,
                LocalFeedScrollToTopRegister provides registerScrollToTop,
            ) {
                when (val target = page.target) {
                    "empty-plugins" -> HomePluginsEmptyPage()
                    is CMSSite -> SiteFeedPage(target, onOpenDetail, isPrimary = isPrimary)
                    is PluginStore.Installed -> PluginEditorialPage(target, isPrimary = isPrimary, onOpen = onOpenDetail)
                    // Huangguo's FeedGrid consumes LocalChromeHeaderHeight as
                    // its grid contentPadding: full-screen, slides under the
                    // overlay header, no spacer double-counting the height.
                    HomeSource.huangguo -> com.iduanju.jiebudiao.huangguo.HuangguoFeedPage(onOpenDetail)
                    // Manga/novel own a fixed top bar and do not consume
                    // LocalChromeHeaderHeight (outside ui/): inset by the
                    // stable expanded height (0 when immersive novel hides
                    // the header) so collapse never resizes their viewport.
                    HomeSource.manga -> Box(Modifier.fillMaxSize().padding(top = providedHeaderHeight)) {
                        com.iduanju.jiebudiao.manga.MangaHomePage(onOpenManga)
                    }
                    HomeSource.novel -> Box(Modifier.fillMaxSize().padding(top = providedHeaderHeight)) {
                        com.iduanju.jiebudiao.novel.NovelScreen(onBack = {}, embedded = true, onFullScreenChange = { novelFullScreen = it })
                    }
                    HomeSource.ai -> AiPage(onOpenDetail)
                    else -> FeedPage(target as HomeSource, onOpenDetail)
                }
            }
        }
        }
        // Overlay header block: content (pager above) runs full-screen
        // beneath it. Expanded, the header's own solid bg plate covers
        // the top; scrolling rolls the whole block up off-screen by the
        // one progress while the feed's category strip sticks under the
        // status bar. Only a status-bar-height solid plate stays behind
        // permanently, so content never shows through the status bar
        // once the header is gone and the sticky strip below it reads as
        // one surface with it. No scaleY plate, no shrink-to-centre.
        if (!immersive) {
            Box(
                Modifier.align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(statusBarTop)
                    .background(c.bg),
            )
            // Dialogs in belowRow lock the chrome expanded, so they never
            // sit over the rolled-away header.
            val selectedPage = pager.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
            val hasCustomChannels = allManageable.size > 7 || allManageable.size > pages.size || settings.homeFolders.isNotEmpty()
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
            HomeTopBar(
                modifier = Modifier.align(Alignment.TopCenter),
                entries = topEntries,
                activeKey = current.key,
                overlayLabel = current.label,
                progress = collapseProgress,
                reduceMotion = reduceMotion,
                useRail = metrics.useRail,
                pagePadding = metrics.pagePadding,
                hasCustomChannels = hasCustomChannels,
                interactive = chromeControlsEnabled,
                onHeaderMeasured = { h ->
                    // Epsilon guard for sub-0.5dp jitter.
                    if (kotlin.math.abs(h.value - measuredHeaderHeight.value) > 0.5f) {
                        measuredHeaderHeight = h
                    }
                    if (!headerMeasuredOnce) headerMeasuredOnce = true
                },
                onSelectSource = { page ->
                    val idx = pages.indexOfFirst { it.key == page.key }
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
                onFilterClick = { HomeChannelSheetOpen.value = true },
                onSearchClick = {
                    activeFolderEntry?.let { SearchFolderJump.folderId = it.folder.id }
                        ?: activeGroupEntry?.let { SearchFolderJump.folderId = it.token }
                    onSearch()
                },
                onStickyTitleClick = onChromeExpandRequest,
            ) {
                // Member strips live inside the header block and roll
                // off-screen with it; they keep their own height (no
                // collapse) and only gate taps / close menus by progress.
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
                        collapseProgress = collapseProgress,
                        interactive = chromeControlsEnabled,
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
                        collapseProgress = collapseProgress,
                        interactive = chromeControlsEnabled,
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
                        Text("修改顶栏短别名", color = c.text, fontFamily = IdjSerifFamily, fontSize = 17.sp, fontWeight = FontWeight.Normal)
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
            if (homeToast != null) {
                Box(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .padding(top = providedHeaderHeight + 4.dp, start = 24.dp, end = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        homeToast!!,
                        color = c.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(CircleShape).background(c.accentSoft).padding(horizontal = 14.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}


/** One masthead title identity: its label plus the entry it selects. */
private data class HomeTitleIdentity(
    val label: String,
    val entry: HomeTopEntry?,
)

/** One in-flight big/small size-swap (see [HomeTopBar]). */
private data class HomeTitleMorph(
    val fromBig: HomeTitleIdentity,
    val toBig: HomeTitleIdentity,
    val fromSide: List<HomeTitleIdentity>,
    val toSide: List<HomeTitleIdentity>,
    val clickedIndex: Int,
)

/** Measured geometry of one big/side title arrangement. */
private data class HomeTitleGeometry(
    val fit: HomeTitleFitDecision,
    val availablePx: Int,
    val bigWidthPx: Int,
    val slotWidthsPx: List<Int>,
    val slotXPx: List<Int>,
    val waveWidth: Dp,
)

private fun HomeTopEntry.titleLabel(): String = when (this) {
    is HomeTopEntry.Source -> page.label
    is HomeTopEntry.Folder -> folder.name
    is HomeTopEntry.Group -> group.label
}

private fun HomeTopEntry.containsKey(key: String): Boolean = when (this) {
    is HomeTopEntry.Source -> page.key == key
    is HomeTopEntry.Folder -> members.any { it.key == key }
    is HomeTopEntry.Group -> members.any { it.key == key }
}

/** True for the two entries that earn a side small title: 4K and 直播. */
private fun HomeTopEntry.isSideTitleEntry(): Boolean = when (this) {
    is HomeTopEntry.Folder -> folder.groupKey == "uhd" || folder.name == "4K"
    is HomeTopEntry.Group -> group.type == "live"
    is HomeTopEntry.Source -> false
}

/**
 * Home header block (reference header, 91dp at the preview title:
 * 3 top + 52 title box + 17 wave canvas + 2 gap + 13 kicker +
 * 4 bottom): left-aligned big serif
 * title (bundled Source Han Serif weight 400, never Bold, tracking
 * -0.02em, Editorial display original) showing the current
 * channel/member name ([overlayLabel]; 40sp baseline for every
 * length, shrunk only by measured fit when a long title cannot fit
 * beside the side titles and icons, single-line ellipsis only at
 * the floor),
 * baseline-aligned side small titles (14.5sp serif weight 400, weakened
 * colour, plain text for every label including short alphanumeric
 * ones such as 4K — no outline pill)
 * for the real 4K folder / live group entries only — a missing
 * entry hides its small title — the two offset hand-drawn gold
 * strands under the big title (width exactly the displayed title
 * width, so the tail never passes the title's right end or runs
 * under a side title; crossing once at ~0.72 of the wave width,
 * with both tails separated and exposed past the crossing), then
 * a small tracked English kicker (~9sp) + 28dp short rule, left-aligned on the same
 * pagePadding margin line as the home content. Tapping a side small
 * title size-swaps it with the big title (the demoted title keeps its
 * label and entry in the slot; inside 4K/直播 the big title shows the
 * entry name, not the member plugin name; a dropdown/swipe switch to
 * another channel resets the slots to 4K/直播). The only other
 * controls beside the titles are the search and filter icons
 * (unchanged actions; filter opens ChannelSheet). Tapping the big
 * title itself also opens ChannelSheet via [onFilterClick] (the
 * channel dropdown), and long-pressing it opens the same
 * [ChannelEntryMenu] the old channel row used (pin / alias / folder /
 * lock ...), so no function is lost with the row or the removed
 * quick chips.
 *
 * Scroll behaviour is the inverse of the old shrink-to-centre morph:
 * the one [progress] (0 expanded, 1 collapsed, owned by Root and shared
 * with the dock) drives the whole block — member strips included via
 * [belowRow] — translating up off-screen while fading; at progress 1 it
 * sits fully above the status bar and takes no taps (controls gate at
 * half, semantics clear with them). No title shrink/centre, no icon
 * swap, no plate scaleY. It is progress-driven fast travel + Root's
 * settle, deliberately not 1:1 finger tracking (shared-progress
 * constraint). Reduced motion fades out over the first half and steps
 * off-screen while invisible. The category strip is not here: feeds
 * stick it under the status bar (ChromeCollapsingOverlayStrip), and
 * search/filter roll away with this block, so the sticky strip carries
 * no search.
 *
 * [morphProgress]/[expandedFade]/[showExpandedRowContent]/
 * [stickyTitleClickable]/[learnedRowHeight]/[activeTabCenter]/
 * [onActiveTabCenterChanged]/[onStickyTitleClick]/[channelRow] are
 * retained only so the debug preview call site keeps compiling; the
 * header no longer morphs and ignores them.
 */
/**
 * Measured fit decision for the masthead title (see [HomeTopBar]).
 * [titleSizeSp] is the largest size at which the full title fits beside
 * the search + filter icons; [ellipsize] is true only for an extreme
 * name that still does not fit at the minimum size.
 */
internal data class HomeTitleFitDecision(
    val titleSizeSp: Float,
    val ellipsize: Boolean,
)

/**
 * Title-versus-icons fit, identical for every channel name (no per-name
 * cases): shrink the title stepwise from [baseSizeSp] to [minSizeSp]
 * until its measured width fits the row minus the breathing gap, the
 * two icons and the side small-title group ([sideTitlesPx]: measured
 * small-title widths plus their gaps, 0 when no side title exists);
 * only then allow an ellipsis, at [minSizeSp]. All widths are real
 * measured pixels (title widths via [measureTitlePx] at each candidate
 * size), so density / fontScale are already accounted for.
 */
internal fun decideHomeTitleFit(
    rowWidthPx: Int,
    gapPx: Int,
    iconsPx: Int,
    baseSizeSp: Float,
    minSizeSp: Float = 24f,
    sideTitlesPx: Int = 0,
    measureTitlePx: (Float) -> Int,
): HomeTitleFitDecision {
    val availablePx = rowWidthPx - gapPx - iconsPx - sideTitlesPx
    var size = baseSizeSp
    while (size >= minSizeSp) {
        if (measureTitlePx(size) <= availablePx) {
            return HomeTitleFitDecision(size, ellipsize = false)
        }
        size -= 1f
    }
    return HomeTitleFitDecision(minSizeSp, ellipsize = true)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeTopBar(
    modifier: Modifier = Modifier,
    entries: List<HomeTopEntry>,
    activeKey: String,
    /** Current channel/member name shown as the big title. */
    overlayLabel: String,
    /** The one collapse progress in [0,1]: 0 expanded, 1 rolled away. */
    progress: () -> Float,
    morphProgress: () -> Float = progress,
    expandedFade: () -> Float = { 1f },
    reduceMotion: Boolean = false,
    useRail: Boolean = false,
    pagePadding: Dp = 16.dp,
    hasCustomChannels: Boolean = false,
    /** False once over half rolled away: controls stop taking taps. */
    interactive: Boolean = true,
    showExpandedRowContent: Boolean = true,
    stickyTitleClickable: Boolean = false,
    learnedRowHeight: Dp = 91.dp,
    activeTabCenter: () -> Pair<String, Float>? = { null },
    onActiveTabCenterChanged: (String, Float) -> Unit = { _, _ -> },
    /** Fully-expanded header column height, for feed top-padding learning. */
    onHeaderMeasured: (Dp) -> Unit = {},
    onSelectSource: (HomePageRef) -> Unit = {},
    onSelectFolder: (com.iduanju.jiebudiao.data.HomeFolder, List<HomePageRef>) -> Unit = { _, _ -> },
    onSelectGroup: (HomeTopEntry.Group) -> Unit = {},
    onEditFolder: (com.iduanju.jiebudiao.data.HomeFolder) -> Unit = {},
    onNewFolderWithSource: (String) -> Unit = {},
    onRenameSource: (HomePageRef) -> Unit = {},
    onSearchFolder: (String) -> Unit = {},
    onToast: (String) -> Unit = {},
    onFolderSensitive: ((com.iduanju.jiebudiao.data.HomeFolder, () -> Unit) -> Unit)? = null,
    onFolderEnableLock: ((com.iduanju.jiebudiao.data.HomeFolder, () -> Unit) -> Unit)? = null,
    /** Opens ChannelSheet (title tap and the filter icon both land here). */
    onFilterClick: () -> Unit = {},
    onSearchClick: () -> Unit = {},
    onStickyTitleClick: () -> Unit = {},
    channelRow: (@Composable () -> Unit)? = null,
    belowRow: @Composable ColumnScope.() -> Unit = {},
) {
    val c = IdjThemeColors
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    // Whole-block height incl. status-bar padding, for the roll-away
    // translation; written only when it actually changes (member strip
    // count), read only in the layer phase.
    var headerTotalHeightPx by remember { mutableIntStateOf(0) }
    var menuOpen by remember(activeKey) { mutableStateOf(false) }
    // A long-press menu must not float over the rolled-away header.
    val menuCloseDue by remember { derivedStateOf { progress().coerceIn(0f, 1f) > 0.35f } }
    LaunchedEffect(menuCloseDue) { if (menuCloseDue) menuOpen = false }

    val activeEntry = remember(entries, activeKey) {
        entries.firstOrNull { e ->
            when (e) {
                is HomeTopEntry.Source -> e.page.key == activeKey
                is HomeTopEntry.Folder -> e.members.any { it.key == activeKey }
                is HomeTopEntry.Group -> e.members.any { it.key == activeKey }
            }
        }
    }
    // Side small titles come only from real entries: the 4K folder
    // (manifest homeGroup key uhd, or a folder literally named 4K) and
    // the live type group. A missing entry hides its small title and
    // the big title reclaims the width (see geometry below); no fake
    // entry is ever synthesised and the old top channel/4K/live row
    // stays gone.
    val fourKEntry = remember(entries) {
        entries.filterIsInstance<HomeTopEntry.Folder>()
            .firstOrNull { it.folder.groupKey == "uhd" || it.folder.name == "4K" }
    }
    val liveEntry = remember(entries) {
        entries.filterIsInstance<HomeTopEntry.Group>()
            .firstOrNull { it.group.type == "live" }
    }
    val defaultSideTitles = remember(fourKEntry, liveEntry) {
        listOfNotNull(fourKEntry, liveEntry).map { HomeTitleIdentity(it.titleLabel(), it) }
    }
    // Big/side identity state for the size-swap morph. [promotedTitle]
    // overrides the big title with an entry name (4K / 直播) instead of
    // the member plugin name in [overlayLabel]; [sideTitleSlots] holds
    // the side order after a swap (null = the default 4K/直播 slots).
    // The demoted original title keeps its label and entry reference in
    // its slot, so tapping it swaps back through its own entry type.
    var promotedTitle by remember { mutableStateOf<HomeTitleIdentity?>(null) }
    var sideTitleSlots by remember { mutableStateOf<List<HomeTitleIdentity>?>(null) }
    // Latest page key for the morph coroutine: [activeKey] captured at
    // tap time goes stale if the pager is swiped mid-morph, so commit
    // and end-of-morph resolution must read this instead.
    val latestActiveKey by rememberUpdatedState(activeKey)
    var titleMorph by remember { mutableStateOf<HomeTitleMorph?>(null) }
    val titleMorphProgress = remember { Animatable(0f) }
    val morphScope = rememberCoroutineScope()
    val bigTitle = promotedTitle ?: HomeTitleIdentity(overlayLabel, activeEntry)
    val sideTitles = sideTitleSlots ?: defaultSideTitles
    // Entries are rebuilt when plugins/folders change: re-point the
    // held identities at the fresh entry objects (fresh member lists),
    // dropping slots whose entry disappeared. A vanished promoted
    // entry falls back to the member label and default slots.
    LaunchedEffect(entries) {
        if (titleMorph != null) return@LaunchedEffect
        fun remap(identity: HomeTitleIdentity): HomeTitleIdentity? {
            val entry = identity.entry ?: return identity
            val fresh = entries.firstOrNull { it.token == entry.token } ?: return null
            return if (fresh.isSideTitleEntry()) {
                HomeTitleIdentity(fresh.titleLabel(), fresh)
            } else {
                identity.copy(entry = fresh)
            }
        }
        promotedTitle?.let { promoted ->
            val remapped = remap(promoted)
            if (remapped == null) {
                promotedTitle = null
                sideTitleSlots = null
            } else {
                promotedTitle = remapped
            }
        }
        sideTitleSlots?.let { slots ->
            sideTitleSlots = slots.mapNotNull { remap(it) }
        }
    }
    // Wave draw-in on channel switch. A morph commit that changes the
    // page suppresses the restart (the morph already redrew the line
    // at the new width); the generation guard clears a suppression
    // whose commit never moved the page (locked-folder auth, etc.).
    val waveDrawn = remember { Animatable(0.02f) }
    var suppressWaveRestart by remember { mutableStateOf(false) }
    var suppressWaveGeneration by remember { mutableIntStateOf(0) }
    var lastActiveKey by remember { mutableStateOf(activeKey) }
    var lastActiveEntryToken by remember { mutableStateOf(activeEntry?.token) }
    LaunchedEffect(activeKey) {
        if (activeKey != lastActiveKey) {
            val previousEntryToken = lastActiveEntryToken
            lastActiveKey = activeKey
            lastActiveEntryToken = activeEntry?.token
            // Keep the promoted identity while the morph is running,
            // while switching members inside the promoted entry, and
            // while switching members inside the same entry as before.
            // Any other page change (channel dropdown, pager swipe to
            // another channel) resets the side slots to 4K/直播.
            val keepIdentity = titleMorph != null ||
                promotedTitle?.entry?.containsKey(activeKey) == true ||
                (activeEntry?.token != null && activeEntry.token == previousEntryToken)
            if (!keepIdentity) {
                promotedTitle = null
                sideTitleSlots = null
            }
        }
        if (suppressWaveRestart) {
            suppressWaveRestart = false
        } else {
            waveDrawn.snapTo(0.02f)
            waveDrawn.animateTo(1f, tween(460, easing = FastOutSlowInEasing))
        }
    }
    fun dispatchTitleIdentity(identity: HomeTitleIdentity) {
        when (val entry = identity.entry) {
            is HomeTopEntry.Source -> onSelectSource(entry.page)
            is HomeTopEntry.Folder -> onSelectFolder(entry.folder, entry.members)
            is HomeTopEntry.Group -> onSelectGroup(entry)
            null -> Unit
        }
    }
    // Tap a side small title: it grows into the big-title position
    // while the old big title shrinks into its slot (font size,
    // position, colour and letter spacing interpolated by
    // [titleMorphProgress]; reduced motion cross-fades in place).
    // The existing selection callback commits at ~70% of the morph,
    // never before it; taps are locked out while a morph runs.
    fun startTitleMorph(clickedIndex: Int) {
        if (titleMorph != null || !interactive) return
        val clicked = sideTitles.getOrNull(clickedIndex) ?: return
        val fromBig = bigTitle
        val fromSide = sideTitles
        if (clicked.entry != null && clicked.entry.token == fromBig.entry?.token &&
            clicked.label == fromBig.label
        ) {
            return
        }
        val toSide = fromSide.mapIndexed { index, slot ->
            if (index == clickedIndex) fromBig else slot
        }
        val morph = HomeTitleMorph(fromBig, clicked, fromSide, toSide, clickedIndex)
        titleMorph = morph
        promotedTitle = clicked
        sideTitleSlots = toSide
        menuOpen = false
        val activeKeyAtStart = activeKey
        morphScope.launch {
            titleMorphProgress.snapTo(0f)
            waveDrawn.snapTo(0.02f)
            launch { waveDrawn.animateTo(1f, tween(460, easing = FastOutSlowInEasing)) }
            var committed = false
            // Set when the pager leaves the tap-time page for anywhere
            // outside the clicked entry before commit: the swipe is
            // the newer gesture, so the morph must not dispatch and
            // drag the user back (nor, for a folder, land on a member
            // the swipe already reached and open the folder editor).
            var cancelledBySwipe = false
            val swipeWatcher = launch {
                snapshotFlow { latestActiveKey }.collect { key ->
                    if (!committed && key != activeKeyAtStart &&
                        clicked.entry?.containsKey(key) != true
                    ) {
                        cancelledBySwipe = true
                    }
                }
            }
            fun commit() {
                if (committed) return
                committed = true
                swipeWatcher.cancel()
                val entry = clicked.entry ?: return
                // Judge by the page showing NOW, not at tap time: a
                // swipe during the morph may already have landed
                // inside this entry (promote the identity only;
                // re-committing would open the folder editor instead
                // of switching, the channel row's old manage gesture,
                // not a title swap) or on an unrelated channel (the
                // swipe wins; dispatching would yank the user back).
                val keyNow = latestActiveKey
                if (entry.containsKey(keyNow)) {
                    // Arrived inside the target anyway (swipe-in, or
                    // out and back in): the identity swap stands.
                    cancelledBySwipe = false
                    return
                }
                if (cancelledBySwipe || keyNow != activeKeyAtStart) {
                    cancelledBySwipe = true
                    return
                }
                suppressWaveRestart = true
                val generation = ++suppressWaveGeneration
                dispatchTitleIdentity(clicked)
                launch {
                    delay(900)
                    if (suppressWaveGeneration == generation) {
                        suppressWaveRestart = false
                    }
                }
            }
            val commitWatcher = launch {
                snapshotFlow { titleMorphProgress.value }.first { it >= 0.7f }
                commit()
            }
            if (reduceMotion) {
                titleMorphProgress.animateTo(
                    1f,
                    tween(Motion.REDUCED_FADE, easing = Motion.ChromeEase),
                )
            } else {
                // Motion.CHROME is 300ms; the settle spring (damping
                // ratio 1, chrome stiffness) lands in about that time
                // with no overshoot past either title position.
                titleMorphProgress.animateTo(
                    1f,
                    spring(
                        dampingRatio = Motion.CHROME_SETTLE_DAMPING_RATIO,
                        stiffness = Motion.CHROME_SETTLE_STIFFNESS,
                    ),
                )
            }
            commitWatcher.cancel()
            commit()
            if (titleMorph === morph) titleMorph = null
            if (promotedTitle === clicked) {
                // Still on the page/entry the morph started from:
                // dispatch never moved it (auth pending or refused,
                // empty folder, target page gone, jump in flight).
                val stillAtStart = latestActiveKey == activeKeyAtStart ||
                    fromBig.entry?.containsKey(latestActiveKey) == true
                fun restorePreMorph() {
                    promotedTitle =
                        fromBig.takeIf { it.entry?.isSideTitleEntry() == true }
                    sideTitleSlots = fromSide
                }
                fun followCurrentPage() {
                    promotedTitle = null
                    sideTitleSlots = null
                }
                when {
                    cancelledBySwipe -> {
                        // The swipe superseded the tap. Still inside
                        // the entry the morph started from (member
                        // swipe): restore the pre-morph identity so
                        // no slot is lost. Anywhere else: follow the
                        // page the user actually landed on, with the
                        // default 4K/直播 slots, exactly like a plain
                        // swipe switch (see the activeKey effect).
                        if (stillAtStart) restorePreMorph() else followCurrentPage()
                    }
                    clicked.entry?.isSideTitleEntry() != true -> {
                        // Back on a non-4K/直播 title. Landed inside
                        // it: the big label follows the real current
                        // channel again and the side order is kept so
                        // the small titles do not jump, until a
                        // dropdown/swipe switch resets the slots.
                        // Not landed and still at the start: restore
                        // the exact pre-morph identity instead of
                        // clearing the promoted title over the swapped
                        // slots, which stranded the user on a
                        // member-name big title with the 4K/直播 slot
                        // gone. If auth later succeeds and the page
                        // does move, the activeKey effect resets to
                        // the default slots on arrival. Landed
                        // elsewhere (swipe after commit): follow that
                        // page instead of restoring a stale identity.
                        when {
                            clicked.entry?.containsKey(latestActiveKey) == true ->
                                promotedTitle = null
                            stillAtStart -> restorePreMorph()
                            else -> followCurrentPage()
                        }
                    }
                    else -> {
                        // Into 4K/直播: keep the promoted identity
                        // even if auth is pending or refused; the
                        // demoted original title in its slot taps
                        // back out. Only a post-commit swipe to an
                        // unrelated page drops it, following the
                        // page the user actually landed on.
                        if (!stillAtStart &&
                            clicked.entry?.containsKey(latestActiveKey) != true
                        ) {
                            followCurrentPage()
                        }
                    }
                }
            }
        }
    }
    // Serif masthead at the Editorial display original: 40sp weight
    // 400 for every label length (no length tiers); only a title too
    // long to fit beside the side titles and icons is shrunk, by
    // real measurement in decideHomeTitleFit, never by character
    // count alone and never per channel name.
    fun baseTitleSizeSp(label: String): Float = 40f
    val textMeasurer = rememberTextMeasurer()
    // Measured widths (current density / fontScale via the measurer),
    // cached per label/size/spacing/weight; the cache is rebuilt when
    // the density changes. Measurement uses the same bundled Source
    // Han Serif (IdjSerifFamily, weight 400) and the same letter
    // spacing as the rendered titles, so the fit, the side-slot
    // positions and the wave width all agree with layout.
    val titleWidthCache = remember(density) { HashMap<String, Int>() }
    fun textWidthPx(
        text: String,
        sizeSp: Float,
        letterSpacingSp: Float,
        fontWeight: FontWeight = FontWeight.Normal,
    ): Int {
        val key = text + "|" + sizeSp + "|" + letterSpacingSp + "|" + fontWeight.weight
        return titleWidthCache.getOrPut(key) {
            textMeasurer.measure(
                AnnotatedString(text),
                TextStyle(
                    fontFamily = IdjSerifFamily,
                    fontWeight = fontWeight,
                    fontSize = sizeSp.sp,
                    letterSpacing = letterSpacingSp.sp,
                ),
                maxLines = 1,
                softWrap = false,
            ).size.width
        }
    }
    val openMenu = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        menuOpen = true
    }

    Box(
        modifier.fillMaxWidth()
            .onSizeChanged { if (it.height != headerTotalHeightPx) headerTotalHeightPx = it.height }
            .graphicsLayer {
                val p = progress().coerceIn(0f, 1f)
                // Roll the whole block up by its full height (status-bar
                // padding included) so at p = 1 it is entirely above the
                // status bar; fade alongside. Reduced motion: fade out
                // over the first half, step off-screen while invisible.
                val travel = if (reduceMotion) (if (p >= 0.5f) 1f else 0f) else p
                translationY = -headerTotalHeightPx * travel
                alpha = if (reduceMotion) (1f - 2f * p).coerceIn(0f, 1f) else 1f - p
            },
    ) {
        Column(
            Modifier.fillMaxWidth()
                .background(c.bg)
                .statusBarsPadding()
                .onSizeChanged {
                    // Only a fully expanded measurement is learned (the
                    // block height is fixed by construction; this absorbs
                    // font scaling / member-strip count after first sight).
                    if (progress() < 0.01f) {
                        onHeaderMeasured(with(density) { it.height.toDp() })
                    }
                }
                // Swallow taps on the header plate so they cannot reach
                // cards hidden beneath it. Main pass: header controls act
                // on the release first, then the plate consumes it.
                // Press/move stay free, so a feed scroll can still start
                // from the header blank area.
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            if (event.type == PointerEventType.Release) {
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
                // 91dp header block at the preview title by
                // construction: 3 top + 52 title box + 17 wave
                // canvas (wave width = the ~156dp title width,
                // canvas height floored at 17dp) + 2 gap + 13
                // kicker + 4 bottom.
                .padding(top = 3.dp, bottom = 4.dp),
        ) {
            // Real row width drives the title fit: measured title
            // widths vs the side small titles and the search+filter
            // icons (30dp each), with an 8dp breathing gap. The row
            // sits on the same pagePadding margin line as the home
            // content below.
            BoxWithConstraints(
                Modifier.fillMaxWidth().padding(horizontal = pagePadding),
            ) {
                fun dpPx(dp: Float): Int = with(density) { dp.dp.roundToPx() }
                val iconsPx = dpPx(60f)
                val gapPx = dpPx(8f)
                // Rail layout caps the title column at 340dp with the
                // icons after a flexible spacer, so the titles only
                // ever have to fit that cap, not the whole wide row.
                val effectiveRowPx = if (useRail) {
                    minOf(
                        with(density) { maxWidth.roundToPx() },
                        dpPx(340f) + gapPx + iconsPx,
                    )
                } else {
                    with(density) { maxWidth.roundToPx() }
                }
                // Side small titles: 14.5sp serif weight 400, plain
                // text for every label (4K/TV included — no outline
                // pill). One 4dp text pad each side for all labels;
                // it is part of the slot measurement below, so rest
                // layout and both morph endpoints agree on the slot
                // width/position with no ring fading in or out.
                val sideTextPadDp = 4f
                // Geometry for one big/side arrangement: fit decision,
                // displayed big width, side slot widths/positions and
                // the wave width. Side slots are the measured 14.5sp
                // serif (weight 400, -0.01em) label plus touch padding
                // (8dp: the 4dp text pad each side),
                // capped at 110dp so a long demoted name ellipsises
                // instead of pushing the big title into the icons.
                fun titleGeometry(
                    bigLabel: String,
                    side: List<HomeTitleIdentity>,
                ): HomeTitleGeometry {
                    val slotWidthsPx = side.map { slot ->
                        minOf(
                            textWidthPx(
                                slot.label, 14.5f, 14.5f * -0.01f, FontWeight.Normal,
                            ) + dpPx(sideTextPadDp * 2f),
                            dpPx(110f),
                        )
                    }
                    val sideGroupPx = if (side.isEmpty()) {
                        0
                    } else {
                        dpPx(10f) + slotWidthsPx.sum() + dpPx(6f) * (side.size - 1)
                    }
                    val fit = decideHomeTitleFit(
                        rowWidthPx = effectiveRowPx,
                        gapPx = gapPx,
                        iconsPx = iconsPx,
                        baseSizeSp = baseTitleSizeSp(bigLabel),
                        sideTitlesPx = sideGroupPx,
                        measureTitlePx = { size -> textWidthPx(bigLabel, size, size * -0.02f) },
                    )
                    val availablePx = (effectiveRowPx - gapPx - iconsPx - sideGroupPx)
                        .coerceAtLeast(0)
                    val measuredBigPx = textWidthPx(bigLabel, fit.titleSizeSp, fit.titleSizeSp * -0.02f)
                    val bigWidthPx = minOf(measuredBigPx, availablePx)
                    val slotXPx = ArrayList<Int>(side.size)
                    var nextX = bigWidthPx + dpPx(10f)
                    slotWidthsPx.forEach { width ->
                        slotXPx += nextX
                        nextX += width + dpPx(6f)
                    }
                    return HomeTitleGeometry(
                        fit = fit,
                        availablePx = availablePx,
                        bigWidthPx = bigWidthPx,
                        slotWidthsPx = slotWidthsPx,
                        slotXPx = slotXPx,
                        // Wave width is exactly the displayed big
                        // title width (bigWidthPx): never wider than
                        // the title, so its tail cannot run under the
                        // first side title, whose slot starts 10dp to
                        // the right of the title. Using the displayed
                        // (available-capped) width also keeps an
                        // ellipsised long title's wave inside its
                        // layout width instead of the full measured
                        // text width. Both morph endpoints use this
                        // same formula, so the wave stretches
                        // continuously through the size-swap lerp.
                        waveWidth = with(density) { bigWidthPx.toDp() },
                    )
                }
                val morph = titleMorph
                val morphP = if (morph != null) {
                    titleMorphProgress.value.coerceIn(0f, 1f)
                } else {
                    0f
                }
                val restGeometry = titleGeometry(bigTitle.label, sideTitles)
                val fromGeometry = morph?.let { titleGeometry(it.fromBig.label, it.fromSide) }
                val toGeometry = morph?.let { titleGeometry(it.toBig.label, it.toSide) }
                fun lerpFloat(from: Float, to: Float): Float =
                    from + (to - from) * morphP
                fun lerpPx(from: Int, to: Int): Float =
                    from + (to - from) * morphP
                val displayedBigLabel = if (morph != null && morphP < 0.5f) {
                    morph.fromBig.label
                } else {
                    bigTitle.label
                }
                val kicker = when (displayedBigLabel) {
                    "红果短剧" -> "HONGGUO SHORT DRAMA"
                    "直播" -> "LIVE"
                    "4K" -> "4K ULTRA HD"
                    else -> "NOW SHOWING"
                }
                val waveWidth = if (morph != null && fromGeometry != null && toGeometry != null) {
                    lerpFloat(fromGeometry.waveWidth.value, toGeometry.waveWidth.value).dp
                } else {
                    restGeometry.waveWidth
                }
            Row(
                Modifier.fillMaxWidth()
                    .then(if (!interactive) Modifier.clearAndSetSemantics {} else Modifier),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    if (useRail) Modifier.widthIn(max = 340.dp) else Modifier.weight(1f),
                ) {
                    // Fixed 52dp title box (titles bottom-aligned so
                    // big and small share a baseline) so the header
                    // height never changes with title length/font.
                    Box(
                        Modifier.fillMaxWidth().height(52.dp),
                    ) {
                        if (morph == null || fromGeometry == null || toGeometry == null) {
                            val fit = restGeometry.fit
                            val titleSize = fit.titleSizeSp.sp
                            val titleInteraction = remember { MutableInteractionSource() }
                            Text(
                                bigTitle.label,
                                color = c.text,
                                fontFamily = IdjSerifFamily,
                                fontSize = titleSize,
                                lineHeight = titleSize * 1.08f,
                                fontWeight = FontWeight.Normal,
                                letterSpacing = (-0.02).em,
                                maxLines = 1,
                                // Ellipsis only when even the minimum
                                // size does not fit beside the side
                                // titles and icons; otherwise the
                                // measured size guarantees the full
                                // title fits.
                                overflow = if (fit.ellipsize) {
                                    TextOverflow.Ellipsis
                                } else {
                                    TextOverflow.Clip
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .then(
                                        if (fit.ellipsize) {
                                            Modifier.width(
                                                with(density) { restGeometry.availablePx.toDp() },
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .testTag("home.chromeTitle")
                                    .semantics { heading() }
                                    .combinedClickable(
                                        interactionSource = titleInteraction,
                                        indication = null,
                                        enabled = interactive,
                                        // Tap the big title = channel
                                        // dropdown (ChannelSheet).
                                        onClick = onFilterClick,
                                        onClickLabel = "切换频道",
                                        onLongClick = openMenu,
                                        onLongClickLabel = "频道菜单",
                                    ),
                            )
                            // Side small titles on the big title's
                            // baseline: 14.5sp serif weight 400, weakened
                            // colour, 44dp touch height, plain text
                            // (4K included). Their own
                            // click target sits beside (never under)
                            // the big title, so a small-title tap can
                            // never trigger the channel dropdown.
                            sideTitles.forEachIndexed { index, slot ->
                                Box(
                                    Modifier
                                        .align(Alignment.BottomStart)
                                        .offset(
                                            x = with(density) {
                                                restGeometry.slotXPx[index].toDp()
                                            },
                                        )
                                        .width(
                                            with(density) {
                                                restGeometry.slotWidthsPx[index].toDp()
                                            },
                                        )
                                        .height(44.dp)
                                        .testTag(
                                            "home.sideTitle." +
                                                (slot.entry?.token ?: slot.label),
                                        )
                                        .clickable(
                                            interactionSource = remember {
                                                MutableInteractionSource()
                                            },
                                            indication = null,
                                            enabled = interactive,
                                            onClickLabel = "切换到" + slot.label,
                                            role = Role.Button,
                                        ) { startTitleMorph(index) },
                                    contentAlignment = Alignment.BottomStart,
                                ) {
                                    Text(
                                        slot.label,
                                        color = c.secondary,
                                        fontFamily = IdjSerifFamily,
                                        fontSize = 14.5.sp,
                                        lineHeight = 15.7.sp,
                                        fontWeight = FontWeight.Normal,
                                        letterSpacing = (-0.01).em,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .padding(start = sideTextPadDp.dp),
                                    )
                                }
                            }
                        } else {
                            // Size-swap morph: the tapped small title
                            // grows into the big position, the old big
                            // title shrinks into its slot, untouched
                            // small titles slide to their new slots.
                            // Reduced motion keeps every title in place
                            // and only cross-fades.
                            val clicked = morph.clickedIndex
                            sideTitles.indices
                                .filter { it != clicked }
                                .forEach { index ->
                                    val slot = morph.fromSide[index]
                                    val xPx = if (reduceMotion) {
                                        fromGeometry.slotXPx[index].toFloat()
                                    } else {
                                        lerpPx(
                                            fromGeometry.slotXPx[index],
                                            toGeometry.slotXPx[index],
                                        )
                                    }
                                    Text(
                                        slot.label,
                                        color = c.secondary,
                                        fontFamily = IdjSerifFamily,
                                        fontSize = 14.5.sp,
                                        lineHeight = 15.7.sp,
                                        fontWeight = FontWeight.Normal,
                                        letterSpacing = (-0.01).em,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .offset(
                                                x = with(density) { xPx.toDp() } +
                                                    sideTextPadDp.dp,
                                            )
                                            .widthIn(
                                                max = (with(density) {
                                                    fromGeometry.slotWidthsPx[index].toDp()
                                                } - (sideTextPadDp * 2f).dp)
                                                    .coerceAtLeast(1.dp),
                                            ),
                                    )
                                }
                            // Outgoing big title -> side slot.
                            val outgoingSizeSp = if (reduceMotion) {
                                fromGeometry.fit.titleSizeSp
                            } else {
                                lerpFloat(fromGeometry.fit.titleSizeSp, 14.5f)
                            }
                            val outgoingXPx = if (reduceMotion) {
                                0f
                            } else {
                                lerpPx(0, toGeometry.slotXPx[clicked]) +
                                    dpPx(sideTextPadDp) * morphP
                            }
                            Text(
                                morph.fromBig.label,
                                color = lerp(c.text, c.secondary, morphP),
                                fontFamily = IdjSerifFamily,
                                fontSize = outgoingSizeSp.sp,
                                lineHeight = (outgoingSizeSp * 1.08f).sp,
                                fontWeight = FontWeight.Normal,
                                letterSpacing = lerpFloat(-0.02f, -0.01f).em,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .offset(x = with(density) { outgoingXPx.toDp() })
                                    .widthIn(
                                        max = with(density) {
                                            lerpPx(
                                                fromGeometry.availablePx,
                                                toGeometry.slotWidthsPx[clicked] -
                                                    dpPx(sideTextPadDp * 2f),
                                            ).toDp().coerceAtLeast(1.dp)
                                        },
                                    )
                                    .graphicsLayer {
                                        alpha = if (reduceMotion) 1f - morphP else 1f
                                    },
                            )
                            // Incoming small title -> big position.
                            val incomingSizeSp = if (reduceMotion) {
                                toGeometry.fit.titleSizeSp
                            } else {
                                lerpFloat(14.5f, toGeometry.fit.titleSizeSp)
                            }
                            val incomingXPx = if (reduceMotion) {
                                0f
                            } else {
                                lerpPx(fromGeometry.slotXPx[clicked], 0) +
                                    dpPx(sideTextPadDp) * (1f - morphP)
                            }
                            Text(
                                morph.toBig.label,
                                color = lerp(c.secondary, c.text, morphP),
                                fontFamily = IdjSerifFamily,
                                fontSize = incomingSizeSp.sp,
                                lineHeight = (incomingSizeSp * 1.08f).sp,
                                fontWeight = FontWeight.Normal,
                                letterSpacing = lerpFloat(-0.01f, -0.02f).em,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .offset(x = with(density) { incomingXPx.toDp() })
                                    .widthIn(
                                        max = with(density) {
                                            lerpPx(
                                                fromGeometry.slotWidthsPx[clicked] -
                                                    dpPx(sideTextPadDp * 2f),
                                                toGeometry.availablePx,
                                            ).toDp().coerceAtLeast(1.dp)
                                        },
                                    )
                                    .testTag("home.chromeTitle")
                                    .graphicsLayer {
                                        alpha = if (reduceMotion) morphP else 1f
                                    },
                            )
                        }
                        // Long-press menu anchor on the title.
                        activeEntry?.let { entry ->
                            ChannelEntryMenu(
                                entry = entry,
                                expanded = menuOpen,
                                onDismiss = { menuOpen = false },
                                visibleTokens = entries.map { it.token },
                                entries = entries,
                                onEditFolder = onEditFolder,
                                onNewFolderWithSource = onNewFolderWithSource,
                                onRenameSource = onRenameSource,
                                onSearchFolder = onSearchFolder,
                                onToast = onToast,
                                onFolderSensitive = onFolderSensitive,
                                onFolderEnableLock = onFolderEnableLock,
                            )
                        }
                    }
                    // Wave fill is the reference artwork's own gold
                    // gradient (#D4B17F -> #B28F5A, user-wave.svg),
                    // the same in dark and light; no caller colour.
                    WavyUnderline(
                        width = waveWidth,
                        drawnFraction = waveDrawn.value,
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        Modifier.height(13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            kicker,
                            color = c.secondary,
                            fontSize = 9.sp,
                            lineHeight = 11.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 2.4.sp,
                            maxLines = 1,
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.width(28.dp).height(1.dp).background(c.hairline))
                    }
                }
                if (useRail) Spacer(Modifier.weight(1f))
                // Icons sit on the title's optical centre line.
                Row(
                    Modifier.padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HomeChromeIconButton(
                        icon = Icons.Filled.Search,
                        label = "搜索",
                        tint = c.secondary,
                        testTag = "home.search",
                        enabled = interactive,
                        size = 30.dp,
                        sharedKey = "search-bar-capsule",
                    ) { onSearchClick() }
                    HomeChromeIconButton(
                        icon = Icons.Filled.FilterList,
                        label = "筛选与全部频道",
                        tint = if (hasCustomChannels) c.accent else c.secondary,
                        testTag = "home.filter",
                        enabled = interactive,
                        size = 30.dp,
                    ) { onFilterClick() }
                }
            }
            }
            belowRow()
        }
    }
}

/** Empty onboarding page shown on 发现 when no video/shortdrama plugins or CMS sites are installed yet. */
@Composable
private fun HomePluginsEmptyPage() {
    val c = IdjThemeColors
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
    Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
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
                Text("从 PC / 手机备份还原 (.idjbackup)", color = c.accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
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
            Triple(Icons.Rounded.Refresh, "与 PC / iOS 100% 备份互通", "支持导出或导入 .idjbackup 备份与 WebDAV 双向同步，一键复刻片源、进度与音乐库。"),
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
                "几步接入你的插件订阅，或直接导入 PC / 手机端备份文件即可开始追剧听歌。",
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
                Text("从 PC / 手机备份还原 (.idjbackup)", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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

/**
 * Plain icon tap target for the home header (no glass disc, so the glyphs
 * never outweigh the channel title). Search/filter sit trailing in the
 * header block and roll away with it; the sticky category strip carries
 * no icons. Alpha/scale/translation lambdas remain for other callers.
 */
@Composable
private fun HomeChromeIconButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    testTag: String,
    enabled: Boolean,
    size: Dp = 36.dp,
    /** Deferred reads, evaluated in the graphicsLayer phase only. */
    alpha: () -> Float = { 1f },
    scale: () -> Float = { 1f },
    translationXPx: () -> Float = { 0f },
    translationYPx: () -> Float = { 0f },
    sharedKey: String? = null,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(size)
            .graphicsLayer {
                this.alpha = alpha().coerceIn(0f, 1f)
                val s = scale()
                scaleX = s
                scaleY = s
                translationX = translationXPx()
                translationY = translationYPx()
            }
            .then(
                if (sharedKey != null) Modifier.continuitySharedBounds(
                    key = sharedKey,
                    durationMs = Motion.MENU_DRAWER,
                ) else Modifier,
            )
            .testTag(testTag)
            .pressClick(enabled = enabled, label = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(17.dp))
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
    val headerHeight = LocalChromeHeaderHeight.current
    // Tabs overlay the full-screen feed instead of a spacer shrinking its
    // viewport: inner feeds take header + tabs (38dp + 12dp gap) as their
    // top contentPadding, so content slides under both without jumping
    // when the chrome collapses (headerHeight is the stable expanded one).
    // The overlay itself hides with the chrome collapse (see below), so it
    // never floats over scrolled content under the sticky title.
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = sel,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val dir = (targetState - initialState).coerceIn(-1, 1)
                Motion.tabEnter(dir, reduceMotion) togetherWith Motion.tabExit(dir, reduceMotion)
            },
            label = "aiSubTab",
        ) { activeIdx ->
            CompositionLocalProvider(LocalChromeHeaderHeight provides headerHeight + 50.dp) {
                if (activeIdx == 1) com.iduanju.jiebudiao.huangguo.HuangguoFeedPage(onOpen, aiOnly = true)
                else FeedPage(HomeSource.ai, onOpen)
            }
        }
        // Hide with the chrome: LocalChromeCollapseProgress already carries
        // morphProgress normally and the raw collapseProgress under reduced
        // motion. Alpha fades 1 -> 0 while collapseHeight shrinks the
        // reported height to 0 (clipped, bottom-anchored, so the tabs slide
        // up under the header plate instead of floating over the feed);
        // past halfway the wrapper swallows the tap release in the initial
        // pass (press/move stay free so feed scrolls can start here),
        // clears semantics, and onSelect is gated, so the invisible tabs
        // neither take clicks nor stay in the accessibility tree.
        // Expanding reverses all of it.
        // Deferred read of the provided State: enabled flips via
        // derivedStateOf, alpha in the layer phase, height in layout phase.
        val tabsProgressState = LocalChromeCollapseProgress.current
        val tabsEnabled by remember(tabsProgressState) {
            derivedStateOf { tabsProgressState.value.coerceIn(0f, 1f) <= 0.5f }
        }
        Box(
            Modifier.align(Alignment.TopCenter)
                .padding(top = headerHeight)
                .then(if (!tabsEnabled) Modifier.clearAndSetSemantics {} else Modifier)
                .then(
                    if (!tabsEnabled) Modifier.pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.type == PointerEventType.Release) {
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    } else Modifier
                )
                .graphicsLayer {
                    alpha = 1f - tabsProgressState.value.coerceIn(0f, 1f)
                }
                .clip(RectangleShape)
                .collapseHeight(progress = { tabsProgressState.value }),
        ) {
            ContinuityCapsuleTabs(
                items = aiTabs,
                selected = aiTabs[sel],
                label = { it },
                onSelect = { if (tabsEnabled) HomeSubSel.map[HomeSource.ai.label] = aiTabs.indexOf(it) },
                modifier = Modifier.padding(horizontal = metrics.pagePadding),
            )
        }
    }
}
