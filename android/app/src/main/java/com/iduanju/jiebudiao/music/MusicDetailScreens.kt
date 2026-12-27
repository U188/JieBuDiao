package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CancellationException
import java.util.Calendar
import kotlin.random.Random

@Composable
fun MusicArtistDetailScreen(name: String, artistId: String?, sourceId: String, coverHint: String, onBack: () -> Unit) {
    val go = LocalNavigate.current
    val source = catalogForDetail(sourceId)
    val colors = IdjThemeColors
    MusicDetailPage("歌手", source?.name, onBack) {
        DetailResult("暂无歌手资料", load = {
            MusicProviderHub.fetchArtistDetail(name, artistId, sourceId, coverHint).takeIf {
                it.hotSongs.isNotEmpty() || it.albums.isNotEmpty() || it.bio.isNotBlank()
            }
        }) { artist ->
            val songs = artist.hotSongs
            val albums = artist.albums
            var showAll by rememberSaveable { mutableStateOf(false) }
            var showBio by rememberSaveable { mutableStateOf(false) }
            val related = artist.relatedOnly
            val summary = listOfNotNull(
                songs.size.takeIf { it > 0 }?.let { if (related) "$it 首相关歌曲" else "$it 首热门" },
                albums.size.takeIf { it > 0 }?.let { "$it 张专辑" },
            ).joinToString(" · ")
            DetailList {
                item("portrait") {
                    DetailPhoto(artist.coverURL.ifBlank { coverHint }, Modifier.fillMaxWidth().heightIn(min = 156.dp, max = 280.dp).aspectRatio(1.94f)) {
                        Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
                            Text(artist.name, color = Color.White, style = IdjType.masthead.copy(fontSize = 27.sp),
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (summary.isNotEmpty()) Text(summary, Modifier.padding(top = 4.dp), color = Color.White, style = IdjType.action)
                        }
                    }
                    if (artist.bio.isNotBlank()) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).pressClick { showBio = true }
                        .padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(artist.bio, Modifier.weight(1f), style = IdjType.action, color = colors.secondary,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Filled.ChevronRight, "歌手简介", Modifier.size(18.dp), tint = colors.secondary)
                    }
                }
                if (songs.isNotEmpty()) {
                    item("actions") {
                        DetailActions(songs, playLabel = if (related) "全部播放" else "播放热门", random = true)
                        DetailHeading(if (related) "相关歌曲" else "热门歌曲", "",
                            action = if (songs.size <= 3) null else if (showAll) "收起" else "全部 ${songs.size} 首") { showAll = !showAll }
                    }
                    detailSongs(songs, if (related) TrackStyle.Standard else TrackStyle.Artist, limit = if (showAll) songs.size else 3)
                }
                if (albums.isNotEmpty()) item("albums") {
                    DetailHeading("专辑作品", "${albums.size} 张")
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val size = (maxWidth * .4f).coerceIn(120.dp, 176.dp)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(albums) { album ->
                                Column(Modifier.width(size).pressClick(.98f) {
                                    go(MusicRoutes.album(album.name, album.id, album.artist, album.artistId, sourceId, album.coverURL))
                                }) {
                                    YMCoverImage(album.coverURL, Modifier.size(size), corner = 10.dp)
                                    Text(album.name, Modifier.padding(top = 8.dp), style = IdjType.category, color = colors.text,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val meta = listOfNotNull(album.yearText?.takeIf { it.isNotBlank() },
                                        album.trackCount.takeIf { it > 0 }?.let { "$it 首" }).joinToString(" · ")
                                    if (meta.isNotBlank()) Text(meta, style = IdjType.meta, color = colors.secondary)
                                }
                            }
                        }
                    }
                }
            }
            if (showBio) DetailIntroduction("歌手简介", artist.bio) { showBio = false }
        }
    }
}

