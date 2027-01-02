package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

@Composable
private fun CatalogRow(
    icon: ImageVector, title: String, subtitle: String, onOpen: () -> Unit,
    checked: Boolean? = null, actionLabel: String? = null,
    subtitleAction: @Composable () -> Unit = {}, trailing: @Composable RowScope.() -> Unit = {},
) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 66.dp).clickable(role = Role.Button, onClickLabel = actionLabel, onClick = onOpen)
            .semantics { if (checked != null) selected = checked }.padding(vertical = 9.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (checked != null) GlassCheckbox(checked, null)
            if (LocalDensity.current.fontScale < 1.2f) PluginIcon(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = profileRowTitle, maxLines = 2, overflow = TextOverflow.Ellipsis, color = colors.text)
                FlowRow(Modifier.padding(top = 4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(subtitle, style = profileSubtitle, color = colors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    subtitleAction()
                }
            }
        }
        trailing()
    }
}

@Composable
private fun <T> ColumnScope.CatalogRows(
    catalog: PluginCatalog, rows: List<T>, keyOf: (T) -> String, controls: @Composable () -> Unit, footer: @Composable () -> Unit = {},
    row: @Composable (T) -> Unit,
) {
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val pinned = maxHeight >= 340.dp * LocalDensity.current.fontScale
        Column {
            if (pinned) controls()
            LazyColumn(Modifier.fillMaxWidth(), state = catalog.page.scroll,
                contentPadding = PaddingValues(top = 8.dp, bottom = 14.dp)) {
                if (!pinned) item { Column(Modifier.padding(bottom = 8.dp)) { controls() } }
                if (rows.isEmpty()) item {
                    EmptyWorkbenchCard(Icons.Outlined.SearchOff, "没有匹配的结果", "换个关键词或清除筛选。", "清除筛选") {
                        if (catalog.searching) catalog.search("") else catalog.filter("all")
                    }
                } else itemsIndexed(rows, key = { _, entry -> keyOf(entry) }) { index, entry ->
                    Column(Modifier.fillMaxWidth().clipProfilePanel(first = index == 0, last = index == rows.lastIndex)) {
                        if (index > 0) Hairline(Modifier.padding(horizontal = 14.dp))
                        row(entry)
                    }
                }
                item { footer() }
            }
        }
    }
}

