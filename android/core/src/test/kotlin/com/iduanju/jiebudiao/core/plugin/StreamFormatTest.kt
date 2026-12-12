package com.iduanju.jiebudiao.core.plugin

import com.iduanju.jiebudiao.core.hongguo.HGStream
import com.iduanju.jiebudiao.core.hongguo.HGStreamKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamFormatTest {

    private val plain = "https://cdn.example.com/play/123"

    private fun map(raw: String?, kind: HGStreamKind, url: String = plain, inline: Boolean = false) =
        StreamFormat.map(raw, kind, url, inline)

    @Test fun hlsFamilyMapsToHls() {
        assertEquals("hls", map("HLS", HGStreamKind.hls))
        assertEquals("hls", map("hls", HGStreamKind.hls))
        assertEquals("hls", map("m3u8", HGStreamKind.hls))
        assertEquals("hls", map("M3U8", HGStreamKind.hls, "https://cdn.example.com/a/index.m3u8?token=1"))
    }

    @Test fun dashFamilyMapsToDash() {
        assertEquals("dash", map("DASH", HGStreamKind.mp4Clear))
        assertEquals("dash", map("dash", HGStreamKind.mp4Clear))
        assertEquals("dash", map("mpd", HGStreamKind.mp4Clear, "https://cdn.example.com/a/manifest.mpd"))
        assertEquals("dash", map("mpd", HGStreamKind.mp4Cenc))
    }

    @Test fun progressiveContainersMap() {
        assertEquals("mp4", map("MP4", HGStreamKind.mp4Clear))
        assertEquals("mp4", map("mp4", HGStreamKind.mp4Cenc))
        assertEquals("mkv", map("MKV", HGStreamKind.mp4Clear))
        assertEquals("video/x-msvideo", map("avi", HGStreamKind.mp4Clear))
        assertEquals("flv", map("flv", HGStreamKind.mp4Clear))
        assertEquals("ts", map("ts", HGStreamKind.mp4Clear))
    }

    @Test fun fullWhitelistTable() {
        val progressive = mapOf(
            "mp4" to "mp4", "mkv" to "mkv", "flv" to "flv", "ts" to "ts",
            "m2ts" to "video/mp2t", "mts" to "video/mp2t", "avi" to "video/x-msvideo",
            "mov" to "video/quicktime", "webm" to "video/webm",
            "m4v" to "video/mp4", "f4v" to "video/mp4",
            "mpg" to "video/mpeg", "mpeg" to "video/mpeg", "vob" to "video/mpeg",
            "3gp" to "video/3gpp", "wmv" to "video/x-ms-wmv",
            "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "aac" to "audio/aac",
            "flac" to "audio/flac", "ogg" to "audio/ogg", "opus" to "audio/opus", "wav" to "audio/wav",
        )
        for ((raw, expected) in progressive) {
            assertEquals(raw, expected, map(raw, HGStreamKind.mp4Clear))
        }
    }

    @Test fun unknownAndMissingLeaveUnset() {
        assertNull(map("rmvb", HGStreamKind.mp4Clear))
        assertNull(map("xyz", HGStreamKind.mp4Clear))
        assertNull(map(null, HGStreamKind.mp4Clear))
        assertNull(map("", HGStreamKind.mp4Clear))
        assertNull(map("   ", HGStreamKind.hls))
        // A plugin-declared MIME string is not a whitelisted container name.
        assertNull(map("video/mp4", HGStreamKind.mp4Clear))
    }

    @Test fun cencLeavesUnset() {
        assertNull(map("cenc", HGStreamKind.mp4Cenc))
        assertNull(map("CENC", HGStreamKind.mp4Cenc))
        assertNull(map(" cenc ", HGStreamKind.mp4Clear))
    }

    @Test fun kindFamilyConflictLeavesUnset() {
        assertNull(map("hls", HGStreamKind.mp4Clear))
        assertNull(map("m3u8", HGStreamKind.mp4Cenc))
        assertNull(map("mp4", HGStreamKind.hls))
        assertNull(map("mkv", HGStreamKind.hls))
        assertNull(map("dash", HGStreamKind.hls))
        assertNull(map("mpd", HGStreamKind.hls))
    }

    @Test fun urlExtensionFamilyConflictLeavesUnset() {
        assertNull(map("mp4", HGStreamKind.mp4Clear, "https://cdn.example.com/a/index.m3u8"))
        assertNull(map("hls", HGStreamKind.hls, "https://cdn.example.com/a/movie.mp4"))
        assertNull(map("dash", HGStreamKind.mp4Clear, "https://cdn.example.com/a/movie.mp4"))
        assertNull(map("mp4", HGStreamKind.mp4Clear, "https://cdn.example.com/a/manifest.mpd"))
        assertNull(map("mp4", HGStreamKind.mp4Clear, "https://cdn.example.com/a/movie.ism/Manifest"))
        // Same family under a different extension is not a conflict.
        assertEquals("mp4", map("mp4", HGStreamKind.mp4Clear, "https://cdn.example.com/a/movie.mkv"))
        assertEquals("video/mp4", map("m4v", HGStreamKind.mp4Clear, "https://cdn.example.com/a/movie.mp4"))
        // Query text does not count as the path extension.
        assertEquals("mp4", map("mp4", HGStreamKind.mp4Clear, "https://cdn.example.com/a/movie.mp4?next=.m3u8"))
        // Unknown extension leaves the format hint in charge.
        assertEquals("mp4", map("mp4", HGStreamKind.mp4Clear, "https://cdn.example.com/play.php?id=1"))
    }

    @Test fun inlineManifestOnlyAllowsHlsFamily() {
        assertEquals("hls", map("hls", HGStreamKind.hls, plain, inline = true))
        assertEquals("hls", map("m3u8", HGStreamKind.hls, plain, inline = true))
        assertNull(map("mp4", HGStreamKind.hls, plain, inline = true))
        assertNull(map("dash", HGStreamKind.hls, plain, inline = true))
        assertNull(map(null, HGStreamKind.hls, plain, inline = true))
    }

    @Test fun caseAndWhitespaceNormalised() {
        assertEquals("hls", StreamFormat.normalize(" HLS "))
        assertEquals("mp4", StreamFormat.normalize("\tMp4\n"))
        assertEquals("", StreamFormat.normalize(null))
        assertEquals("", StreamFormat.normalize("  "))
        assertEquals("hls", map(" HLS ", HGStreamKind.hls))
        assertEquals("video/x-msvideo", map(" Avi ", HGStreamKind.mp4Clear))
    }

    @Test fun sizeBytesNeverTruncatesAndClampsNegative() {
        assertEquals(3_000_000_000L, StreamFormat.mapSizeBytes(3_000_000_000L))
        assertEquals(0L, StreamFormat.mapSizeBytes(0L))
        assertEquals(0L, StreamFormat.mapSizeBytes(-1L))
        assertEquals(0L, StreamFormat.mapSizeBytes(Long.MIN_VALUE))
        assertEquals(Long.MAX_VALUE, StreamFormat.mapSizeBytes(Long.MAX_VALUE))
    }

    // The real resolve chain: plugin format -> deriveKind -> map. Kind must come from
    // deriveKind here, never hand-supplied, or the m3u8 alias regression stays invisible.
    private fun chainedMap(raw: String?, url: String = plain, inline: Boolean = false, key: Boolean = false) =
        StreamFormat.map(raw, StreamFormat.deriveKind(raw, url, inline, key), url, inline)

    @Test fun deriveKindResolvesHlsAliases() {
        for (raw in listOf("hls", "HLS", "m3u8", "M3U8", " m3u8 ")) {
            assertEquals(raw, HGStreamKind.hls, StreamFormat.deriveKind(raw, plain, false, false))
            assertEquals(raw, "hls", chainedMap(raw))
        }
        // Extensionless HLS address: the format hint alone must carry the stream,
        // with no URL extension and no sniff to fall back on.
        assertEquals("hls", chainedMap("m3u8", "https://cdn.example.com/play/123?token=1"))
        assertEquals("hls", chainedMap("M3U8", "https://cdn.example.com/a/index.m3u8?token=1"))
    }

    @Test fun deriveKindPreservesOtherFamiliesAndPrecedence() {
        assertEquals(HGStreamKind.mp4Clear, StreamFormat.deriveKind("mp4", plain, false, false))
        assertEquals("mp4", chainedMap("mp4"))
        assertEquals(HGStreamKind.mp4Clear, StreamFormat.deriveKind("mpd", plain, false, false))
        assertEquals("dash", chainedMap("mpd"))
        assertEquals("dash", chainedMap("dash"))
        // cenc and keys still select the encrypted progressive kind.
        assertEquals(HGStreamKind.mp4Cenc, StreamFormat.deriveKind("cenc", plain, false, false))
        assertNull(chainedMap("cenc"))
        assertEquals(HGStreamKind.mp4Cenc, StreamFormat.deriveKind("mp4", plain, false, true))
        assertEquals("mp4", chainedMap("mp4", key = true))
        // An inline manifest is HLS even when the declared format is not.
        assertEquals(HGStreamKind.hls, StreamFormat.deriveKind("mp4", plain, true, false))
        assertNull(chainedMap("mp4", inline = true))
        assertEquals("hls", chainedMap("m3u8", inline = true))
    }

    @Test fun deriveKindMissingFormatFallsBackToUrlForKindOnly() {
        assertEquals(HGStreamKind.hls, StreamFormat.deriveKind(null, "https://cdn.example.com/a/index.m3u8", false, false))
        assertEquals(HGStreamKind.hls, StreamFormat.deriveKind("", "https://cdn.example.com/a/index.M3U8?token=1", false, false))
        assertEquals(HGStreamKind.mp4Clear, StreamFormat.deriveKind(null, plain, false, false))
        assertEquals(HGStreamKind.mp4Cenc, StreamFormat.deriveKind(null, plain, false, true))
        // Only the path extension counts: an "m3u8" path segment or query text is not HLS.
        assertEquals(HGStreamKind.mp4Clear, StreamFormat.deriveKind(null, "https://cdn.example.com/m3u8/seg.ts", false, false))
        assertEquals(HGStreamKind.hls, StreamFormat.deriveKind(null, "https://cdn.example.com/a/b.m3u8?x=1", false, false))
        assertEquals(HGStreamKind.mp4Clear, StreamFormat.deriveKind(null, "https://cdn.example.com/a/movie.mp4?next=.m3u8", false, false))
        // The URL fallback never writes a format the plugin did not declare.
        assertNull(chainedMap(null, "https://cdn.example.com/a/index.m3u8"))
        assertNull(chainedMap("xyz"))
    }

    @Test fun streamSizeBytesDefaultsToZeroAndHoldsLargeValues() {
        assertEquals(0L, HGStream("s", null, plain).sizeBytes)
        assertEquals(3_000_000_000L, HGStream("s", null, plain, sizeBytes = 3_000_000_000L).sizeBytes)
    }
}
