package com.iduanju.jiebudiao.ui.player

import android.content.SharedPreferences
import com.iduanju.jiebudiao.data.SyncPrefKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * Covers [PlaybackSettingsStore] per-kind defaults (500/2500/1000, never persisted),
 * range normalization (in-range values kept as-is, out-of-range/wrong-type values fall
 * back to that kind's default), legacy single-value migration (a valid old value seeds
 * only the missing kinds and is written back; an invalid/wrong-type old value leaves
 * missing kinds at their defaults), per-kind setters,
 * [resolveResumeBufferKind] classification, and the device-local sync registration of
 * all keys. The [PlaybackSettings] facade itself needs IdjApp, so only its range
 * constants (which must not touch IdjApp at class-init time) are exercised here.
 */
class PlaybackSettingsTest {

    @Test fun defaultsWhenKeysMissing() {
        val data = mutableMapOf<String, Any>()
        val store = PlaybackSettingsStore(preferences(data))
        assertEquals(500, store.resumeBufferMs(ResumeBufferKind.ShortDrama))
        assertEquals(2500, store.resumeBufferMs(ResumeBufferKind.LongVideo))
        assertEquals(1000, store.resumeBufferMs(ResumeBufferKind.Live))
        assertEquals(150, store.maxPrebufferMb)
        // Reading defaults must not write anything back.
        assertTrue(data.isEmpty())
    }

    @Test fun legacyValueSeedsAllMissingKindsAndPersists() {
        val data = mutableMapOf<String, Any>(
            // 1234 is inside 500..5000: kept as-is, not snapped to a step grid,
            // and the legacy value wins over every kind's new default.
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS to 1234,
            // 999 is outside 64..512: falls back to the 150 default.
            PlaybackSettingsStore.KEY_MAX_PREBUFFER_MB to 999,
        )
        val store = PlaybackSettingsStore(preferences(data))
        for (kind in ResumeBufferKind.entries) assertEquals(1234, store.resumeBufferMs(kind))
        assertEquals(150, store.maxPrebufferMb)
        // Seeds are written back under the three new keys; the legacy key is kept.
        assertEquals(1234, data["stv.player.resumeBufferMs.shortdrama"])
        assertEquals(1234, data["stv.player.resumeBufferMs.video"])
        assertEquals(1234, data["stv.player.resumeBufferMs.live"])
        assertEquals(1234, data["stv.player.resumeBufferMs"])
        // A later per-kind change is not overwritten by re-seeding on rebuild.
        store.setResumeBufferMs(ResumeBufferKind.Live, 700)
        val rebuilt = PlaybackSettingsStore(preferences(data))
        assertEquals(1234, rebuilt.resumeBufferMs(ResumeBufferKind.ShortDrama))
        assertEquals(1234, rebuilt.resumeBufferMs(ResumeBufferKind.LongVideo))
        assertEquals(700, rebuilt.resumeBufferMs(ResumeBufferKind.Live))
    }

    @Test fun legacyValueSeedsOnlyMissingKinds() {
        val data = mutableMapOf<String, Any>(
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS to 1234,
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS_SHORTDRAMA to 700,
            // Present but out of range: falls back to its own default, never re-seeded.
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS_LIVE to 9999,
        )
        val store = PlaybackSettingsStore(preferences(data))
        assertEquals(700, store.resumeBufferMs(ResumeBufferKind.ShortDrama))
        assertEquals(1234, store.resumeBufferMs(ResumeBufferKind.LongVideo))
        assertEquals(1000, store.resumeBufferMs(ResumeBufferKind.Live))
        // Only the missing kind was written; present keys and the legacy key untouched.
        assertEquals(700, data["stv.player.resumeBufferMs.shortdrama"])
        assertEquals(1234, data["stv.player.resumeBufferMs.video"])
        assertEquals(9999, data["stv.player.resumeBufferMs.live"])
        assertEquals(1234, data["stv.player.resumeBufferMs"])
    }

    @Test fun invalidLegacyValueLeavesMissingKindsAtDefaults() {
        for (legacy in listOf<Any>(499, 5001, "fast")) {
            val data = mutableMapOf<String, Any>(PlaybackSettingsStore.KEY_RESUME_BUFFER_MS to legacy)
            val store = PlaybackSettingsStore(preferences(data))
            assertEquals(500, store.resumeBufferMs(ResumeBufferKind.ShortDrama))
            assertEquals(2500, store.resumeBufferMs(ResumeBufferKind.LongVideo))
            assertEquals(1000, store.resumeBufferMs(ResumeBufferKind.Live))
            // Nothing seeded or written; the legacy key itself is retained as-is.
            assertEquals(mapOf<String, Any>(PlaybackSettingsStore.KEY_RESUME_BUFFER_MS to legacy), data)
        }
    }

