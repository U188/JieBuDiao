package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.PluginManifest
import com.iduanju.jiebudiao.core.plugin.PluginSubscription
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.GlassConfirm
import com.iduanju.jiebudiao.ui.components.GlassToast
import com.iduanju.jiebudiao.ui.components.PillButton
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun PluginAddSheet(onDismiss: () -> Unit, onDialog: (String) -> Unit, onPick: () -> Unit) {
    GlassBottomSheet(onDismiss, title = "添加插件", doneText = "关闭", scroll = true) {
        LinkRow("从网址添加", Icons.Outlined.Link) { onDialog("url") }
        LinkRow("本地导入", Icons.Outlined.FolderOpen, sub = ".idjplugin 文件 · 支持多选") { onPick() }
        LinkRow("粘贴内容", Icons.Outlined.ContentPaste, sub = "插件文本、链接、M3U 或 TVBox 配置") { onDialog("paste") }
        LinkRow("添加订阅", Icons.Outlined.RssFeed) { onDialog("sub") }
        LinkRow("添加采集站", Icons.Outlined.Dns) { onDialog("cms") }
    }
}

@Composable
internal fun PluginStore.rememberManifest(plugin: PluginStore.Installed): PluginManifest? {
    val cached = cachedManifest(plugin)
    if (cached == null) LaunchedEffect(plugin) { loadManifest(plugin) }
    return cached
}

@Composable
internal fun PluginDetailsSheet(
    plugin: PluginStore.Installed, update: PluginSubscription.Entry?, scope: CoroutineScope, busy: Boolean, onDismiss: () -> Unit,
    onLogin: () -> Unit, onUpdate: () -> Unit, onLog: () -> Unit, onSettings: () -> Unit,
    runTask: (suspend () -> String) -> Unit,
) {
    val app = IdjApp.instance
    val colors = IdjThemeColors
    val accounts = app.pluginAccounts
    val id = plugin.id
    val manifest = app.plugins.rememberManifest(plugin)
    val profile = accounts.profile(id)
    var confirmClear by remember { mutableStateOf(false) }
    GlassBottomSheet(onDismiss, title = plugin.name, doneText = "关闭", scroll = true) {
        val status = if (plugin.enabled) "已启用" else "已停用"
        Text("${typeLabel(plugin.type)} · v${plugin.version} · $status · ${originLabel(plugin.origin)}",
            color = colors.secondary, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
        if (update != null) {
            val label = if (plugin.version == update.version) "更新插件内容" else "更新到 v${update.version}"
            PillButton(label, Modifier.fillMaxWidth(), enabled = !busy) { onDismiss(); onUpdate() }
        }
        if (manifest?.login == true) {
            if (profile == null) {
                LinkRow("登录账号", Icons.Outlined.Person) { onDismiss(); onLogin() }
            } else {
                LinkRow("立即同步", Icons.Outlined.Sync, sub = listOfNotNull(profile.nickname, accounts.lastSyncNote[id]).joinToString(" · ")) {
                    scope.launch {
                        accounts.syncAccount(id, force = true)
                        GlassToast.show(accounts.lastSyncNote[id] ?: "同步完成")
                    }
                }
                LinkRow("退出账号", Icons.AutoMirrored.Outlined.Logout) {
                    scope.launch { accounts.logout(id); GlassToast.show("已退出「${plugin.name}」账号") }
                }
            }
        }
        if (!manifest?.settings.isNullOrEmpty()) LinkRow("插件设置", Icons.Outlined.Tune) { onDismiss(); onSettings() }
        LinkRow("运行日志", Icons.AutoMirrored.Outlined.ListAlt) { onDismiss(); onLog() }
        LinkRow("清除插件数据", Icons.Outlined.Storage) { confirmClear = true }
    }
    if (confirmClear) GlassConfirm({ confirmClear = false }, "清除插件数据？", "清除", {
        confirmClear = false
        onDismiss()
        runTask { app.plugins.clearData(id); "已清除「${plugin.name}」的数据" }
    }, message = "将清除插件设置、登录信息和本地存储，保留插件本身。", destructive = true, confirmEnabled = !busy)
}
