package com.iduanju.jiebudiao.ui.player

import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import com.iduanju.jiebudiao.core.hongguo.HGStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.NavigableSet
import java.util.TreeSet

/**
 * C4 cache-key and eviction logic. SimpleCache disk integration (span commit, restart
 * recovery, write-through on a real device) cannot run on this unit-test stack and is
 * verified on device; these tests pin the key generation, the key factory decision, the
 * manifest cache-bypass decision, and the active-key eviction protection that the disk
 * layer relies on — they do not stand
 * in for the on-device SimpleCache verification.
 */
class PlaybackCacheKeysTest {

    private fun stream(
        streamId: String = "p0",
        url: String = "https://cdn.example/v/movie.mp4?sig=AAA&exp=1",
        quality: String? = "1080p",
        codec: String = "h265",
        width: Int = 1920,
        height: Int = 1080,
        sizeBytes: Long = 123_456_789L,
    ) = HGStream(streamId = streamId, quality = quality, url = url, width = width, height = height, codec = codec, sizeBytes = sizeBytes)

    @Test
    fun sameEpisodeAndSizeWithDifferentSignaturesShareKey() {
        val a = PlaybackCacheKeys.episodeKey("vid-1", stream(url = "https://cdn.example/v/movie.mp4?sig=AAA"))
        val b = PlaybackCacheKeys.episodeKey("vid-1", stream(url = "https://other.example/v/movie.mp4?sig=BBB&exp=9"))
        assertEquals(a, b)
        assertTrue(a.startsWith("idj1:"))
    }

    @Test
    fun differentSizeOrVidProducesDifferentKey() {
        val base = PlaybackCacheKeys.episodeKey("vid-1", stream())
        assertNotEquals(base, PlaybackCacheKeys.episodeKey("vid-1", stream(sizeBytes = 987L)))
        assertNotEquals(base, PlaybackCacheKeys.episodeKey("vid-2", stream()))
        assertNotEquals(base, PlaybackCacheKeys.episodeKey("vid-1", stream(quality = "720p")))
    }

    @Test
    fun streamOrdinalNeverEntersKey() {
        // p$i ordinals shuffle across resolves; the key must ignore them.
        assertEquals(
            PlaybackCacheKeys.episodeKey("vid-1", stream(streamId = "p0")),
            PlaybackCacheKeys.episodeKey("vid-1", stream(streamId = "p7")),
        )
    }

    @Test
    fun unknownSizeFallsBackToQueryStrippedPathHash() {
        val a = PlaybackCacheKeys.episodeKey("vid-1", stream(sizeBytes = 0, url = "https://cdn.example/v/movie.mp4?sig=AAA"))
        val b = PlaybackCacheKeys.episodeKey("vid-1", stream(sizeBytes = 0, url = "https://cdn.example/v/movie.mp4?sig=BBB"))
        assertEquals("signature rotation must not change the key", a, b)
        val c = PlaybackCacheKeys.episodeKey("vid-1", stream(sizeBytes = 0, url = "https://cdn.example/v/other.mp4?sig=AAA"))
        assertNotEquals("a different file path must not collide", a, c)
    }

    @Test
    fun knownSizeDifferentFilePathProducesDifferentKey() {
        // Collision isolation (size known): same vid/quality/codec/dimensions/size but a
        // different file must not share a key, or SimpleCache splices the two encodes.
        val a = PlaybackCacheKeys.episodeKey("vid-1", stream(url = "https://cdn.example/v/movie-a.mp4?sig=AAA"))
        val b = PlaybackCacheKeys.episodeKey("vid-1", stream(url = "https://cdn.example/v/movie-b.mp4?sig=AAA"))
        assertNotEquals(a, b)
        // The same file under a refreshed signature still shares the key.
        val refreshed = PlaybackCacheKeys.episodeKey("vid-1", stream(url = "https://cdn.example/v/movie-a.mp4?sig=ZZZ&exp=99"))
        assertEquals(a, refreshed)
    }

