package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.components.pressWash
import com.iduanju.jiebudiao.ui.player.PlaybackSettings
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import java.util.Locale

private enum class PlaybackPicker { ResumeBuffer, MaxPrebuffer }

/** 整数秒不带小数（如「5 秒」），非整数带一位（如「2.5 秒」）。 */
internal fun formatResumeBuffer(ms: Int): String =
    if (ms % 1000 == 0) "${ms / 1000} 秒"
    else String.format(Locale.US, "%.1f 秒", ms / 1000f)

internal fun formatMaxPrebuffer(mb: Int): String = "$mb MB"

/**
 * 我的 → 播放设置：恢复缓冲与最大预缓冲两项单选，点选即写 [PlaybackSettings] 并关闭弹窗，
 * 当前值是 Compose state，行尾 trailing 随即刷新，播放器侧读同一门面即时生效。
 */
@Composable
fun PlaybackSettingsScreen(onBack: () -> Unit) {
    var picker by remember { mutableStateOf<PlaybackPicker?>(null) }

    SettingsPage("播放设置", onBack) {
        Group {
            LinkRow(
                "恢复缓冲",
                ProfileIcons.play,
                trailing = formatResumeBuffer(PlaybackSettings.resumeBufferMs),
                sub = "卡顿后重新起播所需的缓冲时长",
            ) { picker = PlaybackPicker.ResumeBuffer }
            RowDivider()
            LinkRow(
                "最大预缓冲",
                ProfileIcons.download,
                trailing = formatMaxPrebuffer(PlaybackSettings.maxPrebufferMb),
                sub = "预加载上限，越大越占内存与流量",
            ) { picker = PlaybackPicker.MaxPrebuffer }
        }
    }

    picker?.let { current ->
        GlassBottomSheet(
            onDismissRequest = { picker = null },
            title = if (current == PlaybackPicker.ResumeBuffer) "恢复缓冲" else "最大预缓冲",
        ) {
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                when (current) {
                    PlaybackPicker.ResumeBuffer -> PlaybackSettings.RESUME_OPTIONS_MS.forEachIndexed { i, ms ->
                        if (i > 0) Hairline()
                        PlaybackOptionRow(formatResumeBuffer(ms), selected = ms == PlaybackSettings.resumeBufferMs) {
                            PlaybackSettings.setResumeBufferMs(ms)
                            picker = null
                        }
                    }
                    PlaybackPicker.MaxPrebuffer -> PlaybackSettings.PREBUFFER_OPTIONS_MB.forEachIndexed { i, mb ->
                        if (i > 0) Hairline()
                        PlaybackOptionRow(formatMaxPrebuffer(mb), selected = mb == PlaybackSettings.maxPrebufferMb) {
                            PlaybackSettings.setMaxPrebufferMb(mb)
                            picker = null
                        }
                    }
                }
            }
        }
    }
}

/** 单选行（仿 PluginsWorkbenchComponents 的批量选择行）：当前值 CheckCircle 打勾，其余空心圆。 */
@Composable
private fun PlaybackOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = IdjThemeColors
    val src = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().pressWash(src)
            .selectable(selected, src, null, role = Role.RadioButton) { onClick() }
            .heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            null,
            tint = if (selected) c.accent else c.tertiary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            color = if (selected) c.accent else c.text,
            fontSize = 16.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
    }
}
