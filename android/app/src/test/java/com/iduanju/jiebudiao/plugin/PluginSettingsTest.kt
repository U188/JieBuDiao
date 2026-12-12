package com.iduanju.jiebudiao.plugin

import android.content.SharedPreferences
import com.iduanju.jiebudiao.core.plugin.PluginManifest
import com.iduanju.jiebudiao.data.AppBackup
import com.iduanju.jiebudiao.data.shouldBackupPrefKey
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy
import java.nio.file.Files

/**
 * Covers [PluginSettingsStore] persistence, the [PluginSettingsStore.hostFor] secret wiring,
 * [invalidateLive], and the device-local backup exclusion of `plugin_settings.` keys.
 *
 * `PluginStore.video()`-level live invalidation (a settings save closing the running plugin
 * instance end to end) is not JVM-testable: constructing PluginStore needs Handler/Looper and
 * eagerly initializes QuickJS. That path is covered by on-device verification instead; here
 * [invalidateLive] is exercised directly against a fake live map.
 */
class PluginSettingsTest {

    private val pluginId = "com.example.test.video"

    // Same manifest shape as core PluginHostTest: one secret (token) + one select (lang, default zh).
    private val manifestJSON = """{"schema":1,"id":"com.example.test.video","name":"Test","version":"1.0.0","author":{"name":"t"},
        "type":"video","adult":false,"minAppVersion":"1.0","entry":"main.js","permissions":{"http":["*.example.com"],"media":["cdn.example.net"],"storage":true},
        "capabilities":["home","detail","play"],"settings":[{"key":"token","name":"T","type":"secret"},{"key":"lang","name":"L","type":"select","default":"zh","options":["zh","en"]}]}"""

    // ── (a) persistence round-trip ──────────────────────────────────────────

    @Test fun setAllAndGetRoundTripThroughPrefs() {
        val data = mutableMapOf<String, String>()
        val store = PluginSettingsStore(preferences(data))
        val values = mapOf("token" to "placeholder-token-value", "lang" to "en")
        store.setAll(pluginId, values)
        assertEquals(values, store.get(pluginId))
        // Persisted under the documented key as one JSON object, not in memory only.
        assertTrue(data.containsKey(PluginSettingsStore.key(pluginId)))
        assertEquals(values, PluginSettingsStore(preferences(data)).get(pluginId))
    }

    @Test fun rebuiltStoreReadsPersistedValuesAndIsolatesPluginIds() {
        val prefs = preferences()
        PluginSettingsStore(prefs).setAll(pluginId, mapOf("lang" to "en"))
        PluginSettingsStore(prefs).setAll("com.example.other", mapOf("lang" to "zh"))
        val rebuilt = PluginSettingsStore(prefs)
        assertEquals(mapOf("lang" to "en"), rebuilt.get(pluginId))
        assertEquals(mapOf("lang" to "zh"), rebuilt.get("com.example.other"))
        assertTrue(rebuilt.get("com.example.missing").isEmpty())
    }

    @Test fun malformedStoredJsonDegradesToEmptyAndRecoversOnNextWrite() {
        val data = mutableMapOf(PluginSettingsStore.key(pluginId) to "not-json{")
        val store = PluginSettingsStore(preferences(data))
        assertTrue(store.get(pluginId).isEmpty())
        // A JSON value of the wrong shape degrades the same way instead of throwing.
        data[PluginSettingsStore.key(pluginId)] = "[1,2]"
        assertTrue(store.get(pluginId).isEmpty())
        store.setAll(pluginId, mapOf("lang" to "en"))
        assertEquals(mapOf("lang" to "en"), PluginSettingsStore(preferences(data)).get(pluginId))
    }

    // ── (b) hostFor wiring ──────────────────────────────────────────────────

    @Test fun hostForSubstitutesStoredSecretIntoRequestUrl() {
        val store = PluginSettingsStore(preferences())
        store.setAll(pluginId, mapOf("token" to "placeholder-token-value", "lang" to "en"))
        val host = store.hostFor(PluginManifest.decode(manifestJSON), Files.createTempDirectory("plg-settings").toFile())
        val seen = ArrayList<String>()
        host.fixture = { _, url -> seen += url; Triple(200, mapOf("content-type" to "text/plain"), "ok".toByteArray()) }
        // The fixture captures URLs only; headers share the same secretsIn substitution path,
        // so the URL assertion covers the wiring hostFor is responsible for.
        host.handle("http.request", JSONObject().put("url", "https://www.example.com/x?t=@@secret:token@@").toString())
        assertEquals(1, seen.size)
        assertTrue(seen[0].contains("t=placeholder-token-value"))
        assertFalse(seen[0].contains("@@secret"))
    }

    @Test fun settingsAllExposesSecretHandleStoredSelectAndNoUndeclaredKeys() {
        val store = PluginSettingsStore(preferences())
        store.setAll(
            pluginId,
            mapOf("token" to "placeholder-token-value", "lang" to "en", "undeclared" to "must-not-leak"),
        )
        val host = store.hostFor(PluginManifest.decode(manifestJSON), Files.createTempDirectory("plg-settings").toFile())
        val all = JSONObject(host.handle("settings.all", "{}")!!)
        assertEquals("@@secret:token@@", all.getString("token"))
        assertEquals("en", all.getString("lang"))
        assertFalse(all.has("undeclared"))
    }

