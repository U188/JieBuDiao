package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.PluginException
import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsLine
import com.iduanju.jiebudiao.ui.components.EditorialMasthead
import com.iduanju.jiebudiao.ui.components.EditorialSectionHeader
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import androidx.compose.foundation.gestures.detectTapGestures

private data class SportsPluginHome(
    val id: String,
    val name: String,
    val leagues: List<SportsLeague>,
    val matches: List<SportsMatch>,
    val error: String? = null,
    val leaguesError: String? = null,
    val matchesError: String? = null,
)

@Composable
fun SportsHomeScreen(
    onInstall: () -> Unit,
    onOpenLeague: (String, String) -> Unit,
    onOpenMatch: (String, String, String?) -> Unit,
) {
    val app = IdjApp.instance
    val c = IdjThemeColors
    var revision by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var pages by remember { mutableStateOf<List<SportsPluginHome>>(emptyList()) }
    var heroIndex by remember { mutableIntStateOf(0) }
    var heroPressed by remember { mutableStateOf(false) }
    val reduceMotion = LocalReduceMotion.current
    val context = LocalContext.current
    val television = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
        android.content.res.Configuration.UI_MODE_TYPE_TELEVISION

    LaunchedEffect(revision, app.plugins.plugins.toList()) {
        loading = true
        val installed = app.plugins.plugins.filter { it.enabled && it.type == "sports" && (!it.adult || app.cms.adultUnlocked) }
        pages = withContext(Dispatchers.IO) {
            installed.map { plugin ->
                try {
                    val provider = app.plugins.sports(plugin.id)
                    val leagues = runCatching { provider.ensureReady() }
                    val matches = runCatching { provider.matches() }
                    SportsPluginHome(
                        plugin.id,
                        plugin.name,
                        leagues.getOrDefault(emptyList()),
                        matches.getOrDefault(emptyList()),
                        leaguesError = leagues.exceptionOrNull()?.message,
                        matchesError = matches.exceptionOrNull()?.message,
                    )
                } catch (e: Exception) {
                    SportsPluginHome(plugin.id, plugin.name, emptyList(), emptyList(), e.message ?: "赛事数据读取失败")
                }
            }
        }
        loading = false
    }

    val liveHero = pages.flatMap { page ->
        page.matches.filter { it.isLive }.map { page.id to (page.name to it) }
    }.sortedBy { it.second.second.kickoffMs }.take(10)
    LaunchedEffect(liveHero.size, heroPressed, reduceMotion, television) {
        if (liveHero.size > 1 && !heroPressed && !reduceMotion && !television) {
            while (true) {
                delay(6_000)
                heroIndex = (heroIndex + 1) % liveHero.size
            }
        }
    }
    val hero = liveHero.getOrNull(heroIndex.coerceAtMost((liveHero.size - 1).coerceAtLeast(0)))

    LazyColumn(Modifier.fillMaxSize().background(c.bg), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            EditorialMasthead("赛事中心", Modifier.padding(horizontal = Gutter)) {
                TextButton(onClick = { revision++ }, enabled = !loading) { Text("刷新", style = IdjType.action) }
            }
        }
        if (loading) item {
            CircularProgressIndicator(Modifier.padding(24.dp), color = c.accent)
        }
        if (!loading && hero != null) item(key = "live_hero") {
            val (pluginId, namedMatch) = hero
            val (pluginName, match) = namedMatch
            Column(
                Modifier.padding(horizontal = Gutter).background(SportsPanel).pointerInput(pluginId, match.id) {
                    detectTapGestures(
                        onPress = {
                            heroPressed = true
                            tryAwaitRelease()
                            heroPressed = false
                        },
                        onTap = { onOpenMatch(pluginId, match.id, match.leagueId) },
                    )
                }.padding(18.dp),
            ) {
                MatchStatus(match, pluginName)
                Spacer(Modifier.height(10.dp))
                Text(match.title, color = c.text, style = IdjType.sectionTitle)
                match.nbaScore?.let { Text(it, color = c.text, style = IdjType.matchScore) }
            }
        }
        if (!loading && pages.isEmpty()) item {
            SportsNotice("安装赛事插件，查看联赛和赛程", action = "插件中心", onAction = onInstall)
        }
        if (!loading && pages.isNotEmpty() && pages.all {
                it.error == null && it.leaguesError == null && it.matchesError == null && it.leagues.isEmpty() && it.matches.isEmpty()
            }) item {
            SportsNotice("暂无赛事数据")
        }
        items(pages, key = { it.id }) { page ->
            Column(Modifier.padding(horizontal = Gutter)) {
                EditorialSectionHeader(page.name)
                if (page.error != null) {
                    Text(page.error, color = c.danger, style = IdjType.meta, modifier = Modifier.padding(top = 8.dp))
                    SportsAction("重试") { revision++ }
                } else {
                    page.leagues.forEach { league ->
                        TextButton(onClick = { onOpenLeague(page.id, league.id) }) {
                            Text(league.name, color = c.accent, style = IdjType.action)
                        }
                    }
                    page.leaguesError?.let { message ->
                        Text(message, color = c.danger, style = IdjType.meta, modifier = Modifier.padding(top = 8.dp))
                        SportsAction("重试") { revision++ }
                    }
                    if (page.matches.isNotEmpty()) {
                        HorizontalDivider(color = Rule, thickness = .5.dp)
                        page.matches.sortedWith(compareBy<SportsMatch> { it.status != "live" }.thenBy { it.kickoffMs })
                            .forEach { match ->
                                ScheduleRow(match, { onOpenMatch(page.id, match.id, match.leagueId) })
                            }
                    }
                    page.matchesError?.let { message ->
                        Text(message, color = c.danger, style = IdjType.meta, modifier = Modifier.padding(top = 8.dp))
                        SportsAction("重试") { revision++ }
                    }
                    if (page.leaguesError == null && page.matchesError == null && page.leagues.isEmpty() && page.matches.isEmpty()) {
                        Text("暂无赛事数据", color = c.secondary, style = IdjType.meta, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun SportsDestinationScreen(
    pluginId: String,
    leagueId: String?,
    matchId: String?,
    onBack: () -> Unit,
    onPlayLine: (String, String, String) -> Unit = { _, _, _ -> },
    onOpenMatch: (String, String, String?) -> Unit = { _, _, _ -> },
    onOpenTeams: (String, String) -> Unit = { _, _ -> },
    onOpenNews: (String, String?) -> Unit = { _, _ -> },
) {
    val app = IdjApp.instance
    val c = IdjThemeColors
    var revision by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf<SportsMatch?>(null) }
    var matches by remember { mutableStateOf<List<SportsMatch>>(emptyList()) }
    var lines by remember { mutableStateOf<List<SportsLine>>(emptyList()) }
    var showLinePicker by remember { mutableStateOf(false) }

    LaunchedEffect(pluginId, leagueId, matchId, revision) {
        loading = true
        error = null
        try {
            withContext(Dispatchers.IO) {
                val provider = app.plugins.sports(pluginId)
                provider.ensureReady()
                if (matchId != null) {
                    val hasMatchCapability = provider.supports("match")
                    showLinePicker = hasMatchCapability && provider.supports("play")
                    val match = if (hasMatchCapability) {
                        provider.match(matchId, leagueId)
                    } else {
                        provider.matches(leagueId).firstOrNull { it.id == matchId }
                            ?: throw PluginException("E_NOT_FOUND", "Match is not available in this league")
                    }
                    detail = match
                    title = match.title
                    matches = emptyList()
                    lines = if (showLinePicker) match.lines else emptyList()
                } else {
                    title = provider.ensureReady().firstOrNull { it.id == leagueId }?.name.orEmpty()
                    matches = provider.matches(leagueId)
                    lines = emptyList()
                }
            }
        } catch (e: Exception) {
            error = e.message ?: "赛事请求失败"
        }
        loading = false
    }

    SportsPage(title.ifEmpty { "赛事" }, onBack) {
        if (loading) CircularProgressIndicator(Modifier.padding(20.dp), color = c.accent)
        if (matchId != null && !loading && error == null) {
            detail?.let { match ->
                ScheduleRow(match, open = null)
            }
        }
        error?.let {
            Text(it, color = c.danger, style = IdjType.meta, modifier = Modifier.padding(Gutter))
            SportsAction("重试") { revision++ }
        }
        if (matchId != null && !loading && error == null && showLinePicker) {
            SectionTitle("可用线路")
            lines.forEach { line ->
                Row(Modifier.fillMaxWidth().clickable {
                    onPlayLine(pluginId, matchId, line.id)
                }.padding(horizontal = Gutter, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(line.name, color = c.text, style = IdjType.body, modifier = Modifier.weight(1f))
                    Text("${line.kind} · 播放", color = c.accent, style = IdjType.action)
                }
                HorizontalDivider(color = Rule, thickness = .5.dp)
            }
            if (lines.isEmpty()) SportsNotice("暂无可用线路")
        } else if (matchId == null && !loading && error == null) {
            LazyColumn(Modifier.fillMaxSize()) {
                if (matches.isEmpty()) item {
                    SportsNotice("暂无比赛")
                }
                items(matches.sortedWith(compareBy<SportsMatch> { it.status != "live" }.thenBy { it.kickoffMs }), key = { it.id }) { match ->
                    ScheduleRow(match, { onOpenMatch(pluginId, match.id, leagueId) })
                }
            }
        }
    }
}
