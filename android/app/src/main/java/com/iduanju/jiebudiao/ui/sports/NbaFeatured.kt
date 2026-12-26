package com.iduanju.jiebudiao.ui.sports

import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsSide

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
    var homeColor by remember(match.homeSide?.logo) { mutableStateOf<Color?>(null) }
    var awayColor by remember(match.awaySide?.logo) { mutableStateOf<Color?>(null) }
    val gradient = Brush.horizontalGradient(listOf(lerp(Ink, homeColor ?: Gold, .23f), Ink, lerp(Ink, awayColor ?: Gold, .23f)))
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(16.dp))
        .background(gradient).clickable(onClickLabel = "比赛详情", onClick = open)) {
        match.bannerCandidate()?.let { cover ->
            var show by remember(cover) { mutableStateOf(false) }
            AsyncImage(cover, null, Modifier.matchParentSize().alpha(if (show) .25f else 0f), contentScale = ContentScale.Crop,
                onSuccess = { result ->
                    val image = result.result.drawable
                    show = landscapeBanner(image.intrinsicWidth, image.intrinsicHeight)
                })
        }
        val size = (maxWidth * .16f).coerceIn(40.dp, 74.dp)
        val available = maxWidth.value / LocalDensity.current.fontScale
        val scoreSize = if (available < 350) 20.sp else 24.sp
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val status = listOfNotNull(match.phase.label, match.period?.takeIf { match.isLive }, match.round).distinct()
            Text(status.joinToString(" · "), color = Gold, fontSize = 13.sp, textAlign = TextAlign.Center)
            if (match.home.isNotBlank() && match.away.isNotBlank()) {
                val center = if (match.phase == SportsPhase.UPCOMING) match.nbaTime else match.nbaScore
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FocusTeam(match.homeSide, match.home, size) { homeColor = it }
                    Text(center?.takeIf { available >= 270 } ?: "VS", color = Ivory, fontSize = scoreSize,
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    FocusTeam(match.awaySide, match.away, size) { awayColor = it }
                }
                if (available < 270 && match.nbaScore != null) Text(match.nbaScore.orEmpty(), color = Gold, fontSize = scoreSize, fontWeight = FontWeight.Bold)
            } else {
                Text(match.nbaTitle(true), fontWeight = FontWeight.Bold, fontSize = 19.sp, textAlign = TextAlign.Center)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val time = match.kickoffMs.takeIf { it > 0 }?.let(::sportsUpdateTime)
                Text(listOfNotNull(time, match.venue).joinToString(" · "), Modifier.weight(1f).padding(end = 6.dp), color = Sand, fontSize = 12.sp)
                val action = when {
                    !playable -> "比赛详情  ›"
                    match.isLive -> "▶  看直播"
                    else -> "▶  看回放"
                }
                Box(Modifier.clip(CircleShape).clickable(onClick = if (playable) play else open).heightIn(min = 48.dp),
                    contentAlignment = Alignment.Center) {
                    Text(action, Modifier.background(Gold, CircleShape).padding(horizontal = 14.dp, vertical = 7.dp),
                        fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink)
                }
            }
        }
    }
}

@Composable
private fun RowScope.FocusTeam(side: SportsSide?, name: String, size: Dp, onColor: (Color) -> Unit) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        side?.logo?.let { logo ->
            val context = LocalContext.current
            val request = remember(context, logo) { ImageRequest.Builder(context).data(logo).allowHardware(false).build() }
            var failed by remember(logo) { mutableStateOf(false) }
            if (!failed) AsyncImage(request, null, Modifier.size(size), onError = { failed = true }, onSuccess = { state ->
                val bitmap = (state.result.drawable as? BitmapDrawable)?.bitmap ?: return@AsyncImage
                val colors = (1..9).flatMap { column ->
                    (1..9).map { row -> Color(bitmap.getPixel(bitmap.width * column / 10, bitmap.height * row / 10)) }
                }
                colors.filter { it.alpha > .8f }.maxByOrNull {
                    maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue)
                }?.let(onColor)
            })
        }
        Text(side?.shortName ?: name, Modifier.padding(top = 4.dp), fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.Center)
    }
}
