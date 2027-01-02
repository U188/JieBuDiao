package com.iduanju.jiebudiao.data

import android.content.Context
import android.util.Base64
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.audiobook.AudiobookLibraryState
import com.iduanju.jiebudiao.core.util.isAtomicWritePart
import com.iduanju.jiebudiao.core.cms.CMSCategory
import com.iduanju.jiebudiao.core.cms.CMSSite
import com.iduanju.jiebudiao.core.hls.HLSAdFilter
import com.iduanju.jiebudiao.core.novel.LegadoCookies
import com.iduanju.jiebudiao.core.novel.LegadoLogin
import com.iduanju.jiebudiao.core.novel.LegadoReplaceStore
import com.iduanju.jiebudiao.core.novel.NovelCache
import com.iduanju.jiebudiao.core.novel.NovelChapter
import com.iduanju.jiebudiao.core.novel.NovelHit
import com.iduanju.jiebudiao.core.plugin.DomainRule
import com.iduanju.jiebudiao.core.plugin.PluginBundle
import com.iduanju.jiebudiao.core.plugin.PluginSubscription
import com.iduanju.jiebudiao.core.sync.SyncV2Archive
import com.iduanju.jiebudiao.core.tvbox.LenientJson
import com.iduanju.jiebudiao.core.tvbox.RepoRecord
import com.iduanju.jiebudiao.core.tvbox.TVBoxState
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
import com.iduanju.jiebudiao.data.AppBackup.BackupException
import com.iduanju.jiebudiao.data.AppBackup.RemoteCarryover
import com.iduanju.jiebudiao.data.AppBackup.RestoreSummary

internal fun pythonBackupRequiredPaths(repoId: String, url: String, scripts: Set<String> = emptySet()): Set<String> {
    val configPattern = Regex("\\Aclan://localhost/python-[0-9a-f]{12}\\.json\\z")
    val idPattern = Regex("\\A[0-9a-f]{12}\\z")
    if (!idPattern.matches(repoId) || !configPattern.matches(url) || RepoRecord.id(url) != repoId) {
        throw BackupException("Python 配置备份失败：仓库记录 ID 或配置 URL 无效：$url")
    }
    return buildSet {
        add("local/${url.removePrefix("clan://localhost/")}")
        add("repos/$repoId.json")
        scripts.filter { Regex("\\Atvbpy-[0-9a-f]{64}\\.py\\z").matches(it) }
            .forEach { add("local/$it") }
    }
}

internal fun validatePythonBackupBudget(currentBytes: Int, requiredSizes: Collection<Int>) {
    val totalLimit = 24L shl 20
    if (currentBytes < 0 || currentBytes.toLong() > totalLimit) {
        throw BackupException("Python 配置备份失败：所需文件总大小超过 24 MiB")
    }
    if (requiredSizes.any { it > (4 shl 20) }) {
        throw BackupException("Python 配置备份失败：所需文件超过 4 MiB 单文件上限")
    }
    var total = currentBytes.toLong()
    for (size in requiredSizes) {
        if (size < 0 || size.toLong() > totalLimit - total) {
            throw BackupException("Python 配置备份失败：所需文件总大小超过 24 MiB")
        }
        total += size.toLong()
    }
}

internal fun fitsTvboxAttachmentBudget(currentBytes: Int, size: Long): Boolean =
    currentBytes >= 0 && size >= 0 && size <= (8L shl 20) &&
        currentBytes.toLong() <= (24L shl 20) - size

private fun readOptionalTvboxState(file: File, maxBytes: Int): ByteArray? = runCatching {
    val expectedSize = file.length()
    if (!file.isFile || expectedSize !in 0L..maxBytes.toLong()) return@runCatching null
    file.inputStream().use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var remaining = expectedSize.toInt()
        while (true) {
            val count = input.read(buffer, 0, minOf(buffer.size, remaining + 1))
            if (count < 0) break
            if (count > remaining) return@runCatching null
            output.write(buffer, 0, count)
            remaining -= count
        }
        if (remaining != 0) null else output.toByteArray()
    }
}.getOrNull()

internal fun collectPythonBackupFiles(root: File, paths: Set<String>, currentBytes: Int): Map<String, ByteArray> {
    val sources = paths.sorted().map { path ->
        val file = File(root, path)
        if (!file.isFile || file.length() > (4 shl 20)) {
            throw BackupException("Python 配置备份失败：缺少或无法读取 $path（单文件上限 4 MiB）")
        }
        Triple(path, file, file.length().toInt())
    }
    validatePythonBackupBudget(currentBytes, sources.map { it.third })
    return sources.associate { (path, file, expectedSize) ->
        val bytes = runCatching { file.readBytes() }.getOrElse {
            throw BackupException("Python 配置备份失败：无法读取 $path")
        }
        if (bytes.size != expectedSize) {
            throw BackupException("Python 配置备份失败：文件在备份期间发生变化：$path")
        }
        path to bytes
    }
}


