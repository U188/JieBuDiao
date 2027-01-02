package com.iduanju.jiebudiao.novel

import com.iduanju.jiebudiao.ui.theme.homeBackground
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.novel.*
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

internal data class AuthorReturn(val book: NovelHit, val source: String, val searching: Boolean, val query: String, val scope: String)

@Composable
internal fun NovelEditionDialog(
    book: NovelHit, sourceId: String, sources: List<NovelSource>, groups: List<BookMatches>, busy: Boolean,
    onDismiss: () -> Unit, onSwitch: suspend (NovelSource, NovelHit) -> Unit,
) {
    val colors = IdjThemeColors
    val scope = rememberCoroutineScope()
    val candidates = remember(sources, sourceId) { sources.filter { it.id != sourceId } }
    val search = remember(book) { NovelSearchResults(book) }
    LaunchedEffect(search, candidates) { search.submit(scope, candidates, book.name) }
    val known = remember(groups, candidates, book) {
        val enabled = candidates.associateBy { it.id }
        groups.firstOrNull { group -> group.editions.any { it.source.id == sourceId && it.book.url == book.url } }
            ?.editions.orEmpty().mapNotNull { edition ->
                enabled[edition.source.id]?.takeIf { edition.book.sameWorkAs(book) }?.let { SearchEdition(it, edition.book) }
            }
    }
    val editions = remember(known, search.groups) {
        (known + search.groups.flatMap { it.editions }).distinctBy { it.source.id to it.book.url }
    }
    var switching by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    fun dismiss() {
        scope.cancel()
        onDismiss()
    }
    GlassDialog(::dismiss, title = "切换书籍来源") {
        Text("切换书籍来源", color = colors.text, style = IdjType.navigationTitle)
        if (search.running || switching || busy) GlassLoadingBar(Modifier.padding(top = 12.dp))
        failure?.let { Text(it, Modifier.padding(top = 12.dp), color = colors.danger, style = IdjType.action,
            maxLines = 3, overflow = TextOverflow.Ellipsis) }
        LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().padding(top = 10.dp)) {
            if (search.running) item { Text("正在搜索同名书籍…", color = colors.secondary, style = IdjType.meta) }
            items(editions, key = { it.source.id + "\n" + it.book.url }) { edition ->
                SelectRow(edition.source.name, selected = false, enabled = !switching && !busy) {
                    if (switching || busy) return@SelectRow
                    switching = true
                    failure = null
                    scope.launch {
                        try { onSwitch(edition.source, edition.book) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (exception: Exception) { failure = "${edition.source.name}：${exception.message ?: "换源失败"}" }
                        finally { switching = false }
                    }
                }
            }
            if (!switching && !busy) novelSearchFooter(search)
            if (!search.running && !search.hasMore && editions.isEmpty()) item {
                val message = if (search.failures > 0) "${search.failures} 个书源连接失败，未找到可切换版本" else "未找到同名同作者书籍，可启用更多书源后重试"
                Text(message, color = colors.secondary, style = IdjType.action, modifier = Modifier.padding(vertical = 8.dp))
            }
        }
        GlassButton("关闭", Modifier.padding(top = 16.dp).fillMaxWidth(), ButtonTone.Glass, shape = RoundedCornerShape(14.dp), onClick = ::dismiss)
    }
}

