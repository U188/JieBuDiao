package com.iduanju.jiebudiao.ui.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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

    object Radii {
        val tag = 6.dp
        val sm = 8.dp
        val cover = sm
        val md = 14.dp
        val lg = 22.dp
        val control = 24.dp
        val pill = 999.dp
    }

    object Icons {
        val regular = 22.dp
        val toolbar = 24.dp
        val arrow = 16.dp
        val target = 48.dp
    }

    object Editorial {
        val maxContent = 1120.dp
        val homePadding = 16.dp
        val columnGap = Spacing.md
        val rowGap = 16.dp
        val minCell = 136.dp
        val glassBlur = 22.dp
        val glassShadow = 16.dp
        val heroShadow = 14.dp
        val shadowOffset = 4.dp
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
