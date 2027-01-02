package com.iduanju.jiebudiao.novel

import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.wallHeaderInk
import com.iduanju.jiebudiao.ui.theme.wallInk

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.iduanju.jiebudiao.core.novel.*
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class DiscoveryState(private val vm: NovelViewModel, val source: NovelSource?) {
    var hits by mutableStateOf(emptyList<NovelHit>())
        private set
    var categories by mutableStateOf(emptyList<NovelCategory>())
        private set
    var group by mutableStateOf("")
        private set
    var category by mutableStateOf<NovelCategory?>(null)
        private set
    var anchor by mutableIntStateOf(0)
    var more by mutableStateOf(false)
        private set
    private var next = 1
    private var started = false
    val loading get() = vm.rankBusy
    val error get() = vm.rankError

    fun start() {
        if (!started && source != null) reload()
    }

    fun reload(control: NovelCategory? = null, value: String? = null) {
        val current = source ?: return
        started = true
        clear()
        vm.rankWork { token ->
            val loaded = withContext(Dispatchers.IO) {
                if (control != null) NovelSources.categoryAction(current, control, value)
                NovelSources.categories(current)
            }
            if (token != vm.rankGeneration) return@rankWork
            categories = loaded
            category = NovelSources.refreshedCategory(category, loaded, group)
                ?: loaded.firstOrNull { !it.isControl && it.url.isNotBlank() }
            group = category?.group ?: loaded.firstOrNull()?.group.orEmpty()
            load(token)
        }
    }

    fun select(name: String, choice: NovelCategory? = null) {
        group = name
        category = choice ?: categories.firstOrNull { it.group == name && !it.isControl && it.url.isNotBlank() }
        clear()
        vm.rankWork { load(it) }
    }

    private fun clear() {
        hits = emptyList()
        anchor = 0
        next = 1
        more = false
    }

    fun append(target: Int) {
        if (!loading && more) vm.rankWork { token ->
            load(token)
            if (token == vm.rankGeneration && target < hits.size) anchor = target
        }
    }

    private suspend fun load(token: Int) {
        val current = source ?: return
        val chosen = category ?: return
        val batch = next
        val (result, hasMore) = withContext(Dispatchers.IO) { NovelSources.searchPage(current, "", batch, chosen) }
        if (token != vm.rankGeneration) return
        val seen = hits.mapTo(HashSet()) { it.url }
        val fresh = result.filter { seen.add(it.url) }
        hits = hits + fresh
        more = hasMore && fresh.isNotEmpty()
        next++
    }
}

