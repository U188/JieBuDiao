package com.iduanju.jiebudiao.audiobook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.core.plugin.AudiobookBrowsePage
import com.iduanju.jiebudiao.core.plugin.AudiobookSection
import com.iduanju.jiebudiao.novel.NovelPoster
import com.iduanju.jiebudiao.ui.components.EditorialSectionHeader
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun AudioDiscoveryPage.rememberPosition(lane: String? = null): LazyListState {
    val position = positions[lane]
    val list = rememberLazyListState(position?.first ?: 0, position?.second ?: 0)
    DisposableEffect(this, lane, list) {
        onDispose { positions[lane] = list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
    }
    return list
}

internal fun LazyListScope.discoveryBooks(
    session: AudioDiscoverySession, page: AudioDiscoveryPage, content: AudiobookBrowsePage,
    controller: AudiobookDiscoveryController, onOpen: (Audiobook) -> Unit,
) {
    val selection = session.selection
    val picks = session.spotlight(content)
    val books = if (picks.isEmpty()) content.items else {
        val featured = picks.mapTo(hashSetOf()) { it.key }
        content.items.filterNot { it.key in featured }
    }
    if (picks.isNotEmpty()) item("spotlight") {
        AudiobookSpotlight(picks, session.featuredKey, { session.featuredKey = it.key }, onOpen)
    }
    val hasRows = books.isNotEmpty() || content.sections.any { it.items.isNotEmpty() }
    if (selection != null && (picks.isEmpty() || hasRows || content.categories.isNotEmpty() || selection.category.children.isNotEmpty())) {
        item("category") { DiscoveryCategory(session, selection, controller) }
    }
    val targets = if (selection != null && content.sections.isNotEmpty()) content.discoveryChoices() else session.choices
    content.sections.forEach { section ->
        if (section.items.isEmpty()) return@forEach
        val target = targets[section.categoryId]?.let { choice ->
            if (selection == null) choice else choice.copy(parents = selection.parents + selection.category + choice.parents)
        }
        val ranked = target?.category?.isRank == true
        item("section:${section.id}") {
            Column {
                EditorialSectionHeader(section.title, Modifier.padding(horizontal = 16.dp),
                    action = if (ranked) "完整榜单" else "更多", onMore = target?.let { { controller.select(it) } })
                if (ranked) {
                    val top = section.items.take(3)
                    top.forEachIndexed { index, book ->
                        DiscoveryRow(book, index + 1, index == 0, index == top.lastIndex, onOpen)
                    }
                } else DiscoveryLane(section, page, onOpen)
            }
        }
    }
    itemsIndexed(books, key = { _, book -> book.key }) { index, book ->
        if (index == 0 && selection == null) Spacer(Modifier.height(16.dp))
        val rank = if (selection?.category?.isRank == true) index + 1 else null
        DiscoveryRow(book, rank, index == 0, index == books.lastIndex, onOpen)
    }
}

@Composable
internal fun DiscoveryJacket(book: Audiobook, width: Dp, modifier: Modifier = Modifier, elevation: Dp = 3.dp) {
    val colors = IdjThemeColors
    val shape = RoundedCornerShape(3.dp, 7.dp, 7.dp, 3.dp)
    val cover = modifier.width(width).aspectRatio(.73f).shadow(elevation, shape)
    if (book.cover.isBlank()) {
        Box(cover.background(colors.selectionFill), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Rounded.MenuBook, null, Modifier.size(width * .4f), tint = colors.accent)
        }
    } else NovelPoster(book.asNovelCard(), cover, corner = 3.dp, thumb = width)
}

@Composable
private fun DiscoveryLane(section: AudiobookSection, page: AudioDiscoveryPage, onOpen: (Audiobook) -> Unit) {
    val colors = IdjThemeColors
    val width = LocalLayoutMetrics.current.widthDp.coerceAtMost(520)
    val tile = if (width < 336 * LocalDensity.current.fontScale) width.dp * .31f else (width.dp * .247f).coerceIn(89.dp, 119.dp)
    LazyRow(state = page.rememberPosition("section:${section.id}"), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(section.items, key = { it.key }) { book ->
            Column(Modifier.width(tile).clickable(role = Role.Button, onClickLabel = "查看详情") { onOpen(book) }) {
                DiscoveryJacket(book, tile)
                Text(book.title, Modifier.padding(top = 8.dp), style = IdjType.workTitle, fontWeight = FontWeight.SemiBold,
                    color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val credit = book.narrator.ifBlank { book.author }
                if (credit.isNotBlank()) Text(credit, Modifier.padding(top = 2.dp), style = IdjType.meta, fontSize = 13.sp,
                    color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun DiscoveryRow(book: Audiobook, rank: Int?, first: Boolean, last: Boolean, onOpen: (Audiobook) -> Unit) {
    val colors = IdjThemeColors
    val top = if (first) 18.dp else 0.dp
    val bottom = if (last) 18.dp else 0.dp
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(top, top, bottom, bottom))
        .background(colors.surface).clickable(role = Role.Button, onClickLabel = "查看详情") { onOpen(book) }.padding(horizontal = 12.dp)) {
        if (!first) Hairline()
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (rank != null) Text(rank.toString(), Modifier.widthIn(min = 20.dp), style = IdjType.score,
                fontFamily = FontFamily.Serif, color = colors.accent)
            DiscoveryJacket(book, 51.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(book.title, style = IdjType.category, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val credit = buildList {
                    if (book.narrator.isNotBlank()) add("${book.narrator} 演播")
                    else if (book.author.isNotBlank()) add("${book.author} 著")
                    if (book.chapterCount > 0) add("${book.chapterCount} 章")
                }
                if (credit.isNotEmpty()) Text(credit.joinToString(" · "), style = IdjType.meta, fontSize = 13.sp,
                    color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(16.dp), tint = colors.tertiary)
        }
    }
}
