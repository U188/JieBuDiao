package com.iduanju.jiebudiao.ui.home

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.iduanju.jiebudiao.ui.components.*
import dev.chrisbanes.haze.hazeSource

import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/**
 * Sticky category strip overlay (reference header behaviour): the strip
 * sits below the expanded header block at [headerHeight] (status bar +
 * header, the caller's top padding) and, as the one chrome [progress]
 * goes 0 -> 1, translates up by exactly the header height so it comes to
 * rest directly under the status bar and stays there, fully opaque and
 * clickable, while the header block rolls off above it. No fade, no
 * height collapse: the list reserves header + strip height once in its
 * top `contentPadding`, so a progress frame only moves transform, the
 * first item is never covered once sticky (it scrolls under the solid
 * strip), and nothing jumps through the animation
 * (emil-emil-design-eng Performance Rules: transform/opacity only;
 * apple-design toolbars.md / motion.md).
 *
 * The strip always carries a solid theme-`bg` plate plus a bottom
 * hairline divider, expanded and sticky alike, so scrolled content
 * never shows through and the sticky bar reads as one surface with the
 * status-bar plate. [solidBackground] is retained for call-site
 * compatibility; the plate is no longer optional.
 *
 * [headerHeight] must be the same value the caller used for the strip's
 * top padding (LocalChromeHeaderHeight, which already includes the
 * status-bar inset); travel = headerHeight - statusBarTop, read from
 * the window insets here so callers cannot drift from it.
 * [onHeightChanged] reports the measured fixed height so the caller can
 * reserve it in `contentPadding`; it fires only when the natural height
 * actually changes (rows added/removed, font scale), never per frame.
 * [content] always receives `enabled = true`: sticky means clickable.
 */
@Composable
internal fun ChromeCollapsingOverlayStrip(
    solidBackground: Boolean = true,
    modifier: Modifier = Modifier,
    headerHeight: Dp = 0.dp,
    onHeightChanged: (Dp) -> Unit = {},
    content: @Composable (enabled: Boolean) -> Unit,
) {
    // State provided by LocalChromeCollapseProgress; read deferred in the
    // layer phase only. No per-frame recomposition or layout.
    val progressState = LocalChromeCollapseProgress.current
    val density = LocalDensity.current
    val c = IdjThemeColors
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val travelPx = with(density) { (headerHeight - statusBarTop).coerceAtLeast(0.dp).toPx() }
    var heightPx by remember { mutableIntStateOf(0) }
    Box(
        modifier.fillMaxWidth()
            .onSizeChanged { size ->
                if (size.height != heightPx) {
                    heightPx = size.height
                    onHeightChanged(with(density) { size.height.toDp() })
                }
            }
            .graphicsLayer {
                val p = progressState.value.coerceIn(0f, 1f)
                translationY = -travelPx * p
            }
            .background(c.bg)
            // Swallow taps on the solid plate (blank strip area and the
            // 16dp bottom gap included) so they cannot reach cards hidden
            // beneath it once sticky. Main pass: strip controls act on
            // the release first, then the plate consumes it. Press/move
            // stay free, so a feed scroll can still start from the strip
            // (same gate as the HomeScreen header plate).
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        if (event.type == PointerEventType.Release) {
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
            },
    ) {
        content(true)
        Box(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().height(0.75.dp)
                .background(c.hairline),
        )
    }
}

/** Home editorial margin line: the Editorial `--pad: 22px` original on
 * phones (LayoutMetrics.pagePadding, 24/28 on larger tiers) — the same
 * line the masthead sits on. Section heads, shelves, hero and the
 * category text tabs all share it; no separate 5%-of-width gutter. */
private fun editorialMargin(metrics: LayoutMetrics): Dp = metrics.pagePadding

/** Editorial `--section-gap: 40px` original: the one vertical gap
 * between home blocks (hero -> 继续观看 -> each board shelf), measured
 * from the previous block's foot to the next section-head hairline. */
private val EditorialSectionGap = 40.dp

/**
 * Editorial `.section-head` top hairline, original values
 * (styles/editorial/tokens.css): `border-top: 1px solid var(--line)`
 * with `padding-top: 14px` between the rule and the title — callers
 * add that 14dp above their SectionHeader2. The dark hairline token
 * is exactly `--line` (rgba(239,232,220,.16)); light keeps the theme
 * hairline (ink at low alpha on cream). The rule spans margin to
 * margin, on the same editorial line as the head and the shelf.
 */
@Composable
private fun SectionHeadHairline(inset: Dp) {
    Box(
        Modifier.padding(horizontal = inset).fillMaxWidth().height(1.dp)
            .background(IdjThemeColors.hairline),
    )
}

@Composable
internal fun FeedPage(source: HomeSource, onOpen: (String) -> Unit) {
    val headerHeight = LocalChromeHeaderHeight.current
    val subs = remember(source) { source.subs() }
    if (subs.isEmpty()) { EmptyState("「${source.label}」Android 版尚未移植", Modifier.padding(top = 80.dp + headerHeight)); return }
    val tab = subs.getOrNull(HomeSubSel.map[source.label] ?: 0) ?: subs.first()
    val boards = remember(tab) { (tab as? HomeTab.Hongguo)?.g?.let { g -> g.subs.map { BoardSpec.Hongguo(g, it) } } ?: emptyList() }
    val list = rememberSaveable(tab.subLabel, saver = LazyListState.Saver) { LazyListState() }
    ReportScrolled(list)
    // Tap-首页-again scroll-to-top; re-registers when a sub-tab switch
    // swaps the list state object. Covers the ActorRank branch too
    // (same list), and AiPage's 红果 AI剧 tab via FeedPage.
    RegisterFeedScrollToTop(list)
    // 修订号参与 key：同步重建了首页缓存后必须重新拉取，否则会一直停在骨架屏。
    LaunchedEffect(tab, HomeCacheRevision.value) { boards.firstOrNull()?.let { BoardCache.load(it) } }

    val subTabs: @Composable (Modifier, Boolean) -> Unit = { m, enabled ->
        // Editorial text tabs (serif, ink selected + sliding dot, pinned
        // › arrow always resident — this round's explicit requirement,
        // replacing the old while-overflowing gate; it only acts when
        // the row actually overflows). contentPadding backs off the tab's
        // own 14dp label padding so the first label sits on the same
        // editorial margin line as the section heads and shelves.
        EditorialTextTabs(
            items = subs.map { it.subLabel },
            selectedIndex = subs.indexOf(tab).coerceAtLeast(0),
            onSelect = { if (enabled) HomeSubSel.map[source.label] = it },
            modifier = m,
            trailingArrow = true,
            contentPadding = PaddingValues(horizontal = (editorialMargin(LocalLayoutMetrics.current) - 14.dp).coerceAtLeast(0.dp)),
        )
    }
    if (tab == HomeTab.ActorRank) {
        // ActorRankList only insets 8dp internally and does not consume
        // LocalChromeHeaderHeight: inset by the stable expanded header
        // height (same pattern as manga/novel in HomeScreen) so the
        // sub-tabs and title clear the overlay status bar + header.
        Box(Modifier.fillMaxSize().padding(top = headerHeight)) {
            com.iduanju.jiebudiao.ui.profile.ActorRankList(rootBottomInset() + 16.dp, list) { subTabs(Modifier.padding(bottom = 6.dp), true) }
        }
        return
    }
    val metrics = LocalLayoutMetrics.current
    val library = IdjApp.instance.library
    val watching by remember { derivedStateOf { library.continueWatching.take(10) } }
    val scope = rememberCoroutineScope()
    var refreshing by remember(tab) { mutableStateOf(false) }
    // Sticky text-tab strip: fixed height reserved once in the list's top
    // contentPadding — exactly the 40dp EditorialTextTabs row, no extra
    // bottom gap (the first section then starts one EditorialSectionGap
    // below the hero; the strip's
    // own bottom hairline overlays the row's last 0.75dp).
    // Measured value replaces the estimate if font scaling ever grows
    // it. The reserve never changes with progress, so sticky/expanded
    // cannot jump.
    var stripHeight by remember { mutableStateOf(40.dp) }
    val reservedStrip = if (subs.size > 1) stripHeight else 0.dp
    Box(Modifier.fillMaxSize()) {
        GlassPullToRefresh(refreshing, {
            if (!refreshing) scope.launch {
                refreshing = true
                try { boards.mapNotNull { BoardCache.load(it, force = true) }.joinAll() } finally { refreshing = false }
            }
        }, Modifier.fillMaxSize(), topInset = headerHeight + reservedStrip) {
            LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(top = headerHeight + reservedStrip, bottom = rootBottomInset() + 16.dp)) {
                item("hero", "hero") { FeedHero(boards.firstOrNull(), onOpen) }
                if (source == HomeSource.hongguo && watching.isNotEmpty()) item("watching", "watching") {
                    Box(Modifier.padding(top = EditorialSectionGap)) { ContinueRow(watching, onOpen) }
                }
                itemsIndexed(boards, key = { _, b -> b.id }, contentType = { _, _ -> "shelf" }) { n, b -> BoardShelf(b, n == 0, onOpen) }
            }
        }
        if (subs.size > 1) ChromeCollapsingOverlayStrip(
            solidBackground = true,
            headerHeight = headerHeight,
            modifier = Modifier.align(Alignment.TopStart).padding(top = headerHeight),
            onHeightChanged = { if (it != stripHeight) stripHeight = it },
        ) { enabled ->
            subTabs(Modifier, enabled)
        }
    }
}

