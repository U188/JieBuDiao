package com.iduanju.jiebudiao.music

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal enum class MusicDestination(val label: String) {
    Discover("发现"), Library("我的曲库"), Search("搜索"), Settings("音乐设置");

    val usesCatalog get() = this == Discover || this == Search
}

@Composable
internal fun MusicHomePage(vm: MusicHomeViewModel) {
    val destination = vm.destination
    val store = IdjApp.instance.musicStore
    val player = IdjApp.instance.musicPlayer
    val go = LocalNavigate.current
    val sources = musicCatalogs(IdjApp.instance)
    val source = sources.selectedCatalog(store.catalogId)
    val session = remember(source) { vm.sessionFor(source) }
    val searchHistory = remember { SearchHistoryStore(IdjApp.instance, "music") }
    val personalPages = rememberSaveableStateHolder()
    val catalogPages = key(source) { rememberSaveableStateHolder() }
    var librarySegment by rememberSaveable { mutableIntStateOf(0) }
    val library = destination == MusicDestination.Library
    val pad = LocalLayoutMetrics.current.editorialPadding
    val bottom = rootBottomInset()

    BackHandler(enabled = destination != MusicDestination.Discover && !player.showFullPlayer && !IdjApp.instance.audiobookPlayer.showPlayer) {
        vm.select(MusicDestination.Discover)
    }
    LaunchedEffect(session, destination) {
        if (destination.usesCatalog && source != null) store.selectCatalog(source.id)
        if (destination == MusicDestination.Discover) session.refreshIfNeeded()
    }
    if (library) {
        LaunchedEffect(store.loginFingerprint) {
            if (store.hasAnyLoggedInSource && store.cloudPlaylists.isEmpty()) store.syncCloudPlaylists()
        }
    }
    fun openPlaylist(playlist: MusicPlaylist) {
        MusicProviderHub.rememberPlaylist(playlist)
        go(MusicRoutes.playlist(playlist.id))
    }

    Box(Modifier.fillMaxSize().background(IdjThemeColors.bg).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        val reduced = LocalReduceMotion.current
        AnimatedContent(destination to if (library) librarySegment else 0, transitionSpec = {
            val direction = targetState.first.compareTo(initialState.first).takeIf { it != 0 }
                ?: targetState.second.compareTo(initialState.second)
            Motion.tabEnter(direction, reduced) togetherWith Motion.tabExit(direction, reduced)
        }, label = "musicPage") { (tab, segment) ->
            val masthead: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tab.label, Modifier.weight(1f).semantics { heading() }, color = IdjThemeColors.text,
                        style = IdjType.masthead.copy(fontSize = 28.sp, lineHeight = 36.sp))
                    if (tab.usesCatalog) MusicCatalogPicker(sources, source, store::selectCatalog) { go(MusicSourcePage.Accounts.route) }
                }
            }
            val pages = if (tab.usesCatalog) catalogPages else personalPages
            val pageKey = if (tab.usesCatalog) "${tab.name}:${source?.id}" else "${tab.name}:$segment"
            pages.SaveableStateProvider(pageKey) {
                val listState = rememberLazyListState()
                if (tab == destination && (tab != MusicDestination.Library || segment == librarySegment)) {
                    ExpandDockAtTop(listState)
                    LaunchedEffect(listState, vm.reselect) {
                        if (vm.reselect) {
                            if (reduced) listState.scrollToItem(0) else listState.animateScrollToItem(0)
                            vm.reselect = false
                        }
                    }
                }
                Box(Modifier.widthIn(max = 1120.dp + pad * 2).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    when (tab) {
                        MusicDestination.Search -> MusicSearchTab(listState, pad, bottom, masthead, session, searchHistory, ::openPlaylist)
                        MusicDestination.Discover -> DiscoverTab(listState, pad, bottom, masthead, session,
                            isCurrent = { vm.destination == MusicDestination.Discover },
                            onOpenCharts = { go("music/charts?src=${Uri.encode(source?.id)}") },
                            onOpenDaily = { go("music/daily?src=${Uri.encode(source?.id)}") },
                            onOpenPlaylist = ::openPlaylist,
                            onOpenChart = { chart ->
                                MusicProviderHub.rememberChart(chart)
                                go(MusicRoutes.chart(chart.id))
                            })
                        MusicDestination.Library -> LibraryTab(listState, pad, bottom, masthead, segment,
                            onSegment = { librarySegment = it }, onDiscover = { vm.select(MusicDestination.Discover) })
                        MusicDestination.Settings -> MusicSettingsTab(listState, pad, bottom, masthead)
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicCatalogPicker(
    sources: List<MusicCatalogSource>,
    selected: MusicCatalogSource?,
    onSelect: (String) -> Unit,
    onManage: () -> Unit,
) {
    val colors = IdjThemeColors
    val focus = LocalFocusManager.current
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.widthIn(max = minOf(148.dp, LocalLayoutMetrics.current.contentWidth() * .44f))
        .clickable(role = Role.Button, onClickLabel = "切换音源") {
            focus.clearFocus()
            if (sources.isEmpty()) onManage() else expanded = true
        }.sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentAlignment = Alignment.CenterEnd) {
        Row(Modifier.background(colors.surface, CircleShape).border(1.dp, colors.hairline, CircleShape)
            .heightIn(min = 28.dp).padding(horizontal = 10.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.GraphicEq, null, Modifier.size(14.dp), tint = colors.accent)
            Text(selected?.name ?: "添加音源", Modifier.weight(1f, fill = false), style = IdjType.action.copy(fontSize = 12.sp, lineHeight = 17.sp),
                color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(14.dp), tint = colors.secondary)
        }
    }
    if (expanded) GlassBottomSheet({ expanded = false }, title = "切换音源") {
        val names = sources.groupingBy { it.name }.eachCount()
        MusicChoiceGrid(sources, selected, { it.name }, detail = { source ->
            when {
                names[source.name] != 1 -> source.id
                source.isMusicFree -> "MusicFree"
                source.isNas -> "个人音乐库"
                source.account != null -> "已登录"
                else -> ""
            }
        }, modifier = Modifier.weight(1f, fill = false), onDismiss = { expanded = false }) { onSelect(it.id) }
        GlassMenuDivider()
        GlassMenuItem("管理音源与账号", icon = Icons.Outlined.Layers) {
            expanded = false
            onManage()
        }
    }
}

@Composable
internal fun MusicCollectionScreen(vm: MusicHomeViewModel, chartSource: String?, onBack: () -> Unit) {
    val go = LocalNavigate.current
    if (chartSource != null) {
        val source = musicCatalogs(IdjApp.instance).find { it.id == chartSource }
        val session = remember(source) { vm.sessionFor(source) }
        MusicDetailPage("排行榜", source?.name, onBack) {
            LaunchedEffect(session) { session.refreshIfNeeded() }
            ChartsTab(session, onRefresh = { session.refreshIfNeeded(force = true, retry = CatalogSection.Charts) },
                onOpenChart = { chart ->
                    MusicProviderHub.rememberChart(chart)
                    go(MusicRoutes.chart(chart.id))
                },
                onOpenPlugins = { go("plugins") })
        }
    } else {
        MusicDetailPage("典藏唱片架", null, onBack) {
            val store = IdjApp.instance.musicStore
            val tracks = remember(store.favorites, store.recents) {
                (store.favorites.asSequence() + store.recents.asSequence()).distinctBy { it.id }.take(18).toList()
            }
            ArchiveTab(tracks, vm.archiveIndex) { vm.archiveIndex = it }
        }
    }
}

internal class MusicHomeViewModel(private val state: androidx.lifecycle.SavedStateHandle) : androidx.lifecycle.ViewModel() {
    var destination by mutableStateOf(state.get<MusicDestination>("destination") ?: MusicDestination.Discover)
        private set
    var archiveIndex by mutableIntStateOf(0)
    var reselect by mutableStateOf(false)

    fun select(target: MusicDestination) {
        reselect = target == destination
        destination = target
        state["destination"] = target
    }

    private var current: MusicCatalogSession? = null

    fun dailyFor(source: MusicCatalogSource): MusicProviderHub.DailyRecResult? =
        current?.takeIf { it.source == source }?.daily

    fun sessionFor(source: MusicCatalogSource?): MusicCatalogSession {
        current?.let { previous ->
            if (previous.source == source) return previous
            previous.cancel()
        }
        return MusicCatalogSession(source, viewModelScope).also { current = it }
    }
}

internal enum class CatalogSection(val label: String) {
    Daily("每日推荐"), Charts("榜单"), Playlists("推荐歌单"), Radio("听歌雷达"),
}

internal class MusicCatalogSession(val source: MusicCatalogSource?, private val scope: CoroutineScope) {
    val search = MusicSearchController(scope, { source?.search(it).orEmpty() }, { source?.searchPlaylists(it).orEmpty() })
    var query by mutableStateOf("")
    var charts by mutableStateOf<List<MusicChart>>(emptyList())
        private set
    var daily by mutableStateOf<MusicProviderHub.DailyRecResult?>(null)
        private set
    var recommendations by mutableStateOf<MusicProviderHub.RecommendPlaylistsResult?>(null)
        private set
    var fm by mutableStateOf<MusicProviderHub.PersonalFMResult?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    private var refreshedAt = 0L
    private var loadJob: Job? = null
    var failures by mutableStateOf(emptySet<CatalogSection>())
        private set

    fun cancel() {
        loadJob?.cancel()
        search.clear()
    }

    fun refreshIfNeeded(force: Boolean = false, retry: CatalogSection? = null) {
        val catalog = source ?: return
        if (catalog.isNas || loadJob?.isActive == true) return
        if (!force && retry == null && System.currentTimeMillis() - refreshedAt < 15 * 60_000L) return
        loadJob = scope.launch {
            loading = true
            refreshing = force
            suspend fun load(section: CatalogSection) {
                try {
                    when (section) {
                        CatalogSection.Daily -> daily = catalog.daily() ?: catalog.chartDaily(charts)
                        CatalogSection.Charts -> {
                            charts = catalog.charts().filter { it.tracks.isNotEmpty() }.distinctBy { it.id }
                            if (daily == null || daily?.origin == MusicProviderHub.DailyOrigin.ChartSelection) {
                                daily = catalog.chartDaily(charts)
                            }
                        }
                        CatalogSection.Playlists -> recommendations = catalog.playlists()
                        CatalogSection.Radio -> fm = catalog.fm()
                    }
                    failures = failures - section
                } catch (failure: CancellationException) {
                    throw failure
                } catch (_: Exception) {
                    failures = failures + section
                }
            }
            try {
                when {
                    retry != null -> load(retry)
                    catalog.isMusicFree -> coroutineScope {
                        launch { load(CatalogSection.Playlists) }
                        launch { load(CatalogSection.Charts) }
                    }
                    else -> {
                        load(CatalogSection.Daily)
                        val needsCharts = daily == null || daily?.origin == MusicProviderHub.DailyOrigin.ChartSelection
                        if (needsCharts) load(CatalogSection.Charts)
                        load(CatalogSection.Playlists)
                        load(CatalogSection.Radio)
                        if (!needsCharts) load(CatalogSection.Charts)
                    }
                }
                val populated = charts.isNotEmpty() || !daily?.tracks.isNullOrEmpty() || fm != null || !recommendations?.playlists.isNullOrEmpty()
                refreshedAt = if (populated) System.currentTimeMillis() else 0L
            } finally {
                loading = false
                refreshing = false
            }
        }
    }
}
