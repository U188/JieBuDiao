package com.iduanju.jiebudiao.ui.tv.mine

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.iduanju.jiebudiao.data.AppBackup
import com.iduanju.jiebudiao.ui.tv.components.LocalTvOverlayHost
import com.iduanju.jiebudiao.ui.tv.focus.LocalTvToast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class MineBackupActions(val export: () -> Unit, val restore: () -> Unit)

@Composable
internal fun rememberMineBackupActions(): MineBackupActions {
    val context = LocalContext.current
    val vm: TvMineBackupViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "tv-mine-backup")
    val appCtx = context.applicationContext
    val toast = LocalTvToast.current
    val host = LocalTvOverlayHost.current
    var busy by vm::busy
    vm.pendingToast?.let { msg -> androidx.compose.runtime.LaunchedEffect(msg) { vm.pendingToast = null; toast.show(msg) } }

    fun runBackup(failure: String, work: suspend () -> String) {
        if (busy) return
        busy = true
        vm.scope.launch {
            try {
                vm.pendingToast = work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                vm.pendingToast = "$failure：${e.message ?: "未知错误"}"
            } finally {
                busy = false
            }
        }
    }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) runBackup("备份导出失败") {
            val bytes = AppBackup.createBackupData(appCtx)
            withContext(Dispatchers.IO) {
                appCtx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("无法写入目标文件")
            }
            "已导出完整备份（${maxOf(1, bytes.size / 1024)} KB）"
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) host.confirm("从备份文件恢复？", "备份会与本机数据合并。", "合并恢复") {
            runBackup("备份恢复失败") {
                AppBackup.restoreFile(appCtx, uri).toastText
            }
        }
    }

    fun launchPicker(open: () -> Unit) {
        if (busy) { toast.show("正在处理备份，请稍候"); return }
        try {
            open()
        } catch (_: ActivityNotFoundException) {
            toast.show("此设备未安装文件选择器，请使用 WebDAV 多端同步")
        } catch (_: SecurityException) {
            toast.show("此设备不允许打开文件选择器，请使用 WebDAV 多端同步")
        }
    }
    return MineBackupActions(
        export = { launchPicker { export.launch("iDuanJu-${System.currentTimeMillis()}.idjbackup") } },
        restore = { launchPicker { restore.launch(arrayOf("*/*")) } },
    )
}


/** Backup/restore busy flag for TV 我的; work runs in viewModelScope with the application context only. */
internal class TvMineBackupViewModel : androidx.lifecycle.ViewModel() {
    var busy by mutableStateOf(false)
    var pendingToast by mutableStateOf<String?>(null)
    val scope: kotlinx.coroutines.CoroutineScope get() = viewModelScope
}
