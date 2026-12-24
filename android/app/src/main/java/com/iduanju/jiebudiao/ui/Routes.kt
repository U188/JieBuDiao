package com.iduanju.jiebudiao.ui

import android.net.Uri
import com.iduanju.jiebudiao.data.WatchProgress

/**
 * Route strings. Series ids are URI-encoded: TVBox ids (`tvb:<uid>:<vod_id>`) may contain slashes, `?` or whole URLs,
 * which would otherwise split the path. Navigation decodes the argument again.
 */
object Routes {
    fun detail(sid: String): String = "detail/${Uri.encode(sid)}"

    /** [ep] = `HGEpisode.ep` (1-based; the channel number of live lists). */
    fun player(sid: String, ep: Int): String = "player/${Uri.encode(sid)}/$ep"

    /** 继续观看: straight into the player at the recorded episode (live: the last channel). */
    fun resume(p: WatchProgress): String = player(p.seriesId, p.episodeNumber)

    /** Force the selected episode to start at zero without deleting its saved watch progress. */
    fun fromBeginning(sid: String, ep: Int): String = "playerFromStart/${Uri.encode(sid)}/$ep"

    fun sportsLeague(pluginId: String, leagueId: String, section: String = "matches"): String =
        "sports/league/${Uri.encode(pluginId)}/${Uri.encode(leagueId)}?section=${Uri.encode(section)}"

    fun sportsMatch(pluginId: String, matchId: String, leagueId: String? = null): String =
        "sports/match/${Uri.encode(pluginId)}/${Uri.encode(matchId)}" +
            (leagueId?.let { "?leagueId=${Uri.encode(it)}" } ?: "")

    fun sportsTeam(pluginId: String, teamId: String, leagueId: String? = null): String =
        "sports/team/${Uri.encode(pluginId)}/${Uri.encode(teamId)}" +
            (leagueId?.let { "?leagueId=${Uri.encode(it)}" } ?: "")

    fun sportsPlayer(pluginId: String, playerId: String, teamId: String? = null, leagueId: String? = null): String =
        "sports/player/${Uri.encode(pluginId)}/${Uri.encode(playerId)}" +
            listOfNotNull(teamId?.let { "teamId=${Uri.encode(it)}" }, leagueId?.let { "leagueId=${Uri.encode(it)}" })
            .takeIf { it.isNotEmpty() }?.joinToString("&", prefix = "?").orEmpty()

    fun sportsNews(pluginId: String, newsId: String, leagueId: String? = null): String =
        "sports/news/${Uri.encode(pluginId)}/${Uri.encode(newsId)}" +
            (leagueId?.let { "?leagueId=${Uri.encode(it)}" } ?: "")
}
