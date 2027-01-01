package com.iduanju.jiebudiao.audiobook

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import com.iduanju.jiebudiao.playback.SleepTimer
import com.iduanju.jiebudiao.playback.audioPlayRequested
import androidx.compose.runtime.*
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.MainActivity
import com.iduanju.jiebudiao.core.plugin.*
import com.iduanju.jiebudiao.music.AppAudioArbiter
import com.iduanju.jiebudiao.ui.player.DecoderCaps
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.util.concurrent.TimeUnit

internal const val AudiobookSkipMs = 15_000L

/** Process-owned spoken-audio session; neither navigation nor screen-off destroys its queue. */
@androidx.annotation.OptIn(UnstableApi::class)
class AudiobookPlayerController(private val context: Context, private val store: AudiobookStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var ticker: Job? = null
    private var generation = 0
    private var exo: ExoPlayer? = null
    internal var mediaSession: MediaSession? = null
        private set
    var book by mutableStateOf<Audiobook?>(null); private set
    var directory by mutableStateOf(AudiobookDirectory()); private set
    var chapterId by mutableStateOf<String?>(null); private set
    var playing by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    private var mediaRequested by mutableStateOf(false)
    internal val canPause: Boolean get() = loading || mediaRequested
    var error by mutableStateOf<String?>(null); private set
    var positionMs by mutableLongStateOf(0); private set
    var durationMs by mutableLongStateOf(0); private set
    var showPlayer by mutableStateOf(false)
    var dismissed by mutableStateOf(false); private set
    var sleepPresetMinutes by mutableStateOf<Int?>(null); private set
    var sleepRemainingSec by mutableStateOf<Int?>(null); private set
    private var sleepAt: Long? = null
    private var loadedChapterId: String? = null
    private var completed = false
    private var retryCount = 0
    private var lastSave = 0L
    private var lastProgress: AudiobookProgress? = null
    private var pendingAdvance = false
    private var listeningSessionStartedAt = 0L
    private var listeningDeletion = 0L
    private val completionTracker = ChapterCompletionTracker()
    val currentIndex: Int by derivedStateOf {
        val id = chapterId ?: return@derivedStateOf -1
        directory.chapters.indexOfFirst { it.id == id }
    }
    val chapter: AudiobookChapter? get() = directory.chapters.getOrNull(currentIndex)
    val hasNext: Boolean get() = currentIndex >= 0 && (currentIndex < directory.chapters.lastIndex || directory.hasMore)
    val hasPrevious: Boolean get() = currentIndex > 0
    val visible: Boolean get() = book != null && !dismissed
    internal val canSeek: Boolean get() = visible && !loading && error == null && durationMs > 0 && loadedChapterId == chapterId && chapterId != null
    private val ownsAudio: Boolean get() = AppAudioArbiter.activeOwner == AppAudioArbiter.Owner.AUDIOBOOK
    private val sourceAvailable by derivedStateOf {
        val source = book?.pluginId
        source == null || IdjApp.instance.plugins.audiobookPlugins().any { it.id == source }
    }

    init {
        AppAudioArbiter.interruptionHooks[this] = AppAudioArbiter.Owner.AUDIOBOOK to {
            if (loading || playing || exo?.playWhenReady == true) pause()
            showPlayer = false
        }
        // Also cancel a chapter still being resolved, before ExoPlayer has acquired audio focus.
        val noisy = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && ownsAudio) {
                    AppAudioArbiter.handleHeadphoneUnplugged()
                    pause()
                }
            }
        }
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            context.registerReceiver(noisy, filter)
        }
    }

    // Playback fully allowed: no private-resolution DNS filtering and no
    // private/non-standard-port refusal at connect time.
    private val client = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .build()

    private suspend fun <T> io(block: () -> T): T = runInterruptible(Dispatchers.IO, block)

    private fun player(): ExoPlayer {
        exo?.let { return it }
        val p = ExoPlayer.Builder(context, DecoderCaps.renderers(context))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(AudiobookSkipMs).setSeekForwardIncrementMs(AudiobookSkipMs).build()
        exo = p
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && (!ownsAudio || loadedChapterId == null)) {
                    p.pause()
                    return
                }
                playing = isPlaying
                if (isPlaying) startTicker() else saveProgress()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                mediaRequested = p.audioPlayRequested
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                    AppAudioArbiter.handleHeadphoneUnplugged()
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                mediaRequested = p.audioPlayRequested
                if (loadedChapterId == null || loadedChapterId != chapterId || p.currentMediaItem?.mediaId != chapterId) return
                if (state == Player.STATE_READY) {
                    loading = false
                    durationMs = p.duration.coerceAtLeast(0)
                }
                if (state == Player.STATE_ENDED && ownsAudio && p.playWhenReady) {
                    val naturalCompletion = completionTracker.end(p.currentMediaItem?.mediaId, p.playWhenReady)
                    if (!naturalCompletion) {
                        if (completionTracker.wasEndedBySeek()) {
                            completed = false
                            p.pause()
                            saveProgress()
                        }
                        return
                    }
                    completed = true
                    book?.let { b -> chapterId?.let { store.markListened(b, it) } }
                    saveProgress()
                    if (sleepPresetMinutes == 0) {
                        setSleep(null)
                        pause()
                    } else if (hasNext) next() else pause()
                }
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) completionTracker.seek(newPosition.positionMs, p.duration)
            }

            override fun onPlayerError(failure: PlaybackException) {
                if (loadedChapterId == null || loadedChapterId != chapterId || p.currentMediaItem?.mediaId != chapterId) return
                if (!ownsAudio || !p.playWhenReady) return
                saveProgress()
                if (retryCount++ == 0) {
                    val current = book ?: return
                    launchLoad(current, chapterId, directory, positionMs, continueAfterCompleted = false, resetRetry = false)
                } else {
                    loading = false
                    pausePlayer()
                    error = "本章播放失败，请重试：${failure.errorCodeName}"
                    AppAudioArbiter.release(AppAudioArbiter.Owner.AUDIOBOOK)
                }
            }
        })
        val controls = object : ForwardingPlayer(p) {
            override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon()
                .addIf(Player.COMMAND_SEEK_TO_NEXT, this@AudiobookPlayerController.hasNext)
                .addIf(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, this@AudiobookPlayerController.hasNext)
                .addIf(Player.COMMAND_SEEK_TO_PREVIOUS, this@AudiobookPlayerController.hasPrevious)
                .addIf(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, this@AudiobookPlayerController.hasPrevious).build()
            override fun isCommandAvailable(command: Int) = availableCommands.contains(command)
            override fun hasNextMediaItem() = this@AudiobookPlayerController.hasNext
            override fun hasPreviousMediaItem() = this@AudiobookPlayerController.hasPrevious
            override fun seekToNext() = this@AudiobookPlayerController.next()
            override fun seekToNextMediaItem() = this@AudiobookPlayerController.next()
            override fun seekToPrevious() = this@AudiobookPlayerController.previous()
            override fun seekToPreviousMediaItem() = this@AudiobookPlayerController.previous()
            override fun play() = resume()
            override fun pause() = this@AudiobookPlayerController.pause()
            override fun stop() = this@AudiobookPlayerController.stop()
            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (playWhenReady) resume() else this@AudiobookPlayerController.pause()
            }
        }
        val intent = Intent(context, MainActivity::class.java).putExtra("route", "audiobook/player")
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        mediaSession = MediaSession.Builder(context, controls).setId("idj-audiobook")
            .setSessionActivity(PendingIntent.getActivity(context, 1003, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build()
        return p
    }

    fun start(book: Audiobook, chapter: AudiobookChapter? = null, directory: AudiobookDirectory = AudiobookDirectory()) {
        start(book, chapter, directory, history = null)
    }

    internal fun toggleDiscoveryBook(book: Audiobook) {
        if (visible && this.book?.key == book.key) toggle()
        else start(book, null, AudiobookDirectory(), history = null, expand = false)
    }

    internal fun isCurrent(record: AudiobookProgress) =
        visible && book?.key == record.book.key && chapterId == record.chapterId

    internal fun start(record: AudiobookProgress, rewind: Boolean): Long {
        val live = isCurrent(record) && loadedChapterId == record.chapterId
        val position = if (live) exo?.currentPosition ?: positionMs else record.positionMs
        val startAt = if (rewind) (position - AudiobookSkipMs).coerceAtLeast(0L) else position.coerceAtLeast(0L)
        if (rewind && live && playing && durationMs > 0) {
            seek(startAt)
        } else {
            val history = record.copy(positionMs = startAt, completed = !rewind && record.completed)
            val chapters = if (live && error == null) directory else AudiobookDirectory()
            start(record.book, null, chapters, history)
        }
        return startAt
    }

    private fun start(book: Audiobook, chapter: AudiobookChapter?, directory: AudiobookDirectory,
        history: AudiobookProgress?, expand: Boolean = history == null) {
        saveProgress()
        listeningSessionStartedAt = store.beginListening()
        listeningDeletion = store.historyDeletion(book.key)
        lastProgress = null
        val progress = history ?: store.progress(book)
        val target = chapter?.id ?: progress?.chapterId
        val resume = progress?.takeIf { it.chapterId == target }
        launchLoad(book, target, directory, resume?.takeUnless { it.completed }?.positionMs ?: 0, chapter == null && resume?.completed == true)
        showPlayer = expand
    }

    private fun launchLoad(
        requestedBook: Audiobook, target: String?, initial: AudiobookDirectory, position: Long,
        continueAfterCompleted: Boolean, resetRetry: Boolean = true,
    ) {
        job?.cancel()
        val token = ++generation
        val autoAdvance = completed && exo?.playWhenReady == true
        loading = true // Keep the foreground service across chapter-resolution gaps.
        loadedChapterId = null
        lastProgress = null
        book = requestedBook
        chapterId = target
        directory = initial
        positionMs = position.coerceAtLeast(0)
        durationMs = 0
        completed = false
        dismissed = false
        error = null
        pendingAdvance = continueAfterCompleted
        if (resetRetry) retryCount = 0
        AppAudioArbiter.claim(AppAudioArbiter.Owner.AUDIOBOOK)
        job = scope.launch {
            try {
                val p = player()
                if (!AudiobookPlaybackService.prepare(context)) {
                    throw IllegalStateException("系统暂不允许启动后台播放，请返回听书页面后重试")
                }
                if (!autoAdvance) pausePlayer()
                val provider = io { IdjApp.instance.plugins.audiobook(requestedBook.pluginId) }
                var dir = initial
                while (dir.hasMore && (if (target == null) dir.chapters.isEmpty() else dir.chapters.none { it.id == target })) {
                    dir = dir.append(io { provider.chapters(requestedBook.id, dir) })
                    ensureActive()
                    directory = dir
                }
                var index = if (target == null) 0 else dir.chapters.indexOfFirst { it.id == target }
                if (index < 0) throw PluginException("E_NOT_FOUND", "上次收听的章节已移除，请从目录选择章节")
                var advance = continueAfterCompleted
                if (advance) {
                    if (index == dir.chapters.lastIndex && dir.hasMore) dir = dir.append(io { provider.chapters(requestedBook.id, dir) })
                    if (index < dir.chapters.lastIndex) index++ else advance = false
                }
                val chosen = dir.chapters.getOrNull(index) ?: throw PluginException("E_NOT_FOUND", "暂无可播放章节")
                directory = dir
                chapterId = chosen.id
                pendingAdvance = false
                if (advance) positionMs = 0
                val audio = io { provider.play(requestedBook.id, chosen.id) }
                ensureActive()
                val instance = io { IdjApp.instance.plugins.video(requestedBook.pluginId).inst }
                ensureActive()
                if (token != generation || !ownsAudio) return@launch
                if (!sourceAvailable) {
                    throw PluginException("E_UNSUPPORTED", "听书源已停用或移除")
                }
                // Playback fully allowed per request/hop: no whitelist/endpoint
                // policy check; redirects followed manually, plugin cookies
                // attached per hop as before.
                val mediaClient = client.newBuilder().followRedirects(false).followSslRedirects(false)
                    .addInterceptor { chain ->
                    var request = chain.request()
                    var hops = 0
                    while (true) {
                        if (IdjApp.instance.plugins.audiobookPlugins().none { it.id == requestedBook.pluginId }) throw IOException("听书源已停用或移除")
                        val url = request.url.toString()
                        val builder = request.newBuilder().removeHeader("Cookie")
                        val cookies = instance.host.cookiesForUrl(url)
                        if (cookies.isNotEmpty()) builder.header("Cookie", cookies.joinToString("; ") { "${it.name}=${it.value}" })
                        val response = chain.proceed(builder.build())
                        if (response.code !in listOf(301, 302, 303, 307, 308)) return@addInterceptor response
                        val location = response.header("Location")
                        response.close()
                        if (hops++ >= 5 || location == null) throw IOException("音频重定向异常")
                        val next = url.toHttpUrlOrNull()?.resolve(location) ?: throw IOException("音频重定向地址无效")
                        request = request.newBuilder().url(next).build()
                    }
                    @Suppress("UNREACHABLE_CODE")
                    throw IOException("音频重定向异常")
                }.build()
                val metadata = MediaMetadata.Builder().setTitle(chosen.title).setArtist(requestedBook.narrator.ifBlank { requestedBook.author })
                    .setAlbumTitle(requestedBook.title).build()
                val item = MediaItem.Builder().setUri(audio.url).setMediaId(chosen.id).setMediaMetadata(metadata)
                    .apply {
                        if (audio.format == "hls" || audio.url.substringBefore('?').endsWith(".m3u8", true)) setMimeType(MimeTypes.APPLICATION_M3U8)
                    }.build()
                completionTracker.begin(chosen.id)
                p.setMediaSource(DefaultMediaSourceFactory(OkHttpDataSource.Factory(mediaClient)
                    .setDefaultRequestProperties(audio.headers)).createMediaSource(item), if (advance) 0 else position)
                loadedChapterId = chosen.id
                positionMs = if (advance) 0 else position
                applyStoredSpeed()
                p.prepare()
                p.play()
                startTicker()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == generation) {
                    loading = false
                    pausePlayer()
                    error = (e as? PluginException)?.friendly ?: e.message ?: "加载失败，请重试"
                    AppAudioArbiter.release(AppAudioArbiter.Owner.AUDIOBOOK)
                }
            }
        }
    }

    fun toggle() { if (canPause) pause() else resume() }

    fun resume() {
        val b = book ?: return
        if (completed && hasNext) { next(); return }
        // Re-resolve after pauses as signed URLs may expire while the app is idle.
        launchLoad(b, chapterId, directory, if (completed) 0 else positionMs, pendingAdvance)
    }

    fun pause() {
        job?.cancel()
        generation++
        loading = false
        pausePlayer()
        saveProgress()
    }

    private fun pausePlayer() {
        exo?.pause()
        if (loadedChapterId == null) exo?.clearMediaItems()
        playing = false
        if (!loading) AudiobookPlaybackService.cancelPreparation()
    }

    fun stop() {
        pause()
        setSleep(null)
        dismissed = true
        showPlayer = false
        ticker?.cancel()
        loadedChapterId = null
        mediaSession?.release()
        mediaSession = null
        exo?.release()
        exo = null
        context.stopService(Intent(context, AudiobookPlaybackService::class.java))
        AppAudioArbiter.release(AppAudioArbiter.Owner.AUDIOBOOK)
    }

    fun next() = move(1)
    fun previous() = move(-1)

    private fun move(delta: Int) {
        val b = book ?: return
        val index = currentIndex
        if (index < 0 || index + delta < 0) return
        saveProgress()
        if (index + delta < directory.chapters.size) {
            launchLoad(b, directory.chapters[index + delta].id, directory, 0, false)
        } else if (delta > 0 && directory.hasMore) {
            launchLoad(b, chapterId, directory, 0, true)
        }
    }

    fun seek(position: Long) {
        if (loadedChapterId != chapterId || durationMs <= 0) return
        completionTracker.seek(position.coerceIn(0, durationMs), durationMs)
        exo?.seekTo(position.coerceIn(0, durationMs))
        positionMs = position.coerceIn(0, durationMs)
        completed = false
        captureProgress()
    }

    fun setSpeed(speed: Float) {
        store.updateSpeed(speed)
        applyStoredSpeed()
    }

    internal fun applyStoredSpeed() {
        exo?.setPlaybackSpeed(store.speed)
    }

    /** null cancels, 0 means end of current chapter, otherwise minutes on a monotonic clock. */
    fun setSleep(minutes: Int?) {
        sleepPresetMinutes = minutes
        sleepRemainingSec = minutes?.takeIf { it > 0 }?.times(60)
        sleepAt = minutes?.takeIf { it > 0 }?.let { SleepTimer.deadline(it) }
        if (minutes != null) startTicker()
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                if (!sourceAvailable) {
                    stop()
                    dismissed = false
                    error = "听书源已停用或移除，请重新启用后收听"
                    break
                }
                val p = exo
                if (loadedChapterId != null && loadedChapterId == chapterId && p != null) {
                    positionMs = p.currentPosition.coerceAtLeast(0)
                    durationMs = p.duration.coerceAtLeast(0)
                    if (p.isPlaying && SystemClock.elapsedRealtime() - lastSave >= 5000) captureProgress()
                }
                sleepAt?.let { deadline ->
                    val remaining = SleepTimer.secondsLeft(deadline)
                    if (remaining <= 0) { pause(); setSleep(null) }
                    else sleepRemainingSec = remaining
                }
                if (!playing && !loading && sleepAt == null) break
                delay(500)
            }
        }
    }

    fun saveProgress() {
        captureProgress()
        store.flushProgress()
    }

    private fun captureProgress() {
        val b = book ?: return
        val ch = chapter ?: return
        val p = exo ?: return
        if (loadedChapterId != ch.id || p.playbackState == Player.STATE_IDLE) return
        positionMs = p.currentPosition.coerceAtLeast(0)
        durationMs = p.duration.coerceAtLeast(0)
        lastSave = SystemClock.elapsedRealtime()
        val progress = AudiobookProgress(b, ch.id, ch.title, positionMs, durationMs, updatedAtMs = 0L, completed = completed)
        if (progress == lastProgress || listeningDeletion != store.historyDeletion(b.key)) return
        store.save(progress, listeningSessionStartedAt)
        lastProgress = progress
    }
}
