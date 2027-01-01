package com.iduanju.jiebudiao.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Observes a stationary long press without taking over taps or horizontal drags. */
internal fun Modifier.onLongPressHold(key: Any, onHeldChange: (Boolean) -> Unit): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val slop = viewConfiguration.touchSlop
        val cancelled = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Final).changes.singleOrNull() ?: break
                if (change.id != down.id || !change.pressed || (change.position - down.position).getDistance() > slop) break
                if (change.isConsumed && change.previousPressed) break
            }
            true
        }
        if (cancelled == true) return@awaitEachGesture

        var held = true
        onHeldChange(true)
        try {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    change.consume()
                    break
                }
                if (held && (event.changes.size > 1 || (change.position - down.position).getDistance() > slop)) {
                    held = false
                    onHeldChange(false)
                }
                val finalEvent = awaitPointerEvent(PointerEventPass.Final)
                if (finalEvent.changes.any { it.id == down.id && it.isConsumed }) break
            }
        } finally {
            if (held) onHeldChange(false)
        }
    }
}
