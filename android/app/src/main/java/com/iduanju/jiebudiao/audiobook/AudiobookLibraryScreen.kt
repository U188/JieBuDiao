package com.iduanju.jiebudiao.audiobook

import com.iduanju.jiebudiao.ui.theme.homeBackground
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.core.plugin.AudiobookProgress
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

internal enum class ShelfFilter(val label: String) { All("全部"), Listening("在听"), Fresh("未听") }

internal class AudiobookShelfItems(
    history: List<AudiobookProgress>, val favorites: List<Audiobook>, private val listenedCounts: Map<String, Int>,
) {
    val recent = history.take(3)
    val favoriteKeys = favorites.mapTo(hashSetOf()) { it.key }
    private val progress = history.associateBy { it.book.key }
    val titles = favorites.groupingBy { it.title }.eachCount()

    fun status(key: String) = progress[key]?.chapterTitle?.substringBefore(" · ")?.ifBlank { "已开始" }
        ?: listenedCounts[key]?.let { "已听 $it 章" }

    private fun started(key: String) = key in progress || key in listenedCounts

    fun books(filter: ShelfFilter, source: String, exclude: String? = null) = favorites.filter { book ->
        val key = book.key
        key != exclude && (source.isEmpty() || book.pluginId == source) && when (filter) {
            ShelfFilter.All -> true
            ShelfFilter.Listening -> started(key)
            ShelfFilter.Fresh -> !started(key)
        }
    }
}

@Composable
internal fun rememberShelfItems(): AudiobookShelfItems {
    val store = IdjApp.instance.audiobookStore
    val history = store.recents
    val favorites = store.favorites
    val listenedCounts = store.listenedCounts
    return remember(history, favorites, listenedCounts) { AudiobookShelfItems(history, favorites, listenedCounts) }
}

internal fun LazyListScope.favoriteRows(
    books: List<Audiobook>, shelf: AudiobookShelfItems, layout: AudiobookLayout, enabled: Set<String>,
    names: Map<String, String>, selection: Set<String>? = null, onClick: (Audiobook) -> Unit,
) {
    val columns = layout.gridColumns
    items(books.chunked(columns), key = { "favorite:${it.first().key}" }, contentType = { "favorites" }) { row ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(layout.gap)) {
            row.forEach { book ->
                val available = book.pluginId in enabled
                val status = if (!available) "来源失效" else shelf.status(book.key)
                val showSource = !available || selection != null || shelf.titles.getValue(book.title) > 1
                AudiobookTile(book, Modifier.weight(1f), onOpen = { onClick(book) }, status = status,
                    source = if (showSource) names[book.pluginId] ?: book.pluginId else "", checked = selection?.contains(book.key))
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
fun AudiobookLibraryScreen(
    onBack: () -> Unit, initialFavorites: Boolean = false, initialManagedKey: String = "", sourceId: String = "", filter: String = "",
) {
    if (IdjApp.instance.rememberAudiobookStore() == null) return GlassLoadingBar()
    if (!initialFavorites && initialManagedKey.isEmpty()) {
        AudiobookHistoryScreen(onBack)
        return
    }
    val shelf = rememberShelfItems()
    val enabled = rememberAudiobookSourceIds()
    val names = rememberAudiobookSourceNames()
    val colors = IdjThemeColors
    val layout = audiobookLayout()
    val go = LocalNavigate.current
    val category = ShelfFilter.entries.firstOrNull { it.name == filter } ?: ShelfFilter.All
    val books = remember(shelf, sourceId, category) {
        shelf.books(category, sourceId).sortedByDescending { it.key == initialManagedKey }
    }
    val keys = remember(books) { books.map { it.key } }
    var selection by rememberSaveable { mutableStateOf(listOfNotNull(initialManagedKey.takeIf { it in keys })) }
    val selected = remember(selection, keys) { selection.intersect(keys.toSet()) }
    var confirm by remember { mutableStateOf(false) }
    val all = selected.size == keys.size
    val bottom = rootBottomInset()
    Box(Modifier.fillMaxSize().homeBackground(colors.bg).testTag("audiobookLibrary")
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .padding(bottom = bottom), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxSize()) {
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                item("manage") {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("已选 ${selected.size} 本", Modifier.weight(1f), style = audiobookListTitle, color = colors.text)
                        GlassTextButton(if (all && keys.isNotEmpty()) "取消全选" else "全选", enabled = keys.isNotEmpty()) {
                            selection = if (all) emptyList() else keys
                        }
                        GlassTextButton("完成", onClick = onBack)
                    }
                }
                if (books.any { it.pluginId !in enabled }) item("unavailable") {
                    GlassTextButton("管理听书源", Modifier.padding(horizontal = 4.dp)) { go("plugins") }
                }
                if (books.isEmpty()) item("empty") { EmptyState("暂无符合条件的收藏") }
                favoriteRows(books, shelf, layout, enabled, names, selected) { book ->
                    selection = if (book.key in selected) selection - book.key else selection + book.key
                }
            }
            GlassButton("取消收藏", Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 48.dp),
                ButtonTone.Danger, ButtonSize.Large, enabled = selected.isNotEmpty()) { confirm = true }
        }
    }
    if (confirm) GlassConfirm(onDismissRequest = { confirm = false }, title = "取消收藏这 ${selected.size} 本书？",
        message = "收听记录和已听章节会保留。", confirmText = "取消收藏", dismissText = "保留", destructive = true,
        confirmEnabled = selected.isNotEmpty(), onConfirm = {
            IdjApp.instance.audiobookStore.removeFavorites(selected)
            confirm = false
            onBack()
        })
}
