package com.iduanju.jiebudiao.ui.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.data.AppBackup
import com.iduanju.jiebudiao.music.AppAudioArbiter
import com.iduanju.jiebudiao.music.DirectMusicCoil
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.player.EpisodeCache
import com.iduanju.jiebudiao.ui.player.PlayerSession
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(coil.annotation.ExperimentalCoilApi::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen() {
    val colors = IdjThemeColors
    val ia = IdjApp.instance
    val go = LocalNavigate.current
    var panel by rememberSaveable { mutableStateOf<ProfileTool?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val vm: ProfileViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "profile")
    val scope = vm.scope
    val appCtx = ctx.applicationContext
    var editUpdateMirror by remember { mutableStateOf(false) }
    var showStartupLog by remember { mutableStateOf(false) }
    var showCrashLog by remember { mutableStateOf(false) }
    var showReleaseList by remember { mutableStateOf(false) }
    var backupBusy by vm::backupBusy
    val notify: (String) -> Unit = { GlassToast.show(it, long = true) }

    val exportBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null || backupBusy) return@rememberLauncherForActivityResult
        backupBusy = true
        scope.launch { try {
            runCatching {
                val bytes = AppBackup.createBackupData(appCtx)
                withContext(Dispatchers.IO) {
                    appCtx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("无法写入目标文件")
                }
                val kb = maxOf(1, bytes.size / 1024)
                "已导出本地备份（$kb KB）"
            }.onSuccess(notify).onFailure { notify("备份导出失败：${it.message ?: "未知错误"}") }
            } finally { backupBusy = false }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || backupBusy) return@rememberLauncherForActivityResult
        backupBusy = true
        scope.launch { try {
            runCatching {
                val bytes = withContext(Dispatchers.IO) {
                    appCtx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("无法读取备份文件")
                }
                AppBackup.restore(appCtx, bytes).toastText
            }.onSuccess(notify).onFailure { notify("恢复失败：${it.message ?: "文件无效"}") }
            } finally { backupBusy = false }
        }
    }

    ProfileDashboard { tool ->
        if (tool.route != null) go(tool.route) else panel = tool
    }
    val active = panel
    if (active != null) GlassBottomSheet({ panel = null }, title = active.title, doneText = "关闭", scroll = true) {
        when (active) {
            ProfileTool.Backup -> {
                LinkRow(
                    "WebDAV 多端同步",
                    ProfileIcons.cloud,
                    trailing = ia.webdav.statusBadge ?: "未配置",
                    sub = "iOS / Android 双向合并进度、收藏与已装插件",
                ) { panel = null; go("webdav") }
                RowDivider()
                LinkRow(
                    "导出本地备份（.idjbackup）",
                    ProfileIcons.backup,
                    sub = "包含插件、采集站、TVBox、进度与收藏等。文件可能含登录信息，请妥善保管。",
                    enabled = !backupBusy,
                ) {
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                    exportBackupLauncher.launch("戒不掉备份-$stamp.${AppBackup.FILE_EXTENSION}")
                }
                RowDivider()
                LinkRow(
                    "从备份文件恢复",
                    ProfileIcons.restore,
                    sub = "保留较新的观看进度，可能覆盖本机设置和插件数据。仅恢复可信备份。",
                    enabled = !backupBusy,
                ) { importBackupLauncher.launch(arrayOf("*/*")) }
                if (backupBusy) {
                    GlassLoadingBar()
                    Note("正在处理备份…")
                }
            }
            ProfileTool.Storage -> {
                LinkRow("起播性能日志", ProfileIcons.history, sub = "最近 100 条起播分段计时") { showStartupLog = true }
                RowDivider()
                LinkRow("崩溃日志", Icons.Outlined.BugReport, sub = "未捕获异常与堆栈记录") { showCrashLog = true }
                RowDivider()
                ActRow("重载插件运行时", ProfileIcons.reset, vm, notify) {
                    withContext(Dispatchers.IO) { ia.plugins.reloadFromDisk() }
                    "已重载所有插件运行时"
                }
                RowDivider()
                ActRow("清空封面缓存", ProfileIcons.photos, vm, notify) {
                    val loaders = listOfNotNull(coil.Coil.imageLoader(appCtx), DirectMusicCoil.cached)
                    loaders.forEach { it.memoryCache?.clear() }
                    withContext(Dispatchers.IO) {
                        loaders.mapNotNull { it.diskCache }.distinct().forEach { it.clear() }
                    }
                    "封面缓存已清空"
                }
                RowDivider()
                ActRow("清空播放缓存", ProfileIcons.trash, vm, notify) {
                    if (PlayerSession.hasActiveSession || AppAudioArbiter.activeOwner == AppAudioArbiter.Owner.VIDEO) return@ActRow "请先退出视频播放再清理"
                    val cleared = withContext(Dispatchers.IO) { EpisodeCache.clear() }
                    if (cleared) "播放缓存已清空" else "部分播放缓存未能清除"
                }
                var residue by remember { mutableLongStateOf(0L) }
                LaunchedEffect(Unit) { residue = ia.tvbox.jarSandboxBytes() }
                if (residue > 0L) {
                    RowDivider()
                    val size = String.format(Locale.US, "%.1f MB", residue / 1048576.0)
                    ActRow("清理 TVBox 历史残留（$size）", ProfileIcons.reset, vm, notify) {
                        val result = ia.tvbox.purgeJarSandboxAndResidue()
                        residue = ia.tvbox.jarSandboxBytes()
                        val freed = String.format(Locale.US, "%.1f MB", result.freedBytes / 1048576.0)
                        "已清理 ${result.deletedFiles} 个残留文件，释放 $freed"
                    }
                }
            }
            ProfileTool.About -> {
                LinkRow("开源许可", ProfileIcons.license) { panel = null; go("licenses") }
                RowDivider()
                val up = ia.updater
                LinkRow("检查更新", ProfileIcons.update, enabled = !up.checking,
                    trailing = if (up.checking) "检查中…" else up.currentVersion.joinToString(".")) {
                    scope.launch { up.manualCheck()?.let(notify) }
                }
                RowDivider()
                LinkRow(
                    "版本列表与回退",
                    ProfileIcons.update,
                ) { showReleaseList = true }
                RowDivider()
                SwitchRow(
                    "自动检测更新",
                    ProfileIcons.update,
                    "启动时检查新版本",
                    up.autoCheckEnabled,
                ) { enabled ->
                    up.updateAutoCheckEnabled(enabled)
                }
                RowDivider()
                LinkRow(
                    "更新加速镜像",
                    ProfileIcons.update,
                    trailing = up.mirrorLabel,
                ) { editUpdateMirror = true }
            }
            else -> Unit
        }
    }

    if (showStartupLog) StartupLogDialog({ showStartupLog = false }, notify)

    if (showCrashLog) CrashLogDialog({ showCrashLog = false }, notify)
    if (showReleaseList) {
        com.iduanju.jiebudiao.update.ReleaseListDialog(ia.updater) { showReleaseList = false }
    }

    if (editUpdateMirror) {
        var mirrorDraft by remember(ia.updater.mirrorPrefix) { mutableStateOf(ia.updater.mirrorPrefix) }
        var mirrorErr by remember { mutableStateOf<String?>(null) }
        GlassAlert(
            onDismissRequest = { editUpdateMirror = false },
            title = "更新加速镜像",
            message = "留空则直连 GitHub；通过镜像下载安装包时会强制校验官方 SHA-256 与系统签名。",
            actions = listOf(
                DialogAction("保存", ButtonTone.Primary) {
                    val err = ia.updater.setMirrorPrefix(mirrorDraft)
                    if (err != null) {
                        mirrorErr = err
                    } else {
                        editUpdateMirror = false
                        notify(if (ia.updater.mirrorPrefix.isEmpty()) "已恢复直连 GitHub 更新" else "已保存更新加速镜像：${ia.updater.mirrorLabel}")
                    }
                },
                DialogAction("取消") { editUpdateMirror = false },
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassTextField(
                    value = mirrorDraft,
                    onValueChange = { mirrorDraft = it; mirrorErr = null },
                    placeholder = "https://gh-proxy.com/（留空直连）",
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton("直连", tone = ButtonTone.Glass, size = ButtonSize.Small) { mirrorDraft = ""; mirrorErr = null }
                    GlassButton("gh-proxy.com", tone = ButtonTone.Glass, size = ButtonSize.Small) { mirrorDraft = "https://gh-proxy.com/"; mirrorErr = null }
                    GlassButton("ghfast.top", tone = ButtonTone.Glass, size = ButtonSize.Small) { mirrorDraft = "https://ghfast.top/"; mirrorErr = null }
                }
                mirrorErr?.let { Text(it, color = colors.danger, fontSize = 12.sp) }
            }
        }
    }
}

@Composable
private fun ActRow(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, vm: ProfileViewModel,
    onDone: (String) -> Unit, work: suspend () -> String) =
    LinkRow(title, icon, enabled = !vm.maintenanceBusy) { vm.maintain(work, onDone) }
