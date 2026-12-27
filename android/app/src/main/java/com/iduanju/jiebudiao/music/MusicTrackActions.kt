package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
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

private enum class TrackPanel(val title: String) {
    Actions("歌曲操作"), Playlists("加入本机歌单"), Create("新建本机歌单")
}

@Composable
internal fun TrackMenu(track: MusicTrack, queue: List<MusicTrack>, close: () -> Unit) {
    var panel by rememberSaveable(track.id) { mutableStateOf(TrackPanel.Actions) }
    val back: (() -> Unit)? = when (panel) {
        TrackPanel.Actions -> null
        TrackPanel.Playlists -> ({ panel = TrackPanel.Actions })
        TrackPanel.Create -> ({ panel = TrackPanel.Playlists })
    }
    PlayerBottomSheet(panel.title, close, scroll = panel != TrackPanel.Playlists, onBack = back) {
        when (panel) {
            TrackPanel.Actions -> TrackActions(track, queue, close) { panel = TrackPanel.Playlists }
            TrackPanel.Playlists -> PlaylistPicker(track, close) { panel = TrackPanel.Create }
            TrackPanel.Create -> NewPlaylistForm(track, close)
        }
    }
}

@Composable
private fun TrackSummary(track: MusicTrack) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        YMCoverImage(track.coverURL, Modifier.size(50.dp), corner = 10.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(track.title, style = IdjType.category, color = IdjThemeColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOf(track.artist, track.sourceDisplayLabel).filter { it.isNotBlank() }.joinToString(" · "),
                style = IdjType.meta, color = IdjThemeColors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TrackActions(track: MusicTrack, queue: List<MusicTrack>, close: () -> Unit, choosePlaylist: () -> Unit) {
    val app = IdjApp.instance
    val player = app.musicPlayer
    val go = LocalNavigate.current
    val source = catalogForDetail(track.catalogId)
    val favorite = app.musicStore.isFavorite(track)
    TrackSummary(track)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TrackAction("下一首播放", Icons.Filled.SkipNext) { close(); player.addToQueueNext(track) }
        TrackAction(if (favorite) "取消喜欢" else "喜欢", if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder) {
            close()
            app.musicStore.toggleFavorite(track)
        }
        TrackAction("加入歌单", Icons.AutoMirrored.Filled.PlaylistAdd, choosePlaylist)
    }
    HorizontalDivider(color = IdjThemeColors.hairline)
    Column {
        if (source == null) {
            GlassMenuItem("音源已停用或移除 · 管理", icon = Icons.Filled.Settings) { close(); go(MusicSourcePage.Accounts.route) }
        } else {
            if (track.artist.isNotBlank() && (source.supportsSearch || app.plugins.hasCapability(source.id, "artist"))) {
                SettingsLink(Icons.Filled.Person, "查看歌手", track.primaryArtistName) { close(); go(track.artistRoute()) }
            }
            if (track.album.isNotBlank() && (source.supportsSearch || app.plugins.hasCapability(source.id, "album"))) {
                SettingsLink(Icons.Filled.Album, "查看专辑", track.album) { close(); go(track.albumRoute()) }
            }
        }
        SettingsLink(Icons.Filled.PlayCircle, "打开全屏播放") {
            close()
            if (player.currentTrack?.id == track.id) player.showFullPlayer = true else player.play(track, queue, openFull = true)
        }
    }
}

@Composable
private fun RowScope.TrackAction(title: String, icon: ImageVector, onClick: () -> Unit) {
    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(IdjThemeColors.bg)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically)) {
        Icon(icon, null, tint = IdjThemeColors.accent)
        Text(title, style = IdjType.action, color = IdjThemeColors.text, textAlign = TextAlign.Center)
    }
}

@Composable
private fun PlaylistPicker(track: MusicTrack, close: () -> Unit, create: () -> Unit) {
    val store = IdjApp.instance.musicStore
    val colors = IdjThemeColors
    val shape = RoundedCornerShape(14.dp)
    LazyVerticalGrid(GridCells.Adaptive(148.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)), Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) { TrackSummary(track) }
        item(span = { GridItemSpan(maxLineSpan) }) {
            GlassButton("新建本机歌单", Modifier.fillMaxWidth(), ButtonTone.Tinted, icon = Icons.Filled.Add, onClick = create)
        }
        items(store.playlists, key = { it.id }) { sheet ->
            val added = sheet.tracks.any { it.id == track.id }
            Row(Modifier.clip(shape).background(if (added) colors.selectionFill else colors.surface)
                .border(1.dp, if (added) colors.accent else colors.hairline, shape)
                .clickable(enabled = !added, role = Role.Button) {
                    store.addTrack(track, sheet.id)
                    close()
                    GlassToast.show("已加入「${sheet.name}」")
                }.padding(11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                YMCoverImage(sheet.displayCoverURL, Modifier.size(36.dp), corner = 8.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(sheet.name, style = IdjType.action, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (added) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = colors.accent)
                        Text(if (added) "已添加" else "${sheet.displayTrackCount} 首", style = IdjType.meta,
                            color = if (added) colors.accent else colors.secondary)
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("仅加入本机歌单，不会写回云端。", style = IdjType.meta, color = colors.secondary)
        }
    }
}

@Composable
internal fun NewPlaylistDialog(onClose: () -> Unit) {
    PlayerBottomSheet(TrackPanel.Create.title, onClose) { NewPlaylistForm(null, onClose) }
}

@Composable
private fun NewPlaylistForm(track: MusicTrack?, close: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    if (track != null) TrackSummary(track)
    GlassTextField(name, { name = it }, label = "歌单名称", placeholder = "给歌单取个名字")
    GlassButton(if (track == null) "创建" else "创建并加入", Modifier.fillMaxWidth(), enabled = name.isNotBlank()) {
        val sheet = IdjApp.instance.musicStore.createPlaylist(name.trim(), listOfNotNull(track))
        close()
        GlassToast.show(if (track == null) "已创建「${sheet.name}」" else "已创建并加入「${sheet.name}」")
    }
}
