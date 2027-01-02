package com.iduanju.jiebudiao.novel

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.rounded.*
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.core.novel.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap


/**
 * Parsed 书源 of the last stored JSON. A collection can be megabytes and the home pager recreates the novel page on every
 * visit, so it is parsed once, and written back off the main thread in order.
 */
internal object SourceMemo {
    fun enabled(source: NovelSource): Boolean {
        val app = com.iduanju.jiebudiao.IdjApp.instance
        val prefs = app.getSharedPreferences("novel", 0)
        val pluginId = source.pluginId
        if (pluginId != null) return source.id !in prefs.getStringSet("disabledNovelPlugins", emptySet()).orEmpty() &&
            app.plugins.novelPlugins(app.cms.adultUnlocked).any { it.id == pluginId }
        return parse(prefs.getString("sources", "[]").orEmpty()).any { it.id == source.id && it.enabled }
    }

    fun requireEnabled(source: NovelSource) {
        if (!enabled(source)) throw java.io.IOException("书源已停用，可阅读已缓存章节，或重新启用、切换书源")
    }

    private val saver = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private var raw: String? = null
    private var list: List<NovelSource> = emptyList()
    private var pending: List<NovelSource>? = null

    @Synchronized fun peek(text: String): List<NovelSource>? = pending ?: if (text == raw) list else null
    @Synchronized private fun put(text: String, sources: List<NovelSource>) { raw = text; list = sources }
    @Synchronized private fun pend(sources: List<NovelSource>) { pending = sources }
    @Synchronized private fun settle(sources: List<NovelSource>) { if (pending === sources) pending = null }

    fun parse(text: String): List<NovelSource> =
        peek(text) ?: runCatching { NovelSources.import(text) }.getOrDefault(emptyList()).also { put(text, it) }

    fun save(prefs: android.content.SharedPreferences, sources: List<NovelSource>): Job {
        pend(sources)
        return saver.launch {
            try {
                val text = JSONArray(sources.map { it.json }).toString()
                put(text, sources)
                prefs.edit().putString("sources", text).apply()
            } finally { settle(sources) }
        }
    }
    @Synchronized fun invalidate() { raw = null; list = emptyList(); pending = null }
}

/** [NovelCache.books] parses every saved 目录 (thousands of rows per book): reuse the result until a book.json changes. */
internal object ShelfMemo {
    private var stamp: String? = null
    private var list = java.lang.ref.SoftReference<List<NovelCache.Saved>>(null)

    @Synchronized fun invalidate() { stamp = null; list = java.lang.ref.SoftReference(null) }

    @Synchronized fun books(cache: NovelCache, root: File): List<NovelCache.Saved> {
        val now = root.listFiles().orEmpty().mapNotNull { dir ->
            File(dir, "book.json").let { f -> if (f.isFile) "${dir.name}:${f.lastModified()}:${f.length()}" else null }
        }.sorted().joinToString("|")
        list.get()?.let { if (now == stamp) return it }
        return cache.books().also { list = java.lang.ref.SoftReference(it); stamp = now }
    }

    /** Small shelves load with the first frame; a big one would freeze it. */
    fun heavy(root: File): Boolean = root.listFiles().orEmpty().sumOf { File(it, "book.json").length() } > 1_500_000L
}

/** Notifies live NovelScreen instances to reload sources, shelf & reading progress after WebDAV/.idjbackup restore. */
object NovelSyncBus {
    var revision by mutableIntStateOf(0)
        private set

    fun notifySynced() {
        SourceMemo.invalidate()
        ShelfMemo.invalidate()
        revision++
    }
}

/** Per-book novel reading progress & LWW deletion tombstones persisted in `SharedPreferences("novel")`. */
object NovelProgressStore {
    const val KEY_BOOK_PROGRESS = "bookProgress"
    const val KEY_SHELF_META = "shelfMeta"

    private val timeLock = Any()

