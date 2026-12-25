package com.iduanju.jiebudiao.ui.tv.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.PipHost
import com.iduanju.jiebudiao.ui.player.DanmakuOverlay
import com.iduanju.jiebudiao.ui.player.PlayerPrefs
import com.iduanju.jiebudiao.ui.player.PlayerSession
import com.iduanju.jiebudiao.ui.tv.TvRoutes
import com.iduanju.jiebudiao.ui.tv.components.LocalTvOverlayHost
import com.iduanju.jiebudiao.ui.tv.components.TvOverlayHost
import com.iduanju.jiebudiao.ui.tv.components.TvButton
import com.iduanju.jiebudiao.ui.tv.components.TvButtonTone
import com.iduanju.jiebudiao.ui.tv.theme.TvDimens
import com.iduanju.jiebudiao.ui.tv.focus.LocalTvRegistry
import com.iduanju.jiebudiao.ui.tv.focus.LocalTvToast
import com.iduanju.jiebudiao.ui.tv.focus.TvPage
import com.iduanju.jiebudiao.ui.tv.focus.TvPageBack
import com.iduanju.jiebudiao.ui.tv.focus.TvPageKeys
import com.iduanju.jiebudiao.ui.tv.focus.TvToast
import kotlinx.coroutines.delay

private const val RETRY_KEY = "player:retry"
private const val TOGGLE_KEY = "player:toggle"

internal fun tvPlayerCanResolve(inPip: Boolean, backgroundPlay: Boolean, lifecycleStarted: Boolean): Boolean =
    inPip || backgroundPlay || lifecycleStarted

/**
 * 电视端播放页：复用 PlayerSession（加载、线路、续播与进度记录），只重写控件层。
 * 按键分流见 [TvPlayerKeys]；返回键先收起控件，再按一次退出。
 */
@Composable
fun TvPlayerScreen(seriesId: String, startEp: Int, lineId: String? = null) {
    val ctx = LocalContext.current
    val registry = LocalTvRegistry.current
    val scope = rememberCoroutineScope()
    val session = remember(seriesId, startEp, lineId) {
        PlayerSession(ctx.applicationContext, seriesId, startEp, null, scope, startLineId = lineId, tvPlayback = true)
    }
    val keys = remember(session) { TvPlayerKeys(session, registry) }
    val host = LocalTvOverlayHost.current
    val toast = LocalTvToast.current
    val panels = remember(host, session) { TvPlayerPanels(host, session) }
    DisposableEffect(panels) { onDispose { panels.close() } }
    val prefsContext = ctx.applicationContext
    var danmaku by remember(prefsContext) { mutableStateOf(PlayerPrefs.getDanmaku(prefsContext)) }
    val toggleDanmaku: () -> Unit = {
        danmaku = !danmaku
        PlayerPrefs.setDanmaku(prefsContext, danmaku)
    }
    val handlers = playerHandlers(
        session = session,
        toast = toast,
        panels = panels,
        onDanmaku = toggleDanmaku,
        onDanmakuSettings = {
            panels.danmaku(
                isEnabled = { danmaku },
                onToggleEnabled = toggleDanmaku,
                onToast = toast::show,
            )
        },
    )
    PlayerLifecycle(session)
    PlayerChromeTiming(keys, session, host)
    ResumeNotice(session, startEp, toast)
    // Let the overlay own navigation; otherwise a stale seek focus can consume Left/Right.
    TvPageKeys { !host.isShowing && keys.handleKey(it) }
    TvPageBack { keys.handleBack() }
    TvPlayerStage(seriesId, startEp, session, keys, danmaku, panels.isDanmakuPanelOpen, handlers)
}