@Composable
fun MusicAlbumDetailScreen(name: String, albumId: String?, artist: String, artistId: String?, sourceId: String, coverHint: String, onBack: () -> Unit) {
    val go = LocalNavigate.current
    val colors = IdjThemeColors
    val source = catalogForDetail(sourceId)
    val player = IdjApp.instance.musicPlayer
    MusicDetailPage("专辑", source?.name, onBack) {
        DetailResult("暂无专辑曲目", load = {
            MusicProviderHub.fetchAlbumDetail(name, albumId, artist, artistId, sourceId, coverHint).takeIf { it.tracks.isNotEmpty() }
        }) { album ->
            val songs = album.tracks
            val cover = album.coverURL.ifBlank { coverHint }
            val related = album.relatedOnly
            val meta = listOfNotNull(album.releaseDate, album.company, totalDuration(songs).takeUnless { related })
                .filter { it.isNotBlank() }.joinToString(" · ")
            var intro by rememberSaveable { mutableStateOf(false) }
            DetailList {
                item("record") {
                    Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        val playing = player.isPlaying && songs.any { it.id == player.currentTrack?.id }
                        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            RecordSleeve(cover, album.name, minOf(maxWidth * .62f, 222.dp), playing)
                        }
                        Text(album.name, Modifier.padding(top = 15.dp), style = IdjType.heroTitle, textAlign = TextAlign.Center, color = colors.text)
                        if (album.artist.isNotBlank()) {
                            val canOpen = source != null && (source.supportsSearch || IdjApp.instance.plugins.hasCapability(source.id, "artist"))
                            Row(Modifier.heightIn(min = 48.dp).pressClick(enabled = canOpen) {
                                go(MusicRoutes.artist(album.artist, album.artistId ?: artistId, sourceId, cover))
                            }, verticalAlignment = Alignment.CenterVertically) {
                                Text(album.artist, Modifier.weight(1f, fill = false), color = if (canOpen) colors.accent else colors.secondary, style = IdjType.action)
                                if (canOpen) Icon(Icons.Filled.ChevronRight, "查看歌手", Modifier.size(16.dp), tint = colors.accent)
                            }
                        }
                        if (meta.isNotEmpty()) Text(meta, style = IdjType.meta, color = colors.secondary, textAlign = TextAlign.Center)
                    }
                    DetailActions(songs, if (related) "全部播放" else "播放专辑", album.name, "收进歌单")
                    DetailHeading(if (related) "相关歌曲" else "曲目", "${songs.size} 首",
                        action = if (album.description.isNotBlank()) "专辑介绍" else null) { intro = true }
                }
                detailSongs(songs, if (related) TrackStyle.Standard else TrackStyle.Album)
            }
            if (intro) DetailIntroduction("专辑介绍", album.description) { intro = false }
        }
    }
}

@Composable
internal fun MusicChartScreen(chart: MusicChart?, onBack: () -> Unit) {
    MusicDetailPage("榜单详情", chart?.displaySourceLabel, onBack) {
        if (chart == null || chart.tracks.isEmpty()) EmptyState("榜单已失效", actionText = "返回", onAction = onBack)
        else CollectionDetail(chart.name, chart.subtitle.takeUnless { it == chart.displaySourceLabel }.orEmpty(), chart.updatedLabel,
            chart.coverURLs.firstOrNull().orEmpty(), chart.tracks, ranked = true, local = false)
    }
}

@Composable
internal fun MusicPlaylistScreen(playlist: MusicPlaylist?, onBack: () -> Unit) {
    val source = if (playlist?.isCloud == true) {
        playlist.pluginId?.let { catalogForDetail(it)?.name } ?: playlist.tracks.firstOrNull()?.sourceDisplayLabel ?: playlist.source?.label
    } else "本机歌单"
    MusicDetailPage("歌单", source, onBack) {
        if (playlist == null) {
            EmptyState("歌单已失效", actionText = "返回", onAction = onBack)
            return@MusicDetailPage
        }
        val content: @Composable (List<MusicTrack>) -> Unit = { tracks ->
            CollectionDetail(playlist.name, playlist.subtitle, playlist.playCountText.orEmpty(), playlist.displayCoverURL,
                tracks, ranked = false, local = !playlist.isCloud)
        }
        if (!playlist.isCloud || playlist.tracks.isNotEmpty()) content(playlist.tracks)
        else DetailResult("未获取到歌单曲目", load = {
            val tracks = MusicProviderHub.fetchRemotePlaylistTracks(playlist.source ?: MusicSourceKind.PLUGIN,
                playlist.remoteId.orEmpty(), null, playlist.pluginId)
            if (tracks.isNotEmpty() && playlist.id.startsWith("cloud:")) IdjApp.instance.musicStore.updateCloudPlaylistTracks(playlist.id, tracks)
            tracks.takeIf { it.isNotEmpty() }
        }, content = content)
    }
}

