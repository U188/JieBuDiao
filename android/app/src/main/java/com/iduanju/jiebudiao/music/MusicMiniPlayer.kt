package com.iduanju.jiebudiao.music

import android.content.Context
import android.media.AudioManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.CompactDockHeight
import com.iduanju.jiebudiao.ui.DockHeight
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.LocalIdjColors
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val MiniLyricHeight = 16.sp
internal val MusicPlayerController.miniBarHeight: Dp
    get() {
        val track = currentTrack ?: return DockHeight
        return if (seekableDuration(track, musicM2Failed(track)) > 0) CompactDockHeight * 2 else DockHeight
    }

@Composable
internal fun MusicMiniPlayerBar(modifier: Modifier, collapse: State<Float>, width: Dp, shift: Dp, reader: Boolean = false) {
    val player = IdjApp.instance.musicPlayer
    val track = player.currentTrack ?: return
    if (player.miniBarDismissed) return
    val mediaKey = "music-${track.id}"
    val scrub = remember(mediaKey, player.playRequestId) { mutableStateOf<AudioScrub?>(null) }
    val compact by remember(collapse) { derivedStateOf { collapse.value > .5f } }
    val withProgress = !compact && player.miniBarHeight > DockHeight
    val available = width - (if (compact) shift else 0.dp) - (if (withProgress) 0.dp else 48.dp)
    val previous = !reader && !compact && available >= 280.dp
    val next = available >= 208.dp
    val secondary = listOf(track.artist, track.sourceDisplayLabel).filter(String::isNotBlank).joinToString(" · ")
    val showLyric = with(LocalDensity.current) {
        MusicType.cover.lineHeight.roundToPx() + MiniLyricHeight.roundToPx() <= CompactDockHeight.roundToPx()
    }
    AudioMiniPlayerBar(mediaKey, track.title, track.coverURL, { player.showFullPlayer = true }, player::dismissMiniBar, modifier,
        tag = "musicMini", subtitle = {
            if (showLyric) key(track.id) {
                val preview = scrub.value
                if (preview == null) MiniLyric(player, secondary)
                else Text(if (preview.cancelled) "取消定位" else "${fmtSec(preview.seconds)} / ${fmtSec(player.duration)}",
                    style = MusicType.credit, color = IdjThemeColors.accent, maxLines = 1)
            }
        }, actions = {
            MiniTransport(mediaKey, "musicMini", player.isPlaying, player.isLoading, player::togglePlayPause,
                onPrevious = if (previous) ({ player.previousTrack() }) else null,
                onNext = if (next) ({ player.nextTrack() }) else null)
            if (!withProgress && !compact && available >= 328.dp) SystemMusicVolumeControl()
        }, progress = if (!withProgress) null else ({
            Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                SystemMusicVolumeControl()
                MusicM2Progress(player, track, false, scrub, Modifier.weight(1f), mini = true)
            }
        }))
}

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
private fun SystemMusicVolumeControl() {
    val context = LocalContext.current.applicationContext
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var expanded by remember { mutableStateOf(false) }
    Box {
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
            MusicMiniPlayerBar(Modifier.fillMaxWidth().height(player.miniBarHeight), remember { mutableFloatStateOf(0f) },
                maxWidth, 0.dp, reader = true)
        }
    }
}
