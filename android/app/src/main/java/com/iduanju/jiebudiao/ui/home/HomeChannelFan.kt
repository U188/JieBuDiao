package com.iduanju.jiebudiao.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.pressLongClick
import com.iduanju.jiebudiao.ui.components.rememberHaptics
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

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

private enum class ChannelMark(val icon: ImageVector, val ink: Color, val tint: Color) {
    Live(Icons.Outlined.Sensors, Color(0xFF256C78), Color(0xFF85D2CD)),
    Cinema(Icons.Outlined.DesktopWindows, Color(0xFF355D96), Color(0xFF91BBF0)),
    Film(Icons.Outlined.Theaters, Color(0xFF986235), Color(0xFFEDBB84)),
    Anime(Icons.Outlined.Pets, Color(0xFFA45F62), Color(0xFFF2A499)),
    Series(Icons.Outlined.LiveTv, Color(0xFF52689A), Color(0xFFA7C3F3)),
    Variety(Icons.Outlined.MicNone, Color(0xFF79649E), Color(0xFFC7AAE9)),
    Documentary(Icons.Outlined.Videocam, Color(0xFF3C786F), Color(0xFF92CEBD)),
    Sports(Icons.Outlined.EmojiEvents, Color(0xFF9A6922), Color(0xFFF5C579)),
    Comic(Icons.Outlined.Dashboard, Color(0xFF966278), Color(0xFFDFA8BE)),
    Book(Icons.AutoMirrored.Outlined.MenuBook, Color(0xFF406C91), Color(0xFF90C4E4)),
    Folder(Icons.Outlined.Folder, Color(0xFF52689A), Color(0xFFA7C3F3)),
    Other(Icons.Outlined.Circle, Color(0xFF526778), Color(0xFFAFC1CD)),
}

private fun HomeTopEntry.channelMark(): ChannelMark {
    val type = when (this) {
        is HomeTopEntry.Folder -> return ChannelMark.Folder
        is HomeTopEntry.Group -> group
        is HomeTopEntry.Source -> HomeTypeGroup.ofPage(page)
    }
    val name = if (this is HomeTopEntry.Source) page.rawLabel else title
    return when {
        type == HomeTypeGroup.LIVE || "直播" in name -> ChannelMark.Live
        "4K" in name.uppercase() -> ChannelMark.Cinema
        "动漫" in name || "动画" in name -> ChannelMark.Anime
        type == HomeTypeGroup.COMIC || "漫画" in name -> ChannelMark.Comic
        "小说" in name || "学习" in name || "课" in name -> ChannelMark.Book
        "体育" in name || "赛事" in name -> ChannelMark.Sports
        "纪录" in name -> ChannelMark.Documentary
        "综艺" in name -> ChannelMark.Variety
        "剧集" in name || "电视" in name -> ChannelMark.Series
        type != null || "影" in name || "剧" in name -> ChannelMark.Film
        else -> ChannelMark.Other
    }
}

private class Flight(val delta: Offset, val delay: Float) {
    fun travel(progress: Float) = ((progress - delay) / (1f - delay)).coerceIn(0f, 1f)

    fun distance(travel: Float, opening: Boolean): Float {
        if (!opening) return travel * travel * (3f - 2f * travel)
        val angle = travel * 7.1f
        return 1f - (cos(angle) + .855f * sin(angle)) * exp(-.855f * angle) * (1f - travel * travel * travel * travel)
    }
}

private class ChannelTrack(points: List<Offset>, start: Offset, unit: Float) {
    val stars = mutableListOf<Offset>()
    private val path = Path().apply {
        val first = points.first()
        moveTo(start.x, start.y)
        cubicTo(start.x + 28 * unit, start.y + 26 * unit, first.x, first.y - 36 * unit, first.x, first.y)
        for (index in 1..points.lastIndex) {
            val from = points[index - 1]
            val to = points[index]
            val before = points.getOrNull(index - 2) ?: from - Offset(0f, 44 * unit)
            val after = points.getOrNull(index + 1) ?: to - Offset(64 * unit, 0f)
            val control1 = from + (to - before) / 6f
            val control2 = to - (after - from) / 6f
            cubicTo(control1.x, control1.y, control2.x, control2.y, to.x, to.y)
            if (index == 1 || index == points.lastIndex) stars += (from + to + (control1 + control2) * 3f) / 8f
        }
    }
    private val measure = PathMeasure().apply { setPath(path, false) }
    private val partial = Path()

