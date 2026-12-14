package com.iduanju.jiebudiao.novel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelVideoPlaybackGateTest {
    @Test
    fun closedGatePausesVideoWithoutChangingTransportIntent() {
        val gate = NovelVideoPlaybackGate().apply { transport(true) }
        gate.setAllowed(false, playWhenReady = true, mediaAvailable = true, resolving = false)
        assertFalse(gate.allowed)
        assertTrue(gate.wantsPlay)
        gate.transport(false) // User pauses while the gate is closed.
        gate.setAllowed(true, playWhenReady = false, mediaAvailable = true, resolving = false)
        assertFalse(gate.shouldPlay(mediaAvailable = true, resolving = false))
    }

    @Test
    fun reopeningWhileChapterIsResolvingDoesNotResumeOldMedia() {
        val gate = NovelVideoPlaybackGate().apply { start() }
        gate.setAllowed(false, playWhenReady = false, mediaAvailable = false, resolving = true)
        gate.setAllowed(true, playWhenReady = false, mediaAvailable = false, resolving = true)
        assertFalse(gate.shouldPlay(mediaAvailable = false, resolving = true))
        assertFalse(gate.shouldPlay(mediaAvailable = true, resolving = true))
        assertEquals(true, gate.wantsPlay)
    }
}
