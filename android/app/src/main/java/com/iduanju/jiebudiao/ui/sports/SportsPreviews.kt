package com.iduanju.jiebudiao.ui.sports

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.tooling.preview.Preview
import com.iduanju.jiebudiao.core.plugin.SportsColumn
import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.core.plugin.SportsLine
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsMatchDetail
import com.iduanju.jiebudiao.core.plugin.SportsNews
import com.iduanju.jiebudiao.core.plugin.SportsNewsPage
import com.iduanju.jiebudiao.core.plugin.SportsPlayer
import com.iduanju.jiebudiao.core.plugin.SportsPlayerDetail
import com.iduanju.jiebudiao.core.plugin.SportsSide
import com.iduanju.jiebudiao.core.plugin.SportsStandingGroup
import com.iduanju.jiebudiao.core.plugin.SportsStandingRow
import com.iduanju.jiebudiao.core.plugin.SportsStandings
import com.iduanju.jiebudiao.core.plugin.SportsStat
import com.iduanju.jiebudiao.core.plugin.SportsLabelValue
import com.iduanju.jiebudiao.core.plugin.SportsTeam
import com.iduanju.jiebudiao.core.plugin.SportsTeamDetail
import com.iduanju.jiebudiao.ui.components.LayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjTheme
import java.util.Calendar
import org.json.JSONArray
import org.json.JSONObject

/**
 * Preview-only fixtures and @Preview screens (demo data only).
 * 仅用于 Android Studio 预览的内存演示数据，绝不注入运行时状态、缓存或网络请求。
 * Remote cover URLs are preview-only demo images; logo fixture strings intentionally exercise badge fallback.
 * Kickoff timestamps are pinned to fixed local-calendar hours so "today" slides never drift across midnight.
 */
private val previewBaseMs = System.currentTimeMillis()

