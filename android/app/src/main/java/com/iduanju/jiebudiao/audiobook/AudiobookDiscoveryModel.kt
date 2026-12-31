package com.iduanju.jiebudiao.audiobook

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iduanju.jiebudiao.core.plugin.*
import kotlinx.coroutines.*

internal data class AudioDiscoverySource(
    val id: String, val name: String, val revision: String,
    val home: Boolean, val category: Boolean, val search: Boolean,
)

internal data class AudioDiscoveryChoice(val category: AudiobookCategory, val parents: List<AudiobookCategory> = emptyList()) {
    val group get() = category.group.ifBlank { parents.lastOrNull()?.name ?: "栏目" }
}

internal fun AudiobookBrowsePage.discoveryChoices(path: List<AudiobookCategory> = emptyList()): Map<String, AudioDiscoveryChoice> {
    val choices = linkedMapOf<String, AudioDiscoveryChoice>()
    fun add(nodes: List<AudiobookCategory>, parents: List<AudiobookCategory>) {
        nodes.forEach { category ->
            choices[category.id] = AudioDiscoveryChoice(category, parents)
            if (category.children.isNotEmpty()) add(category.children, parents + category)
        }
    }
    add(categories, path)
    sections.forEach { section ->
        val id = section.categoryId
        if (id.isNotBlank() && id !in choices) choices[id] = AudioDiscoveryChoice(AudiobookCategory(id, section.title), path)
    }
    return choices
}

private fun AudiobookBrowsePage.allBooks(): List<Audiobook> =
    if (sections.isEmpty()) items else (items + sections.flatMap { it.items }).distinctBy { it.key }

internal class AudioDiscoveryPage {
    var content by mutableStateOf<AudiobookBrowsePage?>(null)
        private set
    val books by derivedStateOf { content?.allBooks().orEmpty() }
    val narrators by derivedStateOf { books.map { it.narrator.trim() }.filter { it.isNotEmpty() }.distinct() }
    var narrator by mutableStateOf("")
        private set
    var position = 0 to 0
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var failedMore = false
    var nextPage = 1
    var cursor: String? = null
    val cursors = mutableSetOf<String>()

    fun filter(name: String) {
        narrator = name
        position = 0 to 0
    }

    fun update(result: AudiobookBrowsePage) {
        content = result
        if (narrator.isNotEmpty() && narrator !in narrators) filter("")
    }
}

internal class AudioDiscoverySession(val source: AudioDiscoverySource) {
    val home = AudioDiscoveryPage()
    private val pages = object : LinkedHashMap<String, AudioDiscoveryPage>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AudioDiscoveryPage>) = size > 24
    }
    var choices by mutableStateOf<Map<String, AudioDiscoveryChoice>>(emptyMap())
    var selection by mutableStateOf<AudioDiscoveryChoice?>(null)
    var featuredKey by mutableStateOf("")
    var generation = 0
    var job: Job? = null
    var pending: AudioDiscoveryPage? = null
    fun clearPages() = pages.clear()
    val selected get() = selection?.category
    val page get() = selected?.let { pages.getOrPut(it.id) { AudioDiscoveryPage() } } ?: home
    var initial: AudioDiscoveryChoice? = null
    val groups by derivedStateOf {
        val options = buildList<AudioDiscoveryChoice?> {
            if (home.books.isNotEmpty()) add(null)
            addAll(choices.values)
        }
        options.groupBy { it?.group ?: choices.values.firstOrNull()?.group ?: "栏目" }
    }

    fun loadedBooks() = (home.books + pages.values.flatMap { it.books }).distinctBy { it.key }

    fun cancel() {
        generation++
        job?.cancel(); job = null
        pending?.busy = false; pending = null
    }
}

