package com.iduanju.jiebudiao.music

import com.iduanju.jiebudiao.ui.theme.homeBackground
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

/** Navigation route builders for Music secondary pages. */
object MusicRoutes {
    const val ACCOUNTS = "music/settings"
    const val NAS = "music/settings/nas"

    fun artist(name: String, artistId: String?, sourceId: String, cover: String = ""): String =
        "music/artist?name=${Uri.encode(name)}&id=${Uri.encode(artistId.orEmpty())}&src=${Uri.encode(sourceId)}&cover=${Uri.encode(cover)}"

    fun album(name: String, albumId: String?, artist: String, artistId: String?, sourceId: String, cover: String = ""): String =
        "music/album?name=${Uri.encode(name)}&id=${Uri.encode(albumId.orEmpty())}&artist=${Uri.encode(artist)}&aid=${Uri.encode(artistId.orEmpty())}&src=${Uri.encode(sourceId)}&cover=${Uri.encode(cover)}"

    fun chart(chartId: String): String = "music/chart/${Uri.encode(chartId)}"
    fun playlist(playlistId: String): String = "music/playlist/${Uri.encode(playlistId)}"
}

@Composable
internal fun MusicSettingsScreen(page: M5Page, onBack: () -> Unit) {
    val go = LocalNavigate.current
    val list = rememberLazyListState()
    val pad = LocalLayoutMetrics.current.editorialPadding
    Box(Modifier.fillMaxSize().homeBackground(IdjThemeColors.bg).statusBarsPadding().musicM2Scroll(list, true),
        contentAlignment = Alignment.TopCenter) {
        MusicM5Detail(page, list, pad, rootBottomInset(), open = { go(requireNotNull(it.sourceRoute)) }, back = onBack)
    }
}
