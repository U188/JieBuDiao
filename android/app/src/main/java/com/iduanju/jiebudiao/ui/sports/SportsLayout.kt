package com.iduanju.jiebudiao.ui.sports

import com.iduanju.jiebudiao.ui.theme.homeBackground
import com.iduanju.jiebudiao.ui.theme.wallHeaderInk
import com.iduanju.jiebudiao.ui.theme.LocalHomeWallpaper
import com.iduanju.jiebudiao.ui.theme.wallGlass

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.ui.LocalBottomInset
import com.iduanju.jiebudiao.ui.components.EditorialSectionHeader
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.GlassPullToRefresh
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun sportsUpdateTime(time: Long): String = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))

internal val Gutter @Composable get() = HomeGutter
internal val Ink: Color @Composable get() = IdjThemeColors.bg
internal val Ivory: Color @Composable get() = IdjThemeColors.text
internal val Sand: Color @Composable get() = IdjThemeColors.secondary
internal val Muted: Color @Composable get() = IdjThemeColors.tertiary
internal val Gold: Color @Composable get() = IdjThemeColors.accent
internal val SportsIndicator: Color @Composable get() = IdjThemeColors.liveDot
internal val SportsShadow: Color @Composable get() = IdjThemeColors.heroShadow.copy(alpha = 1f)
internal val Rule: Color @Composable get() = IdjThemeColors.hairline
internal val TeamNameStyle = IdjType.body.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
internal val SpotlightStyle = IdjType.heroTitle.copy(fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold)
internal val ReadingStyle = IdjType.body.copy(lineHeight = 25.sp)
internal val SubtitleStyle = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 18.sp)
internal val DataStyle = IdjType.action.copy(fontFeatureSettings = "tnum")
internal val TimeStyle = IdjType.meta.copy(fontFeatureSettings = "tnum")

internal data class SportsSections(val league: String, val active: String, val options: Map<String, String>,
    val direction: Int, val select: (String) -> Unit)

@Composable
internal fun SportsPage(
    title: String, onBack: () -> Unit, refresh: (() -> Unit)? = null, refreshing: Boolean = false,
    sections: SportsSections? = null, actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    val switch = sections != null && sections.options.size > 1
    val reduce = LocalReduceMotion.current
    val entrance = remember(sections?.active) { Animatable(if (reduce || sections == null) 0f else sections.direction.toFloat()) }
    LaunchedEffect(entrance, reduce) {
        if (reduce) entrance.snapTo(0f) else if (entrance.value != 0f) entrance.animateTo(0f, tween(300))
    }
    CompositionLocalProvider(LocalContentColor provides Ivory) {
        Column(Modifier.fillMaxSize().homeBackground(Ink).graphicsLayer {
            translationX = 16.dp.toPx() * entrance.value
            alpha = 1f - kotlin.math.abs(entrance.value) * .32f
        }.windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets(bottom = LocalBottomInset.current)))
            .wrapContentWidth().widthIn(max = 620.dp).fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = Gutter - 12.dp, vertical = 6.dp).semantics {
                if (refresh != null) customActions = listOf(CustomAccessibilityAction("刷新") { refresh(); true })
            }, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "返回", tint = Ivory.wallHeaderInk()) }
                val link = if (switch) Modifier.clickable(role = Role.Button, onClickLabel = "切换栏目") { choosing = true } else Modifier
                Row(Modifier.weight(1f).then(link).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f, fill = false), color = Ivory.wallHeaderInk(), style = IdjType.navigationTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (switch) Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.padding(start = 4.dp).size(18.dp), tint = Sand)
                }
                actions()
            }
            if (refresh == null) content() else GlassPullToRefresh(refreshing, refresh, Modifier.weight(1f)) {
                Column(Modifier.fillMaxSize(), content = content)
            }
        }
    }
    if (choosing && sections != null) GlassBottomSheet({ choosing = false }, title = sections.league, doneText = "关闭", scroll = true) {
        sections.options.forEach { (key, label) ->
            val selected = sections.active == key
            HorizontalDivider(color = Rule, thickness = .5.dp)
            Row(Modifier.fillMaxWidth().selectable(selected, role = Role.Tab) {
                choosing = false
                if (!selected) sections.select(key)
            }.heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), color = if (selected) Gold else Ivory, style = TeamNameStyle)
                Icon(if (selected) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
                    Modifier.size(20.dp), tint = if (selected) Gold else Sand)
            }
        }
    }
}

