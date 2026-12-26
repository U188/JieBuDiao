package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsMatchDetail
import com.iduanju.jiebudiao.core.plugin.SportsSide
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

@Composable
internal fun SportsMatchStateScreen(
    state: SportsMatchState, pluginId: String, sourceName: String, leagueId: String?,
    onBack: () -> Unit, onRetry: () -> Unit, onPlayLine: (String, String, String) -> Unit,
    onOpenTeam: (String, String, String?) -> Unit, onOpenPlayer: (String, String, String?, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
) {
    val section = state.detail
    val detail = section.data
    val match = (detail?.match ?: state.fallback)?.forDisplay()
    val league = match?.leagueId ?: leagueId
    val articles = detail?.news.orEmpty().forLeague(league)
    val replay = match != null && !match.isLive && (match.hasReplay || match.lines.any { it.kind == "replay" })
    val periods = remember(detail) { detail?.periodTable().orEmpty() }
    val stats = remember(detail) { detail?.statTable().orEmpty() }
    val blocks = detail?.blocks.orEmpty().filter { it.type != "periodScores" && SportsBlockRegistry.rendererFor(it) != null }
    val tabs = buildList {
        if (periods.isNotEmpty() || stats.isNotEmpty()) add("数据")
        if (!detail?.events.isNullOrEmpty()) add("事件")
        if (!detail?.homeRoster.isNullOrEmpty() || !detail?.awayRoster.isNullOrEmpty()) add("阵容")
        if (articles.isNotEmpty()) add("资讯")
        if (blocks.isNotEmpty()) add("更多")
    }
    var selected by rememberSaveable { mutableStateOf("") }
    val active = selected.takeIf { it in tabs } ?: tabs.firstOrNull()
    SportsPage(if (replay) "录像详情" else "比赛详情", onBack, onRetry.takeUnless { section.loading }) {
        if (section.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold, trackColor = Rule)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (section.error != null) item {
                val cache = section.fetchedAtMs?.let { "\n缓存更新于 ${sportsUpdateTime(it)}" }.orEmpty()
                SportsNotice(section.error + cache, onAction = onRetry)
            }
            if (match == null) {
                if (section.error == null) item { SportsNotice("正在加载比赛…", loading = true) }
                return@LazyColumn
            }
            item {
                MatchHeader(match, pluginId, league, state.canOpenTeam) { onOpenTeam(pluginId, it, league) }
                MatchPlayback(match, pluginId, sourceName, state, onPlayLine, onRetry)
            }
            if (detail == null || active == null) return@LazyColumn
            if (tabs.size > 1) item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = Gutter)) {
                    tabs.forEach { tab ->
                        Column(Modifier.clickable(role = Role.Tab) { selected = tab }.width(IntrinsicSize.Max)) {
                            Text(tab, Modifier.padding(horizontal = 14.dp, vertical = 14.dp), fontWeight = FontWeight.Bold,
                                color = if (tab == active) Gold else Sand, fontSize = 15.sp)
                            HorizontalDivider(color = if (tab == active) Gold else Rule, thickness = 2.dp)
                        }
                    }
                }
            }
            when (active) {
                "数据" -> {
                    if (periods.isNotEmpty()) item {
                        SectionTitle("分节比分")
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Gutter)) {
                            ScoreColumn("球队", match.homeSide?.shortName ?: match.home, match.awaySide?.shortName ?: match.away)
                            periods.forEach { ScoreColumn(it.label, it.home, it.away) }
                        }
                    }
                    if (stats.isNotEmpty()) item { SectionTitle("技术统计") }
                    items(stats) { stat ->
                        Row(Modifier.padding(horizontal = Gutter, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stat.home, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            Text(stat.label, Modifier.weight(1.4f), textAlign = TextAlign.Center, color = Sand, fontSize = 13.sp)
                            Text(stat.away, Modifier.weight(1f), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                "事件" -> {
                    item { SectionTitle("比赛事件") }
                    items(detail.events) { event ->
                        val time = firstString(event, "minute", "time", "period", "clock")
                        val title = firstString(event, "title", "event", "name", "type")
                        val side = event.optJSONObject("team")?.let { firstString(it, "name") } ?: firstString(event, "player")
                        Row(Modifier.padding(horizontal = Gutter, vertical = 10.dp)) {
                            Text(time ?: "•", Modifier.padding(end = 16.dp), color = Gold, fontSize = 13.sp)
                            Text(listOfNotNull(title, side).joinToString(" · "))
                        }
                    }
                }
                "阵容" -> {
                    listOf(detail.homeRoster, detail.awayRoster).forEachIndexed { index, roster ->
                        if (roster.isEmpty()) return@forEachIndexed
                        val side = if (index == 0) match.homeSide else match.awaySide
                        item { SectionTitle(side?.name ?: if (index == 0) match.home.ifBlank { "主队" } else match.away.ifBlank { "客队" }) }
                        items(roster.uniquePlayers()) { player ->
                            RosterRow(player, state.canOpenPlayer) {
                                onOpenPlayer(pluginId, player.id, side?.id, league)
                            }
                        }
                    }
                }
                "资讯" -> {
                    item { SectionTitle("相关资讯") }
                    items(articles, key = { "article:${it.id}" }) { article ->
                        NewsRow(article, pluginId, league, onOpenNews)
                        HorizontalDivider(color = Rule, thickness = .5.dp)
                    }
                }
                "更多" -> items(blocks) { SportsBlockContent(it, Modifier.padding(Gutter)) }
            }
        }
    }
}

