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

    /** Plans only explicitly enabled reminders. Following a team is intentionally unrelated. */
    fun plan(
        matches: Iterable<SportsReminderMatch>,
        enabledKeys: Set<SportsEntityKey>,
        nowMs: Long,
    ): List<SportsReminderCandidate> {
        val deadlineMs = nowMs + SEVEN_DAYS_MS
        return matches
            .asSequence()
            .filter { match ->
                val key = match.key
                key != null &&
                    key in enabledKeys &&
                    match.kickoffMs > 0L &&
                    match.kickoffMs > nowMs &&
                    match.kickoffMs <= deadlineMs &&
                    match.status.trim().lowercase(Locale.ROOT) == "scheduled"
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

    fun plan(matches: Iterable<SportsReminderMatch>, nowMs: Long): List<SportsReminderCandidate> =
        plan(matches, emptySet(), nowMs)
}

/** Persisted opt-in reminder state. This store deliberately has no dependency on follow state. */
class SportsReminderStore(
    private val preferences: SharedPreferences,
    private val enabledKey: String = DEFAULT_ENABLED_KEY,
    private val snapshotsKey: String = DEFAULT_SNAPSHOTS_KEY,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE),
    )

    @Synchronized
    fun isEnabled(key: SportsEntityKey): Boolean = enabledKeys().contains(key)

    @Synchronized
    fun enabledKeys(): Set<SportsEntityKey> = runCatching {
        val rows = JSONArray(preferences.getString(enabledKey, "[]") ?: "[]")
        buildSet {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val pluginId = row.optString("pluginId").trim()
                val matchId = row.optString("matchId").trim()
                if (pluginId.isNotBlank() && matchId.isNotBlank()) add(SportsEntityKey(pluginId, matchId))
            }
        }
    }.getOrDefault(emptySet())

    @Synchronized
    fun setEnabled(key: SportsEntityKey, enabled: Boolean): Boolean {
        val next = enabledKeys().toMutableSet()
        if (enabled) next.add(key) else next.remove(key)
        saveEnabled(next)
        return enabled
    }

    @Synchronized
    fun snapshots(): List<SportsReminderMatch> = decodeSnapshots(preferences.getString(snapshotsKey, "[]"))

    @Synchronized
    fun putSnapshot(snapshot: SportsReminderMatch) {
        val key = snapshot.key ?: return
        val next = snapshots().filterNot { it.key == key } + snapshot
        preferences.edit().putString(snapshotsKey, encodeSnapshots(next)).apply()
    }

    @Synchronized
    fun removeSnapshot(key: SportsEntityKey) {
        preferences.edit().putString(snapshotsKey, encodeSnapshots(snapshots().filterNot { it.key == key })).apply()
    }

    private fun saveEnabled(keys: Set<SportsEntityKey>) {
        val rows = JSONArray()
        keys.sortedWith(compareBy<SportsEntityKey> { it.pluginId }.thenBy { it.entityId }).forEach {
            rows.put(JSONObject().put("pluginId", it.pluginId).put("matchId", it.entityId))
        }
        preferences.edit().putString(enabledKey, rows.toString()).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "idj_sports"
        const val DEFAULT_ENABLED_KEY = "enabled_match_reminders"
        const val DEFAULT_SNAPSHOTS_KEY = "reminder_match_snapshots"

        fun encodeSnapshots(rows: List<SportsReminderMatch>): String = JSONArray().apply {
            rows.forEach { row ->
                val key = row.key ?: return@forEach
                put(JSONObject().put("pluginId", key.pluginId).put("matchId", row.matchId)
                    .put("kickoffMs", row.kickoffMs).put("status", row.status)
                    .put("leagueId", row.leagueId ?: JSONObject.NULL).put("title", row.title ?: JSONObject.NULL)
                    .put("pluginName", row.pluginName ?: JSONObject.NULL))
            }
        }.toString()

        fun decodeSnapshots(raw: String?): List<SportsReminderMatch> = runCatching {
            val rows = JSONArray(raw ?: "[]")
            buildList {
                for (index in 0 until rows.length()) {
                    val row = rows.optJSONObject(index) ?: continue
                    val pluginId = row.optString("pluginId").trim()
                    val matchId = row.optString("matchId").trim()
                    if (pluginId.isBlank() || matchId.isBlank()) continue
                    add(SportsReminderMatch(
                        key = SportsEntityKey(pluginId, matchId), kickoffMs = row.optLong("kickoffMs"),
                        status = row.optString("status"), matchId = matchId,
                        leagueId = row.optString("leagueId").takeUnless { it.isBlank() || it == "null" },
                        title = row.optString("title").takeUnless { it.isBlank() || it == "null" },
                        pluginName = row.optString("pluginName").takeUnless { it.isBlank() || it == "null" },
                    ))
                }
            }
        }.getOrDefault(emptyList())
    }
}
