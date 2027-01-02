package com.iduanju.jiebudiao.novel

import android.app.PendingIntent
import android.content.Context
import com.iduanju.jiebudiao.ui.player.DecoderCaps
import com.iduanju.jiebudiao.ui.player.MediaKinds
import com.iduanju.jiebudiao.ui.player.PlayerFactory
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import com.iduanju.jiebudiao.MainActivity
import com.iduanju.jiebudiao.core.novel.NovelMedia
import com.iduanju.jiebudiao.music.AppAudioArbiter
import com.iduanju.jiebudiao.playback.redirectMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Transport intent survives a gate pause and chapter resolution, but never an explicit user pause. */
internal class NovelVideoPlaybackGate {
    var allowed = true
        private set
    var wantsPlay = false
        private set

    fun start() { allowed = false; wantsPlay = true }
    fun transport(play: Boolean) { wantsPlay = play }
    fun setAllowed(value: Boolean, playWhenReady: Boolean, mediaAvailable: Boolean, resolving: Boolean) {
        if (allowed && !value && mediaAvailable && !resolving) wantsPlay = playWhenReady
        allowed = value
    }
    fun shouldPlay(mediaAvailable: Boolean, resolving: Boolean): Boolean =
        allowed && wantsPlay && mediaAvailable && !resolving
}

/**
 * The process's single Legado audio/video playback, kept outside composition: a stopped activity pauses its recomposer,
 * but lock-screen controls, chapter changes and audio focus have to keep working with the screen off. Main thread only.
 */
@androidx.annotation.OptIn(UnstableApi::class)
object NovelPlayback {
    init {
        AppAudioArbiter.interruptionHooks[this] = AppAudioArbiter.Owner.NOVEL_AUDIO to {
            if (state?.video == false) pauseAudio()
            else if (AppAudioArbiter.activeOwner != AppAudioArbiter.Owner.VIDEO) {
                videoGate.transport(false)
                job?.cancel()
                prefetch?.cancel()
                exo?.pause()
            }
        }
    }
    /** One book's chapters. [resolve] blocks on the network and only runs off the main thread. */
    class Queue(val key: String, val book: String, val type: Int, val titles: List<String>, val cover: String = "",
        val source: com.iduanju.jiebudiao.core.novel.NovelSource, val resolve: (Int) -> NovelMedia, val readerAudio: Boolean = false)

    class State(val queue: Queue, val index: Int, val media: NovelMedia?, val failure: String?) {
        val title: String get() = queue.titles.getOrElse(index) { queue.book }
        val hasPrevious: Boolean get() = index > 0
        val hasNext: Boolean get() = index + 1 < queue.titles.size
        /** Only audiobooks play on in the background; a video pauses with its screen, as iOS does. */
        val video: Boolean get() = queue.type == 4
    }

    var state by mutableStateOf<State?>(null)
        private set
    internal var session: MediaSession? = null
        private set
    val player: Player? get() = session?.player
    var audioRequested by mutableStateOf(false)
        private set

    internal var exo: ExoPlayer? = null
        private set
    private var app: Context? = null
    private val main = MainScope()
    private var job: Job? = null
    private var prefetch: Job? = null
    /** Video queued playback follows the screen/PiP/background preference gate; audio remains unrestricted. */
    private val videoGate = NovelVideoPlaybackGate()
    private var videoVisible = false
    private val canPrepareVideo get() = videoGate.allowed && (videoVisible || videoGate.wantsPlay)
    private var internalTransport = false
    /** The next chapter's address, resolved while the current one plays and loaded once it ends. */
    private var upcoming: Pair<Int, NovelMedia>? = null
    /** Resolved right before it was loaded and not ready yet: resolving it again would only repeat the failure. */
    private var fresh = -1
    /** Failed addresses of the current chapter resolved again; bounded, so a stream that keeps breaking cannot loop. */
    private var recovered = 0

