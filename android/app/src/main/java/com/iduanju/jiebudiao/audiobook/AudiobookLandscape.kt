package com.iduanju.jiebudiao.audiobook

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

internal data class LandscapeTone(val deep: Color, val ridge: Color, val haze: Color, val sun: Color)

internal val landscapeTones = listOf(
    LandscapeTone(Color(0xFF113F47), Color(0xFF30736E), Color(0xFFA6CCC1), Color(0xFFFFDC98)),
    LandscapeTone(Color(0xFF153B65), Color(0xFF3F739B), Color(0xFFB3DDF3), Color(0xFFFFE6B4)),
    LandscapeTone(Color(0xFF493045), Color(0xFF975258), Color(0xFFFFB694), Color(0xFFFFEBAC)),
)

@Composable
internal fun DiscoveryLandscape(tone: LandscapeTone, modifier: Modifier) {
    val dark = IdjThemeColors.dark
    Spacer(modifier.drawWithCache {
        val (deep, ridge, haze, sun) = tone
        val horizon = 123f
        val panorama = Size(400f, 280f)
        val sunset = Offset(291f, 69f)
        val sky = Brush.verticalGradient(0f to ridge, .55f to haze, 1f to Color(0xFFFFEED0), endY = horizon)
        val glow = Brush.radialGradient(listOf(sun, sun.copy(alpha = 0f)), sunset, 105f)
        val lake = Brush.verticalGradient(0f to haze, .55f to ridge, 1f to deep, startY = horizon, endY = 209f)
        val shade = Brush.verticalGradient(.4f to Color.Transparent, .72f to deep)
        val backdrop = Brush.horizontalGradient(.3f to Color.Transparent, .42f to deep.copy(alpha = .9f), .55f to deep)
        fun path(data: String) = PathParser().parsePathString(data).toPath()
        val clouds = path("M137 35q93 11 121 9l-47 3 64 4-112-3Zm111 42 56-5 33 2-47 1 65 5-59-2Zm59-49 85-16v9Z")
        val distant = path("M0 31 112 48l31-16 38 29 12-3 32 23 13-6 11 4 6-3 39 18 44-17 8 3 25-16 29-9v78H0Z")
        val hills = path("m0 75 91-25 50 22 34-9 23 17 8-1 30 22 24-7 12 6 12-1 16 8 53-26 16 3 31-14v65H0Z")
        val slopes = path("M0 74q124-43 207 23l24 8 16 12 21 5-34 5L0 123Zm400 2-36 14-21 14-18 3-38 16 113 1Z")
        val shore = path("M0 99 157 79l30 15 15 17 13 2 26 14-31 5L0 131Zm400-9-58 27-14 1-26 9 98 5Z")
        val reflection = path("m245 124 95-1-45 3 20 1-32 2 26 2-46 1 21-3-6-2Zm26 10h39l-26 3 13 1-27 2 12-4Zm-9 11 31-2-12 4Z")
        val ripples = path("M204 132h46m-18 5h32m37-4h53m-132 12h18m45 7h33m-16-12h14m-55 0h3m-52 19h39m7-1h22m-51 9h76m-6-4h24")
        val foreground = path("M0 104q125 10 184 31l64 12-75 9 70 12 99-13-30-5 44-8-42-1 66-17 20-15v171H0Z")
        val birds = path("M210 45q7-4 13 1 2-9 13-10-11 3-12 14-7-7-14-5Zm26-17q6-1 9 2 2-6 9-6-7 2-8 9-5-5-10-5Zm11 25q5-3 9 1 3-6 10-5-8 1-10 8-3-6-9-4Z")
        val pines = path("M325 146l4-10 4 10 5-16 6 14 5-12 6 12 5-23 8 16 5-23 7 19 5-36 9 31 6-30v57Z")
        val boat = path("M249 136l28-1-5 4h-19Z")
        val rower = path("M259 135q1-9 5-4l2 4m-2-2 10 8")
        onDrawBehind {
            drawRect(deep)
            withTransform({
                translate(left = -size.width * .138f)
                scale(size.width * .69f / panorama.width, size.height / panorama.height, Offset.Zero)
            }) {
                drawRect(sky, size = panorama)
                drawRect(glow, size = panorama)
                drawCircle(Color(0xFFFFF3C9), 28f, sunset)
                drawPath(clouds, Color(0xFFFFFAF0), .62f)
                drawPath(distant, ridge, .36f)
                drawPath(hills, ridge, .55f)
                drawPath(slopes, ridge)
                drawPath(shore, deep, .79f)
                drawRect(lake, Offset(0f, horizon), Size(400f, 157f))
                drawPath(reflection, sun, .9f)
                drawPath(ripples, Color(0xFFFFF2D5), .6f, style = Stroke(1f))
                drawPath(foreground, deep)
                drawPath(pines, deep)
                drawPath(birds, deep)
                drawPath(boat, Color(0xFFAF4429))
                drawCircle(Color(0xFF19303B), 1.8f, Offset(262f, 129f))
                drawPath(rower, Color(0xFF19303B), style = Stroke(1.5f))
                if (dark) drawRect(Color(0x2E061521), size = panorama)
            }
            drawRect(shade)
            drawRect(backdrop)
        }
    })
}
