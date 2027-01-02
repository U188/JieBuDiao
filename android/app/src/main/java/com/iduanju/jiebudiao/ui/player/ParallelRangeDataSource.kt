package com.iduanju.jiebudiao.ui.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import okhttp3.Call
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

internal class RangePlayback {
    @Volatile var bufferedMs = 0L
        private set
    @Volatile var canPrefetch = false
        private set
    private var resumeAtMs = Long.MAX_VALUE

    fun reset() {
        bufferedMs = 0L
        canPrefetch = false
        resumeAtMs = StartupLog.now() + PREFETCH_DELAY_MS
    }

    fun update(aheadMs: Long, playing: Boolean) {
        bufferedMs = aheadMs.coerceAtLeast(0L)
        canPrefetch = playing && aheadMs >= LOW_BUFFER_MS && StartupLog.now() >= resumeAtMs
    }

    companion object {
        const val PREFETCH_DELAY_MS = 2_500L
        const val LOW_BUFFER_MS = 4_000L
        const val FULL_BUFFER_MS = 10_000L
    }
}

/**
 * Parallel Range fetching for progressive files (C1: default-enabled, adaptive).
 *
 * Some CDNs throttle a single HTTP connection hard (e.g. anonymous Quark download links at
 * ~0.1 MB/s), which starves a 4K file. This source fetches the requested window in blocks
 * over several connections and hands the reader ordered blocks from a bounded buffer.
 * If the upstream does not honour Range (probe is not 206) it transparently delegates to
 * the regular HTTP data source, so behaviour degrades to the pre-feature path. A block whose
 * retries are exhausted degrades the whole open to a single connection instead of failing
 * playback (see [RangeDegradeStateMachine]); only a failure in the degraded single-connection
 * retry terminates the open through the existing failure path.
 */
