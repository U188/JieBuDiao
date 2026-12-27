package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.SportsLine
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsSide
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val filters = mapOf(
    SPORTS_FILTER_ALL to "全部", SPORTS_FILTER_LIVE to "直播中",
    SPORTS_FILTER_UPCOMING to "未开始", SPORTS_FILTER_FINISHED to "已结束",
)
private val dayFormat = DateTimeFormatter.ofPattern("MM/dd")

@Composable
internal fun SportsMenu(selected: String, options: Map<String, String>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        SportsAction("${options[selected]} ▾") { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = IdjThemeColors.elevated) {
            options.forEach { (value, label) ->
                DropdownMenuItem(text = { Text(label, color = if (value == selected) Gold else Ivory, style = IdjType.action) }, onClick = {
                    open = false
                    if (value != selected) onSelect(value)
                })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SportsScheduleControls(selectedDate: String, statusFilter: String, onDate: (String) -> Unit, onFilter: (String) -> Unit) {
    val selected = LocalDate.parse(selectedDate)
    val today = LocalDate.now()
    val years = DatePickerDefaults.YearRange
    val firstDay = LocalDate.of(years.first, 1, 1)
    val dayCount = (LocalDate.of(years.last + 1, 1, 1).toEpochDay() - firstDay.toEpochDay()).toInt()
    val firstVisible = (selected.toEpochDay() - firstDay.toEpochDay()).toInt().coerceIn(0, dayCount - 1)
    val strip = key(selectedDate) { rememberLazyListState(initialFirstVisibleItemIndex = firstVisible) }
    fun selectDay(date: String) {
        if (date == selectedDate) strip.requestScrollToItem(firstVisible) else onDate(date)
    }
    var calendarOpen by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), state = strip) {
            items(dayCount) { index ->
                val date = firstDay.plusDays(index.toLong())
                val active = date == selected
                val color = if (active) Ivory else Sand
                Column(Modifier.widthIn(min = 54.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (active) IdjThemeColors.selectionFill else Ink).selectable(active, role = Role.Tab) { selectDay(date.toString()) }
                    .padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    val weekday = "一二三四五六日"[date.dayOfWeek.value - 1]
                    Text(if (date == today) "今天" else "周$weekday", color = color, style = IdjType.meta)
                    Text(dayFormat.format(date), color = color, style = DataStyle)
                }
            }
        }
        if (selected != today || strip.firstVisibleItemIndex != firstVisible) SportsAction("今天") { selectDay(today.toString()) }
        IconButton(onClick = { calendarOpen = true }) {
            Icon(Icons.Filled.DateRange, contentDescription = "选择日期，当前 $selectedDate", tint = Gold)
        }
        SportsMenu(statusFilter, filters, onFilter)
    }
    HorizontalDivider(color = Rule, thickness = .5.dp)
    if (calendarOpen) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = selected.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(onDismissRequest = { calendarOpen = false }, confirmButton = {
            TextButton(enabled = picker.selectedDateMillis != null, onClick = {
                picker.selectedDateMillis?.let { selectDay(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) }
                calendarOpen = false
            }) { Text("确定", style = IdjType.action) }
        }, dismissButton = { SportsAction("取消") { calendarOpen = false } }) { DatePicker(state = picker) }
    }
}

internal fun sportsSchedule(matches: List<SportsMatch>, date: String, filter: String): List<SportsMatch> =
    filterSportsMatches(matches.map { it.forDisplay() }, date, filter).distinctBy { it.id }.sortedWith(sportsMatchOrder)

internal fun List<SportsMatch>.onlyUndatedOnOtherDay(date: String): Boolean =
    isNotEmpty() && date != sportsTodayDate() && none { it.kickoffMs > 0 }

internal fun SportsMatch.playbackLines(): List<SportsLine> = lines.filter {
    it.id.isNotBlank() && it.name.isNotBlank() && (it.kind == "live" || it.kind == "replay")
}.distinctBy { it.id }

internal val SportsLine.playLabel: String get() = if (kind == "live") "看直播" else "看回放"

internal fun SportsSide.displayScore(): String? = listOfNotNull(scoreText, score).firstOrNull { value ->
    value.any(Char::isDigit) && !value.trimStart().startsWith('{') && !value.trimStart().startsWith('[')
}

@Composable
fun SportsScheduleScreen(leagueIds: Map<String, String>, onBack: () -> Unit, onOpenMatch: (String, String, String?) -> Unit,
    onPlayLine: (String, String, String) -> Unit) {
    val app = IdjApp.instance
    val context = LocalContext.current.applicationContext
    val enabled = app.plugins.plugins.filter { it.id in leagueIds && it.type == "sports" && it.enabled && (!it.adult || app.cms.adultUnlocked) }
        .associate { it.id to (it.version to it.entryHash) }
    val vm: SportsViewModel = viewModel(key = "schedule:$enabled:$leagueIds") { SportsViewModel(app.plugins, context, enabled.keys, leagueIds) }
    val state by vm.home.collectAsState()
    LifecycleResumeEffect(vm) {
        vm.openHome()
        vm.setHomeVisible(true)
        onPauseOrDispose { vm.setHomeVisible(false) }
    }
    SportsPage("全部赛程", onBack, vm::reloadHome) {
        if (enabled.isEmpty()) SportsNotice("赛事来源不可用")
        else ScheduleBody(state.sources, state.selectedDate, state.statusFilter, state.loading || state.sources.isEmpty(),
            vm::setHomeDate, vm::setHomeFilter, vm::reloadHome, onOpenMatch, onPlayLine)
    }
}

