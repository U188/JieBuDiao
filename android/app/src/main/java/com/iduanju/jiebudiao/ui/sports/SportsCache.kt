package com.iduanju.jiebudiao.ui.sports

import android.content.Context
import android.content.SharedPreferences
import com.iduanju.jiebudiao.core.plugin.SportsBlock
import com.iduanju.jiebudiao.core.plugin.SportsColumn
import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.core.plugin.SportsLine
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsMatchDetail
import com.iduanju.jiebudiao.core.plugin.SportsNews
import com.iduanju.jiebudiao.core.plugin.SportsNewsPage
import com.iduanju.jiebudiao.core.plugin.SportsPlayer
import com.iduanju.jiebudiao.core.plugin.SportsSide
import com.iduanju.jiebudiao.core.plugin.SportsStat
import com.iduanju.jiebudiao.core.plugin.SportsStandingGroup
import com.iduanju.jiebudiao.core.plugin.SportsStandingRow
import com.iduanju.jiebudiao.core.plugin.SportsStandings
import com.iduanju.jiebudiao.core.plugin.SportsTeam
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections

/** Cache policy from section 11.5; values are already parsed host models, never plugin envelopes. */
enum class SportsCacheKind {
    LEAGUES,
    MATCHES,
    STANDINGS,
    TEAMS,
    MATCH_DETAIL,
    NEWS,
    NEWS_ARTICLE,
    PLAY,
}

private fun escapeCachePart(value: String): String = value
    .replace("%", "%25")
    .replace("|", "%7C")
    .replace("=", "%3D")

data class SportsCacheKey(
    val kind: SportsCacheKind,
    val pluginId: String,
    val args: List<Pair<String, String?>> = emptyList(),
) {
    init {
        require(pluginId.isNotBlank()) { "pluginId must not be blank" }
        require(args.map { it.first }.distinct().size == args.size) { "cache arguments must have unique names" }
    }

    /** Includes pluginId and every named input; null is explicit. */
    val canonical: String = buildString {
        append(kind.name.lowercase())
        append("|pluginId=")
        append(escapeCachePart(pluginId))
        args.sortedBy { it.first }.forEach { (name, value) ->
            append('|')
            append(escapeCachePart(name))
            append('=')
            append(escapeCachePart(value ?: "<null>"))
        }
    }

    companion object {
        fun scoped(kind: SportsCacheKind, pluginId: String, version: String, entryHash: String?, vararg args: Pair<String, String?>) =
            of(kind, pluginId, "pluginVersion" to version, "entryHash" to entryHash, *args)

        fun of(kind: SportsCacheKind, pluginId: String, vararg args: Pair<String, String?>): SportsCacheKey =
            SportsCacheKey(kind, pluginId, args.toList())
    }
}

data class SportsCacheRead<T>(
    val data: T,
    val storedAtMs: Long,
    val ageMs: Long,
    val stale: Boolean,
)

