package com.iduanju.jiebudiao.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal fun wallpaperCrop(width: Int, height: Int, viewport: IntSize, focus: Float): IntRect {
    val scale = minOf(width.toFloat() / viewport.width, height.toFloat() / viewport.height)
    val cropWidth = (viewport.width * scale).roundToInt().coerceIn(1, width)
    val cropHeight = (viewport.height * scale).roundToInt().coerceIn(1, height)
    val left = ((width - cropWidth) * focus).roundToInt()
    val top = ((height - cropHeight) * focus).roundToInt()
    return IntRect(left, top, left + cropWidth, top + cropHeight)
}

internal enum class WallRole { Title, Detail, Action, Section }

private val linear = FloatArray(256) { index ->
    val channel = index / 255f
    if (channel <= .04045f) channel / 12.92f else ((channel + .055f) / 1.055f).pow(2.4f)
}

private fun light(pixel: Int) = .2126f * linear[pixel shr 16 and 255] +
    .7152f * linear[pixel shr 8 and 255] + .0722f * linear[pixel and 255]

private fun prefersLightInk(pixels: IntArray, stride: Int, area: IntRect): Boolean {
    var dark = 0
    for (row in area.top until area.bottom) {
        val start = row * stride + area.left
        for (index in start until start + area.width) if (light(pixels[index]) < .18f) dark++
    }
    return dark * 2 >= area.width * area.height
}

private fun blend(base: Int, tint: Int, fraction: Float): Int {
    fun component(shift: Int): Int {
        val start = base shr shift and 255
        return (start + ((tint shr shift and 255) - start) * fraction).roundToInt().coerceIn(0, 255) shl shift
    }
    return (255 shl 24) or component(16) or component(8) or component(0)
}

internal class WallpaperInk(pale: Boolean, skin: SkinDefinition, detailMix: Float = .22f) {
    private val base = skin.branch(pale).base
    private val title = lerp(base.text, if (pale) Color.White else Color.Black, .65f)
    private val detail = lerp(title, base.secondary, detailMix)
    private val action = lerp(title, base.accent, .22f)

    fun color(role: WallRole) = when (role) {
        WallRole.Title, WallRole.Section -> title
        WallRole.Detail -> detail
        WallRole.Action -> action
    }
}

