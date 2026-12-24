package com.iduanju.jiebudiao.ui

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.iduanju.jiebudiao.ui.components.YMTabGlyph
import com.iduanju.jiebudiao.ui.components.YMTabIcon
import com.iduanju.jiebudiao.ui.components.ymDockSurface
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.iduanju.jiebudiao.ui.category.CategoryScreen
import com.iduanju.jiebudiao.ui.components.GlassNavigationRail
import com.iduanju.jiebudiao.ui.components.GlassToastHost
import com.iduanju.jiebudiao.ui.components.GlassStyle
import com.iduanju.jiebudiao.ui.components.GlassStylePref
import com.iduanju.jiebudiao.ui.components.LayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalAnimatedVisibilityScope
import com.iduanju.jiebudiao.ui.components.LocalGlassBackdrop
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.LocalSharedTransitionScope
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.components.glassBackdropSource
import com.iduanju.jiebudiao.ui.components.glassSelectionLens
import com.iduanju.jiebudiao.ui.components.rememberGlassBackdrop
import com.iduanju.jiebudiao.ui.components.rememberSystemReduceMotion
import com.iduanju.jiebudiao.ui.detail.DetailScreen
import com.iduanju.jiebudiao.ui.home.HomeScreen
import com.iduanju.jiebudiao.ui.player.PlayerScreen
import com.iduanju.jiebudiao.ui.profile.ProfileScreen
import com.iduanju.jiebudiao.ui.search.SearchScreen
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The root tab pages: they cross-fade, everything else is pushed. */
private val RootRoutes = setOf("home", "tvbox", "category", "music", "novel", "audiobook", "sports", "profile")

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
fun RootScreen(initialRoute: String? = null) {
    val nav = rememberNavController()
    LaunchedEffect(initialRoute) {
        val to = initialRoute?.takeUnless { it == "home" } ?: return@LaunchedEffect
        nav.currentBackStackEntryFlow.first() // the graph is set while the first frame is laid out
        runCatching { nav.navigate(to) }
    }
    val updater = com.iduanju.jiebudiao.IdjApp.instance.updater
    val webdav = com.iduanju.jiebudiao.IdjApp.instance.webdav
    val rootScope = rememberCoroutineScope()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        // AGSL shaders compile on Frame 2+ asynchronously on RenderThread (and 120Hz frames are ~8ms each),
        // so wait 5 frames + 1.2s of live UI before marking GPU glass/blur effects healthy for this OS build.
        repeat(5) { androidx.compose.runtime.withFrameNanos { } }
        kotlinx.coroutines.delay(1_200)
        com.iduanju.jiebudiao.ui.components.GlassRenderSafety.markStartupRenderHealthy()
    }
    LaunchedEffect(Unit) { updater.autoCheck() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(2_200)
        webdav.autoSyncIfNeeded()
    }
    DisposableEffect(lifecycleOwner, webdav) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                com.iduanju.jiebudiao.music.AppAudioArbiter.appInForeground = true
            } else if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                com.iduanju.jiebudiao.music.AppAudioArbiter.appInForeground = false
                rootScope.launch { webdav.autoSyncIfNeeded() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    // The first player opens without paying for codec lists and native libraries on the main thread.
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1_500)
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
    var tab by remember { mutableIntStateOf(0) }
    var novelImmersive by remember { mutableStateOf(false) }
    // Dock collapse: HomeScreen reports collapse only while its feed is
    // pinned and actively scrolling down (spec §三.4: scrolling back up or
    // settling re-expands), and registers the feed's scroll-to-top. The
    // collapse itself is gated on route == "home" at the dock call site, so leaving home
    // restores the full dock immediately and the signal cannot leak onto
    // other root pages. The tablet rail never collapses (assumption: the
    // spec's left-bottom circle is a phone-dock behaviour; the rail is
    // already a slim side strip and keeps its search entry).
    var homeDockCollapsed by remember { mutableStateOf(false) }
    var homeScrollToTop by remember { mutableStateOf<(() -> Unit)?>(null) }
    val onHomeFeedScrolledChanged = remember { { collapsed: Boolean -> homeDockCollapsed = collapsed } }
    val onRegisterHomeScrollToTop = remember { { cb: (() -> Unit)? -> homeScrollToTop = cb } }
    val back = nav.currentBackStackEntryAsState().value
    val route = back?.destination?.route ?: "home"
    val activeTab = tabRoutes.indexOf(route).takeIf { it >= 0 } ?: tab.coerceIn(0, (tabRoutes.size - 1).coerceAtLeast(0))
    LaunchedEffect(activeTab) { tab = activeTab }
    // No hidden-tab bounce guard here: hiding a bottom tab (music/novel/tvbox/audiobook)
    // only removes its tab entry, the page itself stays reachable from 我的 via
    // LocalNavigate (TabNavigateHidden lands on e.g. [home, novel]). A guard that
    // navigates home whenever route is a hidden root page would fire right after that
    // explicit navigation and bounce the user back to 首页, making the entry dead.
    val atRoot = route in RootRoutes
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val metrics = remember(maxWidth, maxHeight, cfg.smallestScreenWidthDp) {
            LayoutMetrics(
                widthDp = maxWidth.value.toInt(),
                heightDp = maxHeight.value.toInt(),
                smallestWidthDp = cfg.smallestScreenWidthDp,
            )
        }
        val musicPlayer = com.iduanju.jiebudiao.IdjApp.instance.musicPlayer
        val audiobookPlayer = com.iduanju.jiebudiao.IdjApp.instance.audiobookPlayer
        val showChromeNav = atRoot && !((route == "home" || route == "novel") && novelImmersive)
        val navItems = buildList<Pair<String, @Composable (Boolean) -> Unit>> {
            add("首页" to { on -> YMTabIcon(YMTabGlyph.HOME, size = 21.dp, active = on) })
            if (showTVBoxTab) {
                add("TVBox" to { on -> YMTabIcon(YMTabGlyph.TVBOX, size = 21.dp, active = on) })
            }
            if (showMusicTab) {
                add("音乐" to { on -> YMTabIcon(YMTabGlyph.MUSIC, size = 21.dp, active = on) })
            }
            if (showNovelTab) {
                add("小说" to { on ->
                    Icon(
                        Icons.Filled.MenuBook,
                        contentDescription = null,
                        tint = if (on) IdjThemeColors.accent else IdjThemeColors.secondary,
                        modifier = Modifier.size(21.dp),
                    )
                })
            }
            if (showAudiobookTab) {
                add("听书" to { on ->
                    Icon(androidx.compose.material.icons.Icons.Filled.Headphones, null,
                        tint = if (on) IdjThemeColors.accent else IdjThemeColors.secondary,
                        modifier = Modifier.size(21.dp))
                })
            }
            if (showSportsTab) {
                add("赛事" to { on ->
                    YMTabIcon(YMTabGlyph.SPORTS, size = 21.dp, active = on)
                })
            }
            add("我的" to { on -> YMTabIcon(YMTabGlyph.PROFILE, size = 21.dp, active = on) })
        }
        val goHome: () -> Unit = {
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
            tab = tabRoutes.indexOf(nav.currentBackStackEntry?.destination?.route).takeIf { it >= 0 } ?: i
        }

        // "home/manga" switches to the 首页 tab and shows the manga page.
        // Root routes (我的 → 小说/听书 etc.) go through tab-switch semantics instead of a bare
        // push, which poisoned the back stack ([home, profile, novel]) so the 我的 tab could
        // only restore novel. See decideNavigate.
        val navigate: (String) -> Unit = { r ->
            val targetTabIdx = tabRoutes.indexOf(r)
            if (targetTabIdx >= 0) {
                onSelectTab(targetTabIdx)
            } else if (r == "home/music") {
                val musicIdx = tabRoutes.indexOf("music")
                if (musicIdx >= 0) onSelectTab(musicIdx) else nav.navigate("music")
            } else if (r == "home/manga") {
                com.iduanju.jiebudiao.ui.home.HomeJump.label = "漫画"
                tab = 0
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
        val effectiveMusicBackdrop = (musicOverlayOpenProgress * (1f - if (fullAudiobookVisible) audiobookDragDismissFraction else musicDragDismissFraction)).coerceIn(0f, 1f)

        val rootBg = if (route == "music" || route == "audiobook") com.iduanju.jiebudiao.music.YMColors.base else IdjThemeColors.bg
        val rootBackdrop = rememberGlassBackdrop(rootBg)

        @OptIn(ExperimentalSharedTransitionApi::class)
        SharedTransitionLayout(Modifier.fillMaxSize()) {
            androidx.compose.runtime.CompositionLocalProvider(
                LocalNavigate provides navigate,
                LocalLayoutMetrics provides metrics,
                LocalReduceMotion provides reduceMotion,
                LocalSharedTransitionScope provides this,
                LocalGlassBackdrop provides if (metrics.useRail || !com.iduanju.jiebudiao.ui.components.GlassRenderSafety.canUseBackdropBlur) null else rootBackdrop,
            ) {
                Box(Modifier.fillMaxSize()) {
                    Row(
                        Modifier
                            .fillMaxSize()
                            .background(rootBg)
                            .graphicsLayer {
                                if (!reduceMotion && effectiveMusicBackdrop > 0.001f) {
                                    val s = 1f - 0.06f * effectiveMusicBackdrop // scales smoothly to 0.94f
                                    scaleX = s
                                    scaleY = s
                                }
                            },
                    ) {
                        if (showChromeNav && metrics.useRail) {
                            GlassNavigationRail(
                                selected = tab,
                                items = navItems,
                                onSelect = onSelectTab,
                                backdrop = null,
                                onSearch = { nav.navigate("search") },
                                searchIcon = { on -> YMTabIcon(YMTabGlyph.SEARCH, size = 20.dp, active = on) },
                            )
                        }
                        NavHost(
                            nav,
                            startDestination = "home",
                            modifier = Modifier.weight(1f).fillMaxHeight().then(
                                if (metrics.useRail || !com.iduanju.jiebudiao.ui.components.GlassRenderSafety.canUseBackdropBlur) Modifier else Modifier.glassBackdropSource(rootBackdrop, rootBg)
                            ),
                            // Directional tab transitions + continuity push/pop (respects LocalReduceMotion).
                            // Keep underlying page 100% opaque when popping back from dark player / manga reader.
                            enterTransition = {
                                val from = initialState.destination.route
                                val to = targetState.destination.route
                                if (to in RootRoutes) {
                                    val dir = if (from in RootRoutes) {
                                        val fi = tabRoutes.indexOf(from)
                                        val ti = tabRoutes.indexOf(to)
                                        if (fi >= 0 && ti >= 0) (ti - fi).coerceIn(-1, 1) else 0
                                    } else 0
                                    Motion.tabEnter(dir, reduceMotion)
                                } else Motion.pagePushEnter(reduceMotion)
                            },
                            exitTransition = {
                                val from = initialState.destination.route
                                val to = targetState.destination.route
                                when {
                                    to in RootRoutes -> {
                                        val dir = if (from in RootRoutes) {
                                            val fi = tabRoutes.indexOf(from)
                                            val ti = tabRoutes.indexOf(to)
                                            if (fi >= 0 && ti >= 0) (ti - fi).coerceIn(-1, 1) else 0
                                        } else 0
                                        Motion.tabExit(dir, reduceMotion)
                                    }
                                    to?.startsWith("player/") == true || to?.startsWith("mangaRead/") == true -> androidx.compose.animation.ExitTransition.None
                                    else -> Motion.pagePushExit(reduceMotion)
                                }
                            },
                            popEnterTransition = {
                                val from = initialState.destination.route
                                val to = targetState.destination.route
                                when {
                                    from in RootRoutes -> {
                                        val dir = if (to in RootRoutes) {
                                            val fi = tabRoutes.indexOf(from)
                                            val ti = tabRoutes.indexOf(to)
                                            if (fi >= 0 && ti >= 0) (ti - fi).coerceIn(-1, 1) else 0
                                        } else 0
                                        Motion.tabEnter(dir, reduceMotion)
                                    }
                                    from?.startsWith("player/") == true || from?.startsWith("mangaRead/") == true -> androidx.compose.animation.EnterTransition.None
                                    else -> Motion.pagePopEnter(reduceMotion)
                                }
                            },
                            popExitTransition = {
                                val from = initialState.destination.route
                                val to = targetState.destination.route
                                if (from in RootRoutes) {
                                    val dir = if (to in RootRoutes) {
                                        val fi = tabRoutes.indexOf(from)
                                        val ti = tabRoutes.indexOf(to)
                                        if (fi >= 0 && ti >= 0) (ti - fi).coerceIn(-1, 1) else 0
                                    } else 0
                                    Motion.tabExit(dir, reduceMotion)
                                } else Motion.pagePopExit(reduceMotion)
                            },
                        ) {
                            composable("home") {
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                    HomeScreen(
                                        onOpenDetail = { nav.navigate(Routes.detail(it)) },
                                        onSearch = { nav.navigate("search") },
                                        onPlay = { nav.navigate(Routes.player(it, 0)) },
                                        onOpenManga = { nav.navigate("manga/" + android.net.Uri.encode(it)) },
                                        onImmersiveChanged = { novelImmersive = it },
                                        onFeedScrolledChanged = onHomeFeedScrolledChanged,
                                        onRegisterScrollToTop = onRegisterHomeScrollToTop,
                                    )
                                }
                            }
                            composable("tvbox") {
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                    com.iduanju.jiebudiao.tvbox.TVBoxHubScreen(
                                        onOpenConfig = { nav.navigate("tvbox/config") },
                                        onOpenDetail = { sid -> nav.navigate(Routes.detail(sid)) },
                                        onPlay = { sid, ep -> nav.navigate(Routes.player(sid, ep)) },
                                    )
                                }
                            }
                            composable("tvbox/config") { com.iduanju.jiebudiao.tvbox.TVBoxConfigScreen(onBack = { nav.popBackStack() }) }
                            composable("search") {
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                    SearchScreen(
                                        onOpenDetail = { nav.navigate(Routes.detail(it)) },
                                        onBack = { nav.popBackStack() },
                                    )
                                }
                            }
                            composable("category") {
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                    CategoryScreen(
                                        onOpenDetail = { nav.navigate(Routes.detail(it)) },
                                        onSearch = { nav.navigate("search") },
                                    )
                                }
                            }
                            composable("library/{kind}") { e ->
                                CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                    com.iduanju.jiebudiao.ui.library.LibraryListScreen(
                                        kind = e.arguments!!.getString("kind")!!,
                                        onBack = { nav.popBackStack() },
                                        onOpenDetail = { nav.navigate(Routes.detail(it)) },
                                        onPlay = { sid, ep -> nav.navigate(Routes.player(sid, ep)) },
                                    )
                                }
                            }
                        composable("profile") { ProfileScreen(onOpenDetail = { nav.navigate(Routes.detail(it)) }) }
                        composable("webdav") { com.iduanju.jiebudiao.ui.profile.WebDAVSyncScreen(onBack = { nav.popBackStack() }) }
                        composable("hongguo-login") { com.iduanju.jiebudiao.ui.profile.HongguoLoginScreen(onBack = { nav.popBackStack() }) }
                        composable("sources") { com.iduanju.jiebudiao.ui.profile.SourcesScreen(onBack = { nav.popBackStack() }) }
                        composable("plugins") { com.iduanju.jiebudiao.ui.profile.PluginsScreen(onBack = { nav.popBackStack() }) }
                        composable("content-filter") { com.iduanju.jiebudiao.ui.profile.ContentFilterScreen(onBack = { nav.popBackStack() }) }
                        composable("playback-settings") { com.iduanju.jiebudiao.ui.profile.PlaybackSettingsScreen(onBack = { nav.popBackStack() }) }
                        composable("novel") { com.iduanju.jiebudiao.novel.NovelScreen(onBack = { nav.popBackStack() }, embedded = true, isRootTab = true, onFullScreenChange = { novelImmersive = it }) }
                        composable("music") { com.iduanju.jiebudiao.music.MusicHomePage(isRootTab = true, onBack = { nav.popBackStack() }) }
                        composable("audiobook") { com.iduanju.jiebudiao.audiobook.AudiobookHomeScreen() }
                        composable("sports") {
                             com.iduanju.jiebudiao.ui.sports.SportsHomeStateScreen(
                                onInstall = { nav.navigate("plugins") },
                                onOpenLeague = { pid, lid -> nav.navigate(Routes.sportsLeague(pid, lid)) },
                                onOpenMatch = { pid, mid, lid -> nav.navigate(Routes.sportsMatch(pid, mid, lid)) },
                                 onOpenNews = { pid, nid, lid -> nav.navigate(Routes.sportsNews(pid, nid, lid)) },
                                 onOpenSection = { pid, lid, section -> nav.navigate(Routes.sportsLeague(pid, lid, section)) { launchSingleTop = true } },
                                 onOpenTeam = { pid, tid, lid -> nav.navigate(Routes.sportsTeam(pid, tid, lid)) },
                            )
                        }
                        composable("sports/league/{pluginId}/{leagueId}") { entry ->
                            com.iduanju.jiebudiao.ui.sports.SportsStateDestinationScreen(
                                pluginId = entry.arguments?.getString("pluginId").orEmpty(),
                                leagueId = entry.arguments?.getString("leagueId"),
                                matchId = null,
                                section = "matches",
                                homeStateOwner = remember(entry) { runCatching { nav.getBackStackEntry("sports") }.getOrDefault(entry) },
                                onOpenLeague = { pid, lid -> nav.navigate(Routes.sportsLeague(pid, lid)) { launchSingleTop = true } },
                                onOpenSection = { pid, lid, section -> nav.navigate(Routes.sportsLeague(pid, lid, section)) { launchSingleTop = true } },
                                onBack = { nav.popBackStack() },
                                onOpenMatch = { pid, mid, lid -> nav.navigate(Routes.sportsMatch(pid, mid, lid)) },
                                onOpenTeam = { pid, tid, lid -> nav.navigate(Routes.sportsTeam(pid, tid, lid)) },
                                onOpenPlayer = { pid, plid, tid, lid -> nav.navigate(Routes.sportsPlayer(pid, plid, tid, lid)) },
                                onOpenNews = { pid, nid, lid -> nav.navigate(Routes.sportsNews(pid, nid, lid)) },
                            )
                        }
                        composable(
                            "sports/league/{pluginId}/{leagueId}?section={section}",
                            arguments = listOf(navArgument("section") { defaultValue = "matches" }),
                        ) { entry ->
                            com.iduanju.jiebudiao.ui.sports.SportsStateDestinationScreen(
                                pluginId = entry.arguments?.getString("pluginId").orEmpty(),
                                leagueId = entry.arguments?.getString("leagueId"),
                                matchId = null,
                                section = entry.arguments?.getString("section") ?: "matches",
                                homeStateOwner = remember(entry) { runCatching { nav.getBackStackEntry("sports") }.getOrDefault(entry) },
                                onOpenLeague = { pid, lid -> nav.navigate(Routes.sportsLeague(pid, lid)) { launchSingleTop = true } },
                                onOpenSection = { pid, lid, section -> nav.navigate(Routes.sportsLeague(pid, lid, section)) { launchSingleTop = true } },
                                onBack = { nav.popBackStack() },
                                onOpenMatch = { pid, mid, lid -> nav.navigate(Routes.sportsMatch(pid, mid, lid)) },
                                onOpenTeam = { pid, tid, lid -> nav.navigate(Routes.sportsTeam(pid, tid, lid)) },
                                onOpenPlayer = { pid, plid, tid, lid -> nav.navigate(Routes.sportsPlayer(pid, plid, tid, lid)) },
                                onOpenNews = { pid, nid, lid -> nav.navigate(Routes.sportsNews(pid, nid, lid)) },
                            )
                        }
                        composable(
                            "sports/match/{pluginId}/{matchId}?leagueId={leagueId}",
                            arguments = listOf(navArgument("leagueId") { nullable = true; defaultValue = null }),
                        ) { entry ->
                            com.iduanju.jiebudiao.ui.sports.SportsStateDestinationScreen(
                                pluginId = entry.arguments?.getString("pluginId").orEmpty(),
                                leagueId = entry.arguments?.getString("leagueId"),
                                matchId = entry.arguments?.getString("matchId"),
                                onBack = { nav.popBackStack() },
                                onPlayLine = { pid, mid, lineId ->
                                    val sid = com.iduanju.jiebudiao.data.Catalog.sportsSeriesId(pid, mid)
                                    com.iduanju.jiebudiao.IdjApp.instance.library.setPreferredLine(sid, lineId)
                                    nav.navigate(Routes.player(sid, 1))
                                },
                                onOpenMatch = { pid, mid, lid -> nav.navigate(Routes.sportsMatch(pid, mid, lid)) },
                                onOpenTeam = { pid, tid, lid -> nav.navigate(Routes.sportsTeam(pid, tid, lid)) },
                                onOpenPlayer = { pid, plid, tid, lid -> nav.navigate(Routes.sportsPlayer(pid, plid, tid, lid)) },
                                onOpenNews = { pid, nid, lid -> nav.navigate(Routes.sportsNews(pid, nid, lid)) },
                            )
                        }
                        composable(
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
                            )
                        }
                        composable(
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
                        composable(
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
                        composable("audiobook/library") { com.iduanju.jiebudiao.audiobook.AudiobookLibraryScreen(onBack = { nav.popBackStack() }) }
                        composable("audiobook/search?q={q}&source={source}&current={current}",
                            arguments = listOf("q", "source", "current").map { navArgument(it) { defaultValue = "" } },
                        ) { e ->
                            com.iduanju.jiebudiao.audiobook.AudiobookSearchScreen(
                                initialQuery = e.arguments?.getString("q").orEmpty(),
                                sourceId = e.arguments?.getString("source").orEmpty(),
                                initialCurrentOnly = e.arguments?.getString("current") == "true",
                                onBack = { nav.popBackStack() },
                            )
                        }
                        composable("audiobook/book/{pluginId}/{bookId}") { e ->
                            com.iduanju.jiebudiao.audiobook.AudiobookDetailScreen(
                                pluginId = e.arguments?.getString("pluginId").orEmpty(),
                                bookId = e.arguments?.getString("bookId").orEmpty(),
                                onBack = { nav.popBackStack() },
                            )
                        }
                        composable("audiobook/player") {
                            LaunchedEffect(Unit) {
                                audiobookPlayer.showPlayer = audiobookPlayer.book != null
                                nav.navigate("audiobook") {
                                    popUpTo("audiobook/player") { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                            com.iduanju.jiebudiao.audiobook.AudiobookHomeScreen()
                        }
                        composable("music/daily") { com.iduanju.jiebudiao.music.MusicDailyRecScreen(onBack = { nav.popBackStack() }) }
                        composable("music/settings") { com.iduanju.jiebudiao.music.MusicSettingsScreen(onBack = { nav.popBackStack() }) }
                        composable(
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
                        composable(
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
                        composable("music/chart/{id}") { e ->
                            val chartId = android.net.Uri.decode(e.arguments?.getString("id").orEmpty())
                            val chart = com.iduanju.jiebudiao.music.MusicProviderHub.findCachedChart(chartId)
                            com.iduanju.jiebudiao.music.MusicTrackListScreen(
                                title = chart?.name ?: "榜单详情",
                                subtitle = chart?.let { "${it.updatedLabel} · ${it.tracks.size} 首" } ?: "实时榜单",
                                tracks = chart?.tracks.orEmpty(),
                                canClone = chart != null,
                                onBack = { nav.popBackStack() },
                            )
                        }
                        composable("music/playlist/{id}") { e ->
                            val plId = android.net.Uri.decode(e.arguments?.getString("id").orEmpty())
                            val pl = com.iduanju.jiebudiao.IdjApp.instance.musicStore.findPlaylistById(plId)
                            com.iduanju.jiebudiao.music.MusicTrackListScreen(
                                title = pl?.name ?: "歌单详情",
                                subtitle = pl?.subtitle ?: "歌单",
                                tracks = pl?.tracks.orEmpty(),
                                canClone = pl?.isCloud == true,
                                remoteSource = pl?.source,
                                remotePlaylistId = pl?.remoteId,
                                remotePluginId = pl?.pluginId,
                                playlistId = pl?.id,
                                onBack = { nav.popBackStack() },
                            )
                        }
                        composable("licenses") { com.iduanju.jiebudiao.ui.profile.LicensesScreen(onBack = { nav.popBackStack() }) }
                        composable("actorRank") { com.iduanju.jiebudiao.ui.profile.ActorRankScreen(onBack = { nav.popBackStack() }) }
                        composable("actor/{id}?name={name}&avatar={avatar}&role={role}&intro={intro}&pluginId={pluginId}",
                            arguments = listOf("name", "avatar", "role", "intro", "pluginId").map { navArgument(it) { defaultValue = "" } }) { entry ->
                            val args = requireNotNull(entry.arguments)
                            val actor = com.iduanju.jiebudiao.core.hongguo.HGCelebrity(
                                requireNotNull(args.getString("id")),
                                args.getString("name").orEmpty(), args.getString("avatar").orEmpty(),
                                args.getString("role").orEmpty(), args.getString("intro").orEmpty(),
                                pluginId = args.getString("pluginId").orEmpty().ifEmpty { null },
                            )
                            com.iduanju.jiebudiao.ui.profile.ActorProfileScreen(actor, onBack = { nav.popBackStack() }, onOpen = { nav.navigate(Routes.detail(it)) })
                        }
                        composable(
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
                        composable("board/{genre}/{sub}") { e ->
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
                        composable("plugin-board/{pid}/{cid}/{title}/{isRank}") { e ->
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
                        composable("detail/{sid}", arguments = listOf(navArgument("sid") { type = NavType.StringType })) { e ->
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
                        composable("manga/{id}") { e -> com.iduanju.jiebudiao.manga.MangaDetailScreen(e.arguments!!.getString("id")!!, onBack = { nav.popBackStack() },
                                onRead = { id, i, p -> nav.navigate("mangaRead/" + android.net.Uri.encode(id) + "/$i/$p") }) }
                        composable("mangaRead/{id}/{i}/{p}", arguments = listOf(navArgument("i") { type = NavType.IntType }, navArgument("p") { type = NavType.IntType })) { e ->
                            com.iduanju.jiebudiao.manga.MangaReaderScreen(e.arguments!!.getString("id")!!, e.arguments!!.getInt("i"), e.arguments!!.getInt("p"), onBack = { nav.popBackStack() }) }
                        composable(
                            "player/{sid}/{ep}",
                            arguments = listOf(
                                navArgument("sid") { type = NavType.StringType },
                                navArgument("ep") { type = NavType.IntType },
                            ),
                            enterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(if (reduceMotion) Motion.REDUCED_FADE else 180)) },
                            exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(if (reduceMotion) Motion.REDUCED_FADE else 160)) },
                            popEnterTransition = { androidx.compose.animation.EnterTransition.None },
                            popExitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(if (reduceMotion) Motion.REDUCED_FADE else 160)) },
                        ) { e ->
                            PlayerScreen(
                                seriesId = e.arguments!!.getString("sid")!!,
                                startEp = e.arguments!!.getInt("ep"),
                                onBack = { nav.popBackStack() },
                                onSwitchSeries = { sid -> nav.navigate(Routes.player(sid, 0)) { popUpTo("player/{sid}/{ep}") { inclusive = true } } },
                            )
                        }
                        composable(
                            "playerFromStart/{sid}/{ep}",
                            arguments = listOf(
                                navArgument("sid") { type = NavType.StringType },
                                navArgument("ep") { type = NavType.IntType },
                            ),
                            enterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(if (reduceMotion) Motion.REDUCED_FADE else 180)) },
                            exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(if (reduceMotion) Motion.REDUCED_FADE else 160)) },
                            popEnterTransition = { androidx.compose.animation.EnterTransition.None },
                            popExitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(if (reduceMotion) Motion.REDUCED_FADE else 160)) },
                        ) { e ->
                            PlayerScreen(
                                seriesId = e.arguments!!.getString("sid")!!,
                                startEp = e.arguments!!.getInt("ep"),
                                onBack = { nav.popBackStack() },
                                onSwitchSeries = { sid -> nav.navigate(Routes.player(sid, 0)) { popUpTo("playerFromStart/{sid}/{ep}") { inclusive = true } } },
                                forceStartFromBeginning = true,
                            )
                        }
                    }
                    }

                    // Mode c backdrop dim (30% dim synchronized with full music player open & drag-dismiss)
                    if (effectiveMusicBackdrop > 0.001f) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.30f * effectiveMusicBackdrop)),
                        )
                    }

                    val showAudioMiniBar = audiobookPlayer.visible && !audiobookPlayer.showPlayer &&
                        !fullMusicVisible && !musicPlayer.isPlaying && !route.startsWith("player/") &&
                        com.iduanju.jiebudiao.music.AppAudioArbiter.activeOwner !in setOf(
                            com.iduanju.jiebudiao.music.AppAudioArbiter.Owner.VIDEO,
                            com.iduanju.jiebudiao.music.AppAudioArbiter.Owner.NOVEL_TTS,
                            com.iduanju.jiebudiao.music.AppAudioArbiter.Owner.NOVEL_AUDIO,
                        ) &&
                        !((route == "home" || route == "novel") && novelImmersive)
                    val showGlobalMiniBar = musicPlayer.shouldShowGlobalMiniBar && !(route == "home" && novelImmersive) && !fullMusicVisible && !fullAudiobookVisible && !showAudioMiniBar
                    val miniPlayerEnter = fadeIn(tween(if (reduceMotion) Motion.REDUCED_FADE else Motion.SHORT, easing = Motion.ContinuityEase))
                    val miniPlayerExit = Motion.outgoingFade(Motion.EXPAND_FULL, reduceMotion)
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(bottom = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = !metrics.useRail && showAudioMiniBar, enter = miniPlayerEnter, exit = miniPlayerExit,
                        ) {
                            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                com.iduanju.jiebudiao.audiobook.AudiobookMiniPlayer(Modifier.fillMaxWidth().padding(horizontal = 14.dp))
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = !metrics.useRail && showGlobalMiniBar,
                            enter = miniPlayerEnter,
                            exit = miniPlayerExit,
                        ) {
                            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                com.iduanju.jiebudiao.music.MusicMiniPlayerBar(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                                )
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showChromeNav && !metrics.useRail && !fullMusicVisible,
                            enter = Motion.riseEnter(reduceMotion),
                            exit = Motion.riseExit(reduceMotion),
                        ) {
                            SwipeableGlassTabBar(
                                selected = tab,
                                items = navItems,
                                onSelect = onSelectTab,
                                // Only home collapses, and only off-rail (this
                                // branch already excludes the rail), and only
                                // while actively scrolling down: HomeScreen
                                // re-expands on scroll-up/settle/top, and
                                // switching root page flips route so the dock
                                // expands at once. Tapping the collapsed
                                // circle scrolls the feed to top.
                                collapsed = route == "home" && homeDockCollapsed,
                                onCollapsedClick = { homeScrollToTop?.invoke() },
                            )
                        }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = metrics.useRail && showGlobalMiniBar,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(end = 20.dp, bottom = 16.dp),
                        enter = miniPlayerEnter,
                        exit = miniPlayerExit,
                    ) {
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            com.iduanju.jiebudiao.music.MusicMiniPlayerBar(
                                modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
                            )
                        }
                    }
                    GlassToastHost(
                        Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                            .padding(start = 20.dp, end = 20.dp, bottom = if (showChromeNav && !metrics.useRail) 82.dp else 28.dp),
                        backdrop = null,
                    )
                    com.iduanju.jiebudiao.music.MusicNowPlayingOverlay(
                        onDismissDragProgress = { musicDragDismissFraction = it },
                    )
                    androidx.compose.animation.AnimatedVisibility(
                        visible = metrics.useRail && showAudioMiniBar,
                        modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 20.dp, bottom = 16.dp),
                        enter = miniPlayerEnter, exit = miniPlayerExit,
                    ) {
                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                            com.iduanju.jiebudiao.audiobook.AudiobookMiniPlayer(Modifier.widthIn(max = 400.dp).fillMaxWidth())
                        }
                    }
                    com.iduanju.jiebudiao.audiobook.AudiobookPlayerOverlay(onDismissDragProgress = { audiobookDragDismissFraction = it })
                    com.iduanju.jiebudiao.update.UpdateDialog(updater)
                    com.iduanju.jiebudiao.ui.components.SiteVerifyHostOverlay()
                }
            }
        }
    }
}

