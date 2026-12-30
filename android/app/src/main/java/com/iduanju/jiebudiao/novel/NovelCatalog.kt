package com.iduanju.jiebudiao.novel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.core.novel.NovelCache
import com.iduanju.jiebudiao.core.novel.NovelChapter
import com.iduanju.jiebudiao.core.novel.NovelSource
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal data class NovelMatch(val chapter: Int, val offset: Int, val term: String)

@Composable
internal fun NovelCatalog(
    title: String, chapters: List<NovelChapter>, current: Int, media: Boolean, source: NovelSource?,
    cached: suspend () -> Set<Int>, onSearch: suspend (String) -> List<NovelCache.SearchHit>,
    onBack: () -> Unit, onRead: (Int, NovelMatch?) -> Unit,
) = NovelWindow(onBack) {
    val colors = IdjThemeColors
    val local = source == null
    var paidIndex by remember { mutableStateOf<Int?>(null) }
    var login by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val size = 50
    val last = chapters.lastIndex.coerceAtLeast(0) / size
    val target = current.coerceIn(0, chapters.lastIndex.coerceAtLeast(0))
    var block by remember { mutableIntStateOf(target / size) }
    var reverse by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val term = query.trim()
    val state = rememberLazyListState((target % size - 2).coerceAtLeast(0))
    var offline by remember { mutableStateOf(emptySet<Int>()) }
    var matches by remember(term) { mutableStateOf(emptyMap<Int, NovelCache.SearchHit>()) }
    var pending by remember(term) { mutableStateOf(term.isNotEmpty() && !media) }
    var failure by remember(term) { mutableStateOf<String?>(null) }
    LaunchedEffect(chapters) { if (!local && !media) offline = cached() }
    LaunchedEffect(term, chapters) {
        if (term.isBlank() || media) return@LaunchedEffect
        delay(300)
        try {
            matches = onSearch(term).distinctBy { it.chapter }.associateBy { it.chapter }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (exception: Exception) { failure = exception.message ?: "正文搜索失败" }
        finally { pending = false }
    }
    val numbers = remember(chapters, term, block, reverse, matches) {
        val list = if (term.isEmpty()) (block * size until minOf(chapters.size, (block + 1) * size)).toList()
            else chapters.indices.filter { it + 1 == term.toIntOrNull() || chapters[it].title.contains(term, true) || it in matches }
        if (reverse) list.asReversed() else list
    }
    NovelHeader("目录", onBack) {
        GlassTextButton(if (reverse) "倒序" else "正序", color = colors.secondary, icon = Icons.Rounded.Sort) {
            reverse = !reverse
            block = if (reverse) last else 0
            state.requestScrollToItem(0)
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = colors.text, style = IdjType.sectionTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("共 ${chapters.size} 章", Modifier.padding(start = 12.dp), style = IdjType.meta, color = colors.tertiary)
    }
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassSearchField(query, { query = it; state.requestScrollToItem(0) }, Modifier.weight(1f),
            placeholder = when { media -> "搜章节名或章号"; local -> "搜章节或正文"; else -> "搜章节或已缓存正文" },
            fieldModifier = Modifier.testTag("novel.toc.search")) { keyboard?.hide() }
        GlassTextButton("定位", color = colors.secondary) {
            keyboard?.hide()
            query = ""
            block = target / size
            val within = if (reverse) minOf(chapters.lastIndex, (block + 1) * size - 1) - target else target % size
            state.requestScrollToItem((within - 2).coerceAtLeast(0))
        }
    }
    if (term.isEmpty() && last > 0) {
        val ranges = remember(last, reverse) { (0..last).toList().let { if (reverse) it.asReversed() else it } }
        NovelStrip(ranges, block, { "${it * size + 1}–${minOf(chapters.size, (it + 1) * size)}" },
            Modifier.padding(horizontal = 18.dp, vertical = 4.dp)) { block = it; state.requestScrollToItem(0) }
    }
    if (pending) GlassLoadingBar(Modifier.padding(horizontal = 18.dp))
    failure?.let { Text(it, Modifier.padding(18.dp), style = IdjType.meta, color = colors.danger) }
    if (numbers.isEmpty() && !pending) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { NovelNotice("没有找到相关章节") }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        items(numbers, key = { it }) { index ->
            val chapter = chapters[index]
            val selected = index == current
            val hit = matches[index]?.takeUnless { term.toIntOrNull() == index + 1 || chapter.title.contains(term, true) }
            val paid = (chapter.isVip || chapter.isPay) && index !in offline
            Row(Modifier.fillMaxWidth().then(if (selected) Modifier.novelPaper(14.dp) else Modifier)
                .pressClick {
                    if (paid) paidIndex = index else onRead(index, hit?.let { NovelMatch(index, it.offset, term) })
                }
                .heightIn(min = 54.dp).padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text((index + 1).toString().padStart(2, '0'), style = IdjType.meta,
                    color = if (selected) colors.accent else colors.tertiary)
                Column(Modifier.weight(1f)) {
                    Text(markedNovelText(chapter.title, term), style = IdjType.category, color = if (selected) colors.accent else colors.text,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (hit != null) Text(markedNovelText(hit.snippet, term), Modifier.padding(top = 4.dp), style = IdjType.meta,
                        color = colors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                when {
                    paid -> Icon(Icons.Rounded.Lock, "付费章节，需书源授权", Modifier.size(17.dp), tint = colors.secondary)
                    selected -> Icon(BooksIcon, "当前章节", Modifier.size(20.dp), tint = colors.accent)
                    index in offline -> Icon(Icons.Rounded.DownloadDone, "已缓存", Modifier.size(17.dp), tint = colors.tertiary)
                }
            }
        }
    }
    paidIndex?.let { index ->
        GlassConfirm({ paidIndex = null }, "此章需要阅读权限", "继续", { paidIndex = null; onRead(index, null) },
            message = "由书源核验当前账号的阅读权限。") {
            if (source?.hasLogin == true) GlassTextButton("书源登录", color = colors.secondary) { login = true }
        }
    }
    if (login && source != null) NovelSourceLoginSheet(source) { login = false }
}
