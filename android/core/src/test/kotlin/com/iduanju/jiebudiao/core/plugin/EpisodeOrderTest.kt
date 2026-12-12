package com.iduanju.jiebudiao.core.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-function tests for [EpisodeOrder]: key parsing from host episode labels
 * ("019 · 1.0G · MP4") and the gated stable re-sort in
 * [EpisodeOrder.sortedIfDisordered].
 *
 * The disordered screenshot sample mirrors the Quark plugin's sort tests
 * (iDuanJu-plugins sources/video-quarkhub/main.test.mjs, episode-order
 * section) with file names converted to the host label form
 * (base name + " · size · EXT"). Playback-queue consistency, live lines and
 * empty-name backfill live in the detail-layer tests, not here.
 */
class EpisodeOrderTest {

    private fun num(name: String) = EpisodeOrder.parseKey(name)?.num

    private fun part(name: String) = EpisodeOrder.parseKey(name)?.part

    private fun sorted(names: List<String>) = EpisodeOrder.sortedIfDisordered(names) { it }

    // ---------- parseKey: plain numbers and the host label suffix ----------

    @Test fun parsesPlainNumbersBeforeSizeAndExtensionSegments() {
        assertEquals(19, num("019 · 1.0G · MP4"))
        assertEquals(38, num("038 · 850M · MKV"))
        assertEquals(264, num("264.剧场版 · 1.0G · MKV"))
        // The 4 of 4K must not shadow the real episode number in front of it.
        assertEquals(178, num("178 4K · 1.0G · MKV"))
        assertEquals(7, num("007 · 500M · M4V"))
    }

    @Test fun sizeAndExtensionSegmentsNeverParseAsEpisode() {
        // MP4/M4V/M2TS extension digits and 1.0G/500M size digits are not episodes.
        assertNull(num("斗罗结局 导演剪辑版 · 1.0G · MP4"))
        assertNull(num("特别篇 · 500M · MP4"))
        assertNull(num("访谈 · 2.5G · M4V"))
        assertNull(num("幕后 · 500M · M2TS"))
        assertNull(num("花絮 · 1.0G · MKV"))
        assertNull(num(""))
        assertNull(num("   "))
        // Unnumbered and missing titles yield no key at all.
        assertNull(EpisodeOrder.parseKey("特别篇 · 1.0G · MP4"))
        assertNull(EpisodeOrder.parseKey(null))
        assertEquals(EpisodeOrder.Key(19, 1), EpisodeOrder.parseKey("019 · 1.0G · MP4"))
        assertEquals(0.8, EpisodeOrder.MIN_PARSEABLE_RATIO, 0.0)
    }

    @Test fun yearAndResolutionOnlyNamesAreUnnumbered() {
        assertNull(num("某片.2023.2160p · 1.0G · MKV"))
        assertNull(num("某片.2024.1080p · 1.0G · MKV"))
    }

    // ---------- parseKey: SxxExx, 第N集/话, EP/E precedence ----------

    @Test fun seasonEpisodeFormMixesWithPlainNumbersInSeasonOne() {
        assertEquals(162, num("S01E162.2023 · 1.0G · MKV"))
        assertEquals(3, num("S01E03 · 1.0G · MKV"))
        // S00 specials sort before every numbered episode; S02 after S01/plain.
        assertTrue(num("S00E01 · 1.0G · MKV")!! < num("001 · 1.0G · MKV")!!)
        assertTrue(num("S00E02 · 1.0G · MKV")!! < num("S01E01 · 1.0G · MKV")!!)
        assertTrue(num("S02E01 · 1.0G · MKV")!! > num("050 · 1.0G · MKV")!!)
        assertTrue(num("S02E01 · 1.0G · MKV")!! > num("S01E99 · 1.0G · MKV")!!)
    }

    @Test fun seasonEpisodeFormBeatsOtherMarkersInSameName() {
        assertEquals(5, num("S01E05 EP99 · 1.0G · MKV"))
        assertEquals(3, num("S01E03 第99集 · 1.0G · MKV"))
    }

    @Test fun chineseAndEpMarkersParseByValueWithPrecedence() {
        assertEquals(12, num("第12集 · 1.0G · MKV"))
        assertEquals(12, num("第 12 集 · 1.0G · MKV"))
        assertEquals(12, num("第12话 · 1.0G · MKV"))
        assertEquals(3, num("EP03 · 1.0G · MKV"))
        assertEquals(7, num("E07 · 1.0G · MKV"))
        // 第N集 wins over a later EP marker in the same name.
        assertEquals(5, num("第05集 EP99 · 1.0G · MKV"))
        // 第N章 has no dedicated rule; the digit-segment fallback still finds N.
        assertEquals(12, num("第12章 · 1.0G · MKV"))
        assertEquals(3, num("第3章 决战光明顶"))
    }

