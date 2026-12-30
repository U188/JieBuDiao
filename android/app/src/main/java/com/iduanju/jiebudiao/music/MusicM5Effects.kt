package com.iduanju.jiebudiao.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.GlassSlider
import com.iduanju.jiebudiao.ui.components.GlassSwitch
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class EffectsSheet { Bands, Presets, Preamp, Reset }

private fun db(value: Double) = if (value == 0.0) "0.0 dB" else String.format(Locale.ROOT, "%+.1f dB", value)
private fun frequency(index: Int): String {
    val hz = MusicFXSettings.freqs[index].toInt()
    return if (hz < 1000) "$hz Hz" else "${hz / 1000} kHz"
}

private class ManualTuning(val settings: MusicFXSettings, val reference: MusicFXPreset)

@Composable
internal fun M5Effects(list: LazyListState, padding: PaddingValues) {
    val player = IdjApp.instance.musicPlayer
    val store = player.fxStore
    val settings = store.settings
    val presets = MusicFXSettings.presets
    var reference by remember {
        mutableStateOf(presets.find { it.name == settings.preset }
            ?: MusicFXPreset(settings.preset, settings.bands, settings.bass, settings.vocal))
    }
    var manual by remember { mutableStateOf<ManualTuning?>(null) }
    var selected by rememberSaveable { mutableIntStateOf(5) }
    var sheet by rememberSaveable { mutableStateOf<EffectsSheet?>(null) }
    val close = { sheet = null }
    val rail = rememberLazyListState()
    val colors = IdjThemeColors
    val changed = reference.bands != settings.bands

    fun pick(preset: MusicFXPreset) {
        if (settings.preset == "自定义" || settings.bass != reference.bass || settings.vocal != reference.vocal) {
            manual = ManualTuning(settings, reference)
        }
        reference = preset
        store.pick(preset)
        close()
    }
    LaunchedEffect(settings.preset) {
        val index = presets.indexOfFirst { it.name == settings.preset }
        if (index >= 0 && rail.layoutInfo.visibleItemsInfo.none { it.index == index && it.offset >= 0 &&
                it.offset + it.size <= rail.layoutInfo.viewportEndOffset }) rail.scrollToItem(index)
    }
    M5List(list, padding) {
        item("curve") {
            M5Card(featured = true) {
                M5Heading(settings.preset) {
                    M5Note(if (settings.on) "已开启" else "已关闭")
                    GlassSwitch(settings.on, { store.update(settings.copy(on = it)) }, label = "音效开关")
                }
                EqualizerCurve(store, selected, reference.bands.takeIf { changed && settings.on }) { selected = it }
                M5Actions {
                    M5Action(frequency(selected)) { sheet = EffectsSheet.Bands }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val level = settings.bands[selected]
                        IconButton({ tune(store, selected, level - .5) }, enabled = level > -12) {
                            Icon(Icons.Outlined.Remove, "降低 0.5 dB", tint = if (level <= -12) colors.disabled else colors.accent)
                        }
                        Text(db(level), Modifier.weight(1f, fill = false), color = colors.text, style = MusicType.row)
                        IconButton({ tune(store, selected, level + .5) }, enabled = level < 12) {
                            Icon(Icons.Outlined.Add, "提高 0.5 dB", tint = if (level >= 12) colors.disabled else colors.accent)
                        }
                    }
                }
                if (changed) Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        if (settings.on) M5Note(if (reference.name == "自定义") "虚线 · 原曲线" else "虚线 · ${reference.name}")
                    }
                    M5Action("还原曲线") {
                        store.update(settings.copy(preset = reference.name, bands = reference.bands))
                    }
                }
            }
        }
        item("presets") {
            M5Heading("均衡器预设") { M5Action("全部 ${presets.size} 种") { sheet = EffectsSheet.Presets } }
            LazyRow(state = rail, modifier = Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(presets, key = { it.name }) { preset ->
                    val active = preset.name == settings.preset
                    val ink = if (active) colors.onAccent else colors.accent
                    Column(Modifier.width(96.dp).clip(RoundedCornerShape(15.dp))
                        .background(if (active) colors.accent else colors.surface)
                        .selectable(active, role = Role.RadioButton) { pick(preset) }.padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Canvas(Modifier.fillMaxWidth().height(32.dp)) {
                            drawPath(curve(preset.bands, size.width, size.height), ink, style = Stroke(2.dp.toPx()))
                        }
                        Text(preset.name, Modifier.padding(top = 6.dp), color = ink, style = MusicType.credit)
                    }
                }
            }
        }
        manual?.let { saved ->
            item("recall") {
                M5Action("找回手调") {
                    reference = saved.reference
                    store.update(settings.copy(preset = saved.settings.preset, bands = saved.settings.bands,
                        bass = saved.settings.bass, vocal = saved.settings.vocal))
                    manual = null
                }
            }
        }
        item("enhance") {
            M5Card {
                M5Heading("声音增强") { M5Action("重置音效") { sheet = EffectsSheet.Reset } }
                Gain("低音增强 · 80 Hz", settings.bass, 0f..12f) { store.update(settings.copy(bass = it)) }
                Gain("人声清晰 · 2.8 kHz", settings.vocal, 0f..8f) { store.update(settings.copy(vocal = it)) }
            }
        }
        item("protect") {
            M5Card {
                M5Heading("增益与保护") { M5Action("前级说明") { sheet = EffectsSheet.Preamp } }
                Gain("前级增益", settings.preamp, -12f..6f) { store.update(settings.copy(preamp = it)) }
                M5Toggle("自动预留余量", settings.autoHeadroom, "计算前级 ${db(settings.effectivePreamp)}") {
                    store.update(settings.copy(autoHeadroom = it))
                }
                M5Toggle("峰值限制器", settings.limiter, "限制峰值至 −0.3 dBFS") { store.update(settings.copy(limiter = it)) }
            }
        }
        item("device") {
            val report = player.currentTrack?.takeIf { player.hasActiveSession }?.let { rememberMusicM5Playback(player, it.id) }
            M5Heading("输出设备")
            Spacer(Modifier.height(12.dp))
            M5Note(when {
                report == null -> "暂无播放"
                report.loading -> "正在读取设备信息"
                report.failed -> "播放异常"
                report.device == null -> "暂无设备信息"
                else -> (if (report.playing) "正在使用" else "暂停前使用") + " · ${report.device.name} · ${report.device.route}"
            })
        }
    }
    when (sheet) {
        EffectsSheet.Presets -> GlassBottomSheet(close, title = "均衡器预设", scroll = true) {
            presets.forEach { preset -> M5Choice(preset.name, null, preset.name == settings.preset) { pick(preset) } }
        }
        EffectsSheet.Bands -> GlassBottomSheet(close, title = "选择频段", scroll = true) {
            settings.bands.forEachIndexed { index, gain ->
                M5Choice(frequency(index), db(gain), index == selected) { selected = index; close() }
            }
        }
        EffectsSheet.Preamp -> GlassBottomSheet(close, title = "前级增益", doneText = "关闭", scroll = true) {
            M5Note("手动 ${db(settings.preamp)} · 计算前级 ${db(settings.effectivePreamp)}")
            M5Note("开启自动预留后，增强频段时会按需降低前级，减少削波。")
        }
        EffectsSheet.Reset -> M5Confirm("重置音效？", "清除手调，恢复平直曲线，增强和前级归零，开启自动预留和峰值限制。音效开关不变。", "确认重置", close) {
            manual = null
            reference = presets.first()
            store.resetFlat()
        }
        null -> Unit
    }
}

