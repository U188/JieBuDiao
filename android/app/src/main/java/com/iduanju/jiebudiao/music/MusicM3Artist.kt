package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.launch

internal val MusicAlbumSummary.m3Year: String
    get() = yearText?.trim()?.takeIf { it.length == 4 && it.all { digit -> digit in '0'..'9' } && it != "0000" } ?: "未标年"

internal fun m3Releases(albums: List<MusicAlbumSummary>): List<MusicAlbumSummary> =
    albums.sortedByDescending { it.m3Year.toIntOrNull() }

@Composable
internal fun MusicM3ArtistDetailScreen(name: String, artistId: String?, sourceId: String, coverHint: String, onBack: () -> Unit) {
    key(sourceId, artistId, name, coverHint) {
        M3RemoteDetail("歌手", name, sourceId, onBack, load = { source ->
            MusicProviderHub.fetchArtistDetail(name, artistId, source.id, coverHint)
        }) { source, artist ->
            val tracks = artist.hotSongs
            val albums = remember(artist) { if (artist.relatedOnly) emptyList() else m3Releases(artist.albums) }
            var expanded by rememberSaveable { mutableStateOf(false) }
            var bio by remember { mutableStateOf(false) }
            val title = if (artist.relatedOnly) "相关歌曲" else "热门歌曲"
            val cover = artist.coverURL.ifBlank { coverHint }
            val summary = listOfNotNull(tracks.size.takeIf { it > 0 }?.let { "$it 首$title" },
                albums.size.takeIf { it > 0 }?.let { "$it 张专辑" }).joinToString(" · ")
            M3DetailList("歌手", onBack, tracks, TrackStyle.Artist, if (expanded) tracks.size else minOf(3, tracks.size),
                expand = { expanded = true }) {
                ArtistProfile(artist.name, source.name, cover, summary)
                if (artist.bio.isNotBlank()) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).pressClick(.99f) { bio = true }
                    .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(artist.bio, Modifier.weight(1f), style = MusicType.body, color = IdjThemeColors.secondary,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("看简介", style = IdjType.action, color = IdjThemeColors.accent)
                }
                if (albums.isNotEmpty()) ArtistReleases(albums, source, artistId ?: artist.id.takeIf { it.isNotBlank() && it != artist.name }, coverHint)
                if (tracks.isNotEmpty()) {
                    val action = if (tracks.size <= 3) null else if (expanded) "收起" else "全部 ${tracks.size} 首"
                    DetailHeading(title, "", action = action) { expanded = !expanded }
                    M3DetailActions(tracks, if (artist.relatedOnly) "播放相关歌曲" else "播放热门")
                } else if (albums.isEmpty() && artist.bio.isBlank()) {
                    EmptyState("暂无歌手资料", actionText = "返回", onAction = onBack)
                }
            }
            if (bio) DetailIntroduction(artist.name, artist.bio) { bio = false }
        }
    }
}

@Composable
private fun ArtistProfile(name: String, source: String, cover: String, summary: String) {
    val colors = IdjThemeColors
    val accent = colors.accent
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.fillMaxWidth(.33f).wrapContentWidth().widthIn(max = 135.dp).aspectRatio(1f).border(1.dp, colors.hairline, CircleShape)
            .padding(3.dp).drawBehind { drawArc(accent, 205f, 130f, false, style = Stroke(2.dp.toPx())) }.padding(4.dp)) {
            YMCoverImage(cover, Modifier.fillMaxSize(), isCircle = true)
        }
        Column(Modifier.weight(1f)) {
            M3DetailTitle(source, name)
            if (summary.isNotEmpty()) Text(summary, Modifier.padding(top = 7.dp), color = colors.secondary, style = IdjType.meta)
        }
    }
}

