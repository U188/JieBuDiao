package com.iduanju.jiebudiao.music

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.components.pressLongClick
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlin.math.abs

private val versionSuffix = Regex("""\s*[（(]([^()（）]+)[）)]\s*$""")
private val recordingTag = Regex("""版|现场|不插电|伴奏|纯音乐|\b(live|demo|mix|remix|acoustic|instrumental|version|edit|remaster(?:ed)?)\b""", RegexOption.IGNORE_CASE)

internal class MusicM3Recording(val track: MusicTrack, val source: MusicCatalogSource) {
    private val suffix = versionSuffix.find(track.title)?.takeIf {
        it.range.first > 0 && recordingTag.containsMatchIn(it.groupValues[1])
    }
    val version = suffix?.groupValues?.get(1)?.trim()
        ?: track.extraMeta?.get("versionName").orEmpty().trim()
    val title = suffix?.let { track.title.take(it.range.first) } ?: track.title
    val label = joined(title, version, track.artist)
    val duration = if (track.duration > 0) track.formattedDuration else ""
    fun matches(other: MusicM3Recording) = source == other.source && track.id == other.track.id
    fun current(): Boolean {
        val player = IdjApp.instance.musicPlayer
        val sessionTrack = player.currentTrack ?: return false
        return player.hasActiveSession && track.samePlaylistRecording(sessionTrack)
    }
}

private fun joined(vararg values: String) = values.filter { it.isNotBlank() }.joinToString(" · ")

internal fun playM3Recording(record: MusicM3Recording, queue: List<MusicTrack>) {
    val player = IdjApp.instance.musicPlayer
    if (record.current()) player.togglePlayPause() else player.play(record.track, queue)
}

@Composable
private fun M3Sleeve(track: MusicTrack, size: Dp, modifier: Modifier = Modifier) {
    val colors = IdjThemeColors
    Box(modifier.width(size * 1.16f).height(size), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.align(Alignment.CenterEnd).size(size * .92f)
            .background(Brush.sweepGradient(listOf(colors.mediaBase, colors.secondary, colors.mediaBase,
                colors.secondary, colors.mediaBase)), CircleShape), contentAlignment = Alignment.Center) {
            for (factor in listOf(.93f, .84f, .75f)) {
                Box(Modifier.fillMaxSize(factor).border(1.dp, colors.mediaInk.copy(alpha = .17f), CircleShape))
            }
        }
        YMCoverImage(track.coverURL, Modifier.size(size), corner = (size * .13f).coerceIn(10.dp, 14.dp))
    }
}

@Composable
internal fun M3Folio(editions: List<MusicM3Recording>, open: () -> Unit) {
    val colors = IdjThemeColors
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp).spreadShadow(shape, 6.dp, 18.dp, .12f).clip(shape)
        .background(Brush.horizontalGradient(listOf(colors.selectionFill, colors.surface)))
        .pressClick(onClick = open).padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Box(Modifier.size(78.dp, 48.dp), contentAlignment = Alignment.CenterStart) {
            for (index in minOf(2, editions.lastIndex) downTo 0) {
                YMCoverImage(editions[index].track.coverURL,
                    Modifier.offset(x = (32 - 16 * index).dp, y = if (index == 1) (-3).dp else 0.dp)
                        .rotate(10f - index * 11f).size(42.dp).border(1.dp, colors.surface, RoundedCornerShape(6.dp)), corner = 6.dp)
            }
        }
        Column(Modifier.weight(1f)) {
            Text("同名唱片夹", style = MusicType.section, color = colors.text)
            Text("${editions.size} 条录音 · ${editions.first().title}", style = IdjType.meta, color = colors.secondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("翻看", style = IdjType.action, color = colors.accent)
    }
}

@Composable
private fun RowScope.M3Caption(
    title: String, by: String, source: String, detail: String, version: String = "", active: Boolean = false,
) {
    val colors = IdjThemeColors
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false), style = MusicType.row,
                color = if (active) colors.accent else colors.text,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (version.isNotBlank()) Text(version, Modifier.padding(start = 6.dp).widthIn(max = 94.dp)
                .background(colors.selectionFill, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                color = colors.accent, style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (by.isNotBlank()) Text(by, color = colors.secondary, style = MusicType.credit, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(6.dp).background(colors.accent, CircleShape))
            Text(source, Modifier.weight(1f), style = IdjType.meta, color = colors.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, style = IdjType.meta, color = colors.tertiary)
        }
    }
}