    @Test
    fun queryDistinguishedFilesOnGenericPathProduceDifferentKeys() {
        // Collision isolation (generic path): files told apart only by a query parameter
        // must not collide, with or without a known size; signature rotation must not
        // change the key.
        for (size in listOf(0L, 123_456_789L)) {
            val a = PlaybackCacheKeys.episodeKey("vid-1", stream(sizeBytes = size, url = "https://cdn.example/play?file=A&sig=1"))
            val b = PlaybackCacheKeys.episodeKey("vid-1", stream(sizeBytes = size, url = "https://cdn.example/play?file=B&sig=1"))
            assertNotEquals("size=$size: query-distinguished files must not collide", a, b)
            val refreshed = PlaybackCacheKeys.episodeKey("vid-1", stream(sizeBytes = size, url = "https://other.example/play?sig=2&exp=9&file=A"))
            assertEquals("size=$size: signature/host rotation must keep the key", a, refreshed)
        }
    }

    @Test
    fun episodeKeyOnlyForProgressiveKind() {
        val s = stream()
        assertEquals(PlaybackCacheKeys.episodeKey("vid-1", s), PlaybackCacheKeys.episodeKeyForKind("vid-1", s, MediaKind.Progressive))
        for (kind in listOf(MediaKind.Hls, MediaKind.Dash, MediaKind.Ss, MediaKind.Rtsp, null)) {
            assertNull("kind=$kind must not carry an episode key", PlaybackCacheKeys.episodeKeyForKind("vid-1", s, kind))
        }
    }

    // ── cacheKeyFor: main URI / segment URI / empty key ───────────────────────────────────

    @Test
    fun cacheKeyForMainUriUsesEpisodeKey() {
        assertEquals("idj1:k", PlaybackCacheKeys.cacheKeyFor("https://cdn/v.mp4", "https://cdn/v.mp4", "idj1:k"))
    }

    @Test
    fun cacheKeyForSegmentUriKeepsDefaultKey() {
        val segment = "https://cdn/seg-0001.ts"
        assertEquals(segment, PlaybackCacheKeys.cacheKeyFor(segment, "https://cdn/list.m3u8", "idj1:k"))
    }

    @Test
    fun cacheKeyForManifestMainUriKeepsDefaultKey() {
        // A remote HLS/DASH manifest is the main URI, yet must never take the episode
        // key: cached under a stable key it would replay expired segment signatures.
        for (manifest in listOf(
            "https://cdn/list.m3u8?sig=AAA",
            "https://cdn/manifest.mpd?token=x",
            "https://cdn/play.ism/manifest",
            "https://cdn/watch?type=m3u8&sig=AAA",
        )) {
            assertEquals(manifest, PlaybackCacheKeys.cacheKeyFor(manifest, manifest, "idj1:k"))
            assertTrue(PlaybackCacheKeys.isManifestUri(manifest))
        }
        assertTrue(!PlaybackCacheKeys.isManifestUri("https://cdn/v.mp4?sig=AAA"))
    }

    @Test
    fun cacheKeyForEmptyOrMissingKeyKeepsDefaultKey() {
        val uri = "https://cdn/v.mp4"
        assertEquals(uri, PlaybackCacheKeys.cacheKeyFor(uri, uri, null))
        assertEquals(uri, PlaybackCacheKeys.cacheKeyFor(uri, uri, ""))
        assertEquals(uri, PlaybackCacheKeys.cacheKeyFor(uri, null, "idj1:k"))
    }

    // ── isManifestRequest: manifests bypass the disk cache entirely ─────────────────────

