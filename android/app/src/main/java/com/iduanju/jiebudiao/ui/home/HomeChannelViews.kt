package com.iduanju.jiebudiao.ui.home

import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.iduanju.jiebudiao.ui.components.*
import dev.chrisbanes.haze.hazeSource

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.runtime.*
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.cms.CMSSite
import com.iduanju.jiebudiao.core.hongguo.HGRankGenre
import com.iduanju.jiebudiao.core.hongguo.HGRankSub
import com.iduanju.jiebudiao.core.hongguo.HGSeries
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.Routes
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 「筛选」 and the channel chevron open the same 频道 sheet. */
internal val HomeChannelSheetOpen = mutableStateOf(false)

/** Sub-tab chosen from the 频道 sheet, per home page label. */
object HomeSubSel { val map = androidx.compose.runtime.mutableStateMapOf<String, Int>() }
/** One-shot request from another tab (我的 → 漫画) to show a home source page. */
object HomeJump { var label by androidx.compose.runtime.mutableStateOf<String?>(null) }

private enum class HomeChannelBucket(val label: String) {
    SHORTDRAMA("短剧插件"),
    VIDEO("长视频插件"),
    LIVE("直播"),
    CMS("采集站"),
    BUILTIN("内置与功能"),
    OTHER("其他片源"),
}
private fun homeBucketOf(item: HomePageRef): HomeChannelBucket = when (item.kind) {
    HomePageKind.CMS -> HomeChannelBucket.CMS
    HomePageKind.PLUGIN -> when ((item.target as? PluginStore.Installed)?.type) {
        "shortdrama" -> HomeChannelBucket.SHORTDRAMA
        "video" -> HomeChannelBucket.VIDEO
        "live" -> HomeChannelBucket.LIVE
        else -> HomeChannelBucket.OTHER
    }
    HomePageKind.BUILTIN, HomePageKind.FEATURE -> HomeChannelBucket.BUILTIN
}

private fun homeBucketIcon(b: HomeChannelBucket): ImageVector = when (b) {
    HomeChannelBucket.SHORTDRAMA -> Icons.Outlined.Bolt
    HomeChannelBucket.VIDEO -> Icons.Outlined.Movie
    HomeChannelBucket.LIVE -> Icons.Outlined.LiveTv
    HomeChannelBucket.CMS -> Icons.Outlined.Dns
    HomeChannelBucket.BUILTIN -> Icons.Outlined.Widgets
    HomeChannelBucket.OTHER -> Icons.Outlined.Extension
}

// Editorial/Porcelain: one champagne-gold voice for every bucket glyph
// (no rainbow tints); live keeps the danger red as a status colour.
private fun homeBucketTint(c: com.iduanju.jiebudiao.ui.theme.IdjColors, b: HomeChannelBucket): Color = when (b) {
    HomeChannelBucket.LIVE -> c.danger
    else -> c.accent
}

