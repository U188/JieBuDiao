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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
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

/** Magazine primary CTA: champagne-gold gradient capsule, near-black text in both themes, embedded resume line. */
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
    val fg = Color(0xFF14120F)
    Box(
        modifier
            .height(height)
            .shadow(if (c.dark) 0.dp else 10.dp, CircleShape, ambientColor = c.shadowSoft, spotColor = c.shadowSoft)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Color(0xFFE8D2A8), Color(0xFFD9B98C), Color(0xFFB8935A))))
            .border(0.8.dp, Color(0xFFEFE8DC).copy(alpha = 0.35f), CircleShape)
            .combinedClickable(enabled = enabled, onClick = onClick, onLongClickLabel = onLongClick?.let { "从头观看" }, onLongClick = onLongClick)
            .semantics { contentDescription = if (onLongClick == null) title else "$title，长按从头观看" },
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(22.dp), tint = fg)
            Text(title, color = fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.02.em, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (resumeFraction > 0.02f) {
            val barColor = Color(0xFF14120F)
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.5.dp).background(barColor.copy(alpha = 0.24f)),
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(resumeFraction.coerceIn(0.06f, 1f)).background(barColor))
            }
        }
    }
}

/** Editorial issue number: stable decorative folio derived from the series id, not a data claim. */
internal fun magazineNo(sid: String): String {
    val digits = sid.filter { it.isDigit() }
    val n = if (digits.isNotEmpty()) digits.takeLast(6).toIntOrNull() ?: 0 else sid.hashCode()
    return "NO.%02d".format((kotlin.math.abs(n) % 99) + 1)
}

internal fun magazineEyebrow(d: HGSeriesDetail?): String = when {
    d?.isLive == true -> "LIVE"
    d != null && d.episodes.size <= 1 && d.episodeLabel == "长视频" -> "FEATURE"
    d != null && d.blocks.isNotEmpty() -> "STORY"
    d != null && d.nestedItems.isNotEmpty() -> "COLLECTION"
    else -> "ORIGINAL"
}

/** Tracked English eyebrow + folio number, hairline running between them; source pill keeps换源 reachable. */
@Composable
internal fun MagazineEyebrow(
    d: HGSeriesDetail?,
    sid: String,
    canSwitchSource: Boolean = false,
    onSwitchSource: () -> Unit = {},
) {
    val c = IdjThemeColors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            magazineEyebrow(d), color = c.gold, fontSize = 11.sp, fontWeight = FontWeight.Medium,
            letterSpacing = 0.22.em, maxLines = 1,
        )
        Box(Modifier.weight(1f).height(0.7.dp).background(c.hairline))
        Text(
            magazineNo(sid), color = c.secondary, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
            fontSize = 12.sp, letterSpacing = 0.08.em, maxLines = 1,
        )
        if (d?.source?.isNotBlank() == true) SourceBadgePill(d.source, canSwitchSource, onSwitchSource)
    }
}

/** Signature rating block: large gold serif-italic score, /10, and the real rating count under it. */
@Composable
internal fun MagazineRating(d: HGSeriesDetail, modifier: Modifier = Modifier) {
    if (d.rating <= 0) return
    val c = IdjThemeColors
    Column(modifier, horizontalAlignment = Alignment.End) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                String.format("%.1f", d.rating), color = c.gold, fontFamily = FontFamily.Serif,
                fontStyle = FontStyle.Italic, fontWeight = FontWeight.Normal, fontSize = 40.sp, lineHeight = 40.sp, maxLines = 1,
            )
            Text(
                "/10", color = c.gold.copy(alpha = 0.72f), fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
                fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, modifier = Modifier.padding(bottom = 3.dp),
            )
        }
        Text(
            if (d.ratingCount.isNotBlank()) "${DS.spaced(d.ratingCount)} 人评分" else "RATING",
            color = c.secondary, fontSize = 10.5.sp, letterSpacing = 0.12.em, maxLines = 1,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** Meta facts separated by vertical hairlines, ruled top and bottom like a magazine folio line. */
@Composable
internal fun MagazineMetaRow(items: List<String>, modifier: Modifier = Modifier) {
    if (items.isEmpty()) return
    val c = IdjThemeColors
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(0.7.dp).background(c.hairline))
        Row(
            Modifier.fillMaxWidth().padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items.forEachIndexed { i, item ->
                if (i > 0) Box(Modifier.width(0.7.dp).height(12.dp).background(c.hairline))
                Text(
                    item, color = c.secondary, fontSize = 12.5.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (i == items.lastIndex) Modifier.weight(1f, fill = false) else Modifier,
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(0.7.dp).background(c.hairline))
    }
}

internal fun magazineMetaItems(d: HGSeriesDetail?): List<String> {
    if (d == null) return emptyList()
    val epsText = episodeCountText(d).takeIf { it.isNotEmpty() }
    return listOfNotNull(
        if (d.episodeLabel.isEmpty()) epsText else DS.spaced(d.episodeLabel),
        d.author.ifEmpty { null },
        d.hotText.takeIf { it.isNotEmpty() }?.let { "热度 ${DS.spaced(it)}" },
        if (d.favoriteCount > 0) "${DS.count(d.favoriteCount)} 收藏" else null,
    )
}

/**
 * Magazine title block shared by every hero shape: eyebrow/folio, serif
 * headline with the gold rating at its right, hairline-ruled meta line.
 */
@Composable
internal fun MagazineTitleBlock(
    d: HGSeriesDetail?,
    sid: String,
    displayTitle: String,
    collapseProgress: Float = 0f,
    titleSize: Int = 30,
    canSwitchSource: Boolean = false,
    onSwitchSource: () -> Unit = {},
) {
    val c = IdjThemeColors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MagazineEyebrow(d, sid, canSwitchSource, onSwitchSource)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                displayTitle,
                color = c.text,
                fontFamily = FontFamily.Serif,
                fontSize = titleSize.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                lineHeight = (titleSize + 7).sp,
                letterSpacing = (-0.01).em,
                modifier = Modifier
                    .weight(1f)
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
            if (d != null) MagazineRating(d)
        }
        MagazineMetaRow(magazineMetaItems(d))
    }
}

