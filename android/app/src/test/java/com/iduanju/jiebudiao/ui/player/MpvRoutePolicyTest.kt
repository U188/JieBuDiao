package com.iduanju.jiebudiao.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MpvRoutePolicyTest {
    @Test fun experimentalGateControlsEntryAndPinnedRouteButNotExit() {
        assertFalse(MpvRoutePolicy.canEnterMpv(experimentalOptIn = false))
        assertTrue(MpvRoutePolicy.canEnterMpv(experimentalOptIn = true))
        assertFalse(MpvRoutePolicy.canSwitchEngine(toMpv = true, experimentalOptIn = false))
        assertTrue(MpvRoutePolicy.canSwitchEngine(toMpv = true, experimentalOptIn = true))
        assertFalse(MpvRoutePolicy.canRoute(isMpvPinned = true, experimentalOptIn = false))
        assertTrue(MpvRoutePolicy.canRoute(isMpvPinned = true, experimentalOptIn = true))
        assertFalse(MpvRoutePolicy.canRoute(isMpvPinned = false, experimentalOptIn = false, isAuto = true))
        assertTrue(MpvRoutePolicy.canRoute(isMpvPinned = false, experimentalOptIn = true, isAuto = true))
        assertFalse(MpvRoutePolicy.canRoute(isMpvPinned = false, experimentalOptIn = true))
        assertTrue(MpvRoutePolicy.canSwitchEngine(toMpv = false, experimentalOptIn = false))
    }
}
