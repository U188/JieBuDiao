package com.iduanju.jiebudiao.ui.player

import com.iduanju.jiebudiao.core.hongguo.HGStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