internal class ParallelRangeDataSource(
    private val client: OkHttpClient,
    private val headers: Map<String, String>,
    private val connections: Int,
    private val blockBytes: Int,
    private val fallbackFactory: DataSource.Factory,
    private val knownLength: Long? = null,
    private val lengthProbeAttempted: Boolean = false,
    private val cacheKey: String? = null,
    // D2/D3 passthroughs (defaults keep older Factory call sites unchanged):
    // [startLimit] is the startup connection count
    // (Playable.startupConnections; 0 = unset, AdaptiveConnections falls back to its
    // default start), [bitrateBps] is the stream bitrate published on the throughput
    // probe beside the measured aggregate (0 = unknown).
    private val startLimit: Int = 0,
    private val bitrateBps: Long = 0L,
    // Adaptive ceiling passthrough: 0 = unset, derive from [connections] via
    // AdaptiveConnections.ceilingFor (the historic path). A caller that knows the
    // raw plugin declaration passes ceilingFor(rawDeclared) here instead, so the
    // undeclared default path (effective connections 4) keeps its historic
    // ceiling of 8 rather than reading as a declared 4.
    private val ceiling: Int = 0,
    private val rangePlayback: RangePlayback? = null,
) : DataSource, RangeThroughputEvidence {

    class Factory(
        private val client: OkHttpClient,
        private val headers: Map<String, String>,
        private val connections: Int,
        private val blockBytes: Int,
        private val fallbackFactory: DataSource.Factory,
        private val knownLength: Long? = null,
        private val lengthProbeAttempted: Boolean = false,
        private val cacheKey: String? = null,
        private val startLimit: Int = 0,
        private val bitrateBps: Long = 0L,
        private val ceiling: Int = 0,
        private val rangePlayback: RangePlayback? = null,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            ParallelRangeDataSource(client, headers, connections, blockBytes, fallbackFactory, knownLength, lengthProbeAttempted, cacheKey, startLimit, bitrateBps, ceiling, rangePlayback)
    }

    private var listener: TransferListener? = null
    @Volatile private var delegate: DataSource? = null
    private var spec: DataSpec? = null
    private var uri: Uri? = null
    private var rangeHeaders: Map<String, List<String>> = emptyMap()

    private val lock = Object()
    private val blocks = OrderedBlockBuffer(blockBytes, exactStart = rangePlayback != null)
    private var activeWorkers = 0
    private var workerCount = 0
    private var warmWorkers = 0
    private var warmAfterMs = 0L
    private var warmCursor = 0L
    private val warmCalls = mutableSetOf<Call>()
    private val adaptiveCeiling: Int = if (ceiling > 0) {
        ceiling.coerceIn(1, AdaptiveConnections.MAX_CONNECTIONS)
    } else {
        AdaptiveConnections.ceilingFor(connections)
    }
    private val adaptive = AdaptiveConnections(
        ceiling = adaptiveCeiling,
        startLimit = if (rangePlayback != null) AdaptiveConnections.MIN_NORMAL_CONNECTIONS else startLimit,
    )
    /**
     * E1 sustained-throughput meter: fed streamed network bytes from every owner
     * fetch (see SharedRangeBlockCache's onNetworkBytes), so it tracks the real
     * delivered rate even while no block completes on a collapsing link. Calibre
     * split: [adaptive]'s EMA is the per-connection instantaneous rate and only
     * drives connection-count adaptation; this meter's windowed rate drives the
     * throughput probe, the startup-gate evidence and dlKbps. Reset in [open]
     * beside [AdaptiveConnections.reset]; thread-safe for the worker pool.
     */
    private var meter = SustainedThroughputMeter()
    private val degrade = RangeDegradeStateMachine()
    // D1 stall-restart accounting (bounded, unit-tested via StallRestartPolicy): a stall
    // restart never consumes fetchBlock's 2-attempt failure budget; per-block restarts cap
    // at MAX_STALL_RESTARTS_PER_BLOCK and 3 consecutive stalls (any block success clears
    // the count) degrade the open through the existing ladder.
    private val stallPolicy = StallRestartPolicy()
    /**
     * In-flight fetch sessions keyed by range start (grid ranges are unique per open, so
     * one live session per start): the OkHttp Call to cancel plus the StallTracker fed
     * by streamed progress. Guarded by [lock]; the watchdog scans it every 250 ms.
     */
    private val sessions = HashMap<Long, FetchSession>()
    private var watchdogThread: Thread? = null

    /** One in-flight fetch attempt: progress tracker + the Call that can abort its read. */
    private class FetchSession(val tracker: StallTracker) {
        @Volatile var call: Call? = null
        /** Set by the watchdog before cancelling, so the fetch thread reports a stall. */
        @Volatile var stalled: Boolean = false
        /**
         * Network bytes this attempt actually pulled (owner path only; 0 for a
         * cache hit or a joined fetch). Feeds the adaptive EMA on completion so
         * hit/join blocks — whose bytes.size describes no network work — never
         * seed a per-connection rate sample.
         */
        @Volatile var networkBytes: Long = 0L
        /** This caller's refcounted interest in the shared fetch (partial handle + release). */
        @Volatile var interest: SharedRangeBlockCache.FetchInterest? = null
    }
    private var executor: ExecutorService? = null
    private var endPos = -1L
    private var total = -1L
    private var failure: Throwable? = null
    @Volatile private var closed = false
    /**
     * Set only by [closeTerminally] for single-use sources:
     * unlike a normal [close] — after which ExoPlayer may reopen this same
     * instance on seek — a terminally closed source can never be revived by
     * a racing [open]. Guarded by [lock].
     */
    private var terminallyClosed = false
    /** Distinguishes late network completions from a subsequent open() on this same instance. */
    @Volatile private var generation = 0L
    /**
     * [StartupLog] generation of the load attempt this open belongs to, captured in
     * [open]. Throughput reporting stamps measurements with this captured value —
     * never with the generation current at block-completion time — so a block from a
     * superseded attempt cannot be relabelled as the live attempt's evidence. The
     * one exception is a preload takeover: a source opened by the preload manager
     * under the previous attempt keeps loading for the new attempt without a fresh
     * [open], so its captured generation is stale while the source itself is the
     * live attempt's loader. [publishTakeoverEvidenceLocked] re-attributes such a
     * still-open source to the new attempt (guarded by [TakeoverAdoption]); a
     * superseded source is closed on release and can never adopt. Writes happen
     * under [lock]; volatile so the seek-diagnosis pushes (open / network bytes
     * / first-block delivery) can read the captured generation without taking
     * [lock] on hot paths.
     */
    @Volatile private var startupGeneration = 0L
    /**
     * Hashed identity of this source for the seek-diagnosis pushes (see
     * [StartupLog.bindPrimarySource]): the episode cache key when present,
     * else the request address, hashed at [open]. A next-episode preload
     * opened during the current attempt captures the current generation, so
     * the pushes carry this identity beside the generation and StartupLog
     * drops any source that is not the attempt's bound primary. Seek reopens
     * of the main source and a taken-over preload keep the same identity
     * (same Playable), so their pushes still land. Volatile for the same
     * lock-free hot-path reads as [startupGeneration].
     */
    @Volatile private var diagnosisSourceId: String? = null

    /** Connections allowed to fetch right now: 1 while degraded, else the adaptive limit. Guarded by [lock] for workers. */
    private val activeLimit: Int get() = degrade.activeLimitOverride ?: adaptive.limit

    /** Total object length discovered by the 0-0 probe, or the fallback HTTP response headers. */
    internal val resourceLength: Long
        get() {
            if (total > 0L) return total
            val response = delegate?.responseHeaders.orEmpty()
            response.entries.firstOrNull { it.key.equals("Content-Range", true) }
                ?.value?.firstOrNull()?.let { value ->
                    Regex("""/(\d+)\s*$""").find(value)?.groupValues?.get(1)?.toLongOrNull()?.let { return it }
                }
            return response.entries.firstOrNull { it.key.equals("Content-Length", true) }
                ?.value?.firstOrNull()?.toLongOrNull() ?: -1L
        }

    /** Total resource size discovered by the Range probe or exposed by the normal HTTP fallback. */
    internal val totalBytes: Long
        get() {
            if (total > 0L) return total
            val h = delegate?.responseHeaders.orEmpty()
            h.entries.firstOrNull { it.key.equals("Content-Range", true) }?.value?.firstOrNull()?.let { value ->
                Regex("""/(\d+)\s*$""").find(value)?.groupValues?.get(1)?.toLongOrNull()?.let { return it }
            }
            return h.entries.firstOrNull { it.key.equals("Content-Length", true) }?.value?.firstOrNull()?.toLongOrNull() ?: -1L
        }

    override fun addTransferListener(transferListener: TransferListener) {
        listener = transferListener
        delegate?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val openGeneration: Long
        val capturedStartupGeneration: Long
        val capturedSourceId: String
        // 同一实例可能在 close() 后被再次 open（seek 重开），先重置全部状态。
        var leftoverCalls: List<Call> = emptyList()
        synchronized(lock) {
            // Terminal close is checked atomically with the state reset below
            // (closed = false, generation bump): an open racing eviction /
            // proxy shutdown either wins this lock first — and the terminal
            // close then truly closes the opened source — or loses and
            // throws here instead of resurrecting a closed source.
            if (terminallyClosed) throw IOException("Range source terminally closed")
            openGeneration = ++generation
            uri = dataSpec.uri
            rangeHeaders = emptyMap()
            startupGeneration = StartupLog.generation()
            capturedStartupGeneration = startupGeneration
            diagnosisSourceId = StartupLog.sourceId(cacheKey?.takeIf { it.isNotEmpty() } ?: dataSpec.uri.toString())
            capturedSourceId = diagnosisSourceId!!
            blocks.reset(dataSpec.position)
            activeWorkers = 0
            workerCount = 0
            warmWorkers = 0
            warmCursor = 0L
            if (rangePlayback == null) adaptive.reset(StartupLog.now())
            meter = SustainedThroughputMeter().apply { reset(System.currentTimeMillis()) }
            degrade.reset()
            stallPolicy.reset()
            // A previous open on this instance should have been closed, but never let a
            // stale session's Call outlive the generation that registered it.
            leftoverCalls = sessions.values.mapNotNull { it.call } + warmCalls
            warmCalls.clear()
            sessions.clear()
            failure = null
            closed = false
            total = -1L
            endPos = -1L
            lock.notifyAll()
        }
        leftoverCalls.forEach { it.cancel() }
        // Seek-diagnosis push at open entry, stamped with the generation this
        // open captured: every extractor reopen counts once, including opens
        // that fall back to the delegate below. Whether it lands in a spell's
        // opens= is the trace's baseline diff — an open before the spell
        // started (e.g. the cold-play open) is not counted into that spell.
        // The ceiling/initial limit ride along for the rebuffer line's
        // ceil=/init=: lim=8 alone cannot tell a declared 48 that never took
        // effect (ceil=8, the undeclared ceiling) from a 48 ceiling shed
        // outside the startup window or a low startup tier (ceil=48,
        // init=4). adaptiveCeiling is exactly this open's ceiling (declared
        // value or the undeclared ceiling, see its declaration above).
        StartupLog.recordSourceOpen(
            capturedStartupGeneration,
            capturedSourceId,
            ceiling = adaptiveCeiling,
            initialLimit = adaptive.initialLimit,
        )
        val probedTotal = knownLength?.takeIf { it > 0L }
            ?: (if (lengthProbeAttempted) null else probeTotal(dataSpec.uri))
            ?: return openDelegate(dataSpec, openGeneration)
        val start = dataSpec.position
        val end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) probedTotal - 1
            else min(probedTotal - 1, dataSpec.position + dataSpec.length - 1)
        if (start > end) throw IOException("Range not satisfiable: $start-$end/$probedTotal")
        val responseHeaders = if (rangePlayback != null) {
            SharedRangeBlockCache.responseHeaders(dataSpec.uri.toString(), headers, cacheKey) + mapOf(
                "Content-Length" to listOf((end - start + 1).toString()),
                "Content-Range" to listOf("bytes $start-$end/$probedTotal"),
            )
        } else emptyMap()
        synchronized(lock) {
            if (generation != openGeneration || closed) throw IOException("Range source closed during open")
            rangeHeaders = responseHeaders
            total = probedTotal
            endPos = end
            // Bounded-length opens (moov / tail index reads, DataSpec.length set)
            // reset into the same urgent state as a seek: the index block is the
            // target and speculative prefetch is capped until its first delivery,
            // after which the cap lifts so a following index read is not held
            // behind this block. Unbounded opens behave identically at their
            // read position.
            blocks.reset(start, end)
            if (rangePlayback != null) {
                val now = StartupLog.now()
                adaptive.reset(now)
                warmAfterMs = now + RangePlayback.PREFETCH_DELAY_MS
            }
        }
        val transferListener = listener
        transferListener?.onTransferStart(this, dataSpec, false)
        synchronized(lock) {
            if (generation == openGeneration && !closed) {
                spec = dataSpec
                OpenRangeSources.register(this)
                ensureWorkers(openGeneration)
                startWatchdog(openGeneration)
                return end - start + 1
            }
        }
        transferListener?.onTransferEnd(this, dataSpec, false)
        throw IOException("Range source closed during open")
    }

    private fun openDelegate(dataSpec: DataSpec, openGeneration: Long): Long {
        if (!isCurrent(openGeneration)) throw IOException("Range source closed during open")
        val fallback = fallbackFactory.createDataSource()
        listener?.let { fallback.addTransferListener(it) }
        synchronized(lock) {
            if (generation != openGeneration || closed) throw IOException("Range source closed during open")
            delegate = fallback
        }
        val opened = fallback.open(dataSpec)
        if (!isCurrent(openGeneration)) {
            runCatching { fallback.close() }
            throw IOException("Range source closed during open")
        }
        return opened
    }

    private fun probeTotal(target: Uri): Long? {
        return SharedRangeBlockCache.probeLength(client, target.toString(), headers, cacheKey, declaredRange = rangePlayback != null)
    }

    private fun ensureWorkers(workerGeneration: Long) {
        val request = spec ?: return
        val target = when {
            rangePlayback != null -> activeLimit
            request.length != C.LENGTH_UNSET.toLong() &&
                SharedRangeBlockCache.rangeAt(request.position, blockBytes, endPos)?.end == endPos -> 1
            else -> adaptiveCeiling
        }
        while (workerCount < target) {
            workerCount++
            spawnWorker(workerGeneration)
        }
    }

    private fun spawnWorker(workerGeneration: Long) {
        val pool = executor ?: Executors.newFixedThreadPool(MAX_WORKERS) { runnable ->
            Thread(runnable, "parallel-range").apply { isDaemon = true }
        }.also { executor = it }
        pool.execute {
            while (isCurrent(workerGeneration)) {
                val work: SharedRangeBlockCache.ByteRange
                synchronized(lock) {
                    while (true) {
                        if (!isCurrent(workerGeneration) || failure != null) return@execute
                        if (blocks.exhausted(endPos)) return@execute
                        // Workers beyond the adaptive limit park on the lock until the limit
                        // grows, a fetch completes, or the read position advances.
                        val range = if (activeWorkers + warmWorkers < activeLimit) {
                            blocks.nextRangeToFetch(activeLimit, endPos, startup = rangePlayback != null &&
                                (StartupLog.now() < warmAfterMs || !rangePlayback.canPrefetch))
                        } else null
                        if (range != null) {
                            work = range
                            activeWorkers++
                            break
                        }
                        try { lock.wait() } catch (_: InterruptedException) { return@execute }
                    }
                }
                fetchAndSettle(work, workerGeneration)
            }
        }
    }

    private fun fetchAndSettle(range: SharedRangeBlockCache.ByteRange, workerGeneration: Long) {
        val (start, end) = range
        val result = try {
            Result.success(fetchBlockWithDegrade(start, end, workerGeneration))
        } catch (error: Exception) {
            Result.failure(error)
        }
        synchronized(lock) {
            if (generation != workerGeneration || closed) return
            activeWorkers--
            result.fold({ blocks.completeBlock(start, end, it) }, { error ->
                blocks.abandonBlock(start, end)
                if (!blocks.isConsumed(start, end) && failure == null) failure = error
            })
            lock.notifyAll()
        }
    }

    private fun warmHead(watchGeneration: Long) {
        if (rangePlayback?.canPrefetch != true || StartupLog.now() < warmAfterMs || failure != null) return
        val url = uri?.toString() ?: return
        while (warmWorkers < 2 && activeWorkers + warmWorkers < activeLimit - 1) {
            val range = blocks.nextHeadWarmRange(warmCursor, activeLimit, endPos) ?: return
            warmCursor = range.end + 1
            warmWorkers++
            SharedRangeBlockCache.warm {
                var pending: Call? = null
                try {
                    if (!isCurrent(watchGeneration) || !rangePlayback.canPrefetch) return@warm
                    SharedRangeBlockCache.get(client, url, headers, range.start, range.end, cacheKey,
                        onProgress = null, onCallRegistered = { call ->
                            synchronized(lock) {
                                if (generation != watchGeneration || closed || !rangePlayback.canPrefetch) call.cancel()
                                else {
                                    pending = call
                                    warmCalls.add(call)
                                }
                            }
                        })
                } catch (_: Exception) {
                    synchronized(lock) { if (generation == watchGeneration) warmCursor = SharedRangeBlockCache.WARM_BYTES }
                } finally {
                    synchronized(lock) {
                        pending?.let { warmCalls.remove(it) }
                        if (generation == watchGeneration) warmWorkers--
                        lock.notifyAll()
                    }
                }
            }
        }
    }

    /**
     * One block fetch with the degrade ladder: normal retries first; on exhaustion the open
     * degrades to a single connection, backs off, and refetches this block once. Success keeps
     * the open degraded (single connection) for its remaining life; failure there is terminal.
     */
    private fun fetchBlockWithDegrade(start: Long, end: Long, workerGeneration: Long): ByteArray {
        try {
            return fetchBlock(start, end, workerGeneration)
        } catch (first: Exception) {
            var degradedStartupGeneration = 0L
            val becameDegraded = synchronized(lock) {
                if (generation != workerGeneration || closed) throw first
                // Already consumed whole from its partial: never degrade the
                // whole open (or refetch) for a block behind the reader.
                if (blocks.isConsumed(start, end)) throw first
                degrade.onRetriesExhausted()
                val degraded = degrade.state == RangeDegradeStateMachine.State.Degraded
                // Captured under the lock with the transition itself, so the degrade
                // evidence below is stamped with the attempt this open belonged to
                // at the moment it degraded (recordDegraded's generation guard is
                // the second line of defence against a superseded open).
                if (degraded) degradedStartupGeneration = startupGeneration
                // The consecutive stalls that triggered this degrade are spent by the
                // transition itself: without a fresh consecutive budget the degraded
                // retry's first stall would re-trigger degradeNow and fail the whole
                // open instead of restarting the block. The per-block restart cap in
                // fetchWithStallRestarts still bounds this phase's request count.
                if (degraded) stallPolicy.beginDegradedPhase()
                lock.notifyAll()
                degraded
            }
            if (!becameDegraded) throw first
            // E4 evidence push: the attempt's trace remembers this open degraded,
            // even though a later seek reopen resets the degrade machine.
            StartupLog.recordDegraded(degradedStartupGeneration)
            try { Thread.sleep(RangeDegradeStateMachine.DEGRADED_BACKOFF_MS) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("interrupted during degraded retry", first)
            }
            return try {
                // The degraded retry gets the same bounded stall restarts (fresh
                // consecutive + per-block budgets for this phase); exhausting them is
                // the terminal failure below.
                val bytes = fetchWithStallRestarts(
                    1, stallPolicy,
                    // Consumed whole from its partial during the backoff/fetch:
                    // stop instead of refetching behind the reader.
                    isActive = { isCurrent(workerGeneration) && !blocks.isConsumed(start, end) },
                    onStallEvent = { StartupLog.recordStall(synchronized(lock) { startupGeneration }) },
                ) {
                    fetchOnce(start, end, workerGeneration)
                }
                synchronized(lock) {
                    // A superseded worker must not mutate the live open's degrade state.
                    if (generation == workerGeneration && !closed) {
                        degrade.onDegradedSuccess(); lock.notifyAll()
                    }
                }
                bytes
            } catch (second: Exception) {
                synchronized(lock) {
                    if (generation == workerGeneration && !closed && !blocks.isConsumed(start, end)) {
                        degrade.onDegradedFailure(); lock.notifyAll()
                    }
                }
                throw second
            }
        }
    }

    /**
     * Normal block fetch: 2 attempts against ordinary failures (batch-C budget, unchanged),
     * plus bounded stall restarts that do not consume that budget (see
     * [fetchWithStallRestarts]). Exhaustion of either budget throws into
     * [fetchBlockWithDegrade]'s degrade ladder.
     */
    private fun fetchBlock(start: Long, end: Long, workerGeneration: Long): ByteArray =
        fetchWithStallRestarts(
            2, stallPolicy,
            // Once the reader consumes the block whole from its partial,
            // readInto releases our interest and this fetch is no longer
            // active: no retry, no stall accounting for delivered bytes.
            isActive = { isCurrent(workerGeneration) && !blocks.isConsumed(start, end) },
            // E4 evidence push: each recorded stall lands on the attempt's trace
            // at once, because a seek reopen resets stallPolicy and would erase
            // a pull-model count. The generation is read under the lock (a
            // preload takeover may have re-attributed this open meanwhile);
            // recordStall's own generation guard drops anything stale.
            onStallEvent = { StartupLog.recordStall(synchronized(lock) { startupGeneration }) },
        ) {
            fetchOnce(start, end, workerGeneration)
        }

    private fun fetchOnce(start: Long, end: Long, workerGeneration: Long): ByteArray {
        val session = FetchSession(StallTracker(System.currentTimeMillis()))
        // Registration and the currency check are atomic under the lock: a worker
        // from a closed/superseded open must neither issue a new upstream request
        // nor overwrite the live generation's session for the same range start
        // (which would strip that session of its watchdog and close-cancellation).
        val openMeter = synchronized(lock) {
            if (generation != workerGeneration || closed) throw IOException("range source closed")
            sessions[start] = session
            meter
        }
        try {
            val startedNs = System.nanoTime()
            val bytes = SharedRangeBlockCache.get(
                client, uri.toString(), headers, start, end, cacheKey,
                onProgress = { cumulative ->
                    session.tracker.onProgress(cumulative, System.currentTimeMillis())
                    // Partial bytes are published before progress fires (see
                    // SharedRangeBlockCache): wake a reader waiting on the read
                    // block so it can re-judge the 64 KiB release threshold at
                    // once instead of on its timed re-check.
                    if (blocks.isReadBlock(start, end)) synchronized(lock) { lock.notifyAll() }
                },
                // E1 streaming metering: every owner-path chunk delta lands in
                // the sustained meter as it arrives (all entry paths funnel
                // through this fetchOnce — detail/search/playback range reads
                // alike), and the session accumulates this block's network
                // bytes for the EMA. Hits and joins never invoke this, so
                // session.networkBytes stays 0 for them by construction.
                onNetworkBytes = { delta ->
                    openMeter.recordNetworkBytes(delta, System.currentTimeMillis())
                    session.networkBytes += delta
                    // Seek-diagnosis push beside the meter, same frequency:
                    // hit/join never invoke this, so dlBytes= accumulates real
                    // downloaded bytes only. Observation only — no download or
                    // gating behaviour reads it back.
                    diagnosisSourceId?.let { StartupLog.recordDownloadedBytes(startupGeneration, it, delta) }
                },
                onCallRegistered = { call ->
                    synchronized(lock) {
                        session.call = call
                        // Cancel on registration when the watchdog already judged this
                        // session stalled, or when close()/a newer open superseded it
                        // before its Call existed for close() to collect.
                        if (session.stalled) {
                            // A stall judgement condemns the connection itself:
                            // terminal-cancel the shared fetch (a joiner may not
                            // have handed us its interest yet; onInterest below
                            // re-checks). Superseded/closed only releases our
                            // own interest via the guarded call.
                            session.interest?.cancelFetch() ?: call.cancel()
                        } else if (generation != workerGeneration || closed) call.cancel()
                    }
                },
                onInterest = { interest ->
                    session.interest = interest
                    if (session.stalled) interest.cancelFetch()
                    // Publish the partial handle into the ordered buffer so
                    // read() can stream-deliver landed bytes of the target
                    // block before the whole block completes. A retry of the
                    // same range re-registers its fresh partial here, replacing
                    // the failed attempt's entry; delivery resumes from the
                    // already-delivered read offset into the new partial
                    // (byte-identical range), never rewinding.
                    synchronized(lock) {
                        if (generation == workerGeneration && !closed) {
                            blocks.registerPartial(start, end, interest.partial, interest)
                            lock.notifyAll()
                        }
                    }
                },
            )
            val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L
            synchronized(lock) {
                // Only the live open may feed the adaptive controller or publish
                // throughput: a late completion from a superseded open would
                // otherwise pollute the new open's adaptive EMA and stamp the old attempt's
                // sustained rate/bitrate onto the live attempt's startup gate.
                if (generation == workerGeneration && !closed) {
                    // E1 calibre split: the adaptive EMA is fed this block's
                    // *network* bytes (not bytes.size), and only when the block
                    // actually pulled network bytes — a hit/join block
                    // (networkBytes == 0) feeds no EMA sample at all, since its
                    // size/elapsed would fabricate a per-connection rate. The
                    // EMA drives connection-count adaptation only; the probe,
                    // gate evidence and dlKbps read the sustained meter below.
                    if (rangePlayback == null && session.networkBytes > 0L) {
                        val before = adaptive.limit
                        adaptive.onBlockComplete(session.networkBytes, elapsedMs, StartupLog.now())
                        if (adaptive.limit != before) lock.notifyAll()
                    }
                    // D3/D4: publish the sustained throughput right after the adaptive
                    // update. The generation is the one captured at open(), and
                    // reporting stops once that attempt is no longer the live one —
                    // unless this open was taken over by the live attempt (preload
                    // handoff), in which case publishTakeoverEvidenceLocked first
                    // re-attributes the open (and with it the meter accumulated
                    // during preload) to the new attempt so its start gate sees
                    // the evidence instead of the seeded 0.
                    val takeoverPublished = publishTakeoverEvidenceLocked()
                    if (!takeoverPublished && startupGeneration == StartupLog.generation()) {
                        ThroughputReporting.report(meter, System.currentTimeMillis(), startupGeneration, bitrateBps)
                    }
                    // Connection-count evidence push beside the throughput report:
                    // activeWorkers is the count actually fetching blocks right now
                    // (this completing worker included; sessions.size would also count
                    // degraded-retry/joined attempts), and adaptive.limit rides along
                    // as the rebuffer line's lim= snapshot beside conn=. recordConn's
                    // generation guard drops a superseded attempt's push.
                    StartupLog.recordConn(startupGeneration, activeWorkers, adaptive.limit)
                }
            }
            return bytes
        } catch (e: Exception) {
            // A watchdog-cancelled read surfaces as a generic IOException ("Canceled");
            // the stalled flag is what distinguishes it from an ordinary failure.
            if (session.stalled) throw StallException("range fetch stalled for $start-$end")
            throw e
        } finally {
            synchronized(lock) { if (sessions[start] === session) sessions.remove(start) }
        }
    }

    // ── preload takeover evidence ─────────────────────────────────────────────────────────
    // A source the preload manager opened under the previous attempt keeps loading
    // for the new attempt after the handoff: no fresh open() recaptures the
    // generation, so without re-attribution every block completion is suppressed
    // by the captured-generation guard, the probe keeps the seeded 0, and the D3
    // gate reads "unknown throughput" and starts at the 500 ms delegate gate
    // instead of accumulating toward 3 s on a weak link. The helpers below adopt
    // the live generation for a still-open source and publish the sustained
    // meter evidence it accumulated during preload. Adoption is triggered from every activity that
    // can observe the generation change (block completion, read entry and its
    // timed wait, the watchdog scan); the synchronous gate read is covered by
    // PlaybackThroughputProbe's takeover fallback through OpenRangeSources, so
    // the gate sees the evidence even before the first trigger lands.

    /**
     * Re-attributes this open to the live attempt when it was taken over; returns
     * true when this call published the takeover aggregate. Callers hold [lock].
     * Publishing waits for the new attempt's probe seed (generation + bitrate):
     * before the seed the adoption is local only, so a not-yet-invalidated preload
     * of another episode can never write the new attempt's probe, and after the
     * seed [TakeoverAdoption]'s bitrate guard keeps such a source out.
     */
    private fun publishTakeoverEvidenceLocked(): Boolean {
        val current = StartupLog.generation()
        if (TakeoverAdoption.shouldAdopt(startupGeneration, current, PlaybackThroughputProbe.generation, PlaybackThroughputProbe.bitrateBps, bitrateBps)) {
            startupGeneration = current
        }
        // E1: the precondition is metered network bytes in the window, not a
        // seeded EMA — the published evidence is the sustained snapshot.
        val nowMs = System.currentTimeMillis()
        if (closed || startupGeneration != current || meter.snapshot(nowMs).windowBytes <= 0L) return false
        if (PlaybackThroughputProbe.generation != current) return false
        if (PlaybackThroughputProbe.publishedAggregateBps > 0L) return false
        return ThroughputReporting.report(meter, nowMs, current, bitrateBps) != null
    }

    override fun takeoverAggregateBps(probeGeneration: Long, probeBitrateBps: Long): Long? = synchronized(lock) {
        if (closed) return null
        TakeoverAdoption.takeoverAggregateBps(
            capturedGeneration = startupGeneration,
            probeGeneration = probeGeneration,
            probeBitrateBps = probeBitrateBps,
            sourceBitrateBps = bitrateBps,
            snapshot = meter.snapshot(System.currentTimeMillis()),
        )
    }

    override fun sustainedEvidence(probeGeneration: Long, probeBitrateBps: Long): SustainedSnapshot? = synchronized(lock) {
        if (!isMeterSourceForLocked(probeGeneration, probeBitrateBps)) return null
        meter.snapshot(System.currentTimeMillis()).takeIf { it.windowBytes > 0L }
    }

    override fun isMeterSourceFor(probeGeneration: Long, probeBitrateBps: Long): Boolean = synchronized(lock) {
        isMeterSourceForLocked(probeGeneration, probeBitrateBps)
    }

    /**
     * This source meters for the seeded attempt when it is open, carries the
     * attempt's stream bitrate, and was captured either by that attempt itself
     * (startupGeneration == probeGeneration) or by an earlier one it took over
     * (captured < probeGeneration, the [TakeoverAdoption] qualification). A
     * later capture cannot belong to an earlier probe. Callers hold [lock].
     */
    private fun isMeterSourceForLocked(probeGeneration: Long, probeBitrateBps: Long): Boolean =
        !closed && probeGeneration != 0L && bitrateBps == probeBitrateBps && startupGeneration <= probeGeneration

    // ── D1 stall watchdog ───────────────────────────────────────────────────────────────
    // Thin wrapper only: scan the session table every 250 ms and cancel the Calls whose
    // StallTracker judges them stalled. All judgement logic lives in StallTracker (pure,
    // unit-tested); this thread's real socket behaviour is device-verified.

    private fun startWatchdog(watchGeneration: Long) {
        watchdogThread?.interrupt()
        watchdogThread = Thread({
            while (isCurrent(watchGeneration)) {
                try { Thread.sleep(WATCHDOG_SCAN_MS) } catch (_: InterruptedException) { break }
                if (!isCurrent(watchGeneration)) break
                scanSessionsForStalls(watchGeneration)
            }
        }, "parallel-range-watchdog").apply { isDaemon = true; start() }
    }

    private fun scanSessionsForStalls(watchGeneration: Long) {
        // The scan must never kill the watchdog thread (or, via an uncaught
        // exception on a daemon thread, surface as a process-level failure): a
        // throwing scan is recorded and the loop ticks on, so stall detection
        // degrades to "retry next period" instead of silently stopping for the
        // rest of the open. InterruptedException keeps its meaning: the flag is
        // restored so the loop's next sleep breaks out exactly as close()'s
        // interrupt intends.
        try {
            // The watchdog ticks even while every worker and the reader are blocked on
            // a slow link, so it is the takeover-adoption trigger of last resort:
            // within one scan period of the handoff the preload-era meter evidence is published
            // under the new attempt (and dlKbps recorded) instead of waiting for the
            // next block to land.
            synchronized(lock) {
                if (generation != watchGeneration) return
                publishTakeoverEvidenceLocked()
                if (!closed) {
                    if (warmCalls.isNotEmpty() && (degrade.activeLimitOverride != null || rangePlayback?.canPrefetch != true || blocks.urgent)) {
                        warmCalls.forEach { it.cancel() }
                    }
                    if (degrade.activeLimitOverride == null) {
                        val before = adaptive.limit
                        if (rangePlayback == null) adaptive.onWatchdogTick(StartupLog.now())
                        else adaptive.onDemandWindow(StartupLog.now(), meter.networkBytes, rangePlayback.bufferedMs,
                            activeWorkers >= activeLimit && !blocks.exhausted(endPos), blocks.deliveredBytes)
                        if (adaptive.limit > before) {
                            ensureWorkers(watchGeneration)
                            lock.notifyAll()
                        }
                        warmHead(watchGeneration)
                    }
                    // Connection-count evidence push on every 250 ms scan, beside
                    // the takeover publish point: the watchdog ticks even while no
                    // block completes, so conn/rebufferConn track the workers
                    // actually fetching (activeWorkers, not sessions.size) through
                    // a stall, with adaptive.limit as the lim= snapshot beside it.
                    StartupLog.recordConn(startupGeneration, activeWorkers, adaptive.limit)
                }
            }
            val nowMs = System.currentTimeMillis()
            val stalled = synchronized(lock) {
                if (generation != watchGeneration) return
                sessions.values.filter { it.tracker.isStalled(nowMs) }
            }
            // Mark before cancelling (outside the lock): the fetch thread reads the flag to
            // report a StallException instead of the cancellation's generic IOException.
            stalled.forEach { session ->
                session.stalled = true
                // Stall = terminal judgement on the connection: cancel the
                // shared fetch itself, not just our interest, or the retry
                // would rejoin the same stalled flight through a remaining
                // joiner. (Close/seek below only release our interest.)
                session.interest?.cancelFetch() ?: session.call?.cancel()
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: Exception) {
            // runCatching: android.util.Log is a stub in JVM unit tests; on device it logs as usual.
            runCatching { android.util.Log.w("IDJ", "range watchdog scan failed; continuing", e) }
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val readGeneration = generation
        delegate?.let { fallback ->
            if (!isCurrent(readGeneration)) return C.RESULT_END_OF_INPUT
            val taken = try {
                fallback.read(buffer, offset, length)
            } catch (error: IOException) {
                if (generation != readGeneration) return C.RESULT_END_OF_INPUT
                throw error
            }
            if (generation != readGeneration) return C.RESULT_END_OF_INPUT
            // Seek-diagnosis push, delegate branch included: first delivery
            // inside a spell stamps firstBlockMs (StartupLog pre-checks
            // lock-free, so the hot read path stays off its lock).
            if (taken > 0) diagnosisSourceId?.let { StartupLog.recordFirstBlockDelivered(startupGeneration, it) }
            return taken
        }
        val readSpec: DataSpec
        val taken: Int = synchronized(lock) {
            if (generation != readGeneration) return C.RESULT_END_OF_INPUT
            readSpec = spec ?: return C.RESULT_END_OF_INPUT
            // Read activity is a takeover-adoption trigger: the loader thread reads
            // continuously across the preload handoff, so the first read (or timed
            // re-check while blocked waiting for a block on a weak link) after the
            // generation change publishes the preload-era evidence.
            publishTakeoverEvidenceLocked()
            // Streamed release: wait only until the read block can deliver —
            // a complete block, or a partial whose published bytes past the
            // read offset reach 64 KiB (or the requested length / block end /
            // EOF, whichever is smaller) — not until the whole block lands.
            while (!blocks.canRead(length, endPos) && failure == null && !closed) {
                if (blocks.readPosition > endPos) return C.RESULT_END_OF_INPUT
                try { lock.wait(TAKEOVER_RECHECK_MS) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); throw IOException("interrupted") }
                if (generation != readGeneration) return C.RESULT_END_OF_INPUT
                publishTakeoverEvidenceLocked()
            }
            // 已缓冲的块优先于后续块的失败：先把手头这块喂完，缺块时才抛错。
            val n = blocks.readInto(buffer, offset, length)
            if (n < 0) {
                failure?.let { throw IOException(it) }
                return C.RESULT_END_OF_INPUT
            }
            if (blocks.freedBlockOnLastRead) lock.notifyAll()
            n
        }
        // Seek-diagnosis push: bytes are being delivered to the extractor;
        // only the first such delivery inside a spell stamps firstBlockMs
        // (lock-free pre-check inside StartupLog). NOTE the calibre change:
        // with partial release this is now first-BYTE delivery (the first
        // >=64 KiB slice of the target block, or a smaller complete/EOF/index
        // slice), not whole-block arrival — field name and spell accounting
        // are unchanged, the stamp simply lands earlier.
        if (taken > 0) diagnosisSourceId?.let { StartupLog.recordFirstBlockDelivered(startupGeneration, it) }
        // 监听器回调放到锁外，避免与上层（如 CacheDataSource）的锁顺序交叉。
        listener?.onBytesTransferred(this, readSpec, false, taken)
        return taken
    }

    override fun getUri(): Uri? = delegate?.uri ?: uri

    override fun getResponseHeaders(): Map<String, List<String>> = delegate?.responseHeaders ?: rangeHeaders

    private fun isCurrent(workerGeneration: Long): Boolean = synchronized(lock) {
        generation == workerGeneration && !closed
    }

    override fun close() = closeInternal(terminal = false)

    /**
     * Terminal close for single-use sources:
     * like [close], plus [open] can never revive this instance afterwards.
     * A shutdown racing another thread's open cannot
     * resurrect a superseded seek's source at full ceiling — the open either
     * already happened (and this close truly closes it) or throws.
     */
    internal fun closeTerminally() = closeInternal(terminal = true)

    private fun closeInternal(terminal: Boolean) {
        val inFlightCalls: List<Call>
        val closingWatchdog: Thread?
        val closingExecutor: ExecutorService?
        val closingDelegate: DataSource?
        val closingSpec: DataSpec?
        synchronized(lock) {
            if (terminal) terminallyClosed = true
            generation++
            closed = true
            OpenRangeSources.unregister(this)
            closingWatchdog = watchdogThread
            watchdogThread = null
            closingExecutor = executor
            executor = null
            closingDelegate = delegate
            delegate = null
            closingSpec = spec
            spec = null
            blocks.reset(0L)
            activeWorkers = 0
            // D1 close linkage: every in-flight fetch's Call is cancelled below — a
            // blocked socket read ignores thread interrupts, so Call.cancel is the
            // only abort that lands; partial blocks are discarded whole.
            inFlightCalls = sessions.values.mapNotNull { it.call } + warmCalls
            warmCalls.clear()
            sessions.clear()
            lock.notifyAll()
        }
        inFlightCalls.forEach { it.cancel() }
        closingWatchdog?.interrupt()
        closingExecutor?.shutdownNow()
        closingDelegate?.close()
        closingSpec?.let { listener?.onTransferEnd(this, it, false) }
    }

    internal companion object {
        // Memory account: buffered + in-flight blocks together never exceed
        // MAX_BUFFERED_BYTES (48 MiB, enforced in OrderedBlockBuffer.nextRangeToFetch),
        // and SharedRangeBlockCache keeps another 16 MiB LRU process-wide sharing the
        // same ByteArray references — worst-case distinct bytes about 64 MiB for one
        // instance (48 + 16) and 112 MiB for two live instances (2 x 48 + 16), on top
        // of ExoPlayer's own load-control target (64/128/192 MiB, duration-capped;
        // largeHeap is on, and a same-episode preload + playback share references, so
        // the real figure sits below the worst case). The 48 MiB gate is sized so a
        // declared 48 at 1 MiB blocks can be fully in flight (48 x 1 MiB) and a
        // declared 96 at 512 KiB blocks likewise (96 x 512 KiB = 48 MiB), while a
        // declared 96 at 1 MiB blocks is still held to roughly 48 in flight by this
        // gate, not by the connection ceiling; it is deliberately not widened to
        // 64/96 MiB. At 48 connections the in-flight share is 48 x 64 KiB = 3 MiB in
        // the startup segment, 48 x 128 KiB = 6 MiB in the medium segment and
        // 48 x 1 MiB = 48 MiB steady-state; a declared 4 MiB block size is throttled
        // to roughly 12 concurrent blocks by the gate. Per-stream 16 KiB read buffers
        // add at most 96 x 16 KiB = 1.5 MiB. Threads: [adaptiveCeiling] workers + 1
        // watchdog per open (declared 48 across two live instances = 96 workers + 2
        // watchdogs, undeclared = 8 + 1 per instance, only a declared 96 = 96 + 1),
        // and the watchdog scans at most 96 sessions per 250 ms tick (384 O(1) checks
        // per second per instance) — negligible.
        const val MAX_BUFFERED_BYTES = 48L * 1024 * 1024
        /** Worker pool size, bound to the connection ceiling as the single source of truth. */
        const val MAX_WORKERS = AdaptiveConnections.MAX_CONNECTIONS
        /** Watchdog scan period: a quarter of StallTracker's 2.5 s no-progress window. */
        const val WATCHDOG_SCAN_MS = 250L
        /** Read-wait re-check period for preload-takeover adoption while blocked on a slow link. */
        const val TAKEOVER_RECHECK_MS = 50L

        /**
         * Prefetch lookahead: two blocks per active connection, floored at 4 MiB (startup
         * latency on small grids) and capped at [MAX_BUFFERED_BYTES] (48 MiB, the single
         * source of truth shared with the memory gate, so a full 48-connection steady
         * state of 1 MiB blocks stays inside the gate; 24 x 1 MiB x 2 reaches the cap
         * by formula, 48/96 connections are held at it).
         * Pure so unit tests can pin the scaling without sockets.
         */
        fun prefetchWindowBytes(activeConns: Int, blockBytes: Int): Long =
            max(4L * 1024 * 1024, activeConns.toLong() * blockBytes.toLong() * 2L)
                .coerceAtMost(MAX_BUFFERED_BYTES)
    }
}

