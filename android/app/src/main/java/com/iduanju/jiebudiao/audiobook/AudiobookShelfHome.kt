package com.iduanju.jiebudiao.audiobook

import android.net.Uri
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.AudiobookProgress
import com.iduanju.jiebudiao.music.chartsSwipe
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.LocalHomeWallpaper
import com.iduanju.jiebudiao.ui.theme.ProvideColors
import com.iduanju.jiebudiao.ui.theme.homeSkin
import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.wallHeaderInk
import com.iduanju.jiebudiao.ui.theme.wallInk

@Composable
internal fun AudiobookShelfHome(
    enabledSources: Set<String>, onDiscover: () -> Unit, onSearch: () -> Unit, onManageSources: () -> Unit,
) {
    val go = LocalNavigate.current
    val shelf = rememberShelfItems()
    val names = rememberAudiobookSourceNames()
    val sources = remember(shelf.favorites, names) {
        shelf.favorites.associate { it.pluginId to (names[it.pluginId] ?: it.pluginId) }
    }
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf(ShelfFilter.All) }
    var source by rememberSaveable { mutableStateOf("") }
    var showSources by remember { mutableStateOf(false) }
    val selected = shelf.recent.firstOrNull { it.book.key == selectedKey } ?: shelf.recent.firstOrNull()
    val selectedBook = selected?.book
    LaunchedEffect(sources) {
        if (source !in sources || sources.size < 2) source = ""
        if (sources.size < 2) showSources = false
        if (sources.isEmpty()) category = ShelfFilter.All
    }
    val wall = remember(shelf, category, source, selectedBook) { shelf.books(category, source, selectedBook?.key) }
    val layout = audiobookLayout()
    val bottom = rootBottomInset()
    val empty = selected == null && shelf.favorites.isEmpty()
    fun manage(key: String = "") {
        go("audiobook/library?tab=favorites&source=${Uri.encode(source)}&filter=${category.name}&manage=${Uri.encode(key)}")
    }
    val style = homeSkin.audioShelf
    val background = if (LocalHomeWallpaper.current == null) style.background else null
    @Composable fun masthead() {
        AudiobookMasthead(true, { if (!it) onDiscover() }) {
            Row {
                val ink = IdjThemeColors.text.wallHeaderInk(trailing = true)
                if (shelf.recent.isNotEmpty()) PlainIconButton(Icons.Rounded.History, "收听历史", Modifier.size(48.dp), tint = ink) {
                    go("audiobook/library?tab=history")
                }
                if (!empty && enabledSources.isNotEmpty()) PlainIconButton(Icons.Rounded.Search, "搜索全部听书源",
                    Modifier.size(48.dp), tint = ink, onClick = onSearch)
            }
        }
    }
    @Composable fun desk(entry: AudiobookProgress) {
        val book = entry.book
        AudiobookDesk(shelf, entry, names[book.pluginId] ?: book.pluginId, book.pluginId in enabledSources,
            onSelect = { selectedKey = it }, onOpen = { go(audiobookDetailRoute(book)) },
            onDirectory = { go(audiobookDetailRoute(book) + "?directory=true&chapter=${Uri.encode(entry.chapterId)}") },
            onManageSources = onManageSources)
    }
    LazyColumn(Modifier.widthIn(max = 520.dp).fillMaxSize().testTag("audiobookShelfHome"),
        contentPadding = PaddingValues(bottom = bottom + 20.dp)) {
        item("masthead") {
            if (background == null) masthead() else {
                val headerHeight = remember { mutableIntStateOf(0) }
                Column(Modifier.fillMaxWidth().shelfBackdrop(background, style.wave, headerHeight)) {
                    Box(Modifier.onSizeChanged { headerHeight.intValue = it.height }) {
                        ProvideColors(style.headerColors ?: IdjThemeColors) { masthead() }
                    }
                    if (selected != null) desk(selected)
                }
            }
        }
        if (empty) item("emptyShelf") {
            val noSources = enabledSources.isEmpty()
            EmptyState(if (noSources) "还没有可用的听书源" else "书架还是空的",
                icon = if (noSources) Icons.Rounded.Tune else Icons.AutoMirrored.Rounded.MenuBook,
                actionText = if (noSources) "管理听书源" else "搜书", onAction = if (noSources) onManageSources else onSearch)
        }
        if (background == null && selected != null) item("desk") { desk(selected) }
        if (shelf.favorites.isNotEmpty()) {
            item("filters") {
                ShelfFilters(category, { category = it }, sources.size > 1, sources[source], { showSources = true }) { manage() }
            }
            if (wall.isEmpty()) item("noMatches") {
                val filtered = category != ShelfFilter.All || source.isNotEmpty()
                EmptyState(if (category == ShelfFilter.All) "暂无其他收藏" else "暂无${category.label}的收藏",
                    actionText = if (filtered) "查看全部" else null, onAction = { category = ShelfFilter.All; source = "" })
            }
            favoriteRows(wall, shelf, layout, enabledSources, names) { book ->
                if (book.pluginId in enabledSources) go(audiobookDetailRoute(book)) else manage(book.key)
            }
        }
    }
    if (showSources) LibrarySourceSheet(sources, enabledSources, source, { showSources = false }) { source = it }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShelfFilters(
    category: ShelfFilter, select: (ShelfFilter) -> Unit, multiple: Boolean, source: String?, pick: () -> Unit, manage: () -> Unit,
) {
    val colors = IdjThemeColors
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.selectableGroup()) {
            ShelfFilter.entries.forEach { filter ->
                val active = category == filter
                WallCaption(filter.label, Modifier.selectable(active, role = Role.Tab) { select(filter) }
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp).wrapContentSize().padding(horizontal = 5.dp),
                    role = if (active) WallRole.Title else WallRole.Detail,
                    color = if (active) colors.text else colors.secondary, style = if (active) audiobookHeading else IdjType.body,
                    fontSize = if (active) 19.sp else 15.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (multiple) {
                if (source == null) PlainIconButton(Icons.Rounded.Tune, "筛选收藏来源，全部来源", Modifier.size(48.dp).wallInk(), onClick = pick)
                else WallCaption(source, Modifier.widthIn(min = 48.dp, max = 72.dp).clickable(role = Role.Button, onClickLabel = "筛选收藏来源", onClick = pick)
                    .heightIn(min = 48.dp).wrapContentSize(), role = WallRole.Action, color = colors.accent, style = audiobookByline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            GlassTextButton("管理", Modifier.wallInk(WallRole.Action), fontSize = 14.sp, onClick = manage)
        }
    }
}

private fun Modifier.shelfBackdrop(background: Brush, wave: Color?, headerHeight: IntState) = drawWithCache {
    val header = headerHeight.intValue.toFloat()
    val bottom = minOf(size.height, header + 106.dp.toPx())
    val arc = Path().apply {
        addRect(Rect(0f, 0f, size.width, header))
        if (bottom > header) {
            val center = Offset(size.width * .05f, (header - 68.dp.toPx()).coerceAtLeast(0f))
            val radius = Offset(size.width * 1.09f, (bottom - center.y) * 1.02f)
            addOval(Rect(center - radius, center + radius))
        }
    }
    val origin = Offset(size.width * .1f, bottom * 1.23f)
    val stroke = Stroke(1.dp.toPx())
    val step = 14.dp.toPx()
    val ratio = bottom * 1.04f / (size.width * .72f)
    val outerRadius = kotlin.math.hypot(size.width - origin.x, origin.y / ratio)
    onDrawBehind {
        clipRect(bottom = bottom) {
            clipPath(arc) {
                drawRect(background)
                wave?.takeIf { it.alpha > 0f }?.let { ink ->
                    repeat((outerRadius / step).toInt()) { ring ->
                        val radius = (ring + 1) * step
                        drawOval(ink, topLeft = Offset(origin.x - radius, origin.y - radius * ratio),
                            size = Size(radius * 2, radius * 2 * ratio), style = stroke)
                    }
                }
            }
        }
    }
}

@Composable
private fun AudiobookDesk(
    shelf: AudiobookShelfItems, record: AudiobookProgress, source: String, available: Boolean, onSelect: (String) -> Unit,
    onOpen: () -> Unit, onDirectory: () -> Unit, onManageSources: () -> Unit,
) {
    val colors = IdjThemeColors
    val skin = homeSkin
    val layout = audiobookLayout()
    val lineup = shelf.recent
    val index = lineup.indexOf(record)
    val swap = lineup.size > 1
    val shape = RoundedCornerShape(22.dp)
    val narrow = layout.narrow
    val compact = layout.width <= 366.dp || layout.compact
    val gap = if (compact) 13.dp else 18.dp
    val inset = if (layout.short) 12.dp else 16.dp
    val actions: @Composable () -> Unit = {
        DeskChapter(record, available, onDirectory, onManageSources)
    }
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 14.dp, bottom = if (layout.short) 18.dp else 26.dp)
        .chartsSwipe(index, lineup.size) { onSelect(lineup[it].book.key) }) {
        Box(Modifier.matchParentSize().padding(start = if (narrow) 0.dp else layout.width * .07f)
            .dropShadow(shape, audiobookPanelShadow).clip(shape).background(colors.surface).drawBehind {
                drawRect(skin.audioShelf.desk ?: Brush.radialGradient(
                    listOf(colors.accent.copy(alpha = .15f), colors.accent.copy(alpha = 0f)),
                    Offset(size.width * .06f, size.height * .83f), size.width * .5f))
            })
        Column(Modifier.fillMaxWidth().padding(start = if (layout.width <= 341.dp) 8.dp else 12.dp,
            end = if (compact) 11.dp else 15.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = if (layout.short) 204.dp else 216.dp),
                horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(layout.deskCover)) {
                    lineup.forEachIndexed { position, entry -> key(entry.book.key) {
                        val depth = (position - index + lineup.size) % lineup.size
                        DeskVolume(entry, depth, entry.book.key in shelf.favoriteKeys, available) {
                            if (depth == 0) onOpen() else onSelect(entry.book.key)
                        }
                    } }
                }
                Column(Modifier.weight(1f).padding(vertical = inset)) {
                    val book = record.book
                    Column(Modifier.fillMaxWidth().clickable(enabled = available, role = Role.Button, onClickLabel = "查看详情", onClick = onOpen)
                        .heightIn(min = 48.dp).padding(top = if (narrow && swap) 48.dp else 0.dp)) {
                        Text(book.title, Modifier.padding(end = if (swap && !narrow) 36.dp else 0.dp), style = IdjType.heroTitle,
                            fontSize = if (compact) 22.sp else 24.sp, lineHeight = if (compact) 30.sp else 32.sp,
                            color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val credit = book.narratorCredit()
                            if (credit.isNotEmpty()) Text(credit, Modifier.weight(1.6f, fill = false), style = audiobookByline,
                                color = skin.audioDetail, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(source, Modifier.weight(1f, fill = false), style = audiobookByline, color = colors.secondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (!narrow) actions()
                }
            }
            if (narrow) Column(Modifier.padding(bottom = 12.dp)) { actions() }
        }
        if (swap) Box(Modifier.align(Alignment.TopEnd).width(48.dp).clickable(role = Role.Button, onClickLabel = "换听下一本，查看进度") {
            onSelect(lineup[(index + 1) % lineup.size].book.key)
        }, contentAlignment = Alignment.TopCenter) {
            val ribbon = skin.audioShelf.ribbon
            val ribbonInk = skin.audioShelf.ribbonInk
            Column(Modifier.widthIn(min = 36.dp).drawBehind { drawPath(ribbonPath(size.width, size.height), ribbon) }
                .padding(top = 9.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.GraphicEq, null, Modifier.size(20.dp), tint = ribbonInk)
                Text("换听", style = IdjType.meta, fontWeight = FontWeight.SemiBold, color = ribbonInk)
            }
        }
    }
}

@Composable
private fun DeskVolume(
    entry: AudiobookProgress, depth: Int, saved: Boolean, available: Boolean, onClick: () -> Unit,
) {
    val style = homeSkin.audioShelf
    val book = entry.book
    val layer by animateFloatAsState(depth.toFloat(), tween(if (LocalReduceMotion.current) 0 else 260), label = "shelfStack")
    AudiobookJacket(book, Modifier.fillMaxWidth().zIndex(-depth.toFloat()).graphicsLayer {
        translationX = -size.width * .02f * layer
        translationY = -size.height * .0375f * layer
        rotationZ = -5f * layer
        scaleX = 1f - .03f * layer
        scaleY = scaleX
    }.clickable(enabled = depth != 0 || available, role = Role.Button, onClickLabel = if (depth == 0) "查看详情" else "查看进度", onClick = onClick)
        .semantics { contentDescription = "${book.title}，${book.narratorCredit()}" + if (saved) "，已收藏" else "" },
        soundscape = depth == 0, featured = depth == 0) {
        if (saved) Box(Modifier.align(Alignment.TopEnd).padding(end = 10.dp).size(21.dp, 28.dp)
            .drawBehind { drawPath(ribbonPath(size.width, size.height), style.saved) }, contentAlignment = Alignment.TopCenter) {
            Icon(Icons.Rounded.Favorite, null, Modifier.padding(top = 4.dp).size(14.dp), tint = style.savedInk)
        }
    }
}

@Composable
private fun DeskChapter(record: AudiobookProgress, available: Boolean, onDirectory: () -> Unit, onManageSources: () -> Unit) {
    val colors = IdjThemeColors
    val player = IdjApp.instance.audiobookPlayer
    Column(Modifier.fillMaxWidth().clickable(enabled = available, role = Role.Button, onClickLabel = "定位章节", onClick = onDirectory)
        .heightIn(min = 48.dp).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(record.chapterTitle.ifBlank { "章节目录" }, style = IdjType.body, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = colors.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        AudiobookProgressLine(record, player.isCurrent(record), Modifier.fillMaxWidth(), bookmark = true,
            colors = homeSkin.audioShelf.progress)
    }
    if (available) BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 150.dp * LocalDensity.current.fontScale
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AudiobookListen(record.book, record, Modifier.weight(1f), compact)
            Text("目录", Modifier.clickable(role = Role.Button, onClick = onDirectory).sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .wrapContentSize(), style = IdjType.action, fontSize = 14.sp, color = homeSkin.directoryInk)
        }
    } else {
        Text("来源失效，进度已保留", style = IdjType.meta, color = colors.warning)
        PillButton("管理听书源", Modifier.fillMaxWidth(), small = true, height = 48.dp, onClick = onManageSources)
    }
}
