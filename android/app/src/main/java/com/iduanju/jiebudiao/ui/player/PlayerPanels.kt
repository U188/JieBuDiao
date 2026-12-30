@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.iduanju.jiebudiao.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.hongguo.HGStream
import com.iduanju.jiebudiao.core.hongguo.HGStreamKind
import com.iduanju.jiebudiao.ui.components.DS
import com.iduanju.jiebudiao.ui.components.EpisodeCell
import com.iduanju.jiebudiao.ui.components.EpisodeNames
import com.iduanju.jiebudiao.ui.components.GlassStyle
import com.iduanju.jiebudiao.ui.components.GlassStylePref
import com.iduanju.jiebudiao.ui.components.Motion
import com.iduanju.jiebudiao.ui.components.OptionChip
import com.iduanju.jiebudiao.ui.components.glassSurface
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.detail.EpisodeGroups
import com.iduanju.jiebudiao.ui.theme.mediaColors
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.IntOffset
import com.iduanju.jiebudiao.ui.components.GlassBackdropState
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion

@Composable
internal fun BoxScope.PanelHost(
    session: PlayerSession, ui: PlayerUi, enhance: EnhanceState, nextDrama: NextDramaController, dims: PlayerDimens, inPip: Boolean, backdrop: GlassBackdropState?,
    onSwitchSeries: (String) -> Unit, onCopyTitle: () -> Unit,
) {
    val reduceMotion = LocalReduceMotion.current
    val open = ui.panel
    val last = remember { arrayOfNulls<PlayerPanel>(1) }
    if (open != null) last[0] = open
    val shown = last[0]
    val metrics = dims.metrics
    val danmaku = shown == PlayerPanel.Danmaku
    val shuttle = session.shuttle
    val colors = IdjThemeColors
    val centered = !shuttle && dims.tablet && !danmaku
    val side = (shuttle || danmaku) && dims.landscape
    if (!inPip && open != null) Box(Modifier.fillMaxSize()
        .background(if (shuttle) Color(0x47031523) else if (dims.tablet && open != PlayerPanel.Danmaku) Color.Black.copy(0.30f) else Color.Transparent)
        .pointerInput(Unit) { detectTapGestures { ui.panel = null } })
    AnimatedVisibility(
        !inPip && open != null,
        when {
            shuttle && side -> Modifier.align(Alignment.CenterEnd).navigationBarsPadding().displayCutoutPadding().imePadding().padding(10.dp)
            shuttle -> Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(12.dp)
            centered -> Modifier.align(Alignment.Center).navigationBarsPadding().padding(24.dp)
            side -> Modifier.align(Alignment.CenterEnd).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp)
            else -> Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(horizontal = 12.dp)
                .padding(bottom = if (dims.landscape || danmaku) 16.dp else 78.dp)
        },
        enter = when { centered -> Motion.modalEnter(reduceMotion); side -> Motion.sideEnter(reduceMotion); else -> Motion.riseEnter(reduceMotion) },
        exit = when { centered -> Motion.modalExit(reduceMotion); side -> Motion.sideExit(reduceMotion); else -> Motion.riseExit(reduceMotion) },
    ) {
        val liquid = GlassStylePref.style == GlassStyle.LIQUID
        val maxW = when { shuttle && side -> (metrics.widthDp * .48f).coerceIn(304f, 380f).dp; shuttle -> 480.dp; centered -> 540.dp; side -> if (dims.tablet) 380.dp else 340.dp; else -> 520.dp }
        val maxH = when { shuttle && side -> metrics.heightDp * .95f; shuttle -> minOf(630f, metrics.heightDp * .76f); centered -> metrics.heightDp * 0.80f; side -> metrics.heightDp * 0.86f; danmaku -> metrics.heightDp * 0.48f; else -> metrics.heightDp * 0.74f }
        val surface = if (shuttle) Modifier.clip(RoundedCornerShape(26.dp)).background(colors.bg) else
            Modifier.glassSurface(RoundedCornerShape(if (centered || danmaku) 28.dp else 24.dp), backdrop = backdrop, dark = true, base = Color(0xFF1C1E24), shadowRadius = 20.dp,
                fallbackAlpha = if (danmaku) (if (liquid) 0.44f else 0.72f) else (if (liquid) 0.52f else 0.92f),
                activeOverlay = if (liquid) Color.Black.copy(alpha = if (danmaku) 0.28f else 0.40f) else Color.Black.copy(alpha = 0.10f))
        // Grids and channel lists scroll themselves; everything else scrolls as one column.
        Column(
            Modifier.widthIn(max = maxW).fillMaxWidth().heightIn(max = maxH.dp)
                .then(surface)
                .pointerInput(Unit) { detectTapGestures { } }
                .semantics { paneTitle = panelName(shown) }
                .padding(horizontal = if (centered) 20.dp else 14.dp, vertical = if (shuttle) 10.dp else 16.dp),
        ) {
            if (shuttle && !danmaku && shown != PlayerPanel.Episodes) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (ui.panelParent != null) CircleBtn(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上一级", tint = colors.text, plain = true) { ui.backPanel() }
                    Text(panelName(shown), Modifier.weight(1f).semantics { heading() }, color = colors.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    CircleBtn(Icons.Filled.Close, "关闭", tint = colors.text, plain = true) { ui.panel = null }
                }
            }
            AnimatedContent(
                targetState = shown,
                transitionSpec = {
                    (Motion.incomingFade(Motion.MENU_DRAWER, reduceMotion) togetherWith
                        Motion.outgoingFade(Motion.MENU_DRAWER, reduceMotion))
                        .using(if (reduceMotion) null else SizeTransform(clip = false))
                },
                label = "playerPanelSwitch",
            ) { activePanel ->
                val scrollable = activePanel != PlayerPanel.Episodes &&
                    activePanel != PlayerPanel.Channels && activePanel != PlayerPanel.Guide
                Column((if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier).fillMaxWidth()) {
                    when (activePanel) {
                        PlayerPanel.Episodes -> EpisodesPanel(session, onPick = { session.select(it); ui.panel = null }, onSeason = { ui.panel = null; onSwitchSeries(it) }, onClose = { ui.panel = null })
                        PlayerPanel.Speed -> SpeedPanel(session) { ui.panel = null }
                        PlayerPanel.Quality -> QualityPanel(session) { ui.panel = null }
                        PlayerPanel.Tracks -> TracksPanel(session)
                        PlayerPanel.More -> MorePanel(session, ui, enhance, nextDrama, onCopyTitle)
                        PlayerPanel.Danmaku -> {
                            DanmakuSettingsSheet(pc = colors, onDismiss = { ui.panel = null }, onReset = { session.hint = "弹幕设置已重置" })
                            if (shuttle) SettingSwitch("显示弹幕", ui.danmaku, ui::applyDanmaku)
                        }
                        PlayerPanel.Gestures -> {
                            PanelLabel("精细找帧")
                            Text("拖动弧尺后上移手指，左右移动的灵敏度降至 1/5，松手跳转。", color = colors.text)
                            PanelLabel("画面手势")
                            Text("单击显隐控件，双击中间播放或暂停，双击两侧快退或快进 10 秒。横滑调整进度。", color = colors.text)
                            PanelLabel("上下滑动")
                            Text("中间切集，左侧调亮度，右侧调音量。", color = colors.text)
                            PanelLabel("长按速看")
                            Text("长按进入 2×，左右微调，上滑锁定。点顶部倍速条恢复。", color = colors.text)
                        }
                        PlayerPanel.Channels -> ChannelList(session, Modifier.fillMaxWidth().weight(1f, fill = false)) { session.select(it) }
                        PlayerPanel.Guide -> GuidePanel(session, Modifier.fillMaxWidth().weight(1f, fill = false)) { ui.panel = null }
                        null -> Unit
                    }
                }
            }
        }
    }
}

