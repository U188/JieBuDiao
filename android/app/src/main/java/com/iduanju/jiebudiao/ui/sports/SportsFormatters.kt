package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.core.plugin.SportsColumn
import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsNews
import com.iduanju.jiebudiao.core.plugin.SportsSide
import com.iduanju.jiebudiao.core.plugin.SportsStandingGroup
import com.iduanju.jiebudiao.core.plugin.SportsStandingRow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Pure presentation formatters and safe JSON readers. No runtime state or Compose imports. */

internal data class SportsMatchItem(
    val pluginId: String,
    val sourceLabel: String,
    val match: SportsMatch,
)

internal data class SportsLeagueKey(
    val pluginId: String,
    val leagueId: String,
)

/** Full eligible payload; presentation alone decides how many rows to show while collapsed. */
internal fun sportsHomeNewsForLeague(source: SportsHomeSource, key: SportsLeagueKey): List<com.iduanju.jiebudiao.core.plugin.SportsNews> {
    if (source.pluginId != key.pluginId) return emptyList()
    return source.news?.data?.items.orEmpty()
        .filter { it.leagueId == null || it.leagueId == key.leagueId }
        .distinctBy { it.id }
}

internal fun sportsStatusLabel(status: String): String = when (status.trim().lowercase(Locale.ROOT)) {
    "live" -> "直播中"
    "scheduled" -> "未开赛"
    "finished" -> "已完场"
    "postponed" -> "已延期"
    "cancelled" -> "已取消"
    else -> "状态待定"
}

internal fun isSportsLive(match: SportsMatch): Boolean =
    match.status.trim().lowercase(Locale.ROOT) == "live"

internal fun sportsSideScore(side: SportsSide?): String? =
    side?.scoreText?.takeIf(String::isNotBlank) ?: side?.score?.takeIf(String::isNotBlank)

/** Returns (home, away) scores only when real score fields exist; never invents 0. */
internal fun sportsScorePair(match: SportsMatch): Pair<String, String>? {
    val home = sportsSideScore(match.homeSide)
    val away = sportsSideScore(match.awaySide)
    return if (home != null || away != null) (home ?: "—") to (away ?: "—") else null
}

internal fun sportsCleanNote(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val cleaned = raw.replace("[host-carried] 本轮未返回", "本轮来源未返回")
        .split("·")
        .map { part -> part.replace("[host-carried]", "").replace("本轮未返回", "本轮来源未返回").trim() }
        .map { part -> part.replace(Regex("本轮来源未返回(\\s+本轮来源未返回)+"), "本轮来源未返回") }
        .filter(String::isNotBlank)
        .distinct()
    return cleaned.joinToString(" · ").ifBlank { null }
}

internal fun sportsFriendlyError(raw: String?): String {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return "来源暂时无法返回数据，请稍后重试。"
    val compact = text.lineSequence().firstOrNull().orEmpty()
        .substringAfter(": ", text)
        .trim()
    return when {
        "E_UNSUPPORTED" in compact || "不支持" in compact -> "此赛事来源暂不支持该内容或能力。"
        "E_NOT_FOUND" in compact || "不存在" in compact -> "未找到对应的数据，可能已下线。"
        compact.length > 90 -> compact.take(90) + "…"
        else -> compact
    }
}

internal fun sportsSideTitle(side: SportsSide?, fallback: String): String =
    side?.name?.takeIf(String::isNotBlank) ?: fallback.ifBlank { "球队待定" }

internal fun sportsSideShortTitle(side: SportsSide?, fallback: String): String =
    side?.shortName?.takeIf(String::isNotBlank) ?: sportsSideTitle(side, fallback)

/** Start of the local calendar day containing [ms]. */
internal fun sportsDayStartMs(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = ms
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

internal fun sportsDateGroupLabel(dayStartMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val day = SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(Date(dayStartMs))
    val target = Calendar.getInstance().apply { timeInMillis = dayStartMs }
    val today = Calendar.getInstance().apply { timeInMillis = sportsDayStartMs(nowMs) }
    fun sameDate(first: Calendar, second: Calendar): Boolean =
        first.get(Calendar.ERA) == second.get(Calendar.ERA) &&
            first.get(Calendar.YEAR) == second.get(Calendar.YEAR) &&
            first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR)

    return when {
        sameDate(target, today) -> "今天 · $day"
        sameDate(target, (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }) -> "明天 · $day"
        sameDate(target, (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }) -> "昨天 · $day"
        else -> day
    }
}

