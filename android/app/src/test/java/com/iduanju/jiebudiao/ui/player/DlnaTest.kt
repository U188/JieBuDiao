package com.iduanju.jiebudiao.ui.player

import com.iduanju.jiebudiao.core.hongguo.HGStream
import com.iduanju.jiebudiao.core.hongguo.HGStreamKind
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaTest {
    @Test fun rendererControlLockIsSharedOnlyByTheSameControlUrl() {
        assertTrue(Dlna.rendererLock("http://renderer.local/control") === Dlna.rendererLock("http://renderer.local/control"))
        assertFalse(Dlna.rendererLock("http://renderer.local/control") === Dlna.rendererLock("http://renderer.local/other-control"))
    }

    @Test fun acceptsOnlyUnauthenticatedDirectHttpStreamsWithoutHeaders() {
        assertTrue(Dlna.eligible(HGStream("1", null, "https://cdn.example/video.mp4")))
        assertFalse(Dlna.eligible(HGStream("1", null, "file:///sdcard/video.mp4")))
        assertFalse(Dlna.eligible(HGStream("1", null, "rtsp://cdn.example/video")))
        assertFalse(Dlna.eligible(HGStream("1", null, "https://user:secret@cdn.example/video.mp4")))
        assertFalse(Dlna.eligible(HGStream("1", null, "https://cdn.example/video.mp4", headers = mapOf("Authorization" to "secret"))))
        assertFalse(Dlna.eligible(HGStream("1", null, "https://cdn.example/video.mp4", kind = HGStreamKind.mp4Cenc)))
        assertFalse(Dlna.eligible(HGStream("1", null, "https://cdn.example/video.mp4", pythonProxyOrigin = "http://127.0.0.1")))
        assertFalse(Dlna.eligible(null))
        assertFalse(Dlna.eligible(HGStream("1", null, "http://127.0.0.1/video.mp4")))
        assertFalse(Dlna.eligible(HGStream("1", null, "http://[::1]/video.mp4")))
        assertFalse(Dlna.eligible(HGStream("1", null, "http://169.254.1.2/video.mp4")))
    }

    @Test fun validatesHttpUrisAndSameHostControlResolution() {
        assertEquals(URI("http://renderer.local/device.xml"), Dlna.validatedHttpUri(URI("http://renderer.local/device.xml")))
        assertNull(Dlna.validatedHttpUri(URI("ftp://renderer.local/device.xml")))
        assertNull(Dlna.validatedHttpUri(URI("http://user:pass@renderer.local/device.xml")))
        assertNull(Dlna.validatedHttpUri(URI("http:///device.xml")))
        val location = URI("http://192.168.1.20:1400/description.xml")
        assertEquals(URI("http://192.168.1.20:1400/av/control"), Dlna.resolveControlUrl(location, URI("/"), "/av/control"))
        assertNull(Dlna.resolveControlUrl(location, URI("http://evil.example/"), "/av/control"))
        assertNull(Dlna.resolveControlUrl(location, URI("/"), "http://evil.example/control"))
        assertNull(Dlna.resolveControlUrl(location, URI("/"), "http://user@192.168.1.20/control"))
    }

    @Test fun validatesCompleteAvTransportServiceType() {
        assertTrue(Dlna.validServiceType("urn:schemas-upnp-org:service:AVTransport:1"))
        assertTrue(Dlna.validServiceType("urn:schemas-upnp-org:service:AVTransport:42"))
        assertFalse(Dlna.validServiceType("urn:schemas-upnp-org:service:AVTransport:1evil"))
        assertFalse(Dlna.validServiceType("urn:schemas-upnp-org:service:AVTransport:"))
        assertFalse(Dlna.validServiceType("urn:schemas-upnp-org:service:AVTransportExtra:1"))
    }

    @Test fun usesConcreteDlnaMimeTypesAndRestoresPriorPlaybackState() {
        assertEquals("video/mp4", Dlna.mimeType(HGStream("1", null, "https://cdn.example/movie.mp4"), "https://cdn.example/movie.mp4"))
        assertEquals("application/vnd.apple.mpegurl", Dlna.mimeType(HGStream("1", null, "https://cdn.example/movie", kind = HGStreamKind.hls), "https://cdn.example/movie"))
        assertEquals("application/vnd.apple.mpegurl", Dlna.mimeType(null, "https://cdn.example/movie.m3u8?token=1"))
        assertTrue(Dlna.shouldResumeAfterCast(true))
        assertFalse(Dlna.shouldResumeAfterCast(false))
    }

    @Test fun formatsOptionalSeekTargetAsZeroPaddedRelativeTime() {
        assertNull(Dlna.formatTimestamp(0))
        assertNull(Dlna.formatTimestamp(-1))
        assertEquals("00:00:01", Dlna.formatTimestamp(1_999))
        assertEquals("01:02:03", Dlna.formatTimestamp(3_723_000))
        assertEquals("122:54:05", Dlna.formatTimestamp(442_445_000))
    }

    @Test fun seekRetryPolicyAndNonfatalWarningAreExplicit() {
        assertEquals(listOf(500L, 500L, 500L), Dlna.seekRetryDelays())
        assertEquals(emptyList<Long>(), Dlna.seekRetryDelays(attempts = 1))
        assertNull(Dlna.PlayResult(seekSucceeded = true).warning)
        assertEquals("设备不支持从当前位置投屏，已从头开始播放", Dlna.PlayResult(seekSucceeded = false).warning)
    }

    @Test fun parsesOnlyValidNonnegativeRelativeTimes() {
        assertEquals(3_723_900L, Dlna.parseTimestamp("01:02:03.9"))
        assertEquals(0L, Dlna.parseTimestamp("00:00:00"))
        assertEquals(442_445_000L, Dlna.parseTimestamp("122:54:05"))
        assertEquals(1L, Dlna.parseTimestamp("00:00:00.001"))
        assertEquals(123L, Dlna.parseTimestamp("00:00:00.1239"))
        assertNull(Dlna.parseTimestamp("-1:00:00"))
        assertNull(Dlna.parseTimestamp("00:-1:00"))
        assertNull(Dlna.parseTimestamp("+1:00:00"))
        assertNull(Dlna.parseTimestamp("1:2:03"))
        assertNull(Dlna.parseTimestamp("1:02:03."))
        assertNull(Dlna.parseTimestamp("1:02:03.abc"))
        assertNull(Dlna.parseTimestamp("00:60:00"))
        assertNull(Dlna.parseTimestamp("00:00:60"))
        assertNull(Dlna.parseTimestamp("00:99:00"))
        assertNull(Dlna.parseTimestamp("999999999999999999999:00:00"))
        assertNull(Dlna.parseTimestamp("2562047788015:12:56"))
    }
}
