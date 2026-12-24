package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsMatchDetail
import com.iduanju.jiebudiao.core.plugin.SportsLine
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsCacheTest {
    private var now = 1_000_000L

    private fun cache() = SportsCache(nowMs = { now })

    private fun match(status: String) = SportsMatch(
        id = "m-1",
        leagueId = "l-1",
        title = "Home vs Away",
        status = status,
        kickoffMs = now,
        home = "Home",
        away = "Away",
        lines = listOf(SportsLine("line-1", "Line", "live")),
    )

    @Test
    fun cacheKeySeparatesPluginAndArguments() {
        val first = SportsCacheKey.of(SportsCacheKind.MATCHES, "plugin-a", "leagueId" to "same")
        val secondPlugin = SportsCacheKey.of(SportsCacheKind.MATCHES, "plugin-b", "leagueId" to "same")
        val secondLeague = SportsCacheKey.of(SportsCacheKind.MATCHES, "plugin-a", "leagueId" to "other")

        assertTrue(first.canonical != secondPlugin.canonical)
        assertTrue(first.canonical != secondLeague.canonical)
    }

    @Test
    fun idleMatchesExpireAfterFiveMinutes() {
        val cache = cache()
        val key = SportsCacheKey.of(SportsCacheKind.MATCHES, "plugin-a", "leagueId" to null)
        assertTrue(cache.put(key, listOf(match("scheduled"))))
        assertNotNull(cache.read<List<SportsMatch>>(key))

        now += SportsCache.MATCHES_TTL_MS + 1
        assertTrue(cache.read<List<SportsMatch>>(key)!!.stale)
    }

    @Test
    fun liveMatchesAndLiveDetailsUseShortLivedCache() {
        val cache = cache()
        val matchesKey = SportsCacheKey.of(SportsCacheKind.MATCHES, "plugin-a")
        val detailKey = SportsCacheKey.of(SportsCacheKind.MATCH_DETAIL, "plugin-a", "matchId" to "m-1")
        val detail = SportsMatchDetail(match("live"), null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

        assertTrue(cache.put(matchesKey, listOf(match("live"))))
        assertNotNull(cache.read<List<SportsMatch>>(matchesKey))
        now += SportsCache.LIVE_MATCHES_TTL_MS + 1
        assertTrue(cache.read<List<SportsMatch>>(matchesKey)!!.stale)

        now -= SportsCache.LIVE_MATCHES_TTL_MS
        assertTrue(cache.put(detailKey, detail))
        assertNotNull(cache.read<SportsMatchDetail>(detailKey))
    }

    @Test
    fun finishedDetailsAreCached() {
        val cache = cache()
        val key = SportsCacheKey.of(SportsCacheKind.MATCH_DETAIL, "plugin-a", "matchId" to "m-1")
        val detail = SportsMatchDetail(match("finished"), null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

        assertTrue(cache.put(key, detail))
        assertNotNull(cache.read<SportsMatchDetail>(key))
        now += SportsCache.FINISHED_MATCH_TTL_MS + 1
        assertTrue(cache.read<SportsMatchDetail>(key)!!.stale)
    }
}