/** 未压缩的归档 JSON；WebDAV 同步在上传前还要往里写删除记录（portable.configTombstones）。 */
internal suspend fun AppBackup.createBackupJsonImpl(
    ctx: Context,
    preserving: RemoteCarryover? = null,
    excludeSyncV2LargeFiles: Boolean = false,
    forDocOnly: Boolean = false,
): JSONObject {
    val app = IdjApp.instance
    if (!forDocOnly) withContext(Dispatchers.IO) {
        app.lxMusicStore
        app.musicFreeStore
    }
    val progress = withContext(Dispatchers.Main.immediate) {
        if (!forDocOnly) {
            app.musicStore.prepareLibrary()
            app.musicStore.flushForBackup()
        }
        NovelProgressStore.flushForBackup()
        app.library.flush()
        app.tvbox.flushForBackup()
        if (forDocOnly) null else {
            app.audiobookStore.flushForBackup()
            app.manga.flushForBackup()
            ProgressSnapshot(app)
        }
    }

    val pluginRevision = app.plugins.backupRevision()
    val portable = withContext(Dispatchers.Main.immediate) { buildPortable(ctx, app, forDocOnly) }
    return withContext(Dispatchers.IO) {
        val progressPrefs = progress?.encode(portable).orEmpty()
        val ver = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "1.6"
        val root = JSONObject()
        root.put("magic", MAGIC_STRING)
        root.put("version", 1)
        // Swift JSONDecoder default Date decoding expects seconds since 2001-01-01 (Apple reference date).
        root.put("createdAt", System.currentTimeMillis() / 1000.0 - 978307200.0)
        root.put("appVersion", ver)
        root.put("portable", portable)
        preserving?.defaultsPlistBase64?.takeIf { it.isNotEmpty() }?.let { root.put("defaultsPlistBase64", it) }
        preserving?.pluginsIndexBase64?.takeIf { it.isNotEmpty() }?.let { root.put("pluginsIndexBase64", it) }

        // 1. Android SharedPreferences lossless snapshot (strictly excluding WebDAV & Hongguo web credentials).
        val prefsObj = exportAndroidPrefs(ctx, forDocOnly, progressPrefs)
        root.put("androidPrefsBase64", b64(prefsObj.toString().toByteArray(Charsets.UTF_8)))

        // 2. Installed plugin files (bundle.idjplugin, storage.json, plus peer unpacked files for cross-platform stability)
        val pluginFiles = JSONObject()
        if (!forDocOnly) {
            val pluginsRoot = File(ctx.filesDir, "plugins")
            val directories = if (pluginsRoot.exists()) pluginsRoot.listFiles() ?: throw BackupException("无法读取插件目录，备份未完成") else emptyArray()
            directories.filter { it.isDirectory && isSafeSingleName(it.name) }.sortedBy { it.name }.forEach { dir ->
                val filesMap = JSONObject()
                preserving?.extraPluginFiles?.get(dir.name)?.entries?.sortedBy { it.key }?.forEach { (k, v) ->
                    if (isSafeSingleName(k) && k != "plugin.log") filesMap.put(k, v)
                }
                val files = dir.listFiles() ?: throw BackupException("无法读取插件目录，备份未完成")
                files.filter { it.isFile && !it.isAtomicWritePart() && it.name != "plugin.log" && isSafeSingleName(it.name) }.sortedBy { it.name }.forEach { file ->
                    val required = file.name in setOf("bundle.idjplugin", "storage.json", "cookies.json")
                    if (file.length() > (4 shl 20)) {
                        if (required) throw BackupException("插件数据超过 4 MB，备份未完成")
                    } else {
                        runCatching { filesMap.put(file.name, b64(file.readBytes())) }.onFailure {
                            if (required) throw BackupException("无法读取插件数据，备份未完成")
                        }
                    }
                }
                if (filesMap.length() > 0) pluginFiles.put(dir.name, filesMap)
            }
        }
        if (pluginRevision !== app.plugins.backupRevision()) throw BackupException("备份期间插件发生变化，请重试")
        root.put("pluginFiles", pluginFiles)

        // 3. TVBox configs & local attachments (exact same layout keys as iOS: tvbox_store_v2.json, repos/*, local/*)
        val tvboxFiles = JSONObject()
        var tvboxBytes = 0
        val stateFile = File(ctx.filesDir, "tvbox_store_v2.json")
        val stateBytes = readOptionalTvboxState(stateFile, 4 shl 20)
        if (stateBytes == null && (forDocOnly || excludeSyncV2LargeFiles)) throw BackupException("TVBox 设置无法读取或超过 4 MiB，已停止同步")
        stateBytes?.let { bytes ->
            tvboxFiles.put("tvbox_store_v2.json", b64(bytes))
            tvboxBytes += bytes.size
        }
        val pythonConfigPattern = Regex("\\Apython-[0-9a-f]{12}\\.json\\z")
        val pythonScriptPattern = Regex("\\Atvbpy-[0-9a-f]{64}\\.py\\z")
        fun pythonScripts(value: Any?): Set<String> = when (value) {
            is JSONObject -> buildSet {
                val keys = value.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val child = value.opt(key)
                    if (key == "api" && child is String && child.startsWith("clan://localhost/")) {
                        val name = child.removePrefix("clan://localhost/")
                        if (pythonScriptPattern.matches(name)) add(name)
                    }
                    addAll(pythonScripts(child))
                }
            }
            is JSONArray -> buildSet { for (i in 0 until value.length()) addAll(pythonScripts(value.opt(i))) }
            else -> emptySet()
        }
        val requiredPythonPaths = sortedSetOf<String>()
        if (!forDocOnly) {
            // Inspect up to 64 MiB for dependencies even though the archive limit is 4 MiB.
            // Optional legacy state stays best-effort; discovered Python bundles are strict.
            val parsedState = readOptionalTvboxState(stateFile, 64 shl 20)?.let { bytes ->
                runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            }
            val repos = parsedState?.optJSONArray("repos")
            val configPaths = sortedSetOf<String>()
            if (repos != null) for (i in 0 until repos.length()) {
                val record = repos.optJSONObject(i) ?: continue
                val id = record.optString("id")
                val url = record.optString("url")
                if (!url.startsWith("clan://localhost/")) continue
                val name = url.removePrefix("clan://localhost/")
                if (!name.startsWith("python-")) continue
                configPaths += pythonBackupRequiredPaths(id, url)
            }
            val configs = collectPythonBackupFiles(File(ctx.filesDir, "tvbox"), configPaths, tvboxBytes)
            val configBytes = configs.values.sumOf { it.size }
            requiredPythonPaths += configPaths
            for ((path, bytes) in configs) {
                    val json = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrElse {
                        throw BackupException("Python 配置备份失败：无法解析 $path")
                    }
                    pythonScripts(json).forEach { requiredPythonPaths += "local/$it" }
            }
            val scripts = collectPythonBackupFiles(File(ctx.filesDir, "tvbox"), requiredPythonPaths - configPaths, tvboxBytes + configBytes)
            for ((path, bytes) in configs + scripts) {
                tvboxFiles.put(path, b64(bytes))
                tvboxBytes += bytes.size
            }
            if (requiredPythonPaths.isNotEmpty() && !tvboxFiles.has("tvbox_store_v2.json")) {
                throw BackupException("Python 配置备份失败：tvbox_store_v2.json 缺失、无法读取或超过 4 MiB")
            }
        }
        if (!forDocOnly) {
            val tvboxRoot = File(ctx.filesDir, "tvbox")
            for (sub in listOf("repos", "local")) {
                val subDir = File(tvboxRoot, sub)
                subDir.listFiles()?.filter { it.isFile && isSafeSingleName(it.name) }?.sortedBy { it.name }?.forEach { f ->
                    val rel = "$sub/${f.name}"
                    if (excludeSyncV2LargeFiles && SyncV2Archive.isExcludedTvboxPath(rel)) return@forEach
                    if (pythonConfigPattern.matches(f.name) || pythonScriptPattern.matches(f.name) || tvboxFiles.has(rel)) return@forEach
                    val sz = f.length()
                    if (fitsTvboxAttachmentBudget(tvboxBytes, sz)) {
                        runCatching {
                            val bytes = f.readBytes()
                            if (fitsTvboxAttachmentBudget(tvboxBytes, bytes.size.toLong())) {
                                tvboxFiles.put(rel, b64(bytes))
                                tvboxBytes += bytes.size
                            }
                        }
                    }
                }
            }
        }
        root.put("tvboxFiles", tvboxFiles)

        // 4. Legado book sources (stored as JSON array in SharedPreferences "novel" -> "sources")
        val novelSp = ctx.getSharedPreferences("novel", Context.MODE_PRIVATE)
        val rawSources = novelSp.getString("sources", null)
        if (!rawSources.isNullOrBlank() && rawSources != "[]") {
            val bytes = rawSources.toByteArray(Charsets.UTF_8)
            if (bytes.size > (32 shl 20)) throw BackupException("书源超过 32 MiB，无法生成完整备份")
            root.put("legadoSourcesBase64", b64(bytes))
        }

        // 5. Local novel file + Android web novel shelf metadata (`novel-cache-v2/*/book.json`, skipping chapter bodies)
        val novelFiles = JSONObject()
        if (!forDocOnly) {
            var novelBytes = 0
            if (!excludeSyncV2LargeFiles) {
                val localTxt = File(ctx.filesDir, "novel-local.txt")
                if (localTxt.isFile) {
                    if (localTxt.length() > (12 shl 20)) throw BackupException("旧版本地小说超过 12 MB，请先打开小说书架完成迁移")
                    val bytes = localTxt.readBytes()
                    novelFiles.put("novel-local.txt", b64(bytes))
                    novelBytes += bytes.size
                }
            }
            val novelCache = app.novelCache
            for ((dirName, bookJsonFile) in novelCache.listBookJsonFiles()) {
                if (!isSafeSingleName(dirName)) continue
                val sz = bookJsonFile.length().toInt()
                if (sz <= (4 shl 20) && novelBytes + sz <= (24 shl 20)) {
                    runCatching {
                        val bytes = bookJsonFile.readBytes()
                        novelFiles.put("android-books/$dirName/book.json", b64(bytes))
                        novelBytes += bytes.size
                    }
                }
            }
            // Carry over iOS local novel files untouched when syncing cross-platform.
            preserving?.extraNovelFiles?.forEach { (rel, b64Data) ->
                if (!novelFiles.has(rel) && isSafeRelativePath(rel)) {
                    novelFiles.put(rel, b64Data)
                }
            }
        }
        root.put("novelFiles", novelFiles)

        root
    }
}
internal fun AppBackup.toPortableTrackJson(t: MusicTrack): JSONObject = JSONObject()
    .put("id", t.id)
    .put("source", t.source.id)
    .put("sourceTrackId", t.sourceTrackId)
    .put("title", t.title)
    .put("artist", t.artist)
    .put("album", t.album)
    .put("coverURL", t.coverURL)
    .put("durationSec", t.duration)
    .put("qualityLabel", t.qualityLabel)
    .put("entitlement", when (t.entitlement) {
        MusicEntitlement.PREVIEW -> "preview"
        else -> "full"
    })
    .apply {
        t.streamURL?.let { put("streamURL", it) }
        t.artistId?.let { put("artistId", it) }
        t.albumId?.let { put("albumId", it) }
        t.extraMeta?.get("pluginId")?.let { put("pluginId", it) }
        t.extraMeta?.get("extraHash")?.let { put("extraHash", it) }
    }