@Composable
internal fun NovelBookDetail(
    book: NovelHit, info: NovelBookDetails?, source: NovelSource?, chapters: List<NovelChapter>,
    loading: Boolean, error: String?, onShelf: Boolean, current: Int, mediaType: Int,
    onBack: () -> Unit, onSwitch: () -> Unit, onAdd: () -> Unit, onDownload: () -> Unit,
    onRead: (Int, NovelMatch?) -> Unit, onRetry: () -> Unit, onAuthor: (String) -> Unit,
    onSearch: suspend (String) -> List<NovelCache.SearchHit>, cached: suspend () -> Set<Int>,
) {
    val colors = IdjThemeColors
    val sourceName = source?.name.orEmpty()
    val title = info?.name.orEmpty().ifBlank { book.name }
    val author = info?.author.orEmpty().ifBlank { book.author }
    val kind = info?.kind.orEmpty().ifBlank { book.kind }
    val latest = info?.latest.orEmpty().ifBlank { book.latest }.ifBlank { chapters.lastOrNull()?.title.orEmpty() }
    val intro = info?.intro.orEmpty().ifBlank { book.intro }.trim()
    val cover = info?.cover.orEmpty().ifBlank { book.cover }
    val display = book.copy(name = title, author = author, cover = cover)
    val media = mediaType == 1 || mediaType == 4
    val verb = when (mediaType) { 1 -> "收听"; 4 -> "观看"; else -> "阅读" }
    val resume = current in chapters.indices
    val enabled = source != null && chapters.isNotEmpty() && (!loading || onShelf)
    var catalog by remember(book.url, source?.id) { mutableStateOf(false) }
    var expanded by remember(intro) { mutableStateOf(false) }
    var overflow by remember(intro) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().homeBackground(colors.bg).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        NovelHeader("书籍详情", onBack) {
            if (!media && enabled) PlainIconButton(Icons.Rounded.Download, "缓存与下载", onClick = onDownload)
        }
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp).padding(bottom = 24.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact = maxWidth < 280.dp * LocalDensity.current.fontScale
                val width = minOf(174.dp, maxWidth * if (compact) .36f else .41f)
                val tone = bookCoverBaseColor(title).first
                Box(Modifier.width(width * 1.6f).aspectRatio(.85f).offset(x = -width * .3f)
                    .background(Brush.radialGradient(listOf(tone.copy(alpha = .22f), Color.Transparent))))
                Row(Modifier.padding(top = 22.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 24.dp)) {
                    NovelCover(display, width, featured = true, tilt = -2f)
                    Column(Modifier.weight(1f)) {
                        Text(title, color = colors.text, style = if (compact) IdjType.navigationTitle else IdjType.masthead)
                        if (author.isNotBlank()) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).pressClick { onAuthor(author) },
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(author, Modifier.weight(1f, fill = false), color = colors.secondary, style = IdjType.category,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Rounded.ChevronRight, "搜作者", Modifier.size(16.dp), tint = colors.tertiary)
                        }
                        val facts = listOf(kind, if (media) verb else "", info?.wordCount.orEmpty().ifBlank { book.wordCount })
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        if (facts.isNotBlank()) Text(facts, color = colors.secondary, style = IdjType.meta, fontSize = 13.sp)
                        if (resume) {
                            Text((if (media) "播至" else "读至") + " · " + chapters[current].title, Modifier.padding(top = 20.dp, bottom = 8.dp),
                                color = colors.secondary, style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            GlassProgressBar({ (current + 1f) / chapters.size })
                        }
                    }
                }
            }
            if (intro.isNotBlank()) {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("简介", Modifier.weight(1f), style = IdjType.sectionTitle, color = colors.text)
                    if (expanded || overflow) GlassTextButton(if (expanded) "收起" else "展开", color = colors.secondary) { expanded = !expanded }
                }
                Text(intro, Modifier.animateContentSize(DS.panel()), style = IdjType.body, lineHeight = 25.sp, color = colors.secondary,
                    maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow })
            }
            Hairline(Modifier.padding(top = 24.dp))
            if (loading) GlassLoadingBar()
            if (error != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(error, Modifier.weight(1f), style = IdjType.action, color = colors.danger)
                GlassTextButton("重试", onClick = onRetry)
            }
            if (chapters.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().pressClick(enabled = enabled) { catalog = true }.padding(vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.FormatListBulleted, null, tint = colors.secondary)
                    Column(Modifier.weight(1f)) {
                        Text("目录", style = IdjType.category, fontWeight = FontWeight.SemiBold, color = colors.text)
                        Text("最新 · $latest", Modifier.padding(top = 5.dp), style = IdjType.meta, color = colors.secondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("共 ${chapters.size} 章", style = IdjType.meta, color = colors.secondary)
                    Icon(Icons.Rounded.ChevronRight, null, tint = colors.tertiary)
                }
                Hairline()
            }
            Row(Modifier.fillMaxWidth().pressClick(onClick = onSwitch).heightIn(min = 58.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(BooksIcon, null, tint = colors.secondary)
                Text(sourceName.ifBlank { "书源已失效" }, Modifier.weight(1f), color = colors.text, style = IdjType.category,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("换源", style = IdjType.action, color = colors.secondary)
                Icon(Icons.Rounded.ChevronRight, null, tint = colors.tertiary)
            }
        }
        if (chapters.isNotEmpty()) Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            .novelPaper(34.dp).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onShelf) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = colors.secondary)
                Text("已在书架", style = IdjType.action, color = colors.secondary)
            } else GlassTextButton("加入书架", Modifier.weight(1f), color = colors.text, enabled = enabled, fontSize = 14.sp, onClick = onAdd)
            val label = if (!resume) "开始$verb" else (if (media) verb else "续读") + " · 第 ${current + 1} 章"
            GlassButton(label, Modifier.weight(1.5f), shape = CircleShape, enabled = enabled) { onRead(current.coerceAtLeast(0), null) }
        }
    }
    if (catalog) NovelCatalog(title, chapters, current, media, source, cached, onSearch, { catalog = false }) { index, match ->
        catalog = false
        onRead(index, match)
    }
}
