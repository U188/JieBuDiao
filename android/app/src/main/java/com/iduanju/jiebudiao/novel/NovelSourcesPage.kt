package com.iduanju.jiebudiao.novel

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.novel.*
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun NovelSourcesPage(
    sources: List<NovelSource>,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onToggle: (NovelSource, Boolean) -> Unit,
    onDelete: (NovelSource) -> Unit,
    loading: Boolean = false,
    onLogin: (NovelSource) -> Unit = {},
    onDebug: (NovelSource) -> Unit = {},
    onEdit: (NovelSource) -> Unit = {},
    onCheckAll: () -> Unit = {},
    onReplaceRules: () -> Unit = {},
    revision: Int,
    onToggleBatch: (Set<String>, Boolean) -> Unit = { ids, on -> sources.filter { it.id in ids }.forEach { onToggle(it, on) } },
    onDeleteBatch: (Set<String>) -> Unit = { ids -> sources.filter { it.id in ids }.forEach(onDelete) },
) {
    val c = IdjThemeColors
    var filter by remember { mutableStateOf("全部") }
    var selectedGroup by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    var managing by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var deleting by remember { mutableStateOf(emptySet<String>()) }
    var inspecting by remember { mutableStateOf<String?>(null) }
    var groupPicker by remember { mutableStateOf(false) }
    fun parseGroups(raw: String): List<String> = raw.split(',', '，', ';', '；', '、', '/', '|').map { it.trim() }.filter { it.isNotEmpty() }
    val enabledCount = remember(sources) { sources.count { it.enabled } }
    val disabledCount = remember(sources, enabledCount) { sources.size - enabledCount }
    val needsLogin = remember(sources, revision) { sources.filter { it.hasLogin && !LegadoLogin.isLoggedIn(it) }.mapTo(HashSet()) { it.id } }
    val jsSources = remember(sources) { sources.filter { it.isJsSource }.mapTo(HashSet()) { it.id } }
    val checks = remember(sources, revision) { LegadoTools.allChecks() }
    val failedIds = remember(sources, checks) { sources.filter { checks[it.id]?.let { r -> r.status != LegadoTools.CheckStatus.OK } == true }.mapTo(HashSet()) { it.id } }
    val groups = remember(sources) {
        val map = LinkedHashMap<String, Int>()
        sources.forEach { sc -> parseGroups(sc.group).distinct().forEach { g -> map[g] = (map[g] ?: 0) + 1 } }
        map.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key to it.value }
    }
    LaunchedEffect(sources) {
        val valid = sources.mapTo(HashSet()) { it.id }
        selectedIds = selectedIds.intersect(valid)
        if (sources.isEmpty()) { managing = false; selectedIds = emptySet() }
        if (selectedGroup != null && groups.none { it.first == selectedGroup }) selectedGroup = null
    }
    val shown = remember(sources, filter, selectedGroup, search, failedIds, needsLogin) {
        var base = when (filter) {
            "已启用" -> sources.filter { it.enabled }
            "已停用" -> sources.filter { !it.enabled }
            "需登录" -> sources.filter { it.id in needsLogin }
            "JS源" -> sources.filter { it.id in jsSources }
            "校验失败" -> sources.filter { it.id in failedIds }
            else -> sources
        }
        val grp = selectedGroup
        if (grp != null) base = base.filter { grp in parseGroups(it.group) }
        val q = search.trim()
        if (q.isEmpty()) base else base.filter { it.name.contains(q, true) || it.id.contains(q, true) || it.group.contains(q, true) }
    }
    val visible = remember(shown) { shown.mapTo(HashSet()) { it.id } }
    val removable = remember(sources) { sources.filterNot { it.isPlugin }.mapTo(HashSet()) { it.id } }
    val allowed = remember(selectedIds, removable) { selectedIds.intersect(removable) }
    val list = rememberLazyListState()
    fun finish() { managing = false; selectedIds = emptySet() }
    fun reset() { selectedGroup = null; search = ""; filter = "全部" }
    BackHandler(managing) { finish() }
    LaunchedEffect(search, filter, selectedGroup) { list.scrollToItem(0) }
    Column(Modifier.fillMaxSize().background(c.bg).navigationBarsPadding().imePadding()) {
        NovelHeader(if (managing) "已选 ${selectedIds.size} 项" else "书源管理", { if (managing) finish() else onBack() }) {
            if (managing) GlassTextButton("完成", color = c.secondary, onClick = ::finish)
            else if (sources.isNotEmpty()) GlassTextButton("导入", color = c.secondary, icon = Icons.Rounded.Add, onClick = onAdd)
        }
        if (loading) { GlassLoadingBar(); return@Column }
        if (sources.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { NovelNotice("还没有书源", "导入书源", onAdd) }
            return@Column
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 24.dp)) {
            item("tools") {
                if (!managing) Row(Modifier.fillMaxWidth().padding(bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassTextButton("批量校验", Modifier.weight(1f).novelPaper(16.dp).heightIn(min = 64.dp), color = c.text,
                        icon = Icons.Rounded.FactCheck, fontWeight = FontWeight.SemiBold, onClick = onCheckAll)
                    GlassTextButton("替换净化", Modifier.weight(1f).novelPaper(16.dp).heightIn(min = 64.dp), color = c.text,
                        icon = Icons.Rounded.AutoFixHigh, fontWeight = FontWeight.SemiBold, onClick = onReplaceRules)
                } else Row(Modifier.horizontalScroll(rememberScrollState())) {
                    val all = visible.isNotEmpty() && selectedIds.containsAll(visible)
                    GlassTextButton(if (all) "取消全选当前" else "全选当前", color = c.secondary, enabled = visible.isNotEmpty()) {
                        selectedIds = if (all) selectedIds - visible else selectedIds + visible
                    }
                    GlassTextButton("反选", color = c.secondary) { selectedIds = (selectedIds - visible) + (visible - selectedIds) }
                    if (disabledCount > 0) GlassTextButton("勾选已停用", color = c.secondary) {
                        selectedIds = sources.filterNot { it.enabled }.mapTo(HashSet()) { it.id }
                    }
                    if (failedIds.isNotEmpty()) GlassTextButton("勾选失败", color = c.secondary) { selectedIds = failedIds }
                }
                GlassSearchField(search, { search = it }, placeholder = "搜索书源名称、域名或分组")
                NovelStrip(listOf("全部", "已启用", "已停用", "需登录", "JS源", "校验失败"), filter, { it },
                    Modifier.padding(top = 8.dp)) { filter = it }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (groups.isNotEmpty()) GlassTextButton(selectedGroup ?: "全部分组", Modifier.weight(1f, fill = false),
                        color = c.text, icon = Icons.Rounded.ExpandMore) { groupPicker = true }
                    else Text("已启用 $enabledCount / ${sources.size}", Modifier.weight(1f, fill = false), color = c.secondary, style = IdjType.action)
                    Spacer(Modifier.weight(.2f))
                    if (!managing) GlassTextButton("批量管理", color = c.secondary) { managing = true }
                }
                Hairline()
            }
            if (shown.isEmpty()) item { Box(Modifier.fillMaxWidth().heightIn(max = 220.dp), contentAlignment = Alignment.Center) {
                NovelNotice("没有匹配的书源", "清除筛选", ::reset)
            } }
            items(shown, key = { "source:${it.id}" }, contentType = { "source" }) { source ->
                val checked = source.id in selectedIds
                val result = checks[source.id]
                val note = listOfNotNull(source.kindLabel, source.group.takeIf { it.isNotBlank() },
                    if (!source.hasLogin) null else if (source.id in needsLogin) "需登录" else "已登录",
                    result?.let { if (it.status == LegadoTools.CheckStatus.OK) "${it.latencyMs} ms" else it.status.label }).joinToString(" · ")
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).pressClick {
                        if (!managing) inspecting = source.id
                        else selectedIds = if (checked) selectedIds - source.id else selectedIds + source.id
                    }.padding(vertical = 12.dp, horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (managing) Icon(if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            if (checked) "已选" else "未选", tint = if (checked) c.accent else c.tertiary)
                        else SourceSeal(source)
                        Column(Modifier.weight(1f)) {
                            Text(source.name, color = c.text, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(note, Modifier.padding(top = 5.dp), color = c.secondary, fontSize = 13.sp, lineHeight = 18.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (!managing) NovelSwitch(source.enabled, source.name) { onToggle(source, it) }
                }
                Hairline()
            }
        }
        if (managing) Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth().novelPaper(32.dp).padding(6.dp)) {
            listOf(true, false).forEach { enabled ->
                GlassTextButton(if (enabled) "启用" else "停用", Modifier.weight(1f), color = c.text, enabled = selectedIds.isNotEmpty(), fontSize = 14.sp) {
                    onToggleBatch(selectedIds, enabled); finish()
                }
            }
            GlassTextButton("删除", Modifier.weight(1f), color = c.danger, enabled = allowed.isNotEmpty(), fontSize = 14.sp) { deleting = allowed }
            GlassTextButton("清空", Modifier.weight(1f), color = c.danger, enabled = removable.isNotEmpty(), fontSize = 14.sp) { deleting = removable }
        }
    }
    if (groupPicker) GlassBottomSheet({ groupPicker = false }, title = "书源分组") {
        LazyColumn {
            item { SelectRow("全部分组", selectedGroup == null) { selectedGroup = null; groupPicker = false } }
            items(groups) { (name, count) -> SelectRow(name, selectedGroup == name, detail = "$count") { selectedGroup = name; groupPicker = false } }
        }
    }
    sources.firstOrNull { it.id == inspecting }?.let { source ->
        SourceDetail(source, source.id in needsLogin, checks[source.id], { inspecting = null }, { onToggle(source, it) },
            { onLogin(source) }, { onDebug(source) }, { onEdit(source) }, { deleting = setOf(source.id) })
    }
    if (deleting.isNotEmpty()) GlassConfirm({ deleting = emptySet() }, "删除 ${deleting.size} 个书源？", "确认删除", {
        val current = sources.firstOrNull { it.id == inspecting }
        if (current != null) onDelete(current) else onDeleteBatch(deleting)
        inspecting = null; deleting = emptySet(); finish(); reset()
    }, message = "删除后需要重新导入，不会删除书架上的书籍或已安装的插件。", destructive = true)
}

