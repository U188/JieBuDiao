package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.core.plugin.SportsColumn
import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.core.plugin.SportsLine
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsNews
import com.iduanju.jiebudiao.core.plugin.SportsNewsPage
import com.iduanju.jiebudiao.core.plugin.SportsSide
import com.iduanju.jiebudiao.core.plugin.SportsStandingGroup
import com.iduanju.jiebudiao.core.plugin.SportsStandingRow
import com.iduanju.jiebudiao.core.plugin.SportsStandings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNull
import org.junit.Test

class SportsHomeSummariesTest {
    private val leagues = listOf(
        SportsLeague("cba", "中国男子篮球职业联赛", listOf("matches"), shortName = "CBA", sort = -1),
        SportsLeague("nba", "美国职业篮球联赛", listOf("matches", "standings", "news"), shortName = "NBA", sort = 20),
        SportsLeague("epl", "英格兰足球超级联赛", listOf("matches", "standings", "news"), shortName = "英超", sort = 0),
    )
    private fun source(news: List<SportsNews> = emptyList()) = SportsHomeSource(
        pluginId = "source", pluginName = "来源",
        leagues = SportsSection(data = leagues), matches = SportsSection(),
        standings = SportsSection(data = SportsStandings(emptyList())),
        news = SportsSection(data = SportsNewsPage(news, 1, false)),
    )

    @Test
    fun panelIdentityIsScopedToPluginAndLeague() {
        val panel = SportsHomePanelState(key = SportsLeagueKey("source", "nba"))
        assertEquals(true, sportsHomePanelMatches(panel, SportsLeagueKey("source", "nba")))
        assertEquals(false, sportsHomePanelMatches(panel, SportsLeagueKey("source", "epl")))
        assertEquals(false, sportsHomePanelMatches(panel, SportsLeagueKey("other", "nba")))
    }

    @Test
    fun newsExcludesOtherLeagueIdsButKeepsUnscopedSourceItems() {
        val source = source(listOf(
            SportsNews("wrong", "其他联赛", leagueId = "epl"),
            SportsNews("wrong-null", "英超本轮焦点战"),
            SportsNews("wrong-summary", "本周观察", summary = "CBA 联赛赛程更新"),
            SportsNews("current", "本联赛新闻", leagueId = "nba"),
            SportsNews("general", "来源服务公告"),
        ))
        val items = sportsHomeNewsForLeague(source, SportsLeagueKey("source", "nba"))
        assertEquals(listOf("wrong-null", "wrong-summary", "current", "general"), items.map { it.id })
        assertNull(items.last().leagueId)
        assertEquals(emptyList<SportsNews>(), sportsHomeNewsForLeague(source, SportsLeagueKey("other", "nba")))
    }

    @Test
    fun newsIsDeduplicatedWithoutTruncatingExpandedPayload() {
        val source = source(listOf(
            SportsNews("1", "第一条", leagueId = "nba"),
            SportsNews("1", "重复条目", leagueId = "nba"),
            SportsNews("2", "第二条", leagueId = "nba"),
            SportsNews("3", "第三条", leagueId = "nba"),
        ))
        assertEquals(listOf("1", "2", "3"), sportsHomeNewsForLeague(source, SportsLeagueKey("source", "nba")).map { it.id })
    }

    @Test
    fun nbaCollapsedStandingsSummaryPrefersRealWestTopThreeAndMetricColumn() {
        val columns = listOf(
            SportsColumn("played", "场次", emphasis = false),
            SportsColumn("wins", "胜场", emphasis = true),
        )
        val east = SportsStandingGroup("东部", columns, (1..5).map {
            SportsStandingRow(SportsSide("东部$it"), rank = it, values = mapOf("wins" to "$it"))
        })
        val west = SportsStandingGroup("西部", columns, (1..5).map {
            SportsStandingRow(SportsSide("西部$it"), rank = it, values = if (it == 2) emptyMap() else mapOf("wins" to "${it + 10}"))
        })
        val summary = sportsHomeStandingsSummary(leagues[1], listOf(east, west))
        assertEquals("西部排名", summary?.sectionTitle)
        assertEquals(west, summary?.group)
        assertEquals(listOf(1, 2, 3), summary?.rows?.map { it.rank })
        assertEquals("wins", summary?.metricColumn?.key)
        assertEquals("11", summary?.let { sportsHomeStandingsValue(it.rows[0], it.metricColumn) })
        assertEquals("—", summary?.let { sportsHomeStandingsValue(it.rows[1], it.metricColumn) })
        assertEquals("西部", summary?.group?.name)
    }

