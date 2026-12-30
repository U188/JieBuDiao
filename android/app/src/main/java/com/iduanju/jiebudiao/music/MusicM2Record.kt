package com.iduanju.jiebudiao.music

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.continuitySharedElement
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlin.math.abs

internal val MusicM2Window = GenericShape { size, _ ->
    fun pane(left: Float, top: Float, width: Float, height: Float, radiusX: Float, radiusY: Float) {
        addRoundRect(RoundRect(Rect(left * size.width, top * size.height, (left + width) * size.width,
            (top + height) * size.height), CornerRadius(radiusX * size.width, radiusY * size.height)))
    }
    pane(0f, .35f, .052f, .32f, .026f, .04f)
    pane(.066f, .22f, .084f, .59f, .042f, .062f)
    pane(.164f, .056f, .12f, .807f, .06f, .09f)
    pane(.298f, 0f, .404f, 1f, .172f, .224f)
    pane(.716f, .146f, .12f, .805f, .06f, .09f)
    pane(.85f, .19f, .084f, .52f, .042f, .062f)
    pane(.948f, .39f, .052f, .29f, .026f, .04f)
}

@Composable
internal fun MusicM2WindowArt(track: MusicTrack?, modifier: Modifier) {
    if (track != null && track.coverURL.isNotBlank()) {
        YMCoverImage(track.coverURL, modifier, corner = 0.dp)
    } else {
        Box(modifier.background(Brush.linearGradient(listOf(Color(0xFFA1BCC7), Color(0xFF486C83), Color(0xFF223E58)))),
            contentAlignment = Alignment.Center) {
            Icon(if (track == null) Icons.Filled.Shuffle else Icons.Filled.MusicNote, null,
                Modifier.fillMaxSize(.26f), tint = Color.White)
        }
    }
}

internal fun musicM2Neighbor(queue: List<MusicTrack>, index: Int, mode: MusicPlayMode, forward: Boolean): MusicTrack? {
    if (queue.isEmpty() || forward && mode == MusicPlayMode.SHUFFLE) return null
    return queue[(index + (if (forward) 1 else -1) + queue.size) % queue.size]
}

private class WindowPeek(val track: MusicTrack?, val forward: Boolean, initial: Float = 0f) {
    var fraction by mutableFloatStateOf(initial)
    val caption = if (track == null) "随机切歌" else listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" · ")
}

@Composable
internal fun MusicM2Sleeve(
    player: MusicPlayerController, track: MusicTrack, scrub: State<AudioScrub?>, failed: Boolean,
    compact: Boolean, visible: Boolean, onLyrics: () -> Unit,
) {
    val reduced = LocalReduceMotion.current
    val queue = player.queue
    val mode = player.playMode
    var peek by remember(track.id, queue, mode, visible) { mutableStateOf<WindowPeek?>(null) }
    var settling by remember { mutableStateOf<WindowPeek?>(null) }
    LaunchedEffect(settling) {
        val layer = settling ?: return@LaunchedEffect
        animate(layer.fraction, 0f, animationSpec = tween(200)) { value, _ -> layer.fraction = value }
        settling = null
    }
    val gesture = Modifier.pointerInput(track.id, queue, mode, visible, reduced) {
        if (!visible || queue.isEmpty()) return@pointerInput
        val threshold = 42.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var commit = false
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    val delta = change.position - down.position
                    if (peek == null) {
                        if (!change.pressed) break
                        if (delta.getDistance() < viewConfiguration.touchSlop) continue
                        if (abs(delta.x) <= abs(delta.y)) break
                        settling = null
                    }
                    change.consume()
                    val forward = delta.x < 0f
                    if (peek?.forward != forward) {
                        peek = WindowPeek(musicM2Neighbor(queue, player.currentIndex, mode, forward), forward)
                    }
                    peek?.fraction = (abs(delta.x) / (size.width * .7f)).coerceAtMost(1f)
                    if (!change.pressed) {
                        commit = abs(delta.x) > threshold && player.showFullPlayer && player.currentTrack?.id == track.id &&
                            player.playMode == mode && player.queue === queue
                        if (commit) {
                            if (forward) player.nextTrack() else player.previousTrack(restartIfPastIntro = false)
                        }
                        break
                    }
                }
            } finally {
                val layer = peek
                if (!reduced && layer != null) {
                    settling = if (commit) WindowPeek(track, !layer.forward, 1f - layer.fraction) else layer
                }
                peek = null
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(vertical = if (compact) 6.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 8.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            val shared = if (visible) Modifier.continuitySharedElement("music-${track.id}-cover") else Modifier
            Box(Modifier.size(minOf(maxWidth, maxHeight * 1.76f, 456.dp), minOf(maxHeight, maxWidth * .94f, 420.dp))
                .then(shared).clickable(onClickLabel = "查看歌词", onClick = onLyrics).then(gesture).clip(MusicM2Window)) {
                MusicM2WindowArt(track, Modifier.matchParentSize())
                val layer = peek ?: settling
                if (!reduced && layer != null) {
                    MusicM2WindowArt(layer.track, Modifier.matchParentSize().drawWithContent {
                        val width = size.width * layer.fraction
                        val left = if (layer.forward) size.width - width else 0f
                        clipRect(left = left, right = left + width) { this@drawWithContent.drawContent() }
                    })
                }
            }
            AudioScrubReadout(scrub) { player.currentTime }
        }
        RecordCaption(player, track, scrub, failed, peek?.caption, onLyrics)
    }
}

@Composable
private fun RecordCaption(
    player: MusicPlayerController, track: MusicTrack, scrub: State<AudioScrub?>, failed: Boolean, preview: String?, onLyrics: () -> Unit,
) {
    val colors = IdjThemeColors
    val fallback = remember(track) { listOf(track.artist, track.sourceDisplayLabel).filter { it.isNotBlank() }.joinToString(" · ") }
    val live by remember(player) {
        derivedStateOf { player.lyrics.getOrNull(player.activeLyricIndex)?.takeIf { it.timed && it.time <= player.currentTime + .15 }?.text }
    }
    val target = scrub.value?.target
    val message = when {
        preview != null -> preview
        player.isLoading -> player.statusMessage ?: "正在连接音源"
        failed -> if (track.libraryLocal) "本地音乐无法播放，轻点重试" else "音源暂不可用，轻点重试"
        target != null -> player.lyrics.musicM2LineAt(target)
        else -> live
    }
    val ink = when {
        preview != null -> colors.accent
        failed -> if (colors.dark) Color(0xFFFFA1AD) else Color(0xFFBC4355)
        target != null -> colors.accent
        else -> colors.secondary
    }
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !player.isLoading,
        onClickLabel = if (failed) "重试" else "查看歌词") {
        if (failed) player.play(track) else onLyrics()
    }, contentAlignment = Alignment.Center) {
        Text(message?.takeIf { it.isNotBlank() } ?: fallback, fontSize = 15.sp, fontWeight = FontWeight.Medium,
            color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
