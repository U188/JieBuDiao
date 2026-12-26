package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

@Composable
fun SportsStateDestinationScreen(
    pluginId: String,
    leagueId: String?,
    matchId: String?,
    onBack: () -> Unit,
    onPlayLine: (String, String, String) -> Unit,
    onOpenMatch: (String, String, String?) -> Unit,
    onOpenTeam: (String, String, String?) -> Unit,
    onOpenPlayer: (String, String, String?, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
    initialTab: String = "matches",
) {
    val app = IdjApp.instance
    val context = LocalContext.current
    val source = app.plugins.plugins.firstOrNull {
        it.id == pluginId && it.type == "sports" && (!it.adult || app.cms.adultUnlocked)
    }
    if (source == null || !source.enabled) {
        SportsPage(if (matchId != null) "比赛详情" else "赛事", onBack) {
            SportsNotice(if (source == null) "赛事来源不可用" else "赛事插件尚未启用")
        }
        return
    }
    val vm: SportsViewModel = viewModel(key = "sports-destination-$pluginId-${source.version}-${source.entryHash}-${leagueId.orEmpty()}-${matchId.orEmpty()}") {
        SportsViewModel(app.plugins, context.applicationContext)
    }
    val league by vm.league.collectAsState()
    val match by vm.match.collectAsState()
    LifecycleResumeEffect(vm) {
        if (matchId == null && leagueId != null) vm.openLeague(pluginId, leagueId, initialTab)
        if (matchId != null) vm.openMatch(pluginId, matchId, leagueId)
        vm.setDetailVisible(true, pluginId, leagueId, matchId)
        onPauseOrDispose { vm.setDetailVisible(false) }
    }
    if (matchId != null) {
        SportsMatchStateScreen(
            state = match,
            pluginId = pluginId,
            sourceName = source.name,
            onOpenTeam = onOpenTeam,
            leagueId = leagueId,
            onBack = onBack,
            onRetry = { vm.loadMatch(pluginId, matchId, leagueId) },
            onPlayLine = onPlayLine,
            onOpenPlayer = onOpenPlayer,
            onOpenNews = onOpenNews,
        )
    } else if (leagueId != null) {
        SportsLeagueStateScreen(
            state = league,
            pluginId = pluginId,
            leagueId = leagueId,
            sourceName = source.name,
            onBack = onBack,
            onRetry = { vm.loadLeague(pluginId, leagueId, true) },
            onPlayLine = onPlayLine,
            onOpenMatch = onOpenMatch,
            onOpenTeam = onOpenTeam,
            onOpenNews = onOpenNews,
            onSelectTab = vm::loadLeagueTab,
            onSetDate = vm::setLeagueDate,
            onSetFilter = vm::setLeagueFilter,
        )
    } else {
        LoadingOrErrorPage("赛事地址无效", null, onBack)
    }
}

@Composable
private fun SportsLeagueStateScreen(
    state: SportsLeagueState?,
    pluginId: String,
    leagueId: String,
    sourceName: String,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlayLine: (String, String, String) -> Unit,
    onOpenMatch: (String, String, String?) -> Unit,
    onOpenTeam: (String, String, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
    onSelectTab: (String) -> Unit,
    onSetDate: (String) -> Unit,
    onSetFilter: (String) -> Unit,
) {
    val league = state?.league
    val active = state?.activeTab ?: "matches"
    val tabs = (listOf("matches") + league?.tabs.orEmpty() + active).distinct().filter { it in listOf("matches", "teams", "standings", "news") }
    val refresh = if (active == "matches") onRetry else ({ onSelectTab(active) })
    val title = when (active) {
        "matches" -> "全部赛程"
        "standings" -> "完整榜"
        "teams" -> "球队列表"
        else -> tabLabel(active)
    }
    SportsPage(listOfNotNull(league?.shortName?.takeIf { active != "matches" }, title).joinToString(" · "), onBack, refresh, actions = {
        if (tabs.size > 1) SportsMenu(active, tabs.associateWith(::tabLabel), onSelectTab)
    }) {
        if (state == null) {
            SportsNotice("正在加载…", loading = true)
            return@SportsPage
        }
        if (active == "matches") {
            val source = SportsHomeSource(pluginId, sourceName, SportsSection(data = listOfNotNull(league)),
                state.matches, canPlay = state.canPlay, canLoadMatch = state.canLoadMatch, activeLeagueId = league?.id)
            ScheduleBody(listOf(source), state.selectedDate, state.statusFilter, state.matches.loading,
                onSetDate, onSetFilter, onRetry, onOpenMatch, onPlayLine)
            return@SportsPage
        }
        val section = when (active) {
            "teams" -> state.teams
            "standings" -> state.standings
            else -> state.news
        }
        if (section.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold, trackColor = Rule)
        SportsSectionNotice(sourceName, section, onRetry = refresh)
        val showEmpty = !section.loading && section.error == null
        when (active) {
            "standings" -> {
                val groups = state.standings.data?.groups.orEmpty().orderedGroups()
                if (league != null && groups.isNotEmpty()) {
                    RankingTable(SportsRanking(pluginId, league.id, state.canOpenTeam, groups), preview = false, onOpenTeam)
                } else if (showEmpty) SportsNotice("暂无排名数据")
            }
            "teams" -> {
                val teams = state.teams.data.orEmpty()
                if (league != null && teams.isNotEmpty()) {
                    ConferenceTeams(teams, state.canOpenTeam) { onOpenTeam(pluginId, it, league.id) }
                } else if (showEmpty) SportsNotice("暂无球队数据")
            }
            "news" -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                val articles = state.news.data?.items.orEmpty().forLeague(leagueId)
                items(articles, key = { it.id }) { news ->
                    NewsRow(news, pluginId, leagueId, onOpenNews)
                    HorizontalDivider(color = Rule, thickness = .5.dp)
                }
                if (showEmpty && articles.isEmpty()) item { SportsNotice("暂无资讯") }
            }
        }
    }
}

@Composable
private fun LoadingOrErrorPage(title: String, error: String?, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        TextButton(onClick = onBack) { Text("返回") }
        Text(title, color = IdjThemeColors.text, fontSize = 22.sp)
        error?.let { Text(it, color = IdjThemeColors.danger, modifier = Modifier.padding(top = 12.dp)) }
    }
}

private fun tabLabel(tab: String): String = when (tab) {
    "matches" -> "赛程"
    "standings" -> "排名"
    "teams" -> "球队"
    "news" -> "资讯"
    else -> tab
}
