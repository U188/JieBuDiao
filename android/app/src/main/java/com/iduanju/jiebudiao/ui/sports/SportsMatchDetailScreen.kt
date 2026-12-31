package com.iduanju.jiebudiao.ui.sports

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsMatchDetail
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal fun SportsMatchDetail.periodTable(): List<PeriodScore> {
    val raw = periodScores ?: blocks.firstOrNull { it.type == "periodScores" && SportsBlockRegistry.rendererFor(it) != null }?.raw
        ?: return emptyList()
    return readPeriodScores(raw).ifEmpty { readPeriodScores(JSONObject().put("periodScores", raw)) }
}

internal fun SportsMatchDetail.statTable(): List<PeriodScore> = stats.mapNotNull { stat ->
    val label = firstString(stat, "label", "name", "type", "key") ?: return@mapNotNull null
    val home = firstString(stat, "home", "homeValue")
    val away = firstString(stat, "away", "awayValue")
    if (home == null && away == null) null else PeriodScore(label, home ?: "—", away ?: "—")
}

internal data class WatchPage(val name: String, val url: String)

private val pageNumber = Regex("[1-9][0-9]{0,15}")

internal fun SportsMatchDetail.watchPages(): List<WatchPage> = blocks.mapNotNull { block ->
    if (block.type != "watchPage" || block.version != 1 || block.raw.optString("matchId") != match.id) return@mapNotNull null
    val number = block.raw.optString("pageId").takeIf(pageNumber::matches) ?: return@mapNotNull null
    when (block.raw.optString("provider")) {
        "migu" -> WatchPage("咪咕", "https://www.miguvideo.com/p/live/$number")
        "jrs" -> WatchPage("JRS", "https://m.sportsteam53.com/play/steam$number.html")
        "xixi" -> WatchPage("西西直播", "https://www.xixizb.com/matches/$number")
        else -> null
    }
}.distinctBy { it.name }