internal fun AppBackup.fromPortableTrackJson(o: JSONObject): MusicTrack {
    val ent = when (o.optString("entitlement").lowercase()) {
        "preview" -> MusicEntitlement.PREVIEW.name
        "full" -> MusicEntitlement.FULL.name
        else -> MusicEntitlement.UNKNOWN.name
    }
    val extra = LinkedHashMap<String, String>()
    o.optString("pluginId").takeIf { it.isNotBlank() && it != "null" }?.let { extra["pluginId"] = it }
    o.optString("extraHash").takeIf { it.isNotBlank() && it != "null" }?.let { extra["extraHash"] = it }
    return MusicTrack(
        id = o.optString("id"),
        title = o.optString("title"),
        artist = o.optString("artist"),
        album = o.optString("album"),
        coverURL = o.optString("coverURL"),
        duration = o.optDouble("durationSec", 0.0),
        sourceId = o.optString("source", MusicSourceKind.NETEASE.id).lowercase(),
        sourceTrackId = o.optString("sourceTrackId"),
        streamURL = o.optString("streamURL").takeIf { it.isNotBlank() && it != "null" },
        qualityLabel = o.optString("qualityLabel", "SQ").ifBlank { "SQ" },
        entitlementName = ent,
        extraMeta = extra.takeIf { it.isNotEmpty() },
        artistId = o.optString("artistId").takeIf { it.isNotBlank() && it != "null" },
        albumId = o.optString("albumId").takeIf { it.isNotBlank() && it != "null" },
    )
}

