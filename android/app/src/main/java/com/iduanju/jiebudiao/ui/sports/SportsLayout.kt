package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.plugin.SportsMatch
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun sportsUpdateTime(time: Long): String = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))

internal val Gutter = 16.dp
internal val Ink: Color @Composable get() = if (IdjThemeColors.dark) Color(0xFF191512) else Color(0xFFFFFAF2)
internal val Ivory: Color @Composable get() = if (IdjThemeColors.dark) Color(0xFFF6E7D0) else Color(0xFF271D14)
internal val Sand: Color @Composable get() = if (IdjThemeColors.dark) Color(0xFFB9A996) else Color(0xFF70604F)
internal val Gold: Color @Composable get() = with(IdjThemeColors) {
    lerp(accentWarm, if (dark) Color(0xFFDFBE91) else Color(0xFF684113), if (dark) .68f else .78f)
}
internal val Rule: Color @Composable get() = lerp(Ink, Ivory, .15f)

@Composable
internal fun SportsPage(
    title: String, onBack: () -> Unit, refresh: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    CompositionLocalProvider(LocalContentColor provides Ivory) {
        Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                Text(title, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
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
        Text(message, color = Sand, fontSize = 14.sp, textAlign = TextAlign.Center)
        if (!loading && onAction != null) SportsAction(action, onAction)
    }
}

@Composable
internal fun SportsAction(label: String, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center) {
        Text(label, color = Gold, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun SectionTitle(label: String, action: String? = null, onClick: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Gutter)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(2.dp, 15.dp).background(Gold, CircleShape))
            Text(label, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
            if (action != null) {
                Row(
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                        .heightIn(min = 48.dp).padding(start = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(action, color = Gold, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp), tint = Gold)
                }
            }
        }
        HorizontalDivider(color = Rule, thickness = .5.dp)
    }
}

@Composable
internal fun SportsFixtureRow(match: SportsMatch, open: (() -> Unit)?, leading: @Composable RowScope.() -> Unit,
    subtitle: String? = null, trailing: @Composable RowScope.() -> Unit) {
    val link = if (open == null) Modifier else Modifier.clickable(onClickLabel = "查看详情", onClick = open)
    Column(Modifier.fillMaxWidth().then(link).padding(horizontal = Gutter)) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            leading()
            Column(Modifier.weight(1f).padding(end = 8.dp, top = 8.dp, bottom = 8.dp)) {
                Text(match.nbaTitle(withScore = false), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                if (!subtitle.isNullOrBlank()) Text(subtitle, color = Sand, fontSize = 12.sp)
            }
            trailing()
        }
        HorizontalDivider(color = Rule, thickness = .5.dp)
    }
}
