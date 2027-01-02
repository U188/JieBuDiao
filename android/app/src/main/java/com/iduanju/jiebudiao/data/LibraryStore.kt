package com.iduanju.jiebudiao.data

import android.content.Context
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.Snapshot
import org.json.JSONArray
import org.json.JSONObject

/** Watch progress (iOS WatchProgress) — local only, SharedPreferences JSON. */
data class WatchProgress(
    val seriesId: String, val title: String, val cover: String,
    val episodeIndex: Int, val episodeNumber: Int, val seconds: Double, val duration: Double, val updatedAt: Long,
    /** Channel name and group of a live list; empty for dramas. */
    val episodeTitle: String = "", val episodeGroup: String = "",
) {
    val fraction: Float get() = if (duration > 0) (seconds / duration).toFloat().coerceIn(0f, 1f) else 0f
    val isLive: Boolean get() = seriesId.startsWith("tvl:") || runCatching { com.iduanju.jiebudiao.data.Catalog.isPluginLive(seriesId) }.getOrDefault(false)
    val resumeLabel: String get() = when {
        isLive && episodeTitle.isNotEmpty() -> "直播 · $episodeTitle"
        isLive -> "直播"
        else -> "看到第${episodeNumber}集"
    }
}

/** LWW tombstone metadata so deleted or cleared search history is never resurrected by backup / WebDAV merge. */
data class SearchHistoryMeta(
    val added: Map<String, Long> = emptyMap(),
    val deleted: Map<String, Long> = emptyMap(),
    val clearedAt: Long = 0L,
) {
    fun toJSON(): JSONObject = JSONObject().apply {
        put("added", JSONObject().apply { added.forEach { (k, v) -> put(k, v) } })
        put("deleted", JSONObject().apply { deleted.forEach { (k, v) -> put(k, v) } })
        put("clearedAt", clearedAt)
    }

    companion object {
        fun fromJSON(raw: String?): SearchHistoryMeta {
            if (raw.isNullOrBlank()) return SearchHistoryMeta()
            return runCatching { fromJSON(JSONObject(raw)) }.getOrDefault(SearchHistoryMeta())
        }

        fun fromJSON(o: JSONObject?): SearchHistoryMeta {
            if (o == null) return SearchHistoryMeta()
            val added = LinkedHashMap<String, Long>()
            o.optJSONObject("added")?.let { a -> a.keys().forEach { k -> added[k] = a.optLong(k, 0L) } }
            val deleted = LinkedHashMap<String, Long>()
            o.optJSONObject("deleted")?.let { d -> d.keys().forEach { k -> deleted[k] = d.optLong(k, 0L) } }
            return SearchHistoryMeta(added = added, deleted = deleted, clearedAt = o.optLong("clearedAt", 0L))
        }
    }
}

/** LWW tombstone metadata so deleted or cleared watch/playback history is never resurrected by sync. */
data class WatchHistoryMeta(
    val deleted: Map<String, Long> = emptyMap(),
    val clearedAt: Long = 0L,
) {
    internal fun normalizedDeletions(): Map<String, Long> = buildMap {
        for ((id, time) in deleted) {
            val sid = LibraryStore.normalizePortableSid(id)
            if (time > (get(sid) ?: clearedAt)) put(sid, time)
        }
    }

    fun toJSON(): JSONObject = JSONObject().apply {
        put("deleted", JSONObject().apply { deleted.forEach { (k, v) -> put(k, v) } })
        put("clearedAt", clearedAt)
    }

    companion object {
        fun fromJSON(raw: String?): WatchHistoryMeta {
            if (raw.isNullOrBlank()) return WatchHistoryMeta()
            return runCatching { fromJSON(JSONObject(raw)) }.getOrDefault(WatchHistoryMeta())
        }

        fun fromJSON(o: JSONObject?): WatchHistoryMeta {
            if (o == null) return WatchHistoryMeta()
            val deleted = LinkedHashMap<String, Long>()
            o.optJSONObject("deleted")?.let { d -> d.keys().forEach { k -> deleted[k] = d.optLong(k, 0L) } }
            return WatchHistoryMeta(deleted = deleted, clearedAt = o.optLong("clearedAt", 0L))
        }
    }
}

