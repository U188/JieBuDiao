package com.iduanju.jiebudiao.ui.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.components.DS
import com.iduanju.jiebudiao.ui.components.glassPill
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.theme.IdjColors
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.LocalSkin
import kotlin.math.abs
import kotlin.math.roundToInt

/** Interactive Liquid Glass danmaku settings sheet rendered over live video + danmaku preview. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DanmakuSettingsSheet(
    pc: IdjColors,
    onDismiss: () -> Unit,
    onReset: (() -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val liquid = LocalSkin.current.liquidGlass

    val areaLevel = DanmakuPrefs.areaLevel
    val opacity = DanmakuPrefs.opacity
    val fontScale = DanmakuPrefs.fontScale
    val speedLevel = DanmakuPrefs.speedLevel
    val avoidSubtitle = DanmakuPrefs.avoidSubtitle
    val blockColor = DanmakuPrefs.blockColor
    val mergeDuplicates = DanmakuPrefs.mergeDuplicates
    val likesPriority = DanmakuPrefs.likesPriority
    val blockWords = DanmakuPrefs.blockWords

    var wordDraft by remember { mutableStateOf("") }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "弹幕设置",
            color = pc.text,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier
                .then(
                    if (liquid) Modifier.glassPill(RoundedCornerShape(50), selected = false, dark = pc.dark, accent = pc.accent)
                    else Modifier
                        .clip(RoundedCornerShape(50))
                        .background(pc.text.copy(alpha = 0.08f))
                        .border(0.8.dp, pc.text.copy(alpha = 0.14f), RoundedCornerShape(50)),
                )
                .pressClick(0.94f, label = "重置弹幕设置") {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    DanmakuPrefs.resetDefaults()
                    wordDraft = ""
                    onReset?.invoke()
                }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("重置", color = pc.text.copy(alpha = 0.88f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(pc.text.copy(alpha = 0.10f))
                .pressClick(0.92f, label = "关闭", onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Close, contentDescription = "关闭", tint = pc.text.copy(alpha = 0.78f), modifier = Modifier.size(16.dp))
        }
    }

    Spacer(Modifier.height(14.dp))

    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        DanmakuFilterChip("防挡字幕", avoidSubtitle, pc) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            DanmakuPrefs.avoidSubtitle = !avoidSubtitle
        }
        DanmakuFilterChip("合并重复", mergeDuplicates, pc) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            DanmakuPrefs.mergeDuplicates = !mergeDuplicates
        }
        DanmakuFilterChip("高赞优先", likesPriority, pc) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            DanmakuPrefs.likesPriority = !likesPriority
        }
        DanmakuFilterChip("屏蔽彩色", blockColor, pc) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            DanmakuPrefs.blockColor = !blockColor
        }
    }

    Spacer(Modifier.height(16.dp))

    DanmakuSliderHeader("显示区域", DanmakuPrefs.areaLabel, pc.accent)
    Spacer(Modifier.height(8.dp))
    DanmakuStepBar(
        labels = DanmakuPrefs.AREA_STEPS,
        selected = areaLevel,
        pc = pc,
        onSelect = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            DanmakuPrefs.areaLevel = it
        },
    )

    Spacer(Modifier.height(14.dp))

    DanmakuSliderHeader("不透明度", "${(opacity * 100f).roundToInt()}%", pc.accent)
    Spacer(Modifier.height(6.dp))
    DanmakuContinuousSlider(
        value = opacity,
        valueRange = 0.20f..1.0f,
        accent = pc.accent,
        onValueChange = DanmakuPrefs::previewOpacity,
        onValueChangeFinished = DanmakuPrefs::saveOpacity,
    )

    Spacer(Modifier.height(12.dp))

    DanmakuSliderHeader("弹幕字号", "${(fontScale * 100f).roundToInt()}% · ${DanmakuPrefs.fontSp.roundToInt()}sp", pc.accent)
    Spacer(Modifier.height(6.dp))
    DanmakuContinuousSlider(
        value = fontScale,
        valueRange = DanmakuPrefs.MIN_FONT_SCALE..DanmakuPrefs.MAX_FONT_SCALE,
        accent = pc.accent,
        onValueChange = DanmakuPrefs::previewFontScale,
        onValueChangeFinished = DanmakuPrefs::saveFontScale,
    )
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DanmakuPrefs.FONT_PRESETS.forEach { (label, presetScale) ->
            val on = abs(fontScale - presetScale) < 0.05f
            Box(
                Modifier
                    .weight(1f)
                    .height(30.dp)
                    .then(
                        if (liquid) Modifier.glassPill(RoundedCornerShape(9.dp), selected = on, dark = pc.dark, accent = pc.accent)
                        else Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (on) pc.selectionFill else pc.text.copy(alpha = 0.08f))
                            .border(0.8.dp, if (on) pc.accent.copy(alpha = 0.55f) else pc.text.copy(alpha = 0.10f), RoundedCornerShape(9.dp)),
                    )
                    .pressClick(0.95f, label = label) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        DanmakuPrefs.fontScale = presetScale
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (on) pc.accent else pc.text.copy(alpha = 0.84f),
                    fontSize = 11.5.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }

    Spacer(Modifier.height(12.dp))

    DanmakuSliderHeader("弹幕速度", "${DanmakuPrefs.speedLabel} · ${DanmakuPrefs.speedDurationLabel}", pc.accent)
    Spacer(Modifier.height(8.dp))
    DanmakuStepBar(
        labels = DanmakuPrefs.SPEED_LABELS,
        selected = speedLevel,
        pc = pc,
        onSelect = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            DanmakuPrefs.speedLevel = it
        },
    )

    Spacer(Modifier.height(16.dp))

    DanmakuSliderHeader(
        "弹幕屏蔽词",
        if (blockWords.isEmpty()) "未添加" else "${blockWords.size} 个",
        if (blockWords.isEmpty()) pc.text.copy(alpha = 0.45f) else pc.accent,
    )
    Spacer(Modifier.height(8.dp))

    fun submitWord() {
        if (DanmakuPrefs.addBlockWord(wordDraft)) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            wordDraft = ""
            keyboard?.hide()
        }
    }

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .weight(1f)
                .height(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(pc.text.copy(alpha = 0.08f))
                .border(0.8.dp, pc.text.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (wordDraft.isEmpty()) {
                Text(
                    "输入屏蔽关键词…",
                    color = pc.text.copy(alpha = 0.40f),
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = wordDraft,
                onValueChange = { wordDraft = it },
                singleLine = true,
                textStyle = TextStyle(color = pc.text, fontSize = 13.sp),
                cursorBrush = SolidColor(pc.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submitWord() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        val canAdd = wordDraft.trim().isNotEmpty()
        Box(
            Modifier
                .height(38.dp)
                .then(
                    if (liquid) Modifier.glassPill(RoundedCornerShape(12.dp), selected = canAdd, dark = pc.dark, accent = pc.accent)
                    else Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (canAdd) pc.selectionFill else pc.text.copy(alpha = 0.06f))
                        .border(0.8.dp, if (canAdd) pc.accent.copy(alpha = 0.55f) else pc.text.copy(alpha = 0.10f), RoundedCornerShape(12.dp)),
                )
                .pressClick(0.95f, enabled = canAdd, label = "添加屏蔽词") { submitWord() }
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "添加",
                color = if (canAdd) pc.accent else pc.text.copy(alpha = 0.35f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }

    if (blockWords.isEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(
            "添加后将自动过滤包含该词的弹幕（不区分大小写）",
            color = pc.text.copy(alpha = 0.42f),
            fontSize = 11.sp,
        )
    } else {
        Spacer(Modifier.height(10.dp))
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            blockWords.forEach { word ->
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(pc.text.copy(alpha = 0.10f))
                        .border(0.8.dp, pc.text.copy(alpha = 0.14f), RoundedCornerShape(50))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            DanmakuPrefs.removeBlockWord(word)
                        }
                        .padding(start = 11.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        word,
                        color = pc.text.copy(alpha = 0.90f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 180.dp),
                    )
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "移除 $word",
                        tint = pc.text.copy(alpha = 0.58f),
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DanmakuSliderHeader(title: String, valueText: String, valueColor: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            color = IdjThemeColors.text.copy(alpha = 0.72f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Text(
            valueText,
            color = valueColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun DanmakuStepBar(
    labels: List<String>,
    selected: Int,
    pc: IdjColors,
    onSelect: (Int) -> Unit,
) {
    val liquid = LocalSkin.current.liquidGlass
    val rows = remember(labels) {
        if (labels.size <= 5) listOf(labels.indices.toList())
        else {
            val split = (labels.size + 1) / 2
            listOf((0 until split).toList(), (split until labels.size).toList())
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { rowIndices ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rowIndices.forEach { idx ->
                    val title = labels[idx]
                    val on = idx == selected
                    Box(
                        Modifier
                            .weight(1f)
                            .height(34.dp)
                            .then(
                                if (liquid) Modifier.glassPill(RoundedCornerShape(10.dp), selected = on, dark = pc.dark, accent = pc.accent)
                                else Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (on) pc.selectionFill else pc.text.copy(alpha = 0.08f))
                                    .border(0.8.dp, if (on) pc.accent.copy(alpha = 0.55f) else pc.text.copy(alpha = 0.10f), RoundedCornerShape(10.dp)),
                            )
                            .pressClick(0.95f, label = title) { if (!on) onSelect(idx) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            title,
                            color = if (on) pc.accent else pc.text.copy(alpha = 0.84f),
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

@Composable
private fun DanmakuContinuousSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.001f)
    var dragging by remember { mutableStateOf(false) }
    val currentOnChange by rememberUpdatedState(onValueChange)
    val finish by rememberUpdatedState(onValueChangeFinished)
    fun finishDrag() {
        if (dragging) {
            dragging = false
            finish()
        }
    }
    DisposableEffect(Unit) { onDispose { finishDrag() } }
    val frac = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val trackH by animateDpAsState(if (dragging) 8.dp else 5.dp, DS.press(), label = "dmTrack")
    val knobSize by animateDpAsState(if (dragging) 20.dp else 15.dp, DS.press(), label = "dmKnob")

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(valueRange) {
                detectTapGestures { offset ->
                    val f = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    currentOnChange(valueRange.start + f * span)
                    finish()
                }
            }
            .pointerInput(valueRange) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        val f = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        currentOnChange(valueRange.start + f * span)
                    },
                    onDragEnd = ::finishDrag,
                    onDragCancel = ::finishDrag,
                ) { change, _ ->
                    change.consume()
                    val f = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    currentOnChange(valueRange.start + f * span)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val w = maxWidth
        Box(Modifier.fillMaxWidth().height(trackH).clip(RoundedCornerShape(50)).background(IdjThemeColors.text.copy(alpha = 0.18f)))
        Box(Modifier.width(w * frac).height(trackH).clip(RoundedCornerShape(50)).background(accent))
        if (dragging) {
            Box(
                Modifier
                    .offset(x = (w * frac) - knobSize)
                    .size(knobSize * 2)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.22f)),
            )
        }
        Box(
            Modifier
                .offset(x = (w * frac) - knobSize / 2)
                .size(knobSize)
                .shadow(3.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

@Composable
private fun DanmakuFilterChip(label: String, selected: Boolean, pc: IdjColors, onClick: () -> Unit) {
    val liquid = LocalSkin.current.liquidGlass
    Row(
        Modifier
            .then(
                if (liquid) Modifier.glassPill(RoundedCornerShape(50), selected = selected, dark = pc.dark, accent = pc.accent)
                else Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) pc.selectionFill else pc.text.copy(alpha = 0.08f))
                    .border(0.8.dp, if (selected) pc.accent.copy(alpha = 0.55f) else pc.text.copy(alpha = 0.12f), RoundedCornerShape(50)),
            )
            .pressClick(0.95f, label = label, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = pc.accent,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            label,
            color = if (selected) pc.accent else pc.text.copy(alpha = 0.84f),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}
