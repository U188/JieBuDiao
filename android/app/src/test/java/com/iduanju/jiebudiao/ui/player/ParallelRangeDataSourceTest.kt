package com.iduanju.jiebudiao.ui.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import okhttp3.OkHttpClient
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * C1 pure-logic tests: prefetch-window scaling, adaptive connections, the degrade ladder,
 * default-enable policy, and ordered block scheduling/reassembly. No sockets anywhere —
 * the network paths are covered by the SharedRangeBlockCache fetcher seam instead.
 */
class ParallelRangeDataSourceTest {

    // ── prefetch window ───────────────────────────────────────────────────────────────────

    @Test
    fun prefetchWindowScalesWithConnectionsAndBlockSize() {
        assertEquals(8L * 1024 * 1024, ParallelRangeDataSource.prefetchWindowBytes(8, 512 * 1024))
        assertEquals(4L * 1024 * 1024, ParallelRangeDataSource.prefetchWindowBytes(4, 512 * 1024))
    }

    @Test
    fun prefetchWindowCapsAt48MiB() {
        // Formula unchanged (max(4 MiB, conns x blockBytes x 2)); only the cap rose
        // to the 48 MiB memory gate (MAX_BUFFERED_BYTES, the single source of truth).
        assertEquals(48L * 1024 * 1024, ParallelRangeDataSource.MAX_BUFFERED_BYTES)
        assertEquals(16L * 1024 * 1024, ParallelRangeDataSource.prefetchWindowBytes(8, 1024 * 1024))
        assertEquals("8 x 2 MiB x 2 = 32 MiB, unchanged",
            32L * 1024 * 1024, ParallelRangeDataSource.prefetchWindowBytes(8, 2 * 1024 * 1024))
        assertEquals(32L * 1024 * 1024, ParallelRangeDataSource.prefetchWindowBytes(16, 1024 * 1024))
        assertEquals("24 conns x 1 MiB x 2 = 48 MiB by formula",
            48L * 1024 * 1024, ParallelRangeDataSource.prefetchWindowBytes(24, 1024 * 1024))
        assertEquals("48 conns x 1 MiB x 2 = 96 MiB, capped at 48 MiB",
            48L * 1024 * 1024, ParallelRangeDataSource.prefetchWindowBytes(48, 1024 * 1024))
        assertEquals("96 conns x 1 MiB x 2 = 192 MiB, capped at 48 MiB",
            48L * 1024 * 1024, ParallelRangeDataSource.prefetchWindowBytes(96, 1024 * 1024))
    }

    @Test
    fun prefetchWindowFloorsAt4MiB() {
        assertEquals(4L * 1024 * 1024, ParallelRangeDataSource.prefetchWindowBytes(4, 64 * 1024))
        assertEquals(4L * 1024 * 1024, ParallelRangeDataSource.prefetchWindowBytes(1, 64 * 1024))
    }

    // ── adaptive connections ──────────────────────────────────────────────────────────────

    private fun feed(a: AdaptiveConnections, bytes: Long, elapsedMs: Long, blocks: Int, startMs: Long = 1_000L): Int {
        var limit = a.limit
        repeat(blocks) { i -> limit = a.onBlockComplete(bytes, elapsedMs, startMs + i) }
        return limit
    }

    @Test
    fun lowThroughputGrowsToCeilingAndStops() {
        val a = AdaptiveConnections()
        assertEquals(4, a.limit)
        // 64 KiB per second per connection: well under the 192 KiB/s low threshold.
        // Inside the startup window each evaluation grows the limit by half of
        // itself (ceil): 48 is reached in six evaluations (roughly 3.0 s on the
        // 500 ms time path), then 72, then the default 96 ceiling, which holds.
        assertEquals(6, feed(a, 64 * 1024, 1_000, 8, startMs = 1_000))
        assertEquals(9, feed(a, 64 * 1024, 1_000, 8, startMs = 2_000))
        assertEquals(14, feed(a, 64 * 1024, 1_000, 8, startMs = 3_000))
        assertEquals(21, feed(a, 64 * 1024, 1_000, 8, startMs = 4_000))
        assertEquals(32, feed(a, 64 * 1024, 1_000, 8, startMs = 5_000))
        assertEquals(48, feed(a, 64 * 1024, 1_000, 8, startMs = 6_000))
        assertEquals(72, feed(a, 64 * 1024, 1_000, 8, startMs = 7_000))
        assertEquals(96, feed(a, 64 * 1024, 1_000, 8, startMs = 8_000))
        assertEquals("ceiling 96 must hold", 96, feed(a, 64 * 1024, 1_000, 16, startMs = 8_500))
    }

    @Test
    fun outsideStartupWindowStepsStayPlusMinusOne() {
        val a = AdaptiveConnections()
        a.reset(0L)
        // Past the 8 s startup window the historic +/-1 steps apply, even starved.
        assertEquals(5, feed(a, 64 * 1024, 1_000, 8, startMs = 20_000))
        assertEquals(6, feed(a, 64 * 1024, 1_000, 8, startMs = 21_000))
        val b = AdaptiveConnections()
        b.reset(0L)
        assertEquals(3, feed(b, 1024 * 1024, 100, 8, startMs = 20_000))
        assertEquals(2, feed(b, 1024 * 1024, 100, 8, startMs = 21_000))
    }

    @Test
    fun highThroughputShrinksToNormalFloorAndStops() {
        val a = AdaptiveConnections()
        a.reset(0L)
        // 1 MiB per 100 ms per connection: far above the 768 KiB/s high threshold.
        // Batch H: inside the startup window the shed floor is the initial limit
        // (4 here), so a plentiful link cannot shed the startup tier away.
        assertEquals(4, feed(a, 1024 * 1024, 100, 8, startMs = 1_000))
        assertEquals(4, feed(a, 1024 * 1024, 100, 8, startMs = 2_000))
        // Outside the window the historic -1 shed to the normal floor resumes.
        assertEquals(3, feed(a, 1024 * 1024, 100, 8, startMs = 10_000))
        assertEquals(2, feed(a, 1024 * 1024, 100, 8, startMs = 11_000))
        assertEquals("normal floor 2 must hold", 2, feed(a, 1024 * 1024, 100, 16, startMs = 12_000))
        // From a full 24 the startup window holds 24 (floor = initialLimit);
        // only after the window does it shed, -1 per evaluation to the floor.
        val full = AdaptiveConnections(ceiling = 24, startLimit = 24)
        full.reset(0L)
        assertEquals(24, full.limit)
        var atMs = 1_000L
        repeat(6) {
            assertEquals("in-window shed must not drop below initialLimit", 24, feed(full, 1024 * 1024, 100, 8, startMs = atMs))
            atMs += 500L
        }
        assertEquals(23, feed(full, 1024 * 1024, 100, 8, startMs = 10_000))
        assertEquals(22, feed(full, 1024 * 1024, 100, 8, startMs = 11_000))
    }

    @Test
    fun midThroughputHoldsLimit() {
        val a = AdaptiveConnections()
        // 512 KiB/s sits between the thresholds.
        assertEquals(4, feed(a, 512 * 1024, 1_000, 24))
    }

    @Test
    fun evaluationAlsoRunsOnTime() {
        val a = AdaptiveConnections()
        a.onBlockComplete(64 * 1024, 1_000, 1_000)
        assertEquals(4, a.limit)
        // Second block arrives 1 s later: time-based evaluation fires before 8
        // blocks, and inside the startup window the step is multiplicative (4->6).
        assertEquals(6, a.onBlockComplete(64 * 1024, 1_000, 2_000))
    }

    @Test
    fun emaConvergesToSteadySample() {
        val a = AdaptiveConnections()
        a.onBlockComplete(1_000, 10_000, 1_000) // 100 B/s seed
        repeat(40) { a.onBlockComplete(1_000, 1_000, 1_000) } // steady 1000 B/s
        assertTrue("EMA ${a.throughputEma} should converge near 1000", kotlin.math.abs(a.throughputEma - 1_000.0) < 1.0)
    }

    @Test
    fun ceilingHonoursDeclaredUpTo96AndKeepsUndeclaredAt8() {
        // Declared > 1 is honoured as-is, clamped to [2, 96].
        assertEquals(48, AdaptiveConnections.ceilingFor(48))
        assertEquals(96, AdaptiveConnections.ceilingFor(96))
        assertEquals(96, AdaptiveConnections.ceilingFor(10_000))
        assertEquals(32, AdaptiveConnections.ceilingFor(32))
        assertEquals(24, AdaptiveConnections.ceilingFor(24))
        assertEquals(16, AdaptiveConnections.ceilingFor(16))
        assertEquals(8, AdaptiveConnections.ceilingFor(8))
        assertEquals(6, AdaptiveConnections.ceilingFor(6))
        assertEquals(4, AdaptiveConnections.ceilingFor(4))
        assertEquals(3, AdaptiveConnections.ceilingFor(3))
        assertEquals(2, AdaptiveConnections.ceilingFor(2))
        // Undeclared keeps the historic default-path ceiling of 8.
        assertEquals(8, AdaptiveConnections.ceilingFor(0))
        assertEquals(8, AdaptiveConnections.ceilingFor(1))
        val small = AdaptiveConnections(ceiling = AdaptiveConnections.ceilingFor(2))
        assertEquals(2, small.limit)
        assertEquals("declared 2 must not grow", 2, feed(small, 64 * 1024, 1_000, 16))
    }

    @Test
    fun rangeClientCapacityFollowsAdaptiveCeilingNotInitialCount() {
        // The OkHttp dispatcher/pool must be sized to the ceiling AdaptiveConnections
        // can grow to, or per-host requests clamp below it on a throttled CDN.
        // Capacity follows the ceiling exactly: declared 48/96/32/24/16 size to
        // 48/96/32/24/16, explicit small declarations stay respected, undeclared 8.
        assertEquals(48, AdaptiveConnections.clientCapacityFor(48))
        assertEquals(96, AdaptiveConnections.clientCapacityFor(96))
        assertEquals(96, AdaptiveConnections.clientCapacityFor(10_000))
        assertEquals(32, AdaptiveConnections.clientCapacityFor(32))
        assertEquals(24, AdaptiveConnections.clientCapacityFor(24))
        assertEquals(16, AdaptiveConnections.clientCapacityFor(16))
        assertEquals(8, AdaptiveConnections.clientCapacityFor(8))
        assertEquals(6, AdaptiveConnections.clientCapacityFor(6))
        assertEquals(4, AdaptiveConnections.clientCapacityFor(4))
        assertEquals(3, AdaptiveConnections.clientCapacityFor(3))
        assertEquals(2, AdaptiveConnections.clientCapacityFor(2))
        assertEquals(8, AdaptiveConnections.clientCapacityFor(0))
    }

