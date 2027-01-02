package com.iduanju.jiebudiao.ui.player

import android.app.Activity
import android.os.Bundle
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.BuildConfig
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.inPipMode
import com.iduanju.jiebudiao.ui.UiEvidence
import com.iduanju.jiebudiao.ui.components.DS
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.components.MiniButton
import com.iduanju.jiebudiao.ui.components.GlassBackdropState
import com.iduanju.jiebudiao.ui.components.GlassLoadingBar
import com.iduanju.jiebudiao.ui.theme.mediaColors
import com.iduanju.jiebudiao.ui.theme.mediaSkin
import com.iduanju.jiebudiao.ui.theme.homeSkin
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.ProvideColors
import kotlinx.coroutines.delay

/**
 * The player of the app: short drama, long video, TVBox VOD, TVBox live and (with [queue]) novel video books.
 *
 * [startEp] is the episode number (`HGEpisode.ep`), the channel number of live lists. Playback itself lives in
 * [PlayerSession], which survives recompositions and rotation; this composable only lays out surface, gestures, chrome
 * and panels and never reads the clock, so playback ticks do not recompose it.
 */
@Composable
fun PlayerScreen(seriesId: String, startEp: Int, onBack: () -> Unit, queue: VideoQueueSession? = null, onSwitchSeries: (String) -> Unit = {}, forceStartFromBeginning: Boolean = false, startLineId: String? = null) {
    if (IdjApp.instance.rememberLibrary() == null) return GlassLoadingBar()
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val scope = rememberCoroutineScope()
    val metrics = LocalLayoutMetrics.current
    val dims = remember(metrics) { PlayerDimens(metrics) }
    val inPip = activity.inPipMode()

    val session = if (queue == null) {
        rememberVideoSession(ctx.applicationContext, seriesId, startEp, scope, startLineId, fromBeginning = forceStartFromBeginning)
    } else remember(seriesId, queue.player) {
        PlayerSession(ctx.applicationContext, seriesId, startEp, queue, scope, startLineId = startLineId)
    }
    val ui = remember(seriesId) { PlayerUi(ctx.applicationContext) }
    val enhance = remember(session) { EnhanceState(ctx.applicationContext, session) }
    val nextDrama = remember(session) { NextDramaController(ctx.applicationContext, session) }
    val hud = remember { GestureHud() }
    val seekPreview = remember(session, session.episode?.vid, dims.landscape, inPip) { SeekPreviewState() }
    val cast = remember(session, session.episode, session.replay, scope, ctx) { DlnaCastState(ctx, session, scope) }
    val pip = remember(session, activity) { PlayerPip(ctx, activity, session, ui) }
    val switchSeries by rememberUpdatedState(onSwitchSeries)
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val musicPlayer = IdjApp.instance.existingMusicPlayer
    DisposableEffect(musicPlayer) {
        musicPlayer?.enterImmersive("video")
        onDispose { musicPlayer?.leaveImmersive("video") }
    }
    DisposableEffect(session, lifecycleOwner, activity) {
        session.beforePrepare = { enhance.sync(activity); enhance.install() }
        session.onEffectFailure = { enhance.onFailure() }
        session.onFinalEnded = { nextDrama.onFinalEnded() }
        session.hasSurface = { enhance.textureView?.isAvailable == true }
        session.isVisible = {
            activity.inPipMode() || lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        }
        nextDrama.onSwitchSeries = { switchSeries(it) }
        session.start()
        onDispose { session.release() }
    }
    DisposableEffect(cast) { onDispose { cast.dispose() } }
    LaunchedEffect(queue?.index, queue?.loading, queue?.failure, queue?.detail) { queue?.let(session::onQueue) }
    LaunchedEffect(session.fixture) {
        if (!session.fixture) return@LaunchedEffect
        if (UiEvidence.landscape) setLandscape(activity, ui, true)
        if (UiEvidence.switchEpisode) { delay(6_000); session.next() }
    }

    val label = rememberEpisodeLabel(session, startEp)
    DisposableEffect(lifecycleOwner, session, activity) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    val pipNow = activity.inPipMode()
                    if (!pipNow) session.pauseForBackground()
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> session.syncPlayingState()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(session, inPip) {
        if (!inPip) {
            if (!session.inForeground()) session.pauseForBackground()
            session.syncPlayingState()
        }
    }
    PlayerWindowEffects(session, ui, enhance, activity, ctx, dims.landscape, dims.tablet)
    pip.Effects(inPip)
    nextDrama.Effects(paused = ui.panel != null)

    // First-frame handoff never outlives two seconds.
    LaunchedEffect(session.handoff) { if (session.handoff != null) { delay(2_000); session.handoff = null } }
    val scrubbing by remember(seekPreview) { derivedStateOf { seekPreview.active } }
    SideEffect { session.skip.scrubbing = scrubbing }
    LaunchedEffect(session.skip.notice, session.firstFrame) {
        if (session.skip.notice != null && session.firstFrame) {
            delay(4_000)
            session.skip.notice = null
        }
    }
    LaunchedEffect(ui.showChrome, session.playing, ui.panel, scrubbing, ui.channelDrawer, session.skip.editing) {
        if (ui.showChrome && session.playing && ui.panel == null && !scrubbing && !ui.channelDrawer && session.skip.editing == null && !(BuildConfig.DEBUG && UiEvidence.keepChrome)) { delay(4_000); ui.showChrome = false }
    }
    // Leaving landscape closes the drawer; the panel takes over in portrait.
    LaunchedEffect(dims.landscape) { if (!dims.landscape) ui.channelDrawer = false }
    // Live streams do not expose playback speed controls.
    LaunchedEffect(session.live) { if (session.live && ui.panel == PlayerPanel.Speed) ui.panel = null }

    val padCapable = !inPip && dims.tablet && dims.landscape && metrics.widthDp >= 840 && !session.channelList && isPortraitMedia(session) && session.detail != null
    val palette = if (session.shuttle) homeSkin.base else mediaColors
    ProvideColors(palette) {
        Row(Modifier.fillMaxSize().background(Color.Black)) {
            PlayerStage(session, ui, enhance, nextDrama, hud, seekPreview, cast, dims, inPip, label, activity, padCapable, onBack, { pip.enter() }, onSwitchSeries, {
                val text = if (session.channelList) session.episode?.title.orEmpty() else session.detail?.title.orEmpty()
                if (text.isNotEmpty()) {
                    // 泛型 getSystemService(Class) 是 API 23 才有的，Android 5 上要用字符串版本
                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("title", text))
                    session.hint = if (session.channelList) "已复制频道名" else "已复制剧名"
                }
            }, Modifier.weight(1f).fillMaxHeight())
            if (padCapable && ui.padDrawerOpen) PadDrawer(session, ui, onSwitchSeries)
        }
    }
}

