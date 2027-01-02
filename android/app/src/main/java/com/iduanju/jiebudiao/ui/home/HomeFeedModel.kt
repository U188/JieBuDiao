package com.iduanju.jiebudiao.ui.home

import com.iduanju.jiebudiao.IdjApp
import androidx.compose.runtime.mutableStateMapOf
import com.iduanju.jiebudiao.core.cms.CMSCategory
import com.iduanju.jiebudiao.data.HomeFolder
import com.iduanju.jiebudiao.data.SettingsStore
import com.iduanju.jiebudiao.plugin.PluginStore

/** 首页数据模型（原 HomeScreen.kt 中的页面列表、顶栏条目与插件子榜），手机端与电视端共用。 */

internal enum class HomePageKind(val label: String) {
    BUILTIN("内置"), CMS("采集站"), PLUGIN("插件"), FEATURE("功能");
    val isImported: Boolean get() = this == CMS || this == PLUGIN
}

/** One home page: a built-in source, a 采集站 or a plugin. [key] is stable across label / order changes. */
internal data class HomePageRef(
    val key: String,
    val rawLabel: String,
    val target: Any,
    val kind: HomePageKind,
) {
    val label: String get() = IdjApp.instance.settings.displayLabel(key, rawLabel)
    val canHideFromHome: Boolean get() = key != "empty-plugins"
}

/**
 * Plugin types that collapse into ONE top-bar entry (the big category); each plugin inside
 * becomes a subcategory switched from the second row, keeping the top bar short no matter
 * how many plugins of that type are installed. Other types (e.g. video, CMS sites) stay flat.
 */
internal enum class HomeTypeGroup(val type: String, val label: String, val icon: String) {
    SHORTDRAMA("shortdrama", "短剧", "bolt"),
    VIDEO("video", "4K影院", "film"),
    LIVE("live", "直播", "live"),
    COMIC("comic", "漫画", "comic");

    companion object {
        fun ofType(type: String?): HomeTypeGroup? = entries.firstOrNull { it.type == type }
        fun ofPage(page: HomePageRef): HomeTypeGroup? =
            ofType((page.target as? PluginStore.Installed)?.type)
    }
}

/** Last plugin picked inside each type group, so tapping the big category restores it. */
internal object HomeTypeGroupLastActive {
    val map = mutableStateMapOf<String, String>()
}

/** Pure grouping: pages of one collapsible type become a single big category (>= 2 visible members). */
internal fun buildTypeGroups(
    pages: List<HomePageRef>,
    excludedKeys: Set<String>,
): Map<HomeTypeGroup, List<HomePageRef>> {
    val byGroup = LinkedHashMap<HomeTypeGroup, MutableList<HomePageRef>>()
    for (p in pages) {
        if (p.key in excludedKeys) continue
        val g = HomeTypeGroup.ofPage(p) ?: continue
        byGroup.getOrPut(g) { mutableListOf() }.add(p)
    }
    return byGroup.filterValues { it.size >= 2 }
}

/**
 * Order top-bar tokens by the persisted home order. A type-group token ranks by its own
 * persisted position if pinned/ordered before, else by its earliest member's position,
 * else after all known tokens (stable in raw order).
 */
internal fun orderTopTokens(
    tokens: List<String>,
    homeOrder: List<String>,
    groupMembers: Map<String, List<String>>,
): List<String> {
    val rank = HashMap<String, Int>(homeOrder.size)
    homeOrder.forEachIndexed { idx, k -> rank.putIfAbsent(k, idx) }
    fun tokenRank(tok: String): Int {
        rank[tok]?.let { return it }
        val members = groupMembers[tok].orEmpty()
        return members.mapNotNull { rank[it] }.minOrNull() ?: Int.MAX_VALUE
    }
    return tokens.withIndex().sortedWith(compareBy({ tokenRank(it.value) }, { it.index })).map { it.value }
}

