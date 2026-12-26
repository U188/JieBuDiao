package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.core.plugin.SportsStandingGroup
import com.iduanju.jiebudiao.core.plugin.SportsStandingRow
import com.iduanju.jiebudiao.core.plugin.SportsTeam

internal data class SportsRanking(
    val pluginId: String,
    val leagueId: String,
    val canOpenTeam: Boolean,
    val groups: List<SportsStandingGroup>,
)

internal fun teamAction(id: String?, canOpenTeam: Boolean, open: (String) -> Unit): (() -> Unit)? =
    if (canOpenTeam && !id.isNullOrBlank()) ({ open(id) }) else null

internal fun conference(name: String?): String {
    val label = name.orEmpty().trim()
    return when {
        label.contains("东部") || label.startsWith("East", true) -> "东部"
        label.contains("西部") || label.startsWith("West", true) -> "西部"
        else -> label.ifBlank { "联赛" }
    }
}

internal val SportsStandingGroup.conferenceName get() = conference(name)

private fun groupOrder(label: String) = when (label) {
    "东部" -> 0
    "西部" -> 1
    else -> 2
}

internal fun List<SportsStandingGroup>.orderedGroups() = filter { it.rows.isNotEmpty() }
    .sortedBy { groupOrder(it.conferenceName) }

internal fun List<SportsTeam>.byConference() = groupBy { conference(it.group) }.entries
    .sortedBy { groupOrder(it.key) }.map { (label, teams) -> label to teams.sortedBy { it.rank ?: Int.MAX_VALUE } }

internal fun List<SportsStandingGroup>.comparisonGroups(): List<SportsStandingGroup> =
    if (size >= 2 && first().conferenceName == "东部" && get(1).conferenceName == "西部") take(2) else take(1)

internal fun rankingLines(groups: List<SportsStandingGroup>, preview: Boolean): List<List<SportsStandingRow?>> {
    val partitions = groups.map { group -> group.rows.groupBy { row -> row.rank?.takeIf { it > 0 } } }
    val ranks = partitions.flatMap { it.keys }.filterNotNull().distinct().sorted()
    return buildList {
        fun appendRank(rank: Int?) {
            val entries = partitions.map { it[rank].orEmpty() }
            val count = if (preview) 1 else entries.maxOfOrNull { it.size } ?: 0
            repeat(count) { index -> add(entries.map { it.getOrNull(index) }) }
        }
        ranks.filter { !preview || it <= 3 }.forEach(::appendRank)
        if (!preview) appendRank(null)
    }
}

internal data class RankingMetric(val label: String, val keys: List<String>) {
    fun value(row: SportsStandingRow) = keys.joinToString("-") { row.values[it]?.takeIf(String::isNotBlank) ?: "—" }
}

internal fun SportsStandingGroup.metrics(): List<RankingMetric> {
    val keys = columns.map { it.key }
    val record = listOf("wins", "ties", "losses").filter { it in keys }
    if ("wins" !in record || "losses" !in record) return columns.map { RankingMetric(it.label, listOf(it.key)) }
    return listOf(RankingMetric(if ("ties" in record) "胜-平-负" else "胜-负", record)) +
        columns.filterNot { it.key in record }.sortedByDescending { it.key == "winPercent" }
            .map { RankingMetric(it.label, listOf(it.key)) }
}
