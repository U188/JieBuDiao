package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.components.WallCaption
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun MusicM4Rack(
    results: LibraryResults, index: Int, select: (Int) -> Unit, open: (LibrarySong, Boolean) -> Unit,
    retry: (LibrarySong) -> Unit,
) {
    val app = IdjApp.instance
    val player = app.musicPlayer
    val colors = IdjThemeColors
    val songs = results.songs
    val song = songs[index]
    val track = song.track
    val active = player.hasActiveSession && player.currentTrack?.id == track.id
    val playing = active && player.canPause
    val reduce = LocalReduceMotion.current
    val current by rememberUpdatedState(index)
    val change by rememberUpdatedState(select)
    var displacement by remember(songs) { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 530.dp
        val side = minOf(maxWidth * .64f, (maxHeight - 270.dp).coerceAtLeast(138.dp), 318.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(vertical = 6.dp),
            verticalArrangement = Arrangement.SpaceEvenly) {
            Box(Modifier.fillMaxWidth().height(side + if (compact) 38.dp else 56.dp)
                .background(Brush.radialGradient(listOf(colors.selectionFill, Color.Transparent)))
                .pointerInput(songs) {
                    var start = 0
                    var distance = 0f
                    val span = size.width * .48f
                    detectHorizontalDragGestures(
                        onDragStart = { start = current; distance = 0f },
                        onDragCancel = { displacement = 0f; change(start) },
                        onDragEnd = {
                            if (abs(distance) > 30.dp.toPx() && abs(distance) < span * .5f) {
                                change((start + if (distance < 0f) 1 else -1).coerceIn(songs.indices))
                            }
                            displacement = 0f
                        },
                    ) { event, delta ->
                        event.consume()
                        distance += delta
                        val next = (start - (distance / span).roundToInt()).coerceIn(songs.indices)
                        displacement = ((distance + (next - start) * span) / span).coerceIn(-.5f, .5f)
                        if (next != current) change(next)
                    }
                }, contentAlignment = Alignment.Center) {
                Box(Modifier.graphicsLayer {
                    if (!reduce) {
                        translationX = displacement * size.width * .17f
                        rotationZ = displacement * 4f
                    }
                }.clickable(role = Role.Button, onClickLabel = "打开歌曲操作") { open(song, false) }) {
                    MusicM4Pressing(track, side, songs.getOrNull(index + 1)?.track ?: songs.getOrNull(index - 1)?.track)
                }
            }
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(track.title, style = IdjType.masthead, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        WallCaption(song.rackLabel(), Modifier.padding(top = 6.dp), style = MusicType.credit, color = colors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    M4Heart(track, app.musicStore.isFavorite(track))
                    Box(Modifier.size(52.dp).spreadShadow(CircleShape, 8.dp, 22.dp, .18f).clip(CircleShape).background(colors.accent).clickable(role = Role.Button) {
                        when {
                            active -> player.togglePlayPause()
                            song.blocked != null -> retry(song)
                            else -> player.play(track, results.queue)
                        }
                    }, contentAlignment = Alignment.Center) {
                        Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "暂停" else "播放",
                            Modifier.size(29.dp), tint = colors.onAccent)
                    }
                }
                Row(Modifier.padding(top = if (compact) 10.dp else 16.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(17.dp)).background(colors.surface).padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (!active && song.blocked == null && player.hasActiveSession) {
                        RackAction("接着播", Icons.Filled.SkipNext) { player.addToQueueNext(track) }
                        Box(Modifier.size(1.dp, 18.dp).background(colors.hairline))
                    }
                    RackAction("加入歌单", Icons.AutoMirrored.Filled.PlaylistAdd) { open(song, true) }
                    Box(Modifier.size(1.dp, 18.dp).background(colors.hairline))
                    RackAction("歌曲操作", Icons.AutoMirrored.Filled.QueueMusic) { open(song, false) }
                }
            }
            if (songs.size > 1) MusicM4Spines(songs, index, compact, select)
        }
    }
}

@Composable
private fun RowScope.RackAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    val colors = IdjThemeColors
    val modifier = Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick)
    val glyph = @Composable { Icon(icon, null, Modifier.size(19.dp), tint = colors.accent) }
    val text = @Composable { Text(label, color = colors.text, style = IdjType.action) }
    if (LocalDensity.current.fontScale > 1.12f) {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) { glyph(); text() }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) { glyph(); text() }
    }
}