/** LWW tombstone metadata so removed or cleared favorites are never resurrected by sync. */
data class FavoritesMeta(
    val added: Map<String, Long> = emptyMap(),
    val deleted: Map<String, Long> = emptyMap(),
    val clearedAt: Long = 0L,
) {
    fun toJSON(): JSONObject = JSONObject().apply {
        put("added", JSONObject().apply { added.forEach { (k, v) -> put(k, v) } })
        put("deleted", JSONObject().apply { deleted.forEach { (k, v) -> put(k, v) } })
        put("clearedAt", clearedAt)
    }

    companion object {
        fun fromJSON(raw: String?): FavoritesMeta {
            if (raw.isNullOrBlank()) return FavoritesMeta()
            return runCatching { fromJSON(JSONObject(raw)) }.getOrDefault(FavoritesMeta())
        }

        fun fromJSON(o: JSONObject?): FavoritesMeta {
            if (o == null) return FavoritesMeta()
            val added = LinkedHashMap<String, Long>()
            o.optJSONObject("added")?.let { a -> a.keys().forEach { k -> added[k] = a.optLong(k, 0L) } }
            val deleted = LinkedHashMap<String, Long>()
            o.optJSONObject("deleted")?.let { d -> d.keys().forEach { k -> deleted[k] = d.optLong(k, 0L) } }
            return FavoritesMeta(added = added, deleted = deleted, clearedAt = o.optLong("clearedAt", 0L))
        }
    }
}

/** iOS LibraryStore: history (continue watching) + favourites + per-series playback choices. Main thread only. */
class LibraryStore(ctx: Context, onWriteFailure: () -> Unit) {
    private val sp = ctx.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val checkpoint = ctx.getSharedPreferences("library_playback", Context.MODE_PRIVATE)
    private val writer = LibraryWriter(sp, checkpoint, onWriteFailure)

    val history = mutableStateListOf<WatchProgress>()
    private val historyDeleted = LinkedHashMap<String, Long>()
    private var historyClearedAt: Long = 0L
    val favorites = mutableStateMapOf<String, Triple<String, String, Long>>()
    private val favAdded = LinkedHashMap<String, Long>()
    private val favDeleted = LinkedHashMap<String, Long>()
    private var favClearedAt: Long = 0L
    val searchHistory = mutableStateListOf<String>()
    private val searchAdded = LinkedHashMap<String, Long>()
    private val searchDeleted = LinkedHashMap<String, Long>()
    private var searchClearedAt: Long = 0L
    private val lineChoice = LinkedHashMap<String, String>()
    private val qualityChoice = LinkedHashMap<String, String>()

    private val peekCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()

    init {
        Snapshot.withMutableSnapshot { loadFromPrefsLocked() }
    }

    private fun loadFromPrefsLocked() {
        history.clear()
        historyDeleted.clear()
        historyClearedAt = 0L
        favorites.clear()
        favAdded.clear()
        favDeleted.clear()
        favClearedAt = 0L
        searchHistory.clear()
        searchAdded.clear()
        searchDeleted.clear()
        searchClearedAt = 0L
        peekCache.clear()
        runCatching {
            val records = JSONArray(sp.getString("history", "[]") ?: "[]")
            for (index in 0 until records.length()) records.optJSONObject(index)?.let {
                val wp = readProgress(it) ?: return@let
                history.add(wp)
                updatePeek(wp.seriesId, wp.title, wp.cover)
            }
        }
        runCatching {
            val f = JSONObject(sp.getString("fav", "{}") ?: "{}")
            f.keys().forEach { rawK ->
                val k = normalizePortableSid(rawK)
                f.optJSONObject(rawK)?.let {
                    val t = it.optString("title"); val c = it.optString("cover"); val at = it.optLong("at")
                    favorites[k] = Triple(t, c, at)
                    if (at > 0L) favAdded[k] = at
                    updatePeek(k, t, c)
                }
            }
        }
        val hMeta = WatchHistoryMeta.fromJSON(sp.getString("historyMeta", null))
        historyDeleted.putAll(hMeta.normalizedDeletions())
        historyClearedAt = hMeta.clearedAt
        val latest = runCatching { checkpoint.getString("latest", null)?.let { readProgress(JSONObject(it)) } }.getOrNull()
        val first = history.firstOrNull()
        if (latest != null && first != null && latest.seriesId == first.seriesId &&
            latest.updatedAt > maxOf(first.updatedAt, historyDeletion(latest.seriesId))) {
            history[0] = latest
            updatePeek(latest.seriesId, latest.title, latest.cover)
        }
        val fMeta = FavoritesMeta.fromJSON(sp.getString("favMeta", null))
        fMeta.added.forEach { (k, v) ->
            val nk = normalizePortableSid(k)
            if (v > (favAdded[nk] ?: 0L)) favAdded[nk] = v
        }
        fMeta.deleted.forEach { (k, v) -> favDeleted[normalizePortableSid(k)] = v }
        favClearedAt = fMeta.clearedAt
        reloadChoices()
        val meta = SearchHistoryMeta.fromJSON(sp.getString("searchMeta", null))
        searchAdded.putAll(meta.added)
        searchDeleted.putAll(meta.deleted)
        searchClearedAt = meta.clearedAt
        runCatching {
            val a = JSONArray(sp.getString("search", "[]"))
            val seen = LinkedHashSet<String>()
            for (i in 0 until a.length()) {
                val term = a.optString(i).trim()
                if (term.isNotEmpty() && seen.add(term)) searchHistory.add(term)
            }
        }
    }

