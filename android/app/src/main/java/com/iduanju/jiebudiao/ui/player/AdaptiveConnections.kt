package com.iduanju.jiebudiao.ui.player

import kotlin.math.max
import kotlin.math.min

internal class AdaptiveConnections(private val ceiling: Int = MAX_CONNECTIONS, startLimit: Int = START_CONNECTIONS) {
    // D2: the connection count this open starts (and resets) at — the Factory passes
    // Playable.startupConnections through. An unset/non-positive startLimit keeps the
    // historic default start; any value is clamped into [normal floor, ceiling].
    // Readable (not private) so open() can push it onto the rebuffer line's init=
    // beside the ceiling; observation only, nothing outside writes it.
    val initialLimit: Int = if (startLimit > 0) {
        startLimit.coerceIn(min(MIN_NORMAL_CONNECTIONS, ceiling.coerceAtLeast(1)), ceiling.coerceAtLeast(1))
    } else {
        min(START_CONNECTIONS, ceiling)
    }
    var limit: Int = initialLimit
        private set
    private var emaBytesPerSec = 0.0
    /** True once at least one network-fed block has seeded the EMA. */
    var hasEma: Boolean = false
        private set
    private var blocksSinceEval = 0
    /** EMA samples fed since the last evaluation; the watchdog grow path keys on this. */
    private var samplesSinceEval = 0
    private var lastEvalMs = 0L
    /** Moment of the latest [reset]; anchors the startup evaluation window. -1 until first use. */
    private var resetAtMs = -1L
    private var sampledBytes = 0L
    private var sampledPosition = 0L
    private var trialRate = 0L
    private var priorLimit = 0
    private var nextTrialMs = 0L

    /** Current per-connection throughput EMA in bytes/sec (0 before the first block). */
    val throughputEma: Double get() = emaBytesPerSec

    fun reset(nowMs: Long = System.currentTimeMillis()) {
        limit = initialLimit
        emaBytesPerSec = 0.0
        hasEma = false
        blocksSinceEval = 0
        samplesSinceEval = 0
        lastEvalMs = 0L
        resetAtMs = nowMs
        sampledBytes = 0L
        sampledPosition = 0L
        trialRate = 0L
        priorLimit = initialLimit
        nextTrialMs = nowMs
    }

    fun onDemandWindow(nowMs: Long, networkBytes: Long, bufferedMs: Long, busy: Boolean, deliveredBytes: Long): Int {
        val elapsed = nowMs - max(resetAtMs, lastEvalMs)
        if (elapsed < STARTUP_EVAL_EVERY_MS) return limit
        val bytes = networkBytes - sampledBytes
        val progressed = deliveredBytes > sampledPosition
        sampledPosition = deliveredBytes
        sampledBytes = networkBytes
        lastEvalMs = nowMs
        if (bufferedMs >= RangePlayback.FULL_BUFFER_MS) {
            limit = max(initialLimit, limit - 1)
            trialRate = 0L
            return limit
        }
        if (!busy) return limit
        val rate = bytes * 1000L / elapsed
        if (trialRate > 0L) {
            if (!progressed || rate * 100 < trialRate * (100 + MIN_GAIN_PERCENT)) {
                limit = priorLimit
                nextTrialMs = nowMs + RETRY_TRIAL_MS
            }
            trialRate = 0L
        }
        if (rate > 0 && progressed && nowMs >= nextTrialMs && bufferedMs < RangePlayback.LOW_BUFFER_MS && limit < ceiling) {
            priorLimit = limit
            trialRate = rate
            limit = min(ceiling, limit + min(2, limit / 2))
        }
        return limit
    }

    /** Records one completed block; returns the (possibly adjusted) limit. */
    fun onBlockComplete(bytes: Long, elapsedMs: Long, nowMs: Long): Int {
        if (bytes > 0L && elapsedMs > 0L) {
            val sample = bytes.toDouble() * 1000.0 / elapsedMs.toDouble()
            emaBytesPerSec = if (!hasEma) sample else emaBytesPerSec + EMA_ALPHA * (sample - emaBytesPerSec)
            hasEma = true
            samplesSinceEval++
        }
        blocksSinceEval++
        if (lastEvalMs == 0L) lastEvalMs = nowMs
        if (resetAtMs < 0L) resetAtMs = nowMs
        // D2: inside the startup window the time-based evaluation runs twice as often
        // (500 ms) so a starved open grows connections sooner; the 8-block trigger is
        // unchanged in and out of the window. The same window flag selects the
        // multiplicative step sizes in evaluate().
        val inStartupWindow = nowMs - resetAtMs < STARTUP_EVAL_WINDOW_MS
        val evalEveryMs = if (inStartupWindow) STARTUP_EVAL_EVERY_MS else EVAL_EVERY_MS
        if (blocksSinceEval >= EVAL_EVERY_BLOCKS || nowMs - lastEvalMs >= evalEveryMs) {
            blocksSinceEval = 0
            samplesSinceEval = 0
            lastEvalMs = nowMs
            evaluate(inStartupWindow)
        }
        return limit
    }

