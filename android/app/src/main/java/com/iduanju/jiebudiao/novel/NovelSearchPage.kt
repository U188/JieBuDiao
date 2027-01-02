package com.iduanju.jiebudiao.novel

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.novel.NovelHit
import com.iduanju.jiebudiao.core.novel.NovelSource
import com.iduanju.jiebudiao.data.SearchHistoryStore
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.wallHeaderInk

@Composable
internal fun NovelSourceSwitch(sources: List<NovelSource>, selected: String, all: Boolean, onSelect: (String) -> Unit, onManage: () -> Unit) {
    val colors = IdjThemeColors
    var open by remember { mutableStateOf(false) }
    val index = sources.indexOfFirst { it.id == selected }
    val offset = if (all) 1 else 0
    val allLabel = "全部书源 · ${sources.size}"
    fun choose(id: String) {
        open = false
        if (id != selected) onSelect(id)
    }
    BoxWithConstraints(Modifier.widthIn(max = 210.dp)) {
        if (maxWidth < 78.dp) PlainIconButton(BooksIcon, "选择书源", tint = colors.text.wallHeaderInk(trailing = true), onClick = { open = true })
        else StackedSourceSwitch(sources.getOrNull(index)?.name ?: allLabel, "选择书源", index + offset, sources.size + offset,
            { choose(sources.getOrNull(it - offset)?.id.orEmpty()) }, { open = true }, modifier = Modifier.widthIn(min = 48.dp),
            expanded = open, compact = true, muted = true) {
            if (maxWidth >= 112.dp) Icon(BooksIcon, null, Modifier.size(20.dp), tint = colors.secondary.wallHeaderInk(WallRole.Detail, trailing = true))
        }
    }
    if (!open) return
    var filter by remember { mutableStateOf("") }
    val shown = remember(sources, filter) { sources.filter { it.name.contains(filter.trim(), ignoreCase = true) } }
    val list = rememberLazyListState((index + offset - 2).coerceAtLeast(0))
    GlassBottomSheet({ open = false }, title = "选择书源") {
        if (sources.size > 8) GlassSearchField(filter, { filter = it; list.requestScrollToItem(0) }, placeholder = "搜索书源")
        LazyColumn(Modifier.weight(1f, fill = false), state = list) {
            if (all && filter.isBlank()) item { SelectRow(allLabel, selected.isEmpty()) { choose("") } }
            items(shown, key = { it.id }) { source -> SelectRow(source.name, selected == source.id) { choose(source.id) } }
            if (shown.isEmpty()) item { Text("没有匹配的书源", Modifier.padding(vertical = 16.dp), color = colors.secondary) }
        }
        GlassTextButton("管理书源", Modifier.fillMaxWidth(), color = colors.secondary, icon = BooksIcon) { open = false; onManage() }
    }
}

@Composable
internal fun markedNovelText(text: String, term: String) = with(IdjThemeColors) {
    buildAnnotatedString {
        append(text)
        val start = text.indexOf(term, ignoreCase = true)
        if (start >= 0 && term.isNotBlank()) addStyle(SpanStyle(color = accent, background = selectionFill), start, start + term.length)
    }
}

