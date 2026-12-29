package com.iduanju.jiebudiao.music

import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.*
import kotlinx.coroutines.launch

@Composable
internal fun YMDoodleCoverHalo(coverURL: String, isPlaying: Boolean, size: Dp, coverModifier: Modifier) {
    YMCoverImage(coverURL, coverModifier.size(size), corner = 14.dp)
}

/** Shared expansion, predictive back and drag-dismiss surface for music and spoken audio. */
@Composable
internal fun AudioPlayerSurface(
    visible: Boolean,
    mediaKey: String?,
    onDismiss: () -> Unit,
    onDismissDragProgress: (Float) -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val dragOffsetY = remember { Animatable(0f) }
    val predictiveBackProgress = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { 280.dp.toPx() }.coerceAtLeast(1f)
    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = visible
    val dismiss by rememberUpdatedState(onDismiss)
    val currentCombinedProgress by remember {
        derivedStateOf { maxOf((dragOffsetY.value / dismissThresholdPx).coerceIn(0f, 1f), predictiveBackProgress.value) }
    }
    LaunchedEffect(currentCombinedProgress) { onDismissDragProgress(currentCombinedProgress) }
    LaunchedEffect(visibleState.currentState, visibleState.targetState) {
        if (!visibleState.currentState && !visibleState.targetState) {
            dragOffsetY.snapTo(0f)
            predictiveBackProgress.snapTo(0f)
            onDismissDragProgress(0f)
        }
    }
    PredictiveBackHandler(enabled = visible) { progressFlow ->
        try {
            progressFlow.collect { predictiveBackProgress.snapTo(it.progress.coerceIn(0f, 1f)) }
            dismiss()
        } catch (_: kotlinx.coroutines.CancellationException) {
            predictiveBackProgress.animateTo(0f, spring(dampingRatio = .82f, stiffness = 420f))
        }
    }
    AnimatedVisibility(
        visibleState = visibleState,
        enter = fadeIn(tween(if (reduceMotion) Motion.REDUCED_FADE else Motion.SHORT, easing = Motion.ContinuityEase)),
        exit = Motion.outgoingFade(Motion.EXPAND_FULL, reduceMotion),
    ) {
        if (mediaKey == null) return@AnimatedVisibility
        val dragProgress = currentCombinedProgress
        val corner = if (reduceMotion) 0.dp else 28.dp * dragProgress
        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                if (!reduceMotion) {
                    scaleX = 1f - .18f * dragProgress
                    scaleY = scaleX
                    translationY = dragOffsetY.value + predictiveBackProgress.value * dismissThresholdPx * .28f
                    shape = RoundedCornerShape(corner)
                    clip = corner > 0.dp
                }
            }.continuitySharedBounds("$mediaKey-container").background(IdjThemeColors.mediaBase)
                .pointerInput(mediaKey, reduceMotion) {
                    val velocity = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = { velocity.resetTracking() },
                        onVerticalDrag = { change, amount ->
                            val next = (dragOffsetY.value + amount).coerceAtLeast(0f)
                            if (next > 0f || dragOffsetY.value > 0f) {
                                change.consume()
                                velocity.addPosition(change.uptimeMillis, change.position)
                                scope.launch { dragOffsetY.snapTo(next) }
                            }
                        },
                        onDragEnd = {
                            val speed = velocity.calculateVelocity().y
                            if (dragOffsetY.value > dismissThresholdPx * .42f || speed > 950f) dismiss()
                            else scope.launch { dragOffsetY.animateTo(0f, spring(dampingRatio = .82f, stiffness = 420f), speed) }
                        },
                        onDragCancel = { scope.launch { dragOffsetY.animateTo(0f, spring(dampingRatio = .82f, stiffness = 420f)) } },
                    )
                }, content = content)
        }
    }
}

@Composable
internal fun AudioFavoriteButton(
    favorite: Boolean, label: String, activeColor: Color = IdjThemeColors.accent,
    inactiveColor: Color = IdjThemeColors.secondary, iconSize: Dp = 22.dp, onClick: () -> Unit,
) {
    IconButton(onClick, Modifier.size(48.dp).semantics { selected = favorite }) {
        Icon(if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, label, Modifier.size(iconSize),
            tint = if (favorite) activeColor else inactiveColor)
    }
}

@Composable
internal fun AudioPlayPauseButton(
    playing: Boolean, loading: Boolean, label: String, modifier: Modifier = Modifier,
    background: Color = Color.Transparent, tint: Color = YMColors.fg, onClick: () -> Unit,
) {
    IconButton(onClick, modifier.size(48.dp).semantics { contentDescription = label }) {
        Box(Modifier.size(41.dp).background(background, CircleShape), contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator(Modifier.size(15.dp), color = if (background == Color.Transparent) YMColors.accent else tint, strokeWidth = 2.dp)
            else Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, Modifier.size(19.dp), tint = tint)
        }
    }
}

