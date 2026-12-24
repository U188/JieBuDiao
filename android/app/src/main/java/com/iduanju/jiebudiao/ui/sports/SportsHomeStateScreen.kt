package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.Calendar
import kotlin.math.abs

internal fun sportsPreservedFocusPage(
    visibleKey: String?,
    focusKeys: List<String>,
    currentPage: Int,
): Int? {
    if (focusKeys.isEmpty()) return null
    val preservedPage = visibleKey?.let(focusKeys::indexOf) ?: -1
    return if (preservedPage >= 0) preservedPage else currentPage.coerceIn(focusKeys.indices)
}

/** Local-calendar today check; kickoffMs <= 0 is never treated as today (never Unix epoch 1970). */
internal fun sportsIsLocalToday(kickoffMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
    if (kickoffMs <= 0L) return false
    val kickoffCal = Calendar.getInstance().apply { timeInMillis = kickoffMs }
    val todayCal = Calendar.getInstance().apply { timeInMillis = nowMs }
    return kickoffCal.get(Calendar.ERA) == todayCal.get(Calendar.ERA) &&
        kickoffCal.get(Calendar.YEAR) == todayCal.get(Calendar.YEAR) &&
        kickoffCal.get(Calendar.DAY_OF_YEAR) == todayCal.get(Calendar.DAY_OF_YEAR)
}

/**
 * Today's real matches for the selected pluginId + leagueId only: live first, then remaining matches by
 * kickoff time ascending (stable match id tie-break). Non-today and kickoffMs<=0 games are excluded.
 */
internal fun sportsTodayMatchesForLeague(
    items: List<SportsMatchItem>,
    nowMs: Long = System.currentTimeMillis(),
): List<SportsMatchItem> = items
    .filter { sportsIsLocalToday(it.match.kickoffMs, nowMs) }
    .distinctBy { "${it.pluginId}:${it.match.id}" }
    .sortedWith(
        compareBy<SportsMatchItem> { if (isSportsLive(it.match)) 0 else 1 }
            .thenBy { it.match.kickoffMs }
            .thenBy { it.match.id },
    )

internal enum class SportsHomeStatusFilter(val label: String) {
    ALL("全部"),
    LIVE("直播"),
    SCHEDULED("待赛"),
    FINISHED("完场"),
    FOLLOWED("关注"),
}

internal data class HomeLeagueOption(
    val key: SportsLeagueKey,
    val league: SportsLeague,
)

internal fun sportsHomeLeagues(state: SportsHomeState): List<HomeLeagueOption> = state.sources
    .flatMap { source -> source.leagues.data.orEmpty().map { HomeLeagueOption(SportsLeagueKey(source.pluginId, it.id), it) } }
    .distinctBy { it.key }
    .sortedWith(compareBy { it.league.sort ?: Int.MAX_VALUE })

private fun homeLeagueSaveKey(key: SportsLeagueKey): String =
    "${key.pluginId.length}:${key.pluginId}${key.leagueId}"

private data class HomeNotice(
    val key: String,
    val title: String,
    val body: String,
    val warning: Boolean,
)

