package com.iduanju.jiebudiao.music

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.data.SearchHistoryStore
import com.iduanju.jiebudiao.ui.ExpandDockAtTop
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.WallpaperPageColors
import com.iduanju.jiebudiao.ui.theme.homeBackground
import com.iduanju.jiebudiao.ui.theme.wallHeaderInk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.LocalDate

internal enum class MusicDestination(val label: String) {
    Discover("发现"), Library("我的曲库"), Search("搜索"), Settings("音乐设置");

    val usesCatalog get() = this == Discover || this == Search
}

@Composable
internal fun MusicHomePage(vm: MusicHomeViewModel, onSearchBack: (() -> Unit)? = null) {
    val searchOnly = onSearchBack != null
    val destination = if (searchOnly) MusicDestination.Search else vm.destination
    val store = IdjApp.instance.musicStore
    LaunchedEffect(store) {
        store.prepareNasIndex()
        store.prepareLibrary()
    }
    val go = LocalNavigate.current
    IdjApp.instance.rememberMusicFreePlugins() ?: return GlassLoadingBar()
    val sources by remember { derivedStateOf { musicCatalogs(IdjApp.instance) } }
    val source = sources.selectedCatalog(store.catalogId)
    val session = remember(source) { vm.sessionFor(source) }
    val focus = LocalFocusManager.current
    val personalPages = rememberSaveableStateHolder()
    val catalogPages = key(sources) { rememberSaveableStateHolder() }
    val pad = LocalLayoutMetrics.current.editorialPadding
    val bottom = rootBottomInset()

    BackHandler(enabled = !searchOnly && destination != MusicDestination.Discover && !IdjApp.instance.audioOverlayOpen) {
        vm.backFromTab()
    }
    LaunchedEffect(destination) { focus.clearFocus() }
    LaunchedEffect(sources) { vm.pruneSources(sources) }
    LaunchedEffect(session, destination) {
        if (destination.usesCatalog && source != null) store.selectCatalog(source.id)
    }
    if (destination == MusicDestination.Library) {
        LaunchedEffect(store.loginFingerprint) {
            vm.loadLibrary(store)
        }
    }
    fun openPlaylist(playlist: MusicPlaylist) {
        MusicProviderHub.rememberPlaylist(playlist)
        go(MusicRoutes.playlist(playlist.id))
    }

    Box(Modifier.fillMaxSize().homeBackground(IdjThemeColors.bg).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        val reduced = LocalReduceMotion.current
        AnimatedContent(destination, transitionSpec = {
            val direction = targetState.compareTo(initialState)
            Motion.tabEnter(direction, reduced) togetherWith Motion.tabExit(direction, reduced)
        }, label = "musicPage") { tab ->
            val masthead: @Composable () -> Unit = {
                val discovery = tab == MusicDestination.Discover
                val height = if (!discovery) 60.dp else if (LocalLayoutMetrics.current.heightDp <= 660) 48.dp else 56.dp
                Row(Modifier.fillMaxWidth().padding(top = if (discovery) 8.dp else 0.dp).heightIn(min = height), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tab.label, Modifier.weight(1f).semantics { heading() }, color = IdjThemeColors.text.wallHeaderInk(),
                        style = MusicType.page)
                    if (discovery) {
                        DiscoverSourcePicker(sources, session, store::selectCatalog,
                            onManage = { go(MusicRoutes.ACCOUNTS) },
                            onRefresh = { session.refreshIfNeeded(force = true) })
                    }
                }
            }
            val pages = if (tab.usesCatalog) catalogPages else personalPages
            val pageKey = if (tab.usesCatalog) "${tab.name}:${source?.id}" else tab.name
            pages.SaveableStateProvider(pageKey) {
                val listState = rememberLazyListState()
                val activePage = tab == destination
                if (activePage) {
                    ExpandDockAtTop(listState)
                    if (!searchOnly && vm.reselect) {
                        LaunchedEffect(listState) {
                            try {
                                focus.clearFocus()
                                if (reduced || listState.layoutInfo.totalItemsCount == 0 || tab == MusicDestination.Settings) {
                                    listState.requestScrollToItem(0)
                                } else listState.animateScrollToItem(0)
                            } finally {
                                if (vm.destination == tab) vm.reselect = false
                            }
                        }
                    }
                }
                Box(Modifier.widthIn(max = 1120.dp + pad * 2).fillMaxSize().musicM2Scroll(listState, activePage),
                    contentAlignment = Alignment.TopCenter) {
                    WallpaperPageColors(tab != MusicDestination.Discover) {
                        when (tab) {
                            MusicDestination.Search -> MusicM3SearchTab(listState, pad, bottom, session, sources,
                                vm.searchHistory, vm.searchPage, store::selectCatalog, ::openPlaylist, onSearchBack)
                            MusicDestination.Discover -> DiscoverTab(listState, bottom, masthead, session,
                                isCurrent = { vm.destination == MusicDestination.Discover },
                                onOpenCharts = { go("music/charts?src=${Uri.encode(source?.id)}") },
                                onOpenDaily = { go("music/daily?src=${Uri.encode(source?.id)}") },
                                onOpenPlaylists = { go("music/recommendations?src=${Uri.encode(source?.id)}") },
                                onOpenPlaylist = ::openPlaylist,
                                onOpenChart = { chart ->
                                    MusicProviderHub.rememberChart(chart)
                                    go(MusicRoutes.chart(chart.id))
                                })
                            MusicDestination.Library -> MusicM4LibraryTab(listState, pad, bottom, vm.libraryPage, sources,
                                store::saveLibraryFavorites, { vm.select(MusicDestination.Discover) }, ::openPlaylist)
                            MusicDestination.Settings -> key(vm.settingsRoot) { MusicSettingsTab(listState, pad, bottom, sources, masthead) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MusicCollectionScreen(vm: MusicHomeViewModel, chartSource: String?, onBack: () -> Unit) {
    val go = LocalNavigate.current
    if (chartSource != null) {
        MusicM1ChartsScreen(vm, chartSource, vm.chartsPages, onBack, onOpenChart = { chart ->
            MusicProviderHub.rememberChart(chart)
            go(MusicRoutes.chart(chart.id))
        }, onOpenPlugins = { go("plugins") })
    } else {
        ArchiveTab(emptyList(), vm.archiveIndex, onBack = onBack) { vm.archiveIndex = it }
    }
}

internal class MusicHomeViewModel(private val state: androidx.lifecycle.SavedStateHandle) : androidx.lifecycle.ViewModel() {
    var destination by mutableStateOf(state.get<MusicDestination>("destination") ?: MusicDestination.Discover)
        private set
    var archiveIndex by mutableIntStateOf(0)
    var reselect by mutableStateOf(false)
    var settingsRoot by mutableIntStateOf(0)
        private set
    val searchHistory by lazy { SearchHistoryStore(IdjApp.instance, "music") }
    val dailyPages = MusicM1DailyState()
    val recommendationPages = MusicM1RecommendationsState()
    val chartsPages = MusicM1ChartsState()
    val searchPage = MusicM3SearchState()
    val libraryPage = MusicM4LibraryState()

    fun select(target: MusicDestination) {
        reselect = target == destination
        if (reselect) {
            if (target == MusicDestination.Settings) settingsRoot++
            return
        }
        if (target == MusicDestination.Settings) state["settingsOrigin"] = destination
        destination = target
        state["destination"] = target
    }

    fun backFromTab() {
        val origin = if (destination == MusicDestination.Settings) state.get<MusicDestination>("settingsOrigin") else null
        select(origin ?: MusicDestination.Discover)
    }

    private var current: MusicCatalogSession? = null
    private val recent = LinkedHashMap<MusicCatalogSource, MusicCatalogSession>()
    private var libraryAccount: String? = null
    private var libraryCheckedAt = 0L

    fun loadLibrary(store: MusicStore) {
        val account = store.loginFingerprint
        if (account.isEmpty() || store.cloudPlaylists.isNotEmpty() || store.syncingCloudPlaylists) return
        val now = System.nanoTime()
        if (account == libraryAccount && now - libraryCheckedAt < 60_000_000_000L) return
        libraryAccount = account
        libraryCheckedAt = now
        viewModelScope.launch { store.syncCloudPlaylists() }
    }

    fun pruneSources(sources: List<MusicCatalogSource>) {
        recent.keys.removeAll { it !in sources }
        searchPage.updateSources(sources)
    }

    fun dailyFor(source: MusicCatalogSource, date: LocalDate): MusicProviderHub.DailyRecResult? =
        current?.takeIf { it.source == source && it.dailyDate == date }?.daily

    fun chartsFor(chart: MusicChart): List<MusicChart> =
        current?.takeIf { it.source?.id == chart.pluginId }?.charts.orEmpty()

    fun sessionFor(source: MusicCatalogSource?): MusicCatalogSession {
        current?.let { previous ->
            if (previous.source == source) return previous
            previous.cancel()
            previous.source?.let { recent[it] = previous }
        }
        val session = source?.let { recent.remove(it) } ?: MusicCatalogSession(source, viewModelScope)
        recent.keys.removeAll { it.id == source?.id }
        if (recent.size > 3) recent.remove(recent.keys.first())
        current = session
        return session
    }
}

internal enum class CatalogSection(val label: String) {
    Daily("每日推荐"), Charts("榜单"), Playlists("推荐歌单"), Radio("听歌雷达"),
}

internal class MusicCatalogSession(val source: MusicCatalogSource?, private val scope: CoroutineScope) {
    val search = MusicSearchController(scope,
        { term, page -> source?.searchPage(term, page) ?: MusicPage() },
        { term, page -> source?.searchPlaylists(term, page) ?: MusicPage() })
    var charts by mutableStateOf<List<MusicChart>>(emptyList())
        private set
    private var remainingCharts by mutableStateOf<String?>(null)
    val hasMoreCharts get() = remainingCharts != null
    var moreChartsFailed by mutableStateOf(false)
        private set
    var daily by mutableStateOf<MusicProviderHub.DailyRecResult?>(null)
        private set
    var dailyDate by mutableStateOf<LocalDate?>(null)
        private set
    val recommendations = MusicPager(MusicPlaylist::id)
    var playlistBatch by mutableIntStateOf(0)
        private set
    private var playlistJob: Job? = null
    var fm by mutableStateOf<MusicProviderHub.PersonalFMResult?>(null)
        private set
    private val jobs = mutableStateMapOf<CatalogSection, Job>()
    private val refreshingSections = mutableStateSetOf<CatalogSection>()
    val loading get() = jobs.isNotEmpty()
    val refreshing get() = refreshingSections.isNotEmpty()
    fun loading(section: CatalogSection) = section in jobs
    fun refreshing(section: CatalogSection) = section in refreshingSections
    private val nextRefresh = mutableMapOf<CatalogSection, Long>()
    var failures by mutableStateOf(emptySet<CatalogSection>())
        private set

    fun cancel() {
        val previous = jobs.values.toList()
        jobs.clear()
        refreshingSections.clear()
        previous.forEach { it.cancel() }
        playlistJob?.cancel()
        playlistJob = null
        recommendations.cancelLoad()
        search.cancel()
    }

    fun nextPlaylists(replace: Boolean = false) {
        val catalog = source ?: return
        if (loading(CatalogSection.Playlists) || recommendations.loading || !recommendations.hasMore) return
        playlistJob = scope.launch {
            val loaded = recommendations.load(replace = replace, fetch = catalog::playlists)
            if (loaded) failures = failures - CatalogSection.Playlists
            if (replace) when {
                loaded -> playlistBatch++
                recommendations.failed -> GlassToast.show("换批失败，已保留原歌单")
                else -> GlassToast.show("已经到底了")
            }
        }
    }

    fun nextCharts() {
        if (hasMoreCharts) refreshIfNeeded(only = CatalogSection.Charts, appendCharts = true)
    }

    private suspend fun loadCharts(catalog: MusicCatalogSource, append: Boolean) {
        var cursor = if (append) remainingCharts else null
        val existing = if (append) charts else emptyList()
        while (true) {
            val batch = catalog.chartBatch(cursor)
            cursor = batch.remaining
            val updated = (existing + batch.items.filter { it.tracks.isNotEmpty() }).distinctBy { it.id }
            if (updated.size > existing.size || cursor == null) {
                charts = updated
                remainingCharts = cursor
                moreChartsFailed = false
                return
            }
        }
    }

    fun refreshIfNeeded(force: Boolean = false, only: CatalogSection? = null, appendCharts: Boolean = false) {
        val catalog = source ?: return
        if (catalog.isNas) return
        val now = System.nanoTime()
        val today = LocalDate.now()
        val sections = when {
            only != null -> listOf(only)
            catalog.isMusicFree -> listOf(CatalogSection.Playlists, CatalogSection.Charts)
            else -> CatalogSection.entries
        }
        for (section in sections) {
            if (section in jobs || (section == CatalogSection.Playlists && recommendations.loading)) continue
            val changedDay = section == CatalogSection.Daily && dailyDate != null && dailyDate != today
            if (!appendCharts && !force && !changedDay && (nextRefresh[section] ?: now) > now) continue
            val request = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    when (section) {
                        CatalogSection.Daily -> {
                            daily = catalog.daily()
                            dailyDate = today
                        }
                        CatalogSection.Charts -> loadCharts(catalog, appendCharts)
                        CatalogSection.Playlists -> {
                            if (recommendations.load(refresh = true, fetch = catalog::playlists)) playlistBatch++
                        }
                        CatalogSection.Radio -> fm = catalog.fm()
                    }
                    if (!appendCharts) {
                        failures = if (section == CatalogSection.Playlists && recommendations.failed) failures + section
                            else failures - section
                    }
                } catch (failure: CancellationException) {
                    throw failure
                } catch (_: Exception) {
                    ensureActive()
                    if (appendCharts) {
                        moreChartsFailed = true
                        return@launch
                    }
                    failures = failures + section
                } finally {
                    if (jobs[section] === coroutineContext[Job]) {
                        jobs.remove(section)
                        refreshingSections.remove(section)
                    }
                }
                if (appendCharts) return@launch
                val populated = when (section) {
                    CatalogSection.Charts -> charts.isNotEmpty()
                    CatalogSection.Daily -> !daily?.tracks.isNullOrEmpty()
                    CatalogSection.Playlists -> recommendations.items.isNotEmpty()
                    CatalogSection.Radio -> !fm?.tracks.isNullOrEmpty()
                }
                val ttlSeconds = if (populated && section !in failures) 900L else 45L
                nextRefresh[section] = System.nanoTime() + ttlSeconds * 1_000_000_000L
            }
            jobs[section] = request
            if (force) refreshingSections.add(section)
            request.start()
        }
    }
}