/** SharedPreferences-backed cache with a process-local typed fast path. */
class SportsCache private constructor(
    private val preferences: SharedPreferences?,
    private val nowMs: () -> Long,
) {
    private data class Entry(val value: Any, val storedAtMs: Long, val ttlMs: Long)

    private val entries = Collections.synchronizedMap(object : LinkedHashMap<String, Entry>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SportsCache.Entry>) = size > CAPACITY
    })
    private val diskTimes = mutableMapOf<String, Long>()
    private var indexed = false

    constructor(nowMs: () -> Long = System::currentTimeMillis) : this(null, nowMs)

    constructor(context: Context, nowMs: () -> Long = System::currentTimeMillis) : this(
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE),
        nowMs,
    )

    fun <T> read(key: SportsCacheKey, now: Long = nowMs()): SportsCacheRead<T>? {
        if (key.kind == SportsCacheKind.PLAY) return null
        val entry = entries[key.canonical] ?: loadPersisted(key) ?: return null
        val age = (now - entry.storedAtMs).coerceAtLeast(0L)
        if (age > MAX_AGE_MS) {
            invalidate(key)
            return null
        }
        @Suppress("UNCHECKED_CAST")
        return SportsCacheRead(entry.value as T, entry.storedAtMs, age, age > entry.ttlMs)
    }

    fun put(key: SportsCacheKey, value: Any, storedAtMs: Long = nowMs()): Boolean {
        val ttl = ttlMs(key.kind, value)
        if (ttl <= 0L) {
            invalidate(key)
            return false
        }
        val entry = Entry(value, storedAtMs, ttl)
        entries[key.canonical] = entry
        persist(key, entry)
        return true
    }

    @Synchronized
    fun invalidate(key: SportsCacheKey) {
        entries.remove(key.canonical)
        diskTimes.remove(preferenceKey(key))
        preferences?.edit()?.remove(preferenceKey(key))?.apply()
    }

    @Synchronized
    fun invalidatePlugin(pluginId: String) {
        val marker = "pluginId=${escapeCachePart(pluginId)}"
        fun matches(key: String) = key.substringAfter('|').substringBefore('|') == marker
        synchronized(entries) { entries.keys.removeAll(::matches) }
        diskTimes.keys.removeAll(::matches)
        val prefs = preferences ?: return
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(PREFERENCE_PREFIX) && matches(it) }.forEach(editor::remove)
        editor.apply()
    }

    @Synchronized
    fun clear() {
        entries.clear()
        diskTimes.clear()
        val prefs = preferences ?: return
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(PREFERENCE_PREFIX) }.forEach(editor::remove)
        editor.apply()
    }

    private fun preferenceKey(key: SportsCacheKey): String = PREFERENCE_PREFIX + key.canonical

    private fun loadPersisted(key: SportsCacheKey): Entry? {
        val raw = preferences?.getString(preferenceKey(key), null) ?: return null
        val entry = runCatching {
            val root = JSONObject(raw)
            if (root.optInt("version", -1) != SCHEMA_VERSION) return@runCatching null
            if (root.optString("key") != key.canonical) return@runCatching null
            val storedAt = root.optLong("storedAtMs", Long.MIN_VALUE)
            val ttl = root.optLong("ttlMs", 0L)
            if (storedAt == Long.MIN_VALUE || ttl <= 0L) return@runCatching null
            val model = SportsModelCodec.decode(key.kind, root.opt("model")) ?: return@runCatching null
            Entry(model, storedAt, ttl)
        }.getOrNull()
        if (entry == null) preferences.edit().remove(preferenceKey(key)).apply()
        else entries[key.canonical] = entry
        return entry
    }

    @Synchronized
    private fun persist(key: SportsCacheKey, entry: Entry) {
        val prefs = preferences ?: return
        val model = runCatching { SportsModelCodec.encode(key.kind, entry.value) }.getOrNull() ?: run {
            invalidate(key)
            return
        }
        val root = JSONObject()
            .put("version", SCHEMA_VERSION)
            .put("key", key.canonical)
            .put("storedAtMs", entry.storedAtMs)
            .put("ttlMs", entry.ttlMs)
            .put("model", model)
        if (!indexed) {
            for ((name, raw) in prefs.all) {
                if (!name.startsWith(PREFERENCE_PREFIX)) continue
                diskTimes[name] = runCatching { JSONObject(raw as String).getLong("storedAtMs") }.getOrDefault(0L)
            }
            indexed = true
        }
        val name = preferenceKey(key)
        diskTimes[name] = entry.storedAtMs
        val editor = prefs.edit().putString(name, root.toString())
        val cutoff = nowMs() - MAX_AGE_MS
        val expired = diskTimes.filterValues { it < cutoff }.keys
        for (old in expired) {
            diskTimes.remove(old)
            editor.remove(old)
        }
        if (diskTimes.size > CAPACITY) {
            val oldest = diskTimes.entries.sortedBy { it.value }.take(diskTimes.size - CAPACITY)
            for (old in oldest) {
                editor.remove(old.key)
                diskTimes.remove(old.key)
            }
        }
        editor.apply()
    }

    companion object {
        private const val PREFERENCES_NAME = "idj_sports_cache_v1"
        private const val PREFERENCE_PREFIX = "entry:"
        private const val SCHEMA_VERSION = 1
        private const val CAPACITY = 128
        private const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

        const val LEAGUES_TTL_MS = 6 * 60 * 60 * 1000L
        const val MATCHES_TTL_MS = 5 * 60 * 1000L
        const val STANDINGS_TTL_MS = 30 * 60 * 1000L
        const val TEAMS_TTL_MS = 30 * 60 * 1000L
        const val FINISHED_MATCH_TTL_MS = 24 * 60 * 60 * 1000L
        const val NEWS_TTL_MS = 10 * 60 * 1000L
        const val REPLAY_PREVIEW_TTL_MS = 30 * 60 * 1000L

        @Volatile private var sharedInstance: SportsCache? = null

        fun shared(context: Context): SportsCache {
            sharedInstance?.let { return it }
            return synchronized(this) {
                sharedInstance ?: SportsCache(context).also { sharedInstance = it }
            }
        }

        fun ttlMs(kind: SportsCacheKind, value: Any): Long {
            return when (kind) {
                SportsCacheKind.LEAGUES -> LEAGUES_TTL_MS
                SportsCacheKind.MATCHES -> {
                    val matches = value as? List<*> ?: return 0L
                    if (matches.any { it is SportsMatch && (it.isLive || it.hasLive) }) 0L else MATCHES_TTL_MS
                }
                SportsCacheKind.STANDINGS -> STANDINGS_TTL_MS
                SportsCacheKind.TEAMS -> TEAMS_TTL_MS
                SportsCacheKind.MATCH_DETAIL -> {
                    val match = (value as? SportsMatchDetail)?.match ?: return 0L
                    if (match.phase == SportsPhase.FINISHED) FINISHED_MATCH_TTL_MS else 0L
                }
                SportsCacheKind.NEWS, SportsCacheKind.NEWS_ARTICLE -> NEWS_TTL_MS
                SportsCacheKind.PLAY -> 0L
            }
        }
    }
}

