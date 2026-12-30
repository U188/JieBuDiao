package com.iduanju.jiebudiao.audiobook

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.ExpandDockAtTop
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

private enum class DiscoveryPanel { Sources, Groups, Narrators, Find, Search, LocalSearch }

@Composable
internal fun AudiobookDiscovery(
    sources: List<AudioDiscoverySource>, source: AudioDiscoverySource?, controller: AudiobookDiscoveryController,
    onShelf: () -> Unit, onSource: (AudioDiscoverySource) -> Unit, onManage: () -> Unit,
) {
    val session = controller.active?.takeIf { it.source == source }
    var panel by rememberSaveable(source?.id, source?.revision) { mutableStateOf<DiscoveryPanel?>(null) }
    val dismiss = { panel = null }
    val switchSource = { panel = DiscoveryPanel.Sources }
    val selectSource: (Int) -> Unit = { index -> dismiss(); onSource(sources[index]) }
    val selectCategory: (AudioDiscoveryChoice?) -> Unit = { choice -> dismiss(); controller.select(choice) }
    val masthead: @Composable () -> Unit = {
        DiscoveryMasthead(sources, source, panel == DiscoveryPanel.Sources, onShelf, switchSource, selectSource) {
            panel = DiscoveryPanel.Search
        }
    }
    Box(Modifier.widthIn(max = 520.dp).fillMaxSize().testTag("audiobookSource:${source?.id.orEmpty()}")) {
        if (source == null || !source.home || session == null) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = rootBottomInset() + 20.dp)) {
                item { masthead() }
                item {
                    when {
                        source == null -> EmptyState("还没有可用的听书源", icon = Icons.Rounded.Layers,
                            actionText = "管理听书源", onAction = onManage)
                        !source.home && source.search -> EmptyState("这个来源仅支持搜索", icon = Icons.Rounded.Search,
                            actionText = "搜索此源", onAction = { panel = DiscoveryPanel.LocalSearch })
                        !source.home -> DiscoveryEmpty(switchSource)
                        else -> DiscoveryLoading()
                    }
                }
            }
        } else {
            val page = session.page
            val hasChannel = session.choices.isNotEmpty() || page.narrators.size > 1 || page.narrator.isNotEmpty()
            key(page, page.narrator) {
                DiscoveryFeed(session, controller, switchSource, { panel = DiscoveryPanel.Find }) {
                    masthead()
                    if (hasChannel) DiscoveryChannel(session, { panel = DiscoveryPanel.Groups }, selectCategory) {
                        panel = DiscoveryPanel.Narrators
                    }
                }
            }
        }
    }
    if (source == null) return
    when (panel) {
        DiscoveryPanel.Sources -> DiscoverySourceSheet(sources, source, controller::sourceLabel, selectSource, dismiss) {
            dismiss(); onManage()
        }
        DiscoveryPanel.Groups -> if (session != null) DiscoverySheet("选择栏目", dismiss) {
            DiscoveryCatalog(session.groups, session.selection, selectCategory)
        }
        DiscoveryPanel.Narrators -> if (session != null) DiscoverySheet("筛选主播", dismiss) {
            DiscoveryCatalog(emptyMap(), null, selectCategory, session.page.narrators) { name ->
                dismiss(); session.page.filter(name)
            }
        }
        DiscoveryPanel.Find, DiscoveryPanel.Search, DiscoveryPanel.LocalSearch -> DiscoveryFinder(
            source, controller, focus = panel != DiscoveryPanel.Find, local = panel == DiscoveryPanel.LocalSearch,
            onSelect = selectCategory, onDismiss = dismiss,
        )
        null -> Unit
    }
}