@Composable
fun SportsHomeStateScreen(
    onInstall: () -> Unit,
    onOpenLeague: (String, String) -> Unit,
    onOpenMatch: (String, String, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
    onOpenSection: (String, String, String) -> Unit = { pid, lid, _ -> onOpenLeague(pid, lid) },
    onOpenTeam: (String, String, String?) -> Unit = { _, _, _ -> },
) {
    val app = IdjApp.instance
    val context = LocalContext.current
    val vm: SportsViewModel = viewModel(key = "sports-home-state") {
        SportsViewModel(app.plugins, context.applicationContext)
    }
    val state by vm.home.collectAsState()
    val homePanel by vm.homePanel.collectAsState()
    val hasInstalledSportsPlugin = remember(state.loading) {
        runCatching {
            app.plugins.plugins.any { it.enabled && it.type == "sports" && (!it.adult || app.cms.adultUnlocked) }
        }.getOrDefault(state.sources.isNotEmpty())
    }

    LaunchedEffect(Unit) { vm.loadHome() }
    DisposableEffect(vm) {
        vm.setHomeVisible(true)
        onDispose { vm.setHomeVisible(false) }
    }

    SportsHomeContent(
        state = state,
        hasInstalledSportsPlugin = hasInstalledSportsPlugin,
        extraBottom = sportsMiniPlayerExtraInset(),
        onRefresh = { if (!state.loading) vm.reloadHome() },
        onRetryInitial = { vm.loadHome() },
        onOpenInstall = onInstall,
        onOpenLeague = onOpenLeague,
        onOpenMatch = onOpenMatch,
        onOpenNews = onOpenNews,
        onOpenSection = onOpenSection,
        onOpenTeam = onOpenTeam,
        panel = homePanel,
        onLoadPanel = vm::loadHomePanels,
        onLoadMoreNews = vm::loadMoreHomeNews,
    )
}

@Composable
internal fun SportsHomeContent(
    state: SportsHomeState,
    hasInstalledSportsPlugin: Boolean,
    onRefresh: () -> Unit,
    onRetryInitial: () -> Unit,
    onOpenInstall: () -> Unit,
    onOpenLeague: (String, String) -> Unit,
    onOpenMatch: (String, String, String?) -> Unit,
    onOpenNews: (String, String, String?) -> Unit,
    modifier: Modifier = Modifier,
    extraBottom: Dp = 0.dp,
    selectedLeague: SportsLeagueKey? = null,
    onOpenSection: (String, String, String) -> Unit = { pid, lid, _ -> onOpenLeague(pid, lid) },
    onOpenTeam: (String, String, String?) -> Unit = { _, _, _ -> },
    panel: SportsHomePanelState = SportsHomePanelState(),
    onLoadPanel: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onLoadMoreNews: (String, String) -> Unit = { _, _ -> },
    header: (@Composable () -> Unit)? = null,
    aboveDock: Boolean = true,
    // Legacy preview-only parameters remain source-compatible; IA v2 keeps these controls off the home surface.
    followedKeys: Set<SportsEntityKey> = emptySet(),
    statusFilter: SportsHomeStatusFilter = SportsHomeStatusFilter.ALL,
    auxMode: String = "standings",
    onAuxModeChange: (String) -> Unit = {},
    onStatusFilterChange: (SportsHomeStatusFilter) -> Unit = {},
    onSelectLeague: (SportsLeagueKey?) -> Unit = {},
    leadMinutes: Int = 0,
    onOpenReminderSettings: () -> Unit = {},
) {
    val c = IdjThemeColors
    val reduceMotion = LocalReduceMotion.current
    val context = LocalContext.current
    val pagePadding = 16.dp
    val television = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) ==
        android.content.res.Configuration.UI_MODE_TYPE_TELEVISION

    val leagueOptions = remember(state.sources) { sportsHomeLeagues(state) }
    var localLeagueSaveKey by rememberSaveable { mutableStateOf<String?>(null) }
    val localLeagueKey = remember(localLeagueSaveKey, leagueOptions) {
        localLeagueSaveKey?.let { saved ->
            leagueOptions.firstOrNull { homeLeagueSaveKey(it.key) == saved }?.key
        }
    }
    val effectiveSelectedKey = localLeagueKey ?: selectedLeague
    val currentLeague = leagueOptions.firstOrNull { it.key == effectiveSelectedKey } ?: leagueOptions.firstOrNull()
    val currentSource = state.sources.firstOrNull { it.pluginId == currentLeague?.key?.pluginId }
    val currentSupportsReplays = currentSource?.capabilities?.contains("replays") == true
    val currentSupportsTeams = currentSource?.capabilities?.contains("team") == true
    val leagueScopedItems = remember(currentSource, currentLeague) {
        currentSource?.matches?.data.orEmpty()
            .filter { it.leagueId == currentLeague?.key?.leagueId }
            .map { SportsMatchItem(currentSource!!.pluginId, currentSource.pluginName, it) }
    }
    val panelMatchesCurrent = currentLeague?.key == panel.key
    val leagueStandings = panel.standings.takeIf { panelMatchesCurrent }
    val standingsGroups = leagueStandings?.data?.groups.orEmpty().filter { it.rows.isNotEmpty() }
    val leagueNews = if (panelMatchesCurrent) panel.news.data?.items.orEmpty()
        .filter { it.leagueId == null || it.leagueId == currentLeague?.key?.leagueId }.distinctBy { it.id } else emptyList()
    var standingsExpanded by rememberSaveable(currentLeague?.key?.pluginId, currentLeague?.key?.leagueId) {
        mutableStateOf(false)
    }
    var newsExpanded by rememberSaveable(currentLeague?.key?.pluginId, currentLeague?.key?.leagueId) {
        mutableStateOf(false)
    }
    LaunchedEffect(currentLeague?.key, currentLeague?.league?.tabs) {
        currentLeague?.key?.let { onLoadPanel(it.pluginId, it.leagueId, false) }
    }

    // Local-day anchor updates at midnight without recomposing every minute.
    var todayDayStartMs by remember { mutableLongStateOf(sportsDayStartMs(System.currentTimeMillis())) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            val nextDay = sportsDayStartMs(System.currentTimeMillis())
            if (nextDay != todayDayStartMs) todayDayStartMs = nextDay
        }
    }

    // Hero: real today matches (kickoffMs or title date hints), otherwise a real live/replay carousel.
    val homeFocus = remember(leagueScopedItems, todayDayStartMs) {
        sportsHomeFocusMatches(leagueScopedItems, nowMs = todayDayStartMs)
    }
    val todayItems = homeFocus.items
    val focusKeys = remember(todayItems) { todayItems.map { "${it.pluginId}:${it.match.id}" } }
    val pagerState = rememberPagerState(pageCount = { todayItems.size })
    var previousFocusKeys by remember { mutableStateOf(focusKeys) }
    var previousLeagueKey by remember { mutableStateOf(currentLeague?.key) }
    var visibleFocusKey by remember { mutableStateOf(focusKeys.getOrNull(pagerState.currentPage)) }
    SideEffect {
        if (previousFocusKeys == focusKeys && previousLeagueKey == currentLeague?.key) {
            visibleFocusKey = focusKeys.getOrNull(pagerState.currentPage)
        }
    }
    LaunchedEffect(focusKeys, currentLeague?.key) {
        val leagueChanged = previousLeagueKey != currentLeague?.key
        val targetPage = when {
            focusKeys.isEmpty() -> null
            leagueChanged -> 0
            else -> sportsPreservedFocusPage(visibleFocusKey, focusKeys, pagerState.currentPage)
        }
        if (targetPage == null) {
            visibleFocusKey = null
        } else {
            if (targetPage != pagerState.currentPage) pagerState.scrollToPage(targetPage)
            visibleFocusKey = focusKeys.getOrNull(targetPage)
        }
        previousFocusKeys = focusKeys
        previousLeagueKey = currentLeague?.key
    }

    var userTouching by remember { mutableStateOf(false) }
    var lastTouchMs by remember { mutableLongStateOf(0L) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Auto-advance stops completely under Reduce Motion, TV, background/leave, or while touching/dragging.
    LaunchedEffect(todayItems.size, reduceMotion, television, userTouching, isResumed, currentLeague?.key) {
        if (todayItems.size <= 1 || reduceMotion || television || userTouching || !isResumed) return@LaunchedEffect
        while (true) {
            val sinceTouch = System.currentTimeMillis() - lastTouchMs
            val waitMs = if (sinceTouch < 4_000L) 4_000L - sinceTouch else 6_000L
            delay(waitMs)
            if (!userTouching &&
                System.currentTimeMillis() - lastTouchMs >= 4_000L &&
                !pagerState.isScrollInProgress
            ) {
                try {
                    val next = (pagerState.currentPage + 1) % pagerState.pageCount.coerceAtLeast(1)
                    pagerState.animateScrollToPage(
                        page = next,
                        animationSpec = androidx.compose.animation.core.tween(
                            durationMillis = Motion.MEDIUM,
                            easing = Motion.ContinuityEase,
                        ),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Page list changed mid-gesture; next loop uses fresh bounds.
                }
            }
        }
    }

    val standingsSummary = remember(currentLeague?.league, standingsGroups) {
        sportsHomeStandingsSummary(currentLeague?.league, standingsGroups)
    }
    val standingsConferences = remember(currentLeague?.league, standingsGroups) {
        sportsNbaConferencePair(currentLeague?.league, standingsGroups)
    }

    val sourceNotices = remember(state.sources, state.error, state.loading, currentSource) {
        val list = ArrayList<HomeNotice>()
        if (!state.error.isNullOrBlank() && state.sources.isNotEmpty()) {
            list += HomeNotice("global", "赛事数据更新异常", sportsFriendlyError(state.error), warning = true)
        }
        state.sources.filter { currentSource == null || it.pluginId == currentSource.pluginId }.forEach { source ->
            val errors = listOfNotNull(source.leagues.error, source.matches.error)
            val offline = source.leagues.offline || source.matches.offline
            val stale = source.leagues.stale || source.matches.stale
            if (errors.isNotEmpty() || offline || stale) {
                val title = when {
                    offline && errors.isNotEmpty() -> "${source.pluginName}：网络异常，展示缓存数据"
                    errors.isNotEmpty() -> "${source.pluginName}：部分数据加载失败"
                    else -> "${source.pluginName}：当前为离线或缓存数据"
                }
                list += HomeNotice(source.pluginId, title, errors.firstOrNull()?.let(::sportsFriendlyError) ?: "数据可能不是最新，可手动刷新重试。", warning = errors.isNotEmpty())
                         }
                     }
        list
    }

    SportsPageContainer(modifier = modifier) {
        Column(Modifier.fillMaxSize().background(c.bg)) {
            // One-line title + league rail. Full schedule lives beside today's schedule below.
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = pagePadding),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                header?.invoke()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    SportsLeagueNavigation(
                        leagues = leagueOptions,
                        selected = currentLeague?.key,
                        onOpenLeague = onOpenLeague,
                        onSelect = { option ->
                            localLeagueSaveKey = homeLeagueSaveKey(option.key)
                            onSelectLeague(option.key)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    SportsRefreshButton(state.loading) {
                        onRefresh()
                        currentLeague?.key?.let { onLoadPanel(it.pluginId, it.leagueId, true) }
                    }
                }
                if (state.loading) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                        color = c.accent,
                        trackColor = c.accentSoft,
                    )
                    if (state.sources.isNotEmpty()) SportsMeta("正在刷新，当前保留已显示的赛程")
                }
                HorizontalDivider(color = c.hairline)
            }

            val basePadding = sportsContentPadding(aboveDock = aboveDock, extraBottom = extraBottom)
            val listPadding = PaddingValues(
                start = 0.dp,
                end = 0.dp,
                top = basePadding.calculateTopPadding(),
                bottom = basePadding.calculateBottomPadding(),
            )
            val inset = Modifier.padding(horizontal = pagePadding)

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = listPadding,
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                sourceNotices.forEach { notice ->
                    item(key = "source_notice:${notice.key}") {
                        Box(inset.padding(bottom = 8.dp)) {
                            SportsNoticeBanner(
                                title = notice.title,
                                body = notice.body,
                                tone = if (notice.warning) SportsNoticeTone.WARNING else SportsNoticeTone.INFO,
                                actionLabel = "重试",
                                onAction = onRefresh,
                                actionEnabled = !state.loading,
                            )
                        }
                    }
                }

                when {
                    state.loading && state.sources.isEmpty() -> {
                        item(key = "initial_loading") { Box(inset.padding(bottom = 8.dp)) { SportsLoadingRow("正在加载赛事来源、联赛与赛程…") } }
                    }
                    !state.loading && currentLeague == null -> {
                        item(key = "home_no_sources") {
                            Box(inset.padding(bottom = 8.dp)) {
                                if (hasInstalledSportsPlugin) {
                                    SportsEmptyState(
                                        title = "赛事数据暂不可用",
                                        body = state.error?.let(::sportsFriendlyError) ?: "赛事来源暂未返回联赛或赛程，请检查网络或插件状态后重试。",
                                        icon = Icons.Rounded.CloudOff,
                                        primaryLabel = "重新加载",
                                        onPrimary = onRetryInitial,
                                    )
                                } else {
                                    SportsEmptyState(
                                        title = "还没有赛事插件",
                                        body = "安装并启用赛事插件后，这里会显示联赛、实时比分与赛程。",
                                        icon = Icons.Rounded.EmojiEvents,
                                        primaryLabel = "前往插件中心",
                                        onPrimary = onOpenInstall,
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        // Only render a carousel when real today matches exist; finished games stay eligible for replay.
                        if (todayItems.isNotEmpty()) {
                            item(key = "today_schedule_hero") {
                                val safePage = pagerState.currentPage.coerceIn(0, (todayItems.size - 1).coerceAtLeast(0))
                                val heroOnCover = todayItems.getOrNull(safePage)?.match?.cover?.isNotBlank() == true
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .pointerInput(Unit) {
                                            // Observe on Initial pass without consuming; pager keeps its own gestures.
                                            try {
                                                awaitPointerEventScope {
                                                    while (true) {
                                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                                        val pressed = event.changes.any { it.pressed }
                                                        if (pressed) {
                                                            userTouching = true
                                                            lastTouchMs = System.currentTimeMillis()
                                                        } else if (userTouching) {
                                                            userTouching = false
                                                            lastTouchMs = System.currentTimeMillis()
                                                        }
                                                    }
                                                }
                                            } finally {
                                                userTouching = false
                                                lastTouchMs = System.currentTimeMillis()
                                            }
                                        },
                                ) {
                                    HorizontalPager(
                                        state = pagerState,
                                        modifier = Modifier.fillMaxWidth(),
                                        key = { index -> focusKeys.getOrNull(index) ?: "today_page_$index" },
                                        beyondViewportPageCount = 1,
                                    ) { page ->
                                        val today = todayItems.getOrNull(page) ?: return@HorizontalPager
                                        val offset = ((page - pagerState.currentPage) + pagerState.currentPageOffsetFraction).coerceIn(-1f, 1f)
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .graphicsLayer {
                                                    alpha = if (reduceMotion) 1f else (1f - abs(offset) * 0.14f)
                                                    translationX = if (reduceMotion) 0f else offset * 10.dp.toPx()
                                                },
                                        ) {
                                            SportsTodayHeroCard(
                                                match = today.match,
                                                league = currentLeague?.league,
                                                dateLabel = sportsMatchDateLabel(today.match, todayDayStartMs),
                                                pageIndex = page,
                                                pageCount = todayItems.size,
                                                onOpenMatch = {
                                                    onOpenMatch(
                                                        today.pluginId,
                                                        today.match.id,
                                                        today.match.leagueId ?: currentLeague?.key?.leagueId,
                                                    )
                                                },
                                            )
                                        }
                                    }
                                    SportsHeroDots(
                                        pageCount = todayItems.size,
                                        currentPage = safePage,
                                        inactiveColor = if (heroOnCover) Color.White.copy(0.45f) else c.tertiary,
                                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
                                    )
                                }
                            }
                        }

                        item(key = "schedule_heading") {
                            Box(inset.padding(top = 8.dp)) {
                                SportsHomeSectionHeader(
                                    title = homeFocus.title,
                                    actionLabel = "全部 ›",
                                    enabled = currentLeague != null,
                                    onClick = {
                                        currentLeague?.let { onOpenSection(it.key.pluginId, it.key.leagueId, "matches") }
                                    },
                                    secondaryActionLabel = "全部录像 ›".takeIf { currentSupportsReplays },
                                    onSecondaryClick = {
                                        currentLeague?.let { onOpenSection(it.key.pluginId, it.key.leagueId, "replays") }
                                    },
                                )
                            }
                        }

                        if (todayItems.isEmpty()) {
                            item(key = "schedule_empty") {
                                Box(inset.padding(vertical = 8.dp)) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        SportsBody("当前联赛暂无比赛", color = c.text, fontSize = 14.sp)
                                        SportsMeta("可通过全部赛程查看其他联赛或刷新重试。")
                                    }
                                }
                            }
                        } else {
                            item(key = "today_schedule_rows") {
                                val rowHeight = 48.dp
                                val maxHeight = rowHeight * minOf(todayItems.size, 3) + 2.dp
                                Box(inset) {
                                    LazyColumn(
                                        modifier = Modifier.fillMaxWidth().heightIn(max = maxHeight),
                                        userScrollEnabled = todayItems.size > 3,
                                    ) {
                                        itemsIndexed(
                                            todayItems,
                                            key = { _, item -> "match:${item.pluginId}:${item.match.id}" },
                                            contentType = { _, _ -> "home_match_row" },
                                        ) { index, item ->
                                            Column {
                                                SportsHomeMatchRow(
                                                    match = item.match,
                                                    league = currentLeague?.league,
                                                    showDate = homeFocus.title != "今日赛程",
                                                    onClick = {
                                                        onOpenMatch(
                                                            item.pluginId,
                                                            item.match.id,
                                                            item.match.leagueId ?: currentLeague?.key?.leagueId,
                                                        )
                                                    },
                                                )
                                                if (index < todayItems.lastIndex) HorizontalDivider(color = c.hairline)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "home_standings_disclosure") {
                            Box(inset) {
                                Column {
                                    SportsHomeSectionHeader(
                                        title = when {
                                            standingsExpanded -> "排名"
                                            standingsConferences != null -> "东西部排名"
                                            else -> standingsSummary?.sectionTitle ?: "排名"
                                        },
                                        actionLabel = if (standingsExpanded) "收起 ⌄" else "更多 ›",
                                        onClick = { standingsExpanded = !standingsExpanded },
                                    )
                                    HorizontalDivider(color = c.hairline)
                                    if (standingsGroups.isEmpty()) {
                                        SportsMeta(
                                            when {
                                                 !panelMatchesCurrent || leagueStandings?.loading == true -> "正在加载当前联赛排名…"
                                                leagueStandings?.error != null -> "当前联赛排名暂不可用，可刷新重试。"
                                                else -> "暂无当前联赛排名数据。"
                                            },
                                            modifier = Modifier.padding(vertical = 12.dp),
                                        )
                                    } else if (standingsConferences != null) {
                                        SportsConferenceComparison(
                                            east = standingsConferences.first,
                                            west = standingsConferences.second,
                                        maxRows = if (standingsExpanded) 15 else 5,
                                            onOpenTeam = { teamId ->
                                                if (currentSupportsTeams) currentLeague?.let { onOpenTeam(it.key.pluginId, teamId, it.key.leagueId) }
                                            },
                                        )
                                    } else if (standingsExpanded) {
                                        standingsGroups.forEach { group ->
                                            SportsStandingsTable(
                                                group = group,
                                                onOpenTeam = if (currentSupportsTeams) ({ teamId ->
                                                    currentLeague?.let { onOpenTeam(it.key.pluginId, teamId, it.key.leagueId) }
                                                }) else null,
                                            )
                                        }
                                    } else {
                                        standingsSummary?.let { summary ->
                                            SportsHomeStandingsSummaryTable(
                                                summary = summary.copy(rows = summary.group.rows.take(if (standingsExpanded) 15 else 3)),
                                                onOpenTeam = { teamId ->
                                                    if (currentSupportsTeams) currentLeague?.let { onOpenTeam(it.key.pluginId, teamId, it.key.leagueId) }
                                                },
                                            )
                                        }
                                    }
                                    if (standingsGroups.isNotEmpty() && (leagueStandings?.offline == true || leagueStandings?.stale == true)) {
                                        SportsMeta("缓存排名，可能不是最新", modifier = Modifier.padding(bottom = 8.dp))
                                    }
                                    HorizontalDivider(color = c.hairline)
                                }
                            }
                        }

                        item(key = "home_news_disclosure") {
                            Box(inset) {
                                Column {
                                    SportsHomeSectionHeader(
                                        title = "资讯",
                                        actionLabel = if (newsExpanded) "收起 ⌄" else "更多 ›",
                                        onClick = { newsExpanded = !newsExpanded },
                                    )
                                    HorizontalDivider(color = c.hairline)
                                    if (leagueNews.isEmpty()) {
                                        SportsMeta(
                                            when {
                                                 !panelMatchesCurrent || panel.news.loading -> "正在加载当前联赛资讯…"
                                                panel.news.error != null -> "当前联赛资讯暂不可用，可刷新重试。"
                                                else -> "暂无当前联赛资讯。"
                                            },
                                            modifier = Modifier.padding(vertical = 12.dp),
                                        )
                                        if (newsExpanded && panel.news.data?.hasMore == true) {
                                            TextButton(
                                                onClick = {
                                                    currentLeague?.key?.let { onLoadMoreNews(it.pluginId, it.leagueId) }
                                                },
                                                enabled = !panel.news.loading,
                                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                            ) {
                                                Text(
                                                    if (panel.news.loading) "加载更多资讯…" else if (panel.news.error != null) "重试加载资讯" else "加载更多资讯",
                                                    color = c.accent,
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        }
                                    } else if (newsExpanded) {
                                        leagueNews.forEach { news ->
                                            SportsNewsCard(
                                                news = if (news.leagueId == null) news.copy(source = news.source ?: "来源通用") else news,
                                                onClick = { currentLeague?.let { onOpenNews(it.key.pluginId, news.id, news.leagueId) } },
                                                sourceLabel = currentSource?.pluginName,
                                            )
                                        }
                                        if (panel.news.data?.hasMore == true) {
                                            if (!panel.news.error.isNullOrBlank()) {
                                                SportsMeta("资讯加载失败，可重试。", modifier = Modifier.padding(top = 8.dp))
                                            }
                                            TextButton(
                                                onClick = {
                                                    currentLeague?.key?.let { onLoadMoreNews(it.pluginId, it.leagueId) }
                                                },
                                                enabled = !panel.news.loading,
                                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                            ) {
                                                Text(
                                                    if (panel.news.loading) "加载更多资讯…" else if (panel.news.error != null) "重试加载资讯" else "加载更多资讯",
                                                    color = c.accent,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                )
                                            }
                                        } else {
                                            SportsMeta("已显示全部资讯", modifier = Modifier.padding(vertical = 8.dp))
                                        }
                                    } else {
                                        Column {
                                            leagueNews.take(2).forEachIndexed { index, news ->
                                                if (index > 0) HorizontalDivider(color = c.hairline)
                                                SportsHomeNewsSummaryRow(
                                                    news = news,
                                                    onClick = {
                                                        currentLeague?.let { onOpenNews(it.key.pluginId, news.id, news.leagueId) }
                                                    },
                                                    fallbackSource = currentSource?.pluginName,
                                                )
                                            }
                                            HorizontalDivider(color = c.hairline)
                                        }
                                    }
                                    if (leagueNews.isNotEmpty() && (panel.news.offline || panel.news.stale)) {
                                        SportsMeta("缓存资讯，可能不是最新", modifier = Modifier.padding(bottom = 8.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SportsHomeSectionHeader(
    title: String,
    actionLabel: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    secondaryActionLabel: String? = null,
    onSecondaryClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        SportsSectionTitle(title, Modifier.weight(1f), showAccentBar = true)
        if (secondaryActionLabel != null) {
            TextButton(
                onClick = onSecondaryClick,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 3.dp, vertical = 8.dp),
            ) {
                Text(secondaryActionLabel, color = IdjThemeColors.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
        TextButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
        ) {
            Text(actionLabel, color = IdjThemeColors.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
