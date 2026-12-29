package com.iduanju.jiebudiao.audiobook

import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.core.plugin.AudiobookProgress
import com.iduanju.jiebudiao.music.PlayerBottomSheet
import com.iduanju.jiebudiao.music.chartsSwipe
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

internal class AudiobookShelfItems(history: List<AudiobookProgress>, favorites: List<Audiobook>) {
    val recent = history.take(3)
    val recentKeys = recent.map { it.book.key }
    val favoriteKeys = favorites.mapTo(mutableSetOf()) { it.key }
    val wall = favorites.filterNot { it.key in recentKeys }
    val progress = history.associateBy { it.book.key }
}

@Composable
internal fun AudiobookShelfHome(
    enabledSources: Set<String>,
    onSearch: () -> Unit,
    onManageSources: () -> Unit,
) {
    val app = IdjApp.instance
    val go = LocalNavigate.current
    val store = app.audiobookStore
    val colors = IdjThemeColors
    val history = store.recents
    val favorites = store.favorites
    val shelf = remember(history, favorites) { AudiobookShelfItems(history, favorites) }
    val sourceNames = rememberAudiobookSourceNames()
    var selectedKey by rememberSaveable { mutableStateOf(shelf.recentKeys.firstOrNull()) }
    var showFavorites by rememberSaveable { mutableStateOf(false) }
    val selected = shelf.recent.firstOrNull { it.book.key == selectedKey } ?: shelf.recent.firstOrNull()
    val layout = audiobookLayout()
    val list = rememberLazyListState()
    val bottom = rootBottomInset()
    LaunchedEffect(shelf.recentKeys) {
        if (selectedKey !in shelf.recentKeys) selectedKey = shelf.recentKeys.firstOrNull()
    }
    val cell: @Composable RowScope.(Audiobook) -> Unit = { book ->
        val available = book.pluginId in enabledSources
        val status = if (!available) "来源失效" else shelf.progress[book.key]?.chapterTitle?.substringBefore(" · ")
        AudiobookTile(book, Modifier.weight(1f), source = sourceNames[book.pluginId] ?: book.pluginId, status = status?.ifBlank { "已开始" },
            onOpen = {
                showFavorites = false
                go(if (available) audiobookDetailRoute(book) else "audiobook/library?tab=favorites&manage=${Uri.encode(book.key)}")
            })
    }

    LazyColumn(state = list, modifier = Modifier.widthIn(max = 520.dp).fillMaxSize().testTag("audiobookShelfHome"),
        contentPadding = PaddingValues(bottom = bottom + 20.dp)) {
        if (selected == null && favorites.isEmpty()) item("emptyShelf") {
            Column(Modifier.fillParentMaxHeight(.65f).fillMaxWidth().padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                val noSources = enabledSources.isEmpty()
                Icon(if (noSources) Icons.Rounded.Tune else Icons.AutoMirrored.Rounded.MenuBook, null,
                    Modifier.size(64.dp).background(colors.selectionFill, RoundedCornerShape(20.dp)).padding(16.dp), tint = colors.accent)
                Text(if (noSources) "还没有可用的听书源" else "书架还是空的", style = IdjType.sectionTitle, color = colors.text)
                if (noSources) PillButton("管理听书源", onClick = onManageSources)
                else PillButton("搜书", icon = Icons.Rounded.Search, onClick = onSearch)
            }
        }
        if (selected != null) item("desk") {
            val book = selected.book
            AudiobookDesk(
                lineup = shelf.recent,
                selectedProgress = selected,
                favoriteKeys = shelf.favoriteKeys,
                sourceName = sourceNames[book.pluginId] ?: book.pluginId,
                sourceAvailable = book.pluginId in enabledSources,
                noSources = enabledSources.isEmpty(),
                onSelect = { selectedKey = it },
                onHistory = { go("audiobook/library?tab=history") },
                onOpen = { go(audiobookDetailRoute(it)) },
                onDirectory = { go(audiobookDetailRoute(book) + "?directory=true&chapter=${Uri.encode(selected.chapterId)}") },
                onManageSources = onManageSources,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp),
            )
        }
        if (favorites.isNotEmpty()) {
            item("collectionHeader") {
                if (shelf.wall.isEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 24.dp)
                        .clip(RoundedCornerShape(16.dp)).background(colors.surface)
                        .clickable(role = Role.Button) { showFavorites = true }.heightIn(min = 56.dp).padding(horizontal = 15.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Favorite, null, Modifier.size(19.dp), tint = colors.accent)
                        Text("全部收藏", Modifier.weight(1f), style = audiobookListTitle, color = colors.text)
                        Text("${favorites.size} 本", style = IdjType.meta, color = colors.tertiary)
                        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), tint = colors.secondary)
                    }
                } else {
                    EditorialSectionHeader("我的收藏", Modifier.padding(horizontal = 16.dp), "全部 ${favorites.size} 本", largeTargets = true) { showFavorites = true }
                    Spacer(Modifier.height(4.dp))
                }
            }
            val columns = if (selected == null) layout.gridColumns else layout.wallColumns
            val maxWidth = if (selected == null) layout.width else layout.deskCover / 1.42f * columns + layout.gap * (columns - 1)
            favoriteRows(shelf.wall, columns, layout.gap,
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).wrapContentWidth().widthIn(max = maxWidth), cell)
        }
    }
    if (showFavorites && favorites.isNotEmpty()) PlayerBottomSheet("全部收藏", { showFavorites = false }, scroll = false) {
        val sources = remember(favorites) { favorites.map { it.pluginId }.distinct() }
        var filter by rememberSaveable(sources) { mutableStateOf("") }
        if (sources.size > 1) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { OptionChip("全部来源", filter.isEmpty(), minHeight = 48.dp) { filter = "" } }
            items(sources, key = { it }) { id ->
                OptionChip(sourceNames[id] ?: id, filter == id, minHeight = 48.dp) { filter = id }
            }
        }
        key(filter) {
            val books = remember(favorites, filter) {
                if (filter.isEmpty()) favorites else favorites.filter { it.pluginId == filter }
            }
            LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(vertical = 4.dp)) {
                favoriteRows(books, layout.gridColumns, layout.gap, Modifier, cell)
            }
        }
    }
}

