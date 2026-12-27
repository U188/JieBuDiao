package com.iduanju.jiebudiao.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.theme.IdjTheme
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

private data class Sample(val title: String, val meta: String, val score: Double?)

private val samples = listOf(
    Sample("她在豪门当保姆", "都市 · 逆袭 · 72集", 9.2), Sample("权倾后宫", "古装 · 宫斗 · 80集", 9.4),
    Sample("星光不及你", "现代 · 甜宠 · 60集", 8.9), Sample("无声的证词", "悬疑 · 刑侦 · 36集", 9.1),
)

@Preview(name = "宣纸 390", widthDp = 390, heightDp = 844)
@Preview(name = "宣纸 600", widthDp = 600, heightDp = 960)
@Preview(name = "长来源 1.3", widthDp = 360, heightDp = 800, fontScale = 1.3f)
@Preview(name = "大字 1.6", widthDp = 430, heightDp = 932, fontScale = 1.6f)
@Preview(name = "窄屏 2.0", widthDp = 320, heightDp = 640, fontScale = 2f)
@Composable
private fun PaperPreview() = MagazineSample(false)

@Preview(name = "夜墨 390", widthDp = 390, heightDp = 844)
@Preview(name = "夜墨 840", widthDp = 840, heightDp = 1180)
@Preview(name = "夜墨 1280", widthDp = 1280, heightDp = 800)
@Composable
private fun InkPreview() = MagazineSample(true)

@Composable
private fun MagazineSample(dark: Boolean) = IdjTheme(dark) {
    val colors = IdjThemeColors
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.bg)) {
        val metrics = LayoutMetrics(maxWidth.value.toInt(), maxHeight.value.toInt(), minOf(maxWidth, maxHeight).value.toInt())
        val sources = listOf("频道", "超长中文来源名称与多语言频道 Ág")
        val categories = listOf("精选", "都市", "古装", "穿越", "重生", "悬疑", "甜宠", "虐恋")
        var source by remember { mutableStateOf(if (metrics.widthDp < 390) sources.last() else sources.first()) }
        var category by remember { mutableStateOf(categories.first()) }
        CompositionLocalProvider(LocalLayoutMetrics provides metrics, LocalReduceMotion provides true) {
            Column(Modifier.padding(start = metrics.railStartInset).editorialContent().verticalScroll(rememberScrollState())) {
                EditorialMasthead("红果短剧", actions = listOf(
                    EditorialAction(Icons.Outlined.Search, "搜索") {}, EditorialAction(Icons.Outlined.Tune, "筛选") {},
                )) {
                    SourcePicker(sources, source, { it }, { source = it })
                }
                CategoryStrip(categories, category, { it }, { category = it })
                Column(Modifier.padding(top = 12.dp).fillMaxWidth().editorialHero()
                    .aspectRatio(4f / 3f).padding(12.dp),
                    verticalArrangement = Arrangement.Bottom) {
                    Text("本周主推", style = IdjType.meta, color = colors.secondary)
                    Text("卿卿误我", style = IdjType.heroTitle, color = colors.text)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("古装 · 虐恋 · 48集全", Modifier.weight(1f), style = IdjType.meta, color = colors.secondary)
                        Text("9.6", style = IdjType.heroScore, color = colors.accent)
                    }
                }
                EditorialSectionHeader("今日上新", onMore = {})
                EditorialCoverGrid(samples, fixedColumns = 2) { item ->
                    EditorialCoverCell(item.title, null, meta = item.meta, score = item.score) {}
                }
            }
        }
    }
}

@Preview(name = "控件与失败状态", widthDp = 390, heightDp = 844)
@Preview(name = "控件与失败状态 · 大字", widthDp = 320, heightDp = 960, fontScale = 2f)
@Composable
private fun ControlsPreview() = IdjTheme(false) {
    val colors = IdjThemeColors
    var query by remember { mutableStateOf("鬓、赢、影、鹤、粤、Á、g、9.6") }
    Column(Modifier.fillMaxSize().background(colors.bg).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SecondaryBar("中文超长标题与搜索结果页面", {})
        GlassSearchField(query, { query = it })
        Text("102 : 108", color = colors.text, style = IdjType.matchScore)
        EditorialCoverCell("没有封面与评分的长中文作品名称", null, meta = "无图占位") {}
        GlassButton("确认") {}
        GlassButton("加载中", loading = true) {}
        GlassButton("次要操作", tone = ButtonTone.Tinted) {}
        EmptyState("暂无内容", note = "换个分类看看")
        ErrorState("网络连接失败", note = "请检查网络后重试")
    }
}