@Composable
internal fun rememberVideoSession(
    context: android.content.Context, seriesId: String, startEp: Int, scope: kotlinx.coroutines.CoroutineScope,
    lineId: String?, tvPlayback: Boolean = false, fromBeginning: Boolean = false,
): PlayerSession {
    fun create(saved: Bundle?) = PlayerSession(
        context, seriesId, saved?.getInt("episode", startEp) ?: startEp, null, scope,
        startLineId = saved?.getString("line") ?: lineId, tvPlayback = tvPlayback,
        forceStartFromBeginning = fromBeginning,
        restoredPaused = saved?.getBoolean("paused") == true,
        restoredPosition = saved?.getLong("position", -1L)?.takeIf { it >= 0 },
        restoredHistoryDeletion = saved?.getLong("historyDeletion"),
    )
    return rememberSaveable(seriesId, startEp, lineId, fromBeginning, tvPlayback, saver = Saver<PlayerSession, Bundle>(
        save = { it.savePlayback().apply {
            putInt("requestedEpisode", startEp)
            putString("requestedLine", lineId)
            putBoolean("fromBeginning", fromBeginning)
            putBoolean("tvPlayback", tvPlayback)
        } },
        restore = { saved ->
            if (saved.getString("series") == seriesId && saved.getInt("requestedEpisode", -1) == startEp &&
                saved.getString("requestedLine") == lineId && saved.getBoolean("fromBeginning") == fromBeginning &&
                saved.getBoolean("tvPlayback") == tvPlayback) create(saved) else null
        },
    )) { create(null) }
}

