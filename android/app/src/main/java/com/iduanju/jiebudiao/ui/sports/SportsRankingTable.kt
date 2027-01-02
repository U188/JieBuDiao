package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.plugin.SportsSide
import com.iduanju.jiebudiao.core.plugin.SportsStandingGroup
import com.iduanju.jiebudiao.core.plugin.SportsStandingRow
import com.iduanju.jiebudiao.core.plugin.SportsTeam
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.WallpaperGlassContent

private data class RankingColumn(val metric: RankingMetric, val width: Dp)

private fun Modifier.teamLink(action: (() -> Unit)?) =
    if (action == null) this else clickable(onClickLabel = "查看球队详情", onClick = action)

@Composable
internal fun RankingTable(table: SportsRanking, preview: Boolean, onOpenTeam: (String, String, String?) -> Unit) = WallpaperGlassContent(preview) {
    val groups = table.groups
    val comparison = groups.comparisonGroups()
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val numberStyle = DataStyle.copy(fontWeight = FontWeight.SemiBold)
    val rankStyle = if (preview) numberStyle else IdjType.matchScore.copy(fontSize = 23.sp, fontFamily = scoreFace, fontWeight = FontWeight.Bold)
    val rankWidth = remember(groups, preview, density, measurer) {
        val rank = if (preview) "3" else groups.maxOf { group -> group.rows.maxOf { it.rank ?: 0 } }.toString()
        val heading = if (preview) 18.dp else with(density) { measurer.measure("排名", TimeStyle).size.width.toDp() + 8.dp }
        maxOf(heading, with(density) { measurer.measure(rank, rankStyle).size.width.toDp() } + 6.dp)
    }
    val columns = remember(groups, preview, density, measurer) {
        groups.map { group ->
            val rows = if (preview) group.rows.filter { it.rank in 1..3 } else group.rows
            group.metrics().take(if (preview) 1 else Int.MAX_VALUE).map { metric ->
                val samples = rows.map(metric::value).distinct() + metric.label
                val width = samples.maxOf { measurer.measure(it, numberStyle, softWrap = false).size.width }
                RankingColumn(metric, with(density) { width.toDp() } + 7.dp)
            }
        }
    }
    val panel = if (preview) Modifier.sportsPanel(false)
        .padding(horizontal = 16.dp).padding(top = 2.dp, bottom = 8.dp) else Modifier
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Gutter).then(panel)) {
        val scale = density.fontScale.coerceAtLeast(1f)
        val paired = !preview && comparison.size == 2
        val choices = buildMap {
            if (paired) put("both", "对照")
            groups.forEachIndexed { index, group -> put(index.toString(), group.conferenceName) }
        }
        var selected by rememberSaveable(table.pluginId, table.leagueId) { mutableStateOf<String?>(null) }
        val initial = if (paired) "both" else if (preview && comparison.size == 2) "1" else "0"
        val choice = selected?.takeIf { it in choices } ?: initial
        val positions = rememberSaveableStateHolder()
        val open: (String) -> Unit = { onOpenTeam(table.pluginId, it, table.leagueId) }
        Column {
            if (preview) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (choices.size == 1) Text("球队", Modifier.weight(1f), style = IdjType.action, color = Sand)
                    else Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        choices.entries.sortedBy { it.value != "西部" }.forEach { (key, label) ->
                            val active = choice == key
                            Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .selectable(active, role = Role.Tab) { selected = key }, contentAlignment = Alignment.Center) {
                                Text(label, color = if (active) Gold else Sand, style = IdjType.category,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
                            }
                        }
                    }
                    columns[choice.toInt()].firstOrNull()?.let { Text(it.metric.label, style = IdjType.meta, color = Sand) }
                }
            } else if (choices.size > 1) SportsTabs(choices, choice, inset = 0.dp) { selected = it }
            val available = this@BoxWithConstraints.maxWidth
            positions.SaveableStateProvider(choice) {
                if (choice == "both") {
                    MirrorRanking(comparison, table.canOpenTeam, open)
                    return@SaveableStateProvider
                }
                val index = choice.toInt()
                val group = groups[index]
                val metrics = columns[index]
                val lines = remember(group, preview) { rankingLines(listOf(group), preview).mapNotNull { it.single() } }
                val textWidth = metrics.fold(rankWidth + (if (preview) 52.dp else 76.dp) * scale) { sum, column -> sum + column.width }
                val showLogo = !preview || available >= textWidth + 36.dp
                val required = if (showLogo) textWidth + 36.dp else textWidth
                val scroll = if (required > available) Modifier.horizontalScroll(rememberScrollState()) else Modifier
                Column(scroll.width(maxOf(available, required))) {
                    @Composable fun Line(row: SportsStandingRow?) {
                        if (preview) HorizontalDivider(color = Rule, thickness = .5.dp)
                        RankingCell(Modifier.fillMaxWidth(), row, metrics, numberStyle, rankStyle, rankWidth, preview, showLogo,
                            teamAction(row?.team?.id, table.canOpenTeam, open))
                        if (!preview) HorizontalDivider(color = Rule, thickness = .5.dp)
                    }
                    if (preview) lines.forEach { Line(it) } else {
                        Line(null)
                        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) { items(lines) { Line(it) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun MirrorRanking(groups: List<SportsStandingGroup>, canOpen: Boolean, open: (String) -> Unit) = WallpaperGlassContent {
    val lines = remember(groups) { rankingLines(groups, preview = false) }
    val metrics = groups.map { it.metrics().take(2) }
    val same = metrics.first() == metrics.last()
    val title = if (same) metrics.first().joinToString(" · ") { it.label } else ""
    val left = groups.first().rows.first().team.name
    val right = groups.last().rows.first().team.name
    BoxWithConstraints(Modifier.padding(top = 18.dp, bottom = 24.dp).sportsPanel(false).teamWash(left, right)) {
        val stack = maxWidth < 308.dp || LocalDensity.current.fontScale > 1.2f
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(groups.first().conferenceName, Modifier.weight(1f), style = TeamNameStyle, textAlign = TextAlign.Center)
                    if (title.isNotBlank()) Text(title, Modifier.weight(1.3f), color = Sand, style = TimeStyle, textAlign = TextAlign.Center)
                    Text(groups.last().conferenceName, Modifier.weight(1f), style = TeamNameStyle, textAlign = TextAlign.Center)
                }
            }
            itemsIndexed(lines) { index, entries ->
                val rank = entries.first()?.rank
                val paired = rank != null && rank > 0 && entries.last()?.rank == rank
                val first = rank == 1
                if (index != 0) HorizontalDivider(color = Rule, thickness = .5.dp)
                @Composable fun Entry(side: Int, modifier: Modifier) {
                    val entry = entries[side] ?: return
                    val team = entry.team
                    val record = metrics[side].joinToString("　") { (if (same) "" else "${it.label} ") + it.value(entry) }
                    val link = modifier.teamLink(teamAction(team.id, canOpen, open)).heightIn(min = 48.dp).padding(vertical = 12.dp)
                    val name = team.shortName ?: team.name
                    @Composable fun Label() {
                        Text(name, style = if (first) IdjType.sectionTitle else TeamNameStyle, color = Ivory, textAlign = TextAlign.Center)
                        if (record.isNotBlank()) Text(record, color = Sand, style = TimeStyle, textAlign = TextAlign.Center)
                    }
                    when {
                        !paired -> Row(link, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("${groups[side].conferenceName} ${entry.rank ?: "—"}", style = TimeStyle, color = Sand)
                            SportsCrest(team, name, 27.dp)
                            Column(Modifier.weight(1f)) { Label() }
                        }
                        first || stack -> Column(link, horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SportsCrest(team, name, if (first) 66.dp else 30.dp, hero = first)
                            Label()
                        }
                        else -> Row(link, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                            if (side == 0) SportsCrest(team, name, 27.dp)
                            Column(Modifier.weight(1f, fill = false), horizontalAlignment = Alignment.CenterHorizontally) { Label() }
                            if (side == 1) SportsCrest(team, name, 27.dp)
                        }
                    }
                }
                if (paired) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Entry(0, Modifier.weight(1f))
                    Text(rank.toString(), Modifier.widthIn(min = 30.dp), style = IdjType.matchScore, fontFamily = scoreFace,
                        fontWeight = FontWeight.Bold, fontSize = if (first) 34.sp else 22.sp, lineHeight = if (first) 40.sp else 28.sp,
                        color = if (rank in 1..3) Gold else Sand, textAlign = TextAlign.Center)
                    Entry(1, Modifier.weight(1f))
                } else entries.indices.forEach { side -> Entry(side, Modifier.fillMaxWidth()) }
            }
        }
    }
}

