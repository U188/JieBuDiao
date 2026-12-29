package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.PlainIconButton
import com.iduanju.jiebudiao.ui.player.DanmakuPrefs

@Composable
internal fun PlaybackPreview(speed: Float, bullets: Boolean) {
    val reduceMotion = LocalReduceMotion.current
    var paused by rememberSaveable { mutableStateOf(false) }
    val phase = remember(bullets) { mutableFloatStateOf(.32f) }
    val seconds = if (bullets) DanmakuPrefs.durationSec.toFloat() else 32f / speed
    LaunchedEffect(bullets, seconds, paused, reduceMotion) {
        if (reduceMotion || (paused && !bullets)) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            phase.floatValue = (phase.floatValue + (now - last) / (seconds * 1000f)) % 1f
            last = now
        }
    }
    ProfileScene {
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0x33142E46), Color.Transparent, Color(0xCA102E43)))))
        if (bullets) {
            var subtitleHeight by remember { mutableIntStateOf(0) }
            PreviewComments(phase, subtitleHeight)
            Text("字幕预览", Modifier.align(Alignment.BottomCenter).onSizeChanged { subtitleHeight = it.height }.padding(bottom = 8.dp),
                color = Color.White, style = profileSubtitle, fontWeight = FontWeight.SemiBold)
        } else {
            val elapsed by remember(phase) { derivedStateOf { (phase.floatValue * 32).toInt() } }
            Text("${speed}×  预览", Modifier.padding(12.dp).background(Color(0x88102E43), CircleShape)
                .padding(horizontal = 10.dp, vertical = 5.dp), color = Color.White, fontSize = 12.sp)
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!reduceMotion) PlainIconButton(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    if (paused) "继续预览" else "暂停预览", Modifier.background(Color.White.copy(alpha = .13f), CircleShape)
                        .border(1.dp, Color.White.copy(alpha = .4f), CircleShape), tint = Color.White, onClick = { paused = !paused })
                Canvas(Modifier.weight(1f).padding(horizontal = 10.dp).height(4.dp)) {
                    drawLine(Color.White.copy(alpha = .38f), Offset(0f, center.y), Offset(size.width, center.y), size.height, StrokeCap.Round)
                    drawLine(Color.White, Offset(0f, center.y), Offset(size.width * phase.floatValue, center.y), size.height, StrokeCap.Round)
                }
                Text("0:${elapsed.toString().padStart(2, '0')} / 0:32", color = Color.White, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun PreviewComments(phase: FloatState, subtitleHeight: Int) {
    val measurer = rememberTextMeasurer()
    val fontSize = DanmakuPrefs.fontSp.sp
    val speed = DanmakuPrefs.speedLabel
    val messages = remember(measurer, fontSize, speed) {
        val style = TextStyle(color = Color.White, fontSize = fontSize, fontWeight = FontWeight.Bold,
            shadow = Shadow(Color(0xFF112D40), Offset(0f, 1f), 5f))
        listOf("弹幕预览", "速度 · $speed", "字号 · ${DanmakuPrefs.fontPercent}%").map { measurer.measure(it, style, softWrap = false) }
    }
    Canvas(Modifier.fillMaxSize().padding(top = 4.dp)) {
        val guard = if (DanmakuPrefs.avoidSubtitle) subtitleHeight + 4.dp.toPx() else 0f
        val area = minOf(size.height * DanmakuPrefs.areaFraction, size.height - guard)
        val height = messages.first().size.height.toFloat()
        val lanes = (area / height).toInt().coerceIn(1, messages.size)
        repeat(lanes) { index ->
            val comment = messages[index]
            val progress = (phase.floatValue + index * .33f) % 1f
            val left = size.width - (size.width + comment.size.width) * progress
            val top = if (lanes == 1) ((area - height) / 2).coerceAtLeast(0f) else (area - height) * index / (lanes - 1)
            drawText(comment, topLeft = Offset(left, top), alpha = DanmakuPrefs.opacity)
        }
    }
}
