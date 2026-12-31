package com.iduanju.jiebudiao.music

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.iduanju.jiebudiao.ui.components.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
fun MusicArtistDetailScreen(name: String, artistId: String?, sourceId: String, coverHint: String, onBack: () -> Unit) {
    MusicM3ArtistDetailScreen(name, artistId, sourceId, coverHint, onBack)
}

@Composable
fun MusicAlbumDetailScreen(name: String, albumId: String?, artist: String, artistId: String?, sourceId: String, coverHint: String, onBack: () -> Unit) {
    MusicM3AlbumDetailScreen(name, albumId, artist, artistId, sourceId, coverHint, onBack)
}

@Composable
internal fun MusicChartScreen(model: MusicHomeViewModel, chart: MusicChart?, onBack: () -> Unit) {
    val charts = remember(model, chart) { chart?.let(model::chartsFor).orEmpty() }
    val first = charts.indexOfFirst { it.id == chart?.id }
    if (first < 0 || charts.size < 2) {
        MusicM3ChartScreen(chart, onBack)
        return
    }
    val pager = rememberPagerState(initialPage = first) { charts.size }
    LaunchedEffect(first, charts.size) { pager.scrollToPage(first) }
    HorizontalPager(state = pager, key = { charts[it].id }) { index ->
        MusicM3ChartScreen(charts[index], onBack)
    }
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
    var user by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var pass by remember { mutableStateOf("") }

    PlayerBottomSheet("添加 NAS", onDismiss) {
        MusicChoiceGrid(kinds, kind, { it.label }) { kind = it }
        GlassTextField(name, { name = it.take(60) }, label = "显示名称")
        GlassTextField(url, { url = it; error = null }, label = "服务器地址", placeholder = "https://…", error = error,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        GlassTextField(user, { user = it }, label = "用户名")
        GlassTextField(pass, { pass = it }, label = if (kind == MusicSourceKind.NAVIDROME) "密码" else "密码 / API Token", secure = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        GlassButton("保存并同步", Modifier.fillMaxWidth(), enabled = url.isNotBlank()) {
            val address = url.trim()
            if (!address.startsWith("http://", true) && !address.startsWith("https://", true) || address.toHttpUrlOrNull() == null) {
                error = "请填写以 http:// 或 https:// 开头的有效服务器地址"
                return@GlassButton
            }
            onSave(MusicNASConfig(
                id = "nas-${System.currentTimeMillis()}", kindId = kind.id, name = name.trim().ifBlank { kind.label },
                serverURL = address, username = user.trim(), passwordOrToken = pass,
            ))
        }
    }
}
