package com.iduanju.jiebudiao.ui.player

import com.iduanju.jiebudiao.core.hongguo.HGStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [DecoderCaps.pick] completeness rule: a complete stream always beats a
 * preview/incomplete one ([HGStream.preview], plugin stream JSON key
 * `preview`), even when the viewer's preferred quality exists only as a
 * preview. Streams here keep codec empty and width/height 0 so
 * [DecoderCaps.canPlay] returns true without touching MediaCodecUtil,
 * which keeps these tests runnable in the JVM sandbox.
 */
class DecoderCapsPickTest {

    private fun stream(id: String, quality: String, preview: Boolean = false) =
        HGStream(id, quality, "https://cdn.example.com/$id.mp4", preview = preview)

    @Test
    fun previewFirstCompleteLaterPicksComplete() {
        val preview = stream("p1", "1080P", preview = true)
        val complete = stream("c1", "720P")
        assertEquals(complete, DecoderCaps.pick(listOf(preview, complete)))
    }

    @Test
    fun preferredQualityOnlyAsPreviewStillPicksComplete() {
        val preview = stream("p1", "1080P", preview = true)
        val complete = stream("c1", "720P")
        // Completeness beats the quality preference.
        assertEquals(complete, DecoderCaps.pick(listOf(preview, complete), prefer = "1080P"))
    }

    @Test
    fun allPreviewPicksPreviewByOldRule() {
        val first = stream("p1", "720P", preview = true)
        val preferred = stream("p2", "1080P", preview = true)
        assertEquals(first, DecoderCaps.pick(listOf(first, preferred)))
        assertEquals(preferred, DecoderCaps.pick(listOf(first, preferred), prefer = "1080P"))
    }

    @Test
    fun preferredCompleteStillWinsWithinCompleteSubset() {
        val preview = stream("p1", "1080P", preview = true)
        val complete720 = stream("c1", "720P")
        val complete1080 = stream("c2", "1080P")
        assertEquals(
            complete1080,
            DecoderCaps.pick(listOf(preview, complete720, complete1080), prefer = "1080P"),
        )
    }

    @Test
    fun emptyListPicksNull() {
        assertNull(DecoderCaps.pick(emptyList()))
    }

    @Test
    fun qualityTierRecognizesLabelsAndDimensionsWithDimensionsTakingPriority() {
        assertEquals(2160, DecoderCaps.qualityTier(stream("4k", "4K")))
        assertEquals(1440, DecoderCaps.qualityTier(HGStream("2k", null, "https://cdn.example.com/2k", width = 2560, height = 1440)))
        assertEquals(1080, DecoderCaps.qualityTier(HGStream("1080", null, "https://cdn.example.com/1080", width = 1920, height = 1080)))
        assertEquals(720, DecoderCaps.qualityTier(HGStream("720", null, "https://cdn.example.com/720", width = 1280, height = 720)))
        assertEquals(480, DecoderCaps.qualityTier(HGStream("480", null, "https://cdn.example.com/480", width = 854, height = 480)))
        assertEquals(360, DecoderCaps.qualityTier(HGStream("360", null, "https://cdn.example.com/360", width = 640, height = 360)))
        assertEquals(1080, DecoderCaps.qualityTier(HGStream("missing-height", "1080P", "https://cdn.example.com/missing-height", width = 1920, height = 0)))
        assertEquals(0, DecoderCaps.qualityTier(HGStream("missing-height-unknown", null, "https://cdn.example.com/missing-height-unknown", width = 1920, height = 0)))
        assertEquals(0, DecoderCaps.qualityTier(HGStream("missing-width", null, "https://cdn.example.com/missing-width", width = 0, height = 1080)))
        assertEquals(720, DecoderCaps.qualityTier(stream("高清", "高清")))
        assertEquals(1080, DecoderCaps.qualityTier(stream("超清", "超清")))
        assertEquals(480, DecoderCaps.qualityTier(stream("标清", "标清")))
        assertEquals(1080, DecoderCaps.qualityTier(HGStream("dimension-wins", "4K", "https://cdn.example.com/dimension-wins", width = 1920, height = 1080)))
        assertEquals(720, DecoderCaps.qualityTier(HGStream("short-edge", "4K", "https://cdn.example.com/short-edge", width = 3840, height = 720)))
        assertEquals(0, DecoderCaps.qualityTier(HGStream("short-edge-fallback", null, "https://cdn.example.com/short-edge-fallback", width = 0, height = 720)))
    }

