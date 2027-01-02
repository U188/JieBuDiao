package com.iduanju.jiebudiao.audiobook

import com.iduanju.jiebudiao.ui.components.WallCaption
import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.wallInk

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.novel.NovelStrip
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.PlainIconButton
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun DiscoveryChannel(
    session: AudioDiscoverySession, onCategories: () -> Unit, onSelect: (AudioDiscoveryChoice?) -> Unit,
    onFilter: () -> Unit,
) {
    val colors = IdjThemeColors
    val groups = session.groups
    val current = session.selection
    val group = current?.group ?: groups.keys.firstOrNull() ?: return
    val page = session.page
    val narrator = page.narrator
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp)) {
        val limit = maxWidth * .32f
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (groups.size > 1) {
                Row(Modifier.widthIn(min = 48.dp, max = limit).clickable(role = Role.Button, onClick = onCategories)
                    .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    WallCaption(group, Modifier.weight(1f, fill = false), role = WallRole.Title, style = IdjType.action, color = colors.text,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.ExpandMore, "切换栏目", Modifier.size(18.dp).wallInk(WallRole.Detail), tint = colors.secondary)
                }
                Spacer(Modifier.size(1.dp, 16.dp).background(colors.hairline))
            }
            NovelStrip(groups.getValue(group), current, { it?.category?.name ?: "推荐" }, Modifier.weight(1f), onSelect)
            if (narrator.isNotEmpty()) {
                Row(Modifier.widthIn(min = 48.dp, max = limit).clickable(role = Role.Button) { page.filter("") }
                    .heightIn(min = 48.dp).padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    WallCaption(narrator, Modifier.weight(1f, fill = false), role = WallRole.Action, color = colors.accent, style = IdjType.action,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.Close, "清除主播筛选", Modifier.size(16.dp).wallInk(WallRole.Action), tint = colors.accent)
                }
            } else if (page.narrators.size > 1) {
                PlainIconButton(Icons.Rounded.Tune, "筛选主播", Modifier.size(48.dp).wallInk(), iconSize = 20.dp, onClick = onFilter)
            }
        }
    }
}

@Composable
internal fun DiscoverySheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    GlassBottomSheet(onDismiss, maxWidth = 520.dp, contentPadding = PaddingValues(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = audiobookHeading, fontSize = 18.sp,
                color = IdjThemeColors.text)
            PlainIconButton(Icons.Rounded.Close, "返回发现", Modifier.size(48.dp), onClick = onDismiss)
        }
        content()
    }
}

@Composable
internal fun DiscoveryCatalog(
    groups: Map<String, List<AudioDiscoveryChoice?>>, current: AudioDiscoveryChoice?, onSelect: (AudioDiscoveryChoice?) -> Unit,
    narrators: List<String> = emptyList(), onNarrator: (String) -> Unit = {},
) {
    val colors = IdjThemeColors
    LazyVerticalGrid(GridCells.Adaptive(96.dp * LocalDensity.current.fontScale), Modifier.testTag("audiobookCatalog"),
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        groups.forEach { (group, choices) ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(group, Modifier.padding(top = 10.dp), color = colors.text, style = audiobookListTitle)
            }
            items(choices) { choice ->
                DiscoveryCategory(choice?.category?.name ?: "推荐", choice == current) { onSelect(choice) }
            }
        }
        if (narrators.isNotEmpty() && groups.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text("按主播", Modifier.padding(top = 10.dp), color = colors.text, style = audiobookListTitle)
        }
        items(narrators) { name -> DiscoveryCategory(name, false) { onNarrator(name) } }
    }
}

@Composable
private fun DiscoveryCategory(name: String, selected: Boolean, onSelect: () -> Unit) {
    val colors = IdjThemeColors
    val shape = RoundedCornerShape(14.dp)
    val surface = if (selected) Modifier.background(colors.selectionFill) else Modifier.border(1.dp, colors.hairline, shape)
    Box(Modifier.clip(shape).then(surface).selectable(selected, role = Role.RadioButton, onClick = onSelect)
        .heightIn(min = 48.dp).padding(6.dp), contentAlignment = Alignment.Center) {
        Text(name, color = if (selected) colors.accent else colors.text, style = IdjType.action,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}
