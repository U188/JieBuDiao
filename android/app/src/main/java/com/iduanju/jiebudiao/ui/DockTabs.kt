package com.iduanju.jiebudiao.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.util.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.LocalHomeWallpaper
import com.iduanju.jiebudiao.ui.theme.ProvideColors
import com.iduanju.jiebudiao.ui.theme.homeSkin
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class MusicGlyph(val label: String) { Home("首页"), Discover("发现"), Search("搜索"), Library("曲库") }

internal fun musicDockItem(glyph: MusicGlyph): DockItem = glyph.label to { active -> MusicDockIcon(glyph, active) }

@Composable
internal fun MusicDockIcon(glyph: MusicGlyph, active: Boolean, mode: State<Float>? = null) {
    val colors = IdjThemeColors
    val ink = if (active) colors.accent else colors.secondary
    if (active && (glyph == MusicGlyph.Home || glyph == MusicGlyph.Library)) {
        Icon(if (glyph == MusicGlyph.Home) Icons.Filled.Home else Icons.Filled.LibraryMusic,
            null, Modifier.size(22.dp), tint = ink)
        return
    }
    val accent = if (active) colors.onAccent else ink
    val weight = if (active) 2.35f else 2f
    Canvas(Modifier.size(20.dp)) {
        scale(size.minDimension / 24f, pivot = Offset.Zero) {
            fun line(left: Float, top: Float, right: Float, bottom: Float) =
                drawLine(ink, Offset(left, top), Offset(right, bottom), weight, StrokeCap.Round)
            when (glyph) {
                MusicGlyph.Home -> {
                    line(2f, 10.5f, 12f, 2.5f)
                    line(12f, 2.5f, 22f, 10.5f)
                    line(4.5f, 9f, 4.5f, 20f)
                    line(19.5f, 9f, 19.5f, 20f)
                    line(4.5f, 20f, 19.5f, 20f)
                    drawLine(accent, Offset(10f, 15.5f), Offset(14f, 15.5f), weight, StrokeCap.Round)
                }
                MusicGlyph.Discover -> {
                    val disc = mode?.value?.coerceIn(0f, 1f) ?: 1f
                    val center = Offset(12f, 12f)
                    if (disc < 1f) {
                        val note = ink.copy(alpha = 1f - disc)
                        val first = Offset(6f + 6f * disc, 17f - 5f * disc)
                        val second = Offset(16f - 4f * disc, 15f - 3f * disc)
                        val stem = (1f - disc) * 12f
                        val left = first + Offset(2.5f, -stem)
                        val right = second + Offset(2.5f, -stem)
                        drawCircle(note, 3f, first)
                        drawCircle(note, 3f, second)
                        drawLine(note, first + Offset(2.5f, 0f), left, weight, StrokeCap.Round)
                        drawLine(note, second + Offset(2.5f, 0f), right, weight, StrokeCap.Round)
                        drawLine(note, left, right, weight + .7f, StrokeCap.Round)
                    }
                    if (disc > 0f) {
                        if (active) drawCircle(ink.copy(alpha = disc), 5f + 4.5f * disc, center)
                        drawCircle(ink.copy(alpha = disc), 5f + 4.5f * disc, center, style = Stroke(weight))
                        drawCircle(accent, 3.1f * disc, center)
                        val groove = Stroke(1.7f, cap = StrokeCap.Round)
                        repeat(2) { side ->
                            drawArc(accent.copy(alpha = disc), 180f * side - 60f + 70f * disc, 66f * disc, false,
                                Offset(5.8f, 5.8f), Size(12.4f, 12.4f), style = groove)
                        }
                    }
                }
                MusicGlyph.Search -> {
                    if (active) drawCircle(ink, 7.8f, Offset(10.5f, 10.5f))
                    drawCircle(ink, 7.8f, Offset(10.5f, 10.5f), style = Stroke(weight))
                    line(16.3f, 16.3f, 21.5f, 21.5f)
                    drawLine(accent, Offset(7f, 10f), Offset(7f, 11f), weight, StrokeCap.Round)
                    drawLine(accent, Offset(10.5f, 7.5f), Offset(10.5f, 13.5f), weight, StrokeCap.Round)
                    drawLine(accent, Offset(14f, 9.5f), Offset(14f, 11.5f), weight, StrokeCap.Round)
                }
                MusicGlyph.Library -> {
                    drawRoundRect(ink, Offset(3f, 3.5f), Size(6f, 17f), CornerRadius(1.6f), Stroke(weight))
                    line(12.8f, 4f, 12.8f, 20.5f)
                    drawLine(accent, Offset(16.7f, 5.5f), Offset(21.5f, 20f), weight + .6f, StrokeCap.Round)
                    drawCircle(accent, 1f, Offset(6f, 16.5f))
                }
            }
        }
    }
}

