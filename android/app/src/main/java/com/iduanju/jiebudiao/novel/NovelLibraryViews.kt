package com.iduanju.jiebudiao.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.data.SearchHistoryStore
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.novel.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.ProvideColors
import com.iduanju.jiebudiao.ui.theme.homeSkin
import kotlinx.coroutines.flow.first


/**
 * Keep rendering out of the state/effect setup method. Inlining the whole library into NovelScreen
 * produces a very large DEX method whose register moves fail ART verification on Android 15.
 * These deliberately non-inline composition boundaries also keep the library layout in its own method.
 */
@Composable
internal fun NovelScreenBody(content: @Composable () -> Unit) = ProvideColors(homeSkin.novel, content)

@Composable
internal fun NovelLibraryLayout(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = modifier, content = content)
}

internal val Blanks=Regex("\\s+")

@Composable
internal fun NovelImportPage(
    text: MutableState<String>,
    busy: Boolean,
    result: String?,
    error: String?,
    startWithSources: Boolean,
    onFile: (Boolean) -> Unit,
    onReset: () -> Unit,
    onViewSources: () -> Unit,
    onDismiss: () -> Unit,
    onImport: () -> Unit,
) {
    val c = IdjThemeColors
    val context = LocalContext.current
    fun paste() {
        val clip = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        text.value = clip.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
    }
    var sourceTab by remember { mutableStateOf(startWithSources) }
    NovelWindow(onDismiss) {
        val keyboard = LocalSoftwareKeyboardController.current
        val focus = LocalFocusManager.current
        NovelHeader("导入", onDismiss)
        Column(Modifier.weight(1f).fillMaxWidth().testTag("novel.import.sheet").verticalScroll(rememberScrollState()).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().novelPaper(32.dp).padding(4.dp)) {
                listOf(false, true).forEach { tab ->
                    GlassTextButton(if (tab) "书源" else "本地书籍", Modifier.weight(1f)
                        .then(if (tab == sourceTab) Modifier.background(c.bg, CircleShape) else Modifier),
                        color = if (tab == sourceTab) c.text else c.secondary, enabled = !busy,
                        fontWeight = if (tab == sourceTab) FontWeight.Bold else FontWeight.Medium) {
                        sourceTab = tab; onReset(); focus.clearFocus()
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            if (sourceTab) {
                ImportRow(Icons.Rounded.FolderOpen, "从文件选择", "JSON、JS 或 RSS") { if (!busy) onFile(true) }
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("网址或 JSON", Modifier.weight(1f), color = c.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    GlassTextButton("粘贴", color = c.secondary, enabled = !busy) { onReset(); paste() }
                }
                GlassTextField(text.value, { text.value = it; onReset() }, placeholder = "粘贴书源网址或 JSON", enabled = !busy,
                    singleLine = false, minLines = 5, maxLines = 10)
            } else {
                Icon(BooksIcon, null, Modifier.padding(top = 52.dp, bottom = 20.dp).size(74.dp), tint = c.secondary)
                Text("本地书籍", color = c.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text("TXT · UTF-8 / GB18030 / UTF-16", Modifier.padding(top = 8.dp), color = c.secondary, fontSize = 13.sp)
            }
            if (result != null) ImportBanner(result, true)
            if (error != null) ImportBanner(error, false)
        }
        val label = when { result != null -> "查看书源"; sourceTab -> "导入书源"; else -> "选择文件并阅读" }
        GlassButton(label, Modifier.padding(16.dp).fillMaxWidth(), shape = CircleShape, loading = busy,
            enabled = result != null || !sourceTab || text.value.isNotBlank()) {
            focus.clearFocus(); keyboard?.hide()
            when { result != null -> onViewSources(); sourceTab -> onImport(); else -> onFile(false) }
        }
    }
}

@Composable
internal fun ImportRow(icon: ImageVector, title: String, note: String? = null, onClick: () -> Unit) {
    val c = IdjThemeColors
    Row(
        Modifier.fillMaxWidth().pressClick(0.98f, onClick = onClick).heightIn(min = 62.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, Modifier.size(21.dp), tint = c.secondary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (note != null) Text(note, color = c.secondary, fontSize = 12.sp)
        }
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = c.tertiary)
    }
}

@Composable
internal fun ImportBanner(text: String, ok: Boolean) {
    val c = IdjThemeColors
    val ink = if (ok) c.ok else c.accentWarm
    Row(
        Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (ok) c.okSoft else c.warmSoft).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, null, Modifier.size(18.dp), tint = ink)
        Text(text, color = ink, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
    }
}

