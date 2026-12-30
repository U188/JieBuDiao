package com.iduanju.jiebudiao.ui.tv.sync

import androidx.lifecycle.viewModelScope

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.data.WebDAVSync
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.tv.TvRoutes
import com.iduanju.jiebudiao.ui.tv.components.LocalTvOverlayHost
import com.iduanju.jiebudiao.ui.tv.components.TvButton
import com.iduanju.jiebudiao.ui.tv.components.TvIcon
import com.iduanju.jiebudiao.ui.tv.components.TvIconView
import com.iduanju.jiebudiao.ui.tv.components.TvListRow
import com.iduanju.jiebudiao.ui.tv.components.TvListGroup
import com.iduanju.jiebudiao.ui.tv.components.TvToggleSwitch
import com.iduanju.jiebudiao.ui.tv.components.openTextEntry
import com.iduanju.jiebudiao.ui.tv.focus.LocalTvToast
import com.iduanju.jiebudiao.ui.tv.focus.TvCatchAll
import androidx.compose.runtime.CompositionLocalProvider
import com.iduanju.jiebudiao.ui.tv.focus.LocalTvCatchAll
import com.iduanju.jiebudiao.ui.tv.focus.LocalTvNavigate
import com.iduanju.jiebudiao.ui.tv.focus.TvPage
import com.iduanju.jiebudiao.ui.tv.focus.TvPageShell
import com.iduanju.jiebudiao.ui.tv.formatSeconds
import com.iduanju.jiebudiao.ui.tv.theme.TvDimens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 两栏都是全高入口：左右键跨栏并回到另一栏上次停留的位置（§4 第 6 条）。 */
val SYNC_ASIDE = TvCatchAll("sync:aside")
val SYNC_MAIN = TvCatchAll("sync:main")
private const val ASIDE_WIDTH_DP = 400
private const val PULLED_LIMIT = 4
private const val SECRET_DOT = "•"
private const val JIANGUOYUN_URL = "https://dav.jianguoyun.com/dav/"
private val FIELDS = listOf(
    SyncField("serverUrl", TvIcon.Link, "服务器地址", "输入 Alist / OpenList / NAS 等服务的 WebDAV 根地址", snippets = listOf("https://", "http://", ".com", "/dav/")),
    SyncField("username", TvIcon.Person, "账号 / 邮箱", "账号 / 邮箱", snippets = listOf("@qq.com", "@163.com", "@gmail.com", ".com")),
    SyncField("password", TvIcon.Key, "应用密码", "应用密码", isSecret = true),
    SyncField("folder", TvIcon.Folder, "远程目录", "远程目录（默认 JieBuDiao）", snippets = listOf(WebDAVSync.cleanFolder(""))),
)
private const val FOOTNOTE = "密码只保存在本机，不会写入导出的备份文件。坚果云请前往网页版「安全选项」生成应用专用密码。"

/** 配置字段定义：名称、图标、label、占位、是否密码、快捷片段。 */
data class SyncField(val name: String, val icon: TvIcon, val label: String, val placeholder: String, val isSecret: Boolean = false, val snippets: List<String> = emptyList())

/** WebDAV 多端同步（原型 sync.js）：左栏状态 / 操作 / 最近合并，右栏快捷填充、配置、自动同步、管理。 */
@Composable
fun TvSyncScreen() {
    val sync = IdjApp.instance.webdav
    TvPage(routeKey = TvRoutes.SYNC, initialFocus = { if (sync.isConfigured) "sync:now" else "sync:preset:jianguoyun" }) {
        TvPageShell {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TvDimens.spaceXxl)) {
                SyncAside(sync, Modifier.width(ASIDE_WIDTH_DP.dp))
                SyncMain(sync, Modifier.weight(1f))
            }
        }
    }
}

/** 左栏吸顶：标题、状态卡、同步操作、结果提示、「最近一次从云端合并」。 */
@Composable
private fun SyncAside(sync: WebDAVSync, modifier: Modifier) {
    val toast = LocalTvToast.current
    val vm: TvSyncViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "tv-sync")
    val result = vm.result
    val isError = vm.isError
    vm.pendingToast?.let { msg -> androidx.compose.runtime.LaunchedEffect(msg) { vm.pendingToast = null; toast.show(msg) } }
    CompositionLocalProvider(LocalTvCatchAll provides SYNC_ASIDE) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(TvDimens.spaceLg)) {
            Text("WebDAV 多端同步", color = IdjThemeColors.text, fontSize = TvDimens.textDisplay, fontWeight = FontWeight.ExtraBold)
            StatusCard(sync)
            ActionButtons(sync) { kind -> vm.run(sync, kind) }
            result?.let { Text(it, color = if (isError) IdjThemeColors.danger else IdjThemeColors.ok, fontSize = TvDimens.textSmall, modifier = Modifier.testTag("sync:result")) }
            PulledSection(sync.lastPulled)
        }
    }
}

