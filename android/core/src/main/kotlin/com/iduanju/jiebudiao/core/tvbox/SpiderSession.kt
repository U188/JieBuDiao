package com.iduanju.jiebudiao.core.tvbox

import com.iduanju.jiebudiao.core.util.ProviderException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.EmptyCoroutineContext

class SpiderTimeout(message: String) : Exception(message)
/** The session was closed (config removed, evicted, stuck) before the call could start. */
class SpiderStopped(message: String) : Exception(message)

/** One shared wake-up thread for call deadlines. */
internal object SpiderClock {
    private val timer = ScheduledThreadPoolExecutor(1) { r -> Thread(r, "tvbox-deadline").apply { isDaemon = true } }.apply { removeOnCancelPolicy = true }
    fun after(ms: Long, block: () -> Unit) = timer.schedule(block, ms, TimeUnit.MILLISECONDS)
}

/**
 * A spider instance and the single thread it lives on. The instance is created and initialised lazily on that thread; every
 * call has a deadline measured from the moment it starts running (not from when it was queued). A call that ignores its
 * interrupt poisons the session ([dead]); the engine then starts a fresh one. [create] is told what aborts the requests of an
 * initialisation that is no longer wanted.
 */
class SpiderSession(val name: String, private val initTimeoutMs: Long = 45_000, val kind: SiteKind = SiteKind.Unsupported, private val create: (onAbort: (() -> Unit) -> Unit) -> Spider) {
    private class Task(private val body: () -> Unit, val abort: () -> Unit) : Runnable { override fun run() = body() }

    private val executor = ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(32)) { r ->
        // spiders parse big documents recursively: give them more than the 1 MB default
        Thread(null, r, "tvbox-$name".take(40), 8L shl 20).apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }
    @Volatile var dead = false
        private set
    @Volatile private var spider: Spider? = null
    /** Set while the spider is being created. */
    @Volatile private var starting: (() -> Unit)? = null
    @Volatile private var stopActive: (() -> Unit)? = null
    @Volatile private var initError: Throwable? = null
    @Volatile private var initErrorAt = 0L

    private val inFlight = AtomicInteger()
    @Volatile var lastUsed = System.currentTimeMillis()
        private set

    val ready: Boolean get() = spider != null
    val busy: Boolean get() = inFlight.get() > 0

    internal fun retain() { inFlight.incrementAndGet() }
    internal fun relinquish() {
        lastUsed = System.currentTimeMillis()
        inFlight.decrementAndGet()
    }

    /** Runs on the spider thread only. [cancelled]: the caller went away, which says nothing about the site. */
    private fun ensure(cancelled: () -> Boolean): Spider {
        spider?.let { return it }
        // a failed initialisation is remembered briefly so a burst of queued calls does not repeat a slow download
        initError?.let { if (System.currentTimeMillis() - initErrorAt < 5_000) throw it }
        return try { create { starting = it }.also { spider = it; initError = null } } catch (e: Throwable) {
            if (!cancelled()) { initError = e; initErrorAt = System.currentTimeMillis() }
            throw e
        } finally { starting = null }
    }

    /** Runs on the spider thread only. */
    private fun release() { val s = spider; spider = null; runCatching { s?.destroy() } }

    internal suspend fun <T> call(timeoutMs: Long, what: String, block: (Spider) -> T): T {
        if (spider == null) run(initTimeoutMs, "初始化") { }
        return run(timeoutMs, what, block)
    }

    private suspend fun <T> run(timeoutMs: Long, what: String, block: (Spider) -> T): T = suspendCancellableCoroutine { cont ->
        if (dead) { cont.resumeWithException(SpiderStopped("「$name」已停止")); return@suspendCancellableCoroutine }
        val done = AtomicBoolean(false)
        val cancelled = AtomicBoolean(false)
        val finished = AtomicBoolean(false)
        var worker: Thread? = null
        val lock = Any()
        fun stop() {
            // a call that is still queued must not disturb the one that is running
            val interrupt = synchronized(lock) {
                worker?.interrupt() ?: return
                spider?.let { it::interrupt } ?: starting
            }
            // the thread gets a grace period to unwind; a spider that keeps spinning is abandoned together with its session
            if (!dead) SpiderClock.after(3_000) { if (!finished.get()) close() }
            if (interrupt != null) Dispatchers.IO.dispatch(EmptyCoroutineContext) {
                synchronized(lock) { if (worker != null) runCatching { interrupt() } }
            }
        }
        fun body() {
            if (!cont.isActive) return
            if (dead) {
                if (done.compareAndSet(false, true)) cont.resumeWithException(SpiderStopped("「$name」已停止"))
                return
            }
            synchronized(lock) { worker = Thread.currentThread() }
            stopActive = {
                if (done.compareAndSet(false, true)) {
                    stop()
                    if (cont.isActive) cont.resumeWithException(ProviderException.unsupported("「$name」已停止"))
                }
            }
            val deadline = SpiderClock.after(timeoutMs) {
                if (done.compareAndSet(false, true)) { stop(); if (cont.isActive) cont.resumeWithException(SpiderTimeout("「$name」$what 超时（${timeoutMs / 1000} 秒）")) }
            }
            try {
                if (dead) stopActive?.invoke()
                if (done.get()) return
                val active = ensure { cancelled.get() }
                if (dead) throw SpiderStopped("「$name」已停止")
                if (done.get()) return
                val v = block(active)
                if (dead) {
                    closeReply(v)
                    throw SpiderStopped("「$name」已停止")
                }
                if (done.compareAndSet(false, true)) {
                    cont.resume(v) { _, result, _ -> closeReply(result) }
                } else closeReply(v)
            } catch (e: Throwable) {
                if (done.compareAndSet(false, true) && cont.isActive) cont.resumeWithException(readable(e))
            } finally {
                deadline.cancel(false)
                stopActive = null
                synchronized(lock) { worker = null }
                finished.set(true)
                Thread.interrupted() // a late interrupt must not leak into the next call
            }
        }
        val task = Task(::body) {
            if (done.compareAndSet(false, true) && cont.isActive) {
                cont.resumeWithException(if (dead) SpiderStopped("「$name」已停止响应，请重试")
                    else ProviderException.unsupported("「$name」请求繁忙，请稍后重试"))
            }
        }
        try {
            synchronized(executor) {
                if (dead) throw RejectedExecutionException()
                executor.execute(task)
            }
        } catch (_: RejectedExecutionException) { task.abort() }
        cont.invokeOnCancellation {
            cancelled.set(true)
            if (done.compareAndSet(false, true) && !executor.remove(task)) stop()
        }
    }

    private fun closeReply(result: Any?) {
        if (result is ProxyReply) runCatching { result.body.close() }
    }

    private fun readable(e: Throwable): Throwable {
        if (e is CancellationException || e is SpiderTimeout || e is ProviderException) return e
        if (e is InterruptedException || e is java.io.InterruptedIOException) return SpiderTimeout("「$name」请求被中断")
        return SpiderErrors.wrap(name, e)
    }

    fun close() {
        val queued = synchronized(executor) {
            if (dead) return
            dead = true
            ArrayList<Runnable>().also {
                executor.queue.drainTo(it)
                executor.execute { release() }
                executor.shutdown()
            }
        }
        queued.forEach { (it as Task).abort() }
        stopActive?.invoke()
    }
}