/** Only the visible source loads. Cancelled or obsolete calls never publish their results. */
internal class AudiobookDiscoveryController(
    private val scope: CoroutineScope,
    private val loadHome: suspend (String, Int, String?) -> AudiobookBrowsePage,
    private val loadCategory: suspend (String, String, Int, String?) -> AudiobookBrowsePage,
    private val timeoutMs: Long = 30_000,
) {
    private val sessions = linkedMapOf<String, AudioDiscoverySession>()
    var active by mutableStateOf<AudioDiscoverySession?>(null); private set

    fun loadedBooks(id: String) = sessions[id]?.loadedBooks().orEmpty()

    fun sourceLabel(source: AudioDiscoverySource): String {
        if (!source.home) return if (source.search) "仅搜索" else ""
        val session = sessions[source.id]
        return buildList {
            if (session?.home?.content == null) add("首页") else if (session.initial == null) add("推荐")
            if (source.category) add("分类")
            if (session?.choices?.values?.any { it.category.isRank } == true) add("榜单")
            if (source.search) add("搜索")
        }.take(2).joinToString(" · ")
    }

    fun updateSources(sources: List<AudioDiscoverySource>) {
        sessions.keys.toList().forEach { id ->
            val session = sessions.getValue(id)
            if (sources.none { it == session.source }) {
                session.cancel(); sessions.remove(id)
                if (active === session) active = null
            }
        }
    }

    fun activate(source: AudioDiscoverySource?) {
        if (source == null) { active?.cancel(); active = null; return }
        val session = sessions.getOrPut(source.id) { AudioDiscoverySession(source) }
        if (active !== session) { active?.cancel(); active = session }
        if (session.home.content == null && session.home.error == null && !session.home.busy && source.home) bootstrap(session)
        else if (session.selected != null && session.page.content == null && session.page.error == null && !session.page.busy) load(session)
    }

    private fun bootstrap(session: AudioDiscoverySession, refresh: Boolean = false) {
        start(session, session.home, false, { loadHome(session.source.id, 1, null) }) { result ->
            session.home.update(result)
            session.home.nextPage = 2
            session.home.cursor = result.nextCursor
            session.home.cursors.clear()
            result.nextCursor?.let { session.home.cursors.add(it) }
            session.choices = if (session.source.category) result.discoveryChoices() else emptyMap()
            if (refresh) session.clearPages()
            session.initial = if (session.home.books.isNotEmpty()) null else
                session.choices.values.firstOrNull { it.parents.isEmpty() && !it.category.isRank } ?: session.choices.values.firstOrNull()
            session.selection = session.initial
            if (session.selected != null) load(session)
        }
    }

    fun select(choice: AudioDiscoveryChoice?) {
        val session = active ?: return
        if (!session.source.category || session.selection == choice) return
        session.cancel()
        session.selection = choice
        if (choice != null && session.page.content == null) load(session)
    }

    fun back(): Boolean {
        val session = active ?: return false
        if (session.page.narrator.isNotEmpty()) {
            session.page.filter("")
            return true
        }
        val choice = session.selection ?: return false
        if (choice == session.initial) return false
        val parent = choice.parents.lastOrNull()
        select(parent?.let { session.choices[it.id] } ?: session.initial)
        return true
    }

    fun refresh() {
        val s = active ?: return
        if (!s.source.home || s.page.busy) return
        if (s.selected == null) bootstrap(s, refresh = true) else load(s, refresh = true)
    }

    fun retry() {
        val s = active ?: return
        if (!s.source.home || s.page.busy) return
        if (s.selected == null && !s.page.failedMore) bootstrap(s, refresh = true)
        else load(s, more = s.page.failedMore, refresh = !s.page.failedMore)
    }

    fun loadMore() {
        val s = active ?: return
        if (s.page.content?.hasMore == true && !s.page.busy && s.page.error == null) load(s, more = true)
    }

    private fun load(s: AudioDiscoverySession, more: Boolean = false, refresh: Boolean = false) {
        val choice = s.selection
        val state = s.page
        if (state.busy || (!more && !refresh && state.content != null)) return
        val page = if (more) state.nextPage else 1
        val cursor = if (more) state.cursor else null
        start(s, state, more, {
            if (choice == null) loadHome(s.source.id, page, cursor)
            else loadCategory(s.source.id, choice.category.id, page, cursor)
        }) { result ->
            val old = state.content
            if (more && old != null) {
                val books = (state.books + result.allBooks()).distinctBy { it.key }
                if (result.hasMore && result.nextCursor in state.cursors) throw PluginException("E_PARSE", "书源返回了重复游标")
                if (result.hasMore && books.size == state.books.size)
                    throw PluginException("E_PARSE", "书源分页未前进，请重试或更新听书源")
                state.update(old.copy(items = books, sections = emptyList(), hasMore = result.hasMore, nextCursor = result.nextCursor))
            } else {
                state.update(result)
                state.cursors.clear()
            }
            val path = if (choice == null) emptyList() else choice.parents + choice.category
            val children = if (s.source.category) result.discoveryChoices(path).filterKeys { it !in s.choices } else emptyMap()
            if (children.isNotEmpty()) s.choices = s.choices + children
            state.nextPage = page + 1; state.cursor = result.nextCursor
            result.nextCursor?.let { state.cursors.add(it) }
        }
    }

    private fun start(s: AudioDiscoverySession, state: AudioDiscoveryPage, more: Boolean,
        request: suspend () -> AudiobookBrowsePage, accept: (AudiobookBrowsePage) -> Unit) {
        s.cancel()
        val token = s.generation
        state.busy = true; state.error = null; state.failedMore = more; s.pending = state
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val response = withTimeout(timeoutMs) { request() }
                ensureActive()
                if (active === s && token == s.generation) {
                    state.busy = false; s.pending = null
                    accept(response)
                }
            } catch (_: TimeoutCancellationException) {
                if (active === s && token == s.generation) state.error = "加载超时，可重试或切换听书源"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (active === s && token == s.generation) state.error = audioError(e) }
            finally { if (token == s.generation) { state.busy = false; s.pending = null } }
        }
        s.job = job
        job.start()
    }
}

class AudiobookDiscoveryModel : ViewModel() {
    internal val controller = AudiobookDiscoveryController(viewModelScope,
        { id, page, cursor -> runInterruptible(Dispatchers.IO) { com.iduanju.jiebudiao.IdjApp.instance.plugins.audiobook(id).home(page, cursor) } },
        { id, cat, page, cursor -> runInterruptible(Dispatchers.IO) { com.iduanju.jiebudiao.IdjApp.instance.plugins.audiobook(id).category(cat, page, cursor) } })
}