    @Test fun skipsYearResolutionAnd4kSegmentsThenFindsEpisode() {
        assertEquals(5, num("剧名 4K 05 · 1.0G · MKV"))
        assertEquals(5, num("剧名 2024 05 1080p · 1.0G · MKV"))
        // 2024E05: the year segment is skipped, the trailing 05 is the episode.
        assertEquals(5, num("剧名.2024E05 · 1.0G · MKV"))
        assertEquals(5, num("剧名.2024E05.2160p · 1.0G · MKV"))
    }

    @Test fun dotSeparatedEpisodeParsesAsEpisodeNotSizeDecimalTail() {
        // Raw file names from other plugins use dots as separators; the dot
        // before 05 is not a size decimal point, so 05 is the episode
        // (matching the Quark plugin, which returns 5 for 剧名.05).
        assertEquals(5, num("剧名.05.mkv"))
        assertEquals(5, num("剧名.05.1080p.mkv"))
        assertEquals(5, num("EP.05"))
        assertEquals(5, num("剧名.EP.05.mkv"))
        assertEquals(5, num("剧名.2024.05.mkv"))
        assertEquals(12, num("剧名.12.mkv"))
        // A real size decimal tail is still skipped: 1.0G alone is no episode,
        // and a dot-separated episode after it still wins.
        assertNull(num("某片 1.0G"))
        assertEquals(5, num("某片.1.0G.05.mkv"))
    }

    @Test fun dotSeparatedLineResortsToEpisodeOrder() {
        assertEquals(
            listOf("剧名.01.mkv", "剧名.02.mkv", "剧名.03.mkv"),
            sorted(listOf("剧名.03.mkv", "剧名.01.mkv", "剧名.02.mkv")),
        )
    }

    // ---------- parseKey: 上/中/下 part key ----------

    @Test fun partKeyOrdersUpperMiddleLowerWithinSameEpisode() {
        assertEquals(0, part("010（上） · 1.0G · MKV"))
        assertEquals(1, part("010（中） · 1.0G · MKV"))
        assertEquals(2, part("010（下） · 1.0G · MKV"))
        assertEquals(1, part("010 · 1.0G · MKV"))
        assertEquals(0, part("010上集 · 1.0G · MKV"))
        assertEquals(2, part("010下集 · 1.0G · MKV"))
        assertEquals(10, num("010（下） · 1.0G · MKV"))
    }

    // ---------- sortedIfDisordered: screenshot sample (host label form) ----------

    @Test fun screenshotSampleResortsToEpisodeOrder() {
        // Input order mirrors the Quark screenshot sample; 240（上）is fed after
        // 240（下）so only the part key can put it first, and the unnumbered
        // ending carries an MP4 suffix that must not parse as episode 4.
        val input = listOf(
            "019 · 1.0G · MKV",
            "038 · 1.0G · MKV",
            "075 · 1.0G · MKV",
            "110 · 1.0G · MKV",
            "113 · 1.0G · MKV",
            "116 · 1.0G · MKV",
            "143 · 1.0G · MKV",
            "156 · 1.0G · MKV",
            "221 · 1.0G · MKV",
            "240（下） · 1.0G · MKV",
            "240（上） · 1.0G · MKV",
            "251 · 1.0G · MKV",
            "260 · 1.0G · MKV",
            "264.剧场版 · 1.0G · MKV",
            "斗罗结局 导演剪辑版 · 1.0G · MP4",
            "175 · 1.0G · MKV",
            "178 4K · 1.0G · MKV",
            "S01E162.2023 · 1.0G · MKV",
            "164 · 1.0G · MKV",
            "165 · 1.0G · MKV",
        )
        assertEquals(
            listOf(
                "019 · 1.0G · MKV",
                "038 · 1.0G · MKV",
                "075 · 1.0G · MKV",
                "110 · 1.0G · MKV",
                "113 · 1.0G · MKV",
                "116 · 1.0G · MKV",
                "143 · 1.0G · MKV",
                "156 · 1.0G · MKV",
                "S01E162.2023 · 1.0G · MKV",
                "164 · 1.0G · MKV",
                "165 · 1.0G · MKV",
                "175 · 1.0G · MKV",
                "178 4K · 1.0G · MKV",
                "221 · 1.0G · MKV",
                "240（上） · 1.0G · MKV",
                "240（下） · 1.0G · MKV",
                "251 · 1.0G · MKV",
                "260 · 1.0G · MKV",
                "264.剧场版 · 1.0G · MKV",
                "斗罗结局 导演剪辑版 · 1.0G · MP4",
            ),
            sorted(input),
        )
    }

