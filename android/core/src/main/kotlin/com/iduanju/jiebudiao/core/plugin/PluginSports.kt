package com.iduanju.jiebudiao.core.plugin

import org.json.JSONArray
import org.json.JSONObject

private const val MAX_SPORTS_MATCHES = 500

data class SportsLeague(
    val id: String,
    val name: String,
    val tabs: List<String>,
    val shortName: String = name,
    val icon: String? = null,
    val accent: String? = null,
    val sort: Int? = null,
)
data class SportsRefreshPolicy(val liveRefreshSec: Int = 0, val idleRefreshSec: Int = 0, val minIntervalSec: Int = 0)

data class SportsSide(
    val name: String,
    val id: String? = null,
    val shortName: String? = null,
    val logo: String? = null,
    val score: String? = null,
    val scoreText: String? = null,
    val winner: Boolean? = null,
)

enum class SportsPhase(val label: String, val active: Boolean = false) {
    LIVE("直播中", true), BREAK("中场休息", true), EXTRA("加时赛", true), PENALTIES("点球大战", true),
    UPCOMING("未开始"), FINISHED("已结束"), POSTPONED("已延期"), PAUSED("暂停", true), CANCELLED("已取消"), UNKNOWN("暂无状态");

    companion object {
        fun parse(status: String) = when (status.trim().lowercase()) {
            "live", "inplay", "playing" -> LIVE
            "halftime", "half_time", "half-time", "ht", "break" -> BREAK
            "extra_time", "extratime", "overtime", "et" -> EXTRA
            "penalties", "penalty_shootout", "shootout" -> PENALTIES
            "scheduled", "pre", "upcoming" -> UPCOMING
            "finished", "ended", "complete", "completed", "ft" -> FINISHED
            "postponed" -> POSTPONED
            "paused", "suspended", "interrupted" -> PAUSED
            "cancelled", "canceled" -> CANCELLED
            else -> UNKNOWN
        }
    }
}

data class SportsMatch(
    val id: String,
    val leagueId: String?,
    val title: String,
    val status: String,
    val kickoffMs: Long,
    val home: String,
    val away: String,
    val lines: List<SportsLine>,
    val homeSide: SportsSide? = null,
    val awaySide: SportsSide? = null,
    val leagueName: String? = null,
    val period: String? = null,
    val venue: String? = null,
    val cover: String? = null,
    val hasLive: Boolean = false,
    val hasReplay: Boolean = false,
    val round: String? = null,
    val note: String? = null,
    val sport: String? = null,
    val globalId: String? = null,
    val updatedAt: Long? = null,
    val replayDate: String? = null,
) {
    val phase: SportsPhase get() = SportsPhase.parse(status)
    val isLive: Boolean get() = phase.active
}

data class SportsLine(val id: String, val name: String, val kind: String, val quality: String? = null)
data class SportsColumn(val key: String, val label: String, val align: String = "center", val width: String = "normal", val emphasis: Boolean = false)
data class SportsStandingRow(val team: SportsSide, val rank: Int?, val values: Map<String, String>, val zone: String? = null)
data class SportsStandingGroup(val name: String?, val columns: List<SportsColumn>, val rows: List<SportsStandingRow>)
data class SportsStandings(val groups: List<SportsStandingGroup>, val updatedAt: Long? = null)
data class SportsTeam(val id: String, val name: String, val shortName: String? = null, val logo: String? = null, val record: String? = null, val rank: Int? = null,
    val group: String? = null, val winPercent: String? = null)
