package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hls.HLSAdFilter
import com.iduanju.jiebudiao.ui.components.GlassSlider
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.player.DanmakuPrefs
import com.iduanju.jiebudiao.ui.player.PlaybackSettings
import com.iduanju.jiebudiao.ui.player.PlayerPrefs
import com.iduanju.jiebudiao.ui.player.ResumeBufferKind
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun formatResumeBuffer(ms: Int): String =
    if (ms % 1000 == 0) "${ms / 1000} 秒" else String.format(Locale.US, "%.1f 秒", ms / 1000f)

internal fun formatMaxPrebuffer(mb: Int): String = "$mb MB"

@Composable
fun PlaybackSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(PlayerPrefs.getSpeed(context)) }
    ProfileSettingsPage("播放与弹幕", onBack, tab, top = {
        if (tab != 2) PlaybackPreview(speed, bullets = tab == 1)
        ProfileTabs(listOf("播放", "弹幕", "缓冲"), tab) { tab = it }
    }) {
        when (tab) {
            0 -> PlayingPreferences(speed) {
                speed = it
                PlayerPrefs.setSpeed(context, it)
            }
            1 -> DanmakuPreferences()
            2 -> BufferPreferences()
        }
    }
}

@Composable
private fun PlayingPreferences(speed: Float, onSpeed: (Float) -> Unit) {
    val context = LocalContext.current
    val options = remember { (listOf(.75f, 1f, 1.25f, 1.5f, 2f) + speed).distinct().sorted() }
    var autoNext by remember { mutableStateOf(PlayerPrefs.getAutoNext(context)) }
    var recommend by remember { mutableStateOf(PlayerPrefs.getAutoContinueNextDrama(context)) }
    var filterAds by remember { mutableStateOf(HLSAdFilter.enabled) }
    ProfileSection("默认倍速")
    ProfileTabs(options.map { "${it}×" }, options.indexOf(speed), solid = true) { onSpeed(options[it]) }
    ProfileSection("播放习惯")
    ProfileCard {
        SwitchRow("自动连播下一集", null, null, autoNext) {
            autoNext = it
            PlayerPrefs.setAutoNext(context, it)
        }
        PreferenceDivider()
        SwitchRow("播完连刷推荐", null, "最后一集结束后衔接推荐短剧", recommend) {
            recommend = it
            PlayerPrefs.setAutoContinueNextDrama(context, it)
        }
        PreferenceDivider()
        SwitchRow("后台播放", null, "切到后台或熄屏后继续听剧", PlayerPrefs.backgroundPlay) {
            PlayerPrefs.backgroundPlay = it
        }
        PreferenceDivider()
        SwitchRow("过滤插播广告", null, "适用于部分 HLS 视频片源", filterAds) {
            filterAds = it
            HLSAdFilter.enabled = it
            IdjApp.instance.settings.adStripEnabled = it
        }
    }
}

