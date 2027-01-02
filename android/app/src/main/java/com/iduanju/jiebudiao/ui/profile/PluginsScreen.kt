package com.iduanju.jiebudiao.ui.profile

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.PluginHost
import com.iduanju.jiebudiao.core.plugin.PluginException
import com.iduanju.jiebudiao.core.plugin.PluginManifest
import com.iduanju.jiebudiao.core.plugin.PluginSubscription
import com.iduanju.jiebudiao.data.AppBackup
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.tvbox.ImportResult
import com.iduanju.jiebudiao.ui.LocalBottomInset
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class BucketStyle(val label: String, val icon: ImageVector)

internal val BUCKET_ORDER = listOf("shortdrama", "novel", "comic", "audiobook", "music", "video", "live", "sports", "study", "other")

internal fun bucketKeyFor(type: String): String = if (type in BUCKET_ORDER) type else "other"

internal fun bucketStyle(key: String): BucketStyle = when (key) {
    "shortdrama" -> BucketStyle("短剧", Icons.Outlined.Bolt)
    "novel" -> BucketStyle("小说", Icons.AutoMirrored.Outlined.MenuBook)
    "comic" -> BucketStyle("漫画", Icons.Outlined.CollectionsBookmark)
    "audiobook" -> BucketStyle("听书", Icons.Outlined.Headphones)
    "music" -> BucketStyle("音乐", Icons.Outlined.MusicNote)
    "video" -> BucketStyle("长视频", Icons.Outlined.Movie)
    "live" -> BucketStyle("直播", Icons.Outlined.LiveTv)
    "sports" -> BucketStyle("赛事", Icons.Outlined.SportsSoccer)
    "study" -> BucketStyle("学习强国", Icons.Outlined.School)
    else -> BucketStyle("其他", Icons.Outlined.Extension)
}

