@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.iduanju.jiebudiao.ui.player

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.preload.BasePreloadManager
import androidx.media3.exoplayer.source.preload.PreloadException
import com.iduanju.jiebudiao.BuildConfig
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGEpisode
import com.iduanju.jiebudiao.core.hongguo.HGPlayLine
import com.iduanju.jiebudiao.core.hongguo.HGSeriesDetail
import com.iduanju.jiebudiao.core.hongguo.HGStream
import com.iduanju.jiebudiao.core.tvbox.Programme
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.ui.UiEvidence
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** A resolved video queue whose owner manages chapter loading and the player lifetime. */
class VideoQueueSession(val player: ExoPlayer, val detail: HGSeriesDetail, val index: Int,
    val loading: Boolean, val failure: String?, val select: (Int) -> Unit)

/** High-frequency playback state. Read it in lambdas / draw blocks only, never in a screen's composition. */
@Stable
class PlaybackClock {
    companion object {
        internal fun clampBufferedStart(startMs: Long, bufferedMs: Long): Long = startMs.coerceIn(0L, bufferedMs.coerceAtLeast(0L))
    }
    var pos by mutableLongStateOf(0L)
        internal set
    var dur by mutableLongStateOf(0L)
        internal set
    var buffered by mutableLongStateOf(0L)
        internal set
    var bufferedStart by mutableLongStateOf(0L)
        internal set

    private var seekHoldTargetMs: Long = -1L
    private var seekHoldSoftUntilMs: Long = 0L
    private var seekHoldHardUntilMs: Long = 0L

    internal fun activeSeekTargetMs(nowMs: Long = android.os.SystemClock.elapsedRealtime()): Long? =
        if (seekHoldTargetMs >= 0L && nowMs < seekHoldHardUntilMs) seekHoldTargetMs else null

    internal fun beginSeekHold(
        targetMs: Long,
        nowMs: Long = android.os.SystemClock.elapsedRealtime(),
        softWindowMs: Long = 3_000L,
        hardWindowMs: Long = 10_000L,
    ) {
        val clamped = targetMs.coerceAtLeast(0L)
        seekHoldTargetMs = clamped
        seekHoldSoftUntilMs = nowMs + softWindowMs
        seekHoldHardUntilMs = nowMs + hardWindowMs
        pos = clamped
    }

    internal fun clearSeekHold() {
        seekHoldTargetMs = -1L
        seekHoldSoftUntilMs = 0L
        seekHoldHardUntilMs = 0L
    }

    /**
     * Applies a player clock sample without snapping the scrubber back to 0 during long-video seeks:
     * - keeps the seek target while buffering/seeking until the engine settles near the target (or hard timeout);
     * - preserves a previously known positive duration when ExoPlayer transiently reports `C.TIME_UNSET` (`<= 0`).
     */
    internal fun updateFromPlayer(
        rawPosMs: Long,
        rawDurMs: Long,
        rawBufferedMs: Long,
        rawBufferedStartMs: Long = 0L,
        live: Boolean,
        buffering: Boolean,
        nowMs: Long = android.os.SystemClock.elapsedRealtime(),
    ) {
        val safePos = rawPosMs.coerceAtLeast(0L)
        val shownPos = if (seekHoldTargetMs >= 0L) {
            val settled = !buffering && (kotlin.math.abs(safePos - seekHoldTargetMs) <= 1_500L || nowMs >= seekHoldSoftUntilMs)
            if (settled || nowMs >= seekHoldHardUntilMs) {
                clearSeekHold()
                safePos
            } else {
                seekHoldTargetMs
            }
        } else {
            safePos
        }
        pos = shownPos
        if (live) {
            dur = 0L
        } else if (rawDurMs > 0L) {
            dur = rawDurMs
        }
        buffered = rawBufferedMs.coerceAtLeast(0L)
        bufferedStart = clampBufferedStart(rawBufferedStartMs, buffered)
    }

    internal fun reset() {
        clearSeekHold()
        pos = 0L
        dur = 0L
        buffered = 0L
        bufferedStart = 0L
    }
}

internal object MpvRoutePolicy {
    fun canEnterMpv(experimentalOptIn: Boolean): Boolean = experimentalOptIn
    fun canSwitchEngine(toMpv: Boolean, experimentalOptIn: Boolean): Boolean = !toMpv || experimentalOptIn
    fun canRoute(isMpvPinned: Boolean, experimentalOptIn: Boolean, isAuto: Boolean = false): Boolean =
        (isMpvPinned || isAuto) && experimentalOptIn

    fun pluginCanUseMpv(uri: String, kind: MediaKind?, hls: Boolean, kindUnknown: Boolean, folder: File): Boolean {
        if (hls || kindUnknown || (kind != null && kind != MediaKind.Progressive)) return false
        val f = runCatching { File(uri).canonicalFile }.getOrNull() ?: return false
        val root = runCatching { folder.canonicalFile }.getOrNull() ?: return false
        return f.isFile && f.path.startsWith(root.path + File.separator)
    }

    fun isPluginMpvCompatible(endpointPluginId: String?, uri: String, kind: MediaKind?, hls: Boolean,
                              kindUnknown: Boolean, folder: File): Boolean =
        endpointPluginId == null || (isHttp(uri) && !hls && !kindUnknown && kind == MediaKind.Progressive) ||
            (uri.startsWith("/") && pluginCanUseMpv(uri, kind, hls, kindUnknown, folder))

    private fun isHttp(uri: String) = uri.startsWith("http://", true) || uri.startsWith("https://", true)
}

internal data class RecoveryIdentity(
    val epVid: String,
    val lineIndex: Int,
    val streamId: String,
    val url: String,
)

/** Resolve a requested stream against a fresh result without confusing reused IDs for identity. */
internal object ForcedStreamPolicy {
    fun select(
        streams: List<HGStream>,
        forced: HGStream,
        tried: Set<RecoveryIdentity> = emptySet(),
        epVid: String = "",
        lineIndex: Int = 0,
    ): HGStream? {
        fun isUntried(candidate: HGStream) = RecoveryIdentity(epVid, lineIndex, candidate.streamId, candidate.url) !in tried
        val eligible = streams.filter(::isUntried)
        val requestedIdentity = RecoveryIdentity(epVid, lineIndex, forced.streamId, forced.url)
        return eligible.firstOrNull { RecoveryIdentity(epVid, lineIndex, it.streamId, it.url) == requestedIdentity }
            // A reused stream ID is not enough to recover a failed/preview URL. Keep it out
            // of the legacy quality fallback unless the complete identity matched above.
            ?: forced.quality?.let { quality ->
                eligible.filter { it.streamId != forced.streamId && it.quality == quality }.singleOrNull()
            }
    }
}

/** One selectable audio / subtitle track. */
@Stable
class TrackChoice(val label: String, val detail: String, val selected: Boolean, internal val group: Tracks.Group, internal val index: Int)

/**
 * What an episode end means, decided without the player so unit tests can pin it: a preview fragment
 * never advances the series — it hands over to an untried complete stream when one exists and otherwise
 * stops in place. Only a complete stream may auto-next or finish the series.
 */
internal object EndedDecision {
    enum class Action { Next, Final, SwitchToComplete, StopAtPreview, Stay }

    fun decide(preview: Boolean, hasCompleteUntried: Boolean, autoNext: Boolean, hasNext: Boolean): Action = when {
        preview && hasCompleteUntried -> Action.SwitchToComplete
        preview -> Action.StopAtPreview
        hasNext && autoNext -> Action.Next
        hasNext -> Action.Stay
        else -> Action.Final
    }
}

/**
 * Which rebuffer spell is still open, decided without the player so unit tests can pin it: a spell
 * interrupted by a watchdog / load / release / failover is ended exactly once, with the reading taken
 * at the interrupt, and a repeat interrupt (the load that follows the watchdog, the clear that
 * follows the release, …) finds nothing to end again. [StartupLog.flushRebuffer] is idempotent on
 * its own; this gate is what stops the session from even asking twice, and from asking for a spell
 * that already ended normally. Main thread only, like the session that owns it.
 *
 * Spell edges are decided here, never from the session's `buffering` shadow flag: that flag is UI
 * state other paths rewrite (a seek's target frame rendering mid-BUFFERING used to clear it via
 * frameShown, so the later READY saw wasBuffering=false and the spell stayed open until release).
 * A start needs this gate's own previous-state edge into BUFFERING; an end needs only a
 * non-BUFFERING state while this gate holds the spell open — so no shadow-flag clear, from
 * frameShown or anywhere else, can swallow the READY that closes the spell, and a repeated READY
 * finds the gate already closed and ends nothing twice.
 */
internal class RebufferInterruptGate {
    /** What one playback-state event means for the spell account. */
    enum class Edge { None, Start, NormalEnd }

    private var activeGen: Long? = null
    private var prevState: Int? = null

    /** A spell opened for [gen]; the newest spell owns the gate (an older one was flushed by its load). */
    fun onStart(gen: Long) { activeGen = gen }

    /** The spell for [gen] ended on its own (BUFFERING → READY): no interrupt may end it again. */
    fun onNormalEnd(gen: Long) { if (activeGen == gen) activeGen = null }

    /** True exactly once per spell: the first interrupt of [gen]'s open spell consumes it. */
    fun tryInterrupt(gen: Long): Boolean {
        if (activeGen != gen) return false
        activeGen = null
        return true
    }

    /**
     * One playback-state event for attempt [gen]; [eligible] is the session's firstFrame &&
     * mediaReady (startup buffering before the first frame is not a rebuffer spell). Start fires
     * only on the edge into BUFFERING and only when [gen]'s spell is not already open (a second
     * start inside an open spell keeps the first spell's clock and attribution, mirroring
     * [StartupLog.onRebufferStart]); NormalEnd fires on any non-BUFFERING state while [gen]'s
     * spell is open, whatever the previous state or the UI shadow flag say, and consumes the
     * spell so it can be reported exactly once. After a NormalEnd the next BUFFERING edge starts
     * a fresh spell in its turn.
     */
    fun onPlaybackState(state: Int, gen: Long, eligible: Boolean): Edge {
        val prev = prevState
        prevState = state
        return when {
            state == Player.STATE_BUFFERING ->
                if (prev != Player.STATE_BUFFERING && eligible && activeGen != gen) {
                    activeGen = gen
                    Edge.Start
                } else Edge.None
            activeGen == gen -> {
                activeGen = null
                Edge.NormalEnd
            }
            else -> Edge.None
        }
    }

    companion object {
        /**
         * The `buffering` UI flag after a frame is shown, from the player's real state: a frame
         * can render while still BUFFERING (a seek's target frame lands before the resume buffer
         * fills), and the waiting indicator must keep showing until playback actually resumes —
         * clearing it unconditionally hid the wait and, when spell edges read the same flag,
         * swallowed the READY that should have closed the spell.
         */
        fun bufferingAfterFrameShown(playbackState: Int): Boolean = playbackState == Player.STATE_BUFFERING

        /**
         * Buffered-ahead seconds at spell end, from the player's own positions; null when the player
         * reports no buffered position ([C.TIME_UNSET]) — an honest "-", never a guess. A buffered
         * position behind the playhead (a seek just landed) reads as 0, not a negative.
         */
        fun bufSec(bufferedMs: Long, currentMs: Long): Double? =
            if (bufferedMs == C.TIME_UNSET) null else (bufferedMs - currentMs).coerceAtLeast(0L) / 1000.0
    }
}

/**
 * Everything the one player knows, for every source: short drama, long video, TVBox VOD, TVBox live, novel video
 * books. It owns loading (resolve → open → first frame), lines and qualities, the first-frame watchdog with automatic
 * switching, progress and the sleep timer; the composables only read it and call it. Main thread only.
 */
