package com.iduanju.jiebudiao.ui.detail

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as DrawSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGDetailBlock
import com.iduanju.jiebudiao.core.hongguo.HGEpisode
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.core.hongguo.HGSeriesDetail
import com.iduanju.jiebudiao.core.hongguo.HGStream
import com.iduanju.jiebudiao.core.hongguo.HGStreamKind
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Dimension
import coil.size.Scale
import coil.size.Size
import kotlin.math.roundToInt

internal fun LazyListScope.detailBody(
    detail: HGSeriesDetail,
    sid: String,
    resume: WatchProgress?,
    episodes: List<HGEpisode>,
    currentNumber: Int?,
    lineIndex: Int,
    onLine: (Int) -> Unit,
    reversed: Boolean,
    onReverse: () -> Unit,
    textual: Boolean,
    episodesExpanded: Boolean,
    onToggleEpisodes: () -> Unit,
    inset: Dp,
    onPlay: (String, Int) -> Unit,
    onOpenSeries: (String) -> Unit,
) {
    when {
        detail.nestedItems.isNotEmpty() -> item {
            RichNestedListSection(detail.nestedItems, inset, onOpenSeries)
        }
        detail.blocks.isNotEmpty() -> item {
            RichDetailBlocksSection(
                blocks = detail.blocks, fallbackTitle = detail.title, fallbackPoster = detail.cover,
                sourceName = detail.source, horizontalPadding = inset, onPlay = onPlay,
            )
        }
        else -> {
            if (detail.isLive) {
                item { ChannelSection(episodes, sid, resume, onPlay, inset) }
            } else {
                if (detail.lines.size > 1) item {
                    VideoSectionHeader("线路", "共 ${detail.lines.size} 条", inset, Modifier.padding(top = 12.dp), marker = homeSkin.detailPencil)
                    LazyRow(Modifier.padding(vertical = 10.dp), contentPadding = PaddingValues(horizontal = inset),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(detail.lines, key = { index, line -> "$index:${line.id}" }) { index, line ->
                            ToneChip(line.name.ifBlank { "线路 ${index + 1}" }, index == lineIndex,
                                count = line.episodes.size, enabled = line.episodes.isNotEmpty()) { onLine(index) }
                        }
                    }
                }
                if (episodes.size > 1 || (episodes.isNotEmpty() && detail.lines.size > 1)) {
                    val total = if (detail.lines.size > 1 || textual) episodes.size else maxOf(detail.totalEps, episodes.size)
                    val rows = (episodes.size + EpisodeColumns - 1) / EpisodeColumns
                    val visibleRows = if (episodesExpanded) rows else minOf(rows, CollapsedEpisodeRows)
                    item {
                        VideoSectionHeader("选集", "全 $total 集", inset, Modifier.padding(bottom = 7.dp), marker = homeSkin.detailPencil) {
                            if (episodes.size > 1) MoreLink(if (reversed) "倒序" else "正序", Icons.Rounded.SwapVert, onReverse)
                            if (rows > CollapsedEpisodeRows) ExpandLink(episodesExpanded, onToggleEpisodes)
                        }
                    }
                    items(visibleRows, contentType = { "episodeRow" }) { row ->
                        DetailEpisodeRow(episodes, row, row == visibleRows - 1, currentNumber, reversed, textual, inset) { number ->
                            onPlay(sid, number)
                        }
                    }
                }
            }
            if (detail.desc.isNotBlank()) item(key = "synopsis") { Intro(detail.desc, inset) }
        }
    }
    if (detail.cast.isEmpty() && detail.actors.isNotEmpty()) item {
        ActorLinks(detail.actors, sid, inset)
    }
    if (detail.relatedSeries.size > 1) item {
        RelatedShelf(detail.relatedSeries, detail.seriesId, onOpenSeries, inset)
    }
    if (detail.cast.isNotEmpty()) item { CastShelf(detail.cast, sid, inset) }
}

@Composable
private fun ActorLinks(actors: List<String>, sid: String, inset: Dp) {
    val colors = IdjThemeColors
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
    val names = remember(actors) { actors.filter { it.isNotBlank() }.distinct() }
    if (names.isEmpty()) return
    LazyRow(Modifier.padding(top = 5.dp), contentPadding = PaddingValues(horizontal = inset),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        item { Text("主演", color = colors.secondary, style = IdjType.meta) }
        items(names, key = { it }) { name ->
            Row(Modifier.heightIn(min = 44.dp).pressClick(label = name) { go(actorSearchRoute(name, sid)) }
                .padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(14.dp), tint = colors.secondary)
            }
        }
    }
}

