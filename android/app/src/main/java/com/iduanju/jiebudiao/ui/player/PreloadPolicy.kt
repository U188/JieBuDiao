package com.iduanju.jiebudiao.ui.player

import androidx.media3.exoplayer.source.preload.DefaultPreloadManager

/**
 * Pure preload decisions, kept free of Android types so local unit tests can pin them
 * (DefaultPreloadManager itself needs a Looper and is verified on device via IDJ-PERF).
 */
object PreloadPolicy {
    /**
     * How much of the next episode (+1) the preload manager loads before playback reaches it.
     *
     * 8s (raised from 3s, batch C / C3): sized to cover decoder initialization plus the
     * startup threshold plus throughput ramp-up, so the switch to +1 is not still waiting
     * for those to finish after its first samples arrive. The cost is explicit: +1
     * pre-downloads about 8s of media, and on a weak network that download competes for
     * bandwidth with the episode currently playing. That competition is bounded by the
     * existing preload rhythm in PlayerSession.prefetch, which this change does not alter:
     * prefetch starts only after a 3s delay past the first frame, and long titles
     * (>15 min) are only prefetched near their end (within 90s of the end).
     *
     * Persistence is not reimplemented here: it depends on block A's C4 write-through.
     * Preloads already flow through PlayerSources.preloadFactory -> create -> data, the
     * same CacheDataSource path as playback, so preloaded bytes land on disk automatically.
     *
     * Resume-point preload is deliberately not done in this batch: the byte offset would
     * have to be estimated as sizeBytes * resumePosition / duration, and the benefit is
     * unproven.
     *
     * Next on-device reading (does not claim the unverified ~4.1s gap is fixed): if
     * bufferedMs at the first frame is >= 3000 yet firstFrameMs is still about 4.6s,
     * investigate decoder / surface binding next (outside batch C); if bufferedMs is
     * about 500-800, that confirms sample reload, to be retested after block A's window
     * fix plus the C4 write-through persistence above.
     */
    const val LOADED_DURATION_MS = 8_000L

    /**
     * Target preload stage for an episode [distance] positions ahead of the playing one:
     * +1 loads its first [LOADED_DURATION_MS], +2 only selects tracks, +3/+4 only prepares
     * the source. Anything else (behind, current, farther away) is not preloaded.
     * The +2 / +3 / +4 grading is unchanged by the C3 depth increase.
     */
    fun statusFor(distance: Int): DefaultPreloadManager.Status? = when (distance) {
        1 -> DefaultPreloadManager.Status(DefaultPreloadManager.Status.STAGE_LOADED_FOR_DURATION_MS, LOADED_DURATION_MS)
        2 -> DefaultPreloadManager.Status(DefaultPreloadManager.Status.STAGE_TRACKS_SELECTED)
        3, 4 -> DefaultPreloadManager.Status(DefaultPreloadManager.Status.STAGE_SOURCE_PREPARED)
        else -> null
    }

    /**
     * Target stage for the episode at absolute [index] while [currentPlayingIndex] is playing.
     * Media3 hands the control the ranking data given to `add(item, index)` unchanged and never
     * converts it to a distance (`setCurrentPlayingIndex` only reorders its ranking comparator),
     * so the conversion to a distance must happen here, on the app side.
     */
    fun statusForIndex(index: Int, currentPlayingIndex: Int): DefaultPreloadManager.Status? =
        statusFor(index - currentPlayingIndex)

    /**
     * The [androidx.media3.exoplayer.source.preload.TargetPreloadStatusControl] the preload
     * manager is built with: it reads the live playing index through [currentPlayingIndex] on
     * every evaluation, so re-staging after an episode switch uses distances, not absolute
     * episode numbers.
     */
    fun statusControl(currentPlayingIndex: () -> Int): androidx.media3.exoplayer.source.preload.TargetPreloadStatusControl<Int> =
        androidx.media3.exoplayer.source.preload.TargetPreloadStatusControl { index ->
            statusForIndex(index, currentPlayingIndex())
        }

    /**
     * Whether playing an episode may be reported as a preload hit. `getMediaSource` returns a
     * source even when nothing was preloaded (added but not started, still loading, or failed),
     * so a hit requires the exact item that was added ([storedItemMatched]) and its preload
     * stage to have completed ([WarmState.Done] from the manager's `onCompleted`).
     */
    fun isPreloadHit(storedItemMatched: Boolean, state: WarmState): Boolean =
        storedItemMatched && state == WarmState.Done
}

/** Whether the detail page may warm its resume episode: a capability guard, not an id-shape gate. */
object WarmEligibility {
    /**
     * Plugin series ids (`plugin:<pid>:…`) never overlap the TVBox judgement (`tvb:` prefix,
     * see Catalog.isTVBox), so a non-numeric plugin id is eligible while TVBox and live
     * episodes (whose head bytes cannot be warmed) are not.
     */
    fun eligible(prefetchEnabled: Boolean, episodeCount: Int, isTVBox: Boolean, isLive: Boolean = false): Boolean =
        prefetchEnabled && episodeCount > 0 && !isTVBox && !isLive
}

/** Per-episode head-byte warm-up progress: [Done] only after the byte download itself finished. */
enum class WarmState { None, Inflight, Done, Failed }

/**
 * Tracks [WarmState] per vid and derives the startup-log `cache` label. Opening an episode
 * (resolve + open) is not readiness: the label is `ready` only when the head bytes are local
 * (warm [WarmState.Done] or a complete local file), `opened` when a Playable exists but its
 * download has not finished, and `cold` when nothing was opened.
 */
class WarmTracker {
    private val states = LinkedHashMap<String, WarmState>(96, 0.75f, true)

    @Synchronized fun state(vid: String): WarmState = states[vid] ?: WarmState.None

    @Synchronized fun begin(vid: String) {
        states[vid] = WarmState.Inflight
    }

    /** [success] must mean the byte download ran to completion; any failure or abort passes false. */
    @Synchronized fun complete(vid: String, success: Boolean) {
        states[vid] = if (success) WarmState.Done else WarmState.Failed
        if (states.size > 96) {
            val iterator = states.entries.iterator()
            while (states.size > 96 && iterator.hasNext()) {
                if (iterator.next().value != WarmState.Inflight) iterator.remove()
            }
        }
    }

    @Synchronized fun reset(vid: String) {
        states.remove(vid)
    }

    @Synchronized fun clear() = states.clear()

    /**
     * The `cache` label for one episode. [localComplete]: a complete local file backs the
     * Playable. [streamingDecrypt]: playback streams through the decrypting source, whose
     * completeness the CENC store tracks separately, so a finished warm-up alone never
     * makes it `ready` (a completed CENC file surfaces as [localComplete] instead).
     */
    fun label(vid: String, opened: Boolean, localComplete: Boolean, streamingDecrypt: Boolean = false): String = when {
        localComplete -> "ready"
        opened && !streamingDecrypt && state(vid) == WarmState.Done -> "ready"
        opened -> "opened"
        else -> "cold"
    }
}
