package com.iduanju.jiebudiao.core.plugin

import com.iduanju.jiebudiao.core.hongguo.HGStreamKind

/**
 * Maps a plugin-declared container name onto the host's expected `HGStream.format` value.
 *
 * Pure JVM, no I/O. Returns null (leave format unset) whenever the declaration cannot be
 * trusted: missing/blank, not on the whitelist, `cenc` (an encryption scheme, not a
 * container), conflicting with the derived [HGStreamKind] family, conflicting with an
 * inline HLS manifest, or conflicting with the family of the URL path extension.
 * A null result keeps the host on its existing sniff / forceSniff fallback path.
 *
 * Whitelist (normalised raw -> host value):
 * hls/m3u8->hls, dash/mpd->dash, mp4->mp4, mkv->mkv, flv->flv, ts->ts,
 * m2ts/mts->video/mp2t, avi->video/x-msvideo, mov->video/quicktime, webm->video/webm,
 * m4v/f4v->video/mp4, mpg/mpeg/vob->video/mpeg, 3gp->video/3gpp, wmv->video/x-ms-wmv,
 * mp3->audio/mpeg, m4a->audio/mp4, aac->audio/aac, flac->audio/flac, ogg->audio/ogg,
 * opus->audio/opus, wav->audio/wav.
 */
object StreamFormat {

    /** Container families mirroring the host's media-source selection. */
    private enum class Family { Hls, Dash, Progressive, Ss }

    private data class Entry(val hostValue: String, val family: Family)

    private val whitelist: Map<String, Entry> = mapOf(
        "hls" to Entry("hls", Family.Hls),
        "m3u8" to Entry("hls", Family.Hls),
        "dash" to Entry("dash", Family.Dash),
        "mpd" to Entry("dash", Family.Dash),
        "mp4" to Entry("mp4", Family.Progressive),
        "mkv" to Entry("mkv", Family.Progressive),
        "flv" to Entry("flv", Family.Progressive),
        "ts" to Entry("ts", Family.Progressive),
        "m2ts" to Entry("video/mp2t", Family.Progressive),
        "mts" to Entry("video/mp2t", Family.Progressive),
        "avi" to Entry("video/x-msvideo", Family.Progressive),
        "mov" to Entry("video/quicktime", Family.Progressive),
        "webm" to Entry("video/webm", Family.Progressive),
        "m4v" to Entry("video/mp4", Family.Progressive),
        "f4v" to Entry("video/mp4", Family.Progressive),
        "mpg" to Entry("video/mpeg", Family.Progressive),
        "mpeg" to Entry("video/mpeg", Family.Progressive),
        "vob" to Entry("video/mpeg", Family.Progressive),
        "3gp" to Entry("video/3gpp", Family.Progressive),
        "wmv" to Entry("video/x-ms-wmv", Family.Progressive),
        "mp3" to Entry("audio/mpeg", Family.Progressive),
        "m4a" to Entry("audio/mp4", Family.Progressive),
        "aac" to Entry("audio/aac", Family.Progressive),
        "flac" to Entry("audio/flac", Family.Progressive),
        "ogg" to Entry("audio/ogg", Family.Progressive),
        "opus" to Entry("audio/opus", Family.Progressive),
        "wav" to Entry("audio/wav", Family.Progressive),
    )

    /** Path extensions the host already resolves to a progressive source. */
    private val progressiveExtensions = setOf(
        "mp4", "m4v", "mov", "mkv", "webm", "flv", "f4v", "ts", "m2ts", "mts", "avi",
        "mpg", "mpeg", "3gp", "wmv", "vob",
        "mp3", "m4a", "aac", "flac", "ogg", "opus", "wav",
    )

    fun normalize(raw: String?): String = raw?.trim()?.lowercase().orEmpty()

    /**
     * Derives the [HGStreamKind] for a plugin stream. HLS aliases (`m3u8`) resolve
     * through the whitelist family, so `format=m3u8` yields [HGStreamKind.hls] exactly
     * like `format=hls`; deriving kind from the bare normalised string instead would
     * drop `m3u8` to mp4Clear and make [map] refuse the HLS hint on a kind conflict.
     * Precedence mirrors the historical derivation: `cenc` first, then the HLS family
     * or an inline manifest, then a decryption key, else clear progressive. A missing
     * format falls back to the URL path extension family for kind only; [map] still
     * refuses to write a format the plugin never declared.
     */
    fun deriveKind(raw: String?, url: String, hasInlineManifest: Boolean, hasKey: Boolean): HGStreamKind {
        val n = normalize(raw)
        if (n == "cenc") return HGStreamKind.mp4Cenc
        val family = whitelist[n]?.family
            ?: if (n.isEmpty() && urlExtensionFamily(url) == Family.Hls) Family.Hls else null
        return when {
            family == Family.Hls || hasInlineManifest -> HGStreamKind.hls
            hasKey -> HGStreamKind.mp4Cenc
            else -> HGStreamKind.mp4Clear
        }
    }

    /**
     * @param raw the plugin's original `format` value (not a host-side default)
     * @param kind the stream kind derived from the normalised format
     * @param url the stream URL; only its path extension family is consulted
     * @param hasInlineManifest true when the plugin supplied an inline HLS playlist
     * @return the host format value to store, or null to leave it unset
     */
    fun map(raw: String?, kind: HGStreamKind, url: String, hasInlineManifest: Boolean): String? {
        val n = normalize(raw)
        if (n.isEmpty()) return null
        // cenc names an encryption scheme, not a container; it is never a format hint.
        if (n == "cenc") return null
        val entry = whitelist[n] ?: return null
        // Kind-family conflict: HLS containers only on HLS streams; DASH and progressive
        // containers only on the progressive HG kinds (mp4Clear/mp4Cenc).
        when (entry.family) {
            Family.Hls -> if (kind != HGStreamKind.hls) return null
            Family.Dash, Family.Progressive -> if (kind == HGStreamKind.hls) return null
            Family.Ss -> return null
        }
        // An inline playlist is HLS by construction; only the HLS family may be written.
        if (hasInlineManifest && entry.family != Family.Hls) return null
        // The host consults format before the URL extension, so a mislabelled format must
        // not override a path extension that already names a different family.
        val extFamily = urlExtensionFamily(url)
        if (extFamily != null && extFamily != entry.family) return null
        return entry.hostValue
    }

    /** Stream file size in bytes; unknown or negative input becomes 0. Never truncates. */
    fun mapSizeBytes(raw: Long): Long = raw.coerceAtLeast(0)

    private fun urlExtensionFamily(url: String): Family? {
        val path = url.substringBefore('#').substringBefore('?').lowercase()
        if (path.endsWith("/manifest") && ".ism" in path) return Family.Ss
        val segment = path.substringAfterLast('/')
        val ext = segment.substringAfterLast('.', "")
        if (ext.isEmpty() || ext == segment) return null
        return when (ext) {
            "m3u8", "m3u" -> Family.Hls
            "mpd" -> Family.Dash
            "ism", "isml" -> Family.Ss
            in progressiveExtensions -> Family.Progressive
            else -> null
        }
    }
}
