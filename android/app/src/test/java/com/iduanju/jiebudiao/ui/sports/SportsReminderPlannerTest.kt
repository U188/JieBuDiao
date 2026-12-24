package com.iduanju.jiebudiao.ui.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsReminderPlannerTest {
    private val key = SportsEntityKey("plugin-a", "match-1")

    private fun match(status: String = "scheduled", kickoffMs: Long = 2_000L) = SportsReminderMatch(
        key = key,
        kickoffMs = kickoffMs,
        status = status,
        matchId = "match-1",
        title = "Home vs Away",
    )

    @Test
    fun noExplicitOptInMeansNoReminderEvenWhenMatchIsFollowable() {
        assertTrue(SportsReminderPlanner.plan(listOf(match()), emptySet(), nowMs = 1_000L).isEmpty())
    }

    @Test
    fun explicitOptInPlansOnlyFutureScheduledMatches() {
        val planned = SportsReminderPlanner.plan(listOf(match()), setOf(key), nowMs = 1_000L)
        assertEquals(listOf("match-1"), planned.map { it.matchId })
        assertTrue(SportsReminderPlanner.plan(listOf(match("live")), setOf(key), 1_000L).isEmpty())
        assertTrue(SportsReminderPlanner.plan(listOf(match(kickoffMs = 1_000L)), setOf(key), 1_000L).isEmpty())
    }

    @Test
    fun cancelledOrFinishedSnapshotsCannotKeepAnAlarmCandidate() {
        val enabled = setOf(key)
        assertTrue(SportsReminderPlanner.plan(listOf(match("cancelled")), enabled, 1_000L).isEmpty())
        assertTrue(SportsReminderPlanner.plan(listOf(match("finished")), enabled, 1_000L).isEmpty())
    }
}
