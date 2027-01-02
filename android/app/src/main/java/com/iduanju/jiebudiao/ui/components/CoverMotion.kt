package com.iduanju.jiebudiao.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val CoverEase = CubicBezierEasing(.22f, .76f, .23f, 1f)

internal class CoverMotion(
    initial: Int, private val count: Int, private val easing: Easing = CoverEase, private val durationMs: Int = 280,
) {
    var weights by mutableStateOf(FloatArray(count) { if (it == initial) 1f else 0f })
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
        val next = (position - delta).coerceIn(-left.toFloat(), (count - 1 - right + span).toFloat())
        if (next == position) return
        position = next
        weights = when {
            position <= 0f -> adjacent(left + position)
            position >= span -> adjacent(right + (position - span))
            position < origin -> blend(start, left, (origin - position) / origin)
            else -> blend(start, right, (position - origin) / (1f - origin))
        }
    }

    private fun adjacent(index: Float) = FloatArray(count) { (1f - abs(index - it)).coerceAtLeast(0f) }

    private fun blend(from: FloatArray, target: Int, progress: Float) = FloatArray(count) {
        from[it] * (1f - progress) + if (it == target) progress else 0f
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
            weights = FloatArray(count) { if (it == target) 1f else 0f }
            return
        }
        settling = scope.launch {
            animate(0f, 1f, animationSpec = tween(durationMs, easing = easing)) { progress, _ ->
                if (progress > 0f) weights = blend(from, target, progress)
            }
        }
    }
}

internal class CoverWindow(private val inset: Float, private val vertical: Float, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Rounded(
        RoundRect(inset, vertical, size.width - inset, size.height - vertical, CornerRadius(radius)),
    )
}
