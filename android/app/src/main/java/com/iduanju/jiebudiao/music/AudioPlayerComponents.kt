package com.iduanju.jiebudiao.music

import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.components.*
import kotlinx.coroutines.flow.first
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
    modifier: Modifier = Modifier,
    background: Color = IdjThemeColors.mediaBase,
    dismissDistance: Dp = 280.dp * .42f,
    content: @Composable BoxScope.() -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val dragOffsetY = remember { Animatable(0f) }
    val predictiveBackProgress = remember { Animatable(0f) }
    val range = with(density) { 280.dp.toPx() }
    val threshold = with(density) { dismissDistance.toPx() }
    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = visible
    val dismiss by rememberUpdatedState(onDismiss)
    fun dragProgress() = maxOf((dragOffsetY.value / range).coerceIn(0f, 1f), predictiveBackProgress.value)
    val notifyDrag by rememberUpdatedState(onDismissDragProgress)
    LaunchedEffect(range) {
        snapshotFlow { dragProgress() }.collect { notifyDrag(it) }
    }
    LaunchedEffect(visible) {
        if (!visible) snapshotFlow { visibleState.isIdle }.first { it }
        dragOffsetY.snapTo(0f)
        predictiveBackProgress.snapTo(0f)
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
        visibleState = visibleState, modifier = modifier,
        enter = fadeIn(tween(if (reduceMotion) Motion.REDUCED_FADE else Motion.MEDIUM, easing = Motion.ContinuityEase)),
        exit = Motion.outgoingFade(Motion.EXPAND_FULL, reduceMotion),
    ) {
        if (mediaKey == null) return@AnimatedVisibility
        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                if (!reduceMotion) {
                    val progress = dragProgress()
                    val corner = 28.dp * progress
                    scaleX = 1f - .18f * progress
                    scaleY = scaleX
                    translationY = dragOffsetY.value + predictiveBackProgress.value * range * .28f
                    shape = RoundedCornerShape(corner)
                    clip = corner > 0.dp
                }
            }.continuitySharedBounds("$mediaKey-container").background(background)
                .pointerInput(mediaKey, reduceMotion, threshold) {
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
                            if (dragOffsetY.value > threshold || speed > 950f) dismiss()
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
    background: Color = Color.Transparent, tint: Color = YMColors.fg, enabled: Boolean = true, onClick: () -> Unit,
) {
    IconButton(onClick, modifier.size(48.dp).semantics { contentDescription = label }, enabled = enabled) {
        Box(Modifier.size(41.dp).background(background, CircleShape), contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator(Modifier.size(15.dp), color = if (background == Color.Transparent) YMColors.accent else tint, strokeWidth = 2.dp)
            else Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, null, Modifier.size(19.dp), tint = tint)
        }
    }
}

/** One capsule implementation; module adapters supply metadata and available actions. */
@Composable
internal fun AudioMiniPlayerBar(
    mediaKey: String, title: String, cover: String,
    onOpen: () -> Unit, onDismiss: () -> Unit, modifier: Modifier,
    tag: String, subtitle: @Composable () -> Unit, actions: @Composable RowScope.() -> Unit,
    progress: (@Composable () -> Unit)? = null,
) {
    val reduced = LocalReduceMotion.current
    val colors = IdjThemeColors
    var dragX by remember(mediaKey) { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(0) }
    val slide = animateFloatAsState(dragX, if (dragX != 0f || reduced) snap() else spring(.82f, 440f), label = "miniReturn")
    val dismiss by rememberUpdatedState(onDismiss)
    Column(modifier.testTag("${tag}Player").continuitySharedBounds("$mediaKey-container")
        .onSizeChanged { width = it.width }.graphicsLayer { translationX = slide.value }
        .chromeSurface(colors, mini = true).clipToBounds()) {
        val rowHeight = if (progress == null) Modifier.fillMaxHeight() else Modifier.height(48.dp)
        Row(Modifier.fillMaxWidth().then(rowHeight).padding(start = 10.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).fillMaxHeight().pointerInput(mediaKey) {
                detectHorizontalDragGestures(onDragEnd = {
                    if (dragX < -width * .35f) dismiss()
                    dragX = 0f
                }, onDragCancel = { dragX = 0f }) { _, amount -> dragX = (dragX + amount).coerceAtMost(0f) }
            }.clickable(onClickLabel = "打开播放器", onClick = onOpen), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Crossfade(cover, Modifier.size(36.dp).continuitySharedElement("$mediaKey-cover"),
                    tween(if (reduced) 0 else 220), label = "miniArtwork") { artwork ->
                    YMCoverImage(artwork, Modifier.fillMaxSize(), isCircle = true)
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MusicType.cover, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.continuitySharedElement("$mediaKey-title"))
                    subtitle()
                }
            }
            actions()
            if (progress == null) MiniDismissButton(onDismiss)
        }
        if (progress != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { progress() }
                MiniDismissButton(onDismiss)
            }
        }
    }
}

