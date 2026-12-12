package com.iduanju.jiebudiao.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * D2 pure-logic tests: bitrate estimation (declared / size-over-duration / unknown) and
 * the startup connection tiers at the 2 Mbps boundary under adaptive ceilings.
 */
class EpisodeCacheTest {

    // ── estimateBitrateBps ────────────────────────────────────────────────────────────────

    @Test
    fun estimatePrefersDeclaredBitrate() {
        // Size/duration would give 2 Mbps; the declared 5 Mbps wins.
        assertEquals(5_000_000L, StartupBitratePolicy.estimateBitrateBps(25_000_000L, 100, 5_000_000))
        assertEquals(800_000L, StartupBitratePolicy.estimateBitrateBps(0L, 0, 800_000))
    }

    @Test
    fun estimateDerivesFromSizeAndDuration() {
        assertEquals(2_000_000L, StartupBitratePolicy.estimateBitrateBps(25_000_000L, 100, 0))
        assertEquals(1_000_000L, StartupBitratePolicy.estimateBitrateBps(12_500_000L, 100, 0))
    }

    @Test
    fun estimateReturnsZeroWhenUnknown() {
        assertEquals(0L, StartupBitratePolicy.estimateBitrateBps(0L, 100, 0))
        assertEquals(0L, StartupBitratePolicy.estimateBitrateBps(25_000_000L, 0, 0))
        assertEquals(0L, StartupBitratePolicy.estimateBitrateBps(0L, 0, 0))
    }

    // ── startupLimitFor ───────────────────────────────────────────────────────────────────

    @Test
    fun startupLimitAtHighBitrateBoundary() {
        assertEquals(2_000_000L, StartupBitratePolicy.HIGH_BITRATE_BPS)
        // Exactly 2 Mbps counts as high; just below starts at the normal count (4),
        // whatever the ceiling.
        assertEquals(24, StartupBitratePolicy.startupLimitFor(StartupBitratePolicy.HIGH_BITRATE_BPS, 24))
        assertEquals(4, StartupBitratePolicy.startupLimitFor(StartupBitratePolicy.HIGH_BITRATE_BPS - 1, 24))
        assertEquals(24, StartupBitratePolicy.startupLimitFor(10_000_000L, 24))
        assertEquals(4, StartupBitratePolicy.startupLimitFor(500_000L, 24))
    }

    @Test
    fun startupLimitTreatsUnknownBitrateAsHigh() {
        // Unknown bitrate starts at the ceiling, up to the 96 maximum.
        assertEquals(24, StartupBitratePolicy.startupLimitFor(0L, 24))
        assertEquals(8, StartupBitratePolicy.startupLimitFor(0L, 8))
    }

    @Test
    fun startupLimitRespectsCeiling() {
        // A small explicit ceiling is never pulled up to 8 or 96 (方案A: the plugin
        // declaration is the control) — declared 6 starts and caps at 6, declared
        // 2-3 stays 2-3, and low bitrate is min(4, ceiling).
        assertEquals(6, StartupBitratePolicy.startupLimitFor(10_000_000L, 6))
        assertEquals(6, StartupBitratePolicy.startupLimitFor(0L, 6))
        assertEquals(4, StartupBitratePolicy.startupLimitFor(500_000L, 6))
        assertEquals(3, StartupBitratePolicy.startupLimitFor(10_000_000L, 3))
        assertEquals(3, StartupBitratePolicy.startupLimitFor(0L, 3))
        assertEquals(3, StartupBitratePolicy.startupLimitFor(500_000L, 3))
        assertEquals(2, StartupBitratePolicy.startupLimitFor(10_000_000L, 2))
    }

    @Test
    fun startupLimitComposesWithCeilingFor() {
        // ceilingFor decides the ceiling from the raw declaration: declared 48 starts
        // at 48 (Quark) and declared 96 at 96 on unknown/high bitrate — directly, not
        // via the adaptive climb — declared 24 at 24, 16 at 16, 6 caps at 6, 3 stays
        // 3; low bitrate always starts at 4 under a ceiling of 4 or more.
        assertEquals(48, StartupBitratePolicy.startupLimitFor(10_000_000L, AdaptiveConnections.ceilingFor(48)))
        assertEquals(48, StartupBitratePolicy.startupLimitFor(0L, AdaptiveConnections.ceilingFor(48)))
        assertEquals(48, StartupBitratePolicy.startupLimitFor(StartupBitratePolicy.HIGH_BITRATE_BPS, AdaptiveConnections.ceilingFor(48)))
        assertEquals(96, StartupBitratePolicy.startupLimitFor(10_000_000L, AdaptiveConnections.ceilingFor(96)))
        assertEquals(96, StartupBitratePolicy.startupLimitFor(0L, AdaptiveConnections.ceilingFor(96)))
        assertEquals(4, StartupBitratePolicy.startupLimitFor(500_000L, AdaptiveConnections.ceilingFor(48)))
        assertEquals(4, StartupBitratePolicy.startupLimitFor(500_000L, AdaptiveConnections.ceilingFor(96)))
        assertEquals(24, StartupBitratePolicy.startupLimitFor(10_000_000L, AdaptiveConnections.ceilingFor(24)))
        assertEquals(24, StartupBitratePolicy.startupLimitFor(0L, AdaptiveConnections.ceilingFor(24)))
        assertEquals(16, StartupBitratePolicy.startupLimitFor(10_000_000L, AdaptiveConnections.ceilingFor(16)))
        assertEquals(6, StartupBitratePolicy.startupLimitFor(10_000_000L, AdaptiveConnections.ceilingFor(6)))
        assertEquals(3, StartupBitratePolicy.startupLimitFor(10_000_000L, AdaptiveConnections.ceilingFor(3)))
        assertEquals(4, StartupBitratePolicy.startupLimitFor(500_000L, AdaptiveConnections.ceilingFor(24)))
        assertEquals(4, StartupBitratePolicy.startupLimitFor(500_000L, AdaptiveConnections.ceilingFor(16)))
    }

    @Test
    fun startupLimitUndeclaredKeepsHistoricStart() {
        // Undeclared (parallelConnections = 0, also 1): ceiling stays the historic 8,
        // so high/unknown bitrate starts at 8 and low bitrate at 4 — unchanged.
        assertEquals(8, AdaptiveConnections.ceilingFor(0))
        assertEquals(8, StartupBitratePolicy.startupLimitFor(10_000_000L, AdaptiveConnections.ceilingFor(0)))
        assertEquals(8, StartupBitratePolicy.startupLimitFor(0L, AdaptiveConnections.ceilingFor(0)))
        assertEquals(4, StartupBitratePolicy.startupLimitFor(500_000L, AdaptiveConnections.ceilingFor(0)))
        assertEquals(8, StartupBitratePolicy.startupLimitFor(10_000_000L, AdaptiveConnections.ceilingFor(1)))
        assertEquals(4, StartupBitratePolicy.startupLimitFor(500_000L, AdaptiveConnections.ceilingFor(1)))
    }

    // ── Playable pass-through defaults ────────────────────────────────────────────────────

    @Test
    fun playableDefaultsBitrateUnknownAndNoStartupOverride() {
        val p = Playable("https://example.invalid/v.mp4", "720p", "h264", false)
        assertEquals(0L, p.bitrateBps)
        assertEquals(0, p.startupConnections)
        assertEquals(0, p.parallelCeiling)
    }
}
