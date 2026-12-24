package com.iduanju.jiebudiao.ui.sports

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.SportsNews
import com.iduanju.jiebudiao.core.plugin.SportsPlayer
import com.iduanju.jiebudiao.music.AppAudioArbiter
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Editorial display family shared by sports headers, scores and news titles; dense data stays sans. */
internal object SportsType {
    val Display = FontFamily.Serif
}

// Android sp scale with project semantic colors. Sports surfaces favor a compact, readable hierarchy.
@Composable
internal fun SportsPageTitle(
    title: String,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(
        text = title,
        color = IdjThemeColors.text,
        fontSize = 22.sp,
        lineHeight = 29.sp,
        fontWeight = FontWeight.Bold,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.semantics { heading() },
    )
}

/**
 * Single-line top navigation: "赛事" on the left and a natural-width horizontal league rail on the right.
 * Tabs never wrap into a grid or drop below readable base sp; narrow widths or larger fontScale only
 * reduce how many tabs fit in the viewport. [onSelect] lets the home screen switch league context in place
 * while section/detail hosts keep [onOpenLeague] route navigation.
 */
@Composable
internal fun SportsLeagueNavigation(
    leagues: List<HomeLeagueOption>,
    selected: SportsLeagueKey?,
    onOpenLeague: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    onSelect: ((HomeLeagueOption) -> Unit)? = null,
) {
    val c = IdjThemeColors
    val fontScale = LocalDensity.current.fontScale
    val compact = LocalLayoutMetrics.current.widthDp < 360 || fontScale >= 1.45f
    val listState = rememberLazyListState()
    val reduceMotion = LocalReduceMotion.current
    val selectedIndex = leagues.indexOfFirst { it.key == selected }

    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
    ) {
        Column(
            modifier = Modifier.padding(end = 12.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            Text(
                text = "赛事",
                color = c.text,
                fontFamily = SportsType.Display,
                fontSize = 34.sp,
                lineHeight = 40.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.semantics { heading() },
            )
            Row(
                modifier = Modifier.padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Box(Modifier.width(30.dp).height(2.dp).clip(RoundedCornerShape(2.dp)).background(c.accent))
                Box(Modifier.width(10.dp).height(1.dp).clip(RoundedCornerShape(1.dp)).background(c.accent.copy(alpha = 0.45f)))
            }
        }
        Spacer(Modifier.weight(1f))
        LaunchedEffect(selectedIndex, reduceMotion) {
            if (selectedIndex >= 0) {
                val info = listState.layoutInfo
                val visible = info.visibleItemsInfo.firstOrNull { it.index == selectedIndex }
                val fullyVisible = visible != null &&
                    visible.offset >= info.viewportStartOffset &&
                    visible.offset + visible.size <= info.viewportEndOffset
                if (!fullyVisible) {
                    if (reduceMotion) listState.scrollToItem(selectedIndex)
                    else listState.animateScrollToItem(selectedIndex)
                }
            }
        }
        LazyRow(
            state = listState,
            modifier = Modifier.width(112.dp).heightIn(min = 48.dp),
            contentPadding = PaddingValues(start = ((4 - leagues.size).coerceAtLeast(0) * 28).dp),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(
                leagues,
                key = { option -> "${option.key.pluginId.length}:${option.key.pluginId}:${option.key.leagueId}" },
            ) { option ->
                val active = option.key == selected
                val ink = sportsSelectionColor(if (active) c.accent else c.secondary, "leagueInk")
                val indicator = sportsSelectionColor(if (active) c.accent else Color.Transparent, "leagueIndicator")
                val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .width(28.dp)
                        .sportsPressFeedback(
                            interaction,
                            onClick = {
                                if (onSelect != null) onSelect(option)
                                else onOpenLeague(option.key.pluginId, option.key.leagueId)
                            },
                            role = androidx.compose.ui.semantics.Role.Tab,
                        )
                        .semantics { this.selected = active }
                        .padding(horizontal = 1.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = option.league.shortName.ifBlank { option.league.name },
                        color = ink,
                        fontFamily = SportsType.Display,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        letterSpacing = 0.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(bottom = 3.dp).drawBehind {
                            val bar = 1.5.dp.toPx()
                            drawRect(
                                color = indicator,
                                topLeft = Offset(0f, size.height - bar),
                                size = Size(size.width, bar),
                            )
                        },
                    )
                }
            }
        }
    }
}

