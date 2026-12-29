package com.iduanju.jiebudiao.audiobook

import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.core.plugin.AudiobookProgress
import com.iduanju.jiebudiao.music.M3ListenButton
import com.iduanju.jiebudiao.music.PlayerBottomSheet
import com.iduanju.jiebudiao.novel.NovelPoster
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
    onDiscover: () -> Unit,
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
    val sourceNames = app.plugins.plugins.associate { it.id to it.name }
    val enabledSources = app.plugins.audiobookPlugins().map { it.id }.toSet()
    var selectedKey by rememberSaveable { mutableStateOf(shelf.recentKeys.firstOrNull()) }
    var showFavorites by rememberSaveable { mutableStateOf(false) }
    val selected = shelf.recent.firstOrNull { it.book.key == selectedKey } ?: shelf.recent.firstOrNull()
    val columns = if (LocalLayoutMetrics.current.widthDp < 288 * LocalDensity.current.fontScale) 2 else 3
    val list = rememberLazyListState()
    val bottom = rootBottomInset()
    LaunchedEffect(shelf.recentKeys) {
        if (selectedKey !in shelf.recentKeys) selectedKey = shelf.recentKeys.firstOrNull()
    }
    val cell: @Composable RowScope.(Audiobook) -> Unit = { book ->
        val available = book.pluginId in enabledSources
        AudiobookFavoriteCell(book, shelf.progress[book.key], sourceNames[book.pluginId] ?: book.pluginId, available,
            onOpen = {
                showFavorites = false
                go(if (available) audiobookDetailRoute(book) else "audiobook/library?tab=favorites&manage=${Uri.encode(book.key)}")
            }, modifier = Modifier.weight(1f))
    }

    LazyColumn(state = list, modifier = Modifier.fillMaxSize().testTag("audiobookShelfHome"),
        contentPadding = PaddingValues(bottom = bottom + 20.dp)) {
        if (selected == null && favorites.isEmpty()) item("emptyShelf") {
            Column(Modifier.fillParentMaxHeight(.65f).fillMaxWidth().padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                val noSources = enabledSources.isEmpty()
                Icon(if (noSources) Icons.Rounded.Tune else Icons.Rounded.MenuBook, null,
                    Modifier.size(64.dp).background(colors.selectionFill, RoundedCornerShape(20.dp)).padding(16.dp), tint = colors.accent)
                Text(if (noSources) "还没有可用的听书源" else "书架还是空的", style = IdjType.sectionTitle, color = colors.text)
                if (noSources) PillButton("管理听书源", onClick = onManageSources)
                else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("搜书", icon = Icons.Rounded.Search, onClick = onSearch)
                    TextButton(onClick = onDiscover) { Text("去发现", color = colors.accent) }
                }
            }
        }
        if (selected != null) item("desk") {
            val book = selected.book
            ShelfHeading("最近收听", "历史", history = true) { go("audiobook/library?tab=history") }
            AudiobookDesk(
                lineup = shelf.recent,
                selectedProgress = selected,
                favoriteKeys = shelf.favoriteKeys,
                sourceName = sourceNames[book.pluginId] ?: book.pluginId,
                sourceAvailable = book.pluginId in enabledSources,
                noSources = enabledSources.isEmpty(),
                onSelect = { selectedKey = it },
                onOpen = { go(audiobookDetailRoute(it)) },
                onDirectory = { go(audiobookDetailRoute(book) + "?directory=true&chapter=${Uri.encode(selected.chapterId)}") },
                onManageSources = onManageSources,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (favorites.isNotEmpty()) {
            item("collectionHeader") {
                if (shelf.wall.isEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 10.dp)
                        .clip(RoundedCornerShape(16.dp)).background(colors.surface)
                        .clickable(role = Role.Button) { showFavorites = true }.heightIn(min = 56.dp).padding(horizontal = 15.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Favorite, null, Modifier.size(19.dp), tint = colors.accent)
                        Text("全部收藏", Modifier.weight(1f), style = IdjType.category, fontWeight = FontWeight.SemiBold, color = colors.text)
                        Text("${favorites.size} 本", style = IdjType.action, color = colors.secondary)
                        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), tint = colors.secondary)
                    }
                } else {
                    if (selected != null) Spacer(Modifier.height(7.dp))
                    ShelfHeading("我的收藏", "全部 ${favorites.size} 本") { showFavorites = true }
                    Spacer(Modifier.height(8.dp))
                }
            }
            favoriteRows(shelf.wall, columns, Modifier.padding(horizontal = 16.dp), cell)
        }
    }
    if (showFavorites && favorites.isNotEmpty()) PlayerBottomSheet("全部收藏", { showFavorites = false }, scroll = false) {
        val sources = remember(favorites) { favorites.map { it.pluginId }.distinct() }
        var filter by rememberSaveable(sources) { mutableStateOf("") }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { OptionChip("全部来源", filter.isEmpty(), minHeight = 36.dp) { filter = "" } }
            items(sources, key = { it }) { id ->
                OptionChip(sourceNames[id] ?: id, filter == id, minHeight = 36.dp) { filter = id }
            }
        }
        key(filter) {
            LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(vertical = 4.dp)) {
                val books = if (filter.isEmpty()) favorites else favorites.filter { it.pluginId == filter }
                favoriteRows(books, columns, Modifier, cell)
            }
        }
    }
}

