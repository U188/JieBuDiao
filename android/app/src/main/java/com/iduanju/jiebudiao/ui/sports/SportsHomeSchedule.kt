package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.wallInk

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.SportsBasketball
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.plugin.SportsSide
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import java.time.LocalDate

internal val HomeGutter @Composable get() = if (LocalLayoutMetrics.current.widthDp <= 380) 16.dp else 18.dp

internal fun LocalDate.sportsDayName(today: LocalDate) = when (toEpochDay() - today.toEpochDay()) {
    -2L -> "前天"
    -1L -> "昨天"
    0L -> "今天"
    1L -> "明天"
    2L -> "后天"
    else -> "${monthValue}月${dayOfMonth}日"
}

@Composable
internal fun DayTab(date: LocalDate, today: LocalDate, selected: Boolean, width: Dp, agenda: Boolean, onClick: () -> Unit) {
    val colors = IdjThemeColors
    val day = date.weekday(today)
    val number = if (agenda && date.dayOfMonth == 1) "${date.monthValue}/1" else date.dayOfMonth.toString()
    Column(Modifier.width(width).heightIn(min = if (agenda) 68.dp else 60.dp).clip(RoundedCornerShape(16.dp))
        .background(if (selected) colors.selectionFill else Color.Transparent).selectable(selected, role = Role.Tab, onClick = onClick)
        .semantics { contentDescription = "${date.monthValue}月${date.dayOfMonth}日 $day" }.padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (agenda) 4.dp else 2.dp, Alignment.CenterVertically)) {
        WallCaption(day, style = IdjType.meta, color = if (selected) colors.accent else Sand, role = if (selected) null else WallRole.Detail)
        WallCaption(number, style = DataStyle, fontWeight = FontWeight.Bold, fontSize = if (agenda) 18.sp else 17.sp,
            lineHeight = 23.sp, color = if (selected) colors.accent else Ivory, role = if (selected) null else WallRole.Title)
    }
}

internal fun LocalDate.weekday(today: LocalDate) = if (this == today) "今天" else "周${"一二三四五六日"[dayOfWeek.value - 1]}"

@Composable
internal fun HomeDates(selected: LocalDate, today: LocalDate, onDate: (String) -> Unit, games: List<SportsCluster>) {
    var calendar by rememberSaveable { mutableStateOf(false) }
    val center = if (selected in today.minusDays(2)..today.plusDays(2)) today else selected
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = HomeGutter).padding(bottom = 8.dp)) {
        val slot = maxOf(maxWidth / 6, 48.dp)
        val width = (maxWidth * .145f).coerceIn(48.dp, minOf(70.dp, slot))
        Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            for (step in -2L..2L) {
                val date = center.plusDays(step)
                Box(Modifier.width(slot), contentAlignment = Alignment.Center) {
                    DayTab(date, today, date == selected, width, false) { if (date != selected) onDate(date.toString()) }
                }
            }
            IconButton(onClick = { calendar = true }, modifier = Modifier.width(slot)) {
                Icon(Icons.Rounded.DateRange, "选择日期，当前 $selected", tint = Gold.wallInk(WallRole.Action))
            }
        }
    }
    if (calendar) SportsCalendar(selected, games, onDate) { calendar = false }
}

