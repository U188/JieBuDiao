package com.iduanju.jiebudiao.core.live

import com.iduanju.jiebudiao.core.hongguo.HGDanmaku
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext

class LiveDanmakuBridgeTest {
    /** Local virtual dispatcher for delay, select and handshake timeout. No wall-clock sleeps. */
    @OptIn(InternalCoroutinesApi::class)
    private class Clock : CoroutineDispatcher(), Delay {
        var now = 0L
        private var seq = 0
        private class Task(val at: Long, val seq: Int, val run: Runnable)
        private val tasks = PriorityQueue(compareBy<Task> { it.at }.thenBy { it.seq })
        fun idle() = tasks.isEmpty()
        fun advance(ms: Long = 0) {
            val end = now + ms
            while (tasks.isNotEmpty() && tasks.peek()!!.at <= end) {
                val task = tasks.remove()
                now = task.at
                task.run.run()
            }
            now = end
        }
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            invokeOnTimeout(0, block, context)
        }
        override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle {
            val task = Task(now + timeMillis, seq++, block)
            tasks.add(task)
            return object : DisposableHandle { override fun dispose() { tasks.remove(task) } }
        }
        override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
            val timer = invokeOnTimeout(timeMillis, Runnable { continuation.resumeWith(Result.success(Unit)) }, continuation.context)
            continuation.invokeOnCancellation { timer.dispose() }
        }
    }

    private class Socket(val req: Request, val listener: WebSocketListener) : WebSocket {
        val sent = mutableListOf<ByteString>()
        var cancelled = false
        var writable = true
        override fun request() = req
        override fun queueSize() = 0L
        override fun send(text: String): Boolean = error("unexpected text")
        override fun send(bytes: ByteString) = writable && !cancelled && sent.add(bytes)
        override fun close(code: Int, reason: String?) = false
        override fun cancel() { cancelled = true }
        fun open() = listener.onOpen(this, Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(101).message("OK").build())
        fun fail() = listener.onFailure(this, IOException(), null)
        fun feed(bytes: ByteArray) = listener.onMessage(this, bytes.toByteString())
    }

    private val clock = Clock()
    private val sockets = mutableListOf<Socket>()
    private val received = mutableListOf<HGDanmaku>()
    private val transport = LiveDanmakuTransport({ req, listener ->
        check(sockets.all { it.cancelled })
        Socket(req, listener).also { sockets.add(it) }
    }, { clock.now * 1_000_000L }, clock)
    private val douyu = LiveDanmaku("douyu", "01", "wss://a.douyu.com:8501/")
    private val huya = LiveDanmaku("huya", "abc", "wss://huya.com/", "123")
    private fun start(config: LiveDanmaku) = CoroutineScope(clock).launch {
        transport.messages(config).collect { received.add(it) }
    }.also { clock.advance() }
    private fun stop(job: Job) {
        job.cancel()
        clock.advance(100_000)
        assertTrue(job.isCompleted)
        assertTrue(sockets.all { it.cancelled })
        assertTrue(clock.idle())
    }

    @Test fun invalidPublicConfigNeverConnects() {
        stop(start(douyu.copy(wsUrl = "wss://other.example/")))
        assertTrue(sockets.isEmpty())
    }

    @Test fun handshakeLoginRetryAndCancellation() {
        val job = start(douyu)
        clock.advance(6_999)
        assertFalse(sockets.single().cancelled)
        clock.advance(1)
        assertTrue(sockets.single().cancelled)
        clock.advance(1_000)
        val second = sockets.last()
        second.open()
        clock.advance(11_999)
        assertEquals(1, second.sent.size)
        clock.advance(1)
        assertTrue(second.cancelled)
        for (ms in listOf(2_000L, 4_000L, 8_000L, 8_000L)) {
            val count = sockets.size
            clock.advance(ms - 1)
            assertEquals(count, sockets.size)
            clock.advance(1)
            assertEquals(count + 1, sockets.size)
            sockets.last().fail()
            sockets.last().fail()
            clock.advance()
        }
        val count = sockets.size
        stop(job)
        assertEquals(count, sockets.size)
    }

    @Test fun huyaNoAckHeartbeatSilenceAndStableReset() {
        val job = start(huya)
        sockets.single().fail()
        clock.advance(1_000)
        val socket = sockets.last()
        assertEquals("https://www.huya.com", socket.req.header("Origin"))
        assertNull(socket.req.header("Cookie"))
        assertNull(socket.req.header("Authorization"))
        socket.open()
        clock.advance(21_999)
        assertEquals(1, socket.sent.size)
        clock.advance(1)
        assertEquals(HuyaCodec("123").heartbeat().toByteString(), socket.sent[1])
        socket.listener.onMessage(socket, "not a chat")
        clock.advance(99_999)
        assertTrue(received.isEmpty())
        assertFalse(socket.cancelled)
        clock.advance(1)
        assertTrue(socket.cancelled)
        clock.advance(999)
        assertEquals(2, sockets.size)
        clock.advance(1)
        assertEquals(3, sockets.size)
        stop(job)
    }

    @Test fun takeoverLateCallbacksAndSizeLimit() {
        val first = start(douyu)
        val stale = sockets.single()
        val middle = start(huya)
        val current = start(douyu)
        assertTrue(first.isCompleted && middle.isCompleted)
        val socket = sockets.last()
        stale.open()
        stale.feed(packet("type@=loginres/") + packet("type@=chatmsg/txt@=lost/"))
        stale.fail()
        first.cancel()
        socket.open()
        clock.advance(500)
        socket.feed(packet("type@=loginres/") + packet("type@=chatmsg/txt@=now/"))
        clock.advance(44_999)
        assertEquals(0.5, received.single().time, 0.0)
        assertEquals("now", received.single().text)
        assertTrue(stale.sent.isEmpty())
        assertEquals(3, socket.sent.size)
        clock.advance(1)
        assertEquals(4, socket.sent.size)
        socket.feed(packet("x".repeat(MAX_LIVE_FRAME_BYTES - 13)))
        clock.advance()
        assertFalse(socket.cancelled)
        socket.feed(ByteArray(MAX_LIVE_FRAME_BYTES + 1))
        clock.advance()
        assertTrue(socket.cancelled)
        clock.advance(1_000)
        assertEquals(4, sockets.size)
        val retry = sockets.last()
        retry.writable = false
        retry.open()
        clock.advance()
        assertTrue(retry.cancelled)
        stop(current)
    }

    @Test fun queuedMessageIsDiscardedOnFailureAndRetryStartsUnconfirmed() {
        val job = start(douyu)
        val first = sockets.single()
        first.open()
        clock.advance()
        val login = packet("type@=loginres/")
        val chat = packet("type@=chatmsg/txt@=hello/")
        first.feed(login + chat)
        // Process the failure between codec processing and the collector's scheduled delivery.
        clock.dispatch(kotlin.coroutines.EmptyCoroutineContext, Runnable { first.fail() })
        clock.advance(1_000)
        assertTrue(received.isEmpty())
        val next = sockets.last()
        next.open()
        clock.advance()
        first.fail()
        first.feed(login + chat)
        next.feed(chat)
        clock.advance()
        assertEquals(1, next.sent.size)
        assertTrue(received.isEmpty())
        next.feed(login + chat)
        clock.advance()
        assertEquals("hello", received.single().text)
        stop(job)
    }

    @Test fun stableThresholdIsInclusive() {
        val job = start(huya)
        sockets.single().fail()
        clock.advance(1_000)
        sockets.last().open()
        clock.advance(19_999)
        sockets.last().fail()
        clock.advance(1_999)
        assertEquals(2, sockets.size)
        clock.advance(1)
        sockets.last().open()
        clock.advance(20_000)
        sockets.last().fail()
        clock.advance(1_000)
        assertEquals(4, sockets.size)
        stop(job)
    }

    @Test fun sanitizeThenLimitRollingWindow() {
        val gate = LiveDanmakuTransport.Admission()
        assertNull(gate.accept("\u0000\t\r\n\u007f\u009f\u2028\u2029 ", "", 0))
        val text = "x".repeat(119) + "🌏"
        val first = gate.accept(" \t${text}z", "#aAbBcC", 0)!!
        assertEquals(text, first.text)
        assertEquals("#AABBCC", first.color)
        assertEquals(HGDanmaku.Mode.scroll, first.mode)
        val second = gate.accept(" a\nb  c ", "-1", 0)!!
        assertEquals("ab  c", second.text)
        assertEquals("#FFFFFF", second.color)
        repeat(28) { assertNotNull(gate.accept("m$it", "", 0)) }
        assertNull(gate.accept("31", "", 0))
        assertNull(gate.accept("early", "", 999_999_999))
        assertNotNull(gate.accept("ok", "", 1_000_000_000))
    }
}