private suspend fun AppBackup.buildPortable(ctx: Context, app: IdjApp, forDocOnly: Boolean): JSONObject {
    val out = JSONObject()
    val plugins = app.plugins.plugins.toList()
    // MacCMS sites
    out.put("cmsSites", JSONArray(app.cms.sites.map { it.toJSON() }))

    // Plugin subscriptions
    out.put("pluginSubscriptions", JSONArray(app.plugins.subscriptions.map { it.toJSON() }))

    // Archive legacy channel records verbatim; Android no longer loads or displays channels.
    val legacyPrefs = ctx.getSharedPreferences("idj", Context.MODE_PRIVATE)
    val legacyChannels = legacyPrefs.getString(LegacyChannelPrefs.KEY, null)
        ?.let { raw -> runCatching { JSONArray(raw) }.getOrNull() }
    // Omit missing/corrupt legacy data; neither case is an instruction to clear peer data.
    legacyChannels?.let { out.put("tgChannels", it) }

    // Home ordering, folded sources & feature tab switches
    val st = app.settings
    // 排序、隐藏、别名、置顶为空时也导出空值：三方合并要靠它区分「全部取消」和「对端没导出」
    out.put("homePrefs", JSONObject().apply {
        put("homeOrder", JSONArray(st.homeOrder))
        put("homeOrderCustomized", st.homeOrderCustomized)
        put("homeHidden", JSONArray(st.homeHidden.sorted()))
        put("dismissedHomeGroups", JSONArray(st.dismissedHomeGroups))
        if (st.homeFolders.isNotEmpty()) {
            val fArr = JSONArray()
            for (f in st.homeFolders) {
                fArr.put(JSONObject()
                    .put("id", f.id)
                    .put("name", f.name)
                    .put("icon", f.icon)
                    .put("sourceKeys", JSONArray(f.sourceKeys))
                    .put("lastActiveKey", f.lastActiveKey ?: "")
                    .put("locked", f.locked)
                    .put("groupKey", f.groupKey ?: ""))
            }
            put("homeFolders", fArr)
        }
        val aObj = JSONObject()
        st.homeAliases.forEach { (k, v) -> aObj.put(k, v) }
        put("homeAliases", aObj)
        put("pinnedSearchSources", JSONArray(st.pinnedSearchSources))
        if (legacyPrefs.contains("stv.home.showChannels")) {
            put("showChannelsTab", legacyPrefs.getBoolean("stv.home.showChannels", true))
        }
        put("showMangaTab", st.showMangaTab)
        put("showNovelTab", st.showNovelTab)
        put("showMusicTab", st.showMusicTab)
        put("showTVBoxTab", st.showTVBoxTab)
        put("showSportsTab", st.showSportsTab)
        put("enableCMS", st.enableCMS)
    })

    out.put("adultUnlocked", app.cms.adultUnlocked)
    out.put("adStripEnabled", app.settings.adStripEnabled)
    if (forDocOnly) {
        out.put("music", JSONObject().put("preferLXSource", ctx.getSharedPreferences("idj_music_lx", Context.MODE_PRIVATE).getBoolean("prefer_lx", false)))
    } else {
        // Hongguo Web Account login state + cookies
        app.hgWebAccount.exportPortableAuthJson()?.let { out.put("hongguoAccount", it) }

        // Content filter word lists
        if (app.contentFilter.updatedAtMs > 0L) {
            out.put(
                "contentFilter",
                JSONObject()
                    .put("cjk", JSONArray(app.contentFilter.cjk))
                    .put("latin", JSONArray(app.contentFilter.latin))
                    .put("nonConsent", JSONArray(app.contentFilter.nonConsent))
                    .put("updatedAtMs", app.contentFilter.updatedAtMs),
            )
        }

        // Generic plugin login account profiles
        if (app.pluginAccounts.profiles.isNotEmpty()) {
            val accts = JSONObject()
            app.pluginAccounts.profiles.forEach { (pid, prof) ->
                accts.put(pid, JSONObject()
                    .put("id", prof.id)
                    .put("nickname", prof.nickname)
                    .put("avatarURL", prof.avatarUrl)
                    .put("subtitle", prof.subtitle))
            }
            out.put("pluginAccounts", accts)
        }
        addPortableLibrary(ctx, app, out)
    }
    withContext(Dispatchers.IO) { addPortablePlugins(ctx, out, plugins, forDocOnly) }
    return out
}

