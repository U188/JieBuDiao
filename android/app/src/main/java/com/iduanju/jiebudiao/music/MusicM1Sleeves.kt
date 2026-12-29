package com.iduanju.jiebudiao.music

import android.os.SystemClock
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val sleeveEase = CubicBezierEasing(.22f, .76f, .23f, 1f)
private val spineShade = Brush.linearGradient(listOf(Color(0x660F2032), Color(0x99081629)))

private class SleeveMotion(initial: Int) {
    var weights by mutableStateOf(adjacent(initial.toFloat()))
        private set
    private var settling: Job? = null
    private var start = weights
    private var left = initial
    private var right = initial
    private val span get() = if (left == right) 0 else 1
    private var origin = 0f
    private var position = 0f

    fun beginDrag() {
        settling?.cancel()
        start = weights
        val main = start.indices.maxBy { start[it] }
        val other = if (start[main] == 1f) main else start.indices.maxBy { if (it == main) -1f else start[it] }
        left = minOf(main, other)
        right = maxOf(main, other)
        origin = if (left == right) 0f else start[right] / (start[left] + start[right])
        position = origin
    }

    fun dragBy(delta: Float) {
        val next = (position - delta).coerceIn(-left.toFloat(), (weights.lastIndex - right + span).toFloat())
        if (next == position) return
        position = next
        weights = when {
            next <= 0f -> adjacent(left + next)
            next >= span -> adjacent(right + (next - span))
            next < origin -> blend(start, left, (origin - next) / origin)
            else -> blend(start, right, (next - origin) / (1f - origin))
        }
    }

    fun destination(velocity: Float): Int {
        val offset = (position - (velocity * .06f).coerceIn(-.45f, .45f)).roundToInt()
        return (if (offset <= 0) left + offset else right + offset - span).coerceIn(weights.indices)
    }

    fun settle(target: Int, reduced: Boolean, scope: CoroutineScope) {
        settling?.cancel()
        val from = weights
        if (from[target] == 1f) return
        if (reduced) {
            weights = adjacent(target.toFloat())
            return
        }
        settling = scope.launch {
            animate(0f, 1f, animationSpec = tween(280, easing = sleeveEase)) { progress, _ ->
                weights = blend(from, target, progress)
            }
        }
    }

    private fun adjacent(center: Float) = FloatArray(3) { (1f - abs(center - it)).coerceAtLeast(0f) }

    private fun blend(from: FloatArray, target: Int, fraction: Float) = FloatArray(3) {
        from[it] * (1f - fraction) + if (it == target) fraction else 0f
    }
}

private class SleeveWindow(private val inset: Float, private val vertical: Float, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Rounded(
        RoundRect(inset, vertical, size.width - inset, size.height - vertical, CornerRadius(radius)),
    )
}

@Composable
internal fun MusicM1Sleeves(
    group: List<MusicPlaylist>, width: Dp, selected: Int, onExpand: (Int) -> Unit, onOpen: () -> Unit,
) {
    val side = width * .48f
    val step = with(LocalDensity.current) { maxOf(66.dp, width * .28f).toPx() }
    val reduced = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val motion = remember(group.map { it.id }) { SleeveMotion(selected) }
    val expand by rememberUpdatedState(onExpand)
    fun select(slot: Int) {
        motion.settle(slot, reduced, scope)
        expand(slot)
    }
    Box(Modifier.fillMaxWidth().height(side).pointerInput(motion, step, selected, reduced) {
        val tracker = VelocityTracker()
        var lastMove = 0L
        detectHorizontalDragGestures(
            onDragStart = {
                tracker.resetTracking()
                lastMove = 0L
                motion.beginDrag()
            },
            onDragCancel = { motion.settle(selected, reduced, scope) },
            onDragEnd = {
                val speed = if (SystemClock.uptimeMillis() - lastMove > 80L) 0f else tracker.calculateVelocity().x / step
                select(motion.destination(speed))
            },
        ) { change, delta ->
            change.consume()
            if (lastMove == 0L) tracker.addPosition(change.previousUptimeMillis, change.previousPosition)
            lastMove = change.uptimeMillis
            tracker.addPosition(lastMove, change.position)
            motion.dragBy(delta / step)
        }
    }, contentAlignment = Alignment.CenterStart) {
        group.forEachIndexed { slot, item ->
            val active = selected == slot
            val action = if (active) "查看" else "展开"
            val count = item.displayTrackCount
            val sizeLabel = if (count > 0) "，$count 首" else ""
            Box(Modifier.size(side).graphicsLayer {
                val weights = motion.weights
                val exposure = weights[slot]
                var prior = 0f
                var distance = 0f
                for (other in weights.indices) {
                    if (other < slot) prior += weights[other]
                    distance += abs(slot - other) * weights[other]
                }
                val inset = size.width * .25f * (1f - exposure)
                val vertical = size.height * (.035f * (1f - exposure) + .03f * distance)
                translationX = width.toPx() * (.26f * slot + .24f * prior) - inset
                translationY = (2.dp - 7.dp * exposure).toPx()
                shape = SleeveWindow(inset, vertical, (10.dp + 4.dp * exposure).toPx())
                shadowElevation = (3.dp + 7.dp * exposure).toPx()
                spotShadowColor = Color(0xFF1D3D54)
                ambientShadowColor = spotShadowColor
                clip = true
            }.semantics { contentDescription = "${action}歌单：${item.name}$sizeLabel" }
                .selectable(active, remember { MutableInteractionSource() }, null, role = Role.Button) {
                    if (active) onOpen() else select(slot)
                }) {
                SpreadArtwork(item.displayCoverURL, Modifier.matchParentSize())
                SleeveSpine(item.name, side, Modifier.matchParentSize().graphicsLayer { alpha = 1f - motion.weights[slot] })
                if (count > 0) Text("$count 首", Modifier.align(Alignment.BottomCenter).padding(bottom = 9.dp)
                    .graphicsLayer { alpha = motion.weights[slot] }.clearAndSetSemantics {}
                    .background(Color(0xCC10202D), CircleShape).padding(horizontal = 9.dp, vertical = 3.dp),
                    color = Color.White, style = IdjType.meta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SleeveSpine(name: String, side: Dp, modifier: Modifier) {
    val line = 19.sp
    val limit = with(LocalDensity.current) { (side * .70f / line.toDp()).toInt().coerceAtLeast(1) }
    val title = remember(name, limit) {
        val count = name.codePointCount(0, name.length)
        (0 until minOf(limit, count)).joinToString("\n") { position ->
            if (position == limit - 1 && count > limit) "…"
            else String(Character.toChars(name.codePointAt(name.offsetByCodePoints(0, position))))
        }
    }
    Box(modifier.background(spineShade), contentAlignment = Alignment.Center) {
        Text(title, Modifier.clearAndSetSemantics {}, color = Color.White, textAlign = TextAlign.Center,
            style = IdjType.category.copy(fontSize = 15.sp, lineHeight = line, fontWeight = FontWeight.SemiBold,
                shadow = Shadow(Color.Black.copy(.6f), blurRadius = 5f)))
    }
}