@Composable
private fun PlayerStage(
    session: PlayerSession, ui: PlayerUi, enhance: EnhanceState, nextDrama: NextDramaController, hud: GestureHud, seekPreview: SeekPreviewState, cast: DlnaCastState, dims: PlayerDimens,
    inPip: Boolean, label: String, activity: Activity?, padCapable: Boolean, onBack: () -> Unit, onPip: () -> Unit, onSwitchSeries: (String) -> Unit, onCopyTitle: () -> Unit, modifier: Modifier,
) {
    BoxWithConstraints(modifier.background(Color.Black).clipToBounds()) {
        val aspect = if (constraints.maxHeight > 0) constraints.maxWidth.toFloat() / constraints.maxHeight else 0.5625f
        val height = constraints.maxHeight.toFloat()
        // Never wrap live video + danmaku in a full-screen offscreen backdrop; player chrome uses smoked translucent surfaces.
        val backdrop: GlassBackdropState? = null
        Box(Modifier.fillMaxSize()) {
            if (padCapable) {
                val haloCover = session.detail?.cover.orEmpty()
                if (haloCover.isNotEmpty()) {
                    com.iduanju.jiebudiao.ui.components.BlurredCover(haloCover, Modifier.fillMaxSize().scale(1.25f), alpha = 0.24f)
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.radialGradient(listOf(Color.Black.copy(0.20f), Color.Black.copy(0.86f))),
                        ),
                    )
                }
            }
            val subtitlesAboveConsole = session.shuttle && !inPip && !ui.locked && ui.showChrome && ui.panel == null && !session.holding
            val subtitleBottom = if (subtitlesAboveConsole && height > 0f) with(LocalDensity.current) {
                val controls = if (dims.landscape) 98.dp else 184.dp
                ((controls.toPx() + WindowInsets.navigationBars.getBottom(this)) / height).coerceIn(.08f, .45f)
            } else .08f
            PlayerSurface(session, ui, enhance, aspect, height, nextDrama, subtitleBottom, Modifier.fillMaxSize())
            DanmakuLayer(session, ui, dims, inPip)
        }
        GestureLayer(session, ui, hud, nextDrama, seekPreview, activity, inPip, dims.landscape, Modifier.fillMaxSize())
        if (inPip) return@BoxWithConstraints

        PlayerStatus(session, backdrop)
        hud.Overlay(true, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = if (dims.landscape) 54.dp else 62.dp))

        val visible = if (session.shuttle) ui.showChrome && ui.panel == null && !session.holding else ui.showChrome || ui.panel != null
        val chromeOn = visible && !ui.locked
        val fade = animateFloatAsState(if (visible) 1f else 0f, DS.panel(), label = "chrome")
        val alpha = { fade.value }
        // Composed only while visible or fading, so a hidden HUD costs nothing.
        val present by remember { derivedStateOf { fade.value > 0.005f } }
        val scrubbing by remember(seekPreview) { derivedStateOf { seekPreview.active } }
        if (present) {
            val locked by rememberUpdatedState(ui.locked)
            val danmakuOpen by rememberUpdatedState(ui.panel == PlayerPanel.Danmaku)
            val bottomAlpha = { if (locked || danmakuOpen) 0f else fade.value }
            ChromeScrims({ if (locked) 0f else fade.value }, if (session.shuttle) null else bottomAlpha, dims)
            if (!ui.locked && !(session.shuttle && scrubbing)) TopBar(session, ui, enhance, dims, label, chromeOn, padCapable, alpha, onBack, onPip, cast.active != null, cast::open)
            if (!ui.locked && ui.panel != PlayerPanel.Danmaku) BottomConsole(
                session, ui, dims, label, chromeOn, seekPreview, backdrop, alpha,
                // A tablet held in landscape has nothing to exit; only offer the toggle where it can act.
                canToggleOrientation = canTogglePlayerOrientation(dims.tablet, dims.landscape, ui.manualLandscape),
                onOrientation = { setLandscape(activity, ui, !dims.landscape, !dims.tablet && isPortraitMedia(session)) },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        // Lock on the left edge (landscape / tablet); while locked it is the only control (kept even if the device
        // rotated to phone portrait while locked, so it can always be undone).
        if ((dims.wide || ui.locked) && ui.panel == null && present) Box(Modifier.align(Alignment.CenterStart).padding(start = dims.pad).graphicsLayer { this.alpha = fade.value }) {
            CircleBtn(if (ui.locked) Icons.Filled.Lock else Icons.Filled.LockOpen, if (ui.locked) "解锁" else "锁屏", ui.showChrome, dims.button, dims.buttonIcon,
                tint = if (!ui.locked) Color.White else if (session.shuttle) mediaSkin.shuttleActive else mediaColors.accent) {
                ui.locked = !ui.locked
                ui.showChrome = true
                session.hint = if (ui.locked) "已锁定屏幕" else "已解锁"
            }
        }
        val ready = session.status.isEmpty() && session.error == null && session.firstFrame
        if (!session.shuttle) CenterTransport(
            session,
            dims,
            ui.showChrome && ready && !session.centerSuppressed && !ui.locked && ui.panel == null && !ui.channelDrawer && !nextDrama.countdownOn && !session.holding,
            backdrop,
            Modifier.align(Alignment.Center),
        )
        // Immersive playback stays completely clean; timeline is shown only when full controls are visible.
        // Floating seek-bar thumbnail above the thumb while scrubbing; draw-only, no touches.
        if (session.shuttle && !ui.locked && ui.panel == null && !session.holding && !scrubbing && !nextDrama.countdownOn) {
            SkipOverlay(session, ui.showChrome, dims.landscape, Modifier.align(Alignment.BottomCenter))
        }
        if (!session.live) SeekPreviewOverlay(state = seekPreview, extractor = session.seekExtractor, durationProvider = { session.clock.dur },
            regionLabel = { target, duration -> if (session.skip.available) session.skip.marks.region(target, duration)?.title else null },
            coverUrl = session.detail?.cover.orEmpty(), portraitVideo = isPortraitMedia(session), shuttle = session.shuttle)
        nextDrama.CountdownCard(!ui.locked, ui.panel != null, backdrop, Modifier.align(Alignment.Center).padding(horizontal = 24.dp))
        if (session.channelList) ChannelDrawer(session, ui, dims, ui.channelDrawer && !ui.locked, backdrop, Modifier.align(Alignment.CenterEnd))
        PanelHost(session, ui, enhance, nextDrama, dims, inPip, null, onSwitchSeries, onCopyTitle)
        if (cast.dialog) AlertDialog(
            onDismissRequest = { if (!cast.loading) cast.dialog = false },
            title = { Text(if (cast.active != null) "正在投屏到 ${cast.active?.name}" else "选择投屏设备") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cast.status?.let { Text(it) }
                    cast.error?.let { Text(it, color = mediaColors.accentWarm) }
                    cast.devices.forEach { device ->
                        if (device.controlUrl != cast.active?.controlUrl) {
                            TextButton(onClick = { cast.cast(device) }, enabled = !cast.loading) {
                                Text(if (cast.active == null) device.name else "切换到 ${device.name}")
                            }
                        }
                    }
                    if (cast.active != null) TextButton(onClick = cast::discover, enabled = !cast.loading) { Text("搜索其他设备") }
                }
            },
            confirmButton = { TextButton(onClick = { if (cast.active != null) cast.disconnect() else cast.discover() }, enabled = !cast.loading) { Text(if (cast.active != null) "停止投屏并继续本机播放" else "重新搜索") } },
            dismissButton = { TextButton(onClick = { cast.dialog = false }) { Text("关闭") } },
        )
    }
}

