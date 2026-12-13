package com.iduanju.jiebudiao.audiobook

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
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
import com.iduanju.jiebudiao.core.util.NetGuard
import com.iduanju.jiebudiao.music.AppAudioArbiter
import com.iduanju.jiebudiao.novel.GuardedMediaSocketFactory
import com.iduanju.jiebudiao.ui.player.DecoderCaps
import kotlinx.coroutines.*
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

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
    var error by mutableStateOf<String?>(null); private set
    var positionMs by mutableLongStateOf(0); private set
    var durationMs by mutableLongStateOf(0); private set
    var showPlayer by mutableStateOf(false)
    var dismissed by mutableStateOf(false); private set
    var sleepLabel by mutableStateOf("定时"); private set
    private var sleepAt: Long? = null
    private var stopAfterChapter = false
    private var loadedChapterId: String? = null
    private var completed = false
    private var retryCount = 0
    private var lastSave = 0L
    private var pendingAdvance = false
    private var listeningSessionStartedAt = 0L
    private val completionTracker = ChapterCompletionTracker()
    val chapter: AudiobookChapter? get() = directory.chapters.firstOrNull { it.id == chapterId }
    val currentIndex: Int get() = directory.chapters.indexOfFirst { it.id == chapterId }
    val hasNext: Boolean get() = currentIndex >= 0 && (currentIndex < directory.chapters.lastIndex || directory.hasMore)
    val hasPrevious: Boolean get() = currentIndex > 0
    val visible: Boolean get() = book != null && !dismissed

    init {
        AppAudioArbiter.interruptionHooks[this] = AppAudioArbiter.Owner.AUDIOBOOK to { pause(); showPlayer = false }
        // Also cancel a chapter still being resolved, before ExoPlayer has acquired audio focus.
        val noisy = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY &&
                    AppAudioArbiter.activeOwner == AppAudioArbiter.Owner.AUDIOBOOK) {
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

    private val client = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .socketFactory(GuardedMediaSocketFactory())
        .dns(object : Dns {
            // Filter, don't reject the whole batch: whenever a usable public or fake-exempt address
            // exists the blocked companions are dropped here, so the socket factory downstream never
            // sees a blocked address from the batch. Only a batch with no usable address at all
            // (all blocked) throws, carrying the host and every resolved address.
            override fun lookup(hostname: String): List<InetAddress> {
                val addresses = Dns.SYSTEM.lookup(hostname)
                val filtered = NetGuard.filterUsableAddresses(hostname, addresses)
                if (filtered.blockedDetail != null || filtered.usable.isEmpty()) {
                    throw IOException("音频地址解析到内网 ${filtered.blockedDetail ?: "host=$hostname addrs=[${addresses.joinToString(", ") { it.hostAddress ?: "" }}]"}")
                }
                return filtered.usable
            }
        }).build()

    private suspend fun <T> io(block: () -> T): T = runInterruptible(Dispatchers.IO, block)

    private fun player(): ExoPlayer {
        exo?.let { return it }
        val p = ExoPlayer.Builder(context, DecoderCaps.renderers(context))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(15_000).setSeekForwardIncrementMs(15_000).build()
        exo = p
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (isPlaying) {
                    AppAudioArbiter.claim(AppAudioArbiter.Owner.AUDIOBOOK)
                    try {
                        context.startService(Intent(context, AudiobookPlaybackService::class.java))
                    } catch (_: IllegalStateException) {
                        p.pause()
                        error = "系统暂不允许启动后台播放，请返回听书页面后重试"
                    }
                    startTicker()
                } else saveProgress()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                    AppAudioArbiter.handleHeadphoneUnplugged()
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    loading = false
                    durationMs = p.duration.coerceAtLeast(0)
                }
                if (state == Player.STATE_ENDED && loadedChapterId == chapterId) {
                    completed = true
                    if (completionTracker.end(p.currentMediaItem?.mediaId, p.playWhenReady)) {
                        book?.let { b -> chapterId?.let { store.markListened(b, it) } }
                    }
                    saveProgress()
                    if (stopAfterChapter) {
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
                saveProgress()
                if (retryCount++ == 0) {
                    val current = book ?: return
                    launchLoad(current, chapterId, directory, positionMs, continueAfterCompleted = false, resetRetry = false)
                } else {
                    loading = false
                    error = "本章播放失败，请重试：${failure.errorCodeName}"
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
        saveProgress()
        listeningSessionStartedAt = store.beginListening()
        val progress = store.progress(book)
        val target = chapter?.id ?: progress?.chapterId
        val resume = progress?.takeIf { it.chapterId == target }
        launchLoad(book, target, directory, resume?.takeUnless { it.completed }?.positionMs ?: 0, chapter == null && resume?.completed == true)
        showPlayer = true
    }

    private fun launchLoad(
        requestedBook: Audiobook, target: String?, initial: AudiobookDirectory, position: Long,
        continueAfterCompleted: Boolean, resetRetry: Boolean = true,
    ) {
        job?.cancel()
        val token = ++generation
        loading = true // Keep the foreground service across chapter-resolution gaps.
        exo?.pause()
        loadedChapterId = null
        exo?.stop()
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
                val provider = io { IdjApp.instance.plugins.audiobook(requestedBook.pluginId) }
                var dir = initial
                while (dir.hasMore && (if (target == null) dir.chapters.isEmpty() else dir.chapters.none { it.id == target })) {
                    dir = dir.append(io { provider.chapters(requestedBook.id, dir) })
                    ensureActive()
                    directory = dir
                }
                var index = if (target == null) 0 else dir.chapters.indexOfFirst { it.id == target }
                if (index < 0) throw PluginException("E_NOT_FOUND", "上次收听的章节已移除，请从目录选择章节")
                if (continueAfterCompleted) {
                    if (index == dir.chapters.lastIndex && dir.hasMore) dir = dir.append(io { provider.chapters(requestedBook.id, dir) })
                    if (index < dir.chapters.lastIndex) index++
                    else throw PluginException("E_NOT_FOUND", "已听完当前目录，可从章节列表重新收听")
                }
                val chosen = dir.chapters.getOrNull(index) ?: throw PluginException("E_NOT_FOUND", "暂无可播放章节")
                directory = dir
                chapterId = chosen.id
                pendingAdvance = false
                if (continueAfterCompleted) positionMs = 0
                val audio = io { provider.play(requestedBook.id, chosen.id) }
                ensureActive()
                if (token != generation) return@launch
                val instance = io { IdjApp.instance.plugins.video(requestedBook.pluginId).inst }
                ensureActive()
                if (IdjApp.instance.plugins.audiobookPlugins().none { it.id == requestedBook.pluginId }) {
                    throw PluginException("E_UNSUPPORTED", "听书源已停用或移除")
                }
                val pluginId = requestedBook.pluginId
                // Exact IP:port pairs the socket layer may dial on a non-standard port:
                // manifest-declared endpoints that are still in the persisted grant set.
                // Re-read on every connect (and the interceptor below re-fetches the unified
                // policy on every request/hop), so revoking a grant blocks the next
                // request/connection instead of only the next chapter. The captured host's
                // own grant snapshot is deliberately not trusted here: removeEndpoint closes
                // the live instance but cannot reach this already-built client.
                val grantedSocketEndpoints = {
                    val granted = IdjApp.instance.plugins.grantedEndpoints(pluginId).toSet()
                    instance.bundle.manifest.endpoints
                        .filter { it.canonical in granted }
                        .map { it.host.lowercase() to it.port }.toSet()
                }
                val mediaClient = client.newBuilder().followRedirects(false).followSslRedirects(false)
                    .socketFactory(GuardedMediaSocketFactory(grantedSocketEndpoints))
                    .addInterceptor { chain ->
                    var request = chain.request()
                    var hops = 0
                    while (true) {
                        val url = request.url.toString()
                        try {
                            // Unified policy, fresh per hop: endpoint channel = declared +
                            // still-granted exact scheme/IP/port (PluginStore.MediaPolicy);
                            // otherwise the domain channel keeps its https/443 whitelist
                            // (incl. user-granted domains). An IP literal has no domain
                            // channel, so a redirect to a private address, a different IP,
                            // a different port/scheme, or a just-revoked endpoint fails here
                            // before any socket is opened; the socket factory re-checks the
                            // exact IP:port again at connect time.
                            if (IdjApp.instance.plugins.mediaPolicy(pluginId)?.isGrantedEndpoint(request.url) != true) {
                                AudiobookMediaPolicy.requireAllowed(url, instance.host.currentMediaPolicy())
                            }
                        } catch (e: PluginException) { throw IOException(e.friendly, e) }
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
                val p = player()
                completionTracker.begin(chosen.id)
                p.setMediaSource(DefaultMediaSourceFactory(OkHttpDataSource.Factory(mediaClient)
                    .setDefaultRequestProperties(audio.headers)).createMediaSource(item), if (continueAfterCompleted) 0 else position)
                loadedChapterId = chosen.id
                positionMs = if (continueAfterCompleted) 0 else position
                p.setPlaybackSpeed(store.speed)
                p.prepare()
                p.play()
                startTicker()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token == generation) {
                    loading = false
                    error = (e as? PluginException)?.friendly ?: e.message ?: "加载失败，请重试"
                }
            }
        }
    }

    fun toggle() { if (playing || loading) pause() else resume() }

    fun resume() {
        val b = book ?: return
        listeningSessionStartedAt = store.beginListening()
        if (completed && hasNext) { next(); return }
        // Re-resolve after pauses as signed URLs may expire while the app is idle.
        launchLoad(b, chapterId, directory, if (completed) 0 else positionMs, pendingAdvance)
    }

    fun pause() {
        job?.cancel()
        generation++
        loading = false
        exo?.pause()
        playing = false
        saveProgress()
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

    /** Extend only the directory; a concurrent book/chapter switch owns its newer snapshot. */
    suspend fun loadMoreChapters() {
        val currentBook = book ?: return
        val before = directory
        if (!before.hasMore) return
        val page = io { IdjApp.instance.plugins.audiobook(currentBook.pluginId).chapters(currentBook.id, before) }
        if (book?.key == currentBook.key && directory == before) directory = before.append(page)
    }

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
        saveProgress()
    }

    fun setSpeed(speed: Float) { store.updateSpeed(speed); exo?.setPlaybackSpeed(store.speed) }

    /** null cancels, 0 means end of current chapter, otherwise minutes on a monotonic clock. */
    fun setSleep(minutes: Int?) {
        stopAfterChapter = minutes == 0
        sleepAt = minutes?.takeIf { it > 0 }?.let { SystemClock.elapsedRealtime() + it * 60_000L }
        sleepLabel = when (minutes) { null -> "定时"; 0 -> "本章结束"; else -> "$minutes 分钟" }
        if (minutes != null) startTicker()
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                val current = book
                if (current != null && IdjApp.instance.plugins.audiobookPlugins().none { it.id == current.pluginId }) {
                    stop()
                    error = "听书源已停用或移除，请重新启用后收听"
                    break
                }
                val p = exo
                if (loadedChapterId != null && loadedChapterId == chapterId && p != null) {
                    positionMs = p.currentPosition.coerceAtLeast(0)
                    durationMs = p.duration.coerceAtLeast(0)
                    if (p.isPlaying && SystemClock.elapsedRealtime() - lastSave >= 5000) saveProgress()
                }
                sleepAt?.let { deadline ->
                    val remaining = deadline - SystemClock.elapsedRealtime()
                    if (remaining <= 0) { pause(); setSleep(null) }
                    else sleepLabel = "${(remaining + 59_999) / 60_000} 分钟"
                }
                if (!playing && !loading && sleepAt == null) break
                delay(500)
            }
        }
    }

    fun saveProgress() {
        val b = book ?: return
        val ch = chapter ?: return
        val p = exo ?: return
        if (loadedChapterId != ch.id || p.playbackState == Player.STATE_IDLE) return
        positionMs = p.currentPosition.coerceAtLeast(0)
        durationMs = p.duration.coerceAtLeast(0)
        store.save(AudiobookProgress(b, ch.id, ch.title, positionMs, durationMs, System.currentTimeMillis(), completed), listeningSessionStartedAt)
        lastSave = SystemClock.elapsedRealtime()
    }
}
