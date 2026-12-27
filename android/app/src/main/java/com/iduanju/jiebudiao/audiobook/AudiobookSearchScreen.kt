package com.iduanju.jiebudiao.audiobook

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.data.SearchHistoryStore
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.GlassTextField
import com.iduanju.jiebudiao.ui.components.OptionChip
import com.iduanju.jiebudiao.ui.components.SearchHistorySection
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

internal fun audiobookSearchRoute(query: String, sourceId: String, currentOnly: Boolean) =
    "audiobook/search?q=${Uri.encode(query)}&source=${Uri.encode(sourceId)}&current=$currentOnly"

@Composable
fun AudiobookSearchScreen(initialQuery: String, sourceId: String, initialCurrentOnly: Boolean, onBack: () -> Unit) {
    val app = IdjApp.instance
    val searchHistory = remember(app) { SearchHistoryStore(app, "audiobook") }
    val go = LocalNavigate.current
    val keyboard = LocalSoftwareKeyboardController.current
    var text by rememberSaveable { mutableStateOf(initialQuery) }
    var submitted by rememberSaveable { mutableStateOf(initialQuery.trim()) }
    var currentOnly by rememberSaveable { mutableStateOf(initialCurrentOnly) }
    val model: AudiobookSearchModel = viewModel()
    val controller = model.controller
    val installed = app.plugins.audiobookPlugins()
    val sources = installed.map { p -> AudiobookSearchSource(p.id, p.name, p.version, app.plugins.hasCapability(p.id, "search"),
        app.plugins.manifest(p.id)?.raw?.optString("searchNotice").orEmpty().take(300)) }
    val current = sources.firstOrNull { it.id == sourceId }
    val targets = if (currentOnly) listOfNotNull(current) else sources
    LaunchedEffect(initialQuery) { searchHistory.add(initialQuery) }
    LaunchedEffect(submitted, targets) { controller.submit(submitted, targets) }
    val list = rememberLazyListState()
    LaunchedEffect(submitted, currentOnly) { list.scrollToItem(0) }
    val bottom = rootBottomInset()
    fun submit() {
        if (text.isBlank()) return
        text = text.trim()
        searchHistory.add(text)
        submitted = text.trim()
        controller.submit(submitted, targets, force = true)
        keyboard?.hide()
    }
    Column(Modifier.fillMaxSize().background(IdjThemeColors.bg).statusBarsPadding().testTag("audiobookAggregateSearch")) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = IdjThemeColors.text) }
            GlassTextField(text, { text = it }, Modifier.weight(1f), placeholder = "搜索书名、作者或主播", icon = Icons.Default.Search,
                capsule = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { submit() }))
            IconButton(onClick = ::submit, enabled = text.isNotBlank()) { Icon(Icons.Default.Search, "搜索", tint = IdjThemeColors.text) }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { OptionChip("全部源", !currentOnly) { currentOnly = false } }
            if (current != null || currentOnly) item { OptionChip(current?.name ?: "当前源已停用", currentOnly) { currentOnly = true } }
        }
        LazyColumn(state = list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (text.isBlank() && searchHistory.entries.isNotEmpty()) item("search-history") {
                SearchHistorySection(searchHistory.entries, "audiobook", onPick = { term -> text = term; submit() },
                    onRemove = searchHistory::remove, onClear = searchHistory::clear)
            }
            if (text.isBlank() && searchHistory.entries.isEmpty()) item { Text("输入关键词，搜索已启用的听书源。", color = IdjThemeColors.secondary) }
            if (targets.isEmpty()) item {
                Text(if (currentOnly) "当前听书源已停用或移除，可切换全部源。" else "暂无已启用的听书源", color = IdjThemeColors.secondary)
                TextButton(onClick = { go("plugins") }) { Text("管理听书源") }
            }
            (if (text.isBlank()) emptyList() else controller.results).forEach { result ->
                item("source:${result.source.id}") {
                    Text("${result.source.name} · ${result.items.size}${if (result.hasMore) "+" else ""} 本", fontWeight = FontWeight.Bold, fontSize = 18.sp,
                        color = IdjThemeColors.text, modifier = Modifier.padding(top = 12.dp))
                    if (result.source.notice.isNotBlank()) Text(result.source.notice, fontSize = 12.sp, color = IdjThemeColors.secondary)
                    if (!result.source.searchable) Text("此源不支持搜索，可在插件页面浏览。", color = IdjThemeColors.secondary)
                }
                items(result.items, key = { "result:${result.source.id}:${it.id}" }) { book ->
                    AudiobookEditorialRow(book, listOf(result.source.name, book.author, book.narrator).filter { it.isNotBlank() }.joinToString(" · ")) { go(audiobookDetailRoute(book)) }
                }
                item("status:${result.source.id}") {
                    if (result.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (result.error != null) {
                        Text(result.error.orEmpty(), color = IdjThemeColors.danger)
                        TextButton(onClick = { controller.load(result) }) { Text("重试此源") }
                    } else if (result.loaded && result.items.isEmpty()) Text("没有找到相关书籍", color = IdjThemeColors.secondary)
                    if (result.hasMore && !result.busy && result.error == null) TextButton(onClick = { controller.load(result) }) { Text("加载更多 · ${result.source.name}") }
                }
            }
        }
    }
}
