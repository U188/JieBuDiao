package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.ui.components.EditorialSectionHeader
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun sportsUpdateTime(time: Long): String = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))

internal val Gutter @Composable get() = LocalLayoutMetrics.current.editorialPadding
internal val Ink: Color @Composable get() = IdjThemeColors.bg
internal val Ivory: Color @Composable get() = IdjThemeColors.text
internal val Sand: Color @Composable get() = IdjThemeColors.secondary
internal val Gold: Color @Composable get() = IdjThemeColors.accent
internal val Rule: Color @Composable get() = IdjThemeColors.hairline
internal val TeamNameStyle = IdjType.body.copy(lineHeight = 1.4.em, fontWeight = IdjType.action.fontWeight)
internal val DataStyle = IdjType.action.copy(fontFeatureSettings = "tnum")
internal val TimeStyle = IdjType.meta.copy(fontFeatureSettings = "tnum")

@Composable
internal fun SportsPage(
    title: String, onBack: () -> Unit, refresh: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides Ivory) {
        Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                Text(title, Modifier.weight(1f), style = IdjType.navigationTitle, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                actions()
                if (refresh != null) IconButton(onClick = refresh) { Icon(Icons.Default.Refresh, "刷新", tint = Gold) }
            }
            HorizontalDivider(color = Rule, thickness = .5.dp)
            content()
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
    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center) {
        Text(label, color = Gold, style = IdjType.action)
    }
}

@Composable
internal fun SectionTitle(label: String, action: String? = null, onClick: () -> Unit = {}) {
    EditorialSectionHeader(label, Modifier.padding(horizontal = Gutter), action = action.orEmpty(),
        onMore = if (action == null) null else onClick)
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
        if (match.isLive) Spacer(Modifier.size(6.dp).background(IdjThemeColors.liveDot, CircleShape))
        Text(listOfNotNull(label, period, extra).distinct().joinToString(" · "),
            color = if (match.isLive) IdjThemeColors.danger else Sand, style = TimeStyle)
    }
}

@Composable
internal fun Matchup(center: String?, home: @Composable RowScope.() -> Unit, away: @Composable RowScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val width = rememberTextMeasurer().measure(center ?: "VS", IdjType.matchScore, softWrap = false).size.width
        val stacked = with(density) { width.toDp() } + 152.dp * density.fontScale > maxWidth
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                home()
                if (!stacked) Text(center ?: "VS", color = Ivory, style = IdjType.matchScore)
                away()
            }
            if (stacked) Text(center ?: "VS", color = Ivory, style = IdjType.matchScore, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun SportsFixtureRow(match: SportsMatch, open: () -> Unit, leading: @Composable RowScope.() -> Unit,
    subtitle: String? = null, trailing: @Composable RowScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "查看详情", onClick = open).padding(horizontal = Gutter)) {
        Row(Modifier.heightIn(min = 72.dp), verticalAlignment = Alignment.CenterVertically) {
            leading()
            Column(Modifier.weight(1f).padding(end = 8.dp, top = 8.dp, bottom = 8.dp)) {
                Text(match.nbaTitle(withScore = false), color = Ivory, style = TeamNameStyle)
                if (!subtitle.isNullOrBlank()) Text(subtitle, color = Sand, style = IdjType.meta)
            }
            trailing()
        }
        HorizontalDivider(color = Rule, thickness = .5.dp)
    }
}
