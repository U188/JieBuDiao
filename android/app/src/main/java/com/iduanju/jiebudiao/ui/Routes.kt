package com.iduanju.jiebudiao.ui

import android.net.Uri
import com.iduanju.jiebudiao.data.WatchProgress
import org.json.JSONObject

/**
 * Route strings. Series ids are URI-encoded: TVBox ids (`tvb:<uid>:<vod_id>`) may contain slashes, `?` or whole URLs,
 * which would otherwise split the path. Navigation decodes the argument again.
 */
object Routes {
    internal const val DETAIL = "detail/{sid}"
    internal const val LIVE_CATEGORY = "live-category/{pid}/{cid}"
    internal const val PLAYER = "player/{sid}/{ep}?sportsLine={sportsLine}"
    internal const val FROM_START = "playerFromStart/{sid}/{ep}"

    internal fun isPlayer(route: String?): Boolean = route?.startsWith("player/") == true || route?.startsWith("playerFromStart/") == true

    internal fun isImmersive(route: String?): Boolean = isPlayer(route) || route?.startsWith("mangaRead/") == true

    internal fun isWallpaperPage(route: String): Boolean = when (route.substringBefore('/').substringBefore('?')) {
        "music", "sports", "audiobook" -> '/' in route && route != "audiobook/player"
        "search", "category", "board", "plugin-board", "live-category", "detail", "manga", "library",
        "actor", "actorRank", "actorSearch" -> true
        else -> false
    }

    fun category(source: String): String = "category?source=${Uri.encode(source)}"

    fun liveCategory(pluginId: String, catId: String): String = "live-category/${Uri.encode(pluginId)}/${Uri.encode(catId)}"

    fun detail(sid: String): String = "detail/${Uri.encode(sid)}"

    /** [ep] = `HGEpisode.ep` (1-based; the channel number of live lists). */
    fun player(sid: String, ep: Int): String = "player/${Uri.encode(sid)}/$ep"

    /** 继续观看: straight into the player at the recorded episode (live: the last channel). */
    fun resume(p: WatchProgress): String = player(p.seriesId, p.episodeNumber)

    /** Force the selected episode to start at zero without deleting its saved watch progress. */
    fun fromBeginning(sid: String, ep: Int): String = "playerFromStart/${Uri.encode(sid)}/$ep"

    fun sportsLeague(pluginId: String, leagueId: String, date: String? = null): String =
        "sports/league/${Uri.encode(pluginId)}/${Uri.encode(leagueId)}" + date?.let { "?date=$it" }.orEmpty()

    fun sportsStandings(pluginId: String, leagueId: String): String = sportsLeague(pluginId, leagueId) + "?tab=standings"

    fun sportsNewsList(ids: Map<String, String>): String {
        val single = ids.entries.singleOrNull()
        return if (single != null) sportsLeague(single.key, single.value) + "?tab=news"
        else "sports/bulletin?leagues=${Uri.encode(JSONObject(ids).toString())}"
    }

    fun sportsSchedule(ids: Map<String, String>, date: String): String =
        "sports/schedule?leagues=${Uri.encode(JSONObject(ids).toString())}&date=$date"

    fun sportsReplays(ids: Map<String, String>): String = "sports/replays?leagues=${Uri.encode(JSONObject(ids).toString())}"

    fun sportsLeagueIds(value: String?): Map<String, String> = runCatching {
        val ids = JSONObject(value ?: "{}")
        ids.keys().asSequence().associateWith { ids.getString(it) }.filterValues { it.isNotBlank() }
    }.getOrDefault(emptyMap())

    fun sportsMatch(pluginId: String, matchId: String, leagueId: String? = null, date: String? = null): String =
        "sports/match/${Uri.encode(pluginId)}/${Uri.encode(matchId)}" +
            listOfNotNull(leagueId?.let { "leagueId=${Uri.encode(it)}" }, date?.let { "date=${Uri.encode(it)}" })
                .takeIf { it.isNotEmpty() }?.joinToString("&", prefix = "?").orEmpty()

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