private fun Float.phase(start: Float, end: Float): Float {
    val fraction = ((this - start) / (end - start)).coerceIn(0f, 1f)
    return fraction * fraction * (3f - 2f * fraction)
}

private fun tabVisibility(mode: Float, music: Boolean, index: Int): Float {
    val stagger = .055f * (index - 1).coerceIn(0, 3)
    return if (music) mode.phase(.17f + stagger, .93f + stagger / 3)
        else 1f - mode.phase(.02f, .49f + stagger)
}

@Composable
internal fun SwipeableGlassTabBar(selected: Int, navigation: DockNavigation, onSelect: ((Int) -> Unit)?) {
    ProvideColors(homeSkin.dock) {
        DockTabs(selected, navigation, onSelect)
    }
}

@Composable
private fun DockTabs(selected: Int, navigation: DockNavigation, onSelect: ((Int) -> Unit)?) {
    val reduced = LocalReduceMotion.current
    val haptic = LocalHapticFeedback.current
    val interactive = onSelect != null
    val select by rememberUpdatedState(onSelect ?: {})
    val inMusic = navigation.inMusic
    val count = navigation.items.size
    val host = navigation.host
    val music = navigation.music
    val entry = navigation.musicIndex.takeIf { it in host.indices } ?: host.lastIndex
    val sharedMusic = navigation.musicIndex in host.indices && music.size > 2
    val sharedIndex = if (!sharedMusic) -1 else if (inMusic) 1 else entry
    var finger by remember(inMusic, count) { mutableStateOf<Int?>(null) }
    val hovered = finger ?: selected
    val motion = if (reduced) snap<Float>() else spring(dampingRatio = .91f, stiffness = 225f, visibilityThreshold = .001f)
    val mode = animateFloatAsState(if (inMusic) 1f else 0f, motion, label = "dockMode")
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = IdjType.dockLabel.copy(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 5.dp)) {
        val width = constraints.maxWidth.toFloat()
        val slot = width / count
        val hostSlot = width / host.size
        val musicSlot = width / music.size
        val anchor = (entry + .5f) * hostSlot
        val labels = remember(measurer, navigation.items.map { it.first }, slot, density) {
            navigation.items.all { (name, _) ->
                val size = measurer.measure(name, style.copy(fontWeight = FontWeight.Bold), softWrap = false).size
                size.width <= slot && size.height <= with(density) { 26.dp.toPx() }
            }
        }
        Box(Modifier.fillMaxSize().pointerInput(inMusic, count, slot, sharedIndex, interactive) {
            if (!interactive) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                fun target(position: Float) = (position / slot - .5f).coerceIn(0f, count - 1f).roundToInt()
                var index = target(down.position.x)
                var dragging = false
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        val delta = change.position - down.position
                        if (!dragging && abs(delta.y) > viewConfiguration.touchSlop && abs(delta.y) > abs(delta.x)) break
                        if (!change.pressed) {
                            change.consume()
                            if (index != 0 && index != sharedIndex && tabVisibility(mode.value, inMusic, index) < .45f) break
                            if (!dragging) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            select(index)
                            break
                        }
                        if (abs(delta.x) > viewConfiguration.touchSlop) dragging = true
                        if (dragging) {
                            change.consume()
                            val current = target(change.position.x)
                            finger = current
                            if (index != current) {
                                index = current
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    }
                } finally {
                    finger = null
                }
            }
        }) {
            for (musicSide in listOf(false, true)) {
                val group = if (musicSide) music else host
                val current = musicSide == inMusic
                val spacing = if (musicSide) musicSlot else hostSlot
                key(musicSide) {
                    group.forEachIndexed { index, item ->
                        if (index == 0 || sharedMusic && index == (if (musicSide) 1 else entry)) return@forEachIndexed
                        val center = (index + .5f) * spacing
                        key(item.first) {
                            DockButton(item.first, hovered == index && current, selected == index, current && interactive, labels, style,
                                onClick = { select(index) }, modifier = Modifier.dockSlot(spacing) {
                                    val amount = tabVisibility(mode.value, musicSide, index)
                                    translationX = lerp(anchor, center, .34f + .66f * amount) - spacing / 2
                                    translationY = (1f - amount) * (if (musicSide) 5.dp else (-4).dp).toPx()
                                    alpha = amount
                                    scaleX = .68f + .32f * amount
                                    scaleY = scaleX
                                }) { item.second(current && hovered == index) }
                        }
                    }
                }
            }
            DockButton(host.first().first, hovered == 0, selected == 0, interactive, labels, style,
                onClick = { select(0) }, modifier = Modifier.dockSlot(slot) {
                    translationX = (lerp(hostSlot, musicSlot, mode.value) - slot) / 2
                }) { MusicDockIcon(MusicGlyph.Home, hovered == 0) }
            if (sharedMusic) {
                val index = sharedIndex
                val label = if (inMusic) music[1].first else host[entry].first
                DockButton(label, hovered == index, selected == index, interactive, labels, style,
                    onClick = { select(index) }, modifier = Modifier.dockSlot(slot) {
                        translationX = lerp(anchor, 1.5f * musicSlot, mode.value) - slot / 2
                    }, labelMode = mode, hostLabel = host[entry].first, musicLabel = music[1].first) {
                    MusicDockIcon(MusicGlyph.Discover, hovered == index, mode)
                }
            }
        }
    }
}

