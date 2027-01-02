package com.iduanju.jiebudiao.ui.components

import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.wallHeaderInk

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlin.math.abs

@Composable
internal fun Modifier.cycleOnSwipe(index: Int, count: Int, threshold: Dp, onSelect: (Int) -> Unit): Modifier {
    if (count < 2 || index < 0) return this
    val select by rememberUpdatedState(onSelect)
    return pointerInput(index, count, threshold) {
        var distance = 0f
        detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
            if (abs(distance) >= threshold.toPx()) {
                val step = if (distance < 0) 1 else -1
                select((index + step + count) % count)
            }
        }) { change, delta ->
            change.consume()
            distance += delta
        }
    }
}

@Composable
internal fun StackedSourceSwitch(
    name: String, action: String, index: Int, count: Int, onSelect: (Int) -> Unit, onClick: () -> Unit,
    modifier: Modifier = Modifier, expanded: Boolean = false, compact: Boolean = false, muted: Boolean = false,
    stack: @Composable () -> Unit,
) {
    val colors = IdjThemeColors
    Row(modifier.heightIn(min = 48.dp).cycleOnSwipe(index, count, 32.dp, onSelect).pressClick(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 7.dp), verticalAlignment = Alignment.CenterVertically) {
        stack()
        val detail = colors.secondary.wallHeaderInk(WallRole.Detail, trailing = true)
        Text(name, Modifier.weight(1f, fill = false), style = if (muted) IdjType.meta else IdjType.action,
            color = if (muted) detail else colors.text.wallHeaderInk(trailing = true), maxLines = 1, overflow = TextOverflow.Ellipsis)
        val turn by animateFloatAsState(if (expanded) 180f else 0f, tween(if (LocalReduceMotion.current) 0 else 200), label = "sourceArrow")
        Icon(Icons.Filled.KeyboardArrowDown, action, Modifier.size(16.dp).rotate(turn), tint = detail)
    }
}
