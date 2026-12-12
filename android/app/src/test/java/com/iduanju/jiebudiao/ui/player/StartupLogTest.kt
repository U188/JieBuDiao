package com.iduanju.jiebudiao.ui.player

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class StartupLogTest {
    private val keys = listOf(
        "ep=", "plugin=", "cache=", "resolveMs=", "pluginMs=", "pickMs=", "sniffMs=", "sniffed=",
        "kind=", "openMs=", "probeMs=", "plMs=", "firstFrameMs=", "firstFrameSrc=", "http=", "rebuffer=", "fail=", "resniff=", "bufferedMs=", "dlKbps=", "conn=",
    )

    private val lines = mutableListOf<String>()

    @Before
    fun installCollectingSink() {
        StartupLog.clearBuffer()
        lines.clear()
        StartupLog.logSink = { lines.add(it) }
    }

    @After
    fun restoreSinkAndClearRegistry() {
        StartupLog.logSink = {}
        StartupLog.begin("cleanup:vid", "cleanup")
        StartupLog.logSink = { android.util.Log.i(StartupLog.TAG, it) }
    }

    private fun trace(): StartupLog.Trace =
        StartupLog.Trace(StartupLog.epHash("plugin:com.iduanju.quarkhub:sid:eid"), "com.iduanju.quarkhub", 1L, 1_000L)

    private fun assertCompleteAndClean(line: String) {
        keys.forEach { assertTrue("missing $it in: $line", line.contains(it)) }
        assertFalse("line still carries warm=: $line", line.contains("warm="))
        listOf("http://", "https://", "Cookie", "stoken", "password", "passwd", "token=", "sign=", "signature", "?").forEach {
            assertFalse("line leaks '$it': $line", line.contains(it, ignoreCase = true))
        }
    }

    @Test
    fun coldStartLineHasEveryField() {
        val t = trace().apply {
            cache = "cold"; resolveMs = 812; pluginMs = 790; pickMs = 3; sniffMs = 0; sniffed = false
            kind = "Progressive"; openMs = 45; probeMs = 40; plMs = 120; firstFrameMs = 1240; firstFrameSrc = "rendered"
        }
        val line = StartupLog.formatStartup(t)
        assertCompleteAndClean(line)
        assertTrue(line.startsWith("startup ep="))
        assertTrue(line.contains("ep=" + StartupLog.epHash("plugin:com.iduanju.quarkhub:sid:eid")))
        assertTrue(line.contains("plugin=com.iduanju.quarkhub"))
        assertTrue(line.contains("cache=cold"))
        assertTrue(line.contains("plMs=120"))
        assertTrue(line.contains("resolveMs=812"))
        assertTrue(line.contains("pluginMs=790"))
        assertTrue(line.contains("sniffed=false"))
        assertTrue(line.contains("kind=Progressive"))
        assertTrue(line.contains("firstFrameMs=1240"))
        assertTrue(line.contains("firstFrameSrc=rendered"))
        assertTrue(line.contains("http=none"))
        assertTrue(line.contains("rebuffer=0"))
        assertTrue(line.contains("fail=none"))
        assertTrue(line.contains("resniff=false"))
    }

    @Test
    fun readyHitLineShowsZeroResolveAndReuse() {
        val t = trace().apply {
            cache = "ready"; resolveMs = 0; pickMs = 0; sniffMs = 0; sniffed = true
            kind = "Hls"; openMs = 6; firstFrameMs = 210; firstFrameSrc = "reuse"
        }
        val line = StartupLog.formatStartup(t)
        assertCompleteAndClean(line)
        assertTrue(line.contains("cache=ready"))
        assertTrue(line.contains("resolveMs=0"))
        assertTrue(line.contains("pickMs=0"))
        assertTrue(line.contains("sniffed=true"))
        assertTrue(line.contains("kind=Hls"))
        assertTrue(line.contains("firstFrameSrc=reuse"))
    }

    @Test
    fun failureResniffLineCarriesFailClassAndResniff() {
        val t = trace().apply {
            cache = "resolved"; resolveMs = 120; pickMs = 2; sniffMs = 0; sniffed = false
            kind = "Progressive"; openMs = 30; http = StartupLog.httpClass(403); fail = "parse"; resniff = true
        }
        val line = StartupLog.formatStartup(t)
        assertCompleteAndClean(line)
        assertTrue(line.contains("cache=resolved"))
        assertTrue(line.contains("http=4xx"))
        assertTrue(line.contains("fail=parse"))
        assertTrue(line.contains("resniff=true"))
        assertTrue(line.contains("firstFrameMs=-"))
        assertTrue(line.contains("firstFrameSrc=-"))
        assertTrue(line.split(" ").contains("plMs=-"))
    }

    @Test
    fun bufferedMsShowsItsValueWhenKnown() {
        val t = trace().apply { bufferedMs = 7_500 }
        val line = StartupLog.formatStartup(t)
        assertCompleteAndClean(line)
        assertTrue(line.split(" ").contains("bufferedMs=7500"))
    }

    @Test
    fun bufferedMsShowsDashWhenUnknown() {
        val line = StartupLog.formatStartup(trace())
        assertCompleteAndClean(line)
        assertTrue(line.split(" ").contains("bufferedMs=-"))
    }

    @Test
    fun bufferedMsSitsBeforeThePreviewFlag() {
        val t = trace().apply { bufferedMs = 1_200; preview = true }
        val tokens = StartupLog.formatStartup(t).split(" ")
        assertTrue(tokens.indexOf("bufferedMs=1200") in 0 until tokens.indexOf("pv=1"))
        assertEquals("pv=1", tokens.last())
    }

    @Test
    fun dlKbpsShowsItsValueWhenKnown() {
        val t = trace().apply { dlKbps = 1_234 }
        val line = StartupLog.formatStartup(t)
        assertCompleteAndClean(line)
        assertTrue(line.split(" ").contains("dlKbps=1234"))
    }

    @Test
    fun dlKbpsShowsDashWhenUnknown() {
        val line = StartupLog.formatStartup(trace())
        assertCompleteAndClean(line)
        assertTrue(line.split(" ").contains("dlKbps=-"))
    }

    @Test
    fun dlKbpsSitsAfterBufferedMsAndPreviewFlagStaysLast() {
        val t = trace().apply { bufferedMs = 1_200; dlKbps = 1_234; preview = true }
        val tokens = StartupLog.formatStartup(t).split(" ")
        assertTrue(tokens.indexOf("bufferedMs=1200") in 0 until tokens.indexOf("dlKbps=1234"))
        assertTrue(tokens.indexOf("dlKbps=1234") in 0 until tokens.indexOf("pv=1"))
        assertEquals("pv=1", tokens.last())
    }

    @Test
    fun recordDlKbpsFreezesAtFirstFrame() {
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.recordDlKbps(t.generation, 800)
        assertEquals(800L, t.dlKbps)
        StartupLog.recordDlKbps(t.generation, 1_234)
        assertEquals(1_234L, t.dlKbps)
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.recordDlKbps(t.generation, 9_999)
        assertEquals(1_234L, t.dlKbps)
        assertTrue(StartupLog.formatStartup(t).split(" ").contains("dlKbps=1234"))
    }

    @Test
    fun recordDlKbpsIgnoresStaleGeneration() {
        val first = StartupLog.begin("plugin:p:sid:e1", "p")
        val staleGen = first.generation
        val second = StartupLog.begin("plugin:p:sid:e2", "p")
        StartupLog.recordDlKbps(staleGen, 1_234)
        assertNull(second.dlKbps)
        assertNull(first.dlKbps)
        StartupLog.recordDlKbps(second.generation, 1_234)
        assertEquals(1_234L, second.dlKbps)
    }

    @Test
    fun connShowsItsValueWhenKnownAndDashWhenUnknown() {
        val known = trace().apply { conn = 4 }
        assertTrue(StartupLog.formatStartup(known).split(" ").contains("conn=4"))
        val unknown = StartupLog.formatStartup(trace())
        assertCompleteAndClean(unknown)
        assertTrue(unknown.split(" ").contains("conn=-"))
    }

    @Test
    fun connSitsAfterDlKbpsAndPreviewFlagStaysLast() {
        val t = trace().apply { dlKbps = 1_234; conn = 4; preview = true }
        val tokens = StartupLog.formatStartup(t).split(" ")
        assertTrue(tokens.indexOf("dlKbps=1234") in 0 until tokens.indexOf("conn=4"))
        assertTrue(tokens.indexOf("conn=4") in 0 until tokens.indexOf("pv=1"))
        assertEquals("pv=1", tokens.last())
    }

    @Test
    fun recordConnFreezesAtFirstFrameButRebufferConnKeepsLatest() {
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.recordConn(t.generation, 2)
        assertEquals(2, t.conn)
        assertEquals(2, t.rebufferConn)
        StartupLog.recordConn(t.generation, 4)
        assertEquals(4, t.conn)
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.recordConn(t.generation, 1)
        assertEquals("conn freezes at the first-frame value", 4, t.conn)
        assertEquals("rebufferConn keeps tracking the latest value", 1, t.rebufferConn)
        assertTrue(StartupLog.formatStartup(t).split(" ").contains("conn=4"))
        assertTrue(StartupLog.formatRebuffer(t).split(" ").contains("conn=1"))
    }

    @Test
    fun recordConnIgnoresStaleGeneration() {
        val first = StartupLog.begin("plugin:p:sid:e1", "p")
        val staleGen = first.generation
        val second = StartupLog.begin("plugin:p:sid:e2", "p")
        StartupLog.recordConn(staleGen, 4)
        assertNull(second.conn)
        assertNull(second.rebufferConn)
        assertNull(first.conn)
        assertNull(first.rebufferConn)
        StartupLog.recordConn(second.generation, 4)
        assertEquals(4, second.conn)
        assertEquals(4, second.rebufferConn)
    }

    @Test
    fun rebufferSeekAndLimFieldsFollowSpellAndSourceSnapshot() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        // Source snapshot: 36 workers actually fetching under a limit of 48.
        StartupLog.recordConn(t.generation, 36, 48)
        assertEquals(48, t.rebufferLim)
        // Seek-triggered spell renders seek=1 with conn=/lim= side by side.
        StartupLog.onRebufferStart(t.generation, seek = true)
        StartupLog.onRebufferEnd(t.generation)
        var tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("conn=36"))
        assertTrue(tokens.contains("lim=48"))
        assertTrue(tokens.contains("seek=1"))
        // A push without lim never erases the last real limit, and a stale
        // generation's lim is ignored like every other record path.
        StartupLog.recordConn(t.generation, 40)
        StartupLog.recordConn(t.generation - 1, 1, 1)
        assertEquals(40, t.rebufferConn)
        assertEquals(48, t.rebufferLim)
        // Natural rebuffer (no seek context) renders seek=0, lim still latest.
        StartupLog.onRebufferStart(t.generation, seek = false)
        // A second start inside the open spell keeps the first attribution.
        StartupLog.onRebufferStart(t.generation, seek = true)
        StartupLog.onRebufferEnd(t.generation)
        tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("conn=40"))
        assertTrue(tokens.contains("lim=48"))
        assertTrue(tokens.contains("seek=0"))
        assertEquals(2, t.rebufferCount)
    }

    @Test
    fun plMsMinusOneMeansUnknownAndNullMeansAbsent() {
        val unknown = trace().apply { plMs = -1 }
        assertTrue(StartupLog.formatStartup(unknown).split(" ").contains("plMs=-1"))
        val absent = trace()
        assertTrue(StartupLog.formatStartup(absent).split(" ").contains("plMs=-"))
    }

    @Test
    fun rebufferLineAggregatesCountAndDuration() {
        val t = trace().apply {
            kind = "Hls"; firstFrameMs = 900; rebufferCount = 3; rebufferMs = 4_250
        }
        val line = StartupLog.formatRebuffer(t)
        assertTrue(line.startsWith("rebuffer ep="))
        assertTrue(line.contains("rebuffer=3"))
        assertTrue(line.contains("rebufferMs=4250"))
        listOf("http://", "https://", "Cookie", "stoken", "?").forEach { assertFalse(line.contains(it, ignoreCase = true)) }
    }

    @Test
    fun rebufferLineCarriesDlKbpsStallAndDegAfterFail() {
        val t = trace().apply {
            kind = "Progressive"; firstFrameMs = 900; rebufferCount = 2; rebufferMs = 3_000
            rebufferDlKbps = 1_234; rebufferConn = 36; rebufferLim = 48; rebufferSeek = true
            stallRestarts = 3; degradedSeen = true
        }
        val tokens = StartupLog.formatRebuffer(t).split(" ")
        assertTrue(tokens.contains("dlKbps=1234"))
        assertTrue(tokens.contains("conn=36"))
        assertTrue(tokens.contains("lim=48"))
        assertTrue(tokens.contains("seek=1"))
        assertTrue(tokens.contains("stall=3"))
        assertTrue(tokens.contains("deg=1"))
        // The evidence fields append after fail=, in dlKbps/conn/lim/seek/stall/deg order:
        // lim= (adaptive limit) and seek= sit beside conn= (active workers).
        assertTrue(tokens.indexOf("fail=none") in 0 until tokens.indexOf("dlKbps=1234"))
        assertTrue(tokens.indexOf("dlKbps=1234") in 0 until tokens.indexOf("conn=36"))
        assertTrue(tokens.indexOf("conn=36") in 0 until tokens.indexOf("lim=48"))
        assertTrue(tokens.indexOf("lim=48") in 0 until tokens.indexOf("seek=1"))
        assertTrue(tokens.indexOf("seek=1") in 0 until tokens.indexOf("stall=3"))
        assertTrue(tokens.indexOf("stall=3") in 0 until tokens.indexOf("deg=1"))
        // bufSec=/resumeSetSec= append after deg=; unset here, so both show '-'.
        assertTrue(tokens.indexOf("deg=1") in 0 until tokens.indexOf("bufSec=-"))
        assertTrue(tokens.indexOf("bufSec=-") in 0 until tokens.indexOf("resumeSetSec=-"))
        // Seek diagnosis appends after resumeSetSec=; no instrumentation here, so all '-'.
        assertTrue(tokens.indexOf("resumeSetSec=-") in 0 until tokens.indexOf("firstBlockMs=-"))
        assertTrue(tokens.indexOf("firstBlockMs=-") in 0 until tokens.indexOf("opens=-"))
        assertTrue(tokens.indexOf("opens=-") in 0 until tokens.indexOf("dlBytes=-"))
        assertEquals("init=-", tokens.last())
    }

    @Test
    fun rebufferLineShowsDashAndZeroesWithoutSourceEvidence() {
        // HLS-style path: no range source ever offered a rate, no stalls, no degrade.
        // dlKbps is '-' (unmeasured) while stall=0/deg=0 are real accumulated zeroes.
        val t = trace().apply { kind = "Hls"; firstFrameMs = 900; rebufferCount = 1; rebufferMs = 500 }
        val tokens = StartupLog.formatRebuffer(t).split(" ")
        assertTrue(tokens.contains("dlKbps=-"))
        assertTrue(tokens.contains("conn=-"))
        assertTrue(tokens.contains("lim=-"))
        assertTrue(tokens.contains("seek=0"))
        assertTrue(tokens.contains("stall=0"))
        assertTrue(tokens.contains("deg=0"))
        assertTrue(tokens.contains("bufSec=-"))
        assertTrue(tokens.contains("resumeSetSec=-"))
        // No range source pushed anything: the diagnosis trio is all '-'.
        assertTrue(tokens.contains("firstBlockMs=-"))
        assertTrue(tokens.contains("opens=-"))
        assertTrue(tokens.contains("dlBytes=-"))
        // No primary open recorded a ceiling/initial limit: ceil=/init= are
        // '-' too, appended after end= at the line tail.
        assertTrue(tokens.contains("ceil=-"))
        assertTrue(tokens.indexOf("end=normal") in 0 until tokens.indexOf("ceil=-"))
        assertTrue(tokens.indexOf("ceil=-") in 0 until tokens.indexOf("init=-"))
        assertEquals("init=-", tokens.last())
    }

    @Test
    fun rebufferLineCarriesBufSecAndResumeSetSecWithOneDecimal() {
        val t = trace().apply {
            kind = "Progressive"; firstFrameMs = 900; rebufferCount = 1; rebufferMs = 800
            rebufferBufSec = 3.26; rebufferResumeSetSec = 2.5
        }
        val tokens = StartupLog.formatRebuffer(t).split(" ")
        assertTrue(tokens.contains("bufSec=3.3"))
        assertTrue(tokens.contains("resumeSetSec=2.5"))
        assertTrue(tokens.indexOf("deg=0") in 0 until tokens.indexOf("bufSec=3.3"))
        assertTrue(tokens.indexOf("bufSec=3.3") in 0 until tokens.indexOf("resumeSetSec=2.5"))
        assertTrue(tokens.indexOf("resumeSetSec=2.5") in 0 until tokens.indexOf("firstBlockMs=-"))
        assertEquals("init=-", tokens.last())
    }

    @Test
    fun rebufferEndOverwritesBufSecPerSpellAndFlushRetainsLast() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.onRebufferStart(t.generation)
        StartupLog.onRebufferEnd(t.generation, bufSec = 3.26, resumeSetSec = 2.5)
        var tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("bufSec=3.3"))
        assertTrue(tokens.contains("resumeSetSec=2.5"))
        // A null bufSec (TIME_UNSET) is this spell's reading: it overwrites, not retains.
        StartupLog.onRebufferStart(t.generation)
        StartupLog.onRebufferEnd(t.generation, bufSec = null, resumeSetSec = 5.0)
        tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("bufSec=-"))
        assertTrue(tokens.contains("resumeSetSec=5.0"))
        // A begin() flush of an open spell has no new reading: last spell's values survive.
        StartupLog.onRebufferStart(t.generation)
        StartupLog.begin("plugin:p:sid:e2", "p")
        tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("rebuffer=3"))
        assertTrue(tokens.contains("bufSec=-"))
        assertTrue(tokens.contains("resumeSetSec=5.0"))
    }

    @Test
    fun clearFlushRetainsBufSecAndResumeSetSec() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.onRebufferStart(t.generation)
        StartupLog.onRebufferEnd(t.generation, bufSec = 1.04, resumeSetSec = 1.0)
        StartupLog.onRebufferStart(t.generation)
        StartupLog.clear(t.generation)
        val tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("rebuffer=2"))
        assertTrue(tokens.contains("bufSec=1.0"))
        assertTrue(tokens.contains("resumeSetSec=1.0"))
    }

    @Test
    fun flushRebufferWithReadingWritesBufSecResumeAndEndOnFirstSpell() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        // First spell, cut short by a load: the explicit flush carries the
        // current reading, so bufSec=/resumeSetSec= are real values, not '-'.
        StartupLog.onRebufferStart(t.generation)
        t.rebufferStart = StartupLog.now() - 1_000L
        StartupLog.flushRebuffer(t.generation, bufSec = 4.26, resumeSetSec = 2.5, endReason = "load")
        val tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("bufSec=4.3"))
        assertTrue(tokens.contains("resumeSetSec=2.5"))
        assertTrue(tokens.contains("end=load"))
        assertEquals("init=-", tokens.last())
        assertNotNull(t.rebufferSpellMs)
        assertTrue(t.rebufferSpellMs!! in 1_000L..1_900L)
        assertTrue(tokens.contains("spellMs=" + t.rebufferSpellMs))
        assertEquals("first spell: cumulative equals the spell", t.rebufferSpellMs, t.rebufferMs)
        // Idempotent: a repeat flush and the following begin() flush neither
        // re-emit nor double-count the closed spell.
        val emitted = lines.count { it.startsWith("rebuffer") }
        val cumulative = t.rebufferMs
        StartupLog.flushRebuffer(t.generation, bufSec = 9.9, resumeSetSec = 9.9, endReason = "release")
        StartupLog.begin("plugin:p:sid:e2", "p", bufSec = 9.9, resumeSetSec = 9.9, endReason = "load")
        assertEquals(emitted, lines.count { it.startsWith("rebuffer") })
        assertEquals(cumulative, t.rebufferMs)
        assertEquals(4.26, t.rebufferBufSec!!, 0.001)
    }

    @Test
    fun flushWithoutReadingOnFirstSpellKeepsDashes() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.onRebufferStart(t.generation)
        StartupLog.flushRebuffer(t.generation)
        val tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("bufSec=-"))
        assertTrue(tokens.contains("resumeSetSec=-"))
        assertTrue(tokens.contains("end=normal"))
        assertNotNull(t.rebufferSpellMs)
        assertTrue(tokens.contains("spellMs=" + t.rebufferSpellMs))
    }

    @Test
    fun flushWithPartialReadingRetainsTheOmittedField() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.onRebufferStart(t.generation)
        StartupLog.onRebufferEnd(t.generation, bufSec = 1.04, resumeSetSec = 1.0)
        // Flush carries only bufSec: resumeSetSec keeps the last spell's value.
        StartupLog.onRebufferStart(t.generation)
        StartupLog.flushRebuffer(t.generation, bufSec = 9.04, endReason = "release")
        val tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("bufSec=9.0"))
        assertTrue(tokens.contains("resumeSetSec=1.0"))
        assertTrue(tokens.contains("end=release"))
    }

    @Test
    fun spellMsIsPerSpellWhileRebufferMsAccumulates() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.onRebufferStart(t.generation)
        t.rebufferStart = StartupLog.now() - 1_000L
        StartupLog.onRebufferEnd(t.generation, bufSec = 3.0, resumeSetSec = 2.5)
        val firstSpell = t.rebufferSpellMs!!
        assertTrue(firstSpell in 1_000L..1_900L)
        assertEquals(firstSpell, t.rebufferMs)
        var tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("spellMs=$firstSpell"))
        assertTrue(tokens.contains("rebufferMs=$firstSpell"))
        assertTrue(tokens.contains("end=normal"))

        StartupLog.onRebufferStart(t.generation)
        t.rebufferStart = StartupLog.now() - 200L
        StartupLog.onRebufferEnd(t.generation, bufSec = 2.6, resumeSetSec = 2.5, endReason = "watchdog")
        val secondSpell = t.rebufferSpellMs!!
        assertTrue(secondSpell in 200L..900L)
        assertEquals("rebufferMs accumulates across spells", firstSpell + secondSpell, t.rebufferMs)
        tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("spellMs=$secondSpell"))
        assertTrue(tokens.contains("rebufferMs=" + (firstSpell + secondSpell)))
        assertTrue(tokens.contains("bufSec=2.6"))
        assertTrue(tokens.contains("end=watchdog"))
        // New fields append after dlBytes=; earlier order is untouched.
        assertTrue(tokens.indexOf("dlBytes=-") in 0 until tokens.indexOf("spellMs=$secondSpell"))
        assertTrue(tokens.indexOf("spellMs=$secondSpell") in 0 until tokens.indexOf("end=watchdog"))
        assertEquals("init=-", tokens.last())
    }

    @Test
    fun beginClearAndEmitFailureFlushesCarryReadings() {
        PlaybackThroughputProbe.reset()
        // begin() flush of the previous attempt, with its current reading.
        val first = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(first.generation, "rendered")
        StartupLog.onRebufferStart(first.generation)
        val second = StartupLog.begin(
            "plugin:p:sid:e2", "p", bufSec = 1.54, resumeSetSec = 1.5, endReason = "load",
        )
        var tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("bufSec=1.5"))
        assertTrue(tokens.contains("resumeSetSec=1.5"))
        assertTrue(tokens.contains("end=load"))

        // clear() flush at session end, with its current reading.
        StartupLog.markFirstFrame(second.generation, "rendered")
        StartupLog.onRebufferStart(second.generation)
        StartupLog.clear(second.generation, bufSec = 0.44, resumeSetSec = 2.0, endReason = "release")
        tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("bufSec=0.4"))
        assertTrue(tokens.contains("resumeSetSec=2.0"))
        assertTrue(tokens.contains("end=release"))

        // emitFailure() flush, with its current reading.
        val third = StartupLog.begin("plugin:p:sid:e3", "p")
        StartupLog.markFirstFrame(third.generation, "rendered")
        StartupLog.onRebufferStart(third.generation)
        StartupLog.emitFailure(third, bufSec = 0.04, resumeSetSec = 2.5, endReason = "fail")
        tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("bufSec=0.0"))
        assertTrue(tokens.contains("resumeSetSec=2.5"))
        assertTrue(tokens.contains("end=fail"))
    }

    @Test
    fun recordStallAccumulatesOnTraceAndIgnoresStaleGeneration() {
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        // A seek reopen resets the source's own stall policy; the trace is the
        // accumulator that spans opens, so repeated pushes simply add up.
        StartupLog.recordStall(t.generation)
        StartupLog.recordStall(t.generation)
        StartupLog.recordStall(t.generation)
        assertEquals(3, t.stallRestarts)

        val staleGen = t.generation
        val second = StartupLog.begin("plugin:p:sid:e2", "p")
        StartupLog.recordStall(staleGen)
        assertEquals("a stale generation must not inflate the live trace", 0, second.stallRestarts)
        assertEquals("nor the superseded trace after the fact", 3, t.stallRestarts)
        StartupLog.recordStall(second.generation)
        assertEquals(1, second.stallRestarts)
    }

    @Test
    fun recordDegradedSetsFlagAndIgnoresStaleGeneration() {
        val first = StartupLog.begin("plugin:p:sid:e1", "p")
        val staleGen = first.generation
        val second = StartupLog.begin("plugin:p:sid:e2", "p")
        StartupLog.recordDegraded(staleGen)
        assertFalse(second.degradedSeen)
        assertFalse(first.degradedSeen)
        StartupLog.recordDegraded(second.generation)
        assertTrue(second.degradedSeen)
        assertTrue(StartupLog.formatRebuffer(second).split(" ").contains("deg=1"))
    }

    @Test
    fun rebufferLineCarriesSeekDiagnosisValuesLast() {
        val t = trace().apply {
            kind = "Progressive"; firstFrameMs = 900; rebufferCount = 1; rebufferMs = 800
            rebufferSeek = true; rebufferFirstBlockMs = 123; rebufferOpens = 2; rebufferDlBytes = 456_789
        }
        val tokens = StartupLog.formatRebuffer(t).split(" ")
        assertTrue(tokens.contains("firstBlockMs=123"))
        assertTrue(tokens.contains("opens=2"))
        assertTrue(tokens.contains("dlBytes=456789"))
        // The trio appends after resumeSetSec=, in firstBlockMs/opens/dlBytes order,
        // then spellMs=/end= and the unrecorded ceil=-/init=- close the line.
        assertTrue(tokens.indexOf("resumeSetSec=-") in 0 until tokens.indexOf("firstBlockMs=123"))
        assertTrue(tokens.indexOf("firstBlockMs=123") in 0 until tokens.indexOf("opens=2"))
        assertTrue(tokens.indexOf("opens=2") in 0 until tokens.indexOf("dlBytes=456789"))
        assertEquals("init=-", tokens.last())
    }

    @Test
    fun seekDiagnosisSpellDiffExcludesBaselineAndAccumulatesAcrossReopens() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.bindPrimarySource(t.generation, "idj1:main-episode")
        val mainSource = StartupLog.sourceId("idj1:main-episode")
        StartupLog.markFirstFrame(t.generation, "rendered")
        // Cold-play activity before the spell: baseline snapshot must keep
        // these opens/bytes out of the spell's account.
        StartupLog.recordSourceOpen(t.generation, mainSource)
        StartupLog.recordSourceOpen(t.generation, mainSource)
        StartupLog.recordDownloadedBytes(t.generation, mainSource, 1_000)
        // A delivery with no spell open stamps nothing.
        StartupLog.recordFirstBlockDelivered(t.generation, mainSource)
        assertNull(t.spellFirstBlockMs)

        StartupLog.onRebufferStart(t.generation, seek = true)
        // Extractor reopens twice inside the spell; bytes accumulate across them.
        StartupLog.recordSourceOpen(t.generation, mainSource)
        StartupLog.recordDownloadedBytes(t.generation, mainSource, 500)
        StartupLog.recordSourceOpen(t.generation, mainSource)
        StartupLog.recordDownloadedBytes(t.generation, mainSource, 700)
        StartupLog.recordFirstBlockDelivered(t.generation, mainSource)
        StartupLog.onRebufferEnd(t.generation)
        var tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("seek=1"))
        assertTrue(tokens.contains("opens=2"))
        assertTrue(tokens.contains("dlBytes=1200"))
        assertNotNull(t.rebufferFirstBlockMs)
        assertTrue(tokens.contains("firstBlockMs=" + t.rebufferFirstBlockMs))
        assertEquals("init=-", tokens.last())

        // Next spell re-baselines: only its own opens/bytes count, and with no
        // delivery inside it firstBlockMs falls back to '-' (cleared at start).
        StartupLog.onRebufferStart(t.generation, seek = true)
        StartupLog.recordSourceOpen(t.generation, mainSource)
        StartupLog.recordDownloadedBytes(t.generation, mainSource, 300)
        StartupLog.onRebufferEnd(t.generation)
        tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("opens=1"))
        assertTrue(tokens.contains("dlBytes=300"))
        assertTrue(tokens.contains("firstBlockMs=-"))
        assertNull(t.rebufferFirstBlockMs)
    }

    @Test
    fun seekDiagnosisWithoutInstrumentationShowsDashes() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        // HLS-style path: nothing ever pushes, so the trio is '-' not zero.
        StartupLog.onRebufferStart(t.generation, seek = true)
        StartupLog.onRebufferEnd(t.generation)
        val tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("firstBlockMs=-"))
        assertTrue(tokens.contains("opens=-"))
        assertTrue(tokens.contains("dlBytes=-"))
        assertEquals("init=-", tokens.last())
        assertNull(t.rebufferOpens)
        assertNull(t.rebufferDlBytes)
    }

    @Test
    fun firstBlockDeliveredStampsOnlyTheFirstDeliveryInSpell() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.bindPrimarySource(t.generation, "idj1:main-episode")
        val mainSource = StartupLog.sourceId("idj1:main-episode")
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.recordSourceOpen(t.generation, mainSource)
        StartupLog.onRebufferStart(t.generation, seek = true)
        StartupLog.recordFirstBlockDelivered(t.generation, mainSource)
        val stamped = t.spellFirstBlockMs
        assertNotNull(stamped)
        Thread.sleep(5L)
        StartupLog.recordFirstBlockDelivered(t.generation, mainSource)
        assertEquals("later deliveries never overwrite the first stamp", stamped, t.spellFirstBlockMs)
        // A stale generation's pushes are ignored like every other record path.
        StartupLog.recordSourceOpen(t.generation - 1, mainSource)
        StartupLog.recordDownloadedBytes(t.generation - 1, mainSource, 999)
        StartupLog.onRebufferEnd(t.generation)
        assertEquals(0, t.rebufferOpens)
        assertEquals(0L, t.rebufferDlBytes)
        assertEquals(stamped, t.rebufferFirstBlockMs)
    }

    @Test
    fun seekDiagnosisIgnoresPreloadSourceUnderSameGeneration() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.bindPrimarySource(t.generation, "idj1:main-episode")
        val mainSource = StartupLog.sourceId("idj1:main-episode")
        // A next-episode preload opened during this attempt captures this
        // generation; only its source identity tells it apart.
        val preloadSource = StartupLog.sourceId("idj1:next-episode")
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.recordSourceOpen(t.generation, mainSource)
        StartupLog.onRebufferStart(t.generation, seek = true)
        // Preload activity overlapping the seek spell: none of it may land.
        StartupLog.recordSourceOpen(t.generation, preloadSource)
        StartupLog.recordDownloadedBytes(t.generation, preloadSource, 9_999)
        StartupLog.recordFirstBlockDelivered(t.generation, preloadSource)
        assertNull("preload delivery must not stamp firstBlockMs", t.spellFirstBlockMs)
        // The main source's own reopen/bytes/delivery still count.
        StartupLog.recordSourceOpen(t.generation, mainSource)
        StartupLog.recordDownloadedBytes(t.generation, mainSource, 1_200)
        StartupLog.recordFirstBlockDelivered(t.generation, mainSource)
        StartupLog.onRebufferEnd(t.generation)
        val tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("opens=1"))
        assertTrue(tokens.contains("dlBytes=1200"))
        assertNotNull(t.rebufferFirstBlockMs)
    }

    @Test
    fun seekDiagnosisWithoutBoundPrimarySourceStaysUninstrumented() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        // No bindPrimarySource: the main source cannot be told from a preload,
        // so pushes count nothing and the trio stays '-'.
        val anySource = StartupLog.sourceId("idj1:main-episode")
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.onRebufferStart(t.generation, seek = true)
        StartupLog.recordSourceOpen(t.generation, anySource)
        StartupLog.recordDownloadedBytes(t.generation, anySource, 1_200)
        StartupLog.recordFirstBlockDelivered(t.generation, anySource)
        StartupLog.onRebufferEnd(t.generation)
        val tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("firstBlockMs=-"))
        assertTrue(tokens.contains("opens=-"))
        assertTrue(tokens.contains("dlBytes=-"))
        assertFalse(t.instrumented)
    }

    @Test
    fun sourceOpenCeilingAndInitialLimitAttributeLimOnRebufferLine() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.bindPrimarySource(t.generation, "idj1:main-episode")
        val mainSource = StartupLog.sourceId("idj1:main-episode")
        val preloadSource = StartupLog.sourceId("idj1:next-episode")
        StartupLog.markFirstFrame(t.generation, "rendered")
        // The ambiguous case: lim=8 beside a declared-48 ceiling that started
        // at 48 — ceil=/init= prove the declaration took effect and the 8 is
        // a later shed, not the undeclared ceiling.
        StartupLog.recordSourceOpen(t.generation, mainSource, ceiling = 48, initialLimit = 48)
        StartupLog.recordConn(t.generation, 8, 8)
        assertEquals(48, t.rebufferCeil)
        assertEquals(48, t.rebufferInit)
        StartupLog.onRebufferStart(t.generation, seek = true)
        StartupLog.onRebufferEnd(t.generation)
        var tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("lim=8"))
        assertTrue(tokens.contains("ceil=48"))
        assertTrue(tokens.contains("init=48"))
        // Existing fields keep name and position; ceil=/init= append at the tail.
        assertTrue(tokens.indexOf("lim=8") in 0 until tokens.indexOf("seek=1"))
        assertTrue(tokens.indexOf("end=normal") in 0 until tokens.indexOf("ceil=48"))
        assertTrue(tokens.indexOf("ceil=48") in 0 until tokens.indexOf("init=48"))
        assertEquals("init=48", tokens.last())

        // A preload open, a stale generation and a push without the values
        // none of them overwrite or erase the primary open's attribution.
        StartupLog.recordSourceOpen(t.generation, preloadSource, ceiling = 8, initialLimit = 4)
        StartupLog.recordSourceOpen(t.generation - 1, mainSource, ceiling = 8, initialLimit = 4)
        StartupLog.recordSourceOpen(t.generation, mainSource)
        assertEquals(48, t.rebufferCeil)
        assertEquals(48, t.rebufferInit)

        // The latest primary open wins: a low startup tier under the same
        // ceiling reads ceil=48 init=4, distinct from both cases above.
        StartupLog.recordSourceOpen(t.generation, mainSource, ceiling = 48, initialLimit = 4)
        StartupLog.onRebufferStart(t.generation, seek = true)
        StartupLog.onRebufferEnd(t.generation)
        tokens = lines.last { it.startsWith("rebuffer") }.split(" ")
        assertTrue(tokens.contains("ceil=48"))
        assertTrue(tokens.contains("init=4"))
        assertEquals("init=4", tokens.last())
    }

    @Test
    fun rebufferEndPullsLiveSustainedKbps() {
        PlaybackThroughputProbe.reset()
        val source = object : RangeThroughputEvidence {
            override fun takeoverAggregateBps(probeGeneration: Long, probeBitrateBps: Long): Long? = null
            override fun sustainedEvidence(probeGeneration: Long, probeBitrateBps: Long): SustainedSnapshot? =
                SustainedSnapshot(bps = 2_097_152L, sampleSufficient = true, windowBytes = 1_000L)
            override fun isMeterSourceFor(probeGeneration: Long, probeBitrateBps: Long): Boolean = true
        }
        OpenRangeSources.register(source)
        try {
            val t = StartupLog.begin("plugin:p:sid:e1", "p")
            PlaybackThroughputProbe.update(t.generation, 0L, 4_000_000L)
            StartupLog.markFirstFrame(t.generation, "rendered")
            StartupLog.onRebufferStart(t.generation)
            StartupLog.onRebufferEnd(t.generation)
            assertEquals(2_097L, t.rebufferDlKbps)
            val aggregate = lines.last { it.startsWith("rebuffer") }
            assertTrue(aggregate.split(" ").contains("dlKbps=2097"))
        } finally {
            OpenRangeSources.unregister(source)
            PlaybackThroughputProbe.reset()
        }
    }

    /**
     * Lock-order regression: a range worker finishing a block holds the
     * source lock while reporting throughput (recordDlKbps takes the
     * StartupLog lock), so ending a rebuffer spell must not hold the
     * StartupLog lock while pulling the sustained rate (which takes the
     * source lock). The fake source's lock stands in for the source lock:
     * the worker holds it and then calls recordDlKbps, while the spell end
     * pulls through it. With the pull inside the StartupLog lock the two
     * threads deadlock; both must finish and the pulled rate must land.
     */
    @Test
    fun rebufferEndPullDoesNotDeadlockAgainstWorkerReporting() {
        PlaybackThroughputProbe.reset()
        val sourceLock = Any()
        val source = object : RangeThroughputEvidence {
            override fun takeoverAggregateBps(probeGeneration: Long, probeBitrateBps: Long): Long? = null
            override fun sustainedEvidence(probeGeneration: Long, probeBitrateBps: Long): SustainedSnapshot? =
                synchronized(sourceLock) {
                    SustainedSnapshot(bps = 2_097_152L, sampleSufficient = true, windowBytes = 1_000L)
                }
            override fun isMeterSourceFor(probeGeneration: Long, probeBitrateBps: Long): Boolean = true
        }
        OpenRangeSources.register(source)
        try {
            val t = StartupLog.begin("plugin:p:sid:e1", "p")
            PlaybackThroughputProbe.update(t.generation, 0L, 4_000_000L)
            StartupLog.markFirstFrame(t.generation, "rendered")
            StartupLog.onRebufferStart(t.generation)

            val workerHoldingSourceLock = CountDownLatch(1)
            val releaseWorker = CountDownLatch(1)
            val worker = Thread {
                synchronized(sourceLock) {
                    workerHoldingSourceLock.countDown()
                    releaseWorker.await(10, TimeUnit.SECONDS)
                    // fetchOnce's completion path: source lock held, then the
                    // throughput report takes the StartupLog lock.
                    StartupLog.recordDlKbps(t.generation, 123L)
                }
            }.apply { isDaemon = true; start() }
            assertTrue(workerHoldingSourceLock.await(10, TimeUnit.SECONDS))

            val spellEnd = Thread { StartupLog.onRebufferEnd(t.generation) }
                .apply { isDaemon = true; start() }
            // Give the spell end time to reach the pull (blocked on the
            // source lock the worker holds), then let the worker report.
            Thread.sleep(300L)
            releaseWorker.countDown()

            worker.join(10_000L)
            spellEnd.join(10_000L)
            assertFalse("worker deadlocked against the rebuffer pull", worker.isAlive)
            assertFalse("rebuffer end deadlocked against the worker report", spellEnd.isAlive)
            assertEquals(2_097L, t.rebufferDlKbps)
        } finally {
            OpenRangeSources.unregister(source)
            PlaybackThroughputProbe.reset()
        }
    }

    @Test
    fun rebufferDlKbpsSurvivesFlushWithoutLiveSource() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        t.rebufferDlKbps = 777L
        // No live metering source: the pull returns null and must not erase the
        // last real reading back to '-' (the begin()/clear() fallback-flush case).
        StartupLog.onRebufferStart(t.generation)
        StartupLog.onRebufferEnd(t.generation)
        assertEquals(777L, t.rebufferDlKbps)
        val aggregate = lines.last { it.startsWith("rebuffer") }
        assertTrue(aggregate.split(" ").contains("dlKbps=777"))
    }

    @Test
    fun httpClassBuckets() {
        assertEquals("2xx", StartupLog.httpClass(206))
        assertEquals("4xx", StartupLog.httpClass(404))
        assertEquals("5xx", StartupLog.httpClass(503))
        assertEquals("none", StartupLog.httpClass(null))
        assertEquals("none", StartupLog.httpClass(302))
    }

    @Test
    fun unsafePluginValueCannotBreakOutOfItsToken() {
        val t = StartupLog.Trace("a1b2c3d4", "evil plugin?token=abc&x=1", 1L, 0L)
        val line = StartupLog.formatStartup(t)
        assertFalse(line.contains("?"))
        assertFalse(line.contains("token="))
        assertTrue(line.contains("plugin=evil_plugin_token_abc_x_1"))
    }

    // ── state machine ───────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun markFirstFrameMarksOnceAndKeepsFirstValue() {
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        val first = StartupLog.markFirstFrame(t.generation, "rendered")
        assertSame(t, first)
        assertNotNull(t.firstFrameMs)
        val markedMs = t.firstFrameMs
        val second = StartupLog.markFirstFrame(t.generation, "audio")
        assertNull(second)
        assertEquals(markedMs, t.firstFrameMs)
        assertEquals("rendered", t.firstFrameSrc)
        assertEquals("none", t.http)
    }

    @Test
    fun markFirstFrameKeepsTheFirstBufferedMs() {
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        val first = StartupLog.markFirstFrame(t.generation, "rendered", 4_200)
        assertSame(t, first)
        assertEquals(4_200L, t.bufferedMs)
        val second = StartupLog.markFirstFrame(t.generation, "audio", 9_999)
        assertNull(second)
        assertEquals(4_200L, t.bufferedMs)
        assertEquals("rendered", t.firstFrameSrc)
    }

    @Test
    fun markFirstFrameWithoutBufferedMsLeavesItUnknown() {
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "audio")
        assertNull(t.bufferedMs)
        assertTrue(StartupLog.formatStartup(t).split(" ").contains("bufferedMs=-"))
    }

    @Test
    fun staleGenerationCannotTouchTheNewTrace() {
        val first = StartupLog.begin("plugin:p:sid:e1", "p")
        val staleGen = first.generation
        val second = StartupLog.begin("plugin:p:sid:e2", "p")
        assertTrue(first !== second)
        assertTrue(staleGen != second.generation)
        assertEquals(second.generation, StartupLog.generation())

        assertNull(StartupLog.markFirstFrame(staleGen, "rendered"))
        StartupLog.recordOpen(staleGen, 999)
        StartupLog.recordProbe(staleGen, 999)
        StartupLog.recordHttpByGen(staleGen, 500)
        StartupLog.markHttpOpen(staleGen)
        StartupLog.onRebufferStart(staleGen)
        StartupLog.onRebufferEnd(staleGen)

        assertNull(second.firstFrameMs)
        assertNull(second.openMs)
        assertNull(second.probeMs)
        assertEquals("none", second.http)
        assertFalse(second.httpOpenSeen)
        assertEquals(0, second.rebufferCount)
        assertNull(first.firstFrameMs)

        StartupLog.recordOpen(second.generation, 12)
        StartupLog.recordProbe(second.generation, 9)
        assertEquals(12L, second.openMs)
        assertEquals(9L, second.probeMs)
        StartupLog.recordOpen(second.generation, 77)
        assertEquals(12L, second.openMs)
    }

    @Test
    fun httpOpenInfers2xxAtFirstFrameAndLaterWritesOverwrite() {
        val vid = "plugin:p:sid:e1"
        val t = StartupLog.begin(vid, "p")
        StartupLog.markHttpOpen(t.generation)
        assertTrue(t.httpOpenSeen)
        StartupLog.markFirstFrame(t.generation, "rendered")
        assertEquals("2xx", t.http)

        StartupLog.recordHttp(vid, 404)
        assertEquals("4xx", t.http)
        StartupLog.recordHttpByGen(t.generation, 503)
        assertEquals("5xx", t.http)
        StartupLog.recordHttp("plugin:p:sid:other", 200)
        assertEquals("5xx", t.http)
    }

    @Test
    fun recordedHttpSurvivesFirstFrameInference() {
        val vid = "plugin:p:sid:e1"
        val t = StartupLog.begin(vid, "p")
        StartupLog.recordHttp(vid, 403)
        StartupLog.markHttpOpen(t.generation)
        StartupLog.markFirstFrame(t.generation, "rendered")
        assertEquals("4xx", t.http)
    }

    @Test
    fun rebufferAggregatesAcrossTwoSpells() {
        PlaybackThroughputProbe.reset()
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        // Evidence pushed during the spells accumulates on the same trace.
        StartupLog.recordStall(t.generation)
        StartupLog.recordStall(t.generation)
        StartupLog.recordDegraded(t.generation)
        StartupLog.onRebufferStart(t.generation)
        StartupLog.onRebufferEnd(t.generation)
        StartupLog.onRebufferStart(t.generation)
        StartupLog.onRebufferEnd(t.generation)
        assertEquals(2, t.rebufferCount)
        assertTrue(t.rebufferMs >= 0L)
        val aggregate = lines.last { it.startsWith("rebuffer") }
        assertTrue(aggregate.contains("rebuffer=2"))
        assertTrue(aggregate.contains("rebufferMs="))
        // No live range source in this test, so dlKbps stays '-' while the
        // pushed stall/deg evidence shows its accumulated values.
        val tokens = aggregate.split(" ")
        assertTrue(tokens.contains("dlKbps=-"))
        assertTrue(tokens.contains("stall=2"))
        assertTrue(tokens.contains("deg=1"))
    }

    @Test
    fun emitStartupFiresOnlyOncePerTrace() {
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.emitStartup(t)
        StartupLog.emitStartup(t)
        assertEquals(1, lines.count { it.startsWith("startup") })

        val failed = StartupLog.begin("plugin:p:sid:e2", "p")
        failed.fail = "network"
        StartupLog.emitFailure(failed)
        StartupLog.emitStartup(failed)
        assertEquals(2, lines.count { it.startsWith("startup") })
        assertTrue(lines.last { it.startsWith("startup") }.contains("fail=network"))
    }

    // ── ring buffer ─────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun startupLineLandsInBuffer() {
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.emitStartup(t)
        assertEquals(1, lines.size)
        assertEquals(lines, StartupLog.snapshot())
        assertTrue(StartupLog.snapshot().single().startsWith("startup"))
    }

    @Test
    fun rebufferLineLandsInBuffer() {
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.onRebufferStart(t.generation)
        StartupLog.onRebufferEnd(t.generation)
        val rebufferLine = lines.single { it.startsWith("rebuffer") }
        assertTrue(StartupLog.snapshot().contains(rebufferLine))
        assertEquals(lines, StartupLog.snapshot())
    }

    @Test
    fun bufferKeepsOnlyLastHundredLines() {
        for (i in 1..105) {
            val t = StartupLog.begin("plugin:p:sid:e$i", "p")
            StartupLog.emitStartup(t)
        }
        assertEquals(105, lines.size)
        val snapshot = StartupLog.snapshot()
        assertEquals(100, snapshot.size)
        assertEquals(lines[5], snapshot.first())
        assertEquals(lines.last(), snapshot.last())
    }

    @Test
    fun snapshotPreservesEmissionOrder() {
        for (i in 1..3) {
            val t = StartupLog.begin("plugin:p:sid:e$i", "p")
            StartupLog.emitStartup(t)
        }
        assertEquals(3, lines.size)
        assertEquals(lines, StartupLog.snapshot())
    }

    @Test
    fun clearBufferEmptiesSnapshot() {
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.emitStartup(t)
        assertEquals(1, StartupLog.snapshot().size)
        StartupLog.clearBuffer()
        assertTrue(StartupLog.snapshot().isEmpty())
        assertEquals(1, lines.size)
    }

    @Test
    fun repeatedEmitStartupDoesNotDuplicateBufferEntry() {
        val t = StartupLog.begin("plugin:p:sid:e1", "p")
        StartupLog.markFirstFrame(t.generation, "rendered")
        StartupLog.emitStartup(t)
        StartupLog.emitStartup(t)
        assertEquals(1, StartupLog.snapshot().size)
        assertEquals(lines, StartupLog.snapshot())
    }
}
