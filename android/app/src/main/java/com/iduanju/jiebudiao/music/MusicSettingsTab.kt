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
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.GlassSwitch
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

private data class SettingsEntry(val page: M5Page, val index: Int, val offset: Int) : java.io.Serializable

@Composable
internal fun MusicSettingsTab(listState: LazyListState, pad: Dp, bottom: Dp, masthead: @Composable () -> Unit) {
    val app = IdjApp.instance
    val store = app.musicStore
    val player = app.musicPlayer
    val colors = IdjThemeColors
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
            val plugins = app.plugins.plugins.count { it.type == "music" } + app.musicFreeStore.plugins.size
            val devices = store.nasConfigs.size
            val summary = if (plugins == 0 && devices == 0) "添加音乐插件或连接个人 NAS" else "$plugins 个音乐插件 · $devices 台 NAS"
            Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(17.dp))
                .background(Brush.horizontalGradient(listOf(colors.selectionFill, colors.surface)))
                .clickable(role = Role.Button) { open(M5Page.Accounts) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(44.dp).background(colors.accent, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Layers, null, Modifier.size(26.dp), tint = colors.onAccent)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("音源与账号", style = IdjType.navigationTitle, color = colors.text)
                    Text(summary, style = IdjType.meta, color = colors.secondary)
                }
                Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = colors.secondary)
            }
        }
        item("playback") {
            val effects = player.fxStore.settings
            SettingsGroup("播放与音效") {
                SettingsLink(Icons.Outlined.Headphones, "音质与输出", store.settings.preferredQuality.label) {
                    open(M5Page.Output)
                }
                SettingsDivider()
                SettingsLink(Icons.Outlined.Tune, "音效与均衡器", if (effects.on) effects.preset else "已关闭",
                    valueIcon = if (effects.on) Icons.Outlined.GraphicEq else null) {
                    open(M5Page.Effects)
                }
                SettingsDivider()
                SettingsLink(Icons.Outlined.Bedtime, "睡眠定时", player.sleepPresetMinutes?.let { "$it 分钟" } ?: "未开启") {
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
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
        Text(title, Modifier.padding(start = 3.dp, bottom = 8.dp), color = IdjThemeColors.secondary,
            style = IdjType.action.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).background(IdjThemeColors.surface), content = content)
    }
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
        Row(Modifier.widthIn(max = 132.dp), verticalAlignment = Alignment.CenterVertically) {
            if (valueIcon != null) Icon(valueIcon, null, Modifier.padding(end = 5.dp).size(16.dp), tint = IdjThemeColors.accent)
            if (value.isNotEmpty()) Text(value, Modifier.weight(1f, fill = false), style = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 19.sp),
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
        Icon(icon, null, Modifier.size(22.dp), tint = IdjThemeColors.accent)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = IdjType.category, color = IdjThemeColors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!hint.isNullOrBlank()) Text(hint, style = IdjType.meta, color = IdjThemeColors.secondary,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}