    @Test
    fun nonNbaOrUnknownGroupsUseRealFirstGroupWithoutGuessingConferences() {
        val columns = listOf(SportsColumn("wins", "胜场"))
        fun group(name: String, size: Int) = SportsStandingGroup(name, columns, (1..size).map {
            SportsStandingRow(SportsSide("球队$it"), rank = null, values = mapOf("wins" to "$it"))
        })
        val nonNba = sportsHomeStandingsSummary(leagues[0], listOf(group("东部", 4), group("西部", 4)))
        assertEquals("排名", nonNba?.sectionTitle)
        assertEquals("东部", nonNba?.group?.name)
        assertEquals(3, nonNba?.rows?.size)
        assertEquals("—", nonNba?.let { sportsHomeStandingsValue(it.rows[0], null) })

        // Incomplete NBA conferences (only East label) never invent West groups.
        val partial = sportsHomeStandingsSummary(leagues[1], listOf(group("东部", 4), group("其它", 4)))
        assertEquals("排名", partial?.sectionTitle)
        assertEquals("东部", partial?.group?.name)
        assertEquals(
            listOf("—  球队1  1", "—  球队2  2"),
            sportsHomeStandingLines(SportsStandings(listOf(group("东部", 2))), league = leagues[0]),
        )
    }

    @Test
    fun homeStandingsSummaryLayoutUsesRealNonRankColumnsWithAdaptiveCount() {
        val columns = listOf(
            SportsColumn("rank", "排名", "center"),
            SportsColumn("w", "胜", "end"),
            SportsColumn("l", "负", "center"),
            SportsColumn("pct", "胜率", "end", emphasis = true),
            SportsColumn("gb", "胜差", "center"),
            SportsColumn("w", "重复胜", "center"),
        )
        val standard = sportsHomeStandingsSummaryLayout(334f, 1f, columns)
        assertEquals(listOf("w", "l", "pct"), standard.columns.map { it.key })
        assertEquals("end", standard.columns[0].align)
        assertEquals("end", standard.columns[2].align)
        assertEquals(true, standard.minTableWidthDp <= 334f)
        val standardTeamWidth = 334f - standard.rankWidthDp - standard.columns.size * standard.metricWidthDp - (standard.columns.size + 1) * standard.gapDp
        assertEquals(true, standardTeamWidth >= standard.teamMinWidthDp)

        val narrow = sportsHomeStandingsSummaryLayout(270f, 1f, columns)
        assertEquals(listOf("w", "l"), narrow.columns.map { it.key })
        assertEquals(true, narrow.minTableWidthDp <= 270f)

        val largeFont = sportsHomeStandingsSummaryLayout(334f, 1.35f, columns)
        assertEquals(2, largeFont.columns.size)
        assertEquals(true, largeFont.minTableWidthDp <= 334f)

        val customKeys = sportsHomeStandingsSummaryLayout(334f, 1f, listOf(SportsColumn("custom_x", "自定义", "start")))
        assertEquals(listOf("custom_x"), customKeys.columns.map { it.key })
        assertEquals("—", sportsHomeStandingsValue(
            SportsStandingRow(SportsSide("测试队"), rank = 1, values = emptyMap()),
            customKeys.columns.single(),
        ))
    }

    @Test
    fun homeMatchRowModelKeepsRealScoresOrStatusAndAdaptiveWrapRule() {
        val league = SportsLeague("cba", "中国男子篮球职业联赛", listOf("matches"), shortName = "CBA")
        val noScore = SportsMatch(
            "m1", "cba", "广东华南虎 vs 辽宁本钢", "live", 0L, "广东华南虎", "辽宁本钢", emptyList(),
            homeSide = SportsSide("广东华南虎", shortName = "广东"),
            awaySide = SportsSide("辽宁本钢", shortName = "辽宁"),
            leagueName = "CBA",
        )
        val noScoreModel = sportsHomeMatchRowModel(noScore, league)
        assertNull(noScoreModel.scoreText)
        assertEquals("直播中", noScoreModel.statusText)
        assertEquals("直播", noScoreModel.timeText)
        assertEquals("CBA", noScoreModel.leagueTag)
        assertEquals("广东 VS 辽宁", noScoreModel.matchupText)

        val scored = noScore.copy(
            leagueName = "中国男子篮球职业联赛",
            homeSide = noScore.homeSide?.copy(score = "101"),
            awaySide = noScore.awaySide?.copy(score = "98"),
        )
        val scoredModel = sportsHomeMatchRowModel(scored, league)
        assertEquals("101:98", scoredModel.scoreText)
        assertEquals("CBA", scoredModel.leagueTag)

        assertEquals(50f, sportsHomeMatchTimeColumnWidthDp(1.0f))
        assertEquals(65f, sportsHomeMatchTimeColumnWidthDp(1.3f))
        assertEquals(75f, sportsHomeMatchTimeColumnWidthDp(1.5f))
        assertEquals(75f, sportsHomeMatchTimeColumnWidthDp(2.0f))
        assertEquals(false, sportsHomeMatchRowUsesTwoLines(358f, 1.0f, "曼城", "切尔西"))
        assertEquals(true, sportsHomeMatchRowUsesTwoLines(288f, 1.0f, "曼城", "切尔西"))
        assertEquals(true, sportsHomeMatchRowUsesTwoLines(358f, 1.5f, "曼城", "切尔西"))
        assertEquals(true, sportsHomeMatchRowUsesTwoLines(358f, 1.0f, "托特纳姆热刺", "曼彻斯特联队"))
        // Wider time column at intermediate fontScale (1.2 -> 60dp) pushes one-line minimum from 320 to 330dp.
        assertEquals(true, sportsHomeMatchRowUsesTwoLines(325f, 1.2f, "曼城", "切尔西"))
        assertEquals(false, sportsHomeMatchRowUsesTwoLines(335f, 1.2f, "曼城", "切尔西"))
    }

