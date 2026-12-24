package com.iduanju.jiebudiao.ui.sports

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.PluginException
import com.iduanju.jiebudiao.core.plugin.PluginSports
import com.iduanju.jiebudiao.core.plugin.SportsBlock
import com.iduanju.jiebudiao.core.plugin.SportsLine
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsNews
import com.iduanju.jiebudiao.core.plugin.SportsNewsPage
import com.iduanju.jiebudiao.core.plugin.SportsPlayerDetail
import com.iduanju.jiebudiao.core.plugin.SportsSide
import com.iduanju.jiebudiao.core.plugin.SportsStandings
import com.iduanju.jiebudiao.core.plugin.SportsTeamDetail
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private data class SportsEntityState<T>(
    val loading: Boolean = false,
    val value: T? = null,
    val error: String? = null,
)

private class SportsEntityViewModel(private val store: PluginStore) : ViewModel() {
    private val _team = MutableStateFlow(SportsEntityState<SportsTeamDetail>())
    val team: StateFlow<SportsEntityState<SportsTeamDetail>> = _team.asStateFlow()
    private val _player = MutableStateFlow(SportsEntityState<SportsPlayerDetail>())
    val player: StateFlow<SportsEntityState<SportsPlayerDetail>> = _player.asStateFlow()
    private val _news = MutableStateFlow(SportsEntityState<SportsNews>())
    val news: StateFlow<SportsEntityState<SportsNews>> = _news.asStateFlow()

    private fun provider(pluginId: String): PluginSports {
        val installed = store.plugins.firstOrNull { it.id == pluginId && it.enabled && it.type == "sports" }
            ?: throw PluginException("E_UNSUPPORTED", "赛事插件未安装、未启用或已锁定")
        return store.sports(installed.id)
    }

    fun loadTeam(pluginId: String, teamId: String, leagueId: String?) {
        _team.value = SportsEntityState(loading = true)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val provider = provider(pluginId)
                    provider.leagues()
                    if (!provider.supports("team")) throw PluginException("E_UNSUPPORTED", "此赛事来源不支持球队详情")
                    provider.team(teamId, leagueId)
                }
            }
            _team.value = result.fold(
                { SportsEntityState(value = it) },
                { SportsEntityState(error = it.message ?: "球队详情加载失败") },
            )
        }
    }

    fun loadPlayer(pluginId: String, playerId: String, teamId: String?, leagueId: String?) {
        _player.value = SportsEntityState(loading = true)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val provider = provider(pluginId)
                    provider.leagues()
                    if (!provider.supports("player")) throw PluginException("E_UNSUPPORTED", "此赛事来源不支持球员详情")
                    provider.player(playerId, teamId, leagueId)
                }
            }
            _player.value = result.fold(
                { SportsEntityState(value = it) },
                { SportsEntityState(error = it.message ?: "球员详情加载失败") },
            )
        }
    }

    fun loadNews(pluginId: String, newsId: String, leagueId: String?) {
        _news.value = SportsEntityState(loading = true)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val provider = provider(pluginId)
                    provider.leagues()
                    if (!provider.supports("news")) throw PluginException("E_UNSUPPORTED", "此赛事来源不支持资讯")
                    val page = provider.news(leagueId)
                    if (provider.supports("newsDetail")) {
                        val item = page.items.firstOrNull { it.id == newsId }
                        val blocks = provider.newsDetail(newsId)
                        return@runCatching item?.copy(blocks = blocks)
                            ?: SportsNews(
                                id = newsId,
                                title = newsId,
                                leagueId = leagueId,
                                detailId = newsId,
                                blocks = blocks,
                            )
                    }
                    page.items.firstOrNull { it.id == newsId }
                        ?: throw PluginException("E_NOT_FOUND", "资讯不存在或已下线")
                }
            }
            _news.value = result.fold(
                { SportsEntityState(value = it) },
                { SportsEntityState(error = it.message ?: "资讯加载失败") },
            )
        }
    }
}

@Composable
fun SportsStateDestinationScreen(
    pluginId: String,
    leagueId: String?,
    matchId: String?,
    onBack: () -> Unit,
    onPlayLine: (String, String, String) -> Unit = { _, _, _ -> },
    onOpenMatch: (String, String, String?) -> Unit = { _, _, _ -> },
    onOpenTeam: (String, String, String?) -> Unit = { _, _, _ -> },
    onOpenPlayer: (String, String, String?, String?) -> Unit = { _, _, _, _ -> },
    onOpenNews: (String, String, String?) -> Unit = { _, _, _ -> },
    section: String = "matches",
    onOpenLeague: (String, String) -> Unit = { _, _ -> },
    onOpenSection: (String, String, String) -> Unit = { _, _, _ -> },
    homeStateOwner: androidx.lifecycle.ViewModelStoreOwner? = null,
) {
    val app = IdjApp.instance
    val context = LocalContext.current
    val vm: SportsViewModel = viewModel(key = "sports-destination-$pluginId-${leagueId.orEmpty()}-${matchId.orEmpty()}") {
        SportsViewModel(app.plugins, context.applicationContext)
    }
    val league by vm.league.collectAsState()
    val match by vm.match.collectAsState()
    val owner = homeStateOwner ?: checkNotNull(androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current)
    val homeVm: SportsViewModel = viewModel(viewModelStoreOwner = owner, key = "sports-home-state") {
        SportsViewModel(app.plugins, context.applicationContext)
    }
    val home by homeVm.home.collectAsState()
    val requestedSection = section.takeIf { it in setOf("matches", "standings", "teams", "news", "replays") } ?: "matches"
    val canOpenReplays = remember(pluginId) {
        runCatching { app.plugins.sports(pluginId).supports("replays") }.getOrDefault(false)
    }
    val availableSections = sportsLeagueSections(league?.league?.tabs.orEmpty() + if (canOpenReplays) listOf("replays") else emptyList())
    val effectiveSection = requestedSection.takeIf { it in availableSections } ?: "matches"
    LaunchedEffect(pluginId, leagueId, matchId) {
        if (matchId == null && leagueId != null) vm.loadLeague(pluginId, leagueId)
        if (matchId != null) vm.loadMatch(pluginId, matchId, leagueId)
    }
    LaunchedEffect(pluginId, leagueId, requestedSection, league?.league?.id) {
        if (matchId == null && league?.league?.id == leagueId && effectiveSection != league?.activeTab) {
            vm.loadLeagueTab(effectiveSection)
        }
    }
    LaunchedEffect(matchId) { if (matchId == null && home.sources.isEmpty()) homeVm.loadHome() }
    DisposableEffect(vm, pluginId, leagueId, matchId) {
        vm.setDetailVisible(true, pluginId, leagueId, matchId)
        onDispose { vm.setDetailVisible(false) }
    }
    val sourceLabel = remember(pluginId) {
        runCatching { app.plugins.plugins.firstOrNull { it.id == pluginId }?.name?.takeIf(String::isNotBlank) }.getOrNull() ?: "赛事来源"
    }
    val followStore = remember { SportsFollowStore(context) }
    var followTick by remember { mutableIntStateOf(0) }
    val followedKeys = remember(followTick) { followStore.followedKeys() }
    val extraBottom = sportsMiniPlayerExtraInset()

    if (matchId != null) {
        SportsMatchDetailContent(
            state = match,
            pluginId = pluginId,
            sourceLabel = sourceLabel,
            followedKeys = followedKeys,
            onToggleFollow = { key ->
                followStore.toggle(key)
                SportsReminderScheduler(context).rescheduleStored()
                followTick++
            },
            onBack = onBack,
            onRetry = { vm.loadMatch(pluginId, matchId, leagueId) },
            onPlayLine = onPlayLine,
            onOpenTeam = onOpenTeam,
            onOpenPlayer = onOpenPlayer,
            onOpenNews = onOpenNews,
            extraBottom = extraBottom,
        )
    } else {
        val canOpenTeam = remember(pluginId, league?.league) {
            runCatching { app.plugins.sports(pluginId).supports("team") }.getOrDefault(false)
        }
        SportsLeagueContent(
            state = league,
            leagueId = leagueId.orEmpty(),
            pluginId = pluginId,
            sourceLabel = sourceLabel,
            onBack = onBack,
            onRetry = { if (leagueId != null) vm.loadLeague(pluginId, leagueId, true) },
            onSelectTab = { tab -> leagueId?.let { onOpenSection(pluginId, it, tab) } },
            onRetrySection = { tab -> runCatching { vm.loadLeagueTab(tab) } },
            onOpenMatch = onOpenMatch,
            onOpenTeam = onOpenTeam,
            onOpenNews = onOpenNews,
            onLoadMoreReplays = { page -> vm.loadLeagueTab("replays", page) },
            extraBottom = extraBottom,
            section = effectiveSection,
            homeState = home,
            onOpenLeague = onOpenLeague,
            canOpenTeam = canOpenTeam,
            canOpenReplays = canOpenReplays,
        )
    }
}