    fun segment(progress: Float): Path {
        if (progress >= 1f) return path
        partial.reset()
        measure.getSegment(0f, measure.length * progress, partial, true)
        return partial
    }
}

private fun Modifier.channelTracks(
    rings: List<List<Offset>>, flights: List<Flight>, origin: Offset, titleWidth: Dp,
    dark: Boolean, reduced: Boolean, menu: ChannelMenuState, progress: State<Float>,
) = drawWithCache {
    val unit = 1.dp.toPx()
    val tracks = rings.filter { it.isNotEmpty() }.mapIndexed { layer, ring ->
        val start = origin + Offset(titleWidth.toPx() / 2 - (16 - layer * 5) * unit, (17 - layer * 3) * unit)
        ChannelTrack(ring, start, unit)
    }
    val starts = flights.map { 1f / hypot(it.delta.x / (titleWidth.toPx() / 2 + 6 * unit), it.delta.y / (30 * unit)) }
    val dash = PathEffect.dashPathEffect(floatArrayOf(4 * unit, 4 * unit))
    val gold = if (dark) Color(0xFFE4BC7A) else Color(0xFFC19856)
    val glow = Stroke(22 * unit)
    val line = Stroke(1.25f * unit)
    val echo = Stroke(.7f * unit)
    val star = Path().apply {
        moveTo(0f, -5 * unit)
        quadraticTo(.5f * unit, -.5f * unit, 4.5f * unit, 0f)
        quadraticTo(.5f * unit, .5f * unit, 0f, 5 * unit)
        quadraticTo(-.5f * unit, .5f * unit, -4.5f * unit, 0f)
        quadraticTo(-.5f * unit, -.5f * unit, 0f, -5 * unit)
    }
    onDrawBehind {
        val value = progress.value.coerceIn(0f, 1f)
        val grow = if (reduced) 1f else ((value - .04f) / .93f).coerceIn(0f, 1f)
        val alpha = if (reduced) value else (value * 3).coerceAtMost(1f)
        if (!reduced && menu.expanded && value < .95f) {
            flights.forEachIndexed { index, flight ->
                val travel = flight.travel(value)
                val amount = flight.distance(travel, true)
                val start = starts[index]
                if (amount > start && travel < .9f) {
                    val trail = minOf(1f, (amount - start) * 5, (.9f - travel) * 2.8f)
                    drawLine(gold, origin + flight.delta * start, origin + flight.delta * amount,
                        strokeWidth = unit, pathEffect = dash, alpha = .35f * trail)
                }
            }
        }
        for (track in tracks) {
            val segment = track.segment(grow)
            drawPath(segment, Color.White, alpha * if (dark) .035f else .2f, style = glow)
            drawPath(segment, gold, alpha * .65f, style = line)
            translate(3.2f * unit, 1.2f * unit) { drawPath(segment, gold, alpha * .36f, style = echo) }
            val sparkle = ((grow - .8f) * 5).coerceIn(0f, 1f)
            for (point in track.stars) translate(point.x, point.y) { drawPath(star, gold, alpha * sparkle) }
        }
    }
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
            tween(if (reduced) 110 else if (targetState == EnterExitState.Visible) 450 else 250, easing = LinearEasing)
        }, label = "channelOrbit") { if (it == EnterExitState.Visible) 1f else 0f }
        val density = LocalDensity.current
        val titleWidth = with(density) { menu.titleWidth.intValue.toDp() }
        val titles = choices.map { it.title }
        val measurer = rememberTextMeasurer()
        val labelWidth = remember(titles, measurer, density) {
            val style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium)
            val pixels = titles.maxOfOrNull { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width } ?: 0
            with(density) { pixels.toDp().value }
        }
        fun options(entry: HomeTopEntry) {
            if (!menu.expanded) return
            haptics.longPress()
            menu.expanded = false
            menu.optionsToken.value = entry.token
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().semantics { paneTitle = "切换频道" }
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "收起频道") {
                    menu.expanded = false
                }.drawWithCache {
                    val mask = Brush.verticalGradient(
                        0f to colors.bg.copy(alpha = .98f), .4f to colors.bg.copy(alpha = .87f),
                        .8f to colors.bg.copy(alpha = .8f), 1f to colors.bg.copy(alpha = .94f),
                    )
                    val top = 56.dp.toPx()
                    onDrawBehind {
                        drawRect(mask, Offset(0f, top), Size(size.width, (size.height - top).coerceAtLeast(0f)),
                            alpha = (progress.value * 1.7f).coerceIn(0f, 1f))
                    }
                }.padding(bottom = rootBottomInset()),
        ) {
            val width = minOf(maxWidth, 600.dp)
            val layout = remember(choices.size, width, maxHeight, labelWidth, density) {
                channelOrbitLayout(choices.size, width.value, maxHeight.value, labelWidth, with(density) { 22.sp.toDp().value })
            }
            val overflow = layout.contentHeight.dp > maxHeight
            val reserved = if (overflow) 56.dp else 0.dp
            val scroll = rememberScrollState()
            val origin = with(density) { Offset((titleInset + titleWidth / 2).toPx(), (28.dp - reserved).toPx()) }
            val rings = remember(layout, density, reserved) {
                layout.rings.map { ring -> ring.map { Offset(it.x * density.density, (it.y - reserved.value) * density.density) } }
            }
            val flights = remember(rings, origin) {
                rings.flatMapIndexed { layer, ring ->
                    ring.mapIndexed { index, point ->
                        val delay = layer * 42f + index * minOf(27f, 55f / ring.lastIndex.coerceAtLeast(1))
                        Flight(point - origin, delay / 450f)
                    }
                }
            }
            val maxX = with(density) { width.toPx() }
            val maxY = with(density) { (layout.contentHeight.dp - reserved).toPx() }
            val scrolling = if (overflow) Modifier.verticalScroll(scroll) else Modifier
            Box(Modifier.fillMaxWidth().padding(top = reserved).then(scrolling).height(layout.contentHeight.dp - reserved)) {
                Spacer(Modifier.matchParentSize().channelTracks(rings, flights, origin, titleWidth, colors.dark, reduced, menu, progress))
                choices.forEachIndexed { index, entry ->
                    key(entry.token) {
                        val flight = flights[index]
                        val returning = pending?.token == entry.token
                        val mark = remember(entry) { entry.channelMark() }
                        val motion = Modifier.size(layout.pillWidth.dp, layout.pillHeight.dp)
                            .zIndex(if (returning) 1f else 0f)
                            .graphicsLayer {
                                val value = progress.value.coerceIn(0f, 1f)
                                val travel = flight.travel(value)
                                val amount = when {
                                    reduced -> 1f
                                    returning -> 1f - (1f - value) * (1f - value)
                                    else -> flight.distance(travel, menu.expanded)
                                }
                                alpha = when {
                                    reduced -> value
                                    returning -> (value * 8).coerceAtMost(1f)
                                    else -> (travel * if (menu.expanded) 5f else 2f).coerceAtMost(1f)
                                }
                                scaleX = .6f + .4f * amount
                                scaleY = scaleX
                                val center = origin + flight.delta * amount
                                val offset = if (overflow) scroll.value * (1f - amount) else 0f
                                translationX = minOf(center.x, maxX - size.width * scaleX / 2) - size.width / 2
                                translationY = minOf(center.y + offset, maxY - size.height * scaleY / 2) - size.height / 2
                            }.pressLongClick(label = titles[index], longLabel = "频道选项", onLongClick = { options(entry) }) {
                                if (!menu.expanded) return@pressLongClick
                                haptics.select()
                                pending = entry
                                menu.expanded = false
                            }
                        ChannelPill(titles[index], mark, layout.compact, motion)
                    }
                }
            }
            Spacer(Modifier.offset(x = titleInset).size(titleWidth, 56.dp).pressLongClick(
                label = active.title, longLabel = "频道选项", onLongClick = { options(active) },
            ) { menu.expanded = false })
        }
    }
}

@Composable
private fun ChannelPill(title: String, mark: ChannelMark, compact: Boolean, modifier: Modifier) {
    val colors = IdjThemeColors
    val shadow = if (colors.dark) colors.bg else colors.secondary
    val end = if (colors.dark) colors.elevated else lerp(colors.card, colors.bg, .4f)
    Row(
        modifier.shadow(7.dp, CircleShape, ambientColor = shadow, spotColor = shadow)
            .background(Brush.verticalGradient(listOf(colors.card, end)), CircleShape)
            .border(.8.dp, if (colors.dark) colors.cardBorder else colors.elevated, CircleShape)
            .padding(horizontal = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(if (compact) 23.dp else 27.dp).background(mark.tint.copy(alpha = if (colors.dark) .18f else .3f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(mark.icon, null, Modifier.size(17.dp), tint = if (colors.dark) mark.tint else mark.ink)
        }
        Text(title, color = colors.text, fontSize = if (compact) 14.sp else 15.sp,
            lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