    private fun updatePeek(sid: String, title: String, cover: String) {
        if (sid.isEmpty()) return
        val prev = peekCache[sid]
        val t = title.ifEmpty { prev?.first.orEmpty() }
        val c = cover.ifEmpty { prev?.second.orEmpty() }
        if (t.isNotEmpty() || c.isNotEmpty()) peekCache[sid] = t to c
    }

    /** Thread-safe cover/title peek (safe to call from Dispatchers.IO without touching Compose snapshot state). */
    fun peekTitleSafe(sid: String): String = peekCache[sid]?.first.orEmpty()
    fun peekCoverSafe(sid: String): String = peekCache[sid]?.second.orEmpty()

    fun watchHistoryMeta(): WatchHistoryMeta = WatchHistoryMeta(
        deleted = historyDeleted.toMap(),
        clearedAt = historyClearedAt,
    )

    fun favoritesMeta(): FavoritesMeta = FavoritesMeta(
        added = favAdded.toMap(),
        deleted = favDeleted.toMap(),
        clearedAt = favClearedAt,
    )

    fun searchHistoryMeta(): SearchHistoryMeta = SearchHistoryMeta(
        added = searchAdded.toMap(),
        deleted = searchDeleted.toMap(),
        clearedAt = searchClearedAt,
    )

    private fun nextSearchTime(): Long {
        val latest = maxOf(searchClearedAt, searchAdded.values.maxOrNull() ?: 0L, searchDeleted.values.maxOrNull() ?: 0L)
        return maxOf(System.currentTimeMillis(), latest + 1L)
    }

    fun addSearch(q: String) {
        val term = q.trim()
        if (term.isEmpty()) return
        val now = nextSearchTime()
        searchHistory.remove(term)
        searchHistory.add(0, term)
        searchAdded[term] = now
        searchDeleted.remove(term)
        trimSearchMeta()
        saveSearch()
    }

    fun removeSearch(q: String) {
        val term = q.trim()
        if (term.isEmpty()) return
        val now = nextSearchTime()
        searchHistory.removeAll { it == q || it.trim() == term }
        searchAdded.remove(q)
        searchAdded.remove(term)
        searchDeleted[term] = now
        trimSearchMeta()
        saveSearch()
    }

    fun clearSearch() {
        val now = nextSearchTime()
        for (term in searchHistory) {
            val t = term.trim()
            if (t.isNotEmpty()) searchDeleted[t] = now
        }
        searchHistory.clear()
        searchAdded.clear()
        searchClearedAt = now
        trimSearchMeta()
        saveSearch()
    }

    private fun trimSearchMeta() {
        val active = searchHistory.toHashSet()
        searchAdded.keys.retainAll(active)
        if (searchDeleted.size > MAX_SEARCH_TOMBSTONES) {
            val keep = searchDeleted.entries.sortedByDescending { it.value }.take(MAX_SEARCH_TOMBSTONES)
            searchDeleted.clear()
            keep.forEach { (k, v) -> searchDeleted[k] = v }
        }
    }

    private fun saveSearch() {
        sp.edit()
            .putString("search", JSONArray(searchHistory.toList()).toString())
            .putString("searchMeta", searchHistoryMeta().toJSON().toString())
            .apply()
    }

    val continueWatching: List<WatchProgress> get() = history.sortedByDescending { it.updatedAt }
    internal val homeWatching by derivedStateOf {
        val limit = 10
        val recent = ArrayList<WatchProgress>(limit)
        for (record in history) {
            if (recent.size == limit && record.updatedAt <= recent.last().updatedAt) continue
            val before = recent.indexOfFirst { it.updatedAt < record.updatedAt }
            if (recent.size == limit) recent.removeAt(recent.lastIndex)
            if (before < 0) recent.add(record) else recent.add(before, record)
        }
        recent.toList()
    }
    fun progress(sid: String): WatchProgress? = history.firstOrNull { it.seriesId == sid }

    internal fun historyDeletion(seriesId: String) = maxOf(historyDeleted[normalizePortableSid(seriesId)] ?: 0L, historyClearedAt)

