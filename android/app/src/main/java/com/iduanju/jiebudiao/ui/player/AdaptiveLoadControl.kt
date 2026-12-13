@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.iduanju.jiebudiao.ui.player

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocation
import androidx.media3.exoplayer.upstream.Allocator
import java.util.concurrent.atomic.AtomicLong

/**
 * User-set resume threshold as a delegating [LoadControl]: every decision forwards
 * to the [DefaultLoadControl] built by [PlayerFactory.loadControl] except
 * [shouldStartPlayback] after a player's first start, which applies the user's
 * resume setting uniformly.
 *
 * Why delegation instead of subclassing DefaultLoadControl: subclassing would have
 * to replicate the Builder assembly (allocator, buffer durations, target bytes,
 * back buffer) and still could not see DefaultLoadControl's internal per-player
 * loading state machine, so any override would be guessing at state it cannot
 * observe. Delegation intercepts exactly one decision point — may playback start
 * (again) yet — and leaves loading, back-buffer and lifecycle behaviour
 * byte-for-byte the default implementation's.
 *
 * Behaviour: before the first start (cold start) the delegate alone decides — its
 * [BufferPolicy.BUFFER_FOR_PLAYBACK_MS] gate is the only cold threshold, with no
 * throughput-based hold layered on top. The first delegate-true latches that
 * player's gate. After the latch, seek recovery and rebuffer resumes are judged
 * identically against the user's resume setting (read through [resumeMsProvider]
 * on every call, so a settings change takes effect at the next seek/stall in the
 * same session), with three escapes: a fully buffered tail resumes at once, a
 * stopped loader (byte ceiling or duration cap reached, so the buffer cannot
 * grow toward the setting) resumes instead of deadlocking, and a
 * stuck-buffer escape covers a buffered duration that never reflects the
 * samples actually queued: media3's progressive buffered position is the
 * minimum over tracks of the largest queued timestamp, so one empty or
 * pending-reset track (long-GOP feeding ahead of the keyframe, a lagging
 * track) pins it at 0 while tens of MB download and enqueue. When, at one
 * playback position, that player queues [STUCK_BUFFER_ESCAPE_BYTES] of fresh
 * allocations without the buffered duration reaching the setting, playback
 * resumes instead of waiting on a figure that cannot move. [onPrepared] and
 * [onStopped] reset the latch for the next media.
 *
 * The escape's evidence is a per-player gross queued-bytes counter, never the
 * shared allocator's byte total. The delegate's allocator is a pool shared
 * with the preload manager: a seek flush releases allocations back into the
 * pool and re-queueing reuses them, so any net/in-use total can stay flat (or
 * dip and recover between two judgements) while tens of MB are really being
 * queued — and next-episode preload queueing would inflate the same total
 * while the main buffer is genuinely empty. Instead, every [getAllocator]
 * call hands out a [TrackingAllocator] wrapper over the shared pool that
 * counts the gross bytes allocated through it (releases never subtract, pool
 * reuse counts again on re-allocation). A player claims the newest unclaimed
 * wrapper at its first [onPrepared] — the player is constructed (and takes
 * its allocator) after the preload manager takes its own, and the preload
 * manager never calls [onPrepared], so its wrapper stays unclaimed and its
 * queueing can never release the main player's gate. One honest limit: a
 * period taken over from preload keeps allocating through the preload
 * wrapper, so the escape under-counts for a taken-over episode and simply
 * does not fire there; the normal buffered-duration path is unaffected.
 *
 * All gate state is keyed by [PlayerId]: this instance is shared between the main
 * player and the preload manager (they must share the delegate's allocator pool).
 * Per-player gates keep each player's lifecycle confined to its own state, exactly
 * as the delegate does.
 *
 * Live playback (target live offset set) is judged by the same setting — the
 * provider supplies the Live kind's value — with the same escapes; the
 * delegate's own live halving never substitutes for the user's live slider.
 *
 * [resumeMsProvider] defaults to the LongVideo kind's
 * PlaybackSettings.resumeBufferMs(kind); production passes a provider for the
 * session's kind. The
 * default lambda is not evaluated at construction time, so building this control
 * never touches IdjApp. Tests inject a fake provider. [queuedBytesProvider],
 * when non-null, replaces the claimed wrapper's gross counter as the escape's
 * evidence (keyed by [PlayerId] so tests can prove per-player isolation);
 * production passes null and reads the wrapper.
 */
