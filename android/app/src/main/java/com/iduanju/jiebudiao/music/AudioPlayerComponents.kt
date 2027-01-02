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
import androidx.compose.ui.zIndex
import com.iduanju.jiebudiao.ui.CompactDockHeight
import com.iduanju.jiebudiao.ui.components.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Shared expansion, predictive back and drag-dismiss surface for music and spoken audio. */
@Composable
internal fun AudioPlayerSurface(
    visible: Boolean,
    mediaKey: String?,
    onDismiss: () -> Unit,
    onDismissDragProgress: (Float) -> Unit,
    content: @Composable () -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var returnJob by remember { mutableStateOf<Job?>(null) }
    val predictiveBackProgress = remember { Animatable(0f) }
    val range = with(density) { 280.dp.toPx() }
    val threshold = with(density) { 58.dp.toPx() }
    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = visible
    val dismiss by rememberUpdatedState(onDismiss)
    fun dragProgress() = maxOf((dragOffsetY / range).coerceIn(0f, 1f), predictiveBackProgress.value)
    val notifyDrag by rememberUpdatedState(onDismissDragProgress)
    fun settle(speed: Float) {
        returnJob?.cancel()
        returnJob = scope.launch {
            animate(dragOffsetY, 0f, speed, spring(dampingRatio = .82f, stiffness = 420f)) { offset, _ ->
                dragOffsetY = offset.coerceAtLeast(0f)
            }
        }
    }
    fun commitDismiss() {
        notifyDrag(dragProgress())
        dismiss()
    }
    LaunchedEffect(range) {
        snapshotFlow { dragProgress() }.collect { notifyDrag(it) }
    }
    LaunchedEffect(visible) {
        if (!visible) snapshotFlow { visibleState.isIdle }.first { it }
        returnJob?.cancel()
        dragOffsetY = 0f
        predictiveBackProgress.snapTo(0f)
    }
    PredictiveBackHandler(enabled = visible) { progressFlow ->
        try {
            progressFlow.collect { predictiveBackProgress.snapTo(it.progress.coerceIn(0f, 1f)) }
            commitDismiss()
        } catch (_: kotlinx.coroutines.CancellationException) {
            predictiveBackProgress.animateTo(0f, spring(dampingRatio = .82f, stiffness = 420f))
        }
    }
    AnimatedVisibility(
        visibleState = visibleState, modifier = Modifier.fillMaxSize().zIndex(50f),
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
                    translationY = dragOffsetY + predictiveBackProgress.value * range * .28f
                    shape = RoundedCornerShape(corner)
                    clip = corner > 0.dp
                }
            }.continuitySharedBounds("$mediaKey-container").background(IdjThemeColors.bg)
                .pointerInput(mediaKey, reduceMotion, threshold) {
                    val velocity = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = { returnJob?.cancel(); velocity.resetTracking() },
                        onVerticalDrag = { change, amount ->
                            val next = (dragOffsetY + amount).coerceAtLeast(0f)
                            if (next > 0f || dragOffsetY > 0f) {
                                change.consume()
                                velocity.addPosition(change.uptimeMillis, change.position)
                                dragOffsetY = next
                            }
                        },
                        onDragEnd = {
                            val speed = velocity.calculateVelocity().y
                            if (dragOffsetY > threshold || speed > 950f) commitDismiss() else settle(speed)
                        },
                        onDragCancel = { settle(0f) },
                    )
                }) { content() }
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

internal typealias MiniControls = @Composable () -> Unit

/** One capsule implementation; module adapters supply metadata and available actions. */
@Composable
internal fun AudioMiniPlayerBar(
    mediaKey: String, title: String, cover: String,
    onOpen: () -> Unit, onDismiss: () -> Unit, modifier: Modifier,
    collapse: State<Float>, width: Dp, shift: Dp, tag: String,
    scrub: State<AudioScrub?>, duration: Double, format: (Double) -> String = ::fmtSec,
    subtitle: @Composable () -> Unit, actions: @Composable RowScope.(Boolean, Boolean) -> Unit,
    dismissLabel: String = "暂停并关闭播放条",
    progress: (@Composable (MiniControls) -> Unit)? = null,
) {
    val reduced = LocalReduceMotion.current
    val colors = IdjThemeColors
    val compact by remember(collapse) { derivedStateOf { collapse.value > .5f } }
    val timeline = if (compact) null else progress
    val twoLines = with(LocalDensity.current) {
        MusicType.cover.lineHeight.roundToPx() + MusicType.credit.lineHeight.roundToPx() <= CompactDockHeight.roundToPx()
    }
    val available = width - (if (compact) shift else 0.dp) - 48.dp
    var dragX by remember(mediaKey) { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableIntStateOf(0) }
    val slide = animateFloatAsState(dragX, if (dragX != 0f || reduced) snap() else spring(.82f, 440f), label = "miniReturn")
    val dismiss by rememberUpdatedState(onDismiss)
    val controls: MiniControls = {
        Row(Modifier.fillMaxSize().padding(start = 10.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).fillMaxHeight().pointerInput(mediaKey) {
                detectHorizontalDragGestures(onDragEnd = {
                    if (dragX < -widthPx * .35f) dismiss()
                    dragX = 0f
                }, onDragCancel = { dragX = 0f }) { _, amount -> dragX = (dragX + amount).coerceAtMost(0f) }
            }.clickable(onClickLabel = "打开播放器", onClick = onOpen), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Crossfade(cover, Modifier.size(36.dp).continuitySharedElement("$mediaKey-cover"),
                    tween(if (reduced) 0 else 220), label = "miniArtwork") { artwork ->
                    YMCoverImage(artwork, Modifier.fillMaxSize(), isCircle = true)
                }
                Column(Modifier.weight(1f)) {
                    val preview = if (timeline == null) null else scrub.value
                    if (twoLines || preview == null) {
                        Text(title, style = MusicType.cover, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.continuitySharedElement("$mediaKey-title"))
                    }
                    if (preview != null) MiniScrubPreview(preview, duration, format)
                    else if (twoLines) subtitle()
                }
            }
            actions(!compact && available >= 280.dp, available >= 208.dp)
            if (!compact && available >= 328.dp) SystemMusicVolumeControl()
            MiniDismissButton(onDismiss, dismissLabel)
        }
    }
    Box(modifier.testTag("${tag}Player").continuitySharedBounds("$mediaKey-container")
        .onSizeChanged { widthPx = it.width }.graphicsLayer { translationX = slide.value }
        .chromeSurface(colors, mini = true).clipToBounds()) {
        if (timeline == null) controls() else timeline(controls)
    }
}