internal sealed interface HomeTopEntry {
    val token: String
    data class Source(val page: HomePageRef) : HomeTopEntry {
        override val token: String get() = page.key
    }
    data class Folder(val folder: com.iduanju.jiebudiao.data.HomeFolder, val members: List<HomePageRef>) : HomeTopEntry {
        override val token: String get() = "folder:" + folder.id
    }
    /** Built-in big category for one plugin type; members are switched from the second row. Not persisted. */
    data class Group(val group: HomeTypeGroup, val members: List<HomePageRef>) : HomeTopEntry {
        override val token: String get() = "type:" + group.type
    }
}

internal fun <Item> List<Item>.moved(from: Int, to: Int): List<Item> =
    if (from == to) this else toMutableList().apply { add(to, removeAt(from)) }

internal fun SettingsStore.moveChannel(entries: List<HomeTopEntry>, parent: HomeTopEntry?, from: Int, to: Int) {
    if (parent is HomeTopEntry.Folder) {
        reorderFolderSources(parent.folder.id, parent.members.moved(from, to).map { it.key })
        return
    }
    val top = if (parent == null) entries.moved(from, to) else entries
    val order = buildList {
        for (entry in top) {
            add(entry.token)
            if (entry is HomeTopEntry.Group) {
                val members = if (entry == parent) entry.members.moved(from, to) else entry.members
                members.mapTo(this) { it.key }
            }
        }
    }
    updateHomeOrder(order, customized = parent == null || homeOrderCustomized)
}

private val HomeTopEntry.isShortDrama: Boolean
    get() = when (this) {
        is HomeTopEntry.Group -> group == HomeTypeGroup.SHORTDRAMA
        is HomeTopEntry.Folder -> folder.groupKey == HomeTypeGroup.SHORTDRAMA.type
        is HomeTopEntry.Source -> HomeTypeGroup.ofPage(page) == HomeTypeGroup.SHORTDRAMA
    }

private val HomeTopEntry.isNamedShortDramaFolder: Boolean
    get() = this is HomeTopEntry.Folder && folder.groupKey == null && folder.name == HomeTypeGroup.SHORTDRAMA.label &&
        members.none { page -> HomeTypeGroup.ofPage(page)?.let { it != HomeTypeGroup.SHORTDRAMA } == true }

private fun List<HomeTopEntry>.shortDramaFirst(): List<HomeTopEntry> {
    val pinned = firstOrNull { it is HomeTopEntry.Group && it.isShortDrama }
        ?: firstOrNull { it is HomeTopEntry.Folder && it.isShortDrama }
        ?: firstOrNull { it.isShortDrama }
        ?: firstOrNull { it.isNamedShortDramaFolder } ?: return this
    if (pinned === first()) return this
    return listOf(pinned) + (this - pinned)
}

