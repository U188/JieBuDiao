package com.iduanju.jiebudiao.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.RouteRequest
import com.iduanju.jiebudiao.music.AppAudioArbiter
import com.iduanju.jiebudiao.music.LocalMusicM2Continuity
import com.iduanju.jiebudiao.music.MusicDestination
import com.iduanju.jiebudiao.music.MusicM2Continuity
import com.iduanju.jiebudiao.music.MusicHomeViewModel
import com.iduanju.jiebudiao.music.MusicHomePage
import com.iduanju.jiebudiao.music.MusicCollectionScreen
import com.iduanju.jiebudiao.music.M5Page
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.iduanju.jiebudiao.ui.components.YMTabGlyph
import com.iduanju.jiebudiao.ui.components.YMTabIcon
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.iduanju.jiebudiao.ui.category.CategoryScreen
import com.iduanju.jiebudiao.ui.components.GlassNavigationRail
import com.iduanju.jiebudiao.ui.components.GlassToast
import com.iduanju.jiebudiao.ui.components.GlassToastHost
import com.iduanju.jiebudiao.ui.components.LayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalAnimatedVisibilityScope
import com.iduanju.jiebudiao.ui.components.LocalGlassBackdrop
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.LocalSharedTransitionScope
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.components.glassBackdropSource
import com.iduanju.jiebudiao.ui.components.rememberGlassBackdrop
import com.iduanju.jiebudiao.ui.components.rememberSystemReduceMotion
import com.iduanju.jiebudiao.ui.detail.DetailScreen
import com.iduanju.jiebudiao.ui.home.HomeScreen
import com.iduanju.jiebudiao.ui.player.PlayerScreen
import com.iduanju.jiebudiao.ui.profile.ProfileScreen
import com.iduanju.jiebudiao.ui.search.SearchScreen
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjColors
import com.iduanju.jiebudiao.ui.theme.ProvideColors
import com.iduanju.jiebudiao.ui.theme.homeSkin
import com.iduanju.jiebudiao.ui.theme.mediaColors
import kotlinx.coroutines.flow.first

/** The root tab pages: they cross-fade, everything else is pushed. */
private val RootRoutes = setOf("home", "tvbox", "music", "novel", "audiobook", "sports", "profile")

private fun tabDirection(routes: List<String>, from: String?, to: String?): Int {
    val origin = routes.indexOf(from)
    val destination = routes.indexOf(to)
    return if (origin < 0 || destination < 0) 0 else destination.compareTo(origin)
}


/** How a bottom-tab tap should be served; see [decideTabAction]. */
enum class TabAction { PopToTarget, TabNavigate }

/** How a [LocalNavigate] request should be served; see [decideNavigate]. */
enum class NavigateAction { TabSwitch, TabNavigateHidden, Push }

/**
 * Pure tab-tap decision (defence against a poisoned back stack).
 *
 * A poisoned stack has one root page pushed on top of another, e.g.
 * `[home, profile, novel]` (deep link, or a bare push before the source fix in
 * [decideNavigate]). Serving a tap on 我的 with the usual
 * `popUpTo(start) { saveState = true }` + `restoreState = true` would restore the
 * saved `[profile, novel]` stack, landing back on novel — the tab looks dead.
 * When the current route is a root route and [target] already sits below it in the
 * stack, pop straight back to [target] instead, without save/restore.
 *
 * Sub-pages are deliberately not affected: `[home, profile, sources]` tapping 我的
 * keeps the existing save/restore tab semantics rather than popping to the root.
 *
 * [stackRoutes] is bottom-to-top `destination.route` values from
 * `navController.currentBackStack` (null for the graph entry). Root routes take no
 * arguments, so their route template equals the actual value and plain equality is
 * exact; argument routes (templates like `detail/{sid}`) never equal a root target.
 */
fun decideTabAction(stackRoutes: List<String?>, target: String): TabAction {
    val current = stackRoutes.lastOrNull()
    if (current == null || current == target || current !in RootRoutes) return TabAction.TabNavigate
    return if (target in stackRoutes.dropLast(1)) TabAction.PopToTarget else TabAction.TabNavigate
}

/**
 * Pure [LocalNavigate] decision (source fix for the poisoned back stack).
 *
 * Root routes must never be bare-pushed on top of another root page: from 我的,
 * `go("novel")` as a plain push built `[home, profile, novel]`, after which the
 * 我的 tab could only restore that same stack (see [decideTabAction]). So a root
 * [route] goes through tab-switch semantics: [NavigateAction.TabSwitch] when its
 * tab is visible in [tabRoutes] (the caller runs `onSelectTab(indexOf(route))`;
 * `home` is always a visible tab, so it lands in `onSelectTab`'s `goHome()`
 * branch), or [NavigateAction.TabNavigateHidden] when the tab is hidden (the
 * caller navigates with `popUpTo(start) { saveState = true }`, `launchSingleTop`
 * and `restoreState`, leaving e.g. `[home, novel]` with profile state saved so
 * 我的 restores normally). Everything else — sub-pages such as `music/settings`,
 * `library/history`, `plugins` — stays a plain [NavigateAction.Push].
 *
 * The `home/music` and `home/<source>` shorthands are intercepted by the caller before
 * this decision and keep their existing behaviour.
 */
fun decideNavigate(route: String, tabRoutes: List<String>): NavigateAction = when {
    route !in RootRoutes -> NavigateAction.Push
    route in tabRoutes -> NavigateAction.TabSwitch
    else -> NavigateAction.TabNavigateHidden
}

/** Lets deep rows (继续观看 · 全部) open a route without threading callbacks through every page. */
val LocalNavigate = androidx.compose.runtime.staticCompositionLocalOf<(String) -> Unit> { {} }

@Composable
private fun HomeExitGuard(enabled: Boolean) {
    val hint = remember { GlassToast.Message("再返回一次退出戒不掉", null, 2_000L) }
    val confirming = enabled && GlassToast.current === hint
    BackHandler(enabled = enabled && !confirming) {
        GlassToast.current = hint
    }
    if (!confirming) return
    fun reset() {
        if (GlassToast.current === hint) GlassToast.current = null
    }
    LifecycleResumeEffect(hint) { onPauseOrDispose { reset() } }
    LaunchedEffect(hint) {
        kotlinx.coroutines.delay(hint.durationMs)
        reset()
    }
}