@Composable
internal fun TimelineFixture(match: SportsMatch, first: Boolean, last: Boolean, action: HomeGameAction?, open: (() -> Unit)?,
    subtitle: String? = null, teamSchedule: Boolean = false) {
    val colors = IdjThemeColors
    val live = match.isLive
    val actionColor = colors.accent.wallInk(WallRole.Action)
    val indicator = SportsIndicator
    val big = LocalDensity.current.fontScale > 1.2f
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = HomeGutter)) {
        val narrow = maxWidth < 328.dp
        val stacked = maxWidth < 285.dp || big && maxWidth < 370.dp || LocalDensity.current.fontScale > 1.5f
        val timeWidth = if (stacked) 0.dp else (maxWidth * .20f).coerceIn(if (big) 70.dp else 60.dp, 86.dp)
        val gap = if (narrow) 8.dp else 12.dp
        val score = match.nbaScore
        Row(Modifier.fillMaxWidth().drawBehind {
            if (!first) drawLine(colors.hairline, Offset(if (stacked) 0f else (timeWidth + gap).toPx(), 0f),
                Offset(size.width, 0f), 1.dp.toPx())
            if (!stacked) {
                val dot = Offset(timeWidth.toPx() - 4.dp.toPx(), center.y)
                if (!first) drawLine(colors.hairline, Offset(dot.x, 0f), dot.copy(y = dot.y - 10.dp.toPx()), 1.dp.toPx())
                if (!last) drawLine(colors.hairline, dot.copy(y = dot.y + 10.dp.toPx()), Offset(dot.x, size.height), 1.dp.toPx())
                if (live) drawCircle(indicator.copy(alpha = .11f), 7.5.dp.toPx(), dot)
                drawCircle(if (live) indicator else colors.tertiary.copy(.46f), 3.5.dp.toPx(), dot)
            }
        }, verticalAlignment = Alignment.CenterVertically) {
            val time = if (teamSchedule) match.recordedDay()?.sportsDayName(LocalDate.now()) else match.nbaTime
            val period = if (teamSchedule && match.phase == SportsPhase.UPCOMING) match.nbaTime ?: match.phase.label
                else match.phaseText.substringBefore(" · ")
            val link = if (open == null) Modifier else Modifier.clickable(onClickLabel = "查看比赛详情", onClick = open)
            Row(Modifier.weight(1f).then(link).heightIn(min = 48.dp)
                .padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!stacked) Column(Modifier.width(timeWidth + gap).padding(end = gap + 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    time?.let { WallCaption(it, style = DataStyle, fontWeight = FontWeight.SemiBold, fontSize = if (big) 13.sp else 15.sp,
                        color = Sand, maxLines = if (teamSchedule) 3 else 1) }
                    WallCaption(period, style = TimeStyle, color = if (live) colors.accent else colors.tertiary,
                        role = if (live) WallRole.Action else WallRole.Detail, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (stacked) WallCaption(listOfNotNull(time, period).joinToString(" · "), color = if (live) colors.accent else Sand, style = TimeStyle)
                    @Composable
                    fun Team(side: SportsSide?, name: String, points: String?) {
                        Row(Modifier.heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (narrow) 7.dp else 9.dp)) {
                            val label = side?.shortName?.takeIf(String::isNotBlank) ?: name
                            SportsCrest(side, label, if (narrow) 23.dp else 27.dp)
                            WallCaption(label, Modifier.weight(1f), start = true, color = Ivory, role = WallRole.Title, style = IdjType.body,
                                fontSize = if (big) 14.sp else 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (points != null) WallCaption(points, style = DataStyle, color = Ivory, role = WallRole.Title,
                                fontWeight = FontWeight.Bold, fontSize = if (big) 15.sp else 17.sp)
                        }
                    }
                    if (match.home.isBlank() || match.away.isBlank()) WallCaption(match.title, color = Ivory, role = WallRole.Title, style = TeamNameStyle)
                    else {
                        Team(match.homeSide, match.home, score?.substringBefore(" : "))
                        Team(match.awaySide, match.away, score?.substringAfter(" : "))
                    }
                    if (!subtitle.isNullOrBlank()) WallCaption(subtitle, color = colors.tertiary, style = TimeStyle)
                }
            }
            if (action != null) {
                val width = if (big) 74.dp else if (narrow) 62.dp else 72.dp
                Box(Modifier.width(width).heightIn(min = 48.dp).pressClick(label = "${action.label}，${match.nbaTitle(false)}", onClick = action.run),
                    contentAlignment = if (action.reminder) Alignment.Center else Alignment.CenterEnd) {
                    val tint = if (live && !action.reminder) colors.accent else actionColor
                    if (action.reminder) Icon(action.icon, null, Modifier.size(20.dp), tint = tint)
                    else Row(if (live) Modifier.background(colors.selectionFill, CircleShape).heightIn(min = 32.dp)
                        .padding(horizontal = if (narrow || big) 6.dp else 10.dp) else Modifier,
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(action.icon, null, Modifier.size(14.dp), tint = tint)
                        WallCaption(action.label.removePrefix("看"), color = tint, role = if (live) null else WallRole.Action,
                            style = IdjType.action, fontSize = if (big) 11.5.sp else 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SportsPlaceholder(label: String) {
    Column(Modifier.padding(horizontal = HomeGutter).semantics { contentDescription = "正在加载$label" },
        verticalArrangement = Arrangement.spacedBy(22.dp)) {
        repeat(4) { index ->
            Spacer(Modifier.fillMaxWidth().height(if (index == 0) 230.dp else 72.dp)
                .clip(RoundedCornerShape(if (index == 0) 24.dp else 16.dp)).background(IdjThemeColors.selectionFill).shimmer())
        }
    }
}

@Composable
internal fun SportsDetailState(title: String, error: String?, retry: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
        if (error == null) SportsPlaceholder(title) else HomeEmpty(error, "重试", failed = true, onClick = retry)
    }
}

@Composable
internal fun HomeEmpty(label: String, button: String, failed: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().heightIn(min = 210.dp).padding(horizontal = HomeGutter),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        Icon(if (failed) Icons.Rounded.SportsBasketball else Icons.Rounded.DateRange, null, Modifier.size(36.dp), tint = Sand)
        WallCaption(label, style = IdjType.category, fontWeight = FontWeight.SemiBold, color = Ivory, role = WallRole.Title)
        PillButton(button, small = true, height = 42.dp, onClick = onClick)
    }
}
