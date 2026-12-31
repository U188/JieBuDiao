package com.iduanju.jiebudiao.novel

import androidx.compose.runtime.*
import com.iduanju.jiebudiao.core.novel.NovelHit
import com.iduanju.jiebudiao.core.novel.NovelSource
import com.iduanju.jiebudiao.core.novel.NovelSources
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

internal data class SearchEdition(val source: NovelSource, val book: NovelHit)
internal fun NovelHit.sameWorkAs(other: NovelHit): Boolean = name.trim() == other.name.trim() &&
    (author.isBlank() || other.author.isBlank() || author.trim() == other.author.trim())
internal val NovelSource.searchable: Boolean
    get() = enabled && (isPlugin || isRSS || isJsSource || json.optString("searchUrl").isNotBlank())
internal data class BookMatches(val editions: List<SearchEdition>) {
    val first get() = editions.first()
}

/**
 * Bounded, off-main-thread multi-source novel search aggregator:
 * - Fixed worker pool (never spawns thousands of coroutines at once)
 * - Per-source hard timeout + interruptible IO (a hung source cannot starve workers or freeze UI)
 * - O(1) hash-bucket deduplication on Dispatchers.Default (eliminates O(N^2) main-thread stalls)
 */
internal class NovelSearchResults(private val editionOf: NovelHit? = null) {
    var groups by mutableStateOf(emptyList<BookMatches>())
        private set
    var total by mutableIntStateOf(0)
        private set
    var finished by mutableIntStateOf(0)
        private set
    var failures by mutableIntStateOf(0)
        private set
    var running by mutableStateOf(false)
        private set
    var hasMore by mutableStateOf(false)
        private set
    private class Branch(val source: NovelSource) {
        val seen = HashSet<String>()
        var page = 1
        var more = true
        var failed = false
    }
    private class Session(val scope: CoroutineScope, val term: String, val branches: List<Branch>) {
        val buckets = ArrayList<MutableList<SearchEdition>>()
        val sourceIds = ArrayList<HashSet<String>>()
        val byName = HashMap<String, MutableList<Int>>()
    }
    private var session: Session? = null
    private var job: Job? = null
    private var generation = 0

    fun clear() {
        generation++
        job?.cancel()
        job = null
        session = null
        hasMore = false
        groups = emptyList()
        total = 0
        finished = 0
        failures = 0
        running = false
    }

    /** Stops in-flight workers while preserving results already collected. */
    fun stop() {
        job?.cancel()
    }

    fun submit(scope: CoroutineScope, sources: List<NovelSource>, query: String) {
        val term = query.trim()
        if (term.isEmpty()) return
        clear()
        val branches = sources.filter { it.searchable }.distinctBy { it.id }.map(::Branch)
        session = Session(scope, term, branches)
        loadMore()
    }

    fun loadMore(retry: Boolean = false) {
        if (running) return
        val current = session ?: return
        val term = current.term
        val searchable = current.branches.filter { it.more && it.failed == retry }
        if (searchable.isEmpty()) return
        val token = generation
        total = searchable.size
        finished = 0
        running = true

        job = current.scope.launch(Dispatchers.Default) {
            val mergeLock = Any()
            val buckets = current.buckets
            val sourceIds = current.sourceIds
            val byName = current.byName
            val doneCount = AtomicInteger(0)
            val failCount = AtomicInteger(current.branches.count { it.failed })
            val dirty = AtomicBoolean(false)
            val firstHits = AtomicBoolean(false)

            fun addHits(source: NovelSource, hits: List<NovelHit>) {
                if (hits.isEmpty()) return
                synchronized(mergeLock) {
                    for (hit in hits) {
                        if (editionOf != null && !hit.sameWorkAs(editionOf)) continue
                        val editionKey = if (editionOf == null) source.id else source.id + "\n" + hit.url
                        val normName = hit.name.trim()
                        if (normName.isEmpty()) continue
                        val normAuthor = hit.author.trim()
                        val candidates = byName[normName]
                        var targetIdx = -1
                        if (candidates != null) {
                            for (idx in candidates) {
                                val firstAuthor = buckets[idx][0].book.author.trim()
                                if (firstAuthor.isEmpty() || normAuthor.isEmpty() || firstAuthor == normAuthor) {
                                    targetIdx = idx
                                    break
                                }
                            }
                        }
                        if (targetIdx >= 0) {
                            if (sourceIds[targetIdx].add(editionKey)) {
                                buckets[targetIdx].add(SearchEdition(source, hit))
                                dirty.set(true)
                            }
                        } else {
                            val idx = buckets.size
                            buckets.add(mutableListOf(SearchEdition(source, hit)))
                            sourceIds.add(hashSetOf(editionKey))
                            byName.getOrPut(normName) { ArrayList(2) }.add(idx)
                            dirty.set(true)
                        }
                    }
                    if (buckets.isNotEmpty()) firstHits.set(true)
                }
            }

            fun buildSnapshot(): List<BookMatches> = synchronized(mergeLock) {
                buckets.map { BookMatches(it.toList()) }.sortedWith(
                    compareBy<BookMatches> {
                        val b = it.first.book
                        when {
                            b.name == term -> 0
                            term in b.name || b.author == term -> 1
                            else -> 2
                        }
                    }.thenByDescending { it.editions.size },
                )
            }

            suspend fun publish(forceSort: Boolean) {
                val snap = if (forceSort || dirty.getAndSet(false)) buildSnapshot() else null
                val done = doneCount.get()
                val fails = failCount.get()
                withContext(Dispatchers.Main.immediate) {
                    if (token != generation) return@withContext
                    if (snap != null) groups = snap
                    finished = done
                    failures = fails
                }
            }

            val flusher = launch {
                var publishedFirst = false
                while (isActive) {
                    delay(if (!publishedFirst) 120L else UI_FLUSH_INTERVAL_MS)
                    if (!publishedFirst && firstHits.get()) publishedFirst = true
                    publish(forceSort = false)
                }
            }

            try {
                val queue = Channel<Branch>(Channel.UNLIMITED)
                searchable.forEach { queue.trySend(it) }
                queue.close()

                val workerCount = minOf(WORKER_COUNT, searchable.size)
                val workers = List(workerCount) {
                    launch(Dispatchers.IO) {
                        for (branch in queue) {
                            ensureActive()
                            val response = try {
                                withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                                    runInterruptible(Dispatchers.IO) {
                                        NovelSources.searchPage(branch.source, term, branch.page, batchMode = true)
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                            if (response == null) {
                                if (!branch.failed) failCount.incrementAndGet()
                                branch.failed = true
                            } else {
                                if (branch.failed) failCount.decrementAndGet()
                                branch.failed = false
                                val fresh = response.first.filter { branch.seen.add(it.url) }
                                branch.more = response.second && fresh.isNotEmpty()
                                branch.page++
                                addHits(branch.source, fresh)
                            }
                            doneCount.incrementAndGet()
                        }
                    }
                }
                workers.forEach { it.join() }
            } finally {
                flusher.cancel()
                val snapshot = buildSnapshot()
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    if (token != generation) return@withContext
                    groups = snapshot
                    finished = doneCount.get()
                    failures = failCount.get()
                    hasMore = current.branches.any { it.more && !it.failed }
                    running = false
                }
            }
        }
    }

    private companion object {
        const val WORKER_COUNT = 6
        const val SOURCE_TIMEOUT_MS = 12_000L
        const val UI_FLUSH_INTERVAL_MS = 250L
    }
}
