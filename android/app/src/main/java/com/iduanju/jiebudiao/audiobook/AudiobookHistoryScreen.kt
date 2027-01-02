package com.iduanju.jiebudiao.audiobook

import com.iduanju.jiebudiao.ui.theme.homeBackground
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.AudiobookProgress
import com.iduanju.jiebudiao.music.PlayerBottomSheet
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val historyClock = DateTimeFormatter.ofPattern("HH:mm")

internal class ListeningEntry(val record: AudiobookProgress, val source: String, zone: ZoneId) {
    val book = record.book
    val key = book.key
    val credit = book.narrator.ifBlank { book.author }
    val name = "《${book.title}》" + listOf(credit, source).filter { it.isNotBlank() }.joinToString(" · ")
    private val time = record.updatedAtMs.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(zone) }
    val day: LocalDate? = time?.toLocalDate()
    val clock = time?.format(historyClock).orEmpty()

    fun matches(term: String) = term.isEmpty() || book.title.contains(term, true) || credit.contains(term, true) ||
        source.contains(term, true) || record.chapterTitle.contains(term, true)
}

private fun dayLabel(day: LocalDate?, today: LocalDate) = when (day) {
    null -> "更早"
    today -> "今天"
    today.minusDays(1) -> "昨天"
    today.minusDays(2) -> "前天"
    else -> if (day.year == today.year) "${day.monthValue} 月 ${day.dayOfMonth} 日" else "${day.year}/${day.monthValue}/${day.dayOfMonth}"
}

@Composable
internal fun AudiobookHistoryScreen(onBack: () -> Unit) {
    val app = IdjApp.instance
    val store = app.audiobookStore
    val history = store.recents
    val colors = IdjThemeColors
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var source by rememberSaveable { mutableStateOf("") }
    var showSources by remember { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var confirmClear by remember { mutableStateOf<Boolean?>(null) }
    val editing = selection != null
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val names = rememberAudiobookSourceNames()
    val enabled = rememberAudiobookSourceIds()
    val entries = remember(history, names, zone) {
        history.map { ListeningEntry(it, names[it.book.pluginId] ?: it.book.pluginId, zone) }
    }
    val sources = remember(entries) { entries.associate { it.book.pluginId to it.source } }
    val visible = remember(entries, source, query) {
        val term = query.orEmpty().trim()
        entries.filter { (source.isEmpty() || it.book.pluginId == source) && it.matches(term) }
    }
    val days = remember(visible) { visible.groupBy { it.day } }
    val selected = remember(selection) { selection.orEmpty().toSet() }

    fun search(text: String?) {
        query = text
        list.requestScrollToItem(0)
    }
    fun back() {
        when {
            editing -> selection = null
            query != null -> search(null)
            else -> onBack()
        }
    }
    BackHandler(editing || query != null) { back() }
    LaunchedEffect(entries, source) {
        if (sources.size < 2 || source !in sources) source = ""
        if (sources.size < 2) showSources = false
        if (entries.isEmpty()) {
            query = null
        }
        if (editing) {
            val remaining = visible.map { it.key }.filter { it in selected }
            if (remaining.size != selected.size || visible.isEmpty()) confirmClear = null
            selection = remaining.takeIf { visible.isNotEmpty() }
        }
    }

    Box(Modifier.fillMaxSize().homeBackground(colors.bg).testTag("audiobookLibrary")
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .padding(bottom = rootBottomInset()),
        contentAlignment = Alignment.TopCenter) {
        BoxWithConstraints(Modifier.widthIn(max = 520.dp).fillMaxSize()) {
            val width = maxWidth
            val emptyHeight = maxHeight * .58f
            val edge = (width * .045f).coerceIn(16.dp, 20.dp)
            val compact = width <= 328.dp * LocalDensity.current.fontScale
            Column(Modifier.fillMaxSize().testTag("audiobookHistory")) {
                HistoryTopBar(edge, entries.isNotEmpty(), editing, query, ::search, ::back) {
                    selection = if (editing) null else emptyList()
                }
                val picker: @Composable () -> Unit = {
                    val tint = if (source.isEmpty()) colors.secondary else colors.accent
                    Row(Modifier.widthIn(max = (width - edge * 2) * .45f)
                        .clickable(role = Role.Button, onClickLabel = "按来源筛选") {
                            focus.clearFocus()
                            showSources = true
                        }.sizeIn(minWidth = 48.dp, minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(sources[source] ?: "全部来源", Modifier.weight(1f, fill = false), style = audiobookByline,
                            fontWeight = if (source.isEmpty()) FontWeight.Normal else FontWeight.SemiBold,
                            color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Rounded.ExpandMore, null, Modifier.size(17.dp), tint = tint)
                    }
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list,
                    contentPadding = PaddingValues(start = edge, end = edge, bottom = 20.dp)) {
                    if (visible.isEmpty()) {
                        val empty = entries.isEmpty()
                        if (!empty && sources.size > 1) item("source") { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) { picker() } }
                        item("empty") {
                            Column(Modifier.fillMaxWidth().heightIn(min = emptyHeight), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                                Icon(if (empty) Icons.AutoMirrored.Rounded.MenuBook else Icons.Rounded.Search, null,
                                    Modifier.size(68.dp).background(colors.selectionFill, RoundedCornerShape(22.dp)).padding(17.dp), tint = colors.accent)
                                Text(if (empty) "暂无收听记录" else "没有匹配的收听记录", style = IdjType.navigationTitle, color = colors.text)
                                if (empty) PillButton("返回听书首页", onClick = onBack)
                                else PillButton("清除筛选") { source = ""; search(null) }
                            }
                        }
                    }
                    days.forEach { (day, group) ->
                        val first = group.first() == visible.first()
                        item("day:$day", contentType = "day") {
                            Row(Modifier.fillMaxWidth().padding(top = if (first) 0.dp else 16.dp, bottom = 4.dp).heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 10.dp)) {
                                Text(dayLabel(day, today), Modifier.semantics { heading() }, color = colors.text,
                                    style = audiobookHeading)
                                Hairline(Modifier.weight(1f))
                                if (first && !editing && sources.size > 1) picker()
                            }
                        }
                        itemsIndexed(group, key = { _, entry -> entry.key }, contentType = { _, _ -> "record" }) { index, entry ->
                            AudiobookHistoryRow(entry, width, compact, first = index == 0, last = index == group.lastIndex,
                                firstDay = first, available = entry.book.pluginId in enabled,
                                checked = if (editing) entry.key in selected else null,
                                onSelect = { selection = (if (it) selected + entry.key else selected - entry.key).toList() })
                        }
                    }
                }
                if (editing) HistoryActions(
                    compact, selected.size, visible.size, canClear = source.isEmpty(),
                    selectAll = { selection = if (it) visible.map { entry -> entry.key } else emptyList() },
                    confirm = { confirmClear = it },
                )
            }
        }
    }

    if (showSources) LibrarySourceSheet(sources, enabled, source, { showSources = false }) {
        source = it
        list.requestScrollToItem(0)
    }
    confirmClear?.let { clear ->
        val action = if (clear) "清空" else "删除"
        val target = when {
            clear -> "所有来源的 ${entries.size} 条收听记录"
            selected.size == 1 -> (visible.find { it.key in selected } ?: return@let).name + " 的收听记录"
            else -> "选中的 ${selected.size} 条收听记录"
        }
        PlayerBottomSheet(if (clear) "清空收听历史" else "删除收听记录", { confirmClear = null }) {
            Text("确定$action$target？收藏和已听章节会保留，删除会随备份同步。", style = IdjType.body, color = colors.secondary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                GlassButton("取消", Modifier.weight(1f), ButtonTone.Tinted, ButtonSize.Large) { confirmClear = null }
                GlassButton("确认$action", Modifier.weight(1f), ButtonTone.Danger, ButtonSize.Large) {
                    if (clear) store.clearHistory() else store.removeHistory(selected)
                    confirmClear = null
                    selection = null
                    GlassToast.show(if (clear) "收听历史已清空" else "收听记录已删除")
                }
            }
        }
    }
}