    fun record(p: WatchProgress) {
        val sid = normalizePortableSid(p.seriesId)
        val ts = maxOf(p.updatedAt, historyDeletion(sid) + 1L, (progress(sid)?.updatedAt ?: 0L) + 1L)
        val normalized = p.copy(seriesId = sid, updatedAt = ts)
        updatePeek(normalized.seriesId, normalized.title, normalized.cover)
        if (history.firstOrNull()?.seriesId == sid) {
            history[0] = normalized
            writer.progress(history.toList())
        } else {
            history.removeAll { it.seriesId == sid }
            history.add(0, normalized)
            saveHistory()
        }
    }

    fun clearHistory() {
        val now = System.currentTimeMillis()
        val maxExisting = history.maxOfOrNull { it.updatedAt } ?: 0L
        val maxDeleted = historyDeleted.values.maxOrNull() ?: 0L
        historyClearedAt = maxOf(now, maxOf(maxExisting, maxDeleted, historyClearedAt) + 1L)
        historyDeleted.clear()
        history.clear()
        saveHistory()
    }

    fun removeProgress(sid: String) = removeWatchRecords(setOf(sid))

    fun removeWatchRecords(seriesIds: Set<String>) {
        val timestamps = seriesIds.associate { normalizePortableSid(it) to 0L }.toMutableMap()
        val now = System.currentTimeMillis()
        for (record in history) {
            val sid = normalizePortableSid(record.seriesId)
            val previous = timestamps[sid] ?: continue
            timestamps[sid] = maxOf(previous, record.updatedAt)
        }
        for ((sid, timestamp) in timestamps) {
            historyDeleted[sid] = maxOf(now, timestamp + 1L, historyDeletion(sid) + 1L)
        }
        history.removeAll { normalizePortableSid(it.seriesId) in timestamps }
        saveHistory()
    }

    fun mergeCloudWatchHistory(incoming: List<WatchProgress>): Int {
        if (incoming.isEmpty()) return 0
        val incomingSids = incoming.map { normalizePortableSid(it.seriesId) }.toHashSet()
        val (merged, mergedMeta) = mergeWatchHistoryState(
            localItems = history.toList(),
            localMeta = watchHistoryMeta(),
            incomingItems = incoming,
            incomingMeta = WatchHistoryMeta(),
            preferIncomingSyntheticOrder = true,
        )
        history.clear()
        history.addAll(merged)
        historyDeleted.clear(); historyDeleted.putAll(mergedMeta.deleted)
        historyClearedAt = mergedMeta.clearedAt
        for (p in merged) updatePeek(p.seriesId, p.title, p.cover)
        saveHistory()
        return merged.count { it.seriesId in incomingSids }
    }

    fun isFavorite(sid: String) = favorites.containsKey(normalizePortableSid(sid)) || favorites.containsKey(sid)

    fun toggleFavorite(sid: String, title: String, cover: String) {
        val nsid = normalizePortableSid(sid)
        val now = System.currentTimeMillis()
        val removed = favorites.remove(nsid) ?: favorites.remove(sid)
        val nowFavorite: Boolean
        if (removed == null) {
            val floor = maxOf(favDeleted[nsid] ?: 0L, favClearedAt)
            val ts = maxOf(now, floor + 1L)
            favorites[nsid] = Triple(title, cover, ts)
            favAdded[nsid] = ts
            favDeleted.remove(nsid)
            updatePeek(nsid, title, cover)
            nowFavorite = true
        } else {
            val prevAdd = maxOf(removed.third, favAdded[nsid] ?: 0L)
            favAdded.remove(nsid)
            favDeleted[nsid] = maxOf(now, prevAdd + 1L, (favDeleted[nsid] ?: 0L) + 1L)
            nowFavorite = false
        }
        trimFavMeta()
        saveFavorites()
        com.iduanju.jiebudiao.core.plugin.PluginVideo.parseSid(nsid)?.let { (pid, rawSid) ->
            runCatching { com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.syncFavoriteAsync(pid, rawSid, nowFavorite) }
        }
    }

    fun removeFavorite(sid: String) {
        val nsid = normalizePortableSid(sid)
        val removed = favorites.remove(nsid) ?: favorites.remove(sid)
        val now = System.currentTimeMillis()
        val prevAdd = maxOf(removed?.third ?: 0L, favAdded[nsid] ?: 0L)
        favAdded.remove(nsid)
        favDeleted[nsid] = maxOf(now, prevAdd + 1L, (favDeleted[nsid] ?: 0L) + 1L)
        trimFavMeta()
        saveFavorites()
        com.iduanju.jiebudiao.core.plugin.PluginVideo.parseSid(nsid)?.let { (pid, rawSid) ->
            runCatching { com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.syncFavoriteAsync(pid, rawSid, false) }
        }
    }

