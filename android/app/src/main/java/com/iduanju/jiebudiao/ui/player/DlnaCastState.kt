package com.iduanju.jiebudiao.ui.player

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URI
import java.util.concurrent.atomic.AtomicReference

internal class DlnaPlayback(val device: DlnaDevice, val uri: String) {
    enum class Media { OURS, OTHER, UNKNOWN }

    private val directory = URI(uri).resolve(".")
    private var lastPosition: Long? = null
    private var stationaryPolls = 0
    private var failures = 0
    private var otherPolls = 0
    var confirmedPosition: Long? = null
        private set

    fun media(track: String?): Media {
        if (track.isNullOrBlank()) return Media.UNKNOWN
        val resource = runCatching { URI(track) }.getOrNull() ?: return Media.UNKNOWN
        if (!resource.isAbsolute || resource.host == null) return Media.UNKNOWN
        return if (resource.resolve(".") == directory) Media.OURS else Media.OTHER
    }

    fun keep(traffic: Boolean, status: Dlna.Status?): Boolean {
        val media = media(status?.track)
        val position = status?.position
        if (media == Media.OURS && position != null) confirmedPosition = position
        otherPolls = if (!traffic && media == Media.OTHER) otherPolls + 1 else 0
        if (otherPolls > 0) {
            failures = 0
            return otherPolls < 2
        }
        val active = when (status?.transport) {
            "PLAYING", "PAUSED_PLAYBACK", "PAUSED", "TRANSITIONING", "BUFFERING" -> true
            else -> false
        }
        if (traffic || active) {
            lastPosition = null
            stationaryPolls = 0
            failures = 0
            return true
        }
        if (position == null) return ++failures < 2
        failures = 0
        stationaryPolls = if (position == lastPosition) stationaryPolls + 1 else 0
        lastPosition = position
        return stationaryPolls < 6
    }
}

private object DlnaCleanup {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun stop(playback: DlnaPlayback) {
        scope.launch {
            try {
                Dlna.stop(playback)
            } finally {
                Dlna.forget(playback)
            }
        }
    }
}

@Stable
internal class DlnaCastState(private val context: Context, private val session: PlayerSession, private val scope: CoroutineScope) {
    private class Connection(val playback: DlnaPlayback, val proxy: DlnaProxy, val startAt: Long, val wasPlaying: Boolean)

    private val episode = session.episode
    private val replay = session.replay
    private var connection by mutableStateOf<Connection?>(null)
    private val startingProxy = AtomicReference<DlnaProxy?>()
    private var job: Job? = null
    private var monitor: Job? = null
    private var disposed = false
    private val current get() = !disposed && episode == session.episode && replay == session.replay
    val active get() = connection?.playback?.device
    var devices by mutableStateOf<List<DlnaDevice>>(emptyList()); private set
    var status by mutableStateOf<String?>(null); private set
    val loading get() = status != null
    var error by mutableStateOf<String?>(null); private set
    var dialog by mutableStateOf(false)

    private fun monitorConnection(cast: Connection) {
        monitor = scope.launch {
            val playback = cast.playback
            while (connection === cast) {
                delay(30_000L)
                val traffic = cast.proxy.recentTraffic()
                val status = if (traffic) null else Dlna.status(playback)
                if (!current || connection !== cast) return@launch
                if (Dlna.isCurrent(playback) && playback.keep(traffic || cast.proxy.recentTraffic(), status)) continue
                Dlna.forget(playback)
                cast.proxy.stop()
                connection = null
                playback.confirmedPosition?.let(session::saveDlnaPosition)
                session.hint = "投屏已结束"
            }
        }
    }

    private fun runOperation(message: String, action: suspend () -> Unit) {
        if (!current || loading) return
        status = message
        error = null
        job = scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (exception: Exception) {
                if (current) error = exception.message ?: "投屏操作失败"
            } finally {
                status = null
            }
        }
    }

    fun open() {
        dialog = true
        if (active == null) discover()
    }

    fun discover() = runOperation("正在搜索设备…") {
        devices = Dlna.discover(context)
        if (devices.isEmpty()) error = "未发现投屏设备，请确认手机与电视连接同一 Wi-Fi。"
    }

    private suspend fun finish(cast: Connection): Long? {
        monitor?.cancel()
        val owned = try {
            Dlna.stop(cast.playback).also {
                if (!current || connection !== cast) throw CancellationException("投屏请求已失效")
            }
        } finally {
            Dlna.forget(cast.playback)
            if (connection === cast) {
                connection = null
                cast.proxy.stop()
            }
        }
        val position = owned?.position ?: cast.playback.confirmedPosition
        if (position != null && !session.live) session.saveDlnaPosition(position)
        if (owned == null) return null
        if (!owned.stopped) error("已断开本机投屏，请在原设备上确认播放已停止。")
        return if (session.live) 0L else position ?: cast.startAt
    }

    fun cast(device: DlnaDevice) = runOperation("正在连接…") {
        val stream = session.stream ?: error("视频流已失效")
        if (!Dlna.eligible(stream)) error("当前视频为 CENC 加密流，不支持 DLNA 投屏。")
        val previous = connection
        val wasPlaying = previous?.wasPlaying ?: session.playRequested
        val startAt = when {
            previous != null -> finish(previous) ?: error("无法确认原设备的播放内容，已断开本机投屏。")
            session.live -> 0L
            else -> session.clock.pos
        }
        val pluginId = session.endpointPluginId
        var pendingPlayback: DlnaPlayback? = null
        try {
            val proxy = withContext(Dispatchers.IO) {
                DlnaProxy.start(context, stream, pluginId, device.controlUrl).also(startingProxy::set)
            }
            if (!current) return@runOperation
            val playback = Dlna.beginPlay(device, proxy.url)
            pendingPlayback = playback
            val title = episode?.title ?: session.detail?.title ?: "视频"
            val result = Dlna.play(playback, title, stream, startAt, proxy.cover(session.detail?.cover))
            if (!current || !Dlna.isCurrent(playback)) return@runOperation
            val cast = Connection(playback, proxy, startAt, wasPlaying)
            connection = cast
            pendingPlayback = null
            startingProxy.set(null)
            dialog = false
            result.warning?.let { session.hint = it }
            session.pauseForDlna()
            monitorConnection(cast)
        } finally {
            startingProxy.getAndSet(null)?.stop()
            pendingPlayback?.let(DlnaCleanup::stop)
        }
    }

    fun disconnect() = runOperation("正在断开投屏…") {
        val cast = connection ?: return@runOperation
        val position = finish(cast)
        if (position != null) session.resumeAfterDlna(position, cast.wasPlaying)
        else session.hint = "已断开本机投屏"
        dialog = false
    }

    fun dispose() {
        disposed = true
        monitor?.cancel()
        job?.cancel()
        startingProxy.getAndSet(null)?.stop()
        connection?.let { cast ->
            cast.proxy.stop()
            DlnaCleanup.stop(cast.playback)
        }
        connection = null
    }
}
