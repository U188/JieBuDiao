package com.iduanju.jiebudiao.music

import android.content.Context
import android.media.AudioManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.chromeSurface
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.components.continuitySharedBounds
import com.iduanju.jiebudiao.ui.components.continuitySharedElement
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

internal fun musicM2ExpandedHeight(fontScale: Float): Dp = maxOf(54.dp, (34 * fontScale).dp + 16.dp)

@Composable
internal fun MusicMiniPlayerBar(modifier: Modifier, collapse: State<Float>, width: Dp, shift: Dp) {
    val player = IdjApp.instance.musicPlayer
    val track = player.currentTrack ?: return
    if (player.miniBarDismissed) return
    val colors = IdjThemeColors
    val compact by remember(collapse) { derivedStateOf { collapse.value > .5f } }
    val space = width - 56.dp
    val volume = space >= 88.dp + 48.dp * 4
    val previous = space >= 88.dp + 48.dp * 3
    val next = space - shift >= 56.dp + 48.dp * 2
    val secondary = "${track.artist} · ${track.sourceDisplayLabel}"
    var dragX by remember(track.id) { mutableFloatStateOf(0f) }
    val reduced = LocalReduceMotion.current
    val slide = animateFloatAsState(dragX, if (dragX != 0f || reduced) snap() else spring(.82f, 440f), label = "miniReturn")
    var barWidth by remember { mutableIntStateOf(0) }
    Box(modifier.continuitySharedBounds("music-container-${track.id}")
        .onSizeChanged { barWidth = it.width }
        .graphicsLayer { translationX = slide.value }
        .chromeSurface(colors, mini = true)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 8.dp).layout { measurable, constraints ->
            val inset = (6.dp.toPx() * (1f - collapse.value)).roundToInt()
            val row = measurable.measure(constraints.copy(minHeight = 0, maxHeight = (constraints.maxHeight - inset).coerceAtLeast(0)))
            layout(constraints.maxWidth, constraints.maxHeight) { row.place(0, 0) }
        }, verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).fillMaxHeight()
                .pointerInput(track.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (dragX < -barWidth * .35f) player.dismissMiniBar()
                            dragX = 0f
                        },
                        onDragCancel = { dragX = 0f },
                    ) { _, amount -> dragX = (dragX + amount).coerceAtMost(0f) }
                }
                .clickable(onClickLabel = "打开播放器") { player.showFullPlayer = true }
                .semantics {
                    contentDescription = "${track.title}，$secondary"
                    customActions = listOf(CustomAccessibilityAction("暂停并关闭播放条") { player.dismissMiniBar(); true })
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Crossfade(track.coverURL, Modifier.size(32.dp).graphicsLayer {
                    scaleX = 1f - .1f * collapse.value
                    scaleY = scaleX
                }.continuitySharedElement("music-cover-${track.id}"), tween(if (reduced) 0 else 220), label = "miniArtwork") { cover ->
                    YMCoverImage(cover, Modifier.fillMaxSize(), isCircle = true)
                }
                Column(Modifier.weight(1f)) {
                    Text(track.title, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium,
                        color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.continuitySharedElement("music-title-${track.id}"))
                    key(track.id) { MiniLyric(player, secondary) }
                }
            }
            if (previous) IconButton(onClick = { player.previousTrack() }, enabled = !player.isLoading,
                modifier = Modifier.foldAction(collapse)) {
                Icon(Icons.Filled.SkipPrevious, "上一首", Modifier.size(16.dp), tint = colors.text)
            }
            IconButton(onClick = { player.togglePlayPause() }, enabled = !player.isLoading,
                modifier = Modifier.size(48.dp).continuitySharedElement("music-play-${track.id}")) {
                Box(Modifier.size(30.dp).background(colors.selectionFill, CircleShape), contentAlignment = Alignment.Center) {
                    if (player.isLoading) CircularProgressIndicator(Modifier.size(15.dp), color = colors.accent, strokeWidth = 2.dp)
                    else Crossfade(player.isPlaying, animationSpec = tween(if (reduced) 0 else 150), label = "miniTransport") { playing ->
                        Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            if (playing) "暂停" else "播放", Modifier.size(19.dp), tint = colors.text)
                    }
                }
            }
            IconButton(onClick = { player.nextTrack() }, enabled = !player.isLoading,
                modifier = if (next) Modifier.size(48.dp) else Modifier.foldAction(collapse)) {
                Icon(Icons.Filled.SkipNext, "下一首", Modifier.size(16.dp), tint = colors.text)
            }
            if (volume) SystemMusicVolumeControl(Modifier.foldAction(collapse), compact)
        }
        MiniProgress(player, track.id, compact, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 22.dp))
    }
}

private fun Modifier.foldAction(collapse: State<Float>) = layout { measurable, constraints ->
    val visible = 1f - collapse.value
    val action = measurable.measure(constraints.copy(minWidth = 0, maxWidth = 48.dp.roundToPx()))
    val width = (action.width * visible).roundToInt()
    layout(width, action.height) {
        if (visible > .55f) action.placeWithLayer((width - action.width) / 2, 0) {
            alpha = ((visible - .55f) / .45f).coerceIn(0f, 1f)
            scaleX = visible
            scaleY = visible
        }
    }
}.size(48.dp)