private fun panelName(p: PlayerPanel?): String = when (p) {
    PlayerPanel.Episodes -> "选集"; PlayerPanel.Speed -> "播放倍速"; PlayerPanel.Quality -> "画质与线路"; PlayerPanel.Tracks -> "音轨与字幕"; PlayerPanel.Gestures -> "手势说明"
    PlayerPanel.More -> "播放设置"; PlayerPanel.Danmaku -> "弹幕设置"; PlayerPanel.Channels -> "频道"; PlayerPanel.Guide -> "节目单"; null -> ""
}

@Composable
internal fun PanelTitle(title: String, trailing: String?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(title, color = IdjThemeColors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).semantics { heading() })
        trailing?.let { Text(it, color = IdjThemeColors.text.copy(0.6f), fontSize = 12.sp) }
    }
}

@Composable
private fun PanelLabel(text: String) =
    Text(text, color = IdjThemeColors.text.copy(0.55f), fontSize = 12.sp, modifier = Modifier.padding(start = 2.dp, top = 14.dp, bottom = 8.dp))

/** spec `.prow`: 46 dp, value right-aligned; current row accent-soft with accent text and ✓. */
@Composable
internal fun PanelRow(title: String, detail: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val pc = IdjThemeColors
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(12.dp)).background(if (on) pc.accentSoft else Color.Transparent)
        .pressClick(0.98f, enabled = enabled, onClick = onClick).semantics { selected = on }.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = if (on) pc.accent else IdjThemeColors.text, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (detail.isNotEmpty()) Text(detail, color = if (on) pc.accent.copy(0.8f) else IdjThemeColors.text.copy(0.55f), fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 10.dp))
        if (on) { Spacer(Modifier.width(10.dp)); Icon(Icons.Filled.Check, null, tint = pc.accent, modifier = Modifier.size(18.dp)) }
    }
}

