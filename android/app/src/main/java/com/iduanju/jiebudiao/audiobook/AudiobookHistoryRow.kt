package com.iduanju.jiebudiao.audiobook

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.music.AudioPlayPauseButton
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.GlassToast
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun AudiobookHistoryRow(
    entry: ListeningEntry, width: Dp, compact: Boolean, first: Boolean, last: Boolean,
    firstDay: Boolean, available: Boolean, checked: Boolean?, onSelect: (Boolean) -> Unit,
) {
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    val book = entry.book
    val route = audiobookDetailRoute(book)
    val side = (width * .036f).coerceIn(14.dp, 17.dp)
    val jacket = (width * .174f).coerceIn(58.dp, 74.dp)
    val top = if (first) 18.dp else 0.dp
    val bottom = if (last) 18.dp else 0.dp
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    val editing = checked != null
    val select = if (checked == null) Modifier else Modifier.toggleable(checked, role = Role.Checkbox, onValueChange = onSelect)
    val detail = if (editing) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "查看${entry.name}详情") { go(route) }
    Column(Modifier.fillMaxWidth().then(if (firstDay) Modifier.dropShadow(shape, audiobookPanelShadow) else Modifier)
        .clip(shape).background(colors.surface)
        .background(if (checked == true) colors.accent.copy(alpha = .08f) else Color.Transparent)
        .then(select).padding(horizontal = side)) {
        if (!first) Hairline()
        Row(Modifier.fillMaxWidth().padding(top = 15.dp), horizontalArrangement = Arrangement.spacedBy(if (width <= 350.dp) 8.dp else 11.dp)) {
            AudiobookJacket(book, Modifier.width(jacket).then(detail), thumb = jacket)
            Column(Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(detail)) {
                    Text(book.title, color = colors.text, style = audiobookListTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    if (compact) {
                        if (entry.credit.isNotBlank()) Text(entry.credit, Modifier.padding(bottom = 4.dp), style = audiobookByline,
                            color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(entry.source, style = IdjType.meta, color = colors.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (entry.credit.isNotBlank()) {
                                Text(entry.credit, Modifier.weight(1f, fill = false), style = audiobookByline, color = colors.secondary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(" · ", style = IdjType.meta, color = colors.tertiary)
                            }
                            Text(entry.source, Modifier.widthIn(max = width * .26f), style = IdjType.meta, color = colors.tertiary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (!compact) HistoryChapter(entry, available, editing)
            }
            Column(Modifier.widthIn(min = 48.dp).heightIn(min = maxOf(96.dp, jacket * 1.37f)),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
                Text(entry.clock, Modifier.padding(top = 2.dp), color = colors.tertiary, style = IdjType.meta, maxLines = 1)
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    when {
                        checked != null -> Icon(if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            null, tint = if (checked) colors.accent else colors.tertiary)
                        !available -> Icon(Icons.Rounded.ErrorOutline, "来源失效", tint = colors.warning)
                        else -> HistoryPlay(entry, firstDay && first)
                    }
                }
            }
        }
        if (compact) HistoryChapter(entry, available, editing)
        HistoryPosition(entry, available, editing, compact)
        Spacer(Modifier.height(3.dp))
    }
}

@Composable
private fun HistoryChapter(entry: ListeningEntry, available: Boolean, editing: Boolean) {
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    val tint = if (available) colors.accent else colors.secondary
    val link = if (!available || editing) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "定位${entry.name}章节") {
        go(audiobookDetailRoute(entry.book) + "?directory=true&chapter=${Uri.encode(entry.record.chapterId)}")
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(link), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, null, Modifier.size(16.dp), tint = tint)
        Text(entry.record.chapterTitle.ifBlank { "章节目录" }, color = tint, style = IdjType.action, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HistoryPlay(entry: ListeningEntry, latest: Boolean) {
    val colors = IdjThemeColors
    val player = IdjApp.instance.audiobookPlayer
    val current = player.isCurrent(entry.record)
    val playing = current && player.playing
    val loading = current && player.loading
    val action = when {
        loading -> "取消加载"
        playing -> "暂停"
        current && player.error != null -> "重试"
        else -> "继续听"
    }
    val highlight = latest || playing
    AudioPlayPauseButton(playing, loading, action + entry.name,
        background = if (highlight) colors.accent else colors.selectionFill,
        tint = if (highlight) colors.onAccent else colors.accent) {
        if (playing || loading) player.pause() else player.start(entry.record, rewind = false)
    }
}

@Composable
private fun HistoryPosition(entry: ListeningEntry, available: Boolean, editing: Boolean, compact: Boolean) {
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    val player = IdjApp.instance.audiobookPlayer
    val record = entry.record
    val current = player.isCurrent(record) && !player.loading && (!record.completed || player.playing) && player.error == null
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
        AudiobookProgressLine(record, current, Modifier.weight(1f))
        if (!editing && available) {
            val canRewind = if (current) remember(player) { derivedStateOf { player.positionMs > 0 } }.value else record.positionMs > 0
            val tint = if (canRewind) colors.accent else colors.disabled
            Row(Modifier.heightIn(min = 48.dp).clickable(enabled = canRewind, role = Role.Button) {
                val target = player.start(record, rewind = true)
                GlassToast.show("从 ${audioTime(target)} 回听")
            }.semantics { contentDescription = "回听 15 秒，${entry.name}" }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Icon(Icons.Rounded.History, null, Modifier.size(17.dp), tint = tint)
                Text("回听 15 秒", style = IdjType.action, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tint)
            }
        } else if (!editing) {
            Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "管理听书源") { go("plugins") },
                contentAlignment = Alignment.Center) {
                Text("管理听书源", style = IdjType.action, color = colors.warning)
            }
        }
    }
}
