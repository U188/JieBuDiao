package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.cms.CMSSite
import com.iduanju.jiebudiao.core.plugin.PluginSubscription
import com.iduanju.jiebudiao.data.CMSStore
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

@Composable
private fun CatalogRow(
    icon: ImageVector, title: String, subtitle: String, onOpen: () -> Unit,
    checked: Boolean? = null, trailing: @Composable RowScope.() -> Unit = {},
) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 66.dp).clickable(role = Role.Button, onClick = onOpen)
            .semantics { if (checked != null) selected = checked }.padding(vertical = 9.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (checked != null) GlassCheckbox(checked, null)
            if (LocalDensity.current.fontScale < 1.2f) PluginIcon(icon)
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.text)
                Text(subtitle, Modifier.padding(top = 3.dp), fontSize = 12.sp, lineHeight = 16.sp, color = colors.secondary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing()
    }
}

@Composable
private fun <T> ColumnScope.CatalogRows(
    catalog: PluginCatalog, rows: List<T>, keyOf: (T) -> String, footer: @Composable () -> Unit = {},
    row: @Composable (T) -> Unit,
) {
    val colors = IdjThemeColors
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = catalog.page.scroll,
        contentPadding = PaddingValues(top = 8.dp, bottom = 14.dp)) {
        if (rows.isEmpty()) item {
            EmptyWorkbenchCard(Icons.Outlined.SearchOff, "没有匹配的结果", "换个关键词或清除筛选。", "清除筛选") {
                if (catalog.searching) catalog.search("") else catalog.filter("all")
            }
        } else item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(21.dp)).background(colors.surface)) {
                rows.forEachIndexed { index, entry ->
                    key(keyOf(entry)) {
                        if (index > 0) Hairline(Modifier.padding(horizontal = 14.dp))
                        row(entry)
                    }
                }
            }
        }
        item { footer() }
    }
}

@Composable
private fun ColumnScope.EmptyCatalog(icon: ImageVector, title: String, description: String, action: String, onAdd: () -> Unit) {
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 16.dp)) {
        item { EmptyWorkbenchCard(icon, title, description, action, onAdd) }
    }
}