// ── 选集 ────────────────────────────────────────────────────────────────────────────────────────────────

/** 季 chips → 线路 → 30-episode groups → grid; 正序 / 倒序. Titles that are more than numbers get text cells. */
@Composable
internal fun ColumnScope.EpisodesPanel(session: PlayerSession, onPick: (Int) -> Unit, onSeason: (String) -> Unit, onClose: (() -> Unit)? = null) {
    val colors = IdjThemeColors
    val d = session.detail ?: return
    val eps = session.episodes
    val total = eps.size
    val current = session.epIndex
    var reversed by remember(session.seriesId) { mutableStateOf(false) }
    val textual = remember(eps) { !session.seriesId.all { it.isDigit() } && EpisodeNames.textual(eps) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (session.queued) "章节" else "选集", color = IdjThemeColors.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        Text(
            if (textual || session.queued) "共 $total 集".let { if (session.queued) "共 $total 章" else it }
            else "共 ${maxOf(total, if (d.lines.size > 1) 0 else d.totalEps)} 集 · 更新至 ${eps.lastOrNull()?.ep ?: total} 集",
            color = IdjThemeColors.text.copy(0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 10.dp),
        )
        if (total > 1) Row(Modifier.clip(RoundedCornerShape(10.dp)).pressClick(label = if (reversed) "切换为正序" else "切换为倒序") { reversed = !reversed }.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.SwapVert, null, Modifier.size(16.dp), tint = IdjThemeColors.text.copy(0.72f))
            Text(if (reversed) "倒序" else "正序", color = IdjThemeColors.text.copy(0.72f), fontSize = 12.sp, modifier = Modifier.padding(start = 3.dp))
        }
        if (session.shuttle && onClose != null) CircleBtn(Icons.Filled.Close, "关闭", tint = colors.text, plain = true, onClick = onClose)
    }
    val seasons = remember(d.relatedSeries) {
        d.relatedSeries.map { it to com.iduanju.jiebudiao.core.hongguo.SeasonParser.seasonNo(it.title) }.distinctBy { it.second }.sortedByDescending { it.second }
    }
    if (seasons.size > 1) ChipScroller(Modifier.padding(top = 12.dp)) {
        seasons.forEach { (s, n) -> OptionChip("第 $n 季", s.seriesId == d.seriesId, onMedia = session.queued) { if (s.seriesId != d.seriesId) onSeason(s.seriesId) } }
    }
    if (session.multiLine) ChipScroller(Modifier.padding(top = 12.dp)) {
        session.lines.forEachIndexed { i, l -> if (l.episodes.isNotEmpty()) OptionChip(l.name.ifBlank { "线路 ${i + 1}" }, i == session.currentLineIndex, onMedia = session.queued, minHeight = 30.dp) { session.selectLine(i) } }
    }
    val ranges = remember(total) { EpisodeGroups.ranges(total) }
    var group by remember(eps) { mutableIntStateOf(ranges.indexOfFirst { current in it }.coerceAtLeast(0)) }
    if (ranges.size > 1) ChipScroller(Modifier.padding(top = 10.dp)) {
        (if (reversed) ranges.indices.reversed() else ranges.indices).forEach { r -> OptionChip(EpisodeGroups.label(ranges[r], eps), r == group, onMedia = session.queued, minHeight = 28.dp) { group = r } }
    }
    val reduceMotion = LocalReduceMotion.current
    val cells = remember(eps, group, reversed) { ranges.getOrNull(group)?.toList().orEmpty().let { if (reversed) it.reversed() else it } }
    AnimatedContent(
        cells,
        Modifier.weight(1f, fill = false),
        label = "eps",
        transitionSpec = {
            if (reduceMotion) fadeIn(tween(Motion.REDUCED_FADE)) togetherWith fadeOut(tween(Motion.REDUCED_FADE))
            else fadeIn(DS.select()) togetherWith fadeOut(DS.select())
        },
    ) { list ->
        val grid = rememberLazyGridState(initialFirstVisibleItemIndex = list.indexOf(current).coerceAtLeast(0))
        val columns = when { textual -> GridCells.Adaptive(96.dp); session.shuttle -> GridCells.Fixed(6); else -> GridCells.Adaptive(52.dp) }
        LazyVerticalGrid(columns, Modifier.fillMaxWidth().padding(top = 12.dp), state = grid,
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it }) { i ->
                val ep = eps.getOrNull(i) ?: return@items
                val cell = Modifier.fillMaxWidth().animateItem(
                    placementSpec = if (reduceMotion) null else tween<IntOffset>(Motion.MENU_DRAWER, easing = Motion.ContinuityEase),
                )
                if (session.shuttle && !textual) {
                    val playing = i == current
                    Box(cell.height(40.dp).clip(RoundedCornerShape(12.dp)).background(if (playing) colors.accent else colors.surface)
                        .pressClick(.94f, label = EpisodeNames.full(ep)) { onPick(i) }.semantics { selected = playing },
                        contentAlignment = Alignment.Center) {
                        Text(EpisodeNames.cell(ep, false).padStart(2, '0'), color = if (playing) colors.onAccent else colors.text,
                            fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
                        if (playing) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp).size(14.dp, 2.dp).background(colors.onAccent, CircleShape))
                    }
                } else EpisodeCell(EpisodeNames.cell(ep, textual), i == current, cell, textual, colors, label = EpisodeNames.full(ep)) { onPick(i) }
            }
        }
    }
}

