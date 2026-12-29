package com.iduanju.jiebudiao.music

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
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