internal fun sportsLeagueSections(tabs: List<String>): List<String> =
    listOf("matches") + tabs.filter { it in setOf("standings", "teams", "news", "replays") }.distinct()

@Composable
internal fun SportsSectionNavigation(
    tabs: List<String>,
    activeSection: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        sportsLeagueSections(tabs).forEach { section ->
            val active = section == activeSection
            val ink = sportsSelectionColor(if (active) IdjThemeColors.accent else IdjThemeColors.secondary)
            TextButton(
                onClick = { if (!active) onSelect(section) },
                modifier = Modifier.heightIn(min = 48.dp),
                 contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
            ) {
                Text(when (section) { "standings" -> "排名"; "news" -> "资讯"; "teams" -> "球队"; "replays" -> "全部录像"; else -> "今日赛程" },
                     color = ink, fontSize = 13.sp, maxLines = 1, softWrap = false,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

@Composable
internal fun SportsRefreshButton(loading: Boolean, onRefresh: () -> Unit) {
    IconButton(onClick = onRefresh, enabled = !loading, modifier = Modifier.width(36.dp).heightIn(min = 48.dp)) {
        if (loading) CircularProgressIndicator(Modifier.size(16.dp), color = IdjThemeColors.accent, strokeWidth = 1.75.dp)
        else Icon(Icons.Rounded.Refresh, contentDescription = "刷新赛事", tint = IdjThemeColors.text, modifier = Modifier.size(18.dp))
    }
}

@Composable
internal fun SportsSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    showAccentBar: Boolean = false,
) {
    val c = IdjThemeColors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showAccentBar) {
            Box(
                Modifier.width(2.dp).height(20.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(c.accent),
            )
        }
        Text(
            text = title,
            color = c.text,
            fontFamily = SportsType.Display,
            fontSize = 20.sp,
            lineHeight = 27.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() },
        )
    }
}

@Composable
internal fun SportsBody(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = IdjThemeColors.text,
    fontSize: TextUnit = 14.sp,
) {
    Text(
        text = text,
        color = color,
        fontSize = fontSize,
        lineHeight = (fontSize.value * 1.4f).sp,
        modifier = modifier,
    )
}

@Composable
internal fun SportsMeta(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = IdjThemeColors.secondary,
    maxLines: Int = Int.MAX_VALUE,
    textAlign: TextAlign? = null,
) {
    Text(
        text = text,
        color = color,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        maxLines = maxLines,
        overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
        textAlign = textAlign,
        modifier = modifier,
    )
}

@Composable
internal fun sportsContentPadding(
    aboveDock: Boolean = false,
    extraBottom: Dp = 0.dp,
): PaddingValues {
    val pagePadding = LocalLayoutMetrics.current.pagePadding.coerceAtMost(16.dp)
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // rootBottomInset already contains navigationBars + Dock (66+6), or rail + nav inset.
    val baseBottom = if (aboveDock) rootBottomInset() + 16.dp else navBottom + 16.dp
    return PaddingValues(start = pagePadding, end = pagePadding, top = 4.dp, bottom = baseBottom + extraBottom)
}

/** Mirrors RootScreen's mini-player visibility. Only called from stateful route wrappers, never previews. */
@Composable
internal fun sportsMiniPlayerExtraInset(): Dp {
    val useRail = LocalLayoutMetrics.current.useRail
    if (useRail) return 0.dp
    return runCatching {
        val app = IdjApp.instance
        val music = app.musicPlayer
        val audio = app.audiobookPlayer
        val fullMusicVisible = music.showFullPlayer && music.currentTrack != null
        val fullAudioVisible = audio.showPlayer && audio.book != null
        val showAudioMini = audio.visible && !audio.showPlayer && !fullMusicVisible && !music.isPlaying &&
            AppAudioArbiter.activeOwner !in setOf(
                AppAudioArbiter.Owner.VIDEO,
                AppAudioArbiter.Owner.NOVEL_TTS,
                AppAudioArbiter.Owner.NOVEL_AUDIO,
            )
        val showMusicMini = music.shouldShowGlobalMiniBar && !fullMusicVisible && !fullAudioVisible && !showAudioMini
        // Mini bar (54dp) + 10dp gap sits above the Dock (or nav bar); leave room to scroll clear of it.
        if (showAudioMini || showMusicMini) 68.dp else 0.dp
    }.getOrDefault(0.dp)
}

@Composable
internal fun SportsPageContainer(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // RootScreen hosts NavHost edge-to-edge without statusBarsPadding; every screen owns its top inset once.
    Box(
        modifier = modifier.fillMaxSize().background(IdjThemeColors.bg).statusBarsPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(Modifier.widthIn(max = 860.dp).fillMaxWidth()) { content() }
    }
}

@Composable
internal fun Modifier.sportsSurface(
    radius: Dp = 16.dp,
    backgroundColor: Color = IdjThemeColors.surface,
    borderColor: Color = IdjThemeColors.cardBorder,
): Modifier = this
    .clip(RoundedCornerShape(radius))
    .background(backgroundColor)
    .border(1.dp, borderColor, RoundedCornerShape(radius))

@Composable
internal fun SportsBackBar(
    onBack: () -> Unit,
    title: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = IdjThemeColors
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .widthIn(min = 72.dp)
                .sportsPressFeedback(interaction, onBack)
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = null,
                tint = c.text,
                modifier = Modifier.size(22.dp),
            )
            Text("返回", color = c.text, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
        }
        if (title != null) {
            Spacer(Modifier.width(6.dp))
            SportsMeta(title, Modifier.weight(1f), maxLines = 2)
        } else {
            Spacer(Modifier.weight(1f))
        }
        trailing?.invoke()
    }
}

