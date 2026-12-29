package com.iduanju.jiebudiao.ui.profile

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.R
import com.iduanju.jiebudiao.data.WebDAVSync
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SyncPanel { Server, Direction, Push, Pull }

@Composable
fun WebDAVSyncScreen(onBack: () -> Unit) {
    val sync = IdjApp.instance.webdav
    val vm: ProfileViewModel = viewModel()
    val available = vm.operation == null && sync.busy == null
    val writing = vm.operation != null && sync.busy == null
    val back = { if (writing) GlassToast.show("正在处理备份，请稍候") else onBack() }
    BackHandler(enabled = writing, onBack = back)
    var panel by rememberSaveable { mutableStateOf<SyncPanel?>(null) }
    val close = { panel = null }
    ProfileSettingsPage("备份与同步", back) {
        Spacer(Modifier.height(8.dp))
        SyncCover(sync, available, { panel = SyncPanel.Server }, { panel = SyncPanel.Direction }) {
            vm.perform("同步") { sync.syncNow() }
        }
        if (sync.isConfigured) {
            sync.lastStatus?.takeIf { sync.busy == null && it.startsWith("同步失败") }?.let {
                Spacer(Modifier.height(12.dp))
                Note(it, error = true)
            }
            ProfileCard(Modifier.padding(top = 18.dp)) {
                val host = Uri.parse(sync.serverURL).authority.orEmpty()
                LinkRow("同步服务器", ProfileIcons.server, sub = "$host / ${sync.remoteFolder}", enabled = available) {
                    panel = SyncPanel.Server
                }
                RowDivider()
                SwitchRow("自动同步", ProfileIcons.sync, "启动和切到后台时双向合并", sync.autoSync, available) { automatic ->
                    runCatching { sync.saveConfig(automatic = automatic) }
                        .onFailure { GlassToast.show(it.message ?: "无法保存自动同步设置") }
                }
            }
        }
        LocalBackup(vm, available)
    }
    when (panel) {
        SyncPanel.Server -> ServerSheet(sync, close)
        SyncPanel.Direction -> GlassBottomSheet(close, title = "单向传输", doneText = "关闭", scroll = true) {
            ProfileCard {
                LinkRow("仅上传", ProfileIcons.backup, sub = "本机 → 云端", enabled = available) { panel = SyncPanel.Push }
                RowDivider()
                LinkRow("仅拉取", ProfileIcons.download, sub = "云端 → 本机", enabled = available) { panel = SyncPanel.Pull }
            }
        }
        SyncPanel.Push, SyncPanel.Pull -> {
            val push = panel == SyncPanel.Push
            val action = if (push) "仅上传" else "仅拉取"
            GlassConfirm(close, if (push) "仅上传到云端？" else "仅从云端拉取？", action, {
                close()
                vm.perform(action) { if (push) sync.pushOnly() else sync.pullOnly() }
            }, message = if (push) "用本机数据更新云端，不拉取其他设备的更改。"
                else "将云端内容合并到本机，可能覆盖本机设置和插件数据。不会上传本机更改。", confirmEnabled = available)
        }
        null -> Unit
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SyncCover(sync: WebDAVSync, available: Boolean, configure: () -> Unit, direction: () -> Unit, runSync: () -> Unit) {
    val colors = IdjThemeColors
    val palette = if (colors.dark) listOf(Color(0xFF273F51), Color(0xFF355B73))
        else listOf(Color(0xFFE7F2F8), Color(0xFFCDE4F1), Color(0xFF97BDD3))
    val last = remember(sync.lastSyncAt) {
        sync.lastSyncAt.takeIf { it > 0L }?.let { SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(it)) }
    }
    val failed = sync.lastStatus?.startsWith("同步失败") == true && sync.busy == null
    Column(Modifier.fillMaxWidth().profileLayer(hero = true).background(Brush.linearGradient(palette)).padding(16.dp)) {
        Box(Modifier.fillMaxWidth().heightIn(min = 88.dp), contentAlignment = Alignment.CenterStart) {
            Image(painterResource(R.drawable.profile_sync), null,
                Modifier.align(Alignment.CenterEnd).offset(x = 16.dp).fillMaxWidth(.58f).heightIn(max = 138.dp))
            Column(Modifier.fillMaxWidth(.56f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (failed) "同步失败" else "WebDAV", style = profileHeroTitle, color = colors.text)
                Text(when {
                    !sync.isConfigured -> "跨设备同步进度、收藏、插件和登录信息"
                    last != null -> "上次同步成功\n$last"
                    else -> "已配置，尚未同步"
                }, style = profileSubtitle, color = if (colors.dark) colors.accent else Color(0xFF245473))
            }
        }
        Spacer(Modifier.height(12.dp))
        if (!sync.isConfigured) {
            GlassButton("配置 WebDAV", Modifier.fillMaxWidth(), enabled = available, icon = ProfileIcons.add, shape = CircleShape, onClick = configure)
        } else {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val scale = LocalDensity.current.fontScale
                val split = maxWidth < 260.dp * scale
                val showIcon = split || maxWidth >= 278.dp * scale
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton(sync.busy ?: if (failed) "重试同步" else "立即同步", if (split) Modifier.fillMaxWidth() else Modifier.weight(1f),
                        enabled = available, loading = sync.busy != null, icon = if (showIcon) ProfileIcons.sync else null,
                        shape = CircleShape, onClick = runSync)
                    GlassButton("单向传输", Modifier.weight(1f), ButtonTone.Glass, enabled = available, shape = CircleShape, onClick = direction)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ServerSheet(sync: WebDAVSync, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(sync.serverURL) }
    var user by remember { mutableStateOf(sync.username) }
    var secret by remember { mutableStateOf(sync.password) }
    var folder by remember { mutableStateOf(sync.remoteFolder) }
    var error by remember { mutableStateOf<String?>(null) }
    var clear by remember { mutableStateOf(false) }
    val available = sync.busy == null
    fun changeUrl(value: String) {
        if (url.trim() != value.trim()) secret = ""
        url = value
        error = null
    }
    GlassBottomSheet(close, title = "同步服务器", doneText = "关闭", scroll = true) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton("坚果云", tone = ButtonTone.Tinted, enabled = available) { changeUrl("https://dav.jianguoyun.com/dav/") }
                GlassButton("Alist / OpenList / NAS", tone = ButtonTone.Tinted, enabled = available) { changeUrl("https://your-nas.example.com/dav/") }
            }
            GlassTextField(url, ::changeUrl, label = "WebDAV 地址", placeholder = "https://", icon = ProfileIcons.link,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), enabled = available)
            GlassTextField(user, { if (it != user) secret = ""; user = it; error = null }, label = "账号 / 邮箱", icon = Icons.Outlined.Person, enabled = available)
            GlassTextField(secret, { secret = it; error = null }, label = "应用专用密码", icon = ProfileIcons.key, secure = true, enabled = available)
            GlassTextField(folder, { folder = it; error = null }, label = "远程目录", placeholder = "JieBuDiao", icon = Icons.Outlined.Folder, enabled = available)
            ProfileNote("同步内容可能包含登录信息，请使用可信的服务器。坚果云请使用应用专用密码。")
            Note(error, error = true)
            GlassButton("测试并保存", Modifier.fillMaxWidth(), enabled = available, loading = !available, shape = CircleShape) {
                error = null
                scope.launch {
                    try {
                        val message = sync.testConnection(url, user, secret, folder)
                        close()
                        GlassToast.show(message)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        error = failure.message ?: "连接失败，请检查服务器地址和账号"
                    }
                }
            }
            if (sync.isConfigured) GlassButton("清除本机配置", Modifier.fillMaxWidth(), ButtonTone.DangerPlain, enabled = available) { clear = true }
        }
    }
    if (clear) GlassConfirm({ clear = false }, "清除同步配置？", "清除配置", {
        sync.clearConfig()
        close()
        GlassToast.show("已清除本机配置")
    }, message = "仅移除本机的服务器信息和密码，并关闭自动同步。云端文件不会删除。", destructive = true, confirmEnabled = available)
}
