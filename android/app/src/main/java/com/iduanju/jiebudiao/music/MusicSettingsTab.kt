package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.GlassSwitch
import com.iduanju.jiebudiao.ui.theme.IdjColors
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin

private data class SettingsEntry(val page: M5Page, val index: Int, val offset: Int) : java.io.Serializable

@Composable
internal fun MusicSettingsTab(
    listState: LazyListState, pad: Dp, bottom: Dp, sources: List<MusicCatalogSource>, masthead: @Composable () -> Unit,
) {
    val app = IdjApp.instance
    val store = app.musicStore
    val player = app.musicPlayer
    val colors = IdjThemeColors
    val toned = homeSkin.musicToned
    var about by rememberSaveable { mutableStateOf(false) }
    var stack by rememberSaveable { mutableStateOf(emptyList<SettingsEntry>()) }
    val pages = rememberSaveableStateHolder()
    fun open(page: M5Page) {
        stack = stack + SettingsEntry(page, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        listState.requestScrollToItem(0)
    }
    stack.lastOrNull()?.let { entry ->
        fun back() {
            pages.removeState(entry.page.name)
            stack = stack.dropLast(1)
            listState.requestScrollToItem(entry.index, entry.offset)
        }
        pages.SaveableStateProvider(entry.page.name) {
            MusicM5Detail(entry.page, listState, pad, bottom, ::open, ::back)
        }
        return
    }

    LazyColumn(state = listState, modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
        contentPadding = PaddingValues(start = pad, end = pad, bottom = bottom)) {
        item("masthead") { masthead() }
        item("accounts") {
            val current = if (toned) sources.selectedCatalog(store.catalogId) else null
            val summary = if (current != null) "浏览音源 · ${current.name}" else {
                val plugins = app.plugins.plugins.count { it.type == "music" } + app.musicFreeStore.plugins.size
                val devices = store.nasConfigs.size
                if (plugins == 0 && devices == 0) "添加音乐插件或连接个人 NAS" else "$plugins 个音乐插件 · $devices 台 NAS"
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp).m5Cover(sourceEntry = true)
                .clickable(role = Role.Button) { open(M5Page.Accounts) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (current != null) {
                    SettingsJacket(sources.indexOf(current), 44.dp)
                } else Box(Modifier.size(44.dp).background(colors.accent, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Layers, null, Modifier.size(22.dp), tint = colors.onAccent)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(M5Page.Accounts.title, style = MusicType.section, color = colors.text)
                    Text(summary, style = MusicType.credit, color = colors.secondary,
                        maxLines = if (toned) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = colors.secondary)
            }
        }
        item("playback") {
            val effects = player.fxStore.settings
            SettingsGroup("播放与音效") {
                PlaybackLinks(store.settings.preferredQuality.label, effects, ::open)
                SettingsLink(Icons.Outlined.Bedtime, "睡眠定时", player.sleepRemainingSec?.let { "剩余 ${fmtSec(it.toDouble())}" } ?: "未开启") {
                    open(M5Page.Sleep)
                }
                SettingsDivider()
                SettingsLink(Icons.Outlined.Restore, "中断后续播", AppAudioArbiter.resumePolicy.label) {
                    open(M5Page.Resume)
                }
                SettingsDivider()
                SettingsToggle(Icons.Outlined.SwapHoriz, "失败自动换源", store.settings.autoFallback) { enabled ->
                    store.updateSettings { it.copy(autoFallback = enabled) }
                }
            }
        }
        item("local") {
            SettingsGroup("歌词与存储") {
                SettingsToggle(Icons.Outlined.Lyrics, "歌词补全", store.settings.lrclibEnabled, "缺少歌词时从 LRCLIB 获取") { enabled ->
                    store.updateSettings { it.copy(lrclibEnabled = enabled) }
                }
                SettingsDivider()
                SettingsLink(Icons.Outlined.Storage, "缓存管理", store.formattedCacheSize) { open(M5Page.Cache) }
            }
        }
        item("about") {
            Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                TextButton({ about = true }) {
                    Icon(Icons.Outlined.Shield, null, Modifier.size(16.dp), tint = colors.secondary)
                    Text("关于音乐与本机数据", Modifier.padding(start = 5.dp), style = IdjType.meta, color = colors.secondary)
                }
            }
        }
    }

    if (about) GlassBottomSheet({ about = false }, title = "关于音乐与本机数据", doneText = "完成", scroll = true) {
        Text("音乐由你添加的插件或个人 NAS 提供。登录凭证保存在本机，使用音源时直接连接对应服务。\n\n开启失败自动换源后，会优先匹配个人 NAS，再尝试其他已安装的音乐插件。",
            Modifier.padding(vertical = 12.dp), color = colors.secondary, style = IdjType.body)
    }
}

@Composable
internal fun SettingsJacket(index: Int, size: Dp) {
    RecordJacket(index, Modifier.size(size).rotate(-7f).spreadShadow(RoundedCornerShape(10), 5.dp, 10.dp, .18f))
}

@Composable
private fun PlaybackLinks(quality: String, effects: MusicFXSettings, open: (M5Page) -> Unit) {
    val preset = if (effects.on) effects.preset else "已关闭"
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (homeSkin.musicToned && maxWidth >= 292.dp * LocalDensity.current.fontScale) {
            Column {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    val half = Modifier.weight(1f).fillMaxHeight()
                    PlaybackLink(M5Page.Output.title, Icons.Outlined.Headphones, quality, half, M5Page.Output.colors(homeSkin)) {
                        open(M5Page.Output)
                    }
                    VerticalDivider(Modifier.padding(vertical = 16.dp), color = IdjThemeColors.hairline)
                    PlaybackLink(M5Page.Effects.title, Icons.Outlined.Tune, preset, half, M5Page.Effects.colors(homeSkin)) {
                        open(M5Page.Effects)
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = IdjThemeColors.hairline)
            }
        } else Column {
            SettingsLink(Icons.Outlined.Headphones, M5Page.Output.title, quality) { open(M5Page.Output) }
            SettingsDivider()
            SettingsLink(Icons.Outlined.Tune, M5Page.Effects.title, preset,
                valueIcon = if (effects.on) Icons.Outlined.GraphicEq else null) { open(M5Page.Effects) }
            SettingsDivider()
        }
    }
}

