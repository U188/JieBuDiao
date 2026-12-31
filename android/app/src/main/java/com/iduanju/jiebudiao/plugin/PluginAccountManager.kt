package com.iduanju.jiebudiao.plugin

import com.iduanju.jiebudiao.core.util.RecentMap

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.PluginException
import com.iduanju.jiebudiao.core.plugin.PluginNovelShelfItem
import com.iduanju.jiebudiao.core.plugin.PluginOut
import com.iduanju.jiebudiao.core.plugin.PluginVideo
import com.iduanju.jiebudiao.core.util.ContentFilter
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.novel.NovelProgressStore
import com.iduanju.jiebudiao.ui.player.EpisodeCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class PluginAccountProfile(
    val id: String = "",
    val nickname: String,
    val avatarUrl: String = "",
    val subtitle: String = "",
)

data class PluginQrSession(
    val pluginId: String,
    val token: String,
    val qrImageBase64: String?,
    val qrUrl: String?,
    val expiresIn: Int,
    val extra: JSONObject,
)

sealed class PluginQrStatus {
    data object Waiting : PluginQrStatus()
    data object Scanned : PluginQrStatus()
    data object Confirmed : PluginQrStatus()
    data object Expired : PluginQrStatus()
    data class Failed(val message: String) : PluginQrStatus()
}

/**
 * Generic account / login / cloud-sync manager for ANY installed idj1 plugin declaring `permissions.login: true`.
 * Zero site-specific logic.
 */
class PluginAccountManager(ctx: Context) {
    private val sp = ctx.getSharedPreferences("idj", Context.MODE_PRIVATE)
    private val novelPrefs = ctx.getSharedPreferences("novel", Context.MODE_PRIVATE)
    /** `<pluginId>|<bookId>|<index>` → chapter id, learned when the reader pulls a plugin chapter. */
    private val lastChapters = RecentMap<String, String>(256)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val profiles = mutableStateMapOf<String, PluginAccountProfile>()
    val lastSyncNote = mutableStateMapOf<String, String>()
    val syncing = mutableStateSetOf<String>()

    private val lastReportedAt = RecentMap<String, Long>(256)
    private val lastPullAt = HashMap<String, Long>()
    private val generations = mutableStateMapOf<String, Long>()
    private val anonymousSession = java.util.UUID.randomUUID().toString()
    internal var restoring by mutableStateOf(false)
        private set

    init {
        loadProfiles()
    }

    internal fun generation(pluginId: String): Long = generations[pluginId] ?: 0L

    @Synchronized
    internal fun session(pluginId: String): Long? = if (isLoggedIn(pluginId)) generation(pluginId) else null

    private inline fun <Result> ifCurrent(pluginId: String, expected: Long, write: () -> Result): Result? =
        synchronized(this) { if (session(pluginId) == expected) write() else null }

    private fun shouldPull(pluginId: String, expected: Long, key: String, force: Boolean): Boolean =
        ifCurrent(pluginId, expected) {
            val now = System.currentTimeMillis()
            if (!force && now - (lastPullAt[key] ?: 0L) < PULL_THROTTLE_MS) return false
            lastPullAt[key] = now
            true
        } ?: false

    internal fun beginRestore() {
        synchronized(this) { restoring = true }
        (generations.keys + profiles.keys + syncing).forEach { rotate(it) }
    }

    internal fun endRestore() {
        synchronized(this) { restoring = false }
    }

    internal fun reloadFromPrefs() {
        val previous = profiles.toMap()
        profiles.clear()
        loadProfiles()
        for (pluginId in previous.keys + profiles.keys) {
            val id = profiles[pluginId]?.id
            if (id.isNullOrBlank() || id != previous[pluginId]?.id) advance(pluginId)
        }
    }

    fun mergePortableProfiles(obj: JSONObject) {
        var changed = false
        for (k in obj.keys()) {
            val p = obj.optJSONObject(k) ?: continue
            val nick = p.optString("nickname").trim()
            if (nick.isNotEmpty() && profiles[k] == null) {
                advance(k)
                profiles[k] = PluginAccountProfile(
                    id = p.optString("id"),
                    nickname = nick,
                    avatarUrl = p.optString("avatarURL").ifEmpty { p.optString("avatarUrl") },
                    subtitle = p.optString("subtitle"),
                )
                changed = true
            }
        }
        if (changed) saveProfiles()
    }