@Composable
private fun CollectionDetail(title: String, subtitle: String, note: String, cover: String, tracks: List<MusicTrack>, ranked: Boolean, local: Boolean) {
    val colors = IdjThemeColors
    val seconds = remember(tracks) { totalDuration(tracks) }
    val art = cover.ifBlank { tracks.firstOrNull { it.coverURL.isNotBlank() }?.coverURL.orEmpty() }
    DetailList {
        item("banner") {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val shape = RoundedCornerShape(14.dp)
                Box(Modifier.size(104.dp, 96.dp), contentAlignment = Alignment.CenterStart) {
                    Box(Modifier.size(104.dp, 80.dp).background(colors.tertiary.copy(.19f), shape))
                    Box(Modifier.size(100.dp, 88.dp).background(colors.tertiary.copy(.42f), shape))
                    YMCoverImage(art, Modifier.size(96.dp), corner = 14.dp)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, style = IdjType.heroTitle.copy(fontSize = 21.sp), color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (note.isNotBlank()) Text(note, style = IdjType.meta, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotBlank() && subtitle != note && subtitle != "${tracks.size} 首歌曲") {
                        Text(subtitle, style = IdjType.action.copy(fontSize = 13.sp), color = colors.secondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (tracks.isEmpty()) EmptyState("歌单还是空的", note = "通过歌曲右侧的更多菜单添加歌曲")
            else {
                DetailActions(tracks, saveTitle = title.takeUnless { local })
                DetailHeading(if (ranked) "榜单歌曲" else "歌曲", listOfNotNull("${tracks.size} 首", seconds).joinToString(" · "))
            }
        }
        detailSongs(tracks, if (ranked) TrackStyle.Ranking else TrackStyle.Standard, shared = local)
    }
}

@Composable
internal fun MusicDailyRecScreen(model: MusicHomeViewModel, sourceId: String, onBack: () -> Unit) {
    val source = musicCatalogs(IdjApp.instance).firstOrNull { it.id == sourceId.ifBlank { IdjApp.instance.musicStore.catalogId } }
    val cached = source?.let(model::dailyFor)
    var dailyTitle by remember { mutableStateOf(cached?.origin?.title ?: "每日推荐") }
    MusicDetailPage(dailyTitle, source?.name, onBack) {
        if (source == null) {
            EmptyState("音源已停用或移除", actionText = "返回", onAction = onBack)
            return@MusicDetailPage
        }
        DetailResult("当前音源暂无推荐", load = {
            val daily = cached ?: source.daily() ?: source.chartDaily(source.charts())
            if (daily != null) dailyTitle = daily.origin.title
            daily?.takeIf { it.tracks.isNotEmpty() }
        }) { daily ->
            val first = daily.tracks.first()
            val hook by produceState<String?>(null, first.id) {
                value = try {
                    source.lyricPreview(first)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
            val date = remember { Calendar.getInstance() }
            val month = date.get(Calendar.MONTH) + 1
            val day = date.get(Calendar.DAY_OF_MONTH).toString().padStart(2, '0')
            val weekday = "日一二三四五六"[date.get(Calendar.DAY_OF_WEEK) - 1]
            var seed by rememberSaveable { mutableStateOf<Int?>(null) }
            val tracks = remember(daily, seed) { seed?.let { daily.tracks.shuffled(Random(it)) } ?: daily.tracks }
            DetailList {
                item("journal") {
                    DetailPhoto(first.coverURL, Modifier.fillMaxWidth().heightIn(min = 158.dp)) {
                        Column(Modifier.fillMaxWidth().heightIn(min = 158.dp).padding(horizontal = 19.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(day, fontSize = 47.sp, lineHeight = 50.sp, fontWeight = FontWeight.Medium, color = Color.White)
                                Spacer(Modifier.size(1.dp, 36.dp).background(Color.White.copy(.55f)))
                                Text("$month 月\n星期$weekday", style = IdjType.action, color = Color.White)
                            }
                            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                val lyric = hook?.takeIf { it.isNotBlank() }
                                Text(if (lyric == null) first.artist else "今日乐签 · ${first.title}", style = IdjType.meta,
                                    color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(lyric ?: first.title, style = IdjType.navigationTitle, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    DetailActions(tracks, saveTitle = "$dailyTitle $month/$day", saveLabel = "存为歌单")
                    DetailHeading("歌曲", "${tracks.size} 首", if (tracks.size > 1) "打乱顺序" else null, Icons.Filled.Shuffle) {
                        seed = Random.nextInt()
                        GlassToast.show("已打乱列表，播放队列不变")
                    }
                }
                detailSongs(tracks)
            }
        }
    }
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