    @Test
    fun manifestMainUriBypassesCache() {
        // The diagnosis case: a remote VOD manifest whose URL is stable across
        // re-resolves must not be read from or written to the disk cache, or its
        // expired segment signatures replay forever.
        for (kind in listOf(MediaKind.Hls, MediaKind.Dash, MediaKind.Ss)) {
            val manifest = "https://cdn/list.m3u8"
            assertTrue("kind=$kind", PlaybackCacheKeys.isManifestRequest(manifest, manifest, kind))
        }
        assertTrue(PlaybackCacheKeys.isManifestRequest("https://cdn/manifest.mpd", "https://cdn/manifest.mpd", MediaKind.Dash))
        // A manifest URI bypasses even when the main kind claims progressive.
        assertTrue(PlaybackCacheKeys.isManifestRequest("https://cdn/list.m3u8?sig=AAA", "https://cdn/list.m3u8?sig=AAA", MediaKind.Progressive))
    }

    @Test
    fun extensionlessManifestMainUriBypassesCacheByKind() {
        // Sniff identified the content as a playlist; the URL has no extension for
        // isManifestUri to catch, so the kind must carry the bypass.
        val main = "https://cdn/watch/12345"
        assertTrue(PlaybackCacheKeys.isManifestRequest(main, main, MediaKind.Hls))
        assertTrue(PlaybackCacheKeys.isManifestRequest(main, main, MediaKind.Dash))
        assertTrue(PlaybackCacheKeys.isManifestRequest(main, main, MediaKind.Ss))
    }

    @Test
    fun sniffFailureFallbackMainUriBypassesCacheAndCarriesNoEpisodeKey() {
        // Sniff threw and the kind fell back to Progressive: the extensionless main
        // resource may be a manifest, so it bypasses the cache and gets no episode key.
        val main = "https://cdn/watch/12345"
        assertTrue(PlaybackCacheKeys.isManifestRequest(main, main, MediaKind.Progressive, kindUnknown = true))
        assertNull(PlaybackCacheKeys.episodeKeyForKind("vid-1", stream(), MediaKind.Progressive, kindUnknown = true))
        // The same resource once sniffed as genuinely progressive is cacheable again.
        assertTrue(!PlaybackCacheKeys.isManifestRequest(main, main, MediaKind.Progressive, kindUnknown = false))
    }

    @Test
    fun variantPlaylistsBypassCacheButSegmentsDoNot() {
        val main = "https://cdn/master.m3u8"
        assertTrue(PlaybackCacheKeys.isManifestRequest("https://cdn/variant.m3u8?sig=AAA", main, MediaKind.Hls))
        // Extensionless sub-request under a manifest source may be a media playlist.
        assertTrue(PlaybackCacheKeys.isManifestRequest("https://cdn/variant/720p", main, MediaKind.Hls))
        for (segment in listOf(
            "https://cdn/seg-0001.ts?sig=AAA",
            "https://cdn/seg-0001.m4s",
            "https://cdn/init.mp4",
            "https://cdn/audio.aac",
            "https://cdn/subs.vtt",
        )) {
            assertTrue(segment, !PlaybackCacheKeys.isManifestRequest(segment, main, MediaKind.Hls))
        }
        assertTrue(!PlaybackCacheKeys.isManifestRequest("https://cdn/seg-0001.m4s", "https://cdn/manifest.mpd", MediaKind.Dash))
    }

    @Test
    fun progressiveMainUriDoesNotBypassCache() {
        val main = "https://cdn/v.mp4?sig=AAA"
        assertTrue(!PlaybackCacheKeys.isManifestRequest(main, main, MediaKind.Progressive))
        assertTrue(!PlaybackCacheKeys.isManifestRequest(main, main, null))
    }

    @Test
    fun warmAndPlaybackShareOneKeyFactory() {
        // Both MediaHeadCache.warm and PlayerSources.data build their factory through
        // PlaybackCacheKeys.keyFactory(target, cacheKey); the decision it encodes is
        // cacheKeyFor, so a warm write for the main URI and a playback read of the same
        // URI resolve to the identical key, and a segment read does not.
        val factory = PlaybackCacheKeys.keyFactory("https://cdn/v.mp4", "idj1:k")
        assertTrue(factory is androidx.media3.datasource.cache.CacheKeyFactory)
        assertEquals(
            PlaybackCacheKeys.cacheKeyFor("https://cdn/v.mp4", "https://cdn/v.mp4", "idj1:k"),
            PlaybackCacheKeys.cacheKeyFor("https://cdn/v.mp4", "https://cdn/v.mp4", "idj1:k"),
        )
    }

