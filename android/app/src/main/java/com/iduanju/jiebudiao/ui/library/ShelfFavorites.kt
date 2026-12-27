package com.iduanju.jiebudiao.ui.library

import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.tvbox.ChannelStar
import com.iduanju.jiebudiao.core.tvbox.LiveKey
import com.iduanju.jiebudiao.core.tvbox.TVBoxId
import com.iduanju.jiebudiao.data.Catalog
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.ui.components.GlassToast

internal data class ShelfFilm(
    val id: String, val title: String, val cover: String, val source: String,
    val progress: WatchProgress?, val live: Boolean, val unavailable: Boolean,
    val addedAt: Long, val channel: ChannelStar? = null,
) {
    val legacy get() = channel?.uid == ""
    val status get() = when {
        legacy -> "待关联"
        unavailable -> "来源已停用或移除"
        channel != null -> "直播频道"
        live -> "直播间"
        progress == null -> "未看"
        else -> progress.resumeLabel
    }
    val playLabel get() = when {
        legacy -> "关联来源"
        live -> "进入"
        progress != null -> "续播"
        else -> "播放"
    }

    fun open(play: Boolean, onPlay: (String, Int) -> Unit, onDetail: (String) -> Unit, onLink: (ShelfFilm) -> Unit) {
        when {
            legacy -> onLink(this)
            unavailable -> GlassToast.show("$source 已停用或移除，请先恢复来源")
            channel != null -> {
                val sid = TVBoxId.live(channel.uid)
                Catalog.rememberChannel(sid, LiveKey(channel.number, channel.group, channel.name, exact = true))
                onPlay(sid, channel.number)
            }
            play -> onPlay(id, progress?.episodeNumber ?: 1)
            else -> onDetail(id)
        }
    }
}

internal fun IdjApp.shelfFilms(): List<ShelfFilm> {
    val progress = library.history.associateBy { it.seriesId }
    val sources = LibrarySources(this)
    return buildList {
        for ((id, favorite) in library.favorites) {
            val source = sources[id]
            add(ShelfFilm(id, favorite.first, favorite.second, source.name, progress[id], source.live, source.unavailable, favorite.third))
        }
        for (star in tvbox.state.channelStars.values) {
            val source = sources[TVBoxId.live(star.uid)]
            val label = if (star.group.isBlank()) source.name else "${source.name} · ${star.group}"
            add(ShelfFilm(star.id, star.name, star.logo, label, null, true, source.unavailable, star.addedAt, star))
        }
        for (name in tvbox.state.favorites.distinct()) {
            val star = ChannelStar("", "", name, 0, 0L)
            add(ShelfFilm(star.id, name, "", "旧版星标", null, true, false, 0L, star))
        }
    }.sortedByDescending { it.addedAt }
}

internal fun IdjApp.removeShelfFavorites(ids: Set<String>, clearAll: Boolean = false) {
    val series = ids.filter { it in library.favorites }
    if (clearAll) library.clearFavorites()
    else if (series.size == 1) library.removeFavorite(series.single())
    else library.removeFavorites(series)
    if (ids.size > series.size) tvbox.removeChannelFavorites(ids)
}