/** Native editorial home layout for plugins: SegmentedTabs + PosterHero + ContinueRow + BoardShelf + optional 剧星榜. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PluginEditorialPage(p: PluginStore.Installed, isPrimary: Boolean, onOpen: (String) -> Unit) {
    val headerHeight = LocalChromeHeaderHeight.current
    val feed: HomeFeedState = viewModel()
    val cats = PluginEditorialCache.categories[p.id]
    var bootstrapped by remember(p.id) { mutableStateOf(cats != null) }
    var bootErr by remember(p.id) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun bootstrap(force: Boolean = false) {
        if (!force && PluginEditorialCache.categories[p.id] != null) {
            bootstrapped = true
            return
        }
        bootErr = null
        bootErr = feed.bootstrap(p, force)
        bootstrapped = true
    }

    LaunchedEffect(p.id, p.version, cats == null) { bootstrap(cats == null) }

    val tabs = remember(p.id, cats) { buildPluginSubTabs(p, cats.orEmpty()) }
    // Overlay text-tab strip height, reserved in the list's top
    // contentPadding: exactly the 40dp EditorialTextTabs row (same row
    // whatever the tab count — no more capsule/chip split), no extra
    // bottom gap (home height budget, see FeedPage); the measured
    // value replaces the estimate.
    var stripHeight by remember { mutableStateOf(40.dp) }
    if (!bootstrapped && cats == null) {
        val metrics = LocalLayoutMetrics.current
        Column(Modifier.fillMaxSize().padding(top = 12.dp + headerHeight), verticalArrangement = Arrangement.spacedBy(EditorialSectionGap)) {
            SkeletonBlock(Modifier.padding(horizontal = editorialMargin(metrics)).fillMaxWidth().height(heroCardHeight(metrics.tier, compact = true)), HeroCorner)
            Row(Modifier.padding(horizontal = editorialMargin(metrics)), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(metrics.posterCols) { PosterSkeleton(Modifier.weight(1f)) }
            }
        }
        return
    }
    if (bootErr != null && cats == null) {
        Box(Modifier.fillMaxSize().padding(top = headerHeight), contentAlignment = Alignment.Center) {
            ErrorState("加载失败", note = bootErr) { scope.launch { bootstrap(true) } }
        }
        return
    }
    if (tabs.isEmpty()) {
        PluginFeedPage(p, onOpen, isPrimary = isPrimary)
        return
    }

    val selIdx = (PluginEditorialCache.selectedTab[p.id] ?: 0).coerceIn(0, tabs.lastIndex)
    val active = tabs[selIdx]
    val list = rememberSaveable("pl:${p.id}:${active.id}", saver = LazyListState.Saver) { LazyListState() }
    ReportScrolled(list)
    // Tap-首页-again scroll-to-top for plugin editorial pages;
    // re-registers when a sub-tab switch swaps the list state object.
    RegisterFeedScrollToTop(list)

    val subTabs: @Composable (Modifier, Boolean) -> Unit = { m, enabled ->
        // Editorial text tabs for every tab count (replaces both the
        // capsule strip and the >4 OptionChip scroll row): serif labels,
        // ink selected + sliding dot, pinned › arrow always resident
        // (explicit this round; acts only while the row overflows).
        // First label on the editorial margin line (see FeedPage).
        EditorialTextTabs(
            items = tabs.map { it.label },
            selectedIndex = selIdx,
            onSelect = { if (enabled) PluginEditorialCache.selectedTab[p.id] = it },
            modifier = m,
            trailingArrow = true,
            contentPadding = PaddingValues(horizontal = (editorialMargin(LocalLayoutMetrics.current) - 14.dp).coerceAtLeast(0.dp)),
        )
    }

    if (active is PluginSubTab.ActorRank) {
        // Same as FeedPage's ActorRank branch: ActorRankList does not
        // consume LocalChromeHeaderHeight, so inset by the stable
        // expanded header height to clear the overlay header.
        Box(Modifier.fillMaxSize().padding(top = headerHeight)) {
            com.iduanju.jiebudiao.ui.profile.ActorRankList(rootBottomInset() + 16.dp, list, preferredPluginId = p.id) {
                if (tabs.size > 1) subTabs(Modifier.padding(bottom = 6.dp), true)
            }
        }
        return
    }

    val boards = (active as PluginSubTab.Group).boards
    LaunchedEffect(p.id, active.id, HomeCacheRevision.value) { boards.firstOrNull()?.let { BoardCache.load(it) } }
    val metrics = LocalLayoutMetrics.current
    val library = IdjApp.instance.library
    val watching by remember { derivedStateOf { library.continueWatching.take(10) } }
    var refreshing by remember(p.id, active.id) { mutableStateOf(false) }

    val reservedStrip = if (tabs.size > 1) stripHeight else 0.dp
    Box(Modifier.fillMaxSize()) {
        GlassPullToRefresh(refreshing, {
            if (!refreshing) scope.launch {
                refreshing = true
                try { boards.mapNotNull { BoardCache.load(it, force = true) }.joinAll() } finally { refreshing = false }
            }
        }, Modifier.fillMaxSize(), topInset = headerHeight + reservedStrip) {
            LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(top = headerHeight + reservedStrip, bottom = rootBottomInset() + 16.dp)) {
                item("hero", "hero") { FeedHero(boards.firstOrNull(), onOpen) }
                if (isPrimary && watching.isNotEmpty()) item("watching", "watching") {
                    Box(Modifier.padding(top = EditorialSectionGap)) { ContinueRow(watching, onOpen) }
                }
                itemsIndexed(boards, key = { _, b -> b.id }, contentType = { _, _ -> "shelf" }) { n, b -> BoardShelf(b, n == 0, onOpen) }
            }
        }
        // Sticky overlay strip: solid bg plate + divider, translates up
        // to under the status bar with the chrome progress and stays
        // clickable there (see ChromeCollapsingOverlayStrip).
        if (tabs.size > 1) ChromeCollapsingOverlayStrip(
            solidBackground = true,
            headerHeight = headerHeight,
            modifier = Modifier.align(Alignment.TopStart).padding(top = headerHeight),
            onHeightChanged = { if (it != stripHeight) stripHeight = it },
        ) { enabled ->
            subTabs(Modifier, enabled)
        }
    }
}

private const val HERO_PICKS = 5

/** Hero of the first board: its top picks, a skeleton while they load, or a retry block. */
@Composable
private fun FeedHero(board: BoardSpec?, onOpen: (String) -> Unit) {
    val items = board?.let { BoardCache.items[it.id] }
    val picks = remember(items) { items?.take(HERO_PICKS).orEmpty() }
    val failed = board?.let { BoardCache.failed[it.id] }
    when {
        picks.isNotEmpty() -> PosterHero(board!!.title, picks, onOpen, compact = true)
        items == null && failed != null -> ErrorState("加载失败", note = failed) { BoardCache.load(board, force = true) }
        items == null -> SkeletonBlock(Modifier.padding(horizontal = editorialMargin(LocalLayoutMetrics.current)).fillMaxWidth().height(heroCardHeight(LocalLayoutMetrics.current.tier, compact = true)), HeroCorner)
    }
}

