package com.iduanju.jiebudiao.ui.player

import android.content.SharedPreferences
import com.iduanju.jiebudiao.data.SyncPrefKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * Covers [PlaybackSettingsStore] defaults, range normalization (in-range values kept
 * as-is, out-of-range values fall back to defaults), persistence round-trip through a
 * rebuilt store, and the device-local sync registration of both keys.
 * The [PlaybackSettings] facade itself needs IdjApp, so only its range constants
 * (which must not touch IdjApp at class-init time) are exercised here.
 */
class PlaybackSettingsTest {

    @Test fun defaultsWhenKeysMissing() {
        val data = mutableMapOf<String, Any>()
        val store = PlaybackSettingsStore(preferences(data))
        assertEquals(500, store.resumeBufferMs)
        assertEquals(150, store.maxPrebufferMb)
        // Reading defaults must not write anything back.
        assertTrue(data.isEmpty())
    }

    @Test fun inRangeStoredValueKeptOutOfRangeFallsBackToDefault() {
        val data = mutableMapOf<String, Any>(
            // 1234 is inside 500..5000: kept as-is, not snapped to a step grid.
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS to 1234,
            // 999 is outside 64..512: falls back to the 150 default.
            PlaybackSettingsStore.KEY_MAX_PREBUFFER_MB to 999,
        )
        val store = PlaybackSettingsStore(preferences(data))
        assertEquals(1234, store.resumeBufferMs)
        assertEquals(150, store.maxPrebufferMb)
    }

    @Test fun wrongTypeStoredValuesFallBackToDefaults() {
        val data = mutableMapOf<String, Any>(
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS to "fast",
            PlaybackSettingsStore.KEY_MAX_PREBUFFER_MB to "lots",
        )
        val store = PlaybackSettingsStore(preferences(data))
        assertEquals(500, store.resumeBufferMs)
        assertEquals(150, store.maxPrebufferMb)
    }

    @Test fun everyLegacyOptionValueReadsBackUnchanged() {
        // Values stored by the old enum picker must survive the range semantics,
        // including the off-grid 100/150MB tiers (150 is also the default).
        for (ms in listOf(500, 1000, 2500, 5000)) {
            val data = mutableMapOf<String, Any>(PlaybackSettingsStore.KEY_RESUME_BUFFER_MS to ms)
            assertEquals(ms, PlaybackSettingsStore(preferences(data)).resumeBufferMs)
        }
        for (mb in listOf(64, 100, 150, 256)) {
            val data = mutableMapOf<String, Any>(PlaybackSettingsStore.KEY_MAX_PREBUFFER_MB to mb)
            assertEquals(mb, PlaybackSettingsStore(preferences(data)).maxPrebufferMb)
        }
    }

    @Test fun setterPersistsAndRebuiltStoreReadsBack() {
        val data = mutableMapOf<String, Any>()
        val store = PlaybackSettingsStore(preferences(data))
        // New stepped values that were not in the old enum sets.
        store.setResumeBufferMs(1500)
        store.setMaxPrebufferMb(512)
        assertEquals(1500, store.resumeBufferMs)
        assertEquals(512, store.maxPrebufferMb)
        // Persisted under the documented keys, not in memory only.
        assertEquals(1500, data["stv.player.resumeBufferMs"])
        assertEquals(512, data["stv.player.maxPrebufferMb"])
        val rebuilt = PlaybackSettingsStore(preferences(data))
        assertEquals(1500, rebuilt.resumeBufferMs)
        assertEquals(512, rebuilt.maxPrebufferMb)
        // An off-grid in-range value round-trips too.
        store.setMaxPrebufferMb(80)
        assertEquals(80, store.maxPrebufferMb)
        assertEquals(80, data["stv.player.maxPrebufferMb"])
        assertEquals(80, PlaybackSettingsStore(preferences(data)).maxPrebufferMb)
    }

    @Test fun setterOutOfRangeValueNormalizesInsteadOfPersistingDirtyValue() {
        val data = mutableMapOf<String, Any>()
        val store = PlaybackSettingsStore(preferences(data))
        store.setResumeBufferMs(1500)
        store.setMaxPrebufferMb(80)
        store.setResumeBufferMs(5001)
        store.setMaxPrebufferMb(513)
        assertEquals(500, store.resumeBufferMs)
        assertEquals(150, store.maxPrebufferMb)
        assertEquals(500, data["stv.player.resumeBufferMs"])
        assertEquals(150, data["stv.player.maxPrebufferMb"])
        val rebuilt = PlaybackSettingsStore(preferences(data))
        assertEquals(500, rebuilt.resumeBufferMs)
        assertEquals(150, rebuilt.maxPrebufferMb)
    }

    @Test fun rangeConstantsAndNormalizeArePinned() {
        assertEquals(500, PlaybackSettings.RESUME_MIN_MS)
        assertEquals(5000, PlaybackSettings.RESUME_MAX_MS)
        assertEquals(64, PlaybackSettings.PREBUFFER_MIN_MB)
        assertEquals(512, PlaybackSettings.PREBUFFER_MAX_MB)
        // In-range values are kept as-is: legacy enum tiers, boundaries, off-grid values.
        for (ms in listOf(500, 1000, 1234, 1500, 2500, 5000)) {
            assertEquals(ms, PlaybackSettingsStore.normalizeResumeBufferMs(ms))
        }
        for (mb in listOf(64, 80, 100, 128, 150, 256, 512)) {
            assertEquals(mb, PlaybackSettingsStore.normalizeMaxPrebufferMb(mb))
        }
        // Out-of-range values fall back to the defaults (500 / 150).
        for (ms in listOf(0, 499, 5001, 10000, -1)) {
            assertEquals(500, PlaybackSettingsStore.normalizeResumeBufferMs(ms))
        }
        for (mb in listOf(0, 63, 513, 999, -64)) {
            assertEquals(150, PlaybackSettingsStore.normalizeMaxPrebufferMb(mb))
        }
    }

    @Test fun bufferKeysAreDeviceLocalForSync() {
        // Buffer preferences depend on this device's memory/network, so they never sync.
        assertTrue(SyncPrefKeys.isDeviceLocal("idj", "stv.player.resumeBufferMs"))
        assertTrue(SyncPrefKeys.isDeviceLocal("idj", "stv.player.maxPrebufferMb"))
        assertFalse(SyncPrefKeys.isDeviceLocal("idj", "some.normal.key"))
    }

    // Proxy SharedPreferences fake, following PluginSettingsTest's pattern, for Int values.
    private fun preferences(data: MutableMap<String, Any> = mutableMapOf()): SharedPreferences =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "getInt" -> {
                    val value = data[args!![0]] ?: return@newProxyInstance args[1]
                    value as Int // wrong stored type throws ClassCastException, like the real impl
                }
                "edit" -> {
                    val pendingPuts = mutableMapOf<String, Any>()
                    val pendingRemovals = mutableSetOf<String>()
                    Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { proxy, edit, values ->
                        when (edit.name) {
                            "putInt" -> { pendingPuts[values!![0] as String] = values[1] as Int; pendingRemovals -= values[0] as String; proxy }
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
