package com.iduanju.jiebudiao.ui.profile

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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.DockNavigation
import com.iduanju.jiebudiao.ui.theme.*

@Composable
internal fun SkinPicker(dock: DockNavigation, select: (String) -> Unit) {
    val current = LocalSkin.current
    val colors = IdjThemeColors
    val skins = bundledSkins.definitions
    Text("选择一套皮肤", Modifier.padding(top = 22.dp), style = profileHeroTitle, color = colors.text)
    Text("仅本机生效，明暗跟随系统。", Modifier.padding(top = 6.dp), style = profileSubtitle, color = colors.secondary)
    ProfileSection("可用皮肤") { Text("${skins.size} 套", style = IdjType.meta, color = colors.tertiary) }
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val scale = LocalDensity.current.fontScale
        val columns = if (maxWidth >= 468.dp && scale <= 1.25f) 2 else 1
        val stacked = columns == 2 || maxWidth < 256.dp * scale
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            skins.chunked(columns).forEach { pair ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    pair.forEach { skin ->
                        SkinOption(skin, current == skin, stacked, Modifier.weight(1f).fillMaxHeight()) { select(skin.id) }
                    }
                    if (pair.size < columns) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    ProfileSection("当前预览") { Text(current.name, style = profileSubtitle, color = colors.secondary) }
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SkinOption(skin: SkinDefinition, active: Boolean, stacked: Boolean, modifier: Modifier, choose: () -> Unit) {
    val colors = IdjThemeColors
    val sample = skin.branch(colors.dark)
    val tones = with(sample.base) { listOf(accent, text, secondary, selectionFill) }
    val state = when {
        active -> "使用中"
        skin.id == bundledSkins.defaultId -> "默认"
        else -> skin.badge.removeSuffix("预览")
    }
    val copy: @Composable (Modifier) -> Unit = { bounds ->
        Column(bounds.padding(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(skin.name, Modifier.weight(1f), style = profileRowTitle, color = colors.text)
                if (active) Icon(Icons.Filled.Check, null, Modifier.size(23.dp).background(colors.accent, CircleShape).padding(4.dp),
                    tint = colors.onAccent)
            }
            Text(skin.description, Modifier.padding(top = 5.dp, bottom = 14.dp), style = profileSubtitle, color = colors.secondary)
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
        .selectable(active, role = Role.RadioButton, onClick = choose).padding(9.dp)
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
