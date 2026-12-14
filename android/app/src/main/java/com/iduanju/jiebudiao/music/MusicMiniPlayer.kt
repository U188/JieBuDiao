package com.iduanju.jiebudiao.music

import androidx.lifecycle.viewModelScope

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.iduanju.jiebudiao.ui.components.DesignTokens
import com.iduanju.jiebudiao.ui.components.BlurredCover
import com.iduanju.jiebudiao.ui.components.DoodleCrayonWave
import com.iduanju.jiebudiao.ui.components.DoodleSparkle
import com.iduanju.jiebudiao.ui.components.LocalAnimatedVisibilityScope
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.components.continuitySharedBounds
import com.iduanju.jiebudiao.ui.components.continuitySharedElement
import com.iduanju.jiebudiao.ui.components.ymDashedRim
import com.iduanju.jiebudiao.ui.components.ymDockSurface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt


/** Mini player bars split out of MusicNowPlayingViews.kt; no behaviour change. */
// ── Global 54dp Floating Circular-Art Mini Player Bar ───────────────────────────────────────────────

@Composable
fun MusicMiniPlayerBar(modifier: Modifier = Modifier) {
    val player = IdjApp.instance.musicPlayer
    val track = player.currentTrack ?: return
    if (player.miniBarDismissed) return

    var dragX by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = modifier
            .continuitySharedBounds("music-container-${track.id}")
            .graphicsLayer { translationX = dragX }
            .ymDockSurface(CircleShape, shadowElevation = 14.dp)
            .pointerInput(track.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (dragX < -160f) player.dismissMiniBar()
                        dragX = 0f
                    },
                    onDragCancel = { dragX = 0f },
                ) { _, amount ->
                    dragX = (dragX + amount).coerceAtMost(0f)
                }
            }
            .padding(start = 8.dp, end = 10.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(
            Modifier.fillMaxWidth().height(54.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
        Row(
            Modifier.weight(1f).clickable { player.showFullPlayer = true },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box {
                YMCoverImage(
                    track.coverURL,
                    Modifier
                        .continuitySharedElement("music-cover-${track.id}")
                        .size(40.dp)
                        .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                    isCircle = true,
                )
                if (player.isPlaying) {
                    Box(Modifier.align(Alignment.BottomEnd).size(9.dp).clip(CircleShape).background(YMColors.Lime).border(1.5.dp, Color(0xFF0A0A0C), CircleShape))
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = YMColors.fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.continuitySharedElement("music-title-${track.id}"),
                )
                Text("${track.artist} · ${track.sourceDisplayLabel}", fontSize = 11.sp, color = YMColors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = { player.previousTrack() }, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Filled.SkipPrevious, "上一首", tint = YMColors.fg.copy(alpha = 0.85f), modifier = Modifier.size(20.dp))
        }
        if (player.isLoading) {
            CircularProgressIndicator(Modifier.size(18.dp), color = YMColors.accent, strokeWidth = 2.dp)
        } else {
            IconButton(
                onClick = { player.togglePlayPause() },
                modifier = Modifier.size(34.dp).continuitySharedElement("music-play-${track.id}"),
            ) {
                Icon(if (player.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "播放/暂停", tint = YMColors.fg)
            }
        }
        IconButton(onClick = { player.nextTrack() }, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Filled.SkipNext, "下一首", tint = YMColors.fg.copy(alpha = 0.85f), modifier = Modifier.size(20.dp))
        }
        SystemMusicVolumeControl()
        }
        MiniPlayerSeekBar(player = player, trackId = track.id)
    }
}

@Composable
private fun MiniPlayerSeekBar(player: MusicPlayerController, trackId: String) {
    var dragging by remember(trackId) { mutableStateOf(false) }
    var dragValue by remember(trackId) { mutableFloatStateOf(0f) }
    val duration = player.duration
    val seekState = miniSeekState(player.currentTime, duration, dragValue.takeIf { dragging })
    Slider(
        value = seekState.progress,
        onValueChange = { if (seekState.enabled) { dragging = true; dragValue = it } },
        onValueChangeFinished = {
            if (dragging) miniSeekState(player.currentTime, player.duration, dragValue).seekSeconds?.let(player::seekTo)
            dragging = false
        },
        enabled = seekState.enabled,
        modifier = Modifier.fillMaxWidth().height(20.dp).padding(horizontal = 16.dp),
        colors = SliderDefaults.colors(thumbColor = YMColors.accent, activeTrackColor = YMColors.accent),
    )
}

/** Reads and writes Android's STREAM_MUSIC volume; independent of player gain and route monitoring. */
@Composable
private fun SystemMusicVolumeControl() {
    val context = LocalContext.current.applicationContext
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var current by remember { mutableIntStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    val maximum = remember(audioManager) { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var expanded by remember { mutableStateOf(false) }
    DisposableEffect(context, audioManager) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) == AudioManager.STREAM_MUSIC || intent?.action == "android.media.VOLUME_CHANGED_ACTION") {
                    current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                }
            }
        }
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") context.registerReceiver(receiver, filter)
        current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    LaunchedEffect(audioManager) {
        while (true) {
            current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            delay(500)
        }
    }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Filled.GraphicEq, "系统媒体音量", tint = YMColors.secondary, modifier = Modifier.size(19.dp))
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
