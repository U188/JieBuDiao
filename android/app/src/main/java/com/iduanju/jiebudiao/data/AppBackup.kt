package com.iduanju.jiebudiao.data

import android.content.Context
import android.util.Base64
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.cms.CMSCategory
import com.iduanju.jiebudiao.core.cms.CMSSite
import com.iduanju.jiebudiao.core.hls.HLSAdFilter
import com.iduanju.jiebudiao.core.manga.MangaItem
import com.iduanju.jiebudiao.core.novel.LegadoCookies
import com.iduanju.jiebudiao.core.novel.LegadoLogin
import com.iduanju.jiebudiao.core.novel.LegadoReplaceStore
import com.iduanju.jiebudiao.core.novel.NovelChapter
import com.iduanju.jiebudiao.core.novel.NovelHit
import com.iduanju.jiebudiao.core.util.replaceAtomically
import com.iduanju.jiebudiao.core.plugin.DomainRule
import com.iduanju.jiebudiao.core.plugin.PluginBundle
import com.iduanju.jiebudiao.core.plugin.PluginSubscription
import com.iduanju.jiebudiao.core.sync.SyncDocument
import com.iduanju.jiebudiao.core.tvbox.LenientJson
import com.iduanju.jiebudiao.core.tvbox.TVBoxState
import com.iduanju.jiebudiao.manga.MangaStore
import com.iduanju.jiebudiao.music.LXDeclaredPlatform
import com.iduanju.jiebudiao.music.LXMusicSourceConfig
import com.iduanju.jiebudiao.music.MusicEntitlement
import com.iduanju.jiebudiao.music.MusicFreePluginConfig
import com.iduanju.jiebudiao.music.MusicFreeSubscription
import com.iduanju.jiebudiao.music.MusicNASConfig
import com.iduanju.jiebudiao.music.MusicPlaylist
import com.iduanju.jiebudiao.music.MusicSourceKind
import com.iduanju.jiebudiao.music.MusicSourcePref
import com.iduanju.jiebudiao.music.MusicStore
import com.iduanju.jiebudiao.music.MusicSyncMeta
import com.iduanju.jiebudiao.music.MusicTrack
import com.iduanju.jiebudiao.novel.NovelProgressStore
import com.iduanju.jiebudiao.plugin.PluginRestoreBatch
import com.iduanju.jiebudiao.novel.NovelSyncBus
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.home.BoardCache
import com.iduanju.jiebudiao.ui.home.HomeCacheRevision
import com.iduanju.jiebudiao.ui.home.HomeFingerprint
import com.iduanju.jiebudiao.ui.home.HomeStateSnapshot
import com.iduanju.jiebudiao.ui.home.PluginEditorialCache
import com.iduanju.jiebudiao.ui.home.applyRestore
import com.iduanju.jiebudiao.ui.home.homeRefreshGate
import com.iduanju.jiebudiao.ui.home.toFingerprint
import com.iduanju.jiebudiao.ui.profile.invalidateActorRanking
import com.iduanju.jiebudiao.ui.search.clearSearchHotCache
import com.google.gson.Gson
import com.google.gson.stream.JsonWriter
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import java.util.zip.ZipException
import java.util.zip.Deflater
import java.util.zip.Inflater


/**
 * Full-fidelity local backup & smart-merge restore (`.idjbackup`).
 *
 * Binary framing (`IDJB\x01` + raw deflate RFC 1951) and JSON schema are 100% compatible with iOS `AppBackup.swift`,
 * including the `portable` cross-platform payload so iOS <-> Android WebDAV sync merges watch progress, favorites,
 * installed plugins, subscriptions, MacCMS sites, TVBox configs, Legado book sources and manga seamlessly.
 * Legacy channel records are retained only as inert archive data for peer platforms.
 */
object AppBackup {
    internal val operations = Mutex()
    private const val LOCAL_BOOKS = "androidLocalNovels"
    private const val MAX_JSON_BYTES = 96 shl 20
    const val FILE_EXTENSION = "idjbackup"
    const val MAGIC_STRING = "idjbackup-v1"
    private val BINARY_HEADER = byteArrayOf(0x49, 0x44, 0x4A, 0x42, 0x01) // "IDJB" + v1

    data class RestoreSummary(
        val plugins: Int = 0,
        val cmsSites: Int = 0,
        val favorites: Int = 0,
        val history: Int = 0,
        val bookSources: Int = 0,
        val books: Int = 0,
        /** 本次真正从云端拉下来的观看进度（远端比本地新或本地没有），电视端「最近一次从云端合并」用它接着看。 */
        val pulled: List<WatchProgress> = emptyList(),
    ) {
        val toastText: String
            get() {
                val parts = ArrayList<String>()
                if (plugins > 0) parts += "插件 $plugins 个"
                if (cmsSites > 0) parts += "采集站 $cmsSites 个"
                if (favorites > 0) parts += "收藏 $favorites 部"
                if (history > 0) parts += "历史 $history 条"
                if (bookSources > 0) parts += "书源 $bookSources 个"
                if (books > 0) parts += "书籍 $books 本"
                return if (parts.isEmpty()) "已恢复备份设置" else "已恢复：" + parts.joinToString(" · ")
            }
    }

