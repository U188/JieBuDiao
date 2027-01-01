package com.iduanju.jiebudiao.ui.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.components.rememberHaptics
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.homeSkin
import com.iduanju.jiebudiao.ui.theme.mediaSkin
import kotlin.math.abs
import kotlin.math.roundToInt

private val shuttleText = TextStyle(shadow = Shadow(Color(0xAA000000), Offset(0f, 2f), blurRadius = 6f))

@Composable
internal fun PlayerDeviceInfo() {
    val context = LocalContext.current
    fun localTime() = DateFormat.format("HH:mm", System.currentTimeMillis()).toString()
    var time by remember { mutableStateOf(localTime()) }
    var percent by remember { mutableIntStateOf(-1) }
    var charging by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    if (level >= 0 && scale > 0) percent = (level * 100f / scale).roundToInt().coerceIn(0, 100)
                    charging = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING
                } else time = localTime()
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    Row(Modifier.semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
        Text(time, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (percent >= 0) {
            val colors = mediaSkin.base
            val tint = when { charging -> colors.success; percent <= 20 -> colors.danger; else -> colors.mediaInk }
            Canvas(Modifier.padding(start = 10.dp, end = 5.dp).size(24.dp, 12.dp)) {
                drawRoundRect(Color.White, Offset(.75.dp.toPx(), .75.dp.toPx()), Size(20.dp.toPx(), 10.5.dp.toPx()),
                    CornerRadius(2.6.dp.toPx()), style = Stroke(1.3.dp.toPx()))
                drawRoundRect(Color.White, Offset(22.dp.toPx(), 4.dp.toPx()), Size(2.dp.toPx(), 4.dp.toPx()), CornerRadius(1.dp.toPx()))
                drawRoundRect(tint, Offset(2.5.dp.toPx(), 2.5.dp.toPx()), Size(16.5.dp.toPx() * percent / 100, 7.dp.toPx()), CornerRadius(1.dp.toPx()))
            }
            Text("$percent%", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                modifier = Modifier.clearAndSetSemantics { contentDescription = "电量 $percent%" + if (charging) "，充电中" else "" })
        }
        Spacer(Modifier.padding(start = 12.dp, end = 5.dp).size(1.dp, 18.dp).background(Color.White.copy(.36f)))
    }
}