@Composable
private fun Gain(title: String, value: Double, range: ClosedFloatingPointRange<Float>, set: (Double) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MusicType.row, color = IdjThemeColors.text)
        Text(db(value), style = IdjType.action, color = IdjThemeColors.accent)
    }
    GlassSlider(value.toFloat(), { set((it * 2).roundToInt() / 2.0) }, valueRange = range, label = title, valueText = { db(it.toDouble()) })
}

private fun tune(store: MusicFXStore, index: Int, gain: Double) {
    val next = (gain * 2).roundToInt().coerceIn(-24, 24) / 2.0
    val current = store.settings
    if (current.bands[index] != next) store.update(current.copy(on = true, preset = "自定义",
        bands = current.bands.toMutableList().apply { set(index, next) }))
}

private fun curve(bands: List<Double>, width: Float, height: Float) = Path().apply {
    val step = width / bands.size
    fun ordinate(index: Int) = height * (.5f - bands[index].toFloat() / 24f)
    moveTo(step / 2, ordinate(0))
    for (index in 1 until bands.size) {
        val middle = step * index
        cubicTo(middle, ordinate(index - 1), middle, ordinate(index), middle + step / 2, ordinate(index))
    }
}

@Composable
private fun EqualizerCurve(store: MusicFXStore, selected: Int, reference: List<Double>?, select: (Int) -> Unit) {
    val colors = IdjThemeColors
    val settings = store.settings
    val ink = if (settings.on) colors.accent else colors.tertiary
    val toned = homeSkin.musicToned
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.height(162.dp), verticalArrangement = Arrangement.SpaceBetween) {
            listOf("+12", "0", "−12", "Hz").forEach { Text(it, style = IdjType.dockLabel, color = colors.secondary) }
        }
        Column(Modifier.weight(1f)) {
            Canvas(Modifier.fillMaxWidth().height(146.dp).padding(vertical = 10.dp).pointerInput(store) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val bands = store.settings.bands
                    val index = (down.position.x / size.width * bands.size).toInt().coerceIn(bands.indices)
                    select(index)
                    down.consume()
                    var moving = false
                    drag(down.id) { change ->
                        change.consume()
                        val distance = down.position.y - change.position.y
                        if (abs(distance) > 3.dp.toPx()) moving = true
                        if (moving) tune(store, index, bands[index] + distance * 24 / size.height)
                    }
                }
            }) {
                val step = size.width / settings.bands.size
                val line = curve(settings.bands, size.width, size.height)
                if (toned) {
                    val band = step * (selected + .5f)
                    drawLine(colors.accent.copy(alpha = .1f), Offset(band, 0f), Offset(band, size.height), step * .8f)
                    if (settings.on) {
                        val area = Path().apply {
                            addPath(line)
                            lineTo(size.width - step / 2, size.height)
                            lineTo(step / 2, size.height)
                            close()
                        }
                        drawPath(area, Brush.verticalGradient(listOf(ink.copy(alpha = .24f), ink.copy(alpha = 0f))))
                    }
                }
                for (row in 0..4) {
                    val height = size.height * row / 4
                    drawLine(colors.hairline, Offset(0f, height), Offset(size.width, height), if (row == 2) 2.dp.toPx() else 1.dp.toPx())
                }
                if (reference != null) drawPath(curve(reference, size.width, size.height), colors.secondary,
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f))))
                drawPath(line, ink, style = Stroke(2.dp.toPx()))
                settings.bands.forEachIndexed { index, value ->
                    val center = Offset(step * (index + .5f), size.height * (.5f - value.toFloat() / 24))
                    if (index == selected) drawCircle(ink.copy(alpha = .16f), 12.dp.toPx(), center)
                    drawCircle(ink, 6.dp.toPx(), center)
                    if (index != selected) drawCircle(colors.surface, 3.5.dp.toPx(), center)
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val labels = MusicFXSettings.freqLabels
                val labelWidth = 28.dp * LocalDensity.current.fontScale
                val stride = when {
                    maxWidth < labelWidth * (labels.size / 2) -> 3
                    maxWidth < labelWidth * labels.size -> 2
                    else -> 1
                }
                Row(Modifier.fillMaxWidth()) {
                    labels.chunked(stride).forEachIndexed { group, entries ->
                        val first = group * stride
                        val active = selected in first until first + entries.size
                        Text(if (active) labels[selected] else entries.first(), Modifier.weight(1f),
                            color = if (active) ink else colors.secondary, style = IdjType.dockLabel,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                    }
                }
            }
        }
    }
}