private fun AppBackup.addPortablePlugins(ctx: Context, out: JSONObject, plugins: List<PluginStore.Installed>, forDocOnly: Boolean) {
    // Portable plugin bundles (so iOS & Android can both install plugins seamlessly!)
    val pluginsRoot = File(ctx.filesDir, "plugins")
    val bundles = JSONArray()
    plugins.forEach { p ->
        val bundleFile = File(pluginsRoot, "${p.id}/bundle.idjplugin")
        if (!bundleFile.isFile || bundleFile.length() == 0L) throw BackupException("插件安装包缺失，无法生成完整备份")
        if (bundleFile.length() <= (2 shl 20)) {
            val text = bundleFile.readText()
            if (text.isBlank()) throw BackupException("插件安装包为空，无法生成完整备份")
            val storageFile = File(pluginsRoot, "${p.id}/storage.json")
            val storage = storageFile.takeIf { it.isFile && it.length() <= (512 shl 10) }?.readText()
            val cookiesFile = File(pluginsRoot, "${p.id}/cookies.json")
            val cookiesArr = if (forDocOnly) null else cookiesFile.takeIf { it.isFile && it.length() <= (512 shl 10) }?.let { f ->
                runCatching { JSONArray(f.readText()) }.getOrNull()
            }
            bundles.put(JSONObject()
                .put("id", p.id)
                .put("enabled", p.enabled)
                .put("origin", p.origin)
                .put("bundleText", text)
                .put("extraDomains", JSONArray(p.extraDomains))
                .apply {
                    if (storage != null) put("storageJson", storage)
                    if (cookiesArr != null && cookiesArr.length() > 0) put("cookies", cookiesArr)
                })
        }
    }
    out.put("pluginBundles", bundles)
}

