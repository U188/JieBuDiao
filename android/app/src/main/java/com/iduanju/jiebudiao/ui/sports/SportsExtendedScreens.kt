package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.PluginException
import com.iduanju.jiebudiao.core.plugin.PluginSports
import com.iduanju.jiebudiao.core.plugin.SportsBlock
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsNews
import com.iduanju.jiebudiao.core.plugin.SportsNewsPage
import com.iduanju.jiebudiao.core.plugin.SportsPlayerDetail
import com.iduanju.jiebudiao.core.plugin.SportsStandings
import com.iduanju.jiebudiao.core.plugin.SportsTeamDetail
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
) {
    val app = IdjApp.instance
    val context = androidx.compose.ui.platform.LocalContext.current
    val vm: SportsViewModel = viewModel(key = "sports-destination-$pluginId-${leagueId.orEmpty()}-${matchId.orEmpty()}") {
        SportsViewModel(app.plugins, context.applicationContext)
    }
    val league by vm.league.collectAsState()
    val match by vm.match.collectAsState()
    LaunchedEffect(pluginId, leagueId, matchId) {
        if (matchId == null && leagueId != null) vm.loadLeague(pluginId, leagueId)
        if (matchId != null) vm.loadMatch(pluginId, matchId, leagueId)
    }
    DisposableEffect(vm, pluginId, leagueId, matchId) {
        vm.setDetailVisible(true, pluginId, leagueId, matchId)
        onDispose { vm.setDetailVisible(false) }
    }
    if (matchId != null) {
        SportsMatchStateScreen(
            state = match,
            pluginId = pluginId,
            onBack = onBack,
            onPlayLine = onPlayLine,
            onOpenTeam = onOpenTeam,
            onOpenPlayer = onOpenPlayer,
            onOpenNews = onOpenNews,
        )
    } else {
        SportsLeagueStateScreen(
            state = league,
            pluginId = pluginId,
            onBack = onBack,
            onOpenMatch = onOpenMatch,
            onOpenTeam = onOpenTeam,
            onOpenPlayer = onOpenPlayer,
            onOpenNews = onOpenNews,
            onSelectTab = vm::loadLeagueTab,
        )
    }
}