private val NoFontPadding = PlatformTextStyle(includeFontPadding = false)
// Editorial hero (reference layout): one rounded card, one Box — the
// cover fills the whole card under the Editorial overlay gradient
// (transparent 0% -> rgba(20,18,15,.45) 40% -> rgba(20,18,15,.92)
// 100%, styles/editorial/tokens.css `.hero.is-overlay .hero-body`),
// with the info content anchored to the foot on the gradient's dark
// end, so cover and 本周主推 info zone fuse with no hard image/strip
// cut and no white band in either mode. Small NO. 01 + 本周主推 +
// ivory dot top-left, episode pill top-right, big serif title pressed
// onto the cover's lower gradient, 01 / 05 page number above the heat
// figure; the info zone repeats 本周主推 + title + ivory-circle
// 立即观看 + tags, with the real heat/follow figure in gold at the
// right — the hero's one gold voice beside the masthead wave
// (guide.md: 1-2 per screen; HGSeries has no rating, never invent one).
// The ivory in-image text carries a soft warm shadow; in light mode
// HeroBackdrop's top scrim (not the shadow alone) is what keeps
// NO. 01 / 本周主推 readable on a bright cover.
private val HeroTextShadow = Shadow(Color(0xFF14120F).copy(alpha = 0.45f), Offset(0f, 1f), 6f)
private val HeroKicker = TextStyle(fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 2.sp, platformStyle = NoFontPadding, shadow = HeroTextShadow)
private val HeroNo = TextStyle(fontFamily = IdjSerifFamily, fontSize = 12.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Normal, letterSpacing = 1.sp, platformStyle = NoFontPadding, shadow = HeroTextShadow)
private val HeroTitle = TextStyle(fontFamily = IdjSerifFamily, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Normal, platformStyle = NoFontPadding, shadow = HeroTextShadow)
// Home compact hero title: 30sp Source Han Serif weight 400 (the family
// has no heavier档), tight tracking. Default PosterHero (SiteFeedPage)
// keeps 28sp.
private val HeroTitleCompact = TextStyle(fontFamily = IdjSerifFamily, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp, platformStyle = NoFontPadding, shadow = HeroTextShadow)
private val HeroMeta = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, platformStyle = NoFontPadding, shadow = HeroTextShadow)
// Compact hero small print carries the same NoFontPadding as the styles
// above: without it 「本周主推」/tagline measure taller than their
// lineHeight, and in the compact card that extra height pushed the
// meta line into the gradient foot. Non-compact keeps the plain
// fontSize/lineHeight form, so the tall hero is untouched.
private val HeroWeeklyCompact = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, platformStyle = NoFontPadding, shadow = HeroTextShadow)
private val HeroTaglineCompact = TextStyle(fontSize = 13.sp, lineHeight = 16.sp, platformStyle = NoFontPadding, shadow = HeroTextShadow)
private const val HERO_CTA = "立即观看"
// Local hero corner (reference ~18dp); the global radiusThumb token and
// LayoutMetrics page padding are deliberately untouched.
private val HeroCorner = 18.dp

/**
 * Hero card height: a single Box, cover full-bleed, info content
 * anchored over the gradient's dark foot — there is no separate image zone
 * any more. [compact] is the home tier: ~252dp on Compact (the old
 * 168dp image + 68dp strip hard cut, now one fused card), Medium /
 * Expanded capped at 268 / 284dp so a wide window never re-inflates
 * the hero. Default (SiteFeedPage plugin/CMS home) keeps its original
 * tall totals (340 / 364 / 388dp), likewise fused into one Box.
 */
private fun heroCardHeight(tier: SizeTier, compact: Boolean = false): Dp = when (tier) {
    SizeTier.Expanded -> if (compact) 284.dp else 388.dp
    SizeTier.Medium -> if (compact) 268.dp else 364.dp
    SizeTier.Compact -> if (compact) 252.dp else 340.dp
}

/** Height reserved at the card's foot for the overlaid info content;
 * the pager page pads its title stack clear of it and the 01 / 05
 * indicator sits on the gradient just above the heat figure. */

private fun heroInfoHeight(tier: SizeTier, compact: Boolean = false): Dp = when {
    compact && tier == SizeTier.Expanded -> 74.dp
    compact && tier == SizeTier.Medium -> 72.dp
    compact -> 68.dp
    tier == SizeTier.Expanded -> 86.dp
    else -> 82.dp
}

// Editorial overlay ink on the hero gradient's dark foot, both modes:
// ivory text, muted secondary, champagne gold. The light theme's ink
// text / deep gold are tuned for cream paper and would sink on the
// rgba(20,18,15,.92) foot, so the info zone and page indicator use
// these originals directly instead of the theme tokens.
private val HeroIvory = Color(0xFFEFE8DC)
private val HeroMuted = Color(0xFF998F82)
private val HeroGold = Color(0xFFD9B98C)
private val HeroWarmBlack = Color(0xFF14120F)

private fun heroKicker(board: String, i: Int) = if (board.isEmpty()) "本周主推" else "$board · 本周主推"

/**
 * One-card editorial hero: a single Box clipped at [HeroCorner] with a
 * soft downward shadow — cover backdrop full-bleed, pager over it, info
 * content anchored to the foot on the gradient's dark end, 01 / 05
 * just above it. The info content lives outside the pager and follows
 * the settled page (crossfade on settle), so the backdrop's
 * decode-on-stillness gate and the auto-advance pause logic stay
 * exactly as they were; the tablet HeroSideStack aligns to the same
 * total card height.
 */