    @Test
    fun mpvProxyUndeclaredKeepsHistoricCeiling8() {
        // MPV route regression: EpisodeCache.open stamps an undeclared source with
        // effective parallelConnections=4 but parallelCeiling=ceilingFor(0)=8, and
        // PlayerSession -> MpvMediaPlayer.load must pass that ceiling through.
        // Dropping it made the proxy derive ceilingFor(4)=4, clamping the ceiling,
        // the range-client capacity, and the startup limit to 4 instead of 8.
        val ceiling = MpvHttpProxy.resolveCeiling(
            parallelConnections = 4,
            parallelCeiling = AdaptiveConnections.ceilingFor(0),
        )
        assertEquals(8, ceiling)
        // Startup tier for the undeclared path (8 at high/unknown bitrate) survives.
        assertEquals(8, AdaptiveConnections(ceiling = ceiling, startLimit = 8).limit)
        // A genuinely declared 4 still caps at 4, and declared 6/16/24/48/96 pass
        // through; an over-large declaration clamps to the 96 maximum.
        assertEquals(4, MpvHttpProxy.resolveCeiling(4, AdaptiveConnections.ceilingFor(4)))
        assertEquals(6, MpvHttpProxy.resolveCeiling(6, AdaptiveConnections.ceilingFor(6)))
        assertEquals(16, MpvHttpProxy.resolveCeiling(16, AdaptiveConnections.ceilingFor(16)))
        assertEquals(24, MpvHttpProxy.resolveCeiling(24, AdaptiveConnections.ceilingFor(24)))
        assertEquals(48, MpvHttpProxy.resolveCeiling(48, AdaptiveConnections.ceilingFor(48)))
        assertEquals(96, MpvHttpProxy.resolveCeiling(96, AdaptiveConnections.ceilingFor(96)))
        assertEquals(96, MpvHttpProxy.resolveCeiling(10_000, 10_000))
        // Unset ceiling (Playable built outside EpisodeCache.open) keeps the old
        // fallback of deriving from the effective count (48 stays 48).
        assertEquals(6, MpvHttpProxy.resolveCeiling(6, 0))
        assertEquals(48, MpvHttpProxy.resolveCeiling(48, 0))
    }

    // ── degrade ladder ────────────────────────────────────────────────────────────────────

    @Test
    fun degradeLadderTransitions() {
        val m = RangeDegradeStateMachine()
        assertEquals(RangeDegradeStateMachine.State.Normal, m.state)
        assertNull(m.activeLimitOverride)
        assertEquals(RangeDegradeStateMachine.State.Degraded, m.onRetriesExhausted())
        assertEquals(1, m.activeLimitOverride)
        // Degraded success keeps the open degraded (single connection) rather than recovering.
        assertEquals(RangeDegradeStateMachine.State.Degraded, m.onDegradedSuccess())
        assertEquals(RangeDegradeStateMachine.State.Degraded, m.onRetriesExhausted())
        assertEquals(RangeDegradeStateMachine.State.Failed, m.onDegradedFailure())
        // Even at the 96 ceiling the degraded override is still a single connection.
        val wide = AdaptiveConnections(ceiling = 96, startLimit = 96)
        assertEquals(96, wide.limit)
        assertEquals(1, m.activeLimitOverride)
        assertEquals(1, m.activeLimitOverride ?: wide.limit)
        m.reset()
        assertEquals(RangeDegradeStateMachine.State.Normal, m.state)
        assertNull(m.activeLimitOverride)
    }

    // ── default-enable policy ─────────────────────────────────────────────────────────────

    @Test
    fun policyDefaultsProgressiveAndClampsDeclared() {
        assertEquals(4 to 512 * 1024, ParallelRangePolicy.effective(MediaKind.Progressive, false, 0, 0, 0))
        assertEquals(24 to 1024 * 1024, ParallelRangePolicy.effective(MediaKind.Progressive, false, 24, 1024 * 1024, 100L shl 20))
        assertEquals(32 to 1024 * 1024, ParallelRangePolicy.effective(MediaKind.Progressive, false, 32, 1024 * 1024, 100L shl 20))
        assertEquals(48 to 1024 * 1024, ParallelRangePolicy.effective(MediaKind.Progressive, false, 48, 1024 * 1024, 100L shl 20))
        assertEquals(96 to 1024 * 1024, ParallelRangePolicy.effective(MediaKind.Progressive, false, 96, 1024 * 1024, 100L shl 20))
        assertEquals(96 to 1024 * 1024, ParallelRangePolicy.effective(MediaKind.Progressive, false, 10_000, 1024 * 1024, 100L shl 20))
        assertEquals(16 to 1024 * 1024, ParallelRangePolicy.effective(MediaKind.Progressive, false, 16, 1024 * 1024, 100L shl 20))
        assertEquals(6 to 256 * 1024, ParallelRangePolicy.effective(MediaKind.Progressive, false, 6, 256 * 1024, 100L shl 20))
    }

    @Test
    fun policyKeepsSmallFilesSingleConnection() {
        assertEquals(0, ParallelRangePolicy.effective(MediaKind.Progressive, false, 16, 0, 4L * 1024 * 1024).first)
        assertEquals(4, ParallelRangePolicy.effective(MediaKind.Progressive, false, 0, 0, 4L * 1024 * 1024 + 1).first)
    }

    @Test
    fun policyLeavesOtherKindsAndLiveUnchanged() {
        assertEquals(0 to 0, ParallelRangePolicy.effective(MediaKind.Hls, false, 0, 0, 0))
        // Declared HLS parallel Range (e.g. 咕噜 8 / 262144) passes through unchanged;
        // EpisodeCache.open must carry it onto the local-playlist Playable too.
        assertEquals(8 to 262144, ParallelRangePolicy.effective(MediaKind.Hls, false, 8, 262144, 0))
        assertEquals(6 to 128 * 1024, ParallelRangePolicy.effective(MediaKind.Dash, false, 6, 128 * 1024, 0))
        assertEquals(0 to 0, ParallelRangePolicy.effective(MediaKind.Progressive, true, 0, 0, 0))
        assertEquals(0 to 0, ParallelRangePolicy.effective(MediaKind.Rtsp, false, 0, 0, 0))
    }

    // ── ordered block scheduling / reassembly ─────────────────────────────────────────────

    private fun filledBlock(size: Int, value: Int) = ByteArray(size) { value.toByte() }

    @Test
    fun schedulingHandsOutAscendingGridRanges() {
        val buf = OrderedBlockBuffer(512 * 1024)
        buf.reset(0)
        val end = 64L * 1024 * 1024
        val r0 = buf.nextRangeToFetch(4, end)!!
        val r1 = buf.nextRangeToFetch(4, end)!!
        val r2 = buf.nextRangeToFetch(4, end)!!
        assertEquals(0L, r0.start)
        assertEquals(r0.end + 1, r1.start)
        assertEquals(r1.end + 1, r2.start)
    }

    @Test
    fun schedulingStopsAtPrefetchWindowUntilReadAdvances() {
        val buf = OrderedBlockBuffer(64 * 1024)
        buf.reset(0)
        val end = 64L * 1024 * 1024
        // Urgent at limit 1: only the target block may be in flight.
        assertTrue(buf.urgent)
        assertEquals(0L, buf.nextRangeToFetch(1, end)?.start)
        assertNull("urgent cap min(3, 1) = 1", buf.nextRangeToFetch(1, end))
        // First delivery lifts urgent; the 4 MiB floor window then governs:
        // 63 further 64 KiB blocks fit ahead of the advanced read position.
        buf.completeBlock(0, 64 * 1024 - 1, filledBlock(64 * 1024, 1))
        val out = ByteArray(64 * 1024)
        assertEquals(32 * 1024, buf.readInto(out, 0, 32 * 1024))
        assertFalse(buf.urgent)
        var handed = 0
        while (buf.nextRangeToFetch(1, end) != null) handed++
        assertEquals(63, handed)
        // Advancing into the (now complete) next block reopens the window by one.
        buf.completeBlock(64L * 1024, 128L * 1024 - 1, filledBlock(64 * 1024, 1))
        assertEquals(32 * 1024, buf.readInto(out, 0, 32 * 1024))
        assertFalse("next block was available, no urgent re-entry", buf.urgent)
        val next = buf.nextRangeToFetch(1, end)
        assertEquals(64L * 64 * 1024, next?.start)
    }

    @Test
    fun steadyStateHandsOutFull48OneMiBBlocksThenGateStops() {
        // Steady state (>= 64 MiB into the file) the grid step is the declared
        // 1 MiB block size; at 48 connections the 48 MiB prefetch cap and the
        // 48 MiB buffered+in-flight gate let all 48 workers fetch a full block.
        val buf = OrderedBlockBuffer(1024 * 1024)
        val steadyStart = 64L * 1024 * 1024
        buf.reset(steadyStart)
        val end = 512L * 1024 * 1024
        // Urgent first: target + two ahead, however wide the limit is.
        val urgentRanges = List(3) { buf.nextRangeToFetch(48, end)!! }
        assertNull("urgent cap is 3 in flight", buf.nextRangeToFetch(48, end))
        // First (partial) delivery lifts the cap; the remaining 45 slots fill
        // to 48 in flight at the gate.
        val firstPartial = SharedRangeBlockCache.PartialBlock(filledBlock(1024 * 1024, 1))
        buf.registerPartial(urgentRanges[0].start, urgentRanges[0].end, firstPartial)
        firstPartial.publish(64L * 1024)
        assertEquals(64 * 1024, buf.readInto(ByteArray(1024 * 1024), 0, 1024 * 1024))
        assertFalse(buf.urgent)
        val ranges = urgentRanges + List(45) { buf.nextRangeToFetch(48, end)!! }
        for ((i, r) in ranges.withIndex()) {
            assertEquals(steadyStart + i * 1024L * 1024, r.start)
            assertEquals("steady-state block is a full 1 MiB", 1024L * 1024, r.end - r.start + 1)
        }
        assertEquals(48, buf.inFlightBlocks)
        // The next block would break buffered+inFlight <= 48 MiB, so it waits.
        assertNull("49th 1 MiB block exceeds the 48 MiB memory gate", buf.nextRangeToFetch(48, end))
        // A declared 96 at 1 MiB blocks is held to the same ~48 in flight by the
        // memory gate (the gate, not the ceiling, is the backstop there).
        val wide = OrderedBlockBuffer(1024 * 1024)
        wide.reset(steadyStart)
        val wideFirst = List(3) { wide.nextRangeToFetch(96, end)!! }
        val widePartial = SharedRangeBlockCache.PartialBlock(filledBlock(1024 * 1024, 1))
        wide.registerPartial(wideFirst[0].start, wideFirst[0].end, widePartial)
        widePartial.publish(64L * 1024)
        wide.readInto(ByteArray(1024 * 1024), 0, 1024 * 1024)
        var handed = 3
        while (wide.nextRangeToFetch(96, end) != null) handed++
        assertEquals(48, handed)
        assertEquals(48, wide.inFlightBlocks)
    }

    @Test
    fun outOfOrderCompletionStillReadsInOrder() {
        val buf = OrderedBlockBuffer(512 * 1024)
        buf.reset(0)
        val end = 64L * 1024 * 1024
        val ranges = List(3) { buf.nextRangeToFetch(4, end)!! }
        // Complete in reverse order; reads must still come out 1,2,3.
        buf.completeBlock(ranges[2].start, ranges[2].end, filledBlock((ranges[2].end - ranges[2].start + 1).toInt(), 3))
        assertEquals(-1, buf.readInto(ByteArray(16), 0, 16))
        buf.completeBlock(ranges[0].start, ranges[0].end, filledBlock((ranges[0].end - ranges[0].start + 1).toInt(), 1))
        buf.completeBlock(ranges[1].start, ranges[1].end, filledBlock((ranges[1].end - ranges[1].start + 1).toInt(), 2))
        val total = ranges.sumOf { (it.end - it.start + 1).toInt() }
        val out = ByteArray(total)
        var read = 0
        while (read < total) {
            val n = buf.readInto(out, read, total - read)
            assertTrue(n > 0)
            read += n
        }
        val expected = ByteArray(total)
        var at = 0
        for ((i, r) in ranges.withIndex()) {
            val len = (r.end - r.start + 1).toInt()
            expected.fill((i + 1).toByte(), at, at + len)
            at += len
        }
        assertArrayEquals(expected, out)
        assertEquals(total.toLong(), buf.readPosition)
    }

    @Test
    fun seekResetAlignsToContainingBlock() {
        val buf = OrderedBlockBuffer(512 * 1024)
        buf.reset(100_000)
        val r = buf.nextRangeToFetch(4, 64L * 1024 * 1024)!!
        assertEquals(64L * 1024, r.start)
        buf.completeBlock(r.start, r.end, filledBlock((r.end - r.start + 1).toInt(), 7))
        val out = ByteArray(8)
        assertEquals(8, buf.readInto(out, 0, 8))
        assertEquals(100_008L, buf.readPosition)
    }

