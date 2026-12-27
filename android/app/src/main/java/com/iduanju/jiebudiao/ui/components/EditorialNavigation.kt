package com.iduanju.jiebudiao.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

data class EditorialAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

@Composable
private fun ToolbarActions(actions: List<EditorialAction>, slots: Int) {
    if (actions.isEmpty()) return
    val direct = if (actions.size <= slots) actions.size else slots - 1
    Row {
        actions.take(direct).forEach { action ->
            PlainIconButton(action.icon, action.label, iconSize = DesignTokens.Icons.toolbar, onClick = action.onClick)
        }
        if (direct < actions.size) {
            var expanded by remember { mutableStateOf(false) }
            Box {
                PlainIconButton(Icons.Outlined.MoreHoriz, "更多操作") { expanded = true }
                GlassMenu(expanded, { expanded = false }) {
                    actions.drop(direct).forEach { action ->
                        GlassMenuItem(action.label, icon = action.icon) {
                            expanded = false
                            action.onClick()
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EditorialMasthead(
    title: String, modifier: Modifier = Modifier,
    actions: List<EditorialAction> = emptyList(), keepActionsInline: Boolean = false,
    source: (@Composable () -> Unit)? = null,
) {
    val style = IdjType.masthead
    val measured = rememberTextMeasurer().measure(title, style, maxLines = 1, softWrap = false)
    val titleWidth = with(LocalDensity.current) { measured.size.width.toDp() }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val available = maxWidth
        val target = DesignTokens.Icons.target
        val sourceLimit = if (source == null) 0.dp else minOf(152.dp, available * .44f)
        val remaining = available - titleWidth - 12.dp
        val slots = if (keepActionsInline) actions.size else if (remaining >= target * 2 + minOf(96.dp, sourceLimit)) 2 else 1
        val inlineSpace = remaining - target * minOf(actions.size, slots)
        val stack = !keepActionsInline && inlineSpace < minOf(96.dp, sourceLimit)
        val sourceWidth = if (stack) sourceLimit else minOf(sourceLimit, inlineSpace)
        val tools: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (source != null) Box(Modifier.widthIn(max = sourceWidth)) { source() }
                ToolbarActions(actions, if (stack && available - sourceWidth >= target * 2) 2 else slots)
            }
        }
        Column {
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).semantics { heading() }, style = style, color = IdjThemeColors.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!stack) {
                    Spacer(Modifier.width(12.dp))
                    tools()
                }
            }
            if (stack) tools()
        }
    }
}

@Composable
fun <Source : Any> SourcePicker(
    sources: List<Source>, current: Source?, label: (Source) -> String, onSelect: (Source) -> Unit,
    modifier: Modifier = Modifier, onManage: (() -> Unit)? = null, settings: EditorialAction? = null,
    menuLabel: (Source) -> String = label, pickerTitle: String = "切换来源",
    plain: Boolean = false,
    onOptions: ((Source) -> Unit)? = null,
) {
    val colors = IdjThemeColors
    if (sources.isEmpty()) {
        if (onManage != null) GlassTextButton("管理来源", modifier, onClick = onManage)
        return
    }
    val interactive = sources.size > 1 || onManage != null || settings != null || onOptions != null
    val name = if (sources.size == 1) label(sources.first()) else current?.let(label) ?: pickerTitle
    var expanded by remember(sources) { mutableStateOf(false) }
    val limit = minOf(152.dp, LocalLayoutMetrics.current.contentWidth() * .44f)
    Box(modifier.widthIn(max = limit)) {
        val button = if (interactive) Modifier.clickable(role = Role.Button, onClickLabel = pickerTitle) { expanded = true } else Modifier
        Box(button.sizeIn(minHeight = 48.dp, minWidth = 48.dp), contentAlignment = Alignment.Center) {
            Row(Modifier.background(if (interactive && !plain) colors.surface else Color.Transparent, CircleShape)
                .heightIn(min = 32.dp).padding(horizontal = if (plain) 0.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (interactive && !plain) Spacer(Modifier.padding(end = 6.dp).size(6.dp).background(colors.ornamentGold, CircleShape))
                Text(name, Modifier.weight(1f, fill = false), style = IdjType.action, color = colors.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (interactive && !plain) Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(DesignTokens.Icons.arrow), tint = colors.secondary)
            }
        }
        val options: @Composable ColumnScope.() -> Unit = {
            sources.forEach { source ->
                val selected = source == current
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlassMenuItem(menuLabel(source), Modifier.weight(1f).heightIn(min = 52.dp), selected = selected,
                        detail = if (selected) "当前" else null) {
                        expanded = false
                        if (!selected || onOptions != null) onSelect(source)
                    }
                    if (onOptions != null) PlainIconButton(Icons.Outlined.MoreHoriz, "管理${menuLabel(source)}") {
                        expanded = false
                        onOptions(source)
                    }
                }
            }
            if (onManage != null || settings != null) GlassMenuDivider()
            if (onManage != null) GlassMenuItem("管理插件") { expanded = false; onManage() }
            if (settings != null) GlassMenuItem(settings.label, icon = settings.icon) { expanded = false; settings.onClick() }
        }
        if (sources.size > 6) {
            if (expanded) {
                val safe = WindowInsets.safeDrawing.asPaddingValues()
                val height = LocalLayoutMetrics.current.heightDp.dp - safe.calculateTopPadding() - safe.calculateBottomPadding()
                GlassBottomSheet({ expanded = false }, Modifier.heightIn(max = height.coerceAtLeast(0.dp) * .72f),
                    title = pickerTitle, scroll = true, content = options)
            }
        } else if (interactive) {
            GlassMenu(expanded, { expanded = false }, content = options)
        }
    }
}

@Composable
fun <Category> CategoryStrip(
    categories: List<Category>, current: Category?, label: (Category) -> String, onSelect: (Category) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (categories.isEmpty()) return
    val colors = IdjThemeColors
    val state = rememberLazyListState()
    val reduce = LocalReduceMotion.current
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(current, categories) {
        val index = categories.indexOf(current)
        val layout = state.layoutInfo
        val visible = layout.visibleItemsInfo.any { it.index == index && it.offset >= 0 && it.offset + it.size <= layout.viewportEndOffset }
        if (!visible && index >= 0) {
            if (reduce || layout.visibleItemsInfo.isEmpty()) state.scrollToItem(index) else state.animateScrollToItem(index)
        }
    }
    val selectedColor = if (colors.dark) colors.text else Color(0xFF2B2420)
    Row(modifier.fillMaxWidth().padding(top = 4.dp).height(34.dp), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f).selectableGroup(), state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(categories) { category ->
                val active = category == current
                Box(Modifier.fillMaxHeight().clip(CircleShape).background(if (active) selectedColor else colors.surface)
                    .then(if (active) Modifier else Modifier.border(0.5.dp, colors.hairline, CircleShape))
                    .selectable(active, role = Role.Tab) { if (!active) onSelect(category) }
                    .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                    Text(label(category), color = if (active) colors.bg else colors.secondary, style = IdjType.category,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                }
            }
        }
        if (state.canScrollForward || state.canScrollBackward || expanded) Box {
            PlainIconButton(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "全部分类") { expanded = true }
            GlassMenu(expanded, { expanded = false }) {
                categories.forEach { category ->
                    GlassMenuItem(label(category), selected = category == current) {
                        expanded = false
                        if (category != current) onSelect(category)
                    }
                }
            }
        }
    }
}