@Composable
internal fun PosterHero(board: String, picks: List<HGSeries>, onOpen: (String) -> Unit, horizontalPadding: Dp = editorialMargin(LocalLayoutMetrics.current), resumeFraction: (String) -> Float = { IdjApp.instance.library.progress(it)?.fraction ?: 0f }, autoAdvance: Boolean = true, compact: Boolean = false) {
    val pager = rememberPagerState { picks.size }
    // Auto-advance pauses while the chrome is collapsing/expanding
    // (progress != 0: a vertical scroll or fling is in flight) or a
    // finger rests on the hero, so a page flip never triggers the
    // backdrop Crossfade + cover decode mid-fling. Progress is
    // consumed as a derived boolean only — composition reruns when it
    // flips across 0, never per scroll frame (emil-apple-design §1
    // Response / §11 Frame-level smoothness: no competing motion or
    // decode work on the scroll path). Resuming restarts the full 6s
    // wait, so the hero never flips immediately after a fling settles.
    val progressState = LocalChromeCollapseProgress.current
    val chromeMoving by remember(progressState) {
        // Epsilon, not exact 0: float residue from the settle spring
        // must not pause the hero forever at rest.
        derivedStateOf { progressState.value > 0.001f }
    }
    var fingerDown by remember { mutableStateOf(false) }
    val heroPaused = chromeMoving || fingerDown
    // Follows settledPage: currentPage flips halfway through the animation, which would restart the wait
    // and cancel the scroll, leaving the hero stuck between two pages.
    LaunchedEffect(pager, picks.size, heroPaused, autoAdvance) {
        if (autoAdvance && picks.size > 1 && !heroPaused) snapshotFlow { pager.settledPage }.collectLatest { page ->
            delay(6000)
            if (!pager.isScrollInProgress) heroScrollTo(pager, (page + 1) % picks.size)
        }
    }
    // Info strip sync: settled page only, so the strip crossfades once
    // the pager lands instead of chasing the swipe.
    var settled by remember(picks) { mutableIntStateOf(0) }
    LaunchedEffect(pager, picks.size) {
        snapshotFlow { pager.settledPage }.collect { settled = it.coerceIn(0, (picks.size - 1).coerceAtLeast(0)) }
    }
    val metrics = LocalLayoutMetrics.current
    val scope = rememberCoroutineScope()
    // Tablet: the hero card takes ~62 % and a 「热播速览」 stack fills the rest, so a wide window never shows one
    // small poster in front of an empty dark gradient.
    val withSide = metrics.tier != SizeTier.Compact && picks.size > 1
    BoxWithConstraints(Modifier.padding(horizontal = horizontalPadding).fillMaxWidth()) {
        val sideGap = 16.dp
        val heroWidth = if (withSide) (maxWidth - sideGap) * 0.64f else maxWidth
        val infoHeight = heroInfoHeight(metrics.tier, compact)
        val cardHeight = heroCardHeight(metrics.tier, compact)
        val c = IdjThemeColors
        val heroShape = RoundedCornerShape(HeroCorner)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(sideGap)) {
            Box(
                Modifier.width(heroWidth).height(cardHeight)
                    .shadow(
                        if (c.dark) 10.dp else c.cardElevation, heroShape,
                        ambientColor = if (c.dark) Color.Black.copy(alpha = 0.35f) else c.shadowSoft,
                        spotColor = if (c.dark) Color.Black.copy(alpha = 0.35f) else c.shadowSoft,
                    )
                    .clip(heroShape).background(c.thumb)
                    .then(
                        if (c.dark) Modifier.border(0.7.dp, c.hairline, heroShape)
                        else Modifier.border(1.dp, c.cardBorder, heroShape),
                    )
                    // Observe-only (initial pass, never consumes): a resting
                    // finger pauses auto-advance/backdrop changes without
                    // interfering with pager or card gestures.
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                fingerDown = event.changes.any { it.pressed }
                            }
                        }
                    },
            ) {
                HeroBackdrop(picks, pager, heroPaused)
                HorizontalPager(pager, Modifier.fillMaxSize().testTag("home.hero.pager")) { i -> picks.getOrNull(i)?.let { HeroPage(i, it, board, pager, onOpen, compact, infoHeight) } }
                // Info content anchored to the foot, over the gradient's
                // dark end; no backing plate in either mode.
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
                    HeroInfoStrip(picks, settled, heroWidth, infoHeight, resumeFraction, onOpen, compact)
                }
                // 01 / 05 on the gradient, just above where the heat
                // figure lands in the info zone (reference stack).
                HeroPageIndicator(pager, picks.size, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = infoHeight - 12.dp))
            }
            if (withSide) HeroSideStack(board, picks, pager, heroPaused, Modifier.weight(1f).height(cardHeight), onOpen) { i ->
                scope.launch { heroScrollTo(pager, i) }
            }
        }
    }
}

private suspend fun heroScrollTo(pager: PagerState, page: Int) = pager.animateScrollToPage(page, animationSpec = DS.panel())

/**
 * Cover backdrop filling the whole hero card; only this layer follows
 * the page change. The Crossfade target follows the settled page and
 * only updates while [paused] is false (chrome at rest, no finger
 * down), so the cover decode never starts mid vertical fling or
 * mid pager swipe — it fires once everything is still.
 *
 * One gradient layer over the full-bleed cover. Dark keeps the
 * Editorial original verbatim (styles/editorial/tokens.css
 * `.hero.is-overlay .hero-body`): transparent 0% ->
 * rgba(20,18,15,.45) 40% -> rgba(20,18,15,.92) 100%. Light keeps
 * the brightened cover through a low-alpha middle window but adds a
 * top scrim (.62 at 0% fading to .20 at 38%, then .30 at 55% ->
 * .82 at 100%): a fully transparent top left the ivory NO. 01 /
 * 本周主推 block unreadable on a bright cover, and the text shadow
 * alone could not carry it. The foot stays dark enough for the
 * ivory info strip and title text (ivory in both modes) to keep
 * contrast. It replaces the old two layers (thin warm scrim +
 * bottom dissolve into a paper tone): the foot lands on warm black
 * in both modes, so the 本周主推 info content anchored there fuses
 * with the cover through the gradient itself — no hard cut, no
 * white band in light mode, no backing plate.
 */
@Composable
private fun HeroBackdrop(picks: List<HGSeries>, pager: PagerState, paused: Boolean) {
    val c = IdjThemeColors
    var cover by remember(picks) { mutableStateOf(picks.firstOrNull()?.cover) }
    LaunchedEffect(picks, pager, paused) {
        if (!paused) snapshotFlow { pager.settledPage }.collect { page ->
            cover = picks.getOrNull(page)?.cover
        }
    }
    Crossfade(cover, animationSpec = Motion.fade(Motion.LONG), label = "heroBg") { url ->
        Box(Modifier.fillMaxSize()) {
            AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            Box(
                Modifier.fillMaxSize().background(
                    if (c.dark) {
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.4f to HeroWarmBlack.copy(alpha = 0.45f),
                            1f to HeroWarmBlack.copy(alpha = 0.92f),
                        )
                    } else {
                        // Light: a top scrim that fades out by ~38% so
                        // the ivory NO. 01 / 本周主推 block stays readable
                        // on a bright cover, while the cover's middle
                        // keeps the brightened, low-alpha window and the
                        // foot is unchanged.
                        Brush.verticalGradient(
                            0f to HeroWarmBlack.copy(alpha = 0.62f),
                            0.14f to HeroWarmBlack.copy(alpha = 0.52f),
                            0.26f to HeroWarmBlack.copy(alpha = 0.38f),
                            0.38f to HeroWarmBlack.copy(alpha = 0.20f),
                            0.55f to HeroWarmBlack.copy(alpha = 0.30f),
                            1f to HeroWarmBlack.copy(alpha = 0.82f),
                        )
                    },
                ),
            )
        }
    }
}