@Composable
internal fun LibrarySourceSheet(
    sources: Map<String, String>, enabled: Set<String>, source: String, dismiss: () -> Unit, select: (String) -> Unit,
) {
    PlayerBottomSheet("按来源筛选", dismiss, scroll = false) {
        LazyColumn {
            items(listOf("") + sources.keys, key = { it }) { id ->
                val suffix = if (id.isNotEmpty() && id !in enabled) " · 失效" else ""
                SelectRow((sources[id] ?: "全部来源") + suffix, source == id, Modifier.heightIn(min = 48.dp)) {
                    select(id)
                    dismiss()
                }
            }
        }
    }
}

@Composable
private fun HistoryTopBar(
    edge: Dp, hasRecords: Boolean, editing: Boolean, query: String?,
    search: (String) -> Unit, back: () -> Unit, toggleEditing: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
        .padding(start = if (query == null) edge - 12.dp else edge, end = edge - 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (query != null) {
            val requester = remember { FocusRequester() }
            val focus = LocalFocusManager.current
            GlassSearchField(query, search, Modifier.weight(1f), placeholder = "书名、主播或章节",
                fieldModifier = Modifier.focusRequester(requester), onSearch = { focus.clearFocus() })
            GlassTextButton("取消", onClick = back)
            LaunchedEffect(Unit) { requester.requestFocus() }
        } else {
            PlainIconButton(Icons.AutoMirrored.Filled.ArrowBack, "返回", Modifier.size(48.dp), onClick = back)
            Text("收听历史", Modifier.weight(1f).semantics { heading() }, color = IdjThemeColors.text,
                style = IdjType.navigationTitle)
            if (hasRecords) {
                if (!editing) PlainIconButton(Icons.Rounded.Search, "搜索收听历史", Modifier.size(48.dp)) { search("") }
                GlassTextButton(if (editing) "完成" else "管理", fontWeight = FontWeight.SemiBold, onClick = toggleEditing)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HistoryActions(
    compact: Boolean, count: Int, total: Int, canClear: Boolean, selectAll: (Boolean) -> Unit, confirm: (Boolean) -> Unit,
) {
    val colors = IdjThemeColors
    val size = if (compact) 13.sp else 15.sp
    Hairline()
    FlowRow(Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = 4.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        GlassTextButton(if (count == total) "取消全选" else "全选", fontSize = size) { selectAll(count != total) }
        if (canClear) GlassTextButton("清空历史", color = colors.danger, fontSize = size) { confirm(true) }
        GlassTextButton(if (count == 0) "删除" else "删除 ($count)", color = colors.danger,
            fontSize = size, enabled = count > 0) { confirm(false) }
    }
}
