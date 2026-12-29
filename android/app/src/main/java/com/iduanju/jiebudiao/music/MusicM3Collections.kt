package com.iduanju.jiebudiao.music

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.EmptyState
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun MusicM3ChartScreen(chart: MusicChart?, onBack: () -> Unit) {
    val colors = IdjThemeColors
    val tracks = chart?.tracks.orEmpty()
    key(chart?.pluginId, chart?.id) {
        M3DetailList("榜单", onBack, tracks, TrackStyle.Ranking) {
            if (chart == null) {
                EmptyState("榜单已失效", actionText = "返回", onAction = onBack)
                return@M3DetailList
            }
            val meta = listOfNotNull(chart.updatedLabel.takeIf(String::isNotBlank),
                tracks.size.takeIf { it > 0 }?.let { "收录 $it 首" })
            BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                val metaWidth = maxWidth * .42f
                if (maxWidth < 280.dp * LocalDensity.current.fontScale) {
                    Column {
                        M3DetailTitle(chart.displaySourceLabel, chart.name)
                        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), Modifier.padding(top = 4.dp), style = IdjType.meta, color = colors.secondary)
                    }
                } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    M3DetailTitle(chart.displaySourceLabel, chart.name, Modifier.weight(1f))
                    Text(meta.joinToString("\n"), Modifier.widthIn(max = metaWidth), textAlign = TextAlign.End,
                        style = IdjType.meta, color = colors.secondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            if (tracks.isEmpty()) EmptyState("本榜暂无曲目", actionText = "返回", onAction = onBack)
            else {
                M3DetailActions(tracks, "播放全榜", chart.name, "存整榜")
                DetailHeading("榜单歌曲", "按榜单原序")
            }
        }
    }
}

@Composable
internal fun MusicM3AlbumDetailScreen(
    name: String, albumId: String?, artist: String, artistId: String?, sourceId: String, coverHint: String, onBack: () -> Unit,
) {
    key(sourceId, albumId, name, artistId, artist, coverHint) {
        M3RemoteDetail("专辑", name, sourceId, onBack, load = { source ->
            MusicProviderHub.fetchAlbumDetail(name, albumId, artist, artistId, source.id, coverHint)
        }) { source, album ->
            val tracks = album.tracks
            val related = album.relatedOnly
            val cover = album.coverURL.ifBlank { coverHint }
            val release = listOfNotNull(album.releaseDate, album.company).filter(String::isNotBlank).joinToString(" · ")
            val duration = remember(tracks, related) { if (related) null else m3Seconds(tracks, tracks.indices) }
            var intro by remember { mutableStateOf(false) }
            var sleeve by remember { mutableStateOf(false) }
            M3DetailList("专辑", onBack, tracks, if (related) TrackStyle.Standard else TrackStyle.Album) {
                AlbumCover(album, cover, source, artistId, release) { sleeve = true }
                when {
                    tracks.isEmpty() -> EmptyState("暂无专辑曲目", actionText = "返回", onAction = onBack)
                    related -> {
                        Text("当前来源仅提供相关歌曲，无法确认专辑曲序。", Modifier.padding(vertical = 8.dp),
                            color = IdjThemeColors.secondary, style = MusicType.credit)
                        M3DetailActions(tracks, "播放相关歌曲", album.name)
                        DetailHeading("相关歌曲", "${tracks.size} 首")
                    }
                    else -> {
                        M3DetailActions(tracks, "播放专辑", album.name)
                        val time = duration?.let { " · ${it / 60}:${(it % 60).toString().padStart(2, '0')}" }.orEmpty()
                        DetailHeading("曲目", "${tracks.size} 首$time", action = "专辑介绍".takeIf { album.description.isNotBlank() }) {
                            intro = true
                        }
                    }
                }
            }
            if (intro) DetailIntroduction("专辑介绍", album.description) { intro = false }
            if (sleeve) GlassBottomSheet({ sleeve = false }, title = "专辑封套", doneText = "完成", scroll = true) {
                M3PlaylistSummary(cover, album.name, listOf(album.artist, source.name).filter(String::isNotBlank).joinToString(" · "))
                if (related || release.isNotBlank()) Text(if (related) "仅相关歌曲" else release,
                    color = IdjThemeColors.secondary, style = IdjType.body)
            }
        }
    }
}

@Composable
private fun AlbumCover(
    album: MusicAlbumDetail, cover: String, source: MusicCatalogSource, artistId: String?, release: String, open: () -> Unit,
) {
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    val canOpen = source.supportsSearch || IdjApp.instance.plugins.knownCapability(source.id, "artist")
    val large = LocalDensity.current.fontScale > 1.2f
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        val side = maxWidth * if (large) .39f else .46f
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.pressClick(.98f, label = "查看专辑封套", onClick = open)) {
                if (album.relatedOnly) YMCoverImage(cover, Modifier.size(side * .8f), corner = 12.dp)
                else RecordSleeve(cover, album.name, side, playing = false)
            }
            Column(Modifier.weight(1f)) {
                M3DetailTitle(source.name, album.name)
                if (album.artist.isNotBlank()) Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressClick(enabled = canOpen) {
                    go(MusicRoutes.artist(album.artist, album.artistId ?: artistId, source.id, cover))
                }, contentAlignment = Alignment.CenterStart) {
                    Text(album.artist, color = if (canOpen) colors.accent else colors.secondary, style = MusicType.credit,
                        textDecoration = if (canOpen) TextDecoration.Underline else TextDecoration.None,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (!album.relatedOnly && release.isNotBlank()) Text(release, color = colors.secondary, style = IdjType.meta,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