@Composable
private fun DeskHeading(stamp: String, narrow: Boolean, onHistory: () -> Unit) {
    val colors = IdjThemeColors
    val title: @Composable () -> Unit = {
        Text("最近收听", Modifier.semantics { heading() }, style = audiobookHeading, color = colors.text)
    }
    val time: @Composable (Modifier) -> Unit = { modifier ->
        Text(stamp, modifier, style = IdjType.meta, color = colors.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = if (narrow) 14.dp else 16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (narrow) Column(Modifier.weight(1f).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            title()
            if (stamp.isNotBlank()) time(Modifier)
        } else {
            title()
            if (stamp.isNotBlank()) {
                Spacer(Modifier.size(1.dp, 14.dp).background(colors.hairline))
                time(Modifier.weight(1f))
            } else Spacer(Modifier.weight(1f))
        }
        Row(Modifier.clickable(role = Role.Button, onClickLabel = "收听历史", onClick = onHistory)
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Rounded.Schedule, null, Modifier.size(16.dp), tint = colors.tertiary)
            Text("历史", color = colors.tertiary, style = IdjType.meta)
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(15.dp), tint = colors.tertiary)
        }
    }
}

private fun LazyListScope.favoriteRows(
    books: List<Audiobook>, columns: Int, gap: Dp, modifier: Modifier, cell: @Composable RowScope.(Audiobook) -> Unit,
) {
    val rows = books.chunked(columns)
    items(rows, key = { row -> "favorite:${row.first().key}" }) { row ->
        Row(modifier.fillMaxWidth().padding(bottom = if (row === rows.last()) 0.dp else 26.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
            row.forEach { book -> cell(book) }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun AudiobookDesk(
    lineup: List<AudiobookProgress>,
    selectedProgress: AudiobookProgress,
    favoriteKeys: Set<String>,
    sourceName: String,
    sourceAvailable: Boolean,
    noSources: Boolean,
    onSelect: (String) -> Unit,
    onHistory: () -> Unit,
    onOpen: (Audiobook) -> Unit,
    onDirectory: () -> Unit,
    onManageSources: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IdjThemeColors
    val selectedIndex = lineup.indexOf(selectedProgress)
    val selectedBook = selectedProgress.book
    val player = IdjApp.instance.audiobookPlayer
    val current = player.isCurrent(selectedProgress)
    val playing = current && player.playing
    val loading = current && player.loading
    val stamp = when {
        loading -> "加载中"
        playing -> "正在收听"
        current && player.error == null -> "已暂停"
        selectedProgress.updatedAtMs > 0 -> DateUtils.getRelativeTimeSpanString(selectedProgress.updatedAtMs,
            System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
        else -> ""
    }
    val layout = audiobookLayout()
    val short = layout.short
    val coverWidth = layout.deskCover
    val shape = RoundedCornerShape(24.dp)
    Column(modifier.dropShadow(shape, audiobookPanelShadow).clip(shape).background(colors.surface)
        .border(1.dp, colors.hairline.copy(alpha = if (colors.dark) .9f else .45f), shape)
        .padding(top = if (short) 0.dp else 5.dp)) {
        DeskHeading(stamp, layout.narrow, onHistory)
        Box(Modifier.fillMaxWidth().height(coverWidth / .73f + if (short) 29.dp else 33.dp).deskLight(selectedIndex)
            .chartsSwipe(selectedIndex, lineup.size) { onSelect(lineup[it].book.key) }, contentAlignment = Alignment.BottomCenter) {
            lineup.forEachIndexed { index, record ->
                val book = record.book
                val center = index == selectedIndex
                val side = when {
                    center -> 0
                    lineup.size == 2 -> index - selectedIndex
                    (index - selectedIndex + lineup.size) % lineup.size == 1 -> 1
                    else -> -1
                }
                key(book.key) {
                    DeskVolume(book, coverWidth, side, lineup.size == 2, index, book.key in favoriteKeys, !center || sourceAvailable) {
                        if (center) onOpen(book) else onSelect(book.key)
                    }
                }
            }
        }
        Column(Modifier.padding(horizontal = if (layout.width <= 345.dp) 14.dp else 16.dp)
            .padding(top = if (short) 10.dp else 12.dp, bottom = if (short) 14.dp else 17.dp)) {
            AudiobookLead(selectedBook, selectedBook.narratorCredit(), sourceName, onOpen, selectedProgress,
                if (sourceAvailable) null else onManageSources)
            Hairline(Modifier.padding(top = if (short) 9.dp else 12.dp))
            DeskChapter(selectedProgress, current, sourceAvailable, onDirectory)
            if (!sourceAvailable) {
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WarningAmber, null, Modifier.size(15.dp), tint = colors.warning)
                    val reason = if (noSources) "暂无可用听书源" else "来源失效"
                    Text("$reason，进度已保留", color = colors.warning, style = IdjType.meta, modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun DeskVolume(
    book: Audiobook, width: Dp, side: Int, pair: Boolean, index: Int, saved: Boolean, enabled: Boolean, onClick: () -> Unit,
) {
    val center = side == 0
    val offset = if (pair) (index * 2 - 1) * (if (center) .27f else .52f) else side * .66f
    val duration = if (LocalReduceMotion.current) 0 else 320
    val shift = animateFloatAsState(offset, tween(duration), label = "deskShift")
    val turn = animateFloatAsState(side.toFloat(), tween(duration), label = "deskTurn")
    val depth = animateFloatAsState(if (center) 0f else 1f, tween(duration), label = "deskDepth")
    AudiobookJacket(book, Modifier.width(width).zIndex(if (center) 1f else 0f).graphicsLayer {
        transformOrigin = TransformOrigin(.5f, .85f)
        translationX = size.width * shift.value
        translationY = -15.dp.toPx() - size.height * .06f * depth.value
        rotationY = -turn.value * (if (pair) 25f else 29f)
        rotationZ = turn.value * (if (pair) 8f else 9f)
        scaleX = 1f - depth.value * (if (pair) .3f else .33f)
        scaleY = scaleX
        cameraDistance = 850f * density
    }.clickable(enabled = enabled, role = Role.Button, onClickLabel = if (center) "打开详情" else "查看进度", onClick = onClick)
        .semantics {
            contentDescription = "${book.title}，${book.narrator.ifBlank { book.author }}" + if (saved) "，已收藏" else ""
        }, featured = true) {
        if (!center) Spacer(Modifier.matchParentSize().background(Color(0x301D3546)))
        if (saved) FavoriteRibbon(Modifier.align(if (side < 0) Alignment.TopStart else Alignment.TopEnd).padding(horizontal = width * .08f))
    }
}

@Composable
private fun DeskChapter(progress: AudiobookProgress, current: Boolean, available: Boolean, onDirectory: () -> Unit) {
    val colors = IdjThemeColors
    val player = IdjApp.instance.audiobookPlayer
    val live = current && !player.loading && player.error == null
    Column(Modifier.fillMaxWidth().clickable(enabled = available, role = Role.Button, onClickLabel = "打开目录", onClick = onDirectory)
        .heightIn(min = 48.dp).padding(top = 10.dp, bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(progress.chapterTitle, Modifier.weight(1f), style = audiobookListTitle,
                color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (available) {
                Icon(Icons.Rounded.FormatListNumbered, null, Modifier.size(17.dp), tint = colors.accent)
                Text("目录", style = IdjType.action, color = colors.accent)
            }
        }
        AudiobookProgressLine(progress, live, Modifier.fillMaxWidth(), bookmark = true)
    }
}

@Composable
private fun Modifier.deskLight(index: Int): Modifier {
    val colors = IdjThemeColors
    val (wash, shade) = when (index) {
        1 -> Color(0xFFEBBF94) to Color(0xFF996458)
        2 -> Color(0xFF7E99DB) to Color(0xFF465E95)
        else -> Color(0xFF79B7AE) to Color(0xFF265966)
    }
    return drawWithCache {
        val width = size.width
        val height = size.height
        val light = Brush.radialGradient(0f to shade, .58f to wash.copy(alpha = .57f), 1f to wash.copy(alpha = 0f),
            center = Offset(width / 2f, height * .98f), radius = height * .93f)
        val halo = Offset(width / 2f, height * .18f + width * .43f)
        val leaf = Path().apply {
            moveTo(0f, height * .7f)
            quadraticTo(width * .28f, height * .72f, width * .5f, height * .87f)
            quadraticTo(width * .72f, height * .72f, width, height * .7f)
            lineTo(width, height)
            lineTo(0f, height)
            close()
        }
        val edge = Brush.verticalGradient(listOf(colors.surface, shade), height * .7f, height)
        val glow = if (colors.dark) .35f else 1f
        onDrawBehind {
            drawRect(light, alpha = if (colors.dark) .54f else 1f)
            drawCircle(Color.White, width * .43f, halo, alpha = .13f * glow)
            drawCircle(Color.White, width * .43f, halo, alpha = .5f * glow, style = Stroke(1.dp.toPx()))
            drawCircle(Color.White, width * .43f + 10.dp.toPx(), halo, alpha = .25f * glow, style = Stroke(1.dp.toPx()))
            repeat(3) { layer -> translate(top = height * .03f * layer) { drawPath(leaf, edge) } }
            translate(top = height * .095f) { drawPath(leaf, colors.surface) }
        }
    }
}

@Composable
private fun FavoriteRibbon(modifier: Modifier) {
    Box(modifier.size(20.dp, 27.dp).drawBehind {
        drawPath(ribbonPath(size.width, size.height), Color(0xFFFCFDFE))
    }, contentAlignment = Alignment.TopCenter) {
        Icon(Icons.Rounded.Favorite, null, Modifier.padding(top = 4.dp).size(13.dp), tint = Color(0xFF356785))
    }
}
