package com.iduanju.jiebudiao.audiobook

import com.iduanju.jiebudiao.ui.components.WallCaption
import com.iduanju.jiebudiao.ui.theme.WallRole

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.core.plugin.AudiobookDirectory
import com.iduanju.jiebudiao.core.plugin.AudiobookProgress
import com.iduanju.jiebudiao.music.M3ListenButton
import com.iduanju.jiebudiao.novel.NovelPoster
import com.iduanju.jiebudiao.ui.components.GlassProgressBar
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.components.ribbonPath
import com.iduanju.jiebudiao.ui.theme.IdjColors
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

private val jacketShape = RoundedCornerShape(4.dp, 7.dp, 7.dp, 4.dp)
private val coverShadow: Shadow @Composable get() = Shadow(8.dp,
    if (IdjThemeColors.dark) Color(0x47081522) else Color(0x1C173950), offset = DpOffset(0.dp, 3.dp))
private val leadShadow: Shadow @Composable get() = Shadow(26.dp,
    if (IdjThemeColors.dark) Color(0x73071725) else Color(0x30112D47), offset = DpOffset(0.dp, 12.dp))
internal val audiobookPanelShadow: Shadow @Composable get() = Shadow(18.dp,
    if (IdjThemeColors.dark) Color(0x4D091623) else Color(0x1F143753), offset = DpOffset(0.dp, 7.dp))

internal val audiobookHeading = IdjType.sectionTitle.copy(fontWeight = FontWeight.Bold)
internal val audiobookListTitle = IdjType.category.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
internal val audiobookByline = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 18.sp)

internal class AudiobookLayout(val width: Dp, height: Dp, scale: Float) {
    val compact = width <= 350.dp || width <= 336.dp * scale
    val compactReaders = width <= 336.dp * scale
    val textOnlyReaders = width <= 272.dp * scale
    val narrow = width <= 288.dp * scale
    val short = height <= 680.dp
    val gap = (width * .05f).coerceIn(16.dp, 20.dp)
    val deskCover = minOf(width * (if (width <= 341.dp) .35f else .375f), 173.dp)
    val featuredCover = (width * .26f).coerceIn(84.dp, 112.dp)
    val gridColumns = if (narrow) 2 else 3
}

@Composable
internal fun audiobookLayout(): AudiobookLayout {
    val layout = LocalLayoutMetrics.current
    return AudiobookLayout(layout.widthDp.coerceAtMost(520).dp, layout.heightDp.dp, LocalDensity.current.fontScale)
}

internal fun Audiobook.narratorCredit() = when {
    narrator.isBlank() -> author
    narrator.endsWith("演播") -> narrator
    else -> "$narrator 演播"
}

@Composable
internal fun AudiobookJacket(
    book: Audiobook, modifier: Modifier, featured: Boolean = false, thumb: Dp? = null,
    soundscape: Boolean = false,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val pages = if (!featured) Modifier else Modifier.dropShadow(jacketShape, leadShadow).drawBehind {
        val radius = CornerRadius(6.dp.toPx())
        drawRoundRect(Color(0xFF718599), Offset(0f, 5.dp.toPx()), size, radius)
        drawRoundRect(Color(0xFFE6E9EE), Offset(0f, 4.dp.toPx()), size, radius)
        drawRoundRect(Color(0xFF8497A6), Offset(0f, 3.dp.toPx()), size, radius)
        drawRoundRect(Color(0xFFF7F8F9), Offset(0f, 2.dp.toPx()), size, radius)
    }
    val edge = if (IdjThemeColors.dark) Modifier.border(1.dp, Color(0x21FFFFFF), jacketShape) else Modifier
    Box(modifier.aspectRatio(.73f).then(pages).dropShadow(jacketShape, coverShadow).clip(jacketShape).then(edge)) {
        if (thumb != null && book.cover.isBlank()) {
            val colors = IdjThemeColors
            Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.matchParentSize().background(colors.selectionFill)
                .wrapContentSize().size(thumb * .4f), tint = colors.accent)
        } else NovelPoster(book.asNovelCard(), Modifier.matchParentSize(), corner = 4.dp, thumb = thumb)
        if (soundscape) JacketSoundscape(book, Modifier.matchParentSize())
        overlay()
    }
}

