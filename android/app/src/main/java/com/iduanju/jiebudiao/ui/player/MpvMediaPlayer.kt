package com.iduanju.jiebudiao.ui.player

import android.content.Context
import android.graphics.SurfaceTexture
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import com.edde746.mpv.EndFileReason
import com.edde746.mpv.GpuVoPolicy
import com.edde746.mpv.MediaCodecQuery
import com.edde746.mpv.MpvError
import com.edde746.mpv.MpvEvent
import com.edde746.mpv.MpvPlayer
import com.edde746.mpv.PropertyChange
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

internal fun mpvHeaderFields(headers: Map<String, String>): String =
    headers.entries.joinToString(",") { "${it.key}: ${it.value}".replace(",", "\\,") }

/** Main replaces the output. The worker retires the returned wrapper after any in-flight attach. */
internal class MpvOutput<T : Any> {
    @Volatile var current: T? = null
        private set
    private var owned = false
    fun replace(next: T?, takeOwnership: Boolean = false): T? {
        val previous = current
        if (previous === next) return null
        val retire = previous.takeIf { owned }
        current = next
        owned = takeOwnership
        return retire
    }
}

/** Keeps native's currently held Surface alive across failed or superseded attaches. */
internal class MpvSurfaceBindings<T : Any> {
    var bound: T? = null
        private set
    private val owned = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<T, Boolean>())
    private val retired = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<T, Boolean>())
    fun own(surface: T?) { if (surface != null) owned.add(surface) }
    fun retire(surface: T?) { if (surface != null && owned.contains(surface)) retired.add(surface) }
    fun attached(surface: T?): List<T> {
        bound = surface
        val released = retired.filter { it !== surface }
        retired.removeAll(released.toSet())
        owned.removeAll(released.toSet())
        return released
    }
    fun close(): List<T> = owned.toList().also { owned.clear(); retired.clear(); bound = null }
    fun discardUnbound(surface: T?): Boolean {
        if (surface == null || surface === bound) return false
        retired.remove(surface)
        return owned.remove(surface)
    }
}

/** The same one-shot action is queued as a timeout and consumed on surface arrival. */
internal class MpvPendingLoad(private val generation: Long, private val start: () -> Unit) {
    private var consumed = false
    fun runIfCurrent(current: Long) {
        if (consumed || generation != current) return
        consumed = true
        start()
    }
}

/**
 * libmpv (GPL-3.0) behind the media3 Player interface, so PlayerView / seek bar / gestures / PlayerSession listeners
 * work unchanged. Start playback with [load]; track selection is not offered (commands not advertised).
 */
@OptIn(UnstableApi::class)
class MpvMediaPlayer(private val ctx: Context) : SimpleBasePlayer(Looper.getMainLooper()), MpvPlayer.Listener {
    internal var onFatalError: ((PlaybackException) -> Unit)? = null
    private val worker = HandlerThread("mpv-player").apply { start() }
    private val h = Handler(worker.looper)
    private val main = Handler(Looper.getMainLooper())
    private var mpv: MpvPlayer? = null
    private var attachGeneration = 0L // worker only
    private val surfaceBindings = MpvSurfaceBindings<Surface>()
    @Volatile private var surfaceGeneration = 0L
    private val output = MpvOutput<Surface>()
    private var videoOutput: Any? = null
    private var textureView: TextureView? = null
    @Volatile private var released = false
    @Volatile private var activeLoadGeneration = 0L
    private var sourceId: Long? = null // native loadfile result, worker only
    private var dispatchedGeneration = 0L
    private var failureGeneration = 0L
    private var consecutivePollFailures = 0
    private var pollTask: Runnable? = null

    // Polls collect native values on the worker, then publish on main only for the current load.
    @Volatile private var loaded = false
    @Volatile private var playWhenReady = true
    @Volatile private var posMs = 0L
    @Volatile private var posAt = 0L // elapsedRealtime of the last time-pos sample

    /** Interpolates between time-pos polls so per-frame readers (danmaku) move smoothly. */
    private fun livePos(): Long {
        val base = posMs
        if (!playWhenReady || seeking || waitingCache || eof || width == 0 || posAt == 0L) return base
        val dt = (android.os.SystemClock.elapsedRealtime() - posAt).coerceIn(0L, 1_000L)
        val est = base + (dt * speed).toLong()
        return if (durMs > 0) est.coerceAtMost(durMs) else est
    }
    @Volatile private var durMs = C.TIME_UNSET
    @Volatile private var cacheEndMs = 0L
    @Volatile private var cacheStartMs = 0L
    val bufferedStartPositionMs: Long get() = cacheStartMs
    @Volatile private var waitingCache = false
    @Volatile private var seeking = false
    @Volatile private var seekTargetMs = -1L
    @Volatile private var seekStartedAtMs = 0L
    @Volatile private var eof = false
    @Volatile private var width = 0
    @Volatile private var height = 0
    @Volatile private var par = 1f // pixel aspect = (dw/dh)/(w/h), from mpv's display size
    @Volatile private var videoCodec: String? = null
    @Volatile private var videoTransfer: String? = null
    @Volatile private var videoPrimaries: String? = null
    @Volatile private var outputPrimaries: String? = null
    @Volatile private var outputGamma: String? = null
    @Volatile private var audioCodec: String? = null
    @Volatile private var audioChannels = 0
    @Volatile private var fps = 0f
    @Volatile private var hwdecCurrent: String? = null
    @Volatile private var dvProfile = 0
    @Volatile private var speed = 1f
    @Volatile private var tracks: Tracks = Tracks.EMPTY
    private var trackParams: TrackSelectionParameters = TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT
    private var lastTrackRead = 0L
    private var firstFrameSent = false
    private var newFrame = false
    @Volatile private var proxy: MpvHttpProxy? = null
    private var lastDiagAtMs = 0L
    private var loadStartedAtMs = 0L
    /** Resume-buffer kind of the latest [load]; read by [create]/[applyBufferSettings] on the worker. */
    @Volatile private var resumeBufferKind: ResumeBufferKind = ResumeBufferKind.LongVideo

