package com.iduanju.jiebudiao.music

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjColors
import com.iduanju.jiebudiao.ui.theme.ProvideColors
import com.iduanju.jiebudiao.ui.theme.homeSkin

internal enum class PlayerSheet { Signal, Effects, Sources, Queue, Sleep }

@Composable
internal fun AudioPlayerOverlay(
    visible: Boolean, mediaKey: String?, onDismiss: () -> Unit, onDismissDragProgress: (Float) -> Unit,
    colors: IdjColors,
    content: @Composable () -> Unit,
) {
    val ctx = LocalContext.current
    val dark = colors.dark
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

    ProvideColors(colors) {
        AudioPlayerSurface(visible, mediaKey, onDismiss, onDismissDragProgress, content)
    }
}

@Composable
fun MusicNowPlayingOverlay(onDismissDragProgress: (Float) -> Unit = {}) {
    val player = IdjApp.instance.musicPlayer
    val store = IdjApp.instance.musicStore
    val track = player.currentTrack
    AudioPlayerOverlay(player.showFullPlayer && track != null, track?.let { "music-${it.id}" },
        { player.showFullPlayer = false }, onDismissDragProgress, homeSkin.music) {
        if (track == null) return@AudioPlayerOverlay
        var sheet by remember { mutableStateOf<PlayerSheet?>(null) }
        val close = { sheet = null }
        NowPlayingContent(player, store, track) { sheet = it }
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
