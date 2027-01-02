package com.iduanju.jiebudiao.novel

import com.iduanju.jiebudiao.ui.theme.WallRole
import com.iduanju.jiebudiao.ui.theme.homeBackground
import com.iduanju.jiebudiao.ui.theme.wallHeaderInk
import com.iduanju.jiebudiao.ui.theme.wallInk

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.iduanju.jiebudiao.core.novel.NovelHit
import com.iduanju.jiebudiao.core.plugin.PluginNovelShelfItem
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin
import kotlinx.coroutines.launch

internal enum class ShelfFilter(val label: String) { All("全部"), Reading("在读"), Local("本地") }

internal class NovelShelfState {
    val list = LazyListState()
    val finished = mutableStateMapOf<String, Int>()
    var filter by mutableStateOf(ShelfFilter.All)
    var leadKey by mutableStateOf<String?>(null)
    var managing by mutableStateOf(false)
}

private val shelfTitle = IdjType.sectionTitle.copy(fontWeight = FontWeight.Bold)
private val byline = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 18.sp)
private val bookShape = RoundedCornerShape(6.dp)
private val pageShape = RoundedCornerShape(22.dp)

@Composable
internal fun NovelShelf(
    state: NovelShelfState,
    entries: List<ShelfEntry>,
    loading: Boolean,
    loadFailed: Boolean,
    onRetry: () -> Unit,
    error: String?,
    syncNote: String,
    sourceName: (String) -> String?,
    cloud: List<Pair<String, PluginNovelShelfItem>>,
    onAdopt: (String, PluginNovelShelfItem) -> Unit,
    onContinue: (ShelfEntry) -> Unit,
    onBook: (ShelfEntry) -> Unit,
    onDelete: (List<ShelfEntry>) -> Unit,
    onImport: () -> Unit,
    onSearch: () -> Unit,
    onRank: () -> Unit,
    onSources: () -> Unit,
) {
    val colors = IdjThemeColors
    val visible = remember(entries, state.filter) {
        when (state.filter) {
            ShelfFilter.All -> entries
            ShelfFilter.Reading -> entries.filter { it.currentChapter >= 0 }
            ShelfFilter.Local -> entries.filter { it.isLocal }
        }
    }
    val started = remember(visible) { visible.filter { it.currentChapter >= 0 } }
    val leadIndex = remember(started, state.leadKey) { started.indexOfFirst { it.key == state.leadKey }.coerceAtLeast(0) }
    val lead = started.getOrNull(leadIndex) ?: visible.firstOrNull()
    val managing = state.managing
    val managementList = rememberLazyListState()
    var selectedKeys by remember { mutableStateOf(emptySet<String>()) }
    var confirming by remember { mutableStateOf(false) }
    fun changeFilter(filter: ShelfFilter) {
        state.filter = filter
        state.list.requestScrollToItem(0)
    }
    fun finish() {
        selectedKeys = emptySet()
        confirming = false
        state.managing = false
    }
    BackHandler(managing && !confirming) { finish() }
    LaunchedEffect(visible) {
        if (visible.isEmpty()) finish()
        else if (managing) selectedKeys = selectedKeys.intersect(visible.map { it.key }.toSet())
    }
    BoxWithConstraints(Modifier.fillMaxSize().homeBackground(colors.bg)) {
        val scale = LocalDensity.current.fontScale
        val inset = LocalLayoutMetrics.current.editorialPadding.coerceIn(16.dp, 20.dp)
        val gap = (maxWidth * .0475f).coerceIn(16.dp, 20.dp)
        val available = maxWidth - inset * 2
        val compact = maxWidth <= 355.dp || maxWidth <= 352.dp * scale
        val listMode = maxWidth < 310.dp || maxWidth <= 288.dp * scale
        val columns = if (listMode) 1 else ((available + gap) / (112.dp + gap)).toInt().coerceAtLeast(3)
        val cover = if (listMode) (available * .26f).coerceAtMost(90.dp) else (available - gap * (columns - 1)) / columns
        val rows = remember(visible, lead, columns, managing) {
            (if (managing) visible else visible.filterNot { it.key == lead?.key }).chunked(columns)
        }
        fun manage(entry: ShelfEntry? = null) {
            selectedKeys = if (entry == null) emptySet() else setOf(entry.key)
            managementList.requestScrollToItem(if (entry == null) 0 else visible.indexOf(entry) / columns)
            state.managing = true
        }
        val actions = entries.isNotEmpty() || cloud.isNotEmpty() || loading || loadFailed
        val tabsWidth = 112.dp * scale + maxOf(48.dp, 34.dp * scale) + if (compact) 14.dp else 22.dp
        val stacked = actions && available + 6.dp < 144.dp + tabsWidth
        val toolbar: @Composable () -> Unit = {
            val ink = colors.text.wallHeaderInk(trailing = true)
            if (actions) PlainIconButton(Icons.Rounded.Search, "搜书", tint = ink, onClick = onSearch)
            PlainIconButton(BooksIcon, "管理书源", tint = ink, onClick = onSources)
            if (actions) RoundIconButton(Icons.Rounded.Add, "导入书籍与书源", Tone.Accent, onClick = onImport)
        }
        Column(Modifier.fillMaxSize()) {
            @Composable fun ColumnScope.shelfHeading() {
                Row(Modifier.fillMaxWidth().padding(start = inset, end = inset - 6.dp, top = 10.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (managing) {
                        Text("已选 ${selectedKeys.size} 本", Modifier.weight(1f), color = colors.text.wallHeaderInk(), style = shelfTitle)
                        val all = selectedKeys.size == visible.size
                        val actionInk = colors.accent.wallHeaderInk(WallRole.Action, trailing = true)
                        GlassTextButton(if (all) "取消全选" else "全选", color = actionInk, fontSize = 14.sp) {
                            selectedKeys = if (all) emptySet() else visible.map { it.key }.toSet()
                        }
                        GlassTextButton("完成", color = actionInk, fontSize = 14.sp, onClick = ::finish)
                    } else {
                        UnderlineTabs(listOf(true, false), true, { if (it) "我的书架" else "发现" }, small = compact,
                            onSelect = { if (it) state.list.requestScrollToItem(0) else onRank() },
                            masthead = true, mastheadIndicator = false)
                        Spacer(Modifier.weight(1f))
                        if (!stacked) toolbar()
                    }
                }
                if (!managing && stacked) {
                    Row(Modifier.align(Alignment.End).padding(end = inset - 6.dp)) { toolbar() }
                }
            }
            if (managing) shelfHeading() else com.iduanju.jiebudiao.ui.home.ReportScrolled(state.list)
            val bottom = if (managing) 16.dp else rootBottomInset() + 20.dp
            LazyColumn(
                state = if (managing) managementList else state.list,
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("novel.shelf"),
                contentPadding = PaddingValues(start = inset, end = inset, bottom = bottom),
            ) {
                if (!managing) {
                    item("masthead") { ScrollingHeader(inset) { shelfHeading() } }
                    if (error != null) item { Text(error, color = colors.danger, style = byline) }
                    if (syncNote.isNotBlank()) item {
                        val warning = "未生效" in syncNote || "未同步" in syncNote
                        Text(syncNote, color = if (warning) colors.danger else colors.secondary, style = IdjType.meta,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (loadFailed) item { EmptyState("书架加载失败", actionText = "重试", onAction = onRetry) }
                    if (lead != null) item(key = "lead") {
                        ShelfDesk(lead, state.finished[lead.key] == lead.totalChapters,
                            cover * if (listMode) 1.5f else 1.4f, compact, listMode, sourceName,
                            leadIndex, started.size, { state.leadKey = started[it].key }, onBook, onContinue)
                    }
                    if (entries.isNotEmpty()) item(key = "filters") {
                        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            ShelfFilter.entries.forEach { filter ->
                                val active = state.filter == filter
                                WallCaption(filter.label, Modifier.selectable(active, role = Role.Tab) { changeFilter(filter) }
                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp).wrapContentSize(), role = if (active) WallRole.Title else WallRole.Detail,
                                    style = if (active) shelfTitle else IdjType.category,
                                    color = if (active) colors.text else colors.secondary)
                            }
                            Spacer(Modifier.weight(1f))
                            if (visible.isNotEmpty()) GlassTextButton("管理", Modifier.wallInk(WallRole.Action), fontSize = 14.sp) { manage() }
                        }
                    }
                    when {
                        loading && entries.isEmpty() -> items(2) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
                                repeat(if (listMode) 3 else columns) { PosterSkeleton(Modifier.weight(1f), aspect = .71f) }
                            }
                        }
                        entries.isEmpty() && cloud.isEmpty() && !loadFailed -> item {
                            EmptyState("书架还是空的", icon = Icons.AutoMirrored.Rounded.MenuBook)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                                GlassButton("搜书", onClick = onSearch)
                                GlassButton("导入", tone = ButtonTone.Tinted, size = ButtonSize.Large, onClick = onImport)
                            }
                        }
                        entries.isNotEmpty() && visible.isEmpty() -> item {
                            EmptyState(if (state.filter == ShelfFilter.Local) "暂无本地书籍" else "暂无在读书籍",
                                actionText = "查看全部", onAction = { changeFilter(ShelfFilter.All) })
                        }
                    }
                }
                items(rows, key = { "row|${it.first().key}" }, contentType = { "books" }) { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { entry ->
                            val checked = entry.key in selectedKeys
                            ShelfTile(entry, Modifier.weight(1f), cover, listMode, managing, checked, onClick = {
                                if (!managing) onBook(entry)
                                else selectedKeys = if (checked) selectedKeys - entry.key else selectedKeys + entry.key
                            }, onManage = { manage(entry) })
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (!managing && cloud.isNotEmpty() && state.filter == ShelfFilter.All) {
                    item(key = "cloud") { WallCaption("云端书架", Modifier.padding(bottom = 12.dp), role = WallRole.Section, style = shelfTitle, color = colors.text) }
                    items(cloud, key = { "cloud|${it.first}|${it.second.id}" }) { (pluginId, book) ->
                        Row(Modifier.fillMaxWidth().padding(bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            NovelPoster(NovelHit(book.title, book.author, book.id, book.cover), Modifier.width(56.dp).aspectRatio(.71f), thumb = 56.dp)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                WallCaption(book.title, role = WallRole.Title, style = IdjType.category, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                val meta = listOfNotNull(book.author.takeIf { it.isNotBlank() }, book.chapterIndex?.let { "第 ${it + 1} 章" })
                                if (meta.isNotEmpty()) WallCaption(meta.joinToString(" · "), style = byline, color = colors.secondary,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            GlassButton("加入", tone = ButtonTone.Tinted, size = ButtonSize.Large) { onAdopt(pluginId, book) }
                        }
                    }
                }
            }
            if (managing) {
                GlassButton(if (selectedKeys.isEmpty()) "删除所选" else "删除所选（${selectedKeys.size}）",
                    Modifier.navigationBarsPadding().padding(horizontal = inset, vertical = 10.dp).fillMaxWidth(),
                    tone = ButtonTone.Danger, size = ButtonSize.Large, enabled = selectedKeys.isNotEmpty()) { confirming = true }
            }
        }
    }
    if (confirming) {
        val targets = visible.filter { it.key in selectedKeys }
        val label = targets.singleOrNull()?.let { "《${it.book.name}》" } ?: "所选的 ${targets.size} 本书"
        GlassConfirm(onDismissRequest = { confirming = false }, title = "从书架删除$label？",
            message = "会同时清除本机缓存与阅读记录。", confirmText = "删除", destructive = true,
            onConfirm = {
                onDelete(targets)
                if (targets.size == visible.size) changeFilter(ShelfFilter.All)
                finish()
            })
    }
}

@Composable
private fun ShelfDesk(
    lead: ShelfEntry, finished: Boolean, width: Dp, compact: Boolean, listMode: Boolean, sourceName: (String) -> String?,
    index: Int, count: Int, onSwap: (Int) -> Unit, onBook: (ShelfEntry) -> Unit, onContinue: (ShelfEntry) -> Unit,
) {
    val skin = homeSkin
    val cover = skin.bookCover
    val colors = cover.colors
    val reduced = LocalReduceMotion.current
    val shadow = Shadow(18.dp, cover.shadow, offset = DpOffset(0.dp, 7.dp))
    Box(Modifier.fillMaxWidth().padding(top = 17.dp, bottom = 30.dp).cycleOnSwipe(index, count, 44.dp, onSwap)) {
        val page = Modifier.matchParentSize().padding(start = width * .22f)
        Box(page.padding(end = 5.dp).offset(y = 6.dp).graphicsLayer { rotationZ = .75f }
            .background(colors.placeholder, pageShape))
        Box(page.dropShadow(pageShape, shadow).background(cover.background, pageShape)) {
            cover.frame?.let { ink ->
                Spacer(Modifier.matchParentSize().border(1.dp, ink, pageShape).padding(4.dp)
                    .border(1.dp, ink, RoundedCornerShape(18.dp)))
            }
        }
        Crossfade(lead, animationSpec = tween(if (reduced) 0 else 300), label = "shelfLead") { entry ->
            Row(Modifier.fillMaxWidth().heightIn(min = 214.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 13.dp else 18.dp)) {
                ShelfCover(entry, width, featured = true, finished = finished && entry.key == lead.key, onClick = { onBook(entry) })
                Column(Modifier.weight(1f).padding(end = if (compact) 11.dp else 15.dp, top = 18.dp, bottom = 17.dp)) {
                    val titleSize = when { listMode -> 19; compact -> 22; else -> 24 }
                    Text(entry.book.name, Modifier.padding(end = if (count > 1) 34.dp else 0.dp),
                        style = IdjType.heroTitle, fontSize = titleSize.sp, lineHeight = (titleSize + 8).sp,
                        color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val origin = if (entry.isLocal) "本地" else sourceName(entry.sourceId)
                    val meta = listOfNotNull(entry.book.author, origin).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotEmpty()) Text(meta, Modifier.padding(top = 5.dp), style = byline,
                        color = colors.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val chapter = when {
                        entry.currentChapter >= 0 -> entry.currentChapterTitle.ifBlank { "第 ${entry.currentChapter + 1} 章" }
                        entry.totalChapters > 0 -> "全 ${entry.totalChapters} 章"
                        else -> "未读"
                    }
                    Text(chapter, Modifier.padding(top = if (compact) 12.dp else 17.dp), style = IdjType.action,
                        color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    entry.fraction?.let { fraction ->
                        Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Box(Modifier.weight(1f).height(4.dp).clip(CircleShape)
                                .background(cover.track)) {
                                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight()
                                    .background(colors.accent, CircleShape))
                            }
                            Text("${(fraction * 100).toInt()}%", style = IdjType.meta,
                                color = colors.accent)
                        }
                    }
                    GlassButton(if (entry.currentChapter >= 0) "继续阅读" else "开始阅读",
                        Modifier.padding(top = 13.dp).fillMaxWidth(),
                        colors = colors,
                        icon = if (compact) null else Icons.AutoMirrored.Rounded.MenuBook) { onContinue(entry) }
                }
            }
        }
        if (count > 1) {
            Box(Modifier.align(Alignment.TopEnd).offset(x = (-3).dp, y = (-3).dp)
                .sizeIn(minWidth = 48.dp, minHeight = 58.dp).pressClick(label = "换读下一本在读书籍") {
                    onSwap((index + 1) % count)
                }, contentAlignment = Alignment.TopCenter) {
                Column(Modifier.drawWithContent {
                    drawPath(Path().apply {
                        lineTo(size.width, 0f); lineTo(size.width, size.height)
                        lineTo(size.width / 2, size.height - 7.dp.toPx()); lineTo(0f, size.height); close()
                    }, skin.bookmark)
                    drawContent()
                }.padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Refresh, null, Modifier.size(17.dp), tint = skin.bookmarkInk)
                    Text("换读", style = IdjType.dockLabel, fontSize = 11.sp, color = skin.bookmarkInk)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfCover(entry: ShelfEntry, width: Dp, featured: Boolean = false, finished: Boolean = false, onClick: (() -> Unit)? = null) {
    val dark = IdjThemeColors.dark
    val skin = homeSkin
    val shadow = if (featured) Shadow(26.dp, if (dark) Color(0x73071725) else Color(0x30112D47), offset = DpOffset(0.dp, 12.dp))
        else Shadow(8.dp, if (dark) Color(0x47081522) else Color(0x1C173950), offset = DpOffset(0.dp, 3.dp))
    val frame = Modifier.width(width).aspectRatio(.71f)
    if (!featured || onClick == null) {
        NovelPoster(entry.book, frame.dropShadow(bookShape, shadow), thumb = width)
        return
    }
    val scope = rememberCoroutineScope()
    val light = remember(entry.key) { Animatable(1f) }
    val reduced = LocalReduceMotion.current
    Box(frame.graphicsLayer { rotationZ = -4f; rotationY = 8f; cameraDistance = 620.dp.toPx() }
        .dropShadow(bookShape, shadow).semantics { contentDescription = entry.book.name }
        .combinedClickable(onClick = onClick, onLongClick = if (reduced) null else ({
            scope.launch { light.snapTo(0f); light.animateTo(1f, tween(1550)) }
        }))) {
        Box(Modifier.matchParentSize().offset(4.dp, 5.dp).background(skin.bookCover.binding, bookShape))
        Box(Modifier.matchParentSize().offset(3.dp, 3.dp).background(skin.bookCover.pages, bookShape))
        NovelPoster(entry.book, Modifier.matchParentSize(), thumb = width)
        Spacer(Modifier.matchParentSize().clip(bookShape).drawWithCache {
            val beam = Path()
            val glow = Brush.horizontalGradient(listOf(Color.Transparent, Color(0xE6FFFACF)))
            onDrawBehind {
                val progress = light.value
                if (progress >= 1f || reduced) return@onDrawBehind
                val height = size.height * (.2f + .65f * progress)
                beam.reset()
                beam.moveTo(size.width * .76f, size.height * .57f)
                beam.lineTo(0f, height - size.height * .12f)
                beam.lineTo(0f, height + size.height * .12f)
                beam.close()
                drawPath(beam, glow, alpha = 1f - kotlin.math.abs(2f * progress - 1f))
            }
        })
        entry.fraction?.let { progress ->
            Spacer(Modifier.align(Alignment.BottomStart).offset(x = width * (.12f + .69f * progress), y = 12.dp)
                .size(13.dp, 33.dp).drawWithCache {
                    val ribbon = ribbonPath(size.width, size.height)
                    val fabric = Brush.horizontalGradient(listOf(skin.bookmarkInk, skin.bookmark, skin.bookmarkInk))
                    onDrawBehind { drawPath(ribbon, fabric) }
                })
        }
        if (finished) {
            val seal = RoundedCornerShape(4.dp)
            Text("藏書\n之印", Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 14.dp)
                .graphicsLayer { rotationZ = 8f }.background(skin.bookmark, seal)
                .border(1.5.dp, skin.bookmarkInk, seal).padding(3.dp).border(.5.dp, skin.bookmarkInk, seal).padding(3.dp),
                color = skin.bookmarkInk, fontSize = 12.sp, lineHeight = 13.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfTile(entry: ShelfEntry, modifier: Modifier, width: Dp, listMode: Boolean, managing: Boolean,
                      checked: Boolean, onClick: () -> Unit, onManage: () -> Unit) {
    val colors = IdjThemeColors
    val interaction = remember { MutableInteractionSource() }
    val touch = modifier.pressScale(interaction).combinedClickable(interaction, null,
        onLongClickLabel = "管理", onLongClick = if (managing) null else onManage, onClick = onClick)
        .semantics { if (managing) selected = checked }
    val cover: @Composable () -> Unit = {
        Box {
            ShelfCover(entry, width)
            if (managing) {
                if (checked) Box(Modifier.matchParentSize().border(3.dp, colors.accent, bookShape))
                Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(25.dp)
                    .background(if (checked) colors.accent else Color(0x85142C41), CircleShape)
                    .border(1.5.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                    if (checked) Icon(Icons.Rounded.Check, null, Modifier.size(17.dp), tint = colors.onAccent)
                }
            }
        }
    }
    val info: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            WallCaption(entry.book.name, style = IdjType.workTitle, fontWeight = FontWeight.SemiBold,
                fontSize = if (listMode) 16.sp else 15.sp, color = colors.text, role = WallRole.Title,
                maxLines = if (listMode) 2 else 1, overflow = TextOverflow.Ellipsis)
            val status = entry.fraction?.let { "${(it * 100).toInt()}%" } ?: "未读"
            val meta = when {
                entry.isLocal -> "本地 · $status"
                entry.fraction != null -> "已读 $status"
                entry.totalChapters > 0 -> "未读 · ${entry.totalChapters} 章"
                else -> status
            }
            WallCaption(meta, style = IdjType.meta, color = colors.tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (listMode) Row(touch, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        cover(); info()
    } else Column(touch, verticalArrangement = Arrangement.spacedBy(11.dp)) {
        cover(); info()
    }
}
