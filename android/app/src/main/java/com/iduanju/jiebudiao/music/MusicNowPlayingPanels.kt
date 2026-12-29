package com.iduanju.jiebudiao.music

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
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
    player: MusicPlayerController, track: MusicTrack, alts: List<MusicAlternative>, loadingAlts: Boolean,
    retry: () -> Unit, onDismiss: () -> Unit,
) {
    val colors = IdjThemeColors
    val openedTrack = remember { track.id }
    if (track.id != openedTrack) {
        LaunchedEffect(track.id) { onDismiss() }
        return
    }
    val path = player.signalPath
    val failed = player.musicM2Failed(track)
    var pending by remember { mutableStateOf<MusicAlternative?>(null) }
    var retryId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pending, player.isLoading) {
        val target = pending ?: return@LaunchedEffect
        if (player.isLoading) return@LaunchedEffect
        if (!failed && player.isActiveRoute(target)) onDismiss()
        else {
            retryId = target.id
            pending = null
        }
    }
    val options = if (failed) alts else alts.filterNot(player::isActiveRoute)
    PlayerBottomSheet("切换音源", onDismiss) {
        Column(Modifier.fillMaxWidth().background(colors.selectionFill, RoundedCornerShape(16.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(path?.sourceStage ?: track.sourceDisplayLabel, style = MusicType.row, color = colors.accent)
            val status = when {
                failed -> "播放失败"
                player.isLoading -> "正在连接"
                path == null -> "尚未连接"
                else -> "当前"
            }
            Text(listOf(status, player.activeQualityLabel, player.activeEntitlement.badge)
                .filter(String::isNotBlank).joinToString(" · "), style = MusicType.credit, color = colors.secondary)
        }
        when {
            loadingAlts || pending != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(18.dp), color = colors.accent, strokeWidth = 2.dp)
                Text(if (loadingAlts) "正在查找本曲可用线路…" else player.statusMessage.orEmpty(), color = colors.secondary, style = MusicType.credit)
            }
            options.isEmpty() -> {
                Text("暂无其他可播线路", color = colors.secondary, style = MusicType.credit)
                TextButton(retry) { Text("重新查找") }
            }
            else -> {
                if (retryId != null) Text(player.statusMessage ?: "切换失败", style = MusicType.credit, color = colors.danger)
                Text("本曲可用线路", style = MusicType.section, color = colors.text)
                MusicChoiceGrid(options, null, { it.displaySourceName }, detail = { alternative ->
                    listOf(alternative.qualityLabel, alternative.entitlement.badge).filter(String::isNotBlank).joinToString(" · ") +
                        "\n" + if (alternative.id == retryId) "重试" else listOf(alternative.track.title, alternative.track.artist)
                            .filter(String::isNotBlank).joinToString(" · ")
                }, onSelect = { choice ->
                    if (player.currentTrack?.id == openedTrack && !player.isLoading) {
                        pending = choice
                        player.switchToAlternative(choice)
                    }
                })
            }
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
