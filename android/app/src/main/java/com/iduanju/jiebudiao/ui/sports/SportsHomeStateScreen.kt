package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.dsCard
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

private data class SportsHeroMatch(
    val pluginId: String,
    val pluginName: String,
    val match: SportsMatch,
)

@Composable
fun SportsHomeStateScreen(
    onInstall: () -> Unit,
    onOpenLeague: (String, String) -> Unit,
    onOpenMatch: (String, String, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
) {
    val app = IdjApp.instance
    val context = androidx.compose.ui.platform.LocalContext.current
    val vm: SportsViewModel = viewModel(key = "sports-home-state") { SportsViewModel(app.plugins, context.applicationContext) }
    val state by vm.home.collectAsState()
    val reduceMotion = LocalReduceMotion.current
    val television = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
        android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
    var heroIndex by remember { mutableIntStateOf(0) }
    var heroPressed by remember { mutableStateOf(false) }
    var reminderSettingsVisible by remember { mutableStateOf(false) }
    val heroScope = rememberCoroutineScope()
    val followStore = remember { SportsFollowStore(context) }
    val reminderScheduler = remember { SportsReminderScheduler(context) }
    val liveHero = state.sources.flatMap { source ->
        source.matches.data.orEmpty()
            .filter { it.status == "live" }
            .map { SportsHeroMatch(source.pluginId, source.pluginName, it) }
    }.sortedWith(compareBy<SportsHeroMatch> { it.match.kickoffMs }.thenBy { it.pluginId }).take(10)
    var heroMatchKey by remember { mutableStateOf<String?>(null) }
    val liveHeroKeys = liveHero.map { "${it.pluginId}:${it.match.id}" }
    LaunchedEffect(liveHeroKeys) {
        val preservedIndex = heroMatchKey?.let(liveHeroKeys::indexOf) ?: -1
        heroIndex = if (preservedIndex >= 0) {
            preservedIndex
        } else {
            heroIndex.coerceIn(0, (liveHero.size - 1).coerceAtLeast(0))
        }
        heroMatchKey = liveHero.getOrNull(heroIndex)?.let { "${it.pluginId}:${it.match.id}" }
    }
    LaunchedEffect(liveHero.size, reduceMotion, television, heroPressed) {
        if (liveHero.size > 1 && !reduceMotion && !television && !heroPressed) {
            while (true) {
                delay(6_000)
                heroIndex = (heroIndex + 1) % liveHero.size
            }
        }
    }
    val hero = liveHero.getOrNull(heroIndex.coerceAtMost((liveHero.size - 1).coerceAtLeast(0)))
    LaunchedEffect(hero?.pluginId, hero?.match?.id) {
        heroMatchKey = hero?.let { "${it.pluginId}:${it.match.id}" }
    }
    LaunchedEffect(Unit) { vm.loadHome() }
    DisposableEffect(vm) {
        vm.setHomeVisible(true)
        onDispose { vm.setHomeVisible(false) }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 110.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("赛事", color = IdjThemeColors.text, fontSize = 30.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = vm::reloadHome) { Text("刷新") }
            }
        }
        item {
            TextButton(onClick = { reminderSettingsVisible = true }) {
                Text("提醒提前量：${reminderScheduler.leadMinutes()} 分钟")
            }
        }
        if (hero != null) item(key = "live_hero:${hero.pluginId}:${hero.match.id}") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .dsCard()
                    .clickable { onOpenMatch(hero.pluginId, hero.match.id, hero.match.leagueId) }
                    .pointerInput(hero.pluginId, hero.match.id, liveHero.size) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var lastX = down.position.x
                            var dragX = 0f
                            var dragConsumed = false
                            heroPressed = true
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    val deltaX = change.position.x - lastX
                                    lastX = change.position.x
                                    dragX += deltaX
                                    if (abs(dragX) > 8f) {
                                        dragConsumed = true
                                        change.consume()
                                    }
                                }
                                if (dragConsumed && liveHero.size > 1 && abs(dragX) > 48f) {
                                    heroIndex = (heroIndex + if (dragX < 0) 1 else liveHero.size - 1) % liveHero.size
                                }
                            } finally {
                                heroScope.launch {
                                    delay(3_000)
                                    heroPressed = false
                                }
                            }
                        }
                    }
                    .padding(16.dp),
            ) {
                Text("LIVE · ${hero.pluginName}", color = IdjThemeColors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(hero.match.title, color = IdjThemeColors.text, fontSize = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp))
                Text(hero.match.period ?: hero.match.status, color = IdjThemeColors.secondary, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp))
                TextButton(onClick = { onOpenMatch(hero.pluginId, hero.match.id, hero.match.leagueId) }) {
                    Text("看直播", color = IdjThemeColors.accent)
                }
                if (liveHero.size > 1) {
                    Text("${heroIndex.coerceAtMost(liveHero.lastIndex) + 1} / ${liveHero.size}", color = IdjThemeColors.secondary,
                        fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        val followedKeys = followStore.followedKeys()
        val followedMatches = state.sources.flatMap { source ->
            source.matches.data.orEmpty()
                .filter { match ->
                    listOfNotNull(match.homeSide?.id, match.awaySide?.id)
                        .any { teamId -> SportsEntityKey(source.pluginId, teamId) in followedKeys }
                }
                .map { match -> source to match }
        }.distinctBy { (source, match) -> "${source.pluginId}:${match.id}" }
        if (followedKeys.isNotEmpty()) item(key = "sports:followed") {
            Text("我关注的", color = IdjThemeColors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (followedMatches.isEmpty()) {
                Text("关注球队的比赛会在刷新后显示", color = IdjThemeColors.secondary, fontSize = 13.sp)
            } else {
                followedMatches.forEach { (source, match) ->
                    Column(
                        Modifier.fillMaxWidth().clickable {
                            onOpenMatch(source.pluginId, match.id, match.leagueId)
                        }.padding(vertical = 6.dp),
                    ) {
                        Text(match.title, color = IdjThemeColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${match.period ?: match.status} · ${source.pluginName}", color = IdjThemeColors.secondary, fontSize = 12.sp)
                    }
                }
            }
        }
        if (state.loading && state.sources.isEmpty()) item { CircularProgressIndicator(color = IdjThemeColors.accent) }
        if (!state.loading && state.sources.isEmpty()) item {
            val installed = app.plugins.plugins.any { it.enabled && it.type == "sports" && (!it.adult || app.cms.adultUnlocked) }
            Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (installed) "赛事数据暂不可用" else "还没有赛事插件", color = IdjThemeColors.text, fontSize = 18.sp)
                Text(if (installed) "请检查插件状态后重试。" else "安装赛事插件后，这里会显示联赛和赛程。", color = IdjThemeColors.secondary, modifier = Modifier.padding(top = 8.dp))
                TextButton(onClick = if (installed) vm::loadHome else onInstall) { Text(if (installed) "重试" else "前往插件中心") }
            }
        }
        state.sources.forEach { source ->
            val previewLeague = source.leagues.data.orEmpty().firstOrNull { league ->
                source.standings?.data?.groups?.isNotEmpty() == true || source.news?.data?.items?.isNotEmpty() == true
            }
            source.standings?.let { standings ->
                if (standings.data?.groups.orEmpty().isNotEmpty() || standings.loading || standings.error != null) {
                    item(key = "${source.pluginId}:standings:preview") {
                        Text("排名${previewLeague?.let { " · ${it.name}" }.orEmpty()}", color = IdjThemeColors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        SportsStandingsContent(standings)
                        if (standings.offline || standings.stale) Text("离线数据", color = IdjThemeColors.secondary, fontSize = 11.sp)
                    }
                }
            }
            source.news?.let { news ->
                if (news.data?.items.orEmpty().isNotEmpty() || news.loading || news.error != null) {
                    item(key = "${source.pluginId}:news:preview") {
                        Text("最新资讯", color = IdjThemeColors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        SportsNewsPreviewContent(news) { newsId -> onOpenNews(source.pluginId, newsId, previewLeague?.id) }
                        if (news.offline || news.stale) Text("离线数据", color = IdjThemeColors.secondary, fontSize = 11.sp)
                    }
                }
            }
            source.leagues.data.orEmpty().forEach { league ->
                item(key = "${source.pluginId}:league:${league.id}") {
                    Text(league.name, color = IdjThemeColors.text, modifier = Modifier
                        .fillMaxWidth().clickable { onOpenLeague(source.pluginId, league.id) }.padding(vertical = 9.dp))
                }
            }
            source.matches.data.orEmpty().sortedWith(compareBy<com.iduanju.jiebudiao.core.plugin.SportsMatch> { it.status != "live" }.thenBy { it.kickoffMs }).forEach { match ->
                item(key = "${source.pluginId}:match:${match.id}") {
                    Column(Modifier.fillMaxWidth().clickable { onOpenMatch(source.pluginId, match.id, match.leagueId) }.padding(vertical = 9.dp)) {
                        Text(match.title, color = IdjThemeColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${match.period ?: match.status} · ${source.pluginName}", color = IdjThemeColors.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            source.leagues.error?.let { error -> item(key = "${source.pluginId}:leagues:error") { Text("${source.pluginName}：$error", color = IdjThemeColors.danger) } }
            source.matches.error?.let { error -> item(key = "${source.pluginId}:matches:error") { Text("${source.pluginName}：$error", color = IdjThemeColors.danger) } }
            if (source.leagues.offline || source.matches.offline || source.standings?.offline == true || source.news?.offline == true) {
                item(key = "${source.pluginId}:offline") { Text("${source.pluginName}：离线数据", color = IdjThemeColors.secondary, fontSize = 11.sp) }
            }
        }
    }
    if (reminderSettingsVisible) {
        AlertDialog(
            onDismissRequest = { reminderSettingsVisible = false },
            title = { Text("开赛提醒") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0, 5, 15, 30, 60).forEach { minutes ->
                        TextButton(onClick = {
                            reminderScheduler.setLeadMinutes(minutes)
                            reminderSettingsVisible = false
                        }) {
                            Text(if (minutes == 0) "开赛时提醒" else "提前 $minutes 分钟")
                        }
                    }
                }
            },
            confirmButton = {},
        )
    }
}
