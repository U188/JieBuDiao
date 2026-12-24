package com.iduanju.jiebudiao.ui.sports

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.Motion

@Composable
internal fun Modifier.sportsPressFeedback(
    interactionSource: MutableInteractionSource,
    onClick: (() -> Unit)?,
    enabled: Boolean = true,
    role: Role = Role.Button,
): Modifier {
    val reduceMotion = LocalReduceMotion.current
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !reduceMotion) 0.985f else 1f,
        animationSpec = tween(
            durationMillis = if (reduceMotion) 0 else Motion.QUICK,
            easing = Motion.ContinuityEase,
        ),
        label = "sportsCardPress",
    )
    val scaled = this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
    if (onClick == null) return scaled
    return scaled.clickable(
        interactionSource = interactionSource,
        indication = LocalIndication.current,
        enabled = enabled,
        role = role,
        onClick = onClick,
    )
}

@Composable
internal fun sportsSelectionColor(
    target: Color,
    label: String = "sportsSelectionColor",
): Color {
    val reduceMotion = LocalReduceMotion.current
    val color by animateColorAsState(
        targetValue = target,
        animationSpec = tween(
            durationMillis = if (reduceMotion) Motion.REDUCED_FADE else Motion.LONG - 40,
            easing = Motion.ContinuityEase,
        ),
        label = label,
    )
    return color
}

/**
 * Alpha-only transition keyed by a user-selected section, never by refreshed payload instances.
 * Initial composition is already opaque (1f) so cold opens, previews and data refreshes never replay
 * an entrance or blank out content; only an actual key change cross-fades 240ms (150ms in Reduce Motion).
 */
@Composable
internal fun rememberSportsSectionAlpha(key: Any?): Float {
    val reduceMotion = LocalReduceMotion.current
    val alpha = remember { Animatable(1f) }
    var previousKey by remember { mutableStateOf(key) }
    LaunchedEffect(key, reduceMotion) {
        if (previousKey != key) {
            previousKey = key
            alpha.snapTo(0f)
            alpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (reduceMotion) Motion.REDUCED_FADE else Motion.MEDIUM,
                    easing = Motion.ContinuityEase,
                ),
            )
        }
    }
    return alpha.value
}
