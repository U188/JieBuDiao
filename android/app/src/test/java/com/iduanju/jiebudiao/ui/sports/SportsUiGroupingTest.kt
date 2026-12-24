package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.core.plugin.SportsColumn
import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsStandingGroup
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsUiGroupingTest {
    @Test
    fun dateGroupLabelsUseCalendarDayDirectionAcrossDst() {
        val originalTimeZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            val today = Calendar.getInstance().apply {
                clear()
                set(2026, Calendar.MARCH, 8, 12, 0, 0)
            }
            val todayStart = sportsDayStartMs(today.timeInMillis)
            val yesterday = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
            val tomorrow = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }

            assertEquals(Calendar.MARCH, yesterday.get(Calendar.MONTH))
            assertEquals(7, yesterday.get(Calendar.DAY_OF_MONTH))
            assertEquals(Calendar.MARCH, tomorrow.get(Calendar.MONTH))
            assertEquals(9, tomorrow.get(Calendar.DAY_OF_MONTH))
            assertEquals(1, today.get(Calendar.DAY_OF_YEAR) - yesterday.get(Calendar.DAY_OF_YEAR))
            assertEquals(1, tomorrow.get(Calendar.DAY_OF_YEAR) - today.get(Calendar.DAY_OF_YEAR))
            assertEquals(23 * 60 * 60 * 1000L, today.timeInMillis - yesterday.timeInMillis)

            assertTrue(sportsDateGroupLabel(todayStart, today.timeInMillis).startsWith("今天 · "))
            assertTrue(sportsDateGroupLabel(sportsDayStartMs(tomorrow.timeInMillis), today.timeInMillis).startsWith("明天 · "))
            assertTrue(sportsDateGroupLabel(sportsDayStartMs(yesterday.timeInMillis), today.timeInMillis).startsWith("昨天 · "))
        } finally {
            TimeZone.setDefault(originalTimeZone)
        }
    }

    @Test
    fun pagerPreservesStableKeyAfterReorderOrRemovalAndClampsFallback() {
        assertEquals(2, sportsPreservedFocusPage("b", listOf("c", "a", "b"), 0))
        assertEquals(1, sportsPreservedFocusPage("b", listOf("c", "a"), 1))
        assertEquals(1, sportsPreservedFocusPage(null, listOf("c", "a"), 20))
        assertNull(sportsPreservedFocusPage("b", emptyList(), 0))
    }

    @Test
    fun homeLeagueDefaultsToSmallestSortAndRetainsReturnOrderForTiesOrMissingSort() {
        fun source(id: String, leagues: List<SportsLeague>) = SportsHomeSource(
            pluginId = id,
            pluginName = id,
            leagues = SportsSection(data = leagues),
            matches = SportsSection(),
        )
        val home = SportsHomeState(sources = listOf(
            source("first", listOf(
                SportsLeague("later", "较后", emptyList(), sort = 20),
                SportsLeague("tie-a", "同序 A", emptyList(), sort = 2),
                SportsLeague("tie-b", "同序 B", emptyList(), sort = 2),
                SportsLeague("missing", "缺省", emptyList()),
            )),
            source("second", listOf(SportsLeague("early", "最小序", emptyList(), sort = -1))),
        ))
        assertEquals("early", sportsHomeLeagues(home).first().key.leagueId)

        val unsorted = SportsHomeState(sources = listOf(source("ordered", listOf(
            SportsLeague("first", "首项", emptyList()), SportsLeague("second", "次项", emptyList()),
        ))))
        assertEquals("first", sportsHomeLeagues(unsorted).first().key.leagueId)
        assertEquals(listOf("tie-a", "tie-b"), sportsHomeLeagues(home).filter { it.key.pluginId == "first" }.map { it.key.leagueId }.take(2))
    }

    @Test
    fun nbaConferencesRequireExplicitEastAndWestGroupLabels() {
        val columns = listOf(SportsColumn("points", "胜场", width = "narrow"))
        val east = SportsStandingGroup("东部", columns, emptyList())
        val west = SportsStandingGroup("西部", columns, emptyList())
        val nba = SportsLeague("nba", "NBA", listOf("standings"))
        assertEquals(east to west, sportsNbaConferencePair(nba, listOf(east, west)))
        assertNull(sportsNbaConferencePair(nba, listOf(east, SportsStandingGroup("总排名", columns, emptyList()))))
        assertNull(sportsNbaConferencePair(SportsLeague("football", "联盟", listOf("standings")), listOf(east, west)))
    }

    @Test
    fun selectedScheduleDayIncludesOnlyThatLocalDayAndNeverUnknownEpoch() {
        val originalTimeZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
            val dayStart = Calendar.getInstance().apply { clear(); set(2026, Calendar.MARCH, 8, 0, 0, 0) }.timeInMillis
            val items = listOf(
                SportsMatchItem("p", "P", SportsMatch("today", "l", "比赛", "scheduled", dayStart + 4 * 60 * 60 * 1000L, "A", "B", emptyList())),
                SportsMatchItem("p", "P", SportsMatch("tomorrow", "l", "比赛", "scheduled", dayStart + 23 * 60 * 60 * 1000L, "A", "B", emptyList())),
                SportsMatchItem("p", "P", SportsMatch("unknown", "l", "比赛", "scheduled", 0L, "A", "B", emptyList())),
            )
            assertEquals(listOf("today"), sportsMatchesForSelectedDay(items, dayStart).map { it.match.id })
            assertEquals(listOf("tomorrow"), sportsMatchesForSelectedDay(items, dayStart + 23 * 60 * 60 * 1000L).map { it.match.id })
            assertEquals("3月8日", sportsDateTabLabel(dayStart))
        } finally { TimeZone.setDefault(originalTimeZone) }
    }
}
