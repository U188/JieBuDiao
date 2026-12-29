package com.iduanju.jiebudiao.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlin.math.abs

@Composable
internal fun AudioSourceSwitch(
    name: String, action: String, index: Int, count: Int, onSelect: (Int) -> Unit, onClick: () -> Unit,
    modifier: Modifier = Modifier, expanded: Boolean = false, compact: Boolean = false,
    singleJacket: Boolean = false, muted: Boolean = false, jacket: @Composable (Int, Modifier) -> Unit,
) {
    val colors = IdjThemeColors
    val select by rememberUpdatedState(onSelect)
    val swipe = if (count < 2 || index < 0) Modifier else Modifier.pointerInput(index, count) {
        var distance = 0f
        detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
            if (abs(distance) >= 32.dp.toPx()) {
                val step = if (distance < 0) 1 else -1
                select((index + step + count) % count)
            }
        }) { change, delta ->
            change.consume()
            distance += delta
        }
    }
    Row(modifier.heightIn(min = 48.dp).then(swipe).pressClick(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (index < 0) Icon(Icons.Filled.Add, null, Modifier.size(19.dp), tint = colors.accent)
        else if (singleJacket) jacket(index, Modifier.rotate(5f))
        else Box(Modifier.size(38.dp, 30.dp), contentAlignment = Alignment.CenterStart) {
            for (step in 2 downTo 0) {
                jacket((index + step) % count, Modifier.offset(x = (13 - 6 * step).dp).rotate(8f - 11f * step))
            }
        }
        Text(name, Modifier.weight(1f, fill = false), style = if (muted) IdjType.meta else IdjType.action,
            color = if (muted) colors.secondary else colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Filled.KeyboardArrowDown, action, Modifier.size(16.dp).rotate(if (expanded) 180f else 0f), tint = colors.secondary)
    }
}

@Composable
internal fun DiscoverSourcePicker(
    sources: List<MusicCatalogSource>, session: MusicCatalogSession, onSelect: (String) -> Unit, onManage: () -> Unit,
    onRefresh: (() -> Unit)? = null,
) {
    val colors = IdjThemeColors
    val selected = session.source
    val discovery = onRefresh != null
    val index = sources.indexOf(selected)
    var expanded by remember { mutableStateOf(false) }
    AudioSourceSwitch(selected?.name ?: "添加音源", if (selected == null) "添加音源" else "切换音源", index, sources.size,
        onSelect = { onSelect(sources[it].id) }, onClick = { expanded = true },
        modifier = Modifier.widthIn(max = LocalLayoutMetrics.current.contentWidth() * .58f), muted = discovery) { slot, placement ->
        RecordJacket(slot, placement.size(24.dp).border(1.dp, colors.bg, RoundedCornerShape(4.dp)))
    }
    if (!expanded) return
    GlassBottomSheet({ expanded = false }, title = if (selected == null) "添加音源" else "切换音源",
        doneText = if (onRefresh == null) "返回搜索" else "返回发现") {
        if (selected == null) {
            val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
            GlassMenuItem("添加音乐插件", icon = Icons.Filled.Add) { expanded = false; go("plugins") }
            GlassMenuItem("连接个人 NAS", icon = Icons.Filled.Storage) { expanded = false; go(MusicSourcePage.NAS.route) }
        } else {
            val columns = if (LocalDensity.current.fontScale > 1.25f) 2 else 4
            val names = remember(sources) { sources.groupingBy { it.name }.eachCount() }
            LazyVerticalGrid(GridCells.Fixed(columns), Modifier.weight(1f, fill = false),
                state = rememberLazyGridState(index / columns * columns), contentPadding = PaddingValues(vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(if (discovery) 16.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (discovery) 20.dp else 18.dp)) {
                itemsIndexed(sources, key = { _, source -> source.id }) { slot, source ->
                    val active = slot == index
                    val note = remember(source, names) { if (names[source.name] != 1) source.id else source.rackLabel() }
                    Column(Modifier.selectable(active, role = Role.RadioButton) {
                        expanded = false
                        onSelect(source.id)
                    }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.widthIn(max = 94.dp).fillMaxWidth().aspectRatio(1f)
                            .offset(y = if (active) (-5).dp else 0.dp)) {
                            val outline = if (active) Modifier.border(2.dp, colors.accent, RoundedCornerShape(10.dp)) else Modifier
                            val jacket = Modifier.fillMaxSize().then(outline).padding(4.dp)
                            RecordJacket(slot, if (discovery) jacket.spreadShadow(RoundedCornerShape(10.dp)) else jacket)
                            if (active) Icon(Icons.Filled.Check, null, Modifier.align(Alignment.TopEnd)
                                .size(21.dp).background(colors.accent, CircleShape).padding(3.dp), tint = colors.onAccent)
                        }
                        Text(source.name, Modifier.padding(top = if (discovery) 10.dp else 6.dp), style = IdjType.action.copy(fontSize = 13.sp,
                            lineHeight = if (discovery) 18.sp else IdjType.action.lineHeight,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium), textAlign = TextAlign.Center,
                            color = if (active) colors.accent else colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (note.isNotBlank()) Text(note, Modifier.padding(top = if (discovery) 4.dp else 0.dp),
                            color = colors.secondary, style = IdjType.meta, textAlign = TextAlign.Center,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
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