    private fun loadProfiles() {
        val raw = sp.getString(KEY_PROFILES, null) ?: return
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return
        for (k in o.keys()) {
            val p = o.optJSONObject(k) ?: continue
            val nick = p.optString("nickname").trim()
            if (nick.isNotEmpty()) {
                profiles[k] = PluginAccountProfile(
                    id = p.optString("id"),
                    nickname = nick,
                    avatarUrl = p.optString("avatarUrl"),
                    subtitle = p.optString("subtitle"),
                )
            }
        }
    }

    private fun saveProfiles() {
        val root = JSONObject()
        for ((k, p) in profiles) {
            root.put(k, JSONObject()
                .put("id", p.id)
                .put("nickname", p.nickname)
                .put("avatarUrl", p.avatarUrl)
                .put("subtitle", p.subtitle))
        }
        sp.edit().putString(KEY_PROFILES, root.toString()).apply()
    }

    fun profile(pluginId: String): PluginAccountProfile? = profiles[pluginId]
    fun isLoggedIn(pluginId: String): Boolean = !restoring && profiles[pluginId] != null

    fun supportsQrLogin(pluginId: String): Boolean {
        val plugins = IdjApp.instance.plugins
        val m = plugins.manifest(pluginId) ?: return false
        if (!m.login) return false
        return plugins.hasCapability(pluginId, "authQrStart") && plugins.hasCapability(pluginId, "authQrPoll")
    }

    fun loginUrl(pluginId: String): String? {
        val m = IdjApp.instance.plugins.manifest(pluginId) ?: return null
        if (!m.login) return null
        m.loginUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val host = m.httpDomains.firstOrNull { !it.startsWith("*.") } ?: return null
        return "https://$host/"
    }

    @Synchronized
    private fun rotate(pluginId: String) {
        generations[pluginId] = generation(pluginId) + 1L
        lastSyncNote.remove(pluginId)
        syncing.remove(pluginId)
        lastPullAt.remove(pluginId)
        lastPullAt.remove("novel:$pluginId")
        lastReportedAt.keys.removeAll { it.startsWith("$pluginId:") || it.startsWith("novel:$pluginId:") }
        synchronized(lastChapters) { lastChapters.keys.removeAll { it.startsWith("$pluginId|") } }
    }

    private fun advance(pluginId: String, removeProfile: Boolean = false) {
        synchronized(this) {
            rotate(pluginId)
            if (removeProfile) profiles.remove(pluginId)
            novelPrefs.edit().remove("cloudShelf.$pluginId").apply()
        }
        IdjApp.instance.musicStore.invalidateCloudPlaylists(pluginId)
        invalidatePluginCaches(pluginId)
    }

    internal fun onPluginsRemoved(pluginIds: Set<String>) {
        pluginIds.forEach { advance(it, removeProfile = true) }
        saveProfiles()
    }

    fun onPluginDataCleared(pluginId: String) {
        onPluginsRemoved(setOf(pluginId))
    }

    suspend fun startQrLogin(pluginId: String): PluginQrSession = withContext(Dispatchers.IO) {
        val v = IdjApp.instance.plugins.video(pluginId)
        val o = v.callRaw("authQrStart", JSONObject(), 15.0)
        val token = PluginOut.s(o.opt("token"), 500)
        var rawImg = o.optString("qrImage").trim().ifEmpty { null }
        if (rawImg != null) {
            val idx = rawImg.indexOf("base64,")
            if (idx >= 0) rawImg = rawImg.substring(idx + 7)
        }
        val qrUrl = PluginOut.url(o.opt("qrUrl")).ifEmpty { null }
        if (token.isEmpty() && rawImg == null && qrUrl == null) {
            throw PluginException("E_PARSE", "插件未返回有效的登录二维码")
        }
        PluginQrSession(
            pluginId = pluginId,
            token = token,
            qrImageBase64 = rawImg,
            qrUrl = qrUrl,
            expiresIn = maxOf(30, o.optInt("expiresIn", 180)),
            extra = o.optJSONObject("extra") ?: JSONObject(),
        )
    }

    suspend fun pollQrLogin(session: PluginQrSession): PluginQrStatus = withContext(Dispatchers.IO) {
        try {
            val v = IdjApp.instance.plugins.video(session.pluginId)
            val o = v.callRaw(
                "authQrPoll",
                JSONObject().put("token", session.token).put("extra", session.extra),
                15.0,
            )
            val st = PluginOut.s(o.opt("status"), 32).lowercase()
            val msg = PluginOut.s(o.opt("message"), 200)
            when (st) {
                "waiting" -> PluginQrStatus.Waiting
                "scanned" -> PluginQrStatus.Scanned
                "confirmed" -> PluginQrStatus.Confirmed
                "expired" -> PluginQrStatus.Expired
                else -> PluginQrStatus.Failed(msg.ifEmpty { "登录状态异常" })
            }
        } catch (e: Exception) {
            PluginQrStatus.Failed((e as? PluginException)?.friendly ?: (e.message ?: "轮询失败"))
        }
    }