internal class AdaptiveLoadControl(
    private val delegate: DefaultLoadControl,
    private val resumeMsProvider: () -> Long = { PlaybackSettings.resumeBufferMs(ResumeBufferKind.LongVideo).toLong() },
    private val queuedBytesProvider: ((PlayerId) -> Long)? = null,
) : LoadControl by delegate {

    /**
     * Allocator wrapper over the shared pool counting gross queued bytes:
     * every [allocate] adds one allocation length, releases never subtract.
     * Pool reuse after a seek flush therefore counts as the fresh queueing it
     * is, where a net total would stay flat. All pool operations forward to
     * [inner] unchanged, including [getTotalBytesAllocated], so loading
     * decisions that read the pool total see exactly the delegate's figure.
     */
    private class TrackingAllocator(private val inner: Allocator) : Allocator {
        /** Gross bytes allocated through this wrapper since it was handed out. */
        val grossQueuedBytes = AtomicLong(0L)

        override fun allocate(): Allocation {
            val allocation = inner.allocate()
            grossQueuedBytes.addAndGet(inner.individualAllocationLength.toLong())
            return allocation
        }

        override fun release(allocation: Allocation) = inner.release(allocation)

        override fun release(allocationNode: Allocator.AllocationNode) =
            inner.release(allocationNode)

        override fun trim() = inner.trim()

        override fun getTotalBytesAllocated(): Int = inner.totalBytesAllocated

        override fun getIndividualAllocationLength(): Int = inner.individualAllocationLength
    }

    /** One player's start gate: the latch plus its stuck-buffer baseline. */
    private class StartGate {
        /** True once playback has been allowed to start; afterwards the resume setting judges. */
        var hasStarted = false

        /**
         * Playback position (us) the stuck-buffer baseline was taken at, or
         * null when no baseline is held. Growth only counts at this exact
         * position: a seek elsewhere starts a fresh baseline there.
         */
        var stuckPositionUs: Long? = null

        /** Gross queued bytes when the baseline was taken; valid iff [stuckPositionUs] is set. */
        var stuckBaselineBytes: Long = 0L

        /**
         * The allocator wrapper this player claimed at its first onPrepared,
         * or null when it claimed none (no wrapper was outstanding). Kept
         * across re-prepares of the same player; dropped with the gate on
         * release. The preload manager's wrapper is never claimed.
         */
        var tracker: TrackingAllocator? = null

        fun clearStuckBaseline() {
            stuckPositionUs = null
            stuckBaselineBytes = 0L
        }

        fun reset() {
            hasStarted = false
            clearStuckBaseline()
        }
    }

    // Guarded by [gateLock]: the main player and the preload manager call this
    // control from different threads.
    private val gateLock = Any()
    private val gates = HashMap<PlayerId, StartGate>()

    // Wrappers handed out by getAllocator and not yet claimed by a player's
    // first onPrepared, in hand-out order. The preload manager's wrapper
    // stays here for the control's lifetime (it never prepares a player
    // through this control), which is exactly what excludes preload queueing
    // from every player's escape evidence. Guarded by [gateLock].
    private val unclaimedTrackers = ArrayList<TrackingAllocator>()

    // Explicit forwards for every LoadControl method the delegate implements
    // beyond the lifecycle/start-gate overrides below. Kotlin interface
    // delegation (`LoadControl by delegate`) does NOT generate forwards for
    // Java `default` interface methods: the compiled class only forwarded the
    // abstract getAllocator, so the inherited defaults for
    // getBackBufferDurationUs(PlayerId), retainBackBufferFromKeyframe(PlayerId),
    // shouldContinueLoading(Parameters) and onTracksSelected(Parameters, ...)
    // threw IllegalStateException ("... not implemented") — and
    // ExoPlayerImplInternal calls the back-buffer pair while constructing the
    // player, so building a player crashed before any media loaded.
    // shouldContinuePreloading's default merely logs and returns false, which
    // would silently disable preloading instead of asking the delegate.
    // These overrides must stay: removing any one reintroduces that crash
    // (AdaptiveLoadControlTest pins each forward against the delegate).

    /**
     * A fresh [TrackingAllocator] over the delegate's shared pool per call:
     * the preload manager takes one when it is built, each player takes one
     * when it is constructed, and the wrapper's gross counter is what
     * attributes queueing to that owner (see the class doc). Returning the
     * bare pool here would make main and preload queueing indistinguishable.
     */
    override fun getAllocator(): Allocator = synchronized(gateLock) {
        TrackingAllocator(delegate.allocator).also { unclaimedTrackers.add(it) }
    }

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<ExoTrackSelection>,
    ) {
        delegate.onTracksSelected(parameters, trackGroups, trackSelections)
    }

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
        delegate.shouldContinueLoading(parameters)

    override fun shouldContinuePreloading(
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        bufferedDurationUs: Long,
    ): Boolean = delegate.shouldContinuePreloading(timeline, mediaPeriodId, bufferedDurationUs)

    override fun getBackBufferDurationUs(playerId: PlayerId): Long =
        delegate.getBackBufferDurationUs(playerId)

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean =
        delegate.retainBackBufferFromKeyframe(playerId)

    override fun onPrepared(playerId: PlayerId) {
        synchronized(gateLock) {
            val gate = gates.getOrPut(playerId) { StartGate() }
            gate.reset()
            // First prepare claims the newest unclaimed wrapper: this player
            // was constructed (taking its allocator) after the preload
            // manager took its own, so the newest outstanding wrapper is the
            // player's and the preload wrapper stays unclaimed. Re-prepares
            // keep the claimed wrapper; its gross counter is monotonic, and
            // baselines are re-taken per stall, so nothing carries over.
            if (gate.tracker == null && unclaimedTrackers.isNotEmpty()) {
                gate.tracker = unclaimedTrackers.removeAt(unclaimedTrackers.lastIndex)
            }
        }
        delegate.onPrepared(playerId)
    }

    override fun onStopped(playerId: PlayerId) {
        synchronized(gateLock) { gates[playerId]?.reset() }
        delegate.onStopped(playerId)
    }

    override fun onReleased(playerId: PlayerId) {
        synchronized(gateLock) { gates.remove(playerId) }
        delegate.onReleased(playerId)
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val delegateSays = delegate.shouldStartPlayback(parameters)
        return synchronized(gateLock) {
            val gate = gates.getOrPut(parameters.playerId) { StartGate() }
            if (!gate.hasStarted) {
                // Cold start: the delegate's 1.5 s gate alone decides, and its
                // first true latches this player into post-start judging. The
                // stuck-buffer escape never arms here: cold growth must not
                // count toward a later resume.
                if (delegateSays) {
                    gate.hasStarted = true
                    gate.clearStuckBaseline()
                }
                return@synchronized delegateSays
            }
            // Latched: seek recovery and rebuffer resumes share one judgement —
            // the user's resume setting for this session's kind — regardless of
            // parameters.rebuffering, and live (target live offset set) alike:
            // the Live kind's slider is the threshold, not the delegate's halved
            // live value. Every release path below clears the stuck baseline, so
            // a later stall at the same position must re-earn the escape.
            val bufferedMs = playoutBufferedMs(parameters)
            val remainingMs = remainingPlayoutMs(parameters)
            // Tail guard: a fully buffered remainder resumes at once, even
            // below the setting, because waiting cannot add media that does
            // not exist (shouldResume also caps its target at the remainder).
            if (remainingMs != null && bufferedMs >= remainingMs) {
                gate.clearStuckBaseline()
                return@synchronized true
            }
            // The loader has stopped (byte ceiling or max buffer reached), so
            // the buffer cannot grow toward the setting: resume now instead of
            // deadlocking against a threshold that can never fill. The byte
            // ceiling can bind on its own (prioritizeTimeOverSizeThresholds is
            // false), so this guard is what keeps a high-bitrate stream from
            // stalling forever below the user's setting.
            if (!delegate.shouldContinueLoading(parameters)) {
                gate.clearStuckBaseline()
                return@synchronized true
            }
            if (BufferPolicy.shouldResume(bufferedMs, resumeMsProvider(), remainingMs)) {
                gate.clearStuckBaseline()
                return@synchronized true
            }
            // Below the setting with the loader still running: judge the
            // stuck-buffer escape. bufferedMs is pinned below the setting
            // (often at 0, see the class doc) while samples keep queueing, so
            // this player's gross queued bytes at this exact position are the
            // evidence that media is really arriving. The counter is gross
            // and per-player (see the class doc): a seek flush releasing
            // allocations back into the shared pool and re-queueing reusing
            // them still counts, and preload queueing never does. First
            // sight of a position — including after a seek moved it — only
            // records the baseline. A player that claimed no wrapper has no
            // evidence and never escapes on this path.
            val queuedBytes = queuedBytesProvider?.invoke(parameters.playerId)
                ?: gate.tracker?.grossQueuedBytes?.get()
                ?: 0L
            if (gate.stuckPositionUs != parameters.playbackPositionUs) {
                gate.stuckPositionUs = parameters.playbackPositionUs
                gate.stuckBaselineBytes = queuedBytes
                return@synchronized false
            }
            if (queuedBytes - gate.stuckBaselineBytes >= STUCK_BUFFER_ESCAPE_BYTES) {
                gate.clearStuckBaseline()
                return@synchronized true
            }
            false
        }
    }

    /**
     * Buffered media in playout milliseconds: media duration scaled by playback
     * speed, the same calibre DefaultLoadControl compares its own thresholds in,
     * so the resume setting means the same thing at any playback speed.
     */
    private fun playoutBufferedMs(parameters: LoadControl.Parameters): Long =
        Util.getPlayoutDurationForMediaDuration(parameters.bufferedDurationUs, parameters.playbackSpeed) / 1_000L

    // Reused period holder for remainingPlayoutMs; only touched under gateLock.
    private val reusablePeriod = Timeline.Period()

    /**
     * Playout milliseconds of media remaining in the stream, or null when it
     * cannot be proven to be the tail: an empty/unknown timeline, a period
     * the timeline does not contain, an unset period duration, or any period
     * after the current one (the buffer can still grow into it, so the resume
     * setting stays uncapped). Only the final period of the timeline caps the
     * setting. [LoadControl.Parameters.playbackPositionUs] is the position
     * within the current period (ExoPlayer converts the renderer position with
     * toPeriodTime), so the remainder is the period duration minus that
     * position. Callers hold [gateLock].
     */
    private fun remainingPlayoutMs(parameters: LoadControl.Parameters): Long? {
        val timeline = parameters.timeline
        if (timeline.isEmpty) return null
        val periodIndex = timeline.getIndexOfPeriod(parameters.mediaPeriodId.periodUid)
        if (periodIndex < 0 || periodIndex != timeline.periodCount - 1) return null
        val period = timeline.getPeriod(periodIndex, reusablePeriod)
        if (period.durationUs == C.TIME_UNSET || period.durationUs < 0L) return null
        val remainingUs = (period.durationUs - parameters.playbackPositionUs).coerceAtLeast(0L)
        return Util.getPlayoutDurationForMediaDuration(remainingUs, parameters.playbackSpeed) / 1_000L
    }

    private companion object {
        /**
         * Gross queued bytes at one position that prove the buffered duration
         * is stuck rather than merely slow: 16 MiB. A normal seek needs far
         * less than this to show the default 500 ms resume setting, and the
         * prefetch window at lim=8 holds only 8-16 MiB (buffered + in-flight
         * capped at 48 MiB), so 16 MiB of fresh queueing with the buffered
         * figure still below the setting cannot be an ordinary slow fill —
         * it is samples enqueueing behind a track whose queued timestamp
         * keeps the reported buffered position pinned.
         */
        const val STUCK_BUFFER_ESCAPE_BYTES: Long = 16L * 1024L * 1024L
    }
}