internal fun sportsDateTabLabel(dayStartMs: Long): String = SimpleDateFormat("M月d日", Locale.CHINA).format(Date(dayStartMs))

/** Local-calendar days represented by timed matches, in ascending order. */
internal fun sportsScheduleDayStarts(items: List<SportsMatchItem>): List<Long> = items.asSequence()
    .map { it.match.kickoffMs }
    .filter { it > 0L }
    .map(::sportsDayStartMs)
    .distinct()
    .sorted()
    .toList()

/**
 * Returns only matches on the selected local calendar day, including across DST transitions.
 * Unknown kickoffs have no calendar date and are excluded rather than treated as 1970.
 */
internal fun sportsMatchesForSelectedDay(
    items: List<SportsMatchItem>,
    dayStartMs: Long,
): List<SportsMatchItem> {
    val selectedDay = sportsDayStartMs(dayStartMs)
    return items
        .distinctBy { "${it.pluginId}:${it.match.id}" }
        .filter { item ->
            item.match.kickoffMs > 0L && sportsDayStartMs(item.match.kickoffMs) == selectedDay
        }
        .sortedWith(
            compareBy<SportsMatchItem> { if (isSportsLive(it.match)) 0 else 1 }
                .thenBy { it.match.kickoffMs }
                .thenBy { it.match.id },
        )
}

internal sealed interface SportsScheduleEntry {
    val key: String

    data class Header(val dayStartMs: Long?, val label: String, val count: Int) : SportsScheduleEntry {
        override val key: String get() = "schedule_header:${dayStartMs ?: "unknown"}"
    }

    data class Row(val item: SportsMatchItem) : SportsScheduleEntry {
        override val key: String get() = "match:${item.pluginId}:${item.match.id}"
    }
}

/**
 * Groups by local calendar day ascending; kickoffMs <= 0 always goes to a trailing "时间待定" group
 * (never epoch 1970). Within each day live matches lead, then kickoff time and stable id.
 */
internal fun buildSportsScheduleEntries(
    items: List<SportsMatchItem>,
    nowMs: Long = System.currentTimeMillis(),
    selectedDayStartMs: Long? = null,
): List<SportsScheduleEntry> {
    val distinct = selectedDayStartMs?.let { sportsMatchesForSelectedDay(items, it) }
        ?: items.distinctBy { "${it.pluginId}:${it.match.id}" }
    val timed = distinct.filter { it.match.kickoffMs > 0L }
    val untimed = distinct.filter { it.match.kickoffMs <= 0L }
    val out = ArrayList<SportsScheduleEntry>(distinct.size + 8)
    val comparator = compareBy<SportsMatchItem> { if (isSportsLive(it.match)) 0 else 1 }
        .thenBy { it.match.kickoffMs }
        .thenBy { it.match.id }
    timed.groupBy { sportsDayStartMs(it.match.kickoffMs) }
        .toSortedMap()
        .forEach { (dayStart, rows) ->
            val sorted = rows.sortedWith(comparator)
            out += SportsScheduleEntry.Header(dayStart, sportsDateGroupLabel(dayStart, nowMs), sorted.size)
            sorted.forEach { out += SportsScheduleEntry.Row(it) }
        }
    if (untimed.isNotEmpty()) {
        val sorted = untimed.sortedWith(compareBy<SportsMatchItem> { if (isSportsLive(it.match)) 0 else 1 }.thenBy { it.match.id })
        out += SportsScheduleEntry.Header(null, "时间待定", sorted.size)
        sorted.forEach { out += SportsScheduleEntry.Row(it) }
    }
    return out
}

internal data class SportsPeriodScoreRow(val label: String, val home: String, val away: String)

private fun jsonScalar(value: Any?): String? {
    if (value == null || value == JSONObject.NULL) return null
    val text = when (value) {
        is String -> value
        is Number, is Boolean -> value.toString()
        else -> return null
    }.trim()
    return text.takeIf { it.isNotEmpty() }
}

private fun firstScalar(obj: JSONObject, vararg keys: String): String? =
    keys.asSequence().mapNotNull { key -> jsonScalar(obj.opt(key)) }.firstOrNull()