data class SportsPlayer(val id: String, val name: String, val avatar: String? = null, val position: String? = null, val number: String? = null)
data class SportsStat(val label: String, val value: String, val sub: String? = null)
data class SportsLabelValue(val label: String, val value: String)
data class SportsNews(val id: String, val title: String, val summary: String? = null, val cover: String? = null, val source: String? = null, val publishedAt: Long? = null, val leagueId: String? = null, val detailId: String? = null, val blocks: List<SportsBlock> = emptyList())
data class SportsBlock(val type: String, val version: Int, val title: String?, val id: String?, val raw: JSONObject)
data class SportsNewsPage(val items: List<SportsNews>, val page: Int, val hasMore: Boolean)
data class SportsReplayPage(val matches: List<SportsMatch>, val page: Int, val hasMore: Boolean)
data class SportsTeamDetail(val team: SportsTeam, val description: String?, val venue: String?, val coach: String?, val roster: List<SportsPlayer>, val matches: List<SportsMatch>, val news: List<SportsNews>, val blocks: List<SportsBlock>, val followable: Boolean,
    val failedSections: Set<String> = emptySet())
data class SportsPlayerDetail(val player: SportsPlayer, val team: SportsSide?, val description: String?, val stats: List<SportsStat>, val career: List<SportsLabelValue>, val blocks: List<SportsBlock>)
data class SportsMatchDetail(val match: SportsMatch, val periodScores: JSONObject?, val stats: List<JSONObject>, val homeRoster: List<SportsPlayer>, val awayRoster: List<SportsPlayer>, val news: List<SportsNews>, val blocks: List<SportsBlock>, val events: List<JSONObject> = emptyList())

internal object SportsContract {
    private const val MAX_ROWS = 500

    fun effectiveCapabilities(declared: Set<String>, runtime: Set<String>, exports: Set<String>): Set<String> =
        declared.intersect(runtime).intersect(exports)

    fun matchesScope(value: String?): String = value?.takeIf { it == "all" || it == "league" } ?: "league"

    fun matchRow(response: JSONObject): JSONObject? {
        val topLevelLines = response.optJSONArray("lines")
        if (response.has("lines") && topLevelLines == null) throw PluginException("E_PARSE", "Sports match lines must be an array")
        return response.optJSONObject("match")?.let { nested ->
            JSONObject(nested.toString()).apply { if (topLevelLines != null) put("lines", topLevelLines) }
        }
    }

    fun lines(rows: JSONArray?): List<SportsLine> = rows?.let { array ->
        (0 until minOf(array.length(), 32)).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val id = PluginOut.s(item.opt("id"), 160)
            val name = PluginOut.s(item.opt("name"), 120)
            val kind = PluginOut.s(item.opt("kind"), 32)
            if (id.isEmpty() || name.isEmpty() || kind !in setOf("live", "replay")) null
            else SportsLine(id, name, kind, item.optString("quality").takeIf(String::isNotBlank)?.take(60))
        }
    }.orEmpty()

    fun objects(rows: JSONArray?, limit: Int): List<JSONObject> = rows?.let { array ->
        (0 until minOf(array.length(), limit)).mapNotNull(array::optJSONObject)
    }.orEmpty()

    fun unique(rows: List<JSONObject>, id: (JSONObject) -> String): List<JSONObject> {
        val seen = HashSet<String>()
        return rows.filter { row -> id(row).let { it.isNotEmpty() && seen.add(it) } }
    }
}

/** Typed boundary for sports exports; UI and domain code never receive the JS runtime. */
class PluginSports(val inst: PluginInstance) {
    val pluginId: String get() = inst.bundle.manifest.id
    private val declared = inst.bundle.manifest.capabilities.toSet()
    private data class Negotiation(
        val leagues: List<SportsLeague> = emptyList(),
        val capabilities: Set<String> = emptySet(),
        val matchesScope: String = "league",
        val refreshPolicy: SportsRefreshPolicy = SportsRefreshPolicy(),
    )

    @Volatile private var negotiation = Negotiation()
    val refreshPolicy: SportsRefreshPolicy get() = negotiation.refreshPolicy
    val effectiveCapabilities: Set<String> get() = negotiation.capabilities

    fun supports(capability: String): Boolean = capability in effectiveCapabilities

    @Synchronized
    fun ensureReady(): List<SportsLeague> = if (supports("matches")) negotiation.leagues else leagues()