@Composable
private fun TvPlayerStage(
    seriesId: String,
    startEp: Int,
    session: PlayerSession,
    keys: TvPlayerKeys,
    danmaku: Boolean,
    danmakuPreview: Boolean,
    handlers: TvPlayerHandlers,
) {
    val registry = LocalTvRegistry.current
    val error = session.error
    val host = LocalTvOverlayHost.current
    TvPage(routeKey = "${TvRoutes.PLAYER}/$seriesId/$startEp", modifier = Modifier.fillMaxSize(), initialFocus = { TOGGLE_KEY }) {
        LaunchedEffect(error != null) {
            if (!host.isShowing && (error != null || keys.isChromeVisible)) {
                keys.showChrome()
                registry.requestFocus(if (error != null) RETRY_KEY else TOGGLE_KEY)
            }
        }
        Box(
            Modifier.fillMaxSize().background(Color.Black).pointerInput(keys, host) {
                detectTapGestures {
                    if (!host.isShowing && session.error == null) {
                        if (keys.isChromeVisible) keys.hideChrome() else keys.showChrome()
                    }
                }
            },
        ) {
            TvPlayerSurface(session)
            if (error != null) {
                TvPlaybackError(session, error, Modifier.align(Alignment.Center))
            } else {
                if (danmaku || danmakuPreview) TvPlayerDanmaku(session, danmaku, previewActive = danmakuPreview)
                // A dedicated stage target keeps the root remote dispatcher connected without hidden buttons.
                val stageFocus = remember { FocusRequester() }
                if (!keys.isChromeVisible) {
                    Box(Modifier.size(1.dp).focusRequester(stageFocus).focusTarget())
                }
                if (keys.isChromeVisible) {
                    TvPlayerChrome(session, handlers, danmakuEnabled = danmaku, hasOverlay = host.isShowing)
                }
                // Restart focus recovery when the seek target enters or leaves the chrome, not on each clock tick.
                val canSeek = session.clock.dur > 0L
                LaunchedEffect(keys.isChromeVisible, host.isShowing, canSeek) {
                    if (host.isShowing) return@LaunchedEffect
                    if (keys.isChromeVisible) {
                        val preferred = keys.takeChromeFocus()
                        val current = registry.currentKey
                        if (preferred != null || current == null || (!canSeek && current == SEEK_KEY)) {
                            val target = preferred ?: keys.lastChromeFocus
                            if ((!canSeek && target == SEEK_KEY) || !registry.requestFocus(target)) {
                                registry.requestFocus(TOGGLE_KEY)
                            }
                        }
                    } else {
                        stageFocus.requestFocus()
                    }
                }
                val status = session.status.ifEmpty { if (session.buffering || !session.firstFrame) "缓冲中…" else "" }
                if (status.isNotEmpty()) {
                    Text(status, color = Color.White, fontSize = TvDimens.textBody, modifier = Modifier.align(Alignment.Center))
                }
            }
        }
    }
}

@Composable
private fun TvPlaybackError(session: PlayerSession, message: String, modifier: Modifier) {
    Column(
        modifier.padding(horizontal = TvDimens.safeX),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TvDimens.spaceMd),
    ) {
        Text("播放失败", color = Color.White, fontSize = TvDimens.textTitle)
        Text(message, color = Color.White, fontSize = TvDimens.textBody)
        Row(horizontalArrangement = Arrangement.spacedBy(TvDimens.spaceMd)) {
            TvButton(key = RETRY_KEY, text = "重试", tone = TvButtonTone.Primary, onClick = session::retry)
            if (session.canSwitchSource) {
                TvButton(key = "player:switch-source", text = "换线路", onClick = session::switchSource)
            }
        }
    }
}

