package com.iduanju.jiebudiao.ui.player

import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Timeout
import java.io.IOException
import java.security.MessageDigest
import java.util.LinkedHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bounded process-wide LRU cache for exact ranges, shared by demand reads and warm-up.
 *
 * Memory keys are unified on the episode cache key when one is supplied (C4): [Key.key] is
 * `cacheKey ?: url`, so a refreshed signed URL for the same episode still hits the blocks and
 * the probed length cached under the previous signature. With no cache key the key is the URL,
 * exactly as before.
 */
internal object SharedRangeBlockCache {
    data class ByteRange(val start: Long, val end: Long)
    private data class Key(val key: String, val headerHash: String, val start: Long, val end: Long)

    private fun memoryKey(url: String, cacheKey: String?): String = cacheKey?.takeIf { it.isNotEmpty() } ?: url

    /** Clock seam for the length TTL; unit tests advance it to cover the expiry-removal path without sockets. */
    internal var clockMs: () -> Long = System::currentTimeMillis

    private const val MAX_CACHE_BYTES = 16L * 1024 * 1024
    const val WARM_BYTES = 2L * 1024 * 1024
    private const val LARGE_CHUNK_BYTES = 512 * 1024L
    private const val LENGTH_TTL_MS = 5 * 60 * 1000L
    const val PROBE_BYTES = 512
    private val probeRange = Regex("""bytes\s+0-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
    /** Streaming read chunk for [fetch]: progress is reported once per chunk landed. */
    private const val STREAM_CHUNK_BYTES = 16 * 1024
    private val lock = Any()
    private var cacheBytes = 0L
    private val cache = LinkedHashMap<Key, ByteArray>(32, 0.75f, true)
    private val inFlight = HashMap<Key, InFlightFetch>()
    /**
     * Every live OkHttp Call (range fetches and length probes), guarded by [lock].
     * A socket read cannot be interrupted, so cancelling these Calls is the only way
     * to abort an in-flight fetch — FutureTask.cancel(true) cannot stop a blocked read.
     */
    private val activeCalls = HashSet<Call>()
    private data class LengthKey(val key: String, val headerHash: String)
    private data class LengthEntry(val length: Long, val atMs: Long, val headers: Map<String, List<String>>)
    private data class ProbeResult(val length: Long, val headers: Map<String, List<String>>)
    private val lengths = object : LinkedHashMap<LengthKey, LengthEntry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LengthKey, LengthEntry>): Boolean = size > 256
    }
    private val lengthInFlight = HashMap<LengthKey, FutureTask<ProbeResult?>>()
    private var warmer = newWarmer()

    private fun newWarmer() = Executors.newFixedThreadPool(2) { task ->
        Thread(task, "range-warm").apply { isDaemon = true }
    }

    /**
     * Shared partial-block handle for one in-flight fetch: the preallocated block
     * [buffer] plus how much of it is already usable. The owner thread copies each
     * streamed chunk (at most [STREAM_CHUNK_BYTES]) into [buffer] first and only
     * then publishes the new count through the volatile [publishedBytes], so a
     * reader that reads [publishedBytes] and then touches `buffer[0 until
     * publishedBytes]` always sees fully copied, deterministic bytes (the same
     * bytes a refetch of this exact range would produce). Publication is
     * monotonic and clamped to the block length: it never regresses and never
     * exceeds the block. Owner and every joiner receive this same instance, so a
     * joiner no longer has to wait for the whole block before reading what has
     * landed. A partial is never written into the cache — only a complete,
     * exact-length block is (see [getInternal]); on failure [state] flips to
     * [State.FAILED] with [failure] set, so consumers can perceive the failure
     * and retry the same range instead of trusting the partial bytes.
     */
    internal class PartialBlock internal constructor(val buffer: ByteArray) {
        enum class State { RUNNING, COMPLETED, FAILED }

        @Volatile var publishedBytes: Int = 0
            private set
        @Volatile var state: State = State.RUNNING
            private set
        @Volatile var failure: Throwable? = null
            private set

        val isComplete: Boolean get() = state == State.COMPLETED
        val isFailed: Boolean get() = state == State.FAILED

        /**
         * Copies up to [length] already-published bytes starting at [srcOffset]
         * into [dst] at [dstOffset]; returns how many bytes were copied (0 when
         * [srcOffset] is at or past the published frontier). The published count
         * is read once, so the copied span is always within fully copied bytes.
         */
        fun copyPublishedTo(dst: ByteArray, dstOffset: Int, srcOffset: Int, length: Int): Int {
            val published = publishedBytes
            if (srcOffset < 0 || length <= 0 || srcOffset >= published) return 0
            val count = minOf(length, published - srcOffset, dst.size - dstOffset)
            if (count <= 0) return 0
            System.arraycopy(buffer, srcOffset, dst, dstOffset, count)
            return count
        }

        /** Monotonic, clamped publication after a chunk copy; single writer (owner thread). */
        internal fun publish(cumulative: Long) {
            synchronized(this) {
                val next = cumulative.coerceIn(0L, buffer.size.toLong()).toInt()
                if (next > publishedBytes) publishedBytes = next
            }
        }

        /** Marks the block complete; call only after the exact bytes fill [buffer]. */
        internal fun complete() {
            synchronized(this) {
                if (state != State.RUNNING) return
                publishedBytes = buffer.size
                state = State.COMPLETED
            }
        }

        /** Marks the fetch failed; the partial bytes stay readable but are never cached. */
        internal fun fail(cause: Throwable) {
            synchronized(this) {
                if (state != State.RUNNING) return
                failure = cause
                state = State.FAILED
            }
        }
    }

    /**
     * One caller's interest in an in-flight fetch. Every caller of [get] (owner
     * and joiners alike) acquires an interest for the duration of its call and
     * releases it on the way out; a close/stall path may also [release] it early
     * from another thread, which promptly unblocks that caller's [get] with an
     * IOException. Releasing one interest never cancels the underlying Call while
     * other interests remain — a new open that joined a prefetch of the same
     * block is not killed by the prefetch's close, and vice versa. Only the
     * last interest leaving (or an explicit terminal [cancelFetch], e.g. a stall
     * judgement that condemns the connection itself) cancels the underlying
     * Call. [partial] is the fetch's shared [PartialBlock] instance.
     */
    internal class FetchInterest internal constructor(
        val partial: PartialBlock,
        private val flight: InFlightFetch,
    ) {
        private val released = AtomicBoolean(false)
        val isReleased: Boolean get() = released.get()

        /**
         * Per-interest guarded view of the underlying Call, handed to
         * onCallRegistered: [Call.cancel] releases only this interest instead of
         * cancelling the shared fetch outright. Everything else delegates to the
         * real Call once it is registered.
         */
        internal val guardedCall: Call = GuardedCall()

        /** Idempotent: leaving twice never double-decrements the interest count. */
        fun release() {
            if (released.compareAndSet(false, true)) flight.releaseInterest()
        }

        /**
         * Terminal cancellation of the underlying fetch regardless of remaining
         * interests — reserved for a stall judgement against the connection
         * itself, not for one consumer closing. The partial is marked failed
         * and nothing is cached; a later [get] of the same range refetches.
         */
        fun cancelFetch() = flight.cancelFetchTerminally()

        private inner class GuardedCall : Call {
            override fun request(): Request = flight.call?.request() ?: flight.fallbackRequest()
            override fun execute(): Response =
                flight.call?.execute() ?: throw IOException("range fetch call not registered yet")
            override fun enqueue(responseCallback: Callback) {
                val real = flight.call ?: throw IOException("range fetch call not registered yet")
                real.enqueue(responseCallback)
            }
            override fun cancel() = release()
            override fun isExecuted(): Boolean = flight.call?.isExecuted() ?: false
            override fun isCanceled(): Boolean = isReleased || flight.call?.isCanceled() == true
            override fun timeout(): Timeout = flight.call?.timeout() ?: Timeout()
            override fun clone(): Call = flight.call?.clone() ?: this
        }
    }

    /**
     * One deduped in-flight fetch: the shared task, its [PartialBlock], the
     * progress / Call-registration listeners of every caller joined on it, and an
     * interest reference count. The owner thread registers the OkHttp Call before
     * executing it and publishes each streamed chunk into the partial; joiners
     * that arrive later share the same partial, are handed their own guarded Call
     * (cancelling it releases only their interest) and the latest cumulative
     * count, then every subsequent chunk. The underlying Call is cancelled only
     * when the last interest leaves or [cancelFetchTerminally] is invoked.
     */
    internal class InFlightFetch(
        private val url: String,
        private val headers: Map<String, String>,
        private val start: Long,
        private val end: Long,
    ) {
        /**
         * Preallocated exact-block buffer. An out-of-range length allocates
         * nothing and lets [fetch] raise the same length-mismatch error as
         * before instead of attempting a bogus allocation here.
         */
        val partial = PartialBlock(
            (end - start + 1).let { if (it in 1..Int.MAX_VALUE.toLong()) ByteArray(it.toInt()) else ByteArray(0) },
        )
        lateinit var task: FutureTask<ByteArray>
        private val stateLock = Any()
        private val progressListeners = mutableListOf<(Long) -> Unit>()
        private val callListeners = mutableListOf<Pair<FetchInterest, (Call) -> Unit>>()
        @Volatile var call: Call? = null
            private set
        @Volatile var cumulativeBytes: Long = 0L
            private set
        /** Live interests, guarded by [stateLock]; acquire/release are the only mutators. */
        private var interests = 0
        /**
         * Set when the last interest left or a terminal cancel landed before the
         * Call was registered (or before the owner even started the task), so
         * registration / task start can abort instead of issuing a request
         * nobody is waiting for. Guarded by [stateLock].
         */
        private var cancelRequested = false
        /** Cache hook: drop this flight from the in-flight map once abandoned. */
        var onAbandoned: (() -> Unit)? = null

        /**
         * Takes a new interest unless this flight is already doomed: cancelled
         * (last interest left or a terminal stall cancel) or failed. The check
         * and the increment are atomic under [stateLock], which [releaseInterest]
         * and [cancelFetchTerminally] also hold while setting [cancelRequested],
         * so a joiner either lands before the cancellation (and keeps the fetch
         * alive) or is rejected after it — never joins a fetch that is already
         * being torn down. This matters because the cache lock alone cannot
         * guarantee it: the last release drops to zero without holding the cache
         * lock, and the flight stays mapped until onAbandoned / the owner
         * cleanup takes that lock, so a new seek/open in that window would
         * otherwise join the cancelled flight, eat its Canceled, and burn a
         * retry. Returns null for a doomed flight; the caller must start a
         * fresh fetch instead.
         */
        fun tryAcquire(): FetchInterest? = synchronized(stateLock) {
            if (cancelRequested || partial.state == PartialBlock.State.FAILED) {
                null
            } else {
                interests++
                FetchInterest(partial, this)
            }
        }

        /** Takes a new interest in a flight known to be live (freshly created). */
        fun acquire(): FetchInterest =
            tryAcquire() ?: error("cannot acquire an interest in a cancelled or failed fetch")

        /**
         * One interest leaves. Only the last one out of a still-running fetch
         * cancels the underlying Call and unmaps the flight, so a later [get] of
         * the same range starts a fresh fetch instead of joining a doomed one.
         * Lock order: [stateLock] is released before the cache-lock callback and
         * the Call cancel, matching acquire-under-cache-lock without inversion.
         */
        fun releaseInterest() {
            var abandoned = false
            var callToCancel: Call? = null
            synchronized(stateLock) {
                if (interests > 0) interests--
                if (interests == 0 && partial.state == PartialBlock.State.RUNNING) {
                    cancelRequested = true
                    abandoned = true
                    callToCancel = call
                }
            }
            if (abandoned) {
                onAbandoned?.invoke()
                callToCancel?.cancel()
            }
        }

        /** Terminal stall judgement: cancel the underlying Call whoever still holds an interest. */
        fun cancelFetchTerminally() {
            val callToCancel: Call?
            synchronized(stateLock) {
                if (partial.state != PartialBlock.State.RUNNING) return
                cancelRequested = true
                callToCancel = call
            }
            callToCancel?.cancel()
        }

        fun isCancelRequested(): Boolean = synchronized(stateLock) { cancelRequested }

        /** The request [fetch] issues, rebuilt for a guarded Call asked before registration. */
        fun fallbackRequest(): Request = Request.Builder().url(url).header("Range", "bytes=$start-$end").apply {
            headers.forEach { (name, value) -> if (!name.equals("range", true)) header(name, value) }
        }.build()

        fun addListeners(onProgress: ((Long) -> Unit)?, interest: FetchInterest, onCallRegistered: ((Call) -> Unit)?) {
            val callAlreadyRegistered: Boolean
            val cumulative: Long
            synchronized(stateLock) {
                onProgress?.let { progressListeners.add(it) }
                onCallRegistered?.let { callListeners.add(interest to it) }
                callAlreadyRegistered = call != null
                cumulative = cumulativeBytes
            }
            // Notify outside the lock: a listener may release its interest or take other locks.
            if (callAlreadyRegistered && onCallRegistered != null) runCatching { onCallRegistered(interest.guardedCall) }
            if (cumulative > 0L && onProgress != null) runCatching { onProgress(cumulative) }
        }

        fun registerCall(newCall: Call) {
            val listeners: List<Pair<FetchInterest, (Call) -> Unit>>
            val cancelNow: Boolean
            synchronized(stateLock) {
                call = newCall
                cancelNow = cancelRequested
                listeners = callListeners.toList()
            }
            listeners.forEach { (interest, listener) -> runCatching { listener(interest.guardedCall) } }
            // Everyone already left (or a terminal cancel landed) before the Call
            // existed: abort it now instead of streaming a block nobody wants.
            if (cancelNow) newCall.cancel()
        }

        fun emitProgress(cumulative: Long) {
            val listeners: List<(Long) -> Unit>
            synchronized(stateLock) {
                cumulativeBytes = cumulative
                listeners = progressListeners.toList()
            }
            listeners.forEach { runCatching { it(cumulative) } }
        }
    }

    private fun trackCall(call: Call) {
        synchronized(lock) { activeCalls.add(call) }
    }

    private fun untrackCall(call: Call) {
        synchronized(lock) { activeCalls.remove(call) }
    }

    /** Stable absolute byte grid shared by warm-up, normal reads and arbitrary seek ranges. */
    fun demandRange(position: Long, openStart: Long, blockBytes: Int, resourceEnd: Long): ByteRange {
        val offset = position - openStart
        val cap = blockBytes.takeIf { it > 0 } ?: ParallelRangePolicy.DEFAULT_BLOCK_BYTES
        val step = minOf(cap, when {
            offset == 0L -> 64 * 1024
            offset < WARM_BYTES -> 128 * 1024
            offset < 8L * 1024 * 1024 -> 256 * 1024
            else -> 4 * 1024 * 1024
        }).toLong()
        return ByteRange(position, position + minOf(resourceEnd - position, step - 1 - position % step))
    }

    fun rangeAt(position: Long, configuredBlockBytes: Int, resourceEnd: Long, startupStart: Long = 16L * 1024 * 1024, mediumStart: Long = 64L * 1024 * 1024): ByteRange? {
        if (position < 0L || position > resourceEnd) return null
        val (base, step) = when {
            position < startupStart -> 0L to (64L * 1024)
            position < mediumStart -> startupStart to (128L * 1024)
            else -> mediumStart to maxOf(LARGE_CHUNK_BYTES, configuredBlockBytes.coerceIn(64 * 1024, 4 * 1024 * 1024).toLong())
        }
        val start = base + ((position - base) / step) * step
        return ByteRange(start, minOf(resourceEnd, start + step - 1))
    }

    internal fun forwardBufferedStart(playheadMs: Long, endMs: Long, durationMs: Long): Long {
        val end = endMs.coerceAtLeast(0L).let { if (durationMs > 0L) it.coerceAtMost(durationMs) else it }
        return playheadMs.coerceAtLeast(0L).coerceAtMost(end)
    }

    /** Exact duplicate requests, including warm-up and playback reads, share one upstream fetch. */
    fun get(client: OkHttpClient, url: String, headers: Map<String, String>, start: Long, end: Long, cacheKey: String? = null): ByteArray =
        get(client, url, headers, start, end, cacheKey, onProgress = null, onCallRegistered = null, onNetworkBytes = null)

    /**
     * Progress / cancellation-aware overload (D1): [onProgress] receives the fetch's
     * cumulative byte count after every streamed chunk (feed it to a [StallTracker]),
     * and [onCallRegistered] receives this caller's guarded view of the in-flight
     * OkHttp [Call]. Cancelling that view from a close/shutdown path or when a
     * stall is judged releases only this caller's interest in the shared fetch:
     * the underlying Call — the only way to abort the blocked socket read — is
     * cancelled only when the last interest leaves, so one consumer closing
     * never kills the owner or other joiners of the same block. A discarded
     * partial is never cached and never resumed; a refetch re-reads the full range.
     *
     * [onInterest] receives this caller's [FetchInterest] before the fetch starts
     * (owner) or at join time (joiner); its [FetchInterest.partial] is the same
     * [PartialBlock] instance for owner and joiners, publishing already-landed
     * bytes chunk by chunk so a joiner need not wait for the whole block.
     *
     * [onNetworkBytes] (E1) receives each streamed chunk's byte *delta* as it lands
     * on the network, for sustained-throughput metering. It is wired only on the
     * owner path (see [getInternal]): a cache hit returns before any fetch exists,
     * so hit bytes never reach a meter — that exclusion holds by construction, not
     * by caller discipline — and a joiner never triggers it either, so one network
     * byte is never counted twice by two callers sharing a fetch. Metering is
     * therefore streaming, not block-completion based: bytes of a block still in
     * flight on a collapsing link count as they arrive.
     *
     * Dedup is unchanged: exact duplicate ranges still share one upstream fetch, the
     * owner still runs it synchronously, and every joined caller gets its guarded
     * Call plus progress from the join point on. A cache hit invokes no callback
     * and issues no request.
     */
    fun get(client: OkHttpClient, url: String, headers: Map<String, String>, start: Long, end: Long, cacheKey: String?, onProgress: ((Long) -> Unit)?, onCallRegistered: ((Call) -> Unit)?, onNetworkBytes: ((Long) -> Unit)? = null, onInterest: ((FetchInterest) -> Unit)? = null): ByteArray =
        getInternal(client, url, headers, start, end, cacheKey, onProgress, onCallRegistered, onNetworkBytes, onInterest, fetcher = null)

    /**
     * Test seam (C1/C4): [fetcher] replaces the real Range fetch so unit tests can count upstream
     * requests without sockets — e.g. a warmed block hit by a demand read must not call it again.
     * Production callers use the overloads above, which fetch for real.
     */
    internal fun get(client: OkHttpClient, url: String, headers: Map<String, String>, start: Long, end: Long, cacheKey: String?, fetcher: (() -> ByteArray)?): ByteArray =
        getInternal(client, url, headers, start, end, cacheKey, onProgress = null, onCallRegistered = null, onNetworkBytes = null, onInterest = null, fetcher = fetcher?.let { f -> { _, _ -> f() } })

    /**
     * Test seam for the D1 progress/cancel paths: [fetcher] receives the same progress
     * and Call-registration callbacks the real streaming fetch uses, so tests can count
     * requests across the hit, refetch-after-cancel and cancel entry points without sockets.
     * [onNetworkBytes] rides the same owner-only wiring as production, so tests can pin
     * the hit/joiner exclusion of network-byte metering through the fetcher's progress.
     * A fetcher that wants mid-flight partial bytes visible writes them into the
     * [PartialBlock.buffer] handed out via [onInterest] before emitting progress,
     * exactly like the real fetch copies each chunk before publishing it.
     */
    internal fun getForTest(client: OkHttpClient, url: String, headers: Map<String, String>, start: Long, end: Long, cacheKey: String?, onProgress: ((Long) -> Unit)?, onCallRegistered: ((Call) -> Unit)?, onNetworkBytes: ((Long) -> Unit)? = null, onInterest: ((FetchInterest) -> Unit)? = null, fetcher: ((Long) -> Unit, (Call) -> Unit) -> ByteArray): ByteArray =
        getInternal(client, url, headers, start, end, cacheKey, onProgress, onCallRegistered, onNetworkBytes, onInterest, fetcher)

    private fun getInternal(client: OkHttpClient, url: String, headers: Map<String, String>, start: Long, end: Long, cacheKey: String?, onProgress: ((Long) -> Unit)?, onCallRegistered: ((Call) -> Unit)?, onNetworkBytes: ((Long) -> Unit)?, onInterest: ((FetchInterest) -> Unit)?, fetcher: (((Long) -> Unit, (Call) -> Unit) -> ByteArray)?): ByteArray {
        val key = Key(memoryKey(url, cacheKey), headerHash(headers), start, end)
        var owner = false
        lateinit var interest: FetchInterest
        val flight = synchronized(lock) {
            // Cache hit: returns here, before any fetch or callback exists, so
            // onNetworkBytes (and every other callback) can never fire for hit
            // bytes — the metering exclusion is structural.
            cache[key]?.let { return it }
            // Join only a live flight. A mapped flight may already be doomed:
            // the last interest can leave (or a terminal stall cancel can land)
            // without holding this lock, and the flight stays mapped until
            // onAbandoned / the owner cleanup unmaps it. tryAcquire rejects a
            // cancelled/failed flight atomically against that teardown, and
            // the fresh flight below replaces it in the map; the doomed
            // flight's conditional remove(key, flight) cleanup cannot evict
            // the replacement.
            val existing = inFlight[key]
            val joined = existing?.tryAcquire()
            if (existing != null && joined != null) {
                interest = joined
                existing
            } else InFlightFetch(url, headers, start, end).also { created ->
                interest = created.acquire()
                created.onAbandoned = { synchronized(lock) { inFlight.remove(key, created) } }
                // Owner-only metering wiring: only the caller that created this
                // flight contributes its onNetworkBytes. Joiners take the
                // inFlight branch above and their callback is dropped, so shared
                // network bytes are metered exactly once. The wrapper turns the
                // fetch's cumulative progress into deltas; fetch()'s read loop
                // itself is untouched.
                val ownerOnNetworkBytes = onNetworkBytes
                created.task = FutureTask<ByteArray> {
                    try {
                        // Every interest left (or a terminal cancel landed) before
                        // the owner started: issue no request at all.
                        if (created.isCancelRequested()) throw IOException("Canceled")
                        val register: (Call) -> Unit = { call -> trackCall(call); created.registerCall(call) }
                        var lastCumulative = 0L
                        val emit: (Long) -> Unit = { cumulative ->
                            // The chunk is already copied into the partial buffer
                            // when progress fires; publish before notifying so a
                            // progress listener reading the partial sees at least
                            // this many usable bytes.
                            created.partial.publish(cumulative)
                            created.emitProgress(cumulative)
                            val delta = cumulative - lastCumulative
                            lastCumulative = cumulative
                            if (delta > 0L) ownerOnNetworkBytes?.let { runCatching { it(delta) } }
                        }
                        val bytes = fetcher?.invoke(emit, register)
                            ?: fetch(client, url, headers, start, end, created.partial, emit, register)
                        // Only a complete, exact-length block completes the
                        // partial (and, in the owner cleanup below, the cache).
                        // The real fetch already validates this; the check also
                        // pins the fetcher seam to the same contract.
                        val expected = end - start + 1
                        if (expected <= 0L || expected > Int.MAX_VALUE || bytes.size.toLong() != expected) {
                            throw IOException("range length mismatch ${bytes.size} != $expected")
                        }
                        if (bytes !== created.partial.buffer) {
                            System.arraycopy(bytes, 0, created.partial.buffer, 0, bytes.size)
                        }
                        created.partial.complete()
                        created.partial.buffer
                    } catch (t: Throwable) {
                        // Failure is perceivable on the shared partial and the
                        // partial bytes are never cached; the flight is unmapped
                        // by the owner cleanup so the same range can retry.
                        created.partial.fail(t)
                        throw t
                    }
                }
                inFlight[key] = created
                owner = true
            }
        }
        try {
            flight.addListeners(onProgress, interest, onCallRegistered)
            onInterest?.let { runCatching { it(interest) } }
            if (owner) {
                flight.task.run()
                val bytes = runCatching { flight.task.get() }.getOrNull()
                synchronized(lock) {
                    // Complete exact blocks only: the task already enforced the
                    // exact length, so a partial can never reach the cache.
                    if (inFlight.remove(key, flight) && bytes != null) {
                        cache.put(key, bytes)?.let { replaced -> cacheBytes -= replaced.size }
                        cacheBytes += bytes.size
                        evictLocked()
                    }
                }
                flight.call?.let { untrackCall(it) }
            }
            return awaitFlight(flight, interest)
        } finally {
            interest.release()
        }
    }

    /**
     * Waits for the shared fetch, but a caller whose interest was released from
     * another thread (its close/stall path) unblocks promptly with a Canceled
     * IOException instead of waiting for a block it no longer wants — while the
     * fetch itself keeps running for any remaining interests. A result that
     * already landed wins over a racing release.
     */
    private fun awaitFlight(flight: InFlightFetch, interest: FetchInterest): ByteArray {
        while (true) {
            if (interest.isReleased && !flight.task.isDone) throw IOException("Canceled")
            try {
                return flight.task.get(50, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                // Re-check the release flag; the fetch is still running.
            } catch (e: ExecutionException) {
                val cause = e.cause ?: e
                if (cause is IOException) throw cause
                throw IOException("shared range fetch failed", cause)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw e
            }
        }
    }

    private fun parseProbe(response: Response): ProbeResult? {
        if (response.code != 206) return null
        val match = probeRange.matchEntire(response.header("Content-Range")?.trim() ?: return null) ?: return null
        val end = match.groupValues[1].toLongOrNull() ?: return null
        val total = match.groupValues[2].toLongOrNull() ?: return null
        if (end >= total) return null
        val metadata = listOf("Content-Type", "Accept-Ranges", "ETag", "Last-Modified")
            .mapNotNull { name -> response.header(name)?.let { name to listOf(it) } }.toMap()
        return ProbeResult(total, metadata)
    }

    fun rememberProbe(url: String, headers: Map<String, String>, cacheKey: String, response: Response) {
        val result = parseProbe(response)
        val key = LengthKey(memoryKey(url, cacheKey), headerHash(headers))
        synchronized(lock) {
            lengths[key] = LengthEntry(result?.length ?: 0L, clockMs(), result?.headers.orEmpty())
        }
    }

    fun probeLength(client: OkHttpClient, url: String, headers: Map<String, String>, cacheKey: String? = null, declaredRange: Boolean = false): Long? {
        val probeStart = StartupLog.now()
        val startupGen = StartupLog.generation()
        val length = probeLengthInternal(client, url, headers, cacheKey, prober = null, declaredRange = declaredRange)
        StartupLog.recordProbe(startupGen, StartupLog.now() - probeStart)
        return length
    }

    /** Test seam mirroring [get]'s fetcher: [prober] replaces the real bytes=0-0 probe (no sockets in unit tests). */
    internal fun probeLength(client: OkHttpClient, url: String, headers: Map<String, String>, cacheKey: String?, prober: (() -> Long?)?): Long? =
        probeLengthInternal(client, url, headers, cacheKey, prober)

    private fun probeLengthInternal(client: OkHttpClient, url: String, headers: Map<String, String>, cacheKey: String?, prober: (() -> Long?)?, declaredRange: Boolean = false): Long? {
        val key = LengthKey(memoryKey(url, cacheKey), headerHash(headers))
        val now = clockMs()
        var owner = false
        val task = synchronized(lock) {
            lengths[key]?.takeIf { now - it.atMs < LENGTH_TTL_MS }?.let { return it.length.takeIf { length -> length > 0L } }
            lengths.remove(key)
            lengthInFlight[key] ?: FutureTask<ProbeResult?> {
                if (prober != null) return@FutureTask prober()?.takeIf { it > 0L }?.let { ProbeResult(it, emptyMap()) }
                val last = if (declaredRange) PROBE_BYTES - 1 else 0
                val request = Request.Builder().url(url).header("Range", "bytes=0-$last").apply {
                    headers.forEach { (name, value) -> if (!name.equals("range", true)) header(name, value) }
                }.build()
                val call = client.newCall(request)
                trackCall(call)
                try {
                    call.execute().use { response ->
                        if (declaredRange && response.code == 200) ProbeResult(0L, emptyMap()) else parseProbe(response)
                    }
                } finally {
                    untrackCall(call)
                }
            }.also { lengthInFlight[key] = it; owner = true }
        }
        if (owner) {
            task.run()
            val result = runCatching { task.get() }.getOrNull()
            synchronized(lock) {
                if (lengthInFlight.remove(key, task) && result != null) {
                    lengths[key] = LengthEntry(result.length, now, result.headers)
                }
            }
        }
        return runCatching { task.get()?.length?.takeIf { it > 0L } }.getOrNull()
    }

    fun responseHeaders(url: String, headers: Map<String, String>, cacheKey: String? = null): Map<String, List<String>> = synchronized(lock) {
        lengths[LengthKey(memoryKey(url, cacheKey), headerHash(headers))]?.takeIf { clockMs() - it.atMs < LENGTH_TTL_MS }?.headers.orEmpty()
    }

    fun warm(task: Runnable) = synchronized(lock) {
        if (warmer.isShutdown) warmer = newWarmer()
        warmer.execute(task)
    }

    /**
     * Streams one exact range in [STREAM_CHUNK_BYTES] chunks straight into the
     * flight's preallocated [PartialBlock.buffer], reporting the cumulative byte
     * count after each chunk copy so the partial publishes it and a
     * [StallTracker] can judge progress. The 206 and exact-length validation is
     * unchanged, as are the cache key and block grid: only a complete,
     * exact-length block is returned (and cached by the caller); the partial
     * bytes of a failed fetch are never cached. Cancelling the registered
     * [Call] (last interest leaving, terminal stall, or [cancelInFlightCalls])
     * aborts the blocked read with an IOException — there is deliberately no
     * resume, a refetch re-reads the full range and reproduces the same bytes.
     */
    private fun fetch(client: OkHttpClient, url: String, headers: Map<String, String>, start: Long, end: Long, partial: PartialBlock, onProgress: (Long) -> Unit, onCallRegistered: (Call) -> Unit): ByteArray {
        val request = Request.Builder().url(url).header("Range", "bytes=$start-$end").apply {
            headers.forEach { (name, value) -> if (!name.equals("range", true)) header(name, value) }
        }.build()
        val call = client.newCall(request)
        onCallRegistered(call)
        call.execute().use { response ->
            if (response.code != 206) throw IOException("upstream HTTP ${response.code} for range $start-$end")
            val body = response.body ?: throw IOException("empty range response")
            val expectedLong = end - start + 1
            if (expectedLong <= 0L || expectedLong > Int.MAX_VALUE) throw IOException("range length mismatch $expectedLong for range $start-$end")
            val expected = expectedLong.toInt()
            val bytes = partial.buffer
            var offset = 0
            val chunk = ByteArray(STREAM_CHUNK_BYTES)
            val stream = body.byteStream()
            while (true) {
                val read = stream.read(chunk)
                if (read < 0) break
                if (read == 0) continue
                if (offset + read > expected) throw IOException("range length mismatch ${offset + read} != $expected")
                System.arraycopy(chunk, 0, bytes, offset, read)
                offset += read
                // Copy first, publish second: onProgress publishes offset into
                // the partial, so published bytes are always fully copied.
                onProgress(offset.toLong())
            }
            if (call.isCanceled()) throw IOException("Canceled")
            if (offset != expected) throw IOException("range length mismatch $offset != $expected")
            return bytes
        }
    }

    /**
     * Cancels every in-flight upstream Call (range fetches and length probes). This is
     * the cache-level close/shutdown linkage: a blocked socket read ignores thread
     * interrupts, so Call.cancel is the only abort that lands. Affected fetches fail
     * with an IOException, their partial blocks are discarded, and nothing is cached
     * under their keys — a later [get] for the same range refetches from byte zero.
     * This is the terminal, cache-wide path and ignores interest counts; callers
     * that need scoped cancellation (one data source / proxy closing while others
     * keep playing) cancel the guarded Call handed to their onCallRegistered
     * instead, which releases only their own interest.
     */
    fun cancelInFlightCalls() {
        val calls = synchronized(lock) { activeCalls.toList() }
        calls.forEach { it.cancel() }
    }

    /**
     * Shutdown path: cancels all in-flight Calls first (so blocked reads actually
     * abort), then stops the warmer. The cache stays usable afterwards — [warm]
     * recreates its executor and [get] refetches any range whose fetch was cancelled.
     */
    fun shutdown() {
        cancelInFlightCalls()
        synchronized(lock) { warmer.shutdownNow() }
    }

    fun clearCompleted() = synchronized(lock) {
        inFlight.clear()
        lengthInFlight.clear()
        trimMemory()
    }

    fun trimMemory() = synchronized(lock) {
        cache.clear()
        cacheBytes = 0L
        lengths.clear()
    }

    private fun headerHash(headers: Map<String, String>): String {
        val canonical = headers.entries.sortedBy { it.key.lowercase() }
            .joinToString("\n") { "${it.key.lowercase()}:${it.value}" }
        return MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
    }

    private fun evictLocked() {
        val iterator = cache.entries.iterator()
        while (cacheBytes > MAX_CACHE_BYTES && iterator.hasNext()) {
            val entry = iterator.next()
            cacheBytes -= entry.value.size
            iterator.remove()
        }
    }
}
