package com.iduanju.jiebudiao.audiobook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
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
import com.iduanju.jiebudiao.ui.components.EditorialSectionHeader
import com.iduanju.jiebudiao.ui.components.Hairline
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
    val targets = if (selection != null && content.sections.isNotEmpty()) content.discoveryChoices() else session.choices
    val displayed = hashSetOf<String>()
    val rankings = content.sections.filter { targets[it.categoryId]?.category?.isRank == true }.associate { section ->
        section.id to section.items.take(3).withIndex().filter { displayed.add(it.value.key) }
    }
    val picks = session.spotlight(content, displayed)
    picks.mapTo(displayed) { it.key }
    val books = if (content.sections.isEmpty() && picks.isEmpty()) content.items else content.items.filter { displayed.add(it.key) }
    if (picks.isNotEmpty()) item("spotlight") {
        AudiobookSpotlight(picks, session.featuredKey, { session.featuredKey = it.key }, onOpen)
    }
    val hasRows = books.isNotEmpty() || content.sections.any { it.items.isNotEmpty() }
    if (selection != null && (picks.isEmpty() || hasRows || content.categories.isNotEmpty() || selection.category.children.isNotEmpty())) {
        item("category") { DiscoveryCategory(session, selection, controller) }
    }
    content.sections.forEach { section ->
        if (section.items.isEmpty()) return@forEach
        val target = targets[section.categoryId]?.let { choice ->
            if (selection == null) choice else choice.copy(parents = selection.parents + selection.category + choice.parents)
        }
        val ranking = rankings[section.id]
        val lane = if (ranking != null) emptyList() else section.items.filter { displayed.add(it.key) }
        if (ranking.isNullOrEmpty() && lane.isEmpty()) return@forEach
        item("section:${section.id}") {
            Column {
                EditorialSectionHeader(section.title, Modifier.padding(horizontal = 16.dp),
                    action = if (ranking != null) "完整榜单" else "更多", largeTargets = true,
                    onMore = target?.let { { controller.select(it) } })
                if (ranking != null) {
                    Column(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp)
                        .dropShadow(RoundedCornerShape(18.dp), audiobookPanelShadow)) {
                        ranking.forEachIndexed { index, ranked ->
                            DiscoveryRow(ranked.value, ranked.index + 1, index == 0, index == ranking.lastIndex, onOpen)
                        }
                    }
                } else DiscoveryLane(section.copy(items = lane), page, onOpen)
            }
        }
    }
    itemsIndexed(books, key = { _, book -> book.key }) { index, book ->
        if (index == 0 && selection == null) Spacer(Modifier.height(24.dp))
        val rank = if (selection?.category?.isRank == true) index + 1 else null
        Box(Modifier.padding(horizontal = 16.dp)) { DiscoveryRow(book, rank, index == 0, index == books.lastIndex, onOpen) }
    }
}

@Composable
internal fun DiscoveryJacket(book: Audiobook, width: Dp, modifier: Modifier = Modifier) {
    AudiobookJacket(book, modifier.width(width), thumb = width)
}

@Composable
private fun DiscoveryLane(section: AudiobookSection, page: AudioDiscoveryPage, onOpen: (Audiobook) -> Unit) {
    val layout = audiobookLayout()
    val tile = layout.featuredCover / 1.5f
    LazyRow(state = page.rememberPosition("section:${section.id}"), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(layout.gap)) {
        items(section.items, key = { it.key }) { book ->
            AudiobookTile(book, Modifier.width(tile), onOpen = { onOpen(book) })
        }
    }
}

@Composable
private fun DiscoveryRow(book: Audiobook, rank: Int?, first: Boolean, last: Boolean, onOpen: (Audiobook) -> Unit) {
    val colors = IdjThemeColors
    val top = if (first) 18.dp else 0.dp
    val bottom = if (last) 18.dp else 0.dp
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom))
        .background(colors.surface).clickable(role = Role.Button, onClickLabel = "查看详情") { onOpen(book) }.padding(horizontal = 14.dp)) {
        if (!first) Hairline()
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (rank != null) Text(rank.toString(), Modifier.widthIn(min = 20.dp), style = IdjType.score,
                fontFamily = FontFamily.Serif, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
            DiscoveryJacket(book, 51.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(book.title, style = audiobookListTitle,
                    color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val credit = buildList {
                    if (book.narrator.isNotBlank()) add(book.narratorCredit())
                    else if (book.author.isNotBlank()) add("${book.author} 著")
                    if (book.chapterCount > 0) add("${book.chapterCount} 章")
                }
                if (credit.isNotEmpty()) Text(credit.joinToString(" · "), style = audiobookByline,
                    color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(16.dp), tint = colors.tertiary)
        }
    }
}
