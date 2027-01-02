package com.iduanju.jiebudiao.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

data class HomeFolder(
    val id: String,
    val name: String,
    val icon: String = "folder",
    val sourceKeys: List<String> = emptyList(),
    val lastActiveKey: String? = null,
    val locked: Boolean = false,
    /** Non-null only for folders auto-created from a plugin manifest `homeGroup`. */
    val groupKey: String? = null,
)

/** Public hygiene: optional player device override "did,iid" — never hard-coded. */
class SettingsStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("idj", Context.MODE_PRIVATE)

    internal val skins = SkinStore(File(ctx.noBackupFilesDir, "skins"), sp)
    internal val wallpaper by lazy { WallpaperStore(ctx.applicationContext) }

    var showMangaTab by mutableStateOf(sp.getBoolean("stv.home.showManga", true))
        private set
    var doubleBackToExit by mutableStateOf(sp.getBoolean(KEY_DOUBLE_BACK_TO_EXIT, true))
        private set
    var showNovelTab by mutableStateOf(sp.getBoolean("stv.home.showNovel", true))
        private set
    var showMusicTab by mutableStateOf(sp.getBoolean("stv.home.showMusic", true))
        private set
    var showAudiobookTab by mutableStateOf(sp.getBoolean("stv.home.showAudiobook", true))
        private set
    var showTVBoxTab by mutableStateOf(sp.getBoolean("stv.home.showTVBox", false))
        private set
    var showSportsTab by mutableStateOf(sp.getBoolean("stv.home.showSports", true))
        private set
    var enableCMS by mutableStateOf(sp.getBoolean("stv.sources.enableCMS", false))
        private set
    /** Default OFF: prevents untrusted TVBox spider JARs from executing native code or writing .so files unless opted in. */
    var allowTVBoxJar by mutableStateOf(sp.getBoolean("stv.tvbox.allowJar", false))
        private set
    /** Default ON: blocks TVBox JAR archives that bundle native .so / ELF binaries. */
    var blockTVBoxJarSo by mutableStateOf(sp.getBoolean("stv.tvbox.blockJarSo", true))
        private set
    var homeOrder by mutableStateOf<List<String>>(readStringList(KEY_HOME_ORDER))
        private set
    var homeOrderCustomized by mutableStateOf(sp.getBoolean(KEY_HOME_ORDER_CUSTOMIZED, false))
        private set
    var homeHidden by mutableStateOf<Set<String>>(readStringList(KEY_HOME_HIDDEN).toSet() - "hongguo")
        private set
    var homeFolders by mutableStateOf<List<HomeFolder>>(readFolders())
        private set
    /** Auto-group keys the user dissolved; automatic grouping must not recreate them. */
    var dismissedHomeGroups by mutableStateOf(readStringList(KEY_DISMISSED_HOME_GROUPS))
        private set
    var homeAliases by mutableStateOf<Map<String, String>>(readStringMap(KEY_HOME_ALIASES))
        private set
    var pinnedSearchSources by mutableStateOf<List<String>>(readStringList(KEY_PINNED_SEARCH))
        private set
    var unlockedFolderIds by mutableStateOf<Set<String>>(emptySet())
        private set

    fun updateShowMangaTab(on: Boolean) { showMangaTab = on; sp.edit().putBoolean("stv.home.showManga", on).apply() }
    fun updateDoubleBackToExit(on: Boolean) {
        doubleBackToExit = on
        sp.edit().putBoolean(KEY_DOUBLE_BACK_TO_EXIT, on).apply()
    }
    fun updateShowNovelTab(on: Boolean) { showNovelTab = on; sp.edit().putBoolean("stv.home.showNovel", on).apply() }
    fun updateShowMusicTab(on: Boolean) { showMusicTab = on; sp.edit().putBoolean("stv.home.showMusic", on).apply() }
    fun updateShowAudiobookTab(on: Boolean) { showAudiobookTab = on; sp.edit().putBoolean("stv.home.showAudiobook", on).apply() }
    fun updateShowTVBoxTab(on: Boolean) { showTVBoxTab = on; sp.edit().putBoolean("stv.home.showTVBox", on).apply() }
    fun updateShowSportsTab(on: Boolean) { showSportsTab = on; sp.edit().putBoolean("stv.home.showSports", on).apply() }
    fun updateEnableCMS(on: Boolean) { enableCMS = on; sp.edit().putBoolean("stv.sources.enableCMS", on).apply() }
    fun updateAllowTVBoxJar(on: Boolean) { allowTVBoxJar = on; sp.edit().putBoolean("stv.tvbox.allowJar", on).apply() }
    fun updateBlockTVBoxJarSo(on: Boolean) { blockTVBoxJarSo = on; sp.edit().putBoolean("stv.tvbox.blockJarSo", on).apply() }

    fun isHiddenOnHome(key: String): Boolean = key != "hongguo" && key in homeHidden

    fun setHomeHidden(key: String, hidden: Boolean) {
        if (key == "hongguo") return
        val next = if (hidden) homeHidden + key else homeHidden - key
        if (next == homeHidden) return
        homeHidden = next
        writeStringList(KEY_HOME_HIDDEN, next.sorted())
    }

    fun setHomeHiddenBatch(keys: Collection<String>, hidden: Boolean) {
        val valid = keys.filter { it != "hongguo" }
        if (valid.isEmpty()) return
        val next = if (hidden) homeHidden + valid else homeHidden - valid.toSet()
        if (next == homeHidden) return
        homeHidden = next
        writeStringList(KEY_HOME_HIDDEN, next.sorted())
    }

    fun clearHomeHidden() {
        if (homeHidden.isEmpty()) return
        homeHidden = emptySet()
        sp.edit().remove(KEY_HOME_HIDDEN).apply()
    }

    fun orderedKeys(activeKeys: List<String>): List<String> {
        val order = homeOrder
        if (order.isEmpty()) return activeKeys
        val rank = HashMap<String, Int>(order.size)
        order.forEachIndexed { idx, k -> rank.putIfAbsent(k, idx) }
        val known = activeKeys.filter { it in rank }.sortedBy { rank[it]!! }
        val fresh = activeKeys.filter { it !in rank }
        return known + fresh
    }

    fun updateHomeOrder(orderedVisibleKeys: List<String>, customized: Boolean) {
        val visibleSet = orderedVisibleKeys.toHashSet()
        val hiddenSaved = homeOrder.filter { it !in visibleSet }
        replaceHomeOrder(orderedVisibleKeys + hiddenSaved, customized)
    }

    fun replaceHomeOrder(order: List<String>, customized: Boolean) {
        val custom = customized && order.isNotEmpty()
        if (order == homeOrder && custom == homeOrderCustomized) return
        homeOrder = order
        homeOrderCustomized = custom
        val editor = sp.edit()
        if (order.isEmpty()) editor.remove(KEY_HOME_ORDER).remove(KEY_HOME_ORDER_CUSTOMIZED)
        else editor.putString(KEY_HOME_ORDER, org.json.JSONArray(order).toString()).putBoolean(KEY_HOME_ORDER_CUSTOMIZED, custom)
        editor.apply()
    }

    private fun readStringList(key: String): List<String> = runCatching {
        val arr = org.json.JSONArray(sp.getString(key, "[]") ?: "[]")
        buildList { for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let(::add) }
    }.getOrDefault(emptyList())

    private fun writeStringList(key: String, values: List<String>) {
        sp.edit().putString(key, org.json.JSONArray(values).toString()).apply()
    }

    fun reloadFromPrefs() {
        skins.reloadSelection()
        prefetch = sp.getBoolean("prefetchEnabled", true)
        showMangaTab = sp.getBoolean("stv.home.showManga", true)
        doubleBackToExit = sp.getBoolean(KEY_DOUBLE_BACK_TO_EXIT, true)
        showNovelTab = sp.getBoolean("stv.home.showNovel", true)
        showMusicTab = sp.getBoolean("stv.home.showMusic", true)
        showAudiobookTab = sp.getBoolean("stv.home.showAudiobook", true)
        showTVBoxTab = sp.getBoolean("stv.home.showTVBox", false)
        enableCMS = sp.getBoolean("stv.sources.enableCMS", false)
        allowTVBoxJar = sp.getBoolean("stv.tvbox.allowJar", false)
        blockTVBoxJarSo = sp.getBoolean("stv.tvbox.blockJarSo", true)
        homeOrder = readStringList(KEY_HOME_ORDER)
        homeOrderCustomized = sp.getBoolean(KEY_HOME_ORDER_CUSTOMIZED, false)
        homeHidden = readStringList(KEY_HOME_HIDDEN).toSet() - "hongguo"
        homeFolders = readFolders()
        dismissedHomeGroups = readStringList(KEY_DISMISSED_HOME_GROUPS)
        homeAliases = readStringMap(KEY_HOME_ALIASES)
        pinnedSearchSources = readStringList(KEY_PINNED_SEARCH)
    }

    fun displayLabel(key: String, fallback: String): String =
        homeAliases[key]?.takeIf { it.isNotBlank() } ?: fallback

    fun setSourceAlias(key: String, alias: String?) {
        val clean = alias?.trim().orEmpty().take(24)
        val next = LinkedHashMap(homeAliases)
        if (clean.isEmpty()) next.remove(key) else next[key] = clean
        homeAliases = next
        writeStringMap(KEY_HOME_ALIASES, next)
    }

    fun setHomeAliasesBulk(incoming: Map<String, String>) {
        if (incoming.isEmpty()) return
        val next = LinkedHashMap(homeAliases)
        incoming.forEach { (k, v) ->
            val nk = normalizeHomeKey(k)
            val cv = v.trim().take(24)
            if (nk.isNotEmpty() && cv.isNotEmpty()) next[nk] = cv
        }
        homeAliases = next
        writeStringMap(KEY_HOME_ALIASES, next)
    }

    fun createFolder(name: String, icon: String = "folder", sourceKeys: List<String>, locked: Boolean = false, insertNearKey: String? = null): HomeFolder {
        val cleanName = name.trim().take(20).ifEmpty { "新建文件夹" }
        val normKeys = sourceKeys.map(::normalizeHomeKey).filter { it.isNotBlank() }.distinct()
        val fid = "f_" + java.util.UUID.randomUUID().toString().replace("-", "").take(8)
        val cleanedExisting = homeFolders.map { f ->
            f.copy(sourceKeys = f.sourceKeys.filterNot { it in normKeys })
        }.filter { it.sourceKeys.isNotEmpty() }
        val folder = HomeFolder(id = fid, name = cleanName, icon = icon, sourceKeys = normKeys, lastActiveKey = normKeys.firstOrNull(), locked = locked)
        val nextFolders = cleanedExisting + folder
        homeFolders = nextFolders
        if (locked) unlockedFolderIds = unlockedFolderIds - fid
        writeFolders(nextFolders)
        setHomeHiddenBatch(normKeys, false)

        val token = "folder:$fid"
        val curOrder = homeOrder.toMutableList()
        val idx = insertNearKey?.let { curOrder.indexOf(it) } ?: -1
        if (idx >= 0) curOrder.add(idx, token) else curOrder.add(0, token)
        homeOrder = curOrder
        writeStringList(KEY_HOME_ORDER, curOrder)
        return folder
    }

    private fun autoGroupRegistry(key: String, declared: String?): Pair<String, String> = when (key) {
        "uhd" -> "4K" to "film"
        "live" -> "直播" to "live"
        "shortdrama" -> "短剧" to "bolt"
        "comic" -> "漫画" to "comic"
        "video" -> "影视" to "film"
        "cms" -> "采集站" to "server"
        else -> (declared?.trim()?.take(20)?.ifEmpty { null } ?: key) to "folder"
    }

    /**
     * 顶栏自动组（与桌面 Rust 同一规则）：仅首次安装加入、更新改组时迁移；
     * 不做启动纠偏，用户手动移出/改名/排序不受影响。无声明插件直接返回（走原有平铺/类型折叠）。
     */
    fun applyAutoHomeGroup(prevKey: String?, newKey: String?, declaredLabel: String?, pluginId: String) {
        if (prevKey != null && prevKey == newKey) return
        val norm = normalizeHomeKey(pluginId)
        var folders = homeFolders
        var order = homeOrder
        var dirty = false
        fun persist() {
            homeFolders = folders
            writeFolders(folders)
            homeOrder = order
            writeStringList(KEY_HOME_ORDER, order)
        }
        if (prevKey != null && prevKey != newKey) {
            val idx = folders.indexOfFirst { it.groupKey == prevKey }
            if (idx >= 0 && norm in folders[idx].sourceKeys) {
                val rem = folders[idx].sourceKeys.filterNot { it == norm }
                if (rem.isEmpty()) {
                    val gone = folders[idx]
                    folders = folders.filterIndexed { i, _ -> i != idx }
                    order = order.filterNot { it == "folder:${gone.id}" }
                } else {
                    folders = folders.mapIndexed { i, f ->
                        if (i == idx) f.copy(sourceKeys = rem, lastActiveKey = f.lastActiveKey?.takeIf { it in rem } ?: rem.first()) else f
                    }
                }
                dirty = true
            }
        }
        if (newKey == null) {
            if (dirty) persist()
            return
        }
        if (newKey in dismissedHomeGroups) {
            if (dirty) persist()
            return
        }
        if (folders.any { norm in it.sourceKeys }) {
            if (dirty) persist()
            return
        }
        val existingIdx = folders.indexOfFirst { it.groupKey == newKey }
        folders = if (existingIdx >= 0) {
            folders.mapIndexed { i, f ->
                if (i == existingIdx && norm !in f.sourceKeys) f.copy(sourceKeys = f.sourceKeys + norm) else f
            }
        } else {
            val (name, icon) = autoGroupRegistry(newKey, declaredLabel)
            val folder = HomeFolder(
                id = "f_grp_$newKey", name = name, icon = icon,
                sourceKeys = listOf(norm), lastActiveKey = norm, locked = false, groupKey = newKey,
            )
            val tok = "folder:${folder.id}"
            if (tok !in order) order = order + tok
            folders + folder
        }
        persist()
        setHomeHidden(norm, false)
    }

    fun setDismissedHomeGroupsBulk(list: List<String>) {
        dismissedHomeGroups = list.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        writeStringList(KEY_DISMISSED_HOME_GROUPS, dismissedHomeGroups)
    }

    fun updateFolder(updated: HomeFolder) {
        val current = homeFolders.firstOrNull { it.id == updated.id }
        if (current?.locked == true && !updated.locked && updated.id !in unlockedFolderIds) return
        val normKeys = updated.sourceKeys.map(::normalizeHomeKey).filter { it.isNotBlank() }.distinct()
        if (normKeys.isEmpty()) {
            dissolveFolder(updated.id, foldMembers = false)
            return
        }
        val cleanName = updated.name.trim().take(20).ifEmpty { "文件夹" }
        val resolvedLast = updated.lastActiveKey?.let(::normalizeHomeKey)?.takeIf { it in normKeys } ?: normKeys.first()
        val next = homeFolders.mapNotNull { f ->
            if (f.id == updated.id) {
                updated.copy(name = cleanName, sourceKeys = normKeys, lastActiveKey = resolvedLast)
            } else {
                val rem = f.sourceKeys.filterNot { it in normKeys }
                if (rem.isEmpty()) null else f.copy(sourceKeys = rem, lastActiveKey = f.lastActiveKey?.takeIf { it in rem } ?: rem.first())
            }
        }
        homeFolders = next
        if (updated.locked) unlockedFolderIds = unlockedFolderIds - updated.id
        writeFolders(next)
        setHomeHiddenBatch(normKeys, false)
    }

    fun replaceFoldersFromSync(folders: List<HomeFolder>) {
        val normalized = folders.mapNotNull { f ->
            val keys = f.sourceKeys.map(::normalizeHomeKey).filter { it.isNotBlank() }.distinct()
            if (keys.isEmpty()) null else f.copy(
                name = f.name.trim().take(20).ifEmpty { "文件夹" },
                sourceKeys = keys,
                lastActiveKey = f.lastActiveKey?.let(::normalizeHomeKey)?.takeIf { it in keys } ?: keys.first(),
            )
        }
        // 空列表也照写：同步结果里没有文件夹即表示全部删除
        homeFolders = normalized
        writeFolders(normalized)
    }

    fun moveSourceToFolder(sourceKey: String, folderId: String) {
        val norm = normalizeHomeKey(sourceKey)
        if (homeFolders.none { it.id == folderId }) return
        val next = homeFolders.mapNotNull { f ->
            if (f.id == folderId) {
                val keys = (f.sourceKeys.filterNot { it == norm } + norm).distinct()
                f.copy(sourceKeys = keys, lastActiveKey = norm)
            } else {
                val rem = f.sourceKeys.filterNot { it == norm }
                if (rem.isEmpty()) null else f.copy(sourceKeys = rem, lastActiveKey = f.lastActiveKey?.takeIf { it in rem } ?: rem.first())
            }
        }
        homeFolders = next
        writeFolders(next)
        setHomeHidden(norm, false)
    }

    fun removeSourceFromFolder(sourceKey: String) = removeSourcesFromFolders(setOf(sourceKey))

    internal fun removeSourcesFromFolders(sourceKeys: Set<String>) {
        val removed = sourceKeys.mapTo(HashSet(), ::normalizeHomeKey)
        val next = homeFolders.mapNotNull { folder ->
            val remaining = folder.sourceKeys.filterNot { it in removed }
            when {
                remaining.size == folder.sourceKeys.size -> folder
                remaining.isEmpty() -> null
                else -> folder.copy(sourceKeys = remaining, lastActiveKey = folder.lastActiveKey?.takeIf { it in remaining } ?: remaining.first())
            }
        }
        if (next != homeFolders) {
            val aliveTokens = next.map { "folder:${it.id}" }.toSet()
            homeFolders = next
            writeFolders(next)
            val cleanedOrder = homeOrder.filter { !it.startsWith("folder:") || it in aliveTokens }
            if (cleanedOrder != homeOrder) {
                homeOrder = cleanedOrder
                writeStringList(KEY_HOME_ORDER, cleanedOrder)
            }
        }
    }

    fun reorderFolderSources(folderId: String, orderedKeys: List<String>) {
        val folder = homeFolders.firstOrNull { it.id == folderId } ?: return
        if (folder.locked && folderId !in unlockedFolderIds) return
        val visible = orderedKeys.toSet()
        if (visible.size != orderedKeys.size || !folder.sourceKeys.containsAll(visible)) return
        val sorted = orderedKeys.iterator()
        val keys = folder.sourceKeys.map { if (it in visible) sorted.next() else it }
        if (keys == folder.sourceKeys) return
        homeFolders = homeFolders.map { if (it.id == folderId) it.copy(sourceKeys = keys) else it }
        writeFolders(homeFolders)
    }

    fun setFolderLastActive(folderId: String, sourceKey: String) {
        val norm = normalizeHomeKey(sourceKey)
        val next = homeFolders.map { f ->
            if (f.id == folderId && f.lastActiveKey != norm) f.copy(lastActiveKey = norm) else f
        }
        if (next != homeFolders) {
            homeFolders = next
            writeFolders(next)
        }
    }

    fun dissolveFolder(folderId: String, foldMembers: Boolean = false) {
        val target = homeFolders.firstOrNull { it.id == folderId } ?: return
        // 解散自动组时记住组名，之后同组新插件安装不再自动重建。
        target.groupKey?.let { gk ->
            if (gk !in dismissedHomeGroups) {
                dismissedHomeGroups = dismissedHomeGroups + gk
                writeStringList(KEY_DISMISSED_HOME_GROUPS, dismissedHomeGroups)
            }
        }
        val next = homeFolders.filterNot { it.id == folderId }
        homeFolders = next
        unlockedFolderIds = unlockedFolderIds - folderId
        writeFolders(next)
        val token = "folder:$folderId"
        val curOrder = homeOrder.toMutableList()
        val pos = curOrder.indexOf(token)
        if (pos >= 0) {
            curOrder.removeAt(pos)
            val toInsert = target.sourceKeys.filterNot { it in curOrder }
            curOrder.addAll(pos.coerceAtMost(curOrder.size), toInsert)
            homeOrder = curOrder
            writeStringList(KEY_HOME_ORDER, curOrder)
        }
        if (foldMembers) setHomeHiddenBatch(target.sourceKeys, true)
    }

    fun markFolderUnlocked(folderId: String, unlocked: Boolean = true) {
        unlockedFolderIds = if (unlocked) unlockedFolderIds + folderId else unlockedFolderIds - folderId
    }

    fun relockFolders() {
        if (unlockedFolderIds.isNotEmpty()) unlockedFolderIds = emptySet()
    }

    fun isPinnedSearch(sourceKey: String): Boolean = sourceKey in pinnedSearchSources

    fun togglePinnedSearch(sourceKey: String) {
        val next = if (sourceKey in pinnedSearchSources) pinnedSearchSources - sourceKey else listOf(sourceKey) + pinnedSearchSources
        pinnedSearchSources = next
        writeStringList(KEY_PINNED_SEARCH, next)
    }

    fun setPinnedSearchSourcesBulk(list: List<String>) {
        pinnedSearchSources = list.distinct()
        writeStringList(KEY_PINNED_SEARCH, pinnedSearchSources)
    }

    private fun readFolders(): List<HomeFolder> = runCatching {
        val arr = org.json.JSONArray(sp.getString(KEY_HOME_FOLDERS, "[]") ?: "[]")
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val name = o.optString("name").trim()
                if (id.isEmpty() || name.isEmpty()) continue
                val ks = o.optJSONArray("sourceKeys")?.let { ka ->
                    (0 until ka.length()).mapNotNull { ka.optString(it).takeIf(String::isNotBlank)?.let(::normalizeHomeKey) }.distinct()
                }.orEmpty()
                if (ks.isEmpty()) continue
                val last = o.optString("lastActiveKey").takeIf { it.isNotBlank() }?.let(::normalizeHomeKey)
                add(HomeFolder(id = id, name = name, icon = o.optString("icon", "folder").ifBlank { "folder" }, sourceKeys = ks, lastActiveKey = last ?: ks.first(), locked = o.optBoolean("locked", false), groupKey = o.optString("groupKey").trim().lowercase().takeIf { it.isNotEmpty() }))
            }
        }
    }.getOrDefault(emptyList())

    private fun writeFolders(list: List<HomeFolder>) {
        val arr = org.json.JSONArray()
        for (f in list) {
            arr.put(org.json.JSONObject()
                .put("id", f.id)
                .put("name", f.name)
                .put("icon", f.icon)
                .put("sourceKeys", org.json.JSONArray(f.sourceKeys))
                .put("lastActiveKey", f.lastActiveKey ?: "")
                .put("locked", f.locked)
                .put("groupKey", f.groupKey ?: ""))
        }
        sp.edit().putString(KEY_HOME_FOLDERS, arr.toString()).apply()
    }

    private fun readStringMap(key: String): Map<String, String> = runCatching {
        val obj = org.json.JSONObject(sp.getString(key, "{}") ?: "{}")
        val out = LinkedHashMap<String, String>()
        val iter = obj.keys()
        while (iter.hasNext()) {
            val k = iter.next()
            val v = obj.optString(k).trim()
            if (k.isNotBlank() && v.isNotBlank()) out[normalizeHomeKey(k)] = v
        }
        out
    }.getOrDefault(emptyMap())

    private fun writeStringMap(key: String, map: Map<String, String>) {
        val obj = org.json.JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        sp.edit().putString(key, obj.toString()).apply()
    }

    companion object {
        internal const val KEY_SKIN_ID = "appearance_skin_id"
        private const val KEY_DOUBLE_BACK_TO_EXIT = "stv.home.doubleBackToExit"
        private const val KEY_HOME_ORDER = "stv.home.sourceOrder"
        private const val KEY_HOME_ORDER_CUSTOMIZED = "stv.home.orderCustomized"
        private const val KEY_HOME_HIDDEN = "stv.home.hiddenSources"
        private const val KEY_HOME_FOLDERS = "stv.home.folders"
        private const val KEY_DISMISSED_HOME_GROUPS = "stv.home.dismissedGroups"
        private const val KEY_HOME_ALIASES = "stv.home.sourceAliases"
        private const val KEY_PINNED_SEARCH = "stv.search.pinnedSources"

        fun normalizeHomeKey(raw: String): String {
            val t = raw.trim()
            if (t.startsWith("folder:")) return t
            if (t.startsWith("site:")) return t.removePrefix("site:")
            if (t.startsWith("builtin:")) return t.removePrefix("builtin:")
            if (t.startsWith("plugin:") || t.startsWith("cms:")) return t
            if (t in setOf("hongguo", "channels", "manga", "novel", "music")) return t
            if (t.startsWith("cms_")) return "cms:$t"
            return "plugin:$t"
        }
    }

    fun playerDeviceOverride(): Pair<String, String>? {
        val s = sp.getString("hg.purePlayerDevice", null) ?: return null
        val p = s.split(",", limit = 2).map { it.trim() }
        return if (p.size == 2 && p[0].isNotEmpty() && p[1].isNotEmpty()) p[0] to p[1] else null
    }

    fun setPlayerDeviceOverride(did: String?, iid: String?) {
        if (did.isNullOrBlank() || iid.isNullOrBlank()) sp.edit().remove("hg.purePlayerDevice").apply()
        else sp.edit().putString("hg.purePlayerDevice", "$did,$iid").apply()
    }

    /** Developer option: let the player/media download follow the system proxy (default off = iOS parity). */
    var playerUsesSystemProxy: Boolean
        get() = sp.getBoolean("dev.playerSystemProxy", false)
        set(v) { sp.edit().putBoolean("dev.playerSystemProxy", v).apply(); com.iduanju.jiebudiao.core.hongguo.HGNet.playerUsesSystemProxy = v }

    var adStripEnabled: Boolean
        get() = sp.getBoolean("stv.hls.adstrip", sp.getBoolean("adStrip", true))
        set(v) { sp.edit().putBoolean("stv.hls.adstrip", v).apply() }

    private var prefetch by mutableStateOf(sp.getBoolean("prefetchEnabled", true))
    var prefetchEnabled: Boolean
        get() = prefetch
        set(value) {
            prefetch = value
            sp.edit().putBoolean("prefetchEnabled", value).apply()
        }

    var playbackCacheMB: Int
        get() = sp.getInt("playbackCacheMB", 600).coerceIn(100, 2000)
        set(v) { sp.edit().putInt("playbackCacheMB", v.coerceIn(100, 2000)).apply() }

    var danmakuArea: Float
        get() = sp.getFloat("danmakuArea", 1f / 3f)
        set(v) { sp.edit().putFloat("danmakuArea", v).apply() }
}
