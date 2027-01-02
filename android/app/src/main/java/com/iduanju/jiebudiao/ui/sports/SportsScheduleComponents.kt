package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.SportsLine
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsSide
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.PillButton
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.WallpaperGlassContent
import java.time.LocalDate
import java.time.ZoneId

private val filters = mapOf(
    SPORTS_FILTER_ALL to "全部", SPORTS_FILTER_LIVE to "直播中",
    SPORTS_FILTER_UPCOMING to "未开始", SPORTS_FILTER_FINISHED to "已结束",
)

@Composable
internal fun SportsCalendar(selected: LocalDate, games: List<SportsCluster>, select: (String) -> Unit, dismiss: () -> Unit) {
    val today = LocalDate.now()
    var month by rememberSaveable { mutableStateOf(selected.withDayOfMonth(1)) }
    val dates = remember(games) { games.mapNotNull { it.primary.match.recordedDay() }.toSet() }
    fun pick(date: LocalDate) { select(date.toString()); dismiss() }
    GlassBottomSheet(dismiss, title = "选择日期", doneText = "关闭", contentPadding = PaddingValues(0.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ month = month.minusMonths(1) }, enabled = month.year > 1900 || month.monthValue > 1) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上个月")
            }
            Text("${month.year} 年 ${month.monthValue} 月", Modifier.weight(1f), style = TeamNameStyle, textAlign = TextAlign.Center)
            IconButton({ month = month.plusMonths(1) }, enabled = month.year < 2100 || month.monthValue < 12) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下个月")
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val narrow = maxWidth < 336.dp || LocalDensity.current.fontScale > 1.55f
            val columns = if (narrow) 2 else 7
            val offset = if (narrow) 0 else month.dayOfWeek.value - 1
            val padding = if (narrow) Gutter else minOf(Gutter, (maxWidth - 336.dp) / 2)
            key(month) {
                val row = if (narrow && selected.withDayOfMonth(1) == month) (selected.dayOfMonth - 1) / 2 else 0
                LazyColumn(Modifier.padding(horizontal = padding), state = rememberLazyListState(row)) {
                    if (!narrow) item {
                        Row { "一二三四五六日".forEach { day ->
                            Text(day.toString(), Modifier.weight(1f).padding(vertical = 6.dp), style = TimeStyle, color = Sand, textAlign = TextAlign.Center)
                        } }
                    }
                    items((offset + month.lengthOfMonth() + columns - 1) / columns) { week ->
                        Row(Modifier.fillMaxWidth()) {
                            repeat(columns) { slot ->
                                val day = week * columns + slot - offset + 1
                                if (day !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f)) else {
                                    val date = month.withDayOfMonth(day)
                                    val active = date == selected
                                    val color = if (active) IdjThemeColors.onAccent else Ivory
                                    Box(Modifier.weight(1f).heightIn(min = 48.dp)
                                        .background(if (active) Gold else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(16.dp))
                                        .selectable(active, role = Role.Button) { pick(date) }, contentAlignment = Alignment.Center) {
                                        Text(if (narrow) "$day 日 · ${date.weekday(today)}" else day.toString(), color = color, style = DataStyle)
                                        if (date in dates) Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp)
                                            .size(4.dp).background(color, RoundedCornerShape(2.dp)))
                                    }
                                }
                            }
                        }
                    }
                    if (selected != today || month != today.withDayOfMonth(1)) item {
                        Box(Modifier.fillMaxWidth().padding(top = 12.dp), contentAlignment = Alignment.Center) {
                            PillButton("回到今天", small = true, height = 38.dp) { pick(today) }
                        }
                    }
                }
            }
        }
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
internal fun SportsScheduleScreen(leagueIds: Map<String, String>, onBack: () -> Unit, onOpenMatch: (SportsCluster, String) -> Unit,
    onPlayLine: (String, String, String) -> Unit, initialDate: String? = null) {
    val app = IdjApp.instance
    val context = LocalContext.current.applicationContext
    val enabled = app.plugins.plugins.filter { it.id in leagueIds && it.type == "sports" && it.enabled && (!it.adult || app.cms.adultUnlocked) }
        .associate { it.id to (it.version to it.entryHash) }
    val vm: SportsViewModel = viewModel(key = "schedule:$enabled:$leagueIds") {
        SportsViewModel(app.plugins, context, enabled.keys, leagueIds, initialDate)
    }
    val state by vm.home.collectAsState()
    LifecycleResumeEffect(vm) {
        vm.openHome()
        vm.setHomeVisible(true)
        onPauseOrDispose { vm.setHomeVisible(false) }
    }
    if (enabled.isEmpty()) {
        SportsPage("全部赛程", onBack) { SportsNotice("赛事来源不可用") }
        return
    }
    ScheduleBody(state.sources, state.selectedDate, state.statusFilter, state.loading || state.sources.isEmpty(),
        vm::setHomeDate, vm::setHomeFilter, vm::reloadHome, onOpenMatch, onPlayLine, onBack)
}

