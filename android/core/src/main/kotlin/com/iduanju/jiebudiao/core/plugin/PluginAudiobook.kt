package com.iduanju.jiebudiao.core.plugin

import com.iduanju.jiebudiao.core.util.ContentFilter
import com.iduanju.jiebudiao.core.util.NetGuard
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

data class Audiobook(
    val pluginId: String,
    val id: String,
    val title: String,
    val author: String = "",
    val narrator: String = "",
    val cover: String = "",
    val description: String = "",
    val chapterCount: Int = 0,
) {
    // IDs are opaque strings; JSON encoding avoids delimiter collisions.
    val key: String get() = JSONArray(listOf(pluginId, id)).toString()
    fun toJSON(): JSONObject = JSONObject().put("pluginId", pluginId).put("id", id).put("title", title)
        .put("author", author).put("narrator", narrator).put("cover", cover)
        .put("desc", description).put("chapterCount", chapterCount)

    companion object {
        fun fromJSON(o: JSONObject): Audiobook? {
            if (o.optString("pluginId").isBlank() || o.optString("id").isBlank() || o.optString("title").isBlank()) return null
            return Audiobook(o.getString("pluginId"), o.getString("id"), o.getString("title"),
                o.optString("author"), o.optString("narrator"), o.optString("cover"), o.optString("desc"),
                o.optInt("chapterCount").coerceAtLeast(0))
        }
    }
}

data class AudiobookChapter(val id: String, val title: String, val durationMs: Long = 0, val isVip: Boolean = false)
data class AudiobookChapterPage(val chapters: List<AudiobookChapter>, val hasMore: Boolean, val nextCursor: String?)
data class AudiobookSearchPage(val items: List<Audiobook>, val hasMore: Boolean)
data class AudiobookAudio(val url: String, val headers: Map<String, String>, val format: String)

/** Plugin-owned navigation: IDs and labels have no built-in genre or tab semantics. */
data class AudiobookCategory(
    val id: String, val name: String, val children: List<AudiobookCategory> = emptyList(),
    val group: String = "", val isRank: Boolean = false,
)
data class AudiobookSection(val id: String, val title: String, val items: List<Audiobook>, val categoryId: String = "")
data class AudiobookBrowsePage(
    val categories: List<AudiobookCategory> = emptyList(),
    val sections: List<AudiobookSection> = emptyList(),
    val items: List<Audiobook> = emptyList(),
    val hasMore: Boolean = false,
    val nextCursor: String? = null,
)

/** Shared by detail and playback: ordering stays canonical even when the UI displays newest first. */
data class AudiobookDirectory(
    val chapters: List<AudiobookChapter> = emptyList(),
    val nextPage: Int = 1,
    val nextCursor: String? = null,
    val hasMore: Boolean = true,
    private val seenCursors: Set<String> = emptySet(),
) {
    fun append(page: AudiobookChapterPage): AudiobookDirectory {
        val ids = chapters.mapTo(HashSet()) { it.id }
        val fresh = page.chapters.filter { ids.add(it.id) }
        if (page.hasMore && (fresh.isEmpty() || page.nextCursor?.let { it in seenCursors } == true)) {
            throw PluginException("E_PARSE", "目录分页没有前进，请更新听书源后重试")
        }
        if (chapters.size + fresh.size > 100_000 || nextPage > 2000) {
            throw PluginException("E_PARSE", "目录超出加载上限")
        }
        return AudiobookDirectory(chapters + fresh, nextPage + 1, page.nextCursor, page.hasMore,
            seenCursors + listOfNotNull(page.nextCursor))
    }
}

data class AudiobookProgress(
    val book: Audiobook,
    val chapterId: String,
    val chapterTitle: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long,
    val completed: Boolean = false,
) {
    fun toJSON(): JSONObject = JSONObject().put("book", book.toJSON()).put("chapterId", chapterId)
        .put("chapterTitle", chapterTitle).put("positionMs", positionMs).put("durationMs", durationMs)
        .put("updatedAtMs", updatedAtMs).put("completed", completed)

    companion object {
        fun merge(local: List<AudiobookProgress>, incoming: List<AudiobookProgress>): List<AudiobookProgress> =
            (local + incoming).groupBy { it.book.key }.values.map { versions -> versions.maxBy { it.updatedAtMs } }
                .sortedByDescending { it.updatedAtMs }.take(100)

        fun fromJSON(o: JSONObject): AudiobookProgress? {
            val book = o.optJSONObject("book")?.let(Audiobook::fromJSON) ?: return null
            val id = o.optString("chapterId").takeIf { it.isNotBlank() } ?: return null
            return AudiobookProgress(book, id, o.optString("chapterTitle"), o.optLong("positionMs").coerceAtLeast(0),
                o.optLong("durationMs").coerceAtLeast(0), o.optLong("updatedAtMs"), o.optBoolean("completed"))
        }
    }
}

