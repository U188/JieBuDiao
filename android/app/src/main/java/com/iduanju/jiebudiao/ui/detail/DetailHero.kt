package com.iduanju.jiebudiao.ui.detail

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGSeriesDetail
import com.iduanju.jiebudiao.data.Catalog
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin

internal val detailBarHeight = 50.dp
internal val detailMarker: Color
    @Composable get() = homeSkin.detailPencil

@Composable
internal fun PrimaryPlayButton(
    title: String,
    resumeFraction: Float,
    compact: Boolean,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    val colors = IdjThemeColors
    val ringSize = if (compact) 17.dp else 19.dp
    val surface = if (!compact) {
        Modifier.dropShadow(CircleShape, Shadow(radius = 14.dp, color = colors.accent.copy(alpha = .18f), offset = DpOffset(0.dp, 5.dp)))
    } else Modifier
    Box(
        Modifier.heightIn(min = 46.dp).pressLongClick(
            label = title, longLabel = "从头观看", onLongClick = onLongClick, onClick = onClick,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            surface.clip(CircleShape).background(colors.accent)
                .heightIn(min = if (compact) 28.dp else 32.dp)
                .padding(start = if (compact) 6.dp else 8.dp, end = if (compact) 10.dp else 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(ringSize), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().padding(1.dp)) {
                    val stroke = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(colors.onAccent.copy(alpha = .28f), style = stroke)
                    if (resumeFraction > 0f) {
                        drawArc(colors.onAccent, -90f, 360f * resumeFraction.coerceAtMost(1f), false, style = stroke)
                    }
                }
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(14.dp), tint = colors.onAccent)
            }
            Text(title, color = colors.onAccent, fontSize = if (compact) 12.sp else 13.sp,
                lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun DetailHero(
    detail: HGSeriesDetail?,
    sid: String,
    stacked: Boolean,
    playButton: @Composable () -> Unit,
) {
    val colors = IdjThemeColors
    val inset = LocalLayoutMetrics.current.pagePadding
    val previewCover = remember(sid) { Catalog.peekCover(sid) }
    val cover = detail?.cover?.takeIf { it.isNotBlank() } ?: previewCover
    val context = LocalContext.current
    val request = remember(context, cover, previewCover) {
        ImageRequest.Builder(context).data(cover).crossfade(false)
            .apply { if (previewCover.isNotBlank()) placeholderMemoryCacheKey(previewCover) }.build()
    }
    val title = detail?.title?.takeIf { it.isNotBlank() } ?: remember(sid) { Catalog.peekTitle(sid) }
    val wide = remember(sid, detail) {
        val film = detail ?: Catalog.peekDetail(sid)
        film != null && !film.isLive && film.episodes.size <= 1 && !Catalog.isHongguo(sid) && film.episodeLabel == "长视频"
    }
    var preview by remember(cover) { mutableStateOf(false) }
    val artwork = Modifier.videoPosterTransition(sid).pressClick(.99f, label = "查看完整海报") { preview = true }
    if (stacked || wide) {
        Column(Modifier.fillMaxWidth().padding(top = if (stacked) 0.dp else detailBarHeight)) {
            if (cover.isNotBlank()) {
                AsyncImage(request, null, Modifier.fillMaxWidth().padding(horizontal = inset)
                    .aspectRatio(if (wide) 16f / 9f else 3f / 4f).then(artwork).clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Crop)
            }
            DetailInfo(detail, sid, title, Modifier.padding(horizontal = inset, vertical = 14.dp), 28, playButton)
        }
    } else {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxWidth
            val titleSize = (width.value * .09f).toInt().coerceIn(31, 44)
            if (cover.isNotBlank()) {
                Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
                    AsyncImage(
                        request, null,
                        Modifier.width((width * .71f).coerceAtMost(380.dp)).fillMaxHeight().then(artwork)
                            .drawWithCache {
                                val horizontal = Brush.horizontalGradient(0f to colors.bg, .24f to colors.bg.copy(alpha = .9f), .57f to Color.Transparent)
                                val vertical = Brush.verticalGradient(
                                    0f to colors.bg, .18f to colors.bg.copy(alpha = .75f),
                                    .36f to Color.Transparent, .78f to Color.Transparent, 1f to colors.bg,
                                )
                                onDrawWithContent {
                                    drawContent()
                                    drawRect(horizontal)
                                    drawRect(vertical)
                                }
                            },
                        contentScale = ContentScale.Crop,
                        alpha = if (colors.dark) .74f else 1f,
                    )
                }
            }
            Box(Modifier.fillMaxWidth().detailWash().padding(top = detailBarHeight)
                .heightIn(min = (width * .51f).coerceIn(178.dp, 254.dp))
                .padding(horizontal = inset, vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                DetailInfo(detail, sid, title, Modifier.fillMaxWidth(if (cover.isBlank()) 1f else .6f), titleSize, playButton)
            }
        }
    }
    if (preview) DetailImagePreview(cover) { preview = false }
}

@Composable
private fun Modifier.detailWash(): Modifier {
    val skin = homeSkin
    val start = skin.detailWash ?: return this
    return drawWithCache {
        val origin = Offset(0f, size.height * .56f)
        val radius = size.height * .44f
        val wash = Brush.radialGradient(
            0f to start, .55f to skin.detailHeroEnd.copy(alpha = .78f), 1f to skin.detailHeroEnd.copy(alpha = 0f),
            center = origin, radius = radius,
        )
        onDrawBehind {
            scale(scaleX = size.width * .72f / radius, scaleY = 1f, pivot = origin) {
                drawCircle(wash, radius, origin)
            }
        }
    }
}

@Composable
private fun DetailInfo(
    detail: HGSeriesDetail?,
    sid: String,
    title: String,
    modifier: Modifier,
    titleSize: Int,
    playButton: @Composable () -> Unit,
) {
    val colors = IdjThemeColors
    val label = detail?.episodeLabel.orEmpty()
    val finished = label.contains("完结") && !label.contains("未完结")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, modifier = Modifier.weight(1f, fill = false).videoTitleTransition(sid).copyOnLongPress(title),
                color = colors.text, fontSize = titleSize.sp, lineHeight = (titleSize * 1.22f).sp,
                fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (finished) {
                val ink = homeSkin.detailStamp
                val shape = RoundedCornerShape(4.dp)
                Text("完\n结", Modifier.background(colors.surface, shape).border(1.dp, ink, shape).padding(2.dp),
                    color = ink, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, lineHeight = 12.sp)
            }
        }
        if (detail != null) {
            val tags = detail.tags.filter { it.isNotBlank() }.distinct().joinToString(" · ")
            if (tags.isNotEmpty()) {
                Text(tags, color = colors.secondary, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val meta = listOfNotNull(
                label.takeIf { !finished && it.isNotBlank() && !it.matches(Regex("""[共全]?\s*\d+\s*集""")) },
                detail.author.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, color = colors.secondary, style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            InlineStatsRow(detail)
            playButton()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InlineStatsRow(detail: HGSeriesDetail) {
    if (detail.rating <= 0 && detail.hotText.isBlank() && detail.favoriteCount <= 0) return
    val colors = IdjThemeColors
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (detail.rating > 0) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(Icons.Filled.Star, null, Modifier.size(15.dp), tint = colors.text)
                Text("%.1f".format(detail.rating), color = colors.text, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (detail.hotText.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Icon(Icons.Filled.LocalFireDepartment, null, Modifier.size(13.dp), tint = colors.secondary)
                Text(DS.spaced(detail.hotText), color = colors.secondary, style = IdjType.meta)
            }
        }
        if (detail.favoriteCount > 0) {
            Text("${DS.count(detail.favoriteCount)} 收藏", color = colors.secondary, style = IdjType.meta)
        }
    }
}

@Composable
internal fun DetailNavigation(
    detail: HGSeriesDetail?,
    sid: String,
    pinned: Boolean,
    switchable: Boolean,
    onSwitch: () -> Unit,
    onBack: () -> Unit,
    playButton: @Composable () -> Unit,
) {
    val colors = IdjThemeColors
    val context = LocalContext.current
    val library = IdjApp.instance.library
    val haptics = rememberHaptics()
    val padding = LocalLayoutMetrics.current.pagePadding - 11.dp
    Row(Modifier.fillMaxWidth().height(detailBarHeight).padding(horizontal = padding), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).pressClick(label = "返回", onClick = onBack), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBackIos, null, Modifier.size(18.dp), tint = colors.text)
        }
        if (pinned && detail != null) {
            Text(detail.title, Modifier.weight(1f).padding(end = 6.dp), color = colors.text, fontSize = 16.sp,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.widthIn(max = 136.dp)) { playButton() }
        } else {
            val source = detail?.source.orEmpty().ifBlank { if (switchable) "换源" else "" }
            Box(Modifier.weight(1f)) {
                Row(Modifier.height(44.dp).then(if (switchable) Modifier.pressClick(label = "$source，切换片源", onClick = onSwitch) else Modifier),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(source, Modifier.weight(1f, fill = false), color = colors.text, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (switchable) Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(16.dp), tint = colors.text)
                }
            }
        }
        if (detail != null) {
            val favorite = library.isFavorite(sid)
            Box(Modifier.size(44.dp).pressClick(label = if (favorite) "取消收藏" else "收藏") {
                haptics.tick()
                library.toggleFavorite(sid, detail.title, detail.cover)
            }, contentAlignment = Alignment.Center) {
                Icon(if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null,
                    Modifier.size(21.dp), tint = if (favorite) colors.favorite else colors.text)
            }
            if (detail.title.isNotBlank()) {
                Box(Modifier.size(44.dp).pressClick(label = "分享") {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, detail.title)
                    }
                    runCatching { context.startActivity(Intent.createChooser(intent, "分享剧名")) }
                }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Share, null, Modifier.size(20.dp), tint = colors.text)
                }
            }
        }
    }
}