    override fun getState(): State {
        val cmds = Player.Commands.Builder().addAll(
            COMMAND_PLAY_PAUSE, COMMAND_PREPARE, COMMAND_STOP, COMMAND_RELEASE, COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            COMMAND_SEEK_TO_DEFAULT_POSITION, COMMAND_SEEK_BACK, COMMAND_SEEK_FORWARD, COMMAND_SET_SPEED_AND_PITCH,
            COMMAND_SET_VIDEO_SURFACE, COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_TIMELINE,
            COMMAND_GET_TRACKS, COMMAND_SET_TRACK_SELECTION_PARAMETERS,
        ).build()
        val b = State.Builder().setAvailableCommands(cmds).setTrackSelectionParameters(trackParams)
            .setPlayWhenReady(playWhenReady, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackParameters(PlaybackParameters(speed))
        if (!loaded) return b.setPlaybackState(STATE_IDLE).build()
        val state = when {
            eof -> STATE_ENDED
            waitingCache || seeking || width == 0 -> STATE_BUFFERING
            else -> STATE_READY
        }
        val item = MediaItemData.Builder("mpv").setIsSeekable(true)
            .setDurationUs(if (durMs > 0) durMs * 1000 else C.TIME_UNSET).setTracks(tracks).build()
        return b.setPlaylist(listOf(item)).setPlaybackState(state)
            .setIsLoading(waitingCache)
            .setContentPositionMs { livePos() }
            .setContentBufferedPositionMs { cacheEndMs.coerceAtLeast(livePos()).let { if (durMs > 0) it.coerceAtMost(durMs) else it } }
            .setVideoSize(if (width > 0) VideoSize(width, height, par) else VideoSize.UNKNOWN)
            .setNewlyRenderedFirstFrame(newFrame)
            .build()
    }

    private fun current(gen: Long) = !released && loaded && activeLoadGeneration == gen

    // Worker only. State and the single error notification are published together on main.
    private fun failLoad(gen: Long, message: String, cause: Throwable?, code: Int = PlaybackException.ERROR_CODE_IO_UNSPECIFIED) {
        if (!current(gen)) return
        if (failureGeneration == gen) return
        failureGeneration = gen
        cancelLoadWork()
        runCatching { mpv?.command("stop") }
        main.post {
            if (!current(gen)) return@post
            loaded = false
            textureView?.alpha = 1f
            invalidateState()
            if (!released && gen == activeLoadGeneration) onFatalError?.invoke(PlaybackException(message, cause, code))
        }
    }

    /** loadfile waiting for the first surface; touched only on the mpv worker thread. */
    private var pendingLoad: Runnable? = null

    private fun cancelLoadWork() {
        pendingLoad?.let(h::removeCallbacks); pendingLoad = null
        pollTask?.let(h::removeCallbacks); pollTask = null
        dispatchedGeneration = 0L; sourceId = null
        runCatching { proxy?.close() }; proxy = null
    }

    /** Replaces setMediaSource for the MPV route. */
    fun prewarm() {
        h.post {
            if (released || mpv != null) return@post
            runCatching { create().also { mpv = it } }
                .onFailure { Log.w(TAG, "native prewarm failed; will retry on load", it) }
        }
    }

    fun load(url: String, headers: Map<String, String>, startMs: Long, lan: Boolean = true, hls: Boolean = false, live: Boolean = false, parallelConnections: Int = 0, parallelBlockBytes: Int = 0, cacheKey: String? = null, startupConnections: Int = 0, bitrateBps: Long = 0L, parallelCeiling: Int = 0, resumeBufferKind: ResumeBufferKind = ResumeBufferKind.LongVideo, endpointPluginId: String? = null) {
        if (released) return
        val loadGen = ++activeLoadGeneration
        loaded = true; durMs = C.TIME_UNSET; posAt = 0L
        waitingCache = false; seeking = false; seekTargetMs = -1L; eof = false
        width = 0; height = 0; par = 1f; freshFrames = 0; newFrame = false; firstFrameSent = false
        tracks = Tracks.EMPTY; videoCodec = null; audioCodec = null; audioChannels = 0; dvProfile = 0
        videoTransfer = null; videoPrimaries = null; outputPrimaries = null; outputGamma = null; fps = 0f; hwdecCurrent = null
        this.resumeBufferKind = resumeBufferKind
        posMs = startMs.coerceAtLeast(0L)
        loadStartedAtMs = android.os.SystemClock.elapsedRealtime()
        // StartupLog-clock twin of loadStartedAtMs, captured at the same instant: trace durations are measured
        // on StartupLog.now()'s clock, and subtracting across clocks (elapsedRealtime vs nanoTime) is garbage.
        val loadStartNow = StartupLog.now()
        val startupGen = StartupLog.generation()
        cacheStartMs = startMs.coerceAtLeast(0L); cacheEndMs = cacheStartMs
        // Hide any stale buffer from the previous session until the first correctly-sized frame arrives.
        textureView?.alpha = 0f
        h.post {
            if (!current(loadGen)) return@post
            cancelLoadWork()
            consecutivePollFailures = 0
            failureGeneration = 0L
            lastTrackRead = 0L
            val p = runCatching { mpv ?: create().also { mpv = it } }.getOrElse {
                failLoad(loadGen, "MPV initialization failed", it, PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK); return@post
            }
            if (!current(loadGen)) return@post
            // Keep attributed HTTP requests and redirects on PlayerHttp, even with a single connection.
            val px = if (MpvHttpProxy.useProxy(url, hls, live, parallelConnections, endpointPluginId) || endpointPluginId != null) runCatching {
                MpvHttpProxy(url, headers, if (endpointPluginId != null) false else lan, parallelConnections, parallelBlockBytes, cacheKey, startupConnections, bitrateBps, parallelCeiling, endpointPluginId) { instance, error ->
                    h.post {
                        if (current(loadGen) && dispatchedGeneration == loadGen && proxy === instance && failureGeneration != loadGen) {
                            failLoad(loadGen, "MPV upstream request failed", error,
                                if (error is MpvHttpStatusException) PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS else PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
                        }
                    }
                }
            }.getOrElse { e ->
                Log.w(TAG, "proxy start failed", e)
                if (endpointPluginId != null) { failLoad(loadGen, "Guarded plugin proxy failed to start", e); return@post }
                null
            } else null
            proxy = px
            if (!current(loadGen)) return@post
            if (px == null && !MpvHttpProxy.directAllowed(url, hls, live, endpointPluginId, File(EpisodeCache.folder))) {
                Log.w(TAG, "refusing unchecked direct load for attributed plugin stream hls=$hls live=$live")
                failLoad(loadGen, "Guarded plugin proxy unavailable", null)
                return@post
            }
            val surface = output.current
            val nativeHeaders = if (px != null) emptyMap() else headers
            runCatching {
                // Empty clears credentials on a reused player, including the loopback proxy route.
                p.setProperty("http-header-fields", mpvHeaderFields(nativeHeaders))
                p.setProperty("start", if (startMs > 0) "%.3f".format(startMs / 1000.0) else "none")
                p.setProperty("pause", !playWhenReady)
                if (surface != null && surface === output.current) attachSurface(p, surface)
            }.onFailure { failLoad(loadGen, "MPV load setup failed", it); return@post }
            val go = MpvPendingLoad(loadGen) {
                // Buffer settings are (re)issued right before loadfile, not only at create():
                // the mpv instance is prewarm-reused, so values read at create() may be stale
                // by the time a load actually happens. See applyBufferSettings for the
                // MPV-vs-ExoPlayer resume-cushion difference.
                applyBufferSettings(p, resumeBufferKind)
                p.setProperty("speed", speed.toDouble())
                if (px == null) {
                    // Direct route: mpv's internal HTTP open is not observable from here, so openMs is the
                    // loadfile dispatch instant relative to load start. The proxy route must not pre-record
                    // here: recordOpen is first-write-wins and would shadow the proxy's measured openMs.
                    // probeMs stays "-" on this route: direct mpv exposes no length-probe hook.
                    StartupLog.recordOpen(startupGen, StartupLog.now() - loadStartNow)
                }
                if (current(loadGen)) {
                    sourceId = p.command("loadfile", px?.url ?: url)
                        ?: throw IOException("MPV loadfile returned no source id")
                    dispatchedGeneration = loadGen
                    Log.i(TAG, "load startMs=$startMs headers=${nativeHeaders.keys} surface=${output.current != null}")
                }
            }
            val dispatch = Runnable {
                if (!current(loadGen)) return@Runnable
                pendingLoad = null
                runCatching { go.runIfCurrent(activeLoadGeneration) }
                    .onFailure { failLoad(loadGen, "MPV load command failed", it) }
                if (dispatchedGeneration == loadGen) {
                    pollTask = Runnable { poll(loadGen) }
                    h.postDelayed(pollTask!!, POLL_MS)
                }
            }
            if (surface != null && surface === output.current) dispatch.run() else {
                // Without a surface the decoder initialises against NULL and only recovers on a later vid reinit (~15 s).
                pendingLoad = dispatch
                h.postDelayed(dispatch, 1_500)
            }
        }
        invalidateState()
    }

    /** Resume cushion in seconds for [kind] from settings; the kind's default if prefs are unreadable, never throws into load. */
    private fun resumeBufferSec(kind: ResumeBufferKind): Double =
        runCatching { PlaybackSettings.resumeBufferMs(kind) }.getOrDefault(kind.defaultMs) / 1000.0

    /** Prebuffer byte ceiling in MiB from settings; defaults if prefs are unreadable, never throws into load. */
    private fun maxPrebufferMb(): Int =
        runCatching { PlaybackSettings.maxPrebufferMb }.getOrDefault(PlaybackSettingsStore.DEFAULT_MAX_PREBUFFER_MB)

    /**
     * Issues the current buffer settings to a live mpv instance before loadfile.
     *
     * MPV difference vs ExoPlayer: cache-pause-wait is a single knob governing
     * both the initial pause and resume-after-cache, so Exo's split (cold
     * start ~1.5 s, resume per setting) cannot be expressed. cache-pause-initial=no
     * therefore lets cold playback show a frame as soon as data arrives, while
     * cache-pause-wait carries the user's resume setting. Whether a seek's
     * paused-for-cache also waits cache-pause-wait, and whether these
     * properties are writable at runtime on this libmpv build, still need
     * on-device verification — a failed write is logged, never fatal.
     */
    private fun applyBufferSettings(p: MpvPlayer, kind: ResumeBufferKind) {
        val settings = listOf(
            "cache-pause-wait" to resumeBufferSec(kind).toString(),
            "demuxer-max-bytes" to "${maxPrebufferMb()}MiB",
            "cache-pause-initial" to "no",
        )
        for ((name, value) in settings) {
            runCatching { p.setProperty(name, value) }
                .onFailure { Log.w(TAG, "buffer setting $name=$value failed", it) }
        }
        Log.i(TAG, "buffer settings " + settings.joinToString(" ") { "${it.first}=${it.second}" })
    }

    private fun create(): MpvPlayer {
        val nativeP5 = hasNativeP5()
        val displaySupportsDv = displaySupportsDolbyVision()
        // On a DV-capable display, use the same native DV decoder path that Exo uses and that
        // the earlier MPV spike verified as color-correct. Only reshape P5 with libplacebo when
        // the device cannot natively decode/display DV.
        val routeNativeP5 = nativeP5 && displaySupportsDv
        val opts = GpuVoPolicy.dvDecoderOptions("auto", displaySupportsDv, doviProfile = 5, nativeP5Decoder = nativeP5)
        val reshape = GpuVoPolicy.needsDvReshaping(5, "auto", routeNativeP5, softwareDecode = !routeNativeP5)
        val vo = GpuVoPolicy.targetFor(if (reshape) setOf(GpuVoPolicy.REASON_DV_RESHAPE) else emptySet()) ?: "gpu-next"
        Log.i(TAG, "route nativeP5Candidate=$nativeP5 displaySupportsDv=$displaySupportsDv routeNativeP5=$routeNativeP5 dolby_vision=${opts.dolbyVision} reshape=$reshape vo=$vo")
        val p = MpvPlayer.create(ctx, this, hookTimeoutMillis = 3_000) {
            setOption("vo", vo)
            setOption("gpu-context", "android")
            setOption("hwdec", "mediacodec-copy")
            setOption("vd-lavc-o", "dolby_vision=${if (opts.dolbyVision) 1 else 0}")
            setOption("target-colorspace-hint", "no")
            setOption("hr-seek", "no") // resume at the keyframe before startAt: on slow lines exact seek costs ~4 s of download+decode
            setOption("keep-open", "yes") // stay on the last frame at EOF so eof-reached is observable
            // Keep scaletempo2 permanently in the chain: mpv's auto-insert on speed != 1 reinitialises the AO
            // (AudioTrack rebuild), freezing video ~1 s on every hold-to-speed-up.
            setOption("audio-pitch-correction", "no")
            setOption("af", "scaletempo2")
            // Proxy streams default to ~1 s readahead; at 2-3x hold-to-speed-up that drains instantly and
            // stalls on release. Force a real cache and drop late frames at the decoder (mediacodec-copy is copy-bound).
            setOption("cache", "yes")
            // Duration ceilings stay: cache-secs/readahead and the byte ceiling
            // below race, whichever hits first wins (Exo's 90 s differs; that
            // pre-existing gap is not closed here). The PlaybackSettings reads
            // are initial values only — load() re-issues them via setProperty
            // before loadfile because this instance may be prewarm-reused.
            setOption("cache-secs", "30")
            setOption("demuxer-readahead-secs", "20")
            setOption("demuxer-max-bytes", "${maxPrebufferMb()}MiB")
            setOption("cache-pause-wait", resumeBufferSec(resumeBufferKind).toString())
            setOption("cache-pause-initial", "no")
            setOption("demuxer-max-back-bytes", "16MiB")
            setOption("framedrop", "decoder+vo")
            setOption("msg-level", "all=warn")
        }
        return p
    }

    private fun poll(gen: Long) {
        val p = mpv ?: return
        if (!current(gen) || dispatchedGeneration != gen) return
        try {
            val position = p.getDouble("time-pos")
            val duration = p.getDouble("duration")
            // demuxer-cache-time is an absolute end timestamp; duration alone is not necessarily forward of pos.
            val cacheTime = p.getDouble("demuxer-cache-time")
            val pausedForCache = p.getFlag("paused-for-cache") == true
            val ended = p.getFlag("eof-reached") == true
            val nowElapsed = android.os.SystemClock.elapsedRealtime()
            if (nowElapsed - lastDiagAtMs >= DIAG_INTERVAL_MS) {
                lastDiagAtMs = nowElapsed
                Log.i(TAG, "diag speed=$speed ao=${p.getString("current-ao") ?: "?"} " +
                    "cacheSpeed=${p.getInt("cache-speed") ?: -1}Bps pausedForCache=$pausedForCache " +
                    "drop=${p.getInt("frame-drop-count") ?: -1}/${p.getInt("decoder-frame-drop-count") ?: -1} " +
                    "posMs=${livePos()} cacheEndMs=$cacheEndMs seek=$seeking")
            }
            val w = p.getInt("video-params/w") ?: 0; val hh = p.getInt("video-params/h") ?: 0
            val dw = p.getInt("dwidth") ?: w; val dh = p.getInt("dheight") ?: hh
            val transfer = p.getString("video-params/transfer") ?: p.getString("video-params/gamma")
            val primaries = p.getString("video-params/primaries")
            val outPrimaries = p.getString("video-out-params/primaries")
            val gamma = p.getString("video-out-params/gamma")
            val rate = (p.getDouble("estimated-vf-fps") ?: p.getDouble("container-fps") ?: 0.0).toFloat()
            val decoder = p.getString("hwdec-current")
            val profile = p.getInt("video-params/dolby-vision-profile")?.takeIf { it in 4..10 }
            val now = System.currentTimeMillis()
            val trackInfo = if (now - lastTrackRead >= 1_000) {
                lastTrackRead = now
                readSelectedTrackInfo(p)
            } else null
            consecutivePollFailures = 0
            main.post {
                if (!current(gen)) return@post
                if (!seeking && position != null) {
                    posMs = (position * 1000).toLong(); posAt = nowElapsed
                } else if (seeking && nowElapsed - seekStartedAtMs > SEEK_TIMEOUT_MS) {
                    Log.w(TAG, "seek timeout targetMs=$seekTargetMs posMs=$posMs")
                    seeking = false; seekTargetMs = -1L
                }
                duration?.let { durMs = (it * 1000).toLong() }
                cacheEndMs = (cacheTime?.let { (it * 1000).toLong() } ?: livePos()).coerceAtLeast(0L)
                cacheStartMs = livePos().coerceAtMost(cacheEndMs)
                waitingCache = pausedForCache; eof = ended
                if (w > 0 && hh > 0) {
                    width = w; height = hh
                    par = if (dw > 0 && dh > 0) (dw.toFloat() / dh) / (w.toFloat() / hh) else 1f
                }
                videoTransfer = transfer; videoPrimaries = primaries; outputPrimaries = outPrimaries; outputGamma = gamma
                fps = rate; hwdecCurrent = decoder
                profile?.let { dvProfile = it }
                trackInfo?.let {
                    tracks = it.tracks; videoCodec = it.video; audioCodec = it.audio
                    dvProfile = it.profile; audioChannels = it.channels
                }
                publishFrame()
            }
        } catch (e: Exception) {
            // Native diagnostic properties and optional track metadata are best effort.
            // Only failures from the polling cycle itself accumulate toward a load failure.
            consecutivePollFailures++
            Log.d(TAG, "poll failed count=$consecutivePollFailures: ${e.message}")
            if (consecutivePollFailures >= POLL_FAILURE_LIMIT) failLoad(gen, "MPV status polling failed", e)
        }
        if (current(gen)) pollTask?.let { h.postDelayed(it, POLL_MS) }
    }

    private fun publishFrame() {
        if (!firstFrameSent && width > 0 && aspectSettled()) {
            textureView?.alpha = 1f
            // SimpleBasePlayer turns a one-shot newlyRenderedFirstFrame into Listener.onRenderedFirstFrame.
            Log.i(TAG, "first-frame elapsedMs=${(android.os.SystemClock.elapsedRealtime() - loadStartedAtMs).coerceAtLeast(0L)} startMs=$posMs")
            firstFrameSent = true; newFrame = true; invalidateState(); newFrame = false
        } else invalidateState()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        this.playWhenReady = playWhenReady
        val gen = activeLoadGeneration
        h.post { if (current(gen)) runCatching { mpv?.setProperty("pause", !playWhenReady) } }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val target = positionMs.coerceAtLeast(0L)
        posMs = target; seeking = true; eof = false
        seekTargetMs = target
        seekStartedAtMs = android.os.SystemClock.elapsedRealtime()
        Log.i(TAG, "seek request targetMs=$target fromMs=${livePos()}")
        val gen = activeLoadGeneration
        h.post {
            if (!current(gen)) return@post
            runCatching { mpv?.command("seek", "%.3f".format(target / 1000.0), "absolute+keyframes") }
                .onFailure {
                    Log.w(TAG, "seek failed", it)
                    main.post { if (current(gen)) { seeking = false; seekTargetMs = -1L; invalidateState() } }
                }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        // Rebase interpolation on the old speed so the position doesn't jump at the switch.
        val now = livePos()
        posMs = now; posAt = android.os.SystemClock.elapsedRealtime()
        speed = playbackParameters.speed
        h.removeCallbacks(applySpeedRunnable)
        pendingSpeed = playbackParameters.speed
        h.postDelayed(applySpeedRunnable, SPEED_COALESCE_MS)
        return Futures.immediateVoidFuture()
    }

    @Volatile private var pendingSpeed = 1f
    private val applySpeedRunnable = Runnable {
        if (released || !loaded) return@Runnable
        runCatching { mpv?.setProperty("speed", pendingSpeed.toDouble()) }
            .onFailure { Log.w(TAG, "speed apply failed", it) }
    }

    /** mpv track-list → media3 Tracks; one group per mpv track, group id "mpv:<type>:<id>". */
    private fun readTracks(p: MpvPlayer): Tracks {
        val n = p.getInt("track-list/count") ?: 0
        if (n <= 0) return Tracks.EMPTY
        val groups = ArrayList<Tracks.Group>()
        for (i in 0 until n) {
            val pre = "track-list/$i/"
            val kind = p.getString(pre + "type") ?: continue
            val type = when (kind) { "audio" -> C.TRACK_TYPE_AUDIO; "sub" -> C.TRACK_TYPE_TEXT; "video" -> C.TRACK_TYPE_VIDEO; else -> continue }
            if (type == C.TRACK_TYPE_VIDEO && p.getFlag(pre + "albumart") == true) continue
            val id = p.getInt(pre + "id") ?: continue
            val f = Format.Builder().setId("$kind:$id")
                .setLabel(p.getString(pre + "title")?.takeIf { it.isNotBlank() })
                .setLanguage(p.getString(pre + "lang")?.takeIf { it.isNotBlank() })
                .setCodecs(p.getString(pre + "codec"))
                .apply { p.getInt(pre + "demux-channel-count")?.takeIf { it > 0 }?.let { setChannelCount(it) } }
                .build()
            val selected = p.getFlag(pre + "selected") == true
            groups.add(Tracks.Group(TrackGroup("mpv:$kind:$id", f), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(selected)))
        }
        return if (groups.isEmpty()) Tracks.EMPTY else Tracks(groups)
    }

    private class TrackInfo(val tracks: Tracks, val video: String?, val audio: String?, val channels: Int, val profile: Int)

    private fun readSelectedTrackInfo(p: MpvPlayer): TrackInfo {
        val n = p.getInt("track-list/count") ?: 0
        var vc: String? = null
        var ac: String? = null
        var channels = 0
        var profile = 0
        for (i in 0 until n) {
            val pre = "track-list/$i/"
            if (p.getFlag(pre + "selected") != true) continue
            when (p.getString(pre + "type")) {
                "video" -> {
                    vc = p.getString(pre + "codec")
                    profile = p.getInt(pre + "dolby-vision-profile") ?: TechTags.dolbyProfileOf(vc)
                }
                "audio" -> { ac = p.getString(pre + "codec"); channels = p.getInt(pre + "demux-channel-count") ?: 0 }
            }
        }
        return TrackInfo(readTracks(p), vc, ac, channels, profile)
    }

    fun techTags(quality: String?): TechTags {
        val dolbyVision = videoCodec?.startsWith("dv", ignoreCase = true) == true || videoCodec?.startsWith("dav1", ignoreCase = true) == true
        val transfer = videoTransfer.orEmpty().lowercase()
        val primaries = videoPrimaries.orEmpty().lowercase()
        val range = when {
            dolbyVision -> when (dvProfile) { 8 -> "DV P8.1"; in 4..10 -> "DV P$dvProfile"; else -> "Dolby Vision" }
            "hlg" in transfer -> "HLG"
            "pq" in transfer || "st2084" in transfer -> "HDR10"
            else -> "SDR"
        }
        val codec = when {
            dolbyVision && (videoCodec.orEmpty().startsWith("dvhe") || videoCodec.orEmpty().startsWith("dvh")) -> "HEVC"
            dolbyVision -> "AV1"
            videoCodec?.contains("hevc", true) == true || videoCodec?.contains("h265", true) == true -> "HEVC"
            videoCodec?.contains("h264", true) == true || videoCodec?.contains("avc", true) == true -> "H.264"
            videoCodec?.contains("av1", true) == true -> "AV1"
            else -> null
        }
        val res = quality?.takeIf { Regex("\\d{3,4}[pP]").matches(it) }?.uppercase()
            ?: height.takeIf { it > 0 }?.let { "${it}P" }
        val audio = TechTags.audioName(audioCodec)?.let { name -> if (audioChannels > 0) "$name $audioChannels.0" else name }
        val rate = fps.takeIf { it >= 48 }?.toInt()
        return TechTags(res, range, codec, audio, rate, dvProfile)
    }

    fun decoderInfo(): String = hwdecCurrent ?: "software / unresolved"
    fun outputColorInfo(): String = "${outputPrimaries ?: "?"}/${outputGamma ?: "?"}"

    override fun handleSetTrackSelectionParameters(trackSelectionParameters: TrackSelectionParameters): ListenableFuture<*> {
        trackParams = trackSelectionParameters
        fun idFor(type: Int): String? = trackSelectionParameters.overrides.values
            .firstOrNull { it.type == type }?.mediaTrackGroup?.id?.substringAfterLast(':')
        val aid = idFor(C.TRACK_TYPE_AUDIO)
        val textOff = C.TRACK_TYPE_TEXT in trackSelectionParameters.disabledTrackTypes
        val sid = if (textOff) "no" else idFor(C.TRACK_TYPE_TEXT)
        val gen = activeLoadGeneration
        h.post {
            if (!current(gen)) return@post
            val p = mpv ?: return@post
            aid?.let { p.setProperty("aid", it) }
            sid?.let { p.setProperty("sid", it) }
            val updated = readTracks(p)
            main.post { if (current(gen)) { tracks = updated; invalidateState() } }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleStop(): ListenableFuture<*> {
        val gen = ++activeLoadGeneration
        loaded = false
        textureView?.alpha = 1f
        h.post {
            if (released || gen != activeLoadGeneration) return@post
            cancelLoadWork()
            runCatching { mpv?.command("stop") }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        released = true
        onFatalError = null
        detachTexture()
        videoOutput = null
        output.replace(null)
        // Let previously queued surface retirements drain before closing the worker.
        h.post {
            cancelLoadWork()
            runCatching { mpv?.close() }; mpv = null
            surfaceBindings.close().forEach { it.release() }
            worker.quitSafely()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        mediaItems.firstOrNull()?.localConfiguration?.uri?.toString()?.let { load(it, emptyMap(), startPositionMs.coerceAtLeast(0L)) }
        return Futures.immediateVoidFuture()
    }

    // ── video output ─────────────────────────────────────────────────────────────────────────────────────

    override fun handleSetVideoOutput(videoOutput: Any): ListenableFuture<*> {
        this.videoOutput = videoOutput
        if (videoOutput !is TextureView) detachTexture()
        when (videoOutput) {
            is TextureView -> attachTexture(videoOutput)
            is SurfaceView -> setSurface(videoOutput.holder.surface)
            is SurfaceHolder -> setSurface(videoOutput.surface)
            is Surface -> setSurface(videoOutput)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleClearVideoOutput(videoOutput: Any?): ListenableFuture<*> {
        if (videoOutput != null && videoOutput !== this.videoOutput) return Futures.immediateVoidFuture()
        this.videoOutput = null
        detachTexture()
        setSurface(null)
        return Futures.immediateVoidFuture()
    }

    /** Latest TextureView size; applied synchronously before every attachSurfaces so mpv never renders at a default size. */
    @Volatile private var surfW = 0
    @Volatile private var surfH = 0

    /** True once the TextureView has been laid out to the video's aspect, so the first frame is not stretched. */
    private fun aspectSettled(): Boolean {
        if (surfW <= 0 || surfH <= 0 || width <= 0 || height <= 0) return false
        val va = width * par.toDouble() / height
        val sa = surfW.toDouble() / surfH
        return kotlin.math.abs(va - sa) / va < 0.02 && freshFrames >= 2
    }
    /** Frames the TextureView received since its last size change; stale buffers are drawn stretched until mpv re-renders. */
    @Volatile private var freshFrames = 0

    /** mpv worker thread only. */
    private fun presize(p: MpvPlayer) {
        if (surfW > 0 && surfH > 0) runCatching { p.setProperty("android-surface-size", "${surfW}x$surfH") }
    }

    private fun surfaceSize(w: Int, hh: Int) {
        if (w <= 0 || hh <= 0) return
        if (w != surfW || hh != surfH) freshFrames = 0
        surfW = w; surfH = hh
        val gen = surfaceGeneration
        h.post { if (!released && gen == surfaceGeneration) mpv?.let(::presize) }
    }

    private val textureListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, hh: Int) {
            if (textureView?.surfaceTexture !== st) return
            surfaceSize(w, hh)
            setSurface(Surface(st), owned = true)
        }
        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, hh: Int) {
            if (textureView?.surfaceTexture === st) surfaceSize(w, hh)
        }
        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
            if (textureView?.surfaceTexture === st) setSurface(null)
            return true
        }
        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
            if (textureView?.surfaceTexture === st) freshFrames++
        }
    }

    private fun attachTexture(tv: TextureView) {
        if (tv === textureView) return
        detachTexture()
        textureView = tv
        if (loaded && !firstFrameSent) tv.alpha = 0f
        tv.surfaceTextureListener = textureListener
        val st = tv.surfaceTexture
        if (st != null) textureListener.onSurfaceTextureAvailable(st, tv.width, tv.height) else setSurface(null)
    }

    private fun detachTexture() {
        textureView?.let {
            if (it.surfaceTextureListener === textureListener) {
                it.surfaceTextureListener = null
                it.alpha = 1f
            }
        }
        textureView = null
        surfW = 0; surfH = 0; freshFrames = 0
    }

    private fun attachSurface(p: MpvPlayer, s: Surface) {
        presize(p)
        p.attachSurfaces(s, null, ++attachGeneration, 0L)
        val retired = surfaceBindings.attached(s)
        retired.forEach { it.release() }
        p.setProperty("vid", "auto")
    }

    private fun setSurface(s: Surface?, owned: Boolean = false) {
        if (released) {
            if (owned) s?.release()
            return
        }
        val gen = ++surfaceGeneration
        val oldOwned = output.replace(s, owned)
        if (owned) surfaceBindings.own(s)
        if (oldOwned != null) surfaceBindings.retire(oldOwned)
        freshFrames = 0
        h.post {
            if (released || gen != surfaceGeneration) { releaseIfUnbound(oldOwned); return@post }
            val p = mpv
            if (p == null) { releaseIfUnbound(oldOwned); return@post }
            if (s == null) {
                runCatching { p.setProperty("vid", "no") }
                    .onFailure { Log.w(TAG, "disable video output failed", it) }
                // mpv has no detach operation; vid=no only disables rendering. Keep the
                // last successfully attached Surface alive until another attach or close.
                releaseIfUnbound(oldOwned)
            }
            else try {
                attachSurface(p, s)
                if (!released && gen == surfaceGeneration) pendingLoad?.let { h.removeCallbacks(it); it.run() }
            } catch (e: Exception) {
                Log.w(TAG, "surface attach failed", e)
            }
            releaseIfUnbound(oldOwned)
        }
    }

    private fun releaseIfUnbound(surface: Surface?) {
        if (surfaceBindings.discardUnbound(surface)) surface?.release()
    }

    // ── mpv callbacks (mpv thread) ──────────────────────────────────────────────────────────────────────

    override fun onPropertyChange(change: PropertyChange) {}
    override fun onEvent(event: MpvEvent) {
        if (event is MpvEvent.LogMessage || released) return
        val gen = activeLoadGeneration
        // Serialize with loadfile so even a synchronous native error sees the returned source ID.
        h.post {
            if (!current(gen) || dispatchedGeneration != gen) return@post
            if (sourceId == null || event.sourceId == null || sourceId != event.sourceId) return@post
            when (event) {
                is MpvEvent.StartFile -> Unit
                // loadfile returns before the old file's properties have been replaced.
                is MpvEvent.FileLoaded -> if (pollTask == null) {
                    pollTask = Runnable { poll(gen) }
                    poll(gen)
                }
                is MpvEvent.PlaybackRestart -> main.post {
                    if (current(gen)) { seeking = false; seekTargetMs = -1L }
                }
                is MpvEvent.EndFile -> if (event.reason == EndFileReason.Error) {
                    val code = when (event.error) {
                        MpvError.UnknownFormat -> PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
                        MpvError.AoInitFailed -> PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED
                        // Output initialization alone gives no evidence of a decoder or GPU effect failure.
                        MpvError.VoInitFailed -> PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK
                        MpvError.LoadingFailed -> PlaybackException.ERROR_CODE_IO_UNSPECIFIED
                        else -> PlaybackException.ERROR_CODE_UNSPECIFIED
                    }
                    failLoad(gen, "MPV playback failed (${event.error})", null, code)
                }
                else -> Unit
            }
        }
    }

    companion object {
        const val TAG = "IDJ-MPV"
        private const val POLL_MS = 250L
        private const val POLL_FAILURE_LIMIT = 3
        private const val DIAG_INTERVAL_MS = 1_000L
        private const val SPEED_COALESCE_MS = 24L
        private const val SEEK_TIMEOUT_MS = 15_000L
        private const val WARM_TTL_MS = 60_000L
        private val warmLock = Any()
        private val warmExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "mpv-warm").apply { isDaemon = true } }
        private val warmMain = Handler(Looper.getMainLooper())
        private var warmed: MpvMediaPlayer? = null
        private var warming = false
        private var warmGeneration = 0L

        fun prewarmPool(ctx: Context) {
            synchronized(warmLock) {
                if (warming || warmed != null) return
                warming = true
            }
            warmExecutor.execute {
                val candidate = runCatching { MpvMediaPlayer(ctx.applicationContext).also { it.prewarm() } }.getOrNull()
                synchronized(warmLock) {
                    if (candidate != null && warmed == null) {
                        warmed = candidate
                        val generation = ++warmGeneration
                        warmMain.postDelayed({
                            val expire = synchronized(warmLock) {
                                if (warmGeneration == generation && warmed === candidate) { warmed = null; true } else false
                            }
                            if (expire) candidate.release()
                        }, WARM_TTL_MS)
                    } else candidate?.release()
                    warming = false
                }
            }
        }

        fun acquire(ctx: Context): MpvMediaPlayer = synchronized(warmLock) {
            warmGeneration++
            warmed.also { warmed = null } ?: MpvMediaPlayer(ctx.applicationContext)
        }

        fun hasNativeP5(): Boolean = runCatching { GpuVoPolicy.nativeDvDecoder(MediaCodecQuery.dvDecoderCandidates, 5) != null }.getOrDefault(false)

        private fun MpvMediaPlayer.displaySupportsDolbyVision(): Boolean = runCatching {
            val manager = ctx.getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager
                ?: return@runCatching false
            val display = manager.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return@runCatching false
            android.view.Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in
                (display.hdrCapabilities?.supportedHdrTypes ?: intArrayOf())
        }.getOrDefault(false)

        /** Opt-in only until stalls are fixed and verified on device; native DV P5 auto-route disabled. */
        fun eligible(experimentalOptIn: Boolean): Boolean = android.os.Build.VERSION.SDK_INT >= 25 && experimentalOptIn
    }
}
