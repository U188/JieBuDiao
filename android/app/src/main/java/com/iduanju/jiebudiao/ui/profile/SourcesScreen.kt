package com.iduanju.jiebudiao.ui.profile

import androidx.lifecycle.viewModelScope

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.SportsSoccer
import kotlinx.coroutines.launch
import java.util.Locale
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.DS
import com.iduanju.jiebudiao.ui.components.GlassConfirm
import com.iduanju.jiebudiao.ui.components.GlassSlider
import com.iduanju.jiebudiao.ui.components.GlassTextField
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.player.DanmakuPrefs
import com.iduanju.jiebudiao.ui.player.PlayerPrefs
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlin.math.roundToInt

/**
 * iOS SourcesView (我的 → 片源管理): 内置 sources, adult gate (with 18+ confirmation), 插件与采集站 link,
 * 内容过滤词表入口与全局弹幕偏好. The 红果 device override is an advanced option, folded at the bottom.
 */
@Composable
fun SourcesScreen(onBack: () -> Unit) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    val ctx = LocalContext.current
    val go = LocalNavigate.current
    var confirmAdult by remember { mutableStateOf(false) }
    var danmakuOn by remember { mutableStateOf(PlayerPrefs.getDanmaku(ctx)) }
    val vm: SourcesViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "sources")
    var message by vm::message
    var tvboxResidueBytes by vm::tvboxResidueBytes
    val scope = vm.scope
    val adult = ia.cms.adultUnlocked
    LaunchedEffect(Unit) { tvboxResidueBytes = ia.tvbox.jarSandboxBytes() }

    SettingsPage("片源管理", onBack) {
        Group("首页功能频道", footer = "可按个人使用习惯开启或隐藏漫画、小说、音乐、听书入口；关闭后仍可在「我的」或设置中随时重新开启。") {
            SwitchRow("漫画", ProfileIcons.manga, "显示首页「漫画」标签", ia.settings.showMangaTab) {
                ia.settings.updateShowMangaTab(it)
            }
            RowDivider()
            SwitchRow("底部小说入口", Icons.Filled.MenuBook, "在底部导航栏（平板侧栏）显示独立「小说」标签，与音乐平级", ia.settings.showNovelTab) {
                ia.settings.updateShowNovelTab(it)
            }
            RowDivider()
            SwitchRow("底部音乐入口", Icons.Filled.MusicNote, "在底部导航栏（平板侧栏）显示独立「音乐」标签", ia.settings.showMusicTab) {
                ia.settings.updateShowMusicTab(it)
            }
            RowDivider()
            SwitchRow("底部听书入口", Icons.Filled.Headphones, "显示独立「听书」标签；也可从「我的」进入", ia.settings.showAudiobookTab) {
                ia.settings.updateShowAudiobookTab(it)
            }
            RowDivider()
            SwitchRow("底部 TVBox 入口", Icons.Filled.Tv, "默认关闭；开启后在底部导航栏（平板侧栏）显示「TVBox」标签", ia.settings.showTVBoxTab) {
                ia.settings.updateShowTVBoxTab(it)
                if (!it) ia.tvbox.unloadJars()
            }
            RowDivider()
            SwitchRow("显示赛事页签", Icons.Filled.SportsSoccer, "只隐藏赛事入口，不会卸载或停用赛事插件", ia.settings.showSportsTab) {
                ia.settings.updateShowSportsTab(it)
            }
            if (tvboxResidueBytes > 0L) {
                RowDivider()
                val mb = String.format(Locale.US, "%.1f MB", tvboxResidueBytes / (1024.0 * 1024.0))
                LinkRow("清理 TVBox 历史残留（$mb）", ProfileIcons.reset, sub = "一键清扫旧版 TVBox JAR 写入的 .so、隔离笼与 Android/data 垃圾") {
                    scope.launch {
                        val r = ia.tvbox.purgeJarSandboxAndResidue()
                        tvboxResidueBytes = ia.tvbox.jarSandboxBytes()
                        val freed = String.format(Locale.US, "%.1f", r.freedBytes / (1024.0 * 1024.0))
                        message = if (r.deletedFiles > 0) "已清理 ${r.deletedFiles} 个残留文件（释放 $freed MB）" else "已清理干净"
                    }
                }
            }
            RowDivider()
            SwitchRow("启用苹果 CMS 采集站", ProfileIcons.server, "默认关闭；开启后在「插件」中管理采集站并在首页与搜索中显示", ia.settings.enableCMS) {
                ia.settings.updateEnableCMS(it)
            }
        }
        Group(if (ia.settings.enableCMS) "插件与采集站" else "插件") {
            LinkRow(
                "插件管理",
                ProfileIcons.plugin,
                sub = if (ia.settings.enableCMS) "导入 .idjplugin 插件包、订阅、苹果 CMS 采集站与账号登录" else "导入 .idjplugin 插件包、订阅与账号登录",
            ) { go("plugins") }
        }
        Group("成人内容（默认隐藏）", footer = "开启后你自行安装的成人插件、采集站与漫画插件才会显示；所有结果一律过滤未成年人与非自愿题材。") {
            SwitchRow("显示成人片源", ProfileIcons.film, "成人插件 / 采集站 / 漫画 · 仅限年满 18 周岁", adult) {
                if (it) confirmAdult = true else { ia.cms.adultUnlocked = false; message = "已隐藏成人片源" }
            }
        }
        Group("内容过滤") {
            LinkRow(
                "内容过滤词表",
                ProfileIcons.sources,
                sub = "自维护未成年人与非自愿题材词表，保存后立即生效",
                trailing = if (ia.contentFilter.isDefault) "默认" else "已自定义",
            ) { go("content-filter") }
        }
        Group("全局弹幕偏好") {
            SwitchRow("默认开启弹幕", ProfileIcons.telegram, "进入播放器时默认展示弹幕流", danmakuOn) {
                danmakuOn = it
                PlayerPrefs.setDanmaku(ctx, it)
            }
            RowDivider()
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("弹幕显示区域", color = c.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Text(DanmakuPrefs.areaLabel, color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                PreferencePillRow(
                    labels = DanmakuPrefs.AREA_STEPS,
                    selectedIndex = DanmakuPrefs.areaLevel,
                    onSelect = { DanmakuPrefs.areaLevel = it },
                )
            }
            RowDivider()
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("弹幕滚动速度", color = c.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Text("${DanmakuPrefs.speedLabel} · ${DanmakuPrefs.speedDurationLabel}", color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                PreferencePillRow(
                    labels = DanmakuPrefs.SPEED_LABELS,
                    selectedIndex = DanmakuPrefs.speedLevel,
                    onSelect = { DanmakuPrefs.speedLevel = it },
                )
            }
            RowDivider()
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("弹幕不透明度", color = c.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Text("${(DanmakuPrefs.opacity * 100f).roundToInt()}%", color = c.secondary, fontSize = 14.sp)
                }
                GlassSlider(
                    value = DanmakuPrefs.opacity,
                    onValueChange = { DanmakuPrefs.opacity = it },
                    valueRange = 0.20f..1.0f,
                    steps = 15,
                    label = "弹幕不透明度",
                    valueText = { "${(it * 100f).roundToInt()}%" },
                )
            }
            RowDivider()
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("弹幕字号缩放", color = c.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Text("${DanmakuPrefs.fontPercent}% · ${DanmakuPrefs.fontSp.roundToInt()} sp", color = c.secondary, fontSize = 14.sp)
                }
                GlassSlider(
                    value = DanmakuPrefs.fontScale,
                    onValueChange = { DanmakuPrefs.fontScale = it },
                    valueRange = DanmakuPrefs.MIN_FONT_SCALE..DanmakuPrefs.MAX_FONT_SCALE,
                    steps = 37,
                    label = "弹幕字号缩放",
                    valueText = { "${(it * 100f).roundToInt()}% · ${(DanmakuPrefs.BASE_FONT_SP * it).roundToInt()} sp" },
                )
                Spacer(Modifier.height(6.dp))
                PreferencePillRow(
                    labels = DanmakuPrefs.FONT_PRESETS.map { it.first },
                    selectedIndex = DanmakuPrefs.FONT_PRESETS.indexOfFirst { kotlin.math.abs(DanmakuPrefs.fontScale - it.second) < 0.05f },
                    onSelect = { idx -> DanmakuPrefs.fontScale = DanmakuPrefs.FONT_PRESETS[idx].second },
                )
            }
            RowDivider()
            SwitchRow("防挡字幕", ProfileIcons.sources, "自动避开画面底部字幕显示区", DanmakuPrefs.avoidSubtitle) {
                DanmakuPrefs.avoidSubtitle = it
            }
        }
        Note(message)
    }
    if (confirmAdult) GlassConfirm(
        onDismissRequest = { confirmAdult = false },
        title = "显示成人片源？",
        message = "仅限年满 18 周岁的用户。开启后你自行安装的成人片源与漫画插件才会显示；可随时在这里关闭。",
        confirmText = "我已年满 18 周岁",
        onConfirm = { ia.cms.adultUnlocked = true; confirmAdult = false; message = "已显示成人片源" },
    )
}

@Composable
internal fun PreferencePillRow(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val c = IdjThemeColors
    val rows = remember(labels) {
        if (labels.size <= 6) listOf(labels.indices.toList())
        else {
            val split = (labels.size + 1) / 2
            listOf((0 until split).toList(), (split until labels.size).toList())
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { rowIndices ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowIndices.forEach { idx ->
                    val label = labels[idx]
                    val on = idx == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (on) c.accentSoft else c.glass)
                            .border(
                                width = if (on) 1.dp else 0.6.dp,
                                color = if (on) c.accent.copy(alpha = 0.65f) else c.hairline,
                                shape = RoundedCornerShape(10.dp),
                            )
                            .clickable { if (!on) onSelect(idx) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = if (on) c.accent else c.secondary,
                            fontSize = 12.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}


/** Message + TVBox residue state for [SourcesScreen]; cleanup runs in viewModelScope (app-level store only). */
internal class SourcesViewModel : androidx.lifecycle.ViewModel() {
    var message by androidx.compose.runtime.mutableStateOf<String?>(null)
    var tvboxResidueBytes by androidx.compose.runtime.mutableLongStateOf(0L)
    val scope: kotlinx.coroutines.CoroutineScope get() = viewModelScope
}
