package com.iduanju.jiebudiao.music

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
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
internal fun MusicAddNASDialog(vm: MusicSettingsViewModel, draft: MusicNASConfig) {
    val kinds = listOf(MusicSourceKind.NAVIDROME, MusicSourceKind.EMBY, MusicSourceKind.FNOS)
    val connecting = vm.connectingNas
    val acceptsToken = draft.kind != MusicSourceKind.NAVIDROME
    var error by remember { mutableStateOf<String?>(null) }

    PlayerBottomSheet("添加 NAS", vm::dismissNas) {
        MusicChoiceGrid(kinds, draft.kind, { it.label }, enabled = !connecting) { vm.editNas(draft.copy(kindId = it.id)) }
        GlassTextField(draft.name, { vm.editNas(draft.copy(name = it.take(60))) }, label = "显示名称", enabled = !connecting)
        GlassTextField(draft.serverURL, { vm.editNas(draft.copy(serverURL = it)); error = null }, enabled = !connecting,
            label = "服务器地址", placeholder = "https://…", error = error,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        GlassTextField(draft.username, { vm.editNas(draft.copy(username = it)) }, label = "用户名", enabled = !connecting,
            placeholder = if (acceptsToken) "使用 API Token 时留空" else "")
        GlassTextField(draft.passwordOrToken, { vm.editNas(draft.copy(passwordOrToken = it)) }, enabled = !connecting,
            label = if (acceptsToken) "密码 / API Token" else "密码", secure = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        vm.nasError?.let { M5Note(it, error = true) }
        val label = when {
            connecting -> "正在连接…"
            vm.nasError != null -> "重试连接"
            else -> "连接并保存"
        }
        GlassButton(label, Modifier.fillMaxWidth(), enabled = draft.serverURL.isNotBlank(), loading = connecting) {
            val address = draft.serverURL.trim()
            if (!address.startsWith("http://", true) && !address.startsWith("https://", true) || address.toHttpUrlOrNull() == null) {
                error = "请填写以 http:// 或 https:// 开头的有效服务器地址"
                return@GlassButton
            }
            vm.connectNas()
        }
    }
}
