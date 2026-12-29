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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlin.math.abs

@Composable
internal fun Modifier.chartsSwipe(index: Int, count: Int, pick: (Int) -> Unit): Modifier {
    if (count < 2 || index < 0) return this
    val onPick by rememberUpdatedState(pick)
    return pointerInput(index, count) {
        var distance = 0f
        detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
            if (abs(distance) >= 34.dp.toPx()) {
                val step = if (distance < 0) 1 else -1
                onPick((index + count + step) % count)
            }
        }) { change, delta ->
            change.consume()
            distance += delta
        }
    }
}

@Composable
internal fun MusicM1OverviewBar(
    title: String, sources: List<MusicCatalogSource>, source: MusicCatalogSource?, onBack: () -> Unit,
    onSearch: (() -> Unit)?, onPick: () -> Unit, onSelect: (String) -> Unit, refresh: (() -> Unit)?,
) {
    val colors = IdjThemeColors
    val metrics = LocalLayoutMetrics.current
    val pad = metrics.editorialPadding
    val index = sources.indexOf(source)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = pad - 13.dp, end = pad - 10.dp)) {
        val density = LocalDensity.current
        val titleWidth = (maxWidth - 152.dp).coerceAtLeast(0.dp)
        val compact = maxWidth < (if (onSearch == null) 352.dp else 398.dp) * density.fontScale
        Row(Modifier.fillMaxWidth().heightIn(min = if (metrics.heightDp < 600) 52.dp else 62.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.Filled.ChevronLeft, "返回发现", Modifier.size(26.dp), tint = colors.text) }
            Text(title, Modifier.widthIn(max = titleWidth).semantics { heading() }, color = colors.text,
                style = IdjType.navigationTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.weight(1f).padding(start = 6.dp), contentAlignment = Alignment.CenterEnd) {
                Row(Modifier.sizeIn(minHeight = 48.dp, minWidth = 48.dp).chartsSwipe(index, sources.size) { onSelect(sources[it].id) }
                    .pressClick(label = "切换音源，当前${source?.name ?: "无音源"}", onClick = onPick),
                    horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (source != null && !compact) {
                        Box(Modifier.size(36.dp, 28.dp), contentAlignment = Alignment.CenterStart) {
                            for (layer in 2 downTo 0) {
                                ChartJacket((index + layer) % sources.size, Modifier.offset(x = (13 - 6 * layer).dp)
                                    .rotate(8f - 11f * layer).size(23.dp).border(1.dp, colors.bg, RoundedCornerShape(4.dp)))
                            }
                        }
                    } else if (source == null) Icon(Icons.Filled.Extension, null, Modifier.size(18.dp), tint = colors.accent)
                    Text(source?.name ?: "切换音源", color = colors.secondary, style = MusicType.credit,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (onSearch != null) IconButton(onSearch) {
                Icon(Icons.Filled.Search, "搜索音乐", Modifier.size(23.dp), tint = colors.text)
            } else IconButton({ refresh?.invoke() }, enabled = refresh != null) {
                Icon(Icons.Filled.Refresh, "刷新榜单", Modifier.size(22.dp))
            }
        }
    }
}

@Composable
internal fun MusicM1OverviewSources(
    sources: List<MusicCatalogSource>, source: MusicCatalogSource?, onSelect: (String) -> Unit,
    onOpenPlugins: () -> Unit, onClose: () -> Unit,
) {
    val colors = IdjThemeColors
    val columns = if (LocalDensity.current.fontScale > 1.25f) 2 else 3
    val index = sources.indexOf(source).coerceAtLeast(0)
    val names = remember(sources) { sources.groupingBy { it.name }.eachCount() }
    GlassBottomSheet(onClose, title = "切换音源", doneText = "完成") {
        if (sources.isNotEmpty()) LazyVerticalGrid(GridCells.Fixed(columns), Modifier.weight(1f, fill = false),
            state = rememberLazyGridState(index / columns * columns), contentPadding = PaddingValues(vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(sources, key = { _, item -> item.id }) { slot, item ->
                val active = source == item
                val outline = if (active) Modifier.border(2.dp, colors.accent, RoundedCornerShape(11.dp)) else Modifier
                Column(Modifier.selectable(active, role = Role.RadioButton) { onSelect(item.id) },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    ChartJacket(slot, Modifier.widthIn(max = 82.dp).fillMaxWidth().aspectRatio(1f)
                        .offset(y = if (active) (-4).dp else 0.dp).then(outline).padding(4.dp))
                    Text(item.name, Modifier.padding(top = 10.dp), color = if (active) colors.accent else colors.text,
                        style = IdjType.action.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (names[item.name] != 1) Text(item.id, color = colors.secondary, style = IdjType.meta,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        GlassMenuItem("管理插件", icon = Icons.Filled.Extension) {
            onClose()
            onOpenPlugins()
        }
    }
}

private val jacketTones = listOf(Color(0xFF40749A), Color(0xFFB26957), Color(0xFF427A71), Color(0xFF78648E))

@Composable
private fun ChartJacket(slot: Int, modifier: Modifier) {
    val tone = jacketTones[slot % jacketTones.size]
    Canvas(modifier.clip(RoundedCornerShape(10))) {
        val side = size.minDimension
        val spindle = Offset(side * .55f, side * .5f)
        drawRect(Brush.linearGradient(listOf(tone.copy(.76f), tone)))
        repeat(10) { ring ->
            drawCircle(Color.White.copy(.3f), side * (.28f + ring * .065f), Offset(side * .82f, side * .92f), style = Stroke(side * .009f))
        }
        drawCircle(Color(0xFF172433), side * .34f, spindle)
        drawCircle(Color.White, side * .15f, spindle)
        drawCircle(tone, side * .135f, spindle)
        drawCircle(Color.White, side * .035f, spindle)
    }
}

@Composable
internal fun MusicM1ChartLeaders(
    chartCount: Int, queue: List<MusicTrack>, current: Int?, playing: Boolean, loading: Boolean, listen: () -> Unit,
) {
    val colors = IdjThemeColors
    val metrics = LocalLayoutMetrics.current
    val short = metrics.heightDp < 600
    val shape = RoundedCornerShape(23.dp)
    val label = if (playing) "暂停连听" else if (current != null) "继续连听" else "榜首连听"
    val summary = if (current == null) "$chartCount 个榜单 · ${queue.size} 首"
        else "${current + 1} / ${queue.size} · ${queue[current].title}"
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = metrics.editorialPadding)
        .padding(top = 5.dp, bottom = if (short) 6.dp else 14.dp)) {
        val density = LocalDensity.current
        val compact = maxWidth < 324.dp * density.fontScale
        val side = if (compact || short) 46.dp else (maxWidth * .21f).coerceAtMost(80.dp)
        val inset = if (compact) 14.dp else 18.dp
        val gap = if (compact) 10.dp else 18.dp
        val titleWidth = with(density) { IdjType.masthead.fontSize.toDp() * 4 }
        val showFan = maxWidth >= inset * 2 + gap * 2 + side * 1.4f + titleWidth + 48.dp
        Row(Modifier.fillMaxWidth().spreadShadow(shape, 7.dp, 20.dp, .14f)
            .background(Brush.linearGradient(listOf(colors.selectionFill, colors.surface)), shape)
            .pressClick(enabled = !loading, label = "$label，各榜榜首共 ${queue.size} 首", onClick = listen)
            .padding(horizontal = inset, vertical = if (short) 8.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
            if (showFan) {
                Box(Modifier.size(side * 1.4f, side), contentAlignment = Alignment.Center) {
                    val cover = RoundedCornerShape(10.dp)
                    for (slot in minOf(queue.lastIndex, 2) downTo 0) {
                        val track = queue[((current ?: 0) + slot) % queue.size]
                        val tilt = when (slot) { 1 -> -14f; 2 -> 15f; else -> 0f }
                        SpreadArtwork(track.coverURL, Modifier.offset(x = side * (tilt / 65f)).rotate(tilt)
                            .size(if (slot == 0) side else side * .91f).spreadShadow(cover).clip(cover))
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (short) 0.dp else 5.dp)) {
                Text("榜首连听", Modifier.semantics { heading() }, color = colors.text, style = IdjType.masthead)
                Text(summary, color = colors.secondary, style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(48.dp).spreadShadow(CircleShape, 8.dp, 22.dp, .18f).background(colors.accent, CircleShape),
                contentAlignment = Alignment.Center) {
                if (loading) GlassSpinner(size = 18.dp, color = colors.onAccent)
                else Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.size(22.dp), tint = colors.onAccent)
            }
        }
    }
}
