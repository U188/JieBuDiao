package com.iduanju.jiebudiao.audiobook

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.music.AudioFavoriteButton
import com.iduanju.jiebudiao.music.chartsSwipe
import com.iduanju.jiebudiao.ui.components.GlassToast
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.ProvideColors

@Composable
internal fun AudiobookSpotlight(
    picks: List<Audiobook>, index: Int, onPick: (Audiobook) -> Unit, onOpen: (Audiobook) -> Unit,
) {
    val book = picks[index]
    val layout = audiobookLayout()
    val tone = landscapeTones[index]
    val shape = RoundedCornerShape(20.dp)
    val cover = layout.featuredCover
    val extra = when {
        layout.textOnlyReaders -> 26.dp
        layout.compact -> 36.dp
        else -> 46.dp
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 18.dp)
        .dropShadow(shape, audiobookPanelShadow).chartsSwipe(index, picks.size) { onPick(picks[it]) }) {
        DiscoveryLandscape(tone, Modifier.matchParentSize().clip(shape))
        Column {
            Row(Modifier.fillMaxWidth().padding(end = if (layout.compact) 8.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(cover + extra).height(cover / .73f - 5.dp)
                    .clickable(role = Role.Button, onClickLabel = "查看《${book.title}》详情") { onOpen(book) }) {
                    AudiobookJacket(book, Modifier.offset(x = if (layout.textOnlyReaders) 9.dp else 15.dp, y = (-10).dp)
                        .width(cover).wrapContentHeight(Alignment.Top, unbounded = true).bookArrival(book.key)
                        .semantics { contentDescription = book.title }, featured = true, soundscape = true)
                }
                Column(Modifier.weight(1f).padding(top = 10.dp, bottom = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SpotlightTitle(book, layout) { onOpen(book) }
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (layout.compact) 3.dp else 9.dp)) {
                        val colors = IdjThemeColors
                        ProvideColors(colors.copy(accent = Color(0xFFF7FBFA), onAccent = tone.deep, overlayColors = colors)) {
                            AudiobookListen(book, null, Modifier.weight(1f, fill = false).widthIn(min = 96.dp),
                                compact = layout.textOnlyReaders)
                        }
                        SpotlightFavorite(book)
                    }
                }
            }
            NarratorStrip(picks, index, layout, tone.sun, onPick)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpotlightTitle(book: Audiobook, layout: AudiobookLayout, onOpen: () -> Unit) {
    val size = (layout.width.value * .061f).coerceIn(20f, 24f).sp
    val ink = Color(0xDBF0F8FF)
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "查看详情", onClick = onOpen)
        .heightIn(min = 48.dp), verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
        Text(book.title, style = IdjType.heroTitle, fontSize = size, lineHeight = size * 1.33f,
            color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (book.author.isNotBlank() || book.chapterCount > 0) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (book.author.isNotBlank()) Text("${book.author} 著", style = audiobookByline, color = ink,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (book.chapterCount > 0) Text("全 ${book.chapterCount} 章", style = IdjType.meta, color = ink)
            }
        }
    }
}

@Composable
private fun Modifier.bookArrival(key: String): Modifier {
    val reduced = LocalReduceMotion.current
    val arrival = remember { Animatable(1f) }
    var previous by remember { mutableStateOf(key) }
    LaunchedEffect(key, reduced) {
        if (!reduced && previous != key) {
            previous = key
            arrival.snapTo(0f)
            arrival.animateTo(1f, tween(320, easing = LinearOutSlowInEasing))
        } else arrival.snapTo(1f)
    }
    return graphicsLayer {
        val turn = 1f - arrival.value
        transformOrigin = TransformOrigin(.2f, .65f)
        cameraDistance = 690f * density
        translationX = -14.dp.toPx() * turn
        rotationY = -11f - 29f * turn
        rotationZ = -4f - 4f * turn
        alpha = 1f - .65f * turn
    }
}

@Composable
private fun SpotlightFavorite(book: Audiobook) {
    val store = IdjApp.instance.audiobookStore
    val favorite = store.isFavorite(book)
    val label = (if (favorite) "取消收藏" else "收藏") + "《${book.title}》${book.narrator}"
    AudioFavoriteButton(favorite, label, activeColor = Color.White, inactiveColor = Color.White) {
        store.toggleFavorite(book)
        GlassToast.show(if (favorite) "已取消收藏" else "已加入收藏")
    }
}

private val waves = listOf(listOf(5, 12, 19, 9, 15, 6), listOf(6, 16, 9, 20, 11, 5), listOf(8, 13, 7, 18, 14, 7))

@Composable
private fun NarratorStrip(picks: List<Audiobook>, current: Int, layout: AudiobookLayout, sun: Color, onPick: (Audiobook) -> Unit) {
    val compact = layout.compactReaders
    Column(Modifier.fillMaxWidth().padding(horizontal = 9.dp)) {
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .22f)))
        if (picks.size == 1) {
            Text(picks.first().narratorCredit(), Modifier.fillMaxWidth().heightIn(min = 49.dp).wrapContentHeight().padding(vertical = 8.dp),
                style = audiobookByline, textAlign = TextAlign.Center, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            return@Column
        }
        Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            picks.forEachIndexed { index, book ->
                if (index > 0) Spacer(Modifier.size(1.dp, 14.dp).background(Color.White.copy(alpha = .2f)))
                val active = current == index
                val wave = if (active) sun else Color(0xABB8CFD7)
                Box(Modifier.weight(if (active) 1.35f else 1f).selectable(active, role = Role.Tab) { onPick(book) }.heightIn(min = 49.dp)
                    .semantics { contentDescription = "${book.narratorCredit()}的《${book.title}》" }, contentAlignment = Alignment.Center) {
                    Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 7.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                        if (!layout.textOnlyReaders && (active || !compact)) Canvas(Modifier.size(if (compact) 14.dp else 22.dp, 22.dp)) {
                            repeat(if (compact) 4 else 6) { bar ->
                                val centerX = (bar * 4 + 1).dp.toPx()
                                val half = waves[index][bar].dp.toPx() / 2
                                drawLine(wave, Offset(centerX, center.y - half), Offset(centerX, center.y + half), 2.dp.toPx(), StrokeCap.Round)
                            }
                        }
                        Text(if (active) book.narratorCredit() else book.narrator, Modifier.weight(1f, fill = false),
                            style = audiobookByline, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            textAlign = TextAlign.Center, color = if (active) Color.White else Color(0xE6F0F8FF), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (active) Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp)
                        .size(18.dp, 3.dp).background(sun, CircleShape))
                }
            }
        }
    }
}
