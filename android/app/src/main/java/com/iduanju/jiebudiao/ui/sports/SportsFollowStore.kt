package com.iduanju.jiebudiao.ui.sports

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class SportsEntityKey(
    val pluginId: String,
    val entityId: String,
) {
    init {
        require(pluginId.isNotBlank()) { "pluginId must not be blank" }
        require(entityId.isNotBlank()) { "entityId must not be blank" }
    }
}

class SportsFollowStore(
    private val preferences: SharedPreferences,
    private val preferenceKey: String = DEFAULT_KEY,
) {
    constructor(context: Context) : this(
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE),
    )

    @Synchronized
    fun isFollowing(key: SportsEntityKey): Boolean = load().contains(key)

    @Synchronized
    fun toggle(key: SportsEntityKey): Boolean {
        val next = load().toMutableSet()
        val following = if (next.add(key)) {
            true
        } else {
            next.remove(key)
            false
        }
        save(next)
        return following
    }

    @Synchronized
    fun followedKeys(): Set<SportsEntityKey> = load()

    private fun load(): Set<SportsEntityKey> = runCatching {
        val rows = JSONArray(preferences.getString(preferenceKey, "[]") ?: "[]")
        buildSet {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val pluginId = row.optString("pluginId").trim()
                val entityId = row.optString("entityId").trim()
                if (pluginId.isBlank() || entityId.isBlank()) continue
                add(SportsEntityKey(pluginId, entityId))
            }
        }
    }.getOrDefault(emptySet())

    private fun save(keys: Set<SportsEntityKey>) {
        val rows = JSONArray()
        keys.sortedWith(compareBy<SportsEntityKey> { it.pluginId }.thenBy { it.entityId })
            .forEach { key ->
                rows.put(
                    JSONObject()
                        .put("pluginId", key.pluginId)
                        .put("entityId", key.entityId),
                )
            }
        preferences.edit().putString(preferenceKey, rows.toString()).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "idj_sports"
        const val DEFAULT_KEY = "followed_entities"
    }
}

data class SportsReminderMatch(
    val key: SportsEntityKey?,
    val kickoffMs: Long,
    val status: String,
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
    private const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L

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
                    !match.status.trim().lowercase(Locale.ROOT).let { it == "cancelled" || it == "canceled" }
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
