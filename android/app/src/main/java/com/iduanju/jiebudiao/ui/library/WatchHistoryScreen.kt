package com.iduanju.jiebudiao.ui.library

import com.iduanju.jiebudiao.ui.theme.homeBackground
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.data.LibraryStore
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.ui.LocalBottomInset
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class HistoryEntry(
    val progress: WatchProgress,
    val source: HistorySource,
    val date: LocalDate?,
    val time: String,
) {
    val id get() = progress.seriesId
}

private val watchTime = DateTimeFormatter.ofPattern("HH:mm")
private val frameDate = DateTimeFormatter.ofPattern("MM/dd")

private fun IdjApp.historyEntries(): List<HistoryEntry> {
    val zone = ZoneId.systemDefault()
    val sources = LibrarySources(this)
    return library.continueWatching.map { progress ->
        val watched = progress.updatedAt.takeIf { it > LibraryStore.SYNTHETIC_CLOUD_TS_MAX }
            ?.let { Instant.ofEpochMilli(it).atZone(zone) }
        HistoryEntry(progress, sources[progress.seriesId], watched?.toLocalDate(), watched?.format(watchTime).orEmpty())
    }
}

internal class HistoryDay(
    val entries: List<HistoryEntry>,
    val start: Int,
    columns: Int,
    hero: HistoryEntry?,
    today: LocalDate,
) {
    val date = entries.first().date
    private val calendar = date?.let {
        (if (it.year == today.year) "" else "${it.year}年") + "${it.monthValue}月${it.dayOfMonth}日"
    }.orEmpty()
    val title = when (date) {
        null -> "更早"
        today -> "今天"
        today.minusDays(1) -> "昨天"
        else -> calendar
    }
    val note = calendar.takeUnless { it == title }.orEmpty()
    val frameLabel = if (title == calendar) date?.format(frameDate).orEmpty() else title
    val cover = entries.firstOrNull { it != hero && it.progress.cover.isNotBlank() } ?: entries.first()
    val rows = entries.filterNot { it == hero }.chunked(columns)
}

