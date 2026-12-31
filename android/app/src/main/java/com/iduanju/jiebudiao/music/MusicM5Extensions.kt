package com.iduanju.jiebudiao.music

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
internal fun M5Extensions(page: M5Page, list: LazyListState, padding: PaddingValues, catalogs: List<MusicCatalogSource>) {
    val vm: MusicSettingsViewModel = viewModel(key = "m5-${page.name}")
    if (page == M5Page.NAS) {
        M5Nas(list, padding, vm)
        return
    }
    val free = page == M5Page.MusicFree
    if (free) MusicFreePage(list, padding, catalogs, vm) else LxPage(list, padding, vm)
    if (vm.adding.value) ImportSource(page, vm)
}

private enum class PluginFilter(val label: String) { All("全部"), Catalog("可浏览"), Disabled("已停用") }

@Composable
private fun MusicFreePage(
    list: LazyListState, padding: PaddingValues, catalogs: List<MusicCatalogSource>, vm: MusicSettingsViewModel,
) {
    val store = IdjApp.instance.musicFreeStore
    val plugins = store.plugins
    val enabled = plugins.count { it.enabled }
    val available = catalogs.mapTo(mutableSetOf()) { it.id }
    val usable = plugins.count { it.pluginID in available }
    var filter by rememberSaveable { mutableStateOf(PluginFilter.All) }
    val visible = when (filter) {
        PluginFilter.All -> plugins
        PluginFilter.Catalog -> plugins.filter { it.pluginID in available }
        PluginFilter.Disabled -> plugins.filterNot { it.enabled }
    }
    M5List(list, padding) {
        item("summary") {
            M5Card(featured = true) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Outlined.LibraryMusic, null, Modifier.size(32.dp).rotate(-8f), tint = IdjThemeColors.accent)
                    Column(Modifier.weight(1f)) {
                        Text("$enabled 个已启用", style = MusicType.section, color = IdjThemeColors.text)
                        M5Note("$usable 个可用于浏览")
                    }
                    M5PrimaryAction(if (vm.importing) "导入中" else "导入", !vm.busy) { vm.adding.value = true }
                }
                vm.importResult?.let { M5Note(it) }
            }
        }
        if (store.subscriptions.isNotEmpty()) item("subscriptions") { M5Heading("订阅") }
        items(store.subscriptions, key = { "subscription:${it.id}" }) { subscription ->
            M5Card {
                M5Heading(subscription.name, item = true)
                M5Note("${subscription.pluginCount} 个插件 · 已添加")
                ExtensionTools(vm, subscription.id, subscription.name, removeLabel = "移除订阅", removeNote = "已导入的插件会保留。",
                    updateLabel = "更新订阅", update = {
                        val result = store.refreshSubscription(subscription)
                        "${result.plugins.size} 个插件" + if (result.failedCount > 0) "，跳过 ${result.failedCount} 个" else ""
                    }, remove = { store.removeSubscription(subscription.id) })
            }
        }
        if (plugins.isEmpty()) {
            item("empty") {
                M5Heading("尚无插件")
                M5Note("支持单个 .js 插件或 plugins.json 订阅链接。")
            }
        } else {
            item("filter") {
                M5Segments(PluginFilter.entries, filter, { option ->
                    val count = when (option) {
                        PluginFilter.All -> plugins.size
                        PluginFilter.Catalog -> usable
                        PluginFilter.Disabled -> plugins.size - enabled
                    }
                    "${option.label} $count"
                }) { filter = it }
            }
            if (visible.isEmpty()) item("emptyFilter") {
                M5Heading("该分类暂无插件") { M5Action("查看全部") { filter = PluginFilter.All } }
            }
        }
        items(visible, key = { it.pluginID }) { plugin ->
            val browse = plugin.pluginID in available
            M5Card {
                M5Heading(plugin.name, item = true) {
                    GlassSwitch(plugin.enabled, { store.setEnabled(plugin.id, it) }, enabled = !vm.busy, label = "启用${plugin.name}")
                }
                M5Note(listOf(plugin.author, "v${plugin.version}").filter { it.isNotBlank() }.joinToString(" · "))
                Badges(plugin.capabilityBadges)
                if (!plugin.enabled) M5Note("已停用") else if (!browse) M5Note("仅提供辅助能力，不能作为浏览音源。")
                ExtensionTools(vm, plugin.id, plugin.name, promote = if (plugin.id == plugins.first().id) null else ({ store.promote(plugin.id) }),
                    update = if ((plugin.sourceURL ?: plugin.srcUrl).isNullOrBlank()) null else ({ store.refresh(plugin).name }),
                    removeLabel = "移除插件", removeNote = "将从本机移除，订阅仍保留。", remove = { store.remove(plugin.id) })
            }
        }
    }
}