@Composable
private fun ArtistReleases(albums: List<MusicAlbumSummary>, source: MusicCatalogSource, artistId: String?, coverHint: String) {
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    val scope = rememberCoroutineScope()
    val reduced = LocalReduceMotion.current
    val years = remember(albums) { albums.groupingBy { it.m3Year }.eachCount() }
    val first = remember(albums, coverHint) {
        if (coverHint.isBlank()) 0 else albums.indexOfFirst { it.coverURL == coverHint }.coerceAtLeast(0)
    }
    val pager = rememberPagerState(initialPage = first) { albums.size }
    val current = pager.currentPage.coerceIn(albums.indices)
    val canOpen = source.supportsSearch || IdjApp.instance.plugins.knownCapability(source.id, "album")
    var catalog by remember { mutableStateOf(false) }
    fun pick(index: Int) {
        scope.launch {
            if (reduced || kotlin.math.abs(current - index) > 1) pager.scrollToPage(index) else pager.animateScrollToPage(index)
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 12.dp)
        .spreadShadow(RoundedCornerShape(17.dp), 6.dp, 18.dp, .12f).background(colors.surface, RoundedCornerShape(17.dp))
        .padding(horizontal = 13.dp)) {
        DetailHeading("专辑作品", "", action = "全部 ${albums.size} 张") { catalog = true }
        if (years.size > 1) {
            val rail = rememberLazyListState()
            val labels = years.keys.toList()
            val year = albums[current].m3Year
            LaunchedEffect(year) { rail.scrollToItem(labels.indexOf(year)) }
            LazyRow(Modifier.fillMaxWidth(), state = rail, horizontalArrangement = Arrangement.SpaceEvenly) {
                itemsIndexed(labels, key = { _, label -> label }) { _, label ->
                    val chosen = year == label
                    val ink = if (chosen) colors.accent else colors.secondary
                    Column(Modifier.widthIn(min = 52.dp).heightIn(min = 48.dp).semantics { selected = chosen }.pressClick {
                        pick(albums.indexOfFirst { it.m3Year == label })
                    }.padding(horizontal = 6.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, color = ink, style = IdjType.meta, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium)
                        Box(Modifier.padding(top = 7.dp).size(if (chosen) 24.dp else 5.dp, 5.dp).background(ink, CircleShape))
                    }
                }
            }
        }
        HorizontalPager(pager, Modifier.fillMaxWidth(), pageSpacing = 12.dp) { index ->
            val album = albums[index]
            val count = years.getValue(album.m3Year)
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(17.dp)) {
                val shape = RoundedCornerShape(12.dp)
                Box(Modifier.fillMaxWidth(.36f).aspectRatio(1f).padding(3.dp)) {
                    if (count > 1) Box(Modifier.matchParentSize().rotate(7f).background(colors.selectionFill, shape))
                    YMCoverImage(album.coverURL, Modifier.fillMaxSize().spreadShadow(shape), corner = 12.dp)
                }
                Column(Modifier.weight(1f)) {
                    val tag = if (count > 1) "${album.m3Year} · $count 张" else album.m3Year
                    Text(tag, style = IdjType.meta, color = colors.accent)
                    Text(album.name, Modifier.padding(vertical = 6.dp), style = MusicType.row, color = colors.text,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (album.trackCount > 0) Text("${album.trackCount} 首", style = IdjType.meta, color = colors.secondary)
                    if (canOpen) ReleaseButton("查看专辑", true) {
                        go(MusicRoutes.album(album.name, album.id, album.artist, album.artistId ?: artistId, source.id, album.coverURL))
                    }
                }
            }
        }
        if (albums.size > 1) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            ReleaseButton("上一张", current > 0) { pick(current - 1) }
            Text("${current + 1} / ${albums.size}", style = IdjType.meta, color = colors.secondary)
            ReleaseButton("下一张", current < albums.lastIndex) { pick(current + 1) }
        }
    }
    if (catalog) GlassBottomSheet({ catalog = false }, title = "全部专辑", doneText = "完成") {
        LazyColumn(Modifier.heightIn(max = 500.dp), state = rememberLazyListState(current)) {
            itemsIndexed(albums) { index, album ->
                Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).semantics { selected = index == current }.pressClick(.99f) {
                    catalog = false
                    pick(index)
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    YMCoverImage(album.coverURL, Modifier.size(46.dp), corner = 10.dp)
                    val count = if (album.trackCount > 0) " · ${album.trackCount} 首" else ""
                    M3PlaylistLabel(album.name, album.m3Year + count, Modifier.weight(1f), index == current)
                }
                Hairline()
            }
        }
    }
}

@Composable
private fun ReleaseButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressClick(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, style = IdjType.action, color = if (enabled) IdjThemeColors.accent else IdjThemeColors.tertiary)
    }
}