@Composable
private fun ColumnScope.EmptyCatalog(icon: ImageVector, title: String, description: String, action: String, onAdd: () -> Unit,
    top: (@Composable () -> Unit)? = null) {
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 16.dp)) {
        if (top != null) item { Column(Modifier.padding(bottom = 16.dp)) { top() } }
        item { EmptyWorkbenchCard(icon, title, description, action, onAdd) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ColumnScope.InstalledPluginList(
    browser: PluginBrowser, installed: List<PluginStore.Installed>, groups: Map<String, Int>, updates: Set<String>,
    loginIds: Set<String>, busy: Boolean, onDetails: (String) -> Unit, onUpdate: (String) -> Unit,
    onUpdateAll: ((Collection<String>) -> Unit)?,
    onRemove: (PluginStore.Installed) -> Unit, onAdd: () -> Unit, runTask: (suspend () -> String) -> Unit,
) {
    if (installed.isEmpty()) {
        EmptyCatalog(Icons.Outlined.Extension, "还没有安装插件", "从本地文件导入，或从订阅中选择。", "添加插件", onAdd)
        return
    }
    val app = IdjApp.instance
    val store = app.plugins
    val catalog = browser.catalog
    val page = catalog.page
    val query = catalog.query.trim()
    val category = page.category
    val scoped = remember(installed, category, query) {
        installed.filter { plugin ->
            (category == null || category == "all" || bucketKeyFor(plugin.type) == category) &&
                (query.isEmpty() || "${plugin.name} ${plugin.id} ${typeLabel(plugin.type)} ${originLabel(plugin.origin)}".contains(query, true))
        }
    }
    val loggedIn = app.pluginAccounts.profiles.toMap()
    val missingLogin = remember(loginIds, loggedIn) { loginIds - loggedIn.keys }
    fun needsLogin(id: String) = id in missingLogin
    val updateCount = scoped.count { it.id in updates }
    val disabledCount = scoped.count { !it.enabled }
    val loginCount = scoped.count { needsLogin(it.id) }
    val labels = linkedMapOf("all" to "全部 ${scoped.size}", "updatable" to "可更新 $updateCount",
        "disabled" to "已停用 $disabledCount", "login" to "需登录 $loginCount")
    if (installed.any { it.adult }) labels["adult"] = "18+ ${scoped.count { it.adult }}"
    val matches = remember(scoped, page.filter, updates, missingLogin) {
        when (page.filter) {
            "updatable" -> scoped.filter { it.id in updates }
            "disabled" -> scoped.filterNot { it.enabled }
            "login" -> scoped.filter { needsLogin(it.id) }
            "adult" -> scoped.filter { it.adult }
            else -> scoped
        }
    }
    val rows = matches.pluginPage(page.number)
    val ids = remember(matches) { matches.map { it.id } }
    val updateIds = remember(ids, updates) { ids.filter { it in updates } }
    val pageIds = rows.map { it.id }
    LaunchedEffect(ids) { browser.selected = browser.selected.intersect(ids.toSet()) }
    CatalogRows(catalog, rows, { it.id }, controls = {
        PluginFilters(labels, page.filter) {
            if (page.filter != it) browser.selected = emptySet()
            catalog.filter(it)
        }
        if (!browser.managing && onUpdateAll != null && matches.isNotEmpty()) {
            PluginUpdateButton(updateIds.size, busy, Modifier.fillMaxWidth()) { onUpdateAll(updateIds) }
        }
        if (installed.size > DirectPluginLimit || catalog.searching) {
            val title = when {
                catalog.searching -> "搜索结果"
                category != null && category != "all" -> bucketStyle(category).label
                groups.isEmpty() -> bucketStyle(bucketKeyFor(installed.first().type)).label
                else -> "全部插件"
            }
            PluginPager(page, title, matches.size, groups) {
                browser.manage(browser.managing && it != null)
                catalog.open(it)
            }
        }
        if (browser.managing && pageIds.isNotEmpty()) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                GlassTextButton(if (browser.selected.containsAll(pageIds)) "取消本页" else "全选本页", fontSize = 13.sp) { browser.toggle(pageIds) }
                if (matches.size > PluginPageSize) {
                    GlassTextButton(if (browser.selected.containsAll(ids)) "清空选择" else "全选匹配的 ${ids.size} 项", fontSize = 13.sp) { browser.toggle(ids) }
                }
            }
        }
    }) { plugin ->
        val id = plugin.id
        val style = bucketStyle(bucketKeyFor(plugin.type))
        val tags = listOfNotNull(style.label, "v${plugin.version}", if (plugin.adult) "18+" else null,
            if (id !in loginIds) null else if (needsLogin(id)) "未登录" else "已登录")
        CatalogRow(style.icon, plugin.name, tags.joinToString(" · "),
            onOpen = { if (browser.managing) browser.toggle(listOf(id)) else onDetails(id) },
            checked = if (browser.managing) id in browser.selected else null,
            subtitleAction = {
                if (!browser.managing) {
                    Text(
                        "卸载",
                        Modifier.pressClick(enabled = !busy, label = "卸载${plugin.name}") { onRemove(plugin) }
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        style = profileSubtitle, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        color = if (busy) IdjThemeColors.disabled else IdjThemeColors.secondary,
                    )
                }
            }) {
            if (!browser.managing) {
                if (id in updates) {
                    GlassTextButton("更新", fontSize = 13.sp, enabled = !busy) { onUpdate(id) }
                }
                GlassSwitch(plugin.enabled, { store.setEnabled(id, it) }, Modifier.heightIn(min = 48.dp), enabled = !busy, label = plugin.name)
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
    pending: Map<String, Set<PluginSubscription.Entry>>, busy: Boolean, onAdd: () -> Unit, onRemoveFailed: () -> Unit,
    onOpen: (PluginSubscription, Boolean) -> Unit,
) {
    if (subscriptions.isEmpty()) {
        EmptyCatalog(Icons.Outlined.RssFeed, "还没有订阅", "添加订阅后，可以从中挑选插件。", "添加订阅", onAdd)
        return
    }
    val page = catalog.page
    val query = catalog.query.trim()
    val scoped = remember(subscriptions, query) {
        if (query.isEmpty()) subscriptions else subscriptions.filter { "${it.name} ${it.url}".contains(query, true) }
    }
    val failed = scoped.count { !it.error.isNullOrBlank() }
    val available = scoped.count { pending.getValue(it.url).isNotEmpty() }
    val matches = remember(scoped, pending, page.filter) {
        when (page.filter) {
            "updatable" -> scoped.filter { pending.getValue(it.url).isNotEmpty() }
            "failed" -> scoped.filter { !it.error.isNullOrBlank() }
            else -> scoped
        }
    }
    CatalogRows(catalog, matches, { it.url }, controls = {
        PluginFilters(mapOf("all" to "全部 ${scoped.size}", "updatable" to "有更新 $available", "failed" to "刷新失败 $failed"), page.filter, catalog::filter)
    }, footer = {
        if (!catalog.searching && failed > 0) GlassTextButton("清理全部失效订阅（$failed）", Modifier.fillMaxWidth(),
            color = IdjThemeColors.danger, enabled = !busy, onClick = onRemoveFailed)
    }) { sub ->
        val installedCount = remember(sub.plugins, installed) { sub.plugins.count { it.id in installed } }
        val count = pending.getValue(sub.url).size
        val status = if (!sub.error.isNullOrBlank()) " · 刷新失败" else if (count > 0) " · 可更新 $count 个" else ""
        CatalogRow(Icons.Outlined.RssFeed, sub.name.ifEmpty { sub.url },
            "${sub.plugins.size} 个插件 · 已安装 $installedCount 个$status", { onOpen(sub, count > 0) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = IdjThemeColors.secondary)
        }
    }
}

@Composable
internal fun ColumnScope.CmsList(catalog: PluginCatalog, sites: List<CMSSite>, enabled: Boolean, onEnabledChange: (Boolean) -> Unit,
    onAdd: () -> Unit, onRemove: (CMSSite) -> Unit) {
    val visibility: @Composable () -> Unit = {
        ProfileCard(Modifier.padding(top = 12.dp)) {
            SwitchRow("苹果 CMS 采集站", null, "在视频首页与搜索中显示", enabled, onEnabledChange)
        }
    }
    if (sites.isEmpty()) {
        EmptyCatalog(Icons.Outlined.Dns, "还没有采集站", "添加后可管理各站点的启用状态。", "添加采集站", onAdd, visibility)
        return
    }
    val page = catalog.page
    val query = catalog.query.trim()
    val scoped = remember(sites, query) {
        if (query.isEmpty()) sites else sites.filter { "${it.name} ${it.api}".contains(query, true) }
    }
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
    CatalogRows(catalog, matches.pluginPage(page.number), { it.key }, controls = {
        visibility()
        PluginFilters(labels, page.filter, catalog::filter)
        PluginPager(page, if (catalog.searching) "搜索结果" else "我的采集站", matches.size)
    }) { site ->
        val status = if (!enabled) "首页与搜索已隐藏" else if (site.enabled) "已启用" else "已停用"
        CatalogRow(Icons.Outlined.Dns, site.name, (if (site.adult) "18+ · " else "") + "$status · ${site.api}",
            { onRemove(site) }, actionLabel = "移除采集站") {
            GlassSwitch(site.enabled, { IdjApp.instance.cms.setEnabled(site.key, it) }, Modifier.heightIn(min = 48.dp), label = site.name)
        }
    }
}

@Composable
internal fun PluginsScreenDialogs(
    dialog: String?,
    adult: Boolean,
    busy: Boolean,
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
        val uninstall = key.startsWith("plugin:")
        val action = if (uninstall) "卸载" else "移除"
        GlassConfirm(
            onDismissRequest = onRemoveDismiss,
            title = "$action「$name」？",
            message = when {
                uninstall -> "将移除插件及本地数据，保留订阅。"
                key.startsWith("sub:") -> "只移除订阅，已安装的插件会保留。"
                else -> "将从本机移除采集站，可重新添加。"
            },
            confirmText = action,
            destructive = true,
            confirmEnabled = !uninstall || !busy,
            onConfirm = { onConfirmRemove(key, name) },
        )
    }
}
