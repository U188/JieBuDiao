package com.iduanju.jiebudiao.ui.category

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.ui.components.ErrorState
import com.iduanju.jiebudiao.ui.components.GlassIconButton
import com.iduanju.jiebudiao.ui.components.GlassSpinner
import com.iduanju.jiebudiao.ui.components.GlassTextButton
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.components.PosterSkeleton
import com.iduanju.jiebudiao.ui.components.RowSkeleton
import com.iduanju.jiebudiao.ui.components.continuitySharedElement
import com.iduanju.jiebudiao.ui.components.dsPinned
import com.iduanju.jiebudiao.ui.home.BoardSpec
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Survives opening a drama from the board: list, paging cursor and scroll position stay when coming back. */
class BoardState : ViewModel() {
    val items = mutableStateListOf<HGSeries>()
    val page = mutableIntStateOf(1)
    val nextOffset = mutableIntStateOf(0)
    val sessionId = mutableStateOf<String?>(null)
    val hasMore = mutableStateOf(true)
    val loading = mutableStateOf(false)
    val err = mutableStateOf<String?>(null)
    val grid = LazyGridState()
}

/**
 * Full board behind a home section's 「全部」 with Mode a scroll-driven
 * large-title collapse into the top bar (transform-only, zero relayout) and
 * Predictive Back. Rank boards read as an editorial directory (gold italic
 * numerals, serif row titles, hairlines, real counts via [RankRow]);
 * collection boards keep the borderless poster grid. The column head is a
 * serif title with a tracked English kicker and a hairline, both fading
 * out as the title collapses into the bar.
 */
