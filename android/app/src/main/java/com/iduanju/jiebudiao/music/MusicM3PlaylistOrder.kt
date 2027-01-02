package com.iduanju.jiebudiao.music

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private data class OrderDrag(val from: Int, val to: Int)

@Composable
internal fun M3PlaylistOrder(tracks: List<MusicTrack>, choices: M3PlaylistSelection, close: () -> Unit, listen: () -> Unit) {
    val order = choices.order
    val colors = IdjThemeColors
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var drag by remember(order) { mutableStateOf<OrderDrag?>(null) }
    var dragTop by remember { mutableIntStateOf(0) }
    fun move(from: Int, to: Int) {
        if (choices.order != order) return
        val target = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == to }
        when {
            target == null || target.offset < 0 -> list.requestScrollToItem(to)
            target.offset + target.size > list.layoutInfo.viewportEndOffset ->
                list.requestScrollToItem(to, minOf(0, target.size - list.layoutInfo.viewportEndOffset))
            else -> list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        choices.move(from, to)
    }
    GlassBottomSheet(close, title = "串听顺序 · ${order.size} 首", doneText = "继续选") {
        Box(Modifier.weight(1f, fill = false).heightIn(max = 460.dp).clipToBounds().pointerInput(order) {
            awaitEachGesture {
                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                if (down.position.x > 48.dp.toPx()) return@awaitEachGesture
                val row = list.layoutInfo.visibleItemsInfo.firstOrNull {
                    down.position.y >= it.offset && down.position.y < it.offset + it.size
                } ?: return@awaitEachGesture
                if (order.getOrNull(row.index) != row.key) return@awaitEachGesture
                down.consume()
                val edge = 24.dp.toPx()
                val maxSpeed = 600.dp.toPx()
                val grab = down.position.y - row.offset
                var speed = 0f
                var scroll: Job? = null
                fun updateTarget() {
                    val target = list.layoutInfo.visibleItemsInfo.minByOrNull {
                        abs(it.offset + it.size / 2f - dragTop - row.size / 2f)
                    } ?: return
                    if (order.getOrNull(target.index) == target.key) drag = OrderDrag(row.index, target.index)
                }
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                        if (change.id != down.id || change.isConsumed) break
                        change.consume()
                        if (!change.pressed) {
                            drag?.let { if (it.to != it.from) move(it.from, it.to) }
                            break
                        }
                        val finger = change.position.y
                        dragTop = (finger - grab).roundToInt()
                        updateTarget()
                        speed = maxSpeed * when {
                            finger < edge -> (finger - edge) / edge
                            finger > size.height - edge -> (finger - size.height + edge) / edge
                            else -> 0f
                        }.coerceIn(-1f, 1f)
                        if (speed == 0f) {
                            scroll?.cancel()
                            scroll = null
                        } else if (scroll?.isActive != true) {
                            scroll = scope.launch {
                                list.scroll(MutatePriority.UserInput) {
                                    var previous = withFrameNanos { it }
                                    while (speed != 0f) {
                                        val now = withFrameNanos { it }
                                        val seconds = (now - previous).coerceAtMost(50_000_000L) / 1_000_000_000f
                                        previous = now
                                        if (scrollBy(speed * seconds) == 0f) break
                                        updateTarget()
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    scroll?.cancel()
                    drag = null
                }
            }
        }) {
            LazyColumn(state = list) {
                itemsIndexed(order, key = { _, slot -> slot }) { position, slot ->
                    Box {
                        OrderRow(tracks[slot], position, order.lastIndex, Modifier.alpha(if (drag?.from == position) 0f else 1f),
                            shift = { move(position, position + it) }, remove = {
                                choices.toggle(slot)
                                if (choices.order.isEmpty()) close()
                            })
                        Hairline(Modifier.align(Alignment.BottomStart))
                        val moving = drag
                        if (moving != null && moving.to == position && moving.from != position) {
                            val edge = if (moving.from < position) Alignment.BottomStart else Alignment.TopStart
                            Box(Modifier.align(edge).fillMaxWidth().height(2.dp).background(colors.accent))
                        }
                    }
                }
            }
            drag?.let { moving ->
                OrderRow(tracks[order[moving.from]], moving.from, order.lastIndex,
                    Modifier.offset { IntOffset(0, dragTop) }.shadow(5.dp, RoundedCornerShape(10.dp))
                        .background(colors.surface).clearAndSetSemantics {}, {}, {})
            }
        }
        M3ListenButton("按此顺序播放", Modifier.fillMaxWidth().padding(top = 14.dp), click = listen)
    }
}

@Composable
private fun OrderRow(track: MusicTrack, position: Int, last: Int, modifier: Modifier, shift: (Int) -> Unit, remove: () -> Unit) {
    val colors = IdjThemeColors
    Row(modifier.fillMaxWidth().heightIn(min = 68.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text((position + 1).toString().padStart(2, '0'), color = colors.accent, style = IdjType.action)
            Icon(Icons.Filled.DragHandle, "拖动序号", Modifier.size(18.dp), tint = colors.accent)
        }
        M3PlaylistLabel(track.m3Title, "${track.artist} · ${track.sourceDisplayLabel}", Modifier.weight(1f))
        IconButton({ shift(-1) }, enabled = position > 0) {
            Icon(Icons.Filled.KeyboardArrowUp, "上移，${track.m3Title}", tint = if (position > 0) colors.accent else colors.tertiary)
        }
        IconButton({ shift(1) }, enabled = position < last) {
            Icon(Icons.Filled.KeyboardArrowDown, "下移，${track.m3Title}", tint = if (position < last) colors.accent else colors.tertiary)
        }
        IconButton(remove) { Icon(Icons.Filled.Close, "移除，${track.m3Title}", Modifier.size(20.dp), tint = colors.secondary) }
    }
}
