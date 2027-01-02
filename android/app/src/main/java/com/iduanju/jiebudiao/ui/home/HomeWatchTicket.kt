package com.iduanju.jiebudiao.ui.home

import com.iduanju.jiebudiao.ui.theme.LocalHomeWallpaper
import com.iduanju.jiebudiao.ui.theme.wallGlass

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.data.Catalog
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.Routes
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.library.LibrarySources
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin

@Composable
internal fun ContinueRow(list: List<WatchProgress>, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val skin = homeSkin
    val colors = LocalHomeWallpaper.current?.colors ?: skin.base
    val go = LocalNavigate.current
    val state = rememberLazyListState()
    val metrics = LocalLayoutMetrics.current
    val pair = metrics.widthDp.dp - metrics.railStartInset >= 700.dp && list.size > 1
    val stub = when { metrics.widthDp < 356 -> 48.dp; metrics.widthDp >= 550 -> 64.dp; else -> 57.dp }
    val shape = RoundedCornerShape(15.dp)
    val material = if (LocalHomeWallpaper.current != null) Modifier.wallGlass(shape)
        else Modifier.clip(shape).background(skin.ticket).border(.7.dp, colors.cardBorder, shape)
    Box(modifier.fillMaxWidth().then(material)) {
        LazyRow(Modifier.fillMaxWidth().padding(end = stub), state = state,
            flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Start)) {
            itemsIndexed(list, key = { _, record -> record.seriesId }) { index, record ->
                val divider = if (pair && index > 0) Modifier.drawBehind {
                    drawLine(colors.hairline, Offset(0f, 10.dp.toPx()), Offset(0f, size.height - 10.dp.toPx()), 1.dp.toPx())
                } else Modifier
                WatchTicket(record, onOpen, Modifier.fillParentMaxWidth(if (pair) .5f else 1f).then(divider))
            }
        }
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Column(Modifier.width(stub).fillMaxHeight().drawBehind {
                val notch = 6.dp.toPx()
                drawLine(colors.hairline, Offset(0f, notch), Offset(0f, size.height - notch), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
                drawCircle(colors.bg, notch, Offset.Zero)
                drawCircle(colors.bg, notch, Offset(0f, size.height))
            }.pressClick(label = "观看历史") { go("library/history") },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Outlined.History, null, Modifier.size(19.dp), tint = colors.secondary)
                Text("历史", color = colors.secondary, fontSize = 10.5.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun WatchTicket(record: WatchProgress, onOpen: (String) -> Unit, modifier: Modifier) {
    val app = IdjApp.instance
    val skin = homeSkin
    val colors = LocalHomeWallpaper.current?.colors ?: skin.base
    val go = LocalNavigate.current
    val metrics = LocalLayoutMetrics.current
    val compact = metrics.widthDp < 356
    val source = LibrarySources(app)[record.seriesId]
    val live = record.isLive || source.live
    val episode = if (live) record.episodeTitle else "第 ${record.episodeNumber} 集"
    val subtitle = listOf(source.name, episode).filter { it.isNotBlank() }.joinToString(" · ")
    val tag = when { source.unavailable -> "不可用"; live -> "直播"; else -> "续看" }
    var menu by remember { mutableStateOf(false) }
    var ticketOpen by remember { mutableStateOf(false) }
    fun openDetails() {
        if (source.unavailable) go("library/history") else {
            Catalog.rememberPreview(record.seriesId, record.title, record.cover)
            onOpen(record.seriesId)
        }
    }
    Row(modifier.padding(horizontal = if (compact) 9.dp else 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 11.dp)) {
        val width = (metrics.widthDp * .14f).dp.coerceIn(43.dp, 64.dp)
        EditorialCover(record.cover, Modifier.width(width).pressLongClick(label = "查看${record.title}", longLabel = "查看观影票根",
            onLongClick = { ticketOpen = true }, onClick = ::openDetails), aspect = width / 44.dp, radius = 9.dp)
        Column(Modifier.weight(1f).pressLongClick(.98f, label = "${record.title}，$subtitle", longLabel = "删除观看记录",
            onLongClick = { menu = true }, onClick = ::openDetails), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tag, Modifier.videoTag(), fontSize = 11.sp, color = skin.tagInk,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(record.title, color = colors.text, fontSize = 14.sp, lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(subtitle, color = colors.secondary, fontSize = 11.5.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        GlassMenu(menu, { menu = false }) {
            GlassMenuItem("删除观看记录", icon = Icons.Outlined.Delete, destructive = true) {
                menu = false
                app.library.removeProgress(record.seriesId)
            }
        }
        if (!source.unavailable) {
            Box(Modifier.size(44.dp).pressClick(label = "继续播放 ${record.title}，$subtitle") { go(Routes.resume(record)) },
                contentAlignment = Alignment.Center) {
                if (live) Icon(Icons.Outlined.LiveTv, null, Modifier.size(22.dp), tint = colors.accent)
                else {
                    Canvas(Modifier.size(28.dp)) {
                        val stroke = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round)
                        drawCircle(colors.selectionFill, style = stroke)
                        if (record.fraction > 0f) drawArc(colors.accent, -90f, 360f * record.fraction, false, style = stroke)
                    }
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(16.dp), tint = colors.accent)
                }
            }
        }
    }
    if (ticketOpen) TicketDialog(record, subtitle, live) { ticketOpen = false }
}

@Composable
private fun TicketDialog(record: WatchProgress, subtitle: String, live: Boolean, dismiss: () -> Unit) {
    val colors = homeSkin.base
    val checked = !live && record.fraction >= .95f
    val status = when { live -> "现场放映"; checked -> "已检票"; else -> "未检票" }
    val shape = RoundedCornerShape(14.dp)
    GlassDialog(onDismissRequest = dismiss, title = "观影票根", maxWidth = 380.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("观影票根", Modifier.weight(1f), style = IdjType.navigationTitle, color = colors.text)
            GlassTextButton("关闭", onClick = dismiss)
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).clip(shape).background(colors.surface)
            .border(1.dp, colors.cardBorder, shape)) {
            Box(Modifier.fillMaxWidth()) {
                if (record.cover.isNotBlank()) EditorialCover(record.cover, Modifier.fillMaxWidth(), radius = 0.dp)
                if (checked) Spacer(Modifier.align(Alignment.TopEnd).padding(12.dp).size(16.dp)
                    .background(colors.bg, androidx.compose.foundation.shape.CircleShape)
                    .border(1.dp, colors.cardBorder, androidx.compose.foundation.shape.CircleShape))
            }
            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("戒不掉 · 私人放映", color = colors.accent, fontSize = 11.sp, letterSpacing = 2.sp)
                Text(record.title, color = colors.text, style = IdjType.heroTitle)
                Text(subtitle, color = colors.secondary, style = IdjType.meta)
            }
            Canvas(Modifier.fillMaxWidth().height(12.dp)) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                drawLine(colors.hairline, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx(), pathEffect = dash)
                drawCircle(colors.bg, center.y, Offset(0f, center.y))
                drawCircle(colors.bg, center.y, Offset(size.width, center.y))
            }
            Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Text(status, color = colors.accent, style = IdjType.action)
                Canvas(Modifier.weight(1f).height(24.dp)) {
                    val unit = 1.dp.toPx()
                    var left = 0f
                    var stripe = 0
                    while (left + 3 * unit <= size.width) {
                        val width = (1 + stripe % 3) * unit
                        drawLine(colors.text, Offset(left + width / 2, 0f), Offset(left + width / 2, size.height), width)
                        left += width + (2 + stripe % 2) * unit
                        stripe++
                    }
                }
            }
        }
    }
}