@Composable
private fun MiniDismissButton(dismiss: () -> Unit) {
    IconButton(dismiss, Modifier.size(48.dp)) {
        Icon(Icons.Default.Close, "暂停并关闭播放条", Modifier.size(19.dp), tint = YMColors.secondary)
    }
}

@Composable
internal fun MiniTransport(
    mediaKey: String, tag: String, playing: Boolean, loading: Boolean, onToggle: () -> Unit,
    onPrevious: (() -> Unit)?, onNext: (() -> Unit)?, hasPrevious: Boolean = true, hasNext: Boolean = true,
    previousLabel: String = "上一首", nextLabel: String = "下一首", canCancelLoading: Boolean = false,
) {
    if (onPrevious != null) IconButton(onClick = onPrevious, enabled = hasPrevious && !loading,
        modifier = Modifier.size(48.dp).testTag("${tag}Previous")) {
        Icon(Icons.Default.SkipPrevious, previousLabel, Modifier.size(19.dp), tint = YMColors.fg.copy(alpha = if (hasPrevious && !loading) 1f else .35f))
    }
    val label = when {
        loading && canCancelLoading -> "取消加载"
        loading -> "正在加载"
        playing -> "暂停"
        else -> "播放"
    }
    AudioPlayPauseButton(playing, loading, label,
        Modifier.testTag("${tag}Toggle").continuitySharedElement("$mediaKey-play"),
        background = IdjThemeColors.selectionFill, enabled = !loading || canCancelLoading, onClick = onToggle)
    if (onNext != null) IconButton(onClick = onNext, enabled = hasNext && !loading,
        modifier = Modifier.size(48.dp).testTag("${tag}Next")) {
        Icon(Icons.Default.SkipNext, nextLabel, Modifier.size(19.dp), tint = YMColors.fg.copy(alpha = if (hasNext && !loading) 1f else .35f))
    }
}

@Composable
internal fun AudioTransport(
    mediaKey: String, playing: Boolean, loading: Boolean, onToggle: () -> Unit,
    onPrevious: () -> Unit, onNext: () -> Unit, hasPrevious: Boolean = true, hasNext: Boolean = true,
    previousLabel: String = "上一首", nextLabel: String = "下一首",
    modifier: Modifier = Modifier, playSize: Dp = 64.dp, failed: Boolean = false, canCancelLoading: Boolean = false,
    ink: Color = Color.White, fill: Color = Color.White, onFill: Color = Color.Black,
    leading: @Composable RowScope.() -> Unit = {}, trailing: @Composable RowScope.() -> Unit = {},
) {
    val reduced = LocalReduceMotion.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        leading()
        IconButton(onClick = onPrevious, enabled = hasPrevious) {
            Icon(Icons.Default.SkipPrevious, previousLabel, Modifier.size(32.dp), tint = if (hasPrevious) ink else ink.copy(alpha = .35f))
        }
        Box(Modifier.size(playSize).continuitySharedElement("$mediaKey-play")
            .pressClick(.9f, enabled = !loading || canCancelLoading,
                label = if (!loading) null else if (canCancelLoading) "取消加载" else "正在加载", onClick = onToggle)
            .spreadShadow(CircleShape, 10.dp, 24.dp, .18f).background(fill, CircleShape), contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = onFill, strokeWidth = 2.5.dp)
            else if (failed) Icon(Icons.Default.Refresh, "重试", Modifier.size(28.dp), tint = onFill)
            else Crossfade(playing, animationSpec = tween(if (reduced) 0 else 150), label = "transport") { active ->
                Icon(if (active) Icons.Default.Pause else Icons.Default.PlayArrow, if (active) "暂停" else "播放",
                    Modifier.size(30.dp), tint = onFill)
            }
        }
        IconButton(onClick = onNext, enabled = hasNext) {
            Icon(Icons.Default.SkipNext, nextLabel, Modifier.size(32.dp), tint = if (hasNext) ink else ink.copy(alpha = .35f))
        }
        trailing()
    }
}
