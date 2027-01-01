package com.iduanju.jiebudiao.novel

import com.iduanju.jiebudiao.core.novel.*
import com.iduanju.jiebudiao.core.plugin.PluginException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Task scheduling for [NovelScreen]: shared busy/error state plus generation-scoped read and rank jobs.
 * Read/rank/prefetch are still cancelled by the screen on dispose (home pager recreates the page);
 * downloads live in [viewModelScope] so they survive configuration changes.
 */
class NovelViewModel : ViewModel() {
    private var working by mutableStateOf(false)
    private var readJob by mutableStateOf<Job?>(null)
    val busy get() = working || readJob != null
    var error by mutableStateOf<String?>(null)
    var readGeneration by mutableIntStateOf(0)
        private set
    var rankGeneration by mutableIntStateOf(0)
    var rankJob by mutableStateOf<Job?>(null)
    var rankBusy by mutableStateOf(false)
    var rankError by mutableStateOf<String?>(null)

    var downloadError by mutableStateOf<String?>(null)
    var downloadBusy by mutableStateOf(false)
    var downloadDone by mutableIntStateOf(0)
    var downloadKey by mutableStateOf("")
    var downloadRange by mutableStateOf(IntRange.EMPTY)
    var downloadPlan by mutableStateOf(emptyList<Int>())
    var downloadJob by mutableStateOf<Job?>(null)
    var prefetchJob by mutableStateOf<Job?>(null)
    private var prefetchKey = ""

    fun stopSourceTasks(ids: Set<String>) {
        if (ids.any { downloadKey.startsWith("$it|") }) downloadJob?.cancel()
        if (ids.any { prefetchKey.startsWith("$it|") }) prefetchJob?.cancel()
        searchResults.clear()
    }

    suspend fun stopBookTasks(keys: Set<String>) {
        val jobs = listOfNotNull(downloadJob?.takeIf { downloadKey in keys }, prefetchJob?.takeIf { prefetchKey in keys })
        jobs.forEach { it.cancel() }
        jobs.forEach { it.join() }
    }

    var shelfRevision by mutableIntStateOf(0)
    internal val searchResults = NovelSearchResults()

    fun submitSearch(sources: List<NovelSource>, query: String) =
        searchResults.submit(viewModelScope, sources, query)

    internal fun download(cache: NovelCache, source: NovelSource, book: NovelHit, chapters: List<NovelChapter>,
                          range: IntRange, save: suspend () -> Unit) {
        if (downloadBusy) return
        if (!SourceMemo.enabled(source)) {
            downloadError = "书源已停用，已下载章节保留"
            return
        }
        downloadBusy = true
        downloadKey = "${source.id}|${book.url}"
        downloadError = null
        downloadRange = range
        downloadPlan = emptyList()
        downloadDone = 0
        val revision = cache.revision(source.id, book.url)
        downloadJob = viewModelScope.launch {
            try {
                save()
                downloadPlan = withContext(Dispatchers.IO) {
                    val existing = cache.cachedIndices(source.id, book.url, chapters)
                    range.filter { it in chapters.indices && it !in existing }
                }
                val batch = if (source.supportsContentBatch) source.maxBatchSize.coerceAtLeast(2) else 1
                withContext(Dispatchers.IO) {
                    val active = currentCoroutineContext()
                    for (indices in downloadPlan.chunked(batch)) {
                        active.ensureActive()
                        if (!SourceMemo.enabled(source)) throw CancellationException("书源已停用")
                        val fetched = if (batch > 1) try {
                            NovelSources.contentBatch(source, indices.map { chapters[it] }, book.url, book.name)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            emptyMap()
                        } else emptyMap()
                        for (index in indices) {
                            val chapter = chapters[index]
                            fun load() = cache.load(source.id, book.url, chapter.url, { active.ensureActive() }, revision) {
                                if (!SourceMemo.enabled(source)) throw CancellationException("书源已停用")
                                fetched[chapter.url] ?: NovelSources.content(source, chapter, chapters.getOrNull(index + 1)?.url, book.url, book.name)
                            }
                            try { load() } catch (exception: Exception) {
                                val pluginError = exception as? PluginException ?: exception.cause as? PluginException
                                if (exception is CancellationException || pluginError?.code != "E_RATE_LIMIT") throw exception
                                kotlinx.coroutines.delay(1800)
                                load()
                            }
                            downloadDone++
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                downloadError = "已暂停"
                throw cancelled
            } catch (exception: Exception) {
                downloadError = "下载中断：${exception.message}，已完成章节保留"
            } finally { downloadBusy = false }
        }
    }

    /** Warms the next [count] chapters after [index]; one failed neighbor must not starve the rest. */
    fun prefetchFrom(cache: NovelCache, s: NovelSource, book: NovelHit, toc: List<NovelChapter>, index: Int, count: Int) {
        prefetchJob?.cancel()
        if (count <= 0 || !s.enabled) return
        prefetchKey = "${s.id}|${book.url}"
        val revision = cache.revision(s.id, book.url)
        prefetchJob = viewModelScope.launch(Dispatchers.IO) {
            val active = currentCoroutineContext()
            for (i in NovelPrefetchPlan.indices(index, toc.size, count)) {
                active.ensureActive()
                if (!SourceMemo.enabled(s)) break
                try {
                    cache.load(s.id, book.url, toc[i].url, { active.ensureActive() }, revision) {
                        NovelSources.content(s, toc[i], toc.getOrNull(i + 1)?.url, book.url, book.name)
                    }
                } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            }
        }
    }

    fun launchTask(context: CoroutineContext = EmptyCoroutineContext, block: suspend CoroutineScope.() -> Unit): Job =
        viewModelScope.launch(context, block = block)

    fun work(block: suspend () -> Unit) {
        if (busy) return
        working = true; error = null
        viewModelScope.launch {
            try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: "操作失败" }
            finally { working = false }
        }
    }

    fun cancelRead() {
        readGeneration++
        val previous = readJob
        readJob = null
        previous?.cancel()
    }

    // Chapter jumps always preempt any slow in-flight chapter load instead of silently dropping clicks.
    fun launchRead(block: suspend () -> Unit) {
        cancelRead()
        val token = readGeneration
        error = null
        val task = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { if (token == readGeneration) error = e.message ?: "章节读取失败" }
            finally { if (token == readGeneration) readJob = null }
        }
        readJob = task
        task.start()
    }

    // Rank/search jobs are cancellable and generation-scoped. An old source response (including
    // A → B → A switches) must not replace the newest filter selection or clear its busy state.
    fun rankWork(block: suspend (Int) -> Unit) {
        rankJob?.cancel(); val token = ++rankGeneration; rankBusy = true; rankError = null
        rankJob = viewModelScope.launch {
            try { block(token) } catch (e: CancellationException) { throw e } catch (e: Exception) { if (token == rankGeneration) rankError = e.message ?: "加载失败" }
            finally { if (token == rankGeneration) rankBusy = false }
        }
    }

    override fun onCleared() {
        rankGeneration++
        cancelRead()
        rankJob?.cancel()
        prefetchJob?.cancel()
        downloadJob?.cancel()
        searchResults.stop()
    }
}
