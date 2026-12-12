package com.iduanju.jiebudiao.ui.player

import androidx.media3.common.C
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerBufferingTest {
    @Test
    fun warmAndSeekUseTheSameAbsoluteRangePartition() {
        val total = 200L * 1024 * 1024
        val warm = SharedRangeBlockCache.rangeAt(0L, 512 * 1024, total - 1)!!
        assertEquals(0L, warm.start)
        assertEquals(64L * 1024 - 1, warm.end)

        val seekInsideChunk = 63_000L
        val sought = SharedRangeBlockCache.rangeAt(seekInsideChunk, 512 * 1024, total - 1)!!
        assertEquals(warm, sought)

        val medium = SharedRangeBlockCache.rangeAt(16L * 1024 * 1024, 512 * 1024, total - 1)!!
        assertEquals(16L * 1024 * 1024, medium.start)
        assertEquals(128L * 1024, medium.end - medium.start + 1)

        val large = SharedRangeBlockCache.rangeAt(64L * 1024 * 1024, 512 * 1024, total - 1)!!
        assertEquals(64L * 1024 * 1024, large.start)
        assertEquals(512L * 1024, large.end - large.start + 1)
        assertNotNull(SharedRangeBlockCache.rangeAt(total - 32, 512 * 1024, total - 1))
    }

    @Test
    fun sequentialPartitionHasNoDuplicateOrGapAtChunkSizeTransitions() {
        val total = 128L * 1024 * 1024
        var position = 0L
        var previousEnd = -1L
        repeat(3_000) {
            val block = SharedRangeBlockCache.rangeAt(position, 512 * 1024, total - 1)!!
            assertEquals("partition must be contiguous", previousEnd + 1, block.start)
            assertEquals("next position must advance", position, block.start)
            assert(block.end >= block.start)
            previousEnd = block.end
            position = block.end + 1
            if (position >= total) return
        }
        throw AssertionError("partition did not cover resource; stopped at $position")
    }

    @Test
    fun interruptedSpellEndsExactlyOnce() {
        val gate = RebufferInterruptGate()
        // No spell open: an interrupt (load / release / fail) ends nothing.
        assertFalse(gate.tryInterrupt(7L))

        gate.onStart(7L)
        // The first interrupt — say the stall watchdog — ends the spell with its reading…
        assertTrue(gate.tryInterrupt(7L))
        // …and the load it triggers, a failover, and the release after it must not end it again.
        assertFalse(gate.tryInterrupt(7L))
        assertFalse(gate.tryInterrupt(7L))

        // The next attempt's spell is a new spell: it can be interrupted in its turn.
        gate.onStart(8L)
        assertTrue(gate.tryInterrupt(8L))
        assertFalse(gate.tryInterrupt(8L))
    }

    @Test
    fun normallyEndedSpellCannotBeInterruptedAndStaleGenerationIsIgnored() {
        val gate = RebufferInterruptGate()
        gate.onStart(7L)
        // BUFFERING → READY ended it normally (end=normal): a later load must not relabel it.
        gate.onNormalEnd(7L)
        assertFalse(gate.tryInterrupt(7L))

        gate.onStart(8L)
        // A stale generation neither ends the live spell nor consumes it.
        gate.onNormalEnd(7L)
        assertFalse(gate.tryInterrupt(7L))
        assertTrue(gate.tryInterrupt(8L))
    }

    @Test
    fun frameShownDuringBufferingDoesNotSwallowReadyEdge() {
        val gate = RebufferInterruptGate()
        // Seek lands in BUFFERING: the spell opens (first frame already shown, media ready).
        assertEquals(
            RebufferInterruptGate.Edge.Start,
            gate.onPlaybackState(Player.STATE_BUFFERING, 7L, eligible = true),
        )
        // A repeated BUFFERING is not a second spell start.
        assertEquals(
            RebufferInterruptGate.Edge.None,
            gate.onPlaybackState(Player.STATE_BUFFERING, 7L, eligible = true),
        )
        // The seek's target frame renders while still BUFFERING: frameShown now derives the
        // UI flag from the real state, so the waiting indicator stays up…
        var shadowBuffering = RebufferInterruptGate.bufferingAfterFrameShown(Player.STATE_BUFFERING)
        assertTrue(shadowBuffering)
        assertFalse(RebufferInterruptGate.bufferingAfterFrameShown(Player.STATE_READY))
        // …and even if some other path clears the shadow flag outright (the batch K race),
        // the spell account does not read it: READY still closes the spell, exactly once.
        shadowBuffering = false
        assertFalse(shadowBuffering)
        assertEquals(
            RebufferInterruptGate.Edge.NormalEnd,
            gate.onPlaybackState(Player.STATE_READY, 7L, eligible = true),
        )
        assertFalse(gate.tryInterrupt(7L))
    }

    @Test
    fun spellReopensAfterNormalEndAndClosesAgain() {
        val gate = RebufferInterruptGate()
        assertEquals(
            RebufferInterruptGate.Edge.Start,
            gate.onPlaybackState(Player.STATE_BUFFERING, 7L, eligible = true),
        )
        assertEquals(
            RebufferInterruptGate.Edge.NormalEnd,
            gate.onPlaybackState(Player.STATE_READY, 7L, eligible = true),
        )
        // The next BUFFERING is a fresh spell: the session calls onRebufferStart again, and
        // because the previous spell was properly finished it is not merged into that spell's
        // attribution (StartupLog keeps the first trigger only while a spell is still open).
        assertEquals(
            RebufferInterruptGate.Edge.Start,
            gate.onPlaybackState(Player.STATE_BUFFERING, 7L, eligible = true),
        )
        assertEquals(
            RebufferInterruptGate.Edge.NormalEnd,
            gate.onPlaybackState(Player.STATE_READY, 7L, eligible = true),
        )
        assertFalse(gate.tryInterrupt(7L))
    }

    @Test
    fun repeatedReadyDoesNotEndSpellTwice() {
        val gate = RebufferInterruptGate()
        // READY with no spell open ends nothing (e.g. startup buffering before the first frame).
        assertEquals(
            RebufferInterruptGate.Edge.None,
            gate.onPlaybackState(Player.STATE_READY, 7L, eligible = true),
        )
        assertEquals(
            RebufferInterruptGate.Edge.Start,
            gate.onPlaybackState(Player.STATE_BUFFERING, 7L, eligible = true),
        )
        assertEquals(
            RebufferInterruptGate.Edge.NormalEnd,
            gate.onPlaybackState(Player.STATE_READY, 7L, eligible = true),
        )
        // Repeated READY (and any other non-BUFFERING state) must not close the spell again.
        assertEquals(
            RebufferInterruptGate.Edge.None,
            gate.onPlaybackState(Player.STATE_READY, 7L, eligible = true),
        )
        assertEquals(
            RebufferInterruptGate.Edge.None,
            gate.onPlaybackState(Player.STATE_ENDED, 7L, eligible = true),
        )
        assertFalse(gate.tryInterrupt(7L))
    }

    @Test
    fun bufSecIsBufferedAheadInSecondsOrNullWhenUnknown() {
        assertEquals(12.5, RebufferInterruptGate.bufSec(42_500L, 30_000L)!!, 0.0)
        assertEquals(0.0, RebufferInterruptGate.bufSec(30_000L, 30_000L)!!, 0.0)
        // Buffered behind the playhead (a seek just landed) reads as 0, never negative.
        assertEquals(0.0, RebufferInterruptGate.bufSec(28_000L, 30_000L)!!, 0.0)
        // No buffered position reported: honest null ("-"), never a guess.
        assertNull(RebufferInterruptGate.bufSec(C.TIME_UNSET, 30_000L))
    }

    @Test
    fun bufferingRangeIsClampedAndSeekStartsAtItsOwnPosition() {
        assertEquals(28_000L, PlaybackClock.clampBufferedStart(28_000, 45_000))
        // During a seek, the new read-ahead starts at the target, not at the old playhead.
        assertEquals(70_000L, PlaybackClock.clampBufferedStart(70_000, 90_000))
        assertEquals(100_000L, SharedRangeBlockCache.forwardBufferedStart(120_000, 150_000, 100_000))
    }
}
