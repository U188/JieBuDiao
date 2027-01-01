package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlin.math.abs

private val LazyListLayoutInfo.middle: Int get() = (viewportStartOffset + viewportEndOffset) / 2

private suspend fun LazyListState.centerLine(index: Int, smooth: Boolean) {
    if (!smooth || layoutInfo.visibleItemsInfo.none { it.index == index }) scrollToItem(index)
    val info = layoutInfo
    val row = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    val offset = (row.offset + row.size / 2 - info.middle).toFloat()
    if (smooth) animateScrollBy(offset) else scrollBy(offset)
}

@Composable
internal fun MusicM2Lyrics(
    player: MusicPlayerController, track: MusicTrack, failed: Boolean, browsing: MutableState<Boolean>,
    translated: Boolean, romanized: Boolean, toggleTranslation: () -> Unit, toggleRomaji: () -> Unit, onCover: () -> Unit,
) {
    val colors = IdjThemeColors
    val lines = player.lyrics
    if (lines.isEmpty()) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
            Icon(Icons.Filled.MusicNote, null, Modifier.size(38.dp), tint = colors.accent)
            Text(when {
                player.isLoading -> "正在加载歌曲"
                failed -> "播放失败"
                player.lyricsLoading -> "正在读取歌词"
                track.extraMeta?.get("instrumental") == "true" -> "纯音乐"
                else -> "这首歌暂无歌词"
            }, color = colors.secondary, fontSize = 16.sp)
            TextButton(onClick = { if (failed) player.play(track) else onCover() }) {
                Text(if (failed) "重试播放" else "返回封面", color = colors.accent)
            }
        }
        return
    }
    val reduced = LocalReduceMotion.current
    val hasTranslation = remember(lines) { lines.any { !it.translation.isNullOrBlank() } }
    val hasRomaji = remember(lines) { lines.any { !it.romaji.isNullOrBlank() } }
    val timed = lines.first().timed
    val active = if (timed) player.activeLyricIndex.coerceIn(lines.indices) else -1
    val canJump = timed && player.seekableDuration(track, failed) > 0
    val list = rememberLazyListState()
    val cursor by remember(list) {
        derivedStateOf {
            val info = list.layoutInfo
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - info.middle) }?.index
        }
    }
    val free = timed && browsing.value
    val picked = if (free) (cursor ?: active).coerceIn(lines.indices) else active
    val connection = remember(browsing, timed) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (timed && source == NestedScrollSource.UserInput && available.y != 0f) browsing.value = true
                return Offset.Zero
            }
        }
    }
    fun jump(index: Int) {
        if (!canJump || player.currentTrack?.id != track.id || player.lyrics !== lines) return
        player.seekTo(lines[index].time)
        browsing.value = false
    }
    Column(Modifier.fillMaxSize().padding(vertical = 6.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val inset = if (timed) maxHeight / 2 else 12.dp
            var previous by remember(browsing, lines, inset, translated, romanized) { mutableIntStateOf(-1) }
            LaunchedEffect(browsing, free, active, lines, inset, translated, romanized) {
                if (!timed) {
                    list.scrollToItem(0)
                } else if (free) {
                    previous = -1
                } else {
                    list.centerLine(active, !reduced && previous >= 0 && active == previous + 1 && player.isPlaying)
                    previous = active
                }
            }
            LazyColumn(Modifier.fillMaxSize().nestedScroll(connection), state = list, contentPadding = PaddingValues(vertical = inset)) {
                itemsIndexed(lines, key = { index, line -> "$index:${line.id}" }) { index, line ->
                    val selected = picked == index
                    val live = active == index
                    val ink = if (!timed || selected) colors.text else if (live) colors.accent else colors.secondary
                    val fill = if (selected) Modifier.background(Brush.horizontalGradient(listOf(colors.accentSoft, Color.Transparent)),
                        RoundedCornerShape(6.dp)) else Modifier
                    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(fill)
                        .semantics { if (live) stateDescription = "当前歌词" }
                        .then(if (canJump) Modifier.clickable(onClickLabel = "跳到 ${fmtSec(line.time)}") { jump(index) } else Modifier),
                        contentAlignment = Alignment.CenterStart) {
                        if (selected || live) Spacer(Modifier.size(if (selected) 3.dp else 6.dp, if (selected) 22.dp else 6.dp)
                            .background(colors.accent, CircleShape))
                        Column(Modifier.padding(start = 13.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val strong = selected && !free
                            Text(line.text, color = ink, fontSize = if (strong) 21.sp else 17.sp,
                                lineHeight = if (strong) 32.sp else 26.sp, fontWeight = if (selected || live) FontWeight.Bold else FontWeight.Normal)
                            val detail = if (selected) colors.accent else ink
                            if (translated) line.translation?.takeIf { it.isNotBlank() }?.let { Text(it, color = detail, fontSize = 14.sp, lineHeight = 21.sp) }
                            if (romanized) line.romaji?.takeIf { it.isNotBlank() }?.let { Text(it, color = detail, fontSize = 14.sp, lineHeight = 21.sp) }
                        }
                    }
                }
            }
        }
        if (free || hasTranslation || hasRomaji || !canJump) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                if (free) {
                    TextButton(onClick = { browsing.value = false }, modifier = Modifier.weight(1f, fill = false)) {
                        Icon(Icons.Filled.MyLocation, null, Modifier.size(17.dp), tint = colors.accent)
                        Spacer(Modifier.width(5.dp))
                        Text("回到当前", color = colors.accent, fontSize = 14.sp)
                    }
                    if (canJump) Box(Modifier.heightIn(min = 48.dp).background(colors.selectionFill, CircleShape)
                        .clickable { jump(picked) }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                        Text("跳到 ${fmtSec(lines[picked].time)}", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Text(when { !timed -> "纯文本 · 无时间轴"; canJump -> "同步歌词"; else -> "仅跟随" }, Modifier.weight(1f), color = colors.secondary,
                        fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (hasTranslation) LyricOption("译文", translated, toggleTranslation)
                    if (hasRomaji) LyricOption("音译", romanized, toggleRomaji)
                }
            }
        }
    }
}

@Composable
private fun LyricOption(label: String, enabled: Boolean, toggle: () -> Unit) {
    val colors = IdjThemeColors
    Box(Modifier.sizeIn(minWidth = 50.dp, minHeight = 48.dp).toggleable(enabled) { toggle() }
        .padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (enabled) colors.accent else colors.secondary, fontSize = 14.sp,
            fontWeight = if (enabled) FontWeight.Bold else FontWeight.Medium)
        if (enabled) Spacer(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(26.dp, 2.dp).background(colors.accent))
    }
}