private fun Modifier.dockSlot(width: Float, transform: GraphicsLayerScope.() -> Unit) =
    fillMaxHeight().layout { measurable, constraints ->
        val pixels = width.roundToInt()
        val item = measurable.measure(constraints.copy(minWidth = pixels, maxWidth = pixels))
        layout(pixels, item.height) { item.placeWithLayer(0, 0, layerBlock = transform) }
    }

@Composable
private fun DockButton(
    label: String,
    active: Boolean,
    selected: Boolean,
    enabled: Boolean,
    labels: Boolean,
    style: TextStyle,
    onClick: () -> Unit,
    modifier: Modifier,
    labelMode: State<Float>? = null,
    hostLabel: String = label,
    musicLabel: String = label,
    icon: @Composable () -> Unit,
) {
    val colors = IdjThemeColors
    val reduced = LocalReduceMotion.current
    val lift = animateFloatAsState(if (active) 1f else 0f,
        if (reduced) snap() else spring(dampingRatio = .75f, stiffness = 560f), label = "tabLift")
    val semantics = if (!enabled) Modifier.clearAndSetSemantics { } else Modifier.focusable().clearAndSetSemantics {
        role = Role.Tab
        this.selected = selected
        contentDescription = label
        onClick(label) { onClick(); true }
    }
    Column(modifier.then(semantics).drawBehind {
        if (active && colors.dockSelection.alpha > 0f) {
            val inset = 5.dp.toPx()
            val height = size.height - inset * 2
            drawRoundRect(colors.dockSelection, Offset(0f, inset), Size(size.width, height), CornerRadius(height / 2))
        }
    }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.height(27.dp).graphicsLayer {
            translationY = -1.5.dp.toPx() * lift.value
            scaleX = 1f + .06f * lift.value
            scaleY = scaleX
        }, contentAlignment = Alignment.Center) { icon() }
        if (labels) {
            val color = if (active) colors.accent else LocalHomeWallpaper.current?.lighting?.dockInk ?: colors.secondary
            val labelStyle = if (active) style.copy(fontWeight = FontWeight.Bold) else style
            if (labelMode == null) Text(label, style = labelStyle, color = color, maxLines = 1)
            else Box(contentAlignment = Alignment.Center) {
                Text(hostLabel, Modifier.graphicsLayer { alpha = 1f - labelMode.value.phase(.12f, .52f) }, style = labelStyle, color = color, maxLines = 1)
                Text(musicLabel, Modifier.graphicsLayer { alpha = labelMode.value.phase(.42f, .8f) }, style = labelStyle, color = color, maxLines = 1)
            }
        }
    }
}
