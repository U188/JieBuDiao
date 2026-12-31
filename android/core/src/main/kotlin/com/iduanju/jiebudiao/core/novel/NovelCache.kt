package com.iduanju.jiebudiao.core.novel

import com.iduanju.jiebudiao.core.util.replaceAtomically
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Source + book + chapter URL keys survive TOC reordering without mixing books or sources. */
class NovelCache(private val root: File) {
    data class Saved(
        val source: String,
        val book: NovelHit,
        val chapters: List<NovelChapter>,
        val details: NovelBookDetails? = null,
        val addedAt: Long = 0,
        /** 插件书架元数据（云端 `accountBookshelf` 的 groupName / pinned / sortOrder）。 */
        val groupName: String? = null,
        val pinned: Boolean = false,
        val sortOrder: Int? = null,
    )
    // Fixed stripes bound memory while sharing foreground/download/speculative fetches.
    private val chapterLocks = Array(64) { java.util.concurrent.locks.ReentrantLock() }
    private val revisions = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, Long>()
    fun revision(source: String, book: String) = revisions[source to book] ?: 0L

    fun load(source: String, book: String, url: String, checkActive: () -> Unit = {},
             expectedRevision: Long = revision(source, book), fetch: () -> String): String {
        fun checkCurrent() {
            checkActive()
            if (expectedRevision != revision(source, book)) throw java.util.concurrent.CancellationException("书籍已删除")
        }
        val lock = chapterLocks[((source + "\n" + book + "\n" + url).hashCode() and Int.MAX_VALUE) % chapterLocks.size]
        checkCurrent()
        lock.lock()
        try {
            checkCurrent()
            return read(source, book, url) ?: fetch().also { text ->
                synchronized(this) {
                    checkCurrent()
                    save(source, book, url, text)
                }
            }
        } finally { lock.unlock() }
    }
    private fun hash(value: String): String {
        val bytes=MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        val digits="0123456789abcdef"
        return String(CharArray(bytes.size*2){i->val b=bytes[i/2].toInt() and 255;digits[if(i%2==0)b ushr 4 else b and 15]})
    }
    private fun dir(source: String, book: String) = File(root, hash(source + "\n" + book))
    private fun chapter(source: String, book: String, url: String) = File(dir(source,book), hash(url) + ".txt")
    fun read(source: String, book: String, url: String): String? = chapter(source,book,url).takeIf { it.isFile && it.length() > 0 }?.readText()
    fun count(source: String, book: String, toc: List<NovelChapter>): Int = cachedIndices(source, book, toc).size
    fun cachedIndices(source: String, book: String, toc: List<NovelChapter>): Set<Int> {
        // One directory scan, not 1694 repeated book hashes and filesystem stats per page turn.
        val files=dir(source,book).listFiles().orEmpty().filter{it.isFile && it.name.endsWith(".txt") && it.length()>0}.map{it.name}.toHashSet()
        if (files.isEmpty()) return emptySet()
        return toc.indices.filterTo(HashSet()) { hash(toc[it].url) + ".txt" in files }
    }
    private fun atomic(file: File, text: String) {
        file.replaceAtomically { it.writeText(text) }
    }
    @Synchronized fun save(source: String, book: String, url: String, text: String) {
        require(text.isNotBlank()) { "正文为空，未写入缓存" }
        atomic(chapter(source,book,url),text)
    }
    @Synchronized fun saveBook(source: String, book: NovelHit, chapters: List<NovelChapter>, details: NovelBookDetails? = null, addedAtMs: Long? = null) {
        val json = JSONObject().put("source",source).put("name",book.name).put("author",book.author).put("url",book.url).put("cover",book.cover)
            .put("chapters",JSONArray(chapters.map { chapter -> JSONObject().put("title",chapter.title).put("url",chapter.url).apply {
                if (chapter.isVip) put("isVip", true)
                if (chapter.isPay) put("isPay", true)
                if (chapter.isVolume) put("isVolume", true)
            } }))
        val file=File(dir(source,book.url),"book.json")
        val previous=runCatching{JSONObject(file.readText())}.getOrNull()
        val prevAdded = previous?.optLong("addedAt", 0L)?.takeIf { it > 0L }
        json.put("addedAt", maxOf(prevAdded ?: 0L, addedAtMs ?: 0L).takeIf { it > 0L } ?: System.currentTimeMillis())
        val info=details?.let{JSONObject().put("name",it.name).put("author",it.author).put("intro",it.intro).put("cover",it.cover).put("kind",it.kind).put("latest",it.latest)}
            ?: previous?.optJSONObject("info")
        if(info!=null)json.put("info",info)
        if (previous != null) {
            previous.optString("group").takeIf { it.isNotBlank() }?.let { json.put("group", it) }
            if (previous.has("pinned")) json.put("pinned", previous.optBoolean("pinned", false))
            if (previous.has("sortOrder")) json.put("sortOrder", previous.optInt("sortOrder"))
        }
        atomic(file,json.toString())
    }

