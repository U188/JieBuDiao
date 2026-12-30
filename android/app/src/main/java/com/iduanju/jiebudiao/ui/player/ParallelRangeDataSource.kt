package com.iduanju.jiebudiao.ui.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import okhttp3.Call
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.TreeMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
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
    private var delegate: DataSource? = null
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
    @Volatile private var watchdogThread: Thread? = null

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
    private var executor = Executors.newFixedThreadPool(MAX_WORKERS) { r ->
        Thread(r, "parallel-range").apply { isDaemon = true }
    }
    private var endPos = -1L
    private var total = -1L
    private var failure: Throwable? = null
    @Volatile private var closed = false
    /**
     * Set only by [closeTerminally] for single-use sources:
     * unlike a normal [close] — after which ExoPlayer may reopen this same
     * instance on seek — a terminally closed source can never be revived by
     * a racing [open]. Guarded by [lock] on write, volatile for lock-free checks.
     */
    @Volatile private var terminallyClosed = false
    /** Distinguishes late network completions from a subsequent open() on this same instance. */
    private var generation = 0L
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
        spec = dataSpec
        uri = dataSpec.uri
        rangeHeaders = emptyMap()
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
        if (executor.isShutdown) {
            executor = Executors.newFixedThreadPool(MAX_WORKERS) { r ->
                Thread(r, "parallel-range").apply { isDaemon = true }
            }
        }
        val probedTotal = knownLength?.takeIf { it > 0L }
            ?: (if (lengthProbeAttempted) null else probeTotal())
            ?: return openDelegate(dataSpec)
        val start = dataSpec.position
        val end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) probedTotal - 1
            else min(probedTotal - 1, dataSpec.position + dataSpec.length - 1)
        if (start > end) throw IOException("Range not satisfiable: $start-$end/$probedTotal")
        if (rangePlayback != null) {
            rangeHeaders = SharedRangeBlockCache.responseHeaders(dataSpec.uri.toString(), headers, cacheKey) + mapOf(
                "Content-Length" to listOf((end - start + 1).toString()),
                "Content-Range" to listOf("bytes $start-$end/$probedTotal"),
            )
        }
        synchronized(lock) {
            if (generation != openGeneration || closed) throw IOException("Range source closed during open")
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
        listener?.onTransferStart(this, dataSpec, false)
        // Registered only on the parallel path: the delegate fallback has no range
        // evidence to offer a takeover. Unregistered in close().
        OpenRangeSources.register(this)
        synchronized(lock) {
            if (generation == openGeneration && !closed) ensureWorkers(openGeneration)
        }
        startWatchdog(openGeneration)
        return end - start + 1
    }

    private fun openDelegate(dataSpec: DataSpec): Long {
        // A terminal close landing during the length probe must not revive
        // this source through the delegate fallback either.
        if (terminallyClosed) throw IOException("Range source terminally closed")
        val d = fallbackFactory.createDataSource()
        listener?.let { d.addTransferListener(it) }
        delegate = d
        val opened = d.open(dataSpec)
        if (terminallyClosed) {
            runCatching { d.close() }
            throw IOException("Range source terminally closed")
        }
        return opened
    }

    private fun probeTotal(): Long? {
        val url = uri?.toString() ?: return null
        return SharedRangeBlockCache.probeLength(client, url, headers, cacheKey, declaredRange = rangePlayback != null)
    }

    private fun ensureWorkers(workerGeneration: Long) {
        val target = if (rangePlayback == null) adaptiveCeiling else activeLimit
        while (workerCount < target) {
            workerCount++
            spawnWorker(workerGeneration)
        }
    }

    private fun spawnWorker(workerGeneration: Long) {
        // A close landing between open()'s currency check and here shuts the
        // pool down; submitting then must not throw RejectedExecutionException
        // out of open() — the closed generation needs no workers.
        runCatching { executor.execute {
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
        } }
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
        delegate?.let {
            val taken = it.read(buffer, offset, length)
            // Seek-diagnosis push, delegate branch included: first delivery
            // inside a spell stamps firstBlockMs (StartupLog pre-checks
            // lock-free, so the hot read path stays off its lock).
            if (taken > 0) diagnosisSourceId?.let { StartupLog.recordFirstBlockDelivered(startupGeneration, it) }
            return taken
        }
        if (length == 0) return 0
        val sp = spec ?: return C.RESULT_END_OF_INPUT
        val taken: Int = synchronized(lock) {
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
        listener?.onBytesTransferred(this, sp, false, taken)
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
        // A closed source is a superseded attempt's loader, never a takeover
        // candidate: drop it from the evidence registry before anything else.
        OpenRangeSources.unregister(this)
        var inFlightCalls: List<Call> = emptyList()
        synchronized(lock) {
            if (terminal) terminallyClosed = true
            generation++
            closed = true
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
        watchdogThread?.interrupt()
        watchdogThread = null
        executor.shutdownNow()
        delegate?.close()
        delegate = null
        spec?.let { listener?.onTransferEnd(this, it, false) }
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
 * Ordered block scheduling + reassembly, extracted from [ParallelRangeDataSource] as pure
 * logic (no I/O, no threads) so scheduling order and out-of-order completion can be unit
 * tested without sockets. All methods are called under the data source's lock.
 *
 * Target-first urgent state + streamed partial release:
 * - After [reset] (open/seek, bounded index opens included) and whenever the read
 *   position advances into a block that is not yet available, the buffer is
 *   [urgent]: total in-flight blocks are capped at min([URGENT_MAX_IN_FLIGHT],
 *   activeLimit) — the target block plus at most two ahead (only the target at
 *   limit 1) — so speculative prefetch cannot crowd out the block the reader is
 *   actually waiting on. The first delivery from the urgent block lifts the cap
 *   and the normal prefetch window resumes; priority thus follows the read
 *   position. A bounded index read lifts the cap on its first delivery too, so
 *   the next index read is never held behind this block.
 * - A fetch's [SharedRangeBlockCache.PartialBlock] is registered via
 *   [registerPartial] as soon as its interest exists. [canRead]/[readInto]
 *   release landed bytes once the published span past the read offset reaches
 *   [PARTIAL_RELEASE_BYTES] (64 KiB), or sooner when the requested length, the
 *   block end, or EOF is smaller. Partial bytes are accounted under the block's
 *   in-flight reservation only — never also as buffered — so [completeBlock]
 *   replacing a partial entry cannot double-count.
 * - If a fetch fails after partial delivery, the worker retries the same range
 *   inside its existing attempt/degrade budget and re-registers the fresh
 *   partial; delivery resumes from the already-delivered offset into the new
 *   (byte-identical) partial. Only budget exhaustion reaches [abandonBlock],
 *   which drops the partial so the terminal failure surfaces instead of stale
 *   bytes. A partial the reader consumes whole (the 64 KiB startup block is
 *   exactly one release slice, so this is the common case, not an edge) settles
 *   its in-flight reservation and releases its interest at read-through: the
 *   worker's later [completeBlock]/[abandonBlock] for that range is then a
 *   no-op and must never re-buffer already-consumed bytes — phantom
 *   [bufferedBytes] behind the read position would accumulate until the
 *   48 MiB gate refused even the read-position block and playback waited
 *   forever with no failure to surface. [reset] releases every registered interest immediately: the last
 *   interest out cancels the underlying fetch, a shared fetch with other
 *   interests (a new open that joined the same block) keeps running — expired
 *   prefetch from a superseded generation therefore cannot pile up across
 *   continuous seeks.
 */
internal class OrderedBlockBuffer(private val blockBytes: Int, private val exactStart: Boolean = false) {
    private class PartialEntry(
        val partial: SharedRangeBlockCache.PartialBlock,
        val interest: SharedRangeBlockCache.FetchInterest?,
    )

    private val buffer = TreeMap<Long, ByteArray>()
    private val partials = TreeMap<Long, PartialEntry>()
    private val blockEnds = HashMap<Long, Long>()
    /**
     * Outstanding in-flight reservations by range start (bytes reserved in
     * [nextRangeToFetch]). Exactly one settle — [completeBlock],
     * [abandonBlock], or a partial read-through in [readInto] — removes the
     * entry and releases [inFlightBytes]/[inFlightBlocks]; a second settle
     * for the same range (the worker completing a block the reader already
     * consumed whole) finds nothing and cannot steal another block's slot.
     */
    private val outstanding = HashMap<Long, Long>()
    /** Complete-block bytes held; partial bytes live under [inFlightBytes] only. */
    var bufferedBytes = 0L
        private set
    var inFlightBytes = 0L
        private set
    var inFlightBlocks = 0
        private set
    private val nextBlock = AtomicLong(0)
    private var endPosHint = Long.MAX_VALUE

    // Volatile: progress callbacks probe isReadBlock without the data-source lock.
    @Volatile var readPosition = 0L
        private set
    /** True when the last [readInto] freed capacity or lifted the urgent cap; wake workers. */
    var freedBlockOnLastRead = false
        private set
    /** Target block not yet first-delivered: in-flight capped (see class doc). */
    var urgent = true
        private set
    private var urgentBlockStart = 0L
    private var openStart = 0L
    val deliveredBytes: Long get() = readPosition - openStart

    fun reset(start: Long, endPos: Long = Long.MAX_VALUE) {
        // Expired prefetch: releasing our interest is immediate — the shared
        // fetch is cancelled only when this was its last interest.
        partials.values.forEach { it.interest?.release() }
        buffer.clear()
        partials.clear()
        blockEnds.clear()
        outstanding.clear()
        bufferedBytes = 0L
        inFlightBytes = 0L
        inFlightBlocks = 0
        readPosition = start
        endPosHint = endPos
        freedBlockOnLastRead = false
        urgent = true
        openStart = start
        urgentBlockStart = if (exactStart) start else SharedRangeBlockCache.rangeAt(start, blockBytes, Long.MAX_VALUE)?.start ?: start
        nextBlock.set(urgentBlockStart)
    }

    fun exhausted(endPos: Long): Boolean = nextBlock.get() > endPos

    fun nextHeadWarmRange(cursor: Long, activeConns: Int, endPos: Long): SharedRangeBlockCache.ByteRange? {
        if (openStart != 0L || urgent || inFlightBlocks + buffer.size < activeConns) return null
        val start = max(cursor, nextBlock.get())
        if (start > endPos || start >= SharedRangeBlockCache.WARM_BYTES) return null
        return SharedRangeBlockCache.demandRange(start, openStart, blockBytes, endPos)
            .takeIf { it.end < SharedRangeBlockCache.WARM_BYTES }
    }

    fun isReadBlock(start: Long, end: Long): Boolean = readPosition in start..end

    /** True once the reader has consumed the whole [start]..[end] range. */
    fun isConsumed(start: Long, end: Long): Boolean = end < readPosition

    /** Releases the in-flight reservation for [start] exactly once (see [outstanding]). */
    private fun settleReservation(start: Long) {
        val reserved = outstanding.remove(start) ?: return
        inFlightBytes = max(0L, inFlightBytes - reserved)
        if (inFlightBlocks > 0) inFlightBlocks--
    }

    /**
     * The next range a worker may fetch, or null when the urgent cap / prefetch
     * window / buffer cap says wait. Marks the range in-flight; ranges are
     * handed out in ascending grid order, so the urgent target (at the read
     * position) is always handed out before any speculative block behind it.
     */
    fun nextRangeToFetch(activeConns: Int, endPos: Long, startup: Boolean = false): SharedRangeBlockCache.ByteRange? {
        if (activeConns <= 0) return null
        endPosHint = endPos
        // Urgent: target + at most two ahead, never above the active limit
        // (limit 1 = target only). Counted in blocks, not workers, so a
        // completed-but-unread block does not reopen speculative slots early.
        val candidate = nextBlock.get()
        if (candidate > endPos) return null
        if (exactStart) {
            val inHead = readPosition < SharedRangeBlockCache.WARM_BYTES
            if ((inHead || startup || urgent) && inFlightBlocks + buffer.size >= activeConns) return null
        } else if (urgent && inFlightBlocks >= min(URGENT_MAX_IN_FLIGHT, activeConns)) return null
        // Small startup ranges reduce first-byte latency; grow ranges as playback advances.
        val segment = if (exactStart) SharedRangeBlockCache.demandRange(candidate, openStart, blockBytes, endPos)
            else SharedRangeBlockCache.rangeAt(candidate, blockBytes, endPos) ?: return null
        val bytesNeeded = segment.end - segment.start + 1
        val prefetchEnd = min(endPos + 1, readPosition + ParallelRangeDataSource.prefetchWindowBytes(activeConns, blockBytes))
        // Always permit the block containing the current read position. For
        // speculative blocks, keep the complete block inside the byte window.
        val containsReadPosition = candidate <= readPosition && segment.end >= readPosition
        val withinLookahead = containsReadPosition || segment.end < prefetchEnd
        if (!withinLookahead || bufferedBytes + inFlightBytes + bytesNeeded > ParallelRangeDataSource.MAX_BUFFERED_BYTES) return null
        nextBlock.set(segment.end + 1)
        outstanding[segment.start] = bytesNeeded
        inFlightBytes += bytesNeeded
        inFlightBlocks++
        return segment
    }

    /**
     * Registers (or, on a same-range retry, replaces) the partial handle for an
     * in-flight block. No byte accounting moves: the block's full reservation
     * already sits in [inFlightBytes] from [nextRangeToFetch].
     */
    fun registerPartial(
        start: Long,
        end: Long,
        partial: SharedRangeBlockCache.PartialBlock,
        interest: SharedRangeBlockCache.FetchInterest? = null,
    ) {
        // Already consumed whole via an earlier attempt's partial, or already
        // buffered complete: this (re)fetch can deliver nothing the reader
        // still needs, so release its interest at once instead of letting it
        // keep occupying bandwidth and an in-flight slot behind the reader.
        if (isConsumed(start, end) || buffer.containsKey(start)) {
            interest?.release()
            return
        }
        val replaced = partials.put(start, PartialEntry(partial, interest))
        // A same-range retry replaces the failed attempt's entry; its interest
        // is already released by the failed get(), releasing again is a no-op.
        if (replaced?.interest !== interest) replaced?.interest?.release()
        blockEnds[start] = end + 1
    }

    fun completeBlock(start: Long, end: Long, bytes: ByteArray) {
        // Replacing a partial entry: its bytes were never in bufferedBytes, so
        // only the in-flight reservation is released and the complete block is
        // counted exactly once.
        partials.remove(start)?.interest?.release()
        settleReservation(start)
        if (isConsumed(start, end)) {
            // The reader already consumed this block whole from its partial
            // (readInto settled the reservation and released the interest);
            // buffering the worker's copy now would strand phantom
            // bufferedBytes behind the read position forever. Drop it.
            buffer.remove(start)?.let { bufferedBytes -= it.size }
            blockEnds.remove(start)
            return
        }
        buffer.remove(start)?.let { bufferedBytes -= it.size }
        bufferedBytes += bytes.size
        buffer[start] = bytes
        blockEnds[start] = end + 1
    }

    /** Terminal failure: release the reservation and drop any partial so no stale bytes deliver. */
    fun abandonBlock(start: Long, end: Long) {
        partials.remove(start)?.interest?.release()
        settleReservation(start)
        if (isConsumed(start, end)) blockEnds.remove(start)
    }

    /** Bytes deliverable at the read position right now (0 when the block is missing). */
    private fun availableAtRead(): Int {
        buffer.floorEntry(readPosition)?.takeIf { readPosition < (blockEnds[it.key] ?: Long.MIN_VALUE) }?.let {
            return (it.value.size - (readPosition - it.key)).toInt().coerceAtLeast(0)
        }
        val entry = partials.floorEntry(readPosition)
            ?.takeIf { readPosition < (blockEnds[it.key] ?: Long.MIN_VALUE) } ?: return 0
        val offset = (readPosition - entry.key).toInt()
        return (entry.value.partial.publishedBytes - offset).coerceAtLeast(0)
    }

    /**
     * True when [readInto] can deliver: a complete block with bytes left, or a
     * partial whose published span past the read offset reaches 64 KiB — or the
     * requested [length], the block remainder, or the EOF remainder when any of
     * those is smaller (small index reads and tail blocks never wait for bytes
     * that cannot exist).
     */
    fun canRead(length: Int, endPos: Long): Boolean {
        if (length <= 0 || readPosition > endPos) return false
        val available = availableAtRead()
        if (available <= 0) return false
        if (buffer.floorEntry(readPosition)?.takeIf { readPosition < (blockEnds[it.key] ?: Long.MIN_VALUE) } != null) return true
        val blockEnd = blockEnds[partials.floorKey(readPosition) ?: return false] ?: return false
        val threshold = minOf(
            PARTIAL_RELEASE_BYTES.toLong(),
            length.toLong(),
            blockEnd - readPosition,
            endPos - readPosition + 1,
        )
        return available.toLong() >= threshold
    }

    fun hasBlockAtReadPosition(): Boolean = canRead(PARTIAL_RELEASE_BYTES, endPosHint)

    /** Copies the next ordered bytes into [out]; -1 when nothing is releasable yet. */
    fun readInto(out: ByteArray, offset: Int, length: Int): Int {
        freedBlockOnLastRead = false
        if (!canRead(length, endPosHint)) return -1
        val complete = buffer.floorEntry(readPosition)
            ?.takeIf { readPosition < (blockEnds[it.key] ?: Long.MIN_VALUE) }
        val chunkStart: Long
        val take: Int
        if (complete != null) {
            chunkStart = complete.key
            val chunkOffset = (readPosition - chunkStart).toInt()
            take = min(length, complete.value.size - chunkOffset)
            System.arraycopy(complete.value, chunkOffset, out, offset, take)
        } else {
            val entry = partials.floorEntry(readPosition) ?: return -1
            chunkStart = entry.key
            val chunkOffset = (readPosition - chunkStart).toInt()
            take = entry.value.partial.copyPublishedTo(out, offset, chunkOffset, length)
            if (take <= 0) return -1
        }
        readPosition += take
        // First delivery from the urgent target lifts the in-flight cap.
        if (urgent && chunkStart == urgentBlockStart) {
            urgent = false
            freedBlockOnLastRead = true
        }
        val blockEnd = blockEnds[chunkStart] ?: Long.MAX_VALUE
        if (readPosition >= blockEnd) {
            buffer.remove(chunkStart)?.let { bufferedBytes -= it.size }
            val consumedPartial = partials.remove(chunkStart)
            if (consumedPartial != null) {
                // Read through a still-fetching partial: settle its in-flight
                // reservation now and release our interest so the fetch (or a
                // retry of it) stops occupying bandwidth and a slot for bytes
                // already delivered. The worker's later completeBlock /
                // abandonBlock for this range finds the reservation settled
                // and the range consumed, so it neither re-buffers phantom
                // bytes nor steals another block's slot. Releasing only our
                // interest leaves a shared fetch running for other joiners.
                settleReservation(chunkStart)
                consumedPartial.interest?.release()
            }
            blockEnds.remove(chunkStart)
            freedBlockOnLastRead = true
            // Advancing into a block that is not yet available re-enters
            // urgent: priority follows the read position. An already-available
            // next block (complete or partial past the offset) does not.
            if (readPosition <= endPosHint && availableAtRead() <= 0) {
                urgent = true
                urgentBlockStart = if (exactStart) readPosition
                    else SharedRangeBlockCache.rangeAt(readPosition, blockBytes, Long.MAX_VALUE)?.start ?: readPosition
            }
        }
        return take
    }

    companion object {
        /** Streamed-release threshold: published bytes past the read offset. */
        const val PARTIAL_RELEASE_BYTES = 64 * 1024
        /** Urgent in-flight ceiling: target block + at most two ahead. */
        const val URGENT_MAX_IN_FLIGHT = 3
    }
}

internal class AdaptiveConnections(private val ceiling: Int = MAX_CONNECTIONS, startLimit: Int = START_CONNECTIONS) {
    // D2: the connection count this open starts (and resets) at — the Factory passes
    // Playable.startupConnections through. An unset/non-positive startLimit keeps the
    // historic default start; any value is clamped into [normal floor, ceiling].
    // Readable (not private) so open() can push it onto the rebuffer line's init=
    // beside the ceiling; observation only, nothing outside writes it.
    val initialLimit: Int = if (startLimit > 0) {
        startLimit.coerceIn(min(MIN_NORMAL_CONNECTIONS, ceiling.coerceAtLeast(1)), ceiling.coerceAtLeast(1))
    } else {
        min(START_CONNECTIONS, ceiling)
    }
    var limit: Int = initialLimit
        private set
    private var emaBytesPerSec = 0.0
    /** True once at least one network-fed block has seeded the EMA. */
    var hasEma: Boolean = false
        private set
    private var blocksSinceEval = 0
    /** EMA samples fed since the last evaluation; the watchdog grow path keys on this. */
    private var samplesSinceEval = 0
    private var lastEvalMs = 0L
    /** Moment of the latest [reset]; anchors the startup evaluation window. -1 until first use. */
    private var resetAtMs = -1L
    private var sampledBytes = 0L
    private var sampledPosition = 0L
    private var trialRate = 0L
    private var priorLimit = 0
    private var nextTrialMs = 0L

    /** Current per-connection throughput EMA in bytes/sec (0 before the first block). */
    val throughputEma: Double get() = emaBytesPerSec

    fun reset(nowMs: Long = System.currentTimeMillis()) {
        limit = initialLimit
        emaBytesPerSec = 0.0
        hasEma = false
        blocksSinceEval = 0
        samplesSinceEval = 0
        lastEvalMs = 0L
        resetAtMs = nowMs
        sampledBytes = 0L
        sampledPosition = 0L
        trialRate = 0L
        priorLimit = initialLimit
        nextTrialMs = nowMs
    }

    fun onDemandWindow(nowMs: Long, networkBytes: Long, bufferedMs: Long, busy: Boolean, deliveredBytes: Long): Int {
        val elapsed = nowMs - max(resetAtMs, lastEvalMs)
        if (elapsed < STARTUP_EVAL_EVERY_MS) return limit
        val bytes = networkBytes - sampledBytes
        val progressed = deliveredBytes > sampledPosition
        sampledPosition = deliveredBytes
        sampledBytes = networkBytes
        lastEvalMs = nowMs
        if (bufferedMs >= RangePlayback.FULL_BUFFER_MS) {
            limit = max(initialLimit, limit - 1)
            trialRate = 0L
            return limit
        }
        if (!busy) return limit
        val rate = bytes * 1000L / elapsed
        if (trialRate > 0L) {
            if (!progressed || rate * 100 < trialRate * (100 + MIN_GAIN_PERCENT)) {
                limit = priorLimit
                nextTrialMs = nowMs + RETRY_TRIAL_MS
            }
            trialRate = 0L
        }
        if (rate > 0 && progressed && nowMs >= nextTrialMs && bufferedMs < RangePlayback.LOW_BUFFER_MS && limit < ceiling) {
            priorLimit = limit
            trialRate = rate
            limit = min(ceiling, limit + min(2, limit / 2))
        }
        return limit
    }

    /** Records one completed block; returns the (possibly adjusted) limit. */
    fun onBlockComplete(bytes: Long, elapsedMs: Long, nowMs: Long): Int {
        if (bytes > 0L && elapsedMs > 0L) {
            val sample = bytes.toDouble() * 1000.0 / elapsedMs.toDouble()
            emaBytesPerSec = if (!hasEma) sample else emaBytesPerSec + EMA_ALPHA * (sample - emaBytesPerSec)
            hasEma = true
            samplesSinceEval++
        }
        blocksSinceEval++
        if (lastEvalMs == 0L) lastEvalMs = nowMs
        if (resetAtMs < 0L) resetAtMs = nowMs
        // D2: inside the startup window the time-based evaluation runs twice as often
        // (500 ms) so a starved open grows connections sooner; the 8-block trigger is
        // unchanged in and out of the window. The same window flag selects the
        // multiplicative step sizes in evaluate().
        val inStartupWindow = nowMs - resetAtMs < STARTUP_EVAL_WINDOW_MS
        val evalEveryMs = if (inStartupWindow) STARTUP_EVAL_EVERY_MS else EVAL_EVERY_MS
        if (blocksSinceEval >= EVAL_EVERY_BLOCKS || nowMs - lastEvalMs >= evalEveryMs) {
            blocksSinceEval = 0
            samplesSinceEval = 0
            lastEvalMs = nowMs
            evaluate(inStartupWindow)
        }
        return limit
    }

    /**
     * Time-driven evaluation from the data source's watchdog (batch H): inside
     * the startup window, once the existing 500 ms evaluation interval has
     * elapsed since the last evaluation (or since [reset] when none ran yet),
     * evaluate even if no block completed. With a fresh EMA sample this is the
     * ordinary [evaluate] judgement — never an extra grow on top of it. With no
     * new sample (the first large block is still in flight on a slow
     * connection, or completions have gone quiet) silence inside the window is
     * treated as starved and the limit grows multiplicatively on the same
     * 4→6→9→14→21→32→48 ladder, clamped to the ceiling, so connection count
     * ramps on time alone. Outside the window the watchdog changes nothing;
     * block completions own evaluation there. Returns the (possibly adjusted)
     * limit. One step per due tick: a late tick does not burst catch-up steps.
     */
    fun onWatchdogTick(nowMs: Long): Int {
        if (resetAtMs < 0L) {
            // Never reset (construction only; open() always resets first):
            // anchor the window here rather than growing on the first tick.
            resetAtMs = nowMs
            return limit
        }
        if (nowMs - resetAtMs >= STARTUP_EVAL_WINDOW_MS) return limit
        val anchorMs = if (lastEvalMs == 0L) resetAtMs else lastEvalMs
        if (nowMs - anchorMs < STARTUP_EVAL_EVERY_MS) return limit
        blocksSinceEval = 0
        lastEvalMs = nowMs
        if (samplesSinceEval > 0) {
            samplesSinceEval = 0
            evaluate(inStartupWindow = true)
        } else {
            limit = min(ceiling, limit + max(1, (limit + 1) / 2))
        }
        return limit
    }

    private fun evaluate(inStartupWindow: Boolean) {
        if (!hasEma) return
        limit = when {
            // Starved: startup grows by half the limit (ceil, so 4→6→9→14→21→32→48
            // reaches a declared 48 in six evaluations, well within the window),
            // clamped to the ceiling.
            emaBytesPerSec < LOW_BYTES_PER_SEC ->
                if (inStartupWindow) min(ceiling, limit + max(1, (limit + 1) / 2))
                else min(ceiling, limit + 1)
            // Plentiful: startup sheds a quarter of the limit, but batch H
            // floors the shed at initialLimit — the startup tier this open
            // deliberately started at (ceiling for unknown/high bitrate, 4 for
            // low) must not be chain-shed away inside its own window
            // (48→36→27→…→7); a limit that grew above initialLimit may shed
            // back down to it, never below. Outside the window the historic
            // -1 down to the normal floor of 2 applies (1 remains degrade-only).
            emaBytesPerSec > HIGH_BYTES_PER_SEC ->
                if (inStartupWindow) max(initialLimit, limit - max(1, limit / 4))
                else max(MIN_NORMAL_CONNECTIONS, limit - 1)
            else -> limit
        }
    }

    companion object {
        const val START_CONNECTIONS = 4
        const val MIN_NORMAL_CONNECTIONS = 2
        const val MIN_FAILURE_CONNECTIONS = 1
        const val MAX_CONNECTIONS = 96
        /** Historic ceiling for the undeclared default path (see [ceilingFor]). */
        const val UNDECLARED_CEILING = 8
        // ~2x the observed ~0.1 MB/s single-connection throttle: below this, add a connection.
        const val LOW_BYTES_PER_SEC = 192L * 1024
        // Above this, fewer connections already carry playback; shed one.
        const val HIGH_BYTES_PER_SEC = 768L * 1024
        const val EVAL_EVERY_BLOCKS = 8
        const val EVAL_EVERY_MS = 1_000L
        // D2 startup evaluation window. The data source cannot see the first-frame
        // event, so "8 s after open/reset" approximates the span that matters for
        // startup: everything before the first frame plus roughly the first 5 s
        // after it. Inside the window the time trigger halves to 500 ms.
        const val STARTUP_EVAL_WINDOW_MS = 8_000L
        const val STARTUP_EVAL_EVERY_MS = 500L
        private const val RETRY_TRIAL_MS = 3_000L
        private const val MIN_GAIN_PERCENT = 8L
        const val EMA_ALPHA = 0.25

        /**
         * Ceiling for a raw declared connection count: a declaration above 1 is
         * honoured as-is, clamped to [2, 96] (declared 48→48, 96→96, 10000→96,
         * 32→32, Quark's 16→16, a
         * small 2-3 stays 2-3). No declaration (<= 1) keeps the historic default
         * path: ParallelRangePolicy starts it at 4 connections and it may grow to
         * [UNDECLARED_CEILING] = 8 when links are slow. Pass the raw declaration,
         * not the policy's effective count — the effective 4 of the undeclared
         * path is indistinguishable from a declared 4 (ceiling 4) here, which is
         * why callers that only hold effective values pass an explicit ceiling
         * into ParallelRangeDataSource instead.
         */
        fun ceilingFor(declared: Int): Int =
            if (declared > 1) declared.coerceIn(MIN_NORMAL_CONNECTIONS, MAX_CONNECTIONS)
            else UNDECLARED_CEILING

        /**
         * OkHttp per-host capacity a range client must offer for [declared]
         * connections: exactly the adaptive ceiling ([ceilingFor]), not the
         * starting count — sizing the dispatcher/pool to the initial 4 would clamp
         * AdaptiveConnections at 4 even after it grows on a throttled CDN. Follows
         * the ceiling as declarations rise (48→48, 96→96, 32→32, 16→16, undeclared→8).
         */
        fun clientCapacityFor(declared: Int): Int = ceilingFor(declared)
    }
}

/**
 * Failure-degrade ladder (C1), pure state machine: Normal → Degraded when a block's normal
 * retries are exhausted (the open continues on a single connection after a short backoff);
 * Degraded stays Degraded on success for the rest of the open; only a failure of the
 * degraded single-connection retry reaches Failed, which the data source turns into its
 * existing terminal failure. A non-206 probe never enters this machine — it falls back to
 * the delegate data source exactly as before.
 */
internal class RangeDegradeStateMachine {
    enum class State { Normal, Degraded, Failed }

    var state: State = State.Normal
        private set

    /**
     * Whether this open has ever entered Degraded (E4 evidence): set on the
     * transition into Degraded and cleared only by [reset], so a degraded
     * success (which stays Degraded) and even a later failure keep the fact
     * that this open degraded at some point.
     */
    var everDegraded: Boolean = false
        private set

    /** 1 while degraded/failed (single connection), null in Normal (adaptive limit rules). */
    val activeLimitOverride: Int? get() = if (state == State.Normal) null else AdaptiveConnections.MIN_FAILURE_CONNECTIONS

    fun reset() { state = State.Normal; everDegraded = false }

    /** A block exhausted its normal retries: degrade (or stay degraded for its degraded retry). */
    fun onRetriesExhausted(): State {
        if (state == State.Normal) state = State.Degraded
        if (state == State.Degraded) everDegraded = true
        return state
    }

    /** The degraded single-connection retry landed: stay degraded for this open. */
    fun onDegradedSuccess(): State = state

    /** The degraded retry failed too: terminal. */
    fun onDegradedFailure(): State {
        state = State.Failed
        return state
    }

    companion object {
        const val DEGRADED_BACKOFF_MS = 300L
    }
}

/**
 * A fetch aborted because its connection stalled (D1): the watchdog judged the session
 * stalled via [StallTracker] and cancelled its Call, discarding the partial block whole
 * (no resume — a restart re-reads the full range). Distinct from ordinary failures so
 * stall restarts can be budgeted separately from fetchBlock's 2-attempt failure budget.
 */
internal class StallException(message: String = "range fetch stalled") : IOException(message)

/**
 * Bounded stall-restart accounting (D1), pure logic so the counting rules are unit-tested
 * without sockets:
 * - a stall restart never consumes fetchBlock's 2-attempt failure budget;
 * - one block may restart at most [MAX_STALL_RESTARTS_PER_BLOCK] times per fetch phase;
 * - stalls also count globally: [CONSECUTIVE_STALL_DEGRADE_THRESHOLD] consecutive stalls
 *   (any block's success clears the count) degrade the open through the existing
 *   RangeDegradeStateMachine ladder, exactly like exhausted retries.
 *
 * Request bound: one fetch phase issues at most maxAttempts + MAX_STALL_RESTARTS_PER_BLOCK
 * + 1 fetches (each fetch is one upstream request on a cache miss, zero on a hit), so
 * restarts cannot silently amplify request counts on any entry path that funnels through
 * fetchOnce — demand reads and degraded retries alike.
 */
internal class StallRestartPolicy {
    var consecutiveStalls: Int = 0
        private set

    /**
     * Every stall recorded since the last [reset] (E4 evidence): unlike
     * [consecutiveStalls], neither [onSuccess] nor [beginDegradedPhase]
     * clears it — those spend only the consecutive budget. Only [reset]
     * (a fresh open) zeroes it, which is exactly why the attempt-level
     * total is pushed onto the StartupLog trace instead of pulled from here.
     */
    var totalStalls: Int = 0
        private set

    /** Records one stall; returns true when the consecutive threshold says "degrade now". */
    @Synchronized
    fun onStall(): Boolean {
        consecutiveStalls++
        totalStalls++
        return consecutiveStalls >= CONSECUTIVE_STALL_DEGRADE_THRESHOLD
    }

    /** Any block's success clears the consecutive-stall count. */
    @Synchronized
    fun onSuccess() {
        consecutiveStalls = 0
    }

    /**
     * Enters the degraded single-connection retry phase with a fresh consecutive
     * budget: the stalls that triggered the degrade transition are spent by that
     * transition, so the degraded phase judges its own consecutive run (still
     * bounded per block by [MAX_STALL_RESTARTS_PER_BLOCK]). Without this reset a
     * degrade triggered by [CONSECUTIVE_STALL_DEGRADE_THRESHOLD] stalls would leave
     * the count at the threshold and the degraded retry's first stall would fail
     * the whole open instead of restarting the block.
     */
    @Synchronized
    fun beginDegradedPhase() {
        consecutiveStalls = 0
    }

    @Synchronized
    fun reset() {
        consecutiveStalls = 0
        totalStalls = 0
    }

    companion object {
        const val MAX_STALL_RESTARTS_PER_BLOCK = 3
        const val CONSECUTIVE_STALL_DEGRADE_THRESHOLD = 3
    }
}

/**
 * Runs [fetch] with stall restarts layered over a plain attempt budget (D1): ordinary
 * failures consume one of [maxAttempts] attempts (fetchBlock's 2, the degraded retry's
 * 1); a [StallException] instead restarts the fetch without touching that budget, up to
 * [StallRestartPolicy.MAX_STALL_RESTARTS_PER_BLOCK] restarts. Exhausting the restarts —
 * or [StallRestartPolicy.onStall] reporting the consecutive threshold — rethrows the
 * StallException, which the caller treats exactly like exhausted retries (degrade, or
 * terminal failure inside the degraded retry). Success clears the consecutive count.
 *
 * [isActive] is the caller's currency guard (the data source is still open on the
 * same generation): once it reports false the loop stops immediately — no further
 * fetch is issued, and neither a stall nor a success is recorded against the
 * policy, so a worker orphaned by close() cannot spend upstream requests or
 * pollute a reopened source's stall accounting.
 *
 * [onStallEvent] (optional, default null so existing call sites and tests keep
 * their signatures) fires once per stall actually recorded against [policy] —
 * the data source uses it to push the stall onto the attempt's StartupLog
 * trace at record time. A stall discarded by the [isActive] guard records
 * nothing and fires nothing.
 */
internal fun <T> fetchWithStallRestarts(
    maxAttempts: Int,
    policy: StallRestartPolicy,
    isActive: () -> Boolean = { true },
    onStallEvent: (() -> Unit)? = null,
    fetch: () -> T,
): T {
    var last: Exception = IOException("range fetch aborted: data source closed")
    var failures = 0
    var stallRestarts = 0
    while (failures < maxAttempts) {
        if (!isActive()) throw last
        try {
            val result = fetch()
            if (!isActive()) throw IOException("range fetch aborted: data source closed")
            policy.onSuccess()
            return result
        } catch (e: StallException) {
            if (!isActive()) throw e
            val degradeNow = policy.onStall()
            onStallEvent?.invoke()
            if (degradeNow || stallRestarts >= StallRestartPolicy.MAX_STALL_RESTARTS_PER_BLOCK) throw e
            stallRestarts++
        } catch (e: Exception) {
            if (!isActive()) throw e
            last = e
            failures++
        }
    }
    throw last
}

/**
 * Latest measured playback throughput (D3), published by ParallelRangeDataSource after
 * every completed block for startup decisions (pre-buffer gating reads it beside the
 * stream bitrate). [generation] is the StartupLog generation of the load attempt the
 * measurement belongs to, so a stale attempt's numbers are never read as current.
 * Fields are volatile and written together by [update]; readers that need a consistent
 * triple should read [generation] last or accept a one-block-stale mix.
 */
internal object PlaybackThroughputProbe {
    @Volatile var generation: Long = 0L
        private set
    /** Sustained rate most recently published for [generation] by a report (0 = seeded, no measurement yet). */
    @Volatile var publishedAggregateBps: Long = 0L
        private set
    /**
     * Whether the published measurement rests on a sufficient meter sample
     * (see [SustainedThroughputMeter]): false for a seed and for a measurement
     * published from a still-filling window. Published together with
     * [publishedAggregateBps] by [update].
     */
    @Volatile var publishedSufficient: Boolean = false
        private set

    /**
     * Whether a live range source meters for the seeded generation right now —
     * captured by this attempt or takeover-qualified from an earlier one (see
     * [OpenRangeSources.hasMeterSource]). This is the "does this generation
     * have a metering source at all" judgement probeEvidence-style readers
     * need: with no meter source, a 0 aggregate means "unmeasured", while
     * with one, [sustainedKbpsFor] / [aggregateBps] read its live window.
     */
    val meterActive: Boolean
        get() {
            val gen = generation
            return gen != 0L && OpenRangeSources.hasMeterSource(gen, bitrateBps)
        }

    /**
     * Sustained download throughput in bits/sec (the meter's windowed rate;
     * see ThroughputReporting). The live sources' meters are read first: the
     * published value only moves on block completion, so during a stall —
     * when no block completes — it goes stale exactly when the rate matters,
     * while the live window keeps decaying as samples expire. The published
     * value is the fallback when no live source currently offers a snapshot
     * (e.g. every source closed, or a taken-over start before its first
     * adoption trigger — the takeover snapshot is part of the live read, so a
     * preload handoff is judged on what its preload actually delivered, even
     * before anything is published). Read-only; publishing (and dlKbps) stays
     * with ThroughputReporting.report.
     */
    val aggregateBps: Long
        get() {
            val gen = generation
            if (gen == 0L) return 0L
            OpenRangeSources.sustainedSnapshot(gen, bitrateBps)?.let { return it.bps }
            return publishedAggregateBps
        }

    /**
     * The live sustained rate for [generation] in kbps, or null when no live
     * metering source offers a snapshot with bytes in its window (unmeasured,
     * not zero-rate). Unlike [aggregateBps] this never falls back to the
     * published value: readers that gate on collapse (E3) must see the window
     * empty out instead of a frozen pre-collapse rate. Only the seeded
     * generation can be read — the bitrate the sources are qualified against
     * is the seeded one.
     */
    fun sustainedKbpsFor(generation: Long): Long? {
        if (generation == 0L || generation != this.generation) return null
        val snapshot = OpenRangeSources.sustainedSnapshot(generation, bitrateBps) ?: return null
        return if (snapshot.windowBytes > 0L) snapshot.bps / 1000L else null
    }

    /** Stream bitrate in bits/sec as declared/estimated for the attempt (0 = unknown). */
    @Volatile var bitrateBps: Long = 0L
        private set

    fun update(generation: Long, aggregateBps: Long, bitrateBps: Long, sufficient: Boolean = false) {
        // StartupLog generations only move forward, so an older generation here is
        // a superseded attempt reporting late: never let it overwrite the live
        // attempt's seeded bitrate or measurements.
        if (generation < this.generation) return
        // A same-generation seed (aggregate 0, sufficient false) must not erase
        // a measurement already attributed to this generation — neither its
        // rate nor its sufficiency flag: a taken-over source may publish
        // during the resolve window, before play() seeds. A newer generation's
        // seed still resets both: the previous attempt's numbers never carry
        // into a fresh attempt through this path.
        val keepPublished = generation == this.generation && aggregateBps == 0L && publishedAggregateBps > 0L
        if (!keepPublished) {
            publishedAggregateBps = aggregateBps
            publishedSufficient = sufficient
        }
        this.bitrateBps = bitrateBps
        // Generation written last: a reader that sees the new generation also sees the
        // aggregate/bitrate pair that belongs to it.
        this.generation = generation
    }

    fun reset() {
        publishedAggregateBps = 0L
        publishedSufficient = false
        bitrateBps = 0L
        generation = 0L
    }
}

/**
 * One open range source's takeover evidence: the aggregate estimate it can offer
 * the live attempt when it was opened under an earlier generation (preload
 * handoff), or null when it cannot (closed, no metered bytes yet, opened under the live
 * generation already, or a different stream's bitrate). Implemented by
 * [ParallelRangeDataSource]; unit tests register fakes through the same seam.
 */
internal interface RangeThroughputEvidence {
    fun takeoverAggregateBps(probeGeneration: Long, probeBitrateBps: Long): Long?

    /**
     * This source's live sustained snapshot for the seeded attempt, or null
     * when the source does not meter for it or its window currently holds no
     * bytes. Qualifies both same-generation sources and takeover-qualified
     * earlier captures (see [isMeterSourceFor]).
     */
    fun sustainedEvidence(probeGeneration: Long, probeBitrateBps: Long): SustainedSnapshot?

    /**
     * Whether this source is a metering source for the seeded attempt at all
     * (open, bitrate agrees, captured by this attempt or takeover-qualified
     * from an earlier one) — independent of whether its window currently
     * holds bytes, so readers can tell "unmeasured" from "measured empty".
     */
    fun isMeterSourceFor(probeGeneration: Long, probeBitrateBps: Long): Boolean
}

/**
 * Registry of currently open parallel range sources, consulted only by
 * [PlaybackThroughputProbe.aggregateBps]'s takeover fallback. Sources register
 * on the parallel open path and unregister in close(), so a superseded attempt's
 * source (closed on release) can never offer evidence. The registry lock is
 * held only to snapshot the set; sources are queried after it is released, so
 * no lock ordering with a source's own lock is ever established.
 */
internal object OpenRangeSources {
    private val lock = Any()
    private val sources = HashSet<RangeThroughputEvidence>()

    fun register(source: RangeThroughputEvidence) = synchronized(lock) { sources.add(source) }

    fun unregister(source: RangeThroughputEvidence) = synchronized(lock) { sources.remove(source) }

    /**
     * The takeover aggregate for the seeded attempt, or null when no open source
     * qualifies. Several qualifiers should not occur (one live loader per
     * attempt); the smallest estimate wins so an unexpected second qualifier can
     * only make the start gate more cautious, never less.
     */
    fun takeoverAggregateBps(probeGeneration: Long, probeBitrateBps: Long): Long? {
        val snapshot = synchronized(lock) { sources.toList() }
        return snapshot.mapNotNull { it.takeoverAggregateBps(probeGeneration, probeBitrateBps) }.minOrNull()
    }

    /**
     * The live sustained snapshot for the seeded attempt across all metering
     * sources (same-generation and takeover-qualified alike), or null when
     * none offers one. Several qualifiers should not occur; the smallest bps
     * wins, the same cautious rule as [takeoverAggregateBps], so an unexpected
     * second qualifier can only make readers more cautious, never less.
     */
    fun sustainedSnapshot(probeGeneration: Long, probeBitrateBps: Long): SustainedSnapshot? {
        val snapshot = synchronized(lock) { sources.toList() }
        return snapshot.mapNotNull { it.sustainedEvidence(probeGeneration, probeBitrateBps) }
            .minByOrNull { it.bps }
    }

    /** Whether any open source meters for the seeded attempt (see [RangeThroughputEvidence.isMeterSourceFor]). */
    fun hasMeterSource(probeGeneration: Long, probeBitrateBps: Long): Boolean {
        val snapshot = synchronized(lock) { sources.toList() }
        return snapshot.any { it.isMeterSourceFor(probeGeneration, probeBitrateBps) }
    }
}

/**
 * Preload-takeover attribution rules (pure, unit-tested): when a range source
 * opened under an earlier attempt may be re-attributed to the live attempt, and
 * what aggregate estimate it offers before its first post-takeover report.
 */
internal object TakeoverAdoption {
    /**
     * True when a source captured at [capturedGeneration] belongs to the live
     * attempt at [currentGeneration]: the capture is older (a same-generation
     * source needs no adoption; a newer capture cannot happen), and once the
     * attempt's probe is seeded ([probeGeneration] == [currentGeneration]) the
     * source's stream bitrate must agree with the seeded one — the taken-over
     * source was built from the same Playable the seed came from, while another
     * episode's not-yet-invalidated preload carries a different bitrate and is
     * kept out. Before the seed, adoption is local to the source (publishing
     * still waits for the seed), so the bitrate check does not apply yet.
     */
    fun shouldAdopt(
        capturedGeneration: Long,
        currentGeneration: Long,
        probeGeneration: Long,
        probeBitrateBps: Long,
        sourceBitrateBps: Long,
    ): Boolean {
        if (currentGeneration == 0L || capturedGeneration >= currentGeneration) return false
        if (probeGeneration == currentGeneration && probeBitrateBps != sourceBitrateBps) return false
        return true
    }

    /**
     * The sustained rate a taken-over source offers the seeded attempt: its
     * meter snapshot's bps as-is. The meter already aggregates every worker's
     * streamed bytes, so — unlike the retired EMA estimate — nothing is
     * scaled by a worker count. Null when the source was not taken over
     * (captured at or after the probe generation), its bitrate disagrees
     * with the seeded attempt's, or its window holds no bytes.
     */
    fun takeoverAggregateBps(
        capturedGeneration: Long,
        probeGeneration: Long,
        probeBitrateBps: Long,
        sourceBitrateBps: Long,
        snapshot: SustainedSnapshot?,
    ): Long? {
        if (capturedGeneration >= probeGeneration) return null
        if (sourceBitrateBps != probeBitrateBps) return null
        if (snapshot == null || snapshot.windowBytes <= 0L) return null
        return snapshot.bps
    }
}

/**
 * Sustained-throughput reporting (D3/D4, E1). The published figure is the
 * [SustainedThroughputMeter]'s windowed delivered rate — real network bytes
 * over the trailing window, already aggregated across workers — replacing the
 * retired per-connection EMA × workers approximation, which lagged step
 * changes and froze whenever no block completed. The EMA remains in
 * [AdaptiveConnections] for connection-count adaptation only.
 */
internal object ThroughputReporting {
    /**
     * Publishes the meter's current snapshot to [PlaybackThroughputProbe] and
     * the startup log ([StartupLog.recordDlKbps]); returns the kbps written,
     * or null when the window holds no bytes yet or [generation] is no longer
     * the live attempt (nothing is written then — in particular dlKbps keeps
     * its unset '-' rather than recording a fabricated 0).
     */
    fun report(meter: SustainedThroughputMeter, nowMs: Long, generation: Long, bitrateBps: Long): Long? {
        // Only the live attempt may publish: a stale generation's rate would
        // gate the new attempt's start on the previous episode's evidence.
        if (generation != StartupLog.generation()) return null
        val snapshot = meter.snapshot(nowMs)
        if (snapshot.windowBytes <= 0L) return null
        // Once the attempt's probe is seeded, only a source carrying the seeded
        // stream's bitrate may publish: a next-episode preload source reporting
        // under the still-live generation (its capture matches) would otherwise
        // pair its rate with its own bitrate on the current attempt's gate.
        // The live attempt's own source and a taken-over preload source both
        // carry the seeded bitrate, so the guard costs them nothing.
        if (PlaybackThroughputProbe.generation == generation && PlaybackThroughputProbe.bitrateBps != bitrateBps) return null
        PlaybackThroughputProbe.update(generation, snapshot.bps, bitrateBps, snapshot.sampleSufficient)
        val kbps = snapshot.bps / 1000L
        // First-frame freeze semantics live in StartupLog.recordDlKbps and are
        // unchanged; an empty window never reaches here, so no 0 is recorded.
        StartupLog.recordDlKbps(generation, kbps)
        return kbps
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
