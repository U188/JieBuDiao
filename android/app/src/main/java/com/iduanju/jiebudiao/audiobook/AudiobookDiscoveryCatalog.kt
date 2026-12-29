package com.iduanju.jiebudiao.audiobook

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.ui.ExpandDockAtTop
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun DiscoveryCatalog(
    session: AudioDiscoverySession, channel: (@Composable () -> Unit)?, onClose: () -> Unit,
    onSelect: (AudioDiscoveryChoice) -> Unit,
) {
    val options = remember(session.choices) { session.choices.values.toList() }
    val list = rememberLazyListState()
    val colors = IdjThemeColors
    ExpandDockAtTop(list)
    LazyColumn(Modifier.fillMaxSize().testTag("audiobookCatalog").discoveryEntrance(page = true), state = list,
        contentPadding = PaddingValues(bottom = rootBottomInset() + 36.dp)) {
        if (channel != null) item("channel") { channel() }
        item("heading") { CatalogHeading(onClose) }
        itemsIndexed(options, key = { _, choice -> "chapter:${choice.category.id}" }) { index, choice ->
            val category = choice.category
            val path = listOf(category.group) + choice.parents.map { it.name } + category.name
            Column(Modifier.padding(horizontal = 16.dp).catalogPaper()) {
                Hairline()
                CatalogEntry(index, path.filter { it.isNotBlank() }.joinToString(" · "),
                    session.catalogBooks(category.id), category.id == session.selected?.id) { onSelect(choice) }
            }
        }
        item("binding") {
            val shape = RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 18.dp)
            Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(23.dp).background(colors.hairline, shape)
                .padding(bottom = 2.dp).background(colors.surface, shape).padding(bottom = 3.dp)
                .background(colors.hairline, shape).padding(bottom = 2.dp).clip(shape).catalogPaper())
        }
    }
}

@Composable
private fun Modifier.catalogPaper(): Modifier {
    val spine = Brush.horizontalGradient(0f to Color(0x26718899), .5f to Color.Transparent,
        .69f to Color(0x1234526D), 1f to Color.Transparent, endX = with(LocalDensity.current) { 16.dp.toPx() })
    return fillMaxWidth().background(IdjThemeColors.surface).background(spine).padding(start = 22.dp, end = 16.dp)
}

@Composable
private fun CatalogHeading(onClose: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp).clip(RoundedCornerShape(topStart = 6.dp, topEnd = 18.dp))
        .catalogPaper().heightIn(min = 62.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Canvas(Modifier.align(Alignment.Top).size(14.dp, 36.dp)) {
            drawPath(Path().apply {
                lineTo(size.width, 0f); lineTo(size.width, size.height)
                lineTo(center.x, size.height * .79f); lineTo(0f, size.height); close()
            }, colors.accent)
        }
        Text("分类目录", Modifier.weight(1f).semantics { heading() }, color = colors.text, style = IdjType.sectionTitle)
        Row(Modifier.clickable(role = Role.Button, onClick = onClose).sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, null, Modifier.size(14.dp), tint = colors.accent)
            Text("返回", style = IdjType.action, fontSize = 13.sp, color = colors.accent)
        }
    }
}

@Composable
private fun CatalogEntry(index: Int, title: String, books: List<Audiobook>, current: Boolean, onSelect: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onSelect).semantics { selected = current }
        .heightIn(min = 72.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text((index + 1).toString().padStart(2, '0'), Modifier.clearAndSetSemantics {}, style = IdjType.score,
            fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, color = colors.accent)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Canvas(Modifier.fillMaxWidth().height(2.dp)) {
                val dot = 1.dp.toPx()
                repeat((size.width / (4 * dot)).toInt()) { drawCircle(colors.hairline, dot, Offset((4 * it + 1) * dot, center.y)) }
            }
            Text(title, Modifier.background(colors.surface).padding(end = 8.dp), style = IdjType.body, fontSize = 16.sp,
                color = if (current) colors.accent else colors.text, fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (books.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy((-16).dp)) {
            books.forEachIndexed { slot, book ->
                DiscoveryJacket(book, 30.dp, Modifier.rotate(if (slot == 0) -5f else 6f))
            }
        }
        Icon(if (current) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
            Modifier.size(14.dp), tint = if (current) colors.accent else colors.tertiary)
    }
}
