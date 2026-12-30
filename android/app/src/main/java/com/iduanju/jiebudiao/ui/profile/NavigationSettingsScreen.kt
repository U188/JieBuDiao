package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.DockHeight
import com.iduanju.jiebudiao.ui.DockNavigation
import com.iduanju.jiebudiao.ui.DockTabs
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.ProvideColors
import com.iduanju.jiebudiao.ui.theme.homeSkin
import com.iduanju.jiebudiao.ui.tv.TvModePrefs
import kotlin.math.roundToInt

@Composable
internal fun NavigationSettingsScreen(dock: DockNavigation, onBack: () -> Unit) {
    val app = IdjApp.instance
    val settings = app.settings
    var tab by rememberSaveable { mutableIntStateOf(0) }
    ProfileSettingsPage("界面与导航", onBack, tab, top = {
        if (tab == 0) ProfileScene {
            ProvideColors(homeSkin.base) { NavigationPreview(dock, Modifier.align(Alignment.BottomCenter).padding(10.dp)) }
        }
        ProfileTabs(listOf("导航入口", "界面外观"), tab) { tab = it }
    }) {
        if (tab == 0) {
            ProfileSection("底部导航") {
                Text("首页和我的常驻", color = IdjThemeColors.secondary, fontSize = 12.sp)
            }
            ProfileCard {
                SwitchRow("TVBox", Icons.Filled.Tv, null, settings.showTVBoxTab) {
                    settings.updateShowTVBoxTab(it)
                    if (!it) app.tvbox.unloadJars()
                }
                RowDivider()
                SwitchRow("音乐", Icons.Filled.MusicNote, null, settings.showMusicTab, settings::updateShowMusicTab)
                RowDivider()
                SwitchRow("小说", ProfileIcons.manga, null, settings.showNovelTab, settings::updateShowNovelTab)
                RowDivider()
                SwitchRow("听书", Icons.Filled.Headphones, null, settings.showAudiobookTab, settings::updateShowAudiobookTab)
                RowDivider()
                SwitchRow("赛事", Icons.Filled.SportsSoccer, null, settings.showSportsTab, settings::updateShowSportsTab)
            }
            ProfileSection("视频首页")
            ProfileCard { SwitchRow("漫画入口", ProfileIcons.manga, null, settings.showMangaTab, settings::updateShowMangaTab) }
        } else {
            ProvideColors(homeSkin.base) { SkinPicker(dock, settings::selectSkin) }
            AppearanceSettings()
        }
    }
}

@Composable
internal fun NavigationPreview(dock: DockNavigation, modifier: Modifier = Modifier, selected: Int = dock.host.lastIndex) {
    val colors = IdjThemeColors
    val width = dock.widthFor(LocalLayoutMetrics.current.widthDp.dp)
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val ratio = (maxWidth / width).coerceAtMost(1f)
        DockTabs(dock, selected, onSelect = null,
            modifier = Modifier.size(width * ratio, DockHeight * ratio).requiredSize(width, DockHeight).scale(ratio)
                .chromeSurface(colors).clearAndSetSemantics {
                    contentDescription = "底栏预览：${dock.host.joinToString("、") { it.first }}"
                })
    }
}

@Composable
private fun AppearanceSettings() {
    val colors = IdjThemeColors
    val context = LocalContext.current
    var confirmTv by remember { mutableStateOf(false) }
    ProfileCard(Modifier.padding(top = 24.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("玻璃质感", color = colors.text, style = profileRowTitle)
            ProfileTabs(GlassStyle.entries.map { it.label }, GlassStylePref.style.ordinal) { GlassStylePref.update(GlassStyle.entries[it]) }
            if (GlassStylePref.style == GlassStyle.LIQUID) {
                val strength = GlassStylePref.strength
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("通透度", Modifier.weight(1f), color = colors.text, style = profileRowTitle)
                    Text("${(strength * 100).roundToInt()}%", color = colors.secondary, style = profileSubtitle)
                }
                GlassSlider(strength, GlassStylePref::updateStrength, Modifier.heightIn(min = 48.dp).testTag("profile.glass.strength"),
                    label = "通透度", valueText = { "${(it * 100).roundToInt()}%" })
            }
        }
    }
    ProfileSection("设备模式")
    ProfileCard {
        LinkRow("切换为电视版", Icons.Outlined.LiveTv, sub = "横屏显示，使用遥控器操作") { confirmTv = true }
    }
    if (confirmTv) GlassConfirm(
        onDismissRequest = { confirmTv = false }, title = "切换为电视版？", confirmText = "进入电视版",
        message = "将使用横屏遥控器布局。可从电视版「我的」切回触屏界面。",
        onConfirm = { confirmTv = false; TvModePrefs.switchToTvUi(context) },
    )
}