    // ---------- sortedIfDisordered: pass-through cases ----------

    @Test fun alreadyMonotonicSequencePassesThroughUnchanged() {
        val input = listOf("001 · 1.0G · MKV", "002 · 1.0G · MKV", "003 · 1.0G · MKV")
        assertEquals(input, sorted(input))
        // Equal keys are monotonic too: input order between them is kept.
        val equal = listOf("010.B · 1.0G · MKV", "010.A · 1.0G · MKV")
        assertEquals(equal, sorted(equal))
    }

    @Test fun monotonicAudiobookChaptersPassThroughUnchanged() {
        // 第N章 parses through the digit fallback, so the mixed 第N集/第N章
        // sequence is fully parseable and already monotonic.
        val input = listOf("第1章 初入江湖", "第2集 夜探古墓", "第3章 决战光明顶", "第4集 尾声")
        assertEquals(input, sorted(input))
    }

    @Test fun unnumberedHeadWithMonotonicRestPassesThrough() {
        // The unnumbered head is not at the tail, but the parseable
        // subsequence 1..9 is monotonic, so nothing moves.
        val input = listOf("特别篇 · 1.0G · MP4") + (1..9).map { "%03d · 1.0G · MKV".format(it) }
        assertEquals(input, sorted(input))
    }

    @Test fun lowParseRateHostWorksPassThroughUnchanged() {
        // Streamer work titles mostly carry no number: 2/6 parseable stays
        // below the trigger threshold even though 3 precedes 1.
        val input = listOf("清晨唤醒", "雨声助眠", "第3集 耳语", "心跳陪伴", "第1集 耳语", "篝火夜话")
        assertEquals(input, sorted(input))
    }

    @Test fun fewerThanTwoItemsPassThrough() {
        assertEquals(emptyList<String>(), sorted(emptyList()))
        assertEquals(listOf("特别篇 · 1.0G · MP4"), sorted(listOf("特别篇 · 1.0G · MP4")))
        assertEquals(listOf("001 · 1.0G · MKV"), sorted(listOf("001 · 1.0G · MKV")))
    }

    // ---------- sortedIfDisordered: re-sort cases ----------

    @Test fun partKeyDecidesOrderWithinSameEpisodeNumber() {
        val input = listOf(
            "010（下） · 1.0G · MKV",
            "010 · 1.0G · MKV",
            "010（中） · 1.0G · MKV",
            "010（上） · 1.0G · MKV",
            "011 · 1.0G · MKV",
            "009 · 1.0G · MKV",
        )
        assertEquals(
            listOf(
                "009 · 1.0G · MKV",
                "010（上） · 1.0G · MKV",
                "010 · 1.0G · MKV",
                "010（中） · 1.0G · MKV",
                "010（下） · 1.0G · MKV",
                "011 · 1.0G · MKV",
            ),
            sorted(input),
        )
        // A part-only inversion is still disorder and triggers the re-sort.
        assertEquals(
            listOf("010（上） · 1.0G · MKV", "010（下） · 1.0G · MKV"),
            sorted(listOf("010（下） · 1.0G · MKV", "010（上） · 1.0G · MKV")),
        )
    }

    @Test fun unnumberedGoLastKeepingInputOrderAndSameNumberIsStable() {
        // 8/10 parseable (80%) triggers; 010.B stays ahead of 010.A and the
        // unnumbered specials keep their input relative order at the tail.
        val input = listOf(
            "特别篇乙 · 1.0G · MP4",
            "010.B · 1.0G · MKV",
            "002 · 1.0G · MKV",
            "010.A · 1.0G · MKV",
            "003 · 1.0G · MKV",
            "001 · 1.0G · MKV",
            "004 · 1.0G · MKV",
            "005 · 1.0G · MKV",
            "006 · 1.0G · MKV",
            "特别篇甲 · 500M · MP4",
        )
        assertEquals(
            listOf(
                "001 · 1.0G · MKV",
                "002 · 1.0G · MKV",
                "003 · 1.0G · MKV",
                "004 · 1.0G · MKV",
                "005 · 1.0G · MKV",
                "006 · 1.0G · MKV",
                "010.B · 1.0G · MKV",
                "010.A · 1.0G · MKV",
                "特别篇乙 · 1.0G · MP4",
                "特别篇甲 · 500M · MP4",
            ),
            sorted(input),
        )
    }

