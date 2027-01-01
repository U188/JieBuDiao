package com.iduanju.jiebudiao.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.mediaSkin
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun HistoryFilmstrip(
    days: List<HistoryDay>,
    active: Int,
    frameWidth: Dp,
    rollHeight: Dp,
    inset: Dp,
    onJump: (Int) -> Unit,
) {
    val film = rememberLazyListState()
    val media = mediaSkin
    val filmEdge = media.historyFrame
    val filmInk = media.base.surface
    val frameShade = remember(media) { Brush.verticalGradient(listOf(Color.Transparent, media.base.bg.copy(.82f))) }
    val previewShade = remember(media) { Brush.verticalGradient(listOf(Color.Transparent, media.base.bg.copy(.93f))) }
    val haptics = rememberHaptics()
    val reduced = LocalReduceMotion.current
    var preview by remember(days) { mutableIntStateOf(-1) }
    var finger by remember { mutableFloatStateOf(0f) }
    val jump by rememberUpdatedState(onJump)
    LaunchedEffect(active, days, frameWidth) {
        val layout = film.layoutInfo
        val frame = layout.visibleItemsInfo.find { it.index == active }
        if (frame == null || frame.offset < layout.viewportStartOffset || frame.offset + frame.size > layout.viewportEndOffset) {
            if (reduced || frame == null) film.scrollToItem(active) else film.animateScrollToItem(active)
        }
    }
    Box(Modifier.fillMaxWidth().height(rollHeight).background(IdjThemeColors.bg).padding(vertical = 4.dp)
        .background(filmInk).pointerInput(days, frameWidth) {
            fun magnify(point: Offset) {
                val layout = film.layoutInfo
                finger = point.x
                val position = point.x + layout.viewportStartOffset
                val nearest = layout.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2f - position) } ?: return
                if (preview != nearest.index) {
                    if (preview < 0) haptics.longPress() else haptics.tick()
                    preview = nearest.index
                }
            }
            detectDragGesturesAfterLongPress(
                onDragStart = ::magnify,
                onDrag = { change, _ -> magnify(change.position) },
                onDragCancel = { preview = -1 },
                onDragEnd = {
                    val destination = preview
                    preview = -1
                    if (destination >= 0) jump(destination)
                },
            )
        }) {
        LazyRow(Modifier.fillMaxSize(), state = film, contentPadding = PaddingValues(horizontal = inset - 2.dp)) {
            itemsIndexed(days, key = { _, day -> day.date?.toEpochDay() ?: Long.MIN_VALUE }) { index, day ->
                val current = index == if (preview >= 0) preview else active
                Box(Modifier.width(frameWidth + 4.dp).fillMaxHeight().semantics { selected = current }
                    .pressClick(.99f, label = "${day.title}，${day.entries.size} 条记录") { onJump(index) }
                    .drawWithContent {
                        drawContent()
                        val color = if (current) filmEdge else media.base.tertiary
                        val step = size.width / 6f
                        val hole = Size(step * .56f, 4.dp.toPx())
                        val gap = 3.dp.toPx()
                        repeat(6) { slot ->
                            val left = step * (slot + .22f)
                            drawRoundRect(color, Offset(left, gap), hole, CornerRadius(1.dp.toPx()))
                            drawRoundRect(color, Offset(left, size.height - gap - hole.height), hole, CornerRadius(1.dp.toPx()))
                        }
                        if (current) {
                            val stroke = 2.dp.toPx()
                            drawRect(color, Offset(stroke / 2, stroke / 2), Size(size.width - stroke, size.height - stroke), style = Stroke(stroke))
                            val edge = 10.dp.toPx()
                            drawRoundRect(color, Offset(stroke, edge), Size(size.width - stroke * 2, size.height - edge * 2),
                                CornerRadius(3.dp.toPx()), style = Stroke(stroke))
                            val pointer = Path().apply {
                                moveTo(center.x - 5.dp.toPx(), edge)
                                lineTo(center.x, edge + 7.dp.toPx())
                                lineTo(center.x + 5.dp.toPx(), edge)
                                close()
                            }
                            drawPath(pointer, color)
                        }
                    }.padding(horizontal = 2.dp, vertical = 10.dp).clip(RoundedCornerShape(3.dp)),
                    contentAlignment = Alignment.BottomCenter) {
                    EditorialCover(day.cover.progress.cover, Modifier.matchParentSize(), placeholder = Icons.Outlined.Movie, radius = 0.dp)
                    Box(Modifier.matchParentSize().background(frameShade))
                    Text(day.frameLabel, Modifier.padding(bottom = 5.dp), color = Color.White, fontSize = 13.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        days.getOrNull(preview)?.let { day ->
            Popup(popupPositionProvider = LoupePosition(finger.roundToInt())) {
                val shape = RoundedCornerShape(15.dp)
                Box(Modifier.size(178.dp, 105.dp).shadow(12.dp, shape).background(IdjThemeColors.surface)
                    .padding(3.dp).clip(RoundedCornerShape(12.dp)), contentAlignment = Alignment.BottomStart) {
                    EditorialCover(day.cover.progress.cover, Modifier.matchParentSize(), placeholder = Icons.Outlined.Movie, radius = 0.dp)
                    Column(Modifier.fillMaxWidth().background(previewShade)
                        .padding(start = 11.dp, end = 11.dp, bottom = 8.dp, top = 24.dp)) {
                        Text("${day.title} · ${day.entries.size} 条", color = Color.White, fontSize = 11.sp, maxLines = 1)
                        Text(day.cover.progress.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private data class LoupePosition(val finger: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val gap = anchorBounds.height / 8
        val left = anchorBounds.left + finger - popupContentSize.width / 2
        val above = anchorBounds.top - popupContentSize.height - gap
        return IntOffset(left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            if (above >= gap) above else anchorBounds.bottom + gap)
    }
}