internal val NovelSource.kindLabel get() = when {
    isPlugin -> "插件"
    isJsSource -> "JS源"
    isRSS -> "RSS"
    isImage -> "图文"
    isFile -> "下载"
    bookSourceType == 1 -> "有声"
    bookSourceType == 4 -> "视频"
    else -> "文本"
}

@Composable
internal fun NovelSwitch(checked: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val colors = IdjThemeColors
    GlassSwitch(checked, onChange, colors = remember(colors) { colors.copy(accent = colors.secondary) }, label = label)
}

@Composable
private fun SourceSeal(source: NovelSource, large: Boolean = false) {
    val colors = IdjThemeColors
    Box(Modifier.size(if (large) 66.dp else 40.dp, if (large) 82.dp else 48.dp).rotate(if (large) -5f else 0f)
        .novelPaper(6.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.align(Alignment.CenterStart).width(4.dp).fillMaxHeight().background(colors.hairline, CircleShape))
        Text(source.name.take(1), fontFamily = FontFamily.Serif, fontSize = if (large) 32.sp else 20.sp,
            fontWeight = FontWeight.SemiBold, color = colors.text)
    }
}

@Composable
private fun SourceDetail(source: NovelSource, needsLogin: Boolean, result: LegadoTools.CheckResult?, onBack: () -> Unit,
                         onToggle: (Boolean) -> Unit, onLogin: () -> Unit, onDebug: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val colors = IdjThemeColors
    val context = LocalContext.current
    var copied by remember(source) { mutableStateOf(false) }
    NovelPage("书源详情", onBack) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            SourceSeal(source, large = true)
            Text(source.name, Modifier.padding(top = 18.dp), style = IdjType.sectionTitle, textAlign = TextAlign.Center, color = colors.text)
            val domain = remember(source.id) { runCatching { java.net.URI(source.id).host }.getOrNull() ?: source.id.substringBefore('?') }
            Text(domain, Modifier.padding(top = 5.dp), style = IdjType.meta, textAlign = TextAlign.Center, color = colors.secondary)
        }
        NovelPanel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("启用书源", style = IdjType.category, color = colors.text, fontWeight = FontWeight.SemiBold)
                    Text(listOf(source.group, source.kindLabel).filter { it.isNotEmpty() }.joinToString(" · "),
                        Modifier.padding(top = 5.dp), style = IdjType.meta, color = colors.secondary)
                }
                NovelSwitch(source.enabled, "启用书源", onToggle)
            }
            if (source.hasLogin) {
                Hairline()
                ImportRow(Icons.Rounded.Lock, "书源登录", if (needsLogin) "未登录" else "已登录", onLogin)
            }
        }
        Column {
            ImportRow(Icons.Rounded.FactCheck, "单源调试", result?.let { "${it.status.label} · ${it.latencyMs} ms" }, onDebug)
            if (!source.isPlugin) {
                Hairline()
                ImportRow(Icons.Rounded.Edit, "编辑书源", onClick = onEdit)
                Hairline()
                ImportRow(Icons.Rounded.ContentCopy, "导出书源", if (copied) "已复制到剪贴板" else null) {
                    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val raw = if (source.isJsSource) source.mainJs else source.json.toString(2)
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText(source.name, raw))
                    copied = true
                }
                GlassTextButton("删除书源", Modifier.fillMaxWidth().padding(top = 18.dp), color = colors.danger, onClick = onDelete)
            }
        }
    }
}
