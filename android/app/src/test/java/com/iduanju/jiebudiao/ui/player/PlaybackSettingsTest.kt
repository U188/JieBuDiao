package com.iduanju.jiebudiao.ui.player

import android.content.SharedPreferences
import com.iduanju.jiebudiao.data.SyncPrefKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * Covers [PlaybackSettingsStore] defaults, illegal-value normalization, persistence
 * round-trip through a rebuilt store, and the device-local sync registration of both keys.
 * The [PlaybackSettings] facade itself needs IdjApp, so only its option constants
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

    @Test fun illegalStoredValuesFallBackToDefaults() {
        val data = mutableMapOf<String, Any>(
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS to 1234,
            PlaybackSettingsStore.KEY_MAX_PREBUFFER_MB to 999,
        )
        val store = PlaybackSettingsStore(preferences(data))
        assertEquals(500, store.resumeBufferMs)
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

    @Test fun everyLegalOptionReadsBackFromPrefs() {
        for (ms in PlaybackSettings.RESUME_OPTIONS_MS) {
            val data = mutableMapOf<String, Any>(PlaybackSettingsStore.KEY_RESUME_BUFFER_MS to ms)
            assertEquals(ms, PlaybackSettingsStore(preferences(data)).resumeBufferMs)
        }
        for (mb in PlaybackSettings.PREBUFFER_OPTIONS_MB) {
            val data = mutableMapOf<String, Any>(PlaybackSettingsStore.KEY_MAX_PREBUFFER_MB to mb)
            assertEquals(mb, PlaybackSettingsStore(preferences(data)).maxPrebufferMb)
        }
    }

    @Test fun setterPersistsAndRebuiltStoreReadsBack() {
        val data = mutableMapOf<String, Any>()
        val store = PlaybackSettingsStore(preferences(data))
        store.setResumeBufferMs(5000)
        store.setMaxPrebufferMb(64)
        assertEquals(5000, store.resumeBufferMs)
        assertEquals(64, store.maxPrebufferMb)
        // Persisted under the documented keys, not in memory only.
        assertEquals(5000, data["stv.player.resumeBufferMs"])
        assertEquals(64, data["stv.player.maxPrebufferMb"])
        val rebuilt = PlaybackSettingsStore(preferences(data))
        assertEquals(5000, rebuilt.resumeBufferMs)
        assertEquals(64, rebuilt.maxPrebufferMb)
    }

    @Test fun setterIllegalValueNormalizesInsteadOfPersistingDirtyValue() {
        val data = mutableMapOf<String, Any>()
        val store = PlaybackSettingsStore(preferences(data))
        store.setResumeBufferMs(5000)
        store.setMaxPrebufferMb(100)
        store.setResumeBufferMs(3000)
        store.setMaxPrebufferMb(128)
        assertEquals(500, store.resumeBufferMs)
        assertEquals(150, store.maxPrebufferMb)
        assertEquals(500, data["stv.player.resumeBufferMs"])
        assertEquals(150, data["stv.player.maxPrebufferMb"])
        val rebuilt = PlaybackSettingsStore(preferences(data))
        assertEquals(500, rebuilt.resumeBufferMs)
        assertEquals(150, rebuilt.maxPrebufferMb)
    }

    @Test fun optionConstantsAndNormalizeArePinned() {
        assertEquals(listOf(500, 1000, 2500, 5000), PlaybackSettings.RESUME_OPTIONS_MS)
        assertEquals(listOf(64, 100, 150, 256), PlaybackSettings.PREBUFFER_OPTIONS_MB)
        assertEquals(500, PlaybackSettingsStore.normalizeResumeBufferMs(500))
        assertEquals(1000, PlaybackSettingsStore.normalizeResumeBufferMs(1000))
        assertEquals(2500, PlaybackSettingsStore.normalizeResumeBufferMs(2500))
        assertEquals(5000, PlaybackSettingsStore.normalizeResumeBufferMs(5000))
        // Legacy tier stored by an older build is no longer legal: falls back to the 500 default.
        assertEquals(500, PlaybackSettingsStore.normalizeResumeBufferMs(10000))
        assertEquals(500, PlaybackSettingsStore.normalizeResumeBufferMs(0))
        assertEquals(500, PlaybackSettingsStore.normalizeResumeBufferMs(-1))
        assertEquals(256, PlaybackSettingsStore.normalizeMaxPrebufferMb(256))
        assertEquals(150, PlaybackSettingsStore.normalizeMaxPrebufferMb(0))
        assertEquals(150, PlaybackSettingsStore.normalizeMaxPrebufferMb(-64))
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
