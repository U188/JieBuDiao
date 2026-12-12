package com.iduanju.jiebudiao.ui.player

/**
 * Buffer tuning constants and the pure resume judge, converged in one place.
 *
 * Pure (no Android types) so the relations between the thresholds are unit-testable.
 * The same [androidx.media3.exoplayer.DefaultLoadControl] built from these values (plus
 * the user's [PlaybackSettings]) serves main playback, the preload manager and novel
 * video alike: all three go through [PlayerFactory.loadControl].
 *
 * Threshold model (user-set, no adaptive add-ons): cold start waits for
 * [BUFFER_FOR_PLAYBACK_MS] of media — the one and only cold-start gate. After the
 * first start, every resume (seek recovery and rebuffer alike) waits for the user's
 * resume setting, judged by [shouldResume] via [AdaptiveLoadControl]. Throughput
 * evidence no longer participates in any threshold; the probe still feeds the logs.
 */
internal object BufferPolicy {
    /**
     * Media needed before the first frame: 1.5 s, the sole cold-start threshold.
     * No throughput-based hold is layered on top of it.
     */
    const val BUFFER_FOR_PLAYBACK_MS = 1_500

    /** Below this much buffered media the loader keeps loading. */
    const val MIN_BUFFER_MS = 30_000

    /** Loading stops once this much media is buffered, however many bytes that is. */
    const val MAX_BUFFER_MS = 90_000

    /**
     * Back buffer kept behind the playhead (6 s): makes short seeks back and
     * brief network dips cheap without holding a second full buffer. Only built
     * on devices whose memory class reaches [MEMORY_CLASS_HIGH_MB].
     */
    const val BACK_BUFFER_MS = 6_000

    /** Memory-class threshold (app memory class in MiB) for keeping a back buffer. */
    const val MEMORY_CLASS_HIGH_MB = 384

    /**
     * Prebuffer byte ceiling for a user setting of [mb]: the UI labels the tiers
     * MB, the implementation is MiB ([mb] shl 20). This is a per-player target
     * handed to DefaultLoadControl, whose allocator pool is shared (main player
     * and preload manager), so the ceiling is a shared-pool total calibre, not a
     * precise per-stream "bytes ahead" figure. The largest tier (256) is applied
     * as set even on low-memory devices — no silent capping; the OOM risk on a
     * 256 MB-class device is the user's explicit choice.
     */
    fun prebufferBytes(mb: Int): Int = mb shl 20

    /**
     * Post-start resume judge, pure: playback may resume once [bufferedMs] of
     * playout media reaches the user's [resumeMs] setting, capped at
     * [remainingMs] when the caller can prove this is the tail (null = unknown,
     * or more media follows) — near the end the buffer can never grow past the
     * remaining media, so an uncapped setting over a shorter tail would hold the
     * resume forever. A negative remainder clamps to 0 (nothing left to wait for).
     */
    fun shouldResume(bufferedMs: Long, resumeMs: Long, remainingMs: Long? = null): Boolean {
        val targetMs = minOf(
            resumeMs.coerceAtLeast(0L),
            remainingMs?.coerceAtLeast(0L) ?: Long.MAX_VALUE,
        )
        return bufferedMs >= targetMs
    }
}