// MARK: League / standings

@Composable
internal fun SportsLeagueContent(
    state: SportsLeagueState?,
    leagueId: String,
    pluginId: String,
    sourceLabel: String = "赛事来源",
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSelectTab: (String) -> Unit,
    onOpenMatch: (String, String, String?) -> Unit,
    onOpenTeam: (String, String, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
    onLoadMoreReplays: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
    extraBottom: Dp = 0.dp,
    section: String = state?.activeTab ?: "matches",
    homeState: SportsHomeState = SportsHomeState(),
    onOpenLeague: (String, String) -> Unit = { _, _ -> },
    onRetrySection: (String) -> Unit = onSelectTab,
    canOpenTeam: Boolean = false,
    canOpenReplays: Boolean = false,
) {
    val c = IdjThemeColors
    if (state == null) {
        SportsPageContainer(modifier = modifier) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SportsBackBar(onBack = onBack, title = "赛事")
                SportsLoadingRow("正在加载联赛…")
                TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text("重新加载", color = c.accent) }
            }
        }
        return
    }
    val league = state.league
    val tabs = sportsLeagueSections(league?.tabs.orEmpty() + if (canOpenReplays) listOf("replays") else emptyList())
    val activeSection = section.takeIf { it in tabs } ?: "matches"
    val alpha = rememberSportsSectionAlpha(activeSection)
    val listState = rememberLazyListState()
    val effectiveLeagueId = league?.id ?: leagueId
    val currentKey = SportsLeagueKey(pluginId, effectiveLeagueId)
    val pluginLeagues = sportsHomeLeagues(homeState)
    val options = (pluginLeagues + listOfNotNull(league?.let { HomeLeagueOption(currentKey, it) })).distinctBy { it.key }
    val leagueSource = league?.name ?: sourceLabel
    val leagueItems = remember(state.matches.data, state.replays.data, effectiveLeagueId, pluginId, leagueSource) {
        (state.matches.data.orEmpty() + state.replays.data?.items.orEmpty())
            .filter { it.leagueId == effectiveLeagueId }
            .distinctBy { it.id }
            .map { SportsMatchItem(pluginId, leagueSource, it) }
    }
    val dateOptions = remember(leagueItems) {
        buildSportsScheduleEntries(leagueItems).filterIsInstance<SportsScheduleEntry.Header>()
    }
    val dateKeys = remember(dateOptions) { dateOptions.map { it.dayStartMs?.toString() ?: "unknown" } }
    val todayDateKey = sportsDayStartMs(System.currentTimeMillis()).toString()
    var savedDateKey by rememberSaveable(pluginId, effectiveLeagueId) { mutableStateOf<String?>(null) }
    val activeDateKey = when {
        savedDateKey in dateKeys -> savedDateKey
        todayDateKey in dateKeys -> todayDateKey
        else -> dateKeys.firstOrNull()
    }
    val selectedEntries = remember(leagueItems, activeDateKey) {
        val allEntries = buildSportsScheduleEntries(leagueItems)
        val result = ArrayList<SportsScheduleEntry>()
        var selected = false
        allEntries.forEach { entry ->
            when (entry) {
                is SportsScheduleEntry.Header -> {
                    selected = (entry.dayStartMs?.toString() ?: "unknown") == activeDateKey
                    if (selected) result += entry
                }
                is SportsScheduleEntry.Row -> if (selected) result += entry
            }
        }
        result
    }
    LaunchedEffect(activeSection, currentKey, activeDateKey) { listState.scrollToItem(0) }
    LaunchedEffect(activeDateKey) { if (activeDateKey != null) savedDateKey = activeDateKey }

    SportsPageContainer(modifier = modifier) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                SportsBackBar(onBack = onBack)
            }
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SportsLeagueNavigation(options, currentKey, onOpenLeague)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SportsSectionNavigation(tabs, activeSection, onSelectTab, Modifier.weight(1f))
                    val loading = when (activeSection) { "standings" -> state.standings.loading; "news" -> state.news.loading; "teams" -> state.teams.loading; else -> state.matches.loading }
                    SportsRefreshButton(loading) { onRetrySection(activeSection) }
                }
                if (state.offline || state.stale) {
                    SportsMeta("离线或缓存数据，内容可能不是最新", color = c.accentWarm)
                }
                if (activeSection == "matches" && dateOptions.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        dateOptions.forEach { date ->
                            val dateKey = date.dayStartMs?.toString() ?: "unknown"
                            val active = dateKey == activeDateKey
                            TextButton(
                                onClick = { savedDateKey = dateKey },
                                modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp)
                                    .semantics { selected = active },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            ) {
                                Text(
                                     text = date.dayStartMs?.let(::sportsDateTabLabel)
                                        ?: "时间待定",
                                    color = sportsSelectionColor(if (active) c.accent else c.secondary),
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().graphicsLayer { this.alpha = alpha }) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = sportsContentPadding(aboveDock = false, extraBottom = extraBottom),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (league == null) {
                        item(key = "league_loading") {
                            if (state.matches.loading) SportsLoadingRow("正在获取联赛信息与赛程…")
                            else SportsNoticeBanner("联赛信息未返回", "未能找到该联赛，可返回或重试加载。", actionLabel = "重试", onAction = onRetry)
                        }
                    }
                    when (activeSection) {
                        "standings" -> {
                            sectionStatusItems(
                                prefix = "standings",
                                loading = state.standings.loading,
                                error = state.standings.error,
                                offline = state.standings.offline,
                                stale = state.standings.stale,
                                hasData = !state.standings.data?.groups.isNullOrEmpty(),
                                onRetry = { onRetrySection("standings") },
                            )
                            val groups = state.standings.data?.groups.orEmpty()
                            val conferences = sportsNbaConferencePair(league, groups)
                            if (conferences != null) item(key = "nba_conference_comparison") {
                                SportsConferenceComparison(conferences.first, conferences.second,
                                    onOpenTeam = if (canOpenTeam) ({ teamId -> onOpenTeam(pluginId, teamId, effectiveLeagueId) }) else null)
                            }
                            groups.filter { conferences == null || (it !== conferences.first && it !== conferences.second) }.forEachIndexed { index, group ->
                                item(key = "standings_group:${group.name.orEmpty()}:$index") {
                                    SportsStandingsTable(
                                        group = group,
                                        onOpenTeam = if (canOpenTeam) ({ teamId -> onOpenTeam(pluginId, teamId, effectiveLeagueId) }) else null,
                                    )
                                }
                            }
                            if (!state.standings.loading && groups.isEmpty() && state.standings.error == null) {
                                item(key = "standings_empty") {
                                    SportsEmptyState(
                                        title = "暂无排名数据",
                                        body = "来源暂未提供该联赛的积分榜。",
                                        primaryLabel = "重试",
                                        onPrimary = { onRetrySection("standings") },
                                    )
                                }
                            }
                        }
                        "teams" -> {
                            sectionStatusItems(
                                prefix = "teams",
                                loading = state.teams.loading,
                                error = state.teams.error,
                                offline = state.teams.offline,
                                stale = state.teams.stale,
                                hasData = !state.teams.data.isNullOrEmpty(),
                                onRetry = { onRetrySection("teams") },
                            )
                            val teams = state.teams.data.orEmpty()
                            teams.forEach { team ->
                                item(key = "team:${team.id}") {
                                    SportsEntityRow(
                                        title = team.name,
                                        subtitle = team.record,
                                        imageUrl = team.logo,
                                        squareImage = true,
                                        badge = team.rank?.let { "#$it" },
                                        onClick = if (canOpenTeam && team.id.isNotBlank()) ({ onOpenTeam(pluginId, team.id, effectiveLeagueId) }) else null,
                                    )
                                }
                            }
                            if (!state.teams.loading && teams.isEmpty() && state.teams.error == null) {
                                item(key = "teams_empty") {
                                    SportsEmptyState(title = "暂无球队数据", body = "来源暂未返回该联赛的参赛球队。", primaryLabel = "重试", onPrimary = { onRetrySection("teams") })
                                }
                            }
                        }
                        "news" -> {
                            sectionStatusItems(
                                prefix = "news",
                                loading = state.news.loading,
                                error = state.news.error,
                                offline = state.news.offline,
                                stale = state.news.stale,
                                hasData = !state.news.data?.items.isNullOrEmpty(),
                                onRetry = { onRetrySection("news") },
                            )
                            val items = state.news.data?.items.orEmpty().filter { it.leagueId == null || it.leagueId == effectiveLeagueId }
                            items.forEachIndexed { index, news ->
                                item(key = "league_news:${news.id}:$index") {
                                    SportsNewsCard(news = news, onClick = { onOpenNews(pluginId, news.id, effectiveLeagueId) }, sourceLabel = sourceLabel)
                                }
                            }
                            if (!state.news.loading && items.isEmpty() && state.news.error == null) {
                                item(key = "news_empty") {
                                    SportsEmptyState(title = "暂无联赛资讯", body = "该联赛暂时没有最新报道。", primaryLabel = "重试", onPrimary = { onRetrySection("news") })
                                }
                            }
                        }
                        "replays" -> {
                            val page = state.replays.data
                            sectionStatusItems(
                                prefix = "replays",
                                loading = state.replays.loading,
                                error = state.replays.error,
                                offline = state.replays.offline,
                                stale = state.replays.stale,
                                hasData = !page?.items.isNullOrEmpty(),
                                onRetry = { onLoadMoreReplays(page?.page ?: 1) },
                            )
                            val replayItems = page?.items.orEmpty()
                            replayItems.forEachIndexed { index, replay ->
                                item(key = "replay:${replay.id}:$index") {
                                    SportsMatchCard(
                                        match = replay,
                                        compact = true,
                                        onClick = { onOpenMatch(pluginId, replay.id, replay.leagueId ?: effectiveLeagueId) },
                                    )
                                }
                            }
                            if (!state.replays.loading && replayItems.isEmpty() && state.replays.error == null) {
                                item(key = "replays_empty") {
                                    SportsEmptyState(
                                        title = "暂无录像",
                                        body = "该联赛当前没有可用录像。",
                                        primaryLabel = "重新加载",
                                        onPrimary = { onLoadMoreReplays(1) },
                                    )
                                }
                            }
                            if (page?.hasMore == true) {
                                item(key = "replays_more") {
                                    TextButton(
                                        onClick = { onLoadMoreReplays(page.page + 1) },
                                        enabled = !state.replays.loading,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    ) {
                                        Text(if (state.replays.loading) "正在加载录像…" else "加载更多录像", color = c.accent)
                                    }
                                }
                            }
                        }
                        else -> {
                            sectionStatusItems(
                                prefix = "matches",
                                loading = state.matches.loading,
                                error = state.matches.error,
                                offline = state.matches.offline,
                                stale = state.matches.stale,
                                hasData = !state.matches.data.isNullOrEmpty(),
                                onRetry = onRetry,
                            )
                            selectedEntries.forEach { entry ->
                                item(key = "league_${entry.key}", contentType = if (entry is SportsScheduleEntry.Header) "schedule_header" else "match_card") {
                                    when (entry) {
                                        is SportsScheduleEntry.Header -> {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(entry.label, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                                SportsMeta("${entry.count} 场", color = c.tertiary)
                                            }
                                        }
                                        is SportsScheduleEntry.Row -> {
                                            SportsMatchCard(
                                                match = entry.item.match,
                                                compact = true,
                                                onClick = { onOpenMatch(pluginId, entry.item.match.id, entry.item.match.leagueId ?: effectiveLeagueId) },
                                            )
                                        }
                                    }
                                }
                            }
                            if (!state.matches.loading && dateOptions.isEmpty() && state.matches.error == null) {
                                item(key = "matches_empty") {
                                    SportsEmptyState(title = "暂无赛程", body = "来源暂未返回该联赛的比赛安排。", primaryLabel = "重试", onPrimary = onRetry)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.sectionStatusItems(
    prefix: String,
    loading: Boolean,
    error: String?,
    offline: Boolean,
    stale: Boolean,
    hasData: Boolean,
    onRetry: () -> Unit,
) {
    if (loading && hasData) {
        item(key = "${prefix}_refreshing") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = IdjThemeColors.accent, trackColor = IdjThemeColors.accentSoft)
                SportsMeta("正在更新，当前保留已加载内容")
            }
        }
    } else if (loading && !hasData) {
        item(key = "${prefix}_loading") { SportsLoadingRow("正在加载…") }
    }
    if (error != null) {
        item(key = "${prefix}_error") {
            SportsNoticeBanner(
                title = if (hasData) "更新失败，显示已有内容" else "加载失败",
                body = sportsFriendlyError(error),
                tone = if (hasData) SportsNoticeTone.WARNING else SportsNoticeTone.ERROR,
                actionLabel = "重试",
                onAction = onRetry,
                actionEnabled = !loading,
            )
        }
    }
    if (offline || stale) {
        item(key = "${prefix}_offline") {
            SportsMeta("离线或缓存数据，可能不是最新", color = IdjThemeColors.accentWarm, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
}

// MARK: Match detail

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SportsMatchDetailContent(
    state: SportsMatchState,
    pluginId: String,
    sourceLabel: String = "赛事来源",
    followedKeys: Set<SportsEntityKey> = emptySet(),
    onToggleFollow: (SportsEntityKey) -> Unit = {},
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlayLine: (String, String, String) -> Unit,
    onOpenTeam: (String, String, String?) -> Unit,
    onOpenPlayer: (String, String, String?, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
    modifier: Modifier = Modifier,
    extraBottom: Dp = 0.dp,
) {
    val c = IdjThemeColors
    val detail = state.detail.data
    val match = detail?.match ?: state.fallback
    val periodRows = remember(detail) { parseSportsPeriodScores(detail?.periodScores) }
    val statRows = remember(detail) { parseSportsStatRows(detail?.stats.orEmpty()) }

    SportsPageContainer(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = sportsContentPadding(aboveDock = false, extraBottom = extraBottom),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "match_back") {
                SportsBackBar(onBack = onBack, title = match?.leagueName ?: "比赛详情")
            }

            item(key = "scoreboard") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .sportsSurface(radius = 20.dp)
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            match?.leagueName ?: "赛事",
                            color = c.secondary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        if (match != null) SportsStatusBadge(match) else SportsMeta("加载中")
                    }

                    if (match == null) {
                        Box(Modifier.fillMaxWidth().heightIn(min = 110.dp), contentAlignment = Alignment.Center) {
                            Text("正在获取对阵信息…", color = c.secondary, fontSize = 15.sp)
                        }
                    } else {
                        MatchScoreboardBody(
                            matchHome = match.home,
                            matchAway = match.away,
                            homeSide = match.homeSide,
                            awaySide = match.awaySide,
                            scores = sportsScorePair(match),
                            kickoffTime = sportsKickoffTime(match.kickoffMs),
                            periodText = match.period?.takeIf(String::isNotBlank) ?: sportsStatusLabel(match.status),
                            onOpenTeam = { teamId -> onOpenTeam(pluginId, teamId, match.leagueId) },
                        )

                        // Only non-blank metadata fields are rendered, in wrapping chips.
                        val metaItems = listOfNotNull(
                            sportsKickoffFull(match.kickoffMs)?.let { "开赛 $it" },
                            match.period?.takeIf(String::isNotBlank),
                            match.round?.takeIf(String::isNotBlank),
                            match.venue?.takeIf(String::isNotBlank),
                            sportsCleanNote(match.note),
                        )
                        if (metaItems.isNotEmpty()) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                metaItems.forEach { text ->
                                    Box(
                                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c.elevated).padding(horizontal = 9.dp, vertical = 6.dp),
                                    ) {
                                        SportsMeta(text, color = c.text)
                                    }
                                }
                            }
                        }
                    }
                    if (match != null && !match.leagueName.isNullOrBlank()) {
                        SportsMeta("来源：$sourceLabel", color = c.tertiary)
                    }
                }
            }

            if (match != null && match.status == "scheduled") {
                item(key = "match_reminder") {
                    MatchReminderSection(
                        match = match,
                        pluginId = pluginId,
                        pluginName = sourceLabel,
                    )
                }
            }

            val homeTeamId = match?.homeSide?.id?.takeIf(String::isNotBlank)
            val awayTeamId = match?.awaySide?.id?.takeIf(String::isNotBlank)
            if (match != null && (homeTeamId != null || awayTeamId != null)) {
                item(key = "follow_actions") {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        homeTeamId?.let { tid ->
                            val key = SportsEntityKey(pluginId, tid)
                            val following = key in followedKeys
                            val name = sportsSideTitle(match.homeSide, match.home)
                            SportsFilterChip(
                                label = if (following) "已关注 $name" else "关注 $name",
                                selected = following,
                                onClick = { onToggleFollow(key) },
                            )
                        }
                        awayTeamId?.let { tid ->
                            val key = SportsEntityKey(pluginId, tid)
                            val following = key in followedKeys
                            val name = sportsSideTitle(match.awaySide, match.away)
                            SportsFilterChip(
                                label = if (following) "已关注 $name" else "关注 $name",
                                selected = following,
                                onClick = { onToggleFollow(key) },
                            )
                        }
                    }
                }
            }

            if (state.detail.loading) {
                item(key = "match_detail_loading") {
                    if (match == null) SportsLoadingRow("正在加载比赛详情…")
                    else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent, trackColor = c.accentSoft)
                            SportsMeta("正在刷新比赛详情与线路…")
                        }
                    }
                }
            }
            state.detail.error?.let { error ->
                item(key = "match_detail_error") {
                    SportsNoticeBanner(
                        title = if (match != null) "详情更新失败，当前显示已有数据" else "比赛详情加载失败",
                        body = sportsFriendlyError(error),
                        tone = if (match != null) SportsNoticeTone.WARNING else SportsNoticeTone.ERROR,
                        actionLabel = "重试",
                        onAction = onRetry,
                        actionEnabled = !state.detail.loading,
                    )
                }
            }
            if (state.offline || state.stale || state.detail.offline || state.detail.stale) {
                item(key = "match_offline") { SportsMeta("离线或缓存数据，比分与线路可能不是最新", color = c.accentWarm) }
            }

            if (match == null && !state.detail.loading && state.detail.error == null) {
                item(key = "match_missing") {
                    SportsEmptyState(
                        title = "未找到比赛信息",
                        body = "来源暂未返回这场比赛，可重试或返回上一页。",
                        icon = Icons.Rounded.CloudOff,
                        primaryLabel = "重试",
                        onPrimary = onRetry,
                    )
                }
            }

            if (match != null) {
                item(key = "lines_heading") { SportsSectionTitle("播放线路") }
                if (state.canPlay && match.lines.isNotEmpty()) {
                    val liveLines = match.lines.filter { it.kind == "live" }
                    val replayLines = match.lines.filter { it.kind == "replay" }
                    listOf("直播信号" to liveLines, "录像回放" to replayLines).forEach { (groupTitle, lines) ->
                        if (lines.isNotEmpty()) {
                            item(key = "line_group_${groupTitle}") {
                                Text(groupTitle, color = c.secondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                            lines.forEachIndexed { index, line ->
                                item(key = "line_${line.kind}_${line.id}:$index") {
                                    SportsLineRow(line = line, onClick = { onPlayLine(pluginId, match.id, line.id) })
                                }
                            }
                        }
                    }
                } else {
                    item(key = "lines_unavailable") {
                        val (title, body) = when {
                            !state.canPlay -> "此来源未开放播放能力" to "你仍可查看比分、阵容与资讯；来源支持播放后，线路会显示在这里。"
                            match.status == "scheduled" && match.lines.isEmpty() -> "比赛尚未开始" to "开赛后若来源提供信号，直播线路会显示在这里。"
                            match.lines.isEmpty() -> "暂无可用播放信号" to "当前没有直播或回放线路，可稍后刷新线路重试。"
                            else -> "线路暂不可用" to "当前线路信息不可用，可刷新重试。"
                        }
                        SportsNoticeBanner(
                            title = title,
                            body = body,
                            tone = SportsNoticeTone.INFO,
                            actionLabel = if (state.canPlay && match.lines.isEmpty()) "刷新线路" else null,
                            onAction = if (state.canPlay && match.lines.isEmpty()) onRetry else null,
                            actionEnabled = !state.detail.loading,
                        )
                    }
                }
            }

            if (detail != null) {
                if (periodRows.isNotEmpty()) {
                    item(key = "period_scores") { SportsPeriodScoresCard(rows = periodRows, match = match) }
                }
                if (statRows.isNotEmpty()) {
                    item(key = "match_stats") { SportsStatTableCard(rows = statRows, match = match) }
                }

                if (detail.homeRoster.isNotEmpty() || detail.awayRoster.isNotEmpty()) {
                    item(key = "roster_heading") { SportsSectionTitle("阵容") }
                    val homeName = match?.let { sportsSideTitle(it.homeSide, it.home) } ?: "主队"
                    val awayName = match?.let { sportsSideTitle(it.awaySide, it.away) } ?: "客队"
                    if (detail.homeRoster.isNotEmpty()) {
                        item(key = "roster_home_heading") {
                            SportsBody("$homeName · ${detail.homeRoster.size} 人", color = c.secondary, fontSize = 14.sp)
                        }
                        detail.homeRoster.forEachIndexed { index, player ->
                            item(key = "roster_home_${player.id}:$index") {
                                SportsPlayerRow(
                                    player = player,
                                    onClick = { onOpenPlayer(pluginId, player.id, homeTeamId, match?.leagueId) },
                                )
                            }
                        }
                    }
                    if (detail.awayRoster.isNotEmpty()) {
                        item(key = "roster_away_heading") {
                            SportsBody("$awayName · ${detail.awayRoster.size} 人", color = c.secondary, fontSize = 14.sp)
                        }
                        detail.awayRoster.forEachIndexed { index, player ->
                            item(key = "roster_away_${player.id}:$index") {
                                SportsPlayerRow(
                                    player = player,
                                    onClick = { onOpenPlayer(pluginId, player.id, awayTeamId, match?.leagueId) },
                                )
                            }
                        }
                    }
                }

                if (detail.news.isNotEmpty()) {
                    item(key = "match_news_heading") { SportsSectionTitle("相关资讯") }
                    detail.news.forEachIndexed { index, news ->
                        item(key = "match_news_${news.id}:$index") {
                            SportsNewsCard(news = news, onClick = { onOpenNews(pluginId, news.id, match?.leagueId) })
                        }
                    }
                }
                if (detail.blocks.isNotEmpty()) {
                    item(key = "match_blocks") { SportsBlocksContent(detail.blocks) }
                }
            }
        }
    }
}

