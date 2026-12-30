package com.iduanju.jiebudiao.ui.sports

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.R
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.core.plugin.SportsSide
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.launch

internal fun SportsMatch.bannerCandidate(): String? = cover?.takeIf { image ->
    listOf(homeSide?.logo, awaySide?.logo).none { it?.substringBefore('?') == image.substringBefore('?') }
}

internal fun landscapeBanner(width: Int, height: Int) = height > 0 && width >= height * 1.45f

internal val scoreFace = FontFamily(Font(R.font.sports_score, FontWeight.Bold))

internal fun teamTint(name: String) = Color.hsv((name.hashCode() and Int.MAX_VALUE) % 360f, .68f, .88f)

internal val SportsMatch.phaseText get() = period?.takeIf { isLive && it.isNotBlank() } ?: phase.label

@Composable
internal fun SportsCrest(side: SportsSide?, name: String, size: Dp, hero: Boolean = false) {
    val logo = side?.logo?.takeIf(String::isNotBlank)
    var failed by remember(logo) { mutableStateOf(false) }
    if (logo != null && !failed) {
        AsyncImage(logo, null, Modifier.size(size).scale(if (hero) 1.1f else 1f),
            contentScale = ContentScale.Fit, onError = { failed = true })
    } else {
        val tint = teamTint(name)
        Box(Modifier.size(size).background(lerp(IdjThemeColors.surface, tint, .28f), CircleShape),
            contentAlignment = Alignment.Center) {
            Text(name.take(1), color = Ivory, style = if (hero) IdjType.heroTitle else IdjType.meta,
                fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
internal fun FeaturedGames(games: List<SportsCluster>, index: Int, onFocus: (Int) -> Unit,
    open: () -> Unit, action: HomeGameAction?) {
    val game = games[index]
    val match = game.primary.match
    val multiple = games.size > 1
    val shape = RoundedCornerShape(24.dp)
    val reduce = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val flash = remember(game.focusKey) { Animatable(0f) }
    var light by remember { mutableStateOf(Color.Transparent) }
    fun illuminate(color: Color) {
        light = color
        scope.launch {
            flash.animateTo(1f, tween(320))
            flash.animateTo(0f, tween(480))
        }
    }
    BoxWithConstraints(Modifier.padding(horizontal = HomeGutter).fillMaxWidth().shadow(12.dp, shape,
        ambientColor = Color(0xFF1B3C60), spotColor = Color(0xFF1B3C60)).cycleOnSwipe(index, games.size, 40.dp, onFocus)) {
        val width = maxWidth
        val pane = width + HomeGutter * 2
        val short = LocalLayoutMetrics.current.heightDp <= 440
        val size = if (short) 54.dp else (pane * .205f).coerceIn(59.dp, 106.dp)
        val gap = if (short) 10.dp else (pane * .057f).coerceIn(17.dp, 26.dp)
        val home = teamTint(match.home)
        val away = teamTint(match.away)
        Image(painterResource(R.drawable.sports_arena), null, contentScale = ContentScale.FillBounds,
            modifier = Modifier.matchParentSize().drawWithCache {
                val base = Brush.verticalGradient(0f to Color(0xFF102439), .29f to Color(0xFF172E47),
                    .76f to Color(0xFF0A182D), 1f to Color(0xFF152A42))
                fun glow(color: Color, position: Float) = Brush.radialGradient(listOf(color, Color.Transparent),
                    Offset(this.size.width * position, this.size.height * .37f), this.size.width * .69f)
                val left = glow(home.copy(.86f), -.09f)
                val right = glow(away.copy(.83f), 1.09f)
                val shade = Brush.horizontalGradient(listOf(Color.Transparent, Color(0x50112139), Color.Transparent))
                val lamp = Brush.radialGradient(listOf(Color.Transparent, light), radius = this.size.width * .56f)
                onDrawWithContent {
                    drawRect(base)
                    drawRect(left)
                    drawRect(right)
                    drawContent()
                    drawRect(shade)
                    if (flash.value > 0f) drawRect(lamp, alpha = flash.value * .84f)
                }
            })
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.fillMaxWidth().clickable(onClickLabel = "比赛详情", onClick = open)
                .padding(horizontal = 8.dp).padding(top = if (short) 12.dp else (pane * .056f).coerceIn(20.dp, 28.dp), bottom = if (short) 3.dp else 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (match.isLive) Spacer(Modifier.size(7.dp).background(Color(0xFFFF675E), CircleShape))
                    Text(match.phaseText, style = IdjType.action, fontSize = 13.sp, lineHeight = 18.sp,
                        color = Color.White, textAlign = TextAlign.Center)
                }
                if (match.home.isNotBlank() && match.away.isNotBlank()) {
                    val rise = remember(game.focusKey) { Animatable(if (reduce) 1f else 0f) }
                    LaunchedEffect(rise, reduce) { if (reduce) rise.snapTo(1f) else rise.animateTo(1f, tween(320)) }
                    Row(Modifier.fillMaxWidth()) {
                        @Composable
                        fun RowScope.Team(side: SportsSide?, name: String, tint: Color) {
                            val label = side?.shortName?.takeIf(String::isNotBlank) ?: name
                            val hold = if (reduce) Modifier else Modifier.pressLongClick(onLongClick = { illuminate(tint) }, onClick = open)
                            Column(Modifier.weight(1f).graphicsLayer {
                                alpha = .48f + .52f * rise.value
                                translationY = 5.dp.toPx() * (1f - rise.value)
                            }.then(hold), horizontalAlignment = Alignment.CenterHorizontally) {
                                SportsCrest(side, label, size, hero = true)
                                Text(label, Modifier.padding(top = if (short) 7.dp else 10.dp), color = Color.White, style = TeamNameStyle,
                                    textAlign = TextAlign.Center, maxLines = if (short) 1 else 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Team(match.homeSide, match.home, home)
                        Score(match, width, size)
                        Team(match.awaySide, match.away, away)
                    }
                } else {
                    Text(match.title, style = IdjType.heroTitle, color = Color.White, textAlign = TextAlign.Center)
                    Score(match, width, size)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = if (pane <= 380.dp) 4.dp else 12.dp)
                .padding(top = 2.dp, bottom = if (short) 6.dp else (pane * .04f).coerceIn(12.dp, 25.dp)), verticalAlignment = Alignment.CenterVertically) {
                if (multiple) IconButton(onClick = { onFocus((index + games.size - 1) % games.size) }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "上一场", tint = Color(0xCCECF4FF))
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    if (action != null) PillButton(action.label, icon = action.icon, tone = PillTone.White,
                        small = pane < 360.dp || LocalDensity.current.fontScale > 1.2f, height = 39.dp, onClick = action.run)
                    else Row(Modifier.heightIn(min = 48.dp).pressClick(onClick = open), verticalAlignment = Alignment.CenterVertically) {
                        Text("比赛详情", style = IdjType.action, color = Color.White)
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(16.dp), tint = Color.White)
                    }
                }
                if (multiple) IconButton(onClick = { onFocus((index + 1) % games.size) }) {
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "下一场", tint = Color(0xCCECF4FF))
                }
            }
        }
    }
}

@Composable
internal fun FocusMarks(count: Int, index: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
        repeat(count) { slot ->
            val active = slot == index
            Spacer(Modifier.size(if (active) 18.dp else 5.dp, 4.dp)
                .background(if (active) Gold else IdjThemeColors.tertiary.copy(.26f), CircleShape))
        }
    }
}

@Composable
private fun Score(match: SportsMatch, width: Dp, crest: Dp) {
    val size = if (crest == 54.dp) 40.dp else (width * if (match.nbaScore == null) .13f else .15f).coerceIn(33.dp, 76.dp)
    Box(Modifier.height(crest), contentAlignment = Alignment.Center) {
        SportsScore(match, width - crest * 2 - 24.dp, size, Color.White)
    }
}

@Composable
internal fun SportsScore(match: SportsMatch, width: Dp, size: Dp, color: Color) {
    val value = match.nbaScore ?: match.nbaTime?.takeIf { match.phase == SportsPhase.UPCOMING } ?: "VS"
    val density = LocalDensity.current
    val style = IdjType.matchScore.copy(fontFamily = scoreFace, fontSize = with(density) { size.toSp() },
        lineHeight = with(density) { (size * 1.15f).toSp() }, fontWeight = FontWeight.Bold)
    val measure = rememberTextMeasurer().measure(value, style, softWrap = false)
    val scale = with(density) { (width.toPx() / measure.size.width).coerceIn(.1f, 1f) }
    Text(value, style = style, fontSize = style.fontSize * scale, lineHeight = style.lineHeight * scale,
        color = color, maxLines = 1, softWrap = false)
}