private fun AppBackup.addPortableNovels(ctx: Context, out: JSONObject) {
    // Novels: shelf books + per-book reading progress + readTime + deletion tombstones
    val novelSp = ctx.getSharedPreferences("novel", Context.MODE_PRIVATE)
    val novelCache = IdjApp.instance.novelCache
    val savedBooks = runCatching { novelCache.books() }.getOrDefault(emptyList())
    val progMap = NovelProgressStore.readAll(novelSp)
    val lastObj = runCatching { JSONObject(novelSp.getString("last", "{}") ?: "{}") }.getOrDefault(JSONObject())
    val lastSrc = lastObj.optString("source")
    val lastUrl = lastObj.optString("url")
    val lastCh = lastObj.optInt("chapter", -1)

    val novelBooksArr = JSONArray()
    val novelProgArr = JSONArray()
    for (saved in savedBooks) {
        val cKey = "web|${saved.source}|${saved.book.url}"
        val pKey = "${saved.source}|${saved.book.url}"
        val cover = saved.details?.cover?.takeIf { it.isNotBlank() } ?: saved.book.cover
        val author = saved.details?.author?.takeIf { it.isNotBlank() } ?: saved.book.author
        val bJson = JSONObject()
            .put("key", cKey)
            .put("title", saved.book.name)
            .put("format", "web")
            .put("sourceURL", saved.source)
            .put("bookURL", saved.book.url)
            .put("tocURL", saved.book.url)
            .put("addedAtMs", saved.addedAt)
        if (author.isNotBlank()) bJson.put("author", author)
        if (cover.isNotBlank()) bJson.put("coverURL", cover)
        if (saved.chapters.isNotEmpty()) {
            val chArr = JSONArray()
            for (ch in saved.chapters) {
                chArr.put(JSONObject().put("title", ch.title).put("url", ch.url))
            }
            bJson.put("chapters", chArr)
        }
        novelBooksArr.put(bJson)

        val rec = progMap[pKey]
        val readTimeMs = novelSp.getLong("reader.time.$pKey", 0L)
        if (rec != null || (saved.source == lastSrc && saved.book.url == lastUrl && lastCh >= 0) || readTimeMs > 0L) {
            val ch = rec?.chapter ?: if (saved.source == lastSrc && saved.book.url == lastUrl && lastCh >= 0) lastCh else 0
            val off = rec?.offset ?: novelSp.getInt("reader.offset.$pKey.$ch", 0)
            val ts = rec?.updatedAt?.takeIf { it > 0L } ?: saved.addedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
            val chTitle = rec?.chapterTitle?.takeIf { it.isNotBlank() } ?: saved.chapters.getOrNull(ch)?.title.orEmpty()
            val pJson = JSONObject()
                .put("key", cKey)
                .put("chapter", ch)
                .put("offset", off)
                .put("updatedAtMs", ts)
            if (chTitle.isNotBlank()) pJson.put("chapterTitle", chTitle)
            if (readTimeMs > 0L) pJson.put("readTimeSec", readTimeMs / 1000.0)
            novelProgArr.put(pJson)
        }
    }
    out.put("novelBooks", novelBooksArr)
    out.put("novelProgress", novelProgArr)
    val delBooks = NovelProgressStore.readDeletedBooks(novelSp)
    out.put("novelMeta", JSONObject().put("deletedBooks", JSONObject().apply { delBooks.forEach { (k, v) -> put(k, v) } }))

    // Legado replace rules
    val replaceRules = LegadoReplaceStore.all()
    if (replaceRules.isNotEmpty()) {
        out.put("legadoReplaceRulesJson", LegadoReplaceStore.exportJson())
    }

    // Legado source login state + cookies
    val legadoStates = LegadoLogin.exportAuthStatesForSync()
    val legadoCookies = LegadoCookies.snapshotAll()
    if (legadoStates.isNotEmpty() || legadoCookies.isNotEmpty()) {
        val authObj = JSONObject()
        if (legadoStates.isNotEmpty()) {
            val stObj = JSONObject()
            for ((src, m) in legadoStates) {
                val sItem = JSONObject()
                m["loginInfo"]?.takeIf { it.isNotBlank() }?.let { sItem.put("loginInfo", it) }
                m["loginHeader"]?.takeIf { it.isNotBlank() }?.let { sItem.put("loginHeader", it) }
                m["webLogin"]?.takeIf { it.isNotBlank() }?.let { sItem.put("webLogin", it) }
                m["_updatedAtMs"]?.toLongOrNull()?.takeIf { it > 0L }?.let { sItem.put("updatedAtMs", it) }
                m["_loggedOutAtMs"]?.toLongOrNull()?.takeIf { it > 0L }?.let { sItem.put("loggedOutAtMs", it) }
                if (sItem.length() > 0) stObj.put(src, sItem)
            }
            if (stObj.length() > 0) authObj.put("states", stObj)
        }
        if (legadoCookies.isNotEmpty()) {
            val cArr = JSONArray()
            for (c in legadoCookies) {
                val co = JSONObject()
                    .put("name", c.name)
                    .put("value", c.value)
                    .put("domain", c.domain)
                    .put("path", c.path)
                    .put("secure", c.secure)
                c.expiresMs?.let { co.put("expiresMs", it) }
                cArr.put(co)
            }
            authObj.put("cookies", cArr)
        }
        out.put("legadoAuth", authObj)
    }
}