@Composable
private fun ShelfHeading(title: String, action: String, history: Boolean = false, onClick: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = IdjType.navigationTitle, color = colors.text)
        Row(Modifier.clickable(role = Role.Button, onClickLabel = if (history) "收听历史" else "全部收藏", onClick = onClick)
            .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (history) Icon(Icons.Rounded.Schedule, null, Modifier.size(17.dp), tint = colors.secondary)
            Text(action, color = colors.secondary, style = IdjType.action)
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(15.dp), tint = colors.secondary)
        }
    }
}

private fun LazyListScope.favoriteRows(
    books: List<Audiobook>, columns: Int, modifier: Modifier, cell: @Composable RowScope.(Audiobook) -> Unit,
) {
    items(books.chunked(columns), key = { row -> "favorite:${row.first().key}" }) { row ->
        Row(modifier.fillMaxWidth().padding(bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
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
    val layout = LocalLayoutMetrics.current
    val coverWidth = when {
        layout.heightDp <= 450 -> 76.dp
        layout.heightDp <= 680 -> (layout.widthDp.dp * .28f).coerceAtMost(96.dp)
        else -> (layout.widthDp.dp * .298f).coerceAtMost(121.dp)
    }
    val deskHeight = coverWidth * 1.37f + 19.dp
    val stacked = layout.widthDp < 288 * LocalDensity.current.fontScale
    val progressFraction = selectedProgress.takeIf { it.durationMs > 0 }?.let {
        (it.positionMs.toFloat() / it.durationMs.toFloat()).coerceIn(0f, 1f)
    } ?: 0f

    Column(
        modifier
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, colors.selectionFill.copy(alpha = .58f), Color.Transparent),
                ),
            )
            .padding(bottom = 6.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(deskHeight)
                .pointerInput(lineup.map { it.book.key }, selectedBook.key) {
                    if (lineup.size < 2) return@pointerInput
                    var drag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { drag = 0f },
                        onHorizontalDrag = { change, amount ->
                            drag += amount
                            change.consume()
                        },
                        onDragEnd = {
                            if (kotlin.math.abs(drag) >= 24.dp.toPx()) {
                                val delta = if (drag < 0f) 1 else -1
                                onSelect(lineup[(selectedIndex + delta + lineup.size) % lineup.size].book.key)
                            }
                        },
                    )
                },
        ) {
            lineup.forEachIndexed { index, record ->
                val book = record.book
                val saved = book.key in favoriteKeys
                val center = index == selectedIndex
                val relative = when {
                    center -> 0
                    lineup.size == 2 -> index - selectedIndex
                    (index - selectedIndex + lineup.size) % lineup.size == 1 -> 1
                    else -> -1
                }
                val offset = if (lineup.size == 2) (index * 2 - 1) * .56f else relative * 1.06f
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .offset(x = coverWidth * offset, y = (-7).dp)
                        .graphicsLayer {
                            val scale = if (center) 1f else .83f
                            scaleX = scale
                            scaleY = scale
                            rotationY = -26f * relative
                            cameraDistance = 12f * density
                        }
                        .zIndex(if (center) 1f else 0f)
                        .width(coverWidth)
                        .aspectRatio(.73f)
                        .shadow(12.dp, RoundedCornerShape(8.dp))
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(
                            role = Role.Button,
                            onClickLabel = if (center) "打开《${book.title}》详情" else "查看《${book.title}》进度",
                        ) { if (center) onOpen(book) else onSelect(book.key) }
                        .semantics {
                            contentDescription = "${book.title}，${book.narrator.ifBlank { book.author }}" + if (saved) "，已收藏" else ""
                        },
                ) {
                    NovelPoster(book.asNovelCard(), Modifier.fillMaxSize(), corner = 8.dp)
                    if (saved) FavoriteRibbon(Modifier.align(Alignment.TopEnd).padding(end = coverWidth * .08f))
                }
            }
        }

        Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                selectedBook.title,
                color = colors.text,
                style = IdjType.heroTitle,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(selectedBook) },
            )
            Text(
                listOf(selectedBook.narrator.ifBlank { selectedBook.author }, sourceName, stamp)
                    .filter { it.isNotBlank() }.joinToString(" · "),
                color = colors.secondary,
                style = IdjType.meta,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            val panel = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.hairline.copy(alpha = .72f), RoundedCornerShape(18.dp))
                    .padding(start = 14.dp, top = 10.dp, end = 10.dp, bottom = 10.dp)
            val chapter: @Composable (Modifier) -> Unit = { size ->
                Column(
                    size.heightIn(min = 48.dp).clickable(enabled = sourceAvailable, role = Role.Button,
                        onClickLabel = "打开目录", onClick = onDirectory),
                    verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (sourceAvailable) Icon(Icons.Rounded.FormatListNumbered, null, Modifier.size(16.dp), tint = colors.accent)
                        Text(
                            selectedProgress.chapterTitle.ifBlank { "章节目录" },
                            color = colors.text,
                            style = IdjType.action,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (selectedProgress.durationMs > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(audioTime(selectedProgress.positionMs), color = colors.accent, style = IdjType.meta, fontWeight = FontWeight.SemiBold)
                            Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(4.dp)).background(colors.hairline)) {
                                Box(Modifier.fillMaxWidth(progressFraction).fillMaxHeight().background(colors.accent))
                            }
                            Text(
                                audioTime(selectedProgress.durationMs),
                                color = colors.tertiary,
                                style = IdjType.meta,
                            )
                        }
                    } else {
                        Text("已听至 ${audioTime(selectedProgress.positionMs)}", color = colors.accent, style = IdjType.meta)
                    }
                }
            }
            val action: @Composable () -> Unit = {
                val size = if (stacked) Modifier.fillMaxWidth() else Modifier.widthIn(min = 96.dp)
                if (!sourceAvailable) PillButton("管理听书源", size, small = true, height = 48.dp, onClick = onManageSources)
                else {
                    val label = when {
                        loading -> "取消加载"
                        playing -> "暂停"
                        current && player.error != null -> "重试"
                        else -> "继续听"
                    }
                    M3ListenButton(label, size, pause = playing || loading, capsule = true) {
                        if (current) player.toggle() else player.start(selectedProgress, rewind = false)
                    }
                }
            }
            if (stacked) {
                Column(panel, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    chapter(Modifier.fillMaxWidth())
                    action()
                }
            } else {
                Row(panel, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    chapter(Modifier.weight(1f))
                    action()
                }
            }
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
private fun FavoriteRibbon(modifier: Modifier) {
    Box(modifier.size(20.dp, 27.dp).drawBehind {
        val ribbon = Path().apply {
            moveTo(0f, 0f)
            lineTo(size.width, 0f)
            lineTo(size.width, size.height)
            lineTo(size.width / 2, size.height * .82f)
            lineTo(0f, size.height)
            close()
        }
        drawPath(ribbon, Color(0xFFFCFDFE))
    }, contentAlignment = Alignment.TopCenter) {
        Icon(Icons.Rounded.Favorite, null, Modifier.padding(top = 4.dp).size(13.dp), tint = Color(0xFF356785))
    }
}

@Composable
private fun AudiobookFavoriteCell(
    book: Audiobook,
    progress: AudiobookProgress?,
    sourceName: String,
    sourceAvailable: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IdjThemeColors
    Column(
        modifier
            .semantics { contentDescription = "${book.title}，${book.narrator.ifBlank { book.author }}" }
            .clickable(role = Role.Button, onClickLabel = "打开《${book.title}》详情", onClick = onOpen),
    ) {
        Box {
            NovelPoster(book.asNovelCard(), Modifier.fillMaxWidth().aspectRatio(.71f), corner = 7.dp)
            val status = when {
                !sourceAvailable -> "来源失效"
                progress == null -> null
                else -> progress.chapterTitle.ifBlank { "已开始" }
            }
            if (status != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .82f))))
                        .padding(top = 18.dp, bottom = 6.dp, start = 5.dp, end = 5.dp),
                ) {
                    Text(status, color = Color.White, style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Text(book.title, color = colors.text, style = IdjType.workTitle, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(
            listOf(book.narrator.ifBlank { book.author }, sourceName).filter { it.isNotBlank() }.joinToString(" · "),
            color = colors.secondary,
            style = IdjType.meta,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}