    @Test
    fun homeNewsMetaUsesRealSourceAndTimestampOnlyWhenPresent() {
        val nowMs = 1_700_000_000_000L
        val dated = SportsNews("n1", "标题", cover = "https://example.com/a.png", source = "联赛速递", publishedAt = nowMs - 12 * 60_000L)
        val meta = sportsHomeNewsMeta(dated, fallbackSource = "备用源", nowMs = nowMs)
        assertEquals("12分钟前 · 联赛速递", meta)
        assertEquals("备用源", sportsHomeNewsMeta(SportsNews("n2", "无来源无时间"), fallbackSource = "备用源", nowMs = nowMs))
        assertEquals("", sportsHomeNewsMeta(SportsNews("n3", "全空"), nowMs = nowMs))
        assertEquals("看录像", sportsHeroCtaLabel(SportsMatch(
            "m", "nba", "已完场", "finished", 0L, "掘金", "雄鹿",
            listOf(SportsLine("l1", "全场回放", "replay")),
        )))
        assertEquals("看直播", sportsHeroCtaLabel(SportsMatch(
            "m2", "nba", "直播", "live", 0L, "掘金", "雄鹿", emptyList(),
        )))
        assertEquals("查看比赛", sportsHeroCtaLabel(SportsMatch(
            "m3", "nba", "未开赛", "scheduled", 0L, "掘金", "雄鹿", emptyList(),
        )))
    }

    @Test
    fun homeFocusKeepsRealPluginMatchesWithoutStartAt() {
        val calendar = java.util.Calendar.getInstance().apply {
            clear()
            set(2026, 11, 24, 10, 0, 0)
        }
        val nowMs = calendar.timeInMillis
        val todayStartMs = sportsDayStartMs(nowMs)
        val replay = SportsMatch(
            "R100", "1", "12.24 掘金vs雄鹿", "finished", 0L, "掘金", "雄鹿",
            listOf(SportsLine("R100|0", "全场回放", "replay")), period = "20:30 录像", hasReplay = true,
        )
        val item = SportsMatchItem("kq88", "赛事直播", replay)
        assertEquals(todayStartMs, sportsMatchTitleDateHintMs(replay.title, nowMs))
        assertEquals("20:30", sportsMatchPeriodTimeHint(replay.period))
        assertNull(sportsMatchPeriodTimeHint("第四节 02:14"))

        val todayFocus = sportsHomeFocusMatches(listOf(item), nowMs = nowMs)
        assertEquals("今日赛程", todayFocus.title)
        assertEquals(listOf(item), todayFocus.items)
        assertEquals("20:30", sportsHomeMatchRowModel(replay).timeText)
        assertEquals("看录像", sportsHeroCtaLabel(todayFocus.items.single().match))
        val liveToday = replay.copy(
            id = "L101", title = "12.24 湖人vs勇士", status = "live", hasReplay = false,
            lines = listOf(SportsLine("L101", "直播", "live")),
        )
        val endedToday = replay.copy(id = "R102", title = "12.24 凯尔特人vs热火", hasReplay = true)
        val bothToday = sportsHomeFocusMatches(
            listOf(SportsMatchItem("kq88", "赛事直播", endedToday), SportsMatchItem("kq88", "赛事直播", liveToday)),
            nowMs = nowMs,
        )
        assertEquals(2, bothToday.items.size)
        assertEquals("L101", bothToday.items.first().match.id)
        assertEquals("R102", bothToday.items.last().match.id)

        val undated = replay.copy(title = "掘金vs雄鹿", period = null)
        val fallbackFocus = sportsHomeFocusMatches(listOf(SportsMatchItem("kq88", "赛事直播", undated)), nowMs = nowMs)
        assertEquals("今日赛程", fallbackFocus.title)
        assertEquals(emptyList<SportsMatchItem>(), fallbackFocus.items)
        val futureReplay = replay.copy(title = "12.26 掘金vs雄鹿")
        val futureFocus = sportsHomeFocusMatches(listOf(SportsMatchItem("kq88", "赛事直播", futureReplay)), nowMs = nowMs)
        assertEquals(emptyList<SportsMatchItem>(), futureFocus.items)
        assertEquals("看录像", sportsHeroCtaLabel(futureReplay))
        val oldReplay = replay.copy(title = "12.22 掘金vs雄鹿")
        assertEquals("12.22", sportsMatchDateLabel(oldReplay, nowMs))
        val oldModel = sportsHomeMatchRowModel(oldReplay)
        assertEquals("12.22", oldModel.dateText)
        assertEquals(true, oldModel.hasReplay)
    }
}
