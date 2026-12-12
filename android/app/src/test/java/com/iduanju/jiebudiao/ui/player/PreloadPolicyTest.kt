package com.iduanju.jiebudiao.ui.player

import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreloadPolicyTest {

    @Test
    fun nextEpisodeLoadsFirstSeconds() {
        // C3: +1 preload depth is 8s (decoder init + startup threshold + throughput ramp);
        // the +2 tracks-only and +3/+4 prepare-only grading below is unchanged.
        assertEquals(8_000L, PreloadPolicy.LOADED_DURATION_MS)
        val s = PreloadPolicy.statusFor(1)
        assertEquals(DefaultPreloadManager.Status.STAGE_LOADED_FOR_DURATION_MS, s?.stage)
        assertEquals(8_000L, s?.value)
    }

    @Test
    fun secondAheadOnlySelectsTracks() {
        assertEquals(DefaultPreloadManager.Status.STAGE_TRACKS_SELECTED, PreloadPolicy.statusFor(2)?.stage)
    }

    @Test
    fun thirdAndFourthAheadOnlyPrepareSource() {
        assertEquals(DefaultPreloadManager.Status.STAGE_SOURCE_PREPARED, PreloadPolicy.statusFor(3)?.stage)
        assertEquals(DefaultPreloadManager.Status.STAGE_SOURCE_PREPARED, PreloadPolicy.statusFor(4)?.stage)
    }

    @Test
    fun currentBehindAndFarAreNotPreloaded() {
        assertNull(PreloadPolicy.statusFor(0))
        assertNull(PreloadPolicy.statusFor(-1))
        assertNull(PreloadPolicy.statusFor(-4))
        assertNull(PreloadPolicy.statusFor(5))
        assertNull(PreloadPolicy.statusFor(100))
    }

    @Test
    fun absoluteIndexIsStagedByDistanceFromPlayingIndex() {
        // Media3 feeds the control the absolute index from add(item, index); staging must use
        // index - currentPlayingIndex, so the next episode still loads deep into a series.
        assertEquals(DefaultPreloadManager.Status.STAGE_LOADED_FOR_DURATION_MS, PreloadPolicy.statusForIndex(5, 4)?.stage)
        assertEquals(DefaultPreloadManager.Status.STAGE_TRACKS_SELECTED, PreloadPolicy.statusForIndex(6, 4)?.stage)
        assertEquals(DefaultPreloadManager.Status.STAGE_SOURCE_PREPARED, PreloadPolicy.statusForIndex(7, 4)?.stage)
        assertEquals(DefaultPreloadManager.Status.STAGE_LOADED_FOR_DURATION_MS, PreloadPolicy.statusForIndex(101, 100)?.stage)
        assertNull(PreloadPolicy.statusForIndex(4, 4))
        assertNull(PreloadPolicy.statusForIndex(3, 4))
        assertNull(PreloadPolicy.statusForIndex(9, 4))
    }

    @Test
    fun statusControlReadsLivePlayingIndex() {
        // The wiring PlayerFactory installs: the same absolute index re-stages as playback moves.
        var current = 4
        val control = PreloadPolicy.statusControl { current }
        assertEquals(DefaultPreloadManager.Status.STAGE_LOADED_FOR_DURATION_MS, (control.getTargetPreloadStatus(5) as? DefaultPreloadManager.Status)?.stage)
        assertEquals(DefaultPreloadManager.Status.STAGE_TRACKS_SELECTED, (control.getTargetPreloadStatus(6) as? DefaultPreloadManager.Status)?.stage)
        current = 10
        assertEquals(DefaultPreloadManager.Status.STAGE_LOADED_FOR_DURATION_MS, (control.getTargetPreloadStatus(11) as? DefaultPreloadManager.Status)?.stage)
        assertNull(control.getTargetPreloadStatus(5))
        assertNull(control.getTargetPreloadStatus(10))
    }

    @Test
    fun preloadHitNeedsMatchedItemAndCompletedStage() {
        // getMediaSource returns a source even when nothing finished preloading; only a matched
        // added item whose stage completed may be reported as cache=preload.
        assertTrue(PreloadPolicy.isPreloadHit(storedItemMatched = true, WarmState.Done))
        assertFalse(PreloadPolicy.isPreloadHit(storedItemMatched = true, WarmState.Inflight))
        assertFalse(PreloadPolicy.isPreloadHit(storedItemMatched = true, WarmState.Failed))
        assertFalse(PreloadPolicy.isPreloadHit(storedItemMatched = true, WarmState.None))
        assertFalse(PreloadPolicy.isPreloadHit(storedItemMatched = false, WarmState.Done))
    }

    @Test
    fun eligibilityNeedsPrefetchEpisodesAndWarmableSource() {
        // Plugin series ids are non-numeric but not TVBox: eligible.
        assertTrue(WarmEligibility.eligible(prefetchEnabled = true, episodeCount = 3, isTVBox = false))
        assertFalse(WarmEligibility.eligible(prefetchEnabled = false, episodeCount = 3, isTVBox = false))
        assertFalse(WarmEligibility.eligible(prefetchEnabled = true, episodeCount = 3, isTVBox = true))
        assertFalse(WarmEligibility.eligible(prefetchEnabled = true, episodeCount = 0, isTVBox = false))
        assertFalse(WarmEligibility.eligible(prefetchEnabled = true, episodeCount = 3, isTVBox = false, isLive = true))
    }

    @Test
    fun warmStateIsDoneOnlyAfterDownloadCompletes() {
        val tracker = WarmTracker()
        assertEquals(WarmState.None, tracker.state("v1"))
        tracker.begin("v1")
        // Download still running: not done, and the label must not claim ready.
        assertEquals(WarmState.Inflight, tracker.state("v1"))
        assertEquals("opened", tracker.label("v1", opened = true, localComplete = false))
        tracker.complete("v1", success = true)
        assertEquals(WarmState.Done, tracker.state("v1"))
        assertEquals("ready", tracker.label("v1", opened = true, localComplete = false))
    }

    @Test
    fun failedWarmStaysOpenedNotReady() {
        val tracker = WarmTracker()
        tracker.begin("v1")
        tracker.complete("v1", success = false)
        assertEquals(WarmState.Failed, tracker.state("v1"))
        assertEquals("opened", tracker.label("v1", opened = true, localComplete = false))
    }

    @Test
    fun labelCoversColdLocalAndStreamingDecrypt() {
        val tracker = WarmTracker()
        assertEquals("cold", tracker.label("v1", opened = false, localComplete = false))
        assertEquals("ready", tracker.label("v1", opened = true, localComplete = true))
        tracker.begin("v1")
        tracker.complete("v1", success = true)
        // A streaming decrypt is complete only when its file lands (localComplete), never by warm alone.
        assertEquals("opened", tracker.label("v1", opened = true, localComplete = false, streamingDecrypt = true))
        tracker.reset("v1")
        assertEquals(WarmState.None, tracker.state("v1"))
        assertEquals("opened", tracker.label("v1", opened = true, localComplete = false))
    }

    @Test
    fun startupLineCarriesOpenedAndPreloadLabels() {
        val t = StartupLog.Trace(StartupLog.epHash("plugin:com.iduanju.quarkhub:sid:eid"), "com.iduanju.quarkhub", 1L, 1_000L)
        t.cache = "opened"
        assertTrue(StartupLog.formatStartup(t).contains("cache=opened"))
        t.cache = "preload"
        assertTrue(StartupLog.formatStartup(t).contains("cache=preload"))
    }
}