@Composable
private fun DiscoveryFeed(
    session: AudioDiscoverySession, controller: AudiobookDiscoveryController, switchSource: () -> Unit,
    onFind: () -> Unit, header: @Composable () -> Unit,
) {
    val page = session.page
    val narrator = page.narrator
    val list = remember { LazyListState(page.position.first, page.position.second) }
    DisposableEffect(list) {
        onDispose {
            if (page.narrator == narrator) page.position = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset
        }
    }
    val pastHeader by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    val bottom = rootBottomInset()
    val layout = audiobookLayout()
    val go = LocalNavigate.current
    val error = page.error
    val content = page.content
    val books = page.books
    val ranked = session.selected?.isRank == true
    val initial = session.selection == session.initial
    val picks = remember(books, initial, ranked, narrator) {
        if (!initial || ranked || narrator.isNotEmpty()) emptyList() else books.asSequence()
            .filter { it.narrator.isNotBlank() }.distinctBy { it.narrator.trim() }.take(3).toList()
    }
    val featured = picks.firstOrNull { it.key == session.featuredKey } ?: picks.firstOrNull()
    val visible = remember(books, featured, narrator) {
        books.withIndex().filter { (_, book) -> book != featured && (narrator.isEmpty() || book.narrator.trim() == narrator) }
    }
    val more = session.selected != null && content?.hasMore == true
    ExpandDockAtTop(list)
    GlassPullToRefresh(page.busy && content != null && !page.failedMore, controller::refresh, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag("audiobookDiscoveryList"), state = list,
            contentPadding = PaddingValues(bottom = bottom + if (visible.isEmpty()) 20.dp else 78.dp)) {
            item("header") { Column { header() } }
            if (content == null) {
                item("loading") {
                    if (error == null) DiscoveryLoading()
                    else ErrorState("${session.source.name}暂时无法加载", note = error, retryText = "重新加载", onRetry = controller::retry)
                }
                return@LazyColumn
            }
            if (error != null && !page.failedMore) item("refresh") { DiscoveryRetry("刷新失败，已保留上次内容", controller::retry) }
            discoveryBooks(visible, ranked, picks, featured, layout, { session.featuredKey = it.key }) { go(audiobookDetailRoute(it)) }
            if (books.isEmpty() && !more && error == null) item("empty") { DiscoveryEmpty(switchSource) }
            if (more) item("pagination") {
                when {
                    error != null && page.failedMore -> DiscoveryRetry("下一页加载失败", controller::retry)
                    error != null -> Unit
                    narrator.isNotEmpty() && !page.busy -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(controller::loadMore) { Text("加载更多", color = IdjThemeColors.accent) }
                    }
                    else -> {
                        LaunchedEffect(page.nextPage, page.busy) { if (!page.busy) controller.loadMore() }
                        GlassLoadingBar(Modifier.padding(horizontal = 16.dp, vertical = 20.dp))
                    }
                }
            }
        }
    }
    if (pastHeader && visible.isNotEmpty()) {
        val colors = IdjThemeColors
        Box(Modifier.fillMaxSize().padding(end = 16.dp, bottom = bottom + 12.dp), contentAlignment = Alignment.BottomEnd) {
            Row(Modifier.dropShadow(CircleShape, audiobookPanelShadow).background(colors.surface, CircleShape)
                .pressClick(onClick = onFind).heightIn(min = 48.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Search, null, Modifier.size(18.dp), tint = colors.accent)
                Text("找书", color = colors.accent, style = IdjType.action)
            }
        }
    }
}

@Composable
private fun DiscoveryEmpty(switchSource: () -> Unit) {
    EmptyState("这个来源暂无内容", icon = Icons.AutoMirrored.Rounded.MenuBook, actionText = "换个听书源", onAction = switchSource)
}

@Composable
private fun DiscoveryRetry(message: String, retry: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f), style = IdjType.action, color = colors.warning)
        TextButton(retry) { Text("重试", color = colors.accent) }
    }
}

@Composable
private fun DiscoveryLoading() {
    val colors = IdjThemeColors
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
        .background(colors.surface, RoundedCornerShape(22.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        SkeletonBlock(Modifier.fillMaxWidth().height(12.dp))
        SkeletonBlock(Modifier.fillMaxWidth(.62f).height(12.dp))
        Text("正在加载听书内容", style = IdjType.action, color = colors.secondary)
        SkeletonBlock(Modifier.fillMaxWidth().height(44.dp))
    }
}