@Composable
internal fun SportsTabs(
    options: Map<String, String>, active: String?, scroll: ScrollState = rememberScrollState(),
    inset: Dp = Gutter, select: (String) -> Unit,
) {
    if (options.size < 2) return
    val style = IdjType.action.copy(fontWeight = FontWeight.Bold)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth().background(Ink).padding(horizontal = inset)) {
        val slot = maxWidth / options.size
        Row(Modifier.horizontalScroll(scroll).selectableGroup()) {
            options.forEach { (key, label) ->
                val selected = active == key
                val textWidth = measurer.measure(label, style, softWrap = false).size.width
                val width = maxOf(48.dp, slot, with(LocalDensity.current) { textWidth.toDp() } + 10.dp)
                Box(Modifier.width(width).selectable(selected, role = Role.Tab) { if (!selected) select(key) }
                    .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                    Text(label, color = if (selected) Gold else Sand, style = if (selected) style else IdjType.action)
                    if (selected) {
                        val reduce = LocalReduceMotion.current
                        val mark = remember { Animatable(if (reduce) 1f else .4f) }
                        LaunchedEffect(reduce) { if (reduce) mark.snapTo(1f) else mark.animateTo(1f, tween(200)) }
                        Spacer(Modifier.align(Alignment.BottomCenter).size(24.dp, 3.dp).graphicsLayer {
                            scaleX = mark.value
                            alpha = mark.value
                        }.background(Gold, CircleShape))
                    }
                }
            }
        }
        HorizontalDivider(Modifier.align(Alignment.BottomCenter), color = Rule, thickness = .5.dp)
    }
}

@Composable
internal fun SportsPanes(tabs: List<String>, content: @Composable (String?, LazyListState, LazyListScope.() -> Unit) -> Unit) {
    var selected by rememberSaveable { mutableStateOf(tabs.firstOrNull().orEmpty()) }
    val active = selected.takeIf { it in tabs } ?: tabs.firstOrNull()
    val positions = rememberSaveableStateHolder()
    val tabScroll = rememberScrollState()
    var anchor by remember { mutableStateOf(0 to 0) }
    positions.SaveableStateProvider(active ?: "identity") {
        val list = rememberLazyListState(anchor.first, anchor.second)
        content(active, list) {
            if (tabs.size > 1) stickyHeader {
                SportsTabs(tabs.associateWith { it }, active, tabScroll) {
                    anchor = if (list.firstVisibleItemIndex == 0) 0 to list.firstVisibleItemScrollOffset else 1 to 0
                    selected = it
                }
            }
            if (tabs.size > 1) item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
internal fun SportsNotice(message: String, loading: Boolean = false, action: String = "重试", onAction: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(Gutter), horizontalAlignment = Alignment.CenterHorizontally) {
        if (loading) CircularProgressIndicator(Modifier.padding(bottom = 12.dp).size(22.dp), color = Gold, strokeWidth = 2.dp)
        Text(message, color = Sand, style = IdjType.body, textAlign = TextAlign.Center)
        if (!loading && onAction != null) SportsAction(action, onAction)
    }
}

@Composable
internal fun SportsAction(label: String, onClick: () -> Unit) {
    Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center) {
        Text(label, color = Gold, style = IdjType.action)
    }
}

@Composable
internal fun SectionTitle(label: String, action: String? = null, onClick: (() -> Unit)? = null) {
    EditorialSectionHeader(label, Modifier.padding(horizontal = Gutter), action = action.orEmpty(),
        largeTargets = true, onMore = onClick)
}

@Composable
internal fun MatchStatus(match: SportsMatch, extra: String? = null) {
    val label = when {
        !match.isLive -> match.phase.label
        match.hasLive -> "直播"
        else -> "进行中"
    }
    val period = if (match.isLive) match.period ?: match.phase.label.takeUnless { match.phase == SportsPhase.LIVE } else null
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (match.isLive) Spacer(Modifier.size(6.dp).background(SportsIndicator, CircleShape))
        Text(listOfNotNull(label, period, extra).distinct().joinToString(" · "),
            color = if (match.isLive) Gold else Sand, style = TimeStyle)
    }
}

@Composable
internal fun Modifier.sportsPanel(hero: Boolean = true, shape: RoundedCornerShape = RoundedCornerShape(if (hero) 22.dp else 17.dp)): Modifier {
    val shade = SportsShadow
    val layer = shadow(if (hero) 11.dp else 6.dp, shape, ambientColor = shade, spotColor = shade)
    return if (!hero && LocalHomeWallpaper.current != null) layer.wallGlass(shape) else layer.background(IdjThemeColors.card)
}

@Composable
internal fun Modifier.teamWash(home: String, away: String, ticket: Boolean = false): Modifier {
    val alpha = if (IdjThemeColors.dark) .24f else if (ticket) .13f else .17f
    return drawWithCache {
        val radius = size.width * .59f
        fun wash(name: String, position: Float) = Brush.radialGradient(
            listOf(teamTint(name).copy(alpha), Color.Transparent), Offset(position, size.height * .45f), radius)
        val left = wash(home, 0f)
        val right = wash(away, size.width)
        onDrawBehind { drawRect(left); drawRect(right) }
    }
}