@Composable
internal fun SportsFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconUrl: String? = null,
    showCheck: Boolean = true,
    trailingIcon: ImageVector? = null,
) {
    val c = IdjThemeColors
    val bg = sportsSelectionColor(if (selected) c.accentSoft else c.surface, "sportsChipBg")
    val border = sportsSelectionColor(if (selected) c.accent else c.cardBorder, "sportsChipBorder")
    val ink = sportsSelectionColor(if (selected) c.text else c.secondary, "sportsChipInk")
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .sportsSurface(radius = 999.dp, backgroundColor = bg, borderColor = border)
            .sportsPressFeedback(interaction, onClick)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!iconUrl.isNullOrBlank()) {
            SportsCircleImage(url = iconUrl, label = label, size = 20.dp)
        }
        Text(label, color = ink, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        when {
            selected && showCheck -> Icon(Icons.Rounded.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(15.dp))
            trailingIcon != null -> Icon(trailingIcon, contentDescription = null, tint = ink, modifier = Modifier.size(15.dp))
        }
    }
}

internal enum class SportsNoticeTone { INFO, WARNING, ERROR }

@Composable
internal fun SportsNoticeBanner(
    title: String,
    body: String? = null,
    tone: SportsNoticeTone = SportsNoticeTone.INFO,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    actionEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val c = IdjThemeColors
    val accent = when (tone) {
        SportsNoticeTone.INFO -> c.accent
        SportsNoticeTone.WARNING -> c.accentWarm
        SportsNoticeTone.ERROR -> c.danger
    }
    val bg = when (tone) {
        SportsNoticeTone.INFO -> c.surface
        SportsNoticeTone.WARNING -> c.warmSoft
        SportsNoticeTone.ERROR -> c.dangerSoft
    }
    val icon = when (tone) {
        SportsNoticeTone.INFO -> Icons.Rounded.Info
        SportsNoticeTone.WARNING -> Icons.Rounded.CloudOff
        SportsNoticeTone.ERROR -> Icons.Rounded.ErrorOutline
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .sportsSurface(radius = 14.dp, backgroundColor = bg, borderColor = if (tone == SportsNoticeTone.INFO) c.cardBorder else accent.copy(alpha = 0.32f))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            Text(title, color = c.text, fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        }
        if (!body.isNullOrBlank()) {
            SportsBody(body, fontSize = 13.sp, color = c.secondary, modifier = Modifier.padding(start = 28.dp))
        }
        if (actionLabel != null && onAction != null) {
            TextButton(
                onClick = onAction,
                enabled = actionEnabled,
                modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(actionLabel, color = if (actionEnabled) c.accent else c.tertiary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun SportsEmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.Inbox,
    primaryLabel: String? = null,
    onPrimary: (() -> Unit)? = null,
    primaryEnabled: Boolean = true,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val c = IdjThemeColors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .sportsSurface(radius = 18.dp)
            .padding(horizontal = 20.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(52.dp).background(c.accentSoft, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = c.accent, modifier = Modifier.size(25.dp))
        }
        Text(
            title,
            color = c.text,
            fontSize = 19.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Text(
            body,
            color = c.secondary,
            fontSize = 14.sp,
            lineHeight = 21.sp,
            textAlign = TextAlign.Center,
        )
        if (primaryLabel != null && onPrimary != null) {
            Button(
                onClick = onPrimary,
                enabled = primaryEnabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 4.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.accent,
                    contentColor = c.onAccent,
                    disabledContainerColor = c.elevated,
                    disabledContentColor = c.tertiary,
                ),
            ) {
                Text(primaryLabel, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (secondaryLabel != null && onSecondary != null) {
            TextButton(
                onClick = onSecondary,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(secondaryLabel, color = c.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun SportsLoadingRow(
    label: String,
    modifier: Modifier = Modifier,
) {
    val c = IdjThemeColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .sportsSurface(radius = 14.dp)
            .padding(16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = c.accent, strokeWidth = 2.5.dp)
        SportsBody(label, color = c.secondary, fontSize = 14.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun SportsCircleImage(
    url: String?,
    label: String,
    size: Dp = 36.dp,
    contentDescription: String? = null,
) {
    val c = IdjThemeColors
    val density = LocalDensity.current
    val initial = label.trim().firstOrNull()?.toString() ?: "•"
    // Keep the fallback glyph proportional to the badge in physical pixels at large fontScale.
    val glyphSp = with(density) { (size.toPx() * 0.38f).toSp() }
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(c.elevated),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initial,
            color = c.secondary,
            fontSize = glyphSp,
            lineHeight = glyphSp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

@Composable
internal fun SportsLogoBadge(
    url: String?,
    label: String,
    size: Dp = 40.dp,
    contentDescription: String? = null,
) {
    val c = IdjThemeColors
    val density = LocalDensity.current
    val initial = label.trim().firstOrNull()?.toString() ?: "•"
    val glyphSp = with(density) { (size.toPx() * 0.38f).toSp() }
    Box(
        modifier = Modifier.size(size).clip(RoundedCornerShape((size.value * 0.24f).dp)).background(c.elevated),
        contentAlignment = Alignment.Center,
    ) {
        Text(initial, color = c.secondary, fontSize = glyphSp, lineHeight = glyphSp, fontWeight = FontWeight.Bold, maxLines = 1)
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

@Composable
internal fun SportsEntityRow(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    imageUrl: String? = null,
    squareImage: Boolean = false,
    badge: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = IdjThemeColors
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .sportsSurface(radius = 14.dp)
            .sportsPressFeedback(interaction, onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        if (squareImage) {
            SportsLogoBadge(url = imageUrl, label = title, size = 40.dp)
        } else {
            SportsCircleImage(url = imageUrl, label = title, size = 40.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = c.text, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            if (!subtitle.isNullOrBlank()) SportsMeta(subtitle)
        }
        if (!badge.isNullOrBlank()) {
            Text(
                badge,
                color = c.secondary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
        if (onClick != null) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.tertiary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun SportsPlayerRow(
    player: SportsPlayer,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val c = IdjThemeColors
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 62.dp)
            .sportsSurface(radius = 14.dp)
            .sportsPressFeedback(interaction, onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SportsCircleImage(url = player.avatar, label = player.name, size = 40.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(player.name, color = c.text, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            val meta = listOfNotNull(player.position?.takeIf(String::isNotBlank)).joinToString(" · ")
            if (meta.isNotEmpty()) SportsMeta(meta)
        }
        if (!player.number.isNullOrBlank()) {
            Text(
                "#${player.number}",
                color = c.accent,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
        if (onClick != null) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = c.tertiary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun SportsNewsCard(
    news: SportsNews,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    sourceLabel: String? = null,
) {
    val c = IdjThemeColors
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val fontScale = LocalDensity.current.fontScale
    val meta = listOfNotNull(
        news.source?.takeIf(String::isNotBlank) ?: sourceLabel?.takeIf(String::isNotBlank),
        news.publishedAt?.takeIf { it > 0L }?.let(::sportsPublishedTimeText),
    ).distinct().joinToString(" · ")
    val summary = news.summary?.takeIf(String::isNotBlank)

    @Composable
    fun TextBlock() {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (meta.isNotEmpty()) SportsMeta(meta, maxLines = 2)
            Text(news.title, color = c.text, fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.SemiBold, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (summary != null) SportsMeta(summary, maxLines = 3)
        }
    }

    @Composable
    fun Cover(fillWidth: Boolean) {
        val coverModifier = if (fillWidth) Modifier.fillMaxWidth().height(136.dp) else Modifier.width(108.dp).height(78.dp)
        Box(
            modifier = coverModifier.clip(RoundedCornerShape(10.dp)).background(c.elevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Inbox, contentDescription = null, tint = c.tertiary, modifier = Modifier.size(22.dp))
            AsyncImage(
                model = news.cover,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .sportsSurface(radius = 14.dp)
            .sportsPressFeedback(interaction, onClick),
    ) {
        val stackCover = maxWidth < 330.dp || fontScale >= 1.4f
        if (news.cover.isNullOrBlank()) {
            Box(Modifier.padding(14.dp)) { TextBlock() }
        } else if (stackCover) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Cover(fillWidth = true)
                TextBlock()
            }
        } else {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.weight(1f)) { TextBlock() }
                Cover(fillWidth = false)
            }
        }
    }
}

/**
 * Collapsed home news row: plain text by default; a 96x96dp right thumbnail only when real cover is
 * non-blank and loads successfully (load failure falls back to full-width text with no empty image box).
 */
@Composable
internal fun SportsHomeNewsSummaryRow(
    news: SportsNews,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    fallbackSource: String? = null,
) {
    val c = IdjThemeColors
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val coverUrl = news.cover?.trim()?.takeIf(String::isNotEmpty)
    var coverFailed by remember(coverUrl) { mutableStateOf(false) }
    val showCover = coverUrl != null && !coverFailed
    val meta = sportsHomeNewsMeta(news, fallbackSource)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .sportsPressFeedback(interaction, onClick)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (showCover) 12.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = news.title,
                color = c.text,
                fontFamily = SportsType.Display,
                fontSize = 18.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotEmpty()) SportsMeta(meta, maxLines = 1)
        }
        if (showCover) {
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(96.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.elevated),
            ) {
                AsyncImage(
                    model = coverUrl,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    onError = { coverFailed = true },
                )
            }
        }
    }
}

@Composable
internal fun SportsListItem(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    SportsEntityRow(title = title, subtitle = subtitle, modifier = modifier, onClick = onClick)
}

internal fun sportsPublishedTimeText(ms: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))

internal fun sportsKickoffTime(ms: Long): String? =
    if (ms > 0L) SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(ms)) else null

internal fun sportsKickoffFull(ms: Long): String? =
    if (ms > 0L) SimpleDateFormat("M月d日 HH:mm", Locale.getDefault()).format(Date(ms)) else null