    internal fun mergeReadingTimes(prefs: android.content.SharedPreferences, times: Map<String, Long>) {
        if (times.isEmpty()) return
        synchronized(timeLock) {
            val editor = prefs.edit()
            for ((key, elapsed) in times) {
                if (elapsed > prefs.getLong(key, 0L)) editor.putLong(key, elapsed)
            }
            editor.apply()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val recent = ConcurrentHashMap<String, Position>()
    private var writing: Job? = null
    private var timer: Job? = null
    private var pending: Position? = null
    private data class ReaderSnapshot(val raw: String?, val key: String, val record: Record?)
    @Volatile private var readerSnapshot: ReaderSnapshot? = null

    private data class Position(
        val prefs: android.content.SharedPreferences,
        val key: String,
        val canonicalKey: String,
        val record: Record,
        val last: JSONObject?,
        val titleKey: String?,
    )

    data class Record(
        val chapter: Int,
        val offset: Int,
        val updatedAt: Long,
        val chapterTitle: String = "",
    )

    fun readAll(prefs: android.content.SharedPreferences): MutableMap<String, Record> {
        val positions = recent.values.toList()
        val records = readStored(prefs)
        for (position in positions) {
            if (position.prefs === prefs && position.record.updatedAt >= (records[position.key]?.updatedAt ?: 0L)) {
                records[position.key] = position.record
            }
        }
        return records
    }

    private fun JSONObject.toRecord() = Record(
        chapter = optInt("chapter", 0), offset = optInt("offset", 0),
        updatedAt = optLong("updatedAt", 0L), chapterTitle = optString("chapterTitle"),
    )

    private fun storedRecord(prefs: android.content.SharedPreferences, key: String): Record? {
        val raw = prefs.getString(KEY_BOOK_PROGRESS, null)
        readerSnapshot?.let { if (it.key == key && it.raw === raw) return it.record }
        val record = raw?.let { runCatching { JSONObject(it).optJSONObject(key)?.toRecord() }.getOrNull() }
        readerSnapshot = ReaderSnapshot(raw, key, record)
        return record
    }

    fun readRecord(prefs: android.content.SharedPreferences, key: String): Record? {
        val queued = recent[key]?.takeIf { it.prefs === prefs }?.record
        val stored = storedRecord(prefs, key)
        return queued?.takeIf { it.updatedAt >= (stored?.updatedAt ?: 0L) } ?: stored
    }

    fun offset(prefs: android.content.SharedPreferences, key: String, chapter: Int): Int =
        readRecord(prefs, key)?.takeIf { it.chapter == chapter }?.offset ?: prefs.getInt("reader.offset.$key.$chapter", 0)

    internal fun readStored(prefs: android.content.SharedPreferences): MutableMap<String, Record> {
        val out = LinkedHashMap<String, Record>()
        runCatching {
            val obj = JSONObject(prefs.getString(KEY_BOOK_PROGRESS, "{}") ?: "{}")
            obj.keys().forEach { k ->
                val v = obj.optJSONObject(k) ?: return@forEach
                out[k] = v.toRecord()
            }
        }
        return out
    }

    private fun encode(map: Map<String, Record>): String {
        val obj = JSONObject()
        map.forEach { (k, r) ->
            obj.put(
                k,
                JSONObject()
                    .put("chapter", r.chapter)
                    .put("offset", r.offset)
                    .put("updatedAt", r.updatedAt)
                    .put("chapterTitle", r.chapterTitle),
            )
        }
        return obj.toString()
    }

    @Synchronized
    fun mergeRecords(prefs: android.content.SharedPreferences, changes: Map<String, Record>) {
        val all = readStored(prefs)
        val deleted = readDeletedBooks(prefs)
        changes.forEach { (key, record) ->
            if (record.updatedAt > (all[key]?.updatedAt ?: -1L) && record.updatedAt > (deleted["web|$key"] ?: -1L)) all[key] = record
        }
        prefs.edit().putString(KEY_BOOK_PROGRESS, encode(all)).apply()
    }

    fun readDeletedBooks(prefs: android.content.SharedPreferences): MutableMap<String, Long> {
        val out = LinkedHashMap<String, Long>()
        runCatching {
            val root = JSONObject(prefs.getString(KEY_SHELF_META, "{}") ?: "{}")
            val del = root.optJSONObject("deletedBooks") ?: return@runCatching
            del.keys().forEach { k -> out[k] = del.optLong(k, 0L) }
        }
        return out
    }

    private fun encodeDeleted(map: Map<String, Long>): String {
        val trimmed = if (map.size > 400) map.entries.sortedByDescending { it.value }.take(400) else map.entries.toList()
        val del = JSONObject()
        trimmed.forEach { (k, v) -> del.put(k, v) }
        return JSONObject().put("deletedBooks", del).toString()
    }

    fun writeDeletedBooks(prefs: android.content.SharedPreferences, map: Map<String, Long>) {
        prefs.edit().putString(KEY_SHELF_META, encodeDeleted(map)).commit()
    }

    @Synchronized
    fun clearDeletedBook(prefs: android.content.SharedPreferences, canonicalKey: String) {
        val del = readDeletedBooks(prefs)
        if (del.remove(canonicalKey) != null) writeDeletedBooks(prefs, del)
    }

    fun record(
        prefs: android.content.SharedPreferences,
        progressKey: String,
        canonicalKey: String,
        chapter: Int,
        offset: Int,
        chapterTitle: String,
        last: JSONObject? = null,
        titleKey: String? = null,
    ) {
        val now = System.currentTimeMillis()
        val at = if (last == null) now else {
            val queued = recent[progressKey]?.record?.updatedAt ?: 0L
            val stored = storedRecord(prefs, progressKey)?.updatedAt ?: 0L
            maxOf(now, stored + 1L, queued + 1L)
        }
        val record = Record(chapter.coerceAtLeast(0), offset.coerceAtLeast(0), at, chapterTitle)
        val position = Position(prefs, progressKey, canonicalKey, record, last, titleKey)
        if (last == null) return persist(position)
        val previous = pending
        if (previous != null && (previous.key != progressKey || previous.record.chapter != chapter)) flush()
        pending = position
        recent[progressKey] = position
        if (timer == null) timer = scope.launch {
            delay(600)
            timer = null
            flush()
        }
    }

    fun flush() {
        val position = pending ?: return
        pending = null
        timer?.cancel()
        timer = null
        writing = scope.launch(writer) {
            try {
                persist(position)
            } finally {
                recent.remove(position.key, position)
            }
        }
    }

    suspend fun flushForBackup() {
        flush()
        writing?.join()
    }

    private fun persist(position: Position) {
        if (!storePosition(position)) return
        val progressKey = position.key
        val split = progressKey.indexOf('|')
        if (split > 0) {
            runCatching {
                com.iduanju.jiebudiao.core.novel.NovelSources.onProgress?.invoke(
                    progressKey.substring(0, split), progressKey.substring(split + 1), position.record.chapter, position.record.chapterTitle,
                )
            }
        }
    }

    @Synchronized
    private fun storePosition(position: Position): Boolean {
        val (prefs, progressKey, canonicalKey, record, last, titleKey) = position
        if (canonicalKey in readDeletedBooks(prefs)) return false
        val all = readStored(prefs)
        if (record.updatedAt < (all[progressKey]?.updatedAt ?: 0L)) return false
        val next = record
        all[progressKey] = next
        if (titleKey != null && next.updatedAt >= (all[titleKey]?.updatedAt ?: 0L)) all[titleKey] = next
        val raw = encode(all)
        val editor = prefs.edit().putString(KEY_BOOK_PROGRESS, raw)
        if (last != null) {
            editor.putInt("reader.offset.$progressKey.${next.chapter}", next.offset)
            if (all.values.none { it.updatedAt > next.updatedAt }) editor.putString("last", last.toString())
        }
        editor.apply()
        readerSnapshot = ReaderSnapshot(raw, progressKey, next)
        return true
    }

    internal fun writeMerged(editor: android.content.SharedPreferences.Editor, records: Map<String, Record>, deleted: Map<String, Long>) {
        editor.putString(KEY_BOOK_PROGRESS, encode(records)).putString(KEY_SHELF_META, encodeDeleted(deleted)).apply()
    }

    @Synchronized
    fun markDeleted(
        prefs: android.content.SharedPreferences,
        progressKey: String,
        canonicalKey: String,
        addedAtMs: Long = 0L,
        bookKey: String? = null,
        sameTitleLeft: Boolean = false,
    ) {
        val all = readStored(prefs)
        val bookRecord = bookKey?.let { all.remove(it) }
        if (sameTitleLeft) {
            if (all[progressKey] == bookRecord) all.remove(progressKey)
            prefs.edit().putString(KEY_BOOK_PROGRESS, encode(all)).apply()
            return
        }
        val removed = all.remove(progressKey)
        val del = readDeletedBooks(prefs)
        val ts = maxOf(System.currentTimeMillis(), addedAtMs + 1L, (removed?.updatedAt ?: 0L) + 1L, (del[canonicalKey] ?: 0L) + 1L)
        del[canonicalKey] = ts
        writeMerged(prefs.edit(), all, del)
    }
}
