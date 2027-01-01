package com.iduanju.jiebudiao.audiobook

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.delay

@Composable
internal fun DiscoveryFinder(
    source: AudioDiscoverySource, discovery: AudiobookDiscoveryController, focus: Boolean, local: Boolean,
    onSelect: (AudioDiscoveryChoice?) -> Unit, onDismiss: () -> Unit,
) {
    val go = LocalNavigate.current
    val search = viewModel<AudiobookSearchModel>().controller
    val history = IdjApp.instance.audiobookSearchHistory
    val resolved = rememberAudiobookSearchSources()
    val sources = resolved.orEmpty()
    val session = discovery.active?.takeIf { it.source == source }
    var text by rememberSaveable { mutableStateOf("") }
    var currentOnly by rememberSaveable { mutableStateOf(local) }
    var requestFocus by rememberSaveable { mutableStateOf(focus) }
    val term = text.trim()
    val targets = remember(source, sources, currentOnly) {
        if (currentOnly) sources.filter { it.id == source.id } else sources.sortedByDescending { it.id == source.id }
    }
    val loaded by remember(session, sources) {
        derivedStateOf { sources.associate { it.id to discovery.loadedBooks(it.id) } }
    }
    val dismiss = { search.submit("", emptyList()); onDismiss() }
    if (resolved != null) SubmitAudiobookSearch(term, targets, search)
    val height = minOf(580.dp, LocalLayoutMetrics.current.heightDp.dp * .81f)
    GlassBottomSheet(dismiss, Modifier.height(height), maxWidth = 520.dp, contentPadding = PaddingValues(horizontal = 18.dp)) {
        val keyboard = LocalSoftwareKeyboardController.current
        val field = remember { FocusRequester() }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassSearchField(text, { text = it }, Modifier.weight(1f), placeholder = "搜书名、作者、主播",
                fieldModifier = Modifier.focusRequester(field), onSearch = {
                    history.add(term)
                    if (resolved != null) search.submit(term, targets)
                    keyboard?.hide()
                })
            PlainIconButton(Icons.Rounded.Close, "返回发现", Modifier.size(48.dp), onClick = dismiss)
        }
        LaunchedEffect(Unit) {
            if (requestFocus) {
                field.requestFocus()
                requestFocus = false
            }
        }
        if (term.isNotEmpty() || currentOnly) {
            AudiobookSearchScope(source.name, currentOnly) { currentOnly = it }
        }
        Spacer(Modifier.height(10.dp))
        if (term.isEmpty()) {
            val names = remember(loaded, source) {
                loaded[source.id].orEmpty().map { it.narrator.trim() }.filter { it.isNotEmpty() }.distinct()
            }
            val groups = session?.groups.orEmpty().takeIf { session?.choices?.isNotEmpty() == true }.orEmpty()
            if (groups.isEmpty() && names.isEmpty()) {
                SearchHistorySection(history.entries, "audiobook", { text = it; history.add(it) }, history::remove, history::clear)
            } else {
                DiscoveryCatalog(groups, session?.selection, onSelect, names) { name ->
                    keyboard?.hide()
                    currentOnly = true
                    text = name
                    history.add(name)
                }
            }
        } else if (resolved == null) {
            GlassLoadingBar()
        } else {
            FinderMatches(term, search, targets, loaded = loaded) { book ->
                keyboard?.hide()
                history.add(term)
                go(audiobookDetailRoute(book))
            }
        }
    }
}

@Composable
internal fun SubmitAudiobookSearch(term: String, targets: List<AudiobookSearchSource>, search: AudiobookSearchController) {
    LaunchedEffect(term, targets) {
        if (term.isNotEmpty() && term != search.query) delay(300)
        search.submit(term, targets)
    }
}

@Composable
internal fun AudiobookSearchScope(name: String?, currentOnly: Boolean, select: (Boolean) -> Unit) {
    LazyRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        item { OptionChip("全部书源", !currentOnly, minHeight = 48.dp) { select(false) } }
        if (name != null || currentOnly) item {
            OptionChip(name ?: "当前源已停用", currentOnly, minHeight = 48.dp) { select(true) }
        }
    }
}

@Composable
internal fun FinderMatches(
    term: String, search: AudiobookSearchController, targets: List<AudiobookSearchSource>,
    loaded: Map<String, List<Audiobook>>? = null, onOpen: (Audiobook) -> Unit,
) {
    val list = key(term, targets) { rememberLazyListState() }
    val results = search.results
    if (term != search.query || results.map { it.source } != targets) {
        GlassLoadingBar()
        return
    }
    val matches by remember(term, results, loaded) {
        derivedStateOf {
            results.associateWith { result ->
                if (loaded == null) return@associateWith result.items
                val local = loaded[result.source.id].orEmpty().filter { book ->
                    book.title.contains(term, true) || book.author.contains(term, true) || book.narrator.contains(term, true)
                }
                (local + result.items).distinctBy { it.key }
            }
        }
    }
    LazyColumn(state = list) {
        if (loaded != null && matches.values.all { it.isEmpty() } && results.none { it.busy || it.error != null }) {
            item { Text("没有找到相关书籍", Modifier.padding(vertical = 24.dp), color = IdjThemeColors.secondary) }
        }
        matches.forEach { (result, books) ->
            val source = result.source
            if (loaded == null) item("source:${source.id}") {
                val count = if (source.searchable && result.loaded) " · ${books.size}${if (result.hasMore) "+" else ""} 本" else ""
                Column(Modifier.padding(top = 14.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(source.name + count, style = audiobookHeading, color = IdjThemeColors.text)
                    if (source.notice.isNotBlank()) Text(source.notice, style = audiobookByline, color = IdjThemeColors.secondary)
                    if (!source.searchable) Text("此源不支持搜索", style = audiobookByline, color = IdjThemeColors.secondary)
                }
            } else if (source.notice.isNotBlank()) item("notice:${source.id}") {
                Text("${source.name} · ${source.notice}", style = IdjType.meta, color = IdjThemeColors.secondary)
            }
            itemsIndexed(books, key = { _, book -> book.key }) { index, book ->
                DiscoveryRow(book, null, index == 0, index == books.lastIndex, onOpen, source.name)
            }
            item("status:${source.id}") { AudiobookSearchStatus(result, search, aggregate = loaded != null) }
        }
    }
}
