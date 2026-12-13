package com.iduanju.jiebudiao.ui.player

import com.iduanju.jiebudiao.core.hongguo.HGStreamKind
import com.iduanju.jiebudiao.core.plugin.StreamFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * H2 seam: values written by [StreamFormat.map] must be consumed by [MediaKinds.guess]
 * (its byMime step), and a mapping that returns null must leave guess on its existing
 * extension / sniff fallback. EpisodeCache.open treats guess == null as "sniff now"
 * (sniffed = kind == null), so a null guess here is exactly "sniff not skipped".
 */
class MediaKindsFormatMappingTest {

    private val plain = "https://cdn.example.com/play/123"

    private fun map(raw: String?, kind: HGStreamKind, url: String = plain, inline: Boolean = false) =
        StreamFormat.map(raw, kind, url, inline)

    /** The real chain: plugin format -> StreamFormat.map -> HGStream.format -> guess(url, format, kind). */
    private fun chainedGuess(raw: String?, kind: HGStreamKind, url: String = plain, inline: Boolean = false): MediaKind? =
        MediaKinds.guess(url, map(raw, kind, url, inline), kind)

    @Test
    fun mappedValuesAreConsumedByGuess() {
        // hls: map requires kind=hls, and guess short-circuits kind=hls before byMime,
        // so also prove the stored value itself is consumed with no kind hint.
        assertEquals("hls", map("m3u8", HGStreamKind.hls))
        assertEquals(MediaKind.Hls, MediaKinds.guess(plain, "hls", null))
        assertEquals(MediaKind.Hls, chainedGuess("m3u8", HGStreamKind.hls))
        assertEquals(MediaKind.Hls, chainedGuess("hls", HGStreamKind.hls))

        assertEquals("dash", map("mpd", HGStreamKind.mp4Clear))
        assertEquals(MediaKind.Dash, MediaKinds.guess(plain, "dash", null))
        assertEquals(MediaKind.Dash, chainedGuess("mpd", HGStreamKind.mp4Clear))
        assertEquals(MediaKind.Dash, chainedGuess("dash", HGStreamKind.mp4Cenc))

        assertEquals(MediaKind.Progressive, chainedGuess("mp4", HGStreamKind.mp4Clear))
        assertEquals(MediaKind.Progressive, chainedGuess("mkv", HGStreamKind.mp4Clear))
        assertEquals(MediaKind.Progressive, chainedGuess("mp4", HGStreamKind.mp4Cenc))
    }

    @Test
    fun aviIsStoredAsMimeNotBareName() {
        val mapped = map("avi", HGStreamKind.mp4Clear)
        assertEquals("video/x-msvideo", mapped)
        assertNotEquals("avi", mapped)
        assertEquals(MediaKind.Progressive, MediaKinds.guess(plain, mapped, HGStreamKind.mp4Clear))
        // Why the bare name must not be written: byMime does not consume "avi",
        // so a bare write would fall through to extension/sniff instead of Progressive.
        assertNull(MediaKinds.guess(plain, "avi", null))
    }

    @Test
    fun everyWhitelistValueIsConsumed() {
        val progressive = listOf(
            "mp4", "mkv", "flv", "ts", "m2ts", "mts", "avi", "mov", "webm",
            "m4v", "f4v", "mpg", "mpeg", "vob", "3gp", "wmv",
            "mp3", "m4a", "aac", "flac", "ogg", "opus", "wav",
        )
        for (raw in progressive) {
            val mapped = map(raw, HGStreamKind.mp4Clear)
            assertNotNull(raw, mapped)
            assertEquals(raw, MediaKind.Progressive, MediaKinds.guess(plain, mapped, null))
            assertEquals(raw, MediaKind.Progressive, chainedGuess(raw, HGStreamKind.mp4Clear))
        }
        for (raw in listOf("hls", "m3u8")) {
            assertEquals(raw, MediaKind.Hls, MediaKinds.guess(plain, map(raw, HGStreamKind.hls), null))
        }
        for (raw in listOf("dash", "mpd")) {
            assertEquals(raw, MediaKind.Dash, MediaKinds.guess(plain, map(raw, HGStreamKind.mp4Clear), null))
        }
    }

    @Test
    fun mislabelConflictingWithExtensionFallsBackToExtension() {
        // Declared mp4 but the path is an HLS playlist: map refuses, extension decides.
        val m3u8 = "https://cdn.example.com/a/index.m3u8"
        assertNull(map("mp4", HGStreamKind.mp4Clear, m3u8))
        assertEquals(MediaKind.Hls, chainedGuess("mp4", HGStreamKind.mp4Clear, m3u8))

        val mp4 = "https://cdn.example.com/a/movie.mp4"
        assertNull(map("dash", HGStreamKind.mp4Clear, mp4))
        assertEquals(MediaKind.Progressive, chainedGuess("dash", HGStreamKind.mp4Clear, mp4))

        val mpd = "https://cdn.example.com/a/manifest.mpd"
        assertNull(map("mp4", HGStreamKind.mp4Clear, mpd))
        assertEquals(MediaKind.Dash, chainedGuess("mp4", HGStreamKind.mp4Clear, mpd))

        // Kind-family conflict on a progressive kind: extension still decides.
        assertNull(map("hls", HGStreamKind.mp4Clear, mp4))
        assertEquals(MediaKind.Progressive, chainedGuess("hls", HGStreamKind.mp4Clear, mp4))

        // Same family under another extension is not a conflict: the hint stands.
        assertEquals("mp4", map("mp4", HGStreamKind.mp4Clear, "https://cdn.example.com/a/movie.mkv"))
        assertEquals(MediaKind.Progressive, chainedGuess("mp4", HGStreamKind.mp4Clear, "https://cdn.example.com/a/movie.mkv"))
    }

