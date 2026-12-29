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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun AudiobookSpotlight(
    picks: List<Audiobook>, selectedKey: String, onPick: (Audiobook) -> Unit, onOpen: (Audiobook) -> Unit,
) {
    val index = picks.indexOfFirst { it.key == selectedKey }.coerceAtLeast(0)
    val book = picks[index]
    val layout = audiobookLayout()
    val shortBlurb = layout.compactReaders || LocalLayoutMetrics.current.heightDp <= 450
    val tone = landscapeTones[index]
    val shape = RoundedCornerShape(20.dp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cover = layout.featuredCover
        val inset = (maxWidth - 32.dp) * .065f
        Column(Modifier.padding(horizontal = 16.dp).padding(top = if (layout.tight) 32.dp else 36.dp)) {
            Box(Modifier.fillMaxWidth().dropShadow(shape, audiobookPanelShadow)
                .chartsSwipe(index, picks.size) { onPick(picks[it]) }) {
                DiscoveryLandscape(tone, Modifier.matchParentSize().clip(shape))
                Column {
                    Box(Modifier.fillMaxWidth().height(cover / .73f + 7.dp)
                        .clickable(role = Role.Button, onClickLabel = "查看《${book.title}》详情") { onOpen(book) }) {
                        AudiobookJacket(book, Modifier.offset(x = inset, y = (-10).dp).width(cover)
                            .bookArrival(book.key).semantics { contentDescription = book.title }, featured = true)
                        if (book.description.isNotBlank()) Text(book.description, Modifier.align(Alignment.BottomEnd)
                            .fillMaxWidth().padding(start = inset + cover + 12.dp, end = 16.dp, bottom = 9.dp),
                            style = IdjType.body, fontSize = 14.sp, lineHeight = 22.sp,
                            color = Color.White, maxLines = if (shortBlurb) 2 else 3, overflow = TextOverflow.Ellipsis)
                    }
                    NarratorStrip(picks, index, layout, tone.sun, onPick)
                }
                SpotlightFavorite(book, tone.deep, Modifier.align(Alignment.TopEnd))
            }
            Spacer(Modifier.height(if (layout.tight) 12.dp else if (layout.short) 16.dp else 20.dp))
            val author = if (book.author.isBlank()) "" else "${book.author} 著"
            val chapters = if (book.chapterCount > 0) "全 ${book.chapterCount} 章" else ""
            AudiobookLead(book, author, chapters, onOpen)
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
private fun SpotlightFavorite(book: Audiobook, deep: Color, modifier: Modifier) {
    val store = IdjApp.instance.audiobookStore
    val favorite = store.isFavorite(book)
    val label = (if (favorite) "取消收藏" else "收藏") + "《${book.title}》${book.narrator}"
    Box(modifier.padding(1.dp).drawBehind {
        drawCircle(if (favorite) Color.White else Color(0xA0112D40), 17.dp.toPx())
        drawCircle(Color.White.copy(alpha = .28f), 17.dp.toPx(), style = Stroke(1.dp.toPx()))
    }) {
        AudioFavoriteButton(favorite, label, activeColor = deep, inactiveColor = Color.White, iconSize = 20.dp) {
            store.toggleFavorite(book)
            GlassToast.show(if (favorite) "已取消收藏" else "已加入收藏")
        }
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
