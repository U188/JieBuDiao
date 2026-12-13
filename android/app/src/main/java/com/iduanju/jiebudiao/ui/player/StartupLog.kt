package com.iduanju.jiebudiao.ui.player

import android.util.Log
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Segmented startup timing (observation only): one `IDJ-PERF startup` line per load attempt at first frame (or
 * failure) and one `IDJ-PERF rebuffer` aggregate line when a post-first-frame buffering spell ends.
 *
 * A trace never carries an address, header, cookie or token: the episode is the first 8 hex chars of the vid's MD5
 * (see [epHash]), the source is a plugin id or a source category, and every other
 * field is a duration, a count or a fixed enum word.
 */
internal object StartupLog {
    const val TAG = "IDJ-PERF"

    /**
     * Monotonic clock in milliseconds: segment durations must not jump when the wall clock is adjusted.
     * `System.nanoTime` (not `SystemClock.elapsedRealtime`) so the record paths stay callable from local
     * unit tests, where Android framework stubs throw.
     */
    fun now(): Long = System.nanoTime() / 1_000_000L

    /**
     * First 8 hex chars of the vid's MD5 — the same digest `EpisodeCache.md5` computes, kept local so
     * touching the trace registry never initialises EpisodeCache (whose Android-typed fields cannot
     * load in local unit tests).
     */
    fun epHash(vid: String): String =
        MessageDigest.getInstance("MD5").digest(vid.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(8)

    /** One load attempt. Fields are written from IO threads (sniff / open / probe) and read on the main thread. */
    class Trace(val epHash: String, val plugin: String, val generation: Long, val t0: Long) {
        // ready: head bytes local (warm download done or complete local file) | opened: Playable
        // opened but its head download unfinished | preload: media source came from the
        // DefaultPreloadManager | prepared | resolved | cold
        @Volatile var cache: String = "cold"
        @Volatile var resolveMs: Long? = null
        @Volatile var pluginMs: Long? = null
        @Volatile var pickMs: Long? = null
        @Volatile var sniffMs: Long? = null
        @Volatile var sniffed: Boolean = false
        @Volatile var kind: String? = null
        @Volatile var openMs: Long? = null
        @Volatile var probeMs: Long? = null
        @Volatile var plMs: Long? = null
        @Volatile var firstFrameMs: Long? = null
        @Volatile var firstFrameSrc: String? = null // rendered | audio | reuse
        /** Media buffered ahead of the playhead at first frame (bufferedPosition − currentPosition); null when unknown. */
        @Volatile var bufferedMs: Long? = null
        /** Latest download throughput (kbps) observed before first frame; frozen at first frame (see [recordDlKbps]). */
        @Volatile var dlKbps: Long? = null
        /** Latest connection count observed before first frame; frozen at first frame (see [recordConn]). */
        @Volatile var conn: Int? = null
        @Volatile var http: String = "none" // 2xx | 4xx | 5xx | none
        @Volatile var httpOpenSeen: Boolean = false
        @Volatile var rebufferCount: Int = 0
        /** Cumulative rebuffer time over the whole attempt (sum of every spell); see [rebufferSpellMs] for one spell. */
        @Volatile var rebufferMs: Long = 0L
        /**
         * Duration of the latest finished spell only (spellMs=), beside the
         * cumulative [rebufferMs] (rebufferMs=): the two were conflated when a
         * line was read as "this spell lasted rebufferMs". Null until a spell
         * finishes, so a manually built trace shows spellMs=-.
         */
        @Volatile var rebufferSpellMs: Long? = null
        /**
         * Why the latest finished spell ended (end=): a caller-supplied enum
         * word — normal (resumed on its own) | watchdog | load | release |
         * fail | … — defaulting to "normal". Overwritten at each spell end,
         * including a flush that closes an open spell (see [flushRebuffer]).
         */
        @Volatile var rebufferEndReason: String = "normal"
        /**
         * Sustained download throughput (kbps) pulled from the live range source's meter when a
         * rebuffer spell ends (see [finishRebufferLocked]); null when no live source offered a
         * reading (e.g. HLS), so the rebuffer line shows '-'. A later flush that finds no live
         * source keeps the last value instead of falling back to '-'.
         */
        @Volatile var rebufferDlKbps: Long? = null
        /**
         * Latest connection count pushed by the range source (see [recordConn]); unlike [conn] it
         * keeps updating after first frame, so the rebuffer line shows the count as of the spell.
         * Null when no source ever reported one (e.g. HLS), so the rebuffer line shows '-'.
         */
        @Volatile var rebufferConn: Int? = null
        /**
         * Latest adaptive connection limit pushed by the range source beside
         * [rebufferConn] (see [recordConn]): conn= is the workers actually
         * fetching, lim= is the limit they are allowed up to, so a rebuffer
         * line can tell a shed/capped limit from workers merely not yet
         * spawned. Null when no source ever reported one, so lim shows '-'.
         */
        @Volatile var rebufferLim: Int? = null
        /**
         * Adaptive ceiling (ceil=) and initial limit (init=) of the latest
         * primary-source open, pushed beside the open count (see
         * [recordSourceOpen]): lim=8 alone cannot tell a declared 48 that
         * never took effect (ceil would read 8, the undeclared ceiling) from
         * a 48 ceiling shed outside the startup window or a low startup tier
         * (ceil=48 with init=4). Null until a primary source opens, so paths
         * with no range source show '-' for both.
         */
        @Volatile var rebufferCeil: Int? = null
        @Volatile var rebufferInit: Int? = null
        /**
         * Whether the current (or latest) rebuffer spell was triggered by a
         * seek (see [onRebufferStart]): true renders seek=1, false (cold play
         * / natural rebuffer) seek=0. Per-spell, overwritten at each spell
         * start; the aggregate line emitted at spell end carries that spell's
         * attribution.
         */
        @Volatile var rebufferSeek: Boolean = false
        /**
         * Buffered-ahead seconds (bufferedPosition - currentPosition) read when the latest
         * rebuffer spell ended (see [onRebufferEnd]); overwritten every spell, null when the
         * player reported no buffered position (TIME_UNSET) so bufSec shows '-'. A flush
         * (begin()/clear()/emitFailure()/[flushRebuffer]) that carries a current reading
         * writes it; a flush with no reading keeps the last spell's value ('-' on the
         * first spell, where no earlier reading exists to keep).
         */
        @Volatile var rebufferBufSec: Double? = null
        /**
         * Resume-buffer setting in seconds (PlaybackSettings.resumeBufferMs(kind) / 1000) in force
         * when the latest spell ended, beside [rebufferBufSec] so a line can tell whether
         * playback resumed at the configured cushion; same overwrite/retain rules.
         */
        @Volatile var rebufferResumeSetSec: Double? = null
        /**
         * Stall restarts accumulated over this whole attempt, pushed by the range source as they
         * happen (see [recordStall]): a seek reopen resets the source's own stall policy, so only
         * this trace-level accumulation spans the attempt. 0 is a real count (no stalls seen).
         */
        @Volatile var stallRestarts: Int = 0
        /** True once any open of this attempt degraded to a single connection (see [recordDegraded]). */
        @Volatile var degradedSeen: Boolean = false
        /**
         * Seek-diagnosis push counters, accumulated over this whole attempt like
         * [stallRestarts]: a seek reopen builds a fresh range source, so only
         * this trace-level accumulation spans the attempt. [totalOpens] counts
         * every ParallelRangeDataSource.open (see [recordSourceOpen], delegate
         * fallback included); [totalDlBytes] sums real network bytes pushed
         * beside the sustained meter (see [recordDownloadedBytes]; cache
         * hit/join bytes never push). [instrumented] turns true on the first
         * such push: paths with no range source (HLS etc.) never push, so
         * their rebuffer line shows '-' for all three diagnosis fields instead
         * of a fabricated zero.
         */
        /**
         * Hashed identity of this attempt's primary (main-playback) range
         * source, bound by PlayerSession.play beside the throughput-probe
         * seed (see [bindPrimarySource]); null until bound. The seek-diagnosis
         * pushes require it to match the pushing source's identity beside the
         * generation: a next-episode preload opened during this attempt
         * captures this attempt's generation, so generation alone cannot tell
         * it from the main source, and its opens/bytes/first delivery would
         * otherwise pollute this spell's diagnosis. Only the hash is kept —
         * never the cache key or address it came from.
         */
        @Volatile var primarySourceId: String? = null
        @Volatile var totalOpens: Int = 0
        @Volatile var totalDlBytes: Long = 0L
        @Volatile var instrumented: Boolean = false
        /**
         * Spell baseline snapshot of [totalOpens]/[totalDlBytes], taken when a
         * rebuffer spell starts (see [onRebufferStart]): the spell's opens=/
         * dlBytes= are the totals' growth during the spell, so opens and
         * downloads from before the spell (e.g. the cold-play open) never
         * enter its account, while extractor reopens inside the spell do.
         */
        @Volatile var spellBaselineOpens: Int = 0
        @Volatile var spellBaselineDlBytes: Long = 0L
        /**
         * Milliseconds from spell start until the first block was delivered to
         * the extractor inside the spell (see [recordFirstBlockDelivered]);
         * cleared at each spell start, null while nothing was delivered yet.
         */
        @Volatile var spellFirstBlockMs: Long? = null
        /**
         * The latest finished spell's diagnosis values, computed from the
         * baseline diff when the spell ends (see [finishRebufferLocked]):
         * opens/dlBytes null when the attempt was never instrumented (rendered
         * '-'), firstBlockMs null when no block was delivered during the spell.
         */
        @Volatile var rebufferOpens: Int? = null
        @Volatile var rebufferDlBytes: Long? = null
        @Volatile var rebufferFirstBlockMs: Long? = null
        @Volatile var fail: String = "none" // none | parse | network | http | expired
        @Volatile var resniff: Boolean = false
        /** The played stream is a preview/incomplete fragment (Playable.preview), not the whole episode. */
        @Volatile var preview: Boolean = false

        @Volatile var emitted: Boolean = false
        @Volatile var rebufferStart: Long = -1L
        @Volatile var rebufferEmittedCount: Int = 0
    }

    private val generations = AtomicLong(0L)
    private val lock = Any()

    /** Where emitted lines go; injectable so unit tests can collect lines instead of touching the Log stub. */
    @Volatile var logSink: (String) -> Unit = { Log.i(TAG, it) }
    /** Keyed by episode hash; bounded by construction: a new attempt replaces the single live entry. */
    private val traces = ConcurrentHashMap<String, Trace>()
    @Volatile private var current: Trace? = null

    /** Ring buffer of the last 100 emitted lines (bare `logSink` lines, no TAG/timestamp), oldest first. */
    private val buffer = ArrayDeque<String>(100)

    /**
     * Starts the trace for one load attempt. The previous attempt is closed out first: its pending rebuffer
     * aggregate is emitted, and a failed attempt that never reached a first frame gets its failure line. A trace
     * abandoned with no failure recorded (the user simply moved on) stays silent.
     */
    fun begin(
        vid: String,
        plugin: String,
        resniff: Boolean = false,
        bufSec: Double? = null,
        resumeSetSec: Double? = null,
        endReason: String = "normal",
    ): Trace {
        while (true) {
            val prev = current
            // The sustained-rate pull takes the range source's lock, while a
            // worker finishing a block holds that lock and calls recordDlKbps
            // (this lock). Pulling here, before [lock] is taken, keeps the
            // only lock order source -> StartupLog; pulling inside
            // finishRebufferLocked inverted it and could deadlock playback
            // against the log when a spell ended as a block completed.
            val pullAttempted = prev != null && prev.rebufferStart >= 0L
            val pulledKbps = if (pullAttempted) pullRebufferKbps(prev) else null
            synchronized(lock) {
                // Another begin/clear replaced the snapshot trace (and flushed
                // it): retry against the trace that is current now.
                if (current !== prev) return@synchronized
                // A spell started after the snapshot, so no pull was made for
                // it yet: retry so the pull still happens outside the lock.
                if (prev != null && prev.rebufferStart >= 0L && !pullAttempted) return@synchronized
                prev?.let {
                    finishRebufferLocked(it, pulledKbps, bufSec, resumeSetSec, endReason = endReason)
                    if (it.firstFrameMs == null && !it.emitted && it.fail != "none") emitStartupLocked(it)
                }
                val trace = Trace(epHash(vid), plugin, generations.incrementAndGet(), now())
                trace.resniff = resniff
                traces.clear()
                traces[trace.epHash] = trace
                current = trace
                return trace
            }
        }
    }

    fun current(): Trace? = current

    fun generation(): Long = current?.generation ?: 0L

    /** The live trace for [vid], or null when another episode (or a warm-up for one) owns the registry. */
    fun traceFor(vid: String): Trace? = traces[epHash(vid)]?.takeIf { it === current }

    /**
     * Session end: flush the pending rebuffer aggregate and drop the registry, unless a newer session owns it.
     * [bufSec]/[resumeSetSec]/[endReason] are the caller's current reading for an open spell (see [flushRebuffer]);
     * omitted readings keep the last spell's values.
     */
    fun clear(gen: Long, bufSec: Double? = null, resumeSetSec: Double? = null, endReason: String = "normal") {
        while (true) {
            val trace = current?.takeIf { it.generation == gen } ?: return
            // Pull outside [lock]: see begin() for the lock-ordering reason.
            val pullAttempted = trace.rebufferStart >= 0L
            val pulledKbps = if (pullAttempted) pullRebufferKbps(trace) else null
            synchronized(lock) {
                if (current !== trace) return
                if (trace.rebufferStart >= 0L && !pullAttempted) return@synchronized
                finishRebufferLocked(trace, pulledKbps, bufSec, resumeSetSec, endReason = endReason)
                traces.remove(trace.epHash, trace)
                current = null
                return
            }
        }
    }

    // ── stage records ───────────────────────────────────────────────────────────────────────────────────────

    fun recordPlugin(vid: String, ms: Long) = synchronized(lock) {
        traceFor(vid)?.pluginMs = ms
    }

    fun recordSniff(vid: String, ms: Long, sniffed: Boolean, kind: String) = synchronized(lock) {
        traceFor(vid)?.let { it.sniffMs = ms; it.sniffed = sniffed; it.kind = kind }
    }

    /** First data-source open of the attempt only; later opens (segments, seeks) are not startup. */
    fun recordOpen(gen: Long, ms: Long) = synchronized(lock) {
        current?.takeIf { it.generation == gen && it.openMs == null }?.openMs = ms
    }

    /** First length probe of the attempt only, and only while startup is still running. */
    fun recordProbe(gen: Long, ms: Long) = synchronized(lock) {
        current?.takeIf { it.generation == gen && it.probeMs == null && it.firstFrameMs == null }?.probeMs = ms
    }

    /**
     * Records the latest download throughput for [gen]; writes only while startup is still running
     * (generation matches and no first frame yet), so the stored value is the one at first-frame time
     * and is never back-written after it.
     */
    fun recordDlKbps(gen: Long, kbps: Long) = synchronized(lock) {
        current?.takeIf { it.generation == gen && it.firstFrameMs == null }?.dlKbps = kbps
    }

    /**
     * Records the latest connection count for [gen]: [Trace.rebufferConn] always tracks the
     * newest value (and [Trace.rebufferLim] the adaptive limit [lim] when supplied), while
     * [Trace.conn] writes only while startup is still running (generation
     * matches and no first frame yet), so it freezes at the first-frame value like [recordDlKbps].
     * A stale generation is silently ignored, like every other record path. Push-only: callers
     * may hold the source lock (lock order source -> StartupLog, same as [recordDlKbps]); nothing
     * here pulls from the source, so [markFirstFrame] never needs the source lock under [lock].
     */
    fun recordConn(gen: Long, n: Int, lim: Int? = null) = synchronized(lock) {
        current?.takeIf { it.generation == gen }?.let {
            it.rebufferConn = n
            // lim= rides along only when the source supplies it; a push
            // without one never erases the last real limit back to '-'.
            if (lim != null) it.rebufferLim = lim
            if (it.firstFrameMs == null) it.conn = n
        }
    }

    /** Records an HTTP status for the live trace of [vid]; a later write overwrites an earlier one. */
    fun recordHttp(vid: String, code: Int) = synchronized(lock) {
        traceFor(vid)?.http = httpClass(code)
    }

    /** Records an HTTP status for the attempt identified by [gen]; a later write overwrites an earlier one. */
    fun recordHttpByGen(gen: Long, code: Int) = synchronized(lock) {
        current?.takeIf { it.generation == gen }?.http = httpClass(code)
    }

    /** Notes that an HTTP open succeeded for [gen]; [markFirstFrame] then infers `2xx` if no status was recorded. */
    fun markHttpOpen(gen: Long) = synchronized(lock) {
        current?.takeIf { it.generation == gen }?.httpOpenSeen = true
    }

    /**
     * Marks the first frame once; returns the trace when this call is the one that marked it.
     * First record wins: a later call returns null and never overwrites [bufferedMs] either.
     */
    fun markFirstFrame(gen: Long, src: String, bufferedMs: Long? = null): Trace? = synchronized(lock) {
        val trace = current?.takeIf { it.generation == gen && it.firstFrameMs == null } ?: return null
        trace.firstFrameMs = now() - trace.t0
        trace.firstFrameSrc = src
        trace.bufferedMs = bufferedMs
        if (trace.http == "none" && trace.httpOpenSeen) trace.http = "2xx"
        trace
    }

    /**
     * Starts a rebuffer spell for [gen]; [seek] attributes the spell (seek=1
     * for seek-triggered buffering, seek=0 for cold play / natural rebuffer).
     * A start arriving while a spell is already open keeps the open spell's
     * attribution — the first trigger owns the spell.
     */
    fun onRebufferStart(gen: Long, seek: Boolean = false) = synchronized(lock) {
        val trace = current?.takeIf { it.generation == gen } ?: return
        if (trace.rebufferStart < 0L) {
            trace.rebufferStart = now()
            trace.rebufferCount++
            trace.rebufferSeek = seek
            // Baseline snapshot for the spell's opens=/dlBytes= diff (see
            // Trace.spellBaselineOpens): pushes before this moment stay out
            // of the spell's account. A second start inside the open spell
            // keeps the first snapshot, like the seek attribution above.
            trace.spellBaselineOpens = trace.totalOpens
            trace.spellBaselineDlBytes = trace.totalDlBytes
            trace.spellFirstBlockMs = null
        }
    }

    /**
     * Ends the open rebuffer spell for [gen]. [bufSec] is the buffered-ahead
     * seconds at spell end (null when unknown, e.g. TIME_UNSET) and
     * [resumeSetSec] the resume-buffer setting in seconds; both overwrite the
     * previous spell's values (a null [bufSec] is a real "unknown" reading for
     * this spell, not a reason to keep the last spell's number). [endReason]
     * names why the spell ended (end=; "normal" when playback resumed on its
     * own, "watchdog" when a watchdog forced the resume, …).
     */
    fun onRebufferEnd(
        gen: Long,
        bufSec: Double? = null,
        resumeSetSec: Double? = null,
        endReason: String = "normal",
    ) {
        while (true) {
            val trace = current?.takeIf { it.generation == gen } ?: return
            // Pull outside [lock]: see begin() for the lock-ordering reason.
            val pullAttempted = trace.rebufferStart >= 0L
            val pulledKbps = if (pullAttempted) pullRebufferKbps(trace) else null
            synchronized(lock) {
                if (current !== trace) return
                if (trace.rebufferStart >= 0L && !pullAttempted) return@synchronized
                finishRebufferLocked(trace, pulledKbps, bufSec, resumeSetSec, hasReading = true, endReason = endReason)
                return
            }
        }
    }

    /**
     * Explicit flush of attempt [gen]'s open rebuffer spell with the caller's
     * current reading, for the moments a spell is cut short instead of ending
     * on its own: PlayerSession calls this once before a load / release /
     * failover, passing the buffered-ahead seconds and resume setting as they
     * stand plus the reason (endReason = "load" | "release" | "fail" | …), so
     * the flushed line carries real bufSec=/resumeSetSec=/end= values instead
     * of the '-' / stale values a reading-less flush would keep. A null
     * reading keeps the last spell's value for that field ('-' when none).
     *
     * Idempotent and never double-counts: the spell is closed and emitted at
     * most once, so the begin()/clear()/emitFailure() flush that follows the
     * load/release/fail finds nothing open and nothing unemitted and stays
     * silent; a second flushRebuffer is likewise a no-op. A stale generation
     * is ignored, like every other record path.
     */
    fun flushRebuffer(
        gen: Long,
        bufSec: Double? = null,
        resumeSetSec: Double? = null,
        endReason: String = "normal",
    ) {
        while (true) {
            val trace = current?.takeIf { it.generation == gen } ?: return
            // Pull outside [lock]: see begin() for the lock-ordering reason.
            val pullAttempted = trace.rebufferStart >= 0L
            val pulledKbps = if (pullAttempted) pullRebufferKbps(trace) else null
            synchronized(lock) {
                if (current !== trace) return
                if (trace.rebufferStart >= 0L && !pullAttempted) return@synchronized
                finishRebufferLocked(trace, pulledKbps, bufSec, resumeSetSec, endReason = endReason)
                return
            }
        }
    }

    /**
     * Pushes one stall restart of attempt [gen] onto its trace. Push (not pull) because a seek
     * reopen resets the range source's stall policy: the trace is the only counter that survives
     * across opens of the same attempt. A stale generation is silently ignored, like every
     * other record path, so a superseded source can never inflate the live attempt's count.
     */
    fun recordStall(gen: Long) = synchronized(lock) {
        current?.takeIf { it.generation == gen }?.let { it.stallRestarts++ }
    }

    /** Pushes a degrade transition of attempt [gen] onto its trace; stale generations are ignored. */
    fun recordDegraded(gen: Long) = synchronized(lock) {
        current?.takeIf { it.generation == gen }?.degradedSeen = true
    }

    /**
     * Hashed identity of one range source, from its episode cache key when it
     * carries one, else its request address. The main source and a preload of
     * another episode differ in both, while seek reopens of the main source
     * (fresh instances, same Playable) and a taken-over preload (same
     * Playable, adopted into the new attempt) keep the same identity.
     * Precomputed by the source at open so the per-chunk byte push never
     * hashes on the hot path; only this hash is ever stored or compared.
     */
    fun sourceId(sourceKey: String): String =
        MessageDigest.getInstance("MD5").digest(sourceKey.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(16)

    /**
     * Binds [sourceKey] as attempt [gen]'s primary source identity (see
     * [Trace.primarySourceId]). Called when playback of the attempt starts —
     * never for a preload — so diagnosis pushes from any other source opened
     * under this generation (next-episode preloads) are dropped. A stale
     * generation is ignored; rebinding the same generation (engine switch)
     * overwrites with the same Playable's identity.
     */
    fun bindPrimarySource(gen: Long, sourceKey: String) = synchronized(lock) {
        current?.takeIf { it.generation == gen }?.primarySourceId = sourceId(sourceKey)
    }

    /** Source/generation double guard for the seek-diagnosis pushes; callers hold [lock] or pre-check. */
    private fun isPrimarySource(trace: Trace, gen: Long, sourceId: String): Boolean =
        trace.generation == gen && trace.primarySourceId != null && trace.primarySourceId == sourceId

    /**
     * Pushes one ParallelRangeDataSource.open of attempt [gen] onto its trace
     * (delegate fallback included; the extractor's repeated reopens each push
     * once). Push-model like [recordStall] because a seek reopen may build a
     * fresh source instance: the trace counter is what survives. Whether an
     * open lands in a spell's opens= is decided by the baseline diff at spell
     * end, so an open before the spell started is never counted into it.
     * Only the attempt's primary source counts (see [bindPrimarySource]): a
     * preload opened during this attempt captures this generation too, and
     * its opens must not enter this spell's account. An unbound attempt
     * counts nothing — without a bound identity the main source cannot be
     * told from a preload, so the diagnosis stays '-' rather than guess.
     *
     * [ceiling]/[initialLimit] ride along when the source supplies them
     * (its adaptive ceiling — declared value or the undeclared ceiling —
     * and the limit this open started at) and land on ceil=/init= beside
     * lim=, so a lim=8 line can be attributed (see [Trace.rebufferCeil]).
     * The latest primary open wins; a push without them never erases the
     * last real values back to '-', like [recordConn]'s lim.
     */
    fun recordSourceOpen(
        gen: Long,
        sourceId: String,
        ceiling: Int? = null,
        initialLimit: Int? = null,
    ) = synchronized(lock) {
        current?.takeIf { isPrimarySource(it, gen, sourceId) }?.let {
            it.instrumented = true
            it.totalOpens++
            if (ceiling != null) it.rebufferCeil = ceiling
            if (initialLimit != null) it.rebufferInit = initialLimit
        }
    }

    /**
     * Pushes [delta] real network bytes of attempt [gen] onto its trace,
     * beside the sustained meter's onNetworkBytes: cache hit/join bytes never
     * invoke that callback, so dlBytes= is bytes actually downloaded during
     * the spell (baseline diff at spell end), not bytes delivered. Same push
     * frequency as the meter; taking [lock] per chunk is accepted and changes
     * no download/gating behaviour. Primary-source guard as in
     * [recordSourceOpen]: preload downloads during the spell are not this
     * episode's bytes.
     */
    fun recordDownloadedBytes(gen: Long, sourceId: String, delta: Long) {
        if (delta <= 0L) return
        synchronized(lock) {
            current?.takeIf { isPrimarySource(it, gen, sourceId) }?.let {
                it.instrumented = true
                it.totalDlBytes += delta
            }
        }
    }

    /**
     * Pushes a block delivery to the extractor (ParallelRangeDataSource.read
     * returning taken > 0, delegate branch included). Only the first delivery
     * inside an open rebuffer spell counts: it stamps spellFirstBlockMs =
     * now - spell start (the whole first block arriving and being handed to
     * the extractor). read() is hot, so a lock-free volatile pre-check
     * (current trace, primary source, spell open, not yet stamped) keeps the
     * steady-state call off [lock]; the stamp itself re-checks under the lock
     * so a spell that ended/restarted meanwhile is never mis-stamped. A
     * preload's delivery can no longer stamp this spell's firstBlockMs.
     */
    fun recordFirstBlockDelivered(gen: Long, sourceId: String) {
        val trace = current ?: return
        if (!isPrimarySource(trace, gen, sourceId) || trace.rebufferStart < 0L || trace.spellFirstBlockMs != null) return
        synchronized(lock) {
            if (current !== trace || !isPrimarySource(trace, gen, sourceId) || trace.rebufferStart < 0L || trace.spellFirstBlockMs != null) return
            trace.instrumented = true
            trace.spellFirstBlockMs = now() - trace.rebufferStart
        }
    }

    /**
     * Emits the failure line of an attempt that never reached a first frame (terminal fail).
     * [bufSec]/[resumeSetSec]/[endReason] are the caller's current reading for an open spell
     * (see [flushRebuffer]); omitted readings keep the last spell's values.
     */
    fun emitFailure(
        trace: Trace,
        bufSec: Double? = null,
        resumeSetSec: Double? = null,
        endReason: String = "normal",
    ) {
        while (true) {
            // Pull outside [lock]: see begin() for the lock-ordering reason.
            val pullAttempted = trace.rebufferStart >= 0L
            val pulledKbps = if (pullAttempted) pullRebufferKbps(trace) else null
            synchronized(lock) {
                if (trace.rebufferStart >= 0L && !pullAttempted) return@synchronized
                if (trace.firstFrameMs == null && !trace.emitted) emitStartupLocked(trace)
                finishRebufferLocked(trace, pulledKbps, bufSec, resumeSetSec, endReason = endReason)
                return
            }
        }
    }

    // ── emit ────────────────────────────────────────────────────────────────────────────────────────────────

    fun emitStartup(trace: Trace) = synchronized(lock) { emitStartupLocked(trace) }

    /** Snapshot of the ring buffer, oldest line first. */
    fun snapshot(): List<String> = synchronized(lock) { buffer.toList() }

    /** Drops every buffered line (named distinctly from [clear] so the two never read alike at a call site). */
    fun clearBuffer() = synchronized(lock) { buffer.clear() }

    /**
     * Sends one line to [logSink] and keeps it in the ring buffer. The buffer write sits beside the sink call
     * (not inside the default sink lambda) so an injected collecting sink in tests still fills the buffer.
     * Callers already hold [lock].
     */
    private fun emitLine(line: String) {
        logSink(line)
        buffer.addLast(line)
        while (buffer.size > 100) buffer.removeFirst()
    }

    private fun emitStartupLocked(trace: Trace) {
        if (trace.emitted) return
        trace.emitted = true
        emitLine(formatStartup(trace))
    }

    /**
     * Pulls the live sustained rate for [trace]'s generation. Callers must call
     * this WITHOUT holding [lock]: the pull takes the range source's lock, and
     * source workers hold that lock while calling back into this object
     * (recordDlKbps), so pulling under [lock] would invert the lock order and
     * can deadlock. The reading is taken just before the spell is closed under
     * the lock, so it still describes the spell that is ending.
     */
    private fun pullRebufferKbps(trace: Trace): Long? =
        PlaybackThroughputProbe.sustainedKbpsFor(trace.generation)

    private fun finishRebufferLocked(
        trace: Trace,
        pulledKbps: Long?,
        bufSec: Double? = null,
        resumeSetSec: Double? = null,
        hasReading: Boolean = false,
        endReason: String = "normal",
    ) {
        if (trace.rebufferStart >= 0L) {
            // spellMs= is this spell alone; rebufferMs= keeps accumulating
            // over the whole attempt, exactly as before.
            val spellMs = now() - trace.rebufferStart
            trace.rebufferSpellMs = spellMs
            trace.rebufferMs += spellMs
            trace.rebufferStart = -1L
            trace.rebufferEndReason = endReason.ifBlank { "normal" }
            // A real spell-end reading (onRebufferEnd, hasReading) overwrites
            // bufSec=/resumeSetSec= outright, null included. A flush
            // (begin()/clear()/emitFailure()/flushRebuffer) writes each
            // reading it actually carries and keeps the previous spell's
            // value for any it omits — '-' only when no reading ever landed,
            // e.g. the first spell flushed without one.
            if (hasReading) {
                trace.rebufferBufSec = bufSec
                trace.rebufferResumeSetSec = resumeSetSec
            } else {
                if (bufSec != null) trace.rebufferBufSec = bufSec
                if (resumeSetSec != null) trace.rebufferResumeSetSec = resumeSetSec
            }
            // The live sustained rate pulled (outside the lock, see
            // pullRebufferKbps) as the spell ends: the range source's meter
            // window is the evidence for how starved this spell was. Only a
            // non-null reading overwrites — a begin()/clear() fallback flush
            // may run after the source closed (no live reading), and the last
            // real value must survive instead of falling back to '-'. Paths
            // with no range source (HLS etc.) never produce a reading, so
            // their rebuffer line honestly shows dlKbps=-.
            pulledKbps?.let { trace.rebufferDlKbps = it }
            // Seek diagnosis for the spell that just ended: baseline diff of
            // the pushed counters (opens/downloads during the spell only,
            // accumulated across extractor reopens) plus the first-block
            // stamp. Never instrumented (HLS / non-ParallelRange paths push
            // nothing) keeps all three null so the line shows '-'; an
            // instrumented spell with no delivery yet shows firstBlockMs=-
            // beside real opens=/dlBytes= counts.
            if (trace.instrumented) {
                trace.rebufferOpens = trace.totalOpens - trace.spellBaselineOpens
                trace.rebufferDlBytes = trace.totalDlBytes - trace.spellBaselineDlBytes
                trace.rebufferFirstBlockMs = trace.spellFirstBlockMs
            } else {
                trace.rebufferOpens = null
                trace.rebufferDlBytes = null
                trace.rebufferFirstBlockMs = null
            }
        } else if (trace.rebufferCount > trace.rebufferEmittedCount) {
            // No spell open but one is still unemitted: a flush carrying a
            // reading still lands it on the line about to go out. Once the
            // line is emitted (count == emitted) this branch is unreachable,
            // so a repeat flush can neither overwrite nor re-emit.
            trace.rebufferEndReason = endReason.ifBlank { "normal" }
            if (hasReading) {
                trace.rebufferBufSec = bufSec
                trace.rebufferResumeSetSec = resumeSetSec
            } else {
                if (bufSec != null) trace.rebufferBufSec = bufSec
                if (resumeSetSec != null) trace.rebufferResumeSetSec = resumeSetSec
            }
        }
        if (trace.rebufferCount > trace.rebufferEmittedCount) {
            trace.rebufferEmittedCount = trace.rebufferCount
            emitLine(formatRebuffer(trace))
        }
    }

    // ── pure formatting ─────────────────────────────────────────────────────────────────────────────────────

    /** HTTP status class for the `http` field; anything without a code is `none`. */
    fun httpClass(code: Int?): String = when (code) {
        null -> "none"
        in 200..299 -> "2xx"
        in 400..499 -> "4xx"
        in 500..599 -> "5xx"
        else -> "none"
    }

    fun formatStartup(t: Trace): String = buildString {
        append("startup")
        append(" ep=").append(t.epHash)
        append(" plugin=").append(safe(t.plugin))
        append(" cache=").append(t.cache)
        append(" resolveMs=").append(ms(t.resolveMs))
        append(" pluginMs=").append(ms(t.pluginMs))
        append(" pickMs=").append(ms(t.pickMs))
        append(" sniffMs=").append(ms(t.sniffMs))
        append(" sniffed=").append(t.sniffed)
        append(" kind=").append(safe(t.kind ?: "-"))
        append(" openMs=").append(ms(t.openMs))
        append(" probeMs=").append(ms(t.probeMs))
        append(" plMs=").append(ms(t.plMs))
        append(" firstFrameMs=").append(ms(t.firstFrameMs))
        append(" firstFrameSrc=").append(t.firstFrameSrc ?: "-")
        append(" http=").append(t.http)
        append(" rebuffer=").append(t.rebufferCount)
        append(" fail=").append(t.fail)
        append(" resniff=").append(t.resniff)
        append(" bufferedMs=").append(ms(t.bufferedMs))
        append(" dlKbps=").append(ms(t.dlKbps))
        append(" conn=").append(num(t.conn))
        if (t.preview) append(" pv=1")
    }

    fun formatRebuffer(t: Trace): String = buildString {
        append("rebuffer")
        append(" ep=").append(t.epHash)
        append(" plugin=").append(safe(t.plugin))
        append(" cache=").append(t.cache)
        append(" kind=").append(safe(t.kind ?: "-"))
        append(" rebuffer=").append(t.rebufferCount)
        append(" rebufferMs=").append(t.rebufferMs)
        append(" firstFrameMs=").append(ms(t.firstFrameMs))
        append(" fail=").append(t.fail)
        append(" dlKbps=").append(ms(t.rebufferDlKbps))
        append(" conn=").append(num(t.rebufferConn))
        append(" lim=").append(num(t.rebufferLim))
        append(" seek=").append(if (t.rebufferSeek) 1 else 0)
        append(" stall=").append(t.stallRestarts)
        append(" deg=").append(if (t.degradedSeen) 1 else 0)
        append(" bufSec=").append(sec(t.rebufferBufSec))
        append(" resumeSetSec=").append(sec(t.rebufferResumeSetSec))
        // Seek diagnosis, appended in this order; '-' when the path offered
        // no instrumentation (see Trace.instrumented).
        append(" firstBlockMs=").append(ms(t.rebufferFirstBlockMs))
        append(" opens=").append(num(t.rebufferOpens))
        append(" dlBytes=").append(ms(t.rebufferDlBytes))
        // Per-spell duration and end reason, appended after the diagnosis
        // trio so every earlier field keeps its name and position:
        // spellMs= is this spell alone (rebufferMs= above stays the
        // whole-attempt cumulative), end= why it ended. safe() keeps a
        // caller-supplied reason inside its token.
        append(" spellMs=").append(ms(t.rebufferSpellMs))
        append(" end=").append(safe(t.rebufferEndReason.ifBlank { "normal" }))
        // Ceiling/initial-limit attribution, appended at the line tail:
        // ceil= is the latest primary open's adaptive ceiling (declared
        // value or the undeclared ceiling), init= the limit that open
        // started at — together they attribute a lim=8 (see
        // Trace.rebufferCeil). '-' when no primary source ever opened.
        append(" ceil=").append(num(t.rebufferCeil))
        append(" init=").append(num(t.rebufferInit))
    }

    /** One decimal, locale-pinned so the token never carries a comma; '-' when unknown. */
    private fun sec(v: Double?): String = v?.let { "%.1f".format(Locale.US, it) } ?: "-"

    private fun ms(v: Long?): String = v?.toString() ?: "-"

    private fun num(v: Int?): String = v?.toString() ?: "-"

    /** Keeps a value inside one `key=value` token: no spaces, `=`, `?` or other address punctuation survives. */
    private fun safe(v: String): String = v.replace(Regex("[^A-Za-z0-9._-]"), "_").take(64).ifEmpty { "-" }
}
