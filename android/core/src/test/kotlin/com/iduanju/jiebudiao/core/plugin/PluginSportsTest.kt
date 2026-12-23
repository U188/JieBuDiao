package com.iduanju.jiebudiao.core.plugin

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class PluginSportsTest {
    @Test
    fun effectiveCapabilitiesRequiresManifestRuntimeAndExport() {
        assertEquals(
            setOf("matches"),
            SportsContract.effectiveCapabilities(
                declared = setOf("leagues", "matches", "play"),
                runtime = setOf("leagues", "matches", "standings"),
                exports = setOf("matches", "play"),
            ),
        )
    }

    @Test
    fun matchesScopeDefaultsToLeagueAndRejectsUnknownValues() {
        assertEquals("league", SportsContract.matchesScope(null))
        assertEquals("all", SportsContract.matchesScope("all"))
        assertEquals("league", SportsContract.matchesScope("unknown"))
    }

    @Test
    fun linesWithoutStableIdNameOrKindAreDropped() {
        val lines = SportsContract.lines(
            JSONArray()
                .put(JSONObject().put("id", "live").put("name", "HD").put("kind", "live"))
                .put(JSONObject().put("name", "Missing ID").put("kind", "live"))
                .put(JSONObject().put("id", "movie").put("name", "Missing kind")),
        )
        assertEquals(listOf(SportsLine("live", "HD", "live")), lines)
    }

    @Test
    fun matchResponseUsesTopLevelLines() {
        val response = JSONObject()
            .put("match", JSONObject().put("id", "match-1"))
            .put("lines", JSONArray().put(JSONObject().put("id", "live").put("name", "HD").put("kind", "live")))
        val row = SportsContract.matchRow(response)
        assertEquals(listOf(SportsLine("live", "HD", "live")), SportsContract.lines(row?.optJSONArray("lines")))
    }

    @Test
    fun malformedTopLevelLinesAreRejected() {
        try {
            SportsContract.matchRow(JSONObject().put("match", JSONObject().put("id", "match-1")).put("lines", "bad"))
            throw AssertionError("Expected malformed lines to be rejected")
        } catch (e: PluginException) {
            assertEquals("E_PARSE", e.code)
        }
    }
}
