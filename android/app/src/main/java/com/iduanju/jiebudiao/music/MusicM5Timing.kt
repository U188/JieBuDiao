package com.iduanju.jiebudiao.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun M5Sleep(list: LazyListState, padding: PaddingValues) {
    val player = IdjApp.instance.musicPlayer
    val active = player.sleepPresetMinutes
    var minutes by rememberSaveable { mutableIntStateOf(active ?: 30) }
    LaunchedEffect(active) { if (active != null) minutes = active }
    var custom by rememberSaveable { mutableStateOf(false) }
    var started by rememberSaveable { mutableStateOf(active != null) }
    val ended = started && active == null && player.statusMessage == "睡眠定时已结束"
    fun choose(value: Int) {
        minutes = value
        if (active == null) started = false
    }
    M5List(list, padding) {
        item("horizon") {
            M5Card(featured = true) {
                val left = player.sleepRemainingSec
                val seconds = left ?: if (ended) 0 else minutes * 60
                val progress = when {
                    active != null -> 1f - seconds / (active * 60f)
                    ended -> 1f
                    else -> 0f
                }
                SleepHorizon(seconds, progress, when {
                    ended -> "定时已结束"
                    left == null -> "设置时长"
                    left <= 30 -> "正在淡出"
                    else -> "剩余时间"
                }, markProgress = homeSkin.musicToned && active != null)
            }
        }
        item("duration") {
            AudioSleepTimer(active, listOf(15, 30, 45, 60), minutes, ::choose,
                onCancel = {
                    started = false
                    player.setSleepTimer(null)
                }, onCustom = { custom = true }, onConfirm = {
                    started = true
                    player.setSleepTimer(minutes)
                })
        }
        item("fade") {
            M5Note("最后 30 秒淡出")
            if (!player.hasActiveSession) M5Note("暂无播放。开启定时不会自动播放音乐。")
        }
    }
    if (custom) {
        var draft by rememberSaveable { mutableIntStateOf(minutes) }
        GlassBottomSheet({ custom = false }, title = "自定义时长", doneText = "取消", scroll = true) {
            M5Note("1 至 120 分钟")
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                M5Action("−1", draft > 1) { draft-- }
                Text("$draft 分钟", Modifier.weight(1f), style = MusicType.section, textAlign = TextAlign.Center,
                    color = IdjThemeColors.text)
                M5Action("+1", draft < 120) { draft++ }
            }
            GlassSlider(draft.toFloat(), { draft = it.roundToInt() }, valueRange = 1f..120f, label = "定时分钟数")
            GlassButton("选用时长", Modifier.fillMaxWidth()) { choose(draft); custom = false }
        }
    }
}

@Composable
internal fun AudioSleepTimer(
    active: Int?, presets: List<Int>, minutes: Int?, onSelect: (Int) -> Unit, onCancel: () -> Unit,
    onCustom: (() -> Unit)? = null, onConfirm: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        M5Heading(if (active == null) "定时时长" else "重新设定") {
            if (onCustom != null) M5Action("自定义 · $minutes 分钟", action = onCustom)
        }
        M5Segments(presets, minutes, { "$it\n分钟" }, onSelect)
        if (active != null || onConfirm != null) {
            Row(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (active != null) GlassButton("关闭定时", Modifier.weight(1f), ButtonTone.Tinted, onClick = onCancel)
                if (onConfirm != null) GlassButton((if (active == null) "开启定时" else "重新计时") + " · $minutes 分钟",
                    Modifier.weight(1.6f), onClick = onConfirm)
            }
        }
    }
}

@Composable
internal fun SleepHorizon(seconds: Int, progress: Float, status: String, markProgress: Boolean = false) {
    val colors = IdjThemeColors
    val time = remember(seconds) {
        val target = Calendar.getInstance()
        val day = target.get(Calendar.DAY_OF_YEAR)
        target.add(Calendar.SECOND, seconds)
        val prefix = if (day == target.get(Calendar.DAY_OF_YEAR)) "预计" else "明天"
        String.format(Locale.ROOT, "%s %tR 暂停", prefix, target)
    }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val clockSize = with(LocalDensity.current) { minOf(44f, (maxWidth / 4).toSp().value).sp }
        Canvas(Modifier.matchParentSize()) {
            val path = Path().apply {
                moveTo(0f, size.height * .7f)
                quadraticTo(size.width / 2, -size.height * .55f, size.width, size.height * .7f)
            }
            drawPath(path, colors.accent.copy(alpha = .22f), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 10f))))
            if (markProgress) {
                val fraction = progress.coerceIn(0f, 1f)
                val marker = Offset(size.width * fraction, size.height * (.7f - 2.5f * fraction * (1f - fraction)))
                drawCircle(colors.accent.copy(alpha = .14f), 9.dp.toPx(), marker)
                drawCircle(colors.accent, 4.dp.toPx(), marker)
            }
            val wave = Path().apply {
                moveTo(0f, size.height * .54f)
                cubicTo(size.width * .34f, size.height * .59f, size.width * .42f, size.height, size.width, size.height * .58f)
                lineTo(size.width, size.height); lineTo(0f, size.height); close()
            }
            drawPath(wave, colors.accent.copy(alpha = .07f))
        }
        Column(Modifier.padding(top = 24.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.Bedtime, null, Modifier.size(26.dp), tint = colors.accent)
            Text(status, color = colors.accent, style = MusicType.row)
            Text(String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60), color = colors.text,
                fontSize = clockSize, lineHeight = clockSize * 1.2f, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp, maxLines = 1)
            M5Note(if (seconds > 0) time else "定时结束时已暂停音乐")
            Canvas(Modifier.fillMaxWidth(.85f).height(28.dp)) {
                val step = size.width / 40
                repeat(40) { index ->
                    val center = step * (index + .5f)
                    val top = size.height * (.25f + (index - 30).coerceAtLeast(0) * .07f)
                    drawLine(if (index < progress * 40) colors.accent else colors.accent.copy(alpha = .2f),
                        Offset(center, top), Offset(center, size.height), step * .46f, cap = StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
internal fun M5Resume(list: LazyListState, padding: PaddingValues) {
    val policy = AppAudioArbiter.resumePolicy
    M5List(list, padding) {
        item("policy") {
            M5Heading("恢复策略")
            Column(Modifier.selectableGroup().padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MusicResumePolicy.entries.forEach { option ->
                    val icon = when (option) {
                        MusicResumePolicy.SMART -> Icons.Outlined.Timer
                        MusicResumePolicy.ALWAYS -> Icons.Outlined.Replay
                        MusicResumePolicy.MANUAL -> Icons.Outlined.Pause
                    }
                    M5Choice(option.label, option.detail, option == policy, if (homeSkin.musicToned) icon else null) {
                        AppAudioArbiter.updatePolicy(option)
                    }
                }
                if (policy != MusicResumePolicy.MANUAL) M5Note("视频、听书或朗读结束后，只恢复中断前正在播放的音乐。应用退到后台或耳机断开时保持暂停。")
            }
        }
    }
}

@Composable
internal fun <Choice> M5Segments(options: List<Choice>, current: Choice?, label: (Choice) -> String, select: (Choice) -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().selectableGroup().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val active = option == current
            Text(label(option), Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                .background(if (active) colors.accent else colors.selectionFill)
                .selectable(active, role = Role.RadioButton) { select(option) }.heightIn(min = 48.dp).padding(vertical = 13.dp),
                style = IdjType.category, color = if (active) colors.onAccent else colors.accent, textAlign = TextAlign.Center)
        }
    }
}