/** Scheme B Channel-Folded Workbench for Home Tab Management: 3-card overview + collapsible type buckets + focused top-bar reorder. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun ChannelSheet(
    allItems: List<HomePageRef>,
    visibleItems: List<HomePageRef>,
    currentKey: String,
    onDismiss: () -> Unit,
    onPickKey: (String, Int?) -> Unit,
    onFolderSensitive: ((com.iduanju.jiebudiao.data.HomeFolder, () -> Unit) -> Unit)? = null,
    onFolderEnableLock: ((com.iduanju.jiebudiao.data.HomeFolder, () -> Unit) -> Unit)? = null,
    onManageFallbackPassword: (() -> Unit)? = null,
    fallbackPasswordSet: Boolean = false,
) {
    val c = IdjThemeColors
    val settings = IdjApp.instance.settings
    var manageMode by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("全部") } // 全部 | 首页显示 | 已收起
    val collapsedBuckets = remember { mutableStateListOf<HomeChannelBucket>() }
    val autoCollapsedBuckets = remember { mutableStateListOf<HomeChannelBucket>() }
    var featuresExpanded by remember { mutableStateOf(false) }

    val hiddenItems = remember(allItems, settings.homeHidden) { allItems.filter { settings.isHiddenOnHome(it.key) } }
    val importedItems = remember(allItems) { allItems.filter { it.kind.isImported } }
    val importedVisibleCount = remember(importedItems, settings.homeHidden) { importedItems.count { !settings.isHiddenOnHome(it.key) } }

    val q = search.trim()
    fun matches(item: HomePageRef): Boolean {
        val bk = homeBucketOf(item)
        if (q.isNotEmpty() && !item.label.contains(q, true) && !item.kind.label.contains(q, true) && !bk.label.contains(q, true)) {
            return false
        }
        return when (filter) {
            "首页显示" -> !settings.isHiddenOnHome(item.key)
            "已收起" -> settings.isHiddenOnHome(item.key)
            else -> true
        }
    }

    val filteredAll = remember(allItems, q, filter, settings.homeHidden) { allItems.filter(::matches) }
    val filteredVisible = remember(visibleItems, q, settings.homeHidden) {
        visibleItems.filter { item ->
            val bk = homeBucketOf(item)
            q.isEmpty() || item.label.contains(q, true) || item.kind.label.contains(q, true) || bk.label.contains(q, true)
        }
    }
    val topEntries = remember(allItems, settings.homeFolders, settings.homeOrder, settings.homeHidden) { homeTopBarEntries(allItems) }
    val filteredTop = remember(topEntries, q) {
        if (q.isEmpty()) topEntries else topEntries.filter { entry ->
            when (entry) {
                is HomeTopEntry.Source -> entry.page.label.lowercase().contains(q.lowercase())
                is HomeTopEntry.Folder -> entry.folder.name.lowercase().contains(q.lowercase()) || entry.members.any { it.label.lowercase().contains(q.lowercase()) }
                is HomeTopEntry.Group -> entry.group.label.lowercase().contains(q.lowercase()) || entry.members.any { it.label.lowercase().contains(q.lowercase()) }
            }
        }
    }
    val grouped = remember(filteredAll) { filteredAll.groupBy(::homeBucketOf) }
    val activeBuckets = remember(grouped) { HomeChannelBucket.entries.filter { !grouped[it].isNullOrEmpty() } }

    LaunchedEffect(activeBuckets, allItems.size) {
        for (bk in activeBuckets) {
            if ((grouped[bk]?.size ?: 0) > 8 && bk !in autoCollapsedBuckets) {
                autoCollapsedBuckets.add(bk)
                if (bk !in collapsedBuckets) collapsedBuckets.add(bk)
            }
        }
    }

    GlassBottomSheet(onDismiss, title = "频道管理", doneText = "完成", scroll = true) {
        Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ChannelOverviewStrip(
                visibleCount = visibleItems.size,
                totalCount = allItems.size,
                hiddenCount = hiddenItems.size,
                importedVisibleCount = importedVisibleCount,
                importedTotalCount = importedItems.size,
                manageMode = manageMode,
                filter = filter,
                onTapVisible = {
                    manageMode = false
                    filter = if (filter == "首页显示") "全部" else "首页显示"
                },
                onTapHidden = {
                    manageMode = false
                    filter = if (filter == "已收起") "全部" else "已收起"
                },
                onTapImported = { manageMode = !manageMode },
            )

            ContinuityCapsuleTabs(
                items = listOf(false, true),
                selected = manageMode,
                label = { if (it) "顶栏排序 (${visibleItems.size})" else "频道工作台 (${allItems.size})" },
                onSelect = { manageMode = it },
            )

            GlassSearchField(search, { search = it }, Modifier.fillMaxWidth(), placeholder = "搜索频道、片源或分组…")

            if (!manageMode) {
                ChannelWorkbenchBody(
                    allItems = allItems,
                    visibleItems = visibleItems,
                    hiddenItems = hiddenItems,
                    grouped = grouped,
                    activeBuckets = activeBuckets,
                    currentKey = currentKey,
                    q = q,
                    filter = filter,
                    onFilterChange = { filter = it },
                    onResetFilter = { search = ""; filter = "全部" },
                    collapsedBuckets = collapsedBuckets,
                    featuresExpanded = featuresExpanded,
                    onToggleFeaturesExpanded = { featuresExpanded = !featuresExpanded },
                    onPickKey = { key, sub ->
                        if (settings.isHiddenOnHome(key)) settings.setHomeHidden(key, false)
                        onPickKey(key, sub)
                    },
                    onPinToTop = { key ->
                        val topToken = topEntries.firstOrNull { entry ->
                            when (entry) {
                                is HomeTopEntry.Source -> entry.page.key == key
                                is HomeTopEntry.Folder -> entry.members.any { it.key == key }
                                is HomeTopEntry.Group -> entry.members.any { it.key == key }
                            }
                        }?.token ?: key
                        settings.pinTopBarToken(topToken, topEntries.map { it.token })
                    },
                    onFolderSensitive = onFolderSensitive,
                    onFolderEnableLock = onFolderEnableLock,
                    onManageFallbackPassword = onManageFallbackPassword,
                    fallbackPasswordSet = fallbackPasswordSet,
                )
            } else {
                val topEntries = homeTopBarEntries(allItems)
                val filteredTop = if (q.isEmpty()) topEntries else topEntries.filter { entry ->
                    when (entry) {
                        is HomeTopEntry.Source -> entry.page.label.lowercase().contains(q)
                        is HomeTopEntry.Folder -> entry.folder.name.lowercase().contains(q) ||
                            entry.members.any { it.label.lowercase().contains(q) }
                        is HomeTopEntry.Group -> entry.group.label.lowercase().contains(q.lowercase()) ||
                            entry.members.any { it.label.lowercase().contains(q.lowercase()) }
                    }
                }
                ChannelOrderBody(
                    topEntries = topEntries,
                    filteredTop = filteredTop,
                    hiddenItems = hiddenItems,
                    importedItems = importedItems,
                    onJumpToHiddenWorkbench = {
                        manageMode = false
                        filter = "已收起"
                    },
                )
            }
        }
    }
}
@Composable
private fun ChannelOverviewStrip(
    visibleCount: Int,
    totalCount: Int,
    hiddenCount: Int,
    importedVisibleCount: Int,
    importedTotalCount: Int,
    manageMode: Boolean,
    filter: String,
    onTapVisible: () -> Unit,
    onTapHidden: () -> Unit,
    onTapImported: () -> Unit,
) {
    val c = IdjThemeColors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChannelStatTile(
            modifier = Modifier.weight(1f),
            label = "首页显示",
            value = "$visibleCount",
            suffix = "/$totalCount",
            dotColor = if (visibleCount > 0) c.ok else c.tertiary,
            active = !manageMode && filter == "首页显示",
            onClick = onTapVisible,
        )
        ChannelStatTile(
            modifier = Modifier.weight(1f),
            label = "已收起",
            value = "$hiddenCount",
            suffix = "",
            dotColor = if (hiddenCount > 0) c.accentWarm else c.tertiary,
            valueColor = if (hiddenCount > 0) c.accentWarm else c.text,
            active = !manageMode && filter == "已收起",
            onClick = onTapHidden,
        )
        ChannelStatTile(
            modifier = Modifier.weight(1f),
            label = "导入片源",
            value = "$importedVisibleCount",
            suffix = "/$importedTotalCount",
            dotColor = if (importedTotalCount > 0) c.accent else c.tertiary,
            active = manageMode,
            onClick = onTapImported,
        )
    }
}

@Composable
private fun ChannelStatTile(
    modifier: Modifier,
    label: String,
    value: String,
    suffix: String,
    dotColor: Color,
    valueColor: Color = IdjThemeColors.text,
    active: Boolean,
    onClick: () -> Unit,
) {
    val c = IdjThemeColors
    val shape = RoundedCornerShape(c.radiusCard)
    Column(
        modifier
            .then(if (c.dark) Modifier else Modifier.shadow(c.cardElevation, shape, ambientColor = c.shadowSoft, spotColor = c.shadowSoft))
            .clip(shape)
            .background(if (active) c.accentSoft else c.card)
            .border(0.8.dp, if (active) c.accentLine else c.cardBorder, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
            Text(label, color = c.secondary, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, color = valueColor, fontSize = 19.sp, fontWeight = FontWeight.Normal, fontFamily = FontFamily.Serif, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            if (suffix.isNotEmpty()) {
                Text(suffix, color = c.secondary, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 1.dp))
            }
        }
    }
}

@Composable
private fun ChannelWorkbenchBody(
    allItems: List<HomePageRef>,
    visibleItems: List<HomePageRef>,
    hiddenItems: List<HomePageRef>,
    grouped: Map<HomeChannelBucket, List<HomePageRef>>,
    activeBuckets: List<HomeChannelBucket>,
    currentKey: String,
    q: String,
    filter: String,
    onFilterChange: (String) -> Unit,
    onResetFilter: () -> Unit,
    collapsedBuckets: MutableList<HomeChannelBucket>,
    featuresExpanded: Boolean,
    onToggleFeaturesExpanded: () -> Unit,
    onPickKey: (String, Int?) -> Unit,
    onPinToTop: (String) -> Unit,
    onFolderSensitive: ((com.iduanju.jiebudiao.data.HomeFolder, () -> Unit) -> Unit)? = null,
    onFolderEnableLock: ((com.iduanju.jiebudiao.data.HomeFolder, () -> Unit) -> Unit)? = null,
    onManageFallbackPassword: (() -> Unit)? = null,
    fallbackPasswordSet: Boolean = false,
) {
    val c = IdjThemeColors
    val settings = IdjApp.instance.settings
    val autoExpand = q.isNotEmpty() || filter != "全部"
    val anyCollapsed = activeBuckets.any { it in collapsedBuckets }
    val firstVisibleKey = visibleItems.firstOrNull()?.key

    // Status filter chips + expand/collapse all
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToneChip("全部", filter == "全部", neutral = true, small = true, count = allItems.size) { onFilterChange("全部") }
            ToneChip("首页显示", filter == "首页显示", small = true, count = visibleItems.size) { onFilterChange("首页显示") }
            if (hiddenItems.isNotEmpty() || filter == "已收起") {
                ToneChip("已收起", filter == "已收起", small = true, count = hiddenItems.size) { onFilterChange("已收起") }
            }
        }
        if (activeBuckets.isNotEmpty() && !autoExpand) {
            Box(
                Modifier.clip(CircleShape).background(c.card).border(0.8.dp, c.cardBorder, CircleShape)
                    .clickable {
                        if (anyCollapsed) collapsedBuckets.clear()
                        else { collapsedBuckets.clear(); collapsedBuckets.addAll(activeBuckets) }
                    }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
            ) {
                Text(if (anyCollapsed) "全展开" else "全收起", color = c.secondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (activeBuckets.isEmpty()) {
        Column(
            Modifier.fillMaxWidth().dsCard().padding(vertical = 26.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.FilterAltOff, null, tint = c.tertiary, modifier = Modifier.size(24.dp))
            Text("没有匹配的频道或片源", color = c.secondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            PillButton("重置筛选", small = true, height = 32.dp, onClick = onResetFilter)
        }
    } else {
        // Folder quick grouping strip inside ChannelWorkbench
        var wbEditingFolder by remember { mutableStateOf<com.iduanju.jiebudiao.data.HomeFolder?>(null) }
        var wbCreating by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxWidth().dsCard().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Folder, null, tint = c.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("顶栏文件夹分组", color = c.text, fontSize = 16.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, modifier = Modifier.weight(1f))
                Box(
                    Modifier.clip(CircleShape).background(c.card).border(0.8.dp, c.cardBorder, CircleShape)
                        .clickable {
                            val shorts = allItems.filter { homeBucketOf(it) == HomeChannelBucket.SHORTDRAMA }.map { it.key }
                            val videos = allItems.filter { homeBucketOf(it) == HomeChannelBucket.VIDEO }.map { it.key }
                            val cms = allItems.filter { homeBucketOf(it) == HomeChannelBucket.CMS }.map { it.key }
                            if (shorts.size >= 2) settings.createFolder("短剧", "bolt", shorts)
                            if (videos.size >= 2) settings.createFolder("影视", "film", videos)
                            if (cms.size >= 2) settings.createFolder("采集站", "server", cms)
                        }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text("按类型一键建组", color = c.secondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.clip(CircleShape).background(c.accent).clickable { wbCreating = true }.padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("+ 新建组", color = c.onAccent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (settings.homeFolders.isEmpty()) {
                Text("长按首页顶栏任意标签即可加入文件夹、修改短别名或停用片源。", color = c.tertiary, fontSize = 12.sp)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(settings.homeFolders, key = { it.id }) { f ->
                        Row(
                            Modifier.clip(CircleShape).background(Color.Transparent).border(0.8.dp, c.accentLine, CircleShape)
                                .clickable { val action = { wbEditingFolder = f }; if (onFolderSensitive != null) onFolderSensitive(f, action) else action() }.padding(horizontal = 11.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(folderIconVector(f.icon, f.locked), null, tint = c.accent, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(f.name, color = c.text, fontSize = 13.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal)
                            Spacer(Modifier.width(4.dp))
                            Text(if (f.locked && f.id !in settings.unlockedFolderIds) "锁" else "${f.sourceKeys.size}", color = c.secondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
        wbEditingFolder?.let { ef ->
            HomeFolderEditorDialog(
                initialFolder = ef,
                allSources = allItems,
                onDismiss = { wbEditingFolder = null },
                onSave = { updated ->
                    val action = { settings.updateFolder(updated); if (!updated.locked) settings.markFolderUnlocked(ef.id, false); wbEditingFolder = null }
                    when { ef.locked && !updated.locked && onFolderSensitive != null -> onFolderSensitive(ef, action); !ef.locked && updated.locked && onFolderEnableLock != null -> onFolderEnableLock(ef, action); else -> action() }
                },
                onDissolve = { val action = { settings.dissolveFolder(ef.id); wbEditingFolder = null }; if (onFolderSensitive != null) onFolderSensitive(ef, action) else action() },
                onBeforeDisableLock = { action -> if (onFolderSensitive != null) onFolderSensitive(ef, action) else action() },
                fallbackPasswordSet = fallbackPasswordSet,
                onManageFallbackPassword = onManageFallbackPassword,
            )
        }
        if (wbCreating) {
            HomeFolderEditorDialog(
                initialFolder = null,
                allSources = allItems,
                onDismiss = { wbCreating = false },
                onSave = { updated ->
                    val action = { settings.createFolder(updated.name, updated.icon, updated.sourceKeys, updated.locked); wbCreating = false }
                    if (updated.locked && onFolderEnableLock != null) onFolderEnableLock(updated, action) else action()
                },
                fallbackPasswordSet = fallbackPasswordSet,
                onManageFallbackPassword = onManageFallbackPassword,
            )
        }
        activeBuckets.forEach { bk ->
            val items = grouped[bk].orEmpty()
            val isCollapsed = !autoExpand && bk in collapsedBuckets
            val shownCount = items.count { !settings.isHiddenOnHome(it.key) }
            val hideableKeys = items.filter { it.canHideFromHome }.map { it.key }
            val tint = homeBucketTint(c, bk)

            Column(Modifier.fillMaxWidth().dsCard()) {
                // Bucket Header
                Row(
                    Modifier.fillMaxWidth()
                        .clickable {
                            if (!autoExpand) {
                                if (isCollapsed) collapsedBuckets.remove(bk) else collapsedBuckets.add(bk)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (isCollapsed) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.Outlined.ExpandMore,
                        null,
                        tint = c.secondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Icon(homeBucketIcon(bk), null, tint = tint, modifier = Modifier.size(15.dp))
                    }
                    Spacer(Modifier.width(9.dp))
                    Text(bk.label, color = c.text, fontSize = 16.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal)
                    Spacer(Modifier.width(7.dp))
                    Text(
                        "$shownCount/${items.size}",
                        color = c.secondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.clip(CircleShape).background(c.glass).padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    if (hideableKeys.isNotEmpty()) {
                        val targetHide = shownCount > 0
                        Text(
                            if (targetHide) "全收起" else "全放回",
                            color = if (targetHide) c.secondary else tint,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(CircleShape)
                                .background(if (targetHide) c.glass else tint.copy(alpha = 0.15f))
                                .clickable { settings.setHomeHiddenBatch(hideableKeys, targetHide) }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                if (!isCollapsed) {
                    items.forEach { item ->
                        Hairline(Modifier.padding(start = 38.dp))
                        val isHidden = settings.isHiddenOnHome(item.key)
                        val isCurrent = item.key == currentKey
                        val dotColor = when {
                            isCurrent -> c.accent
                            isHidden -> c.tertiary
                            else -> c.ok
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.weight(1f).heightIn(min = 40.dp).clickable { onPickKey(item.key, null) },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
                                Text(
                                    item.label,
                                    color = if (isCurrent) c.accent else if (isHidden) c.secondary else c.text,
                                    fontSize = 15.5.sp,
                                    fontFamily = FontFamily.Serif,
                                    fontWeight = FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (isCurrent) {
                                    Text(
                                        "当前",
                                        color = c.accent,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clip(CircleShape).background(c.accentSoft).padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                } else if (isHidden) {
                                    DSTag("已收起")
                                }
                            }
                            if (!isHidden && item.key != firstVisibleKey && visibleItems.size > 1) {
                                Box(
                                    Modifier.size(30.dp).clip(CircleShape).background(c.glass)
                                        .clickable { onPinToTop(item.key) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.VerticalAlignTop, "置顶 ${item.label}", tint = c.secondary, modifier = Modifier.size(15.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                            }
                            if (item.canHideFromHome) {
                                GlassSwitch(!isHidden, { show -> settings.setHomeHidden(item.key, !show) }, label = "首页显示 ${item.label}")
                            }
                        }
                    }
                }
            }
        }
    }

    // Built-in multi-sub quick jump sections
    if (q.isEmpty() && (filter == "全部" || filter == "首页显示")) {
        visibleItems.forEach { page ->
            val p = page.target as? HomeSource ?: return@forEach
            val subs: List<String> = when (p) {
                HomeSource.huangguo -> listOf("视频站", "App 源")
                HomeSource.ai -> p.subs().map { it.subLabel } + if (IdjApp.instance.cms.adultUnlocked) listOf("黄果 AI 站") else emptyList()
                HomeSource.hongguo -> p.subs().map { it.subLabel }
                else -> emptyList()
            }
            if (subs.size <= 1) return@forEach
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${page.label} · 板块", color = c.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                subs.chunked(3).forEach { row ->
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { t ->
                            val si = subs.indexOf(t)
                            val on = page.key == currentKey && (HomeSubSel.map[page.label] ?: 0) == si
                            SheetTile(t, on, Modifier.weight(1f).fillMaxHeight()) { onPickKey(page.key, if (p != HomeSource.huangguo) si else null) }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }

    // Collapsible feature & navigation switches
    val enabledFeatureCount = listOf(
        settings.showMangaTab, settings.showNovelTab,
        settings.showMusicTab, settings.showTVBoxTab, settings.enableCMS,
    ).count { it }
    Column(Modifier.fillMaxWidth().dsCard()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggleFeaturesExpanded).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (featuresExpanded) Icons.Outlined.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                null,
                tint = c.secondary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(c.glass), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Tune, null, tint = c.secondary, modifier = Modifier.size(15.dp))
            }
            Spacer(Modifier.width(9.dp))
            Text("功能频道与导航开关", color = c.text, fontSize = 16.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal)
            Spacer(Modifier.width(7.dp))
            Text(
                "$enabledFeatureCount/5",
                color = c.secondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.clip(CircleShape).background(c.glass).padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
        if (featuresExpanded) {
            Hairline(Modifier.padding(start = 12.dp))
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetTile("漫画", settings.showMangaTab, Modifier.weight(1f).fillMaxHeight()) { settings.updateShowMangaTab(!settings.showMangaTab) }
                    SheetTile("底部小说", settings.showNovelTab, Modifier.weight(1f).fillMaxHeight()) { settings.updateShowNovelTab(!settings.showNovelTab) }
                    SheetTile("底部音乐", settings.showMusicTab, Modifier.weight(1f).fillMaxHeight()) { settings.updateShowMusicTab(!settings.showMusicTab) }
                }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SheetTile("底部 TVBox", settings.showTVBoxTab, Modifier.weight(1f).fillMaxHeight()) { settings.updateShowTVBoxTab(!settings.showTVBoxTab) }
                    SheetTile("苹果 CMS", settings.enableCMS, Modifier.weight(1f).fillMaxHeight()) { settings.updateEnableCMS(!settings.enableCMS) }
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ChannelOrderBody(
    topEntries: List<HomeTopEntry>,
    filteredTop: List<HomeTopEntry>,
    hiddenItems: List<HomePageRef>,
    importedItems: List<HomePageRef>,
    onJumpToHiddenWorkbench: () -> Unit,
) {
    val c = IdjThemeColors
    val settings = IdjApp.instance.settings

    if (importedItems.isNotEmpty() || settings.homeOrder.isNotEmpty() || hiddenItems.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (importedItems.isNotEmpty()) {
                val allImportedHidden = importedItems.all { settings.isHiddenOnHome(it.key) }
                SheetTile(if (allImportedHidden) "展开导入源" else "仅保留内置", !allImportedHidden, Modifier.weight(1f).fillMaxHeight()) {
                    settings.setHomeHiddenBatch(importedItems.map { it.key }, !allImportedHidden)
                }
            }
            if (hiddenItems.isNotEmpty()) {
                SheetTile("全部放回", false, Modifier.weight(1f).fillMaxHeight()) { settings.clearHomeHidden() }
            }
            if (settings.homeOrder.isNotEmpty()) {
                SheetTile("默认顺序", false, Modifier.weight(1f).fillMaxHeight()) { settings.resetHomeOrder() }
            }
        }
    }

    if (filteredTop.isNotEmpty()) {
        var draggingToken by remember { mutableStateOf<String?>(null) }
        var dragOffsetY by remember { mutableFloatStateOf(0f) }
        val latestTop by rememberUpdatedState(topEntries)
        val latestFiltered by rememberUpdatedState(filteredTop)
        val rowHeightPx = with(LocalDensity.current) { 52.dp.toPx() }
        val haptic = LocalHapticFeedback.current

        fun onDragDelta(itemToken: String, dy: Float) {
            dragOffsetY += dy
            val filt = latestFiltered
            val curFiltIdx = filt.indexOfFirst { it.token == itemToken }
            if (curFiltIdx < 0) return
            val targetFiltIdx = when {
                dragOffsetY > rowHeightPx * 0.52f && curFiltIdx + 1 < filt.size -> curFiltIdx + 1
                dragOffsetY < -rowHeightPx * 0.52f && curFiltIdx - 1 >= 0 -> curFiltIdx - 1
                else -> -1
            }
            if (targetFiltIdx >= 0) {
                val full = latestTop
                val fromFull = full.indexOfFirst { it.token == itemToken }
                val toFull = full.indexOfFirst { it.token == filt[targetFiltIdx].token }
                if (fromFull >= 0 && toFull >= 0) {
                    val next = full.toMutableList()
                    val tmp = next[fromFull]; next[fromFull] = next[toFull]; next[toFull] = tmp
                    settings.updateHomeOrder(next.map { it.token })
                    dragOffsetY += if (targetFiltIdx > curFiltIdx) -rowHeightPx else rowHeightPx
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
        }

        DisposableEffect(Unit) { onDispose { draggingToken = null; dragOffsetY = 0f } }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("首页顶栏顺序（${filteredTop.size}）", color = c.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("点击置顶或拖动右侧 ≡ 排序", color = c.tertiary, fontSize = 11.5.sp)
            }
            Column(Modifier.fillMaxWidth().dsCard()) {
                filteredTop.forEachIndexed { idx, entry ->
                    key(entry.token) {
                        val isDragging = draggingToken == entry.token
                        val label = when (entry) {
                            is HomeTopEntry.Source -> entry.page.label
                            is HomeTopEntry.Folder -> entry.folder.name
                            is HomeTopEntry.Group -> entry.group.label
                        }
                        Box(
                            Modifier.fillMaxWidth().height(52.dp)
                                .zIndex(if (isDragging) 10f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragging) dragOffsetY else 0f
                                    scaleX = if (isDragging) 1.02f else 1f
                                    scaleY = if (isDragging) 1.02f else 1f
                                }
                                .then(
                                    if (isDragging) Modifier.shadow(12.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                                        .background(c.card).border(1.5.dp, c.accent, RoundedCornerShape(14.dp))
                                    else Modifier,
                                )
                                .pointerInput(entry.token) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { draggingToken = entry.token; dragOffsetY = 0f; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                        onDrag = { change, dragAmount -> change.consume(); onDragDelta(entry.token, dragAmount.y) },
                                        onDragEnd = { draggingToken = null; dragOffsetY = 0f },
                                        onDragCancel = { draggingToken = null; dragOffsetY = 0f },
                                    )
                                },
                        ) {
                            Row(
                                Modifier.fillMaxSize().padding(start = 12.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    "${idx + 1}",
                                    color = if (isDragging || idx == 0) c.accent else c.tertiary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.width(24.dp),
                                    textAlign = TextAlign.Center,
                                )
                                if (entry is HomeTopEntry.Folder) {
                                    val lockedNow = entry.folder.locked && entry.folder.id !in settings.unlockedFolderIds
                                    Icon(
                                        folderIconVector(entry.folder.icon, lockedNow),
                                        null,
                                        tint = c.accent,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Text(
                                    label,
                                    color = if (isDragging) c.accent else c.text,
                                    fontSize = 16.sp,
                                    fontFamily = FontFamily.Serif,
                                    fontWeight = FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                when (entry) {
                                    is HomeTopEntry.Folder -> {
                                        val lockedNow = entry.folder.locked && entry.folder.id !in settings.unlockedFolderIds
                                        DSTag(if (lockedNow) "隐私锁 · ${entry.members.size}" else "文件夹 · ${entry.members.size}")
                                    }
                                    is HomeTopEntry.Source -> if (entry.page.kind.isImported) DSTag(entry.page.kind.label)
                                    is HomeTopEntry.Group -> Unit
                                }
                                if (idx > 0) {
                                    Box(
                                        Modifier.size(32.dp).clip(CircleShape)
                                            .pressClick(0.92f, label = "置顶 $label") {
                                                settings.pinTopBarToken(entry.token, latestTop.map { it.token })
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.VerticalAlignTop, "置顶 $label", tint = c.secondary, modifier = Modifier.size(16.dp))
                                    }
                                }
                                if (entry is HomeTopEntry.Source && entry.page.canHideFromHome) {
                                    Box(
                                        Modifier.size(32.dp).clip(CircleShape)
                                            .pressClick(0.92f, label = "从首页收起 $label") { settings.setHomeHidden(entry.page.key, true) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.VisibilityOff, "从首页收起 $label", tint = c.secondary, modifier = Modifier.size(17.dp))
                                    }
                                }
                                Box(
                                    Modifier.size(40.dp, 52.dp).pointerInput(entry.token) {
                                        detectVerticalDragGestures(
                                            onDragStart = { draggingToken = entry.token; dragOffsetY = 0f; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                                            onVerticalDrag = { change, dragAmount -> change.consume(); onDragDelta(entry.token, dragAmount) },
                                            onDragEnd = { draggingToken = null; dragOffsetY = 0f },
                                            onDragCancel = { draggingToken = null; dragOffsetY = 0f },
                                        )
                                    },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.DragHandle, "拖动排序 $label", tint = if (isDragging) c.accent else c.tertiary, modifier = Modifier.size(20.dp))
                                }
                            }
                            if (!isDragging && idx < filteredTop.lastIndex) {
                                Hairline(Modifier.align(Alignment.BottomCenter).padding(start = 40.dp))
                            }
                        }
                    }
                }
            }
        }
    } else {
        Text("当前筛选下没有首页显示的顶栏条目", color = c.tertiary, fontSize = 13.5.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp))
    }

    if (hiddenItems.isNotEmpty()) {
        Row(
            Modifier.fillMaxWidth().dsCard(14.dp).clickable(onClick = onJumpToHiddenWorkbench).padding(horizontal = 13.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.VisibilityOff, null, tint = c.secondary, modifier = Modifier.size(15.dp))
            Text("另有 ${hiddenItems.size} 个已收起（搜索仍可用），去工作台按分类管理", color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = c.tertiary, modifier = Modifier.size(18.dp))
        }
    }
}

/** Plain well on the sheet glass (iOS: glass fill, accent 14 % when selected, r10). */
@Composable
private fun SheetTile(text: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = IdjThemeColors
    val shape = RoundedCornerShape(c.radiusChip)
    Box(modifier.pressClick(0.97f, onClick = onClick).clip(shape)
        .background(if (on) c.accentSoft else c.glass)
        .border(if (on) 1.dp else 0.8.dp, if (on) c.accent.copy(alpha = 0.65f) else c.hairline, shape)
        .semantics { selected = on }.heightIn(min = 44.dp).padding(horizontal = 6.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(text, color = if (on) c.accent else c.text, fontSize = 15.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}


/**
 * Long-press context menu for one top-bar entry (pin / alias / folder /
 * lock / disable ...), shared by ChannelBar's tabs and the home header
 * title / 「频道▾」 long-press so both surfaces keep identical actions.
 * IdjApp is read only inside the DropdownMenu content lambda, which
 * composes only while expanded, so composing this closed (e.g. in the
 * debug header preview without an Application) is safe.
 */
@Composable
internal fun ChannelEntryMenu(
    entry: HomeTopEntry,
    expanded: Boolean,
    onDismiss: () -> Unit,
    visibleTokens: List<String>,
    entries: List<HomeTopEntry>,
    onEditFolder: (com.iduanju.jiebudiao.data.HomeFolder) -> Unit,
    onNewFolderWithSource: (String) -> Unit,
    onRenameSource: (HomePageRef) -> Unit,
    onSearchFolder: (String) -> Unit,
    onToast: (String) -> Unit,
    onFolderSensitive: ((com.iduanju.jiebudiao.data.HomeFolder, () -> Unit) -> Unit)? = null,
    onFolderEnableLock: ((com.iduanju.jiebudiao.data.HomeFolder, () -> Unit) -> Unit)? = null,
) {
    val c = IdjThemeColors
    var subFolderExpanded by remember(entry.token) { mutableStateOf(false) }
    LaunchedEffect(expanded) { if (expanded) subFolderExpanded = false }
    when (entry) {
        is HomeTopEntry.Source -> {
                        DropdownMenu(
                            expanded = expanded,
                            onDismissRequest = onDismiss,
                        ) {
            val app = IdjApp.instance
            val settings = app.settings
                            DropdownMenuItem(
                                text = { Text("置顶到最前") },
                                leadingIcon = { Icon(Icons.Outlined.PushPin, null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    onDismiss()
                                    settings.pinTopBarToken(entry.token, visibleTokens)
                                    onToast("已置顶「${entry.page.label}」")
                                },
                            )
                            if (entry.page.canHideFromHome) {
                                DropdownMenuItem(
                                    text = { Text(if (subFolderExpanded) "加入文件夹 ▾" else "加入文件夹 ▸") },
                                    leadingIcon = { Icon(Icons.Outlined.Folder, null, tint = c.accent, modifier = Modifier.size(18.dp)) },
                                    onClick = { subFolderExpanded = !subFolderExpanded },
                                )
                                if (subFolderExpanded) {
                                    settings.homeFolders.forEach { f ->
                                        DropdownMenuItem(
                                            text = { Text("   ↳ ${f.name} (${f.sourceKeys.size})") },
                                            onClick = {
                                                onDismiss()
                                                settings.moveSourceToFolder(entry.page.key, f.id)
                                                onToast("已移入「${f.name}」")
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("   + 新建文件夹并移入…", color = c.accent, fontWeight = FontWeight.SemiBold) },
                                        onClick = {
                                            onDismiss()
                                            onNewFolderWithSource(entry.page.key)
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("修改显示别名") },
                                    leadingIcon = { Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(18.dp)) },
                                    onClick = { onDismiss(); onRenameSource(entry.page) },
                                )
                                if (entries.size > 1) {
                                    DropdownMenuItem(
                                        text = { Text("仅从顶栏收起") },
                                        leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            onDismiss()
                                            settings.setHomeHidden(entry.page.key, true)
                                            onToast("已从顶栏收起「${entry.page.label}」（搜索仍可用）")
                                        },
                                    )
                                }
                                HorizontalDivider()
                                when (entry.page.target) {
                                    HomeSource.manga -> DropdownMenuItem(
                                        text = { Text("关闭「漫画」入口", color = c.danger) },
                                        leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                                        onClick = { onDismiss(); settings.updateShowMangaTab(false); onToast("已关闭「漫画」入口") },
                                    )
                                    HomeSource.novel -> DropdownMenuItem(
                                        text = { Text("关闭「小说」入口", color = c.danger) },
                                        leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                                        onClick = { onDismiss(); settings.updateShowNovelTab(false); onToast("已关闭「小说」入口") },
                                    )
                                    is PluginStore.Installed -> {
                                        val pl = entry.page.target
                                        DropdownMenuItem(
                                            text = { Text("停用该插件", color = c.danger) },
                                            leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                                            onClick = { onDismiss(); app.plugins.setEnabled(pl.id, false); onToast("已停用「${entry.page.label}」") },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("彻底卸载插件", color = c.danger) },
                                            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                                            onClick = { onDismiss(); app.plugins.remove(pl.id); onToast("已卸载「${pl.name}」") },
                                        )
                                    }
                                    is CMSSite -> {
                                        val site = entry.page.target
                                        DropdownMenuItem(
                                            text = { Text("停用采集站", color = c.danger) },
                                            leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                                            onClick = { onDismiss(); app.cms.setEnabled(site.key, false); onToast("已停用「${entry.page.label}」") },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("删除采集站", color = c.danger) },
                                            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                                            onClick = { onDismiss(); app.cms.remove(site.key); onToast("已删除「${site.name}」") },
                                        )
                                    }
                                }
                            }
                        }
        }
        is HomeTopEntry.Folder -> {
                        DropdownMenu(
                            expanded = expanded,
                            onDismissRequest = onDismiss,
                        ) {
            val app = IdjApp.instance
            val settings = app.settings
                            DropdownMenuItem(
                                text = { Text("编辑文件夹") },
                                leadingIcon = { Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(18.dp)) },
                                onClick = { onDismiss(); val action = { onEditFolder(entry.folder) }; if (onFolderSensitive != null) onFolderSensitive(entry.folder, action) else action() },
                            )
                            DropdownMenuItem(
                                text = { Text("添加 / 移出片源") },
                                leadingIcon = { Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp)) },
                                onClick = { onDismiss(); val action = { onEditFolder(entry.folder) }; if (onFolderSensitive != null) onFolderSensitive(entry.folder, action) else action() },
                            )
                            DropdownMenuItem(
                                text = { Text("仅搜此文件夹") },
                                leadingIcon = { Icon(Icons.Filled.Search, null, tint = c.accent, modifier = Modifier.size(18.dp)) },
                                onClick = { onDismiss(); val action = { onSearchFolder(entry.folder.id) }; if (onFolderSensitive != null) onFolderSensitive(entry.folder, action) else action() },
                            )
                            DropdownMenuItem(
                                text = { Text("整组停用片源") },
                                leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    onDismiss()
                                    val action = {
                                        val pIds = entry.members.mapNotNull { (it.target as? PluginStore.Installed)?.id }
                                        if (pIds.isNotEmpty()) app.plugins.setEnabledBatch(pIds.toSet(), false)
                                        entry.members.mapNotNull { (it.target as? CMSSite)?.key }.forEach { app.cms.setEnabled(it, false) }
                                        onToast("已整组停用「${entry.folder.name}」片源")
                                    }
                                    if (onFolderSensitive != null) onFolderSensitive(entry.folder, action) else action()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(if (entry.folder.locked) "关闭隐私锁" else "开启隐私锁") },
                                leadingIcon = { Icon(if (entry.folder.locked) Icons.Outlined.LockOpen else Icons.Outlined.Lock, null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    onDismiss()
                                    val action = { if (!entry.folder.locked) settings.updateFolder(entry.folder.copy(locked = true)) else { settings.markFolderUnlocked(entry.folder.id, true); settings.updateFolder(entry.folder.copy(locked = false)); settings.markFolderUnlocked(entry.folder.id, false) } }
                                    if (entry.folder.locked && onFolderSensitive != null) onFolderSensitive(entry.folder, action) else if (!entry.folder.locked && onFolderEnableLock != null) onFolderEnableLock(entry.folder, action) else action()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("置顶此文件夹") },
                                leadingIcon = { Icon(Icons.Outlined.PushPin, null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    onDismiss()
                                    settings.pinTopBarToken(entry.token, visibleTokens)
                                    onToast("已置顶「${entry.folder.name}」")
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("解散文件夹", color = c.danger) },
                                leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    onDismiss()
                                    val action = { settings.dissolveFolder(entry.folder.id); onToast("已解散「${entry.folder.name}」，片源已放回顶栏") }
                                    if (onFolderSensitive != null) onFolderSensitive(entry.folder, action) else action()
                                },
                            )
                        }
        }
        is HomeTopEntry.Group -> {
                    DropdownMenu(
                        expanded = expanded,
                        onDismissRequest = onDismiss,
                    ) {
            val app = IdjApp.instance
            val settings = app.settings
                        DropdownMenuItem(
                            text = { Text("仅搜此大类") },
                            leadingIcon = { Icon(Icons.Filled.Search, null, tint = c.accent, modifier = Modifier.size(18.dp)) },
                            onClick = { onDismiss(); onSearchFolder(entry.token) },
                        )
                        DropdownMenuItem(
                            text = { Text("置顶此大类") },
                            leadingIcon = { Icon(Icons.Outlined.PushPin, null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                onDismiss()
                                entries.forEach { e ->
                                    if (e is HomeTopEntry.Group && e.group == entry.group) {
                                        settings.setHomeHiddenBatch(e.members.map { it.key }, false)
                                    }
                                }
                                settings.pinTopBarToken(entry.token, visibleTokens)
                                onToast("已置顶「${entry.group.label}」")
                            },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("整组停用片源", color = c.danger) },
                            leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                onDismiss()
                                val pIds = entry.members.mapNotNull { (it.target as? PluginStore.Installed)?.id }
                                if (pIds.isNotEmpty()) app.plugins.setEnabledBatch(pIds.toSet(), false)
                                onToast("已整组停用「${entry.group.label}」片源")
                            },
                        )
                    }
        }
    }
}

