package com.iduanju.jiebudiao.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin
import kotlin.math.roundToInt

private fun limitName(megabytes: Int) = if (megabytes % 1024 == 0) "${megabytes / 1024} GB" else "$megabytes MB"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun M5Cache(list: LazyListState, padding: PaddingValues) {
    val store = IdjApp.instance.musicStore
    val vm: MusicSettingsViewModel = viewModel(key = "m5-cache")
    val colors = IdjThemeColors
    val toned = homeSkin.musicToned
    val limit = store.settings.maxCacheMB.coerceAtLeast(128)
    val fraction = store.cacheBytes.toFloat() / (limit * 1024L * 1024L)
    var limits by rememberSaveable { mutableStateOf(false) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(store) { store.refreshCacheStats() }
    M5List(list, padding) {
        item("meter") {
            M5Card(featured = true) {
                M5Heading("音频缓存") { M5Note("${store.cachedCount} 个文件") }
                val usage = when {
                    !toned -> colors.text
                    fraction > 1f -> colors.danger
                    else -> colors.accent
                }
                Text(store.formattedCacheSize, style = IdjType.heroTitle.copy(fontSize = 34.sp, lineHeight = 42.sp), color = usage)
                Canvas(Modifier.fillMaxWidth().height(38.dp)) {
                    val step = size.width / 40
                    val block = Size(step * .68f, size.height)
                    val track = if (toned) colors.accent.copy(alpha = .16f) else colors.selectionFill
                    repeat(40) { index ->
                        val start = Offset(index * step, 0f)
                        drawRect(track, start, block)
                        val fill = (fraction * 40 - index).coerceIn(0f, 1f)
                        drawRect(if (toned) usage else colors.accent, start, Size(block.width * fill, size.height))
                    }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    M5Note(if (fraction > 1f) "已超出设定上限" else "已用 ${(fraction * 100).roundToInt()}%", error = fraction > 1f)
                    M5Note("上限 ${limitName(limit)}")
                }
            }
        }
        item("preferences") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                M5Heading("缓存上限", item = true) { M5Action(limitName(limit)) { limits = true } }
                Hairline()
                M5Toggle("仅在 Wi-Fi 下缓存", store.settings.wifiOnlyCache, "不限制在线播放。") { wifi ->
                    store.updateSettings { it.copy(wifiOnlyCache = wifi) }
                }
            }
        }
        item("clear") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                M5Heading("清理范围", item = true)
                M5Note("只清理临时音频，不删除本地原曲、歌单、收藏或 NAS 文件。")
                val remaining = vm.clearResult
                if (remaining != null) M5Note(when {
                    remaining < 0 -> "无法读取缓存目录"
                    remaining > 0 -> "仍有 $remaining 个文件未清理"
                    store.cachedCount == 0 -> "已清空音频缓存"
                    else -> "清理完成"
                }, error = remaining != 0)
                val retry = remaining != null && remaining != 0
                val canClear = retry || store.cachedCount > 0 || store.cacheWriting
                val label = when {
                    vm.clearing -> "正在清理"
                    retry -> "重新清理"
                    !canClear -> "暂无缓存可清理"
                    else -> "清空音频缓存"
                }
                GlassButton(label, Modifier.fillMaxWidth(), ButtonTone.DangerPlain,
                    enabled = canClear, loading = vm.clearing) { confirm = true }
            }
        }
    }
    if (limits) GlassBottomSheet({ limits = false }, title = "缓存上限", scroll = true) {
        M5Note("上限不是设备剩余空间。下次写入缓存时生效，优先清理旧文件。")
        listOf(256, 512, 1024, 2048, 4096).forEach { value ->
            M5Choice(limitName(value), null, value == limit) {
                store.updateSettings { it.copy(maxCacheMB = value) }
                limits = false
            }
        }
    }
    if (confirm) M5Confirm("清空音频缓存？", "${store.cachedCount} 个文件，共 ${store.formattedCacheSize}。将停止本次缓存写入，保留原曲、歌单和收藏。清理后播放可能需要联网。",
        "确认清空", { confirm = false }, vm::clearAudioCache)
}
