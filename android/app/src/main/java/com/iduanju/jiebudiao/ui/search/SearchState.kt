package com.iduanju.jiebudiao.ui.search

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGRankGenre
import com.iduanju.jiebudiao.core.hongguo.HGRankSub
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.core.util.SearchResultGrouper
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.HomeFmt
import com.iduanju.jiebudiao.ui.home.HomePosterCard
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.iduanju.jiebudiao.core.hongguo.HGPage
import com.iduanju.jiebudiao.core.util.VerificationRequiredException
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import java.net.SocketTimeoutException
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicReference


/** Search state, hot cache and pinyin matcher split out of SearchScreen.kt; no behaviour change. */
internal object AndroidPinyinMatcher {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()
    private val transliterator by lazy {
        // ICU Transliterator 需要 API 29；低版本返回 null，由 tokens() 回落到原文字符串匹配
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@lazy null
        runCatching { android.icu.text.Transliterator.getInstance("Han-Latin; Latin-ASCII") }.getOrNull()
    }

    /** ICU Transliterator 需要 API 29；低版本直接返回 null，由 tokens() 回落到原文字符串匹配。 */
    private fun transliterateLatin(text: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching { transliterator?.transliterate(text) }.getOrNull()
    }

    private fun tokens(text: String): Pair<String, String> {
        cache[text]?.let { return it }
        val latin = transliterateLatin(text)?.lowercase() ?: text.lowercase()
        val parts = latin.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        val res = parts.joinToString("") to parts.mapNotNull { it.firstOrNull() }.joinToString("")
        if (cache.size > 512) cache.clear()
        cache[text] = res
        return res
    }

    fun matches(name: String, rawId: String, query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        if (name.lowercase().contains(q) || rawId.lowercase().contains(q)) return true
        val (full, initials) = tokens(name)
        return initials.contains(q) || full.contains(q)
    }
}

internal object HotCache {
    var generation by mutableIntStateOf(0)
        private set
    private var sources = emptyList<PluginStore.Installed>()
    private var hot = emptyList<HGSeries>()

    fun get(candidates: List<PluginStore.Installed>) = if (sources == candidates) hot else emptyList()

    fun put(candidates: List<PluginStore.Installed>, items: List<HGSeries>) {
        sources = candidates
        hot = items
    }

    fun clear() {
        put(emptyList(), emptyList())
        generation++
    }
}
internal fun clearSearchHotCache() = HotCache.clear()

internal fun videoSearchPermits() = Semaphore(8)
private const val SOURCE_TIMEOUT_MS = 8_000L

internal data class VideoSearchRequest(
    val source: String, val page: Int = 1, val cursor: String? = null,
    private val stalledCursors: Set<String> = emptySet(),
) {
    fun next(result: HGPage, added: Boolean): VideoSearchRequest? {
        if (!result.hasMore) return null
        val nextCursor = result.nextCursor?.takeIf { it.isNotBlank() }
        if (nextCursor != null || cursor != null) {
            if (nextCursor == null || nextCursor == cursor) return null
            if (!added && nextCursor in stalledCursors) return null
        } else if (!added || source == "hongguo") return null
        val stalled = if (added || cursor == null) emptySet() else stalledCursors + cursor
        return copy(page = page + 1, cursor = nextCursor, stalledCursors = stalled)
    }
}

private fun searchVideoSource(request: VideoSearchRequest, keyword: String, onCall: (Call) -> Unit): HGPage {
    val app = IdjApp.instance
    val (target, page, cursor) = request
    return when {
        target == "hongguo" -> app.hongguo.search(keyword, cursor = cursor)
        target == "huangguo" -> HGPage(app.huangguo.search(keyword), false)
        target.startsWith("cms:") -> app.cms.site(target.removePrefix("cms:"))?.takeIf { it.enabled }?.let {
            com.iduanju.jiebudiao.core.cms.MacCMS.search(it, keyword, page, onCall)
        } ?: HGPage(emptyList(), false)
        else -> try {
            app.plugins.video(target.removePrefix("plugin:")).search(keyword, page, cursor)
        } catch (error: com.iduanju.jiebudiao.core.plugin.PluginException) {
            if (error.code == "E_TIMEOUT") throw SocketTimeoutException(error.friendly)
            throw com.iduanju.jiebudiao.core.util.ProviderException(error.friendly, error)
        }
    }
}

