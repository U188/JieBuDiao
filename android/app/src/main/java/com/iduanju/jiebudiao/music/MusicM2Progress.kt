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

internal data class AudioScrub(val seconds: Double, val cancelled: Boolean) {
    val target: Double? get() = seconds.takeUnless { cancelled }
}

internal fun List<MusicLyricLine>.musicM2LineAt(seconds: Double): String? {
    if (firstOrNull()?.timed != true) return null
    val index = binarySearchBy(seconds + .15) { it.time }
    return getOrNull(if (index < 0) -index - 2 else index)?.text
}

@Composable
internal fun AudioScrubReadout(scrub: State<AudioScrub?>, format: (Double) -> String = ::fmtSec, elapsed: () -> Double) {
    val preview = scrub.value ?: return
    val live = elapsed().toInt().toDouble()
    val target = preview.target ?: live
    val difference = target - live
    Column(Modifier.background(Color(0xEC112432), RoundedCornerShape(18.dp)).padding(horizontal = 17.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(format(target), color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
            val delta = if (preview.cancelled) "取消" else (if (difference < 0) "−" else "+") + format(abs(difference))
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
    player: MusicPlayerController, track: MusicTrack, failed: Boolean, scrub: MutableState<AudioScrub?>,
    modifier: Modifier = Modifier, mini: Boolean = false, onSeek: () -> Unit = {},
) {
    val request = player.playRequestId
    val duration = player.seekableDuration(track, failed)
    val fullPlayer = !mini
    AudioScrubber({ player.currentTime }, duration, scrub, modifier, enabled = player.showFullPlayer == fullPlayer, inline = mini) { seconds ->
        if (player.isLoading || player.showFullPlayer != fullPlayer || player.currentTrack?.id != track.id ||
            player.playRequestId != request || player.duration != duration) return@AudioScrubber false
        player.seekTo(seconds)
        onSeek()
        true
    }
}

@Composable
internal fun AudioScrubber(
    elapsed: () -> Double, duration: Double, scrub: MutableState<AudioScrub?>, modifier: Modifier = Modifier,
    enabled: Boolean = true, inline: Boolean = false, active: Color = IdjThemeColors.accent,
    inactive: Color = IdjThemeColors.hairline, timeColor: Color = IdjThemeColors.secondary,
    format: (Double) -> String = ::fmtSec, onSeek: (Double) -> Boolean,
) {
    val canSeek = enabled && duration > 0 && duration.isFinite()
    val commit by rememberUpdatedState(onSeek)
    fun position() = (scrub.value?.target ?: elapsed()).coerceIn(0.0, duration)
    fun seek(seconds: Double) = canSeek && commit(seconds.coerceIn(0.0, duration))
    val input = if (!canSeek) Modifier else Modifier.onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        when (event.key) {
            Key.DirectionLeft, Key.DirectionDown -> seek(elapsed() - 5)
            Key.DirectionRight, Key.DirectionUp -> seek(elapsed() + 5)
            Key.MoveHome -> seek(0.0)
            Key.MoveEnd -> seek(duration)
            else -> false
        }
    }.focusable().pointerInput(scrub, duration) {
        val inset = 6.dp.toPx()
        val cancelDistance = 48.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            fun preview(point: Offset): AudioScrub {
                val fraction = ((point.x - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f)
                return AudioScrub(fraction * duration, point.y < down.position.y - cancelDistance)
            }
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
    Column(modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {
        contentDescription = "播放进度"
        if (canSeek) {
            val current = position()
            progressBarRangeInfo = ProgressBarRangeInfo(current.toFloat(), 0f..duration.toFloat())
            stateDescription = "${format(current)} / ${format(duration)}"
            setProgress { seek(it.toDouble()) }
        } else disabled()
    }.then(input)) {
        Canvas(Modifier.fillMaxWidth().height(if (inline) 48.dp else 29.dp)) {
            val radius = 6.dp.toPx()
            val thickness = 3.dp.toPx()
            val start = Offset(radius, center.y)
            val end = Offset(size.width - radius, center.y)
            drawLine(inactive, start, end, thickness, StrokeCap.Round)
            if (canSeek) {
                val thumb = start + (end - start) * (position() / duration).toFloat()
                drawLine(active, start, thumb, thickness, StrokeCap.Round)
                drawCircle(active, if (inline && scrub.value == null) 4.dp.toPx() else radius, thumb)
            }
        }
        if (!inline) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(format(position()), fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, color = active)
                Text(if (duration > 0) format(duration) else "--:--", fontSize = 12.sp, lineHeight = 17.sp, color = timeColor)
            }
        }
    }
}
