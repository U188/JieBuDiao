package com.iduanju.jiebudiao.ui.profile

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.data.WallpaperStore
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.wallpaperImage
import kotlin.math.roundToInt

@Composable
internal fun WallpaperPicker(store: WallpaperStore) {
    val model: ProfileViewModel = viewModel()
    LaunchedEffect(store) { store.load() }
    DisposableEffect(store) { onDispose { store.releaseIfDisabled() } }
    val ready = model.operation == null
    var draft by model.wallpaperDraft
    val saved = store.photo
    val preview = draft ?: saved
    val colors = IdjThemeColors
    val select = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.perform("选择壁纸") {
            draft = store.decode(uri)
            null
        }
    }
    ProfileSection("界面壁纸") {
        GlassTextButton(if (preview == null) "选择图片" else "更换图片", enabled = ready) {
            try { select.launch(arrayOf("image/*")) } catch (_: ActivityNotFoundException) {
                GlassToast.show("未找到系统文件选择器")
            }
        }
    }
    if (preview == null) {
        ProfileNote("从相册选择图片，用于本机首页和内容子页。")
        return
    }
    ProfileCard {
        if (saved != null) {
            SwitchRow("显示壁纸", null, null, store.enabled, ready && draft == null, store::updateEnabled)
        }
        val layout = LocalLayoutMetrics.current
        val aspect = layout.widthDp.coerceAtLeast(1).toFloat() / layout.heightDp.coerceAtLeast(1)
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.widthIn(max = 116.dp).heightIn(max = 192.dp).aspectRatio(aspect)
                .clip(RoundedCornerShape(12.dp)).wallpaperImage(preview, colors.bg)
                .pointerInput(preview.bitmap, ready) {
                    if (!ready) return@pointerInput
                    val bitmap = preview.bitmap
                    val scale = maxOf(size.width.toFloat() / bitmap.width, size.height.toFloat() / bitmap.height)
                    val extraWidth = bitmap.width * scale - size.width
                    val extraHeight = bitmap.height * scale - size.height
                    val travel = maxOf(extraWidth, extraHeight)
                    if (travel < 1f) return@pointerInput
                    detectDragGestures { change, delta ->
                        change.consume()
                        val current = draft ?: store.photo ?: return@detectDragGestures
                        val distance = if (extraWidth > extraHeight) delta.x else delta.y
                        draft = current.copy(focus = (current.focus - distance / travel).coerceIn(0f, 1f))
                    }
                })
            Column(Modifier.weight(1f)) {
                WallpaperSlider("背景可见度", preview.visibility, .1f, ready) { draft = preview.copy(visibility = it) }
                WallpaperSlider("取景位置", preview.focus, 0f, ready) { draft = preview.copy(focus = it) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (draft != null) {
                GlassTextButton("取消", color = colors.secondary, enabled = ready) { draft = null }
                GlassTextButton("应用壁纸", enabled = ready) {
                    model.perform("应用壁纸") { store.save(preview); draft = null; null }
                }
            } else {
                GlassTextButton("移除壁纸", color = colors.danger, enabled = ready) {
                    model.perform("移除壁纸") { store.save(null); null }
                }
            }
        }
    }
}

@Composable
private fun WallpaperSlider(label: String, value: Float, minimum: Float, enabled: Boolean, change: (Float) -> Unit) {
    val percent: (Float) -> String = { "${(it * 100).roundToInt()}%" }
    Text("$label  ${percent(value)}", style = IdjType.meta, color = IdjThemeColors.secondary)
    GlassSlider(value, change, Modifier.fillMaxWidth(), valueRange = minimum..1f, enabled = enabled,
        label = label, valueText = percent)
}