@Composable
internal fun NovelDiscovery(
    state: DiscoveryState, enabled: List<NovelSource>, ready: Boolean, onSelect: (String) -> Unit,
    onShelf: () -> Unit, onSearch: () -> Unit, onManage: () -> Unit, onOpen: (String, NovelHit) -> Unit,
) {
    val colors = IdjThemeColors
    val source = state.source
    val groups = remember(state.categories) { state.categories.map { it.group }.distinct() }
    val (controls, choices) = remember(state.categories, state.group) {
        state.categories.filter { it.group == state.group }.partition { it.isControl }
    }
    var showGroups by remember(state) { mutableStateOf(false) }
    var showFilters by remember(state) { mutableStateOf(false) }
    val edge = LocalLayoutMetrics.current.editorialPadding.coerceIn(16.dp, 20.dp)
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = rootBottomInset() + 4.dp)) {
        val viewport = constraints.maxHeight
        Layout(modifier = Modifier.fillMaxWidth().verticalScroll(scroll), content = {
            Column {
                BoxWithConstraints(Modifier.fillMaxWidth().padding(start = edge, end = 8.dp, top = 8.dp, bottom = 4.dp)) {
                    val small = maxWidth < 340.dp * LocalDensity.current.fontScale
                    val actionsWidth = 6.dp + (if (source != null) 48.dp else 0.dp) + (if (state.category != null) 48.dp else 0.dp)
                    val tabsWidth = (maxWidth - actionsWidth).coerceAtLeast(0.dp)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        UnderlineTabs(listOf(true, false), false, { if (it) "我的书架" else "发现" }, small = small,
                            onSelect = { if (it) onShelf() else state.anchor = 0 }, masthead = true, mastheadIndicator = false,
                            modifier = Modifier.widthIn(max = tabsWidth))
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                            if (source != null) NovelSourceSwitch(enabled, source.id, false, onSelect, onManage)
                        }
                        if (state.category != null) PlainIconButton(Icons.Rounded.Search, "搜书", tint = colors.text.wallHeaderInk(trailing = true), onClick = onSearch)
                    }
                }
                if (groups.size > 1 || choices.isNotEmpty() || controls.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(start = edge, end = if (controls.isEmpty()) edge else 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (groups.size > 1) {
                            Row(Modifier.widthIn(min = 48.dp, max = 100.dp).heightIn(min = 48.dp).pressClick { showGroups = true },
                                verticalAlignment = Alignment.CenterVertically) {
                                WallCaption(state.group.ifBlank { "栏目" }, Modifier.weight(1f, fill = false), role = WallRole.Title, color = colors.text,
                                    style = IdjType.action, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Icon(Icons.Rounded.ExpandMore, "切换栏目", Modifier.size(18.dp).wallInk(WallRole.Detail), tint = colors.secondary)
                            }
                        }
                        NovelStrip(choices, state.category, { it.title }, Modifier.weight(1f)) { state.select(state.group, it) }
                        if (controls.isNotEmpty()) PlainIconButton(Icons.Rounded.Tune, "筛选", Modifier.wallInk(), onClick = { showFilters = true })
                    }
                }
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = edge).padding(top = 6.dp), contentAlignment = Alignment.Center) {
                when {
                    !ready || state.loading && state.hits.isEmpty() -> GlassLoadingBar()
                    source == null -> NovelNotice("还没有可用书源", "管理书源", onManage)
                    state.hits.isNotEmpty() -> DiscoveryWall(state) { onOpen(source.id, it) }
                    state.error != null -> NovelNotice(state.error.orEmpty(), "重试", { state.reload() })
                    state.category == null -> NovelNotice(if (source.searchable) "此书源仅支持搜索" else "此书源没有发现栏目",
                        if (source.searchable) "搜书" else "管理书源", if (source.searchable) onSearch else onManage)
                    else -> NovelNotice("暂无书籍")
                }
            }
        }) { children, limits ->
            val heading = children.first().measure(limits)
            val height = maxOf(viewport - heading.height, 206.dp.roundToPx())
            val body = children.last().measure(Constraints.fixed(limits.maxWidth, height))
            layout(limits.maxWidth, heading.height + height) {
                heading.placeRelative(0, 0)
                body.placeRelative(0, heading.height)
            }
        }
    }
    if (showGroups) GlassBottomSheet({ showGroups = false }, title = "选择栏目") {
        LazyColumn { items(groups) { group ->
            SelectRow(group.ifBlank { "默认" }, group == state.group) { showGroups = false; state.select(group) }
        } }
    }
    if (showFilters) GlassBottomSheet({ showFilters = false }, title = "筛选", doneText = "完成") {
        NovelExploreControls(controls, !state.loading, state::reload)
        if (state.loading) GlassLoadingBar()
        state.error?.let { Text(it, color = colors.danger, style = IdjType.meta) }
    }
}

@Composable
internal fun NovelNotice(message: String, label: String? = null, action: () -> Unit = {}) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        WallCaption(message, color = IdjThemeColors.secondary, style = IdjType.body)
        if (label != null) GlassButton(label, shape = androidx.compose.foundation.shape.CircleShape, onClick = action)
    }
}