internal fun homeTopBarEntries(allManageable: List<HomePageRef> = allManageableHomePages()): List<HomeTopEntry> {
    val settings = IdjApp.instance.settings
    val byKey = allManageable.associateBy { it.key }
    val claimed = HashSet<String>()
    val validFolders = LinkedHashMap<String, Pair<com.iduanju.jiebudiao.data.HomeFolder, List<HomePageRef>>>()

    for (f in settings.homeFolders) {
        val members = f.sourceKeys.mapNotNull { k ->
            val p = byKey[k]
            if (p != null && claimed.add(k)) p else null
        }
        if (members.isNotEmpty()) {
            validFolders[f.id] = f to members
        }
    }

    // Built-in type big-categories (短剧 / 4K影院 / 直播 / 漫画): collapse unclaimed, visible plugins
    // of one collapsible type into a single top-bar entry instead of one tab per plugin.
    val folderClaimed = claimed.toSet()
    val visibleUnclaimed = allManageable.filter { it.key !in folderClaimed && !settings.isHiddenOnHome(it.key) }
    val typeGroups = buildTypeGroups(visibleUnclaimed, emptySet())
    val groupByMemberKey = HashMap<String, HomeTypeGroup>()
    for ((g, members) in typeGroups) {
        members.forEach { groupByMemberKey[it.key] = g }
        claimed.addAll(members.map { it.key })
    }

    val rawTokens = ArrayList<String>()
    val seen = HashSet<String>()
    for (f in settings.homeFolders) {
        if (f.id in validFolders) {
            val tok = "folder:${f.id}"
            if (seen.add(tok)) rawTokens += tok
        }
    }
    for (p in allManageable) {
        if (p.key in folderClaimed) continue
        val g = groupByMemberKey[p.key]
        if (g != null) {
            val tok = "type:${g.type}"
            if (seen.add(tok)) rawTokens += tok
        } else if (!settings.isHiddenOnHome(p.key)) {
            if (seen.add(p.key)) rawTokens += p.key
        }
    }

    val groupMembersByToken = typeGroups.mapKeys { "type:${it.key.type}" }.mapValues { (_, ms) -> ms.map { it.key } }
    val ordered = orderTopTokens(rawTokens, settings.homeOrder, groupMembersByToken)
    val out = ArrayList<HomeTopEntry>(ordered.size)
    for (tok in ordered) {
        if (tok.startsWith("folder:")) {
            val fid = tok.removePrefix("folder:")
            validFolders[fid]?.let { (f, m) -> out += HomeTopEntry.Folder(f, m) }
        } else if (tok.startsWith("type:")) {
            val g = HomeTypeGroup.ofType(tok.removePrefix("type:"))
            val ms = g?.let { typeGroups[it] }
            if (g != null && !ms.isNullOrEmpty()) out += HomeTopEntry.Group(g, ms)
        } else {
            byKey[tok]?.let { out += HomeTopEntry.Source(it) }
        }
    }
    if (out.isEmpty() && allManageable.isNotEmpty()) {
        out += HomeTopEntry.Source(allManageable.first())
    }
    return if (settings.homeOrderCustomized) out else out.shortDramaFirst()
}

/** All enabled sources/features eligible for Home, including folded ones, in user's persisted custom order. */
internal fun allManageableHomePages(): List<HomePageRef> {
    val app = IdjApp.instance
    val adult = app.cms.adultUnlocked
    fun built(s: HomeSource, kind: HomePageKind = HomePageKind.FEATURE) = HomePageRef(s.name, s.label, s, kind)
    val dynamicSources = buildList {
        app.plugins.visible(adult).filter {
            it.type == "video" || it.type == "shortdrama" ||
                (it.type == "live" && (it.capabilities == null || "home" in it.capabilities.orEmpty()))
        }
            .forEach { add(HomePageRef("plugin:" + it.id, it.name, it, HomePageKind.PLUGIN)) }
        if (app.settings.enableCMS) {
            app.cms.visibleSites.filterNot { it.origin.equals("TVBox", ignoreCase = true) || it.origin.startsWith("TVBox") }
                .forEach { add(HomePageRef("cms:" + it.key, it.name, it, HomePageKind.CMS)) }
        }
    }
    val raw = buildList {
        if (dynamicSources.isEmpty()) add(HomePageRef("empty-plugins", "发现", "empty-plugins", HomePageKind.FEATURE))
        else addAll(dynamicSources)
        if (app.settings.showMangaTab) add(built(HomeSource.manga, HomePageKind.FEATURE))
    }
    val byKey = raw.associateBy { it.key }
    return app.settings.orderedKeys(byKey.keys.toList()).mapNotNull { byKey[it] }
}

internal fun homePages(entries: List<HomeTopEntry> = homeTopBarEntries()): List<HomePageRef> {
    val settings = IdjApp.instance.settings
    val flat = buildList {
        for (e in entries) {
            when (e) {
                is HomeTopEntry.Source -> add(e.page)
                is HomeTopEntry.Folder -> {
                    if (!e.folder.locked || e.folder.id in settings.unlockedFolderIds) {
                        addAll(e.members)
                    }
                }
                is HomeTopEntry.Group -> addAll(e.members)
            }
        }
    }
    // Never fall back to `all`: when every available page belongs to a locked folder,
    // that would put a locked source back into the pager. HomeScreen expects a non-empty
    // page list, so provide the same safe placeholder used when no sources are installed.
    return visibleHomePagesOrPlaceholder(flat)
}

internal fun visibleHomePagesOrPlaceholder(visiblePages: List<HomePageRef>): List<HomePageRef> =
    visiblePages.ifEmpty { listOf(HomePageRef("empty-plugins", "发现", "empty-plugins", HomePageKind.FEATURE)) }

