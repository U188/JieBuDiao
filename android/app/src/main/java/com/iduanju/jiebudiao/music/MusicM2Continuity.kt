package com.iduanju.jiebudiao.music

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import com.iduanju.jiebudiao.IdjApp

internal val LocalMusicM2Continuity = staticCompositionLocalOf<MusicM2Continuity?> { null }

internal class MusicM2Continuity {
    private var index = 0
    private var offset = 0

    fun capture(list: LazyListState) {
        index = list.firstVisibleItemIndex
        offset = list.firstVisibleItemScrollOffset
        if (list.isScrollInProgress) list.requestScrollToItem(index, offset)
    }

    fun restore(list: LazyListState) {
        if (list.firstVisibleItemIndex != index || list.firstVisibleItemScrollOffset != offset) {
            list.requestScrollToItem(index, offset)
        }
    }
}

@Composable
internal fun Modifier.musicM2Scroll(list: LazyListState, active: Boolean): Modifier {
    if (!active) return this
    val continuity = LocalMusicM2Continuity.current ?: return this
    val player = IdjApp.instance.musicPlayer
    if (player.showFullPlayer) {
        DisposableEffect(continuity, list) {
            continuity.capture(list)
            onDispose { if (!player.showFullPlayer) continuity.restore(list) }
        }
    }
    return this
}