    // ── D1 stall restarts (fetcher seam: progress → StallException → refetch) ─────────────

    @Test
    fun stallThenRefetchSucceedsThroughFetcherSeam() {
        val policy = StallRestartPolicy()
        val fetches = AtomicInteger()
        val expected = ByteArray(8) { 7 }
        // First attempt reports progress, then goes silent past the stall threshold —
        // exactly what the watchdog sees before cancelling the Call.
        val fetcher: () -> ByteArray = {
            if (fetches.incrementAndGet() == 1) {
                val tracker = StallTracker(1_000L)
                tracker.onProgress(4L, 1_100L)
                assertFalse(tracker.isStalled(1_100L + StallTracker.STALL_THRESHOLD_MS - 1))
                assertTrue(tracker.isStalled(1_100L + StallTracker.STALL_THRESHOLD_MS))
                throw StallException("simulated watchdog cancel")
            }
            expected
        }
        val bytes = fetchWithStallRestarts(2, policy, fetch = fetcher)
        assertArrayEquals(expected, bytes)
        assertEquals("stall + refetch is exactly two requests", 2, fetches.get())
        assertEquals("success clears the consecutive-stall count", 0, policy.consecutiveStalls)
    }

    @Test
    fun stallRestartsDoNotConsumeTheFailureBudget() {
        val policy = StallRestartPolicy()
        val fetches = AtomicInteger()
        val script: () -> ByteArray = {
            when (fetches.incrementAndGet()) {
                1 -> throw StallException()
                2 -> throw IOException("boom")
                3 -> throw StallException()
                else -> ByteArray(4) { 1 }
            }
        }
        // One ordinary failure between two stalls still leaves an attempt for the success.
        assertArrayEquals(ByteArray(4) { 1 }, fetchWithStallRestarts(2, policy, fetch = script))
        assertEquals(4, fetches.get())

        val failing = AtomicInteger()
        try {
            fetchWithStallRestarts(2, StallRestartPolicy()) {
                when (failing.incrementAndGet()) {
                    1 -> throw StallException()
                    else -> throw IOException("boom")
                }
            }
            fail("two ordinary failures must exhaust the budget")
        } catch (expected: IOException) {
            assertFalse("ordinary exhaustion is not a stall", expected is StallException)
        }
        assertEquals("stall + 2 failures = 3 requests", 3, failing.get())
    }

    @Test
    fun threeConsecutiveStallsDegrade() {
        val policy = StallRestartPolicy()
        val fetches = AtomicInteger()
        try {
            fetchWithStallRestarts(2, policy) {
                fetches.incrementAndGet()
                throw StallException()
            }
            fail("consecutive stalls must throw")
        } catch (expected: StallException) {
            // The caller (fetchBlockWithDegrade) treats this exactly like exhausted retries.
        }
        assertEquals("the 3rd consecutive stall degrades instead of restarting", 3, fetches.get())
        assertEquals(3, policy.consecutiveStalls)
        val machine = RangeDegradeStateMachine()
        assertEquals(RangeDegradeStateMachine.State.Degraded, machine.onRetriesExhausted())
        assertEquals(1, machine.activeLimitOverride)
        assertEquals(300L, RangeDegradeStateMachine.DEGRADED_BACKOFF_MS)
        // Degraded success does not recover the open (batch-C semantics preserved).
        assertEquals(RangeDegradeStateMachine.State.Degraded, machine.onDegradedSuccess())
    }

    @Test
    fun perBlockStallRestartsExhaustToRetriesExhausted() {
        val policy = StallRestartPolicy()
        val fetches = AtomicInteger()
        try {
            fetchWithStallRestarts(2, policy) {
                fetches.incrementAndGet()
                // Another block succeeds concurrently, so the consecutive count never
                // reaches the degrade threshold — only the per-block cap can stop this.
                policy.onSuccess()
                throw StallException()
            }
            fail("per-block restart exhaustion must throw")
        } catch (expected: StallException) {
            // Treated as retries exhausted by the caller.
        }
        assertEquals(
            "initial fetch + ${StallRestartPolicy.MAX_STALL_RESTARTS_PER_BLOCK} restarts",
            1 + StallRestartPolicy.MAX_STALL_RESTARTS_PER_BLOCK, fetches.get(),
        )
        // Only the final stall is counted (each earlier one was cleared by the other
        // block's success), so the degrade came from the per-block cap, not the threshold.
        assertEquals(1, policy.consecutiveStalls)
        val machine = RangeDegradeStateMachine()
        assertEquals(RangeDegradeStateMachine.State.Degraded, machine.onRetriesExhausted())
    }

    @Test
    fun anyBlockSuccessClearsConsecutiveStalls() {
        val policy = StallRestartPolicy()
        assertFalse(policy.onStall())
        assertFalse(policy.onStall())
        policy.onSuccess()
        assertEquals(0, policy.consecutiveStalls)
        assertFalse(policy.onStall())
        assertFalse(policy.onStall())
        assertTrue("third consecutive stall reaches the degrade threshold", policy.onStall())
        policy.reset()
        assertEquals(0, policy.consecutiveStalls)
    }

    @Test
    fun degradedPhaseGetsFreshStallBudgetAfterConsecutiveDegrade() {
        val policy = StallRestartPolicy()
        // Normal phase: 3 consecutive stalls degrade, leaving the count at the threshold.
        try {
            fetchWithStallRestarts(2, policy) { throw StallException() }
            fail("consecutive stalls must throw")
        } catch (expected: StallException) {
        }
        assertEquals(3, policy.consecutiveStalls)
        // The degrade transition spends those stalls: the degraded retry restarts
        // through recoverable stalls instead of failing on the first one.
        policy.beginDegradedPhase()
        assertEquals(0, policy.consecutiveStalls)
        val fetches = AtomicInteger()
        val bytes = fetchWithStallRestarts(1, policy) {
            if (fetches.incrementAndGet() < 3) throw StallException()
            ByteArray(4) { 9 }
        }
        assertArrayEquals(ByteArray(4) { 9 }, bytes)
        assertEquals("two stalls then success inside the degraded phase", 3, fetches.get())
    }

    @Test
    fun totalStallsSurvivesSuccessAndDegradedPhaseButResetClearsIt() {
        val policy = StallRestartPolicy()
        assertEquals(0, policy.totalStalls)
        policy.onStall()
        policy.onStall()
        assertEquals(2, policy.totalStalls)
        // A success spends only the consecutive budget; the attempt total stands.
        policy.onSuccess()
        assertEquals(0, policy.consecutiveStalls)
        assertEquals("onSuccess must not roll the total back", 2, policy.totalStalls)
        policy.onStall()
        assertEquals(3, policy.totalStalls)
        // Entering the degraded phase likewise spends only the consecutive budget.
        policy.beginDegradedPhase()
        assertEquals(0, policy.consecutiveStalls)
        assertEquals("beginDegradedPhase must not roll the total back", 3, policy.totalStalls)
        policy.onStall()
        assertEquals(4, policy.totalStalls)
        // Only a fresh open (reset) zeroes the total.
        policy.reset()
        assertEquals(0, policy.totalStalls)
        assertEquals(0, policy.consecutiveStalls)
    }

    @Test
    fun totalStallsCountsEveryRecordedStallThroughFetchLoop() {
        val policy = StallRestartPolicy()
        val events = AtomicInteger()
        val fetches = AtomicInteger()
        val bytes = fetchWithStallRestarts(2, policy, onStallEvent = { events.incrementAndGet() }) {
            if (fetches.incrementAndGet() < 3) throw StallException()
            ByteArray(4) { 5 }
        }
        assertArrayEquals(ByteArray(4) { 5 }, bytes)
        assertEquals("two recorded stalls", 2, policy.totalStalls)
        assertEquals("the success cleared only the consecutive count", 0, policy.consecutiveStalls)
        assertEquals("onStallEvent fired once per recorded stall", 2, events.get())
    }

    @Test
    fun onStallEventDoesNotFireForDiscardedPostCloseStall() {
        val policy = StallRestartPolicy()
        val events = AtomicInteger()
        var active = true
        try {
            fetchWithStallRestarts(2, policy, isActive = { active }, onStallEvent = { events.incrementAndGet() }) {
                active = false
                throw StallException()
            }
            fail("the stalled fetch must surface")
        } catch (expected: StallException) {
        }
        assertEquals("a discarded stall records nothing and fires nothing", 0, events.get())
        assertEquals(0, policy.totalStalls)
    }

    @Test
    fun everDegradedTurnsTrueOnDegradeAndResetClearsIt() {
        val m = RangeDegradeStateMachine()
        assertFalse(m.everDegraded)
        assertEquals(RangeDegradeStateMachine.State.Degraded, m.onRetriesExhausted())
        assertTrue("entering Degraded sets everDegraded", m.everDegraded)
        // Staying degraded (success or another exhaustion) keeps the evidence.
        m.onDegradedSuccess()
        assertTrue(m.everDegraded)
        m.onRetriesExhausted()
        assertTrue(m.everDegraded)
        // Even the terminal failure keeps the fact this open degraded.
        m.onDegradedFailure()
        assertTrue(m.everDegraded)
        m.reset()
        assertFalse("reset clears everDegraded for the next open", m.everDegraded)
        assertEquals(RangeDegradeStateMachine.State.Normal, m.state)
    }

    @Test
    fun degradedPhaseExhaustsOnItsOwnConsecutiveThreshold() {
        val policy = StallRestartPolicy()
        repeat(3) { policy.onStall() }
        policy.beginDegradedPhase()
        val fetches = AtomicInteger()
        try {
            fetchWithStallRestarts(1, policy) {
                fetches.incrementAndGet()
                throw StallException()
            }
            fail("degraded phase must throw when its own budget is spent")
        } catch (expected: StallException) {
        }
        assertEquals("the degraded phase judges its own 3-stall run, not one leftover stall", 3, fetches.get())
    }

    @Test
    fun inactiveGuardStopsFetchesAndSkipsPolicyAccounting() {
        // Closed before the first attempt: no fetch is issued at all.
        val policy = StallRestartPolicy()
        val fetches = AtomicInteger()
        try {
            fetchWithStallRestarts(2, policy, isActive = { false }) {
                fetches.incrementAndGet()
                ByteArray(1)
            }
            fail("an inactive source must not fetch")
        } catch (expected: IOException) {
            assertFalse(expected is StallException)
        }
        assertEquals(0, fetches.get())

        // Close lands during a stalled fetch: the stall is not counted and no
        // restart is issued against the closed source.
        var active = true
        val stalledFetches = AtomicInteger()
        try {
            fetchWithStallRestarts(2, policy, isActive = { active }) {
                stalledFetches.incrementAndGet()
                active = false
                throw StallException()
            }
            fail("the stalled fetch must surface")
        } catch (expected: StallException) {
        }
        assertEquals(1, stalledFetches.get())
        assertEquals("a post-close stall must not pollute the next open's accounting", 0, policy.consecutiveStalls)
    }

    @Test
    fun inactiveGuardDiscardsLateSuccessWithoutClearingStalls() {
        val policy = StallRestartPolicy()
        policy.onStall()
        policy.onStall()
        var active = true
        try {
            fetchWithStallRestarts(2, policy, isActive = { active }) {
                active = false
                ByteArray(1)
            }
            fail("a success landing after close must be discarded")
        } catch (expected: IOException) {
            assertFalse(expected is StallException)
        }
        assertEquals("the discarded success must not clear the consecutive count", 2, policy.consecutiveStalls)
    }

    // ── D2 startup window + startLimit ────────────────────────────────────────────────────

