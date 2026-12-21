package com.iduanju.jiebudiao.ui.search

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGRankGenre
import com.iduanju.jiebudiao.core.hongguo.HGRankSub
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.core.util.SearchResultGrouper
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.HomeFmt
import com.iduanju.jiebudiao.ui.category.PosterCell
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


/** Split out of the original screen file; no behaviour change. */
@Composable
internal fun GroupedSearchPosterCard(
    series: HGSeries,
    badgeLabel: String,
    isMulti: Boolean,
    onClick: () -> Unit,
) {
    val c = IdjThemeColors
    Column(Modifier.pressClick(0.97f, onClick = onClick)) {
        // 去框直铺：海报无描边、无卡面，主题缩略图圆角直接落在页面底色上。
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.55f)
                .clip(RoundedCornerShape(c.radiusThumb))
                .background(c.thumb),
        ) {
            AsyncImage(series.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (badgeLabel.isNotEmpty()) {
                Row(
                    Modifier.align(Alignment.TopStart).padding(6.dp)
                        .clip(CircleShape)
                        .background(if (isMulti) c.accent else Color(0xFF0D0B09).copy(0.60f))
                        .padding(horizontal = 6.dp, vertical = 2.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (isMulti) {
                        Icon(Icons.Rounded.Layers, null, tint = c.onAccent, modifier = Modifier.size(10.dp))
                    }
                    Text(
                        badgeLabel,
                        color = if (isMulti) c.onAccent else Color(0xFFEFE8DC),
                        fontSize = 10.sp,
                        fontWeight = if (isMulti) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
            HomeFmt.progress(series)?.let {
                Text(
                    it,
                    color = Color(0xFFEFE8DC),
                    fontSize = 10.sp,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF0D0B09).copy(0.58f))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
        Text(
            series.title,
            color = c.text,
            fontFamily = FontFamily.Serif,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp),
        )
        // Meta left, real figure right in gold serif italic (heat, else
        // episode count); HGSeries has no rating, never invent one.
        val figure = when {
            series.playCount > 0 -> "${HomeFmt.count(series.playCount)} 热度"
            series.episodeCount > 0 -> "${series.episodeCount} 集"
            else -> null
        }
        val meta = series.tags.take(2).joinToString(" · ")
        if (meta.isNotEmpty() || figure != null) {
            Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    meta, color = c.tertiary, fontSize = 11.5.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (figure != null) {
                    Text(
                        figure, color = c.accent, fontFamily = FontFamily.Serif,
                        fontStyle = FontStyle.Italic, fontSize = 13.sp, maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

/**
 * Editorial column head (same voice as SectionHeader2): serif title, tracked
 * uppercase English note under it, hairline rule running to the trailing
 * actions. Callers pass the note; the title stays the heading for a11y.
 */
@Composable
internal fun SectionTitle(title: String, note: String? = null, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    val c = IdjThemeColors
    Row(
        modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column {
            Text(
                title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 19.sp,
                fontWeight = FontWeight.Normal, maxLines = 1,
                modifier = Modifier.semantics { heading() },
            )
            if (note != null) Text(
                note.uppercase(), color = c.accent, fontSize = 10.sp, fontWeight = FontWeight.Medium,
                letterSpacing = 0.16.em, maxLines = 1, modifier = Modifier.padding(top = 2.dp),
            )
        }
        Box(Modifier.weight(1f).height(0.7.dp).background(c.hairline))
        trailing()
    }
}

@Composable
internal fun SearchLandingContent(
    history: List<String>,
    editing: Boolean,
    onEditToggle: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    onRemoveHistory: (String) -> Unit,
    hot: List<HGSeries>,
    hotErr: String?,
    seed: Int,
    onRefreshSeed: () -> Unit,
    onRetryHot: () -> Unit,
    topPadding: Dp,
    bottomPadding: Dp,
    onPick: (String) -> Unit,
    onOpenDetail: (String) -> Unit,
) {
    val c = IdjThemeColors
    val metrics = LocalLayoutMetrics.current
    val grid = rememberLazyGridState()
    val discover = remember(hot, seed) {
        if (hot.size > 3) hot.drop(3).map { it.title }.shuffled(java.util.Random(seed + 1L)).take(8) else emptyList()
    }
    val topCount = when (metrics.tier) {
        SizeTier.Compact -> 3
        SizeTier.Medium -> 4
        SizeTier.Expanded -> 5
    }
    val rest = remember(hot, topCount) { hot.drop(topCount) }
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

    LazyVerticalGrid(
        columns = GridCells.Fixed(if (metrics.tier == SizeTier.Compact) 1 else metrics.wideCardCols),
        modifier = Modifier.fillMaxSize(),
        state = grid,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topPadding, bottom = bottomPadding),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (history.isNotEmpty()) {
            item("history", full, "chips") {
                Column {
                    SectionTitle("历史搜索", note = "History") {
                        if (editing) {
                            GlassTextButton("全部删除", onClick = onClearHistory)
                            GlassTextButton("完成", color = c.text) { onEditToggle(false) }
                        } else PlainIconButton(Icons.Outlined.Delete, "编辑历史", tint = c.secondary, iconSize = 20.dp) { onEditToggle(true) }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(history, key = { it }, contentType = { "chip" }) { term ->
                            SearchChip(term, badge = null, removable = editing, Modifier.animateItem()) {
                                if (editing) onRemoveHistory(term) else onPick(term)
                            }
                        }
                    }
                }
            }
        }

        if (discover.isNotEmpty()) {
            item("discover", full, "chips") {
                Column {
                    SectionTitle("搜索发现", note = "Discover") { PlainIconButton(Icons.Rounded.Sync, "换一批", tint = c.secondary, iconSize = 20.dp, onClick = onRefreshSeed) }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(discover, contentType = { _, _ -> "chip" }) { i, title ->
                            SearchChip(title, badge = when (i) { 0 -> "热"; 1 -> "荐"; else -> null }, removable = false) { onPick(title) }
                        }
                    }
                }
            }
        }

        if (hot.isNotEmpty() || hotErr != null) {
            item("hotHeader", full, "hot") {
                Column {
                    SectionTitle("搜索实时排行", note = "Trending Now")
                    when {
                        hot.isEmpty() && hotErr != null -> ErrorState("加载失败", note = hotErr, onRetry = onRetryHot)
                        else -> Column {
                            hot.take(topCount).forEachIndexed { i, s ->
                                TopRankCard(s, i + 1, onOpenDetail)
                            }
                        }
                    }
                }
            }
        }
        items(rest.size, key = { i -> "rank_${rest[i].seriesId}_$i" }, contentType = { "rank" }) { i ->
            CompactRankRow(rest[i], i + topCount + 1, onOpenDetail)
        }
    }
}

@Composable
internal fun SearchSuggestionsList(
    query: String,
    sourceLabel: String,
    history: List<String>,
    liveSuggestions: List<HGSeries>,
    hot: List<HGSeries>,
    topPadding: Dp,
    bottomPadding: Dp,
    onSubmit: (String) -> Unit,
    onFill: (String) -> Unit,
    onOpenDetail: (String) -> Unit,
) {
    val c = IdjThemeColors
    val histHits = remember(query, history) {
        history.filter { it.contains(query, ignoreCase = true) && !it.equals(query, ignoreCase = true) }.take(5)
    }
    val liveIds = remember(liveSuggestions) { liveSuggestions.mapTo(HashSet()) { it.seriesId } }
    val hotHits = remember(query, hot, liveIds) {
        hot.filter {
            it.seriesId !in liveIds && (
                it.title.contains(query, ignoreCase = true) ||
                    it.tags.any { t -> t.contains(query, ignoreCase = true) }
                )
        }.take(10)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topPadding + 6.dp, bottom = bottomPadding),
    ) {
        item(key = "directSearch") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .pressClick(0.98f) { onSubmit(query) }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconWell(Icons.Filled.Search, 36.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        "搜索「$query」",
                        color = c.accent,
                        fontFamily = FontFamily.Serif,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("当前片源：$sourceLabel", color = c.secondary, fontSize = 12.sp)
                }
            }
            Hairline(Modifier.padding(horizontal = 16.dp))
        }

        items(histHits, key = { "h_$it" }, contentType = { "history" }) { h ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .pressClick(0.98f) { onSubmit(h) }
                    .heightIn(min = 48.dp)
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Filled.History, null, tint = c.secondary, modifier = Modifier.size(18.dp))
                Text(h, color = c.text, fontFamily = FontFamily.Serif, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                PlainIconButton(Icons.Filled.NorthWest, "填入搜索词", tint = c.secondary, iconSize = 16.dp) { onFill(h) }
            }
        }

        if (liveSuggestions.isNotEmpty()) {
            item(key = "liveSuggestTitle") {
                Text(
                    "联想推荐 · SUGGESTIONS",
                    color = c.accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.16.em,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                )
            }
            items(liveSuggestions, key = { "ls_${it.seriesId}" }, contentType = { "live" }) { s ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressClick(0.98f) {
                            if (s.seriesId.isNotEmpty() && !s.seriesId.endsWith(":")) {
                                com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
                                onOpenDetail(s.seriesId)
                            } else {
                                onSubmit(s.title)
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (s.cover.isNotEmpty()) {
                        Box(Modifier.size(42.dp, 56.dp).clip(RoundedCornerShape(c.radiusThumb)).background(c.thumb)) {
                            AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    } else {
                        Icon(Icons.Filled.Search, null, tint = c.secondary, modifier = Modifier.size(18.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(s.title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 15.sp, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val meta = HomeFmt.meta(s)
                        if (meta.isNotEmpty()) Text(meta, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    PlainIconButton(Icons.Filled.NorthWest, "填入搜索词", tint = c.secondary, iconSize = 16.dp) { onFill(s.title) }
                }
            }
        }

        if (hotHits.isNotEmpty()) {
            item(key = "hotSuggestTitle") {
                Text(
                    "热榜匹配 · TRENDING",
                    color = c.accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.16.em,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                )
            }
            items(hotHits, key = { "s_${it.seriesId}" }, contentType = { "hot" }) { s ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressClick(0.98f) {
                            com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
                            onOpenDetail(s.seriesId)
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(42.dp, 56.dp).clip(RoundedCornerShape(c.radiusThumb)).background(c.thumb)) {
                        AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(s.title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 15.sp, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(HomeFmt.meta(s), color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/**
 * History / discover capsule: gold outline on a transparent (dark) or
 * porcelain-white (light) fill — no glass card. Optional ·热 / ·荐 in gold,
 * ✕ while editing.
 */
@Composable
internal fun SearchChip(text: String, badge: String?, removable: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = IdjThemeColors
    Row(
        modifier
            .pressClick(0.97f, label = if (removable) "删除 $text" else null, onClick = onClick)
            .clip(CircleShape)
            .background(if (c.dark) Color.Transparent else c.chip)
            .border(0.8.dp, c.accentLine, CircleShape)
            .heightIn(min = 36.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = c.text, fontFamily = FontFamily.Serif, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
        if (badge != null) Text("·$badge", color = c.accent, fontSize = 14.sp, modifier = Modifier.padding(start = 2.dp))
        if (removable) {
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Filled.Cancel, null, tint = c.secondary, modifier = Modifier.size(14.dp))
        }
    }
}

/**
 * Scope / mode choice chip: gold outline unselected, solid champagne-gold
 * fill with on-accent ink selected (deep gold on cream in light theme, via
 * the accent token). Used for @-mention scope picks and the group toggle.
 */
@Composable
internal fun SearchScopeChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = IdjThemeColors
    Row(
        modifier
            .pressClick(0.97f, label = text, onClick = onClick)
            .clip(CircleShape)
            .background(if (selected) c.accent else if (c.dark) Color.Transparent else c.chip)
            .border(0.8.dp, if (selected) c.accent else c.accentLine, CircleShape)
            .heightIn(min = 32.dp)
            .padding(horizontal = 13.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            color = if (selected) c.onAccent else c.text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/**
 * Rank colours on the champagne scale (theme tokens, so light theme gets the
 * deep-gold / warm-silver / bronze set that stays readable on cream):
 * 1 gold, 2 warm silver, 3 bronze, the rest muted warm gray.
 */
@Composable
internal fun rankColor(r: Int): Color = IdjThemeColors.rankColor(r)

/** Gold-scale gradient for the rule under a top-rank row, fading into the page. */
@Composable
internal fun rankGradient(r: Int): List<Color> {
    val c = IdjThemeColors
    return when (r) {
        1 -> listOf(c.gold, c.bronze)
        2 -> listOf(c.silver, c.bronze)
        3 -> listOf(c.bronze, c.tertiary)
        else -> listOf(c.tertiary, Color.Transparent)
    }
}

/**
 * Top-rank directory row: gold italic serif numeral · borderless poster ·
 * serif title + real meta, closed by a gold-scale gradient rule. No card,
 * no scrim, no invented heat — playCount only when the source reports it.
 */
@Composable
internal fun TopRankCard(s: HGSeries, rank: Int, onOpen: (String) -> Unit) {
    val c = IdjThemeColors
    Column(
        Modifier
            .fillMaxWidth()
            .pressClick(0.98f, label = s.title) {
                com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
                onOpen(s.seriesId)
            },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.width(34.dp), contentAlignment = Alignment.Center) {
                Text(
                    "$rank", color = rankColor(rank), fontFamily = FontFamily.Serif,
                    fontSize = 30.sp, fontWeight = FontWeight.Normal, fontStyle = FontStyle.Italic, maxLines = 1,
                )
            }
            Box(Modifier.size(58.dp, 78.dp).clip(RoundedCornerShape(c.radiusThumb)).background(c.thumb)) {
                AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    s.title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 17.sp,
                    fontWeight = FontWeight.Normal, lineHeight = 23.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val meta = HomeFmt.metaLine(s)
                if (meta.isNotEmpty()) Text(meta, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.playCount > 0) Text(
                    HomeFmt.count(s.playCount), color = c.accent, fontFamily = FontFamily.Serif,
                    fontStyle = FontStyle.Italic, fontSize = 13.sp, maxLines = 1,
                )
            }
        }
        val rule = rankGradient(rank)
        Box(
            Modifier.fillMaxWidth().height(0.7.dp)
                .background(Brush.horizontalGradient(listOf(rule[0].copy(alpha = 0.55f), rule[1].copy(alpha = 0.18f), c.hairline))),
        )
    }
}

/** Ranked directory row below the top entries: numeral · poster · serif title, hairline below. */
@Composable
internal fun CompactRankRow(s: HGSeries, rank: Int, onOpen: (String) -> Unit) {
    val c = IdjThemeColors
    Column(
        Modifier
            .fillMaxWidth()
            .pressClick(0.98f, label = s.title) {
                com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
                onOpen(s.seriesId)
            },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) {
                Text(
                    "$rank", color = rankColor(rank), fontFamily = FontFamily.Serif,
                    fontSize = 20.sp, fontWeight = FontWeight.Normal, fontStyle = FontStyle.Italic, maxLines = 1,
                )
            }
            Box(Modifier.size(46.dp, 62.dp).clip(RoundedCornerShape(c.radiusThumb)).background(c.thumb)) {
                AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    s.title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 15.sp,
                    fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (s.playCount > 0) Text(
                        HomeFmt.count(s.playCount), color = c.accent, fontFamily = FontFamily.Serif,
                        fontStyle = FontStyle.Italic, fontSize = 12.sp, maxLines = 1,
                    )
                    Text(if (s.episodeCount > 0) "${s.episodeCount}集" else "短剧", color = c.secondary, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
        Hairline()
    }
}

@Composable
internal fun SearchSourcePickerDialog(
    sources: List<Pair<String, String>>,
    selectedSource: String,
    isStarred: (String) -> Boolean,
    onToggleStarred: (String) -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = IdjThemeColors
    var pickerFilter by remember { mutableStateOf("") }
    val filteredPicker = remember(sources, pickerFilter) {
        sources.filter { (id, name) -> AndroidPinyinMatcher.matches(name, id, pickerFilter) }
    }
    GlassDialog(onDismiss, title = "指定片源搜索") {
        Text("指定片源搜索", color = c.text, fontFamily = FontFamily.Serif, fontSize = 19.sp, fontWeight = FontWeight.Normal)
        Spacer(Modifier.height(4.dp))
        Text("支持中文或拼音首字母秒筛（如 dd / lz）· 点 ★ 钉在搜索栏前排", color = c.secondary, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        GlassTextField(pickerFilter, { pickerFilter = it }, placeholder = "输入片源名或拼音首字母…")
        Spacer(Modifier.height(10.dp))
        LazyColumn(Modifier.heightIn(max = 280.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (pickerFilter.isBlank()) {
                item(key = "pick_all") {
                    val selAll = selectedSource == "__all__"
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(c.radiusControl))
                            .background(if (selAll) c.accent else Color.Transparent)
                            .border(0.8.dp, if (selAll) c.accent else c.accentLine, RoundedCornerShape(c.radiusControl))
                            .pressClick(0.98f, label = "全站智能并发搜（前 8 源）") { onSelect("__all__") }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "全站智能并发搜（前 8 源）",
                            color = if (selAll) c.onAccent else c.text,
                            fontFamily = FontFamily.Serif, fontSize = 15.sp,
                            fontWeight = if (selAll) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f),
                        )
                        if (selAll) Icon(Icons.Rounded.Check, null, tint = c.onAccent, modifier = Modifier.size(15.dp))
                    }
                }
            }
            items(filteredPicker, key = { it.first }) { (id, name) ->
                val starred = isStarred(id)
                val sel = selectedSource == id
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(c.radiusControl))
                        .background(if (sel) c.accent else Color.Transparent)
                        .border(0.8.dp, if (sel) c.accent else c.accentLine, RoundedCornerShape(c.radiusControl))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f).pressClick(label = name) {
                        onSelect(id)
                    }) {
                        Text(name, color = if (sel) c.onAccent else c.text, fontFamily = FontFamily.Serif, fontSize = 15.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                    }
                    if (sel) Icon(Icons.Rounded.Check, null, tint = c.onAccent, modifier = Modifier.size(15.dp))
                    Box(Modifier.pressClick(label = "置顶常用") { onToggleStarred(id) }.padding(horizontal = 6.dp)) {
                        Text("★", color = if (sel) c.onAccent else if (starred) c.accent else c.tertiary, fontSize = 16.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        GlassButton("关闭", Modifier.fillMaxWidth(), ButtonTone.Glass) { onDismiss() }
    }
}

@Composable
internal fun SearchGroupDialog(
    group: SearchResultGrouper.Group,
    itemSources: Map<String, String>,
    sourceLabelById: Map<String, String>,
    onOpenItem: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = IdjThemeColors
    GlassDialog(onDismiss, title = "${group.primary.title}（${group.sourceCount} 源）") {
        Text(group.primary.title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 19.sp, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text("已聚合 ${group.sourceCount} 个片源，点击任意来源直达详情页", color = c.secondary, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        LazyColumn(Modifier.heightIn(max = 320.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(group.items, key = { it.seriesId }) { item ->
                val sid = itemSources[item.seriesId] ?: SearchResultGrouper.inferSourceId(item.seriesId)
                val srcName = sourceLabelById[sid] ?: sid.substringAfter(':').ifEmpty { "片源" }
                val meta = listOfNotNull(
                    item.subtitle?.takeIf { it.isNotBlank() },
                    if (item.episodeCount > 0) "全 ${item.episodeCount} 集" else null,
                    HomeFmt.meta(item).takeIf { it.isNotBlank() },
                ).distinct().joinToString(" · ")
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(c.radiusControl))
                        .background(Color.Transparent)
                        .border(0.7.dp, c.hairline, RoundedCornerShape(c.radiusControl))
                        .pressClick(0.98f, label = srcName) {
                            onDismiss()
                            com.iduanju.jiebudiao.data.Catalog.rememberPreview(item.seriesId, item.title, item.cover)
                            onOpenItem(item.seriesId)
                        }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(44.dp, 60.dp).clip(RoundedCornerShape(c.radiusThumb)).background(c.thumb)) {
                        AsyncImage(item.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                srcName,
                                color = c.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier.clip(CircleShape).border(0.7.dp, c.accentLine, CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                            if (meta.isNotEmpty()) {
                                Text(meta, color = c.secondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Text(item.title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 15.sp, fontWeight = FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        GlassButton("关闭", Modifier.fillMaxWidth(), ButtonTone.Glass) { onDismiss() }
    }
}

@Composable
internal fun SearchResultsContent(
    vm: SearchState,
    items: List<com.iduanju.jiebudiao.core.hongguo.HGSeries>,
    source: String,
    groupSameTitle: Boolean,
    pinnedSet: Set<String>,
    submitted: String,
    cols: Int,
    topBarH: androidx.compose.ui.unit.Dp,
    bottomPad: androidx.compose.ui.unit.Dp,
    full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> androidx.compose.foundation.lazy.grid.GridItemSpan,
    sourceLabelById: Map<String, String>,
    hasMore: Boolean,
    loading: Boolean,
    err: String?,
    verify: com.iduanju.jiebudiao.core.util.VerificationRequiredException?,
    onLoadMore: (Boolean) -> Unit,
    onToggleGroupSameTitle: () -> Unit,
    onPickGroup: (com.iduanju.jiebudiao.core.util.SearchResultGrouper.Group) -> Unit,
    onOpenDetail: (String) -> Unit,
    sourceCount: Int,
) {
    val c = IdjThemeColors
    val grid = vm.grid
    val isMultiSource = source == "__all__" || source.startsWith("folder:")
    val groups = remember(items.toList(), isMultiSource, groupSameTitle, pinnedSet) {
        if (isMultiSource && groupSameTitle) {
            SearchResultGrouper.group(
                items = items.toList(),
                sourceOf = { vm.itemSources[it.seriesId] ?: SearchResultGrouper.inferSourceId(it.seriesId) },
                pinnedSourceIds = pinnedSet,
                query = submitted,
            )
        } else emptyList()
    }
    val renderedCount = if (isMultiSource && groupSameTitle) groups.size else items.size
    LaunchedEffect(grid, renderedCount) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (hasMore && !loading && renderedCount > 0 && last >= renderedCount - 4) onLoadMore(false)
        }
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(cols),
        modifier = Modifier.fillMaxSize(),
        state = grid,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topBarH + 8.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (isMultiSource && items.isNotEmpty()) {
            item("group_header", full, "group_header") {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        if (groupSameTitle) "已聚合 ${groups.size} 部（共 ${items.size} 条）" else "平铺显示 · 共 ${items.size} 条",
                        color = c.secondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    SearchScopeChip(
                        if (groupSameTitle) "同名聚合" else "平铺显示",
                        selected = groupSameTitle,
                    ) { onToggleGroupSameTitle() }
                }
            }
        }
        if (isMultiSource && groupSameTitle) {
            items(groups, key = { "grp|" + it.key }, contentType = { "poster" }) { g ->
                val primarySrcId = vm.itemSources[g.primary.seriesId] ?: SearchResultGrouper.inferSourceId(g.primary.seriesId)
                val badgeLabel = if (g.sourceCount > 1) "${g.sourceCount} 源" else (sourceLabelById[primarySrcId] ?: "")
                Box(Modifier.animateItem()) {
                    GroupedSearchPosterCard(
                        series = g.primary,
                        badgeLabel = badgeLabel,
                        isMulti = g.sourceCount > 1,
                        onClick = { onPickGroup(g) },
                    )
                }
            }
        } else {
            items(items, key = { it.seriesId + "|" + it.title }, contentType = { "poster" }) { s ->
                Box(Modifier.animateItem()) { PosterCell(s, null, null, onOpenDetail) }
            }
        }
        val v = verify
        if (items.isEmpty()) when {
            loading -> items(cols * 3, key = { "skeleton$it" }, contentType = { "skeleton" }) { PosterSkeleton() }
            v != null -> item("state", full, "state") { com.iduanju.jiebudiao.huangguo.VerifyRequiredState(v) { onLoadMore(true) } }
            err != null -> item("state", full, "state") { ErrorState("加载失败", note = err) { onLoadMore(true) } }
            else -> item("state", full, "state") {
                EmptyState("无搜索结果", icon = Icons.Filled.Search,
                    note = "没有找到与“$submitted”相关的内容" + if (sourceCount > 1) "，可点击上方片源标签切换其他站源检索" else "")
            }
        } else item("footer", full, "footer") {
            Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                when {
                    loading -> GlassSpinner(size = 24.dp)
                    v != null -> com.iduanju.jiebudiao.huangguo.VerifyRequiredState(v) { onLoadMore(false) }
                    err != null -> GlassTextButton("$err · 点击重试", fontSize = 13.sp) { onLoadMore(false) }
                    !hasMore -> Text("没有更多了", color = c.tertiary, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
internal fun SearchAtMentionRow(
    candidates: List<Pair<String, String>>,
    onPick: (String) -> Unit,
) {
    val c = IdjThemeColors
    val atMentionCandidates = candidates
if (atMentionCandidates.isNotEmpty()) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        item(key = "at_hint") {
            Text("@锁定片源:", color = c.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
        items(atMentionCandidates, key = { it.first }) { (id, name) ->
            SearchScopeChip(name, selected = false) { onPick(id) }
        }
    }
}
}

/** 搜索范围下拉的一行：token 与搜索后端的 folder:type:* / folder:<id> / __all__ 一致；__picker__ 打开详细片源选择。 */
@Immutable
internal data class SearchScopeEntry(
    val token: String,
    val icon: ImageVector,
    val label: String,
    val count: Int,
    val selected: Boolean = false,
    val opensPicker: Boolean = false,
)

internal data class SearchScopeSection(val title: String, val rows: List<SearchScopeEntry>)

/** 搜索框内左侧的范围按钮：金描边 chip，展开（选中态）时香槟金底 + onAccent 字，caret 旋转。 */
@Composable
private fun SearchScopeButton(label: String, open: Boolean, caretRotation: Float, onClick: () -> Unit) {
    val c = IdjThemeColors
    val ink = if (open) c.onAccent else c.text
    Row(
        Modifier
            .pressClick(0.94f, label = "切换搜索范围", onClick = onClick)
            .clip(CircleShape)
            .background(if (open) c.accent else Color.Transparent)
            .border(0.8.dp, if (open) c.accent else c.accentLine, CircleShape)
            .heightIn(min = 32.dp)
            .padding(start = 9.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Icons.Rounded.Layers, null, tint = if (open) c.onAccent else c.accent, modifier = Modifier.size(14.dp))
        Text(
            label,
            color = ink,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 104.dp),
        )
        Icon(
            Icons.Rounded.KeyboardArrowDown,
            null,
            tint = if (open) c.onAccent else c.secondary,
            modifier = Modifier.size(15.dp).graphicsLayer { rotationZ = caretRotation },
        )
    }
}

/** 紧凑范围下拉浮层：左半宽，三段（内置分类 / 文件夹 / 指定片源），行 = 图标 + 衬线名称 + 数量，选中行香槟金底。 */
@Composable
private fun SearchScopeMenuPanel(sections: List<SearchScopeSection>, onPick: (SearchScopeEntry) -> Unit) {
    val c = IdjThemeColors
    val metrics = LocalLayoutMetrics.current
    val menuWidth = (metrics.widthDp.dp / 2f).coerceAtMost(320.dp)
    Column(
        Modifier
            .width(menuWidth)
            // The popup must cover the page behind it; the translucent glass fill
            // otherwise lets poster text show through the scope rows.
            .background(c.sheet, RoundedCornerShape(c.radiusSheet))
            .border(0.8.dp, c.accentLine, RoundedCornerShape(c.radiusSheet))
            .overlaySurface(RoundedCornerShape(c.radiusSheet))
            .heightIn(max = 340.dp)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 6.dp),
    ) {
        var shown = 0
        sections.forEach { section ->
            if (section.rows.isEmpty()) return@forEach
            if (shown > 0) Hairline(Modifier.padding(horizontal = 10.dp, vertical = 3.dp))
            shown++
            Text(
                section.title,
                color = c.accent,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.16.em,
                modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 3.dp),
            )
            section.rows.forEach { entry -> SearchScopeRow(entry) { onPick(entry) } }
        }
    }
}

@Composable
private fun SearchScopeRow(entry: SearchScopeEntry, onClick: () -> Unit) {
    val c = IdjThemeColors
    val ink = if (entry.selected) c.onAccent else c.text
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .pressClick(0.97f, label = entry.label, onClick = onClick)
            .clip(RoundedCornerShape(c.radiusControl))
            .background(if (entry.selected) c.accent else Color.Transparent)
            .border(0.7.dp, if (entry.selected) c.accent else Color.Transparent, RoundedCornerShape(c.radiusControl))
            .heightIn(min = 42.dp)
            .padding(start = 10.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Icon(entry.icon, null, tint = if (entry.selected) c.onAccent else c.accent, modifier = Modifier.size(17.dp))
        Text(
            entry.label,
            color = ink,
            fontFamily = FontFamily.Serif,
            fontSize = 14.5.sp,
            fontWeight = if (entry.selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text("${entry.count} 源", color = if (entry.selected) c.onAccent.copy(alpha = 0.75f) else c.tertiary, fontSize = 11.5.sp)
        if (entry.selected) Icon(Icons.Rounded.Check, null, tint = c.onAccent, modifier = Modifier.size(15.dp))
    }
}

@Composable
internal fun SearchTopBarRow(
    cancelRevealed: androidx.compose.animation.core.MutableTransitionState<Boolean>,
    reduceMotion: Boolean,
    backdrop: com.iduanju.jiebudiao.ui.components.GlassBackdropState,
    focusRequester: FocusRequester,
    query: String,
    sourceCount: Int,
    currentSourceLabel: String,
    scopeOpen: Boolean,
    scopeSections: List<SearchScopeSection>,
    onScopeToggle: () -> Unit,
    onScopePick: (SearchScopeEntry) -> Unit,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSubmit: () -> Unit,
) {
    val c = IdjThemeColors
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val menuShown = remember { MutableTransitionState(false) }
    LaunchedEffect(scopeOpen) { menuShown.targetState = scopeOpen }
    val caretRotation by animateFloatAsState(
        targetValue = if (scopeOpen) 180f else 0f,
        animationSpec = tween(Motion.QUICK, easing = Motion.ContinuityEase),
        label = "scopeCaret",
    )
    var scopeAnchorH by remember { mutableStateOf(0) }
    val scopeGapPx = with(density) { 6.dp.roundToPx() }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .padding(top = 6.dp, bottom = if (sourceCount > 1) 6.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 满宽搜索胶囊（DSSearchBar 同构）：细线框 + 衬线输入，无玻璃卡面；
        // 无右侧按钮占位，提交走 IME 搜索键，清空走 ✕ / 系统返回。
        // backdrop 保留在签名里供共享元素变形调用点使用，细线框本身不采样背景。
        Row(
            Modifier
                .weight(1f)
                .continuitySharedBounds(
                    key = "search-bar-capsule",
                    durationMs = Motion.MENU_DRAWER,
                )
                .clip(CircleShape)
                .background(if (c.dark) c.bg.copy(alpha = 0.72f) else c.chip)
                .border(0.8.dp, if (scopeOpen) c.accentLine else c.hairline, CircleShape)
                .heightIn(min = 46.dp)
                .padding(start = 6.dp, end = if (query.isEmpty()) 14.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 搜索框内左侧的范围按钮：点击打开紧凑三段下拉（Popup 独立窗口，不挤压下方内容）
            if (scopeSections.isNotEmpty()) {
                Box(Modifier.onSizeChanged { scopeAnchorH = it.height }) {
                    SearchScopeButton(currentSourceLabel, scopeOpen, caretRotation, onScopeToggle)
                    if (menuShown.currentState || menuShown.targetState) {
                        Popup(
                            alignment = Alignment.TopStart,
                            offset = IntOffset(0, scopeAnchorH + scopeGapPx),
                            properties = PopupProperties(clippingEnabled = false),
                        ) {
                            val origin = remember { TransformOrigin(0f, 0f) }
                            androidx.compose.animation.AnimatedVisibility(
                                visibleState = menuShown,
                                enter = Motion.cornerEnter(origin, reduceMotion),
                                exit = Motion.cornerExit(origin, reduceMotion),
                            ) {
                                SearchScopeMenuPanel(scopeSections, onScopePick)
                            }
                        }
                    }
                }
            } else {
                Icon(Icons.Filled.Search, null, tint = c.accent, modifier = Modifier.padding(start = 8.dp).size(18.dp))
            }
            Spacer(Modifier.width(6.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        if (sourceCount > 1) "搜索 $currentSourceLabel（共 $sourceCount 个片源）" else "搜索短剧 / 演员",
                        color = c.secondary,
                        fontFamily = FontFamily.Serif,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = c.text, fontFamily = FontFamily.Serif, fontSize = 16.sp),
                    cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).semantics { contentDescription = "搜索" },
                )
            }
            if (query.isNotEmpty()) PlainIconButton(Icons.Filled.Cancel, "清除", tint = c.secondary, iconSize = 18.dp) { onClearQuery() }
        }
    }
}
