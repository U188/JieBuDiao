package com.iduanju.jiebudiao.music

import android.app.Activity
import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.LocalAnimatedVisibilityScope
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.components.continuitySharedBounds
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.flow.first

internal enum class PlayerSheet { Signal, Effects, Sources, Queue, Sleep }

@Composable
fun MusicNowPlayingOverlay(
    onDismissDragProgress: (Float) -> Unit = {},
) {
    val player = IdjApp.instance.musicPlayer
    val store = IdjApp.instance.musicStore
    val track = player.currentTrack
    val reduceMotion = LocalReduceMotion.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val dragOffsetY = remember { Animatable(0f) }
    val predictiveBackProgress = remember { Animatable(0f) }
    val dragRangePx = with(density) { 280.dp.toPx() }
    val dismissThresholdPx = with(density) { 58.dp.toPx() / .42f }

    val visible = player.showFullPlayer && track != null
    val visibleState = remember { MutableTransitionState(false) }
    visibleState.targetState = visible

    val ctx = LocalContext.current
    val dark = musicColors.dark
    DisposableEffect(visible, ctx, dark) {
        val window = (ctx as? Activity)?.window
        val ctrl = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val prevLightStatus = ctrl?.isAppearanceLightStatusBars
        val prevLightNav = ctrl?.isAppearanceLightNavigationBars
        val prevContrast = if (Build.VERSION.SDK_INT >= 29) window?.isNavigationBarContrastEnforced else null
        if (visible && window != null && ctrl != null) {
            ctrl.isAppearanceLightStatusBars = !dark
            ctrl.isAppearanceLightNavigationBars = !dark
            if (Build.VERSION.SDK_INT >= 29) {
                window.isNavigationBarContrastEnforced = false
            }
        }
        onDispose {
            if (visible && window != null && ctrl != null) {
                if (prevLightStatus != null) ctrl.isAppearanceLightStatusBars = prevLightStatus
                if (prevLightNav != null) ctrl.isAppearanceLightNavigationBars = prevLightNav
                if (Build.VERSION.SDK_INT >= 29 && prevContrast != null) {
                    window.isNavigationBarContrastEnforced = prevContrast
                }
            }
        }
    }

    // Continuous combined progress across drag & predictive back; drives RootScreen backdrop smoothly on every frame.
    fun dragProgress() = maxOf((dragOffsetY.value / dragRangePx).coerceIn(0f, 1f), predictiveBackProgress.value)
    val notifyDrag by rememberUpdatedState(onDismissDragProgress)
    LaunchedEffect(dragRangePx) {
        snapshotFlow { dragProgress() }.collect { notifyDrag(it) }
    }
    // Reset drag/back state only after the exit transition finishes (or before a fresh open), never before closing.
    LaunchedEffect(visible) {
        if (!visible) snapshotFlow { visibleState.isIdle }.first { it }
        dragOffsetY.snapTo(0f)
        predictiveBackProgress.snapTo(0f)
    }

    // System predictive back drives the exact same 1:1 scale-down (to 0.82f) and underlying page restore.
    PredictiveBackHandler(enabled = visible) { progressFlow ->
        try {
            progressFlow.collect { event ->
                predictiveBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            // Do NOT snap back to 0 before closing; let exit transition continue from the current frame.
            player.showFullPlayer = false
        } catch (_: kotlinx.coroutines.CancellationException) {
            predictiveBackProgress.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 420f))
        }
    }

    // The shared bounds own the expand/collapse geometry. The layer below only follows gestures.
    AnimatedVisibility(
        visibleState = visibleState,
        modifier = Modifier.fillMaxSize().zIndex(50f),
        enter = fadeIn(tween(if (reduceMotion) Motion.REDUCED_FADE else Motion.MEDIUM, easing = Motion.ContinuityEase)),
        exit = Motion.outgoingFade(Motion.EXPAND_FULL, reduceMotion),
    ) {
        if (track == null) return@AnimatedVisibility
        var sheet by remember { mutableStateOf<PlayerSheet?>(null) }
        val close = { sheet = null }
        MusicTheme {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (!reduceMotion) {
                                val progress = dragProgress()
                                val cornerDp = 28.dp * progress
                                scaleX = 1f - .18f * progress
                                scaleY = scaleX
                                translationY = dragOffsetY.value + (predictiveBackProgress.value * dragRangePx * 0.28f)
                                shape = RoundedCornerShape(cornerDp)
                                clip = cornerDp > 0.dp
                            }
                        }
                        .continuitySharedBounds("music-container-${track.id}")
                        .background(IdjThemeColors.bg)
                        .nowPlayingDragDismiss(track.id, reduceMotion, dragOffsetY, scope, dismissThresholdPx) { player.showFullPlayer = false },
                ) {
                    NowPlayingContent(player, store, track) { sheet = it }
                }
            }
            when (sheet) {
                PlayerSheet.Signal -> PlayerSettings(M5Page.Output, close)
                PlayerSheet.Effects -> PlayerSettings(M5Page.Effects, close)
                PlayerSheet.Sources -> {
                    val altsVm: MusicAltsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "music-alts")
                    val findRoutes = { altsVm.load { MusicProviderHub.findAlternatives(track, store.nasTracks, store.cookieMap()) } }
                    DisposableEffect(store.loginFingerprint, store.nasRevision) {
                        findRoutes()
                        onDispose { altsVm.clear() }
                    }
                    NowPlayingAltsDialog(player, track, altsVm.alts, altsVm.loadingAlts, findRoutes, close)
                }
                PlayerSheet.Queue -> MusicM2Queue(player, close)
                PlayerSheet.Sleep -> PlayerSettings(M5Page.Sleep, close)
                null -> Unit
            }
        }
    }
}

@Composable
private fun PlayerSettings(start: M5Page, dismiss: () -> Unit) {
    var stack by rememberSaveable(start) { mutableStateOf(listOf(start)) }
    val pages = rememberSaveableStateHolder()
    val page = stack.last()
    val navigate = LocalNavigate.current
    fun back() {
        if (stack.size == 1) return dismiss()
        pages.removeState(page.name)
        stack = stack.dropLast(1)
    }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CompositionLocalProvider(LocalNavigate provides { route ->
            dismiss()
            IdjApp.instance.musicPlayer.showFullPlayer = false
            navigate(route)
        }) {
            Box(Modifier.fillMaxSize().background(IdjThemeColors.bg).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                pages.SaveableStateProvider(page.name) {
                    MusicM5Detail(page, rememberLazyListState(), LocalLayoutMetrics.current.editorialPadding, 0.dp,
                        open = { target -> if (target != stack.last()) stack = stack + target }, back = ::back)
                }
            }
        }
    }
}
