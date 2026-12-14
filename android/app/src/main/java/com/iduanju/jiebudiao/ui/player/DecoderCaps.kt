package com.iduanju.jiebudiao.ui.player

import android.media.MediaCodecList
import com.iduanju.jiebudiao.core.hongguo.HGStream
import java.net.URI
import java.util.Locale

/**
 * iOS always has HEVC in hardware; Android devices (and the emulator's software decoder) may not
 * handle 1080p HEVC. Pick the best stream a local decoder reports it can play at its size and ~30 fps.
 */
object DecoderCaps {
    /** Only video decoder failures count as codec evidence; audio, DRM and renderer errors do not. */
    internal fun isDecoderError(errorCode: Int): Boolean = errorCode in setOf(
        androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED,
        androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
    )
    /** Exo decoder codes are shared by audio/video; only a video renderer may drive video fallback. */
    internal fun isVideoDecoderError(errorCode: Int, rendererType: Int?): Boolean =
        isDecoderError(errorCode) && rendererType == androidx.media3.common.C.TRACK_TYPE_VIDEO
    internal fun isParsingError(errorCode: Int): Boolean = errorCode in 3000..3999
    internal fun isIoError(errorCode: Int): Boolean = errorCode in 2000..2999

    /** Resolution bucket used for ordering; unknown labels/dimensions remain at the bottom. */
    fun qualityTier(s: HGStream): Int {
        val text = s.quality.orEmpty().lowercase(Locale.US).replace(" ", "")
        val dimensionsReasonable = s.width in 1..16_384 && s.height in 1..16_384
        val shortEdge = if (dimensionsReasonable) minOf(s.width, s.height) else 0
        val byDimension = when {
            shortEdge >= 2000 -> 2160
            shortEdge >= 1300 -> 1440
            shortEdge >= 1000 -> 1080
            shortEdge >= 650 -> 720
            shortEdge >= 430 -> 480
            shortEdge >= 330 -> 360
            else -> 0
        }
        return byDimension.takeIf { it > 0 } ?: qualityTier(text)
    }

    /** Alias used by callers that need a comparable quality rank rather than a display label. */
    fun qualityRank(s: HGStream): Int = qualityTier(s)

    private fun qualityTier(label: String?): Int {
        val text = label.orEmpty().lowercase(Locale.US).replace(" ", "")
        return when {
            "2160" in text || "4k" in text || "uhd" in text -> 2160
            "1440" in text || "2k" in text || "qhd" in text -> 1440
            "1080" in text || "fhd" in text || "超清" in text -> 1080
            "720" in text || "hd" in text || "高清" in text -> 720
            "480" in text || "sd" in text || "标清" in text -> 480
            "360" in text -> 360
            else -> 0
        }
    }

