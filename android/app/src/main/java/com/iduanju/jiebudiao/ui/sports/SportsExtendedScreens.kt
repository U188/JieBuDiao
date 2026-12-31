package com.iduanju.jiebudiao.ui.sports

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.SportsNewsPage

@Composable
internal fun SportsStateDestinationScreen(
    pluginId: String,
    leagueId: String?,
    matchId: String?,
    onBack: () -> Unit,
    onPlayLine: (String, String, String) -> Unit,
    onOpenMatch: (SportsCluster, String) -> Unit,
    onOpenTeam: (String, String, String?) -> Unit,
    onOpenPlayer: (String, String, String?, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
    initialTab: String = "matches",
    initialDate: String? = null,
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
        SportsViewModel(app.plugins, context.applicationContext, initialDate = initialDate)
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
            selection = viewModel<SportsFixtureSelection>().current(pluginId, matchId, leagueId),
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
        SportsPage("赛事", onBack) { SportsNotice("赛事地址无效") }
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
    onOpenMatch: (SportsCluster, String) -> Unit,
    onOpenTeam: (String, String, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
    onSelectTab: (String, Int) -> Unit,
    onSetDate: (String) -> Unit,
    onSetFilter: (String) -> Unit,
) {
    if (state == null) {
        SportsPage("赛事", onBack) { SportsNotice("正在加载…", loading = true) }
        return
    }
    val league = state.league
    val active = state.activeTab
    val titles = mapOf("matches" to "全部赛程", "standings" to "完整榜单", "teams" to "球队列表", "news" to "赛事资讯")
    val available = titles.filterKeys { it == "matches" || it in league?.tabs.orEmpty() }
    var history by rememberSaveable(pluginId, leagueId) { mutableStateOf(listOf(active)) }
    var direction by remember { mutableIntStateOf(0) }
    val positions = rememberSaveableStateHolder()
    fun navigate(tab: String) {
        val index = history.indexOf(tab)
        direction = if (index < 0) 1 else -1
        history = if (index < 0) history + tab else history.take(index + 1)
        onSelectTab(tab, 1)
    }
    fun back() {
        if (history.size > 1) navigate(history[history.lastIndex - 1]) else onBack()
    }
    BackHandler(enabled = history.size > 1, onBack = ::back)
    val sections = SportsSections(league?.shortName ?: "赛事", active, available, direction, ::navigate)
    positions.SaveableStateProvider(active) {
        if (active == "matches") {
            val source = SportsHomeSource(pluginId, sourceName, SportsSection(data = listOfNotNull(league)),
                state.matches, canPlay = state.canPlay, canLoadMatch = state.canLoadMatch, activeLeagueId = leagueId,
                scheduleDate = state.selectedDate)
            ScheduleBody(listOf(source), state.selectedDate, state.statusFilter, state.matches.loading,
                onSetDate, onSetFilter, onRetry, onOpenMatch, onPlayLine, ::back, sections)
            return@SaveableStateProvider
        }
        val title = listOfNotNull(league?.shortName, titles[active]).joinToString(" · ")
        if (active == "news") {
            val feed = BulletinSource(pluginId, sourceName, leagueId, state.news, state.newsRequestPage) { onSelectTab("news", it) }
            SportsBulletin(title, listOf(feed), ::back, onOpenNews, sections)
            return@SaveableStateProvider
        }
        val section = if (active == "teams") state.teams else state.standings
        val refresh = { if (!section.loading) onSelectTab(active, 1) }
        SportsPage(title, ::back, refresh, section.loading && section.data != null, sections) {
            SportsSectionNotice(sourceName, section, onRetry = refresh)
            if (section.loading && section.data == null) {
                LazyColumn { item { SportsPlaceholder(title) } }
                return@SportsPage
            }
            val showEmpty = section.error == null
            when (active) {
                "standings" -> {
                    val groups = state.standings.data?.groups.orEmpty().orderedGroups()
                    if (groups.isNotEmpty()) RankingTable(SportsRanking(pluginId, leagueId, state.canOpenTeam, groups), false, onOpenTeam)
                    else if (showEmpty) EmptyLeagueSection("暂无排名数据", refresh)
                }
                "teams" -> {
                    val teams = state.teams.data.orEmpty()
                    if (teams.isNotEmpty()) ConferenceTeams(teams, state.canOpenTeam) { onOpenTeam(pluginId, it, leagueId) }
                    else if (showEmpty) EmptyLeagueSection("暂无球队数据", refresh)
                }
            }
        }
    }
}

@Composable
private fun EmptyLeagueSection(label: String, refresh: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) { item { SportsNotice(label, action = "刷新", onAction = refresh) } }
}

private data class BulletinSource(val plugin: String, val name: String, val league: String,
    val news: SportsSection<SportsNewsPage>, val requested: Int, val load: (Int) -> Unit)

@Composable
internal fun SportsMultiNewsScreen(leagueIds: Map<String, String>, onBack: () -> Unit,
    onOpenNews: (String, String, String?) -> Unit) {
    val app = IdjApp.instance
    val context = LocalContext.current.applicationContext
    val sources = app.plugins.plugins.filter { it.type == "sports" && it.enabled && it.id in leagueIds && (!it.adult || app.cms.adultUnlocked) }
    if (sources.isEmpty()) {
        SportsPage("赛事资讯", onBack) { SportsNotice("赛事来源不可用") }
        return
    }
    var leagueName: String? = null
    val feeds = sources.map { source ->
        val league = leagueIds.getValue(source.id)
        val identity = "bulletin:${source.id}:${source.version}:${source.entryHash}:$league"
        key(identity) {
            val model = viewModel<SportsViewModel>(key = identity) { SportsViewModel(app.plugins, context) }
            val state by model.league.collectAsState()
            LifecycleResumeEffect(model) {
                model.openLeague(source.id, league, "news")
                onPauseOrDispose { }
            }
            if (leagueName == null) leagueName = state?.league?.shortName
            BulletinSource(source.id, source.name, league, state?.news ?: SportsSection(loading = true),
                state?.newsRequestPage ?: 1) { model.loadLeagueTab("news", it) }
        }
    }
    SportsBulletin(listOfNotNull(leagueName, "赛事资讯").joinToString(" · "), feeds, onBack, onOpenNews)
}

@Composable
private fun SportsBulletin(title: String, feeds: List<BulletinSource>, back: () -> Unit,
    open: (String, String, String?) -> Unit, sections: SportsSections? = null) {
    val articles = remember(feeds.map { Triple(it.plugin, it.league, it.news.data) }) {
        feeds.flatMapIndexed { index, feed -> feed.news.data?.items.orEmpty().forLeague(feed.league).map { index to it } }
            .distinctBy { it.first to it.second.id }.sortedByDescending { it.second.publishedAt }
    }
    val sources = remember(articles) { articles.mapNotNull { it.second.source?.takeIf(String::isNotBlank) }.distinct().sorted() }
    var selected by rememberSaveable { mutableStateOf("") }
    val active = selected.takeIf { sources.size > 1 && it in sources }.orEmpty()
    val visible = if (active.isEmpty()) articles else articles.filter { it.second.source == active }
    val list = rememberLazyListState()
    val busy = feeds.any { it.news.loading }
    fun refresh() { if (!busy) feeds.forEach { it.load(1) } }
    SportsPage(title, back, ::refresh, feeds.any { it.news.loading && it.requested == 1 && it.news.data != null }, sections) {
        if (sources.size > 1) SportsTabs(mapOf("" to "全部") + sources.associateWith { it }, active) {
            selected = it
            list.requestScrollToItem(0)
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
            if (busy && articles.isEmpty()) item { SportsPlaceholder(title) }
            feeds.filter { it.requested == 1 }.forEach { feed ->
                item(key = "status:${feed.plugin}") { SportsSectionNotice(feed.name, feed.news) { feed.load(1) } }
            }
            itemsIndexed(visible, key = { _, row -> "story:${feeds[row.first].plugin}:${row.second.id}" }) { index, row ->
                val feed = feeds[row.first]
                NewsRow(row.second, feed.plugin, feed.league, open, lead = index == 0)
            }
            feeds.forEach { feed ->
                val page = feed.news.data
                val prefix = if (feeds.size > 1) "${feed.name} · " else ""
                item(key = "more:${feed.plugin}") {
                    when {
                        feed.news.loading && feed.requested > 1 -> SportsNotice("${prefix}加载资讯中…", loading = true)
                        feed.news.error != null && feed.requested > 1 -> SportsNotice("${prefix}下一页加载失败") { feed.load(feed.requested) }
                        !feed.news.loading && feed.news.error == null && page?.hasMore == true ->
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                SportsAction("${prefix}加载更多") { feed.load(page.page + 1) }
                            }
                    }
                }
            }
            if (!busy && articles.isEmpty() && feeds.none { it.news.error != null || it.news.data?.hasMore == true }) {
                item { SportsNotice("暂无资讯", action = "刷新", onAction = ::refresh) }
            }
        }
    }
}