    @Test
    fun startupWindowEvaluatesEvery500Ms() {
        val a = AdaptiveConnections()
        a.reset(1_000L)
        a.onBlockComplete(64 * 1024, 1_000, 1_000)
        assertEquals(4, a.limit)
        // 499 ms after the last evaluation: inside the window but not yet at 500 ms.
        assertEquals(4, a.onBlockComplete(64 * 1024, 1_000, 1_499))
        // 500 ms: the startup-window time trigger fires (low throughput grows the
        // limit multiplicatively inside the window, 4->6).
        assertEquals(6, a.onBlockComplete(64 * 1024, 1_000, 1_500))
    }

    @Test
    fun outsideStartupWindowRestores1000MsEvaluation() {
        val a = AdaptiveConnections()
        a.reset(0L)
        // First block lands past the 8 s window and anchors the evaluation clock.
        a.onBlockComplete(64 * 1024, 1_000, 9_000)
        assertEquals(4, a.limit)
        // 500 ms later must NOT evaluate outside the window...
        assertEquals(4, a.onBlockComplete(64 * 1024, 1_000, 9_500))
        // ...but 1000 ms does.
        assertEquals(5, a.onBlockComplete(64 * 1024, 1_000, 10_000))
    }

    @Test
    fun startupWindowBoundaryIsEightSecondsAfterReset() {
        val a = AdaptiveConnections()
        a.reset(0L)
        a.onBlockComplete(64 * 1024, 1_000, 7_500)
        // At 8_000 the window has closed: 500 ms since the anchor is not enough anymore.
        assertEquals(4, a.onBlockComplete(64 * 1024, 1_000, 8_000))
        assertEquals(5, a.onBlockComplete(64 * 1024, 1_000, 8_500))
    }

    @Test
    fun startLimitIsHonouredClampedAndRestoredOnReset() {
        assertEquals(8, AdaptiveConnections(ceiling = 8, startLimit = 8).limit)
        assertEquals(8, AdaptiveConnections(ceiling = 8, startLimit = 16).limit)
        assertEquals(3, AdaptiveConnections(ceiling = 8, startLimit = 3).limit)
        assertEquals("unset startLimit keeps the historic default start", 4, AdaptiveConnections(ceiling = 8, startLimit = 0).limit)
        assertEquals(2, AdaptiveConnections(ceiling = 2, startLimit = 8).limit)
        assertEquals(48, AdaptiveConnections(ceiling = 48, startLimit = 96).limit)
        assertEquals(96, AdaptiveConnections(ceiling = 96, startLimit = 96).limit)
        // initialLimit is the clamped start open() pushes as the rebuffer
        // line's init= beside ceil=: a low tier under a declared 48 reads
        // 4, an unset start reads the historic default, an over-ceiling
        // start reads the ceiling — never the raw startLimit.
        assertEquals(4, AdaptiveConnections(ceiling = 48, startLimit = 4).initialLimit)
        assertEquals(4, AdaptiveConnections(ceiling = 48, startLimit = 0).initialLimit)
        assertEquals(48, AdaptiveConnections(ceiling = 48, startLimit = 96).initialLimit)
        assertEquals(8, AdaptiveConnections(ceiling = AdaptiveConnections.UNDECLARED_CEILING, startLimit = 8).initialLimit)
        val a = AdaptiveConnections(ceiling = 8, startLimit = 8)
        a.reset(0L)
        // Batch H: inside the startup window a plentiful link sheds no lower
        // than the initial limit (8 stays 8, not the old quarter-shed to 6).
        assertEquals(8, feed(a, 1024 * 1024, 100, 8, startMs = 1_000))
        a.reset(5_000L)
        assertEquals("reset restores the startup limit", 8, a.limit)
        assertFalse(a.hasEma)
        // 48 tier: reset restores 48 and the window boundary counts from the
        // new resetAtMs — 7 s after the reset is still in-window (floor 48)
        // even though it is far past 8 s from construction, and 8.5 s after
        // the reset the window has closed and shed resumes (-1).
        val wide = AdaptiveConnections(ceiling = 48, startLimit = 48)
        wide.reset(0L)
        assertEquals(47, feed(wide, 1024 * 1024, 100, 8, startMs = 9_000))
        wide.reset(20_000L)
        assertEquals("reset restores the 48 startup limit", 48, wide.limit)
        assertFalse(wide.hasEma)
        assertEquals(48, feed(wide, 1024 * 1024, 100, 8, startMs = 27_000))
        assertEquals(47, feed(wide, 1024 * 1024, 100, 8, startMs = 28_500))
    }

    // ── batch H: in-window shed floor + watchdog time-driven grow ────────────────────────

    @Test
    fun ceiling48Start48HighEmaNeverChainShedsInWindow() {
        val a = AdaptiveConnections(ceiling = 48, startLimit = 48)
        a.reset(0L)
        // High EMA every evaluation inside the window: the old quarter-shed
        // chain 48→36→27→21→16→12→9→7 must not happen; floor = initialLimit.
        var atMs = 0L
        repeat(10) {
            assertEquals(48, feed(a, 1024 * 1024, 100, 8, startMs = atMs))
            atMs += 500L
        }
        // After the window shed resumes at the historic -1 per evaluation.
        assertEquals(47, feed(a, 1024 * 1024, 100, 8, startMs = 9_000))
        assertEquals(46, feed(a, 1024 * 1024, 100, 8, startMs = 10_000))
        // A limit that grew above initialLimit may shed back down to the
        // floor inside the window, never below it.
        val grown = AdaptiveConnections(ceiling = 96, startLimit = 4)
        grown.reset(0L)
        assertEquals(6, feed(grown, 64 * 1024, 1_000, 8, startMs = 0))
        assertEquals(5, feed(grown, 1024 * 1024, 100, 8, startMs = 500))
        assertEquals(4, feed(grown, 1024 * 1024, 100, 8, startMs = 1_000))
        assertEquals("floor is initialLimit=4", 4, feed(grown, 1024 * 1024, 100, 8, startMs = 1_500))
    }

    @Test
    fun lowStart4ClimbsLadderByBlocksAndByWatchdogWithoutBlocks() {
        // Block-driven ladder at the 48 ceiling, clamped there.
        val byBlocks = AdaptiveConnections(ceiling = 48, startLimit = 4)
        byBlocks.reset(0L)
        var atMs = 0L
        for (expected in listOf(6, 9, 14, 21, 32, 48, 48)) {
            assertEquals(expected, feed(byBlocks, 64 * 1024, 1_000, 8, startMs = atMs))
            atMs += 500L
        }
        // No block completes at all (large first block, slow connection): the
        // watchdog tick alone climbs the same ladder on the 500 ms cadence.
        val byWatchdog = AdaptiveConnections(ceiling = 48, startLimit = 4)
        byWatchdog.reset(0L)
        assertEquals(4, byWatchdog.onWatchdogTick(0L))
        assertEquals("not yet at the 500 ms evaluation interval", 4, byWatchdog.onWatchdogTick(499L))
        for ((tickMs, expected) in listOf(500L to 6, 1_000L to 9, 1_500L to 14, 2_000L to 21, 2_500L to 32, 3_000L to 48, 3_500L to 48)) {
            assertEquals("watchdog tick at $tickMs", expected, byWatchdog.onWatchdogTick(tickMs))
        }
        assertFalse("watchdog grow needs no EMA sample", byWatchdog.hasEma)
        // Outside the startup window the watchdog grows nothing.
        val late = AdaptiveConnections(ceiling = 48, startLimit = 4)
        late.reset(0L)
        assertEquals(4, late.onWatchdogTick(8_500L))
        assertEquals(4, late.onWatchdogTick(20_000L))
    }

    @Test
    fun watchdogWithFreshSampleEvaluatesEmaInsteadOfExtraGrow() {
        val a = AdaptiveConnections(ceiling = 48, startLimit = 4)
        a.reset(0L)
        // One mid-throughput sample (512 KiB/s, between the thresholds): the
        // due watchdog tick judges the EMA and holds — no unconditional grow.
        a.onBlockComplete(512 * 1024, 1_000, 0L)
        assertEquals(4, a.onWatchdogTick(499L))
        assertEquals("fresh mid EMA holds the limit", 4, a.onWatchdogTick(500L))
        // The sample is spent: the next due tick with no new sample grows.
        assertEquals(6, a.onWatchdogTick(1_000L))
        // A fresh sample again routes through EMA judgement, not a second grow.
        a.onBlockComplete(512 * 1024, 1_000, 1_000L)
        assertEquals("no double grow on a fresh sample", 6, a.onWatchdogTick(1_500L))
    }

    @Test
    fun watchdogWindowBoundaryCountsFromLatestReset() {
        val a = AdaptiveConnections(ceiling = 48, startLimit = 4)
        a.reset(0L)
        assertEquals(6, a.onWatchdogTick(500L))
        // Seek reopen: reset restores the low start, clears the EMA and
        // restarts the 8 s window from the new resetAtMs.
        a.reset(10_000L)
        assertEquals(4, a.limit)
        assertFalse(a.hasEma)
        assertEquals(4, a.onWatchdogTick(10_499L))
        assertEquals(6, a.onWatchdogTick(10_500L))
        // 8.5 s after the latest reset the window is closed: no more grow,
        // however long since the last evaluation.
        assertEquals(6, a.onWatchdogTick(18_500L))
    }

    @Test
    fun undeclaredCeiling8HighAndLowTiersBehaveConsistently() {
        val ceiling = AdaptiveConnections.ceilingFor(0)
        assertEquals(8, ceiling)
        // High/unknown-bitrate tier starts at the ceiling: in-window high EMA
        // holds 8 (floor), shed resumes only after the window.
        val high = AdaptiveConnections(ceiling = ceiling, startLimit = 8)
        high.reset(0L)
        assertEquals(8, feed(high, 1024 * 1024, 100, 8, startMs = 1_000))
        assertEquals(8, feed(high, 1024 * 1024, 100, 8, startMs = 2_000))
        assertEquals(7, feed(high, 1024 * 1024, 100, 8, startMs = 10_000))
        // Low-bitrate tier starts at 4: block ladder and watchdog ladder both
        // climb 4→6→8 and clamp at the undeclared ceiling; high EMA in-window
        // holds the floor of 4.
        val low = AdaptiveConnections(ceiling = ceiling, startLimit = 4)
        low.reset(0L)
        assertEquals(6, feed(low, 64 * 1024, 1_000, 8, startMs = 0))
        assertEquals(8, feed(low, 64 * 1024, 1_000, 8, startMs = 500))
        assertEquals("clamped at the undeclared ceiling", 8, feed(low, 64 * 1024, 1_000, 8, startMs = 1_000))
        val lowWatchdog = AdaptiveConnections(ceiling = ceiling, startLimit = 4)
        lowWatchdog.reset(0L)
        assertEquals(6, lowWatchdog.onWatchdogTick(500L))
        assertEquals(8, lowWatchdog.onWatchdogTick(1_000L))
        assertEquals(8, lowWatchdog.onWatchdogTick(1_500L))
        val lowHighEma = AdaptiveConnections(ceiling = ceiling, startLimit = 4)
        lowHighEma.reset(0L)
        assertEquals(4, feed(lowHighEma, 1024 * 1024, 100, 8, startMs = 1_000))
    }