@Composable
internal fun ColumnScope.NovelSearchPage(
    query: String, onQuery: (String) -> Unit, results: NovelSearchResults, history: SearchHistoryStore,
    list: LazyListState, sources: List<NovelSource>, selected: String, shelf: List<ShelfEntry>, discoveries: List<NovelHit>,
    onScope: (String) -> Unit, onSubmit: (String) -> Unit, onBack: () -> Unit, onSources: () -> Unit,
    onOpen: (String, NovelHit) -> Unit,
) {
    val colors = IdjThemeColors
    val term = query.trim()
    val submitted = results.total > 0
    val stopped = submitted && !results.running && results.finished < results.total
    var versions by remember { mutableStateOf<BookMatches?>(null) }
    NovelHeader("搜书", onBack) {
        if (sources.isNotEmpty()) Box(Modifier.fillMaxWidth(.55f).padding(end = 8.dp), contentAlignment = Alignment.CenterEnd) {
            NovelSourceSwitch(sources, selected, true, onScope, onSources)
        }
    }
    if (sources.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { NovelNotice("没有可搜索的书源", "管理书源", onSources) }
        return
    }
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassSearchField(query, onQuery, Modifier.weight(1f), placeholder = "书名或作者") { if (!results.running) onSubmit(term) }
        GlassTextButton(if (stopped || results.failures > 0) "重搜" else "搜索", enabled = term.isNotBlank() && !results.running) { onSubmit(term) }
    }
    if (submitted) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (stopped) "已停止 · ${results.groups.size} 本" else "${results.groups.size} 本", color = colors.text,
                style = IdjType.category, fontWeight = FontWeight.SemiBold)
            Text("书源 ${results.finished}/${results.total}" + if (results.failures > 0) " · ${results.failures} 个失败" else "",
                Modifier.weight(1f).padding(start = 12.dp), style = IdjType.meta, color = colors.tertiary)
            if (results.running) GlassTextButton("停止", color = colors.secondary, onClick = results::stop)
        }
        if (results.running) GlassProgressBar({ results.finished.toFloat() / results.total }, Modifier.padding(horizontal = 18.dp))
    }
    if (submitted && !results.running && !stopped && results.groups.isEmpty()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                results.failures > 0 -> NovelNotice("部分书源连接失败", "重试") { results.loadMore(retry = true) }
                selected.isNotEmpty() -> NovelNotice("没有找到相关书籍", "搜全部书源") { onScope("") }
                else -> NovelNotice("没有找到相关书籍")
            }
        }
        return
    }
    val recent = history.entries
    val books = remember(shelf) { shelf.map { it.book } }
    val suggestions = remember(term, submitted, recent, books, discoveries) {
        if (submitted || term.isBlank()) emptyList() else {
            val related = (books.asSequence() + discoveries.asSequence()).filter {
                it.name.contains(term, true) || it.author.contains(term, true)
            }.flatMap { if (it.author.contains(term, true)) sequenceOf(it.author, it.name) else sequenceOf(it.name) }
            (recent.asSequence().filter { it.contains(term, true) } + related).filter { it != term && it.isNotBlank() }.distinct().take(6).toList()
        }
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().imePadding(), state = list,
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 24.dp)) {
        if (term.isBlank()) {
            if (recent.isNotEmpty()) item("history") {
                SearchHistorySection(recent, "novel", onSubmit, history::remove, history::clear, chipColor = colors.surface)
            }
            item("picks") { SearchPicks(books, discoveries, recent, onSubmit) }
        } else if (!submitted) {
            items(suggestions) { suggestion ->
                Row(Modifier.fillMaxWidth().pressClick { onSubmit(suggestion) }.heightIn(min = 58.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(if (suggestion in recent) Icons.Rounded.History else BooksIcon, null, tint = colors.secondary)
                    Text(markedNovelText(suggestion, term), Modifier.weight(1f), style = IdjType.category, color = colors.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.ChevronRight, null, tint = colors.tertiary)
                }
            }
        } else {
            if (results.running && results.groups.isEmpty()) items(5) { RowSkeleton(Modifier.padding(vertical = 6.dp)) }
            itemsIndexed(results.groups, key = { _, match -> match.first.source.id + "|" + match.first.book.url }) { index, match ->
                if (index > 1) Hairline()
                SearchBook(match.first.book, term, index == 0, { onOpen(match.first.source.id, match.first.book) },
                    match, { versions = match })
            }
            novelSearchFooter(results)
        }
    }
    versions?.let { match ->
        GlassBottomSheet({ versions = null }, title = match.first.book.name) {
            LazyColumn { items(match.editions) { edition ->
                SelectRow(edition.source.name, false, note = edition.book.latest.takeIf { it.isNotBlank() }) {
                    versions = null
                    onOpen(edition.source.id, edition.book)
                }
            } }
        }
    }
}

internal fun LazyListScope.novelSearchFooter(results: NovelSearchResults) {
    if (results.running || (!results.hasMore && results.failures == 0)) return
    item {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            if (results.hasMore) GlassTextButton("加载更多") { results.loadMore() }
            if (results.failures > 0) GlassTextButton("重试失败书源") { results.loadMore(retry = true) }
        }
    }
}