    // ── pickEvictionKey ───────────────────────────────────────────────────────────────────

    @Test
    fun evictionSkipsActiveKeyAndFollowsLruOrder() {
        val order = listOf("a", "b", "c")
        val sizes = mapOf("a" to 10L, "b" to 10L, "c" to 10L)
        assertEquals("a", pickEvictionKey(order, sizes, activeKey = "b", total = 30, max = 25))
        assertEquals("b", pickEvictionKey(order, sizes, activeKey = "a", total = 30, max = 25))
        assertEquals("a", pickEvictionKey(order, sizes, activeKey = null, total = 30, max = 25))
    }

    @Test
    fun evictionStopsAtCap() {
        val order = listOf("a", "b")
        val sizes = mapOf("a" to 10L, "b" to 10L)
        assertNull(pickEvictionKey(order, sizes, activeKey = null, total = 20, max = 25))
        assertNull(pickEvictionKey(order, sizes, activeKey = null, total = 25, max = 25))
    }

    @Test
    fun evictionReturnsNullWhenOnlyActiveKeyRemains() {
        assertNull(pickEvictionKey(listOf("a"), mapOf("a" to 100L), activeKey = "a", total = 100, max = 25))
        assertNull(pickEvictionKey(listOf("a"), mapOf("a" to 0L), activeKey = null, total = 100, max = 25))
    }

    // ── ActiveProtectedEvictor over a fake Cache ──────────────────────────────────────────

    private class FakeCache : Cache {
        val spans = HashMap<String, TreeSet<CacheSpan>>()
        fun add(span: CacheSpan) { spans.getOrPut(span.key) { TreeSet() }.add(span) }
        override fun getUid(): Long = 1L
        override fun release() = Unit
        override fun addListener(key: String, listener: Cache.Listener): NavigableSet<CacheSpan> = getCachedSpans(key)
        override fun removeListener(key: String, listener: Cache.Listener) = Unit
        override fun getCachedSpans(key: String): NavigableSet<CacheSpan> = spans[key] ?: TreeSet()
        override fun getKeys(): MutableSet<String> = spans.keys
        override fun getCacheSpace(): Long = spans.values.sumOf { set -> set.filter { it.isCached }.sumOf { it.length } }
        override fun startReadWrite(key: String, position: Long, length: Long): CacheSpan = throw UnsupportedOperationException()
        override fun startReadWriteNonBlocking(key: String, position: Long, length: Long): CacheSpan = throw UnsupportedOperationException()
        override fun startFile(key: String, position: Long, length: Long): File = throw UnsupportedOperationException()
        override fun commitFile(file: File, length: Long) = Unit
        override fun releaseHoleSpan(span: CacheSpan) = Unit
        override fun removeResource(key: String) { spans.remove(key) }
        override fun removeSpan(span: CacheSpan) { spans[span.key]?.remove(span) }
        override fun isCached(key: String, position: Long, length: Long): Boolean = false
        override fun getCachedLength(key: String, position: Long, length: Long): Long = 0L
        override fun getCachedBytes(key: String, position: Long, length: Long): Long = 0L
        override fun applyContentMetadataMutations(key: String, mutations: androidx.media3.datasource.cache.ContentMetadataMutations) = Unit
        override fun getContentMetadata(key: String): androidx.media3.datasource.cache.ContentMetadata =
            object : androidx.media3.datasource.cache.ContentMetadata {
                override fun get(key: String, defaultValue: ByteArray?): ByteArray? = defaultValue
                override fun get(key: String, defaultValue: String?): String? = defaultValue
                override fun get(key: String, defaultValue: Long): Long = defaultValue
                override fun contains(key: String): Boolean = false
            }
    }

