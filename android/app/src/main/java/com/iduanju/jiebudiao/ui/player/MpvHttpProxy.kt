package com.iduanju.jiebudiao.ui.player

import android.util.Log
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import okhttp3.Request
import java.io.BufferedReader
import java.io.IOException
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

internal class MpvHttpStatusException(val statusCode: Int, cause: Throwable) : IOException("upstream HTTP $statusCode", cause)

/**
 * Loopback proxy for the MPV route: mpv talks plain HTTP/1.1 to 127.0.0.1, we fetch upstream with the same OkHttp
 * client / headers as ExoPlayer (HTTP/2, LAN binding). Serves exactly one target; Range is forwarded.
 */
internal class MpvHttpProxy(
    private val target: String,
    headers: Map<String, String>,
    lan: Boolean,
    private val parallelConnections: Int,
    private val parallelBlockBytes: Int,
    // C4: episode cache key unifying the in-memory range blocks/length across signed-URL
    // refreshes. The proxy deliberately does not write through to the disk cache this batch.
    private val cacheKey: String? = null,
    // D2/D3 passthroughs for the range sources below: [startupConnections] is the
    // startup connection tier (0 = unset), [bitrateBps] the stream bitrate published
    // beside the measured aggregate (0 = unknown).
    private val startupConnections: Int = 0,
    private val bitrateBps: Long = 0L,
    // Adaptive ceiling passthrough (Playable.parallelCeiling, from the raw plugin
    // declaration, via PlayerSession -> MpvMediaPlayer.load): declared 48 gets 48
    // slots (declared 96 gets 96), declared 6 caps at 6, undeclared keeps its
    // historic 8 even though its effective [parallelConnections] is 4. 0 = unset (Playable built outside
    // EpisodeCache.open), deriving the historic ceiling from [parallelConnections].
    parallelCeiling: Int = 0,
    // Plugin attribution of the Playable (Playable.endpointPluginId, via
    // PlayerSession -> MpvMediaPlayer.load): use PlayerHttp's plugin redirect handling for every request.
    endpointPluginId: String? = null,
    private val onUpstreamFailure: (MpvHttpProxy, IOException) -> Unit = { _, _ -> },
) : AutoCloseable {
    private val headers = PlayerHttp.safe(headers)
    private val ceiling = resolveCeiling(parallelConnections, parallelCeiling)
    private val client = PlayerHttp.rangeClient(lan, target, ceiling, endpointPluginId)
    private val httpFactory = PlayerSources.http(this.headers, lan, target, endpointPluginId)
    private val token = UUID.randomUUID().toString().replace("-", "")
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "mpv-proxy").apply { isDaemon = true } }
    // In-flight registry: every serveRange request registers at arrival
    // (before probing; capped, oldest superseded entry closed on overflow,
    // source attached after the probe) and every accepted socket is tracked,
    // so close() can abort all in-flight work instead of leaving superseded
    // seeks probing/fetching at full ceiling against the new target.
    private val inFlight = MpvInFlightRegistry()
    @Volatile private var closed = false
    private val failureReported = AtomicBoolean(false)

    /** Startup trace of the load attempt that created this proxy (constructed inside MpvMediaPlayer.load's post). */
    private val startupGen = StartupLog.generation()

    val url: String = "http://127.0.0.1:${server.localPort}/$token"

    init {
        // Best-effort async warm-up; demand reads reuse these exact cached Range blocks.
        if (parallelConnections > 1 && parallelBlockBytes > 0) {
            SharedRangeBlockCache.warm(client, target, this.headers, parallelBlockBytes, cacheKey)
        }
        pool.execute {
            while (!closed) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                pool.execute { runCatching { serve(s) }.onFailure { if (!closed) Log.d(TAG, "conn: ${it.message}") }; runCatching { s.close() } }
            }
        }
    }

    private fun serve(s: Socket) {
        // Tracked from accept so close() aborts this socket even while it is
        // still probing / serving direct; untracked on every exit path.
        inFlight.track(s)
        try {
            serveRequest(s)
        } finally {
            inFlight.untrack(s)
        }
    }

    private fun serveRequest(s: Socket) {
        s.soTimeout = 30_000
        val input = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
        val line = input.readLine() ?: return
        val parts = line.split(' ')
        val out = s.getOutputStream()
        if (parts.size < 2 || parts[1].trimStart('/').substringBefore('?') != token) {
            out.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); return
        }
        val method = parts[0]
        var range: String? = null
        while (true) {
            val h = input.readLine() ?: break
            if (h.isEmpty()) break
            val i = h.indexOf(':')
            if (i > 0 && h.substring(0, i).trim().equals("range", true)) range = h.substring(i + 1).trim()
        }
        if (method == "HEAD" || parallelConnections <= 1) {
            serveDirect(method, range, out, s)
        } else {
            serveRange(range, out, s)
        }
    }

    /** The request exposed to mpv can now use the plugin's declared N-way Range parallelism. */
    private fun serveRange(range: String?, out: java.io.OutputStream, socket: Socket) {
        val requestStarted = android.os.SystemClock.elapsedRealtime()
        val parsed = parseRange(range) ?: if (range == null) Range(0L, C.LENGTH_UNSET.toLong()) else {
                serveDirect("GET", range, out, socket); return
        }
        // Register at request arrival, BEFORE the length probe: eviction
        // order must be arrival order, not probe-completion order. An old
        // seek delayed in probe (expired/first/slow RTT) used to register
        // after the new target + index reads filled the cap and then evict
        // the current target as "oldest". Now the delayed old seek holds
        // its early slot and is itself evicted by newer arrivals; its probe
        // wait is abandoned (see probeLengthAbandonable) and it never
        // creates a source. close() likewise closes this entry mid-probe.
        val entry = inFlight.registerArrival(socket)
        try {
            if (entry.isClosed) return
            val probeStarted = android.os.SystemClock.elapsedRealtime()
            // probeMs is recorded inside SharedRangeBlockCache.probeLength; do not recordProbe again here.
            val knownLength = probeLengthAbandonable(entry)
            val probeMs = android.os.SystemClock.elapsedRealtime() - probeStarted
            if (entry.isClosed) return
            // Without a validated 206 + Content-Range length, do not synthesize a partial
            // response from the DataSource fallback: forward the request and upstream status/headers.
            // Direct serving is uncapped (tracked socket only, as before), so
            // release the arrival slot first; the finally still closes the
            // entry/socket when this request ends.
            if (knownLength == null) {
                inFlight.unregister(entry)
                serveDirect("GET", range, out, socket)
                return
            }
            val source = ParallelRangeDataSource(
                client = client,
                headers = headers,
                // Aligned with the Exo path: at most MAX_CONNECTIONS (96) connections,
                // so a declared-48/96 source is not truncated on the MPV route; the
                // adaptive [ceiling] below still caps a small declaration (declared 6
                // stays 6).
                connections = parallelConnections.coerceIn(2, AdaptiveConnections.MAX_CONNECTIONS),
                blockBytes = parallelBlockBytes,
                fallbackFactory = httpFactory,
                // A seek makes mpv reopen the loopback URL. Reuse the proxy's shared
                // length probe instead of adding another CDN RTT inside open().
                knownLength = knownLength,
                lengthProbeAttempted = false,
                cacheKey = cacheKey,
                // D1/D2 reach MPV through this same data source (stall-restart and the
                // startup connection tier), and D4 throughput reporting rides along with
                // it. D3 start gating does NOT act on the MPV route: mpv has no
                // LoadControl, so nothing here can hold its first frame — the bitrate is
                // passed only so the probe/reporting pair stays complete.
                startLimit = startupConnections,
                bitrateBps = bitrateBps,
                ceiling = ceiling,
            )
            // Attach the source to its arrival entry before open(): a newer
            // seek beyond the cap (or proxy close) closes the entry, which
            // terminally closes the source — a single-use source that a
            // racing open() can never revive (see closeTerminally). Closing
            // only releases its own interest in shared fetches (refcounted
            // in the block cache), so other users of the same fetch are
            // unaffected. If the entry already closed, attach closes the
            // source immediately and reports false: serve nothing.
            if (!entry.attach(java.io.Closeable { source.closeTerminally() })) return
            if (entry.isClosed) return
            val spec = DataSpec.Builder().setUri(target).setPosition(parsed.start)
                .apply { if (parsed.length != C.LENGTH_UNSET.toLong()) setLength(parsed.length) }
                .build()
            val opened = try {
                source.open(spec)
            } catch (e: IOException) {
                // Evicted / proxy-closed during open: the terminal close
                // already landed, serve nothing (socket is closed too).
                if (entry.isClosed) return
                if (parsed.start >= knownLength) {
                    try {
                        out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$knownLength\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        out.flush()
                    } catch (writeError: IOException) {
                        throw DownstreamWriteException(writeError)
                    }
                    return
                }
                throw e
            }
            if (entry.isClosed) return
            val openMs = android.os.SystemClock.elapsedRealtime() - requestStarted
            StartupLog.recordOpen(startupGen, openMs)
            val total = source.resourceLength
            val upstreamHeaders = source.responseHeaders.ifEmpty {
                SharedRangeBlockCache.responseHeaders(target, headers, cacheKey)
            }
            val start = parsed.start
            val end = if (opened >= 0L) start + opened - 1 else -1L
            // Any Range request must be answered with 206, including bytes=0-.
            val partial = range != null
            val code = if (partial) 206 else 200
            val length = opened.takeIf { it >= 0L } ?: -1L
            val h = buildString {
                append("HTTP/1.1 $code ${if (code == 206) "Partial Content" else "OK"}\r\n")
                append("Content-Type: ${upstreamHeaders.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value?.firstOrNull() ?: "application/octet-stream"}\r\n")
                if (length >= 0) append("Content-Length: $length\r\n")
                if (total > 0L && end >= start) append("Content-Range: bytes $start-$end/$total\r\n")
                append("Accept-Ranges: bytes\r\nConnection: close\r\n\r\n")
            }
            try {
                out.write(h.toByteArray(Charsets.ISO_8859_1)); out.flush()
            } catch (writeError: IOException) {
                throw DownstreamWriteException(writeError)
            }
            StartupLog.markHttpOpen(startupGen)
            var firstByteMs = -1L
            var sentBytes = 0L
            if (length >= 0L) {
                val buffer = ByteArray(64 * 1024)
                var remain = length
                while (remain > 0L) {
                    val n = try { source.read(buffer, 0, minOf(buffer.size.toLong(), remain).toInt()) }
                    catch (e: IOException) { throw e }
                    if (n < 0) break
                    if (n == 0) continue
                    if (firstByteMs < 0L) firstByteMs = android.os.SystemClock.elapsedRealtime() - requestStarted
                    try { out.write(buffer, 0, n) } catch (e: IOException) { throw DownstreamWriteException(e) }
                    remain -= n
                    sentBytes += n
                }
                if (remain > 0L && !entry.isClosed) throw IOException("upstream ended early: missing $remain bytes")
            } else {
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = try { source.read(buffer, 0, buffer.size) }
                    catch (e: IOException) { throw e }
                    if (n < 0) break
                    if (n > 0) {
                        if (firstByteMs < 0L) firstByteMs = android.os.SystemClock.elapsedRealtime() - requestStarted
                        try { out.write(buffer, 0, n) } catch (e: IOException) { throw DownstreamWriteException(e) }
                        sentBytes += n
                    }
                }
            }
            try {
                out.flush()
            } catch (writeError: IOException) {
                throw DownstreamWriteException(writeError)
            }
            Log.i(TAG, "range start=${parsed.start} length=$length probeMs=$probeMs openMs=$openMs firstByteMs=$firstByteMs sent=$sentBytes elapsedMs=${android.os.SystemClock.elapsedRealtime() - requestStarted}")
        } catch (e: IOException) {
            if (e !is DownstreamWriteException && !entry.isClosed && !socket.isClosed && !closed) reportUpstreamFailure(upstreamFailure(e))
            throw e
        } finally {
            // Every exit (done, 416, probe/direct fallback, open/read/write
            // failure, eviction, proxy close) unregisters; entry.close() is
            // once-only, so an already-evicted entry is not closed twice.
            inFlight.unregister(entry)
            entry.close()
        }
    }

    private fun reportUpstreamFailure(error: IOException) {
        // Range reads run in parallel for a single MPV load. Do not treat each
        // socket arrival as a new request generation: that would suppress every
        // failure except the last concurrently arriving range.
        if (!closed && failureReported.compareAndSet(false, true)) {
            onUpstreamFailure(this, error)
        }
    }

    private fun upstreamFailure(error: IOException): IOException {
        val status = generateSequence<Throwable>(error) { it.cause }
            .mapNotNull { Regex("(?:upstream )?HTTP (\\d{3})").find(it.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull() }
            .firstOrNull()
        return status?.let { MpvHttpStatusException(it, error) } ?: error
    }

    private class DownstreamWriteException(cause: IOException) : IOException("downstream client disconnected", cause)

    /**
     * Length probe whose wait this request can abandon: the probe itself
     * runs on a pool thread (it is deduped/shared in the block cache, so an
     * evicted old seek must not cancel the underlying bytes=0-0 call a newer
     * seek may be joining — its result still caches the length for them),
     * while the serving thread polls its entry and returns promptly when
     * evicted or the proxy closes, instead of staying parked in probeLength
     * and then registering late. Returns null on abandonment too; the caller
     * checks entry.isClosed before treating null as "probe failed, go direct".
     * On proxy shutdown [cancelProbeCalls] additionally aborts the actual
     * probe call, so the probe thread itself does not linger to timeout.
     */
    private fun probeLengthAbandonable(entry: MpvInFlightRegistry.Entry): Long? {
        val task = FutureTask<Long?> {
            SharedRangeBlockCache.probeLength(client, target, headers, cacheKey)
        }
        try {
            pool.execute(task)
        } catch (_: Exception) {
            // Pool already shut down (proxy closing): entry is closed by
            // closeAll before shutdown, so the caller returns on isClosed.
            return null
        }
        while (!entry.isClosed) {
            try {
                return task.get(PROBE_POLL_MS, TimeUnit.MILLISECONDS)
            } catch (_: TimeoutException) {
                // Still probing; re-check the entry.
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            } catch (_: ExecutionException) {
                return null
            }
        }
        return null
    }

    /**
     * Aborts this proxy's in-flight length-probe calls (bytes=0-0) on its own
     * per-proxy dispatcher. Shutdown only — never on eviction, where a newer
     * seek may share the same deduped probe. A direct bytes=0-0 forward on
     * this client is likewise this proxy's and is closing anyway.
     */
    private fun cancelProbeCalls() {
        runCatching {
            (client.dispatcher.runningCalls() + client.dispatcher.queuedCalls())
                .filter { it.request().header("Range") == "bytes=0-0" }
                .forEach { runCatching { it.cancel() } }
        }
    }

    private fun serveDirect(method: String, range: String?, out: java.io.OutputStream, socket: Socket) {
        val started = StartupLog.now()
        val req = Request.Builder().url(target).apply {
            headers.forEach { (k, v) -> header(k, v) }
            range?.let { header("Range", it) }
            if (method == "HEAD") head()
        }.build()
        val response = try {
            client.newCall(req).execute()
        } catch (e: IOException) {
            if (method == "GET" && !closed && !socket.isClosed) reportUpstreamFailure(upstreamFailure(e))
            throw e
        }
        response.use { resp ->
            StartupLog.recordOpen(startupGen, StartupLog.now() - started)
            StartupLog.recordHttpByGen(startupGen, resp.code)
            // HEAD has no body, but its Content-Length describes the GET representation.
            val bodyLength = resp.header("Content-Length")?.toLongOrNull()
                ?: if (method == "HEAD") -1L else resp.body?.contentLength() ?: -1L
            if (method == "GET" && resp.code in 400..599 && resp.code != 416) {
                reportUpstreamFailure(MpvHttpStatusException(resp.code, IOException("upstream HTTP ${resp.code}")))
            }
            val sb = StringBuilder("HTTP/1.1 ${resp.code} ${resp.message.ifBlank { "OK" }}\r\n")
            for (name in listOf("Content-Type", "Content-Range", "Accept-Ranges", "Last-Modified", "ETag")) {
                resp.header(name)?.let { sb.append(name).append(": ").append(it).append("\r\n") }
            }
            if (bodyLength >= 0) sb.append("Content-Length: ").append(bodyLength).append("\r\n")
            sb.append("Connection: close\r\n\r\n")
            try {
                out.write(sb.toString().toByteArray(Charsets.ISO_8859_1)); out.flush()
                if (method != "HEAD") resp.body?.byteStream()?.use { upstream ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = try { upstream.read(buffer) }
                        catch (e: IOException) { reportUpstreamFailure(upstreamFailure(e)); throw e }
                        if (n < 0) break
                        try { out.write(buffer, 0, n) } catch (e: IOException) { throw DownstreamWriteException(e) }
                    }
                }
                out.flush()
            } catch (e: DownstreamWriteException) {
                throw e
            } catch (e: IOException) {
                // Header/body reads are upstream; only socket writes indicate the
                // consumer went away. The per-write catches above wrap those.
                throw e
            }
        }
    }

    private data class Range(val start: Long, val length: Long)

    private fun parseRange(value: String?): Range? {
        if (value == null) return Range(0L, C.LENGTH_UNSET.toLong())
        val match = Regex("bytes=(\\d+)-(\\d*)", RegexOption.IGNORE_CASE).matchEntire(value.trim()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val endText = match.groupValues[2]
        val length = if (endText.isEmpty()) C.LENGTH_UNSET.toLong() else {
            val end = endText.toLongOrNull() ?: return null
            if (end < start) return null
            end - start + 1
        }
        return Range(start, length)
    }

    override fun close() {
        closed = true
        runCatching { server.close() }
        // Abort every in-flight entry (probing placeholders included, since
        // registration is at arrival) and every tracked socket, not just the
        // accept loop: a blocked read/write ignores pool interrupts, closing
        // its socket/source is what lands. Probe waiters abandon on their
        // closed entry; cancelProbeCalls aborts the probe call itself so
        // its thread does not linger. Idempotent: repeats find an empty
        // registry and no probe calls.
        inFlight.closeAll()
        cancelProbeCalls()
        pool.shutdownNow()
    }

    companion object {
        private const val TAG = "MpvHttpProxy"
        /** How often a probing request re-checks whether its entry was evicted/closed. */
        private const val PROBE_POLL_MS = 25L
        /** Progressive http(s) only: HLS playlists carry relative URIs the proxy would break. */
        fun eligible(url: String, hls: Boolean, live: Boolean): Boolean =
            !hls && !live && (url.startsWith("http://", true) || url.startsWith("https://", true))

        /** Progressive plugin streams always use the guarded proxy; non-plugin streams proxy for parallel ranges. */
        fun useProxy(url: String, hls: Boolean, live: Boolean, parallelConnections: Int, endpointPluginId: String?): Boolean =
            eligible(url, hls, live) && (endpointPluginId != null || parallelConnections > 1)

        /**
         * Only a local progressive cache file can skip PlayerHttp for an attributed stream.
         * Plugin playlists and live streams belong on Exo even if routed here by mistake.
         */
        fun pluginDirectAllowed(uri: String, folder: File): Boolean {
            if (!uri.startsWith("/") || uri.startsWith("//")) return false
            val file = runCatching { File(uri).canonicalFile }.getOrNull() ?: return false
            val root = runCatching { folder.canonicalFile }.getOrNull() ?: return false
            return file.isFile && file.path.startsWith(root.path + File.separator)
        }

        fun directAllowed(url: String, hls: Boolean, live: Boolean, endpointPluginId: String?, pluginFolder: File? = null): Boolean =
            endpointPluginId == null || (!hls && !live && pluginFolder?.let { pluginDirectAllowed(url, it) } == true)

        /**
         * The proxy's adaptive ceiling (also the range-client capacity and the
         * ParallelRangeDataSource ceiling): an explicit [parallelCeiling] from the
         * raw declaration wins, so the undeclared path (effective connections 4,
         * ceiling 8) is not misread as a declared 4. Unset (<= 0) falls back to
         * deriving the ceiling from the effective count, as before.
         */
        fun resolveCeiling(parallelConnections: Int, parallelCeiling: Int): Int =
            if (parallelCeiling > 0) parallelCeiling.coerceIn(1, AdaptiveConnections.MAX_CONNECTIONS)
            else AdaptiveConnections.ceilingFor(parallelConnections)
    }
}

