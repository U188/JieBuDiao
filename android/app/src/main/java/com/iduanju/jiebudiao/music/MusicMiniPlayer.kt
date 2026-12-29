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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.CompactDockHeight
import com.iduanju.jiebudiao.ui.DockHeight
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.components.chromeSurface
import com.iduanju.jiebudiao.ui.components.continuitySharedBounds
import com.iduanju.jiebudiao.ui.components.continuitySharedElement
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.LocalIdjColors
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private val MiniLyricHeight = 16.sp
private val MiniProgressInset = 24.dp

@Composable
internal fun MusicMiniPlayerBar(modifier: Modifier, collapse: State<Float>, width: Dp, shift: Dp, reader: Boolean = false) {
    val player = IdjApp.instance.musicPlayer
    val track = player.currentTrack ?: return
    if (player.miniBarDismissed) return
    val colors = IdjThemeColors
    val compact by remember(collapse) { derivedStateOf { collapse.value > .5f } }
    val space = width - 56.dp
    val volume = space >= 88.dp + 48.dp * 4
    val previous = !reader && space >= 88.dp + 48.dp * 3
    val next = space - shift >= 56.dp + 48.dp * 2
    val secondary = listOf(track.artist, track.sourceDisplayLabel).filter(String::isNotBlank).joinToString(" · ")
    var dragX by remember(track.id) { mutableFloatStateOf(0f) }
    val reduced = LocalReduceMotion.current
    val slide = animateFloatAsState(dragX, if (dragX != 0f || reduced) snap() else spring(.82f, 440f), label = "miniReturn")
    var barWidth by remember { mutableIntStateOf(0) }
    val showLyric = with(LocalDensity.current) {
        MusicType.cover.lineHeight.roundToPx() + MiniLyricHeight.roundToPx() <= CompactDockHeight.roundToPx()
    }
    MiniPlayerSurface(player, track, collapse, compact,
        modifier.continuitySharedBounds("music-container-${track.id}")
            .onSizeChanged { barWidth = it.width }
            .graphicsLayer { translationX = slide.value }
    ) {
        Row(Modifier.fillMaxWidth().height(CompactDockHeight).padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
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
                Crossfade(track.coverURL, Modifier.size(36.dp).graphicsLayer {
                    scaleX = 1f - .1f * collapse.value
                    scaleY = scaleX
                }.continuitySharedElement("music-cover-${track.id}"), tween(if (reduced) 0 else 220), label = "miniArtwork") { cover ->
                    YMCoverImage(cover, Modifier.fillMaxSize(), isCircle = true)
                }
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MusicType.cover,
                        color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.continuitySharedElement("music-title-${track.id}"))
                    if (showLyric) key(track.id) { MiniLyric(player, secondary) }
                }
            }
            if (previous) IconButton(onClick = { player.previousTrack() }, enabled = !player.isLoading,
                modifier = Modifier.foldAction(collapse)) {
                Icon(Icons.Filled.SkipPrevious, "上一首", Modifier.size(18.dp), tint = colors.text)
            }
            IconButton(onClick = { player.togglePlayPause() }, enabled = !player.isLoading,
                modifier = Modifier.size(48.dp).continuitySharedElement("music-play-${track.id}")) {
                Box(Modifier.size(32.dp).background(colors.selectionFill, CircleShape), contentAlignment = Alignment.Center) {
                    if (player.isLoading) CircularProgressIndicator(Modifier.size(15.dp), color = colors.accent, strokeWidth = 2.dp)
                    else Crossfade(player.isPlaying, animationSpec = tween(if (reduced) 0 else 150), label = "miniTransport") { playing ->
                        Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            if (playing) "暂停" else "播放", Modifier.size(19.dp), tint = colors.text)
                    }
                }
            }
            IconButton(onClick = { player.nextTrack() }, enabled = !player.isLoading,
                modifier = if (next) Modifier.size(48.dp) else Modifier.foldAction(collapse)) {
                Icon(Icons.Filled.SkipNext, "下一首", Modifier.size(18.dp), tint = colors.text)
            }
            if (volume) SystemMusicVolumeControl(Modifier.foldAction(collapse), compact)
        }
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
            player.lyrics.getOrNull(player.activeLyricIndex)?.takeIf { it.timed && it.time <= player.currentTime + .15 }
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
            fontSize = 12.sp, lineHeight = MiniLyricHeight, color = if (lyric == null) colors.secondary else colors.accent,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MiniPlayerSurface(
    player: MusicPlayerController, track: MusicTrack, collapse: State<Float>, compact: Boolean,
    modifier: Modifier, content: @Composable () -> Unit,
) {
    val colors = IdjThemeColors
    val duration = if (compact) 0.0 else player.seekableDuration(track, player.musicM2Failed(track))
    val request = player.playRequestId
    val canSeek = duration > 0
    var drag by remember(track.id, duration, request) { mutableStateOf<Float?>(null) }
    fun seek(value: Float): Boolean {
        if (player.currentTrack?.id != track.id || request != player.playRequestId || player.isLoading) return false
        val seconds = miniSeekState(player.currentTime, duration, value).seekSeconds ?: return false
        player.seekTo(seconds)
        return true
    }
    val input = if (!canSeek) Modifier else Modifier.pointerInput(track.id, duration, request) {
        val inset = MiniProgressInset.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val onTrack = down.position.y >= CompactDockHeight.roundToPx()
            val pass = if (down.position.y >= size.height - 20.dp.toPx()) PointerEventPass.Initial else PointerEventPass.Main
            val slop = viewConfiguration.touchSlop
            try {
                while (true) {
                    val change = awaitPointerEvent(pass).changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    val distance = change.position - down.position
                    if (drag == null && abs(distance.y) > slop && abs(distance.y) > abs(distance.x)) break
                    if (drag == null && abs(distance.x) < slop) {
                        if (change.pressed) continue
                        if (!onTrack) break
                    }
                    change.consume()
                    drag = ((change.position.x - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f)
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
    Box(modifier.chromeSurface(colors, mini = true).then(input)) {
        content()
        if (canSeek) Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(CompactDockHeight)
            .graphicsLayer { alpha = 1f - collapse.value * 2f }
            .semantics {
                contentDescription = "播放进度"
                progressBarRangeInfo = ProgressBarRangeInfo(miniSeekState(player.currentTime, duration, drag).progress, 0f..1f)
                setProgress { seek(it) }
            }) {
            val fraction = miniSeekState(player.currentTime, duration, drag).progress
            val inset = MiniProgressInset.toPx()
            val start = Offset(inset, size.height - 5.dp.toPx())
            val end = Offset(size.width - inset, start.y)
            val thumb = Offset(start.x + (end.x - start.x) * fraction, start.y)
            val thickness = 2.dp.toPx()
            drawLine(colors.hairline, start, end, thickness, StrokeCap.Round)
            drawLine(colors.accent, start, thumb, thickness, StrokeCap.Round)
            if (drag != null) drawCircle(colors.accent, 3.5.dp.toPx(), thumb)
        }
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
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
            containerColor = IdjThemeColors.surface, shape = RoundedCornerShape(18.dp), shadowElevation = 16.dp) {
            Column(Modifier.width(220.dp).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text("系统媒体音量  $current / $maximum", style = MusicType.credit, color = YMColors.fg)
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

@Composable
fun ReaderMusicMiniBar(modifier: Modifier = Modifier) {
    val player = IdjApp.instance.musicPlayer
    if (player.currentTrack == null || player.miniBarDismissed) return
    CompositionLocalProvider(LocalIdjColors provides MusicSlateColors) {
        BoxWithConstraints(modifier) {
            MusicMiniPlayerBar(Modifier.fillMaxWidth().height(DockHeight), remember { mutableFloatStateOf(0f) },
                maxWidth, 0.dp, reader = true)
        }
    }
}