    /** Merges cloud favorites (e.g. from a logged-in plugin account) while respecting local LWW deletion tombstones. */
    fun mergeCloudFavorites(incoming: List<Triple<String, Pair<String, String>, Long>>) {
        if (incoming.isEmpty()) return
        val incFavMap = LinkedHashMap<String, Triple<String, String, Long>>()
        val incAdded = LinkedHashMap<String, Long>()
        for ((rawSid, pair, at) in incoming) {
            val nsid = normalizePortableSid(rawSid)
            incFavMap[nsid] = Triple(pair.first, pair.second, at)
            if (at > (incAdded[nsid] ?: 0L)) incAdded[nsid] = at
        }
        val (mergedFavs, mergedFMeta) = mergeFavoritesState(
            localItems = favorites.toMap(),
            localMeta = favoritesMeta(),
            incomingItems = incFavMap,
            incomingMeta = FavoritesMeta(added = incAdded),
        )
        favorites.clear()
        favorites.putAll(mergedFavs)
        favAdded.clear(); favAdded.putAll(mergedFMeta.added)
        favDeleted.clear(); favDeleted.putAll(mergedFMeta.deleted)
        favClearedAt = mergedFMeta.clearedAt
        for ((sid, v) in mergedFavs) updatePeek(sid, v.first, v.second)
        saveFavorites()
    }

    fun removeFavorites(sids: Collection<String>) {
        if (sids.isEmpty()) return
        val now = System.currentTimeMillis()
        for (raw in sids) {
            val nsid = normalizePortableSid(raw)
            val removed = favorites.remove(nsid) ?: favorites.remove(raw)
            val prevAdd = maxOf(removed?.third ?: 0L, favAdded[nsid] ?: 0L)
            favAdded.remove(nsid)
            favDeleted[nsid] = maxOf(now, prevAdd + 1L, (favDeleted[nsid] ?: 0L) + 1L)
        }
        trimFavMeta()
        saveFavorites()
    }

    fun clearFavorites() {
        val now = System.currentTimeMillis()
        val maxAdd = maxOf(favorites.values.maxOfOrNull { it.third } ?: 0L, favAdded.values.maxOrNull() ?: 0L)
        val clearTs = maxOf(now, maxAdd + 1L, favClearedAt + 1L)
        for (k in favorites.keys.toList()) {
            val nsid = normalizePortableSid(k)
            favAdded.remove(nsid)
            favDeleted[nsid] = maxOf(clearTs, (favDeleted[nsid] ?: 0L) + 1L)
        }
        favorites.clear()
        favAdded.clear()
        favClearedAt = clearTs
        trimFavMeta()
        saveFavorites()
    }

    private fun trimFavMeta() {
        val active = favorites.keys.toHashSet()
        favAdded.keys.retainAll(active)
        if (favDeleted.size > MAX_HISTORY_TOMBSTONES) {
            val keep = favDeleted.entries.sortedByDescending { it.value }.take(MAX_HISTORY_TOMBSTONES)
            favDeleted.clear()
            keep.forEach { (k, v) -> favDeleted[k] = v }
        }
    }

    internal fun savePending() = writer.savePending()

    suspend fun flush() {
        if (!writer.flush(history.toList(), watchHistoryMeta(), favorites.toMap(), favoritesMeta())) {
            throw AppBackup.BackupException("无法保存观看记录与收藏")
        }
    }

    fun reloadChoices() {
        lineChoice.clear()
        qualityChoice.clear()
        runCatching { readMap("lineChoice", lineChoice) }
        runCatching { readMap("qualityChoice", qualityChoice) }
    }