/**
 * Default-enable policy (C1): progressive non-live streams get parallel Range fetching even
 * when the plugin declared nothing. Declared counts above 1 are honoured up to 96
 * (declared 48→48, 96→96, 32→32, Quark's 16→16); undeclared means 4 connections /
 * 512 KiB blocks,
 * with the historic adaptive ceiling of 8 carried separately (see
 * [AdaptiveConnections.ceilingFor] on the raw declaration). Known small files
 * (<= 4 MiB) stay single-connection — parallelism cannot pay for its probe there. HLS, DASH,
 * SmoothStreaming and RTSP keep their declared values untouched.
 */
internal object ParallelRangePolicy {
    const val DEFAULT_CONNECTIONS = 4
    const val DEFAULT_BLOCK_BYTES = 512 * 1024
    const val SMALL_FILE_BYTES = 4L * 1024 * 1024

    /** Effective (connections, blockBytes); connections <= 1 means single-connection playback. */
    fun effective(kind: MediaKind?, live: Boolean, declaredConnections: Int, declaredBlockBytes: Int, sizeBytes: Long): Pair<Int, Int> {
        if (kind != MediaKind.Progressive || live) return declaredConnections to declaredBlockBytes
        if (declaredConnections == 1) return 1 to declaredBlockBytes
        if (sizeBytes in 1..SMALL_FILE_BYTES) return 0 to declaredBlockBytes
        val connections = if (declaredConnections > 1) min(declaredConnections, AdaptiveConnections.MAX_CONNECTIONS) else DEFAULT_CONNECTIONS
        val blockBytes = if (declaredBlockBytes > 0) declaredBlockBytes else DEFAULT_BLOCK_BYTES
        return connections to blockBytes
    }
}