private fun jsonPair(value: Any?): Pair<String, String>? {
    when (value) {
        is JSONArray -> {
            val h = jsonScalar(value.opt(0)) ?: return null
            val a = jsonScalar(value.opt(1)) ?: return null
            return h to a
        }
        is JSONObject -> {
            val h = firstScalar(value, "home", "homeScore", "left") ?: return null
            val a = firstScalar(value, "away", "awayScore", "right") ?: return null
            return h to a
        }
    }
    val text = jsonScalar(value) ?: return null
    val parts = text.split("-", limit = 2).map(String::trim)
    return if (parts.size == 2 && parts.all(String::isNotEmpty)) parts[0] to parts[1] else null
}

private fun periodPairFromRow(row: JSONObject): Pair<String, String>? {
    jsonPair(row)?.let { return it }
    return jsonPair(firstScalar(row, "score", "scoreText", "result"))
}

private val periodKeyComparator = Comparator<String> { a, b ->
    val na = a.toIntOrNull()
    val nb = b.toIntOrNull()
    when {
        na != null && nb != null && na != nb -> na.compareTo(nb)
        na != null && nb == null -> -1
        na == null && nb != null -> 1
        else -> a.compareTo(b)
    }
}

/** Safe structured reader for `SportsMatchDetail.periodScores`; never dumps JSONObject.toString(). */
internal fun parseSportsPeriodScores(raw: JSONObject?): List<SportsPeriodScoreRow> {
    if (raw == null) return emptyList()
    val result = ArrayList<SportsPeriodScoreRow>()
    val arrays = listOfNotNull(raw.optJSONArray("periods"), raw.optJSONArray("scores"), raw.optJSONArray("periodScores"))
    for (array in arrays) {
        for (i in 0 until minOf(array.length(), 24)) {
            val row = array.optJSONObject(i) ?: continue
            val label = firstScalar(row, "label", "period", "name", "quarter", "title") ?: continue
            val pair = periodPairFromRow(row) ?: continue
            result += SportsPeriodScoreRow(label.take(40), pair.first.take(20), pair.second.take(20))
        }
        if (result.isNotEmpty()) return result
    }
    val nested = listOfNotNull(raw.optJSONObject("periodScores"), raw.optJSONObject("scores"), raw.optJSONObject("periods"))
        .firstOrNull() ?: raw
    val skipKeys = setOf("home", "away", "homeScore", "awayScore", "status", "label", "name", "title", "total")
    val keys = nested.keys().asSequence().filter { it !in skipKeys }.toList().sortedWith(periodKeyComparator)
    for (key in keys) {
        if (result.size >= 24) break
        val pair = jsonPair(nested.opt(key)) ?: continue
        result += SportsPeriodScoreRow(key.take(40), pair.first.take(20), pair.second.take(20))
    }
    return result
}

internal data class SportsStatItemRow(
    val label: String,
    val value: String?,
    val home: String?,
    val away: String?,
)

/** Safe structured reader for `SportsMatchDetail.stats`; skips malformed rows instead of dumping JSON. */
internal fun parseSportsStatRows(rows: List<JSONObject>): List<SportsStatItemRow> =
    rows.asSequence().take(60).mapNotNull { row ->
        val label = firstScalar(row, "label", "name", "title", "key")?.take(60) ?: return@mapNotNull null
        val value = firstScalar(row, "value", "text")?.take(40)
        val home = firstScalar(row, "home", "homeValue", "homeScore")?.take(30)
        val away = firstScalar(row, "away", "awayValue", "awayScore")?.take(30)
        if (value == null && (home == null || away == null)) return@mapNotNull null
        SportsStatItemRow(label, value, if (away != null) home else null, away)
    }.distinctBy { "${it.label}:${it.value}:${it.home}:${it.away}" }.toList()

internal fun sportsLineKindLabel(kind: String): String = when (kind) {
    "live" -> "直播线路"
    "replay" -> "录像回放"
    else -> "比赛线路"
}

// --- Home reference-layout summaries (pure helpers, no Compose imports) ---

internal data class SportsHomeMatchRowModel(
    val timeText: String,
    val homeName: String,
    val awayName: String,
    val matchupText: String,
    val leagueTag: String?,
    val scoreText: String?,
    val statusText: String,
    val isLive: Boolean,
)

/** Short league tag for a home schedule row: real leagueName when compact, else current league short name. */
internal fun sportsHomeMatchLeagueTag(match: SportsMatch, league: SportsLeague?): String? {
    val rawName = match.leagueName?.trim()?.takeIf(String::isNotEmpty)
    val shortName = league?.shortName?.trim()?.takeIf(String::isNotEmpty)
        ?: league?.name?.trim()?.takeIf(String::isNotEmpty)
    return when {
        rawName != null && rawName.length <= 8 -> rawName
        shortName != null -> shortName
        else -> rawName
    }
}

