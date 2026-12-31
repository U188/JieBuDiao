@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.music.AppAudioArbiter
import com.iduanju.jiebudiao.music.DirectMusicCoil
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.player.EpisodeCache
import com.iduanju.jiebudiao.ui.player.PlayerSession
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class CachePart(val title: String, val color: Color, val effect: String) {
    Video("播放缓存", Color(0xFF657C8A), "已缓存的视频片段会被删除，再次播放时需要重新加载。"),
    Cover("封面缓存", Color(0xFF82AD9E), "将移除图片的内存和磁盘缓存。浏览时会重新加载封面。"),
    Residue("TVBox 残留", Color(0xFFD5A47B), "将删除 TVBox 历史运行文件。"),
}

private fun videoInUse() = PlayerSession.hasActiveSession || AppAudioArbiter.activeOwner == AppAudioArbiter.Owner.VIDEO

private fun cacheSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1048576 -> "${bytes / 1024} KB"
    bytes >= 1073741824 -> String.format(Locale.US, "%.2f GB", bytes / 1073741824.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
}

private fun imageLoaders() = listOfNotNull(coil.Coil.imageLoader(IdjApp.instance), DirectMusicCoil.cached)

@OptIn(coil.annotation.ExperimentalCoilApi::class)
private suspend fun cacheUsage() = withContext(Dispatchers.IO) {
    val loaders = imageLoaders()
    val cover = loaders.mapNotNull { it.diskCache }.distinct().sumOf { it.size } +
        loaders.mapNotNull { it.memoryCache }.distinct().sumOf { it.size.toLong() }
    mapOf(CachePart.Video to EpisodeCache.diskBytes(), CachePart.Cover to cover,
        CachePart.Residue to IdjApp.instance.tvbox.jarSandboxBytes()).filterValues { it > 0L }
}

@OptIn(coil.annotation.ExperimentalCoilApi::class)
private suspend fun clearCache(part: CachePart): String = when (part) {
    CachePart.Video -> when {
        videoInUse() -> "请先退出视频播放再清理"
        withContext(Dispatchers.IO) { EpisodeCache.clear() } -> "播放缓存已清空"
        else -> "部分播放缓存未能清除，请稍后重试"
    }
    CachePart.Cover -> {
        val loaders = imageLoaders()
        loaders.mapNotNull { it.memoryCache }.distinct().forEach { it.clear() }
        withContext(Dispatchers.IO) { loaders.mapNotNull { it.diskCache }.distinct().forEach { it.clear() } }
        "封面缓存已清空"
    }
    CachePart.Residue -> {
        val result = IdjApp.instance.tvbox.purgeJarSandboxAndResidue()
        if (IdjApp.instance.tvbox.jarSandboxBytes() > 0L) "仍有部分文件未能清理，请稍后重试"
        else "已清理 ${result.deletedFiles} 个残留文件，释放 ${cacheSize(result.freedBytes)}"
    }
}

