package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.SportsLine
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.data.Catalog
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class SportsChoice(
    val plugin: String, val match: String, val line: SportsLine, val source: String,
    val leagueId: String?, val date: String? = null,
) {
    fun open(play: (String, String, String) -> Unit) {
        Catalog.rememberSportsFixture(plugin, match, leagueId, date, line.id)
        play(plugin, match, line.id)
    }
}

internal class SportsFixtureSelection : ViewModel() {
    private var rows by mutableStateOf(emptyList<SportsCenterRow>())
    private var versions = emptyMap<String, Pair<String, String?>>()

    fun select(game: SportsCluster) {
        val ids = game.members.map { it.source.pluginId }
        versions = IdjApp.instance.plugins.plugins.filter { it.id in ids }.associate { it.id to (it.version to it.entryHash) }
        rows = game.members.map { row ->
            row.copy(source = row.source.copy(matches = row.source.matches.copy(data = null), leagues = SportsSection(),
                standings = null, news = null))
        }
    }

    fun current(pluginId: String, matchId: String, leagueId: String?): SportsCluster? {
        val app = IdjApp.instance
        val members = rows.filter { row -> app.plugins.plugins.any { plugin ->
            plugin.id == row.source.pluginId && plugin.enabled && (!plugin.adult || app.cms.adultUnlocked) &&
                versions[plugin.id] == (plugin.version to plugin.entryHash)
        } }
        val primary = members.find { it.source.pluginId == pluginId && it.match.id == matchId && it.match.leagueId == leagueId }
            ?: return null
        return SportsCluster(primary, members)
    }
}

internal data class SportsCenterRow(val source: SportsHomeSource, val match: SportsMatch) {
    val key get() = SportsEntityKey(source.pluginId, match.id)
    fun choice(line: SportsLine) = SportsChoice(source.pluginId, match.id, line, source.pluginName, match.leagueId, source.scheduleDate)
    val category get() = when (match.sport?.lowercase()) {
        "football", "soccer", "足球" -> "足球"
        "basketball", "篮球" -> "篮球"
        "esports", "e-sports", "电竞" -> "电竞"
        else -> "更多"
    }

    fun matchesQuery(query: String): Boolean {
        val league = source.leagues.data?.find { it.id == match.leagueId }?.name
        return listOfNotNull(match.title, match.home, match.away, match.leagueName, league).any { it.contains(query, true) }
    }
}

internal fun SportsMatch.hasFollowedTeam(pluginId: String, teams: Set<SportsEntityKey>): Boolean =
    listOfNotNull(homeSide?.id, awaySide?.id).any { it.isNotBlank() && teams.follows(SportsEntityKey(pluginId, it, leagueId)) }

internal data class SportsCluster(val primary: SportsCenterRow, val members: List<SportsCenterRow>) {
    fun isStarred(stars: Set<SportsEntityKey>) = members.any { it.key in stars }

    fun toggleStar(stars: Set<SportsEntityKey>): Set<SportsEntityKey> =
        if (isStarred(stars)) stars - members.map { it.key }.toSet() else stars + primary.key

    fun hasFollowedTeam(teams: Set<SportsEntityKey>) = members.any { it.match.hasFollowedTeam(it.source.pluginId, teams) }

    fun followed(teams: Set<SportsEntityKey>, stars: Set<SportsEntityKey>, pinned: Set<SportsEntityKey>): Boolean =
        isStarred(stars) || hasFollowedTeam(teams) || members.any { row ->
            row.match.leagueId?.takeIf(String::isNotBlank)?.let { SportsEntityKey(row.source.pluginId, it) in pinned } == true
        }

    fun matchesQuery(query: String) = query.isBlank() || members.any { it.matchesQuery(query) }

    val choices get() = members.flatMap { row ->
        if (!row.source.canPlay) emptyList() else row.match.playbackLines().map(row::choice)
    }.sortedBy { (it.line.kind == "live") != primary.match.isLive }

    val availableChoices get() = choices.filter { choice ->
        members.any { it.source.pluginId == choice.plugin && choice.line in it.match.availablePlaybackLines() }
    }
}

private const val FIXTURE_WINDOW_MS = 600_000L
private data class SharedFixture(val sport: String, val id: String)

private fun SportsMatch.sharedFixture(): SharedFixture? {
    if (kickoffMs <= 0) return null
    val sportKey = sport?.trim()?.takeIf { it.length in 1..50 } ?: return null
    val id = globalId?.trim()?.takeIf { it.length in 3..200 } ?: return null
    if (id.substringBefore(':').isBlank() || id.substringAfter(':', "").isBlank()) return null
    return SharedFixture(sportKey.lowercase(), id)
}

internal fun sportsClusters(rows: List<SportsCenterRow>): List<SportsCluster> {
    val keyed = rows.distinctBy { it.key }.groupBy { it.match.sharedFixture() }
    val windows = keyed.flatMap { (fixture, candidates) ->
        if (fixture == null || candidates.size == 1) return@flatMap candidates.map { listOf(it) }
        val groups = mutableListOf<MutableList<SportsCenterRow>>()
        for (row in candidates.sortedBy { it.match.kickoffMs }) {
            val current = groups.lastOrNull()
            if (current == null || row.match.kickoffMs - current.first().match.kickoffMs > FIXTURE_WINDOW_MS) {
                groups += mutableListOf(row)
            } else current += row
        }
        groups.flatMap { group ->
            val sources = hashSetOf<String>()
            if (group.all { sources.add(it.source.pluginId) }) listOf(group) else group.map { listOf(it) }
        }
    }
    return windows.map { members ->
        val best = members.maxWith(compareBy<SportsCenterRow> { !it.source.matches.offline && !it.source.matches.stale }
            .thenBy { it.match.homeSide?.displayScore() != null && it.match.awaySide?.displayScore() != null }
            .thenBy { it.match.updatedAt ?: it.source.matches.fetchedAtMs ?: 0L })
        SportsCluster(best, members)
    }
}