    @Synchronized
    fun leagues(): List<SportsLeague> {
        if ("leagues" !in declared || !inst.has("leagues")) throw unsupported("leagues")
        val root = callRaw("leagues", JSONObject())
        val runtime = root.optJSONArray("capabilities")?.strings(40)?.toSet()
            ?: throw PluginException("E_PARSE", "赛事联赛响应缺少 capabilities")
        val exports = declared.filterTo(linkedSetOf()) { runCatching { inst.has(it) }.getOrDefault(false) }
        val effective = SportsContract.effectiveCapabilities(declared, runtime, exports)
        if (!setOf("leagues", "matches").all { it in effective }) throw PluginException("E_UNSUPPORTED", "赛事插件未提供必需能力")
        val nextMatchesScope = SportsContract.matchesScope(root.optString("matchesScope", "league"))
        val refresh = root.optJSONObject("refresh")
        val nextRefreshPolicy = SportsRefreshPolicy(
            refresh?.optInt("liveRefreshSec", 0)?.coerceIn(0, 3600) ?: 0,
            refresh?.optInt("idleRefreshSec", 0)?.coerceIn(0, 3600) ?: 0,
            refresh?.optInt("minIntervalSec", 0)?.coerceIn(0, 3600) ?: 0,
        )
        val rawRows = root.optJSONArray("leagues") ?: throw PluginException("E_PARSE", "赛事联赛响应缺少 leagues")
        val rows = SportsContract.unique(SportsContract.objects(rawRows, 64)) { PluginOut.s(it.opt("id"), 160) }
        val leagues = rows.mapNotNull { row ->
            val id = PluginOut.s(row.opt("id"), 160)
            val name = PluginOut.s(row.opt("name"), 200)
            if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
            val tabs = row.optJSONArray("tabs")?.strings(20).orEmpty()
                .filter { it in setOf("matches", "standings", "teams", "news") && it in effective }.distinct()
            if ("matches" !in tabs) return@mapNotNull null
            SportsLeague(id, name, tabs, row.optString("shortName").takeIf(String::isNotBlank)?.take(80) ?: name,
                PluginOut.url(row.opt("icon")).takeIf(String::isNotEmpty), row.optString("accent").takeIf(String::isNotBlank)?.take(16), row.optInt("sort").takeIf { row.has("sort") })
        }
        if (rawRows.length() > 0 && leagues.isEmpty()) throw PluginException("E_PARSE", "赛事联赛均缺少必需字段")
        negotiation = Negotiation(java.util.Collections.unmodifiableList(leagues.toList()), java.util.Collections.unmodifiableSet(effective.toSet()), nextMatchesScope, nextRefreshPolicy)
        return leagues
    }

    fun matches(leagueId: String? = null, date: String? = null, tz: String? = null): List<SportsMatch> {
        requireCapability("matches")
        if (leagueId == null && negotiation.matchesScope == "league") {
            return ensureReady().flatMap { queryMatches(it.id, date, tz) }.distinctBy { it.id }
        }
        return queryMatches(leagueId, date, tz)
    }

    fun standings(leagueId: String): SportsStandings {
        requireCapability("standings")
        val root = call("standings", JSONObject().put("leagueId", leagueId))
        val groups = SportsContract.objects(root.optJSONArray("groups"), 16).mapNotNull { group ->
            val columns = SportsContract.objects(group.optJSONArray("columns"), 12).mapNotNull { col ->
                val key = PluginOut.s(col.opt("key"), 80); val label = PluginOut.s(col.opt("label"), 80)
                if (key.isEmpty() || label.isEmpty()) null else SportsColumn(key, label,
                    col.optString("align").takeIf { it in setOf("start", "center", "end") } ?: "center",
                    col.optString("width").takeIf { it in setOf("narrow", "normal", "wide") } ?: "normal", col.optBoolean("emphasis"))
            }
            val rows = SportsContract.unique(SportsContract.objects(group.optJSONArray("rows"), 200)) { r -> r.optJSONObject("team")?.let { PluginOut.s(it.opt("id"), 160) + ":" + PluginOut.s(it.opt("name"), 200) }.orEmpty() }
                .mapNotNull(::standingRow)
            if (columns.isEmpty() || rows.isEmpty()) null else SportsStandingGroup(group.optString("name").takeIf(String::isNotBlank)?.take(120), columns, rows)
        }
        return SportsStandings(groups, root.optLong("updatedAt").takeIf { root.has("updatedAt") })
    }