@Composable
internal fun RootScreen(request: RouteRequest?, onConsumed: (RouteRequest) -> Unit) {
    val nav = rememberNavController()
    val updater = com.iduanju.jiebudiao.IdjApp.instance.updater
    LaunchedEffect(Unit) {
        // AGSL shaders compile on Frame 2+ asynchronously on RenderThread (and 120Hz frames are ~8ms each),
        // so wait 5 frames + 1.2s of live UI before marking GPU glass/blur effects healthy for this OS build.
        repeat(5) { androidx.compose.runtime.withFrameNanos { } }
        kotlinx.coroutines.delay(1_200)
        com.iduanju.jiebudiao.ui.components.GlassRenderSafety.markStartupRenderHealthy()
    }
    LaunchedEffect(Unit) { updater.autoCheck() }
    // The first player opens without paying for codec lists and native libraries on the main thread.
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1_500)
        if (!com.iduanju.jiebudiao.music.AppAudioArbiter.appInForeground) return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.iduanju.jiebudiao.ui.player.PlayerWarmup.run() }
    }
    val showMusicTab = com.iduanju.jiebudiao.IdjApp.instance.settings.showMusicTab
    val showAudiobookTab = com.iduanju.jiebudiao.IdjApp.instance.settings.showAudiobookTab
    val showNovelTab = com.iduanju.jiebudiao.IdjApp.instance.settings.showNovelTab
    val showTVBoxTab = com.iduanju.jiebudiao.IdjApp.instance.settings.showTVBoxTab
    val showSportsTab = com.iduanju.jiebudiao.IdjApp.instance.settings.showSportsTab
    val tabRoutes = remember(showTVBoxTab, showMusicTab, showNovelTab, showAudiobookTab, showSportsTab) {
        buildList {
            add("home")
            if (showTVBoxTab) add("tvbox")
            if (showMusicTab) add("music")
            if (showNovelTab) add("novel")
            if (showAudiobookTab) add("audiobook")
            if (showSportsTab) add("sports")
            add("profile")
        }
    }
    var novelImmersive by remember { mutableStateOf(false) }
    val back = nav.currentBackStackEntryAsState().value
    val route = back?.destination?.route ?: "home"
    val music = if (route == "music" && back != null) musicHomeModel(back) else null
    // No hidden-tab bounce guard here: hiding a bottom tab (music/novel/tvbox/audiobook)
    // only removes its tab entry, the page itself stays reachable from 我的 via
    // LocalNavigate (TabNavigateHidden lands on e.g. [home, novel]). A guard that
    // navigates home whenever route is a hidden root page would fire right after that
    // explicit navigation and bounce the user back to 首页, making the entry dead.
    val atRoot = route in RootRoutes
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val safeInsets = WindowInsets.safeDrawing.asPaddingValues()
        val safeWidth = (maxWidth - safeInsets.calculateStartPadding(androidx.compose.ui.unit.LayoutDirection.Ltr) -
            safeInsets.calculateEndPadding(androidx.compose.ui.unit.LayoutDirection.Ltr)).coerceAtLeast(0.dp)
        val metrics = remember(safeWidth, maxHeight, cfg.smallestScreenWidthDp) {
            LayoutMetrics(
                widthDp = safeWidth.value.toInt(),
                heightDp = maxHeight.value.toInt(),
                smallestWidthDp = cfg.smallestScreenWidthDp,
            )
        }
        val musicPlayer = com.iduanju.jiebudiao.IdjApp.instance.musicPlayer
        val audiobookPlayer = com.iduanju.jiebudiao.IdjApp.instance.audiobookPlayer
        val showChromeNav = atRoot && !((route == "home" || route == "novel") && novelImmersive)
        val navigation = remember(tabRoutes, music != null) { dockNavigation(tabRoutes, music != null) }
        val hostDock by rememberUpdatedState(navigation)
        val selected = music?.let { musicDockDestinations.indexOf(it.destination) + 1 } ?: tabRoutes.indexOf(route)
        val goHome: () -> Unit = {
            if (nav.currentDestination?.route == "music") {
                nav.popBackStack("music", inclusive = true, saveState = true)
            }
            if (nav.currentBackStackEntry?.destination?.route != "home" && !nav.popBackStack("home", inclusive = false)) {
                nav.navigate("home") {
                    popUpTo(nav.graph.id) { inclusive = true }
                    launchSingleTop = true
                }
            }
        }
        val onSelectTab: (Int) -> Unit = { i ->
            val target = tabRoutes.getOrNull(i) ?: "home"
            val cur = nav.currentBackStackEntry?.destination?.route
            if (target == "home") {
                goHome()
            } else if (target == "music" && cur != target) {
                nav.navigate("music") { launchSingleTop = true; restoreState = true }
            } else if (cur != target) {
                // Poisoned stack (e.g. deep link built [home, profile, novel]): pop straight
                // back to the target root instead of save/restore, which would restore the
                // poisoned stack and make the tab look dead. See decideTabAction.
                val stackRoutes = nav.currentBackStack.value.map { it.destination.route }
                if (decideTabAction(stackRoutes, target) == TabAction.PopToTarget) {
                    nav.popBackStack(target, inclusive = false)
                } else {
                    if (cur == "search" || cur?.startsWith("actorSearch/") == true) nav.popBackStack()
                    nav.navigate(target) {
                        popUpTo(nav.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }
        }

        // "home/manga" switches to the 首页 tab and shows the manga page.
        // Root routes (我的 → 小说/听书 etc.) go through tab-switch semantics instead of a bare
        // push, which poisoned the back stack ([home, profile, novel]) so the 我的 tab could
        // only restore novel. See decideNavigate.
        val navigate: (String) -> Unit = { r ->
            if (r == "home/music" || r == "music" && !showMusicTab) {
                nav.navigate("music") { launchSingleTop = true; restoreState = true }
            } else if (r == "home/manga") {
                com.iduanju.jiebudiao.ui.home.HomeJump.label = "漫画"
                goHome()
            } else when (decideNavigate(r, tabRoutes)) {
                NavigateAction.TabSwitch -> onSelectTab(tabRoutes.indexOf(r))
                NavigateAction.TabNavigateHidden -> nav.navigate(r) {
                    popUpTo(nav.graph.startDestinationId) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
                NavigateAction.Push -> nav.navigate(r)
            }
        }
        val currentNavigate by rememberUpdatedState(navigate)
        LaunchedEffect(request) {
            if (request == null) return@LaunchedEffect
            nav.currentBackStackEntryFlow.first()
            try {
                if (request.route == "audiobook/player") {
                    currentNavigate("audiobook")
                    audiobookPlayer.showPlayer = audiobookPlayer.book != null
                } else {
                    currentNavigate(request.route)
                }
            } catch (_: IllegalArgumentException) {
                android.util.Log.w("RootScreen", "无法打开通知目标")
            }
            onConsumed(request)
        }
        val reduceMotion = rememberSystemReduceMotion()
        val fullMusicVisible = musicPlayer.showFullPlayer && musicPlayer.currentTrack != null
        val fullAudiobookVisible = audiobookPlayer.showPlayer && audiobookPlayer.book != null
        var musicDragDismissFraction by remember { mutableFloatStateOf(0f) }
        var audiobookDragDismissFraction by remember { mutableFloatStateOf(0f) }
        val musicOverlayOpenProgress by animateFloatAsState(
            targetValue = if (fullMusicVisible || fullAudiobookVisible) 1f else 0f,
            animationSpec = if (reduceMotion) tween(Motion.REDUCED_FADE) else tween(Motion.EXPAND_FULL, easing = Motion.ContinuityEase),
            label = "musicOverlayBackdrop",
        )
        fun overlayProgress(): Float {
            val dismiss = if (fullAudiobookVisible) audiobookDragDismissFraction else musicDragDismissFraction
            return (musicOverlayOpenProgress * (1f - dismiss)).coerceIn(0f, 1f)
        }

        val pageColors = destinationColors(route)
        val chromeColors = pageColors.overlayColors ?: pageColors
        val rootBg = chromeColors.bg
        val rootBackdrop = rememberGlassBackdrop(rootBg)

        @OptIn(ExperimentalSharedTransitionApi::class)
        SharedTransitionLayout(Modifier.fillMaxSize()) {
            androidx.compose.runtime.CompositionLocalProvider(
                LocalNavigate provides navigate,
                LocalLayoutMetrics provides metrics,
                LocalReduceMotion provides reduceMotion,
                LocalMusicM2Continuity provides remember(back) { MusicM2Continuity() },
                LocalSharedTransitionScope provides this,
                LocalGlassBackdrop provides if (metrics.useRail || !com.iduanju.jiebudiao.ui.components.GlassRenderSafety.canUseBackdropBlur) null else rootBackdrop,
            ) {
                val density = LocalDensity.current
                val ime = WindowInsets.ime.getBottom(density) > 0
                val blocked = fullMusicVisible || fullAudiobookVisible ||
                    ((route == "home" || route == "novel") && novelImmersive) ||
                    Routes.isPlayer(route) ||
                    (!metrics.useRail && ime)
                HomeExitGuard(
                    enabled = back?.destination?.route == "home" && nav.previousBackStackEntry == null &&
                        !blocked && !ime && com.iduanju.jiebudiao.IdjApp.instance.settings.doubleBackToExit,
                )
                val audiobookBar = audiobookPlayer.visible && when (AppAudioArbiter.activeOwner) {
                    AppAudioArbiter.Owner.AUDIOBOOK -> true
                    AppAudioArbiter.Owner.NONE -> !musicPlayer.isPlaying
                    else -> false
                }
                val showMiniBar = !blocked && (audiobookBar || musicPlayer.shouldShowGlobalMiniBar)
                val coveredHome = if (route == Routes.DETAIL) {
                    nav.previousBackStackEntry?.takeIf { it.destination.route == "home" }
                } else null
                val dock = (showChromeNav || coveredHome != null) && !metrics.useRail && !blocked
                val canCollapse = dock && showMiniBar
                val scroll = remember(coveredHome ?: back, music?.destination, canCollapse, metrics, density) {
                    DockScroll(canCollapse, density.density)
                }
                val contentChrome = rememberBottomChrome(dock, showMiniBar, audiobookBar, metrics.useRail, scroll)
                val chrome = if (coveredHome == null) contentChrome else contentChrome.copy(dock = false, useCompactInset = false)
                val bottomPadding = WindowInsets.navigationBars.union(WindowInsets.ime).asPaddingValues().calculateBottomPadding() + 12.dp
                val selectDock: (Int) -> Unit = select@{ index ->
                    if (nav.currentBackStackEntry !== back || index !in navigation.items.indices) return@select
                    scroll.expand()
                    if (index == 0) goHome()
                    else if (music != null) music.select(musicDockDestinations[index - 1])
                    else onSelectTab(index)
                }
                Box(Modifier.fillMaxSize()) {
                    Row(
                        Modifier
                            .fillMaxSize()
                            .background(rootBg)
                            .graphicsLayer {
                                scaleX = if (reduceMotion) 1f else 1f - .06f * overlayProgress()
                                scaleY = scaleX
                            },
                    ) {
                        if (showChromeNav && metrics.useRail) {
                            ProvideColors(chromeColors) {
                                GlassNavigationRail(
                                    selected = selected,
                                    items = navigation.items,
                                    onSelect = selectDock,
                                    backdrop = null,
                                    onSearch = if (music == null) ({ nav.navigate("search") }) else null,
                                    searchIcon = { on -> YMTabIcon(YMTabGlyph.SEARCH, size = 20.dp, active = on) },
                                )
                            }
                        }
                        CompositionLocalProvider(LocalBottomInset provides bottomPadding + contentChrome.occupied, LocalDockScroll provides scroll) {
                        NavHost(
                            nav,
                            startDestination = "home",
                            modifier = Modifier.weight(1f).fillMaxHeight()
                                .then(if (coveredHome == null) Modifier.nestedScroll(scroll) else Modifier).then(
                                if (metrics.useRail || !com.iduanju.jiebudiao.ui.components.GlassRenderSafety.canUseBackdropBlur) Modifier else Modifier.glassBackdropSource(rootBackdrop, rootBg)
                            ),
                            // Directional tab transitions + continuity push/pop (respects LocalReduceMotion).
                            // Keep underlying page 100% opaque when popping back from dark player / manga reader.
                            enterTransition = {
                                val from = initialState.destination.route
                                val to = targetState.destination.route
                                when {
                                    to == Routes.DETAIL -> Motion.videoEnter(reduceMotion)
                                    to in RootRoutes -> Motion.tabEnter(tabDirection(tabRoutes, from, to), reduceMotion)
                                    else -> Motion.pagePushEnter(reduceMotion)
                                }
                            },
                            exitTransition = {
                                val from = initialState.destination.route
                                val to = targetState.destination.route
                                when {
                                    to == Routes.DETAIL -> androidx.compose.animation.ExitTransition.KeepUntilTransitionsFinished
                                    to in RootRoutes -> {
                                        Motion.tabExit(tabDirection(tabRoutes, from, to), reduceMotion)
                                    }
                                    Routes.isImmersive(to) -> androidx.compose.animation.ExitTransition.None
                                    else -> Motion.pagePushExit(reduceMotion)
                                }
                            },
                            popEnterTransition = {
                                val from = initialState.destination.route
                                val to = targetState.destination.route
                                when {
                                    from == Routes.DETAIL -> androidx.compose.animation.EnterTransition.None
                                    from in RootRoutes -> {
                                        Motion.tabEnter(tabDirection(tabRoutes, from, to), reduceMotion)
                                    }
                                    Routes.isImmersive(from) -> androidx.compose.animation.EnterTransition.None
                                    else -> Motion.pagePopEnter(reduceMotion)
                                }
                            },
                            popExitTransition = {
                                val from = initialState.destination.route
                                val to = targetState.destination.route
                                when {
                                    from == Routes.DETAIL -> Motion.videoExit(reduceMotion)
                                    from in RootRoutes -> Motion.tabExit(tabDirection(tabRoutes, from, to), reduceMotion)
                                    else -> Motion.pagePopExit(reduceMotion)
                                }
                            },
                        ) {
                            themedPage("home") {
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                    HomeScreen(
                                        onOpenDetail = { nav.navigate(Routes.detail(it)) },
                                        onSearch = { nav.navigate("search") },
                                        onPlay = { nav.navigate(Routes.player(it, 0)) },
                                        onOpenManga = { nav.navigate("manga/" + android.net.Uri.encode(it)) },
                                        onImmersiveChanged = { novelImmersive = it },
                                    )
                                }
                            }
                            themedPage("tvbox") {
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                    com.iduanju.jiebudiao.tvbox.TVBoxHubScreen(
                                        onOpenConfig = { nav.navigate("tvbox/config") },
                                        onOpenDetail = { sid -> nav.navigate(Routes.detail(sid)) },
                                        onPlay = { sid, ep -> nav.navigate(Routes.player(sid, ep)) },
                                    )
                                }
                            }
                            themedPage("tvbox/config") { com.iduanju.jiebudiao.tvbox.TVBoxConfigScreen(onBack = { nav.popBackStack() }) }
                            themedPage("search") {
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                    SearchScreen(
                                        onOpenDetail = { nav.navigate(Routes.detail(it)) },
                                        onBack = { nav.popBackStack() },
                                    )
                                }
                            }
                            themedPage(
                                "category?source={source}",
                                arguments = listOf(navArgument("source") { defaultValue = "" }),
                            ) {
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                    CategoryScreen(
                                        onOpenDetail = { nav.navigate(Routes.detail(it)) },
                                        onSearch = { nav.navigate("search") },
                                        onBack = { nav.popBackStack() },
                                    )
                                }
                            }
                            themedPage("library/history") {
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                    com.iduanju.jiebudiao.ui.library.WatchHistoryScreen(
                                        onBack = { nav.popBackStack() },
                                        onHome = goHome,
                                        onOpenDetail = { nav.navigate(Routes.detail(it)) },
                                        onPlay = { nav.navigate(Routes.resume(it)) },
                                    )
                                }
                            }
                            themedPage("library/favorites") {
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                    com.iduanju.jiebudiao.ui.library.LibraryListScreen(
                                        onBack = { nav.popBackStack() },
                                        onOpenDetail = { nav.navigate(Routes.detail(it)) },
                                        onPlay = { sid, ep -> nav.navigate(Routes.player(sid, ep)) },
                                    )
                                }
                            }
                        themedPage("profile") { ProfileScreen() }
                        themedPage("webdav") { com.iduanju.jiebudiao.ui.profile.WebDAVSyncScreen(onBack = { nav.popBackStack() }) }
                        themedPage("profile-storage") { com.iduanju.jiebudiao.ui.profile.StorageScreen { nav.popBackStack() } }
                        themedPage("profile-about") { com.iduanju.jiebudiao.ui.profile.AboutScreen { nav.popBackStack() } }
                        themedPage("hongguo-login") { com.iduanju.jiebudiao.ui.profile.HongguoLoginScreen(onBack = { nav.popBackStack() }) }
                        themedPage("sources") { com.iduanju.jiebudiao.ui.profile.NavigationSettingsScreen(hostDock) { nav.popBackStack() } }
                        themedPage("plugins") { com.iduanju.jiebudiao.ui.profile.PluginsScreen(onBack = { nav.popBackStack() }) }
                        themedPage("content-filter") { com.iduanju.jiebudiao.ui.profile.ContentFilterScreen(onBack = { nav.popBackStack() }) }
                        themedPage("playback-settings") { com.iduanju.jiebudiao.ui.profile.PlaybackSettingsScreen(onBack = { nav.popBackStack() }) }
                        composable("novel") { com.iduanju.jiebudiao.novel.NovelScreen(onBack = { nav.popBackStack() }, embedded = true, isRootTab = true, onFullScreenChange = { novelImmersive = it }) }
                        themedPage("music") { entry -> MusicHomePage(musicHomeModel(entry)) }
                        themedPage("music/search") { entry ->
                            val owner = remember(entry) {
                                nav.currentBackStack.value.lastOrNull { it.destination.route == "music" } ?: entry
                            }
                            MusicHomePage(musicHomeModel(owner)) { nav.popBackStack() }
                        }
                        themedPage("music/recommendations?src={src}", arguments = listOf(navArgument("src") { defaultValue = "" })) { entry ->
                            val owner = remember(entry) { nav.previousBackStackEntry ?: entry }
                            com.iduanju.jiebudiao.music.RecommendedPlaylists(musicHomeModel(owner), entry.arguments?.getString("src").orEmpty()) {
                                nav.popBackStack()
                            }
                        }
                        themedPage("music/charts?src={src}", arguments = listOf(navArgument("src") { defaultValue = "" })) { entry ->
                            val owner = remember(entry) { nav.previousBackStackEntry ?: entry }
                            MusicCollectionScreen(musicHomeModel(owner), entry.arguments?.getString("src").orEmpty()) { nav.popBackStack() }
                        }
                        themedPage("music/archive") { entry ->
                            val owner = remember(entry) { nav.previousBackStackEntry ?: entry }
                            MusicCollectionScreen(musicHomeModel(owner), null) { nav.popBackStack() }
                        }
                        themedPage("audiobook") {
                            com.iduanju.jiebudiao.audiobook.AudiobookHomeScreen()
                        }
                        val playSportsLine: (String, String, String) -> Unit = { pid, mid, lineId ->
                            val sid = com.iduanju.jiebudiao.data.Catalog.sportsSeriesId(pid, mid)
                            nav.navigate(Routes.player(sid, 1) + "?sportsLine=" + android.net.Uri.encode(lineId))
                        }
                        val openSportsGame: (com.iduanju.jiebudiao.ui.sports.SportsCluster, String) -> Unit = { game, date ->
                            val row = game.primary
                            nav.navigate(Routes.sportsMatch(row.source.pluginId, row.match.id, row.match.leagueId, date))
                            nav.currentBackStackEntry?.let { entry ->
                                androidx.lifecycle.ViewModelProvider(entry)[com.iduanju.jiebudiao.ui.sports.SportsFixtureSelection::class.java].select(game)
                            }
                        }
                        themedPage("sports") { entry ->
                            com.iduanju.jiebudiao.ui.sports.SportsHomeStateScreen(
                                owner = remember(entry) { nav.getBackStackEntry(nav.graph.id) },
                                onInstall = { nav.navigate("plugins") },
                                onOpenReplays = { nav.navigate(Routes.sportsReplays(it)) },
                                onPlayLine = playSportsLine,
                                onOpenLeague = { pid, lid, date -> nav.navigate(Routes.sportsLeague(pid, lid, date)) },
                                onOpenStandings = { pid, lid -> nav.navigate(Routes.sportsStandings(pid, lid)) },
                                onOpenNewsList = { nav.navigate(Routes.sportsNewsList(it)) },
                                onOpenGame = openSportsGame,
                                onOpenTeam = { pid, tid, lid -> nav.navigate(Routes.sportsTeam(pid, tid, lid)) },
                                onOpenSchedule = { ids, date -> nav.navigate(Routes.sportsSchedule(ids, date)) },
                                onOpenMatch = { pid, mid, lid -> nav.navigate(Routes.sportsMatch(pid, mid, lid)) },
                                onOpenNews = { pid, nid, lid -> nav.navigate(Routes.sportsNews(pid, nid, lid)) },
                            )
                        }
                        themedPage("sports/bulletin?leagues={leagues}") { entry ->
                            com.iduanju.jiebudiao.ui.sports.SportsMultiNewsScreen(
                                leagueIds = Routes.sportsLeagueIds(entry.arguments?.getString("leagues")),
                                onBack = { nav.popBackStack() },
                                onOpenNews = { pid, nid, lid -> nav.navigate(Routes.sportsNews(pid, nid, lid)) },
                            )
                        }
                        themedPage("sports/schedule?leagues={leagues}&date={date}") { entry ->
                            com.iduanju.jiebudiao.ui.sports.SportsScheduleScreen(
                                leagueIds = Routes.sportsLeagueIds(entry.arguments?.getString("leagues")),
                                initialDate = entry.arguments?.getString("date"),
                                onBack = { nav.popBackStack() },
                                onOpenMatch = openSportsGame,
                                onPlayLine = playSportsLine,
                            )
                        }
                        themedPage("sports/replays?leagues={leagues}") { entry ->
                            com.iduanju.jiebudiao.ui.sports.SportsReplaysScreen(
                                leagueIds = Routes.sportsLeagueIds(entry.arguments?.getString("leagues")),
                                onBack = { nav.popBackStack() },
                                onInstall = { nav.navigate("plugins") },
                                onOpenMatch = { pid, mid, lid -> nav.navigate(Routes.sportsMatch(pid, mid, lid)) },
                                onPlayLine = playSportsLine,
                            )
                        }
                        themedPage("sports/league/{pluginId}/{leagueId}?tab={tab}&date={date}",
                            arguments = listOf(navArgument("tab") { defaultValue = "matches" }, navArgument("date") { nullable = true; defaultValue = null }),
                        ) { entry ->
                            com.iduanju.jiebudiao.ui.sports.SportsStateDestinationScreen(
                                pluginId = entry.arguments?.getString("pluginId").orEmpty(),
                                leagueId = entry.arguments?.getString("leagueId"),
                                matchId = null,
                                initialTab = entry.arguments?.getString("tab") ?: "matches",
                                initialDate = entry.arguments?.getString("date"),
                                onBack = { nav.popBackStack() },
                                onPlayLine = playSportsLine,
                                onOpenMatch = openSportsGame,
                                onOpenTeam = { pid, tid, lid -> nav.navigate(Routes.sportsTeam(pid, tid, lid)) },
                                onOpenPlayer = { pid, plid, tid, lid -> nav.navigate(Routes.sportsPlayer(pid, plid, tid, lid)) },
                                onOpenNews = { pid, nid, lid -> nav.navigate(Routes.sportsNews(pid, nid, lid)) },
                            )
                        }
                        themedPage(
                            "sports/match/{pluginId}/{matchId}?leagueId={leagueId}&date={date}",
                            arguments = listOf(navArgument("leagueId") { nullable = true; defaultValue = null },
                                navArgument("date") { nullable = true; defaultValue = null }),
                        ) { entry ->
                            com.iduanju.jiebudiao.ui.sports.SportsStateDestinationScreen(
                                pluginId = entry.arguments?.getString("pluginId").orEmpty(),
                                leagueId = entry.arguments?.getString("leagueId"),
                                matchId = entry.arguments?.getString("matchId"),
                                initialDate = entry.arguments?.getString("date"),
                                onBack = { nav.popBackStack() },
                                onPlayLine = playSportsLine,
                                onOpenMatch = openSportsGame,
                                onOpenTeam = { pid, tid, lid -> nav.navigate(Routes.sportsTeam(pid, tid, lid)) },
                                onOpenPlayer = { pid, plid, tid, lid -> nav.navigate(Routes.sportsPlayer(pid, plid, tid, lid)) },
                                onOpenNews = { pid, nid, lid -> nav.navigate(Routes.sportsNews(pid, nid, lid)) },
                            )
                        }
                        themedPage(
                            "sports/team/{pluginId}/{teamId}?leagueId={leagueId}",
                            arguments = listOf(navArgument("leagueId") { nullable = true; defaultValue = null }),
                        ) { entry ->
                            com.iduanju.jiebudiao.ui.sports.SportsTeamScreen(
                                pluginId = entry.arguments?.getString("pluginId").orEmpty(),
                                teamId = entry.arguments?.getString("teamId").orEmpty(),
                                leagueId = entry.arguments?.getString("leagueId"),
                                onBack = { nav.popBackStack() },
                                onOpenMatch = { pid, mid, lid -> nav.navigate(Routes.sportsMatch(pid, mid, lid)) },
                                onOpenPlayer = { pid, plid, tid, lid -> nav.navigate(Routes.sportsPlayer(pid, plid, tid, lid)) },
                                onOpenNews = { pid, nid, lid -> nav.navigate(Routes.sportsNews(pid, nid, lid)) },
                                onOpenReplays = { nav.navigate(Routes.sportsReplays(it)) },
                                onInstall = { nav.navigate("plugins") },
                                onPlayLine = playSportsLine,
                            )
                        }
                        themedPage(
                            "sports/player/{pluginId}/{playerId}?teamId={teamId}&leagueId={leagueId}",
                            arguments = listOf(
                                navArgument("teamId") { nullable = true; defaultValue = null },
                                navArgument("leagueId") { nullable = true; defaultValue = null },
                            ),
                        ) { entry ->
                            com.iduanju.jiebudiao.ui.sports.SportsPlayerScreen(
                                pluginId = entry.arguments?.getString("pluginId").orEmpty(),
                                playerId = entry.arguments?.getString("playerId").orEmpty(),
                                teamId = entry.arguments?.getString("teamId"),
                                leagueId = entry.arguments?.getString("leagueId"),
                                onBack = { nav.popBackStack() },
                            )
                        }
                        themedPage(
                            "sports/news/{pluginId}/{newsId}?leagueId={leagueId}",
                            arguments = listOf(navArgument("leagueId") { nullable = true; defaultValue = null }),
                        ) { entry ->
                            com.iduanju.jiebudiao.ui.sports.SportsNewsScreen(
                                pluginId = entry.arguments?.getString("pluginId").orEmpty(),
                                newsId = entry.arguments?.getString("newsId").orEmpty(),
                                leagueId = entry.arguments?.getString("leagueId"),
                                onBack = { nav.popBackStack() },
                            )
                        }
                        themedPage(
                            "audiobook/library?tab={tab}&manage={manage}&source={source}&filter={filter}",
                            arguments = listOf(
                                navArgument("tab") { defaultValue = "history" },
                                navArgument("manage") { defaultValue = "" },
                                navArgument("source") { defaultValue = "" },
                                navArgument("filter") { defaultValue = "" },
                            ),
                        ) { entry ->
                            com.iduanju.jiebudiao.audiobook.AudiobookLibraryScreen(
                                onBack = { nav.popBackStack() },
                                initialFavorites = entry.arguments?.getString("tab") == "favorites",
                                initialManagedKey = entry.arguments?.getString("manage").orEmpty(),
                                sourceId = entry.arguments?.getString("source").orEmpty(),
                                filter = entry.arguments?.getString("filter").orEmpty(),
                            )
                        }
                        themedPage("audiobook/search?q={q}&source={source}&current={current}",
                            arguments = listOf("q", "source", "current").map { navArgument(it) { defaultValue = "" } },
                        ) { e ->
                            com.iduanju.jiebudiao.audiobook.AudiobookSearchScreen(
                                initialQuery = e.arguments?.getString("q").orEmpty(),
                                sourceId = e.arguments?.getString("source").orEmpty(),
                                initialCurrentOnly = e.arguments?.getString("current") == "true",
                                onBack = { nav.popBackStack() },
                            )
                        }
                        themedPage(
                            "audiobook/book/{pluginId}/{bookId}?directory={directory}&chapter={chapter}",
                            arguments = listOf(
                                navArgument("directory") { type = NavType.BoolType; defaultValue = false },
                                navArgument("chapter") { defaultValue = "" },
                            ),
                        ) { e ->
                            com.iduanju.jiebudiao.audiobook.AudiobookDetailScreen(
                                pluginId = e.arguments?.getString("pluginId").orEmpty(),
                                bookId = e.arguments?.getString("bookId").orEmpty(),
                                openDirectory = e.arguments?.getBoolean("directory") == true,
                                initialChapterId = e.arguments?.getString("chapter").orEmpty(),
                                onBack = { nav.popBackStack() },
                            )
                        }
                        themedPage("audiobook/player") {
                            LaunchedEffect(Unit) {
                                audiobookPlayer.showPlayer = audiobookPlayer.book != null
                                nav.navigate("audiobook") {
                                    popUpTo("audiobook/player") { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                            com.iduanju.jiebudiao.audiobook.AudiobookHomeScreen()
                        }
                        themedPage(
                            "music/daily?src={src}",
                            arguments = listOf(navArgument("src") { defaultValue = "" }),
                        ) { entry ->
                            val owner = remember(entry) { nav.previousBackStackEntry ?: entry }
                            val model = musicHomeModel(owner)
                            com.iduanju.jiebudiao.music.MusicDailyRecScreen(model, entry.arguments?.getString("src").orEmpty()) {
                                nav.popBackStack()
                            }
                        }
                        for (page in M5Page.entries) {
                            val route = page.sourceRoute ?: continue
                            themedPage(route) {
                                com.iduanju.jiebudiao.music.MusicSettingsScreen(page) { nav.popBackStack() }
                            }
                        }
                        themedPage(
                            "music/artist?name={name}&id={id}&src={src}&cover={cover}",
                            arguments = listOf("name", "id", "src", "cover").map { navArgument(it) { defaultValue = "" } },
                        ) { e ->
                            val args = requireNotNull(e.arguments)
                            com.iduanju.jiebudiao.music.MusicArtistDetailScreen(
                                name = args.getString("name").orEmpty(),
                                artistId = args.getString("id")?.takeIf { it.isNotBlank() },
                                sourceId = args.getString("src").orEmpty().ifBlank { "netease" },
                                coverHint = args.getString("cover").orEmpty(),
                                onBack = { nav.popBackStack() },
                            )
                        }
                        themedPage(
                            "music/album?name={name}&id={id}&artist={artist}&aid={aid}&src={src}&cover={cover}",
                            arguments = listOf("name", "id", "artist", "aid", "src", "cover").map { navArgument(it) { defaultValue = "" } },
                        ) { e ->
                            val args = requireNotNull(e.arguments)
                            com.iduanju.jiebudiao.music.MusicAlbumDetailScreen(
                                name = args.getString("name").orEmpty(),
                                albumId = args.getString("id")?.takeIf { it.isNotBlank() },
                                artist = args.getString("artist").orEmpty(),
                                artistId = args.getString("aid")?.takeIf { it.isNotBlank() },
                                sourceId = args.getString("src").orEmpty().ifBlank { "netease" },
                                coverHint = args.getString("cover").orEmpty(),
                                onBack = { nav.popBackStack() },
                            )
                        }
                        themedPage("music/chart/{id}") { e ->
                            val owner = remember(e) {
                                nav.currentBackStack.value.lastOrNull { it.destination.route == "music" } ?: e
                            }
                            val chartId = android.net.Uri.decode(e.arguments?.getString("id").orEmpty())
                            val chart = com.iduanju.jiebudiao.music.MusicProviderHub.findCachedChart(chartId)
                            com.iduanju.jiebudiao.music.MusicChartScreen(musicHomeModel(owner), chart) { nav.popBackStack() }
                        }
                        themedPage("music/playlist/{id}") { e ->
                            val plId = android.net.Uri.decode(e.arguments?.getString("id").orEmpty())
                            val pl = com.iduanju.jiebudiao.IdjApp.instance.musicStore.findPlaylistById(plId)
                            com.iduanju.jiebudiao.music.MusicPlaylistScreen(pl) { nav.popBackStack() }
                        }
                        themedPage("actorRank") { com.iduanju.jiebudiao.ui.profile.ActorRankScreen(onBack = { nav.popBackStack() }) }
                        themedPage("actor/{id}?name={name}&avatar={avatar}&role={role}&intro={intro}&pluginId={pluginId}",
                            arguments = listOf("name", "avatar", "role", "intro", "pluginId").map { navArgument(it) { defaultValue = "" } }) { entry ->
                            val args = requireNotNull(entry.arguments)
                            val actor = com.iduanju.jiebudiao.core.hongguo.HGCelebrity(
                                requireNotNull(args.getString("id")),
                                args.getString("name").orEmpty(), args.getString("avatar").orEmpty(),
                                args.getString("role").orEmpty(), args.getString("intro").orEmpty(),
                                pluginId = args.getString("pluginId").orEmpty().ifEmpty { null },
                            )
                            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                com.iduanju.jiebudiao.ui.profile.ActorProfileScreen(actor, onBack = { nav.popBackStack() }, onOpen = { nav.navigate(Routes.detail(it)) })
                            }
                        }
                        themedPage(
                            "actorSearch/{name}?source={source}",
                            arguments = listOf(navArgument("source") { defaultValue = "" }),
                        ) { e ->
                            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                SearchScreen(
                                    onOpenDetail = { nav.navigate(Routes.detail(it)) },
                                    initialQuery = e.arguments!!.getString("name")!!,
                                    initialSource = e.arguments?.getString("source").orEmpty(),
                                    onBack = { nav.popBackStack() },
                                )
                            }
                        }
                        themedPage("board/{genre}/{sub}") { e ->
                            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                com.iduanju.jiebudiao.ui.category.BoardScreen(
                                    com.iduanju.jiebudiao.ui.home.BoardSpec.Hongguo(
                                        com.iduanju.jiebudiao.core.hongguo.HGRankGenre.valueOf(e.arguments!!.getString("genre")!!),
                                        com.iduanju.jiebudiao.core.hongguo.HGRankSub.valueOf(e.arguments!!.getString("sub")!!),
                                    ),
                                    onBack = { nav.popBackStack() },
                                    onOpenDetail = { nav.navigate(Routes.detail(it)) },
                                )
                            }
                        }
                        themedPage("plugin-board/{pid}/{cid}/{title}/{isRank}") { e ->
                            val a = requireNotNull(e.arguments)
                            val spec = com.iduanju.jiebudiao.ui.home.BoardSpec.Plugin(
                                pluginId = android.net.Uri.decode(a.getString("pid").orEmpty()),
                                catId = android.net.Uri.decode(a.getString("cid").orEmpty()),
                                title = android.net.Uri.decode(a.getString("title").orEmpty()),
                                isRank = a.getString("isRank") == "true",
                            )
                            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                com.iduanju.jiebudiao.ui.category.BoardScreen(spec, onBack = { nav.popBackStack() }, onOpenDetail = { nav.navigate(Routes.detail(it)) })
                            }
                        }
                        themedPage(Routes.DETAIL, arguments = listOf(navArgument("sid") { type = NavType.StringType })) { e ->
                            val sid = e.arguments!!.getString("sid")!!
                            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                DetailScreen(
                                    seriesId = sid,
                                    onBack = { nav.popBackStack() },
                                    onPlay = { s, ep -> nav.navigate(Routes.player(s, ep)) },
                                    onPlayFromBeginning = { s, ep -> nav.navigate(Routes.fromBeginning(s, ep)) },
                                    onOpenSeries = { nav.navigate(Routes.detail(it)) },
                                )
                            }
                        }
                        themedPage("manga/{id}") { e -> com.iduanju.jiebudiao.manga.MangaDetailScreen(e.arguments!!.getString("id")!!, onBack = { nav.popBackStack() },
                                onRead = { id, chapter, page -> nav.navigate("mangaRead/${android.net.Uri.encode(id)}/${android.net.Uri.encode(chapter)}/$page") }) }
                        themedPage("mangaRead/{id}/{chapter}/{p}", arguments = listOf(navArgument("p") { type = NavType.IntType })) { entry ->
                            val args = requireNotNull(entry.arguments)
                            com.iduanju.jiebudiao.manga.MangaReaderScreen(args.getString("id")!!, args.getString("chapter")!!, args.getInt("p"), onBack = { nav.popBackStack() }) }
                        for (pattern in listOf(Routes.PLAYER, Routes.FROM_START)) {
                            val fromStart = pattern == Routes.FROM_START
                            composable(
                                pattern,
                                arguments = buildList {
                                    add(navArgument("sid") { type = NavType.StringType })
                                    add(navArgument("ep") { type = NavType.IntType })
                                    if (!fromStart) add(navArgument("sportsLine") { type = NavType.StringType; nullable = true; defaultValue = null })
                                },
                                enterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(if (reduceMotion) Motion.REDUCED_FADE else 180)) },
                                exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(if (reduceMotion) Motion.REDUCED_FADE else 160)) },
                                popEnterTransition = { androidx.compose.animation.EnterTransition.None },
                                popExitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(if (reduceMotion) Motion.REDUCED_FADE else 160)) },
                            ) { entry ->
                                val args = entry.arguments!!
                                PlayerScreen(
                                    seriesId = args.getString("sid")!!,
                                    startEp = args.getInt("ep"),
                                    startLineId = args.getString("sportsLine"),
                                    forceStartFromBeginning = fromStart,
                                    onBack = { nav.popBackStack() },
                                    onSwitchSeries = { sid -> nav.navigate(Routes.player(sid, 0)) { popUpTo(pattern) { inclusive = true } } },
                                )
                            }
                        }
                    }
                    }

                    }

                    // Mode c backdrop dim (30% dim synchronized with full music player open & drag-dismiss)
                    Spacer(Modifier.fillMaxSize().drawBehind {
                        val progress = overlayProgress()
                        if (progress > .001f) drawRect(Color.Black, alpha = .30f * progress)
                    })

                    ProvideColors(chromeColors) {
                        BottomChrome(chrome, scroll, navigation, selected, selectDock,
                            Modifier.align(if (metrics.useRail) Alignment.BottomEnd else Alignment.BottomCenter)
                                .padding(end = if (metrics.useRail) 20.dp else 0.dp))
                        GlassToastHost(Modifier.align(Alignment.BottomCenter)
                            .padding(start = 20.dp, end = 20.dp, bottom = bottomPadding + chrome.occupied), backdrop = null)
                    }
                    com.iduanju.jiebudiao.music.MusicNowPlayingOverlay(
                        onDismissDragProgress = { musicDragDismissFraction = it },
                    )
                    com.iduanju.jiebudiao.audiobook.AudiobookPlayerOverlay(onDismissDragProgress = { audiobookDragDismissFraction = it })
                    if (updater.offer != null) ProvideColors(homeSkin.base) { com.iduanju.jiebudiao.update.UpdateDialog(updater) }
                    com.iduanju.jiebudiao.ui.components.SiteVerifyHostOverlay()
                }
            }
        }
    }
}