internal class WallpaperLighting(
    pixels: IntArray, width: Int, height: Int, val viewport: IntSize, density: Float,
    skin: SkinDefinition, private val night: Boolean, statusBarHeight: Int,
) {
    private val columns = ceil(viewport.width / (4f * density)).toInt().coerceIn(1, width)
    private val rows = ceil(viewport.height / (4f * density)).toInt().coerceIn(1, height)
    val reflections = IntArray(columns * rows)
    val ink: WallpaperInk
    val pageColors: IdjColors
    val captionEdges: Map<WallRole, Shadow>
    val headerLeft: WallpaperInk
    val headerRight: WallpaperInk
    val lightX: Float
    val colors = skin.branch(night).base.run {
        copy(secondary = lerp(text, secondary, .42f), tertiary = lerp(text, tertiary, .44f),
            accent = lerp(text, accent, .58f), overlayColors = this)
    }
    val dockInk = skin.branch(night).dock.run { lerp(text, secondary, .52f) }

    init {
        val scale = height.toFloat() / viewport.height
        val top = ((statusBarHeight + 12 * density) * scale).roundToInt().coerceIn(0, height - 1)
        val bottom = ((statusBarHeight + 56 * density) * scale).roundToInt().coerceIn(top + 1, height)
        val span = (width * .4f).roundToInt().coerceAtLeast(1)
        fun palette(area: IntRect) = WallpaperInk(prefersLightInk(pixels, width, area), skin)
        headerLeft = palette(IntRect(0, top, span, bottom))
        headerRight = palette(IntRect(width - span, top, width, bottom))
        val bodyStart = minOf(bottom, height - 1) * width
        val dark = WallpaperInk(false, skin, detailMix = .12f)
        val pale = WallpaperInk(true, skin, detailMix = .12f)
        val darkMinimum = (light(dark.color(WallRole.Detail).toArgb()) + .05f) * 4.5f - .05f
        val paleMaximum = (light(pale.color(WallRole.Detail).toArgb()) + .05f) / 4.5f - .05f
        var darkPass = 0
        var palePass = 0
        for (index in bodyStart until width * height) {
            val level = light(pixels[index])
            if (level >= darkMinimum) darkPass++
            if (level <= paleMaximum) palePass++
        }
        val usePale = palePass >= darkPass
        ink = if (usePale) pale else dark
        val page = skin.branch(usePale).base
        pageColors = page.copy(
            text = ink.color(WallRole.Title),
            secondary = ink.color(WallRole.Detail),
            tertiary = lerp(ink.color(WallRole.Detail), page.tertiary, .18f),
            overlayColors = skin.branch(night).base,
        )
        val coverage = maxOf(palePass, darkPass).toFloat() / (width * height - bodyStart)
        captionEdges = if (coverage >= .96f) emptyMap() else {
            val edgeColor = (if (usePale) dark else pale).color(WallRole.Title)
            val opacity = if (usePale) .72f else .69f
            fun edge(radiusDp: Float, strength: Float) = Shadow(
                color = edgeColor.copy(alpha = opacity * strength), offset = Offset.Zero, blurRadius = radiusDp * density,
            )
            val detail = edge(1.15f, 1f)
            mapOf(WallRole.Section to edge(.85f, .38f), WallRole.Title to edge(1f, .7f),
                WallRole.Detail to detail, WallRole.Action to detail)
        }

        val saturation = when (skin.id) { "original" -> .64f; "cinnabar" -> 1.01f; else -> 1.11f }
        var exposure = 0f
        var moment = 0f
        for (row in 0 until rows) for (column in 0 until columns) {
            val index = row * columns + column
            val left = column * width / columns
            val right = (column + 1) * width / columns
            val top = row * height / rows
            val bottom = (row + 1) * height / rows
            var red = 0
            var green = 0
            var blue = 0
            for (line in top until bottom) for (point in left until right) {
                val pixel = pixels[line * width + point]
                red += pixel shr 16 and 255
                green += pixel shr 8 and 255
                blue += pixel and 255
            }
            val count = (right - left) * (bottom - top)
            val average = (255 shl 24) or (red / count shl 16) or (green / count shl 8) or (blue / count)
            val gray = (red / count * 54 + green / count * 183 + blue / count * 19) shr 8
            reflections[index] = blend(gray * 0x010101, average, saturation)
            val energy = light(average)
            exposure += energy
            moment += energy * (column + .5f)
        }
        lightX = if (exposure > 0f) moment / exposure / columns else .5f
    }

    val gridSize get() = IntSize(columns, rows)
    val frostSize = IntSize(maxOf(1, columns / 3), maxOf(1, rows / 3))

    fun lightBarIcons(height: Int, bottom: Boolean): Boolean {
        if (height <= 0) return night
        val count = (height.toFloat() * rows / viewport.height).roundToInt().coerceIn(1, rows)
        val start = if (bottom) rows - count else 0
        return prefersLightInk(reflections, columns, IntRect(0, start, columns, start + count))
    }

    fun frostLayer(): IntArray {
        val surface = colors.surface.toArgb()
        return IntArray(frostSize.width * frostSize.height) { index ->
            val column = index % frostSize.width
            val row = index / frostSize.width
            val left = column * columns / frostSize.width
            val right = (column + 1) * columns / frostSize.width
            val top = row * rows / frostSize.height
            val bottom = (row + 1) * rows / frostSize.height
            var red = 0
            var green = 0
            var blue = 0
            for (line in top until bottom) for (point in left until right) {
                val pixel = reflections[line * columns + point]
                red += pixel shr 16 and 255
                green += pixel shr 8 and 255
                blue += pixel and 255
            }
            val count = (right - left) * (bottom - top)
            val average = (255 shl 24) or (red / count shl 16) or (green / count shl 8) or (blue / count)
            val brightness = sqrt(light(average))
            val strength = if (night) .57f + .33f * brightness * (2f - brightness) else .80f - .34f * brightness
            blend(average, surface, strength)
        }
    }
}