/**
 * Magazine inner-page hero: the poster runs full-bleed and dissolves into
 * the page ground (warm black / cream), the title block sits in the fade.
 * Widescreen long videos keep their 16:10 still, never cropped to portrait.
 */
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
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).continuitySharedElement("poster-$sid")) {
                AsyncImage(coverUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(0.42f),
                            0.38f to Color.Transparent,
                            0.78f to c.bg.copy(0.72f),
                            1f to c.bg,
                        ),
                    ),
                )
            }
            Box(Modifier.padding(horizontal = 20.dp).offset(y = (-10).dp)) {
                MagazineTitleBlock(d, sid, displayTitle, collapseProgress, titleSize = 27, canSwitchSource, onSwitchSource)
            }
        }
        return
    }

    Box(Modifier.fillMaxWidth().heightIn(min = 512.dp)) {
        // Full-bleed poster dissolving into bg; empty cover falls back to a
        // tonal ground with a gold serif initial, never a broken frame.
        Box(Modifier.matchParentSize().clipToBounds().continuitySharedElement("poster-$sid")) {
            if (coverUrl.isNotEmpty()) {
                AsyncImage(coverUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(c.elevated, c.bg)))) {
                    Text(
                        displayTitle.take(1), color = c.gold.copy(alpha = 0.55f), fontFamily = FontFamily.Serif,
                        fontStyle = FontStyle.Italic, fontSize = 120.sp,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 96.dp),
                    )
                }
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(0.38f),
                        0.30f to Color.Transparent,
                        0.58f to c.bg.copy(0.42f),
                        0.82f to c.bg.copy(0.92f),
                        1f to c.bg,
                    ),
                ),
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .statusBarsPadding()
                .padding(top = 220.dp, start = 20.dp, end = 20.dp, bottom = 4.dp),
        ) {
            MagazineTitleBlock(d, sid, displayTitle, collapseProgress, canSwitchSource = canSwitchSource, onSwitchSource = onSwitchSource)
        }
    }
}

