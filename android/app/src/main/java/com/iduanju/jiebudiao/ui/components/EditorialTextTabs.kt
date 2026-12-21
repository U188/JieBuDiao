package com.iduanju.jiebudiao.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.theme.IdjSerifFamily
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Editorial text tabs: Source Han Serif (IdjSerifFamily, weight 400 only)
 * labels on the caller's paper surface, no capsule fill. The selected
 * label turns full-strength ink/ivory — never bold, selection reads from
 * the ink strength plus the dot (gold is reserved for the masthead wave
 * + heat figures, 1-2 voices per screen) — and a small ink dot
 * springs (damping 1, per host motion rule) along the baseline to sit under
 * it; label colour cross-fades on the same selection timing. The strip
 * scrolls horizontally and keeps the selected tab scrolled into view.
 * [selectedIndex] may be -1 for "nothing selected": no gold label, no
 * dot, and every tab (including the first) stays tappable.
 *
 * The paper background and the bottom hairline belong to the caller's sticky
 * bar — this component draws neither, so it can sit inside any of the three
 * category strips without doubling the rule.
 *
 * [trailingArrow] pins a › affordance at the right end, outside the scrolling
 * row so it never scrolls away. It is always resident when enabled — slot
 * and chevron alike, from the first frame and whether or not the row
 * overflows — so an overflow-state change never shifts the row by the
 * slot's 36dp (always-on is this round's explicit requirement, replacing
 * the earlier "only while overflowing / no fake entry" rule). While the
 * row overflows, tapping it scrolls forward by one screen (80% of the
 * viewport); at the end it scrolls back to the start, and the chevron
 * flips to say so. When everything fits, the chevron stays pointing right
 * and carries no tap target or button semantics, so it never reads as a
 * fake entry.
 */
