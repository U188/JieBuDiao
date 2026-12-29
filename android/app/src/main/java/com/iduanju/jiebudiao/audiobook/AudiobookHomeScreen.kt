package com.iduanju.jiebudiao.audiobook

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.core.novel.NovelHit
import com.iduanju.jiebudiao.core.plugin.*
import com.iduanju.jiebudiao.novel.NovelPoster
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

internal fun Audiobook.asNovelCard() = NovelHit(url = id, name = title, author = narrator.ifBlank { author }, cover = cover,
    intro = description, latest = if (chapterCount > 0) "$chapterCount 章" else "")

@Composable
private fun rememberAudiobookPlugins(): List<PluginStore.Installed> {
    val app = IdjApp.instance
    return remember(app.plugins.plugins.toList(), app.cms.adultUnlocked) { app.plugins.audiobookPlugins() }
}

@Composable
internal fun rememberAudiobookSourceIds(plugins: List<PluginStore.Installed> = rememberAudiobookPlugins()): Set<String> {
    return remember(plugins) { plugins.mapTo(HashSet()) { it.id } }
}

@Composable
internal fun rememberAudiobookSourceNames(): Map<String, String> {
    val installed = IdjApp.instance.plugins.plugins.toList()
    return remember(installed) { installed.associate { it.id to it.name } }
}

@Composable
fun AudiobookHomeScreen() {
    val app = IdjApp.instance
    val go = LocalNavigate.current
    val plugins = rememberAudiobookPlugins()
    val sources = remember(plugins) {
        plugins.map { plugin ->
            AudioDiscoverySource(plugin.id, plugin.name, "${plugin.version}:${plugin.entryHash}",
                app.plugins.hasCapability(plugin.id, "home"), app.plugins.hasCapability(plugin.id, "category"),
                app.plugins.hasCapability(plugin.id, "search"))
        }
    }
    val model: AudiobookDiscoveryModel = viewModel()
    val controller = model.controller
    var shelf by rememberSaveable { mutableStateOf(true) }
    var selectedId by rememberSaveable { mutableStateOf(sources.firstOrNull()?.id.orEmpty()) }
    val source = sources.firstOrNull { it.id == selectedId } ?: sources.firstOrNull()
    val c = IdjThemeColors
    LaunchedEffect(sources, source, shelf) {
        controller.updateSources(sources)
        selectedId = source?.id.orEmpty()
        controller.activate(if (shelf) null else source)
    }
    DisposableEffect(controller) { onDispose { controller.activate(null) } }
    BackHandler(!shelf) { if (!controller.back()) shelf = true }
    Column(Modifier.fillMaxSize().background(c.bg)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .testTag("audiobookHome"),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (shelf) {
            val store = app.audiobookStore
            val search: () -> Unit = { go(audiobookSearchRoute("", source?.id.orEmpty(), false)) }
            AudiobookMasthead(shelf = true, onSelect = { shelf = it }) {
                if (sources.isNotEmpty() && (store.recents.isNotEmpty() || store.favorites.isNotEmpty())) IconButton(onClick = search) {
                    Icon(Icons.Rounded.Search, "搜索全部听书源", Modifier.size(22.dp), tint = c.text)
                }
            }
            AudiobookShelfHome(
                enabledSources = rememberAudiobookSourceIds(plugins),
                onSearch = search,
                onManageSources = { go("plugins") },
            )
        } else {
            AudiobookDiscovery(
                sources = sources,
                source = source,
                controller = controller,
                onShelf = { shelf = true },
                onSource = { selectedId = it.id },
                onSearch = { currentOnly -> go(audiobookSearchRoute("", source?.id.orEmpty(), currentOnly)) },
                onManage = { go("plugins") },
            )
        }
    }
}

@Composable
internal fun AudiobookMasthead(shelf: Boolean, onSelect: (Boolean) -> Unit, action: @Composable (Boolean) -> Unit) {
    val layout = audiobookLayout()
    val scale = LocalDensity.current.fontScale
    val compact = layout.compact
    val padding = if (layout.short) 8.dp else 10.dp
    Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(start = 16.dp, end = if (shelf) 5.dp else 16.dp)
        .padding(vertical = padding), horizontalAlignment = Alignment.End) {
        val stacked = layout.width < (if (shelf) 96.dp else 133.dp) + (if (shelf) 144.dp else 120.dp) * scale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            UnderlineTabs(listOf(true, false), shelf, { if (it) "我的书架" else "发现" }, compact, onSelect, masthead = true)
            Spacer(Modifier.weight(1f))
            if (!stacked) action(compact)
        }
        if (stacked) action(compact)
    }
}

@Composable
internal fun AudiobookShelfCell(book: Audiobook, modifier: Modifier, onOpen: () -> Unit) {
    val c = IdjThemeColors
    Column(modifier.pressClick(onClick = onOpen)) {
        NovelPoster(book.asNovelCard(), Modifier.fillMaxWidth().aspectRatio(.71f))
        Text(book.title, color = c.text, style = IdjType.workTitle, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(book.narrator.ifBlank { book.author }, color = c.secondary, style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun AudiobookEditorialRow(book: Audiobook, subtitle: String = "", onOpen: () -> Unit) {
    val c = IdjThemeColors
    Row(Modifier.fillMaxWidth().pressClick(onClick = onOpen).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        NovelPoster(book.asNovelCard(), Modifier.width(68.dp).aspectRatio(.71f), thumb = 68.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(book.title, color = c.text, style = IdjType.workTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle.ifBlank { listOf(book.author, book.narrator).distinct().filter { it.isNotBlank() }.joinToString(" · ") },
                color = c.secondary, style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (book.description.isNotBlank()) Text(book.description, color = c.secondary, style = IdjType.meta, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (book.chapterCount > 0) Text("共 ${book.chapterCount} 章", color = c.tertiary, style = IdjType.meta)
        }
    }
    Hairline(Modifier.padding(start = 98.dp, end = 16.dp))
}
