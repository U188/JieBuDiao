package com.iduanju.jiebudiao.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.cms.CMSCategory
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.Routes
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.homeSkin
import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.wallInk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

@Composable
private fun editorialCategoryBar(boards: List<BoardSpec>?): Modifier {
    if (LocalVideoCategoryRow.current == null) return Modifier
    val first = boards?.firstOrNull()
    val compact by remember(first) { derivedStateOf { first == null || BoardCache.items[first.id]?.size == 1 } }
    return videoCategoryBar(if (compact) VideoHeaderArt.COMPACT else VideoHeaderArt.FOLD)
}

@Composable
internal fun FeedPage(source: HomeSource, onOpen: (String) -> Unit, contentFollowsCategory: Boolean = false) {
    val tabs = remember(source) { source.subs() }
    if (tabs.isEmpty()) {
        Column {
            ScrollingHeader()
            EmptyState("「${source.label}」Android 版尚未移植", Modifier.padding(top = 80.dp))
        }
        return
    }
    val index = (HomeSubSel.map[source.label] ?: 0).coerceIn(tabs.indices)
    val tab = tabs[index]
    val boards = remember(tab) {
        (tab as? HomeTab.Hongguo)?.g?.let { genre -> genre.subs.map { BoardSpec.Hongguo(genre, it) } }
    }
    val tabState = rememberLazyListState()
    HomeFeedFrame(headerModifier = editorialCategoryBar(boards), header = {
        if (tabs.size > 1) FeedTabs(tabs.map { it.subLabel }, index, tabState) { HomeSubSel.map[source.label] = it }
    }) {
        EditorialTab("${source.name}:${tab.subLabel}", boards, tabs.size > 1 || contentFollowsCategory,
            source == HomeSource.hongguo, onOpen)
    }
}

