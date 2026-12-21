package com.iduanju.jiebudiao.ui.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

object DesignTokens {
    object Spacing {
        val xs = 4.dp
        val sm = 8.dp
        val md = 12.dp
        val lg = 16.dp
        val xl = 24.dp
        val xxl = 32.dp
        val xxxl = 48.dp
        val huge = 64.dp
    }

    /** Width breakpoints (dp) shared with `shared/ui/design-tokens.json`. */
    object Breakpoints {
        const val MEDIUM = 960
        const val EXPANDED = 1280

        fun gridColumns(widthDp: Float, min: Int = 4): Int =
            min + (if (widthDp >= MEDIUM) 1 else 0) + (if (widthDp >= EXPANDED) 1 else 0)
    }

    /**
     * Type scale transcribed from the Editorial (dark) / Porcelain (light) guides.
     * Serif display/title/heading/list-title, sans body with loose leading, and
     * 11sp uppercase labels tracked 0.16em (Compose has no text-transform, so
     * label callers uppercase their text). Consumed by `IdjTheme`'s Typography.
     */
    object Type {
        val display = 40.sp
        val displayLineHeight = 48.sp
        val displayTracking = (-0.02).em
        val title = 28.sp
        val titleLineHeight = 36.sp
        val titleTracking = (-0.01).em
        val heading = 19.sp
        val headingLineHeight = 26.sp
        val headingTracking = (-0.01).em
        val listTitle = 18.sp
        val listTitleLineHeight = 24.sp
        val listTitleTracking = (-0.01).em
        val body = 16.sp
        val bodyLineHeight = 26.sp
        val bodyMedium = 15.sp
        val bodyMediumLineHeight = 24.sp
        val bodySmall = 13.sp
        val bodySmallLineHeight = 20.sp
        val label = 11.sp
        val labelLineHeight = 14.sp
        val labelTracking = 0.16.em
        val labelSmall = 10.sp
        val rating = 19.sp
        val ratingLineHeight = 24.sp
    }

    object Radii {
        val sm = 8.dp
        val md = 14.dp
        val lg = 22.dp
        val pill = 999.dp

        /**
         * Per-theme corner set, dual-track and actually consumed via
         * IdjColors.radiusCard/radiusThumb/cardElevation: Editorial (dark)
         * small 3dp card/thumb/control radii with 0dp card elevation (no
         * shadow); Porcelain (light) 24dp card/sheet radius (workbench
         * `--radius: 24px`) with 16dp card elevation: the CSS soft shadow
         * `0 20px 44px -22px rgba(72,48,34,.18~.2)` has no direct Compose
         * equivalent (no spread/blur knobs on Modifier.shadow), so 16dp
         * elevation is the conversion whose downward offset and diffuse
         * ambient blur come closest to offsetY 20 / blur 44 while the
         * negative spread keeps it from reading as a uniform grey halo;
         * the warm-brown colour at alpha 0.18 lives in Theme.shadowSoft
         * (0x2E483022) and is passed as ambient/spot colour by callers.
         */
        data class RadiusSet(
            val card: Dp,
            val thumb: Dp,
            val sheet: Dp,
            val control: Dp,
            val chip: Dp,
            val cardElevation: Dp,
        )

        val editorial = RadiusSet(
            card = 3.dp, thumb = 3.dp, sheet = 14.dp,
            control = 3.dp, chip = pill, cardElevation = 0.dp,
        )
        val porcelain = RadiusSet(
            card = 24.dp, thumb = 18.dp, sheet = 24.dp,
            control = 18.dp, chip = pill, cardElevation = 16.dp,
        )

        fun forDark(dark: Boolean): RadiusSet = if (dark) editorial else porcelain
    }

    object Motion {
        const val PRESS_MS = 160
        const val SELECTION_MS = 320
        const val PANEL_MS = 420
        const val HERO_EXPAND_MS = 520
        const val STATE_MS = 220
        const val REDUCED_MS = 150

        val pressMotion = SemanticMotion("pressMotion", PRESS_MS, 140..180)
        val selectionMotion = SemanticMotion("selectionMotion", SELECTION_MS, 280..360)
        val panelMotion = SemanticMotion("panelMotion", PANEL_MS, 380..450)
        val heroExpandMotion = SemanticMotion("heroExpandMotion", HERO_EXPAND_MS, 480..560)
        val stateMotion = SemanticMotion("stateMotion", STATE_MS, 150..360)
        val reducedMotion = SemanticMotion("reducedMotion", REDUCED_MS, 150..150)
    }

    data class SemanticMotion(
        val name: String,
        val durationMillis: Int,
        val durationRange: IntRange,
    )
}

enum class MediaPresentationMode { compact, focused, immersive }

enum class MediaPlaybackStatus { playing, paused, loading, error, noSource }

data class MediaState(
    val mediaId: String? = null,
    val mediaKind: String? = null,
    val presentationMode: MediaPresentationMode = MediaPresentationMode.compact,
    val playbackStatus: MediaPlaybackStatus = MediaPlaybackStatus.noSource,
    val positionMillis: Long = 0L,
    val durationMillis: Long? = null,
    val episodeIndex: Int? = null,
    val quality: String? = null,
    val error: String? = null,
)
