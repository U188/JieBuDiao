package com.iduanju.jiebudiao.audiobook

import com.iduanju.jiebudiao.ui.components.WallCaption
import com.iduanju.jiebudiao.ui.theme.WallRole

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

internal fun LazyListScope.discoveryBooks(
    books: List<IndexedValue<Audiobook>>, ranked: Boolean, picks: List<Audiobook>, featured: Audiobook?,
    layout: AudiobookLayout, onPick: (Audiobook) -> Unit, onOpen: (Audiobook) -> Unit,
) {
    if (featured != null) item("spotlight") {
        AudiobookSpotlight(picks, picks.indexOf(featured), onPick, onOpen)
    }
    if (ranked) {
        itemsIndexed(books, key = { _, entry -> entry.value.key }) { index, entry ->
            Box(Modifier.padding(horizontal = 16.dp).padding(top = if (index == 0) 12.dp else 0.dp)) {
                DiscoveryRow(entry.value, entry.index + 1, index == 0, index == books.lastIndex, onOpen)
            }
        }
        return
    }
    val single = layout.textOnlyReaders
    val columns = if (single) 1 else 2
    val width = if (single) 52.dp else (layout.width * .141f).coerceIn(46.dp, 62.dp)
    items((books.size + columns - 1) / columns, key = { books[it * columns].value.key }) { row ->
        val gap = when {
            row == 0 -> if (featured == null) 12.dp else 24.dp
            single -> 18.dp
            else -> 22.dp
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = gap),
            horizontalArrangement = Arrangement.spacedBy(layout.gap)) {
            repeat(columns) { column ->
                val book = books.getOrNull(row * columns + column)?.value
                if (book == null) Spacer(Modifier.weight(1f))
                else DiscoveryBook(book, width, Modifier.weight(1f)) { onOpen(book) }
            }
        }
    }
}

@Composable
private fun DiscoveryBook(book: Audiobook, width: Dp, modifier: Modifier, onOpen: () -> Unit) {
    val colors = IdjThemeColors
    Row(modifier.pressClick(onClick = onOpen), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AudiobookJacket(book, Modifier.width(width), thumb = width)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            WallCaption(book.title, color = colors.text, role = WallRole.Title, style = IdjType.workTitle, fontSize = 15.sp, lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val byline = book.narrator.ifBlank { book.author }
            if (byline.isNotBlank()) WallCaption(byline, color = colors.secondary, style = audiobookByline,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun DiscoveryRow(
    book: Audiobook, rank: Int?, first: Boolean, last: Boolean, onOpen: (Audiobook) -> Unit, source: String = "",
) {
    val colors = IdjThemeColors
    val top = if (first) 18.dp else 0.dp
    val bottom = if (last) 18.dp else 0.dp
    val width = if (rank == null) 40.dp else 51.dp
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom))
        .background(colors.surface).clickable(role = Role.Button, onClickLabel = "查看详情") { onOpen(book) }
        .padding(horizontal = if (rank == null) 0.dp else 14.dp)) {
        if (!first) Hairline()
        Row(Modifier.fillMaxWidth().padding(vertical = if (rank == null) 9.dp else 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (rank != null) Text(rank.toString(), Modifier.widthIn(min = 20.dp), style = IdjType.score,
                fontFamily = FontFamily.Serif, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = colors.accent)
            AudiobookJacket(book, Modifier.width(width), thumb = width)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(book.title, style = audiobookListTitle,
                    color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val credit = buildList {
                    if (book.narrator.isNotBlank()) add(book.narratorCredit())
                    else if (book.author.isNotBlank()) add("${book.author} 著")
                    if (book.chapterCount > 0) add("${book.chapterCount} 章")
                    if (source.isNotBlank()) add(source)
                }
                if (credit.isNotEmpty()) Text(credit.joinToString(" · "), style = audiobookByline,
                    color = colors.secondary, maxLines = if (rank == null) 3 else 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(16.dp), tint = colors.tertiary)
        }
    }
}
