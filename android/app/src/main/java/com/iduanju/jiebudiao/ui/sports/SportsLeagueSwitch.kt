package com.iduanju.jiebudiao.ui.sports

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.R
import com.iduanju.jiebudiao.audiobook.discoveryEntrance
import com.iduanju.jiebudiao.ui.components.EditorialMasthead
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.components.StackedSourceSwitch
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

private data class LeagueBadge(val logo: String?, val ball: Int?)

@Composable
internal fun SportsMasthead(options: List<LeagueOption>, selected: LeagueOption?, sources: List<SportsHomeSource>,
    expanded: Boolean, onExpanded: (Boolean) -> Unit,
    onSelect: (LeagueOption) -> Unit) {
    val index = options.indexOf(selected)
    val knownSports = remember(options) { mutableStateMapOf<String, Int>() }
    val badges = options.map { option ->
        val logo = sources.firstNotNullOfOrNull { source ->
            source.leagues.data?.find { it.id == option.ids[source.pluginId] }?.icon
        }
        val sport = if (option != selected) null else sources.firstNotNullOfOrNull { source ->
            val league = option.ids[source.pluginId] ?: return@firstNotNullOfOrNull null
            source.matches.data?.firstOrNull { it.leagueId == league && it.sport != null }?.sport
        }
        val ball = when (sport?.lowercase()) {
            "basketball", "篮球" -> R.drawable.sports_basketball
            "football", "soccer", "足球" -> R.drawable.sports_football
            else -> knownSports[option.key]
        }
        if (ball != null && knownSports[option.key] != ball) SideEffect { knownSports[option.key] = ball }
        LeagueBadge(logo, ball)
    }
    fun choose(slot: Int) {
        onExpanded(false)
        if (slot != index) onSelect(options[slot])
    }
    val mast = Modifier.padding(horizontal = HomeGutter, vertical = if (LocalLayoutMetrics.current.heightDp <= 440) 4.dp else 10.dp)
    if (selected == null || index < 0) {
        EditorialMasthead("赛事", mast)
        return
    }
    EditorialMasthead("赛事", mast) {
        if (options.size == 1) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Badge(badges.single(), Modifier.size(26.dp))
                Text(selected.label, style = IdjType.category, color = Ivory, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            StackedSourceSwitch(selected.label, "切换联赛", index, options.size, ::choose, { onExpanded(true) },
                Modifier.semantics { stateDescription = if (expanded) "已展开" else "已收起" }, expanded) {
                Box(Modifier.size(39.dp, 30.dp), contentAlignment = Alignment.CenterStart) {
                    val front = badges[index]
                    val back = badges[(index + 1) % badges.size]
                    val alternate = if (front.ball == R.drawable.sports_football) R.drawable.sports_basketball else R.drawable.sports_football
                    Badge(back.copy(ball = back.ball ?: alternate), Modifier.size(24.dp).rotate(-12f))
                    val reduce = LocalReduceMotion.current
                    val motion = remember { Animatable(1f) }
                    LaunchedEffect(selected.key, reduce) {
                        if (!reduce) motion.snapTo(0f)
                        motion.animateTo(1f, tween(if (reduce) 0 else 220))
                    }
                    Badge(front, Modifier.offset(x = 12.dp).size(29.dp).graphicsLayer {
                        val remaining = 1f - motion.value
                        translationX = -13.dp.toPx() * remaining
                        rotationZ = 8f - 30f * remaining
                        alpha = 1f - .5f * remaining
                        scaleX = 1f - .1f * remaining
                        scaleY = scaleX
                    }.background(Ink, CircleShape).padding(1.5.dp))
                }
            }
        }
    }
    if (expanded) LeagueRack(options, badges, index, ::choose) { onExpanded(false) }
}

@Composable
private fun Badge(badge: LeagueBadge, modifier: Modifier) {
    var failed by remember(badge.logo) { mutableStateOf(false) }
    when {
        badge.logo != null && !failed -> AsyncImage(badge.logo, null, modifier, onError = { failed = true })
        badge.ball != null -> Image(painterResource(badge.ball), null, modifier)
        else -> Icon(Icons.Rounded.EmojiEvents, null, modifier.background(IdjThemeColors.selectionFill, CircleShape)
            .padding(4.dp), tint = Gold)
    }
}

@Composable
private fun LeagueRack(options: List<LeagueOption>, badges: List<LeagueBadge>, index: Int,
    choose: (Int) -> Unit, dismiss: () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        Popup(alignment = Alignment.TopCenter, onDismissRequest = dismiss, properties = PopupProperties(focusable = true)) {
            BoxWithConstraints(Modifier.fillMaxWidth().wrapContentHeight(), contentAlignment = Alignment.TopCenter) {
                val width = minOf(maxWidth, 620.dp)
                val size = (width * .18f).coerceIn(58.dp, 78.dp)
                val tile = maxOf(size + 28.dp, (width - 36.dp - 10.dp * (options.size - 1)) / options.size)
                LazyRow(Modifier.width(width).discoveryEntrance(page = false)
                    .shadow(16.dp, RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)).background(Ink)
                    .semantics { paneTitle = "切换联赛" }.selectableGroup(),
                    state = rememberLazyListState((index - 1).coerceAtLeast(0)),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 20.dp)) {
                    itemsIndexed(options, key = { _, option -> option.key }) { slot, option ->
                        val active = slot == index
                        Column(Modifier.width(tile).selectable(active, role = Role.RadioButton) { choose(slot) },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Box(Modifier.size(size)) {
                                Badge(badges[slot], Modifier.fillMaxSize().offset(y = if (active) (-5).dp else 0.dp)
                                    .scale(if (active) 1.06f else 1f).shadow(6.dp, CircleShape, clip = false))
                                if (active) Icon(Icons.Rounded.Check, null, Modifier.align(Alignment.TopEnd).offset(5.dp, (-6).dp)
                                    .size(23.dp).background(Ink, CircleShape).padding(2.dp).background(Gold, CircleShape).padding(3.dp),
                                    tint = IdjThemeColors.onAccent)
                            }
                            Text(option.label, style = IdjType.action, color = if (active) Gold else Sand,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