    @Test
    fun lowerFallbackUsesHighestTierBelowFailedStream() {
        val failed = HGStream("bad", "2160P", "https://cdn.example.com/bad", width = 3840, height = 2160)
        val low = HGStream("low", "720P", "https://cdn.example.com/low", width = 1280, height = 720)
        val high = HGStream("high", "1440P", "https://cdn.example.com/high", width = 2560, height = 1440)
        assertEquals(high, DecoderCaps.lowerThanFailed(
            listOf(low, high), failed, emptySet(), "series-a", DecoderCaps.DecodeFailureMemory(),
        ))
    }

    @Test
    fun decodeFailureMemoryIsIsolatedBySeriesAndHostAndQuality() {
        val stream = HGStream("4k", "4K", "https://cdn.example.com/4k.m3u8", width = 3840, height = 2160)
        val memory = DecoderCaps.DecodeFailureMemory()
        memory.remember(stream, "series-a")

        assertTrue(memory.contains(stream, "series-a"))
        assertFalse(memory.contains(stream, "series-b"))
        assertNull(memory.failedResolution(stream, "series-b"))
        assertEquals(3840 to 2160, memory.failedResolution(stream, "series-a"))
    }

    @Test
    fun decoderFailureClassificationIncludesMedia3VideoDecoderCodesOnly() {
        val playbackException = androidx.media3.common.PlaybackException::class.java
        val video = androidx.media3.common.C.TRACK_TYPE_VIDEO
        val audio = androidx.media3.common.C.TRACK_TYPE_AUDIO
        listOf(
            "ERROR_CODE_DECODER_INIT_FAILED",
            "ERROR_CODE_DECODER_QUERY_FAILED",
            "ERROR_CODE_DECODING_FAILED",
            "ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES",
            "ERROR_CODE_DECODING_FORMAT_UNSUPPORTED",
            "ERROR_CODE_DECODING_RESOURCES_RECLAIMED",
        ).forEach { name ->
            val errorCode = playbackException.getField(name).getInt(null)
            assertTrue("$name should be a decoder failure", DecoderCaps.isDecoderError(errorCode))
            assertTrue("$name with video renderer should be video evidence", DecoderCaps.isVideoDecoderError(errorCode, video))
            assertFalse("$name with audio renderer must not be video evidence", DecoderCaps.isVideoDecoderError(errorCode, audio))
            assertFalse("$name without renderer evidence must not be video evidence", DecoderCaps.isVideoDecoderError(errorCode, null))
        }
        assertFalse(DecoderCaps.isDecoderError(playbackException.getField("ERROR_CODE_AUDIO_TRACK_INIT_FAILED").getInt(null)))
        assertFalse(DecoderCaps.isDecoderError(playbackException.getField("ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED").getInt(null)))
        assertFalse(DecoderCaps.isVideoDecoderError(playbackException.getField("ERROR_CODE_AUDIO_TRACK_INIT_FAILED").getInt(null), video))
        val decoderCode = playbackException.getField("ERROR_CODE_DECODING_FAILED").getInt(null)
        assertTrue(DecoderCaps.isVideoDecoderError(decoderCode, androidx.media3.common.C.TRACK_TYPE_VIDEO))
        assertFalse(DecoderCaps.isVideoDecoderError(decoderCode, androidx.media3.common.C.TRACK_TYPE_AUDIO))
        assertFalse(DecoderCaps.isVideoDecoderError(decoderCode, null))
    }

    @Test
    fun decodeFailureMemoryIsIsolatedBySourceHostAndTier() {
        val memory = DecoderCaps.DecodeFailureMemory()
        val bad = HGStream("s1", "1080P", "https://cdn-a.example/one.m3u8")
        memory.remember(bad, "source-a")
        assertTrue(memory.contains(bad, "source-a"))
        assertFalse(memory.contains(bad, "source-b"))
        assertFalse(memory.contains(bad.copy(url = "https://cdn-b.example/one.m3u8"), "source-a"))
        assertFalse(memory.contains(bad.copy(quality = "720P"), "source-a"))
    }

}