/**
 * In-flight registry for [MpvHttpProxy], extracted as a testable unit.
 *
 * Each range request registers an [Entry] at arrival ([registerArrival],
 * socket only, before its length probe) and [Entry.attach]es its source
 * once the probe lands. Registration order is therefore request-arrival
 * order, never probe-completion order: an old seek delayed in probe holds
 * its early slot and is evicted by newer arrivals, instead of registering
 * late and evicting the current target as "oldest". At most [maxActive]
 * entries stay live — 2 by default, enough for mpv's target-block read
 * plus a concurrent index read — and registering beyond the cap closes
 * the oldest entries first: a superseded seek is aborted (probing or
 * fetching) instead of piling up at full connection ceiling against the
 * new target. The newest entry is never the one evicted, so the request
 * being registered (the current target/index read) cannot be closed by
 * its own registration. Separately, every accepted socket is [track]ed so
 * [closeAll] also aborts sockets still probing or serving direct.
 *
 * All closes are once-only per entry and failure-isolated: one closer
 * throwing never stops the rest, and repeat [closeAll]/[Entry.close] calls
 * are no-ops. Closers run outside the registry lock so a slow source close
 * cannot block registration of the next seek.
 */
internal class MpvInFlightRegistry(private val maxActive: Int = MAX_ACTIVE_SOURCES) {