    suspend fun refreshProfile(
        pluginId: String,
        pullAfter: Boolean = true,
        fresh: Boolean = false,
    ): PluginAccountProfile? = withContext(Dispatchers.Main.immediate) {
        if (restoring) return@withContext null
        val ia = IdjApp.instance
        if (ia.plugins.manifest(pluginId)?.login != true) return@withContext null
        if (fresh) onPluginDataCleared(pluginId)
        val expected = generation(pluginId)
        syncing.add(pluginId)
        try {
            val o = withContext(Dispatchers.IO) {
                if (!ia.plugins.hasCapability(pluginId, "accountProfile")) return@withContext JSONObject()
                ia.plugins.video(pluginId).callRaw(
                    "accountProfile",
                    JSONObject().put("fresh", fresh),
                    15.0,
                )
            }
            if (generation(pluginId) != expected || restoring) return@withContext null
            val loggedIn = o.opt("loggedIn") == true
            val nick = PluginOut.s(o.opt("nickname") ?: o.opt("name"), 80)
            val identity = listOf("id", "uid", "userId")
                .map { PluginOut.s(o.opt(it), 120) }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
            if (loggedIn && (identity.isNotEmpty() || nick.isNotEmpty())) {
                val prof = PluginAccountProfile(
                    id = identity,
                    nickname = nick.ifEmpty { identity },
                    avatarUrl = PluginOut.url(o.opt("avatar") ?: o.opt("avatarUrl")),
                    subtitle = PluginOut.s(o.opt("subtitle"), 120),
                )
                if (identity.isBlank() || profiles[pluginId]?.id != identity) advance(pluginId, removeProfile = true)
                profiles[pluginId] = prof
                saveProfiles()
                val accepted = generation(pluginId)
                if (pullAfter) scope.launch { syncAccount(pluginId, force = false, expected = accepted) }
                return@withContext prof
            }
            if (!fresh && o.opt("loggedIn") != false) return@withContext null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            ia.plugins.log(pluginId, "账号状态刷新失败：${e.message}")
            if (!fresh) return@withContext null
        } finally {
            if (generation(pluginId) == expected) syncing.remove(pluginId)
        }
        if (generation(pluginId) == expected && !restoring) {
            onPluginDataCleared(pluginId)
            clearCookies(pluginId, generation(pluginId))
        }
        null
    }

    suspend fun syncAccount(pluginId: String, force: Boolean = false) {
        syncAccount(pluginId, force, session(pluginId) ?: return)
    }

    private suspend fun accountRows(pluginId: String, expected: Long, method: String): List<JSONObject>? =
        withContext(Dispatchers.IO) {
            val video = IdjApp.instance.plugins.video(pluginId)
            val rows = LinkedHashMap<String, JSONObject>()
            val pageSize = 200
            var page = 1
            while (true) {
                ensureActive()
                if (session(pluginId) != expected) return@withContext null
                val result = video.callRaw(method, JSONObject().put("page", page).put("limit", pageSize), 20.0)
                val before = rows.size
                for (row in PluginOut.objs(result.opt("items"))) {
                    val id = if (method == "accountHistory") row.opt("seriesId") ?: row.opt("id") else row.opt("id") ?: row.opt("seriesId")
                    val key = PluginOut.s(id)
                    if (key.isBlank()) continue
                    val previous = rows[key]
                    if (previous == null || row.optLong("updatedAtMs") > previous.optLong("updatedAtMs")) rows[key] = row
                }
                if (rows.size == before || !PluginOut.hasMore(result, requested = pageSize)) break
                page++
            }
            rows.values.toList()
        }

