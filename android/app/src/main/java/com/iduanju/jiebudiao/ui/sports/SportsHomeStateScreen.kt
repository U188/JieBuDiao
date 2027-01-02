package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.ui.theme.homeBackground

import com.iduanju.jiebudiao.ui.home.rootBottomInset
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.GlassPullToRefresh
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun rememberSportsTime(): Long {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val time by produceState(System.currentTimeMillis(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = System.currentTimeMillis()
                delay(60_000L - value % 60_000L)
            }
        }
    }
    return time
}

@Composable
internal fun SportsHomeStateScreen(
    owner: ViewModelStoreOwner,
    onInstall: () -> Unit,
    onOpenReplays: (Map<String, String>) -> Unit,
    onOpenLeague: (String, String, String) -> Unit,
    onOpenStandings: (String, String) -> Unit,
    onOpenNewsList: (Map<String, String>) -> Unit,
    onOpenGame: (SportsCluster, String) -> Unit,
    onOpenTeam: (String, String, String?) -> Unit,
    onOpenSchedule: (Map<String, String>, String) -> Unit,
    onOpenMatch: (String, String, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
    onPlayLine: (String, String, String) -> Unit,
) {
    val app = IdjApp.instance
    val context = LocalContext.current
    val installed = app.plugins.plugins.filter { it.type == "sports" && (!it.adult || app.cms.adultUnlocked) }
    val enabled = installed.filter { it.enabled }.associate { it.id to (it.version to it.entryHash) }
    val vm: SportsViewModel = viewModel(owner, key = "sports-home-state:$enabled") { SportsViewModel(app.plugins, context.applicationContext, enabled.keys) }
    val state by vm.home.collectAsState()
    val sources = state.sources.filter { it.pluginId in enabled }
    val now = rememberSportsTime()
    val today = LocalDate.now()
    val date = LocalDate.parse(state.selectedDate)
    val home = remember(sources, date, now, ZoneId.systemDefault()) { sportsHome(sources, state.selectedDate, now) }
    val options = remember(sources) { leagueOptions(sources) }
    val selected = options.firstOrNull { it.key == state.leagueKey }
    val ids = selected?.ids.orEmpty()
    val replays = replayModels(ids, owner)
    LifecycleResumeEffect(replays) {
        val nowMs = System.currentTimeMillis()
        replays.forEach { model ->
            val updated = model.feed.updatedAt
            if (updated != null && nowMs - updated >= SportsCache.REPLAY_PREVIEW_TTL_MS) model.load(refresh = true)
        }
        onPauseOrDispose { }
    }
    val list = rememberLazyListState()
    com.iduanju.jiebudiao.ui.ExpandDockAtTop(list)
    val openSchedule: () -> Unit = {
        val single = ids.entries.singleOrNull()
        if (single == null) onOpenSchedule(ids, state.selectedDate) else onOpenLeague(single.key, single.value, state.selectedDate)
    }
    val loading = state.loading || sources.any { it.matches.loading } || (enabled.isNotEmpty() && sources.isEmpty() && state.error == null)
    val failed = state.error != null || sources.any { it.leagues.error != null || it.matches.error != null }
    val noSnapshot = sources.none { it.activeLeagueId != null && it.matches.data != null }
    var focused by rememberSaveable(state.leagueKey, state.selectedDate) { mutableStateOf<String?>(null) }
    val featured = home.dayFeatured
    val index = featured.indexOfFirst { it.focusKey == focused }.coerceAtLeast(0)
    val current = featured.getOrNull(index)
    LaunchedEffect(current?.focusKey) { if (current != null) focused = current.focusKey }
    var leaguesOpen by remember(options) { mutableStateOf(false) }
    val others = remember(home, current) {
        home.schedule.filterNot { it == current }.sortedBy { it.primary.match.kickoffMs.takeIf { time -> time > 0L } ?: Long.MAX_VALUE }
    }
    val action = key(state.leagueKey, state.selectedDate) { rememberHomeActions(now, rememberGamePlayback(onPlayLine)) }
    val changeDay: (String) -> Unit = { day ->
        if (day != state.selectedDate) {
            list.requestScrollToItem(0)
            vm.setHomeDate(day)
        }
    }
    val openGame: (SportsCluster) -> Unit = { game -> onOpenGame(game, state.selectedDate) }
    LifecycleResumeEffect(vm, today) {
        vm.openHome(sportsTodayDate())
        vm.setHomeVisible(true)
        onPauseOrDispose { vm.setHomeVisible(false) }
    }
    ProvideTextStyle(IdjType.body.copy(color = Ivory)) {
        Column(Modifier.fillMaxSize().homeBackground(Ink).statusBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            GlassPullToRefresh(state.loading && !noSnapshot, {
                vm.reloadHome()
                replays.forEach { it.load(refresh = true) }
            }, Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 620.dp)
                    .fillMaxWidth(), state = list, contentPadding = PaddingValues(bottom = rootBottomInset())) {
                    item(key = "masthead") {
                        SportsMasthead(options, selected, sources, leaguesOpen, { leaguesOpen = it }) { league ->
                            list.requestScrollToItem(0)
                            vm.selectHomeLeague(league.key)
                        }
                    }
                    if (noSnapshot && (loading || failed || ids.isEmpty())) {
                        item(key = "status") {
                            when {
                                enabled.isEmpty() -> HomeEmpty("${if (installed.isEmpty()) "安装" else "启用"}赛事插件，查看赛程", "插件中心", onClick = onInstall)
                                loading -> SportsPlaceholder("赛程")
                                failed -> HomeEmpty("赛程加载失败", "重试", failed = true, onClick = vm::reloadHome)
                                else -> HomeEmpty("当前赛事源未提供联赛", "插件中心", onClick = onInstall)
                            }
                        }
                        if (ids.isEmpty() || loading) return@LazyColumn
                    }
                    if (current != null) item(key = "featured") {
                        FeaturedGames(featured, index, { focused = featured[it].focusKey }, { openGame(current) }, action(current))
                    }
                    item(key = "dates") {
                        if (featured.size > 1) FocusMarks(featured.size, index)
                        SectionTitle(if (date == today) "今日赛程" else "${date.sportsDayName(today)}赛程", "全部赛程", openSchedule)
                        HomeDates(date, today, changeDay, home.schedule)
                        if (!noSnapshot) sources.forEach { source ->
                            SportsSectionNotice(source.pluginName, source.leagues, source.matches, onRetry = vm::reloadHome)
                        }
                        if (home.schedule.isEmpty() && !failed && !loading) {
                            val undated = sources.flatMap { it.matches.data.orEmpty() }.onlyUndatedOnOtherDay(state.selectedDate)
                            HomeEmpty(if (undated) "来源未提供比赛日期" else "${date.sportsDayName(today)}暂无比赛",
                                if (date == today) "查看明日赛程" else "回到今天") {
                                changeDay(if (date == today) today.plusDays(1).toString() else today.toString())
                            }
                        }
                    }
                    itemsIndexed(others, key = { _, game -> game.focusKey }) { slot, game ->
                        TimelineFixture(game.primary.match, slot == 0, slot == others.lastIndex, action(game), { openGame(game) })
                    }
                    item(key = "replays") {
                        ReplayPreview(replays, { onOpenReplays(ids) }, onOpenMatch, onPlayLine)
                    }
                    home.standings?.let { table ->
                        item(key = "standings") {
                            SectionTitle(if (table.groups.size > 1) "分区排名" else "联赛排名", "完整榜单") {
                                onOpenStandings(table.pluginId, table.leagueId)
                            }
                            val source = sources.first { it.pluginId == table.pluginId }
                            source.standings?.let { SportsSectionNotice(source.pluginName, it, onRetry = vm::reloadHome) }
                            RankingTable(table, preview = true, onOpenTeam)
                        }
                    } ?: sources.filter { it.standings?.error != null }.forEach { source ->
                        item { SportsSectionNotice("${source.pluginName} · 排名", requireNotNull(source.standings), onRetry = vm::reloadHome) }
                    }
                    if (home.news.isNotEmpty()) {
                        item(key = "news") {
                            SectionTitle("赛事资讯", "全部资讯") {
                                onOpenNewsList(ids.filter { (plugin, league) -> sources.any { source ->
                                    source.pluginId == plugin && source.leagues.data.orEmpty().any { it.id == league && "news" in it.tabs }
                                } })
                            }
                            home.news.take(2).forEachIndexed { position, (origin, article) ->
                                if (position > 0) HorizontalDivider(Modifier.padding(horizontal = HomeGutter), color = Rule)
                                NewsRow(article, origin.pluginId, origin.activeLeagueId, onOpenNews, home = true)
                            }
                        }
                    }
                    sources.forEach { source ->
                        source.news?.takeIf { it.error != null || it.offline || it.stale }?.let { news ->
                            item { SportsSectionNotice("${source.pluginName} · 资讯", news, onRetry = vm::reloadHome) }
                        }
                    }
                }
                if (leaguesOpen) {
                    val header = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "masthead" }
                    if (header != null) {
                        val top = with(LocalDensity.current) { (header.offset + header.size).coerceAtLeast(0).toDp() }
                        Spacer(Modifier.matchParentSize().padding(top = top).background(Color(0x38162937)))
                    }
                }
            }
        }
    }
}
