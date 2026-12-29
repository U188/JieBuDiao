package com.iduanju.jiebudiao.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.LocalIdjColors

internal enum class M5Page(val title: String) {
    Output("音质与输出"), Effects("音效与均衡器"), Sleep("睡眠定时"), Cache("缓存管理"), Resume("中断后续播"),
    Accounts("音源与账号"), MusicFree("MusicFree"), LX("洛雪音源"), NAS("个人 NAS");

    val extension get() = this == MusicFree || this == LX || this == NAS
}

@Composable
internal fun MusicM5Detail(
    page: M5Page, listState: LazyListState, pad: Dp, bottom: Dp, open: (M5Page) -> Unit, back: () -> Unit,
    manageAccounts: () -> Unit = back,
) {
    if (page == M5Page.Output) {
        MusicM5OutputPage(listState, pad, bottom, { open(M5Page.Accounts) }, back)
        return
    }
    val app = IdjApp.instance
    val base = IdjThemeColors
    val colors = remember(base) {
        if (base.dark) base.copy(ornamentGold = Color(0xFFFFAF8C)) else base.copy(
            bg = Color(0xFFF2F5F7), surface = Color(0xFFFCFDFE), text = Color(0xFF1E2B34), secondary = Color(0xFF596975),
            accent = Color(0xFF356785), onAccent = Color.White, selectionFill = Color(0xFFE2EBF1),
            hairline = Color(0xFFDFE6EB), ornamentGold = Color(0xFFC66B46), accentSoft = Color(0xFFDCE8EF),
        )
    }
    val catalogs = musicCatalogs(app)
    val current = catalogs.selectedCatalog(app.musicStore.catalogId)
    var sources by rememberSaveable { mutableStateOf(false) }
    BackHandler(!app.musicPlayer.showFullPlayer && !app.audiobookPlayer.showPlayer, onBack = back)
    CompositionLocalProvider(LocalIdjColors provides colors) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize().background(colors.bg)) {
            Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(colors.surface, colors.bg)))
                .padding(end = pad, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(back) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "返回上一级", Modifier.size(28.dp), tint = colors.text)
                }
                Column(Modifier.weight(1f).padding(end = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(page.title, Modifier.semantics { heading() }, style = IdjType.heroTitle, color = colors.text)
                    Spacer(Modifier.size(23.dp, 3.dp).background(colors.ornamentGold, CircleShape))
                }
                Row(Modifier.fillMaxWidth(.38f).heightIn(min = 48.dp).clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = "切换浏览音源") { sources = true }
                    .background(colors.surface).border(1.dp, colors.hairline, CircleShape).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Icon(Icons.Outlined.Layers, null, Modifier.size(16.dp), tint = colors.accent)
                    Text(current?.name ?: "添加音源", Modifier.padding(start = 4.dp), style = IdjType.meta, color = colors.accent,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val padding = PaddingValues(start = pad, end = pad, top = 14.dp, bottom = bottom + 16.dp)
            when (page) {
                M5Page.Effects -> M5Effects(listState, padding)
                M5Page.Sleep -> M5Sleep(listState, padding)
                M5Page.Cache -> M5Cache(listState, padding)
                M5Page.Resume -> M5Resume(listState, padding)
                M5Page.Accounts -> M5Accounts(listState, padding, catalogs, current, open) { sources = true }
                else -> M5Extensions(page, listState, padding, catalogs, current?.id)
            }
        }
        if (sources) GlassBottomSheet({ sources = false }, title = "切换浏览音源", doneText = "关闭", scroll = true) {
            if (catalogs.isEmpty()) M5Note("暂无可用音源")
            val names = catalogs.groupingBy { it.name }.eachCount()
            catalogs.forEach { source ->
                M5Choice(source.name, source.id.takeIf { names[source.name] != 1 }, source == current) {
                    app.musicStore.selectCatalog(source.id)
                    sources = false
                }
            }
            GlassMenuItem("管理音源与账号", icon = Icons.Outlined.Layers) {
                sources = false
                when {
                    page.extension -> manageAccounts()
                    page != M5Page.Accounts -> open(M5Page.Accounts)
                }
            }
        }
    }
}

@Composable
internal fun M5List(state: LazyListState, padding: PaddingValues, content: LazyListScope.() -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

@Composable
internal fun M5Card(content: @Composable ColumnScope.() -> Unit) {
    val colors = IdjThemeColors
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().shadow(3.dp, shape).background(colors.surface).border(1.dp, colors.hairline, shape)
        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
internal fun M5Heading(title: String, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = IdjType.navigationTitle, color = IdjThemeColors.text)
        trailing()
    }
}

@Composable
internal fun M5Note(text: String) {
    Text(text, style = IdjType.meta, color = IdjThemeColors.secondary)
}

@Composable
internal fun M5Action(label: String, enabled: Boolean = true, danger: Boolean = false, action: () -> Unit) {
    val colors = IdjThemeColors
    Text(label, Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled, role = Role.Button, onClick = action)
        .background(if (danger) colors.danger.copy(alpha = .08f) else colors.selectionFill)
        .padding(horizontal = 11.dp, vertical = 12.dp), style = IdjType.action,
        color = when { !enabled -> colors.secondary; danger -> colors.danger; else -> colors.accent })
}

@Composable
internal fun M5Toggle(title: String, checked: Boolean, note: String? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = IdjType.category, color = IdjThemeColors.text)
            if (note != null) M5Note(note)
        }
        GlassSwitch(checked, null)
    }
}

@Composable
internal fun M5Choice(title: String, note: String?, selected: Boolean, select: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (selected) colors.selectionFill else colors.surface)
        .selectable(selected, role = Role.RadioButton, onClick = select).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 6.dp)) {
            Text(title, color = if (selected) colors.accent else colors.text, style = IdjType.category)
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