@Composable
internal fun PlaybackLink(
    title: String, icon: ImageVector, value: String, modifier: Modifier, colors: IdjColors = IdjThemeColors, onClick: () -> Unit,
) {
    Column(modifier.clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, Modifier.size(18.dp), tint = colors.accent)
            Text(title, style = MusicType.credit, color = colors.secondary)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value, Modifier.weight(1f), style = MusicType.section, color = colors.accent, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(17.dp), tint = colors.tertiary)
        }
    }
}

@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        Text(title, Modifier.padding(start = 3.dp, bottom = 14.dp), color = IdjThemeColors.text, style = MusicType.section)
        SettingsPanel(content)
    }
}

@Composable
internal fun SettingsPanel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(IdjThemeColors.surface), content = content)
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(start = 50.dp, end = 16.dp), color = IdjThemeColors.hairline)
}

@Composable
internal fun SettingsLink(
    icon: ImageVector, title: String, value: String = "", hint: String? = null,
    valueIcon: ImageVector? = null, onClick: () -> Unit,
) {
    SettingsRow(icon, title, hint, Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Row(Modifier.widthIn(max = 112.dp), verticalAlignment = Alignment.CenterVertically) {
            if (valueIcon != null) Icon(valueIcon, null, Modifier.padding(end = 5.dp).size(16.dp), tint = IdjThemeColors.accent)
            if (value.isNotEmpty()) Text(value, Modifier.weight(1f, fill = false), style = MusicType.credit,
                color = IdjThemeColors.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ChevronRight, null, Modifier.padding(start = 4.dp).size(17.dp), tint = IdjThemeColors.tertiary)
        }
    }
}

@Composable
internal fun SettingsToggle(icon: ImageVector, title: String, checked: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    SettingsRow(icon, title, hint, Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange)) {
        GlassSwitch(checked, null)
    }
}

@Composable
private fun SettingsRow(icon: ImageVector, title: String, hint: String?, modifier: Modifier, trailing: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (homeSkin.musicToned) IdjThemeColors.secondary else IdjThemeColors.accent)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MusicType.row, color = IdjThemeColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!hint.isNullOrBlank()) Text(hint, style = MusicType.credit, color = IdjThemeColors.secondary,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}
