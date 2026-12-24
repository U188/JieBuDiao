package com.iduanju.jiebudiao.core.plugin

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PluginSportsTest {
    @Test
    fun firstLeaguesCallBootstrapsRuntimeCapabilities() {
        val bundleFile = File("../plugins/com.iduanju.sports.kq88-1.0.7.idjplugin")
        val bundle = PluginBundle.parse(bundleFile.readText())
        val leaguesResponse = JSONObject()
            .put("capabilities", JSONArray().put("leagues").put("matches").put("match").put("play"))
            .put("leagues", JSONArray().put(JSONObject()
                .put("id", "league-1")
                .put("name", "League 1")
                .put("tabs", JSONArray().put("matches"))))
        val engine = SportsBootstrapEngine(leaguesResponse, bundle.manifest.capabilities.toSet())
        val host = PluginHost(bundle.manifest, Files.createTempDirectory("sports-bootstrap").toFile())
        val instance = PluginInstance(bundle, host) { engine }
        try {
            val provider = PluginSports(instance)

            assertEquals(listOf("league-1"), provider.leagues().map { it.id })
            assertEquals(setOf("leagues", "matches", "match", "play"), provider.effectiveCapabilities)
            assertTrue(engine.calledFunctions.contains("leagues"))
        } finally {
            instance.close()
        }
    }

    @Test
    fun firstMatchesCallBootstrapsRuntimeCapabilities() {
        val bundle = PluginBundle.parse(File("../plugins/com.iduanju.sports.kq88-1.0.7.idjplugin").readText())
        val leaguesResponse = JSONObject()
            .put("capabilities", JSONArray().put("leagues").put("matches"))
            .put("leagues", JSONArray().put(JSONObject()
                .put("id", "league-1")
                .put("name", "League 1")
                .put("tabs", JSONArray().put("matches"))))
        val engine = SportsBootstrapEngine(
            leaguesResponse,
            bundle.manifest.capabilities.toSet(),
            JSONObject().put("matches", JSONArray()),
        )
        val host = PluginHost(bundle.manifest, Files.createTempDirectory("sports-matches-bootstrap").toFile())
        val instance = PluginInstance(bundle, host) { engine }
        try {
            val provider = PluginSports(instance)

            assertTrue(provider.matches("league-1").isEmpty())
            assertEquals(listOf("leagues", "matches"), engine.calledFunctions)
            assertEquals(setOf("leagues", "matches"), provider.effectiveCapabilities)
        } finally {
            instance.close()
        }
    }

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

    private class SportsBootstrapEngine(
        private val leaguesResponse: JSONObject,
        private val exports: Set<String>,
        private val matchesResponse: JSONObject = JSONObject().put("matches", JSONArray()),
    ) : PluginEngine {
        private var state = ""
        private var result = ""
        val calledFunctions = mutableListOf<String>()

        override fun install(hostRaw: (String, String) -> String?) = Unit

        override fun eval(src: String, name: String): Any? = when (name) {
            "has.js" -> Regex("__idjHas\\(\"([^\"]+)\"\\)").find(src)?.groupValues?.get(1) in exports
            "call.js" -> {
                val function = Regex("__idjCall\\(\"([^\"]+)\"").find(src)?.groupValues?.get(1)
                    ?: error("Missing plugin function name")
                calledFunctions += function
                state = "ok"
                result = when (function) {
                    "leagues" -> leaguesResponse.toString()
                    "matches" -> matchesResponse.toString()
                    else -> "null"
                }
                null
            }
            "st.js" -> state
            "r.js" -> result
            else -> null
        }

        override fun close() = Unit
    }
}