    /**
     * Time-driven evaluation from the data source's watchdog (batch H): inside
     * the startup window, once the existing 500 ms evaluation interval has
     * elapsed since the last evaluation (or since [reset] when none ran yet),
     * evaluate even if no block completed. With a fresh EMA sample this is the
     * ordinary [evaluate] judgement — never an extra grow on top of it. With no
     * new sample (the first large block is still in flight on a slow
     * connection, or completions have gone quiet) silence inside the window is
     * treated as starved and the limit grows multiplicatively on the same
     * 4→6→9→14→21→32→48 ladder, clamped to the ceiling, so connection count
     * ramps on time alone. Outside the window the watchdog changes nothing;
     * block completions own evaluation there. Returns the (possibly adjusted)
     * limit. One step per due tick: a late tick does not burst catch-up steps.
     */
    fun onWatchdogTick(nowMs: Long): Int {
        if (resetAtMs < 0L) {
            // Never reset (construction only; open() always resets first):
            // anchor the window here rather than growing on the first tick.
            resetAtMs = nowMs
            return limit
        }
        if (nowMs - resetAtMs >= STARTUP_EVAL_WINDOW_MS) return limit
        val anchorMs = if (lastEvalMs == 0L) resetAtMs else lastEvalMs
        if (nowMs - anchorMs < STARTUP_EVAL_EVERY_MS) return limit
        blocksSinceEval = 0
        lastEvalMs = nowMs
        if (samplesSinceEval > 0) {
            samplesSinceEval = 0
            evaluate(inStartupWindow = true)
        } else {
            limit = min(ceiling, limit + max(1, (limit + 1) / 2))
        }
        return limit
    }

    private fun evaluate(inStartupWindow: Boolean) {
        if (!hasEma) return
        limit = when {
            // Starved: startup grows by half the limit (ceil, so 4→6→9→14→21→32→48
            // reaches a declared 48 in six evaluations, well within the window),
            // clamped to the ceiling.
            emaBytesPerSec < LOW_BYTES_PER_SEC ->
                if (inStartupWindow) min(ceiling, limit + max(1, (limit + 1) / 2))
                else min(ceiling, limit + 1)
            // Plentiful: startup sheds a quarter of the limit, but batch H
            // floors the shed at initialLimit — the startup tier this open
            // deliberately started at (ceiling for unknown/high bitrate, 4 for
            // low) must not be chain-shed away inside its own window
            // (48→36→27→…→7); a limit that grew above initialLimit may shed
            // back down to it, never below. Outside the window the historic
            // -1 down to the normal floor of 2 applies (1 remains degrade-only).
            emaBytesPerSec > HIGH_BYTES_PER_SEC ->
                if (inStartupWindow) max(initialLimit, limit - max(1, limit / 4))
                else max(MIN_NORMAL_CONNECTIONS, limit - 1)
            else -> limit
        }
    }

    companion object {
        const val START_CONNECTIONS = 4
        const val MIN_NORMAL_CONNECTIONS = 2
        const val MIN_FAILURE_CONNECTIONS = 1
        const val MAX_CONNECTIONS = 96
        /** Historic ceiling for the undeclared default path (see [ceilingFor]). */
        const val UNDECLARED_CEILING = 8
        // ~2x the observed ~0.1 MB/s single-connection throttle: below this, add a connection.
        const val LOW_BYTES_PER_SEC = 192L * 1024
        // Above this, fewer connections already carry playback; shed one.
        const val HIGH_BYTES_PER_SEC = 768L * 1024
        const val EVAL_EVERY_BLOCKS = 8
        const val EVAL_EVERY_MS = 1_000L
        // D2 startup evaluation window. The data source cannot see the first-frame
        // event, so "8 s after open/reset" approximates the span that matters for
        // startup: everything before the first frame plus roughly the first 5 s
        // after it. Inside the window the time trigger halves to 500 ms.
        const val STARTUP_EVAL_WINDOW_MS = 8_000L
        const val STARTUP_EVAL_EVERY_MS = 500L
        private const val RETRY_TRIAL_MS = 3_000L
        private const val MIN_GAIN_PERCENT = 8L
        const val EMA_ALPHA = 0.25

        /**
         * Ceiling for a raw declared connection count: a declaration above 1 is
         * honoured as-is, clamped to [2, 96] (declared 48→48, 96→96, 10000→96,
         * 32→32, Quark's 16→16, a
         * small 2-3 stays 2-3). No declaration (<= 1) keeps the historic default
         * path: ParallelRangePolicy starts it at 4 connections and it may grow to
         * [UNDECLARED_CEILING] = 8 when links are slow. Pass the raw declaration,
         * not the policy's effective count — the effective 4 of the undeclared
         * path is indistinguishable from a declared 4 (ceiling 4) here, which is
         * why callers that only hold effective values pass an explicit ceiling
         * into ParallelRangeDataSource instead.
         */
        fun ceilingFor(declared: Int): Int =
            if (declared > 1) declared.coerceIn(MIN_NORMAL_CONNECTIONS, MAX_CONNECTIONS)
            else UNDECLARED_CEILING

        /**
         * OkHttp per-host capacity a range client must offer for [declared]
         * connections: exactly the adaptive ceiling ([ceilingFor]), not the
         * starting count — sizing the dispatcher/pool to the initial 4 would clamp
         * AdaptiveConnections at 4 even after it grows on a throttled CDN. Follows
         * the ceiling as declarations rise (48→48, 96→96, 32→32, 16→16, undeclared→8).
         */
        fun clientCapacityFor(declared: Int): Int = ceilingFor(declared)
    }
}