@Composable
private fun destinationColors(route: String): IdjColors = when (route.substringBefore('/').substringBefore('?')) {
    "home", "detail", "profile" -> homeSkin.base
    "search", "actorSearch", "actor", "category" -> homeSkin.video
    "actorRank", "board", "plugin-board", "tvbox" -> homeSkin.legacyVideo
    "hongguo-login" -> homeSkin.legacyProfile
    "manga" -> homeSkin.legacyNovel
    "mangaRead" -> mediaColors
    "library" -> if (route == "library/favorites") homeSkin.collection else homeSkin.profile
    "music" -> when (route.substringAfter('/', "").substringBefore('/').substringBefore('?')) {
        "archive", "playlist" -> homeSkin.musicLibrary
        "search", "artist", "album" -> homeSkin.musicSearch
        "settings" -> homeSkin.musicSettings
        else -> homeSkin.music
    }
    "novel" -> homeSkin.novel
    "audiobook" -> when (route.substringAfter('/', "").substringBefore('/').substringBefore('?')) {
        "library" -> homeSkin.audioLibrary
        "search" -> homeSkin.audioSearch
        "book" -> homeSkin.audioDetailPage
        else -> homeSkin.audio
    }
    "sources" -> homeSkin.navigation
    "webdav" -> homeSkin.sync
    "playback-settings", "profile-storage" -> homeSkin.collection
    "plugins", "content-filter", "profile-about" -> homeSkin.profile
    "sports" -> homeSkin.sports
    else -> IdjThemeColors
}