@Composable
private fun JacketSoundscape(book: Audiobook, modifier: Modifier) {
    val player = IdjApp.instance.audiobookPlayer
    val minutes = player.sleepPresetMinutes?.takeIf { player.book?.key == book.key }
    val reduced = LocalReduceMotion.current
    if (minutes != null) Spacer(modifier.drawWithCache {
        val night = Brush.verticalGradient(listOf(Color(0x9E0C1C35), Color(0x22152540), Color(0x661E2642)))
        val hills = Path().apply {
            moveTo(0f, size.height * .89f)
            lineTo(size.width * .32f, size.height * .8f)
            lineTo(size.width * .55f, size.height * .85f)
            lineTo(size.width * .83f, size.height * .73f)
            lineTo(size.width, size.height * .8f)
            lineTo(size.width, size.height); lineTo(0f, size.height); close()
        }
        onDrawBehind {
            val elapsed = when {
                reduced -> 0f
                minutes > 0 -> 1f - (player.sleepRemainingSec ?: minutes * 60) / (minutes * 60f)
                player.durationMs > 0 -> player.positionMs.toFloat() / player.durationMs
                else -> 0f
            }
            drawRect(night)
            drawCircle(Color(0xFFFFF4C7), size.width * .11f,
                Offset(size.width * .74f, size.height * (.24f + .64f * elapsed.coerceIn(0f, 1f))))
            drawPath(hills, Color(0xFF223853))
        }
    })
    if (book.narrator.isNotBlank()) Spacer(modifier.drawWithCache {
        val seed = book.narrator.hashCode() and 0xffff
        val line = size.width * .0095f
        val wave = Path().apply {
            repeat(51) { bar ->
                val level = kotlin.math.sin((bar + seed) * .27f) * kotlin.math.cos(bar * .7f + seed)
                val height = size.height * (.007f + kotlin.math.abs(level) * .057f)
                val left = size.width * (.06f + .88f * (bar + .5f) / 51f)
                moveTo(left, size.height * .86f - height)
                lineTo(left, size.height * .86f + height)
            }
        }
        val shadow = Stroke(line * 1.9f, cap = StrokeCap.Round)
        val ink = Stroke(line, cap = StrokeCap.Round)
        onDrawBehind {
            drawPath(wave, Color(0x70172739), style = shadow)
            drawPath(wave, Color(0xE0FFF9E5), style = ink)
        }
    })
}

@Composable
internal fun AudiobookTile(
    book: Audiobook, modifier: Modifier, onOpen: () -> Unit, source: String = "", status: String? = null,
    checked: Boolean? = null,
) {
    val colors = IdjThemeColors
    val byline = book.narrator.ifBlank { book.author }
    val action = if (checked == null) modifier.pressClick(onClick = onOpen)
        else modifier.toggleable(checked, role = Role.Checkbox) { onOpen() }
    Column(action) {
        val outline = if (checked == true) Modifier.border(3.dp, colors.accent, jacketShape) else Modifier
        AudiobookJacket(book, Modifier.fillMaxWidth().then(outline)) {
            if (checked != null) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(23.dp)
                .background(if (checked) colors.accent else colors.surface, CircleShape).border(1.dp, colors.hairline, CircleShape),
                contentAlignment = Alignment.Center) {
                if (checked) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = colors.onAccent)
            }
            if (status != null) Text(status, Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCB0C1C2B))))
                .padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 6.dp),
                color = Color.White, style = IdjType.meta, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        WallCaption(book.title, Modifier.padding(top = 12.dp), style = IdjType.workTitle, fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold, color = colors.text, role = WallRole.Title, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (byline.isNotBlank()) WallCaption(byline, Modifier.padding(top = 4.dp), style = audiobookByline,
            color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (source.isNotBlank()) WallCaption(source, Modifier.padding(top = 4.dp), style = IdjType.meta,
            color = colors.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun AudiobookProgressLine(
    progress: AudiobookProgress, live: Boolean, modifier: Modifier, bookmark: Boolean = false,
    colors: IdjColors = IdjThemeColors,
) {
    val player = IdjApp.instance.audiobookPlayer
    val duration = if (live && player.durationMs > 0) player.durationMs else progress.durationMs
    val elapsed = if (live) remember(player) { derivedStateOf { player.positionMs / 1000 } }.value * 1000 else progress.positionMs
    val timeStyle = IdjType.meta.copy(fontFeatureSettings = "tnum")
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (bookmark) 10.dp else 8.dp)) {
        Text(if (duration > 0) audioTime(elapsed) else "已听至 ${audioTime(elapsed)}", style = timeStyle,
            color = colors.accent, fontWeight = FontWeight.SemiBold)
        if (duration > 0) {
            val fraction = {
                val position = if (live) player.positionMs else progress.positionMs
                (position.toFloat() / duration).coerceIn(0f, 1f)
            }
            GlassProgressBar(fraction, Modifier.weight(1f).drawWithCache {
                val marker = if (bookmark) ribbonPath(5.dp.toPx(), 10.dp.toPx()) else null
                onDrawWithContent {
                    drawContent()
                    val end = size.width * fraction()
                    if (marker == null) drawCircle(colors.accent, 4.dp.toPx(), Offset(end, center.y))
                    else translate(end - 2.5.dp.toPx(), -2.dp.toPx()) { drawPath(marker, colors.accent) }
                }
            }, colors = colors)
            Text(audioTime(duration), style = timeStyle, color = colors.tertiary)
        }
    }
}

@Composable
internal fun AudiobookListen(
    book: Audiobook, progress: AudiobookProgress?, modifier: Modifier, compact: Boolean = false, directory: AudiobookDirectory? = null,
) {
    val app = IdjApp.instance
    val player = app.audiobookPlayer
    val current = if (progress != null && directory == null) player.isCurrent(progress) else player.visible && player.book?.key == book.key
    val label = when {
        current && player.loading -> "取消加载"
        current && player.canPause -> "暂停"
        current && player.error != null -> "重试"
        current || progress != null || app.audiobookStore.progress(book) != null -> "继续听"
        else -> "开始听"
    }
    M3ListenButton(label, modifier.dropShadow(CircleShape, coverShadow).semantics {
        contentDescription = "$label《${book.title}》${book.narrator}"
    }, compact = compact, pause = current && player.canPause, capsule = true) {
        when {
            current -> player.toggle()
            directory != null -> player.start(book, directory = directory)
            progress == null -> player.toggleDiscoveryBook(book)
            else -> player.start(progress, rewind = false)
        }
    }
}
