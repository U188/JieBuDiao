package com.iduanju.jiebudiao.audiobook

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.core.plugin.AudiobookProgress
import org.json.JSONObject

/** Small local history; transient/signed media URLs never enter persistence. */
class AudiobookStore internal constructor(private val prefs: SharedPreferences, private val clock: () -> Long = System::currentTimeMillis) {
    constructor(ctx: Context) : this(ctx.getSharedPreferences(AudiobookLibraryState.PREFS, Context.MODE_PRIVATE))
    private var library by mutableStateOf(load())
    val recents: List<AudiobookProgress> get() = library.history
    val favorites: List<Audiobook> by derivedStateOf(structuralEqualityPolicy()) { library.favorites.map { it.book } }
    internal val listenedCounts: Map<String, Int> by derivedStateOf(structuralEqualityPolicy()) {
        buildMap {
            library.listened.forEach { (key, chapters) -> if (chapters.isNotEmpty()) put(key, chapters.size) }
        }
    }
    var speed by mutableStateOf(prefs.getFloat("speed", 1f).coerceIn(.5f, 3f))
        private set

    private fun load() = AudiobookLibraryState.fromPrefs(AudiobookLibraryState.KEYS.associateWith { prefs.getString(it, null) })
    private fun nextTime() = maxOf(clock(), library.latestTimestamp() + 1)
    private fun update(next: AudiobookLibraryState) {
        val previous = library
        if (next == previous) return
        library = next
        prefs.edit().apply { next.toPrefs(previous).forEach { (key, value) -> putString(key, value) } }.apply()
    }

    fun progress(book: Audiobook): AudiobookProgress? = recents.firstOrNull { it.book.key == book.key }

    fun reload() {
        library = load()
        speed = prefs.getFloat("speed", 1f).coerceIn(.5f, 3f)
    }

    /** Called on Main alongside playback saves, so restore cannot race a five-second progress tick. */
    internal fun mergeBackup(values: Map<String, String?>) = update(library.merge(AudiobookLibraryState.fromPrefs(values)))

    fun exportPortable(): JSONObject = JSONObject().apply { library.toPrefs().forEach { (key, value) -> put(key, value) } }

    fun mergePortable(value: JSONObject) {
        val values = AudiobookLibraryState.KEYS.associateWith { key -> if (value.isNull(key)) null else value.optString(key) }
        mergeBackup(values)
    }

    fun beginListening(): Long = nextTime()

    fun save(progress: AudiobookProgress, sessionStartedAt: Long) =
        update(library.save(progress.copy(updatedAtMs = nextTime()), sessionStartedAt))

    fun removeHistory(book: Audiobook) = removeHistory(setOf(book.key))
    fun removeHistory(keys: Set<String>) = update(library.deleteHistory(keys, nextTime()))
    fun clearHistory() = update(library.clearHistory(nextTime()))
    fun isFavorite(book: Audiobook) = library.favorites.any { it.book.key == book.key }
    fun toggleFavorite(book: Audiobook) = update(library.setFavorite(book, !isFavorite(book), nextTime()))
    fun removeFavorites(keys: Set<String>) = update(library.removeFavorites(keys, nextTime()))
    fun listenedChapters(book: Audiobook): Set<String> = library.listened[book.key].orEmpty().keys
    fun markListened(book: Audiobook, chapterId: String) = update(library.markListened(book, chapterId, nextTime()))

    fun updateSpeed(value: Float) {
        speed = value.coerceIn(.5f, 3f)
        prefs.edit().putFloat("speed", speed).apply()
    }
}