@Composable
internal fun ScheduleBody(sources: List<SportsHomeSource>, date: String, filter: String, loading: Boolean,
    onDate: (String) -> Unit, onFilter: (String) -> Unit, retry: () -> Unit,
    open: (SportsCluster, String) -> Unit, play: (String, String, String) -> Unit, back: () -> Unit,
    sections: SportsSections? = null) {
    val now = rememberSportsTime()
    val all = remember(sources, now, ZoneId.systemDefault()) { leagueGames(sources, now) }
    val games = all.onDay(date)
    val (live, others) = games.filter { it.primary.match.matchesFilter(filter) }.partition { it.primary.match.isLive }
    val followed = rememberFollowedTeams()
    val action = key(date) { rememberHomeActions(now, rememberGamePlayback(play)) }
    val busy = loading || sources.any { it.matches.loading }
    val list = rememberLazyListState()
    val day = LocalDate.parse(date)
    val today = LocalDate.now()
    val league = sources.firstNotNullOfOrNull { source -> source.leagues.data?.find { it.id == source.activeLeagueId }?.shortName }
    val title = listOfNotNull(league, "全部赛程").joinToString(" · ")
    var calendar by rememberSaveable { mutableStateOf(false) }
    fun info(game: SportsCluster): String {
        val source = when {
            game.members.size > 1 -> "${game.members.size} 个来源"
            sources.size > 1 -> game.primary.source.pluginName
            else -> null
        }
        return listOfNotNull(source, "已关注".takeIf { game.hasFollowedTeam(followed) }).joinToString(" · ")
    }
    fun details(game: SportsCluster) = open(game, date)
    fun selectFilter(value: String) { list.requestScrollToItem(0); onFilter(value) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val big = LocalDensity.current.fontScale > 1.2f
        val short = maxHeight <= 540.dp
        val available = minOf(maxWidth, 620.dp)
        val columns = if (big || available < 360.dp) 5 else 7
        val step = maxOf(48.dp, (available - Gutter * 2) / columns)
        val inset = maxOf(0.dp, (available - step * columns) / 2)
        val first = LocalDate.of(1900, 1, 1)
        val count = (LocalDate.of(2101, 1, 1).toEpochDay() - first.toEpochDay()).toInt()
        val index = (day.toEpochDay() - first.toEpochDay()).toInt().coerceIn(0, count - 1)
        val center = (index - columns / 2).coerceAtLeast(0)
        val strip = key(date, columns) { rememberLazyListState(center) }
        val showToday by remember(strip, today) { derivedStateOf {
            val layout = strip.layoutInfo
            day != today || layout.visibleItemsInfo.isNotEmpty() && layout.visibleItemsInfo.none {
                it.index == index && it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset + 2
            }
        } }
        fun selectDate(value: String) {
            list.requestScrollToItem(0)
            if (value == date) strip.requestScrollToItem(center) else onDate(value)
        }
        @Composable fun Controls() {
            LazyRow(Modifier.padding(horizontal = inset, vertical = 6.dp), state = strip) {
                items(count) { slot ->
                    val target = first.plusDays(slot.toLong())
                    DayTab(target, today, target == day, step, true) { selectDate(target.toString()) }
                }
            }
            SportsTabs(filters, filter, select = ::selectFilter)
        }
        SportsPage(title, back, retry, busy && games.isNotEmpty(), sections, actions = {
            if (showToday) SportsAction("今天") { selectDate(today.toString()) }
            Row(Modifier.clickable(role = Role.Button, onClickLabel = "选择日期，当前 $date") { calendar = true }
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)) {
                if (!showToday || available >= if (big) 410.dp else 360.dp) Text("${day.monthValue} 月", style = IdjType.action, color = Gold)
                Icon(Icons.Rounded.DateRange, "日历", Modifier.size(21.dp), tint = Gold)
            }
        }) {
            if (!short) Controls()
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
                if (short) item(key = "controls") { Controls() }
                item { Spacer(Modifier.height(18.dp)) }
                sources.forEach { source ->
                    item { SportsSectionNotice(source.pluginName, source.leagues, source.matches, onRetry = retry) }
                }
                if (busy && games.isEmpty()) item { SportsPlaceholder("赛程") }
                if (!busy && live.isEmpty() && others.isEmpty()) item {
                    val raw = sources.flatMap { it.matches.data.orEmpty() }
                    when {
                        games.isNotEmpty() -> HomeEmpty("没有符合条件的比赛", "清除筛选") { selectFilter(SPORTS_FILTER_ALL) }
                        sources.any { it.matches.error != null || it.leagues.error != null } -> Unit
                        raw.onlyUndatedOnOtherDay(date) -> HomeEmpty("来源未提供比赛日期", "回到今天") { selectDate(today.toString()) }
                        day == today -> HomeEmpty("今天暂无比赛", "查看明日赛程") { selectDate(today.plusDays(1).toString()) }
                        else -> SportsNotice("${day.sportsDayName(today)}暂无比赛")
                    }
                }
                itemsIndexed(live, key = { _, game -> game.focusKey }) { slot, game ->
                    LiveTicket(game.primary.match, info(game), slot == 0, slot == live.lastIndex, action(game)) { details(game) }
                }
                if (live.isNotEmpty()) item { Spacer(Modifier.height(16.dp)) }
                itemsIndexed(others, key = { _, game -> game.focusKey }) { slot, game ->
                    TimelineFixture(game.primary.match, slot == 0, slot == others.lastIndex, action(game), { details(game) }, info(game))
                }
            }
        }
        if (calendar) SportsCalendar(day, all, ::selectDate) { calendar = false }
    }
}

