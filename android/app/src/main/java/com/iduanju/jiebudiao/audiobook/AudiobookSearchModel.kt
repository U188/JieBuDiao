package com.iduanju.jiebudiao.audiobook

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.core.plugin.AudiobookSearchPage
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal data class AudiobookSearchSource(val id: String, val name: String, val version: String, val searchable: Boolean, val notice: String = "")
internal class AudiobookSearchResult(val source: AudiobookSearchSource) {
    val seen = hashSetOf<String>()
    var items by mutableStateOf<List<Audiobook>>(emptyList())
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var hasMore by mutableStateOf(false)
    var loaded by mutableStateOf(false)
    var nextPage = 1
}

/** Jobs are owned by a submitted query; late responses cannot replace a newer query. */
internal class AudiobookSearchController(
    private val scope: CoroutineScope,
    private val search: suspend (String, String, Int) -> AudiobookSearchPage,
) {
    var query by mutableStateOf(""); private set
    var results by mutableStateOf<List<AudiobookSearchResult>>(emptyList()); private set
    private var sources = emptyList<AudiobookSearchSource>()
    private var generation = 0
    private val jobs = mutableListOf<Job>()
    private val permits = Semaphore(3)

    fun submit(keyword: String, targets: List<AudiobookSearchSource>, force: Boolean = false) {
        val text = keyword.trim()
        if (!force && text == query && targets == sources) return
        generation++
        jobs.forEach { it.cancel() }; jobs.clear()
        query = text; sources = targets
        results = if (text.isBlank()) emptyList() else targets.map(::AudiobookSearchResult)
        results.filter { it.source.searchable }.forEach(::load)
    }

    fun load(result: AudiobookSearchResult) {
        if (result !in results || result.busy || !result.source.searchable || (result.loaded && !result.hasMore)) return
        val token = generation
        val keyword = query
        val page = result.nextPage
        result.busy = true; result.error = null
        jobs += scope.launch {
            try {
                val response = permits.withPermit { withTimeout(30_000) { search(result.source.id, keyword, page) } }
                ensureActive()
                if (generation != token) return@launch
                val fresh = response.items.filter { result.seen.add(it.key) }
                if (page > 1 && fresh.isEmpty() && response.hasMore) error("此源返回了重复页面，请更新插件后重试")
                result.items = result.items + fresh
                result.hasMore = response.hasMore
                result.nextPage = page + 1
                result.loaded = true
            } catch (_: TimeoutCancellationException) {
                if (generation == token) result.error = "搜索超时，请重试"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (generation == token) result.error = audioError(e) }
            finally { if (generation == token) result.busy = false }
        }
    }
}

class AudiobookSearchModel : ViewModel() {
    internal val controller = AudiobookSearchController(viewModelScope) { id, query, page ->
        runInterruptible(Dispatchers.IO) { com.iduanju.jiebudiao.IdjApp.instance.plugins.audiobook(id).search(query, page) }
    }
}
