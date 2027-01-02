package com.iduanju.jiebudiao.plugin

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import com.iduanju.jiebudiao.core.plugin.*
import com.iduanju.jiebudiao.data.AppBackup.BackupException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Installed idj1 plugins (iOS PluginStore): files/plugins/<id>/{bundle.idjplugin,storage.json}; index in prefs. */
class PluginStore(private val ctx: Context,
    // Injectable only as an app-code dependency for deterministic native storage tests.
    // Production callers keep the capped downloader below (any http/https address).
    private val subscriptionLoader: (String) -> String = { download(it) }
) {
    data class Installed(
        val id: String,
        val name: String,
        val type: String,
        val adult: Boolean,
        val version: String,
        val enabled: Boolean,
        val origin: String,
        val extraDomains: List<String> = emptyList(),
        /** Manifest capabilities; null for records persisted before this field existed (unknown, not empty). */
        val capabilities: List<String>? = null,
        /** `sha256-<base64>` of the entry script at install time; null for records persisted before this field existed. */
        val entryHash: String? = null,
        /** Normalized manifest `homeGroup` declaration; null for undeclared/legacy records. */
        val homeGroupKey: String? = null,
        val homeGroupLabel: String? = null,
    ) {
        internal val indexJson by lazy { toJSON().toString() }

        fun toJSON() = JSONObject()
            .put("id", id)
            .put("name", name)
            .put("type", type)
            .put("adult", adult)
            .put("version", version)
            .put("enabled", enabled)
            .put("origin", origin)
            .apply {
                if (extraDomains.isNotEmpty()) put("extraDomains", JSONArray(extraDomains))
                capabilities?.let { put("capabilities", JSONArray(it)) }
                entryHash?.let { put("entryHash", it) }
                homeGroupKey?.let { put("homeGroupKey", it) }
                homeGroupLabel?.let { put("homeGroupLabel", it) }
            }
        companion object {
            fun of(o: JSONObject): Installed {
                val arr = o.optJSONArray("extraDomains")
                val extra = if (arr != null) {
                    (0 until arr.length()).mapNotNull { idx ->
                        DomainRule.parse(arr.optString(idx))?.text
                    }.distinct()
                } else emptyList()
                // Legacy records may carry a grantedEndpoints array from the removed
                // endpoint-authorization pipeline; it is ignored on upgrade.
                val capsArr = o.optJSONArray("capabilities")
                return Installed(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    type = o.optString("type"),
                    adult = o.optBoolean("adult"),
                    version = o.optString("version"),
                    enabled = o.optBoolean("enabled", true),
                    origin = o.optString("origin"),
                    extraDomains = extra,
                    capabilities = capsArr?.let { a ->
                        (0 until a.length()).mapNotNull { idx -> a.optString(idx).takeIf { it.isNotEmpty() } }
                    },
                    entryHash = o.optString("entryHash").takeIf { it.startsWith("sha256-") },
                    homeGroupKey = o.optString("homeGroupKey").takeIf { it.isNotEmpty() },
                    homeGroupLabel = o.optString("homeGroupLabel").takeIf { it.isNotEmpty() },
                )
            }
        }
    }

    private val sp = ctx.getSharedPreferences("idj", Context.MODE_PRIVATE)
    private val subscriptionRefreshRunning = SubscriptionRefreshMutex()
    private val settingsStore = PluginSettingsStore(sp)
    private val root = File(ctx.filesDir, "plugins")
    private val removedRoot = File(ctx.filesDir, "removed-plugins")
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    val plugins = mutableStateListOf<Installed>()
    private class RuntimeSlot {
        var starting: PluginHost? = null
        var video: PluginVideo? = null
        var sports: PluginSports? = null
    }
    private val live = HashMap<String, RuntimeSlot>()
    private val signingIn = mutableSetOf<String>()
    @Volatile private var reduced = false
    private val clearing = HashSet<String>()
    private val indexWriter = Any()
    @Volatile private var stableIndex: Any? = Any()
    private var pendingToggles: MutableMap<String, Boolean>? = null
    private val comics = mutableStateMapOf<String, PluginComic>()
    private data class Metadata(val manifest: PluginManifest, val entryHash: String, val capabilities: Set<String>) {
        fun matches(record: Installed) = manifest.id == record.id && manifest.version == record.version &&
            (record.entryHash == null || entryHash == record.entryHash)
    }
    private val metadata = mutableStateMapOf<String, Metadata>()
    private val extraDomainsCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val hashScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Entry-script hash of an installed plugin. Records installed before entryHash existed are
     * backfilled once on IO at startup (see init); this getter never does file IO on the caller thread.
     */
    fun installedEntryHash(id: String): String? = plugins.firstOrNull { it.id == id }?.entryHash

    private fun cached(plugin: Installed) = metadata[plugin.id]?.takeIf { it.matches(plugin) }

    internal fun cachedManifest(plugin: Installed): PluginManifest? = cached(plugin)?.manifest

    internal suspend fun loadManifest(plugin: Installed): PluginManifest? {
        cachedManifest(plugin)?.let { return it }
        val loaded = kotlinx.coroutines.withContext(Dispatchers.IO) { readMetadata(plugin.id) } ?: return null
        return publish(plugin, loaded)?.manifest
    }

    private fun backfillEntryHashes() {
        val missing = plugins.filter { it.entryHash == null || (it.type == "music" && it.id !in metadata) }
        if (missing.isEmpty()) return
        hashScope.launch {
            val hashes = missing.mapNotNull { record ->
                readMetadata(record.id)?.let { record to it }
            }
            onMainSync {
                if (pendingToggles != null) return@onMainSync
                var changed = false
                synchronized(live) {
                    for ((record, candidate) in hashes) {
                        val current = publish(record, candidate) ?: continue
                        if (record.entryHash != null) continue
                        val index = plugins.indexOfFirst { it === record }
                        plugins[index] = record.copy(entryHash = current.entryHash)
                        changed = true
                    }
                }
                if (changed) save()
            }
        }
    }
    val logs = HashMap<String, ArrayDeque<String>>()

    init {
        runCatching { PluginRestoreBatch.recover(ctx.filesDir, sp) }
            .onFailure { android.util.Log.w("PluginStore", "上次插件恢复尚未完成") }
        try {
            val records = JSONArray(sp.getString(KEY, "[]"))
            for (index in 0 until records.length()) plugins.add(Installed.of(records.getJSONObject(index)))
            recoverRemovals()
        } catch (_: Exception) {}
        plugins.forEach { extraDomainsCache[it.id] = it.extraDomains; refreshComic(it) }
        backfillEntryHashes()
    }

    private fun recoverRemovals() {
        val batches = removedRoot.listFiles() ?: return
        val indexed = plugins.mapTo(hashSetOf()) { it.id }
        for (batch in batches) {
            if (batch.name.startsWith("batch-")) {
                val entries = batch.listFiles() ?: continue
                var retained = false
                for (entry in entries) {
                    if (entry.name !in indexed) continue
                    val target = File(root, entry.name)
                    if (!target.exists() && !entry.renameTo(target)) retained = true
                }
                if (retained) continue
            }
            hashScope.launch { batch.deleteRecursively() }
        }
    }

    private fun onMainSync(block: () -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) { block(); return }
        val latch = java.util.concurrent.CountDownLatch(1)
        var err: Throwable? = null
        mainHandler.post { try { block() } catch (t: Throwable) { err = t } finally { latch.countDown() } }
        var interrupted = false
        while (latch.count > 0) {
            try { latch.await() } catch (_: InterruptedException) { interrupted = true }
        }
        if (interrupted) Thread.currentThread().interrupt()
        err?.let { throw it }
    }

    private fun indexEditor(records: List<Installed>) =
        sp.edit().putString(KEY, records.joinToString(",", "[", "]") { it.indexJson })

    internal fun backupRevision(): Any = stableIndex ?: throw BackupException("插件正在更新，请稍后重试备份")

    private fun save() {
        indexEditor(plugins).apply()
        stableIndex = Any()
    }

    /** Cached manifest loaded from disk (never blocks QuickJS). */
    fun manifest(id: String): PluginManifest? = metadataFor(id)?.manifest

    private fun readBundle(id: String, slot: RuntimeSlot? = null): PluginBundle {
        val input = synchronized(live) {
            if (id in clearing || (slot != null && live[id] !== slot)) {
                throw PluginException("E_INTERNAL", "插件正在更新，请稍后重试")
            }
            File(root, "$id/bundle.idjplugin").takeIf { it.isFile }?.inputStream()
                ?: throw PluginException("E_INTERNAL", "插件文件不存在")
        }
        return PluginBundle.parse(input.bufferedReader().use { it.readText() })
    }

    private fun readMetadata(id: String): Metadata? = runCatching { describe(readBundle(id)) }.getOrNull()

    private fun metadataFor(id: String): Metadata? {
        val record = plugins.firstOrNull { it.id == id } ?: return null
        return cached(record) ?: readMetadata(id)?.let { publish(record, it) }
    }

    private fun publish(record: Installed, candidate: Metadata): Metadata? = synchronized(live) {
        if (record.id in clearing || plugins.none { it === record } || !candidate.matches(record)) return@synchronized null
        cached(record) ?: candidate.also { metadata[record.id] = it }
    }

    /** Static capability check (manifest.capabilities or source export) — never blocks QuickJS on the main thread. */
    fun hasCapability(id: String, cap: String): Boolean = cap in metadataFor(id)?.capabilities.orEmpty()

    fun hasDanmakuCapability(id: String): Boolean = hasCapability(id, "danmaku")

    internal fun knownCapability(plugin: Installed, cap: String): Boolean =
        cached(plugin)?.capabilities?.contains(cap) ?: (cap in plugin.capabilities.orEmpty())

    internal fun knownCapability(id: String, cap: String): Boolean =
        plugins.firstOrNull { it.id == id }?.let { knownCapability(it, cap) } == true

    fun videoPlugins(adultUnlocked: Boolean, capability: String? = null): List<Installed> =
        visible(adultUnlocked).filter {
            (it.type == "video" || it.type == "shortdrama") && (capability == null || hasCapability(it.id, capability))
        }

    fun musicPlugins(capability: String? = null): List<Installed> =
        plugins.filter {
            it.enabled && it.type == "music" && (capability == null || hasCapability(it.id, capability))
        }

    private fun describe(bundle: PluginBundle) = Metadata(
        bundle.manifest, PluginManifest.fileHash(bundle.source.toByteArray(Charsets.UTF_8)), buildStaticCaps(bundle),
    )

    private fun buildStaticCaps(b: PluginBundle): Set<String> {
        val out = HashSet<String>(b.manifest.capabilities)
        for ((name, pattern) in OPTIONAL_EXPORT_PATTERNS) {
            if (name !in out && name in b.source && pattern.containsMatchIn(b.source)) out.add(name)
        }
        return out
    }

    private fun detach(id: String? = null) {
        val removed = synchronized(live) {
            if (id == null) live.values.toList().also { live.clear() } else listOfNotNull(live.remove(id))
        }
        for (slot in removed) {
            slot.starting?.retire()
            for (instance in listOfNotNull(slot.video?.inst, slot.sports?.inst)) {
                instance.retire()
            }
        }
    }

    private inline fun <Result> changeFiles(ids: Set<String>, action: () -> Result): Result {
        synchronized(live) {
            check(ids.none { it in clearing }) { "插件正在更新，请稍后重试" }
            clearing.addAll(ids)
        }
        return try {
            action()
        } finally {
            synchronized(live) { clearing.removeAll(ids) }
        }
    }

    private fun <Result> changeIndex(ids: Set<String>, action: () -> Result): Result =
        changeFiles(ids) { writeIndex(action) }

    private fun <Result> writeIndex(action: () -> Result): Result = synchronized(indexWriter) {
        val toggles = mutableMapOf<String, Boolean>()
        onMainSync {
            stableIndex = null
            pendingToggles = toggles
        }
        try {
            PluginRestoreBatch.recover(ctx.filesDir, sp, discardStaging = false)
            action()
        } finally {
            onMainSync {
                pendingToggles = null
                stableIndex = Any()
                toggles.forEach { (id, enabled) -> setEnabled(id, enabled) }
                backfillEntryHashes()
            }
        }
    }

    internal fun publishRestore(batch: PluginRestoreBatch, editor: () -> SharedPreferences.Editor) {
        val ids = batch.incoming.list()?.toSet() ?: throw BackupException("无法读取待恢复插件")
        changeIndex(ids) {
            ids.forEach(::closeRuntime)
            batch.publish(sp, editor())
            onMainSync { reloadIndex() }
        }
    }

    private fun closeRuntime(id: String) {
        val slot = synchronized(live) { live.remove(id) } ?: return
        slot.starting?.retire()
        slot.video?.inst?.close()
        slot.sports?.inst?.close()
    }

    fun reloadFromDisk() {
        onMainSync {
            if (pendingToggles == null) reloadIndex()
        }
    }

    private fun reloadIndex() {
        val records = mutableListOf<Installed>()
        runCatching { val array = JSONArray(sp.getString(KEY, "[]")); for (index in 0 until array.length()) records.add(Installed.of(array.getJSONObject(index))) }
        val incoming = records.associateBy { it.id }
        val replaced = plugins.filter { old ->
            val next = incoming[old.id]
            (old.type == "video" || old.type == "shortdrama") &&
                (next == null || next.type != old.type || next.version != old.version || next.entryHash != old.entryHash)
        }
        synchronized(live) {
            metadata.clear()
            plugins.clear()
            plugins.addAll(records)
        }
        extraDomainsCache.clear()
        comics.clear()
        plugins.forEach { extraDomainsCache[it.id] = it.extraDomains; refreshComic(it) }
        detach()
        replaced.forEach { com.iduanju.jiebudiao.ui.player.EpisodeCache.invalidatePlugin(it.id) }
        com.iduanju.jiebudiao.data.Catalog.invalidatePluginDetails()
        if (pendingToggles == null) backfillEntryHashes()
        subscriptions.clear()
        runCatching { val a = JSONArray(sp.getString(SUBS, "[]")); for (i in 0 until a.length()) subscriptions.add(PluginSubscription.fromJSON(a.getJSONObject(i))) }
        com.iduanju.jiebudiao.ui.profile.invalidateActorRanking()
    }

    fun log(id: String, m: String) {
        val message = com.iduanju.jiebudiao.diagnosticText(m.take(4096))
        android.util.Log.i("idj-plugin", "[$id] $message")
        synchronized(logs) { val q = logs.getOrPut(id) { ArrayDeque() }; q.addLast(message); while (q.size > 200) q.removeFirst() }
    }

    fun logLines(id: String): List<String> = synchronized(logs) { logs[id]?.toList().orEmpty() }

    fun clearLogs(id: String) {
        synchronized(logs) { logs.remove(id) }
    }

    /** Stored manifest-settings values for [id] (secret values included; never log them). */
    fun pluginSettings(id: String): Map<String, String> = settingsStore.get(id)

    /** Replaces the stored settings for [id] and drops the live instance so the next call reloads them. */
    fun setPluginSettings(id: String, values: Map<String, String>) {
        changeFiles(setOf(id)) {
            if (settingsStore.get(id) == values) return
            settingsStore.setAll(id, values)
            detach(id)
        }
        onMainSync { invalidateContent(id) }
    }

    private fun invalidateContent(id: String) {
        comics.remove(id)
        plugins.firstOrNull { it.id == id }?.let(::refreshComic)
        com.iduanju.jiebudiao.data.Catalog.invalidatePlugin(id)
        com.iduanju.jiebudiao.ui.home.PluginEditorialCache.invalidate(id)
    }

    /** Validates + test-loads in a fresh engine before saving (a broken plugin never gets installed). */
    fun install(text: String, origin: String = "manual"): Installed =
        installBundle(text, origin, null).also { invalidateCatalogs() }

    internal fun updatePlugin(origin: String, entry: PluginSubscription.Entry): Installed =
        installUpdate(origin, entry).also { invalidateCatalogs() }

    internal suspend fun updatePlugins(targets: List<Pair<String, PluginSubscription.Entry>>): Int {
        var updated = 0
        try {
            for ((origin, entry) in targets) {
                currentCoroutineContext().ensureActive()
                try {
                    installUpdate(origin, entry)
                    updated++
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    log(entry.id, "更新失败：${failure.message ?: entry.name}")
                }
            }
        } finally {
            if (updated > 0) invalidateCatalogs()
        }
        return updated
    }

    private fun invalidateCatalogs() = onMainSync {
        com.iduanju.jiebudiao.ui.search.clearSearchHotCache()
        com.iduanju.jiebudiao.ui.profile.invalidateActorRanking()
    }

    private fun installUpdate(origin: String, entry: PluginSubscription.Entry): Installed {
        val body = download(entry.manifest)
        val text = pluginBundleText(entry.manifest, body, pluginJson(body))
        return installBundle(text, "订阅：$origin", entry)
    }

    private fun installBundle(text: String, origin: String, update: PluginSubscription.Entry?): Installed {
        val bundle = PluginBundle.parse(text)
        val candidate = describe(bundle)
        val id = bundle.manifest.id
        if (update != null && (id != update.id || bundle.manifest.version != update.version ||
            update.hash != null && update.hash != candidate.entryHash)) {
            throw PluginException("E_INSTALL", "插件与订阅信息不符，请重新检查更新")
        }
        return changeFiles(setOf(id)) {
            if (update != null) {
                val current = plugins.firstOrNull { it.id == id } ?: throw PluginException("E_INSTALL", "插件已卸载")
                if (!update.isUpdate(current.version, current.entryHash)) throw PluginException("E_INSTALL", "插件已是最新版本")
            }
            probeAndInstall(bundle, candidate, text, origin)
        }
    }

    private fun probeAndInstall(bundle: PluginBundle, candidate: Metadata, text: String, origin: String): Installed {
        val manifest = candidate.manifest
        val dir = File(root, manifest.id)
        // 安装确认（用户主动添加/安装）是唯一授权环节；probe 只做探活校验，
        // 不再收集或持久化任何域名/端点授权。
        val probeHost = settingsStore.hostFor(manifest, dir, persistChanges = false) { log(manifest.id, it) }
        val probe = PluginInstance(bundle, probeHost, ::QuickJSEngine)
        try {
            val missing = manifest.type?.required.orEmpty().filterNot { probe.has(it) }
            if (missing.isNotEmpty()) {
                throw PluginException("E_INSTALL", "脚本缺少必需导出函数：${missing.joinToString("、")}")
            }
        } finally {
            probe.close()
        }
        val batch = PluginRestoreBatch(ctx.filesDir)
        return try {
            val staged = File(batch.incoming, "${manifest.id}/bundle.idjplugin")
            staged.parentFile!!.mkdirs()
            staged.outputStream().use { output ->
                output.write(text.toByteArray())
                output.fd.sync()
            }
            writeIndex { publishInstall(batch, candidate, origin) }
            plugins.first { it.id == manifest.id }
        } finally {
            batch.discardStaging()
        }
    }

    private fun publishInstall(batch: PluginRestoreBatch, candidate: Metadata, origin: String) {
        val manifest = candidate.manifest
        val id = manifest.id
        val records = plugins.toMutableList()
        val index = records.indexOfFirst { it.id == id }
        val previous = records.getOrNull(index)
        val record = Installed(
            id = id,
            name = manifest.name,
            type = manifest.typeRaw,
            adult = manifest.adult,
            version = manifest.version,
            enabled = previous?.enabled ?: true,
            origin = origin,
            extraDomains = previous?.extraDomains.orEmpty(),
            capabilities = manifest.capabilities,
            entryHash = candidate.entryHash,
            homeGroupKey = manifest.homeGroupKey,
            homeGroupLabel = manifest.homeGroupLabel,
        )
        if (index >= 0) records[index] = record else records.add(record)
        val editor = indexEditor(records)
        settingsStore.prune(id, manifest.settings.map { it.key }.toSet(), editor)
        batch.publish(sp, editor, PluginSettingsStore.key(id))
        detach(id)
        onMainSync {
            synchronized(live) {
                extraDomainsCache[id] = record.extraDomains
                if (index >= 0) plugins[index] = record else plugins.add(record)
                metadata[id] = candidate
            }
            invalidateContent(id)
            if (previous != null && (previous.type == "video" || previous.type == "shortdrama") &&
                (previous.type != record.type || previous.version != record.version || previous.entryHash != record.entryHash)) {
                com.iduanju.jiebudiao.ui.player.EpisodeCache.invalidatePlugin(id)
            }
            // 顶栏自动组：首次安装加入声明的 homeGroup、更新改组时迁移（失败不影响安装本身）。
            runCatching {
                com.iduanju.jiebudiao.IdjApp.instance.settings.applyAutoHomeGroup(
                    previous?.homeGroupKey, record.homeGroupKey, record.homeGroupLabel, id,
                )
            }
        }
        log(id, "✓ 已安装 ${record.name} ${record.version}")
    }

    fun remove(id: String) {
        removeBatch(setOf(id))
    }

    fun clearData(id: String) {
        var cleared = true
        changeFiles(setOf(id)) {
            closeRuntime(id)
            val dir = File(root, id)
            for (name in listOf("cookies.json", "storage.json")) {
                val file = File(dir, name)
                if (!file.delete() && file.exists()) cleared = false
            }
            settingsStore.remove(id)
        }
        onMainSync {
            invalidateContent(id)
            com.iduanju.jiebudiao.ui.search.clearSearchHotCache()
            com.iduanju.jiebudiao.ui.profile.invalidateActorRanking()
            runCatching { com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.onPluginDataCleared(id) }
        }
        check(cleared) { "未能清除全部插件数据，请重试" }
        log(id, "已清除 cookie 与插件存储")
    }

    fun clearCookies(id: String) {
        changeFiles(setOf(id)) {
            closeRuntime(id)
            val file = File(root, "$id/cookies.json")
            check(!file.exists() || file.delete()) { "登录数据清除失败，请重试" }
        }
    }

    fun authorizedCookieProbeUrls(id: String): List<String> {
        val m = manifest(id)
        val rules: List<String> = (m?.cookieDomains.orEmpty().ifEmpty { m?.httpDomains.orEmpty() }) + extraDomains(id)
        return buildList {
            for (d in rules) {
                val trimmed = d.trim().lowercase()
                val clean = trimmed.removePrefix("*.")
                if (clean.isEmpty()) continue
                add("https://$clean/")
                if (trimmed.startsWith("*.")) {
                    for (sub in listOf("www", "api", "m")) {
                        add("https://$sub.$clean/")
                    }
                }
                val parts = clean.split('.')
                if (parts.size >= 3) {
                    add("https://${parts[parts.size - 2]}.${parts[parts.size - 1]}/")
                }
            }
        }.distinct()
    }

    fun importWebCookies(
        id: String,
        url: String,
        rawCookies: String,
        ua: String = "",
        perUrlCookies: Map<String, String> = emptyMap(),
    ): Boolean {
        // Android's framework WebView CookieManager is shared across WebViews. There is no
        // plugin-specific profile here, so importing its cookies would falsely claim isolation.
        // Keep this entry point fail-closed; manual host-only imports use importManualCookies.
        val imported = PluginCookieImportPolicy.importSharedWebViewCookies {
            val host = runCatching { video(id).inst.host }.getOrNull()
            if (host != null) {
                if (perUrlCookies.isNotEmpty()) {
                    for ((cookieUrl, raw) in perUrlCookies) {
                        if (host.allowed(cookieUrl) && raw.isNotBlank()) host.importCookies(cookieUrl, raw)
                    }
                } else if (host.allowed(url) && rawCookies.isNotBlank()) {
                    host.importCookies(url, rawCookies)
                }
                if (ua.isNotBlank()) host.learnedUA = ua
            }
        }
        if (!imported) log(id, "无法导入共享 WebView Cookie：Android 尚未提供插件级 WebView 隔离")
        else log(id, "已从插件隔离登录页同步 Cookie")
        return imported
    }

    /** Import cookies from an explicitly isolated AndroidX WebKit profile after declaration checks. */
    fun importProfileCookies(id: String, perUrlCookies: Map<String, String>): Int {
        val m = manifest(id) ?: return 0
        if (!m.login || !m.capabilities.contains("accountProfile")) return 0
        val rules = PluginCookieImportPolicy.cookieAuthorizationRules(m.cookieDomains, m.httpDomains, extraDomains(id))
        val host = runCatching { video(id).inst.host }.getOrNull() ?: return 0
        var imported = 0
        for ((url, raw) in perUrlCookies) {
            if (url.toHttpUrlOrNull() == null) continue
            if (!PluginCookieImportPolicy.allowsProfileCookieUrl(rules, url) || raw.isBlank()) continue
            host.importCookies(url, raw)
            imported++
        }
        log(id, "已从插件独立 WebKit Profile 回收声明域 Cookie（${perUrlCookies.size} 个授权地址）")
        return imported
    }

    /**
     * Parses raw `k1=v1; k2=v2` header text or Cookie-Editor JSON array and writes host-only cookies
     * into the plugin jar only when each cookie domain matches declared `cookieDomains` (or the
     * legacy `httpDomains` fallback).
     */
    fun importManualCookies(id: String, rawCookie: String): Int {
        val trimmed = rawCookie.trim()
        if (trimmed.isEmpty()) return 0
        val manifest = manifest(id) ?: return 0
        if (!manifest.login || !manifest.capabilities.contains("accountProfile")) return 0
        val v = runCatching { video(id) }.getOrNull() ?: return 0
        val m = v.m
        val hosts = linkedSetOf<String>()
        val declaredCookieDomains = m.cookieDomains.ifEmpty { m.httpDomains }
        for (d in declaredCookieDomains + extraDomains(id)) {
            val clean = d.trim().lowercase().removePrefix("*.").trimStart('.')
            if (clean.isNotEmpty()) hosts += clean
        }
        if (hosts.isEmpty()) return 0
        val declaredRules = declaredCookieDomains + extraDomains(id)
        fun declaredDomain(raw: String): Boolean = PluginCookieImportPolicy.allowsHostCookie(declaredRules, raw)
        val loginHost = m.loginUrl?.let { runCatching { java.net.URI(it).host?.lowercase() }.getOrNull() }
            ?.takeIf(::declaredDomain)
        val rawCookieTarget = loginHost ?: hosts.firstOrNull() ?: return 0
        if (trimmed.startsWith("[")) {
            val arr = runCatching { org.json.JSONArray(trimmed) }.getOrNull()
            if (arr != null && arr.length() > 0) {
                val filtered = PluginCookieImportPolicy.filterCookieEditorCookies(
                    input = arr,
                    fallbackHost = rawCookieTarget,
                    allowsDomain = ::declaredDomain,
                    allowsWildcardDomain = { host ->
                        declaredRules.any { rule ->
                            DomainRule.parse(rule)?.let { parsed -> parsed.wildcard && parsed.matches(host) } == true
                        }
                    },
                )
                val imported = v.inst.host.importCookiesJson(filtered)
                log(id, "已手动导入 $imported 条登录 Cookie")
                return imported
            }
        }

        val normalized = trimmed.replace("\r\n", ";").replace("\n", ";")
        val skipKeys = setOf("path", "domain", "expires", "max-age", "samesite", "secure", "httponly")
        val pairs = normalized.split(';').mapNotNull { seg ->
            val s = seg.trim()
            val eq = s.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val k = s.substring(0, eq).trim()
            val vl = s.substring(eq + 1).trim()
            if (k.isEmpty() || k.lowercase() in skipKeys) null else "$k=$vl"
        }
        if (pairs.isEmpty()) return 0
        val header = pairs.joinToString("; ")
        v.inst.host.importCookies("https://$rawCookieTarget/", header)
        log(id, "已导入 ${pairs.size} 条登录 Cookie（域：$rawCookieTarget）")
        return pairs.size
    }

    fun setEnabled(id: String, on: Boolean) {
        setEnabledBatch(setOf(id), on)
    }

    fun setEnabledBatch(ids: Set<String>, on: Boolean): Int {
        if (ids.isEmpty()) return 0
        var changed = 0
        onMainSync {
            pendingToggles?.let { toggles ->
                ids.forEach { id -> toggles[id] = on }
                changed = plugins.count { it.id in ids && it.enabled != on }
                return@onMainSync
            }
            for (i in plugins.indices) {
                val p = plugins[i]
                if (p.id in ids && p.enabled != on) {
                    plugins[i] = p.copy(enabled = on)
                    if (!on) {
                        detach(p.id)
                        com.iduanju.jiebudiao.ui.player.EpisodeCache.invalidatePlugin(p.id)
                    }
                    invalidateContent(p.id)
                    changed++
                }
            }
            if (changed > 0) {
                save()
                com.iduanju.jiebudiao.ui.profile.invalidateActorRanking()
            }
        }
        return changed
    }

    fun removeBatch(ids: Set<String>): Int {
        if (ids.isEmpty()) return 0
        val targets = ids.toSet()
        return changeIndex(targets) { removeFiles(targets) }
    }

    private fun removeFiles(ids: Set<String>): Int {
        val deleted = mutableSetOf<String>()
        val batch = File(removedRoot, "batch-${java.util.UUID.randomUUID()}")
        var removed = 0
        try {
            for (id in ids) {
                require(com.iduanju.jiebudiao.data.AppBackup.isSafeSingleName(id)) { "插件标识无效" }
                closeRuntime(id)
                val directory = File(root, id)
                if (directory.exists()) {
                    check(directory.walkTopDown().onFail { _, failure -> throw failure }.all { !it.isDirectory || it.canWrite() }) {
                        "插件文件删除失败，请重试"
                    }
                    batch.mkdirs()
                    check(directory.renameTo(File(batch, id))) { "插件文件删除失败，请重试" }
                }
                deleted.add(id)
            }
        } finally {
            if (deleted.isNotEmpty()) {
                val previous = sp.getString(KEY, null)
                val settings = deleted.associate { id -> PluginSettingsStore.key(id).let { it to sp.getString(it, null) } }
                val editor = sp.edit()
                settings.keys.forEach { editor.remove(it) }
                val kept = plugins.filterNot { it.id in deleted }.map { it.toJSON() }
                if (!editor.putString(KEY, JSONArray(kept).toString()).commit()) {
                    val revert = sp.edit().putString(KEY, previous)
                    settings.forEach { (key, value) -> revert.putString(key, value) }
                    val saved = revert.commit()
                    recoverRemovals()
                    check(saved) { "插件索引回退未确认，请检查存储空间" }
                    error("插件列表保存失败，请重试")
                }
                removed = removeFromIndex(deleted)
            }
            batch.deleteRecursively()
        }
        return removed
    }

    private fun removeFromIndex(ids: Set<String>): Int {
        var removed = 0
        onMainSync {
            val before = plugins.size
            synchronized(live) {
                plugins.removeAll { it.id in ids }
                ids.forEach { metadata.remove(it) }
            }
            val app = com.iduanju.jiebudiao.IdjApp.instance
            runCatching { app.settings.removeSourcesFromFolders(ids) }
            removed = before - plugins.size
            ids.forEach { extraDomainsCache.remove(it) }
            ids.forEach(::clearLogs)
            if (removed > 0) {
                ids.forEach(::invalidateContent)
                com.iduanju.jiebudiao.ui.search.clearSearchHotCache()
                com.iduanju.jiebudiao.ui.profile.invalidateActorRanking()
            }
            runCatching { app.pluginAccounts.onPluginsRemoved(ids) }
        }
        return removed
    }

    fun visible(adultUnlocked: Boolean) = plugins
        .filter { it.enabled && (!it.adult || adultUnlocked) }
        .sortedBy { it.adult }

    fun extraDomains(id: String): List<String> = extraDomainsCache[id].orEmpty()

    internal fun loginActive(id: String, active: Boolean) {
        synchronized(live) { if (active) signingIn.add(id) else signingIn.remove(id) }
    }

    internal fun trimMemory() {
        reduced = true
        hashScope.launch { trimEngines() }
    }

    internal fun resumeSessionBudget() { reduced = false }

    private fun trimEngines() {
        val idleBudget = if (reduced) 2 else 8
        val candidates = synchronized(live) {
            if (live.size <= idleBudget) return
            live.flatMap { (id, slot) ->
                if (id in signingIn) emptyList() else listOfNotNull(slot.video?.inst, slot.sports?.inst)
            }
        }
        val app = ctx.applicationContext as? com.iduanju.jiebudiao.IdjApp ?: return
        val video = com.iduanju.jiebudiao.ui.player.PlayerSession.activeSeriesId?.let(com.iduanju.jiebudiao.data.Catalog::accountPluginId)
        val music = app.existingMusicPlayer?.takeIf { it.hasActiveSession }?.currentTrack?.pluginId
        val audiobook = app.existingAudiobookPlayer?.book?.pluginId
        candidates.mapNotNull { instance ->
            val id = instance.host.id
            if (id == video || id == music || id == audiobook) null else instance.lastUsed?.let { instance to it }
        }.sortedByDescending { it.second }.drop(idleBudget).forEach { (instance, used) -> instance.releaseIfIdle(used) }
    }

    /** Loaded video/shortdrama provider (lazily creates the QuickJS instance on the caller's IO thread). */
    private fun <Provider> withSlot(id: String, build: (RuntimeSlot) -> Provider): Provider {
        val slot = synchronized(live) {
            if (id in clearing) throw PluginException("E_INTERNAL", "插件正在清理，请稍后重试")
            val record = plugins.firstOrNull { it.id == id } ?: throw PluginException("E_INTERNAL", "插件未安装")
            if (!record.enabled) throw PluginException("E_UNSUPPORTED", "该来源已停用，请重新启用或切换来源")
            live.getOrPut(id, ::RuntimeSlot)
        }
        return synchronized(slot) {
            if (synchronized(live) { live[id] !== slot }) throw PluginException("E_INTERNAL", "插件已重载，请重试")
            build(slot)
        }
    }

    fun video(id: String): PluginVideo = withSlot(id) { slot ->
        slot.video?.takeIf { it.inst.broken == null }?.let { return@withSlot it }
        val record = plugins.firstOrNull { it.id == id }
        val b = readBundle(id, slot)
        val initialExtra = extraDomains(id)
        val host = settingsStore.hostFor(b.manifest, File(root, id), initialExtra) { log(id, it) }.apply {
            onVerifyRequired = { url ->
                val probeUrls = authorizedCookieProbeUrls(id)
                val completed = com.iduanju.jiebudiao.ui.components.SiteVerifyHost.requestUserVerificationBlocking(
                    title = b.manifest.name,
                    url = url,
                    pluginId = id,
                    extraCookieUrls = probeUrls,
                    onSyncedPerUrl = { perUrl, _ ->
                        for ((u, raw) in perUrl) {
                            if (allowed(u) && raw.isNotBlank()) importCookies(u, raw)
                        }
                    },
                ) { rawCookies, ua ->
                    importCookies(url, rawCookies)
                    if (ua.isNotBlank()) learnedUA = ua
                }
                if (!completed) log(id, "站点验证/网页登录不可用：共享 WebView Cookie 无法安全导入")
                completed
            }
        }
        val candidate = describe(b)
        val provider = PluginVideo(startInstance(id, slot, b, host), extraDomains = initialExtra)
        synchronized(live) {
            checkCurrent(id, slot, provider.inst)
            if (record != null) publish(record, candidate)
            slot.video = provider
        }
        trimEngines()
        provider
    }

    private fun startInstance(id: String, slot: RuntimeSlot, bundle: PluginBundle, host: PluginHost): PluginInstance {
        synchronized(live) {
            if (live[id] !== slot) throw PluginException("E_INTERNAL", "插件已重载，请重试")
            slot.starting = host
        }
        return try {
            PluginInstance(bundle, host, ::QuickJSEngine).also { it.onIdle = ::trimEngines }
        } finally {
            synchronized(live) { slot.starting = null }
        }
    }

    private fun checkCurrent(id: String, slot: RuntimeSlot, instance: PluginInstance) {
        if (live[id] !== slot) {
            instance.retire()
            throw PluginException("E_INTERNAL", "插件已重载，请重试")
        }
    }

    /** Loaded sports provider; each plugin retains its own runtime and match namespace. */
    fun sports(id: String): PluginSports = withSlot(id) { slot ->
        val installed = plugins.firstOrNull { it.id == id && it.enabled && it.type == "sports" }
            ?: throw PluginException("E_UNSUPPORTED", "赛事插件未安装或已停用")
        if (installed.adult && !com.iduanju.jiebudiao.IdjApp.instance.cms.adultUnlocked) {
            throw PluginException("E_UNSUPPORTED", "成人赛事插件已锁定")
        }
        slot.sports?.takeIf { it.inst.broken == null }?.let { return@withSlot it }
        val bundle = readBundle(id, slot)
        val host = settingsStore.hostFor(bundle.manifest, File(root, id), extraDomains(id)) { log(id, it) }
        val provider = PluginSports(startInstance(id, slot, bundle, host))
        synchronized(live) {
            checkCurrent(id, slot, provider.inst)
            slot.sports = provider
        }
        trimEngines()
        provider
    }

    /** Novel plugin runtime (shares the QuickJS instance with [video]) — idj1 `type: "novel"`. */
    fun novel(id: String): PluginNovel = PluginNovel(video(id).inst)

    fun audiobookPlugins(): List<Installed> = visible(com.iduanju.jiebudiao.IdjApp.instance.cms.adultUnlocked)
        .filter { it.type == "audiobook" }

    fun audiobook(id: String): PluginAudiobook {
        if (audiobookPlugins().none { it.id == id }) throw PluginException("E_UNSUPPORTED", "听书源未安装、未启用或已锁定")
        return PluginAudiobook(video(id).inst)
    }

    /** Enabled `type: "novel"` plugins, optionally filtered by a declared capability (e.g. `accountBookshelf`). */
    fun novelPlugins(adultUnlocked: Boolean = false, capability: String? = null): List<Installed> =
        visible(adultUnlocked).filter {
            it.type == "novel" && (capability == null || hasCapability(it.id, capability))
        }

    /** Comic plugin as a manga provider (shares the QuickJS instance with [video]). */
    fun comic(id: String): PluginComic? = comics[id]

    private fun refreshComic(record: Installed) {
        if (record.type == "comic" && record.enabled) {
            comics[record.id] = PluginComic(record.id, record.name) { video(record.id).inst }
        }
    }

    // MARK: subscriptions (iOS PluginStore.subscriptions, key stv.plugins.subscriptions)
    val subscriptions = mutableStateListOf<PluginSubscription>().also { l ->
        runCatching { val a = JSONArray(sp.getString(SUBS, "[]")); for (i in 0 until a.length()) l.add(PluginSubscription.fromJSON(a.getJSONObject(i))) }
    }
    private fun saveSubs() { sp.edit().putString(SUBS, JSONArray(subscriptions.map { it.toJSON() }).toString()).apply() }
    fun addSubscription(url: String): PluginSubscription {
        val u = url.trim()
        val sub = PluginSubscription.apply(subscriptionLoader(u), u)
        onMainSync { subscriptions.removeAll { it.url == u }; subscriptions.add(sub); saveSubs() }
        return sub
    }
    fun refreshSubscription(url: String): PluginSubscription? {
        val u = url.trim()
        var existing: PluginSubscription? = null
        onMainSync { existing = subscriptions.firstOrNull { it.url == u } }
        val base = existing ?: return null
        val updated = base.refreshed(subscriptionLoader)
        var applied = false
        onMainSync {
            val idx = subscriptions.indexOfFirst { it === base }
            if (idx < 0) return@onMainSync
            subscriptions[idx] = updated
            saveSubs()
            applied = true
        }
        return updated.takeIf { applied }
    }

    data class SubscriptionRefreshResult(val total: Int, val failed: Int)

    fun refreshSubscriptions(automatic: Boolean = false): SubscriptionRefreshResult? {
        if (!subscriptionRefreshRunning.tryLock()) return null
        return try {
            refreshSubscriptionsLocked(automatic)
        } finally {
            subscriptionRefreshRunning.unlock()
        }
    }

    private fun refreshSubscriptionsLocked(automatic: Boolean): SubscriptionRefreshResult? {
        val snap = ArrayList<PluginSubscription>()
        onMainSync { snap.addAll(subscriptions) }
        if (automatic) {
            val lastRefresh = sp.getLong(AUTO_SUB_REFRESH_AT, 0L)
            if (!SubscriptionRefreshPolicy.shouldRun(automatic, lastRefresh, System.currentTimeMillis(), snap.isNotEmpty())) return null
        }
        if (snap.isEmpty()) return SubscriptionRefreshResult(0, 0)
        val results = refreshBatch(snap, automatic, subscriptionLoader) ?: return null
        val failed = results.values.count { it.error != null }
        onMainSync {
            // Apply only to entries that are still the exact snapshot value. This keeps adds,
            // removals, and concurrent single-subscription refreshes made while fetching intact.
            for (i in subscriptions.indices) {
                results[subscriptions[i]]?.let { subscriptions[i] = it }
            }
            saveSubs()
        }
        if (automatic && failed < results.size) {
            sp.edit().putLong(AUTO_SUB_REFRESH_AT, System.currentTimeMillis()).apply()
        }
        return SubscriptionRefreshResult(results.size, failed)
    }

    fun removeFailedSubscriptions(): Int {
        var removed = 0
        onMainSync {
            val before = subscriptions.size
            subscriptions.removeAll { !it.error.isNullOrBlank() }
            removed = before - subscriptions.size
            if (removed > 0) saveSubs()
        }
        return removed
    }

    fun removeSubscription(url: String) { onMainSync { subscriptions.removeAll { it.url == url }; saveSubs() } }

    sealed class Pasted {
        data class Plugin(val rec: Installed) : Pasted()
        data class Subscription(val sub: PluginSubscription) : Pasted()
        /** A TVBox config (its text, or its address so relative paths resolve): the TVBox store imports the whole of it. */
        data class TVBox(val source: String) : Pasted()
    }
    /** iOS PluginInstaller.interpret: an https manifest / .idjplugin / subscription / M3U URL, or a pasted bundle or M3U. Blocking. */
    fun interpret(text: String, origin: String? = null, name: String? = null): Pasted {
        val t = text.trim()
        if (M3UImport.isChannelList(t)) return Pasted.Plugin(installM3U(t, null, name, origin ?: "paste"))
        if (!t.startsWith("https://", ignoreCase = true) && !t.startsWith("http://", ignoreCase = true)) {
            if (isTVBox(t)) return Pasted.TVBox(t)
            val decoded = runCatching { com.iduanju.jiebudiao.core.tvbox.TVBoxDecoder.decode(t.toByteArray()) }.getOrNull()
            if (decoded != null && isTVBox(decoded)) return Pasted.TVBox(decoded)
            return Pasted.Plugin(install(t, origin ?: "paste"))
        }
        val body = download(t)
        if (M3UImport.isChannelList(body)) return Pasted.Plugin(installM3U(body, t, name, origin ?: t))
        if (isTVBox(body)) return Pasted.TVBox(t)
        val decodedBody = runCatching { com.iduanju.jiebudiao.core.tvbox.TVBoxDecoder.decode(body.toByteArray()) }.getOrNull()
        if (decodedBody != null && isTVBox(decodedBody)) return Pasted.TVBox(t)
        val json = pluginJson(body)
        if (PluginSubscription.isSubscription(json)) return Pasted.Subscription(addSubscription(t))
        return Pasted.Plugin(install(pluginBundleText(t, body, json), origin ?: t))
    }

    private fun pluginJson(body: String): JSONObject = try {
        JSONObject(body)
    } catch (_: org.json.JSONException) {
        throw PluginException("E_INSTALL", "这个链接不是插件 manifest / .idjplugin / 订阅列表 / M3U")
    }

    private fun pluginBundleText(url: String, body: String, json: JSONObject): String {
        if (json.has("manifest")) return body
        if (!json.has("schema")) throw PluginException("E_INSTALL", "这个链接不是插件 manifest / .idjplugin / 订阅列表")
        val entry = json.optString("entry")
        if (!Regex("^[A-Za-z0-9_-]+\\.js$").matches(entry)) throw PluginException("E_INSTALL", "entry 地址无效")
        val js = download(java.net.URI(url).resolve(entry).toString())
        return PluginSubscription.bundleFromManifest(body, js)
    }

    /** Comments, trailing commas and bare keys are normal in these configs. */
    private fun isTVBox(text: String): Boolean {
        val o = com.iduanju.jiebudiao.core.tvbox.LenientJson.objectOrNull(text) ?: return false
        return o.has("sites") || o.has("spider") || o.has("lives") || o.has("storeHouse") ||
            o.optJSONArray("pingtai") != null || o.optJSONArray("zhubo") != null ||
            (o.optJSONArray("urls") != null && !o.has("plugins"))
    }

    /** A reviewed M3U channel list becomes a static video plugin, under the same rules as scripts/source-compat/m3u_to_idj.py. */
    private fun installM3U(text: String, url: String?, name: String?, origin: String): Installed {
        val channels = try { M3UImport.parse(text, url) } catch (e: M3UImport.Rejected) { throw PluginException("E_INSTALL", "M3U 导入失败：${e.message}") }
        val title = name?.trim()?.takeIf { it.isNotEmpty() } ?: url?.let(M3UImport::nameFromUrl) ?: "M3U 频道列表"
        return install(M3UImport.bundle(channels, title, M3UImport.importId(url ?: text), author = "M3U 导入"), origin)
    }

    companion object {
        const val KEY = "stv.plugins.index"
        const val SUBS = "stv.plugins.subscriptions"
        private const val AUTO_SUB_REFRESH_AT = "stv.plugins.subscriptions.autoRefreshAt"
        const val AUTO_SUB_REFRESH_INTERVAL_MS = 6L * 60 * 60 * 1000
        private val OPTIONAL_EXPORT_PATTERNS by lazy { listOf(
            "danmaku", "filterPanel", "peopleRank", "person", "suggestions",
            "charts", "playlists", "searchPlaylists", "playlistDetail", "daily", "fm", "lyrics", "artist", "album", "trackDetail", "accountPlaylists",
            "authQrStart", "authQrPoll",
            "accountProfile", "accountLogout", "accountHistory", "accountReportProgress",
            "accountFavorites", "accountSetFavorite",
            // type: "novel" (SPEC_ZH §6.6)
            "chapters", "content", "contentBatch", "reviews", "paragraphComments", "audioPlay",
            "accountBookshelf", "accountSetBookshelf", "accountReportNovelProgress",
        ).associateWith { name -> Regex("""$name\s*(?:\(|:)""") } }
        private val http: okhttp3.OkHttpClient get() = com.iduanju.jiebudiao.core.plugin.PluginInstallHttp.client

        /**
         * Any http/https install/subscription address passes — private/LAN hosts,
         * userinfo, non-standard ports and plain http included — with no opt-in
         * switch. Only an unparseable address is refused.
         */
        fun checkedDownloadURL(value:String):okhttp3.HttpUrl =
            value.toHttpUrlOrNull()?:throw PluginException("E_INSTALL","插件地址无效")

        // Plain client for non-HTTPS:443 downloads: PluginInstallHttp.client is a
        // TLS-compat client that only accepts https on 443, so http / custom-port /
        // private targets go through this unfiltered client instead.
        private val plainHttp: okhttp3.OkHttpClient by lazy {
            okhttp3.OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .cookieJar(okhttp3.CookieJar.NO_COOKIES)
                .callTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .build()
        }

        private fun downloadClient(u:okhttp3.HttpUrl):okhttp3.OkHttpClient =
            if (u.isHttps && u.port == 443) http else plainHttp
        /** Every download hop is built here so the client header rides along on redirects too. */
        internal fun downloadRequest(u:okhttp3.HttpUrl):okhttp3.Request =
            okhttp3.Request.Builder().url(u).header("X-JieBuDiao-Client","JieBuDiao-App/1").build()
        /** Every redirect hop is re-parsed; any http/https target (incl. downgrade/private) is fetched. */
        fun download(url:String):String {
            var next=url
            for(hop in 0..5){
                val u=checkedDownloadURL(next)
                downloadClient(u).newCall(downloadRequest(u)).execute().use{r->
                    val location=r.header("Location")
                    if(r.code in listOf(301,302,303,307,308)&&location!=null){
                        if(hop==5)throw PluginException("E_INSTALL","插件跳转过多")
                        next=u.resolve(location)?.toString()?:throw PluginException("E_INSTALL","跳转地址无效")
                    }else{
                        if(!r.isSuccessful)throw PluginException("E_INSTALL","下载失败 HTTP ${r.code}")
                        val b=r.body?.byteStream()?.use{PluginHost.readCapped(it,(2 shl 20)+1)}?:ByteArray(0)
                        if(b.size>2 shl 20)throw PluginException("E_INSTALL","插件文件超过 2MB")
                        return String(b,Charsets.UTF_8)
                    }
                }
            }
            throw PluginException("E_INSTALL","插件跳转过多")
        }
    }
}
