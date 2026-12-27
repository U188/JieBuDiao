package com.iduanju.jiebudiao.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.components.pressLongClick
import com.iduanju.jiebudiao.ui.components.rememberHaptics
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.sqrt

internal val HomeTopEntry.title: String
    get() = when (this) {
        is HomeTopEntry.Source -> page.label
        is HomeTopEntry.Folder -> folder.name
        is HomeTopEntry.Group -> group.label
    }

internal class ChannelMenuState {
    val visibility = MutableTransitionState(false)
    var expanded: Boolean
        get() = visibility.targetState
        set(value) { visibility.targetState = value }
    val optionsToken = mutableStateOf<String?>(null)
    val titleWidth = mutableIntStateOf(0)
}

private const val FanEnd = .99f
private const val InnerFanScale = .336f
private const val FanLabelStartScale = .58f
private const val FanLabelEndScale = .84f
private class FanArc(val radius: Offset, val points: List<Offset>) {
    val endAngle = Math.toDegrees(asin(FanEnd.toDouble())).toFloat()
}

private fun fanArcs(count: Int, anchor: Offset, area: Size, cell: Size): List<FanArc> {
    val radiusX = minOf(area.width - anchor.x - cell.width / 2, cell.width * (.85f + count * .45f))
    val firstY = -anchor.y + cell.height / 2
    val radiusY = minOf(area.height - anchor.y - cell.height / 2,
        firstY + cell.height * (count - 1).coerceIn(1, 5) * 1.12f)
    fun fits(point: Offset, other: Offset) =
        abs(point.x - other.x) >= cell.width || abs(point.y - other.y) >= cell.height

    fun arc(radius: Offset, limit: Int, occupied: List<Offset>): FanArc {
        val first = firstY / radius.y
        for (slots in limit downTo 1) {
            val points = List(slots) { index ->
                val fraction = if (slots == 1) maxOf(.7f, first)
                    else first + (FanEnd - first).coerceAtLeast(0f) * index / (slots - 1)
                anchor + Offset(radius.x * sqrt((1f - fraction * fraction).coerceAtLeast(0f)), radius.y * fraction)
            }
            if (points.indices.all { index ->
                    val point = points[index]
                    (0 until index).all { fits(point, points[it]) } && occupied.all { fits(point, it) }
                }) {
                return FanArc(radius, points)
            }
        }
        return FanArc(radius, emptyList())
    }

    val outer = arc(Offset(radiusX, radiusY), minOf(count, 8), emptyList())
    val rest = count - outer.points.size
    val innerRadius = Offset(radiusX - cell.width * 1.16f, radiusY - cell.height * 1.4f) * InnerFanScale
    if (rest == 0 || innerRadius.x <= 0f || innerRadius.y < firstY) return listOf(outer)
    val inner = arc(innerRadius, minOf(rest, 5), outer.points)
    return if (inner.points.isEmpty()) listOf(outer) else listOf(inner, outer)
}