    @Test
    fun mislabelWithoutExtensionLeavesGuessNullForSniff() {
        // Kind conflict, no extension to fall back on: guess null -> EpisodeCache sniffs.
        assertNull(map("hls", HGStreamKind.mp4Clear))
        assertNull(chainedGuess("hls", HGStreamKind.mp4Clear))
        // Progressive hint on an HLS kind: refused, and kind=hls decides in guess.
        assertNull(map("mp4", HGStreamKind.hls))
        assertEquals(MediaKind.Hls, chainedGuess("mp4", HGStreamKind.hls))
        // Inline playlist is HLS by construction: non-HLS hint refused, kind=hls decides.
        assertNull(map("mp4", HGStreamKind.hls, plain, inline = true))
        assertEquals(MediaKind.Hls, chainedGuess("mp4", HGStreamKind.hls, plain, inline = true))
    }

    @Test
    fun unknownFormatLeavesSniffReachable() {
        for (raw in listOf("rmvb", "xyz", "video/mp4")) {
            assertNull(raw, map(raw, HGStreamKind.mp4Clear))
            assertNull(raw, chainedGuess(raw, HGStreamKind.mp4Clear))
        }
        assertNull(map(null, HGStreamKind.mp4Clear))
        assertNull(chainedGuess(null, HGStreamKind.mp4Clear))
        assertNull(map("cenc", HGStreamKind.mp4Cenc))
        assertNull(chainedGuess("cenc", HGStreamKind.mp4Cenc))
        // Even an unmapped unknown value reaching guess directly cannot skip sniff:
        // byMime misses, extension/query miss, result null.
        assertNull(MediaKinds.guess(plain, "xyz", null))
        assertNull(MediaKinds.guess(plain, "application/octet-stream", null))
        // Unknown format with a known extension: extension still resolves without sniff.
        assertEquals(
            MediaKind.Progressive,
            chainedGuess("xyz", HGStreamKind.mp4Clear, "https://cdn.example.com/a/movie.mp4"),
        )
    }

    @Test
    fun pluginM3u8AliasReachesGuessWithoutSniff() {
        // Full real chain with kind derived the way PluginVideo.resolve derives it:
        // format=m3u8 on an extensionless URL must write "hls" and resolve to Hls,
        // so EpisodeCache never sniffs (and a failed sniff cannot strand playback).
        for (raw in listOf("m3u8", "M3U8", "hls", "HLS")) {
            val kind = StreamFormat.deriveKind(raw, plain, hasInlineManifest = false, hasKey = false)
            assertEquals(raw, HGStreamKind.hls, kind)
            assertEquals(raw, "hls", map(raw, kind))
            assertEquals(raw, MediaKind.Hls, chainedGuess(raw, kind))
        }
    }

    @Test
    fun phpDataQueryM3u8WithHlsFormatIsHls() {
        // 咕噜-style address: the playlist name lives in the query (php?data=...xfy.m3u8),
        // not the path. With format=hls it must resolve to Hls, not be filtered out.
        val url = "https://cdn.example.com/play.php?data=abc123xfy.m3u8"
        assertEquals(MediaKind.Hls, MediaKinds.guess(url, "hls", null))
        assertEquals(MediaKind.Hls, chainedGuess("hls", HGStreamKind.hls, url))
    }

    @Test
    fun mappedHintKeepsForceSniffFallbackArmed() {
        // PlayerSession's parse-failure fallback (PARSING_CONTAINER_UNSUPPORTED /
        // PARSING_MANIFEST_MALFORMED / PARSING_CONTAINER_MALFORMED -> load(forceSniff=true))
        // fires when the first load was not sniffed and not encrypted. EpisodeCache.open
        // sets sniffed = (guess == null), so a mapped hint that guess consumes keeps
        // sniffed=false and the fallback armed even if the real container differs.
        assertNotNull(chainedGuess("mp4", HGStreamKind.mp4Clear))
        assertEquals(MediaKind.Progressive, chainedGuess("mp4", HGStreamKind.mp4Clear))
        assertEquals(MediaKind.Dash, chainedGuess("dash", HGStreamKind.mp4Clear))
        assertEquals(MediaKind.Hls, chainedGuess("hls", HGStreamKind.hls))
        // Contrast: no mapping and no extension -> first load already sniffs
        // (sniffed=true), so the fallback correctly does not re-enter.
        assertNull(chainedGuess("xyz", HGStreamKind.mp4Clear))
    }
}
