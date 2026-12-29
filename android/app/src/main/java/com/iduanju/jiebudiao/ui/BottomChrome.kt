package com.iduanju.jiebudiao.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import com.iduanju.jiebudiao.audiobook.AudiobookMiniPlayer
import com.iduanju.jiebudiao.music.MusicMiniPlayerBar
import com.iduanju.jiebudiao.music.musicM2ExpandedHeight
import com.iduanju.jiebudiao.ui.components.LocalAnimatedVisibilityScope
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.components.chromeSurface
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlin.math.abs
import kotlin.math.roundToInt

internal val LocalBottomInset = compositionLocalOf { 12.dp }
internal val LocalDockScroll = compositionLocalOf<DockScroll?> { null }

@Composable
internal fun ExpandDockAtTop(list: ScrollableState) {
    val scroll = LocalDockScroll.current ?: return
    LaunchedEffect(scroll, list) {
        snapshotFlow { list.canScrollBackward }.collect { if (!it) scroll.expand() }
    }
}

internal class DockScroll(private val followNestedScroll: Boolean, private val density: Float) : NestedScrollConnection {
    var compact by mutableStateOf(false)
        private set
    var useCompactInset by mutableStateOf(false)
    private var travel = 0f
    private var switchedThisDrag = false
    var homeFeed: ScrollableState? = null
        set(value) {
            field = value
            switchedThisDrag = false
            expand()
        }

    private fun collapse() {
        travel = 0f
        compact = true
    }

    fun expand() {
        travel = 0f
        compact = false
        useCompactInset = false
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || abs(consumed.x) > abs(consumed.y)) return Offset.Zero
        val feed = homeFeed
        if (feed != null) {
            if (switchedThisDrag || !feed.isScrollInProgress || !feed.canScrollBackward) return Offset.Zero
            val distance = if (compact) consumed.y else -consumed.y
            travel = (travel + distance / density).coerceAtLeast(0f)
            val threshold = if (compact) 56f else 80f
            if (travel >= threshold) {
                switchedThisDrag = true
                if (compact) expand() else collapse()
            }
            return Offset.Zero
        }
        if (!followNestedScroll) return Offset.Zero
        if (compact && consumed.y > 0f && available.y > 0f) expand()
        val delta = consumed.y / density
        if (delta * travel < 0f) travel = 0f
        travel += delta
        if (!compact && travel <= -32f) collapse()
        else if (compact && travel >= 16f) expand()
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (homeFeed != null) {
            switchedThisDrag = false
            travel = 0f
        }
        return Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (homeFeed == null && compact && available.y > 0f && abs(available.x) < available.y) expand()
        return Velocity.Zero
    }
}

private val DockHeight = 56.dp
private val BarGap = 4.dp

internal data class BottomChromeMetrics(
    val dock: Boolean,
    val music: Boolean,
    val audio: Boolean,
    val rail: Boolean,
    val expandedHeight: Dp,
    val compactHeight: Dp,
    val useCompactInset: Boolean,
) {
    val margin = if (rail) 16.dp else 6.dp
    val travel = if (dock) DockHeight + BarGap else 0.dp
    val height = when {
        audio -> travel + 48.dp
        music -> travel + expandedHeight
        dock -> DockHeight
        else -> 0.dp
    }
    val occupied = if (height == 0.dp) 0.dp else margin + if (useCompactInset) compactHeight else height
}

@Composable
internal fun rememberBottomChrome(dock: Boolean, music: Boolean, audio: Boolean, rail: Boolean, scroll: DockScroll): BottomChromeMetrics {
    val fontScale = LocalDensity.current.fontScale
    val textHeight = (34 * fontScale).dp
    val expandedHeight = if (music) musicM2ExpandedHeight(fontScale) else maxOf(54.dp, textHeight + 16.dp)
    return BottomChromeMetrics(dock, music, audio, rail, expandedHeight,
        if (music) maxOf(48.dp, textHeight + 10.dp) else 48.dp, music && scroll.useCompactInset)
}

internal typealias DockItem = Pair<String, @Composable (Boolean) -> Unit>

internal data class DockNavigation(
    val host: List<DockItem>,
    val music: List<DockItem>,
    val musicIndex: Int,
    val inMusic: Boolean,
) {
    val items get() = if (inMusic) music else host
}