private class ProgressSnapshot(app: IdjApp) {
    private val audio = app.audiobookStore.backupSnapshot()
    private val favorites = app.manga.favorites.map { it.copy() }
    private val favoriteMeta = app.manga.favMeta()
    private val progress = app.manga.progress.toMap().values.map { it.copy(item = it.item.copy()) }
    private val progressMeta = app.manga.progressMeta()

    fun encode(portable: JSONObject): Map<String, Map<String, String>> {
        val items = JSONArray(favorites.map { it.json() })
        val added = favoriteMeta.toJSON()
        val recent = progress.sortedByDescending { it.at }
        val deleted = progressMeta.toJSON()
        portable.put("mangaFavorites", items).put("mangaFavMeta", added)
        portable.put("mangaProgress", JSONArray(recent.map { it.toJSON("updatedAtMs") })).put("mangaProgressMeta", deleted)
        return mapOf(
            AudiobookLibraryState.PREFS to audio.toPrefs(),
            "idj" to mapOf(
                "stv.manga.favorites" to items.toString(), "stv.manga.favMeta" to added.toString(),
                "stv.manga.progress" to JSONArray(recent.map { it.toJSON() }).toString(), "stv.manga.progressMeta" to deleted.toString(),
            ),
        )
    }
}

private suspend fun AppBackup.addPortableLibrary(ctx: Context, app: IdjApp, out: JSONObject) {
    val history = app.library.history.toList()
    val historyMeta = app.library.watchHistoryMeta()
    val favorites = app.library.favorites.toMap()
    val favMeta = app.library.favoritesMeta()
    val searches = app.library.searchHistory.toList()
    val searchMeta = app.library.searchHistoryMeta()
    val songs = app.musicStore.favorites
    val recents = app.musicStore.recents
    val playlists = app.musicStore.playlists
    val nas = app.musicStore.nasConfigs
    val sources = app.musicStore.sourcePrefs
    val syncMeta = app.musicStore.syncMeta
    val lxSources = app.lxMusicStore.sources
    val preferLX = app.lxMusicStore.preferLXSource
    val freePlugins = app.musicFreeStore.plugins
    val freeSubscriptions = app.musicFreeStore.subscriptions
    withContext(Dispatchers.IO) {
        // Progress + LWW deletion tombstones
        val progArr = JSONArray()
        history.forEach { p ->
            progArr.put(JSONObject()
                .put("sid", LibraryStore.normalizePortableSid(p.seriesId))
                .put("title", p.title)
                .put("cover", p.cover)
                .put("epIndex", p.episodeIndex)
                .put("ep", p.episodeNumber)
                .put("sec", p.seconds)
                .put("dur", p.duration)
                .put("updatedAtMs", p.updatedAt)
                .put("epTitle", p.episodeTitle)
                .put("epGroup", p.episodeGroup))
        }
        out.put("progress", progArr)
        out.put("progressMeta", historyMeta.toJSON())

        // Favorites + LWW deletion tombstones
        val favArr = JSONArray()
        favorites.forEach { (sid, v) ->
            favArr.put(JSONObject()
                .put("sid", LibraryStore.normalizePortableSid(sid))
                .put("title", v.first)
                .put("cover", v.second)
                .put("updatedAtMs", v.third))
        }
        out.put("favorites", favArr)
        out.put("favoritesMeta", favMeta.toJSON())

        // Search history + LWW deletion tombstones
        out.put("searchHistory", JSONArray(searches))
        out.put("searchHistoryMeta", searchMeta.toJSON())

        addPortableNovels(ctx, out)

        // Music (favorites, recents, playlists, NAS, account logins/cookies, LX custom sources)
        val musicObj = JSONObject()
        musicObj.put("favorites", JSONArray(songs.map(this@addPortableLibrary::toPortableTrackJson)))
        musicObj.put("recents", JSONArray(recents.map(this@addPortableLibrary::toPortableTrackJson)))
        musicObj.put("playlists", JSONArray(playlists.map { pl ->
            JSONObject()
                .put("id", pl.id)
                .put("name", pl.name)
                .put("subtitle", pl.subtitle)
                .put("createdAtMs", pl.createdAtMs)
                .put("coverURL", pl.coverURL)
                .put("tracks", JSONArray(pl.tracks.map(this@addPortableLibrary::toPortableTrackJson)))
        }))
        musicObj.put("nasConfigs", JSONArray(nas.map { n ->
            JSONObject()
                .put("id", n.id)
                .put("kind", n.kind.id)
                .put("name", n.name)
                .put("serverURL", n.serverURL)
                .put("username", n.username)
                .put("password", n.passwordOrToken)
                .put("enabled", n.enabled)
        }))
        musicObj.put("sources", JSONArray(sources.map { s ->
            JSONObject()
                .put("id", s.id)
                .put("kind", s.kind.id)
                .put("enabled", s.enabled)
                .apply {
                    s.customCookie?.takeIf { it.isNotBlank() }?.let { put("customCookie", it) }
                    s.accountNickname?.takeIf { it.isNotBlank() }?.let { put("accountNickname", it) }
                    s.accountAvatarURL?.takeIf { it.isNotBlank() }?.let { put("accountAvatarURL", it) }
                    syncMeta.sourceUpdatedAt[s.kind.id]?.takeIf { it > 0L }?.let { put("updatedAtMs", it) }
                    syncMeta.sourceLoggedOutAt[s.kind.id]?.takeIf { it > 0L }?.let { put("loggedOutAtMs", it) }
                }
        }))
        musicObj.put("syncMeta", runCatching { JSONObject(gson.toJson(syncMeta)) }.getOrDefault(JSONObject()))
        musicObj.put("lxSources", JSONArray(lxSources.map { item ->
            JSONObject()
                .put("id", item.id)
                .put("name", item.name)
                .put("description", item.description)
                .put("version", item.version)
                .put("author", item.author)
                .put("homepage", item.homepage)
                .apply { item.sourceURL?.let { put("sourceURL", it) } }
                .put("script", item.script)
                .put("enabled", item.enabled)
                .put("sources", JSONObject().apply {
                    item.sources.forEach { (pk, pl) ->
                        put(pk, JSONObject().put("name", pl.name).put("type", pl.type).put("actions", JSONArray(pl.actions)).put("qualitys", JSONArray(pl.qualitys)))
                    }
                })
                .put("addedAtMs", item.addedAt)
        }))
        musicObj.put("preferLXSource", preferLX)
        if (freePlugins.isNotEmpty()) {
            musicObj.put("musicFreePlugins", JSONArray(freePlugins.map { item ->
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("version", item.version)
                    .put("author", item.author)
                    .apply {
                        item.srcUrl?.let { put("srcUrl", it) }
                        item.sourceURL?.let { put("sourceURL", it) }
                    }
                    .put("script", item.script)
                    .put("enabled", item.enabled)
                    .put("capabilities", JSONArray(item.capabilities))
                    .put("supportedSearchType", JSONArray(item.supportedSearchType))
                    .put("addedAtMs", item.addedAt)
            }))
        }
        if (freeSubscriptions.isNotEmpty()) {
            musicObj.put("musicFreeSubscriptions", JSONArray(freeSubscriptions.map { sub ->
                JSONObject()
                    .put("id", sub.id)
                    .put("url", sub.url)
                    .put("name", sub.name)
                    .put("updatedAtMs", sub.updatedAt)
                    .put("pluginCount", sub.pluginCount)
            }))
        }
        out.put("music", musicObj)
    }
}