@Composable
internal fun ShuttleConsole(
    session: PlayerSession, ui: PlayerUi, landscape: Boolean, enabled: Boolean, preview: SeekPreviewState,
    alpha: () -> Float, canRotate: Boolean, onRotate: () -> Unit, modifier: Modifier,
) {
    val scrubbing by remember(preview) { derivedStateOf { preview.active } }
    val edge = if (landscape) 20.dp else 14.dp
    BoxWithConstraints(
        modifier.navigationBarsPadding().displayCutoutPadding().padding(horizontal = edge).padding(bottom = if (landscape) 8.dp else 12.dp)
            .widthIn(max = if (landscape) 900.dp else 484.dp).fillMaxWidth().graphicsLayer { this.alpha = alpha() },
    ) {
        val width = maxWidth
        val large = width >= 670.dp
        val compact = width < 550.dp
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            if (!landscape) {
                Row(Modifier.fillMaxWidth().height(46.dp).graphicsLayer { this.alpha = if (scrubbing) 0f else 1f },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    ShuttleOptions(session, ui, enabled && !scrubbing, canRotate, onRotate, false, true, true)
                }
            }
            Box(Modifier.fillMaxWidth().height(if (landscape) 80.dp else 120.dp)
                .pointerInput(Unit) { detectTapGestures { } }) {
                ShuttleRail(session, preview, landscape, enabled, scrubbing)
                if (landscape) {
                    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(50.dp).padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        ShuttlePlay(session, enabled, 40.dp)
                        if (large) ShuttleStep(session, enabled, next = false)
                        if (width >= 430.dp) {
                            ShuttleJump(session, enabled, forward = false)
                            ShuttleJump(session, enabled, forward = true)
                        }
                        if (!compact) ShuttleStep(session, enabled, next = true)
                        Box(Modifier.weight(1f).padding(horizontal = 5.dp)) { ShuttleTime(session.clock, preview, true) }
                        ShuttleOptions(session, ui, enabled && !scrubbing, canRotate, onRotate, true, large, !compact)
                    }
                } else {
                    Box(Modifier.padding(top = 51.dp, start = 17.dp, end = 17.dp)) { ShuttleTime(session.clock, preview, false) }
                    Row(Modifier.align(Alignment.BottomCenter).padding(horizontal = 6.dp, vertical = 6.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        ShuttleStep(session, enabled, next = false)
                        ShuttleJump(session, enabled, forward = false)
                        Spacer(Modifier.width(if (width < 320.dp) 62.dp else 74.dp))
                        ShuttleJump(session, enabled, forward = true)
                        ShuttleStep(session, enabled, next = true)
                    }
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)) {
                        ShuttlePlay(session, enabled, if (width < 320.dp) 58.dp else 64.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShuttleIcon(icon: ImageVector, size: Dp, tint: Color = Color.White) {
    Box(Modifier.size(size)) {
        Icon(icon, null, Modifier.matchParentSize().offset(y = 1.dp), tint = Color.Black.copy(.5f))
        Icon(icon, null, Modifier.matchParentSize(), tint = tint)
    }
}

@Composable
private fun ShuttleButton(icon: ImageVector, label: String, enabled: Boolean, size: Dp = 44.dp, iconSize: Dp = 26.dp, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).graphicsLayer { alpha = if (enabled) 1f else .4f }
        .pressClick(.9f, enabled, label, onClick), contentAlignment = Alignment.Center) {
        ShuttleIcon(icon, iconSize)
    }
}

@Composable
private fun ShuttlePlay(session: PlayerSession, enabled: Boolean, size: Dp) {
    val playing = session.playRequested
    ShuttleButton(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "暂停" else "播放",
        enabled, size, size * .58f) { session.togglePlay() }
}

@Composable
private fun ShuttleStep(session: PlayerSession, enabled: Boolean, next: Boolean) {
    ShuttleButton(if (next) Icons.Filled.SkipNext else Icons.Filled.SkipPrevious, if (next) "下一集" else "上一集",
        enabled && (if (next) session.hasNext else session.hasPrev)) {
        if (next) session.next() else session.prev()
    }
}

@Composable
private fun ShuttleJump(session: PlayerSession, enabled: Boolean, forward: Boolean) {
    ShuttleButton(if (forward) Icons.Filled.Forward10 else Icons.Filled.Replay10, if (forward) "前进10秒" else "后退10秒",
        enabled) { session.seekBy(if (forward) 10_000L else -10_000L) }
}

@Composable
private fun ShuttleOptions(
    session: PlayerSession, ui: PlayerUi, enabled: Boolean, canRotate: Boolean, onRotate: () -> Unit,
    landscape: Boolean, expanded: Boolean, showQuality: Boolean,
) {
    val ink = Color.White
    val active = mediaSkin.shuttleActive
    val speed = if (session.holdLocked) session.holdSpeed else session.speed
    val quality = session.quality?.takeIf { it.isNotBlank() } ?: session.tags.res ?: "画质"
    @Composable fun Option(label: String, text: String?, icon: ImageVector? = null, tint: Color = ink, onClick: () -> Unit) {
        Row(Modifier.widthIn(min = 40.dp, max = if (landscape && expanded) 84.dp else 68.dp).height(44.dp).clip(RoundedCornerShape(12.dp))
            .pressClick(.95f, enabled, label, onClick).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
            if (icon != null) ShuttleIcon(icon, 21.dp, tint)
            if (text != null) Text(text, color = tint, style = shuttleText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Option("选集", "选集", if (expanded) Icons.AutoMirrored.Filled.PlaylistPlay else null) { ui.toggle(PlayerPanel.Episodes) }
    Option("倍速 ${speedText(speed)}", speedText(speed), tint = if (speed == 1f) ink else active) { ui.toggle(PlayerPanel.Speed) }
    if (showQuality) Option("画质与线路 $quality", quality) { ui.toggle(PlayerPanel.Quality) }
    if (session.danmakuCapable) {
        val tint = if (ui.danmaku) active else ink
        Box(Modifier.size(42.dp).clip(CircleShape).pressClick(.95f, enabled, if (ui.danmaku) "关闭弹幕" else "开启弹幕") {
            ui.applyDanmaku(!ui.danmaku)
            session.hint = if (ui.danmaku) "弹幕已开启" else "弹幕已关闭"
        }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(22.dp, 20.dp).border(1.6.dp, tint, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                Text("弹", color = tint, style = shuttleText, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    if (landscape && expanded) Option("音轨字幕", null, Icons.Filled.ClosedCaption) { ui.toggle(PlayerPanel.Tracks) }
    if (canRotate) Option(if (landscape) "退出全屏" else "横屏全屏", null,
        if (landscape) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, onClick = onRotate)
}

@Composable
private fun ShuttleTime(clock: PlaybackClock, preview: SeekPreviewState, landscape: Boolean) {
    val elapsed by remember(clock, preview) { derivedStateOf { (preview.fraction?.let { (it * clock.dur).toLong() } ?: clock.pos) / 1000 } }
    val duration = clock.dur.coerceAtLeast(0L)
    val style = shuttleText.copy(fontFeatureSettings = "tnum", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    if (landscape) Text("${fmtClock(elapsed * 1000)} / ${fmtClock(duration)}", color = Color(0xFFF2F5F7), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(fmtClock(elapsed * 1000), color = Color.White, style = style)
        Text("−${fmtClock(duration - elapsed * 1000)}", color = Color(0xC9FFFFFF), style = style)
    }
}

@Composable
internal fun ShuttleSpeed(session: PlayerSession, steps: List<Float>) {
    val colors = IdjThemeColors
    val speedTick = homeSkin.speedTick
    val haptics = rememberHaptics()
    val speed = if (session.holdLocked) session.holdSpeed else session.speed
    val current = steps.indices.minBy { abs(steps[it] - speed) }
    val select by rememberUpdatedState<(Int) -> Unit> { index ->
        if (current != index || session.holdLocked) {
            haptics.tick()
            session.applySpeed(steps[index])
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(135.dp)
        .semantics {
            contentDescription = "倍速刻度盘"
            stateDescription = speedText(speed)
            progressBarRangeInfo = ProgressBarRangeInfo(current.toFloat(), 0f..steps.lastIndex.toFloat(), steps.size - 2)
            setProgress { select(it.roundToInt().coerceIn(steps.indices)); true }
        }
        .pointerInput(steps) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val inset = 19.dp.toPx()
                val width = (size.width - inset * 2).coerceAtLeast(1f)
                fun index(horizontal: Float) = (((horizontal - inset) / width).coerceIn(0f, 1f) * steps.lastIndex).roundToInt()
                down.consume()
                select(index(down.position.x))
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed || !change.pressed) break
                    change.consume()
                    select(index(change.position.x))
                }
            }
        }) {
        val count = steps.lastIndex * 5
        fun heightAt(ratio: Float) = 84.dp - 268.dp * (ratio * (1 - ratio))
        Canvas(Modifier.fillMaxSize()) {
            val inset = 19.dp.toPx()
            for (index in 0..count) {
                val ratio = index.toFloat() / count
                val selected = index == current * 5
                val major = index % 5 == 0
                val base = Offset(inset + (size.width - 2 * inset) * ratio, heightAt(ratio).toPx())
                val direction = Offset((1 - 2 * ratio) * .7f, 1f)
                val tint = when { selected -> speedTick; major -> colors.secondary; else -> colors.ornamentGold.copy(.7f) }
                drawLine(tint, base - direction * 4.dp.toPx(), base + direction * (if (major) 12.dp else 4.dp).toPx(),
                    (if (selected) 4.dp else 1.7.dp).toPx(), StrokeCap.Round)
            }
        }
        for (index in steps.indices step 2) {
            val ratio = index.toFloat() / steps.lastIndex
            Text(speedText(steps[index]), Modifier.offset(x = (maxWidth - 38.dp) * ratio, y = heightAt(ratio) + 17.dp).width(38.dp),
                color = colors.secondary, fontSize = 12.sp, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        Text(speedText(speed), Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
            color = colors.accent, fontSize = 32.sp, fontWeight = FontWeight.Bold)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (index in listOf(1, 2, 4, 6, 8)) {
            val active = index == current
            Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(12.dp))
                .background(if (active) colors.selectionFill else colors.surface)
                .pressClick(.94f, label = speedText(steps[index])) { select(index) }.semantics { selected = active },
                contentAlignment = Alignment.Center) {
                Text(speedText(steps[index]), color = if (active) colors.accent else colors.text, fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
    Text("长按画面 2× 速看，左右微调，上滑锁定", Modifier.fillMaxWidth().padding(top = 12.dp),
        color = colors.secondary, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

@Composable
private fun ShuttleRail(session: PlayerSession, preview: SeekPreviewState, landscape: Boolean, enabled: Boolean, scrubbing: Boolean) {
    val skin = mediaSkin
    val progressInk = skin.shuttleProgress
    val clock = session.clock
    val emphasis = animateFloatAsState(if (scrubbing) 1f else 0f, tween(150), label = "shuttlePress")
    val second = remember(clock) { derivedStateOf { clock.pos / 1000 } }
    Canvas(Modifier.fillMaxWidth().height(if (landscape) 32.dp else 58.dp)
        .onGloballyPositioned(preview::onTrackPositioned)
        .semantics {
            contentDescription = "播放进度"
            val duration = clock.dur
            val position = second.value * 1000
            stateDescription = "${fmtClock(position)} / ${fmtClock(duration)}"
            progressBarRangeInfo = ProgressBarRangeInfo((position.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f), 0f..1f)
            setProgress { fraction ->
                if (enabled && duration > 0) { session.seekTo((fraction.coerceIn(0f, 1f) * duration).toLong()); true } else false
            }
        }
        .pointerInput(session, session.episode?.vid, landscape, enabled) {
            if (!enabled) return@pointerInput
            val inset = 17.dp.toPx()
            val threshold = 42.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                val duration = clock.dur
                val width = size.width - 2 * inset
                if (duration <= 0 || width <= 0) return@awaitEachGesture
                down.consume()
                val current = clock.pos.toFloat() / duration
                val touched = ((down.position.x - inset) / width).coerceIn(0f, 1f)
                var target = if (abs(current - touched) * width < 11.dp.toPx()) current else touched
                preview.begin(target, clock.pos)
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        val fine = down.position.y - change.position.y > threshold
                        val delta = change.position.x - change.previousPosition.x
                        target = (target + delta / width * if (fine) .2f else 1f).coerceIn(0f, 1f)
                        change.consume()
                        if (!change.pressed) {
                            session.seekTo((target * duration).toLong())
                            break
                        }
                        preview.update(target, fine)
                    }
                } finally { preview.end() }
            }
        }) {
        val inset = 17.dp.toPx()
        val width = size.width - 2 * inset
        val edge = (if (landscape) 22.dp else 40.dp).toPx()
        val rise = (if (landscape) 8.dp else 14.dp).toPx()
        fun point(fraction: Float) = Offset(inset + width * fraction, edge - 4 * rise * fraction * (1 - fraction))
        val duration = clock.dur.coerceAtLeast(1L)
        fun fraction(ms: Long) = (ms.toFloat() / duration).coerceIn(0f, 1f)
        val progress = preview.fraction ?: fraction(clock.pos)
        val start = fraction(clock.bufferedStart)
        val end = fraction(clock.buffered)
        fun arc(from: Float, to: Float): Path {
            val first = point(from)
            val last = point(to)
            val control = point((from + to) * .5f) * 2f - (first + last) * .5f
            return Path().apply { moveTo(first.x, first.y); quadraticTo(control.x, control.y, last.x, last.y) }
        }
        val press = emphasis.value
        val stroke = Stroke((2.5f + press).dp.toPx(), cap = StrokeCap.Round)
        val track = arc(0f, 1f)
        drawPath(track, Color(0x48000000), style = Stroke(stroke.width + 1.dp.toPx(), cap = StrokeCap.Round))
        drawPath(track, Color(0x4DFFFFFF), style = stroke)
        if (end > start) drawPath(arc(start, end), Color(0x50FFFFFF), style = stroke)
        if (progress > 0f) drawPath(arc(0f, progress), progressInk, style = stroke)
        val marks = session.skip.marks
        if (session.skip.available && marks.validFor(duration)) {
            fun segment(from: Float, to: Float, boundary: Float) {
                drawPath(arc(from, to), skin.shuttleActive.copy(alpha = .65f), style = stroke)
                val center = point(boundary)
                val half = Offset(0f, 3.5.dp.toPx())
                drawLine(skin.base.text, center - half, center + half, 1.5.dp.toPx(), StrokeCap.Round)
            }
            if (marks.intro > 0L) segment(0f, fraction(marks.intro), fraction(marks.intro))
            if (marks.outro > 0L) segment(fraction(duration - marks.outro), 1f, fraction(duration - marks.outro))
        }
        if (press > 0f) {
            val ticks = (width / 25.dp.toPx()).roundToInt().coerceAtLeast(1) * 5
            val tickColor = Color.White.copy(.7f * press)
            for (index in 0..ticks) {
                val ratio = index.toFloat() / ticks
                val base = point(ratio) + Offset(0f, 4.dp.toPx())
                val length = if (index % 5 != 0) 2.5.dp else if (landscape) 4.dp else 6.dp
                drawLine(tickColor, base, base + Offset((.5f - ratio) * 2.dp.toPx(), length.toPx()), 1.dp.toPx())
            }
        }
        val pin = point(progress)
        val scale = 1f + .23f * press
        drawCircle(skin.shuttleActive.copy(alpha = .2f), 8.dp.toPx() * scale, pin)
        drawCircle(skin.base.text, 4.5.dp.toPx() * scale, pin)
    }
}
