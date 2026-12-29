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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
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
fun AudiobookHomeScreen() {
    val app = IdjApp.instance
    val go = LocalNavigate.current
    val sources = app.plugins.audiobookPlugins().map { plugin ->
        AudioDiscoverySource(plugin.id, plugin.name, plugin.version,
            app.plugins.hasCapability(plugin.id, "home"), app.plugins.hasCapability(plugin.id, "category"),
            app.plugins.hasCapability(plugin.id, "search"))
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
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().testTag("audiobookHome")) {
        if (shelf) {
            Row(Modifier.fillMaxWidth().padding(horizontal = LocalLayoutMetrics.current.editorialPadding),
                verticalAlignment = Alignment.CenterVertically) {
                AudiobookTabs(shelf, { shelf = it }, Modifier.weight(1f))
                IconButton(onClick = { go(audiobookSearchRoute("", source?.id.orEmpty(), false)) }) {
                    Icon(Icons.Rounded.Search, "搜索全部听书源", tint = c.text)
                }
                IconButton(onClick = { go("plugins") }) {
                    Icon(Icons.Rounded.Tune, "管理听书源", tint = c.text)
                }
            }
            AudiobookShelfHome(
                onDiscover = { shelf = false },
                onSearch = { go(audiobookSearchRoute("", source?.id.orEmpty(), false)) },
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
internal fun AudiobookTabs(shelf: Boolean, onSelect: (Boolean) -> Unit, modifier: Modifier = Modifier, small: Boolean = false) {
    UnderlineTabs(listOf(true, false), shelf, { if (it) "我的书架" else "发现" }, small, onSelect, modifier)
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
