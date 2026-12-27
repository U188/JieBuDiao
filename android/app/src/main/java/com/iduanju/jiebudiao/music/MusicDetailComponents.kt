package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CancellationException

@Composable
internal fun MusicSecondaryTopBar(title: String, onBack: () -> Unit, source: String? = null) {
    val colors = IdjThemeColors
    val pad = LocalLayoutMetrics.current.editorialPadding
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = pad - 14.dp, end = pad),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.Filled.ChevronLeft, "返回", Modifier.size(26.dp), tint = colors.text) }
        Text(title, Modifier.weight(1f).semantics { heading() }, color = colors.text,
            style = IdjType.heroTitle.copy(fontSize = 21.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!source.isNullOrBlank()) {
            Row(Modifier.fillMaxWidth(.43f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.GraphicEq, null, Modifier.size(15.dp), tint = colors.accent)
                Text(source, Modifier.weight(1f, fill = false).padding(start = 5.dp), color = colors.secondary,
                    style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun MusicDetailPage(title: String, source: String?, onBack: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(IdjThemeColors.bg).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            MusicSecondaryTopBar(title, onBack, source)
            content()
        }
    }
}

@Composable
internal fun <Detail : Any> DetailResult(
    empty: String, load: suspend () -> Detail?, content: @Composable (Detail) -> Unit,
) {
    var data by remember { mutableStateOf<Detail?>(null) }
    var loading by remember { mutableStateOf(true) }
    if (loading) {
        LaunchedEffect(Unit) {
            data = try {
                load()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            loading = false
        }
        GlassLoadingBar(Modifier.padding(top = 12.dp))
    } else {
        val result = data
        if (result != null) content(result)
        else EmptyState(empty, actionText = "重试") { loading = true }
    }
}

@Composable
internal fun DetailList(content: LazyListScope.() -> Unit) {
    val pad = LocalLayoutMetrics.current.editorialPadding
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pad, top = 4.dp, end = pad,
        bottom = rootBottomInset() + 12.dp), content = content)
}

@Composable
internal fun DetailHeading(title: String, note: String, action: String? = null, icon: ImageVector? = null, onClick: () -> Unit = {}) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.semantics { heading() }, style = IdjType.sectionTitle, color = colors.text)
        Text(note, Modifier.weight(1f).padding(horizontal = 9.dp), style = IdjType.meta, color = colors.secondary,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (action != null) Row(Modifier.heightIn(min = 48.dp).pressClick(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = colors.accent)
            Text(action, style = IdjType.action.copy(fontSize = 13.sp), color = colors.accent)
        }
    }
}

internal fun totalDuration(tracks: List<MusicTrack>): String? {
    if (tracks.isEmpty() || tracks.any { it.duration <= 0 || !it.duration.isFinite() }) return null
    val seconds = tracks.sumOf { it.duration.toLong() }
    return "${seconds / 60} 分 ${seconds % 60} 秒"
}

internal fun LazyListScope.detailSongs(
    tracks: List<MusicTrack>, style: TrackStyle = TrackStyle.Standard, shared: Boolean = false, limit: Int = tracks.size,
) {
    itemsIndexed(tracks.take(limit), key = { index, track -> "song:$index:${track.id}" }) { index, track ->
        if (index > 0) Hairline(Modifier.padding(start = if (style == TrackStyle.Album) 34.dp else 78.dp))
        TrackRowItem(index + 1, track, tracks, shared, style)
    }
}

@Composable
internal fun DetailPhoto(cover: String, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val colors = IdjThemeColors
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(colors.selectionFill)) {
        if (cover.isNotBlank()) YMCoverImage(cover, Modifier.matchParentSize(), corner = 0.dp)
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0x8810273A), Color.Transparent)))
            .background(Brush.verticalGradient(listOf(Color(0x220C1723), Color(0xC0081825)))))
        content()
    }
}

@Composable
internal fun DetailIntroduction(title: String, text: String, close: () -> Unit) {
    GlassBottomSheet(close, title = title, scroll = true, doneText = "完成") {
        Text(text, Modifier.padding(vertical = 12.dp), style = IdjType.body, color = IdjThemeColors.text)
    }
}

internal fun cloneMusicList(title: String, tracks: List<MusicTrack>) {
    val (added, skipped) = IdjApp.instance.musicStore.cloneChartAsPlaylist(title, tracks)
    GlassToast.show("已存为歌单 · 导入 $added 首" + if (skipped > 0) "，跳过 $skipped 首重复" else "")
}

@Composable
internal fun DetailActions(
    tracks: List<MusicTrack>, playLabel: String = "全部播放", saveTitle: String? = null,
    saveLabel: String = "克隆歌单", random: Boolean = false,
) {
    val player = IdjApp.instance.musicPlayer
    val sameQueue = player.hasActiveSession && player.queue == tracks
    val playing = sameQueue && player.isPlaying
    var saved by rememberSaveable(saveTitle) { mutableStateOf(false) }
    val primary: @Composable (Modifier) -> Unit = { modifier ->
        DetailAction(modifier, if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            if (playing) "暂停播放" else if (sameQueue) "继续播放" else playLabel, primary = true) {
            if (sameQueue) player.togglePlayPause() else player.play(tracks.first(), tracks)
        }
    }
    val secondary: @Composable (Modifier) -> Unit = { modifier ->
        if (random) DetailAction(modifier, Icons.Filled.Shuffle, "随机播放") {
            val queue = tracks.shuffled()
            player.playMode = MusicPlayMode.SHUFFLE
            player.play(queue.first(), queue)
        } else if (saveTitle != null) DetailAction(modifier, if (saved) Icons.Filled.Check else Icons.AutoMirrored.Filled.PlaylistAdd,
            if (saved) "已存歌单" else saveLabel) {
            if (!saved) {
                cloneMusicList(saveTitle, tracks)
                saved = true
            } else GlassToast.show("已保存到本机歌单")
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 16.dp)) {
        if (maxWidth < 238.dp * LocalDensity.current.fontScale) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                primary(Modifier.fillMaxWidth())
                secondary(Modifier.fillMaxWidth())
            }
        } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            primary(Modifier.weight(1.16f))
            secondary(Modifier.weight(1f))
        }
    }
}

@Composable
private fun DetailAction(modifier: Modifier, icon: ImageVector, label: String, primary: Boolean = false, onClick: () -> Unit) {
    val colors = IdjThemeColors
    val ink = if (primary) colors.onAccent else colors.accent
    Row(modifier.heightIn(min = 48.dp).clip(CircleShape).pressClick(.98f, onClick = onClick)
        .background(if (primary) colors.accent else colors.selectionFill).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        Icon(icon, null, Modifier.size(20.dp), tint = ink)
        Text(label, style = IdjType.action.copy(fontWeight = FontWeight.SemiBold), color = ink)
    }
}
