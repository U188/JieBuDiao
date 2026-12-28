package com.iduanju.jiebudiao.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iduanju.jiebudiao.core.hongguo.HGPage
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.core.util.VerificationRequiredException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun HGPage.distinctFrom(previous: List<HGSeries>): HGPage {
    val seen = previous.mapTo(HashSet()) { it.seriesId }
    return copy(items = items.filter { seen.add(it.seriesId) })
}

/**
 * Paging state for one [FeedGrid] category. User-triggered loads run in [viewModelScope] so a rotation
 * neither cancels them nor desyncs the refresh indicator; results live in [FeedGridCache.Bucket].
 */
internal class FeedGridViewModel : ViewModel() {
    private var binding: Any? = null
    private var request: Job? = null
    private var retryRefresh = false
    var loading by mutableStateOf(false)
    var refreshing by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var verify by mutableStateOf<VerificationRequiredException?>(null)

    fun bind(target: FeedGridCache.Bucket) {
        if (binding === target.binding) return
        // One instance per site: switching category cancels the old category's request first.
        request?.cancel()
        request = null
        retryRefresh = false
        loading = false; refreshing = false; error = null; verify = null
        binding = target.binding
    }

    fun launch(block: suspend CoroutineScope.() -> Unit): Job = viewModelScope.launch(block = block)

    suspend fun more(target: FeedGridCache.Bucket, load: (String, Int) -> HGPage, cat: String, reset: Boolean = false) {
        if (binding !== target.binding || loading) return
        val refresh = reset || retryRefresh
        if (!refresh && !target.hasMore) return
        val current = currentCoroutineContext().job
        request = current
        loading = true
        refreshing = refresh
        try {
            val targetPage = if (refresh) 1 else target.page
            val previous = if (refresh) emptyList() else target.items.toList()
            val result = withContext(Dispatchers.IO) { load(cat, targetPage).distinctFrom(previous) }
            if (refresh) {
                target.items.clear()
                target.firstIndex = 0
                target.firstOffset = 0
            }
            target.items.addAll(result.items)
            target.hasMore = result.hasMore
            target.page = targetPage + 1
            target.loaded = true
            retryRefresh = false
            error = null
            verify = null
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            current.ensureActive()
            retryRefresh = refresh
            verify = e as? VerificationRequiredException
            error = if (verify != null) "需要验证" else e.message ?: "加载失败"
        } finally {
            if (request === current) {
                request = null
                loading = false
                refreshing = false
            }
        }
    }
}