@Composable
internal fun ColumnScope.InstalledPluginList(
    browser: PluginBrowser, installed: List<PluginStore.Installed>, groups: Map<String, Int>, updates: Set<String>,
    loginIds: Set<String>, busy: Boolean, onDetails: (String) -> Unit, onUpdate: (String) -> Unit,
    onAdd: () -> Unit, runTask: (suspend () -> String) -> Unit,
) {
    if (installed.isEmpty()) {
        EmptyCatalog(Icons.Outlined.Extension, "还没有安装插件", "从本地文件导入，或从订阅中选择。", "添加插件", onAdd)
        return
    }
    val colors = IdjThemeColors
    val app = IdjApp.instance
    val store = app.plugins
    val catalog = browser.catalog
    val page = catalog.page
    val query = catalog.query.trim()
    val category = page.category
    val scoped = installed.filter { plugin ->
        (category == null || category == "all" || bucketKeyFor(plugin.type) == category) &&
            (query.isEmpty() || "${plugin.name} ${plugin.id} ${typeLabel(plugin.type)} ${originLabel(plugin.origin)}".contains(query, true))
    }
    fun needsLogin(id: String) = id in loginIds && app.pluginAccounts.profile(id) == null
    val updateCount = scoped.count { it.id in updates }
    val disabledCount = scoped.count { !it.enabled }
    val loginCount = scoped.count { needsLogin(it.id) }
    val labels = linkedMapOf("all" to "全部 ${scoped.size}", "updatable" to "可更新 $updateCount",
        "disabled" to "已停用 $disabledCount", "login" to "需登录 $loginCount")
    if (installed.any { it.adult }) labels["adult"] = "18+ ${scoped.count { it.adult }}"
    val matches = scoped.filter {
        when (page.filter) {
            "updatable" -> it.id in updates
            "disabled" -> !it.enabled
            "login" -> needsLogin(it.id)
            "adult" -> it.adult
            else -> true
        }
    }
    val rows = matches.pluginPage(page.number)
    val ids = matches.map { it.id }
    val pageIds = rows.map { it.id }
    LaunchedEffect(ids) { browser.selected = browser.selected.intersect(ids.toSet()) }
    PluginFilters(labels, page.filter) {
        if (page.filter != it) browser.selected = emptySet()
        catalog.filter(it)
    }
    if (installed.size > DirectPluginLimit || catalog.searching) {
        val title = when {
            catalog.searching -> "搜索结果"
            category != null && category != "all" -> bucketStyle(colors, category).label
            groups.isEmpty() -> bucketStyle(colors, bucketKeyFor(installed.first().type)).label
            else -> "全部插件"
        }
        PluginPager(page, title, matches.size, groups) {
            browser.manage(browser.managing && it != null)
            catalog.open(it)
        }
    }
    if (browser.managing && pageIds.isNotEmpty()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            GlassTextButton(if (browser.selected.containsAll(pageIds)) "取消本页" else "全选本页", fontSize = 13.sp) { browser.toggle(pageIds) }
            if (matches.size > PluginPageSize) {
                GlassTextButton(if (browser.selected.containsAll(ids)) "清空选择" else "全选匹配的 ${ids.size} 项", fontSize = 13.sp) { browser.toggle(ids) }
            }
        }
    }
    CatalogRows(catalog, rows, { it.id }) { plugin ->
        val id = plugin.id
        val style = bucketStyle(colors, bucketKeyFor(plugin.type))
        val tags = listOfNotNull(style.label, "v${plugin.version}", if (plugin.adult) "18+" else null,
            if (id !in loginIds) null else if (needsLogin(id)) "未登录" else "已登录")
        CatalogRow(style.icon, plugin.name, tags.joinToString(" · "),
            onOpen = { if (browser.managing) browser.toggle(listOf(id)) else onDetails(id) },
            checked = if (browser.managing) id in browser.selected else null) {
            if (!browser.managing) {
                if (id in updates) {
                    Box(Modifier.padding(end = 6.dp).clip(RoundedCornerShape(12.dp)).background(colors.selectionFill)
                        .clickable(enabled = !busy) { onUpdate(id) }.padding(horizontal = 9.dp, vertical = 9.dp)) {
                        Text("更新", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
                    }
                }
                GlassSwitch(plugin.enabled, { store.setEnabled(id, it) }, enabled = !busy, label = plugin.name)
            }
        }
    }
    if (browser.managing) PluginBatchBar(browser, ids, pageIds, busy, runTask)
}

@Composable
private fun PluginBatchBar(browser: PluginBrowser, ids: List<String>, pageIds: List<String>, busy: Boolean, runTask: (suspend () -> String) -> Unit) {
    val store = IdjApp.instance.plugins
    val colors = IdjThemeColors
    val selected = browser.selected.intersect(ids.toSet())
    val elsewhere = selected.count { it !in pageIds }
    var confirm by remember { mutableStateOf<String?>(null) }
    fun applySelection(action: String) {
        confirm = null
        browser.manage(false)
        runTask {
            val count = if (action == "卸载") store.removeBatch(selected) else store.setEnabledBatch(selected, action == "启用")
            "已$action $count 个插件"
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).background(colors.surface, RoundedCornerShape(20.dp))) {
        listOf("启用", "停用", "卸载").forEach { action ->
            GlassTextButton(action, Modifier.weight(1f), color = if (action == "卸载") colors.danger else colors.accent,
                enabled = !busy && selected.isNotEmpty()) {
                if (action == "卸载" || elsewhere > 0) confirm = action else applySelection(action)
            }
        }
    }
    confirm?.let { action ->
        val scope = if (elsewhere > 0) "其中 $elsewhere 个不在本页。" else ""
        GlassConfirm({ confirm = null }, "$action ${selected.size} 个插件？", action, { applySelection(action) },
            message = scope + if (action == "卸载") "卸载后将移除插件及本地数据，保留订阅。" else "仅更改已选插件的启用状态。",
            destructive = action == "卸载", confirmEnabled = selected.isNotEmpty() && !busy)
    }
}