@Composable
private fun RankingCell(
    modifier: Modifier, row: SportsStandingRow?, columns: List<RankingColumn>, numberStyle: TextStyle,
    rankStyle: TextStyle, rankWidth: Dp, compact: Boolean, showLogo: Boolean, open: (() -> Unit)?,
) {
    Column(modifier.teamLink(open).heightIn(min = if (row == null) 44.dp else if (compact) 48.dp else 62.dp).padding(vertical = 5.dp),
        verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (row == null) {
                Text("排名", Modifier.width(rankWidth).padding(end = 5.dp), style = TimeStyle, color = Muted, textAlign = TextAlign.Center)
                Text("球队", Modifier.weight(1f), style = TimeStyle, color = Muted)
            } else {
                Text(row.rank?.toString() ?: "—", Modifier.width(rankWidth).padding(end = 5.dp),
                    style = rankStyle, textAlign = TextAlign.Center,
                    color = if (row.rank in 1..3) Gold else Sand)
                if (showLogo) {
                    SportsCrest(row.team, row.team.name, 27.dp)
                    Spacer(Modifier.width(9.dp))
                }
                Text(row.team.name, Modifier.weight(1f),
                    style = if (compact) IdjType.category.copy(fontWeight = FontWeight.SemiBold) else TeamNameStyle, color = Ivory,
                    maxLines = if (compact) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
            }
            columns.forEach { column ->
                Text(if (row == null) column.metric.label else column.metric.value(row), Modifier.width(column.width),
                    style = if (row == null) TimeStyle else numberStyle, textAlign = TextAlign.End, color = if (row == null) Muted else Ivory)
            }
        }
    }
}

