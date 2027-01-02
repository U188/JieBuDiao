package com.iduanju.jiebudiao.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun MusicM1ChartsBoard(
    chart: MusicChart, side: Dp, selection: Int, saved: Boolean,
    pick: (Int) -> Unit, onOpen: () -> Unit, onSave: () -> Unit,
) {
    val short = LocalLayoutMetrics.current.heightDp < 600
    val player = IdjApp.instance.musicPlayer
    val activeId = player.currentTrack?.id?.takeIf { player.hasActiveSession && player.isPlaying }
    val slots = minOf(chart.tracks.size, 3)
    val rank = selection.takeIf { it < slots } ?: 0
    Column(Modifier.fillMaxWidth().padding(top = if (short) 3.dp else 7.dp, bottom = if (short) 14.dp else 20.dp)) {
        ChartHeading(chart, saved, onOpen, onSave)
        Row(Modifier.fillMaxWidth().padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            ChartPoster(chart, side, rank, slots, pick, onOpen)
            Column(Modifier.weight(1f)) {
                repeat(slots) { index ->
                    val song = chart.tracks[index]
                    ChartChoice(song, index, index == rank, song.id == activeId, maxOf(48.dp, side / slots)) { pick(index) }
                }
            }
        }
    }
    Hairline()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartHeading(chart: MusicChart, saved: Boolean, onOpen: () -> Unit, onSave: () -> Unit) {
    val colors = IdjThemeColors
    val update = chart.updatedLabel.takeIf { it.isNotBlank() }?.let { "$it · " }.orEmpty()
    val action = if (saved) "${chart.name}已存为歌单" else "将${chart.name}全部 ${chart.tracks.size} 首存为歌单"
    val tint = if (saved) colors.secondary else colors.accent
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        FlowRow(Modifier.weight(1f).heightIn(min = 48.dp).semantics { heading() }.pressClick(.985f, onClick = onOpen)
            .padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.Center) {
            WallCaption(chart.name, Modifier.align(Alignment.CenterVertically), role = WallRole.Section, style = IdjType.sectionTitle,
                color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            WallCaption("$update${chart.tracks.size} 首", Modifier.align(Alignment.CenterVertically), color = colors.secondary,
                style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { selected = saved }.pressClick(label = action, onClick = onSave),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(if (saved) Icons.Filled.Check else Icons.Filled.Add, null, Modifier.size(17.dp), tint = tint)
            Text(if (saved) "已存" else "存歌单", color = tint, style = IdjType.action)
        }
    }
}

@Composable
private fun ChartPoster(
    chart: MusicChart, side: Dp, rank: Int, rankCount: Int, pick: (Int) -> Unit, onOpen: () -> Unit,
) {
    val track = chart.tracks.getOrNull(rank)
    val cover = track?.coverURL.orEmpty().ifBlank { chart.coverURLs.firstOrNull().orEmpty() }
    val caption = if (track == null) "暂无第 ${rank + 1} 名" else "第 ${rank + 1} 名 ${track.title}"
    val shape = RoundedCornerShape(13.dp)
    Box(Modifier.size(side).spreadShadow(shape).chartsSwipe(rank, rankCount, pick)) {
        Box(Modifier.matchParentSize().clip(shape).pressClick(.985f, label = "查看${chart.name}，$caption", onClick = onOpen)) {
            SpreadArtwork(cover, Modifier.matchParentSize())
            Canvas(Modifier.matchParentSize()) {
                drawRect(Brush.verticalGradient(.32f to Color(0x120D2432), .76f to Color(0x7A0D2432), 1f to Color(0xBB081823)))
                drawRect(Brush.horizontalGradient(0f to Color(0x40112734), .02f to Color(0x3BFFFFFF),
                    .03f to Color(0x2B0F1E29), .04f to Color.Transparent))
                val center = Offset(size.width * .895f, size.height * .105f)
                repeat(3) { ring ->
                    drawCircle(Color.White.copy(.55f - .08f * ring), size.width * .475f + ring * 7.dp.toPx(), center,
                        style = Stroke(1.dp.toPx()))
                }
            }
            if (track == null) {
                Text(caption, Modifier.align(Alignment.BottomCenter).padding(10.dp), color = Color.White,
                    textAlign = TextAlign.Center, style = IdjType.action.copy(fontWeight = FontWeight.SemiBold))
            } else {
                val number = with(LocalDensity.current) { (side * .30f).toSp() }
                Text("0${rank + 1}", Modifier.align(Alignment.BottomStart).padding(start = side * .09f, bottom = side * .07f),
                    color = Color.White, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Medium,
                    fontSize = number, lineHeight = number, maxLines = 1)
            }
        }
        if (track != null) {
            val player = IdjApp.instance.musicPlayer
            val current = player.hasActiveSession && player.currentTrack?.id == track.id
            val playing = current && player.canPause
            val loading = current && player.isLoading
            val colors = IdjThemeColors
            val ink = if (playing) colors.onAccent else Color(0xFF21394B)
            Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(48.dp)
                .pressClick(enabled = !loading, label = (if (playing) "暂停" else "播放") + track.title) {
                    if (current) player.togglePlayPause() else player.play(track, chart.tracks)
                }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(33.dp).shadow(3.dp, CircleShape).background(if (playing) colors.accent else Color.White),
                    contentAlignment = Alignment.Center) {
                    if (loading) GlassSpinner(size = 17.dp, color = ink)
                    else Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.size(21.dp), tint = ink)
                }
            }
        }
    }
}