    @Test fun settingsAllFallsBackToSelectDefaultWhenNothingStored() {
        val store = PluginSettingsStore(preferences())
        val host = store.hostFor(PluginManifest.decode(manifestJSON), Files.createTempDirectory("plg-settings").toFile())
        val all = JSONObject(host.handle("settings.all", "{}")!!)
        assertEquals("@@secret:token@@", all.getString("token"))
        assertEquals("zh", all.getString("lang"))
    }

    // ── (c) invalidateLive ──────────────────────────────────────────────────

    private class FakeLive { var closes = 0 }

    @Test fun invalidateLiveRemovesAndClosesExactlyOnce() {
        val target = FakeLive(); val other = FakeLive()
        val live = mutableMapOf(pluginId to target, "com.example.other" to other)
        assertTrue(invalidateLive(live, pluginId) { it.closes++ })
        assertFalse(live.containsKey(pluginId))
        assertSame(other, live["com.example.other"])
        assertEquals(1, target.closes)
        assertEquals(0, other.closes)
        // Second invalidation of the same id finds nothing and must not close again.
        assertFalse(invalidateLive(live, pluginId) { it.closes++ })
        assertEquals(1, target.closes)
    }

    @Test fun invalidateLiveReturnsFalseForMissingIdWithoutClosing() {
        val live = mutableMapOf<String, FakeLive>()
        var closeCalls = 0
        assertFalse(invalidateLive(live, pluginId) { closeCalls++ })
        assertEquals(0, closeCalls)
    }

    @Test fun invalidateLiveStillRemovesWhenCloseThrows() {
        val live = mutableMapOf(pluginId to FakeLive())
        assertTrue(invalidateLive(live, pluginId) { throw IllegalStateException("close failed") })
        assertFalse(live.containsKey(pluginId))
    }

    // ── (d) backup exclusion ────────────────────────────────────────────────

    @Test fun pluginSettingsKeysAreExcludedFromBackup() {
        assertFalse(AppBackup.shouldBackupPrefKey("idj", "plugin_settings.x"))
        assertFalse(AppBackup.shouldBackupPrefKey("idj", PluginSettingsStore.key(pluginId)))
        // Contrast: an ordinary idj key still backs up, so the exclusion is prefix-scoped.
        assertTrue(AppBackup.shouldBackupPrefKey("idj", "some.normal.key"))
    }

    // ── (e) prune ───────────────────────────────────────────────────────────

    @Test fun pruneDropsUndeclaredKeysAndKeepsDeclaredValues() {
        val data = mutableMapOf<String, String>()
        val store = PluginSettingsStore(preferences(data))
        store.setAll(pluginId, mapOf("token" to "placeholder-token-value", "lang" to "en", "gone" to "stale"))
        store.prune(pluginId, setOf("token", "lang"))
        assertEquals(
            mapOf("token" to "placeholder-token-value", "lang" to "en"),
            PluginSettingsStore(preferences(data)).get(pluginId),
        )
    }

    @Test fun pruneRemovingEverythingDeletesTheStoredKey() {
        val data = mutableMapOf<String, String>()
        val store = PluginSettingsStore(preferences(data))
        store.setAll(pluginId, mapOf("token" to "placeholder-token-value"))
        store.prune(pluginId, emptySet())
        assertTrue(store.get(pluginId).isEmpty())
        assertFalse(data.containsKey(PluginSettingsStore.key(pluginId)))
    }

    @Test fun pruneWithNothingToDropLeavesStoredValuesUntouched() {
        val data = mutableMapOf<String, String>()
        val store = PluginSettingsStore(preferences(data))
        store.setAll(pluginId, mapOf("lang" to "en"))
        val rawBefore = data[PluginSettingsStore.key(pluginId)]
        store.prune(pluginId, setOf("token", "lang"))
        assertEquals(mapOf("lang" to "en"), store.get(pluginId))
        assertEquals(rawBefore, data[PluginSettingsStore.key(pluginId)])
        // Pruning a plugin with nothing stored is a no-op, not an error or a phantom write.
        store.prune("com.example.missing", setOf("lang"))
        assertFalse(data.containsKey(PluginSettingsStore.key("com.example.missing")))
    }

    // Proxy SharedPreferences fake, following SearchHistoryStoreTest's pattern, extended with
    // Editor.remove which PluginSettingsStore's prune/remove paths use.
    private fun preferences(data: MutableMap<String, String> = mutableMapOf()): SharedPreferences =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "getString" -> data[args!![0]] ?: args[1]
                "edit" -> {
                    val pendingPuts = mutableMapOf<String, String>()
                    val pendingRemovals = mutableSetOf<String>()
                    Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { proxy, edit, values ->
                        when (edit.name) {
                            "putString" -> { pendingPuts[values!![0] as String] = values[1] as String; pendingRemovals -= values[0] as String; proxy }
                            "remove" -> { pendingRemovals += values!![0] as String; pendingPuts -= values[0] as String; proxy }
                            "apply" -> { pendingRemovals.forEach { data.remove(it) }; data.putAll(pendingPuts); null }
                            else -> error("Unexpected editor operation ${edit.name}")
                        }
                    }
                }
                else -> error("Unexpected preferences operation ${method.name}")
            }
        } as SharedPreferences
}
