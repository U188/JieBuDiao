package com.iduanju.jiebudiao.music

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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

internal val dailyShape = RoundedCornerShape(23.dp)

@Composable
internal fun dailyPadding() = LocalLayoutMetrics.current.editorialPadding.coerceIn(16.dp, 20.dp)

@Composable
internal fun dailyCoverHeight(width: Dp) = if (LocalLayoutMetrics.current.heightDp <= 440) 128.dp
    else ((width + dailyPadding() * 2) * .51f).coerceIn(182.dp, 230.dp)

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
    val pad = dailyPadding()
    val index = sources.indexOf(source)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = pad - 12.dp)) {
        val compact = maxWidth < 338.dp * LocalDensity.current.fontScale
        val titleWidth = maxWidth - 152.dp
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack, Modifier.size(48.dp)) { Icon(Icons.Filled.ChevronLeft, "返回发现", Modifier.size(26.dp), tint = colors.text) }
            Text(title, Modifier.widthIn(max = titleWidth).semantics { heading() }, style = IdjType.navigationTitle,
                color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.weight(1f).padding(start = 8.dp), contentAlignment = Alignment.CenterEnd) {
                if (sources.isNotEmpty()) {
                    Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).dailySwipe(index >= 0 && sources.size > 1) { step ->
                        onSelect(sources[(index + step + sources.size) % sources.size].id)
                    }.pressClick(label = "切换音源，当前${source?.name ?: "无音源"}", onClick = onPick),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (source != null && !compact) {
                            Box(Modifier.size(36.dp, 28.dp), contentAlignment = Alignment.CenterStart) {
                                for (layer in minOf(2, sources.lastIndex) downTo 0) {
                                    RecordJacket((index + layer) % sources.size, Modifier.offset(x = (13 - 6 * layer).dp)
                                        .rotate(8f - 11f * layer).size(23.dp).border(1.dp, colors.bg, RoundedCornerShape(4.dp)))
                                }
                            }
                        }
                        Text(source?.name ?: "切换音源", style = IdjType.meta, color = colors.secondary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (source != null) IconButton(onRefresh, Modifier.size(48.dp), enabled = !loading) {
                if (loading) GlassSpinner(size = 20.dp, color = colors.accent)
                else Icon(Icons.Filled.Refresh, "刷新曲单", tint = colors.text)
            }
        }
    }
}