@Composable
internal fun RichNestedListSection(
    items: List<HGSeries>,
    horizontalPadding: Dp,
    onOpenSeries: (String) -> Unit,
) {
    val c = IdjThemeColors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = horizontalPadding).padding(top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items.forEach { item ->
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.card)
                    .border(0.7.dp, c.hairline, RoundedCornerShape(14.dp))
                    .pressClick(0.985f, label = item.title) {
                        com.iduanju.jiebudiao.data.Catalog.rememberPreview(item.seriesId, item.title, item.cover)
                        onOpenSeries(item.seriesId)
                    }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (item.cover.isNotEmpty()) {
                    Box(Modifier.size(112.dp, 70.dp).clip(RoundedCornerShape(10.dp)).background(c.glass)) {
                        AsyncImage(item.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(item.title, color = c.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val meta = item.subtitle?.takeIf { it.isNotBlank() } ?: item.tags.take(2).joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Text(meta, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.tertiary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
internal fun RichDetailBlocksSection(
    blocks: List<HGDetailBlock>,
    fallbackTitle: String,
    fallbackPoster: String,
    sourceName: String,
    horizontalPadding: Dp,
    onPlay: (String, Int) -> Unit,
) {
    val c = IdjThemeColors
    var lightboxUrl by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = horizontalPadding).padding(top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        blocks.forEach { block ->
            when (block) {
                is HGDetailBlock.Text -> {
                    Text(
                        text = block.text,
                        color = if (block.heading) c.text else c.secondary,
                        fontSize = if (block.heading) 18.sp else 15.sp,
                        fontWeight = if (block.heading) FontWeight.Bold else FontWeight.Normal,
                        lineHeight = if (block.heading) 24.sp else 23.sp,
                        modifier = Modifier.fillMaxWidth().padding(top = if (block.heading) 6.dp else 0.dp),
                    )
                }
                is HGDetailBlock.Image -> {
                    val context = LocalContext.current
                    // URL-scoped: a reused block must not inherit the previous image's height.
                    var imageAspectRatio by remember(block.url) { mutableFloatStateOf(1f) }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BoxWithConstraints(
                            Modifier.fillMaxWidth().aspectRatio(imageAspectRatio)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.glass)
                                .border(0.6.dp, c.hairline, RoundedCornerShape(12.dp))
                                .pressClick(0.99f, label = block.caption ?: "查看大图") { lightboxUrl = block.url },
                        ) {
                            val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }.coerceAtLeast(1)
                            val request = remember(context, block.url, widthPx) {
                                // Bound decode width, not height, so tall images keep their detail.
                                ImageRequest.Builder(context).data(block.url)
                                    .size(Size(Dimension.Pixels(widthPx), Dimension.Undefined))
                                    .scale(Scale.FIT)
                                    .build()
                            }
                            AsyncImage(
                                request, block.caption, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
                                onSuccess = { state ->
                                    val size = state.painter.intrinsicSize
                                    if (size.width > 0f && size.height > 0f) {
                                        val ratio = size.width / size.height
                                        if (ratio.isFinite() && ratio > 0f) imageAspectRatio = ratio
                                    }
                                },
                            )
                        }
                        if (!block.caption.isNullOrBlank()) {
                            Text(block.caption!!, color = c.tertiary, fontSize = 12.sp)
                        }
                    }
                }
                is HGDetailBlock.Video -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val poster = block.poster ?: fallbackPoster
                        val clipTitle = block.caption?.takeIf { it.isNotBlank() } ?: fallbackTitle
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(c.glass)
                                .border(0.8.dp, c.hairline, RoundedCornerShape(14.dp))
                                .pressClick(0.985f, label = clipTitle) {
                                    val kind = if (block.format.equals("hls", ignoreCase = true) || block.url.contains(".m3u8", ignoreCase = true)) {
                                        HGStreamKind.hls
                                    } else {
                                        HGStreamKind.mp4Clear
                                    }
                                    val st = HGStream(
                                        streamId = block.id,
                                        quality = block.format.uppercase(),
                                        url = block.url,
                                        kind = kind,
                                        headers = block.headers,
                                        format = block.format,
                                        lan = false,
                                    )
                                    val directSid = com.iduanju.jiebudiao.data.Catalog.registerDirectVideo(
                                        title = clipTitle,
                                        cover = poster,
                                        source = sourceName,
                                        stream = st,
                                    )
                                    onPlay(directSid, 1)
                                },
                        ) {
                            if (poster.isNotEmpty()) {
                                AsyncImage(poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                            Box(Modifier.fillMaxSize().background(Color.Black.copy(0.30f)))
                            Box(
                                Modifier.align(Alignment.Center).size(56.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(0.56f))
                                    .border(1.dp, Color.White.copy(0.36f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp))
                            }
                            Text(
                                block.format.uppercase(),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(0.62f))
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                        if (!block.caption.isNullOrBlank()) {
                            Text(block.caption!!, color = c.secondary, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }

    lightboxUrl?.let { url -> DetailImagePreview(url) { lightboxUrl = null } }
}

@Composable
internal fun DetailImagePreview(url: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(.88f)).clickable(onClick = onDismiss)) {
            AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp).size(44.dp)
                .clip(CircleShape).background(Color.Black.copy(.62f)).pressClick(label = "关闭预览", onClick = onDismiss),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

private const val EpisodeColumns = 6
private const val CollapsedEpisodeRows = 3

@Composable
private fun DetailEpisodeRow(
    episodes: List<HGEpisode>,
    row: Int,
    last: Boolean,
    currentNumber: Int?,
    reversed: Boolean,
    textual: Boolean,
    inset: Dp,
    onPick: (Int) -> Unit,
) {
    val colors = IdjThemeColors
    val top = if (row == 0) 12.dp else 0.dp
    val bottom = if (last) 12.dp else 0.dp
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    val strip = Modifier.fillMaxWidth().padding(horizontal = inset)
    val surface = if (last) {
        val shade = if (colors.dark) colors.bg.copy(alpha = .45f) else colors.text.copy(alpha = .14f)
        strip.dropShadow(shape, Shadow(radius = 18.dp, spread = (-7).dp, offset = DpOffset(0.dp, 5.dp), color = shade))
    } else strip
    Column(surface.clip(shape).background(colors.card)) {
        if (row == 0) FilmEdge() else HorizontalDivider(color = colors.bg)
        Row(Modifier.fillMaxWidth()) {
            repeat(EpisodeColumns) { column ->
                val position = row * EpisodeColumns + column
                val episode = episodes.getOrNull(if (reversed) episodes.lastIndex - position else position)
                if (episode == null) {
                    Spacer(Modifier.weight(1f))
                } else {
                    val current = episode.ep == currentNumber
                    val label = if (textual) EpisodeNames.cell(episode, true) else episode.ep.toString().padStart(2, '0')
                    Box(Modifier.weight(1f).heightIn(min = 46.dp)
                        .pressClick(label = EpisodeNames.full(episode)) { onPick(episode.ep) }
                        .semantics { selected = current }, contentAlignment = Alignment.Center) {
                        if (current) {
                            val marker = homeSkin.detailPencil
                            Canvas(Modifier.size(48.dp, 38.dp)) {
                                drawOval(colors.selectionFill, Offset(size.width * .07f, size.height * .12f),
                                    DrawSize(size.width * .86f, size.height * .76f))
                                drawScribbleEllipse(marker, 1.8.dp.toPx(), seed = 29, inset = 3.dp.toPx())
                                drawScribbleEllipse(marker.copy(alpha = .42f), 1.1.dp.toPx(), seed = 11, inset = 2.dp.toPx())
                            }
                        }
                        Text(label, color = if (current) colors.accent else colors.secondary,
                            fontSize = if (textual) 12.sp else if (current) 18.sp else 16.sp,
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                            lineHeight = if (textual) 16.sp else 21.sp, textAlign = TextAlign.Center,
                            maxLines = if (textual) 2 else 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (last) FilmEdge()
    }
}

@Composable
private fun FilmEdge() {
    val color = homeSkin.filmEdge
    Canvas(Modifier.fillMaxWidth().height(11.dp)) {
        val count = (size.width / 12.dp.toPx()).roundToInt().coerceAtLeast(1)
        val pitch = size.width / count
        repeat(count) { index ->
            drawRect(color, Offset((index + .22f) * pitch, 3.5.dp.toPx()), DrawSize(pitch * .56f, 4.dp.toPx()))
        }
    }
}

@Composable
private fun ChannelSection(channels: List<HGEpisode>, sid: String, resume: WatchProgress?, onPlay: (String, Int) -> Unit, inset: Dp) {
    var channelGroup by rememberSaveable(sid) { mutableStateOf<String?>(null) }
    val groups = remember(channels) { channels.mapNotNull { it.page?.takeIf(String::isNotBlank) }.distinct() }
    val group = channelGroup?.takeIf { it in groups } ?: resume?.let { channels.getOrNull(it.episodeIndex)?.page } ?: groups.firstOrNull()
    VideoSectionHeader("频道", "共 ${channels.size} 个", inset, Modifier.padding(top = 20.dp), marker = homeSkin.detailPencil)
    if (groups.size > 1) LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(groups, key = { it }) { name -> ToneChip(name, name == group, neutral = true, small = true) { channelGroup = name } }
    }
    val matching = remember(channels, group) { channels.indices.filter { group == null || channels[it].page == group } }
    val ranges = remember(matching.size) { EpisodeGroups.ranges(matching.size, groupLimit = 90) }
    var selected by rememberSaveable(sid, group) {
        val position = matching.indexOf(resume?.episodeIndex ?: -1)
        mutableIntStateOf(ranges.indexOfFirst { position in it }.coerceAtLeast(0))
    }
    val range = ranges.getOrNull(selected) ?: ranges.firstOrNull() ?: return
    if (ranges.size > 1) LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(ranges) { index, part ->
            ToneChip("${part.first + 1}–${part.last + 1}", part == range, neutral = true, small = true) { selected = index }
        }
    }
    val shown = matching.subList(range.first, range.last + 1)
    EpisodeRows(channels, shown, textColumns(LocalLayoutMetrics.current.episodeCols), resume?.episodeIndex, textual = true,
        modifier = Modifier.padding(horizontal = inset).padding(top = 10.dp)) { index -> onPlay(sid, channels[index].ep) }
}

internal fun clockText(seconds: Double): String {
    val s = seconds.toInt()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.copyOnLongPress(text: String): Modifier {
    if (text.isEmpty()) return this
    val ctx = LocalContext.current
    val haptics = rememberHaptics()
    return combinedClickable(remember { MutableInteractionSource() }, null, onLongClickLabel = "复制剧名", onLongClick = {
        // 泛型 getSystemService(Class) 是 API 23 才有的，Android 5 上要用字符串版本
        (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)?.setPrimaryClip(android.content.ClipData.newPlainText("title", text))
        haptics.longPress()
        GlassToast.show("已复制剧名")
    }, onClick = {})
}

internal fun dramaSourceKey(seriesId: String): String = when {
    com.iduanju.jiebudiao.core.plugin.PluginVideo.isPlugin(seriesId) -> "plugin:" + com.iduanju.jiebudiao.core.plugin.PluginVideo.pluginId(seriesId).orEmpty()
    seriesId.startsWith("cms:") -> "cms:" + seriesId.removePrefix("cms:").substringBefore(":")
    else -> ""
}

internal fun actorSearchRoute(name: String, seriesId: String): String {
    val src = dramaSourceKey(seriesId)
    return if (src.isNotEmpty()) "actorSearch/${android.net.Uri.encode(name)}?source=${android.net.Uri.encode(src)}"
    else "actorSearch/${android.net.Uri.encode(name)}"
}

@Composable
internal fun CastShelf(cast: List<com.iduanju.jiebudiao.core.hongguo.HGCelebrity>, seriesId: String, inset: Dp) {
    val c = IdjThemeColors
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
    val ia = IdjApp.instance
    val fallbackPid = remember(seriesId) { com.iduanju.jiebudiao.core.plugin.PluginVideo.pluginId(seriesId) }
    VideoSectionHeader("演员", inset = inset, modifier = Modifier.padding(top = 24.dp), marker = homeSkin.detailPencil)
    LazyRow(Modifier.padding(top = 12.dp), contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(cast, key = { i, p -> "$i:${p.id}" }) { _, p ->
            Column(
                Modifier
                    .width(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = p.id.isNotBlank() || p.name.isNotBlank()) {
                        val pid = p.pluginId?.takeIf { it.isNotBlank() } ?: fallbackPid
                        val canOpenPerson = p.id.isNotBlank() && !pid.isNullOrBlank() && ia.plugins.hasCapability(pid, "person")
                        if (canOpenPerson) {
                            go(
                                "actor/${android.net.Uri.encode(p.id)}" +
                                    "?name=${android.net.Uri.encode(p.name)}" +
                                    "&avatar=${android.net.Uri.encode(p.avatar)}" +
                                    "&role=${android.net.Uri.encode(p.role)}" +
                                    "&intro=${android.net.Uri.encode(p.intro)}" +
                                    "&pluginId=${android.net.Uri.encode(pid)}",
                            )
                        } else if (p.name.isNotBlank()) {
                            go(actorSearchRoute(p.name, seriesId))
                        }
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(c.card), contentAlignment = Alignment.Center) {
                    Text(p.name.take(1), color = c.secondary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    if (p.avatar.isNotEmpty()) AsyncImage(p.avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Text(p.name, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                if (p.role.isNotEmpty()) Text(p.role, color = c.secondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ExpandLink(expanded: Boolean, onClick: () -> Unit) {
    MoreLink(if (expanded) "收起" else "展开", if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, onClick)
}

@Composable
private fun Intro(text: String, inset: Dp) {
    val colors = IdjThemeColors
    var open by rememberSaveable(text) { mutableStateOf(false) }
    var clamped by remember(text) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp).animateContentSize(DS.panel())) {
        VideoSectionHeader("剧情简介", inset = inset, modifier = Modifier.heightIn(min = 44.dp), marker = homeSkin.detailPencil) {
            if (clamped || open) ExpandLink(open) { open = !open }
        }
        Text(text, color = colors.secondary, fontSize = 14.sp, lineHeight = 25.sp,
            maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!open) clamped = it.hasVisualOverflow },
            modifier = Modifier.padding(horizontal = inset).padding(top = 6.dp)
                .clickable(remember { MutableInteractionSource() }, null, enabled = clamped || open) { open = !open })
    }
}

@Composable
internal fun RelatedShelf(
    items: List<HGSeries>,
    currentId: String,
    onOpen: (String) -> Unit,
    inset: Dp,
) {
    val c = IdjThemeColors
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
    val cardWidth = ((LocalLayoutMetrics.current.widthDp.dp - inset * 2 - 24.dp) / 3).coerceAtMost(128.dp)
    val cardHeight = cardWidth * (4f / 3f)
    VideoSectionHeader("系列", "共 ${items.size} 季", inset = inset, modifier = Modifier.padding(top = 4.dp), marker = homeSkin.detailPencil) {
        MoreLink("搜全系列", Icons.Filled.Search) {
            val base = com.iduanju.jiebudiao.core.hongguo.SeasonParser.parse(items.firstOrNull { it.seriesId == currentId }?.title ?: "").base
            if (base.isNotBlank()) go(actorSearchRoute(base, currentId))
        }
    }
    LazyRow(Modifier.padding(top = 8.dp), contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(items.distinctBy { it.seriesId }, key = { it.seriesId }) { s ->
            val on = s.seriesId == currentId
            Column(Modifier.width(cardWidth).pressClick(0.97f, enabled = !on, label = s.title) { onOpen(s.seriesId) }) {
                Box(Modifier.size(cardWidth, cardHeight)) {
                    PosterArt(s.cover, Modifier.fillMaxSize(), corner = 12.dp)
                    if (on) Box(Modifier.padding(6.dp).height(18.dp).clip(RoundedCornerShape(5.dp)).background(Color.Black.copy(alpha = .65f)).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                        Text("当前", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Text(s.title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                val seasonLabel = com.iduanju.jiebudiao.core.hongguo.SeasonParser.label(s, items)
                val sub = listOfNotNull(seasonLabel, if (s.episodeCount > 0) "${s.episodeCount} 集" else null).joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, color = c.secondary, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

internal data class SwitchSourceCandidate(
    val sourceKey: String,
    val sourceLabel: String,
    val series: HGSeries,
    val tier: Int,
)