@Composable
fun BoardScreen(board: BoardSpec, onBack: () -> Unit, onOpenDetail: (String) -> Unit) {
    val c = IdjThemeColors
    val reduceMotion = LocalReduceMotion.current
    val density = LocalDensity.current
    val vm: BoardState = viewModel(key = board.id)
    val items = vm.items
    var page by vm.page
    var nextOffset by vm.nextOffset
    var sessionId by vm.sessionId
    var hasMore by vm.hasMore
    var loading by vm.loading
    var err by vm.err

    fun load() {
        if (loading) return
        loading = true; err = null
        vm.viewModelScope.launch {
            try {
                val p = withContext(Dispatchers.IO) { board.fetch(page = page, offset = nextOffset, sessionId = sessionId, seenIds = items.map { it.seriesId }) }
                val seen = items.mapTo(HashSet()) { it.seriesId }
                val fresh = p.items.filter { seen.add(it.seriesId) }
                items.addAll(fresh)
                page += 1
                nextOffset = p.nextOffset ?: (nextOffset + fresh.size)
                if (!p.sessionId.isNullOrEmpty()) sessionId = p.sessionId
                hasMore = p.hasMore && fresh.isNotEmpty()
            } catch (e: Exception) { err = (e as? com.iduanju.jiebudiao.core.plugin.PluginException)?.friendly ?: (e.message ?: "加载失败") }
            loading = false
        }
    }
    LaunchedEffect(board.id) { if (items.isEmpty()) load() }
    val grid = vm.grid
    LaunchedEffect(grid) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last -> if (hasMore && !loading && err == null && last >= items.size - 3) load() }
    }

    val predictiveBackProgress = remember { Animatable(0f) }
    PredictiveBackHandler { progressFlow ->
        try {
            progressFlow.collect { event ->
                predictiveBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            // Keep final gesture progress through pop exit so the board does not snap back before leaving.
            onBack()
        } catch (_: kotlinx.coroutines.CancellationException) {
            predictiveBackProgress.animateTo(0f, tween(Motion.SHORT, easing = Motion.ContinuityEase))
        }
    }

    val collapseRangePx = with(density) { 64.dp.toPx() }.coerceAtLeast(1f)
    val collapseProgress by remember(collapseRangePx) {
        derivedStateOf {
            if (grid.firstVisibleItemIndex > 0) 1f
            else (grid.firstVisibleItemScrollOffset / collapseRangePx).coerceIn(0f, 1f)
        }
    }
    val pinned by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 8 } }

    // Reduced motion: no morph. The single title fades out (75ms), teleports
    // between expanded/collapsed placement at the midpoint, fades back in
    // (75ms) = 150ms total, wall-clock so animator scale 0 cannot snap it.
    val titleCollapsedTarget by remember { derivedStateOf { collapseProgress >= 0.5f } }
    var titleDisplayedCollapsed by remember { mutableStateOf(titleCollapsedTarget) }
    var titleFadeAlpha by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(titleCollapsedTarget, reduceMotion) {
        if (!reduceMotion) {
            titleDisplayedCollapsed = titleCollapsedTarget
            titleFadeAlpha = 1f
        } else if (titleCollapsedTarget != titleDisplayedCollapsed) {
            suspend fun fadeTo(target: Float) {
                val start = titleFadeAlpha
                val startNs = System.nanoTime()
                val durNs = 75_000_000L
                while (true) {
                    val f = androidx.compose.runtime.withFrameNanos {
                        ((System.nanoTime() - startNs).toFloat() / durNs).coerceIn(0f, 1f)
                    }
                    titleFadeAlpha = start + (target - start) * f
                    if (f >= 1f) break
                }
                titleFadeAlpha = target
            }
            fadeTo(0f)
            titleDisplayedCollapsed = titleCollapsedTarget
            fadeTo(1f)
        }
    }

    val cols = LocalLayoutMetrics.current.posterCols
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val backCorner = if (reduceMotion) 0.dp else (24.dp * predictiveBackProgress.value)

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val backP = predictiveBackProgress.value
                if (!reduceMotion && backP > 0.001f) {
                    val s = 1f - 0.14f * backP
                    scaleX = s
                    scaleY = s
                    translationX = size.width * 0.06f * backP
                    shape = RoundedCornerShape(backCorner)
                    clip = true
                }
            }
            .background(c.bg),
    ) {
        LazyVerticalGrid(
            GridCells.Fixed(cols),
            Modifier.fillMaxSize(),
            state = grid,
            // Fixed top inset: status + 40dp nav + 52dp large-title/head reserve.
            // Never varies with collapse progress; content slides under the
            // solid nav plate (collapsed total = status + 40dp).
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = statusTop + 92.dp, bottom = bottom + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            itemsIndexed(
                items,
                key = { _, s -> s.seriesId },
                span = { _, _ -> if (board.isRank) full() else GridItemSpan(1) },
                contentType = { _, _ -> if (board.isRank) "rank" else "poster" },
            ) { i, s ->
                if (board.isRank) {
                    Column(Modifier.animateItem()) {
                        if (i > 0) Hairline()
                        RankRow(s, i + 1, onOpenDetail)
                    }
                } else {
                    Box(Modifier.animateItem().continuitySharedElement("poster-${s.seriesId}")) {
                        NumberedPosterCell(s, null, onOpenDetail)
                    }
                }
            }
            if (items.isEmpty()) {
                if (err != null) item("error", full, "state") { ErrorState("加载失败", note = err) { load() } }
                else if (board.isRank) items(8, key = { "rowSkeleton$it" }, span = { full() }, contentType = { "rowSkeleton" }) { RowSkeleton(thumb = 0.dp) }
                else items(cols * 4, key = { "skeleton$it" }, contentType = { "skeleton" }) { PosterSkeleton(Modifier.padding(bottom = 16.dp)) }
            } else item("footer", full, "footer") {
                Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                    when {
                        loading -> GlassSpinner(size = 24.dp)
                        err != null -> GlassTextButton("$err · 点击重试", color = c.secondary, fontSize = 13.sp) { load() }
                        !hasMore -> Text("没有更多了", color = c.tertiary, fontSize = 12.sp)
                    }
                }
            }
        }

        // Solid plate (haze = null): no blur, content passes underneath.
        // Nav row is self-drawn at 40dp visual height (was 44dp + 6dp pad);
        // it carries only the back button — the title is the overlay below,
        // so there is never a second (crossfading) title in the bar.
        Box(Modifier.fillMaxWidth().dsPinned(pinned, haze = null)) {
            Row(
                Modifier.statusBarsPadding().height(40.dp).fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassIconButton(
                    Icons.AutoMirrored.Rounded.ArrowBackIos,
                    "返回",
                    backdrop = null,
                    size = 36.dp,
                    iconSize = 18.dp,
                    onClick = onBack,
                )
            }
        }

        // Single resident title element: expanded = 26sp left-aligned below
        // the nav; collapsed = scaled to 16/26 (visual 16sp) and translated
        // to the nav centre. One progress drives scale + translation in the
        // layer phase only (transform/opacity, no recomposition per frame),
        // so slow-scroll intermediate states show exactly one title.
        val screenWidthPx = with(density) { maxWidth.toPx() }
        Text(
            text = board.title,
            color = c.text,
            fontFamily = FontFamily.Serif,
            fontSize = 26.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 16.dp, top = statusTop + 44.dp)
                .widthIn(max = maxWidth - 128.dp)
                .semantics { heading() }
                .graphicsLayer {
                    val t = if (reduceMotion) {
                        if (titleDisplayedCollapsed) 1f else 0f
                    } else {
                        collapseProgress
                    }
                    val scale = 1f - (1f - 16f / 26f) * t
                    transformOrigin = TransformOrigin(0.5f, 0.5f)
                    scaleX = scale
                    scaleY = scale
                    // Centre the (scaled) title on screen: layout centre is
                    // 16dp + width/2, target centre is screenWidth/2.
                    translationX = (screenWidthPx / 2f - (16.dp.toPx() + size.width / 2f)) * t
                    // Nav centre sits 20dp below the status bar; title top
                    // sits 44dp below it, so lift by 24dp + half its height.
                    translationY = (-24.dp.toPx() - size.height / 2f) * t
                    alpha = if (reduceMotion) titleFadeAlpha else 1f
                },
        )

        // Column-head furniture: tracked English kicker at the title's
        // trailing end and the hairline under the head. Both are pure
        // functions of the same collapse progress (alpha only, layer
        // phase), gone before the title reaches the bar; reduced motion
        // cross-fades them with the title instead of travelling.
        val headAlpha: () -> Float = {
            if (reduceMotion) {
                if (titleDisplayedCollapsed) 0f else titleFadeAlpha
            } else {
                1f - collapseProgress
            }
        }
        Text(
            text = if (board.isRank) "THE CHART" else "COLLECTION",
            color = c.accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.16.em,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 16.dp, top = statusTop + 58.dp)
                .graphicsLayer { alpha = headAlpha() },
        )
        Box(
            Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = statusTop + 84.dp)
                .height(0.7.dp)
                .graphicsLayer { alpha = headAlpha() }
                .background(c.hairline),
        )
    }
}
