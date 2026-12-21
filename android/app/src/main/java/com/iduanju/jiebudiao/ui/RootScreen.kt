package com.iduanju.jiebudiao.ui

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.iduanju.jiebudiao.ui.components.YMTabGlyph
import com.iduanju.jiebudiao.ui.components.YMTabIcon
import com.iduanju.jiebudiao.ui.components.ymDockSurface
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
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
import com.iduanju.jiebudiao.ui.components.dockRimBrush
import com.iduanju.jiebudiao.ui.components.dockVeil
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
private val RootRoutes = setOf("home", "tvbox", "category", "music", "novel", "audiobook", "profile")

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
    val tabRoutes = remember(showTVBoxTab, showMusicTab, showNovelTab, showAudiobookTab) {
        buildList {
            add("home")
            if (showTVBoxTab) add("tvbox")
            if (showMusicTab) add("music")
            if (showNovelTab) add("novel")
            if (showAudiobookTab) add("audiobook")
            add("profile")
        }
    }
    var tab by remember { mutableIntStateOf(0) }
    // Reselecting 首页 while already on home scrolls the current channel
    // back to top (plan §5; tab-bars.md Phone: a minimized tab bar exits
    // by tapping a tab or scrolling to the top). The counter only ever
    // increments on that path; HomeScreen keys its scroll-to-top effect
    // on it. Tapping 首页 from any other route keeps goHome() and never
    // scrolls. No extra haptic: the dock press already fires
    // TextHandleMove, same as any tab tap (playing-haptics.md: one
    // pattern, one meaning).
    var homeReselectCount by remember { mutableIntStateOf(0) }
    var novelImmersive by remember { mutableStateOf(false) }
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

    // Shared scroll chrome (top bar + bottom dock): ONE continuous progress
    // in [0,1] is the single source of truth (ChromeVisibility.kt progress
    // machine; chrome-motion-redesign-plan §二). HIG motion.md: feedback
    // follows the gesture, brief/precise, cancellable; toolbars.md: large
    // title -> small title on scroll; tab-bars.md warns against hiding the
    // tab bar — the plan keeps hiding with the sticky title + scroll-back +
    // tap-title as reliable ways back (not reopened here); liquid-glass.md:
    // glass only on the functional layer (dock); accessibility.md: reduced
    // motion gets a fade, never finger-following displacement.
    // Root holds the Animatable + machine; HomeScreen only reports
    // scroll/finger/fling events and renders progress as a pure function.
    val reduceMotion = rememberSystemReduceMotion()
    // Deferred-read progress (structural jank fix; no device profiling yet,
    // code-suspicion ordering — emil-emil-design-eng Performance Rules:
    // transform/opacity only; emil-apple-design §1 Response, §3
    // Interruptibility, §11 Frame-level smoothness): the one progress lives
    // in a Float snapshot state that scroll deltas write directly (no
    // per-delta coroutine / Animatable.snapTo launch) and that composition
    // never reads. Consumers receive a () -> Float and read it only inside
    // graphicsLayer/layout lambdas; threshold decisions go through
    // derivedStateOf booleans so they recompose only on flips.
    val chromeProgressState = remember { mutableFloatStateOf(0f) }
    // Non-composing wiring bookkeeping: the progress machine and the legacy
    // binary machine are plain holders, NOT snapshot state — scroll deltas
    // and settle animation frames must not write composition state.
    val chromeWire = remember {
        object {
            var machine = ChromeProgressState()
            // Legacy binary machine, reduced-motion target decisions only.
            var legacy = ChromeVisibilityState()
            var locked = false
            // Rail / immersive novel force the rendered progress to 0.
            var forcedZero = false
            // Current settle velocity (progress/s), for expand carry-over.
            var velocity = 0f
            var job: kotlinx.coroutines.Job? = null
            var latestDistanceDp = 0f
            var latestHeaderDp = 0f
            var fingerIsDown = false
            var flingActive = false
            var flingBrowseVelocityDpPerSec = 0f
            var expandDuringTouch = false
            // Expand requested (channel switch / sticky-title tap / at-top)
            // while a fling is still delivering inertia deltas: those deltas
            // and the fling-end settle must not fight the expand-to-0.
            // Cleared by fling end or the next finger down.
            var expandDuringInertia = false
            var browseVelocityDpPerSec = 0f
            var lastDragNanos = 0L
            // Generation of the latest settle/expand animation; only its
            // completion may clear the glass-degrade flag below (a cancelled
            // predecessor resuming late must not flip glass back on while
            // its successor is still running).
            var animateGen = 0
        }
    }

    fun chromeSyncMachineProgress() {
        chromeWire.machine = chromeWire.machine.copy(
            progress = chromeProgressState.floatValue.coerceIn(0f, 1f),
        )
    }

    // Spring (Motion.chromeSettle; damping ratio 1, or 0.8 when the
    // release carried fling momentum — emil-apple-design §4: bounce
    // only with momentum) or, under reduced
    // motion, a manual 150ms frame fade (animator duration scale is 0 in
    // that mode, so a tween would snap instead of fading). Re-issuing the
    // same target while its animation runs is a no-op: finger-up, fling
    // end and at-top reports may all ask for the same settle.
    fun startChromeAnimate(target: Float, rawInitialVelocity: Float, fling: Boolean = false) {
        // Cap the spring's initial velocity (progress/s): an uncapped
        // gesture conversion (4000dp/s -> ~71/s) throws the spring several
        // units past [0,1], pinning clamped rendering at the endpoint.
        // ±8/s (widened from ±6, emil-apple-design §5 velocity handoff:
        // the spring continues at the finger's velocity with no seam)
        // still carries the gesture direction without the long pin.
        // TODO(真机核对): ±8 pin duration at fast flicks.
        val initialVelocity = rawInitialVelocity.coerceIn(-8f, 8f)
        val running = chromeWire.job?.isActive == true
        if (running && chromeWire.machine.targetProgress == target &&
            (chromeWire.machine.phase == ChromeProgressPhase.Settling ||
                chromeWire.machine.phase == ChromeProgressPhase.Locked)
        ) return
        chromeWire.job?.cancel()
        if (chromeProgressState.floatValue == target && initialVelocity == 0f) {
            chromeWire.machine = chromeWire.machine.copy(progress = target, targetProgress = target)
            chromeWire.velocity = 0f
            return
        }
        chromeWire.machine = chromeWire.machine.copy(targetProgress = target)
        val gen = ++chromeWire.animateGen
        chromeWire.job = rootScope.launch {
            try {
                if (reduceMotion) {
                    val start = chromeProgressState.floatValue
                    val startNs = System.nanoTime()
                    val durNs = Motion.REDUCED_FADE * 1_000_000L
                    while (true) {
                        val fraction = androidx.compose.runtime.withFrameNanos {
                            ((System.nanoTime() - startNs).toFloat() / durNs.toFloat())
                                .coerceIn(0f, 1f)
                        }
                        val value = start + (target - start) * fraction
                        // Direct state write; machine is a plain holder, so
                        // an animation frame writes no composition state
                        // beyond the deferred-read progress itself.
                        chromeProgressState.floatValue = value
                        chromeWire.machine = onChromeProgressAnimated(
                            chromeWire.machine, value,
                            chromeWire.latestDistanceDp, chromeWire.latestHeaderDp,
                        )
                        if (fraction >= 1f) break
                    }
                    chromeWire.velocity = 0f
                } else {
                    animate(
                        initialValue = chromeProgressState.floatValue,
                        targetValue = target,
                        initialVelocity = initialVelocity,
                        animationSpec = Motion.chromeSettle(fling = fling),
                    ) { value, velocity ->
                        chromeProgressState.floatValue = value
                        chromeWire.velocity = velocity
                        chromeWire.machine = onChromeProgressAnimated(
                            chromeWire.machine, value,
                            chromeWire.latestDistanceDp, chromeWire.latestHeaderDp,
                        )
                    }
                    chromeWire.velocity = 0f
                }
                chromeWire.machine = chromeWire.machine.copy(progress = target, targetProgress = target)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Taken over by finger/scroll/a newer target: value stays
                // wherever the presentation value currently is.
            }
        }
    }

    fun settleChrome(browseVelocityDpPerSec: Float) {
        chromeSyncMachineProgress()
        chromeWire.machine = onChromeFingerUp(
            state = chromeWire.machine,
            browseVelocityDpPerSec = browseVelocityDpPerSec,
            distanceFromTopDp = chromeWire.latestDistanceDp,
            headerHeightDp = chromeWire.latestHeaderDp,
            locked = chromeWire.locked,
        )
        startChromeAnimate(
            chromeWire.machine.targetProgress,
            chromeWire.machine.settleInitialVelocityProgressPerSec,
            // Momentum release (|browse| >= 400dp/s) gets the under-
            // damped fling spring; slow releases stay critically
            // damped (emil-apple-design §4). Fling-end settle passes
            // browse velocity 0 (already consumed by inertia), so it
            // never re-triggers the bounce.
            fling = kotlin.math.abs(browseVelocityDpPerSec) >= 400f,
        )
    }

    // Lock / tab switch / channel switch / sticky-title tap: animate
    // progress to 0 (never an instant reset), carrying current velocity.
    fun expandChrome() {
        if (chromeWire.fingerIsDown) chromeWire.expandDuringTouch = true
        // Inertia still in flight: remember the expand so its remaining
        // deltas / fling-end settle cannot cancel this spring or
        // re-collapse (channel switch / title tap resets progress to 0).
        chromeWire.expandDuringInertia = chromeWire.flingActive
        chromeWire.legacy = ChromeVisibilityState()
        chromeSyncMachineProgress()
        chromeWire.machine = onChromeLockChanged(chromeWire.machine, locked = chromeWire.locked)
        startChromeAnimate(0f, chromeWire.velocity)
    }

    // Rail tablets and immersive novel force progress 0 and never feed the
    // machine (HomeScreen also gates its reports).
    fun forceChromeZero() {
        chromeWire.job?.cancel()
        chromeWire.flingActive = false
        chromeWire.expandDuringInertia = false
        chromeWire.legacy = ChromeVisibilityState()
        chromeWire.machine = ChromeProgressState()
        chromeWire.velocity = 0f
        chromeProgressState.floatValue = 0f
    }

    // Routes that report scroll chrome and sink the dock with it:
    // home and category share the one progress machine, so switching
    // between them carries the collapsed state instead of expanding.
    val chromeRoute = route == "home" || route == "category"
    LaunchedEffect(route) {
        // Tab switch (or leaving the chrome routes): animate back to
        // expanded.
        if (route != "home" && route != "category") expandChrome()
    }
    val onChromeLockChanged: (Boolean) -> Unit = { locked ->
        val wasLocked = chromeWire.locked
        chromeWire.locked = locked
        if (locked) {
            expandChrome()
        } else if (wasLocked) {
            // Unlocking keeps settling towards 0; it must not re-collapse.
            expandChrome()
        }
    }
    val onChromeScroll: (Float, Float, Float, Boolean) -> Unit =
        { consumedYDp, distanceFromTopDp, headerHeightDp, fingerDown ->
            if (chromeRoute && !chromeWire.locked) {
                chromeWire.latestDistanceDp = distanceFromTopDp
                chromeWire.latestHeaderDp = headerHeightDp
                if (chromeWire.expandDuringInertia && !fingerDown) {
                    // Leftover fling inertia after an expand request: track
                    // position for the animated cap, but never cancel the
                    // expand spring or drive progress back up.
                } else if (reduceMotion) {
                    // No finger following: legacy 24/12dp machine picks the
                    // target, progress fades to it in 150ms.
                    chromeWire.legacy = reduceChromeVisibility(
                        state = chromeWire.legacy,
                        consumedYDp = consumedYDp,
                        distanceFromTopDp = distanceFromTopDp,
                        headerHeightDp = headerHeightDp,
                        locked = false,
                    )
                    val target = if (chromeWire.legacy.expanded) 0f else 1f
                    chromeWire.machine = chromeWire.machine.copy(
                        phase = ChromeProgressPhase.Settling,
                        targetProgress = target,
                    )
                    startChromeAnimate(target, 0f)
                } else {
                    // A delta during settling means the user took over:
                    // cancel the spring immediately, no queueing.
                    chromeWire.job?.cancel()
                    if (fingerDown) {
                        // Dragging again after an in-touch expand request
                        // (channel switch / at-top) re-arms release settle.
                        chromeWire.expandDuringTouch = false
                        chromeWire.expandDuringInertia = false
                        // Gesture velocity estimate (browse direction,
                        // dp/s) from the drag increment rate, for the
                        // settle spring's initial velocity on release.
                        val now = System.nanoTime()
                        val dtSec = (now - chromeWire.lastDragNanos) / 1_000_000_000f
                        val browseDeltaDp = -consumedYDp
                        chromeWire.browseVelocityDpPerSec = when {
                            chromeWire.lastDragNanos == 0L || dtSec > 0.1f || dtSec <= 0f ->
                                if (dtSec in 0.001f..0.1f) browseDeltaDp / dtSec else 0f
                            else -> 0.5f * chromeWire.browseVelocityDpPerSec +
                                0.5f * (browseDeltaDp / dtSec)
                        }
                        chromeWire.lastDragNanos = now
                    }
                    chromeSyncMachineProgress()
                    chromeWire.machine = onChromeProgressScroll(
                        state = chromeWire.machine,
                        consumedYDp = consumedYDp,
                        distanceFromTopDp = distanceFromTopDp,
                        headerHeightDp = headerHeightDp,
                        locked = false,
                        fingerDown = fingerDown,
                    )
                    // Direct write, no per-delta coroutine launch: the
                    // finger-following value lands in the same frame.
                    chromeProgressState.floatValue = chromeWire.machine.progress
                    chromeWire.velocity = 0f
                }
            }
        }
    val onChromeFingerDown: () -> Unit = {
        chromeWire.fingerIsDown = true
        chromeWire.expandDuringTouch = false
        chromeWire.expandDuringInertia = false
        chromeWire.flingActive = false
        chromeWire.browseVelocityDpPerSec = 0f
        chromeWire.lastDragNanos = 0L
        if (chromeRoute && !chromeWire.locked && !reduceMotion) {
            // Touch during settle: cancel at once and take over from the
            // current presentation value.
            chromeWire.job?.cancel()
            chromeSyncMachineProgress()
            chromeWire.machine = onChromeFingerDown(chromeWire.machine, locked = false)
        }
    }
    val onChromeFingerUp: (Float, Float) -> Unit = { distanceFromTopDp, headerHeightDp ->
        chromeWire.fingerIsDown = false
        if (chromeRoute && !chromeWire.locked && !reduceMotion &&
            !chromeWire.flingActive && !chromeWire.expandDuringTouch
        ) {
            chromeWire.latestDistanceDp = distanceFromTopDp
            chromeWire.latestHeaderDp = headerHeightDp
            // Slow drags may never produce a fling callback; this pointer
            // release is the settle trigger. A finger held still before
            // release contributes no velocity (stale estimate dropped).
            val heldStill = chromeWire.lastDragNanos == 0L ||
                System.nanoTime() - chromeWire.lastDragNanos > 80_000_000L
            settleChrome(if (heldStill) 0f else chromeWire.browseVelocityDpPerSec)
        }
    }
    val onChromeFlingStart: (Float, Float, Float) -> Unit =
        { browseVelocityDpPerSec, distanceFromTopDp, headerHeightDp ->
            if (chromeRoute && !chromeWire.locked && !reduceMotion) {
                // Inertia takes over from the finger-up settle that the
                // Initial-pass release may have just started; deltas keep
                // feeding progress until onPostFling settles. The start
                // velocity is NOT reused at fling end (already consumed by
                // inertia); settle there uses residual velocity = 0.
                // TODO(真机核对): browse velocity sign (negative fling
                // velocity.y while browsing forward) is assumed, not
                // device-verified.
                chromeWire.flingActive = true
                chromeWire.flingBrowseVelocityDpPerSec = browseVelocityDpPerSec
                chromeWire.latestDistanceDp = distanceFromTopDp
                chromeWire.latestHeaderDp = headerHeightDp
                if (!chromeWire.expandDuringInertia) {
                    chromeWire.job?.cancel()
                    chromeSyncMachineProgress()
                    chromeWire.machine = chromeWire.machine.copy(
                        phase = ChromeProgressPhase.Inertia,
                        targetProgress = chromeWire.machine.progress,
                    )
                }
            }
        }
    val onChromeFlingEnd: (Float, Float) -> Unit = { distanceFromTopDp, headerHeightDp ->
        val wasFling = chromeWire.flingActive
        val expandInertia = chromeWire.expandDuringInertia
        chromeWire.flingActive = false
        chromeWire.expandDuringInertia = false
        chromeWire.flingBrowseVelocityDpPerSec = 0f
        if (wasFling && !expandInertia && chromeRoute && !chromeWire.locked && !reduceMotion &&
            !chromeWire.fingerIsDown && !chromeWire.expandDuringTouch
        ) {
            chromeWire.latestDistanceDp = distanceFromTopDp
            chromeWire.latestHeaderDp = headerHeightDp
            // Residual velocity only: the fling-start velocity was already
            // consumed driving progress through inertia, so reusing it
            // would double-count and collapse below half progress.
            // Contract (ChromeVisibility caller duty 4): pass 0/residual.
            settleChrome(0f)
        }
    }
    val onChromeExpandRequest: () -> Unit = { expandChrome() }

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
            add("首页" to { on -> YMTabIcon(YMTabGlyph.HOME, size = 19.dp, active = on) })
            if (showTVBoxTab) {
                add("TVBox" to { on -> YMTabIcon(YMTabGlyph.TVBOX, size = 19.dp, active = on) })
            }
            if (showMusicTab) {
                add("音乐" to { on -> YMTabIcon(YMTabGlyph.MUSIC, size = 19.dp, active = on) })
            }
            if (showNovelTab) {
                add("小说" to { on ->
                    Icon(
                        Icons.Filled.MenuBook,
                        contentDescription = null,
                        tint = if (on) IdjThemeColors.accent else IdjThemeColors.text.copy(alpha = 0.62f),
                        modifier = Modifier.size(19.dp),
                    )
                })
            }
            if (showAudiobookTab) {
                add("听书" to { on ->
                    Icon(androidx.compose.material.icons.Icons.Filled.Headphones, null,
                        tint = if (on) IdjThemeColors.accent else IdjThemeColors.text.copy(alpha = 0.62f),
                        modifier = Modifier.size(19.dp))
                })
            }
            add("我的" to { on -> YMTabIcon(YMTabGlyph.PROFILE, size = 19.dp, active = on) })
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
                if (cur == "home") {
                    // Already home: this used to be a no-op (goHome found
                    // home on top and did nothing); now it is the
                    // scroll-to-top request.
                    homeReselectCount++
                } else {
                    goHome()
                }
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
        // Dock/mini/toast are pure functions of the one progress held
        // above. Rail and immersive novel force it to 0 (and stop feeding
        // the machine); other routes keep following it while the tab
        // switch animates it back to 0. Reduced motion: progress itself
        // fades in 150ms and the dock only fades, never sinks (below).
        LaunchedEffect(metrics.useRail, novelImmersive) {
            if (metrics.useRail || novelImmersive) forceChromeZero()
        }
        // Plain-holder write during composition (idempotent, no snapshot):
        // layer/layout lambdas below run after composition in the same
        // frame and see the forced-zero gate immediately.
        chromeWire.forcedZero = metrics.useRail || novelImmersive
        val chromeProgress: () -> Float = {
            if (chromeWire.forcedZero) 0f
            else chromeProgressState.floatValue.coerceIn(0f, 1f)
        }
        // Threshold decisions only: recompose on flips, never per frame.
        val chromePastHalf by remember {
            derivedStateOf { chromeProgress() > 0.5f }
        }
        // Dock sink distance: dock height 60dp + bottom padding 6dp +
        // spacing, rounded to the 70dp slot, + the navigation-bar
        // inset the dock column is padded by, so the whole hit area
        // leaves the screen with the visuals even under three-button /
        // gesture navigation (inset != 0). Mini players sink only the
        // 70dp dock slot (60dp dock + 10dp column spacing) into the
        // dock's place above the nav bar.
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val chromeSinkPx = with(LocalDensity.current) { (70.dp + navBarBottom).toPx() }
        val miniSinkPx = with(LocalDensity.current) { 70.dp.toPx() }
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
                                searchIcon = { on -> YMTabIcon(YMTabGlyph.SEARCH, size = 19.dp, active = on) },
                            )
                        }
                        NavHost(
                            nav,
                            startDestination = "home",
                            modifier = Modifier.weight(1f).fillMaxHeight().then(
                                if (metrics.useRail || !com.iduanju.jiebudiao.ui.components.GlassRenderSafety.canUseBackdropBlur) Modifier else Modifier.glassBackdropSource(
                                    rootBackdrop,
                                    rootBg,
                                    // Degraded glass while home/category content is
                                    // moving (finger drag / fling / chrome
                                    // settle): the dock is sinking and the
                                    // only other consumer is the small
                                    // recovery capsule, so throttle the
                                    // whole-NavHost backdrop recording +
                                    // dock AGSL resampling to ~30 Hz
                                    // (degradedIntervalMs = 33) instead of
                                    // every scroll frame. This is throttled
                                    // sampling, never a full stop: frames
                                    // between recordings sample the previous
                                    // recorded frame (at most 33 ms stale),
                                    // so the dock keeps live glass through
                                    // the whole gesture. Read in draw phase from
                                    // plain holders (deferred-read, no
                                    // recomposition); resting state records
                                    // every draw exactly as before, and the
                                    // engine's one-shot retry re-records the
                                    // final frame when motion stops.
                                    // liquid-glass.md: glass only on the
                                    // functional layer, sparingly; backdrop
                                    // effects over animating content are
                                    // expensive.
                                    degraded = {
                                        (route == "home" || route == "category") &&
                                            (chromeWire.fingerIsDown ||
                                                chromeWire.flingActive ||
                                                chromeWire.job?.isActive == true)
                                    },
                                    degradedIntervalMs = 33,
                                )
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
                                        chromeProgress = chromeProgress,
                                        onChromeLockChanged = onChromeLockChanged,
                                        onChromeScroll = onChromeScroll,
                                        onChromeFingerDown = onChromeFingerDown,
                                        onChromeFingerUp = onChromeFingerUp,
                                        onChromeFlingStart = onChromeFlingStart,
                                        onChromeFlingEnd = onChromeFlingEnd,
                                        onChromeExpandRequest = onChromeExpandRequest,
                                        homeReselectCount = homeReselectCount,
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
                                CompositionLocalProvider(
                                    LocalAnimatedVisibilityScope provides this,
                                    // Same one Root progress HomeScreen
                                    // renders from (deferred State read);
                                    // CategoryScreen gates rail itself.
                                    LocalChromeCollapseProgress provides chromeProgressState,
                                ) {
                                    CategoryScreen(
                                        onOpenDetail = { nav.navigate(Routes.detail(it)) },
                                        onSearch = { nav.navigate("search") },
                                        onChromeScroll = onChromeScroll,
                                        onChromeFingerDown = onChromeFingerDown,
                                        onChromeFingerUp = onChromeFingerUp,
                                        onChromeFlingStart = onChromeFlingStart,
                                        onChromeFlingEnd = onChromeFlingEnd,
                                        onChromeExpandRequest = onChromeExpandRequest,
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
                                .background(IdjThemeColors.bg.copy(alpha = 0.30f * effectiveMusicBackdrop)),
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
                    // showChromeNav stays the master gate: non-root pages and
                    // novel immersive never render the dock (no exit animation).
                    val dockPresent = showChromeNav && !metrics.useRail && !fullMusicVisible
                    // Mini players never hide with the chrome: they sink by the
                    // same 60dp into the dock's place, ending just above the
                    // navigation bar. Without a dock below them their layout
                    // already sits there, so no sink is applied (avoids a
                    // transient off-screen dip on sub-pages). Rail minis are
                    // separate bottom-end overlays and stay untouched.
                    val miniSink = Modifier.graphicsLayer {
                        translationY = if (dockPresent) chromeProgress() * miniSinkPx else 0f
                    }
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
                                com.iduanju.jiebudiao.audiobook.AudiobookMiniPlayer(Modifier.fillMaxWidth().padding(horizontal = 14.dp).then(miniSink))
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = !metrics.useRail && showGlobalMiniBar,
                            enter = miniPlayerEnter,
                            exit = miniPlayerExit,
                        ) {
                            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                com.iduanju.jiebudiao.music.MusicMiniPlayerBar(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).then(miniSink),
                                )
                            }
                        }
                        // Dock sinks with the shared chrome progress instead of
                        // AnimatedVisibility: translationY carries the hit area
                        // off-screen together with the visuals. Mid-gesture it
                        // stays clickable until progress passes half (same
                        // over-half rule as the category/member strips), then
                        // the faded-out dock must not intercept taps. Past half
                        // the minimized-home capsule below takes over as the
                        // tab-bars recovery path (tap 首页 -> scroll to top),
                        // so fully-collapsed home is never unreachable.
                        if (dockPresent) {
                            SwipeableGlassTabBar(
                                selected = tab,
                                items = navItems,
                                onSelect = onSelectTab,
                                enabled = !chromePastHalf,
                                modifier = Modifier.graphicsLayer {
                                    val p = chromeProgress()
                                    if (reduceMotion) {
                                        alpha = 1f - p
                                    } else {
                                        translationY = p * chromeSinkPx
                                    }
                                },
                            )
                        }
                    }
                    // Minimized tab-bar recovery (tab-bars.md: tapping a tab
                    // exits minimization): once the dock has sunk past half
                    // and disabled, this 首页 capsule fades/rises in as a
                    // pure function of progress and stays tappable in the
                    // fully-collapsed state. Tapping it is the normal home
                    // reselect (scroll to top + chrome expands). It sits
                    // above a sunk mini player instead of covering it, and
                    // is only composed past half so it never intercepts
                    // content taps while the dock is usable.
                    if (dockPresent && chromeRoute && chromePastHalf) {
                        val capsuleHaptic = LocalHapticFeedback.current
                        val capsuleRisePx = with(LocalDensity.current) { 12.dp.toPx() }
                        val miniVisible = showAudioMiniBar || showGlobalMiniBar
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(
                                    bottom = navBarBottom + 6.dp +
                                        if (miniVisible) 66.dp else 0.dp,
                                )
                                .height(44.dp)
                                .graphicsLayer {
                                    val capsuleAlpha =
                                        ((chromeProgress() - 0.5f) * 2f).coerceIn(0f, 1f)
                                    alpha = capsuleAlpha
                                    if (!reduceMotion) {
                                        translationY = (1f - capsuleAlpha) * capsuleRisePx
                                    }
                                }
                                .ymDockSurface(DockPillShape, shadowElevation = 18.dp)
                                .border(
                                    1.dp,
                                    (if (IdjThemeColors.dark) IdjThemeColors.text else Color(0xFFFBF7EE)).copy(alpha = if (IdjThemeColors.dark) 0.18f else 0.34f),
                                    DockPillShape,
                                )
                                .clip(DockPillShape)
                                .semantics(mergeDescendants = true) {
                                    role = Role.Tab
                                    selected = true
                                }
                                .clickable(role = Role.Tab) {
                                    capsuleHaptic.performHapticFeedback(
                                        HapticFeedbackType.TextHandleMove,
                                    )
                                    onSelectTab(0)
                                }
                                .padding(horizontal = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            YMTabIcon(YMTabGlyph.HOME, size = 19.dp, active = true)
                            Text(
                                "首页",
                                color = IdjThemeColors.accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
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
                            // Follows the sinking dock: 80dp above it expanded,
                            // 28dp (just above the navigation bar) collapsed.
                            // Fixed 28dp layout padding + transform offset
                            // (was per-frame padding layout): same visual
                            // endpoints, hit area travels with the transform.
                            .padding(start = 20.dp, end = 20.dp, bottom = 28.dp)
                            .graphicsLayer {
                                translationY = if (showChromeNav && !metrics.useRail) {
                                    -52.dp.toPx() * (1f - chromeProgress())
                                } else {
                                    0f
                                }
                            },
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
 */
@Composable
private fun SwipeableGlassTabBar(
    selected: Int,
    items: List<Pair<String, @Composable (Boolean) -> Unit>>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** False while the chrome is collapsed under reduced motion (faded out in place): no gestures, focus or a11y clicks. */
    enabled: Boolean = true,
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

    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        BoxWithConstraints(
            Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .height(60.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val count = items.size.coerceAtLeast(1)
            val innerWidth = (maxWidth - 6.dp).coerceAtLeast(1.dp)
            val slotWidth = innerWidth / count
            val slotWidthPx = with(density) { slotWidth.toPx() }.coerceAtLeast(1f)
            val padPx = with(density) { 3.dp.toPx() }
            val maxIdx = (count - 1).toFloat()

            val currentSlotPos = run {
                val l = leftEdge.value.coerceIn(0f, maxIdx)
                val r = rightEdge.value.coerceIn(l + 0.5f, count.toFloat())
                val resting = l + ((r - l).coerceAtLeast(1f) - 1f) * 0.5f
                val weight = if (isPressed) 1f else dragPositionWeight
                resting + (dragFraction - resting) * weight
            }

            // Layer 1: Outer dock Liquid Glass surface. The selected
            // slot's neutral circle lives in layer 3 behind the icon
            // (replacing the old pale capsule mark), so the icon tint
            // flips to bg in sync with the circle.
            // veil = dockVeil() (0.9, single source in Glass.kt) +
            // translucent: frosted-readable dock — veil 0.55 (fill alpha
            // ~0.40) still let sharp board text read through and collide
            // with the labels in the offscreen crop; 0.9 pins fill alpha
            // ~0.65 so behind-text is muted to a tint while the pill
            // stays translucent frosted, not solid. Live tint alpha is
            // max((0.44 dark / 0.40 light) * (1 - strength), veil x 0.72);
            // at veil 0.9 the veil term (0.648) dominates at every
            // strength setting, so the alpha holds ~0.65 in both modes,
            // and ymDockSurface pins the flat/frost fallback fills to
            // that same alpha so no path switch pops. The 12.5sp labels
            // stay legible over the dense board (edge definition from
            // the 1dp border + inner highlight, not fill opacity alone).
            // One value for both
            // resting and scrolling states — no state-switch pop and no
            // per-frame veil animation; every other ymDockSurface caller
            // keeps the default veil = 0f, translucent = false.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = dockPressScale
                        scaleY = dockPressScale
                    }
                    .ymDockSurface(DockPillShape, shadowElevation = 20.dp, veil = dockVeil(), translucent = true)
                    // Highlight rim, not a uniform outline: bright where the
                    // top edge catches light, dissolving downward (dockRimBrush),
                    // so the frosted pill stays airy instead of boxed-in solid.
                    .border(1.dp, dockRimBrush(c.dark), DockPillShape)
                    .padding(3.dp),
            )

            // Layer 2: Unclipped floating crystal lens BETWEEN dock surface and icons (refracts page & rim with chromatic dispersion)
            if (!reduceMotion && liftProgress > 0.01f) {
                val lensX = padPx + currentSlotPos * slotWidthPx
                // Restrained lens lift (~1.10/1.14 at full press,
                // down from 1.22/1.28): selection reads from colour +
                // capsule, not size (apple-design tab-bars.md /
                // liquid-glass.md restraint; emil-emil-design-eng:
                // frequent interactions stay subtle).
                val liftScaleX = (1f + 0.10f * liftProgress) * velocityStretch
                val liftScaleY = (1f + 0.14f * liftProgress) / sqrt(velocityStretch.coerceAtLeast(1f))
                Box(
                    Modifier
                        .offset { IntOffset(lensX.roundToInt(), 0) }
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
                            // Neutral lens tint: the selected circle is neutral
                            // ink/ivory, the press lens stays clear glass.
                            tint = (if (c.dark) Color(0xFFEFE8DC) else Color.White)
                                .copy(alpha = if (c.dark) 0.07f else 0.12f),
                            lensStrength = liftProgress.coerceIn(0f, 1f),
                        ),
                )
            }

            // Layer 3: Razor-sharp tab icons & labels ON TOP of the crystal lens (with press-down + 1:1 slide gesture)
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(3.dp)
                    .pointerInput(count, slotWidthPx, padPx, reduceMotion, enabled) {
                        if (count <= 1 || !enabled) return@pointerInput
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
                    val glyphZoom = 1f + 0.04f * prox
                    // Neutral-circle selection (ink on light, ivory
                    // on dark; home gold is reserved for the masthead
                    // wave + hero heat): springs in/out per slot
                    // (damping 1, no overshoot past the icon), snap
                    // under reduced motion. During scrub the hovered
                    // slot carries it, under the layer-2 lens.
                    val circleProgress by animateFloatAsState(
                        targetValue = if (on) 1f else 0f,
                        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = 1f, stiffness = 420f),
                        label = "dockSelectedCircle",
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(54.dp)
                            .focusable(enabled = enabled)
                            .semantics(mergeDescendants = true) {
                                role = Role.Tab
                                this.selected = on
                                onClick(label = label) {
                                    if (!enabled) return@onClick false
                                    latestOnSelect(i)
                                    true
                                }
                            }
                            .graphicsLayer {
                                scaleX = glyphZoom
                                scaleY = glyphZoom
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        // 28dp icon well + label in the 54dp inner height
                        // (60dp dock - 3dp padding x2): 28 + 17.5 = 45.5dp
                        // centred in 54dp leaves ~4.25dp top/bottom slack,
                        // so the 12.5sp/17.5sp label (descenders included,
                        // line box untrimmed below) is never clipped by the
                        // pill. The neutral circle behind the glyph is the one
                        // selected mark — no gold in the dock.
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val p = circleProgress.coerceIn(0f, 1f)
                                            alpha = p
                                            scaleX = 0.6f + 0.4f * p
                                            scaleY = 0.6f + 0.4f * p
                                        }
                                        .clip(CircleShape)
                                        .background(c.text),
                                )
                                // Icons are authored at 19dp (shared
                                // with the rail); scale to the dock's
                                // 22.5dp visual size here only, and tint
                                // the selected glyph bg so it
                                // reads on the solid neutral circle.
                                Box(
                                    Modifier.graphicsLayer {
                                        scaleX = 22.5f / 19f
                                        scaleY = 22.5f / 19f
                                        colorFilter = if (on) ColorFilter.tint(c.bg) else null
                                    },
                                ) { icon(on) }
                            }
                            // Cap the label's font scale inside the fixed
                            // 60dp capsule: past ~1.15x the 17.5sp line box
                            // would eat the slack and clip descenders.
                            val labelDensity = LocalDensity.current
                            CompositionLocalProvider(
                                LocalDensity provides Density(
                                    labelDensity.density,
                                    labelDensity.fontScale.coerceAtMost(1.15f),
                                ),
                            ) {
                                Text(
                                    label,
                                    // Selected reads by weight + full-strength
                                    // text; selection reads from the neutral circle + weight.
                                    color = if (on) c.text else c.text.copy(alpha = 0.62f),
                                    fontSize = 12.5.sp,
                                    lineHeight = 17.5.sp,
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    // No font padding and no line-box trim:
                                    // the full 17.5sp box (descender space
                                    // included) is what the budget centres.
                                    style = TextStyle(
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                        lineHeightStyle = LineHeightStyle(
                                            alignment = LineHeightStyle.Alignment.Center,
                                            trim = LineHeightStyle.Trim.None,
                                        ),
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
