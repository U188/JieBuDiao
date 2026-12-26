package com.iduanju.jiebudiao.ui.search

import com.iduanju.jiebudiao.core.plugin.PluginSports
import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsTeam

/** Search entities that can be exposed by a sports provider without inventing sport-specific fields. */
enum class SportsSearchEntityKind {
    LEAGUE,
    MATCH,
    TEAM,
}

enum class SportsGlobalSearchMode {
    UNSUPPORTED,
    EVALUATION_ONLY,
    READY,
}

data class SportsGlobalSearchAssessment(
    val mode: SportsGlobalSearchMode,
    val entityKinds: Set<SportsSearchEntityKind>,
    val requiresSportsRouteHandler: Boolean,
    val reason: String,
)

/**
 * A typed result for the future sports search route. [stableId] is deliberately scoped by
 * plugin and entity kind; a provider-local ID must never collide with another plugin or entity.
 */
data class SportsGlobalSearchResult(
    val pluginId: String,
    val sourceName: String,
    val entityKind: SportsSearchEntityKind,
    val stableId: String,
    val title: String,
    val subtitle: String? = null,
    val leagueId: String? = null,
)

data class SportsGlobalSearchAggregation(
    val results: List<SportsGlobalSearchResult>,
    val failedBlocks: List<String> = emptyList(),
)

/**
 * Host-side sports search capability and evaluation.
 *
 * The existing SearchScreen callback opens a video `detail/{seriesId}` route. It cannot safely
 * consume these results until the host supplies a sports route handler, so the current host mode
 * is explicitly [SportsGlobalSearchMode.EVALUATION_ONLY]. The aggregation itself is available to
 * a route-aware host without touching sports cache or plugin code.
 */
object SportsGlobalSearch {
    const val capabilityId = "sports.global-search.evaluation.v1"

    fun assess(canOpenSportsRoute: Boolean): SportsGlobalSearchAssessment = SportsGlobalSearchAssessment(
        mode = when {
            canOpenSportsRoute -> SportsGlobalSearchMode.READY
            else -> SportsGlobalSearchMode.EVALUATION_ONLY
        },
        entityKinds = setOf(
            SportsSearchEntityKind.LEAGUE,
            SportsSearchEntityKind.MATCH,
            SportsSearchEntityKind.TEAM,
        ),
        requiresSportsRouteHandler = !canOpenSportsRoute,
        reason = if (canOpenSportsRoute) {
            "Sports results can be routed by pluginId and entity-specific stable IDs."
        } else {
            "Current global search opens only video detail routes; do not render sports results as video series."
        },
    )

    /**
     * Aggregates provider-owned leagues, matches and (when declared) teams for one query.
     * Call this from an IO/use-case scope. A failed optional block is isolated and reported in
     * [SportsGlobalSearchAggregation.failedBlocks].
     */
    fun aggregate(
        provider: PluginSports,
        pluginId: String,
        sourceName: String,
        query: String,
        maxResults: Int = 100,
    ): SportsGlobalSearchAggregation {
        val needle = query.trim()
        if (needle.isEmpty()) return SportsGlobalSearchAggregation(emptyList())
        val limit = maxResults.coerceIn(1, 500)
        val results = LinkedHashMap<String, SportsGlobalSearchResult>()
        val failures = ArrayList<String>()

        val leagues = runCatching { provider.ensureReady() }.getOrElse {
            return SportsGlobalSearchAggregation(emptyList(), listOf("leagues"))
        }
        leagues.filter { matchesQuery(needle, it.name, it.id) }.forEach { league ->
            results.putIfAbsent(
                stableId(pluginId, SportsSearchEntityKind.LEAGUE, league.id),
                leagueResult(pluginId, sourceName, league),
            )
        }

        if (provider.supports("matches")) {
            runCatching { provider.matches() }
                .onSuccess { matches ->
                    matches.filter { match -> matchesMatch(needle, match) }.forEach { match ->
                        results.putIfAbsent(
                            stableId(pluginId, SportsSearchEntityKind.MATCH, match.id),
                            matchResult(pluginId, sourceName, match),
                        )
                    }
                }
                .onFailure { failures += "matches" }
        }

        if (provider.supports("teams")) {
            leagues.forEach { league ->
                runCatching { provider.teams(league.id) }
                    .onSuccess { teams ->
                        teams.filter { it.id.isNotBlank() && matchesQuery(needle, it.name, it.id) }.forEach { team ->
                            results.putIfAbsent(
                                stableId(pluginId, SportsSearchEntityKind.TEAM, team.id),
                                teamResult(pluginId, sourceName, team, league.id),
                            )
                        }
                    }
                    .onFailure { failures += "teams:${league.id}" }
            }
        }

        return SportsGlobalSearchAggregation(
            results = results.values
                .sortedWith(compareBy<SportsGlobalSearchResult> { it.entityKind.ordinal }.thenBy { it.title.lowercase() }.thenBy { it.stableId })
                .take(limit),
            failedBlocks = failures.distinct(),
        )
    }

    internal fun stableId(pluginId: String, kind: SportsSearchEntityKind, entityId: String): String =
        listOf(pluginId, kind.name.lowercase(), entityId).joinToString(":")

    internal fun matchesQuery(query: String, name: String, rawId: String): Boolean =
        AndroidPinyinMatcher.matches(name, rawId, query)

    private fun matchesMatch(query: String, match: SportsMatch): Boolean =
        matchesQuery(query, match.title, match.id) ||
            listOf(match.home, match.away, match.leagueName, match.status)
                .filterNotNull()
                .any { it.contains(query, ignoreCase = true) }

    private fun leagueResult(pluginId: String, sourceName: String, league: SportsLeague) =
        SportsGlobalSearchResult(
            pluginId = pluginId,
            sourceName = sourceName,
            entityKind = SportsSearchEntityKind.LEAGUE,
            stableId = stableId(pluginId, SportsSearchEntityKind.LEAGUE, league.id),
            title = league.name,
        )

    private fun matchResult(pluginId: String, sourceName: String, match: SportsMatch) =
        SportsGlobalSearchResult(
            pluginId = pluginId,
            sourceName = sourceName,
            entityKind = SportsSearchEntityKind.MATCH,
            stableId = stableId(pluginId, SportsSearchEntityKind.MATCH, match.id),
            title = match.title,
            subtitle = listOf(match.status, match.leagueName).filterNotNull().filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { null },
            leagueId = match.leagueId,
        )

    private fun teamResult(pluginId: String, sourceName: String, team: SportsTeam, leagueId: String) =
        SportsGlobalSearchResult(
            pluginId = pluginId,
            sourceName = sourceName,
            entityKind = SportsSearchEntityKind.TEAM,
            stableId = stableId(pluginId, SportsSearchEntityKind.TEAM, team.id),
            title = team.name,
            subtitle = team.record,
            leagueId = leagueId,
        )
}
