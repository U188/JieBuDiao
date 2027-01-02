package com.iduanju.jiebudiao.ui.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.homeSkin

internal const val LIVE_HEADING = "live-heading"
internal const val LIVE_PICKS = 4
internal const val LIVE_ASPECT = 16f / 9f

internal fun LazyGridScope.liveRooms(
    rooms: List<HGSeries>, category: String, hasDesk: Boolean, list: Boolean, loading: Boolean,
    onPlay: (String) -> Unit, onDetail: (String) -> Unit, onLayout: () -> Unit, onRefresh: () -> Unit,
) {
    val start = if (hasDesk) LIVE_PICKS else 0
    if (rooms.size <= start) return
    item(LIVE_HEADING, span = { GridItemSpan(maxLineSpan) }) {
        val onHeader = !hasDesk && !list && LocalVideoCategoryRow.current != null
        val colors = if (onHeader) homeSkin.headerColors else IdjThemeColors
        VideoSectionHeader(if (hasDesk) "更多现场" else category.ifBlank { "直播间" }, inset = 0.dp,
            marker = if (onHeader) homeSkin.headerMarker else colors.liveDot, colors = colors) {
            GlassTextButton("刷新", icon = Icons.Rounded.Refresh, color = colors.secondary, fontSize = 13.sp,
                enabled = !loading, onClick = onRefresh)
            PlainIconButton(if (list) Icons.Filled.GridView else Icons.AutoMirrored.Filled.List,
                if (list) "切换网格" else "切换列表", tint = colors.secondary, onClick = onLayout)
        }
    }
    items(rooms.size - start, key = { rooms[start + it].seriesId }, contentType = { "live-room" }) { index ->
        val room = rooms[start + index]
        if (list) {
            Row(Modifier.fillMaxWidth().openRoom(room, onPlay, onDetail), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                LiveCover(room, Modifier.fillMaxWidth(.39f)) { RoomBadge(room.subtitle, Modifier.align(Alignment.BottomStart).padding(6.dp)) }
                RoomText(room, category, Modifier.weight(1f))
            }
        } else LiveRoomCard(room, category, onPlay, onDetail, Modifier.fillMaxWidth())
    }
}

@Composable
internal fun LiveRoomCard(
    room: HGSeries, category: String, onPlay: (String) -> Unit, onDetail: (String) -> Unit,
    modifier: Modifier, shelf: Boolean = false,
) {
    Column(modifier.openRoom(room, onPlay, onDetail), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LiveCover(room, Modifier.fillMaxWidth()) {
            val badge = room.subtitle ?: if (shelf) "直播中" else null
            RoomBadge(badge, Modifier.align(Alignment.BottomStart).padding(6.dp), large = shelf)
        }
        RoomText(room, category)
    }
}

@Composable
private fun Modifier.openRoom(room: HGSeries, onPlay: (String) -> Unit, onDetail: (String) -> Unit) =
    pressLongClick(.98f, "进入直播间：${room.title}", "查看详情", { onDetail(room.seriesId) }, { onPlay(room.seriesId) })

@Composable
private fun RoomText(room: HGSeries, category: String, modifier: Modifier = Modifier) {
    val colors = IdjThemeColors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(room.title, color = colors.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val meta = listOfNotNull(room.author, category).filter { it.isNotBlank() }.joinToString(" · ")
        if (meta.isNotEmpty()) Text(meta, color = colors.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LiveCover(room: HGSeries, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.aspectRatio(LIVE_ASPECT).clip(RoundedCornerShape(12.dp))) {
        EditorialCover(room.cover, Modifier.matchParentSize(), placeholder = Icons.Outlined.LiveTv, radius = 0.dp)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(.2f), .34f to Color.Transparent, 1f to Color(0xE0081724))))
        content()
    }
}

