package com.iduanju.jiebudiao.audiobook

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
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
import com.iduanju.jiebudiao.novel.NovelRankPodium
import com.iduanju.jiebudiao.novel.NovelRankRow
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal fun Audiobook.asNovelCard() = NovelHit(url = id, name = title, author = narrator.ifBlank { author }, cover = cover,
    intro = description, latest = if (chapterCount > 0) "$chapterCount 章" else "")

@Composable
fun AudiobookHomeScreen() {
    val app = IdjApp.instance
    val go = LocalNavigate.current
    val sources = app.plugins.audiobookPlugins().map { p -> AudioDiscoverySource(p.id, p.name, p.version,
        app.plugins.hasCapability(p.id, "home"), app.plugins.hasCapability(p.id, "category")) }
    val model: AudiobookDiscoveryModel = viewModel()
    val controller = model.controller
    var shelf by rememberSaveable { mutableStateOf(true) }
    var selectedId by rememberSaveable { mutableStateOf(sources.firstOrNull()?.id.orEmpty()) }
    val source = sources.firstOrNull { it.id == selectedId } ?: sources.firstOrNull()
    val pager = rememberPagerState(initialPage = sources.indexOf(source).coerceAtLeast(0)) { sources.size }
    val scope = rememberCoroutineScope()
    val c = IdjThemeColors
    LaunchedEffect(sources, shelf) {
        controller.updateSources(sources)
        if (sources.isNotEmpty()) {
            val index = sources.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
            selectedId = sources[index].id
            pager.scrollToPage(index)
        } else selectedId = ""
    }
    LaunchedEffect(pager, sources) {
        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { sources.getOrNull(it)?.let { selectedId = it.id } }
    }
    LaunchedEffect(source, shelf) { controller.activate(if (shelf) null else source) }
    DisposableEffect(controller) { onDispose { controller.activate(null) } }
    BackHandler(!shelf) { if (!controller.back()) shelf = true }
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().testTag("audiobookHome")) {
        val inset = LocalLayoutMetrics.current.editorialPadding
        EditorialMasthead("听书", Modifier.padding(horizontal = inset),
            actions = listOf(
                EditorialAction(Icons.Rounded.Search, "搜索全部听书源") { go(audiobookSearchRoute("", source?.id.orEmpty(), false)) },
                EditorialAction(Icons.Rounded.Tune, "管理听书源") { go("plugins") },
            ))
        Row(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 4.dp)) {
            UnderlineTabs(listOf(true, false), shelf, { if (it) "我的书架" else "发现" }, onSelect = { shelf = it })
        }
        if (shelf) {
            AudiobookLibraryScreen(onBack = {}, embedded = true, onDiscover = { shelf = false },
                onSearch = { go(audiobookSearchRoute("", source?.id.orEmpty(), false)) })
        } else if (sources.isEmpty()) {
            EmptyState("添加听书源，发现好故事", note = "导入听书插件后，可在这里浏览各个源的分类与推荐。",
                actionText = "导入听书源", onAction = { go("plugins") }, modifier = Modifier.padding(20.dp))
        } else {
            LazyRow(Modifier.fillMaxWidth().testTag("audiobookSources"), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sources, key = { it.id }) { s -> ToneChip(s.name, s.id == selectedId, small = true) {
                    selectedId = s.id
                    scope.launch { pager.scrollToPage(sources.indexOf(s)) }
                } }
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { sources[it].id }, beyondViewportPageCount = 0) { index ->
                val target = sources[index]
                val session = controller.active?.takeIf { it.source == target }
                if (session == null) DiscoverySkeleton()
                else AudiobookDiscoveryPage(session, controller, onSearch = { go(audiobookSearchRoute("", target.id, true)) })
            }
        }
    }
}

@Composable
private fun DiscoverySkeleton() {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SkeletonBlock(Modifier.fillMaxWidth(.65f).height(32.dp))
        repeat(5) { RowSkeleton() }
    }
}