@Composable
internal fun BottomChrome(
    metrics: BottomChromeMetrics,
    scroll: DockScroll,
    navigation: DockNavigation,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reduced = LocalReduceMotion.current
    val progress = key(metrics.dock && metrics.music) {
        animateFloatAsState(if (metrics.dock && scroll.compact) 1f else 0f,
            if (reduced) snap() else spring(dampingRatio = 1f, stiffness = 530f, visibilityThreshold = .001f),
            label = "dockCollapse", finishedListener = { scroll.useCompactInset = scroll.compact && it == 1f })
    }
    val colors = IdjThemeColors
    val threshold = with(LocalDensity.current) { 24.dp.toPx() }
    val expand = if (metrics.dock && scroll.compact) Modifier.semantics {
        customActions = listOf(CustomAccessibilityAction("展开导航") { scroll.expand(); true })
    }.pointerInput(scroll, threshold) {
        var distance = 0f
        detectVerticalDragGestures(onDragStart = { distance = 0f }) { _, delta ->
            distance += delta
            if (distance <= -threshold) scroll.expand()
        }
    } else Modifier
    BoxWithConstraints(modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        .navigationBarsPadding().padding(bottom = metrics.margin), contentAlignment = Alignment.BottomCenter) {
        val maxSlots = maxOf(navigation.host.size, navigation.music.size)
        val margin = if (maxWidth - 38.dp < 48.dp * maxSlots) 8.dp else 14.dp
        val width = if (metrics.rail) 360.dp else minOf(420.dp, maxWidth - margin * 2)
        val barWidth = width.coerceAtLeast(1.dp)
        Box(Modifier.width(barWidth).heightIn(min = metrics.height), contentAlignment = Alignment.BottomStart) {
            if (metrics.dock) {
                Box(Modifier.fillMaxWidth().height(maxOf(DockHeight, metrics.compactHeight)), contentAlignment = Alignment.BottomStart) {
                    Box(Modifier.layout { measurable, constraints ->
                        val amount = ((progress.value - .22f) / .78f).coerceIn(0f, 1f)
                        val edge = metrics.compactHeight.roundToPx()
                        val widthPx = constraints.maxWidth
                        val heightPx = DockHeight.roundToPx()
                        val pill = measurable.measure(Constraints.fixed(
                            widthPx - ((widthPx - edge) * amount).roundToInt(),
                            heightPx + ((edge - heightPx) * amount).roundToInt(),
                        ))
                        layout(widthPx, constraints.maxHeight) { pill.place(0, constraints.maxHeight - pill.height) }
                    }.chromeSurface(colors))
                    DockTabs(navigation, selected, onSelect, barWidth, Modifier.fillMaxWidth().height(DockHeight)
                        .layout { measurable, constraints ->
                            val row = measurable.measure(constraints)
                            layout(row.width, row.height) {
                                if (progress.value < .32f) row.placeWithLayer(0, 0) {
                                    alpha = 1f - (progress.value / .32f).coerceIn(0f, 1f)
                                    if (selected == 0) translationX = -progress.value * 36.dp.toPx()
                                    translationY = progress.value * (if (selected == 0) 28.dp else 12.dp).toPx()
                                }
                            }
                        })
                    Box(Modifier.size(metrics.compactHeight).layout { measurable, constraints ->
                        val home = measurable.measure(constraints)
                        layout(home.width, home.height) {
                            val start = if (selected == 0) 0f else .22f
                            if (progress.value > start) home.placeWithLayer(0, 0) {
                                alpha = ((progress.value - start) / .32f).coerceIn(0f, 1f)
                            }
                        }
                    }.then(expand).clickable(onClickLabel = "首页") { onSelect(0) }
                        .semantics { contentDescription = "首页" }, contentAlignment = Alignment.Center) {
                        MusicDockIcon(MusicGlyph.Home, true)
                    }
                }
            }
            val enter = fadeIn(tween(if (reduced) Motion.REDUCED_FADE else Motion.SHORT))
            val exit = Motion.outgoingFade(Motion.EXPAND_FULL, reduced)
            AnimatedVisibility(metrics.audio, Modifier.padding(bottom = metrics.travel), enter, exit) {
                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                    AudiobookMiniPlayer(Modifier.width(barWidth))
                }
            }
            AnimatedVisibility(metrics.music, Modifier.align(Alignment.BottomEnd), enter, exit) {
                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                    val shift = metrics.compactHeight + BarGap
                    val bar = Modifier.fillMaxWidth().height(metrics.expandedHeight)
                        .offset { IntOffset(0, -(metrics.travel.toPx() * (1f - progress.value)).roundToInt()) }
                        .layout { measurable, constraints ->
                            val amount = progress.value
                            val widthPx = constraints.maxWidth
                            val heightPx = constraints.maxHeight
                            val player = measurable.measure(Constraints.fixed(
                                (widthPx - shift.toPx() * amount).roundToInt().coerceAtLeast(1),
                                (heightPx - (heightPx - metrics.compactHeight.toPx()) * amount).roundToInt(),
                            ))
                            layout(widthPx, heightPx) { player.place(widthPx - player.width, heightPx - player.height) }
                        }.then(expand)
                    MusicMiniPlayerBar(bar, progress, barWidth, shift)
                }
            }
        }
    }
}

@Composable
private fun DockTabs(navigation: DockNavigation, selected: Int, onSelect: (Int) -> Unit, width: Dp, modifier: Modifier) {
    val items = navigation.items
    val slots = ((width - 10.dp) / 48.dp).toInt().coerceAtLeast(2)
    val overflow = !navigation.inMusic && items.size > slots
    val last = slots - 1
    var menu by remember(navigation, slots) { mutableStateOf(false) }
    fun visible(group: List<DockItem>): List<DockItem> {
        if (group.size <= slots) return group
        val more: DockItem = "更多" to { active ->
            Icon(Icons.Filled.MoreHoriz, if (active) group.getOrNull(selected)?.first else null,
                modifier = Modifier.size(18.dp), tint = if (active) IdjThemeColors.accent else IdjThemeColors.secondary)
        }
        return group.take(last) + more
    }
    Box(modifier, contentAlignment = Alignment.BottomEnd) {
        val musicInMenu = navigation.host.size > slots && navigation.musicIndex >= last
        val tabs = navigation.copy(
            host = visible(navigation.host),
            musicIndex = if (musicInMenu) -1 else navigation.musicIndex,
        )
        SwipeableGlassTabBar(selected.coerceAtMost(tabs.items.lastIndex), tabs) { index ->
            if (overflow && index == last) menu = true else onSelect(index)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            for (index in last until items.size) {
                val (label, icon) = items[index]
                DropdownMenuItem(text = { Text(label) }, leadingIcon = { icon(index == selected) }, onClick = {
                    menu = false
                    onSelect(index)
                })
            }
        }
    }
}
