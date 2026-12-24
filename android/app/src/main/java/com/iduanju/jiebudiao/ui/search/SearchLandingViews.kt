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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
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
import com.iduanju.jiebudiao.ui.home.HomePosterCard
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
    // Click-activated shared-element gate (same as home/category covers): this
    // card registers poster/title only once clicked, so the same seriesId in
    // several results never collides, and popping back from detail shrinks
    // into this card. Grouped cards open the source dialog first; the gate
    // stays here so a primary-source pick still returns to the grid card.
    val gate = rememberSharedCardGate(series.seriesId)
    Column(Modifier.pressClick(0.97f) { gate.activate(); onClick() }) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(3f / 4f)
                .gatedPosterSharedElement(gate, series.seriesId)
                .clip(RoundedCornerShape(10.dp))
                .background(c.glass)
                .border(0.6.dp, c.text.copy(0.12f), RoundedCornerShape(10.dp)),
        ) {
            AsyncImage(series.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (badgeLabel.isNotEmpty()) {
                Row(
                    Modifier.align(Alignment.TopStart).padding(6.dp)
                        .clip(CircleShape)
                        .background(if (isMulti) c.accent else Color.Black.copy(0.60f))
                        .padding(horizontal = 6.dp, vertical = 2.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (isMulti) {
                        Icon(Icons.Rounded.Layers, null, tint = c.onAccent, modifier = Modifier.size(10.dp))
                    }
                    Text(
                        badgeLabel,
                        color = if (isMulti) c.onAccent else Color.White,
                        fontSize = 10.sp,
                        fontWeight = if (isMulti) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
            HomeFmt.progress(series)?.let {
                Text(
                    it,
                    color = Color.White,
                    fontSize = 10.sp,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(0.58f))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
        Text(
            series.title,
            color = c.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp).gatedTitleSharedElement(gate, series.seriesId),
        )
        val meta = HomeFmt.meta(series)
        if (meta.isNotEmpty()) {
            Text(meta, color = c.secondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
internal fun SectionTitle(title: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = IdjThemeColors.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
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
    val gap = if (metrics.tier == SizeTier.Compact) 8.dp else 12.dp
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
                    SectionTitle("历史搜索") {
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
                    SectionTitle("搜索发现") { PlainIconButton(Icons.Rounded.Sync, "换一批", tint = c.secondary, iconSize = 20.dp, onClick = onRefreshSeed) }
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
                    SectionTitle("搜索实时排行")
                    when {
                        hot.isEmpty() && hotErr != null -> ErrorState("加载失败", note = hotErr, onRetry = onRetryHot)
                        else -> Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                            hot.take(topCount).forEachIndexed { i, s ->
                                Box(Modifier.weight(1f)) {
                                    TopRankCard(s, i + 1, onOpenDetail)
                                }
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
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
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
                Text(h, color = c.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                PlainIconButton(Icons.Filled.NorthWest, "填入搜索词", tint = c.secondary, iconSize = 16.dp) { onFill(h) }
            }
        }

        if (liveSuggestions.isNotEmpty()) {
            item(key = "liveSuggestTitle") {
                Text(
                    "联想推荐",
                    color = c.secondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                )
            }
            items(liveSuggestions, key = { "ls_${it.seriesId}" }, contentType = { "live" }) { s ->
                val gate = rememberSharedCardGate(s.seriesId)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressClick(0.98f) {
                            if (s.seriesId.isNotEmpty() && !s.seriesId.endsWith(":")) {
                                gate.activate()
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
                        Box(Modifier.size(42.dp, 56.dp).gatedPosterSharedElement(gate, s.seriesId).clip(RoundedCornerShape(6.dp)).background(c.glass)) {
                            AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    } else {
                        Icon(Icons.Filled.Search, null, tint = c.secondary, modifier = Modifier.size(18.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(s.title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.gatedTitleSharedElement(gate, s.seriesId))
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
                    "热榜匹配",
                    color = c.secondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                )
            }
            items(hotHits, key = { "s_${it.seriesId}" }, contentType = { "hot" }) { s ->
                val gate = rememberSharedCardGate(s.seriesId)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressClick(0.98f) {
                            gate.activate()
                            com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
                            onOpenDetail(s.seriesId)
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(42.dp, 56.dp).gatedPosterSharedElement(gate, s.seriesId).clip(RoundedCornerShape(6.dp)).background(c.glass)) {
                        AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(s.title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.gatedTitleSharedElement(gate, s.seriesId))
                        Text(HomeFmt.meta(s), color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** iOS ChipFlow cell: quiet capsule, optional ·热 / ·荐 accent, ✕ while editing. */
@Composable
internal fun SearchChip(text: String, badge: String?, removable: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = IdjThemeColors
    Row(
        modifier
            .pressClick(0.97f, label = if (removable) "删除 $text" else null, onClick = onClick)
            .clip(CircleShape)
            .background(c.glass)
            .heightIn(min = 36.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = c.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
        if (badge != null) Text("·$badge", color = c.accentWarm, fontSize = 15.sp, modifier = Modifier.padding(start = 2.dp))
        if (removable) {
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Filled.Cancel, null, tint = c.secondary, modifier = Modifier.size(14.dp))
        }
    }
}

internal fun rankGradient(r: Int): List<Color> = when (r) {
    1 -> listOf(Color(0.95f, 0.25f, 0.3f), Color(0.75f, 0.1f, 0.2f))
    2 -> listOf(Color(0.25f, 0.35f, 0.95f), Color(0.15f, 0.2f, 0.7f))
    else -> listOf(Color(0.98f, 0.45f, 0.25f), Color(0.85f, 0.25f, 0.15f))
}

internal fun rankColor(r: Int): Color = when (r) {
    1 -> Color(1f, 0.27f, 0.2f)
    2 -> Color(1f, 0.55f, 0.15f)
    3 -> Color(1f, 0.78f, 0.2f)
    else -> Color(0.8f, 0.15f, 0.25f)
}

@Composable
internal fun TopRankCard(s: HGSeries, rank: Int, onOpen: (String) -> Unit) {
    val gate = rememberSharedCardGate(s.seriesId, slot = "searchTop-$rank")
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(0.6f)
            .pressClick(0.97f) {
                gate.activate()
                com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
                onOpen(s.seriesId)
            }
            .gatedPosterSharedElement(gate, s.seriesId)
            .clip(RoundedCornerShape(12.dp))
            .background(IdjThemeColors.glass),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        val scrim = remember(rank) { rankGradient(rank).let { g -> Brush.verticalGradient(0.35f to Color.Transparent, 0.62f to g[0], 1f to g[1]) } }
        Box(Modifier.fillMaxSize().background(scrim))
        Column(
            Modifier.padding(horizontal = 6.dp).padding(bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text("TOP$rank", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
            Text(s.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.gatedTitleSharedElement(gate, s.seriesId))
            Text(HomeFmt.metaLine(s), color = Color.White.copy(alpha = 0.82f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun CompactRankRow(s: HGSeries, rank: Int, onOpen: (String) -> Unit) {
    val c = IdjThemeColors
    val gate = rememberSharedCardGate(s.seriesId)
    Row(
        Modifier
            .fillMaxWidth()
            .pressClick(0.98f) {
                gate.activate()
                com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
                onOpen(s.seriesId)
            }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(46.dp, 62.dp).gatedPosterSharedElement(gate, s.seriesId).clip(RoundedCornerShape(6.dp)).background(c.glass)) {
            AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Text(
                "$rank",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(3.dp))
                    .background(rankColor(rank))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(s.title, color = c.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.gatedTitleSharedElement(gate, s.seriesId))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (s.playCount > 0) Text(HomeFmt.count(s.playCount), color = Color(0.95f, 0.3f, 0.3f), fontSize = 12.sp, maxLines = 1)
                Text(if (s.episodeCount > 0) "${s.episodeCount}集" else "短剧", color = c.secondary, fontSize = 12.sp, maxLines = 1)
            }
        }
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
        Text("指定片源搜索", color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text("支持中文或拼音首字母秒筛（如 dd / lz）· 点 ★ 钉在搜索栏前排", color = c.secondary, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        GlassTextField(pickerFilter, { pickerFilter = it }, placeholder = "输入片源名或拼音首字母…")
        Spacer(Modifier.height(10.dp))
        LazyColumn(Modifier.heightIn(max = 280.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (pickerFilter.isBlank()) {
                item(key = "pick_all") {
                    SelectRow("全站智能并发搜（前 8 源）", selected = selectedSource == "__all__") {
                        onSelect("__all__")
                    }
                }
            }
            items(filteredPicker, key = { it.first }) { (id, name) ->
                val starred = isStarred(id)
                val sel = selectedSource == id
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (sel) c.accentSoft else c.card)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f).pressClick(label = name) {
                        onSelect(id)
                    }) {
                        Text(name, color = if (sel) c.accent else c.text, fontSize = 14.5.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium)
                    }
                    if (sel) Icon(Icons.Rounded.Check, null, tint = c.ok, modifier = Modifier.size(15.dp))
                    Box(Modifier.pressClick(label = "置顶常用") { onToggleStarred(id) }.padding(horizontal = 6.dp)) {
                        Text("★", color = if (starred) c.accent else c.tertiary, fontSize = 16.sp)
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
        Text(group.primary.title, color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text("已聚合 ${group.sourceCount} 个片源，点击任意来源直达详情页", color = c.secondary, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        LazyColumn(Modifier.heightIn(max = 320.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(group.items, key = { it.seriesId }) { item ->
                // The primary pick keeps the grid card's gate (return shrinks
                // into the card); other sources register here, since their
                // poster key differs from the card's.
                val isPrimary = item.seriesId == group.primary.seriesId
                val gate = rememberSharedCardGate(item.seriesId, slot = "searchGroup")
                val sid = itemSources[item.seriesId] ?: SearchResultGrouper.inferSourceId(item.seriesId)
                val srcName = sourceLabelById[sid] ?: sid.substringAfter(':').ifEmpty { "片源" }
                val meta = listOfNotNull(
                    item.subtitle?.takeIf { it.isNotBlank() },
                    if (item.episodeCount > 0) "全 ${item.episodeCount} 集" else null,
                    HomeFmt.meta(item).takeIf { it.isNotBlank() },
                ).distinct().joinToString(" · ")
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(c.card)
                        .pressClick(0.98f, label = srcName) {
                            if (!isPrimary) gate.activate()
                            onDismiss()
                            com.iduanju.jiebudiao.data.Catalog.rememberPreview(item.seriesId, item.title, item.cover)
                            onOpenItem(item.seriesId)
                        }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.size(44.dp, 60.dp).then(if (isPrimary) Modifier else Modifier.gatedPosterSharedElement(gate, item.seriesId)).clip(RoundedCornerShape(8.dp)).background(c.glass)) {
                        AsyncImage(item.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                srcName,
                                color = c.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                modifier = Modifier.clip(CircleShape).background(c.accentSoft).padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                            if (meta.isNotEmpty()) {
                                Text(meta, color = c.secondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Text(item.title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = if (isPrimary) Modifier else Modifier.gatedTitleSharedElement(gate, item.seriesId))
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
                    OptionChip(
                        if (groupSameTitle) "同名聚合" else "平铺显示",
                        selected = groupSameTitle,
                        minHeight = 30.dp,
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
                Box(Modifier.animateItem()) { HomePosterCard(s, onOpenDetail) }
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
            OptionChip(name, false, minHeight = 30.dp) { onPick(id) }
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

/** 搜索框内左侧的范围按钮：当前范围标签 + 旋转 caret。 */
@Composable
private fun SearchScopeButton(label: String, open: Boolean, caretRotation: Float, onClick: () -> Unit) {
    val c = IdjThemeColors
    Row(
        Modifier
            .pressClick(0.94f, label = "切换搜索范围", onClick = onClick)
            .clip(RoundedCornerShape(50))
            .background(c.text.copy(alpha = if (open) 0.09f else 0.05f))
            .heightIn(min = 32.dp)
            .padding(start = 9.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Icons.Rounded.Layers, null, tint = c.accent, modifier = Modifier.size(14.dp))
        Text(
            label,
            color = c.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 104.dp),
        )
        Icon(
            Icons.Rounded.KeyboardArrowDown,
            null,
            tint = c.secondary,
            modifier = Modifier.size(15.dp).graphicsLayer { rotationZ = caretRotation },
        )
    }
}

/** 紧凑范围下拉浮层：左半宽，三段（内置分类 / 文件夹 / 指定片源），行 = 图标 + 名称 + 数量，选中绿勾。 */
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
            .background(c.bg, RoundedCornerShape(16.dp))
            .overlaySurface(RoundedCornerShape(16.dp))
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
                color = c.tertiary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 3.dp),
            )
            section.rows.forEach { entry -> SearchScopeRow(entry) { onPick(entry) } }
        }
    }
}

@Composable
private fun SearchScopeRow(entry: SearchScopeEntry, onClick: () -> Unit) {
    val c = IdjThemeColors
    Row(
        Modifier
            .fillMaxWidth()
            .pressClick(0.97f, label = entry.label, onClick = onClick)
            .clip(RoundedCornerShape(10.dp))
            .background(if (entry.selected) c.accentSoft else Color.Transparent)
            .heightIn(min = 42.dp)
            .padding(start = 10.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Icon(entry.icon, null, tint = if (entry.selected) c.accent else c.secondary, modifier = Modifier.size(17.dp))
        Text(
            entry.label,
            color = if (entry.selected) c.accent else c.text,
            fontSize = 13.5.sp,
            fontWeight = if (entry.selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text("${entry.count} 源", color = c.tertiary, fontSize = 11.5.sp)
        if (entry.selected) Icon(Icons.Rounded.Check, null, tint = c.ok, modifier = Modifier.size(15.dp))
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
        // 满宽搜索胶囊：无右侧按钮占位，提交走 IME 搜索键，清空走 ✕ / 系统返回
        Row(
            Modifier
                .weight(1f)
                .continuitySharedBounds(
                    key = "search-bar-capsule",
                    durationMs = Motion.MENU_DRAWER,
                )
                .glassSurface(RoundedCornerShape(50), backdrop = backdrop, shadowRadius = 8.dp)
                .heightIn(min = 44.dp)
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
                Icon(Icons.Filled.Search, null, tint = c.secondary, modifier = Modifier.padding(start = 8.dp).size(18.dp))
            }
            Spacer(Modifier.width(6.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        if (sourceCount > 1) "搜索 $currentSourceLabel（共 $sourceCount 个片源）" else "搜索短剧 / 演员",
                        color = c.secondary,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = c.text, fontSize = 15.sp),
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
