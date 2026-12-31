package com.iduanju.jiebudiao.ui.sports

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class SportsEntityKey(
    val pluginId: String,
    val entityId: String,
    val leagueId: String? = null,
) {
    init {
        require(pluginId.isNotBlank()) { "pluginId must not be blank" }
        require(entityId.isNotBlank()) { "entityId must not be blank" }
    }

    internal val syncId: String get() = JSONArray().put(pluginId).put(entityId).put(leagueId.orEmpty()).toString()

    internal fun toJson(): JSONObject = JSONObject().put("pluginId", pluginId)
        .put("entityId", entityId).put("leagueId", leagueId)
}

internal fun Set<SportsEntityKey>.follows(key: SportsEntityKey): Boolean =
    key in this || (key.leagueId != null && key.copy(leagueId = null) in this)

class SportsFollowStore(
    private val preferences: SharedPreferences,
    private val preferenceKey: String = DEFAULT_KEY,
) {
    constructor(context: Context, kind: String = DEFAULT_KEY) : this(
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE), kind,
    )

    fun isFollowing(key: SportsEntityKey): Boolean = load().follows(key)

    fun toggle(key: SportsEntityKey): Boolean = key in update { keys ->
        if (keys.follows(key)) keys - key - key.copy(leagueId = null) else keys + key
    }

    internal fun update(transform: (Set<SportsEntityKey>) -> Set<SportsEntityKey>): Set<SportsEntityKey> =
        synchronized(Companion) { transform(load()).also { edit(it).apply() } }

    internal fun merge(restored: Set<SportsEntityKey>, before: Set<String>?, deleted: Set<String>): Boolean =
        synchronized(Companion) {
            val current = load()
            val merged = current.filterTo(linkedSetOf()) { it.syncId !in (before ?: deleted) }
            restored.filterTo(merged) { before == null || it.syncId !in before || it in current }
            edit(merged).commit()
        }

    fun followedKeys(): Set<SportsEntityKey> = load()

    internal fun observe(onChange: (Set<SportsEntityKey>) -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == preferenceKey || key == null) onChange(load())
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onChange(load())
        return { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private fun load(): Set<SportsEntityKey> = runCatching {
        decode(JSONArray(preferences.getString(preferenceKey, "[]") ?: "[]"))
    }.getOrDefault(emptySet())

    private fun edit(keys: Set<SportsEntityKey>): SharedPreferences.Editor {
        val rows = JSONArray()
        keys.sortedWith(compareBy<SportsEntityKey> { it.pluginId }.thenBy { it.entityId }.thenBy { it.leagueId })
            .forEach { rows.put(it.toJson()) }
        return preferences.edit().putString(preferenceKey, rows.toString())
    }

    internal companion object {
        const val PREFERENCES_NAME = "idj_sports"
        const val DEFAULT_KEY = "followed_entities"
        val kinds = setOf(DEFAULT_KEY, "matches", "leagues")

        fun decode(rows: JSONArray): Set<SportsEntityKey> = buildSet {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val pluginId = row.optString("pluginId").trim()
                val entityId = row.optString("entityId").trim()
                if (pluginId.isBlank() || entityId.isBlank()) continue
                add(SportsEntityKey(pluginId, entityId, (row.opt("leagueId") as? String)?.takeIf(String::isNotBlank)))
            }
        }
    }
}

data class SportsReminderMatch(
    val key: SportsEntityKey?,
    val kickoffMs: Long,
    val status: String,
    val hasTeam: Boolean = true,
    val matchId: String = key?.entityId.orEmpty(),
    val leagueId: String? = null,
    val title: String? = null,
    val pluginName: String? = null,
)

data class SportsReminderCandidate(
    val key: SportsEntityKey,
    val kickoffMs: Long,
    val matchId: String = key.entityId,
    val leagueId: String? = null,
    val title: String? = null,
    val pluginName: String? = null,
)

object SportsReminderPlanner {
    internal const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L

    internal fun update(previous: List<SportsReminderMatch>, sources: Collection<SportsHomeSource>, nowMs: Long,
        date: LocalDate? = null): List<SportsReminderMatch> {
        val snapshots = sources.filter { source ->
            val matches = source.matches
            source.activeLeagueId != null && matches.data != null && !matches.loading &&
                matches.error == null && !matches.stale && !matches.offline
        }
        val replaced = snapshots.map { it.pluginId to it.activeLeagueId }.toSet()
        val incoming = snapshots.flatMap { source ->
            source.matches.data.orEmpty().filter { it.leagueId == source.activeLeagueId && !it.isCarried }.flatMap { match ->
                val teams = listOfNotNull(match.homeSide?.id, match.awaySide?.id).filter(String::isNotBlank).distinct()
                teams.ifEmpty { listOf(match.id) }.map { teamId ->
                    SportsReminderMatch(
                        key = SportsEntityKey(source.pluginId, teamId), kickoffMs = match.kickoffMs,
                        status = match.forDisplay(nowMs).status, matchId = match.id, leagueId = match.leagueId,
                        title = match.title, pluginName = source.pluginName, hasTeam = teams.isNotEmpty(),
                    )
                }
            }
        }
        val updated = incoming.mapTo(hashSetOf()) { it.key?.pluginId to it.matchId }
        val zone = ZoneId.systemDefault()
        val retained = previous.filter { row ->
            (row.key?.pluginId to row.leagueId) !in replaced ||
                date != null && (row.key?.pluginId to row.matchId) !in updated &&
                Instant.ofEpochMilli(row.kickoffMs).atZone(zone).toLocalDate() != date
        }
        return (incoming + retained).filter { it.kickoffMs > nowMs }.sortedBy { it.kickoffMs }.take(5000)
    }

    fun plan(matches: Iterable<SportsReminderMatch>, nowMs: Long): List<SportsReminderCandidate> {
        val deadlineMs = nowMs + SEVEN_DAYS_MS
        return matches
            .asSequence()
            .filter { match ->
                val key = match.key
                key != null &&
                    match.kickoffMs > 0L &&
                    match.kickoffMs > nowMs &&
                    match.kickoffMs <= deadlineMs &&
                    SportsPhase.parse(match.status) == SportsPhase.UPCOMING
            }
            .map { match ->
                SportsReminderCandidate(
                    key = match.key!!,
                    kickoffMs = match.kickoffMs,
                    matchId = match.matchId,
                    leagueId = match.leagueId,
                    title = match.title,
                    pluginName = match.pluginName,
                )
            }
            .sortedWith(compareBy<SportsReminderCandidate> { it.kickoffMs }
                .thenBy { it.key.pluginId }
                .thenBy { it.key.entityId })
            .distinctBy { "${it.key.pluginId}:${it.matchId}" }
            .toList()
    }
}