/** Inline metrics for tablet/two-pane heads: gold serif-italic rating, then hot/favorite facts. */
@Composable
internal fun InlineStatsRow(d: HGSeriesDetail, modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    val hasAny = d.rating > 0 || d.hotText.isNotEmpty() || d.favoriteCount > 0
    if (!hasAny) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (d.rating > 0) {
            Text(
                String.format("%.1f/10", d.rating), color = c.gold, fontFamily = FontFamily.Serif,
                fontStyle = FontStyle.Italic, fontSize = 17.sp, maxLines = 1,
            )
            if (d.ratingCount.isNotBlank()) {
                Text("${DS.spaced(d.ratingCount)} 人评分", color = c.secondary, fontSize = 12.sp, maxLines = 1)
            }
        }
        if (d.hotText.isNotEmpty()) {
            if (d.rating > 0) Box(Modifier.width(0.7.dp).height(12.dp).background(c.hairline))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Icon(Icons.Filled.LocalFireDepartment, null, Modifier.size(13.dp), tint = c.gold)
                Text(DS.spaced(d.hotText), color = c.secondary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (d.favoriteCount > 0) {
            if (d.rating > 0 || d.hotText.isNotEmpty()) Box(Modifier.width(0.7.dp).height(12.dp).background(c.hairline))
            Text("${DS.count(d.favoriteCount)} 收藏", color = c.secondary, fontSize = 12.5.sp)
        }
    }
}

/** Gold Heart: filled gold on a gold-soft disc when favorited, gold outline glyph otherwise. */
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
                        .background(c.gold.copy(alpha = if (c.dark) 0.18f else 0.14f))
                        .border(1.dp, c.gold.copy(alpha = 0.65f), CircleShape)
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
            tint = c.gold,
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
            .background(Color.Transparent)
            .border(0.8.dp, c.accentLine, CircleShape)
            .pressClick(label = "$source，点击换源", onClick = onSwitch)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(c.gold))
        Text(source, color = c.gold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(12.dp), tint = c.gold)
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
        Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(21.dp), tint = c.gold)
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
        Icon(Icons.Filled.Share, null, Modifier.size(19.dp), tint = c.gold)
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

    Box(Modifier.fillMaxWidth()) {
        // Poster halo dissolving into the page ground, same fade as phone.
        Box(Modifier.matchParentSize().clipToBounds()) {
            BlurredCover(d.cover, Modifier.fillMaxSize().scale(1.12f), alpha = if (c.dark) 0.28f else 0.14f)
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to c.bg.copy(alpha = 0.16f),
                        0.55f to c.bg.copy(alpha = 0.82f),
                        1f to c.bg,
                    ),
                ),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalArrangement = Arrangement.spacedBy(26.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(176.dp)
                    .aspectRatio(3f / 4f)
                    .continuitySharedElement("poster-$sid")
                    .shadow(
                        if (c.dark) 16.dp else c.cardElevation, RoundedCornerShape(c.radiusThumb),
                        ambientColor = if (c.dark) Color.Black.copy(0.42f) else c.shadowThumb,
                        spotColor = if (c.dark) Color.Black.copy(0.42f) else c.shadowThumb,
                    ),
            ) {
                PosterArt(d.cover, Modifier.fillMaxSize(), corner = c.radiusThumb)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MagazineEyebrow(d, sid, canSwitchSource, onSwitchSource)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        d.title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 32.sp,
                        fontWeight = FontWeight.Normal, lineHeight = 39.sp, letterSpacing = (-0.01).em,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).continuitySharedElement("title-$sid").copyOnLongPress(d.title),
                    )
                    MagazineRating(d)
                }
                MagazineMetaRow(magazineMetaItems(d))
                if (d.tags.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        d.tags.distinct().filter { it.isNotBlank() }.take(6).forEach { tag ->
                            Box(
                                Modifier.height(26.dp).clip(CircleShape).border(0.8.dp, c.accentLine, CircleShape)
                                    .padding(horizontal = 11.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text(tag, color = c.gold, fontSize = 12.sp, maxLines = 1) }
                        }
                    }
                }
                if (d.cast.isEmpty() && d.actors.isNotEmpty()) {
                    val actors = d.actors.filter { it.isNotBlank() }
                    if (actors.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("主演", color = c.secondary, fontFamily = FontFamily.Serif, fontSize = 13.sp)
                            actors.take(6).forEach { actorName ->
                                Box(
                                    Modifier.height(28.dp).clip(CircleShape).border(0.8.dp, c.accentLine, CircleShape)
                                        .clickable { go(actorSearchRoute(actorName, sid)) }.padding(horizontal = 11.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Text(actorName, color = c.text, fontFamily = FontFamily.Serif, fontSize = 12.5.sp, maxLines = 1) }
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
                        PrimaryPlayButton(playTitle, resumeFraction, d.episodes.isNotEmpty(), Modifier.weight(1f), height = 54.dp,
                            onLongClick = { onPlayFromBeginning(sid, startEp) }) { onPlay(sid, startEp) }
                    }
                    Heart(sid, d, 54.dp)
                    if (canSwitchSource) SwitchSourceButton(54.dp, onClick = onSwitchSource)
                    ShareButton(d.title, 54.dp)
                }
            }
        }
    }
}

/** Gold-outline capsule for hero facts (kept for callers outside the magazine head). */
@Composable
internal fun HeroStatChip(text: String) {
    val c = IdjThemeColors
    Box(
        Modifier.height(26.dp).clip(CircleShape).border(0.8.dp, c.accentLine, CircleShape).padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = c.gold, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
