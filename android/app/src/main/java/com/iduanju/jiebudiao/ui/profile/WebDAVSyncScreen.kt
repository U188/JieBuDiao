package com.iduanju.jiebudiao.ui.profile

import androidx.lifecycle.viewModelScope

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WebDAVSyncScreen(onBack: () -> Unit) {
    val c = IdjThemeColors
    val sync = IdjApp.instance.webdav
    val vm: WebDAVSyncViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "webdav-sync")
    val scope = vm.scope
    var message by vm::message
    var isError by vm::isError
    var confirmClear by remember { mutableStateOf(false) }

    fun runAction(work: suspend () -> String) {
        scope.launch {
            runCatching { work() }
                .onSuccess { msg ->
                    message = msg
                    isError = false
                    GlassToast.show(msg, long = true)
                }
                .onFailure { e ->
                    val err = e.message ?: "同步失败"
                    message = err
                    isError = true
                    GlassToast.show(err, long = true)
                }
        }
    }

    val lastSuccess = remember(sync.lastSyncAt) {
        sync.lastSyncAt.takeIf { it > 0 }?.let { SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(it)) }
    }

    ProfileSettingsPage("WebDAV 多端同步", onBack) {
        Row(
            Modifier.fillMaxWidth().profileLayer(hero = true).background(c.surface).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconWell(if (sync.isConfigured) Icons.Outlined.CloudUpload else Icons.Outlined.CloudOff, 46.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (sync.isConfigured) "多端同步" else "尚未配置 WebDAV", color = c.text, style = profileRowTitle)
                Text(sync.busy ?: sync.lastStatus ?: "同步进度、收藏、插件和登录状态等数据。请使用可信的服务器。",
                    color = c.secondary, style = profileSubtitle)
                if (lastSuccess != null) Text("上次同步成功：$lastSuccess", color = c.tertiary, style = IdjType.meta)
            }
        }

        Group("常用服务快捷填充") {
            LinkRow("坚果云 WebDAV", Icons.Outlined.Cloud, sub = "https://dav.jianguoyun.com/dav/") {
                sync.serverURL = "https://dav.jianguoyun.com/dav/"
                if (sync.remoteFolder.isBlank()) sync.remoteFolder = "JieBuDiao"
                message = "已填入坚果云地址，请填写注册邮箱与应用专用密码"
                isError = false
                GlassToast.show(message!!)
            }
            RowDivider()
            LinkRow("Alist / OpenList / NAS", Icons.Outlined.Dns, sub = "支持局域网 http:// 与公网 https://") {
                if (sync.serverURL.isBlank()) sync.serverURL = "https://your-nas.example.com/dav/"
                message = "请将地址改为你的 WebDAV 根路径"
                isError = false
                GlassToast.show(message!!)
            }
        }

        Group(
            "服务器配置",
            footer = "密码经系统密钥库加密保存在本机，不会写入导出的备份文件。坚果云请前往网页版「安全选项」生成应用专用密码。",
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassTextField(
                    value = sync.serverURL,
                    onValueChange = { sync.serverURL = it },
                    placeholder = "服务器地址，如 https://dav.jianguoyun.com/dav/",
                    icon = Icons.Outlined.Link,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                GlassTextField(
                    value = sync.username,
                    onValueChange = { sync.username = it },
                    placeholder = "账号 / 邮箱",
                    icon = Icons.Outlined.Person,
                )
                GlassTextField(
                    value = sync.password,
                    onValueChange = { sync.password = it },
                    placeholder = "应用密码",
                    icon = Icons.Outlined.Key,
                    secure = true,
                )
                GlassTextField(
                    value = sync.remoteFolder,
                    onValueChange = { sync.remoteFolder = it },
                    placeholder = "远程目录（默认 JieBuDiao）",
                    icon = Icons.Outlined.Folder,
                )
            }
            RowDivider()
            SwitchRow(
                title = "自动多端同步",
                icon = Icons.Outlined.Sync,
                sub = "启动与切到后台时自动双向合并进度和插件",
                on = sync.autoSync,
            ) { on ->
                runCatching { sync.saveConfig(automatic = on) }.onFailure {
                    message = it.message ?: "无法保存自动同步设置"
                    isError = true
                    GlassToast.show(message!!)
                }
            }
        }

        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton(
                text = sync.busy ?: "立即双向同步",
                modifier = Modifier.fillMaxWidth(),
                tone = ButtonTone.Primary,
                size = ButtonSize.Large,
                icon = Icons.Outlined.Sync,
                enabled = sync.busy == null,
                loading = sync.busy != null,
            ) { runAction { sync.syncNow() } }

            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val split = maxWidth < 320.dp * LocalDensity.current.fontScale
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val available = sync.busy == null
                    GlassButton("测试并保存", if (split) Modifier.fillMaxWidth() else Modifier.weight(1f), ButtonTone.Glass, enabled = available) {
                        runAction { sync.testConnection() }
                    }
                    GlassButton("仅上传", Modifier.weight(1f), ButtonTone.Glass, enabled = available) { runAction { sync.pushOnly() } }
                    GlassButton("仅拉取", Modifier.weight(1f), ButtonTone.Glass, enabled = available) { runAction { sync.pullOnly() } }
                }
            }
            if (message != sync.lastStatus && sync.busy == null) Note(message, error = isError)
        }

        if (sync.isConfigured) {
            Group("管理") {
                LinkRow("清除 WebDAV 配置", Icons.Outlined.Delete, tint = c.danger) {
                    confirmClear = true
                }
            }
        }
    }

    if (confirmClear) {
        GlassConfirm(
            onDismissRequest = { confirmClear = false },
            title = "清除 WebDAV 配置？",
            message = "仅清除本机保存的服务器信息与密码，不会删除云端已同步文件。",
            confirmText = "清除配置",
            destructive = true,
            onConfirm = {
                sync.clearConfig()
                confirmClear = false
                message = "已清除 WebDAV 配置"
                isError = false
                GlassToast.show(message!!)
            },
        )
    }
}


/** Result state for [WebDAVSyncScreen]; sync actions run in viewModelScope (app-level WebDAVSync only). */
internal class WebDAVSyncViewModel : androidx.lifecycle.ViewModel() {
    var message by androidx.compose.runtime.mutableStateOf<String?>(null)
    var isError by androidx.compose.runtime.mutableStateOf(false)
    val scope: kotlinx.coroutines.CoroutineScope get() = viewModelScope
}