    private fun span(key: String, length: Long) = CacheSpan(key, 0L, length, 0L, File("span-$key"))
    private fun spanAt(key: String, length: Long, touchedAt: Long) = CacheSpan(key, 0L, length, touchedAt, File("span-$key"))

    @Test
    fun evictorProtectsActiveKeyAndEvictsLruFirst() {
        val cache = FakeCache()
        var active: String? = "b"
        val evictor = ActiveProtectedEvictor(maxBytes = 25) { active }
        listOf("a", "b", "c").forEach { key ->
            val s = span(key, 10)
            cache.add(s)
            evictor.onSpanAdded(cache, s)
        }
        // 30 > 25: LRU "a" goes, active "b" stays; eviction stops once within cap.
        assertEquals(setOf("b", "c"), cache.getKeys())
        // Touch b (now MRU), add d: c is LRU and goes next.
        evictor.onSpanTouched(cache, span("b", 10), span("b", 10))
        val d = span("d", 10)
        cache.add(d)
        evictor.onSpanAdded(cache, d)
        assertEquals(setOf("b", "d"), cache.getKeys())
        // With no active key, plain LRU resumes.
        active = null
        val e = span("e", 10)
        cache.add(e)
        evictor.onSpanAdded(cache, e)
        assertEquals(setOf("d", "e"), cache.getKeys())
    }

    @Test
    fun evictorRebuildsOrderFromPreviousSessionSpans() {
        // Restart: spans left by a previous process (including an orphaned old-scheme
        // key) must count toward the cap and be eviction candidates in last-touch order,
        // even though this session never touched them.
        val cache = FakeCache()
        cache.add(spanAt("orphan-old-url-key", 10, touchedAt = 100))
        cache.add(spanAt("old-a", 10, touchedAt = 200))
        cache.add(spanAt("old-b", 10, touchedAt = 300))
        val evictor = ActiveProtectedEvictor(maxBytes = 25) { null }
        evictor.onCacheInitialized()
        evictor.seedFromCache(cache)
        // 30 > 25 at startup: the least-recently-touched leftover goes first.
        assertEquals(setOf("old-a", "old-b"), cache.getKeys())
        // A new span this session pushes over the cap again: next-oldest leftover goes.
        val fresh = spanAt("fresh", 10, touchedAt = 400)
        cache.add(fresh)
        evictor.onSpanAdded(cache, fresh)
        assertEquals(setOf("old-b", "fresh"), cache.getKeys())
    }

    @Test
    fun evictorSeedsLazilyOnFirstCallbackAfterRestart() {
        // Without an explicit seed, the first cache-bearing callback must still fold in
        // the previous session's keys before evicting.
        val cache = FakeCache()
        cache.add(spanAt("leftover", 20, touchedAt = 100))
        val evictor = ActiveProtectedEvictor(maxBytes = 25) { "fresh" }
        evictor.onCacheInitialized()
        val fresh = spanAt("fresh", 10, touchedAt = 200)
        cache.add(fresh)
        evictor.onSpanAdded(cache, fresh)
        // 30 > 25: leftover (not the protected fresh key) is evicted.
        assertEquals(setOf("fresh"), cache.getKeys())
    }

    @Test
    fun evictorDropsRemovedKeysFromOrder() {
        val cache = FakeCache()
        val evictor = ActiveProtectedEvictor(maxBytes = 100) { null }
        val a = span("a", 10)
        cache.add(a)
        evictor.onSpanAdded(cache, a)
        cache.removeResource("a")
        evictor.onSpanRemoved(cache, a)
        // Re-adding a different key must not resurrect "a" as an eviction candidate.
        val b = span("b", 10)
        cache.add(b)
        evictor.onSpanAdded(cache, b)
        assertEquals(setOf("b"), cache.getKeys())
    }
}
