package com.iduanju.jiebudiao.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsGlobalSearchTest {
    @Test
    fun currentVideoOnlyCallbackIsExplicitlyEvaluationOnly() {
        val assessment = SportsGlobalSearch.assess(canOpenSportsRoute = false)

        assertEquals(SportsGlobalSearchMode.EVALUATION_ONLY, assessment.mode)
        assertTrue(assessment.requiresSportsRouteHandler)
        assertEquals(
            setOf(SportsSearchEntityKind.LEAGUE, SportsSearchEntityKind.MATCH, SportsSearchEntityKind.TEAM),
            assessment.entityKinds,
        )
    }

    @Test
    fun routeAwareHostCanEnableSportsSearch() {
        val assessment = SportsGlobalSearch.assess(canOpenSportsRoute = true)

        assertEquals(SportsGlobalSearchMode.READY, assessment.mode)
        assertFalse(assessment.requiresSportsRouteHandler)
    }

    @Test
    fun stableIdsAreScopedByPluginAndEntityKind() {
        val first = SportsGlobalSearch.stableId("plugin-a", SportsSearchEntityKind.MATCH, "same-id")
        val secondPlugin = SportsGlobalSearch.stableId("plugin-b", SportsSearchEntityKind.MATCH, "same-id")
        val secondKind = SportsGlobalSearch.stableId("plugin-a", SportsSearchEntityKind.TEAM, "same-id")

        assertEquals("plugin-a:match:same-id", first)
        assertTrue(first != secondPlugin)
        assertTrue(first != secondKind)
    }

    @Test
    fun queryMatcherUsesNameAndStableProviderId() {
        assertTrue(SportsGlobalSearch.matchesQuery("prem", "Premier League", "league-1"))
        assertTrue(SportsGlobalSearch.matchesQuery("league-1", "Premier League", "league-1"))
        assertFalse(SportsGlobalSearch.matchesQuery("bund", "Premier League", "league-1"))
    }
}