/**
 * Audiobook media gate, applied at play() and again to every media request,
 * including redirects and HLS segments/keys. Two channels, either suffices:
 *  - domain channel: public HTTPS (443) host inside the plugin media whitelist;
 *  - endpoint channel: an exact scheme+public-IPv4+port endpoint declared in
 *    the manifest and authorized by the user, decided solely by the host's
 *    unified gate ([PluginHost.ensureEndpointAllowed]) — exact match only,
 *    undeclared/private targets never prompt and never pass.
 * [promptIfBlocked] is for the user-initiated play() call only: a declared but
 * not-yet-authorized endpoint prompts for consent there, and refusal throws.
 * Per-request re-checks pass false so segments/redirects never prompt; they
 * only re-verify the authorization play() already obtained.
 */
object AudiobookMediaPolicy {
    fun requireAllowed(url: String, domains: DomainPolicy, host: PluginHost? = null, promptIfBlocked: Boolean = false) {
        val u = runCatching { URI(url) }.getOrNull()
        val name = u?.host.orEmpty()
        if (u == null || (u.scheme != "https" && u.scheme != "http") || name.isBlank() || u.rawUserInfo != null) {
            throw PluginException("E_PERMISSION", "音频地址须为插件白名单内的公网 HTTPS 地址，或已授权的精确端点地址")
        }
        if (NetGuard.isIPLiteral(name)) {
            // IP literals have no domain channel: only the exact authorized endpoint passes.
            if (host?.ensureEndpointAllowed(url, promptIfBlocked) == true) return
            throw PluginException("E_PERMISSION", "音频端点未授权：须为插件声明且已授权的精确端点（scheme/IP/端口），未声明或内网地址不予放行")
        }
        if (u.scheme != "https" || (u.port != -1 && u.port != 443) || !domains.allows(name)) {
            throw PluginException("E_PERMISSION", "音频地址须为插件白名单内的公网 HTTPS 地址")
        }
    }

    /** Host-backed form for per-request re-checks: whitelist (incl. user-granted domains) OR authorized endpoint. */
    fun requireAllowed(url: String, host: PluginHost, promptIfBlocked: Boolean = false) =
        requireAllowed(url, host.currentMediaPolicy(), host, promptIfBlocked)
}

class PluginAudiobook(private val inst: PluginInstance) {
    private val manifest get() = inst.bundle.manifest

    private fun call(name: String, args: JSONObject): JSONObject =
        inst.call(name, args, 25.0) as? JSONObject ?: throw PluginException("E_PARSE", "$name 未返回有效对象")

    fun home(): AudiobookBrowsePage = parseBrowse(manifest.id, call("home", JSONObject()))

    fun category(id: String, page: Int, cursor: String? = null): AudiobookBrowsePage {
        val args = JSONObject().put("id", id).put("page", page.coerceAtLeast(1))
        cursor?.let { args.put("cursor", it) }
        return parseBrowse(manifest.id, call("category", args))
    }

    fun search(keyword: String, page: Int): AudiobookSearchPage {
        val o = call("search", JSONObject().put("keyword", keyword.trim()).put("page", page))
        val array = o.optJSONArray("items") ?: throw PluginException("E_PARSE", "搜索结果缺少列表")
        if (array.length() > 200) throw PluginException("E_PARSE", "单页搜索最多 200 本，请使用分页")
        val items = PluginOut.objs(array, 200).mapNotNull { parseBook(manifest.id, it) }.distinctBy { it.id }
        return AudiobookSearchPage(items, o.optBoolean("hasMore") && items.isNotEmpty())
    }

    fun detail(id: String): Audiobook {
        val o = call("detail", JSONObject().put("id", id))
        if (!o.has("id")) o.put("id", id)
        val book = parseBook(manifest.id, o) ?: throw PluginException("E_PARSE", "书籍信息无效或已被过滤")
        if (book.id != id) throw PluginException("E_PARSE", "书籍 ID 与请求不一致")
        return book
    }

    fun chapters(bookId: String, directory: AudiobookDirectory): AudiobookChapterPage {
        val args = JSONObject().put("id", bookId).put("page", directory.nextPage)
        directory.nextCursor?.let { args.put("cursor", it) }
        return parseChapters(call("chapters", args))
    }

    fun play(bookId: String, chapterId: String): AudiobookAudio {
        val o = call("play", JSONObject().put("bookId", bookId).put("chapterId", chapterId))
        val url = PluginOut.url(o.opt("url"))
        // User-initiated play: a declared-but-unauthorized endpoint prompts here; refusal throws.
        AudiobookMediaPolicy.requireAllowed(url, inst.host, promptIfBlocked = true)
        return AudiobookAudio(url, PluginOut.headers(o.opt("headers")), PluginOut.s(o.opt("format"), 30))
    }