@Composable
internal fun ColumnScope.SubscriptionList(
    catalog: PluginCatalog, subscriptions: List<PluginSubscription>, installed: Map<String, PluginStore.Installed>,
    adult: Boolean, busy: Boolean, onAdd: () -> Unit, onRemoveFailed: () -> Unit, onOpen: (PluginSubscription, Boolean) -> Unit,
) {
    if (subscriptions.isEmpty()) {
        EmptyCatalog(Icons.Outlined.RssFeed, "还没有订阅", "添加订阅后，可以从中挑选插件。", "添加订阅", onAdd)
        return
    }
    val updates = remember(subscriptions, installed, adult) {
        subscriptions.associate { sub -> sub.url to sub.plugins.count { entry ->
            val plugin = installed[entry.id]
            (adult || entry.adult != true) && plugin != null && entry.isUpdate(plugin.version, plugin.entryHash)
        } }
    }
    val page = catalog.page
    val scoped = subscriptions.filter { "${it.name} ${it.url}".contains(catalog.query.trim(), true) }
    val failed = scoped.count { !it.error.isNullOrBlank() }
    val available = scoped.count { updates.getValue(it.url) > 0 }
    val matches = scoped.filter {
        when (page.filter) {
            "updatable" -> updates.getValue(it.url) > 0
            "failed" -> !it.error.isNullOrBlank()
            else -> true
        }
    }
    PluginFilters(mapOf("all" to "全部 ${scoped.size}", "updatable" to "有更新 $available", "failed" to "刷新失败 $failed"), page.filter, catalog::filter)
    PluginPager(page, if (catalog.searching) "搜索结果" else "我的订阅", matches.size)
    CatalogRows(catalog, matches.pluginPage(page.number), { it.url }, footer = {
        GlassTextButton("添加订阅", Modifier.fillMaxWidth(), icon = Icons.Outlined.Add, enabled = !busy, onClick = onAdd)
        if (!catalog.searching && failed > 0) GlassTextButton("清理全部失效订阅（$failed）", Modifier.fillMaxWidth(),
            color = IdjThemeColors.danger, enabled = !busy, onClick = onRemoveFailed)
    }) { sub ->
        val visible = sub.plugins.filter { adult || it.adult != true }
        val count = updates.getValue(sub.url)
        val status = if (!sub.error.isNullOrBlank()) " · 刷新失败" else if (count > 0) " · 可更新 $count 个" else ""
        CatalogRow(Icons.Outlined.RssFeed, sub.name.ifEmpty { sub.url },
            "${visible.size} 个插件 · 已安装 ${visible.count { it.id in installed }} 个$status", { onOpen(sub, count > 0) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = IdjThemeColors.secondary)
        }
    }
}

