package com.iduanju.jiebudiao.audiobook

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.iduanju.jiebudiao.music.AudioSourceSwitch
import com.iduanju.jiebudiao.music.sourceJacketColor
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun DiscoveryMasthead(
    sources: List<AudioDiscoverySource>, source: AudioDiscoverySource?, expanded: Boolean,
    onShelf: () -> Unit, onToggle: () -> Unit, onSelect: (Int) -> Unit,
) {
    val metrics = LocalLayoutMetrics.current
    val compact = metrics.widthDp.coerceAtMost(520) <= 336 * LocalDensity.current.fontScale
    Row(Modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(min = if (metrics.heightDp <= 450) 48.dp else 60.dp)
        .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        AudiobookTabs(false, { if (it) onShelf() }, small = compact)
        if (source == null) return@Row
        Spacer(Modifier.weight(1f))
        AudioSourceSwitch(source.name, "切换听书源", sources.indexOf(source), sources.size, onSelect, onToggle,
            Modifier.padding(start = 10.dp).testTag("audiobookSources").semantics {
                stateDescription = if (expanded) "已展开" else "已收起"
            }, expanded, compact) { slot, placement ->
            SourceJacket(slot, placement.size(21.dp, 27.dp).border(1.dp, IdjThemeColors.bg, RoundedCornerShape(2.dp)))
        }
    }
}

@Composable
internal fun Modifier.discoveryEntrance(page: Boolean): Modifier {
    if (LocalReduceMotion.current) return this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(if (page) 250 else 230, easing = LinearOutSlowInEasing)) }
    return graphicsLayer {
        val remaining = 1f - progress.value
        if (page) {
            transformOrigin = TransformOrigin(0f, .5f)
            cameraDistance = 800f * density
            rotationY = -42f * remaining
            alpha = 1f - .65f * remaining
        } else {
            transformOrigin = TransformOrigin(.87f, 0f)
            scaleX = 1f - .16f * remaining
            scaleY = scaleX
            translationY = -8.dp.toPx() * remaining
            alpha = progress.value
        }
    }
}

@Composable
internal fun DiscoverySourceRack(
    sources: List<AudioDiscoverySource>, source: AudioDiscoverySource, label: (AudioDiscoverySource) -> String,
    onSelect: (Int) -> Unit, onDismiss: () -> Unit, onManage: () -> Unit,
) {
    val colors = IdjThemeColors
    BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding()) {
        val width = maxWidth
        val height = maxHeight
        val rackWidth = minOf(width, 520.dp)
        val bookHeight = (rackWidth * .25f).coerceIn(74.dp, 105.dp)
        val space = rackWidth - 32.dp
        val tile = if (sources.size > 3) space * .28f else (space - 10.dp * (sources.size - 1)) / sources.size
        Popup(alignment = Alignment.TopStart, properties = PopupProperties(dismissOnClickOutside = false)) {
            Box(Modifier.size(width, height), contentAlignment = Alignment.TopCenter) {
                Spacer(Modifier.matchParentSize().background(Color(0x38162937))
                    .clickable(interactionSource = null, indication = null, onClick = onDismiss)
                    .semantics { contentDescription = "收起听书源" })
                Column(Modifier.width(rackWidth).discoveryEntrance(page = false)
                    .shadow(16.dp, RoundedCornerShape(bottomStart = 25.dp, bottomEnd = 25.dp)).background(colors.bg)
                    .verticalScroll(rememberScrollState()).semantics { paneTitle = "切换听书源" },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.fillMaxWidth().height(23.dp + bookHeight)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, colors.accent.copy(.1f)))))
                        Spacer(Modifier.padding(horizontal = 10.dp).offset(y = 23.dp + bookHeight).fillMaxWidth()
                            .height(7.dp).shadow(5.dp, CircleShape).background(colors.hairline).padding(bottom = 2.dp)
                            .background(colors.surface, CircleShape))
                        val start = (sources.indexOf(source) - 1).coerceAtLeast(0)
                        LazyRow(Modifier.fillMaxWidth().selectableGroup(), state = rememberLazyListState(start),
                            contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(sources, key = { _, option -> option.id }) { index, option ->
                                SourceBook(index, option.name, label(option), option == source, bookHeight,
                                    Modifier.width(tile)) { onSelect(index) }
                            }
                        }
                    }
                    Row(Modifier.padding(vertical = 3.dp).clickable(role = Role.Button, onClick = onManage)
                        .heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("管理听书源", style = IdjType.action, fontSize = 13.sp, color = colors.accent)
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(16.dp), tint = colors.accent)
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceBook(
    index: Int, name: String, note: String, selected: Boolean, height: Dp, modifier: Modifier, onSelect: () -> Unit,
) {
    val colors = IdjThemeColors
    Column(modifier.selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(top = 23.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(height * .77f, height).graphicsLayer {
            transformOrigin = TransformOrigin(.5f, 1f)
            if (selected) {
                translationY = -5.dp.toPx()
                scaleX = 1.1f
                scaleY = scaleX
            } else {
                cameraDistance = 300f * density
                rotationY = -13f
                rotationZ = when (index % 3) { 0 -> 6f; 1 -> -4f; else -> -7f }
            }
        }) {
            Spacer(Modifier.matchParentSize().offset(4.dp, 2.dp).shadow(5.dp, RoundedCornerShape(5.dp)).background(colors.ornamentGold))
            Spacer(Modifier.matchParentSize().offset(2.dp, 1.dp).background(colors.surface, RoundedCornerShape(5.dp)))
            SourceJacket(index, Modifier.matchParentSize())
            if (selected) Icon(Icons.Rounded.Check, null, Modifier.align(Alignment.TopEnd).offset(8.dp, (-8).dp)
                .size(21.dp).background(colors.accent, CircleShape).padding(3.dp), tint = colors.onAccent)
        }
        Text(name, Modifier.padding(top = 20.dp), style = IdjType.action, textAlign = TextAlign.Center,
            color = if (selected) colors.accent else colors.text, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (note.isNotBlank()) Text(note, Modifier.padding(top = 2.dp), style = IdjType.meta, color = colors.secondary,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SourceJacket(index: Int, modifier: Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(4, 10, 10, 4))) {
        val width = size.width
        val height = size.height
        drawRect(sourceJacketColor(index))
        drawRect(Brush.linearGradient(listOf(Color.White.copy(.2f), Color.Transparent)))
        drawCircle(Color(0xFFFFEBBF), width * .16f, Offset(width * .64f, height * .38f))
        drawPath(Path().apply {
            moveTo(0f, height * .81f); lineTo(width, height * .42f); lineTo(width, height); lineTo(0f, height); close()
        }, Color(0x4A102E46))
        drawPath(Path().apply {
            moveTo(0f, height * .48f); lineTo(width, height * .83f); lineTo(width, height); lineTo(0f, height); close()
        }, Color(0x66062637))
        drawRect(Brush.horizontalGradient(0f to Color(0x22000000), .06f to Color(0x33FFFFFF),
            .09f to Color(0x2B0B1823), .12f to Color.Transparent))
    }
}