internal sealed interface PluginSubTab {
    val id: String
    val label: String
    data class Group(override val id: String, override val label: String, val boards: List<BoardSpec.Plugin>) : PluginSubTab
    data class ActorRank(val pluginId: String) : PluginSubTab {
        override val id get() = "actor:$pluginId"
        override val label get() = "剧星榜"
    }
}

internal object PluginEditorialCache {
    val categories = mutableStateMapOf<String, List<com.iduanju.jiebudiao.core.cms.CMSCategory>>()
    val selectedTab = mutableStateMapOf<String, Int>()
    fun invalidate(pluginId: String) {
        BoardCache.invalidate(pluginId)
        FeedGridCache.invalidate("plugin:$pluginId")
        categories.remove(pluginId)
        selectedTab.remove(pluginId)
    }

    fun clearAll() {
        BoardCache.clearAll()
        FeedGridCache.clearAll()
        categories.clear()
        selectedTab.clear()
        HomeCacheRevision.bump()
    }
}

internal fun liveShelfGroup(cats: List<CMSCategory>): String? {
    if (cats.size < 2) return null
    val group = cats.first().group?.takeIf { it.isNotBlank() } ?: return null
    return group.takeIf { cats.all { category -> category.group == group } }
}

internal fun buildPluginSubTabs(p: PluginStore.Installed, cats: List<CMSCategory>): List<PluginSubTab> {
    if (p.type == "live") {
        val group = liveShelfGroup(cats) ?: return emptyList()
        val boards = cats.map { BoardSpec.Plugin(p.id, it.id, it.name) }
        return listOf(PluginSubTab.Group(group, group, boards))
    }
    if (cats.isEmpty()) return emptyList()
    val groups = LinkedHashMap<String, Pair<String, MutableList<BoardSpec.Plugin>>>()
    fun addBoard(key: String, label: String, b: BoardSpec.Plugin) {
        groups.getOrPut(key) { label to mutableListOf() }.second.add(b)
    }

    val hasExplicitGroup = cats.any { !it.group.isNullOrBlank() }
    val dottedCount = cats.count { it.name.contains('·') }
    val rankCount = cats.count { it.isRank }

    when {
        hasExplicitGroup -> cats.forEach { c ->
            val g = c.group?.trim().orEmpty().ifEmpty { "推荐" }
            val tabLabel = if (g == "全部") "全部榜单" else g
            val raw = c.name.trim()
            val title = if (c.isRank && !raw.endsWith("榜")) "${raw}榜" else raw
            addBoard(g, tabLabel, BoardSpec.Plugin(p.id, c.id, title, c.isRank))
        }
        dottedCount >= 2 -> cats.forEach { c ->
            val parts = c.name.split('·', limit = 2).map { it.trim() }
            val g = if (parts.size == 2 && parts[0].isNotEmpty()) parts[0] else "全部"
            val suffix = if (parts.size == 2 && parts[1].isNotEmpty()) parts[1] else c.name.trim()
            val tabLabel = if (g == "全部") "全部榜单" else g
            val prefix = if (g == "全部") "" else g
            val rankSuffix = if (c.isRank && !suffix.endsWith("榜")) "${suffix}榜" else suffix
            addBoard(g, tabLabel, BoardSpec.Plugin(p.id, c.id, prefix + rankSuffix, c.isRank))
        }
        rankCount >= 2 -> cats.filter { it.isRank }.forEach { c ->
            val title = if (c.name.endsWith("榜")) c.name else "${c.name}榜"
            addBoard("榜单", "全部榜单", BoardSpec.Plugin(p.id, c.id, title, true))
        }
    }
    if (groups.isEmpty()) return emptyList()
    val out = mutableListOf<PluginSubTab>()
    groups.forEach { (k, pair) -> out += PluginSubTab.Group(k, pair.first, pair.second) }
    if (IdjApp.instance.plugins.hasCapability(p.id, "peopleRank")) {
        out += PluginSubTab.ActorRank(p.id)
    }
    return out
}
