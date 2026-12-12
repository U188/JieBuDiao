package com.iduanju.jiebudiao.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class MpvHttpProxyTest {

    /** Counting fake for a source/socket pair member. */
    private class FakeCloseable(
        private val fail: Boolean = false,
        private val name: String = "",
        private val closeLog: MutableList<String>? = null,
    ) : AutoCloseable {
        var closes = 0
            private set

        override fun close() {
            closes++
            closeLog?.add(name)
            if (fail) throw IOException("close failed")
        }
    }

    /** Arrival registration + source attach, the serveRange sequence. */
    private fun registerPair(
        registry: MpvInFlightRegistry,
        source: FakeCloseable,
        socket: FakeCloseable,
    ): MpvInFlightRegistry.Entry {
        val entry = registry.registerArrival(socket)
        assertTrue(entry.attach(source))
        return entry
    }

    @Test
    fun registerAndUnregisterWithoutClosing() {
        val registry = MpvInFlightRegistry()
        val source = FakeCloseable()
        val socket = FakeCloseable()
        val entry = registerPair(registry, source, socket)

        assertEquals(1, registry.activeCount)
        assertFalse(entry.isClosed)
        // Unregister only drops the registration; ownership stays with the
        // caller, which closes the entry itself on request exit.
        assertTrue(registry.unregister(entry))
        assertEquals(0, registry.activeCount)
        assertEquals(0, source.closes)
        assertEquals(0, socket.closes)
        // A second unregister (e.g. after eviction) reports not-present.
        assertFalse(registry.unregister(entry))

        entry.close()
        assertTrue(entry.isClosed)
        assertEquals(1, source.closes)
        assertEquals(1, socket.closes)
    }

    @Test
    fun capOfTwoKeepsTargetAndIndexReads() {
        val registry = MpvInFlightRegistry()
        val targetSource = FakeCloseable()
        val indexSource = FakeCloseable()
        registerPair(registry, targetSource, FakeCloseable())
        registerPair(registry, indexSource, FakeCloseable())

        // Target-block + index concurrency fits the cap: nothing evicted.
        assertEquals(2, registry.activeCount)
        assertEquals(0, targetSource.closes)
        assertEquals(0, indexSource.closes)
    }

    @Test
    fun overCapClosesOldestSupersededOnly() {
        val registry = MpvInFlightRegistry()
        val sources = List(4) { FakeCloseable() }
        val sockets = List(4) { FakeCloseable() }
        val entries = sources.indices.map { registerPair(registry, sources[it], sockets[it]) }

        // Continuous seeks never pile up: each registration past the cap
        // closed exactly the then-oldest pair, newest two stay live.
        assertEquals(2, registry.activeCount)
        assertEquals(1, sources[0].closes)
        assertEquals(1, sockets[0].closes)
        assertEquals(1, sources[1].closes)
        assertEquals(1, sockets[1].closes)
        assertEquals(0, sources[2].closes)
        assertEquals(0, sources[3].closes)
        assertTrue(entries[0].isClosed)
        assertTrue(entries[1].isClosed)
        assertFalse(entries[2].isClosed)
        assertFalse(entries[3].isClosed)
        // Evicted entries are already out of the table.
        assertFalse(registry.unregister(entries[0]))
        assertTrue(registry.unregister(entries[3]))
    }

    @Test
    fun closeAllClosesEveryEntryAndTrackedSocket() {
        val registry = MpvInFlightRegistry()
        val sources = List(2) { FakeCloseable() }
        val sockets = List(2) { FakeCloseable() }
        sources.indices.forEach { registerPair(registry, sources[it], sockets[it]) }
        // A socket still probing / serving direct: tracked, not capped.
        val probing = FakeCloseable()
        registry.track(probing)
        val finished = FakeCloseable()
        registry.track(finished)
        registry.untrack(finished)
        assertEquals(1, registry.trackedCount)

        registry.closeAll()

        assertEquals(0, registry.activeCount)
        assertEquals(0, registry.trackedCount)
        sources.forEach { assertEquals(1, it.closes) }
        sockets.forEach { assertEquals(1, it.closes) }
        assertEquals(1, probing.closes)
        // Untracked before closeAll: already finished, left alone.
        assertEquals(0, finished.closes)
    }

    @Test
    fun repeatedCloseIsIdempotent() {
        val registry = MpvInFlightRegistry()
        val source = FakeCloseable()
        val socket = FakeCloseable()
        val entry = registerPair(registry, source, socket)
        val tracked = FakeCloseable()
        registry.track(tracked)

        registry.closeAll()
        registry.closeAll()
        entry.close()
        entry.close()

        assertEquals(1, source.closes)
        assertEquals(1, socket.closes)
        assertEquals(1, tracked.closes)
    }

    @Test
    fun registerAndTrackAfterCloseAllCloseImmediately() {
        val registry = MpvInFlightRegistry()
        registry.closeAll()

        // A request racing proxy shutdown must not leak a live source:
        // arrival registration closes immediately, and attaching a source
        // afterwards closes that source at once and reports false.
        val source = FakeCloseable()
        val socket = FakeCloseable()
        val entry = registry.registerArrival(socket)
        assertTrue(entry.isClosed)
        assertEquals(1, socket.closes)
        assertFalse(entry.attach(source))
        assertEquals(1, source.closes)
        assertEquals(0, registry.activeCount)

        val late = FakeCloseable()
        registry.track(late)
        assertEquals(1, late.closes)
        assertEquals(0, registry.trackedCount)
    }

    @Test
    fun failingCloserDoesNotStopTheRest() {
        val registry = MpvInFlightRegistry()
        val badSource = FakeCloseable(fail = true)
        val socket = FakeCloseable()
        val otherSource = FakeCloseable()
        registerPair(registry, badSource, socket)
        registerPair(registry, otherSource, FakeCloseable())
        val tracked = FakeCloseable()
        registry.track(tracked)

        registry.closeAll()

        assertEquals(1, badSource.closes)
        assertEquals(1, socket.closes)
        assertEquals(1, otherSource.closes)
        assertEquals(1, tracked.closes)
    }

    @Test
    fun arrivalOrderEvictsProbingOldSeekNotCurrentTarget() {
        val registry = MpvInFlightRegistry()
        // Old seek arrives first and is still probing (no source attached).
        val oldSocket = FakeCloseable()
        val oldEntry = registry.registerArrival(oldSocket)
        // New target + index reads arrive later and attach their sources.
        val targetSource = FakeCloseable()
        val targetEntry = registerPair(registry, targetSource, FakeCloseable())
        val indexSource = FakeCloseable()
        val indexEntry = registerPair(registry, indexSource, FakeCloseable())

        // The delayed old seek — not the current target — is the evicted
        // oldest, even though it would have finished probing last.
        assertTrue(oldEntry.isClosed)
        assertEquals(1, oldSocket.closes)
        assertFalse(targetEntry.isClosed)
        assertFalse(indexEntry.isClosed)
        assertEquals(0, targetSource.closes)
        assertEquals(0, indexSource.closes)
        assertEquals(2, registry.activeCount)
        // When its probe finally lands, attaching closes its source at
        // once and reports false: it must serve nothing.
        val oldSource = FakeCloseable()
        assertFalse(oldEntry.attach(oldSource))
        assertEquals(1, oldSource.closes)
        assertEquals(0, targetSource.closes)
    }

    @Test
    fun closeAllDuringProbeClosesPlaceholderAndLaterAttach() {
        val registry = MpvInFlightRegistry()
        val socket = FakeCloseable()
        val entry = registry.registerArrival(socket)
        assertEquals(1, registry.activeCount)

        // Proxy shutdown while this request is still probing.
        registry.closeAll()

        assertTrue(entry.isClosed)
        assertEquals(1, socket.closes)
        assertEquals(0, registry.activeCount)
        val source = FakeCloseable()
        assertFalse("attach after closeAll must fail", entry.attach(source))
        assertEquals("source closed immediately, never leaked", 1, source.closes)
        // Repeat close stays once-only for both members.
        entry.close()
        registry.closeAll()
        assertEquals(1, socket.closes)
        assertEquals(1, source.closes)
    }

    @Test
    fun attachThenCloseClosesSourceBeforeSocketExactlyOnce() {
        val registry = MpvInFlightRegistry()
        val closeLog = mutableListOf<String>()
        val source = FakeCloseable(name = "source", closeLog = closeLog)
        val socket = FakeCloseable(name = "socket", closeLog = closeLog)
        val entry = registerPair(registry, source, socket)

        entry.close()
        entry.close()

        assertEquals(listOf("source", "socket"), closeLog)
        assertEquals(1, source.closes)
        assertEquals(1, socket.closes)
    }
}