@Composable
fun PluginsScreen(onBack: () -> Unit) {
    val colors = IdjThemeColors
    val ia = IdjApp.instance
    val store = ia.plugins
    val cms = ia.cms
    val adult = cms.adultUnlocked
    val appCtx = ia.applicationContext
    val vm: PluginsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "plugins")
    val browser = vm.browser
    val catalog = browser.catalog
    val tab = browser.tab
    val focus = LocalFocusManager.current
    LaunchedEffect(store) { withContext(Dispatchers.IO) { store.refreshSubscriptions(automatic = true) } }

    var selectedSubUrl by remember { mutableStateOf<String?>(null) }
    var busy by vm::busy
    var dialog by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<Pair<String, String>?>(null) }
    var loginPluginId by remember { mutableStateOf<String?>(null) }
    var viewingLogPlugin by remember { mutableStateOf<Pair<String, String>?>(null) }
    var settingsPlugin by remember { mutableStateOf<Pair<String, String>?>(null) }

    var detailsId by remember { mutableStateOf<String?>(null) }
    var updateId by remember { mutableStateOf<String?>(null) }
    var subDetailSearch by remember { mutableStateOf("") }
    var subDetailType by remember { mutableStateOf("all") }
    var subDetailState by remember { mutableStateOf("all") }

    fun report(ok: String?, err: String?) {
        (ok ?: err)?.let { GlassToast.show(it, long = true) }
    }

    fun run(work: suspend () -> String) {
        if (busy) return
        busy = true
        vm.scope.launch {
            try { report(withContext(Dispatchers.IO) { work() }, null) }
            catch (e: CancellationException) { throw e }
            catch (e: PluginException) { report(null, e.friendly) }
            catch (e: Exception) { report(null, e.message ?: "失败") }
            finally { vm.batchSnapshot = null; busy = false }
        }
    }

    suspend fun describe(r: PluginStore.Pasted) = when (r) {
        is PluginStore.Pasted.Plugin -> "已安装「${r.rec.name}」${r.rec.version}"
        is PluginStore.Pasted.Subscription -> {
            withContext(Dispatchers.Main) { browser.switchTo(PluginTab.Subscriptions) }
            "已添加订阅"
        }
        is PluginStore.Pasted.TVBox -> when (val t = withContext(Dispatchers.Main) { IdjApp.instance.tvbox.importText(r.source) }) {
            is ImportResult.Imported -> "已导入 TVBox 配置「${t.repo.name}」（${t.repo.sites.size} 个站点 / ${t.repo.lives.size} 个直播），在 TVBox 页使用"
            is ImportResult.Depot -> "已添加多仓「${t.depot.name}」（${t.depot.entries.size} 个配置），在 TVBox 页选择"
            is ImportResult.Attachment -> "已保存「${t.name}」，供本地 TVBox 配置引用"
        }
    }

    suspend fun importFile(uri: Uri): String {
        val resolver = appCtx.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        val limit = if (name?.endsWith(".idjplugin", ignoreCase = true) == true) 2 else 8
        val bytes = resolver.openInputStream(uri)?.buffered()?.use { input ->
            input.mark(320)
            if (AppBackup.isBackupData(PluginHost.readCapped(input, 320))) error("请在「我的 → 备份与同步」恢复备份文件")
            input.reset()
            PluginHost.readCapped(input, (limit shl 20) + 1)
        } ?: error("读取文件失败")
        require(bytes.size <= (limit shl 20)) { "文件过大（上限 $limit MB）" }
        return describe(store.interpret(bytes.toString(Charsets.UTF_8), "file", name?.substringBeforeLast('.')))
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) run {
            if (uris.size == 1) return@run importFile(uris.first())
            val successes = uris.count { uri -> runCatching { importFile(uri) }.isSuccess }
            val failed = uris.size - successes
            "批量导入完成：成功 $successes 个" + if (failed > 0) "，失败 $failed 个" else ""
        }
    }

    val plugins = vm.batchSnapshot ?: store.plugins.toList()
    val savedSubscriptions = store.subscriptions.toList()
    val subscriptions = remember(savedSubscriptions, adult) {
        savedSubscriptions.map { subscription ->
            val entries = if (adult) subscription.plugins else subscription.plugins.filterNot { it.adult == true }
            subscription.copy(plugins = entries.distinct())
        }
    }
    val sites = cms.sites.toList()
    val installed = remember(plugins, adult) { if (adult) plugins else plugins.filterNot { it.adult } }
    val installedById = remember(installed) { installed.associateBy { it.id } }
    val visibleCms = remember(sites, adult) { if (adult) sites else sites.filterNot { it.adult } }
    val groups = remember(installed) {
        val counts = installed.groupingBy { bucketKeyFor(it.type) }.eachCount()
        BUCKET_ORDER.filter { it in counts }.associateWith { counts.getValue(it) }
    }
    val grouped = installed.size > DirectPluginLimit && groups.size > 1
    val directory = tab == PluginTab.Installed && grouped && catalog.category == null && !catalog.searching
    LaunchedEffect(catalog, grouped, groups) {
        val category = catalog.category
        if (category != null && (!grouped || category != "all" && category !in groups)) catalog.open()
    }
    LaunchedEffect(directory, installed.isEmpty()) {
        if (directory || installed.isEmpty()) browser.manage(false)
    }
    val loginIds by produceState(emptySet<String>(), installed, directory, tab) {
        if (directory || tab != PluginTab.Installed) return@produceState
        value = withContext(Dispatchers.IO) {
            installed.filter { store.loadManifest(it)?.login == true }.mapTo(mutableSetOf()) { it.id }
        }
    }

    val pending = remember(installedById, subscriptions) {
        subscriptions.associate { sub ->
            sub.url to sub.plugins.filterTo(linkedSetOf()) { entry ->
                val plugin = installedById[entry.id]
                plugin != null && entry.isUpdate(plugin.version, plugin.entryHash)
            }
        }
    }
    val updatesMap = remember(pending) {
        val map = LinkedHashMap<String, Pair<String, PluginSubscription.Entry>>()
        for ((url, entries) in pending) {
            for (entry in entries) {
                val version = entry.version ?: continue
                val previous = map[entry.id]?.second?.version
                if (previous == null || PluginManifest.compare(version, previous) > 0) {
                    map[entry.id] = url to entry
                }
            }
        }
        map
    }

    fun updateAll(ids: Collection<String>) {
        if (busy) return
        val targets = ids.mapNotNull(updatesMap::get)
        vm.batchSnapshot = plugins
        run {
            val updated = store.updatePlugins(targets)
            val failed = targets.size - updated
            "已更新 $updated 个插件" + if (failed > 0) "，失败 $failed 个" else ""
        }
    }

    val subPresenceCount = remember(subscriptions) {
        val counts = HashMap<String, Int>()
        for (sub in subscriptions) {
            val seen = HashSet<String>()
            for (entry in sub.plugins) {
                if (seen.add(entry.id)) counts[entry.id] = (counts[entry.id] ?: 0) + 1
            }
        }
        counts
    }

    val activeSub = selectedSubUrl?.let { url -> subscriptions.firstOrNull { it.url == url } }
    LaunchedEffect(activeSub) { if (activeSub == null) selectedSubUrl = null }
    fun back() {
        focus.clearFocus()
        if (activeSub != null) selectedSubUrl = null else browser.back(onBack)
    }
    BackHandler { back() }
    fun refresh() {
        run {
            if (activeSub == null) {
                val result = store.refreshSubscriptions() ?: return@run "订阅正在刷新，请稍候"
                when {
                    result.total == 0 -> "暂无可刷新的订阅"
                    result.failed > 0 -> "${result.failed} 个订阅刷新失败"
                    else -> "已检查 ${result.total} 个订阅更新"
                }
            } else {
                val updated = store.refreshSubscription(activeSub.url) ?: return@run "订阅已移除"
                updated.error?.let { throw PluginException("E_INSTALL", it) }
                "已刷新「${updated.name.ifEmpty { activeSub.name }}」"
            }
        }
    }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val canRefresh = store.subscriptions.isNotEmpty() && tab != PluginTab.Sites
    val addDialog = when (tab) {
        PluginTab.Installed -> "add"
        PluginTab.Subscriptions -> "sub"
        PluginTab.Sites -> "cms"
    }
    val hasItems = when (tab) {
        PluginTab.Installed -> installed.isNotEmpty()
        PluginTab.Subscriptions -> store.subscriptions.isNotEmpty()
        PluginTab.Sites -> visibleCms.isNotEmpty()
    }
    Box(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding().padding(bottom = LocalBottomInset.current), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 540.dp).fillMaxSize().padding(horizontal = 16.dp)) {
            if (!keyboard || activeSub != null) ProfileHeader(activeSub?.name?.ifEmpty { "订阅详情" } ?: "插件", ::back, compactIcons = true) {
                when {
                    activeSub != null -> {
                        CompactHeaderIcon(Icons.Outlined.Refresh, "刷新此订阅", enabled = !busy, onClick = ::refresh)
                        CompactHeaderIcon(Icons.Outlined.Delete, "移除订阅", tint = colors.danger, enabled = !busy) {
                            removing = "sub:" + activeSub.url to activeSub.name.ifEmpty { activeSub.url }
                        }
                    }
                    browser.managing -> {
                        Text("已选 ${browser.selected.size}", color = colors.accent, fontSize = 14.sp)
                        TextAction("取消") { browser.manage(false) }
                    }
                    else -> {
                        if (tab == PluginTab.Installed && hasItems) TextAction("管理", enabled = !busy) {
                            if (directory) catalog.open("all")
                            browser.manage(true)
                        }
                        if (!directory && hasItems && canRefresh) {
                            CompactHeaderIcon(Icons.Outlined.Refresh, if (tab == PluginTab.Installed) "检查插件更新" else "刷新订阅",
                                background = colors.surface, tint = colors.secondary, enabled = !busy, onClick = ::refresh)
                        }
                        if (hasItems) CompactHeaderIcon(Icons.Outlined.Add, if (tab == PluginTab.Installed) "添加插件" else "添加${tab.title}",
                            background = colors.accent, tint = colors.onAccent, enabled = !busy) { dialog = addDialog }
                    }
                }
            }
            if (busy) GlassLoadingBar()
            if (activeSub != null) {
                key(activeSub.url) {
                    SubscriptionDetailContent(
                        sub = activeSub,
                        updatable = pending.getValue(activeSub.url),
                        adult = adult, enableCMS = ia.settings.enableCMS, busy = busy,
                        installedById = installedById, subPresenceCount = subPresenceCount, store = store, cms = cms,
                        search = subDetailSearch, onSearchChange = { subDetailSearch = it },
                        selectedType = subDetailType, onTypeChange = { subDetailType = it },
                        selectedState = subDetailState, onStateChange = { subDetailState = it },
                        runTask = ::run, describePasted = ::describe,
                    )
                }
            } else {
                if (!keyboard) {
                    ProfileTabs(PluginTab.entries.map { it.title }, browser.tab.ordinal) { browser.switchTo(PluginTab.entries[it]) }
                }
                if (hasItems) {
                    Spacer(Modifier.height(10.dp))
                    GlassSearchField(catalog.query, {
                        browser.selected = emptySet()
                        catalog.search(it)
                    }, placeholder = tab.hint, onSearch = { focus.clearFocus() })
                }
                when {
                    directory -> PluginDirectory(catalog, groups, updatesMap.size, installed.count { !it.enabled }, busy,
                        if (canRefresh) ::refresh else null, onUpdateAll = { updateAll(updatesMap.keys) })
                    tab == PluginTab.Installed -> InstalledPluginList(
                        browser, installed, if (grouped) groups else emptyMap(), updatesMap.keys, loginIds, busy,
                        onDetails = { detailsId = it }, onUpdate = { updateId = it },
                        onUpdateAll = if (canRefresh) ::updateAll else null,
                        onRemove = { removing = "plugin:" + it.id to it.name }, onAdd = { dialog = "add" }, runTask = ::run,
                    )
                    tab == PluginTab.Subscriptions -> SubscriptionList(catalog, subscriptions, installedById, pending, busy,
                        onAdd = { dialog = "sub" }, onRemoveFailed = { dialog = "failed" },
                        onOpen = { sub, hasUpdates ->
                            focus.clearFocus()
                            subDetailSearch = ""
                            subDetailType = "all"
                            subDetailState = if (hasUpdates) "updatable" else "all"
                            selectedSubUrl = sub.url
                        },
                    )
                    else -> CmsList(catalog, visibleCms, ia.settings.enableCMS, ia.settings::updateEnableCMS, onAdd = { dialog = "cms" },
                        onRemove = { removing = "cms:" + it.key to it.name })
                }
            }
        }
    }
    if (dialog == "add") PluginAddSheet({ dialog = null }, { dialog = it }) {
        dialog = null
        picker.launch(arrayOf("*/*"))
    }
    if (dialog == "failed") GlassConfirm({ dialog = null }, "清理刷新失败的订阅？", "清理", {
        dialog = null
        val count = store.removeFailedSubscriptions()
        report("已清理 $count 个失效订阅", null)
    }, message = "已安装的插件会保留。", destructive = true)
    installedById[detailsId]?.let { plugin ->
        PluginDetailsSheet(plugin, updatesMap[plugin.id]?.second, vm.scope, busy, onDismiss = { detailsId = null },
            onLogin = { loginPluginId = plugin.id }, onUpdate = { updateId = plugin.id },
            onLog = { viewingLogPlugin = plugin.id to plugin.name }, onSettings = { settingsPlugin = plugin.id to plugin.name },
            runTask = ::run)
    }
    installedById[updateId]?.let { plugin ->
        updatesMap[plugin.id]?.let { (origin, entry) ->
            val change = if (plugin.version == entry.version) "同版本内容有更新" else "v${plugin.version} → v${entry.version}"
            GlassConfirm({ updateId = null }, "更新${plugin.name}？", "更新", {
                updateId = null
                run {
                    val updated = store.updatePlugin(origin, entry)
                    "已更新「${updated.name}」${updated.version}"
                }
            }, message = change, confirmEnabled = !busy)
        }
    }
    PluginsScreenDialogs(
        dialog = dialog,
        adult = adult,
        busy = busy,
        store = store,
        onDismissDialog = { dialog = null },
        onInputUrl = { text -> dialog = null; run { describe(store.interpret(text)) } },
        onPasteText = { text -> dialog = null; run { describe(store.interpret(text, "paste")) } },
        onAddCms = { name, api, isAdult ->
            dialog = null
            run {
                val site = cms.add(name, api, isAdult)
                withContext(Dispatchers.Main) {
                    ia.settings.updateEnableCMS(true)
                    browser.switchTo(PluginTab.Sites)
                    browser.catalog.open()
                }
                "已添加「${site.name}」· ${site.categories.size} 个分类"
            }
        },
        loginPluginId = loginPluginId,
        onLoginDismiss = { loginPluginId = null },
        onLoginReport = { name -> report("已登录：$name", null) },
        viewingLogPlugin = viewingLogPlugin,
        onViewingLogDismiss = { viewingLogPlugin = null },
        onLogToast = { msg -> report(msg, null) },
        settingsPlugin = settingsPlugin,
        onSettingsDismiss = { settingsPlugin = null },
        onSettingsToast = { ok, err -> report(ok, err) },
        removing = removing,
        onRemoveDismiss = { removing = null },
        onConfirmRemove = { key, name ->
            val id = key.substringAfter(':')
            removing = null
            if (key.startsWith("plugin:")) {
                run { store.remove(id); "已卸载「$name」" }
            } else {
                if (key.startsWith("cms:")) cms.remove(id) else {
                    store.removeSubscription(id)
                    if (selectedSubUrl == id) selectedSubUrl = null
                }
                report("已移除「$name」", null)
            }
        },
    )
}

internal class PluginsViewModel : androidx.lifecycle.ViewModel() {
    var busy by androidx.compose.runtime.mutableStateOf(false)
    var batchSnapshot by mutableStateOf<List<PluginStore.Installed>?>(null)
    val browser = PluginBrowser()
    val scope: kotlinx.coroutines.CoroutineScope get() = viewModelScope
}