@Composable
private fun SportsLeagueStateScreen(
    state: SportsLeagueState?,
    pluginId: String,
    onBack: () -> Unit,
    onOpenMatch: (String, String, String?) -> Unit,
    onOpenTeam: (String, String, String?) -> Unit,
    onOpenPlayer: (String, String, String?, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
    onSelectTab: (String) -> Unit,
) {
    val c = IdjThemeColors
    if (state == null) {
        LoadingOrErrorPage("赛事页面加载失败", null, onBack)
        return
    }
    val league = state.league
    val tabs = league?.tabs.orEmpty().ifEmpty { listOf("matches") }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { TextButton(onClick = onBack) { Text("返回") } }
        item {
            Text(league?.name ?: "赛事", color = c.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("来源：$pluginId", color = c.secondary, fontSize = 12.sp)
        }
        item {
            TabRow(selectedTabIndex = tabs.indexOf(state.activeTab).coerceAtLeast(0)) {
                tabs.forEach { tab ->
                    Tab(selected = tab == state.activeTab, onClick = { onSelectTab(tab) }, text = { Text(tabLabel(tab)) })
                }
            }
        }
        when (state.activeTab) {
            "standings" -> {
                item { SportsStandingsContent(state.standings) }
            }
            "teams" -> {
                if (state.teams.loading) item { CircularProgressIndicator(color = c.accent) }
                state.teams.error?.let { item { Text(it, color = c.danger) } }
                items(state.teams.data.orEmpty(), key = { it.id }) { team ->
                    Column(Modifier.fillMaxWidth().clickable { onOpenTeam(pluginId, team.id, league?.id) }.padding(vertical = 8.dp)) {
                        Text(team.name, color = c.text, fontWeight = FontWeight.Medium)
                        team.record?.let { Text(it, color = c.secondary, fontSize = 12.sp) }
                    }
                    HorizontalDivider(color = c.cardBorder)
                }
                if (!state.teams.loading && state.teams.data.orEmpty().isEmpty() && state.teams.error == null) item { Text("暂无球队数据", color = c.secondary) }
            }
            "news" -> {
                if (state.news.loading) item { CircularProgressIndicator(color = c.accent) }
                state.news.error?.let { item { Text(it, color = c.danger) } }
                items(state.news.data?.items.orEmpty(), key = { it.id }) { news ->
                    Column(Modifier.fillMaxWidth().clickable { onOpenNews(pluginId, news.id, league?.id) }.padding(vertical = 8.dp)) {
                        Text(news.title, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        news.summary?.let { Text(it, color = c.secondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                    HorizontalDivider(color = c.cardBorder)
                }
                if (!state.news.loading && state.news.data?.items.orEmpty().isEmpty() && state.news.error == null) item { Text("暂无资讯", color = c.secondary) }
            }
            else -> {
                if (state.matches.loading) item { CircularProgressIndicator(color = c.accent) }
                state.matches.error?.let { item { Text(it, color = c.danger) } }
                items(state.matches.data.orEmpty(), key = { it.id }) { match ->
                    Column(Modifier.fillMaxWidth().clickable { onOpenMatch(pluginId, match.id, league?.id) }.padding(vertical = 8.dp)) {
                        Text(match.title, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(match.period ?: match.status, color = c.secondary, fontSize = 12.sp)
                    }
                    HorizontalDivider(color = c.cardBorder)
                }
                if (!state.matches.loading && state.matches.data.orEmpty().isEmpty() && state.matches.error == null) item { Text("暂无赛程", color = c.secondary) }
            }
        }
    }
}

@Composable
private fun SportsMatchStateScreen(
    state: SportsMatchState,
    pluginId: String,
    onBack: () -> Unit,
    onPlayLine: (String, String, String) -> Unit,
    onOpenTeam: (String, String, String?) -> Unit,
    onOpenPlayer: (String, String, String?, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
) {
    val c = IdjThemeColors
    val detail = state.detail.data
    val match = detail?.match ?: state.fallback
    val context = androidx.compose.ui.platform.LocalContext.current
    val followStore = remember { SportsFollowStore(context) }
    var followTick by remember { mutableIntStateOf(0) }
    val homeFollowKey = match?.homeSide?.id?.let { SportsEntityKey(pluginId, it) }
    val awayFollowKey = match?.awaySide?.id?.let { SportsEntityKey(pluginId, it) }
    val homeFollowing = remember(followTick, homeFollowKey) { homeFollowKey?.let(followStore::isFollowing) == true }
    val awayFollowing = remember(followTick, awayFollowKey) { awayFollowKey?.let(followStore::isFollowing) == true }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { TextButton(onClick = onBack) { Text("返回") } }
        item {
            Text(match?.title ?: "比赛详情", color = c.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            match?.let {
                Text(listOf(it.home, it.away).filter(String::isNotBlank).joinToString(" vs "), color = c.text)
                Text(listOfNotNull(it.period, it.venue, it.status).joinToString(" · "), color = c.secondary, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    homeFollowKey?.let { key ->
                        TextButton(onClick = {
                            followStore.toggle(key)
                            SportsReminderScheduler(context).rescheduleStored()
                            followTick++
                        }) { Text(if (homeFollowing) "已关注 ${it.homeSide?.name.orEmpty()}" else "关注 ${it.homeSide?.name.orEmpty()}") }
                    }
                    awayFollowKey?.let { key ->
                        TextButton(onClick = {
                            followStore.toggle(key)
                            SportsReminderScheduler(context).rescheduleStored()
                            followTick++
                        }) { Text(if (awayFollowing) "已关注 ${it.awaySide?.name.orEmpty()}" else "关注 ${it.awaySide?.name.orEmpty()}") }
                    }
                }
            }
        }
        if (state.detail.loading) item { CircularProgressIndicator(color = c.accent) }
        state.detail.error?.let { item { Text(it, color = c.danger) } }
        if (state.canPlay && match != null) {
            item { Text("播放线路", color = c.secondary, fontSize = 13.sp) }
            items(match.lines, key = { it.id }) { line ->
                Row(Modifier.fillMaxWidth().clickable { onPlayLine(pluginId, match.id, line.id) }.padding(vertical = 9.dp)) {
                    Text(line.name, color = c.text, modifier = Modifier.weight(1f))
                    Text(line.kind, color = c.accent, fontSize = 12.sp)
                }
                HorizontalDivider(color = c.cardBorder)
            }
            if (match.lines.isEmpty()) item { Text("暂无可用线路", color = c.secondary) }
        }
        detail?.let { data ->
            data.periodScores?.let { item { Text("阶段比分：${it}", color = c.secondary, fontSize = 12.sp) } }
            if (data.homeRoster.isNotEmpty() || data.awayRoster.isNotEmpty()) {
                item { Text("阵容", color = c.secondary, fontSize = 13.sp) }
                items(data.homeRoster + data.awayRoster, key = { "${it.id}:${it.name}" }) { player ->
                    Text(player.name, color = c.text, modifier = Modifier.fillMaxWidth().clickable {
                        onOpenPlayer(pluginId, player.id, null, match?.leagueId)
                    }.padding(vertical = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            data.news.forEach { news ->
                item(key = "news:${news.id}") {
                    Text(news.title, color = c.text, modifier = Modifier.fillMaxWidth().clickable {
                        onOpenNews(pluginId, news.id, match?.leagueId)
                    }.padding(vertical = 6.dp))
                }
            }
            item { SportsBlocksContent(data.blocks) }
        }
    }
}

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
    val context = androidx.compose.ui.platform.LocalContext.current
    val followStore = remember { SportsFollowStore(context) }
    var followTick by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(pluginId, teamId, leagueId, retry) { vm.loadTeam(pluginId, teamId, leagueId) }
    val detail = state.value
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { TextButton(onClick = onBack) { Text("返回") } }
        item {
            Text(detail?.team?.name ?: "球队详情", color = IdjThemeColors.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            detail?.team?.let { team ->
                val following = remember(followTick, team.id) { followStore.isFollowing(SportsEntityKey(pluginId, team.id)) }
                TextButton(onClick = {
                    followStore.toggle(SportsEntityKey(pluginId, team.id))
                    followTick++
                }) { Text(if (following) "已关注球队" else "关注球队") }
            }
        }
        item { LoadingOrErrorContent(state.loading, state.error) { retry++ } }
        detail?.description?.let { item { Text(it, color = IdjThemeColors.secondary) } }
        detail?.let {
            item { Text("阵容", color = IdjThemeColors.secondary, fontSize = 13.sp) }
            items(it.roster, key = { it.id }) { player ->
                Text(player.name, color = IdjThemeColors.text, modifier = Modifier.fillMaxWidth().clickable {
                    onOpenPlayer(pluginId, player.id, teamId, leagueId)
                }.padding(vertical = 7.dp))
            }
            item { Text("近期比赛", color = IdjThemeColors.secondary, fontSize = 13.sp) }
            items(it.matches, key = { it.id }) { match ->
                Text(match.title, color = IdjThemeColors.text, modifier = Modifier.fillMaxWidth().clickable {
                    onOpenMatch(pluginId, match.id, match.leagueId ?: leagueId)
                }.padding(vertical = 7.dp))
            }
            item { SportsBlocksContent(it.blocks) }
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
    val detail = state.value
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { TextButton(onClick = onBack) { Text("返回") } }
        item { Text(detail?.player?.name ?: "球员详情", color = IdjThemeColors.text, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
        item { LoadingOrErrorContent(state.loading, state.error) { retry++ } }
        detail?.team?.name?.let { item { Text("球队：$it", color = IdjThemeColors.secondary) } }
        detail?.description?.let { item { Text(it, color = IdjThemeColors.secondary) } }
        detail?.stats?.forEach { stat -> item { Text("${stat.label}: ${stat.value}", color = IdjThemeColors.text) } }
        detail?.career?.forEach { row -> item { Text("${row.label}: ${row.value}", color = IdjThemeColors.text) } }
        detail?.let { item { SportsBlocksContent(it.blocks) } }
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
    val news = state.value
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { TextButton(onClick = onBack) { Text("返回") } }
        item { Text(news?.title ?: "资讯", color = IdjThemeColors.text, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
        item { LoadingOrErrorContent(state.loading, state.error) { retry++ } }
        news?.source?.let { item { Text("来源：$it", color = IdjThemeColors.secondary, fontSize = 12.sp) } }
        news?.summary?.let { item { Text(it, color = IdjThemeColors.text) } }
        news?.let { item { SportsBlocksContent(it.blocks) } }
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

@Composable
private fun LoadingOrErrorContent(loading: Boolean, error: String?, onRetry: () -> Unit) {
    if (loading) CircularProgressIndicator(color = IdjThemeColors.accent)
    error?.let {
        Text(it, color = IdjThemeColors.danger)
        TextButton(onClick = onRetry) { Text("重试") }
    }
}

@Composable
internal fun SportsStandingsContent(section: SportsSection<SportsStandings>) {
    if (section.loading) CircularProgressIndicator(color = IdjThemeColors.accent)
    section.error?.let { Text(it, color = IdjThemeColors.danger) }
    section.data?.groups?.forEach { group ->
        group.name?.let { Text(it, color = IdjThemeColors.text, fontWeight = FontWeight.Bold) }
        Row(Modifier.horizontalScroll(rememberScrollState()).fillMaxWidth()) {
            Column(Modifier.width(120.dp)) {
                Text("球队", color = IdjThemeColors.secondary, fontSize = 12.sp)
                group.rows.forEach { Text(it.team.name, color = IdjThemeColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            group.columns.forEach { column ->
                Column(Modifier.width(if (column.width == "wide") 110.dp else 72.dp)) {
                    Text(column.label, color = IdjThemeColors.secondary, fontSize = 12.sp)
                    group.rows.forEach { Text(it.values[column.key].orEmpty(), color = IdjThemeColors.text) }
                }
            }
        }
    }
    if (!section.loading && section.data?.groups.orEmpty().isEmpty() && section.error == null) Text("暂无排名数据", color = IdjThemeColors.secondary)
}

@Composable
internal fun SportsNewsPreviewContent(section: SportsSection<SportsNewsPage>, onOpenNews: ((String) -> Unit)? = null) {
    if (section.loading) CircularProgressIndicator(color = IdjThemeColors.accent)
    section.error?.let { Text(it, color = IdjThemeColors.danger) }
    section.data?.items.orEmpty().take(3).forEach { news ->
        Column(
            Modifier.fillMaxWidth()
                .then(if (onOpenNews == null) Modifier else Modifier.clickable { onOpenNews(news.id) })
                .padding(vertical = 6.dp),
        ) {
            Text(news.title, color = IdjThemeColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            news.summary?.let { Text(it, color = IdjThemeColors.secondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
    if (!section.loading && section.data?.items.orEmpty().isEmpty() && section.error == null) {
        Text("暂无资讯数据", color = IdjThemeColors.secondary)
    }
}

@Composable
private fun SportsBlocksContent(blocks: List<SportsBlock>) {
    if (blocks.isNotEmpty()) SportsBlocks(blocks)
}

private fun tabLabel(tab: String): String = when (tab) {
    "matches" -> "赛程"
    "standings" -> "排名"
    "teams" -> "球队"
    "news" -> "资讯"
    else -> tab
}