private object SportsModelCodec {
    fun encode(kind: SportsCacheKind, value: Any): Any = when (kind) {
        SportsCacheKind.LEAGUES -> JSONArray().apply { (value as List<*>).filterIsInstance<SportsLeague>().forEach { put(league(it)) } }
        SportsCacheKind.MATCHES -> JSONArray().apply { (value as List<*>).filterIsInstance<SportsMatch>().forEach { put(match(it)) } }
        SportsCacheKind.STANDINGS -> standings(value as SportsStandings)
        SportsCacheKind.TEAMS -> JSONArray().apply { (value as List<*>).filterIsInstance<SportsTeam>().forEach { put(team(it)) } }
        SportsCacheKind.MATCH_DETAIL -> matchDetail(value as SportsMatchDetail)
        SportsCacheKind.NEWS -> newsPage(value as SportsNewsPage)
        SportsCacheKind.NEWS_ARTICLE -> news(value as SportsNews)
        SportsCacheKind.PLAY -> throw IllegalArgumentException("play is never cached")
    }

    fun decode(kind: SportsCacheKind, value: Any?): Any? = runCatching {
        when (kind) {
            SportsCacheKind.LEAGUES -> array(value).objects(::decodeLeague)
            SportsCacheKind.MATCHES -> array(value).objects(::decodeMatch)
            SportsCacheKind.STANDINGS -> decodeStandings(jsonObject(value))
            SportsCacheKind.TEAMS -> array(value).objects(::decodeTeam)
            SportsCacheKind.MATCH_DETAIL -> decodeMatchDetail(jsonObject(value))
            SportsCacheKind.NEWS -> decodeNewsPage(jsonObject(value))
            SportsCacheKind.NEWS_ARTICLE -> decodeNews(jsonObject(value))
            SportsCacheKind.PLAY -> null
        }
    }.getOrNull()