@Composable
private fun LxPage(list: LazyListState, padding: PaddingValues, vm: MusicSettingsViewModel) {
    val store = IdjApp.instance.lxMusicStore
    val sources = store.sources
    val labels = remember(sources) {
        val known = mapOf("wy" to "网易云", "tx" to "QQ", "kg" to "酷狗", "kw" to "酷我", "mg" to "咪咕", "qs" to "汽水", "local" to "本地")
        sources.flatMap { it.sources.entries }.associate { (key, declaration) ->
            key to (known[key] ?: declaration.name.ifBlank { key })
        }
    }
    val platforms = labels.keys
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val platform = selected?.takeIf { it in platforms }
    val queue = sources.filter { source ->
        source.enabled && if (platform == null) source.sources.keys.any { source.supports(it, "musicUrl") }
        else source.supports(platform, "musicUrl")
    }
    val prefer = store.preferLXSource
    M5List(list, padding) {
        if (sources.isNotEmpty()) item("flow") {
            M5Card(featured = true) {
                M5Heading("解析顺序") {
                    M5Action("平台 · ${labels[platform] ?: "全部"}") { choosing = true }
                }
                val names = queue.map { it.name }
                val sequence = if (prefer) names + "原音源" else listOf("原音源") + names
                Badges(sequence.mapIndexed { index, name -> "${index + 1}  $name" }, highlightFirst = homeSkin.musicToned)
                M5Note(when {
                    queue.isEmpty() -> "没有匹配的已启用解析源"
                    prefer -> "先尝试匹配的洛雪源，再尝试原音源。"
                    else -> "原音源失败或只能试听时，再尝试匹配的洛雪源。"
                })
                M5Toggle("优先使用洛雪音源", prefer, "不改变浏览音源或当前播放。", store::setPrefer)
            }
        }
        item("import") {
            val header: @Composable () -> Unit = {
                M5Heading(if (sources.isEmpty()) "添加播放解析源" else "解析源 · ${sources.count { it.enabled }} 个启用") {
                    M5PrimaryAction(if (vm.importing) "导入中" else "导入音源", !vm.busy) { vm.adding.value = true }
                }
                if (sources.isEmpty()) M5Note("支持洛雪 .js 解析源，不会替换发现或搜索的曲库。")
                vm.importResult?.let { M5Note(it) }
            }
            if (sources.isEmpty() && homeSkin.musicToned) M5Card(featured = true) { header() } else header()
        }
        itemsIndexed(sources, key = { _, source -> source.id }) { index, source ->
            val order = queue.indexOfFirst { it.id == source.id }
            val remote = !source.sourceURL.isNullOrBlank()
            val status = when {
                !source.enabled -> "已停用"
                order < 0 -> if (platform == null) "未声明播放解析能力" else "不支持所选平台"
                remote -> "可在线更新"
                else -> "本地导入"
            }
            M5Card {
                val rank = if (order < 0) "—" else (order + 1).toString().padStart(2, '0')
                M5Heading("$rank  ${source.name}", item = true) {
                    GlassSwitch(source.enabled, { store.setEnabled(source.id, it) }, enabled = !vm.busy, label = "启用${source.name}")
                }
                M5Note(listOf(source.author, "v${source.version}", status).filter { it.isNotBlank() }.joinToString(" · "))
                Badges(source.platformBadges)
                val qualities = source.sources.filterKeys { platform == null || it == platform }.values.flatMap { it.qualitys }.distinct()
                M5Note(if (qualities.isEmpty()) "未声明音质" else "声明音质 · ${qualities.joinToString(" / ")}")
                ExtensionTools(vm, source.id, source.name, promote = if (index == 0) null else ({ store.promote(source.id) }),
                    update = if (remote) ({ store.refresh(source).name }) else null, remove = { store.remove(source.id) })
            }
        }
    }
    if (choosing) GlassBottomSheet({ choosing = false }, title = "匹配平台", scroll = true) {
        M5Choice("全部", null, platform == null) { selected = null; choosing = false }
        platforms.forEach { key -> M5Choice(labels.getValue(key), null, platform == key) { selected = key; choosing = false } }
    }
}

