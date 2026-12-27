package com.iduanju.jiebudiao.ui.category

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.outlined.Camera
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.data.Catalog
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.detail.detailMarker
import com.iduanju.jiebudiao.ui.home.HomeFmt
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.random.Random

@Composable
internal fun CategoryViewfinder(
    items: List<HGSeries>,
    index: Int,
    loading: Boolean,
    onStep: (Int) -> Unit,
    onReset: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val colors = IdjThemeColors
    val series = items.getOrNull(index)
    val count = items.size
    val marker = detailMarker
    var turns by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    fun step(amount: Int) {
        turns += amount.coerceIn(-6, 6)
        onStep(amount)
    }
    fun open() {
        if (series == null) return
        Catalog.rememberPreview(series.seriesId, series.title, series.cover)
        onOpen(series.seriesId)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth
        val wide = width >= 540.dp
        val compact = width < 330.dp
        val lens = if (wide) 224.dp else (width * .515f).coerceAtMost(204.dp)
        if (series != null) {
            AsyncImage(series.cover, null, Modifier.matchParentSize().graphicsLayer { alpha = .2f }, contentScale = ContentScale.Crop)
            val clear = colors.bg.copy(alpha = 0f)
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(colors.bg, clear)))
                .background(Brush.verticalGradient(0f to colors.bg, .35f to clear, .7f to clear, 1f to colors.bg)))
        }
        Row(Modifier.fillMaxWidth().heightIn(min = lens + 22.dp).padding(start = 3.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
            Column(Modifier.weight(1f).padding(end = 6.dp, start = if (wide) width * .08f else 0.dp)) {
                when {
                    series != null -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Icon(Icons.Outlined.Camera, null, Modifier.size(17.dp), tint = colors.accent)
                            Text((index + 1).toString().padStart(2, '0'), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
                            Box(Modifier.size(22.dp, 1.dp).background(colors.accent.copy(alpha = .55f)))
                            Text(count.toString().padStart(2, '0'), fontSize = 12.sp, color = colors.secondary, maxLines = 1)
                        }
                        Column(Modifier.heightIn(min = 48.dp).pressClick { open() }.padding(vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                val titleSize = if (wide) 34 else if (compact) 23 else 27
                                Text(series.title, Modifier.weight(1f, fill = false), color = colors.text, fontSize = titleSize.sp,
                                    lineHeight = (titleSize * 1.26f).sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Icon(Icons.Filled.NorthEast, null, Modifier.size(16.dp), tint = colors.accent)
                            }
                            val info = listOfNotNull(HomeFmt.progress(series), series.tags.firstOrNull()).joinToString(" · ")
                            if (info.isNotBlank()) Text(info, Modifier.padding(top = 4.dp), color = colors.secondary,
                                fontSize = if (compact) 12.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        GlassButton("抽一部", size = ButtonSize.Small, icon = Icons.Rounded.Shuffle,
                            enabled = count > 1, shape = CircleShape) { step(Random.nextInt(1, count)) }
                    }
                    loading -> {
                        SkeletonBlock(Modifier.fillMaxWidth(.65f).height(22.dp), 8.dp)
                        SkeletonBlock(Modifier.padding(top = 12.dp).fillMaxWidth(.85f).height(14.dp), 6.dp)
                    }
                    else -> {
                        Text("暂无匹配", color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("试试减少筛选条件", Modifier.padding(top = 3.dp, bottom = 8.dp), color = colors.secondary, fontSize = 12.sp)
                        GlassButton("重置筛选", size = ButtonSize.Small, shape = CircleShape, onClick = onReset)
                    }
                }
            }
            Box(Modifier.padding(end = if (wide) width * .09f else 0.dp).size(lens)) {
                FilmLens(series, count, index, turns, dragging, ::step, { dragging = it }, ::open)
                if (series != null && count > 1 && !wide) {
                    Canvas(Modifier.align(Alignment.TopEnd).offset(x = 9.dp, y = (-9).dp).size(lens * .42f)) {
                        val unit = size.width / 60f
                        val arrow = Path().apply {
                            moveTo(1f * unit, 3f * unit)
                            quadraticTo(45f * unit, 6f * unit, 56f * unit, 49f * unit)
                            relativeLineTo(-10f * unit, -8f * unit)
                            moveTo(56f * unit, 49f * unit)
                            relativeLineTo(1f * unit, -13f * unit)
                        }
                        drawPath(arrow, marker, style = Stroke(1.7.dp.toPx(), cap = StrokeCap.Round))
                    }
                }
            }
        }
    }
}

@Composable
private fun FilmLens(
    series: HGSeries?, count: Int, index: Int, turns: Int, dragging: Boolean,
    onStep: (Int) -> Unit, onDrag: (Boolean) -> Unit, onOpen: () -> Unit,
) {
    val reduced = LocalReduceMotion.current
    val rotation = animateFloatAsState(turns * 20f, if (dragging || reduced) snap() else tween(300), label = "lensRing")
    val shutter = remember { Animatable(1f) }
    LaunchedEffect(series?.seriesId, reduced) {
        if (series == null || reduced || dragging) shutter.snapTo(1f)
        else {
            shutter.snapTo(0f)
            shutter.animateTo(1f, tween(300))
        }
    }
    val drag = if (count <= 1) Modifier else Modifier.pointerInput(count) {
        val center = Offset(size.width / 2f, size.height / 2f)
        var circular = false
        var remainder = 0f
        try {
            detectDragGestures(
                onDragStart = { start ->
                    circular = (start - center).getDistance() > size.width * .35f
                    remainder = 0f
                    onDrag(true)
                },
                onDragCancel = { onDrag(false) },
                onDragEnd = { onDrag(false) },
            ) { change, delta ->
                change.consume()
                val offset = change.position - center
                val previous = offset - delta
                remainder += if (circular) {
                    val cross = previous.x * offset.y - previous.y * offset.x
                    val dot = previous.x * offset.x + previous.y * offset.y
                    atan2(cross, dot) * 9f / Math.PI.toFloat()
                } else -delta.x * 4f / size.width
                val shift = remainder.roundToInt()
                if (shift != 0) {
                    remainder -= shift
                    onStep(shift)
                }
            }
        } finally { onDrag(false) }
    }
    Box(Modifier.fillMaxSize().shadow(10.dp, CircleShape).then(drag)
        .pressClick(scale = .99f, enabled = series != null, label = series?.let { "${it.title}，第 ${index + 1} 部，查看详情" }, onClick = onOpen)
        .semantics {
            if (count > 1) customActions = listOf(
                CustomAccessibilityAction("上一部") { onStep(-1); true },
                CustomAccessibilityAction("下一部") { onStep(1); true },
            )
        }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.width / 2f
            drawCircle(Brush.linearGradient(listOf(Color.White, Color(0xFFCEDBE2), Color(0xFF8396A1))))
            repeat(150) { tick ->
                rotate(tick * 2.4f) {
                    drawLine(Color(0xFF81939E), Offset(radius, radius * .04f), Offset(radius, radius * .09f), radius * .012f)
                }
            }
            drawCircle(Color.White, radius * .928f)
            drawCircle(Brush.linearGradient(listOf(Color(0xFF506574), Color(0xFF14222D), Color(0xFF385264))), radius * .91f)
            drawCircle(Color(0xFF101D28), radius * .78f)
            drawCircle(Color(0xFF697A84), radius * .76f, style = Stroke(1.dp.toPx()))
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation.value }) {
            val radius = size.width / 2f
            repeat(90) { tick ->
                val major = tick % 5 == 0
                val ink = if (tick % 15 == 0) Color(0xFFF4A276) else Color.White.copy(alpha = if (major) .96f else .6f)
                rotate(tick * 4f) {
                    drawLine(ink, Offset(radius, radius * .13f), Offset(radius, radius * if (major) .22f else .17f), radius * if (major) .018f else .01f)
                }
            }
        }
        Canvas(Modifier.align(Alignment.TopCenter).fillMaxWidth(.06f).fillMaxHeight(.15f)) {
            drawPath(Path().apply {
                moveTo(0f, size.height * .34f)
                lineTo(size.width, size.height * .34f)
                lineTo(center.x, size.height * .7f)
                close()
            }, Color(0xFFF19162))
        }
        Box(Modifier.fillMaxSize(.74f).clip(CircleShape).background(Color(0xFF15232E))) {
            if (series != null) AsyncImage(series.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Canvas(Modifier.fillMaxSize()) {
                val radius = size.width / 2f
                val progress = if (series == null) 0f else shutter.value
                if (series != null) {
                    repeat(4) { corner ->
                        rotate(corner * 90f) {
                            val start = Offset(radius * .43f, radius * .43f)
                            val cornerPath = Path().apply {
                                moveTo(start.x, start.y + radius * .18f)
                                lineTo(start.x, start.y)
                                lineTo(start.x + radius * .18f, start.y)
                            }
                            drawPath(cornerPath, Color.Black.copy(alpha = .2f), style = Stroke(2.dp.toPx()))
                            drawPath(cornerPath, Color.White, style = Stroke(1.2.dp.toPx()))
                        }
                    }
                }
                if (progress < 1f) {
                    val blade = Path().apply {
                        moveTo(radius * .93f, radius * .88f)
                        lineTo(radius * 1.07f, radius * .88f)
                        lineTo(radius * 1.85f, -radius * .4f)
                        lineTo(radius * .15f, -radius * .4f)
                        close()
                    }
                    scale(1f + progress * 8f) {
                        repeat(6) { part ->
                            rotate(part * 60f + progress * 30f) {
                                drawPath(blade, Brush.horizontalGradient(listOf(Color(0xFF1F2D3A), Color(0xFF465B6A))), alpha = 1f - progress)
                            }
                        }
                    }
                }
                drawCircle(Brush.radialGradient(.73f to Color.Transparent, 1f to Color(0x730E2633), radius = radius))
                drawCircle(Brush.linearGradient(0f to Color(0x55FFFFFF), .36f to Color(0x17FFFFFF), .37f to Color.Transparent, 1f to Color.Transparent))
            }
        }
    }
}
