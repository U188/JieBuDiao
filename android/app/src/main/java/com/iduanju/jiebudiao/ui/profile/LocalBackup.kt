package com.iduanju.jiebudiao.ui.profile

import android.content.ActivityNotFoundException
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.data.AppBackup
import com.iduanju.jiebudiao.ui.components.GlassConfirm
import com.iduanju.jiebudiao.ui.components.GlassLoadingBar
import com.iduanju.jiebudiao.ui.components.GlassToast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun LocalBackup(vm: ProfileViewModel, enabled: Boolean) {
    val context = LocalContext.current.applicationContext
    var exportName by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by rememberSaveable { mutableStateOf<Uri?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.perform("导出备份") {
            val bytes = AppBackup.createBackupData(context)
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("无法写入目标文件")
            }
            "已导出本地备份（${maxOf(1, bytes.size / 1024)} KB）"
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { selected = it }
    fun pick(action: () -> Unit) {
        try { action() } catch (_: ActivityNotFoundException) { GlassToast.show("未找到系统文件选择器") }
    }

    ProfileSection("本地备份")
    ProfileCard {
        LinkRow("导出备份", ProfileIcons.download, sub = "插件、片源、进度与收藏等", enabled = enabled) {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
            exportName = "戒不掉备份-$stamp.${AppBackup.FILE_EXTENSION}"
        }
        RowDivider()
        LinkRow("从文件恢复", ProfileIcons.restore, sub = "选择 .${AppBackup.FILE_EXTENSION} 文件", enabled = enabled) {
            pick { open.launch(arrayOf("*/*")) }
        }
    }
    if (vm.operation != null && com.iduanju.jiebudiao.IdjApp.instance.webdav.busy == null) {
        Spacer(Modifier.height(12.dp))
        GlassLoadingBar()
        ProfileNote("正在${vm.operation}…")
    }
    exportName?.let { name ->
        GlassConfirm({ exportName = null }, "导出本地备份", "导出", {
            exportName = null
            pick { create.launch(name) }
        }, message = "$name\n备份可能包含登录信息，请妥善保管。WebDAV 密码不随文件导出。", confirmEnabled = enabled)
    }
    selected?.let { uri ->
        val name by produceState<String?>(null, uri) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }
                }.getOrNull() ?: uri.lastPathSegment ?: "所选文件"
            }
        }
        GlassConfirm({ selected = null }, "恢复这份备份？", "确认恢复", {
            selected = null
            vm.perform("恢复备份", restoring = true) { AppBackup.restoreFile(context, uri).toastText }
        }, message = "${name ?: "正在读取文件名…"}\n仅恢复可信文件。保留较新的观看进度，但本机设置、插件数据和听书记录可能被覆盖。",
            destructive = true, confirmEnabled = enabled && name != null)
    }
    vm.restoreError?.let { error ->
        GlassConfirm({ vm.restoreError = null }, "恢复失败", "重新选择", {
            vm.restoreError = null
            pick { open.launch(arrayOf("*/*")) }
        }, message = error, confirmEnabled = enabled)
    }
}
