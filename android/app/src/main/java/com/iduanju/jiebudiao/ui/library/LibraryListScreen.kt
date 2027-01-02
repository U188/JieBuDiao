package com.iduanju.jiebudiao.ui.library

import com.iduanju.jiebudiao.ui.theme.homeBackground
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.outlined.Casino
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.LocalBottomInset
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.launch

private enum class ShelfFilter(val title: String) { All("全部"), Live("直播"), Unwatched("未看"), Watching("在看") }

@Composable
fun LibraryListScreen(onBack: () -> Unit, onOpenDetail: (String) -> Unit, onPlay: (String, Int) -> Unit) {
    val colors = IdjThemeColors
    val app = IdjApp.instance
    if (app.rememberLibrary() == null) return GlassLoadingBar()
    val haptics = rememberHaptics()
    val reduceMotion = LocalReduceMotion.current
    val scope = rememberCoroutineScope()
    val bottom = LocalBottomInset.current
    val focus = LocalFocusManager.current
    val grid = rememberLazyGridState()
    val films by remember { derivedStateOf { app.shelfFilms() } }
    var filter by rememberSaveable { mutableStateOf(ShelfFilter.All) }
    var flat by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var pending by remember { mutableStateOf(emptySet<String>()) }
    var clearAll by remember { mutableStateOf(false) }
    var draw by remember { mutableStateOf<String?>(null) }
    var linking by remember { mutableStateOf<ShelfFilm?>(null) }
    val visible = remember(films, filter, query) {
        val word = query.trim()
        films.filter { film ->
            val matches = when (filter) {
                ShelfFilter.All -> true
                ShelfFilter.Live -> film.live
                ShelfFilter.Unwatched -> !film.live && film.progress == null
                ShelfFilter.Watching -> !film.live && film.progress != null
            }
            matches && (word.isEmpty() || film.title.contains(word, true) || film.source.contains(word, true))
        }
    }
    val (rooms, videos) = remember(visible) { visible.partition { it.live } }
    fun open(film: ShelfFilm, play: Boolean) {
        film.open(play, onPlay, onOpenDetail) { linking = it }
    }
    fun back() {
        when {
            editing -> { editing = false; selectedIds = emptySet() }
            searching -> { searching = false; query = "" }
            else -> return onBack()
        }
        grid.requestScrollToItem(0)
    }
    BackHandler(editing || searching) { back() }
    LaunchedEffect(films, visible) {
        if (films.isEmpty()) {
            editing = false
            searching = false
            query = ""
            filter = ShelfFilter.All
        }
        if (visible.isEmpty()) editing = false
        if (selectedIds.isNotEmpty()) selectedIds = selectedIds.intersect(visible.map { it.id }.toSet())
    }
    Box(Modifier.fillMaxSize().homeBackground(colors.bg).statusBarsPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 1020.dp).fillMaxSize()) {
            @Composable fun LibraryHeading() {
                Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlainIconButton(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回", iconSize = 19.dp, onClick = ::back)
                    if (searching) {
                        val requester = remember { FocusRequester() }
                        GlassSearchField(query, { query = it; grid.requestScrollToItem(0) }, Modifier.weight(1f),
                            placeholder = "搜片名、直播间或来源", minHeight = 44.dp, fieldModifier = Modifier.focusRequester(requester),
                            onSearch = { focus.clearFocus() })
                        GlassTextButton("取消", onClick = ::back)
                        LaunchedEffect(Unit) { requester.requestFocus() }
                    } else {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (editing) "已选 ${selectedIds.size} / ${visible.size}" else "我的收藏", Modifier.weight(1f, fill = false),
                                color = colors.text, fontWeight = FontWeight.ExtraBold, fontSize = 23.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!editing) Text("${films.size}", Modifier.padding(start = 7.dp), color = colors.secondary, fontSize = 13.sp)
                        }
                        if (films.isNotEmpty()) {
                            if (!editing) PlainIconButton(Icons.Rounded.Search, "搜索收藏") { searching = true }
                            if (visible.isNotEmpty()) GlassTextButton(if (editing) "完成" else "管理") {
                                if (editing) back() else { editing = true; grid.requestScrollToItem(0) }
                            }
                        }
                    }
                }
            }
            if (editing || searching || visible.isEmpty()) LibraryHeading()
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val inset = when {
                    maxWidth >= 520.dp -> 24.dp
                    maxWidth < 346.dp -> 13.dp
                    else -> 16.dp
                }
                val liveOnly = !editing && videos.isEmpty()
                val liveRail = !editing && rooms.isNotEmpty() && videos.isNotEmpty()
                val wall = editing || (flat && !liveOnly)
                val edge = if (wall) inset else inset + 2.dp
                val cardWidth = (maxWidth - edge * 2 - if (rooms.size > 1) 22.dp else 0.dp).coerceAtMost(360.dp)
                val columns = if (wall) LocalLayoutMetrics.current.posterCols else if (maxWidth >= 690.dp) 2 else 1
                val shelfWidth = (maxWidth - (inset + 2.dp) * 2 - 34.dp * (columns - 1)) / columns
                val poster = (shelfWidth * .41f).coerceIn(110.dp, 159.dp)
                val slots = (1 + ((shelfWidth - poster) / 49.dp).toInt()).coerceIn(3, 7)
                val shelves = remember(videos, slots, wall) { if (wall) emptyList() else videos.chunked(slots) }
                val compact = maxWidth < 375.dp
                Column(Modifier.fillMaxSize()) {
                    @Composable fun Filters() {
                        Row(Modifier.fillMaxWidth().padding(start = inset - 5.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                                ShelfFilter.entries.forEach { choice ->
                                    val active = filter == choice
                                    Column(Modifier.widthIn(min = 46.dp).heightIn(min = 44.dp).semantics { selected = active }.pressClick {
                                        filter = choice
                                        grid.requestScrollToItem(0)
                                    }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Text(choice.title, Modifier.padding(horizontal = 7.dp), color = if (active) colors.text else colors.secondary, fontSize = 15.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                                        Spacer(Modifier.padding(top = 4.dp).size(27.dp, 2.dp).background(if (active) colors.accent else Color.Transparent, CircleShape))
                                    }
                                }
                            }
                            if (videos.isNotEmpty()) Row(Modifier.heightIn(min = 44.dp).pressClick(label = "抽一部影片") {
                                focus.clearFocus()
                                val last = videos.indexOfFirst { it.id == draw }
                                val pick = if (last < 0 || videos.size == 1) videos.indices.random()
                                else (last + (1 until videos.size).random()) % videos.size
                                val film = videos[pick]
                                val target = 1 + (if (wall) pick else pick / slots) + if (liveRail) 1 else 0
                                haptics.select()
                                draw = film.id
                                scope.launch {
                                    if (reduceMotion) grid.scrollToItem(target) else grid.animateScrollToItem(target)
                                }
                                GlassToast.show("抽到《${film.title}》")
                            }, verticalAlignment = Alignment.CenterVertically) {
                                Row(Modifier.background(colors.selectionFill, CircleShape).padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Outlined.Casino, null, Modifier.size(17.dp), tint = colors.accent)
                                    if (!compact) Text("抽一部", color = colors.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                                }
                            }
                            if (videos.isNotEmpty()) PlainIconButton(if (flat) Icons.Outlined.VideoLibrary else Icons.Filled.GridView,
                                if (flat) "切换影架" else "切换海报墙", tint = colors.secondary) {
                                flat = !flat
                                grid.requestScrollToItem(0)
                            }
                        }
                    }
                    if (visible.isEmpty()) {
                        if (!editing) Filters()
                        val liveEmpty = filter == ShelfFilter.Live && query.isBlank()
                        val empty = films.isEmpty()
                        EmptyState(when { liveEmpty -> "还没有收藏直播"; empty -> "影架还是空的"; else -> "没有匹配的收藏" }, Modifier.padding(top = 48.dp),
                            note = when {
                                liveEmpty -> "在直播播放器点星标，收藏直播间或频道。"
                                empty -> "在详情页点爱心收藏影片，在直播时点星标收藏频道。"
                                else -> "试试别的名称或来源"
                            },
                            icon = if (liveEmpty) Icons.Outlined.LiveTv else Icons.Outlined.FavoriteBorder, actionText = if (empty) null else "查看全部收藏") {
                            filter = ShelfFilter.All; query = ""; searching = false
                        }
                    } else LazyVerticalGrid(
                        GridCells.Fixed(columns), Modifier.fillMaxSize(), state = grid,
                        contentPadding = PaddingValues(start = edge, end = edge, top = if (editing) 10.dp else 0.dp,
                            bottom = bottom + if (editing) 86.dp else 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (wall) 10.dp else 34.dp),
                        verticalArrangement = Arrangement.spacedBy(if (liveOnly) 12.dp else if (wall) 16.dp else 22.dp),
                    ) {
                        if (!editing) item("masthead", span = { GridItemSpan(maxLineSpan) }) {
                            val gap = if (liveOnly) 12.dp else if (wall) 16.dp else 22.dp
                            ScrollingHeader(edge, (if (wall) 10.dp else 18.dp) - gap) {
                                if (!searching) LibraryHeading()
                                Filters()
                            }
                        }
                        if (liveRail) item("live-rail", span = { GridItemSpan(maxLineSpan) }) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(rooms, key = { it.id }) { room ->
                                    LiveFavoriteRow(room, Modifier.width(cardWidth), ::open) { pending = setOf(room.id) }
                                }
                            }
                        }
                        if (liveOnly) items(rooms, key = { it.id }) { room ->
                            LiveFavoriteRow(room, Modifier.fillMaxWidth(), ::open) { pending = setOf(room.id) }
                        }
                        if (wall) items(if (editing) visible else videos, key = { it.id }) { film ->
                            val chosen = film.id in selectedIds
                            FavoriteManageCell(film.title, film.cover, film.id, editing, chosen,
                                modifier = Modifier.then(if (!editing && draw == film.id) Modifier.border(2.dp, colors.accent, PosterShape) else Modifier),
                                source = film.source, status = film.status, live = film.live,
                                onOpenDetail = {
                                    if (editing) {
                                        haptics.tick()
                                        selectedIds = if (chosen) selectedIds - film.id else selectedIds + film.id
                                    } else open(film, false)
                                },
                                onPlay = { open(film, true) }, onRemove = { pending = setOf(film.id) })
                        } else items(shelves.size, key = { "shelf:${shelves[it].first().id}" }) { index ->
                            FavoriteShelf(shelves[index], index, slots, poster, draw,
                                onOpen = ::open, onRemove = { pending = setOf(it.id) })
                        }
                    }
                }
            }
        }
        if (editing) {
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = bottom).widthIn(max = 540.dp).fillMaxWidth()
                .padding(horizontal = 12.dp).glassSurface(CircleShape, shadowRadius = 16.dp, veil = colors.textVeil)
                .padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val all = selectedIds.size == visible.size
                GlassTextButton(if (all) "取消全选" else "全选", color = colors.text) {
                    haptics.tick()
                    selectedIds = if (all) emptySet() else visible.map { it.id }.toSet()
                }
                Spacer(Modifier.weight(1f))
                if (filter == ShelfFilter.All) GlassTextButton("清空", color = colors.danger) { clearAll = true }
                GlassButton(if (selectedIds.isEmpty()) "移出所选" else "移出 (${selectedIds.size})", tone = ButtonTone.Danger,
                    size = ButtonSize.Small, enabled = selectedIds.isNotEmpty()) { pending = selectedIds }
            }
        }
    }
    linking?.let { LiveFavoriteLinkSheet(it) { linking = null } }
    if (clearAll || pending.isNotEmpty()) {
        val count = if (clearAll) films.size else pending.size
        val verb = if (clearAll) "清空" else "移出"
        GlassConfirm(onDismissRequest = { clearAll = false; pending = emptySet() },
            title = if (clearAll) "清空全部收藏？" else "移出收藏？",
            message = "将$verb $count 项收藏，观看历史不受影响。", confirmText = "$verb $count 项", destructive = true,
            onConfirm = {
                app.removeShelfFavorites(if (clearAll) films.map { it.id }.toSet() else pending, clearAll)
                selectedIds = selectedIds - pending
                clearAll = false
                pending = emptySet()
                haptics.confirm()
                GlassToast.show("已$verb $count 项收藏")
            })
    }
}