    private suspend fun syncAccount(pluginId: String, force: Boolean, expected: Long) {
        if (!shouldPull(pluginId, expected, pluginId, force)) return
        val ia = IdjApp.instance
        withContext(Dispatchers.Main) { ifCurrent(pluginId, expected) { syncing.add(pluginId) } } ?: return
        var syncedHist = 0
        var syncedFav = 0
        var firstErr: String? = null
        try {
            if (ia.plugins.hasCapability(pluginId, "accountHistory") || ia.plugins.hasCapability(pluginId, "account")) {
                try {
                    val rawItems = accountRows(pluginId, expected, "accountHistory") ?: return
                    val list = rawItems.mapIndexedNotNull { idx, it ->
                        val rawSid = PluginOut.s(it.opt("seriesId") ?: it.opt("id"))
                        val title = PluginOut.s(it.opt("title"), 200)
                        if (rawSid.isEmpty() || ContentFilter.isBlocked(listOf(title))) return@mapIndexedNotNull null
                        val ep = maxOf(1, it.optInt("episodeNumber", 1))
                        val posMs = it.optDouble("positionMs", 0.0).coerceAtLeast(0.0)
                        val durMs = it.optDouble("durationMs", 0.0).coerceAtLeast(0.0)
                        val updRaw = it.optLong("updatedAtMs", 0L)
                        val updatedAt = com.iduanju.jiebudiao.data.LibraryStore.cloudHistoryTimestampMs(updRaw, idx, rawItems.size)
                        WatchProgress(
                            seriesId = PluginVideo.sid(pluginId, rawSid),
                            title = title.ifEmpty { rawSid },
                            cover = PluginOut.url(it.opt("cover")),
                            episodeIndex = maxOf(0, ep - 1),
                            episodeNumber = ep,
                            seconds = posMs / 1000.0,
                            duration = durMs / 1000.0,
                            updatedAt = updatedAt,
                        )
                    }
                    if (list.isNotEmpty()) {
                        syncedHist = withContext(Dispatchers.Main) {
                            ifCurrent(pluginId, expected) { ia.library.mergeCloudWatchHistory(list, restoreCleared = force) }
                        } ?: return
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (e: Exception) {
                    firstErr = (e as? PluginException)?.friendly ?: e.message
                    ia.plugins.log(pluginId, "拉取观看历史失败：${e.message}")
                }
            }

            if (session(pluginId) != expected) return
            if (ia.plugins.hasCapability(pluginId, "accountFavorites") || ia.plugins.hasCapability(pluginId, "account")) {
                try {
                    val rawFavs = accountRows(pluginId, expected, "accountFavorites") ?: return
                    val list = rawFavs.mapIndexedNotNull { idx, it ->
                        val rawSid = PluginOut.s(it.opt("id") ?: it.opt("seriesId"))
                        val title = PluginOut.s(it.opt("title"), 200)
                        if (rawSid.isEmpty() || title.isEmpty() || ContentFilter.isBlocked(listOf(title))) return@mapIndexedNotNull null
                        val cover = PluginOut.url(it.opt("cover"))
                        val upd = com.iduanju.jiebudiao.data.LibraryStore.cloudHistoryTimestampMs(it.optLong("updatedAtMs", 0L), idx, rawFavs.size)
                        Triple(PluginVideo.sid(pluginId, rawSid), title to cover, upd)
                    }
                    if (list.isNotEmpty()) {
                        withContext(Dispatchers.Main) { ifCurrent(pluginId, expected) { ia.library.mergeCloudFavorites(list) } } ?: return
                        syncedFav = list.size
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (e: Exception) {
                    if (firstErr == null) firstErr = (e as? PluginException)?.friendly ?: e.message
                    ia.plugins.log(pluginId, "拉取云端收藏失败：${e.message}")
                }
            }

            var syncedPlaylists = 0
            if (session(pluginId) != expected) return
            if (ia.plugins.hasCapability(pluginId, "accountPlaylists")) {
                syncedPlaylists = runCatching { ia.musicStore.syncCloudPlaylists() }.getOrDefault(0)
            }

            var syncedNovel = 0
            if (ia.plugins.hasCapability(pluginId, "accountBookshelf")) {
                syncedNovel = syncNovelShelf(pluginId, force, expected)
            }
            val novelNote = if (syncedNovel > 0) null else lastSyncNote[pluginId]

            withContext(Dispatchers.Main) {
                if (session(pluginId) != expected) return@withContext
                if (syncedHist > 0 || syncedFav > 0 || syncedPlaylists > 0 || syncedNovel > 0) {
                    val parts = ArrayList<String>()
                    if (syncedHist > 0) parts += "历史 $syncedHist 条"
                    if (syncedFav > 0) parts += "收藏 $syncedFav 条"
                    if (syncedPlaylists > 0) parts += "歌单 $syncedPlaylists 个"
                    if (syncedNovel > 0) parts += "小说进度 $syncedNovel 本"
                    lastSyncNote[pluginId] = "已同步 " + parts.joinToString(" · ")
                } else if (!novelNote.isNullOrEmpty()) {
                    lastSyncNote[pluginId] = novelNote
                } else if (firstErr != null && force) {
                    lastSyncNote[pluginId] = "同步未生效：$firstErr"
                } else if (force) {
                    lastSyncNote[pluginId] = "已是最新状态"
                }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { ifCurrent(pluginId, expected) { syncing.remove(pluginId) } }
        }
    }

    fun reportProgressAsync(
        pluginId: String,
        seriesId: String,
        episodeId: String,
        episodeNumber: Int,
        positionMs: Long,
        durationMs: Long,
        accumulatedMs: Long,
        force: Boolean = false,
    ) {
        val expected = session(pluginId) ?: return
        if (seriesId.isEmpty() || episodeNumber <= 0 || positionMs <= 0L) return
        val plugins = IdjApp.instance.plugins
        if (!plugins.hasCapability(pluginId, "accountReportProgress") && !plugins.hasCapability(pluginId, "account")) return
        val key = "$pluginId:$seriesId:$episodeId"
        val now = System.currentTimeMillis()
        ifCurrent(pluginId, expected) {
            val prev = lastReportedAt[key] ?: 0L
            if (!force && now - prev < REPORT_THROTTLE_MS) return
            lastReportedAt[key] = now
        } ?: return
        scope.launch {
            try {
                if (session(pluginId) != expected) return@launch
                val o = plugins.video(pluginId).callRaw(
                    "accountReportProgress",
                    JSONObject()
                        .put("seriesId", seriesId)
                        .put("episodeId", episodeId)
                        .put("episodeNumber", episodeNumber)
                        .put("positionMs", positionMs)
                        .put("durationMs", durationMs)
                        .put("accumulatedMs", maxOf(1000L, accumulatedMs)),
                    15.0,
                )
                val ok = o.optBoolean("ok", false)
                val msg = PluginOut.s(o.opt("message"), 120)
                withContext(Dispatchers.Main) {
                    if (session(pluginId) != expected) return@withContext
                    if (ok) lastSyncNote[pluginId] = msg.ifEmpty { "已同步第 $episodeNumber 集" }
                    else if (msg.isNotEmpty()) lastSyncNote[pluginId] = "同步未生效（$msg）"
                }
            } catch (e: Exception) {
                plugins.log(pluginId, "上报进度失败：${e.message}")
            }
        }
    }

    fun syncFavoriteAsync(pluginId: String, seriesId: String, favorite: Boolean) {
        val expected = session(pluginId) ?: return
        if (seriesId.isEmpty()) return
        val plugins = IdjApp.instance.plugins
        if (!plugins.hasCapability(pluginId, "accountSetFavorite") && !plugins.hasCapability(pluginId, "account")) return
        scope.launch {
            try {
                if (session(pluginId) != expected) return@launch
                plugins.video(pluginId).callRaw(
                    "accountSetFavorite",
                    JSONObject().put("seriesId", seriesId).put("favorite", favorite),
                    15.0,
                )
            } catch (e: Exception) {
                plugins.log(pluginId, "同步收藏失败：${e.message}")
            }
        }
    }

    // ==================== idj1 novel plugins: 官方书架 + 阅读进度（SPEC_ZH §6.6） ====================

    /** The reader tells us which chapter id a TOC row maps to, so progress uploads carry the site's own id. */
    fun notePluginChapter(pluginId: String, bookId: String, chapterIndex: Int, chapterId: String) {
        if (pluginId.isEmpty() || bookId.isEmpty() || chapterId.isEmpty() || chapterIndex < 0) return
        synchronized(lastChapters) { lastChapters["$pluginId|$bookId|$chapterIndex"] = chapterId }
    }

    suspend fun syncNovelShelf(pluginId: String, force: Boolean = false): Int {
        return syncNovelShelf(pluginId, force, session(pluginId) ?: return 0)
    }

    private suspend fun syncNovelShelf(pluginId: String, force: Boolean, expected: Long): Int {
        val plugins = IdjApp.instance.plugins
        if (!plugins.hasCapability(pluginId, "accountBookshelf")) return 0
        if (!shouldPull(pluginId, expected, "novel:$pluginId", force)) return 0
        val started = withContext(Dispatchers.Main) { ifCurrent(pluginId, expected) { syncing.add(pluginId) } } ?: return 0
        try {
            val allItems = withContext(Dispatchers.IO) {
                val novel = plugins.novel(pluginId)
                val acc = ArrayList<PluginNovelShelfItem>()
                val seen = HashSet<String>()
                var p = 1
                while (true) {
                    ensureActive()
                    if (session(pluginId) != expected) return@withContext null
                    val pageShelf = novel.bookshelf(page = p)
                    var added = 0
                    for (item in pageShelf.items) {
                        if (seen.add(item.id)) { acc += item; added++ }
                    }
                    if (!pageShelf.hasMore || added == 0) break
                    p++
                }
                acc
            } ?: return 0
            val (applied, cloudOnly) = withContext(Dispatchers.IO) { mergeNovelShelf(pluginId, expected, allItems) } ?: return 0
            withContext(Dispatchers.Main) {
                if (session(pluginId) != expected) return@withContext
                val parts = ArrayList<String>()
                if (applied > 0) parts += "进度 $applied 本"
                if (cloudOnly > 0) parts += "云端待加入 $cloudOnly 本"
                lastSyncNote[pluginId] = if (parts.isEmpty()) "云端书架已是最新" else "已同步 " + parts.joinToString(" · ")
            }
            return applied
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            val msg = (e as? com.iduanju.jiebudiao.core.util.ProviderException)?.message ?: e.message ?: "同步失败"
            withContext(Dispatchers.Main) { ifCurrent(pluginId, expected) { lastSyncNote[pluginId] = "同步未生效：$msg" } }
            plugins.log(pluginId, "拉取云端书架失败：$msg")
            return 0
        } finally {
            if (started) withContext(NonCancellable + Dispatchers.Main) { ifCurrent(pluginId, expected) { syncing.remove(pluginId) } }
        }
    }

    /** LWW merge of `accountBookshelf` rows onto the local shelf; unknowns are kept for the shelf UI to offer. */
    private fun mergeNovelShelf(pluginId: String, expected: Long, items: List<PluginNovelShelfItem>): Pair<Int, Int>? {
        if (session(pluginId) != expected) return null
        val source = com.iduanju.jiebudiao.core.plugin.PluginNovelSource.key(pluginId)
        val cache = IdjApp.instance.novelCache
        val shelf = runCatching { cache.books() }.getOrDefault(emptyList()).filter { it.source == source }
        val progress = NovelProgressStore.readAll(novelPrefs)
        val changes = mutableMapOf<String, NovelProgressStore.Record>()
        val deleted = NovelProgressStore.readDeletedBooks(novelPrefs)
        val cloudOnly = ArrayList<PluginNovelShelfItem>()
        var applied = 0
        for (row in items) {
            val canonical = "web|$source|${row.id}"
            val deletedAt = deleted[canonical] ?: 0L
            if (deletedAt > 0L && maxOf(row.readAtMs, row.updatedAtMs, row.addedAtMs) <= deletedAt) continue
            val saved = shelf.firstOrNull { it.book.url == row.id }
            if (saved == null) { cloudOnly += row; continue }
            ifCurrent(pluginId, expected) {
                cache.updateShelfMeta(source, row.id, row.groupName, row.pinned, row.sortOrder)
            } ?: return null
            if (saved.chapters.isEmpty()) continue
            val rawIndex = row.chapterIndex
                ?: row.chapterId?.let { cid -> saved.chapters.indexOfFirst { it.url == cid }.takeIf { it >= 0 } }
                ?: continue
            val index = rawIndex.coerceIn(0, saved.chapters.lastIndex)
            val cloudMs = if (row.readAtMs > 0L) row.readAtMs else row.updatedAtMs
            val key = "$source|${row.id}"
            if (cloudMs > (progress[key]?.updatedAt ?: 0L)) {
                val record = NovelProgressStore.Record(
                    chapter = index,
                    offset = 0,
                    updatedAt = cloudMs,
                    chapterTitle = saved.chapters[index].title,
                )
                progress[key] = record
                changes[key] = record
                applied++
            }
        }
        return ifCurrent(pluginId, expected) {
            if (applied > 0) NovelProgressStore.mergeRecords(novelPrefs, changes)
            saveCloudShelf(pluginId, cloudOnly)
            applied to cloudOnly.size
        }
    }

    /** Mirrors a local add/remove to the site bookshelf. Local state wins; failures leave a visible sync note. */
    fun syncNovelShelfItemAsync(pluginId: String, bookId: String, inShelf: Boolean, groupId: String? = null, expected: Long = generation(pluginId)) {
        if (session(pluginId) != expected || bookId.isEmpty()) return
        val plugins = IdjApp.instance.plugins
        if (!plugins.hasCapability(pluginId, "accountSetBookshelf")) return
        scope.launch {
            try {
                if (session(pluginId) != expected) return@launch
                val msg = plugins.novel(pluginId).setBookshelf(bookId, inShelf, groupId)
                if (msg.isNotEmpty()) withContext(Dispatchers.Main) { ifCurrent(pluginId, expected) { lastSyncNote[pluginId] = msg } }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { ifCurrent(pluginId, expected) { lastSyncNote[pluginId] = "云端书架未同步：${e.message}" } }
                plugins.log(pluginId, "同步书架失败：${e.message}")
            }
        }
    }

    /** Throttled read-position upload (翻章 / 退出阅读器). Falls back to NovelCache for cached chapters. */
    fun reportNovelProgressAsync(
        pluginId: String,
        bookId: String,
        chapterIndex: Int,
        totalChapters: Int = 0,
        chapterIdOverride: String? = null,
        force: Boolean = false,
    ) {
        val expected = session(pluginId) ?: return
        if (bookId.isEmpty() || chapterIndex < 0) return
        val plugins = IdjApp.instance.plugins
        if (!plugins.hasCapability(pluginId, "accountReportNovelProgress")) return
        val now = System.currentTimeMillis()
        scope.launch {
            var chapterId = chapterIdOverride?.takeIf { it.isNotBlank() }
                ?: synchronized(lastChapters) { lastChapters["$pluginId|$bookId|$chapterIndex"] }
            var total = totalChapters
            if (chapterId.isNullOrBlank() || total <= 0) {
                val source = com.iduanju.jiebudiao.core.plugin.PluginNovelSource.key(pluginId)
                val cache = IdjApp.instance.novelCache
                val saved = cache.savedBook(source, bookId)
                if (saved != null && saved.chapters.isNotEmpty()) {
                    if (total <= 0) total = saved.chapters.size
                    if (chapterId.isNullOrBlank() && chapterIndex in saved.chapters.indices) {
                        chapterId = saved.chapters[chapterIndex].url
                        ifCurrent(pluginId, expected) { notePluginChapter(pluginId, bookId, chapterIndex, chapterId) }
                    }
                }
            }
            val resolvedId = chapterId?.takeIf { it.isNotBlank() } ?: return@launch
            val key = "novel:$pluginId:$bookId:$resolvedId"
            ifCurrent(pluginId, expected) {
                val prev = lastReportedAt[key] ?: 0L
                if (!force && now - prev < REPORT_THROTTLE_MS) return@launch
                lastReportedAt[key] = now
            } ?: return@launch
            val ratio = if (total > 0) (chapterIndex + 1).toDouble() / total else 0.0
            try {
                val msg = plugins.novel(pluginId).reportProgress(bookId, resolvedId, chapterIndex, ratio, now)
                withContext(Dispatchers.Main) {
                    if (session(pluginId) != expected) return@withContext
                    lastSyncNote[pluginId] = msg.ifEmpty { "已同步第 ${chapterIndex + 1} 章" }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { ifCurrent(pluginId, expected) { lastSyncNote[pluginId] = "同步未生效（${e.message}）" } }
                plugins.log(pluginId, "上报阅读进度失败：${e.message}")
            }
        }
    }

    /** 云端书架里、本机还没加入的书（拉取时写入 `cloudShelf.<pluginId>`）。 */
    @Synchronized
    fun cloudShelf(pluginId: String): List<PluginNovelShelfItem> {
        if (!isLoggedIn(pluginId)) return emptyList()
        val raw = novelPrefs.getString("cloudShelf.$pluginId", null) ?: return emptyList()
        return runCatching {
            val snapshot = JSONObject(raw)
            if (snapshot.optString("owner") != shelfOwner(pluginId)) return emptyList()
            val arr = snapshot.getJSONArray("items")
            (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { PluginNovelShelfItem.of(it) } }
        }.getOrDefault(emptyList())
    }

    private fun shelfOwner(pluginId: String): String = profiles.getValue(pluginId).id.takeIf { it.isNotBlank() }
        ?.let { "account:$it" } ?: "session:$anonymousSession:${generation(pluginId)}"

    private fun saveCloudShelf(pluginId: String, rows: List<PluginNovelShelfItem>) {
        val arr = org.json.JSONArray()
        rows.forEach { arr.put(it.toJSON()) }
        val snapshot = JSONObject().put("owner", shelfOwner(pluginId)).put("items", arr)
        novelPrefs.edit().putString("cloudShelf.$pluginId", snapshot.toString()).apply()
    }

    /**
     * 云端行 → 本机书架：补目录、写入 [com.iduanju.jiebudiao.core.novel.NovelCache]、按云端章节位置写阅读进度，
     * 然后把该书从「待加入」里移除。返回是否成功。
     */
    suspend fun adoptCloudShelfItem(pluginId: String, row: PluginNovelShelfItem, expected: Long): Boolean = withContext(Dispatchers.IO) {
        if (session(pluginId) != expected) return@withContext false
        val plugins = IdjApp.instance.plugins
        val novel = runCatching { plugins.novel(pluginId) }.getOrNull() ?: return@withContext false
        return@withContext try {
            val source = com.iduanju.jiebudiao.core.plugin.PluginNovelSource.key(pluginId)
            val hit = com.iduanju.jiebudiao.core.novel.NovelHit(
                name = row.title, author = row.author, url = row.id, cover = row.cover,
            )
            val details = novel.detail(hit)
            val chapters = details.chapters
            if (chapters.isEmpty()) return@withContext false
            val cache = IdjApp.instance.novelCache
            ifCurrent(pluginId, expected) {
                cache.saveBook(source, hit, chapters, details)
                cache.updateShelfMeta(source, row.id, row.groupName, row.pinned, row.sortOrder)
                val canonical = "web|$source|${row.id}"
                NovelProgressStore.clearDeletedBook(novelPrefs, canonical)
                val resolvedIndex = row.chapterIndex
                    ?: row.chapterId?.let { cid -> chapters.indexOfFirst { it.url == cid }.takeIf { it >= 0 } }
                    ?: 0
                val index = resolvedIndex.coerceIn(0, chapters.lastIndex)
                if (index > 0) {
                    notePluginChapter(pluginId, row.id, index, chapters[index].url)
                    NovelProgressStore.record(novelPrefs, "$source|${row.id}", canonical, index, 0, chapters[index].title)
                }
                saveCloudShelf(pluginId, cloudShelf(pluginId).filterNot { it.id == row.id })
            } ?: return@withContext false
            syncNovelShelfItemAsync(pluginId, row.id, true, row.groupId, expected)
            true
        } catch (e: Exception) {
            plugins.log(pluginId, "加入云端书籍失败：${e.message}")
            false
        }
    }

    /** 登录态变化后清掉该插件的首页分类与榜单缓存（含失败记录），让「官方关注」等依赖登录的列表重新请求。须在主线程调用。 */
    private fun invalidatePluginCaches(pluginId: String) {
        EpisodeCache.invalidatePlugin(pluginId)
        com.iduanju.jiebudiao.data.Catalog.invalidatePlugin(pluginId)
        com.iduanju.jiebudiao.ui.home.PluginEditorialCache.invalidate(pluginId)
        IdjApp.instance.plugins.log(pluginId, "登录状态变化，已刷新首页分类与榜单缓存")
    }

    private suspend fun clearCookies(pluginId: String, expected: Long) {
        withContext(Dispatchers.IO) {
            if (!restoring && generation(pluginId) == expected) IdjApp.instance.plugins.clearCookies(pluginId)
        }
        withContext(Dispatchers.Main.immediate) {
            if (!restoring && generation(pluginId) == expected) invalidatePluginCaches(pluginId)
        }
    }

    suspend fun logout(pluginId: String) {
        val ia = IdjApp.instance
        val expected = withContext(Dispatchers.Main.immediate) {
            if (restoring) return@withContext null
            onPluginDataCleared(pluginId)
            generation(pluginId)
        } ?: return
        try {
            withContext(Dispatchers.IO) {
                if (generation(pluginId) == expected && ia.plugins.hasCapability(pluginId, "accountLogout")) {
                    runCatching { ia.plugins.video(pluginId).callRaw("accountLogout", JSONObject(), 10.0) }
                }
            }
        } finally {
            withContext(NonCancellable) { clearCookies(pluginId, expected) }
        }
        if (generation(pluginId) != expected || restoring) return
        if (ia.plugins.manifest(pluginId)?.typeRaw == "music") {
            runCatching { ia.musicStore.syncCloudPlaylists() }
        }
    }

    companion object {
        private const val KEY_PROFILES = "stv.plugin.account.profiles"
        private const val REPORT_THROTTLE_MS = 30_000L
        private const val PULL_THROTTLE_MS = 120_000L
    }
}
