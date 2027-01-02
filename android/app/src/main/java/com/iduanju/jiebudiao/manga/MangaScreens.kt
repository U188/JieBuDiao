package com.iduanju.jiebudiao.manga

import com.iduanju.jiebudiao.ui.theme.homeBackground
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.manga.*
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.BackToTopDisc
import com.iduanju.jiebudiao.ui.home.findActivity
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.mediaColors
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [size] = the fixed layout size of small thumbnails: they decode at exactly that size. */
@Composable
private fun Cover(url: String, headers: Map<String, String>, mod: Modifier, size: DpSize? = null) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val req = remember(url, size, density) {
        ImageRequest.Builder(ctx).data(url).apply {
            headers.forEach { (k, v) -> addHeader(k, v) }
            if (size != null) with(density) { size(size.width.roundToPx(), size.height.roundToPx()) }
        }.crossfade(true).build()
    }
    AsyncImage(req, null, mod.clip(PosterShape).background(IdjThemeColors.glass), contentScale = ContentScale.Crop)
}

/** Screen-local source strip: labels never consume the next source's width or grow into the catalog.
 * Keep GlassChip elsewhere unchanged. Full labels remain available to accessibility despite ellipsis. */
@Composable
internal fun MangaSourceStrip(
    sources: List<Pair<String, String>>,
    selected: String,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = IdjThemeColors
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().testTag("manga.source.strip"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        sources.forEach { (id, label) ->
            val active = id == selected
            val src = remember(id) { MutableInteractionSource() }
            Box(
                Modifier.pressScale(src).widthIn(min = 48.dp, max = 240.dp).heightIn(min = 48.dp)
                    .glassPill(CircleShape, selected = active)
                    .selectable(active, src, null, role = Role.Tab, onClick = { onSelected(id) })
                    .testTag("manga.source." + id)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (active) c.accent else c.secondary, style = IdjType.action,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** 「漫画」 home page (iOS MangaHomeView, embedded): plugin comic sources only, search, categories, 继续阅读, 3-column grid. */
@Composable
fun MangaHomePage(onOpen: (String) -> Unit) {
    val c = IdjThemeColors
    val store = IdjApp.instance.manga
    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
    val adult = IdjApp.instance.cms.adultUnlocked
    val providers = store.providers
    val adultSourceIds = remember(IdjApp.instance.plugins.plugins.toList()) {
        IdjApp.instance.plugins.plugins.filter { it.adult }.mapTo(HashSet()) { "p." + it.id }
    }
    val recentAll by remember(adult, adultSourceIds) {
        derivedStateOf { store.recent.filter { adult || it.item.source !in adultSourceIds } }
    }
    val recent by remember(adult, adultSourceIds) { derivedStateOf { recentAll.take(10) } }

    val inset = LocalLayoutMetrics.current.editorialPadding
    if (providers.isEmpty()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = inset, end = inset, top = 12.dp, bottom = rootBottomInset()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (recent.isNotEmpty()) {
                item("recent") {
                    MangaContinueSection(recent = recent, totalCount = recentAll.size, allIds = recentAll.map { it.item.id }, store = store, onOpen = onOpen)
                }
            }
            item("empty") {
                Column(
                    Modifier.fillMaxWidth().padding(top = 48.dp, start = 12.dp, end = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    EmptyState(
                        "暂未安装漫画插件",
                        note = "App 保持纯净，不内置第三方漫画源。请前往「我的 → 插件」导入外部漫画插件（.idjplugin）或添加订阅。",
                        icon = Icons.Filled.MenuBook,
                    )
                    GlassButton("前往插件管理") { go("plugins") }
                }
            }
        }
        return
    }

    val vm: MangaHomeState = androidx.lifecycle.viewmodel.compose.viewModel()
    val source = vm.source.value.takeIf { id -> providers.any { it.source == id } } ?: providers[0].source
    LaunchedEffect(source) { vm.selectSource(source) }
    val p = providers.first { it.source == source }
    // Only reuse a selected category for its own provider, including during source fallback.
    var cat by vm.category
    val categories = p.categories
    val activeCat = categories.firstOrNull { vm.source.value == source && it.id == cat?.id }
        ?: categories.firstOrNull() ?: MangaCategory("home", "首页")
    val query by vm.query
    var searching by vm.searching
    fun clearSearch() = vm.updateQuery("")
    val feed = vm.feed(p, activeCat, searching)
    val items = feed.items.toList()
    val hasMore by feed.hasMore
    val loading by feed.loading
    var error by feed.error
    fun more() = vm.loadMore(feed, p, activeCat, searching)
    // Returning from detail must not fetch page N+1 simply because this composition was recreated.
    LaunchedEffect(feed) { if (feed.page.intValue == 0) more() }
    val grid = feed.grid
    val nearEnd by remember(grid) {
        derivedStateOf {
            val layout = grid.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index
            lastVisible != null && layout.totalItemsCount > 0 && lastVisible >= layout.totalItemsCount - 6
        }
    }
    LaunchedEffect(feed, nearEnd, items.size) { if (nearEnd && items.isNotEmpty()) more() }
    val scope = rememberCoroutineScope()
    val cols = LocalLayoutMetrics.current.posterCols
    val showBackToTop by remember(grid, cols) {
        derivedStateOf {
            grid.firstVisibleItemIndex >= cols * 2 || (grid.firstVisibleItemIndex > 0 && grid.firstVisibleItemScrollOffset > 280)
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(GridCells.Fixed(cols), state = grid, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = inset, end = inset, bottom = rootBottomInset() + 56.dp),
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.Editorial.columnGap), verticalArrangement = Arrangement.spacedBy(DesignTokens.Editorial.rowGap)) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
                MangaSourceStrip(providers.map { it.source to it.label }, source, vm::selectSource)
                GlassTextField(query, vm::updateQuery, placeholder = "搜索${p.label}", icon = Icons.Rounded.Search, capsule = true, minHeight = 44.dp,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { searching = query.trim().ifEmpty { null } }),
                    trailing = if (searching == null) null else ({ MiniButton("取消", onClick = ::clearSearch) }))
                if (searching == null) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(categories, contentType = { "category" }) { k -> OptionChip(k.title, k.id == activeCat.id, minHeight = 36.dp) { cat = k } }
                }
                if (recent.isNotEmpty() && searching == null) {
                    MangaContinueSection(recent = recent, totalCount = recentAll.size, allIds = recentAll.map { it.item.id }, store = store, onOpen = onOpen)
                }
            }
        }
        if (items.isEmpty() && error == null && hasMore) items(cols * 3, key = { "skeleton$it" }, contentType = { "skeleton" }) { PosterSkeleton() }
        items(items, key = { it.id }, contentType = { "cell" }) { m ->
            Column(Modifier.testTag("manga.cell." + m.id).pressClick(0.97f) { onOpen(store.put(m)) }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Cover(m.cover, p.imageHeaders, Modifier.fillMaxWidth().aspectRatio(3f / 4))
                Text(m.title, color = c.text, style = IdjType.workTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(remember(m) { m.tags.take(2).joinToString(" · ").ifEmpty { m.author } }, color = c.secondary, style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        item(key = "footer", span = { GridItemSpan(maxLineSpan) }, contentType = "footer") {
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val failure = error
                when {
                    failure != null -> ErrorState(failure) { error = null; more() }
                    loading && items.isNotEmpty() -> GlassSpinner(size = 22.dp, color = c.secondary, stroke = 2.dp)
                    !loading && !hasMore && items.isEmpty() -> {
                        if (searching != null) {
                            EmptyState("未找到相关漫画", actionText = "清空搜索", onAction = ::clearSearch)
                        } else {
                            EmptyState("该分类暂无漫画", actionText = if (categories.size > 1) "换个分类" else null) {
                                cat = categories[(categories.indexOf(activeCat) + 1) % categories.size]
                            }
                        }
                    }
                }
                Text("来源：${p.note}", color = c.secondary, style = IdjType.meta, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
        }
        AnimatedVisibility(
            visible = showBackToTop,
            enter = fadeIn() + scaleIn(initialScale = 0.85f),
            exit = fadeOut() + scaleOut(targetScale = 0.85f),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = rootBottomInset()),
        ) {
            BackToTopDisc(Modifier.testTag("manga.backToTop")) {
                scope.launch { grid.animateScrollToItem(0) }
            }
        }
    }
}

private val RecentSize = DpSize(84.dp, 112.dp)

@Composable
private fun MangaContinueSection(
    recent: List<MangaStore.Progress>,
    totalCount: Int,
    allIds: List<String>,
    store: MangaStore,
    onOpen: (String) -> Unit,
) {
    val c = IdjThemeColors
    var managing by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var menuId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(recent.isEmpty()) {
        if (recent.isEmpty()) managing = false
    }

    if (confirmClear) GlassConfirm(
        onDismissRequest = { confirmClear = false },
        title = "清空漫画观看历史？",
        message = "将删除漫画阅读记录，收藏不受影响。同步后，其他设备上的对应记录也可能被删除。",
        confirmText = "清空 $totalCount 条记录",
        destructive = true,
        onConfirm = {
            store.clearProgress(allIds)
            managing = false
            confirmClear = false
            GlassToast.show("已清空漫画观看历史")
        },
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("继续阅读", color = c.text, style = IdjType.sectionTitle)
            Spacer(Modifier.weight(1f))
            if (managing) {
                GlassTextButton("清空", color = c.danger) { confirmClear = true }
            }
            GlassTextButton(if (managing) "完成" else "管理", color = if (managing) c.accent else c.secondary) {
                managing = !managing
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(recent, key = { it.item.id }, contentType = { "recent" }) { r ->
                val headers = remember(r.item.source) { store.provider(r.item.source).imageHeaders }
                Box(Modifier.width(84.dp)) {
                    Column(
                        Modifier.fillMaxWidth().pressLongClick(
                            scale = 0.97f,
                            label = r.item.title,
                            longLabel = "漫画观看历史操作",
                            onLongClick = { if (!managing) menuId = r.item.id },
                            onClick = { onOpen(store.put(r.item)) },
                        ),
                    ) {
                        Box(Modifier.size(84.dp, 112.dp)) {
                            Cover(r.item.cover, headers, Modifier.fillMaxSize(), RecentSize)
                            if (managing) {
                                Box(
                                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(0.68f))
                                        .pressClick(0.90f, label = "删除 ${r.item.title} 观看历史") {
                                            store.removeProgress(r.item.id)
                                            GlassToast.show("已删除观看历史")
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(13.dp))
                                }
                            }
                        }
                        Text(r.item.title, color = c.text, style = IdjType.workTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        Text(r.chapterTitle, color = c.secondary, style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    GlassMenu(menuId == r.item.id, { menuId = null }) {
                        GlassMenuItem("删除观看历史", icon = Icons.Outlined.Delete, destructive = true) {
                            menuId = null
                            store.removeProgress(r.item.id)
                            GlassToast.show("已删除观看历史")
                        }
                    }
                }
            }
        }
    }
}

/** iOS MangaDetailView: cover + meta, 收藏 / 开始阅读 (续读), desc, chapter list with 正序/倒序. */
@Composable
fun MangaDetailScreen(id: String, onBack: () -> Unit, onRead: (String, String, Int) -> Unit) {
    val c = IdjThemeColors
    val store = IdjApp.instance.manga
    val item = store.itemFor(id)
    val p = store.provider(item.source)
    var detail by remember(id, p) { mutableStateOf<MangaDetail?>(null) }
    var error by remember(id, p) { mutableStateOf<String?>(null) }
    var asc by remember { mutableStateOf(true) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(id, p, attempt) {
        val result = withContext(Dispatchers.IO) { runCatching { p.detail(item) } }
        if (store.provider(item.source) != p) return@LaunchedEffect
        result.onSuccess { detail = it; store.put(it.item); store.readerDetail = p to it }
            .onFailure { error = it.message ?: "加载失败" }
    }
    val shown = detail?.item ?: item
    val prog = store.progress[id]
    val list = rememberLazyListState()
    val pinAt = with(LocalDensity.current) { 60.dp.toPx() }
    val pinned by remember(pinAt) { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > pinAt } }
    val chapters = remember(detail, asc) { detail?.chapters.orEmpty().let { if (asc) it else it.reversed() } }
    val maxWidth = LocalLayoutMetrics.current.detailMaxWidth
    Box(Modifier.fillMaxSize().homeBackground(c.bg), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            CoverGlow(shown.cover, p.imageHeaders)
            LazyColumn(
                Modifier.then(if (maxWidth != Dp.Unspecified) Modifier.widthIn(max = maxWidth) else Modifier).fillMaxSize(),
                state = list,
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 58.dp,
                    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 40.dp,
                ),
            ) {
                item(key = "head", contentType = "head") {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Cover(shown.cover, p.imageHeaders, Modifier.size(110.dp, 147.dp), DetailSize)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(shown.title, color = c.text, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
                            if (shown.author.isNotEmpty()) Text(shown.author, color = c.secondary, fontSize = 15.sp)
                            Text((listOf(detail?.status ?: "") + shown.tags).filter { it.isNotEmpty() }.take(5).joinToString(" · "), color = c.secondary, fontSize = 12.sp)
                            Text(p.label, color = c.accent, fontSize = 11.sp)
                        }
                    }
                }
                item(key = "actions", contentType = "actions") {
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        val fav = store.isFavorite(shown)
                        detail?.takeIf { it.chapters.isNotEmpty() }?.let { d ->
                            val i = remember(d, prog?.chapterId) { prog?.let { pr -> d.chapters.indexOfFirst { it.chapterId == pr.chapterId } } ?: -1 }
                            GlassButton(if (i >= 0) "续读 " + prog!!.chapterTitle.take(8) else "开始阅读", Modifier.weight(1f), size = ButtonSize.Large, icon = Icons.Filled.PlayArrow) {
                                if (i >= 0) onRead(id, d.chapters[i].chapterId, prog!!.page) else onRead(id, d.chapters.first().chapterId, 0)
                            }
                        }
                        GlassButton(if (fav) "已收藏" else "收藏", tone = ButtonTone.Tinted, size = ButtonSize.Large, enabled = fav || shown.title.isNotBlank(), icon = if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder) { store.toggleFavorite(shown) }
                    }
                }
                detail?.desc?.takeIf { it.isNotEmpty() }?.let { item(key = "desc") { Text(it, color = c.secondary, fontSize = 13.sp, lineHeight = 20.sp, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 16.dp)) } }
                error?.let { item(key = "error") { ErrorState(it, Modifier.padding(top = 8.dp)) { error = null; attempt++ } } }
                val d = detail
                if (d == null && error == null) items(6, key = { "skeleton$it" }, contentType = { "skeleton" }) { SkeletonBlock(Modifier.padding(top = if (it == 0) 24.dp else 14.dp).fillMaxWidth().height(20.dp), 6.dp) }
                if (d != null) {
                    item(key = "chapters", contentType = "chapters") {
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("章节（${d.chapters.size}）", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Spacer(Modifier.weight(1f))
                            GlassTextButton(if (asc) "正序" else "倒序") { asc = !asc }
                        }
                    }
                    items(chapters, key = { "${it.index}|${it.chapterId}" }, contentType = { "chapter" }) { ch ->
                        val reading = prog?.chapterId == ch.chapterId
                        Column {
                            Box(Modifier.fillMaxWidth().pressClick(0.985f) { onRead(id, ch.chapterId, if (reading) prog!!.page else 0) }.heightIn(min = 48.dp).padding(vertical = 11.dp), contentAlignment = Alignment.CenterStart) {
                                Text(ch.title, color = if (reading) c.accent else c.text, fontSize = 15.sp, fontWeight = if (reading) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Hairline()
                        }
                    }
                }
            }
        }
        MangaNav(shown.title, pinned, onBack)
    }
}

private val DetailSize = DpSize(110.dp, 147.dp)

/** Own scope, so the title fade recomposes the bar only. */
@Composable
private fun MangaNav(title: String, pinned: Boolean, onBack: () -> Unit) {
    val alpha by animateFloatAsState(if (pinned) 1f else 0f, Motion.fade(), label = "mangaNav")
    Box(Modifier.fillMaxWidth().dsPinned(pinned)) {
        DSNavBar(title, Modifier.statusBarsPadding().padding(bottom = 6.dp), titleAlpha = { alpha }, leading = {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回", backdrop = null, size = 36.dp, iconSize = 18.dp, onClick = onBack)
        })
    }
}

/** One blurred, downsampled cover behind the detail header. */
@Composable
private fun CoverGlow(url: String, headers: Map<String, String>) {
    val c = IdjThemeColors
    if (url.isBlank()) { AmbientGlow(cool = true); return }
    val ctx = LocalContext.current
    val blur = android.os.Build.VERSION.SDK_INT >= 31
    val req = remember(url) {
        ImageRequest.Builder(ctx).data(url).apply { headers.forEach { (k, v) -> addHeader(k, v) } }
            .size(if (blur) 48 else 16, if (blur) 64 else 22).memoryCacheKey("manga-blur:$blur:$url").build()
    }
    Box(Modifier.fillMaxWidth().height(340.dp).clipToBounds()) {
        AsyncImage(req, null, Modifier.fillMaxSize().then(if (blur) Modifier.scale(1.25f).blur(12.dp) else Modifier), contentScale = ContentScale.Crop, alpha = 0.7f, filterQuality = FilterQuality.High)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to c.bg.copy(0.42f), 0.5f to c.bg.copy(0.70f), 1f to c.bg)))
    }
}

