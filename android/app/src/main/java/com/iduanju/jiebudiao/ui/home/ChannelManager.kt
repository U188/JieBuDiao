package com.iduanju.jiebudiao.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.data.HomeFolder
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.flow.collectLatest

internal val HomeTopEntry.pages: List<HomePageRef>
    get() = when (this) {
        is HomeTopEntry.Source -> listOf(page)
        is HomeTopEntry.Group -> members
        is HomeTopEntry.Folder -> members
    }

internal val HomeFolder.requiresUnlock: Boolean
    get() = locked && id !in IdjApp.instance.settings.unlockedFolderIds

internal fun HomePageRef.channelMatches(query: String): Boolean =
    label.contains(query, true) || rawLabel.contains(query, true) || kind.label.contains(query, true) ||
        HomeTypeGroup.ofPage(this)?.label?.contains(query, true) == true

internal fun channelNames(pages: List<HomePageRef>): Map<String, String> {
    val labels = pages.groupingBy { it.label }.eachCount()
    val originals = pages.groupingBy { it.rawLabel }.eachCount()
    return pages.associate { page ->
        val suffix = when {
            labels[page.label] == 1 -> ""
            page.rawLabel != page.label && originals[page.rawLabel] == 1 -> " · ${page.rawLabel}"
            else -> " · ${page.key.substringAfter(':').substringAfterLast('.')}"
        }
        page.key to page.label + suffix
    }
}

internal data class ChannelSelection(val entry: HomeTopEntry, val parent: HomeTopEntry? = null, val sorting: Boolean = false)

private data class ChannelSlot(val top: Int, val height: Int) {
    val middle get() = top + height / 2f
}

private class ChannelDrag(val token: String, val parent: HomeTopEntry?, keys: List<String>, start: Int, val handleHeight: Int) {
    val from = keys.indexOf(token)
    var to by mutableIntStateOf(from)
    var top by mutableFloatStateOf(start.toFloat())
    val order by derivedStateOf { keys.moved(from, to) }

