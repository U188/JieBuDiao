package com.iduanju.jiebudiao.ui.player

import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Timeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class SharedRangeBlockCacheTest {
    @Test
    fun repeatedLengthProbesReuseTheValidatedRangeMetadata() {
        val server = ServerSocket(0)
        val requestCount = AtomicInteger()
        val body = ByteArray(256) { (it and 0xff).toByte() }
        val thread = Thread {
            repeat(1) {
                server.accept().use { socket ->
                    handle(socket, body)
                    requestCount.incrementAndGet()
                }
            }
        }.apply { isDaemon = true; start() }
        val client = OkHttpClient()
        val url = "http://127.0.0.1:${server.localPort}/length?cache-test=${System.nanoTime()}"
        try {
            assertEquals(body.size.toLong(), SharedRangeBlockCache.probeLength(client, url, emptyMap()))
            assertEquals(body.size.toLong(), SharedRangeBlockCache.probeLength(client, url, emptyMap()))
            assertEquals("video/test", SharedRangeBlockCache.responseHeaders(url, emptyMap())["Content-Type"]?.firstOrNull())
            thread.join(1_000)
            assertEquals("cached length must avoid a second CDN RTT", 1, requestCount.get())
        } finally {
            server.close()
            thread.join(1_000)
        }
    }

    @Test
    fun concurrentAndRepeatedExactRangesShareOneFetch() {
        val server = ServerSocket(0)
        val requestCount = AtomicInteger()
        val accepted = CountDownLatch(1)
        val body = ByteArray(256) { (it and 0xff).toByte() }
        val thread = Thread {
            server.accept().use { socket ->
                handle(socket, body)
                requestCount.incrementAndGet()
                accepted.countDown()
            }
        }.apply { isDaemon = true; start() }
        val client = OkHttpClient()
        val url = "http://127.0.0.1:${server.localPort}/resource?cache-test=${System.nanoTime()}"
        val headers = mapOf("Authorization" to "test-secret")
        try {
            val results = arrayOfNulls<ByteArray>(2)
            val gate = CountDownLatch(1)
            val done = CountDownLatch(2)
            repeat(2) { index ->
                Thread {
                    gate.await()
                    results[index] = SharedRangeBlockCache.get(client, url, headers, 0, body.lastIndex.toLong())
                    done.countDown()
                }.apply { isDaemon = true; start() }
            }
            gate.countDown()
            check(done.await(5, TimeUnit.SECONDS)) { "range callers timed out" }
            check(accepted.await(5, TimeUnit.SECONDS)) { "upstream was not called" }
            assertArrayEquals(body, results[0])
            assertArrayEquals(body, results[1])
            assertArrayEquals(body, SharedRangeBlockCache.get(client, url, headers, 0, body.lastIndex.toLong()))
            assertEquals(1, requestCount.get())
        } finally {
            server.close()
            thread.join(1_000)
        }
    }

    // ── C1/C4 fetcher-seam tests (no sockets): request counting across the read, warm and
    // probe entry points, plus the eviction / invalidation-removal paths. The loopback
    // tests above remain the pre-existing baseline and are not extended with new sockets.

    private fun uniqueKey(tag: String) = "test-$tag-${System.nanoTime()}"

    @Test
    fun warmedBlockIsHitByDemandReadWithoutRefetchAcrossSignedUrlRefresh() {
        val client = OkHttpClient()
        val cacheKey = uniqueKey("warm")
        val bytes = ByteArray(128) { it.toByte() }
        val fetches = AtomicInteger()
        val fetcher = { fetches.incrementAndGet(); bytes }
        // Warm write (the get() SharedRangeBlockCache.warm performs) under the old signature.
        assertArrayEquals(bytes, SharedRangeBlockCache.get(client, "https://cdn/v.mp4?sig=OLD", emptyMap(), 0, 127, cacheKey, fetcher))
        assertEquals(1, fetches.get())
        // Demand read after a signed-URL refresh: same episode key, new URL — no refetch,
        // even with a fetcher that would fail if it were called.
        val demand = SharedRangeBlockCache.get(client, "https://cdn/v.mp4?sig=NEW", emptyMap(), 0, 127, cacheKey) {
            fail("demand read must hit the warmed block"); ByteArray(0)
        }
        assertArrayEquals(bytes, demand)
        assertEquals(1, fetches.get())
    }

    @Test
    fun distinctCacheKeysCoexistAndFetchIndependently() {
        val client = OkHttpClient()
        val fetchesA = AtomicInteger()
        val fetchesB = AtomicInteger()
        val a = SharedRangeBlockCache.get(client, "https://cdn/a.mp4", emptyMap(), 0, 15, uniqueKey("a")) { fetchesA.incrementAndGet(); ByteArray(16) { 1 } }
        val b = SharedRangeBlockCache.get(client, "https://cdn/b.mp4", emptyMap(), 0, 15, uniqueKey("b")) { fetchesB.incrementAndGet(); ByteArray(16) { 2 } }
        assertEquals(1, fetchesA.get())
        assertEquals(1, fetchesB.get())
        assertEquals(1, a[0].toInt())
        assertEquals(2, b[0].toInt())
    }

    @Test
    fun failedFetchIsRemovedAndRetrySucceeds() {
        val client = OkHttpClient()
        val cacheKey = uniqueKey("fail")
        val attempts = AtomicInteger()
        val fetcher = {
            if (attempts.incrementAndGet() == 1) throw IOException("boom")
            ByteArray(8) { 9 }
        }
        try {
            SharedRangeBlockCache.get(client, "https://cdn/f.mp4", emptyMap(), 0, 7, cacheKey, fetcher)
            fail("first fetch should throw")
        } catch (expected: IOException) {
            // The failed in-flight entry must be removed, not poison the key.
        }
        assertArrayEquals(ByteArray(8) { 9 }, SharedRangeBlockCache.get(client, "https://cdn/f.mp4", emptyMap(), 0, 7, cacheKey, fetcher))
        assertEquals(2, attempts.get())
        // Success is cached: no third fetch.
        SharedRangeBlockCache.get(client, "https://cdn/f.mp4", emptyMap(), 0, 7, cacheKey, fetcher)
        assertEquals(2, attempts.get())
    }

    @Test
    fun capacityEvictionRemovesLeastRecentlyUsedBlocks() {
        val client = OkHttpClient()
        val cacheKey = uniqueKey("evict")
        val block = 4 * 1024 * 1024
        val fetches = AtomicInteger()
        fun fetchRange(index: Int): ByteArray {
            val start = index.toLong() * block
            return SharedRangeBlockCache.get(client, "https://cdn/big.mp4", emptyMap(), start, start + block - 1, cacheKey) {
                fetches.incrementAndGet(); ByteArray(block) { index.toByte() }
            }
        }
        // 5 x 4 MiB = 20 MiB over the 16 MiB cap: the LRU block (index 0) is evicted.
        repeat(5) { fetchRange(it) }
        assertEquals(5, fetches.get())
        fetchRange(4)
        assertEquals("newest block stays cached", 5, fetches.get())
        fetchRange(0)
        assertEquals("evicted LRU block refetches", 6, fetches.get())
        // Touch block 4 (MRU), then add a sixth block: eviction takes the next LRU, not block 4.
        fetchRange(4)
        fetchRange(5)
        val before = fetches.get()
        fetchRange(4)
        assertEquals("recently used block survives eviction", before, fetches.get())
        fetchRange(1)
        assertTrue("older block was evicted and refetched", fetches.get() > before)
    }

    @Test
    fun probeLengthUnifiesOnCacheKeyAndExpiresAfterTtl() {
        val client = OkHttpClient()
        val cacheKey = uniqueKey("probe")
        val probes = AtomicInteger()
        var now = 1_000_000L
        val originalClock = SharedRangeBlockCache.clockMs
        SharedRangeBlockCache.clockMs = { now }
        try {
            val prober = { probes.incrementAndGet(); 424_242L }
            assertEquals(424_242L, SharedRangeBlockCache.probeLength(client, "https://cdn/v.mp4?sig=OLD", emptyMap(), cacheKey, prober))
            // Refreshed signature, same episode key: cached length, no second probe.
            assertEquals(424_242L, SharedRangeBlockCache.probeLength(client, "https://cdn/v.mp4?sig=NEW", emptyMap(), cacheKey, prober))
            assertEquals(1, probes.get())
            // Past the 5-minute TTL the entry is removed and re-probed (invalidation path).
            now += 5 * 60 * 1000L + 1
            assertEquals(424_242L, SharedRangeBlockCache.probeLength(client, "https://cdn/v.mp4?sig=NEW", emptyMap(), cacheKey, prober))
            assertEquals(2, probes.get())
        } finally {
            SharedRangeBlockCache.clockMs = originalClock
        }
    }

    @Test
    fun failedProbeIsNotCached() {
        val client = OkHttpClient()
        val cacheKey = uniqueKey("probe-fail")
        val probes = AtomicInteger()
        val prober = { if (probes.incrementAndGet() == 1) null else 777L }
        assertNull(SharedRangeBlockCache.probeLength(client, "https://cdn/x.mp4", emptyMap(), cacheKey, prober))
        assertEquals(777L, SharedRangeBlockCache.probeLength(client, "https://cdn/x.mp4", emptyMap(), cacheKey, prober))
        assertEquals(2, probes.get())
    }

    // ── D1 progress / Call-registration tests (no sockets): request counting across the
    // hit, refetch-after-cancel, joiner and shutdown entry points. A cancelled fetch must
    // discard its partial block (nothing cached), and a refetch is exactly one new request.

    /** Minimal OkHttp Call whose cancel() releases a fetcher blocked mid-stream. */
    private class FakeCall : Call {
        val cancelledLatch = CountDownLatch(1)
        @Volatile private var cancelled = false
        override fun request(): Request = Request.Builder().url("https://cdn/fake.mp4").build()
        override fun execute(): Response = throw IOException("fake call has no response")
        override fun enqueue(responseCallback: Callback) = Unit
        override fun cancel() {
            cancelled = true
            cancelledLatch.countDown()
        }
        override fun isExecuted(): Boolean = true
        override fun isCanceled(): Boolean = cancelled
        override fun timeout(): Timeout = Timeout()
        override fun clone(): Call = this
    }

    private class AsyncGet {
        @Volatile var result: ByteArray? = null
        @Volatile var failure: Throwable? = null
        lateinit var thread: Thread
        fun join() {
            thread.join(5_000)
            assertTrue("async get did not finish", !thread.isAlive)
        }
    }

    private fun asyncGet(block: () -> ByteArray): AsyncGet {
        val async = AsyncGet()
        async.thread = Thread {
            try {
                async.result = block()
            } catch (e: Throwable) {
                async.failure = e
            }
        }.apply { isDaemon = true; start() }
        return async
    }

    /** Fetcher that streams 4 bytes, then blocks until its registered Call is cancelled. */
    private fun blockingFetcher(fetches: AtomicInteger, fake: FakeCall): ((Long) -> Unit, (Call) -> Unit) -> ByteArray =
        { onProgress, onCallRegistered ->
            fetches.incrementAndGet()
            onCallRegistered(fake)
            onProgress(4L)
            if (!fake.cancelledLatch.await(5, TimeUnit.SECONDS)) fail("fetch was never cancelled")
            throw IOException("Canceled")
        }

    @Test
    fun registeredCallCancelDiscardsPartialThenRefetchIsBoundedAndHitIsFree() {
        val client = OkHttpClient()
        val cacheKey = uniqueKey("cancel")
        val fetches = AtomicInteger()
        val fake = FakeCall()
        val progress = CopyOnWriteArrayList<Long>()
        val registered = AtomicReference<Call>()
        val registeredLatch = CountDownLatch(1)
        val async = asyncGet {
            SharedRangeBlockCache.getForTest(
                client, "https://cdn/c.mp4", emptyMap(), 0, 7, cacheKey,
                onProgress = { progress.add(it) },
                onCallRegistered = { registered.set(it); registeredLatch.countDown() },
                fetcher = blockingFetcher(fetches, fake),
            )
        }
        assertTrue("call must be registered before the fetch blocks", registeredLatch.await(5, TimeUnit.SECONDS))
        // The registered Call is this caller's guarded view, not the shared
        // underlying Call: cancelling it releases only this interest.
        assertNotSame(fake, registered.get())
        // External cancel (the close/stall path): sole interest, so releasing it
        // is the last one out and aborts the blocked read.
        registered.get().cancel()
        assertTrue("guarded call reports cancelled after release", registered.get().isCanceled())
        assertTrue("last interest leaving cancels the underlying call", fake.isCanceled())
        async.join()
        assertTrue("cancelled fetch must fail", async.failure is IOException)
        assertEquals(listOf(4L), progress.toList())
        assertEquals(1, fetches.get())

        // Refetch entry: the partial block was discarded, so exactly one new request runs.
        val refetchProgress = CopyOnWriteArrayList<Long>()
        val bytes = SharedRangeBlockCache.getForTest(
            client, "https://cdn/c.mp4", emptyMap(), 0, 7, cacheKey,
            onProgress = { refetchProgress.add(it) },
            onCallRegistered = null,
            fetcher = { onProgress, _ -> fetches.incrementAndGet(); onProgress(4L); onProgress(8L); ByteArray(8) { 7 } },
        )
        assertArrayEquals(ByteArray(8) { 7 }, bytes)
        assertEquals(listOf(4L, 8L), refetchProgress.toList())
        assertEquals("cancel + refetch is exactly two requests", 2, fetches.get())

        // Hit entry: no request, and neither callback fires.
        val hitProgress = CopyOnWriteArrayList<Long>()
        var hitCallRegistered = false
        val hit = SharedRangeBlockCache.getForTest(
            client, "https://cdn/c.mp4", emptyMap(), 0, 7, cacheKey,
            onProgress = { hitProgress.add(it) },
            onCallRegistered = { hitCallRegistered = true },
            fetcher = { _, _ -> fail("cache hit must not fetch"); ByteArray(0) },
        )
        assertArrayEquals(ByteArray(8) { 7 }, hit)
        assertEquals(2, fetches.get())
        assertTrue("cache hit reports no progress", hitProgress.isEmpty())
        assertTrue("cache hit registers no call", !hitCallRegistered)
    }

    @Test
    fun joinerSharesOneFetchAndReceivesRegisteredCallAndProgress() {
        val client = OkHttpClient()
        val cacheKey = uniqueKey("join")
        val fetches = AtomicInteger()
        val fake = FakeCall()
        val release = CountDownLatch(1)
        val ownerRegistered = CountDownLatch(1)
        val fetcher: ((Long) -> Unit, (Call) -> Unit) -> ByteArray = { onProgress, onCallRegistered ->
            fetches.incrementAndGet()
            onCallRegistered(fake)
            onProgress(4L)
            if (!release.await(5, TimeUnit.SECONDS)) fail("fetch was never released")
            onProgress(8L)
            ByteArray(8) { 3 }
        }
        val ownerCall = AtomicReference<Call>()
        val owner = asyncGet {
            SharedRangeBlockCache.getForTest(client, "https://cdn/j.mp4", emptyMap(), 0, 7, cacheKey,
                onProgress = null,
                onCallRegistered = { ownerCall.set(it); ownerRegistered.countDown() }, fetcher = fetcher)
        }
        assertTrue(ownerRegistered.await(5, TimeUnit.SECONDS))
        // Joiner arrives mid-flight: dedup hands it its own guarded Call view and
        // the progress so far, over the same single underlying fetch.
        val joinerProgress = CopyOnWriteArrayList<Long>()
        val joinerCall = AtomicReference<Call>()
        val joinerRegistered = CountDownLatch(1)
        val joiner = asyncGet {
            SharedRangeBlockCache.getForTest(client, "https://cdn/j.mp4", emptyMap(), 0, 7, cacheKey,
                onProgress = { joinerProgress.add(it) },
                onCallRegistered = { joinerCall.set(it); joinerRegistered.countDown() },
                fetcher = fetcher)
        }
        assertTrue("joiner must receive the in-flight call", joinerRegistered.await(5, TimeUnit.SECONDS))
        assertNotSame(fake, joinerCall.get())
        assertNotSame("each interest gets its own guarded call", ownerCall.get(), joinerCall.get())
        release.countDown()
        owner.join()
        joiner.join()
        assertArrayEquals(ByteArray(8) { 3 }, owner.result)
        assertArrayEquals(ByteArray(8) { 3 }, joiner.result)
        assertEquals("owner + joiner share exactly one request", 1, fetches.get())
        assertEquals(listOf(4L, 8L), joinerProgress.toList())
    }

    @Test
    fun cancelInFlightCallsAndShutdownAbortFetchesAndAllowBoundedRefetch() {
        val client = OkHttpClient()
        // cancelInFlightCalls entry.
        val cancelKey = uniqueKey("cancel-all")
        val cancelFetches = AtomicInteger()
        val cancelFake = FakeCall()
        val cancelRegistered = CountDownLatch(1)
        val cancelled = asyncGet {
            SharedRangeBlockCache.getForTest(client, "https://cdn/ca.mp4", emptyMap(), 0, 7, cancelKey,
                onProgress = null, onCallRegistered = { cancelRegistered.countDown() },
                fetcher = blockingFetcher(cancelFetches, cancelFake))
        }
        assertTrue(cancelRegistered.await(5, TimeUnit.SECONDS))
        SharedRangeBlockCache.cancelInFlightCalls()
        cancelled.join()
        assertTrue(cancelFake.isCanceled())
        assertTrue("cancelled fetch must fail", cancelled.failure is IOException)
        assertEquals(1, cancelFetches.get())
        SharedRangeBlockCache.getForTest(client, "https://cdn/ca.mp4", emptyMap(), 0, 7, cancelKey,
            onProgress = null, onCallRegistered = null,
            fetcher = { _, _ -> cancelFetches.incrementAndGet(); ByteArray(8) { 5 } })
        assertEquals("refetch after cancel-all is exactly one more request", 2, cancelFetches.get())

        // shutdown entry: cancels in-flight calls, then the cache keeps working.
        val shutdownKey = uniqueKey("shutdown")
        val shutdownFetches = AtomicInteger()
        val shutdownFake = FakeCall()
        val shutdownRegistered = CountDownLatch(1)
        val shutDown = asyncGet {
            SharedRangeBlockCache.getForTest(client, "https://cdn/sd.mp4", emptyMap(), 0, 7, shutdownKey,
                onProgress = null, onCallRegistered = { shutdownRegistered.countDown() },
                fetcher = blockingFetcher(shutdownFetches, shutdownFake))
        }
        assertTrue(shutdownRegistered.await(5, TimeUnit.SECONDS))
        SharedRangeBlockCache.shutdown()
        shutDown.join()
        assertTrue(shutdownFake.isCanceled())
        assertTrue("shutdown-aborted fetch must fail", shutDown.failure is IOException)
        val after = SharedRangeBlockCache.getForTest(client, "https://cdn/sd.mp4", emptyMap(), 0, 7, shutdownKey,
            onProgress = null, onCallRegistered = null,
            fetcher = { _, _ -> shutdownFetches.incrementAndGet(); ByteArray(8) { 6 } })
        assertArrayEquals(ByteArray(8) { 6 }, after)
        assertEquals(2, shutdownFetches.get())
    }

    // ── Partial block + interest reference-count tests (no sockets): owner and
    // joiner share one PartialBlock publishing landed bytes chunk by chunk, and
    // one consumer closing must not cancel the shared fetch for the others.

    @Test
    fun partialPublishesMonotonicallyAndIsSharedByOwnerAndJoiner() {
        val client = OkHttpClient()
        val cacheKey = uniqueKey("partial")
        val size = 64 * 1024
        val pattern = ByteArray(size) { (it % 251).toByte() }
        val fetches = AtomicInteger()
        val ownerPartial = AtomicReference<SharedRangeBlockCache.PartialBlock>()
        val stage1 = CountDownLatch(1)
        val go1 = CountDownLatch(1)
        val stage2 = CountDownLatch(1)
        val go2 = CountDownLatch(1)
        // Mirrors the real fetch: copy the chunk into the preallocated buffer
        // first, then emit progress, which publishes the copied prefix.
        val fetcher: ((Long) -> Unit, (Call) -> Unit) -> ByteArray = { onProgress, _ ->
            fetches.incrementAndGet()
            val buffer = ownerPartial.get().buffer
            System.arraycopy(pattern, 0, buffer, 0, 16 * 1024)
            onProgress(16L * 1024)
            stage1.countDown()
            if (!go1.await(5, TimeUnit.SECONDS)) fail("stage 1 never released")
            System.arraycopy(pattern, 16 * 1024, buffer, 16 * 1024, 32 * 1024)
            onProgress(48L * 1024)
            onProgress(16L * 1024) // regressing emit must not unpublish bytes
            stage2.countDown()
            if (!go2.await(5, TimeUnit.SECONDS)) fail("stage 2 never released")
            System.arraycopy(pattern, 48 * 1024, buffer, 48 * 1024, 16 * 1024)
            onProgress(size + 4096L) // overshooting emit clamps to the block length
            pattern.copyOf()
        }
        val owner = asyncGet {
            SharedRangeBlockCache.getForTest(client, "https://cdn/p.mp4", emptyMap(), 0, size - 1L, cacheKey,
                onProgress = null, onCallRegistered = null,
                onInterest = { ownerPartial.set(it.partial) }, fetcher = fetcher)
        }
        assertTrue(stage1.await(5, TimeUnit.SECONDS))
        // Joiner mid-flight: same partial instance, already-published prefix readable.
        val joinerPartial = AtomicReference<SharedRangeBlockCache.PartialBlock>()
        val joinerAttached = CountDownLatch(1)
        val joiner = asyncGet {
            SharedRangeBlockCache.getForTest(client, "https://cdn/p.mp4", emptyMap(), 0, size - 1L, cacheKey,
                onProgress = null, onCallRegistered = null,
                onInterest = { joinerPartial.set(it.partial); joinerAttached.countDown() }, fetcher = fetcher)
        }
        assertTrue(joinerAttached.await(5, TimeUnit.SECONDS))
        assertSame("owner and joiner share one partial handle", ownerPartial.get(), joinerPartial.get())
        val partial = joinerPartial.get()
        assertEquals(16 * 1024, partial.publishedBytes)
        assertEquals(SharedRangeBlockCache.PartialBlock.State.RUNNING, partial.state)
        val prefix = ByteArray(16 * 1024)
        assertEquals(prefix.size, partial.copyPublishedTo(prefix, 0, 0, prefix.size))
        assertArrayEquals(pattern.copyOfRange(0, prefix.size), prefix)
        assertEquals("nothing past the published frontier", 0, partial.copyPublishedTo(ByteArray(8), 0, 16 * 1024, 8))

        go1.countDown()
        assertTrue(stage2.await(5, TimeUnit.SECONDS))
        assertEquals("published bytes never regress", 48 * 1024, partial.publishedBytes)
        assertEquals(SharedRangeBlockCache.PartialBlock.State.RUNNING, partial.state)

        go2.countDown()
        owner.join()
        joiner.join()
        assertArrayEquals(pattern, owner.result)
        assertArrayEquals(pattern, joiner.result)
        assertEquals("owner + joiner share exactly one request", 1, fetches.get())
        assertEquals("published bytes clamp to the block length", size, partial.publishedBytes)
        assertEquals(SharedRangeBlockCache.PartialBlock.State.COMPLETED, partial.state)
        assertTrue(partial.isComplete)
        assertNull(partial.failure)
    }

    @Test
    fun closingOneJoinerDoesNotCancelFetchAndLastReleaseCancels() {
        val client = OkHttpClient()
        val cacheKey = uniqueKey("interest")
        val fetches = AtomicInteger()
        val fake = FakeCall()
        val ownerInterest = AtomicReference<SharedRangeBlockCache.FetchInterest>()
        val ownerRegistered = CountDownLatch(1)
        // Owner stands in for an earlier prefetch; the joiner is the new open
        // that joined the same block and then closes first.
        val owner = asyncGet {
            SharedRangeBlockCache.getForTest(client, "https://cdn/i.mp4", emptyMap(), 0, 7, cacheKey,
                onProgress = null,
                onCallRegistered = { ownerRegistered.countDown() },
                onInterest = { ownerInterest.set(it) },
                fetcher = blockingFetcher(fetches, fake))
        }
        assertTrue(ownerRegistered.await(5, TimeUnit.SECONDS))
        val joinerCall = AtomicReference<Call>()
        val joinerRegistered = CountDownLatch(1)
        val joiner = asyncGet {
            SharedRangeBlockCache.getForTest(client, "https://cdn/i.mp4", emptyMap(), 0, 7, cacheKey,
                onProgress = null,
                onCallRegistered = { joinerCall.set(it); joinerRegistered.countDown() },
                fetcher = blockingFetcher(fetches, fake))
        }
        assertTrue(joinerRegistered.await(5, TimeUnit.SECONDS))

        // Joiner closes: only its interest leaves, the fetch and owner survive.
        joinerCall.get().cancel()
        joiner.join()
        assertTrue("released joiner unblocks with a failure", joiner.failure is IOException)
        assertFalse("closing one joiner must not cancel the shared fetch", fake.isCanceled())
        Thread.sleep(150)
        assertTrue("owner is still waiting on the surviving fetch", owner.thread.isAlive)
        assertEquals(1, fetches.get())

        // Last interest leaves: now the underlying Call is cancelled.
        ownerInterest.get().release()
        owner.join()
        assertTrue("last release cancels the underlying call", fake.isCanceled())
        assertTrue(owner.failure is IOException)
        val partial = ownerInterest.get().partial
        assertEquals(SharedRangeBlockCache.PartialBlock.State.FAILED, partial.state)
        assertNotNull(partial.failure)

        // The discarded partial was never cached: exactly one refetch, then a hit.
        val bytes = SharedRangeBlockCache.getForTest(client, "https://cdn/i.mp4", emptyMap(), 0, 7, cacheKey,
            onProgress = null, onCallRegistered = null,
            fetcher = { _, _ -> fetches.incrementAndGet(); ByteArray(8) { 4 } })
        assertArrayEquals(ByteArray(8) { 4 }, bytes)
        assertEquals(2, fetches.get())
        SharedRangeBlockCache.getForTest(client, "https://cdn/i.mp4", emptyMap(), 0, 7, cacheKey,
            onProgress = null, onCallRegistered = null,
            fetcher = { _, _ -> fail("complete block must be cached"); ByteArray(0) })
        assertEquals(2, fetches.get())
    }

    @Test
    fun failedFetchPartialIsNotCachedAndFailureIsVisibleThenRetrySucceeds() {
        val client = OkHttpClient()
        val cacheKey = uniqueKey("partial-fail")
        val fetches = AtomicInteger()
        val interest = AtomicReference<SharedRangeBlockCache.FetchInterest>()
        try {
            SharedRangeBlockCache.getForTest(client, "https://cdn/pf.mp4", emptyMap(), 0, 7, cacheKey,
                onProgress = null, onCallRegistered = null,
                onInterest = { interest.set(it) },
                fetcher = { onProgress, _ ->
                    fetches.incrementAndGet()
                    // Half the block lands and publishes, then the fetch dies.
                    interest.get().partial.buffer.fill(9, 0, 4)
                    onProgress(4L)
                    throw IOException("boom")
                })
            fail("failing fetch should throw")
        } catch (expected: IOException) {
            assertEquals("boom", expected.message)
        }
        val partial = interest.get().partial
        assertEquals(4, partial.publishedBytes)
        assertEquals(SharedRangeBlockCache.PartialBlock.State.FAILED, partial.state)
        assertTrue(partial.isFailed)
        assertEquals("boom", partial.failure?.message)

        // Partial never entered the cache: the same range retries with one new
        // fetch, and the complete block then caches exactly as before.
        val bytes = SharedRangeBlockCache.getForTest(client, "https://cdn/pf.mp4", emptyMap(), 0, 7, cacheKey,
            onProgress = null, onCallRegistered = null,
            fetcher = { _, _ -> fetches.incrementAndGet(); ByteArray(8) { 9 } })
        assertArrayEquals(ByteArray(8) { 9 }, bytes)
        assertEquals(2, fetches.get())
        SharedRangeBlockCache.getForTest(client, "https://cdn/pf.mp4", emptyMap(), 0, 7, cacheKey,
            onProgress = null, onCallRegistered = null,
            fetcher = { _, _ -> fail("complete block must be cached"); ByteArray(0) })
        assertEquals(2, fetches.get())
    }

    @Test
    fun terminalCancelFetchCancelsUnderlyingCallDespiteRemainingInterests() {
        val client = OkHttpClient()
        val cacheKey = uniqueKey("terminal")
        val fetches = AtomicInteger()
        val fake = FakeCall()
        val ownerRegistered = CountDownLatch(1)
        val owner = asyncGet {
            SharedRangeBlockCache.getForTest(client, "https://cdn/t.mp4", emptyMap(), 0, 7, cacheKey,
                onProgress = null, onCallRegistered = { ownerRegistered.countDown() },
                fetcher = blockingFetcher(fetches, fake))
        }
        assertTrue(ownerRegistered.await(5, TimeUnit.SECONDS))
        val joinerInterest = AtomicReference<SharedRangeBlockCache.FetchInterest>()
        val joinerAttached = CountDownLatch(1)
        val joiner = asyncGet {
            SharedRangeBlockCache.getForTest(client, "https://cdn/t.mp4", emptyMap(), 0, 7, cacheKey,
                onProgress = null, onCallRegistered = null,
                onInterest = { joinerInterest.set(it); joinerAttached.countDown() },
                fetcher = blockingFetcher(fetches, fake))
        }
        assertTrue(joinerAttached.await(5, TimeUnit.SECONDS))
        // Stall terminal judgement against the connection itself: cancels the
        // underlying Call even though the owner still holds an interest.
        joinerInterest.get().cancelFetch()
        owner.join()
        joiner.join()
        assertTrue(fake.isCanceled())
        assertTrue(owner.failure is IOException)
        assertTrue(joiner.failure is IOException)
        assertEquals(1, fetches.get())
    }

    @Test
    fun releasingSoleInterestBeforeFetchStartsIssuesNoRequest() {
        val client = OkHttpClient()
        val cacheKey = uniqueKey("pre-release")
        val fetches = AtomicInteger()
        try {
            SharedRangeBlockCache.getForTest(client, "https://cdn/pr.mp4", emptyMap(), 0, 7, cacheKey,
                onProgress = null, onCallRegistered = null,
                // Close lands before the owner even starts the fetch task.
                onInterest = { it.release() },
                fetcher = { _, _ -> fetches.incrementAndGet(); ByteArray(8) { 1 } })
            fail("released-before-start fetch should throw")
        } catch (expected: IOException) {
            assertEquals("Canceled", expected.message)
        }
        assertEquals("no upstream request is issued for nobody", 0, fetches.get())
        // The abandoned flight was unmapped, so the same range fetches fresh.
        val bytes = SharedRangeBlockCache.getForTest(client, "https://cdn/pr.mp4", emptyMap(), 0, 7, cacheKey,
            onProgress = null, onCallRegistered = null,
            fetcher = { _, _ -> fetches.incrementAndGet(); ByteArray(8) { 1 } })
        assertArrayEquals(ByteArray(8) { 1 }, bytes)
        assertEquals(1, fetches.get())
    }

    @Test
    fun newGetAfterTerminalCancelStartsFreshFetchInsteadOfJoiningDoomedFlight() {
        val client = OkHttpClient()
        val cacheKey = uniqueKey("doomed-join")
        val fetches = AtomicInteger()
        val fake = FakeCall()
        val ownerInterest = AtomicReference<SharedRangeBlockCache.FetchInterest>()
        val ownerRegistered = CountDownLatch(1)
        val cancelSeen = CountDownLatch(1)
        val allowOwnerExit = CountDownLatch(1)
        // Owner fetch blocks until the terminal cancel lands, then holds the
        // doomed flight mapped (owner cleanup has not run) until released.
        val owner = asyncGet {
            SharedRangeBlockCache.getForTest(client, "https://cdn/dj.mp4", emptyMap(), 0, 7, cacheKey,
                onProgress = null,
                onCallRegistered = { ownerRegistered.countDown() },
                onInterest = { ownerInterest.set(it) },
                fetcher = { _, onCallRegistered ->
                    fetches.incrementAndGet()
                    onCallRegistered(fake)
                    if (!fake.cancelledLatch.await(5, TimeUnit.SECONDS)) fail("fetch was never cancelled")
                    cancelSeen.countDown()
                    if (!allowOwnerExit.await(5, TimeUnit.SECONDS)) fail("owner exit was never released")
                    throw IOException("Canceled")
                })
        }
        assertTrue(ownerRegistered.await(5, TimeUnit.SECONDS))
        // Stall terminal judgement: cancelRequested is set and the underlying
        // Call is cancelled, but the flight is still in the in-flight map.
        ownerInterest.get().cancelFetch()
        assertTrue(cancelSeen.await(5, TimeUnit.SECONDS))

        // A new seek/open in this window must not join the doomed flight (and
        // eat its Canceled, burning a retry): it starts a fresh fetch at once,
        // while the cancelled owner is still tearing down.
        val freshFetchStarted = CountDownLatch(1)
        val fresh = asyncGet {
            SharedRangeBlockCache.getForTest(client, "https://cdn/dj.mp4", emptyMap(), 0, 7, cacheKey,
                onProgress = null, onCallRegistered = null,
                fetcher = { _, _ ->
                    fetches.incrementAndGet()
                    freshFetchStarted.countDown()
                    ByteArray(8) { 7 }
                })
        }
        val freshStarted = freshFetchStarted.await(5, TimeUnit.SECONDS)
        allowOwnerExit.countDown()
        owner.join()
        fresh.join()
        assertTrue("new get must start a fresh fetch, not join the cancelled flight", freshStarted)
        assertTrue(owner.failure is IOException)
        assertArrayEquals(ByteArray(8) { 7 }, fresh.result)
        assertEquals("cancelled fetch + fresh fetch is exactly two requests", 2, fetches.get())

        // The doomed flight's cleanup must not evict the fresh block: a hit.
        SharedRangeBlockCache.getForTest(client, "https://cdn/dj.mp4", emptyMap(), 0, 7, cacheKey,
            onProgress = null, onCallRegistered = null,
            fetcher = { _, _ -> fail("fresh complete block must be cached"); ByteArray(0) })
        assertEquals(2, fetches.get())
    }

    @Test
    fun tryAcquireRejectsFlightAfterLastReleaseTerminalCancelAndFailure() {
        // Last interest leaving sets cancelRequested before onAbandoned unmaps
        // the flight; a joiner in that window must be rejected.
        val abandoned = SharedRangeBlockCache.InFlightFetch("https://cdn/a.mp4", emptyMap(), 0, 7)
        abandoned.acquire().release()
        assertNull("flight abandoned by its last interest must reject joiners", abandoned.tryAcquire())

        val stalled = SharedRangeBlockCache.InFlightFetch("https://cdn/b.mp4", emptyMap(), 0, 7)
        val stalledInterest = stalled.acquire()
        stalledInterest.cancelFetch()
        assertNull("terminally cancelled flight must reject joiners", stalled.tryAcquire())
        stalledInterest.release()

        val failed = SharedRangeBlockCache.InFlightFetch("https://cdn/c.mp4", emptyMap(), 0, 7)
        val failedInterest = failed.acquire()
        failed.partial.fail(IOException("boom"))
        assertNull("failed flight must reject joiners", failed.tryAcquire())
        failedInterest.release()
    }

    private fun handle(socket: Socket, bytes: ByteArray) {
        val input = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.ISO_8859_1))
        var range = ""
        while (true) {
            val line = input.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Range:", true)) range = line.substringAfter(':').trim()
        }
        val match = Regex("bytes=(\\d+)-(\\d+)").matchEntire(range) ?: error("unexpected range $range")
        val start = match.groupValues[1].toInt()
        val end = match.groupValues[2].toInt()
        val payload = bytes.copyOfRange(start, end + 1)
        val output = socket.getOutputStream()
        output.write("HTTP/1.1 206 Partial Content\r\nContent-Type: video/test\r\nContent-Length: ${payload.size}\r\nContent-Range: bytes $start-$end/${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        output.write(payload)
        output.flush()
    }
}