    private fun league(value: SportsLeague) = JSONObject()
        .put("id", value.id).put("name", value.name).put("tabs", strings(value.tabs))
        .putNullable("shortName", value.shortName).putNullable("icon", value.icon)
        .putNullable("accent", value.accent).putNullable("sort", value.sort)

    private fun line(value: SportsLine) = JSONObject()
        .put("id", value.id).put("name", value.name).put("kind", value.kind)
        .putNullable("quality", value.quality)

    private fun side(value: SportsSide) = JSONObject()
        .put("name", value.name).putNullable("id", value.id).putNullable("shortName", value.shortName)
        .putNullable("logo", value.logo).putNullable("score", value.score).putNullable("scoreText", value.scoreText)
        .putNullable("winner", value.winner)

    private fun match(value: SportsMatch) = JSONObject()
        .put("id", value.id).putNullable("leagueId", value.leagueId).put("title", value.title)
        .put("status", value.status).put("kickoffMs", value.kickoffMs).put("home", value.home).put("away", value.away)
        .put("lines", JSONArray().apply { value.lines.forEach { put(line(it)) } })
        .putNullable("homeSide", value.homeSide?.let(::side)).putNullable("awaySide", value.awaySide?.let(::side))
        .putNullable("leagueName", value.leagueName).putNullable("period", value.period).putNullable("venue", value.venue)
        .putNullable("cover", value.cover).put("hasLive", value.hasLive).put("hasReplay", value.hasReplay)
        .putNullable("round", value.round).putNullable("note", value.note)
        .putNullable("sport", value.sport).putNullable("globalId", value.globalId).putNullable("updatedAt", value.updatedAt)
        .putNullable("replayDate", value.replayDate)

    private fun column(value: SportsColumn) = JSONObject()
        .put("key", value.key).put("label", value.label).put("align", value.align)
        .put("width", value.width).put("emphasis", value.emphasis)

    private fun standingRow(value: SportsStandingRow) = JSONObject()
        .put("team", side(value.team)).putNullable("rank", value.rank)
        .put("values", JSONObject().apply { value.values.forEach { (key, item) -> put(key, item) } })
        .putNullable("zone", value.zone)

    private fun standingGroup(value: SportsStandingGroup) = JSONObject()
        .putNullable("name", value.name)
        .put("columns", JSONArray().apply { value.columns.forEach { put(column(it)) } })
        .put("rows", JSONArray().apply { value.rows.forEach { put(standingRow(it)) } })

    private fun standings(value: SportsStandings) = JSONObject()
        .put("groups", JSONArray().apply { value.groups.forEach { put(standingGroup(it)) } })
        .putNullable("updatedAt", value.updatedAt)

    private fun team(value: SportsTeam) = JSONObject()
        .put("id", value.id).put("name", value.name).putNullable("shortName", value.shortName)
        .putNullable("logo", value.logo).putNullable("record", value.record).putNullable("rank", value.rank)
        .putNullable("group", value.group).putNullable("winPercent", value.winPercent)

    private fun player(value: SportsPlayer) = JSONObject()
        .put("id", value.id).put("name", value.name).putNullable("avatar", value.avatar)
        .putNullable("position", value.position).putNullable("number", value.number)

    private fun stat(value: SportsStat) = JSONObject()
        .put("label", value.label).put("value", value.value).putNullable("sub", value.sub)

    private fun block(value: SportsBlock) = JSONObject()
        .put("type", value.type).put("version", value.version).putNullable("title", value.title)
        .putNullable("id", value.id).put("raw", JSONObject(value.raw.toString()))

    private fun news(value: SportsNews) = JSONObject()
        .put("id", value.id).put("title", value.title).putNullable("summary", value.summary)
        .putNullable("cover", value.cover).putNullable("source", value.source).putNullable("publishedAt", value.publishedAt)
        .putNullable("leagueId", value.leagueId).putNullable("detailId", value.detailId)
        .put("blocks", JSONArray().apply { value.blocks.forEach { put(block(it)) } })