/** 从记录位置续播时提示「已从 mm:ss 继续播放第 N 集」（原型 handleMetadata）。 */
@Composable
private fun ResumeNotice(session: PlayerSession, startEp: Int, toast: TvToast) {
    val progress = remember(session.seriesId) { IdjApp.instance.library.progress(session.seriesId) }
    val shouldResume = remember(progress) { com.iduanju.jiebudiao.ui.tv.shouldResumeAt(progress, startEp) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(session.firstFrame) {
        if (!shouldResume || shown || !session.firstFrame || progress == null) return@LaunchedEffect
        shown = true
        toast.show("已从 ${com.iduanju.jiebudiao.ui.tv.formatSeconds(progress.seconds)} 继续播放第 ${startEp} 集")
    }
}

@Composable
private fun PlayerLifecycle(session: PlayerSession) {
    val ctx = LocalContext.current.applicationContext
    val owner = LocalLifecycleOwner.current
    val activity = LocalContext.current.findActivity()
    DisposableEffect(session, owner) {
        session.inForeground = {
            val inPip = PipHost.isInPip.value ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity?.isInPictureInPictureMode == true)
            tvPlayerCanResolve(
                inPip = inPip,
                backgroundPlay = PlayerPrefs.getBackgroundPlay(ctx),
                lifecycleStarted = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
            )
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    val inPip = PipHost.isInPip.value ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity?.isInPictureInPictureMode == true)
                    if (!inPip && !PlayerPrefs.getBackgroundPlay(ctx)) {
                        session.player.playWhenReady = false
                        session.player.pause()
                    }
                }
                Lifecycle.Event.ON_RESUME -> session.syncPlayingState()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        session.start()
        onDispose {
            owner.lifecycle.removeObserver(observer)
            session.release()
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.findActivity()
    else -> null
}

/** 控件 5 秒无操作后自动隐藏；暂停中或有弹层打开时不隐藏。 */
@Composable
private fun PlayerChromeTiming(keys: TvPlayerKeys, session: PlayerSession, host: TvOverlayHost) {
    LaunchedEffect(keys.isChromeVisible, keys.actionTick, session.playing, session.error, host.isShowing) {
        if (!keys.isChromeVisible || !session.playing || session.error != null || host.isShowing) return@LaunchedEffect
        delay(CHROME_HIDE_MS)
        keys.hideChrome()
    }
}

@Composable
private fun playerHandlers(
    session: PlayerSession,
    toast: TvToast,
    panels: TvPlayerPanels,
    onDanmaku: () -> Unit,
    onDanmakuSettings: () -> Unit,
): TvPlayerHandlers {
    val lib = IdjApp.instance.library
    return TvPlayerHandlers(
        onEpisodes = panels::episodes,
        onSpeed = panels::speed,
        onQuality = panels::quality,
        onDanmaku = onDanmaku,
        onDanmakuSettings = onDanmakuSettings,
        onFavorite = {
            val detail = session.detail
            val added = !lib.isFavorite(session.seriesId)
            lib.toggleFavorite(session.seriesId, detail?.title.orEmpty(), detail?.cover.orEmpty())
            toast.show(if (added) "已收藏《${detail?.title.orEmpty()}》" else "已移出收藏")
        },
    )
}

/** Same sources, filtering, settings and Media3 clock as the phone player. */
@Composable
private fun TvPlayerDanmaku(session: PlayerSession, enabled: Boolean, previewActive: Boolean = false) {
    val episode = session.episode
    val live = session.liveDanmaku
    if (session.channelList && (!session.danmakuCapable || PipHost.isInPip.value)) return
    if (!previewActive && (!session.danmakuCapable || episode == null || episode.vid.isBlank())) return
    val externalUrl = session.danmakuUrl
    // A line can supply a different comment source even for the same episode.
    val vodKey = if (live == null) Triple(episode?.vid.orEmpty(), externalUrl, session.stream?.lan) else null
    androidx.compose.runtime.key(session.seriesId, vodKey) {
        DanmakuOverlay(
            player = session.player,
            seriesId = session.seriesId,
            vid = episode?.vid.orEmpty(),
            laneTop = 44.dp,
            bottomLimit = 110.dp,
            previewActive = previewActive,
            liveConfig = live,
            liveEnabled = enabled,
            externalUrl = externalUrl,
            externalLan = session.stream?.lan ?: true,
            externalEndpointPluginId = session.endpointPluginId,
            playing = session.playing,
        ) { android.util.Log.i("IDJ", "TV danmaku: $it") }
    }
}

/** 视频表面：media3 PlayerView 铺满，不使用自带控件。 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun TvPlayerSurface(session: PlayerSession) {
    AndroidView(
        factory = { ctx ->
            // Keep the video in the same window composition as the Compose menus.
            (android.view.LayoutInflater.from(ctx).inflate(com.iduanju.jiebudiao.R.layout.player_texture_view, null) as PlayerView).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                // 遥控器按键全部由 Compose 侧分发：视频表面与其子视图都不参与 Android 的 View 焦点
                isFocusable = false
                isFocusableInTouchMode = false
                descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                player = session.player
            }
        },
        update = { view -> session.videoAspect; if (view.player !== session.player) view.player = session.player },
        onRelease = { it.player = null },
        modifier = Modifier.fillMaxSize(),
    )
}
