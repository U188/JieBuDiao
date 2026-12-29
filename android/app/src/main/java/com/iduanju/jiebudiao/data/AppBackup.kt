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
import com.iduanju.jiebudiao.core.novel.NovelCache
import com.iduanju.jiebudiao.core.novel.NovelChapter
import com.iduanju.jiebudiao.core.novel.NovelHit
import com.iduanju.jiebudiao.core.plugin.DomainRule
import com.iduanju.jiebudiao.core.plugin.PluginBundle
import com.iduanju.jiebudiao.core.plugin.PluginSubscription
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
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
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
        val obj = JSONObject(String(decodeArchive(rawData), Charsets.UTF_8))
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

    suspend fun createBackupData(ctx: Context, preserving: RemoteCarryover? = null): ByteArray {
        val root = createBackupJson(ctx, preserving)
        return withContext(Dispatchers.IO) {
            val bytes = root.toString().toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_JSON_BYTES) throw BackupException("备份内容超过 96 MB，无法生成可恢复的备份")
            encodeArchive(bytes)
        }
    }

    suspend fun restoreFile(ctx: Context, uri: android.net.Uri): RestoreSummary {
        val bytes = withContext(Dispatchers.IO) {
            ctx.contentResolver.openInputStream(uri)?.use { stream ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > (128 shl 20)) throw BackupException("备份文件过大（超过 128 MB）")
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: throw BackupException("无法读取备份文件")
        }
        return restore(ctx, bytes)
    }

    internal suspend fun createBackupJson(
        ctx: Context,
        preserving: RemoteCarryover? = null,
        excludeSyncV2LargeFiles: Boolean = false,
        forDocOnly: Boolean = false,
    ): JSONObject = createBackupJsonImpl(ctx, preserving, excludeSyncV2LargeFiles, forDocOnly)

    suspend fun restore(ctx: Context, rawData: ByteArray): RestoreSummary {
        val parsed = withContext(Dispatchers.IO) { parseArchive(rawData) }
        return restore(ctx, parsed)
    }

    internal fun parseArchive(rawData: ByteArray): JSONObject {
        if (!isBackupData(rawData)) throw BackupException("不是有效的 i短剧 备份文件（.idjbackup）")
        val obj = runCatching { JSONObject(String(decodeArchive(rawData), Charsets.UTF_8)) }.getOrNull()
            ?: throw BackupException("备份文件已损坏或版本不受支持")
        if (obj.optString("magic") != MAGIC_STRING) throw BackupException("不是有效的 i短剧 备份文件（.idjbackup）")
        return obj
    }

    internal suspend fun restore(ctx: Context, parsed: JSONObject): RestoreSummary =
        restoreImpl(ctx, parsed)

    // ── Compression & Wire Framing (100% compatible with Apple NSData .zlib = raw deflate) ─────────────

    internal fun encodeArchive(jsonBytes: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true) // nowrap = true -> RFC 1951 raw deflate (matches iOS)
        return try {
            deflater.setInput(jsonBytes)
            deflater.finish()
            val out = ByteArrayOutputStream(jsonBytes.size / 2 + 16)
            out.write(BINARY_HEADER)
            val buf = ByteArray(8192)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } catch (_: Exception) {
            jsonBytes
        } finally {
            deflater.end()
        }
    }

    internal fun decodeArchive(raw: ByteArray): ByteArray {
        if (raw.size >= BINARY_HEADER.size && BINARY_HEADER.indices.all { raw[it] == BINARY_HEADER[it] }) {
            val payload = raw.copyOfRange(BINARY_HEADER.size, raw.size)
            // First try raw deflate (nowrap = true, iOS NSData .zlib), then fallback to standard zlib header.
            return inflate(payload, nowrap = true) ?: inflate(payload, nowrap = false)
                ?: throw BackupException("备份文件已损坏或版本不受支持")
        }
        return raw
    }

    private fun inflate(payload: ByteArray, nowrap: Boolean): ByteArray? {
        val inflater = Inflater(nowrap)
        return try {
            inflater.setInput(payload)
            val out = ByteArrayOutputStream(payload.size * 2)
            val buf = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n <= 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    out.write(buf, 0, n)
                }
                if (out.size() > MAX_JSON_BYTES) return null
            }
            val bytes = out.toByteArray()
            bytes.takeIf { it.isNotEmpty() && it[0] == '{'.code.toByte() }
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    internal fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
    internal fun unb64(s: String): ByteArray = Base64.decode(s, Base64.DEFAULT)

    internal fun writeAtomic(dest: File, bytes: ByteArray) {
        dest.parentFile?.mkdirs()
        val tmp = File(dest.path + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(dest)) { dest.delete(); tmp.renameTo(dest) }
    }

    internal fun isSafeSingleName(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." && !name.contains('/') && !name.contains('\\') && !name.contains('\u0000')

    internal fun isSafeRelativePath(rel: String): Boolean {
        val parts = rel.split('/')
        return parts.isNotEmpty() && parts.all { isSafeSingleName(it) }
    }
}