@Composable
private fun Badges(labels: List<String>, highlightFirst: Boolean = false) {
    val colors = IdjThemeColors
    if (labels.isNotEmpty()) M5Actions {
        labels.forEachIndexed { index, label ->
            val first = highlightFirst && index == 0
            Text(label, Modifier.background(if (first) colors.accent else colors.selectionFill, RoundedCornerShape(7.dp)).padding(7.dp, 4.dp),
                color = if (first) colors.onAccent else colors.accent, style = IdjType.meta)
        }
    }
}

@Composable
private fun ExtensionTools(
    vm: MusicSettingsViewModel, id: String, name: String, promote: (() -> Unit)? = null,
    removeLabel: String = "移除", removeNote: String = "移除后将不再使用此音源。", updateLabel: String = "更新",
    update: (suspend () -> String)?, remove: () -> Unit,
) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    val failed = id in vm.updateFailures
    vm.updateNotes[id]?.let { M5Note(it, error = failed) }
    M5Actions {
        if (promote != null) M5Action("置顶", !vm.busy, action = promote)
        if (update != null) M5Action(if (vm.updating == id) "更新中" else if (failed) "重试更新" else updateLabel, !vm.busy) { vm.refresh(id, update) }
        M5Action(removeLabel, !vm.busy, danger = true) { confirming = true }
    }
    if (confirming) M5Confirm("确认$removeLabel？", "「$name」$removeNote", removeLabel, { confirming = false }) {
        vm.updateNotes.remove(id)
        vm.updateFailures.remove(id)
        remove()
    }
}

@Composable
private fun ImportSource(page: M5Page, vm: MusicSettingsViewModel) {
    val context = LocalContext.current
    val free = page == M5Page.MusicFree
    var address by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importSource(free, file = uri)
    }
    PlayerBottomSheet("导入${page.title}", { vm.importError = null; vm.adding.value = false }) {
        M5Note(if (free) "仅导入可信的 .js 插件或 plugins.json 订阅链接。" else "仅导入可信的洛雪自定义音源 .js 文件。")
        GlassTextField(address, { address = it; vm.importError = null }, label = "链接", enabled = !vm.busy, error = vm.importError)
        M5Actions {
            M5Action("从剪贴板读取", !vm.busy) {
                val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.primaryClip
                val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                vm.importError = null
                when {
                    text.isBlank() -> vm.importError = "剪贴板为空"
                    '\n' !in text && (text.startsWith("https://") || text.startsWith("http://")) -> address = text
                    else -> vm.importSource(free, script = text)
                }
            }
            M5Action("本地 .js 文件", !vm.busy) { picker.launch(arrayOf("*/*")) }
        }
        GlassButton("链接导入", Modifier.fillMaxWidth(), enabled = address.isNotBlank(), loading = vm.importing) {
            val url = address.trim()
            if (url.toHttpUrlOrNull() == null) vm.importError = "请输入有效的 HTTP 或 HTTPS 链接"
            else vm.importSource(free, url = url)
        }
    }
}
