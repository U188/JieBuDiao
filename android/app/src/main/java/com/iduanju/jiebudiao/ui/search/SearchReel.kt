package com.iduanju.jiebudiao.ui.search

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.data.Catalog
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.detail.detailMarker as searchMarker
import com.iduanju.jiebudiao.ui.home.HomeFmt
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

@Composable
internal fun SearchReel(
    hot: List<HGSeries>,
    slot: Int,
    onSlot: (Int) -> Unit,
    onSearch: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    val colors = IdjThemeColors
    val inset = LocalLayoutMetrics.current.pagePadding
    val backdrop = homeSkin.detailWash
    val marker = searchMarker
    val count = hot.size
    val current = slot.mod(count)
    val target = if (count < 3) current else slot
    val series = hot[current]
    var showRanks by remember { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    var jump by remember { mutableStateOf(false) }
    val position by animateFloatAsState(
        target + drag,
        animationSpec = if (LocalReduceMotion.current || drag != 0f || jump) snap() else tween(280),
        label = "posterFan",
    )
    fun select(index: Int) {
        jump = abs(index - current) > 1
        onSlot(target + index - current)
    }
    fun open() {
        Catalog.rememberPreview(series.seriesId, series.title, series.cover)
        onOpen(series.seriesId)
    }

    Column {
        VideoSectionHeader("热搜榜", marker = marker) {
            Row(Modifier.heightIn(min = 44.dp).pressClick { showRanks = true },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("全部 $count 部", color = colors.secondary, fontSize = 13.sp)
                Icon(Icons.AutoMirrored.Filled.List, null, Modifier.size(17.dp), tint = colors.secondary)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
            val width = (maxWidth * .43f).coerceAtMost(220.dp)
            val step = with(LocalDensity.current) { (width * .70f).toPx() }
            val dragState = rememberDraggableState { delta ->
                val next = drag - delta / step
                drag = if (count == 2) next.coerceIn(-current.toFloat(), 1f - current) else next
            }
            Box(Modifier.widthIn(max = 720.dp).fillMaxWidth().height(width * (4f / 3f) + 44.dp)
                .draggable(dragState, Orientation.Horizontal, enabled = count > 1,
                    onDragStarted = { jump = false },
                    onDragStopped = { velocity ->
                        val shift = (drag - (velocity / step * .06f).coerceIn(-.45f, .45f)).roundToInt()
                        onSlot(if (count == 2) (current + shift).coerceIn(0, 1) else slot + shift)
                        drag = 0f
                    }), contentAlignment = Alignment.Center) {
                BlurredCover(series.cover, Modifier.matchParentSize().drawWithContent {
                    if (backdrop != null) drawRect(backdrop)
                    drawContent()
                    drawRect(Brush.radialGradient(listOf(Color.Transparent, colors.bg), radius = size.height * .63f))
                    drawRect(Brush.verticalGradient(0f to colors.bg, .25f to Color.Transparent, .75f to Color.Transparent, 1f to colors.bg))
                }, alpha = .25f)
                val center = position.roundToInt()
                val sides = ((count - 1) / 2).coerceAtMost(2)
                val slots = if (count <= 2) hot.indices else center - sides..center + sides
                for (page in slots) {
                    val index = page.mod(count)
                    val card = hot[index]
                    val offset = page - position
                    val depth = abs(offset)
                    key(index) {
                        val shape = RoundedCornerShape(15.dp)
                        Box(Modifier.width(width).zIndex(3f - depth)
                            .graphicsLayer {
                                translationX = step * offset
                                translationY = size.height * .06f * depth
                                rotationZ = 11f * offset
                                scaleX = 1f - .135f * depth
                                scaleY = scaleX
                            }
                            .pressClick(label = if (index == current) "查看详情：${card.title}" else "选中：${card.title}") {
                                if (index == current) open() else {
                                    jump = false
                                    onSlot(page)
                                }
                            }
                            .shadow(if (index == current) 9.dp else 5.dp, shape)
                            .background(colors.surface, shape).padding(3.dp)) {
                            EditorialCover(card.cover, Modifier.fillMaxWidth(), aspect = .75f, radius = 12.dp)
                        }
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.CenterHorizontally).padding(horizontal = inset).widthIn(max = 480.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text((current + 1).toString().padStart(2, '0'), color = colors.accent, fontSize = 29.sp,
                fontStyle = FontStyle.Italic, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif,
                modifier = Modifier.drawBehind { drawScribbleEllipse(marker, 1.6.dp.toPx(), inset = 2.dp.toPx()) }
                    .padding(horizontal = 9.dp, vertical = 4.dp))
            Column(Modifier.weight(1f).heightIn(min = 44.dp).pressClick { open() }, verticalArrangement = Arrangement.Center) {
                Text(series.title, color = colors.text, style = IdjType.sectionTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = HomeFmt.meta(series)
                if (meta.isNotBlank()) Text(meta, style = IdjType.meta, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.heightIn(min = 44.dp).pressClick { onSearch(series.title) }, contentAlignment = Alignment.Center) {
                Row(Modifier.background(colors.accent, CircleShape).padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Filled.Search, null, Modifier.size(16.dp), tint = colors.onAccent)
                    Text("搜同名", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.onAccent)
                }
            }
        }
        if (count > 1) RankDial(current, hot, ::select)
    }
    if (showRanks) GlassBottomSheet({ showRanks = false }, title = "热搜榜", doneText = "关闭") {
        val sheet = IdjThemeColors
        LazyColumn(state = rememberLazyListState(initialFirstVisibleItemIndex = current)) {
            itemsIndexed(hot) { index, item ->
                Row(Modifier.fillMaxWidth().pressClick { select(index); showRanks = false }.padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text((index + 1).toString().padStart(2, '0'), color = if (current == index) sheet.accent else sheet.secondary,
                        fontSize = 21.sp, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic)
                    EditorialCover(item.cover, Modifier.width(45.dp), aspect = .75f, radius = 7.dp)
                    Column(Modifier.weight(1f)) {
                        Text(item.title, color = sheet.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(HomeFmt.meta(item), style = IdjType.meta, color = sheet.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (index == current) Icon(Icons.Rounded.Check, "当前选中", tint = sheet.accent)
                }
            }
        }
    }
}

@Composable
private fun RankDial(current: Int, hot: List<HGSeries>, select: (Int) -> Unit) {
    val colors = IdjThemeColors
    val marker = searchMarker
    val last = hot.lastIndex
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = LocalLayoutMetrics.current.pagePadding, vertical = 6.dp),
        contentAlignment = Alignment.Center) {
        val width = maxWidth.coerceAtMost(480.dp)
        val gap = (width - 24.dp) / last
        val labelWidth = with(LocalDensity.current) { 20.sp.toDp() }
        val stride = ceil(labelWidth / gap).toInt().coerceAtLeast(1)
        Box(Modifier.width(width).heightIn(min = 48.dp)) {
            Canvas(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(24.dp)) {
                val step = size.width / last
                val subdivisions = if (step < 18.dp.toPx()) 2 else 4
                for (tick in 0..last * subdivisions) {
                    val major = tick % subdivisions == 0
                    val left = tick * step / subdivisions
                    drawLine(colors.secondary.copy(alpha = if (major) .72f else .36f),
                        Offset(left, (if (major) 10.dp else 16.dp).toPx()), Offset(left, 22.dp.toPx()), 1.dp.toPx())
                }
                val head = Offset(current * step, 7.dp.toPx())
                drawLine(marker, head, head.copy(y = 22.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
                drawCircle(marker, 3.5.dp.toPx(), head)
            }
            for (index in hot.indices) {
                if (index != current && (index % stride != 0 || abs(index - current) < stride)) continue
                Text((index + 1).toString().padStart(2, '0'), color = if (index == current) colors.accent else colors.secondary,
                    fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 25.dp).offset(x = gap * index).width(24.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1)
            }
            Slider(value = current.toFloat(), onValueChange = { select(it.roundToInt()) },
                valueRange = 0f..last.toFloat(), steps = last - 1,
                modifier = Modifier.matchParentSize().semantics { stateDescription = "热搜第 ${current + 1} 名，${hot[current].title}" },
                colors = SliderDefaults.colors(thumbColor = Color.Transparent, activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent))
        }
    }
}
