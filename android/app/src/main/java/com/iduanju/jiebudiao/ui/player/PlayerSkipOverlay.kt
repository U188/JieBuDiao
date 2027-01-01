package com.iduanju.jiebudiao.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.GlassMenu
import com.iduanju.jiebudiao.ui.components.GlassMenuDivider
import com.iduanju.jiebudiao.ui.components.GlassMenuItem
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.mediaColors

@Composable
internal fun SkipOverlay(session: PlayerSession, chrome: Boolean, landscape: Boolean, modifier: Modifier) {
    val skip = session.skip
    if (!skip.available || !session.firstFrame || session.error != null || session.ended) return
    val countdown by remember(skip) { derivedStateOf { skip.countdown } }
    val marker by remember(session) { derivedStateOf { EpisodeMarks.markerAt(session.clock.pos, session.clock.dur) } }
    val part = skip.editing ?: marker.takeIf { chrome }
    val notice = skip.notice
    val seconds = countdown
    if (part == null && notice == null && seconds == null) return
    Box(
        modifier.navigationBarsPadding().displayCutoutPadding()
            .padding(horizontal = if (landscape) 20.dp else 14.dp)
            .padding(bottom = when { !chrome -> 18.dp; landscape -> 100.dp; else -> 190.dp })
            .widthIn(max = if (landscape) 900.dp else 484.dp).fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(Modifier.background(mediaColors.bg.copy(alpha = mediaColors.textVeil), CircleShape)) {
            when {
                skip.editing == null && seconds != null -> SkipMessage("${seconds} 秒后播放下一集", "继续观看", skip::continueWatching)
                notice != null && skip.editing == null -> SkipMessage(notice.text, notice.action) {
                    skip.notice = null
                    notice.onClick()
                }
                part != null -> SkipMarker(session, part)
            }
        }
    }
}

@Composable
private fun SkipMarker(session: PlayerSession, part: SkipPart) {
    val skip = session.skip
    val length = skip.marks[part]
    val marked = length > 0L
    val label = if (marked) part.title else "设为${part.title}"
    LandChip(Icons.Filled.Flag, label, if (marked) fmtClock(length) else null, false, true,
        onLongClick = if (marked) ({ skip.clear(part) }) else null,
    ) { if (marked) skip.editing = part else skip.markHere(part) }
    if (!marked) return
    DisposableEffect(skip) { onDispose { skip.editing = null } }
    GlassMenu(expanded = skip.editing == part, onDismissRequest = { skip.editing = null }) {
        val colors = IdjThemeColors
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            AdjustSecond("−1s", "${part.title}减少一秒", length >= 2_000L) { skip.adjust(part, -1_000L) }
            Text(fmtClock(length), color = colors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            AdjustSecond("+1s", "${part.title}增加一秒", length + 1_000L <= EpisodeMarks.limit(session.clock.dur)) { skip.adjust(part, 1_000L) }
        }
        GlassMenuDivider()
        GlassMenuItem("重新标记${part.title}") { skip.markHere(part) }
        GlassMenuItem("清除${part.title}", destructive = true, staggerIndex = 1) { skip.clear(part) }
    }
}

@Composable
private fun AdjustSecond(text: String, label: String, enabled: Boolean, action: () -> Unit) {
    val colors = IdjThemeColors
    Box(Modifier.size(48.dp).pressClick(enabled = enabled, label = label, onClick = action), contentAlignment = Alignment.Center) {
        Text(text, color = if (enabled) colors.accent else colors.disabled, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SkipMessage(message: String, action: String, onClick: () -> Unit) {
    val colors = mediaColors
    Row(Modifier.border(1.dp, colors.glassBorder, CircleShape).heightIn(min = 44.dp)
        .semantics { liveRegion = LiveRegionMode.Polite }.pressClick(label = "$message，$action", onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(message, Modifier.weight(1f, fill = false), color = colors.text, fontSize = 13.sp)
        Text(action, color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