/** Shared favorite poster cell with long-press context menu (立即播放 / 查看详情 / 移出收藏) + optional batch management chrome. */
@Composable
internal fun FavoriteManageCell(
    title: String,
    cover: String,
    seriesId: String = "",
    editing: Boolean = false,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    source: String? = null,
    status: String? = null,
    live: Boolean = false,
    channelAction: String? = null,
    onOpenDetail: () -> Unit,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
) {
    val c = IdjThemeColors
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Column(
            if (editing) {
                val checked = selected
                Modifier.semantics { this.selected = checked }.pressClick(0.97f, label = title, onClick = onOpenDetail)
            } else Modifier.pressLongClick(
                scale = 0.97f,
                label = title,
                longLabel = "收藏操作",
                onLongClick = { menu = true },
                onClick = if (live) onPlay else onOpenDetail,
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(0.75f)
                    .then(if (seriesId.isNotEmpty()) Modifier.videoPosterTransition(seriesId) else Modifier)
                    .clip(PosterShape).background(c.glass)
                    .then(if (editing && selected) Modifier.border(2.dp, c.accent, PosterShape) else Modifier),
            ) {
                if (live) EditorialCover(cover, Modifier.matchParentSize(), aspect = .75f, placeholder = Icons.Outlined.LiveTv)
                else if (source == null) AsyncImage(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else EditorialCover(cover, Modifier.matchParentSize(), aspect = .75f)
                if (live && editing) Text("直播", Modifier.align(Alignment.BottomStart).padding(5.dp).background(Color.Black.copy(.64f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp), color = Color.White, fontSize = 11.sp)
                if (!editing && status != null) {
                    Text(status, Modifier.align(Alignment.BottomEnd).padding(5.dp).background(Color.Black.copy(.64f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp), color = Color.White, fontSize = 11.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (editing) {
                    // Selection indicator (top-left)
                    Box(
                        Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp)
                            .clip(CircleShape)
                            .background(if (selected) c.accent else Color.Black.copy(0.45f))
                            .border(1.2.dp, if (selected) c.accent else Color.White.copy(0.78f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) Icon(Icons.Filled.Check, null, tint = c.onAccent, modifier = Modifier.size(14.dp))
                    }
                    Box(Modifier.align(Alignment.TopEnd).size(44.dp).pressClick(label = "移出收藏", onClick = onRemove)
                        .padding(6.dp), contentAlignment = Alignment.TopEnd) {
                        Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(22.dp)
                            .background(Color.Black.copy(.62f), CircleShape).padding(4.dp))
                    }
                }
            }
            Text(title, color = c.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (source != null) Text(source, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        FavoriteActions(menu, { menu = false }, onPlay, if (channelAction == null) onOpenDetail else null,
            onRemove, channelAction ?: "立即播放")
    }
}

@Composable
internal fun FavoriteActions(open: Boolean, close: () -> Unit, play: () -> Unit, detail: (() -> Unit)?, remove: () -> Unit, playLabel: String = "立即播放") {
    GlassMenu(open, close) {
        GlassMenuItem(playLabel, icon = Icons.Outlined.PlayArrow, staggerIndex = 0) { close(); play() }
        if (detail != null) GlassMenuItem("查看详情", icon = Icons.Outlined.Info, staggerIndex = 1) { close(); detail() }
        GlassMenuItem("移出收藏", icon = Icons.Outlined.Delete, destructive = true, staggerIndex = 2) { close(); remove() }
    }
}
