package com.iduanju.jiebudiao.data

import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal class LibraryWriter(
    private val library: SharedPreferences,
    private val checkpoint: SharedPreferences,
    private val onWriteFailure: () -> Unit,
) {
    private data class History(val items: List<WatchProgress>, val meta: WatchHistoryMeta)
    private data class Favorites(val items: Map<String, Triple<String, String, Long>>, val meta: FavoritesMeta)

    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var timer: Job? = null
    private var pendingHistory: History? = null
    private var pendingFavorites: Favorites? = null
    private var latest: WatchProgress? = null
    private var failures = 0

    fun progress(items: List<WatchProgress>) = enqueue {
        val full = pendingHistory
        if (full == null) latest = items.first() else pendingHistory = full.copy(items = items)
    }

    fun history(items: List<WatchProgress>, meta: WatchHistoryMeta) = enqueue {
        pendingHistory = History(items, meta)
        latest = null
    }

    fun favorites(items: Map<String, Triple<String, String, Long>>, meta: FavoritesMeta) = enqueue {
        pendingFavorites = Favorites(items, meta)
    }

    private fun enqueue(update: () -> Unit) {
        io.launch {
            update()
            timer?.cancel()
            timer = io.launch {
                delay(120)
                save()
            }
        }
    }

    fun savePending() {
        io.launch {
            if (pendingHistory == null && pendingFavorites == null && latest == null) return@launch
            timer?.cancel()
            save()
        }
    }

    suspend fun flush(
        items: List<WatchProgress>, historyMeta: WatchHistoryMeta,
        favorites: Map<String, Triple<String, String, Long>>, favoritesMeta: FavoritesMeta,
    ): Boolean = io.async {
        timer?.cancel()
        latest = null
        pendingHistory = History(items, historyMeta)
        pendingFavorites = Favorites(favorites, favoritesMeta)
        save()
    }.await()

    private inline fun attempt(commit: () -> Boolean): Boolean = try {
        commit()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private fun save(): Boolean {
        val librarySaved = attempt { commitLibrary() }
        val progressSaved = latest?.let { progress ->
            attempt { checkpoint.edit().putString("latest", progress.toJson().toString()).commit() }
        } ?: true
        if (progressSaved) latest = null
        val saved = librarySaved && progressSaved
        if (saved) failures = 0 else if (++failures == 2) onWriteFailure()
        return saved
    }

    private fun commitLibrary(): Boolean {
        if (pendingHistory == null && pendingFavorites == null) return true
        val editor = library.edit()
        pendingHistory?.let { history ->
            val rows = JSONArray()
            history.items.forEach { rows.put(it.toJson()) }
            editor.putString("history", rows.toString()).putString("historyMeta", history.meta.toJSON().toString())
        }
        pendingFavorites?.let { favorites ->
            val rows = JSONObject()
            favorites.items.forEach { (key, item) ->
                rows.put(key, JSONObject().put("title", item.first).put("cover", item.second).put("at", item.third))
            }
            editor.putString("fav", rows.toString()).putString("favMeta", favorites.meta.toJSON().toString())
        }
        if (!editor.commit()) return false
        pendingFavorites = null
        if (pendingHistory != null && !checkpoint.edit().remove("latest").commit()) return false
        pendingHistory = null
        return true
    }

    private fun WatchProgress.toJson() = JSONObject().put("sid", seriesId).put("title", title).put("cover", cover)
        .put("idx", episodeIndex).put("ep", episodeNumber).put("sec", seconds).put("dur", duration).put("at", updatedAt)
        .put("epTitle", episodeTitle).put("epGroup", episodeGroup)
}
