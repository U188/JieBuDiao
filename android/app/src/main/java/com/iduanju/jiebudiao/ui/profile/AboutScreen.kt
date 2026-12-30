package com.iduanju.jiebudiao.ui.profile

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.R
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.update.AppUpdater
import com.iduanju.jiebudiao.update.ReleaseListDialog

private enum class AboutPanel { Versions, Mirror, Licenses }

@Composable
internal fun AboutScreen(onBack: () -> Unit) {
    val updater = IdjApp.instance.updater
    val vm: ProfileViewModel = viewModel()
    var panel by rememberSaveable { mutableStateOf<AboutPanel?>(null) }
    val close = { panel = null }
    ProfileSettingsPage("关于与更新", onBack) {
        Spacer(Modifier.height(8.dp))
        Column(Modifier.fillMaxWidth().profileLayer(hero = true).background(IdjThemeColors.surface)) {
            Lighthouse()
            VersionRow(updater) { vm.perform("检查更新") { updater.manualCheck() } }
        }
        ProfileSection("版本管理")
        ProfileCard {
            LinkRow("版本列表与回退", ProfileIcons.history) { panel = AboutPanel.Versions }
            RowDivider()
            SwitchRow("自动检测更新", ProfileIcons.sync, "启动时检查新版本", updater.autoCheckEnabled, updater::updateAutoCheckEnabled)
            RowDivider()
            LinkRow("更新加速镜像", ProfileIcons.link, sub = updater.mirrorLabel) { panel = AboutPanel.Mirror }
        }
        ProfileCard(Modifier.padding(top = 22.dp)) {
            LinkRow("开源许可", ProfileIcons.license) { panel = AboutPanel.Licenses }
        }
    }
    when (panel) {
        AboutPanel.Versions -> ReleaseListDialog(updater, close)
        AboutPanel.Mirror -> MirrorSheet(updater, close)
        AboutPanel.Licenses -> LicensesSheet(close)
        null -> Unit
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VersionRow(updater: AppUpdater, check: () -> Unit) {
    val context = LocalContext.current
    val icon = remember(context) { context.applicationInfo.loadIcon(context.packageManager).toBitmap(160, 160).asImageBitmap() }
    val colors = IdjThemeColors
    BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp)) {
        val split = maxWidth < 274.dp * LocalDensity.current.fontScale
        val logoSize = if (maxWidth < 300.dp) 44.dp else 50.dp
        FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(icon, null, Modifier.size(logoSize).clip(RoundedCornerShape(14.dp)))
            Column(Modifier.weight(1f)) {
                Text("戒不掉", color = colors.text, style = IdjType.sectionTitle)
                Text("Android · ${updater.currentVersion.joinToString(".")}", Modifier.padding(top = 3.dp), color = colors.secondary, style = profileSubtitle)
            }
            GlassButton(if (updater.checking) "检查中…" else "检查更新", if (split) Modifier.fillMaxWidth() else Modifier,
                shape = CircleShape, loading = updater.checking, onClick = check)
        }
    }
}

@Composable
private fun Lighthouse() {
    val dark = IdjThemeColors.dark
    val reduce = LocalReduceMotion.current
    var dusk by rememberSaveable(dark) { mutableStateOf(dark) }
    val shade by animateFloatAsState(if (dusk) 1f else 0f, tween(if (reduce) 0 else 320), label = "lighthouse")
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(dusk, reduce) {
        sweep.snapTo(0f)
        if (dusk && !reduce) {
            sweep.animateTo(-14f, tween(2600))
            sweep.animateTo(0f, tween(2600))
        }
    }
    Box(Modifier.fillMaxWidth().aspectRatio(720f / 304f).pressClick(label = "切换灯塔昼夜") { dusk = !dusk }) {
        Image(painterResource(R.drawable.profile_coast), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Canvas(Modifier.matchParentSize()) {
            if (shade == 0f) return@Canvas
            drawRect(Brush.verticalGradient(listOf(Color(0xE21C2532), Color(0x552E3A43), Color(0xB221303B))), alpha = shade)
            val lamp = Offset(size.width * 562f / 720f, size.height * 73f / 304f)
            val light = Color(0xFFFFE7AE)
            val radius = size.width * .09f
            rotate(sweep.value, lamp) {
                val beam = Path().apply {
                    moveTo(lamp.x, lamp.y - 2.dp.toPx())
                    lineTo(0f, lamp.y - radius)
                    lineTo(0f, lamp.y + radius)
                    lineTo(lamp.x, lamp.y + 2.dp.toPx())
                    close()
                }
                drawPath(beam, Brush.horizontalGradient(listOf(Color.Transparent, light), endX = lamp.x), alpha = .75f * shade)
            }
            drawCircle(Brush.radialGradient(listOf(light, Color.Transparent), lamp, radius), radius, lamp, alpha = shade)
            drawCircle(Color(0xFFFFF8D6), 3.dp.toPx(), lamp, alpha = shade)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MirrorSheet(updater: AppUpdater, close: () -> Unit) {
    var draft by remember { mutableStateOf(updater.mirrorPrefix) }
    var error by remember { mutableStateOf<String?>(null) }
    GlassBottomSheet(close, title = "更新加速镜像", doneText = "关闭", scroll = true) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("", "gh-proxy.com", "ghfast.top").forEach { host ->
                GlassButton(host.ifEmpty { "直连" }, tone = ButtonTone.Tinted, size = ButtonSize.Small) {
                    draft = if (host.isEmpty()) "" else "https://$host/"
                    error = null
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        GlassTextField(draft, { draft = it; error = null }, label = "镜像前缀", placeholder = "留空直连 GitHub",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), error = error)
        ProfileNote("镜像下载须校验官方 SHA-256 和安装包签名。")
        GlassButton("保存", Modifier.fillMaxWidth(), shape = CircleShape) {
            error = updater.setMirrorPrefix(draft)
            if (error == null) {
                close()
                GlassToast.show("更新来源：${updater.mirrorLabel}")
            }
        }
    }
}