/** 右栏随页面滚动：快捷填充、服务器配置、自动同步、管理。 */
@Composable
private fun SyncMain(sync: WebDAVSync, modifier: Modifier) {
    val toast = LocalTvToast.current
    val host = LocalTvOverlayHost.current
    CompositionLocalProvider(LocalTvCatchAll provides SYNC_MAIN) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(TvDimens.spaceXl)) { MainGroups(sync, host, toast) }
    }
}

private suspend fun runKind(sync: WebDAVSync, kind: String): String = when (kind) {
    "test" -> sync.testConnection()
    "push" -> sync.pushOnly()
    "pull" -> sync.pullOnly()
    else -> sync.syncNow()
}

/** 主按钮与三个玻璃按钮；忙碌时显示进行中的文案并变暗。 */
@Composable
private fun ActionButtons(sync: WebDAVSync, run: (String) -> Unit) {
    val busy = sync.busy
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TvDimens.spaceMd)) {
        TvButton("sync:now", busy ?: "立即双向同步（推荐）", { run("sync") }, tone = com.iduanju.jiebudiao.ui.tv.components.TvButtonTone.Primary, enabled = busy == null, icon = { TvIconView(TvIcon.Sync, tint = IdjThemeColors.onAccent) })
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TvDimens.spaceMd)) {
        TvButton("sync:test", "测试并保存", { run("test") }, enabled = busy == null)
        TvButton("sync:push", "仅上传", { run("push") }, enabled = busy == null)
        TvButton("sync:pull", "仅拉取", { run("pull") }, enabled = busy == null)
    }
}

/** 状态卡：已配置 → 多端智能合并同步；否则尚未配置。 */
@Composable
private fun StatusCard(sync: WebDAVSync) {
    val c = IdjThemeColors
    val configured = sync.isConfigured
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TvDimens.spaceLg)) {
        TvIconView(if (configured) TvIcon.CloudUpload else TvIcon.CloudOff, tint = c.accent, size = 28.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (configured) "多端智能合并同步" else "尚未配置 WebDAV", color = c.text, fontSize = TvDimens.textTitle, fontWeight = FontWeight.Bold)
            Text(statusDetail(sync), color = c.secondary, fontSize = TvDimens.textMeta)
        }
    }
}

private fun statusDetail(sync: WebDAVSync): String {
    sync.busy?.let { return it }
    val status = sync.lastStatus ?: return "与 iOS / Android 多端互通：双向合并播放进度（含删除）与收藏。"
    return if (sync.lastSyncAt > 0L) "$status · ${stamp(sync.lastSyncAt)}" else status
}

private fun stamp(timestamp: Long): String {
    val date = java.util.Date(timestamp)
    val fmt = java.text.SimpleDateFormat("M月d日 HH:mm", java.util.Locale.CHINA)
    return fmt.format(date)
}

/** 「最近一次从云端合并」：手机上看到哪，电视上 OK 接着看；列表为空时不显示。 */
@Composable
private fun PulledSection(pulled: List<com.iduanju.jiebudiao.data.WatchProgress>) {
    val navigate = LocalTvNavigate.current
    if (pulled.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(TvDimens.spaceSm)) {
        Text("最近一次从云端合并", color = IdjThemeColors.secondary, fontSize = TvDimens.textMeta, fontWeight = FontWeight.SemiBold)
        TvListGroup {
            pulled.take(PULLED_LIMIT).forEach { p ->
                TvListRow(key = "sync:pulled:${p.seriesId}", title = "《${p.title}》", subtitle = "看到第 ${p.episodeNumber} 集 · ${formatSeconds(p.seconds)}", icon = TvIcon.CloudDownload,
                    onClick = { navigate(com.iduanju.jiebudiao.ui.Routes.resume(p)) }, trailing = { Text("接着看", color = IdjThemeColors.accent, fontSize = TvDimens.textMeta, modifier = Modifier.padding(end = TvDimens.spaceXs)); TvIconView(TvIcon.Play, tint = IdjThemeColors.accent) })
            }
        }
    }
}

@Composable
private fun MainGroups(sync: WebDAVSync, host: com.iduanju.jiebudiao.ui.tv.components.TvOverlayHost, toast: com.iduanju.jiebudiao.ui.tv.focus.TvToast) {
    SyncGroup("常用服务快捷填充") {
        TvListRow(key = "sync:preset:jianguoyun", title = "坚果云 WebDAV", icon = TvIcon.CloudUpload, subtitle = JIANGUOYUN_URL, onClick = {
            editConfig(sync, toast) {
                saveServer(sync, JIANGUOYUN_URL)
                toast.show("已填入坚果云地址，请填写注册邮箱与应用专用密码")
            }
        })
    }
    SyncGroup("服务器配置", footer = FOOTNOTE) {
        FIELDS.forEach { field -> FieldRow(sync, field, host) }
        AutoSyncRow(sync, toast)
    }
    if (sync.isConfigured) SyncGroup("管理") {
        TvListRow("sync:clear", "清除 WebDAV 配置", icon = TvIcon.Delete, isDanger = true, onClick = {
            host.confirm("清除 WebDAV 配置？", "仅清除本机保存的服务器信息与密码，不会删除云端已同步文件。", "清除配置") {
                if (sync.busy != null) toast.show("同步进行中")
                else { sync.clearConfig(); toast.show("已清除 WebDAV 配置") }
            }
        })
    }
}

