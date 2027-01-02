package com.iduanju.jiebudiao.ui.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlin.math.roundToInt

private val bindings = listOf(
    Color(0xFFA4BCB6), Color(0xFF274461), Color(0xFFEAA18A), Color(0xFF83A29E), Color(0xFF4C475D),
    Color(0xFFDBB3AD), Color(0xFF96BEC9), Color(0xFF914F46), Color(0xFF254059), Color(0xFFE9C697),
)

@Composable
internal fun FavoriteShelf(
    films: List<ShelfFilm>, row: Int, slots: Int, poster: Dp, draw: String?,
    onOpen: (ShelfFilm, Boolean) -> Unit, onRemove: (ShelfFilm) -> Unit,
) {
    val colors = IdjThemeColors
    val reduced = LocalReduceMotion.current
    val haptics = rememberHaptics()
    var expanded by rememberSaveable { mutableStateOf(films[(row % 3 * 2).coerceAtMost(films.lastIndex)].id) }
    val index = films.indexOfFirst { it.id == expanded }.coerceAtLeast(0)
    val active = films[index]
    val first = row * slots
    val height = poster * 1.34f
    val motion = remember(films.map { it.id }) { CoverMotion(index, films.size, Motion.ContinuityEase, durationMs = 330) }
    LaunchedEffect(motion, index, reduced) { motion.settle(index, reduced, this) }
    val lift = remember { Animatable(0f) }
    var lastDraw by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<ShelfFilm?>(null) }
    fun choose(film: ShelfFilm) {
        if (expanded != film.id) {
            haptics.tick()
            expanded = film.id
        }
    }
    LaunchedEffect(draw) {
        lift.snapTo(0f)
        if (draw != null && draw != lastDraw && films.any { it.id == draw }) {
            expanded = draw
            if (!reduced) {
                lift.animateTo(1f, tween(175))
                lift.animateTo(0f, tween(290, easing = Motion.ContinuityEase))
            }
        }
        lastDraw = draw
    }
    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(height + 8.dp)) {
            val spine = (maxWidth - poster) / (slots - 1) - 5.dp
            val glow = bindings[(first + index) % bindings.size]
            val center = (spine + 5.dp) * index + poster / 2
            Box(Modifier.matchParentSize().drawBehind {
                drawRect(Brush.radialGradient(listOf(glow.copy(.28f), Color.Transparent),
                    center = Offset(center.toPx(), size.height * .84f), radius = size.height))
            })
            val ledge = RoundedCornerShape(4.dp)
            Box(Modifier.align(Alignment.BottomCenter).requiredWidth(maxWidth + 16.dp).height(13.dp).shadow(7.dp, ledge)
                .background(Brush.verticalGradient(listOf(colors.hairline, colors.elevated, colors.surface, colors.hairline)), ledge))
            val latestIndex by rememberUpdatedState(index)
            Row(Modifier.fillMaxWidth().height(height).pointerInput(films, spine, poster) {
                var initial = 0
                detectHorizontalDragGestures(onDragStart = { initial = latestIndex }) { change, _ ->
                    change.consume()
                    val step = (spine + 5.dp).toPx()
                    val left = initial * step
                    val right = left + poster.toPx()
                    val position = change.position.x
                    val target = when {
                        position < left -> (position / step).toInt()
                        position > right -> initial + 1 + ((position - right) / step).toInt()
                        else -> initial
                    }
                    choose(films[target.coerceIn(films.indices)])
                }
            }, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                films.forEachIndexed { position, film ->
                    val open = position == index
                    val reveal by remember(motion, position) { derivedStateOf { motion.weights[position] } }
                    val modifier = Modifier
                        .graphicsLayer { translationY = if (open) -12.dp.toPx() * lift.value else 0f }
                        .semantics { selected = open }
                        .pressLongClick(.98f, "${film.title}，${film.source}，${film.status}", "收藏操作",
                            onLongClick = { menu = film }, onClick = { if (open) onOpen(film, false) else choose(film) })
                    FilmCase(film, first + position, poster, spine, { reveal }, modifier)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).heightIn(min = 44.dp).pressClick { onOpen(active, false) },
                verticalArrangement = Arrangement.Center) {
                Text(active.title, color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${active.source} · ${active.status}", color = colors.secondary, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.heightIn(min = 44.dp).pressClick { onOpen(active, true) }, contentAlignment = Alignment.Center) {
                Row(Modifier.background(colors.accent, CircleShape).padding(start = 9.dp, end = 13.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp), tint = colors.onAccent)
                    Text(active.playLabel, color = colors.onAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Box {
                PlainIconButton(Icons.Rounded.ExpandMore, "展开收藏操作", tint = colors.secondary) { menu = active }
                menu?.let { film ->
                    FavoriteActions(true, { menu = null }, { onOpen(film, true) }, { onOpen(film, false) }, { onRemove(film) })
                }
            }
        }
    }
}

@Composable
private fun FilmCase(film: ShelfFilm, number: Int, poster: Dp, spine: Dp, reveal: () -> Float, modifier: Modifier) {
    val caseShape = RoundedCornerShape(5.dp, 8.dp, 6.dp, 4.dp)
    val color = bindings[number % bindings.size]
    val ink = if (color.luminance() < .25f) Color(0xFFFFF4DE) else Color(0xFF1B323D)
    val lineHeight = 18.sp
    val lines = with(LocalDensity.current) { ((poster * 1.24f - 54.dp) / lineHeight.toDp()).toInt().coerceAtLeast(1) }
    val vertical = remember(film.title, lines) {
        val letters = film.title.filterNot { it.isWhitespace() }.codePoints().limit(lines.toLong() + 1).toArray()
        letters.take(lines).mapIndexed { index, code ->
            if (index == lines - 1 && letters.size > lines) "…" else String(Character.toChars(code))
        }.joinToString("\n")
    }
    val sheen = remember { Brush.horizontalGradient(
        0f to Color.Black.copy(.17f), .04f to Color.White.copy(.32f), .09f to Color.Transparent,
        .92f to Color.Transparent, 1f to Color.Black.copy(.12f)) }
    Box(modifier.graphicsLayer {
        shadowElevation = (2.dp + 3.dp * reveal()).toPx()
        shape = caseShape
        clip = true
    }.background(color).border(1.dp, Color.Black.copy(.09f), caseShape)
        .drawWithContent { drawContent(); drawRect(sheen) }
        .layout { measurable, constraints ->
            val fullWidth = poster.roundToPx()
            val fullHeight = constraints.maxHeight
            val content = measurable.measure(Constraints.fixed(fullWidth, fullHeight))
            val amount = reveal()
            val width = (spine + (poster - spine) * amount).roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
            val height = (fullHeight * (.94f + .06f * amount)).roundToInt().coerceIn(constraints.minHeight, fullHeight)
            layout(width, height) { content.place((width - fullWidth) / 2, 0) }
        }) {
        EditorialCover(film.cover, Modifier.align(Alignment.BottomCenter).requiredWidth(poster).fillMaxHeight(),
            aspect = .75f, radius = 0.dp, placeholder = Icons.Outlined.VideoLibrary)
        val showSpine by remember(reveal) { derivedStateOf { reveal() < 1f } }
        if (showSpine) {
            Column(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - reveal() }
                .background(Brush.verticalGradient(0f to color, .64f to color, 1f to color.copy(.18f)))
                .padding(top = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text((number + 1).toString().padStart(2, '0'), color = ink, fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold, fontSize = 10.sp, maxLines = 1)
                Spacer(Modifier.padding(top = 4.dp, bottom = 7.dp).size(18.dp, 1.dp).background(ink.copy(.36f)))
                Text(vertical, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = lineHeight,
                    textAlign = TextAlign.Center, maxLines = lines)
            }
        }
    }
}