    /** Smart-merge incoming progress, favorites, and search history (all tombstone-aware) on Main thread. */
    suspend fun mergePortable(
        incomingProgress: List<WatchProgress>,
        incomingFavorites: List<Triple<String, Pair<String, String>, Long>>,
        incomingSearch: List<String>,
        incomingSearchMeta: SearchHistoryMeta = SearchHistoryMeta(),
        incomingProgressMeta: WatchHistoryMeta = WatchHistoryMeta(),
        incomingFavoritesMeta: FavoritesMeta = FavoritesMeta(),
    ) {
        if (incomingProgress.isNotEmpty() || incomingProgressMeta.clearedAt > 0L || incomingProgressMeta.deleted.isNotEmpty()) {
            val (mergedHistory, mergedHMeta) = mergeWatchHistoryState(
                localItems = history.toList(),
                localMeta = watchHistoryMeta(),
                incomingItems = incomingProgress,
                incomingMeta = incomingProgressMeta,
            )
            history.clear()
            history.addAll(mergedHistory)
            historyDeleted.clear(); historyDeleted.putAll(mergedHMeta.deleted)
            historyClearedAt = mergedHMeta.clearedAt
            for (p in mergedHistory) updatePeek(p.seriesId, p.title, p.cover)
        }

        if (incomingFavorites.isNotEmpty() || incomingFavoritesMeta.clearedAt > 0L || incomingFavoritesMeta.deleted.isNotEmpty()) {
            val incFavMap = LinkedHashMap<String, Triple<String, String, Long>>()
            val incAdded = LinkedHashMap(incomingFavoritesMeta.added)
            for ((rawSid, pair, at) in incomingFavorites) {
                val nsid = normalizePortableSid(rawSid)
                incFavMap[nsid] = Triple(pair.first, pair.second, at)
                if (at > (incAdded[nsid] ?: 0L)) incAdded[nsid] = at
            }
            val (mergedFavs, mergedFMeta) = mergeFavoritesState(
                localItems = favorites.toMap(),
                localMeta = favoritesMeta(),
                incomingItems = incFavMap,
                incomingMeta = incomingFavoritesMeta.copy(added = incAdded),
            )
            favorites.clear()
            favorites.putAll(mergedFavs)
            favAdded.clear(); favAdded.putAll(mergedFMeta.added)
            favDeleted.clear(); favDeleted.putAll(mergedFMeta.deleted)
            favClearedAt = mergedFMeta.clearedAt
            for ((sid, v) in mergedFavs) updatePeek(sid, v.first, v.second)
        }

        if (incomingSearch.isNotEmpty() || incomingSearchMeta.clearedAt > 0L || incomingSearchMeta.deleted.isNotEmpty()) {
            val (mergedItems, mergedMeta) = mergeSearchHistoryState(
                localItems = searchHistory.toList(),
                localMeta = searchHistoryMeta(),
                incomingItems = incomingSearch,
                incomingMeta = incomingSearchMeta,
            )
            searchHistory.clear()
            searchHistory.addAll(mergedItems)
            searchAdded.clear(); searchAdded.putAll(mergedMeta.added)
            searchDeleted.clear(); searchDeleted.putAll(mergedMeta.deleted)
            searchClearedAt = mergedMeta.clearedAt
            saveSearch()
        }
        flush()
    }

    // ── per-series playback choices ─────────────────────────────────────────────────────────────────────

    /** 线路 chosen by hand for this title (`HGPlayLine.id`). */
    fun preferredLine(sid: String): String? = lineChoice[sid]
    fun setPreferredLine(sid: String, lineId: String?) = choose("lineChoice", lineChoice, sid, lineId)
    /** 画质 label chosen by hand for this title. */
    fun preferredQuality(sid: String): String? = qualityChoice[sid]
    fun setPreferredQuality(sid: String, quality: String?) = choose("qualityChoice", qualityChoice, sid, quality)

    private fun choose(key: String, map: LinkedHashMap<String, String>, sid: String, value: String?) {
        map.remove(sid)
        if (!value.isNullOrEmpty()) map[sid] = value
        sp.edit().putString(key, JSONObject(map as Map<*, *>).toString()).apply()
    }
    private fun readMap(key: String, into: MutableMap<String, String>) {
        val o = JSONObject(sp.getString(key, "{}") ?: "{}")
        o.keys().forEach { into[it] = o.optString(it) }
    }

    private fun readProgress(value: JSONObject): WatchProgress? {
        val sid = normalizePortableSid(value.optString("sid"))
        if (sid.isBlank() || value.isNull("sid")) return null
        return WatchProgress(sid, value.optString("title"), value.optString("cover"), value.optInt("idx"),
            value.optInt("ep", 1), value.optDouble("sec", 0.0), value.optDouble("dur", 0.0), value.optLong("at"),
            value.optString("epTitle"), value.optString("epGroup"))
    }

    private fun saveHistory() = writer.history(history.toList(), watchHistoryMeta())

    private fun saveFavorites() = writer.favorites(favorites.toMap(), favoritesMeta())

