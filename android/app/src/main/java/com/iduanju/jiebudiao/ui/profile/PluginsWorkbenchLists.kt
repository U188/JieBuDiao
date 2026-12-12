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

/** List-item builders for the plugin workbench modes, split out of PluginsScreen.kt (no behaviour change). */
internal fun LazyListScope.channelWorkbenchItems(
    c: IdjColors,
    store: PluginStore,
    accounts: PluginAccountManager,
    scope: CoroutineScope,
    adult: Boolean,
    installed: List<PluginStore.Installed>,
    grouped: Map<String, List<PluginStore.Installed>>,
    activeBuckets: List<String>,
    forceExpand: Boolean,
    hiddenAdultCount: Int,
    updatesMap: Map<String, Pair<String, PluginSubscription.Entry>>,
    bundled: List<Pair<String, PluginManifest>>,
    busy: Boolean,
    search: String,
    onSearchChange: (String) -> Unit,
    filter: String,
    onFilterChange: (String) -> Unit,
    batchMode: Boolean,
    selectedIds: MutableList<String>,
    collapsedBuckets: MutableList<String>,
    onOpenDialog: (String) -> Unit,
    onOpenLogin: (String) -> Unit,
    onOpenLogs: (String, String) -> Unit,
    onOpenDomains: (String, String) -> Unit,
    onOpenSettings: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
    report: (String?, String?) -> Unit,
    runTask: (suspend () -> String) -> Unit,
    describePasted: suspend (PluginStore.Pasted) -> String,
) {
    item("wb_search_chips") {
        val disabledCount = installed.count { !it.enabled }
        val loginCount = installed.count { store.manifest(it.id)?.login == true }
        val adultCount = installed.count { it.adult }
        val anyCollapsed = activeBuckets.any { it in collapsedBuckets }
        WorkbenchSearchBar(
            search = search,
            onSearchChange = onSearchChange,
            filter = filter,
            onFilterChange = onFilterChange,
            totalCount = installed.size,
            disabledCount = disabledCount,
            updatableCount = updatesMap.size,
            loginCount = loginCount,
            adultCount = adultCount,
            showFoldToggle = activeBuckets.isNotEmpty() && !forceExpand,
            anyCollapsed = anyCollapsed,
            onToggleFoldAll = {
                if (anyCollapsed) collapsedBuckets.clear()
                else { collapsedBuckets.clear(); collapsedBuckets.addAll(activeBuckets) }
            },
        )
    }

    if (installed.isEmpty()) {
        item("wb_empty_zero") {
            EmptyWorkbenchCard(
                icon = Icons.Outlined.Extension,
                title = "还没有安装任何插件",
                sub = "点击右上角「+」从网址、本地文件、剪贴板或订阅源导入 .idjplugin 插件包。",
                actionLabel = "从网址或订阅添加",
            ) { onOpenDialog("url") }
        }
    } else if (activeBuckets.isEmpty()) {
        item("wb_empty_filter") {
            EmptyWorkbenchCard(
                icon = Icons.Outlined.FilterAltOff,
                title = "没有匹配的插件",
                sub = "请更换搜索关键词或清除状态筛选。",
                actionLabel = "重置筛选",
            ) { onSearchChange(""); onFilterChange("all") }
        }
    } else {
        activeBuckets.forEach { bk ->
            val bucketList = grouped[bk].orEmpty()
            val isCollapsed = !forceExpand && (bk in collapsedBuckets)
            val st = bucketStyle(c, bk)
            val bucketEnabled = bucketList.count { it.enabled }
            val allEnabled = bucketEnabled == bucketList.size
            val bucketUpdates = bucketList.count { updatesMap.containsKey(it.id) }
            val bucketIds = bucketList.map { it.id }.toSet()
            val allSelectedInBucket = bucketIds.isNotEmpty() && bucketIds.all { it in selectedIds }

            item(key = "hdr_$bk", contentType = "bucket_header") {
                BucketHeaderRow(
                    style = st,
                    enabledCount = bucketEnabled,
                    totalCount = bucketList.size,
                    updatesCount = bucketUpdates,
                    collapsed = isCollapsed,
                    batchMode = batchMode,
                    allSelectedInBucket = allSelectedInBucket,
                    allEnabled = allEnabled,
                    onToggleCollapse = {
                        if (!forceExpand) {
                            if (isCollapsed) collapsedBuckets.remove(bk) else collapsedBuckets.add(bk)
                        }
                    },
                    onToggleBucketSelect = {
                        if (allSelectedInBucket) selectedIds.removeAll(bucketIds)
                        else bucketIds.forEach { if (it !in selectedIds) selectedIds.add(it) }
                    },
                    onToggleBucketEnabled = { store.setEnabledBatch(bucketIds, !allEnabled) },
                )
            }

            if (!isCollapsed) {
                itemsIndexed(bucketList, key = { _, p -> "pl_${p.id}" }, contentType = { _, _ -> "plugin_row" }) { idx, p ->
                    val isLast = idx == bucketList.lastIndex
                    val rowShape = if (isLast) RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp) else RoundedCornerShape(0.dp)
                    val manifest = remember(p.id, p.version) { store.manifest(p.id) }
                    val allowsLogin = manifest?.login == true
                    val prof = accounts.profile(p.id)
                    val syncNote = accounts.lastSyncNote[p.id]
                    val updatePair = updatesMap[p.id]
                    val selected = p.id in selectedIds
                    val accountPart = when {
                        !allowsLogin -> null
                        prof != null -> "已登录：${prof.nickname}" + (syncNote?.let { " · $it" } ?: "")
                        else -> "支持账号登录"
                    }
                    val subText = listOfNotNull(
                        "v${p.version} · ${originLabel(p.origin)} · ${if (p.enabled) "已启用" else "已停用"}",
                        updatePair?.second?.version?.let { "可更新至 v$it" },
                        accountPart,
                    ).joinToString("\n")

                    Column(
                        Modifier.fillMaxWidth()
                            .padding(bottom = if (isLast) 6.dp else 0.dp)
                            .clip(rowShape)
                            .background(if (selected) c.accentSoft else c.card)
                            .border(0.8.dp, c.cardBorder, rowShape)
                            .then(
                                if (batchMode) Modifier.clickable {
                                    if (selected) selectedIds.remove(p.id) else selectedIds.add(p.id)
                                } else Modifier,
                            ),
                    ) {
                        if (idx > 0) Hairline(Modifier.padding(start = 46.dp))
                        WorkbenchPluginRow(
                            title = p.name,
                            tags = listOfNotNull(
                                if (updatePair != null) "可更新" else null,
                                if (prof != null) "已登录" else null,
                                if (p.extraDomains.isNotEmpty()) "授权域 +${p.extraDomains.size}" else null,
                                if (p.adult) "18+" else null,
                            ),
                            sub = subText,
                            on = p.enabled,
                            hasUpdate = updatePair != null,
                            batchMode = batchMode,
                            selected = selected,
                            onToggle = { store.setEnabled(p.id, it) },
                            extraActions = buildList {
                                if (updatePair != null) {
                                    val (subUrl, entry) = updatePair
                                    add("更新到 v${entry.version}" to {
                                        if (!busy) runTask { describePasted(store.interpret(entry.manifest, "订阅：$subUrl")) }
                                    })
                                }
                                if (allowsLogin) {
                                    if (prof == null) {
                                        add("登录账号" to { onOpenLogin(p.id) })
                                    } else {
                                        add("立即同步" to {
                                            scope.launch {
                                                accounts.syncAccount(p.id, force = true)
                                                report(accounts.lastSyncNote[p.id] ?: "同步完成", null)
                                            }
                                        })
                                        add("退出账号" to {
                                            scope.launch {
                                                accounts.logout(p.id)
                                                report("已退出「${p.name}」账号", null)
                                            }
                                        })
                                    }
                                }
                                if (!manifest?.settings.isNullOrEmpty()) {
                                    add("插件设置" to { onOpenSettings(p.id, p.name) })
                                }
                                val domLabel = if (p.extraDomains.isNotEmpty()) "域名权限（+${p.extraDomains.size}）" else "域名权限"
                                add(domLabel to { onOpenDomains(p.id, p.name) })
                                add("查看运行日志" to { onOpenLogs(p.id, p.name) })
                                add("清除 Cookie 与存储" to {
                                    store.clearData(p.id)
                                    report("已清除「${p.name}」的数据", null)
                                })
                            },
                            onRemove = { onRemove("plugin:${p.id}", p.name) },
                        )
                    }
                }
            } else {
                item(key = "sp_$bk") { Spacer(Modifier.height(6.dp)) }
            }
        }
    }

    if (hiddenAdultCount > 0) {
        item("hidden_adult_note") {
            Text(
                "另有 $hiddenAdultCount 个 18+ 插件已隐藏：在「片源管理」解锁后显示。",
                color = c.secondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
        }
    }

    if (bundled.isNotEmpty()) {
        val visibleBundled = bundled.filter { !it.second.adult || adult }
        val missingBundled = visibleBundled.filter { (_, m) -> store.plugins.none { it.id == m.id } }
        item("bundled_hdr") {
            Spacer(Modifier.height(10.dp))
            Group(
                "推荐插件（App 内置）",
                footer = if (visibleBundled.isEmpty()) "App 内置了 ${bundled.size} 个成人视频与漫画插件，在「片源管理」打开成人内容后显示。" else null,
            ) {
                if (missingBundled.size > 1) {
                    LinkRow("一键安装全部推荐（${missingBundled.size}）", ProfileIcons.add) {
                        if (!busy) runTask {
                            var ok = 0
                            for ((file, _) in missingBundled) runCatching { store.install(store.bundledText(file), "内置") }.onSuccess { ok++ }
                            "已安装 $ok 个推荐插件"
                        }
                    }
                    RowDivider()
                }
                visibleBundled.forEachIndexed { i, (file, m) ->
                    if (i > 0) Hairline(Modifier.padding(start = 14.dp))
                    val inst = store.plugins.firstOrNull { it.id == m.id }
                    val newer = inst != null && PluginManifest.compare(m.version, inst.version) > 0
                    EntryRow(
                        m.name,
                        listOfNotNull(m.type?.label, if (m.adult) "18+" else null),
                        when { inst == null -> "安装"; newer -> "更新"; else -> null },
                        sub = m.description,
                        padded = true,
                    ) {
                        runTask { val r = store.install(store.bundledText(file), "内置"); "已安装「${r.name}」${r.version}" }
                    }
                }
            }
        }
    }

    item("sandbox_footer") {
        Text(
            "插件运行在 QuickJS 沙箱中，仅能访问 manifest 声明的域名；未成年相关内容一律过滤。",
            color = c.tertiary,
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
        )
    }
}