@Composable
private fun MatchReminderSection(
    match: SportsMatch,
    pluginId: String,
    pluginName: String,
    modifier: Modifier = Modifier,
) {
    if (match.status != "scheduled") return

    val c = IdjThemeColors
    val context = LocalContext.current
    val scheduler = remember(context.applicationContext) { SportsReminderScheduler(context.applicationContext) }

    if (match.kickoffMs <= 0L || match.kickoffMs <= System.currentTimeMillis()) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .sportsSurface(radius = 14.dp)
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = c.secondary, modifier = Modifier.size(20.dp))
            Text(
                text = if (match.kickoffMs <= 0L) {
                    "开赛时间待定，暂不可设置提醒"
                } else {
                    "开赛时间已过，暂不可设置提醒"
                },
                color = c.secondary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
        }
        return
    }

    var reminderEnabled by remember(pluginId, match.id) {
        mutableStateOf(runCatching { scheduler.isMatchReminderEnabled(pluginId, match.id) }.getOrDefault(false))
    }
    var reminderError by remember(pluginId, match.id) { mutableStateOf<String?>(null) }

    fun updateReminder(next: Boolean) {
        val previous = reminderEnabled
        reminderEnabled = next
        reminderError = null
        runCatching {
            scheduler.setMatchReminder(pluginId, match, pluginName, next)
        }.onSuccess {
            reminderEnabled = runCatching { scheduler.isMatchReminderEnabled(pluginId, match.id) }.getOrDefault(next)
        }.onFailure {
            reminderEnabled = previous
            reminderError = "提醒设置未生效，请稍后重试"
        }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .sportsSurface(
                    radius = 14.dp,
                    backgroundColor = if (reminderEnabled) c.accentSoft else c.surface,
                    borderColor = if (reminderEnabled) c.accent else c.cardBorder,
                )
                .semantics(mergeDescendants = true) {}
                .toggleable(
                    value = reminderEnabled,
                    role = Role.Switch,
                    onValueChange = ::updateReminder,
                )
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (reminderEnabled) "已开启提醒" else "开赛提醒",
                    color = c.text,
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = sportsKickoffFull(match.kickoffMs)?.let { "开赛 $it · 仅提醒本场比赛" }
                        ?: "仅提醒本场比赛，不影响球队关注",
                    color = c.secondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }
            ReminderSwitchVisual(checked = reminderEnabled)
        }
        reminderError?.let { SportsMeta(it, color = c.danger) }
    }
}