internal fun AppBackup.shouldBackupPrefKey(prefName: String, key: String): Boolean {
    // WebDAV credentials never leave device; Hongguo auth syncs cleanly via `portable.hongguoAccount`.
    if (key.startsWith("stv.hg.web.") || key.startsWith("hg.web.") || key.startsWith("stv.webdav.") || key.startsWith("webdav.")) return false
    // 设备 ID、引导页、更新检查、缓存等只属于本机，不导出也不导入
    if (SyncPrefKeys.isDeviceLocal(prefName, key)) return false
    // Legado sources are exported separately in `legadoSourcesBase64` to avoid duplicating multi-MB blobs.
    if (prefName == "novel" && key == "sources") return false
    return true
}

internal fun AppBackup.exportAndroidPrefs(
    ctx: Context,
    forDocOnly: Boolean = false,
    snapshot: Map<String, Map<String, String>> = emptyMap(),
): JSONObject {
    val out = JSONObject()
    for (name in BACKUP_PREFS) {
        val sp = ctx.getSharedPreferences(name, Context.MODE_PRIVATE)
        val entries = JSONObject()
        val all = snapshot[name]?.let { sp.all + it } ?: sp.all
        for (k in all.keys.sorted()) {
            if (forDocOnly && !SyncPrefKeys.isThreeWayScalar(name, k) && !SyncPrefKeys.isSportsFollow(name, k) &&
                !(name == "idj" && k == LegacyChannelPrefs.RULES)) continue
            val v = all[k]
            if (!shouldBackupPrefKey(name, k) || v == null) continue
            val entry = JSONObject()
            when (v) {
                is Boolean -> entry.put("t", "b").put("v", v)
                is Int -> entry.put("t", "i").put("v", v)
                is Long -> entry.put("t", "l").put("v", v)
                is Float -> entry.put("t", "f").put("v", v.toDouble())
                is String -> entry.put("t", "s").put("v", v)
                is Set<*> -> entry.put("t", "ss").put("v", JSONArray(v.filterIsInstance<String>().sorted()))
                else -> continue
            }
            entries.put(k, entry)
        }
        if (entries.length() > 0) out.put(name, entries)
    }
    return out
}
