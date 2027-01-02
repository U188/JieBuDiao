package com.iduanju.jiebudiao.ui.player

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
