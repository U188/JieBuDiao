package com.iduanju.jiebudiao.ui.profile

import androidx.lifecycle.viewModelScope

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.cms.CMSSite
import com.iduanju.jiebudiao.core.plugin.PluginException
import com.iduanju.jiebudiao.core.plugin.PluginManifest
import com.iduanju.jiebudiao.core.plugin.PluginSubscription
import com.iduanju.jiebudiao.data.CMSStore
import com.iduanju.jiebudiao.plugin.PluginAccountManager
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.tvbox.ImportResult
import com.iduanju.jiebudiao.ui.components.CheckRow
import com.iduanju.jiebudiao.ui.components.GlassConfirm
import com.iduanju.jiebudiao.ui.components.GlassMenu
import com.iduanju.jiebudiao.ui.components.GlassMenuDivider
import com.iduanju.jiebudiao.ui.components.GlassMenuItem
import com.iduanju.jiebudiao.ui.components.GlassSearchField
import com.iduanju.jiebudiao.ui.components.GlassSpinner
import com.iduanju.jiebudiao.ui.components.GlassSwitch
import com.iduanju.jiebudiao.ui.components.GlassTextField
import com.iduanju.jiebudiao.ui.components.GlassToast
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.components.PillButton
import com.iduanju.jiebudiao.ui.components.PillTone
import com.iduanju.jiebudiao.ui.components.PlainIconButton
import com.iduanju.jiebudiao.ui.components.dsCard
import com.iduanju.jiebudiao.ui.components.glassSurface
import com.iduanju.jiebudiao.ui.components.rowClick
import com.iduanju.jiebudiao.ui.theme.IdjColors
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class PluginWorkbenchMode(val label: String) {
    WORKBENCH("频道工作台"),
    SUBS("订阅"),
    CMS("采集站"),
}

internal data class BucketStyle(val key: String, val label: String, val icon: ImageVector, val tint: Color)

internal val BUCKET_ORDER = listOf("shortdrama", "novel", "comic", "music", "video", "live", "other")

internal fun bucketKeyFor(type: String): String = when (type) {
    "shortdrama", "novel", "comic", "music", "video", "live" -> type
    else -> "other"
}

internal fun bucketStyle(c: IdjColors, key: String): BucketStyle = when (key) {
    "shortdrama" -> BucketStyle(key, "短剧", Icons.Outlined.Bolt, c.accent)
    "novel" -> BucketStyle(key, "小说", Icons.AutoMirrored.Outlined.MenuBook, if (c.dark) Color(0xFF60A5FA) else Color(0xFF2563EB))
    "comic" -> BucketStyle(key, "漫画", Icons.Outlined.CollectionsBookmark, if (c.dark) Color(0xFFA78BFA) else Color(0xFF7C3AED))
    "music" -> BucketStyle(key, "音乐", Icons.Outlined.MusicNote, c.favorite)
    "video" -> BucketStyle(key, "长视频", Icons.Outlined.Movie, c.accentWarm)
    "live" -> BucketStyle(key, "直播", Icons.Outlined.LiveTv, c.danger)
    else -> BucketStyle(key, "其他", Icons.Outlined.Extension, c.secondary)
}