    fun teams(leagueId: String): List<SportsTeam> {
        requireCapability("teams")
        val rows = call("teams", JSONObject().put("leagueId", leagueId)).optJSONArray("teams")
            ?: throw PluginException("E_PARSE", "球队响应缺少 teams")
        val seen = mutableSetOf<String>()
        return SportsContract.objects(rows, 200).mapNotNull(::team).filter { it.id.isEmpty() || seen.add(it.id) }
    }

    fun team(teamId: String, leagueId: String? = null): SportsTeamDetail {
        requireCapability("team")
        val args = JSONObject().put("teamId", teamId).apply { leagueId?.let { put("leagueId", it) } }
        val root = call("team", args)
        val model = team(subject(root, "team", leagueId)) ?: throw PluginException("E_PARSE", "球队响应缺少 id/name")
        if (model.id.isEmpty() || model.id != teamId) throw PluginException("E_PARSE", "球队详情 ID 与请求不一致")
        return SportsTeamDetail(model, text(root, "desc", 2000), text(root, "venue", 200), text(root, "coach", 200),
            SportsContract.objects(root.optJSONArray("roster"), 100).mapNotNull(::player), parseMatches(root.optJSONArray("matches")),
            parseNews(root.optJSONArray("news")), parseBlocks(root.optJSONArray("blocks")), root.optBoolean("followable", true),
            root.optJSONArray("failedSections")?.strings(16).orEmpty().intersect(setOf("matches", "standings", "news")))
    }

    fun player(playerId: String, teamId: String? = null, leagueId: String? = null): SportsPlayerDetail {
        requireCapability("player")
        val root = call("player", JSONObject().put("playerId", playerId).apply {
            teamId?.let { put("teamId", it) }; leagueId?.let { put("leagueId", it) }
        })
        val model = player(subject(root, "player", leagueId)) ?: throw PluginException("E_PARSE", "球员响应缺少 id/name")
        if (model.id.isEmpty() || model.id != playerId) throw PluginException("E_PARSE", "球员详情 ID 与请求不一致")
        val affiliation = root.optJSONObject("team")
        val returnedTeamId = affiliation?.let { text(it, "id", 160) }
        if (teamId != null && returnedTeamId != null && returnedTeamId != teamId) throw PluginException("E_PARSE", "球员所属球队与请求不一致")
        val stats = SportsContract.objects(root.optJSONArray("stats"), 100).mapNotNull { row ->
            val label = PluginOut.s(row.opt("label"), 100); val value = PluginOut.s(row.opt("value"), 100)
            if (label.isEmpty() || value.isEmpty()) null else SportsStat(label, value, text(row, "sub", 100))
        }
        val career = SportsContract.objects(root.optJSONArray("career"), 100).mapNotNull { row ->
            val label = PluginOut.s(row.opt("label"), 100); val value = PluginOut.s(row.opt("value"), 200)
            if (label.isEmpty() || value.isEmpty()) null else SportsLabelValue(label, value)
        }
        return SportsPlayerDetail(model, side(affiliation), text(root, "desc", 2000), stats, career, parseBlocks(root.optJSONArray("blocks")))
    }

