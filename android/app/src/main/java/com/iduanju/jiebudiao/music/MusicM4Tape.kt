package com.iduanju.jiebudiao.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun MusicM4Tape(slices: List<LibrarySlice>, selected: LibraryDay?, onSelect: (LibraryDay?) -> Unit) {
    val reduce = LocalReduceMotion.current
    val stackCounts = LocalDensity.current.fontScale > 1.18f || LocalLayoutMetrics.current.widthDp < 350
    val select by rememberUpdatedState(onSelect)
    var drag by remember(slices, selected) { mutableStateOf<Float?>(null) }
    val index = drag?.let { (it * slices.size).toInt() } ?: slices.indexOfFirst { it.day == selected }
    val active = slices.getOrNull(index)
    val song = (active ?: slices.first()).first
    val needle = drag ?: if (active == null) 0f else (index + .5f) / slices.size
    Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 20.dp)
        .spreadShadow(RoundedCornerShape(22.dp), 7.dp, 20.dp, .14f).clip(RoundedCornerShape(22.dp))
        .background(Color(0xFF37546A)).pointerInput(slices, selected) {
            fun preview(position: Float) { drag = (position / size.width).coerceIn(.02f, .98f) }
            detectHorizontalDragGestures(
                onDragStart = { preview(it.x) },
                onHorizontalDrag = { change, _ -> preview(change.position.x) },
                onDragCancel = { drag = null },
                onDragEnd = {
                    val position = drag
                    drag = null
                    if (position != null) select(slices[(position * slices.size).toInt()].day)
                },
            )
        }) {
        if (song.track.coverURL.isNotBlank()) YMCoverImage(song.track.coverURL, Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0xD0071F34), Color.Transparent)))
            .background(Brush.verticalGradient(listOf(Color(0x200C2038), Color(0xEF0A2037)))))
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(if (active == null) "回听磁带" else song.track.title, style = MusicType.section,
                        color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (active != null) Text(listOf(song.stamp, song.track.artist)
                        .filter { it.isNotBlank() }.joinToString(" · "), color = Color.White.copy(alpha = .9f),
                        style = MusicType.credit, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TapeReels(if (reduce) 0f else needle * 360f)
            }
            Canvas(Modifier.fillMaxWidth().height(11.dp)) {
                val white = Color.White.copy(alpha = .6f)
                drawLine(white, Offset.Zero, Offset(size.width, 0f))
                repeat(40) { tick ->
                    val left = size.width * tick / 40f
                    drawLine(white, Offset(left, 0f), Offset(left, 5.dp.toPx()), 1.dp.toPx())
                }
                repeat(slices.size) { cut ->
                    val left = size.width * (cut + .5f) / slices.size
                    drawLine(Color.White, Offset(left, 0f), Offset(left, size.height), 2.dp.toPx())
                }
                if (active != null) drawCircle(Color.White, 5.dp.toPx(), Offset(size.width * needle, size.height * .55f))
            }
            Row(Modifier.fillMaxWidth()) {
                slices.forEach { slice ->
                    val chosen = slice.day == active?.day
                    val first = slice.first.track
                    Column(Modifier.weight(1f).heightIn(min = 48.dp).selectable(chosen, role = Role.Button) {
                        onSelect(if (slice.day == selected) null else slice.day)
                    }.semantics {
                        contentDescription = "${slice.day.label}，${slice.count} 首，最近听到 ${first.title} · ${first.artist}"
                    }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        val title = if (stackCounts) slice.day.label else "${slice.day.label}  ${slice.count}"
                        Text(title, style = IdjType.action, color = Color.White, maxLines = 1,
                            fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium)
                        if (stackCounts) Text(slice.count.toString(), color = Color.White, style = IdjType.meta)
                        Spacer(Modifier.padding(top = 3.dp).size(22.dp, 3.dp)
                            .background(if (chosen) Color.White else Color.Transparent, CircleShape))
                    }
                }
            }
        }
    }
}

@Composable
private fun TapeReels(angle: Float) {
    Canvas(Modifier.size(96.dp, 40.dp).background(Color(0x990A1D2C), CircleShape).padding(4.dp)) {
        val radius = size.height / 2f
        drawLine(Color.White.copy(alpha = .65f), Offset(radius, center.y), Offset(size.width - radius, center.y))
        for (left in listOf(radius, size.width - radius)) {
            val pivot = Offset(left, center.y)
            drawCircle(Color(0xFF102335), radius, pivot)
            drawCircle(Color.White, radius * .84f, pivot, style = Stroke(radius * .22f))
            drawCircle(Color.White, radius * .22f, pivot)
            repeat(6) { tooth ->
                rotate(angle + tooth * 60f, pivot) {
                    drawLine(Color.White, pivot + Offset(radius * .48f, 0f), pivot + Offset(radius * .8f, 0f), radius * .18f)
                }
            }
        }
    }
}