@Composable
private fun HeroPage(i: Int, s: HGSeries, board: String, pager: PagerState, onOpen: (String) -> Unit, compact: Boolean = false, bottomReserve: Dp = 0.dp) {
    val ivory = HeroIvory
    Column(
        Modifier.fillMaxSize().testTag("home.hero.page.$i")
            .graphicsLayer { alpha = 1f - kotlin.math.abs(pager.getOffsetDistanceInPages(i)).coerceIn(0f, 1f) * 1.6f }
            .pressClick(0.98f, label = "${heroKicker(board, i)}，${s.title}") {
                com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
                onOpen(s.seriesId)
            }
            // Bottom reserve = the overlaid info zone's height, so
            // the title stack ends just above it, on the gradient's
            // lower stretch.
            .padding(start = 16.dp, end = 16.dp, top = if (compact) 8.dp else 14.dp, bottom = bottomReserve),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            // Reference top-left block: small NO. 01 over a hairline,
            // 本周主推 under it, ivory dot beneath — no giant numeral.
            Column {
                Text(
                    "NO. " + (i + 1).toString().padStart(2, '0'),
                    Modifier.testTag("home.hero.no.$i"),
                    color = ivory, style = HeroNo, maxLines = 1,
                )
                Box(Modifier.padding(top = 3.dp).width(30.dp).height(0.75.dp).background(ivory.copy(alpha = 0.55f)))
                Text(
                    "本周主推", Modifier.padding(top = 4.dp).testTag("home.hero.kicker.$i"),
                    color = ivory,
                    style = if (compact) HeroWeeklyCompact else TextStyle(fontSize = 11.sp, lineHeight = 14.sp, shadow = HeroTextShadow),
                    maxLines = 1,
                )
                // Neutral ivory dot: gold on this screen is reserved for
                // the masthead wave + the heat/rating figure (guide.md
                // 1-2 gold voices per screen).
                Box(
                    Modifier.padding(top = 4.dp).size(4.dp).clip(CircleShape)
                        .background(ivory.copy(alpha = 0.85f)),
                )
            }
            Spacer(Modifier.weight(1f))
            // Episode pill, real count only.
            if (s.episodeCount > 0) Row(
                Modifier.testTag("home.hero.episodes.$i")
                    .clip(CircleShape)
                    .background(Color(0xFF0D0B09).copy(alpha = 0.34f))
                    .border(0.7.dp, ivory.copy(alpha = 0.38f), CircleShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(11.dp), tint = ivory)
                Text(
                    "${s.episodeCount}集", color = ivory,
                    style = if (compact) HeroWeeklyCompact else TextStyle(fontSize = 11.sp, lineHeight = 14.sp, shadow = HeroTextShadow),
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        // Tracked English column voice over the big serif title, then
        // the real subtitle (when it is a tagline, not 更新至/全N集
        // progress) and the tags · episodes line, ending on the
        // gradient's dark lower stretch.
        Text(boardEnglish(board), color = ivory.copy(alpha = 0.78f), style = HeroKicker, maxLines = 1)
        // Compact card is ~252dp with the bottom 68dp reserved for
        // the overlaid info content: the pressed-on title is one 30sp
        // SemiBold line (full title repeats single-line in the info
        // zone), so NO. block, episode pill, tagline and meta all fit
        // above the reserve without clipping, the meta foot landing
        // on the gradient and clear of the 01 / 05 indicator below
        // it (end = 64dp).
        Text(
            s.title, Modifier.padding(top = if (compact) 2.dp else 5.dp).testTag("home.hero.title.$i"),
            color = ivory, style = if (compact) HeroTitleCompact else HeroTitle,
            maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
        )
        val tagline = s.subtitle?.trim()?.takeIf {
            it.isNotEmpty() && !it.contains("更新至") && !it.startsWith("全") && it.length <= 24
        }
        if (tagline != null) Text(
            "— $tagline —", Modifier.padding(top = if (compact) 2.dp else 4.dp).testTag("home.hero.subtitle.$i"),
            color = ivory.copy(alpha = 0.92f),
            style = if (compact) HeroTaglineCompact else TextStyle(fontSize = 13.sp, lineHeight = 18.sp, shadow = HeroTextShadow),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        val episodeLabel = HomeFmt.progress(s)?.takeIf { it.contains("更新至") }
            ?: if (s.episodeCount > 0) "${s.episodeCount}集" else null
        val metaLine = (s.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(2) +
            listOfNotNull(episodeLabel)).joinToString(" · ")
        if (metaLine.isNotEmpty()) Text(
            metaLine,
            // Compact: end padding keeps the meta line clear of the
            // 01 / 05 indicator on the gradient below it.
            Modifier.padding(top = if (compact) 2.dp else 4.dp, bottom = if (compact) 8.dp else 20.dp, end = if (compact) 64.dp else 0.dp)
                .testTag("home.hero.meta.$i.0"),
            color = ivory.copy(alpha = 0.85f), style = HeroMeta, maxLines = 1, overflow = TextOverflow.Ellipsis,
        ) else Spacer(Modifier.height(if (compact) 8.dp else 20.dp))
    }
}

/** 01 / 05 page number replacing the dots (reference bottom-right,
 * hairlines either side), sitting on the gradient just above the heat
 * figure. Follows currentPage so the number flips with the swipe, not
 * after it. No backing plate in either mode: at this height the
 * Editorial gradient is already ~.75 warm black, so the ivory current
 * page and muted secondary read directly on it in both modes (the
 * light theme's warm ink would sink here). Neutral, not gold: the
 * screen's gold voices are the wave + the figure below it. */
@Composable
private fun HeroPageIndicator(pager: PagerState, count: Int, modifier: Modifier = Modifier) {
    if (count <= 1) return
    val current = pager.currentPage
    val faint = HeroMuted
    Row(
        modifier.testTag("home.hero.pageIndicator")
            .semantics { contentDescription = "第 ${current + 1} 部，共 $count 部" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.width(14.dp).height(0.75.dp).background(faint.copy(alpha = 0.55f)))
        Text(
            (current + 1).toString().padStart(2, '0'),
            color = HeroIvory, fontFamily = FontFamily.Serif, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1,
        )
        Text(
            "/ " + count.toString().padStart(2, '0'),
            color = faint, fontFamily = FontFamily.Serif, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1,
        )
        Box(Modifier.width(14.dp).height(0.75.dp).background(faint.copy(alpha = 0.55f)))
    }
}

/**
 * Info content anchored to the hero card's foot, over the gradient's
 * .92 warm-black end — no backing plate in either mode, the gradient
 * is the ground, and the text is ivory/muted/champagne in both modes
 * (light included: the foot is dark, so ink text would vanish;
 * gold appears only in the figure — wave + figure are the screen's
 * two gold voices, everything else here is ivory/muted):
 * 本周主推 small + muted dot, serif title with the ivory-circle
 * 立即观看 beside it, tags in the middle, and the real figure in gold
 * at the right — heat when playCount exists (follow count as the
 * small 人追剧 line under it, only when followCount > 0), else the
 * follow count itself, else nothing. No rating is ever invented.
 * Content crossfades on the settled page; the whole zone opens the
 * settled pick.
 */
@Composable
private fun HeroInfoStrip(picks: List<HGSeries>, settled: Int, width: Dp, height: Dp, resumeFraction: (String) -> Float, onOpen: (String) -> Unit, compact: Boolean = false) {
    // Editorial ink/muted on the gradient foot, both modes (see
    // HeroIvory): muted #998F82 holds ~5:1 even over a bright cover
    // ghosting through the .92 end, at 10.5-11.5sp included.
    val stripSecondary = HeroMuted
    val stripTertiary = HeroMuted
    AnimatedContent(
        targetState = settled,
        transitionSpec = {
            fadeIn(tween(220, easing = FastOutSlowInEasing)) togetherWith
                fadeOut(tween(160, easing = FastOutSlowInEasing))
        },
        label = "heroInfo",
    ) { i ->
        val s = picks.getOrNull(i) ?: return@AnimatedContent
        Box(
            Modifier.fillMaxWidth().height(height).testTag("home.hero.info.$i")
                .pressClick(0.99f, label = "$HERO_CTA，${s.title}") {
                    com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
                    onOpen(s.seriesId)
                },
        ) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Title column carries the strip's core information, so
                // it takes the lion's share of the flexible width: at
                // 390dp the old 1.35-vs-1 split with the tag column
                // left the title beside the CTA ellipsised to "...".
                // Tags yield first (hidden below 430dp card width);
                // where they do show, 2-vs-1 still favours the title.
                Column(Modifier.weight(2f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "本周主推", color = stripSecondary, fontSize = 11.sp, lineHeight = 14.sp,
                            letterSpacing = 3.sp, maxLines = 1,
                        )
                        Box(Modifier.size(4.dp).clip(CircleShape).background(stripSecondary))
                    }
                    Row(
                        Modifier.padding(top = if (compact) 4.dp else 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            s.title, Modifier.weight(1f, fill = false).testTag("home.hero.infoTitle.$i"),
                            color = HeroIvory, fontFamily = IdjSerifFamily, fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            Modifier.testTag("home.hero.cta.$i"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            // Editorial primary button is ivory-solid
                            // (guide.md), not gold — gold stays with
                            // the wave + figure on this screen.
                            Box(
                                Modifier.size(26.dp).clip(CircleShape).background(HeroIvory),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.PlayArrow, null, Modifier.size(15.dp), tint = HeroWarmBlack)
                            }
                            Text(HERO_CTA, color = HeroIvory, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        }
                    }
                }
                val tagText = s.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(3).joinToString(" / ")
                if (tagText.isNotEmpty() && width >= 430.dp) Text(
                    tagText,
                    Modifier.weight(1f).padding(horizontal = 12.dp).padding(top = 16.dp),
                    color = stripSecondary, fontSize = 11.5.sp, lineHeight = 15.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                val figure = when {
                    s.playCount > 0 -> DS.count(s.playCount) to "热度"
                    s.followCount > 0 -> DS.count(s.followCount) to "人追剧"
                    else -> null
                }
                if (figure != null) Column(horizontalAlignment = Alignment.End) {
                    // Split DS.count's "512.6 万" / "1.2 亿" / "1234"
                    // locally (DS.count itself is site-wide, untouched):
                    // the number alone carries the gold italic serif at
                    // 18sp; the 万/亿 unit and the 热度/人追剧 label
                    // step down to 10.5sp grey beside it.
                    val figureParts = figure.first.split(" ", limit = 2)
                    // Baseline alignment, not bottom alignment + padding
                    // nudges: the 18sp number and the 10.5sp 万/热度 share
                    // one text baseline.
                    Row {
                        Text(
                            figureParts[0], Modifier.testTag("home.hero.figure.$i").alignByBaseline(),
                            color = HeroGold, fontFamily = FontFamily.Serif,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                            fontSize = 18.sp, lineHeight = 21.sp, maxLines = 1,
                        )
                        if (figureParts.size > 1) Text(
                            figureParts[1], color = stripTertiary, fontSize = 10.5.sp, lineHeight = 14.sp,
                            maxLines = 1, modifier = Modifier.padding(start = 2.dp).alignByBaseline(),
                        )
                        Text(
                            figure.second, color = stripTertiary, fontSize = 10.5.sp, lineHeight = 14.sp,
                            maxLines = 1, modifier = Modifier.padding(start = 3.dp).alignByBaseline(),
                        )
                    }
                    // 追剧人数 only from a real followCount, and only as
                    // the sub-line when heat is the big figure.
                    if (s.playCount > 0 && s.followCount > 0) Text(
                        "${DS.count(s.followCount)}人追剧",
                        color = stripSecondary, fontSize = 10.5.sp, lineHeight = 14.sp, maxLines = 1,
                    )
                }
            }
            val progFraction = remember(s.seriesId) { resumeFraction(s.seriesId) }
            if (progFraction > 0.01f) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.5.dp).background(HeroIvory.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progFraction.coerceIn(0.06f, 1f)).background(HeroIvory))
                }
            }
        }
    }
}

