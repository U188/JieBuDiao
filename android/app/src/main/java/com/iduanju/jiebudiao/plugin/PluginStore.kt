package com.iduanju.jiebudiao.plugin

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import com.iduanju.jiebudiao.core.plugin.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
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
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    val plugins = mutableStateListOf<Installed>()
    private val live = HashMap<String, PluginVideo>()
    private val sportsLive = HashMap<String, PluginSports>()
    private val danmakuCaps = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val manifestCache = java.util.concurrent.ConcurrentHashMap<String, PluginManifest>()
    private val capsCache = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()
    private val extraDomainsCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val entryHashCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val hashScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Entry-script hash of an installed plugin. Records installed before entryHash existed are
     * backfilled once on IO at startup (see init); this getter never does file IO on the caller thread.
     */
    fun installedEntryHash(id: String): String? {
        plugins.firstOrNull { it.id == id }?.entryHash?.let { return it }
        return entryHashCache[id]
    }

    private fun backfillEntryHashes() {
        if (plugins.none { it.entryHash == null }) return
        hashScope.launch {
            var changed = false
            for (rec in plugins.toList()) {
                if (rec.entryHash != null) continue
                val h = runCatching {
                    val b = PluginBundle.parse(File(File(root, rec.id), "bundle.idjplugin").readText())
                    PluginManifest.fileHash(b.source.toByteArray(Charsets.UTF_8))
                }.getOrNull() ?: continue
                entryHashCache[rec.id] = h
                val idx = plugins.indexOfFirst { it.id == rec.id }
                if (idx >= 0 && plugins[idx].entryHash == null) {
                    plugins[idx] = plugins[idx].copy(entryHash = h)
                    changed = true
                }
            }
            if (changed) save()
        }
    }
    val logs = HashMap<String, ArrayDeque<String>>()

    init {
        try { val a = JSONArray(sp.getString(KEY, "[]")); for (i in 0 until a.length()) plugins.add(Installed.of(a.getJSONObject(i))) } catch (_: Exception) {}
        plugins.forEach {
            extraDomainsCache[it.id] = it.extraDomains
            refreshDanmakuCap(it.id)
        }
        backfillEntryHashes()
    }

    private fun onMainSync(block: () -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) { block(); return }
        val latch = java.util.concurrent.CountDownLatch(1)
        var err: Throwable? = null
        mainHandler.post { try { block() } catch (t: Throwable) { err = t } finally { latch.countDown() } }
        latch.await()
        err?.let { throw it }
    }

    private fun save() { sp.edit().putString(KEY, JSONArray(plugins.map { it.toJSON() }).toString()).apply() }

    /** Cached manifest loaded from disk (never blocks QuickJS). */
    fun manifest(id: String): PluginManifest? = manifestCache[id] ?: runCatching {
        val text = File(root, "$id/bundle.idjplugin").takeIf { it.isFile }?.readText() ?: return null
        PluginBundle.parse(text).manifest.also { manifestCache[id] = it }
    }.getOrNull()

    /** Static capability check (manifest.capabilities or source export) — never blocks QuickJS on the main thread. */
    fun hasCapability(id: String, cap: String): Boolean {
        val caps = capsCache.getOrPut(id) { detectCapsFromDisk(id) }
        return cap in caps
    }

    fun hasDanmakuCapability(id: String): Boolean = danmakuCaps.getOrPut(id) {
        hasCapability(id, "danmaku")
    }

    fun videoPlugins(adultUnlocked: Boolean, capability: String? = null): List<Installed> =
        visible(adultUnlocked).filter {
            (it.type == "video" || it.type == "shortdrama" || it.type == "study") && (capability == null || hasCapability(it.id, capability))
        }

    fun musicPlugins(capability: String? = null): List<Installed> =
        plugins.filter {
            it.enabled && it.type == "music" && (capability == null || hasCapability(it.id, capability))
        }

    private fun refreshDanmakuCap(id: String, bundle: PluginBundle? = null) {
        if (bundle != null) {
            manifestCache[id] = bundle.manifest
            val caps = buildStaticCaps(bundle)
            capsCache[id] = caps
            danmakuCaps[id] = "danmaku" in caps
        } else {
            val caps = detectCapsFromDisk(id)
            capsCache[id] = caps
            danmakuCaps[id] = "danmaku" in caps
        }
    }

    private fun buildStaticCaps(b: PluginBundle): Set<String> {
        val out = HashSet<String>(b.manifest.capabilities)
        for (name in KNOWN_OPTIONAL_EXPORTS) {
            if (Regex("""(?:async\s+)?$name\s*(?:\(|:)""").containsMatchIn(b.source)) out.add(name)
        }
        return out
    }

    private fun detectCapsFromDisk(id: String): Set<String> = runCatching {
        val text = File(root, "$id/bundle.idjplugin").takeIf { it.isFile }?.readText() ?: return emptySet()
        val b = PluginBundle.parse(text)
        manifestCache[id] = b.manifest
        buildStaticCaps(b)
    }.getOrDefault(emptySet())

    fun reloadFromDisk() {
        synchronized(live) {
            live.values.forEach { runCatching { it.inst.close() } }
            sportsLive.values.forEach { runCatching { it.inst.close() } }
            live.clear()
            sportsLive.clear()
        }
        danmakuCaps.clear()
        manifestCache.clear()
        capsCache.clear()
        extraDomainsCache.clear()
        onMainSync {
            plugins.clear()
            runCatching { val a = JSONArray(sp.getString(KEY, "[]")); for (i in 0 until a.length()) plugins.add(Installed.of(a.getJSONObject(i))) }
            plugins.forEach {
                extraDomainsCache[it.id] = it.extraDomains
                    refreshDanmakuCap(it.id)
            }
            subscriptions.clear()
            runCatching { val a = JSONArray(sp.getString(SUBS, "[]")); for (i in 0 until a.length()) subscriptions.add(PluginSubscription.fromJSON(a.getJSONObject(i))) }
            com.iduanju.jiebudiao.ui.profile.invalidateActorRanking()
        }
    }

    fun log(id: String, m: String) {
        android.util.Log.i("idj-plugin", "[$id] $m")
        synchronized(logs) { val q = logs.getOrPut(id) { ArrayDeque() }; q.addLast(m); while (q.size > 200) q.removeFirst() }
    }

    fun logLines(id: String): List<String> = synchronized(logs) { logs[id]?.toList().orEmpty() }

    fun clearLogs(id: String) {
        synchronized(logs) { logs.remove(id) }
    }

    /** Stored manifest-settings values for [id] (secret values included; never log them). */
    fun pluginSettings(id: String): Map<String, String> = settingsStore.get(id)

    /** Replaces the stored settings for [id] and drops the live instance so the next call reloads them. */
    fun setPluginSettings(id: String, values: Map<String, String>) {
        settingsStore.setAll(id, values)
        synchronized(live) {
            invalidateLive(live, id) { it.inst.close() }
            sportsLive.remove(id)?.inst?.close()
        }
    }

    /** Validates + test-loads in a fresh engine before saving (a broken plugin never gets installed). */
    fun install(text: String, origin: String = "manual"): Installed {
        val b = PluginBundle.parse(text)
        val dir = File(root, b.manifest.id)
        // 安装确认（用户主动添加/安装）是唯一授权环节；probe 只做探活校验，
        // 不再收集或持久化任何域名/端点授权。
        val probeHost = settingsStore.hostFor(b.manifest, dir) { log(b.manifest.id, it) }
        val probe = PluginInstance(b, probeHost, ::QuickJSEngine)
        try {
            val missing = b.manifest.type?.required.orEmpty().filterNot { probe.has(it) }
            if (missing.isNotEmpty()) {
                throw PluginException("E_INSTALL", "脚本缺少必需导出函数：${missing.joinToString("、")}")
            }
        } finally {
            probe.close()
        }
        dir.mkdirs(); File(dir, "bundle.idjplugin").writeText(text)
        entryHashCache.remove(b.manifest.id)
        synchronized(live) { live.remove(b.manifest.id)?.inst?.close(); sportsLive.remove(b.manifest.id)?.inst?.close() }
        refreshDanmakuCap(b.manifest.id, b)
        val m = b.manifest
        // 升级后剪除新 manifest 已删除的设置键，避免旧 secret 残留。
        settingsStore.prune(m.id, m.settings.map { it.key }.toSet())
        var rec: Installed? = null
        onMainSync {
            val prev = plugins.firstOrNull { it.id == m.id }
            val r = Installed(
                id = m.id,
                name = m.name,
                type = m.typeRaw,
                adult = m.adult,
                version = m.version,
                enabled = prev?.enabled ?: true,
                origin = origin,
                extraDomains = prev?.extraDomains.orEmpty(),
                capabilities = m.capabilities,
                entryHash = PluginManifest.fileHash(b.source.toByteArray(Charsets.UTF_8)),
                homeGroupKey = m.homeGroupKey,
                homeGroupLabel = m.homeGroupLabel,
            )
            extraDomainsCache[m.id] = r.extraDomains
            val i = plugins.indexOfFirst { it.id == m.id }
            if (i >= 0) plugins[i] = r else plugins.add(r)
            save()
            com.iduanju.jiebudiao.data.Catalog.invalidatePlugin(m.id)
            com.iduanju.jiebudiao.ui.home.PluginEditorialCache.invalidate(m.id)
            com.iduanju.jiebudiao.ui.home.BoardCache.invalidate(m.id)
            // 版本变化才失效首页分类/分页缓存；同版本重装不闪烁重载，首次安装无缓存可清。
            if (com.iduanju.jiebudiao.ui.home.FeedGridCache.shouldInvalidate(prev?.version, m.version)) {
                com.iduanju.jiebudiao.ui.home.FeedGridCache.invalidate(m.id)
            }
            com.iduanju.jiebudiao.ui.search.clearSearchHotCache()
            com.iduanju.jiebudiao.ui.profile.invalidateActorRanking()
            // 顶栏自动组：首次安装加入声明的 homeGroup、更新改组时迁移（失败不影响安装本身）。
            runCatching {
                com.iduanju.jiebudiao.IdjApp.instance.settings.applyAutoHomeGroup(
                    prev?.homeGroupKey, r.homeGroupKey, r.homeGroupLabel, r.id,
                )
            }
            rec = r
        }
        log(m.id, "✓ 已安装 ${m.name} ${m.version}")
        return rec!!
    }

    fun remove(id: String) {
        synchronized(live) { live.remove(id)?.inst?.close(); sportsLive.remove(id)?.inst?.close() }
        settingsStore.remove(id)
        danmakuCaps.remove(id)
        manifestCache.remove(id)
        capsCache.remove(id)
        extraDomainsCache.remove(id)
        entryHashCache.remove(id)
        File(root, id).deleteRecursively()
        onMainSync {
            plugins.removeAll { it.id == id }
            runCatching { com.iduanju.jiebudiao.IdjApp.instance.settings.removeSourceFromFolder(id) }
            save()
            com.iduanju.jiebudiao.data.Catalog.invalidatePlugin(id)
            com.iduanju.jiebudiao.ui.home.PluginEditorialCache.invalidate(id)
            com.iduanju.jiebudiao.ui.home.BoardCache.invalidate(id)
            com.iduanju.jiebudiao.ui.home.FeedGridCache.invalidate(id)
            com.iduanju.jiebudiao.ui.search.clearSearchHotCache()
            com.iduanju.jiebudiao.ui.profile.invalidateActorRanking()
        }
        runCatching { com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.onPluginRemoved(id) }
    }

    fun clearData(id: String) {
        synchronized(live) { live.remove(id)?.inst?.close(); sportsLive.remove(id)?.inst?.close() }
        settingsStore.remove(id)
        val dir = File(root, id)
        runCatching { File(dir, "cookies.json").delete() }
        runCatching { File(dir, "storage.json").delete() }
        onMainSync {
            com.iduanju.jiebudiao.data.Catalog.invalidatePlugin(id)
            com.iduanju.jiebudiao.ui.home.PluginEditorialCache.invalidate(id)
            com.iduanju.jiebudiao.ui.home.BoardCache.invalidate(id)
            com.iduanju.jiebudiao.ui.search.clearSearchHotCache()
            com.iduanju.jiebudiao.ui.profile.invalidateActorRanking()
        }
        runCatching { com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.onPluginDataCleared(id) }
        log(id, "已清除 cookie 与插件存储")
    }

    fun clearCookies(id: String) {
        synchronized(live) { live[id]?.inst?.host?.clearCookies(); sportsLive[id]?.inst?.host?.clearCookies() }
        runCatching { File(root, "$id/cookies.json").delete() }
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
        onMainSync {
            val i = plugins.indexOfFirst { it.id == id }
            if (i >= 0) {
                plugins[i] = plugins[i].copy(enabled = on)
                save()
                com.iduanju.jiebudiao.data.Catalog.invalidatePlugin(id)
                com.iduanju.jiebudiao.ui.profile.invalidateActorRanking()
            }
        }
    }

    fun setEnabledBatch(ids: Set<String>, on: Boolean): Int {
        if (ids.isEmpty()) return 0
        var changed = 0
        onMainSync {
            for (i in plugins.indices) {
                val p = plugins[i]
                if (p.id in ids && p.enabled != on) {
                    plugins[i] = p.copy(enabled = on)
                    com.iduanju.jiebudiao.data.Catalog.invalidatePlugin(p.id)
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
        var removed = 0
        synchronized(live) {
            for (id in ids) {
                live.remove(id)?.inst?.close()
                sportsLive.remove(id)?.inst?.close()
            }
        }
        for (id in ids) {
            settingsStore.remove(id)
            danmakuCaps.remove(id)
            manifestCache.remove(id)
            capsCache.remove(id)
            extraDomainsCache.remove(id)
                    File(root, id).deleteRecursively()
        }
        onMainSync {
            val before = plugins.size
            plugins.removeAll { it.id in ids }
            removed = before - plugins.size
            if (removed > 0) {
                save()
                for (id in ids) {
                    com.iduanju.jiebudiao.data.Catalog.invalidatePlugin(id)
                    com.iduanju.jiebudiao.ui.home.PluginEditorialCache.invalidate(id)
                    com.iduanju.jiebudiao.ui.home.BoardCache.invalidate(id)
                    // Same as single remove(): without this the feed's category/page cache survives
                    // a batch uninstall, and a later reinstall (prev=null) never invalidates it.
                    com.iduanju.jiebudiao.ui.home.FeedGridCache.invalidate(id)
                }
                com.iduanju.jiebudiao.ui.search.clearSearchHotCache()
                com.iduanju.jiebudiao.ui.profile.invalidateActorRanking()
            }
        }
        for (id in ids) {
            runCatching { com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.onPluginRemoved(id) }
        }
        return removed
    }

    fun visible(adultUnlocked: Boolean) = plugins
        .filter { it.enabled && (!it.adult || adultUnlocked) }
        .sortedBy { it.adult }

    fun extraDomains(id: String): List<String> = extraDomainsCache[id].orEmpty()

    /** Loaded video/shortdrama provider (lazily creates the QuickJS instance on the caller's IO thread). */
    fun video(id: String): PluginVideo = synchronized(live) {
        live[id]?.takeIf { it.inst.broken == null }?.let { return it }
        val text = File(root, "$id/bundle.idjplugin").takeIf { it.exists() }?.readText() ?: throw PluginException("E_INTERNAL", "插件未安装")
        val b = PluginBundle.parse(text)
        refreshDanmakuCap(id, b)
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
        val v = PluginVideo(PluginInstance(b, host, ::QuickJSEngine), extraDomains = initialExtra)
        live[id] = v; v
    }

    /** Loaded sports provider; each plugin retains its own runtime and match namespace. */
    fun sports(id: String): PluginSports = synchronized(live) {
        val installed = plugins.firstOrNull { it.id == id && it.enabled && it.type == "sports" }
            ?: throw PluginException("E_UNSUPPORTED", "赛事插件未安装或已停用")
        if (installed.adult && !com.iduanju.jiebudiao.IdjApp.instance.cms.adultUnlocked) {
            throw PluginException("E_UNSUPPORTED", "成人赛事插件已锁定")
        }
        sportsLive[id]?.takeIf { it.inst.broken == null }?.let { return it }
        val text = File(root, "$id/bundle.idjplugin").takeIf { it.isFile }?.readText()
            ?: throw PluginException("E_INTERNAL", "赛事插件文件不存在")
        val bundle = PluginBundle.parse(text)
        val host = settingsStore.hostFor(bundle.manifest, File(root, id), extraDomains(id)) { log(id, it) }
        val provider = PluginSports(PluginInstance(bundle, host, ::QuickJSEngine))
        sportsLive[id] = provider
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
    fun comic(id: String): com.iduanju.jiebudiao.core.plugin.PluginComic {
        val v = video(id); val m = v.inst.bundle.manifest
        return com.iduanju.jiebudiao.core.plugin.PluginComic(v.inst, m.name, m.description ?: "JS 插件")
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
        val updated = runCatching { PluginSubscription.apply(subscriptionLoader(u), u) }
            .getOrElse { base.copy(error = (it as? PluginException)?.friendly ?: it.message) }
        onMainSync {
            val idx = subscriptions.indexOfFirst { it.url == u }
            if (idx >= 0) subscriptions[idx] = updated else subscriptions.add(updated)
            saveSubs()
        }
        return updated
    }

    fun refreshSubscriptions(automatic: Boolean = false) {
        if (!subscriptionRefreshRunning.tryLock()) return
        try {
        if (automatic) {
            val now = System.currentTimeMillis()
            val hasSubscriptions = AtomicBoolean(false)
            onMainSync { hasSubscriptions.set(subscriptions.isNotEmpty()) }
            if (!SubscriptionRefreshPolicy.shouldRun(automatic, sp.getLong(AUTO_SUB_REFRESH_AT, 0L), now, hasSubscriptions.get())) return
        }
        val snap = ArrayList<PluginSubscription>()
        onMainSync { snap.addAll(subscriptions) }
        if (snap.isEmpty()) return
        val workers = minOf(6, maxOf(1, snap.size))
        val pool = java.util.concurrent.Executors.newFixedThreadPool(workers)
        val results = try {
            val futures = snap.map { s ->
                pool.submit<Pair<PluginSubscription, Boolean>> {
                    try {
                        PluginSubscription.apply(subscriptionLoader(s.url), s.url) to true
                    } catch (t: Throwable) {
                        if (t is InterruptedException) throw t
                        s.copy(error = (t as? PluginException)?.friendly ?: t.message) to false
                    }
                }
            }
            try {
                futures.mapIndexed { idx, f ->
                    try {
                        f.get()
                    } catch (e: InterruptedException) {
                        futures.forEach { it.cancel(true) }
                        Thread.currentThread().interrupt()
                        return
                    } catch (e: Exception) {
                        snap[idx].copy(error = e.cause?.message ?: e.message ?: "刷新失败") to false
                    }
                }
            } catch (t: Throwable) {
                futures.forEach { it.cancel(true) }
                throw t
            }
        } finally {
            pool.shutdownNow()
        }
        val successfulURLs = results.filter { it.second }.mapTo(HashSet()) { it.first.url }
        val updatedByURL = results.associate { it.first.url to it.first }
        onMainSync {
            // Apply only to entries that are still the exact snapshot value. This keeps adds,
            // removals, and concurrent single-subscription refreshes made while fetching intact.
            for (i in subscriptions.indices) {
                val current = subscriptions[i]
                val original = snap.firstOrNull { it.url == current.url } ?: continue
                if (current == original) updatedByURL[current.url]?.let { subscriptions[i] = it }
            }
            saveSubs()
        }
        if (automatic && successfulURLs.isNotEmpty()) {
            sp.edit().putLong(AUTO_SUB_REFRESH_AT, System.currentTimeMillis()).apply()
        }
        } finally {
            subscriptionRefreshRunning.unlock()
        }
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
        val o = runCatching { JSONObject(body) }.getOrNull() ?: throw PluginException("E_INSTALL", "这个链接不是插件 manifest / .idjplugin / 订阅列表 / M3U")
        return when {
            PluginSubscription.isSubscription(o) -> Pasted.Subscription(addSubscription(t))
            o.has("manifest") -> Pasted.Plugin(install(body, origin ?: t))
            o.has("schema") -> {
                val entry = o.optString("entry")
                if (!Regex("^[A-Za-z0-9_-]+\\.js$").matches(entry)) throw PluginException("E_INSTALL", "entry 地址无效")
                val js = download(java.net.URI(t).resolve(entry).toString())
                Pasted.Plugin(install(PluginSubscription.bundleFromManifest(body, js), origin ?: t))
            }
            else -> throw PluginException("E_INSTALL", "这个链接不是插件 manifest / .idjplugin / 订阅列表")
        }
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

    /** No plugin bundles are shipped in the host; plugins must be explicitly imported by the user. */
    fun bundled(): List<String> = emptyList()
    fun bundledText(name: String): String = ctx.assets.open("plugins/$name").use { it.readBytes().toString(Charsets.UTF_8) }
    /** (file, manifest) for 推荐插件; unparsable files and native built-in duplicates are skipped. */
    fun bundledManifests(): List<Pair<String, PluginManifest>> = bundled().mapNotNull { f ->
        runCatching { f to PluginBundle.parse(bundledText(f)).manifest }.getOrNull()
    }.filterNot { (_, m) -> m.id in NATIVE_BUNDLED_SKIP_IDS }

    companion object {
        private val NATIVE_BUNDLED_SKIP_IDS = setOf("com.iduanju.hongguo", "com.iduanju.huangguo")
        const val KEY = "stv.plugins.index"
        const val SUBS = "stv.plugins.subscriptions"
        private const val AUTO_SUB_REFRESH_AT = "stv.plugins.subscriptions.autoRefreshAt"
        const val AUTO_SUB_REFRESH_INTERVAL_MS = 6L * 60 * 60 * 1000
        private val KNOWN_OPTIONAL_EXPORTS = listOf(
            "danmaku", "filterPanel", "peopleRank", "person", "suggestions",
            "charts", "playlists", "searchPlaylists", "playlistDetail", "daily", "fm", "lyrics", "artist", "album", "trackDetail", "accountPlaylists",
            "authQrStart", "authQrPoll",
            "accountProfile", "accountLogout", "accountHistory", "accountReportProgress",
            "accountFavorites", "accountSetFavorite",
            // type: "novel" (SPEC_ZH §6.6)
            "chapters", "content", "contentBatch", "reviews", "paragraphComments", "audioPlay",
            "accountBookshelf", "accountSetBookshelf", "accountReportNovelProgress",
        )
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

/** Automatic checks are throttled; explicit/manual refreshes bypass this policy. */
internal object SubscriptionRefreshPolicy {
    fun shouldRun(automatic: Boolean, lastAutomaticRefreshMs: Long, nowMs: Long, hasSubscriptions: Boolean): Boolean =
        hasSubscriptions && (!automatic || lastAutomaticRefreshMs <= 0L || nowMs - lastAutomaticRefreshMs >= PluginStore.AUTO_SUB_REFRESH_INTERVAL_MS)
}

internal class SubscriptionRefreshMutex {
    private val locked = AtomicBoolean(false)
    fun tryLock(): Boolean = locked.compareAndSet(false, true)
    fun unlock() { locked.set(false) }
}