@Composable
internal fun HomeChannelFan(
    menu: ChannelMenuState,
    entries: List<HomeTopEntry>,
    active: HomeTopEntry,
    titleInset: Dp,
    onSelect: (HomeTopEntry) -> Unit,
) {
    var pending by remember(menu) { mutableStateOf<HomeTopEntry?>(null) }
    if (!menu.expanded && menu.visibility.isIdle) {
        pending?.let { entry ->
            LaunchedEffect(entry.token) {
                pending = null
                onSelect(entry)
            }
        }
    }
    BackHandler(menu.expanded) { menu.expanded = false }
    AnimatedVisibility(menu.visibility, Modifier.statusBarsPadding(), enter = EnterTransition.None, exit = ExitTransition.None) {
        val choices = remember(entries, active.token) { entries.filterNot { it.token == active.token } }
        val colors = IdjThemeColors
        val reduced = LocalReduceMotion.current
        val haptics = rememberHaptics()
        val progress = transition.animateFloat(transitionSpec = {
            tween(if (reduced) 90 else if (targetState == EnterExitState.Visible) 325 else 230, easing = LinearEasing)
        }, label = "channelFan") { if (it == EnterExitState.Visible) 1f else 0f }
        val density = LocalDensity.current
        val origin = remember(density, titleInset, menu.titleWidth.intValue) {
            with(density) { Offset(titleInset.toPx() + menu.titleWidth.intValue / 2f, 28.dp.toPx()) }
        }
        val cellHeight = with(density) { maxOf(54.dp, 22.sp.toDp() + 24.dp) }
        val top = 64.dp
        val edge = 10.dp
        BoxWithConstraints(
            Modifier.fillMaxSize().semantics { paneTitle = "切换频道" }
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "收起频道") {
                    menu.expanded = false
                }.padding(horizontal = edge).padding(top = top),
        ) {
            val width = minOf(maxWidth, 450.dp)
            val cellWidth = (width * .3f).coerceIn(84.dp, 116.dp)
            val space = (maxHeight - rootBottomInset()).coerceAtLeast(cellHeight)
            val anchor = origin - with(density) { Offset(edge.toPx(), top.toPx()) }
            val arcs = remember(choices.size, anchor, width, space, density) {
                with(density) {
                    val cell = Size(cellWidth.toPx(), cellHeight.toPx())
                    val full = fanArcs(choices.size, anchor, Size(width.toPx(), space.toPx()), cell)
                    if (full.sumOf { it.points.size } == choices.size) full else {
                        val available = (space - 48.dp).coerceAtLeast(cellHeight)
                        fanArcs(choices.size, anchor, Size(width.toPx(), available.toPx()), cell)
                    }
                }
            }
            val points = remember(arcs) { arcs.flatMap { it.points } }
            var page by remember(arcs) { mutableIntStateOf(0) }
            val pages = (choices.size + points.size - 1) / points.size
            Spacer(Modifier.matchParentSize().drawBehind {
                val opacity = (progress.value * 2f).coerceAtMost(1f)
                val margin = edge.toPx()
                drawRect(
                    Brush.verticalGradient(0f to colors.bg.copy(alpha = .97f), .65f to colors.bg.copy(alpha = .91f),
                        1f to colors.bg.copy(alpha = .64f)),
                    topLeft = Offset(-margin, -8.dp.toPx()),
                    size = Size(size.width + 2 * margin, size.height + 8.dp.toPx()), alpha = opacity,
                )
                for (arc in arcs) {
                    if (arc.points.size < 2) continue
                    val start = Math.toDegrees(asin(((arc.points.first().y - anchor.y) / arc.radius.y).toDouble())).toFloat()
                    val reveal = if (reduced) 1f else FastOutSlowInEasing.transform(progress.value)
                    val radius = arc.radius * reveal
                    drawArc(colors.accentWarm.copy(alpha = .32f), start, arc.endAngle - start, false,
                        anchor - radius, Size(2 * radius.x, 2 * radius.y),
                        alpha = reveal, style = Stroke(1.dp.toPx()))
                }
            })
            choices.drop(page * points.size).take(points.size).forEachIndexed { index, entry ->
                key(entry.token) {
                    val point = points[index]
                    val returning = pending?.token == entry.token
                    val stagger = .3f * index / points.size
                    val travel = if (returning) progress.value else ((progress.value - stagger) / .7f).coerceIn(0f, 1f)
                    val amount = if (reduced) 1f else FastOutSlowInEasing.transform(travel)
                    val labelScale = FanLabelStartScale + (FanLabelEndScale - FanLabelStartScale) * amount
                    Box(
                        Modifier.width(cellWidth - 6.dp).height(cellHeight - 6.dp)
                            .zIndex(if (returning) 1f else 0f)
                            .graphicsLayer {
                                alpha = when {
                                    reduced -> progress.value
                                    returning -> (amount * 12).coerceAtMost(1f)
                                    else -> (amount * 2).coerceAtMost(1f)
                                }
                                translationX = anchor.x + (point.x - anchor.x) * amount - size.width / 2
                                translationY = anchor.y + (point.y - anchor.y) * amount - size.height / 2
                            }.pressLongClick(label = entry.title, longLabel = "频道选项", onLongClick = {
                                if (!menu.expanded) return@pressLongClick
                                haptics.longPress()
                                menu.expanded = false
                                menu.optionsToken.value = entry.token
                            }) {
                                if (!menu.expanded) return@pressLongClick
                                haptics.select()
                                pending = entry
                                menu.expanded = false
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(entry.title, Modifier.graphicsLayer {
                            scaleX = labelScale
                            scaleY = labelScale
                        }.shadow(4.dp, CircleShape).background(colors.card, CircleShape)
                            .border(.8.dp, colors.cardBorder, CircleShape).padding(horizontal = 10.dp, vertical = 8.dp),
                            color = colors.text, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (pages > 1) {
                val bottom = with(density) { (anchor.y + arcs.last().radius.y).toDp() + cellHeight / 2 }
                Text("下一页  ${page + 1} / $pages", Modifier.align(Alignment.TopCenter).offset(y = bottom)
                    .pressClick { page = (page + 1) % pages }.padding(14.dp), color = colors.accent, fontSize = 14.sp)
            }
        }
    }
}