    private fun subject(root: JSONObject, key: String, leagueId: String?): JSONObject {
        val entity = if (!root.has(key)) root else root.optJSONObject(key)
            ?: throw PluginException("E_PARSE", "$key 详情主体无效")
        if (leagueId != null && listOfNotNull(text(root, "leagueId", 160), text(entity, "leagueId", 160)).any { it != leagueId }) {
            throw PluginException("E_PARSE", "$key 详情联赛与请求不一致")
        }
        return entity
    }

    fun replays(leagueId: String, page: Int = 1): SportsReplayPage {
        requireCapability("replays")
        require(leagueId.isNotBlank() && page > 0)
        val root = call("replays", JSONObject().put("leagueId", leagueId).put("page", page))
        val rows = root.optJSONArray("matches") ?: throw PluginException("E_PARSE", "录像响应缺少 matches")
        if ((root.opt("page") as? Number)?.toDouble() != page.toDouble() || root.opt("hasMore") !is Boolean) {
            throw PluginException("E_PARSE", "录像分页信息无效")
        }
        val matches = parseMatches(rows).map { match ->
            if (match.leagueId != null && match.leagueId != leagueId || match.isLive || match.lines.any { it.kind != "replay" }) {
                throw PluginException("E_PARSE", "录像来源或线路不匹配")
            }
            match.copy(leagueId = leagueId, hasReplay = true)
        }
        if (rows.length() > 0 && matches.isEmpty()) throw PluginException("E_PARSE", "录像列表均缺少必需字段")
        return SportsReplayPage(matches, page, root.getBoolean("hasMore"))
    }

    fun news(leagueId: String? = null, page: Int = 1): SportsNewsPage {
        requireCapability("news")
        val safePage = page.coerceAtLeast(1)
        val root = call("news", JSONObject().put("page", safePage).apply { leagueId?.let { put("leagueId", it) } })
        val rows = root.optJSONArray("items") ?: throw PluginException("E_PARSE", "资讯响应缺少 items")
        return SportsNewsPage(parseNews(rows), root.optInt("page", safePage).coerceAtLeast(1), root.optBoolean("hasMore"))
    }

    fun newsDetail(id: String): List<SportsBlock> {
        requireCapability("newsDetail")
        return parseBlocks(call("newsDetail", JSONObject().put("id", id)).optJSONArray("blocks"))
    }

    fun match(matchId: String, leagueId: String? = null): SportsMatch = matchDetail(matchId, leagueId).match

    fun matchDetail(matchId: String, leagueId: String? = null): SportsMatchDetail {
        requireCapability("match")
        val root = call("match", JSONObject().put("matchId", matchId).apply { leagueId?.let { put("leagueId", it) } }, 15.0)
        val row = SportsContract.matchRow(root) ?: throw PluginException("E_PARSE", "比赛详情缺少 match")
        val match = parseMatch(row) ?: throw PluginException("E_PARSE", "比赛详情缺少有效比赛 ID")
        if (match.id != matchId) throw PluginException("E_PARSE", "比赛详情 ID 与请求不一致")
        if (leagueId != null && match.leagueId != null && leagueId != match.leagueId) throw PluginException("E_PARSE", "比赛联赛与请求不一致")
        val statRows = root.optJSONArray("stats") ?: row.optJSONArray("stats")
        val roster = root.optJSONObject("roster") ?: row.optJSONObject("roster")
        val lines = match.lines
        return SportsMatchDetail(match.copy(lines = lines), root.optJSONObject("periodScores") ?: row.optJSONObject("periodScores"),
            SportsContract.objects(statRows, 100), SportsContract.objects(roster?.optJSONArray("home"), 100).mapNotNull(::player),
            SportsContract.objects(roster?.optJSONArray("away"), 100).mapNotNull(::player),
            parseNews(root.optJSONArray("news") ?: row.optJSONArray("news")), parseBlocks(root.optJSONArray("blocks") ?: row.optJSONArray("blocks")),
            SportsContract.objects(root.optJSONArray("events") ?: row.optJSONArray("events"), 300))
    }

    fun lines(matchId: String): List<SportsLine> = match(matchId).lines