/**
 * Tablet-only 「热播速览」 companion to the hero: the other picks of the same board as compact rows on the same
 * cover material, so the hero row is balanced edge to edge. Tapping a row focuses it in the hero; the
 * round arrow opens its detail page.
 */
@Composable
private fun HeroSideStack(board: String, picks: List<HGSeries>, pager: PagerState, paused: Boolean, modifier: Modifier, onOpen: (String) -> Unit, onFocus: (Int) -> Unit) {
    val others by remember(picks, pager) { derivedStateOf { picks.indices.filter { it != pager.currentPage }.take(3) } }
    // Same stillness gate as HeroBackdrop: the cover Crossfade
    // (and its decode) only fires while the chrome/finger are at rest.
    var sideCover by remember(picks) { mutableStateOf(picks.getOrNull(1)?.cover ?: picks.firstOrNull()?.cover) }
    LaunchedEffect(others, paused) {
        if (!paused) sideCover = picks.getOrNull(others.firstOrNull() ?: 0)?.cover
    }
    val c = IdjThemeColors
    val sideShape = RoundedCornerShape(c.radiusThumb)
    Box(modifier
        .then(if (c.dark) Modifier else Modifier.shadow(c.cardElevation, sideShape, ambientColor = c.shadowSoft, spotColor = c.shadowSoft))
        .clip(sideShape).background(c.thumb)) {
        Crossfade(sideCover, animationSpec = Motion.fade(Motion.LONG), label = "heroSideBg") { url ->
            AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
            if (c.dark) Color(0xFF0D0B09).copy(0.42f) else c.bg.copy(0.55f),
            if (c.dark) Color(0xFF14120F).copy(0.88f) else c.bg.copy(0.94f),
        ))))
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("热播速览", color = c.text, fontSize = 16.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal)
                Spacer(Modifier.width(6.dp))
                if (board.isNotEmpty()) Text(board, color = c.secondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(6.dp))
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.SpaceEvenly) {
                others.forEach { i ->
                    val s = picks[i]
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .testTag("home.hero.side.$i").pressClick(0.98f, label = s.title) { onFocus(i) }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(36.dp, 48.dp).clip(RoundedCornerShape(c.radiusThumb)).background(c.thumb)) {
                            AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("${i + 1}", color = c.secondary, fontSize = 18.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, modifier = Modifier.width(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.title, color = c.text, fontSize = 14.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val meta = homeShelfMeta(s)
                            if (meta.isNotEmpty()) Text(meta, color = c.secondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Box(Modifier.size(44.dp).pressClick(label = "打开 ${s.title}") { onOpen(s.seriesId) }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(30.dp).clip(CircleShape).border(0.8.dp, c.hairline, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = c.secondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HomeBadge(text: String, modifier: Modifier = Modifier) {
    Box(modifier.heightIn(min = 17.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF0D0B09).copy(0.62f)).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Color(0xFFEFE8DC), fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** Tracked English subtitle for a board head (Editorial column voice). */
private fun boardEnglish(title: String): String = when {
    "新" in title -> "NEW TODAY"
    "人气" in title || "热" in title || "播" in title || "榜" in title || "排行" in title -> "TRENDING"
    "推荐" in title || "精选" in title -> "FEATURED"
    "完结" in title -> "COMPLETED"
    "更新" in title -> "JUST UPDATED"
    else -> "THE COLLECTION"
}

/**
 * One board as section header + a chunked two-row landscape-card grid
 * (reference home layout): phones show 2 columns x 2 rows (4 cards,
 * [LayoutMetrics.posterCols] = 2), tablets [LayoutMetrics.wideCardCols]
 * columns x 2 rows. No horizontal shelf scrolling; the full board stays
 * behind the header's 查看全部/更多 (MoreLink) entry. 10dp column gaps,
 * 8dp row gap. Section rhythm: EditorialSectionGap (40dp, the
 * `--section-gap` original) from the previous block to the 1dp
 * hairline, then the section-head originals (14dp padding-top + 30dp
 * compact head + 6dp gap) and two compact card rows.
 * Loads when it is about to show.
 */
@Composable
private fun BoardShelf(b: BoardSpec, first: Boolean, onOpen: (String) -> Unit) {
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
    val metrics = LocalLayoutMetrics.current
    LaunchedEffect(b.id, HomeCacheRevision.value) { BoardCache.load(b) }
    val items = BoardCache.items[b.id]
    val failed = items == null && BoardCache.failed.containsKey(b.id)
    val cols = if (metrics.tier == SizeTier.Compact) metrics.posterCols else metrics.wideCardCols
    // 第一个榜单一律跳过 hero 里已展示的剧；每榜只截 2 行，余下走「更多」整榜页。
    val list = remember(items, first, cols) {
        items?.drop(if (first) HERO_PICKS else 0)?.take(cols * 2)
    }
    val margin = editorialMargin(metrics)
    Column(Modifier.padding(top = EditorialSectionGap)) {
        // Editorial section head: top hairline (1dp, --line) with the
        // original 14dp padding-top to the small serif title + tracked
        // English under it, 查看全部 pinned right — rule, head and
        // shelf share the one editorial margin line.
        SectionHeadHairline(margin)
        SectionHeader2(b.title, if (failed) "加载失败，下拉重试" else boardEnglish(b.title), inset = margin, editorialPlain = true, compact = true, modifier = Modifier.padding(top = 14.dp)) { MoreLink("查看全部", compact = true) { go(b.route) } }
        if (!failed) {
            Column(Modifier.padding(horizontal = margin).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (list == null) {
                    repeat(2) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(cols) { PosterSkeleton(Modifier.weight(1f), aspect = 1.72f) }
                        }
                    }
                } else {
                    list.chunked(cols).forEach { rowItems ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            rowItems.forEach { s ->
                                com.iduanju.jiebudiao.ui.category.PosterCell(s, null, homeShelfMeta(s), onOpen, Modifier.weight(1f), editorialHome = true, compact = true)
                            }
                            // Short last row keeps the column track width.
                            repeat(cols - rowItems.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

/** "悬疑 · 96 集". */
private fun homeShelfMeta(s: HGSeries): String {
    // PosterCell's figure covers heat/episodes; surface the real
    // follow count in meta only when neither of those exists.
    val parts = listOfNotNull(
        s.tags.firstOrNull(),
        if (s.episodeCount > 0) "${s.episodeCount} 集" else null,
        if (s.episodeCount == 0 && s.playCount == 0L && s.followCount > 0) DS.count(s.followCount) + "追剧" else null,
    )
    return if (parts.isEmpty()) (if (s.playCount > 0) DS.count(s.playCount) + "热度" else HomeFmt.meta(s)) else parts.joinToString(" · ")
}

private object HomeSharedCardGate {
    var activeKey by mutableStateOf<String?>(null)
}

/** Editorial/Porcelain landscape card, same home look as PosterCell's
 * editorialHome variant (reference two-column grid): local ~14dp
 * corner (global radiusThumb untouched), in-image top-left tag label
 * with ivory dot, serif title below, then 分类 · 集数 at the left and
 * the real heat/follow figure at the right, in step with PosterCell:
 * number 14sp neutral-ink italic serif (home gold = masthead wave +
 * hero heat only, two instances per screen), 万/亿 unit and 热度/追剧
 * label split
 * out at 10.5sp grey in the render layer only (DS.count untouched).
 * Episodes live on the left meta line, never as the right-hand figure;
 * HGSeries has no rating, so no star and no invented number — no
 * real heat/follow count means no figure. */
@Composable
fun HomePosterCard(s: HGSeries, onOpen: (String) -> Unit) {
    val c = IdjThemeColors
    val slotHash = androidx.compose.runtime.currentCompositeKeyHash
    val cardKey = remember(slotHash, s.seriesId) { "$slotHash:${s.seriesId}" }
    val shareActive by remember(cardKey) { derivedStateOf { HomeSharedCardGate.activeKey == cardKey } }
    Column(Modifier.pressClick(0.97f, label = s.title) {
        HomeSharedCardGate.activeKey = cardKey
        com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
        onOpen(s.seriesId)
    }) {
        val posterShape = RoundedCornerShape(14.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.55f)
                .then(if (shareActive) Modifier.continuitySharedElement("poster-${s.seriesId}") else Modifier)
                .then(
                    if (c.dark) {
                        Modifier.border(0.7.dp, c.hairline, posterShape)
                    } else {
                        Modifier
                            .shadow(c.cardElevation, posterShape, ambientColor = c.shadowSoft, spotColor = c.shadowSoft)
                            .border(1.dp, c.cardBorder, posterShape)
                    },
                )
                .clip(posterShape)
                .background(c.thumb),
        ) {
            AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.Center)
            val tagLabel = s.tags.map { it.trim() }.filter { it.isNotEmpty() }
                .distinct().take(2).joinToString(" · ")
            if (tagLabel.isNotEmpty()) {
                // Bare ivory label over the cover with an ivory dot
                // beneath; a short top scrim keeps it legible on
                // bright covers without a pill (as PosterCell).
                Box(
                    Modifier.align(Alignment.TopStart).fillMaxWidth().height(48.dp)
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
                        fontSize = 11.sp, letterSpacing = 0.5.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // Neutral ivory dot; the card's gold voice is the
                    // heat figure below (wave + figure per screen).
                    Box(
                        Modifier.padding(top = 4.dp).size(3.dp)
                            .clip(CircleShape).background(Color(0xFFEFE8DC).copy(alpha = 0.85f)),
                    )
                }
            }
        }
        Text(
            s.title,
            color = c.text,
            fontFamily = IdjSerifFamily,
            fontSize = 15.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp).then(if (shareActive) Modifier.continuitySharedElement("title-${s.seriesId}") else Modifier),
        )
        val figure = when {
            s.playCount > 0 -> DS.count(s.playCount) to "热度"
            s.followCount > 0 -> DS.count(s.followCount) to "追剧"
            else -> null
        }
        val episodeLabel = HomeFmt.progress(s)?.takeIf { it.contains("更新至") }
            ?: if (s.episodeCount > 0) "${s.episodeCount}集" else null
        val meta = (s.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(2) +
            listOfNotNull(episodeLabel)).joinToString(" · ")
        if (meta.isNotEmpty() || figure != null) Row(
            // Fixed minimum height keeps shelf rows on one baseline
            // whether or not a real figure exists.
            Modifier.fillMaxWidth().padding(top = 3.dp).heightIn(min = 24.dp),
        ) {
            // Meta and figure share one text baseline (alignByBaseline),
            // not bottom alignment + padding nudges.
            Text(
                meta, color = c.tertiary, fontSize = 11.5.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).alignByBaseline(),
            )
            if (figure != null) {
                // Same split as PosterCell's editorialHome figure:
                // DS.count's "512.6 万" -> gold 14sp number + grey
                // 10.5sp 万/亿 unit + grey 10.5sp 热度/追剧 label.
                val figureParts = figure.first.split(" ", limit = 2)
                Text(
                    figureParts[0], color = c.text,
                    fontFamily = FontFamily.Serif, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    fontSize = 14.sp, lineHeight = 17.sp, maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp).alignByBaseline(),
                )
                if (figureParts.size > 1) Text(
                    figureParts[1], color = c.tertiary, fontSize = 10.5.sp, maxLines = 1,
                    modifier = Modifier.padding(start = 2.dp).alignByBaseline(),
                )
                Text(
                    figure.second, color = c.tertiary, fontSize = 10.5.sp, maxLines = 1,
                    modifier = Modifier.padding(start = 3.dp).alignByBaseline(),
                )
            }
        }
    }
}

@Composable
fun PosterCard(s: HGSeries, onOpen: (String) -> Unit) = HomePosterCard(s, onOpen)

/** ui-redesign 10 `.cw`: 296 dp cards on phones; equal-width 4-col (Expanded) / 2-col (Medium) cinema grid on tablets. */
@Composable
internal fun ContinueRow(list: List<WatchProgress>, onOpen: (String) -> Unit, onPlay: ((WatchProgress) -> Unit)? = null) {
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
    val metrics = LocalLayoutMetrics.current
    val play: (WatchProgress) -> Unit = onPlay ?: { p -> go(Routes.resume(p)) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Same Editorial section-head top hairline as the board
        // shelves: 1dp rule, 14dp padding-top to the title; the outer
        // 12dp spacedBy then separates head from the cards.
        Column {
            SectionHeadHairline(editorialMargin(metrics))
            SectionHeader2("继续观看", "CONTINUE WATCHING", inset = editorialMargin(metrics), modifier = Modifier.padding(top = 14.dp)) { MoreLink { go("library/history") } }
        }
        if (metrics.continueGridCols > 0) {
            val cols = metrics.continueGridCols
            val visible = list.take(cols)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = editorialMargin(metrics)),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                visible.forEach { p ->
                    TabletContinueCard(p, onOpen, play, Modifier.weight(1f))
                }
                repeat(cols - visible.size) { Spacer(Modifier.weight(1f)) }
            }
        } else {
            LazyRow(contentPadding = PaddingValues(horizontal = editorialMargin(metrics), vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list.take(10), key = { it.seriesId }, contentType = { "watching" }) { p ->
                    ContinueCard(p, onOpen, play, Modifier.animateItem().width(metrics.continueCardWidth))
                }
            }
        }
    }
}

@Composable
private fun TabletContinueCard(p: WatchProgress, onOpen: (String) -> Unit, onPlay: (WatchProgress) -> Unit, modifier: Modifier) {
    val c = IdjThemeColors
    var menu by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .then(if (c.dark) Modifier else Modifier.shadow(c.cardElevation, RoundedCornerShape(c.radiusThumb), ambientColor = c.shadowThumb, spotColor = c.shadowThumb))
                .clip(RoundedCornerShape(c.radiusThumb))
                .background(Brush.linearGradient(listOf(Color(0xFF2A2620), Color(0xFF14120F))))
                .pressLongClick(0.98f, label = p.title, longLabel = "删除观看记录", onLongClick = { menu = true }) { onOpen(p.seriesId) },
        ) {
            if (p.cover.isNotBlank()) {
                AsyncImage(p.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            } else {
                Icon(Icons.Filled.PlayArrow, null, Modifier.align(Alignment.Center).size(30.dp), tint = Color.White.copy(0.22f))
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(0.04f),
                        0.54f to Color.Black.copy(0.20f),
                        1f to Color.Black.copy(0.68f),
                    ),
                ),
            )
            Box(
                Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 11.dp).size(36.dp)
                    .glassSurface(CircleShape, dark = true, shadowRadius = 6.dp, fallbackAlpha = 0.65f, activeOverlay = Color.White.copy(0.10f))
                    .pressClick(label = "继续播放 ${p.title}") { onPlay(p) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp).offset(x = 1.dp), tint = Color.White)
            }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.5.dp).background(Color(0xFFEFE8DC).copy(0.22f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(p.fraction.coerceIn(0.04f, 1f)).background(Color(0xFFEFE8DC)))
            }
            GlassMenu(menu, { menu = false }) {
                GlassMenuItem("删除观看记录", icon = Icons.Outlined.Delete, destructive = true) { menu = false; IdjApp.instance.library.removeProgress(p.seriesId) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(p.title, color = c.text, fontSize = 15.sp, fontFamily = IdjSerifFamily, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(remember(p.resumeLabel) { DS.spaced(p.resumeLabel) }, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ContinueCard(p: WatchProgress, onOpen: (String) -> Unit, onPlay: (WatchProgress) -> Unit, modifier: Modifier) {
    val c = IdjThemeColors
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(Modifier.fillMaxWidth().pressLongClick(0.98f, label = p.title, longLabel = "删除观看记录", onLongClick = { menu = true }) { onOpen(p.seriesId) }
            .dsCard().padding(start = 10.dp, end = 9.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(52.dp, 69.dp).clip(RoundedCornerShape(c.radiusThumb)).background(c.thumb)) {
                AsyncImage(p.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f)) {
                Text(p.title, color = c.text, fontSize = 16.sp, fontFamily = IdjSerifFamily, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(remember(p.resumeLabel) { DS.spaced(p.resumeLabel) }, color = c.secondary, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                DSProgressBar(p.fraction, Modifier.padding(top = 9.dp))
            }
            Box(Modifier.size(44.dp).pressClick(label = "继续播放 ${p.title}") { onPlay(p) }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(c.text), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(18.dp).offset(x = 1.dp), tint = c.bg)
                }
            }
        }
        GlassMenu(menu, { menu = false }) {
            GlassMenuItem("删除观看记录", icon = Icons.Outlined.Delete, destructive = true) { menu = false; IdjApp.instance.library.removeProgress(p.seriesId) }
        }
    }
}