/**
 * Scheme B (频道折叠工作台) Plugin Management — scales cleanly to hundreds of plugins and dozens of subscriptions:
 * - Compact top bar (`检查更新` + `+` import menu)
 * - 3-card Health Overview strip (`已启用/总计`, `可更新`, `订阅源`)
 * - Mode switcher (`频道工作台` | `订阅` | `采集站`) + floating batch bar
 * - True LazyColumn virtualization: every bucket header and expanded plugin row is its own lazy item
 * - Two-level Subscription Center: summary cards on Level 1, drill-down searchable/filterable detail on Level 2
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PluginsScreen(onBack: () -> Unit) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    val store = ia.plugins
    val cms = ia.cms
    val adult = cms.adultUnlocked
    val accounts = ia.pluginAccounts
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val appCtx = ctx.applicationContext
    val vm: PluginsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "plugins")

    LaunchedEffect(store) {
        withContext(Dispatchers.IO) { store.refreshSubscriptions(automatic = true) }
    }

    val bundled by produceState(emptyList<Pair<String, PluginManifest>>()) {
        value = withContext(Dispatchers.IO) { store.bundledManifests() }
    }

    var mode by vm::mode
    var selectedSubUrl by remember { mutableStateOf<String?>(null) }
    var message by vm::message
    var error by vm::error
    var busy by vm::busy
    var dialog by remember { mutableStateOf<String?>(null) }
    var addMenuOpen by remember { mutableStateOf(false) }
    var allowInsecure by remember { mutableStateOf(store.allowInsecureImports) }
    var removing by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var loginPluginId by remember { mutableStateOf<String?>(null) }
    var viewingLogPlugin by remember { mutableStateOf<Pair<String, String>?>(null) }
    var managingDomainsPlugin by remember { mutableStateOf<Pair<String, String>?>(null) }
    var settingsPlugin by remember { mutableStateOf<Pair<String, String>?>(null) }

    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }
    var batchMode by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<String>() }
    val collapsedBuckets = remember { mutableStateListOf<String>() }
    val autoCollapsedBuckets = remember { mutableStateListOf<String>() }

    var subListSearch by remember { mutableStateOf("") }
    var subListFilter by remember { mutableStateOf("all") }
    var subDetailSearch by remember { mutableStateOf("") }
    var subDetailType by remember { mutableStateOf("all") }
    var subDetailState by remember { mutableStateOf("all") }

    var cmsSearch by remember { mutableStateOf("") }
    var cmsFilter by remember { mutableStateOf("all") }

    fun report(ok: String?, err: String?) {
        message = ok ?: err
        error = ok == null
        message?.let { GlassToast.show(it, long = true) }
    }

    fun run(work: suspend () -> String) {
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
            withContext(Dispatchers.Main) { mode = PluginWorkbenchMode.SUBS }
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
    val hiddenAdultCount = store.plugins.size - installed.size
    val installedById = installed.associateBy { it.id }

    val updatesMap = remember(store.plugins.toList(), store.subscriptions.toList(), adult) {
        val map = LinkedHashMap<String, Pair<String, PluginSubscription.Entry>>()
        for (sub in store.subscriptions) {
            for (e in sub.plugins) {
                if (e.adult == true && !adult) continue
                val inst = installedById[e.id] ?: continue
                val ver = e.version ?: continue
                if (PluginManifest.compare(ver, inst.version) > 0) {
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

    LaunchedEffect(installed.map { it.id }) {
        val valid = installed.map { it.id }.toSet()
        selectedIds.removeAll { it !in valid }
    }

    val activeSub = selectedSubUrl?.let { u -> store.subscriptions.firstOrNull { it.url == u } }
    LaunchedEffect(activeSub) { if (selectedSubUrl != null && activeSub == null) selectedSubUrl = null }
    BackHandler(enabled = selectedSubUrl != null) { selectedSubUrl = null }

    val visibleCms = cms.sites.filter { !it.adult || adult }
    val showCmsTab = ia.settings.enableCMS || visibleCms.isNotEmpty()
    val effectiveMode = if (!showCmsTab && mode == PluginWorkbenchMode.CMS) PluginWorkbenchMode.WORKBENCH else mode

    val listState = rememberLazyListState()
    val subDetailListState = rememberLazyListState()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val filteredInstalled = installed.filter { p ->
        val manifest = store.manifest(p.id)
        when (filter) {
            "enabled" -> if (!p.enabled) return@filter false
            "disabled" -> if (p.enabled) return@filter false
            "updatable" -> if (!updatesMap.containsKey(p.id)) return@filter false
            "login" -> if (manifest?.login != true) return@filter false
            "adult" -> if (!p.adult) return@filter false
        }
        val q = search.trim().lowercase()
        q.isEmpty() || "${p.name} ${p.id} ${typeLabel(p.type)} ${originLabel(p.origin)}".lowercase().contains(q)
    }

    Box(Modifier.fillMaxSize()) {
        SubPage(
            title = activeSub?.name?.ifEmpty { "订阅详情" } ?: "插件",
            onBack = { if (activeSub != null) selectedSubUrl = null else onBack() },
            pinned = {
                val st = if (activeSub != null) subDetailListState else listState
                st.firstVisibleItemIndex > 0 || st.firstVisibleItemScrollOffset > 4
            },
            trailing = {
                PluginsTopBarTrailing(
                    activeSub = activeSub,
                    busy = busy,
                    hasUpdates = updatesMap.isNotEmpty(),
                    enableCMS = ia.settings.enableCMS,
                    addMenuOpen = addMenuOpen,
                    onToggleAddMenu = { addMenuOpen = it },
                    allowInsecure = allowInsecure,
                    onToggleInsecure = { on ->
                        store.setAllowInsecureImports(on)
                        allowInsecure = on
                        report(if (on) "已允许 http、任意端口、凭证、IP 与内网地址" else "已恢复只允许 HTTPS 公网域名 443 端口", null)
                    },
                    onRefreshSub = { sub ->
                        if (!busy) run {
                            val updated = store.refreshSubscription(sub.url)
                            updated?.error?.let { throw PluginException("E_INSTALL", it) }
                            "已刷新「${updated?.name?.ifEmpty { sub.name } ?: sub.name}」"
                        }
                    },
                    onDeleteSub = { sub -> removing = "sub:${sub.url}" to sub.name.ifEmpty { sub.url } },
                    onRefreshAll = {
                        if (!busy) run {
                            store.refreshSubscriptions()
                            "已并发检查 ${store.subscriptions.size} 个订阅更新"
                        }
                    },
                    onOpenDialog = { dialog = it },
                    onPickFiles = { picker.launch(arrayOf("*/*")) },
                )
            },
        ) { top ->
            if (activeSub != null) {
                SubscriptionDetailContent(
                    sub = activeSub,
                    top = top,
                    bottomInset = bottomInset,
                    listState = subDetailListState,
                    adult = adult,
                    enableCMS = ia.settings.enableCMS,
                    busy = busy,
                    message = message,
                    error = error,
                    installedById = installedById,
                    subPresenceCount = subPresenceCount,
                    store = store,
                    cms = cms,
                    search = subDetailSearch,
                    onSearchChange = { subDetailSearch = it },
                    selectedType = subDetailType,
                    onTypeChange = { subDetailType = it },
                    selectedState = subDetailState,
                    onStateChange = { subDetailState = it },
                    runTask = ::run,
                    describePasted = ::describe,
                )
            } else {
                PluginsMainList(
                    top = top,
                    bottomInset = bottomInset,
                    listState = listState,
                    store = store,
                    cms = cms,
                    accounts = accounts,
                    scope = vm.scope,
                    adult = adult,
                    enableCMS = ia.settings.enableCMS,
                    showCmsTab = showCmsTab,
                    effectiveMode = effectiveMode,
                    onModeChange = { m ->
                        mode = m
                        if (m != PluginWorkbenchMode.WORKBENCH) {
                            batchMode = false
                            selectedIds.clear()
                        }
                    },
                    installed = installed,
                    filteredInstalled = filteredInstalled,
                    hiddenAdultCount = hiddenAdultCount,
                    installedById = installedById,
                    updatesMap = updatesMap,
                    bundled = bundled,
                    visibleCms = visibleCms,
                    busy = busy,
                    message = message,
                    error = error,
                    search = search,
                    onSearchChange = { search = it },
                    filter = filter,
                    onFilterChange = { filter = it },
                    batchMode = batchMode,
                    onBatchModeChange = { on ->
                        batchMode = on
                        if (!on) selectedIds.clear()
                    },
                    selectedIds = selectedIds,
                    collapsedBuckets = collapsedBuckets,
                    autoCollapsedBuckets = autoCollapsedBuckets,
                    subListSearch = subListSearch,
                    onSubListSearchChange = { subListSearch = it },
                    subListFilter = subListFilter,
                    onSubListFilterChange = { subListFilter = it },
                    cmsSearch = cmsSearch,
                    onCmsSearchChange = { cmsSearch = it },
                    cmsFilter = cmsFilter,
                    onCmsFilterChange = { cmsFilter = it },
                    onOpenSubDetail = { s, updInSub ->
                        subDetailSearch = ""
                        subDetailType = "all"
                        subDetailState = if (updInSub > 0) "updatable" else "all"
                        selectedSubUrl = s.url
                    },
                    onOpenDialog = { dialog = it },
                    onOpenLogin = { loginPluginId = it },
                    onOpenLogs = { id, name -> viewingLogPlugin = id to name },
                    onOpenDomains = { id, name -> managingDomainsPlugin = id to name },
                    onOpenSettings = { id, name -> settingsPlugin = id to name },
                    onRemove = { key, name -> removing = key to name },
                    report = ::report,
                    runTask = ::run,
                    describePasted = ::describe,
                )
            }
        }

        FloatingBatchBar(
            visible = batchMode && activeSub == null && effectiveMode == PluginWorkbenchMode.WORKBENCH,
            selectedIds = selectedIds,
            filteredIds = filteredInstalled.map { it.id },
            onBatchEnable = { on ->
                val n = store.setEnabledBatch(selectedIds.toSet(), on)
                selectedIds.clear()
                report(if (on) "已批量启用 $n 个插件" else "已批量停用 $n 个插件", null)
            },
            onRequestBatchDelete = { confirmBatchDelete = true },
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 14.dp, vertical = 14.dp),
        )

        AnimatedVisibility(
            busy,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (batchMode) 76.dp else 18.dp),
            enter = Motion.riseEnter,
            exit = Motion.riseExit,
        ) {
            Row(
                Modifier.glassSurface(RoundedCornerShape(50), shadowRadius = 16.dp, fallbackAlpha = 2.2f).padding(horizontal = 18.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlassSpinner(size = 18.dp, stroke = 2.dp)
                Text(message ?: "正在处理…", color = c.text, fontSize = 14.sp)
            }
        }
    }

    PluginsScreenDialogs(
        dialog = dialog,
        adult = adult,
        store = store,
        onDismissDialog = { dialog = null },
        onInputUrl = { text -> dialog = null; run { describe(store.interpret(text)) } },
        onPasteText = { text -> dialog = null; run { describe(store.interpret(text, "paste")) } },
        onAddCms = { name, api, isAdult -> dialog = null; run { val s = cms.add(name, api, isAdult); "已添加「${s.name}」· ${s.categories.size} 个分类" } },
        loginPluginId = loginPluginId,
        onLoginDismiss = { loginPluginId = null },
        onLoginReport = { name -> report("已登录：$name", null) },
        viewingLogPlugin = viewingLogPlugin,
        onViewingLogDismiss = { viewingLogPlugin = null },
        onLogToast = { msg -> report(msg, null) },
        managingDomainsPlugin = managingDomainsPlugin,
        onManagingDismiss = { managingDomainsPlugin = null },
        onDomainsToast = { ok, err -> report(ok, err) },
        settingsPlugin = settingsPlugin,
        onSettingsDismiss = { settingsPlugin = null },
        onSettingsToast = { ok, err -> report(ok, err) },
        removing = removing,
        onRemoveDismiss = { removing = null },
        onConfirmRemove = { key, name ->
            val id = key.substringAfter(':')
            when {
                key.startsWith("plugin:") -> store.remove(id)
                key.startsWith("cms:") -> cms.remove(id)
                else -> {
                    store.removeSubscription(id)
                    if (selectedSubUrl == id) selectedSubUrl = null
                }
            }
            removing = null
            report("已删除「$name」", null)
        },
        confirmBatchDelete = confirmBatchDelete,
        selectedCount = selectedIds.size,
        onBatchDismiss = { confirmBatchDelete = false },
        onConfirmBatch = {
            val n = store.removeBatch(selectedIds.toSet())
            selectedIds.clear()
            batchMode = false
            confirmBatchDelete = false
            report("已批量卸载 $n 个插件", null)
        },
    )
}

/** Result/busy state for [PluginsScreen]; import/restore/account work runs in viewModelScope with the app context only. */
internal class PluginsViewModel : androidx.lifecycle.ViewModel() {
    var message by androidx.compose.runtime.mutableStateOf<String?>(null)
    var error by androidx.compose.runtime.mutableStateOf(false)
    var busy by androidx.compose.runtime.mutableStateOf(false)
    var mode by androidx.compose.runtime.mutableStateOf(PluginWorkbenchMode.WORKBENCH)
    val scope: kotlinx.coroutines.CoroutineScope get() = viewModelScope
}
