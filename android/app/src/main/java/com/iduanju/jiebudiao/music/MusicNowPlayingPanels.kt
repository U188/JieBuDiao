package com.iduanju.jiebudiao.music

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.launch

@Composable
internal fun PlayerBottomSheet(
    title: String, onDismiss: () -> Unit, scroll: Boolean = true, onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = IdjThemeColors
    GlassBottomSheet(onDismiss, modifier = Modifier.heightIn(max = LocalConfiguration.current.screenHeightDp.dp * .88f), maxWidth = 530.dp) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onBack) { Icon(Icons.Filled.ChevronLeft, "返回", tint = colors.secondary) }
            Text(title, Modifier.weight(1f), fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
            IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "关闭", tint = colors.secondary) }
        }
        Column(Modifier.fillMaxWidth().weight(1f, fill = false)
            .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun NowPlayingSignalDialog(
    player: MusicPlayerController, store: MusicStore, track: MusicTrack, onDismiss: () -> Unit, onOpenEffects: () -> Unit,
) {
    val colors = IdjThemeColors
    val route = player.audioRoute.info
    LaunchedEffect(Unit) { player.audioRoute.refresh() }
    LaunchedEffect(route, player.fxStore.settings, track.id) { player.refreshSignalPathOutput() }
    val path = player.signalPath
    val tiers = MusicAudioQuality.supportedQualities(track.source)
    val actual = player.activeQualityLabel
    PlayerBottomSheet("音质与输出", onDismiss) {
        Text(listOfNotNull(track.sourceDisplayLabel, actual.takeIf { it.isNotBlank() }?.let { "实播 · $it" }).joinToString(" · "),
            color = colors.secondary, fontSize = 14.sp)
        if (track.source.isNAS || track.source == MusicSourceKind.ITUNES) {
            Text("当前音源使用固定原流", style = IdjType.meta, color = colors.secondary)
        } else MusicChoiceGrid(tiers, store.settings.preferredQuality, { it.platformLabel(track.source) }, detail = { quality ->
            val resampled = route.isBluetooth && quality in listOf(MusicAudioQuality.HIRES, MusicAudioQuality.LOSSLESS)
            quality.platformDetail(track.source) + if (resampled) " · 蓝牙重采样" else ""
        }, onSelect = player::switchQuality)
        player.statusMessage?.let { Text(it, style = IdjType.meta, color = colors.accent) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("信号路径", Modifier.weight(1f), style = IdjType.navigationTitle, color = colors.text)
            TextButton(onClick = onOpenEffects) { Text("均衡器") }
        }
        val stages = listOf(
            "音源" to (path?.sourceStage ?: track.sourceDisplayLabel),
            "传输" to path?.streamStage,
            "解码" to (path?.decodeStage ?: actual),
            "音效" to path?.processingStage,
            "输出" to (path?.outputStage ?: route.formattedOutputStage),
        )
        Column {
            stages.forEachIndexed { index, (label, value) ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(20.dp).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                        if (index > 0) Spacer(Modifier.align(Alignment.TopStart).padding(start = 3.dp).width(2.dp).fillMaxHeight(.5f).background(colors.hairline))
                        if (index < stages.lastIndex) Spacer(Modifier.align(Alignment.BottomStart).padding(start = 3.dp).width(2.dp).fillMaxHeight(.5f).background(colors.hairline))
                        Spacer(Modifier.size(8.dp).background(colors.accent, CircleShape))
                    }
                    Text(label, color = colors.secondary, fontSize = 13.sp)
                    Text(value?.takeIf { it.isNotBlank() } ?: "—", Modifier.weight(1f).padding(start = 14.dp, top = 9.dp, bottom = 9.dp),
                        color = colors.text, fontSize = 13.sp, textAlign = TextAlign.End)
                }
            }
        }
        Text(route.capabilityNote, style = IdjType.meta, color = colors.secondary)
    }
}