@Composable
fun EditorialTextTabs(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    trailingArrow: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp),
) {
    if (items.isEmpty()) return
    val c = IdjThemeColors
    val haptics = rememberHaptics()
    val reduceMotion = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    // -1 (or any out-of-range index) means "nothing selected yet" — tree
    // sub-rows pass -1 while their selectable parent self-loads. It must
    // NOT be coerced onto item 0: that would gold-highlight the first
    // child, report it selected to accessibility, and swallow its tap
    // (clickable below ignores the already-selected tab), making the
    // first sub-category unreachable until another one is picked.
    val selected = if (selectedIndex in items.indices) selectedIndex else -1

    val scrollState = rememberScrollState()
    // Item centre x (px, in unscrolled row coordinates) for the sliding dot
    // and for scrolling the selection into view.
    val itemCenters = remember { mutableStateMapOf<Int, Float>() }
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var contentWidthPx by remember { mutableIntStateOf(0) }
    val overflows by remember {
        derivedStateOf { viewportWidthPx > 0 && contentWidthPx > viewportWidthPx }
    }
    val atEnd by remember {
        derivedStateOf { scrollState.maxValue > 0 && scrollState.value >= scrollState.maxValue - 1 }
    }

    // Sliding dot: first placement snaps, later selection changes spring.
    val dotCenter = remember { Animatable(Float.NaN) }
    LaunchedEffect(selected, itemCenters[selected], reduceMotion) {
        if (selected < 0) return@LaunchedEffect // no selection: no dot
        val target = itemCenters[selected] ?: return@LaunchedEffect
        when {
            dotCenter.value.isNaN() || reduceMotion -> dotCenter.snapTo(target)
            dotCenter.value != target -> dotCenter.animateTo(
                target,
                spring(dampingRatio = 1f, stiffness = 350f),
            )
        }
    }

    // Keep the selected tab visible when selection changes from outside
    // (channel switch, restore) as well as from a tap near the edge.
    LaunchedEffect(selected) {
        if (selected < 0) return@LaunchedEffect // nothing to keep in view
        withFrameNanos { }
        val center = itemCenters[selected] ?: return@LaunchedEffect
        if (viewportWidthPx == 0) return@LaunchedEffect
        val visibleStart = scrollState.value.toFloat()
        val visibleEnd = visibleStart + viewportWidthPx
        if (center < visibleStart || center > visibleEnd) {
            val target = (center - viewportWidthPx / 2f)
                .roundToInt()
                .coerceIn(0, scrollState.maxValue)
            if (reduceMotion) scrollState.scrollTo(target)
            else scrollState.animateScrollTo(
                target,
                tween(Motion.CAPSULE, easing = Motion.ContinuityEase),
            )
        }
    }

    // 40dp strip (was 48dp): the 8dp returned to the home height budget
    // compensates the taller hero; the label grows 16 -> 17sp inside it,
    // ink selected + sliding dot + caller hairline unchanged.
    Row(modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .onSizeChanged { viewportWidthPx = it.width }
                .horizontalScroll(scrollState),
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .onSizeChanged { contentWidthPx = it.width },
            ) {
                Row(
                    Modifier.fillMaxHeight().padding(contentPadding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items.forEachIndexed { index, label ->
                        val isSelected = index == selected
                        val source = remember { MutableInteractionSource() }
                        val labelColor by animateColorAsState(
                            targetValue = if (isSelected) c.text else c.text.copy(alpha = 0.62f),
                            animationSpec = tween(
                                if (reduceMotion) Motion.REDUCED_FADE
                                else DesignTokens.Motion.SELECTION_MS,
                                easing = Motion.ContinuityEase,
                            ),
                            label = "editorialTabColor",
                        )
                        Column(
                            Modifier
                                .fillMaxHeight()
                                .onPlaced { coords ->
                                    val center = coords.positionInParent().x + coords.size.width / 2f
                                    if (itemCenters[index] != center) itemCenters[index] = center
                                }
                                .pressScale(source)
                                .semantics { this.selected = isSelected }
                                .clickable(source, null, role = Role.Tab) {
                                    if (!isSelected) {
                                        haptics.select()
                                        onSelect(index)
                                    }
                                }
                                .padding(horizontal = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = label,
                                color = labelColor,
                                fontFamily = IdjSerifFamily,
                                fontSize = 17.sp,
                                lineHeight = 22.sp,
                                fontWeight = FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            // Reserved dot lane so every label shares a baseline;
                            // the visible dot is the sliding overlay below.
                            Spacer(Modifier.size(5.dp))
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }

                // Hidden while unselected (-1), even if a previous
                // selection left dotCenter parked under some tab.
                if (selected >= 0 && !dotCenter.value.isNaN()) {
                    val dotSize = 5.dp
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .offset {
                                IntOffset(
                                    x = (dotCenter.value - with(density) { dotSize.toPx() } / 2f)
                                        .roundToInt(),
                                    y = -with(density) { 4.dp.roundToPx() },
                                )
                            }
                            .size(dotSize)
                            .clip(CircleShape)
                            .background(c.text),
                    )
                }
            }
        }

        // Always resident when enabled (see KDoc): the 36dp slot and the
        // chevron exist from the first frame — before overflow is even
        // measured — and stay when everything fits, so the row never
        // jumps by the slot width as overflow comes and goes. Only the
        // tap target, its semantics and the end-of-row flip are gated on
        // actual overflow; without it the chevron is inert decoration.
        if (trailingArrow) {
            val flip by animateFloatAsState(
                targetValue = if (overflows && atEnd) -1f else 1f,
                animationSpec = if (reduceMotion) tween(Motion.REDUCED_FADE)
                else spring(dampingRatio = 1f, stiffness = 350f),
                label = "editorialTabArrowFlip",
            )
            Box(
                Modifier
                    .width(36.dp)
                    .fillMaxHeight()
                    .then(
                        if (overflows) Modifier
                            .semantics {
                                contentDescription = if (atEnd) "回到分类开头" else "滚动查看更多分类"
                            }
                            .clickable(role = Role.Button) {
                                haptics.tick()
                                scope.launch {
                                    val target = if (atEnd) 0 else minOf(
                                        scrollState.maxValue,
                                        scrollState.value + (viewportWidthPx * 0.8f).roundToInt(),
                                    )
                                    if (reduceMotion) scrollState.scrollTo(target)
                                    else scrollState.animateScrollTo(
                                        target,
                                        tween(Motion.CAPSULE, easing = Motion.ContinuityEase),
                                    )
                                }
                            }
                        else Modifier
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = c.text.copy(alpha = 0.62f),
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { scaleX = flip },
                )
            }
        }
    }
}