    @Test fun yearResolutionNameLandsAfterNumberedEpisodes() {
        val input = listOf(
            "某片.2023.2160p · 1.0G · MKV",
            "003 · 1.0G · MKV",
            "001 · 1.0G · MKV",
            "002 · 1.0G · MKV",
            "004 · 1.0G · MKV",
        )
        assertEquals(
            listOf(
                "001 · 1.0G · MKV",
                "002 · 1.0G · MKV",
                "003 · 1.0G · MKV",
                "004 · 1.0G · MKV",
                "某片.2023.2160p · 1.0G · MKV",
            ),
            sorted(input),
        )
    }

    @Test fun seasonZeroSpecialsComeFirstAndSeasonTwoAfterPlain() {
        assertEquals(
            listOf(
                "S00E01 · 1.0G · MKV",
                "S00E02 · 1.0G · MKV",
                "001 · 1.0G · MKV",
                "002 · 1.0G · MKV",
                "S01E03 · 1.0G · MKV",
            ),
            sorted(
                listOf(
                    "001 · 1.0G · MKV",
                    "S00E02 · 1.0G · MKV",
                    "S01E03 · 1.0G · MKV",
                    "S00E01 · 1.0G · MKV",
                    "002 · 1.0G · MKV",
                ),
            ),
        )
        assertEquals(
            listOf(
                "S01E02 · 1.0G · MKV",
                "S01E03 · 1.0G · MKV",
                "005 · 1.0G · MKV",
                "050 · 1.0G · MKV",
                "S02E01 · 1.0G · MKV",
                "S02E02 · 1.0G · MKV",
            ),
            sorted(
                listOf(
                    "S02E02 · 1.0G · MKV",
                    "050 · 1.0G · MKV",
                    "S01E03 · 1.0G · MKV",
                    "S02E01 · 1.0G · MKV",
                    "005 · 1.0G · MKV",
                    "S01E02 · 1.0G · MKV",
                ),
            ),
        )
    }

    @Test fun yearPrefixedEpisodeLandsByItsEpisodeNumber() {
        assertEquals(
            listOf("003 · 1.0G · MKV", "剧名.2024E05 · 1.0G · MKV", "007 · 1.0G · MKV"),
            sorted(listOf("007 · 1.0G · MKV", "剧名.2024E05 · 1.0G · MKV", "003 · 1.0G · MKV")),
        )
    }

    @Test fun genericExtractorSortsItemsByTheirNames() {
        val items: List<Pair<String, String?>> = listOf(
            "e003" to "003 · 1.0G · MKV",
            "e001" to "001 · 1.0G · MKV",
            "e002" to "002 · 1.0G · MKV",
            // A missing title is unnumbered, same as an unparseable one.
            "sp" to null,
            "e004" to "004 · 1.0G · MKV",
        )
        val out = EpisodeOrder.sortedIfDisordered(items) { it.second }
        assertEquals(listOf("e001", "e002", "e003", "e004", "sp"), out.map { it.first })
    }

    // ---------- sortedIfDisordered: 80% parse-rate threshold ----------

    @Test fun seventyNinePercentParseRateDoesNotTrigger() {
        val numbered = (79 downTo 1).map { "%03d · 1.0G · MKV".format(it) }
        val unnumbered = (0 until 21).map { "花絮" + ('A' + it) + " · 1.0G · MP4" }
        val input = numbered + unnumbered
        assertEquals(100, input.size)
        // 79/100 parseable and clearly disordered, yet below the threshold.
        assertEquals(input, sorted(input))
    }

    @Test fun eightyPercentParseRateTriggers() {
        val numbered = (80 downTo 1).map { "%03d · 1.0G · MKV".format(it) }
        val unnumbered = (0 until 20).map { "花絮" + ('A' + it) + " · 1.0G · MP4" }
        val input = numbered + unnumbered
        assertEquals(100, input.size)
        val expected = (1..80).map { "%03d · 1.0G · MKV".format(it) } + unnumbered
        assertEquals(expected, sorted(input))
    }

    @Test fun fourOfFiveParseRateTriggers() {
        val input = listOf(
            "003 · 1.0G · MKV",
            "001 · 1.0G · MKV",
            "002 · 1.0G · MKV",
            "004 · 1.0G · MKV",
            "特别篇 · 1.0G · MP4",
        )
        assertEquals(
            listOf(
                "001 · 1.0G · MKV",
                "002 · 1.0G · MKV",
                "003 · 1.0G · MKV",
                "004 · 1.0G · MKV",
                "特别篇 · 1.0G · MP4",
            ),
            sorted(input),
        )
    }
}
