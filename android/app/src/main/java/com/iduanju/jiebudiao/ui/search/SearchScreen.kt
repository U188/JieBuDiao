package com.iduanju.jiebudiao.ui.search

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Movie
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.iduanju.jiebudiao.ui.home.HomeSearchJump
import com.iduanju.jiebudiao.ui.home.HomeTypeGroup
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SearchScreen(
    onOpenDetail: (String) -> Unit,
    initialQuery: String = "",
    initialSource: String = "",
    onBack: (() -> Unit)? = null,
) {
    val c = IdjThemeColors
    val metrics = LocalLayoutMetrics.current
    val ia = IdjApp.instance
    val lib = ia.library
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    val vm: SearchState = viewModel()
    val scope = vm.viewModelScope
    var query by vm.query
    var submitted by vm.submitted
    var hot by remember { mutableStateOf(HotCache.hot) }
    var hotErr by remember { mutableStateOf<String?>(null) }
    var seed by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf(false) }

    val items = vm.items
    var cursor by vm.cursor
    var hasMore by vm.hasMore
    var loading by vm.loading
    var err by vm.err
    var verify by vm.verify
    var searchGen by vm.gen

    var source by vm.source
    val sources by remember { derivedStateOf {
        val adult = ia.cms.adultUnlocked
        val st = ia.settings
        val folder = st.homeFolders.firstOrNull { source == "folder:${it.id}" && (!it.locked || it.id in st.unlockedFolderIds) }
        ia.plugins.visible(adult).filter {
            it.type == "video" || it.type == "shortdrama" ||
                (it.type == "live" && (source == "plugin:${it.id}" || source == "folder:type:live" || folder?.sourceKeys?.contains("plugin:${it.id}") == true))
        }
            .map { "plugin:" + it.id to st.displayLabel("plugin:" + it.id, it.name) } +
            if (st.enableCMS) ia.cms.visibleSites.map { "cms:" + it.key to st.displayLabel("cms:" + it.key, it.name) } else emptyList()
    } }

    var groupSameTitle by vm.groupSameTitle
    var showSourcePicker by remember { mutableStateOf(false) }
    var scopeMenuOpen by remember { mutableStateOf(false) }
    var pickedGroup by remember { mutableStateOf<SearchResultGrouper.Group?>(null) }
    val sourceLabelById = remember(sources) { sources.toMap() }
    LaunchedEffect(Unit) {
        val scope = HomeSearchJump.scope
        HomeSearchJump.scope = null
        if (scope != null) {
            source = scope
        } else if (source.isEmpty() && initialSource.isEmpty() && sources.size > 1) {
            source = "__all__"
        }
    }
    var pageNo by vm.pageNo
    val currentSourceLabel = when {
        source == "__all__" -> "全站并发"
        source.startsWith("folder:") -> {
            val fid = source.removePrefix("folder:")
            if (fid.startsWith("type:")) {
                val label = HomeTypeGroup.ofType(fid.removePrefix("type:"))?.label ?: "分组"
                "「${label}」大类"
            } else {
                ia.settings.homeFolders.firstOrNull { it.id == fid }?.let { "「${it.name}」组内" } ?: "分组片源"
            }
        }
        else -> sources.firstOrNull { it.first == source }?.second ?: sources.firstOrNull()?.second ?: "片源"
    }

    // 搜索范围下拉数据：内置分类 / 文件夹 / 指定片源；token 与 loadMore 的 folder:type:* / folder:<id> 语义一致
    val scopeSections: List<SearchScopeSection> = if (sources.isEmpty()) emptyList() else {
        val srcKeys = sources.map { it.first }.toSet()
        val validFolders = ia.settings.homeFolders.filter {
            (!it.locked || it.id in ia.settings.unlockedFolderIds) && it.sourceKeys.any { k -> k in srcKeys }
        }
        val visiblePlugins = ia.plugins.visible(ia.cms.adultUnlocked)
        buildList {
            add(SearchScopeSection("内置分类", buildList {
                add(SearchScopeEntry("__all__", Icons.Rounded.Layers, "全站并发", sources.size, selected = source == "__all__"))
                listOf(
                    HomeTypeGroup.SHORTDRAMA to Icons.Outlined.Bolt,
                    HomeTypeGroup.VIDEO to Icons.Outlined.Movie,
                    HomeTypeGroup.LIVE to Icons.Outlined.LiveTv,
                ).forEach { (group, icon) ->
                    val n = visiblePlugins.count { it.type == group.type }
                    if (n > 0) {
                        val token = "folder:type:${group.type}"
                        add(SearchScopeEntry(token, icon, group.label, n, selected = source == token))
                    }
                }
            }))
            if (validFolders.isNotEmpty()) {
                add(SearchScopeSection("文件夹", validFolders.map { f ->
                    val token = "folder:${f.id}"
                    SearchScopeEntry(token, Icons.Outlined.Folder, f.name, sources.count { it.first in f.sourceKeys }, selected = source == token)
                }))
            }
            add(SearchScopeSection("指定片源", listOf(
                // 当前正处在某个具体片源（plugin:/cms:）时，该行显示选中绿勾；再次点击仍打开选择器换源
                SearchScopeEntry("__picker__", Icons.Outlined.Apps, "指定片源", sources.size,
                    opensPicker = true, selected = sources.any { it.first == source }),
            )))
        }
    }

    val atMentionCandidates = remember(query, sources) {
        val trimmed = query.trimStart()
        if (trimmed.startsWith("@") && !trimmed.contains(" ")) {
            val kw = trimmed.drop(1)
            sources.filter { (id, name) -> AndroidPinyinMatcher.matches(name, id, kw) }.take(6)
        } else emptyList()
    }
    var liveSuggestions by remember { mutableStateOf<List<HGSeries>>(emptyList()) }

    LaunchedEffect(query, source, submitted) {
        val q = query.trim()
        if (q.isEmpty() || submitted.isNotEmpty() || !source.startsWith("plugin:")) {
            liveSuggestions = emptyList()
            return@LaunchedEffect
        }
        val pid = source.removePrefix("plugin:")
        if (!ia.plugins.hasCapability(pid, "suggestions")) {
            liveSuggestions = emptyList()
            return@LaunchedEffect
        }
        delay(220)
        liveSuggestions = withContext(Dispatchers.IO) {
            runCatching { ia.plugins.video(pid).suggestions(q, 10) }.getOrDefault(emptyList())
        }
    }

    suspend fun loadHot() {
        hotErr = null
        val candidates = ia.plugins.videoPlugins(ia.cms.adultUnlocked)
        val firstPlugin = candidates.firstOrNull { !it.adult && ia.plugins.hasCapability(it.id, "peopleRank") }
            ?: candidates.firstOrNull { !it.adult }
            ?: candidates.firstOrNull()
        if (firstPlugin == null) {
            hot = emptyList()
            HotCache.hot = emptyList()
            return
        }
        try {
            hot = withContext(Dispatchers.IO) {
                val prov = ia.plugins.video(firstPlugin.id)
                val first = if (prov.categories.isEmpty()) prov.list("", 1) else null
                val hotCat = prov.categories.firstOrNull { it.id.contains("hot_search") }
                    ?: prov.categories.firstOrNull { it.isRank }
                if (hotCat != null) {
                    val p1 = prov.listBoard(hotCat.id, page = 1)
                    val out = p1.items.toMutableList()
                    if (out.size < 23 && p1.hasMore) {
                        runCatching {
                            prov.listBoard(hotCat.id, page = 2, offset = p1.nextOffset, sessionId = p1.sessionId, seenIds = out.map { it.seriesId })
                        }.getOrNull()?.let { p2 ->
                            val seen = out.mapTo(HashSet()) { it.seriesId }
                            out.addAll(p2.items.filter { seen.add(it.seriesId) })
                        }
                    }
                    out.take(23)
                } else {
                    (first ?: prov.list("", 1)).items.take(23)
                }
            }
            HotCache.hot = hot
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            hotErr = e.message ?: "加载失败"
        }
    }
    val uiScope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        if (initialQuery.isBlank() && !vm.started) {
            vm.started = true
            delay(80)
            runCatching { focusRequester.requestFocus(); keyboard?.show() }
        }
        if (hot.isEmpty()) loadHot()
    }

    fun loadMore(reset: Boolean) {
        if (loading && !reset) return
        val q = submitted
        if (q.isEmpty()) return
        val myGen = if (reset) ++searchGen else searchGen
        loading = true
        err = null
        verify = null
        scope.launch {
            try {
                if (reset) pageNo = 1
                val reqPage = pageNo
                val resolvedSrc = when {
                    source == "__all__" || source.startsWith("folder:") -> source
                    sources.any { it.first == source } -> source
                    initialSource.isNotEmpty() && sources.any { it.first == initialSource } -> initialSource
                    sources.size > 1 -> "__all__"
                    else -> sources.firstOrNull()?.first.orEmpty()
                }
                if (resolvedSrc.isEmpty()) {
                    if (myGen == searchGen) { loading = false; hasMore = false }
                    return@launch
                }
                if (source != resolvedSrc) source = resolvedSrc
                val src = resolvedSrc
                val p = withContext(Dispatchers.IO) {
                    suspend fun searchSingle(targetId: String): com.iduanju.jiebudiao.core.hongguo.HGPage = when {
                        targetId == "hongguo" -> ia.hongguo.search(q, cursor = if (reset) null else cursor)
                        targetId == "huangguo" -> com.iduanju.jiebudiao.core.hongguo.HGPage(ia.huangguo.search(q), false)
                        targetId.startsWith("cms:") -> ia.cms.site(targetId.removePrefix("cms:"))?.let {
                            com.iduanju.jiebudiao.core.cms.MacCMS.search(it, q, reqPage)
                        } ?: com.iduanju.jiebudiao.core.hongguo.HGPage(emptyList(), false)
                        else -> try {
                            ia.plugins.video(targetId.removePrefix("plugin:")).search(q, reqPage, if (reset && src != "__all__" && !src.startsWith("folder:")) null else cursor)
                        } catch (e: com.iduanju.jiebudiao.core.plugin.PluginException) {
                            throw Exception(e.friendly)
                        }
                    }

                    if (src == "__all__" || src.startsWith("folder:")) {
                        val targets: List<String> = if (src.startsWith("folder:")) {
                            val fid = src.removePrefix("folder:")
                            if (fid.startsWith("type:")) {
                                val t = fid.removePrefix("type:")
                                ia.plugins.visible(ia.cms.adultUnlocked).filter { it.type == t }.map { "plugin:" + it.id }
                            } else {
                                val folder = ia.settings.homeFolders.firstOrNull { it.id == fid }
                                if (folder?.locked == true && fid !in ia.settings.unlockedFolderIds) emptyList()
                                else {
                                    val fKeys = folder?.sourceKeys?.toSet().orEmpty()
                                    sources.map { it.first }.filter { it in fKeys }
                                }
                            }
                        } else {
                            val pinned = ia.settings.pinnedSearchSources.toSet()
                            sources.map { it.first }.sortedByDescending { it in pinned }.take(8)
                        }
                        val pagesList = kotlinx.coroutines.coroutineScope {
                            targets.map { tid -> async { tid to runCatching { searchSingle(tid) }.getOrNull() } }.awaitAll()
                        }.filter { it.second != null }
                        val merged = ArrayList<HGSeries>()
                        val seenIds = HashSet<String>()
                        val srcPairs = ArrayList<Pair<String, String>>()
                        var anyMore = false
                        for ((tid, pg) in pagesList) {
                            if (pg == null) continue
                            if (pg.hasMore && pg.items.isNotEmpty()) anyMore = true
                            for (it in pg.items) if (seenIds.add(it.seriesId)) {
                                merged += it
                                srcPairs += it.seriesId to tid
                            }
                        }
                        val ranked = SearchResultGrouper.rankByQuery(merged, q)
                        Triple(com.iduanju.jiebudiao.core.hongguo.HGPage(ranked, anyMore && ranked.isNotEmpty()), srcPairs, src)
                    } else {
                        val single = searchSingle(src)
                        val rankedItems = if (reset) SearchResultGrouper.rankByQuery(single.items, q) else single.items
                        Triple(single.copy(items = rankedItems), rankedItems.map { it.seriesId to src }, src)
                    }
                }
                if (myGen != searchGen) return@launch
                val (pageData, srcPairs, _) = p
                pageNo = reqPage + 1
                if (reset) {
                    items.clear()
                    vm.itemSources.clear()
                }
                for ((sid, tid) in srcPairs) vm.itemSources[sid] = tid
                val seen = items.mapTo(HashSet()) { it.seriesId }
                items.addAll(pageData.items.filter { seen.add(it.seriesId) })
                cursor = pageData.nextCursor
                hasMore = pageData.hasMore && pageData.items.isNotEmpty()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: com.iduanju.jiebudiao.core.util.VerificationRequiredException) {
                if (myGen == searchGen) { verify = e; err = "需要验证" }
            } catch (e: Exception) {
                if (myGen == searchGen) err = e.message ?: "搜索失败"
            } finally {
                if (myGen == searchGen) loading = false
            }
        }
    }

    LaunchedEffect(sources, initialSource) {
        // folder:type:<group>（短剧/直播等大类）也是合法范围：只要该类型仍有可见插件，不能因 sources 变化被重置
        val typeGroupOk = source.startsWith("folder:type:") &&
            HomeTypeGroup.ofType(source.removePrefix("folder:").removePrefix("type:"))
                ?.let { g -> ia.plugins.visible(ia.cms.adultUnlocked).any { it.type == g.type } } == true
        val validSpecial = source == "__all__" ||
            (source.startsWith("folder:") && (typeGroupOk || ia.settings.homeFolders.any { "folder:${it.id}" == source }))
        if (sources.isNotEmpty() && !validSpecial && sources.none { it.first == source }) {
            source = initialSource.takeIf { s -> s.isNotEmpty() && sources.any { it.first == s } }
                ?: if (sources.size > 1) "__all__" else sources.first().first
            cursor = null
            items.clear()
            if (submitted.isNotEmpty()) loadMore(true)
        }
        if (hot.isEmpty() && sources.isNotEmpty()) loadHot()
    }

    fun submit(q0: String = query) {
        var q = q0.trim()
        if (q.isEmpty()) return
        if (q.startsWith("@") && q.contains(" ")) {
            val sp = q.indexOf(' ')
            val tok = q.substring(1, sp).trim()
            val rest = q.substring(sp + 1).trim()
            if (tok.isNotEmpty() && rest.isNotEmpty()) {
                val matched = sources.firstOrNull { (id, name) -> AndroidPinyinMatcher.matches(name, id, tok) }
                if (matched != null) {
                    source = matched.first
                    q = rest
                }
            }
        }
        val validSpecial = source == "__all__" || source.startsWith("folder:")
        if (source.isEmpty() || (!validSpecial && sources.none { it.first == source })) {
            source = initialSource.takeIf { s -> s.isNotEmpty() && sources.any { it.first == s } }
                ?: if (sources.size > 1) "__all__" else sources.firstOrNull()?.first.orEmpty()
        }
        focusManager.clearFocus()
        keyboard?.hide()
        query = q
        lib.addSearch(q)
        submitted = q
        cursor = null
        items.clear()
        vm.grid.requestScrollToItem(0)
        loadMore(true)
    }

    fun clearQuery() {
        searchGen++
        loading = false
        query = ""
        submitted = ""
        cursor = null
        err = null
        verify = null
        items.clear()
    }

    LaunchedEffect(initialQuery, initialSource, sources) {
        val q = initialQuery.trim()
        if (q.isNotBlank() && !vm.started && sources.isNotEmpty()) {
            vm.started = true
            if (initialSource.isNotEmpty() && sources.any { it.first == initialSource }) {
                source = initialSource
            } else if (source.isEmpty() || sources.none { it.first == source }) {
                source = sources.first().first
            }
            submit(q)
        }
    }

    BackHandler(enabled = submitted.isNotEmpty()) {
        clearQuery()
    }
    // 范围下拉打开时，系统返回先收起下拉（后注册的 enabled BackHandler 优先）
    BackHandler(enabled = scopeMenuOpen) { scopeMenuOpen = false }

    val bgColor = c.bg
    val reduceMotion = LocalReduceMotion.current
    val searchBackdrop = rememberGlassBackdrop(bgColor)
    val cancelRevealed = remember { MutableTransitionState(false).apply { targetState = true } }
    LaunchedEffect(Unit) {
        if (initialQuery.isEmpty() && submitted.isEmpty()) {
            kotlinx.coroutines.delay(if (reduceMotion) 40L else 120L)
            runCatching {
                focusRequester.requestFocus()
                keyboard?.show()
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
        }
    }
    val density = LocalDensity.current
    var topBarH by remember { mutableStateOf(58.dp) }
    // The keyboard is handled by imePadding (layout phase); reading its inset here would recompose every frame.
    val bottomPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp
    val cols = metrics.posterCols
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val openFromList: (String) -> Unit = { sid ->
        focusManager.clearFocus()
        keyboard?.hide()
        onOpenDetail(sid)
    }

    Box(Modifier.fillMaxSize().background(c.bg).statusBarsPadding()) {
        // Content layer recorded into backdrop for floating Liquid Glass header
        Box(Modifier.fillMaxSize().glassBackdropSource(searchBackdrop, bgColor).imePadding()) {
            when {
                sources.isEmpty() -> {
                    val go = com.iduanju.jiebudiao.ui.LocalNavigate.current
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = topBarH + 12.dp, bottom = bottomPad),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (query.isBlank() && lib.searchHistory.isNotEmpty()) item("search_history") {
                            com.iduanju.jiebudiao.ui.components.SearchHistorySection(lib.searchHistory.toList(), "drama",
                                onPick = { submit(it) }, onRemove = lib::removeSearch, onClear = lib::clearSearch)
                        }
                        item("missing_sources") {
                            EmptyState("暂未安装片源插件", note = "请先前往「我的 → 插件」安装视频或短剧插件后再进行搜索。", icon = Icons.Filled.Search)
                        }
                        item("manage_sources") {
                            GlassButton("前往插件管理") { go("plugins") }
                        }
                    }
                }
                submitted.isNotEmpty() -> {
                    SearchResultsContent(
                        vm = vm,
                        items = items,
                        source = source,
                        groupSameTitle = groupSameTitle,
                        pinnedSet = ia.settings.pinnedSearchSources.toSet(),
                        submitted = submitted,
                        cols = cols,
                        topBarH = topBarH,
                        bottomPad = bottomPad,
                        full = full,
                        sourceLabelById = sourceLabelById,
                        hasMore = hasMore,
                        loading = loading,
                        err = err,
                        verify = verify,
                        onLoadMore = { loadMore(it) },
                        onToggleGroupSameTitle = { groupSameTitle = !groupSameTitle },
                        onPickGroup = { g ->
                            if (g.sourceCount > 1) {
                                pickedGroup = g
                            } else {
                                com.iduanju.jiebudiao.data.Catalog.rememberPreview(g.primary.seriesId, g.primary.title, g.primary.cover)
                                openFromList(g.primary.seriesId)
                            }
                        },
                        onOpenDetail = openFromList,
                        sourceCount = sources.size,
                    )
                }

                else -> {
                    val typing = query.isNotBlank()
                    val historySnapshot = lib.searchHistory.toList()
                    Crossfade(targetState = typing, animationSpec = Motion.fade(), label = "searchLandingOrSuggest") { isTyping ->
                        if (isTyping) {
                            SearchSuggestionsList(
                                query = query.trim(),
                                sourceLabel = currentSourceLabel,
                                history = historySnapshot,
                                liveSuggestions = liveSuggestions,
                                hot = hot,
                                topPadding = topBarH,
                                bottomPadding = bottomPad,
                                onSubmit = { submit(it) },
                                onFill = { query = it },
                                onOpenDetail = { id -> lib.addSearch(query); openFromList(id) },
                            )
                        } else {
                            SearchLandingContent(
                                history = historySnapshot,
                                editing = editing,
                                onEditToggle = { editing = it },
                                onClearHistory = { lib.clearSearch(); editing = false },
                                onRemoveHistory = {
                                    lib.removeSearch(it)
                                    if (lib.searchHistory.isEmpty()) editing = false
                                },
                                hot = hot,
                                hotErr = hotErr,
                                seed = seed,
                                onRefreshSeed = { seed++ },
                                onRetryHot = { uiScope.launch { loadHot() } },
                                topPadding = topBarH,
                                bottomPadding = bottomPad,
                                onPick = { submit(it) },
                                onOpenDetail = openFromList,
                            )
                        }
                    }
                }
            }
        }

        // Subtle gradient scrim beneath floating header
        Box(
            Modifier
                .fillMaxWidth()
                .height(topBarH + 14.dp)
                .background(remember(c.bg) {
                    Brush.verticalGradient(
                        0f to c.bg.copy(alpha = 0.96f),
                        0.72f to c.bg.copy(alpha = 0.80f),
                        1f to c.bg.copy(alpha = 0f),
                    )
                }),
        )

        // 范围下拉打开时：下拉本体是 Popup 独立窗口；这层透明拦截浮层外的点击并收起
        if (scopeMenuOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(remember { MutableInteractionSource() }, indication = null) { scopeMenuOpen = false }
            )
        }

        // Unified Top Header: Search Input Capsule + Scope Dropdown (strip replaced by in-capsule scope button)
        Column(
            Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {}
                .onSizeChanged { topBarH = with(density) { it.height.toDp() } },
        ) {
            SearchTopBarRow(
                cancelRevealed = cancelRevealed,
                reduceMotion = reduceMotion,
                backdrop = searchBackdrop,
                focusRequester = focusRequester,
                query = query,
                sourceCount = sources.size,
                currentSourceLabel = currentSourceLabel,
                scopeOpen = scopeMenuOpen,
                scopeSections = scopeSections,
                onScopeToggle = { scopeMenuOpen = !scopeMenuOpen },
                onScopePick = { entry ->
                    scopeMenuOpen = false
                    if (entry.opensPicker) {
                        showSourcePicker = true
                    } else if (!entry.selected) {
                        source = entry.token; cursor = null; items.clear()
                        if (submitted.isNotEmpty()) loadMore(true) else if (query.isNotBlank()) submit(query)
                    }
                },
                onQueryChange = { it -> query = it; if (it.isEmpty() && submitted.isNotEmpty()) clearQuery() },
                onClearQuery = { clearQuery() },
                onSubmit = { submit() },
            )

            SearchAtMentionRow(atMentionCandidates) { id -> source = id; query = "" }

            if (showSourcePicker) {
                SearchSourcePickerDialog(
                    sources = sources,
                    selectedSource = source,
                    isStarred = { ia.settings.isPinnedSearch(it) },
                    onToggleStarred = { ia.settings.togglePinnedSearch(it) },
                    onSelect = { id ->
                        source = id; showSourcePicker = false; cursor = null; items.clear()
                        if (submitted.isNotEmpty()) loadMore(true) else if (query.isNotBlank()) submit(query)
                    },
                    onDismiss = { showSourcePicker = false },
                )
            }
            val activeGroup = pickedGroup
            if (activeGroup != null) {
                SearchGroupDialog(
                    group = activeGroup,
                    itemSources = vm.itemSources,
                    sourceLabelById = sourceLabelById,
                    onOpenItem = openFromList,
                    onDismiss = { pickedGroup = null },
                )
            }
        }
    }
}
