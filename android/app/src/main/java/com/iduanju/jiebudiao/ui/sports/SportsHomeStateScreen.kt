package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.ui.home.rootBottomInset
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.GlassPullToRefresh
import com.iduanju.jiebudiao.ui.components.EditorialMasthead
import com.iduanju.jiebudiao.ui.components.SourcePicker
import com.iduanju.jiebudiao.ui.components.DesignTokens
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.delay
import java.time.ZoneId

@Composable
internal fun rememberSportsTime(): Long {
    val time by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(60_000L - value % 60_000L)
            value = System.currentTimeMillis()
        }
    }
    return time
}

@Composable
fun SportsHomeStateScreen(
    owner: ViewModelStoreOwner,
    onInstall: () -> Unit,
    onOpenReplays: (Map<String, String>) -> Unit,
    onOpenLeague: (String, String) -> Unit,
    onOpenStandings: (String, String) -> Unit,
    onOpenNewsList: (String, String) -> Unit,
    onOpenTeam: (String, String, String?) -> Unit,
    onOpenSchedule: (Map<String, String>) -> Unit,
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
    val today = sportsTodayDate()
    val home = remember(sources, today, now, ZoneId.systemDefault()) { sportsHome(sources, today, now) }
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
        if (single == null) onOpenSchedule(ids) else onOpenLeague(single.key, single.value)
    }
    val loading = state.loading || sources.any { it.matches.loading } || (enabled.isNotEmpty() && sources.isEmpty() && state.error == null)
    val failed = sources.any { it.leagues.error != null || it.matches.error != null }
    var focused by rememberSaveable(state.leagueKey) { mutableStateOf<String?>(null) }
    val playGame = key(state.leagueKey) { rememberGamePlayback(onPlayLine) }
    val openGame: (SportsCluster) -> Unit = { game ->
        val row = game.primary
        onOpenMatch(row.source.pluginId, row.match.id, row.match.leagueId)
    }
    LifecycleResumeEffect(vm, today) {
        vm.openHome(sportsTodayDate())
        vm.setHomeVisible(true)
        onPauseOrDispose { vm.setHomeVisible(false) }
    }
    ProvideTextStyle(IdjType.body.copy(color = Ivory)) {
        Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
            GlassPullToRefresh(state.loading, {
                vm.reloadHome()
                replays.forEach { it.load(refresh = true) }
            }, Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = DesignTokens.Editorial.maxContent + Gutter * 2)
                    .fillMaxWidth(), state = list, contentPadding = PaddingValues(bottom = rootBottomInset())) {
                    item(key = "masthead") {
                        EditorialMasthead("赛事中心", Modifier.padding(horizontal = Gutter)) {
                            SourcePicker(options, selected, { it.label }, onSelect = { league ->
                                list.requestScrollToItem(0)
                                vm.selectHomeLeague(league.key)
                            }, onManage = if (options.isEmpty() && !loading) onInstall else null, pickerTitle = "切换联赛")
                        }
                    }
                    if (home.featured.isNotEmpty()) item(key = "featured") {
                        FeaturedGames(home.featured, focused, { focused = it }, openGame, playGame)
                    }
                    item {
                        SectionTitle("今日赛程", "全部赛程".takeIf { ids.isNotEmpty() }, openSchedule)
                        sources.forEach { source ->
                            SportsSectionNotice(source.pluginName, source.leagues, source.matches, onRetry = vm::reloadHome)
                        }
                    }
                    if (home.schedule.isEmpty()) item {
                        when {
                            enabled.isEmpty() -> SportsNotice("${if (installed.isEmpty()) "安装" else "启用"}赛事插件，查看赛程", action = "插件中心", onAction = onInstall)
                            loading -> SportsNotice("正在加载赛程…", loading = true)
                            failed -> Unit
                            ids.isEmpty() -> SportsNotice("当前赛事源未提供联赛", action = "插件中心", onAction = onInstall)
                            else -> SportsNotice("今日暂无比赛")
                        }
                    }
                    items(home.schedule.take(4), key = { it.focusKey }) { game ->
                        ScheduleRow(game.primary.match, { openGame(game) })
                    }
                    item(key = "replays") {
                        SectionTitle("往日录像", "更多录像".takeIf { ids.isNotEmpty() }) { onOpenReplays(ids) }
                        when {
                            ids.isNotEmpty() -> ReplayPreview(replays, onInstall, onOpenMatch, onPlayLine)
                            loading -> SportsNotice("正在加载联赛…", loading = true)
                            failed -> SportsNotice("联赛加载失败", onAction = vm::reloadHome)
                            else -> SportsNotice("请安装或启用提供录像的赛事插件", action = "插件中心", onAction = onInstall)
                        }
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
                    home.news.firstOrNull()?.let { (source, article) ->
                        val leagueId = requireNotNull(source.activeLeagueId)
                        item(key = "news") {
                            SectionTitle("最新资讯", "更多资讯") { onOpenNewsList(source.pluginId, leagueId) }
                            NewsRow(article, source.pluginId, leagueId, onOpenNews)
                        }
                    }
                    sources.forEach { source ->
                        source.news?.takeIf { it.error != null || it.offline || it.stale }?.let { news ->
                            item { SportsSectionNotice("${source.pluginName} · 资讯", news, onRetry = vm::reloadHome) }
                        }
                    }
                }
            }
        }
    }
}
