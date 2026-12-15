package com.iduanju.jiebudiao.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class MpvLoadTest {
    @Test fun emptyHeaderListClearsPreviousCredentials() {
        val headers = linkedMapOf("Authorization" to "Bearer test", "Accept" to "a,b")
        assertEquals("Authorization: Bearer test,Accept: a\\,b", mpvHeaderFields(headers))
        assertEquals("", mpvHeaderFields(emptyMap()))
    }

    @Test fun supersededTimeoutCannotRunAndSurfaceAndTimeoutShareOneDispatch() {
        val starts = mutableListOf<Int>()
        val old = MpvPendingLoad(1L) { starts.add(1) }
        val latest = MpvPendingLoad(2L) { starts.add(2) }
        old.runIfCurrent(2L)
        assertEquals(emptyList<Int>(), starts)
        latest.runIfCurrent(2L)
        latest.runIfCurrent(2L)
        assertEquals(listOf(2), starts)
    }

    @Test fun replacementAndClearRetireOnlyOwnedWrappersOnce() {
        val outputs = MpvOutput<Any>()
        val borrowed = Any()
        val first = Any()
        val second = Any()
        assertNull(outputs.replace(borrowed))
        assertNull(outputs.replace(first, takeOwnership = true))
        assertNull(outputs.replace(first, takeOwnership = true))
        assertSame(first, outputs.replace(second, takeOwnership = true))
        assertSame(second, outputs.replace(null))
        assertNull(outputs.replace(null))
        assertNull(outputs.replace(borrowed))
        assertNull(outputs.replace(null))
    }

    @Test fun surfaceBindingRetainsFailedNativeSurfaceUntilSuccessfulReplacement() {
        val b = MpvSurfaceBindings<Any>()
        val old = Any(); val failed = Any(); val next = Any()
        b.own(old); b.own(failed); b.own(next)
        b.attached(old)
        b.retire(old); b.retire(failed)
        assertEquals(setOf(old, failed), b.attached(next).toSet())
        assertEquals(listOf(next), b.close())
    }

    @Test fun disablingVideoDoesNotPretendNativeSurfaceWasDetached() {
        val b = MpvSurfaceBindings<Any>()
        val old = Any()
        b.own(old)
        b.attached(old)
        b.retire(old)
        // vid=no disables rendering without attaching a replacement surface.
        assertEquals(emptyList<Any>(), b.attached(old))
        assertSame(old, b.bound)
        assertEquals(listOf(old), b.close())
    }

    @Test fun pluginMpvPolicyRequiresHttpProgressiveOrCanonicalCacheFile() {
        val dir = createTempDirectory("mpv-policy").toFile()
        try {
            val inside = File(dir, "ep.mp4").apply { writeText("x") }
            val outside = File(dir.parentFile, "${dir.name}-outside.mp4").apply { writeText("x") }
            assertTrue(MpvRoutePolicy.isPluginMpvCompatible("plugin", "https://cdn/a.mp4", MediaKind.Progressive, false, false, dir))
            assertFalse(MpvRoutePolicy.isPluginMpvCompatible("plugin", "https://cdn/a.mpd", MediaKind.Dash, false, false, dir))
            assertFalse(MpvRoutePolicy.isPluginMpvCompatible("plugin", "https://cdn/a", MediaKind.Progressive, false, true, dir))
            assertTrue(MpvRoutePolicy.isPluginMpvCompatible("plugin", inside.path, MediaKind.Progressive, false, false, dir))
            assertFalse(MpvRoutePolicy.isPluginMpvCompatible("plugin", outside.path, MediaKind.Progressive, false, false, dir))
        } finally { dir.deleteRecursively() }
    }
}