    @Test
    fun degradedOverrideWinsOverLimitAndResetClearsItForNextOpen() {
        // Accepted calibre (batch H): within one open the degraded override=1
        // wins over adaptive.limit however high the limit climbs; a seek
        // reopen resets the degrade machine to Normal (no cross-open lock to
        // 1 connection) and the adaptive limit/EMA reset with it.
        val adaptive = AdaptiveConnections(ceiling = 48, startLimit = 4)
        adaptive.reset(0L)
        val degrade = RangeDegradeStateMachine()
        assertEquals(RangeDegradeStateMachine.State.Degraded, degrade.onRetriesExhausted())
        assertEquals(6, adaptive.onWatchdogTick(500L))
        assertEquals("override=1压过 adaptive.limit", 1, degrade.activeLimitOverride ?: adaptive.limit)
        degrade.reset()
        adaptive.reset(10_000L)
        assertEquals(RangeDegradeStateMachine.State.Normal, degrade.state)
        assertNull(degrade.activeLimitOverride)
        assertFalse(degrade.everDegraded)
        assertEquals(4, adaptive.limit)
        assertFalse(adaptive.hasEma)
    }

    // ── E1 sustained throughput meter ─────────────────────────────────────────────────────

    @Test
    fun meterWindowRollingPrunesExpiredSamples() {
        val meter = SustainedThroughputMeter()
        meter.reset(0L)
        meter.recordNetworkBytes(1_000L, 100L)
        meter.recordNetworkBytes(500L, 100L) // same millisecond merges
        assertEquals(1_500L, meter.snapshot(100L).windowBytes)
        // One millisecond before expiry the sample still counts...
        assertEquals(1_500L, meter.snapshot(2_099L).windowBytes)
        // ...at ts <= now - WINDOW_MS it is pruned (the eviction path).
        val expired = meter.snapshot(2_100L)
        assertEquals(0L, expired.windowBytes)
        assertEquals(0L, expired.bps)
        assertFalse(expired.sampleSufficient)
        // Reset clears the window and re-anchors the age.
        meter.recordNetworkBytes(2_000L, 2_200L)
        meter.reset(5_000L)
        assertEquals(0L, meter.snapshot(5_000L).windowBytes)
    }

    @Test
    fun meterWindowNotYetFullScalesByElapsedAge() {
        val meter = SustainedThroughputMeter()
        meter.reset(1_000L)
        meter.recordNetworkBytes(50_000L, 1_250L)
        // Age 250 ms < window: denominator is the elapsed age, not 2000.
        val early = meter.snapshot(1_250L)
        assertEquals(50_000L * 8_000L / 250L, early.bps)
        assertFalse("age < 500 ms is not a sufficient sample", early.sampleSufficient)
        // Age 500 ms: sufficient, still scaled by age.
        val at500 = meter.snapshot(1_500L)
        assertEquals(50_000L * 8_000L / 500L, at500.bps)
        assertTrue(at500.sampleSufficient)
        // Zero age: bps is 0 rather than a divide-by-zero.
        val fresh = SustainedThroughputMeter()
        fresh.reset(7_000L)
        fresh.recordNetworkBytes(1_000L, 7_000L)
        assertEquals(0L, fresh.snapshot(7_000L).bps)
    }

    @Test
    fun meterSampleInsufficientWhenWindowEmpty() {
        val meter = SustainedThroughputMeter()
        meter.reset(0L)
        val empty = meter.snapshot(600L)
        assertEquals(0L, empty.windowBytes)
        assertEquals(0L, empty.bps)
        assertFalse("an empty window is never sufficient, however old", empty.sampleSufficient)
    }

    @Test
    fun meterBurstThenCollapseFallsToSustainedRate() {
        val meter = SustainedThroughputMeter()
        meter.reset(0L)
        // Burst: 10 MB/s for the first second (1 MB every 100 ms).
        for (t in 100L..1_000L step 100L) meter.recordNetworkBytes(1_000_000L, t)
        assertEquals("burst reads 10 MB/s in bits", 80_000_000L, meter.snapshot(1_000L).bps)
        // Collapse: 0.5 MB/s from t=1100 on (50 kB every 100 ms).
        for (t in 1_100L..3_000L step 100L) meter.recordNetworkBytes(50_000L, t)
        // 2 s after the burst ended, every burst sample has expired from the
        // window: the reading is the collapsed rate, with no burst residue.
        val collapsed = meter.snapshot(3_000L)
        assertEquals(1_000_000L, collapsed.windowBytes)
        assertEquals("0.5 MB/s in bits", 4_000_000L, collapsed.bps)
        assertTrue(collapsed.bps < 80_000_000L / 10)
        for (t in 3_100L..4_000L step 100L) meter.recordNetworkBytes(50_000L, t)
        assertEquals(4_000_000L, meter.snapshot(4_000L).bps)
        assertTrue(collapsed.sampleSufficient)
    }

    @Test
    fun sustainedRateAggregatesAllWorkersWithoutScaling() {
        // The meter sums every worker's streamed bytes itself; unlike the
        // retired EMA estimate, no worker-count multiplier is applied.
        val meter = SustainedThroughputMeter()
        meter.reset(0L)
        meter.recordNetworkBytes(500_000L, 1_000L) // worker A
        meter.recordNetworkBytes(500_000L, 1_000L) // worker B, same millisecond
        assertEquals(8_000_000L, meter.snapshot(1_000L).bps)
    }

    @Test
    fun cacheHitAndJoinerExcludeNetworkBytesMetering() {
        val client = OkHttpClient()
        val cacheKey = "meter-hit-${System.nanoTime()}"
        val meter = SustainedThroughputMeter()
        meter.reset(0L)
        val ownerDeltas = mutableListOf<Long>()
        val fetcher: ((Long) -> Unit, (okhttp3.Call) -> Unit) -> ByteArray = { onProgress, _ ->
            onProgress(4L)
            onProgress(8L)
            ByteArray(8) { 5 }
        }
        val bytes = SharedRangeBlockCache.getForTest(
            client, "https://cdn/meter.mp4", emptyMap(), 0, 7, cacheKey,
            onProgress = null, onCallRegistered = null,
            onNetworkBytes = { delta -> ownerDeltas.add(delta); meter.recordNetworkBytes(delta, 1_000L) },
            fetcher = fetcher,
        )
        assertArrayEquals(ByteArray(8) { 5 }, bytes)
        assertEquals("owner meters per-chunk deltas", listOf(4L, 4L), ownerDeltas)
        assertEquals(8L, meter.snapshot(1_000L).windowBytes)

        // Hit path: the fetcher must not run and onNetworkBytes must not fire,
        // so hit bytes never enter the meter (exclusion by construction).
        val hitDeltas = mutableListOf<Long>()
        val hit = SharedRangeBlockCache.getForTest(
            client, "https://cdn/meter.mp4", emptyMap(), 0, 7, cacheKey,
            onProgress = null, onCallRegistered = null,
            onNetworkBytes = { hitDeltas.add(it) },
            fetcher = { _, _ -> fail("cache hit must not fetch"); ByteArray(0) },
        )
        assertArrayEquals(ByteArray(8) { 5 }, hit)
        assertTrue("cache hit meters no network bytes", hitDeltas.isEmpty())
        assertEquals("meter unchanged by the hit", 8L, meter.snapshot(1_000L).windowBytes)
    }

    @Test
    fun joinerDoesNotDoubleCountNetworkBytes() {
        val client = OkHttpClient()
        val cacheKey = "meter-join-${System.nanoTime()}"
        val release = CountDownLatch(1)
        val ownerProgressed = CountDownLatch(1)
        val ownerDeltas = java.util.concurrent.CopyOnWriteArrayList<Long>()
        val joinerDeltas = java.util.concurrent.CopyOnWriteArrayList<Long>()
        val fetcher: ((Long) -> Unit, (okhttp3.Call) -> Unit) -> ByteArray = { onProgress, _ ->
            onProgress(4L)
            ownerProgressed.countDown()
            if (!release.await(5, TimeUnit.SECONDS)) fail("fetch was never released")
            onProgress(8L)
            ByteArray(8) { 3 }
        }
        val owner = Thread {
            SharedRangeBlockCache.getForTest(
                client, "https://cdn/meter-join.mp4", emptyMap(), 0, 7, cacheKey,
                onProgress = null, onCallRegistered = null,
                onNetworkBytes = { ownerDeltas.add(it) }, fetcher = fetcher,
            )
        }.apply { start() }
        assertTrue(ownerProgressed.await(5, TimeUnit.SECONDS))
        val joiner = Thread {
            SharedRangeBlockCache.getForTest(
                client, "https://cdn/meter-join.mp4", emptyMap(), 0, 7, cacheKey,
                onProgress = null, onCallRegistered = null,
                onNetworkBytes = { joinerDeltas.add(it) }, fetcher = fetcher,
            )
        }.apply { start() }
        // Give the joiner a moment to attach to the in-flight fetch, then finish it.
        Thread.sleep(100)
        release.countDown()
        owner.join(5_000)
        joiner.join(5_000)
        assertEquals(listOf(4L, 4L), ownerDeltas.toList())
        assertTrue("joiner meters nothing: shared bytes count once", joinerDeltas.isEmpty())
    }

    // ── D3/D4 throughput probe + dlKbps reporting ─────────────────────────────────────────

    @Test
    fun dlKbpsAndProbeWrittenOnlyAfterMeterHasBytes() {
        val originalSink = StartupLog.logSink
        StartupLog.logSink = {}
        PlaybackThroughputProbe.reset()
        try {
            val trace = StartupLog.begin("dlkbps-test-vid", "test-plugin")
            val gen = trace.generation
            val meter = SustainedThroughputMeter()
            meter.reset(0L)
            // Empty window: nothing is written to the probe or the startup log
            // (dlKbps keeps its unset '-', never a fabricated 0).
            assertNull(ThroughputReporting.report(meter, 1_000L, gen, 2_000_000L))
            assertNull(StartupLog.current()?.dlKbps)
            assertEquals(0L, PlaybackThroughputProbe.generation)
            assertEquals(0L, PlaybackThroughputProbe.aggregateBps)
            assertFalse(PlaybackThroughputProbe.publishedSufficient)

            // 1 MB delivered over the first second: 8 Mbps sustained.
            meter.recordNetworkBytes(1_000_000L, 1_000L)
            val kbps = ThroughputReporting.report(meter, 1_000L, gen, 2_000_000L)
            assertEquals(8_000L, kbps)
            assertEquals(kbps, StartupLog.current()?.dlKbps)
            assertEquals(gen, PlaybackThroughputProbe.generation)
            assertEquals(8_000_000L, PlaybackThroughputProbe.aggregateBps)
            assertEquals(2_000_000L, PlaybackThroughputProbe.bitrateBps)
            assertTrue("age 1000 ms with bytes is sufficient", PlaybackThroughputProbe.publishedSufficient)
            StartupLog.clear(gen)
        } finally {
            StartupLog.logSink = originalSink
            PlaybackThroughputProbe.reset()
        }
    }

    @Test
    fun reportPublishesInsufficientSampleFlag() {
        val originalSink = StartupLog.logSink
        StartupLog.logSink = {}
        PlaybackThroughputProbe.reset()
        try {
            val gen = StartupLog.begin("insufficient-test-vid", "test-plugin").generation
            val meter = SustainedThroughputMeter()
            meter.reset(0L)
            meter.recordNetworkBytes(10_000L, 200L)
            // Bytes exist but the sample is only 200 ms old: the rate publishes
            // with sufficient=false so gate readers can discount it.
            val kbps = ThroughputReporting.report(meter, 200L, gen, 2_000_000L)
            assertEquals(10_000L * 8_000L / 200L / 1000L, kbps)
            assertFalse(PlaybackThroughputProbe.publishedSufficient)
            StartupLog.clear(gen)
        } finally {
            StartupLog.logSink = originalSink
            PlaybackThroughputProbe.reset()
        }
    }