@Composable
internal fun M3SongRow(
    record: MusicM3Recording, comparing: Boolean, pinned: Boolean,
    onSelect: () -> Unit, onInfo: () -> Unit, onMenu: () -> Unit,
) {
    val colors = IdjThemeColors
    val current = record.current()
    val playing = current && IdjApp.instance.musicPlayer.isPlaying
    val size = if (LocalDensity.current.fontScale > 1.25f) 48.dp else 56.dp
    val label = when {
        pinned -> "取消参照"
        comparing -> "选择录音"
        playing -> "暂停"
        else -> "播放"
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).pressLongClick(scale = .985f, label = label, longLabel = "歌曲操作",
            onLongClick = onMenu, onClick = onSelect).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box {
                M3Sleeve(record.track, size)
                if (current || pinned) Box(Modifier.size(size).background(colors.mediaBase.copy(alpha = .55f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(when {
                        pinned -> Icons.Filled.Check
                        playing -> Icons.Filled.Pause
                        else -> Icons.Filled.PlayArrow
                    }, null, tint = colors.mediaInk)
                }
            }
            M3Caption(record.title, joined(record.track.artist, record.track.album), record.source.name,
                record.duration, record.version, current || pinned)
        }
        if (comparing) IconButton(onSelect) {
            Icon(if (pinned) Icons.Filled.Check else Icons.Filled.Add, label, tint = colors.accent)
        } else IconButton(onInfo) {
            Icon(Icons.Filled.Info, "歌曲信息，${record.label}", tint = colors.secondary)
        }
    }
    M3Divider()
}

@Composable
internal fun M3PlaylistRow(playlist: MusicPlaylist, source: String, modifier: Modifier, onOpen: () -> Unit) {
    val colors = IdjThemeColors
    Row(modifier.fillMaxWidth().pressClick(onClick = onOpen).padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(64.dp, 62.dp)) {
            Box(Modifier.offset(x = 6.dp).size(44.dp).background(colors.accentSoft, RoundedCornerShape(10.dp)))
            Box(Modifier.offset(3.dp, 3.dp).size(50.dp).background(colors.accentLine, RoundedCornerShape(10.dp)))
            YMCoverImage(playlist.displayCoverURL, Modifier.offset(y = 6.dp).size(56.dp), corner = 10.dp)
        }
        M3Caption(playlist.name, playlist.subtitle.ifBlank { playlist.playCountText.orEmpty() }, source,
            if (playlist.displayTrackCount > 0) "${playlist.displayTrackCount} 首" else "")
        Icon(Icons.AutoMirrored.Filled.QueueMusic, null, Modifier.padding(end = 9.dp).size(21.dp), tint = colors.accent)
    }
    M3Divider()
}

@Composable
private fun M3Divider() {
    Box(Modifier.padding(start = 77.dp).fillMaxWidth().height(1.dp).background(IdjThemeColors.hairline))
}

@Composable
internal fun M3Action(text: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = IdjThemeColors
    Box(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
        .background(if (primary) colors.accent else colors.selectionFill).pressClick(enabled = enabled, onClick = onClick)
        .padding(horizontal = 8.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
        Text(text, color = if (primary) colors.onAccent else colors.accent, style = IdjType.action, textAlign = TextAlign.Center)
    }
}

@Composable
private fun M3Play(record: MusicM3Recording, queue: List<MusicTrack>, modifier: Modifier) {
    val player = IdjApp.instance.musicPlayer
    val loading = record.current() && player.isLoading
    val action = when {
        !record.current() -> "播放"
        loading -> "正在加载"
        player.musicM2Failed(record.track) -> "重试播放"
        player.isPlaying -> "暂停"
        else -> "继续"
    }
    val label = "$action，${record.label}，${record.source.name}"
    M3Action(action, modifier.semantics { contentDescription = label }, primary = true, enabled = !loading) { playM3Recording(record, queue) }
}

@Composable
internal fun M3FlipSheet(
    editions: List<MusicM3Recording>, mark: MusicM3SearchPosition, queue: List<MusicTrack>, reference: MusicM3Recording?,
    onDismiss: () -> Unit, onChoose: (MusicM3Recording) -> Unit,
) {
    val colors = IdjThemeColors
    val reduced = LocalReduceMotion.current
    var index by remember(editions) {
        val last = mark.sleeve.coerceIn(editions.indices)
        mutableIntStateOf(if (reference?.matches(editions[last]) == true) (last + 1) % editions.size else last)
    }
    var direction by remember { mutableIntStateOf(1) }
    val current = editions[index]
    val pinned = reference?.matches(current) == true
    fun turn(step: Int) {
        direction = step
        index = (index + step + editions.size) % editions.size
        mark.sleeve = index
    }
    PlayerBottomSheet("同名唱片夹", onDismiss) {
        Column(Modifier.fillMaxWidth().pointerInput(editions) {
            var distance = 0f
            detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
                if (abs(distance) >= 38.dp.toPx()) turn(if (distance < 0f) 1 else -1)
            }) { change, delta -> change.consume(); distance += delta }
        }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                val size = (maxWidth * .42f).coerceIn(100.dp, 172.dp)
                for (step in listOf(-1, 1)) {
                    val next = editions[(index + step + editions.size) % editions.size]
                    val title = if (step < 0) "上一张" else "下一张"
                    Box(Modifier.align(if (step < 0) Alignment.CenterStart else Alignment.CenterEnd)
                        .size(size * .84f).pressClick(label = title) { turn(step) }, contentAlignment = Alignment.BottomCenter) {
                        YMCoverImage(next.track.coverURL, Modifier.fillMaxSize().rotate(step * 10f), corner = 10.dp)
                        Text(title, Modifier.background(colors.surface, CircleShape).padding(horizontal = 9.dp, vertical = 5.dp),
                            color = colors.accent, style = IdjType.meta)
                    }
                }
                val movement = remember { Animatable(0f) }
                LaunchedEffect(index, reduced) {
                    if (reduced) movement.snapTo(0f) else {
                        movement.snapTo(direction.toFloat())
                        movement.animateTo(0f, tween(280))
                    }
                }
                M3Sleeve(current.track, size, Modifier.graphicsLayer {
                    translationX = movement.value * size.toPx() * .22f
                    rotationZ = movement.value * 7f
                })
            }
            Text("${index + 1} / ${editions.size}  ·  ${current.source.name}", style = IdjType.meta, color = colors.secondary)
            Text(current.title, style = IdjType.masthead, color = colors.text, textAlign = TextAlign.Center)
            Text(joined(current.track.artist, current.version), style = MusicType.credit, color = colors.accent, textAlign = TextAlign.Center)
            val album = joined(current.track.album, current.duration)
            if (album.isNotEmpty()) Text(album, style = IdjType.meta, color = colors.secondary, textAlign = TextAlign.Center)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            M3Action(if (pinned) "当前参照" else if (reference == null) "设为参照" else "与参照对比",
                Modifier.weight(1f), enabled = !pinned) { onChoose(current) }
            M3Play(current, queue, Modifier.weight(1f))
        }
        M3Action("返回歌曲结果", Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}