    @Test fun wrongTypeStoredValuesFallBackToDefaults() {
        val data = mutableMapOf<String, Any>(
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS_SHORTDRAMA to "fast",
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS_VIDEO to "slow",
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS_LIVE to "live",
            PlaybackSettingsStore.KEY_MAX_PREBUFFER_MB to "lots",
        )
        val store = PlaybackSettingsStore(preferences(data))
        assertEquals(500, store.resumeBufferMs(ResumeBufferKind.ShortDrama))
        assertEquals(2500, store.resumeBufferMs(ResumeBufferKind.LongVideo))
        assertEquals(1000, store.resumeBufferMs(ResumeBufferKind.Live))
        assertEquals(150, store.maxPrebufferMb)
    }

    @Test fun everyLegacyOptionValueReadsBackUnchanged() {
        // Values stored by the old enum picker must survive migration into every lane,
        // including the off-grid 100/150MB tiers (150 is also the default).
        for (ms in listOf(500, 1000, 2500, 5000)) {
            val data = mutableMapOf<String, Any>(PlaybackSettingsStore.KEY_RESUME_BUFFER_MS to ms)
            val store = PlaybackSettingsStore(preferences(data))
            for (kind in ResumeBufferKind.entries) assertEquals(ms, store.resumeBufferMs(kind))
        }
        for (mb in listOf(64, 100, 150, 256)) {
            val data = mutableMapOf<String, Any>(PlaybackSettingsStore.KEY_MAX_PREBUFFER_MB to mb)
            assertEquals(mb, PlaybackSettingsStore(preferences(data)).maxPrebufferMb)
        }
    }

    @Test fun perKindSetterOnlyAffectsThatKind() {
        val data = mutableMapOf<String, Any>()
        val store = PlaybackSettingsStore(preferences(data))
        store.setResumeBufferMs(ResumeBufferKind.ShortDrama, 1500)
        assertEquals(1500, store.resumeBufferMs(ResumeBufferKind.ShortDrama))
        assertEquals(2500, store.resumeBufferMs(ResumeBufferKind.LongVideo))
        assertEquals(1000, store.resumeBufferMs(ResumeBufferKind.Live))
        // Only that kind's key is persisted; defaults of the others stay unwritten.
        assertEquals(mapOf<String, Any>("stv.player.resumeBufferMs.shortdrama" to 1500), data)
        val rebuilt = PlaybackSettingsStore(preferences(data))
        assertEquals(1500, rebuilt.resumeBufferMs(ResumeBufferKind.ShortDrama))
        assertEquals(2500, rebuilt.resumeBufferMs(ResumeBufferKind.LongVideo))
        assertEquals(1000, rebuilt.resumeBufferMs(ResumeBufferKind.Live))
    }

    @Test fun setterPersistsAndRebuiltStoreReadsBack() {
        val data = mutableMapOf<String, Any>()
        val store = PlaybackSettingsStore(preferences(data))
        // New stepped values that were not in the old enum sets.
        store.setResumeBufferMs(ResumeBufferKind.LongVideo, 1500)
        store.setMaxPrebufferMb(512)
        assertEquals(1500, store.resumeBufferMs(ResumeBufferKind.LongVideo))
        assertEquals(512, store.maxPrebufferMb)
        // The setter writes the LongVideo lane's new key, not the legacy key.
        assertEquals(1500, data["stv.player.resumeBufferMs.video"])
        assertFalse(data.containsKey("stv.player.resumeBufferMs"))
        assertEquals(512, data["stv.player.maxPrebufferMb"])
        val rebuilt = PlaybackSettingsStore(preferences(data))
        assertEquals(1500, rebuilt.resumeBufferMs(ResumeBufferKind.LongVideo))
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
        store.setResumeBufferMs(ResumeBufferKind.LongVideo, 1500)
        store.setMaxPrebufferMb(80)
        store.setResumeBufferMs(ResumeBufferKind.LongVideo, 5001)
        store.setMaxPrebufferMb(513)
        // Out-of-range normalizes to that lane's default (LongVideo: 2500).
        assertEquals(2500, store.resumeBufferMs(ResumeBufferKind.LongVideo))
        assertEquals(150, store.maxPrebufferMb)
        assertEquals(2500, data["stv.player.resumeBufferMs.video"])
        assertEquals(150, data["stv.player.maxPrebufferMb"])
        val rebuilt = PlaybackSettingsStore(preferences(data))
        assertEquals(2500, rebuilt.resumeBufferMs(ResumeBufferKind.LongVideo))
        assertEquals(150, rebuilt.maxPrebufferMb)
        // Each kind's out-of-range setter falls back to its own default.
        store.setResumeBufferMs(ResumeBufferKind.ShortDrama, 10)
        store.setResumeBufferMs(ResumeBufferKind.Live, 5001)
        assertEquals(500, store.resumeBufferMs(ResumeBufferKind.ShortDrama))
        assertEquals(1000, store.resumeBufferMs(ResumeBufferKind.Live))
        assertEquals(500, data["stv.player.resumeBufferMs.shortdrama"])
        assertEquals(1000, data["stv.player.resumeBufferMs.live"])
    }

