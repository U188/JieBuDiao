package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.GlassTextButton
import com.iduanju.jiebudiao.ui.components.PlainIconButton
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

@Composable
internal fun PluginsHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
        PlainIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "返回", Modifier.background(colors.surface, CircleShape), onClick = onBack)
        Text(title, Modifier.weight(1f).padding(start = 10.dp), color = colors.text, fontSize = 21.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
internal fun PluginTabs(browser: PluginBrowser) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().background(colors.selectionFill, RoundedCornerShape(15.dp)).padding(4.dp)) {
        PluginTab.entries.forEach { tab ->
            val active = tab == browser.tab
            Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                .then(if (active) Modifier.background(colors.surface) else Modifier)
                .selectable(active, role = Role.Tab) { browser.switchTo(tab) }.heightIn(min = 38.dp),
                contentAlignment = Alignment.Center) {
                Text(tab.title, color = if (active) colors.accent else colors.secondary, fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

@Composable
internal fun PluginIcon(icon: ImageVector) {
    val colors = IdjThemeColors
    Box(Modifier.size(35.dp).background(colors.selectionFill, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(21.dp), tint = colors.accent)
    }
}

@Composable
private fun PluginTypeGrid(groups: Map<String, Int>, onOpen: (String) -> Unit) {
    val colors = IdjThemeColors
    val large = LocalDensity.current.fontScale > 1.12f
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        groups.keys.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { key ->
                    val type = bucketStyle(colors, key)
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(colors.surface)
                        .clickable { onOpen(key) }.heightIn(min = 62.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        PluginIcon(type.icon)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(type.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                            if (large) Text("${groups[key]} 个", fontSize = 12.sp, color = colors.secondary)
                        }
                        if (!large) {
                            Text(groups.getValue(key).toString(), fontSize = 13.sp, color = colors.secondary)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(14.dp), tint = colors.tertiary)
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun PluginDirectory(
    catalog: PluginCatalog, groups: Map<String, Int>, updates: Int, disabled: Int, onRefresh: () -> Unit,
) {
    val colors = IdjThemeColors
    LazyColumn(state = catalog.directoryScroll, contentPadding = PaddingValues(top = 12.dp, bottom = 14.dp)) {
        item {
            Row(Modifier.fillMaxWidth().heightIn(min = 86.dp).clip(RoundedCornerShape(21.dp))
                .background(Brush.horizontalGradient(listOf(colors.selectionFill, colors.surface, colors.selectionFill)))
                .drawBehind {
                    val width = size.width
                    val height = size.height
                    drawCircle(colors.surface.copy(alpha = .8f), height * .21f, Offset(width * .81f, height * .5f))
                    listOf(
                        listOf(.5f, .65f, .78f, .85f, .72f, .59f, .68f, .48f, .54f, .36f),
                        listOf(.65f, .73f, .82f, .9f, .87f, .75f, .78f, .68f, .62f, .52f),
                        listOf(.75f, .85f, .93f, .97f, .95f, .9f, .84f, .78f, .82f, .63f),
                    ).forEach { ridge ->
                        val path = Path().apply {
                            moveTo(0f, height)
                            ridge.forEachIndexed { index, level -> lineTo(width * index / ridge.lastIndex, height * level) }
                            lineTo(width, height)
                            close()
                        }
                        drawPath(path, colors.accent.copy(alpha = .11f))
                    }
                }, verticalAlignment = Alignment.CenterVertically) {
                val stats = listOf(Triple("all", "全部插件", groups.values.sum()), Triple("updatable", "可更新", updates), Triple("disabled", "已停用", disabled))
                stats.forEachIndexed { index, (filter, title, count) ->
                    if (index > 0) Spacer(Modifier.size(1.dp, 40.dp).background(colors.accent.copy(alpha = .16f)))
                    Column(Modifier.weight(1f).clickable { catalog.open("all", filter) }.padding(vertical = 13.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(title, fontSize = 13.sp, color = colors.accent, fontWeight = FontWeight.Medium)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(14.dp), tint = colors.accent)
                        }
                        Text(count.toString(), fontWeight = FontWeight.Bold, color = colors.text, fontSize = 26.sp)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("按类型浏览", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.text)
                GlassTextButton("检查更新", icon = Icons.Outlined.Refresh, fontSize = 13.sp, onClick = onRefresh)
            }
        }
        item { PluginTypeGrid(groups) { catalog.open(it) } }
    }
}

@Composable
internal fun PluginFilters(labels: Map<String, String>, selected: String, onChange: (String) -> Unit) {
    val colors = IdjThemeColors
    val large = LocalDensity.current.fontScale > 1.12f
    val perLine = if (large) 2 else 4
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        labels.entries.chunked(perLine).forEach { line ->
            Row(Modifier.fillMaxWidth()) {
                line.forEach { (key, label) ->
                    val active = selected == key
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                        .then(if (active) Modifier.background(colors.selectionFill) else Modifier)
                        .selectable(active, role = Role.Tab) { onChange(key) }.heightIn(min = 38.dp), contentAlignment = Alignment.Center) {
                        Text(label, color = if (active) colors.accent else colors.secondary, fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PluginPager(
    page: PluginPage, title: String, count: Int, groups: Map<String, Int> = emptyMap(), onCategory: (String?) -> Unit = {},
) {
    val colors = IdjThemeColors
    val pages = pluginPageCount(count)
    val current = minOf(page.number, pages)
    var choosePage by remember { mutableStateOf(false) }
    var chooseType by remember { mutableStateOf(false) }
    LaunchedEffect(page, pages) { if (page.number > pages) page.goTo(pages) }
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(enabled = groups.isNotEmpty()) { chooseType = true }.heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false), color = if (groups.isEmpty()) colors.text else colors.accent,
                fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            if (groups.isNotEmpty()) Icon(Icons.Outlined.KeyboardArrowDown, "切换分类", Modifier.size(17.dp), tint = colors.accent)
            Text("$count 个", Modifier.padding(start = 5.dp), color = colors.secondary, fontSize = 12.sp)
        }
        if (pages > 1) {
            PlainIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上一页", Modifier.size(38.dp), tint = colors.accent, enabled = current > 1) { page.goTo(current - 1) }
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(colors.surface).clickable { choosePage = true }
                .semantics { contentDescription = "选择页码，第 $current 页，共 $pages 页" }.padding(horizontal = 7.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("$current / $pages", color = colors.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(16.dp), tint = colors.accent)
            }
            PlainIconButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下一页", Modifier.size(38.dp), tint = colors.accent, enabled = current < pages) { page.goTo(current + 1) }
        }
    }
    if (chooseType) GlassBottomSheet({ chooseType = false }, title = "切换分类", doneText = "关闭", scroll = true) {
        LinkRow("全部插件", Icons.Outlined.Extension, trailing = groups.values.sum().toString()) { chooseType = false; onCategory("all") }
        LinkRow("返回分类首页", Icons.Outlined.GridView) { chooseType = false; onCategory(null) }
        PluginTypeGrid(groups) { chooseType = false; onCategory(it) }
    }
    if (choosePage) GlassBottomSheet({ choosePage = false }, title = "选择页码", doneText = "关闭") {
        LazyVerticalGrid(GridCells.Adaptive(68.dp), Modifier.fillMaxWidth().heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(pages) { index ->
                val active = current == index + 1
                val ink = if (active) colors.onAccent else colors.text
                Column(Modifier.clip(RoundedCornerShape(15.dp)).background(if (active) colors.accent else colors.selectionFill)
                    .clickable { choosePage = false; page.goTo(index + 1) }.heightIn(min = 60.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text("${index + 1}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = ink)
                    Text("${index * PluginPageSize + 1}–${minOf(count, (index + 1) * PluginPageSize)}", fontSize = 11.sp, color = ink)
                }
            }
        }
    }
}
