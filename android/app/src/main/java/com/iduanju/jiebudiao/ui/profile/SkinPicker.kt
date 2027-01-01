package com.iduanju.jiebudiao.ui.profile

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.data.SkinStore
import com.iduanju.jiebudiao.ui.DockNavigation
import com.iduanju.jiebudiao.ui.components.GlassConfirm
import com.iduanju.jiebudiao.ui.components.GlassTextButton
import com.iduanju.jiebudiao.ui.components.GlassToast
import com.iduanju.jiebudiao.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun SkinPicker(dock: DockNavigation, store: SkinStore) {
    val vm: ProfileViewModel = viewModel()
    val resolver = LocalContext.current.applicationContext.contentResolver
    var exporting by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<SkinDefinition?>(null) }
    LaunchedEffect(store) { withContext(Dispatchers.IO) { store.loadCatalog() } }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.perform("导入皮肤") {
            val result = withContext(Dispatchers.IO) {
                store.install(resolver.openInputStream(uri) ?: error("无法读取所选文件"))
            }
            val undo = result.undo
            if (undo == null) result.message else {
                GlassToast.show(result.message) { withContext(Dispatchers.IO) { undo() } }
                null
            }
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val id = exporting
        exporting = null
        if (uri != null && id != null) vm.perform("导出皮肤") {
            withContext(Dispatchers.IO) {
                val output = resolver.openOutputStream(uri) ?: error("无法写入目标文件")
                output.use { store.export(id, it) }
            }
            "已导出皮肤包"
        }
    }
    fun pick(action: () -> Unit) {
        try { action() } catch (_: ActivityNotFoundException) { GlassToast.show("未找到系统文件选择器") }
    }
    val enabled = vm.operation == null
    val current = LocalSkin.current
    val colors = IdjThemeColors
    val skins = store.definitions
    Text("选择一套皮肤", Modifier.padding(top = 22.dp), style = profileHeroTitle, color = colors.text)
    Text("仅本机生效，明暗跟随系统。", Modifier.padding(top = 6.dp), style = profileSubtitle, color = colors.secondary)
    ProfileSection("可用皮肤") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${skins.size} 套", style = IdjType.meta, color = colors.tertiary)
            GlassTextButton(if (vm.operation == "导入皮肤") "导入中…" else "导入皮肤", enabled = enabled) {
                pick { open.launch(arrayOf("*/*")) }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val scale = LocalDensity.current.fontScale
        val columns = if (maxWidth >= 468.dp && scale <= 1.25f) 2 else 1
        val stacked = columns == 2 || maxWidth < 256.dp * scale
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            skins.chunked(columns).forEach { pair ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    pair.forEach { skin ->
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            SkinOption(skin, current == skin, stacked, Modifier.fillMaxWidth().weight(1f), enabled) { store.select(skin) }
                            if (skin !in bundledSkins.definitions) {
                                SkinActions(skin, enabled, export = {
                                    exporting = skin.id
                                    pick { create.launch("${skin.id}.idjskin") }
                                }, delete = { deleting = skin })
                            }
                        }
                    }
                    if (pair.size < columns) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    ProfileSection("当前预览") {
        Text(current.name, style = profileSubtitle, color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Column(Modifier.fillMaxWidth().profileLayer(hero = true).background(colors.bg).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("发现", Modifier.weight(1f), style = IdjType.sectionTitle, color = colors.text)
            Text(if (colors.dark) "深色" else "浅色", Modifier.background(colors.selectionFill, CircleShape)
                .padding(horizontal = 10.dp, vertical = 5.dp), style = IdjType.meta, color = colors.accent)
        }
        SkinSample(homeSkin, mini = false, modifier = Modifier.fillMaxWidth())
        NavigationPreview(dock, selected = 0)
    }
    deleting?.let { skin ->
        val fallback = bundledSkins.resolve(null)
        val consequence = if (skin === current) "删除后将切回默认皮肤「${fallback.name}」。" else ""
        GlassConfirm(
            onDismissRequest = { deleting = null }, title = "删除皮肤？", confirmText = "删除",
            message = "${consequence}只删除「${skin.name}」的本机副本，保留原文件。", destructive = true, confirmEnabled = enabled,
            onConfirm = {
                deleting = null
                vm.perform("删除皮肤") {
                    withContext(Dispatchers.IO) { store.delete(skin) }
                    "已删除「${skin.name}」"
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SkinActions(skin: SkinDefinition, enabled: Boolean, export: () -> Unit, delete: () -> Unit) {
    val colors = IdjThemeColors
    FlowRow(Modifier.fillMaxWidth().padding(start = 8.dp), horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically) {
        Text(listOfNotNull("v${skin.version}", skin.author).joinToString(" · "), color = colors.tertiary,
            style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row {
            GlassTextButton("导出", enabled = enabled, onClick = export)
            GlassTextButton("删除", color = colors.danger, enabled = enabled, onClick = delete)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SkinOption(skin: SkinDefinition, active: Boolean, stacked: Boolean, modifier: Modifier, enabled: Boolean, choose: () -> Unit) {
    val colors = IdjThemeColors
    val sample = skin.branch(colors.dark)
    val local = skin !in bundledSkins.definitions
    val tones = with(sample.base) { listOf(accent, text, secondary, selectionFill) }
    val state = when {
        active -> "使用中"
        skin.id == bundledSkins.defaultId -> "默认"
        else -> skin.badge.removeSuffix("预览")
    }
    val copy: @Composable (Modifier) -> Unit = { bounds ->
        Column(bounds.padding(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(skin.name, Modifier.weight(1f), style = profileRowTitle, color = colors.text,
                    maxLines = if (local) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                if (active) Icon(Icons.Filled.Check, null, Modifier.size(23.dp).background(colors.accent, CircleShape).padding(4.dp),
                    tint = colors.onAccent)
            }
            Text(skin.description, Modifier.padding(top = 5.dp, bottom = 14.dp), style = profileSubtitle, color = colors.secondary,
                maxLines = if (local) 3 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (state.isNotBlank()) Text(state, style = IdjType.meta, fontWeight = FontWeight.SemiBold, color = colors.accent)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    tones.forEach { Spacer(Modifier.size(10.dp).background(it, CircleShape)) }
                }
            }
        }
    }
    val panel = modifier.testTag("profile.skin.${skin.id}").profileLayer().background(colors.surface)
        .border(if (active) 2.dp else 1.dp, if (active) colors.accent else colors.hairline, RoundedCornerShape(18.dp))
        .selectable(active, enabled = enabled, role = Role.RadioButton, onClick = choose).padding(9.dp)
    if (stacked) Column(panel, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SkinSample(sample, true, Modifier.fillMaxWidth())
        copy(Modifier.fillMaxWidth())
    } else Row(panel, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SkinSample(sample, true, Modifier.weight(.43f))
        copy(Modifier.weight(.57f))
    }
}

@Composable
private fun SkinSample(skin: SkinBranch, mini: Boolean, modifier: Modifier) {
    val colors = skin.base
    val shape = RoundedCornerShape(13.dp)
    val frame = if (mini) modifier.clearAndSetSemantics { }.background(colors.bg, shape).padding(9.dp) else modifier
    Column(frame, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.fillMaxWidth().background(skin.sampleBrush, shape)
            .padding(if (mini) 9.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("继续观看", style = IdjType.meta, color = skin.heroMuted, fontSize = if (mini) 10.sp else 12.sp)
            Text("视频首页", color = skin.heroInk, style = if (mini) profileRowTitle else profileHeroTitle)
            Spacer(Modifier.fillMaxWidth(.45f).height(5.dp).background(skin.tabIndicator, CircleShape))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                Triple("播放", colors.accent, colors.onAccent),
                Triple("已选", colors.selectionFill, colors.accent),
                Triple("列表", colors.surface, colors.text),
            ).forEach { (label, fill, ink) ->
                Column(Modifier.weight(1f).background(fill, RoundedCornerShape(9.dp))
                    .padding(if (mini) 0.dp else 10.dp)) {
                    if (mini) Spacer(Modifier.height(25.dp)) else {
                        Text(label, style = profileSubtitle, color = ink)
                        Spacer(Modifier.padding(top = 10.dp).fillMaxWidth(.55f).height(4.dp).background(ink, CircleShape))
                    }
                }
            }
        }
        if (mini) Row(Modifier.fillMaxWidth().background(colors.tabbar, CircleShape).padding(horizontal = 5.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            val dock = skin.dock
            repeat(4) { index ->
                val slot = Modifier.weight(1f)
                val marker = if (index == 0) slot.background(dock.dockSelection, CircleShape).padding(3.dp) else slot
                Spacer(marker.height(3.dp).background(if (index == 0) dock.accent else dock.secondary, CircleShape))
            }
        }
    }
}
