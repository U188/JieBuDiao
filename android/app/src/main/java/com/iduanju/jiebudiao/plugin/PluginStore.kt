package com.iduanju.jiebudiao.plugin

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import com.iduanju.jiebudiao.core.plugin.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Installed idj1 plugins (iOS PluginStore): files/plugins/<id>/{bundle.idjplugin,storage.json}; index in prefs. */
class PluginStore(private val ctx: Context,
    // Injectable only as an app-code dependency for deterministic native storage tests.
    // Production callers keep the HTTPS/NetGuard/capped downloader below.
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
        /** Canonical `scheme://IP:port` endpoints the user authorized for this plugin (device-local, like [extraDomains]). */
        val grantedEndpoints: List<String> = emptyList(),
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
                if (grantedEndpoints.isNotEmpty()) put("grantedEndpoints", JSONArray(grantedEndpoints))
                capabilities?.let { put("capabilities", JSONArray(it)) }
                entryHash?.let { put("entryHash", it) }
                homeGroupKey?.let { put("homeGroupKey", it) }
                homeGroupLabel?.let { put("homeGroupLabel", it) }
            }
        companion object {
            private val ENDPOINT_RE = Regex("""^(https?)://(\d{1,3}(?:\.\d{1,3}){3}):(\d{1,5})$""")

            /** Normalized canonical endpoint, or null when [raw] is not a well-formed `scheme://IPv4:port`. */
            fun canonicalEndpoint(raw: String): String? {
                val normalized = raw.trim().lowercase()
                val m = ENDPOINT_RE.matchEntire(normalized) ?: return null
                val host = m.groupValues[2]
                if (host.split('.').any { it.toInt() > 255 || (it.length > 1 && it.startsWith("0")) }) return null
                if (m.groupValues[3].toInt() !in 1..65535) return null
                return normalized
            }

            fun of(o: JSONObject): Installed {
                val arr = o.optJSONArray("extraDomains")
                val extra = if (arr != null) {
                    (0 until arr.length()).mapNotNull { idx ->
                        DomainRule.parse(arr.optString(idx))?.text
                    }.distinct()
                } else emptyList()
                val epArr = o.optJSONArray("grantedEndpoints")
                val granted = if (epArr != null) {
                    (0 until epArr.length()).mapNotNull { idx ->
                        canonicalEndpoint(epArr.optString(idx))
                    }.distinct()
                } else emptyList()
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
                    grantedEndpoints = granted,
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
    private val settingsStore = PluginSettingsStore(sp)
    private val root = File(ctx.filesDir, "plugins")
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    val plugins = mutableStateListOf<Installed>()
    private val live = HashMap<String, PluginVideo>()
    private val danmakuCaps = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val manifestCache = java.util.concurrent.ConcurrentHashMap<String, PluginManifest>()
    private val capsCache = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()
    private val extraDomainsCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val grantedEndpointsCache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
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
        allowInsecureURLs = sp.getBoolean(ALLOW_INSECURE, false)
        try { val a = JSONArray(sp.getString(KEY, "[]")); for (i in 0 until a.length()) plugins.add(Installed.of(a.getJSONObject(i))) } catch (_: Exception) {}
        plugins.forEach {
            extraDomainsCache[it.id] = it.extraDomains
            grantedEndpointsCache[it.id] = it.grantedEndpoints
            refreshDanmakuCap(it.id)
        }
        backfillEntryHashes()
    }

    val allowInsecureImports: Boolean get() = sp.getBoolean(ALLOW_INSECURE, false)

    fun setAllowInsecureImports(on: Boolean) {
        sp.edit().putBoolean(ALLOW_INSECURE, on).apply()
        allowInsecureURLs = on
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
            (it.type == "video" || it.type == "shortdrama") && (capability == null || hasCapability(it.id, capability))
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
        synchronized(live) { live.values.forEach { runCatching { it.inst.close() } }; live.clear() }
        danmakuCaps.clear()
        manifestCache.clear()
        capsCache.clear()
        extraDomainsCache.clear()
        grantedEndpointsCache.clear()
        onMainSync {
            plugins.clear()
            runCatching { val a = JSONArray(sp.getString(KEY, "[]")); for (i in 0 until a.length()) plugins.add(Installed.of(a.getJSONObject(i))) }
            plugins.forEach {
                extraDomainsCache[it.id] = it.extraDomains
                grantedEndpointsCache[it.id] = it.grantedEndpoints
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
        synchronized(live) { invalidateLive(live, id) { it.inst.close() } }
    }

    /** Validates + test-loads in a fresh engine before saving (a broken plugin never gets installed). */
    fun install(text: String, origin: String = "manual"): Installed {
        val b = PluginBundle.parse(text)
        val dir = File(root, b.manifest.id)
        // 端点授权：probe 先带上仍被新 manifest 声明的既有授权；probe 期间新同意的授权
        // 先记入 probeGrants，安装落盘时与 prev 交集一并持久化（新装时尚无记录可写）。
        val declaredEndpoints = b.manifest.endpoints.map { it.canonical }.toSet()
        val probeGrants = java.util.Collections.synchronizedSet(LinkedHashSet<String>())
        val probeHost = settingsStore.hostFor(
            b.manifest,
            dir,
            grantedEndpoints = grantedEndpoints(b.manifest.id).filter { it in declaredEndpoints },
            onEndpointPermissionRequired = endpointPermissionHandler(b.manifest, probeGrants),
        ) { log(b.manifest.id, it) }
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
        synchronized(live) { live.remove(b.manifest.id)?.inst?.close() }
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
                // 升级只保留仍被新 manifest 声明的端点授权；变更/移除的端点自动失效，须重新授权。
                grantedEndpoints = (prev?.grantedEndpoints.orEmpty() + synchronized(probeGrants) { probeGrants.toList() })
                    .filter { it in declaredEndpoints }.distinct(),
                capabilities = m.capabilities,
                entryHash = PluginManifest.fileHash(b.source.toByteArray(Charsets.UTF_8)),
                homeGroupKey = m.homeGroupKey,
                homeGroupLabel = m.homeGroupLabel,
            )
            extraDomainsCache[m.id] = r.extraDomains
            grantedEndpointsCache[m.id] = r.grantedEndpoints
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
        synchronized(live) { live.remove(id)?.inst?.close() }
        settingsStore.remove(id)
        danmakuCaps.remove(id)
        manifestCache.remove(id)
        capsCache.remove(id)
        extraDomainsCache.remove(id)
        grantedEndpointsCache.remove(id)
        entryHashCache.remove(id)
        com.iduanju.jiebudiao.ui.components.DomainAuthHost.clearDenials(id)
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
        synchronized(live) { live.remove(id)?.inst?.close() }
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
        synchronized(live) { live[id]?.inst?.host?.clearCookies() }
        runCatching { File(root, "$id/cookies.json").delete() }
    }

    fun authorizedCookieProbeUrls(id: String): List<String> {
        val m = manifest(id)
        val rules: List<String> = m?.httpDomains.orEmpty() + extraDomains(id)
        val policy = DomainPolicy(rules)
        return buildList {
            for (d in rules) {
                val trimmed = d.trim().lowercase()
                val clean = trimmed.removePrefix("*.")
                if (clean.isEmpty()) continue
                if (policy.allows(clean)) add("https://$clean/")
                if (trimmed.startsWith("*.")) {
                    for (sub in listOf("www", "api", "m")) {
                        val subHost = "$sub.$clean"
                        if (policy.allows(subHost)) add("https://$subHost/")
                    }
                }
                val parts = clean.split('.')
                if (parts.size >= 3) {
                    val rootHost = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
                    if (policy.allows(rootHost)) add("https://$rootHost/")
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
    ) {
        val v = runCatching { video(id) }.getOrNull() ?: return
        val host = v.inst.host
        if (perUrlCookies.isNotEmpty()) {
            for ((u, raw) in perUrlCookies) {
                if (host.allowed(u) && raw.isNotBlank()) {
                    host.importCookies(u, raw)
                }
            }
        } else {
            host.importCookies(url, rawCookies)
        }
        if (ua.isNotBlank()) host.learnedUA = ua
        log(id, "已从登录/验证页同步 Cookie")
    }

    /**
     * Parses raw `k1=v1; k2=v2` header text or Cookie-Editor JSON array and writes cookies into the
     * plugin's isolated cookie jar across all authorized HTTP domains.
     */
    fun importManualCookies(id: String, rawCookie: String): Int {
        val trimmed = rawCookie.trim()
        if (trimmed.isEmpty()) return 0
        val v = runCatching { video(id) }.getOrNull() ?: return 0
        val m = v.m
        val hosts = linkedSetOf<String>()
        m.loginUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { lu ->
            runCatching { java.net.URI(lu).host?.lowercase() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { hosts += it }
        }
        for (d in m.httpDomains + extraDomains(id)) {
            val clean = d.trim().lowercase().removePrefix("*.").trimStart('.')
            if (clean.isNotEmpty()) hosts += clean
        }
        for (rule in m.cookieShare) {
            val from = rule.from.trim().lowercase().removePrefix("*.").trimStart('.')
            if (from.isNotEmpty()) hosts += from
            for (t in rule.to) {
                val tc = t.trim().lowercase().removePrefix("*.").trimStart('.')
                if (tc.isNotEmpty()) hosts += tc
            }
        }
        if (hosts.isEmpty()) return 0

        if (trimmed.startsWith("[")) {
            val arr = runCatching { org.json.JSONArray(trimmed) }.getOrNull()
            if (arr != null && arr.length() > 0) {
                v.inst.host.importCookiesJson(arr)
                val pairs = buildString {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val k = o.optString("name").trim()
                        val vl = o.optString("value").trim()
                        if (k.isNotEmpty()) {
                            if (isNotEmpty()) append("; ")
                            append("$k=$vl")
                        }
                    }
                }
                if (pairs.isNotEmpty()) {
                    for (h in hosts) v.inst.host.importCookies("https://$h/", pairs)
                }
                log(id, "已手动导入 ${arr.length()} 条登录 Cookie")
                return arr.length()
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
        for (h in hosts) {
            v.inst.host.importCookies("https://$h/", header)
        }
        log(id, "已导入 ${pairs.size} 条登录 Cookie（覆盖 ${hosts.size} 个授权域）")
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
            for (id in ids) live.remove(id)?.inst?.close()
        }
        for (id in ids) {
            settingsStore.remove(id)
            danmakuCaps.remove(id)
            manifestCache.remove(id)
            capsCache.remove(id)
            extraDomainsCache.remove(id)
            grantedEndpointsCache.remove(id)
            com.iduanju.jiebudiao.ui.components.DomainAuthHost.clearDenials(id)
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

    fun addDomain(id: String, domain: String): Boolean {
        val rule = DomainRule.parse(domain) ?: return false
        var added = false
        onMainSync {
            val i = plugins.indexOfFirst { it.id == id }
            if (i >= 0) {
                val cur = plugins[i]
                val next = if (rule.text in cur.extraDomains) cur.extraDomains else (cur.extraDomains + rule.text)
                plugins[i] = cur.copy(extraDomains = next)
                extraDomainsCache[id] = next
                save()
                com.iduanju.jiebudiao.data.Catalog.invalidatePlugin(id)
                com.iduanju.jiebudiao.ui.home.PluginEditorialCache.invalidate(id)
                com.iduanju.jiebudiao.ui.home.BoardCache.invalidate(id)
                added = true
            }
        }
        if (added) {
            synchronized(live) { live[id]?.inst?.host?.addExtraDomain(rule.text) }
            com.iduanju.jiebudiao.ui.components.DomainAuthHost.clearDenials(id)
            log(id, "✓ 已授权域名 ${rule.text}")
        }
        return added
    }

    fun removeDomain(id: String, domain: String) {
        val normalized = DomainRule.parse(domain)?.text ?: domain.trim().lowercase()
        synchronized(live) { live.remove(id)?.inst?.close() }
        onMainSync {
            val i = plugins.indexOfFirst { it.id == id }
            if (i >= 0) {
                val cur = plugins[i]
                val next = cur.extraDomains.filterNot { it == normalized }
                plugins[i] = cur.copy(extraDomains = next)
                extraDomainsCache[id] = next
                save()
                com.iduanju.jiebudiao.data.Catalog.invalidatePlugin(id)
                com.iduanju.jiebudiao.ui.home.PluginEditorialCache.invalidate(id)
                com.iduanju.jiebudiao.ui.home.BoardCache.invalidate(id)
            }
        }
        com.iduanju.jiebudiao.ui.components.DomainAuthHost.clearDenials(id)
        log(id, "已移除授权域名 $normalized")
    }

    /** Canonical endpoints the user has authorized for [id] (persisted on the installed record). */
    fun grantedEndpoints(id: String): List<String> = grantedEndpointsCache[id].orEmpty()

    /**
     * Persists consent for one manifest-declared endpoint ([canonical] = `scheme://IP:port`).
     * Only endpoints the installed manifest declares can be granted; returns false otherwise
     * (including when the plugin is not installed yet, e.g. during the install probe).
     * The grant takes effect immediately: a live instance re-checks persisted grants before prompting.
     */
    fun grantEndpoint(pluginId: String, canonical: String): Boolean {
        val normalized = Installed.canonicalEndpoint(canonical) ?: return false
        // Same unified endpoint判定 as media loading: only a manifest-declared
        // exact endpoint can ever be granted.
        val url = normalized.toHttpUrlOrNull() ?: return false
        if (declaredEndpoint(pluginId, url) == null) return false
        var granted = false
        var changed = false
        onMainSync {
            val i = plugins.indexOfFirst { it.id == pluginId }
            if (i >= 0) {
                val cur = plugins[i]
                if (normalized !in cur.grantedEndpoints) {
                    val next = cur.grantedEndpoints + normalized
                    plugins[i] = cur.copy(grantedEndpoints = next)
                    grantedEndpointsCache[pluginId] = next
                    save()
                    com.iduanju.jiebudiao.data.Catalog.invalidatePlugin(pluginId)
                    com.iduanju.jiebudiao.ui.home.PluginEditorialCache.invalidate(pluginId)
                    com.iduanju.jiebudiao.ui.home.BoardCache.invalidate(pluginId)
                    changed = true
                }
                granted = true
            }
        }
        if (granted) {
            com.iduanju.jiebudiao.ui.components.DomainAuthHost.clearDenials(pluginId)
            if (changed) log(pluginId, "✓ 已授权端点 $normalized")
        }
        return granted
    }

    /** Revokes one endpoint grant and closes the live instance so the revocation applies at once. */
    fun removeEndpoint(pluginId: String, canonical: String) {
        val normalized = Installed.canonicalEndpoint(canonical) ?: canonical.trim().lowercase()
        synchronized(live) { live.remove(pluginId)?.inst?.close() }
        onMainSync {
            val i = plugins.indexOfFirst { it.id == pluginId }
            if (i >= 0) {
                val cur = plugins[i]
                val next = cur.grantedEndpoints.filterNot { it == normalized }
                plugins[i] = cur.copy(grantedEndpoints = next)
                grantedEndpointsCache[pluginId] = next
                save()
                com.iduanju.jiebudiao.data.Catalog.invalidatePlugin(pluginId)
                com.iduanju.jiebudiao.ui.home.PluginEditorialCache.invalidate(pluginId)
                com.iduanju.jiebudiao.ui.home.BoardCache.invalidate(pluginId)
            }
        }
        com.iduanju.jiebudiao.ui.components.DomainAuthHost.clearDenials(pluginId)
        log(pluginId, "已移除授权端点 $normalized")
    }

    /**
     * Consent callback injected into every [PluginHost] for [manifest]: an already-persisted
     * grant passes without a prompt (covers grants made from settings while an instance is live);
     * otherwise the endpoint prompt asks the user, and consent is persisted via [grantEndpoint]
     * before returning true. During the install probe there is no record to persist to yet, so
     * consent is collected into [pendingGrants] and written by install() itself.
     */
    private fun endpointPermissionHandler(
        manifest: PluginManifest,
        pendingGrants: MutableSet<String>? = null,
    ): (PluginEndpoint) -> Boolean = { endpoint ->
        val canonical = endpoint.canonical
        if (canonical in grantedEndpoints(manifest.id)) {
            true
        } else {
            val approved = com.iduanju.jiebudiao.ui.components.DomainAuthHost.requestEndpointApprovalBlocking(
                pluginId = manifest.id,
                pluginName = manifest.name,
                canonical = canonical,
                isAlreadyAllowed = { canonical in grantedEndpoints(manifest.id) },
            )
            when {
                !approved -> false
                grantEndpoint(manifest.id, canonical) -> true
                pendingGrants != null -> { synchronized(pendingGrants) { pendingGrants.add(canonical) }; true }
                else -> false
            }
        }
    }

    /** Loaded video/shortdrama provider (lazily creates the QuickJS instance on the caller's IO thread). */
    fun video(id: String): PluginVideo = synchronized(live) {
        live[id]?.takeIf { it.inst.broken == null }?.let { return it }
        val text = File(root, "$id/bundle.idjplugin").takeIf { it.exists() }?.readText() ?: throw PluginException("E_INTERNAL", "插件未安装")
        val b = PluginBundle.parse(text)
        refreshDanmakuCap(id, b)
        val initialExtra = extraDomains(id)
        val declaredEndpoints = b.manifest.endpoints.map { it.canonical }.toSet()
        val host = settingsStore.hostFor(
            b.manifest,
            File(root, id),
            initialExtra,
            grantedEndpoints = grantedEndpoints(id).filter { it in declaredEndpoints },
            onEndpointPermissionRequired = endpointPermissionHandler(b.manifest),
        ) { log(id, it) }.apply {
            onVerifyRequired = { url ->
                val probeUrls = authorizedCookieProbeUrls(id)
                com.iduanju.jiebudiao.ui.components.SiteVerifyHost.requestUserVerificationBlocking(
                    title = b.manifest.name,
                    url = url,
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
            }
            onDomainPermissionRequired = { reqHost ->
                com.iduanju.jiebudiao.ui.components.DomainAuthHost.requestApprovalBlocking(
                    pluginId = id,
                    pluginName = b.manifest.name,
                    rawHost = reqHost,
                    isAlreadyAllowed = { currentMediaPolicy().allows(reqHost) && DomainPolicy(b.manifest.httpDomains + currentExtraDomains()).allows(reqHost) },
                    onGrant = { ruleText ->
                        addExtraDomain(ruleText)
                        addDomain(id, ruleText)
                    },
                )
            }
        }
        val v = PluginVideo(PluginInstance(b, host, ::QuickJSEngine), extraDomains = initialExtra)
        live[id] = v; v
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
    /**
     * Unified media判定 for one plugin, usable without a live instance: the
     * domain channel (manifest media + http + user-granted [Installed.extraDomains],
     * the same口径 as the live host's media policy and the audiobook side) OR the
     * endpoint channel (a manifest-declared exact `scheme://publicIPv4:port` that
     * is also in the persisted [Installed.grantedEndpoints]). A snapshot: callers
     * re-fetch it per request/hop, so a grant or [removeEndpoint] revocation takes
     * effect on the very next判定 (established connections / cached bytes aside).
     * This is the single endpoint-matching implementation on the app side; image
     * loading, granting and the bare-cover guard all go through it.
     */
    class MediaPolicy internal constructor(
        private val domains: DomainPolicy,
        private val declaredEndpoints: List<PluginEndpoint>,
        private val grantedEndpoints: Set<String>,
    ) {
        /** Domain channel only; an IP literal can never match a domain rule. */
        fun allowsHost(host: String): Boolean = domains.allows(host)

        /**
         * The manifest declaration [url] exactly matches, or null: http/https, no
         * userinfo, strict public IPv4 host, and scheme+IP+port all equal to the
         * declaration (re-validated, so a private/reserved declaration never
         * matches). Undeclared or异 IP/端口 targets return null and never prompt.
         */
        fun declaredEndpoint(url: HttpUrl): PluginEndpoint? {
            if (url.scheme != "https" && url.scheme != "http") return null
            if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
            val host = url.host.lowercase()
            if (!PluginEndpoint.isStrictPublicIPv4(host)) return null
            val endpoint = declaredEndpoints.firstOrNull { it.canonical == "${url.scheme}://$host:${url.port}" }
                ?: return null
            if (endpoint.scheme.lowercase() != url.scheme || endpoint.host != host || endpoint.port != url.port) return null
            if (!PluginEndpoint.isStrictPublicIPv4(endpoint.host)) return null
            return endpoint
        }

        /** True only for a declared endpoint with a persisted user grant. Never prompts. */
        fun isGrantedEndpoint(url: HttpUrl): Boolean =
            declaredEndpoint(url)?.canonical?.let { it in grantedEndpoints } == true

        /** Domain whitelist OR granted exact endpoint; scheme/userinfo are always checked. */
        fun allows(url: HttpUrl): Boolean {
            if (url.scheme != "https" && url.scheme != "http") return false
            if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
            return if (com.iduanju.jiebudiao.core.util.NetGuard.isIPLiteral(url.host)) {
                isGrantedEndpoint(url)
            } else {
                allowsHost(url.host)
            }
        }
    }

    private fun policyFor(id: String, requireEnabled: Boolean): MediaPolicy? {
        val rec = plugins.firstOrNull { it.id == id } ?: return null
        if (requireEnabled && !rec.enabled) return null
        val m = manifest(id) ?: return null
        return MediaPolicy(
            DomainPolicy(m.mediaDomains + m.httpDomains + rec.extraDomains),
            m.endpoints,
            rec.grantedEndpoints.toSet(),
        )
    }

    /** Media policy for idjimg:// refs; null when the plugin is missing or disabled. Fresh on every call. */
    fun mediaPolicy(id: String): MediaPolicy? = policyFor(id, requireEnabled = true)

    /**
     * Manifest-declared endpoint [url] exactly matches for [id], or null. Works
     * without a live instance (manifest + installed record only); a disabled
     * plugin still reports its declaration so callers can refuse attribution
     * bypasses, while actual media loading goes through [mediaPolicy].
     */
    fun declaredEndpoint(id: String, url: HttpUrl): PluginEndpoint? =
        policyFor(id, requireEnabled = false)?.declaredEndpoint(url)

    /** Declared + persisted-grant endpoint判定 without a live instance. Never prompts. */
    fun isGrantedEndpoint(id: String, url: HttpUrl): Boolean =
        policyFor(id, requireEnabled = false)?.isGrantedEndpoint(url) == true

    /** Enabled plugin media判定 (domain OR granted endpoint), fresh on every call. */
    fun allowsMedia(id: String, url: HttpUrl): Boolean = mediaPolicy(id)?.allows(url) == true

    /**
     * Id of an installed plugin declaring [url] as an exact endpoint, or null.
     * A bare (non-idjimg) cover URL matching a declaration has no plugin
     * attribution, so the image loader refuses it: plugin covers must carry
     * their plugin id in an idjimg ref and pass [mediaPolicy] per hop.
     */
    fun declaredEndpointOwner(url: HttpUrl): String? {
        if (!com.iduanju.jiebudiao.core.util.NetGuard.isIPLiteral(url.host)) return null
        return plugins.firstOrNull { declaredEndpoint(it.id, url) != null }?.id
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

    fun refreshSubscriptions() {
        val snap = ArrayList<PluginSubscription>()
        onMainSync { snap.addAll(subscriptions) }
        if (snap.isEmpty()) return
        val workers = minOf(6, maxOf(1, snap.size))
        val pool = java.util.concurrent.Executors.newFixedThreadPool(workers)
        val updated = try {
            val futures = snap.map { s ->
                pool.submit<PluginSubscription> {
                    runCatching { PluginSubscription.apply(subscriptionLoader(s.url), s.url) }
                        .getOrElse { s.copy(error = (it as? PluginException)?.friendly ?: it.message) }
                }
            }
            futures.mapIndexed { idx, f ->
                runCatching { f.get() }.getOrElse { snap[idx].copy(error = it.message ?: "刷新失败") }
            }
        } finally {
            pool.shutdownNow()
        }
        onMainSync {
            subscriptions.clear()
            subscriptions.addAll(updated)
            saveSubs()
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

    /** iOS bundles adult comic plugins under 推荐插件 (never auto-installed). */
    fun bundled(): List<String> = runCatching { ctx.assets.list("plugins")?.filter { it.endsWith(".idjplugin") }?.sorted() ?: emptyList() }.getOrDefault(emptyList())
    fun bundledText(name: String): String = ctx.assets.open("plugins/$name").use { it.readBytes().toString(Charsets.UTF_8) }
    /** (file, manifest) for 推荐插件; unparsable files and native built-in duplicates are skipped. */
    fun bundledManifests(): List<Pair<String, PluginManifest>> = bundled().mapNotNull { f ->
        runCatching { f to PluginBundle.parse(bundledText(f)).manifest }.getOrNull()
    }.filterNot { (_, m) -> m.id in NATIVE_BUNDLED_SKIP_IDS }

    companion object {
        private val NATIVE_BUNDLED_SKIP_IDS = setOf("com.iduanju.hongguo", "com.iduanju.huangguo")
        const val KEY = "stv.plugins.index"
        const val SUBS = "stv.plugins.subscriptions"
        const val ALLOW_INSECURE = "stv.plugins.allowInsecureURLs"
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

        /** Opt-in for self-hosted reverse proxies: http, custom ports, credentials, IP literals and LAN hosts. */
        @Volatile var allowInsecureURLs = false

        fun checkedDownloadURL(value:String):okhttp3.HttpUrl {
            val u=value.toHttpUrlOrNull()?:throw PluginException("E_INSTALL","插件地址无效")
            if(!allowInsecureURLs&&(u.scheme!="https"||u.username.isNotEmpty()||u.password.isNotEmpty()||u.port!=443||com.iduanju.jiebudiao.core.util.NetGuard.isIPLiteral(u.host)))throw PluginException("E_INSTALL","插件/订阅地址只支持无凭证的 HTTPS 公网域名和443端口")
            return u
        }
        /** Every download hop is built here so the client header rides along on redirects too. */
        internal fun downloadRequest(u:okhttp3.HttpUrl):okhttp3.Request =
            okhttp3.Request.Builder().url(u).header("X-JieBuDiao-Client","JieBuDiao-App/1").build()
        /** Validate every redirect BEFORE fetching it; no implicit HTTPS downgrade or private target. */
        fun download(url:String):String {
            var next=url
            for(hop in 0..5){
                val u=checkedDownloadURL(next)
                if(!allowInsecureURLs)com.iduanju.jiebudiao.core.util.NetGuard.resolvesBlockedDetail(u.host)?.let{throw PluginException("E_INSTALL","插件/订阅地址解析到本机或内网，已拦截：$it")}
                http.newCall(downloadRequest(u)).execute().use{r->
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