@Composable
private fun rememberWatchPages(section: SportsSection<SportsMatchDetail>, members: List<SportsCenterRow>): List<WatchPage> {
    val detail = section.data ?: return emptyList()
    if (section.offline || section.stale) return emptyList()
    val pages = remember(detail) { detail.watchPages() }
    if (pages.isNotEmpty() || members.size < 2 || section.loading) return pages
    val peers = members.drop(1).filter { it.source.canLoadMatch && !it.source.matches.offline && !it.source.matches.stale }
    val otherPages by produceState(emptyList<WatchPage>(), detail.match.id, peers.map { it.key }) {
        value = withContext(Dispatchers.IO) {
            peers.flatMap { row ->
                try {
                    val api = IdjApp.instance.plugins.sports(row.source.pluginId)
                    api.ensureReady()
                    api.matchDetail(row.match.id, row.match.leagueId).watchPages()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
            }.distinctBy { it.name }
        }
    }
    return otherPages
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExternalWatching(pages: List<WatchPage>) {
    val context = LocalContext.current
    val handler = LocalUriHandler.current
    HorizontalDivider(Modifier.padding(top = 10.dp), color = Rule, thickness = .5.dp)
    FlowRow(Modifier.fillMaxWidth().padding(start = 8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Text("外部观看", Modifier.padding(end = 8.dp), color = Sand, style = TimeStyle)
        pages.forEach { page ->
            SportsAction("${page.name} ↗") {
                try {
                    handler.openUri(page.url)
                } catch (_: IllegalArgumentException) {
                    Toast.makeText(context, "未找到可打开观赛页的应用", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

@Composable
internal fun SportsMatchStateScreen(
    selection: SportsCluster?,
    state: SportsMatchState, pluginId: String, sourceName: String, leagueId: String?,
    onBack: () -> Unit, onRetry: () -> Unit, onPlayLine: (String, String, String) -> Unit,
    onOpenTeam: (String, String, String?) -> Unit, onOpenPlayer: (String, String, String?, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
) {
    val section = state.detail
    val detail = section.data
    val match = (detail?.match ?: state.fallback ?: selection?.primary?.match)?.forDisplay()
    val league = match?.leagueId ?: leagueId
    val articles = detail?.news.orEmpty().forLeague(league)
    val replay = match != null && !match.isLive && (match.hasReplay || match.lines.any { it.kind == "replay" })
    val periods = remember(detail) { detail?.periodTable().orEmpty() }
    val stats = remember(detail) { detail?.statTable().orEmpty() }
    val blocks = remember(detail) {
        detail?.blocks.orEmpty().filter { block ->
            if (block.type == "divider") SportsBlockRegistry.rendererFor(block) != null
            else block.type != "periodScores" && block.type != "watchPage" && block.hasContent()
        }.dropWhile { it.type == "divider" }.dropLastWhile { it.type == "divider" }
    }
    val events = remember(detail) { detail?.events.orEmpty().mapNotNull { event ->
        val title = firstString(event, "title", "event", "name", "type") ?: return@mapNotNull null
        val time = firstString(event, "minute", "time", "period", "clock")
        val team = event.optJSONObject("team")?.let { firstString(it, "name") } ?: firstString(event, "team")
        val player = event.optJSONObject("player")?.let { firstString(it, "name") } ?: firstString(event, "player")
        MatchEvent(time, title, listOfNotNull(team, player).distinct().joinToString(" · "))
    } }
    val tabs = buildList {
        if (periods.isNotEmpty() || stats.isNotEmpty()) add("数据")
        if (events.isNotEmpty()) add("事件")
        if (!detail?.homeRoster.isNullOrEmpty() || !detail?.awayRoster.isNullOrEmpty()) add("阵容")
        if (articles.isNotEmpty()) add("资讯")
        if (blocks.isNotEmpty()) add("更多")
    }
    SportsPage(if (replay) "录像详情" else "比赛详情", onBack, onRetry, section.loading && match != null) {
        if (match == null) {
            SportsDetailState("比赛详情", section.error, onRetry)
            return@SportsPage
        }
        SportsPanes(tabs) { active, list, controls ->
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
                item(key = "match") {
                    MatchHeader(match, pluginId, sourceName, league, state, selection, onPlayLine, onRetry) { onOpenTeam(pluginId, it, league) }
                    SportsSectionNotice(sourceName, section, onRetry = onRetry)
                }
                controls()
                if (detail == null) return@LazyColumn
                when (active) {
                    "数据" -> {
                        if (periods.isNotEmpty()) item {
                            SectionTitle("分节比分")
                            PeriodTable(match, periods)
                        }
                        if (stats.isNotEmpty()) item {
                            SectionTitle("技术统计")
                        }
                        items(stats) { Comparison(it, teamTint(match.home), teamTint(match.away)) }
                    }
                    "事件" -> itemsIndexed(events) { index, event -> EventRow(event, index == events.lastIndex) }
                    "阵容" -> listOf(detail.homeRoster, detail.awayRoster).forEachIndexed { index, roster ->
                        if (roster.isNotEmpty()) {
                            val side = if (index == 0) match.homeSide else match.awaySide
                            item { SectionTitle(side?.name ?: if (index == 0) match.home.ifBlank { "主队" } else match.away.ifBlank { "客队" }) }
                            items(roster.uniquePlayers()) { player ->
                                RosterRow(player, state.canOpenPlayer) { onOpenPlayer(pluginId, player.id, side?.id, league) }
                            }
                        }
                    }
                    "资讯" -> items(articles, key = { "article:${it.id}" }) { article -> NewsRow(article, pluginId, league, onOpenNews) }
                    "更多" -> profileBlocks(blocks, null)
                }
            }
        }
    }
}

@Composable
private fun MatchHeader(match: SportsMatch, pluginId: String, sourceName: String, league: String?, state: SportsMatchState, selection: SportsCluster?,
    play: (String, String, String) -> Unit, retry: () -> Unit, open: (String) -> Unit) {
    val section = state.detail
    var choosing by rememberSaveable(match.id) { mutableStateOf(false) }
    val source = SportsHomeSource(pluginId, sourceName, SportsSection(), SportsSection(loading = section.loading,
        offline = section.offline, stale = section.stale, error = section.error), activeLeagueId = league, canPlay = state.canPlay,
        scheduleDate = state.scheduleDate ?: selection?.primary?.source?.scheduleDate)
    val primary = SportsCenterRow(source, match.copy(leagueId = league))
    val choices = if (state.canPlay && !state.offline) match.availablePlaybackLines().map(primary::choice) else emptyList()
    val members = listOf(primary) + selection?.members.orEmpty().filterNot { it.source.pluginId == pluginId }
    val pages = rememberWatchPages(section, members)
    val game = SportsCluster(primary, members)
    val merged = members.size > 1
    val sharedAction = rememberHomeActions(rememberSportsTime(), rememberGamePlayback(play))
    val action = when {
        merged && game.playableRows.isNotEmpty() -> sharedAction(game)
        choices.isNotEmpty() -> HomeGameAction(choices.first().line.playLabel, Icons.Rounded.PlayArrow, false) {
            if (choices.size == 1) choices.single().open(play) else choosing = true
        }
        match.phase == SportsPhase.UPCOMING && league != null -> sharedAction(game)
        else -> null
    }
    Column(Modifier.padding(horizontal = Gutter).padding(bottom = 16.dp).fillMaxWidth().sportsPanel()
        .teamWash(match.home, match.away).padding(horizontal = 8.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        val info = listOfNotNull(if (merged) "${members.size} 个来源" else sourceName, match.leagueName, match.round, match.recordedDay()?.toString()).distinct()
        Text(info.joinToString(" · "), Modifier.padding(bottom = 18.dp), color = Sand, style = TimeStyle, textAlign = TextAlign.Center)
        SportsDuel(match, ticket = false, info = "", action = action,
            teamLink = { side -> teamAction(side?.id, state.canOpenTeam, open) },
            follow = { side ->
                side?.id?.takeIf(String::isNotBlank)?.let { TeamFollow(SportsEntityKey(pluginId, it, league), side.name) }
            })
        match.venue?.let { Text(it, Modifier.padding(top = 8.dp), color = Sand, style = TimeStyle, textAlign = TextAlign.Center) }
        if (pages.isNotEmpty()) ExternalWatching(pages)
        if (pages.isEmpty() && action == null && !section.loading && section.error == null && state.canPlay && !state.offline &&
            (match.isLive || match.phase == SportsPhase.FINISHED && match.hasReplay)) {
            HorizontalDivider(Modifier.padding(top = 10.dp), color = Rule, thickness = .5.dp)
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (match.isLive) "暂无可用直播线路" else "暂无可用回放线路", Modifier.weight(1f), style = TimeStyle, color = Sand)
                SportsAction("重试", retry)
            }
        }
    }
    if (choosing) SportsChoiceDialog(match, choices, { choosing = false }, play,
        error = if (section.loading) null else "暂无可用线路", retry = retry)
}

@Composable
private fun PeriodTable(match: SportsMatch, scores: List<PeriodScore>) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Gutter)) {
        val scale = LocalDensity.current.fontScale
        val teamWidth = maxOf(maxWidth * .24f, 72.dp * scale)
        val cell = maxOf((maxWidth - teamWidth) / scores.size, 51.dp * scale)
        val width = teamWidth + cell * scores.size
        Column(Modifier.horizontalScroll(rememberScrollState()).width(width)) {
            @Composable fun Line(label: String, tint: Color?, value: (PeriodScore) -> String) {
                val head = tint == null
                if (!head) HorizontalDivider(color = Rule, thickness = .5.dp)
                Row(Modifier.padding(vertical = if (head) 8.dp else 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.width(teamWidth).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (tint != null) Spacer(Modifier.padding(end = 6.dp).size(3.dp, 12.dp).background(tint))
                        Text(label, style = IdjType.action, color = if (head) Sand else Ivory)
                    }
                    scores.forEach { period ->
                        Text(value(period), Modifier.width(cell), style = if (head) TimeStyle else TeamNameStyle,
                            color = if (head) Sand else Ivory, textAlign = TextAlign.Center)
                    }
                }
            }
            Line("球队", null) { it.label }
            Line(match.homeSide?.shortName ?: match.home.ifBlank { "主队" }, teamTint(match.home)) { it.home }
            Line(match.awaySide?.shortName ?: match.away.ifBlank { "客队" }, teamTint(match.away)) { it.away }
        }
    }
}

@Composable
private fun Comparison(stat: PeriodScore, homeColor: Color, awayColor: Color) {
    Column(Modifier.padding(horizontal = Gutter).padding(bottom = 18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stat.home, Modifier.weight(1f), style = TeamNameStyle)
            Text(stat.label, Modifier.weight(1.4f), textAlign = TextAlign.Center, color = Sand, style = IdjType.action)
            Text(stat.away, Modifier.weight(1f), textAlign = TextAlign.End, style = TeamNameStyle)
        }
        fun number(value: String) = value.removeSuffix("%").trim().toFloatOrNull()?.takeIf { it.isFinite() && it >= 0 }
        val home = number(stat.home) ?: return@Column
        val away = number(stat.away) ?: return@Column
        if (stat.home.endsWith('%') != stat.away.endsWith('%')) return@Column
        val scale = if (stat.home.endsWith('%')) 100f else maxOf(home, away)
        if (scale <= 0f || maxOf(home, away) > scale) return@Column
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            @Composable fun RowScope.Bar(value: Float, color: Color, align: Alignment) {
                val shape = RoundedCornerShape(3.dp)
                Box(Modifier.weight(1f).height(6.dp).background(Rule, shape), contentAlignment = align) {
                    Spacer(Modifier.fillMaxHeight().fillMaxWidth(value / scale).background(color, shape))
                }
            }
            Bar(home, homeColor, Alignment.CenterEnd)
            Bar(away, awayColor, Alignment.CenterStart)
        }
    }
}

private data class MatchEvent(val time: String?, val title: String, val side: String)

@Composable
private fun EventRow(event: MatchEvent, last: Boolean) {
    val rule = Rule
    val dot = Gold
    Row(Modifier.fillMaxWidth().padding(horizontal = Gutter).padding(vertical = 14.dp)) {
        Text(event.time.orEmpty(), Modifier.fillMaxWidth(.3f).padding(top = 3.dp), color = Sand, style = TimeStyle, textAlign = TextAlign.End)
        Column(Modifier.weight(1f).padding(start = 18.dp).drawBehind {
            drawCircle(dot, 4.dp.toPx(), Offset(0f, 11.dp.toPx()))
            if (!last) drawLine(rule, Offset(0f, 19.dp.toPx()), Offset(0f, size.height + 31.dp.toPx()), 1.dp.toPx())
        }.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(event.title, style = TeamNameStyle)
            if (event.side.isNotEmpty()) Text(event.side, color = Sand, style = TimeStyle)
        }
    }
}
