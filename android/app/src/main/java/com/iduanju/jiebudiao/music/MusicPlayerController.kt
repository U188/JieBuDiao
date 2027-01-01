package com.iduanju.jiebudiao.music

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import com.iduanju.jiebudiao.playback.SleepTimer
import com.iduanju.jiebudiao.playback.audioPlayRequested
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import com.iduanju.jiebudiao.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

enum class MusicPlayMode(val label: String) {
    LOOP_ALL("列表循环"),
    LOOP_ONE("单曲循环"),
    SHUFFLE("随机播放");

    val next: MusicPlayMode
        get() = when (this) {
            LOOP_ALL -> LOOP_ONE
            LOOP_ONE -> SHUFFLE
            SHUFFLE -> LOOP_ALL
        }
}

/**
 * Real background-capable Android music engine powered by Media3 ExoPlayer + MediaSessionService.
 * - Direct CDN / NAS / LRU offline cache playback (zero relay server).
 * - Remaining-20s next-track pre-resolve for gapless screen-off transitions.
 * - Smooth 180ms fade-out pause & 500ms fade-in smart resume coordinated by [AppAudioArbiter].
 * - `ACTION_AUDIO_BECOMING_NOISY` listener enforces anti-speaker-blast guard on headphone unplug.
 * - Sleep timer with 30s smooth fade-out.
 */
