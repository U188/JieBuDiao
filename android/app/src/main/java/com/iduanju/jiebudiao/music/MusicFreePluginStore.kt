package com.iduanju.jiebudiao.music

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.iduanju.jiebudiao.core.util.replaceAtomically
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.UUID

// ── Store ──────────────────────────────────────────────────────────────────

class MusicFreePluginStore(private val context: Context) {
    private val gson = Gson()
    private val pluginsFile = File(context.filesDir, "MusicFreePlugins.json")
    private val subsFile = File(context.filesDir, "MusicFreeSubscriptions.json")

    var plugins by mutableStateOf<List<MusicFreePluginConfig>>(emptyList())
        private set
    var subscriptions by mutableStateOf<List<MusicFreeSubscription>>(emptyList())
        private set

    init {
        reloadFromDisk()
    }

    fun reloadFromDisk() {
        plugins = runCatching {
            if (!pluginsFile.exists()) emptyList()
            else gson.fromJson<List<MusicFreePluginConfig>>(pluginsFile.readText(), object : TypeToken<List<MusicFreePluginConfig>>() {}.type) ?: emptyList()
        }.getOrDefault(emptyList())
        subscriptions = runCatching {
            if (!subsFile.exists()) emptyList()
            else gson.fromJson<List<MusicFreeSubscription>>(subsFile.readText(), object : TypeToken<List<MusicFreeSubscription>>() {}.type) ?: emptyList()
        }.getOrDefault(emptyList())
    }

    suspend fun mergeFromSync(incomingPlugins: List<MusicFreePluginConfig>, incomingSubs: List<MusicFreeSubscription>) {
        var changed = false
        val nextPlugins = plugins.toMutableList()
        for (inc in incomingPlugins) {
            if (inc.script.isBlank()) continue
            val effUrl = inc.sourceURL ?: inc.srcUrl
            val idx = nextPlugins.indexOfFirst {
                it.id == inc.id ||
                    (!effUrl.isNullOrBlank() && (it.sourceURL == effUrl || it.srcUrl == effUrl)) ||
                    it.name.equals(inc.name, ignoreCase = true)
            }
            if (idx >= 0) {
                if (inc.addedAt > nextPlugins[idx].addedAt) {
                    nextPlugins[idx] = inc
                    changed = true
                }
            } else {
                nextPlugins.add(inc)
                changed = true
            }
        }
        val nextSubs = subscriptions.toMutableList()
        for (sub in incomingSubs) {
            if (sub.url.isBlank()) continue
            val idx = nextSubs.indexOfFirst { it.url == sub.url }
            if (idx >= 0) {
                if (sub.updatedAt > nextSubs[idx].updatedAt) {
                    nextSubs[idx] = sub
                    changed = true
                }
            } else {
                nextSubs.add(sub)
                changed = true
            }
        }
        if (changed) {
            plugins = nextPlugins
            subscriptions = nextSubs
            val items = plugins
            val subs = subscriptions
            withContext(Dispatchers.IO) { persist(items, subs, required = true) }
        }
    }

    private fun save() {
        val items = plugins
        val subs = subscriptions
        musicScriptWrites.launch { persist(items, subs) }
    }

    @Synchronized
    private fun persist(items: List<MusicFreePluginConfig>, subs: List<MusicFreeSubscription>, required: Boolean = false) {
        if (items !== plugins || subs !== subscriptions) return
        runCatching {
            pluginsFile.replaceAtomically { it.writeText(gson.toJson(items)) }
            subsFile.replaceAtomically { it.writeText(gson.toJson(subs)) }
        }.onFailure { if (required) throw it }
    }

    fun enabledPlugins(capability: String? = null): List<MusicFreePluginConfig> =
        plugins.filter { it.enabled && (capability == null || capability in it.capabilities) }

    fun plugin(forPluginID: String): MusicFreePluginConfig? {
        val rawId = if (forPluginID.startsWith("mf:")) forPluginID.removePrefix("mf:") else forPluginID
        return plugins.firstOrNull { it.id == rawId }
    }

    fun displayName(forPluginID: String): String? = plugin(forPluginID)?.name

    suspend fun importFromURL(urlStr: String): MusicFreeImportSummary = withContext(Dispatchers.IO) {
        val trimmed = urlStr.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull()
        val scheme = uri?.scheme?.lowercase(Locale.ROOT).orEmpty()
        require(scheme == "http" || scheme == "https") { "请输入有效的 http/https 链接" }
        require(!LXMusicRuntime.isBlockedHost(uri?.host.orEmpty())) { "禁止从本机或内网地址导入插件" }

        val req = Request.Builder()
            .url(trimmed)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
            .build()
        val content = MusicFreeRuntime.httpClient.newCall(req).execute().use { resp ->
            require(resp.isSuccessful) { "下载失败（HTTP ${resp.code}）" }
            resp.body?.byteStream()?.readMusicImport(4).orEmpty()
        }
        val text = content.trim()

        // Smart auto-detect MusicFree `plugins.json` subscription
        if (text.startsWith("{") || text.startsWith("[")) {
            val parsed = runCatching { JSONTokener(text).nextValue() }.getOrNull()
            if (parsed is JSONObject && parsed.optJSONArray("plugins") != null) {
                val arr = parsed.getJSONArray("plugins")
                val name = parsed.optString("desc").trim().ifBlank { uri?.host ?: "MusicFree 订阅" }
                return@withContext importSubscriptionEntries(arr, trimmed, name)
            }
            if (parsed is JSONArray && parsed.length() > 0 && parsed.optJSONObject(0)?.optString("url")?.isNotBlank() == true) {
                return@withContext importSubscriptionEntries(parsed, trimmed, uri?.host ?: "MusicFree 订阅")
            }
        }

        val fallback = trimmed.substringAfterLast('/').substringBefore('?').substringBeforeLast('.').ifBlank { "MusicFree 插件" }
        val cfg = importScript(text, sourceURL = trimmed, fallbackName = fallback)
        MusicFreeImportSummary(listOf(cfg), null, 0)
    }

