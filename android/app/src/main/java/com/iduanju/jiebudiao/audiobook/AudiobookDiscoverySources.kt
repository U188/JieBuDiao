package com.iduanju.jiebudiao.audiobook

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.music.AudioSourceSwitch
import com.iduanju.jiebudiao.music.sourceJacketColor
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.PlainIconButton
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.wallHeaderInk

@Composable
internal fun DiscoveryMasthead(
    sources: List<AudioDiscoverySource>, source: AudioDiscoverySource?, expanded: Boolean,
    onShelf: () -> Unit, onToggle: () -> Unit, onSelect: (Int) -> Unit, onSearch: () -> Unit,
) {
    AudiobookMasthead(shelf = false, onSelect = { if (it) onShelf() }) { compact ->
        if (source == null) return@AudiobookMasthead
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BoxWithConstraints(Modifier.weight(1f).padding(start = 6.dp), contentAlignment = Alignment.CenterEnd) {
                AudioSourceSwitch(source.name, "切换听书源", sources.indexOf(source), sources.size, onSelect, onToggle,
                    Modifier.widthIn(min = 48.dp).testTag("audiobookSources").semantics {
                        stateDescription = if (expanded) "已展开" else "已收起"
                    }, expanded, compact, singleJacket = audiobookLayout().textOnlyReaders || maxWidth < 110.dp) { slot, placement ->
                    SourceJacket(slot, placement.size(16.dp, 20.dp).border(1.dp, IdjThemeColors.bg, RoundedCornerShape(2.dp)))
                }
            }
            PlainIconButton(Icons.Rounded.Search, "搜索书名、作者、主播", Modifier.size(48.dp),
                tint = IdjThemeColors.text.wallHeaderInk(trailing = true), iconSize = 22.dp, onClick = onSearch)
        }
    }
}

@Composable
internal fun Modifier.discoveryEntrance(page: Boolean): Modifier {
    if (LocalReduceMotion.current) return this
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(if (page) 250 else 280, easing = LinearOutSlowInEasing)) }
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
internal fun DiscoverySourceSheet(
    sources: List<AudioDiscoverySource>, source: AudioDiscoverySource, label: (AudioDiscoverySource) -> String,
    onSelect: (Int) -> Unit, onDismiss: () -> Unit, onManage: () -> Unit,
) {
    val colors = IdjThemeColors
    DiscoverySheet("选择听书源", onDismiss) {
        LazyColumn(Modifier.weight(1f, fill = false).selectableGroup(),
            state = rememberLazyListState(sources.indexOf(source).coerceAtLeast(0))) {
            itemsIndexed(sources, key = { _, option -> option.id }) { index, option ->
                val selected = option == source
                if (index > 0) Hairline()
                Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) { onSelect(index) }
                    .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    SourceJacket(index, Modifier.size(31.dp, 40.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(option.name, style = audiobookListTitle, color = if (selected) colors.accent else colors.text,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                        val note = label(option)
                        if (note.isNotBlank()) Text(note, style = audiobookByline, color = colors.secondary)
                    }
                    if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(21.dp), tint = colors.accent)
                }
            }
        }
        Row(Modifier.align(Alignment.CenterHorizontally).padding(top = 14.dp).clip(CircleShape)
            .background(colors.selectionFill).clickable(role = Role.Button, onClick = onManage)
            .heightIn(min = 48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("管理听书源", style = IdjType.action, color = colors.accent)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(16.dp), tint = colors.accent)
        }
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
