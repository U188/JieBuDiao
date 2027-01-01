package com.iduanju.jiebudiao.ui.tv.search

import kotlinx.coroutines.launch

import androidx.lifecycle.viewModelScope

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.ui.search.VideoSearchRequest
import com.iduanju.jiebudiao.ui.search.videoSearchPermits
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import com.iduanju.jiebudiao.ui.tv.source.TvSource
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge

/** 搜索页状态：查询串、秒选片源、联想、结果与热搜；返回时原样保留（开发说明 §4 第 8 条）。 */
class TvSearchState : ViewModel() {
    /** UI entry point: runs in viewModelScope so rotation never cancels paging. */
    private val permits = videoSearchPermits()
    private var paging: Job? = null
    fun searchAsync(sources: List<TvSource>, more: Boolean = false, retry: Boolean = false) {
        if (paging?.isActive == true) return
        paging = viewModelScope.launch { search(sources, more, retry) }
    }
    fun retryFailed(sources: List<TvSource>) = searchAsync(sources, retry = true)

    private var text by mutableStateOf("")
    private var recorded = false
    var query: String
        get() = text
        set(value) {
            if (value.trim() != text.trim()) recorded = false
            text = value
        }
    var sourceId by mutableStateOf<String?>(null)
    val items = mutableStateListOf<HGSeries>()
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var hot by mutableStateOf<List<HGSeries>>(emptyList())
    var suggestions by mutableStateOf<List<HGSeries>>(emptyList())
    var isEditing by mutableStateOf(false)
    var submitVersion by mutableStateOf(0)
        private set
    private var resultKey by mutableStateOf<SearchKey?>(null)
    private var suggestionKey by mutableStateOf<SearchKey?>(null)
    private var generation = 0
    private val pending = mutableStateListOf<VideoSearchRequest>()
    private val failed = mutableStateListOf<VideoSearchRequest>()
    val hasMore get() = pending.isNotEmpty()
    val canRetry get() = failed.isNotEmpty()

    internal data class SearchKey(
        val keyword: String, val sources: List<TvSource>, val submitted: Int,
        val versions: List<Pair<String, String?>?> = sources.map { it.searchVersion },
    )
    private var suggestionGeneration = 0
    private var activeKey: SearchKey? = null

    fun activeSource(sources: List<TvSource>): TvSource? = sources.firstOrNull { it.id == sourceId }
    private fun targets(sources: List<TvSource>) = activeSource(sources)?.let(::listOf) ?: sources
    internal fun key(sources: List<TvSource>) = SearchKey(query.trim(), targets(sources), submitVersion)
    fun isCurrent(sources: List<TvSource>) = resultKey == key(sources)
    fun currentSuggestions(sources: List<TvSource>) = if (suggestionKey == key(sources)) suggestions else emptyList()
    fun submit() {
        if (query.isBlank()) return
        recorded = false
        rememberQuery()
        submitVersion++
    }

    fun pick(term: String) {
        query = term
        submit()
    }

    internal fun invalidateChanged(request: SearchKey) {
        if (activeKey == request) return
        activeKey = request
        suggestionGeneration++
        suggestions = emptyList()
        suggestionKey = null
        generation++
        paging?.cancel()
        loading = false
        resultKey = null
        pending.clear()
        failed.clear()
        items.clear()
        error = null
    }

    /** 搜索发现与实时排行仍取第一个有榜单的已启用片源。 */
    suspend fun loadHot(sources: List<TvSource>) {
        hot = emptyList()
        hot = try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val (source, boards) = sources.firstNotNullOfOrNull { src ->
                    val b = try {
                        src.loadBoards()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                    if (b.isNotEmpty()) src to b else null
                } ?: return@withContext emptyList()
                source.rank(boards.first().id).items.distinctBy { it.seriesId }.take(HOT_LIMIT)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun loadSuggestions(sources: List<TvSource>) {
        val request = key(sources)
        invalidateChanged(request)
        val mine = ++suggestionGeneration
        val source = targets(sources).firstOrNull() ?: return
        if (request.keyword.isEmpty()) return
        val fresh = try {
            source.suggestions(request.keyword).take(SUGGEST_LIMIT)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        if (mine == suggestionGeneration && request == key(sources)) {
            suggestions = fresh
            suggestionKey = request
        }
    }

    /** 各片源独立翻页；单站失败不吞掉其它片源的结果，可继续重试。 */
    suspend fun search(sources: List<TvSource>, more: Boolean = false, retry: Boolean = false) {
        val requestKey = key(sources)
        if (!more && !retry) invalidateChanged(requestKey)
        if (requestKey.keyword.isEmpty()) return
        val queue = if (retry) failed else pending
        if (more || retry) {
            if (loading || !isCurrent(sources) || queue.isEmpty()) return
        } else {
            if (isCurrent(sources)) return
            pending.clear()
            pending.addAll(requestKey.sources.map { VideoSearchRequest(it.id) })
            resultKey = requestKey
        }
        val mine = ++generation
        if (failed.isEmpty()) error = null
        val active = targets(sources).associateBy { it.id }
        if (active.isEmpty()) {
            loading = false
            error = "没有启用的片源，请到片源管理启用片源"
            return
        }
        loading = true
        try {
            val seen = items.mapTo(HashSet()) { it.seriesId }
            queue.toList().map { request ->
                flow {
                    val page = try {
                        permits.withPermit {
                            active.getValue(request.source).search(requestKey.keyword, request.page, request.cursor)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    emit(request to page)
                }
            }.merge().collect { (request, page) ->
                if (mine != generation || requestKey != key(sources)) return@collect
                queue.remove(request)
                if (page == null) {
                    failed.add(request)
                    return@collect
                }
                val fresh = page.items.filter { seen.add(it.seriesId) }
                items.addAll(fresh)
                request.next(page, fresh.isNotEmpty())?.let(pending::add)
            }
            if (mine != generation || requestKey != key(sources)) return
            error = if (failed.isEmpty()) null else "${failed.size} 个片源请求失败"
        } catch (e: CancellationException) {
            if (!more && !retry && mine == generation) {
                resultKey = null
                pending.clear()
                failed.clear()
                items.clear()
            }
            throw e
        } finally {
            if (mine == generation) loading = false
        }
    }

    /** 从结果或历史进入详情时记入搜索历史（原型 openResult）。 */
    fun rememberQuery() {
        if (recorded || query.isBlank()) return
        IdjApp.instance.library.addSearch(query)
        recorded = true
    }

    fun selectSource(id: String?) { sourceId = id }

    private companion object {
        const val HOT_LIMIT = 23
        const val SUGGEST_LIMIT = 8
    }
}
