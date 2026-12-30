package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsNews
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class LeagueOption(val key: String, val label: String, val ids: Map<String, String>)

internal fun leagueOptions(sources: List<SportsHomeSource>): List<LeagueOption> {
    val entries = sources.flatMap { source ->
        source.leagues.data.orEmpty().sortedBy { it.sort ?: Int.MAX_VALUE }.map { source to it }
    }
    return entries.groupBy { it.second.label.lowercase() }.flatMap { (label, group) ->
        if (group.distinctBy { it.first.pluginId }.size == group.size) {
            listOf(LeagueOption("label:$label", group.first().second.label, group.associate { it.first.pluginId to it.second.id }))
        } else group.map { (source, league) ->
            LeagueOption("id:${source.pluginId}:${league.id}", "${league.name} · ${source.pluginName}", mapOf(source.pluginId to league.id))
        }
    }
}

private val SportsLeague.label get() = shortName.trim().ifBlank { name.trim() }

internal fun SportsHomeSource.selectLeague(id: String?): SportsHomeSource {
    if (activeLeagueId == id) return this
    return SportsHomeSource(pluginId, pluginName, leagues, SportsSection(), activeLeagueId = id)
}

internal data class SportsHome(
    val schedule: List<SportsCluster>,
    val featured: List<SportsCluster>,
    val standings: SportsRanking?,
    val news: List<Pair<SportsHomeSource, SportsNews>>,
) {
    val dayFeatured = (featured.filter { it in schedule }.asSequence() + schedule.asSequence())
        .distinctBy { it.focusKey }.filter { game ->
            val match = game.primary.match
            match.isLive || match.phase == SportsPhase.UPCOMING || match.phase == SportsPhase.FINISHED
        }.take(3).toList()
}

internal fun SportsMatch.forDisplay(now: Long = System.currentTimeMillis()): SportsMatch {
    if (!isLive) return this
    val corrected = when {
        period in listOf("延期", "已延期", "推迟") -> "postponed"
        period in listOf("取消", "已取消") -> "cancelled"
        period in listOf("完场", "已结束") -> "finished"
        kickoffMs > now || period in listOf("未开始", "未开赛", "预约") -> "upcoming"
        else -> return this
    }
    return copy(status = corrected, hasLive = false, period = null)
}

internal val SportsCluster.focusKey: String get() = members.minOf { row ->
    val league = row.match.leagueId.orEmpty()
    "${row.source.pluginId.length}:${row.source.pluginId}:${league.length}:$league:${row.match.id}"
}

internal val SportsMatch.isCarried: Boolean get() = note.orEmpty().contains("[host-carried]")

internal fun leagueGames(sources: List<SportsHomeSource>, now: Long): List<SportsCluster> {
    val rows = mutableListOf<SportsCenterRow>()
    for (source in sources) {
        val leagueId = source.activeLeagueId ?: continue
        source.matches.data.orEmpty().filter { it.leagueId == leagueId && !it.isCarried }
            .mapTo(rows) { SportsCenterRow(source, it.forDisplay(now)) }
    }
    return sportsClusters(rows).sortedWith(compareBy(sportsMatchOrder) { it.primary.match })
}

internal fun List<SportsCluster>.onDay(date: String, today: String = sportsTodayDate()): List<SportsCluster> {
    val selected = LocalDate.parse(date)
    val current = LocalDate.parse(today)
    val zone = ZoneId.systemDefault()
    return filter { game ->
        val match = game.primary.match
        (date == today && match.isLive) || match.onDate(selected, current, zone)
    }
}

internal fun sportsHome(sources: List<SportsHomeSource>, date: String, now: Long = System.currentTimeMillis()): SportsHome {
    val articles = mutableListOf<Pair<SportsHomeSource, SportsNews>>()
    var standings: SportsRanking? = null
    for (source in sources) {
        val leagueId = source.activeLeagueId ?: continue
        if (standings == null) {
            val groups = source.standings?.data?.groups.orEmpty().orderedGroups().filter { group -> group.rows.any { it.rank in 1..3 } }
            if (groups.isNotEmpty()) standings = SportsRanking(source.pluginId, leagueId, source.canOpenTeam, groups)
        }
        source.news?.data?.items.orEmpty().filter { it.leagueId == null || it.leagueId == leagueId }
            .mapTo(articles) { source to it }
    }
    val games = leagueGames(sources, now)
    val featured = games.filter { game ->
        val match = game.primary.match
        when {
            match.isLive -> true
            match.phase == SportsPhase.UPCOMING -> match.kickoffMs > now
            match.phase == SportsPhase.FINISHED -> match.kickoffMs in (now - 48 * 3_600_000L)..now &&
                game.members.any { row -> (row.source.canPlay || row.source.matches.loading) && row.offers("replay") }
            else -> false
        }
    }.sortedWith(compareBy<SportsCluster> { it.primary.match.phase == SportsPhase.FINISHED }
        .thenBy { if (it.primary.match.phase == SportsPhase.FINISHED) -it.primary.match.kickoffMs else 0L }).take(3)
    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
    return SportsHome(games.onDay(date, today.toString()), featured, standings,
        articles.sortedByDescending { it.second.publishedAt }.distinctBy { it.first.pluginId to it.second.id })
}

internal val SportsMatch.nbaScore: String? get() {
    if (!isLive && phase != SportsPhase.FINISHED) return null
    val first = homeSide?.displayScore() ?: return null
    val second = awaySide?.displayScore() ?: return null
    if (!first.all(Char::isDigit) || !second.all(Char::isDigit)) return null
    return "$first : $second"
}

internal fun SportsMatch.nbaTitle(withScore: Boolean): String {
    val first = homeSide?.shortName ?: home
    val second = awaySide?.shortName ?: away
    if (first.isBlank() || second.isBlank()) return title
    return "$first ${if (withScore) nbaScore ?: "vs" else "vs"} $second"
}

private val clock = DateTimeFormatter.ofPattern("HH:mm")

internal val SportsMatch.nbaTime: String? get() = kickoffMs.takeIf { it > 0 }?.let {
    Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(clock)
}
