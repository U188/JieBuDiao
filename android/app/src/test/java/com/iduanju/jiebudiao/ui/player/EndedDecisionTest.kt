package com.iduanju.jiebudiao.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndedDecisionTest {

    @Test
    fun previewWithCompleteUntriedSwitchesToComplete() {
        assertEquals(
            EndedDecision.Action.SwitchToComplete,
            EndedDecision.decide(preview = true, hasCompleteUntried = true, autoNext = true, hasNext = true),
        )
        assertEquals(
            EndedDecision.Action.SwitchToComplete,
            EndedDecision.decide(preview = true, hasCompleteUntried = true, autoNext = false, hasNext = false),
        )
    }

    @Test
    fun previewWithoutCompleteStopsInPlace() {
        // Never advances and never finishes the series, whatever autoNext / hasNext say.
        assertEquals(
            EndedDecision.Action.StopAtPreview,
            EndedDecision.decide(preview = true, hasCompleteUntried = false, autoNext = true, hasNext = true),
        )
        assertEquals(
            EndedDecision.Action.StopAtPreview,
            EndedDecision.decide(preview = true, hasCompleteUntried = false, autoNext = true, hasNext = false),
        )
        assertEquals(
            EndedDecision.Action.StopAtPreview,
            EndedDecision.decide(preview = true, hasCompleteUntried = false, autoNext = false, hasNext = true),
        )
    }

    @Test
    fun completeStreamKeepsTheOldEndedBehaviour() {
        assertEquals(
            EndedDecision.Action.Next,
            EndedDecision.decide(preview = false, hasCompleteUntried = false, autoNext = true, hasNext = true),
        )
        assertEquals(
            EndedDecision.Action.Stay,
            EndedDecision.decide(preview = false, hasCompleteUntried = true, autoNext = false, hasNext = true),
        )
        assertEquals(
            EndedDecision.Action.Final,
            EndedDecision.decide(preview = false, hasCompleteUntried = false, autoNext = true, hasNext = false),
        )
    }

    @Test
    fun startupLineCarriesPvOnlyForPreviews() {
        val t = StartupLog.Trace(StartupLog.epHash("plugin:com.iduanju.quarkhub:sid:eid"), "com.iduanju.quarkhub", 1L, 1_000L)
        assertFalse(StartupLog.formatStartup(t).contains("pv=1"))
        t.preview = true
        t.cache = "preload"
        val line = StartupLog.formatStartup(t)
        assertTrue(line.contains("pv=1"))
        assertTrue(line.contains("cache=preload"))
    }
}
