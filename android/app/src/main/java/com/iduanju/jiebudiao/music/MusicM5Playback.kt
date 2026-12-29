package com.iduanju.jiebudiao.music

import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Format
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import java.lang.ref.WeakReference

internal data class MusicM5Device(val name: String, val route: String)

internal data class MusicM5Playback(
    val input: String? = null,
    val output: String? = null,
    val device: MusicM5Device? = null,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val failed: Boolean = false,
)

@OptIn(UnstableApi::class)
internal object MusicM5AudioTrackProvider : DefaultAudioSink.AudioTrackProvider {
    var current by mutableStateOf<WeakReference<AudioTrack>?>(null)
        private set

    override fun getAudioTrack(
        audioTrackConfig: AudioSink.AudioTrackConfig, audioAttributes: AudioAttributes, audioSessionId: Int,
    ): AudioTrack {
        val track = DefaultAudioSink.AudioTrackProvider.DEFAULT.getAudioTrack(audioTrackConfig, audioAttributes, audioSessionId)
        current = WeakReference(track)
        return track
    }
}

private fun sampleRateLabel(hz: Int): String? {
    if (hz <= 0) return null
    val fraction = (hz % 1000).toString().padStart(3, '0').trimEnd('0')
    return if (fraction.isEmpty()) "${hz / 1000} kHz" else "${hz / 1000}.$fraction kHz"
}

private fun Format.inputLabel(): String? {
    val codec = when (sampleMimeType) {
        MimeTypes.AUDIO_AAC -> "AAC"
        MimeTypes.AUDIO_MPEG -> "MP3"
        MimeTypes.AUDIO_FLAC -> "FLAC"
        MimeTypes.AUDIO_ALAC -> "ALAC"
        MimeTypes.AUDIO_OPUS -> "Opus"
        MimeTypes.AUDIO_VORBIS -> "Vorbis"
        MimeTypes.AUDIO_RAW -> "PCM"
        else -> sampleMimeType?.substringAfter("audio/")?.takeUnless { it.isBlank() || it == "x-unknown" }
    }
    return listOfNotNull(codec, sampleRateLabel(sampleRate)).joinToString(" · ").ifBlank { null }
}

private fun AudioTrack.outputLabel(): String? {
    val encoding = when (audioFormat) {
        AudioFormat.ENCODING_PCM_8BIT -> "PCM 8 bit"
        AudioFormat.ENCODING_PCM_16BIT -> "PCM 16 bit"
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM 24 bit"
        AudioFormat.ENCODING_PCM_32BIT -> "PCM 32 bit"
        AudioFormat.ENCODING_PCM_FLOAT -> "PCM Float"
        else -> return null
    }
    return listOfNotNull(encoding, sampleRateLabel(sampleRate)).joinToString(" · ")
}

@RequiresApi(23)
private fun AudioDeviceInfo.describeDevice(): MusicM5Device {
    val route = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "蓝牙"
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST -> "低功耗蓝牙"
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB 音频"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "有线耳机"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> "本机扬声器"
        AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI"
        else -> "系统音频设备"
    }
    return MusicM5Device(productName?.toString().orEmpty().ifBlank { route }, route)
}

@OptIn(UnstableApi::class)
private fun ExoPlayer.snapshot(trackId: String, sink: AudioTrack?, previous: MusicM5Playback): MusicM5Playback {
    if (currentMediaItem?.mediaId != trackId) return MusicM5Playback(failed = currentMediaItem != null)
    if (playerError != null) return MusicM5Playback(failed = true)
    if (playbackState != Player.STATE_READY) return MusicM5Playback(loading = playbackState == Player.STATE_BUFFERING)
    val input = audioFormat?.inputLabel()
    if (!isPlaying) return if (previous.input == input) previous.copy(playing = false) else MusicM5Playback(input)
    val active = sink?.takeIf {
        it.state == AudioTrack.STATE_INITIALIZED && audioSessionId > 0 && it.audioSessionId == audioSessionId &&
            it.playState == AudioTrack.PLAYSTATE_PLAYING
    }
    val device = if (Build.VERSION.SDK_INT >= 23) active?.routedDevice?.describeDevice() else null
    return MusicM5Playback(input, active?.outputLabel(), device, playing = true)
}

@OptIn(UnstableApi::class)
@Composable
internal fun rememberMusicM5Playback(controller: MusicPlayerController, trackId: String): MusicM5Playback {
    if (controller.isLoading) return MusicM5Playback(loading = true)
    val track = controller.currentTrack
    if (track?.id == trackId && controller.musicM2Failed(track)) return MusicM5Playback(failed = true)
    val sessionPlayer = controller.mediaSession?.player
    val player = ((sessionPlayer as? ForwardingPlayer)?.wrappedPlayer ?: sessionPlayer) as? ExoPlayer
        ?: return MusicM5Playback()
    val sink = MusicM5AudioTrackProvider.current?.get()
    var report by remember(player, trackId, sink, controller.playRequestId) { mutableStateOf(MusicM5Playback()) }
    LifecycleResumeEffect(player, trackId, sink, controller.playRequestId) {
        fun update() { report = player.snapshot(trackId, sink, report) }
        val listener = object : AnalyticsListener {
            override fun onEvents(player: Player, events: AnalyticsListener.Events) {
                if (events.containsAny(AnalyticsListener.EVENT_PLAYBACK_STATE_CHANGED, AnalyticsListener.EVENT_IS_PLAYING_CHANGED,
                        AnalyticsListener.EVENT_MEDIA_ITEM_TRANSITION, AnalyticsListener.EVENT_PLAYER_ERROR,
                        AnalyticsListener.EVENT_AUDIO_INPUT_FORMAT_CHANGED, AnalyticsListener.EVENT_AUDIO_SESSION_ID,
                        AnalyticsListener.EVENT_AUDIO_POSITION_ADVANCING, AnalyticsListener.EVENT_AUDIO_TRACK_INITIALIZED,
                        AnalyticsListener.EVENT_AUDIO_TRACK_RELEASED)) update()
            }
        }
        player.addAnalyticsListener(listener)
        val routing = if (Build.VERSION.SDK_INT >= 24 && sink?.state == AudioTrack.STATE_INITIALIZED) {
            AudioRouting.OnRoutingChangedListener { update() }.also {
                sink.addOnRoutingChangedListener(it, Handler(Looper.getMainLooper()))
            }
        } else null
        update()
        onPauseOrDispose {
            player.removeAnalyticsListener(listener)
            if (Build.VERSION.SDK_INT >= 24 && routing != null) sink?.removeOnRoutingChangedListener(routing)
        }
    }
    return report
}