internal fun LazyListScope.subscriptionListItems(
    c: IdjColors,
    store: PluginStore,
    adult: Boolean,
    enableCMS: Boolean,
    installedById: Map<String, PluginStore.Installed>,
    busy: Boolean,
    failedSubCount: Int,
    subListSearch: String,
    onSubListSearchChange: (String) -> Unit,
    subListFilter: String,
    onSubListFilterChange: (String) -> Unit,
    onOpenSubDetail: (PluginSubscription, Int) -> Unit,
    onOpenDialog: (String) -> Unit,
    report: (String?, String?) -> Unit,
    runTask: (suspend () -> String) -> Unit,
) {
    val subQ = subListSearch.trim().lowercase()
    val filteredSubs = store.subscriptions.filter { s ->
        val hasUpdate = s.plugins.any { e ->
            (e.adult != true || adult) &&
                installedById[e.id]?.let { inst -> e.isUpdate(inst.version, store.installedEntryHash(inst.id)) } == true
        }
        when (subListFilter) {
            "updates" -> if (!hasUpdate) return@filter false
            "failed" -> if (s.error.isNullOrBlank()) return@filter false
        }
        subQ.isEmpty() || "${s.name} ${s.url}".lowercase().contains(subQ)
    }
    val subsWithUpdates = store.subscriptions.count { s ->
        s.plugins.any { e ->
            (e.adult != true || adult) &&
                installedById[e.id]?.let { inst -> e.isUpdate(inst.version, store.installedEntryHash(inst.id)) } == true
        }
    }

    item("sub_l1_controls") {
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassSearchField(subListSearch, onSubListSearchChange, placeholder = "搜索订阅名称或链接", minHeight = 40.dp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WorkbenchChip("全部 ${store.subscriptions.size}", subListFilter == "all") { onSubListFilterChange("all") }
                if (subsWithUpdates > 0) WorkbenchChip("有更新 $subsWithUpdates", subListFilter == "updates", tint = c.accentWarm) { onSubListFilterChange("updates") }
                if (failedSubCount > 0) WorkbenchChip("失败 $failedSubCount", subListFilter == "failed", tint = c.danger) { onSubListFilterChange("failed") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("添加订阅", Modifier.weight(1f), icon = Icons.Outlined.Add, small = true, height = 34.dp) { onOpenDialog("sub") }
                if (store.subscriptions.isNotEmpty()) {
                    PillButton(
                        if (busy) "刷新中…" else "刷新全部",
                        Modifier.weight(1f),
                        icon = Icons.Outlined.Sync,
                        tone = PillTone.Ink,
                        small = true,
                        height = 34.dp,
                        enabled = !busy,
                    ) {
                        runTask { store.refreshSubscriptions(); "已并发刷新 ${store.subscriptions.size} 个订阅" }
                    }
                }
                if (failedSubCount > 0) {
                    Box(
                        Modifier.height(34.dp).clip(CircleShape).background(c.dangerSoft)
                            .clickable { report("已清理 ${store.removeFailedSubscriptions()} 个失效订阅", null) }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("清失效", color = c.danger, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (store.subscriptions.isEmpty()) {
        item("sub_empty_zero") {
            EmptyWorkbenchCard(
                icon = Icons.Outlined.RssFeed,
                title = "还没有添加任何订阅源",
                sub = "添加 subscription.json 链接后，可按分类搜索并按需挑装，不再铺满整页。",
                actionLabel = "添加订阅地址",
            ) { onOpenDialog("sub") }
        }
    } else if (filteredSubs.isEmpty()) {
        item("sub_empty_filter") {
            EmptyWorkbenchCard(
                icon = Icons.Outlined.SearchOff,
                title = "没有匹配的订阅源",
                sub = "尝试更换关键词或切换状态筛选。",
                actionLabel = "重置筛选",
            ) { onSubListSearchChange(""); onSubListFilterChange("all") }
        }
    } else {
        items(filteredSubs, key = { "sub_card_${it.url}" }, contentType = { "sub_card" }) { s ->
            val visEntries = s.plugins.filter { it.adult != true || adult }
            val instInSub = visEntries.count { installedById.containsKey(it.id) }
            val updInSub = visEntries.count { e ->
                installedById[e.id]?.let { inst -> e.isUpdate(inst.version, store.installedEntryHash(inst.id)) } == true
            }
            SubscriptionSummaryCard(
                sub = s,
                visibleCount = visEntries.size,
                installedCount = instInSub,
                updatableCount = updInSub,
                showCmsCount = enableCMS && s.cms.isNotEmpty(),
                onClick = { onOpenSubDetail(s, updInSub) },
            )
        }
    }
}

internal fun LazyListScope.macCmsListItems(
    cms: CMSStore,
    visibleCms: List<CMSSite>,
    cmsSearch: String,
    onCmsSearchChange: (String) -> Unit,
    cmsFilter: String,
    onCmsFilterChange: (String) -> Unit,
    onOpenDialog: (String) -> Unit,
    onRemove: (String, String) -> Unit,
) {
    val cq = cmsSearch.trim().lowercase()
    val filteredCms = visibleCms.filter { s ->
        when (cmsFilter) {
            "enabled" -> if (!s.enabled) return@filter false
            "disabled" -> if (s.enabled) return@filter false
            "adult" -> if (!s.adult) return@filter false
        }
        cq.isEmpty() || "${s.name} ${s.api}".lowercase().contains(cq)
    }

    item("cms_controls") {
        val c = IdjThemeColors
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassSearchField(cmsSearch, onCmsSearchChange, placeholder = "搜索采集站名称或接口地址", minHeight = 40.dp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WorkbenchChip("全部 ${visibleCms.size}", cmsFilter == "all") { onCmsFilterChange("all") }
                    WorkbenchChip("已启用", cmsFilter == "enabled", tint = c.ok) { onCmsFilterChange("enabled") }
                    WorkbenchChip("已停用", cmsFilter == "disabled") { onCmsFilterChange("disabled") }
                    if (visibleCms.any { it.adult }) WorkbenchChip("18+", cmsFilter == "adult", tint = c.danger) { onCmsFilterChange("adult") }
                }
                PillButton("添加", icon = Icons.Outlined.Add, small = true, height = 32.dp) { onOpenDialog("cms") }
            }
        }
    }

    if (visibleCms.isEmpty()) {
        item("cms_empty_zero") {
            EmptyWorkbenchCard(
                icon = Icons.Outlined.Dns,
                title = "暂未添加苹果 CMS 采集站",
                sub = "采集站使用内置苹果 CMS v10 适配器（?ac=list / ?ac=detail），仅支持 HTTPS 直链播放。",
                actionLabel = "添加采集站",
            ) { onOpenDialog("cms") }
        }
    } else if (filteredCms.isEmpty()) {
        item("cms_empty_filter") {
            EmptyWorkbenchCard(
                icon = Icons.Outlined.FilterAltOff,
                title = "没有匹配的采集站",
                sub = "请更换搜索关键词或重置筛选。",
                actionLabel = "重置筛选",
            ) { onCmsSearchChange(""); onCmsFilterChange("all") }
        }
    } else {
        items(filteredCms, key = { "cms_${it.key}" }, contentType = { "cms_row" }) { s ->
            Box(Modifier.fillMaxWidth().padding(bottom = 8.dp).dsCard(16.dp)) {
                SourceRow(
                    ProfileIcons.server,
                    s.name,
                    if (s.adult) listOf("18+") else emptyList(),
                    "${runCatching { java.net.URI(s.api).host }.getOrNull() ?: ""} · ${s.categories.size} 个分类",
                    s.enabled,
                    onToggle = { cms.setEnabled(s.key, it) },
                ) { onRemove("cms:${s.key}", s.name) }
            }
        }
    }
}

@Composable
internal fun PluginsTopBarTrailing(
    activeSub: PluginSubscription?,
    busy: Boolean,
    hasUpdates: Boolean,
    enableCMS: Boolean,
    addMenuOpen: Boolean,
    onToggleAddMenu: (Boolean) -> Unit,
    allowInsecure: Boolean,
    onToggleInsecure: (Boolean) -> Unit,
    onRefreshSub: (PluginSubscription) -> Unit,
    onDeleteSub: (PluginSubscription) -> Unit,
    onRefreshAll: () -> Unit,
    onOpenDialog: (String) -> Unit,
    onPickFiles: () -> Unit,
) {
    val c = IdjThemeColors
    if (activeSub != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlainIconButton(Icons.Outlined.Refresh, "刷新此订阅", tint = c.text, iconSize = 20.dp) { onRefreshSub(activeSub) }
            PlainIconButton(Icons.Outlined.Delete, "删除订阅", tint = c.danger, iconSize = 20.dp) { onDeleteSub(activeSub) }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                PlainIconButton(Icons.Outlined.Sync, "检查更新", tint = if (hasUpdates) c.accentWarm else c.text, iconSize = 20.dp) {
                    if (!busy) onRefreshAll()
                }
                if (hasUpdates) {
                    Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp).size(7.dp).clip(CircleShape).background(c.accentWarm))
                }
            }
            Box {
                PlainIconButton(Icons.Outlined.Add, "添加插件或订阅", tint = c.accent, iconSize = 22.dp) { onToggleAddMenu(true) }
                GlassMenu(addMenuOpen, { onToggleAddMenu(false) }) {
                    GlassMenuItem("从网址添加", icon = ProfileIcons.link) { onToggleAddMenu(false); onOpenDialog("url") }
                    GlassMenuItem("从文件导入（支持多选）", icon = ProfileIcons.file) { onToggleAddMenu(false); onPickFiles() }
                    GlassMenuItem("粘贴插件 / M3U / TVBox", icon = ProfileIcons.paste) { onToggleAddMenu(false); onOpenDialog("paste") }
                    GlassMenuDivider()
                    GlassMenuItem("添加订阅地址", icon = Icons.Outlined.RssFeed) { onToggleAddMenu(false); onOpenDialog("sub") }
                    if (enableCMS) {
                        GlassMenuItem("添加采集站（苹果 CMS）", icon = ProfileIcons.server) { onToggleAddMenu(false); onOpenDialog("cms") }
                    }
                    GlassMenuDivider()
                    GlassMenuItem(
                        "允许不安全的订阅/插件地址",
                        selected = allowInsecure,
                        detail = if (allowInsecure) "已开启" else "已关闭",
                    ) { onToggleInsecure(!allowInsecure) }
                }
            }
        }
    }
}