@Composable
private fun SyncGroup(title: String, footer: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(TvDimens.spaceSm)) {
        Text(title, color = IdjThemeColors.secondary, fontSize = TvDimens.textMeta, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = TvDimens.spaceXs))
        TvListGroup { content() }
        footer?.let { Text(it, color = IdjThemeColors.secondary, fontSize = TvDimens.textSmall) }
    }
}

/** 配置字段行：空时显示占位文字；填写后显示值（密码为掩码）。OK 打开系统输入法。 */
@Composable
private fun FieldRow(sync: WebDAVSync, field: SyncField, host: com.iduanju.jiebudiao.ui.tv.components.TvOverlayHost) {
    val toast = LocalTvToast.current
    val value = fieldValue(sync, field.name)
    val shown = if (field.isSecret) SECRET_DOT.repeat(value.length) else value
    val subtitle = if (value.isEmpty()) field.placeholder else "$shown"
    TvListRow(key = "sync:field:${field.name}", title = if (value.isEmpty()) field.label else field.label, subtitle = subtitle, icon = field.icon, onClick = {
        openTextEntry(host, com.iduanju.jiebudiao.ui.tv.components.TvTextEntrySpec(title = field.label, value = value, placeholder = field.placeholder, isSecret = field.isSecret, snippets = field.snippets) { next ->
            editConfig(sync, toast) { applyField(sync, field.name, next) }
        })
    })
}

private fun fieldValue(sync: WebDAVSync, name: String): String = when (name) { "serverUrl" -> sync.serverURL; "username" -> sync.username; "password" -> sync.password; else -> sync.remoteFolder }

private fun editConfig(sync: WebDAVSync, toast: com.iduanju.jiebudiao.ui.tv.focus.TvToast, change: () -> Unit) {
    if (sync.busy != null) {
        toast.show("同步进行中")
        return
    }
    try {
        change()
    } catch (e: WebDAVSync.SyncException) {
        toast.show(e.message ?: "保存失败")
    }
}

private fun saveServer(sync: WebDAVSync, url: String) {
    val changed = url.trim() != sync.serverURL.trim()
    sync.saveConfig(url = url, secret = if (changed) "" else sync.password, automatic = !changed && sync.autoSync)
}

private fun applyField(sync: WebDAVSync, name: String, value: String) {
    when (name) {
        "serverUrl" -> saveServer(sync, value)
        "username" -> {
            val changed = value.trim() != sync.username.trim()
            sync.saveConfig(user = value, secret = if (changed) "" else sync.password, automatic = !changed && sync.autoSync)
        }
        "password" -> sync.saveConfig(secret = value)
        else -> sync.saveConfig(folder = value)
    }
}

/** 自动多端同步：启动与切到后台时自动双向合并。 */
@Composable
private fun AutoSyncRow(sync: WebDAVSync, toast: com.iduanju.jiebudiao.ui.tv.focus.TvToast) {
    TvListRow("sync:auto", "自动多端同步", icon = TvIcon.Sync, subtitle = "启动与切到后台时自动双向合并进度和插件", onClick = {
        editConfig(sync, toast) {
            sync.saveConfig(automatic = !sync.autoSync)
            toast.show(if (sync.autoSync) "已开启自动多端同步" else "已关闭自动多端同步")
        }
    }, trailing = { TvToggleSwitch(sync.autoSync) })
}


/** Sync result for [SyncAside]; actions run in viewModelScope, the toast is shown by the page via [pendingToast]. */
internal class TvSyncViewModel : androidx.lifecycle.ViewModel() {
    var result by androidx.compose.runtime.mutableStateOf<String?>(null); private set
    var isError by androidx.compose.runtime.mutableStateOf(false); private set
    var pendingToast by androidx.compose.runtime.mutableStateOf<String?>(null)

    /** Ignored while a sync is running (original runAction behaviour). */
    fun run(sync: WebDAVSync, kind: String) {
        if (sync.busy != null) return
        viewModelScope.launch {
            val (msg, failed) = try { runKind(sync, kind) to false }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { (e.message ?: "操作失败") to true }
            result = msg; isError = failed; pendingToast = msg
        }
    }
}