private fun previewLocalTime(dayOffset: Int, hour: Int, minute: Int = 0): Long = Calendar.getInstance().apply {
    timeInMillis = System.currentTimeMillis()
    add(Calendar.DAY_OF_YEAR, dayOffset)
    set(Calendar.HOUR_OF_DAY, hour)
    set(Calendar.MINUTE, minute)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

private const val previewCoverFootball = "https://images.unsplash.com/photo-1522778119026-d647f0596c20?w=1200&q=80"
private const val previewCoverBasketball = "https://images.unsplash.com/photo-1546519638-68e109498ffc?w=1200&q=80"

private val previewLeagues = listOf(
    SportsLeague(id = "epl", name = "英格兰足球超级联赛", shortName = "英超", tabs = listOf("matches", "standings", "teams", "news"), sort = 1),
    SportsLeague(id = "nba", name = "NBA 常规赛", shortName = "NBA", tabs = listOf("matches", "standings", "teams"), sort = 2),
    SportsLeague(id = "cba", name = "中国男子篮球职业联赛", shortName = "CBA", tabs = listOf("matches", "standings"), sort = 3),
    SportsLeague(id = "ucl", name = "欧洲冠军联赛", shortName = "欧冠", tabs = listOf("matches", "standings", "news"), sort = 4),
    SportsLeague(id = "laliga", name = "西班牙甲级联赛", shortName = "西甲", tabs = listOf("matches", "standings"), sort = 5),
)

private fun previewLiveMatch(id: String = "m_live_1") = SportsMatch(
    id = id,
    leagueId = "epl",
    title = "阿森纳 vs 利物浦",
    status = "live",
    kickoffMs = previewBaseMs - 68 * 60_000L,
    home = "阿森纳",
    away = "利物浦",
    lines = listOf(
        SportsLine("line_live_1", "主信号", "live", "1080P"),
        SportsLine("line_live_2", "备用高清", "live", "高清"),
    ),
    homeSide = SportsSide("阿森纳", "t_ars", "枪手", score = "2"),
    awaySide = SportsSide("利物浦", "t_liv", "红军", score = "1"),
    leagueName = "英超",
    period = "68'",
    venue = "酋长球场",
    hasLive = true,
    round = "第 17 轮",
)

private fun previewScheduledMatch() = SportsMatch(
    id = "m_sched_2",
    leagueId = "epl",
    title = "曼城 vs 切尔西",
    status = "scheduled",
    kickoffMs = previewBaseMs + 3 * 3600_000L,
    home = "曼城",
    away = "切尔西",
    lines = emptyList(),
    homeSide = SportsSide("曼城", "t_mci", "蓝月亮"),
    awaySide = SportsSide("切尔西", "t_che", "蓝军"),
    leagueName = "英超",
    venue = "阿提哈德球场",
    round = "第 17 轮",
)

private fun previewFinishedReplayMatch() = SportsMatch(
    id = "m_fin_3",
    leagueId = "nba",
    title = "湖人 vs 凯尔特人",
    status = "finished",
    kickoffMs = previewBaseMs - 26 * 3600_000L,
    home = "洛杉矶湖人",
    away = "波士顿凯尔特人",
    lines = listOf(SportsLine("line_replay_1", "全场回放", "replay", "1080P")),
    homeSide = SportsSide("洛杉矶湖人", "t_lal", "湖人", score = "112"),
    awaySide = SportsSide("波士顿凯尔特人", "t_bos", "绿军", score = "108"),
    leagueName = "NBA",
    period = "完场",
    hasReplay = true,
    note = "本轮来源未返回 · [host-carried]",
)

private fun previewStandingsGroup() = SportsStandingGroup(
    name = "积分榜",
    columns = listOf(
        SportsColumn("played", "场次", "center", "narrow"),
        SportsColumn("won", "胜", "center", "narrow"),
        SportsColumn("drawn", "平", "center", "narrow"),
        SportsColumn("lost", "负", "center", "narrow"),
        SportsColumn("gd", "净胜球", "end", "wide", emphasis = true),
        SportsColumn("points", "积分", "center", "narrow", emphasis = true),
    ),
    rows = listOf(
        Triple("阿森纳", 1, listOf("16", "11", "3", "2", "+22", "36")),
        Triple("利物浦", 2, listOf("16", "11", "2", "3", "+20", "35")),
        Triple("曼城", 3, listOf("16", "9", "4", "3", "+16", "31")),
        Triple("切尔西", 4, listOf("16", "8", "4", "4", "+11", "28")),
        Triple("曼联", 5, listOf("16", "7", "3", "6", "-2", "24")),
        Triple("托特纳姆热刺", 6, listOf("16", "6", "2", "8", "-4", "20")),
    ).map { (name, rank, vals) ->
        SportsStandingRow(
            team = SportsSide(name, "standing_${rank}"),
            rank = rank,
            values = mapOf("played" to vals[0], "won" to vals[1], "drawn" to vals[2], "lost" to vals[3], "gd" to vals[4], "points" to vals[5]),
        )
    },
)

private val previewNewsItems = listOf(
    SportsNews(
        id = "news_1",
        title = "焦点战复盘：高位逼抢与边路推进如何决定比赛走势",
        summary = "本场双方在中场展开激烈争夺，定位球效率与换人调整成为左右结果的关键节点。",
        source = "赛事观察室",
        publishedAt = previewBaseMs - 45 * 60_000L,
        leagueId = "epl",
    ),
    SportsNews(
        id = "news_2",
        title = "下一轮赛程前瞻：多支争冠球队迎来连续客场考验",
        summary = "密集赛程下轮换深度将受到检验。",
        source = "联赛速递",
        publishedAt = previewBaseMs - 3 * 3600_000L,
        leagueId = "epl",
    ),
)

/** Preview-only EPL today carousel set: cover slide, badge-composition slide, and compact theme panels. */
private fun previewTodayEplMatches() = listOf(
    previewLiveMatch().copy(
        id = "today_epl_live",
        kickoffMs = previewLocalTime(0, 12, 30),
        cover = previewCoverFootball,
        homeSide = SportsSide("阿森纳", "t_ars", "阿森纳", score = "2"),
        awaySide = SportsSide("利物浦", "t_liv", "利物浦", score = "1"),
    ),
    previewScheduledMatch().copy(
        id = "today_epl_logo",
        kickoffMs = previewLocalTime(0, 19, 30),
        cover = null,
        homeSide = SportsSide("曼城", "t_mci", "曼城", logo = "preview://badge/t_mci"),
        awaySide = SportsSide("切尔西", "t_che", "切尔西", logo = "preview://badge/t_che"),
    ),
    SportsMatch(
        id = "today_epl_panel",
        leagueId = "epl",
        title = "纽卡斯尔联 vs 托特纳姆热刺",
        status = "scheduled",
        kickoffMs = previewLocalTime(0, 21, 15),
        home = "纽卡斯尔联",
        away = "托特纳姆热刺",
        lines = emptyList(),
        homeSide = SportsSide("纽卡斯尔联", "t_new", "纽卡"),
        awaySide = SportsSide("托特纳姆热刺", "t_tot", "热刺"),
        leagueName = "英超",
        venue = "圣詹姆斯公园球场",
        round = "第 18 轮",
    ),
    SportsMatch(
        id = "today_epl_panel_live",
        leagueId = "epl",
        title = "布莱顿 vs 西汉姆联",
        status = "live",
        kickoffMs = previewLocalTime(0, 16, 0),
        home = "布莱顿",
        away = "西汉姆联",
        lines = listOf(SportsLine("preview_live_bha", "主信号", "live", "1080P")),
        homeSide = SportsSide("布莱顿", "t_bha"),
        awaySide = SportsSide("西汉姆联", "t_wh"),
        leagueName = "英超",
        period = "下半场",
        round = "第 18 轮",
        hasLive = true,
    ),
)

private fun previewNonTodayEplMatches() = listOf(
    previewScheduledMatch().copy(id = "tomorrow_epl", kickoffMs = previewLocalTime(1, 19, 30)),
    previewFinishedReplayMatch().copy(
        id = "yesterday_epl",
        leagueId = "epl",
        leagueName = "英超",
        kickoffMs = previewLocalTime(-1, 20, 0),
        homeSide = SportsSide("阿斯顿维拉", "t_avl", "维拉", score = "2"),
        awaySide = SportsSide("曼联", "t_mun", "曼联", score = "2"),
        home = "阿斯顿维拉",
        away = "曼联",
    ),
    SportsMatch(
        id = "untimed_epl",
        leagueId = "epl",
        title = "富勒姆 vs 狼队",
        status = "scheduled",
        kickoffMs = 0L,
        home = "富勒姆",
        away = "狼队",
        lines = emptyList(),
        leagueName = "英超",
    ),
)

private fun previewTodayCbaMatches() = listOf(
    SportsMatch(
        id = "cba_live_noscore",
        leagueId = "cba",
        title = "广东华南虎 vs 辽宁本钢",
        status = "live",
        kickoffMs = previewLocalTime(0, 19, 35),
        home = "广东华南虎",
        away = "辽宁本钢",
        lines = emptyList(),
        homeSide = SportsSide("广东华南虎", "cba_gd", "广东"),
        awaySide = SportsSide("辽宁本钢", "cba_ln", "辽宁"),
        leagueName = "CBA",
        period = "第3节",
    ),
    SportsMatch(
        id = "cba_sched_noscore",
        leagueId = "cba",
        title = "浙江稠州金租 vs 北京北汽",
        status = "scheduled",
        kickoffMs = previewLocalTime(0, 19, 35),
        home = "浙江稠州金租",
        away = "北京北汽",
        lines = emptyList(),
        homeSide = SportsSide("浙江稠州金租", "cba_zj", "浙江"),
        awaySide = SportsSide("北京北汽", "cba_bj", "北京"),
        leagueName = "CBA",
        round = "常规赛第 22 轮",
        venue = "杭州奥体中心",
    ),
)

private fun previewTodayNbaMatches() = listOf(
    previewFinishedReplayMatch().copy(
        id = "nba_today_1",
        status = "live",
        kickoffMs = previewLocalTime(0, 11, 0),
        cover = previewCoverBasketball,
        period = "第四节",
        hasReplay = false,
        lines = listOf(SportsLine("nba_live_line", "主信号", "live", "1080P")),
    ),
)

private fun previewHomeState() = SportsHomeState(
    loading = false,
    sources = listOf(
        SportsHomeSource(
            pluginId = "preview.source.a",
            pluginName = "示例赛事源A（预览）",
            leagues = SportsSection(data = previewLeagues),
            matches = SportsSection(
                data = previewTodayEplMatches() + previewNonTodayEplMatches() +
                    previewTodayCbaMatches() + previewTodayNbaMatches(),
            ),
            standings = SportsSection(data = SportsStandings(listOf(previewStandingsGroup()))),
            news = SportsSection(data = SportsNewsPage(previewNewsItems, page = 1, hasMore = false)),
        ),
        // Duplicate match id from a second source verifies composite keys never collide.
        SportsHomeSource(
            pluginId = "preview.source.b",
            pluginName = "示例赛事源B（预览）",
            leagues = SportsSection(data = listOf(previewLeagues.first())),
            matches = SportsSection(
                data = listOf(previewLiveMatch("today_epl_live"), previewScheduledMatch()),
                offline = true,
                stale = true,
                error = "连接超时，已回退缓存",
            ),
        ),
    ),
)

@Composable
private fun PreviewShell(dark: Boolean, wide: Boolean = false, reduceMotion: Boolean = true, content: @Composable () -> Unit) {
    val base = LocalLayoutMetrics.current
    val metrics = if (wide) LayoutMetrics(widthDp = 1024, heightDp = 860, smallestWidthDp = 860) else base
    CompositionLocalProvider(LocalReduceMotion provides reduceMotion, LocalLayoutMetrics provides metrics) {
        IdjTheme(dark = dark) { content() }
    }
}

// MARK: Home previews

@Preview(name = "SportsHome-Light", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun PreviewSportsHomeLight() {
    PreviewShell(dark = false) {
        SportsHomeContent(
            state = previewHomeState(),
            hasInstalledSportsPlugin = true,
            followedKeys = setOf(SportsEntityKey("preview.source.a", "t_ars")),
            leadMinutes = 15,
            selectedLeague = null,
            statusFilter = SportsHomeStatusFilter.ALL,
            onStatusFilterChange = {}, onSelectLeague = {}, onRefresh = {}, onRetryInitial = {},
            onOpenInstall = {}, onOpenLeague = { _, _ -> }, onOpenMatch = { _, _, _ -> },
            onOpenNews = { _, _, _ -> }, onOpenReminderSettings = {},
        )
    }
}

@Preview(name = "SportsHome-Dark", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun PreviewSportsHomeDark() {
    PreviewShell(dark = true) {
        SportsHomeContent(
            state = previewHomeState(), hasInstalledSportsPlugin = true, followedKeys = emptySet(), leadMinutes = 0,
            selectedLeague = SportsLeagueKey("preview.source.a", "nba"), statusFilter = SportsHomeStatusFilter.ALL,
            onStatusFilterChange = {}, onSelectLeague = {}, onRefresh = {}, onRetryInitial = {},
            onOpenInstall = {}, onOpenLeague = { _, _ -> }, onOpenMatch = { _, _, _ -> },
            onOpenNews = { _, _, _ -> }, onOpenReminderSettings = {},
        )
    }
}

@Preview(name = "SportsHome-MotionOn", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun PreviewSportsHomeMotionOn() {
    PreviewShell(dark = false, reduceMotion = false) {
        SportsHomeContent(
            state = previewHomeState(), hasInstalledSportsPlugin = true,
            selectedLeague = SportsLeagueKey("preview.source.a", "epl"),
            onRefresh = {}, onRetryInitial = {}, onOpenInstall = {},
            onOpenLeague = { _, _ -> }, onOpenMatch = { _, _, _ -> }, onOpenNews = { _, _, _ -> },
        )
    }
}

@Preview(name = "SportsHome-320dp", showBackground = true, widthDp = 320, heightDp = 900)
@Composable
private fun PreviewSportsHome320() {
    PreviewShell(dark = true) {
        SportsHomeContent(
            state = previewHomeState(), hasInstalledSportsPlugin = true, followedKeys = emptySet(), leadMinutes = 30,
            selectedLeague = null, statusFilter = SportsHomeStatusFilter.ALL,
            onStatusFilterChange = {}, onSelectLeague = {}, onRefresh = {}, onRetryInitial = {},
            onOpenInstall = {}, onOpenLeague = { _, _ -> }, onOpenMatch = { _, _, _ -> },
            onOpenNews = { _, _, _ -> }, onOpenReminderSettings = {},
        )
    }
}

@Preview(name = "SportsHome-FontScale2", showBackground = true, widthDp = 390, heightDp = 1100, fontScale = 2.0f)
@Composable
private fun PreviewSportsHomeLargeFont() {
    PreviewShell(dark = false) {
        SportsHomeContent(
            state = previewHomeState(), hasInstalledSportsPlugin = true, followedKeys = emptySet(), leadMinutes = 15,
            selectedLeague = null, statusFilter = SportsHomeStatusFilter.ALL,
            onStatusFilterChange = {}, onSelectLeague = {}, onRefresh = {}, onRetryInitial = {},
            onOpenInstall = {}, onOpenLeague = { _, _ -> }, onOpenMatch = { _, _, _ -> },
            onOpenNews = { _, _, _ -> }, onOpenReminderSettings = {},
        )
    }
}

@Preview(name = "SportsHome-WideTablet", showBackground = true, widthDp = 1024, heightDp = 860)
@Composable
private fun PreviewSportsHomeWide() {
    PreviewShell(dark = true, wide = true) {
        SportsHomeContent(
            state = previewHomeState(), hasInstalledSportsPlugin = true, followedKeys = emptySet(), leadMinutes = 15,
            selectedLeague = null, statusFilter = SportsHomeStatusFilter.ALL,
            onStatusFilterChange = {}, onSelectLeague = {}, onRefresh = {}, onRetryInitial = {},
            onOpenInstall = {}, onOpenLeague = { _, _ -> }, onOpenMatch = { _, _, _ -> },
            onOpenNews = { _, _, _ -> }, onOpenReminderSettings = {},
        )
    }
}

@Preview(name = "SportsHome-NoTodayMatches", showBackground = true, widthDp = 360, heightDp = 840)
@Composable
private fun PreviewSportsHomeNoTodayMatches() {
    PreviewShell(dark = false) {
        val base = previewHomeState()
        val noToday = base.copy(
            sources = base.sources.map { source ->
                if (source.pluginId == "preview.source.a") {
                    source.copy(matches = SportsSection(data = previewNonTodayEplMatches()))
                } else source
            },
        )
        SportsHomeContent(
            state = noToday, hasInstalledSportsPlugin = true, selectedLeague = null,
            onRefresh = {}, onRetryInitial = {},
            onOpenInstall = {}, onOpenLeague = { _, _ -> }, onOpenMatch = { _, _, _ -> },
            onOpenNews = { _, _, _ -> },
        )
    }
}

@Preview(name = "SportsHome-CbaNoScore", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun PreviewSportsHomeCbaNoScore() {
    PreviewShell(dark = true) {
        SportsHomeContent(
            state = previewHomeState(), hasInstalledSportsPlugin = true,
            selectedLeague = SportsLeagueKey("preview.source.a", "cba"),
            onRefresh = {}, onRetryInitial = {},
            onOpenInstall = {}, onOpenLeague = { _, _ -> }, onOpenMatch = { _, _, _ -> },
            onOpenNews = { _, _, _ -> },
        )
    }
}

@Preview(name = "SportsHome-RefreshingOldData", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun PreviewSportsHomeRefreshing() {
    PreviewShell(dark = true) {
        SportsHomeContent(
            state = previewHomeState().copy(loading = true), hasInstalledSportsPlugin = true, followedKeys = emptySet(), leadMinutes = 15,
            selectedLeague = null, statusFilter = SportsHomeStatusFilter.ALL,
            onStatusFilterChange = {}, onSelectLeague = {}, onRefresh = {}, onRetryInitial = {},
            onOpenInstall = {}, onOpenLeague = { _, _ -> }, onOpenMatch = { _, _, _ -> },
            onOpenNews = { _, _, _ -> }, onOpenReminderSettings = {},
        )
    }
}

@Preview(name = "SportsHome-NotInstalled", showBackground = true, widthDp = 360, heightDp = 760)
@Composable
private fun PreviewSportsHomeNotInstalled() {
    PreviewShell(dark = false) {
        SportsHomeContent(
            state = SportsHomeState(loading = false), hasInstalledSportsPlugin = false, followedKeys = emptySet(), leadMinutes = 0,
            selectedLeague = null, statusFilter = SportsHomeStatusFilter.ALL,
            onStatusFilterChange = {}, onSelectLeague = {}, onRefresh = {}, onRetryInitial = {},
            onOpenInstall = {}, onOpenLeague = { _, _ -> }, onOpenMatch = { _, _, _ -> },
            onOpenNews = { _, _, _ -> }, onOpenReminderSettings = {},
        )
    }
}

// MARK: League / standings previews

private fun previewLeagueState(tab: String) = SportsLeagueState(
    pluginId = "preview.source.a",
    league = previewLeagues.first(),
    matches = SportsSection(data = listOf(previewLiveMatch(), previewScheduledMatch(), previewFinishedReplayMatch())),
    standings = SportsSection(data = SportsStandings(listOf(previewStandingsGroup()))),
    teams = SportsSection(data = listOf(SportsTeam("t_ars", "阿森纳", record = "11胜3平2负", rank = 1), SportsTeam("t_liv", "利物浦", record = "11胜2平3负", rank = 2))),
    news = SportsSection(data = SportsNewsPage(previewNewsItems, 1, false)),
    activeTab = tab,
)

@Preview(name = "SportsLeague-StandingsLight", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun PreviewLeagueStandingsLight() {
    PreviewShell(dark = false) {
        SportsLeagueContent(
            state = previewLeagueState("standings"), leagueId = "epl", pluginId = "preview.source.a", sourceLabel = "示例赛事源A（预览）",
            onBack = {}, onRetry = {}, onSelectTab = {}, onOpenMatch = { _, _, _ -> }, onOpenTeam = { _, _, _ -> }, onOpenNews = { _, _, _ -> },
        )
    }
}

@Preview(name = "SportsLeague-StandingsDark320Font2", showBackground = true, widthDp = 320, heightDp = 960, fontScale = 2.0f)
@Composable
private fun PreviewLeagueStandingsDarkLarge() {
    PreviewShell(dark = true) {
        SportsLeagueContent(
            state = previewLeagueState("standings"), leagueId = "epl", pluginId = "preview.source.a", sourceLabel = "示例赛事源A（预览）",
            onBack = {}, onRetry = {}, onSelectTab = {}, onOpenMatch = { _, _, _ -> }, onOpenTeam = { _, _, _ -> }, onOpenNews = { _, _, _ -> },
        )
    }
}

// MARK: Match detail previews

private fun previewMatchDetailState(canPlay: Boolean = true, noSignal: Boolean = false): SportsMatchState {
    val baseMatch = if (noSignal) previewScheduledMatch() else previewLiveMatch()
    val detail = SportsMatchDetail(
        match = baseMatch.copy(
            leagueName = "英超",
            period = if (noSignal) null else "68'",
            round = "第 17 轮",
            venue = "酋长球场",
        ),
        periodScores = if (noSignal) JSONObject().put("scores", JSONObject().put("第1节", "28-24").put("第2节", "31-29"))
            else JSONObject().put("periods", JSONArray().put(JSONObject().put("label", "上半场").put("home", "1").put("away", "0")).put(JSONObject().put("label", "下半场").put("home", "1").put("away", "1"))),
        stats = listOf(
            JSONObject().put("label", "控球率").put("home", "54%").put("away", "46%"),
            JSONObject().put("label", "射正").put("home", "6").put("away", "4"),
            JSONObject().put("label", "角球").put("value", "8"),
        ),
        homeRoster = listOf(
            SportsPlayer("p_1", "萨卡", position = "前锋", number = "7"),
            SportsPlayer("p_2", "厄德高", position = "中场", number = "8"),
            SportsPlayer("p_3", "赖斯", position = "中场", number = "41"),
        ),
        awayRoster = listOf(
            SportsPlayer("p_4", "萨拉赫", position = "前锋", number = "11"),
            SportsPlayer("p_5", "范戴克", position = "后卫", number = "4"),
        ),
        news = previewNewsItems.take(1),
        blocks = emptyList(),
    )
    return SportsMatchState(detail = SportsSection(data = detail), canPlay = canPlay)
}

@Preview(name = "SportsMatch-LiveDetailDark", showBackground = true, widthDp = 390, heightDp = 920)
@Composable
private fun PreviewMatchDetailDark() {
    PreviewShell(dark = true) {
        SportsMatchDetailContent(
            state = previewMatchDetailState(), pluginId = "preview.source.a", sourceLabel = "示例赛事源A（预览）",
            followedKeys = setOf(SportsEntityKey("preview.source.a", "t_ars")),
            onBack = {}, onRetry = {}, onPlayLine = { _, _, _ -> }, onOpenTeam = { _, _, _ -> },
            onOpenPlayer = { _, _, _, _ -> }, onOpenNews = { _, _, _ -> },
        )
    }
}

@Preview(name = "SportsMatch-DetailLight320Font2", showBackground = true, widthDp = 320, heightDp = 1100, fontScale = 2.0f)
@Composable
private fun PreviewMatchDetailLarge() {
    PreviewShell(dark = false) {
        SportsMatchDetailContent(
            state = previewMatchDetailState(), pluginId = "preview.source.a", sourceLabel = "示例赛事源A（预览）",
            followedKeys = emptySet(), onBack = {}, onRetry = {}, onPlayLine = { _, _, _ -> }, onOpenTeam = { _, _, _ -> },
            onOpenPlayer = { _, _, _, _ -> }, onOpenNews = { _, _, _ -> },
        )
    }
}

@Preview(name = "SportsMatch-ScheduledNoSignal", showBackground = true, widthDp = 360, heightDp = 900)
@Composable
private fun PreviewMatchNoSignal() {
    PreviewShell(dark = false) {
        SportsMatchDetailContent(
            state = previewMatchDetailState(noSignal = true), pluginId = "preview.source.a", sourceLabel = "示例赛事源A（预览）",
            followedKeys = emptySet(), onBack = {}, onRetry = {}, onPlayLine = { _, _, _ -> }, onOpenTeam = { _, _, _ -> },
            onOpenPlayer = { _, _, _, _ -> }, onOpenNews = { _, _, _ -> },
        )
    }
}

// MARK: Team / Player / News previews

@Preview(name = "SportsTeam-Dark", showBackground = true, widthDp = 390, heightDp = 900)
@Composable
private fun PreviewTeamDark() {
    PreviewShell(dark = true) {
        SportsTeamContent(
            detail = SportsTeamDetail(
                team = SportsTeam("t_ars", "阿森纳", shortName = "枪手", record = "11胜3平2负", rank = 1),
                description = "北伦敦传统豪门，以快速传切与青训体系著称。",
                venue = "酋长球场",
                coach = "阿尔特塔",
                roster = listOf(SportsPlayer("p_1", "萨卡", position = "右边锋", number = "7"), SportsPlayer("p_3", "赖斯", position = "后腰", number = "41")),
                matches = listOf(previewLiveMatch(), previewScheduledMatch()),
                news = previewNewsItems,
                blocks = emptyList(),
                followable = true,
            ),
            loading = false, error = null, following = true, pluginId = "preview.source.a", leagueId = "epl",
            onBack = {}, onRetry = {}, onToggleFollow = {}, onOpenMatch = { _, _, _ -> }, onOpenPlayer = { _, _, _, _ -> },
        )
    }
}

@Preview(name = "SportsPlayer-Light", showBackground = true, widthDp = 390, heightDp = 900)
@Composable
private fun PreviewPlayerLight() {
    PreviewShell(dark = false) {
        SportsPlayerContent(
            detail = SportsPlayerDetail(
                player = SportsPlayer("p_1", "布卡约·萨卡", position = "右边锋", number = "7"),
                team = SportsSide("阿森纳", "t_ars"),
                description = "英格兰国脚，主要活动于右路，兼具内切射门与边路传中能力。",
                stats = listOf(SportsStat("出场", "24", "本赛季"), SportsStat("进球", "12"), SportsStat("助攻", "9", "联赛+欧战"), SportsStat("场均评分", "7.4")),
                career = listOf(SportsLabelValue("2025-2026", "阿森纳 · 24 场 12 球"), SportsLabelValue("2024-2025", "阿森纳 · 35 场 14 球")),
                blocks = emptyList(),
            ),
            loading = false, error = null, onBack = {}, onRetry = {},
        )
    }
}

@Preview(name = "SportsNews-Light320", showBackground = true, widthDp = 320, heightDp = 900)
@Composable
private fun PreviewNewsLight() {
    PreviewShell(dark = false) {
        SportsNewsContent(news = previewNewsItems.first(), loading = false, error = null, onBack = {}, onRetry = {})
    }
}