    /**
     * One arrived range request: its socket from registration, plus the
     * source attached after probing. Closes each member at most once.
     */
    internal class Entry internal constructor(private val socket: AutoCloseable) {
        private val lock = Any()
        private var source: AutoCloseable? = null
        @Volatile private var closedFlag = false

        val isClosed: Boolean get() = closedFlag

        /**
         * Attaches [source] so a later [close] closes it (before the
         * socket). If the entry already closed (evicted mid-probe or
         * closeAll), [source] is closed immediately here and false is
         * returned — the caller must serve nothing. Attach and close are
         * atomic against each other, so the source is closed exactly once
         * on every interleaving and can never leak past its entry.
         */
        fun attach(source: AutoCloseable): Boolean {
            synchronized(lock) {
                if (!closedFlag) {
                    this.source = source
                    return true
                }
            }
            runCatching { source.close() }
            return false
        }

        fun close() {
            val attached: AutoCloseable?
            synchronized(lock) {
                if (closedFlag) return
                closedFlag = true
                attached = source
            }
            // Source first (terminally closes it, releasing its fetch
            // interest), then the socket (unblocks the serving thread's
            // write / probe waiters poll isClosed); either may throw.
            attached?.let { runCatching { it.close() } }
            runCatching { socket.close() }
        }
    }

