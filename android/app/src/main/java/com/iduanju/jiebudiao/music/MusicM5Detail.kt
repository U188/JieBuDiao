package com.iduanju.jiebudiao.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.ProvideColors
import com.iduanju.jiebudiao.ui.theme.SkinBranch
import com.iduanju.jiebudiao.ui.theme.homeSkin

internal enum class M5Page(val title: String, val sourceRoute: String? = null) {
    Output("音质与输出"), Effects("音效与均衡器"), Sleep("睡眠定时"), Cache("缓存管理"), Resume("中断后续播"),
    Accounts("音源与账号", MusicRoutes.ACCOUNTS), MusicFree("MusicFree", "music/settings/musicfree"),
    LX("洛雪音源", "music/settings/lx"), NAS("个人 NAS", MusicRoutes.NAS);

    fun colors(skin: SkinBranch) = when (this) {
        Accounts, MusicFree, LX, NAS, Cache -> skin.musicLibrary
        Output, Resume -> skin.musicSettings
        Effects -> skin.musicEffects
        Sleep -> skin.musicSleep
    }
}

@Composable
internal fun MusicM5Detail(
    page: M5Page, listState: LazyListState, pad: Dp, bottom: Dp, open: (M5Page) -> Unit, back: () -> Unit,
) = ProvideColors(page.colors(homeSkin)) {
    if (page == M5Page.Output) {
        MusicM5OutputPage(listState, pad, bottom, back)
        return@ProvideColors
    }
    val app = IdjApp.instance
    val catalogs = if (page == M5Page.Accounts || page == M5Page.MusicFree) musicCatalogs(app) else emptyList()
    val current = catalogs.selectedCatalog(app.musicStore.catalogId)
    var sources by rememberSaveable { mutableStateOf(false) }
    BackHandler(!app.musicPlayer.showFullPlayer && !app.audiobookPlayer.showPlayer, onBack = back)
    Column(Modifier.widthIn(max = 680.dp).fillMaxSize().background(IdjThemeColors.bg)) {
        M5Navigation(page.title, pad, back)
        val padding = PaddingValues(start = pad, end = pad, top = 14.dp, bottom = bottom + 16.dp)
        when (page) {
            M5Page.Effects -> M5Effects(listState, padding)
            M5Page.Sleep -> M5Sleep(listState, padding)
            M5Page.Cache -> M5Cache(listState, padding)
            M5Page.Resume -> M5Resume(listState, padding)
            M5Page.Accounts -> M5Accounts(listState, padding, catalogs, current, open) { sources = true }
            else -> M5Extensions(page, listState, padding, catalogs)
        }
    }
    if (sources) GlassBottomSheet({ sources = false }, title = "切换浏览音源", doneText = "关闭") {
        if (catalogs.isEmpty()) M5Note("暂无可用音源")
        MusicSourceRack(catalogs, current, onSelect = {
            app.musicStore.selectCatalog(it)
            sources = false
        })
    }
}

@Composable
internal fun M5Navigation(title: String, pad: Dp, back: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = (pad - 12.dp).coerceAtLeast(0.dp), end = pad),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(back) {
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "返回上一级", Modifier.size(28.dp), tint = colors.text)
        }
        Text(title, Modifier.weight(1f).semantics { heading() }, style = IdjType.navigationTitle, color = colors.text,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun M5List(state: LazyListState, padding: PaddingValues, content: LazyListScope.() -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(24.dp), content = content)
}

@Composable
internal fun Modifier.m5Cover(sourceEntry: Boolean = false): Modifier {
    val shape = RoundedCornerShape(22.dp)
    val panel = spreadShadow(shape, 7.dp, 20.dp, .13f)
    val skin = homeSkin
    if (!sourceEntry && !skin.musicToned) return panel.background(IdjThemeColors.surface, shape)
    val colors = if (sourceEntry) M5Page.Accounts.colors(skin) else IdjThemeColors
    return panel.clip(shape).background(remember(skin, colors) { skin.settingsCover(colors) })
}

@Composable
internal fun M5Card(featured: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val panel = if (featured) Modifier.m5Cover() else Modifier.background(IdjThemeColors.surface, RoundedCornerShape(16.dp))
    Column(Modifier.fillMaxWidth().then(panel).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun M5Heading(title: String, item: Boolean = false, trailing: (@Composable RowScope.() -> Unit)? = null) {
    val headingModifier = Modifier.semantics { heading() }
    if (item) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.weight(1f).then(headingModifier), style = MusicType.row, color = IdjThemeColors.text)
            trailing?.invoke(this)
        }
    } else {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, headingModifier.align(Alignment.CenterVertically), style = MusicType.section, color = IdjThemeColors.text)
            if (trailing != null) Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp), content = trailing)
        }
    }
}

@Composable
internal fun M5Note(text: String, error: Boolean = false) {
    Text(text, style = MusicType.credit, color = if (error) IdjThemeColors.danger else IdjThemeColors.secondary)
}

@Composable
internal fun M5PrimaryAction(label: String, enabled: Boolean = true, action: () -> Unit) {
    if (homeSkin.musicToned) GlassButton(label, enabled = enabled, onClick = action)
    else M5Action(label, enabled, action = action)
}

@Composable
internal fun M5Action(label: String, enabled: Boolean = true, danger: Boolean = false, action: () -> Unit) {
    val colors = IdjThemeColors
    Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clip(RoundedCornerShape(12.dp))
        .clickable(enabled, role = Role.Button, onClick = action)
        .background(if (danger) colors.danger.copy(alpha = .08f) else colors.selectionFill)
        .padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(label, style = IdjType.action,
            color = when { !enabled -> colors.secondary; danger -> colors.danger; else -> colors.accent })
    }
}

@Composable
internal fun M5Toggle(title: String, checked: Boolean, note: String? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MusicType.row, color = IdjThemeColors.text)
            if (note != null) M5Note(note)
        }
        GlassSwitch(checked, null)
    }
}

@Composable
internal fun M5Choice(title: String, note: String?, selected: Boolean, icon: ImageVector? = null, select: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (selected) colors.selectionFill else colors.surface)
        .selectable(selected, role = Role.RadioButton, onClick = select).heightIn(min = 48.dp).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, Modifier.padding(end = 12.dp).size(24.dp),
            tint = if (selected) colors.accent else colors.tertiary)
        Column(Modifier.weight(1f).padding(end = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = if (selected) colors.accent else colors.text, style = MusicType.row)
            if (!note.isNullOrBlank()) M5Note(note)
        }
        Icon(if (selected) Icons.Outlined.RadioButtonChecked else Icons.Outlined.RadioButtonUnchecked, null,
            Modifier.size(19.dp), tint = if (selected) colors.accent else colors.tertiary)
    }
}

@Composable
internal fun M5Confirm(title: String, detail: String, label: String, dismiss: () -> Unit, confirm: () -> Unit) {
    GlassBottomSheet(dismiss, title = title, doneText = "取消", scroll = true) {
        Text(detail, Modifier.padding(vertical = 14.dp), style = IdjType.body, color = IdjThemeColors.secondary)
        GlassButton(label, Modifier.fillMaxWidth(), ButtonTone.Danger) { dismiss(); confirm() }
    }
}