    companion object {
        fun parseBrowse(pluginId: String, o: JSONObject): AudiobookBrowsePage {
            fun array(node: JSONObject, key: String): JSONArray = when {
                !node.has(key) -> JSONArray()
                node.opt(key) is JSONArray -> node.getJSONArray(key)
                else -> throw PluginException("E_PARSE", "$key 必须是列表")
            }
            fun books(rows: JSONArray): List<Audiobook> {
                if (rows.length() > 200) throw PluginException("E_PARSE", "单页书籍最多 200 本，请使用分页")
                return (0 until rows.length()).mapNotNull { i ->
                    val row = rows.optJSONObject(i) ?: throw PluginException("E_PARSE", "书籍条目必须是对象")
                    if (row.optString("id").isBlank() || row.optString("title").isBlank())
                        throw PluginException("E_PARSE", "书籍缺少 ID 或标题")
                    parseBook(pluginId, row)
                }.distinctBy { it.id }
            }
            var nodes = 0
            val ids = HashSet<String>()
            fun categories(rows: JSONArray, depth: Int): List<AudiobookCategory> {
                if (rows.length() > 0 && depth > 16) throw PluginException("E_PARSE", "分类嵌套过深")
                return (0 until rows.length()).map { i ->
                    if (++nodes > 2000) throw PluginException("E_PARSE", "单次分类过多，请按需加载子分类")
                    val row = rows.optJSONObject(i) ?: throw PluginException("E_PARSE", "分类必须是对象")
                    val id = PluginOut.s(row.opt("id"), 4096)
                    val name = PluginOut.s(row.opt("name"), 300)
                    if (id.isBlank() || name.isBlank() || !ids.add(id)) throw PluginException("E_PARSE", "分类 ID/名称缺失或 ID 重复")
                    AudiobookCategory(id, name, categories(array(row, "children"), depth + 1),
                        PluginOut.s(row.opt("group"), 100), row.optBoolean("isRank"))
                }
            }
            if (listOf("categories", "sections", "items").none(o::has))
                throw PluginException("E_PARSE", "页面缺少分类、分区或书籍列表")
            val cats = categories(array(o, "categories"), 0)
            val sectionRows = array(o, "sections")
            if (sectionRows.length() > 100) throw PluginException("E_PARSE", "单页分区过多")
            val sectionIds = HashSet<String>()
            val sections = (0 until sectionRows.length()).map { i ->
                val row = sectionRows.optJSONObject(i) ?: throw PluginException("E_PARSE", "分区必须是对象")
                val id = PluginOut.s(row.opt("id"), 4096)
                val title = PluginOut.s(row.opt("title"), 300)
                if (id.isBlank() || title.isBlank() || !sectionIds.add(id)) throw PluginException("E_PARSE", "分区 ID/标题缺失或 ID 重复")
                AudiobookSection(id, title, books(array(row, "items")), PluginOut.s(row.opt("categoryId"), 4096))
            }
            val items = books(array(o, "items"))
            val cursor = PluginOut.s(o.opt("nextCursor"), 4096).ifBlank { null }
            // Keep pagination metadata even when content filtering removes a whole page.
            return AudiobookBrowsePage(cats, sections, items, o.optBoolean("hasMore"), cursor)
        }

        fun parseBook(pluginId: String, o: JSONObject): Audiobook? {
            val id = PluginOut.s(o.opt("id"), 4096)
            val title = PluginOut.s(o.opt("title"), 300)
            val author = PluginOut.s(o.opt("author"), 200)
            val narrator = PluginOut.s(o.opt("narrator"), 200)
            if (id.isBlank() || title.isBlank() || ContentFilter.isBlocked(listOf(title, author, narrator))) return null
            val cover = PluginOut.url(o.opt("cover")).let {
                if (it.isEmpty()) "" else PluginMedia.ref(pluginId, it, PluginOut.headers(o.opt("coverHeaders")))
            }
            return Audiobook(pluginId, id, title, author, narrator, cover, PluginOut.s(o.opt("desc"), 12000),
                o.optInt("chapterCount").coerceAtLeast(0))
        }

        fun parseChapters(o: JSONObject): AudiobookChapterPage {
            val array = o.optJSONArray("chapters") ?: throw PluginException("E_PARSE", "缺少章节列表")
            if (array.length() > 5000) throw PluginException("E_PARSE", "单页目录最多 5000 章，请使用分页")
            val chapters = (0 until array.length()).map { index ->
                val row = array.optJSONObject(index) ?: throw PluginException("E_PARSE", "章节必须为对象")
                val id = PluginOut.s(row.opt("id"), 4096)
                val title = PluginOut.s(row.opt("title"), 300)
                if (id.isBlank() || title.isBlank()) throw PluginException("E_PARSE", "章节缺少 ID 或标题")
                AudiobookChapter(id, title, row.optLong("durationMs").coerceAtLeast(0), row.optBoolean("isVip"))
            }.distinctBy { it.id }
            return AudiobookChapterPage(chapters, o.optBoolean("hasMore"),
                PluginOut.s(o.opt("nextCursor"), 4096).ifBlank { null })
        }
    }
}
