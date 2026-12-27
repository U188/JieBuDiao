package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.core.plugin.SportsStandingGroup
import com.iduanju.jiebudiao.core.plugin.SportsStandingRow
import com.iduanju.jiebudiao.core.plugin.SportsTeam
import com.iduanju.jiebudiao.ui.theme.IdjType

private data class RankingColumn(val metric: RankingMetric, val width: Dp)

private fun Modifier.teamLink(action: (() -> Unit)?) =
    if (action == null) this else clickable(onClickLabel = "查看球队详情", onClick = action)

@Composable
internal fun RankingTable(table: SportsRanking, preview: Boolean, onOpenTeam: (String, String, String?) -> Unit) {
    val groups = table.groups
    val comparison = groups.comparisonGroups()
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val numberStyle = if (preview) TimeStyle else DataStyle
    val rankWidth = remember(groups, preview, density, measurer) {
        val rank = if (preview) "3" else groups.maxOf { group -> group.rows.maxOf { it.rank ?: 0 } }.toString()
        with(density) { measurer.measure(rank, numberStyle).size.width.toDp() } + 6.dp
    }
    val columns = remember(groups, preview, density, measurer) {
        groups.map { group ->
            val rows = if (preview) group.rows.filter { it.rank in 1..3 } else group.rows
            group.metrics().take(if (preview) 2 else Int.MAX_VALUE).map { metric ->
                val samples = rows.map(metric::value).distinct() + metric.label
                val width = samples.maxOf { measurer.measure(it, numberStyle, softWrap = false).size.width }
                RankingColumn(metric, with(density) { width.toDp() } + 7.dp)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Gutter)) {
        val scale = density.fontScale.coerceAtLeast(1f)
        val gap = 12.dp
        val paired = comparison.size == 2
        val choices = buildMap {
            if (paired) put("both", "对照")
            groups.forEachIndexed { index, group -> put(index.toString(), group.conferenceName) }
        }
        var selected by rememberSaveable(table.pluginId, table.leagueId) { mutableStateOf<String?>(null) }
        val choice = selected?.takeIf { it in choices } ?: if (paired) "both" else "0"
        val indices = if (preview) comparison.indices.toList() else if (choice == "both") listOf(0, 1) else listOf(choice.toInt())
        val visible = indices.map(groups::get)
        val lines = remember(visible, preview) { rankingLines(visible, preview) }
        val minTeam = rankWidth + (if (preview) 52.dp else 88.dp) * scale
        val available = (maxWidth - gap * (indices.size - 1)) / indices.size
        fun requiredWidth(count: Int) = indices.maxOf { index ->
            columns[index].take(count).fold(minTeam) { total, column -> total + column.width }
        }
        val count = if (preview && requiredWidth(2) > available) 1 else Int.MAX_VALUE
        val required = requiredWidth(count)
        val showLogo = available >= required + 22.dp
        val needsScroll = required > available
        val width = if (needsScroll) required * indices.size + gap * (indices.size - 1) else maxWidth
        val open: (String) -> Unit = { onOpenTeam(table.pluginId, it, table.leagueId) }
        Column {
            if (!preview && choices.size > 1) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    choices.forEach { (key, label) ->
                        Box(Modifier.heightIn(min = 48.dp).clickable { selected = key }.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center) {
                            Text(label, color = if (choice == key) Gold else Sand, style = IdjType.action)
                            if (choice == key) Spacer(Modifier.align(Alignment.BottomCenter).size(20.dp, 2.dp).background(Gold))
                        }
                    }
                }
            }
            if (lines.isEmpty()) return@Column
            val scroll = if (needsScroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier
            Column(scroll.width(width)) {
                @Composable
                fun Line(entries: List<SportsStandingRow?>?) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                        indices.forEachIndexed { side, index ->
                            val row = entries?.get(side)
                            if (entries != null && row == null) Spacer(Modifier.weight(1f))
                            else RankingCell(Modifier.weight(1f), groups[index], row, columns[index].take(count),
                                numberStyle, rankWidth, preview, showLogo, teamAction(row?.team?.id, table.canOpenTeam, open))
                        }
                    }
                    HorizontalDivider(color = Rule, thickness = .5.dp)
                }
                Line(null)
                if (preview) lines.forEach { Line(it) }
                else key(choice) {
                    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(lines) { Line(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RankingCell(
    modifier: Modifier, group: SportsStandingGroup, row: SportsStandingRow?, columns: List<RankingColumn>,
    numberStyle: TextStyle, rankWidth: Dp, compact: Boolean, showLogo: Boolean, open: (() -> Unit)?,
) {
    Column(modifier.teamLink(open).heightIn(min = if (row == null) 34.dp else 48.dp).padding(vertical = 5.dp),
        verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (row == null) {
                Text(group.conferenceName, Modifier.weight(1f), style = IdjType.action, color = Sand)
            } else {
                Text(row.rank?.toString() ?: "—", Modifier.width(rankWidth).padding(end = 5.dp), style = numberStyle, textAlign = TextAlign.End,
                    color = if (row.rank in 1..3) Gold else Sand)
                if (showLogo && row.team.logo != null) AsyncImage(row.team.logo, null, Modifier.padding(end = 4.dp).size(18.dp))
                Text(if (compact) row.team.shortName ?: row.team.name else row.team.name, Modifier.weight(1f),
                    style = if (compact) IdjType.meta else IdjType.action, color = Ivory,
                    maxLines = if (compact) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
            }
            columns.forEach { column ->
                Text(if (row == null) column.metric.label else column.metric.value(row), Modifier.width(column.width),
                    style = numberStyle, textAlign = TextAlign.End, color = if (row == null) Sand else Ivory)
            }
        }
    }
}

@Composable
internal fun ConferenceTeams(teams: List<SportsTeam>, canOpenTeam: Boolean, open: (String) -> Unit) {
    val groups = remember(teams) { teams.byConference() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        groups.forEach { (label, clubs) ->
            stickyHeader {
                Row(Modifier.fillMaxWidth().background(Ink).padding(horizontal = Gutter, vertical = 10.dp)) {
                    Text(label, Modifier.weight(1f), style = IdjType.action, color = Gold)
                    if (clubs.any { it.record != null }) Text("战绩", style = IdjType.meta, color = Sand)
                }
            }
            items(clubs) { team ->
                Row(Modifier.fillMaxWidth().teamLink(teamAction(team.id, canOpenTeam, open)).heightIn(min = 54.dp)
                    .padding(horizontal = Gutter, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    team.rank?.let { Text(it.toString(), Modifier.padding(end = 8.dp), style = TimeStyle, color = Sand) }
                    team.logo?.let { AsyncImage(it, null, Modifier.padding(end = 10.dp).size(28.dp)) }
                    Text(team.name, Modifier.weight(1f), color = Ivory, style = TeamNameStyle)
                    team.record?.let { Text(it, Modifier.padding(start = 8.dp), color = Sand, style = TimeStyle) }
                }
                HorizontalDivider(Modifier.padding(horizontal = Gutter), color = Rule, thickness = .5.dp)
            }
        }
    }
}