@Composable
internal fun StorageScreen(onBack: () -> Unit) {
    val vm: ProfileViewModel = viewModel()
    val playing = videoInUse()
    var usage by remember { mutableStateOf<Map<CachePart, Long>?>(null) }
    var selected by rememberSaveable { mutableStateOf<CachePart?>(null) }
    var log by rememberSaveable { mutableStateOf<DiagnosticLog?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(vm.operation, playing, failed) {
        if (vm.operation != null || failed) return@LaunchedEffect
        try {
            usage = cacheUsage()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    ProfileSettingsPage("存储与诊断", onBack) {
        val colors = IdjThemeColors
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxWidth().profileLayer(hero = true).profileCover().padding(horizontal = 16.dp, vertical = 4.dp)) {
            val parts = usage
            when {
                failed -> LinkRow("统计缓存失败，点击重试", ProfileIcons.reset) { failed = false }
                parts == null -> { ProfileNote("正在统计缓存…"); GlassLoadingBar() }
                parts.isEmpty() -> Row(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.CheckCircleOutline, null, tint = colors.secondary)
                    Text("暂无可清理的缓存", Modifier.padding(start = 8.dp), color = colors.text, style = profileRowTitle)
                }
                else -> {
                    UsageSummary(parts)
                    parts.forEach { (part, bytes) ->
                        Hairline()
                        CacheRow(part, bytes, playing && part == CachePart.Video, vm.operation) { selected = part }
                    }
                }
            }
        }
        if (playing && usage?.containsKey(CachePart.Video) == true) ProfileNote("退出视频播放后才能清理播放缓存。")
        RetainedContent()
        ProfileSection("诊断与维护")
        ProfileCard {
            LinkRow(DiagnosticLog.Start.title, Icons.Outlined.Timeline, sub = "最近 100 条起播分段计时") { log = DiagnosticLog.Start }
            RowDivider()
            LinkRow(DiagnosticLog.Crash.title, Icons.Outlined.BugReport, sub = "异常与堆栈记录") { log = DiagnosticLog.Crash }
            RowDivider()
            LinkRow(if (vm.operation == "重载插件") "重载中…" else "重载插件运行时", ProfileIcons.plugin, enabled = vm.operation == null) {
                vm.perform("重载插件") {
                    withContext(Dispatchers.IO) { IdjApp.instance.plugins.reloadFromDisk() }
                    "已重载所有插件运行时"
                }
            }
        }
    }
    selected?.let { part ->
        val amount = usage?.get(part)
        val blocked = playing && part == CachePart.Video
        GlassConfirm({ selected = null }, "清理${part.title}？", "清理", {
            selected = null
            vm.perform("清理${part.title}") { clearCache(part) }
        }, message = when {
            blocked -> "请先退出视频播放再清理。"
            amount == null -> part.effect
            else -> "${part.effect} 预计清理 ${cacheSize(amount)}。"
        }, destructive = true, confirmEnabled = !blocked && amount != null && vm.operation == null)
    }
    log?.let { DiagnosticSheet(it) { log = null } }
}

@Composable
private fun RetainedContent() {
    val app = IdjApp.instance
    var books by remember { mutableStateOf(emptyMap<String, Long>()) }
    LaunchedEffect(app) {
        app.musicStore.refreshCacheStats()
        books = withContext(Dispatchers.IO) {
            fun bytes(directory: java.io.File) = directory.walkTopDown().maxDepth(2)
                .filter { it.isFile && it.extension != "part" }.sumOf { it.length() }
            mapOf("本地书籍" to bytes(app.localBooksDir), "小说章节与书架" to bytes(app.novelCacheDir))
        }
    }
    val retained = (books + ("音乐缓存" to app.musicStore.cacheBytes)).filterValues { it > 0L }
    if (retained.isEmpty()) return
    ProfileSection("单独管理")
    ProfileCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            retained.forEach { (title, size) -> PreferenceLabel(title, cacheSize(size)) }
        }
    }
}

@Composable
private fun UsageSummary(parts: Map<CachePart, Long>) {
    val colors = IdjThemeColors
    val total = parts.values.sum()
    val size = cacheSize(total)
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("可清理缓存", color = colors.secondary, style = IdjType.workTitle)
            FlowRow(itemVerticalAlignment = Alignment.Bottom) {
                Text(size.substringBefore(' '), style = IdjType.matchScore.copy(fontSize = 34.sp, lineHeight = 42.sp),
                    fontWeight = FontWeight.Bold, color = colors.text)
                Text(size.substringAfter(' '), Modifier.padding(start = 6.dp, bottom = 5.dp), color = colors.secondary, style = IdjType.category)
            }
        }
        Box(Modifier.size(if (LocalDensity.current.fontScale > 1.15f) 74.dp else 90.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().padding(7.dp)) {
                var start = -90f
                parts.forEach { (part, bytes) ->
                    val arc = 360f * bytes / total
                    drawArc(part.color, start, arc, false, style = Stroke(12.dp.toPx()))
                    start += arc
                }
            }
            Icon(ProfileIcons.server, null, Modifier.size(25.dp), tint = colors.secondary)
        }
    }
}

@Composable
private fun CacheRow(part: CachePart, bytes: Long, blocked: Boolean, operation: String?, onClick: () -> Unit) {
    val colors = IdjThemeColors
    val action = when {
        blocked -> "使用中"
        operation == "清理${part.title}" -> "清理中"
        else -> "清理"
    }
    Row(Modifier.fillMaxWidth().rowClick(!blocked && operation == null, onClick).heightIn(min = 54.dp)
        .alpha(if (blocked) .65f else 1f).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Spacer(Modifier.size(10.dp).background(part.color, CircleShape))
        BoxWithConstraints(Modifier.weight(1f)) {
            val stacked = maxWidth < 174.dp * LocalDensity.current.fontScale
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                Text(part.title, if (stacked) Modifier.fillMaxWidth() else Modifier, color = colors.text, style = profileRowTitle)
                Text(cacheSize(bytes), color = colors.secondary, style = profileSubtitle)
            }
        }
        Text(action, Modifier.background(colors.bg, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
            color = if (blocked) colors.secondary else colors.accent, style = IdjType.action)
    }
}