@OptIn(UnstableApi::class)
class MusicPlayerController(
    private val ctx: Context,
    private val store: MusicStore,
) {
    private val appCtx = ctx.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val okHttp = OkHttpClient.Builder()
        .proxy(java.net.Proxy.NO_PROXY)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    var currentTrack by mutableStateOf<MusicTrack?>(null)
        private set
    internal var playRequestId by mutableIntStateOf(0)
        private set
    var queue by mutableStateOf<List<MusicTrack>>(emptyList())
        private set
    var currentIndex by mutableIntStateOf(0)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var activeQualityLabel by mutableStateOf("")
        private set
    var activeEntitlement by mutableStateOf(MusicEntitlement.FULL)
        private set
    var currentTime by mutableDoubleStateOf(0.0)
        private set
    var duration by mutableDoubleStateOf(0.0)
        private set
    var lyrics by mutableStateOf<List<MusicLyricLine>>(emptyList())
        private set
    var lyricsLoading by mutableStateOf(false)
        private set
    var activeLyricIndex by mutableIntStateOf(0)
        private set
    var signalPath by mutableStateOf<MusicSignalPath?>(null)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set
    private var mode by mutableStateOf(MusicPlayMode.LOOP_ALL)
    var playMode: MusicPlayMode
        get() = mode
        set(value) {
            if (value != mode) invalidateNext()
            mode = value
        }
    var showFullPlayer by mutableStateOf(false)
    var miniBarDismissed by mutableStateOf(false)
    var sleepRemainingSec by mutableStateOf<Int?>(null)
        private set
    var sleepPresetMinutes by mutableStateOf<Int?>(null)
        private set
    var immersiveHolders by mutableStateOf<Set<String>>(emptySet())
        private set

    val fxStore: MusicFXStore = MusicFXStore(appCtx) { refreshSignalPathOutput() }
    val audioRoute: MusicAudioRouteMonitor = MusicAudioRouteMonitor(appCtx) { refreshSignalPathOutput() }

    val hasActiveSession: Boolean get() = currentTrack != null && !miniBarDismissed
    val shouldShowGlobalMiniBar: Boolean get() = hasActiveSession && !showFullPlayer && immersiveHolders.isEmpty()
    internal val resolvingTrack: Boolean get() = isLoading && activeStream == null

    fun enterImmersive(holderId: String) { immersiveHolders = immersiveHolders + holderId }
    fun leaveImmersive(holderId: String) { immersiveHolders = immersiveHolders - holderId }

    private var activeStream: MusicProviderHub.ResolvedAudio? = null
    private data class PendingRecent(val track: MusicTrack, val deletedAt: Long?)
    private var pendingRecent: PendingRecent? = null
    private val currentStreamUrl get() = activeStream?.url.orEmpty()
    private var mediaRequested by mutableStateOf(false)
    internal val canPause: Boolean get() = isLoading || mediaRequested
    private data class StreamSwitch(val original: MusicProviderHub.ResolvedAudio?, val success: String)
    private var pendingSwitch: StreamSwitch? = null
    private var failureRetryCount = 0
    private var previewUpgradedTrackId: String? = null

    private var exo: ExoPlayer? = null
    internal var mediaSession: MediaSession? = null
        private set

    private var activeLoadJob: Job? = null
    private var lyricsJob: Job? = null
    private var fallbackJob: Job? = null
    private data class NextPlan(
        val index: Int, val id: String, val quality: MusicAudioQuality, val account: String,
        val fallback: Boolean, val nasRevision: Long, val result: Deferred<MusicProviderHub.ResolvedAudio?>,
        val startedAt: Long = System.nanoTime(),
    )

    private var nextPlan: NextPlan? = null
    private var loadGeneration = 0

    val resolutionNotes: List<String>
        get() = listOfNotNull(statusMessage?.takeIf { it.isNotBlank() })
    private var pollJob: Job? = null
    private var fadeJob: Job? = null
    private var sleepJob: Job? = null

    private fun invalidateNext() {
        nextPlan?.result?.cancel()
        nextPlan = null
    }

    private fun cancelPendingPlayback(keepPreparation: Boolean = false) {
        loadGeneration++
        pendingSwitch = null
        activeLoadJob?.cancel()
        fallbackJob?.cancel()
        invalidateNext()
        if (!keepPreparation) MusicPlaybackService.cancelPreparation()
        isLoading = false
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                AppAudioArbiter.handleHeadphoneUnplugged()
                pausePlayback()
            }
        }
    }

    init {
        AppAudioArbiter.interruptionHooks[this] = AppAudioArbiter.Owner.MUSIC to {
            cancelPendingPlayback()
            if (!isPlaying) exo?.pause()
            showFullPlayer = false
        }
        AppAudioArbiter.musicHooks = object : AppAudioArbiter.MusicHooks {
            override fun isPlaying(): Boolean = this@MusicPlayerController.isPlaying
            override fun fadeOutAndPause() = this@MusicPlayerController.fadeOutAndPause()
            override fun fadeInAndResume() = this@MusicPlayerController.fadeInAndResume()
        }
        runCatching {
            val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            if (Build.VERSION.SDK_INT >= 33) {
                appCtx.registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                appCtx.registerReceiver(noisyReceiver, filter)
            }
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        exo?.let { return it }
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val eqProcessor = MusicFXAudioProcessor()
        val renderersFactory = object : androidx.media3.exoplayer.DefaultRenderersFactory(appCtx) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): androidx.media3.exoplayer.audio.AudioSink {
                return androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(eqProcessor))
                    .setAudioTrackProvider(MusicM5AudioTrackProvider)
                    .build()
            }
        }.setEnableDecoderFallback(true)
            .setExtensionRendererMode(androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)

        val p = ExoPlayer.Builder(appCtx, renderersFactory)
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(20_000, 45_000, 1_500, 4_000).build())
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                if (playing && activeStream == null) {
                    p.pause()
                    return
                }
                isPlaying = playing
                if (playing) {
                    val recent = pendingRecent
                    if (recent != null && p.currentMediaItem?.mediaId == recent.track.id && currentTrack?.id == recent.track.id) {
                        pendingRecent = null
                        if (recent.deletedAt == store.syncMeta.deletedRecents[recent.track.id]) store.recordRecent(recent.track)
                    }
                    startPoller()
                } else {
                    stopPoller()
                    val posSec = (p.currentPosition.coerceAtLeast(0L)) / 1000.0
                    if (kotlin.math.abs(currentTime - posSec) >= 0.05) {
                        currentTime = posSec
                        updateActiveLyric(posSec)
                    }
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                mediaRequested = p.audioPlayRequested
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                mediaRequested = p.audioPlayRequested
                if (p.currentMediaItem?.mediaId != currentTrack?.id || currentStreamUrl.isBlank()) return
                if (playbackState == Player.STATE_READY) {
                    pendingSwitch?.let { statusMessage = it.success }
                    pendingSwitch = null
                    isLoading = false
                    val durMs = p.duration
                    if (durMs > 1000L) {
                        val d = durMs / 1000.0
                        duration = d
                        val cur = currentTrack
                        if (cur != null && !cur.libraryLocal && cur.duration > 75.0 && d in 10.0..65.0 && d < cur.duration * 0.55 && activeEntitlement != MusicEntitlement.PREVIEW) {
                            activeEntitlement = MusicEntitlement.PREVIEW
                            val secInt = kotlin.math.round(d).toInt()
                            if (!activeQualityLabel.contains("试听")) {
                                activeQualityLabel = "$activeQualityLabel · ${secInt}s试听"
                            }
                            currentTrack = cur.copy(qualityLabel = activeQualityLabel, entitlementName = MusicEntitlement.PREVIEW.name)
                            if (AppAudioArbiter.activeOwner == AppAudioArbiter.Owner.MUSIC &&
                                store.settings.autoFallback && previewUpgradedTrackId != cur.id && currentStreamUrl.isNotBlank()) {
                                previewUpgradedTrackId = cur.id
                                val failedUrl = currentStreamUrl
                                statusMessage = "检测到 ${secInt}s 试听片段，正在自动换源完整版…"
                                val generation = loadGeneration
                                fallbackJob?.cancel()
                                fallbackJob = scope.launch {
                                    val fb = store.forCurrentAccount {
                                        MusicProviderHub.resolveFallbackStream(cur, failedUrl, store.cookieMap(), requireFull = true)
                                    }
                                    ensureActive()
                                    if (generation != loadGeneration || AppAudioArbiter.activeOwner != AppAudioArbiter.Owner.MUSIC) return@launch
                                    if (store.settings.autoFallback && fb != null && currentTrack?.id == cur.id) {
                                        loadResolved(fb, cur, isRetry = true, seekSec = currentTime, autoPlay = p.playWhenReady)
                                        statusMessage = "已自动换源完整版（${fb.qualityLabel}）"
                                    } else if (currentTrack?.id == cur.id) {
                                        statusMessage = "当前音频仅返回 ${secInt} 秒试听片段，可点「换源」或登录账号听完整版"
                                    }
                                }
                            } else {
                                statusMessage = "当前音频仅返回 ${secInt} 秒试听片段，可点「换源」或登录账号听完整版"
                            }
                        }
                    }
                    store.cacheCapture?.ready?.complete(activeEntitlement == MusicEntitlement.FULL)
                } else if (playbackState == Player.STATE_ENDED && p.playWhenReady && !miniBarDismissed) {
                    handleTrackEnded()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (miniBarDismissed || currentStreamUrl.isBlank() || p.currentMediaItem?.mediaId != currentTrack?.id) return
                store.cacheCapture = null
                if (AppAudioArbiter.activeOwner != AppAudioArbiter.Owner.MUSIC) return
                val track = currentTrack ?: return
                val previous = pendingSwitch?.original
                pendingSwitch = null
                if (previous != null) {
                    pendingSwitch = StreamSwitch(null, "切换失败，已恢复原线路")
                    loadResolved(previous, track, seekSec = currentTime, autoPlay = p.playWhenReady)
                    statusMessage = "切换失败，正在恢复原线路"
                    return
                }
                if (track.libraryLocal) {
                    MusicPlaybackService.cancelPreparation()
                    isLoading = false
                    isPlaying = false
                    statusMessage = "本地音乐无法播放，请检查原文件和读取权限"
                } else if (activeStream?.available() != true) {
                    MusicPlaybackService.cancelPreparation()
                    isLoading = false
                    isPlaying = false
                    statusMessage = "音源或账号已变更，请重新选择"
                } else if (p.playWhenReady && store.settings.autoFallback && failureRetryCount < 2) {
                    failureRetryCount++
                    isLoading = true
                    statusMessage = "主源异常，正在自动换源…"
                    val failedUrl = currentStreamUrl
                    val generation = loadGeneration
                    fallbackJob?.cancel()
                    fallbackJob = scope.launch {
                        if (!preparePlayback()) return@launch
                        val fb = try {
                            store.forCurrentAccount {
                                MusicProviderHub.resolveFallbackStream(track, failedUrl, store.cookieMap())
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                        ensureActive()
                        if (generation != loadGeneration || AppAudioArbiter.activeOwner != AppAudioArbiter.Owner.MUSIC) return@launch
                        if (store.settings.autoFallback && fb != null && currentTrack?.id == track.id) {
                            loadResolved(fb, track, isRetry = true, seekSec = currentTime, autoPlay = p.playWhenReady)
                        } else if (currentTrack?.id == track.id) {
                            MusicPlaybackService.cancelPreparation()
                            isLoading = false
                            isPlaying = false
                            statusMessage = "当前流播放异常，请点「换源」切换线路"
                        }
                    }
                } else {
                    MusicPlaybackService.cancelPreparation()
                    isLoading = false
                    isPlaying = false
                    statusMessage = "当前流播放异常，请点「换源」或在「音乐设置 → 音源与账号」登录音源"
                }
            }
        })

        val openIntent = PendingIntent.getActivity(
            appCtx,
            1002,
            Intent(appCtx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val wrapped = object : ForwardingPlayer(p) {
            override fun getAvailableCommands(): Player.Commands =
                super.getAvailableCommands().buildUpon()
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build()

            override fun hasNextMediaItem(): Boolean = queue.size > 1
            override fun hasPreviousMediaItem(): Boolean = queue.isNotEmpty()
            override fun seekToNext() = nextTrack(userInitiated = true)
            override fun seekToNextMediaItem() = nextTrack(userInitiated = true)
            override fun seekToPrevious() = previousTrack()
            override fun seekToPreviousMediaItem() = previousTrack()
            override fun play() = resumePlayback()
            override fun pause() = pausePlayback()
            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (playWhenReady) resumePlayback() else pausePlayback()
            }
            override fun stop() = dismissMiniBar()
        }

        mediaSession = MediaSession.Builder(appCtx, wrapped)
            .setId("idj-music")
            .setSessionActivity(openIntent)
            .build()

        exo = p
        return p
    }

    private fun stopPoller() {
        pollJob?.cancel()
        pollJob = null
    }

    private fun startPoller() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                val p = exo
                if (p == null || currentTrack == null || !p.isPlaying) break
                val posSec = (p.currentPosition.coerceAtLeast(0L)) / 1000.0
                if (kotlin.math.abs(currentTime - posSec) >= 0.05) {
                    currentTime = posSec
                }
                val durMs = p.duration
                if (durMs > 1000L) {
                    val durSec = durMs / 1000.0
                    if (kotlin.math.abs(duration - durSec) >= 0.25) {
                        duration = durSec
                    }
                }
                updateActiveLyric(posSec)
                maybePreResolveNext(posSec)
                delay(250)
            }
            pollJob = null
        }
    }

    internal fun matchesQueue(tracks: List<MusicTrack>): Boolean {
        val current = queue
        return hasActiveSession && current.size == tracks.size && tracks.indices.all { tracks[it].samePlaylistRecording(current[it]) }
    }

    internal fun playInOrder(tracks: List<MusicTrack>) {
        if (tracks.isEmpty()) return
        playMode = MusicPlayMode.LOOP_ALL
        play(tracks.first(), tracks)
    }

    fun play(track: MusicTrack, list: List<MusicTrack>? = null, openFull: Boolean = false) {
        playRequestId++
        if (!list.isNullOrEmpty() && list !== queue) queue = list.distinctBy { it.id }
        val index = queue.indexOfFirst { it.id == track.id }
        if (index < 0) queue = listOf(track) + queue
        currentIndex = index.coerceAtLeast(0)
        miniBarDismissed = false
        if (openFull) showFullPlayer = true
        startTrack(track)
    }

    fun togglePlayPause() {
        if (canPause) pausePlayback() else resumePlayback()
    }

    private fun pausePlayback() {
        cancelPendingPlayback()
        pauseImmediate()
        AppAudioArbiter.clearPendingResume()
    }

    private fun resumePlayback() {
        val track = currentTrack ?: return
        if (isLoading && activeStream == null) return
        miniBarDismissed = false
        val player = exo
        if (player == null || activeStream?.available() != true || player.currentMediaItem?.mediaId != track.id || player.playerError != null) {
            startTrack(track, resume = true)
            return
        }
        AppAudioArbiter.claim(AppAudioArbiter.Owner.MUSIC)
        fadeJob?.cancel()
        player.volume = sleepVolume
        player.playbackParameters = PlaybackParameters.DEFAULT
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
        if (MusicPlaybackService.active != null) {
            player.play()
        } else {
            isLoading = true
            activeLoadJob = scope.launch {
                if (!preparePlayback()) return@launch
                isLoading = false
                player.play()
            }
        }
    }

    fun nextTrack(userInitiated: Boolean = true) {
        if (queue.isEmpty()) return
        val nextIdx = nextPlan?.index ?: nextIndex()
        currentIndex = nextIdx
        startTrack(queue[nextIdx], autoAdvance = !userInitiated)
    }

    fun previousTrack(restartIfPastIntro: Boolean = true) {
        if (queue.isEmpty()) return
        if (restartIfPastIntro && currentTime > 4.0) {
            seekTo(0.0)
            return
        }
        val prevIdx = (currentIndex - 1 + queue.size) % queue.size
        currentIndex = prevIdx
        startTrack(queue[prevIdx])
    }

    fun seekTo(seconds: Double) {
        val clamped = seconds.coerceIn(0.0, duration.coerceAtLeast(0.1))
        if (duration - clamped > 20.0) invalidateNext()
        currentTime = clamped
        exo?.seekTo((clamped * 1000.0).toLong())
        updateActiveLyric(clamped)
    }

    internal fun isActiveRoute(alt: MusicAlternative): Boolean {
        val stream = activeStream ?: return false
        return stream.url == alt.streamURL || (stream.recordingId == alt.track.id && stream.lxSourceId == alt.lxSourceId &&
            stream.qualityLabel == alt.qualityLabel && stream.entitlement == alt.entitlement)
    }

    fun switchToAlternative(alt: MusicAlternative) {
        val track = currentTrack ?: return
        if (isLoading) return
        AppAudioArbiter.claim(AppAudioArbiter.Owner.MUSIC)
        cancelPendingPlayback()
        val ready = exo?.playbackState == Player.STATE_READY
        val resume = !ready || exo?.playWhenReady == true
        pendingSwitch = StreamSwitch(activeStream.takeIf { ready }, "已切换至 ${alt.displaySourceName} · ${alt.entitlement.badge}")
        val resolved = MusicProviderHub.ResolvedAudio(
            url = alt.streamURL,
            sourceLabel = alt.displaySourceName,
            recordingId = alt.track.id,
            recording = alt.track,
            cacheStem = alt.cacheStem,
            lxSourceId = alt.lxSourceId,
            headers = alt.headers,
            actualSource = alt.source,
            qualityLabel = alt.qualityLabel,
            entitlement = alt.entitlement,
            isCached = false,
        )
        isLoading = true
        statusMessage = "正在切换至 ${alt.displaySourceName}"
        activeLoadJob = scope.launch {
            if (resume && !preparePlayback()) return@launch
            loadResolved(resolved, track, seekSec = currentTime, autoPlay = resume)
        }
    }

    fun switchQuality(quality: MusicAudioQuality) {
        store.updateSettings { it.copy(preferredQualityId = quality.id) }
        invalidateNext()
        val track = currentTrack ?: return
        if (AppAudioArbiter.activeOwner != AppAudioArbiter.Owner.MUSIC || miniBarDismissed) return
        if (track.libraryLocal || track.source.isNAS || track.source == MusicSourceKind.ITUNES) {
            statusMessage = "已将默认音质设为 ${quality.label}（当前音源为固定原流）"
            return
        }
        val awaitingStart = resolvingTrack
        val current = activeStream
        cancelPendingPlayback(keepPreparation = awaitingStart)
        val generation = loadGeneration
        isLoading = true
        statusMessage = "正在切换至 ${quality.label}…"
        activeLoadJob = scope.launch {
            if (awaitingStart && !preparePlayback()) return@launch
            val resolved = store.forCurrentAccount {
                MusicProviderHub.resolveStream(
                    track = current?.recording ?: track,
                    nasTracks = store::nasTracksForPlayback,
                    autoFallback = false,
                    preferredQuality = quality,
                    exact = true,
                    lxSourceId = if (current == null) preferredLxSource(track) else current.lxSourceId,
                )
            }
            ensureActive()
            if (currentTrack?.id != track.id || generation != loadGeneration || AppAudioArbiter.activeOwner != AppAudioArbiter.Owner.MUSIC) return@launch
            if (resolved != null) {
                pendingSwitch = StreamSwitch(activeStream.takeIf { exo?.playbackState == Player.STATE_READY }, "已切换音质：${resolved.qualityLabel}")
                loadResolved(resolved, track, seekSec = currentTime, autoPlay = awaitingStart || exo?.playWhenReady == true)
            } else {
                if (awaitingStart) MusicPlaybackService.cancelPreparation()
                isLoading = false
                statusMessage = "切换 ${quality.label} 失败，保持原音质"
            }
        }
    }

    fun addToQueueNext(track: MusicTrack) {
        if (queue.isEmpty()) {
            play(track)
            return
        }
        val existing = queue.indexOfFirst { it.id == track.id }
        if (existing == currentIndex) {
            statusMessage = "已是当前曲目"
            return
        }
        val next = queue.toMutableList()
        if (existing >= 0) {
            next.removeAt(existing)
            if (existing < currentIndex) currentIndex--
        }
        next.add(currentIndex + 1, track)
        invalidateNext()
        queue = next
        statusMessage = "已加入下一首：${track.title}"
    }

    fun removeFromQueue(index: Int) {
        if (index !in queue.indices) return
        invalidateNext()
        val removingCurrent = (index == currentIndex)
        val wasPlaying = AppAudioArbiter.activeOwner == AppAudioArbiter.Owner.MUSIC && (resolvingTrack || mediaRequested)
        val next = queue.toMutableList()
        next.removeAt(index)
        queue = next
        if (queue.isEmpty()) {
            dismissMiniBar()
            currentTrack = null
            currentIndex = 0
            currentTime = 0.0
            duration = 0.0
            return
        }
        if (removingCurrent && !wasPlaying) {
            pausePlayback()
            store.cacheCapture = null
            exo?.clearMediaItems()
            activeStream = null
            clearLyrics()
            signalPath = null
            activeQualityLabel = ""
            statusMessage = null
        }
        if (index < currentIndex) {
            currentIndex = (currentIndex - 1).coerceAtLeast(0)
            return
        }
        if (removingCurrent) {
            currentIndex = index % queue.size
            val nextTrack = queue[currentIndex]
            if (wasPlaying) {
                startTrack(nextTrack, autoAdvance = true)
            } else {
                pendingRecent = recentFor(nextTrack, autoAdvance = true)
                currentTrack = nextTrack
                activeEntitlement = nextTrack.entitlement
                currentTime = 0.0
                duration = nextTrack.duration.coerceAtLeast(1.0)
            }
        }
    }

    fun removeFromQueue(trackId: String) {
        val idx = queue.indexOfFirst { it.id == trackId }
        if (idx >= 0) removeFromQueue(idx)
    }

    fun dismissMiniBar() {
        cancelPendingPlayback()
        pendingRecent = null
        clearLyrics()
        setSleepTimer(null)
        stopPoller()
        store.cacheCapture = null
        pauseImmediate()
        miniBarDismissed = true
        showFullPlayer = false
        activeStream = null
        signalPath = null
        activeQualityLabel = ""
        statusMessage = null
        mediaSession?.release()
        mediaSession = null
        exo?.release()
        exo = null
        AppAudioArbiter.clearPendingResume()
        AppAudioArbiter.release(AppAudioArbiter.Owner.MUSIC)
        runCatching { appCtx.stopService(Intent(appCtx, MusicPlaybackService::class.java)) }
    }

    private val sleepVolume: Float
        get() = sleepRemainingSec?.let { (it / 30f).coerceIn(0.05f, 1f) } ?: 1f

    fun setSleepTimer(minutes: Int?) {
        sleepJob?.cancel()
        sleepJob = null
        if (sleepRemainingSec in 1..30 && fadeJob?.isActive != true) exo?.volume = 1f
        sleepPresetMinutes = minutes?.takeIf { it > 0 }
        if (minutes == null || minutes <= 0) {
            sleepRemainingSec = null
            return
        }
        sleepRemainingSec = minutes * 60
        val deadline = SleepTimer.deadline(minutes)
        sleepJob = scope.launch {
            while (isActive) {
                delay(1000)
                val next = SleepTimer.secondsLeft(deadline)
                sleepRemainingSec = next
                if (next in 1..30 && fadeJob?.isActive != true) {
                    exo?.volume = sleepVolume
                }
                if (next <= 0) {
                    pausePlayback()
                    exo?.volume = 1f
                    sleepRemainingSec = null
                    sleepPresetMinutes = null
                    statusMessage = "睡眠定时已结束"
                    break
                }
            }
        }
    }

    private suspend fun preparePlayback(ticket: Long = MusicPlaybackService.beginPreparation(appCtx)): Boolean {
        ensurePlayer()
        if (MusicPlaybackService.prepare(appCtx, ticket)) return true
        isLoading = false
        statusMessage = "无法启动音乐播放服务，请返回应用后重试"
        return false
    }

    private fun recentFor(track: MusicTrack, autoAdvance: Boolean): PendingRecent? {
        val deletion = store.syncMeta.deletedRecents[track.id]
        if (autoAdvance && (currentTrack?.id == track.id || deletion != null && track.id !in store.syncMeta.recentsPlayedAt)) return null
        return PendingRecent(track, deletion)
    }

    private fun startTrack(track: MusicTrack, autoAdvance: Boolean = false, resume: Boolean = false) {
        if (!resume) pendingRecent = recentFor(track, autoAdvance)
        val prepared = nextPlan?.takeIf {
            it.id == track.id && it.nasRevision == store.nasRevision &&
                System.nanoTime() - it.startedAt < 60_000_000_000L && it.quality == store.settings.preferredQuality &&
                it.fallback == store.settings.autoFallback && it.account == store.loginFingerprint
        }?.result
        if (prepared != null) nextPlan = null
        cancelPendingPlayback(keepPreparation = true)
        val generation = loadGeneration
        store.cacheCapture = null
        activeStream = null
        isLoading = true
        val preparation = MusicPlaybackService.beginPreparation(appCtx)
        if (!autoAdvance || exo?.playbackState != Player.STATE_ENDED) pauseImmediate()
        previewUpgradedTrackId = null
        currentTrack = track
        signalPath = null
        activeQualityLabel = ""
        activeEntitlement = track.entitlement
        currentTime = 0.0
        duration = track.duration.coerceAtLeast(1.0)
        clearLyrics()
        statusMessage = null

        AppAudioArbiter.claim(AppAudioArbiter.Owner.MUSIC)
        activeLoadJob = scope.launch {
            val resolved = try {
                if (!preparePlayback(preparation)) return@launch
                if (track.libraryLocal) resolveTrack(track) else store.forCurrentAccount {
                    prepared?.await()?.takeUnless { it.isCached || !it.available() } ?: resolveTrack(track)
                }
            } finally {
                prepared?.cancel()
            }

            ensureActive()
            if (currentTrack?.id != track.id || generation != loadGeneration || AppAudioArbiter.activeOwner != AppAudioArbiter.Owner.MUSIC) return@launch

            if (resolved != null && resolved.available()) {
                loadResolved(resolved, track)
            } else {
                pauseImmediate()
                MusicPlaybackService.cancelPreparation()
                isLoading = false
                isPlaying = false
                if (track.libraryLocal) {
                    exo?.stop()
                    statusMessage = "本地音乐无法播放，请检查原文件和读取权限"
                } else statusMessage = if (!track.onlineEnabled()) "音源已停用或移除，请重新启用或换源" else "当前源暂不可播，请点「换源」切换线路"
            }
        }
    }

    private fun clearLyrics() {
        lyricsJob?.cancel()
        lyricsJob = null
        lyricsLoading = false
        lyrics = emptyList()
        activeLyricIndex = 0
    }

    private fun loadLyrics(track: MusicTrack) {
        if (lyricsJob != null || track.libraryLocal || !track.onlineEnabled() || track.extraMeta?.get("instrumental") == "true") return
        lyricsLoading = true
        lyricsJob = scope.launch {
            try {
                val fetched = store.forCurrentAccount {
                    MusicProviderHub.fetchLyrics(track, store.settings.lrclibEnabled, store.cookieMap())
                } ?: return@launch
                ensureActive()
                lyrics = fetched
                updateActiveLyric(currentTime)
            } finally {
                if (isActive) lyricsLoading = false
            }
        }
    }

    private fun MusicProviderHub.ResolvedAudio.available(): Boolean {
        val actual = recording ?: return true
        if (cacheStem != musicCacheStem(actual, lxSourceId = lxSourceId)) return false
        return isCached || actual.onlineEnabled(lxSourceId)
    }

    private fun loadResolved(
        resolved: MusicProviderHub.ResolvedAudio,
        track: MusicTrack,
        isRetry: Boolean = false,
        seekSec: Double = 0.0,
        autoPlay: Boolean = true,
    ) {
        if (AppAudioArbiter.activeOwner != AppAudioArbiter.Owner.MUSIC || currentTrack?.id != track.id) return
        if (!resolved.available()) {
            pendingSwitch = null
            isLoading = false
            MusicPlaybackService.cancelPreparation()
            statusMessage = "音源或账号已变更，请重新选择"
            return
        }
        if (!isRetry) {
            fallbackJob?.cancel()
            failureRetryCount = 0
        }
        activeStream = resolved
        activeQualityLabel = resolved.qualityLabel
        activeEntitlement = resolved.entitlement
        val updated = track.copy(qualityLabel = resolved.qualityLabel, entitlementName = resolved.entitlement.name)
        currentTrack = updated
        if (currentIndex in queue.indices && queue[currentIndex].id == track.id && queue[currentIndex] != updated) {
            val nextQ = queue.toMutableList()
            nextQ[currentIndex] = updated
            queue = nextQ
        }
        val p = ensurePlayer()
        val meta = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .apply {
                if (track.coverURL.isNotBlank()) setArtworkUri(Uri.parse(track.coverURL))
            }
            .build()

        val mediaItem = MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(resolved.url)
            .setMediaMetadata(meta)
            .build()

        val client = if (resolved.recording == null || resolved.isCached) okHttp else okHttp.newBuilder().addInterceptor { chain ->
            if (!resolved.available()) throw java.io.IOException("音源或账号已变更")
            chain.proceed(chain.request())
        }.build()
        val httpFactory = OkHttpDataSource.Factory(client).apply {
            if (resolved.headers.isNotEmpty()) setDefaultRequestProperties(resolved.headers)
        }
        val capture = if (!resolved.isCached && resolved.recording != null && resolved.cacheStem != null &&
            resolved.entitlement == MusicEntitlement.FULL &&
            (resolved.url.startsWith("https://", true) || resolved.url.startsWith("http://", true))) {
            MusicCacheCapture(resolved.recording, resolved.url, resolved.cacheStem, resolved.quality, resolved.lxSourceId)
        } else null
        store.cacheCapture = capture
        val streams = if (capture == null) httpFactory else DataSource.Factory {
            MusicStreamCache(httpFactory.createDataSource(), store, capture)
        }
        val sourceFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(appCtx, streams))
        val media = sourceFactory.createMediaSource(mediaItem)
        if (seekSec > 1.0) p.setMediaSource(media, (seekSec * 1000.0).toLong()) else p.setMediaSource(media)
        p.volume = sleepVolume
        p.playbackParameters = PlaybackParameters.DEFAULT
        isLoading = true
        p.playWhenReady = autoPlay
        p.prepare()
        loadLyrics(track)

        audioRoute.refresh()
        val route = audioRoute.info
        val fx = fxStore.settings
        signalPath = MusicSignalPath(
            sourceStage = resolved.sourceLabel.ifBlank {
                when {
                    resolved.isCached -> "本机缓存"
                    track.libraryLocal -> "本地 · 系统音乐库"
                    track.source == resolved.actualSource -> track.sourceDisplayLabel
                    else -> resolved.actualSource.fullName
                }
            },
            streamStage = when {
                track.libraryLocal -> "本机原文件"
                resolved.isCached -> "本机 LRU 离线缓存"
                else -> "直连 CDN / NAS 原流（零中转）"
            },
            decodeStage = "Media3 FFmpeg / 硬解 · ${resolved.qualityLabel}",
            processingStage = if (fx.on) "均衡器已开启（${fx.preset} · 12 段实时 DSP · 非直通）" else "无处理 · 原始直通",
            outputStage = route.formattedOutputStage,
            deviceCapabilityNote = route.capabilityNote,
            isLossless = isLosslessOutput(route, fx),
            isCached = resolved.isCached,
        )
        if (resolved.actualSource != track.source) {
            statusMessage = "已自动换源至 ${resolved.actualSource.label}（${resolved.qualityLabel}）"
        } else if (resolved.entitlement == MusicEntitlement.PREVIEW) {
            statusMessage = "当前歌曲仅返回试听片段，可点「换源」切其他平台或登录账号"
        }
    }

    private fun isLosslessOutput(route: MusicAudioRouteInfo, fx: MusicFXSettings): Boolean {
        val rawLossless = activeQualityLabel.contains("FLAC", true) ||
            activeQualityLabel.contains("ALAC", true) ||
            activeQualityLabel.contains("Hi-Res", true) ||
            activeQualityLabel.contains("母带") ||
            activeQualityLabel.contains("无损") ||
            activeQualityLabel.contains("SQ", true)
        return rawLossless && !route.isBluetooth && !fx.on
    }

    fun refreshSignalPathOutput() {
        val sp = signalPath ?: return
        val route = audioRoute.info
        val fx = fxStore.settings
        signalPath = sp.copy(
            processingStage = if (fx.on) "均衡器已开启（${fx.preset} · 12 段实时 DSP · 非直通）" else "无处理 · 原始直通",
            outputStage = route.formattedOutputStage,
            deviceCapabilityNote = route.capabilityNote,
            isLossless = isLosslessOutput(route, fx),
        )
    }

    private suspend fun resolveTrack(track: MusicTrack): MusicProviderHub.ResolvedAudio? {
        return try {
            MusicProviderHub.resolveStream(track, store::nasTracksForPlayback, store.settings.autoFallback, store.settings.preferredQuality)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun nextIndex(): Int {
        if (playMode != MusicPlayMode.SHUFFLE || queue.size < 2) return (currentIndex + 1) % queue.size
        return (currentIndex + (1 until queue.size).random()) % queue.size
    }

    private fun maybePreResolveNext(sec: Double) {
        if (nextPlan != null || !isPlaying || isLoading || queue.size <= 1 || playMode == MusicPlayMode.LOOP_ONE) return
        val remaining = duration - sec
        if (remaining <= 1.0 || remaining > 20.0) return
        val index = nextIndex()
        val track = queue[index]
        nextPlan = NextPlan(index, track.id, store.settings.preferredQuality, store.loginFingerprint,
            store.settings.autoFallback, store.nasRevision, scope.async { if (track.libraryLocal) null else resolveTrack(track) })
    }

    private fun handleTrackEnded() {
        if (AppAudioArbiter.activeOwner != AppAudioArbiter.Owner.MUSIC) return
        if (playMode == MusicPlayMode.LOOP_ONE) {
            seekTo(0.0)
            exo?.play()
        } else {
            nextTrack(userInitiated = false)
        }
    }

    private fun updateActiveLyric(sec: Double) {
        val lines = lyrics
        if (lines.firstOrNull()?.timed != true) return
        val time = sec + 0.15
        val current = activeLyricIndex
        if (current in lines.indices && lines[current].time <= time &&
            (current == lines.lastIndex || lines[current + 1].time > time)) return
        var start = 0
        var end = lines.size
        while (start < end) {
            val middle = (start + end) ushr 1
            if (lines[middle].time <= time) start = middle + 1 else end = middle
        }
        activeLyricIndex = (start - 1).coerceAtLeast(0)
    }

    // ── Smooth Fade-out / Fade-in for AppAudioArbiter ───────────────────────────────────────────────

    fun fadeOutAndPause() {
        fadeJob?.cancel()
        val p = exo ?: return
        fadeJob = scope.launch {
            val steps = 6
            for (i in 1..steps) {
                p.volume = sleepVolume * (1f - i / steps.toFloat())
                delay(30)
            }
            p.pause()
            p.volume = sleepVolume
            isPlaying = false
        }
    }

    fun fadeInAndResume() {
        if (currentTrack == null) return
        val p = exo ?: return
        fadeJob?.cancel()
        fadeJob = scope.launch {
            p.volume = sleepVolume * 0.05f
            p.playbackParameters = PlaybackParameters.DEFAULT
            p.play()
            val steps = 10
            for (i in 1..steps) {
                p.volume = sleepVolume * (i / steps.toFloat())
                delay(50)
            }
        }
    }

    private fun pauseImmediate() {
        fadeJob?.cancel()
        exo?.pause()
        if (activeStream == null) exo?.clearMediaItems()
        isPlaying = false
    }

}