@Composable
private fun AudiobookDiscoveryPage(session: AudioDiscoverySession, controller: AudiobookDiscoveryController, onSearch: () -> Unit) {
    val go = LocalNavigate.current
    val c = IdjThemeColors
    val groups = session.groups
    val group = groups.firstOrNull { it.key == session.groupKey } ?: groups.firstOrNull()
    val home = session.home.content
    val hasOverview = home?.let { it.items.isNotEmpty() || it.sections.isNotEmpty() } == true
    val state = session.page
    val content = state.content
    val bottom = rootBottomInset()
    if (!session.source.home) {
        EmptyState("这个听书源提供搜索找书", note = "暂未提供发现栏目。", actionText = "搜索此源", onAction = onSearch)
        return
    }
    Column(Modifier.fillMaxSize().testTag("audiobookSource:${session.source.id}")) {
        if (home == null) {
            if (session.home.error != null) ErrorState("${session.source.name}暂时无法加载", note = session.home.error, onRetry = controller::retry)
            else DiscoverySkeleton()
            return@Column
        }
        if (groups.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 4.dp)) {
                if (hasOverview) TextButton(onClick = controller::showHome) { Text("推荐", color = if (session.homeSelected) c.accent else c.secondary) }
                UnderlineTabs(groups, group ?: groups.first(), { it.title }, small = true, onSelect = controller::selectGroup)
            }
            if (!session.homeSelected && group != null && group.entries.size > 1) LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(group.entries, key = { it.id }) { category -> ToneChip(category.name, session.selected?.id == category.id, small = true) { controller.select(category) } }
            }
        }
        val children = content?.categories?.takeIf { it.isNotEmpty() } ?: session.selected?.children.orEmpty()
        val secondLevel = group?.entries.orEmpty().map { it.id }.toSet()
        if (!session.homeSelected && children.isNotEmpty() && children.any { it.id !in secondLevel }) LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(children, key = { it.id }) { category -> ToneChip(category.name, false, small = true) { controller.select(category, descend = true) } }
        }
        if (session.trail.isNotEmpty()) TextButton(onClick = { controller.back() }) { Text("返回 ${session.trail.last().name}") }
        key(session.source.id, session.source.version, if (session.homeSelected) "home" else session.selected?.id) {
            val list = rememberLazyListState(state.scrollIndex, state.scrollOffset)
            com.iduanju.jiebudiao.ui.ExpandDockAtTop(list)
            DisposableEffect(state, list) { onDispose { state.scrollIndex = list.firstVisibleItemIndex; state.scrollOffset = list.firstVisibleItemScrollOffset } }
            GlassPullToRefresh(state.busy && content != null && !state.failedMore, controller::refresh, Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize().testTag("audiobookDiscoveryList"), state = list, contentPadding = PaddingValues(bottom = bottom)) {
                    if (state.error != null) item("error") {
                        ErrorState(if (content == null) "暂时无法加载" else "更新失败，已保留上次内容", note = state.error, onRetry = controller::retry)
                    }
                    if (state.busy && content == null) items(6, key = { "loading$it" }) { RowSkeleton(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
                    content?.sections?.forEach { section -> item("section:${section.id}") {
                        EditorialSectionHeader(section.title, Modifier.padding(horizontal = 16.dp),
                            onMore = if (section.categoryId.isNotBlank() && session.source.category) ({
                                controller.select(AudiobookCategory(section.categoryId, section.title))
                            }) else null)
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(section.items, key = { it.key }) { book -> AudiobookShelfCell(book, Modifier.width(104.dp)) { go(audiobookDetailRoute(book)) } }
                        }
                    } }
                    val books = content?.items.orEmpty()
                    val ranked = !session.homeSelected && session.selected?.isRank == true
                    if (ranked && books.size >= 3) item("podium") {
                        NovelRankPodium(books.take(3).map { it.asNovelCard() }) { hit -> books.firstOrNull { it.id == hit.url }?.let { go(audiobookDetailRoute(it)) } }
                    }
                    if (ranked) itemsIndexed(if (books.size >= 3) books.drop(3) else books, key = { _, b -> b.key }) { i, b ->
                        NovelRankRow(b.asNovelCard(), i + if (books.size >= 3) 4 else 1) { go(audiobookDetailRoute(b)) }
                    } else items(books, key = { it.key }) { book -> AudiobookEditorialRow(book) { go(audiobookDetailRoute(book)) } }
                    if (content != null && books.isEmpty() && content.sections.isEmpty() && !state.busy && state.error == null) item("empty") {
                        EmptyState("这个栏目暂无书籍", note = "可以切换上方分类，或稍后下拉刷新。")
                    }
                    if (!session.homeSelected && content?.hasMore == true && state.error == null) item("more") {
                        LaunchedEffect(state.nextPage, state.busy) { if (!state.busy) controller.loadMore() }
                        GlassLoadingBar(Modifier.padding(horizontal = 16.dp, vertical = 20.dp))
                    }
                    if (books.isNotEmpty() && content?.hasMore != true && !state.busy) item("end") {
                        Text("已显示全部", color = c.tertiary, style = IdjType.meta, modifier = Modifier.fillMaxWidth().padding(20.dp))
                    }
                }
            }
        }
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
