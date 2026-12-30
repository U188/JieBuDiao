package com.iduanju.jiebudiao.ui.player

/**
 * Sustained (windowed) throughput measurement (E1), pure logic.
 *
 * Two throughput calibres coexist and must not be conflated:
 * - [AdaptiveConnections]' EMA is a *per-connection instantaneous* rate; it only
 *   drives the connection-count adaptation.
 * - This meter is the *real delivered* rate over a trailing window, fed by
 *   streamed network bytes (not block completions, so it keeps moving while a
 *   block is still in flight on a collapsing link); it drives the throughput
 *   probe, the startup gate evidence and the dlKbps startup-log field.
 *
 * The denominator is the fixed window (or the elapsed age while the window is
 * still filling), never the span between the oldest and newest sample: with an
 * oldest-sample span, an idle gap followed by one burst would divide the burst
 * by a near-zero span and replay the burst as if it were sustained, exactly
 * the misjudgement this meter exists to prevent.
 */
internal data class SustainedSnapshot(
    val bps: Long,
    val sampleSufficient: Boolean,
    val windowBytes: Long,
)

internal class SustainedThroughputMeter {
    private var startMs: Long = 0L
    @Volatile var networkBytes: Long = 0L
        private set
    /** (tsMs, bytes) samples in arrival order; same-millisecond samples merge into one entry. */
    private val samples = ArrayDeque<Pair<Long, Long>>()
    private var windowBytes: Long = 0L

    @Synchronized
    fun reset(nowMs: Long) {
        startMs = nowMs
        networkBytes = 0L
        samples.clear()
        windowBytes = 0L
    }

    /** Records [bytes] freshly arrived from the network; safe to call from every worker thread. */
    @Synchronized
    fun recordNetworkBytes(bytes: Long, nowMs: Long) {
        if (bytes <= 0L) return
        val last = samples.lastOrNull()
        if (last != null && last.first == nowMs) {
            samples.removeLast()
            samples.addLast(nowMs to (last.second + bytes))
        } else {
            samples.addLast(nowMs to bytes)
        }
        windowBytes += bytes
        networkBytes += bytes
    }

    @Synchronized
    fun snapshot(nowMs: Long): SustainedSnapshot {
        // Window expiry is the eviction path: samples at or before the window
        // edge no longer describe the delivered rate and are dropped here.
        val cutoff = nowMs - WINDOW_MS
        while (true) {
            val head = samples.firstOrNull() ?: break
            if (head.first > cutoff) break
            samples.removeFirst()
            windowBytes -= head.second
        }
        val ageMs = (nowMs - startMs).coerceAtLeast(0L)
        // While the window is still filling, scale by the elapsed age; once
        // full, by the fixed window. A zero denominator yields 0 bps.
        val denominator = minOf(ageMs, WINDOW_MS)
        val bps = if (denominator == 0L) 0L else windowBytes * 8_000L / denominator
        return SustainedSnapshot(
            bps = bps,
            sampleSufficient = ageMs >= MIN_SAMPLE_MS && windowBytes > 0L,
            windowBytes = windowBytes,
        )
    }

    companion object {
        const val WINDOW_MS = 2_000L
        const val MIN_SAMPLE_MS = 500L
    }
}
