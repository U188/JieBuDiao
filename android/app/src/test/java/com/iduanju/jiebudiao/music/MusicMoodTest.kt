package com.iduanju.jiebudiao.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MusicMoodTest {
    @Test fun curatedScenesHaveSearchKeywordsAndUniqueIds() {
        assertEquals(13, curatedMusicMoods.size)
        assertEquals(curatedMusicMoods.size, curatedMusicMoods.map { it.id }.toSet().size)
        assertFalse(curatedMusicMoods.any { it.keyword.isBlank() })
    }

    @Test fun moodQueueDeduplicatesTracksWithoutInventingFallbacks() {
        val queue = moodQueue(listOf(MusicTrack("a", "A", "Artist"), MusicTrack("a", "A duplicate", "Artist"), MusicTrack("b", "B", "Artist")))
        assertEquals(listOf("a", "b"), queue.map { it.id })
        assertEquals(emptyList<MusicTrack>(), moodQueue(emptyList()))
    }

    @Test fun miniSeekHandlesUnknownDurationAndClampsPosition() {
        assertFalse(miniSeekState(12.0, 0.0).enabled)
        assertEquals(null, miniSeekState(12.0, Double.NaN).seekSeconds)
        assertEquals(1f, miniSeekState(15.0, 10.0).progress)
        assertEquals(4.0, miniSeekState(0.0, 10.0, 0.4f).seekSeconds!!, 0.001)
    }
}
