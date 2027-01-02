package com.iduanju.jiebudiao.audiobook

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.core.novel.NovelHit
import com.iduanju.jiebudiao.core.plugin.*
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.homeBackground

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
    val shelfState = rememberSaveableStateHolder()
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
    Column(Modifier.fillMaxSize().homeBackground(c.bg)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .testTag("audiobookHome"),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (app.rememberAudiobookStore() == null) {
            GlassLoadingBar()
        } else if (shelf) {
            shelfState.SaveableStateProvider("shelf") {
                AudiobookShelfHome(
                    enabledSources = rememberAudiobookSourceIds(plugins),
                    onDiscover = { shelf = false },
                    onSearch = { go(audiobookSearchRoute("", source?.id.orEmpty(), false)) },
                    onManageSources = { go("plugins") },
                )
            }
        } else {
            AudiobookDiscovery(
                sources = sources,
                source = source,
                controller = controller,
                onShelf = { shelf = true },
                onSource = { selectedId = it.id },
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
    Box(Modifier.fillMaxWidth()) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(start = 16.dp, end = if (shelf) 5.dp else 8.dp,
            top = padding, bottom = if (shelf) padding else 4.dp), horizontalAlignment = Alignment.End) {
            val stacked = shelf && layout.width < 134.dp + 162.dp * scale
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                UnderlineTabs(listOf(true, false), shelf, { if (!it) "发现" else if (shelf) "我的书架" else "书架" },
                    compact, onSelect, masthead = true, mastheadIndicator = false)
                if (!stacked) Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { action(compact) }
            }
            if (stacked) action(compact)
        }
    }
}