@Composable
private fun ReminderSwitchVisual(checked: Boolean) {
    val reduceMotion = LocalReduceMotion.current
    val scheme = MaterialTheme.colorScheme
    val thumbFraction by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (reduceMotion) 0 else Motion.QUICK,
            easing = Motion.ContinuityEase,
        ),
        label = "matchReminderThumb",
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) scheme.primary else scheme.surfaceContainerHighest,
        animationSpec = tween(
            durationMillis = if (reduceMotion) 0 else Motion.QUICK,
            easing = Motion.ContinuityEase,
        ),
        label = "matchReminderTrack",
    )
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    Box(
        modifier = Modifier
            .size(width = 52.dp, height = 32.dp)
            .clip(RoundedCornerShape(percent = 50))
            .background(trackColor)
            .border(1.dp, if (checked) scheme.primary else scheme.outline, RoundedCornerShape(percent = 50)),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .padding(start = 4.dp)
                .graphicsLayer {
                    val direction = if (rtl) -1f else 1f
                    translationX = direction * thumbFraction * 20.dp.toPx()
                }
                .size(24.dp)
                .clip(CircleShape)
                .background(if (checked) scheme.onPrimary else scheme.surface),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatchScoreboardBody(
    matchHome: String,
    matchAway: String,
    homeSide: SportsSide?,
    awaySide: SportsSide?,
    scores: Pair<String, String>?,
    kickoffTime: String?,
    periodText: String,
    onOpenTeam: (String) -> Unit,
) {
    val c = IdjThemeColors
    val fontScale = LocalDensity.current.fontScale
    val homeName = sportsSideTitle(homeSide, matchHome)
    val awayName = sportsSideTitle(awaySide, matchAway)
    val homeId = homeSide?.id?.takeIf(String::isNotBlank)
    val awayId = awaySide?.id?.takeIf(String::isNotBlank)

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val stack = maxWidth < 270.dp || fontScale >= 1.45f
        if (stack) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ScoreSideRow(name = homeName, logo = homeSide?.logo, teamId = homeId, score = scores?.first, onOpenTeam = onOpenTeam)
                ScoreSideRow(name = awayName, logo = awaySide?.logo, teamId = awayId, score = scores?.second, onOpenTeam = onOpenTeam)
                Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        scores?.let { "${it.first} : ${it.second}" } ?: kickoffTime ?: "VS",
                        color = c.text,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    SportsMeta(periodText)
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ScoreSideColumn(name = homeName, logo = homeSide?.logo, teamId = homeId, onOpenTeam = onOpenTeam, modifier = Modifier.weight(1f))
                Column(
                    modifier = Modifier.widthIn(min = 84.dp).padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = scores?.let { "${it.first}:${it.second}" } ?: kickoffTime ?: "VS",
                        color = c.text,
                        fontSize = 32.sp,
                        lineHeight = 38.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    SportsMeta(periodText, color = if (periodText == "直播中") c.danger else c.secondary, textAlign = TextAlign.Center, maxLines = 2)
                }
                ScoreSideColumn(name = awayName, logo = awaySide?.logo, teamId = awayId, onOpenTeam = onOpenTeam, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ScoreSideColumn(
    name: String,
    logo: String?,
    teamId: String?,
    onOpenTeam: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = IdjThemeColors
    val tid = teamId?.takeIf(String::isNotBlank)
    Column(
        modifier = modifier
            .heightIn(min = 48.dp)
            .then(
                if (tid != null) {
                    Modifier.sportsPressFeedback(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, { onOpenTeam(tid) }, role = Role.Button)
                        .semantics { contentDescription = "查看球队 $name" }
                } else Modifier
            )
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SportsLogoBadge(url = logo, label = name, size = 54.dp)
        Text(name, color = c.text, fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (tid != null) SportsMeta("球队详情 ›", color = c.accent)
    }
}

@Composable
private fun ScoreSideRow(
    name: String,
    logo: String?,
    teamId: String?,
    score: String?,
    onOpenTeam: (String) -> Unit,
) {
    val c = IdjThemeColors
    val tid = teamId?.takeIf(String::isNotBlank)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(
                if (tid != null) {
                    Modifier.sportsPressFeedback(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, { onOpenTeam(tid) }, role = Role.Button)
                        .semantics { contentDescription = "查看球队 $name" }
                } else Modifier
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SportsLogoBadge(url = logo, label = name, size = 36.dp)
        Text(name, color = c.text, fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (score != null) {
            Text(score, color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, style = TextStyle(fontFeatureSettings = "tnum"))
        }
    }
}

@Composable
private fun SportsLineRow(line: SportsLine, onClick: () -> Unit) {
    val c = IdjThemeColors
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val kindLabel = sportsLineKindLabel(line.kind)
    val quality = line.quality?.takeIf(String::isNotBlank)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .sportsSurface(radius = 14.dp)
            .sportsPressFeedback(interaction, onClick, role = Role.Button)
            .semantics(mergeDescendants = true) {
                contentDescription = "播放 ${line.name}，$kindLabel${quality?.let { "，画质 $it" }.orEmpty()}"
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(c.accentSoft), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = c.accent, modifier = Modifier.size(21.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(line.name, color = c.text, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(
                kindLabel + (quality?.let { " · $it" }.orEmpty()),
                color = if (line.kind == "live") c.danger else c.secondary,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
        }
        Text("播放", color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SportsPeriodScoresCard(rows: List<SportsPeriodScoreRow>, match: com.iduanju.jiebudiao.core.plugin.SportsMatch?) {
    val c = IdjThemeColors
    val homeLabel = match?.let { sportsSideShortTitle(it.homeSide, it.home) } ?: "主队"
    val awayLabel = match?.let { sportsSideShortTitle(it.awaySide, it.away) } ?: "客队"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SportsSectionTitle("阶段比分")
        Column(Modifier.fillMaxWidth().sportsSurface(radius = 16.dp).padding(horizontal = 14.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                SportsMeta("阶段", Modifier.weight(1f), color = c.secondary)
                SportsMeta(homeLabel, Modifier.width(58.dp), color = c.secondary, maxLines = 2, textAlign = TextAlign.Center)
                SportsMeta(awayLabel, Modifier.width(58.dp), color = c.secondary, maxLines = 2, textAlign = TextAlign.Center)
            }
            rows.forEach { row ->
                HorizontalDivider(color = c.hairline)
                Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(row.label, color = c.secondary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(row.home, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, style = TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.width(58.dp))
                    Text(row.away, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, style = TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.width(58.dp))
                }
            }
        }
    }
}

@Composable
private fun SportsStatTableCard(rows: List<SportsStatItemRow>, match: com.iduanju.jiebudiao.core.plugin.SportsMatch?) {
    val c = IdjThemeColors
    val hasPairs = rows.any { it.home != null && it.away != null }
    val homeLabel = match?.let { sportsSideShortTitle(it.homeSide, it.home) } ?: "主队"
    val awayLabel = match?.let { sportsSideShortTitle(it.awaySide, it.away) } ?: "客队"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SportsSectionTitle("数据统计")
        Column(Modifier.fillMaxWidth().sportsSurface(radius = 16.dp).padding(horizontal = 14.dp, vertical = 6.dp)) {
            if (hasPairs) {
                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    SportsMeta(homeLabel, Modifier.width(62.dp), color = c.secondary, maxLines = 2, textAlign = TextAlign.Center)
                    SportsMeta(awayLabel, Modifier.width(62.dp), color = c.secondary, maxLines = 2, textAlign = TextAlign.Center)
                }
            }
            rows.forEach { row ->
                HorizontalDivider(color = c.hairline)
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(row.label, color = c.secondary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
                    if (row.home != null && row.away != null) {
                        Text(row.home, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, style = TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.width(62.dp))
                        Text(row.away, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, style = TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.width(62.dp))
                    } else {
                        Text(row.value.orEmpty(), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, style = TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.width(124.dp))
                    }
                }
            }
        }
    }
}

// MARK: Team / Player / News public routes

@Composable
fun SportsTeamScreen(
    pluginId: String,
    teamId: String,
    leagueId: String?,
    onBack: () -> Unit,
    onOpenMatch: (String, String, String?) -> Unit = { _, _, _ -> },
    onOpenPlayer: (String, String, String?, String?) -> Unit = { _, _, _, _ -> },
) {
    val vm: SportsEntityViewModel = viewModel(key = "sports-team-$pluginId-$teamId") { SportsEntityViewModel(IdjApp.instance.plugins) }
    val state by vm.team.collectAsState()
    val context = LocalContext.current
    val followStore = remember { SportsFollowStore(context) }
    var followTick by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(pluginId, teamId, leagueId, retry) { vm.loadTeam(pluginId, teamId, leagueId) }
    val following = remember(followTick, teamId, state.value?.team?.id) {
        followStore.isFollowing(SportsEntityKey(pluginId, state.value?.team?.id ?: teamId))
    }
    SportsTeamContent(
        detail = state.value,
        loading = state.loading,
        error = state.error,
        following = following,
        pluginId = pluginId,
        leagueId = leagueId,
        onBack = onBack,
        onRetry = { retry++ },
        onToggleFollow = {
            val entityId = state.value?.team?.id ?: teamId
            followStore.toggle(SportsEntityKey(pluginId, entityId))
            SportsReminderScheduler(context).rescheduleStored()
            followTick++
        },
        onOpenMatch = onOpenMatch,
        onOpenPlayer = onOpenPlayer,
        extraBottom = sportsMiniPlayerExtraInset(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SportsTeamContent(
    detail: SportsTeamDetail?,
    loading: Boolean,
    error: String?,
    following: Boolean,
    pluginId: String,
    leagueId: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onToggleFollow: () -> Unit,
    onOpenMatch: (String, String, String?) -> Unit,
    onOpenPlayer: (String, String, String?, String?) -> Unit,
    modifier: Modifier = Modifier,
    extraBottom: Dp = 0.dp,
) {
    val c = IdjThemeColors
    SportsPageContainer(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = sportsContentPadding(aboveDock = false, extraBottom = extraBottom),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "team_back") { SportsBackBar(onBack = onBack, title = detail?.team?.shortName ?: "球队") }
            item(key = "team_header") {
                Column(
                    modifier = Modifier.fillMaxWidth().sportsSurface(radius = 20.dp).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        SportsLogoBadge(url = detail?.team?.logo, label = detail?.team?.name ?: "球", size = 62.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(detail?.team?.name ?: "球队详情", color = c.text, fontSize = 24.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold)
                            val info = listOfNotNull(
                                detail?.team?.record?.takeIf(String::isNotBlank),
                                detail?.team?.rank?.let { "联赛第 $it 名" },
                            ).joinToString(" · ")
                            if (info.isNotEmpty()) SportsMeta(info, color = c.secondary)
                        }
                    }
                    if (detail != null) {
                        val facts = listOfNotNull(
                            detail.venue?.takeIf(String::isNotBlank)?.let { "主场：$it" },
                            detail.coach?.takeIf(String::isNotBlank)?.let { "教练：$it" },
                        )
                        if (facts.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                facts.forEach { fact ->
                                    Box(Modifier.clip(RoundedCornerShape(8.dp)).background(c.elevated).padding(horizontal = 10.dp, vertical = 6.dp)) {
                                        SportsMeta(fact, color = c.text)
                                    }
                                }
                            }
                        }
                        if (detail.followable) {
                            SportsFilterChip(
                                label = if (following) "已关注球队" else "关注球队",
                                selected = following,
                                onClick = onToggleFollow,
                            )
                        }
                    }
                }
            }
            if (loading || error != null) {
                item(key = "team_status") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (loading) SportsLoadingRow("正在加载球队资料与阵容…")
                        if (error != null) {
                            SportsNoticeBanner("球队详情加载失败", sportsFriendlyError(error), tone = SportsNoticeTone.ERROR, actionLabel = "重试", onAction = onRetry, actionEnabled = !loading)
                        }
                    }
                }
            }
            detail?.description?.takeIf(String::isNotBlank)?.let { desc ->
                item(key = "team_desc") { SportsBody(desc, color = c.secondary, modifier = Modifier.padding(horizontal = 4.dp)) }
            }
            detail?.let { data ->
                item(key = "team_roster_heading") { SportsSectionTitle("阵容") }
                if (data.roster.isEmpty() && !loading) item(key = "team_roster_empty") { SportsMeta("暂无阵容数据") }
                data.roster.forEach { player ->
                    item(key = "team_player_${player.id}") {
                        SportsPlayerRow(player = player, onClick = { onOpenPlayer(pluginId, player.id, data.team.id, leagueId) })
                    }
                }
                item(key = "team_matches_heading") { SportsSectionTitle("近期比赛") }
                if (data.matches.isEmpty() && !loading) item(key = "team_matches_empty") { SportsMeta("暂无比赛数据") }
                data.matches.forEachIndexed { index, match ->
                    item(key = "team_match_${match.id}:$index") {
                        SportsMatchCard(
                            match = match,
                            onClick = { onOpenMatch(pluginId, match.id, match.leagueId ?: leagueId) },
                        )
                    }
                }
                if (data.blocks.isNotEmpty()) item(key = "team_blocks") { SportsBlocksContent(data.blocks) }
            }
        }
    }
}

@Composable
fun SportsPlayerScreen(
    pluginId: String,
    playerId: String,
    teamId: String?,
    leagueId: String?,
    onBack: () -> Unit,
) {
    val vm: SportsEntityViewModel = viewModel(key = "sports-player-$pluginId-$playerId") { SportsEntityViewModel(IdjApp.instance.plugins) }
    val state by vm.player.collectAsState()
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(pluginId, playerId, teamId, leagueId, retry) { vm.loadPlayer(pluginId, playerId, teamId, leagueId) }
    SportsPlayerContent(
        detail = state.value,
        loading = state.loading,
        error = state.error,
        onBack = onBack,
        onRetry = { retry++ },
        extraBottom = sportsMiniPlayerExtraInset(),
    )
}

@Composable
internal fun SportsPlayerContent(
    detail: SportsPlayerDetail?,
    loading: Boolean,
    error: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    extraBottom: Dp = 0.dp,
) {
    val c = IdjThemeColors
    val fontScale = LocalDensity.current.fontScale
    SportsPageContainer(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = sportsContentPadding(aboveDock = false, extraBottom = extraBottom),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "player_back") { SportsBackBar(onBack = onBack, title = detail?.player?.name ?: "球员") }
            item(key = "player_header") {
                Column(
                    modifier = Modifier.fillMaxWidth().sportsSurface(radius = 20.dp).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        SportsCircleImage(url = detail?.player?.avatar, label = detail?.player?.name ?: "球", size = 72.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(detail?.player?.name ?: "球员详情", color = c.text, fontSize = 26.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold)
                            val chips = listOfNotNull(
                                detail?.player?.number?.takeIf(String::isNotBlank)?.let { "#$it" },
                                detail?.player?.position?.takeIf(String::isNotBlank),
                            ).joinToString(" · ")
                            if (chips.isNotEmpty()) SportsMeta(chips, color = c.accent)
                        }
                    }
                    detail?.team?.let { team ->
                        SportsEntityRow(title = team.name, subtitle = "所属球队", imageUrl = team.logo, squareImage = true)
                    }
                }
            }
            if (loading || error != null) {
                item(key = "player_status") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (loading) SportsLoadingRow("正在加载球员数据…")
                        if (error != null) {
                            SportsNoticeBanner("球员详情加载失败", sportsFriendlyError(error), tone = SportsNoticeTone.ERROR, actionLabel = "重试", onAction = onRetry, actionEnabled = !loading)
                        }
                    }
                }
            }
            detail?.description?.takeIf(String::isNotBlank)?.let { desc ->
                item(key = "player_desc") { SportsBody(desc, color = c.secondary, modifier = Modifier.padding(horizontal = 4.dp)) }
            }
            detail?.let { data ->
                if (data.stats.isNotEmpty()) {
                    item(key = "player_stats_heading") { SportsSectionTitle("球员数据") }
                    if (fontScale >= 1.5f) {
                        data.stats.forEachIndexed { index, stat ->
                            item(key = "player_stat_$index") {
                                Column(Modifier.fillMaxWidth().sportsSurface(radius = 14.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    SportsMeta(stat.label)
                                    Text(stat.value, color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, style = TextStyle(fontFeatureSettings = "tnum"))
                                    stat.sub?.takeIf(String::isNotBlank)?.let { SportsMeta(it, color = c.tertiary) }
                                }
                            }
                        }
                    } else {
                        data.stats.chunked(2).forEachIndexed { rowIndex, pair ->
                            item(key = "player_stat_pair_$rowIndex") {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    pair.forEach { stat ->
                                        Column(Modifier.weight(1f).sportsSurface(radius = 14.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            SportsMeta(stat.label, maxLines = 2)
                                            Text(stat.value, color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, style = TextStyle(fontFeatureSettings = "tnum"))
                                            stat.sub?.takeIf(String::isNotBlank)?.let { SportsMeta(it, color = c.tertiary) }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                if (data.career.isNotEmpty()) {
                    item(key = "player_career_heading") { SportsSectionTitle("生涯记录") }
                    item(key = "player_career_card") {
                        Column(Modifier.fillMaxWidth().sportsSurface(radius = 16.dp).padding(horizontal = 14.dp, vertical = 4.dp)) {
                            data.career.forEachIndexed { index, row ->
                                if (index > 0) HorizontalDivider(color = c.hairline)
                                if (fontScale >= 1.5f) {
                                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        SportsMeta(row.label)
                                        Text(row.value, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                    }
                                } else {
                                    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        SportsMeta(row.label, Modifier.weight(0.85f))
                                        Text(row.value, color = c.text, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1.15f), textAlign = TextAlign.End)
                                    }
                                }
                            }
                        }
                    }
                }
                if (data.blocks.isNotEmpty()) item(key = "player_blocks") { SportsBlocksContent(data.blocks) }
            }
        }
    }
}

@Composable
fun SportsNewsScreen(
    pluginId: String,
    newsId: String,
    leagueId: String?,
    onBack: () -> Unit,
) {
    val vm: SportsEntityViewModel = viewModel(key = "sports-news-$pluginId-$newsId") { SportsEntityViewModel(IdjApp.instance.plugins) }
    val state by vm.news.collectAsState()
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(pluginId, newsId, leagueId, retry) { vm.loadNews(pluginId, newsId, leagueId) }
    SportsNewsContent(
        news = state.value,
        loading = state.loading,
        error = state.error,
        onBack = onBack,
        onRetry = { retry++ },
        extraBottom = sportsMiniPlayerExtraInset(),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SportsNewsContent(
    news: SportsNews?,
    loading: Boolean,
    error: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    extraBottom: Dp = 0.dp,
) {
    val c = IdjThemeColors
    SportsPageContainer(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = sportsContentPadding(aboveDock = false, extraBottom = extraBottom),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "news_back") { SportsBackBar(onBack = onBack, title = news?.source ?: "资讯") }
            if (loading || error != null) {
                item(key = "news_status") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (loading) SportsLoadingRow("正在加载资讯内容…")
                        if (error != null) {
                            SportsNoticeBanner("资讯加载失败", sportsFriendlyError(error), tone = SportsNoticeTone.ERROR, actionLabel = "重试", onAction = onRetry, actionEnabled = !loading)
                        }
                    }
                }
            }
            news?.let { item ->
                item(key = "news_article_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
                        val meta = listOfNotNull(
                            item.source?.takeIf(String::isNotBlank),
                            item.publishedAt?.takeIf { it > 0L }?.let(::sportsPublishedTimeText),
                        ).joinToString(" · ")
                        if (meta.isNotEmpty()) SportsMeta(meta, color = c.secondary)
                        SportsPageTitle(item.title)
                    }
                }
                if (!item.cover.isNullOrBlank()) {
                    item(key = "news_cover") {
                        Box(
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(c.elevated),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = c.tertiary)
                            AsyncImage(model = item.cover, contentDescription = item.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    }
                }
                item.summary?.takeIf(String::isNotBlank)?.let { summary ->
                    item(key = "news_summary") {
                        Column(Modifier.fillMaxWidth().sportsSurface(radius = 16.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("摘要", color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(summary, color = c.text, fontSize = 16.sp, lineHeight = 26.sp)
                        }
                    }
                }
                if (item.blocks.isNotEmpty()) {
                    item(key = "news_blocks") { SportsBlocksContent(item.blocks) }
                } else if (item.summary.isNullOrBlank()) {
                    item(key = "news_no_body") {
                        SportsNoticeBanner("正文暂未提供", "来源当前只返回了资讯标题，请稍后再查看。", tone = SportsNoticeTone.INFO)
                    }
                }
            }
        }
    }
}

// MARK: Shared standings/news blocks & block renderer

@Composable
internal fun SportsStandingsContent(section: SportsSection<SportsStandings>, onOpenTeam: ((String) -> Unit)? = null) {
    val c = IdjThemeColors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (section.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.accent, trackColor = c.accentSoft)
        section.error?.let { SportsNoticeBanner("排名加载失败", sportsFriendlyError(it), tone = SportsNoticeTone.ERROR) }
        if (section.offline || section.stale) SportsMeta("离线或缓存数据", color = c.accentWarm)
        section.data?.groups?.forEach { group -> SportsStandingsTable(group = group, onOpenTeam = onOpenTeam) }
        if (!section.loading && section.data?.groups.orEmpty().isEmpty() && section.error == null) SportsMeta("暂无排名数据")
    }
}

@Composable
internal fun SportsNewsPreviewContent(section: SportsSection<SportsNewsPage>, onOpenNews: ((String) -> Unit)? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (section.loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = IdjThemeColors.accent, trackColor = IdjThemeColors.accentSoft)
        section.error?.let { SportsNoticeBanner("资讯加载失败", sportsFriendlyError(it), tone = SportsNoticeTone.WARNING) }
        section.data?.items.orEmpty().take(3).forEach { news ->
            SportsNewsCard(news = news, onClick = onOpenNews?.let { open -> { open(news.id) } })
        }
        if (!section.loading && section.data?.items.orEmpty().isEmpty() && section.error == null) {
            SportsMeta("暂无资讯数据")
        }
    }
}

@Composable
private fun SportsBlocksContent(blocks: List<SportsBlock>) {
    if (blocks.isNotEmpty()) SportsBlocks(blocks)
}

private fun sportsTabLabel(tab: String): String = when (tab) {
    "matches" -> "赛程"
    "standings" -> "排名"
    "teams" -> "球队"
    "news" -> "资讯"
    else -> "赛程"
}