    private fun newsPage(value: SportsNewsPage) = JSONObject()
        .put("items", JSONArray().apply { value.items.forEach { put(news(it)) } })
        .put("page", value.page).put("hasMore", value.hasMore)

    private fun matchDetail(value: SportsMatchDetail) = JSONObject()
        .put("match", match(value.match)).putNullable("periodScores", value.periodScores?.let { JSONObject(it.toString()) })
        .put("events", JSONArray().apply { value.events.forEach { put(it) } })
        .put("stats", JSONArray().apply { value.stats.forEach { put(JSONObject(it.toString())) } })
        .put("homeRoster", JSONArray().apply { value.homeRoster.forEach { put(player(it)) } })
        .put("awayRoster", JSONArray().apply { value.awayRoster.forEach { put(player(it)) } })
        .put("news", JSONArray().apply { value.news.forEach { put(news(it)) } })
        .put("blocks", JSONArray().apply { value.blocks.forEach { put(block(it)) } })

    private fun decodeLeague(value: JSONObject): SportsLeague? {
        val id = value.requiredString("id") ?: return null
        val name = value.requiredString("name") ?: return null
        return SportsLeague(id, name, value.strings("tabs"), value.nullableString("shortName") ?: name,
            value.nullableString("icon"), value.nullableString("accent"), value.nullableInt("sort"))
    }

    private fun decodeLine(value: JSONObject): SportsLine? = SportsLine(
        value.requiredString("id") ?: return null, value.requiredString("name") ?: return null,
        value.requiredString("kind") ?: return null, value.nullableString("quality"),
    )

    private fun decodeSide(value: JSONObject?): SportsSide? {
        value ?: return null
        return SportsSide(value.nullableString("name") ?: return null, value.nullableString("id"), value.nullableString("shortName"),
            value.nullableString("logo"), value.nullableString("score"), value.nullableString("scoreText"), value.nullableBoolean("winner"))
    }

    private fun decodeMatch(value: JSONObject): SportsMatch? {
        val id = value.requiredString("id") ?: return null
        val title = value.requiredString("title") ?: return null
        val status = value.requiredString("status") ?: return null
        return SportsMatch(id, value.nullableString("leagueId"), title, status, value.optLong("kickoffMs"), value.optString("home"), value.optString("away"),
            value.arrayOrEmpty("lines").objects(::decodeLine), decodeSide(value.optObject("homeSide")), decodeSide(value.optObject("awaySide")),
            value.nullableString("leagueName"), value.nullableString("period"), value.nullableString("venue"), value.nullableString("cover"),
            value.optBoolean("hasLive"), value.optBoolean("hasReplay"), value.nullableString("round"), value.nullableString("note"),
            value.nullableString("sport"), value.nullableString("globalId"), value.optLong("updatedAt").takeIf { it > 0 },
            value.nullableString("replayDate"))
    }

    private fun decodeColumn(value: JSONObject): SportsColumn? = SportsColumn(
        value.requiredString("key") ?: return null, value.requiredString("label") ?: return null,
        value.optString("align", "center"), value.optString("width", "normal"), value.optBoolean("emphasis"),
    )

    private fun decodeStandingRow(value: JSONObject): SportsStandingRow? = SportsStandingRow(
        decodeSide(value.optObject("team")) ?: return null, value.nullableInt("rank"),
        value.objectOrEmpty("values").stringMap(), value.nullableString("zone"),
    )

    private fun decodeStandingGroup(value: JSONObject) = SportsStandingGroup(
        value.nullableString("name"), value.arrayOrEmpty("columns").objects(::decodeColumn), value.arrayOrEmpty("rows").objects(::decodeStandingRow),
    )

    private fun decodeStandings(value: JSONObject) = SportsStandings(
        value.arrayOrEmpty("groups").objects { decodeStandingGroup(it) }, value.nullableLong("updatedAt"),
    )

    private fun decodeTeam(value: JSONObject): SportsTeam? = SportsTeam(
        value.nullableString("id").orEmpty(), value.requiredString("name") ?: return null,
        value.nullableString("shortName"), value.nullableString("logo"), value.nullableString("record"), value.nullableInt("rank"),
        value.nullableString("group"), value.nullableString("winPercent"),
    )

