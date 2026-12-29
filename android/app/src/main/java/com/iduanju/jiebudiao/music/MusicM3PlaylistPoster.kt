package com.iduanju.jiebudiao.music

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlin.math.abs
import kotlin.math.ceil

internal class M3PlaylistSelection {
    var picking by mutableStateOf(false)
    var order by mutableStateOf<List<Int>>(emptyList())
        private set

    fun commit(sequence: List<Int>) {
        order = sequence
        picking = sequence.isNotEmpty()
    }

    fun toggle(index: Int, fromPoster: Boolean = false) {
        order = if (index in order) order - index else order + index
        picking = !fromPoster || order.isNotEmpty()
    }

    fun undo() = commit(order.dropLast(1))
    fun cancel() = commit(emptyList())

    fun move(from: Int, to: Int) {
        order = order.toMutableList().apply { add(to, removeAt(from)) }
    }
}

internal class M3PosterTile(val index: Int, private val corners: List<Offset>) {
    val bounds = Rect(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y })
    val pin = Offset(bounds.center.x, bounds.top + bounds.height * .39f)

    fun contains(point: Offset): Boolean = corners.indices.all { slot ->
        val start = corners[slot]
        val edge = corners[(slot + 1) % corners.size] - start
        edge.x * (point.y - start.y) >= edge.y * (point.x - start.x)
    }

    fun crossed(point: Offset): Boolean = abs(point.x - bounds.center.x) < bounds.width * .34f &&
        abs(point.y - bounds.center.y) < bounds.height * .37f

    val shape = GenericShape { size, _ ->
        corners.forEachIndexed { slot, point ->
            val across = (point.x - bounds.left) / bounds.width * size.width
            val down = (point.y - bounds.top) / bounds.height * size.height
            if (slot == 0) moveTo(across, down) else lineTo(across, down)
        }
        close()
    }
}

internal fun m3PosterTiles(size: Int, group: Int): List<M3PosterTile> {
    val start = group * 6
    val count = minOf(6, size - start)
    fun cuts(columns: Int, inner: Boolean) = when (columns) {
        1 -> listOf(0f, 1f)
        2 -> listOf(0f, if (inner) .46f else .55f, 1f)
        else -> if (inner) listOf(0f, .31f, .63f, 1f) else listOf(0f, .37f, .68f, 1f)
    }
    fun seam(across: Float) = .55f - across * .1f
    return List(count) { slot ->
        val lower = slot >= 3
        val columns = if (lower) count - 3 else minOf(3, count)
        val column = slot % 3
        fun top(across: Float) = Offset(across, if (lower) seam(across) else 0f)
        fun bottom(across: Float) = Offset(across, if (count <= 3 || lower) 1f else seam(across))
        val upper = cuts(columns, lower)
        val under = cuts(columns, !lower)
        M3PosterTile(start + slot, listOf(top(upper[column]), top(upper[column + 1]), bottom(under[column + 1]), bottom(under[column])))
    }
}

internal fun traceM3Posters(tiles: List<M3PosterTile>, from: Offset, to: Offset, order: List<Int>): List<Int> {
    val distance = to - from
    val steps = ceil(distance.getDistance() * 15).toInt().coerceIn(1, 48)
    var result = order
    for (step in 1..steps) {
        val point = from + distance * (step.toFloat() / steps)
        val tile = tiles.firstOrNull { it.crossed(point) } ?: continue
        if (tile.index !in result) result = result + tile.index
    }
    return result
}

internal fun m3Seconds(tracks: List<MusicTrack>, indices: Iterable<Int>): Long? {
    var total = 0L
    for (index in indices) {
        val seconds = tracks[index].duration
        if (seconds <= 0 || !seconds.isFinite()) return null
        total += seconds.toLong()
    }
    return total.takeIf { it > 0 }
}

