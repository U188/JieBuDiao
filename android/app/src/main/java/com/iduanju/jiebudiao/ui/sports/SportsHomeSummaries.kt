package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.core.plugin.SportsStandings

/** Legacy filename retained intentionally; standings/news home UI lives in the in-place disclosures. */
internal fun sportsHomePanelMatches(panel: SportsHomePanelState, key: SportsLeagueKey): Boolean = panel.key == key

internal fun sportsHomeStandingLines(
    standings: SportsStandings?,
    league: SportsLeague? = null,
): List<String> = sportsHomeStandingsSummary(league, standings?.groups.orEmpty())?.let { summary ->
    summary.rows.map { row ->
        val value = sportsHomeStandingsValue(row, summary.metricColumn)
        listOfNotNull(
            "${row.rank?.toString() ?: "—"}  ${row.team.name}",
            value.takeIf { it != "—" },
        ).joinToString("  ")
    }
}.orEmpty()