@Composable
private fun SearchPicks(shelf: List<NovelHit>, discoveries: List<NovelHit>, history: List<String>, onSubmit: (String) -> Unit) {
    val colors = IdjThemeColors
    fun fresh(book: NovelHit) = history.none { book.name.contains(it, true) || book.author.contains(it, true) }
    val choices = remember(shelf, discoveries, history) {
        val saved = shelf.mapTo(HashSet()) { it.name to it.author }
        discoveries.filter { (it.name to it.author) !in saved && fresh(it) }.distinctBy { it.name to it.author }
    }
    var index by remember(choices) { mutableIntStateOf(0) }
    val pick = choices.getOrNull(index)
    val authors = remember(shelf, history, pick) {
        shelf.filter { it.author.isNotBlank() && it.author != pick?.author && fresh(it) }.distinctBy { it.author }
    }
    Column {
        if (pick != null) {
            Row(Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("发现选书", Modifier.weight(1f), style = IdjType.sectionTitle, color = colors.text)
                if (choices.size > 1) GlassTextButton("换一本", color = colors.secondary, icon = Icons.Rounded.SwapHoriz) { index = (index + 1) % choices.size }
            }
            Crossfade(pick, Modifier.cycleOnSwipe(index, choices.size, 32.dp) { index = it }, tween(if (LocalReduceMotion.current) 0 else 280), label = "发现选书") {
                SearchBook(it, "", true, { onSubmit(it.name) })
            }
        }
        if (authors.isNotEmpty()) {
            Text("书架作者", Modifier.padding(top = 24.dp, bottom = 12.dp), style = IdjType.sectionTitle, color = colors.text)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(authors, key = { it.author }) { book ->
                    Row(Modifier.width(158.dp).pressClick { onSubmit(book.author) }.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        NovelCover(book, 46.dp, tilt = -4f)
                        Column(Modifier.weight(1f)) {
                            Text(book.author, color = colors.text, style = IdjType.category, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(book.name, Modifier.padding(top = 5.dp), color = colors.secondary, style = IdjType.meta,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchBook(book: NovelHit, term: String, lead: Boolean, onOpen: () -> Unit, match: BookMatches? = null, onVersions: () -> Unit = {}) {
    val colors = IdjThemeColors
    Column(if (lead) Modifier.padding(bottom = 12.dp).novelPaper(20.dp).padding(horizontal = 16.dp) else Modifier) {
        Row(Modifier.fillMaxWidth().pressClick { onOpen() }.padding(top = 16.dp, bottom = if (match == null) 16.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            NovelCover(book, if (lead) 90.dp else 66.dp, lead, if (match == null) -4f else 0f)
            Column(Modifier.weight(1f)) {
                Text(markedNovelText(book.name, term), color = colors.text, style = if (lead) IdjType.sectionTitle else IdjType.category,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = listOf(book.author, book.kind).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) Text(markedNovelText(meta, term), Modifier.padding(top = 5.dp), color = colors.secondary,
                    style = IdjType.meta, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (book.intro.isNotBlank()) Text(book.intro, Modifier.padding(top = 9.dp), color = colors.secondary, style = IdjType.body,
                    fontSize = 14.sp, maxLines = if (lead) 3 else 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (match != null) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            val multiple = match.editions.size > 1
            Row(Modifier.weight(1f).heightIn(min = 48.dp).then(if (multiple) Modifier.pressClick(onClick = onVersions) else Modifier),
                verticalAlignment = Alignment.CenterVertically) {
                Text(match.first.source.name, Modifier.weight(1f, fill = false), style = IdjType.meta, color = colors.secondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (multiple) {
                    Text(" · ${match.editions.size} 源", style = IdjType.meta, color = colors.secondary)
                    Icon(Icons.Rounded.ExpandMore, "选择版本", Modifier.size(16.dp), tint = colors.secondary)
                }
            }
            if (book.latest.isNotBlank()) Text(book.latest, Modifier.weight(.7f), color = colors.tertiary, style = IdjType.meta,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
