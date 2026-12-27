package com.iduanju.jiebudiao.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.detail.clockText
import com.iduanju.jiebudiao.ui.detail.detailMarker
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

private val WatchProgress.positionText: String
    get() = if (seconds > 0 && !isLive) clockText(seconds).padStart(if (seconds >= 3600) 8 else 5, '0') else ""

private val WatchProgress.episodeText: String
    get() = if (isLive) episodeTitle.ifBlank { "直播" } else "第 $episodeNumber 集"

@Composable
private fun HistoryPlay(progress: WatchProgress, hero: Boolean, onPlay: () -> Unit) {
    val colors = IdjThemeColors
    val ink = if (hero) colors.onAccent else colors.accent
    val label = when {
        progress.isLive -> "进入频道"
        progress.positionText.isEmpty() -> "播放"
        else -> "续看 ${progress.positionText}"
    }
    val size = if (hero) 24.dp else 36.dp
    val action = Modifier.pressClick(label = "${progress.title}，${progress.episodeText}，$label", onClick = onPlay)
    Row(
        if (hero) action.clip(CircleShape).background(colors.accent).heightIn(min = 44.dp)
            .padding(start = 11.dp, end = 15.dp, top = 5.dp, bottom = 5.dp) else action.size(44.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (progress.isLive) {
            Icon(Icons.Outlined.LiveTv, null, Modifier.size(24.dp), tint = ink)
        } else {
            Box(Modifier.size(size).background(if (hero) Color.Transparent else colors.surface, CircleShape),
                contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().padding(1.5.dp)) {
                    val stroke = Stroke((if (hero) 1.7.dp else 2.4.dp).toPx(), cap = StrokeCap.Round)
                    drawCircle(ink.copy(alpha = if (hero) .32f else .18f), style = stroke)
                    if (progress.fraction > 0f) drawArc(ink, -90f, progress.fraction * 360f, false, style = stroke)
                }
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(if (hero) 16.dp else 20.dp), tint = ink)
            }
        }
        if (hero) Text(label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
internal fun HistorySpotlight(
    entry: HistoryEntry,
    day: String,
    inset: Dp,
    onOpenDetail: (String) -> Unit,
    onPlay: (WatchProgress) -> Unit,
    onSelect: () -> Unit,
) {
    val colors = IdjThemeColors
    val progress = entry.progress
    val longTitle = progress.title.length > 5
    BoxWithConstraints(Modifier.fillMaxWidth().pressLongClick(.99f, longLabel = "选择记录", onLongClick = onSelect) {
        onOpenDetail(entry.id)
    }) {
        val width = maxWidth
        val titleSize = if (longTitle) (width.value * .06f).coerceIn(21f, 32f) else (width.value * .09f).coerceIn(32f, 46f)
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            EditorialCover(progress.cover, Modifier.width((width * .78f).coerceAtMost(640.dp)).fillMaxHeight()
                .continuitySharedElement("poster-${entry.id}")
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.horizontalGradient(0f to colors.bg, .24f to colors.bg.copy(alpha = .9f),
                        .56f to colors.bg.copy(alpha = if (longTitle) .6f else 0f), .76f to colors.bg.copy(alpha = 0f)))
                    drawRect(Brush.verticalGradient(0f to colors.bg, .2f to colors.bg.copy(alpha = 0f),
                        .82f to colors.bg.copy(alpha = 0f), 1f to colors.bg))
                    if (colors.dark) drawRect(colors.bg.copy(alpha = .22f))
                }, placeholder = Icons.Outlined.Movie, focus = Alignment.TopCenter, radius = 0.dp)
        }
        Column(Modifier.fillMaxWidth().heightIn(min = (width * .55f).coerceIn(180.dp, 284.dp))
            .padding(horizontal = inset, vertical = 12.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.FastRewind, null, Modifier.size(17.dp), tint = detailMarker)
                Text("$day ${entry.time}", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(8.dp))
            Text(progress.title, Modifier.fillMaxWidth(.57f), color = colors.text, fontSize = titleSize.sp,
                lineHeight = (titleSize * 1.2f).sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text("${entry.source.name} · ${progress.episodeText}", Modifier.fillMaxWidth(.57f), color = colors.secondary,
                fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            HistoryPlay(progress, true) { onPlay(progress) }
        }
    }
}

@Composable
internal fun HistoryRecordRow(
    entry: HistoryEntry,
    narrow: Boolean,
    paired: Boolean,
    previous: Boolean,
    next: Boolean,
    editing: Boolean,
    checked: Boolean,
    modifier: Modifier,
    onOpen: () -> Unit,
    onSelect: () -> Unit,
    onPlay: () -> Unit,
) {
    val colors = IdjThemeColors
    val progress = entry.progress
    val gap = if (narrow) 8.dp else 12.dp
    val stamp = when {
        progress.isLive -> progress.resumeLabel
        progress.positionText.isEmpty() -> progress.episodeText
        else -> "${progress.episodeText} · ${progress.positionText}"
    }
    val interaction = if (editing) Modifier.semantics { selected = checked }.pressClick(onClick = onOpen)
    else Modifier.pressLongClick(.98f, longLabel = "选择记录", onLongClick = onSelect, onClick = onOpen)
    val timeWidth = if (paired && narrow) 37.dp else if (narrow) 44.dp else 49.dp
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).then(interaction).drawBehind {
            if (!paired && entry.time.isNotEmpty()) {
                val axis = (timeWidth - 3.5.dp).toPx()
                val start = if (previous) 0f else center.y
                val end = if (next) size.height else center.y
                drawLine(colors.accentLine, Offset(axis, start), Offset(axis, end), 1.3.dp.toPx())
                drawCircle(colors.bg, 7.dp.toPx(), Offset(axis, center.y))
                drawCircle(colors.accent, 3.5.dp.toPx(), Offset(axis, center.y))
            }
        }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
            if (entry.time.isNotEmpty()) Text(entry.time, Modifier.width(timeWidth), color = colors.secondary,
                fontSize = if (narrow) 11.sp else 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            EditorialCover(progress.cover, Modifier.padding(vertical = 9.dp).width(if (narrow) 53.dp else 62.dp)
                .continuitySharedElement("poster-${entry.id}"), aspect = .8f, placeholder = Icons.Outlined.Movie, radius = 9.dp)
            Column(Modifier.weight(1f).padding(vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(progress.title, color = colors.text, fontSize = if (narrow) 16.sp else 17.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(entry.source.name, color = colors.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(stamp, color = colors.accent, fontSize = if (narrow) 12.sp else 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = if (progress.isLive) 1 else 2, overflow = TextOverflow.Ellipsis)
            }
            if (editing) Box(Modifier.padding(end = 6.dp).size(22.dp).clip(CircleShape)
                .then(if (checked) Modifier.background(colors.accent) else Modifier.border(1.5.dp, colors.secondary, CircleShape)),
                contentAlignment = Alignment.Center) {
                if (checked) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = colors.onAccent)
            }
        }
        if (!editing) HistoryPlay(progress, false, onPlay)
    }
}

@Composable
internal fun HistoryDateHeading(day: HistoryDay, inset: Dp, trailing: @Composable () -> Unit) {
    val colors = IdjThemeColors
    val marker = detailMarker
    Row(Modifier.fillMaxWidth().padding(horizontal = inset).padding(top = 8.dp).heightIn(min = 50.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(day.title, Modifier.semantics { heading() }.drawBehind {
            val line = Path().apply {
                moveTo(0f, size.height + 1.dp.toPx())
                quadraticTo(size.width * .33f, size.height - 3.dp.toPx(), size.width, size.height)
                quadraticTo(size.width * .55f, size.height, size.width * .26f, size.height + 3.dp.toPx())
            }
            drawPath(line, marker, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
        }, color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        Text(day.note, Modifier.weight(1f), color = colors.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

@Composable
internal fun HistorySourceButton(source: HistorySource?, onClick: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.widthIn(max = 136.dp).heightIn(min = 44.dp).pressClick(label = "筛选片源", onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(source?.name ?: "全部片源", Modifier.weight(1f, fill = false), color = colors.accent, fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(16.dp), tint = colors.accent)
    }
}

@Composable
internal fun HistoryEmpty(empty: Boolean, source: String?, onClick: () -> Unit) {
    val colors = IdjThemeColors
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(if (empty) Icons.Outlined.Movie else Icons.Rounded.Search, null, Modifier.size(54.dp).rotate(-9f), tint = colors.accent)
        Text(if (empty) "还没有观看记录" else "没有匹配的记录", color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(when {
            empty -> "看过的影片会按最近观看时间排在这里。"
            source != null -> "正在筛选：$source"
            else -> "试试其他片名、频道或片源。"
        }, color = colors.secondary, fontSize = 13.sp)
        GlassButton(if (empty) "去首页看看" else "查看全部记录", shape = CircleShape, onClick = onClick)
    }
}
