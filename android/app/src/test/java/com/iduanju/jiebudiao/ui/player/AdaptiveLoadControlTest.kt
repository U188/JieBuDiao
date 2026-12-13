package com.iduanju.jiebudiao.ui.player

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.upstream.Allocation
import androidx.media3.exoplayer.upstream.Allocator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * User-set resume threshold: cold start is the delegate's 1.5 s gate alone; after
 * a player's first start (latched per [PlayerId], since the instance is shared
 * with the preload manager) seek recovery and rebuffer resumes alike wait for the
 * resume setting supplied by the injected provider.
 */
class AdaptiveLoadControlTest {

    private val mainId = PlayerId("main")
    private val preloadId = PlayerId("preload")

    private fun parameters(
        playerId: PlayerId,
        bufferedMs: Long,
        rebuffering: Boolean = false,
        targetLiveOffsetUs: Long = C.TIME_UNSET,
        playbackSpeed: Float = 1f,
        timeline: Timeline = Timeline.EMPTY,
        mediaPeriodId: MediaSource.MediaPeriodId = LoadControl.EMPTY_MEDIA_PERIOD_ID,
        playbackPositionMs: Long = 0L,
    ): LoadControl.Parameters =
        LoadControl.Parameters(
            playerId,
            timeline,
            mediaPeriodId,
            playbackPositionMs * 1_000L,
            bufferedMs * 1_000L,
            playbackSpeed,
            true,
            rebuffering,
            targetLiveOffsetUs,
        )

    /**
     * Minimal single-window timeline with one period per entry of
     * [periodDurationsMs] (uids "period0", "period1", ...), so tail tests can
     * place the playhead in the final period — or in an earlier one with more
     * media after it.
     */
    private class FakeTimeline(private val periodDurationsMs: List<Long>) : Timeline() {
        override fun getWindowCount(): Int = 1

        override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window =
            window.set(
                "window", null, null, 0L, 0L, 0L, true, false, null,
                0L, periodDurationsMs.sum() * 1_000L, 0, periodDurationsMs.lastIndex, 0L,
            )

        override fun getPeriodCount(): Int = periodDurationsMs.size

        override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period =
            period.set(
                "period$periodIndex", "period$periodIndex", 0,
                periodDurationsMs[periodIndex] * 1_000L,
                periodDurationsMs.take(periodIndex).sum() * 1_000L,
            )

        override fun getIndexOfPeriod(uid: Any): Int =
            periodDurationsMs.indices.firstOrNull { "period$it" == uid } ?: -1

        override fun getUidOfPeriod(periodIndex: Int): Any = "period$periodIndex"
    }

    /**
     * Test double for an open range source's live meter evidence, used only to
     * prove cold start ignores throughput evidence entirely.
     */
    private class FakeMeterSource(
        val sourceBitrateBps: Long,
        var snapshot: SustainedSnapshot?,
    ) : RangeThroughputEvidence {
        override fun takeoverAggregateBps(probeGeneration: Long, probeBitrateBps: Long): Long? = null

        override fun sustainedEvidence(probeGeneration: Long, probeBitrateBps: Long): SustainedSnapshot? =
            if (isMeterSourceFor(probeGeneration, probeBitrateBps)) snapshot else null

        override fun isMeterSourceFor(probeGeneration: Long, probeBitrateBps: Long): Boolean =
            probeGeneration != 0L && sourceBitrateBps == probeBitrateBps
    }

    /** Delegate whose loader has stopped (byte ceiling / max buffer): shouldContinueLoading is always false. */
    private class ByteCappedLoadControl : DefaultLoadControl() {
        override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean = false
    }

