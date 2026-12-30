package com.iduanju.jiebudiao.ui.category

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.hongguo.HGFilterOption
import com.iduanju.jiebudiao.core.hongguo.HGFilterRow
import com.iduanju.jiebudiao.core.hongguo.HGPanel
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.detail.detailMarker
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategoryHeader(
    filtering: Boolean,
    sources: List<PluginStore.Installed>,
    current: PluginStore.Installed?,
    onSource: (String) -> Unit,
    onSwitch: () -> Unit,
    onBack: () -> Unit,
    onSearch: () -> Unit,
) {
    val colors = IdjThemeColors
    val compact = filtering && LocalLayoutMetrics.current.widthDp < 360
    val sourceInk = if (filtering) colors.secondary else colors.accent
    var showSources by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 53.dp else if (filtering) 58.dp else 56.dp), verticalAlignment = Alignment.CenterVertically) {
        PlainIconButton(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回", Modifier.width(32.dp), iconSize = 19.dp, onClick = onBack)
        if (filtering) {
            Text("找片", Modifier.semantics { heading() }, color = colors.text, fontSize = if (compact) 21.sp else 23.sp, fontWeight = FontWeight.Bold)
        } else {
            val marker = detailMarker
            Text("榜单", Modifier.drawBehind {
                drawScribbleEllipse(marker.copy(alpha = .45f), 1.dp.toPx(), seed = 11)
                drawScribbleEllipse(marker, 1.6.dp.toPx(), inset = 1.dp.toPx())
            }.padding(horizontal = 9.dp, vertical = 3.dp), color = colors.text, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
        }
        Box(Modifier.heightIn(min = 44.dp).pressClick(onClick = onSwitch).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(if (filtering) "榜单" else "找片", color = colors.secondary, fontSize = if (filtering) 15.sp else 16.sp, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (sources.size > 1 && current != null) {
                Row(Modifier.heightIn(min = 44.dp).pressClick(label = "切换片源：${current.name}") { showSources = true },
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(current.name, Modifier.weight(1f, fill = false), color = sourceInk, fontSize = if (compact) 12.sp else 13.sp,
                        fontWeight = if (filtering) FontWeight.Medium else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(16.dp), tint = sourceInk)
                }
            }
        }
        PlainIconButton(Icons.Rounded.Search, "搜索", onClick = onSearch)
    }
    if (showSources) GlassBottomSheet({ showSources = false }, title = "切换片源", doneText = "关闭") {
        LazyColumn {
            items(sources, key = { it.id }) { source ->
                val chosen = source.id == current?.id
                val ink = if (chosen) IdjThemeColors.accent else colors.text
                Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).pressClick {
                    showSources = false
                    if (!chosen) onSource(source.id)
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Layers, null, Modifier.size(20.dp), tint = ink)
                    Text(source.name, Modifier.weight(1f), color = ink, fontSize = 15.sp)
                    if (chosen) Icon(Icons.Rounded.Check, "当前片源", Modifier.size(20.dp), tint = ink)
                }
                Hairline()
            }
        }
    }
}

private val unrestricted = HGFilterOption("", "不限")

@Composable
internal fun CategoryFilters(
    picks: List<String>,
    canFilter: Boolean,
    pinned: Boolean,
    onTop: () -> Unit,
    onExpand: () -> Unit,
) {
    val colors = IdjThemeColors
    val title = if (picks.isEmpty()) "全部影片" else picks.joinToString(" · ")
    Column(Modifier.fillMaxWidth().background(colors.bg)) {
        if (pinned) Spacer(Modifier.height(1.dp)) else Hairline()
        Row(Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            val top = if (pinned) Modifier.testTag("filter.expand").pressClick(label = "回到取景器，$title", onClick = onTop)
                else Modifier.semantics { heading() }
            Row(Modifier.weight(1f).then(top).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (pinned) Icon(Icons.Rounded.KeyboardArrowUp, null, Modifier.size(16.dp), tint = colors.text)
                Text(title, color = colors.text, fontSize = if (pinned) 16.sp else 18.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (canFilter) {
                Row(Modifier.pressClick(onClick = onExpand).heightIn(min = 44.dp).padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Tune, null, Modifier.size(17.dp), tint = colors.accent)
                    Text(if (picks.isEmpty()) "筛选" else "筛选 (${picks.size})", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterOptions(row: HGFilterRow, ids: List<String>, onSelect: (HGFilterRow, String) -> Unit) {
    val colors = IdjThemeColors
    val compact = LocalLayoutMetrics.current.widthDp < 360
    Row(Modifier.padding(top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(row.name, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        if (FilterSelection.isMulti(row.selectType, row.type)) {
            Text("可多选", Modifier.padding(start = 8.dp), color = colors.secondary, fontSize = 12.sp)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (row.items.size >= 4) 5 else 4
        val cell = (maxWidth.value / columns).toInt().dp
        FlowRow(Modifier.fillMaxWidth()) {
            (listOf(unrestricted) + row.items).forEach { option ->
                val chosen = if (option.id.isEmpty()) ids.isEmpty() else option.id in ids
                val span = if (option.name.length > 4) 2 else 1
                Box(Modifier.width(cell * span).semantics { selected = chosen }.pressClick { onSelect(row, option.id) }
                    .heightIn(min = 44.dp).padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
                    val fill = if (chosen) Modifier.background(colors.selectionFill, RoundedCornerShape(9.dp)) else Modifier
                    Text(option.name, Modifier.fillMaxWidth().then(fill).padding(horizontal = 3.dp, vertical = 7.dp),
                        color = if (chosen) colors.accent else colors.secondary,
                        fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
                        fontSize = if (compact) 13.sp else 14.sp, textAlign = TextAlign.Center,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategoryFilterSheet(
    panel: HGPanel?,
    choices: Map<String, List<String>>,
    onSelect: (HGFilterRow, String) -> Unit,
    onReset: () -> Unit,
    resultLabel: String,
    canView: Boolean,
    onDismiss: () -> Unit,
) {
    val colors = IdjThemeColors
    GlassBottomSheet(onDismiss, maxWidth = 580.dp, contentPadding = PaddingValues(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("筛选", Modifier.weight(1f).semantics { heading() }, color = colors.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            PlainIconButton(Icons.Rounded.Close, "关闭", onClick = onDismiss)
        }
        if (panel == null) SkeletonBlock(Modifier.fillMaxWidth().height(220.dp), 16.dp)
        else LazyColumn(Modifier.weight(1f, fill = false)) {
            items(panel.rows) { row ->
                FilterOptions(row, choices[row.type].orEmpty(), onSelect)
                if (row != panel.rows.last()) Hairline(Modifier.padding(top = 5.dp))
            }
        }
        Hairline(Modifier.padding(vertical = 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassTextButton("重置", Modifier.weight(.45f).testTag("filter.reset"), color = colors.secondary,
                enabled = choices.isNotEmpty(), fontSize = 14.sp, onClick = onReset)
            GlassButton(resultLabel, Modifier.weight(1f), shape = CircleShape, enabled = canView, onClick = onDismiss)
        }
    }
}