@Composable
internal fun ScheduleBody(sources: List<SportsHomeSource>, date: String, filter: String, loading: Boolean,
    onDate: (String) -> Unit, onFilter: (String) -> Unit, retry: () -> Unit,
    open: (String, String, String?) -> Unit, play: (String, String, String) -> Unit) {
    val now = rememberSportsTime()
    val games = remember(sources, date, now, ZoneId.systemDefault()) { leagueGames(sources, now).onDay(date) }
    val shown = games.filter { it.primary.match.matchesFilter(filter) }
    val context = LocalContext.current
    val followed = remember(context) { SportsFollowStore(context).followedKeys() }
    val list = rememberLazyListState()
    val playGame = rememberGamePlayback(play)
    val busy = loading || sources.any { it.matches.loading }
    val selectDate: (String) -> Unit = { list.requestScrollToItem(0); onDate(it) }
    val selectFilter: (String) -> Unit = { list.requestScrollToItem(0); onFilter(it) }
    SportsScheduleControls(date, filter, selectDate, selectFilter)
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold, trackColor = Rule)
    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
        sources.forEach { source ->
            item { SportsSectionNotice(source.pluginName, source.leagues, source.matches, onRetry = retry) }
        }
        if (!busy && shown.isEmpty()) item {
            val raw = sources.flatMap { it.matches.data.orEmpty() }
            when {
                games.isNotEmpty() -> SportsNotice("没有符合条件的比赛", action = "清除筛选") { selectFilter(SPORTS_FILTER_ALL) }
                sources.any { it.matches.error != null || it.leagues.error != null } -> Unit
                raw.onlyUndatedOnOtherDay(date) -> SportsNotice("来源未提供比赛日期", action = "回到今天") { selectDate(sportsTodayDate()) }
                else -> SportsNotice("$date 暂无赛程")
            }
        }
        items(shown, key = { it.focusKey }) { game ->
            val row = game.primary
            val source = if (game.members.size > 1) "${game.members.size} 个来源" else row.source.pluginName
            val subtitle = listOfNotNull(source, "已关注".takeIf { game.hasFollowedTeam(followed) }).joinToString(" · ")
            ScheduleRow(row.match, { open(row.source.pluginId, row.match.id, row.match.leagueId) }, subtitle,
                if (game.playableRows.isEmpty()) null else ({ playGame(game) }))
        }
    }
}

@Composable
internal fun ScheduleRow(match: SportsMatch, open: (() -> Unit)?, subtitle: String? = null, play: (() -> Unit)? = null) {
    val kickoff = match.nbaTime ?: "—"
    val link = if (open == null) Modifier else Modifier.clickable(onClickLabel = "查看详情", onClick = open)
    BoxWithConstraints(Modifier.fillMaxWidth().then(link).padding(horizontal = Gutter)) {
        val score = match.nbaScore
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val timeWidth = with(density) { measurer.measure("00:00", DataStyle).size.width.toDp() }
        val scoreWidth = with(density) { measurer.measure(score.orEmpty(), IdjType.matchScore).size.width.toDp() }
        val remaining = maxWidth - timeWidth - (if (play != null) 48.dp else 0.dp) - 56.dp - 76.dp * density.fontScale
        val stacked = scoreWidth > remaining
        val compact = stacked || remaining < 124.dp * density.fontScale
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(kickoff, Modifier.width(timeWidth), color = Sand, style = DataStyle, textAlign = TextAlign.Center)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (match.home.isBlank() || match.away.isBlank()) {
                        Text(match.title, color = Ivory, style = TeamNameStyle)
                    } else {
                        ScheduleTeam(match.homeSide, match.home)
                        ScheduleTeam(match.awaySide, match.away)
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (!stacked && score != null) Text(score, color = Ivory, style = IdjType.matchScore)
                    if (!compact) Box(Modifier.widthIn(max = remaining)) { MatchStatus(match) }
                }
                if (play != null) IconButton(onClick = play) {
                    Icon(Icons.Default.PlayArrow, if (match.isLive) "看直播" else "看回放", tint = Gold)
                }
            }
            if (stacked && score != null) Text(score, Modifier.align(Alignment.End), color = Ivory, style = IdjType.matchScore)
            if (compact) {
                Box(Modifier.padding(bottom = 8.dp)) { MatchStatus(match, subtitle) }
            } else if (!subtitle.isNullOrBlank()) {
                Text(subtitle, Modifier.padding(bottom = 8.dp), color = Sand, style = IdjType.meta)
            }
            HorizontalDivider(color = Rule, thickness = .5.dp)
        }
    }
}

@Composable
private fun ScheduleTeam(side: SportsSide?, name: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (side?.logo != null) AsyncImage(side.logo, null, Modifier.size(28.dp))
        Text(side?.shortName ?: name, color = Ivory, style = TeamNameStyle)
    }
}

@Composable
internal fun SportsSectionNotice(title: String, vararg sections: SportsSection<*>, onRetry: () -> Unit) {
    val affected = sections.filter { it.error != null || it.offline || it.stale }
    if (affected.isEmpty()) return
    val failed = affected.any { it.error != null }
    val updated = affected.mapNotNull { it.fetchedAtMs }.minOrNull()?.let(::sportsUpdateTime)
    Row(Modifier.fillMaxWidth().padding(start = Gutter).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(listOfNotNull(title, "加载失败".takeIf { failed }, updated?.let { "缓存更新于 $it" }).joinToString(" · "),
            color = Sand, style = TimeStyle, modifier = Modifier.weight(1f))
        if (sections.none { it.loading }) SportsAction(if (failed) "重试" else "刷新", onRetry)
    }
}