@Composable
private fun ChipScroller(modifier: Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

// ── 倍速 / 画质 / 音轨字幕 ────────────────────────────────────────────────────────────────────────────────

/** Rewritten precision speed panel (matches iOS SpeedPopover): live readout + −/calibrated slider/+ + one-row presets. */
@Composable
private fun SpeedPanel(session: PlayerSession, close: () -> Unit) {
    val pc = mediaColors
    val haptics = com.iduanju.jiebudiao.ui.components.rememberHaptics()
    val allSteps = remember { listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f) }
    if (session.shuttle) {
        ShuttleSpeed(session, allSteps)
        return
    }
    val presets = remember { listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f) }
    val current = if (session.holdLocked) session.holdSpeed else session.speed
    val currentIndex = remember(current) { allSteps.indices.minByOrNull { kotlin.math.abs(allSteps[it] - current) } ?: 2 }
    val isNormal = kotlin.math.abs(current - 1.0f) < 0.01f

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("倍速播放", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        Text(
            speedText(current),
            color = if (isNormal) Color.White else pc.accent,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontFeatureSettings = "tnum"),
        )
        Spacer(Modifier.weight(1f))
        if (!isNormal) {
            Box(
                Modifier.height(28.dp).clip(CircleShape).background(pc.accentSoft)
                    .pressClick(0.95f, label = "恢复原速") { haptics.tick(); session.applySpeed(1.0f) }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("恢复原速", color = pc.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(0.10f))
                .pressClick(0.92f, label = "关闭") { close() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Close, null, tint = Color.White.copy(0.78f), modifier = Modifier.size(14.dp))
        }
    }

    Spacer(Modifier.height(14.dp))

    // Precision − / calibrated tick bar / +
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val canDec = currentIndex > 0
        val canInc = currentIndex < allSteps.lastIndex
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(0.10f))
                .graphicsLayer { alpha = if (canDec) 1f else 0.3f }
                .pressClick(0.92f, enabled = canDec, label = "减速") {
                    haptics.tick()
                    session.applySpeed(allSteps[(currentIndex - 1).coerceAtLeast(0)])
                },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Remove, null, tint = Color.White, modifier = Modifier.size(16.dp)) }

        val frac = currentIndex.toFloat() / (allSteps.size - 1).coerceAtLeast(1)
        val latestCurrent by rememberUpdatedState(current)
        androidx.compose.foundation.Canvas(
            Modifier.weight(1f).height(34.dp)
                .pointerInput(allSteps) {
                    detectTapGestures { o ->
                        val ratio = ((o.x - 10.dp.toPx()) / (size.width - 20.dp.toPx()).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val idx = Math.round(ratio * (allSteps.size - 1)).coerceIn(0, allSteps.lastIndex)
                        val next = allSteps[idx]
                        if (kotlin.math.abs(next - latestCurrent) >= 0.01f) { haptics.tick(); session.applySpeed(next) }
                    }
                }
                .pointerInput(allSteps) {
                    detectHorizontalDragGestures { ch, _ ->
                        ch.consume()
                        val ratio = ((ch.position.x - 10.dp.toPx()) / (size.width - 20.dp.toPx()).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val idx = Math.round(ratio * (allSteps.size - 1)).coerceIn(0, allSteps.lastIndex)
                        val next = allSteps[idx]
                        if (kotlin.math.abs(next - latestCurrent) >= 0.01f) { haptics.tick(); session.applySpeed(next) }
                    }
                },
        ) {
            val pad = 10.dp.toPx()
            val innerW = (size.width - pad * 2f).coerceAtLeast(1f)
            val cy = size.height / 2f
            val h = 5.dp.toPx()
            val r = androidx.compose.ui.geometry.CornerRadius(h / 2f, h / 2f)
            drawRoundRect(Color.White.copy(0.16f), androidx.compose.ui.geometry.Offset(pad, cy - h / 2f), androidx.compose.ui.geometry.Size(innerW, h), r)
            drawRoundRect(pc.accent, androidx.compose.ui.geometry.Offset(pad, cy - h / 2f), androidx.compose.ui.geometry.Size(maxOf(h, innerW * frac), h), r)
            allSteps.forEachIndexed { i, step ->
                val x = pad + innerW * (i.toFloat() / (allSteps.size - 1))
                val isOne = kotlin.math.abs(step - 1.0f) < 0.01f
                drawCircle(
                    color = if (i <= currentIndex) Color.White else Color.White.copy(if (isOne) 0.55f else 0.25f),
                    radius = if (isOne) 2.6.dp.toPx() else 1.8.dp.toPx(),
                    center = androidx.compose.ui.geometry.Offset(x, cy),
                )
            }
            val thumbX = pad + innerW * frac
            drawCircle(Color.Black.copy(0.32f), 10.dp.toPx(), androidx.compose.ui.geometry.Offset(thumbX, cy + 1.dp.toPx()))
            drawCircle(Color.White, 9.dp.toPx(), androidx.compose.ui.geometry.Offset(thumbX, cy))
        }

        Box(
            Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(0.10f))
                .graphicsLayer { alpha = if (canInc) 1f else 0.3f }
                .pressClick(0.92f, enabled = canInc, label = "加速") {
                    haptics.tick()
                    session.applySpeed(allSteps[(currentIndex + 1).coerceAtMost(allSteps.lastIndex)])
                },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
    }

    Spacer(Modifier.height(14.dp))

    // One-row quick preset capsules
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        presets.forEach { r ->
            val on = kotlin.math.abs(r - current) < 0.01f
            Box(
                Modifier.weight(1f).height(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (on) pc.accent else Color.White.copy(0.08f))
                    .pressClick(0.94f, label = speedText(r)) { haptics.tick(); session.applySpeed(r) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    speedText(r),
                    color = if (on) pc.onAccent else Color.White.copy(0.88f),
                    fontSize = 12.5.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    Text("长按画面任意处即刻 2× 速看，左右滑动微调 · 上滑锁定", color = Color.White.copy(0.48f), fontSize = 11.sp)
}

/** 线路 (when the title has several) · 画质 · 播放源. Live: the channel's sources. */
@Composable
private fun QualityPanel(session: PlayerSession, close: () -> Unit) {
    LaunchedEffect(session.episode?.vid) { session.ensureStreams() }
    if (session.multiLine) {
        PanelTitle("线路", "切换后保持集数与进度")
        Spacer(Modifier.height(8.dp))
        session.lines.forEachIndexed { i, l ->
            val ok = session.epIndex in l.episodes.indices
            PanelRow(l.name.ifBlank { "线路 ${i + 1}" }, if (ok) "${l.episodes.size} 集" else if (l.episodes.isEmpty()) "无可用集" else "仅 ${l.episodes.size} 集", i == session.currentLineIndex, l.episodes.isNotEmpty()) { session.selectLine(i); close() }
        }
        PanelLabel("画质")
    } else if (!session.shuttle) PanelTitle(if (session.channelList) "线路" else "画质", null)
    if (!session.multiLine) Spacer(Modifier.height(8.dp))
    val streams = session.streams
    if (streams.isEmpty()) {
        val q = session.quality ?: session.tags.res ?: "自动"
        PanelRow(q, session.player.videoFormat?.takeIf { it.width > 0 }?.let { "${it.width}×${it.height}" } ?: "", true) { close() }
    } else streams.forEach { s ->
        val on = s.streamId == session.stream?.streamId
        PanelRow(if (session.channelList) session.liveLineName(s) else s.quality?.ifBlank { null } ?: "自动", streamDetail(s, if (on) session else null), on) { session.selectStream(s); close() }
    }
    session.detail?.source?.takeIf { it.isNotBlank() }?.let {
        PanelLabel("播放源")
        PanelRow(it, "当前", true) { close() }
    }
}

private fun streamDetail(s: HGStream, playing: PlayerSession?): String {
    val f = playing?.player?.videoFormat
    return listOfNotNull(
        when {
            s.width > 0 && s.height > 0 -> "${s.width}×${s.height}"
            f != null && f.width > 0 -> "${f.width}×${f.height}"
            s.codec.isNotEmpty() -> if (s.codec.equals("h264", true)) "H.264" else s.codec
            else -> null
        },
        if (s.bitrate > 0) "%.1fMbps".format(s.bitrate / 1_000_000.0) else null,
        if (s.width == 0 && s.codec.isEmpty() && f == null) (if (s.kind == HGStreamKind.hls) "HLS" else null) else null,
    ).joinToString(" · ")
}

@Composable
private fun TracksPanel(session: PlayerSession) {
    if (!session.shuttle) PanelTitle("音轨字幕", null)
    PanelLabel("音轨")
    val audio = session.audioTracks
    if (audio.isEmpty()) PanelRow(session.tags.audio ?: "默认音轨", "", true) { }
    else audio.forEach { t -> PanelRow(t.label, t.detail, t.selected) { session.selectAudio(t) } }
    PanelLabel("字幕")
    val text = session.textTracks
    if (text.isEmpty()) PanelRow("关闭", "当前视频没有可选字幕", true) { }
    else {
        PanelRow("关闭", "", text.none { it.selected }) { session.selectText(null) }
        text.forEach { t -> PanelRow(t.label, t.detail, t.selected) { session.selectText(t) } }
    }
}

// ── 更多 ────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun MorePanel(session: PlayerSession, ui: PlayerUi, enhance: EnhanceState, nextDrama: NextDramaController, onCopyTitle: () -> Unit) {
    val sleepNote = when {
        session.sleepMode == -1 -> "定时：播完本集"
        session.sleepMode > 0 && session.sleepEndMs > 0L -> "定时：约 ${((session.sleepEndMs - System.currentTimeMillis()).coerceAtLeast(0L) / 60_000L) + 1} 分钟后暂停"
        else -> null
    }
    if (session.shuttle) {
        if (sleepNote != null) PanelLabel(sleepNote)
        SettingLink("画质与线路", listOfNotNull(session.quality ?: session.tags.res, session.line?.name).joinToString(" · ")) { ui.subPanel(PlayerPanel.Quality) }
        SettingLink("音轨与字幕", session.tags.audio.orEmpty()) { ui.subPanel(PlayerPanel.Tracks) }
        if (session.danmakuCapable) SettingLink("弹幕设置", if (ui.danmaku) "开" else "关") { ui.subPanel(PlayerPanel.Danmaku) }
    } else PanelTitle("更多设置", sleepNote)
    Spacer(Modifier.height(10.dp))
    // Quick access to Quality/Lines and Audio/Subtitles (kept off portrait dock for an uncrowded layout).
    if (!session.live && !session.shuttle) {
        val qualitySub = session.quality?.takeIf { it.isNotBlank() } ?: session.tags.res ?: "自动"
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickPill(if (session.multiLine) "画质 / 线路" else "画质 · $qualitySub", Icons.Filled.HighQuality, false, Modifier.weight(1f)) {
                ui.panel = PlayerPanel.Quality
            }
            QuickPill("音轨 / 字幕", Icons.Filled.ClosedCaption, false, Modifier.weight(1f)) {
                ui.panel = PlayerPanel.Tracks
            }
        }
        Spacer(Modifier.height(10.dp))
    }
    if (session.danmakuCapable && !session.shuttle) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(0.08f))
                .border(0.8.dp, Color.White.copy(0.10f), RoundedCornerShape(12.dp))
                .pressClick(0.98f, label = "弹幕设置") { ui.panel = PlayerPanel.Danmaku }.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Subtitles, null, tint = Color.White.copy(0.86f), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text("弹幕设置", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(DanmakuPrefs.summary(), color = Color.White.copy(0.55f), fontSize = 12.sp)
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Color.White.copy(0.55f), modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(12.dp))
    }
    session.OptionRow("画面比例", listOf("适应" to false, "铺满" to true), ui.fill) {
        ui.applyFill(it)
        session.hint = if (it) "画面：铺满裁剪" else "画面：完整适应"
    }
    session.OptionRow("AI 超分辨率 (EWA-Lanczos4)", listOf("关闭" to 0, "标准" to 1, "强效" to 2), enhance.level) { enhance.applyLevel(it) }
    if (session.nativeHdr) session.OptionRow("SDR 转 HDR (逆色调映射) · 当前片源已是原生 ${session.tags.range}", listOf("原生 ${session.tags.range}" to true), true, enabled = false) { }
    else session.OptionRow("SDR 转 HDR (逆色调映射)", listOf("关闭" to false, "开启" to true), enhance.sdrToHdr) { enhance.applyHdr(it) }
    session.OptionRow("定时关闭", listOf("关" to 0, "本集完" to -1, "15分" to 15, "30分" to 30, "60分" to 60).filter { !(session.channelList && it.second == -1) }, session.sleepMode) { session.setSleep(it) }
    if (session.shuttle) {
        SettingSwitch("自动连播", session.autoNext) { session.applyAutoNext(it) }
        if (nextDrama.capable) SettingSwitch("播完连刷推荐", nextDrama.enabled) { nextDrama.applyEnabled(it) }
        SettingSwitch("静音", session.muted) { session.toggleMute() }
        SettingSwitch("技术信息", ui.showTech) { ui.showTech = it }
        SettingLink("锁定屏幕") { ui.panel = null; ui.locked = true; ui.showChrome = true; session.hint = "已锁屏 · 轻点唤出解锁" }
        SettingLink("复制剧名") { ui.panel = null; onCopyTitle() }
        SettingLink("手势说明") { ui.subPanel(PlayerPanel.Gestures) }
        return
    }
    if (!session.queued && !session.channelList) session.OptionRow("自动连播", listOf("开启" to true, "关闭" to false), session.autoNext) { session.applyAutoNext(it) }
    if (nextDrama.capable) session.OptionRow("播完连刷推荐 (最后一集播完自动续播下一部)", listOf("开启" to true, "关闭" to false), nextDrama.enabled) { nextDrama.applyEnabled(it) }
    Text("快捷操作", color = Color.White.copy(0.60f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuickPill("技术信息", Icons.Filled.Info, ui.showTech, Modifier.weight(1f)) { ui.showTech = !ui.showTech; ui.showChrome = true }
        QuickPill(if (session.muted) "已静音" else "静音", if (session.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, session.muted, Modifier.weight(1f)) { session.toggleMute() }
        QuickPill(if (session.channelList) "复制频道名" else "复制剧名", Icons.Filled.ContentCopy, false, Modifier.weight(1f), onCopyTitle)
    }
}

@Composable
private fun SettingLink(title: String, value: String = "", onClick: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).pressClick(.98f, label = title, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        Text(value, Modifier.widthIn(max = 144.dp), color = colors.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = colors.secondary)
    }
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
}

