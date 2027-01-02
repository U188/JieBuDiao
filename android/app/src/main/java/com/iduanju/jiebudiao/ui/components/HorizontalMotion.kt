package com.iduanju.jiebudiao.ui.components

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Stable
internal class HorizontalMotion(initial: Float) {
    var value by mutableFloatStateOf(initial)
        private set
    var destination = initial
        private set
    private var settling: Job? = null

    fun stop() {
        settling?.cancel()
        settling = null
    }

    fun dragTo(position: Float) {
        value = position
    }

    fun settle(scope: CoroutineScope, target: Float, spec: AnimationSpec<Float>?) {
        stop()
        destination = target
        if (value == target) return
        if (spec == null) {
            value = target
            return
        }
        settling = scope.launch {
            animate(value, target, animationSpec = spec) { position, _ -> value = position }
        }
    }
}

@Composable
internal fun Modifier.horizontalMotion(
    motion: HorizontalMotion,
    enabled: Boolean = true,
    onDelta: (Float) -> Unit,
    onRelease: (Float?) -> Unit,
): Modifier {
    if (!enabled) return this
    val move by rememberUpdatedState(onDelta)
    val release by rememberUpdatedState(onRelease)
    return pointerInput(motion) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            motion.stop()
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                change.consume()
                move(over)
            }
            if (start == null) {
                if (motion.value != motion.destination) release(null)
                return@awaitEachGesture
            }
            tracker.addPointerInputChange(start)
            val completed = horizontalDrag(start.id) { change ->
                tracker.addPointerInputChange(change)
                move(change.positionChange().x)
                change.consume()
            }
            release(if (completed) tracker.calculateVelocity().x else null)
        }
    }
}