/** One capsule implementation; module adapters supply metadata and available actions. */
@Composable
internal fun AudioMiniPlayerBar(
    mediaKey: String, title: String, subtitle: String, cover: String,
    playing: Boolean, loading: Boolean, onOpen: () -> Unit, onToggle: () -> Unit,
    onNext: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier,
    onPrevious: (() -> Unit)? = null, hasPrevious: Boolean = true, hasNext: Boolean = true,
    tag: String = "musicMini", previousLabel: String = "上一首", nextLabel: String = "下一首",
) {
    var dragX by remember(mediaKey) { mutableFloatStateOf(0f) }
    val dismiss by rememberUpdatedState(onDismiss)
    Row(modifier.testTag("${tag}Player").continuitySharedBounds("$mediaKey-container")
        .graphicsLayer { translationX = dragX }.heightIn(min = 48.dp)
        .chromeSurface(IdjThemeColors, mini = true)
        .pointerInput(mediaKey) {
            detectHorizontalDragGestures(onDragEnd = {
                if (dragX < -160f) dismiss()
                dragX = 0f
            }, onDragCancel = { dragX = 0f }) { _, amount -> dragX = (dragX + amount).coerceAtMost(0f) }
        }.padding(start = 8.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).fillMaxHeight().clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box {
                YMCoverImage(cover, Modifier.continuitySharedElement("$mediaKey-cover").size(32.dp)
                    .border(1.dp, Color.White.copy(alpha = .22f), CircleShape), isCircle = true)
                if (playing) Box(Modifier.align(Alignment.BottomEnd).size(9.dp).clip(CircleShape)
                    .background(IdjThemeColors.accent).border(1.5.dp, IdjThemeColors.mediaBase, CircleShape))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MusicType.cover, color = YMColors.fg,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.continuitySharedElement("$mediaKey-title"))
                Text(subtitle, fontSize = 12.sp, lineHeight = 17.sp, color = YMColors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (onPrevious != null) IconButton(onClick = onPrevious, enabled = hasPrevious && !loading,
            modifier = Modifier.size(48.dp).testTag("${tag}Previous")) {
            Icon(Icons.Default.SkipPrevious, previousLabel, Modifier.size(19.dp), tint = YMColors.fg.copy(alpha = if (hasPrevious && !loading) 1f else .35f))
        }
        AudioPlayPauseButton(playing, loading, "播放/暂停",
            Modifier.testTag("${tag}Toggle").continuitySharedElement("$mediaKey-play"), onClick = onToggle)
        IconButton(onClick = onNext, enabled = hasNext && !loading, modifier = Modifier.size(48.dp).testTag("${tag}Next")) {
            Icon(Icons.Default.SkipNext, nextLabel, Modifier.size(19.dp), tint = YMColors.fg.copy(alpha = if (hasNext && !loading) .85f else .35f))
        }
    }
}

@Composable
internal fun AudioTransport(
    mediaKey: String, playing: Boolean, loading: Boolean, onToggle: () -> Unit,
    onPrevious: () -> Unit, onNext: () -> Unit, hasPrevious: Boolean = true, hasNext: Boolean = true,
    previousLabel: String = "上一首", nextLabel: String = "下一首",
    leading: @Composable RowScope.() -> Unit = {}, trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        leading()
        IconButton(onClick = onPrevious, enabled = hasPrevious && !loading) {
            Icon(Icons.Default.SkipPrevious, previousLabel, tint = Color.White.copy(alpha = if (hasPrevious && !loading) 1f else .35f), modifier = Modifier.size(34.dp))
        }
        Box(Modifier.size(64.dp).continuitySharedElement("$mediaKey-play").clip(CircleShape).background(Color.White)
            .clickable(role = Role.Button, onClick = onToggle), contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = Color.Black, strokeWidth = 2.5.dp)
            else Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "播放/暂停", tint = Color.Black, modifier = Modifier.size(32.dp))
        }
        IconButton(onClick = onNext, enabled = hasNext && !loading) {
            Icon(Icons.Default.SkipNext, nextLabel, tint = Color.White.copy(alpha = if (hasNext && !loading) 1f else .35f), modifier = Modifier.size(34.dp))
        }
        trailing()
    }
}

@Composable
internal fun AudioScrubber(mediaKey: String, position: () -> Double, duration: () -> Double, onSeek: (Double) -> Unit, enabled: Boolean = true) {
    val total = duration().coerceAtLeast(0.0)
    var drag by remember(mediaKey) { mutableStateOf<Float?>(null) }
    val fraction = drag ?: (position() / total.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)
    fun time(seconds: Double): String {
        val s = seconds.toLong().coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }
    Column(Modifier.fillMaxWidth()) {
        Slider(value = fraction, onValueChange = { drag = it }, enabled = enabled && total > 0,
            onValueChangeFinished = { drag?.let { onSeek(it * total) }; drag = null },
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = IdjThemeColors.ornamentGold, inactiveTrackColor = Color.White.copy(alpha = .22f)))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(time(if (drag != null) fraction * total else position()), fontSize = 11.sp, color = Color.White.copy(alpha = .6f))
            Text(time(total), fontSize = 11.sp, color = Color.White.copy(alpha = .6f))
        }
    }
}