@Composable
internal fun NowPlayingAltsDialog(
    player: MusicPlayerController, store: MusicStore, track: MusicTrack, alts: List<MusicAlternative>, loadingAlts: Boolean, onDismiss: () -> Unit,
) {
    val colors = IdjThemeColors
    val lxStore = IdjApp.instance.lxMusicStore
    val sources = lxStore.sources
    val openedTrack = remember { track.id }
    LaunchedEffect(track.id) { if (track.id != openedTrack) onDismiss() }
    PlayerBottomSheet("切换音源", onDismiss) {
        Text("${track.title} · ${track.artist}", color = colors.secondary, fontSize = 14.sp)
        SettingsToggle(Icons.Filled.SwapHoriz, "自动换源", store.settings.autoFallback) { enabled ->
            store.updateSettings { it.copy(autoFallback = enabled) }
        }
        if (sources.isNotEmpty()) {
            SettingsToggle(Icons.Filled.GraphicEq, "优先洛雪", lxStore.preferLXSource) { lxStore.setPrefer(it) }
            Text("洛雪音源 · 选择后启用并置顶", style = IdjType.meta, color = colors.secondary)
            MusicChoiceGrid(sources, sources.firstOrNull { it.enabled }, { it.name },
                detail = { if (it.enabled) "已启用" else "已停用" }, onDismiss = onDismiss, onSelect = player::switchLxSourceAndResolve)
        }
        Text("本曲可用线路", style = IdjType.navigationTitle, color = colors.text)
        when {
            loadingAlts -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(18.dp), color = colors.accent, strokeWidth = 2.dp)
                Text("正在检索已启用的音源…", color = colors.secondary, fontSize = 13.sp)
            }
            alts.isEmpty() -> Text("暂未匹配到其他可播线路", color = colors.secondary, fontSize = 13.sp)
            else -> MusicChoiceGrid(alts, null, { it.displaySourceName }, detail = { alternative ->
                "${alternative.qualityLabel} · ${alternative.entitlement.badge}\n${alternative.track.title} · ${alternative.track.artist}"
            }, onDismiss = onDismiss, onSelect = player::switchToAlternative)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NowPlayingQueueDialog(player: MusicPlayerController, onDismiss: () -> Unit) {
    val colors = IdjThemeColors
    val reduced = LocalReduceMotion.current
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (player.currentIndex - 1).coerceAtLeast(0))
    PlayerBottomSheet("播放队列 · ${player.queue.size}", onDismiss, scroll = false) {
        LazyColumn(Modifier.fillMaxWidth(), state = list) {
            itemsIndexed(player.queue, key = { _, track -> track.id }) { index, track ->
                val current = index == player.currentIndex
                fun remove() {
                    player.removeFromQueue(track.id)
                    if (player.queue.isEmpty()) onDismiss()
                }
                val dismissState = rememberSwipeToDismissBoxState(
                    confirmValueChange = { value ->
                        if (value == SwipeToDismissBoxValue.EndToStart) remove()
                        value == SwipeToDismissBoxValue.EndToStart
                    },
                    positionalThreshold = { it * .35f },
                )
                SwipeToDismissBox(state = dismissState, modifier = if (reduced) Modifier else Modifier.animateItem(),
                    enableDismissFromStartToEnd = false,
                    backgroundContent = {
                        Box(Modifier.fillMaxSize().background(colors.danger.copy(.14f)).padding(end = 14.dp), contentAlignment = Alignment.CenterEnd) {
                            Icon(Icons.Filled.DeleteOutline, "移除", tint = colors.danger)
                        }
                    }) {
                    Row(Modifier.fillMaxWidth().background(colors.surface), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).heightIn(min = 64.dp).clickable {
                            player.play(track, player.queue)
                            onDismiss()
                        }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            YMCoverImage(track.coverURL, Modifier.size(43.dp), corner = 8.dp)
                            Column(Modifier.weight(1f)) {
                                Text(track.title, color = if (current) colors.accent else colors.text, fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artist, color = if (current) colors.accent else colors.secondary, fontSize = 12.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (current) Icon(if (player.isPlaying) Icons.Filled.GraphicEq else Icons.Filled.Pause, "当前曲目", tint = colors.accent)
                            else if (track.duration > 0) Text(fmtSec(track.duration), color = colors.secondary, fontSize = 12.sp)
                        }
                        IconButton(onClick = ::remove) {
                            Icon(Icons.Filled.Close, "移除${track.title}", Modifier.size(16.dp), tint = colors.secondary)
                        }
                    }
                }
                if (index < player.queue.lastIndex) HorizontalDivider(color = colors.hairline)
            }
        }
    }
}

@Composable
internal fun NowPlayingSleepDialog(player: MusicPlayerController, onDismiss: () -> Unit) {
    val colors = IdjThemeColors
    PlayerBottomSheet("睡眠定时", onDismiss) {
        val remaining = player.sleepRemainingSec
        val prefix = remaining?.let { "剩余 ${fmtSec(it.toDouble())} · " }.orEmpty()
        Text("${prefix}最后 30 秒平滑淡出", color = colors.secondary, fontSize = 14.sp)
        MusicChoiceGrid(listOf(15, 30, 45, 60), player.sleepPresetMinutes, { "$it 分钟" },
            onDismiss = onDismiss, onSelect = player::setSleepTimer)
        if (remaining != null) TextButton(onClick = {
            player.setSleepTimer(null)
            onDismiss()
        }, modifier = Modifier.fillMaxWidth()) { Text("关闭定时", color = colors.accent) }
    }
}

/** Vertical-drag dismiss gesture for the now-playing overlay. */
internal fun Modifier.nowPlayingDragDismiss(
    trackId: String,
    reduceMotion: Boolean,
    dragOffsetY: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    scope: kotlinx.coroutines.CoroutineScope,
    dismissThresholdPx: Float,
    onDismissRequest: () -> Unit,
): Modifier = pointerInput(trackId, reduceMotion) {
    val velocityTracker = VelocityTracker()
    detectVerticalDragGestures(
        onDragStart = {
            velocityTracker.resetTracking()
        },
        onVerticalDrag = { change, dragAmount ->
            val next = (dragOffsetY.value + dragAmount).coerceAtLeast(0f)
            if (next > 0f || dragOffsetY.value > 0f) {
                change.consume()
                velocityTracker.addPosition(change.uptimeMillis, change.position)
                scope.launch {
                    dragOffsetY.snapTo(next)
                }
            }
        },
        onDragEnd = {
            val velocityY = velocityTracker.calculateVelocity().y
            val shouldDismiss = dragOffsetY.value > dismissThresholdPx * 0.42f || velocityY > 950f
            if (shouldDismiss) {
                // Keep dragOffsetY at current frame while exit transition finishes.
                onDismissRequest()
            } else {
                scope.launch {
                    dragOffsetY.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f),
                        initialVelocity = velocityY,
                    )
                }
            }
        },
        onDragCancel = {
            scope.launch {
                dragOffsetY.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 420f))
            }
        },
    )
}
