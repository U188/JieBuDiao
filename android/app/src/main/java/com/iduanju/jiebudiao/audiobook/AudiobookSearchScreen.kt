package com.iduanju.jiebudiao.audiobook

import com.iduanju.jiebudiao.ui.theme.homeBackground
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

internal fun audiobookSearchRoute(query: String, sourceId: String, currentOnly: Boolean) =
    "audiobook/search?q=${Uri.encode(query)}&source=${Uri.encode(sourceId)}&current=$currentOnly"

@Composable
internal fun rememberAudiobookSearchSources(): List<AudiobookSearchSource>? {
    val plugins = IdjApp.instance.plugins
    val installed = plugins.audiobookPlugins()
    fun sources() = installed.map { plugin ->
        val manifest = plugins.cachedManifest(plugin)
        AudiobookSearchSource(plugin.id, plugin.name, "${plugin.version}:${plugin.entryHash}",
            (plugin.capabilities ?: manifest?.capabilities)?.contains("search") != false, manifest?.raw?.optString("searchNotice").orEmpty().take(300))
    }
    var ready by remember(installed) { mutableStateOf(installed.all { plugins.cachedManifest(it) != null }) }
    LaunchedEffect(installed) {
        if (!ready) {
            installed.forEach { plugins.loadManifest(it) }
            ready = plugins.audiobookPlugins() == installed
        }
    }
    return remember(installed, ready) { if (ready) sources() else null }
}

@Composable
fun AudiobookSearchScreen(initialQuery: String, sourceId: String, initialCurrentOnly: Boolean, onBack: () -> Unit) {
    val app = IdjApp.instance
    val searchHistory = app.audiobookSearchHistory
    val go = LocalNavigate.current
    val keyboard = LocalSoftwareKeyboardController.current
    var text by rememberSaveable { mutableStateOf(initialQuery) }
    var currentOnly by rememberSaveable { mutableStateOf(initialCurrentOnly) }
    val model: AudiobookSearchModel = viewModel()
    val controller = model.controller
    val resolved = rememberAudiobookSearchSources()
    val sources = resolved.orEmpty()
    val current = sources.firstOrNull { it.id == sourceId }
    val targets = remember(sources, sourceId, currentOnly) {
        if (currentOnly) listOfNotNull(current) else sources.sortedByDescending { it.id == sourceId }
    }
    val term = text.trim()
    val colors = IdjThemeColors
    val field = remember { FocusRequester() }
    var initial by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(resolved != null) {
        if (initial) {
            if (term.isEmpty() && resolved == null) return@LaunchedEffect
            if (term.isEmpty() && targets.isNotEmpty()) field.requestFocus() else searchHistory.add(term)
            initial = false
        }
    }
    if (resolved != null) SubmitAudiobookSearch(term, targets, controller)
    fun submit(keyword: String) {
        text = keyword.trim()
        if (text.isEmpty()) return
        searchHistory.add(text)
        if (resolved != null) controller.submit(text, targets)
        keyboard?.hide()
    }
    Box(Modifier.fillMaxSize().homeBackground(colors.bg).testTag("audiobookAggregateSearch")
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .padding(bottom = rootBottomInset()), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                PlainIconButton(Icons.AutoMirrored.Filled.ArrowBack, "返回", Modifier.size(48.dp), onClick = onBack)
                GlassSearchField(text, { text = it }, Modifier.weight(1f), placeholder = "搜书名、作者、主播",
                    fieldModifier = Modifier.focusRequester(field), onSearch = { submit(term) })
                GlassTextButton("搜索", enabled = term.isNotEmpty()) { submit(term) }
            }
            Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp)) {
                if (resolved == null) {
                    GlassLoadingBar()
                    return@Column
                }
                AudiobookSearchScope(current?.name, currentOnly) { currentOnly = it }
                if (term.isEmpty() || targets.isEmpty()) LazyColumn(Modifier.fillMaxWidth()) {
                    if (targets.isEmpty()) item {
                        Text(if (currentOnly) "当前听书源已停用或移除，可切换全部书源。" else "暂无已启用的听书源",
                            Modifier.padding(top = 20.dp), color = colors.secondary)
                        GlassTextButton("管理听书源") { go("plugins") }
                    }
                    if (term.isEmpty()) item("search-history") {
                        SearchHistorySection(searchHistory.entries, "audiobook", ::submit, searchHistory::remove, searchHistory::clear)
                    }
                } else FinderMatches(term, controller, targets) { book ->
                    keyboard?.hide()
                    searchHistory.add(term)
                    go(audiobookDetailRoute(book))
                }
            }
        }
    }
}

@Composable
internal fun AudiobookSearchStatus(result: AudiobookSearchResult, controller: AudiobookSearchController, aggregate: Boolean = false) {
    when {
        result.busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
        result.error != null -> {
            Text(result.error.orEmpty(), color = IdjThemeColors.danger)
            GlassTextButton(if (aggregate) "重试 · ${result.source.name}" else "重试此源") { controller.load(result) }
        }
        result.hasMore -> GlassTextButton("加载更多 · ${result.source.name}") { controller.load(result) }
        !aggregate && result.loaded && result.items.isEmpty() -> Text("没有找到相关书籍", color = IdjThemeColors.secondary)
    }
}