    fun play(match: SportsMatch, line: SportsLine): JSONObject {
        requireCapability("play")
        if (line !in match.lines) throw PluginException("E_NOT_FOUND", "线路不属于当前比赛")
        return call("play", JSONObject().put("id", match.id).put("matchId", match.id)
            .put("leagueId", match.leagueId ?: JSONObject.NULL).put("episodeId", line.id)
            .put("lineId", line.id).put("line", line.name), 20.0)
    }

    private fun queryMatches(leagueId: String?, date: String?, tz: String?): List<SportsMatch> {
        val root = call("matches", JSONObject().apply {
            leagueId?.let { put("leagueId", it) }; date?.let { put("date", it) }; tz?.let { put("tz", it) }
        })
        val rows = root.optJSONArray("matches") ?: throw PluginException("E_PARSE", "赛事列表响应缺少 matches")
        val matches = SportsContract.unique(SportsContract.objects(rows, MAX_SPORTS_MATCHES)) { PluginOut.s(it.opt("id"), 160) }
            .mapNotNull(::parseMatch)
        if (rows.length() > 0 && matches.isEmpty()) throw PluginException("E_PARSE", "赛事列表均缺少必需字段")
        return matches.map { if (it.leagueId == null && leagueId != null) it.copy(leagueId = leagueId) else it }
    }

    private fun parseMatch(row: JSONObject?): SportsMatch? {
        row ?: return null
        val id = PluginOut.s(row.opt("id"), 160)
        val rawStatus = PluginOut.s(row.opt("status"), 40)
        val homeSide = side(row.optJSONObject("home")); val awaySide = side(row.optJSONObject("away"))
        val home = homeSide?.name ?: PluginOut.s(row.opt("home"), 200)
        val away = awaySide?.name ?: PluginOut.s(row.opt("away"), 200)
        val title = PluginOut.s(row.opt("title"), 200).ifEmpty { if (home.isNotEmpty() && away.isNotEmpty()) "$home vs $away" else "" }
        if (id.isEmpty() || rawStatus.isEmpty() || title.isEmpty()) return null
        val lines = SportsContract.lines(row.optJSONArray("lines"))
        return SportsMatch(id, text(row, "leagueId", 160), title,
            rawStatus.lowercase().takeIf { SportsPhase.parse(it) != SportsPhase.UNKNOWN } ?: "unknown",
            timestamp(row.opt("startAt")), home, away, lines, homeSide, awaySide, text(row, "leagueName", 200),
            text(row, "period", 100), text(row, "venue", 200), PluginOut.url(row.opt("cover")).takeIf(String::isNotEmpty),
            row.optBoolean("hasLive"), row.optBoolean("hasReplay"), text(row, "round", 120), text(row, "note", 500),
            identityText(row, "sport", 50), identityText(row, "globalId", 200), timestamp(row.opt("updatedAt")).takeIf { it > 0 },
            identityText(row, "replayDate", 10))
    }

    private fun identityText(row: JSONObject, key: String, max: Int): String? =
        (row.opt(key) as? String)?.trim()?.takeIf { it.length in 1..max }

    private fun standingRow(row: JSONObject): SportsStandingRow? {
        val team = side(row.optJSONObject("team")) ?: return null
        val rawValues = row.optJSONObject("values") ?: JSONObject()
        val values = LinkedHashMap<String, String>()
        rawValues.keys().asSequence().take(12).forEach { key ->
            val value = rawValues.opt(key)
            if (value is String || value is Number) values[key.take(80)] = value.toString().take(100)
        }
        return SportsStandingRow(team, rank(row), values, text(row, "zone", 80))
    }

    private fun rank(row: JSONObject): Int? = text(row, "rank", 20)?.toIntOrNull()?.takeIf { it > 0 }

