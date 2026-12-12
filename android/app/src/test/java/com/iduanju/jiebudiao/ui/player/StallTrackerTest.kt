package com.iduanju.jiebudiao.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StallTrackerTest {
    @Test
    fun noProgressWithinThresholdIsStalled() {
        val tracker = StallTracker(startMs = 10_000L)
        assertFalse(tracker.isStalled(10_000L))
        assertFalse(tracker.isStalled(12_499L))
        assertTrue("a full 2.5 s window without a single chunk is a stall", tracker.isStalled(12_500L))
        assertTrue(tracker.isStalled(20_000L))
    }

    @Test
    fun exactlyThresholdAfterLastProgressIsStalled() {
        val tracker = StallTracker(startMs = 0L)
        tracker.onProgress(bytes = 16_384L, nowMs = 1_000L)
        assertFalse("2499 ms after the last chunk is not yet a stall", tracker.isStalled(3_499L))
        assertTrue("exactly 2500 ms after the last chunk is a stall", tracker.isStalled(3_500L))
        assertEquals(2_500L, StallTracker.STALL_THRESHOLD_MS)
    }

    @Test
    fun slowButContinuousProgressNeverStalls() {
        val tracker = StallTracker(startMs = 0L)
        // One small chunk every 2 s for 20 s: far slower than playback needs, but the
        // connection is alive, so each chunk refreshes the window and no stall fires.
        var cumulative = 0L
        var now = 0L
        repeat(10) {
            now += 2_000L
            cumulative += 1_024L
            tracker.onProgress(cumulative, now)
            assertFalse("progress at ${now}ms must not read as stalled", tracker.isStalled(now + 2_499L))
        }
        assertEquals(cumulative, tracker.cumulativeBytes)
        assertEquals(now, tracker.lastProgressMs)
        // The window only closes once progress actually stops.
        assertTrue(tracker.isStalled(now + StallTracker.STALL_THRESHOLD_MS))
    }

    @Test
    fun resetRestartsTheWindowAndByteCount() {
        val tracker = StallTracker(startMs = 0L)
        tracker.onProgress(bytes = 50_000L, nowMs = 1_000L)
        assertTrue(tracker.isStalled(3_500L))
        tracker.reset(startMs = 3_500L)
        assertEquals(0L, tracker.cumulativeBytes)
        assertFalse(tracker.isStalled(5_999L))
        assertTrue(tracker.isStalled(6_000L))
    }
}