@Composable
fun EditorialSectionHeader(
    title: String, modifier: Modifier = Modifier,
    action: String = "查看全部", onMore: (() -> Unit)? = null,
) {
    val colors = IdjThemeColors
    Row(modifier.fillMaxWidth().padding(top = 22.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = IdjType.sectionTitle, color = colors.text,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (onMore != null) Row(Modifier.clickable(role = Role.Button, onClick = onMore), verticalAlignment = Alignment.CenterVertically) {
            Text(action, style = IdjType.meta, color = colors.secondary, maxLines = 1)
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(14.dp), tint = colors.secondary)
        }
    }
}

@Composable
fun SecondaryBar(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, actions: List<EditorialAction> = emptyList()) {
    NavigationRow(title, modifier, if (actions.size > 1) 96.dp else 48.dp, 1f,
        leading = { PlainIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "返回", iconSize = DesignTokens.Icons.toolbar, onClick = onBack) },
        trailing = { ToolbarActions(actions, 2) })
}

@Composable
internal fun NavigationRow(
    title: String, modifier: Modifier, sideWidth: Dp, titleAlpha: Float,
    leading: @Composable () -> Unit, trailing: @Composable () -> Unit,
) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(sideWidth), contentAlignment = Alignment.CenterStart) { leading() }
        Text(title, Modifier.weight(1f).graphicsLayer { alpha = titleAlpha }.semantics { heading() },
            style = IdjType.navigationTitle, color = IdjThemeColors.text, textAlign = TextAlign.Center,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.width(sideWidth), contentAlignment = Alignment.CenterEnd) { trailing() }
    }
}
