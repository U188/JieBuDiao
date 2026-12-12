package com.iduanju.jiebudiao.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Regression tests for the pure navigation decisions in RootScreen.kt
 * ([decideTabAction] / [decideNavigate]).
 *
 * The poisoned-stack bug: a root page bare-pushed on top of another root page
 * (e.g. `[home, profile, novel]` from 我的 → 小说) made the 我的 tab look dead,
 * because save/restore tab semantics restored the saved `[profile, novel]`
 * stack instead of landing on profile.
 */
class NavDecisionTest {

    // ---- decideTabAction: bottom-tab taps ----

    @Test
    fun poisonedStackTapProfilePopsStraightBackToProfile() {
        assertEquals(
            TabAction.PopToTarget,
            decideTabAction(listOf("home", "profile", "novel"), "profile"),
        )
    }

    @Test
    fun normalStackTapProfileUsesTabNavigate() {
        assertEquals(
            TabAction.TabNavigate,
            decideTabAction(listOf("home", "novel"), "profile"),
        )
    }

    @Test
    fun subPageOnTopKeepsRestoreSemanticsInsteadOfPoppingToRoot() {
        // [home, profile, sources] tapping 我的: sources is a sub-page, so the
        // existing save/restore tab semantics apply (no pop to the root).
        assertEquals(
            TabAction.TabNavigate,
            decideTabAction(listOf("home", "profile", "sources"), "profile"),
        )
    }

    @Test
    fun argumentRouteOnTopKeepsTabNavigate() {
        // Argument route templates never equal a root target.
        assertEquals(
            TabAction.TabNavigate,
            decideTabAction(listOf("home", "profile", "detail/{sid}"), "profile"),
        )
    }

    @Test
    fun tappingCurrentRootTabIsTabNavigate() {
        assertEquals(
            TabAction.TabNavigate,
            decideTabAction(listOf("home", "profile"), "profile"),
        )
    }

    @Test
    fun graphEntryOnlyStackIsTabNavigate() {
        // currentBackStack starts with the graph entry whose route is null.
        assertEquals(
            TabAction.TabNavigate,
            decideTabAction(listOf(null, "home"), "profile"),
        )
        assertEquals(
            TabAction.TabNavigate,
            decideTabAction(listOf(null), "profile"),
        )
        assertEquals(
            TabAction.TabNavigate,
            decideTabAction(emptyList(), "profile"),
        )
    }

    @Test
    fun poisonedStackWithGraphEntryStillPopsToTarget() {
        assertEquals(
            TabAction.PopToTarget,
            decideTabAction(listOf(null, "home", "profile", "novel"), "profile"),
        )
    }

    @Test
    fun rootOnRootWithoutTargetBelowIsTabNavigate() {
        // Current is a root route but the target is not in the stack below it.
        assertEquals(
            TabAction.TabNavigate,
            decideTabAction(listOf("home", "novel"), "audiobook"),
        )
    }

    // ---- decideNavigate: LocalNavigate go(route) requests ----

    private val allTabsVisible =
        listOf("home", "tvbox", "category", "music", "novel", "audiobook", "profile")
    private val novelAudiobookHidden = listOf("home", "category", "profile")

    @Test
    fun goNovelWithVisibleTabSwitchesTabNeverPushes() {
        val action = decideNavigate("novel", allTabsVisible)
        assertEquals(NavigateAction.TabSwitch, action)
        assertNotEquals(NavigateAction.Push, action)
    }

    @Test
    fun goAudiobookWithVisibleTabSwitchesTabNeverPushes() {
        val action = decideNavigate("audiobook", allTabsVisible)
        assertEquals(NavigateAction.TabSwitch, action)
        assertNotEquals(NavigateAction.Push, action)
    }

    @Test
    fun goNovelWithHiddenTabUsesHiddenTabNavigateNeverPushes() {
        val action = decideNavigate("novel", novelAudiobookHidden)
        assertEquals(NavigateAction.TabNavigateHidden, action)
        assertNotEquals(NavigateAction.Push, action)
    }

    @Test
    fun goAudiobookWithHiddenTabUsesHiddenTabNavigateNeverPushes() {
        val action = decideNavigate("audiobook", novelAudiobookHidden)
        assertEquals(NavigateAction.TabNavigateHidden, action)
        assertNotEquals(NavigateAction.Push, action)
    }

    @Test
    fun goHomeIsTabSwitchIntoGoHomeBranch() {
        // home is always a visible tab (first entry), so go("home") resolves to
        // TabSwitch; the caller runs onSelectTab(indexOf("home")) whose home
        // branch is goHome() — never a bare push.
        val action = decideNavigate("home", allTabsVisible)
        assertEquals(NavigateAction.TabSwitch, action)
        assertNotEquals(NavigateAction.Push, action)
        assertEquals(0, allTabsVisible.indexOf("home"))
    }

    @Test
    fun goProfileRootRouteNeverPushes() {
        assertEquals(NavigateAction.TabSwitch, decideNavigate("profile", allTabsVisible))
    }

    @Test
    fun goSubPagesStayPlainPush() {
        for (route in listOf("music/settings", "library/history", "plugins", "sources", "search")) {
            assertEquals(route, NavigateAction.Push, decideNavigate(route, allTabsVisible))
        }
    }

    @Test
    fun goArgumentRoutesStayPlainPush() {
        assertEquals(
            NavigateAction.Push,
            decideNavigate("detail/tvb%3A1%3A2", allTabsVisible),
        )
        assertEquals(
            NavigateAction.Push,
            decideNavigate("player/tvb%3A1%3A2/3", allTabsVisible),
        )
    }
}