@Composable
internal fun PluginsMainList(
    top: Dp,
    bottomInset: Dp,
    listState: LazyListState,
    store: PluginStore,
    cms: CMSStore,
    accounts: PluginAccountManager,
    scope: CoroutineScope,
    adult: Boolean,
    enableCMS: Boolean,
    showCmsTab: Boolean,
    effectiveMode: PluginWorkbenchMode,
    onModeChange: (PluginWorkbenchMode) -> Unit,
    installed: List<PluginStore.Installed>,
    filteredInstalled: List<PluginStore.Installed>,
    hiddenAdultCount: Int,
    installedById: Map<String, PluginStore.Installed>,
    updatesMap: Map<String, Pair<String, PluginSubscription.Entry>>,
    bundled: List<Pair<String, PluginManifest>>,
    visibleCms: List<CMSSite>,
    busy: Boolean,
    message: String?,
    error: Boolean,
    search: String,
    onSearchChange: (String) -> Unit,
    filter: String,
    onFilterChange: (String) -> Unit,
    batchMode: Boolean,
    onBatchModeChange: (Boolean) -> Unit,
    selectedIds: MutableList<String>,
    collapsedBuckets: MutableList<String>,
    autoCollapsedBuckets: MutableList<String>,
    subListSearch: String,
    onSubListSearchChange: (String) -> Unit,
    subListFilter: String,
    onSubListFilterChange: (String) -> Unit,
    cmsSearch: String,
    onCmsSearchChange: (String) -> Unit,
    cmsFilter: String,
    onCmsFilterChange: (String) -> Unit,
    onOpenSubDetail: (PluginSubscription, Int) -> Unit,
    onOpenDialog: (String) -> Unit,
    onOpenLogin: (String) -> Unit,
    onOpenLogs: (String, String) -> Unit,
    onOpenDomains: (String, String) -> Unit,
    onOpenSettings: (String, String) -> Unit,
    onRemove: (String, String) -> Unit,
    report: (String?, String?) -> Unit,
    runTask: (suspend () -> String) -> Unit,
    describePasted: suspend (PluginStore.Pasted) -> String,
) {
    val c = IdjThemeColors
    val enabledCount = installed.count { it.enabled }
    val updatableCount = updatesMap.size
    val failedSubCount = store.subscriptions.count { !it.error.isNullOrBlank() }

    val grouped = filteredInstalled.groupBy { bucketKeyFor(it.type) }
    val activeBuckets = BUCKET_ORDER.filter { !grouped[it].isNullOrEmpty() }
    val forceExpand = search.trim().isNotEmpty() || filter != "all"

    LaunchedEffect(activeBuckets, installed.size) {
        for (bk in activeBuckets) {
            if ((grouped[bk]?.size ?: 0) > 8 && bk !in autoCollapsedBuckets) {
                autoCollapsedBuckets.add(bk)
                if (bk !in collapsedBuckets) collapsedBuckets.add(bk)
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().imePadding(),
        state = listState,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = top + 10.dp,
            bottom = bottomInset + if (batchMode && effectiveMode == PluginWorkbenchMode.WORKBENCH) 96.dp else 44.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        item("health_strip") {
            HealthOverviewRow(
                enabledCount = enabledCount,
                totalCount = installed.size,
                updatableCount = updatableCount,
                subCount = store.subscriptions.size,
                failedSubCount = failedSubCount,
                effectiveMode = effectiveMode,
                filter = filter,
                onTapEnabled = {
                    onModeChange(PluginWorkbenchMode.WORKBENCH)
                    onFilterChange(if (filter == "enabled") "all" else "enabled")
                },
                onTapUpdatable = {
                    onModeChange(PluginWorkbenchMode.WORKBENCH)
                    onFilterChange(if (filter == "updatable") "all" else "updatable")
                },
                onTapSubs = {
                    onModeChange(PluginWorkbenchMode.SUBS)
                    if (failedSubCount > 0) onSubListFilterChange("failed")
                },
            )
        }

        item("mode_bar") {
            ModeSwitcherRow(
                effectiveMode = effectiveMode,
                showCmsTab = showCmsTab,
                installedCount = installed.size,
                subCount = store.subscriptions.size,
                cmsCount = visibleCms.size,
                batchMode = batchMode,
                onModeChange = onModeChange,
                onBatchModeChange = onBatchModeChange,
            )
        }

        if (message != null) {
            item("msg_note") { Box(Modifier.padding(bottom = 10.dp)) { Note(message, error) } }
        }

        when (effectiveMode) {
            PluginWorkbenchMode.WORKBENCH -> channelWorkbenchItems(
                c = c,
                store = store,
                accounts = accounts,
                scope = scope,
                adult = adult,
                installed = installed,
                grouped = grouped,
                activeBuckets = activeBuckets,
                forceExpand = forceExpand,
                hiddenAdultCount = hiddenAdultCount,
                updatesMap = updatesMap,
                bundled = bundled,
                busy = busy,
                search = search,
                onSearchChange = onSearchChange,
                filter = filter,
                onFilterChange = onFilterChange,
                batchMode = batchMode,
                selectedIds = selectedIds,
                collapsedBuckets = collapsedBuckets,
                onOpenDialog = onOpenDialog,
                onOpenLogin = onOpenLogin,
                onOpenLogs = onOpenLogs,
                onOpenDomains = onOpenDomains,
                onOpenSettings = onOpenSettings,
                onRemove = onRemove,
                report = report,
                runTask = runTask,
                describePasted = describePasted,
            )
            PluginWorkbenchMode.SUBS -> subscriptionListItems(
                c = c,
                store = store,
                adult = adult,
                enableCMS = enableCMS,
                installedById = installedById,
                busy = busy,
                failedSubCount = failedSubCount,
                subListSearch = subListSearch,
                onSubListSearchChange = onSubListSearchChange,
                subListFilter = subListFilter,
                onSubListFilterChange = onSubListFilterChange,
                onOpenSubDetail = onOpenSubDetail,
                onOpenDialog = onOpenDialog,
                report = report,
                runTask = runTask,
            )
            PluginWorkbenchMode.CMS -> macCmsListItems(
                cms = cms,
                visibleCms = visibleCms,
                cmsSearch = cmsSearch,
                onCmsSearchChange = onCmsSearchChange,
                cmsFilter = cmsFilter,
                onCmsFilterChange = onCmsFilterChange,
                onOpenDialog = onOpenDialog,
                onRemove = onRemove,
            )
        }
    }
}

/** Dialogs hosted by PluginsScreen; actions stay in the screen via callbacks. */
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
    managingDomainsPlugin: Pair<String, String>?,
    onManagingDismiss: () -> Unit,
    onDomainsToast: (String?, String?) -> Unit,
    settingsPlugin: Pair<String, String>?,
    onSettingsDismiss: () -> Unit,
    onSettingsToast: (String?, String?) -> Unit,
    removing: Pair<String, String>?,
    onRemoveDismiss: () -> Unit,
    onConfirmRemove: (String, String) -> Unit,
    confirmBatchDelete: Boolean,
    selectedCount: Int,
    onBatchDismiss: () -> Unit,
    onConfirmBatch: () -> Unit,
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
    managingDomainsPlugin?.let { (pid, pname) ->
        PluginDomainsDialog(
            pluginId = pid,
            pluginName = pname,
            store = store,
            onDismiss = onManagingDismiss,
            onToast = { ok, err -> onDomainsToast(ok, err) },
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
    if (confirmBatchDelete) {
        GlassConfirm(
            onDismissRequest = onBatchDismiss,
            title = "批量卸载 $selectedCount 个插件？",
            message = "卸载后将移除所选插件包及本地存储，可随时从订阅或本地文件重新安装。",
            confirmText = "批量卸载",
            destructive = true,
            onConfirm = { onConfirmBatch() },
        )
    }
}