@Composable
internal fun M3PlaylistPoster(tracks: List<MusicTrack>, group: Int, turn: (Int) -> Unit, choices: M3PlaylistSelection) {
    val tiles = remember(tracks.size, group) { m3PosterTiles(tracks.size, group) }
    val pages = (tracks.size + 5) / 6
    val colors = IdjThemeColors
    var draft by remember(tiles) { mutableStateOf<List<Int>?>(null) }
    var tip by remember(tiles) { mutableStateOf<Offset?>(null) }
    val sequence = draft ?: choices.order
    val positions = remember(tiles, sequence) { tiles.associateWith { sequence.indexOf(it.index) } }
    val marked = positions.values.any { it >= 0 }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth
        val height = if (tiles.size <= 3) (width * .39f).coerceIn(110.dp, 168.dp) else (width * .61f).coerceIn(176.dp, 264.dp)
        Box(Modifier.fillMaxWidth().height(height).spreadShadow(RoundedCornerShape(20.dp), 9.dp, 24.dp, .16f).clip(RoundedCornerShape(20.dp)).pointerInput(tiles, choices) {
            awaitEachGesture {
                val down = awaitFirstDown()
                fun normalized(point: Offset) = Offset(point.x / size.width, point.y / size.height)
                var previous = normalized(down.position)
                val first = tiles.firstOrNull { it.contains(previous) } ?: return@awaitEachGesture
                down.consume()
                var moved = false
                var order = choices.order
                if (first.index !in order) order = order + first.index
                draft = order
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.singleOrNull() ?: break
                        if (change.id != down.id || change.isConsumed) break
                        change.consume()
                        if (!moved && (change.position - down.position).getDistance() >= 7.dp.toPx()) moved = true
                        if (moved) {
                            val next = normalized(change.position)
                            order = traceM3Posters(tiles, previous, next, order)
                            draft = order
                            previous = next
                            tip = change.position
                        }
                        if (!change.pressed) {
                            if (moved) choices.commit(order) else choices.toggle(first.index, fromPoster = true)
                            break
                        }
                    }
                } finally {
                    draft = null
                    tip = null
                }
            }
        }) {
            for ((tile, position) in positions) {
                PosterCover(tracks[tile.index], tile, width, height, marked, position) { choices.toggle(tile.index, fromPoster = true) }
            }
            Canvas(Modifier.matchParentSize()) {
                fun anchor(tile: M3PosterTile) = Offset(size.width * tile.pin.x, size.height * tile.pin.y)
                for ((tile, position) in positions) {
                    if (position < 0) continue
                    val next = if (position == sequence.lastIndex) tip else tiles.firstOrNull { it.index == sequence[position + 1] }?.let(::anchor)
                    if (next != null) drawLine(Color.White, anchor(tile), next, 2.5.dp.toPx())
                }
            }
            for ((tile, position) in positions) if (position >= 0) {
                Box(Modifier.offset(width * tile.pin.x - 17.dp, height * tile.pin.y - 17.dp).size(34.dp)
                    .background(Color.White.copy(.25f), CircleShape).padding(4.dp).background(Color.White, CircleShape)
                    .clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                    Text("${position + 1}", style = IdjType.meta.copy(fontWeight = FontWeight.Bold,
                        fontSize = if (position >= 99) 10.sp else 13.sp), color = Color(0xFF19394C), maxLines = 1)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
        if (LocalDensity.current.fontScale <= 1.2f) Icon(Icons.Filled.Gesture, null, Modifier.padding(end = 6.dp), tint = colors.accent)
        val seconds = remember(sequence) { m3Seconds(tracks, sequence) }
        val hint = when {
            draft != null -> tracks[sequence.last()].let { "${sequence.size} · ${it.title} · ${it.artist}" }
            sequence.isNotEmpty() -> "已选 ${sequence.size} 首" + (seconds?.let { " · ${it / 60}:${(it % 60).toString().padStart(2, '0')}" } ?: "")
            else -> "一笔串听"
        }
        Text(hint, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = IdjType.action,
            color = colors.accent, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (pages > 1) {
            IconButton({ turn(group - 1) }, enabled = group > 0) {
                Icon(Icons.Filled.ChevronLeft, "上一组封面", tint = if (group > 0) colors.accent else colors.tertiary)
            }
            Text("${group + 1} / $pages", color = colors.secondary, style = IdjType.meta)
            IconButton({ turn(group + 1) }, enabled = group + 1 < pages) {
                Icon(Icons.Filled.ChevronRight, "下一组封面", tint = if (group + 1 < pages) colors.accent else colors.tertiary)
            }
        }
    }
    Hairline()
}

@Composable
private fun PosterCover(track: MusicTrack, tile: M3PosterTile, width: Dp, height: Dp, marked: Boolean, position: Int, toggle: () -> Unit) {
    val bounds = tile.bounds
    val side = width * bounds.width
    val tall = height * bounds.height
    val picked = position >= 0
    val scale by animateFloatAsState(if (picked) 1.08f else 1f, tween(if (LocalReduceMotion.current) 0 else 190), label = "posterCover")
    val shadow = Shadow(Color(0x99001331), Offset(0f, 1f), 6f)
    Box(Modifier.offset(width * bounds.left, height * bounds.top).size(side, tall).padding(1.5.dp).clip(tile.shape)
        .background(Color(0xFF142130)).clearAndSetSemantics {
            role = Role.Button
            selected = picked
            contentDescription = "${tile.index + 1}，${track.m3Title}，${track.artist}，${track.album}，${track.sourceDisplayLabel}"
            onClick(if (picked) "移除串听第 ${position + 1} 首" else "选入串听") { toggle(); true }
        }) {
        SpreadArtwork(track.coverURL, Modifier.matchParentSize().graphicsLayer {
            scaleX = scale
            scaleY = scale
            alpha = if (marked && !picked) .58f else 1f
        })
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color(0x73041328), Color.Transparent, Color(0xE6061425)))))
        Text((tile.index + 1).toString().padStart(2, '0'), Modifier.padding(start = side * .15f, top = tall * .08f),
            color = Color.White, style = IdjType.meta.copy(shadow = shadow, fontWeight = FontWeight.SemiBold), maxLines = 1)
        val font = with(LocalDensity.current) { minOf(15.sp.toDp(), width * .049f).toSp() }
        Text(track.title, Modifier.align(Alignment.BottomStart).padding(start = side * .15f, end = side * .12f, bottom = tall * .12f),
            color = Color.White, style = IdjType.action.copy(fontSize = font, lineHeight = font * 1.25f, shadow = shadow,
                fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
