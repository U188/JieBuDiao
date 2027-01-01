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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import com.iduanju.jiebudiao.core.hongguo.HGPage
import com.iduanju.jiebudiao.core.util.VerificationRequiredException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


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

/** Kept with the page: opening a drama and coming back shows the same query, source, results and scroll position. */
class SearchState : ViewModel() {
    val query = mutableStateOf("")
    val submitted = mutableStateOf("")
    var resultRecorded = false
    val source = mutableStateOf("")
    val items = mutableStateListOf<HGSeries>()
    val itemSources = mutableStateMapOf<String, String>()
    val groupSameTitle = mutableStateOf(true)

    private val permits = videoSearchPermits()
    internal var sourceVersions = emptyMap<String, Pair<String, String?>>()
    private var job: Job? = null
    private val pending = mutableListOf<VideoSearchRequest>()
    private val failed = linkedMapOf<VideoSearchRequest, Throwable>()
    var manualMore by mutableStateOf(false)
        private set
    val hasMore = mutableStateOf(false)
    val loading = mutableStateOf(false)
    val err = mutableStateOf<String?>(null)
    val verify = mutableStateOf<com.iduanju.jiebudiao.core.util.VerificationRequiredException?>(null)
    private var generation = 0
    val grid = LazyGridState()
    var started = false

    fun clearResults() {
        generation++
        job?.cancel()
        items.clear()
        itemSources.clear()
        failed.clear()
        pending.clear()
        manualMore = false
        hasMore.value = false
        loading.value = false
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
        val requests = (if (retry) failed.keys else pending).filter { it.source in targets }
        if (requests.isEmpty()) {
            if (!retry) hasMore.value = false else { failed.clear(); err.value = null; verify.value = null }
            return
        }
        val mine = generation
        val aggregate = source.value == "__all__" || source.value.startsWith("folder:")
        val seen = items.mapTo(HashSet()) { it.seriesId }
        loading.value = true
        job = viewModelScope.launch {
            try {
                val pages = requests.map { request ->
                    async(Dispatchers.IO) {
                        permits.withPermit {
                            try {
                                Result.success(search(request, keyword))
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                Result.failure(error)
                            }
                        }
                    }
                }.awaitAll()
                if (mine != generation) return@launch
                if (retry) failed.clear() else pending.clear()
                val fresh = ArrayList<HGSeries>()
                for ((request, result) in requests.zip(pages)) {
                    val error = result.exceptionOrNull()
                    if (error != null) {
                        failed[request] = error
                        continue
                    }
                    val page = result.getOrThrow()
                    val before = fresh.size
                    for (item in page.items) if (seen.add(item.seriesId)) {
                        itemSources[item.seriesId] = request.source
                        fresh.add(item)
                    }
                    request.next(page, fresh.size > before)?.let(pending::add)
                }
                val ranked = if (aggregate || reset) withContext(Dispatchers.Default) {
                    SearchResultGrouper.rankByQuery(fresh, keyword)
                } else fresh
                if (mine != generation) return@launch
                items.addAll(ranked)
                hasMore.value = pending.isNotEmpty()
                manualMore = fresh.isEmpty() && hasMore.value
                verify.value = failed.values.filterIsInstance<VerificationRequiredException>().firstOrNull()
                err.value = when {
                    failed.isEmpty() -> null
                    aggregate -> "${failed.size} 个片源请求失败"
                    else -> failed.values.first().message ?: "搜索失败"
                }
            } finally {
                if (mine == generation) loading.value = false
            }
        }
    }

    private suspend fun search(request: VideoSearchRequest, keyword: String): HGPage {
        val app = IdjApp.instance
        val (target, page, cursor) = request
        return when {
            target == "hongguo" -> app.hongguo.search(keyword, cursor = cursor)
            target == "huangguo" -> HGPage(app.huangguo.search(keyword), false)
            target.startsWith("cms:") -> app.cms.site(target.removePrefix("cms:"))?.takeIf { it.enabled }?.let {
                com.iduanju.jiebudiao.core.cms.MacCMS.search(it, keyword, page)
            } ?: HGPage(emptyList(), false)
            else -> try {
                app.plugins.video(target.removePrefix("plugin:")).search(keyword, page, cursor)
            } catch (error: com.iduanju.jiebudiao.core.plugin.PluginException) {
                throw com.iduanju.jiebudiao.core.util.ProviderException(error.friendly, error)
            }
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
