package com.iduanju.jiebudiao.music

import android.net.Uri
import androidx.compose.foundation.background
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
    fun artist(name: String, artistId: String?, sourceId: String, cover: String = ""): String =
        "music/artist?name=${Uri.encode(name)}&id=${Uri.encode(artistId.orEmpty())}&src=${Uri.encode(sourceId)}&cover=${Uri.encode(cover)}"

    fun album(name: String, albumId: String?, artist: String, artistId: String?, sourceId: String, cover: String = ""): String =
        "music/album?name=${Uri.encode(name)}&id=${Uri.encode(albumId.orEmpty())}&artist=${Uri.encode(artist)}&aid=${Uri.encode(artistId.orEmpty())}&src=${Uri.encode(sourceId)}&cover=${Uri.encode(cover)}"

    fun chart(chartId: String): String = "music/chart/${Uri.encode(chartId)}"
    fun playlist(playlistId: String): String = "music/playlist/${Uri.encode(playlistId)}"
}

internal enum class MusicSourcePage(val route: String, val title: String) {
    Accounts("music/settings", "音源与账号"),
    MusicFree("music/settings/musicfree", "MusicFree"),
    LX("music/settings/lx", "洛雪音源"),
    NAS("music/settings/nas", "个人 NAS"),
}

@Composable
internal fun MusicSettingsScreen(page: MusicSourcePage, fromAccounts: Boolean = false, onBack: () -> Unit) {
    val go = LocalNavigate.current
    val list = rememberLazyListState()
    val pad = LocalLayoutMetrics.current.editorialPadding
    Box(Modifier.fillMaxSize().background(IdjThemeColors.bg).statusBarsPadding().musicM2Scroll(list, true),
        contentAlignment = Alignment.TopCenter) {
        MusicM5Detail(M5Page.valueOf(page.name), list, pad, rootBottomInset(),
            open = { go(MusicSourcePage.valueOf(it.name).route) }, back = onBack,
            manageAccounts = { if (fromAccounts) onBack() else go(MusicSourcePage.Accounts.route) })
    }
}