    /**
     * Control over a delegate built as [PlayerFactory.loadControl] builds it:
     * 30 s/90 s duration bounds, 1.5 s cold gate, [delegateResumeMs] as the
     * delegate's after-rebuffer value, the default 150 MB prebuffer ceiling.
     * The resume setting itself comes from [resumeMsProvider].
     */
    private fun control(
        resumeMsProvider: () -> Long,
        delegateResumeMs: Int = 2_500,
        queuedBytesProvider: ((PlayerId) -> Long)? = null,
    ): AdaptiveLoadControl {
        val delegate = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                BufferPolicy.MIN_BUFFER_MS, BufferPolicy.MAX_BUFFER_MS,
                BufferPolicy.BUFFER_FOR_PLAYBACK_MS, delegateResumeMs,
            )
            .setTargetBufferBytes(BufferPolicy.prebufferBytes(150))
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        return AdaptiveLoadControl(
            delegate,
            resumeMsProvider = resumeMsProvider,
            queuedBytesProvider = queuedBytesProvider,
        )
    }

    private companion object {
        const val MIB: Long = 1024L * 1024L

        /** The stuck-buffer escape threshold under test (16 MiB of gross queued bytes). */
        const val ESCAPE_BYTES: Long = 16L * MIB
    }

    private fun delegateWithBackBuffer(backBufferMs: Int, retainFromKeyframe: Boolean): DefaultLoadControl =
        DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                BufferPolicy.MIN_BUFFER_MS, BufferPolicy.MAX_BUFFER_MS,
                BufferPolicy.BUFFER_FOR_PLAYBACK_MS, 2_500,
            )
            .setTargetBufferBytes(BufferPolicy.prebufferBytes(150))
            .setBackBuffer(backBufferMs, retainFromKeyframe)
            .build()

    /** Allocates [bytes] (a whole number of segments) through [allocator], as sample queueing does. */
    private fun allocateBytes(allocator: Allocator, bytes: Long): MutableList<Allocation> {
        val segments = (bytes / allocator.individualAllocationLength).toInt()
        return MutableList(segments) { allocator.allocate() }
    }

    private fun releaseAll(allocator: Allocator, allocations: List<Allocation>) {
        for (allocation in allocations) allocator.release(allocation)
    }

    /** Cold-starts [playerId] at exactly the 1.5 s delegate gate, latching it. */
    private fun latch(control: AdaptiveLoadControl, playerId: PlayerId = mainId) {
        control.onPrepared(playerId)
        assertTrue("cold start at 1.5 s latches", control.shouldStartPlayback(parameters(playerId, 1_500L)))
    }

    /**
     * Cold start hears the delegate alone: even with positive weak-link
     * throughput evidence registered and the resume setting at its deepest
     * tier, 1.5 s starts and 1_499 ms does not — no throughput add-on, and the
     * resume setting does not leak into the cold gate.
     */
    @Test
    fun coldStartHearsDelegateAloneWithoutThroughputAddOn() {
        val control = control(resumeMsProvider = { 10_000L })
        // Weak link: a live metering source reading 1 Mbps (sufficient sample)
        // against a 2 Mbps stream, seeded as PlayerSession seeds an attempt.
        val source = FakeMeterSource(
            2_000_000L,
            SustainedSnapshot(bps = 1_000_000L, sampleSufficient = true, windowBytes = 1_000L),
        )
        PlaybackThroughputProbe.reset()
        PlaybackThroughputProbe.update(7L, 0L, 2_000_000L)
        OpenRangeSources.register(source)
        try {
            control.onPrepared(mainId)
            assertFalse("below the 1.5 s cold gate", control.shouldStartPlayback(parameters(mainId, 1_499L)))
            assertTrue("1.5 s starts despite the weak link", control.shouldStartPlayback(parameters(mainId, 1_500L)))
        } finally {
            OpenRangeSources.unregister(source)
            PlaybackThroughputProbe.reset()
        }
    }

    @Test
    fun latchedSeekAndRebufferBothWaitForResumeSetting() {
        val control = control(resumeMsProvider = { 2_500L })
        latch(control)
        // Seek recovery (rebuffering=false) and stall resume (true) share the
        // setting: below it both wait, at it both resume.
        for (rebuffering in listOf(false, true)) {
            assertFalse(
                "rebuffering=$rebuffering waits below the setting",
                control.shouldStartPlayback(parameters(mainId, 2_499L, rebuffering = rebuffering)),
            )
            assertTrue(
                "rebuffering=$rebuffering resumes at the setting",
                control.shouldStartPlayback(parameters(mainId, 2_500L, rebuffering = rebuffering)),
            )
        }
    }

    @Test
    fun resumeSettingChangeAppliesImmediatelyWithinSession() {
        var resumeMs = 10_000L
        val control = control(resumeMsProvider = { resumeMs })
        latch(control)
        assertFalse(control.shouldStartPlayback(parameters(mainId, 3_000L, rebuffering = true)))
        // Lowering the setting mid-session releases the next judgement at once
        // (the provider is read per call, not captured at build time)...
        resumeMs = 2_500L
        assertTrue(control.shouldStartPlayback(parameters(mainId, 3_000L, rebuffering = true)))
        // ...and raising it holds the next seek just as immediately.
        resumeMs = 5_000L
        assertFalse(control.shouldStartPlayback(parameters(mainId, 3_000L, rebuffering = false)))
        assertTrue(control.shouldStartPlayback(parameters(mainId, 5_000L, rebuffering = false)))
    }

    @Test
    fun stoppedLoaderReleasesResumeInsteadOfDeadlocking() {
        // The stub delegate's own cold gate is the DefaultLoadControl default
        // (2.5 s); its loader never continues, as when the byte ceiling binds.
        val control = AdaptiveLoadControl(ByteCappedLoadControl(), resumeMsProvider = { 10_000L })
        control.onPrepared(mainId)
        assertTrue(control.shouldStartPlayback(parameters(mainId, 2_500L)))
        // Far below the 10 s setting, but the buffer cannot grow: resume.
        for (rebuffering in listOf(false, true)) {
            assertTrue(
                "stopped loader releases rebuffering=$rebuffering",
                control.shouldStartPlayback(parameters(mainId, 3_000L, rebuffering = rebuffering)),
            )
        }
    }

    @Test
    fun liveResumeWaitsForLiveResumeSettingNotDelegateHalving() {
        // The Live kind's slider (provider) is the threshold even with a target
        // live offset set: the delegate's halved live value (500 ms for a 1 s
        // offset, delegate after-rebuffer 2.5 s) must neither release earlier
        // than the slider nor cap a deeper slider.
        var resumeMs = 1_000L
        val control = control(resumeMsProvider = { resumeMs })
        latch(control)
        for (rebuffering in listOf(false, true)) {
            assertFalse(
                "live rebuffering=$rebuffering waits below the 1 s live setting",
                control.shouldStartPlayback(
                    parameters(mainId, 999L, rebuffering = rebuffering, targetLiveOffsetUs = 1_000_000L),
                ),
            )
            assertTrue(
                "live rebuffering=$rebuffering resumes at the 1 s live setting",
                control.shouldStartPlayback(
                    parameters(mainId, 1_000L, rebuffering = rebuffering, targetLiveOffsetUs = 1_000_000L),
                ),
            )
        }
        // A deeper live slider holds past where the delegate would have resumed.
        resumeMs = 10_000L
        assertFalse(
            "live waits for the deeper slider past the delegate's threshold",
            control.shouldStartPlayback(
                parameters(mainId, 2_000L, rebuffering = true, targetLiveOffsetUs = 1_000_000L),
            ),
        )
        // Lowering the slider mid-session releases the next live judgement at once.
        resumeMs = 1_000L
        assertTrue(
            "live slider change applies immediately",
            control.shouldStartPlayback(
                parameters(mainId, 2_000L, rebuffering = true, targetLiveOffsetUs = 1_000_000L),
            ),
        )
    }

    @Test
    fun resumeAtTailCapsSettingAtRemainingMedia() {
        val control = control(resumeMsProvider = { 10_000L })
        latch(control)
        // Playhead 92 s into a 100 s final period: only 8 s remains, so the
        // 10 s setting caps at 8 s instead of holding for a cushion that can
        // never fill.
        val tail = FakeTimeline(listOf(100_000L))
        val periodId = MediaSource.MediaPeriodId("period0")
        assertFalse(
            "tail not yet fully buffered still waits",
            control.shouldStartPlayback(
                parameters(mainId, 7_999L, rebuffering = true, timeline = tail, mediaPeriodId = periodId, playbackPositionMs = 92_000L),
            ),
        )
        assertTrue(
            "fully buffered 8 s tail resumes despite the 10 s setting",
            control.shouldStartPlayback(
                parameters(mainId, 8_000L, rebuffering = false, timeline = tail, mediaPeriodId = periodId, playbackPositionMs = 92_000L),
            ),
        )
        // A fully buffered tail below the setting also resumes: waiting cannot
        // add media that does not exist.
        assertTrue(
            "fully buffered 4 s tail resumes below the setting",
            control.shouldStartPlayback(
                parameters(mainId, 4_000L, rebuffering = true, timeline = tail, mediaPeriodId = periodId, playbackPositionMs = 96_000L),
            ),
        )
    }

    @Test
    fun resumeDoesNotCapWhenMorePeriodsFollow() {
        val control = control(resumeMsProvider = { 10_000L })
        latch(control)
        // 8 s left in this period but another period follows: the buffer can
        // grow past 8 s into it, so the 10 s setting stays uncapped.
        val timeline = FakeTimeline(listOf(100_000L, 100_000L))
        assertFalse(
            control.shouldStartPlayback(
                parameters(
                    mainId, 8_000L, rebuffering = true, timeline = timeline,
                    mediaPeriodId = MediaSource.MediaPeriodId("period0"), playbackPositionMs = 92_000L,
                ),
            ),
        )
        assertTrue(
            control.shouldStartPlayback(
                parameters(
                    mainId, 10_000L, rebuffering = true, timeline = timeline,
                    mediaPeriodId = MediaSource.MediaPeriodId("period0"), playbackPositionMs = 92_000L,
                ),
            ),
        )
    }

    @Test
    fun resumeSettingIsMeasuredInPlayoutTime() {
        val control = control(resumeMsProvider = { 2_500L })
        latch(control)
        // At 2x speed, 4 s of media is 2 s of playout: below the setting.
        assertFalse(control.shouldStartPlayback(parameters(mainId, 4_000L, rebuffering = true, playbackSpeed = 2f)))
        // 5 s of media at 2x is exactly 2.5 s of playout: resume.
        assertTrue(control.shouldStartPlayback(parameters(mainId, 5_000L, rebuffering = true, playbackSpeed = 2f)))
    }

    @Test
    fun preloadLifecycleDoesNotRearmMainGate() {
        // A 500 ms setting separates the states: latched, 1 s resumes; cold,
        // 1 s is below the 1.5 s delegate gate.
        val control = control(resumeMsProvider = { 500L })
        latch(control, mainId)
        control.onPrepared(preloadId)

        // Preload churn must not re-arm the main player's cold gate.
        control.onStopped(preloadId)
        control.onPrepared(preloadId)
        assertTrue(
            "main gate stays latched across preload lifecycle",
            control.shouldStartPlayback(parameters(mainId, 1_000L, rebuffering = false)),
        )

        // The preload player's own gate is independent: still cold, so the
        // delegate's 1.5 s decides for it.
        assertFalse("preload cold gate waits below 1.5 s", control.shouldStartPlayback(parameters(preloadId, 1_000L)))
        assertTrue("preload cold gate starts at 1.5 s", control.shouldStartPlayback(parameters(preloadId, 1_500L)))
    }

    @Test
    fun releaseDropsOnlyThatPlayersGate() {
        val control = control(resumeMsProvider = { 500L })
        latch(control, mainId)
        assertTrue("latched: 1 s clears the 500 ms setting", control.shouldStartPlayback(parameters(mainId, 1_000L)))

        // Releasing the main player forgets its latch; the next prepare is
        // cold again (1 s < 1.5 s gate, where the latch resumed at 500 ms).
        // onPrepared first, as a real player always prepares before asking:
        // prepare-less, the delegate has no loading state for this id and
        // media3's byte-ceiling clause (target 0, allocator 0) answers true
        // at any buffered amount, which says nothing about the gate.
        control.onReleased(mainId)
        control.onPrepared(mainId)
        assertFalse("released gate is cold again", control.shouldStartPlayback(parameters(mainId, 1_000L)))
        assertTrue("cold gate still starts at 1.5 s", control.shouldStartPlayback(parameters(mainId, 1_500L)))
    }

    /**
     * Stuck-buffer escape: after the latch, buffered pinned at 0 (one track's
     * queued timestamp holds media3's buffered position down) while samples
     * keep queueing — 16 MiB of gross queued bytes at the same position
     * releases playback even though the 500 ms setting never shows.
     */
    @Test
    fun stuckBufferEscapesAfter16MiBGrowthWhileBufferedPinnedAtZero() {
        var queued = 40L * MIB
        val control = control(resumeMsProvider = { 500L }, queuedBytesProvider = { queued })
        latch(control)
        assertFalse(
            "first sight of the position only records the baseline",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        queued += ESCAPE_BYTES - 1L
        assertFalse(
            "one byte short of 16 MiB growth still waits",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        queued += 1L
        assertTrue(
            "16 MiB queued at one position with buffered pinned at 0 resumes",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
    }

    @Test
    fun stuckBufferGrowthBelowThresholdDoesNotRelease() {
        var queued = 0L
        val control = control(resumeMsProvider = { 500L }, queuedBytesProvider = { queued })
        latch(control)
        assertFalse(control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))
        for (growthMiB in listOf(1L, 8L, 15L)) {
            queued = growthMiB * MIB
            assertFalse(
                "$growthMiB MiB of growth is an ordinary slow fill, not a stuck buffer",
                control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
            )
        }
    }

    @Test
    fun stuckBufferPositionChangeResetsBaseline() {
        var queued = 0L
        val control = control(resumeMsProvider = { 500L }, queuedBytesProvider = { queued })
        latch(control)
        assertFalse(control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))
        queued = 15L * MIB
        assertFalse(control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))
        // Seeking elsewhere discards the old baseline: growth counts from
        // arrival at the new position, not from the previous stall.
        assertFalse(
            "new position records a fresh baseline",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 120_000L)),
        )
        queued = 30L * MIB
        assertFalse(
            "15 MiB since the seek does not release, though 30 MiB since the old baseline",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 120_000L)),
        )
        queued = 31L * MIB
        assertTrue(
            "16 MiB since the seek releases",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 120_000L)),
        )
    }

    /**
     * Real DefaultAllocator regression: after long playback the pool has
     * grown, a seek flush releases allocations back into it and re-queueing
     * reuses them, so the pool's net total never grows past its pre-seek
     * level — evidence based on that total (the old implementation) never
     * fires. Gross queued bytes through the player's own allocator wrapper
     * count the re-queueing and release the gate.
     */
    @Test
    fun stuckBufferEscapesOnPoolReuseAfterSeekFlushWithRealAllocator() {
        val control = control(resumeMsProvider = { 500L })
        // Wiring order as in PlayerFactory.createWithPreload: the preload
        // manager takes its allocator first, the player second, and the
        // player's first onPrepared (inside latch) claims the player's.
        control.allocator
        val mainAllocator = control.allocator
        latch(control)
        val segment = mainAllocator.individualAllocationLength.toLong()
        // Long playback queued 32 MiB; the spell's first judgement at the
        // seek position records its baseline before the flush lands.
        val flushed = allocateBytes(mainAllocator, 32L * MIB)
        assertFalse(
            "first sight of the position only records the baseline",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        // Seek flush returns everything to the pool; re-queueing 16 MiB
        // minus one segment reuses pooled allocations, so the net total is
        // far below the pre-flush level and shows no growth at all.
        releaseAll(mainAllocator, flushed)
        val requeued = allocateBytes(mainAllocator, ESCAPE_BYTES - segment)
        assertEquals((ESCAPE_BYTES - segment).toInt(), mainAllocator.totalBytesAllocated)
        assertFalse(
            "one segment short of 16 MiB re-queued still waits",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        requeued += allocateBytes(mainAllocator, segment)
        assertTrue(
            "16 MiB re-queued from the pool with buffered pinned at 0 resumes",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        releaseAll(mainAllocator, requeued)
    }

    /**
     * Preload isolation with the real allocator: next-episode preload
     * queueing through the preload manager's (unclaimed) allocator wrapper
     * must not release the main player's gate while its buffer is genuinely
     * empty; only the main player's own queueing counts.
     */
    @Test
    fun preloadQueueingDoesNotReleaseMainGateWithRealAllocator() {
        val control = control(resumeMsProvider = { 500L })
        val preloadAllocator = control.allocator
        val mainAllocator = control.allocator
        latch(control)
        val segment = mainAllocator.individualAllocationLength.toLong()
        assertFalse(
            "first sight of the position only records the baseline",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        val preloaded = allocateBytes(preloadAllocator, 32L * MIB)
        assertFalse(
            "32 MiB of preload queueing does not release the main gate",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        val queued = allocateBytes(mainAllocator, ESCAPE_BYTES - segment)
        assertFalse(
            "main queueing one segment short still waits, preload notwithstanding",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        queued += allocateBytes(mainAllocator, segment)
        assertTrue(
            "16 MiB of the main player's own queueing releases",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        releaseAll(preloadAllocator, preloaded)
        releaseAll(mainAllocator, queued)
    }

    /**
     * Two players sharing one control claim distinct allocator wrappers, so
     * one player's queueing cannot release the other's stuck gate.
     */
    @Test
    fun stuckBufferEvidenceIsIsolatedBetweenPlayersWithRealAllocator() {
        val control = control(resumeMsProvider = { 500L })
        val mainAllocator = control.allocator
        latch(control, mainId)
        val otherAllocator = control.allocator
        latch(control, preloadId)
        assertFalse(control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))
        assertFalse(control.shouldStartPlayback(parameters(preloadId, 0L, playbackPositionMs = 60_000L)))
        val otherQueued = allocateBytes(otherAllocator, ESCAPE_BYTES)
        assertFalse(
            "the other player's 16 MiB does not release the main gate",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        assertTrue(
            "the other player's own 16 MiB releases its gate",
            control.shouldStartPlayback(parameters(preloadId, 0L, playbackPositionMs = 60_000L)),
        )
        val mainQueued = allocateBytes(mainAllocator, ESCAPE_BYTES)
        assertTrue(
            "the main player's own 16 MiB releases its gate",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        releaseAll(otherAllocator, otherQueued)
        releaseAll(mainAllocator, mainQueued)
    }

    @Test
    fun coldStartDoesNotTriggerStuckBufferEscape() {
        var queued = 0L
        val control = control(resumeMsProvider = { 500L }, queuedBytesProvider = { queued })
        control.onPrepared(mainId)
        assertFalse(control.shouldStartPlayback(parameters(mainId, 0L)))
        // Far more than 16 MiB queues during the cold start: the delegate's
        // 1.5 s gate alone still decides, and none of that growth is banked.
        queued = 64L * MIB
        assertFalse(
            "cold gate ignores queued bytes below 1.5 s",
            control.shouldStartPlayback(parameters(mainId, 1_499L)),
        )
        assertTrue(control.shouldStartPlayback(parameters(mainId, 1_500L)))
        assertFalse(
            "first latched stall records its baseline at the current level",
            control.shouldStartPlayback(parameters(mainId, 0L)),
        )
        queued += ESCAPE_BYTES - 1L
        assertFalse(control.shouldStartPlayback(parameters(mainId, 0L)))
        queued += 1L
        assertTrue(control.shouldStartPlayback(parameters(mainId, 0L)))
    }

    @Test
    fun stuckBufferBaselineClearedAfterEscapeAndNormalRelease() {
        var queued = 0L
        val control = control(resumeMsProvider = { 500L }, queuedBytesProvider = { queued })
        latch(control)
        assertFalse(control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))
        queued = ESCAPE_BYTES
        assertTrue(
            "escape releases",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        // Buffering again at the same position and level must not instantly
        // re-release off the spent baseline.
        assertFalse(
            "same position after the escape records a fresh baseline",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        queued = 2L * ESCAPE_BYTES - 1L
        assertFalse(control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))
        queued = 2L * ESCAPE_BYTES
        assertTrue(control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))

        // A normal release (buffered reaches the setting) clears it too.
        queued = 0L
        val normal = control(resumeMsProvider = { 500L }, queuedBytesProvider = { queued })
        latch(normal)
        assertFalse(normal.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))
        assertTrue(
            "buffered reaching the setting releases normally",
            normal.shouldStartPlayback(parameters(mainId, 500L, playbackPositionMs = 60_000L)),
        )
        queued = ESCAPE_BYTES
        assertFalse(
            "growth banked before the normal release does not carry over",
            normal.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        queued = 2L * ESCAPE_BYTES
        assertTrue(normal.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))
    }

    @Test
    fun liveTailStoppedLoaderAndStuckEscapesStillRelease() {
        // Live stuck-buffer escape: buffered pinned at 0 under a deep live
        // setting, 16 MiB of fresh queueing at one position releases; the
        // release clears the baseline so it must be re-earned.
        var queued = 0L
        val live = control(resumeMsProvider = { 10_000L }, queuedBytesProvider = { queued })
        latch(live)
        assertFalse(
            live.shouldStartPlayback(
                parameters(mainId, 0L, playbackPositionMs = 60_000L, targetLiveOffsetUs = 1_000_000L),
            ),
        )
        queued = ESCAPE_BYTES
        assertTrue(
            "live stuck-buffer escape releases",
            live.shouldStartPlayback(
                parameters(mainId, 0L, playbackPositionMs = 60_000L, targetLiveOffsetUs = 1_000_000L),
            ),
        )
        queued = 2L * ESCAPE_BYTES
        assertFalse(
            "live escape cleared the baseline",
            live.shouldStartPlayback(
                parameters(mainId, 0L, playbackPositionMs = 60_000L, targetLiveOffsetUs = 1_000_000L),
            ),
        )

        // Live tail: a fully buffered remainder releases below the setting.
        queued = 0L
        val tailControl = control(resumeMsProvider = { 10_000L }, queuedBytesProvider = { queued })
        latch(tailControl)
        assertFalse(tailControl.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))
        assertTrue(
            "fully buffered tail resumes below the setting",
            tailControl.shouldStartPlayback(
                parameters(
                    mainId, 4_000L, rebuffering = true, timeline = FakeTimeline(listOf(100_000L)),
                    mediaPeriodId = MediaSource.MediaPeriodId("period0"), playbackPositionMs = 96_000L,
                    targetLiveOffsetUs = 1_000_000L,
                ),
            ),
        )
        queued = ESCAPE_BYTES
        assertFalse(
            "tail release cleared the baseline",
            tailControl.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )

        // Live stopped loader: releases at once below the setting, stuck or not.
        queued = 0L
        val stopped = AdaptiveLoadControl(
            ByteCappedLoadControl(),
            resumeMsProvider = { 10_000L },
            queuedBytesProvider = { queued },
        )
        stopped.onPrepared(mainId)
        assertTrue(stopped.shouldStartPlayback(parameters(mainId, 2_500L)))
        assertTrue(
            "stopped loader releases live with buffered pinned at 0",
            stopped.shouldStartPlayback(
                parameters(
                    mainId, 0L, rebuffering = true, playbackPositionMs = 60_000L,
                    targetLiveOffsetUs = 1_000_000L,
                ),
            ),
        )
    }

    @Test
    fun stuckBufferBaselinesArePerPlayerAndResetWithLifecycle() {
        // Per-player counters, as the claimed allocator wrappers provide in
        // production: one player's queueing is invisible to the other's gate.
        val queuedByPlayer = HashMap<PlayerId, Long>()
        val control = control(
            resumeMsProvider = { 500L },
            queuedBytesProvider = { queuedByPlayer[it] ?: 0L },
        )
        latch(control, mainId)
        latch(control, preloadId)
        assertFalse(control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))
        assertFalse(control.shouldStartPlayback(parameters(preloadId, 0L, playbackPositionMs = 60_000L)))
        queuedByPlayer[preloadId] = ESCAPE_BYTES
        assertFalse(
            "preload queueing 16 MiB does not release the main gate",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        assertTrue(
            "preload's own 16 MiB releases its gate",
            control.shouldStartPlayback(parameters(preloadId, 0L, playbackPositionMs = 60_000L)),
        )
        queuedByPlayer[mainId] = ESCAPE_BYTES - 1L
        assertFalse(control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))
        queuedByPlayer[mainId] = ESCAPE_BYTES
        assertTrue(
            "main's own 16 MiB releases its gate",
            control.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
        )
        var queued = 0L

        // onPrepared / onStopped drop the baseline with the latch: growth
        // banked before them must not release the next prepare's first stall.
        for (stopFirst in listOf(false, true)) {
            queued = 0L
            val lifecycle = control(resumeMsProvider = { 500L }, queuedBytesProvider = { queued })
            latch(lifecycle)
            assertFalse(lifecycle.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))
            if (stopFirst) lifecycle.onStopped(mainId)
            queued = ESCAPE_BYTES
            latch(lifecycle)
            assertFalse(
                "stopFirst=$stopFirst: pre-reset growth does not carry over",
                lifecycle.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)),
            )
            queued = 2L * ESCAPE_BYTES
            assertTrue(lifecycle.shouldStartPlayback(parameters(mainId, 0L, playbackPositionMs = 60_000L)))
        }
    }

    /**
     * Regression for the v4 tap-to-play crash: Kotlin `LoadControl by delegate`
     * does not forward Java `default` interface methods, so the back-buffer
     * pair, shouldContinueLoading and onTracksSelected used to hit
     * LoadControl's throwing defaults (ExoPlayerImplInternal calls the
     * back-buffer pair while constructing the player). Every forwarded method
     * must now answer exactly as the delegate does.
     */
    @Test
    fun delegateForwardsMatchDelegateAndDoNotThrow() {
        val delegate = delegateWithBackBuffer(12_345, retainFromKeyframe = true)
        val control = AdaptiveLoadControl(delegate, resumeMsProvider = { 2_500L })

        // Back-buffer pair (called during player construction).
        assertEquals(12_345_000L, control.getBackBufferDurationUs(mainId))
        assertEquals(delegate.getBackBufferDurationUs(mainId), control.getBackBufferDurationUs(mainId))
        assertTrue(control.retainBackBufferFromKeyframe(mainId))
        assertEquals(delegate.retainBackBufferFromKeyframe(mainId), control.retainBackBufferFromKeyframe(mainId))

        // Each getAllocator call hands out a distinct tracking wrapper over
        // the delegate's shared pool (preload and player must be separable
        // for the stuck-buffer evidence), forwarding the pool's own figures.
        val firstAllocator = control.allocator
        val secondAllocator = control.allocator
        assertNotSame(delegate.allocator, firstAllocator)
        assertNotSame(firstAllocator, secondAllocator)
        assertEquals(delegate.allocator.individualAllocationLength, firstAllocator.individualAllocationLength)
        assertEquals(delegate.allocator.totalBytesAllocated, firstAllocator.totalBytesAllocated)
        val allocation = firstAllocator.allocate()
        assertEquals(delegate.allocator.totalBytesAllocated, secondAllocator.totalBytesAllocated)
        firstAllocator.release(allocation)
        assertEquals(0, delegate.allocator.totalBytesAllocated)

        // DefaultLoadControl requires onPrepared before track/loading decisions.
        control.onPrepared(mainId)

        // onTracksSelected reaches the delegate instead of the throwing default.
        control.onTracksSelected(parameters(mainId, 1_500L), TrackGroupArray.EMPTY, emptyArray())
        delegate.onTracksSelected(parameters(mainId, 1_500L), TrackGroupArray.EMPTY, emptyArray())

        // Empty buffer: the delegate keeps loading, so preloading waits.
        val empty = parameters(mainId, 0L)
        assertTrue(delegate.shouldContinueLoading(empty))
        assertEquals(delegate.shouldContinueLoading(empty), control.shouldContinueLoading(empty))
        assertFalse(
            "delegate is loading, so preloading waits",
            control.shouldContinuePreloading(Timeline.EMPTY, LoadControl.EMPTY_MEDIA_PERIOD_ID, 0L),
        )
        assertEquals(
            delegate.shouldContinuePreloading(Timeline.EMPTY, LoadControl.EMPTY_MEDIA_PERIOD_ID, 0L),
            control.shouldContinuePreloading(Timeline.EMPTY, LoadControl.EMPTY_MEDIA_PERIOD_ID, 0L),
        )

        // Buffer past the max: the delegate stops loading, preloading may run.
        val full = parameters(mainId, BufferPolicy.MAX_BUFFER_MS + 60_000L)
        assertFalse(delegate.shouldContinueLoading(full))
        assertEquals(delegate.shouldContinueLoading(full), control.shouldContinueLoading(full))
        assertTrue(
            "delegate idle, preloading may continue",
            control.shouldContinuePreloading(Timeline.EMPTY, LoadControl.EMPTY_MEDIA_PERIOD_ID, 0L),
        )
        assertEquals(
            delegate.shouldContinuePreloading(Timeline.EMPTY, LoadControl.EMPTY_MEDIA_PERIOD_ID, 0L),
            control.shouldContinuePreloading(Timeline.EMPTY, LoadControl.EMPTY_MEDIA_PERIOD_ID, 0L),
        )
    }

    @Test
    fun backBufferForwardsReflectDelegateConfiguration() {
        val delegate = delegateWithBackBuffer(0, retainFromKeyframe = false)
        val control = AdaptiveLoadControl(delegate, resumeMsProvider = { 2_500L })
        assertEquals(0L, control.getBackBufferDurationUs(mainId))
        assertFalse(control.retainBackBufferFromKeyframe(mainId))
        assertEquals(delegate.getBackBufferDurationUs(mainId), control.getBackBufferDurationUs(mainId))
        assertEquals(delegate.retainBackBufferFromKeyframe(mainId), control.retainBackBufferFromKeyframe(mainId))
    }
}