    companion object {
        const val SYNTHETIC_CLOUD_TS_MAX = 999L
        private const val MAX_SEARCH_TOMBSTONES = 100
        private const val MAX_HISTORY_TOMBSTONES = 500

        /**
         * Normalizes cloud history/favorite timestamps while preserving cloud newest-first order when
         * the upstream endpoint omits timestamps (`<= 0`), without overriding real local watch timestamps
         * or resurrecting local deletion tombstones.
         */
        fun cloudHistoryTimestampMs(rawUpdatedAt: Long, index: Int, total: Int): Long = when {
            rawUpdatedAt > 1_000_000_000_000L -> rawUpdatedAt
            rawUpdatedAt > 1_000_000_000L -> rawUpdatedAt * 1000L
            rawUpdatedAt > 0L -> rawUpdatedAt
            else -> maxOf(1L, (minOf(maxOf(total, 1), SYNTHETIC_CLOUD_TS_MAX.toInt()) - index).toLong())
        }

        /** Normalizes legacy iOS `hg:` and slash-separated `tg:` SIDs into canonical Android/cross-platform form. */
        fun normalizePortableSid(sid: String): String {
            if (sid.startsWith("hg:")) {
                return "huangguo:" + sid.removePrefix("hg:").replace('/', '~')
            }
            if (sid.startsWith("tg:")) {
                val rest = sid.removePrefix("tg:")
                val parts = rest.split('/')
                if (parts.size == 3 && parts[1].toIntOrNull() != null && parts[2].toIntOrNull() != null) {
                    return "tg:${parts[0]}:${parts[1]}:${parts[2]}"
                }
            }
            return sid
        }

        /** Tombstone-aware LWW merge for watch/playback history. */
        fun mergeWatchHistoryState(
            localItems: List<WatchProgress>,
            localMeta: WatchHistoryMeta,
            incomingItems: List<WatchProgress>,
            incomingMeta: WatchHistoryMeta,
            preferIncomingSyntheticOrder: Boolean = false,
        ): Pair<List<WatchProgress>, WatchHistoryMeta> {
            val clearedAt = maxOf(localMeta.clearedAt, incomingMeta.clearedAt)
            val localDeleted = localMeta.normalizedDeletions()
            val incomingDeleted = incomingMeta.normalizedDeletions()
            val deleted = LinkedHashMap<String, Long>()
            for (side in listOf(localDeleted, incomingDeleted)) {
                for ((sid, time) in side) if (time > (deleted[sid] ?: clearedAt)) deleted[sid] = time
            }

            fun isPlaceholderTitle(title: String, sid: String): Boolean {
                val t = title.trim()
                if (t.isEmpty()) return true
                if (t == sid) return true
                val rawId = com.iduanju.jiebudiao.core.plugin.PluginVideo.parseSid(sid)?.second
                return rawId != null && t == rawId
            }

            fun mergeMetadata(winner: WatchProgress, fallback: WatchProgress): WatchProgress {
                val keepTitle = if (isPlaceholderTitle(winner.title, winner.seriesId) && !isPlaceholderTitle(fallback.title, fallback.seriesId)) fallback.title else winner.title
                val keepCover = if (winner.cover.isBlank() && fallback.cover.isNotBlank()) fallback.cover else winner.cover
                return if (keepTitle == winner.title && keepCover == winner.cover) winner else winner.copy(title = keepTitle, cover = keepCover)
            }

            val bySid = LinkedHashMap<String, WatchProgress>()
            for (p in localItems) {
                val nk = normalizePortableSid(p.seriesId)
                if ((localDeleted[nk] ?: localMeta.clearedAt) < (deleted[nk] ?: clearedAt)) continue
                val norm = if (nk == p.seriesId) p else p.copy(seriesId = nk)
                val prev = bySid[nk]
                bySid[nk] = when {
                    prev == null -> norm
                    norm.updatedAt > prev.updatedAt -> mergeMetadata(norm, prev)
                    else -> mergeMetadata(prev, norm)
                }
            }

            for (p in incomingItems) {
                val nk = normalizePortableSid(p.seriesId)
                val norm = if (nk == p.seriesId) p else p.copy(seriesId = nk)
                val prev = bySid[nk]
                if ((incomingDeleted[nk] ?: incomingMeta.clearedAt) < (deleted[nk] ?: clearedAt)) continue
                val incomingWins = when {
                    prev == null -> true
                    preferIncomingSyntheticOrder &&
                        prev.updatedAt in 1L..SYNTHETIC_CLOUD_TS_MAX &&
                        norm.updatedAt in 1L..SYNTHETIC_CLOUD_TS_MAX -> true
                    else -> norm.updatedAt >= prev.updatedAt
                }
                bySid[nk] = when {
                    prev == null -> norm
                    incomingWins -> mergeMetadata(norm, prev)
                    else -> mergeMetadata(prev, norm)
                }
            }

            val alive = bySid.values.filter { it.updatedAt > maxOf(deleted[it.seriesId] ?: 0L, clearedAt) }
            val sorted = alive.sortedByDescending { it.updatedAt }
            return sorted to WatchHistoryMeta(deleted = deleted, clearedAt = clearedAt)
        }

        /** Tombstone-aware LWW merge for favorites. */
        fun mergeFavoritesState(
            localItems: Map<String, Triple<String, String, Long>>,
            localMeta: FavoritesMeta,
            incomingItems: Map<String, Triple<String, String, Long>>,
            incomingMeta: FavoritesMeta,
        ): Pair<Map<String, Triple<String, String, Long>>, FavoritesMeta> {
            val clearedAt = maxOf(localMeta.clearedAt, incomingMeta.clearedAt)
            val added = LinkedHashMap<String, Long>()
            for ((k, v) in localMeta.added) {
                val nk = normalizePortableSid(k)
                if (v > (added[nk] ?: 0L)) added[nk] = v
            }
            for ((k, v) in incomingMeta.added) {
                val nk = normalizePortableSid(k)
                if (v > (added[nk] ?: 0L)) added[nk] = v
            }
            val deleted = LinkedHashMap<String, Long>()
            for ((k, v) in localMeta.deleted) {
                val nk = normalizePortableSid(k)
                if (v > (deleted[nk] ?: 0L)) deleted[nk] = v
            }
            for ((k, v) in incomingMeta.deleted) {
                val nk = normalizePortableSid(k)
                if (v > (deleted[nk] ?: 0L)) deleted[nk] = v
            }

            val combined = LinkedHashMap<String, Triple<String, String, Long>>()
            for ((rawK, v) in localItems) {
                val nk = normalizePortableSid(rawK)
                combined[nk] = v
                if (v.third > (added[nk] ?: 0L)) added[nk] = v.third
            }
            for ((rawK, v) in incomingItems) {
                val nk = normalizePortableSid(rawK)
                val prev = combined[nk]
                if (prev == null || v.third >= prev.third) combined[nk] = v
                if (v.third > (added[nk] ?: 0L)) added[nk] = v.third
            }

            val out = LinkedHashMap<String, Triple<String, String, Long>>()
            for ((sid, item) in combined) {
                val addTs = maxOf(added[sid] ?: 0L, item.third)
                val delTs = deleted[sid] ?: 0L
                val isAlive = if (delTs > 0L) addTs > delTs && addTs > clearedAt
                else if (clearedAt > 0L) addTs > clearedAt
                else true
                if (isAlive) {
                    out[sid] = item.copy(third = addTs)
                    if (delTs > 0L && addTs > delTs) deleted.remove(sid)
                }
            }
            val aliveKeys = out.keys
            val trimmedAdded = added.filterKeys { it in aliveKeys }
            val trimmedDeleted = if (deleted.size > MAX_HISTORY_TOMBSTONES) {
                deleted.entries.sortedByDescending { it.value }.take(MAX_HISTORY_TOMBSTONES).associate { it.key to it.value }
            } else deleted
            return out to FavoritesMeta(added = trimmedAdded, deleted = trimmedDeleted, clearedAt = clearedAt)
        }

        /**
         * Tombstone-aware LWW merge for search history:
         * - Deleting or clearing locally suppresses older remote items on WebDAV sync.
         * - Re-searching a term later (higher added timestamp) restores it cleanly.
         * - Restoring a legacy backup (no metadata) into a fresh install works seamlessly.
         */
        fun mergeSearchHistoryState(
            localItems: List<String>,
            localMeta: SearchHistoryMeta,
            incomingItems: List<String>,
            incomingMeta: SearchHistoryMeta,
        ): Pair<List<String>, SearchHistoryMeta> {
            val clearedAt = maxOf(localMeta.clearedAt, incomingMeta.clearedAt)
            val deleted = LinkedHashMap<String, Long>()
            for ((k, v) in localMeta.deleted) deleted[k] = v
            for ((k, v) in incomingMeta.deleted) {
                val prev = deleted[k] ?: 0L
                if (v > prev) deleted[k] = v
            }
            val added = LinkedHashMap<String, Long>()
            for ((k, v) in localMeta.added) added[k] = v
            for ((k, v) in incomingMeta.added) {
                val prev = added[k] ?: 0L
                if (v > prev) added[k] = v
            }

            val candidates = LinkedHashSet<String>()
            for (raw in localItems) raw.trim().takeIf { it.isNotEmpty() }?.let { candidates += it }
            for (raw in incomingItems) raw.trim().takeIf { it.isNotEmpty() }?.let { candidates += it }

            val alive = candidates.filter { term ->
                val addedTs = added[term] ?: 0L
                val deletedTs = deleted[term] ?: 0L
                if (deletedTs > 0L) {
                    addedTs > deletedTs && addedTs > clearedAt
                } else if (clearedAt > 0L) {
                    addedTs > clearedAt
                } else {
                    true
                }
            }.sortedByDescending { added[it] ?: 0L }

            val aliveSet = alive.toHashSet()
            val trimmedAdded = added.filterKeys { it in aliveSet }
            val trimmedDeleted = if (deleted.size > MAX_SEARCH_TOMBSTONES) {
                deleted.entries.sortedByDescending { it.value }.take(MAX_SEARCH_TOMBSTONES).associate { it.key to it.value }
            } else deleted

            return alive to SearchHistoryMeta(added = trimmedAdded, deleted = trimmedDeleted, clearedAt = clearedAt)
        }
    }
}