/** Left narrow-column kickoff label; never formats epoch 0 as 1970. */
internal fun sportsHomeMatchKickoffText(kickoffMs: Long): String =
    if (kickoffMs > 0L) SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(kickoffMs)) else "待定"

internal fun sportsHomeMatchRowModel(
    match: SportsMatch,
    league: SportsLeague? = null,
): SportsHomeMatchRowModel {
    val scores = sportsScorePair(match)
    val home = sportsSideShortTitle(match.homeSide, match.home)
    val away = sportsSideShortTitle(match.awaySide, match.away)
    return SportsHomeMatchRowModel(
        timeText = sportsHomeMatchKickoffText(match.kickoffMs),
        homeName = home,
        awayName = away,
        matchupText = "$home vs $away",
        leagueTag = sportsHomeMatchLeagueTag(match, league),
        scoreText = scores?.let { (homeScore, awayScore) -> "$homeScore:$awayScore" },
        statusText = sportsStatusLabel(match.status),
        isLive = isSportsLive(match),
    )
}

/**
 * Kickoff column width in dp: widens with fontScale so scaled "HH:mm" is never clipped by a fixed 50dp
 * box (50dp at 1.0x, 65dp at 1.3x, 75dp at 1.5x+).
 */
internal fun sportsHomeMatchTimeColumnWidthDp(fontScale: Float): Float =
    50f * fontScale.coerceIn(1f, 1.5f)

/**
 * Home schedule rows stay on one line except at narrow widths (>=320dp baseline plus extra time-column
 * width when fontScale widens the kickoff column), large fontScale (>=1.3), or long combined team names.
 * Never suppresses user fontScale.
 */
internal fun sportsHomeMatchRowUsesTwoLines(
    availableWidthDp: Float,
    fontScale: Float,
    homeName: String,
    awayName: String,
): Boolean {
    val minOneLineWidthDp = 320f + (sportsHomeMatchTimeColumnWidthDp(fontScale) - 50f)
    return availableWidthDp < minOneLineWidthDp ||
        fontScale >= 1.3f ||
        (homeName.trim().length + awayName.trim().length) >= 12
}

internal fun sportsHomeStandingsMetricColumn(group: SportsStandingGroup): SportsColumn? =
    group.columns.firstOrNull { it.emphasis } ?: group.columns.firstOrNull()

internal fun sportsHomeStandingsValue(row: SportsStandingRow, column: SportsColumn?): String =
    column?.let { row.values[it.key]?.trim()?.takeIf(String::isNotEmpty) } ?: "—"

internal data class SportsHomeStandingsSummary(
    val group: SportsStandingGroup,
    val sectionTitle: String,
    val rows: List<SportsStandingRow>,
    val metricColumn: SportsColumn?,
)

/**
 * Collapsed home standings summary: at most 3 rows from ONE real group.
 * NBA with real East+West groups leads with West top 3 ("西部排名"); otherwise the real first non-empty
 * group is used. Group affiliation is never guessed.
 */
internal fun sportsHomeStandingsSummary(
    league: SportsLeague?,
    groups: List<SportsStandingGroup>,
): SportsHomeStandingsSummary? {
    val nonEmpty = groups.filter { it.rows.isNotEmpty() }
    if (nonEmpty.isEmpty()) return null
    val conferences = sportsNbaConferencePair(league, groups)
    val west = conferences?.second
    if (west != null && west.rows.isNotEmpty()) {
        return SportsHomeStandingsSummary(
            group = west,
            sectionTitle = "西部排名",
            rows = west.rows.take(3),
            metricColumn = sportsHomeStandingsMetricColumn(west),
        )
    }
    val first = nonEmpty.first()
    return SportsHomeStandingsSummary(
        group = first,
        sectionTitle = "排名",
        rows = first.rows.take(3),
        metricColumn = sportsHomeStandingsMetricColumn(first),
    )
}

internal fun sportsHomeNewsMeta(news: SportsNews, fallbackSource: String? = null): String = listOfNotNull(
    news.source?.trim()?.takeIf(String::isNotEmpty) ?: fallbackSource?.trim()?.takeIf(String::isNotEmpty),
    news.publishedAt?.takeIf { it > 0L }?.let { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(it)) },
).distinct().joinToString(" · ")