    private val lock = Any()
    private val entries = ArrayDeque<Entry>()
    private val tracked = LinkedHashSet<AutoCloseable>()
    private var closedAll = false

    internal val activeCount: Int get() = synchronized(lock) { entries.size }
    internal val trackedCount: Int get() = synchronized(lock) { tracked.size }

    /**
     * Registers a just-arrived range request's [socket] as the newest
     * active entry (source attached later via [Entry.attach]), closing the
     * oldest entries beyond [maxActive]. After [closeAll] the entry is
     * closed immediately and not retained, so a request racing proxy
     * shutdown cannot leak a live source.
     */
    fun registerArrival(socket: AutoCloseable): Entry {
        val entry = Entry(socket)
        val evicted = mutableListOf<Entry>()
        val reject = synchronized(lock) {
            if (closedAll) {
                true
            } else {
                entries.addLast(entry)
                while (entries.size > maxActive) evicted.add(entries.removeFirst())
                false
            }
        }
        evicted.forEach { it.close() }
        if (reject) entry.close()
        return entry
    }

    /** Removes [entry] without closing it; false if already evicted/closed-all. */
    fun unregister(entry: Entry): Boolean = synchronized(lock) { entries.remove(entry) }

    /** Tracks a socket for [closeAll] only (no cap, no eviction). */
    fun track(socket: AutoCloseable) {
        val reject = synchronized(lock) {
            if (closedAll) true else { tracked.add(socket); false }
        }
        if (reject) runCatching { socket.close() }
    }

    fun untrack(socket: AutoCloseable) {
        synchronized(lock) { tracked.remove(socket) }
    }

    /** Closes every active entry and tracked socket; repeat calls are no-ops. */
    fun closeAll() {
        val toCloseEntries: List<Entry>
        val toCloseTracked: List<AutoCloseable>
        synchronized(lock) {
            if (closedAll) return
            closedAll = true
            toCloseEntries = entries.toList()
            entries.clear()
            toCloseTracked = tracked.toList()
            tracked.clear()
        }
        toCloseEntries.forEach { it.close() }
        // A range socket appears in both sets; Socket.close() is idempotent,
        // and its source was already closed exactly once via the entry.
        toCloseTracked.forEach { runCatching { it.close() } }
    }

    internal companion object {
        /** Target-block read + concurrent index read; a third is a superseded seek. */
        const val MAX_ACTIVE_SOURCES = 2
    }
}
