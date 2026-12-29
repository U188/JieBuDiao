package com.iduanju.jiebudiao.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlin.math.roundToInt

@Composable
internal fun MusicM4Pressing(track: MusicTrack, side: Dp, rear: MusicTrack? = null) {
    val shape = RoundedCornerShape((side * .06f).coerceIn(8.dp, 14.dp))
    val colors = IdjThemeColors
    Box(Modifier.size(side * 1.38f, side)) {
        if (rear != null) YMCoverImage(rear.coverURL, Modifier.size(side * .98f).offset(x = -side * .04f)
            .rotate(-7f).spreadShadow(shape), corner = side * .04f)
        Box(Modifier.align(Alignment.CenterEnd)) {
            YMVinylTurntable(track.coverURL, false, side)
        }
        val jacket = if (side < 100.dp) Modifier.spreadShadow(shape) else Modifier.spreadShadow(shape, 12.dp, 28.dp, .19f)
        Box(Modifier.size(side).then(jacket).clip(shape).background(colors.surface)) {
            YMCoverImage(track.coverURL, Modifier.fillMaxSize(), corner = 0.dp)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent,
                .5f to Color.Transparent, 1f to Color.Black.copy(.74f))))
            Box(Modifier.fillMaxHeight().width(side * .04f).background(Brush.horizontalGradient(listOf(
                Color.Black.copy(.22f), Color.White.copy(.25f), Color.Black.copy(.14f), Color.Transparent))))
            if (side >= 100.dp) Column(Modifier.align(Alignment.BottomStart).padding(side * .08f)) {
                val title = (side.value * .104f).coerceIn(14f, 19f).sp
                Text(track.album.ifBlank { track.title }, fontSize = title, lineHeight = title * 1.3f,
                    letterSpacing = title * .12f, color = Color.White, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (track.artist.isNotBlank() && side >= 120.dp) Text(track.artist, color = Color.White,
                    fontSize = title * .56f, lineHeight = title * .88f, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun MusicM4Spines(songs: List<LibrarySong>, index: Int, compact: Boolean, select: (Int) -> Unit) {
    val colors = IdjThemeColors
    val count = minOf(18, songs.size)
    val position by rememberUpdatedState(index)
    val change by rememberUpdatedState(select)
    var anchor by remember(songs) { mutableStateOf<Int?>(null) }
    val base = anchor ?: index
    val first = (base - count / 2).coerceIn(0, songs.size - count)
    fun locate(fraction: Float): Int {
        val unit = fraction.coerceIn(0f, 1f) * (count + 1.55f)
        val slot = (unit - (base - first)).coerceIn(0f, 1.55f)
        return first + (unit - slot).toInt().coerceIn(0, count - 1)
    }
    val locateNow by rememberUpdatedState(::locate)
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text((index + 1).toString().padStart(2, '0'), style = IdjType.navigationTitle, color = colors.text)
            Text("  /  ${songs.size.toString().padStart(2, '0')}", Modifier.weight(1f), style = IdjType.action, color = colors.secondary)
            IconButton({ select(index - 1) }, enabled = index > 0) {
                Icon(Icons.Filled.ChevronLeft, "上一张", tint = if (index > 0) colors.secondary else colors.tertiary)
            }
            IconButton({ select(index + 1) }, enabled = index < songs.lastIndex) {
                Icon(Icons.Filled.ChevronRight, "下一张", tint = if (index < songs.lastIndex) colors.secondary else colors.tertiary)
            }
        }
        val range = 0f..songs.lastIndex.toFloat()
        Row(Modifier.fillMaxWidth().height(if (compact) 56.dp else 72.dp)
            .progressSemantics(index.toFloat(), range, songs.size - 2)
            .semantics {
                contentDescription = "拨动封套"
                stateDescription = "${index + 1} / ${songs.size}，${songs[index].track.title}，${songs[index].label}"
                setProgress { change(it.roundToInt().coerceIn(songs.indices)); true }
            }
            .pointerInput(songs) { detectTapGestures { change(locateNow(it.x / size.width)) } }
            .pointerInput(songs) {
                detectHorizontalDragGestures(onDragStart = { anchor = position }, onDragEnd = { anchor = null },
                    onDragCancel = { anchor?.let(change); anchor = null }) { event, _ ->
                    event.consume()
                    val next = locateNow(event.position.x / size.width)
                    if (next != position) change(next)
                }
            }, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
            for (slot in first until first + count) {
                val active = slot == index
                val shape = RoundedCornerShape(3.dp)
                Box(Modifier.weight(if (active) 2.55f else 1f).offset(y = if (active) (-8).dp else 0.dp)
                    .fillMaxHeight(.84f).shadow(2.dp, shape).clip(shape)) {
                    YMCoverImage(songs[slot].track.coverURL, Modifier.fillMaxSize(), corner = 0.dp)
                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(
                        Color.White.copy(.21f), Color.Transparent, Color.Black.copy(.2f)))))
                    if (active) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
                        .fillMaxWidth(.42f).height(3.dp).background(Color.White, shape))
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().height(if (compact) 6.dp else 17.dp)) {
            val line = colors.secondary.copy(.42f)
            drawLine(line, Offset(0f, 3.dp.toPx()), Offset(size.width, 3.dp.toPx()), 1.5.dp.toPx())
            if (!compact) {
                val step = 10.dp.toPx()
                repeat((size.width / step).toInt() + 1) { tick ->
                    drawLine(line, Offset(tick * step, 10.dp.toPx()), Offset(tick * step, size.height), .7.dp.toPx())
                }
            }
        }
    }
}
