package com.iduanju.jiebudiao.audiobook

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.ExpandDockAtTop
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun AudiobookDiscovery(
    sources: List<AudioDiscoverySource>, source: AudioDiscoverySource?, controller: AudiobookDiscoveryController,
    onShelf: () -> Unit, onSource: (AudioDiscoverySource) -> Unit, onSearch: (Boolean) -> Unit, onManage: () -> Unit,
) {
    val session = controller.active?.takeIf { it.source == source }
    var rack by remember(source) { mutableStateOf(false) }
    var catalog by remember(source) { mutableStateOf(false) }
    val switchSource = { rack = !rack }
    val selectSource: (Int) -> Unit = { index ->
        rack = false
        catalog = false
        onSource(sources[index])
    }
    BackHandler(rack || catalog) { if (rack) rack = false else catalog = false }
    val choices = session?.choices.orEmpty()
    val rank = remember(choices) { choices.values.firstOrNull { it.category.isRank } }
    val selectCategory: (AudioDiscoveryChoice) -> Unit = { choice ->
        catalog = false
        controller.select(choice)
    }
    val channel: @Composable () -> Unit = {
        if (source != null) DiscoveryChannel(choices.isNotEmpty(), catalog, rank != null,
            { onSearch(false) }, { catalog = !catalog }, { rank?.let(selectCategory) })
    }
    val pinned = LocalLayoutMetrics.current.heightDp >= 480
    val scrollingChannel = if (pinned) null else channel
    val inset = rootBottomInset()
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        DiscoveryMasthead(sources, source, rack, onShelf, switchSource, selectSource)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxSize().testTag("audiobookSource:${source?.id.orEmpty()}")) {
                if (pinned) channel()
                if (source == null || !source.home || session == null) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = inset + 20.dp)) {
                        if (!pinned) item { channel() }
                        item {
                            when {
                                source == null -> EmptyState("还没有可用的听书源", icon = Icons.Rounded.Layers,
                                    actionText = "管理听书源", onAction = onManage)
                                !source.home && source.search -> EmptyState("这个来源仅支持搜索", icon = Icons.Rounded.Search,
                                    actionText = "搜索此源", onAction = { onSearch(true) })
                                !source.home -> DiscoveryEmpty(switchSource)
                                else -> DiscoveryLoading()
                            }
                        }
                    }
                } else if (catalog) {
                    DiscoveryCatalog(session, scrollingChannel, { catalog = false }, selectCategory)
                } else key(session.page) {
                    DiscoveryFeed(session, controller, switchSource, scrollingChannel)
                }
            }
            if (rack && source != null) {
                DiscoverySourceRack(sources, source, controller::sourceLabel, selectSource,
                    onDismiss = { rack = false }, onManage = { rack = false; onManage() })
            }
        }
    }
}

@Composable
private fun DiscoveryChannel(
    categories: Boolean, catalog: Boolean, rank: Boolean, onSearch: () -> Unit, onCategories: () -> Unit, onRank: () -> Unit,
) {
    val width = LocalLayoutMetrics.current.widthDp.coerceAtMost(520)
    val compact = width <= 336 * LocalDensity.current.fontScale
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact || width <= 350) 10.dp else 16.dp)) {
        DSSearchBar(if (compact && categories) "搜索" else "搜索书名、主播",
            Modifier.weight(1f).pressClick(label = "搜索全部听书源", onClick = onSearch))
        if (categories) DiscoveryTool(Icons.AutoMirrored.Rounded.MenuBook, "分类", onCategories, catalog)
        if (rank) DiscoveryTool(Icons.Rounded.Leaderboard, "榜单", onRank)
    }
}

@Composable
private fun DiscoveryTool(icon: ImageVector, label: String, onClick: () -> Unit, expanded: Boolean = false) {
    val color = if (expanded) IdjThemeColors.accent else IdjThemeColors.secondary
    Row(Modifier.clickable(role = Role.Button, onClick = onClick).semantics { if (expanded) stateDescription = "已展开" }
        .sizeIn(minHeight = 48.dp, minWidth = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, Modifier.size(17.dp), tint = color)
        Text(label, style = IdjType.action, color = color, fontWeight = if (expanded) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun DiscoveryFeed(
    session: AudioDiscoverySession, controller: AudiobookDiscoveryController, switchSource: () -> Unit,
    channel: (@Composable () -> Unit)?,
) {
    val page = session.page
    val content = page.content
    val selection = session.selection
    val list = page.rememberPosition()
    val bottom = rootBottomInset()
    val go = LocalNavigate.current
    val error = page.error
    ExpandDockAtTop(list)
    GlassPullToRefresh(page.busy && content != null && !page.failedMore, controller::refresh, Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag("audiobookDiscoveryList"), state = list,
            contentPadding = PaddingValues(bottom = bottom + 20.dp)) {
            if (channel != null) item("channel") { channel() }
            if (content == null) {
                if (selection != null && session.backLabel != null) {
                    item("category") { DiscoveryCategory(session, selection, controller) }
                }
                item("loading") {
                    if (error == null) DiscoveryLoading()
                    else ErrorState("${session.source.name}暂时无法加载", note = error, retryText = "重新加载", onRetry = controller::retry)
                }
                return@LazyColumn
            }
            if (error != null && !page.failedMore) item("refresh") { DiscoveryRetry("刷新失败，已保留上次内容", controller::retry) }
            discoveryBooks(session, page, content, controller) { go(audiobookDetailRoute(it)) }
            val more = selection != null && content.hasMore
            if (content.items.isEmpty() && content.sections.none { it.items.isNotEmpty() } && !more && error == null) {
                item("empty") { DiscoveryEmpty(switchSource) }
            }
            if (more) item("pagination") {
                if (error != null && page.failedMore) DiscoveryRetry("下一页加载失败", controller::retry)
                else if (error == null) {
                    LaunchedEffect(page.nextPage, page.busy) { if (!page.busy) controller.loadMore() }
                    GlassLoadingBar(Modifier.padding(horizontal = 16.dp, vertical = 20.dp))
                }
            }
        }
    }
}

@Composable
internal fun DiscoveryCategory(session: AudioDiscoverySession, choice: AudioDiscoveryChoice, controller: AudiobookDiscoveryController) {
    val colors = IdjThemeColors
    val category = choice.category
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        session.backLabel?.let { label ->
            Row(Modifier.widthIn(max = 136.dp).clickable(role = Role.Button, onClickLabel = "返回$label") { controller.back() }
                .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, Modifier.size(18.dp), tint = colors.accent)
                Text(label, color = colors.accent, style = IdjType.action, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(category.name, Modifier.weight(1f), style = audiobookHeading, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    val children = session.page.content?.categories.orEmpty().ifEmpty { category.children }
    if (children.isNotEmpty()) LazyRow(state = session.page.rememberPosition("children"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(children, key = { it.id }) { child ->
            OptionChip(child.name, false, minHeight = 48.dp) { controller.select(AudioDiscoveryChoice(child, choice.parents + category)) }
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
