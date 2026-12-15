package com.iduanju.jiebudiao.ui.detail

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Dimension
import coil.size.Scale
import coil.size.Size

@Composable
internal fun DetailBody(
    d: HGSeriesDetail,
    sid: String,
    resume: WatchProgress?,
    eps: List<HGEpisode>,
    lineIndex: Int,
    onLine: (Int) -> Unit,
    picker: EpisodePickerState,
    onPlay: (String, Int) -> Unit,
    onPlayFromBeginning: (String, Int) -> Unit = onPlay,
    onOpenSeries: (String) -> Unit,
    onOpenAllEpisodes: () -> Unit,
    playTitle: String,
    resumeFraction: Float,
    startEp: Int,
    canSwitchSource: Boolean = false,
    onSwitchSource: () -> Unit = {},
    showActions: Boolean = true,
    onActions: (Float) -> Unit,
) {
    val c = IdjThemeColors
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current

    if (showActions) {
        Row(
            Modifier.padding(horizontal = 20.dp).padding(top = 14.dp).onGloballyPositioned { onActions(it.boundsInRoot().bottom) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (d.blocks.isEmpty() && d.nestedItems.isEmpty()) {
                PrimaryPlayButton(playTitle, resumeFraction, eps.isNotEmpty(), Modifier.weight(1f), height = 48.dp,
                    onLongClick = { onPlayFromBeginning(sid, startEp) }) { onPlay(sid, startEp) }
            }
            Heart(sid, d, 48.dp)
            if (canSwitchSource) SwitchSourceButton(48.dp, onClick = onSwitchSource)
            ShareButton(d.title, 48.dp)
        }
    }

    // Unified info block: restrained tag line + actor chips + cleanly folding synopsis (no Pill Soup!)
    val uniqueTags = remember(d.tags) { d.tags.distinct().filter { it.isNotBlank() } }
    if (uniqueTags.isNotEmpty()) {
        LazyRow(Modifier.padding(top = 14.dp), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(uniqueTags, key = { it }) { t ->
                Box(Modifier.height(24.dp).clip(RoundedCornerShape(7.dp)).background(c.glass).padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
                    Text(t, color = c.secondary, fontSize = 11.5.sp)
                }
            }
        }
    }
    if (d.cast.isEmpty() && d.actors.isNotEmpty()) {
        val actors = d.actors.filter { it.isNotBlank() }.distinct()
        if (actors.isNotEmpty()) {
            LazyRow(
                Modifier.padding(top = 10.dp),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item { Text("主演", color = c.secondary, fontSize = 12.sp) }
                items(actors, key = { it }) { actorName ->
                    Box(
                        Modifier.height(26.dp).clip(CircleShape).background(c.glass).border(0.6.dp, c.hairline, CircleShape)
                            .clickable { go(actorSearchRoute(actorName, sid)) }.padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(actorName, color = c.text, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
    if (d.nestedItems.isNotEmpty()) {
        RichNestedListSection(
            items = d.nestedItems,
            horizontalPadding = 20.dp,
            onOpenSeries = onOpenSeries,
        )
    } else if (d.blocks.isNotEmpty()) {
        RichDetailBlocksSection(
            blocks = d.blocks,
            fallbackTitle = d.title,
            fallbackPoster = d.cover,
            sourceName = d.source,
            horizontalPadding = 20.dp,
            onPlay = onPlay,
        )
    } else {
        if (d.desc.isNotEmpty()) Intro(d.desc)

        val epCols = when (LocalLayoutMetrics.current.tier) { SizeTier.Compact -> 6; SizeTier.Medium -> 8; SizeTier.Expanded -> 10 }
        EpisodeSection(d, sid, resume, eps, lineIndex, onLine, picker, onPlay, onOpenAllEpisodes, inset = 20.dp, epCols = epCols, groupSize = 30)
    }
    if (d.relatedSeries.size > 1) RelatedShelf(d.relatedSeries, d.seriesId, onOpenSeries)
    if (d.cast.isNotEmpty()) CastShelf(d.cast, seriesId = sid, inset = 20.dp)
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

    val previewUrl = lightboxUrl
    if (previewUrl != null) {
        Dialog(
            onDismissRequest = { lightboxUrl = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { lightboxUrl = null }) {
                AsyncImage(previewUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                Box(
                    Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp).size(40.dp)
                        .clip(CircleShape).background(Color.Black.copy(0.62f))
                        .pressClick(0.92f, label = "关闭预览") { lightboxUrl = null },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Stable
internal class EpisodePickerState {
    var group by mutableIntStateOf(0)
    var reversed by mutableStateOf(false)
    var channelGroup by mutableStateOf<String?>(null)
}

/**
 * Two-stage Episode Section (matches redesigned iOS DramaDetailView):
 * - Single-episode long video with 1 line hides the redundant `[ 1 ]` grid.
 * - Multi-episode titles (>12 eps) display a crisp 2-row preview anchored near current resume episode + `全部 N 集 · 选集 ›`
 *   to open the full modal drawer, keeping 系列 & 演员 visible on the first screen.
 */
@Composable
internal fun EpisodeSection(
    d: HGSeriesDetail,
    sid: String,
    resume: WatchProgress?,
    eps: List<HGEpisode>,
    lineIndex: Int,
    onLine: (Int) -> Unit,
    picker: EpisodePickerState,
    onPlay: (String, Int) -> Unit,
    onOpenAllEpisodes: () -> Unit,
    inset: Dp = 20.dp,
    epCols: Int = 6,
    groupSize: Int = 30,
) {
    if (d.isLive) { ChannelSection(eps, sid, resume, picker, onPlay, inset, epCols); return }
    if (d.lines.size > 1) {
        SectionHeader2("线路", "共 ${d.lines.size} 条", inset = inset, modifier = Modifier.padding(top = 20.dp))
        LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(d.lines, key = { i, l -> "$i:${l.id}" }) { i, l ->
                ToneChip(l.name.ifBlank { "线路 ${i + 1}" }, i == lineIndex, count = l.episodes.size, enabled = l.episodes.isNotEmpty()) { onLine(i) }
            }
        }
    }
    if (eps.isEmpty()) { EmptyState("暂无剧集", note = if (d.lines.size > 1) "可以换一条线路试试" else null); return }
    // Single-episode long video with a single line needs no `[ 1 ]` episode grid.
    if (eps.size <= 1 && d.lines.size <= 1) return

    val textual = remember(eps) { !sid.all { it.isDigit() } && EpisodeNames.textual(eps) }
    val displayCols = if (textual) textColumns(epCols) else epCols
    val previewCap = displayCols * 2
    val usePreviewDrawer = eps.size > previewCap
    val totalCount = if (textual) eps.size else maxOf(if (d.lines.size > 1) 0 else d.totalEps, eps.size)

    SectionHeader2(
        title = "选集",
        note = "共 $totalCount 集",
        inset = inset,
        modifier = Modifier.padding(top = 20.dp),
    ) {
        if (usePreviewDrawer) {
            MoreLink("全部选集", onClick = onOpenAllEpisodes)
        } else if (eps.size > 1) {
            MoreLink(if (picker.reversed) "倒序" else "正序", Icons.Rounded.SwapVert) { picker.reversed = !picker.reversed }
        }
    }

    val shownIndices = remember(eps.size, resume?.episodeIndex, previewCap, usePreviewDrawer, picker.reversed) {
        if (usePreviewDrawer) {
            val cur = (resume?.episodeIndex ?: 0).coerceIn(0, eps.lastIndex)
            val start = (cur / previewCap) * previewCap
            val end = minOf(start + previewCap, eps.size)
            (start until end).toList()
        } else {
            val all = eps.indices.toList()
            if (picker.reversed) all.reversed() else all
        }
    }

    androidx.compose.animation.AnimatedContent(shownIndices, label = "eps", transitionSpec = { fadeIn(DS.select()) togetherWith fadeOut(DS.select()) }) { list ->
        EpisodeRows(
            episodes = eps,
            range = list.filter { it in eps.indices },
            columns = displayCols,
            current = resume?.episodeIndex,
            textual = textual,
            modifier = Modifier.padding(horizontal = inset).padding(top = 10.dp),
        ) { i -> onPlay(sid, eps[i].ep) }
    }
}

/** Live lists opened from 收藏 / 历史: groups and channels, straight into the player. */
@Composable
internal fun ChannelSection(channels: List<HGEpisode>, sid: String, resume: WatchProgress?, picker: EpisodePickerState, onPlay: (String, Int) -> Unit, inset: Dp, epCols: Int) {
    val groups = remember(channels) { channels.mapNotNull { it.page?.takeIf { p -> p.isNotBlank() } }.distinct() }
    val group = picker.channelGroup?.takeIf { it in groups } ?: resume?.let { channels.getOrNull(it.episodeIndex)?.page } ?: groups.firstOrNull()
    SectionHeader2("频道", "共 ${channels.size} 个", inset = inset, modifier = Modifier.padding(top = 20.dp))
    if (groups.size > 1) LazyRow(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(horizontal = inset), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(groups, key = { it }) { name -> ToneChip(name, name == group, neutral = true, small = true) { picker.channelGroup = name } }
    }
    val shown = remember(channels, group) { channels.indices.filter { group == null || channels[it].page == group }.take(90) }
    EpisodeRows(channels, shown, textColumns(epCols), resume?.episodeIndex, textual = true, modifier = Modifier.padding(horizontal = inset).padding(top = 10.dp)) { i -> onPlay(sid, channels[i].ep) }
}

internal fun episodeCountText(d: HGSeriesDetail): String = when {
    d.isLive -> "${d.episodes.size} 个频道"
    d.lines.size > 1 && d.episodes.size <= 1 -> "${d.lines.size} 条线路"
    d.episodes.size <= 1 && d.totalEps <= 1 -> ""
    else -> "全 ${maxOf(if (d.lines.size > 1) 0 else d.totalEps, d.episodes.size)} 集"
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
internal fun CastShelf(cast: List<com.iduanju.jiebudiao.core.hongguo.HGCelebrity>, seriesId: String = "", inset: Dp = 20.dp) {
    val c = IdjThemeColors
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
    val ia = IdjApp.instance
    val fallbackPid = remember(seriesId) { com.iduanju.jiebudiao.core.plugin.PluginVideo.pluginId(seriesId) }
    SectionHeader2("演员", inset = inset, modifier = Modifier.padding(top = 24.dp))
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
                Box(Modifier.size(56.dp).clip(CircleShape).background(Brush.linearGradient(listOf(c.accent.copy(0.5f), c.accentWarm.copy(0.5f)))), contentAlignment = Alignment.Center) {
                    Text(p.name.take(1), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    if (p.avatar.isNotEmpty()) AsyncImage(p.avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Text(p.name, color = c.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                if (p.role.isNotEmpty()) Text(p.role, color = c.secondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Clean natural-ellipsis synopsis with explicit 展开 ▾ / 收起 ▴ toggle (no half-clipped CJK overlap). */
@Composable
internal fun Intro(
    text: String,
    horizontalPadding: Dp = 20.dp,
    topPadding: Dp = 12.dp,
    collapsedLines: Int = 3,
) {
    val c = IdjThemeColors
    var open by remember { mutableStateOf(false) }
    var clamped by remember { mutableStateOf(false) }
    Column(
        Modifier.padding(horizontal = horizontalPadding).padding(top = topPadding).fillMaxWidth().animateContentSize(DS.panel())
            .clickable(remember { MutableInteractionSource() }, null, enabled = clamped || open) { open = !open },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text,
            color = c.secondary,
            fontSize = 14.sp,
            lineHeight = 22.sp,
            maxLines = if (open) Int.MAX_VALUE else collapsedLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!open) clamped = it.hasVisualOverflow },
        )
        if (clamped || open) {
            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (open) "收起" else "展开", color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Icon(
                    if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    null,
                    Modifier.size(16.dp),
                    tint = c.accent,
                )
            }
        }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    val c = IdjThemeColors
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
internal fun RelatedShelf(
    items: List<HGSeries>,
    currentId: String,
    onOpen: (String) -> Unit,
    inset: Dp = 20.dp,
    cardWidth: Dp = 104.dp,
) {
    val c = IdjThemeColors
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
    val cardHeight = cardWidth * (4f / 3f)
    SectionHeader2("系列", "共 ${items.size} 季", inset = inset, modifier = Modifier.padding(top = 24.dp)) {
        MoreLink("搜全系列", Icons.Filled.Search) {
            val base = com.iduanju.jiebudiao.core.hongguo.SeasonParser.parse(items.firstOrNull { it.seriesId == currentId }?.title ?: "").base
            if (base.isNotBlank()) go(actorSearchRoute(base, currentId))
        }
    }
    LazyRow(Modifier.padding(top = 12.dp), contentPadding = PaddingValues(start = inset, end = inset, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(items.distinctBy { it.seriesId }, key = { it.seriesId }) { s ->
            val on = s.seriesId == currentId
            Column(Modifier.width(cardWidth).pressClick(0.97f, enabled = !on, label = s.title) { onOpen(s.seriesId) }) {
                Box(Modifier.size(cardWidth, cardHeight).then(if (on) Modifier.border(2.dp, c.accent, RoundedCornerShape(16.dp)).padding(4.dp) else Modifier)) {
                    PosterArt(s.cover, Modifier.fillMaxSize(), corner = 12.dp)
                    if (on) Box(Modifier.padding(6.dp).height(18.dp).clip(RoundedCornerShape(5.dp)).background(c.accent).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                        Text("当前", color = c.onAccent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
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