@Composable
internal fun ColumnScope.CmsList(catalog: PluginCatalog, sites: List<CMSSite>, enabled: Boolean, onAdd: () -> Unit, onRemove: (CMSSite) -> Unit) {
    if (sites.isEmpty()) {
        EmptyCatalog(Icons.Outlined.Dns, "还没有采集站", "添加后可管理各站点的启用状态。", "添加采集站", onAdd)
        return
    }
    val page = catalog.page
    val scoped = sites.filter { "${it.name} ${it.api}".contains(catalog.query.trim(), true) }
    val active = scoped.count { it.enabled }
    val labels = linkedMapOf("all" to "全部 ${scoped.size}", "enabled" to "已启用 $active", "disabled" to "已停用 ${scoped.size - active}")
    if (sites.any { it.adult }) labels["adult"] = "18+ ${scoped.count { it.adult }}"
    val matches = scoped.filter {
        when (page.filter) {
            "enabled" -> it.enabled
            "disabled" -> !it.enabled
            "adult" -> it.adult
            else -> true
        }
    }
    PluginFilters(labels, page.filter, catalog::filter)
    PluginPager(page, if (catalog.searching) "搜索结果" else "我的采集站", matches.size)
    CatalogRows(catalog, matches.pluginPage(page.number), { it.key }, footer = {
        GlassTextButton("添加采集站", Modifier.fillMaxWidth(), icon = Icons.Outlined.Add, onClick = onAdd)
    }) { site ->
        val status = if (!enabled) "首页与搜索已隐藏" else if (site.enabled) "已启用" else "已停用"
        CatalogRow(Icons.Outlined.Dns, site.name, (if (site.adult) "18+ · " else "") + "$status · ${site.api}", { onRemove(site) }) {
            GlassSwitch(site.enabled, { IdjApp.instance.cms.setEnabled(site.key, it) }, label = site.name)
        }
    }
}

@Composable
internal fun PluginsScreenDialogs(
    dialog: String?,
    adult: Boolean,
    store: PluginStore,
    onDismissDialog: () -> Unit,
    onInputUrl: (String) -> Unit,
    onPasteText: (String) -> Unit,
    onAddCms: (String, String, Boolean) -> Unit,
    loginPluginId: String?,
    onLoginDismiss: () -> Unit,
    onLoginReport: (String) -> Unit,
    viewingLogPlugin: Pair<String, String>?,
    onViewingLogDismiss: () -> Unit,
    onLogToast: (String) -> Unit,
    // Kept with defaults only so the out-of-slice caller keeps compiling; no domain-permission dialog remains.
    settingsPlugin: Pair<String, String>?,
    onSettingsDismiss: () -> Unit,
    onSettingsToast: (String?, String?) -> Unit,
    removing: Pair<String, String>?,
    onRemoveDismiss: () -> Unit,
    onConfirmRemove: (String, String) -> Unit,
) {
    when (dialog) {
        "url", "sub" -> InputDialog(
            if (dialog == "url") "从网址添加" else "添加订阅地址",
            if (dialog == "url") "插件 / manifest / 订阅列表的 https 链接" else "订阅列表 https 链接",
            onDismiss = onDismissDialog,
        ) { text -> onInputUrl(text) }
        "paste" -> PasteDialog(onDismiss = onDismissDialog) { text -> onPasteText(text) }
        "cms" -> CMSDialog(adultUnlocked = adult, onDismiss = onDismissDialog) { name, api, isAdult -> onAddCms(name, api, isAdult) }
    }
    loginPluginId?.let { pid ->
        PluginLoginDialog(
            pluginId = pid,
            onDismiss = onLoginDismiss,
            onLoggedIn = { name -> onLoginReport(name) },
        )
    }
    viewingLogPlugin?.let { (pid, pname) ->
        PluginLogDialog(
            pluginId = pid,
            pluginName = pname,
            store = store,
            onDismiss = onViewingLogDismiss,
            onToast = { msg -> onLogToast(msg) },
        )
    }
    settingsPlugin?.let { (pid, pname) ->
        PluginSettingsDialog(
            pluginId = pid,
            pluginName = pname,
            store = store,
            onDismiss = onSettingsDismiss,
            onToast = { ok, err -> onSettingsToast(ok, err) },
        )
    }
    removing?.let { (key, name) ->
        GlassConfirm(
            onDismissRequest = onRemoveDismiss,
            title = "删除「$name」？",
            message = if (key.startsWith("sub:")) "只删除订阅，已安装的插件保留。" else "删除后可以重新添加。",
            confirmText = "删除",
            destructive = true,
            onConfirm = { onConfirmRemove(key, name) },
        )
    }
}
