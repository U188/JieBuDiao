package com.iduanju.jiebudiao.music

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.BlurredCover
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.components.continuitySharedElement
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
internal fun NowPlayingContent(player: MusicPlayerController, store: MusicStore, track: MusicTrack, open: (PlayerSheet) -> Unit) {
    val colors = IdjThemeColors
    val reduced = LocalReduceMotion.current
    var lyrics by rememberSaveable { mutableStateOf(false) }
    var translated by rememberSaveable { mutableStateOf(true) }
    var romanized by rememberSaveable { mutableStateOf(false) }
    val fade = if (reduced) Motion.REDUCED_FADE else 250
    Crossfade(track.coverURL, Modifier.fillMaxSize(), tween(fade), label = "playingBackdrop") { cover ->
        if (cover.isNotBlank()) BlurredCover(cover, Modifier.fillMaxSize(), alpha = .24f)
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        0f to colors.bg, .32f to Color.Transparent, .74f to colors.bg, 1f to colors.bg,
    )))
    BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().displayCutoutPadding()) {
        val wide = maxWidth >= 720.dp || (maxWidth >= 560.dp && maxHeight < 520.dp)
        val compact = maxHeight < 520.dp * LocalDensity.current.fontScale
        val inset = if (wide && compact) 16.dp else 24.dp
        val header: @Composable () -> Unit = {
            PlayerHeader(player, wide, lyrics, { lyrics = it }, { open(PlayerSheet.Effects) })
        }
        val lyricPanel: @Composable () -> Unit = {
            LiveLyricsPanel(player, track, translated, romanized, { translated = !translated }, { romanized = !romanized },
                onCover = if (wide) null else { { lyrics = false } })
        }
        Row(Modifier.fillMaxSize().padding(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (!wide || !compact) header()
                Crossfade(!wide && lyrics, Modifier.weight(1f).fillMaxWidth(), tween(fade), label = "playingPage") { showLyrics ->
                    if (showLyrics) lyricPanel()
                    else PlayingSleeve(player, track, wide, visible = wide || !lyrics) { lyrics = true }
                }
                NowPlayingMetaAndTransport(track, player, store, compact, open)
            }
            if (wide) Column(Modifier.weight(1f).fillMaxHeight().padding(vertical = if (compact) 0.dp else 12.dp)) {
                if (compact) header()
                lyricPanel()
            }
        }
    }
}

@Composable
private fun PlayerHeader(player: MusicPlayerController, wide: Boolean, lyrics: Boolean, select: (Boolean) -> Unit, effects: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = { player.showFullPlayer = false }) {
            Icon(Icons.Filled.KeyboardArrowDown, "收起", Modifier.size(28.dp), tint = colors.text)
        }
        if (!wide) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
            listOf("唱片", "歌词").forEachIndexed { index, title ->
                val selected = lyrics == (index == 1)
                Box(Modifier.size(60.dp, 48.dp).selectable(selected, role = Role.Tab) { select(index == 1) }, contentAlignment = Alignment.Center) {
                    Text(title, fontSize = 16.sp, maxLines = 1, color = if (selected) colors.text else colors.secondary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                    if (selected) Spacer(Modifier.align(Alignment.BottomCenter).size(20.dp, 3.dp).background(colors.accent, CircleShape))
                }
            }
        }
        IconButton(onClick = effects) {
            Icon(Icons.Rounded.Tune, "音效与均衡器", tint = if (player.fxStore.settings.on) colors.accent else colors.secondary)
        }
    }
}

