package com.iduanju.jiebudiao.core.live

import com.iduanju.jiebudiao.core.hongguo.HGDanmaku
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicReference

/** Collect only for the foreground player's adopted configuration; cancellation releases ownership. */
object LiveDanmakuBridge {
    private val client by lazy {
        OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
    }
    private val transport = LiveDanmakuTransport({ request, listener -> client.newWebSocket(request, listener) })

    fun messages(config: LiveDanmaku, onStatus: (String) -> Unit = {}): Flow<HGDanmaku> = transport.messages(config, onStatus)
}

internal class LiveDanmakuTransport(
    private val connect: (Request, WebSocketListener) -> WebSocket,
    private val nanoTime: () -> Long = System::nanoTime,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val takeover = Mutex()
    private val owner = AtomicReference<Job?>()
    private data class Delivery(val attempt: Job, val item: HGDanmaku)

    fun messages(config: LiveDanmaku, onStatus: (String) -> Unit = {}): Flow<HGDanmaku> = flow {
        // The data class is publicly constructible. Reuse the declaration validator before any I/O.
        val source = LiveDanmaku.parse(JSONObject().apply {
            put("protocol", config.protocol)
            put("roomId", config.roomId)
            put("wsUrl", config.wsUrl)
            config.userId?.let { put("params", JSONObject().put("userId", it)) }
        }) ?: return@flow

        coroutineScope {
            val queue = Channel<Delivery>(30, BufferOverflow.DROP_OLDEST)
            val worker = launch(dispatcher, start = CoroutineStart.LAZY) {
                val request = Request.Builder().url(source.wsUrl).apply {
                    source.origin?.let { header("Origin", it) }
                }.build()
                val admission = Admission()
                var backoffMs = 1_000L
                var lastStatus = ""
                fun report(status: String) {
                    if (lastStatus == status) return
                    lastStatus = status
                    onStatus(status)
                }
                while (isActive) {
                    var stable = false
                    launch {
                        val generation = coroutineContext.job
                        val attempt = Attempt(generation)
                        try {
                            var received = false
                            attempt.run(request, source.codec(), onConnected = {
                                if (!received) report("已连接，等待弹幕")
                            }) { text, color, arrivalNs ->
                                generation.ensureActive()
                                admission.accept(text, color, arrivalNs)?.let {
                                    if (!received) {
                                        received = true
                                        report("已收到弹幕")
                                    }
                                    queue.trySend(Delivery(generation, it))
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Network, send and codec errors end only this attempt. Never log payloads.
                        } finally {
                            stable = attempt.stable()
                        }
                    }.join()
                    ensureActive()
                    report("连接中断，正在重试")
                    if (stable) backoffMs = 1_000L
                    delay(backoffMs)
                    backoffMs = minOf(backoffMs * 2, 8_000L)
                }
            }
            takeover.withLock {
                owner.get()?.let { previous ->
                    previous.cancel()
                    previous.join() // includes socket cancellation, even during a handshake
                }
                ensureActive()
                owner.set(worker)
                worker.invokeOnCompletion {
                    owner.compareAndSet(worker, null)
                    queue.close()
                }
                worker.start()
            }
            for (delivery in queue) {
                if (delivery.attempt.isActive) emit(delivery.item)
            }
        }
    }

    private data class Frame(val bytes: ByteString, val arrivalNs: Long)

    /** Only the attempt coroutine touches the codec. OkHttp callbacks never wait for the consumer. */
    private inner class Attempt(private val generation: Job) : WebSocketListener() {
        private val opened = CompletableDeferred<Long>()
        private val frames = Channel<Frame>(8)
        private var openedNs: Long? = null
        @Volatile private var lastInboundNs = 0L

        fun stable() = openedNs?.let { nanoTime() - it >= 20_000_000_000L } == true

        override fun onOpen(webSocket: WebSocket, response: Response) {
            val now = nanoTime()
            lastInboundNs = now
            if (!generation.isActive || !opened.complete(now)) webSocket.cancel()
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (generation.isActive) lastInboundNs = nanoTime()
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (!generation.isActive) return
            if (bytes.size > MAX_LIVE_FRAME_BYTES) {
                generation.cancel()
                return
            }
            val now = nanoTime()
            lastInboundNs = now
            // A dropped binary message could contain part of a packet. Reconnect instead of guessing.
            if (frames.trySend(Frame(bytes, now)).isFailure) generation.cancel()
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = generation.cancel()
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = generation.cancel()
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = generation.cancel()

        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        suspend fun run(request: Request, codec: LiveCodec, onConnected: () -> Unit, emit: (String, String, Long) -> Unit) {
            generation.ensureActive()
            val socket = connect(request, this)
            fun send(bytes: ByteArray) {
                generation.ensureActive()
                check(socket.send(bytes.toByteString()))
            }
            try {
                openedNs = withTimeout(7_000L) { opened.await() }
                send(codec.hello())
                if (codec.ready) onConnected()
                val heartbeatNs = codec.heartbeatMs * 1_000_000L
                // Before Douyu loginres this is the ACK deadline. Huya starts ready.
                var next = nanoTime() + if (codec.ready) heartbeatNs else 12_000_000_000L
                while (generation.isActive) {
                    val now = nanoTime()
                    val idleLeft = 100_000_000_000L - (now - lastInboundNs)
                    if (idleLeft <= 0) return
                    if (next - now <= 0) {
                        if (!codec.ready) return
                        send(codec.heartbeat())
                        next = nanoTime() + heartbeatNs
                        continue
                    }
                    val waitNs = minOf(idleLeft, next - now)
                    // Select atomically so an expiring timer cannot consume and lose a partial packet.
                    val frame = select<Frame?> {
                        frames.onReceive { it }
                        onTimeout((waitNs + 999_999L) / 1_000_000L) { null }
                    } ?: continue
                    generation.ensureActive()
                    val ready = codec.ready
                    codec.receive(frame.bytes.toByteArray(), ::send) { text, color ->
                        emit(text, color, frame.arrivalNs)
                    }
                    if (!ready && codec.ready) {
                        onConnected()
                        next = nanoTime() + heartbeatNs
                    }
                }
            } finally {
                socket.cancel()
                frames.cancel()
            }
        }
    }

    internal class Admission {
        private val admitted = ArrayDeque<Long>(30)
        private val rgb = Regex("#[0-9a-fA-F]{6}")

        fun accept(raw: String, color: String, arrivalNs: Long): HGDanmaku? {
            while (admitted.isNotEmpty() && arrivalNs - admitted.first() >= 1_000_000_000L) {
                admitted.removeFirst()
            }
            if (admitted.size >= 30) return null
            val text = raw.filterNot { it.isISOControl() || it == '\u2028' || it == '\u2029' }.trim()
            if (text.isEmpty()) return null
            val end = if (text.codePointCount(0, text.length) > 120) text.offsetByCodePoints(0, 120) else text.length
            admitted.addLast(arrivalNs)
            return HGDanmaku(
                time = arrivalNs / 1e9,
                text = text.substring(0, end),
                color = if (rgb.matches(color)) color.uppercase() else "#FFFFFF",
                mode = HGDanmaku.Mode.scroll,
            )
        }
    }
}
