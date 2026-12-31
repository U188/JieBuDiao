package com.iduanju.jiebudiao.manga

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iduanju.jiebudiao.core.manga.MangaCategory
import com.iduanju.jiebudiao.core.manga.MangaItem
import com.iduanju.jiebudiao.core.manga.MangaProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Owned by the home back-stack entry, not the transient MangaHomePage composition. */
class MangaHomeState : ViewModel() {
    val source = mutableStateOf("")
    val category = mutableStateOf<MangaCategory?>(null)
    val query = mutableStateOf("")
    val searching = mutableStateOf<String?>(null)

    private data class FeedKey(val provider: MangaProvider, val category: String, val query: String?)
    private val feeds = LinkedHashMap<FeedKey, MangaHomeFeed>()

    fun selectSource(next: String) {
        if (source.value == next) return
        source.value = next
        category.value = null
        updateQuery("")
    }

    fun updateQuery(text: String) {
        query.value = text
        if (text.isBlank()) searching.value = null
    }

    internal fun feed(provider: MangaProvider, category: MangaCategory, query: String?): MangaHomeFeed {
        val key = FeedKey(provider, category.id, query)
        feeds.keys.filter { it.provider.source == provider.source && it.provider !== provider }
            .forEach { feeds.remove(it)?.job?.cancel() }
        feeds.remove(key)?.let { feed ->
            feeds[key] = feed
            return feed
        }
        // Bound retained results when browsing many sources/categories/searches.
        if (feeds.size >= 6) {
            val oldest = feeds.keys.first()
            feeds.remove(oldest)?.job?.cancel()
        }
        return MangaHomeFeed().also { feeds[key] = it }
    }

    internal fun loadMore(feed: MangaHomeFeed, provider: MangaProvider, category: MangaCategory, query: String?) {
        if (feed.loading.value || !feed.hasMore.value || feed.error.value != null) return
        fun current() = com.iduanju.jiebudiao.IdjApp.instance.manga.providerOrNull(provider.source) === provider
        feed.loading.value = true
        // Opening detail disposes the page composition. Let the request finish in the home VM,
        // otherwise returning can leave a cancelled page marked as loading indefinitely.
        feed.job = viewModelScope.launch {
            try {
                val nextPage = feed.page.intValue + 1
                val result = withContext(Dispatchers.IO) {
                    query?.let { provider.search(it, nextPage) } ?: provider.list(category, nextPage)
                }
                if (!current()) return@launch
                val seen = feed.items.mapTo(HashSet()) { it.id }
                val added = result.items.filter { seen.add(it.id) }
                feed.items.addAll(added)
                feed.page.intValue = nextPage
                feed.hasMore.value = result.hasMore && added.isNotEmpty()
                feed.error.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (current()) feed.error.value = e.message ?: "加载失败"
            } finally {
                feed.loading.value = false
            }
        }
    }
}

internal class MangaHomeFeed {
    val items = mutableStateListOf<MangaItem>()
    val page = mutableIntStateOf(0)
    val hasMore = mutableStateOf(true)
    val loading = mutableStateOf(false)
    val error = mutableStateOf<String?>(null)
    val grid = LazyGridState()
    var job: Job? = null
}