    @Test
    fun staleGenerationReportWritesNothing() {
        val originalSink = StartupLog.logSink
        StartupLog.logSink = {}
        PlaybackThroughputProbe.reset()
        try {
            val trace = StartupLog.begin("stale-gen-test-vid", "test-plugin")
            val gen = trace.generation
            // The live attempt seeds its bitrate before any block lands.
            PlaybackThroughputProbe.update(gen, 0L, 2_000_000L)
            val meter = SustainedThroughputMeter()
            meter.reset(0L)
            meter.recordNetworkBytes(1_000_000L, 1_000L)
            // A superseded attempt's late report carries its own generation:
            // neither the probe nor dlKbps may move.
            assertNull(ThroughputReporting.report(meter, 1_000L, gen - 1, 8_000_000L))
            assertEquals(gen, PlaybackThroughputProbe.generation)
            assertEquals(0L, PlaybackThroughputProbe.aggregateBps)
            assertEquals("the live attempt's seeded bitrate survives", 2_000_000L, PlaybackThroughputProbe.bitrateBps)
            assertNull(StartupLog.current()?.dlKbps)
            // The live attempt's own report still lands.
            assertTrue(ThroughputReporting.report(meter, 1_000L, gen, 2_000_000L) != null)
            assertEquals(8_000_000L, PlaybackThroughputProbe.aggregateBps)
            StartupLog.clear(gen)
        } finally {
            StartupLog.logSink = originalSink
            PlaybackThroughputProbe.reset()
        }
    }

    @Test
    fun probeRejectsOlderGenerationUpdates() {
        PlaybackThroughputProbe.reset()
        try {
            PlaybackThroughputProbe.update(5L, 1_000L, 2_000L, sufficient = true)
            PlaybackThroughputProbe.update(4L, 9_999L, 9_999L, sufficient = false)
            assertEquals(5L, PlaybackThroughputProbe.generation)
            assertEquals(1_000L, PlaybackThroughputProbe.aggregateBps)
            assertEquals(2_000L, PlaybackThroughputProbe.bitrateBps)
            assertTrue(PlaybackThroughputProbe.publishedSufficient)
            // Same and newer generations still write.
            PlaybackThroughputProbe.update(5L, 3_000L, 2_000L, sufficient = false)
            assertEquals(3_000L, PlaybackThroughputProbe.aggregateBps)
            assertFalse(PlaybackThroughputProbe.publishedSufficient)
            PlaybackThroughputProbe.update(6L, 0L, 4_000L)
            assertEquals(6L, PlaybackThroughputProbe.generation)
            assertEquals(4_000L, PlaybackThroughputProbe.bitrateBps)
            assertFalse("a newer seed resets sufficiency", PlaybackThroughputProbe.publishedSufficient)
        } finally {
            PlaybackThroughputProbe.reset()
        }
    }

    // ── preload takeover: evidence re-attribution + D3 gate ───────────────────────────────
    // A source opened by the preload manager under the previous attempt keeps
    // loading for the new attempt without a fresh open, so its captured
    // generation is stale. These tests pin the takeover path: the preload-era
    // meter evidence becomes the new attempt's gate evidence (live probe read + adoption
    // publish), partial preloads on a weak link wait toward 3 s, and another
    // episode's preload can never be re-attributed.

    /** Test double for an open range source's takeover evidence (same pure rules as the real source). */
    private class FakeRangeSource(
        var capturedGeneration: Long,
        val sourceBitrateBps: Long,
        val meter: SustainedThroughputMeter,
        var nowMs: Long = 2_000L,
    ) : RangeThroughputEvidence {
        override fun takeoverAggregateBps(probeGeneration: Long, probeBitrateBps: Long): Long? =
            TakeoverAdoption.takeoverAggregateBps(
                capturedGeneration, probeGeneration, probeBitrateBps, sourceBitrateBps,
                meter.snapshot(nowMs),
            )

        override fun sustainedEvidence(probeGeneration: Long, probeBitrateBps: Long): SustainedSnapshot? {
            if (!isMeterSourceFor(probeGeneration, probeBitrateBps)) return null
            return meter.snapshot(nowMs).takeIf { it.windowBytes > 0L }
        }

        override fun isMeterSourceFor(probeGeneration: Long, probeBitrateBps: Long): Boolean =
            probeGeneration != 0L && sourceBitrateBps == probeBitrateBps && capturedGeneration <= probeGeneration
    }

    /** Meter reading 2_097_152 bps at t=2000 (the old weak link: 64 KiB/s x 4 workers). */
    private fun weakLinkMeter(): SustainedThroughputMeter =
        SustainedThroughputMeter().apply {
            reset(0L)
            recordNetworkBytes(524_288L, 2_000L) // 524288 * 8000 / 2000 = 2_097_152 bps
        }

    /** Meter reading 16_777_216 bps at t=2000 (the old strong link: 512 KiB/s x 4 workers). */
    private fun strongLinkMeter(): SustainedThroughputMeter =
        SustainedThroughputMeter().apply {
            reset(0L)
            recordNetworkBytes(4_194_304L, 2_000L) // 4194304 * 8000 / 2000 = 16_777_216 bps
        }

    @Test
    fun takeoverAdoptionDecisionRules() {
        // Captured under the previous attempt, probe not yet seeded: adopt (locally).
        assertTrue(TakeoverAdoption.shouldAdopt(3L, 4L, 3L, 9_000_000L, 4_000_000L))
        // Seeded with the same stream's bitrate: adopt.
        assertTrue(TakeoverAdoption.shouldAdopt(3L, 4L, 4L, 4_000_000L, 4_000_000L))
        // Seeded with another stream's bitrate (another episode's preload): never adopt.
        assertFalse(TakeoverAdoption.shouldAdopt(3L, 4L, 4L, 4_000_000L, 8_000_000L))
        // Same-generation capture needs no adoption; no live attempt adopts nothing.
        assertFalse(TakeoverAdoption.shouldAdopt(4L, 4L, 4L, 4_000_000L, 4_000_000L))
        assertFalse(TakeoverAdoption.shouldAdopt(3L, 0L, 0L, 4_000_000L, 4_000_000L))
        assertFalse(TakeoverAdoption.shouldAdopt(5L, 4L, 4L, 4_000_000L, 4_000_000L))
    }

    @Test
    fun takeoverEstimateUsesSustainedBpsWithoutWorkerScaling() {
        // The meter already aggregates every worker, so the snapshot bps is
        // taken as-is — no worker-count multiplier, no floor-at-one fudge.
        val snapshot = SustainedSnapshot(bps = 123_456L, sampleSufficient = true, windowBytes = 1_000L)
        assertEquals(123_456L, TakeoverAdoption.takeoverAggregateBps(3L, 4L, 4_000_000L, 4_000_000L, snapshot))
        assertNull(TakeoverAdoption.takeoverAggregateBps(3L, 4L, 4_000_000L, 4_000_000L, null))
        assertNull(
            "an empty window offers no evidence",
            TakeoverAdoption.takeoverAggregateBps(3L, 4L, 4_000_000L, 4_000_000L, SustainedSnapshot(0L, false, 0L)),
        )
        assertNull("same-generation sources report through the normal path", TakeoverAdoption.takeoverAggregateBps(4L, 4L, 4_000_000L, 4_000_000L, snapshot))
        assertNull(TakeoverAdoption.takeoverAggregateBps(3L, 4L, 4_000_000L, 8_000_000L, snapshot))
    }

    @Test
    fun takeoverSeesPartialPreloadEvidence() {
        val originalSink = StartupLog.logSink
        StartupLog.logSink = {}
        PlaybackThroughputProbe.reset()
        // The preload source: opened under the previous attempt, meter fed by preload bytes.
        val source = FakeRangeSource(capturedGeneration = 0L, sourceBitrateBps = 4_000_000L, meter = weakLinkMeter())
        OpenRangeSources.register(source)
        try {
            val trace = StartupLog.begin("takeover-gate-vid", "test-plugin")
            val gen = trace.generation
            source.capturedGeneration = gen - 1
            // PlayerSession seeds the new attempt before prepare: aggregate 0, this stream's bitrate.
            PlaybackThroughputProbe.update(gen, 0L, 4_000_000L)
            assertEquals("nothing published yet", 0L, PlaybackThroughputProbe.publishedAggregateBps)
            // The synchronous read still sees the preload-era sustained rate
            // from the live meter: 2_097_152 bps against a 4 Mbps stream. The
            // evidence now feeds the logs only; it no longer gates the start.
            assertTrue("the taken-over source is this generation's meter source", PlaybackThroughputProbe.meterActive)
            assertEquals(2_097L, PlaybackThroughputProbe.sustainedKbpsFor(gen))
            val throughput = PlaybackThroughputProbe.aggregateBps.takeIf { it > 0L }
            assertEquals(2_097_152L, throughput)
            StartupLog.clear(gen)
        } finally {
            OpenRangeSources.unregister(source)
            StartupLog.logSink = originalSink
            PlaybackThroughputProbe.reset()
        }
    }

    @Test
    fun takeoverSeesStrongPreloadEvidence() {
        val originalSink = StartupLog.logSink
        StartupLog.logSink = {}
        PlaybackThroughputProbe.reset()
        val source = FakeRangeSource(capturedGeneration = 0L, sourceBitrateBps = 4_000_000L, meter = strongLinkMeter())
        OpenRangeSources.register(source)
        try {
            val gen = StartupLog.begin("takeover-strong-vid", "test-plugin").generation
            source.capturedGeneration = gen - 1
            PlaybackThroughputProbe.update(gen, 0L, 4_000_000L)
            val throughput = PlaybackThroughputProbe.aggregateBps.takeIf { it > 0L }
            // 16.7 Mbps against a 4 Mbps stream, visible synchronously for the logs.
            assertEquals(16_777_216L, throughput)
            StartupLog.clear(gen)
        } finally {
            OpenRangeSources.unregister(source)
            StartupLog.logSink = originalSink
            PlaybackThroughputProbe.reset()
        }
    }

    @Test
    fun takeoverAdoptionPublishesProbeAndDlKbps() {
        val originalSink = StartupLog.logSink
        StartupLog.logSink = {}
        PlaybackThroughputProbe.reset()
        try {
            val gen = StartupLog.begin("takeover-publish-vid", "test-plugin").generation
            val captured = gen - 1
            val meter = weakLinkMeter()
            PlaybackThroughputProbe.update(gen, 0L, 4_000_000L)
            // Before adoption the captured generation is stale: nothing publishes
            // (the pre-fix behaviour that left dlKbps "-" and the gate blind).
            assertNull(ThroughputReporting.report(meter, 2_000L, captured, 4_000_000L))
            assertNull(StartupLog.current()?.dlKbps)
            // Adoption re-attributes the open; the same report now lands under the
            // live generation and records dlKbps before the first frame.
            assertTrue(
                TakeoverAdoption.shouldAdopt(captured, gen, PlaybackThroughputProbe.generation, PlaybackThroughputProbe.bitrateBps, 4_000_000L),
            )
            val kbps = ThroughputReporting.report(meter, 2_000L, gen, 4_000_000L)
            assertEquals(2_097L, kbps)
            assertEquals(kbps, StartupLog.current()?.dlKbps)
            assertEquals(2_097_152L, PlaybackThroughputProbe.publishedAggregateBps)
            assertEquals(2_097_152L, PlaybackThroughputProbe.aggregateBps)
            assertTrue(PlaybackThroughputProbe.publishedSufficient)
            StartupLog.clear(gen)
        } finally {
            StartupLog.logSink = originalSink
            PlaybackThroughputProbe.reset()
        }
    }

