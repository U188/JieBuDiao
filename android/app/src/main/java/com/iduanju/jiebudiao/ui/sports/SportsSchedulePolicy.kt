package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsRefreshPolicy

internal typealias SportsPhase = com.iduanju.jiebudiao.core.plugin.SportsPhase

internal val sportsMatchOrder = compareBy<SportsMatch> { !it.isLive }
    .thenBy { if (it.kickoffMs > 0) it.kickoffMs else Long.MAX_VALUE }
    .thenBy { it.id }

internal fun SportsRefreshPolicy.intervalSec(live: Boolean): Int? {
    val base = if (live) liveRefreshSec else idleRefreshSec
    if (base <= 0) return null
    val bounded = if (live) base.coerceIn(15, 300) else base.coerceIn(120, 3600)
    return maxOf(bounded, minIntervalSec)
}

internal fun SportsSection<*>.expired(nowMs: Long, ttlMs: Long): Boolean = !loading &&
    (error != null || stale || fetchedAtMs == null || nowMs - fetchedAtMs >= ttlMs)

internal fun SportsHomeSource.needsSchedule(nowMs: Long): Boolean {
    if (matches.data == null || matches.error != null || matches.stale) return true
    val automatic = refreshPolicy.intervalSec(matches.data.any { it.isLive }) != null
    return !automatic && matches.expired(nowMs, SportsCache.MATCHES_TTL_MS)
}

internal fun SportsHomeState.needsLoad(nowMs: Long): Boolean {
    if (loading || sources.any { it.matches.loading || it.news?.loading == true }) return false
    return sources.isEmpty() || sources.any { source ->
        when {
            source.leagues.expired(nowMs, SportsCache.LEAGUES_TTL_MS) -> true
            source.activeLeagueId == null -> false
            else -> source.needsSchedule(nowMs) || source.standings?.expired(nowMs, SportsCache.STANDINGS_TTL_MS) == true ||
                source.news?.expired(nowMs, SportsCache.NEWS_TTL_MS) == true
        }
    }
}

internal class SportsHomeRefresh {
    private data class Deadline(val timeMs: Long, val backoffSec: Int)

    private val deadlines = mutableMapOf<String, Deadline>()
    val nextMs: Long? get() = deadlines.values.minOfOrNull { it.timeMs }

    fun due(nowMs: Long): Set<String> = deadlines.filterValues { it.timeMs <= nowMs }.keys

    fun record(sources: Collection<SportsHomeSource>, nowMs: Long, replace: Boolean) {
        if (replace) deadlines.keys.retainAll(sources.map { it.pluginId }.toSet())
        for (source in sources) {
            val previous = deadlines.remove(source.pluginId)
            val live = source.matches.data.orEmpty().any { it.isLive }
            val interval = source.refreshPolicy.intervalSec(live) ?: continue
            val backoff = if (source.matches.error == null) 0
            else ((previous?.backoffSec ?: 0) * 2).coerceIn(30, 300)
            deadlines[source.pluginId] = Deadline(nowMs + maxOf(interval, backoff) * 1000L, backoff)
        }
    }
}