@Composable
private fun DiscoveryWall(state: DiscoveryState, onOpen: (NovelHit) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val colors = IdjThemeColors
        val books = state.hits
        val title = with(LocalDensity.current) { 20.sp.toDp() } + 10.dp
        val compact = maxHeight < title * 2 + 210.dp
        val compactPager = maxWidth < 224.dp * LocalDensity.current.fontScale
        val columns = if (compact) 2 else if (maxWidth >= 445.dp) 4 else 3
        val width = (maxWidth - 16.dp * (columns - 1)) / columns
        fun rows(room: Dp) = if (compact) 3 else ((room + 20.dp) / (minOf(126.dp, width * 1.38f) + title + 20.dp))
            .toInt().coerceAtLeast(if (room >= title * 2 + 156.dp) 2 else 1)
        val pager = state.more || books.size > rows(maxHeight) * columns
        val room = maxHeight - if (pager) 48.dp else 0.dp
        val count = rows(room)
        val capacity = columns * count
        val pages = (books.size + capacity - 1) / capacity
        val index = (state.anchor / capacity).coerceAtMost(pages - 1)
        val start = index * capacity
        val line = (room + 20.dp) / count - 20.dp
        val spread = columns == 3 && line >= 138.dp
        val bonus = if (spread && count > 1) minOf(33.dp, (line - title) * .22f) else 0.dp
        val main = minOf(252.dp, line + bonus)
        val leadWidth = minOf(maxWidth * .38f, (main - title - 12.dp) * .7f)
        val rest = line - bonus / (count - 1).coerceAtLeast(1)
        val authors = rest >= title * 2 + width * 1.41f
        val art = minOf(width, (rest - title * (if (authors) 2 else 1)) * .7f).coerceAtLeast(44.dp)
        var jump by remember { mutableStateOf(false) }
        fun turn(target: Int) {
            if (state.loading) return
            if (target in 0 until pages) state.anchor = target * capacity
            else if (target == pages && state.more) state.append(target * capacity)
        }
        LaunchedEffect(start, capacity, books.size) {
            if (state.more && books.size < start + capacity && state.error == null) state.append(start)
        }
        Column(Modifier.fillMaxSize().cycleOnSwipe(1, 3, 40.dp) { turn(index + it - 1) }) {
            val batch = remember(books, start, capacity) { books.subList(start, minOf(start + capacity, books.size)) }
            Crossfade(batch, Modifier.weight(1f).fillMaxWidth(), tween(if (LocalReduceMotion.current) 0 else 270), label = "书目翻页") { shown ->
                val featured = spread && shown.size >= 3
                val gap = if (compact) 4.dp else 20.dp
                Column(Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceEvenly) {
                    if (featured) {
                        Row(Modifier.fillMaxWidth().height(main), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            WallBook(shown.first(), Modifier.fillMaxWidth(.41f), leadWidth,
                                featured = true, onOpen = onOpen)
                            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                shown.subList(1, 3).forEach { book ->
                                    WallSide(book, Modifier.weight(1f), minOf(76.dp, (main - 20.dp) * .35f), true, main >= title * 2 + 64.dp, onOpen)
                                }
                            }
                        }
                    }
                    val chunks = shown.drop(if (featured) 3 else 0).chunked(columns)
                    chunks.forEachIndexed { row, entries ->
                        if (featured || row > 0) Spacer(Modifier.height(gap))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.Bottom) {
                            entries.forEachIndexed { col, book ->
                                if (compact) {
                                    val height = ((room - gap * 2) / 3).coerceAtLeast(48.dp)
                                    WallSide(book, Modifier.width(width).height(height), minOf(60.dp, (height - 4.dp) * .7f, width * .38f),
                                        height >= title * 2 - 10.dp, false, onOpen)
                                } else {
                                    val focus = !featured && row == 0 && col == 0 && shown.size > 2
                                    WallBook(book, Modifier.width(width), if (featured || focus || shown.size <= 2) art else art * .9f,
                                        author = authors, focus = focus, onOpen = onOpen)
                                }
                            }
                        }
                    }
                }
            }
            if (pager) Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                val previous = index > 0 && !state.loading
                val next = !state.loading && (index < pages - 1 || state.more)
                val retry = state.error != null && index == pages - 1
                if (compactPager) PlainIconButton(Icons.Rounded.ChevronLeft, "上一页", tint = colors.secondary, enabled = previous) { turn(index - 1) }
                else GlassTextButton("上一页", color = colors.secondary, enabled = previous, fontSize = 14.sp) { turn(index - 1) }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (state.loading) GlassLoadingBar()
                    else GlassTextButton("${index + 1} / $pages${if (state.more) "+" else ""}", color = colors.text,
                        fontSize = 13.sp, enabled = pages > 1) { jump = true }
                }
                if (compactPager && !retry) PlainIconButton(Icons.Rounded.ChevronRight, "下一页", tint = colors.secondary, enabled = next) { turn(index + 1) }
                else GlassTextButton(if (retry) "重试" else "下一页", color = colors.secondary, enabled = next, fontSize = 14.sp) { turn(index + 1) }
            }
        }
        if (jump) GlassBottomSheet({ jump = false }, title = "跳至页面") {
            LazyColumn { items(pages) { number -> SelectRow("第 ${number + 1} 页", number == index) { jump = false; turn(number) } } }
        }
    }
}

@Composable
private fun WallBook(book: NovelHit, modifier: Modifier, width: Dp, featured: Boolean = false, author: Boolean = false,
                     focus: Boolean = false, onOpen: (NovelHit) -> Unit) {
    Column(modifier.pressClick { onOpen(book) }, horizontalAlignment = Alignment.CenterHorizontally) {
        NovelCover(book, width, featured || focus, if (featured) -2f else 0f)
        WallCaption(book.name, Modifier.padding(top = 10.dp), style = if (featured) IdjType.navigationTitle else IdjType.workTitle,
            color = IdjThemeColors.text, role = WallRole.Title, fontWeight = if (featured) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (author && book.author.isNotBlank()) WallCaption(book.author, Modifier.padding(top = 4.dp), style = IdjType.meta,
            color = IdjThemeColors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun WallSide(book: NovelHit, modifier: Modifier, width: Dp, author: Boolean, kind: Boolean, onOpen: (NovelHit) -> Unit) {
    val colors = IdjThemeColors
    Row(modifier.fillMaxWidth().pressClick { onOpen(book) }, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NovelCover(book, width)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            WallCaption(book.name, color = colors.text, role = WallRole.Title, style = IdjType.workTitle, fontSize = if (kind) 16.sp else 14.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (author && book.author.isNotBlank()) WallCaption(book.author, color = colors.secondary, style = IdjType.meta,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (kind && book.kind.isNotBlank()) WallCaption(book.kind, color = colors.tertiary, style = IdjType.meta,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