@Composable
private fun PlayingSleeve(player: MusicPlayerController, track: MusicTrack, wide: Boolean, visible: Boolean, onLyrics: () -> Unit) {
    val colors = IdjThemeColors
    BoxWithConstraints(Modifier.fillMaxSize().then(if (wide) Modifier else Modifier.clickable(onClickLabel = "查看歌词", onClick = onLyrics)),
        contentAlignment = Alignment.Center) {
        val caption = !wide && maxHeight > 220.dp && player.lyrics.isNotEmpty()
        val side = minOf(420.dp, maxWidth * .885f, maxHeight - if (caption) 68.dp else 16.dp)
        if (side <= 0.dp) return@BoxWithConstraints
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(Modifier.size(side * 1.13f, side).pointerInput(track.id) {
                val threshold = 36.dp.toPx()
                var distance = 0f
                detectVerticalDragGestures(
                    onDragStart = { distance = 0f },
                    onVerticalDrag = { _, delta -> distance += delta },
                    onDragEnd = {
                        if (distance <= -threshold) player.nextTrack()
                        else if (distance >= threshold) player.previousTrack(restartIfPastIntro = false)
                    },
                )
            }, contentAlignment = Alignment.CenterStart) {
                Box(Modifier.align(Alignment.CenterEnd)) {
                    YMVinylTurntable(track.coverURL, player.isPlaying && visible, side * .95f, spinGrooves = true)
                }
                val shape = RoundedCornerShape(18.dp)
                val shared = if (visible) Modifier.continuitySharedElement("music-cover-${track.id}") else Modifier
                Box(Modifier.size(side).then(shared).shadow(10.dp, shape).clip(shape)) {
                    YMCoverImage(track.coverURL, Modifier.fillMaxSize(), corner = 0.dp)
                    if (side >= 160.dp && track.coverURL.isBlank()) {
                        Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
                            Text(track.album.ifBlank { track.title }, style = IdjType.heroTitle, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, style = IdjType.meta, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (caption) Crossfade(player.lyrics.getOrNull(player.activeLyricIndex)?.text, label = "lyricPreview") { line ->
                Text(line.orEmpty(), fontSize = 14.sp, lineHeight = 20.sp, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun LiveLyricsPanel(
    player: MusicPlayerController, track: MusicTrack, translated: Boolean, romanized: Boolean,
    toggleTranslation: () -> Unit, toggleRomaji: () -> Unit, onCover: (() -> Unit)?,
) {
    val colors = IdjThemeColors
    val lyrics = player.lyrics
    val active = player.activeLyricIndex
    val reduced = LocalReduceMotion.current
    val hasTranslation = remember(lyrics) { lyrics.any { !it.translation.isNullOrBlank() } }
    val hasRomaji = remember(lyrics) { lyrics.any { !it.romaji.isNullOrBlank() } }
    if (lyrics.isEmpty()) {
        Box(Modifier.fillMaxSize().then(if (onCover == null) Modifier else Modifier.clickable(onClick = onCover)), contentAlignment = Alignment.Center) {
            Text("这首歌暂无同步歌词", color = colors.secondary, style = IdjType.body)
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (hasTranslation || hasRomaji) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (hasTranslation) TextButton(toggleTranslation) { Text("译文", color = if (translated) colors.accent else colors.tertiary) }
            if (hasRomaji) TextButton(toggleRomaji) { Text("音译", color = if (romanized) colors.accent else colors.tertiary) }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val state = rememberLazyListState()
            val inset = (maxHeight / 2 - 24.dp).coerceAtLeast(0.dp)
            var positioned by remember(track.id, lyrics, maxHeight) { mutableStateOf(false) }
            LaunchedEffect(active, lyrics, maxHeight, translated, romanized) {
                val index = active.coerceIn(0, lyrics.lastIndex)
                if (positioned && !reduced) state.animateScrollToItem(index) else state.scrollToItem(index)
                positioned = true
            }
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(vertical = inset)) {
                itemsIndexed(lyrics, key = { index, line -> "$index:${line.id}" }) { index, line ->
                    val current = index == active
                    val ink by animateColorAsState(if (current) colors.text else colors.secondary, tween(if (reduced) 0 else 180), label = "lyricInk")
                    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { player.seekTo(line.time) }.padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.Center) {
                        Text(line.text, color = ink, fontSize = if (current) 21.sp else 17.sp, lineHeight = if (current) 32.sp else 28.sp,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal)
                        if (translated && !line.translation.isNullOrBlank()) Text(line.translation, color = ink, fontSize = 14.sp)
                        if (romanized && !line.romaji.isNullOrBlank()) Text(line.romaji, color = ink, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingMetaAndTransport(track: MusicTrack, player: MusicPlayerController, store: MusicStore, compact: Boolean, open: (PlayerSheet) -> Unit) {
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    val reduced = LocalReduceMotion.current
    val favorite = store.isFavorite(track)
    val heart = remember(track.id) { Animatable(1f) }
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(track.title, Modifier.continuitySharedElement("music-title-${track.id}"), fontSize = if (compact) 20.sp else 23.sp,
                lineHeight = if (compact) 24.sp else 31.sp, fontWeight = FontWeight.Bold, color = colors.text,
                maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (track.primaryArtistName.isNotBlank()) Text(track.primaryArtistName,
                    Modifier.weight(1f, fill = false).clickable {
                        player.showFullPlayer = false
                        go(MusicRoutes.artist(track.primaryArtistName, track.artistId, track.catalogId, track.coverURL))
                    }.padding(vertical = 4.dp), color = colors.secondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (track.album.isNotBlank()) {
                    if (track.primaryArtistName.isNotBlank()) Text("·", color = colors.secondary)
                    Text(track.album, Modifier.weight(1f, fill = false).clickable {
                        player.showFullPlayer = false
                        go(MusicRoutes.album(track.album, track.albumId, track.primaryArtistName, track.artistId, track.catalogId, track.coverURL))
                    }.padding(vertical = 4.dp), fontSize = 14.sp, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        IconButton(onClick = {
            store.toggleFavorite(track)
            if (!reduced) scope.launch {
                heart.snapTo(if (favorite) .8f else 1.32f)
                heart.animateTo(1f, spring(dampingRatio = .48f, stiffness = 450f))
            }
        }) {
            Icon(if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (favorite) "取消喜欢" else "喜欢",
                Modifier.graphicsLayer { scaleX = heart.value; scaleY = heart.value }, tint = if (favorite) colors.favorite else colors.text)
        }
    }
    player.statusMessage?.let { Text(it, fontSize = 12.sp, color = colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    key(track.id) { NowPlayingScrubber(player, compact) }
    Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 0.dp else 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { player.playMode = player.playMode.next }) {
            val icon = when (player.playMode) {
                MusicPlayMode.LOOP_ALL -> Icons.Filled.Repeat
                MusicPlayMode.LOOP_ONE -> Icons.Filled.RepeatOne
                MusicPlayMode.SHUFFLE -> Icons.Filled.Shuffle
            }
            Icon(icon, player.playMode.label, tint = colors.text)
        }
        IconButton(onClick = { player.previousTrack() }) { Icon(Icons.Filled.SkipPrevious, "上一首", Modifier.size(32.dp), tint = colors.text) }
        Box(Modifier.size(if (compact) 52.dp else 64.dp).continuitySharedElement("music-play-${track.id}")
            .pressClick(.9f, enabled = !player.isLoading) { player.togglePlayPause() }.background(colors.accent, CircleShape),
            contentAlignment = Alignment.Center) {
            if (player.isLoading) CircularProgressIndicator(Modifier.size(22.dp), color = colors.onAccent, strokeWidth = 2.5.dp)
            else Crossfade(player.isPlaying, animationSpec = tween(150), label = "transport") { playing ->
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "暂停" else "播放", Modifier.size(32.dp), tint = colors.onAccent)
            }
        }
        IconButton(onClick = { player.nextTrack() }) { Icon(Icons.Filled.SkipNext, "下一首", Modifier.size(32.dp), tint = colors.text) }
        IconButton(onClick = { open(PlayerSheet.Queue) }) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "播放队列", tint = colors.text) }
    }
    if (!compact) HorizontalDivider(color = colors.hairline)
    PlayerTools(player, open)
}

@Composable
private fun PlayerTools(player: MusicPlayerController, open: (PlayerSheet) -> Unit) {
    val colors = IdjThemeColors
    val remaining = player.sleepRemainingSec
    Row(Modifier.fillMaxWidth()) {
        @Composable
        fun RowScope.Tool(target: PlayerSheet, icon: ImageVector, title: String) {
            val ink = if (target == PlayerSheet.Sleep && remaining != null) colors.accent else colors.secondary
            Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable { open(target) }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
                Icon(icon, null, Modifier.size(18.dp), tint = ink)
                Text(title, fontSize = 13.sp, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Tool(PlayerSheet.Signal, Icons.Filled.GraphicEq, player.activeQualityLabel.ifBlank { "音质" })
        Tool(PlayerSheet.Sources, Icons.Filled.SwapHoriz, "换源")
        Tool(PlayerSheet.Sleep, Icons.Filled.Bedtime, remaining?.let { fmtSec(it.toDouble()) } ?: "定时")
    }
}

internal fun fmtSec(sec: Double): String {
    val seconds = sec.toInt().coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NowPlayingScrubber(player: MusicPlayerController, compact: Boolean) {
    val colors = IdjThemeColors
    val duration = player.duration
    var drag by remember { mutableStateOf<Float?>(null) }
    val progress = drag ?: (player.currentTime / duration.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)
    Slider(value = progress, onValueChange = { drag = it }, enabled = duration > 0,
        modifier = Modifier.fillMaxWidth().height(if (compact) 28.dp else 40.dp),
        onValueChangeFinished = {
            drag?.let { player.seekTo(it * duration) }
            drag = null
        },
        thumb = { Box(Modifier.size(13.dp).background(colors.accent, CircleShape)) },
        track = {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(colors.hairline)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(colors.accent))
            }
        })
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(fmtSec(drag?.let { it * duration } ?: player.currentTime), fontSize = 12.sp, color = colors.secondary)
        Text(if (duration > 0) fmtSec(duration) else "--:--", fontSize = 12.sp, color = colors.secondary)
    }
}
