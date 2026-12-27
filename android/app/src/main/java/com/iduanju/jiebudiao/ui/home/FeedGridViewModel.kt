package com.iduanju.jiebudiao.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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

/**
 * Paging state for one [FeedGrid] category. User-triggered loads run in [viewModelScope] so a rotation
 * neither cancels them nor desyncs the refresh indicator; results are mirrored into [FeedGridCache.Bucket].
 */
internal class FeedGridViewModel : ViewModel() {
    private var bucket: FeedGridCache.Bucket? = null
    private var request: Job? = null
    val items = mutableStateListOf<HGSeries>()
    var page by mutableIntStateOf(1)
    var hasMore by mutableStateOf(true)
    var loading by mutableStateOf(false)
    var refreshing by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var verify by mutableStateOf<VerificationRequiredException?>(null)

    /** Seeds state from the cache bucket; re-seeds if the cache hands out a different bucket. */
    fun bind(b: FeedGridCache.Bucket) {
        if (bucket === b) return
        // One instance per site: switching category cancels the old category's request first.
        request?.cancel()
        request = null
        loading = false; refreshing = false; error = null; verify = null
        bucket = b
        items.clear()
        items.addAll(b.items)
        page = b.page
        hasMore = b.hasMore
    }

    fun launch(block: suspend CoroutineScope.() -> Unit): Job = viewModelScope.launch(block = block)

    suspend fun more(target: FeedGridCache.Bucket, load: (String, Int) -> HGPage, cat: String, reset: Boolean = false) {
        if (bucket !== target || loading) return
        if (!reset && !hasMore) return
        val current = currentCoroutineContext().job
        request = current
        loading = true
        if (reset) refreshing = true
        try {
            val targetPage = if (reset) 1 else page
            val p = withContext(Dispatchers.IO) { load(cat, targetPage) }
            if (reset) {
                items.clear()
                target.items.clear()
                target.firstIndex = 0
                target.firstOffset = 0
            }
            val seen = items.map { it.seriesId }.toHashSet()
            val fresh = p.items.filter { seen.add(it.seriesId) }
            items.addAll(fresh)
            target.items.addAll(fresh)
            hasMore = p.hasMore
            page = targetPage + 1
            target.hasMore = hasMore
            target.page = page
            target.loaded = true
            error = null
            verify = null
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            current.ensureActive()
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