@Composable
private fun SettingSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).pressClick(.98f, label = title) { onChange(!checked) }.semantics { selected = checked },
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Switch(checked = checked, onCheckedChange = null)
    }
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
}

@Composable
private fun QuickPill(title: String, icon: ImageVector, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val pc = mediaColors
    val shape = RoundedCornerShape(10.dp)
    Row(modifier.clip(shape).background(if (active) pc.accent.copy(0.18f) else Color.White.copy(0.08f))
        .border(0.8.dp, if (active) pc.accent.copy(0.55f) else Color.White.copy(0.12f), shape)
        .pressClick(0.97f, label = title, onClick = onClick).heightIn(min = 40.dp).padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
        val ink = if (active) pc.accent else Color.White.copy(0.86f)
        Icon(icon, null, Modifier.size(15.dp), tint = ink)
        Text(title, color = ink, fontSize = 12.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun <T> PlayerSession.OptionRow(label: String, options: List<Pair<String, T>>, selected: T, enabled: Boolean = true, onSelect: (T) -> Unit) {
    Text(label, color = IdjThemeColors.text.copy(if (enabled) 0.60f else 0.38f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).graphicsLayer { alpha = if (enabled) 1f else 0.45f }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (title, value) -> OptionChip(title, value == selected, onMedia = !shuttle, enabled = enabled || value == selected) { if (enabled && value != selected) onSelect(value) } }
    }
    Spacer(Modifier.height(11.dp))
}
