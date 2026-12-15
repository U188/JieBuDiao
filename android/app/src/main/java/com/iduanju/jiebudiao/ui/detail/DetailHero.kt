package com.iduanju.jiebudiao.ui.detail

import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGSeriesDetail
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** High-contrast primary CTA pill: crisp deep ink on light / luminous white on dark, with embedded resume progress line. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun PrimaryPlayButton(
    title: String,
    resumeFraction: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 50.dp,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val c = IdjThemeColors
    val bg = if (c.dark) Color.White else Color(0xFF14171F)
    val fg = if (c.dark) Color(0xFF111317) else Color.White
    Box(
        modifier
            .height(height)
            .clip(CircleShape)
            .background(bg)
            .combinedClickable(enabled = enabled, onClick = onClick, onLongClickLabel = onLongClick?.let { "从头观看" }, onLongClick = onLongClick)
            .semantics { contentDescription = if (onLongClick == null) title else "$title，长按从头观看" },
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp), tint = fg)
            Text(title, color = fg, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (resumeFraction > 0.02f) {
            val barColor = c.accent
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.5.dp).background(barColor.copy(alpha = 0.24f)),
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(resumeFraction.coerceIn(0.06f, 1f)).background(barColor))
            }
        }
    }
}

/** Cinema Editorial Hero: adapts between 3:4 portrait short dramas and 16:9 widescreen single-episode videos. */
@Composable
internal fun DetailHero(
    d: HGSeriesDetail?,
    sid: String,
    coverHint: String = "",
    titleHint: String = "",
    collapseProgress: Float = 0f,
    canSwitchSource: Boolean = false,
    onSwitchSource: () -> Unit = {},
) {
    val c = IdjThemeColors
    val coverUrl = d?.cover?.takeIf { it.isNotEmpty() } ?: coverHint
    val displayTitle = d?.title?.takeIf { it.isNotEmpty() } ?: titleHint
    val isWidescreen = d != null && !d.isLive && d.episodes.size <= 1 && !com.iduanju.jiebudiao.data.Catalog.isHongguo(sid) && d.episodeLabel == "长视频"

    if (isWidescreen && coverUrl.isNotEmpty()) {
        // Apple TV+ style 16:9 widescreen hero (never crops horizontal long-video stills into a 3:4 box)
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f)) {
                AsyncImage(coverUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(0.42f),
                            0.38f to Color.Transparent,
                            0.80f to c.bg.copy(0.76f),
                            1f to c.bg,
                        ),
                    ),
                )
            }
            Column(Modifier.padding(horizontal = 20.dp).offset(y = (-14).dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (d?.source?.isNotBlank() == true) {
                    SourceBadgePill(d.source, canSwitchSource, onSwitchSource)
                }
                Text(
                    displayTitle, color = c.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 28.sp,
                    modifier = Modifier.copyOnLongPress(displayTitle),
                )
                val meta = listOfNotNull(d?.author?.ifEmpty { null }).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, color = c.secondary, fontSize = 13.sp, maxLines = 1)
                if (d != null) InlineStatsRow(d)
            }
        }
        return
    }

    Box(Modifier.fillMaxWidth()) {
        if (coverUrl.isNotEmpty()) {
            Box(Modifier.matchParentSize().clipToBounds()) { BlurredCover(coverUrl, Modifier.fillMaxSize().scale(1.14f)) }
            Box(
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(0.32f),
                        0.32f to Color.Black.copy(0.10f),
                        0.74f to c.bg.copy(0.80f),
                        1f to c.bg,
                    ),
                ),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 56.dp, start = 20.dp, end = 20.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                Modifier
                    .size(114.dp, 152.dp)
                    .continuitySharedElement("poster-$sid")
                    .shadow(16.dp, RoundedCornerShape(14.dp), ambientColor = Color.Black.copy(0.42f), spotColor = Color.Black.copy(0.42f))
                    .border(0.7.dp, Color.White.copy(if (c.dark) 0.16f else 0.45f), RoundedCornerShape(14.dp)),
            ) {
                PosterArt(coverUrl, Modifier.fillMaxSize(), corner = 14.dp)
            }
            Column(Modifier.weight(1f).padding(bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val srcLabel = d?.source?.takeIf { it.isNotBlank() }
                if (srcLabel != null) SourceBadgePill(srcLabel, canSwitchSource, onSwitchSource)
                Text(
                    displayTitle,
                    color = c.text,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 28.sp,
                    modifier = Modifier
                        .continuitySharedElement("title-$sid")
                        .graphicsLayer {
                            val t = collapseProgress.coerceIn(0f, 1f)
                            val s = 1f - 0.14f * t
                            transformOrigin = TransformOrigin(0f, 0.5f)
                            scaleX = s
                            scaleY = s
                            translationY = -14f * t
                            alpha = (1f - (t / 0.65f)).coerceIn(0f, 1f)
                        }
                        .copyOnLongPress(displayTitle),
                )
                val epsText = d?.let(::episodeCountText)?.takeIf { it.isNotEmpty() }
                val meta = listOfNotNull(
                    d?.let { if (it.episodeLabel.isEmpty()) epsText else DS.spaced(it.episodeLabel) },
                    d?.author?.ifEmpty { null },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, color = c.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (d != null) InlineStatsRow(d)
            }
        }
    }
}

