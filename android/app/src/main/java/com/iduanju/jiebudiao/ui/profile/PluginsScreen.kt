package com.iduanju.jiebudiao.ui.profile

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.PluginException
import com.iduanju.jiebudiao.core.plugin.PluginManifest
import com.iduanju.jiebudiao.core.plugin.PluginSubscription
import com.iduanju.jiebudiao.music.MusicTheme
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.tvbox.ImportResult
import com.iduanju.jiebudiao.ui.LocalBottomInset
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjColors
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class BucketStyle(val key: String, val label: String, val icon: ImageVector, val tint: Color)

internal val BUCKET_ORDER = listOf("shortdrama", "novel", "comic", "audiobook", "music", "video", "live", "sports", "study", "other")

internal fun bucketKeyFor(type: String): String = if (type in BUCKET_ORDER) type else "other"

internal fun bucketStyle(c: IdjColors, key: String): BucketStyle = when (key) {
    "shortdrama" -> BucketStyle(key, "短剧", Icons.Outlined.Bolt, c.accent)
    "novel" -> BucketStyle(key, "小说", Icons.AutoMirrored.Outlined.MenuBook, c.accent)
    "comic" -> BucketStyle(key, "漫画", Icons.Outlined.CollectionsBookmark, c.accent)
    "audiobook" -> BucketStyle(key, "听书", Icons.Outlined.Headphones, c.accent)
    "music" -> BucketStyle(key, "音乐", Icons.Outlined.MusicNote, c.favorite)
    "video" -> BucketStyle(key, "长视频", Icons.Outlined.Movie, c.accent)
    "live" -> BucketStyle(key, "直播", Icons.Outlined.LiveTv, c.accent)
    "sports" -> BucketStyle(key, "赛事", Icons.Outlined.SportsSoccer, c.accent)
    "study" -> BucketStyle(key, "学习强国", Icons.Outlined.School, c.accent)
    else -> BucketStyle(key, "其他", Icons.Outlined.Extension, c.accent)
}

@Composable
fun PluginsScreen(onBack: () -> Unit) {
    MusicTheme { PluginsContent(onBack) }
}

