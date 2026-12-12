package com.iduanju.jiebudiao.ui.player

import android.media.MediaCodecList
import com.iduanju.jiebudiao.core.hongguo.HGStream

/**
 * iOS always has HEVC in hardware; Android devices (and the emulator's software decoder) may not
 * handle 1080p HEVC. Pick the best stream a local decoder reports it can play at its size and ~30 fps.
 */
object DecoderCaps {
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

    fun mime(codec: String): String? = when (codec.lowercase()) {
        "bytevc1", "hevc", "h265", "hvc1", "hev1" -> "video/hevc"
        "h264", "avc1", "avc" -> "video/avc"
        else -> null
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
        if (s.width <= 0 || s.height <= 0) return true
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
}