@Composable
private fun MiniDismissButton(dismiss: () -> Unit, label: String) {
    IconButton(dismiss, Modifier.size(48.dp)) {
        Icon(Icons.Default.Close, label, Modifier.size(19.dp), tint = YMColors.secondary)
    }
}

@Composable
internal fun MiniTransport(
    mediaKey: String, tag: String, canPause: Boolean, loading: Boolean, onToggle: () -> Unit,
    onPrevious: (() -> Unit)?, onNext: (() -> Unit)?, hasPrevious: Boolean = true, hasNext: Boolean = true,
    previousLabel: String = "上一首", nextLabel: String = "下一首",
) {
    val colors = IdjThemeColors
    val previousEnabled = hasPrevious && !loading
    val nextEnabled = hasNext && !loading
    if (onPrevious != null) IconButton(onClick = onPrevious, enabled = previousEnabled,
        modifier = Modifier.size(48.dp).testTag("${tag}Previous")) {
        Icon(Icons.Default.SkipPrevious, previousLabel, Modifier.size(19.dp), tint = if (previousEnabled) colors.text else colors.disabled)
    }
    val label = when {
        loading -> "取消加载"
        canPause -> "暂停"
        else -> "播放"
    }
    AudioPlayPauseButton(canPause, loading, label,
        Modifier.testTag("${tag}Toggle").continuitySharedElement("$mediaKey-play"),
        background = colors.selectionFill, onClick = onToggle)
    if (onNext != null) IconButton(onClick = onNext, enabled = nextEnabled,
        modifier = Modifier.size(48.dp).testTag("${tag}Next")) {
        Icon(Icons.Default.SkipNext, nextLabel, Modifier.size(19.dp), tint = if (nextEnabled) colors.text else colors.disabled)
    }
}

@Composable
internal fun AudioTransport(
    mediaKey: String, compact: Boolean, height: Dp, canPause: Boolean, loading: Boolean, onToggle: () -> Unit,
    onPrevious: () -> Unit, onNext: () -> Unit, hasPrevious: Boolean = true, hasNext: Boolean = true,
    previousLabel: String = "上一首", nextLabel: String = "下一首",
    failed: Boolean = false,
    leading: @Composable RowScope.() -> Unit = {}, trailing: @Composable RowScope.() -> Unit = {},
) {
    val reduced = LocalReduceMotion.current
    val colors = IdjThemeColors
    val ink = colors.text
    val fill = colors.accent
    val onFill = colors.onAccent
    val playSize = (height * .1f).coerceIn(54.dp, 68.dp)
    val modifier = Modifier.padding(top = if (compact) 6.dp else (height * .022f).coerceAtMost(24.dp),
        bottom = if (compact) 12.dp else (height * .03f).coerceAtMost(30.dp))
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        leading()
        IconButton(onClick = onPrevious, enabled = hasPrevious) {
            Icon(Icons.Default.SkipPrevious, previousLabel, Modifier.size(32.dp), tint = if (hasPrevious) ink else colors.disabled)
        }
        Box(Modifier.size(playSize).continuitySharedElement("$mediaKey-play")
            .pressClick(.9f, label = if (loading) "取消加载" else null, onClick = onToggle)
            .spreadShadow(CircleShape, 10.dp, 24.dp, .18f).background(fill, CircleShape), contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = onFill, strokeWidth = 2.5.dp)
            else if (failed) Icon(Icons.Default.Refresh, "重试", Modifier.size(28.dp), tint = onFill)
            else Crossfade(canPause, animationSpec = tween(if (reduced) 0 else 150), label = "transport") { active ->
                Icon(if (active) Icons.Default.Pause else Icons.Default.PlayArrow, if (active) "暂停" else "播放",
                    Modifier.size(30.dp), tint = onFill)
            }
        }
        IconButton(onClick = onNext, enabled = hasNext) {
            Icon(Icons.Default.SkipNext, nextLabel, Modifier.size(32.dp), tint = if (hasNext) ink else colors.disabled)
        }
        trailing()
    }
}