    @Test
    fun wrongBitratePreloadCannotAdoptOrPublish() {
        val originalSink = StartupLog.logSink
        StartupLog.logSink = {}
        PlaybackThroughputProbe.reset()
        // Another episode's preload: same weak link, different stream bitrate.
        val source = FakeRangeSource(capturedGeneration = 0L, sourceBitrateBps = 8_000_000L, meter = weakLinkMeter())
        OpenRangeSources.register(source)
        try {
            val gen = StartupLog.begin("takeover-wrong-vid", "test-plugin").generation
            source.capturedGeneration = gen - 1
            PlaybackThroughputProbe.update(gen, 0L, 4_000_000L)
            assertFalse(
                TakeoverAdoption.shouldAdopt(gen - 1, gen, PlaybackThroughputProbe.generation, PlaybackThroughputProbe.bitrateBps, 8_000_000L),
            )
            assertEquals("no fallback evidence from another episode's preload", 0L, PlaybackThroughputProbe.aggregateBps)
            assertFalse("another episode's preload is not this generation's meter source", PlaybackThroughputProbe.meterActive)
            assertNull(PlaybackThroughputProbe.sustainedKbpsFor(gen))
            // Even a report stamped with the live generation is refused on bitrate mismatch.
            assertNull(ThroughputReporting.report(source.meter, 2_000L, gen, 8_000_000L))
            assertEquals(0L, PlaybackThroughputProbe.publishedAggregateBps)
            assertEquals(4_000_000L, PlaybackThroughputProbe.bitrateBps)
            assertNull(StartupLog.current()?.dlKbps)
            StartupLog.clear(gen)
        } finally {
            OpenRangeSources.unregister(source)
            StartupLog.logSink = originalSink
            PlaybackThroughputProbe.reset()
        }
    }

    @Test
    fun seedDoesNotEraseSameGenerationMeasurement() {
        PlaybackThroughputProbe.reset()
        try {
            // A taken-over source publishes during the resolve window; play()'s
            // seed for the same generation must keep the measurement — rate
            // and sufficiency flag alike (the seed carries sufficient=false).
            PlaybackThroughputProbe.update(7L, 2_097_152L, 4_000_000L, sufficient = true)
            PlaybackThroughputProbe.update(7L, 0L, 4_000_000L)
            assertEquals(2_097_152L, PlaybackThroughputProbe.publishedAggregateBps)
            assertEquals(2_097_152L, PlaybackThroughputProbe.aggregateBps)
            assertTrue("the seed must not clear the published sufficiency", PlaybackThroughputProbe.publishedSufficient)
            // A newer generation's seed still resets: no cross-attempt carryover.
            PlaybackThroughputProbe.update(8L, 0L, 6_000_000L)
            assertEquals(0L, PlaybackThroughputProbe.publishedAggregateBps)
            assertEquals(0L, PlaybackThroughputProbe.aggregateBps)
            assertEquals(6_000_000L, PlaybackThroughputProbe.bitrateBps)
            assertFalse(PlaybackThroughputProbe.publishedSufficient)
        } finally {
            PlaybackThroughputProbe.reset()
        }
    }

    @Test
    fun liveMeterPreferredOverStalePublishedValue() {
        val originalSink = StartupLog.logSink
        StartupLog.logSink = {}
        PlaybackThroughputProbe.reset()
        // Same-generation source whose live window reads the weak rate.
        val source = FakeRangeSource(capturedGeneration = 0L, sourceBitrateBps = 4_000_000L, meter = weakLinkMeter())
        OpenRangeSources.register(source)
        try {
            val gen = StartupLog.begin("live-meter-vid", "test-plugin").generation
            source.capturedGeneration = gen
            // A stale, flattering published value (e.g. from an early burst).
            PlaybackThroughputProbe.update(gen, 9_999_999L, 4_000_000L, sufficient = true)
            assertTrue(PlaybackThroughputProbe.meterActive)
            // The live meter wins over the published value...
            assertEquals(2_097_152L, PlaybackThroughputProbe.aggregateBps)
            assertEquals(2_097L, PlaybackThroughputProbe.sustainedKbpsFor(gen))
            assertNull("other generations have no live reading", PlaybackThroughputProbe.sustainedKbpsFor(gen + 1))
            // ...until its window empties (collapse with no bytes for >2 s):
            // sustainedKbpsFor reports unmeasured (null), while aggregateBps
            // falls back to the published value.
            source.nowMs = 4_001L
            assertNull(PlaybackThroughputProbe.sustainedKbpsFor(gen))
            assertEquals(9_999_999L, PlaybackThroughputProbe.aggregateBps)
            assertTrue("the source still meters for this generation", PlaybackThroughputProbe.meterActive)
            StartupLog.clear(gen)
        } finally {
            OpenRangeSources.unregister(source)
            StartupLog.logSink = originalSink
            PlaybackThroughputProbe.reset()
        }
    }

    @Test
    fun consumedBlocksFreeBufferCapacity() {
        val buf = OrderedBlockBuffer(64 * 1024)
        buf.reset(0)
        val end = 64L * 1024 * 1024
        val r0 = buf.nextRangeToFetch(1, end)!!
        buf.completeBlock(r0.start, r0.end, filledBlock(64 * 1024, 1))
        val out = ByteArray(64 * 1024)
        buf.readInto(out, 0, out.size)
        assertTrue(buf.freedBlockOnLastRead)
        assertEquals(-1, buf.readInto(out, 0, 1))
    }

    // ── urgent target-first + streamed partial release ────────────────────────────────

    private fun patternBlock(size: Int, seed: Int = 0) = ByteArray(size) { ((it + seed) % 251).toByte() }

    @Test
    fun urgentCapsInFlightAtThreeAndFirstDeliveryReleases() {
        val buf = OrderedBlockBuffer(1024 * 1024)
        val start = 64L * 1024 * 1024
        val end = 512L * 1024 * 1024
        buf.reset(start, end)
        assertTrue(buf.urgent)
        val ranges = List(3) { buf.nextRangeToFetch(12, end)!! }
        assertEquals(start, ranges[0].start)
        assertNull("target + two ahead only, lim=12 notwithstanding", buf.nextRangeToFetch(12, end))
        // A partial first delivery (64 KiB) already lifts the cap.
        val partial = SharedRangeBlockCache.PartialBlock(patternBlock(1024 * 1024))
        buf.registerPartial(ranges[0].start, ranges[0].end, partial)
        partial.publish(64L * 1024)
        assertEquals(64 * 1024, buf.readInto(ByteArray(1024 * 1024), 0, 1024 * 1024))
        assertFalse("first delivery lifts urgent", buf.urgent)
        repeat(9) { assertTrue(buf.nextRangeToFetch(12, end) != null) }
        assertEquals(12, buf.inFlightBlocks)
    }

    @Test
    fun boundedIndexReadIsUrgentThenReleasesForNextIndexRead() {
        // moov/tail reopen: bounded end, same urgent cap; after first delivery
        // the cap is gone so a following index read is not held behind it.
        val buf = OrderedBlockBuffer(1024 * 1024)
        val start = 64L * 1024 * 1024
        val end = start + 16L * 1024 * 1024 - 1
        buf.reset(start, end)
        val ranges = List(3) { buf.nextRangeToFetch(12, end)!! }
        assertNull(buf.nextRangeToFetch(12, end))
        buf.completeBlock(ranges[0].start, ranges[0].end, filledBlock(1024 * 1024, 1))
        assertEquals(8, buf.readInto(ByteArray(8), 0, 8))
        assertFalse(buf.urgent)
        assertTrue("prefetch/index window reopens after first delivery", buf.nextRangeToFetch(12, end) != null)
    }

    @Test
    fun readAdvancingIntoUnavailableBlockReentersUrgent() {
        val buf = OrderedBlockBuffer(1024 * 1024)
        val start = 64L * 1024 * 1024
        val end = 512L * 1024 * 1024
        buf.reset(start, end)
        val ranges = List(3) { buf.nextRangeToFetch(12, end)!! }
        buf.completeBlock(ranges[0].start, ranges[0].end, filledBlock(1024 * 1024, 1))
        // Consume the whole first block: read position lands on the second
        // block, which has not landed — urgent again, cap back to 3 total.
        assertEquals(1024 * 1024, buf.readInto(ByteArray(1024 * 1024), 0, 1024 * 1024))
        assertTrue("advancing into an unavailable block re-enters urgent", buf.urgent)
        assertTrue(buf.nextRangeToFetch(12, end) != null)
        assertNull("cap is 3 in flight again", buf.nextRangeToFetch(12, end))
        buf.completeBlock(ranges[1].start, ranges[1].end, filledBlock(1024 * 1024, 2))
        assertEquals(1, buf.readInto(ByteArray(1), 0, 1))
        assertFalse(buf.urgent)
        assertTrue(buf.nextRangeToFetch(12, end) != null)
    }

    @Test
    fun partialReleaseWaitsFor64KiBThenDeliversInOrder() {
        val buf = OrderedBlockBuffer(1024 * 1024)
        val start = 64L * 1024 * 1024
        val end = 512L * 1024 * 1024
        buf.reset(start, end)
        val range = buf.nextRangeToFetch(4, end)!!
        val bytes = patternBlock(1024 * 1024)
        val partial = SharedRangeBlockCache.PartialBlock(bytes)
        buf.registerPartial(range.start, range.end, partial)
        partial.publish(32L * 1024)
        assertFalse("32 KiB published is below the 64 KiB threshold", buf.canRead(1024 * 1024, end))
        assertEquals(-1, buf.readInto(ByteArray(1024 * 1024), 0, 1024 * 1024))
        assertEquals(start, buf.readPosition)
        partial.publish(64L * 1024)
        assertTrue(buf.canRead(1024 * 1024, end))
        val out = ByteArray(1024 * 1024)
        assertEquals("delivers min(length, available)", 64 * 1024, buf.readInto(out, 0, out.size))
        assertArrayEquals(bytes.copyOfRange(0, 64 * 1024), out.copyOfRange(0, 64 * 1024))
        // Next slice also waits for a full 64 KiB past the read offset.
        partial.publish(96L * 1024)
        assertFalse(buf.canRead(1024 * 1024, end))
        partial.publish(128L * 1024)
        assertEquals(64 * 1024, buf.readInto(out, 64 * 1024, out.size - 64 * 1024))
        assertArrayEquals(bytes.copyOfRange(0, 128 * 1024), out.copyOfRange(0, 128 * 1024))
        // Small index-style read releases at its own length, not 64 KiB.
        partial.publish(128L * 1024 + 8 * 1024)
        assertTrue(buf.canRead(8 * 1024, end))
        assertEquals(8 * 1024, buf.readInto(out, 128 * 1024, 8 * 1024))
    }

    @Test
    fun partialReleaseAtEofBelowThreshold() {
        val buf = OrderedBlockBuffer(1024 * 1024)
        val start = 64L * 1024 * 1024
        val end = start + 40L * 1024 - 1 // tail block: only 40 KiB exist
        buf.reset(start, end)
        val range = buf.nextRangeToFetch(4, end)!!
        assertEquals(end, range.end)
        val partial = SharedRangeBlockCache.PartialBlock(patternBlock(40 * 1024))
        buf.registerPartial(range.start, range.end, partial)
        partial.publish(20L * 1024)
        assertFalse(buf.canRead(1024 * 1024, end))
        partial.publish(40L * 1024)
        assertTrue("EOF remainder releases below 64 KiB", buf.canRead(1024 * 1024, end))
        assertEquals(40 * 1024, buf.readInto(ByteArray(1024 * 1024), 0, 1024 * 1024))
    }

    @Test
    fun completeBlockReplacingPartialDoesNotDoubleCount() {
        val buf = OrderedBlockBuffer(1024 * 1024)
        val start = 64L * 1024 * 1024
        val end = 512L * 1024 * 1024
        buf.reset(start, end)
        val range = buf.nextRangeToFetch(4, end)!!
        val bytes = patternBlock(1024 * 1024)
        val partial = SharedRangeBlockCache.PartialBlock(bytes)
        buf.registerPartial(range.start, range.end, partial)
        partial.publish(512L * 1024)
        assertEquals(1024L * 1024, buf.inFlightBytes)
        assertEquals("partial bytes are not also buffered", 0L, buf.bufferedBytes)
        assertEquals(1, buf.inFlightBlocks)
        buf.completeBlock(range.start, range.end, bytes)
        assertEquals(0L, buf.inFlightBytes)
        assertEquals(1024L * 1024, buf.bufferedBytes)
        assertEquals(0, buf.inFlightBlocks)
        assertEquals(1024 * 1024, buf.readInto(ByteArray(1024 * 1024), 0, 1024 * 1024))
        assertEquals(0L, buf.bufferedBytes)
    }

