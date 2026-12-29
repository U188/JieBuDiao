package com.iduanju.jiebudiao.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

internal fun MusicTrack.artistRoute() = MusicRoutes.artist(primaryArtistName, artistId, catalogId, coverURL)
internal fun MusicTrack.albumRoute() = MusicRoutes.album(album, albumId, primaryArtistName, artistId, catalogId, coverURL)

@Composable
internal fun TrackMenu(track: MusicTrack, queue: List<MusicTrack>, close: () -> Unit) {
    M4TrackPanel(track, queue, close = close)
}

@Composable
internal fun M4TrackPanel(
    track: MusicTrack, queue: List<MusicTrack>, direct: Boolean = false, blocked: String? = null,
    retry: () -> Unit = {}, close: () -> Unit,
) {
    var picking by rememberSaveable(track.id, direct) { mutableStateOf(direct) }
    val back: (() -> Unit)? = if (picking && !direct) ({ picking = false }) else null
    PlayerBottomSheet(if (picking) "加入歌单" else "歌曲操作", close, scroll = !picking, onBack = back) {
        if (back != null) BackHandler(onBack = back)
        if (picking) MusicM4PlaylistPicker(track, close)
        else TrackActions(track, queue, blocked, retry, close) { picking = true }
    }
}

@Composable
internal fun M4Heart(track: MusicTrack, liked: Boolean) {
    val colors = IdjThemeColors
    IconToggleButton(checked = liked, onCheckedChange = { IdjApp.instance.musicStore.toggleFavorite(track) }) {
        Icon(if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            (if (liked) "取消喜欢" else "喜欢") + track.title, Modifier.size(24.dp),
            tint = if (liked) colors.favorite else colors.secondary)
    }
}

@Composable
internal fun M4TrackStub(track: MusicTrack, showHeart: Boolean) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(colors.selectionFill, colors.bg)),
        RoundedCornerShape(18.dp)).padding(start = 14.dp, end = 6.dp, top = 16.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.rotate(-7f)) { MusicM4Pressing(track, 64.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(track.title, style = IdjType.navigationTitle, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (track.artist.isNotBlank()) Text(track.artist, style = MusicType.credit, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.sourceDisplayLabel, style = IdjType.meta, color = colors.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (showHeart) {
            Canvas(Modifier.size(1.dp, 58.dp)) {
                drawLine(colors.tertiary.copy(.47f), Offset.Zero, Offset(0f, size.height), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
            }
            M4Heart(track, IdjApp.instance.musicStore.isFavorite(track))
        }
    }
}

@Composable
private fun TrackActions(
    track: MusicTrack, queue: List<MusicTrack>, blocked: String?, retry: () -> Unit, close: () -> Unit, choosePlaylist: () -> Unit,
) {
    val app = IdjApp.instance
    val player = app.musicPlayer
    val go = LocalNavigate.current
    val source = if (track.libraryLocal) null else catalogForDetail(track.catalogId)
    val current = player.hasActiveSession && player.currentTrack?.id == track.id
    M4TrackStub(track, true)
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        if (blocked == null || current) TrackAction("全屏播放", Icons.Filled.Fullscreen) {
            close()
            if (current) player.showFullPlayer = true else player.play(track, queue, openFull = true)
        }
        TrackAction("加入歌单", Icons.AutoMirrored.Filled.PlaylistAdd, primary = true, onClick = choosePlaylist)
        if (blocked == null && !current && player.hasActiveSession) TrackAction("下一首播放", Icons.Filled.SkipNext) {
            close()
            player.addToQueueNext(track)
            GlassToast.show("已加入下一首")
        }
    }
    if (blocked != null || !track.libraryLocal) HorizontalDivider(color = IdjThemeColors.hairline)
    Column {
        if (blocked != null) {
            if (blocked == "需联网" || blocked == "原文件不可用") {
                Text(blocked, Modifier.padding(vertical = 10.dp), style = MusicType.credit, color = IdjThemeColors.danger)
            } else {
                val action = if (track.libraryLocal) "授权或重试" else "查看来源"
                SettingsLink(Icons.Filled.Info, blocked, action) { close(); retry() }
            }
        }
        if (source != null) {
            if (track.artist.isNotBlank() && (source.supportsSearch || app.plugins.knownCapability(source.id, "artist"))) {
                SettingsLink(Icons.Filled.Person, "歌手", track.primaryArtistName) { close(); go(track.artistRoute()) }
            }
            if (track.album.isNotBlank() && (source.supportsSearch || app.plugins.knownCapability(source.id, "album"))) {
                SettingsLink(Icons.Filled.Album, "专辑", track.album) { close(); go(track.albumRoute()) }
            }
        } else if (!track.libraryLocal && blocked == null) {
            SettingsLink(Icons.Filled.Settings, "音源已停用或移除", "管理") {
                close()
                go(if (track.source.isNAS) MusicSourcePage.NAS.route else MusicSourcePage.Accounts.route)
            }
        }
    }
}

@Composable
private fun RowScope.TrackAction(title: String, icon: ImageVector, primary: Boolean = false, onClick: () -> Unit) {
    val colors = IdjThemeColors
    Column(Modifier.weight(1f).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(49.dp).background(if (primary) colors.accent else colors.selectionFill, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (primary) colors.onAccent else colors.accent)
        }
        Text(title, style = IdjType.action, color = colors.text, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun NewPlaylistDialog(onClose: () -> Unit) {
    PlayerBottomSheet("新建本机歌单", onClose) {
        NewPlaylistForm { sheet ->
            onClose()
            GlassToast.show("已创建「${sheet.name}」")
        }
    }
}

@Composable
internal fun NewPlaylistForm(created: (MusicPlaylist) -> Unit) {
    val store = IdjApp.instance.musicStore
    var name by rememberSaveable { mutableStateOf("") }
    val requester = remember { FocusRequester() }
    val clean = name.trim()
    val duplicate = store.playlists.any { !it.isCloud && it.name == clean }
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassTextField(name, { name = it }, Modifier.weight(1f), placeholder = "给歌单取个名字",
            fieldModifier = Modifier.focusRequester(requester), error = if (duplicate) "歌单已存在" else null)
        LibraryAction("创建", enabled = clean.isNotBlank() && !duplicate) { created(store.createPlaylist(clean)) }
    }
    LaunchedEffect(Unit) { requester.requestFocus() }
}