/** Kept with the page: opening a drama and coming back shows the same query, source, results and scroll position. */
internal class SearchState(
    private val search: (VideoSearchRequest, String, (Call) -> Unit) -> HGPage = ::searchVideoSource,
) : ViewModel() {
    val query = mutableStateOf("")
    val submitted = mutableStateOf("")
    var resultRecorded = false
    val source = mutableStateOf("")
    val items = mutableStateListOf<HGSeries>()
    val itemSources = mutableStateMapOf<String, String>()
    val groups = mutableStateListOf<SearchResultGrouper.Group>()
    private val groupPositions = mutableMapOf<String, Int>()
    val groupSameTitle = mutableStateOf(true)

    private val permits = videoSearchPermits()
    internal var sourceVersions = emptyMap<String, Pair<String, String?>?>()
    private var job: Job? = null
    private val pending = mutableListOf<VideoSearchRequest>()
    private val failed = linkedMapOf<VideoSearchRequest, Throwable>()
    private val remaining = linkedSetOf<VideoSearchRequest>()
    private var batchSize = 0
    private var batchStart = 0
    val paused get() = !loading.value && remaining.isNotEmpty()
    var progress by mutableStateOf<String?>(null)
        private set
    var manualMore by mutableStateOf(false)
        private set
    val hasMore = mutableStateOf(false)
    val loading = mutableStateOf(false)
    val err = mutableStateOf<String?>(null)
    val verify = mutableStateOf<VerificationRequiredException?>(null)
    private var generation = 0
    val grid = LazyGridState()
    var started = false

    fun stop() {
        generation++
        job?.cancel()
        job = null
        loading.value = false
        progress = null
    }

    fun clearResults() {
        stop()
        items.clear()
        itemSources.clear()
        groups.clear()
        groupPositions.clear()
        remaining.clear()
        failed.clear()
        pending.clear()
        manualMore = false
        hasMore.value = false
        err.value = null
        verify.value = null
    }

    fun load(targets: List<String>, reset: Boolean, retry: Boolean) {
        val keyword = submitted.value
        if (keyword.isEmpty() || (!reset && loading.value)) return
        if (reset) {
            clearResults()
            targets.distinct().mapTo(pending) { VideoSearchRequest(it) }
        }
        if (remaining.isEmpty()) {
            val queue = if (retry) failed.keys else pending
            if (queue.isEmpty()) return
            remaining.addAll(queue)
            queue.clear()
            batchSize = remaining.size
            batchStart = items.size
        }
        val mine = generation
        val aggregate = source.value == "__all__" || source.value.startsWith("folder:")
        loading.value = true
        updateProgress()
        job = viewModelScope.launch {
            for (request in remaining.toList()) launch {
                val response = try {
                    val page = permits.withPermit {
                        withTimeoutOrNull(SOURCE_TIMEOUT_MS) { fetch(request, keyword) }
                            ?: throw SocketTimeoutException("片源搜索超时")
                    }
                    withContext(Dispatchers.Default) {
                        val distinct = page.items.distinctBy { it.seriesId }
                        val ranked = if (aggregate || request.page == 1) SearchResultGrouper.rankByQuery(distinct, keyword) else distinct
                        val titles = if (aggregate) ranked.associate { it.seriesId to SearchResultGrouper.normalizeTitle(it.title) } else emptyMap()
                        page.copy(items = ranked) to titles
                    }
                } catch (error: Exception) {
                    currentCoroutineContext().ensureActive()
                    if (mine == generation) failed[request] = error
                    null
                }
                if (mine == generation) {
                    if (response != null) append(request, response.first, response.second)
                    remaining.remove(request)
                    updateProgress()
                }
            }
        }
    }

    private suspend fun fetch(request: VideoSearchRequest, keyword: String): HGPage =
        suspendCancellableCoroutine { continuation ->
            val activeCall = AtomicReference<Call>()
            val task = FutureTask {
                continuation.resumeWith(runCatching {
                    search(request, keyword) { call ->
                        activeCall.set(call)
                        if (!continuation.isActive) call.cancel()
                    }
                })
            }
            continuation.invokeOnCancellation {
                task.cancel(true)
                activeCall.get()?.cancel()
            }
            Dispatchers.IO.asExecutor().execute(task)
        }

    fun groupFor(key: String) = groupPositions[key]?.let { groups[it] }

    fun ranked(group: SearchResultGrouper.Group, pinned: Set<String>) =
        group.ranked({ itemSources[it.seriesId] ?: SearchResultGrouper.inferSourceId(it.seriesId) }, pinned)

    private fun append(request: VideoSearchRequest, page: HGPage, titles: Map<String, String>) {
        val fresh = page.items.filterNot { it.seriesId in itemSources }
        request.next(page, fresh.isNotEmpty())?.let(pending::add)
        if (fresh.isEmpty()) return
        for (item in fresh) itemSources[item.seriesId] = request.source
        items.addAll(fresh)
        if (titles.isEmpty()) return
        for ((key, additions) in fresh.groupBy { titles.getValue(it.seriesId) }) {
            val index = groupPositions[key]
            if (index == null) {
                groupPositions[key] = groups.size
                groups.add(SearchResultGrouper.Group(key, additions))
            } else {
                val group = groups[index]
                groups[index] = group.copy(items = group.items + additions)
            }
        }
    }

    private fun updateProgress() {
        if (remaining.isNotEmpty()) {
            progress = "已完成 ${batchSize - remaining.size}/$batchSize 源"
            return
        }
        progress = null
        loading.value = false
        hasMore.value = pending.isNotEmpty()
        manualMore = items.size == batchStart && hasMore.value
        verify.value = failed.values.filterIsInstance<VerificationRequiredException>().firstOrNull()
        val timeouts = failed.values.count { it is SocketTimeoutException }
        val errors = failed.values.count { it !is SocketTimeoutException && it !is VerificationRequiredException }
        err.value = when {
            errors + timeouts == 0 -> null
            timeouts > 0 -> "$timeouts 个片源超时" + if (errors > 0) " · $errors 个失败" else ""
            source.value == "__all__" || source.value.startsWith("folder:") -> "$errors 个片源请求失败"
            else -> failed.values.first().message ?: "搜索失败"
        }
    }
}

/**
 * Unified standalone Search screen:
 * - Single top Liquid Glass search bar (`[←] [🔍 input ⊗] [搜索]`) — no duplicate bottom dock search bar.
 * - Multi-source selector strip (`红果` · `黄果` [18+] · `采集站` · `插件`) always visible under the bar when multiple
 *   sources are enabled, dynamically updating on 18+ / plugin / CMS changes.
 * - Clean 3-state body: Landing (历史搜索, 搜索发现, 搜索实时排行 as on iOS), Live Suggestions, Results.
 */
