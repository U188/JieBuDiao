package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.player.StartupLog
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class DiagnosticLog(val title: String) { Start("起播性能日志"), Crash("崩溃日志") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiagnosticSheet(log: DiagnosticLog, close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val clipboard = LocalClipboardManager.current
    val colors = IdjThemeColors
    val startup = log == DiagnosticLog.Start
    var confirm by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var clearing by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<String>?>(null) }
    var text by remember { mutableStateOf("") }
    LaunchedEffect(refresh) {
        if (clearing) {
            if (startup) StartupLog.clearBuffer()
            else if (!withContext(Dispatchers.IO) { StartupCrashLog.clearCrashLog(context) }) GlassToast.show("清空失败")
            clearing = false
        }
        if (startup) {
            val lines = StartupLog.snapshot()
            text = lines.joinToString("\n")
            entries = lines.asReversed()
        } else {
            text = withContext(Dispatchers.IO) { StartupCrashLog.readCrashLog(context) }
            val marker = StartupCrashLog.ENTRY_MARKER
            entries = text.split(marker).mapIndexedNotNull { index, block ->
                if (block.isBlank()) null else if (index == 0) block.trim() else "$marker$block".trim()
            }.asReversed()
        }
    }
    GlassBottomSheet(close, title = log.title, doneText = "关闭") {
        FlowRow {
            TextAction("刷新", enabled = !clearing) { refresh++ }
            if (!entries.isNullOrEmpty()) {
                TextAction("复制") {
                    clipboard.setText(AnnotatedString(text))
                    GlassToast.show("已复制")
                }
                GlassTextButton("清空", color = colors.danger, enabled = !clearing) { confirm = true }
            }
        }
        val rows = entries
        when {
            rows == null -> GlassLoadingBar()
            rows.isEmpty() -> ProfileNote(if (startup) "暂无起播记录，播放视频后可查看分段计时。" else "暂无崩溃记录")
            else -> LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).clipProfilePanel(), contentPadding = PaddingValues(horizontal = 14.dp)) {
                items(rows) { entry ->
                    SelectionContainer {
                        Text(entry, Modifier.fillMaxWidth().padding(vertical = 14.dp), color = colors.text, style = IdjType.meta, fontFamily = FontFamily.Monospace)
                    }
                    Hairline()
                }
            }
        }
    }
    if (confirm) GlassConfirm({ confirm = false }, "清空${log.title}？", "清空", {
        confirm = false
        clearing = true
        refresh++
    }, message = "本机的这些记录将无法恢复。", destructive = true)
}