/** Frameless high-density inline metrics row (replaces orphan 1/3-width Stats card; occupies 0 dp when empty). */
@Composable
internal fun InlineStatsRow(d: HGSeriesDetail, modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    val hasAny = d.rating > 0 || d.hotText.isNotEmpty() || d.favoriteCount > 0
    if (!hasAny) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (d.rating > 0) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Icon(Icons.Filled.Star, null, Modifier.size(13.dp), tint = c.accentWarm)
                Text(String.format("%.1f", d.rating), color = c.accentWarm, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (d.hotText.isNotEmpty()) {
            if (d.rating > 0) Text("·", color = c.tertiary, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Icon(Icons.Filled.LocalFireDepartment, null, Modifier.size(13.dp), tint = c.accentWarm)
                Text(DS.spaced(d.hotText), color = c.secondary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (d.favoriteCount > 0) {
            if (d.rating > 0 || d.hotText.isNotEmpty()) Text("·", color = c.tertiary, fontSize = 12.sp)
            Text("${DS.count(d.favoriteCount)} 收藏", color = c.secondary, fontSize = 12.5.sp)
        }
    }
}

/** Coral-red Heart button (`c.favorite` #FF5FA8 when active, matching iOS STVTheme.favorite). */
@Composable
internal fun Heart(sid: String, d: HGSeriesDetail, size: Dp, floating: Boolean = false) {
    val c = IdjThemeColors
    val lib = IdjApp.instance.library
    val haptics = rememberHaptics()
    val fav = lib.isFavorite(sid)
    val s by animateFloatAsState(if (fav) 1f else 0.9f, DS.press(), label = "heart")
    Box(
        Modifier.size(size)
            .then(
                if (fav) {
                    Modifier
                        .clip(CircleShape)
                        .background(c.favorite.copy(alpha = if (c.dark) 0.18f else 0.12f))
                        .ymDashedRim(CircleShape, c.favorite.copy(alpha = 0.42f), strokeWidth = 1.1.dp, dashOn = 5.5.dp, dashOff = 3.8.dp)
                } else {
                    Modifier.ymControlSurface(CircleShape, floating = floating)
                },
            )
            .pressClick(label = if (fav) "取消收藏" else "收藏") {
                haptics.tick()
                lib.toggleFavorite(sid, d.title, d.cover)
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            null,
            Modifier.size(22.dp).scale(s / 0.95f),
            tint = if (fav) c.favorite else c.text,
        )
    }
}

@Composable
internal fun SourceBadgePill(source: String, switchable: Boolean, onSwitch: () -> Unit) {
    if (!switchable) {
        DSStatus(source, StatusTone.Accent)
        return
    }
    val c = IdjThemeColors
    Row(
        Modifier
            .height(22.dp)
            .clip(CircleShape)
            .background(c.accentSoft)
            .border(0.6.dp, c.accent.copy(alpha = 0.35f), CircleShape)
            .pressClick(label = "$source，点击换源", onClick = onSwitch)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(c.accent))
        Text(source, color = c.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(12.dp), tint = c.accent)
    }
}

@Composable
internal fun SwitchSourceButton(size: Dp, floating: Boolean = false, onClick: () -> Unit) {
    val c = IdjThemeColors
    val haptics = rememberHaptics()
    Box(
        Modifier.size(size)
            .ymControlSurface(CircleShape, floating = floating)
            .pressClick(label = "换源") {
                haptics.tick()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(21.dp), tint = c.text)
    }
}

@Composable
internal fun ShareButton(title: String, size: Dp) {
    val c = IdjThemeColors
    val ctx = LocalContext.current
    Box(
        Modifier.size(size)
            .ymControlSurface(CircleShape, floating = false)
            .pressClick(label = "分享") {
                if (title.isNotBlank()) {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, title)
                    }
                    runCatching { ctx.startActivity(Intent.createChooser(intent, "分享剧名")) }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Share, null, Modifier.size(19.dp), tint = c.text)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TabletPortraitHero(
    d: HGSeriesDetail,
    sid: String,
    playTitle: String,
    resumeFraction: Float,
    startEp: Int,
    canSwitchSource: Boolean = false,
    onSwitchSource: () -> Unit = {},
    onPlayFromBeginning: (String, Int) -> Unit = { _, _ -> },
    onPlay: (String, Int) -> Unit,
) {
    val c = IdjThemeColors
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
    val epsLabel = episodeCountText(d)

    Box(
        Modifier
            .fillMaxWidth(),
    ) {
        Box(Modifier.matchParentSize().clipToBounds()) {
            BlurredCover(d.cover, Modifier.fillMaxSize().scale(1.12f), alpha = if (c.dark) 0.28f else 0.14f)
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to c.bg.copy(alpha = 0.16f),
                            0.55f to c.bg.copy(alpha = 0.78f),
                            1f to c.bg,
                        ),
                    ),
            )
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(176.dp)
                    .aspectRatio(3f / 4f)
                    .shadow(16.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black.copy(0.42f), spotColor = Color.Black.copy(0.42f)),
            ) {
                PosterArt(d.cover, Modifier.fillMaxSize(), corner = 16.dp)
            }

            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (d.source.isNotBlank()) SourceBadgePill(d.source, canSwitchSource, onSwitchSource)
                    val epBadge = if (d.episodeLabel.isEmpty()) epsLabel else DS.spaced(d.episodeLabel)
                    if (epBadge.isNotEmpty()) HeroStatChip(epBadge)
                    if (d.author.isNotEmpty()) HeroStatChip(d.author)
                }

                Text(
                    d.title,
                    color = c.text,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 32.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                InlineStatsRow(d)

                if (d.tags.isNotEmpty()) {
                    Text(d.tags.distinct().take(6).joinToString(" · "), color = c.secondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                if (d.cast.isEmpty() && d.actors.isNotEmpty()) {
                    val actors = d.actors.filter { it.isNotBlank() }
                    if (actors.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("主演", color = c.secondary, fontSize = 12.sp)
                            actors.take(6).forEach { actorName ->
                                Box(
                                    Modifier.height(26.dp).clip(CircleShape).background(c.glass).border(0.6.dp, c.hairline, CircleShape)
                                        .clickable { go(actorSearchRoute(actorName, sid)) }.padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Text(actorName, color = c.text, fontSize = 12.sp, maxLines = 1) }
                            }
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (d.blocks.isEmpty() && d.nestedItems.isEmpty()) {
                        PrimaryPlayButton(playTitle, resumeFraction, d.episodes.isNotEmpty(), Modifier.weight(1f), height = 50.dp,
                            onLongClick = { onPlayFromBeginning(sid, startEp) }) { onPlay(sid, startEp) }
                    }
                    Heart(sid, d, 50.dp)
                    if (canSwitchSource) SwitchSourceButton(50.dp, onClick = onSwitchSource)
                    ShareButton(d.title, 50.dp)
                }
            }
        }
    }
}

@Composable
internal fun HeroStatChip(text: String) {
    val c = IdjThemeColors
    Box(
        Modifier
            .height(24.dp)
            .clip(CircleShape)
            .background(c.glass)
            .border(0.6.dp, c.hairline, CircleShape)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = c.secondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