@Stable
class PlayerSession internal constructor(
    private val ctx: Context,
    val seriesId: String,
    private val startEp: Int,
    queue: VideoQueueSession?,
    private val scope: CoroutineScope,
    private val startLineId: String? = null,
    private val tvPlayback: Boolean = false,
    private val forceStartFromBeginning: Boolean = false,
) {
    /** Auto uses stream/capability evidence; explicit EXO/MPV locks persist for the session. */
    private enum class PlaybackEngine { AUTO, EXO, MPV }
    private var playbackEngine = PlaybackEngine.AUTO
    private val decodeFailures = DecoderCaps.DecodeFailureMemory()
    private val mpvDecodeFailures = DecoderCaps.DecodeFailureMemory()
    /** One-shot Auto recovery hint, bound to the failed stream's episode/line identity. */
    private var preferExoAfterMpvFailureToken: RecoveryIdentity? = null
    private val lib = IdjApp.instance.library
    val fixture = BuildConfig.DEBUG && PlayerFixture.isFixture(seriesId)
    /** Chapters of a video book: the owner loads them and keeps the player. */
    val queued = queue != null
    private var queue: VideoQueueSession? = queue
    /**
     * Resume-buffer kind classified at construction from [seriesId] alone (detail
     * has not loaded, so channelList/replay cannot speak yet): a live channel
     * list (TVBox live or a `type: "live"` plugin) is Live, plugin
     * shortdrama/video and 红果 map per [resolveResumeBufferKind], queued novel
     * video and everything else is LongVideo. [resumeBufferKind] reclassifies
     * once session state exists.
     */
    private val initialResumeBufferKind: ResumeBufferKind = if (queued) ResumeBufferKind.LongVideo else
        resolveResumeBufferKind(
            isLive = com.iduanju.jiebudiao.data.Catalog.isLive(seriesId),
            pluginType = com.iduanju.jiebudiao.data.Catalog.pluginType(seriesId),
            isHongguo = com.iduanju.jiebudiao.data.Catalog.isHongguo(seriesId),
            isHuangguo = com.iduanju.jiebudiao.data.Catalog.isHuangguo(seriesId),
        )
    /**
     * The kind in force now: queued novel video and replay （回看， a finished
     * programme played as VOD) are LongVideo, the live signal is Live, otherwise
     * the construction-time classification. Read per judgement by the load
     * control's provider and per load by MPV/logs, so entering/leaving replay
     * switches the slider without rebuilding the player.
     */
    val resumeBufferKind: ResumeBufferKind get() = when {
        queued || replay != null -> ResumeBufferKind.LongVideo
        live -> ResumeBufferKind.Live
        else -> initialResumeBufferKind
    }
    private val playerWithPreload: PlayerFactory.PlayerWithPreload? =
        if (queue == null) PlayerFactory.createWithPreload(ctx, initialResumeBufferKind) { resumeBufferKind } else null
    val player: ExoPlayer = queue?.player ?: playerWithPreload!!.player.also { it.playWhenReady = true }
    /** Next-episode preload manager sharing [player]'s components; null when a queue owns the player. */
    val preloadManager: androidx.media3.exoplayer.source.preload.DefaultPreloadManager? get() = playerWithPreload?.preloadManager
    /** Episodes handed to [preloadManager], by episode index: vid to the item that was added. */
    private val preloadByIndex = HashMap<Int, Pair<String, MediaItem>>()
    /** Preload progress per vid for this session's manager entries (the manager's own completion callbacks). */
    private val preloadWarmStates = HashMap<String, WarmState>()
    private fun setPreloadWarmState(vid: String, state: WarmState) { preloadWarmStates[vid] = state }
    private fun preloadVidOf(item: MediaItem): String? = preloadByIndex.values.firstOrNull { it.second == item }?.first
    private val preloadListener = object : BasePreloadManager.Listener {
        override fun onCompleted(mediaItem: MediaItem) {
            preloadVidOf(mediaItem)?.let { setPreloadWarmState(it, WarmState.Done) }
        }
        override fun onError(error: PreloadException) {
            preloadVidOf(error.mediaItem)?.let { setPreloadWarmState(it, WarmState.Failed) }
        }
    }
    /** Non-null while this session plays through libmpv; Compose state so PlayerView rebinds its surface. */
    private var mpvPlayer by mutableStateOf<MpvMediaPlayer?>(null)
    @Volatile private var released = false
    /** The player the UI, clock and controls talk to: MPV when routed there, otherwise Exo. */
    val active: Player get() = mpvPlayer ?: player
    val usingMpv: Boolean get() = mpvPlayer != null
    val mpvDecoderInfo: String? get() = mpvPlayer?.decoderInfo()
    val mpvOutputColorInfo: String? get() = mpvPlayer?.outputColorInfo()
    val clock = PlaybackClock()
    val seekExtractor = SeekPreviewExtractor()

    // ── what is playing ─────────────────────────────────────────────────────────────────────────────────

    var detail by mutableStateOf<HGSeriesDetail?>(null)
        private set
    var epIndex by mutableIntStateOf(-1)
        private set
    private var lineIndex by mutableIntStateOf(0)
    val lines: List<HGPlayLine> get() = detail?.lines.orEmpty()
    val multiLine: Boolean get() = lines.size > 1
    val line: HGPlayLine? get() = lines.getOrNull(lineIndex)
    val currentLineIndex: Int get() = lineIndex
    /** Episodes of the current line (the default line's when the title has one). */
    val episodes: List<HGEpisode> get() = line?.episodes?.takeIf { it.isNotEmpty() } ?: detail?.episodes.orEmpty()
    val episode: HGEpisode? get() = episodes.getOrNull(epIndex)
    /** A live channel list: episodes are channels, navigation wraps around, nothing is resumed. */
    val channelList: Boolean get() = detail?.isLive == true
    /** 回看: the finished programme being played instead of the live signal. */
    var replay by mutableStateOf<Programme?>(null)
        private set
    /** Playing the live signal: no time line, speed or seeking. */
    val live: Boolean get() = channelList && replay == null
    val hasPrev: Boolean get() = if (channelList) episodes.size > 1 else epIndex > 0
    val hasNext: Boolean get() = if (channelList) episodes.size > 1 else epIndex >= 0 && epIndex + 1 < episodes.size
    /** Official 红果 comments, or the address a TVBox source delivered with the stream. */
    var danmakuUrl by mutableStateOf<String?>(null)
        private set
    val danmakuCapable: Boolean get() = seriesId.all { it.isDigit() } || danmakuUrl != null || PluginDanmaku.capable(seriesId)

    var streams by mutableStateOf<List<HGStream>>(emptyList())
        private set
    var stream by mutableStateOf<HGStream?>(null)
        private set
    var quality by mutableStateOf<String?>(null)
        private set
    private var playable: Playable? = null
    /** Plugin id when the playing stream is a plugin stream (aux fetches share its guard). */
    val endpointPluginId: String? get() = playable?.endpointPluginId

    // ── state shown by the chrome ───────────────────────────────────────────────────────────────────────

    /** Text while something is prepared ("取流中…"); empty = media handed to the player. */
    var status by mutableStateOf("加载中…")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    /** The error card offers another line / quality / source. */
    var canSwitchSource by mutableStateOf(false)
        private set
    /** Short centred hint ("+10s", "已锁定屏幕", automatic-switch notices); cleared by the screen. */
    var hint by mutableStateOf<String?>(null)
    var playing by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var firstFrame by mutableStateOf(false)
        private set
    var tags by mutableStateOf(TechTags())
        private set
    var videoAspect by mutableFloatStateOf(0f)
        private set
    val nativeHdr: Boolean by derivedStateOf { tags.range != null && tags.range != "SDR" }
    /** Dolby Vision on Exo renders to a SurfaceView (webhtv default) so the display path applies DV colour. */
    val dvOnExoSurface: Boolean by derivedStateOf { DecoderCaps.dvPipeline && !usingMpv && tags.dvProfile in 4..10 }
    /** First-frame picture carried over a swipe / auto-next until the new episode renders. */
    var handoff by mutableStateOf<android.graphics.Bitmap?>(null)
    /** Hides the previous episode's last frame while the next one loads. */
    var shade by mutableStateOf(false)
        private set
    var seekTick by mutableIntStateOf(0)
        private set
    var speed by mutableFloatStateOf(PlayerPrefs.getSpeed(ctx))
        private set
    var holding by mutableStateOf(false)
        private set
    var holdSpeed by mutableFloatStateOf(2f)
        private set
    var holdLocked by mutableStateOf(false)
        private set
    var muted by mutableStateOf(false)
        private set
    var autoNext by mutableStateOf(PlayerPrefs.getAutoNext(ctx))
        private set
    /** 0 = off, -1 = after the current episode, > 0 = minutes. */
    var sleepMode by mutableIntStateOf(0)
        private set
    var sleepEndMs by mutableLongStateOf(0L)
        private set
    var audioTracks by mutableStateOf<List<TrackChoice>>(emptyList())
        private set
    var textTracks by mutableStateOf<List<TrackChoice>>(emptyList())
        private set
    /** Set when the final episode ends (播完连刷推荐). */
    var ended by mutableStateOf(false)
        internal set

    /** The video-effect pipeline failed: the screen turns enhancement off and returns true to resume in place. */
    internal var onEffectFailure: () -> Boolean = { false }
    /** Installs the GPU effects this media needs, right before it is prepared. */
    internal var beforePrepare: () -> Unit = {}
    /** False while the video has no surface (screen off, app in the background): no first frame can be rendered then. */
    internal var hasSurface: () -> Boolean = { true }
    /** False when the Activity is stopped (screen locked / backgrounded) and NOT in PiP: prevents ghost audio after resolve finishes. */
    internal var inForeground: () -> Boolean = { true }
    /** The last episode ended and nothing follows. */
    internal var onFinalEnded: () -> Unit = {}
    /** The centre transport stays hidden after an episode change until the user taps. */
    var centerSuppressed by mutableStateOf(false)

    private var loadJob: Job? = null
    private var watchJob: Job? = null
    private var stallJob: Job? = null
    private var prefetchJob: Job? = null
    private var streamsJob: Job? = null
    private var pollJob: Job? = null
    private var completedJob: Job? = null
    private var mediaReady = false
    /** Segmented startup timing of the current load attempt (observation only). */
    private var startupTrace: StartupLog.Trace? = null
    private var startupGen = 0L
    /** The open rebuffer spell, if any: interrupted spells end once, with their reading (see [flushRebufferSpell]). */
    private val rebufferGate = RebufferInterruptGate()
    private var loadedAt = 0L
    /** When this stream began to be opened: the first-frame limit counts from here. */
    private var openedAt = 0L
    /** The address was resolved earlier (next-episode warm-up, the last few minutes) and may have expired since. */
    private var reused = false
    /** Where this load started, so a switch before the first frame keeps the position. */
    private var startedAt = 0L
    private val watchedMs = longArrayOf(0L)

    // Automatic switching, per episode.
    private var autoSwitches = 0
    private val triedStreams = HashSet<RecoveryIdentity>()
    private val triedLines = HashSet<Int>()
    private var refreshed = false
    private var resniffed = false
    private var liveRetries = 0
    /** Uninterrupted playback since the last load or stall. */
    private var steadyMs = 0L
    /** Where a stream broke off; stopping there again means its announced length is wrong. */
    private var cutAt = -1L
    private var renderedCount = 0L
    private var stillMs = 0L
    private val pollWake = MutableStateFlow(0)
    private fun wakePoll() { pollWake.value = pollWake.value + 1 }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            buffering = state == Player.STATE_BUFFERING
            // Spell edges come from the gate's own previous state and open-spell
            // account, never from the buffering shadow flag above: frameShown and
            // other UI paths rewrite that flag, and a clear between BUFFERING and
            // READY must not swallow the edge that closes the spell (batch K).
            when (rebufferGate.onPlaybackState(state, startupGen, eligible = firstFrame && mediaReady)) {
                RebufferInterruptGate.Edge.Start -> {
                    // seek= attribution: seekBy/seekTo arm the clock's seek hold before
                    // seeking, and it stays armed while the seek buffers (it clears
                    // only once playback settles near the target or times out), so an
                    // armed hold at buffering start means seek-triggered (seek=1);
                    // cold play and natural rebuffer have no hold armed (seek=0). A
                    // small seek into the buffered region never buffers at all, so it
                    // opens no spell and reopens no upstream source.
                    StartupLog.onRebufferStart(startupGen, seek = clock.activeSeekTargetMs() != null)
                }
                RebufferInterruptGate.Edge.NormalEnd -> {
                    // Buffered-ahead at resume beside the resume setting, read through the Player
                    // interface so MPV reports it the same way; TIME_UNSET or any read failure
                    // records null ("-"), never a guess (same algorithm as frameShown's bufferedMs).
                    // Playback resumed on its own: end=normal, and the gate has already closed
                    // so a later load / release / fail cannot end this spell a second time.
                    val bufSec = runCatching {
                        RebufferInterruptGate.bufSec(active.bufferedPosition, active.currentPosition)
                    }.getOrNull()
                    val kind = resumeBufferKind
                    val resumeMs = PlaybackSettings.resumeBufferMs(kind)
                    android.util.Log.i("IDJ-REBUFFER", "end=normal kind=$kind resumeBufferMs=$resumeMs bufSec=$bufSec")
                    StartupLog.onRebufferEnd(startupGen, bufSec, resumeMs / 1000.0)
                }
                RebufferInterruptGate.Edge.None -> Unit
            }
            if (buffering) steadyMs = 0L
            if (state == Player.STATE_READY) {
                error = null
                stallJob?.cancel()
                if (mediaReady) {
                    clock.updateFromPlayer(
                        rawPosMs = active.currentPosition,
                        rawDurMs = active.duration,
                        rawBufferedMs = active.bufferedPosition,
                        rawBufferedStartMs = mpvPlayer?.bufferedStartPositionMs ?: 0L,
                        live = live,
                        buffering = false,
                    )
                }
                // Radio channels and audio-only files never render a frame.
                if (active.currentTracks.groups.isNotEmpty() && !active.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) frameShown("audio")
            }
            if (state == Player.STATE_BUFFERING && firstFrame && mediaReady) watchStall()
            if (state == Player.STATE_ENDED && mediaReady) {
                clearExoRecoveryPreference()
                onEnded()
            }
            else if (state == Player.STATE_READY || state == Player.STATE_BUFFERING) ended = false
            wakePoll()
        }
        override fun onPlayerError(e: PlaybackException) = onFailed(e)
        override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; wakePoll() }
        override fun onTracksChanged(tracks: Tracks) {
            tags = currentTechTags()
            audioTracks = choices(tracks, C.TRACK_TYPE_AUDIO)
            textTracks = choices(tracks, C.TRACK_TYPE_TEXT)
        }
        // videoFormat / audioFormat are populated once the renderers start, after onTracksChanged
        override fun onRenderedFirstFrame() = frameShown()
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (mediaReady) {
                clock.updateFromPlayer(
                    rawPosMs = active.currentPosition,
                    rawDurMs = active.duration,
                    rawBufferedMs = active.bufferedPosition,
                    rawBufferedStartMs = mpvPlayer?.bufferedStartPositionMs ?: 0L,
                    live = live,
                    buffering = active.playbackState == Player.STATE_BUFFERING,
                )
            }
            if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) seekTick++
            wakePoll()
        }
        override fun onVideoSizeChanged(size: VideoSize) {
            tags = currentTechTags()
            if (size.width > 0 && size.height > 0) {
                videoAspect = size.width * size.pixelWidthHeightRatio / size.height.toFloat()
            }
        }
    }

    private fun currentTechTags(): TechTags = mpvPlayer?.techTags(quality) ?: TechTags.from(player, quality)

    /**
     * Ends the open rebuffer spell with the reading as it stands, for the moments a spell is cut
     * short instead of ending on its own: the stall watchdog forcing a reconnect ("watchdog"), a
     * load taking over — episode switch, line / quality switch, retry ("load") — the session
     * ending ("release"), and a failover / terminal failure ("fail"). Called before the load /
     * release / fail it belongs to, while [active] still reports this spell's positions and
     * [startupGen] still names this attempt; the reading-less flush inside the following
     * begin() / clear() / emitFailure() then finds nothing open and stays silent. The gate makes
     * the first interrupt win — a watchdog flush is not relabelled by the load it triggers, and
     * no spell is ever ended (or counted, or logged) twice. No open spell: nothing happens.
     */
    private fun flushRebufferSpell(endReason: String) {
        if (!rebufferGate.tryInterrupt(startupGen)) return
        // Same reading as the normal BUFFERING → READY end: buffered-ahead through the Player
        // interface (MPV reports it the same way), TIME_UNSET / read failure as null ("-"),
        // beside the current resume setting.
        val bufSec = runCatching {
            RebufferInterruptGate.bufSec(active.bufferedPosition, active.currentPosition)
        }.getOrNull()
        val kind = resumeBufferKind
        val resumeMs = PlaybackSettings.resumeBufferMs(kind)
        android.util.Log.i("IDJ-REBUFFER", "end=$endReason kind=$kind resumeBufferMs=$resumeMs bufSec=$bufSec")
        StartupLog.flushRebuffer(startupGen, bufSec, resumeMs / 1000.0, endReason)
    }

    internal fun start() {
        current = this
        com.iduanju.jiebudiao.music.AppAudioArbiter.videoHooks = object : com.iduanju.jiebudiao.music.AppAudioArbiter.VideoHooks {
            override fun pauseForMusicTakeover() {
                active.playWhenReady = false
            }
        }
        com.iduanju.jiebudiao.music.AppAudioArbiter.claim(com.iduanju.jiebudiao.music.AppAudioArbiter.Owner.VIDEO)
        player.addListener(listener)
        preloadManager?.addListener(preloadListener)
        if (!queued) loadDetail()
        pollJob = scope.launch { poll() }
        scope.launch(Dispatchers.IO) { EpisodeCache.index() }
        completedJob = scope.launch {
            EpisodeCache.completed.collect { vid ->
                if (vid == episode?.vid && mediaReady) EpisodeCache.peek(vid)?.takeIf { it.uri.startsWith("/") && it.pythonProxyOrigin == null }?.let { seekExtractor.setSource(it.uri, it.headers, it.hls) }
            }
        }
    }

    internal fun release() {
        released = true
        clearExoRecoveryPreference()
        // An open spell ends here, with its reading; clear() then drops the registry silently.
        flushRebufferSpell("release")
        StartupLog.clear(startupGen)
        recordProgress(force = true)
        dropMpv()
        listOf(loadJob, watchJob, stallJob, prefetchJob, streamsJob, pollJob, completedJob).forEach { it?.cancel() }
        player.removeListener(listener)
        seekExtractor.release()
        // the next player may be loading already
        if (current === this) {
            current = null
            CencStore.focus(null)
            EpisodeCache.abandon(null)
            com.iduanju.jiebudiao.music.AppAudioArbiter.release(com.iduanju.jiebudiao.music.AppAudioArbiter.Owner.VIDEO)
        }
        // Queued sessions borrow NovelPlayback's player (created and released by that owner), so
        // neither a manager nor the player is released here; a session-owned manager goes first.
        if (!queued) {
            playerWithPreload?.preloadManager?.let { it.removeListener(preloadListener); it.release() }
            preloadByIndex.clear()
            preloadWarmStates.clear()
            player.release()
        }
    }

    /** The queue owner published a new chapter / state. */
    internal fun onQueue(q: VideoQueueSession) {
        queue = q
        val changed = epIndex != q.index
        detail = q.detail
        epIndex = q.index
        if (changed) { firstFrame = false; clock.reset() }
        error = q.failure
        canSwitchSource = false
        status = if (q.loading) "正在打开章节…" else ""
        mediaReady = !q.loading && q.failure == null
    }

    // ── detail ──────────────────────────────────────────────────────────────────────────────────────────

    private fun loadDetail() {
        error = null; status = "加载中…"
        loadJob?.cancel()
        loadJob = scope.launch {
            if (fixture) {
                detail = PlayerFixture.detailProvider?.invoke(seriesId) ?: HGSeriesDetail(seriesId = seriesId, title = "本地彩条测试 · 非真实片源", totalEps = 48, source = "本地测试",
                    episodes = (1..48).map { HGEpisode(it, "fixture-$it", 60, "彩条第 $it 段") })
                if (tvPlayback) chooseStartLine(requireNotNull(detail))
                moveTo(fixtureStartIndex(startEp))
                return@launch
            }
            try {
                // 播完连刷推荐 may have warmed this drama's detail while the previous one was on its last episodes.
                val d = PlayerNextDrama.takeDetail(seriesId) ?: com.iduanju.jiebudiao.data.Catalog.load(seriesId)
                if (d.episodes.isEmpty() && (!tvPlayback || d.lines.none { it.episodes.isNotEmpty() })) throw IllegalStateException("empty")
                detail = d
                chooseStartLine(d)
                val at = if (d.isLive) {
                    com.iduanju.jiebudiao.data.Catalog.channel(seriesId, startEp).find(episodes)
                } else {
                    val byEp = episodes.indexOfFirst { it.ep == startEp }
                    if (byEp >= 0) byEp
                    else if (tvPlayback) {
                        val fallback = lines.indexOfFirst { line -> line.episodes.any { it.ep == startEp } }
                        if (fallback < 0) 0 else {
                            lineIndex = fallback
                            episodes.indexOfFirst { it.ep == startEp }
                        }
                    } else lib.progress(seriesId)?.episodeIndex?.takeIf { it in episodes.indices } ?: 0
                }
                moveTo(at.takeIf { it >= 0 } ?: 0)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                android.util.Log.w("IDJ", "Player detail load failed", e)
                status = ""; canSwitchSource = false
                error = (e as? com.iduanju.jiebudiao.core.util.ProviderException)?.message?.takeIf { it.isNotBlank() } ?: "无法加载节目详情"
            }
        }
    }

    private fun chooseStartLine(d: HGSeriesDetail) {
        lineIndex = sequenceOf(startLineId, lib.preferredLine(seriesId)).filterNotNull()
            .map { id -> d.lines.indexOfFirst { it.id == id && it.episodes.isNotEmpty() } }
            .firstOrNull { it >= 0 }
            ?: (if (tvPlayback) d.lines.indexOfFirst { it.episodes.isNotEmpty() }.takeIf { it >= 0 } else null)
            ?: 0
    }

    // ── navigation ──────────────────────────────────────────────────────────────────────────────────────

    fun select(index: Int) {
        val q = queue
        if (q != null) { q.select(index); return }
        if (index == epIndex && replay != null) { backToLive(); return }
        if (index == epIndex && error == null && mediaReady) return
        if (index !in episodes.indices) return
        recordProgress(force = true)
        moveTo(index)
    }

    /** Live lists wrap around. */
    fun neighbour(step: Int): Int? {
        val n = episodes.size
        if (n == 0 || epIndex < 0) return null
        val t = epIndex + step
        return if (channelList) ((t % n) + n) % n else t.takeIf { it in 0 until n }
    }

    fun next() { neighbour(1)?.let { select(it) } }
    fun prev() { neighbour(-1)?.let { select(it) } }

    /** 彩条夹具沿用「startEp 即下标」的旧约定；电视端夹具按集号定位。 */
    private fun fixtureStartIndex(startEp: Int): Int =
        if (seriesId.startsWith(PlayerFixture.TV_PREFIX)) episodes.indexOfFirst { it.ep == startEp }.coerceAtLeast(0) else startEp.coerceIn(0, 47)

    private fun moveTo(index: Int, positionMs: Long? = null) {
        clearExoRecoveryPreference()
        if (epIndex >= 0 && epIndex != index) centerSuppressed = true
        val switching = epIndex >= 0
        epIndex = index
        // Re-stage preloads around the new position; this also feeds the status control the new
        // playing index so it stages by distance from here, not by absolute episode number.
        playerWithPreload?.setCurrentPlayingIndex(index)
        watchedMs[0] = 0L
        resetAttempts()
        cutAt = -1L
        streams = emptyList(); stream = null; danmakuUrl = null
        ended = false
        replay = null
        holding = false
        holdLocked = false
        load(positionMs = positionMs, switching = switching)
    }

    // ── 回看 ────────────────────────────────────────────────────────────────────────────────────────────

    /** Programmes of the current channel on the day of [at]. */
    suspend fun programmes(at: Long): List<Programme> {
        val ep = episode?.takeIf { channelList } ?: return emptyList()
        return IdjApp.instance.tvbox.guide(ep, at)
    }

    fun canReplay(p: Programme): Boolean = episode?.takeIf { channelList }?.let { IdjApp.instance.tvbox.catchup(it, p) } != null

    fun playReplay(p: Programme) {
        if (!channelList || !canReplay(p)) { hint = "这个频道不支持回看"; return }
        replay = p
        resetAttempts()
        streams = emptyList(); stream = null
        hint = "回看：${p.title}"
        load(positionMs = null, switching = true)
    }

    fun backToLive() {
        if (replay == null) return
        replay = null
        holding = false
        holdLocked = false
        resetAttempts()
        streams = emptyList(); stream = null
        hint = "已返回直播"
        load(positionMs = null, switching = true)
    }

    private fun resetAttempts() {
        autoSwitches = 0; triedStreams.clear(); triedLines.clear(); refreshed = false; resniffed = false; liveRetries = 0
    }

    // ── lines / qualities ───────────────────────────────────────────────────────────────────────────────

    /** From the TV picker: switch directly to the requested episode on the selected line. */
    internal fun selectTvEpisode(lineId: String, episodeNumber: Int) {
        val index = lines.indexOfFirst { it.id == lineId && it.episodes.isNotEmpty() }
        if (index < 0 || index == lineIndex) {
            episodes.indexOfFirst { it.ep == episodeNumber }.takeIf { it >= 0 }?.let(::select)
            return
        }
        val target = lines[index]
        val next = target.episodes.indexOfFirst { it.ep == episodeNumber }
        if (next < 0) return
        val at = if (episode?.ep == episodeNumber) resumeAnchor() else null
        recordProgress(force = true)
        lib.setPreferredLine(seriesId, target.id)
        lineIndex = index
        hint = "线路：${target.name}"
        moveTo(next, at ?: 0L)
    }

    /** Keeps the episode index and the position; remembered for the series. */
    fun selectLine(index: Int) {
        if (index == lineIndex && error == null) return
        val target = lines.getOrNull(index)?.takeIf { it.episodes.isNotEmpty() } ?: return
        lib.setPreferredLine(seriesId, target.id)
        val at = resumeAnchor()
        val before = epIndex
        val beforeNumber = episode?.ep
        switchLine(index)
        hint = "线路：${target.name}"
        autoSwitches = 0; triedLines.clear(); triedStreams.clear(); refreshed = false
        // A shorter line may not have this episode: its last one then starts from its own progress.
        load(positionMs = at.takeIf { if (tvPlayback) episode?.ep == beforeNumber else epIndex == before })
    }

    private fun switchLine(index: Int) {
        val number = episode?.ep
        // The episode list changes with the line: preloaded items of the old line are meaningless now.
        preloadManager?.reset()
        preloadByIndex.clear()
        preloadWarmStates.clear()
        lineIndex = index
        epIndex = episodeIndexOnLine(index, number).takeIf { it >= 0 }
            ?: epIndex.coerceIn(0, (episodes.size - 1).coerceAtLeast(0))
        streams = emptyList(); stream = null; danmakuUrl = null
        refreshed = false; resniffed = false
    }

    private fun episodeIndexOnLine(index: Int, number: Int?): Int {
        val eps = lines[index].episodes
        return if (tvPlayback) eps.indexOfFirst { it.ep == number } else epIndex.takeIf { it in eps.indices } ?: -1
    }

    fun selectStream(s: HGStream) {
        if (s.streamId == stream?.streamId && error == null) return
        if (!channelList) lib.setPreferredQuality(seriesId, s.quality)
        autoSwitches = 0; triedStreams.clear(); triedLines.clear(); refreshed = false
        hint = if (channelList) "线路：${liveLineName(s)}" else "画质：${s.quality ?: "自动"}"
        load(positionMs = resumeAnchor(), forced = s)
    }

    /** "线路 2" unless the list names its sources. */
    fun liveLineName(s: HGStream): String = s.quality?.takeIf { it.isNotBlank() } ?: "线路 ${streams.indexOfFirst { it.streamId == s.streamId } + 1}"

    /** 画质 list for an episode that started from the local cache. */
    fun ensureStreams() {
        if (queued || fixture || streams.isNotEmpty() || streamsJob?.isActive == true) return
        val ep = episode ?: return
        streamsJob = scope.launch {
            val r = try { EpisodeCache.resolve(ep).await() } catch (e: CancellationException) { currentCoroutineContext().ensureActive(); return@launch } catch (e: Exception) { return@launch }
            if (episode?.vid == ep.vid && streams.isEmpty()) {
                streams = r.streams
                if (stream == null) stream = r.streams.firstOrNull { it.quality == quality }
            }
        }
    }

    // ── loading ─────────────────────────────────────────────────────────────────────────────────────────

    private fun resumeAnchor(): Long? = if (live) null else (if (mediaReady && firstFrame) clock.pos else startedAt).takeIf { it > 0L }

    private fun resumeFor(index: Int): Long {
        if (forceStartFromBeginning) return 0L
        val r = lib.progress(seriesId) ?: return 0L
        val sameEpisode = if (tvPlayback) episodes.getOrNull(index)?.ep == r.episodeNumber else r.episodeIndex == index
        return if (sameEpisode && r.seconds > 3 && r.fraction < 0.95f) (r.seconds * 1000).toLong() else 0L
    }

    /** Startup-log source label: the plugin id for plugin episodes, else the source category. Never an address. */
    private fun startupPluginLabel(vid: String): String =
        com.iduanju.jiebudiao.core.plugin.PluginVideo.pluginId(vid) ?: when {
            com.iduanju.jiebudiao.data.Catalog.isDirectVideo(vid) -> "direct"
            com.iduanju.jiebudiao.data.Catalog.isTVBox(vid) || com.iduanju.jiebudiao.data.Catalog.isLive(vid) -> "tvbox"
            com.iduanju.jiebudiao.data.Catalog.isCMS(vid) -> "cms"
            com.iduanju.jiebudiao.core.tg.TGVideo.isTG(vid) -> "tg"
            com.iduanju.jiebudiao.core.huangguo.HuangguoClient.isHuangguo(vid) -> "huangguo"
            else -> "hongguo"
        }

    private fun startupKindLabel(p: Playable): String = p.kind?.name ?: if (p.hls) MediaKind.Hls.name else "-"

    private fun load(positionMs: Long?, forced: HGStream? = null, forceResolve: Boolean = false, forceSniff: Boolean = false, switching: Boolean = false, preferExoForRecovery: Boolean = false) {
        if (!preferExoForRecovery) clearExoRecoveryPreference()
        val recoveryTokenAtStart = preferExoAfterMpvFailureToken
        // Whatever was buffering is cut short by this load (episode / line / quality switch,
        // retry, reconnect): end its spell with the current reading before begin() replaces
        // the attempt. A watchdog / failover that already flushed keeps its own end reason.
        flushRebufferSpell("load")
        loadJob?.cancel(); watchJob?.cancel(); stallJob?.cancel(); prefetchJob?.cancel(); streamsJob?.cancel()
        val ep = episode ?: return
        val trace = StartupLog.begin(ep.vid, startupPluginLabel(ep.vid), resniffed)
        startupTrace = trace
        startupGen = trace.generation
        EpisodeCache.abandon(ep.vid)
        mediaReady = false
        steadyMs = 0L; stillMs = 0L
        error = null
        firstFrame = false
        if (switching) shade = true
        clock.reset()
        seekExtractor.setSource(null)
        // Pause instead of stop(): the decoder stays allocated and is reused for the next media.
        active.pause()
        val startAt = if (channelList) positionMs?.takeIf { !live } ?: 0L else positionMs ?: resumeFor(epIndex)
        startedAt = startAt
        loadJob = scope.launch {
            // Flipping through channels: only the one the user stops at is opened.
            if (live && switching) delay(220)
            try {
                if (fixture) { playFixture(); return@launch }
                val prefer = if (channelList) null else lib.preferredQuality(seriesId)
                val useVidCache = !tvPlayback || !multiLine // Ready/prepared entries are keyed only by video ID.
                val quick = if (useVidCache && forced == null && !forceResolve && !forceSniff && !channelList)
                    EpisodeCache.peek(ep.vid)?.takeIf { prefer == null || it.quality == prefer } else null
                if (quick != null) {
                    // Opened is not ready: only a finished head download (or a complete local file) earns `ready`.
                    trace.cache = EpisodeCache.cacheLabel(ep.vid); trace.resolveMs = 0L; trace.pickMs = 0L; trace.sniffMs = quick.sniffMs ?: -1L
                    trace.plMs = quick.plMs ?: if (quick.kind == MediaKind.Hls || quick.hls) -1L else null
                    trace.sniffed = quick.sniffed; trace.kind = startupKindLabel(quick)
                    EpisodeCache.peekResolved(ep)?.let { r ->
                        streams = r.streams; danmakuUrl = r.danmaku
                        stream = r.streams.firstOrNull { it.quality == quick.quality && it.codec == quick.codec }
                    }
                    reused = quick.hls || !quick.uri.startsWith("/")
                    openedAt = System.currentTimeMillis()
                    play(ep, quick, startAt, preferExoForRecovery)
                    return@launch
                }
                status = if (live) "正在连接…" else "取流中…"
                // resolveMs counts from here, so waiting on a prepared episode is part of it.
                val resolveStart = StartupLog.now()
                // Episode 1 of a 播完连刷推荐 drama is usually already prepared; fall back to a fresh resolve on any failure.
                val prepared = if (useVidCache && forced == null && !forceResolve && !channelList) PlayerNextDrama.takePrepared(ep.vid)?.let { pre ->
                    try { pre.await() } catch (e: Exception) { currentCoroutineContext().ensureActive(); null }
                } else null
                val program = replay
                reused = prepared != null || !forceResolve && EpisodeCache.peekResolved(ep) != null
                val resolvedHit = EpisodeCache.peekResolved(ep)
                trace.cache = when { prepared != null -> "prepared"; resolvedHit != null -> "resolved"; else -> "cold" }
                val r = if (program != null) withContext(Dispatchers.IO) { IdjApp.instance.tvbox.catchup(ep, program) } ?: throw IllegalStateException("这个频道不支持回看")
                    else resolvedHit?.takeIf { prepared != null && !forceResolve } ?: EpisodeCache.resolve(ep, forceResolve).await()
                trace.resolveMs = StartupLog.now() - resolveStart
                streams = r.streams
                danmakuUrl = r.danmaku
                val pickStart = StartupLog.now()
                val s = if (forced != null) {
                    ForcedStreamPolicy.select(r.streams, forced, triedStreams, ep.vid, lineIndex)
                        ?: throw IllegalStateException("指定流已不可用")
                } else {
                    withContext(Dispatchers.Default) { DecoderCaps.pick(r.streams, prefer) }
                        ?: throw IllegalStateException(r.err ?: "无可用流")
                }
                trace.pickMs = StartupLog.now() - pickStart
                stream = s
                openedAt = System.currentTimeMillis()
                // r.duration (seconds) lets open() estimate the stream bitrate from size
                // over duration when the source declares none (D2/D3 startup tiering).
                val p = prepared?.takeIf { it.quality == s.quality } ?: EpisodeCache.open(ep.vid, s, channelList, forceSniff, r.duration.toInt()) { status = it }
                if (trace.sniffMs == null) trace.sniffMs = p.sniffMs ?: -1L
                if (trace.plMs == null) trace.plMs = p.plMs ?: if (p.kind == MediaKind.Hls || p.hls) -1L else null
                trace.sniffed = p.sniffed; trace.kind = startupKindLabel(p)
                if (!channelList && useVidCache) EpisodeCache.remember(ep.vid, p)
                play(ep, p, startAt, preferExoForRecovery)
            } catch (e: CancellationException) {
                if (preferExoForRecovery && preferExoAfterMpvFailureToken == recoveryTokenAtStart) clearExoRecoveryPreference()
                throw e
            }
            catch (e: Exception) {
                val http = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
                trace.http = StartupLog.httpClass(http)
                trace.fail = when {
                    http == 401 || http == 403 || http == 404 || http == 410 -> "expired"
                    http != null -> "http"
                    else -> "network"
                }
                android.util.Log.w("IDJ", "Player media load failed", e)
                if (!refreshed && !channelList && (reused || com.iduanju.jiebudiao.data.Catalog.isHongguo(seriesId))) {
                    refreshed = true
                    EpisodeCache.forget(ep)
                    status = "重新取流中…"
                    delay(350L)
                    load(positionMs = startAt.takeIf { it > 0L }, forced = null, forceResolve = true, preferExoForRecovery = preferExoForRecovery)
                    return@launch
                }
                status = ""
                val reason = (e as? com.iduanju.jiebudiao.core.util.ProviderException)?.message?.takeIf { it.isNotBlank() }
                    ?: (e as? IllegalStateException)?.message?.takeIf { it.isNotBlank() && it.any { c -> c.code > 0x2e80 } }
                if (!failover("当前线路取流失败")) fail(reason ?: "无法打开这条播放线路")
            }
        }
    }

    /**
     * Whether [p] may go through the preload manager at all: CENC stays on the CencStore full-prefetch
     * road, live plays from its own address, and a complete local file has nothing to preload. A local
     * HLS playlist file still preloads — its segments are remote.
     */
    private fun preloadEligible(p: Playable): Boolean =
        !p.live && !p.uri.startsWith("$CENC_SCHEME://") && !(p.uri.startsWith("/") && !p.hls)

    /**
     * The manager's source for this episode and stream, or null to build one fresh, paired with
     * whether it is a real preload hit. `getMediaSource` returns a source even when nothing was
     * preloaded yet (added but not started, still loading, or failed), so the hit flag — not the
     * source's presence — is what may be reported as `cache=preload`: it needs the exact item
     * added at prefetch time and that item's preload stage completed (see [PreloadPolicy.isPreloadHit]).
     * The added item is reused when it still names this episode, address and quality, so the
     * lookup cannot miss on Playable value drift between prefetch and play.
     */
    private fun preloadedSource(ep: HGEpisode, p: Playable): Pair<androidx.media3.exoplayer.source.MediaSource?, Boolean> {
        val manager = preloadManager ?: return null to false
        if (!preloadEligible(p)) return null to false
        val stored = preloadByIndex[epIndex]?.takeIf { it.first == ep.vid }?.second
            ?.takeIf { (it.localConfiguration?.tag as? Playable)?.let { tag -> tag.uri == p.uri && tag.quality == p.quality && tag.pythonProxyOrigin == p.pythonProxyOrigin } == true }
        val hit = PreloadPolicy.isPreloadHit(stored != null, preloadWarmStates[ep.vid] ?: WarmState.None)
        return manager.getMediaSource(stored ?: PlayerSources.mediaItem(p)) to hit
    }

    private fun play(ep: HGEpisode, p: Playable, startAt: Long, preferExoForRecovery: Boolean = false) {
        startupTrace?.let { t -> t.preview = p.preview; if (t.firstFrameMs == null) { t.kind = startupKindLabel(p); t.sniffed = p.sniffed; if (t.sniffMs == null) t.sniffMs = p.sniffMs ?: -1L; if (t.plMs == null) t.plMs = p.plMs ?: if (p.kind == MediaKind.Hls || p.hls) -1L else null } }
        if (p.preview) android.util.Log.i("IDJ", "预览兜底 ep=${StartupLog.epHash(ep.vid)} quality=${p.quality ?: "-"}")
        if (playbackEngine == PlaybackEngine.MPV && !IdjApp.instance.settings.experimentalMpv) {
            playbackEngine = PlaybackEngine.EXO
            dropMpv()
        }
        val recoveryToken = preferExoAfterMpvFailureToken
        val recoveryApplies = preferExoForRecovery && recoveryToken != null &&
            recoveryToken == exoRecoveryToken(ep, stream)
        if (preferExoForRecovery && !recoveryApplies) clearExoRecoveryPreference()
        val autoMpv = playbackEngine == PlaybackEngine.AUTO && IdjApp.instance.settings.experimentalMpv &&
            MpvMediaPlayer.eligible(experimentalOptIn = true) &&
            (stream?.let { DecoderCaps.shouldAutoRouteMpv(it, seriesId, decodeFailures, mpvDecodeFailures, recoveryApplies) } == true)
        if (recoveryApplies) clearExoRecoveryPreference()
        val useMpv = (playbackEngine == PlaybackEngine.MPV || autoMpv) && mpvRoute(p, startAt)
        android.util.Log.i("IDJ-ENGINE", "episode=${ep.vid} epIndex=$epIndex engineBefore=$playbackEngine selected=${if (useMpv) "MPV" else "EXO"} speed=${if (holding || holdLocked) holdSpeed else speed} uri=${p.uri.substringBefore('?').take(180)}")
        if (useMpv) return
        if (playbackEngine == PlaybackEngine.MPV) {
            // A manually locked engine must not silently change on an unsupported episode.
            dropMpv()
            fail("当前片源 MPV 不支持，请点击 EXO 标识手动切换播放器")
            return
        }
        dropMpv()
        playable = p
        quality = p.quality
        status = ""
        loadedAt = System.currentTimeMillis()
        // C4: the playing episode's cache key is eviction-protected while it plays (Exo branch).
        MediaHeadCache.setActiveKey(p.cacheKey)
        if (p.pythonProxyOrigin == null && !p.uri.startsWith("$CENC_SCHEME://")) seekExtractor.setSource(p.uri, p.headers, p.hls || channelList, p.endpointPluginId)
        else if (p.pythonProxyOrigin != null) seekExtractor.setSource(null)
        p.note?.let { android.util.Log.i("IDJ", "hls: $it") }
        CencStore.focus(p.uri.takeIf { it.startsWith("$CENC_SCHEME://") }?.removePrefix("$CENC_SCHEME://"))
        val (preloaded, preloadHit) = preloadedSource(ep, p)
        // Only a completed preload earns the label; an added-but-unfinished or failed preload
        // keeps the honest cold/opened label set at load time.
        if (preloadHit) startupTrace?.cache = "preload"
        val source = preloaded ?: PlayerSources.create(ctx, p)
        // D3: publish this attempt's bitrate on the throughput probe before the media
        // source starts loading, generation-stamped so AdaptiveLoadControl can tell
        // this attempt's evidence from a previous episode's. The aggregate resets to
        // 0 (no measurement yet); range sources republish it beside this bitrate as
        // blocks complete.
        PlaybackThroughputProbe.update(startupGen, 0L, p.bitrateBps)
        // Bind this attempt's primary range-source identity beside the probe
        // seed, before loading starts: seek-diagnosis pushes (opens/dlBytes/
        // firstBlockMs) then count only this episode's source, never a
        // next-episode preload opened under this generation. The key mirrors
        // what PlayerSources hands the range source (episode cache key for a
        // progressive main resource, else the address itself).
        StartupLog.bindPrimarySource(
            startupGen,
            (if (p.kind == MediaKind.Progressive) p.cacheKey else null)?.takeIf { it.isNotEmpty() } ?: p.uri,
        )
        if (startAt > 0L) player.setMediaSource(source, startAt) else player.setMediaSource(source)
        playerWithPreload?.setCurrentPlayingIndex(epIndex)
        mediaReady = true
        active.setPlaybackSpeed(if (live) 1f else if (holding || holdLocked) holdSpeed else speed)
        beforePrepare()
        active.prepare()
        if (inForeground()) active.play() else active.playWhenReady = false
        watchFirstFrame()
        prefetch(ep)
        if (channelList) recordProgress(force = true)
    }


    /** MPV may be selected by Auto or explicitly locked, subject to every route guard below. */
    private fun mpvRoute(p: Playable, startAt: Long): Boolean {
        val incompatibleReason = when {
            live || p.live -> "live"
            queued -> "queued"
            channelList -> "channel-list"
            fixture -> "fixture"
            p.uri.startsWith("$CENC_SCHEME://") -> "cenc-drm"
            p.pythonProxyOrigin != null -> "python-proxy-guarded-exo"
            // Attributed plugin HLS: the MPV proxy cannot serve playlists and
            // mpv fetching sub-playlists/segments/keys itself would skip the
            // per-hop endpoint guard, so plugin HLS stays on guarded ExoPlayer.
            p.endpointPluginId != null && !MpvRoutePolicy.isPluginMpvCompatible(p.endpointPluginId, p.uri, p.kind, p.hls, p.kindUnknown, File(EpisodeCache.folder)) -> "plugin-stream-guarded-exo"
            playbackEngine == PlaybackEngine.EXO -> "session-pinned-exo"
            else -> null
        }
        if (incompatibleReason != null) {
            android.util.Log.i("IDJ-ENGINE", "MPV unavailable ep=${p.uri.hashCode()} reason=$incompatibleReason pinned=$playbackEngine")
            return false
        }
        val experimentalOptIn = IdjApp.instance.settings.experimentalMpv
        val allowed = MpvRoutePolicy.canRoute(playbackEngine == PlaybackEngine.MPV, experimentalOptIn, playbackEngine == PlaybackEngine.AUTO) &&
            MpvMediaPlayer.eligible(experimentalOptIn = experimentalOptIn)
        if (!runCatching { allowed }.getOrDefault(false)) {
            android.util.Log.i("IDJ-ENGINE", "MPV unavailable ep=${p.uri.hashCode()} reason=not-selected-or-sdk engine=$playbackEngine sdk=${android.os.Build.VERSION.SDK_INT}")
            return false
        }
        return try {
        if (BuildConfig.DEBUG && p.endpointPluginId == null && mpvLane(p, startAt)) return true
        playable = p
        quality = p.quality
        status = ""
        loadedAt = System.currentTimeMillis()
        player.pause()
        val m = mpvPlayer ?: MpvMediaPlayer.acquire(ctx).also { mpvPlayer = it }
        val sessionGen = startupGen
        m.onFatalError = { error ->
            if (!released && mpvPlayer === m && startupGen == sessionGen && mediaReady) onFailed(error)
        }
        m.addListener(listener)
        android.util.Log.i("IDJ-MPV", "route quality=${p.quality} startAt=$startAt")
        m.playWhenReady = inForeground()
        m.setPlaybackSpeed(if (holding || holdLocked) holdSpeed else speed)
        // Same probe publication as the Exo branch: the MPV proxy's range sources
        // republish the aggregate beside this bitrate (D4 reporting), even though
        // D3 start gating itself does not act on the MPV route (no LoadControl).
        PlaybackThroughputProbe.update(startupGen, 0L, p.bitrateBps)
        // Same primary-source binding as the Exo branch (the MPV proxy's range
        // sources carry p.cacheKey ungated, so the key mirrors that).
        StartupLog.bindPrimarySource(startupGen, p.cacheKey?.takeIf { it.isNotEmpty() } ?: p.uri)
        m.load(p.uri, p.headers, startAt, lan = p.lan, hls = p.hls || p.kind == MediaKind.Hls, live = p.live,
            parallelConnections = p.parallelConnections, parallelBlockBytes = p.parallelBlockBytes, cacheKey = p.cacheKey,
            startupConnections = p.startupConnections, bitrateBps = p.bitrateBps,
            parallelCeiling = p.parallelCeiling, resumeBufferKind = resumeBufferKind, endpointPluginId = p.endpointPluginId)
        mediaReady = true
        watchFirstFrame()
        // MPV never enqueues into the Exo preload manager; prefetch keeps the EpisodeCache road for it.
        episode?.let { prefetch(it) }
        true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("IDJ-ENGINE", "MPV route failed; continue Exo recovery", e)
            dropMpv()
            false
        }
    }

    /** First click locks Auto to EXO; subsequent clicks cycle EXO → MPV → AUTO. */
    fun togglePlaybackEngine() {
        clearExoRecoveryPreference()
        if (live || queued || channelList || fixture) {
            hint = "当前播放类型不支持切换播放器"
            return
        }
        val p = playable
        val ep = episode
        if (!mediaReady || p == null || ep == null) {
            hint = "播放器尚未就绪，暂时无法切换"
            return
        }
        val at = active.currentPosition.coerceAtLeast(0L)
        if (playbackEngine == PlaybackEngine.AUTO) {
            playbackEngine = PlaybackEngine.EXO
            android.util.Log.i("IDJ-ENGINE", "manual lock AUTO->EXO ep=${ep.vid} at=$at")
            play(ep, p, at)
            hint = "已锁定 EXO"
            return
        }
        if (playbackEngine == PlaybackEngine.MPV) {
            playbackEngine = PlaybackEngine.AUTO
            android.util.Log.i("IDJ-ENGINE", "manual switch MPV->AUTO ep=${ep.vid} at=$at")
            play(ep, p, at)
            hint = "已切换到自动选核"
            return
        }
        if (!MpvRoutePolicy.canEnterMpv(IdjApp.instance.settings.experimentalMpv)) {
            hint = "请先在播放设置中开启实验：MPV 播放器"
            return
        }
        if (p.uri.startsWith("$CENC_SCHEME://")) {
            hint = "CENC 解密流暂不支持 MPV，请继续使用 EXO"
            return
        }
        if (p.pythonProxyOrigin != null) {
            hint = "Python 代理流需要 EXO 的同源请求保护"
            return
        }
        if (p.live || (p.endpointPluginId != null && !MpvRoutePolicy.isPluginMpvCompatible(p.endpointPluginId, p.uri, p.kind, p.hls, p.kindUnknown, File(EpisodeCache.folder)))) {
            hint = "当前片源不支持 MPV，请继续使用 EXO"
            return
        }
        if (!MpvMediaPlayer.eligible(experimentalOptIn = IdjApp.instance.settings.experimentalMpv)) {
            hint = "当前设备不支持 MPV（需要 Android 7.0 或更高版本）"
            return
        }
        playbackEngine = PlaybackEngine.MPV
        android.util.Log.i("IDJ-ENGINE", "manual switch EXO->MPV ep=${ep.vid} at=$at")
        play(ep, p, at)
        if (mpvPlayer != null) hint = "已锁定 MPV；不支持的片源会提示手动切回 EXO"
        else playbackEngine = PlaybackEngine.EXO
    }

    /** Back to Exo (next play goes through Exo, or the session ends): one player at a time. */
    private fun dropMpv() {
        val m = mpvPlayer ?: return
        mpvPlayer = null
        m.onFatalError = null
        m.removeListener(listener)
        m.release()
    }

    private fun exoRecoveryToken(ep: HGEpisode?, failed: HGStream?): RecoveryIdentity? = failed?.let {
        RecoveryIdentity(ep?.vid.orEmpty(), lineIndex, it.streamId, it.url)
    }

    private fun clearExoRecoveryPreference() { preferExoAfterMpvFailureToken = null }

    /** MPV spike (debug only): debug.idj.mpvlane=1 hands the resolved address to the debug MpvLaneActivity. */
    private fun mpvLane(p: Playable, startAt: Long): Boolean = runCatching {
        if (android.os.Build.VERSION.SDK_INT < 25 || p.uri.startsWith("$CENC_SCHEME://")) return false
        val c = Class.forName("com.iduanju.jiebudiao.debug.MpvLaneActivity")
        if (c.getMethod("sysprop", String::class.java).invoke(null, "debug.idj.mpvlane") != "1") return false
        active.stop()
        android.util.Log.i("IDJ-MPV", "lane quality=${p.quality} codec=${p.codec} streams=${streams.map { "${it.quality}/${it.codec}" }}")
        c.getMethod("launch", Context::class.java, String::class.java, Map::class.java, Long::class.javaPrimitiveType)
            .invoke(null, ctx, p.uri, p.headers, startAt) as Boolean
    }.getOrElse { android.util.Log.w("IDJ", "mpv lane unavailable", it); false }

    private suspend fun playFixture() {
        // 缓存文件名跟随资产名，换夹具视频后不会复用旧文件
        val local = java.io.File(ctx.cacheDir, PlayerFixture.videoAsset)
        if (!local.exists()) withContext(Dispatchers.IO) { ctx.assets.open(PlayerFixture.videoAsset).use { input -> local.outputStream().use { input.copyTo(it) } } }
        playable = Playable(local.absolutePath, null, "", false)
        // 电视端夹具从记录的位置续播（startedAt 由 load 按续播规则算出）
        val source = PlayerSources.create(ctx, playable!!)
        if (startedAt > 0L) player.setMediaSource(source, startedAt) else player.setMediaSource(source)
        seekExtractor.setSource(local.absolutePath)
        mediaReady = true
        beforePrepare()
        status = ""
        active.prepare(); active.play()
    }

    private fun frameShown(src: String = "rendered") {
        // Buffered-ahead at first frame, read through the Player interface so MPV reports it
        // the same way; TIME_UNSET or any read failure records null ("-"), never a guess.
        val bufferedMs = runCatching {
            val buffered = active.bufferedPosition
            if (buffered == C.TIME_UNSET) null else (buffered - active.currentPosition).coerceAtLeast(0L)
        }.getOrNull()
        StartupLog.markFirstFrame(startupGen, src, bufferedMs)?.let { StartupLog.emitStartup(it) }
        handoff = null
        firstFrame = true
        shade = false
        // Not unconditionally false: a seek's target frame can render while still BUFFERING,
        // and the waiting indicator must match the real state until playback resumes. (The
        // spell account no longer reads this flag, so this clear can no longer swallow READY.)
        buffering = RebufferInterruptGate.bufferingAfterFrameShown(active.playbackState)
        error = null
        watchJob?.cancel()
        liveRetries = 0
        tags = currentTechTags()
    }

    /**
     * Next episodes: resolved and opened ahead, then handed to the preload manager, which stages them
     * by distance (+1 loads its first seconds, +2 only selects tracks — see PreloadPolicy). The rhythm
     * is unchanged: a short delay, the first frame first, long titles only near their end.
     */
    private fun prefetch(ep: HGEpisode) {
        // resolving a TVBox episode may open a hidden page or run scripts: not while another one plays
        if (channelList || queued || fixture || (tvPlayback && multiLine) || com.iduanju.jiebudiao.data.Catalog.isTVBox(seriesId) || !IdjApp.instance.settings.prefetchEnabled) return
        val index = epIndex
        prefetchJob = scope.launch {
            delay(3_000)
            while (!firstFrame) delay(500)
            val long = clock.dur > 15 * 60_000L
            // Long titles: only near the end, so a signed address does not expire before it is used.
            while (long && clock.dur - clock.pos > 90_000L) delay(2_000)
            if (epIndex != index) return@launch
            val prefer = lib.preferredQuality(seriesId)
            episodes.getOrNull(index + 1)?.let { prefetchEpisode(index + 1, it, prefer) }
            if (!long) {
                delay(4_500)
                if (epIndex == index) episodes.getOrNull(index + 2)?.let { prefetchEpisode(index + 2, it, prefer) }
            }
        }
    }

    /**
     * One ahead-episode: resolve + open via [EpisodeCache.get], then enqueue its media item with the
     * preload manager. CENC keeps the CencStore full-prefetch road, and an MPV session never enqueues —
     * both fall back to [EpisodeCache.preload].
     */
    private suspend fun prefetchEpisode(index: Int, ep: HGEpisode, prefer: String?) {
        val manager = preloadManager
        if (manager == null || mpvPlayer != null) {
            EpisodeCache.preload(ep, prefer)
            return
        }
        if (preloadByIndex[index]?.first == ep.vid) return
        val p = try {
            EpisodeCache.get(ep, prefer).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            setPreloadWarmState(ep.vid, WarmState.Failed)
            return
        }
        if (released || episodes.getOrNull(index)?.vid != ep.vid) return
        when {
            p.uri.startsWith("$CENC_SCHEME://") -> EpisodeCache.preload(ep, prefer)
            p.live -> Unit // live plays from its own address; nothing to stage
            p.uri.startsWith("/") && !p.hls -> setPreloadWarmState(ep.vid, WarmState.Done) // complete local file
            mpvPlayer != null -> EpisodeCache.preload(ep, prefer) // engine switched to MPV while resolving
            else -> {
                val item = PlayerSources.mediaItem(p)
                preloadByIndex[index] = ep.vid to item
                setPreloadWarmState(ep.vid, WarmState.Inflight)
                manager.add(item, index)
                manager.invalidate()
            }
        }
    }

    // ── watchdog / failover ─────────────────────────────────────────────────────────────────────────────

    private fun watchFirstFrame() {
        watchJob?.cancel()
        if (queued || fixture) return
        watchJob = scope.launch {
            // opening (container check, playlist) is part of the limit
            delay(((if (live) LIVE_FIRST_FRAME_MS else FIRST_FRAME_MS) - (System.currentTimeMillis() - openedAt)).coerceAtLeast(MIN_FIRST_FRAME_MS))
            if (firstFrame || !mediaReady || playsUnseen()) return@launch
            // Some OEM codecs reuse the surface across back-to-back episodes without firing onRenderedFirstFrame again.
            if (active.playbackState == Player.STATE_READY && active.isPlaying && active.currentPosition > startedAt + 400L) {
                frameShown("reuse")
                return@launch
            }
            if (!refreshed && !channelList) {
                refreshed = true
                startupTrace?.let { if (it.fail == "none") it.fail = "network" }
                episode?.let { ep ->
                    val cur = playable
                    if (cur != null && cur.encrypted && cur.uri.startsWith("/")) EpisodeCache.discard(ep, cur.uri) else EpisodeCache.forget(ep)
                }
                hint = "加载较慢，正在重新取流…"
                load(resumeAnchor(), forced = null, forceResolve = true)
                return@launch
            }
            if (failover(if (live) "信号较慢" else "加载较慢")) return@launch
            // Nothing else to try: give the only source more time before giving up.
            delay(LAST_CHANCE_MS)
            if (!firstFrame && mediaReady && !playsUnseen()) {
                active.pause()
                fail(if (live) "信号源暂时不可用" else if (streams.size > 1 || multiLine) "长时间没有画面，请换一个画质或线路" else "加载超时，请检查网络后重试")
            }
        }
    }

    /** Playing on without a surface: nothing will ever render, and nothing is wrong. */
    private fun playsUnseen(): Boolean = !hasSurface() && active.playbackState == Player.STATE_READY

    private fun watchStall() {
        if (stallJob?.isActive == true || queued || fixture) return
        stallJob = scope.launch {
            if (live) {
                delay(8_000)
                if (active.playbackState != Player.STATE_BUFFERING || !mediaReady) return@launch
                // The watchdog is cutting this spell short, whichever recovery follows.
                flushRebufferSpell("watchdog")
                if (!failover("信号中断")) reconnect()
                return@launch
            }
            // VOD stall watchdog: if buffering stalls without advancing bufferedPosition for 15s, recover automatically.
            var lastBuffered = active.bufferedPosition
            var stalledMs = 0L
            while (stalledMs < 15_000L) {
                delay(1_000L)
                if (active.playbackState != Player.STATE_BUFFERING || !mediaReady) return@launch
                val curBuffered = active.bufferedPosition
                if (curBuffered > lastBuffered + 1_500L) {
                    lastBuffered = curBuffered
                    stalledMs = 0L
                } else {
                    stalledMs += 1_000L
                }
            }
            if (active.playbackState != Player.STATE_BUFFERING || !mediaReady) return@launch
            // 15s without buffered progress: the watchdog ends this spell with its reading
            // before the failover / reconnect load / terminal fail it is about to trigger.
            flushRebufferSpell("watchdog")
            if (failover("缓冲超时")) return@launch
            if (autoSwitches < MAX_AUTO_SWITCHES) {
                autoSwitches++
                hint = "缓冲超时，正在重新连接…"
                episode?.let { EpisodeCache.forget(it) }
                load(resumeAnchor(), forced = stream, forceResolve = true)
            } else {
                active.pause()
                fail("缓冲超时，请检查网络或切换线路后重试")
            }
        }
    }

    /** Live only: the same address again, at the live edge. */
    private fun reconnect() {
        if (liveRetries >= 3) { fail("信号源暂时不可用"); return }
        liveRetries++
        hint = "正在重新连接…"
        load(null, forced = stream)
    }

    /** Next quality of this line, then the next line; at most three automatic switches per episode. */
    private fun failover(reason: String, preferLowerQuality: Boolean = false, preferExoForRecovery: Boolean = false): Boolean {
        if (queued || fixture || autoSwitches >= MAX_AUTO_SWITCHES) return false
        val at = resumeAnchor()
        val failed = stream
        failed?.let { triedStreams.add(streamKey(it)) }
        val untried = streams.filter { streamKey(it) !in triedStreams }
        // Completeness first: an untried complete stream beats any preview fragment.
        // After a decoder failure, prefer the highest playable stream below the failed
        // resolution. This avoids jumping randomly to a larger stream that will fail again.
        val lower = if (preferLowerQuality) failed?.let {
            DecoderCaps.lowerThanFailed(untried, it, emptySet(), seriesId, decodeFailures)
        } else null
        val candidate = lower
            ?: untried.firstOrNull { !it.preview && DecoderCaps.canPlay(it) }
            ?: untried.firstOrNull { !it.preview }
            ?: untried.firstOrNull { DecoderCaps.canPlay(it) } ?: untried.firstOrNull()
        if (candidate != null) {
            autoSwitches++
            hint = "$reason，已切换到「${if (channelList) liveLineName(candidate) else candidate.quality?.ifBlank { null } ?: "其他画质"}」"
            // The switch cuts any open spell short: end it with its reading, as a fail —
            // unless the watchdog already ended it, in which case this finds nothing.
            flushRebufferSpell("fail")
            if (preferExoForRecovery) preferExoAfterMpvFailureToken = exoRecoveryToken(episode, candidate)
            load(at, forced = candidate, preferExoForRecovery = preferExoForRecovery)
            return true
        }
        triedLines.add(lineIndex)
        val other = lines.indices.firstOrNull { it !in triedLines && episodeIndexOnLine(it, episode?.ep) >= 0 } ?: return false
        autoSwitches++
        val failedLineName = line?.name.orEmpty()
        switchLine(other)
        hint = "「$failedLineName」不可用，已切换到「${lines[other].name}」"
        flushRebufferSpell("fail")
        clearExoRecoveryPreference()
        load(at)
        return true
    }

    /**
     * A server that closes early leaves a still picture under a running clock: nothing is rendered any more, far from the
     * announced end. Not the next episode: the rest is fetched again, from a fresh address.
     */
    private fun brokeOff(): Boolean {
        if (live || queued || fixture || !mediaReady) return false
        val pos = active.currentPosition
        val dur = active.duration
        if (dur <= 0 || dur - pos < maxOf(15_000L, dur / 20) || autoSwitches >= MAX_AUTO_SWITCHES) return false
        val at = (pos - stillMs).coerceAtLeast(0L)
        if (cutAt >= 0 && kotlin.math.abs(at - cutAt) < 4_000) return false
        cutAt = at
        autoSwitches++
        hint = "播放中断，正在恢复…"
        episode?.let { EpisodeCache.forget(it) }
        load(at, forced = stream, forceResolve = true)
        return true
    }

    /** Every 250 ms while playing. */
    private fun watchRendering() {
        if (mpvPlayer != null) return // Exo decoder counters say nothing about libmpv; MPV stalls show up in IDJ-MPV diag
        val counters = listOfNotNull(player.videoDecoderCounters, player.audioDecoderCounters)
        if (counters.isEmpty() || !firstFrame || !mediaReady) return
        val n = counters.sumOf { it.ensureUpdated(); it.renderedOutputBufferCount.toLong() + it.skippedOutputBufferCount + it.droppedBufferCount }
        if (n != renderedCount) { renderedCount = n; stillMs = 0L } else if (!active.isLoading) { stillMs += 250L; if (stillMs == 5_000L) brokeOff() }
    }

    /** After a minute without trouble the next failure starts with all its options again. */
    private fun refill() {
        steadyMs += 250L
        if (steadyMs != 60_000L) return
        autoSwitches = 0; triedStreams.clear(); triedLines.clear(); refreshed = false; resniffed = false; liveRetries = 0
    }

    private fun streamKey(s: HGStream) = RecoveryIdentity(episode?.vid.orEmpty(), lineIndex, s.streamId, s.url)

    private fun fail(message: String) {
        clearExoRecoveryPreference()
        // Terminal: an open spell ends here with its reading, before emitFailure's own flush.
        flushRebufferSpell("fail")
        startupTrace?.let { t -> if (t.fail == "none") t.fail = "network"; StartupLog.emitFailure(t) }
        watchJob?.cancel(); stallJob?.cancel()
        handoff = null
        shade = false
        status = ""
        canSwitchSource = streams.size > 1 || if (tvPlayback) {
            lines.indices.any { it != lineIndex && episodeIndexOnLine(it, episode?.ep) >= 0 }
        } else multiLine
        error = message
    }

    /** 重试: a fresh address for the same episode, from where it stopped. */
    fun retry() {
        clearExoRecoveryPreference()
        val q = queue
        if (q != null) { q.select(epIndex); return }
        if (detail == null) { loadDetail(); return }
        resetAttempts()
        load(resumeAnchor(), forced = stream, forceResolve = true)
    }

    /** 换线路 on the error card: the next line / quality by hand. */
    fun switchSource() {
        val n = streams.size
        if (n > 1) {
            val i = streams.indexOfFirst { it.streamId == stream?.streamId }
            val next = streams[(i + 1).mod(n)]
            if (!multiLine || i + 1 < n) { autoSwitches = 0; triedStreams.clear(); load(resumeAnchor(), forced = next); return }
        }
        if (tvPlayback && multiLine) {
            val next = (1 until lines.size).asSequence().map { (lineIndex + it).mod(lines.size) }
                .firstOrNull { episodeIndexOnLine(it, episode?.ep) >= 0 }
            if (next != null) selectLine(next) else if (n > 1) selectStream(streams.first()) else retry()
        } else if (multiLine) selectLine((lineIndex + 1).mod(lines.size)) else retry()
    }

    private fun onFailed(e: PlaybackException) {
        if (e.errorCode in 7000..7009 && onEffectFailure()) {
            val at = active.currentPosition.coerceAtLeast(0L)
            val go = active.playWhenReady
            if (at > 0L && !live) active.seekTo(at)
            active.prepare()
            active.playWhenReady = go
            hint = "当前设备不支持 GPU 画质增强，已自动回退"
            return
        }
        // A late error of the previous episode while the next one is still being resolved.
        if (queued || !mediaReady) return
        android.util.Log.w("IDJ", "playback error ${e.errorCodeName}", e)
        if (live && e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            active.seekToDefaultPosition(); active.prepare(); return
        }
        val http = generateSequence<Throwable>(e) { it.cause }.mapNotNull {
            when (it) {
                is HttpDataSource.InvalidResponseCodeException -> it.responseCode
                is MpvHttpStatusException -> it.statusCode
                else -> null
            }
        }.firstOrNull()
        // Capture the failing engine before any recovery releases or switches it.
        val failedOnMpv = usingMpv
        val exoError = generateSequence<Throwable>(e) { it.cause }
            .filterIsInstance<androidx.media3.exoplayer.ExoPlaybackException>().firstOrNull()
        val rendererType = exoError?.takeIf {
            !failedOnMpv && it.type == androidx.media3.exoplayer.ExoPlaybackException.TYPE_RENDERER &&
                it.rendererIndex in 0 until player.rendererCount
        }?.let {
            runCatching { player.getRendererType(it.rendererIndex) }.getOrNull()
        }
        // Media3's decoder error codes are shared by audio and video. Unknown renderer
        // evidence stays non-video rather than incorrectly downgrading video on audio errors.
        // Classify Exo errors from the same nested Exo exception whose renderer is inspected;
        // MPV has no Exo renderer evidence and uses its dedicated decoder-failure memory.
        val decoderErrorCode = exoError?.errorCode ?: e.errorCode
        val videoDecoderFailure = !failedOnMpv &&
            DecoderCaps.isVideoDecoderError(decoderErrorCode, rendererType)
        val mpvDecoderFailure = failedOnMpv && DecoderCaps.isDecoderError(decoderErrorCode)
        val decoderFailure = videoDecoderFailure || mpvDecoderFailure
        val rendererDecoderFailure = DecoderCaps.isDecoderError(decoderErrorCode) && !failedOnMpv
        // A signed address that outlived its validity: resolve again once before blaming the source.
        val expired = if (reused) http != null && http in 400..499 else (http == 401 || http == 403 || http == 404 || http == 410) && System.currentTimeMillis() - loadedAt > 30_000L
        startupTrace?.let { t ->
            t.http = StartupLog.httpClass(http)
            t.fail = when {
                expired -> "expired"
                http != null -> "http"
                decoderFailure -> "decoder"
                DecoderCaps.isParsingError(e.errorCode) -> "parse"
                DecoderCaps.isIoError(e.errorCode) -> "io"
                else -> "network"
            }
        }
        // Decoder failures are device capability evidence; HTTP and network failures must not
        // poison the session-local host/quality memory.
        val failedStream = stream
        if (decoderFailure) failedStream?.let {
            if (mpvDecoderFailure) mpvDecodeFailures.remember(it, seriesId)
            else if (videoDecoderFailure) decodeFailures.remember(it, seriesId)
        }
        if (!decoderFailure && !refreshed && expired && !channelList) {
            refreshed = true
            episode?.let { EpisodeCache.forget(it) }
            load(resumeAnchor(), forced = stream, forceResolve = true)
            return
        }
        val current = playable
        val ep = episode
        // An audio or unclassified decoder failure cannot be repaired by changing video
        // quality. End this attempt without entering the stream/quality failover path.
        if (rendererDecoderFailure && !decoderFailure) {
            fail(if (rendererType == androidx.media3.common.C.TRACK_TYPE_AUDIO) "音频解码失败" else "媒体解码失败")
            return
        }
        val preferExoForRecovery = decoderFailure && playbackEngine == PlaybackEngine.AUTO && failedOnMpv && current != null && ep != null
        if (preferExoForRecovery) preferExoAfterMpvFailureToken = exoRecoveryToken(ep, failedStream)
        if (decoderFailure && playbackEngine == PlaybackEngine.AUTO && !failedOnMpv && current != null && ep != null &&
            IdjApp.instance.settings.experimentalMpv && MpvMediaPlayer.eligible(experimentalOptIn = true)) {
            val at = resumeAnchor() ?: active.currentPosition.coerceAtLeast(0L)
            // Reuse this episode's resolved Playable and resume point. Failure memory above is
            // keyed by the original HGStream URL, never the potentially local Playable URI.
            if (mpvRoute(current, at)) return
        }
        if (!decoderFailure && !refreshed && current != null && ep != null && current.encrypted) {
            // A damaged cache file, or a download whose address ran out half way: start over with a fresh one.
            refreshed = true
            if (current.uri.startsWith("/")) EpisodeCache.discard(ep, current.uri) else EpisodeCache.forget(ep)
            load(resumeAnchor(), forced = stream, forceResolve = true)
            return
        }
        // The address looked like one container and is another.
        if (!decoderFailure && !resniffed && playable?.sniffed == false && playable?.encrypted == false &&
            (e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED || e.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
                e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)) {
            resniffed = true
            startupTrace?.resniff = true
            load(resumeAnchor(), forced = stream, forceSniff = true)
            return
        }
        val reason = when {
            decoderFailure -> "当前画质无法解码"
            http != null -> "播放地址失效（$http）"
            live -> "信号中断"
            else -> "播放失败"
        }
        // MPV uses its own failure memory, but without a matching Exo video renderer do not
        // interpret its decoder code as evidence for a video-resolution downshift.
        if (failover(reason, preferLowerQuality = videoDecoderFailure, preferExoForRecovery = preferExoForRecovery)) return
        clearExoRecoveryPreference()
        if (live && firstFrame) { reconnect(); return }
        fail(
            when {
                generateSequence<Throwable>(e) { it.cause }.any { it is com.iduanju.jiebudiao.tvbox.LanRefused } -> com.iduanju.jiebudiao.core.tvbox.TVBoxEngine.LAN_REFUSED
                decoderFailure -> "设备无法解码这个视频"
                e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED || e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "网络连接失败，请检查网络后重试"
                http != null -> "播放地址失效（HTTP $http）"
                e.errorCode in 2000..2999 -> "视频加载失败，请重试"
                e.errorCode in 3000..3999 -> "无法识别这个视频的格式"
                live -> "信号源暂时不可用"
                else -> "播放失败：${e.errorCodeName.removePrefix("ERROR_CODE_")}"
            },
        )
    }

    /** An untried complete stream of this episode, playable ones first; null when only previews remain. */
    private fun completeUntriedStream(): HGStream? {
        val untried = streams.filter { !it.preview && streamKey(it) !in triedStreams }
        return untried.firstOrNull { DecoderCaps.canPlay(it) } ?: untried.firstOrNull()
    }

    private fun onEnded() {
        if (brokeOff()) return
        if (sleepMode == -1) {
            setSleep(0, quiet = true)
            active.pause()
            hint = "本集已播完，定时暂停"
            return
        }
        if (queued) return
        if (replay != null) { backToLive(); return }
        if (live) { reconnect(); return }
        // playable is set on every play path (the quick cache path may leave stream null), so the
        // preview judgement reads it, never the stream.
        val preview = playable?.preview == true
        val complete = if (preview) completeUntriedStream() else null
        when (EndedDecision.decide(preview, complete != null, autoNext, epIndex + 1 < episodes.size)) {
            EndedDecision.Action.SwitchToComplete -> {
                stream?.let { triedStreams.add(streamKey(it)) }
                hint = "预览片段已结束，正在切换完整版…"
                load(resumeAnchor(), forced = complete)
            }
            EndedDecision.Action.StopAtPreview -> {
                // Stop in place: ended raises the replay / source-picker affordance, but the episode
                // is not finished — no auto-next, no final-ended, no watched mark (see recordProgress).
                recordProgress(force = true)
                active.pause()
                ended = true
                hint = "预览片段已结束"
            }
            EndedDecision.Action.Next -> {
                handoff = episodes.getOrNull(epIndex + 1)?.vid?.let { EpisodeCache.peekFirstFrame(it) }
                next()
            }
            EndedDecision.Action.Final -> if (episodes.isNotEmpty()) {
                ended = true
                onFinalEnded()
            }
            EndedDecision.Action.Stay -> Unit
        }
    }

    // ── transport ───────────────────────────────────────────────────────────────────────────────────────

    fun togglePlay() {
        // what the player still holds is the previous episode
        if (!mediaReady) return
        if (active.isPlaying) active.pause()
        else {
            if (live && mediaReady && active.playbackState != Player.STATE_IDLE) active.seekToDefaultPosition()
            if (active.playbackState == Player.STATE_IDLE && mediaReady && error == null) active.prepare()
            active.play()
        }
    }

    fun seekBy(deltaMs: Long) {
        if (live) return
        val max = active.duration.takeIf { it > 0L } ?: clock.dur.takeIf { it > 0L } ?: Long.MAX_VALUE
        val base = clock.activeSeekTargetMs() ?: active.currentPosition.coerceAtLeast(0L)
        val t = (base + deltaMs).coerceIn(0L, max)
        if (mediaReady) clock.beginSeekHold(t)
        active.seekTo(t)
        hint = if (deltaMs < 0) "-${-deltaMs / 1000}s" else "+${deltaMs / 1000}s"
    }

    fun seekTo(ms: Long) {
        if (live) return
        val max = active.duration.takeIf { it > 0L } ?: clock.dur.coerceAtLeast(0L)
        val t = if (max > 0L) ms.coerceIn(0L, max) else ms.coerceAtLeast(0L)
        if (mediaReady) clock.beginSeekHold(t)
        active.seekTo(t)
    }

    fun applySpeed(value: Float) {
        speed = value
        holdLocked = false
        holding = false
        PlayerPrefs.setSpeed(ctx, value)
        if (!live) active.setPlaybackSpeed(value)
    }

    fun startHold(initial: Float = 2f) {
        if (live) return
        holding = true
        holdLocked = false
        holdSpeed = initial
        active.setPlaybackSpeed(initial)
    }

    fun updateHoldSpeed(value: Float) {
        if (live || (!holding && !holdLocked)) return
        holdSpeed = value
        active.setPlaybackSpeed(value)
    }

    fun lockHold() {
        if (live || !holding) return
        holdLocked = true
        holding = false
        active.setPlaybackSpeed(holdSpeed)
    }

    fun endHold(force: Boolean = false) {
        if (force) holdLocked = false
        if (!holding && !force) return
        holding = false
        if (!holdLocked && !live) active.setPlaybackSpeed(speed)
    }

    fun hold(on: Boolean) {
        if (on) startHold(2f) else endHold(force = false)
    }

    /** Re-sync Compose playing state with ExoPlayer after Activity resume / PiP transition. */
    fun syncPlayingState() {
        playing = active.isPlaying
        wakePoll()
    }

    fun toggleMute() {
        muted = !muted
        active.volume = if (muted) 0f else 1f
        hint = if (muted) "已静音" else "已取消静音"
    }

    fun applyAutoNext(on: Boolean) { autoNext = on; PlayerPrefs.setAutoNext(ctx, on) }

    fun setSleep(mode: Int, quiet: Boolean = false) {
        sleepMode = mode
        sleepEndMs = if (mode > 0) System.currentTimeMillis() + mode * 60_000L else 0L
        wakePoll()
        if (!quiet) hint = when (mode) {
            0 -> "定时关闭：已取消"
            -1 -> "定时关闭：播完本集暂停"
            else -> "定时关闭：$mode 分钟后暂停"
        }
    }

    // ── tracks ──────────────────────────────────────────────────────────────────────────────────────────

    private fun choices(tracks: Tracks, type: Int): List<TrackChoice> {
        val out = ArrayList<TrackChoice>()
        for (g in tracks.groups) {
            if (g.type != type) continue
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val n = out.size + 1
                val lang = f.language?.takeIf { it.isNotBlank() && it != "und" }?.let { java.util.Locale.forLanguageTag(it).displayLanguage.ifBlank { it } }
                val label = f.label?.takeIf { it.isNotBlank() } ?: lang ?: if (type == C.TRACK_TYPE_AUDIO) "音轨 $n" else "字幕 $n"
                val detail = if (type == C.TRACK_TYPE_AUDIO) listOfNotNull(
                    lang?.takeIf { it != label }, TechTags.audioName(f.sampleMimeType), f.channelCount.takeIf { it > 0 }?.let { if (it == 6) "5.1" else if (it == 8) "7.1" else "$it.0" },
                ).joinToString(" · ") else lang?.takeIf { it != label }.orEmpty()
                out.add(TrackChoice(label, detail, g.isTrackSelected(i), g, i))
            }
        }
        return out
    }

    fun selectAudio(t: TrackChoice) {
        active.trackSelectionParameters = active.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)).build()
    }

    /** null = subtitles off. */
    fun selectText(t: TrackChoice?) {
        active.trackSelectionParameters = active.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, t == null)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .apply { if (t != null) addOverride(TrackSelectionOverride(t.group.mediaTrackGroup, t.index)) }.build()
        hint = if (t == null) "字幕：关闭" else "字幕：${t.label}"
    }

    // ── clock / progress ────────────────────────────────────────────────────────────────────────────────

    private suspend fun poll() {
        var tick = 0
        while (currentCoroutineContext().isActive) {
            val isPlaying = active.isPlaying
            if (usingMpv) tags = currentTechTags()
            if (mediaReady) {
                clock.updateFromPlayer(
                    rawPosMs = active.currentPosition,
                    rawDurMs = active.duration,
                    rawBufferedMs = active.bufferedPosition,
                    rawBufferedStartMs = mpvPlayer?.bufferedStartPositionMs ?: 0L,
                    live = live,
                    buffering = active.playbackState == Player.STATE_BUFFERING,
                )
            }
            playing = isPlaying
            if (isPlaying && !firstFrame && mediaReady && active.playbackState == Player.STATE_READY && clock.pos > startedAt + 500L && hasSurface()) {
                frameShown("reuse")
            }
            if (isPlaying) { watchedMs[0] += 250L; if (firstFrame) { refill(); watchRendering() } }
            if (sleepMode > 0 && sleepEndMs > 0L && System.currentTimeMillis() >= sleepEndMs) {
                active.pause()
                setSleep(0, quiet = true)
                hint = "定时关闭已暂停"
            }
            UiEvidence.playerPositionMs = clock.pos; UiEvidence.playerPlaying = isPlaying
            if (++tick % 20 == 0 && isPlaying && !channelList) recordProgress(force = false)
            if (isPlaying || active.playbackState == Player.STATE_BUFFERING) {
                delay(250)
            } else if (sleepMode > 0 && sleepEndMs > 0L) {
                delay(1000)
            } else {
                val snap = pollWake.value
                pollWake.first { it != snap }
            }
        }
    }

    private fun recordProgress(force: Boolean) {
        if (queued || seriesId == PlayerFixture.COLOR_BARS) return
        val d = detail ?: return
        val ep = episode ?: return
        val now = System.currentTimeMillis()
        if (d.isLive) {
            lib.record(WatchProgress(seriesId, d.title, d.cover, epIndex, ep.ep, 0.0, 0.0, now, ep.title, ep.page.orEmpty()))
            return
        }
        if (!mediaReady || !(firstFrame || active.playbackState == Player.STATE_READY)) return
        val pos = runCatching { active.currentPosition }.getOrDefault(clock.pos).coerceAtLeast(0L)
        val dur = runCatching { active.duration.coerceAtLeast(0L) }.getOrDefault(clock.dur)
        if (playable?.preview == true) {
            // A preview's own length is not the episode's: recording it as the duration would read as
            // finished (fraction ~1). Keep the position as a resume point with an unknown duration,
            // and do not report progress outward — the episode was not watched through.
            lib.record(WatchProgress(seriesId, d.title, d.cover, epIndex, ep.ep, pos / 1000.0, 0.0, now))
            return
        }
        lib.record(WatchProgress(seriesId, d.title, d.cover, epIndex, ep.ep, pos / 1000.0, dur / 1000.0, now))
        val pluginEp = com.iduanju.jiebudiao.core.plugin.PluginVideo.parseEp(ep.vid)
        if (pluginEp != null && pos > 0L) {
            val (pid, rawSid, rawEid) = pluginEp
            if (!force) IdjApp.instance.pluginAccounts.reportProgressAsync(pid, rawSid, rawEid, ep.ep, pos, dur, watchedMs[0].coerceAtLeast(1500L), force = false)
            else if (watchedMs[0] >= 1000L) IdjApp.instance.pluginAccounts.reportProgressAsync(pid, rawSid, rawEid, ep.ep, pos, dur, watchedMs[0], force = true)
        } else if (com.iduanju.jiebudiao.data.Catalog.isHongguo(seriesId) && pos > 0L) {
            if (!force) IdjApp.instance.hgWebAccount.reportProgressAsync(seriesId, ep.vid, ep.ep, pos, watchedMs[0].coerceAtLeast(1500L), force = false)
            else if (watchedMs[0] >= 1000L) IdjApp.instance.hgWebAccount.reportProgressAsync(seriesId, ep.vid, ep.ep, pos, watchedMs[0], force = true)
        }
    }

    private companion object {
        /** Started last: while one screen fades into the next, both sessions are there for a moment. */
        var current: PlayerSession? = null
        const val MIN_FIRST_FRAME_MS = 2_000L
        const val FIRST_FRAME_MS = 8_000L
        const val LIVE_FIRST_FRAME_MS = 6_000L
        const val LAST_CHANCE_MS = 17_000L
        const val MAX_AUTO_SWITCHES = 3
    }
}
