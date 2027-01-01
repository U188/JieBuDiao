package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlin.math.abs

@Composable
internal fun MusicM2QueueRow(
    player: MusicPlayerController, order: MusicM2Order, slot: Int, list: LazyListState, picked: Boolean,
    select: (Int) -> Unit, edit: () -> Unit, move: () -> Unit, remove: () -> Unit, play: () -> Unit,
) {
    val colors = IdjThemeColors
    val track = order[slot]
    val current = slot == order.now
    val before = slot < order.now
    val failed = current && player.musicM2Failed(track)
    val loading = current && player.isLoading
    val factor = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val window = current && !picked
    val narrow = LocalConfiguration.current.screenWidthDp < 356 || factor > 1.3f
    val stripWidth = if (!window) 50.dp else if (narrow) 76.dp else 92.dp
    val stackActions = picked && order.movable(slot) && narrow
    val height = when {
        stackActions -> maxOf(96.dp, 58.dp * factor)
        current -> maxOf(86.dp, 70.dp * factor)
        before -> 52.dp * factor
        else -> maxOf(64.dp, 58.dp * factor)
    }
    var offset by remember(order) { mutableFloatStateOf(0f) }
    val startOnStrip = rememberUpdatedState(stripWidth + 18.dp)
    val gesture = Modifier.pointerInput(order, slot) {
        val threshold = 72.dp.toPx()
        val limit = 105.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val strip = down.position.x <= startOnStrip.value.toPx()
            var locked = false
            var vertical = false
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed) break
                    val delta = change.position - down.position
                    if (!locked) {
                        if (!change.pressed) break
                        if (delta.getDistance() < viewConfiguration.touchSlop) continue
                        vertical = abs(delta.y) > abs(delta.x)
                        if (vertical && !strip) break
                        locked = true
                    }
                    change.consume()
                    if (vertical) {
                        val items = list.layoutInfo.visibleItemsInfo
                        val top = items.firstOrNull { it.index == slot }?.offset ?: break
                        val point = top + change.position.y
                        items.firstOrNull { point >= it.offset && point < it.offset + it.size && it.index < order.count }
                            ?.let { select(it.index) }
                    } else {
                        offset = delta.x.coerceIn(-limit, if (order.movable(slot)) limit else 0f)
                        if (!change.pressed && player.queue.getOrNull(player.currentIndex)?.id == order[order.now].id) {
                            if (offset < -threshold) remove() else if (offset > threshold) move()
                        }
                    }
                    if (!change.pressed) break
                }
            } finally {
                offset = 0f
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(height).clipToBounds().then(gesture)) {
        val action by remember(order) { derivedStateOf { offset.compareTo(0f) } }
        if (action != 0) {
            Box(Modifier.matchParentSize().background(if (action < 0) colors.danger else colors.accent)
                .padding(horizontal = 14.dp), contentAlignment = if (action < 0) Alignment.CenterEnd else Alignment.CenterStart) {
                Text(if (action < 0) "移除" else "下一首", color = if (action < 0) colors.bg else colors.onAccent, fontSize = 14.sp)
            }
        }
        val fill = when {
            picked -> Modifier.background(colors.selectionFill)
            current -> Modifier.background(Brush.horizontalGradient(listOf(colors.selectionFill, Color.Transparent)))
            else -> Modifier
        }
        Row(Modifier.fillMaxSize().graphicsLayer { translationX = offset }.background(colors.surface).then(fill)
            .padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(stripWidth).fillMaxHeight().clickable(onClickLabel = "整理${track.title}", onClick = edit)
                .padding(vertical = if (window) 6.dp else 1.dp)) {
                if (window) MusicM2WindowArt(track, Modifier.fillMaxSize().clip(MusicM2Window))
                else YMCoverImage(track.coverURL, Modifier.fillMaxSize(), corner = 10.dp)
            }
            Row(Modifier.weight(1f).fillMaxHeight().semantics {
                if (current) stateDescription = "当前曲目" else if (before) stateDescription = "上一首"
            }.clickable(enabled = !loading, onClick = play).padding(start = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val ink = if (current || picked) colors.accent else if (before) colors.secondary else colors.text
                    Text(track.title, color = ink, fontSize = if (window) 20.sp else 16.sp, lineHeight = if (window) 28.sp else 22.sp,
                        fontWeight = if (current || picked) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (failed) "播放失败" else if (loading) "加载中" else track.artist, fontSize = 13.sp, lineHeight = 18.sp,
                        color = if (failed) colors.danger else colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (window) {
                    Box(Modifier.size(44.dp).background(colors.accent, CircleShape), contentAlignment = Alignment.Center) {
                        if (loading) CircularProgressIndicator(Modifier.size(21.dp), color = colors.onAccent, strokeWidth = 2.dp)
                        else {
                            val (icon, label) = when {
                                failed -> Icons.Filled.Refresh to "重试播放"
                                player.canPause -> Icons.Filled.Pause to "暂停"
                                else -> Icons.Filled.PlayArrow to "继续播放"
                            }
                            Icon(icon, label, tint = colors.onAccent)
                        }
                    }
                } else if (!picked && order.next(slot)) Text("下一首", fontSize = 13.sp, color = colors.accent)
                else if (!picked && track.duration > 0) Text(fmtSec(track.duration), fontSize = 12.sp, color = colors.secondary)
            }
            if (stackActions) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    QueueAction("下一首播", colors.accent, move)
                    QueueAction("移除", colors.danger, remove)
                }
            } else if (picked) {
                if (order.movable(slot)) QueueAction("下一首播", colors.accent, move)
                QueueAction("移除", colors.danger, remove)
            }
        }
    }
}

@Composable
private fun QueueAction(label: String, color: Color, action: () -> Unit) {
    Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable(onClick = action).padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center) {
        Text(label, fontSize = 14.sp, color = color, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