private fun historyDays(entries: List<HistoryEntry>, hero: HistoryEntry?, columns: Int): List<HistoryDay> {
    val groups = entries.groupBy { it.date }
    val today = LocalDate.now()
    var index = (if (hero != null) 1 else 0) + (if (groups.size > 1) 1 else 0)
    return groups.values.map { group ->
        val day = HistoryDay(group, index, columns, hero, today)
        if (day.rows.isNotEmpty()) index += 1 + day.rows.size
        day
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WatchHistoryScreen(
    onBack: () -> Unit,
    onHome: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onPlay: (WatchProgress) -> Unit,
) {
    val colors = IdjThemeColors
    val app = IdjApp.instance
    if (app.rememberLibrary() == null) return GlassLoadingBar()
    val records by remember { derivedStateOf { app.historyEntries() } }
    val haptics = rememberHaptics()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val bottom = LocalBottomInset.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var sourceKey by rememberSaveable { mutableStateOf<String?>(null) }
    var sourcesOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var confirmClear by remember { mutableStateOf<Boolean?>(null) }
    val matches = remember(records, query) {
        val word = query.trim()
        if (word.isEmpty()) records else records.filter { entry ->
            entry.progress.title.contains(word, true) || entry.source.name.contains(word, true) ||
                entry.progress.episodeTitle.contains(word, true) || entry.progress.episodeGroup.contains(word, true)
        }
    }
    val source = records.firstOrNull { it.source.key == sourceKey }?.source
    val visible = remember(matches, source) { if (source == null) matches else matches.filter { it.source.key == source.key } }
    val hero = visible.firstOrNull()?.takeUnless { editing || searching }
    val focus = LocalFocusManager.current

    fun back() {
        when {
            editing -> {
                if (!list.canScrollBackward) list.requestScrollToItem(0)
                editing = false
                selected = emptySet()
            }
            searching -> { searching = false; query = ""; list.requestScrollToItem(0) }
            sourceKey != null -> { sourceKey = null; list.requestScrollToItem(0) }
            else -> onBack()
        }
    }
    fun edit(entry: HistoryEntry?) {
        focus.clearFocus()
        editing = true
        selected = if (entry == null) emptySet() else setOf(entry.id)
    }
    fun toggle(entries: List<HistoryEntry>) {
        haptics.tick()
        val ids = entries.map { it.id }
        selected = if (selected.containsAll(ids)) selected - ids.toSet() else selected + ids
    }
    BackHandler(editing || searching || sourceKey != null) { back() }
    LaunchedEffect(visible) {
        if (source == null) sourceKey = null
        if (editing) {
            selected = selected.intersect(visible.map { it.id }.toSet())
            if (visible.isEmpty()) back()
        }
    }

    Box(Modifier.fillMaxSize().homeBackground(colors.bg).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 940.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                PlainIconButton(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回", iconSize = 19.dp, onClick = ::back)
                if (searching && !editing) {
                    val requester = remember { FocusRequester() }
                    GlassSearchField(query, { query = it; list.requestScrollToItem(0) }, Modifier.weight(1f),
                        placeholder = "搜片名、片源或频道", minHeight = 44.dp, fieldModifier = Modifier.focusRequester(requester),
                        onSearch = { focus.clearFocus() })
                    GlassTextButton("取消", onClick = ::back)
                    LaunchedEffect(Unit) { requester.requestFocus() }
                } else {
                    val heading = when {
                        !editing -> "观看历史"
                        selected.isEmpty() -> "选择记录"
                        else -> "已选 ${selected.size} 条"
                    }
                    Text(heading, Modifier.weight(1f), color = colors.text, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (records.isNotEmpty()) {
                        if (!editing) PlainIconButton(Icons.Rounded.Search, "搜索观看历史") {
                            searching = true
                            list.requestScrollToItem(0)
                        }
                        GlassTextButton(if (editing) "完成" else "管理") { if (editing) back() else edit(null) }
                    }
                }
            }
            if (visible.isEmpty()) {
                HistoryEmpty(records.isEmpty(), source?.name) {
                    if (records.isEmpty()) onHome() else {
                        query = ""
                        searching = false
                        sourceKey = null
                    }
                }
            } else BoxWithConstraints(Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val columns = if (maxWidth >= 600.dp * density.fontScale.coerceAtLeast(1f)) 2 else 1
                val narrow = maxWidth / columns < 356.dp
                val inset = when { columns > 1 -> 20.dp; narrow -> 12.dp; else -> 16.dp }
                val days = remember(visible, hero, columns) { historyDays(visible, hero, columns) }
                val firstDay = days.firstOrNull { it.rows.isNotEmpty() }
                val frameWidth = (maxWidth * .19f).coerceIn(62.dp, 94.dp)
                val rollHeight = (frameWidth * .65f).coerceAtLeast(44.dp) + 28.dp
                val offset = with(density) { rollHeight.roundToPx() }
                var target by remember(days) { mutableIntStateOf(-1) }
                fun jump(index: Int) {
                    target = index
                    scope.launch {
                        if (index == 0) list.scrollToItem(0) else list.scrollToItem(days[index].start, -offset)
                    }
                }
                val active by remember(days, offset) {
                    derivedStateOf {
                        val items = list.layoutInfo.visibleItemsInfo
                        when {
                            !list.canScrollForward && items.any { it.index == days.getOrNull(target)?.start } -> target
                            !list.canScrollBackward -> 0
                            !list.canScrollForward -> days.lastIndex
                            else -> {
                                val underStrip = items.lastOrNull { it.offset <= offset + 1 }?.index ?: 0
                                days.indexOfLast { it.start <= underStrip }.coerceAtLeast(0)
                            }
                        }
                    }
                }
                LazyColumn(Modifier.fillMaxSize(), state = list,
                    contentPadding = PaddingValues(bottom = bottom + if (editing) 80.dp else 12.dp)) {
                    if (hero != null) item("latest") {
                        HistorySpotlight(hero, days.first().title, inset, onOpenDetail, onPlay) { edit(hero) }
                    }
                    if (days.size > 1) stickyHeader(key = "roll") {
                        HistoryFilmstrip(days, active, frameWidth, rollHeight, inset, ::jump)
                    }
                    for (day in days) {
                        if (day.rows.isEmpty()) continue
                        item("date:${day.date}", "day") {
                            HistoryDateHeading(day, inset) {
                                if (editing) {
                                    val all = day.entries.all { it.id in selected }
                                    GlassTextButton(if (all) "取消当天" else "选中当天", fontSize = 13.sp) { toggle(day.entries) }
                                } else if (day === firstDay) {
                                    HistorySourceButton(source) { focus.clearFocus(); sourcesOpen = true }
                                }
                            }
                        }
                        items(day.rows, key = { "record:${it.first().id}" }, contentType = { "records" }) { row ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                                for (entry in row) {
                                    HistoryRecordRow(entry, narrow = narrow, paired = columns == 2,
                                        previous = row !== day.rows.first(), next = row !== day.rows.last(),
                                        editing = editing, checked = entry.id in selected, modifier = Modifier.weight(1f),
                                        onOpen = { if (editing) toggle(listOf(entry)) else onOpenDetail(entry.id) },
                                        onSelect = { edit(entry) }, onPlay = { onPlay(entry.progress) })
                                }
                                if (row.size < columns) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                    item("footer") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 16.dp),
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Text("${visible.size} 条记录", color = colors.secondary, fontSize = 13.sp)
                            if (firstDay == null) {
                                Spacer(Modifier.weight(1f))
                                HistorySourceButton(source) { sourcesOpen = true }
                            } else if (visible.size > 4) GlassTextButton("回到最近", fontSize = 13.sp) { jump(0) }
                        }
                    }
                }
            }
        }
        if (editing && visible.isNotEmpty()) {
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = bottom).widthIn(max = 520.dp).fillMaxWidth()
                .padding(horizontal = 12.dp).glassSurface(CircleShape, shadowRadius = 16.dp, veil = colors.textVeil)
                .padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassTextButton(if (selected.size == visible.size) "取消全选" else "全选", color = colors.text) { toggle(visible) }
                if (source == null && query.isBlank()) GlassTextButton("清空", color = colors.danger) { confirmClear = true }
                Spacer(Modifier.weight(1f))
                GlassButton(if (selected.isEmpty()) "删除所选" else "删除 (${selected.size})", tone = ButtonTone.Danger,
                    size = ButtonSize.Small, enabled = selected.isNotEmpty()) { confirmClear = false }
            }
        }
    }
    if (sourcesOpen) GlassBottomSheet({ sourcesOpen = false }, title = "筛选片源", doneText = "关闭") {
        val counts = remember(matches) { matches.groupingBy { it.source }.eachCount() }
        LazyColumn {
            items(listOf(null) + counts.keys) { choice ->
                SelectRow(choice?.name ?: "全部片源", choice == source, detail = "${counts[choice] ?: matches.size} 条") {
                    sourcesOpen = false
                    sourceKey = choice?.key
                    list.requestScrollToItem(0)
                }
            }
        }
    }
    confirmClear?.let { clear ->
        val count = if (clear) records.size else selected.size
        GlassConfirm(onDismissRequest = { confirmClear = null }, destructive = true, confirmEnabled = count > 0,
            title = if (clear) "清空全部观看记录？" else "删除所选的 $count 条记录？",
            message = "相应的观看进度会被删除，收藏不受影响。",
            confirmText = if (clear) "清空 $count 条" else "确认删除",
            onConfirm = {
                if (clear) app.library.clearHistory() else app.library.removeWatchRecords(selected)
                confirmClear = null
                back()
                haptics.confirm()
                GlassToast.show(if (clear) "已清空观看记录" else "已删除 $count 条记录")
            })
    }
}