@Composable
private fun DanmakuPreferences() {
    DisposableEffect(Unit) {
        onDispose {
            DanmakuPrefs.saveOpacity()
            DanmakuPrefs.saveFontScale()
        }
    }
    ProfileCard(Modifier.padding(top = 24.dp)) {
        SwitchRow("默认开启弹幕", null, null, PlayerPrefs.danmaku) {
            PlayerPrefs.danmaku = it
        }
        PreferenceDivider()
        SwitchRow("防挡字幕", null, null, DanmakuPrefs.avoidSubtitle) { DanmakuPrefs.avoidSubtitle = it }
    }
    ProfileSection("弹幕样式")
    ProfileCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PreferenceLabel("显示区域")
            ProfileTabs(DanmakuPrefs.AREA_LABELS, DanmakuPrefs.areaLevel) { DanmakuPrefs.areaLevel = it }
            Hairline()
            PreferenceLabel("滚动速度", "${DanmakuPrefs.speedDurationLabel.removeSuffix("s")} 秒横穿画面")
            ProfileTabs(DanmakuPrefs.SPEED_LABELS, DanmakuPrefs.speedLevel) { DanmakuPrefs.speedLevel = it }
            Hairline()
            PreferenceLabel("不透明度", "${(DanmakuPrefs.opacity * 100).roundToInt()}%")
            GlassSlider(DanmakuPrefs.opacity, DanmakuPrefs::previewOpacity, Modifier.heightIn(min = 48.dp), valueRange = .2f..1f, steps = 15,
                onValueChangeFinished = DanmakuPrefs::saveOpacity,
                label = "弹幕不透明度", valueText = { "${(it * 100).roundToInt()}%" })
            Hairline()
            PreferenceLabel("字号缩放", "${DanmakuPrefs.fontPercent}%")
            GlassSlider(DanmakuPrefs.fontScale, DanmakuPrefs::previewFontScale, Modifier.heightIn(min = 48.dp),
                onValueChangeFinished = DanmakuPrefs::saveFontScale,
                valueRange = DanmakuPrefs.MIN_FONT_SCALE..DanmakuPrefs.MAX_FONT_SCALE, steps = 37,
                label = "弹幕字号缩放", valueText = { "${(it * 100).roundToInt()}%" })
            val presets = DanmakuPrefs.FONT_PRESETS
            ProfileTabs(presets.map { it.first }, presets.indexOfFirst { abs(DanmakuPrefs.fontScale - it.second) < .001f }) {
                DanmakuPrefs.fontScale = presets[it].second
            }
        }
    }
    ProfileNote("默认开关仅影响下次播放，不影响预览。")
}

@Composable
private fun BufferPreferences() {
    val settings = IdjApp.instance.settings
    ProfileSection("预加载与缓存")
    ProfileCard {
        SwitchRow("预加载下一集", null, null, settings.prefetchEnabled) {
            settings.prefetchEnabled = it
        }
        PreferenceDivider()
        BufferSlider("剧集文件缓存上限", settings.playbackCacheMB, 100..2000 step 100, ::formatMaxPrebuffer) {
            val reduced = it < settings.playbackCacheMB
            settings.playbackCacheMB = it
            if (reduced) com.iduanju.jiebudiao.ui.player.EpisodeCache.trimWhenIdle()
        }
        PreferenceDivider()
        BufferSlider("最大预缓冲", PlaybackSettings.maxPrebufferMb, 64..512 step 16, ::formatMaxPrebuffer, PlaybackSettings::setMaxPrebufferMb)
    }
    ProfileSection("卡顿后的恢复缓冲")
    ProfileCard {
        ResumeBufferKind.entries.forEachIndexed { index, kind ->
            if (index > 0) PreferenceDivider()
            val title = when (kind) {
                ResumeBufferKind.ShortDrama -> "短剧"
                ResumeBufferKind.LongVideo -> "长视频"
                ResumeBufferKind.Live -> "直播"
            }
            BufferSlider(title, PlaybackSettings.resumeBufferMs(kind), 500..5000 step 500, ::formatResumeBuffer) {
                PlaybackSettings.setResumeBufferMs(kind, it)
            }
        }
    }
    ProfileNote("缓冲越短，恢复越快，但可能再次卡顿。")
}

@Composable
private fun PreferenceDivider() = Hairline(Modifier.padding(horizontal = 14.dp))

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PreferenceLabel(title: String, value: String? = null) {
    val colors = IdjThemeColors
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Text(title, color = colors.text, style = profileRowTitle)
        if (value != null) Text(value, color = colors.secondary, style = profileSubtitle, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun BufferSlider(title: String, initial: Int, range: IntProgression, format: (Int) -> String, commit: (Int) -> Unit) {
    var value by remember(initial) { mutableIntStateOf(initial) }
    Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 4.dp)) {
        PreferenceLabel(title, format(value))
        GlassSlider(value.toFloat(), { value = it.roundToInt() }, Modifier.heightIn(min = 48.dp), valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first) / range.step - 1, onValueChangeFinished = { commit(value) },
            label = title, valueText = { format(it.roundToInt()) })
    }
}
