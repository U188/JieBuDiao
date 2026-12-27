package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.core.hongguo.HGCelebrity
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.HomeBadge
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

@Composable
internal fun ActorPortrait(name: String, avatar: String, role: String, source: String, inset: Dp, status: Dp, onSearch: () -> Unit) {
    val colors = IdjThemeColors
    var enlarged by remember { mutableStateOf(false) }
    var loaded by remember(avatar) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxWidth + inset * 2
        val height = (width * .66f).coerceIn(232.dp, 326.dp)
        val size = if (name.length > 4) (width.value * .059f).coerceIn(21f, 34f) else (width.value * .096f).coerceIn(33f, 51f)
        Box(Modifier.requiredWidth(width).background(Brush.verticalGradient(listOf(colors.selectionFill, colors.bg)))) {
            Box(Modifier.matchParentSize().padding(end = ((width - 540.dp) * .16f).coerceAtLeast(0.dp)), contentAlignment = Alignment.CenterEnd) {
                if (!loaded) Text(name.take(1), Modifier.padding(end = width * .1f), fontSize = (height.value * .44f).sp,
                    color = colors.accent.copy(alpha = .13f), fontWeight = FontWeight.ExtraBold)
                if (avatar.isNotBlank()) AsyncImage(avatar, null, Modifier.width((width * .72f).coerceAtMost(height)).fillMaxHeight()
                    .pressClick(enabled = loaded, label = "查看${name}的写真") { enlarged = true }
                    .drawWithContent {
                        drawContent()
                        val clear = colors.bg.copy(alpha = 0f)
                        drawRect(Brush.horizontalGradient(0f to colors.bg, .32f to clear, .83f to clear, 1f to if (width > 540.dp) colors.bg else clear))
                        drawRect(Brush.verticalGradient(.78f to clear, 1f to colors.bg))
                        if (colors.dark) drawRect(colors.bg.copy(alpha = .14f))
                    }, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                    onSuccess = { loaded = true }, onError = { loaded = false })
            }
            Column(Modifier.heightIn(min = status + height).padding(start = inset + if (width >= 550.dp) width * .04f else 0.dp,
                top = status + 68.dp, bottom = 16.dp).width(width * .46f),
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                if (source.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Spacer(Modifier.size(16.dp, 2.dp).background(colors.accent, CircleShape))
                    Text(source, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = colors.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(name, Modifier.semantics { heading() }, fontSize = size.sp, lineHeight = (size * 1.27f).sp,
                    fontWeight = FontWeight.ExtraBold, color = colors.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (role.isNotBlank()) Text(role, color = colors.secondary, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (name.isNotBlank()) Row(Modifier.padding(top = 10.dp).clip(CircleShape).background(colors.accent)
                    .pressClick(onClick = onSearch).heightIn(min = 44.dp).padding(horizontal = 13.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(17.dp), tint = colors.onAccent)
                    Text("搜更多作品", color = colors.onAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    if (enlarged) GlassDialog({ enlarged = false }, title = name, contentPadding = PaddingValues(0.dp)) {
        AsyncImage(avatar, name, Modifier.fillMaxWidth().aspectRatio(1f).pressClick(label = "关闭写真") { enlarged = false }, contentScale = ContentScale.Fit)
    }
}

@Composable
internal fun ActorIntroduction(intro: String) {
    val colors = IdjThemeColors
    var expanded by rememberSaveable(intro) { mutableStateOf(false) }
    var overflow by remember(intro) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().padding(top = 9.dp)) {
        SelectionContainer {
            Text(intro, Modifier.fillMaxWidth().padding(bottom = if (expanded) 42.dp else 0.dp), color = colors.secondary,
                fontSize = 14.sp, lineHeight = 23.sp, maxLines = if (expanded) Int.MAX_VALUE else 2,
                onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow })
        }
        if (overflow || expanded) Box(Modifier.align(Alignment.BottomEnd).heightIn(min = 42.dp).pressClick { expanded = !expanded },
            contentAlignment = Alignment.BottomEnd) {
            Text(if (expanded) "收起" else "… 展开", Modifier.background(Brush.horizontalGradient(0f to colors.bg.copy(alpha = 0f),
                .28f to colors.bg)).padding(start = 20.dp), color = colors.accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 23.sp)
        }
    }
}

@Composable
internal fun ActorPartners(cast: List<HGCelebrity>, onSelect: (HGCelebrity) -> Unit) {
    val colors = IdjThemeColors
    val rail = rememberLazyListState()
    var showAll by remember { mutableStateOf(false) }
    val size = (LocalLayoutMetrics.current.widthDp.dp * .135f).coerceIn(48.dp, 66.dp)
    Column {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("合作演员", Modifier.weight(1f).semantics { heading() }, color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            if (rail.canScrollForward || rail.canScrollBackward) Row(Modifier.heightIn(min = 44.dp).pressClick { showAll = true },
                verticalAlignment = Alignment.CenterVertically) {
                Text("全部 ${cast.size}", color = colors.secondary, fontSize = 13.sp)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(17.dp), tint = colors.secondary)
            }
        }
        LazyRow(Modifier.fillMaxWidth(), state = rail) {
            itemsIndexed(cast, key = { _, person -> person.id }) { index, person ->
                Row {
                    if (index > 0) Box(Modifier.size(16.dp, size), contentAlignment = Alignment.Center) {
                        Spacer(Modifier.size(12.dp, 1.dp).background(colors.accentLine))
                    }
                    PartnerFace(person, size, Modifier.width(size + 7.dp)) { onSelect(person) }
                }
            }
        }
    }
    if (showAll) GlassBottomSheet({ showAll = false }, title = "合作演员", doneText = "关闭", scroll = true) {
        cast.chunked(4).forEach { line ->
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                line.forEach { person ->
                    PartnerFace(person, size, Modifier.weight(1f)) { showAll = false; onSelect(person) }
                }
                repeat(4 - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PartnerFace(person: HGCelebrity, size: Dp, modifier: Modifier, onClick: () -> Unit) {
    val colors = IdjThemeColors
    Column(modifier.pressClick(label = "查看${person.name}", onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(size).clip(CircleShape).background(colors.selectionFill), contentAlignment = Alignment.Center) {
            Text(person.name.take(1), color = colors.accent, fontSize = 18.sp)
            if (person.avatar.isNotBlank()) AsyncImage(person.avatar, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
        Text(person.name, color = colors.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ActorWork(film: HGSeries, rows: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = IdjThemeColors
    val cover = Modifier.continuitySharedElement("poster-${film.seriesId}")
    if (rows) {
        Row(modifier.fillMaxWidth().pressClick(onClick = onClick), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            EditorialCover(film.cover, cover.width(66.dp), aspect = .75f, radius = 10.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(film.title, color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                val meta = listOfNotNull(film.tags.take(2).joinToString(" · ").ifBlank { film.subtitle.orEmpty() }.takeIf { it.isNotBlank() },
                    film.episodeCount.takeIf { it > 0 }?.let { "$it 集" }).distinct().joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, color = colors.secondary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = colors.secondary)
        }
    } else {
        Column(modifier.pressClick(onClick = onClick), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.clip(RoundedCornerShape(14.dp))) {
                EditorialCover(film.cover, cover.fillMaxWidth(), aspect = .75f, radius = 14.dp)
                if (film.episodeCount > 0) HomeBadge("${film.episodeCount}集", Modifier.align(Alignment.BottomEnd).padding(5.dp))
            }
            Text(film.title, color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
