package com.iduanju.jiebudiao.ui.category

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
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
    val marker = detailMarker
    var showSources by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        PlainIconButton(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回", Modifier.width(32.dp), iconSize = 19.dp, onClick = onBack)
        Text(if (filtering) "找片" else "榜单", Modifier.drawBehind {
            drawScribbleEllipse(marker.copy(alpha = .45f), 1.dp.toPx(), seed = 11)
            drawScribbleEllipse(marker, 1.6.dp.toPx(), inset = 1.dp.toPx())
        }.padding(horizontal = 9.dp, vertical = 3.dp), color = colors.text, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
        Box(Modifier.heightIn(min = 44.dp).pressClick(onClick = onSwitch).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(if (filtering) "榜单" else "找片", color = colors.secondary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (sources.size > 1 && current != null) {
                Row(Modifier.heightIn(min = 44.dp).pressClick(label = "切换片源：${current.name}") { showSources = true },
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(current.name, Modifier.weight(1f, fill = false), color = colors.accent, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(16.dp), tint = colors.accent)
                }
            }
        }
        PlainIconButton(Icons.Rounded.Search, "搜索", onClick = onSearch)
    }
    if (showSources) GlassBottomSheet({ showSources = false }, title = "切换片源", doneText = "关闭") {
        LazyColumn {
            items(sources, key = { it.id }) { source ->
                val chosen = source.id == current?.id
                val ink = if (chosen) colors.accent else colors.text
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

internal data class FilterPick(val row: HGFilterRow, val option: HGFilterOption)

private val HGFilterRow.multiple get() = FilterSelection.isMulti(selectType, type)
private val unrestricted = HGFilterOption("", "不限")
private val glassTints = listOf(
    Color(0xFFD8E5ED), Color(0xFFB3C9DE), Color(0xFFECB6AE), Color(0xFFB1D3CA), Color(0xFFC3BADD),
    Color(0xFFE6C190), Color(0xFFADCDDB), Color(0xFFEFC9C9), Color(0xFFAFC5BB), Color(0xFFC8C6DC),
)

private fun HGFilterOption.chosen(ids: List<String>) = if (id.isEmpty()) ids.isEmpty() else id in ids

@Composable
internal fun CategoryFilters(
    panel: HGPanel,
    choices: Map<String, List<String>>,
    picks: List<FilterPick>,
    activeType: String?,
    onType: (String) -> Unit,
    onSelect: (HGFilterRow, String) -> Unit,
    onReset: () -> Unit,
    onExpand: () -> Unit,
) {
    val colors = IdjThemeColors
    val marker = detailMarker
    val width = LocalLayoutMetrics.current.widthDp
    val row = panel.rows.firstOrNull { it.type == activeType } ?: panel.rows.firstOrNull { it.multiple } ?: panel.rows.firstOrNull() ?: return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            panel.rows.forEach { dimension ->
                val focused = dimension.type == row.type
                val count = choices[dimension.type].orEmpty().size
                Row(Modifier.heightIn(min = 44.dp).semantics { selected = focused }.pressClick { onType(dimension.type) }
                    .padding(horizontal = if (width < 360) 4.dp else 7.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(dimension.name, Modifier.drawBehind {
                        if (focused) drawArc(marker, 190f, 150f, false, Offset(0f, size.height + 1.dp.toPx()),
                            Size(size.width, 7.dp.toPx()), style = Stroke(2.dp.toPx()))
                    }, color = if (focused) colors.text else colors.secondary, fontSize = if (focused) 17.sp else 14.sp,
                        fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                    if (count > 0 || focused && dimension.multiple) {
                        Text(if (count > 0) "$count" else "多选", color = colors.accent, fontSize = 10.sp)
                    }
                }
            }
        }
        Box(Modifier.padding(start = 5.dp).size(1.dp, 16.dp).background(colors.hairline))
        Row(Modifier.heightIn(min = 44.dp).pressClick(label = "全部筛选", onClick = onExpand).padding(start = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Rounded.Tune, null, Modifier.size(17.dp), tint = colors.accent)
            Text("全部", color = colors.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }
    }
    key(row.type) {
        val ids = choices[row.type].orEmpty()
        val options = remember(row) { listOf(unrestricted) + row.items }
        LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(top = 6.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(if (width >= 600) 18.dp else 12.dp)) {
            itemsIndexed(options) { index, option ->
                GlassFilter(option, index, option.chosen(ids)) { onSelect(row, option.id) }
            }
        }
    }
    if (picks.isNotEmpty()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(picks) { (dimension, option) ->
                    Box(Modifier.heightIn(min = 44.dp).testTag("filter.pick.${option.name}").pressClick(label = "移除 ${option.name}") {
                        onSelect(dimension, if (dimension.multiple) option.id else "")
                    }, contentAlignment = Alignment.Center) {
                        Row(Modifier.background(colors.selectionFill, CircleShape).padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(option.name, color = colors.accent, fontSize = 12.sp)
                            Icon(Icons.Rounded.Close, null, Modifier.size(13.dp), tint = colors.accent)
                        }
                    }
                }
            }
            Row(Modifier.heightIn(min = 44.dp).testTag("filter.reset").pressClick(onClick = onReset).padding(start = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Rounded.Refresh, null, Modifier.size(17.dp), tint = colors.accent)
                Text("重置", color = colors.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
    }
    Hairline(Modifier.padding(top = 6.dp, bottom = 14.dp))
}

@Composable
private fun GlassFilter(option: HGFilterOption, index: Int, chosen: Boolean, onClick: () -> Unit) {
    val colors = IdjThemeColors
    val width = LocalLayoutMetrics.current.widthDp
    val diameter = when { width >= 600 -> 64.dp; width < 360 -> 50.dp; else -> 54.dp }
    val tint = glassTints[index % glassTints.size]
    val gradient = if (chosen) {
        Brush.linearGradient(0f to Color(0xFF6491AB), .37f to Color(0xFF426F8A), .38f to Color(0xFF315E7A), 1f to Color(0xFF234D69))
    } else {
        Brush.linearGradient(0f to lerp(tint, Color.White, .66f), .37f to lerp(tint, Color.White, .4f),
            .38f to tint, 1f to lerp(tint, Color.White, .52f))
    }
    Box(Modifier.size(diameter).semantics { selected = chosen }.pressClick(onClick = onClick)
        .then(if (chosen) Modifier.border(2.dp, colors.accent, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().padding(3.dp).shadow(2.dp, CircleShape).background(gradient)
            .border(1.dp, Color.White.copy(alpha = .72f), CircleShape).padding(4.dp), contentAlignment = Alignment.Center) {
            Text(option.name, color = if (chosen) Color.White else Color(0xFF223946),
                fontWeight = FontWeight.SemiBold, fontSize = if (option.name.length > 2) 11.sp else 13.sp, lineHeight = 15.sp,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (chosen && option.id.isNotEmpty()) Icon(Icons.Rounded.Check, null, Modifier.align(Alignment.BottomEnd).size(19.dp)
            .background(colors.accent, CircleShape).border(2.dp, colors.bg, CircleShape).padding(3.dp), tint = colors.onAccent)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CategoryFilterSheet(
    panel: HGPanel?,
    choices: Map<String, List<String>>,
    onSelect: (HGFilterRow, String) -> Unit,
    onReset: () -> Unit,
    resultLabel: String,
    onDismiss: () -> Unit,
) {
    val colors = IdjThemeColors
    GlassBottomSheet(onDismiss, title = "全部筛选", doneText = "关闭") {
        if (panel == null) SkeletonBlock(Modifier.fillMaxWidth().height(220.dp), 16.dp)
        else LazyColumn(Modifier.weight(1f, fill = false)) {
            items(panel.rows) { row ->
                Row(Modifier.padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(row.name, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    if (row.multiple) Text("可多选", Modifier.padding(start = 8.dp), color = colors.secondary, fontSize = 12.sp)
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    (listOf(unrestricted) + row.items).forEach { option ->
                        val chosen = option.chosen(choices[row.type].orEmpty())
                        Box(Modifier.heightIn(min = 44.dp).semantics { selected = chosen }.pressClick { onSelect(row, option.id) },
                            contentAlignment = Alignment.Center) {
                            Text(option.name, Modifier.background(if (chosen) colors.accent else colors.bg, CircleShape)
                                .padding(horizontal = 13.dp, vertical = 7.dp), color = if (chosen) colors.onAccent else colors.text, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        Hairline(Modifier.padding(vertical = 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassButton("重置", Modifier.weight(1f), tone = ButtonTone.Glass, shape = CircleShape, onClick = onReset)
            GlassButton(resultLabel, Modifier.weight(1f), shape = CircleShape, onClick = onDismiss)
        }
    }
}
