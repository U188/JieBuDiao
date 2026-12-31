package com.iduanju.jiebudiao.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

internal const val HistoryPageSize = 20

@Composable
internal fun rememberClearSearchHistory(onClear: () -> Unit): () -> Unit {
    var confirming by remember { mutableStateOf(false) }
    if (confirming) GlassConfirm({ confirming = false }, "清空搜索历史？", "清空", {
        confirming = false
        onClear()
    }, destructive = true)
    return { confirming = true }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchHistorySection(
    entries: List<String>,
    tag: String,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color = IdjThemeColors.text,
    secondaryColor: Color = IdjThemeColors.secondary,
    chipColor: Color = IdjThemeColors.glass,
    headingStyle: TextStyle = TextStyle(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
    chipHeight: Dp = 48.dp,
) {
    if (entries.isEmpty()) return
    var editing by rememberSaveable(tag) { mutableStateOf(false) }
    var start by rememberSaveable(tag) { mutableIntStateOf(0) }
    val offset = start.coerceAtMost(entries.lastIndex / HistoryPageSize * HistoryPageSize)
    val end = minOf(offset + HistoryPageSize, entries.size)
    val requestClear = rememberClearSearchHistory { onClear(); editing = false }
    Column(modifier.fillMaxWidth().testTag("${tag}History")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("搜索历史", color = textColor, style = headingStyle, modifier = Modifier.weight(1f))
            if (editing) TextButton(onClick = requestClear, modifier = Modifier.heightIn(min = 48.dp).testTag("${tag}HistoryClear")) {
                Text("清空", color = secondaryColor)
            }
            TextButton(onClick = { editing = !editing }, modifier = Modifier.heightIn(min = 48.dp).testTag("${tag}HistoryEdit")) {
                Text(if (editing) "完成" else "编辑", color = secondaryColor)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            entries.subList(offset, end).forEach { term ->
                key(term) {
                    Row(
                        Modifier.widthIn(min = 48.dp, max = 260.dp).clip(CircleShape).background(chipColor)
                            .clickable(role = Role.Button, onClickLabel = if (editing) "删除 $term" else "搜索 $term") {
                                if (editing) onRemove(term) else onPick(term)
                            }
                            .heightIn(min = chipHeight).testTag("${tag}History:$term").padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(term, color = textColor, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                        if (editing) {
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Default.Cancel, null, tint = secondaryColor, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
        if (entries.size > HistoryPageSize) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(enabled = offset > 0, onClick = { start = offset - HistoryPageSize }) { Text("上一页", color = secondaryColor) }
            TextButton(enabled = end < entries.size, onClick = { start = end }) { Text("下一页", color = secondaryColor) }
        }
    }
}
