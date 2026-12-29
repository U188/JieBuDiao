package com.iduanju.jiebudiao.audiobook

/** A seek to the end can also produce STATE_ENDED; it is not natural completion. */
internal class ChapterCompletionTracker {
    private var chapterId: String? = null
    private var endedBySeek = false
    private var recorded = false

    fun begin(id: String) { chapterId = id; endedBySeek = false; recorded = false }
    fun seek(positionMs: Long, durationMs: Long) {
        endedBySeek = durationMs > 0 && positionMs >= durationMs
    }
    fun end(id: String?, playWhenReady: Boolean): Boolean {
        if (id == null || id != chapterId || recorded || endedBySeek || !playWhenReady) return false
        recorded = true
        return true
    }

    fun wasEndedBySeek(): Boolean = endedBySeek
}