    /** Peer-platform (iOS) native blobs preserved across mixed-OS WebDAV two-way syncs. */
    data class RemoteCarryover(
        val defaultsPlistBase64: String? = null,
        val pluginsIndexBase64: String? = null,
        val extraNovelFiles: Map<String, String> = emptyMap(),
        val extraPluginFiles: Map<String, Map<String, String>> = emptyMap(),
    )

    fun extractCarryover(rawData: ByteArray): RemoteCarryover? = runCatching {
        val obj = parseArchive(rawData)
        val plist = obj.optString("defaultsPlistBase64", "").takeIf { it.isNotEmpty() }
        val pluginsIndex = obj.optString("pluginsIndexBase64", "").takeIf { it.isNotEmpty() }
        val extraNovels = LinkedHashMap<String, String>()
        obj.optJSONObject("novelFiles")?.let { nf ->
            nf.keys().forEach { k ->
                if (isSafeRelativePath(k) && k != "novel-local.txt" && !k.startsWith("android-books/")) {
                    val v = nf.optString(k, "")
                    if (v.isNotEmpty()) extraNovels[k] = v
                }
            }
        }
        val extraPlugins = LinkedHashMap<String, Map<String, String>>()
        obj.optJSONObject("pluginFiles")?.let { pf ->
            pf.keys().forEach { dir ->
                if (!isSafeSingleName(dir)) return@forEach
                val filesObj = pf.optJSONObject(dir) ?: return@forEach
                val fileMap = LinkedHashMap<String, String>()
                filesObj.keys().forEach { name ->
                    if (isSafeSingleName(name)) {
                        val v = filesObj.optString(name, "")
                        if (v.isNotEmpty()) fileMap[name] = v
                    }
                }
                if (fileMap.isNotEmpty()) extraPlugins[dir] = fileMap
            }
        }
        RemoteCarryover(
            defaultsPlistBase64 = plist,
            pluginsIndexBase64 = pluginsIndex,
            extraNovelFiles = extraNovels,
            extraPluginFiles = extraPlugins,
        )
    }.getOrNull()

    internal val gson = Gson()

    class BackupException(message: String) : Exception(message)

    fun isBackupData(data: ByteArray): Boolean {
        if (data.size >= BINARY_HEADER.size && BINARY_HEADER.indices.all { data[it] == BINARY_HEADER[it] }) return true
        if (data.isNotEmpty() && data[0] == '{'.code.toByte()) {
            val head = String(data, 0, minOf(data.size, 320), Charsets.UTF_8)
            return head.contains("\"$MAGIC_STRING\"")
        }
        return false
    }

    internal val BACKUP_PREFS = listOf("idj", "library", "novel", "danmaku", "player", "stv_music_fx_v1", "idj_player_prefs", "idj_audiobook", "idj_sports")

    suspend fun createBackupData(ctx: Context, preserving: RemoteCarryover? = null): ByteArray = operations.withLock {
        val root = createBackupJson(ctx, preserving)
        withContext(Dispatchers.IO) {
            val books = IdjApp.instance.localBooks.backupBooks()
            if (books.length() > 0) root.put(LOCAL_BOOKS, books)
            encodeArchive(root)
        }
    }

    suspend fun restoreFile(ctx: Context, uri: android.net.Uri): RestoreSummary = restoreLocal(ctx) {
        readArchive { ctx.contentResolver.openInputStream(uri) ?: throw BackupException("无法读取备份文件") }
    }

    internal suspend fun createBackupJson(
        ctx: Context,
        preserving: RemoteCarryover? = null,
        excludeSyncV2LargeFiles: Boolean = false,
        forDocOnly: Boolean = false,
    ): JSONObject = createBackupJsonImpl(ctx, preserving, excludeSyncV2LargeFiles, forDocOnly)

    suspend fun restore(ctx: Context, rawData: ByteArray): RestoreSummary = restoreLocal(ctx) { parseArchive(rawData) }

    private suspend fun restoreLocal(ctx: Context, parse: () -> JSONObject): RestoreSummary = operations.withLock {
        restore(ctx, withContext(Dispatchers.IO) { parse() })
    }

    internal fun parseArchive(rawData: ByteArray): JSONObject = readArchive { rawData.inputStream() }