    /** Returns `(dirName, bookJsonFile)` for every saved shelf book (for AppBackup export). */
    fun listBookJsonFiles(): List<Pair<String, File>> = root.listFiles().orEmpty()
        .filter { it.isDirectory }
        .mapNotNull { d -> File(d, "book.json").takeIf { it.isFile && it.length() > 0L }?.let { d.name to it } }

    /** Smart-merges an incoming `book.json` payload without clobbering richer local chapters/metadata. */
    @Synchronized fun mergeBookJson(rawJson: String): Boolean {
        val inc = runCatching { JSONObject(rawJson) }.getOrNull() ?: return false
        val src = inc.optString("source").trim()
        val url = inc.optString("url").trim()
        val name = inc.optString("name").trim()
        if (src.isEmpty() || url.isEmpty() || name.isEmpty()) return false
        val file = File(dir(src, url), "book.json")
        val cur = runCatching { JSONObject(file.readText()) }.getOrNull()
        if (cur == null) {
            atomic(file, inc.toString())
            return true
        }
        val curCh = cur.optJSONArray("chapters") ?: JSONArray()
        val incCh = inc.optJSONArray("chapters") ?: JSONArray()
        val winner = if (incCh.length() > curCh.length()) JSONObject(inc.toString()) else JSONObject(cur.toString())
        val mergedAdded = maxOf(cur.optLong("addedAt", 0L), inc.optLong("addedAt", 0L))
        if (mergedAdded > 0L) winner.put("addedAt", mergedAdded)
        if (winner.optString("cover").isBlank() && inc.optString("cover").isNotBlank()) winner.put("cover", inc.optString("cover"))
        if (winner.optString("author").isBlank() && inc.optString("author").isNotBlank()) winner.put("author", inc.optString("author"))
        if (winner.optJSONObject("info") == null) inc.optJSONObject("info")?.let { winner.put("info", it) }
        atomic(file, winner.toString())
        return true
    }
    data class SearchHit(val chapter:Int,val offset:Int,val snippet:String)
    /** Search real cached text only; opening a TOC must never download the entire book. */
    fun search(source:String,book:String,toc:List<NovelChapter>,query:String):List<SearchHit> {
        val q=query.trim();if(q.isEmpty())return emptyList()
        val out=ArrayList<SearchHit>()
        for((i,ch) in toc.withIndex()) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException("正文搜索已取消")
            val text=read(source,book,ch.url)?.lineSequence()?.map{it.trim()}?.filter{it.isNotBlank()}?.joinToString("\n")?:continue
            val found = text.indexOf(q, ignoreCase = true)
            if (found < 0) continue
            val start = (found - 16).coerceAtLeast(0)
            out += SearchHit(i, found, text.substring(start, minOf(text.length, start + 60)).replace('\n', ' '))
        }
        return out
    }
    fun books(): List<Saved> = root.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull(::readBook)

    fun savedBook(source: String, book: String): Saved? = readBook(dir(source, book))
        ?.takeIf { it.source == source && it.book.url == book }

    @Synchronized fun refreshBook(source: String, book: NovelHit, details: NovelBookDetails) {
        if (File(dir(source, book.url), "book.json").isFile) saveBook(source, book, details.chapters, details)
    }

    private fun readBook(directory: File): Saved? =
        runCatching { val j=JSONObject(File(directory,"book.json").readText());val a=j.getJSONArray("chapters")
            val toc = (0 until a.length()).map { index ->
                val chapter = a.getJSONObject(index)
                NovelChapter(chapter.getString("title"), chapter.getString("url"), index,
                    chapter.optBoolean("isVolume"), chapter.optBoolean("isVip"), chapter.optBoolean("isPay"))
            }
            val info=j.optJSONObject("info")?.let{NovelBookDetails(it.optString("name"),it.optString("author"),it.optString("intro"),it.optString("cover"),it.optString("kind"),it.optString("latest"),toc)}
            Saved(
                j.getString("source"),
                NovelHit(j.getString("name"),j.optString("author"),j.getString("url"),j.optString("cover")),
                toc,
                info,
                j.optLong("addedAt",0),
                j.optString("group").takeIf { it.isNotBlank() },
                j.optBoolean("pinned", false),
                if (j.has("sortOrder")) j.optInt("sortOrder") else null,
            )
        }.getOrNull()
    /** 写入插件书架的 pinned / sortOrder / 分组（云端 `accountBookshelf` 的元数据）。 */
    @Synchronized fun updateShelfMeta(source: String, book: String, group: String? = null, pinned: Boolean? = null, sortOrder: Int? = null) {
        val file = File(dir(source, book), "book.json")
        val cur = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return
        if (group != null) cur.put("group", group)
        if (pinned != null) cur.put("pinned", pinned)
        if (sortOrder != null) cur.put("sortOrder", sortOrder)
        atomic(file, cur.toString())
    }

    @Synchronized fun removeBook(source: String, book: String): Boolean {
        val directory = dir(source, book)
        if (directory.exists() && !directory.deleteRecursively()) return false
        revisions[source to book] = revision(source, book) + 1
        return true
    }
}