@Composable
private fun MiniLyric(player: MusicPlayerController, fallback: String) {
    val line by remember(player) {
        derivedStateOf {
            player.lyrics.getOrNull(player.activeLyricIndex)?.takeIf { it.time <= player.currentTime + .15 }
        }
    }
    val reduced = LocalReduceMotion.current
    val colors = IdjThemeColors
    val current = line?.text?.takeIf { it.isNotBlank() }
    AnimatedContent(current, modifier = Modifier.fillMaxWidth().clipToBounds(), transitionSpec = {
        if (reduced) fadeIn(tween(Motion.REDUCED_FADE)) togetherWith fadeOut(tween(Motion.REDUCED_FADE))
        else (slideInVertically(tween(Motion.MEDIUM, easing = Motion.ContinuityEase)) { it } + fadeIn(tween(Motion.SHORT))) togetherWith
            (slideOutVertically(tween(Motion.MEDIUM, easing = Motion.ContinuityEase)) { -it } + fadeOut(tween(Motion.SHORT)))
    }, label = "miniLyric") { lyric ->
        val scroll = lyric != null && !reduced && player.isPlaying
        Text(lyric ?: fallback, modifier = if (scroll) Modifier.basicMarquee(iterations = 1, initialDelayMillis = 450) else Modifier,
            fontSize = 11.sp, lineHeight = 15.sp, color = if (lyric == null) colors.secondary else colors.accent,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MiniProgress(player: MusicPlayerController, trackId: String, compact: Boolean, modifier: Modifier) {
    val colors = IdjThemeColors
    val canSeek = !compact && !player.isLoading
    var drag by remember(trackId, canSeek) { mutableStateOf<Float?>(null) }
    val duration = player.duration
    if (duration <= 0 || !duration.isFinite()) return
    fun seek(value: Float) {
        miniSeekState(player.currentTime, duration, value).seekSeconds?.let(player::seekTo)
    }
    val input = if (!canSeek) Modifier else Modifier.semantics {
        contentDescription = "播放进度"
        progressBarRangeInfo = ProgressBarRangeInfo(miniSeekState(player.currentTime, duration, drag).progress, 0f..1f)
        setProgress { seek(it); true }
    }.pointerInput(trackId, duration) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            drag = (down.position.x / size.width).coerceIn(0f, 1f)
            try {
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    change.consume()
                    drag = (change.position.x / size.width).coerceIn(0f, 1f)
                    if (!change.pressed) {
                        drag?.let(::seek)
                        break
                    }
                }
            } finally {
                drag = null
            }
        }
    }
    Canvas(modifier.height(13.dp).then(input)) {
        val fraction = miniSeekState(player.currentTime, duration, drag).progress
        val start = Offset(0f, size.height * .62f)
        val end = Offset(size.width * fraction, start.y)
        val thickness = 2.dp.toPx()
        drawLine(colors.hairline, start, Offset(size.width, start.y), thickness, StrokeCap.Round)
        drawLine(colors.accent, start, end, thickness, StrokeCap.Round)
        if (canSeek) drawCircle(colors.accent, (if (drag != null) 4.dp else 2.5.dp).toPx(), end)
    }
}

@Composable
private fun SystemMusicVolumeControl(modifier: Modifier, compact: Boolean) {
    val context = LocalContext.current.applicationContext
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var expanded by remember(compact) { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.GraphicEq, "系统媒体音量", tint = YMColors.secondary, modifier = Modifier.size(16.dp))
        }
        if (!expanded) return@Box
        val maximum = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
        var current by remember { mutableIntStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) }
        LaunchedEffect(audioManager) {
            while (true) {
                delay(500)
                current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            Column(Modifier.width(220.dp).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text("系统媒体音量  $current / $maximum", fontSize = 12.sp, color = YMColors.fg)
                Slider(
                    value = current.toFloat().coerceIn(0f, maximum.toFloat()),
                    onValueChange = { value ->
                        val next = value.roundToInt().coerceIn(0, maximum)
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                        current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    },
                    valueRange = 0f..maximum.toFloat(),
                )
            }
        }
    }
}

// ── Slim 44dp Reader Menu Music Bar (ONLY shown when Novel/Manga menu/chrome is visible!) ───────────

@Composable
fun ReaderMusicMiniBar(modifier: Modifier = Modifier) {
    val player = IdjApp.instance.musicPlayer
    val track = player.currentTrack ?: return
    if (player.miniBarDismissed) return

    Row(
        modifier = modifier
            .height(44.dp)
            .clip(CircleShape)
            .background(Color(0xE6121218))
            .border(0.8.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .padding(start = 7.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.weight(1f).clickable { player.showFullPlayer = true },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            YMCoverImage(track.coverURL, Modifier.size(30.dp), isCircle = true)
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(track.artist, fontSize = 10.5.sp, color = Color.White.copy(alpha = 0.68f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(
            onClick = { player.togglePlayPause() },
            modifier = Modifier.size(32.dp),
        ) {
            Icon(if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "播放/暂停", tint = Color.White, modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = { player.nextTrack() }, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Filled.SkipNext, "下一首", tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
        }
    }
}
