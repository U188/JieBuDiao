package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsSide
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

internal fun SportsMatch.bannerCandidate(): String? = cover?.takeIf { image ->
    listOf(homeSide?.logo, awaySide?.logo).none { it?.substringBefore('?') == image.substringBefore('?') }
}

internal fun landscapeBanner(width: Int, height: Int) = height > 0 && width >= height * 1.45f

@Composable
internal fun FeaturedGames(games: List<SportsCluster>, focused: String?, onFocus: (String) -> Unit,
    open: (SportsCluster) -> Unit, play: (SportsCluster) -> Unit) {
    val keys = games.map { it.focusKey }
    key(keys) {
        val initial = keys.indexOf(focused).coerceAtLeast(0)
        val pager = rememberPagerState(initialPage = initial) { keys.size }
        LaunchedEffect(pager) {
            pager.scrollToPage(initial)
            snapshotFlow { pager.settledPage }.collect { onFocus(keys[it]) }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalPager(pager, key = { keys[it] }, verticalAlignment = Alignment.Top) { index ->
                val game = games[index]
                FeaturedCard(game, { open(game) }, { play(game) })
            }
            if (games.size > 1) Row(Modifier.padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                keys.indices.forEach { index ->
                    val active = pager.currentPage == index
                    Spacer(Modifier.size(if (active) 14.dp else 5.dp, 3.dp).background(if (active) Gold else Rule, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun FeaturedCard(game: SportsCluster, open: () -> Unit, play: () -> Unit) {
    val match = game.primary.match
    val playable = game.playableRows.isNotEmpty()
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = Gutter).padding(top = 16.dp)
        .background(IdjThemeColors.surface).clickable(onClickLabel = "比赛详情", onClick = open)) {
        match.bannerCandidate()?.let { cover ->
            var show by remember(cover) { mutableStateOf(false) }
            AsyncImage(cover, null, Modifier.matchParentSize().alpha(if (show) .06f else 0f), contentScale = ContentScale.Crop,
                onSuccess = { result ->
                    val image = result.result.drawable
                    show = landscapeBanner(image.intrinsicWidth, image.intrinsicHeight)
                })
        }
        val size = (maxWidth * .16f).coerceIn(40.dp, 74.dp)
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MatchStatus(match, match.round)
            if (match.home.isNotBlank() && match.away.isNotBlank()) {
                val center = if (match.phase == SportsPhase.UPCOMING) match.nbaTime else match.nbaScore
                Matchup(center, home = { FocusTeam(match.homeSide, match.home, size) },
                    away = { FocusTeam(match.awaySide, match.away, size) })
            } else {
                Text(match.title, color = Ivory, style = IdjType.navigationTitle, textAlign = TextAlign.Center)
                match.nbaScore?.let { Text(it, color = Ivory, style = IdjType.matchScore) }
            }
            HorizontalDivider(color = Rule, thickness = .5.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val time = match.kickoffMs.takeIf { it > 0 }?.let(::sportsUpdateTime)
                Text(listOfNotNull(time, match.venue).joinToString(" · "), Modifier.weight(1f).padding(end = 6.dp), color = Sand, style = TimeStyle)
                val action = when {
                    !playable -> "比赛详情  ›"
                    match.isLive -> "▶  看直播"
                    else -> "▶  看回放"
                }
                Box(Modifier.clip(CircleShape).clickable(onClick = if (playable) play else open).heightIn(min = 48.dp),
                    contentAlignment = Alignment.Center) {
                    Text(action, Modifier.background(Gold, CircleShape).padding(horizontal = 14.dp, vertical = 7.dp),
                        style = IdjType.action, color = IdjThemeColors.onAccent)
                }
            }
        }
    }
}

@Composable
private fun RowScope.FocusTeam(side: SportsSide?, name: String, size: Dp) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        side?.logo?.let { logo ->
            var failed by remember(logo) { mutableStateOf(false) }
            if (!failed) AsyncImage(logo, null, Modifier.size(size), onError = { failed = true })
        }
        Text(side?.shortName ?: name, Modifier.padding(top = 4.dp), color = Ivory, style = TeamNameStyle, textAlign = TextAlign.Center)
    }
}