/** Failures of downloaded code (LinkageError included) as one readable Chinese line. */
object SpiderErrors {
    /** Android: `Unable to resolve host "x": No address associated with hostname`. */
    private val HOST = Regex("\"([^\"]+)\"")

    fun wrap(name: String, e: Throwable): Exception = ProviderException.unsupported("「$name」${text(e)}")

    fun text(e: Throwable): String {
        var t: Throwable = e
        while ((t is java.lang.reflect.InvocationTargetException || t is RuntimeException || t is ExceptionInInitializerError) && t.cause != null && t.cause !== t) t = t.cause!!
        val m = t.message?.trim()?.lineSequence()?.firstOrNull()?.take(160).orEmpty()
        return when (t) {
            is ProviderException, is SpiderTimeout, is SpiderStopped -> m
            is NoSuchMethodError, is NoSuchFieldError, is AbstractMethodError, is IncompatibleClassChangeError -> "与当前版本不兼容：缺少接口 ${m.substringAfterLast(';').ifEmpty { m }}"
            is NoClassDefFoundError, is ClassNotFoundException -> "与当前版本不兼容：缺少类 ${m.substringAfterLast('/').substringAfterLast('.').trim('"', ';')}"
            is UnsatisfiedLinkError -> "依赖的本地库无法加载"
            is VerifyError, is LinkageError -> "代码无法加载：$m"
            is OutOfMemoryError -> "内存不足"
            is StackOverflowError -> "脚本递归过深"
            is java.net.UnknownHostException -> if (m.contains("拦截") || m.contains("无法解析")) m else "无法解析域名 " + (HOST.find(m)?.groupValues?.get(1) ?: m.substringBefore(':'))
            is java.net.SocketTimeoutException -> "网络超时"
            is javax.net.ssl.SSLException -> "安全连接失败"
            is java.net.ConnectException -> "无法连接服务器"
            is NullPointerException -> "站点返回的数据不完整" + (if (m.isEmpty()) "" else "（$m）")
            is java.io.IOException -> m.ifEmpty { "网络错误" }
            else -> m.ifEmpty { t.javaClass.simpleName }
        }
    }
}