    fun target(delta: Float, item: ChannelSlot, slot: (String) -> ChannelSlot?): Int {
        top += delta
        val direction = if (top < item.top) -1 else 1
        var target = to
        var limit = item.top
        while (target + direction in order.indices) {
            val neighbor = slot(order[target + direction]) ?: break
            if (direction < 0) {
                if (neighbor.top >= item.top || top >= neighbor.middle) break
                limit = neighbor.top
            } else {
                if (neighbor.top <= item.top || top + item.height <= neighbor.middle) break
                limit = neighbor.top + neighbor.height - item.height
            }
            target += direction
        }
        if (target == 0 && direction < 0) top = maxOf(top, limit.toFloat())
        if (target == order.lastIndex && direction > 0) top = minOf(top, limit.toFloat())
        return target
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChannelSheet(
    entries: List<HomeTopEntry>,
    allItems: List<HomePageRef>,
    currentKey: String,
    onDismiss: () -> Unit,
    onPick: (HomePageRef) -> Unit,
    onFolderSensitive: (HomeFolder, () -> Unit) -> Unit,
    onCreate: (List<String>) -> Unit,
    onEdit: (HomeFolder) -> Unit,
    onRename: (HomePageRef) -> Unit,
    onManagePassword: () -> Unit,
    onPlugins: () -> Unit,
) {
    val settings = IdjApp.instance.settings
    val colors = IdjThemeColors
    val list = rememberLazyListState()
    var searching by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var foldedOpen by remember { mutableStateOf(false) }
    var preferences by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf<ChannelSelection?>(null) }
    val expanded = remember {
        mutableStateListOf<String>().apply {
            entries.firstOrNull { it !is HomeTopEntry.Source && it.pages.any { page -> page.key == currentKey } }?.let { add(it.token) }
        }
    }
    val top = remember(entries) { entries.filterNot { it is HomeTopEntry.Source && !it.page.canHideFromHome } }
    val placed = remember(top) { top.flatMap { it.pages }.mapTo(mutableSetOf()) { it.key } }
    val hidden = remember(allItems, placed, settings.homeHidden) {
        allItems.filter { it.key !in placed && settings.isHiddenOnHome(it.key) }
    }
    val names = remember(top, hidden, settings.homeAliases, settings.unlockedFolderIds) {
        channelNames(top.filterNot { it is HomeTopEntry.Folder && it.folder.requiresUnlock }.flatMap { it.pages } + hidden)
    }
    val query = search.trim()
    val filtered = remember(top, query, settings.homeAliases, settings.unlockedFolderIds) {
        top.mapNotNull { entry ->
            when {
                query.isEmpty() || entry.title.contains(query, true) -> entry
                entry is HomeTopEntry.Folder && entry.folder.requiresUnlock -> null
                else -> {
                    val matches = entry.pages.filter { it.channelMatches(query) }
                    if (matches.isEmpty()) null else when (entry) {
                        is HomeTopEntry.Folder -> entry.copy(members = matches)
                        is HomeTopEntry.Group -> entry.copy(members = matches)
                        is HomeTopEntry.Source -> entry
                    }
                }
            }
        }
    }
    val folded = hidden.filter { it.channelMatches(query) }
    val haptics = rememberHaptics()
    val memberSlots = remember { mutableStateMapOf<String, ChannelSlot>() }
    var dragging by remember(filtered, searching) { mutableStateOf<ChannelDrag?>(null) }
    val edge = with(LocalDensity.current) { 44.dp.toPx() }
    fun slot(token: String, parent: HomeTopEntry?): ChannelSlot? {
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == (parent?.token ?: token) } ?: return null
        if (parent == null) return ChannelSlot(item.offset, item.size)
        val member = memberSlots[token] ?: return null
        return member.copy(top = item.offset + member.top)
    }
    fun moveDrag(delta: Float) {
        val drag = dragging ?: return
        val item = slot(drag.token, drag.parent) ?: return
        val target = drag.target(delta, item) { slot(it, drag.parent) }
        if (target == drag.to) return
        if (drag.parent == null && list.firstVisibleItemIndex - 1 in minOf(drag.to, target)..maxOf(drag.to, target)) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        drag.to = target
        haptics.select()
    }
    fun dragHandle(token: String, parent: HomeTopEntry? = null): Modifier? {
        if (searching || (parent?.pages?.size ?: filtered.size) < 2) return null
        return Modifier.pointerInput(token, filtered) {
            detectVerticalDragGestures(
                onDragStart = start@{
                    val item = slot(token, parent) ?: return@start
                    val keys = parent?.pages?.map { it.key } ?: filtered.map { it.token }
                    dragging = ChannelDrag(token, parent, keys, item.top, size.height)
                    haptics.select()
                },
                onDragCancel = { if (dragging?.token == token) dragging = null },
                onDragEnd = {
                    val drag = dragging
                    if (drag != null && drag.token == token) {
                        dragging = null
                        if (drag.from != drag.to) settings.moveChannel(top, drag.parent, drag.from, drag.to)
                    }
                },
            ) { change, delta -> change.consume(); moveDrag(delta) }
        }
    }
    LaunchedEffect(dragging, edge) {
        val drag = dragging ?: return@LaunchedEffect
        fun speed(): Float {
            if (slot(drag.token, drag.parent) == null) return 0f
            val layout = list.layoutInfo
            val bottom = drag.top + drag.handleHeight
            val distance = when {
                drag.to > 0 && drag.top < edge && list.canScrollBackward -> drag.top - edge
                drag.to < drag.order.lastIndex && bottom > layout.viewportEndOffset - edge && list.canScrollForward -> bottom - layout.viewportEndOffset + edge
                else -> 0f
            }
            return distance.coerceIn(-edge, edge) * 12.5f
        }
        snapshotFlow { speed() != 0f }.collectLatest { atEdge ->
            if (!atEdge) return@collectLatest
            var previous = withFrameNanos { it }
            while (dragging == drag) {
                val now = withFrameNanos { it }
                val seconds = (now - previous).coerceAtMost(50_000_000L) / 1_000_000_000f
                previous = now
                if (dragging != drag || list.scrollBy(speed() * seconds) == 0f) break
                moveDrag(0f)
            }
        }
    }
    fun endSearch() {
        search = ""
        searching = false
        list.requestScrollToItem(0)
    }
    fun access(entry: HomeTopEntry, action: () -> Unit) {
        if (entry is HomeTopEntry.Folder) onFolderSensitive(entry.folder, action) else action()
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetMaxWidth = 620.dp, containerColor = colors.bg, shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        dragHandle = { Spacer(Modifier.padding(top = 10.dp, bottom = 8.dp).size(38.dp, 4.dp).background(colors.tertiary.copy(alpha = .4f), CircleShape)) },
    ) {
        BackHandler(searching) { endSearch() }
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (searching) {
                val requester = remember { FocusRequester() }
                val focus = LocalFocusManager.current
                GlassSearchField(search, { search = it; list.requestScrollToItem(0) }, Modifier.weight(1f),
                    placeholder = "搜索频道、片源或文件夹", minHeight = 44.dp, fieldModifier = Modifier.focusRequester(requester),
                    onSearch = { focus.clearFocus() })
                GlassTextButton("取消", onClick = ::endSearch)
                LaunchedEffect(Unit) { requester.requestFocus() }
            } else {
                Text("频道管理", Modifier.weight(1f).semantics { heading() }, fontWeight = FontWeight.ExtraBold,
                    color = colors.text, fontSize = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (top.isNotEmpty() || hidden.isNotEmpty()) PlainIconButton(Icons.Rounded.Search, "搜索频道和片源") { searching = true }
                GlassTextButton("完成", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, onClick = onDismiss)
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = searching), state = list,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            val topDrag = dragging?.takeIf { it.parent == null }
            val rows = if (topDrag == null) filtered else filtered.moved(topDrag.from, topDrag.to)
            item("top-heading") {
                if (rows.isNotEmpty()) Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (query.isEmpty()) "首页顶栏" else "首页匹配", Modifier.weight(1f), color = colors.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    if (!searching) GlassTextButton("新建文件夹", icon = Icons.Outlined.CreateNewFolder, fontSize = 14.sp) { onCreate(emptyList()) }
                }
            }
            items(rows, key = { it.token }) { entry ->
                val token = entry.token
                val locked = entry is HomeTopEntry.Folder && entry.folder.requiresUnlock
                val open = !locked && entry !is HomeTopEntry.Source && (query.isNotEmpty() || token in expanded)
                val lifted = topDrag?.token == token
                val head = if (lifted || rows.first().token == token) 20.dp else 0.dp
                val foot = if (lifted || rows.last().token == token) 20.dp else 0.dp
                val shape = RoundedCornerShape(topStart = head, topEnd = head, bottomStart = foot, bottomEnd = foot)
                Column(Modifier.fillMaxWidth().zIndex(if (lifted) 1f else 0f).graphicsLayer {
                    if (lifted) {
                        translationY = topDrag.top - (slot(token, null)?.top ?: 0)
                        shadowElevation = 12.dp.toPx()
                        this.shape = shape
                    }
                }.background(if (lifted) colors.selectionFill else colors.surface, shape)) {
                    if (head == 0.dp) HorizontalDivider(Modifier.padding(start = 61.dp, end = 15.dp), color = colors.hairline)
                    ChannelRow(entry, names, currentKey, locked, open, dragHandle(token), query.isNotEmpty(),
                        onClick = {
                            access(entry) {
                                when {
                                    entry is HomeTopEntry.Source -> onPick(entry.page)
                                    query.isNotEmpty() -> {
                                        endSearch()
                                        if (token !in expanded) expanded.add(token)
                                        list.requestScrollToItem(top.indexOfFirst { it.token == token } + 1)
                                    }
                                    token in expanded -> expanded.remove(token)
                                    else -> expanded.add(token)
                                }
                            }
                        },
                        onMenu = { access(entry) { selection = ChannelSelection(top.first { it.token == token }) } },
                        onSort = { selection = ChannelSelection(entry, sorting = true) },
                    )
                    if (!open) return@Column
                    val memberDrag = dragging?.takeIf { it.parent?.token == token }
                    val members = if (memberDrag == null) entry.pages else entry.pages.moved(memberDrag.from, memberDrag.to)
                    for ((index, page) in members.withIndex()) key(page.key) {
                        val active = memberDrag?.takeIf { it.token == page.key }
                        val handle = dragHandle(page.key, entry)
                        val lift = if (active == null) Modifier else Modifier.zIndex(1f).graphicsLayer {
                            translationY = active.top - (slot(page.key, entry)?.top ?: 0)
                            shadowElevation = 6.dp.toPx()
                            this.shape = RoundedCornerShape(12.dp)
                        }.background(colors.selectionFill, RoundedCornerShape(12.dp))
                        Row(Modifier.fillMaxWidth().onPlaced { coordinates ->
                            memberSlots[page.key] = ChannelSlot(coordinates.positionInParent().y.toInt(), coordinates.size.height)
                        }.then(lift).padding(start = 30.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(24.dp).height(46.dp)) {
                                Box(Modifier.width(16.dp).height(24.dp).clip(RoundedCornerShape(bottomStart = 9.dp)).background(colors.hairline)
                                    .padding(start = 1.5.dp, bottom = 1.5.dp).clip(RoundedCornerShape(bottomStart = 8.dp)).background(colors.surface))
                                if (index < entry.pages.lastIndex) Spacer(Modifier.align(Alignment.BottomStart).size(1.5.dp, 28.dp).background(colors.hairline))
                            }
                            val name = names.getValue(page.key)
                            Row(Modifier.weight(1f).heightIn(min = 46.dp).pressClick { onPick(page) }.padding(start = 7.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                ChannelLabel(name, page.key == currentKey, nested = true)
                            }
                            PlainIconButton(Icons.Outlined.Edit, "管理片源：$name", tint = colors.secondary) {
                                selection = ChannelSelection(HomeTopEntry.Source(page), entry)
                            }
                            if (handle != null) PlainIconButton(Icons.Rounded.DragIndicator, "组内拖动排序 $name", handle, tint = colors.tertiary) {
                                selection = ChannelSelection(HomeTopEntry.Source(page), entry, sorting = true)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
            if (rows.isEmpty() && folded.isEmpty()) item("empty") {
                val empty = query.isEmpty()
                Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Icon(if (empty) Icons.Outlined.Movie else Icons.Rounded.Search, null, Modifier.size(32.dp), tint = colors.tertiary)
                    Text(if (empty) "还没有可用频道" else "没有匹配的频道", fontWeight = FontWeight.Bold, color = colors.text, fontSize = 16.sp)
                    if (empty) GlassTextButton("管理插件", onClick = onPlugins) else GlassTextButton("清除搜索") { search = "" }
                }
            }
            if (folded.isNotEmpty()) {
                val open = foldedOpen || query.isNotEmpty()
                item("hidden-heading") {
                    ChannelSection("已收起", Icons.Rounded.VisibilityOff, folded.size, open) {
                        if (query.isNotEmpty()) { endSearch(); foldedOpen = true } else foldedOpen = !foldedOpen
                    }
                }
                if (open) items(folded, key = { "hidden:${it.key}" }) { page ->
                    val radius = if (page == folded.last()) 20.dp else 0.dp
                    Row(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(bottomStart = radius, bottomEnd = radius))
                        .heightIn(min = 62.dp).padding(start = 13.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        ChannelSign(HomeTopEntry.Source(page))
                        Text(names.getValue(page.key), Modifier.weight(1f).padding(start = 12.dp), fontSize = 15.sp,
                            color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        GlassTextButton("恢复", icon = Icons.Rounded.Add, fontSize = 14.sp) { settings.setHomeHidden(page.key, false) }
                    }
                }
            }
            if (!searching) item("settings") { ChannelSection("功能与导航", Icons.Outlined.Tune) { preferences = true } }
        }
    }
    if (preferences) ChannelPreferences(onManagePassword) { preferences = false }
    selection?.let { selected ->
        ChannelActions(selected, top, onEdit, onCreate, onRename) { selection = null }
    }
}

@Composable
private fun ChannelRow(
    entry: HomeTopEntry, names: Map<String, String>, current: String, locked: Boolean, open: Boolean,
    drag: Modifier?, filtered: Boolean, onClick: () -> Unit, onMenu: () -> Unit, onSort: () -> Unit,
) {
    val colors = IdjThemeColors
    val title = if (entry is HomeTopEntry.Source) names.getValue(entry.page.key) else entry.title
    Row(Modifier.fillMaxWidth().padding(start = 13.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 64.dp).pressClick(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
            ChannelSign(entry)
            Spacer(Modifier.width(12.dp))
            ChannelLabel(title, !locked && !open && entry.pages.any { it.key == current })
            if (!locked && !filtered && entry !is HomeTopEntry.Source) {
                Text("${entry.pages.size}", Modifier.padding(start = 6.dp), fontSize = 13.sp, color = colors.secondary)
                Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, if (open) "折叠" else "展开",
                    Modifier.size(19.dp), tint = colors.secondary)
            }
        }
        PlainIconButton(Icons.Outlined.Edit, "管理频道：$title", tint = colors.secondary, onClick = onMenu)
        if (drag != null) PlainIconButton(Icons.Rounded.DragIndicator, "拖动排序 $title", drag, tint = colors.tertiary, onClick = onSort)
    }
}

@Composable
private fun RowScope.ChannelLabel(title: String, current: Boolean, nested: Boolean = false) {
    val colors = IdjThemeColors
    Text(title, Modifier.weight(1f, fill = false), fontSize = if (nested) 15.sp else 16.sp,
        fontWeight = if (nested && !current) FontWeight.Normal else FontWeight.SemiBold,
        color = if (!nested) colors.text else if (current) colors.accent else colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (current) Icon(Icons.Rounded.Equalizer, "当前频道", Modifier.padding(start = 5.dp).size(17.dp), tint = colors.accent)
}

@Composable
private fun ChannelSign(entry: HomeTopEntry) {
    val colors = IdjThemeColors
    val type = when (entry) {
        is HomeTopEntry.Folder -> null
        is HomeTopEntry.Group -> entry.group
        is HomeTopEntry.Source -> HomeTypeGroup.ofPage(entry.page)
    }
    val (icon, tint) = when {
        entry is HomeTopEntry.Folder -> (if (entry.folder.requiresUnlock) Icons.Outlined.Lock else Icons.Outlined.Folder) to colors.accent
        type == HomeTypeGroup.SHORTDRAMA -> Icons.Outlined.Bolt to if (colors.dark) Color(0xFFFFADA1) else Color(0xFFB25348)
        type == HomeTypeGroup.VIDEO -> Icons.Outlined.Theaters to colors.accent
        type == HomeTypeGroup.LIVE -> Icons.Outlined.LiveTv to colors.success
        entry is HomeTopEntry.Source && entry.page.kind == HomePageKind.CMS -> Icons.Outlined.Dns to colors.secondary
        else -> Icons.AutoMirrored.Outlined.MenuBook to if (colors.dark) Color(0xFFC5B4EF) else Color(0xFF7763A2)
    }
    Box(Modifier.size(36.dp).background(tint.copy(alpha = .12f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
    }
}

@Composable
private fun ChannelSection(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, count: Int? = null, open: Boolean = false, onClick: () -> Unit) {
    val colors = IdjThemeColors
    val radius = if (open) 0.dp else 20.dp
    Row(Modifier.fillMaxWidth().padding(top = 14.dp).background(colors.surface, RoundedCornerShape(20.dp, 20.dp, radius, radius))
        .pressClick(onClick = onClick).heightIn(min = 58.dp).padding(horizontal = 19.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = colors.secondary)
        Text(title, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        if (count != null) Text("$count", color = colors.secondary, fontSize = 13.sp)
        Spacer(Modifier.weight(1f))
        Icon(when { count == null -> Icons.AutoMirrored.Filled.KeyboardArrowRight; open -> Icons.Rounded.KeyboardArrowUp; else -> Icons.Rounded.KeyboardArrowDown },
            null, Modifier.size(18.dp), tint = colors.secondary)
    }
}