private val DockPillShape = RoundedCornerShape(percent = 50)

/**
 * Mode g — Symmetrical floating bottom Liquid Glass dock (`首页 · TVBox · 找剧 · 我的`)
 * with leading-edge-first / trailing-edge-follow capsule stretch (~15% mid-flight height squeeze),
 * horizontal finger-slide tab scrubbing, and haptic ticks. Transform-only via [graphicsLayer].
 *
 * [collapsed] morphs the dock into a single circular 首页 button at the
 * bottom-left (spec §三.4): the glass surface's width springs from the full
 * 66dp-high pill down to a 66dp circle while the tab row keeps its expanded
 * slot geometry and slides so the 首页 slot centres in the circle, the other
 * tabs fading under the pill clip. Height never changes, so the mini player
 * stacked above and the feed's bottom inset do not jump. Tapping the circle
 * fires [onCollapsedClick] (scroll feed to top; the resulting un-pin expands
 * the dock). Scrubbing is disabled while collapsed.
 */
@Composable
private fun SwipeableGlassTabBar(
    selected: Int,
    items: List<Pair<String, @Composable (Boolean) -> Unit>>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    collapsed: Boolean = false,
    onCollapsedClick: () -> Unit = {},
) {
    val c = IdjThemeColors
    val haptic = LocalHapticFeedback.current
    val reduceMotion = LocalReduceMotion.current

    var isPressed by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(selected.toFloat()) }
    var hoveredIdx by remember { mutableIntStateOf(selected) }
    var smoothedVx by remember { mutableFloatStateOf(0f) }
    val latestSelected by rememberUpdatedState(selected)
    val latestOnSelect by rememberUpdatedState(onSelect)

    val leftEdge = remember { Animatable(selected.toFloat()) }
    val rightEdge = remember { Animatable((selected + 1).toFloat()) }

    LaunchedEffect(selected, isPressed, reduceMotion) {
        if (!isPressed) {
            hoveredIdx = selected
            smoothedVx = 0f
            val targetLeft = selected.toFloat()
            val targetRight = (selected + 1).toFloat()
            if (reduceMotion) {
                leftEdge.snapTo(targetLeft)
                rightEdge.snapTo(targetRight)
            } else {
                val movingRight = targetLeft >= leftEdge.value
                val leadMs = (Motion.CAPSULE * 0.60f).toInt()
                val trailMs = Motion.CAPSULE
                if (movingRight) {
                    launch { rightEdge.animateTo(targetRight, tween(leadMs, easing = Motion.ContinuityEase)) }
                    launch { leftEdge.animateTo(targetLeft, tween(trailMs, easing = Motion.ContinuityEase)) }
                } else {
                    launch { leftEdge.animateTo(targetLeft, tween(leadMs, easing = Motion.ContinuityEase)) }
                    launch { rightEdge.animateTo(targetRight, tween(trailMs, easing = Motion.ContinuityEase)) }
                }
            }
        }
    }

    val activeTab = if (isPressed) hoveredIdx else selected
    val liftProgress by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "dockLensLift",
    )
    val dragPositionWeight by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion) 1f else 0f,
        animationSpec = if (isPressed || reduceMotion) snap() else spring(dampingRatio = 0.78f, stiffness = 360f),
        label = "dockLensSettle",
    )
    val dockPressScale by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion) 1.018f else 1f,
        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = 0.76f, stiffness = 420f),
        label = "dockBarPressScale",
    )
    val velocityStretch by animateFloatAsState(
        targetValue = if (isPressed && !reduceMotion) (1f + (abs(smoothedVx) / 2400f).coerceIn(0f, 0.24f)) else 1f,
        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = 0.68f, stiffness = 440f),
        label = "dockLensVelocityStretch",
    )

    // Shape morphs take a spring (near-critically damped: the width must not
    // overshoot past the circle or the full pill); reduced motion collapses
    // the morph to the project's short fade duration.
    val collapseProgress by animateFloatAsState(
        targetValue = if (collapsed) 1f else 0f,
        animationSpec = if (reduceMotion) tween(Motion.REDUCED_FADE, easing = Motion.ContinuityEase)
        else spring(dampingRatio = 0.9f, stiffness = 420f),
        label = "dockCollapse",
    )
    // The circle stays the only control until the morph is mostly expanded,
    // so a tap mid-expand cannot scrub-select a tab under the shrinking clip.
    val circleInteractive = collapsed || collapseProgress > 0.5f
    // A collapse landing mid-scrub must not leave the lens lifted / pressed.
    LaunchedEffect(circleInteractive) {
        if (circleInteractive) {
            isPressed = false
            smoothedVx = 0f
            hoveredIdx = selected
        }
    }
    val collapsedInteraction = remember { MutableInteractionSource() }
    val collapsedPressed by collapsedInteraction.collectIsPressedAsState()
    val collapsedPressScale by animateFloatAsState(
        targetValue = if (collapsedPressed && !reduceMotion) 0.96f else 1f,
        animationSpec = if (reduceMotion) snap() else tween(150, easing = Motion.ContinuityEase),
        label = "dockCollapsedPress",
    )

    val markColor = if (c.dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.055f)
    val markRim = remember(c.dark) {
        Brush.verticalGradient(
            listOf(Color.White.copy(alpha = if (c.dark) 0.24f else 0.60f), Color.Transparent),
        )
    }

    // BiasAlignment(-1f, …) anchors to the physical left even in RTL, where
    // the spec puts the collapsed circle; the expanded dock stays centred
    // via the animated x offset below.
    Box(modifier.fillMaxWidth().padding(horizontal = 14.dp), contentAlignment = BiasAlignment(-1f, 0f)) {
        val density = LocalDensity.current
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(66.dp),
            contentAlignment = BiasAlignment(-1f, 0f),
        ) {
            val count = items.size.coerceAtLeast(1)
            val expandedWidth = maxWidth.coerceAtMost(392.dp) // 420 cap incl. 14dp side padding, as before
            val p = collapseProgress.coerceIn(0f, 1f)
            val morphWidth = (expandedWidth.value + (66f - expandedWidth.value) * p).dp
            val morphOffsetXPx = with(density) { ((maxWidth - expandedWidth) / 2 * (1f - p)).toPx() }
            val innerWidth = (expandedWidth - 10.dp).coerceAtLeast(1.dp)
            val slotWidth = innerWidth / count
            val slotWidthPx = with(density) { slotWidth.toPx() }.coerceAtLeast(1f)
            val padPx = with(density) { 5.dp.toPx() }
            val maxIdx = (count - 1).toFloat()

            val currentSlotPos = run {
                val l = leftEdge.value.coerceIn(0f, maxIdx)
                val r = rightEdge.value.coerceIn(l + 0.5f, count.toFloat())
                val resting = l + ((r - l).coerceAtLeast(1f) - 1f) * 0.5f
                val weight = if (isPressed) 1f else dragPositionWeight
                resting + (dragFraction - resting) * weight
            }

            // Slide the expanded-geometry content so the 首页 slot (first)
            // centres in the 66dp circle; with few tabs the slot is far
            // wider than the circle, so without this the glyph would be
            // clipped off-centre. Mark and lens take the same shift.
            val homeCentreShiftPx = with(density) { ((33.dp - (5.dp + slotWidth / 2)) * p).toPx() }
            Box(
                Modifier
                    .offset { IntOffset(morphOffsetXPx.roundToInt(), 0) }
                    .width(morphWidth)
                    .height(66.dp)
                    .graphicsLayer {
                        scaleX = collapsedPressScale
                        scaleY = collapsedPressScale
                    }
                    // Clip only while morphing/collapsed: at rest the
                    // floating lens must stay unclipped above the pill.
                    .then(if (p > 0.001f) Modifier.clip(DockPillShape) else Modifier),
            ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            // Layer 1: Outer dock Liquid Glass surface (morphing width) +
            // resting inset selection mark (expanded geometry, shifted).
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = dockPressScale
                        scaleY = dockPressScale
                    }
                    .ymDockSurface(DockPillShape, shadowElevation = 18.dp)
                    .border(1.dp, Color.White.copy(alpha = if (c.dark) 0.18f else 0.34f), DockPillShape),
            )
            Box(
                Modifier
                    .align(BiasAlignment(-1f, 0f))
                    .offset { IntOffset(homeCentreShiftPx.roundToInt(), 0) }
                    .width(expandedWidth)
                    .height(66.dp)
                    .padding(5.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .width(slotWidth)
                        .height(54.dp)
                        .graphicsLayer {
                            transformOrigin = TransformOrigin.Center
                            alpha = ((1f - liftProgress * 1.15f) * (1f - p)).coerceIn(0f, 1f)
                            if (reduceMotion) {
                                translationX = activeTab.coerceIn(0, count - 1) * slotWidthPx
                                scaleX = 1f
                                scaleY = 1f
                            } else {
                                val l = leftEdge.value.coerceIn(0f, maxIdx)
                                val r = rightEdge.value.coerceIn(l + 0.5f, count.toFloat())
                                val span = (r - l).coerceAtLeast(1f)
                                val extraStretch = (span - 1f).coerceIn(0f, 1.5f)
                                val squeezeY = 1f - 0.15f * (extraStretch / 0.85f).coerceIn(0f, 1f)
                                val restingPosition = l + (span - 1f) * 0.5f
                                translationX = (restingPosition + (dragFraction - restingPosition) * dragPositionWeight) * slotWidthPx
                                scaleX = span + (1f - span) * dragPositionWeight
                                scaleY = squeezeY + (1f - squeezeY) * dragPositionWeight
                            }
                        }
                        .clip(DockPillShape)
                        .background(markColor)
                        .border(0.5.dp, markRim, DockPillShape),
                )
            }

            // Layer 2: Unclipped floating crystal lens BETWEEN dock surface and icons (refracts page & rim with chromatic dispersion)
            if (!reduceMotion && liftProgress > 0.01f) {
                val lensX = padPx + currentSlotPos * slotWidthPx
                val liftScaleX = (1f + 0.22f * liftProgress) * velocityStretch
                val liftScaleY = (1f + 0.28f * liftProgress) / sqrt(velocityStretch.coerceAtLeast(1f))
                Box(
                    Modifier
                        .align(BiasAlignment(-1f, 0f))
                        .offset { IntOffset((lensX + homeCentreShiftPx).roundToInt(), 0) }
                        .width(slotWidth)
                        .height(54.dp)
                        .graphicsLayer {
                            transformOrigin = TransformOrigin.Center
                            scaleX = liftScaleX
                            scaleY = liftScaleY
                            alpha = liftProgress.coerceIn(0f, 1f)
                            clip = false
                        }
                        .glassSelectionLens(
                            backdrop = LocalGlassBackdrop.current,
                            shape = DockPillShape,
                            tint = if (c.dark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.22f),
                            lensStrength = liftProgress.coerceIn(0f, 1f),
                        ),
                )
            }

            // Layer 3: Razor-sharp tab icons & labels ON TOP of the crystal lens (with press-down + 1:1 slide gesture)
            Row(
                Modifier
                    .align(BiasAlignment(-1f, 0f))
                    .offset { IntOffset(homeCentreShiftPx.roundToInt(), 0) }
                    .width(expandedWidth)
                    .height(66.dp)
                    .padding(5.dp)
                    .pointerInput(count, slotWidthPx, padPx, reduceMotion, circleInteractive) {
                        if (count <= 1 || circleInteractive) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val downX = down.position.x.coerceIn(0f, count * slotWidthPx)
                            val downIdx = (downX / slotWidthPx).toInt().coerceIn(0, count - 1)
                            isPressed = true
                            smoothedVx = 0f
                            dragFraction = (downX / slotWidthPx - 0.5f).coerceIn(0f, maxIdx)
                            hoveredIdx = downIdx
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)

                            var lastX = down.position.x
                            var lastTimeMs = down.uptimeMillis
                            var canceled = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null) {
                                    canceled = true
                                    break
                                }
                                if (!change.pressed) {
                                    if (change.isConsumed) {
                                        canceled = true
                                    } else {
                                        change.consume()
                                    }
                                    break
                                }
                                val curX = change.position.x
                                val dtMs = (change.uptimeMillis - lastTimeMs).coerceAtLeast(1L)
                                val instVx = ((curX - lastX) / dtMs) * 1000f
                                smoothedVx = smoothedVx * 0.65f + instVx * 0.35f
                                lastX = curX
                                lastTimeMs = change.uptimeMillis

                                val clampedX = curX.coerceIn(0f, count * slotWidthPx)
                                dragFraction = (clampedX / slotWidthPx - 0.5f).coerceIn(0f, maxIdx)
                                val idx = (clampedX / slotWidthPx).toInt().coerceIn(0, count - 1)
                                if (idx != hoveredIdx) {
                                    hoveredIdx = idx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                if (abs(curX - down.position.x) > 4f) {
                                    change.consume()
                                }
                            }
                            val target = hoveredIdx
                            isPressed = false
                            smoothedVx = 0f
                            if (!canceled) {
                                latestOnSelect(target)
                            } else {
                                hoveredIdx = latestSelected
                            }
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { i, (label, icon) ->
                    val on = i == activeTab
                    val prox = if (!reduceMotion && liftProgress > 0.01f) {
                        (1f - abs(currentSlotPos - i)).coerceIn(0f, 1f) * liftProgress
                    } else {
                        0f
                    }
                    val glyphZoom = 1f + 0.10f * prox
                    Box(
                        Modifier
                            .weight(1f)
                            .height(54.dp)
                            // While collapsed the circle overlay below is the
                            // only control; tabs leave the semantics tree so
                            // screen readers / focus do not reach hidden tabs.
                            .then(if (circleInteractive) Modifier else Modifier.focusable())
                            .then(
                                if (circleInteractive) Modifier else Modifier.semantics(mergeDescendants = true) {
                                    role = Role.Tab
                                    this.selected = on
                                    onClick(label = label) {
                                        latestOnSelect(i)
                                        true
                                    }
                                }
                            )
                            .graphicsLayer {
                                scaleX = glyphZoom
                                scaleY = glyphZoom
                                // 首页 stays as the circle's glyph; the rest
                                // fade out ahead of the shrinking clip edge.
                                alpha = if (i == 0) 1f else (1f - p * 1.8f).coerceIn(0f, 1f)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            icon(on)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                label,
                                color = if (on) c.accent else c.text.copy(alpha = 0.62f),
                                fontSize = 10.sp,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
            // Collapsed circle tap target: the 首页 glyph above is the visual,
            // this overlay (same bounds) is the control. Only composed while
            // collapsed so it never shadows scrubbing or tab semantics.
            if (circleInteractive) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = collapsedInteraction,
                            indication = null,
                            role = Role.Button,
                            onClickLabel = "回到顶部并展开导航",
                        ) { onCollapsedClick() }
                        .semantics { contentDescription = "首页" },
                )
            }
            }
            }
        }
    }
}