@Composable
internal fun ConferenceTeams(teams: List<SportsTeam>, canOpenTeam: Boolean, open: (String) -> Unit) {
    val groups = remember(teams) { teams.byConference() }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = Gutter)) {
        val small = maxWidth < 308.dp || LocalDensity.current.fontScale > 1.2f
        val badge = (maxWidth * .20f).coerceIn(54.dp, 88.dp)
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            groups.forEach { (label, clubs) ->
                val columns = if (small || clubs.size == 4) 2 else 3
                stickyHeader {
                    Row(Modifier.fillMaxWidth().background(Ink).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f), style = IdjType.sectionTitle, color = Ivory)
                        val fields = listOfNotNull("排名".takeIf { clubs.any { it.rank != null } }, "战绩".takeIf { clubs.any { it.record != null } })
                        if (fields.isNotEmpty()) Text(fields.joinToString(" · "), style = TimeStyle, color = Muted)
                    }
                }
                items(clubs.chunked(columns)) { line ->
                    Row(Modifier.fillMaxWidth().padding(bottom = if (small) 20.dp else 24.dp).height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        line.forEach { team ->
                            val tint = teamTint(team.name)
                            Column(Modifier.weight(1f).fillMaxHeight().teamLink(teamAction(team.id, canOpenTeam, open)),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Box(Modifier.fillMaxWidth().drawBehind {
                                    drawRect(Brush.radialGradient(listOf(tint.copy(.22f), Color.Transparent)))
                                }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                    SportsCrest(SportsSide(team.name, logo = team.logo), team.name, badge, hero = true)
                                }
                                Text(team.name, Modifier.weight(1f), style = IdjType.workTitle, fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold, color = Ivory, textAlign = TextAlign.Center)
                                val summary = listOfNotNull(team.rank?.let { "第 $it" }, team.record).joinToString(" · ")
                                if (summary.isNotEmpty()) Text(summary, style = TimeStyle, color = Muted, textAlign = TextAlign.Center)
                            }
                        }
                        repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