/** iOS MangaReaderView: vertical webtoon scroll (default) or horizontal paging; chrome toggles on tap; progress recorded. */
@Composable
fun MangaReaderScreen(id: String, startChapter: String, startPage: Int, onBack: () -> Unit) {
    val store = IdjApp.instance.manga
    val deletion = rememberSaveable(id) { store.historyDeletion(id) }
    SystemBarIcons(LocalContext.current.findActivity()?.window, IdjThemeColors.dark)
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { store.flushProgress() }
    val musicPlayer = IdjApp.instance.existingMusicPlayer
    DisposableEffect(id, musicPlayer) {
        musicPlayer?.enterImmersive("mangaReader")
        onDispose {
            store.flushProgress()
            musicPlayer?.leaveImmersive("mangaReader")
        }
    }
    val item = store.itemFor(id)
    val disabled = IdjApp.instance.plugins.plugins.any {
        it.id == item.source && !it.enabled && (!it.adult || IdjApp.instance.cms.adultUnlocked)
    }
    val p = if (disabled) store.readerDetail?.takeIf { it.second.item.id == id }?.first ?: store.provider(item.source)
        else store.provider(item.source)
    var chapterId by rememberSaveable(id) { mutableStateOf(startChapter) }
    var current by rememberSaveable(chapterId) { mutableIntStateOf(if (chapterId == startChapter) startPage else 0) }
    var detail by remember(id, p) {
        mutableStateOf(store.readerDetail?.takeIf { it.first == p && it.second.item.id == id }?.second)
    }
    var failure by remember(id, p) { mutableStateOf<String?>(null) }
    val d = detail
    val index = remember(d, chapterId) { d?.chapters?.indexOfFirst { it.chapterId == chapterId } ?: -1 }
    if (d == null || index < 0) {
        if (!disabled && d == null && failure == null) LaunchedEffect(id, p) {
            val result = withContext(Dispatchers.IO) { runCatching { p.detail(item) } }
            if (store.provider(item.source) != p) return@LaunchedEffect
            result.onSuccess { detail = it; store.put(it.item); store.readerDetail = p to it }
                .onFailure { failure = it.message ?: "漫画加载失败" }
        }
        Box(Modifier.fillMaxSize().background(IdjThemeColors.bg), contentAlignment = Alignment.Center) {
            val message = if (d != null) "当前章节已不可用" else failure
            if (disabled) EmptyState("该来源已停用", actionText = "重新启用") { IdjApp.instance.plugins.setEnabled(item.source, true) }
            else if (message == null) GlassSpinner() else ErrorState(message) { detail = null; failure = null }
            Box(Modifier.align(Alignment.TopCenter)) { MangaNav(item.title, true, onBack) }
        }
        return
    }
    val ctx = LocalContext.current
    val sp = remember { ctx.getSharedPreferences("idj", android.content.Context.MODE_PRIVATE) }
    var vertical by remember { mutableStateOf(sp.getBoolean("stv.manga.vertical", true)) }
    var pages by remember(p, index) { mutableStateOf<List<String>>(emptyList()) }
    var error by remember(p, index) { mutableStateOf<String?>(null) }
    var attempt by remember(index) { mutableIntStateOf(0) }
    var chrome by remember { mutableStateOf(true) }
    val ratios = remember(index) { HashMap<String, Float>() }
    val chapterPagesCache = remember(id, p) { mutableStateMapOf<String, List<String>>() }
    val warmedPages = remember(id, p) { mutableMapOf<String, coil.request.Disposable>() }
    DisposableEffect(warmedPages) {
        onDispose { warmedPages.values.forEach { it.dispose() } }
    }
    val chapter = d.chapters[index]
    LaunchedEffect(p, index, chapter.chapterId, attempt, disabled) {
        val nearby = (index - 1..index + 1).mapNotNull { d.chapters.getOrNull(it)?.chapterId }
        (chapterPagesCache.keys - nearby.toSet()).forEach { chapterPagesCache.remove(it) }
        val cached = chapterPagesCache[chapter.chapterId]
        if (!cached.isNullOrEmpty() && (attempt == 0 || disabled)) {
            pages = cached
        } else if (disabled) {
            error = "该来源已停用，本章尚未缓存"
        } else {
            error = null
            withContext(Dispatchers.IO) { runCatching { p.pages(d.item, chapter) } }
                .onSuccess {
                    if (it.isEmpty()) error = "当前章节没有可用图片" else {
                        chapterPagesCache[chapter.chapterId] = it
                        pages = it
                    }
                }
                .onFailure { error = it.message ?: "加载失败" }
        }
    }
    LaunchedEffect(current, pages.size, index) {
        if (pages.isNotEmpty()) store.record(d.item, chapter, current.coerceIn(pages.indices), pages.size, deletion)
    }
    val nextChapter = d.chapters.getOrNull(index + 1)?.takeIf { !disabled && pages.isNotEmpty() && pages.size - current <= 6 }
    LaunchedEffect(p, nextChapter?.chapterId) {
        val next = nextChapter ?: return@LaunchedEffect
        if (!chapterPagesCache[next.chapterId].isNullOrEmpty()) return@LaunchedEffect
        val urls = withContext(Dispatchers.IO) { runCatching { p.pages(d.item, next) }.getOrNull() }
        if (!urls.isNullOrEmpty()) chapterPagesCache[next.chapterId] = urls
    }
    val nextPages = nextChapter?.let { chapterPagesCache[it.chapterId] }
    LaunchedEffect(p, current, pages, nextPages, disabled) {
        if (disabled) {
            warmedPages.values.forEach { it.dispose() }
            warmedPages.clear()
            return@LaunchedEffect
        }
        val window = buildSet {
            for (page in current + 1 until minOf(pages.size, current + 7)) add(pages[page])
            addAll(nextPages.orEmpty().take(4))
        }
        (warmedPages.keys - window).forEach { warmedPages.remove(it)?.dispose() }
        val pageSize = mangaPageTargetSize(ctx)
        for (url in window) if (url !in warmedPages) {
            warmedPages[url] = ctx.imageLoader.enqueue(
                ImageRequest.Builder(ctx).data(url).size(pageSize).apply {
                    p.imageHeaders.forEach { (name, value) -> addHeader(name, value) }
                }.build()
            )
        }
    }
    val backdrop = rememberGlassBackdrop(Color.Black)
    val canGlass = android.os.Build.VERSION.SDK_INT >= 33
    val chromeState = remember { MutableTransitionState(true) }
    chromeState.targetState = chrome
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Recorded for the glass bars only while they are on screen, so plain reading never pays for it.
        Box(Modifier.fillMaxSize().then(if (canGlass && (chrome || chromeState.currentState)) Modifier.glassBackdropSource(backdrop) else Modifier)) {
            if (pages.isEmpty()) {
                Column(Modifier.align(Alignment.Center).padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val failure = error
                    if (failure != null) {
                        Text(failure, color = Color.White, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
                        GlassButton(if (disabled) "重新启用" else "重试", tone = ButtonTone.Tinted, colors = mediaColors) {
                            if (disabled) IdjApp.instance.plugins.setEnabled(item.source, true) else { error = null; attempt++ }
                        }
                    } else GlassSpinner(color = Color.White)
                }
            } else if (vertical) {
                val mangaMax = LocalLayoutMetrics.current.mangaMaxWidth
                val list = rememberLazyListState(initialFirstVisibleItemIndex = current.coerceIn(pages.indices))
                LaunchedEffect(list) { snapshotFlow { list.firstVisibleItemIndex }.collect { current = it.coerceAtMost(pages.size - 1) } }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        Modifier.widthIn(max = mangaMax).fillMaxSize().clickable(interactionSource = null, indication = null) { chrome = !chrome },
                        state = list,
                    ) {
                        itemsIndexed(pages, key = { i, u -> "$i$u" }, contentType = { _, _ -> "page" }) { _, u -> PageImage(u, p.imageHeaders, ratios, disabled) }
                        item(key = "end", contentType = "end") { ChapterEnd(d, index) { chapterId = d.chapters[it].chapterId } }
                    }
                }
            } else {
                val pager = rememberPagerState(current.coerceIn(pages.indices)) { pages.size + 1 }
                LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { current = it.coerceAtMost(pages.size - 1) } }
                HorizontalPager(pager, Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { chrome = !chrome }) { i ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { if (i < pages.size) PageImage(pages[i], p.imageHeaders, ratios, disabled) else ChapterEnd(d, index) { chapterId = d.chapters[it].chapterId } }
                }
            }
        }
        AnimatedVisibility(chromeState, Modifier.fillMaxSize(), enter = fadeIn(Motion.fade()), exit = fadeOut(Motion.fade())) {
            Box(Modifier.fillMaxSize()) {
                val glass = if (canGlass) backdrop else null
                Row(Modifier.statusBarsPadding().padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassIconButton(Icons.Filled.KeyboardArrowDown, "关闭", backdrop = glass, size = 44.dp, iconSize = 24.dp, dark = true, onClick = onBack)
                    Column(Modifier.weight(1f).glassSurface(RoundedCornerShape(22.dp), backdrop = glass, dark = true, shadowRadius = 8.dp, veil = mediaColors.textVeil).heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.Center) {
                        Text(d.item.title, color = Color.White, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(chapter.title, color = Color.White.copy(0.7f), fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    GlassIconButton(
                        if (vertical) Icons.Filled.ViewDay else Icons.Filled.ViewCarousel, if (vertical) "切换为左右翻页" else "切换为上下滚动",
                        backdrop = glass, size = 44.dp, iconSize = 22.dp, dark = true,
                    ) { vertical = !vertical; sp.edit().putBoolean("stv.manga.vertical", vertical).apply() }
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                        .padding(bottom = rootBottomInset()).padding(horizontal = 24.dp).widthIn(max = 480.dp).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    com.iduanju.jiebudiao.music.ReaderMusicMiniBar(Modifier.fillMaxWidth())
                    Row(
                        Modifier.fillMaxWidth()
                            .glassSurface(RoundedCornerShape(50), backdrop = glass, dark = true, shadowRadius = 12.dp, veil = mediaColors.textVeil).padding(horizontal = 12.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlainIconButton(Icons.Filled.SkipPrevious, "上一章", tint = Color.White, iconSize = 26.dp, enabled = index > 0) { chapterId = d.chapters[index - 1].chapterId }
                        Text(if (pages.isEmpty()) "" else "${current + 1} / ${pages.size}", color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center, style = Tabular, modifier = Modifier.weight(1f))
                        PlainIconButton(Icons.Filled.SkipNext, "下一章", tint = Color.White, iconSize = 26.dp, enabled = index + 1 < d.chapters.size) { chapterId = d.chapters[index + 1].chapterId }
                    }
                }
            }
        }
    }
}

private val Tabular = TextStyle(fontFeatureSettings = "tnum")

private fun mangaPageTargetSize(ctx: android.content.Context): coil.size.Size {
    val w = ctx.resources.displayMetrics.widthPixels.coerceIn(720, 1800)
    return coil.size.Size(coil.size.Dimension.Pixels(w), coil.size.Dimension.Undefined)
}

/** Full-width page. [ratios] keeps the aspect of pages already seen, so scrolling back never changes their height. */
@Composable
private fun PageImage(url: String, headers: Map<String, String>, ratios: MutableMap<String, Float>, offline: Boolean) {
    val ctx = LocalContext.current
    var retry by remember { mutableIntStateOf(0) }
    var phase by remember(url, retry) { mutableStateOf(PagePhase.Loading) }
    var ratio by remember(url) { mutableStateOf(ratios[url]) }
    val req = remember(url, retry, offline) {
        ImageRequest.Builder(ctx).data(url).size(mangaPageTargetSize(ctx)).apply {
            if (offline) networkCachePolicy(coil.request.CachePolicy.DISABLED)
            headers.forEach { (k, v) -> addHeader(k, v) }
        }.build()
    }
    val known = ratio
    Box(Modifier.fillMaxWidth().then(if (known != null) Modifier.aspectRatio(known) else Modifier.heightIn(min = 420.dp)), contentAlignment = Alignment.Center) {
        AsyncImage(
            req, null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth,
            onSuccess = { s ->
                val size = s.painter.intrinsicSize
                if (size.width > 0f && size.height > 0f) { val r = size.width / size.height; ratios[url] = r; ratio = r }
                phase = PagePhase.Shown
            },
            onError = { phase = PagePhase.Failed },
        )
        when (phase) {
            PagePhase.Loading -> GlassSpinner(color = Color.White)
            PagePhase.Failed -> if (offline) Text("来源已停用，本页尚未缓存", color = Color.White)
                else Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { retry++ }, contentAlignment = Alignment.Center) { Text("加载失败，点我重试", color = Color.White.copy(0.6f), fontSize = 14.sp) }
            PagePhase.Shown -> {}
        }
    }
}

private enum class PagePhase { Loading, Shown, Failed }

@Composable
private fun ChapterEnd(d: MangaDetail, index: Int, go: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().heightIn(min = 240.dp).padding(horizontal = 32.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        Text("本章完", color = Color.White.copy(0.7f), fontSize = 15.sp)
        if (index + 1 < d.chapters.size) GlassButton("下一章：" + d.chapters[index + 1].title, colors = mediaColors) { go(index + 1) }
        else Text("已是最新一章", color = Color.White.copy(0.5f), fontSize = 12.sp)
    }
}
