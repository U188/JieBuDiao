package com.iduanju.jiebudiao.music

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjColors
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.delay

@Composable
internal fun <Option : Any> MusicChoiceGrid(
    options: List<Option>, selected: Option?, label: (Option) -> String,
    detail: (Option) -> String = { "" }, colors: IdjColors = IdjThemeColors, modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null, enabled: Boolean = true, onSelect: (Option) -> Unit,
) {
    val reduced = LocalReduceMotion.current
    var pending by remember(options) { mutableStateOf<Option?>(null) }
    pending?.let { choice ->
        LaunchedEffect(choice) {
            delay(160)
            onSelect(choice)
            onDismiss?.invoke()
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth().selectableGroup()) {
        val width = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = when {
            options.size == 1 || width < 236.dp -> 1
            width >= 436.dp && options.size != 4 && options.size >= 3 -> 3
            else -> 2
        }
        val rows = remember(options, columns) { options.chunked(columns) }
        val row: @Composable (List<Option>) -> Unit = { group ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                group.forEach { option ->
                    val active = option == (pending ?: selected)
                    ChoiceTile(Modifier.weight(1f), label(option), detail(option), active, colors, enabled) {
                        if (onDismiss == null || reduced || option == selected) {
                            onSelect(option)
                            onDismiss?.invoke()
                        } else pending = option
                    }
                }
                repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        val gaps = Arrangement.spacedBy(9.dp)
        if (constraints.hasBoundedHeight) {
            val initial = options.indexOfFirst { it == selected }.coerceAtLeast(0) / columns
            LazyColumn(state = rememberLazyListState(initial), verticalArrangement = gaps) {
                items(rows) { row(it) }
            }
        } else Column(verticalArrangement = gaps) { rows.forEach { row(it) } }
    }
}

@Composable
private fun ChoiceTile(modifier: Modifier, label: String, note: String, active: Boolean, colors: IdjColors, enabled: Boolean, onClick: () -> Unit) {
    val reduced = LocalReduceMotion.current
    val fill by animateColorAsState(if (active) colors.selectionFill else colors.bg,
        if (reduced) snap() else tween(140), label = "choiceFill")
    val check = animateFloatAsState(if (active) 1f else 0f,
        if (reduced) snap() else tween(145), label = "choiceCheck")
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.fillMaxHeight().heightIn(min = 50.dp).clip(shape).background(fill)
        .border(1.dp, if (active) colors.accent else colors.hairline, shape)
        .selectable(active, enabled = enabled, role = Role.RadioButton, onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(label, Modifier.weight(1f), color = if (active) colors.accent else colors.text,
                style = IdjType.action.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Filled.Check, null, Modifier.size(18.dp).graphicsLayer {
                alpha = check.value
                scaleX = .5f + check.value * .5f
                scaleY = scaleX
            }.background(colors.accent, CircleShape).padding(2.dp), tint = colors.onAccent)
        }
        if (note.isNotBlank()) Text(note, style = IdjType.meta, color = colors.secondary)
    }
}
