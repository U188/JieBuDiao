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
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.GlassMenuItem
import com.iduanju.jiebudiao.ui.components.GlassSwitch
import com.iduanju.jiebudiao.ui.components.GlassToast
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

private enum class PreferencePanel { Quality, Effects, Resume, Cache, About }

@Composable
internal fun MusicSettingsTab(listState: LazyListState, pad: Dp, bottom: Dp, masthead: @Composable () -> Unit) {
    val app = IdjApp.instance
    val store = app.musicStore
    val player = app.musicPlayer
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    var panel by rememberSaveable { mutableStateOf<PreferencePanel?>(null) }
    val dismiss = { panel = null }

    LazyColumn(state = listState, modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
        contentPadding = PaddingValues(start = pad, end = pad, bottom = bottom)) {
        item("masthead") { masthead() }
        item("accounts") {
            val plugins = app.plugins.plugins.count { it.type == "music" } + app.musicFreeStore.plugins.size
            val devices = store.nasConfigs.size
            val summary = if (plugins == 0 && devices == 0) "添加音乐插件或连接个人 NAS" else "$plugins 个音乐插件 · $devices 台 NAS"
            Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(17.dp))
                .background(Brush.horizontalGradient(listOf(colors.selectionFill, colors.surface)))
                .clickable(role = Role.Button) { go(MusicSourcePage.Accounts.route) }.padding(16.dp),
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
                SettingsLink(Icons.Outlined.Headphones, "首选音质", store.settings.preferredQuality.label) {
                    panel = PreferencePanel.Quality
                }
                SettingsDivider()
                SettingsLink(Icons.Outlined.Tune, "音效与均衡器", if (effects.on) effects.preset else "原始直通",
                    valueIcon = if (effects.on) Icons.Outlined.GraphicEq else null) {
                    player.audioRoute.refresh()
                    panel = PreferencePanel.Effects
                }
                SettingsDivider()
                SettingsLink(Icons.Outlined.Restore, "中断后续播", AppAudioArbiter.resumePolicy.label) {
                    panel = PreferencePanel.Resume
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
                SettingsLink(Icons.Outlined.Storage, "离线缓存", store.formattedCacheSize) { panel = PreferencePanel.Cache }
            }
        }
        item("about") {
            Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                TextButton({ panel = PreferencePanel.About }) {
                    Icon(Icons.Outlined.Shield, null, Modifier.size(16.dp), tint = colors.secondary)
                    Text("关于音乐与本机数据", Modifier.padding(start = 5.dp), style = IdjType.meta, color = colors.secondary)
                }
            }
        }
    }

    when (panel) {
        PreferencePanel.Quality -> PreferenceChoices("首选音质", "播放时按音源实际支持的档位匹配。",
            MusicAudioQuality.entries, store.settings.preferredQuality, { it.label }, { it.detail }, dismiss) { quality ->
            if (quality != store.settings.preferredQuality) player.switchQuality(quality)
        }
        PreferencePanel.Resume -> PreferenceChoices("中断后续播", "看视频或听书时，音乐会先暂停。",
            MusicResumePolicy.entries, AppAudioArbiter.resumePolicy, { it.label }, { it.detail }, dismiss, AppAudioArbiter::updatePolicy)
        PreferencePanel.Effects -> MusicEffectsDialog(player.fxStore, player.audioRoute.info, dismiss)
        PreferencePanel.Cache -> GlassBottomSheet(dismiss, title = "离线缓存", scroll = true) {
            Text("已缓存 ${store.cachedCount} 首歌曲，占用 ${store.formattedCacheSize}。清空后不影响歌单和收藏。",
                Modifier.padding(vertical = 12.dp), color = colors.secondary, style = IdjType.body)
            GlassMenuItem("清空缓存", icon = Icons.Outlined.DeleteOutline, destructive = true, enabled = store.cachedCount > 0) {
                store.clearCache()
                dismiss()
                GlassToast.show("已清空离线音乐缓存")
            }
        }
        PreferencePanel.About -> GlassBottomSheet(dismiss, title = "关于音乐与本机数据", doneText = "完成", scroll = true) {
            Text("音乐由你添加的插件或个人 NAS 提供。登录凭证保存在本机，使用音源时直接连接对应服务。\n\n开启失败自动换源后，会优先匹配个人 NAS，再尝试其他已安装的音乐插件。",
                Modifier.padding(vertical = 12.dp), color = colors.secondary, style = IdjType.body)
        }
        null -> Unit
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

@Composable
private fun <Option : Any> PreferenceChoices(
    title: String, hint: String, options: List<Option>, selected: Option, label: (Option) -> String, detail: (Option) -> String,
    dismiss: () -> Unit, select: (Option) -> Unit,
) {
    val colors = IdjThemeColors
    GlassBottomSheet(dismiss, title = title, scroll = true) {
        Text(hint, Modifier.padding(vertical = 8.dp), style = IdjType.action, color = colors.secondary)
        MusicChoiceGrid(options, selected, label, detail, onDismiss = dismiss, onSelect = select)
    }
}