@Composable
internal fun MusicM1DailySources(
    sources: List<MusicCatalogSource>, source: MusicCatalogSource?, origin: String?,
    onSelect: (String) -> Unit, onClose: () -> Unit,
) {
    val colors = IdjThemeColors
    val columns = if (LocalDensity.current.fontScale > 1.25f) 2 else 3
    val index = sources.indexOf(source).coerceAtLeast(0)
    val names = remember(sources) { sources.groupingBy { it.name }.eachCount() }
    GlassBottomSheet(onClose, title = "切换音源", doneText = "返回曲单") {
        LazyVerticalGrid(GridCells.Fixed(columns), Modifier.weight(1f, fill = false),
            state = rememberLazyGridState(index / columns * columns), contentPadding = PaddingValues(vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            itemsIndexed(sources, key = { _, entry -> entry.id }) { slot, entry ->
                val active = source == entry
                val note = when {
                    names[entry.name] != 1 -> entry.id
                    active && origin != null -> origin
                    entry.isMusicFree || !IdjApp.instance.plugins.knownCapability(entry.id, "daily") -> "榜单精选"
                    else -> "每日推荐"
                }
                Column(Modifier.selectable(active, role = Role.RadioButton) { onSelect(entry.id) },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    val outline = if (active) Modifier.border(2.dp, colors.accent, RoundedCornerShape(11.dp)) else Modifier
                    RecordJacket(slot, Modifier.widthIn(max = 84.dp).fillMaxWidth().aspectRatio(1f)
                        .offset(y = if (active) (-4).dp else 0.dp).then(outline).padding(4.dp).spreadShadow(RoundedCornerShape(10.dp)))
                    Text(entry.name, Modifier.padding(top = 10.dp), color = if (active) colors.accent else colors.text,
                        style = IdjType.action.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(note, Modifier.padding(top = 4.dp), color = colors.secondary, style = IdjType.meta,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun MusicM1DailyCover(
    song: MusicTrack, date: LocalDate, hook: String?, index: Int, count: Int,
    playing: Boolean, loading: Boolean, onBrowse: (Int) -> Unit, onPlay: () -> Unit,
) {
    val lyric = hook?.takeIf { it.isNotBlank() }
    val credit = if (lyric == null) song.dailyCredit() else listOf(song.title, song.artist).filter { it.isNotBlank() }.joinToString(" · ")
    val day = date.dayOfMonth.toString().padStart(2, '0')
    val weekday = "一二三四五六日"[date.dayOfWeek.value - 1]
    val dateLabel = "${date.monthValue} 月 $day 日 · 星期$weekday"
    val duration = if (LocalReduceMotion.current) 0 else 300
    val short = LocalLayoutMetrics.current.heightDp <= 440
    val rim = Color.White.copy(if (IdjThemeColors.dark) .13f else .35f)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = if (short) 10.dp else 14.dp)
        .spreadShadow(dailyShape, 12.dp, 28.dp, .19f).spreadShadow(dailyShape).clip(dailyShape)
        .background(Brush.linearGradient(listOf(Color(0xFF548095), Color(0xFF223F56))))
        .border(1.dp, rim, dailyShape).dailySwipe(count > 1, onBrowse)) {
        val height = dailyCoverHeight(maxWidth)
        val diameter = (maxWidth * .445f).coerceAtMost(if (short) 145.dp else 222.dp)
        val compact = maxWidth < 314.dp
        val vertical = if (short) 12.dp else if (compact) 16.dp else 18.dp
        Crossfade(song.coverURL, Modifier.matchParentSize(), tween(duration), label = "dailyPhoto") { cover ->
            if (cover.isNotBlank()) AsyncImage(model = cover, imageLoader = DirectMusicCoil.get(LocalContext.current),
                contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0xB3071C30), Color.Transparent)))
            .background(Brush.verticalGradient(.25f to Color.Transparent, 1f to Color(0xC9071A2B))))
        val browse = if (count == 1) Modifier else Modifier.pressClick(
            label = "$dateLabel，第${index + 1}首 ${song.title}，${lyric ?: credit}，查看下一首乐签",
        ) { onBrowse(1) }
        Column(Modifier.fillMaxWidth(.65f).heightIn(min = height).then(browse)
            .padding(start = if (compact) 14.dp else dailyPadding(), top = vertical, bottom = vertical),
            verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Spacer(Modifier.size(18.dp, 1.5.dp).background(Color.White, CircleShape))
                Text(dateLabel, color = Color(0xFFF2F7FC), style = IdjType.meta)
            }
            Column(Modifier.padding(top = if (short) 10.dp else 20.dp)) {
                Crossfade((lyric ?: song.title) to credit, animationSpec = tween(duration), label = "dailyVerse") { (title, byline) ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, color = Color.White, style = IdjType.masthead, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(byline, color = Color(0xFFEAF1F6), style = IdjType.action.copy(fontSize = 13.sp, lineHeight = 18.sp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (count > 1) Row(Modifier.padding(top = if (short) 10.dp else 16.dp).widthIn(max = 156.dp).fillMaxWidth(),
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
    val reduced = LocalReduceMotion.current
    val turn = remember { Animatable(0f) }
    LaunchedEffect(cover, reduced) {
        if (reduced) turn.snapTo(0f) else {
            turn.snapTo(-54f)
            turn.animateTo(0f, tween(320))
        }
    }
    Box(Modifier.offset(x = diameter * .15f).requiredSize(diameter).spreadShadow(CircleShape, 7.dp, 19.dp, .32f),
        contentAlignment = Alignment.Center) {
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
            if (cover.isNotBlank()) YMCoverImage(cover, Modifier.fillMaxSize().graphicsLayer { rotationZ = turn.value }, isCircle = true)
            Spacer(Modifier.matchParentSize().background(Color(0x550A2136)))
            if (loading) GlassSpinner(size = 22.dp, color = Color.White)
            else Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.fillMaxSize(.55f), tint = Color.White)
        }
    }
}
