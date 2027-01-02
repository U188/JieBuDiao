package com.iduanju.jiebudiao.ui.player

import java.util.TreeMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min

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
