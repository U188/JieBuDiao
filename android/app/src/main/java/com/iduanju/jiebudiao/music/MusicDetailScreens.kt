package com.iduanju.jiebudiao.music

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.iduanju.jiebudiao.ui.components.*

@Composable
fun MusicArtistDetailScreen(name: String, artistId: String?, sourceId: String, coverHint: String, onBack: () -> Unit) {
    MusicM3ArtistDetailScreen(name, artistId, sourceId, coverHint, onBack)
}

@Composable
fun MusicAlbumDetailScreen(name: String, albumId: String?, artist: String, artistId: String?, sourceId: String, coverHint: String, onBack: () -> Unit) {
    MusicM3AlbumDetailScreen(name, albumId, artist, artistId, sourceId, coverHint, onBack)
}

@Composable
internal fun MusicChartScreen(chart: MusicChart?, onBack: () -> Unit) {
    MusicM3ChartScreen(chart, onBack)
}

@Composable
internal fun MusicPlaylistScreen(playlist: MusicPlaylist?, onBack: () -> Unit) {
    MusicM3PlaylistScreen(playlist, onBack = onBack)
}

@Composable
internal fun MusicDailyRecScreen(model: MusicHomeViewModel, sourceId: String, onBack: () -> Unit) {
    MusicM1DailyScreen(model, sourceId, model.dailyPages, onBack)
}

@Composable
internal fun MusicAddNASDialog(onDismiss: () -> Unit, onSave: (MusicNASConfig) -> Unit) {
    val kinds = listOf(MusicSourceKind.NAVIDROME, MusicSourceKind.EMBY, MusicSourceKind.FNOS)
    var kind by rememberSaveable { mutableStateOf(MusicSourceKind.NAVIDROME) }
    var name by rememberSaveable { mutableStateOf("我的 NAS 音乐") }
    var url by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }

    PlayerBottomSheet("添加 NAS", onDismiss) {
        MusicChoiceGrid(kinds, kind, { it.label }) { kind = it }
        GlassTextField(name, { name = it }, label = "显示名称")
        GlassTextField(url, { url = it }, label = "服务器地址", placeholder = "https://…",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        GlassTextField(user, { user = it }, label = "用户名")
        GlassTextField(pass, { pass = it }, label = "密码 / API Token", secure = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        GlassButton("连接并保存", Modifier.fillMaxWidth(), enabled = url.isNotBlank()) {
            onSave(MusicNASConfig(
                id = "nas-${System.currentTimeMillis()}", kindId = kind.id, name = name.trim().ifBlank { kind.label },
                serverURL = url.trim(), username = user.trim(), passwordOrToken = pass,
            ))
        }
    }
}
