package com.iduanju.jiebudiao.ui.home

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

internal data class OrbitSlot(val x: Float, val y: Float)

internal data class ChannelOrbitLayout(
    val rings: List<List<OrbitSlot>>,
    val pillWidth: Float,
    val pillHeight: Float,
    val compact: Boolean,
    val contentHeight: Float,
)

internal fun channelOrbitLayout(
    count: Int,
    width: Float,
    height: Float,
    labelWidth: Float,
    lineHeight: Float,
): ChannelOrbitLayout {
    val sizes = when {
        count <= 6 -> listOf(count)
        count <= 12 || width < 294f -> {
            val inner = (count * .4f).roundToInt()
            listOf(inner, count - inner)
        }
        else -> {
            val inner = (count * .22f).roundToInt()
            val middle = (count / 3f).roundToInt()
            listOf(inner, middle, count - inner - middle)
        }
    }
    val wanted = (labelWidth + 48f).coerceIn(84f, 116f)
    val capacity = (width - 24f - 8f * sizes.lastIndex) / sizes.size
    val compact = wanted > capacity || width < 350f || height < 420f
    val pillWidth = minOf(if (compact) (labelWidth * 14 / 15 + 42f).coerceIn(84f, 116f) else wanted, capacity.coerceAtLeast(84f), (width - 16f).coerceAtLeast(1f))
    val pillHeight = maxOf(if (compact) 40f else 44f, lineHeight + 14f)
    val left = pillWidth / 2 + minOf(13f, (width - pillWidth) / 2)
    val radius = (width - 2 * left).coerceAtLeast(0f)
    val pitch = maxOf(pillWidth + 8f, radius * if (sizes.size == 3) .38f else .52f)
    val top = 72f + pillHeight / 2
    val bottom = pillHeight / 2 + 10f
    val rings = mutableListOf<List<OrbitSlot>>()
    for ((layer, size) in sizes.withIndex()) {
        val reach = if (sizes.size == 1) minOf(radius, 54f + count * 32f)
            else (radius - pitch * (sizes.lastIndex - layer)).coerceAtLeast(0f)
        val start = top + when (sizes.size) {
            2 -> 5f + layer * 18f
            3 -> if (layer == 1) 32f else 0f
            else -> 0f
        }
        val step = if (sizes.size == 3 && layer == 2) 76f else 64f
        val reserved = (sizes.lastIndex - layer) * (pillHeight + 9f)
        val span = minOf(step * (size - 1), height - start - bottom - reserved).coerceAtLeast(0f)
        val inner = rings.lastOrNull().orEmpty()
        val points = ArrayList<OrbitSlot>(size)
        var innerIndex = 0
        for (index in 0 until size) {
            val fraction = index.toFloat() / (size - 1).coerceAtLeast(1)
            val centerX = left + reach * cos(fraction * PI / 2).toFloat()
            var centerY = start + span * fraction * (1.36f - .36f * fraction)
            while (innerIndex < inner.size && inner[innerIndex].x > centerX - pillWidth - 8f) innerIndex++
            val below = maxOf(points.lastOrNull()?.y ?: 0f, inner.getOrNull(innerIndex - 1)?.y ?: 0f)
            centerY = maxOf(centerY, below + pillHeight + 8f)
            points += OrbitSlot(centerX, centerY)
        }
        rings += points
    }
    val end = rings.lastOrNull()?.lastOrNull()?.y ?: 0f
    return ChannelOrbitLayout(rings, pillWidth, pillHeight, compact, maxOf(height, end + bottom))
}
