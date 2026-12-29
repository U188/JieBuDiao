package com.iduanju.jiebudiao.audiobook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.novel.NovelPoster
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

@Composable
fun AudiobookLibraryScreen(
    onBack: () -> Unit,
    embedded: Boolean = false,
    onDiscover: () -> Unit = {},
    onSearch: () -> Unit = {},
    initialFavorites: Boolean = false,
    initialManagedKey: String = "",
) {
    if (!embedded && !initialFavorites && initialManagedKey.isEmpty()) {
        AudiobookHistoryScreen(onBack)
        return
    }
    val app = IdjApp.instance
    val store = app.audiobookStore
    val go = LocalNavigate.current
    var favorites by rememberSaveable { mutableStateOf(initialFavorites) }
    var filter by rememberSaveable { mutableStateOf("") }
    var deleting by remember { mutableStateOf<Audiobook?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var managing by rememberSaveable { mutableStateOf(initialManagedKey.isNotEmpty()) }
    var sourceMenu by remember { mutableStateOf(false) }
    val history = store.recents
    val allBooks = if (favorites) store.favorites else remember(history) { history.map { it.book } }
    val enabled = rememberAudiobookSourceIds()
    var includeUnavailable by rememberSaveable {
        mutableStateOf(allBooks.any { it.key == initialManagedKey && it.pluginId !in enabled })
    }
    val names = rememberAudiobookSourceNames()
    val sourceIds = remember(allBooks) { allBooks.map { it.pluginId }.distinct() }
    val hiddenCount = remember(allBooks, enabled) { allBooks.count { it.pluginId !in enabled } }
    LaunchedEffect(sourceIds) { if (filter !in sourceIds) filter = "" }
    val filtered = allBooks.filter { (filter.isBlank() || filter == it.pluginId) && (includeUnavailable || it.pluginId in enabled) }
    val books = if (managing && initialManagedKey.isNotEmpty()) filtered.sortedByDescending { it.key == initialManagedKey } else filtered
    val historyList = rememberLazyListState()
    val favoriteList = rememberLazyListState()
    val bottom = rootBottomInset()
    val c = IdjThemeColors
    val hero = history.firstOrNull { it.book.pluginId in enabled }
    val columns = LocalLayoutMetrics.current.posterCols.coerceIn(3, 6)
    Column(Modifier.fillMaxSize().background(c.bg).then(if (embedded) Modifier else Modifier.statusBarsPadding()).testTag("audiobookLibrary")) {
        if (!embedded) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = IdjThemeColors.text) }
            Text("听书书架", fontWeight = FontWeight.Bold, fontSize = 22.sp, color = IdjThemeColors.text, modifier = Modifier.weight(1f))
        }
        LazyColumn(state = if (favorites) favoriteList else historyList,
            contentPadding = PaddingValues(top = 10.dp, bottom = bottom), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (embedded && hero != null && !managing) item("continue") {
                Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF25344E), Color(0xFF121722))))
                    .clickable { go(audiobookDetailRoute(hero.book)) }.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    NovelPoster(hero.book.asNovelCard(), Modifier.width(80.dp).aspectRatio(.71f), thumb = 80.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("最近在听 · ${names[hero.book.pluginId].orEmpty()}", color = Color(0xFFF2B55C), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(hero.book.title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${hero.chapterTitle} · ${audioTime(hero.positionMs)}", color = Color.White.copy(alpha = .75f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        PillButton("继续收听", tone = PillTone.White, small = true, icon = Icons.Rounded.PlayArrow) { app.audiobookPlayer.start(hero.book) }
                    }
                }
            }
            if (embedded) item("shortcuts") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    listOf(Triple(Icons.Rounded.Search, "搜书", onSearch), Triple(Icons.Rounded.Explore, "发现好书", onDiscover),
                        Triple(Icons.Rounded.Tune, "听书源", { go("plugins") })).forEach { (icon, label, action) ->
                        Column(Modifier.weight(1f).pressClick(onClick = action).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(icon, null, tint = c.text, modifier = Modifier.size(23.dp))
                            Text(label, color = c.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
                Hairline(Modifier.padding(horizontal = 16.dp))
            }
            item("tabs") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    UnderlineTabs(listOf(false, true), favorites, { if (it) "我的收藏" else "最近收听" }, small = true, onSelect = { favorites = it })
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        if (managing && initialManagedKey.isNotEmpty()) onBack() else managing = !managing
                    }) { Text(if (managing) "完成" else "管理") }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${books.size} 本", color = c.tertiary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Box {
                        TextButton(onClick = { sourceMenu = true }) {
                            Text(if (filter.isBlank()) "全部听书源" else names[filter] ?: filter)
                            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp))
                        }
                        GlassMenu(sourceMenu, { sourceMenu = false }) {
                            GlassMenuItem("全部听书源", selected = filter.isBlank()) { filter = ""; sourceMenu = false }
                            sourceIds.forEach { id -> GlassMenuItem(names[id] ?: id, selected = filter == id) { filter = id; sourceMenu = false } }
                        }
                    }
                    if (managing && !favorites && history.isNotEmpty()) TextButton(onClick = { clearing = true }) { Text("清空历史", color = c.danger) }
                }
            }
            if (hiddenCount > 0) item("unavailable") {
                Text("${hiddenCount} 本书的听书源已停用或移除", color = IdjThemeColors.secondary, modifier = Modifier.padding(horizontal = 16.dp))
                Row(Modifier.padding(horizontal = 16.dp)) {
                    TextButton(onClick = { includeUnavailable = !includeUnavailable }) { Text(if (includeUnavailable) "隐藏这些书" else "显示这些书") }
                    TextButton(onClick = { go("plugins") }) { Text("管理听书源") }
                }
            }
            if (books.isEmpty()) item("empty") {
                EmptyState(if (favorites) "把想听的书收藏起来" else "从一本好书开始",
                    note = if (favorites) "书籍详情页可加入收藏，随时回来继续听。" else "进入发现浏览听书源，或搜索书名、作者、主播。",
                    actionText = if (embedded) "发现好书" else null, onAction = onDiscover)
            }
            if (!managing) items(books.chunked(columns), key = { it.first().key }) { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { book -> Column(Modifier.weight(1f)) {
                        AudiobookShelfCell(book, Modifier.fillMaxWidth()) { go(audiobookDetailRoute(book)) }
                        Text(names[book.pluginId] ?: "源不可用", color = c.tertiary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(enabled = book.pluginId in enabled, onClick = { app.audiobookPlayer.start(book) }, contentPadding = PaddingValues(0.dp)) {
                            Text(if (store.progress(book) == null) "开始收听" else "继续收听", fontSize = 12.sp)
                        }
                    } }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            else items(books, key = { it.key }) { book ->
                val progress = history.firstOrNull { it.book.key == book.key }
                val available = book.pluginId in enabled
                Column {
                    val subtitle = listOfNotNull(names[book.pluginId] ?: book.pluginId,
                        progress?.let { "${it.chapterTitle} · ${audioTime(it.positionMs)}" },
                        if (!available) "源不可用" else null).joinToString(" · ")
                    AudiobookEditorialRow(book, subtitle) { go(audiobookDetailRoute(book)) }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(enabled = available, onClick = { app.audiobookPlayer.start(book) }) { Text(if (progress == null) "开始收听" else "继续收听") }
                        if (favorites) TextButton(onClick = { store.toggleFavorite(book) }) { Text("取消收藏") }
                        else TextButton(onClick = { deleting = book }) { Text("删除记录") }
                    }
                }
            }
        }
    }
    deleting?.let { book ->
        GlassConfirm(onDismissRequest = { deleting = null }, title = "删除收听记录", confirmText = "删除",
            message = "删除《${book.title}》的收听记录？收藏和已听章节保留，删除会随备份同步。", destructive = true,
            onConfirm = { store.removeHistory(book); deleting = null })
    }
    if (clearing) GlassConfirm(onDismissRequest = { clearing = false }, title = "清空收听历史", confirmText = "清空",
        message = "清空所有插件的收听历史？收藏和已听章节保留，删除会随备份同步。", destructive = true,
        onConfirm = { store.clearHistory(); clearing = false })
}
