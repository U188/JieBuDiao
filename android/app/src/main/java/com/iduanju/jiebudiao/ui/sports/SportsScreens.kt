package com.iduanju.jiebudiao.ui.sports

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
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.PluginException
import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsLine
import com.iduanju.jiebudiao.core.plugin.SportsNews
import com.iduanju.jiebudiao.core.plugin.SportsPlayer
import com.iduanju.jiebudiao.core.plugin.SportsTeam
import com.iduanju.jiebudiao.ui.components.dsCard
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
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
                    SportsPluginHome(plugin.id, plugin.name, emptyList(), emptyList(), e.message ?: "璧涗簨鏁版嵁璇诲彇澶辫触")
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

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("璧涗簨", color = c.text, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { revision++ }, enabled = !loading) { Text("鍒锋柊") }
            }
        }
        if (loading) item {
            CircularProgressIndicator(Modifier.padding(24.dp), color = c.accent)
        }
        if (!loading && hero != null) item(key = "live_hero") {
            val (pluginId, namedMatch) = hero
            val (pluginName, match) = namedMatch
            Column(
                Modifier.padding(horizontal = 16.dp).dsCard().pointerInput(pluginId, match.id) {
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
                Text("LIVE 路 $pluginName", color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text(match.title, color = c.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(match.status, color = c.secondary, fontSize = 13.sp)
            }
        }
        if (!loading && pages.isEmpty()) item {
            Column(Modifier.padding(horizontal = 20.dp).dsCard().padding(18.dp)) {
                Text("No sports plugin installed", color = c.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Text("Install a sports plugin to see leagues and schedules here.", color = c.secondary, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onInstall) { Text("Open plugin center") }
            }
        }
        if (!loading && pages.isNotEmpty() && pages.all {
                it.error == null && it.leaguesError == null && it.matchesError == null && it.leagues.isEmpty() && it.matches.isEmpty()
            }) item {
            Text("鏆傛棤璧涗簨鏁版嵁", color = c.secondary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        }
        items(pages, key = { it.id }) { page ->
            Column(Modifier.padding(horizontal = 16.dp).dsCard().padding(14.dp)) {
                Text(page.name, color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (page.error != null) {
                    Text(page.error, color = c.danger, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    TextButton(onClick = { revision++ }) { Text("閲嶈瘯") }
                } else {
                    page.leagues.forEach { league ->
                        TextButton(onClick = { onOpenLeague(page.id, league.id) }) {
                            Text(league.name, color = c.accent)
                        }
                    }
                    page.leaguesError?.let { message ->
                        Text(message, color = c.danger, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                        TextButton(onClick = { revision++ }) { Text("Retry") }
                    }
                    if (page.matches.isNotEmpty()) {
                        HorizontalDivider(color = c.cardBorder)
                        page.matches.sortedWith(compareBy<SportsMatch> { it.status != "live" }.thenBy { it.kickoffMs })
                            .forEach { match ->
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        onOpenMatch(page.id, match.id, match.leagueId)
                                    }.padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(match.title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                        Text(match.status, color = c.secondary, fontSize = 12.sp)
                                    }
                                    Text("·", color = c.secondary, fontSize = 20.sp)
                                }
                            }
                    }
                    page.matchesError?.let { message ->
                        Text(message, color = c.danger, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                        TextButton(onClick = { revision++ }) { Text("Retry") }
                    }
                    if (page.leaguesError == null && page.matchesError == null && page.leagues.isEmpty() && page.matches.isEmpty()) {
                        Text("鏆傛棤璧涗簨鏁版嵁", color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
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
            error = e.message ?: "璧涗簨璇锋眰澶辫触"
        }
        loading = false
    }

    Column(Modifier.fillMaxSize().padding(18.dp)) {
        TextButton(onClick = onBack) { Text("杩斿洖") }
        Text(title.ifEmpty { "璧涗簨" }, color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (loading) CircularProgressIndicator(Modifier.padding(20.dp), color = c.accent)
        if (matchId != null && !loading && error == null) {
            detail?.let { match ->
                Text(match.status, color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                if (match.home.isNotEmpty() || match.away.isNotEmpty()) {
                    Text(listOf(match.home, match.away).filter { it.isNotEmpty() }.joinToString(" vs "), color = c.text, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        error?.let {
            Text(it, color = c.danger, modifier = Modifier.padding(top = 12.dp))
            TextButton(onClick = { revision++ }) { Text("閲嶈瘯") }
        }
        if (matchId != null && !loading && error == null && showLinePicker) {
            Text("鍙敤绾胯矾", color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 18.dp))
            lines.forEach { line ->
                Row(Modifier.fillMaxWidth().clickable {
                    onPlayLine(pluginId, matchId, line.id)
                }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(line.name, color = c.text, modifier = Modifier.weight(1f))
                    Text("${line.kind} 路 鎾斁", color = c.accent, fontSize = 12.sp)
                }
                HorizontalDivider(color = c.cardBorder)
            }
            if (lines.isEmpty()) Text("鏆傛棤鍙敤绾胯矾", color = c.secondary, modifier = Modifier.padding(top = 8.dp))
        } else if (matchId == null && !loading && error == null) {
            LazyColumn(Modifier.fillMaxSize()) {
                if (matches.isEmpty()) item {
                    Text("鏆傛棤姣旇禌", color = c.secondary, modifier = Modifier.padding(vertical = 14.dp))
                }
                items(matches.sortedWith(compareBy<SportsMatch> { it.status != "live" }.thenBy { it.kickoffMs }), key = { it.id }) { match ->
                    Column(Modifier.fillMaxWidth().clickable {
                        onOpenMatch(pluginId, match.id, leagueId)
                    }.padding(vertical = 10.dp)) {
                        Text(match.title, color = c.text, fontWeight = FontWeight.Medium)
                        Text(match.status, color = c.secondary, fontSize = 12.sp)
                    }
                    HorizontalDivider(color = c.cardBorder)
                }
            }
        }
    }
}