@Composable
private fun LiveTicket(
    match: SportsMatch, info: String, first: Boolean, last: Boolean, action: HomeGameAction?, open: () -> Unit,
) = WallpaperGlassContent {
    val rule = Rule
    val paper = Ink
    val top = if (first) 22.dp else 0.dp
    val bottom = if (last) 22.dp else 0.dp
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    Box(Modifier.fillMaxWidth().padding(horizontal = Gutter).sportsPanel(hero = false, shape = shape)
        .teamWash(match.home, match.away, ticket = true).drawBehind {
        if (!first) {
            drawLine(rule, Offset(15.dp.toPx(), 0f), Offset(size.width - 15.dp.toPx(), 0f), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
            drawCircle(paper, 9.dp.toPx(), Offset.Zero)
            drawCircle(paper, 9.dp.toPx(), Offset(size.width, 0f))
        }
        if (!last) {
            drawCircle(paper, 9.dp.toPx(), Offset(0f, size.height))
            drawCircle(paper, 9.dp.toPx(), Offset(size.width, size.height))
        }
    }.clickable(onClickLabel = "查看比赛详情", onClick = open).padding(vertical = 14.dp, horizontal = 6.dp)) {
        SportsDuel(match, ticket = true, info = info, action = action)
    }
}

@Composable
internal fun SportsDuel(match: SportsMatch, ticket: Boolean, info: String, action: HomeGameAction?,
    teamLink: (SportsSide?) -> (() -> Unit)? = { null }, follow: @Composable (SportsSide?) -> Unit = {}) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val pane = maxWidth + 48.dp
        val big = LocalDensity.current.fontScale > 1.2f
        val center = (pane * .36f).coerceIn(if (big) 128.dp else 116.dp, 180.dp)
        val crest = minOf((maxWidth - center) / 2, if (ticket) (pane * .146f).coerceIn(46.dp, 78.dp) else (pane * .16f).coerceIn(52.dp, 88.dp))
        val paired = match.home.isNotBlank() && match.away.isNotBlank()
        val stacked = !paired || crest < 48.dp && !ticket || LocalDensity.current.fontScale > 1.6f
        @Composable fun RowScope.Club(side: SportsSide?, name: String) {
            val link = teamLink(side)
            val label = side?.shortName?.takeIf(String::isNotBlank) ?: name
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.fillMaxWidth().then(if (link != null) Modifier.clickable(onClickLabel = "查看球队详情", onClick = link) else Modifier),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SportsCrest(side, label, if (stacked) 56.dp else crest, hero = true)
                    Text(label, style = TeamNameStyle, fontSize = if (big) 14.sp else 16.sp, color = Ivory, textAlign = TextAlign.Center)
                }
                follow(side)
            }
        }
        @Composable fun Center() {
            Column(Modifier.width(if (stacked) pane - 48.dp else center), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                @Composable fun Phase() {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (match.isLive) Spacer(Modifier.size(7.dp).background(SportsIndicator, RoundedCornerShape(4.dp)))
                        Text(match.phaseText, style = TimeStyle, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                            color = if (match.isLive) Gold else Sand)
                    }
                }
                if (ticket) Phase()
                SportsScore(match, center, (pane * .108f).coerceIn(33.dp, if (ticket) 52.dp else 62.dp), Ivory)
                if (!ticket) Phase()
                if (info.isNotBlank()) Text(info, color = Sand, style = TimeStyle, textAlign = TextAlign.Center)
                if (action != null) PillButton(action.label, icon = action.icon, small = true,
                    height = if (ticket) 34.dp else 39.dp, onClick = action.run)
            }
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (paired) Row(verticalAlignment = if (ticket) Alignment.CenterVertically else Alignment.Top) {
                Club(match.homeSide, match.home)
                if (!stacked) Center()
                Club(match.awaySide, match.away)
            } else Text(match.title, style = IdjType.navigationTitle, textAlign = TextAlign.Center)
            if (stacked) Center()
        }
    }
}

@Composable
internal fun ScheduleRow(match: SportsMatch, open: (() -> Unit)?) {
    TimelineFixture(match, true, true, null, open)
}

@Composable
internal fun SportsSectionNotice(title: String, vararg sections: SportsSection<*>, onRetry: () -> Unit) {
    val affected = sections.filter { it.error != null || it.offline || it.stale }
    if (affected.isEmpty()) return
    val failed = affected.any { it.error != null }
    val updated = affected.mapNotNull { it.fetchedAtMs }.minOrNull()?.let(::sportsUpdateTime)
    Row(Modifier.fillMaxWidth().padding(start = Gutter).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        val status = when {
            affected.any { it.error != null && it.data != null && it.fetchedAtMs != null } -> "更新失败，保留上次内容"
            failed -> "加载失败"
            affected.any { it.offline } -> "离线内容"
            else -> "内容待更新"
        }
        Text(listOfNotNull(title, status, updated?.let { "缓存更新于 $it" }).joinToString(" · "),
            color = Sand, style = TimeStyle, modifier = Modifier.weight(1f))
        if (sections.none { it.loading }) SportsAction(if (failed) "重试" else "刷新", onRetry)
    }
}