@Composable
private fun ChartChoice(
    song: MusicTrack, index: Int, focused: Boolean, playing: Boolean, height: Dp, pick: () -> Unit,
) {
    val colors = IdjThemeColors
    val compact = LocalLayoutMetrics.current.widthDp <= 340 || LocalDensity.current.fontScale > 1.25f
    val wash = if (focused) Modifier.background(Brush.horizontalGradient(listOf(colors.selectionFill, Color.Transparent))) else Modifier
    val weight = if (focused) FontWeight.Bold else FontWeight.Medium
    Row(Modifier.fillMaxWidth().heightIn(min = height).semantics { selected = focused }.then(wash)
        .pressClick(.985f, label = "选看第${index + 1}名 ${song.title} ${song.artist}", onClick = pick)
        .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(3.dp, 28.dp).background(if (focused) colors.accent else Color.Transparent, CircleShape))
        Spacer(Modifier.width(if (compact) 5.dp else 10.dp))
        if (playing) Icon(Icons.Filled.GraphicEq, "正在播放", Modifier.size(20.dp), tint = colors.accent)
        else Text("0${index + 1}", Modifier.widthIn(min = 20.dp), color = if (focused) colors.accent else colors.tertiary,
            fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontWeight = weight, fontSize = 16.sp, maxLines = 1)
        Column(Modifier.weight(1f).padding(start = if (compact) 4.dp else 7.dp)) {
            WallCaption(song.title, role = if (focused) null else WallRole.Title, color = if (focused) colors.accent else colors.text,
                style = MusicType.row.copy(fontWeight = weight),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (song.artist.isNotBlank()) WallCaption(song.artist, Modifier.padding(top = 4.dp), role = if (focused) null else WallRole.Detail, color = colors.secondary,
                style = MusicType.credit, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun MusicM1ChartsPlaceholder(side: Dp) {
    Column(Modifier.fillMaxWidth().padding(vertical = 18.dp)) {
        SkeletonBlock(Modifier.fillMaxWidth(.38f).height(20.dp), 6.dp)
        Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            SkeletonBlock(Modifier.size(side), 11.dp)
            Column(Modifier.weight(1f).padding(start = 18.dp), verticalArrangement = Arrangement.spacedBy(29.dp)) {
                repeat(3) { SkeletonBlock(Modifier.fillMaxWidth(.85f).height(13.dp), 6.dp) }
            }
        }
    }
    Hairline()
}