@Composable
private fun PluginsContent(onBack: () -> Unit) {
    val colors = IdjThemeColors
    val ia = IdjApp.instance
    val store = ia.plugins
    val cms = ia.cms
    val adult = cms.adultUnlocked
    val accounts = ia.pluginAccounts
    val appCtx = ia.applicationContext
    val vm: PluginsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "plugins")
    val browser = vm.browser
    val catalog = browser.catalog
    val tab = browser.tab
    val focus = LocalFocusManager.current
    LaunchedEffect(store) { withContext(Dispatchers.IO) { store.refreshSubscriptions(automatic = true) } }

    var selectedSubUrl by remember { mutableStateOf<String?>(null) }
    var message by vm::message
    var error by vm::error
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
        message = ok ?: err
        error = ok == null
        message?.let { GlassToast.show(it, long = true) }
    }

    fun run(work: suspend () -> String) {
        if (busy) return
        busy = true; message = null
        vm.scope.launch {
            try { report(withContext(Dispatchers.IO) { work() }, null) }
            catch (e: PluginException) { report(null, e.friendly) }
            catch (e: Exception) { report(null, e.message ?: "失败") }
            busy = false
        }
    }

    suspend fun describe(r: PluginStore.Pasted) = when (r) {
        is PluginStore.Pasted.Plugin -> "已安装「${r.rec.name}」${r.rec.version}"
        is PluginStore.Pasted.Subscription -> {
            withContext(Dispatchers.Main) { browser.switchTo(PluginTab.Subscriptions) }
            "已添加订阅（${r.sub.plugins.size} 个插件 / ${r.sub.cms.size} 个采集站），点击订阅按分类挑装"
        }
        is PluginStore.Pasted.TVBox -> when (val t = withContext(Dispatchers.Main) { IdjApp.instance.tvbox.importText(r.source) }) {
            is ImportResult.Imported -> "已导入 TVBox 配置「${t.repo.name}」（${t.repo.sites.size} 个站点 / ${t.repo.lives.size} 个直播），在 TVBox 页使用"
            is ImportResult.Depot -> "已添加多仓「${t.depot.name}」（${t.depot.entries.size} 个配置），在 TVBox 页选择"
            is ImportResult.Attachment -> "已保存「${t.name}」，供本地 TVBox 配置引用"
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) run {
            if (uris.size == 1) {
                val uri = uris.first()
                val rawBytes = appCtx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("读取文件失败")
                if (com.iduanju.jiebudiao.data.AppBackup.isBackupData(rawBytes)) {
                    return@run com.iduanju.jiebudiao.data.AppBackup.restore(appCtx, rawBytes).toastText
                }
                val text = rawBytes.toString(Charsets.UTF_8)
                val name = appCtx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur -> if (cur.moveToFirst()) cur.getString(0) else null }
                describe(store.interpret(text, "file", name?.substringBeforeLast('.')))
            } else {
                var ok = 0; var failed = 0
                for (uri in uris) {
                    runCatching {
                        val rawBytes = appCtx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("读取文件失败")
                        if (com.iduanju.jiebudiao.data.AppBackup.isBackupData(rawBytes)) {
                            com.iduanju.jiebudiao.data.AppBackup.restore(appCtx, rawBytes)
                        } else {
                            val text = rawBytes.toString(Charsets.UTF_8)
                            val name = appCtx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur -> if (cur.moveToFirst()) cur.getString(0) else null }
                            describe(store.interpret(text, "file", name?.substringBeforeLast('.')))
                        }
                    }.onSuccess { ok++ }.onFailure { failed++ }
                }
                "批量导入完成：成功 $ok 个" + if (failed > 0) "，失败 $failed 个" else ""
            }
        }
    }

    val installed = store.plugins.filter { !it.adult || adult }
    val installedById = installed.associateBy { it.id }
    val visibleCms = cms.sites.filter { !it.adult || adult }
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
    val loginIds by produceState(emptySet<String>(), installed) {
        value = withContext(Dispatchers.IO) {
            installed.filter { store.manifest(it.id)?.login == true }.mapTo(mutableSetOf()) { it.id }
        }
    }

    val updatesMap = remember(store.plugins.toList(), store.subscriptions.toList(), adult) {
        val map = LinkedHashMap<String, Pair<String, PluginSubscription.Entry>>()
        for (sub in store.subscriptions) {
            for (e in sub.plugins) {
                if (e.adult == true && !adult) continue
                val inst = installedById[e.id] ?: continue
                val ver = e.version ?: continue
                if (e.isUpdate(inst.version, inst.entryHash)) {
                    val prev = map[e.id]?.second?.version
                    if (prev == null || PluginManifest.compare(ver, prev) > 0) {
                        map[e.id] = sub.url to e
                    }
                }
            }
        }
        map
    }

    val subPresenceCount = remember(store.subscriptions.toList(), adult) {
        val counts = HashMap<String, Int>()
        for (sub in store.subscriptions) {
            for (id in sub.plugins.filter { it.adult != true || adult }.map { it.id }.toSet()) {
                counts[id] = (counts[id] ?: 0) + 1
            }
        }
        counts
    }

    val activeSub = selectedSubUrl?.let { url -> store.subscriptions.firstOrNull { it.url == url } }
    LaunchedEffect(activeSub) { if (activeSub == null) selectedSubUrl = null }
    fun back() {
        focus.clearFocus()
        if (activeSub != null) selectedSubUrl = null else browser.back(onBack)
    }
    BackHandler { back() }
    fun refresh() {
        run {
            if (activeSub == null) {
                store.refreshSubscriptions()
                "已检查 ${store.subscriptions.size} 个订阅更新"
            } else {
                val updated = store.refreshSubscription(activeSub.url)
                updated?.error?.let { throw PluginException("E_INSTALL", it) }
                "已刷新「${updated?.name?.ifEmpty { activeSub.name } ?: activeSub.name}」"
            }
        }
    }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val hasItems = when (tab) {
        PluginTab.Installed -> installed.isNotEmpty()
        PluginTab.Subscriptions -> store.subscriptions.isNotEmpty()
        PluginTab.Sites -> visibleCms.isNotEmpty()
    }
    Box(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding().padding(bottom = LocalBottomInset.current), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 540.dp).fillMaxSize().padding(horizontal = 16.dp)) {
            if (!keyboard || activeSub != null) PluginsHeader(activeSub?.name?.ifEmpty { "订阅详情" } ?: "插件", ::back) {
                when {
                    activeSub != null -> {
                        PlainIconButton(Icons.Outlined.Refresh, "刷新此订阅", enabled = !busy, onClick = ::refresh)
                        PlainIconButton(Icons.Outlined.Delete, "移除订阅", tint = colors.danger, enabled = !busy) {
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
                        if (!directory && hasItems && tab != PluginTab.Sites) {
                            PlainIconButton(Icons.Outlined.Refresh, if (tab == PluginTab.Installed) "检查插件更新" else "刷新订阅",
                                Modifier.background(colors.surface, CircleShape), tint = colors.accent, enabled = !busy, onClick = ::refresh)
                            Spacer(Modifier.width(8.dp))
                        }
                        PlainIconButton(Icons.Outlined.Add, "添加插件或订阅", Modifier.background(colors.accent, CircleShape),
                            tint = colors.onAccent, enabled = !busy) { dialog = "add" }
                    }
                }
            }
            if (busy) GlassLoadingBar()
            if (activeSub != null) {
                key(activeSub.url) {
                    SubscriptionDetailContent(
                        sub = activeSub,
                        adult = adult, enableCMS = ia.settings.enableCMS, busy = busy, message = message, error = error,
                        installedById = installedById, subPresenceCount = subPresenceCount, store = store, cms = cms,
                        search = subDetailSearch, onSearchChange = { subDetailSearch = it },
                        selectedType = subDetailType, onTypeChange = { subDetailType = it },
                        selectedState = subDetailState, onStateChange = { subDetailState = it },
                        runTask = ::run, describePasted = ::describe,
                    )
                }
            } else {
                if (!keyboard) {
                    PluginTabs(browser)
                    if (tab == PluginTab.Sites) {
                        Group { SwitchRow("苹果 CMS 采集站", null, "开启后在视频首页与搜索中显示", ia.settings.enableCMS, ia.settings::updateEnableCMS) }
                    }
                }
                if (hasItems) {
                    Spacer(Modifier.height(10.dp))
                    GlassSearchField(catalog.query, {
                        browser.selected = emptySet()
                        catalog.search(it)
                    }, placeholder = tab.hint, minHeight = 46.dp, onSearch = { focus.clearFocus() })
                }
                when {
                    directory -> PluginDirectory(catalog, groups, updatesMap.size, installed.count { !it.enabled }, ::refresh)
                    tab == PluginTab.Installed -> InstalledPluginList(
                        browser, installed, if (grouped) groups else emptyMap(), updatesMap.keys, loginIds, busy,
                        onDetails = { detailsId = it }, onUpdate = { updateId = it }, onAdd = { dialog = "add" },
                        runTask = ::run,
                    )
                    tab == PluginTab.Subscriptions -> SubscriptionList(catalog, store.subscriptions.toList(), installedById, adult, busy,
                        onAdd = { dialog = "sub" }, onRemoveFailed = { dialog = "failed" },
                        onOpen = { sub, hasUpdates ->
                            focus.clearFocus()
                            subDetailSearch = ""
                            subDetailType = "all"
                            subDetailState = if (hasUpdates) "updatable" else "all"
                            selectedSubUrl = sub.url
                        },
                    )
                    else -> CmsList(catalog, visibleCms, ia.settings.enableCMS, onAdd = { dialog = "cms" },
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
            onRemove = { removing = "plugin:" + plugin.id to plugin.name }, runTask = ::run)
    }
    installedById[updateId]?.let { plugin ->
        updatesMap[plugin.id]?.let { (origin, entry) ->
            val change = if (plugin.version == entry.version) "同版本内容有更新" else "v${plugin.version} → v${entry.version}"
            GlassConfirm({ updateId = null }, "更新${plugin.name}？", "更新", {
                updateId = null
                run { describe(store.interpret(entry.manifest, "订阅：" + origin)) }
            }, message = change, confirmEnabled = !busy)
        }
    }
    PluginsScreenDialogs(
        dialog = dialog,
        adult = adult,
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
                run { store.remove(id); "已删除「$name」" }
            } else {
                if (key.startsWith("cms:")) cms.remove(id) else {
                    store.removeSubscription(id)
                    if (selectedSubUrl == id) selectedSubUrl = null
                }
                report("已删除「$name」", null)
            }
        },
    )
}

/** Result/busy state for [PluginsScreen]; import/restore/account work runs in viewModelScope with the app context only. */
internal class PluginsViewModel : androidx.lifecycle.ViewModel() {
    var message by androidx.compose.runtime.mutableStateOf<String?>(null)
    var error by androidx.compose.runtime.mutableStateOf(false)
    var busy by androidx.compose.runtime.mutableStateOf(false)
    val browser = PluginBrowser()
    val scope: kotlinx.coroutines.CoroutineScope get() = viewModelScope
}
