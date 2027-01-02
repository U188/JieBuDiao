package com.iduanju.jiebudiao.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.components.GlassSpinner
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

internal data class MusicPage<Item>(
    val items: List<Item> = emptyList(),
    val hasMore: Boolean = false,
    val personalized: Boolean = false,
)

internal class MusicPager<Item>(private val id: (Item) -> String) {
    private val seen = HashSet<String>()
    private var generation = 0
    var items by mutableStateOf<List<Item>>(emptyList())
        private set
    var page by mutableIntStateOf(0)
        private set
    var hasMore by mutableStateOf(true)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var personalized by mutableStateOf(false)
        private set

    fun cancelLoad() {
        generation++
        loading = false
    }

    suspend fun load(
        refresh: Boolean = false, replace: Boolean = false, fetch: suspend (Int) -> MusicPage<Item>,
    ): Boolean {
        if (loading || (!refresh && !hasMore)) return false
        val mine = ++generation
        val target = if (refresh) 1 else page + 1
        loading = true
        failed = false
        try {
            val result = fetch(target)
            currentCoroutineContext().ensureActive()
            if (mine != generation) return false
            if (refresh) seen.clear()
            val added = result.items.filter { seen.add(id(it)) }
            hasMore = result.hasMore && added.isNotEmpty()
            if (added.isEmpty() && target > 1) return false
            items = if (refresh || replace) added else items + added
            personalized = result.personalized
            page = target
            return true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            if (mine == generation) failed = true
            return false
        } finally {
            if (mine == generation) loading = false
        }
    }
}

@Composable
internal fun MusicPageFooter(pager: MusicPager<*>, list: LazyListState, auto: Boolean = true, onMore: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        when {
            pager.loading -> GlassSpinner(size = 18.dp)
            pager.failed -> TextButton(onMore) { Text("加载失败，点击重试") }
            !pager.hasMore -> Text("已经到底了", style = IdjType.meta, color = IdjThemeColors.tertiary)
            else -> {
                if (auto) LaunchedEffect(pager, pager.page, list) {
                    snapshotFlow { !list.canScrollForward && list.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
                    onMore()
                }
                TextButton(onMore) { Text("加载更多") }
            }
        }
    }
}