    @Test fun rangeConstantsAndNormalizeArePinned() {
        assertEquals(500, PlaybackSettings.RESUME_MIN_MS)
        assertEquals(5000, PlaybackSettings.RESUME_MAX_MS)
        assertEquals(64, PlaybackSettings.PREBUFFER_MIN_MB)
        assertEquals(512, PlaybackSettings.PREBUFFER_MAX_MB)
        assertEquals(500, ResumeBufferKind.ShortDrama.defaultMs)
        assertEquals(2500, ResumeBufferKind.LongVideo.defaultMs)
        assertEquals(1000, ResumeBufferKind.Live.defaultMs)
        // In-range values are kept as-is for every kind: legacy tiers, boundaries, off-grid.
        for (kind in ResumeBufferKind.entries) {
            for (ms in listOf(500, 1000, 1234, 1500, 2500, 5000)) {
                assertEquals(ms, PlaybackSettingsStore.normalizeResumeBufferMs(kind, ms))
            }
            // Out-of-range values fall back to that kind's default.
            for (ms in listOf(0, 499, 5001, 10000, -1)) {
                assertEquals(kind.defaultMs, PlaybackSettingsStore.normalizeResumeBufferMs(kind, ms))
            }
        }
        for (mb in listOf(64, 80, 100, 128, 150, 256, 512)) {
            assertEquals(mb, PlaybackSettingsStore.normalizeMaxPrebufferMb(mb))
        }
        for (mb in listOf(0, 63, 513, 999, -64)) {
            assertEquals(150, PlaybackSettingsStore.normalizeMaxPrebufferMb(mb))
        }
    }

    @Test fun resolveResumeBufferKindClassification() {
        // Live signal wins over everything else.
        assertEquals(ResumeBufferKind.Live, resolveResumeBufferKind(isLive = true))
        assertEquals(
            ResumeBufferKind.Live,
            resolveResumeBufferKind(isLive = true, pluginType = "shortdrama", isHongguo = true),
        )
        // Replay (catch-up) is VOD: LongVideo, even from a live source/plugin.
        assertEquals(ResumeBufferKind.LongVideo, resolveResumeBufferKind(isReplay = true))
        assertEquals(
            ResumeBufferKind.LongVideo,
            resolveResumeBufferKind(isReplay = true, pluginType = "live"),
        )
        // Plugin types map directly.
        assertEquals(ResumeBufferKind.ShortDrama, resolveResumeBufferKind(pluginType = "shortdrama"))
        assertEquals(ResumeBufferKind.LongVideo, resolveResumeBufferKind(pluginType = "video"))
        assertEquals(ResumeBufferKind.Live, resolveResumeBufferKind(pluginType = "live"))
        // Hongguo is the native short-drama source.
        assertEquals(ResumeBufferKind.ShortDrama, resolveResumeBufferKind(isHongguo = true))
        // Huangguo is a native mixed-content source (no plugin type): LongVideo.
        assertEquals(ResumeBufferKind.LongVideo, resolveResumeBufferKind(isHuangguo = true))
        // CMS / TVBox VOD / direct / TG / novel video / unknown types: LongVideo.
        assertEquals(ResumeBufferKind.LongVideo, resolveResumeBufferKind())
        assertEquals(ResumeBufferKind.LongVideo, resolveResumeBufferKind(pluginType = "music"))
        assertEquals(ResumeBufferKind.LongVideo, resolveResumeBufferKind(pluginType = "audiobook"))
        assertEquals(ResumeBufferKind.LongVideo, resolveResumeBufferKind(pluginType = null))
    }

    @Test fun bufferKeysAreDeviceLocalForSync() {
        // Buffer preferences depend on this device's memory/network, so they never sync:
        // the three kind keys, the retained legacy key, and the prebuffer key.
        assertTrue(SyncPrefKeys.isDeviceLocal("idj", "stv.player.resumeBufferMs.shortdrama"))
        assertTrue(SyncPrefKeys.isDeviceLocal("idj", "stv.player.resumeBufferMs.video"))
        assertTrue(SyncPrefKeys.isDeviceLocal("idj", "stv.player.resumeBufferMs.live"))
        assertTrue(SyncPrefKeys.isDeviceLocal("idj", "stv.player.resumeBufferMs"))
        assertTrue(SyncPrefKeys.isDeviceLocal("idj", "stv.player.maxPrebufferMb"))
        assertFalse(SyncPrefKeys.isDeviceLocal("idj", "some.normal.key"))
    }

    // Proxy SharedPreferences fake, following PluginSettingsTest's pattern, for Int values.
    private fun preferences(data: MutableMap<String, Any> = mutableMapOf()): SharedPreferences =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                "contains" -> data.containsKey(args!![0])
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