private fun NavGraphBuilder.themedPage(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable androidx.compose.animation.AnimatedContentScope.(NavBackStackEntry) -> Unit,
) {
    composable(route, arguments) { entry -> ProvideColors(destinationColors(route)) { content(entry) } }
}

@Composable
private fun musicHomeModel(entry: NavBackStackEntry): MusicHomeViewModel =
    viewModel(viewModelStoreOwner = entry, key = "music-home")

private fun dockNavigation(routes: List<String>, inMusic: Boolean): DockNavigation {
    val host: List<DockItem> = routes.map { target ->
        when (target) {
            "home" -> musicDockItem(MusicGlyph.Home)
            "tvbox" -> dockIcon("TVBox", Icons.Filled.LiveTv, Icons.Outlined.LiveTv)
            "music" -> dockIcon("音乐", Icons.Filled.MusicNote, Icons.Outlined.MusicNote)
            "novel" -> dockIcon("小说", Icons.AutoMirrored.Filled.MenuBook)
            "audiobook" -> dockIcon("听书", Icons.Filled.Headphones)
            "sports" -> dockIcon("赛事", Icons.Filled.EmojiEvents, Icons.Outlined.EmojiEvents)
            else -> dockIcon("我的", Icons.Filled.Person, Icons.Outlined.Person)
        }
    }
    val music = listOf(host.first()) + musicDockDestinations.map { target ->
        when (target) {
            MusicDestination.Discover -> musicDockItem(MusicGlyph.Discover)
            MusicDestination.Search -> musicDockItem(MusicGlyph.Search)
            MusicDestination.Library -> musicDockItem(MusicGlyph.Library)
            MusicDestination.Settings -> dockIcon("设置", Icons.Filled.Settings, Icons.Outlined.Settings)
        }
    }
    return DockNavigation(host, music, routes.indexOf("music"), inMusic)
}

private val musicDockDestinations = MusicDestination.entries

private fun dockIcon(label: String, image: androidx.compose.ui.graphics.vector.ImageVector,
                     outline: androidx.compose.ui.graphics.vector.ImageVector = image): DockItem =
    label to { active ->
        Icon(if (active) image else outline, null, Modifier.size(20.dp), tint = if (active) IdjThemeColors.accent else IdjThemeColors.secondary)
    }
