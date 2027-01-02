@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.iduanju.jiebudiao.ui.player

import androidx.media3.common.C
import androidx.media3.common.Player
import com.iduanju.jiebudiao.core.hongguo.HGStream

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
        allowTriedIdentity: Boolean = false,
        allowFreshUrlForSameId: Boolean = false,
    ): HGStream? {
        fun isUntried(candidate: HGStream) = RecoveryIdentity(epVid, lineIndex, candidate.streamId, candidate.url) !in tried
        val eligible = streams.filter(::isUntried)
        val requestedIdentity = RecoveryIdentity(epVid, lineIndex, forced.streamId, forced.url)
        val exact = streams.firstOrNull { RecoveryIdentity(epVid, lineIndex, it.streamId, it.url) == requestedIdentity }
        return exact?.takeIf { allowTriedIdentity || isUntried(it) }
            ?: eligible.firstOrNull {
                allowFreshUrlForSameId && it.streamId == forced.streamId &&
                    it.quality == forced.quality && it.url != forced.url
            }
            // A reused stream ID is not enough to recover a failed/preview URL. Keep it out
            // of the legacy quality fallback unless the complete identity matched above.
            ?: forced.quality?.let { quality ->
                eligible.filter { it.streamId != forced.streamId && it.quality == quality }.singleOrNull()
            }
    }
}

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
