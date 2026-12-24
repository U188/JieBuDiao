package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.core.plugin.SportsColumn
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsSide
import com.iduanju.jiebudiao.core.plugin.SportsStandingGroup
import com.iduanju.jiebudiao.core.plugin.SportsLeague
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import java.util.Locale

@Composable
internal fun SportsStatusBadge(
    match: SportsMatch,
    modifier: Modifier = Modifier,
) {
    val c = IdjThemeColors
    val label = sportsStatusLabel(match.status)
    val (bg, ink, dot) = when (match.status.trim().lowercase()) {
        "live" -> Triple(c.dangerSoft, c.danger, c.danger)
        "scheduled" -> Triple(c.accentSoft, c.accent, null)
        "postponed" -> Triple(c.warmSoft, c.accentWarm, null)
        else -> Triple(c.elevated, c.secondary, null)
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .heightIn(min = 26.dp)
            .padding(horizontal = 9.dp, vertical = 4.dp)
            .semantics(mergeDescendants = true) { contentDescription = "比赛状态：$label" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (dot != null) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(dot))
        }
        Text(label, color = ink, fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SportsStatusBadgeText(status: String) {
    val c = IdjThemeColors
    val label = sportsStatusLabel(status)
    Text(label, color = if (status == "live") c.danger else c.secondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
}

@Composable
private fun MatchCardTeamLine(
    side: SportsSide?,
    fallbackName: String,
    score: String?,
    isWinnerHighlight: Boolean,
) {
    val c = IdjThemeColors
    val name = sportsSideTitle(side, fallbackName)
    val fontScale = LocalDensity.current.fontScale
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SportsLogoBadge(url = side?.logo, label = name, size = 28.dp)
        Text(
            text = name,
            color = c.text,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            fontWeight = if (isWinnerHighlight) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = if (fontScale >= 1.35f) 3 else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (score != null) {
            Text(
                text = score,
                color = c.text,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.widthIn(min = 22.dp),
            )
        }
    }
}

@Composable
private fun SportsHomeMatchTrailing(model: SportsHomeMatchRowModel) {
    val c = IdjThemeColors
    if (model.scoreText != null) {
        Text(
            text = model.scoreText,
            color = if (model.isLive) c.danger else c.text,
            fontFamily = SportsType.Display,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            maxLines = 1,
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.widthIn(min = 48.dp),
        )
    } else {
        val text = if (!model.isLive && model.hasReplay) "录像回放" else model.statusText
        Text(
            text = text,
            color = if (model.isLive) c.danger else if (model.hasReplay) c.text else c.secondary,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = if (model.hasReplay) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.widthIn(min = 56.dp),
        )
    }
}

/**
 * Lightweight home-only schedule row (not used by detail/league screens): fontScale-aware narrow kickoff column,
 * weighted "home vs away" matchup, small league tag and right-aligned real score or status.
 * Two-line adaptation happens only on narrow (~320dp) rows, larger fontScale, or long team names.
 * Never draws a per-match thick card, never invents 0:0 and never repeats per-row source labels.
 */
@Composable
internal fun SportsHomeMatchRow(
    match: SportsMatch,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    league: SportsLeague? = null,
    showDate: Boolean = false,
) {
    val c = IdjThemeColors
    val interaction = remember { MutableInteractionSource() }
    val fontScale = LocalDensity.current.fontScale
    val model = sportsHomeMatchRowModel(match, league)
    val accessibilitySummary = buildString {
        append(model.homeName).append(" 对阵 ").append(model.awayName).append("，")
        if (model.scoreText != null) append("比分 ").append(model.scoreText.replace(":", " 比 ")).append("，")
        append(model.statusText).append("，时间 ").append(model.timeText).append("，点击查看比赛详情")
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .sportsPressFeedback(interaction, onClick)
            .semantics(mergeDescendants = true) { contentDescription = accessibilitySummary },
    ) {
        val twoLine = sportsHomeMatchRowUsesTwoLines(maxWidth.value, fontScale, model.homeName, model.awayName)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(vertical = if (twoLine) 4.dp else 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (showDate && model.dateText != null) {
                Column(
                    modifier = Modifier.width(sportsHomeMatchTimeColumnWidthDp(fontScale).dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    Text(
                        text = model.dateText,
                        color = c.secondary,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        maxLines = 1,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Text(
                        text = model.timeText,
                        color = if (model.isLive) c.danger else c.text,
                        fontFamily = SportsType.Display,
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
            } else {
                Text(
                    text = model.timeText,
                    color = if (model.isLive) c.danger else c.text,
                    fontFamily = SportsType.Display,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    modifier = Modifier.width(sportsHomeMatchTimeColumnWidthDp(fontScale).dp),
                )
            }
            if (twoLine) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = model.matchupText,
                        color = c.text,
                        fontFamily = SportsType.Display,
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (model.leagueTag != null) {
                        SportsHomeLeagueTag(model.leagueTag, Modifier.padding(top = 2.dp))
                    }
                }
            } else {
                Text(
                    text = model.matchupText,
                    color = c.text,
                    fontFamily = SportsType.Display,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (model.leagueTag != null) SportsHomeLeagueTag(model.leagueTag)
            }
            SportsHomeMatchTrailing(model)
        }
    }
}

@Composable
private fun SportsHomeLeagueTag(tag: String, modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    Text(
        text = tag,
        color = c.secondary,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = modifier
            .border(1.dp, c.cardBorder, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
    )
}

/**
 * Shared column geometry for the collapsed home standings summary. Only real non-rank columns from
 * the group are used (never guessed keys); up to 3 fit standard widths, narrow/large-font widths
 * keep at most 2 beside rank+team, and team always retains a readable minimum width.
 */
internal data class SportsHomeStandingsSummaryLayout(
    val columns: List<SportsColumn>,
    val rankWidthDp: Float,
    val teamMinWidthDp: Float,
    val metricWidthDp: Float,
    val gapDp: Float,
) {
    val minTableWidthDp: Float
        get() = rankWidthDp + teamMinWidthDp + columns.size * metricWidthDp + (columns.size + 1) * gapDp
}

internal fun sportsHomeStandingsSummaryLayout(
    availableWidthDp: Float,
    fontScale: Float,
    groupColumns: List<SportsColumn>,
): SportsHomeStandingsSummaryLayout {
    val candidates = groupColumns.filter { column ->
        val key = column.key.trim()
        key.isNotEmpty() && !key.equals("rank", ignoreCase = true) && column.label.trim() != "排名"
    }.distinctBy { it.key.trim() }
    val scale = fontScale.coerceIn(1f, 1.4f)
    val gapDp = 3f
    // Proportional division: rank ~6%, team ~46%, remaining shared evenly across real metric columns.
    val rankWidthDp = (availableWidthDp * 0.06f).coerceIn(16f * scale, 24f * scale)
    val teamMinWidthDp = (availableWidthDp * 0.46f).coerceIn(70f * scale.coerceAtMost(1.2f), 180f)
    val maxCount = if (availableWidthDp < 280f || fontScale >= 1.3f) 2 else 3
    var visible = candidates.take(maxCount)
    var metricWidthDp = 0f
    while (visible.isNotEmpty()) {
        val each = (availableWidthDp - rankWidthDp - teamMinWidthDp - (visible.size + 1) * gapDp) / visible.size
        if (each >= 36f * scale) {
            metricWidthDp = (each - 0.5f).coerceAtMost(64f * scale)
            break
        }
        visible = visible.dropLast(1)
    }
    if (visible.size == 1) {
        candidates.firstOrNull { it.emphasis }?.let { visible = listOf(it) }
    }
    if (visible.isEmpty() && candidates.isNotEmpty()) {
        visible = candidates.take(1)
        metricWidthDp = (availableWidthDp - rankWidthDp - teamMinWidthDp - 2f * gapDp)
            .coerceAtLeast(36f * scale).coerceAtMost(64f * scale)
    }
    return SportsHomeStandingsSummaryLayout(
        columns = visible,
        rankWidthDp = rankWidthDp,
        teamMinWidthDp = teamMinWidthDp,
        metricWidthDp = metricWidthDp,
        gapDp = gapDp,
    )
}

/**
 * Compact home standings summary table (max 3 rows from one real group, rank + team + up to 3 real
 * non-rank metric columns). Header and row cells share the exact same column spec and per-column align;
 * metric values share a single 14.sp size, tnum figures and "—" for missing values. No row navigation.
 */
@Composable
internal fun SportsHomeStandingsSummaryTable(
    summary: SportsHomeStandingsSummary,
    modifier: Modifier = Modifier,
    onOpenTeam: (String) -> Unit = {},
) {
    val c = IdjThemeColors
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val layout = sportsHomeStandingsSummaryLayout(maxWidth.value, fontScale, summary.group.columns)
        val needsScroll = layout.minTableWidthDp > maxWidth.value + 0.5f
        val outerModifier = if (needsScroll) {
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        } else {
            Modifier.fillMaxWidth()
        }
        val tableModifier = if (needsScroll) Modifier.width(layout.minTableWidthDp.dp) else Modifier.fillMaxWidth()

        Box(modifier = outerModifier) {
            Column(modifier = tableModifier) {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(layout.gapDp.dp),
                ) {
                    Spacer(modifier = Modifier.width(layout.rankWidthDp.dp))
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Spacer(modifier = Modifier.size(16.dp))
                        Text(
                            text = "球队",
                            color = c.secondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            textAlign = TextAlign.Start,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    layout.columns.forEach { column ->
                        Text(
                            text = column.label.ifBlank { column.key },
                            color = if (column.emphasis) c.text else c.secondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontWeight = if (column.emphasis) FontWeight.SemiBold else FontWeight.Normal,
                            textAlign = sportsColumnAlign(column.align),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(layout.metricWidthDp.dp),
                        )
                    }
                }
                HorizontalDivider(color = c.hairline)
                summary.rows.forEachIndexed { index, row ->
                    if (index > 0) HorizontalDivider(color = c.hairline)
                    val teamId = row.team.id?.takeIf(String::isNotBlank)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 32.dp)
                            .then(if (teamId != null) Modifier.clickable(role = Role.Button) { onOpenTeam(teamId) } else Modifier)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(layout.gapDp.dp),
                    ) {
                        Text(
                            text = row.rank?.toString() ?: "—",
                            color = row.rank?.let { c.rankColor(it) } ?: c.secondary,
                            fontFamily = SportsType.Display,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Start,
                            maxLines = 1,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier.width(layout.rankWidthDp.dp),
                        )
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            SportsLogoBadge(url = row.team.logo, label = row.team.name, size = 16.dp)
                            Text(
                                text = row.team.name,
                                color = c.text,
                                fontFamily = SportsType.Display,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        layout.columns.forEach { column ->
                            Text(
                                text = sportsHomeStandingsValue(row, column),
                                color = if (column.emphasis) c.text else c.secondary,
                                fontFamily = SportsType.Display,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                fontWeight = if (column.emphasis) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = sportsColumnAlign(column.align),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier.width(layout.metricWidthDp.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Compact proportional table for one real standing group, used by side-by-side conference comparison. */
@Composable
internal fun SportsHomeStandingsGroupTable(
    group: SportsStandingGroup,
    modifier: Modifier = Modifier,
    maxRows: Int = 5,
    onOpenTeam: (String) -> Unit = {},
) {
    SportsHomeStandingsSummaryTable(
        summary = SportsHomeStandingsSummary(
            group = group,
            sectionTitle = group.name.orEmpty(),
            rows = group.rows.take(maxRows),
            metricColumn = null,
        ),
        modifier = modifier,
        onOpenTeam = onOpenTeam,
    )
}

/**
 * Compact schedule row card: league + status header, two team lines with right-aligned tabular scores
 * (or a clear kickoff time / 时间待定 in metadata when no score exists), source and clean note footer.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SportsMatchCard(
    match: SportsMatch,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sourceLabel: String? = null,
    compact: Boolean = false,
) {
    val c = IdjThemeColors
    val interaction = remember { MutableInteractionSource() }
    val scores = sportsScorePair(match)
    val period = match.period?.takeIf(String::isNotBlank)
    val round = match.round?.takeIf(String::isNotBlank)
    val note = sportsCleanNote(match.note)
    val leagueLabel = match.leagueName?.takeIf { !compact && it.isNotBlank() }
    val kickoff = sportsKickoffFull(match.kickoffMs)
    val accessibilitySummary = buildString {
        append(sportsSideTitle(match.homeSide, match.home))
        append(" 对阵 ")
        append(sportsSideTitle(match.awaySide, match.away))
        append("，")
        if (scores != null) append("比分 ${scores.first} 比 ${scores.second}，")
        append(sportsStatusLabel(match.status))
        append("，点击查看比赛详情")
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (compact) Modifier else Modifier.sportsSurface(radius = 16.dp, backgroundColor = c.surface))
            .sportsPressFeedback(interaction, onClick)
            .semantics(mergeDescendants = true) { contentDescription = accessibilitySummary }
            .padding(horizontal = if (compact) 2.dp else 14.dp, vertical = if (compact) 5.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SportsMeta(
                text = listOfNotNull(leagueLabel, round).joinToString(" · ").ifBlank { "赛事" },
                modifier = Modifier.weight(1f),
                color = c.secondary,
                maxLines = 1,
            )
            SportsStatusBadge(match)
        }
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 7.dp)) {
            MatchCardTeamLine(match.homeSide, match.home, scores?.first, match.homeSide?.winner == true)
            MatchCardTeamLine(match.awaySide, match.away, scores?.second, match.awaySide?.winner == true)
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SportsMeta(
                text = when {
                    kickoff != null && match.kickoffMs > 0L -> kickoff
                    isSportsLive(match) -> "正在进行"
                    else -> "时间待定"
                },
                color = if (kickoff == null && !isSportsLive(match)) c.tertiary else c.text,
            )
            if (period != null) {
                SportsMeta(period, color = if (isSportsLive(match)) c.danger else c.secondary)
            } else if (scores == null && kickoff == null) {
                SportsStatusBadgeText(match.status)
            }
            if (note != null) SportsMeta(note)
            if (!sourceLabel.isNullOrBlank()) SportsMeta("来源 $sourceLabel", color = c.tertiary)
        }
    }
}

/**
 * One page of the current league's today-schedule carousel: full-bleed editorial 2:1 hero with the
 * live/finished line, single-line serif matchup + real score, and an in-frame real detail/replay CTA.
 * Priority: real cover photo (with scrim) -> theme-color panel with real team badges -> plain panel.
 */
@Composable
internal fun SportsTodayHeroCard(
    match: SportsMatch,
    pageIndex: Int,
    pageCount: Int,
    onOpenMatch: () -> Unit,
    modifier: Modifier = Modifier,
    league: SportsLeague? = null,
    dateLabel: String? = null,
) {
    val c = IdjThemeColors
    val fontScale = LocalDensity.current.fontScale
    val interaction = remember { MutableInteractionSource() }
    val coverUrl = match.cover?.trim()?.takeIf(String::isNotEmpty)
    var coverFailed by remember(coverUrl) { mutableStateOf(false) }
    val homeLogo = match.homeSide?.logo?.takeIf(String::isNotBlank)
    val awayLogo = match.awaySide?.logo?.takeIf(String::isNotBlank)
    val hasLogoArt = homeLogo != null || awayLogo != null

    val scores = sportsScorePair(match)
    val live = isSportsLive(match)
    val homeShort = sportsSideShortTitle(match.homeSide, match.home)
    val awayShort = sportsSideShortTitle(match.awaySide, match.away)
    val leagueLabel = league?.shortName?.takeIf(String::isNotBlank)
        ?: league?.name?.takeIf(String::isNotBlank)
        ?: match.leagueName?.takeIf(String::isNotBlank)
    val roundLabel = match.round?.takeIf(String::isNotBlank)
    val venueLabel = match.venue?.takeIf(String::isNotBlank)
    val periodText = match.period?.takeIf(String::isNotBlank)?.replace('\n', ' ')?.trim()?.takeIf(String::isNotEmpty)
    val kickoffTime = sportsKickoffTime(match.kickoffMs)
    val ctaLabel = sportsHeroCtaLabel(match)
    val liveLine = when {
        live && periodText != null && periodText.length <= 12 -> "直播中 · $periodText"
        live -> "直播中"
        match.status.trim().lowercase(Locale.ROOT) == "finished" -> listOfNotNull(dateLabel, "已完场").joinToString(" · ")
        match.status.trim().lowercase(Locale.ROOT) == "scheduled" && kickoffTime != null -> "今日 $kickoffTime"
        else -> listOfNotNull(dateLabel, sportsStatusLabel(match.status)).joinToString(" · ")
    }
    val subtitle = listOfNotNull(
        leagueLabel,
        roundLabel,
        if (scores == null) kickoffTime else null,
        venueLabel,
    ).joinToString(" · ")
    val accessibilitySummary = buildString {
        append("赛事轮播第 ").append(pageIndex + 1).append(" 场，共 ").append(pageCount).append(" 场")
        if (dateLabel != null) append("，日期 ").append(dateLabel)
        append("：")
        append(sportsSideTitle(match.homeSide, match.home)).append(" 对阵 ").append(sportsSideTitle(match.awaySide, match.away))
        if (scores != null) append("，比分 ").append(scores.first).append(" 比 ").append(scores.second)
        append("，").append(sportsStatusLabel(match.status))
        if (kickoffTime != null) append("，时间 ").append(kickoffTime)
        append("，点击").append(ctaLabel)
    }

    val heroSize = if (fontScale < 1.35f) Modifier.aspectRatio(2f / 1f) else Modifier.heightIn(min = 200.dp)

    if (coverUrl != null && !coverFailed) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .then(heroSize)
                .background(Color(0xFF151922))
                .sportsPressFeedback(interaction, onOpenMatch)
                .semantics(mergeDescendants = true) { contentDescription = accessibilitySummary },
        ) {
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
                onError = { coverFailed = true },
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(0.18f),
                        0.34f to Color.Black.copy(0.10f),
                        0.62f to Color.Black.copy(0.50f),
                        1f to Color.Black.copy(0.88f),
                    ),
                ),
            )
            EditorialHeroContent(
                liveLine = liveLine,
                live = live,
                homeName = homeShort,
                awayName = awayShort,
                score = scores?.let { "${it.first} : ${it.second}" },
                subtitle = subtitle,
                ctaLabel = ctaLabel,
                primaryColor = Color.White,
                secondaryColor = Color.White.copy(0.82f),
                dotColor = if (live) Color(0xFFFF6B6B) else c.accentWarm,
                ctaBorder = Color.White.copy(0.72f),
                ctaInk = Color.White,
                fontScale = fontScale,
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp),
            )
        }
        return
    }

    // No cover: editorial panel on theme surface, with real team badges when available.
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(heroSize)
            .background(c.surface)
            .background(Brush.linearGradient(listOf(c.accentSoft, c.surface, c.surface)))
            .sportsPressFeedback(interaction, onOpenMatch)
            .semantics(mergeDescendants = true) { contentDescription = accessibilitySummary },
    ) {
        if (hasLogoArt) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp, start = 16.dp, end = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SportsLogoBadge(url = homeLogo, label = homeShort, size = 36.dp)
                Text("VS", color = c.secondary, fontFamily = SportsType.Display, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                SportsLogoBadge(url = awayLogo, label = awayShort, size = 36.dp)
            }
        }
        EditorialHeroContent(
            liveLine = liveLine,
            live = live,
            homeName = homeShort,
            awayName = awayShort,
            score = scores?.let { "${it.first} : ${it.second}" },
            subtitle = subtitle,
            ctaLabel = ctaLabel,
            primaryColor = c.text,
            secondaryColor = c.secondary,
            dotColor = if (live) c.danger else c.accent,
            ctaBorder = c.accentLine,
            ctaInk = c.accent,
            fontScale = fontScale,
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp),
        )
    }
}

@Composable
private fun EditorialHeroContent(
    liveLine: String,
    live: Boolean,
    homeName: String,
    awayName: String,
    score: String?,
    subtitle: String,
    ctaLabel: String,
    primaryColor: Color,
    secondaryColor: Color,
    dotColor: Color,
    ctaBorder: Color,
    ctaInk: Color,
    fontScale: Float,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val stacked = maxWidth < 320.dp || fontScale >= 1.35f
        val nameSp = if (stacked) 22.sp else 30.sp
        val scoreSp = if (stacked) 24.sp else 32.sp
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (live) Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                Text(
                    text = liveLine,
                    color = if (live) dotColor else secondaryColor,
                    fontFamily = SportsType.Display,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                modifier = Modifier.padding(bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (stacked) {
                    Text(
                        text = homeName,
                        color = primaryColor,
                        fontFamily = SportsType.Display,
                        fontSize = nameSp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = score ?: "VS",
                        color = primaryColor,
                        fontFamily = SportsType.Display,
                        fontSize = scoreSp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                    Text(
                        text = awayName,
                        color = primaryColor,
                        fontFamily = SportsType.Display,
                        fontSize = nameSp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = homeName,
                            color = primaryColor,
                            fontFamily = SportsType.Display,
                            fontSize = nameSp,
                            lineHeight = 38.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = score ?: "VS",
                            color = primaryColor,
                            fontFamily = SportsType.Display,
                            fontSize = scoreSp,
                            lineHeight = 40.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                        Text(
                            text = awayName,
                            color = primaryColor,
                            fontFamily = SportsType.Display,
                            fontSize = nameSp,
                            lineHeight = 38.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            color = secondaryColor,
                            fontFamily = SportsType.Display,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .border(1.dp, ctaBorder, RoundedCornerShape(999.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "$ctaLabel ▶",
                            color = ctaInk,
                            fontFamily = SportsType.Display,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** Centered pagination dots overlaid inside the hero; manual paging stays on the HorizontalPager. */
@Composable
internal fun SportsHeroDots(
    pageCount: Int,
    currentPage: Int,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
) {
    val c = IdjThemeColors
    if (pageCount <= 1) return
    val safePage = currentPage.coerceIn(0, pageCount - 1)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(pageCount.coerceAtMost(10)) { index ->
            val active = index == safePage
            Box(
                Modifier
                    .width(if (active) 18.dp else 6.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(if (active) c.accent else inactiveColor),
            )
        }
    }
}
private fun sportsColumnAlign(align: String): TextAlign = when (align) {
    "start" -> TextAlign.Start
    "end" -> TextAlign.End
    else -> TextAlign.Center
}

private fun sportsColumnWidth(column: com.iduanju.jiebudiao.core.plugin.SportsColumn, scale: Float) =
    when (column.width) {
        "narrow" -> 50.dp * scale
        "wide" -> 92.dp * scale
        else -> 64.dp * scale
    }

/**
 * Aligned standings table: header and every row share proportional column widths so dense data fits
 * one page width; horizontal scroll is used only when real column count cannot fit legibly.
 */
@Composable
internal fun SportsStandingsTable(
    group: SportsStandingGroup,
    modifier: Modifier = Modifier,
    maxRows: Int = Int.MAX_VALUE,
    onOpenTeam: ((String) -> Unit)? = null,
    scrollHorizontally: Boolean = true,
) {
    val c = IdjThemeColors
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val rows = group.rows.take(maxRows.coerceAtLeast(0))
    Column(modifier = modifier.fillMaxWidth().sportsSurface(radius = 16.dp)) {
        group.name?.takeIf(String::isNotBlank)?.let { groupTitle ->
            Text(
                text = groupTitle,
                color = c.text,
                fontFamily = SportsType.Display,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val rankWidth = (maxWidth * 0.08f).coerceIn(30.dp * fontScale, 44.dp * fontScale)
            val teamWidth = (maxWidth * 0.34f).coerceIn(100.dp * fontScale, 170.dp * fontScale)
            val columnCount = group.columns.size
            val metricMin = 38.dp * fontScale
            val fits = columnCount == 0 || (maxWidth - rankWidth - teamWidth) / columnCount >= metricMin
            val metricWidths = if (columnCount == 0) emptyList() else if (fits) {
                List(columnCount) { (maxWidth - rankWidth - teamWidth) / columnCount }
            } else {
                group.columns.map { sportsColumnWidth(it, fontScale) }
            }
            val tableWidth = rankWidth + teamWidth + metricWidths.fold(0.dp) { acc, w -> acc + w }
            val needsScroll = scrollHorizontally && !fits
            if (needsScroll) {
                SportsMeta(
                    "横向滑动查看全部数据列",
                    color = c.tertiary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            Box(Modifier.fillMaxWidth().then(if (needsScroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier)) {
                Column(Modifier.width(tableWidth)) {
                    Row(Modifier.fillMaxWidth().background(c.elevated).heightIn(min = 36.dp)) {
                        StandingsCell("排名", rankWidth, TextAlign.Center, isHeader = true)
                        StandingsCell("球队", teamWidth, TextAlign.Start, isHeader = true)
                        group.columns.forEachIndexed { index, col ->
                            StandingsCell(col.label, metricWidths[index], sportsColumnAlign(col.align), isHeader = true, emphasis = col.emphasis)
                        }
                    }
                    rows.forEachIndexed { index, row ->
                        HorizontalDivider(color = c.hairline, modifier = Modifier.width(tableWidth))
                        val teamId = row.team.id?.takeIf(String::isNotBlank)
                        val rowClick = if (teamId != null && onOpenTeam != null) ({ onOpenTeam(teamId) }) else null
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .then(
                                    if (rowClick != null) {
                                        Modifier.clickable(role = Role.Button, onClick = rowClick)
                                    } else Modifier
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = row.rank?.toString() ?: "—",
                                color = row.rank?.let { c.rankColor(it) } ?: c.secondary,
                                fontFamily = SportsType.Display,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier.width(rankWidth).padding(horizontal = 3.dp, vertical = 6.dp),
                            )
                            Row(
                                modifier = Modifier.width(teamWidth).padding(horizontal = 6.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                SportsLogoBadge(url = row.team.logo, label = row.team.name, size = 20.dp)
                                Text(
                                    text = row.team.name,
                                    color = c.text,
                                    fontFamily = SportsType.Display,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            group.columns.forEachIndexed { index, col ->
                                val rawValue = row.values[col.key]?.takeIf(String::isNotBlank) ?: "—"
                                Text(
                                    text = rawValue,
                                    color = if (col.emphasis) c.text else c.secondary,
                                    fontFamily = SportsType.Display,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = if (col.emphasis) FontWeight.Bold else FontWeight.Normal,
                                    textAlign = sportsColumnAlign(col.align),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    modifier = Modifier.width(metricWidths[index]).padding(horizontal = 3.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        if (group.rows.size > rows.size) {
            SportsMeta(
                "仅显示前 ${rows.size} 名 · 共 ${group.rows.size} 支球队，进入联赛查看完整排名",
                color = c.tertiary,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

/** Only explicit conference labels qualify; never infer a team's conference from its identity. */
internal fun sportsNbaConferencePair(
    league: SportsLeague?,
    groups: List<SportsStandingGroup>,
): Pair<SportsStandingGroup, SportsStandingGroup>? {
    if (league == null || !Regex("(?i)(^|[^a-z])nba([^a-z]|$)").containsMatchIn("${league.id} ${league.name} ${league.shortName}")) return null
    fun conference(name: String?): String? {
        val label = name?.trim()?.lowercase()?.replace(Regex("[\\s_\\-·]+"), "") ?: return null
        return when {
            label.startsWith("东部") || label.startsWith("东区") -> "east"
            label.startsWith("西部") || label.startsWith("西区") -> "west"
            label.startsWith("eastern") || label.startsWith("east") -> "east"
            label.startsWith("western") || label.startsWith("west") -> "west"
            else -> null
        }
    }
    val east = groups.filter { conference(it.name) == "east" }.singleOrNull() ?: return null
    val west = groups.filter { conference(it.name) == "west" }.singleOrNull() ?: return null
    return east to west
}

/** East/West comparison scaled to one page; rows continue in the page's vertical scroll. */
@Composable
internal fun SportsConferenceComparison(
    east: SportsStandingGroup,
    west: SportsStandingGroup,
    maxRows: Int = 5,
    onOpenTeam: ((String) -> Unit)? = null,
) {
    val c = IdjThemeColors
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 8.dp
        val halfWidth = (maxWidth - gap) / 2
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.Top,
        ) {
            listOf(east, west).forEach { group ->
                Column(modifier = Modifier.width(halfWidth)) {
                    group.name?.takeIf(String::isNotBlank)?.let { name ->
                        Text(
                            text = name,
                            color = c.text,
                            fontFamily = SportsType.Display,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider(color = c.hairline)
                    SportsHomeStandingsGroupTable(group = group, maxRows = maxRows, onOpenTeam = { id -> onOpenTeam?.invoke(id) })
                }
            }
        }
    }
}

@Composable
private fun StandingsCell(
    text: String,
    width: androidx.compose.ui.unit.Dp,
    align: TextAlign,
    isHeader: Boolean,
    emphasis: Boolean = false,
) {
    val c = IdjThemeColors
    Text(
        text = text,
        color = if (isHeader) c.secondary else c.text,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = if (emphasis) FontWeight.Bold else FontWeight.Medium,
        textAlign = align,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.width(width).padding(horizontal = 3.dp, vertical = 7.dp),
    )
}
