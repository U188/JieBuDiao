package com.iduanju.jiebudiao.ui.sports

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iduanju.jiebudiao.core.plugin.PluginSports
import com.iduanju.jiebudiao.core.plugin.SportsBlock
import com.iduanju.jiebudiao.core.plugin.SportsPlayer
import com.iduanju.jiebudiao.core.plugin.SportsStandings
import com.iduanju.jiebudiao.core.plugin.SportsTeam
import com.iduanju.jiebudiao.core.plugin.SportsTeamDetail
import com.iduanju.jiebudiao.plugin.PluginStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ProfileKey(
    val pluginId: String, val version: String, val entryHash: String?, val leagueId: String?,
    val teamId: String?, val playerId: String? = null,
) {
    val stateKey = listOf(pluginId, version, entryHash, leagueId, teamId, playerId)
        .joinToString(":", prefix = "profile:") { if (it == null) "-" else "${it.length}:$it" }
}

internal class SportsProfileModel<T : Any>(
    private val source: PluginStore.Installed,
    private val store: PluginStore,
    private val key: ProfileKey,
    private val fetch: (PluginSports, SportsSection<T>) -> SportsSection<T>,
) : ViewModel() {
    var section by mutableStateOf(SportsSection<T>())
        private set

    init { refresh() }

    fun refresh() {
        if (section.loading) return
        val previous = section
        section = previous.copy(loading = true, error = null)
        viewModelScope.launch {
            section = try {
                withContext(Dispatchers.IO) {
                    check(source in store.plugins) { "赛事来源已变化，请返回重试" }
                    val api = store.sports(source.id)
                    val leagues = api.ensureReady()
                    check(key.leagueId == null || leagues.any { it.id == key.leagueId }) { "联赛不可用" }
                    if (key.playerId == null) check(api.supports("team")) { "此来源不支持球队详情" }
                    else check(api.supports("player")) { "此来源不支持球员详情" }
                    fetch(api, previous)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                SportsSection<T>(error = failure.message ?: "详情加载失败").withFallback(previous)
            }
        }
    }
}

internal fun SportsCache.currentStandings(pluginId: String, version: String, entryHash: String?, leagueId: String): SportsStandings? =
    read<SportsStandings>(SportsCacheKey.scoped(SportsCacheKind.STANDINGS, pluginId, version, entryHash,
        "leagueId" to leagueId))?.takeUnless { it.stale }?.data

internal fun SportsTeam.withStanding(standings: SportsStandings?): SportsTeam {
    if (id.isBlank() || standings == null) return this
    val (division, row) = standings.groups.flatMap { group ->
        group.rows.filter { it.team.id == id }.map { group.name to it }
    }.singleOrNull() ?: return this
    return copy(group = group ?: division, rank = rank ?: row.rank, logo = logo ?: row.team.logo,
        winPercent = winPercent ?: row.values["winPercent"]?.takeIf(String::isNotBlank))
}

internal fun List<SportsBlock>.profileBlocks() = filter { block ->
    SportsBlockRegistry.rendererFor(block) != null && when (block.type) {
        "statGrid" -> readStatItems(block.raw).isNotEmpty()
        "text" -> firstString(block.raw, "text", "content", "body", "value") != null
        "divider" -> false
        else -> true
    }
}

internal fun List<SportsPlayer>.uniquePlayers(): List<SportsPlayer> {
    val ids = mutableSetOf<String>()
    return filter { it.id.isBlank() || ids.add(it.id) }
}

internal fun TeamProfile.mergeRefresh(previous: SportsSection<TeamProfile>, nowMs: Long): SportsSection<TeamProfile> {
    val failed = detail.failedSections
    if (failed.isEmpty()) return SportsSection(data = this, fetchedAtMs = nowMs)
    val old = previous.data?.takeIf { it.leagueId == leagueId && it.detail.team.id == detail.team.id }?.detail
    val labels = listOfNotNull("排名".takeIf { "standings" in failed }, "赛程".takeIf { "matches" in failed },
        "资讯".takeIf { "news" in failed })
    val team = if ("standings" in failed && old != null) detail.team.copy(
        rank = detail.team.rank ?: old.team.rank, group = detail.team.group ?: old.team.group,
        record = detail.team.record ?: old.team.record, winPercent = detail.team.winPercent ?: old.team.winPercent,
    ) else detail.team
    val merged = detail.copy(team = team,
        matches = if ("matches" in failed && old != null) old.matches else detail.matches,
        news = if ("news" in failed && old != null) old.news else detail.news,
    )
    return SportsSection(data = copy(detail = merged), error = labels.joinToString("、"),
        fetchedAtMs = previous.fetchedAtMs.takeIf { old != null })
}

internal data class TeamProfile(val detail: SportsTeamDetail, val leagueId: String?, val capabilities: Set<String>) {
    val matches = detail.matches.filter { it.leagueId == null || leagueId == null || it.leagueId == leagueId }
    val news = detail.news.forLeague(leagueId)
    val roster = detail.roster.uniquePlayers()
    val summary = buildList {
        detail.team.record?.let { add(StatItem("战绩", it, null)) }
        detail.team.rank?.let { add(StatItem(if (detail.team.group == null) "排名" else "分区排名", it.toString(), null)) }
        detail.team.winPercent?.let { add(StatItem("胜率", it, null)) }
    }
    private val displayed = mapOf("战绩" to detail.team.record, "排名" to detail.team.rank?.toString(),
        "分区排名" to detail.team.rank?.toString(), "胜率" to detail.team.winPercent, "主场" to detail.venue,
        "主教练" to detail.coach, "教练" to detail.coach)
    fun extraStats(block: SportsBlock) = readStatItems(block.raw).filterNot {
        it.value == detail.description || displayed[it.label] == it.value
    }
    val blocks = detail.blocks.profileBlocks().filter { block ->
        when (block.type) {
            "statGrid" -> extraStats(block).isNotEmpty()
            "text" -> firstString(block.raw, "text", "content", "body", "value") != detail.description
            else -> true
        }
    }
    val tabs = buildList {
        if (matches.isNotEmpty()) add("赛程")
        if (roster.isNotEmpty()) add("阵容")
        if (!leagueId.isNullOrBlank() && "replays" in capabilities && "match" in capabilities) add("录像")
        if (news.isNotEmpty()) add("资讯")
        if (detail.description != null || detail.coach != null || detail.venue != null || blocks.isNotEmpty()) add("资料")
    }
}