    // A paused progressive download leaves its HTTP/2 stream open, and the unread data can use up the connection's
    // flow-control window: a seek's range request multiplexed onto that connection then waits until it times out.
    private val guarded by lazy {
        // Playback fully allowed: no private-resolution DNS filtering and the
        // socket factory no longer refuses private/non-standard-port targets.
        // NO_PROXY kept as the direct route this player has always used.
        OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).protocols(listOf(Protocol.HTTP_1_1)).socketFactory(GuardedMediaSocketFactory()).build()
    }

    /** A refused address (an expired signature, a removed file) does not come back by retrying: fail now and resolve it again. */
    private val refusedFails = object : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
            when ((loadErrorInfo.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode) {
                401, 403, 404, 410 -> C.TIME_UNSET
                else -> super.getRetryDelayMsFor(loadErrorInfo)
            }
    }

    fun start(context: Context, queue: Queue, index: Int, video: NovelMedia?) {
        val app = context.applicationContext.also { this.app = it }
        job?.cancel(); recovered = 0
        if (session == null) create(app)
        if (queue.type == 4) {
            // The UI supplies the real foreground/PiP/background gate once composed; never autoplay a
            // newly queued video in a background activity before that hand-off.
            videoGate.start()
            NovelPlaybackService.cancelPreparation()
            audioRequested = false
            AppAudioArbiter.claim(AppAudioArbiter.Owner.VIDEO)
            app.stopService(Intent(app, NovelPlaybackService::class.java))
            load(queue, index, requireNotNull(video), 0, resolvedNow = true)
        } else {
            state = State(queue, index, null, null)
            skip(index)
        }
    }

    /** Called by the queued video surface when its lifecycle or PiP state changes. */
    internal fun setVideoPlaybackAllowed(allowed: Boolean, visible: Boolean = allowed) {
        val current = state?.takeIf { it.video } ?: return
        val player = exo ?: return
        videoVisible = visible
        videoGate.setAllowed(allowed, player.playWhenReady, current.media != null, job?.isActive == true)
        if (!canPrepareVideo) {
            prefetch?.cancel()
            updateTransport {
                player.pause()
                if (player.playbackState != Player.STATE_IDLE) player.stop()
            }
        } else if (current.failure == null && videoGate.shouldPlay(current.media != null, job?.isActive == true)) {
            updateTransport {
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                player.play()
            }
        }
    }

    private inline fun updateTransport(action: () -> Unit) {
        val previous = internalTransport
        internalTransport = true
        try { action() } finally { internalTransport = previous }
    }

    fun next() {
        state?.takeIf { it.hasNext }?.let { advance(it.index + 1) }
    }

    fun select(index: Int) {
        val current = state ?: return
        if (index !in current.queue.titles.indices) return
        if (current.video) videoGate.transport(true)
        skip(index)
    }

    fun previous() {
        state?.takeIf { it.hasPrevious }?.let { skip(it.index - 1) }
    }

    fun stop() {
        val prev = state
        job?.cancel(); prefetch?.cancel(); upcoming = null; fresh = -1; recovered = 0
        audioRequested = false
        NovelPlaybackService.cancelPreparation()
        state = null
        session?.release(); session = null
        exo?.release(); exo = null
        app?.let { it.stopService(Intent(it, NovelPlaybackService::class.java)) }
        if (prev?.video == true) AppAudioArbiter.release(AppAudioArbiter.Owner.VIDEO)
        else AppAudioArbiter.release(AppAudioArbiter.Owner.NOVEL_AUDIO, speaker = this)
    }

    private fun pauseAudio(finished: Boolean = false) {
        audioRequested = false
        job?.cancel()
        prefetch?.cancel()
        updateTransport { exo?.pause() }
        NovelPlaybackService.cancelPreparation()
        AppAudioArbiter.release(AppAudioArbiter.Owner.NOVEL_AUDIO,
            inForeground = finished && AppAudioArbiter.appInForeground, speaker = this)
    }

    private fun create(app: Context) {
        val exo = ExoPlayer.Builder(app, DecoderCaps.renderers(app)).setLoadControl(PlayerFactory.loadControl(app)).setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK).build()
        exo.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!internalTransport && state?.video == false && !playWhenReady && audioRequested) {
                    if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) AppAudioArbiter.handleHeadphoneUnplugged()
                    else pauseAudio()
                    return
                }
                if (state?.video != true || internalTransport) return
                videoGate.transport(playWhenReady)
                if (!playWhenReady && !videoVisible) {
                    prefetch?.cancel()
                    if (exo.playbackState != Player.STATE_IDLE) updateTransport { exo.stop() }
                }
                if (playWhenReady && !videoGate.shouldPlay(state?.media != null, job?.isActive == true)) {
                    updateTransport { exo.pause() }
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && state?.video == true) AppAudioArbiter.claim(AppAudioArbiter.Owner.VIDEO)
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) { fresh = -1; prefetchNext() }
                if (playbackState == Player.STATE_ENDED) state?.takeIf { it.media != null }?.let {
                    val requested = if (it.video) videoGate.wantsPlay else audioRequested
                    if (it.hasNext && requested) advance(it.index + 1)
                    else if (!it.video) pauseAudio(finished = true)
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                val s = state?.takeIf { it.media != null } ?: return
                if (!s.video && !audioRequested) return
                // A prefetched address may have expired by the time its chapter starts, and a chapter that played for a
                // while may have outlived its address: resolve it again and go on from there. A fresh one failed for real.
                if (s.index == fresh || recovered >= 2) {
                    android.util.Log.w("NovelPlayback", "Chapter playback failed: ${error.javaClass.simpleName}")
                    val reason = when (error.errorCode) {
                        PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "设备无法解码本章视频"
                        else -> "本章暂时无法播放，请重试"
                    }
                    state = State(s.queue, s.index, s.media, reason)
                    if (!s.video) pauseAudio(finished = true)
                }
                else { recovered++; skip(s.index, exo.currentPosition, retry = true) }
            }
        })
        val open = PendingIntent.getActivity(app, 0,
            Intent(app, MainActivity::class.java).putExtra("route", "novel").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        this.exo = exo
        session = MediaSession.Builder(app, ChapterPlayer(exo)).setId("novel-media").setSessionActivity(open).build()
    }

    private fun load(queue: Queue, index: Int, media: NovelMedia, positionMs: Long, resolvedNow: Boolean) {
        val exo = exo ?: return
        prefetch?.cancel(); upcoming = null
        fresh = if (resolvedNow) index else -1
        state = State(queue, index, media, null)
        exo.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(if (queue.type == 4) C.AUDIO_CONTENT_TYPE_MOVIE else C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
        updateTransport {
            // Clear the previous chapter's playWhenReady before replacing its source.
            if (queue.type == 4) exo.pause()
            val prepare = queue.type != 4 || canPrepareVideo
            if (!prepare && exo.playbackState != Player.STATE_IDLE) exo.stop()
            exo.setMediaSource(source(queue, index, media), positionMs)
            if (!prepare) return@updateTransport
            exo.prepare()
            // Resolution finishes here, before its coroutine returns.
            val requested = if (queue.type == 4) videoGate.shouldPlay(mediaAvailable = true, resolving = false) else audioRequested
            if (requested) exo.play() else exo.pause()
        }
    }

    /** Goes on with the next chapter's prefetched address; [skip] resolves it when there is none yet. */
    private fun advance(to: Int) {
        skip(to, prefetched = upcoming?.takeIf { it.first == to }?.second)
    }

    private fun resumePreparedAudio(current: State): Boolean {
        val player = exo ?: return false
        val item = player.currentMediaItem ?: return false
        if (player.playerError != null || item.mediaId != current.index.toString() ||
            item.localConfiguration?.uri?.toString() != current.media?.url) return false
        if (player.playbackState != Player.STATE_READY && player.playbackState != Player.STATE_BUFFERING) return false
        updateTransport { player.play() }
        if (player.playbackState == Player.STATE_READY) prefetchNext()
        return true
    }

    private fun skip(to: Int, positionMs: Long = 0, retry: Boolean = false, prefetched: NovelMedia? = null, resume: State? = null) {
        val queue = state?.queue ?: return
        job?.cancel()
        if (resume == null) {
            prefetch?.cancel()
            upcoming = null
        }
        if (!retry) recovered = 0
        val context = app ?: return
        val preparation = if (queue.type != 4) {
            AppAudioArbiter.claim(AppAudioArbiter.Owner.NOVEL_AUDIO, speaker = this)
            audioRequested = true
            NovelPlaybackService.beginPreparation(context)
        } else null
        if (resume == null) {
            state = State(queue, to, null, null)
            updateTransport { exo?.pause() }
        }
        job = main.launch {
            try {
                if (preparation != null && !NovelPlaybackService.prepare(context, preparation)) {
                    throw IllegalStateException("无法启动播放服务，请返回应用后重试")
                }
                ensureActive()
                if (resume != null) {
                    if (state !== resume || !audioRequested) return@launch
                    if (resumePreparedAudio(resume)) return@launch
                    state = State(queue, to, null, null)
                }
                val cached = resume?.media ?: prefetched
                val media = cached ?: runInterruptible(Dispatchers.IO) { queue.resolve(to) }
                ensureActive()
                load(queue, to, media, positionMs, resolvedNow = cached == null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ensureActive()
                state = State(queue, to, null, failure.message ?: "媒体解析失败")
                if (preparation != null) pauseAudio(finished = true)
            }
        }
    }

    private fun prefetchNext() {
        val s = state ?: return
        if (s.video && !canPrepareVideo) return
        if (!s.hasNext || s.media == null || upcoming?.first == s.index + 1 || prefetch?.isActive == true) return
        val to = s.index + 1
        prefetch = main.launch {
            val media = try { runInterruptible(Dispatchers.IO) { s.queue.resolve(to) } }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { return@launch }
            if (state?.let { it.queue === s.queue && it.index == s.index } == true) upcoming = to to media
        }
    }

    private val pluginReaderClient by lazy {
        OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false)
            .addInterceptor { chain ->
                var request = chain.request()
                repeat(6) {
                    val response = chain.proceed(request)
                    if (response.code !in listOf(301, 302, 303, 307, 308)) return@addInterceptor response
                    val location = response.header("Location")
                    response.close()
                    val next = location?.let(request.url::resolve) ?: throw IOException("音频重定向地址无效")
                    request = request.redirectMedia(next)
                }
                throw IOException("音频重定向异常")
            }.build()
    }

    private fun source(queue: Queue, index: Int, media: NovelMedia): MediaSource {
        val client = (if (queue.readerAudio) pluginReaderClient else guarded).newBuilder()
            .addInterceptor {
                SourceMemo.requireEnabled(queue.source)
                it.proceed(guardedMediaRequest(it.request(), media.url))
            }
            .addNetworkInterceptor { it.proceed(guardedMediaRequest(it.request(), media.url)) }.build()
        val item = MediaItem.Builder().setUri(media.url).setMediaId(index.toString())
            .apply { MediaKinds.guess(media.url)?.mime?.let { setMimeType(it) } }
            .setMediaMetadata(MediaMetadata.Builder().setTitle(queue.titles.getOrElse(index) { queue.book }).setArtist(queue.book).build()).build()
        return DefaultMediaSourceFactory(OkHttpDataSource.Factory(client).setDefaultRequestProperties(media.headers))
            .setLoadErrorHandlingPolicy(refusedFails).createMediaSource(item)
    }

    /**
     * The lock screen, the notification, a headset and the player view step through chapters, which are resolved one at a
     * time, so the player only ever holds the current chapter.
     */
    private class ChapterPlayer(player: Player) : ForwardingPlayer(player) {
        override fun play() {
            val current = NovelPlayback.state ?: return
            if (!current.video) {
                if (audioRequested) return
                val position = if (current.media == null || playbackState == Player.STATE_ENDED) 0 else currentPosition
                val resume = current.takeIf { it.media != null && it.failure == null && playerError == null }
                skip(current.index, position, resume = resume)
                return
            }
            videoGate.transport(true)
            if (current.media == null && job?.isActive != true) return skip(current.index)
            if (!videoGate.shouldPlay(current.media != null, job?.isActive == true)) return
            if (playbackState == Player.STATE_IDLE) super.prepare()
            super.play()
        }
        override fun pause() {
            if (NovelPlayback.state?.video == false) return pauseAudio()
            if (NovelPlayback.state?.video == true) {
                videoGate.transport(false)
                if (NovelPlayback.state?.media == null) job?.cancel()
            }
            super.pause()
        }
        override fun setPlayWhenReady(playWhenReady: Boolean) {
            if (playWhenReady) play() else pause()
        }
        override fun getAvailableCommands(): Player.Commands {
            val s = NovelPlayback.state ?: return super.getAvailableCommands()
            return super.getAvailableCommands().buildUpon()
                .addIf(Player.COMMAND_SEEK_TO_NEXT, s.hasNext).addIf(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, s.hasNext)
                .addIf(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, s.hasPrevious).build()
        }
        override fun isCommandAvailable(command: Int) = availableCommands.contains(command)
        override fun seekToNext() = NovelPlayback.next()
        override fun seekToNextMediaItem() = NovelPlayback.next()
        override fun seekToPrevious() {
            if (NovelPlayback.state?.hasPrevious == true && currentPosition <= maxSeekToPreviousPosition) NovelPlayback.previous() else super.seekToPrevious()
        }
        override fun seekToPreviousMediaItem() {
            if (NovelPlayback.state?.hasPrevious == true) NovelPlayback.previous() else super.seekToPreviousMediaItem()
        }
    }

}
