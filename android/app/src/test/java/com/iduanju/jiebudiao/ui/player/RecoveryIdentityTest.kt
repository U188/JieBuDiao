package com.iduanju.jiebudiao.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryIdentityTest {
    @Test fun completeUrlDistinguishesHashCollisionStreams() {
        val urlAa = "https://cdn.example/video/Aa"
        val urlBb = "https://cdn.example/video/BB"

        assertEquals(urlAa.hashCode(), urlBb.hashCode())
        val aa = RecoveryIdentity("episode-1", lineIndex = 2, streamId = "stream", url = urlAa)
        val bb = RecoveryIdentity("episode-1", lineIndex = 2, streamId = "stream", url = urlBb)

        assertNotEquals(aa, bb)
        assertTrue(aa.url != bb.url)
        assertNotEquals(setOf(aa), setOf(bb))
    }
}
