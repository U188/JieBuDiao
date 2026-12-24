package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.IconButton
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
            fontSize = 16.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            maxLines = 1,
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.widthIn(min = 48.dp),
        )
    } else {
        Text(
            text = model.statusText,
            color = if (model.isLive) c.danger else c.secondary,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.widthIn(min = 48.dp),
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
                .padding(vertical = if (twoLine) 8.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = model.timeText,
                color = if (model.isLive) c.danger else c.text,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.width(sportsHomeMatchTimeColumnWidthDp(fontScale).dp),
            )
            if (twoLine) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = model.matchupText,
                        color = c.text,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (model.leagueTag != null) {
                        Text(
                            text = model.leagueTag,
                            color = c.tertiary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Text(
                    text = model.matchupText,
                    color = c.text,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (model.leagueTag != null) {
                    Text(
                        text = model.leagueTag,
                        color = c.tertiary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.widthIn(max = 76.dp),
                    )
                }
            }
            SportsHomeMatchTrailing(model)
        }
    }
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
    val maxCount = if (availableWidthDp < 300f || fontScale >= 1.3f) 2 else 3
    val visible = candidates.take(maxCount)
    val scale = fontScale.coerceIn(1f, 1.4f)
    val gapDp = 6f
    val rankWidthDp = 28f * scale
    val teamMinWidthDp = 96f * scale.coerceAtMost(1.2f)
    val metricWidthDp = if (visible.isEmpty()) {
        0f
    } else {
        val leftover = (availableWidthDp - rankWidthDp - teamMinWidthDp - (visible.size + 1) * gapDp) / visible.size
        leftover.coerceIn(48f, 56f)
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
                    modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(layout.gapDp.dp),
                ) {
                    Text(
                        text = "排名",
                        color = c.secondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        textAlign = TextAlign.Start,
                        maxLines = 1,
                        modifier = Modifier.width(layout.rankWidthDp.dp),
                    )
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Spacer(modifier = Modifier.size(24.dp))
                        Text(
                            text = "球队",
                            color = c.secondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            textAlign = TextAlign.Start,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    layout.columns.forEach { column ->
                        Text(
                            text = column.label.ifBlank { column.key },
                            color = if (column.emphasis) c.text else c.secondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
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
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(layout.gapDp.dp),
                    ) {
                        Text(
                            text = row.rank?.toString() ?: "—",
                            color = c.secondary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Start,
                            maxLines = 1,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier.width(layout.rankWidthDp.dp),
                        )
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SportsLogoBadge(url = row.team.logo, label = row.team.name, size = 24.dp)
                            Text(
                                text = row.team.name,
                                color = c.text,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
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
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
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

internal data class SportsHeroCenter(
    val primary: String,
    val secondary: String,
    val isScore: Boolean,
)

/**
 * Honest center block for a today-hero slide: real scores when provided; otherwise real kickoff time or
 * status/period text. Never invents 0:0 or treats a missing-score CBA game as a fake scoreboard.
 */
internal fun sportsHeroCenter(match: SportsMatch): SportsHeroCenter {
    val scores = sportsScorePair(match)
    val period = match.period?.takeIf(String::isNotBlank)?.replace('\n', ' ')?.trim()?.takeIf(String::isNotEmpty)
    val kickoff = sportsKickoffTime(match.kickoffMs)
    val status = match.status.trim().lowercase(Locale.ROOT)
    return when {
        scores != null -> SportsHeroCenter(
            "${scores.first}:${scores.second}",
            period?.takeIf { it.length <= 12 } ?: sportsStatusLabel(match.status),
            isScore = true,
        )
        isSportsLive(match) -> {
            if (period != null && period.length <= 12) SportsHeroCenter(period, "直播中", isScore = false)
            else SportsHeroCenter("直播中", period ?: "进行中", isScore = false)
        }
        status == "scheduled" && kickoff != null -> SportsHeroCenter(kickoff, "今日开赛", isScore = false)
        status == "finished" -> SportsHeroCenter("已完场", kickoff ?: period?.takeIf { it.length <= 12 }.orEmpty(), isScore = false)
        else -> SportsHeroCenter(sportsStatusLabel(match.status), period?.takeIf { it.length <= 16 } ?: kickoff.orEmpty(), isScore = false)
    }
}

/**
 * One page of the current league's today-schedule image carousel.
 * Priority: real cover photo (with scrim overlay) -> real team-badge composition -> compact theme-color panel.
 * Image load errors fall back cleanly to badge/panel tiers instead of leaving an empty black frame.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SportsTodayHeroCard(
    match: SportsMatch,
    pageIndex: Int,
    pageCount: Int,
    onOpenMatch: () -> Unit,
    modifier: Modifier = Modifier,
    league: SportsLeague? = null,
) {
    val c = IdjThemeColors
    val fontScale = LocalDensity.current.fontScale
    val interaction = remember { MutableInteractionSource() }
    val cardShape = RoundedCornerShape(16.dp)
    val coverUrl = match.cover?.trim()?.takeIf(String::isNotEmpty)
    var coverFailed by remember(coverUrl) { mutableStateOf(false) }
    val hasCover = coverUrl != null && !coverFailed
    val homeLogo = match.homeSide?.logo?.takeIf(String::isNotBlank)
    val awayLogo = match.awaySide?.logo?.takeIf(String::isNotBlank)
    val hasLogoArt = homeLogo != null || awayLogo != null

    val scores = sportsScorePair(match)
    val kickoffTime = sportsKickoffTime(match.kickoffMs)
    val center = sportsHeroCenter(match)
    val live = isSportsLive(match)
    val homeShort = sportsSideShortTitle(match.homeSide, match.home)
    val awayShort = sportsSideShortTitle(match.awaySide, match.away)
    val leagueLabel = league?.shortName?.takeIf(String::isNotBlank)
        ?: league?.name?.takeIf(String::isNotBlank)
        ?: match.leagueName?.takeIf(String::isNotBlank)
    val roundLabel = match.round?.takeIf(String::isNotBlank)
    val venueLabel = match.venue?.takeIf(String::isNotBlank)
    val periodText = match.period?.takeIf(String::isNotBlank)?.replace('\n', ' ')?.trim()?.takeIf(String::isNotEmpty)

    val accessibilitySummary = buildString {
        append("今日赛程第 ").append(pageIndex + 1).append(" 场，共 ").append(pageCount).append(" 场：")
        append(sportsSideTitle(match.homeSide, match.home)).append(" 对阵 ").append(sportsSideTitle(match.awaySide, match.away))
        if (scores != null) append("，比分 ").append(scores.first).append(" 比 ").append(scores.second)
        append("，").append(sportsStatusLabel(match.status))
        if (kickoffTime != null) append("，时间 ").append(kickoffTime)
        append("，点击查看比赛详情")
    }

    if (hasCover && coverUrl != null) {
        val stacked = fontScale >= 1.4f
        Box(
            modifier = modifier
                .fillMaxWidth()
                .then(if (fontScale < 1.35f) Modifier.aspectRatio(16f / 9f) else Modifier.heightIn(min = 200.dp))
                .clip(cardShape)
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
                        0f to Color.Black.copy(0.34f),
                        0.38f to Color.Black.copy(0.10f),
                        0.68f to Color.Black.copy(0.44f),
                        1f to Color.Black.copy(0.86f),
                    ),
                ),
            )
            if (stacked) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(0.22f)))
            }

            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.Black.copy(0.52f))
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (live) Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFFFF4D4F)))
                        Text(
                            text = when {
                                live && periodText != null && periodText.length <= 8 -> "直播中 · $periodText"
                                live -> "直播中"
                                match.status == "scheduled" && kickoffTime != null -> "今日 $kickoffTime"
                                else -> sportsStatusLabel(match.status)
                            },
                            color = Color.White,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    val topMeta = listOfNotNull(leagueLabel, roundLabel).joinToString(" · ")
                    if (topMeta.isNotEmpty()) {
                        Text(
                            text = topMeta,
                            color = Color.White.copy(0.9f),
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.End,
                            modifier = Modifier.widthIn(max = 168.dp),
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (stacked) {
                        CoverHeroTeamLine(match.homeSide, match.home, scores?.first, match.homeSide?.winner == true)
                        CoverHeroTeamLine(match.awaySide, match.away, scores?.second, match.awaySide?.winner == true)
                    } else {
                        HeroMatchupRow(
                            homeName = homeShort,
                            awayName = awayShort,
                            center = center,
                            primaryColor = Color.White,
                            secondaryColor = Color.White.copy(0.85f),
                        )
                    }
                    val bottomMeta = listOfNotNull(
                        if (scores == null && periodText != null) periodText else null,
                        venueLabel,
                    ).joinToString(" · ")
                    if (bottomMeta.isNotEmpty() && fontScale < 1.6f) {
                        Text(
                            text = bottomMeta,
                            color = Color.White.copy(0.8f),
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        return
    }

    if (hasLogoArt) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 180.dp)
                .clip(cardShape)
                .background(c.surface)
                .background(Brush.linearGradient(listOf(c.accentSoft, c.surface, c.surface)))
                .border(1.dp, c.cardBorder, cardShape)
                .sportsPressFeedback(interaction, onOpenMatch)
                .semantics(mergeDescendants = true) { contentDescription = accessibilitySummary }
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            val stacked = maxWidth < 310.dp || fontScale >= 1.45f
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SportsStatusBadge(match)
                    Spacer(Modifier.weight(1f))
                    val topMeta = listOfNotNull(leagueLabel, roundLabel).joinToString(" · ")
                    if (topMeta.isNotEmpty()) SportsMeta(topMeta, maxLines = 1)
                }
                if (stacked) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        MatchCardTeamLine(match.homeSide, match.home, scores?.first, match.homeSide?.winner == true)
                        MatchCardTeamLine(match.awaySide, match.away, scores?.second, match.awaySide?.winner == true)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        HeroLogoTeamColumn(match.homeSide, match.home, Modifier.weight(1f), fontScale)
                        HeroCenterContent(center, c.text, c.secondary)
                        HeroLogoTeamColumn(match.awaySide, match.away, Modifier.weight(1f), fontScale)
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    sportsKickoffFull(match.kickoffMs)?.let { SportsMeta(it, color = c.text) }
                    if (!venueLabel.isNullOrBlank()) SportsMeta(venueLabel)
                    sportsCleanNote(match.note)?.let { SportsMeta(it) }
                }
            }
        }
        return
    }

    // No cover and no badges: compact theme-color match panel, never a tall empty photo frame.
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(c.surface)
            .background(Brush.linearGradient(listOf(c.accentSoft, c.surface, c.surface)))
            .border(1.dp, c.accentLine.copy(alpha = 0.45f), cardShape)
            .sportsPressFeedback(interaction, onOpenMatch)
            .semantics(mergeDescendants = true) { contentDescription = accessibilitySummary }
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        val stacked = maxWidth < 300.dp || fontScale >= 1.45f
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SportsStatusBadge(match)
                Spacer(Modifier.weight(1f))
                val topMeta = listOfNotNull(leagueLabel, roundLabel).joinToString(" · ")
                if (topMeta.isNotEmpty()) SportsMeta(topMeta, maxLines = 1)
            }
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PlainHeroTeamLine(homeShort, scores?.first, c.text, match.homeSide?.winner == true)
                    PlainHeroTeamLine(awayShort, scores?.second, c.text, match.awaySide?.winner == true)
                }
            } else {
                HeroMatchupRow(
                    homeName = homeShort,
                    awayName = awayShort,
                    center = center,
                    primaryColor = c.text,
                    secondaryColor = if (live) c.danger else c.secondary,
                )
            }
            val meta = listOfNotNull(
                sportsKickoffFull(match.kickoffMs),
                periodText?.takeIf { it != center.primary && it != center.secondary },
                venueLabel,
            ).joinToString(" · ")
            if (meta.isNotEmpty()) SportsMeta(meta, color = c.secondary, maxLines = 2)
        }
    }
}

@Composable
private fun HeroCenterContent(
    center: SportsHeroCenter,
    primaryColor: Color,
    secondaryColor: Color,
) {
    val primarySp = when {
        center.isScore -> 26.sp
        center.primary.length <= 6 -> 21.sp
        else -> 16.sp
    }
    Column(
        modifier = Modifier.widthIn(min = 74.dp).padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = center.primary,
            color = primaryColor,
            fontSize = primarySp,
            lineHeight = (primarySp.value + 8f).sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        if (center.secondary.isNotEmpty()) {
            Text(
                text = center.secondary,
                color = secondaryColor,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HeroMatchupRow(
    homeName: String,
    awayName: String,
    center: SportsHeroCenter,
    primaryColor: Color,
    secondaryColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = homeName,
            color = primaryColor,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        HeroCenterContent(center, primaryColor, secondaryColor)
        Text(
            text = awayName,
            color = primaryColor,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Start,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun HeroLogoTeamColumn(
    side: SportsSide?,
    fallback: String,
    modifier: Modifier = Modifier,
    fontScale: Float = 1f,
) {
    val c = IdjThemeColors
    val name = sportsSideTitle(side, fallback)
    val short = sportsSideShortTitle(side, fallback)
    val logoSize = if (fontScale >= 1.3f) 50.dp else 60.dp
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        SportsLogoBadge(url = side?.logo, label = name, size = logoSize)
        Text(
            text = short,
            color = c.text,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CoverHeroTeamLine(
    side: SportsSide?,
    fallbackName: String,
    score: String?,
    isWinnerHighlight: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 30.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SportsLogoBadge(url = side?.logo, label = sportsSideTitle(side, fallbackName), size = 26.dp)
        Text(
            text = sportsSideShortTitle(side, fallbackName),
            color = Color.White,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            fontWeight = if (isWinnerHighlight) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (score != null) {
            Text(
                text = score,
                color = Color.White,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

@Composable
private fun PlainHeroTeamLine(
    name: String,
    score: String?,
    textColor: Color,
    isWinnerHighlight: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 30.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = name,
            color = textColor,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = if (isWinnerHighlight) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (score != null) {
            Text(
                text = score,
                color = textColor,
                fontSize = 22.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.End,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }
}

@Composable
internal fun SportsPagerControls(
    pageCount: Int,
    currentPage: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = IdjThemeColors
    if (pageCount <= 1) return
    val safePage = currentPage.coerceIn(0, pageCount - 1)
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(pageCount.coerceAtMost(10)) { index ->
                val active = index == safePage
                Box(
                    modifier = Modifier
                        .width(if (active) 18.dp else 6.dp)
                        .heightIn(min = 6.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(if (active) c.accent else c.cardBorder),
                )
            }
            Spacer(Modifier.width(4.dp))
            SportsMeta("${safePage + 1} / $pageCount", color = c.secondary)
        }
        IconButton(
            onClick = onPrevious,
            modifier = Modifier.size(48.dp).semantics { contentDescription = "上一场今日比赛" },
        ) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = null, tint = c.text)
        }
        IconButton(
            onClick = onNext,
            modifier = Modifier.size(48.dp).semantics { contentDescription = "下一场今日比赛" },
        ) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = c.text)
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
 * Aligned standings table: header and every row share identical Dp column widths inside one
 * horizontally scrollable fixed-width Column, so wrapped team names never shift numeric cells.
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
    val rankWidth = 46.dp * fontScale
    val teamWidth = 142.dp * fontScale
    val tableWidth = group.columns.fold(rankWidth + teamWidth) { acc, col -> acc + sportsColumnWidth(col, fontScale) }
    val rows = group.rows.take(maxRows.coerceAtLeast(0))

    Column(
        modifier = modifier.fillMaxWidth().sportsSurface(radius = 16.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        group.name?.takeIf(String::isNotBlank)?.let { groupTitle ->
            Text(
                text = groupTitle,
                color = c.text,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
        SportsMeta(
            "横向滑动查看全部数据列",
            color = c.tertiary,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = if (group.name.isNullOrBlank()) 10.dp else 0.dp).padding(bottom = 8.dp),
        )
        Box(Modifier.fillMaxWidth().then(if (scrollHorizontally) Modifier.horizontalScroll(rememberScrollState()) else Modifier)) {
            Column(Modifier.width(tableWidth)) {
                Row(Modifier.fillMaxWidth().background(c.elevated).heightIn(min = 44.dp)) {
                    StandingsCell("排名", rankWidth, TextAlign.Center, isHeader = true)
                    StandingsCell("球队", teamWidth, TextAlign.Start, isHeader = true)
                    group.columns.forEach { col ->
                        StandingsCell(col.label, sportsColumnWidth(col, fontScale), sportsColumnAlign(col.align), isHeader = true, emphasis = col.emphasis)
                    }
                }
                rows.forEachIndexed { index, row ->
                    HorizontalDivider(color = c.hairline, modifier = Modifier.width(tableWidth))
                    val teamId = row.team.id?.takeIf(String::isNotBlank)
                    val rowClick = if (teamId != null && onOpenTeam != null) ({ onOpenTeam(teamId) }) else null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .then(
                                if (rowClick != null) {
                                    Modifier.clickable(role = Role.Button, onClick = rowClick)
                                } else Modifier
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = row.rank?.toString() ?: "—",
                            color = c.secondary,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier.width(rankWidth).padding(horizontal = 4.dp, vertical = 10.dp),
                        )
                        Row(
                            modifier = Modifier.width(teamWidth).padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SportsLogoBadge(url = row.team.logo, label = row.team.name, size = 26.dp)
                            Text(
                                text = row.team.name,
                                color = c.text,
                                fontSize = 14.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        group.columns.forEach { col ->
                            val rawValue = row.values[col.key]?.takeIf(String::isNotBlank) ?: "—"
                            Text(
                                text = rawValue,
                                color = if (col.emphasis) c.text else c.secondary,
                                fontSize = if (col.emphasis) 15.sp else 14.sp,
                                lineHeight = 20.sp,
                                fontWeight = if (col.emphasis) FontWeight.Bold else FontWeight.Normal,
                                textAlign = sportsColumnAlign(col.align),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier.width(sportsColumnWidth(col, fontScale)).padding(horizontal = 6.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }
        if (group.rows.size > rows.size) {
            SportsMeta(
                "仅显示前 ${rows.size} 名 · 共 ${group.rows.size} 支球队，进入联赛查看完整排名",
                color = c.tertiary,
                modifier = Modifier.padding(14.dp),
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

@Composable
internal fun SportsConferenceComparison(
    east: SportsStandingGroup,
    west: SportsStandingGroup,
    onOpenTeam: ((String) -> Unit)? = null,
) {
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    fun tableWidth(group: SportsStandingGroup) = group.columns.fold(188.dp * fontScale) { width, column ->
        width + sportsColumnWidth(column, fontScale)
    }.coerceAtLeast(300.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SportsMeta("东西部并排对比 · 横向滑动查看全部数据")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            SportsStandingsTable(east, Modifier.width(tableWidth(east)), onOpenTeam = onOpenTeam, scrollHorizontally = false)
            SportsStandingsTable(west, Modifier.width(tableWidth(west)), onOpenTeam = onOpenTeam, scrollHorizontally = false)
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
        fontSize = 12.sp,
        lineHeight = 18.sp,
        fontWeight = if (emphasis) FontWeight.Bold else FontWeight.Medium,
        textAlign = align,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.width(width).padding(horizontal = 5.dp, vertical = 11.dp),
    )
}