/** Comments: lanes under the top bar / cutout, never into the bottom controls. */
@Composable
private fun DanmakuLayer(session: PlayerSession, ui: PlayerUi, dims: PlayerDimens, inPip: Boolean) {
    val preview = ui.panel == PlayerPanel.Danmaku
    val ep = session.episode
    val rawTop = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
    var top by remember { mutableStateOf(0.dp) }
    if (rawTop > top) top = rawTop
    if (inPip || (session.channelList && !session.danmakuCapable) || !(preview || (ui.danmaku && ep != null && session.danmakuCapable))) return
    DanmakuOverlay(
        player = session.active,
        seriesId = session.seriesId,
        vid = ep?.vid.orEmpty(),
        laneTop = if (dims.landscape) 16.dp else top + (if (dims.tablet) 60.dp else 48.dp),
        bottomLimit = if (dims.landscape) 96.dp else 210.dp,
        previewActive = preview,
        liveConfig = session.liveDanmaku,
        liveEnabled = ui.danmaku && session.error == null,
        externalUrl = session.danmakuUrl,
        externalLan = session.stream?.lan ?: true,
        externalEndpointPluginId = session.endpointPluginId,
    ) { android.util.Log.i("IDJ", "danmaku: $it") }
}

@Composable
private fun PadDrawer(session: PlayerSession, ui: PlayerUi, onSwitchSeries: (String) -> Unit) {
    val d = session.detail ?: return
    val pc = IdjThemeColors
    Box(Modifier.width(340.dp).fillMaxHeight().background(pc.bg)) {
        Box(Modifier.align(Alignment.CenterStart).width(1.dp).fillMaxHeight().background(pc.hairline))
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.title, color = pc.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val cur = (session.episode?.ep ?: 1)
                    val total = d.episodes.size
                    if (total > 1) {
                        Text("第 $cur / $total 集", color = pc.secondary, fontSize = 12.sp, maxLines = 1)
                    }
                }
                Spacer(Modifier.width(8.dp))
                MiniButton("收起") { ui.padDrawerOpen = false }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(pc.hairline))
            Column(Modifier.weight(1f)) { EpisodesPanel(session, onPick = { session.select(it) }, onSeason = onSwitchSeries) }
            Box(Modifier.fillMaxWidth().height(1.dp).background(pc.hairline))
            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("当前解码与音轨", color = pc.secondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                val t = session.tags
                Text(
                    listOfNotNull(t.res, t.range, t.codec, t.audio).joinToString(" · ").ifEmpty { "Media3 + FFmpeg 软解就绪" },
                    color = pc.accent,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