@Composable
internal fun M3RecordingInfo(
    record: MusicM3Recording, queue: List<MusicTrack>, onDismiss: () -> Unit, onMenu: () -> Unit, onPin: () -> Unit,
) {
    val colors = IdjThemeColors
    PlayerBottomSheet("歌曲信息", onDismiss) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            M3Sleeve(record.track, 72.dp)
            Column(Modifier.weight(1f)) {
                Text(record.title, style = IdjType.sectionTitle, color = colors.text)
                Text(record.source.name, style = IdjType.meta, color = colors.secondary)
            }
        }
        M3Metadata(record)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            M3Action("用这版对照", Modifier.weight(1f), onClick = onPin)
            M3Play(record, queue, Modifier.weight(1f))
        }
        M3Action("歌曲操作", Modifier.fillMaxWidth(), onClick = onMenu)
        if (record.current()) M3Action("暂停并关闭播放条", Modifier.fillMaxWidth()) {
            if (record.current()) IdjApp.instance.musicPlayer.dismissMiniBar()
            onDismiss()
        }
    }
}

@Composable
private fun M3Metadata(first: MusicM3Recording, second: MusicM3Recording? = null) {
    val colors = IdjThemeColors
    val fields = listOf(
        Triple("歌手", first.track.artist, second?.track?.artist.orEmpty()),
        Triple("专辑", first.track.album, second?.track?.album.orEmpty()),
        Triple("版本", first.version, second?.version.orEmpty()),
        Triple("时长", first.duration, second?.duration.orEmpty()),
    )
    for ((label, left, right) in fields) {
        if (left.isBlank() && right.isBlank()) continue
        val different = second != null && left != right
        val color = if (different) colors.accent else colors.text
        val weight = if (different) FontWeight.SemiBold else FontWeight.Normal
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (second == null) Text(label, style = IdjType.meta, color = colors.secondary)
            Text(left.ifBlank { "未提供" }, Modifier.weight(1f), color = color, style = IdjType.body, fontWeight = weight,
                textAlign = if (second == null) TextAlign.Start else TextAlign.Center)
            if (second != null) {
                Text(label, style = IdjType.meta, color = colors.secondary)
                Text(right.ifBlank { "未提供" }, Modifier.weight(1f), color = color, style = IdjType.body,
                    fontWeight = weight, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun M3CompareSheet(first: MusicM3Recording, second: MusicM3Recording, onDismiss: () -> Unit) {
    val colors = IdjThemeColors
    val pair = listOf(first, second)
    val queue = pair.map { it.track }
    PlayerBottomSheet("版本对照", onDismiss) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (record in pair) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                M3Sleeve(record.track, 90.dp, Modifier.padding(bottom = 6.dp))
                Text(record.title, style = MusicType.row, color = colors.text, textAlign = TextAlign.Center)
                Text(if (record === first) "参照 · ${record.source.name}" else record.source.name,
                    style = IdjType.meta, color = if (record === first) colors.accent else colors.secondary, textAlign = TextAlign.Center)
            }
        }
        M3Metadata(first, second)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (record in pair) M3Play(record, queue, Modifier.weight(1f))
        }
        M3Action("返回继续对照", Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}
