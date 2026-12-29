package com.iduanju.jiebudiao.music

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.BlurredCover
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.components.continuitySharedElement
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.launch
import java.util.Locale

internal fun MusicPlayerController.musicM2Failed(track: MusicTrack): Boolean {
    val media = mediaSession?.player
    return !isLoading && !isPlaying && statusMessage != null &&
        (media?.currentMediaItem?.mediaId != track.id || media.playerError != null || media.playbackState == Player.STATE_IDLE)
}

internal val MusicPlayMode.m2Icon: ImageVector
    get() = when (this) {
        MusicPlayMode.LOOP_ALL -> Icons.Filled.Repeat
        MusicPlayMode.LOOP_ONE -> Icons.Filled.RepeatOne
        MusicPlayMode.SHUFFLE -> Icons.Filled.Shuffle
    }

@Composable
internal fun NowPlayingContent(player: MusicPlayerController, store: MusicStore, track: MusicTrack, open: (PlayerSheet) -> Unit) {
    val colors = IdjThemeColors
    val reduced = LocalReduceMotion.current
    var lyrics by rememberSaveable { mutableStateOf(false) }
    var translated by rememberSaveable { mutableStateOf(true) }
    var romanized by rememberSaveable { mutableStateOf(false) }
    val scrub = remember(track.id, player.playRequestId, player.showFullPlayer) { mutableStateOf<MusicM2Scrub?>(null) }
    val browsing = remember(track.id, player.playRequestId, lyrics) { mutableStateOf(false) }
    val failed = player.musicM2Failed(track)
    val fade = if (reduced) Motion.REDUCED_FADE else 250
    Crossfade(track.coverURL, Modifier.fillMaxSize(), tween(fade), label = "playingBackdrop") { cover ->
        if (cover.isNotBlank()) BlurredCover(cover, Modifier.fillMaxSize(), alpha = .24f)
    }
    Spacer(Modifier.fillMaxSize().drawWithCache {
        val glow = Brush.radialGradient(listOf(Color.Transparent, colors.bg),
            center = Offset(size.width * .4f, size.height * .35f), radius = minOf(size.width * .8f, size.height * .55f))
        onDrawBehind { drawRect(glow) }
    })
    BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().displayCutoutPadding()) {
        val wide = maxWidth >= 720.dp || (maxWidth >= 560.dp && maxHeight < 520.dp)
        val fontScale = LocalDensity.current.fontScale
        val compact = maxHeight < 580.dp || maxHeight < 500.dp * fontScale
        val inset = when {
            wide -> 20.dp
            maxWidth < 350.dp -> 16.dp
            else -> (maxWidth * .066f).coerceAtMost(36.dp)
        }
        val height = maxHeight
        val minHeight = (if (wide) 352.dp else 510.dp) + 90.dp * (fontScale - 1f).coerceAtLeast(0f)
        val scroll = if (height < minHeight) Modifier.verticalScroll(rememberScrollState()).height(minHeight) else Modifier
        val page: @Composable (Modifier) -> Unit = { modifier ->
            Crossfade(lyrics, modifier, tween(fade), label = "playingPage") { showLyrics ->
                if (showLyrics) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    MusicM2Lyrics(player, track, failed, browsing, translated, romanized, { translated = !translated }, { romanized = !romanized },
                        onCover = { lyrics = false })
                    MusicM2Readout(player, scrub)
                } else MusicM2Sleeve(player, track, scrub, failed, compact, visible = !lyrics) { lyrics = true }
            }
        }
        val controls: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier) {
                NowPlayingMetaAndTransport(track, player, store, compact, height, failed, scrub, open,
                    browsing, if (lyrics) ({ lyrics = false }) else null)
            }
        }
        Column(Modifier.fillMaxSize().then(scroll).padding(top = 4.dp, bottom = (height * .017f).coerceIn(6.dp, 18.dp)),
            horizontalAlignment = Alignment.CenterHorizontally) {
            PlayerHeader(player, lyrics, { lyrics = it }, { open(PlayerSheet.Effects) },
                Modifier.padding(horizontal = inset - 8.dp).height((height * .08f).coerceIn(48.dp, 68.dp)))
            if (wide) {
                Row(Modifier.weight(1f).widthIn(max = 880.dp).fillMaxWidth().padding(horizontal = inset),
                    horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    page(Modifier.weight(1f).fillMaxHeight())
                    controls(Modifier.weight(1.1f))
                }
            } else {
                page(Modifier.weight(1f).fillMaxWidth().padding(horizontal = inset))
                controls(Modifier.padding(horizontal = inset).widthIn(max = 540.dp).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun PlayerHeader(player: MusicPlayerController, lyrics: Boolean, select: (Boolean) -> Unit, effects: () -> Unit, modifier: Modifier) {
    val colors = IdjThemeColors
    Row(modifier.widthIn(max = 880.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { player.showFullPlayer = false }) {
            Icon(Icons.Filled.KeyboardArrowDown, "收起播放器", Modifier.size(26.dp), tint = colors.text)
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            listOf("封面", "歌词").forEachIndexed { index, title ->
                val selected = lyrics == (index == 1)
            Box(Modifier.weight(1f, fill = false).sizeIn(minWidth = 60.dp, minHeight = 48.dp)
                .selectable(selected, role = Role.Tab) { select(index == 1) }, contentAlignment = Alignment.Center) {
                    Text(title, fontSize = 17.sp, maxLines = 1, color = if (selected) colors.text else colors.secondary,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                    if (selected) Spacer(Modifier.align(Alignment.BottomCenter).size(21.dp, 3.dp).background(colors.accent, CircleShape))
                }
            }
        }
        IconButton(onClick = effects) {
            Icon(Icons.Rounded.Tune, "音效与均衡器", tint = if (player.fxStore.settings.on) colors.accent else colors.secondary)
        }
    }
}

@Composable
private fun NowPlayingMetaAndTransport(
    track: MusicTrack, player: MusicPlayerController, store: MusicStore, compact: Boolean, height: Dp,
    failed: Boolean, scrub: MutableState<MusicM2Scrub?>, open: (PlayerSheet) -> Unit,
    browsing: MutableState<Boolean>, onCover: (() -> Unit)?,
) {
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    val reduced = LocalReduceMotion.current
    val favorite = store.isFavorite(track)
    val heart = remember(track.id) { Animatable(1f) }
    val scope = rememberCoroutineScope()
    if (onCover != null) HorizontalDivider(color = colors.hairline)
    Row(Modifier.fillMaxWidth().padding(top = if (onCover != null) 8.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onCover != null) {
            Box(Modifier.size(48.dp).clickable(onClickLabel = "查看封面", onClick = onCover), contentAlignment = Alignment.Center) {
                YMCoverImage(track.coverURL, Modifier.fillMaxSize(), isCircle = true)
                Spacer(Modifier.size(8.dp).background(colors.text, CircleShape))
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(track.title, Modifier.continuitySharedElement("music-title-${track.id}"), fontSize = if (compact) 21.sp else 24.sp,
                lineHeight = if (compact) 28.sp else 32.sp, fontWeight = FontWeight.Bold, color = colors.text,
                maxLines = if (compact || onCover != null) 1 else 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (track.primaryArtistName.isNotBlank()) Text(track.primaryArtistName,
                    Modifier.weight(1f, fill = false).clickable {
                        player.showFullPlayer = false
                        go(track.artistRoute())
                    }.sizeIn(minWidth = 48.dp, minHeight = 48.dp).wrapContentHeight(), color = colors.secondary, style = MusicType.credit,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (track.album.isNotBlank()) {
                    if (track.primaryArtistName.isNotBlank()) Text("·", color = colors.secondary)
                    Text(track.album, Modifier.weight(1f, fill = false).clickable {
                        player.showFullPlayer = false
                        go(track.albumRoute())
                }.sizeIn(minWidth = 48.dp, minHeight = 48.dp).wrapContentHeight(), style = MusicType.credit, color = colors.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            val liked = if (colors.dark) Color(0xFFFFA1AD) else Color(0xFFBC4355)
            Icon(if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (favorite) "取消喜欢" else "喜欢",
                Modifier.size(26.dp).graphicsLayer { scaleX = heart.value; scaleY = heart.value }, tint = if (favorite) liked else colors.text)
        }
    }
    player.statusMessage?.let { message ->
        if (!player.isLoading) Text(message, fontSize = 12.sp, color = if (failed) colors.danger else colors.accent,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    MusicM2Progress(player, track, failed, scrub) { browsing.value = false }
    val playSize = (height * .1f).coerceIn(54.dp, 68.dp)
    Row(Modifier.fillMaxWidth().padding(top = if (compact) 6.dp else (height * .022f).coerceAtMost(24.dp),
        bottom = if (compact) 12.dp else (height * .03f).coerceAtMost(30.dp)),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { player.playMode = player.playMode.next }) {
            Icon(player.playMode.m2Icon, player.playMode.label, tint = colors.text)
        }
        IconButton(onClick = { player.previousTrack() }) { Icon(Icons.Filled.SkipPrevious, "上一首", Modifier.size(32.dp), tint = colors.text) }
        Box(Modifier.size(playSize).continuitySharedElement("music-play-${track.id}")
            .pressClick(.9f, enabled = !player.isLoading, label = if (player.isLoading) "正在加载" else null) {
                if (failed) player.play(track) else player.togglePlayPause()
            }.spreadShadow(CircleShape, 10.dp, 24.dp, .18f).background(colors.accent, CircleShape),
            contentAlignment = Alignment.Center) {
            if (player.isLoading) CircularProgressIndicator(Modifier.size(22.dp), color = colors.onAccent, strokeWidth = 2.5.dp)
            else if (failed) Icon(Icons.Filled.Refresh, "重试", Modifier.size(28.dp), tint = colors.onAccent)
            else Crossfade(player.isPlaying, animationSpec = tween(if (reduced) 0 else 150), label = "transport") { playing ->
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "暂停" else "播放", Modifier.size(30.dp), tint = colors.onAccent)
            }
        }
        IconButton(onClick = { player.nextTrack() }) { Icon(Icons.Filled.SkipNext, "下一首", Modifier.size(32.dp), tint = colors.text) }
        IconButton(onClick = { open(PlayerSheet.Queue) }) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "播放队列", tint = colors.text) }
    }
    HorizontalDivider(color = colors.hairline)
    PlayerTools(player, failed, open)
}

@Composable
private fun PlayerTools(player: MusicPlayerController, failed: Boolean, open: (PlayerSheet) -> Unit) {
    val colors = IdjThemeColors
    val remaining = player.sleepRemainingSec
    Row(Modifier.fillMaxWidth()) {
        @Composable
        fun RowScope.Tool(target: PlayerSheet, icon: ImageVector, title: String) {
            val enabled = target != PlayerSheet.Sources || !player.isLoading
            val ink = when {
                !enabled -> colors.disabled
                target == PlayerSheet.Sleep && remaining != null -> colors.accent
                else -> colors.secondary
            }
            Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button) { open(target) }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
                Icon(icon, null, Modifier.size(18.dp), tint = ink)
                Text(title, fontSize = 14.sp, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val quality = if (player.isLoading || failed) "音质" else player.activeQualityLabel.ifBlank { "音质" }
        Tool(PlayerSheet.Signal, Icons.Filled.GraphicEq, quality)
        Tool(PlayerSheet.Sources, Icons.Filled.SwapHoriz, "换源")
        Tool(PlayerSheet.Sleep, Icons.Filled.Bedtime, remaining?.let { fmtSec(it.toDouble()) } ?: "定时")
    }
}

internal fun fmtSec(sec: Double): String {
    val seconds = sec.toInt().coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
}
