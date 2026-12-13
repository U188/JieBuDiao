package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.GlassSlider
import com.iduanju.jiebudiao.ui.player.PlaybackSettings
import com.iduanju.jiebudiao.ui.player.PlayerPrefs
import com.iduanju.jiebudiao.ui.player.ResumeBufferKind
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** 整数秒不带小数（如「5 秒」），非整数带一位（如「2.5 秒」）。 */
internal fun formatResumeBuffer(ms: Int): String =
    if (ms % 1000 == 0) "${ms / 1000} 秒"
    else String.format(Locale.US, "%.1f 秒", ms / 1000f)

internal fun formatMaxPrebuffer(mb: Int): String = "$mb MB"

/**
 * 我的 → 播放设置：倍速 / 连播 / 去广告 / 预加载 / 实验 MPV / 播放缓存上限（原片源管理播放组），
 * 其下短剧 / 长视频 / 直播三条恢复缓冲与最大预缓冲四滑杆。滑杆拖动只更新本地吸附值，松手才落盘；
 * 存量离格初值（如预缓冲 100 / 150 MB）按精确位置显示，首次拖动才吸附到格点。
 */
@Composable
fun PlaybackSettingsScreen(onBack: () -> Unit) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    val ctx = LocalContext.current
    var adStrip by remember { mutableStateOf(com.iduanju.jiebudiao.core.hls.HLSAdFilter.enabled) }
    var prefetch by remember { mutableStateOf(ia.settings.prefetchEnabled) }
    var cacheMB by remember { mutableIntStateOf(ia.settings.playbackCacheMB) }
    val speedOptions = remember { listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f) }
    var defaultSpeed by remember {
        val saved = PlayerPrefs.getSpeed(ctx)
        mutableFloatStateOf(speedOptions.minByOrNull { abs(it - saved) } ?: 1.0f)
    }
    var autoNext by remember { mutableStateOf(PlayerPrefs.getAutoNext(ctx)) }
    var autoContinueNextDrama by remember { mutableStateOf(PlayerPrefs.getAutoContinueNextDrama(ctx)) }
    var backgroundPlay by remember { mutableStateOf(PlayerPrefs.getBackgroundPlay(ctx)) }
    var maxPrebufferMb by remember { mutableIntStateOf(PlaybackSettings.maxPrebufferMb) }

    SettingsPage("播放设置", onBack) {
        Group("播放设置") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("默认播放倍速", color = c.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Text(
                        String.format(Locale.US, if (defaultSpeed % 1f == 0f) "%.1f×" else "%.2f×", defaultSpeed),
                        color = c.accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(8.dp))
                PreferencePillRow(
                    labels = listOf("0.75×", "1.0×", "1.25×", "1.5×", "2.0×"),
                    selectedIndex = speedOptions.indexOf(defaultSpeed).coerceAtLeast(0),
                    onSelect = { idx ->
                        val v = speedOptions[idx]
                        defaultSpeed = v
                        PlayerPrefs.setSpeed(ctx, v)
                    },
                )
            }
            RowDivider()
            SwitchRow("自动连播下一集", ProfileIcons.play, "当前剧集播完后自动切至下一集", autoNext) {
                autoNext = it
                PlayerPrefs.setAutoNext(ctx, it)
            }
            RowDivider()
            SwitchRow("播完连刷推荐", ProfileIcons.film, "追完最后一集后自动衔接推荐短剧", autoContinueNextDrama) {
                autoContinueNextDrama = it
                PlayerPrefs.setAutoContinueNextDrama(ctx, it)
            }
            RowDivider()
            SwitchRow("后台播放（熄屏听剧）", ProfileIcons.play, "切到后台或锁屏时保持音频继续播放", backgroundPlay) {
                backgroundPlay = it
                PlayerPrefs.setBackgroundPlay(ctx, it)
            }
            RowDivider()
            SwitchRow("去广告", ProfileIcons.adblock, "去掉 HLS 片源里插播的广告片段（adjump、异域名短片段、重复片段）", adStrip) {
                adStrip = it; com.iduanju.jiebudiao.core.hls.HLSAdFilter.enabled = it
                ia.settings.adStripEnabled = it
            }
            RowDivider()
            SwitchRow("预加载下一集", ProfileIcons.download, "播放时提前缓存下一集，可减少切集等待", prefetch) {
                prefetch = it; ia.settings.prefetchEnabled = it
            }
            RowDivider()
            SwitchRow("实验：MPV 播放器（杜比视界）", ProfileIcons.play, "默认关闭；开启后支持的片源改用 libmpv 播放，画质增强暂不可用", ia.settings.experimentalMpv) {
                ia.settings.updateExperimentalMpv(it)
            }
            RowDivider()
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("播放缓存上限", color = c.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Text("${cacheMB} MB", color = c.secondary, fontSize = 14.sp)
                }
                GlassSlider(cacheMB.toFloat(), { cacheMB = (it / 100f).roundToInt() * 100 }, valueRange = 100f..2000f, steps = 18,
                    onValueChangeFinished = { ia.settings.playbackCacheMB = cacheMB }, label = "播放缓存上限", valueText = { "${it.roundToInt()} MB" })
            }
        }
        Group("播放缓冲") {
            ResumeBufferSliderRow(
                title = "短剧恢复缓冲",
                subtitle = "短剧卡顿后重新起播所需的缓冲时长，越小恢复越快",
                kind = ResumeBufferKind.ShortDrama,
            )
            RowDivider()
            ResumeBufferSliderRow(
                title = "长视频恢复缓冲",
                subtitle = "长视频卡顿后重新起播所需的缓冲时长，越大越不易反复卡顿",
                kind = ResumeBufferKind.LongVideo,
            )
            RowDivider()
            ResumeBufferSliderRow(
                title = "直播恢复缓冲",
                subtitle = "直播卡顿后重新起播所需的缓冲时长，越小延迟越低",
                kind = ResumeBufferKind.Live,
            )
            RowDivider()
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("最大预缓冲", color = c.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Text(formatMaxPrebuffer(maxPrebufferMb), color = c.secondary, fontSize = 14.sp)
                }
                Text("预加载上限，越大越占内存与流量", color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
                GlassSlider(
                    maxPrebufferMb.toFloat(),
                    { maxPrebufferMb = 64 + ((it - 64f) / 16f).roundToInt() * 16 },
                    valueRange = 64f..512f,
                    steps = 27,
                    onValueChangeFinished = { PlaybackSettings.setMaxPrebufferMb(maxPrebufferMb) },
                    label = "最大预缓冲",
                    valueText = { formatMaxPrebuffer(it.roundToInt()) },
                )
            }
        }
    }
}

/**
 * 单条恢复缓冲滑杆（500..5000ms，步进 500）：初值读 `PlaybackSettings.resumeBufferMs(kind)`，
 * 拖动只更新本地吸附值，松手才经 `PlaybackSettings.setResumeBufferMs(kind, …)` 落盘。
 */
@Composable
private fun ResumeBufferSliderRow(title: String, subtitle: String, kind: ResumeBufferKind) {
    val c = IdjThemeColors
    var resumeBufferMs by remember(kind) { mutableIntStateOf(PlaybackSettings.resumeBufferMs(kind)) }
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = c.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text(formatResumeBuffer(resumeBufferMs), color = c.secondary, fontSize = 14.sp)
        }
        Text(subtitle, color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
        GlassSlider(
            resumeBufferMs.toFloat(),
            { resumeBufferMs = (it / 500f).roundToInt() * 500 },
            valueRange = 500f..5000f,
            steps = 8,
            onValueChangeFinished = { PlaybackSettings.setResumeBufferMs(kind, resumeBufferMs) },
            label = title,
            valueText = { formatResumeBuffer(it.roundToInt()) },
        )
    }
}
