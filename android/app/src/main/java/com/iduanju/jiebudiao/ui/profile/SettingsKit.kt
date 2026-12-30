package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.components.BackButton
import com.iduanju.jiebudiao.ui.components.DSNavBar
import com.iduanju.jiebudiao.ui.components.pressWash
import com.iduanju.jiebudiao.ui.components.rowClick
import com.iduanju.jiebudiao.ui.components.GlassSwitch
import com.iduanju.jiebudiao.ui.components.GlassTextButton
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.components.dsPinned
import com.iduanju.jiebudiao.ui.components.rememberHaptics
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

/** Shared building blocks for 我的 / 片源管理 / 插件 — iOS grouped rows (ProfileView.link, SourcesView.group). */

/**
 * Sub-page frame: [content] fills the page and scrolls under one pinned header, a [DSNavBar] on the iOS pinned glass
 * (page colour over a single blur + hairline) that fades in once [pinned]. [content] gets the header height as its top
 * inset. With [under] false the content starts below the header instead (pull-to-refresh pages).
 */
@Composable
internal fun SubPage(
    title: String, onBack: () -> Unit, pinned: () -> Boolean, under: Boolean = true, trailing: @Composable () -> Unit = {},
    content: @Composable BoxScope.(top: Dp) -> Unit,
) {
    val haze = remember { HazeState() }
    val latest by rememberUpdatedState(pinned)
    val on by remember { derivedStateOf { latest() } }
    if (under) Box(Modifier.fillMaxSize().background(IdjThemeColors.bg)) {
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 44.dp
        Box(Modifier.fillMaxSize().then(if (com.iduanju.jiebudiao.ui.components.GlassRenderSafety.canUseHazeBlur) Modifier.hazeSource(haze) else Modifier)) { content(top) }
        SubPageHeader(title, onBack, on, haze, trailing)
    } else Column(Modifier.fillMaxSize().background(IdjThemeColors.bg)) {
        SubPageHeader(title, onBack, on, null, trailing)
        Box(Modifier.fillMaxWidth().weight(1f)) { content(0.dp) }
    }
}

@Composable
private fun SubPageHeader(title: String, onBack: () -> Unit, pinned: Boolean, haze: HazeState?, trailing: @Composable () -> Unit) =
    // The empty pointer input keeps taps on the bar from reaching the rows scrolling under it.
    Box(Modifier.fillMaxWidth().dsPinned(pinned, haze).pointerInput(Unit) {}.statusBarsPadding()) {
        DSNavBar(title, leading = { BackButton(onClick = onBack) }, trailing = trailing)
    }

@Composable
internal fun SettingsListPage(title: String, onBack: () -> Unit, spacing: Dp = 18.dp, content: LazyListScope.() -> Unit) {
    ProfilePage(title, onBack) {
        LazyColumn(
            Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(spacing), content = content,
        )
    }
}

@Composable
internal fun Group(title: String, footer: String? = null, rows: @Composable ColumnScope.() -> Unit) {
    ProfileSection(title)
    ProfileCard(content = rows)
    footer?.let { ProfileNote(it) }
}

@Composable
internal fun RowDivider() = Hairline(Modifier.padding(start = 44.dp))

/** iOS ProfileView.link: icon · title · trailing secondary text · chevron. */
@Composable
internal fun LinkRow(title: String, icon: ImageVector?, trailing: String? = null, sub: String? = null,
    tint: Color? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val c = IdjThemeColors
    Row(Modifier.fillMaxWidth().rowClick(enabled, onClick).alpha(if (enabled) 1f else .55f)
        .heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val stack = trailing != null && (LocalConfiguration.current.screenWidthDp < 360 || LocalDensity.current.fontScale > 1.15f)
        SettingsLabel(title, icon, sub, tint, if (stack) trailing else null)
        if (!stack && trailing != null) Text(trailing, color = c.tertiary, style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp).widthIn(max = 112.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.secondary, modifier = Modifier.size(20.dp))
    }
}

/** iOS Toggle row with icon, title and caption; the whole row toggles. */
@Composable
internal fun SwitchRow(title: String, icon: ImageVector?, sub: String?, on: Boolean, onChange: (Boolean) -> Unit) =
    SwitchRow(title, icon, sub, on, true, onChange)

@Composable
internal fun SwitchRow(title: String, icon: ImageVector?, sub: String?, on: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    val src = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().pressWash(src).toggleable(on, src, null, enabled = enabled, role = Role.Switch) { haptics.toggle(it); onChange(it) }
            .alpha(if (enabled) 1f else .55f)
            .heightIn(min = 50.dp).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsLabel(title, icon, sub, null)
        Spacer(Modifier.width(10.dp))
        GlassSwitch(on, null)
    }
}

@Composable
private fun RowScope.SettingsLabel(title: String, icon: ImageVector?, sub: String?, tint: Color?, detail: String? = null) {
    val colors = IdjThemeColors
    if (icon != null) {
        Icon(icon, null, tint = tint ?: colors.secondary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
    }
    Column(Modifier.weight(1f)) {
        Text(title, color = tint ?: colors.text, style = profileRowTitle)
        if (sub != null) Text(sub, Modifier.padding(top = 4.dp), color = colors.secondary, style = profileSubtitle)
        if (detail != null) Text(detail, Modifier.padding(top = 4.dp), color = colors.tertiary, style = IdjType.meta)
    }
}

@Composable
internal fun Note(text: String?, error: Boolean = false) {
    text ?: return
    val c = IdjThemeColors
    Text(text, color = if (error) c.danger else c.accent, style = profileSubtitle,
        modifier = Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
internal fun TextAction(text: String, enabled: Boolean = true, onClick: () -> Unit) = GlassTextButton(text, enabled = enabled, onClick = onClick)

internal object ProfileIcons {
    val history = Icons.Outlined.History
    val star = Icons.Outlined.StarOutline
    val heart = Icons.Outlined.FavoriteBorder
    val telegram = Icons.Outlined.Send
    val manga = Icons.AutoMirrored.Outlined.MenuBook
    val download = Icons.Outlined.Download
    val sources = Icons.Outlined.Layers
    val plugin = Icons.Outlined.Extension
    val license = Icons.Outlined.Description
    val update = Icons.Outlined.SystemUpdate
    val reset = Icons.Outlined.Refresh
    val key = Icons.Outlined.Key
    val photos = Icons.Outlined.PhotoLibrary
    val trash = Icons.Outlined.Delete
    val play = Icons.Outlined.SmartDisplay
    val film = Icons.Outlined.Movie
    val globe = Icons.Outlined.Language
    val link = Icons.Outlined.Link
    val file = Icons.Outlined.NoteAdd
    val paste = Icons.Outlined.ContentPaste
    val sync = Icons.Outlined.Sync
    val add = Icons.Outlined.AddCircleOutline
    val server = Icons.Outlined.Dns
    val adblock = Icons.Outlined.Block
    val device = Icons.Outlined.PhoneAndroid
    val cloud = Icons.Outlined.CloudSync
    val backup = Icons.Outlined.Backup
    val restore = Icons.Outlined.SettingsBackupRestore
}
