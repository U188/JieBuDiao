package com.iduanju.jiebudiao.music

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import java.time.LocalDate
import kotlin.math.abs

@Composable
private fun Modifier.dailySwipe(enabled: Boolean, onStep: (Int) -> Unit): Modifier {
    if (!enabled) return this
    val step by rememberUpdatedState(onStep)
    return pointerInput(Unit) {
        var distance = 0f
        detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
            if (abs(distance) >= 32.dp.toPx()) step(if (distance < 0f) 1 else -1)
        }) { change, delta ->
            change.consume()
            distance += delta
        }
    }
}

@Composable
internal fun MusicM1DailyBar(
    title: String, sources: List<MusicCatalogSource>, source: MusicCatalogSource?, loading: Boolean,
    onBack: () -> Unit, onPick: () -> Unit, onSelect: (String) -> Unit, onRefresh: () -> Unit,
) {
    val colors = IdjThemeColors
    val pad = LocalLayoutMetrics.current.editorialPadding
    val index = sources.indexOf(source)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = pad - 13.dp, end = pad - 10.dp)) {
        val compact = maxWidth < 310.dp * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth().heightIn(min = 62.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Filled.ChevronLeft, "返回发现", Modifier.size(26.dp), tint = colors.text) }
            Text(title, Modifier.semantics { heading() }, style = IdjType.heroTitle.copy(fontSize = if (compact) 18.sp else 21.sp),
                color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.weight(1f).padding(start = 6.dp), contentAlignment = Alignment.CenterEnd) {
                if (sources.isNotEmpty()) {
                    Row(Modifier.heightIn(min = 48.dp).dailySwipe(index >= 0 && sources.size > 1) { step ->
                        onSelect(sources[(index + step + sources.size) % sources.size].id)
                    }.pressClick(label = "切换音源，当前${source?.name ?: "无音源"}", onClick = onPick),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (source != null && !compact) {
                            Box(Modifier.size(36.dp, 28.dp), contentAlignment = Alignment.CenterStart) {
                                for (layer in 2 downTo 0) {
                                    DailyJacket((index + layer) % sources.size, Modifier.offset(x = (13 - 6 * layer).dp)
                                        .rotate(8f - 11f * layer).size(23.dp).border(1.dp, colors.bg, RoundedCornerShape(4.dp)))
                                }
                            }
                        }
                        Text(source?.name ?: "切换音源", style = IdjType.action, color = colors.text,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (source != null) IconButton(onRefresh, enabled = !loading) {
                if (loading) GlassSpinner(size = 20.dp, color = colors.accent)
                else Icon(Icons.Filled.Refresh, "刷新曲单", tint = colors.text)
            }
        }
    }
}

@Composable
internal fun MusicM1DailySources(
    sources: List<MusicCatalogSource>, source: MusicCatalogSource?, origin: String?, loading: Boolean,
    onSelect: (String) -> Unit, onRefresh: () -> Unit, onClose: () -> Unit,
) {
    val colors = IdjThemeColors
    val columns = if (LocalDensity.current.fontScale > 1.25f) 2 else 3
    val index = sources.indexOf(source).coerceAtLeast(0)
    val names = remember(sources) { sources.groupingBy { it.name }.eachCount() }
    GlassBottomSheet(onClose, title = "切换音源", doneText = "返回曲单") {
        LazyVerticalGrid(GridCells.Fixed(columns), Modifier.weight(1f, fill = false),
            state = rememberLazyGridState(index / columns * columns), contentPadding = PaddingValues(vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(13.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(sources, key = { _, entry -> entry.id }) { slot, entry ->
                val active = source == entry
                val note = when {
                    names[entry.name] != 1 -> entry.id
                    active && origin != null -> origin
                    entry.isMusicFree || !IdjApp.instance.plugins.hasCapability(entry.id, "daily") -> "榜单精选"
                    else -> "每日推荐"
                }
                Column(Modifier.selectable(active, role = Role.RadioButton) { onSelect(entry.id) },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    val outline = if (active) Modifier.border(2.dp, colors.accent, RoundedCornerShape(11.dp)) else Modifier
                    DailyJacket(slot, Modifier.widthIn(max = 84.dp).fillMaxWidth().aspectRatio(1f)
                        .offset(y = if (active) (-4).dp else 0.dp).then(outline).padding(4.dp))
                    Text(entry.name, Modifier.padding(top = 6.dp), color = if (active) colors.accent else colors.text,
                        style = IdjType.action.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(note, Modifier.padding(top = 4.dp), color = colors.secondary, style = IdjType.meta,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (source != null) GlassMenuItem(if (loading) "正在刷新" else "刷新曲单", icon = Icons.Filled.Refresh, enabled = !loading) {
            onClose()
            onRefresh()
        }
    }
}

private val dailyTones = listOf(Color(0xFF40749A), Color(0xFF427A71), Color(0xFFB26957), Color(0xFF78648E))

@Composable
private fun DailyJacket(index: Int, modifier: Modifier) {
    val tone = dailyTones[index % dailyTones.size]
    Canvas(modifier.clip(RoundedCornerShape(10))) {
        val side = size.minDimension
        val center = Offset(side * .55f, side * .5f)
        drawRect(Brush.linearGradient(listOf(tone.copy(.74f), tone)))
        repeat(10) { ring ->
            drawCircle(Color.White.copy(.3f), side * (.28f + ring * .065f), Offset(side * .82f, side * .92f), style = Stroke(side * .009f))
        }
        drawCircle(Color(0xFF172433), side * .34f, center)
        drawCircle(Color.White, side * .15f, center)
        drawCircle(tone, side * .135f, center)
        drawCircle(Color.White, side * .035f, center)
    }
}

@Composable
internal fun MusicM1DailyCover(
    song: MusicTrack, date: LocalDate, hook: String?, index: Int, count: Int,
    playing: Boolean, loading: Boolean, onBrowse: (Int) -> Unit, onPlay: () -> Unit,
) {
    val lyric = hook?.takeIf { it.isNotBlank() }
    val day = date.dayOfMonth.toString().padStart(2, '0')
    val weekday = "一二三四五六日"[date.dayOfWeek.value - 1]
    val reduced = LocalReduceMotion.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(18.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF548095), Color(0xFF223F56))))
        .dailySwipe(count > 1, onBrowse)) {
        val height = (maxWidth * .52f).coerceIn(166.dp, 221.dp)
        val diameter = (maxWidth * .445f).coerceAtMost(212.dp)
        val compact = maxWidth < 320.dp || LocalDensity.current.fontScale > 1.25f
        Crossfade(song.coverURL, Modifier.matchParentSize(), tween(if (reduced) 0 else 210), label = "dailyPhoto") { cover ->
            if (cover.isNotBlank()) AsyncImage(model = cover, imageLoader = DirectMusicCoil.get(LocalContext.current),
                contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0x99081E33), Color.Transparent)))
            .background(Brush.verticalGradient(.35f to Color.Transparent, 1f to Color(0xC9071A2B))))
        Column(Modifier.fillMaxWidth(.65f).heightIn(min = height)
            .pressClick(enabled = count > 1, label = "第${index + 1}首 ${song.title}，查看下一首乐签") { onBrowse(1) }
            .padding(start = if (compact) 14.dp else 18.dp, top = 15.dp, bottom = 15.dp),
            verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(day, color = Color.White, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium,
                    fontSize = if (compact) 42.sp else 51.sp, lineHeight = if (compact) 46.sp else 55.sp)
                Spacer(Modifier.width(1.dp).height(36.dp).background(Color.White.copy(.6f)))
                Text("${date.monthValue} 月\n星期$weekday", color = Color.White, style = IdjType.action.copy(fontSize = 13.sp))
            }
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (lyric == null) song.dailyCredit() else "今日乐签 · ${song.title}", color = Color.White,
                    style = IdjType.action.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(lyric ?: song.title, color = Color.White, style = IdjType.heroTitle.copy(fontFamily = FontFamily.Serif,
                    fontSize = if (compact) 18.sp else 21.sp, lineHeight = if (compact) 25.sp else 29.sp, fontWeight = FontWeight.Medium),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (count > 1) Row(Modifier.padding(top = 6.dp).widthIn(max = 156.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (count > 16) 2.dp else 4.dp)) {
                    repeat(count) { slot ->
                        val active = slot == index
                        Spacer(Modifier.weight(if (active) 3f else 1f).height(2.dp)
                            .background(Color.White.copy(if (active) 1f else .44f), CircleShape))
                    }
                }
            }
        }
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.fillMaxWidth(.35f).fillMaxHeight().pressClick(enabled = !loading,
                label = (if (playing) "暂停" else "播放") + song.title, onClick = onPlay), contentAlignment = Alignment.Center) {
                DailyRecord(song.coverURL, diameter, playing, loading)
            }
        }
    }
}

@Composable
private fun DailyRecord(cover: String, diameter: Dp, playing: Boolean, loading: Boolean) {
    Box(Modifier.offset(x = diameter * .15f).requiredSize(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            val ink = Color(0xFF101519)
            drawCircle(Brush.sweepGradient(listOf(ink, Color(0xFF293039), ink, ink, Color(0xFF414952), ink, ink, Color(0xFF505964), ink)))
            repeat(13) { ring ->
                drawCircle(Color.White.copy(.13f), radius * (.46f + ring * .04f), style = Stroke(.7.dp.toPx()))
            }
            drawCircle(Color.White.copy(.38f), radius - 3.dp.toPx(), style = Stroke(1.dp.toPx()))
            drawCircle(ink, radius * .46f)
        }
        Box(Modifier.size(diameter * .41f).clip(CircleShape).background(Color(0xFF356785)), contentAlignment = Alignment.Center) {
            if (cover.isNotBlank()) YMCoverImage(cover, Modifier.fillMaxSize(), isCircle = true)
            Spacer(Modifier.matchParentSize().background(Color(0x550A2136)))
            if (loading) GlassSpinner(size = 22.dp, color = Color.White)
            else Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.fillMaxSize(.55f), tint = Color.White)
        }
    }
}
