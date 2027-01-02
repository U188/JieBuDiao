package com.iduanju.jiebudiao.music

import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.wallHeaderInk

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun AudioSourceSwitch(
    name: String, action: String, index: Int, count: Int, onSelect: (Int) -> Unit, onClick: () -> Unit,
    modifier: Modifier = Modifier, expanded: Boolean = false, compact: Boolean = false,
    singleJacket: Boolean = false, muted: Boolean = false, jacket: @Composable (Int, Modifier) -> Unit,
) {
    StackedSourceSwitch(name, action, index, count, onSelect, onClick, modifier, expanded, compact, muted) {
        if (index < 0) Icon(Icons.Filled.Add, null, Modifier.size(19.dp), tint = IdjThemeColors.accent.wallHeaderInk(WallRole.Action, trailing = true))
        else if (singleJacket || count == 1) jacket(index, Modifier.rotate(5f))
        else Box(Modifier.size(30.dp, 24.dp), contentAlignment = Alignment.CenterStart) {
            for (step in minOf(2, count - 1) downTo 0) {
                jacket((index + step) % count, Modifier.offset(x = (10 - 5 * step).dp).rotate(8f - 11f * step))
            }
        }
    }
}

@Composable
internal fun MusicCatalogSwitch(
    sources: List<MusicCatalogSource>, source: MusicCatalogSource?, expanded: Boolean,
    onSelect: (String) -> Unit, onPick: () -> Unit, modifier: Modifier = Modifier,
    compact: Boolean = false, muted: Boolean = true,
) {
    val action = if (sources.isEmpty()) "添加音源" else "切换音源"
    AudioSourceSwitch(source?.name ?: action, action, sources.indexOf(source), sources.size,
        { onSelect(sources[it].id) }, onPick, modifier.widthIn(min = 48.dp), expanded, compact,
        singleJacket = compact, muted = muted) { slot, placement ->
        if (!compact) RecordJacket(slot, placement.size(20.dp).border(1.dp, IdjThemeColors.bg, RoundedCornerShape(3.dp)))
    }
}

@Composable
internal fun ColumnScope.MusicSourceRack(
    sources: List<MusicCatalogSource>, current: MusicCatalogSource?, onSelect: (String) -> Unit,
    columns: Int = 3, note: (MusicCatalogSource) -> String = { "" },
) {
    if (sources.isEmpty()) return
    val colors = IdjThemeColors
    val count = if (LocalDensity.current.fontScale > 1.25f) 2 else columns
    val index = sources.indexOf(current).coerceAtLeast(0)
    val names = remember(sources) { sources.groupingBy { it.name }.eachCount() }
    val shape = RoundedCornerShape(8.dp)
    LazyVerticalGrid(GridCells.Fixed(count), Modifier.weight(1f, fill = false),
        state = rememberLazyGridState(index / count * count), contentPadding = PaddingValues(vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        itemsIndexed(sources, key = { _, entry -> entry.id }) { slot, entry ->
            val active = current == entry
            val detail = if (names[entry.name] != 1) entry.id else note(entry)
            Column(Modifier.selectable(active, role = Role.RadioButton) { onSelect(entry.id) },
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.widthIn(max = 52.dp).fillMaxWidth().aspectRatio(1f).offset(y = if (active) (-2).dp else 0.dp)) {
                    val outline = if (active) Modifier.border(2.dp, colors.accent, shape) else Modifier
                    RecordJacket(slot, Modifier.matchParentSize().then(outline).padding(4.dp).spreadShadow(shape))
                    if (active) Icon(Icons.Filled.Check, null, Modifier.align(Alignment.TopEnd)
                        .size(18.dp).background(colors.accent, CircleShape).padding(3.dp), tint = colors.onAccent)
                }
                Text(entry.name, Modifier.padding(top = 6.dp), color = if (active) colors.accent else colors.text,
                    style = MusicType.credit, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (detail.isNotBlank()) Text(detail, Modifier.padding(top = 4.dp), color = colors.secondary,
                    style = IdjType.meta, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun DiscoverSourcePicker(
    sources: List<MusicCatalogSource>, session: MusicCatalogSession, onSelect: (String) -> Unit, onManage: () -> Unit,
    onRefresh: (() -> Unit)? = null,
) {
    val selected = session.source
    var expanded by remember { mutableStateOf(false) }
    MusicCatalogSwitch(sources, selected, expanded, onSelect, { expanded = true },
        modifier = Modifier.widthIn(max = LocalLayoutMetrics.current.contentWidth() * .58f), muted = onRefresh != null)
    if (!expanded) return
    GlassBottomSheet({ expanded = false }, title = if (selected == null) "添加音源" else "切换音源",
        doneText = if (onRefresh == null) "返回搜索" else "返回发现") {
        if (selected == null) {
            val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
            GlassMenuItem("添加音乐插件", icon = Icons.Filled.Add) { expanded = false; go("plugins") }
            GlassMenuItem("连接个人 NAS", icon = Icons.Filled.Storage) { expanded = false; go(MusicRoutes.NAS) }
        } else {
            MusicSourceRack(sources, selected, onSelect = {
                expanded = false
                onSelect(it)
            }, columns = 4, note = { it.rackLabel() })
            GlassMenuDivider()
            if (onRefresh != null && !selected.isNas) GlassMenuItem(if (session.loading) "正在刷新" else "刷新发现", icon = Icons.Filled.Refresh,
                enabled = !session.loading) { expanded = false; onRefresh() }
            GlassMenuItem("管理音源与账号", icon = Icons.Outlined.Layers) { expanded = false; onManage() }
        }
    }
}

private fun MusicCatalogSource.rackLabel(): String {
    if (isNas) return "本地"
    if (isMusicFree) return "MusicFree"
    val plugins = IdjApp.instance.plugins
    return buildList {
        if (plugins.knownCapability(id, "daily")) add("日推")
        if (plugins.knownCapability(id, "fm")) add("雷达")
        if (plugins.knownCapability(id, "playlists")) add("歌单")
        if (plugins.knownCapability(id, "charts")) add("榜单")
        if (isEmpty() && supportsSearch) add("搜索")
    }.take(2).joinToString(" · ")
}

private val jacketColors = listOf(Color(0xFF40749A), Color(0xFF427A71), Color(0xFFB26957), Color(0xFF78648E))

internal fun sourceJacketColor(index: Int) = jacketColors[index % jacketColors.size]

@Composable
internal fun RecordJacket(index: Int, modifier: Modifier) {
    val tone = sourceJacketColor(index)
    Canvas(modifier.clip(RoundedCornerShape(10))) {
        val side = size.minDimension
        val spindle = Offset(side * .55f, side * .5f)
        drawRect(tone)
        drawRect(Brush.linearGradient(listOf(Color.White.copy(.25f), Color.Transparent)))
        repeat(10) { ring ->
            drawCircle(Color.White.copy(.3f), side * (.28f + ring * .065f), Offset(side * .82f, side * .92f), style = Stroke(side * .009f))
        }
        drawCircle(Color(0xFF172433), side * .34f, spindle)
        drawCircle(Color.White, side * .15f, spindle)
        drawCircle(tone, side * .135f, spindle)
        drawCircle(Color.White, side * .035f, spindle)
    }
}