    internal suspend fun restore(ctx: Context, parsed: JSONObject, local: SyncDocument? = null, merged: SyncDocument? = null): RestoreSummary {
        val accounts = IdjApp.instance.pluginAccounts
        val plugins = PluginRestoreBatch(ctx.filesDir)
        try {
            withContext(Dispatchers.Main.immediate) { accounts.beginRestore() }
            val preferences = withContext(Dispatchers.IO) {
                PluginRestoreBatch.recover(ctx.filesDir, ctx.getSharedPreferences("idj", Context.MODE_PRIVATE))
                preparePluginRestore(ctx, parsed, plugins)
            }
            currentCoroutineContext().ensureActive()
            return withContext(NonCancellable) {
                val removedPlugins = if (local != null && merged != null) {
                    ConfigLocalApplier.apply(ctx, local, merged)
                } else {
                    if (parsed.has(LOCAL_BOOKS)) {
                        withContext(Dispatchers.IO) { IdjApp.instance.localBooks.restoreBooks(parsed.getJSONArray(LOCAL_BOOKS)) }
                        parsed.remove(LOCAL_BOOKS)
                    }
                    emptySet()
                }
                restoreImpl(ctx, parsed, local, preferences, plugins, removedPlugins)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: org.json.JSONException) {
            throw BackupException("备份数据格式错误，本机可能仅应用了部分内容")
        } catch (failure: Exception) {
            throw BackupException("本机可能仅应用了部分内容，请重试：${failure.message.orEmpty()}")
        } finally {
            withContext(NonCancellable) {
                withContext(Dispatchers.Main.immediate) { accounts.endRestore() }
                withContext(Dispatchers.IO) { plugins.discardStaging() }
            }
        }
    }

    internal fun encodeArchive(root: JSONObject): ByteArray {
        val output = ByteArrayOutputStream()
        output.write(BINARY_HEADER)
        val compressor = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        try {
            val stream = object : DeflaterOutputStream(output, compressor, 8192) {
                private var remaining = MAX_JSON_BYTES
                override fun write(bytes: ByteArray, offset: Int, length: Int) {
                    if (length > remaining) throw BackupException("备份内容超过 96 MB，无法生成可恢复的备份")
                    remaining -= length
                    super.write(bytes, offset, length)
                }
            }
            JsonWriter(stream.bufferedWriter()).use { writeJson(it, root) }
            return output.toByteArray()
        } finally {
            compressor.end()
        }
    }

    private fun writeJson(writer: JsonWriter, value: Any?) {
        when (value) {
            null, JSONObject.NULL -> writer.nullValue()
            is JSONObject -> {
                writer.beginObject()
                value.keys().forEach { key -> writeJson(writer.name(key), value.get(key)) }
                writer.endObject()
            }
            is JSONArray -> {
                writer.beginArray()
                for (index in 0 until value.length()) writeJson(writer, value.get(index))
                writer.endArray()
            }
            is Boolean -> writer.value(value)
            is Number -> writer.value(value)
            else -> writer.value(value.toString())
        }
    }

    private fun readArchive(open: () -> InputStream): JSONObject {
        fun decode(rawDeflate: Boolean): String = open().buffered().use { source ->
            source.mark(BINARY_HEADER.size)
            val binary = BINARY_HEADER.all { source.read() == it.toInt() }
            if (!binary) source.reset()
            val inflater = if (binary) Inflater(rawDeflate) else null
            try {
                val input = if (inflater == null) source else InflaterInputStream(object : FilterInputStream(source) {
                    private var remaining = (128 shl 20) - BINARY_HEADER.size
                    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                        val count = super.read(bytes, offset, minOf(remaining + 1, length))
                        if (count > remaining) throw BackupException("备份文件过大（超过 128 MB）")
                        if (count > 0) remaining -= count
                        return count
                    }
                }, inflater, 8192)
                val output = ByteArrayOutputStream(64 * 1024)
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > MAX_JSON_BYTES) throw BackupException("备份内容超过 96 MB")
                    if (output.size() == 0 && buffer[0] != '{'.code.toByte()) {
                        if (binary) throw ZipException("无效的备份内容")
                        throw BackupException("不是有效的 i短剧 备份文件（.idjbackup）")
                    }
                    output.write(buffer, 0, count)
                }
                if (inflater != null && !inflater.finished()) throw ZipException("备份内容不完整")
                output.toString("UTF-8")
            } finally {
                inflater?.end()
            }
        }
        val root = try {
            val json = try { decode(true) } catch (_: ZipException) { decode(false) }
            JSONObject(json)
        } catch (error: BackupException) {
            throw error
        } catch (_: Exception) {
            throw BackupException("备份文件已损坏或版本不受支持")
        }
        if (root.optString("magic") != MAGIC_STRING) throw BackupException("不是有效的 i短剧 备份文件（.idjbackup）")
        return root
    }

    internal fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    internal fun unb64(s: String): ByteArray = Base64.decode(s, Base64.DEFAULT)

    internal fun writeAtomic(dest: File, bytes: ByteArray) {
        dest.replaceAtomically { it.writeBytes(bytes) }
    }

    internal fun isSafeSingleName(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." && !name.contains('/') && !name.contains('\\') && !name.contains('\u0000')

    internal fun isSafeRelativePath(rel: String): Boolean {
        val parts = rel.split('/')
        return parts.isNotEmpty() && parts.all { isSafeSingleName(it) }
    }
}