    private suspend fun importSubscriptionEntries(
        arr: JSONArray,
        subURL: String,
        subName: String,
    ): MusicFreeImportSummary = withContext(Dispatchers.IO) {
        val imported = mutableListOf<MusicFreePluginConfig>()
        var failed = 0
        val seen = HashSet<String>()
        for (index in 0 until arr.length()) {
            currentCoroutineContext().ensureActive()
            val item = arr.optJSONObject(index)
            if (item == null) {
                failed++
                continue
            }
            val rawUrl = item.optString("url").trim()
            if (!seen.add(rawUrl)) continue
            val u = runCatching { URI(rawUrl) }.getOrNull()
            val sc = u?.scheme?.lowercase(Locale.ROOT).orEmpty()
            if ((sc != "http" && sc != "https") || LXMusicRuntime.isBlockedHost(u?.host.orEmpty())) {
                failed++
                continue
            }
            val fallbackName = item.optString("name").trim().ifBlank { "MusicFree 插件" }
            runCatching {
                val req = Request.Builder()
                    .url(rawUrl)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                    .build()
                val script = MusicFreeRuntime.httpClient.newCall(req).execute().use { resp ->
                    require(resp.isSuccessful)
                    resp.body?.byteStream()?.readMusicImport(2).orEmpty()
                }
                importScript(script, sourceURL = rawUrl, fallbackName = fallbackName)
            }.onSuccess { imported += it }.onFailure { failed++ }
        }
        require(imported.isNotEmpty()) { "订阅中未能成功导入任何有效 MusicFree 插件（失败 $failed 个）" }
        val existing = subscriptions.firstOrNull { it.url == subURL }
        val sub = MusicFreeSubscription(
            id = existing?.id ?: UUID.randomUUID().toString(),
            url = subURL,
            name = subName.take(40),
            updatedAt = System.currentTimeMillis(),
            pluginCount = imported.size,
        )
        withContext(Dispatchers.Main) {
            val next = subscriptions.toMutableList()
            val idx = next.indexOfFirst { it.url == subURL }
            if (idx >= 0) next[idx] = sub else next.add(0, sub)
            subscriptions = next
        }
        persist(plugins, subscriptions, required = true)
        MusicFreeImportSummary(imported, sub, failed)
    }

    suspend fun importScript(
        script: String,
        sourceURL: String? = null,
        fallbackName: String = "MusicFree 插件",
    ): MusicFreePluginConfig {
        val trimmed = script.trim()
        require(trimmed.isNotEmpty()) { "脚本内容为空" }
        require(trimmed.toByteArray(Charsets.UTF_8).size <= 2 * 1024 * 1024) { "脚本体积过大（上限 2 MB）" }
        val probe = MusicFreeRuntime.probe(trimmed, fallbackName)
        val effUrl = sourceURL ?: probe.srcUrl
        val existing = plugins.firstOrNull {
            (!effUrl.isNullOrBlank() && it.sourceURL == effUrl) || it.name.equals(probe.platform, ignoreCase = true)
        }
        val cfg = MusicFreePluginConfig(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = probe.platform,
            version = probe.version,
            author = probe.author,
            srcUrl = probe.srcUrl,
            sourceURL = effUrl,
            script = trimmed,
            enabled = existing?.enabled ?: true,
            capabilities = probe.capabilities,
            supportedSearchType = probe.supportedSearchType,
            addedAt = System.currentTimeMillis(),
        )
        withContext(Dispatchers.Main) {
            val next = plugins.toMutableList()
            val idx = next.indexOfFirst { it.id == cfg.id }
            if (idx >= 0) next[idx] = cfg else next.add(0, cfg)
            plugins = next
        }
        withContext(Dispatchers.IO) { persist(plugins, subscriptions, required = true) }
        return cfg
    }

    suspend fun refresh(cfg: MusicFreePluginConfig): MusicFreePluginConfig {
        val u = cfg.sourceURL ?: cfg.srcUrl
        require(!u.isNullOrBlank()) { "该插件为本地导入，没有可更新的源链接" }
        return importFromURL(u).plugins.firstOrNull() ?: error("更新失败")
    }

    suspend fun refreshSubscription(sub: MusicFreeSubscription): MusicFreeImportSummary = importFromURL(sub.url)

    fun setEnabled(id: String, on: Boolean) {
        plugins = plugins.map { if (it.id == id) it.copy(enabled = on) else it }
        save()
    }

    fun promote(id: String) {
        val idx = plugins.indexOfFirst { it.id == id }
        if (idx <= 0) return
        val next = plugins.toMutableList()
        val item = next.removeAt(idx)
        next.add(0, item)
        plugins = next
        save()
    }

    fun remove(id: String) {
        plugins = plugins.filterNot { it.id == id }
        save()
    }

    fun removeSubscription(id: String) {
        subscriptions = subscriptions.filterNot { it.id == id }
        save()
    }
}
