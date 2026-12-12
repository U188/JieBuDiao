package com.iduanju.jiebudiao.ui.player

/**
 * Pure stall detector for one in-flight range fetch (D1 foundation).
 *
 * The fetch thread reports cumulative bytes as chunks land; a watcher thread asks
 * [isStalled] with its own clock reading. Time is injected on every call (no internal
 * clock), so the boundary behaviour is unit-testable without sleeping.
 *
 * A slow-but-progressing connection keeps refreshing [lastProgressMs] on every chunk,
 * so it is never judged stalled — only a full [STALL_THRESHOLD_MS] window with zero
 * new bytes counts as a stall. The remedy for a stall lives outside this class:
 * cancelling the OkHttp Call (a socket read cannot be interrupted any other way),
 * then refetching the whole block under a fresh tracker.
 *
 * One tracker tracks one fetch attempt: a refetch starts a new tracker (or [reset]s
 * this one) so its cumulative count restarts from zero.
 */
internal class StallTracker(startMs: Long) {

    /** Cumulative bytes reported by the latest [onProgress] call. */
    @Volatile
    var cumulativeBytes: Long = 0L
        private set

    /** Clock reading of the latest progress (or of construction / [reset]). */
    @Volatile
    var lastProgressMs: Long = startMs
        private set

    /** Records chunk progress: [bytes] is the fetch's cumulative byte count so far. */
    fun onProgress(bytes: Long, nowMs: Long) {
        cumulativeBytes = bytes
        lastProgressMs = nowMs
    }

    /** True once a full [STALL_THRESHOLD_MS] window has passed with no progress. */
    fun isStalled(nowMs: Long): Boolean = nowMs - lastProgressMs >= STALL_THRESHOLD_MS

    /** Restarts tracking for a new fetch attempt at [startMs]. */
    fun reset(startMs: Long) {
        cumulativeBytes = 0L
        lastProgressMs = startMs
    }

    companion object {
        /** No-progress window after which a fetch is judged stalled: 2.5 s. */
        const val STALL_THRESHOLD_MS = 2_500L
    }
}