internal fun SportsMatch.availablePlaybackLines(now: Long = System.currentTimeMillis()) = forDisplay(now).run {
    playbackLines().filter {
        when (it.kind) {
            "live" -> isLive
            "replay" -> phase == SportsPhase.FINISHED || (phase == SportsPhase.UNKNOWN && hasReplay)
            else -> false
        }
    }
}

internal val SportsCluster.playKind: String? get() = when {
    primary.match.isLive -> "live"
    primary.match.phase == SportsPhase.FINISHED -> "replay"
    else -> null
}

internal fun SportsCenterRow.offers(kind: String?): Boolean = when (kind) {
    "live" -> match.isLive && (source.canLoadMatch && match.hasLive || match.playbackLines().any { it.kind == "live" })
    "replay" -> match.phase == SportsPhase.FINISHED && (source.canLoadMatch && match.hasReplay || match.playbackLines().any { it.kind == "replay" })
    else -> false
}

internal val SportsCluster.playableRows get() = members.filter {
    it.source.canPlay && !it.source.matches.offline && it.offers(playKind)
}

internal fun SportsCluster.resolveChoices(detail: (SportsCenterRow) -> SportsMatch): List<SportsChoice> =
    playableRows.flatMap { row ->
        val match = row.match
        val lines = match.availablePlaybackLines().filter { it.kind == playKind }.ifEmpty {
            val result = detail(row)
            if (result.id != match.id || result.leagueId != null && result.leagueId != match.leagueId) return@flatMap emptyList()
            result.availablePlaybackLines().filter { it.kind == playKind }
        }
        lines.map(row::choice)
    }

@Composable
internal fun rememberGamePlayback(play: (String, String, String) -> Unit): (SportsCluster) -> Unit {
    var target by remember { mutableStateOf<SportsCluster?>(null) }
    target?.let { game ->
        var choices by remember(game) { mutableStateOf(emptyList<SportsChoice>()) }
        var error by remember(game) { mutableStateOf<String?>(null) }
        var attempt by remember(game) { mutableIntStateOf(0) }
        LaunchedEffect(game, attempt) {
            error = null
            val resolved = withContext(Dispatchers.IO) {
                game.resolveChoices { row ->
                    try {
                        val api = IdjApp.instance.plugins.sports(row.source.pluginId)
                        api.ensureReady()
                        check(api.supports("play"))
                        api.match(row.match.id, row.match.leagueId)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        row.match
                    }
                }
            }
            when (resolved.size) {
                0 -> error = "未能获取可用线路，请重试或查看比赛详情"
                1 -> {
                    target = null
                    resolved.single().open(play)
                }
                else -> choices = resolved
            }
        }
        SportsChoiceDialog(game.primary.match, choices, { target = null }, play, error, { attempt++ })
    }
    return { game ->
        val only = game.playableRows.singleOrNull()
        val direct = game.availableChoices.singleOrNull { it.plugin == only?.source?.pluginId && it.line.kind == game.playKind }
        if (direct != null) direct.open(play)
        else target = game
    }
}

@Composable
internal fun SportsChoiceDialog(match: SportsMatch, choices: List<SportsChoice>, dismiss: () -> Unit,
    play: (String, String, String) -> Unit, error: String? = null, retry: (() -> Unit)? = null) {
    fun preferred(choice: SportsChoice) = IdjApp.instance.library.preferredLine(Catalog.sportsSeriesId(choice.plugin, choice.match)) == choice.line.id
    val ranked = choices.sortedByDescending { preferred(it) }
    fun select(choice: SportsChoice) {
        dismiss()
        choice.open(play)
    }
    GlassBottomSheet(dismiss, title = if (match.isLive) "观看直播" else "观看回放", doneText = "关闭", scroll = true) {
        Text(match.nbaTitle(false), style = IdjType.sectionTitle, modifier = Modifier.padding(top = 8.dp, bottom = 20.dp))
        if (choices.isEmpty()) SportsNotice(error ?: "正在获取播放线路…", loading = error == null, onAction = retry)
        ranked.forEach { choice ->
            HorizontalDivider(color = Rule, thickness = .5.dp)
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { select(choice) }
                .heightIn(min = 58.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Gold)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(choice.line.name, style = TeamNameStyle)
                    val source = choice.source.ifBlank { IdjApp.instance.plugins.plugins.find { it.id == choice.plugin }?.name ?: choice.plugin }
                    val quality = choice.line.quality?.trim()?.takeUnless { it.startsWith('{') || it.startsWith('[') || it == "null" }
                    Text(listOfNotNull(source, quality, "上次成功".takeIf { preferred(choice) }).joinToString(" · "), color = Sand, style = TimeStyle)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = Sand)
            }
        }
    }
}
