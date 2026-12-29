package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.plugin.PluginSubscription
import com.iduanju.jiebudiao.data.CMSStore
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.components.CheckRow
import com.iduanju.jiebudiao.ui.components.GlassButton
import com.iduanju.jiebudiao.ui.components.GlassConfirm
import com.iduanju.jiebudiao.ui.components.GlassSearchField
import com.iduanju.jiebudiao.ui.components.GlassTextField
import com.iduanju.jiebudiao.ui.components.PillButton
import com.iduanju.jiebudiao.ui.components.StartupCrashLog
import com.iduanju.jiebudiao.ui.components.glassSurface
import com.iduanju.jiebudiao.ui.player.StartupLog
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun SubscriptionDetailContent(
    sub: PluginSubscription,
    adult: Boolean,
    enableCMS: Boolean,
    busy: Boolean,
    installedById: Map<String, PluginStore.Installed>,
    subPresenceCount: Map<String, Int>,
    store: PluginStore,
    cms: CMSStore,
    search: String,
    onSearchChange: (String) -> Unit,
    selectedType: String,
    onTypeChange: (String) -> Unit,
    selectedState: String,
    onStateChange: (String) -> Unit,
    runTask: (suspend () -> String) -> Unit,
    describePasted: suspend (PluginStore.Pasted) -> String,
) {
    val c = IdjThemeColors
    val scroll = rememberLazyListState()
    val page = remember(sub.url, search, selectedType, selectedState) { PluginPage(scroll = scroll) }
    val sitePage = remember(sub.url) { PluginPage() }
    val subVisiblePlugins = remember(sub.plugins, adult) { if (adult) sub.plugins else sub.plugins.filterNot { it.adult == true } }
    val subTypes = remember(subVisiblePlugins) {
        subVisiblePlugins.map { bucketKeyFor(it.type ?: "other") }.distinct()
            .sortedBy { BUCKET_ORDER.indexOf(it).let { idx -> if (idx < 0) 99 else idx } }
    }
    val updatable = remember(subVisiblePlugins, installedById) {
        subVisiblePlugins.filterTo(HashSet()) { entry ->
            val installed = installedById[entry.id]
            installed != null && entry.isUpdate(installed.version, installed.entryHash)
        }
    }
    val query = search.trim()
    val filteredEntries = remember(subVisiblePlugins, installedById, updatable, query, selectedType, selectedState) {
        subVisiblePlugins.filter { entry ->
            if (selectedType != "all" && bucketKeyFor(entry.type ?: "other") != selectedType) return@filter false
            when (selectedState) {
                "missing" -> if (entry.id in installedById) return@filter false
                "updatable" -> if (entry !in updatable) return@filter false
                "installed" -> if (entry.id !in installedById) return@filter false
            }
            query.isEmpty() || "${entry.name} ${entry.id} ${entry.description.orEmpty()} ${typeLabel(entry.type.orEmpty())}".contains(query, true)
        }
    }
    val displayEntries = remember(filteredEntries) {
        val bucketOf: (PluginSubscription.Entry) -> String = { bucketKeyFor(it.type.orEmpty()) }
        filteredEntries
            .groupBy(bucketOf)
            .toSortedMap(compareBy { key ->
                BUCKET_ORDER.indexOf(key).let { index -> if (index < 0) Int.MAX_VALUE else index }
            })
            .values
            .flatMap { entries -> entries.sortedByDescending { it.recommended } }
    }
    val actionableFiltered = remember(filteredEntries, installedById, updatable) {
        filteredEntries.filter { it.id !in installedById || it in updatable }
    }
    val subInstalledCount = remember(subVisiblePlugins, installedById) { subVisiblePlugins.count { it.id in installedById } }
    val subUpdatableCount = updatable.size
    val subVisibleCms = remember(sub.cms, enableCMS, adult) {
        if (enableCMS) sub.cms.filter { it.adult != true || adult }.distinctBy { it.api } else emptyList()
    }
    LaunchedEffect(selectedState, subUpdatableCount) {
        if (selectedState == "updatable" && subUpdatableCount == 0) onStateChange("all")
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        state = page.scroll,
        contentPadding = PaddingValues(top = 10.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("sub_header") {
            Column(Modifier.fillMaxWidth().clipProfilePanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(sub.url, color = c.secondary, style = IdjType.meta, maxLines = 2, overflow = TextOverflow.Ellipsis)
                sub.error?.takeIf { it.isNotBlank() }?.let { errText ->
                    Text("同步失败：$errText", color = c.danger, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
                if (actionableFiltered.isNotEmpty()) {
                    GlassButton(
                        text = "安装 / 更新匹配的 ${actionableFiltered.size} 项",
                        modifier = Modifier.fillMaxWidth(),
                        icon = Icons.Outlined.Download,
                        enabled = !busy,
                    ) {
                        runTask {
                            var ok = 0; var failed = 0
                            for (e in actionableFiltered) {
                                runCatching { store.interpret(e.manifest, "订阅：" + sub.url) }
                                    .onSuccess { ok++ }.onFailure { failed++ }
                            }
                            "已完成 $ok 个插件安装/更新" + if (failed > 0) "，失败 $failed 个" else ""
                        }
                    }
                }
            }
        }

        if (subVisiblePlugins.isNotEmpty()) item(key = "sub_search_filters") {
            Column(Modifier.fillMaxWidth().background(c.bg).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassSearchField(search, onSearchChange, placeholder = "搜索订阅内的插件")
                if (subTypes.size > 1) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WorkbenchChip("全部分类", selectedType == "all") { onTypeChange("all") }
                        subTypes.forEach { tk ->
                            WorkbenchChip(bucketStyle(tk).label, selectedType == tk) { onTypeChange(tk) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WorkbenchChip("全部 ${subVisiblePlugins.size}", selectedState == "all") { onStateChange("all") }
                    WorkbenchChip("未安装 ${subVisiblePlugins.size - subInstalledCount}", selectedState == "missing") { onStateChange("missing") }
                    if (subUpdatableCount > 0) WorkbenchChip("可更新 $subUpdatableCount", selectedState == "updatable") { onStateChange("updatable") }
                    WorkbenchChip("已安装 $subInstalledCount", selectedState == "installed") { onStateChange("installed") }
                }
                if (displayEntries.size > PluginPageSize) PluginPager(page, "订阅插件", displayEntries.size)
            }
        }

        if (subVisiblePlugins.isEmpty() && subVisibleCms.isEmpty()) {
            item { ProfileNote("此订阅暂无可用内容") }
        } else if (filteredEntries.isEmpty() && subVisiblePlugins.isNotEmpty()) {
            item("sub_empty") {
                EmptyWorkbenchCard(
                    icon = Icons.Outlined.FilterAltOff,
                    title = "当前筛选下没有插件",
                    sub = "可切换分类或清空搜索词查看更多插件。",
                    actionLabel = "重置筛选",
                ) { onSearchChange(""); onTypeChange("all"); onStateChange("all") }
            }
        } else {
            itemsIndexed(displayEntries.pluginPage(page.number), key = { index, entry -> "sube_${index}_${entry.id}" }) { _, e ->
                val inst = installedById[e.id]
                val newer = e in updatable
                val dupCount = subPresenceCount[e.id] ?: 1
                val verLine = when {
                    inst != null && newer && inst.version == e.version -> "v${inst.version} · 内容有更新"
                    inst != null && newer -> "v${inst.version} → v${e.version}"
                    e.version != null -> "v${e.version}"
                    else -> null
                }
                val subLine = listOfNotNull(
                    verLine,
                    if (dupCount > 1) "同时存在于 $dupCount 个订阅" else null,
                    e.description?.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                ProfileCard {
                    EntryRow(
                        title = e.name,
                        recommended = e.recommended,
                        tags = listOfNotNull(
                            e.type?.takeIf { it.isNotBlank() }?.let(::typeLabel),
                            if (e.adult == true) "18+" else null,
                        ),
                        action = when { inst == null -> "安装"; newer -> "更新"; else -> null },
                        sub = subLine,
                        busy = busy,
                    ) {
                        runTask { describePasted(store.interpret(e.manifest, "订阅：" + sub.url)) }
                    }
                }
            }
        }

        if (subVisibleCms.isNotEmpty()) {
            item("sub_cms_hdr") {
                ProfileSection("附带采集站")
            }
            if (subVisibleCms.size > PluginPageSize) item("sub_cms_pages") { PluginPager(sitePage, "采集站", subVisibleCms.size) }
            items(subVisibleCms.pluginPage(sitePage.number), key = { "subc_${it.api}" }) { e ->
                val added = cms.sites.any { st -> runCatching { com.iduanju.jiebudiao.core.cms.MacCMS.normalize(e.api) == st.api }.getOrDefault(false) }
                ProfileCard {
                    EntryRow(
                        title = e.name,
                        tags = listOfNotNull("MacCMS", if (e.adult == true) "18+" else null),
                        action = if (added) null else "添加",
                        sub = e.api,
                        busy = busy,
                    ) {
                        runTask { val st = cms.add(e.name, e.api, e.adult ?: false, "订阅：" + sub.url); "已添加采集站 ${st.name}" }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkbenchChip(label: String, selected: Boolean, onClick: () -> Unit) =
    ProfileChoice(label, selected, Modifier.widthIn(min = 64.dp), onSelect = onClick)

@Composable
internal fun EmptyWorkbenchCard(icon: ImageVector, title: String, sub: String, actionLabel: String, onAction: () -> Unit) {
    val c = IdjThemeColors
    Column(
        Modifier.fillMaxWidth().clipProfilePanel().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.accent, modifier = Modifier.size(22.dp))
        }
        Text(title, color = c.text, style = profileRowTitle, textAlign = TextAlign.Center)
        Text(sub, color = c.secondary, style = profileSubtitle, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        PillButton(actionLabel, onClick = onAction)
    }
}

@Composable
private fun EntryRow(title: String, tags: List<String>, action: String?, sub: String?, busy: Boolean, recommended: Boolean = false, onAction: () -> Unit) {
    val c = IdjThemeColors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = c.text, style = profileRowTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val detail = (tags + listOfNotNull(if (recommended) "推荐" else null, sub?.takeIf { it.isNotBlank() })).joinToString(" · ")
            if (detail.isNotEmpty()) Text(detail, color = c.secondary, style = profileSubtitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (action != null) TextAction(action, enabled = !busy, onClick = onAction)
        else Text("已安装", color = c.ok, style = IdjType.meta, modifier = Modifier.padding(horizontal = 12.dp))
    }
}

/**
 * Per-plugin settings editor for `manifest.settings` (text/select/secret). Values load from [PluginStore.pluginSettings] with each setting's default as fallback and save in
 * one [PluginStore.setPluginSettings] call (which drops the live instance, so changes apply immediately).
 * Secret values render only inside their masked field — never in labels, logs, or toasts.
 */
@Composable
internal fun PluginSettingsDialog(
    pluginId: String,
    pluginName: String,
    store: PluginStore,
    onDismiss: () -> Unit,
    onToast: (String?, String?) -> Unit,
) {
    val c = IdjThemeColors
    // manifest 校验不拒绝重复 key：弹窗侧按 key 去重（保留首次声明），
    // 避免 LazyColumn items key 重复抛 IllegalArgumentException，
    // 也避免 values/save 以 key 为键时后声明覆盖先声明。
    val settings = remember(pluginId) { store.manifest(pluginId)?.settings.orEmpty().distinctBy { it.key } }
    val values = remember(pluginId) {
        val stored = store.pluginSettings(pluginId)
        mutableStateMapOf<String, String>().apply {
            settings.forEach { s -> put(s.key, stored[s.key] ?: s.default ?: "") }
        }
    }

    fun save() {
        store.setPluginSettings(pluginId, settings.associate { s -> s.key to (values[s.key] ?: "") })
        onToast("已保存，立即生效", null)
        onDismiss()
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .heightIn(min = 260.dp, max = 580.dp)
                .glassSurface(RoundedCornerShape(24.dp), shadowRadius = 24.dp, fallbackAlpha = 2.4f)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text("$pluginName · 插件设置", color = c.text, style = IdjType.navigationTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }

            if (settings.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("该插件未声明可配置项", color = c.tertiary, fontSize = 13.sp)
                }
            } else {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(settings, key = { "setting_${it.key}" }) { s ->
                        val label = s.name.ifBlank { s.key }
                        val value = values[s.key] ?: ""
                        when (s.type) {
                            "secret" -> GlassTextField(
                                value,
                                { values[s.key] = it },
                                label = label,
                                secure = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                            )
                            "select" -> if (s.options.isEmpty()) {
                                GlassTextField(value, { values[s.key] = it }, label = label)
                            } else {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(label, color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                                    Row(
                                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        s.options.forEach { opt ->
                                            WorkbenchChip(opt, value == opt) { values[s.key] = opt }
                                        }
                                    }
                                }
                            }
                            else -> GlassTextField(value, { values[s.key] = it }, label = label)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextAction("取消", onClick = onDismiss)
                Spacer(Modifier.width(10.dp))
                PillButton(title = "保存", enabled = settings.isNotEmpty()) { save() }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogHeader(title: String, count: Int, actions: @Composable RowScope.() -> Unit) {
    val colors = IdjThemeColors
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Column {
            Text(title, color = colors.text, style = IdjType.navigationTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("共 $count 条记录", color = colors.secondary, style = IdjType.meta)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

@Composable
internal fun PluginLogDialog(
    pluginId: String,
    pluginName: String,
    store: PluginStore,
    onDismiss: () -> Unit,
    onToast: (String) -> Unit,
) {
    val c = IdjThemeColors
    val clip = LocalClipboardManager.current
    var lines by remember(pluginId) { mutableStateOf(store.logLines(pluginId)) }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 560.dp)
                .glassSurface(RoundedCornerShape(24.dp), shadowRadius = 24.dp, fallbackAlpha = 2.4f)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LogHeader("$pluginName 运行日志", lines.size) {
                TextAction("刷新") { lines = store.logLines(pluginId) }
                if (lines.isNotEmpty()) {
                    TextAction("复制") {
                        clip.setText(androidx.compose.ui.text.AnnotatedString(lines.joinToString("\n")))
                        onToast("已复制运行日志")
                    }
                    com.iduanju.jiebudiao.ui.components.GlassTextButton("清空", color = c.danger, fontSize = 13.sp) {
                        store.clearLogs(pluginId)
                        lines = emptyList()
                        onToast("已清空「$pluginName」运行日志")
                    }
                }
            }
            if (lines.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("暂无运行日志", color = c.tertiary, fontSize = 13.sp)
                }
            } else {
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.bg.copy(alpha = 0.55f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(lines.asReversed()) { line ->
                        Text(
                            line,
                            color = c.text,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextAction("关闭", onClick = onDismiss)
            }
        }
    }
}

@Composable
internal fun StartupLogDialog(
    onDismiss: () -> Unit,
    onToast: (String) -> Unit,
) {
    val c = IdjThemeColors
    val clip = LocalClipboardManager.current
    var lines by remember { mutableStateOf(StartupLog.snapshot()) }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 560.dp)
                .glassSurface(RoundedCornerShape(24.dp), shadowRadius = 24.dp, fallbackAlpha = 2.4f)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LogHeader("起播性能日志", lines.size) {
                TextAction("刷新") { lines = StartupLog.snapshot() }
                if (lines.isNotEmpty()) {
                    TextAction("复制") {
                        clip.setText(androidx.compose.ui.text.AnnotatedString(lines.joinToString("\n")))
                        onToast("已复制")
                    }
                    com.iduanju.jiebudiao.ui.components.GlassTextButton("清空", color = c.danger, fontSize = 13.sp) {
                        StartupLog.clearBuffer()
                        lines = emptyList()
                    }
                }
            }
            if (lines.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("暂无起播记录，播放任意一集后回来查看", color = c.tertiary, fontSize = 13.sp, textAlign = TextAlign.Center)
                }
            } else {
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.bg.copy(alpha = 0.55f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(lines.asReversed()) { line ->
                        Text(
                            line,
                            color = c.text,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextAction("关闭", onClick = onDismiss)
            }
        }
    }
}

/** Splits `crash.log` text into whole entries (newest last); a marker-less tail stays one entry. */
private fun crashLogEntries(content: String): List<String> {
    if (content.isBlank()) return emptyList()
    val marker = StartupCrashLog.ENTRY_MARKER
    if (!content.contains(marker)) return listOf(content.trim())
    val out = mutableListOf<String>()
    content.split(marker).forEachIndexed { i, part ->
        if (part.isNotBlank()) out.add(if (i == 0) part.trim() else "$marker$part".trim())
    }
    return out
}

@Composable
internal fun CrashLogDialog(
    onDismiss: () -> Unit,
    onToast: (String) -> Unit,
) {
    val c = IdjThemeColors
    val clip = LocalClipboardManager.current
    val ctx = LocalContext.current
    var content by remember { mutableStateOf(StartupCrashLog.readCrashLog(ctx)) }
    val entries = remember(content) { crashLogEntries(content) }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 560.dp)
                .glassSurface(RoundedCornerShape(24.dp), shadowRadius = 24.dp, fallbackAlpha = 2.4f)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LogHeader("崩溃日志", entries.size) {
                TextAction("刷新") { content = StartupCrashLog.readCrashLog(ctx) }
                if (content.isNotBlank()) {
                    TextAction("复制") {
                        clip.setText(androidx.compose.ui.text.AnnotatedString(content))
                        onToast("已复制")
                    }
                    com.iduanju.jiebudiao.ui.components.GlassTextButton("清空", color = c.danger, fontSize = 13.sp) {
                        if (StartupCrashLog.clearCrashLog(ctx)) {
                            content = ""
                        } else {
                            content = StartupCrashLog.readCrashLog(ctx)
                            onToast("清空失败")
                        }
                    }
                }
            }
            if (content.isBlank()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("暂无崩溃记录", color = c.tertiary, fontSize = 13.sp, textAlign = TextAlign.Center)
                }
            } else {
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.bg.copy(alpha = 0.55f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(entries.asReversed()) { entry ->
                        SelectionContainer {
                            Text(
                                entry,
                                color = c.text,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextAction("关闭", onClick = onDismiss)
            }
        }
    }
}

private val UrlKeyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done, autoCorrectEnabled = false)

@Composable
internal fun InputDialog(title: String, hint: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val trimmed = text.trim()
    val ready = trimmed.isNotEmpty()
    GlassConfirm(onDismiss, title, "添加", { onDone(trimmed) }, message = hint, confirmEnabled = ready) {
        GlassTextField(text, { text = it }, placeholder = "https://…", keyboardOptions = UrlKeyboard, keyboardActions = KeyboardActions(onDone = { if (ready) onDone(trimmed) }))
    }
}

@Composable
internal fun PasteDialog(onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val clip = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }
    GlassConfirm(onDismiss, "粘贴插件内容", "安装", { onDone(text) }, confirmEnabled = text.isNotBlank()) {
        GlassTextField(text, { text = it }, placeholder = ".idjplugin、M3U 频道列表或 TVBox JSON 配置", singleLine = false, minLines = 5, maxLines = 8, fontSize = 13.sp)
        TextAction("从剪贴板粘贴") { clip.getText()?.text?.let { text = it } }
    }
}

@Composable
internal fun CMSDialog(adultUnlocked: Boolean, onDismiss: () -> Unit, onDone: (String, String, Boolean) -> Unit) {
    var name by remember { mutableStateOf("") }
    var api by remember { mutableStateOf("") }
    var adult by remember { mutableStateOf(false) }
    val ready = api.trim().isNotEmpty()
    GlassConfirm(onDismiss, "添加采集站", "添加", { onDone(name.trim(), api.trim(), adultUnlocked && adult) },
        message = "自动使用 HTTPS。添加成功后将开启苹果 CMS 采集站。", confirmEnabled = ready) {
        GlassTextField(name, { name = it }, label = "名称（可空）")
        Spacer(Modifier.height(10.dp))
        GlassTextField(api, { api = it }, label = "采集接口", placeholder = "https://…/api.php/provide/vod/", keyboardOptions = UrlKeyboard, keyboardActions = KeyboardActions(onDone = { if (ready) onDone(name.trim(), api.trim(), adultUnlocked && adult) }))
        if (adultUnlocked) CheckRow("成人站（解锁成人内容后才显示）", adult, { adult = it })
    }
}

internal fun typeLabel(type: String) = bucketStyle(type).label
internal fun originLabel(o: String) = when {
    o == "内置" -> "i短剧"; o == "paste" -> "粘贴"; o == "file" -> "文件"; o.startsWith("订阅：") -> "订阅"
    o.startsWith("https://") -> runCatching { java.net.URI(o).host }.getOrNull() ?: "网址"; else -> o
}