@Composable
internal fun WithPluginHome(p: PluginStore.Installed, content: @Composable (List<CMSCategory>) -> Unit) {
    val cats = PluginEditorialCache.categories[p.id]
    if (cats != null) return content(cats)

    val feed: HomeFeedState = viewModel()
    val generation = FeedGridCache.generation("plugin:${p.id}")
    var bootErr by remember(p.id, generation) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun bootstrap() {
        bootErr = null
        bootErr = feed.bootstrap(p, force = false)
    }

    LaunchedEffect(p.id, generation) { bootstrap() }

    if (bootErr != null) {
        Column {
            ScrollingHeader()
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ErrorState("加载失败", note = bootErr) { scope.launch { bootstrap() } }
            }
        }
        return
    }
    val metrics = LocalLayoutMetrics.current
    val live = p.type == "live"
    Column(Modifier.fillMaxSize()) {
        ScrollingHeader(after = HomeHeaderSpacing.titleToContent)
        val inset = Modifier.padding(horizontal = metrics.pagePadding)
        if (live) LiveHeroSkeleton(inset) else FoldSkeleton(inset)
        Spacer(Modifier.height(24.dp))
        Row(inset, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (live) repeat(metrics.wideCardCols) { PosterSkeleton(Modifier.weight(1f), LIVE_ASPECT) }
            else repeat(if (metrics.tier == SizeTier.Compact) 3 else 5) { PosterSkeleton(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun LiveHeroSkeleton(modifier: Modifier) {
    SkeletonBlock(modifier.fillMaxWidth().wrapContentWidth().widthIn(max = 630.dp).fillMaxWidth().aspectRatio(LIVE_ASPECT), 17.dp)
}

private data class LiveFeed(
    val source: String, val allowHero: Boolean, val firstCount: Int?,
    val onPlay: (String) -> Unit, val onDetail: (String) -> Unit,
) {
    val separateHero get() = allowHero && (firstCount == null || firstCount > LIVE_PICKS)
}

@Composable
internal fun PluginEditorialPage(
    p: PluginStore.Installed, isPrimary: Boolean, onOpen: (String) -> Unit, onPlayLive: ((String) -> Unit)? = null,
) = WithPluginHome(p) { cats ->
    val tabs = remember(p.id, cats) { buildPluginSubTabs(p, cats) }
    if (tabs.isEmpty()) {
        PluginFeedPage(p, onOpen, cats, isPrimary = isPrimary, onPlayLive = onPlayLive)
        return@WithPluginHome
    }

    val selIdx = (PluginEditorialCache.selectedTab[p.id] ?: 0).coerceIn(0, tabs.lastIndex)
    val active = tabs[selIdx]
    val boards = (active as? PluginSubTab.Group)?.boards
    val live = onPlayLive?.let { play ->
        val first = boards?.firstOrNull()
        val firstCount by remember(first) {
            derivedStateOf { first?.let { BoardCache.items[it.id]?.size } }
        }
        LiveFeed(IdjApp.instance.settings.displayLabel("plugin:${p.id}", p.name), !p.adult, firstCount, play, onOpen)
    }
    val tabState = rememberLazyListState()
    val header = if (live == null) editorialCategoryBar(boards)
        else videoCategoryBar(if (live.separateHero) VideoHeaderArt.LIVE else VideoHeaderArt.COMPACT)
    HomeFeedFrame(headerModifier = header, header = {
        if (tabs.size > 1) FeedTabs(tabs.map { it.label }, selIdx, tabState) { PluginEditorialCache.selectedTab[p.id] = it }
    }) {
        EditorialTab("pl:${p.id}:${active.id}", boards,
            tabs.size > 1, isPrimary, onOpen, p, live)
    }
}

@Composable
internal fun KeepFeedTabVisible(state: LazyListState, tabs: List<*>, selected: Int) {
    val reduced = LocalReduceMotion.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state, tabs, selected) {
        if (selected !in tabs.indices) return@LaunchedEffect
        val layout = snapshotFlow { state.layoutInfo }.first { it.totalItemsCount == tabs.size && it.visibleItemsInfo.isNotEmpty() }
        val item = layout.visibleItemsInfo.firstOrNull { it.index == selected }
        val animate = !reduced && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        if (item == null) {
            if (animate) state.animateScrollToItem(selected) else state.scrollToItem(selected)
            return@LaunchedEffect
        }
        val delta = when {
            item.offset < layout.viewportStartOffset -> item.offset - layout.viewportStartOffset
            item.offset + item.size > layout.viewportEndOffset -> item.offset + item.size - layout.viewportEndOffset
            else -> return@LaunchedEffect
        }
        if (animate) state.animateScrollBy(delta.toFloat()) else state.scrollBy(delta.toFloat())
    }
}

@Composable
internal fun FeedTabs(
    labels: List<String>, selected: Int, state: LazyListState,
    modifier: Modifier = Modifier.padding(top = 4.dp, bottom = HomeHeaderSpacing.categoryToContent),
    onSelect: (Int) -> Unit,
) {
    val skin = homeSkin
    val colors = skin.headerColors
    val metrics = LocalLayoutMetrics.current
    KeepFeedTabVisible(state, labels, selected)
    LazyRow(modifier.fillMaxWidth(),
        state = state, contentPadding = PaddingValues(horizontal = metrics.pagePadding),
        horizontalArrangement = Arrangement.spacedBy((metrics.widthDp * .052f).dp.coerceIn(13.dp, 32.dp))) {
        itemsIndexed(labels) { index, label ->
            val active = selected == index
            Box(Modifier.sizeIn(minWidth = 40.dp, minHeight = 44.dp)
                .selectable(active, remember { MutableInteractionSource() }, null, role = Role.Tab) { onSelect(index) }
                .wallInk(if (active) WallRole.Title else WallRole.Detail)
                .drawBehind {
                    if (active) {
                        val baseline = size.height - 5.dp.toPx()
                        drawLine(skin.tabIndicator, Offset(center.x - 7.dp.toPx(), baseline),
                            Offset(center.x + 7.dp.toPx(), baseline), 3.dp.toPx(), StrokeCap.Round)
                    }
                }.padding(bottom = 3.dp), contentAlignment = Alignment.Center) {
                Text(label, color = if (active) colors.text else colors.secondary, fontSize = 15.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

@Composable
private fun EditorialTab(
    tabKey: String, boards: List<BoardSpec>?, hasCategoryRow: Boolean, isPrimary: Boolean,
    onOpen: (String) -> Unit, plugin: PluginStore.Installed? = null, live: LiveFeed? = null,
) {
    rememberSaveableStateHolder().SaveableStateProvider(tabKey) {
        val list = rememberLazyListState()
        ReportScrolled(list)
        val top = HomeHeaderSpacing.contentTop(hasCategoryRow)
        if (boards == null) {
            com.iduanju.jiebudiao.ui.profile.ActorRankList(bottomPadding = rootBottomInset(), state = list,
                preferredPluginId = plugin?.id, topPadding = 0.dp,
                header = { ScrollingHeader(LocalLayoutMetrics.current.pagePadding, top - 10.dp) })
            return@SaveableStateProvider
        }
        val first = boards.firstOrNull() ?: return@SaveableStateProvider ScrollingHeader()
        val revision = FeedGridCache.generation(plugin?.let { "plugin:${it.id}" } ?: tabKey)
        BoardCache.KeepVisible(first.id)
        LaunchedEffect(first.id, revision) { BoardCache.load(first) }
        val app = IdjApp.instance
        val action = if (live == null && plugin != null) {
            var hasDetail by remember(plugin) { mutableStateOf(plugin.capabilities?.contains("detail")) }
            LaunchedEffect(plugin) {
                if (plugin.enabled && hasDetail == null) hasDetail = app.plugins.loadManifest(plugin)?.capabilities?.contains("detail")
            }
            onOpen.takeIf { plugin.enabled && hasDetail == true }
        } else onOpen
        val watching = if (live == null && isPrimary) app.rememberLibrary()?.homeWatching.orEmpty() else emptyList()
        val scope = rememberCoroutineScope()
        val focus = rememberSaveable { mutableStateOf<String?>(null) }
        var refreshing by remember { mutableStateOf(false) }
        GlassPullToRefresh(refreshing, {
            if (!refreshing) scope.launch {
                refreshing = true
                try {
                    if (live != null && plugin != null) {
                        FeedGridCache.dropInactivePages("plugin:${plugin.id}")
                        boards.mapNotNull(BoardCache::refreshLive).joinAll()
                    } else boards.mapNotNull { BoardCache.load(it, force = true) }.joinAll()
                } finally { refreshing = false }
            }
        }, Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = rootBottomInset())) {
                item("masthead", "masthead") { ScrollingHeader(after = top) }
                if (live == null || live.separateHero) item("hero", "hero") { FeedHero(first, focus, action, live) }
                if (watching.isNotEmpty()) item("watching", "watching") {
                    ContinueRow(watching, onOpen, Modifier.padding(horizontal = LocalLayoutMetrics.current.pagePadding).padding(top = 20.dp))
                }
                itemsIndexed(boards, key = { _, board -> board.id }, contentType = { _, _ -> "shelf" }) { index, board ->
                    BoardShelf(board, index == 0, revision, action, live)
                }
            }
        }
    }
}

@Composable
private fun FeedHero(board: BoardSpec, focus: MutableState<String?>, onOpen: ((String) -> Unit)?, live: LiveFeed?) {
    val items = remember(board.id) { derivedStateOf { BoardCache.items[board.id] } }.value
    val failed = BoardCache.failed[board.id]
    val inset = Modifier.padding(horizontal = LocalLayoutMetrics.current.pagePadding)
    when {
        live != null && items != null -> {
            if (items.size >= LIVE_PICKS) LiveSwitchboard(items.take(LIVE_PICKS), live.source, board.title, live.onPlay, live.onDetail, inset)
        }
        !items.isNullOrEmpty() -> PosterHero(items.take(HERO_PICKS), focus, onOpen, inset, rankTitle = board.title.takeIf { board.isRank })
        failed != null -> ErrorState("加载失败", note = failed) { BoardCache.load(board, force = true) }
        live != null -> LiveHeroSkeleton(inset)
        items == null -> FoldSkeleton(inset)
        else -> EmptyState("这个栏目还没有内容", note = board.title, actionText = "刷新") { BoardCache.load(board, force = true) }
    }
}

@Composable
fun HomeBadge(text: String, modifier: Modifier = Modifier) {
    Box(modifier.heightIn(min = 17.dp).clip(RoundedCornerShape(5.dp)).background(Color.Black.copy(0.62f)).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun BoardShelf(board: BoardSpec, first: Boolean, revision: String, onOpen: ((String) -> Unit)?, live: LiveFeed?) {
    val go = LocalNavigate.current
    val metrics = LocalLayoutMetrics.current
    if (!first) {
        BoardCache.KeepVisible(board.id)
        LaunchedEffect(board.id, revision) { BoardCache.load(board) }
    }
    val items = remember(board.id) { derivedStateOf { BoardCache.items[board.id] } }.value
    val offset = when {
        !first -> 0
        live == null -> HERO_PICKS
        live.separateHero -> LIVE_PICKS
        else -> 0
    }
    if (offset > 0 && items == null) return
    val inset = metrics.pagePadding
    val width = metrics.widthDp.dp - metrics.railStartInset - inset * 2
    val cell = when {
        live != null -> minOf(width * .56f, 256.dp)
        first -> minOf(width * .46f, 232.dp)
        else -> minOf(width * .33f, 150.dp)
    }
    val aspect = if (live != null) LIVE_ASPECT else if (first) 1.53f else .75f
    val failed = BoardCache.failed[board.id]
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        HomeSectionHeader(board.title, "全部", Modifier.padding(horizontal = inset)) {
            if (live != null && board is BoardSpec.Plugin) go(Routes.liveCategory(board.pluginId, board.catId))
            else go(board.route)
        }
        if (offset > 0 && items != null && items.size <= offset) return@Column
        when {
            first && live?.allowHero == true && items?.size == LIVE_PICKS ->
                LiveSwitchboard(items, live.source, board.title, live.onPlay, live.onDetail, Modifier.padding(horizontal = inset))
            items.isNullOrEmpty() && failed != null -> ErrorState("加载失败", note = failed) { BoardCache.load(board, force = true) }
            items != null && items.isEmpty() -> EmptyState("这个栏目还没有内容", actionText = "刷新") { BoardCache.load(board, force = true) }
            else -> LazyRow(contentPadding = PaddingValues(horizontal = inset),
                horizontalArrangement = Arrangement.spacedBy(if (width >= 640.dp) 16.dp else 12.dp), userScrollEnabled = items != null) {
                if (items == null) items(metrics.posterCols + 1) { PosterSkeleton(Modifier.width(cell), aspect) }
                else itemsIndexed(items.subList(offset, minOf(items.size, offset + metrics.shelfItemCount)), key = { _, film -> film.seriesId }) { index, film ->
                    if (live != null) LiveRoomCard(film, "", live.onPlay, live.onDetail, Modifier.width(cell), shelf = true)
                    else {
                        val rank = if (board.isRank) film.rankLabel(offset + index + 1) else null
                        FeedCard(film, homeShelfMeta(film), onOpen, Modifier.width(cell), aspect, rank)
                    }
                }
            }
        }
    }
}

@Composable
internal fun HomeSectionHeader(title: String, more: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        WallCaption(title, Modifier.weight(1f), role = WallRole.Section, start = true, color = IdjThemeColors.text,
            fontSize = 18.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        HomeMore(more, Modifier.pressClick(label = "$title · $more", onClick = onClick))
    }
}

@Composable
internal fun FeedCard(
    film: HGSeries, meta: String, onOpen: ((String) -> Unit)?, modifier: Modifier = Modifier,
    aspect: Float = .75f, rank: String? = null,
) {
    val colors = IdjThemeColors
    val skin = homeSkin
    val cardKey = "${currentCompositeKeyHashCode}:${film.seriesId}"
    val shared by remember(cardKey) { derivedStateOf { HomeSharedCardGate.activeKey == cardKey } }
    val action = if (onOpen == null) Modifier else Modifier.pressClick(.97f) {
        HomeSharedCardGate.activeKey = cardKey
        film.openPreview(onOpen)
    }
    Column(modifier.then(action)) {
        Box(Modifier.fillMaxWidth().then(if (shared) Modifier.videoPosterTransition(film.seriesId) else Modifier)
            .clip(RoundedCornerShape(13.dp))) {
            EditorialCover(film.cover, Modifier.fillMaxWidth(), aspect, radius = 13.dp)
            if (rank != null) {
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(.54f to Color.Transparent, 1f to skin.rankWash)))
                Text(rank, Modifier.align(Alignment.BottomStart).padding(horizontal = 9.dp, vertical = 7.dp),
                    color = Color.White, fontSize = 22.sp, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
                    fontWeight = FontWeight.Bold, letterSpacing = (-.6).sp)
            }
        }
        WallCaption(film.title, Modifier.padding(top = 8.dp).then(if (shared) Modifier.videoTitleTransition(film.seriesId) else Modifier),
            color = colors.text, role = WallRole.Title, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (meta.isNotBlank()) WallCaption(meta, Modifier.padding(top = 2.dp), color = colors.secondary, fontSize = 11.5.sp,
            lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "悬疑 · 96 集". */
private fun homeShelfMeta(s: HGSeries): String {
    val parts = listOfNotNull(s.tags.firstOrNull(), if (s.episodeCount > 0) "${s.episodeCount} 集" else null)
    return if (parts.isEmpty()) (if (s.playCount > 0) DS.count(s.playCount) + "热度" else HomeFmt.meta(s)) else parts.joinToString(" · ")
}

private object HomeSharedCardGate {
    var activeKey by mutableStateOf<String?>(null)
}

/** iOS HomePosterCard: 3:4 poster r10 + 0.6 border, 13 semibold 2 lines, 11 meta. */
@Composable
fun HomePosterCard(s: HGSeries, onOpen: (String) -> Unit) {
    val c = IdjThemeColors
    val slotHash = currentCompositeKeyHashCode
    val cardKey = remember(slotHash, s.seriesId) { "$slotHash:${s.seriesId}" }
    val shareActive by remember(cardKey) { derivedStateOf { HomeSharedCardGate.activeKey == cardKey } }
    Column(Modifier.pressClick(0.97f) {
        HomeSharedCardGate.activeKey = cardKey
        com.iduanju.jiebudiao.data.Catalog.rememberPreview(s.seriesId, s.title, s.cover)
        onOpen(s.seriesId)
    }) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .then(if (shareActive) Modifier.videoPosterTransition(s.seriesId) else Modifier)
                .clip(RoundedCornerShape(10.dp))
                .background(c.glass)
                .border(0.6.dp, c.text.copy(0.12f), RoundedCornerShape(10.dp)),
        ) {
            AsyncImage(s.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            HomeFmt.progress(s)?.let { HomeBadge(it, Modifier.align(Alignment.BottomEnd).padding(5.dp)) }
        }
        WallCaption(
            s.title,
            color = c.text, role = WallRole.Title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 17.sp,
            modifier = Modifier.padding(top = 7.dp).then(if (shareActive) Modifier.videoTitleTransition(s.seriesId) else Modifier),
        )
        val meta = HomeFmt.meta(s)
        if (meta.isNotEmpty()) WallCaption(meta, Modifier.padding(top = 2.dp), color = c.secondary, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
fun PosterCard(s: HGSeries, onOpen: (String) -> Unit) = HomePosterCard(s, onOpen)