    private fun team(row: JSONObject): SportsTeam? {
        val id = PluginOut.s(row.opt("id"), 160); val name = PluginOut.s(row.opt("name"), 200)
        if (name.isEmpty()) return null
        return SportsTeam(id, name, text(row, "shortName", 100), PluginOut.url(row.opt("logo")).takeIf(String::isNotEmpty),
            text(row, "record", 100), rank(row), text(row, "group", 120), text(row, "winPercent", 40))
    }

    private fun player(row: JSONObject): SportsPlayer? {
        val id = PluginOut.s(row.opt("id"), 160); val name = PluginOut.s(row.opt("name"), 200)
        if (name.isEmpty()) return null
        return SportsPlayer(id, name, PluginOut.url(row.opt("avatar")).takeIf(String::isNotEmpty), text(row, "position", 80), text(row, "number", 40))
    }

    private fun side(row: JSONObject?): SportsSide? {
        row ?: return null
        val name = PluginOut.s(row.opt("name"), 200)
        if (name.isEmpty()) return null
        return SportsSide(name, text(row, "id", 160), text(row, "shortName", 100), PluginOut.url(row.opt("logo")).takeIf(String::isNotEmpty),
            row.opt("score")?.takeUnless { it == JSONObject.NULL }?.toString()?.take(40), text(row, "scoreText", 80), row.opt("winner")?.let { row.optBoolean("winner") })
    }

    private fun parseNews(rows: JSONArray?): List<SportsNews> = SportsContract.unique(SportsContract.objects(rows, 100)) { PluginOut.s(it.opt("id"), 160) }.mapNotNull { row ->
        val id = PluginOut.s(row.opt("id"), 160); val title = PluginOut.s(row.opt("title"), 200)
        if (id.isEmpty() || title.isEmpty()) return@mapNotNull null
        SportsNews(id, title, text(row, "summary", 2000), PluginOut.url(row.opt("cover")).takeIf(String::isNotEmpty), text(row, "source", 120),
            timestamp(row.opt("publishedAt")).takeIf { row.has("publishedAt") }, text(row, "leagueId", 160), text(row, "detailId", 160), parseBlocks(row.optJSONArray("blocks")))
    }

    private fun parseBlocks(rows: JSONArray?): List<SportsBlock> = SportsContract.objects(rows, 100).mapNotNull { row ->
        val type = PluginOut.s(row.opt("type"), 80)
        if (type.isEmpty()) null else SportsBlock(type, row.optInt("v", 1).coerceAtLeast(1), text(row, "title", 200), text(row, "id", 160), JSONObject(row.toString()))
    }

    private fun parseMatches(rows: JSONArray?): List<SportsMatch> = SportsContract.unique(SportsContract.objects(rows, MAX_SPORTS_MATCHES)) { PluginOut.s(it.opt("id"), 160) }.mapNotNull(::parseMatch)

    private fun requireCapability(capability: String) { if (!supports(capability)) throw unsupported(capability) }
    private fun unsupported(capability: String) = PluginException("E_UNSUPPORTED", "插件未声明赛事能力：$capability")
    private fun call(name: String, args: JSONObject, timeout: Double = 15.0): JSONObject {
        requireCapability(name)
        return callRaw(name, args, timeout)
    }
    private fun callRaw(name: String, args: JSONObject, timeout: Double = 15.0): JSONObject {
        return inst.call(name, args, timeout) as? JSONObject ?: throw PluginException("E_PARSE", "$name 响应格式无效")
    }

    private fun text(row: JSONObject, key: String, max: Int): String? = PluginOut.s(row.opt(key), max).takeIf(String::isNotEmpty)
    private fun timestamp(value: Any?): Long {
        val parsed = when (value) { is Number -> value.toLong(); is String -> value.toLongOrNull() ?: 0L; else -> 0L }
        return if (parsed in 1 until 100_000_000_000L) parsed * 1000 else parsed
    }

    private fun JSONArray.strings(limit: Int): List<String> = (0 until minOf(length(), limit)).mapNotNull { i ->
        PluginOut.s(opt(i), 80).takeIf(String::isNotEmpty)
    }
}