    private fun decodePlayer(value: JSONObject): SportsPlayer? = SportsPlayer(
        value.nullableString("id").orEmpty(), value.requiredString("name") ?: return null,
        value.nullableString("avatar"), value.nullableString("position"), value.nullableString("number"),
    )

    private fun decodeBlock(value: JSONObject): SportsBlock? = SportsBlock(
        value.requiredString("type") ?: return null, value.optInt("version"), value.nullableString("title"),
        value.nullableString("id"), value.optObject("raw") ?: JSONObject(),
    )

    private fun decodeNews(value: JSONObject): SportsNews? = SportsNews(
        value.requiredString("id") ?: return null, value.requiredString("title") ?: return null,
        value.nullableString("summary"), value.nullableString("cover"), value.nullableString("source"),
        value.nullableLong("publishedAt"), value.nullableString("leagueId"), value.nullableString("detailId"),
        value.arrayOrEmpty("blocks").objects(::decodeBlock),
    )

    private fun decodeNewsPage(value: JSONObject) = SportsNewsPage(
        value.arrayOrEmpty("items").objects(::decodeNews), value.optInt("page", 1), value.optBoolean("hasMore"),
    )

    private fun decodeMatchDetail(value: JSONObject) = SportsMatchDetail(
        decodeMatch(value.optObject("match") ?: throw IllegalArgumentException("match missing"))
            ?: throw IllegalArgumentException("match invalid"),
        value.optObject("periodScores"), value.arrayOrEmpty("stats").objects { it },
        value.arrayOrEmpty("homeRoster").objects(::decodePlayer), value.arrayOrEmpty("awayRoster").objects(::decodePlayer),
        value.arrayOrEmpty("news").objects(::decodeNews), value.arrayOrEmpty("blocks").objects(::decodeBlock),
        value.arrayOrEmpty("events").objects { it },
    )

    private fun strings(values: List<String>) = JSONArray().apply { values.forEach(::put) }
    private fun array(value: Any?): JSONArray = value as? JSONArray ?: throw IllegalArgumentException("array expected")
    private fun jsonObject(value: Any?): JSONObject = value as? JSONObject ?: throw IllegalArgumentException("object expected")

    private fun <T> JSONArray.objects(decoder: (JSONObject) -> T?): List<T> = buildList {
        for (index in 0 until length()) optJSONObject(index)?.let(decoder)?.let(::add)
    }

    private fun JSONObject.putNullable(name: String, value: Any?): JSONObject = put(name, value ?: JSONObject.NULL)
    private fun JSONObject.optObject(name: String): JSONObject? = opt(name) as? JSONObject
    private fun JSONObject.objectOrEmpty(name: String): JSONObject = optObject(name) ?: JSONObject()
    private fun JSONObject.arrayOrEmpty(name: String): JSONArray = opt(name) as? JSONArray ?: JSONArray()
    private fun JSONObject.requiredString(name: String): String? = nullableString(name)?.takeIf { it.isNotBlank() }
    private fun JSONObject.nullableString(name: String): String? = if (!has(name) || isNull(name)) null else optString(name)
    private fun JSONObject.nullableLong(name: String): Long? = if (!has(name) || isNull(name)) null else optLong(name)
    private fun JSONObject.nullableInt(name: String): Int? = if (!has(name) || isNull(name)) null else optInt(name)
    private fun JSONObject.nullableBoolean(name: String): Boolean? = if (!has(name) || isNull(name)) null else optBoolean(name)
    private fun JSONObject.strings(name: String): List<String> = arrayOrEmpty(name).let { array ->
        buildList { for (index in 0 until array.length()) array.optString(index).takeIf(String::isNotBlank)?.let(::add) }
    }
    private fun JSONObject.stringMap(): Map<String, String> = buildMap {
        val keys = keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (!isNull(key)) put(key, optString(key))
        }
    }
}