@Composable
private fun ScoreColumn(label: String, home: String, away: String) {
    Column(Modifier.widthIn(min = 46.dp).padding(vertical = 8.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = Sand, fontSize = 12.sp)
        Text(home, Modifier.padding(vertical = 6.dp), fontWeight = FontWeight.SemiBold)
        Text(away, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MatchHeader(match: SportsMatch, pluginId: String, leagueId: String?, canOpen: Boolean, open: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { SportsFollowStore(context) }
    var followed by remember(store) { mutableStateOf(store.followedKeys()) }
    val upcoming = match.phase == SportsPhase.UPCOMING || match.isLive && match.kickoffMs > System.currentTimeMillis()
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Gold.copy(alpha = .13f), Ink)))
        .padding(horizontal = Gutter, vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val info = listOfNotNull(match.leagueName, match.round, match.recordedDay()?.toString()).distinct()
        if (info.isNotEmpty()) Text(info.joinToString(" · "), color = Sand, fontSize = 13.sp, textAlign = TextAlign.Center)
        if (match.home.isBlank() || match.away.isBlank()) {
            Text(match.title, Modifier.padding(top = 14.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            @Composable fun Team(side: SportsSide?, name: String) {
                val team = side?.id?.takeIf(String::isNotBlank)?.let { SportsEntityKey(pluginId, it, leagueId) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.fillMaxWidth().clickable(enabled = canOpen && team != null) { side?.id?.let(open) }
                        .heightIn(min = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        if (side?.logo != null) AsyncImage(side.logo, null, Modifier.size(54.dp))
                        Text(name, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    if (team != null) SportsAction(if (followed.follows(team)) "已关注" else "+ 关注") {
                        store.toggle(team)
                        followed = store.followedKeys()
                        SportsReminderScheduler(context).rescheduleStored()
                    }
                }
            }
            Team(match.homeSide, match.home)
            Column(Modifier.weight(1.2f), horizontalAlignment = Alignment.CenterHorizontally) {
                val center = if (upcoming) match.nbaTime else match.nbaScore
                Text(center ?: "VS", color = Gold, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(if (match.isLive) match.period ?: match.phase.label else match.phase.label,
                    color = Sand, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            Team(match.awaySide, match.away)
        }
        match.venue?.let { Text(it, color = Sand, fontSize = 13.sp) }
    }
}

@Composable
private fun MatchPlayback(match: SportsMatch, pluginId: String, sourceName: String, state: SportsMatchState,
    play: (String, String, String) -> Unit, retry: () -> Unit) {
    var choosing by remember(match.id) { mutableStateOf(false) }
    val choices = if (state.canPlay) match.availablePlaybackLines().map { SportsChoice(pluginId, match.id, it, sourceName) } else emptyList()
    if (choices.isEmpty()) {
        if (state.detail.loading || state.detail.error != null) return
        when {
            match.phase == SportsPhase.UPCOMING || match.isLive && match.kickoffMs > System.currentTimeMillis() ->
                SportsNotice("比赛尚未开始", action = "刷新赛况", onAction = retry)
            match.phase == SportsPhase.CANCELLED || match.phase == SportsPhase.POSTPONED -> Unit
            !state.canPlay -> SportsNotice("当前来源暂不支持播放")
            else -> SportsNotice("暂无可用线路", onAction = retry)
        }
        return
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 6.dp).background(Gold, RoundedCornerShape(12.dp))
        .clickable(role = Role.Button) {
            if (choices.size == 1) play(pluginId, match.id, choices.single().line.id) else choosing = true
        }.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Text("▶  ${choices.first().line.playLabel}", fontWeight = FontWeight.Bold, color = Ink)
    }
    if (choosing) SportsChoiceDialog(match, choices, { choosing = false }, play)
}
