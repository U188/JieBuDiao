package com.iduanju.jiebudiao.ui.search

import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.core.util.SearchResultGrouper
import com.iduanju.jiebudiao.data.Catalog
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.detail.detailMarker as searchMarker
import com.iduanju.jiebudiao.ui.home.HomeFmt
import com.iduanju.jiebudiao.ui.home.HomePosterCard
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.SharedOverlay
import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.homeSkin
import com.iduanju.jiebudiao.ui.theme.wallGlass
import com.iduanju.jiebudiao.ui.theme.wallGlassColors
import com.iduanju.jiebudiao.ui.theme.wallHeaderInk

@Composable
internal fun GroupedSearchPosterCard(
    series: HGSeries,
    badgeLabel: String,
    isMulti: Boolean,
    onClick: () -> Unit,
) {
    val c = IdjThemeColors
    Column(Modifier.pressClick(0.97f, onClick = onClick).drawBehind {
        if (isMulti) {
            val radius = CornerRadius(7.dp.toPx())
            drawRoundRect(c.accent.copy(alpha = .22f), Offset(size.width * .11f, -8.dp.toPx()), Size(size.width * .78f, 20.dp.toPx()), radius)
            drawRoundRect(c.accent.copy(alpha = .5f), Offset(size.width * .05f, -4.dp.toPx()), Size(size.width * .9f, 18.dp.toPx()), radius)
        }
    }) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(10.dp))
                .background(c.glass)
                .border(0.6.dp, c.text.copy(0.12f), RoundedCornerShape(10.dp)),
        ) {
            EditorialCover(series.cover, Modifier.fillMaxWidth(), aspect = .75f, radius = 10.dp)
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
        WallCaption(
            series.title,
            color = c.text,
            role = WallRole.Title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        val meta = HomeFmt.meta(series)
        if (meta.isNotEmpty()) {
            WallCaption(meta, color = c.secondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun TicketRow(
    onClick: () -> Unit,
    stubLabel: String,
    stubIcon: ImageVector?,
    sourceCount: Int = 1,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = IdjThemeColors
    val stubWidth = if (LocalLayoutMetrics.current.widthDp < 336) 54.dp else 66.dp
    val ink = if (sourceCount > 1) homeSkin.signal else colors.accent
    val fill = if (sourceCount > 1) homeSkin.ticketStub else colors.selectionFill.copy(alpha = .6f)
    Box(Modifier.fillMaxWidth().pressClick(.98f, onClick = onClick)
        .clip(RoundedCornerShape(16.dp)).background(colors.surface)) {
        Row(Modifier.fillMaxWidth().padding(end = stubWidth).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            content = content)
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            Column(Modifier.width(stubWidth).fillMaxHeight().background(fill)
                .drawBehind {
                    val notch = 8.dp.toPx()
                    drawLine(ink.copy(alpha = .4f), Offset(0f, notch), Offset(0f, size.height - notch),
                        1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                    drawCircle(colors.bg, notch, Offset.Zero)
                    drawCircle(colors.bg, notch, Offset(0f, size.height))
                }, horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                if (stubIcon != null) Icon(stubIcon, null, Modifier.size(18.dp), tint = ink)
                else Text("$sourceCount", color = ink, fontFamily = FontFamily.Serif,
                    fontStyle = FontStyle.Italic, fontWeight = FontWeight.Bold, fontSize = 26.sp)
                Text(stubLabel, color = ink, style = IdjType.meta, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun MovieTicket(
    item: HGSeries,
    sourceName: String,
    sourceCount: Int = 1,
    choosingSource: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = IdjThemeColors
    val multi = sourceCount > 1
    val details = if (choosingSource) item.title else item.tags.take(2).joinToString(" · ")
    val progress = HomeFmt.progress(item) ?: item.subtitle.orEmpty().ifBlank { HomeFmt.metaLine(item) }
    val caption = listOfNotNull(sourceName.takeUnless { multi || choosingSource }, progress)
        .filter { it.isNotBlank() }.joinToString(" · ")
    TicketRow(onClick, if (multi) "个片源" else "详情", if (multi) null else Icons.AutoMirrored.Filled.KeyboardArrowRight, sourceCount) {
        val width = if (choosingSource) 51.dp else (LocalLayoutMetrics.current.widthDp * .24f).dp.coerceAtMost(102.dp)
        EditorialCover(item.cover, Modifier.width(width), aspect = .75f, radius = 10.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (choosingSource) sourceName else item.title, color = if (choosingSource) colors.accent else colors.text,
                fontSize = if (choosingSource) 15.sp else 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            for (line in listOf(details, caption)) {
                if (line.isNotBlank()) Text(line, style = IdjType.meta, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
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
    reelSlot: Int,
    onReelSlot: (Int) -> Unit,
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
    val inset = metrics.pagePadding
    val discover = remember(hot, seed) {
        hot.drop(3).map { it.title }.distinct().shuffled(java.util.Random(seed + 1L)).take(4)
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding)) {
        if (history.isNotEmpty()) item("history") {
            Row(Modifier.fillMaxWidth().padding(start = inset, end = inset - 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Filled.History, "历史搜索", Modifier.size(17.dp), tint = c.secondary)
                LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(history, key = { it }) { term ->
                        Row(Modifier.animateItem().heightIn(min = 44.dp).widthIn(max = 190.dp)
                            .pressClick { if (editing) onRemoveHistory(term) else onPick(term) },
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WallCaption(term, Modifier.weight(1f, fill = false), color = c.secondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (editing) Icon(Icons.Filled.Close, "删除", Modifier.size(13.dp), tint = c.secondary)
                        }
                    }
                }
                if (editing) {
                    GlassTextButton("全部删除", color = c.danger, onClick = rememberClearSearchHistory(onClearHistory))
                    GlassTextButton("完成") { onEditToggle(false) }
                } else PlainIconButton(Icons.Outlined.Delete, "管理搜索历史", tint = c.secondary, iconSize = 17.dp) { onEditToggle(true) }
            }
        }
        if (hot.isNotEmpty()) item("reel") {
            SearchReel(hot, reelSlot, onReelSlot, onPick, onOpenDetail)
        } else if (hotErr != null) item("hotError") {
            ErrorState("热搜榜加载失败", note = hotErr, onRetry = onRetryHot)
        }
        if (discover.isNotEmpty()) item("discover") {
            VideoSectionHeader("搜索发现", marker = searchMarker) {
                Row(Modifier.heightIn(min = 44.dp).pressClick(onClick = onRefreshSeed),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Rounded.Sync, null, Modifier.size(16.dp), tint = c.secondary)
                    WallCaption("换一批", color = c.secondary, fontSize = 13.sp)
                }
            }
            val columns = if (metrics.widthDp < 600) 2 else 4
            Column(Modifier.padding(horizontal = inset, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                discover.chunked(columns).forEachIndexed { row, titles ->
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        titles.forEachIndexed { index, title ->
                            Row(Modifier.weight(1f).heightIn(min = 44.dp).pressClick { onPick(title) }
                                .background(c.surface, RoundedCornerShape(9.dp)).padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(title, Modifier.weight(1f), color = c.text, style = IdjType.workTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (row == 0 && index < 2) {
                                    val tint = if (index == 0) c.accent else c.secondary
                                    val fill = if (index == 0) c.selectionFill else c.bg
                                    Text(if (index == 0) "热" else "荐", Modifier.background(fill, RoundedCornerShape(5.dp))
                                        .padding(horizontal = 4.dp, vertical = 1.dp), color = tint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                Icon(Icons.Filled.Search, null, Modifier.size(14.dp), tint = c.secondary)
                            }
                        }
                        repeat(columns - titles.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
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

    val inset = LocalLayoutMetrics.current.pagePadding
    fun highlighted(title: String) = buildAnnotatedString {
        append(title)
        val start = title.indexOf(query, ignoreCase = true)
        if (start >= 0) addStyle(SpanStyle(color = c.accent, fontWeight = FontWeight.Bold), start, start + query.length)
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = inset, end = inset, top = topPadding + 6.dp, bottom = bottomPadding)) {
        item("directSearch") {
            TicketRow({ onSubmit(query) }, "搜索", Icons.AutoMirrored.Filled.KeyboardReturn) {
                IconWell(Icons.Filled.Search, 36.dp)
                Column(Modifier.weight(1f)) {
                    Text(query, color = c.accent, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(sourceLabel, color = c.secondary, style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        items(histHits, key = { "history:$it" }) { term ->
            Row(Modifier.fillMaxWidth().pressClick { onSubmit(term) }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Filled.History, null, Modifier.size(18.dp), tint = c.secondary)
                Text(highlighted(term), Modifier.weight(1f), color = c.text, style = LocalTextStyle.current.withWallEdge(WallRole.Title),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                PlainIconButton(Icons.Filled.NorthWest, "填入搜索词", tint = c.secondary, iconSize = 16.dp) { onFill(term) }
            }
        }
        fun androidx.compose.foundation.lazy.LazyListScope.matches(title: String, matches: List<HGSeries>, live: Boolean) {
            if (matches.isEmpty()) return
            item(title) { VideoSectionHeader(title, inset = 0.dp, modifier = Modifier.heightIn(min = 48.dp), marker = searchMarker) }
            items(matches, key = { "$title:${it.seriesId}" }) { item ->
                Row(Modifier.fillMaxWidth().pressClick(.98f) {
                    if (live && (item.seriesId.isEmpty() || item.seriesId.endsWith(':'))) onSubmit(item.title)
                    else {
                        Catalog.rememberPreview(item.seriesId, item.title, item.cover)
                        onOpenDetail(item.seriesId)
                    }
                }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (item.cover.isBlank() && live) Icon(Icons.Filled.Search, null, Modifier.size(18.dp), tint = c.secondary)
                    else Box {
                        EditorialCover(item.cover, Modifier.width(45.dp), aspect = .75f, radius = 7.dp)
                        if (!live) Text((hot.indexOf(item) + 1).toString().padStart(2, '0'),
                            Modifier.align(Alignment.BottomEnd).background(Color.Black.copy(alpha = .48f), RoundedCornerShape(5.dp)).padding(horizontal = 4.dp),
                            color = Color.White, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(highlighted(item.title), color = c.text, style = LocalTextStyle.current.withWallEdge(WallRole.Title),
                            fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val meta = HomeFmt.meta(item)
                        if (meta.isNotBlank()) WallCaption(meta, color = c.secondary, style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (live) PlainIconButton(Icons.Filled.NorthWest, "填入搜索词", tint = c.secondary, iconSize = 16.dp) { onFill(item.title) }
                    else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(17.dp), tint = c.secondary)
                }
                Hairline()
            }
        }
        matches("联想推荐", liveSuggestions, true)
        matches("热榜匹配", hotHits, false)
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
    var pickerFilter by remember { mutableStateOf("") }
    val filteredPicker = remember(sources, pickerFilter) {
        sources.filter { (id, name) -> AndroidPinyinMatcher.matches(name, id, pickerFilter) }
    }
    GlassBottomSheet(onDismiss, title = "指定片源搜索", doneText = "关闭") {
        val c = IdjThemeColors
        Text("支持中文或拼音首字母。星标片源优先参与全站搜索。", color = c.secondary, style = IdjType.meta)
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
            if (filteredPicker.isEmpty()) item {
                Text("未找到匹配的片源", Modifier.padding(vertical = 16.dp), color = c.secondary, style = IdjType.meta)
            }
            items(filteredPicker, key = { it.first }) { (id, name) ->
                val starred = isStarred(id)
                val sel = selectedSource == id
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (sel) c.selectionFill else c.card)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f).heightIn(min = 44.dp).pressClick(label = name) {
                        onSelect(id)
                    }, contentAlignment = Alignment.CenterStart) {
                        Text(name, color = if (sel) c.accent else c.text, fontSize = 14.5.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium)
                    }
                    if (sel) Icon(Icons.Rounded.Check, null, tint = c.accent, modifier = Modifier.size(15.dp))
                    Box(Modifier.size(44.dp).pressClick(label = if (starred) "取消星标" else "星标片源") { onToggleStarred(id) }, contentAlignment = Alignment.Center) {
                        Text(if (starred) "★" else "☆", color = if (starred) c.favorite else c.secondary, fontSize = 18.sp)
                    }
                }
            }
        }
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
    GlassBottomSheet(onDismiss, title = group.primary.title, doneText = "关闭") {
        Text("${group.sourceCount} 个片源，选择后查看详情", color = IdjThemeColors.secondary, style = IdjType.meta)
        LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(group.items, key = { it.seriesId }) { item ->
                val source = itemSources[item.seriesId] ?: SearchResultGrouper.inferSourceId(item.seriesId)
                val label = sourceLabelById[source] ?: source.substringAfter(':').ifEmpty { "片源" }
                MovieTicket(item, label, choosingSource = true) {
                    onDismiss()
                    Catalog.rememberPreview(item.seriesId, item.title, item.cover)
                    onOpenItem(item.seriesId)
                }
            }
        }
    }
}

@Composable
internal fun SearchResultsContent(
    vm: SearchState,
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
    onSwitchScope: () -> Unit,
) {
    val c = IdjThemeColors
    val grid = vm.grid
    val items = vm.items.toList()
    val isMultiSource = source == "__all__" || source.startsWith("folder:")
    val groups = remember(items, isMultiSource, groupSameTitle, pinnedSet, submitted) {
        if (isMultiSource && groupSameTitle) {
            SearchResultGrouper.group(
                items = items,
                sourceOf = { vm.itemSources[it.seriesId] ?: SearchResultGrouper.inferSourceId(it.seriesId) },
                pinnedSourceIds = pinnedSet,
                query = submitted,
            )
        } else emptyList()
    }
    val renderedCount = if (isMultiSource && groupSameTitle) groups.size else items.size
    val manualMore = vm.manualMore
    LaunchedEffect(grid, renderedCount, items.size, hasMore, loading, err, verify, manualMore) {
        if (renderedCount == 0 || !hasMore || loading || manualMore || err != null || verify != null) return@LaunchedEffect
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (last >= renderedCount - 4) onLoadMore(false)
        }
    }
    val inset = LocalLayoutMetrics.current.pagePadding
    val showTickets = !isMultiSource || groupSameTitle
    val ticketCount = if (!showTickets) 0 else if (renderedCount <= 3) renderedCount else 1
    LazyVerticalGrid(
        columns = GridCells.Fixed(cols),
        modifier = Modifier.fillMaxSize(),
        state = grid,
        contentPadding = PaddingValues(start = inset, end = inset, top = topBarH + 6.dp, bottom = bottomPad),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (items.isNotEmpty()) item("group_header", full, "group_header") {
            val note = if (isMultiSource && groupSameTitle) "${groups.size} 部 · ${items.size} 条" else "共 ${items.size} 条"
            VideoSectionHeader("搜索结果", note, inset = 0.dp, modifier = Modifier.heightIn(min = 40.dp), marker = searchMarker) {
                if (isMultiSource) {
                    Row(Modifier.heightIn(min = 44.dp).pressClick(onClick = onToggleGroupSameTitle), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.background(if (groupSameTitle) c.selectionFill else c.surface, CircleShape)
                            .padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            val color = if (groupSameTitle) c.accent else c.secondary
                            Icon(if (groupSameTitle) Icons.Rounded.Layers else Icons.Outlined.Apps, null, Modifier.size(15.dp), tint = color)
                            Text(if (groupSameTitle) "同名聚合" else "平铺显示", color = color, style = IdjType.meta, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        items(count = renderedCount,
            key = { index -> groups.getOrNull(index)?.let { "grp|${it.key}" } ?: items[index].seriesId },
            span = { index -> GridItemSpan(if (index < ticketCount) maxLineSpan else 1) },
            contentType = { index -> if (index < ticketCount) "ticket" else "poster" },
        ) { index ->
            val group = groups.getOrNull(index)
            val series = group?.primary ?: items[index]
            val count = group?.sourceCount ?: 1
            val sourceId = vm.itemSources[series.seriesId] ?: SearchResultGrouper.inferSourceId(series.seriesId)
            val sourceName = if (isMultiSource) sourceLabelById[sourceId].orEmpty() else ""
            val open = {
                if (group != null) onPickGroup(group) else {
                    Catalog.rememberPreview(series.seriesId, series.title, series.cover)
                    onOpenDetail(series.seriesId)
                }
            }
            Box(Modifier.animateItem()) {
                when {
                    index < ticketCount -> MovieTicket(series, sourceName, count, onClick = open)
                    isMultiSource -> GroupedSearchPosterCard(series, if (count > 1) "$count 源" else sourceName, count > 1, open)
                    else -> HomePosterCard(series, onOpenDetail)
                }
            }
        }
        val v = verify
        if (items.isEmpty() && !hasMore) when {
            loading -> {
                if (showTickets) item("ticketSkeleton", full) { SkeletonBlock(Modifier.fillMaxWidth().height(132.dp), 16.dp) }
                items(cols * 2, key = { "skeleton$it" }, contentType = { "skeleton" }) { PosterSkeleton() }
            }
            v != null -> item("state", full, "state") { com.iduanju.jiebudiao.huangguo.VerifyRequiredState(v) { onLoadMore(true) } }
            err != null -> item("state", full, "state") { ErrorState("搜索失败", note = err) { onLoadMore(true) } }
            else -> item("state", full, "state") {
                EmptyState("没有找到相关内容", icon = Icons.Filled.Search, note = "未找到「$submitted」，试试其他关键词或搜索范围。",
                    actionText = "切换搜索范围", onAction = onSwitchScope)
            }
        } else item("footer", full, "footer") {
            Column(Modifier.fillMaxWidth().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    loading -> GlassSpinner(size = 24.dp)
                    v != null -> com.iduanju.jiebudiao.huangguo.VerifyRequiredState(v) { onLoadMore(true) }
                    err != null -> GlassTextButton("$err · 点击重试", fontSize = 13.sp) { onLoadMore(true) }
                    !hasMore -> Text("没有更多了", color = c.tertiary, fontSize = 12.sp)
                }
                if (hasMore && !loading && (manualMore || err != null)) {
                    GlassTextButton("继续加载", fontSize = 13.sp) { onLoadMore(false) }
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
            Text("@锁定片源:", color = c.secondary.wallHeaderInk(WallRole.Detail), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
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
private fun SearchScopeButton(label: String, caretRotation: Float, onClick: () -> Unit) {
    val colors = wallGlassColors
    Row(Modifier.pressClick(label = "切换搜索范围：$label", onClick = onClick)
        .heightIn(min = 44.dp).padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = colors.accent,
            modifier = Modifier.size(15.dp).graphicsLayer { rotationZ = caretRotation })
    }
}

@Composable
private fun SearchScopeMenuPanel(sections: List<SearchScopeSection>, onPick: (SearchScopeEntry) -> Unit) {
    val c = IdjThemeColors
    val metrics = LocalLayoutMetrics.current
    val menuWidth = (metrics.widthDp.dp - 76.dp).coerceAtMost(276.dp)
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
            .background(if (entry.selected) c.selectionFill else Color.Transparent)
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
        Text("${entry.count} 源", color = if (entry.selected) c.secondary else c.tertiary, fontSize = 11.5.sp)
        if (entry.selected) Icon(Icons.Rounded.Check, null, tint = c.accent, modifier = Modifier.size(15.dp))
    }
}

@Composable
internal fun SearchTopBarRow(
    onBack: () -> Unit,
    reduceMotion: Boolean,
    backdrop: GlassBackdropState?,
    query: String,
    currentSourceLabel: String,
    scopeOpen: Boolean,
    scopeSections: List<SearchScopeSection>,
    onScopeToggle: () -> Unit,
    onScopePick: (SearchScopeEntry) -> Unit,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSubmit: () -> Unit,
) {
    val c = wallGlassColors
    val density = LocalDensity.current
    val menuShown = remember { MutableTransitionState(false) }
    LaunchedEffect(scopeOpen) { menuShown.targetState = scopeOpen }
    val caretRotation by animateFloatAsState(
        targetValue = if (scopeOpen) 180f else 0f,
        animationSpec = tween(Motion.QUICK, easing = Motion.ContinuityEase),
        label = "scopeCaret",
    )
    var scopeAnchorH by remember { mutableStateOf(0) }
    val scopeGapPx = with(density) { 6.dp.roundToPx() }
    val inset = LocalLayoutMetrics.current.pagePadding
    Row(Modifier.fillMaxWidth().padding(start = inset - 12.dp, end = inset, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        PlainIconButton(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = c.text.wallHeaderInk(), onClick = onBack)
        BoxWithConstraints(Modifier.weight(1f)) {
            val limit = maxWidth * .43f
            val shape = RoundedCornerShape(50)
            val material = if (backdrop == null) Modifier.wallGlass(shape, lens = true)
                else Modifier.glassSurface(shape, backdrop = backdrop, shadowRadius = 8.dp, veil = c.textVeil)
            Row(Modifier.fillMaxWidth().continuitySharedBounds(key = "search-bar-capsule", durationMs = Motion.MENU_DRAWER)
                .then(material).heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
                if (scopeSections.isNotEmpty()) {
                    Box(Modifier.widthIn(max = limit).onSizeChanged { scopeAnchorH = it.height }) {
                        SearchScopeButton(currentSourceLabel, caretRotation, onScopeToggle)
                        if (menuShown.currentState || menuShown.targetState) {
                            Popup(alignment = Alignment.TopStart, offset = IntOffset(0, scopeAnchorH + scopeGapPx),
                                properties = PopupProperties(clippingEnabled = true)) {
                                val origin = remember { TransformOrigin(0f, 0f) }
                                androidx.compose.animation.AnimatedVisibility(visibleState = menuShown,
                                    enter = Motion.cornerEnter(origin, reduceMotion), exit = Motion.cornerExit(origin, reduceMotion)) {
                                    SharedOverlay { SearchScopeMenuPanel(scopeSections, onScopePick) }
                                }
                            }
                        }
                    }
                    Box(Modifier.width(1.dp).height(15.dp).background(c.hairline))
                }
                BasicTextField(
                    value = query, onValueChange = onQueryChange, singleLine = true,
                    textStyle = TextStyle(color = c.text, fontSize = 15.sp), cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                    modifier = Modifier.weight(1f).padding(start = 9.dp).semantics { contentDescription = "搜索片名或演员" },
                    decorationBox = { field ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) Text("搜片名、演员", color = c.tertiary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                field()
                            }
                            if (query.isEmpty()) Icon(Icons.Filled.Search, null, Modifier.padding(horizontal = 13.dp).size(18.dp), tint = c.secondary)
                        }
                    },
                )
                if (query.isNotEmpty()) PlainIconButton(Icons.Filled.Cancel, "清除搜索词", tint = c.secondary, iconSize = 18.dp, onClick = onClearQuery)
            }
        }
    }
}
