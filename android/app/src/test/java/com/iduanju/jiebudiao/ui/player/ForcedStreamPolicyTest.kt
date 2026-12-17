package com.iduanju.jiebudiao.ui.player

import com.iduanju.jiebudiao.core.hongguo.HGStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForcedStreamPolicyTest {
    @Test
    fun sameStreamIdPrefersExactUrlAndNeverReturnsTriedAlternateUrlDuringFailover() {
        val failed = HGStream("shared", "1080p", "https://cdn.example/failed.m3u8")
        val replacement = HGStream("shared", "1080p", "https://cdn.example/replacement.m3u8")
        val tried = setOf(RecoveryIdentity("ep", 0, failed.streamId, failed.url))

        assertEquals(
            replacement,
            ForcedStreamPolicy.select(listOf(failed, replacement), replacement),
        )
        assertNull(ForcedStreamPolicy.select(listOf(replacement), failed, tried, "ep", 0))
        assertEquals(replacement, ForcedStreamPolicy.select(listOf(failed, replacement), replacement, tried, "ep", 0))
        assertNull(ForcedStreamPolicy.select(listOf(failed), replacement, tried, "ep", 0))
    }

    @Test
    fun explicitReconnectMaySelectTriedExactIdentity() {
        val stream = HGStream("same", "1080p", "https://cdn.example/video.m3u8")
        val tried = setOf(RecoveryIdentity("ep", 0, stream.streamId, stream.url))

        assertEquals(stream, ForcedStreamPolicy.select(listOf(stream), stream, tried, "ep", 0, allowTriedIdentity = true))
        assertNull(ForcedStreamPolicy.select(listOf(stream), stream, tried, "ep", 0))
    }

    @Test
    fun explicitRefreshMaySelectFreshUrlForReusedStreamId() {
        val old = HGStream("same", "1080p", "https://cdn.example/old.m3u8")
        val fresh = old.copy(url = "https://cdn.example/fresh.m3u8")
        val tried = setOf(RecoveryIdentity("ep", 0, old.streamId, old.url))

        assertNull(ForcedStreamPolicy.select(listOf(fresh), old, tried, "ep", 0))
        assertEquals(
            fresh,
            ForcedStreamPolicy.select(listOf(fresh), old, tried, "ep", 0, allowFreshUrlForSameId = true),
        )
    }

    @Test
    fun qualityFallbackRequiresUniqueUntriedMatch() {
        val requested = HGStream("old", "720p", "https://cdn.example/requested.m3u8")
        val sameQualityA = HGStream("a", "720p", "https://cdn.example/a.m3u8")
        val sameQualityB = HGStream("b", "720p", "https://cdn.example/b.m3u8")

        assertNull(ForcedStreamPolicy.select(listOf(sameQualityA, sameQualityB), requested))
        assertEquals(sameQualityA, ForcedStreamPolicy.select(listOf(sameQualityA), requested))
    }
}
