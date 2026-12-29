package com.iduanju.jiebudiao.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class MusicM2Scrub(val seconds: Double, val cancelled: Boolean) {
    val target: Double? get() = seconds.takeUnless { cancelled }
}

internal fun musicM2ScrubAt(fraction: Float, duration: Double, cancelled: Boolean): MusicM2Scrub {
    val seconds = (fraction.coerceIn(0f, 1f) * duration).roundToInt().toDouble()
    return MusicM2Scrub(if (fraction >= 1f) duration else minOf(seconds, duration), cancelled)
}

internal fun List<MusicLyricLine>.musicM2LineAt(seconds: Double): String? {
    if (firstOrNull()?.timed != true) return null
    val index = binarySearchBy(seconds + .15) { it.time }
    return getOrNull(if (index < 0) -index - 2 else index)?.text
}

@Composable
internal fun MusicM2Readout(player: MusicPlayerController, scrub: State<MusicM2Scrub?>) {
    val preview = scrub.value ?: return
    val live = player.currentTime.toInt().toDouble()
    val target = preview.target ?: live
    val difference = target - live
    Column(Modifier.background(Color(0xEC112432), RoundedCornerShape(18.dp)).padding(horizontal = 17.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(fmtSec(target), color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
            val delta = if (preview.cancelled) "取消" else (if (difference < 0) "−" else "+") + fmtSec(abs(difference))
            Text(delta, color = Color(0xFFC3E2F4), fontSize = 15.sp)
        }
    }
}

internal fun MusicPlayerController.seekableDuration(track: MusicTrack, failed: Boolean): Double = duration.takeIf {
    !isLoading && !failed && signalPath != null && currentTrack?.id == track.id &&
        it.isFinite() && it > 0 && (it > 1 || track.duration > 0)
} ?: 0.0

@Composable
internal fun MusicM2Progress(
    player: MusicPlayerController, track: MusicTrack, failed: Boolean, scrub: MutableState<MusicM2Scrub?>,
    onSeek: () -> Unit,
) {
    val colors = IdjThemeColors
    val request = player.playRequestId
    val duration = player.seekableDuration(track, failed)
    val enabled = duration > 0 && player.showFullPlayer
    fun position() = (scrub.value?.target ?: player.currentTime).coerceIn(0.0, duration)
    val committed by rememberUpdatedState(onSeek)
    fun seek(seconds: Double): Boolean {
        if (!enabled || player.isLoading || !player.showFullPlayer || player.currentTrack?.id != track.id ||
            player.playRequestId != request || player.duration != duration) return false
        player.seekTo(seconds.coerceIn(0.0, duration))
        committed()
        return true
    }
    val input = if (!enabled) Modifier else Modifier.onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        when (event.key) {
            Key.DirectionLeft, Key.DirectionDown -> seek(player.currentTime - 5)
            Key.DirectionRight, Key.DirectionUp -> seek(player.currentTime + 5)
            Key.MoveHome -> seek(0.0)
            Key.MoveEnd -> seek(duration)
            else -> false
        }
    }.focusable().pointerInput(scrub, duration, request) {
        val inset = 6.dp.toPx()
        val cancelDistance = 48.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            fun preview(point: Offset) = musicM2ScrubAt((point.x - inset) / (size.width - 2 * inset),
                duration, point.y < down.position.y - cancelDistance)
            scrub.value = preview(down.position)
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    change.consume()
                    val next = preview(change.position)
                    if (!change.pressed) {
                        next.target?.let(::seek)
                        break
                    }
                    scrub.value = next
                }
            } finally {
                scrub.value = null
            }
        }
    }
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {
        contentDescription = "播放进度"
        if (enabled) {
            val current = position()
            progressBarRangeInfo = ProgressBarRangeInfo(current.toFloat(), 0f..duration.toFloat())
            stateDescription = "${fmtSec(current)} / ${fmtSec(duration)}"
            setProgress { seek(it.toDouble()) }
        } else disabled()
    }.then(input)) {
        Canvas(Modifier.fillMaxWidth().height(29.dp)) {
            val radius = 6.dp.toPx()
            val thickness = 3.dp.toPx()
            val start = Offset(radius, center.y)
            val end = Offset(size.width - radius, center.y)
            val rail = if (colors.dark) Color(0x8C586B78) else Color(0x8CA8B9C4)
            drawLine(rail, start, end, thickness, StrokeCap.Round)
            if (enabled) {
                val thumb = start + (end - start) * (position() / duration).toFloat()
                drawLine(colors.accent, start, thumb, thickness, StrokeCap.Round)
                drawCircle(colors.accent, radius, thumb)
            }
        }
        val elapsed by remember(player) { derivedStateOf { player.currentTime.toInt() } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmtSec(elapsed.toDouble()), fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
            Text(if (duration > 0) fmtSec(duration) else "--:--", fontSize = 12.sp, lineHeight = 17.sp, color = colors.secondary)
        }
    }
}