@Composable
private fun RoomBadge(remark: String?, modifier: Modifier, large: Boolean = false) {
    if (remark.isNullOrBlank()) return
    val live = remark.startsWith("在线") || remark.startsWith("直播中")
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (live && large) {
            Text("● LIVE", Modifier.background(Color(0xFFD94438), RoundedCornerShape(7.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        } else if (live) Box(Modifier.size(6.dp).background(IdjThemeColors.liveDot, CircleShape))
        if (large) Spacer(Modifier.weight(1f))
        if (!large || remark != "直播中") {
            Text(remark, Modifier.then(if (large) Modifier.widthIn(max = 148.dp).background(Color.Black.copy(.42f), RoundedCornerShape(7.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp) else Modifier), color = Color.White,
                fontWeight = FontWeight.SemiBold, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun LiveSwitchboard(
    rooms: List<HGSeries>, source: String, category: String, onPlay: (String) -> Unit,
    onDetail: (String) -> Unit, modifier: Modifier = Modifier,
) {
    val colors = IdjThemeColors
    val haptics = rememberHaptics()
    val reduced = LocalReduceMotion.current
    var focus by rememberSaveable(rooms.first().seriesId) { mutableIntStateOf(0) }
    var split by rememberSaveable(rooms.first().seriesId) { mutableStateOf(false) }
    fun select(index: Int) {
        if (index != focus || split) haptics.tick()
        focus = index
        split = false
    }
    val shape = RoundedCornerShape(22.dp)
    Column(modifier.fillMaxWidth().wrapContentWidth().widthIn(max = 630.dp).fillMaxWidth()
        .shadow(5.dp, shape).background(colors.surface, shape).border(1.dp, colors.hairline, shape)
        .padding(5.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(LIVE_ASPECT).clip(RoundedCornerShape(17.dp))) {
            if (split) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(2) { row ->
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            repeat(2) { column ->
                                val index = row * 2 + column
                                val room = rooms[index]
                                LiveCover(room, Modifier.weight(1f).fillMaxHeight().pressClick(label = "放大：${room.title}") { select(index) }) {
                                    Text("0${index + 1}", Modifier.padding(7.dp).background(Color.Black.copy(.5f), RoundedCornerShape(5.dp))
                                        .padding(horizontal = 6.dp, vertical = 2.dp), fontFamily = FontFamily.Monospace, color = Color.White, fontSize = 11.sp)
                                    Text(room.title, Modifier.align(Alignment.BottomStart).padding(7.dp), color = Color.White,
                                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            } else Crossfade(rooms[focus], animationSpec = tween(if (reduced) 0 else 170), label = "liveRoom") { room ->
                LiveCover(room, Modifier.fillMaxSize().openRoom(room, onPlay, onDetail)) {
                    RoomBadge(room.subtitle, Modifier.fillMaxWidth().padding(12.dp), large = true)
                    Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(room.title, color = Color.White, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(room.author, category, source).filter { it.isNotBlank() }.joinToString(" · "),
                                color = Color.White.copy(.92f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(40.dp).background(Color.White.copy(.18f), CircleShape)
                            .border(1.dp, Color.White.copy(.55f), CircleShape).padding(8.dp), tint = Color.White)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp).padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.weight(1f).pointerInput(rooms.first().seriesId) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    select((change.position.x * rooms.size / size.width).toInt().coerceIn(rooms.indices))
                }
            }, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                rooms.forEachIndexed { index, room ->
                    val active = !split && focus == index
                    val label = room.author?.takeIf { it.isNotBlank() } ?: room.title
                    val keyShape = RoundedCornerShape(10.dp)
                    Column(Modifier.weight(1f).heightIn(min = 49.dp).semantics { selected = active }
                        .pressClick(label = "切到 $label") { select(index) }
                        .offset(y = if (active) 2.dp else 0.dp).shadow(if (active) 0.dp else 2.dp, keyShape)
                        .background(if (active) colors.selectionFill else colors.surface, keyShape)
                        .border(1.dp, if (active) colors.accentLine else colors.hairline, keyShape).padding(3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.size(11.dp, 4.dp).background(if (active) colors.liveDot else colors.hairline, CircleShape))
                            Text("0${index + 1}", color = colors.secondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 1)
                        }
                        Text(label, fontSize = 12.sp, color = if (active) colors.accent else colors.text,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            val ink = if (split) colors.onAccent else colors.accent
            Column(Modifier.width(48.dp).heightIn(min = 49.dp).clip(RoundedCornerShape(10.dp))
                .background(if (split) colors.accent else colors.selectionFill).pressClick {
                    split = !split
                    haptics.toggle(split)
                }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(if (split) Icons.Outlined.LiveTv else Icons.Filled.GridView, null, Modifier.size(17.dp), tint = ink)
                Text(if (split) "单屏" else "四格", fontSize = 11.sp, color = ink, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