/** Mixed Top-Bar supporting standalone tabs + Folder tabs + long-press context menus. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChannelBar(
    entries: List<HomeTopEntry>,
    activeKey: String,
    /** Text the resident overlay title actually shows for the active
     *  channel (the current member's name inside a folder/group, e.g.
     *  红果短剧, not the folder/group tab label). The selected cell's
     *  invisible reserve text uses this at 24sp ExtraBold, so the cell
     *  is exactly as wide as the overlay label and neighbours are
     *  pushed aside instead of being covered by it. */
    overlayLabel: String,
    onSelectSource: (HomePageRef) -> Unit,
    onSelectFolder: (com.iduanju.jiebudiao.data.HomeFolder, List<HomePageRef>) -> Unit,
    onSelectGroup: (HomeTopEntry.Group) -> Unit = {},
    onEditFolder: (com.iduanju.jiebudiao.data.HomeFolder) -> Unit,
    onNewFolderWithSource: (String) -> Unit,
    onRenameSource: (HomePageRef) -> Unit,
    onSearchFolder: (String) -> Unit,
    onToggleFolderLock: (com.iduanju.jiebudiao.data.HomeFolder) -> Unit = { f ->
        IdjApp.instance.settings.updateFolder(f.copy(locked = !f.locked))
    },
    onToast: (String) -> Unit,
    onFolderSensitive: ((com.iduanju.jiebudiao.data.HomeFolder, () -> Unit) -> Unit)? = null,
    onFolderEnableLock: ((com.iduanju.jiebudiao.data.HomeFolder, () -> Unit) -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** Deferred read: 0 = expanded channel row, 1 = sticky small title.
     *  Read only in layer/draw lambdas and derivedStateOf booleans —
     *  never in composition, never driving fontSize/height/padding, so a
     *  scroll/fling frame touches transform+opacity only
     *  (emil-emil-design-eng Performance Rules). The active tab's label
     *  is alpha 0 in both states: the resident overlay title in
     *  HomeScreen is that label, morphing as one element. */
    collapseProgress: () -> Float = { 0f },
    /** False once the chrome is over half collapsed (or faded out under
     *  reduced motion): faded tabs must not keep invisible tap targets. */
    interactive: Boolean = true,
    /** Active tab label centre x in root px: the overlay title's expanded
     *  position (it slides from here to screen centre by progress).
     *  Keyed by [activeKey] so a stale centre from another channel is
     *  never used. The caller stores it in snapshot state read only in
     *  the overlay's graphicsLayer (epsilon-guarded on write), so row
     *  scrolling moves the overlay without recomposing the screen. */
    onActiveTabCenterChanged: (String, Float) -> Unit = { _, _ -> },
    /** Whole-row fade for reduced motion (1 in the normal morph, where each
     *  tab fades on its own phase window). Deferred read, as above. */
    contentAlpha: () -> Float = { 1f },
) {
    val c = IdjThemeColors
    val app = IdjApp.instance
    val settings = app.settings
    val haptic = LocalHapticFeedback.current
    val latestCollapse by rememberUpdatedState(collapseProgress)
    val latestContentAlpha by rememberUpdatedState(contentAlpha)
    val collapse: () -> Float = { latestCollapse().coerceIn(0f, 1f) }
    val state = rememberLazyListState()
    val visibleTokens = remember(entries) { entries.map { it.token } }
    val activeIdx = remember(entries, activeKey, settings.unlockedFolderIds) {
        entries.indexOfFirst { e ->
            when (e) {
                is HomeTopEntry.Source -> e.page.key == activeKey
                is HomeTopEntry.Folder -> (!e.folder.locked || e.folder.id in settings.unlockedFolderIds) && e.members.any { it.key == activeKey }
                is HomeTopEntry.Group -> e.members.any { it.key == activeKey }
            }
        }.coerceAtLeast(0)
    }
    LaunchedEffect(activeIdx) {
        val info = state.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == activeIdx }
        if (item != null) {
            val center = (info.viewportEndOffset - info.viewportStartOffset) / 2
            state.animateScrollBy((item.offset + item.size / 2 - center).toFloat(), DS.select())
        } else if (entries.isNotEmpty()) state.animateScrollToItem(activeIdx)
    }

    var menuToken by remember { mutableStateOf<String?>(null) }
    var subFolderExpanded by remember { mutableStateOf(false) }
    // Locked-folder tap: auth runs in the caller and only a successful
    // unlock switches channel, so the selection haptic (same
    // TextHandleMove as the bottom dock) is deferred until the switch
    // actually lands, i.e. activeKey moves into that folder. Cancelling
    // auth, unlocking into the already-current member (opens folder
    // editing instead of switching), or switching anywhere else resolves
    // and drops the pending request without buzzing.
    var pendingLockedFolderId by remember { mutableStateOf<String?>(null) }
    var pendingLockedFromKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(activeKey, settings.unlockedFolderIds, entries) {
        val folderId = pendingLockedFolderId ?: return@LaunchedEffect
        val fromKey = pendingLockedFromKey
        if (activeKey != fromKey) {
            val landed = entries.any { e ->
                e is HomeTopEntry.Folder && e.folder.id == folderId &&
                    (!e.folder.locked || e.folder.id in settings.unlockedFolderIds) &&
                    e.members.any { it.key == activeKey }
            }
            if (landed) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            pendingLockedFolderId = null
            pendingLockedFromKey = null
        } else if (entries.any { e ->
                e is HomeTopEntry.Folder && e.folder.id == folderId &&
                    (!e.folder.locked || e.folder.id in settings.unlockedFolderIds)
            }
        ) {
            // Unlocked but not switched yet: give the pager jump a beat to
            // land (its activeKey change relaunches this effect and buzzes
            // above); if nothing moves, this was the editing / empty-folder
            // path and the pending request is dropped silently.
            delay(800)
            if (pendingLockedFolderId == folderId && activeKey == fromKey) {
                pendingLockedFolderId = null
                pendingLockedFromKey = null
            }
        }
    }
    // A long-press menu must not float over the collapsed sticky title.
    val menuCloseDue by remember { derivedStateOf { collapse() > 0.35f } }
    LaunchedEffect(menuCloseDue) { if (menuCloseDue) menuToken = null }
    val rowScrollEnabled by remember { derivedStateOf { collapse() < 0.98f } }

    LazyRow(
        state = state,
        // Fixed bottom padding: the row's layout height never changes with
        // progress (collapse is transform/opacity on the tabs, the overlay
        // title and the header plate), so scroll frames do no layout here.
        modifier = modifier.fillMaxWidth().padding(bottom = 10.dp).fadeEnd(0.92f),
        userScrollEnabled = rowScrollEnabled,
        // Whole-cell hit areas: each ChannelTab carries 10dp of horizontal
        // padding inside its clickable bounds, so the row itself needs no
        // inter-item dead zone. Visual spacing is unchanged (10 + 0 + 10 =
        // the old 20dp gap; 10 + 10 = the old 20dp start inset, 14 + 10 =
        // the old 24dp end inset).
        contentPadding = PaddingValues(start = 10.dp, end = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        itemsIndexed(entries, key = { _, e -> e.token }, contentType = { _, _ -> "channel" }) { i, entry ->
            val on = i == activeIdx
            // Unselected tabs stagger out by distance from the active tab:
            // neighbours leave first, far tabs start later, all gone before 1.
            val distance = kotlin.math.abs(i - activeIdx)
            val staggerStart = minOf((distance - 1).coerceAtLeast(0) * 0.08f, 0.40f)
            // Faded-out tabs must not keep an invisible click/long-press target;
            // the active title stops taking taps once its fade completes
            // (the header's expand tap lives on the sticky title layer).
            // Boolean thresholds via derivedStateOf: this item recomposes
            // only when enabled/semantics actually flip, not per frame.
            val tabEnabled by remember(on, staggerStart, interactive) {
                derivedStateOf {
                    val p = collapse()
                    interactive && if (on) {
                        // The overlay title mounts its expand clickable only
                        // past half; until then the tab itself keeps taking
                        // tap/long-press (no dead zone, no double target).
                        p <= 0.5f
                    } else {
                        ((p - staggerStart) / 0.45f).coerceIn(0f, 1f) < 0.98f
                    }
                }
            }
            val semanticsCleared by remember(on, staggerStart, interactive) {
                derivedStateOf {
                    val p = collapse()
                    !interactive ||
                        (!on && ((p - staggerStart) / 0.45f).coerceIn(0f, 1f) >= 0.999f) ||
                        (on && p > 0.5f)
                }
            }
            Box(
                Modifier
                    .then(
                        if (semanticsCleared) {
                            Modifier.clearAndSetSemantics {}
                        } else {
                            Modifier
                        },
                    )
                    .graphicsLayer {
                        // Unselected tabs stagger out by distance. The active
                        // tab does not fade at all: its label is constantly
                        // alpha 0 (the overlay title is that label, one
                        // element morphing), while its icon/badge scale+fade
                        // out inside ChannelTab and the press wash stays.
                        // All read here, in the layer phase.
                        val p = collapse()
                        val fadeLocal =
                            if (on) 0f else ((p - staggerStart) / 0.45f).coerceIn(0f, 1f)
                        val fadeEased = fadeLocal * fadeLocal * (3f - 2f * fadeLocal)
                        alpha = latestContentAlpha() *
                            (if (on) 1f else 1f - fadeEased)
                        translationY = if (on) 0f else -16.dp.toPx() * fadeEased
                    },
            ) {
                when (entry) {
                    is HomeTopEntry.Source -> {
                        ChannelTab(
                            label = entry.page.label,
                            on = on,
                            reserveLabel = if (on) overlayLabel else null,
                            enabled = tabEnabled,
                            collapseProgress = collapse,
                            onLabelCenterChanged = { x -> onActiveTabCenterChanged(activeKey, x) },
                            onClick = {
                                pendingLockedFolderId = null
                                pendingLockedFromKey = null
                                // Same selection haptic as the bottom dock,
                                // only when the channel actually changes.
                                if (entry.page.key != activeKey) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                onSelectSource(entry.page)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                subFolderExpanded = false
                                menuToken = entry.token
                            },
                        )
                        ChannelEntryMenu(
                            entry = entry,
                            expanded = menuToken == entry.token,
                            onDismiss = { menuToken = null },
                            visibleTokens = visibleTokens,
                            entries = entries,
                            onEditFolder = onEditFolder,
                            onNewFolderWithSource = onNewFolderWithSource,
                            onRenameSource = onRenameSource,
                            onSearchFolder = onSearchFolder,
                            onToast = onToast,
                            onFolderSensitive = onFolderSensitive,
                            onFolderEnableLock = onFolderEnableLock,
                        )
                    }

                    is HomeTopEntry.Folder -> {
                        val lockedNow = entry.folder.locked && entry.folder.id !in settings.unlockedFolderIds
                        ChannelTab(
                            label = entry.folder.name,
                            on = on,
                            reserveLabel = if (on) overlayLabel else null,
                            enabled = tabEnabled,
                            collapseProgress = collapse,
                            onLabelCenterChanged = { x -> onActiveTabCenterChanged(activeKey, x) },
                            leadingIcon = folderIconVector(entry.folder.icon, lockedNow),
                            badgeText = if (lockedNow) "锁" else "${entry.members.size}",
                            onClick = {
                                if (lockedNow) {
                                    // Auth first; the haptic waits for the
                                    // post-unlock switch (see pending effect).
                                    pendingLockedFolderId = entry.folder.id
                                    pendingLockedFromKey = activeKey
                                } else {
                                    pendingLockedFolderId = null
                                    pendingLockedFromKey = null
                                    // Already inside this folder the tap opens
                                    // editing, and an empty folder cannot
                                    // switch: neither buzzes.
                                    if (entry.members.isNotEmpty() && entry.members.none { it.key == activeKey }) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                                onSelectFolder(entry.folder, entry.members)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                menuToken = entry.token
                            },
                        )
                        ChannelEntryMenu(
                            entry = entry,
                            expanded = menuToken == entry.token,
                            onDismiss = { menuToken = null },
                            visibleTokens = visibleTokens,
                            entries = entries,
                            onEditFolder = onEditFolder,
                            onNewFolderWithSource = onNewFolderWithSource,
                            onRenameSource = onRenameSource,
                            onSearchFolder = onSearchFolder,
                            onToast = onToast,
                            onFolderSensitive = onFolderSensitive,
                            onFolderEnableLock = onFolderEnableLock,
                        )
                    }

                is HomeTopEntry.Group -> {
                    ChannelTab(
                        label = entry.group.label,
                        on = on,
                        reserveLabel = if (on) overlayLabel else null,
                        enabled = tabEnabled,
                        collapseProgress = collapse,
                            onLabelCenterChanged = { x -> onActiveTabCenterChanged(activeKey, x) },
                        leadingIcon = folderIconVector(entry.group.icon, false),
                        badgeText = "${entry.members.size}",
                        onClick = {
                            pendingLockedFolderId = null
                            pendingLockedFromKey = null
                            if (entry.members.isNotEmpty() && entry.members.none { it.key == activeKey }) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onSelectGroup(entry)
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            menuToken = entry.token
                        },
                    )
                        ChannelEntryMenu(
                            entry = entry,
                            expanded = menuToken == entry.token,
                            onDismiss = { menuToken = null },
                            visibleTokens = visibleTokens,
                            entries = entries,
                            onEditFolder = onEditFolder,
                            onNewFolderWithSource = onNewFolderWithSource,
                            onRenameSource = onRenameSource,
                            onSearchFolder = onSearchFolder,
                            onToast = onToast,
                            onFolderSensitive = onFolderSensitive,
                            onFolderEnableLock = onFolderEnableLock,
                        )
                }
            }
        }
    }
}
}

/** Reports height scaled by (1 - progress) while measuring the natural height,
 *  so a strip can morph to 0dp without squeezing its content. Content is
 *  bottom-anchored; the caller clips to the reported bounds.
 *
 *  Deferred-read form: [progress] is read inside the layout block, so a
 *  progress frame invalidates layout only, never composition. The reported
 *  height itself stays layout (not transform): the strips sit in the header
 *  column / sticky header, where a fixed height + translationY would leave
 *  a blank band, keep the header plate tall, and move the clickable area
 *  away from the reported bounds — visual result and hit area would change.
 *  Transform/opacity is used everywhere it does not (dock, toast, icons).
 *
 *  With [cacheNaturalHeight] the natural height is measured once and cached
 *  (plain holder, no snapshot write in layout): later frames re-measure the
 *  child at that fixed height and only the reported height changes with
 *  progress. Only for content whose natural height cannot change while
 *  composed (FolderMemberStrip's fixed-height chips); category strips
 *  whose content can grow keep the default re-measure.
 *  [reservedHeight]/[reservedTop] fold a hit-area reservation into the same
 *  layout: reported height is (natural - reserved) * (1 - progress) and
 *  the child is shifted up by [reservedTop] plus the collapse travel, so
 *  no second progress-reading layout wrapper is needed. */
internal fun Modifier.collapseHeight(
    progress: () -> Float,
    cacheNaturalHeight: Boolean = false,
    reservedHeight: Dp = 0.dp,
    reservedTop: Dp = 0.dp,
): Modifier = composed {
    val cachedNaturalHeight = remember { object { var px = -1 } }
    layout { measurable, constraints ->
        val p = progress().coerceIn(0f, 1f)
        val placeable = if (cacheNaturalHeight && cachedNaturalHeight.px >= 0) {
            measurable.measure(
                constraints.copy(
                    minHeight = cachedNaturalHeight.px,
                    maxHeight = cachedNaturalHeight.px,
                ),
            )
        } else {
            measurable.measure(constraints.copy(minHeight = 0)).also {
                if (cacheNaturalHeight) cachedNaturalHeight.px = it.height
            }
        }
        val naturalHeight = if (cacheNaturalHeight) {
            cachedNaturalHeight.px
        } else {
            placeable.height
        }
        val reservedPx = reservedHeight.roundToPx()
        val expandedReported = (naturalHeight - reservedPx).coerceAtLeast(0)
        val height = (expandedReported * (1f - p)).toInt()
        layout(placeable.width, height) {
            placeable.placeRelative(
                0,
                -reservedTop.roundToPx() - (expandedReported - height),
            )
        }
    }
}

/** Expands the hit area vertically without growing the reported layout
 *  height: the child is measured at its full (clickable) height, but this
 *  node reports [extraVertical] less and shifts the child up by half the
 *  extra, so the visual content stays exactly where it was while the
 *  clickable bounds extend equally above and below it. The surrounding
 *  strip reserves matching content padding so the extended bounds stay
 *  inside the row's clip. */
private fun Modifier.expandedHitHeight(extraVertical: Dp): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minHeight = 0))
        val extraPx = extraVertical.roundToPx()
        layout(placeable.width, (placeable.height - extraPx).coerceAtLeast(0)) {
            placeable.placeRelative(0, -extraPx / 2)
        }
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FolderMemberStrip(
    folder: com.iduanju.jiebudiao.data.HomeFolder,
    members: List<HomePageRef>,
    activeKey: String,
    horizontalPadding: Dp,
    onSelectMember: (HomePageRef) -> Unit,
    onManageFolder: () -> Unit,
    onRenameSource: (HomePageRef) -> Unit,
    onToast: (String) -> Unit,
    /** False for built-in type big-categories: members cannot be moved out or managed as a folder. */
    manageable: Boolean = true,
    /** Deferred read: 0 = fully shown, 1 = height and alpha collapsed to 0
     *  (sticky-title state). Layer/layout lambdas + derived booleans only. */
    collapseProgress: () -> Float = { 0f },
    /** False once the chrome is over half collapsed / faded out. */
    interactive: Boolean = true,
    /** Whole-strip fade for reduced motion (see ChannelBar). Deferred read. */
    contentAlpha: () -> Float = { 1f },
) {
    val c = IdjThemeColors
    val app = IdjApp.instance
    val settings = app.settings
    val haptic = LocalHapticFeedback.current
    val latestCollapse by rememberUpdatedState(collapseProgress)
    val latestContentAlpha by rememberUpdatedState(contentAlpha)
    val collapse: () -> Float = { latestCollapse().coerceIn(0f, 1f) }
    val stripEnabled by remember(interactive) {
        derivedStateOf { interactive && collapse() < 0.98f }
    }
    var memberMenuKey by remember { mutableStateOf<String?>(null) }
    val menuCloseDue by remember { derivedStateOf { collapse() > 0.35f } }
    LaunchedEffect(menuCloseDue) { if (menuCloseDue) memberMenuKey = null }

    LazyRow(
        modifier = Modifier
            // Whole-cell hit areas without growing the strip: the row
            // reserves 10dp above and 10dp below the ~28dp chips (48dp hit
            // height) via content padding. One collapseHeight layout folds
            // in that reservation (12dp reserved, 10dp top shift): the
            // chips' natural height is cached after first measure and only
            // the reported height changes with progress, so morph frames
            // neither re-measure content at a new height nor recompose.
            // Clip is outermost so it clips to the reported (shrinking)
            // bounds. The reported expanded height (chip + 8dp bottom gap)
            // never moves learnedStripHeight.
            .clip(RectangleShape)
            .then(if (!stripEnabled) Modifier.clearAndSetSemantics {} else Modifier)
            // No own collapse any more: the strip lives inside the header
            // block and rolls off-screen with it (HomeTopBar translation);
            // collapse() only gates taps / closes the member menu.
            .graphicsLayer { alpha = latestContentAlpha() }
            .collapseHeight(
                { 0f },
                cacheNaturalHeight = true,
                reservedHeight = 12.dp,
                reservedTop = 10.dp,
            )
            .fillMaxWidth(),
        userScrollEnabled = stripEnabled,
        // Each chip carries 3.5dp of horizontal padding inside its hit
        // area, so the row needs no inter-item dead zone; the start/end
        // insets shrink by the same 3.5dp to keep the visual gutter and
        // the 7dp visual gap between chips unchanged.
        contentPadding = PaddingValues(
            start = (horizontalPadding - 3.5.dp).coerceAtLeast(0.dp),
            end = (horizontalPadding - 3.5.dp).coerceAtLeast(0.dp),
            top = 10.dp,
            bottom = 10.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(members, key = { it.key }) { m ->
            val on = m.key == activeKey
            val chipInteraction = remember { MutableInteractionSource() }
            Box {
                Box(
                    Modifier.expandedHitHeight(20.dp)
                        .combinedClickable(
                            interactionSource = chipInteraction,
                            indication = null,
                            enabled = stripEnabled,
                            onClick = {
                                // Same selection haptic as the bottom dock;
                                // re-tapping the current member does not buzz.
                                if (!on) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectMember(m)
                            },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                memberMenuKey = m.key
                            },
                        )
                        .padding(horizontal = 3.5.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.clip(CircleShape)
                            .background(if (on) c.accentSoft else Color.Transparent)
                            .border(if (on) 1.dp else 0.8.dp, if (on) c.accent.copy(alpha = 0.7f) else c.accentLine, CircleShape)
                            .pressWash(chipInteraction)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text(m.label, color = if (on) c.accent else c.secondary, fontSize = 13.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal)
                    }
                }
                DropdownMenu(expanded = memberMenuKey == m.key, onDismissRequest = { memberMenuKey = null }) {
                    if (manageable) {
                        DropdownMenuItem(
                            text = { Text("移出文件夹到顶栏") },
                            onClick = {
                                memberMenuKey = null
                                settings.removeSourceFromFolder(m.key)
                                onToast("已将「${m.label}」移出「${folder.name}」")
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("修改显示别名") },
                        onClick = { memberMenuKey = null; onRenameSource(m) },
                    )
                    (m.target as? PluginStore.Installed)?.let { pl ->
                        DropdownMenuItem(
                            text = { Text("停用该插件", color = c.danger) },
                            onClick = { memberMenuKey = null; app.plugins.setEnabled(pl.id, false) },
                        )
                    }
                    (m.target as? CMSSite)?.let { site ->
                        DropdownMenuItem(
                            text = { Text("停用采集站", color = c.danger) },
                            onClick = { memberMenuKey = null; app.cms.setEnabled(site.key, false) },
                        )
                    }
                }
            }
        }
        if (manageable) item(key = "manage_folder_btn") {
            val manageInteraction = remember { MutableInteractionSource() }
            Box(
                Modifier.expandedHitHeight(20.dp)
                    .clickable(
                        interactionSource = manageInteraction,
                        indication = null,
                        enabled = stripEnabled,
                        onClick = onManageFolder,
                    )
                    .padding(horizontal = 3.5.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.clip(CircleShape).background(Color.Transparent).border(0.8.dp, c.accentLine, CircleShape)
                        .pressWash(manageInteraction)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text("+ 管理", color = c.secondary, fontSize = 12.5.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
internal fun HomeFolderEditorDialog(
    initialFolder: com.iduanju.jiebudiao.data.HomeFolder?,
    seedSourceKey: String? = null,
    allSources: List<HomePageRef>,
    onDismiss: () -> Unit,
    onSave: (com.iduanju.jiebudiao.data.HomeFolder) -> Unit,
    onDissolve: (() -> Unit)? = null,
    onBeforeDisableLock: (((() -> Unit)) -> Unit)? = null,
    onManageFallbackPassword: (() -> Unit)? = null,
    fallbackPasswordSet: Boolean = false,
) {
    val c = IdjThemeColors
    val candidates = remember(allSources) { allSources.filter { it.canHideFromHome } }
    var name by remember { mutableStateOf(initialFolder?.name ?: "") }
    var icon by remember { mutableStateOf(initialFolder?.icon ?: "folder") }
    var locked by remember { mutableStateOf(initialFolder?.locked ?: false) }
    val selectedKeys = remember {
        mutableStateListOf<String>().apply {
            if (initialFolder != null) addAll(initialFolder.sourceKeys)
            else if (seedSourceKey != null) add(seedSourceKey)
        }
    }
    var filterQ by remember { mutableStateOf("") }
    val filtered = remember(candidates, filterQ) {
        val q = filterQ.trim()
        if (q.isEmpty()) candidates else candidates.filter { it.label.contains(q, true) || it.rawLabel.contains(q, true) }
    }

    GlassDialog(onDismiss, title = if (initialFolder == null) "新建文件夹" else "编辑文件夹") {
        Text(if (initialFolder == null) "新建顶栏文件夹" else "编辑文件夹 · ${initialFolder.name}", color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        GlassTextField(name, { name = it }, placeholder = "文件夹名称（如：短剧、影视、私密）")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("folder" to "默认", "bolt" to "短剧", "film" to "影视", "server" to "采集").forEach { (ic, lb) ->
                val on = icon == ic
                Box(
                    Modifier.clip(CircleShape).background(if (on) c.accent else c.card)
                        .border(0.8.dp, if (on) c.accent else c.cardBorder, CircleShape)
                        .clickable { icon = ic }.padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(lb, color = if (on) c.onAccent else c.secondary, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
                }
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.clip(CircleShape).background(if (locked) c.accentSoft else c.card)
                    .border(0.8.dp, if (locked) c.accent else c.cardBorder, CircleShape)
                    .clickable { if (locked && initialFolder != null && onBeforeDisableLock != null) onBeforeDisableLock { locked = false } else locked = !locked }.padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(if (locked) "隐私锁: 开" else "隐私锁: 关", color = if (locked) c.accent else c.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (initialFolder != null) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("兜底密码：${if (fallbackPasswordSet) "已设置" else "未设置"}", color = c.secondary, fontSize = 13.sp)
                GlassButton(if (fallbackPasswordSet) "设置 / 修改" else "设置", onClick = { onManageFallbackPassword?.invoke() })
            }
        }
        if (candidates.size > 6) {
            Spacer(Modifier.height(8.dp))
            GlassTextField(filterQ, { filterQ = it }, placeholder = "搜索片源…")
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.heightIn(max = 220.dp).fillMaxWidth()) {
            items(filtered, key = { it.key }) { item ->
                val checked = item.key in selectedKeys
                Row(
                    Modifier.fillMaxWidth().clickable {
                        if (checked) selectedKeys.remove(item.key) else selectedKeys.add(item.key)
                    }.padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (checked) "✓ " else "○ ", color = if (checked) c.accent else c.tertiary, fontWeight = FontWeight.Bold)
                    Text(item.label, color = c.text, fontSize = 14.5.sp, fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            if (initialFolder != null && onDissolve != null) {
                GlassButton("解散", Modifier.weight(0.8f), ButtonTone.Glass) { onDissolve() }
            } else {
                GlassButton("取消", Modifier.weight(0.8f), ButtonTone.Glass) { onDismiss() }
            }
            GlassButton("保存 (${selectedKeys.size})", Modifier.weight(1.2f), ButtonTone.Tinted, enabled = selectedKeys.isNotEmpty()) {
                onSave(
                    com.iduanju.jiebudiao.data.HomeFolder(
                        id = initialFolder?.id ?: "new",
                        name = name.ifBlank { "精选分组" },
                        icon = icon,
                        sourceKeys = selectedKeys.toList(),
                        lastActiveKey = initialFolder?.lastActiveKey ?: selectedKeys.firstOrNull(),
                        locked = locked,
                    )
                )
            }
        }
    }
}

/** Yimeng-inspired editorial channel tab: 24 sp heavy ink + hand-drawn
 *  scribble ring & wavy crayon underline. The ring/underline and the
 *  visible active label live on HomeScreen's resident overlay title (one
 *  element morphing expanded -> sticky); the active tab here keeps only
 *  its layout width, centre report, icon/badge and press wash. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelTab(
    label: String,
    on: Boolean,
    /** Selected only: the overlay title's actual text (current member
     *  name). The invisible reserve text below measures this instead of
     *  [label] at the same 24sp ExtraBold, so the cell width matches
     *  the overlay and neighbouring tabs are pushed clear of it. */
    reserveLabel: String? = null,
    leadingIcon: ImageVector? = null,
    badgeText: String? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    /** Header collapse progress, deferred read: only the active tab's
     *  icon/badge read it, inside their graphicsLayer (scale+alpha).
     *  Nothing reads it in composition and no layout property (fontSize,
     *  cell height, padding) is driven by it, so scroll/fling frames are
     *  transform+opacity only. */
    collapseProgress: () -> Float = { 0f },
    /** Active label centre x in root px (overlay title's expanded spot). */
    onLabelCenterChanged: ((Float) -> Unit)? = null,
) {
    val c = IdjThemeColors
    val tabInteraction = remember { MutableInteractionSource() }
    Box(
        // Fixed 48dp whole-cell hit height in both states: collapse is
        // visual (overlay title rises/scales, tabs fade) and never changes
        // layout height. The 10dp horizontal padding sits inside the
        // clickable bounds (the row's old 20dp inter-item gap and insets
        // moved in here), and pressWash gives bounded press feedback over
        // the whole cell.
        Modifier.heightIn(min = 48.dp)
            .pressWash(tabInteraction)
            .combinedClickable(
                interactionSource = tabInteraction,
                indication = null,
                enabled = enabled,
                role = Role.Tab,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 10.dp)
            .semantics { contentDescription = "home.channel.$label" },
        contentAlignment = Alignment.BottomStart,
    ) {
        Box(Modifier.padding(bottom = 7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (leadingIcon != null) {
                    Icon(
                        leadingIcon,
                        null,
                        tint = if (on) c.accent else c.secondary,
                        modifier = Modifier
                            .graphicsLayer {
                                // Icon scales+fades out with progress on the
                                // active tab; layout size stays fixed.
                                val s = if (on) {
                                    1f - collapseProgress().coerceIn(0f, 1f)
                                } else {
                                    1f
                                }
                                alpha = s
                                scaleX = s
                                scaleY = s
                            }
                            .size((if (on) 16f else 14f).dp)
                            .padding(end = 3.dp),
                    )
                }
                Text(
                    // Selected: reserve the overlay label's width (member
                    // name, e.g. 红果短剧), not this tab's label — the
                    // overlay is what is drawn over this slot, so the
                    // cell must be as wide as the overlay text or it
                    // covers the neighbouring tabs. Same 24sp ExtraBold
                    // as the overlay, so widths match exactly and the
                    // reported centre is the overlay's expanded centre.
                    if (on) reserveLabel ?: label else label,
                    color = if (on) c.text else c.secondary,
                    // Fixed sizes: the active label's visual shrink is the
                    // overlay title's graphicsLayer scale, not a fontSize
                    // interpolation (which would re-measure text per frame).
                    // Serif both states; the selected reserve must match
                    // HomeTopBar's overlay titleStyle exactly (26sp serif
                    // Normal) so widths/centre agree.
                    fontFamily = FontFamily.Serif,
                    fontSize = if (on) 26.sp else 17.sp,
                    lineHeight = if (on) 29.sp else 22.sp,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .graphicsLayer {
                            // Active label alpha is constantly 0: it only
                            // reserves layout width and reports its centre
                            // for the overlay title, which is the one
                            // visible label in both states.
                            alpha = if (on) 0f else 1f
                        }
                        .then(
                            if (on && onLabelCenterChanged != null) {
                                Modifier.onGloballyPositioned { coords ->
                                    onLabelCenterChanged(
                                        coords.positionInRoot().x + coords.size.width / 2f,
                                    )
                                }
                            } else {
                                Modifier
                            },
                        ),
                )
                if (badgeText != null) {
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier
                            .graphicsLayer {
                                // Badge scales+fades out with progress on
                                // the active tab; it stays composed so its
                                // layout width never jumps mid-morph.
                                val s = if (on) {
                                    1f - collapseProgress().coerceIn(0f, 1f)
                                } else {
                                    1f
                                }
                                alpha = s
                                scaleX = s
                                scaleY = s
                            }
                            .clip(CircleShape)
                            .background(if (on) c.accent else c.card)
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                    ) {
                        Text(
                            badgeText,
                            color = if (on) c.onAccent else c.secondary,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
    }
}

/** Smoothstep easing on a clamped [0,1] input; shared by the chrome morph
 *  phase windows in ChannelBar and the sticky title / icon choreography. */
internal fun smoothStep01(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * Hand-drawn scribble ellipse around the content (the overlay title's ring:
 * it travels with the one morphing label and fades with collapse progress).
 * [maxOverflow] caps how far the ring may spill past the content edge (the
 * overlay title keeps it out of the icon zones).
 */
internal fun Modifier.scribbleRing(
    label: String,
    color: Color,
    /** Deferred read: evaluated in the draw phase, invalidates draw only. */
    alpha: () -> Float,
    drawnFraction: Float = 1f,
    maxOverflow: Dp? = null,
): Modifier = drawBehind {
    val p = drawnFraction.coerceIn(0f, 1f)
    val alpha = alpha()
    if (p > 0.03f && alpha > 0.003f) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        var rx = size.width * 0.56f + 6.dp.toPx()
        if (maxOverflow != null) rx = minOf(rx, size.width / 2f + maxOverflow.toPx())
        val ry = size.height * 0.54f + 2.dp.toPx()
        val fullPath = androidx.compose.ui.graphics.Path()
        for (k in 0..32) {
            val t = k.toFloat() / 32f
            val ang = t * 2.0 * kotlin.math.PI * 1.08 - 0.35
            val wob = (1.0 + 0.045 * kotlin.math.sin(ang * 3.0 + label.hashCode())).toFloat()
            val x = cx + kotlin.math.cos(ang).toFloat() * wob * rx
            val y = cy + kotlin.math.sin(ang).toFloat() * wob * ry
            if (k == 0) fullPath.moveTo(x, y) else fullPath.lineTo(x, y)
        }
        val pm = androidx.compose.ui.graphics.PathMeasure()
        pm.setPath(fullPath, false)
        val seg = androidx.compose.ui.graphics.Path()
        pm.getSegment(0f, pm.length * p, seg, true)
        drawPath(
            seg,
            color = color.copy(alpha = alpha.coerceIn(0f, 1f)),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.4.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round),
        )
    }
}

/**
 * Two hand-drawn gold strands under the home header title, based on
 * the reference artwork
 * (workspace/proactivity/editorial-wave-20261221/user-wave.svg,
 * viewBox 0 -2 340 50): two closed filled polygons in one horizontal
 * gold gradient (#D4B17F -> #B28F5A), the same in dark and light.
 * The caller passes exactly the displayed title width, so neither
 * tail passes the title's right end or runs under a side title.
 *
 * Deviations from the artwork, all deliberate:
 * - The main strand is rebuilt as a centreline ribbon whose
 *   half-thickness decreases strictly monotonically from the thick
 *   left end (13.8 SVG units) to the tail tip, replacing the
 *   artwork's near-constant mid-section thickness. Its centreline
 *   follows the artwork's big-S sweep, but the tail flicks up
 *   earlier and extends to x = 300 so that, past the crossing with
 *   the second strand at ~0.72 of the width, the main tail runs
 *   clear above the second strand and is fully exposed instead of
 *   being covered by it or merely tangent to it.
 * - The second strand keeps the artwork's point list verbatim and
 *   is drawn with NO vertical offset (the earlier -0.30 * canvas
 *   lift pushed it up over the main tail and, at a short title's
 *   narrow width, would have clipped it against the canvas top).
 *   With no lift the head/tail crossing sits at ~0.72 of the width
 *   and both tails separate past it: main above ending at x = 300,
 *   second below ending at x = 336.
 *
 * Scaling is anisotropic below the preview width so a short title
 * stays legible: x always scales by sX = waveWidth / 340, while y
 * scales by sY = max(sX, 16.5 / 35.7 dp per SVG unit). At the
 * preview title (waveWidth ~156dp, sX ~0.46) the two agree and the
 * canvas is 17dp (35.7 * sY + 0.5, header budget 91dp = 3 top + 52
 * title box + 17 wave + 2 gap + 13 kicker + 4 bottom). A short
 * title such as 4K (waveWidth ~45dp) compresses only in x: strand
 * thickness, strand separation and the 17dp canvas height stay at
 * the preview values instead of collapsing to a ~4.7dp ink height,
 * and nothing is clipped. A long title wider than ~156dp scales
 * uniformly in both axes. The canvas height is a max() of
 * continuous functions, so morphing between short and long titles
 * never jumps, and the header height is the same 91dp for the
 * preview and 4K titles. Ink y in [-0.2, 31.9] is centred in the
 * canvas by y' = (y + 2) * sY + 0.25dp.
 *
 * Fill replicates the SVG gradient's objectBoundingBox semantics:
 * each strand gets its own Brush.horizontalGradient spanning its
 * scaled bbox minX..maxX. [drawnFraction] reveals each strand by a
 * left-to-right clipRect across its own bbox (main 1.5-300 with the
 * fraction itself, second 187.9-336 lagging 0.12 of the fraction),
 * so the pair is drawn in on a channel switch and is complete at 1.
 * Paint order is main first, second on top where they cross, as in
 * the artwork.
 */
// Main strand centreline (x, centreY, halfThickness in SVG units).
// Half-thickness strictly decreases left -> right, so the ribbon is
// thickest at the left end and tapers monotonically to the tail tip
// at (300, 13.6); vertical thickness samples: 13.2 at x = 15,
// 9.4 at x = 80, 7.3 at x = 140, 5.5 at x = 200, 4.7 at x = 230,
// 3.7 at x = 255, 2.0 at x = 285.
private val WaveMainCentreline = listOf(
        Triple(8f, 25f, 6.9f), Triple(14f, 22.4f, 6.65f),
        Triple(20f, 19.6f, 6.35f), Triple(28f, 16.2f, 6f),
        Triple(38f, 13f, 5.65f), Triple(50f, 10f, 5.35f),
        Triple(62f, 7.9f, 5.05f), Triple(74f, 6.1f, 4.8f),
        Triple(86f, 4.9f, 4.55f), Triple(98f, 4.2f, 4.35f),
        Triple(110f, 4.4f, 4.15f), Triple(122f, 5.6f, 3.95f),
        Triple(134f, 7.8f, 3.75f), Triple(146f, 10.8f, 3.55f),
        Triple(158f, 14.2f, 3.35f), Triple(170f, 17.6f, 3.18f),
        Triple(182f, 20.8f, 3f), Triple(194f, 23.6f, 2.85f),
        Triple(206f, 25.9f, 2.68f), Triple(218f, 27.6f, 2.52f),
        Triple(228f, 28.3f, 2.38f), Triple(238f, 27.2f, 2.2f),
        Triple(248f, 24.6f, 2f), Triple(258f, 21.6f, 1.75f),
        Triple(268f, 19.2f, 1.5f), Triple(278f, 17.2f, 1.22f),
        Triple(288f, 15.6f, 0.92f), Triple(300f, 13.6f, 0f),
)

// Main strand polygon generated from the centreline ribbon: left
// cap point, lower edge left -> right to the tail tip, then the
// upper edge back right -> left.
private val WaveMainPoints: List<Pair<Float, Float>> = buildList {
    add(1.5f to 27.5f)
    WaveMainCentreline.dropLast(1).forEach { (x, cy, half) -> add(x to cy + half) }
    val tip = WaveMainCentreline.last()
    add(tip.first to tip.second)
    WaveMainCentreline.dropLast(1).asReversed().forEach { (x, cy, half) ->
        add(x to cy - half)
    }
}

// Second strand polygon, verbatim from user-wave.svg (x to y, SVG units).
private val WaveSecondPoints = listOf(
        187.9f to 15.9f, 202.1f to 17.5f, 219.7f to 19.7f, 237.4f to 24.6f, 257.5f to 28.8f, 278.6f to 31f,
        299.6f to 28.9f, 317.7f to 24.4f, 330.9f to 20.5f, 336f to 18f, 327.5f to 19.7f, 312.2f to 23f,
        294.3f to 26.1f, 275.7f to 26.8f, 257.7f to 25.6f, 240.2f to 21.1f, 224f to 17.7f, 207.7f to 15.5f,
        193.8f to 14.3f, 188.3f to 14.1f,
)

@Composable
internal fun WavyUnderline(
    width: Dp,
    drawnFraction: Float = 1f,
    modifier: Modifier = Modifier,
) {
    // Canvas height follows the y scale (see the doc above): floored
    // at 17dp so a short title's narrow wave keeps the preview
    // strand thickness / separation and the 91dp header height,
    // growing uniformly once the title is wider than ~156dp.
    val scaleX = width.value / 340f
    val scaleY = maxOf(scaleX, 16.5f / 35.7f)
    val canvasHeight = (35.7f * scaleY + 0.5f).dp
    androidx.compose.foundation.Canvas(modifier.size(width, canvasHeight)) {
        val fraction = drawnFraction.coerceIn(0f, 1f)
        if (fraction <= 0f || size.width <= 0f) return@Canvas
        val pxPerDp = 1.dp.toPx()
        // sX in px per SVG unit horizontally; sY floored at the
        // preview scale so narrow waves compress only in x.
        // x' = x * sX, y' = (y + 2) * sY + 0.25dp (ink centred).
        val sX = size.width / 340f
        val sY = maxOf(sX, 16.5f / 35.7f * pxPerDp)
        val yPadPx = 0.25f * pxPerDp
        fun strandPath(
            points: List<Pair<Float, Float>>,
        ): androidx.compose.ui.graphics.Path {
            val path = androidx.compose.ui.graphics.Path()
            points.forEachIndexed { i, (x, y) ->
                val px = x * sX
                val py = (y + 2f) * sY + yPadPx
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            return path
        }
        // One strand: clipRect reveal front sweeping its scaled bbox
        // left -> right, filled with the gold gradient spanning that
        // same bbox (SVG objectBoundingBox), so the gradient is fixed
        // to the strand and the clip only uncovers it.
        fun androidx.compose.ui.graphics.drawscope.DrawScope.drawStrand(
            points: List<Pair<Float, Float>>,
            bboxMinX: Float,
            bboxMaxX: Float,
            strandFraction: Float,
        ) {
            if (strandFraction <= 0f) return
            val left = bboxMinX * sX
            val right = bboxMaxX * sX
            val front = left + (right - left) * strandFraction.coerceIn(0f, 1f)
            withTransform({ clipRect(left = 0f, top = 0f, right = front, bottom = size.height) }) {
                drawPath(
                    path = strandPath(points),
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color(0xFFD4B17F), Color(0xFFB28F5A)),
                        startX = left,
                        endX = right,
                    ),
                )
            }
        }
        // Main strand first, second strand on top where they cross —
        // same paint order as user-wave.svg, so the crossing shows the
        // second strand's gradient (its bbox differs from the main
        // strand's). Second lags the shared draw-in fraction by 0.12.
        // No vertical offset on either strand: the crossing and the
        // separated tails come from the geometry itself.
        drawStrand(
            WaveMainPoints,
            bboxMinX = 1.5f,
            bboxMaxX = 300f,
            strandFraction = fraction,
        )
        drawStrand(
            WaveSecondPoints,
            bboxMinX = 187.9f,
            bboxMaxX = 336f,
            strandFraction = ((fraction - 0.12f) / 0.88f).coerceIn(0f, 1f),
        )
    }
}