    @Test
    fun partialFailureRetryResumesFromDeliveredOffset() {
        val buf = OrderedBlockBuffer(1024 * 1024)
        val start = 64L * 1024 * 1024
        val end = 512L * 1024 * 1024
        buf.reset(start, end)
        val range = buf.nextRangeToFetch(4, end)!!
        val bytes = patternBlock(1024 * 1024)
        val delivered = ByteArray(1024 * 1024)
        var deliveredCount = 0
        val fetches = AtomicInteger()
        // Same retry loop the worker uses: attempt 1 publishes 64 KiB, the
        // reader takes 64 KiB, then the fetch fails; attempt 2 re-registers a
        // fresh partial for the same range and must resume byte-identically
        // from the delivered offset instead of rewinding or failing the open.
        val result = fetchWithStallRestarts(2, StallRestartPolicy()) {
            if (fetches.incrementAndGet() == 1) {
                val partial = SharedRangeBlockCache.PartialBlock(bytes.copyOf())
                buf.registerPartial(range.start, range.end, partial)
                partial.publish(64L * 1024)
                val n = buf.readInto(delivered, 0, delivered.size)
                assertEquals(64 * 1024, n)
                deliveredCount += n
                partial.fail(IOException("boom"))
                throw IOException("boom")
            }
            val partial = SharedRangeBlockCache.PartialBlock(bytes.copyOf())
            buf.registerPartial(range.start, range.end, partial)
            partial.publish(64L * 1024)
            assertFalse("retry has not yet reached the delivered offset", buf.canRead(1024 * 1024, end))
            partial.publish(128L * 1024)
            val n = buf.readInto(delivered, deliveredCount, delivered.size - deliveredCount)
            assertEquals(64 * 1024, n)
            deliveredCount += n
            bytes
        }
        assertEquals(2, fetches.get())
        buf.completeBlock(range.start, range.end, result)
        val rest = buf.readInto(delivered, deliveredCount, delivered.size - deliveredCount)
        assertEquals(1024 * 1024 - 128 * 1024, rest)
        assertArrayEquals("concatenated delivery is byte-identical", bytes, delivered)
    }

    @Test
    fun terminalAbandonDropsPartialAndAccounting() {
        val buf = OrderedBlockBuffer(1024 * 1024)
        val start = 64L * 1024 * 1024
        val end = 512L * 1024 * 1024
        buf.reset(start, end)
        val range = buf.nextRangeToFetch(4, end)!!
        val partial = SharedRangeBlockCache.PartialBlock(patternBlock(1024 * 1024))
        buf.registerPartial(range.start, range.end, partial)
        partial.publish(128L * 1024)
        assertEquals(64 * 1024, buf.readInto(ByteArray(64 * 1024), 0, 64 * 1024))
        buf.abandonBlock(range.start, range.end)
        assertEquals(0L, buf.inFlightBytes)
        assertEquals(0, buf.inFlightBlocks)
        assertFalse("no stale partial delivery after terminal failure", buf.canRead(1024 * 1024, end))
        assertEquals(-1, buf.readInto(ByteArray(16), 0, 16))
    }

    @Test
    fun consecutiveSeekReleasesOldPrefetchInterests() {
        val buf = OrderedBlockBuffer(1024 * 1024)
        val end = 512L * 1024 * 1024
        val interests = mutableListOf<SharedRangeBlockCache.FetchInterest>()
        var at = 64L * 1024 * 1024
        repeat(5) {
            buf.reset(at, end)
            assertTrue(buf.urgent)
            assertEquals(0, buf.inFlightBlocks)
            val ranges = List(3) { buf.nextRangeToFetch(12, end)!! }
            assertEquals(at, ranges[0].start)
            for (r in ranges) {
                val flight = SharedRangeBlockCache.InFlightFetch("https://cdn/x.mp4", emptyMap(), r.start, r.end)
                val interest = flight.acquire()
                interests += interest
                buf.registerPartial(r.start, r.end, interest.partial, interest)
            }
            at += 8L * 1024 * 1024 // next seek target
        }
        buf.reset(at, end)
        assertTrue("every superseded generation released its interests",
            interests.all { it.isReleased })
        assertEquals(0, buf.inFlightBlocks)
        assertEquals(at, buf.nextRangeToFetch(12, end)?.start)
    }

    @Test
    fun seekReleaseDoesNotKillSharedFetchWithRemainingInterest() {
        val client = OkHttpClient()
        val cacheKey = "urgent-seek-${System.nanoTime()}"
        val buf = OrderedBlockBuffer(1024 * 1024)
        val start = 64L * 1024 * 1024
        val end = start + 1024L * 1024 - 1
        buf.reset(start, end)
        val range = buf.nextRangeToFetch(4, end)!!
        val releaseOwner = CountDownLatch(1)
        val ownerStarted = CountDownLatch(1)
        val expected = patternBlock(1024 * 1024)
        val fetcher: ((Long) -> Unit, (okhttp3.Call) -> Unit) -> ByteArray = { onProgress, _ ->
            onProgress(64L * 1024)
            ownerStarted.countDown()
            if (!releaseOwner.await(5, TimeUnit.SECONDS)) fail("owner never released")
            onProgress(1024L * 1024)
            expected
        }
        var ownerResult: ByteArray? = null
        val owner = Thread {
            ownerResult = SharedRangeBlockCache.getForTest(
                client, "https://cdn/seek.mp4", emptyMap(), range.start, range.end, cacheKey,
                onProgress = null, onCallRegistered = null, fetcher = fetcher,
            )
        }.apply { start() }
        assertTrue(ownerStarted.await(5, TimeUnit.SECONDS))
        // Joiner = this open's prefetch interest, registered in the buffer.
        var joinerError: Throwable? = null
        val joiner = Thread {
            try {
                SharedRangeBlockCache.getForTest(
                    client, "https://cdn/seek.mp4", emptyMap(), range.start, range.end, cacheKey,
                    onProgress = null, onCallRegistered = null,
                    onInterest = { interest ->
                        synchronized(buf) { buf.registerPartial(range.start, range.end, interest.partial, interest) }
                    },
                    fetcher = fetcher,
                )
            } catch (t: Throwable) {
                joinerError = t
            }
        }.apply { start() }
        Thread.sleep(150)
        // Seek: reset releases only our interest; the joiner unblocks promptly
        // while the shared fetch keeps running for the owner.
        synchronized(buf) { buf.reset(start + 8L * 1024 * 1024, end + 8L * 1024 * 1024) }
        joiner.join(5_000)
        assertFalse("joiner must unblock on seek release", joiner.isAlive)
        assertTrue(joinerError is IOException)
        releaseOwner.countDown()
        owner.join(5_000)
        assertArrayEquals(expected, ownerResult)
    }

    @Test
    fun readThroughPartialThenCompleteDoesNotCreatePhantomBufferedBytes() {
        // The 64 KiB startup block is exactly one release slice: the reader
        // commonly consumes it whole from the partial before the worker's
        // completeBlock lands. That later completion must not re-buffer the
        // consumed block (phantom bufferedBytes behind the read position
        // accumulated to the 48 MiB gate and stalled playback permanently).
        val buf = OrderedBlockBuffer(64 * 1024)
        val end = 512L * 1024 * 1024
        buf.reset(0, end)
        val range = buf.nextRangeToFetch(4, end)!!
        assertEquals(64L * 1024, range.end - range.start + 1)
        val bytes = patternBlock(64 * 1024)
        val flight = SharedRangeBlockCache.InFlightFetch("https://cdn/x.mp4", emptyMap(), range.start, range.end)
        val interest = flight.acquire()
        buf.registerPartial(range.start, range.end, interest.partial, interest)
        // Publish the whole block into the partial, as the streaming fetch does.
        System.arraycopy(bytes, 0, interest.partial.buffer, 0, bytes.size)
        interest.partial.publish(bytes.size.toLong())
        val out = ByteArray(64 * 1024)
        assertEquals(64 * 1024, buf.readInto(out, 0, out.size))
        assertArrayEquals(bytes, out)
        assertTrue("read-through releases our fetch interest", interest.isReleased)
        assertEquals("read-through settles the in-flight reservation", 0L, buf.inFlightBytes)
        assertEquals(0, buf.inFlightBlocks)
        assertEquals(0L, buf.bufferedBytes)
        // Worker completes after the read-through: dropped, not re-buffered.
        buf.completeBlock(range.start, range.end, bytes)
        assertEquals("no phantom buffered bytes", 0L, buf.bufferedBytes)
        assertEquals(0L, buf.inFlightBytes)
        assertEquals(0, buf.inFlightBlocks)
        // A late abandon for the same consumed range must not steal the
        // next block's reservation either.
        val next = buf.nextRangeToFetch(4, end)!!
        assertEquals(range.end + 1, next.start)
        assertEquals(1, buf.inFlightBlocks)
        buf.abandonBlock(range.start, range.end)
        assertEquals("late abandon steals nothing", 1, buf.inFlightBlocks)
        assertEquals(next.end - next.start + 1, buf.inFlightBytes)
    }

    @Test
    fun repeatedReadThroughPartialsNeverAccumulateTowardBufferGate() {
        val buf = OrderedBlockBuffer(64 * 1024)
        val end = 512L * 1024 * 1024
        buf.reset(0, end)
        // Every block: reader wins the race against completeBlock. Buffered
        // and in-flight accounting must return to zero each time, so the
        // next range is always handable (no 48 MiB phantom accumulation).
        repeat(200) {
            val range = buf.nextRangeToFetch(48, end)
            assertTrue("range always handable at iteration $it", range != null)
            val size = (range!!.end - range.start + 1).toInt()
            val bytes = patternBlock(size, it)
            val partial = SharedRangeBlockCache.PartialBlock(bytes.copyOf())
            buf.registerPartial(range.start, range.end, partial)
            partial.publish(size.toLong())
            assertEquals(size, buf.readInto(ByteArray(size), 0, size))
            buf.completeBlock(range.start, range.end, bytes)
            assertEquals(0L, buf.bufferedBytes)
            assertEquals(0L, buf.inFlightBytes)
            assertEquals(0, buf.inFlightBlocks)
        }
    }

    @Test
    fun registerPartialAfterConsumedReleasesRetryInterest() {
        val buf = OrderedBlockBuffer(64 * 1024)
        val end = 512L * 1024 * 1024
        buf.reset(0, end)
        val range = buf.nextRangeToFetch(4, end)!!
        val bytes = patternBlock(64 * 1024)
        val partial = SharedRangeBlockCache.PartialBlock(bytes.copyOf())
        buf.registerPartial(range.start, range.end, partial)
        partial.publish(bytes.size.toLong())
        assertEquals(bytes.size, buf.readInto(ByteArray(bytes.size), 0, bytes.size))
        // The fetch then fails and the worker retries the consumed range:
        // registering the retry's partial must release its interest at once
        // instead of refetching behind the reader.
        val flight = SharedRangeBlockCache.InFlightFetch("https://cdn/x.mp4", emptyMap(), range.start, range.end)
        val retryInterest = flight.acquire()
        buf.registerPartial(range.start, range.end, retryInterest.partial, retryInterest)
        assertTrue("retry interest released immediately", retryInterest.isReleased)
        assertEquals(0L, buf.bufferedBytes)
        assertEquals(0, buf.inFlightBlocks)
    }
}
