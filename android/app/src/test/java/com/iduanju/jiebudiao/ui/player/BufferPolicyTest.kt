package com.iduanju.jiebudiao.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BufferPolicyTest {

    @Test
    fun coldStartThresholdIsTheSingle1500MsGate() {
        // The one and only cold-start threshold; no throughput hold on top.
        assertEquals(1_500, BufferPolicy.BUFFER_FOR_PLAYBACK_MS)
        assertEquals(30_000, BufferPolicy.MIN_BUFFER_MS)
        assertEquals(90_000, BufferPolicy.MAX_BUFFER_MS)
        assertEquals(6_000, BufferPolicy.BACK_BUFFER_MS)
        assertTrue(BufferPolicy.BUFFER_FOR_PLAYBACK_MS < BufferPolicy.MIN_BUFFER_MS)
        assertTrue(BufferPolicy.MIN_BUFFER_MS < BufferPolicy.MAX_BUFFER_MS)
    }

    @Test
    fun prebufferBytesConvertsEachTierAsMiB() {
        // UI labels the tiers MB; the implementation is MiB (mb shl 20), applied
        // as set for every tier including 256 (no silent low-memory capping).
        assertEquals(64 shl 20, BufferPolicy.prebufferBytes(64))
        assertEquals(100 shl 20, BufferPolicy.prebufferBytes(100))
        assertEquals(150 shl 20, BufferPolicy.prebufferBytes(150))
        assertEquals(256 shl 20, BufferPolicy.prebufferBytes(256))
    }

    @Test
    fun shouldResumeHonoursEachResumeTierBoundary() {
        for (resumeMs in listOf(500L, 1_000L, 2_500L, 5_000L)) {
            assertFalse("tier $resumeMs waits 1 ms below", BufferPolicy.shouldResume(resumeMs - 1, resumeMs))
            assertTrue("tier $resumeMs resumes exactly at the setting", BufferPolicy.shouldResume(resumeMs, resumeMs))
            assertTrue("tier $resumeMs resumes above the setting", BufferPolicy.shouldResume(resumeMs + 1, resumeMs))
            assertFalse("tier $resumeMs waits on an empty buffer", BufferPolicy.shouldResume(0L, resumeMs))
        }
    }

    @Test
    fun shouldResumeCapsTargetAtRemainingTail() {
        // 5 s setting (the top tier) over a 4 s tail: the buffer can never reach
        // 5 s, so the target caps at the tail and a fully buffered tail resumes.
        assertFalse(BufferPolicy.shouldResume(3_999L, 5_000L, remainingMs = 4_000L))
        assertTrue(BufferPolicy.shouldResume(4_000L, 5_000L, remainingMs = 4_000L))
        // A tail longer than the setting does not raise the target...
        assertFalse(BufferPolicy.shouldResume(2_499L, 2_500L, remainingMs = 60_000L))
        assertTrue(BufferPolicy.shouldResume(2_500L, 2_500L, remainingMs = 60_000L))
        // ...and an unknown remainder (null) leaves the setting uncapped.
        assertFalse(BufferPolicy.shouldResume(4_999L, 5_000L, remainingMs = null))
        assertTrue(BufferPolicy.shouldResume(5_000L, 5_000L, remainingMs = null))
        // A tail below the setting caps below it; nothing remaining waits for nothing.
        assertTrue(BufferPolicy.shouldResume(2_000L, 5_000L, remainingMs = 2_000L))
        assertTrue(BufferPolicy.shouldResume(0L, 5_000L, remainingMs = 0L))
        assertTrue(BufferPolicy.shouldResume(0L, 5_000L, remainingMs = -1L))
    }
}