    /** A/B switch: fill in missing ColorInfo for Dolby Vision (webhtv ExoUtil.asHdr10 approach). */
    @Volatile @JvmStatic var dvPipeline: Boolean = true

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    internal fun withDvColorInfo(f: androidx.media3.common.Format): androidx.media3.common.Format {
        if (f.sampleMimeType != androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION) return f
        // A native DV decoder (e.g. c2.qti.dv.decoder) reshapes P5 itself and signals its own output dataspace;
        // forcing BT2020/PQ here makes the display read the frames as plain HDR10 (green/red skin).
        if (hasNativeDvDecoder) {
            android.util.Log.i("idj", "DV colorInfo kept (native DV decoder) codecs=${f.codecs} ci=${f.colorInfo}")
            return f
        }
        val ci = f.colorInfo
        if (ci != null && ci.colorSpace != androidx.media3.common.Format.NO_VALUE &&
            ci.colorTransfer != androidx.media3.common.Format.NO_VALUE &&
            ci.colorRange != androidx.media3.common.Format.NO_VALUE) return f
        val b = ci?.buildUpon() ?: androidx.media3.common.ColorInfo.Builder()
        if (ci == null || ci.colorSpace == androidx.media3.common.Format.NO_VALUE) b.setColorSpace(androidx.media3.common.C.COLOR_SPACE_BT2020)
        if (ci == null || ci.colorRange == androidx.media3.common.Format.NO_VALUE) b.setColorRange(androidx.media3.common.C.COLOR_RANGE_LIMITED)
        if (ci == null || ci.colorTransfer == androidx.media3.common.Format.NO_VALUE) b.setColorTransfer(androidx.media3.common.C.COLOR_TRANSFER_ST2084)
        val out = f.buildUpon().setColorInfo(b.build()).build()
        android.util.Log.i("idj", "DV colorInfo patched codecs=${f.codecs} -> ${out.colorInfo}")
        return out
    }
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private val hasNativeDvDecoder: Boolean by lazy {
        runCatching { androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION, false, false).isNotEmpty() }.getOrDefault(false)
    }
    private val infos by lazy { runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder } }.getOrDefault(emptyList()) }
    private val memo = HashMap<String, Boolean>()

    /** Stable source + host + quality-tier key; signed query strings never enter the key. */
    internal fun failureKey(source: String, uri: String, quality: String?): String? = runCatching {
        val identity = source.trim().lowercase(Locale.US).takeIf { it.isNotEmpty() } ?: return null
        val host = URI(uri).host?.lowercase(Locale.US)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        // Keep signed paths/tokens out of the key. A tier groups equivalent labels such as
        // 1080P/FHD while the label remains a safe fallback for an unrecognised quality.
        val tier = qualityTier(quality)
        "$identity|$host|${if (tier > 0) "tier=$tier" else quality.orEmpty().trim().lowercase(Locale.US)}"
    }.getOrNull()

    internal fun failureKey(s: HGStream, source: String): String? =
        failureKey(source, s.url, qualityTier(s).takeIf { it > 0 }?.toString() ?: s.quality)

    /** Session-local memory: remembers only decoder failures, never HTTP/network failures. */
    internal class DecodeFailureMemory {
        private data class Failure(val width: Int, val height: Int)
        private val failures = HashMap<String, Failure>()

        @Synchronized fun remember(s: HGStream, source: String) {
            val key = failureKey(s, source) ?: return
            failures[key] = Failure(s.width, s.height)
        }

        @Synchronized fun contains(s: HGStream, source: String): Boolean = failureKey(s, source) in failures

        @Synchronized fun failedResolution(s: HGStream, source: String): Pair<Int, Int>? =
            failureKey(s, source)?.let { failures[it] }?.let { it.width to it.height }

        @Synchronized fun clear() = failures.clear()
    }

    /** Auto-routing hint, with session-local MPV decoder failures taking precedence over codec heuristics. */
    internal fun shouldAutoRouteMpv(
        stream: HGStream,
        source: String,
        exoDecodeFailures: DecodeFailureMemory,
        mpvDecodeFailures: DecodeFailureMemory,
        preferExo: Boolean = false,
    ): Boolean = !preferExo && !mpvDecodeFailures.contains(stream, source) &&
        (prefersMpv(stream) || exoDecodeFailures.contains(stream, source))

    /**
     * Enable Jellyfin FFmpeg extension renderers as fallback (`EXTENSION_RENDERER_MODE_ON`) so hardware
     * codecs still handle HEVC / HDR10 / Dolby Vision while FFmpeg transparently decodes DTS, TrueHD,
     * AC3, E-AC3, and other surround/lossless audio tracks.
     * Android 9 x86 images can crash the entire OMX service on HE-AAC v2 in the Google AAC decoder.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun renderers(context: android.content.Context): androidx.media3.exoplayer.DefaultRenderersFactory {
        val preferExtension = android.os.Build.VERSION.SDK_INT == 28 &&
            android.os.Build.SUPPORTED_ABIS.any { it.startsWith("x86") }
        // Keep `enableAudioTrackPlaybackParams = false` so Media3's Sonic resampler maintains a deterministic
        // audio clock instead of OEM AudioTrack.setPlaybackParams drift over long playback / speed changes.
        return object : androidx.media3.exoplayer.DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                ctx: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): androidx.media3.exoplayer.audio.AudioSink =
                androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(ctx)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(false)
                    .build()

            override fun buildVideoRenderers(
                ctx: android.content.Context,
                extensionRendererMode: Int,
                mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
                enableDecoderFallback: Boolean,
                eventHandler: android.os.Handler,
                eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
                allowedVideoJoiningTimeMs: Long,
                out: java.util.ArrayList<androidx.media3.exoplayer.Renderer>,
            ) {
                val tmp = java.util.ArrayList<androidx.media3.exoplayer.Renderer>()
                super.buildVideoRenderers(ctx, extensionRendererMode, mediaCodecSelector, enableDecoderFallback,
                    eventHandler, eventListener, allowedVideoJoiningTimeMs, tmp)
                if (!dvPipeline) { out.addAll(tmp); return }
                for (r in tmp) {
                    out.add(
                        if (r.javaClass == androidx.media3.exoplayer.video.MediaCodecVideoRenderer::class.java)
                            DvColorInfoVideoRenderer(ctx, codecAdapterFactory, mediaCodecSelector, allowedVideoJoiningTimeMs,
                                enableDecoderFallback, eventHandler, eventListener)
                        else r,
                    )
                }
            }
        }
            .setEnableDecoderFallback(true)
            .setAllowedVideoJoiningTimeMs(5_000L)
            .setExtensionRendererMode(
                if (preferExtension) androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                else androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON,
            )
    }

    fun mime(codec: String): String? {
        val value = codec.lowercase(Locale.US)
        return when {
            value in setOf("bytevc1", "hevc", "h265", "hvc1", "hev1") -> "video/hevc"
            value in setOf("h264", "avc1", "avc") || value.startsWith("avc1.") -> "video/avc"
            value.startsWith("vp9") || value.startsWith("vp09") -> "video/x-vnd.on2.vp9"
            value.startsWith("av1") || value.startsWith("av01") -> "video/av01"
            else -> null
        }
    }

    /** Conservative Auto hints; dimensions/capability checks remain authoritative for known codecs. */
    fun prefersMpv(s: HGStream): Boolean {
        val codec = s.codec.lowercase(Locale.US)
        val format = s.format.orEmpty().lowercase(Locale.US)
        val identity = "$codec $format ${s.url.substringBefore('?')}"
        val dvProfile = Regex("(?:dvhe|dvh1)[._-](\\d{2})(?:[._-]|\\b)", RegexOption.IGNORE_CASE)
            .find(identity)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (dvProfile == 7) return true
        if (codec.startsWith("vp9") || codec.startsWith("vp09")) return true
        if ((codec.startsWith("av1") || codec.startsWith("av01")) && !canPlay(s)) return true
        // DTS/TrueHD stay on Exo's FFmpeg extension; do not infer its codec support from
        // an audio label or route every high-resolution stream to MPV.
        return false
    }

    /**
     * Same check ExoPlayer applies to the decoder it will actually use (first in Media3's ordered list):
     * any-decoder matching let a 1080p HEVC stream through on the emulator (c2 decoder said yes, ExoPlayer
     * picked OMX.google.hevc.decoder → NO_EXCEEDS_CAPABILITIES → ERROR_CODE_DECODING_FAILED).
     */
    @Synchronized
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun canPlay(s: HGStream): Boolean {
        val m = mime(s.codec) ?: return true
        if (s.width <= 0 || s.height <= 0) {
            if (m != "video/av01") return true
            return runCatching {
                androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(m, false, false).isNotEmpty()
            }.getOrDefault(false)
        }
        val k = "$m ${s.width}x${s.height}"
        return memo.getOrPut(k) {
            val first = runCatching { androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(m, false, false).firstOrNull() }.getOrNull()
            if (first != null) runCatching {
                first.isVideoSizeAndRateSupportedV21(s.width, s.height, 30.0) || first.isVideoSizeAndRateSupportedV21(s.height, s.width, 30.0)
            }.getOrDefault(false)
            else infos.any { ci ->
                ci.supportedTypes.any { it.equals(m, true) } && runCatching {
                    val vc = ci.getCapabilitiesForType(m).videoCapabilities
                    vc.areSizeAndRateSupported(s.width, s.height, 30.0) || vc.areSizeAndRateSupported(s.height, s.width, 30.0)
                }.getOrDefault(false)
            }
        }
    }

    /** [prefer] = the quality label the viewer chose for this series. */
    fun pick(streams: List<HGStream>, prefer: String? = null): HGStream? {
        // Completeness beats the quality preference: a preview/incomplete stream
        // (HGStream.preview, plugin JSON key `preview`) is only picked when no
        // complete stream exists. Within a subset the old rule stands:
        // preferred quality -> first playable -> first.
        fun pickFrom(subset: List<HGStream>): HGStream? =
            prefer?.let { q -> subset.firstOrNull { it.quality == q && canPlay(it) } }
                ?: subset.firstOrNull { canPlay(it) } ?: subset.firstOrNull()
        val complete = streams.filter { !it.preview }
        val p = if (complete.isNotEmpty()) pickFrom(complete) else pickFrom(streams.filter { it.preview })
        // runCatching: android.util.Log is a stub in JVM unit tests; on device it logs as before.
        runCatching {
            android.util.Log.i("idj", "DecoderCaps.pick " + streams.joinToString { "${it.quality}/${it.codec}/${it.width}x${it.height}${if (it.preview) "/preview" else ""}" } + " -> " + p?.let { "${it.quality}/${it.codec}${if (it.preview) "/preview" else ""}" })
        }
        return p
    }

    /**
     * Chooses an untried fallback below the failed resolution before considering a larger stream.
     * This is deliberately independent from [pick], which is the initial quality picker.
     */
    internal fun lowerThanFailed(
        streams: List<HGStream>,
        failed: HGStream,
        tried: Set<String>,
        source: String,
        failureMemory: DecodeFailureMemory,
    ): HGStream? {
        val candidates = streams.filter { it.streamId !in tried && !it.preview }
        val failedTier = qualityTier(failed)
        if (failedTier <= 0) return null
        return candidates
            .filter { qualityTier(it) in 1 until failedTier && !failureMemory.contains(it, source) }
            .sortedWith(
                compareByDescending<HGStream> { qualityTier(it) }
                    .thenByDescending { listOf(it.width, it.height).filter { edge -> edge > 0 }.minOrNull() ?: 0 },
            )
            .firstOrNull { canPlay(it) }
    }
}
