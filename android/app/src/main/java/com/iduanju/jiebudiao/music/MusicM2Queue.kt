package com.iduanju.jiebudiao.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.iduanju.jiebudiao.ui.components.DialogAction
import com.iduanju.jiebudiao.ui.components.GlassAlert
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.launch

internal class MusicM2Order(private val tracks: List<MusicTrack>, index: Int, mode: MusicPlayMode) {
    val count = tracks.size
    private val loop = mode == MusicPlayMode.LOOP_ALL
    val now = if (loop && count > 2) 1 else 0
    private val start = (index - now + count) % count
    operator fun get(slot: Int) = tracks[(start + slot) % count]
    fun next(slot: Int) = loop && slot == now + 1
    fun movable(slot: Int) = loop && slot != now && !next(slot)
}

@Composable
internal fun MusicM2Queue(player: MusicPlayerController, onDismiss: () -> Unit) {
    val tracks = player.queue
    val current = tracks.getOrNull(player.currentIndex) ?: return
    val mode = player.playMode
    val order = remember(tracks, player.currentIndex, mode) { MusicM2Order(tracks, player.currentIndex, mode) }
    var picked by remember(order) { mutableStateOf<String?>(null) }
    var removing by remember(order) { mutableStateOf(false) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val colors = IdjThemeColors
    val config = LocalConfiguration.current
    val wide = config.screenWidthDp >= 720 || config.screenWidthDp >= 560 && config.screenHeightDp < 520
    val away by remember(list, order) { derivedStateOf { list.firstVisibleItemIndex > order.now } }
    LaunchedEffect(current.id, mode) { list.scrollToItem(0) }
    fun select(slot: Int) { picked = order[slot].id }
    fun remove(id: String) {
        if (id == player.currentTrack?.id) removing = true else player.removeFromQueue(id)
    }
    fun organize() {
        if (picked != null) {
            picked = null
            return
        }
        val first = list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > 0) 1 else 0
        val slot = maxOf(first, order.now + if (mode == MusicPlayMode.LOOP_ALL) 2 else 1).coerceAtMost(order.count - 1)
        select(slot)
        val info = list.layoutInfo
        if (info.visibleItemsInfo.none { it.index == slot && it.offset + it.size <= info.viewportEndOffset }) {
            scope.launch { list.scrollToItem(slot) }
        }
    }
    val content: @Composable ColumnScope.() -> Unit = {
        BackHandler(picked != null && !removing) { picked = null }
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (away) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable {
                    picked = null
                    scope.launch { list.scrollToItem(0) }
                }, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.MyLocation, null, Modifier.size(18.dp), tint = colors.accent)
                    Text("回到当前", Modifier.padding(start = 5.dp), fontSize = 14.sp, color = colors.accent, maxLines = 1)
                }
            } else {
                Row(Modifier.weight(1f)) {
                    Text("播放队列", Modifier.alignByBaseline().weight(1f, fill = false), color = colors.text, fontSize = 19.sp, lineHeight = 26.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(order.count.toString(), Modifier.alignByBaseline().padding(start = 7.dp), fontSize = 12.sp, color = colors.secondary)
                }
            }
            Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable { player.playMode = mode.next },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Icon(mode.m2Icon, mode.label + "，切换播放模式", Modifier.size(19.dp), tint = colors.secondary)
                if (config.screenWidthDp >= 356 && config.fontScale < 1.4f) {
                    val label = when (mode) {
                        MusicPlayMode.LOOP_ALL -> "循环"
                        MusicPlayMode.LOOP_ONE -> "单曲"
                        MusicPlayMode.SHUFFLE -> "随机"
                    }
                    Text(label, Modifier.padding(start = 5.dp, end = 8.dp), color = colors.secondary, fontSize = 14.sp)
                }
            }
            Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable { organize() }, contentAlignment = Alignment.Center) {
                Text(if (picked == null) "整理" else "完成", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            IconButton(onDismiss) { Icon(Icons.Filled.KeyboardArrowDown, "收起播放队列", tint = colors.secondary) }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list) {
            items(order.count, key = { order[it].id }) { slot ->
                val track = order[slot]
                MusicM2QueueRow(player, order, slot, list, picked == track.id,
                    select = ::select, edit = { picked = if (picked == track.id) null else track.id },
                    move = {
                        player.addToQueueNext(track)
                        picked = null
                        scope.launch { list.scrollToItem(0) }
                    }, remove = { remove(track.id) }, play = {
                        when {
                            picked != null -> select(slot)
                            slot == order.now -> if (player.musicM2Failed(current)) player.play(current) else player.togglePlayPause()
                            else -> {
                                player.play(track)
                                onDismiss()
                            }
                        }
                    })
            }
        }
    }
    if (wide) {
        Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                Spacer(Modifier.matchParentSize().clickable(onClick = onDismiss))
                Column(Modifier.fillMaxHeight().width(minOf(520.dp, config.screenWidthDp.dp * .68f))
                    .background(colors.surface, RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp))
                    .systemBarsPadding().padding(vertical = 12.dp), content = content)
            }
        }
    } else {
        val height = config.screenHeightDp.dp * if (config.screenHeightDp < 570) .95f else .88f
        GlassBottomSheet(onDismiss, Modifier.height(minOf(height, 820.dp)), maxWidth = 570.dp,
            contentPadding = PaddingValues(0.dp), content = content)
    }
    if (removing) {
        val next = tracks[(player.currentIndex + 1) % tracks.size]
        val message = when {
            tracks.size == 1 -> "这是最后一首。移除后将停止播放并关闭队列。"
            player.isPlaying || player.isLoading -> "继续播放《${next.title}》。"
            else -> "切到《${next.title}》并保持暂停。"
        }
        GlassAlert({ removing = false }, title = "移除《${current.title}》？", message = message, actions = listOf(
            DialogAction("取消") { removing = false },
            DialogAction("移除") {
                removing = false
                if (current.id == player.currentTrack?.id) player.removeFromQueue(current.id)
                if (player.queue.isEmpty()) onDismiss()
            },
        ))
    }
}
