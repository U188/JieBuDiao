package com.iduanju.jiebudiao.ui

import androidx.navigation.NavHostController

/** The root tab pages: they cross-fade, everything else is pushed. */
internal val RootRoutes = setOf("home", "tvbox", "music", "novel", "audiobook", "sports", "profile")

internal fun tabDirection(routes: List<String>, from: String?, to: String?): Int {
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
    return if (target in stackRoutes) TabAction.PopToTarget else TabAction.TabNavigate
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

internal class RootNavigation(private val nav: NavHostController, private val tabs: List<String>) {
    fun goHome() {
        if (nav.currentDestination?.route == "music") {
            nav.popBackStack("music", inclusive = true, saveState = true)
        }
        if (nav.currentDestination?.route != "home" && !nav.popBackStack("home", inclusive = false)) {
            nav.navigate("home") {
                popUpTo(nav.graph.id) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    fun select(index: Int) = selectRoot(tabs.getOrNull(index) ?: "home")

    private fun selectRoot(target: String) {
        if (target == "home") return goHome()
        val current = nav.currentDestination?.route
        if (target == current) return
        if (target == "music") return openMusic()
        val stack = nav.currentBackStack.value.map { it.destination.route }
        if (decideTabAction(stack, target) == TabAction.PopToTarget) {
            nav.popBackStack(target, inclusive = false)
        } else {
            if (current == "search" || current?.startsWith("actorSearch/") == true) nav.popBackStack()
            restoreRoot(target)
        }
    }

    private fun restoreRoot(route: String) {
        nav.navigate(route) {
            popUpTo(nav.graph.startDestinationId) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    private fun openMusic() {
        nav.navigate("music") { launchSingleTop = true; restoreState = true }
    }

    fun navigate(route: String) {
        when {
            route == "home/music" || route == "music" && route !in tabs -> openMusic()
            route == "home/manga" -> {
                com.iduanju.jiebudiao.ui.home.HomeJump.label = "漫画"
                goHome()
            }
            else -> when (decideNavigate(route, tabs)) {
                NavigateAction.TabSwitch -> selectRoot(route)
                NavigateAction.TabNavigateHidden -> restoreRoot(route)
                NavigateAction.Push -> nav.navigate(route)
            }
        }
    }
}
