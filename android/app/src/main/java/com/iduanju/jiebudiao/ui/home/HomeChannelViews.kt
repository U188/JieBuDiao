package com.iduanju.jiebudiao.ui.home

import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.iduanju.jiebudiao.ui.components.*
import dev.chrisbanes.haze.hazeSource

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.material.icons.outlined.School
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.util.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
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
    STUDY("学习强国"),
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
        "study" -> HomeChannelBucket.STUDY
        else -> HomeChannelBucket.OTHER
    }
    HomePageKind.BUILTIN, HomePageKind.FEATURE -> HomeChannelBucket.BUILTIN
}

private fun homeBucketIcon(b: HomeChannelBucket): ImageVector = when (b) {
    HomeChannelBucket.SHORTDRAMA -> Icons.Outlined.Bolt
    HomeChannelBucket.VIDEO -> Icons.Outlined.Movie
    HomeChannelBucket.LIVE -> Icons.Outlined.LiveTv
    HomeChannelBucket.STUDY -> Icons.Outlined.School
    HomeChannelBucket.CMS -> Icons.Outlined.Dns
    HomeChannelBucket.BUILTIN -> Icons.Outlined.Widgets
    HomeChannelBucket.OTHER -> Icons.Outlined.Extension
}

private fun homeBucketTint(c: com.iduanju.jiebudiao.ui.theme.IdjColors, b: HomeChannelBucket): Color = when (b) {
    HomeChannelBucket.SHORTDRAMA -> c.accent
    HomeChannelBucket.VIDEO -> if (c.dark) Color(0xFF60A5FA) else Color(0xFF2563EB)
    HomeChannelBucket.LIVE -> c.danger
    HomeChannelBucket.STUDY -> if (c.dark) Color(0xFFFF8A80) else Color(0xFFC0392B)
    HomeChannelBucket.CMS -> c.accentWarm
    HomeChannelBucket.BUILTIN -> c.ok
    HomeChannelBucket.OTHER -> if (c.dark) Color(0xFFA78BFA) else Color(0xFF7C3AED)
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
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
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
            Text(value, color = valueColor, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
            if (suffix.isNotEmpty()) {
                Text(suffix, color = c.secondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(bottom = 1.dp))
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
            Modifier.fillMaxWidth().dsCard(16.dp).padding(vertical = 26.dp, horizontal = 16.dp),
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
        Column(Modifier.fillMaxWidth().dsCard(16.dp).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Folder, null, tint = c.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("顶栏文件夹分组", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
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
                            Modifier.clip(CircleShape).background(c.card).border(0.8.dp, c.cardBorder, CircleShape)
                                .clickable { val action = { wbEditingFolder = f }; if (onFolderSensitive != null) onFolderSensitive(f, action) else action() }.padding(horizontal = 11.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(folderIconVector(f.icon, f.locked), null, tint = c.accent, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(f.name, color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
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

            Column(Modifier.fillMaxWidth().dsCard(16.dp)) {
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
                    Text(bk.label, color = c.text, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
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
                                    fontSize = 14.5.sp,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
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
    Column(Modifier.fillMaxWidth().dsCard(16.dp)) {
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
            Text("功能频道与导航开关", color = c.text, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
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
            Column(Modifier.fillMaxWidth().dsCard(16.dp)) {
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
                                    fontSize = 15.sp,
                                    fontWeight = if (isDragging || entry is HomeTopEntry.Folder) FontWeight.Bold else FontWeight.Medium,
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
    Box(modifier.pressClick(0.97f, onClick = onClick).clip(RoundedCornerShape(12.dp))
        .background(if (on) c.text else c.glass)
        .border(0.9.dp, if (on) c.accent.copy(alpha = 0.55f) else c.hairline, RoundedCornerShape(12.dp))
        .semantics { selected = on }.heightIn(min = 44.dp).padding(horizontal = 6.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(text, color = if (on) c.bg else c.text, fontSize = 14.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Both title-row ends fade out, hinting the row scrolls horizontally. */
private fun Modifier.fadeChannelEnds(): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        drawRect(
            Brush.horizontalGradient(
                0f to Color.Transparent, 0.035f to Color.Black,
                0.93f to Color.Black, 1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

/** Mixed Top-Bar supporting standalone tabs + Folder tabs + long-press context menus. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChannelBar(
    entries: List<HomeTopEntry>,
    activeKey: String,
    /** Superscript morph for unselected channels; off on the tablet rail (baseline-aligned capsules). */
    superscript: Boolean = true,
    startPadding: Dp = 20.dp,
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
) {
    val c = IdjThemeColors
    val app = IdjApp.instance
    val settings = app.settings
    val haptic = LocalHapticFeedback.current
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
    val density = LocalDensity.current
    LaunchedEffect(activeIdx) {
        // Spec: the active title settles at the left edge (start padding),
        // following channels trail to the right — never centered.
        suspend fun alignStart() {
            val info = state.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == activeIdx }
            if (item != null) {
                val target = with(density) { startPadding.toPx() }
                state.animateScrollBy(item.offset - target, DS.select())
            } else if (entries.isNotEmpty()) state.animateScrollToItem(activeIdx)
        }
        alignStart()
        // The morph widens the newly selected title after the first align;
        // align once more when it settles (unless the user is dragging).
        delay(380)
        if (!state.isScrollInProgress) alignStart()
    }

    var menuToken by remember { mutableStateOf<String?>(null) }
    var subFolderExpanded by remember { mutableStateOf(false) }

    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth().fadeChannelEnds(),
        contentPadding = PaddingValues(start = startPadding, end = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        itemsIndexed(entries, key = { _, e -> e.token }, contentType = { _, _ -> "channel" }) { i, entry ->
            val on = i == activeIdx
            Box {
                when (entry) {
                    is HomeTopEntry.Source -> {
                        ChannelTab(
                            label = entry.page.label,
                            on = on,
                            superscript = superscript,
                            showSlash = i > 0,
                            onClick = { onSelectSource(entry.page) },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                subFolderExpanded = false
                                menuToken = entry.token
                            },
                        )
                        DropdownMenu(
                            expanded = menuToken == entry.token,
                            onDismissRequest = { menuToken = null },
                        ) {
                            DropdownMenuItem(
                                text = { Text("置顶到最前") },
                                leadingIcon = { Icon(Icons.Outlined.PushPin, null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    menuToken = null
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
                                                menuToken = null
                                                settings.moveSourceToFolder(entry.page.key, f.id)
                                                onToast("已移入「${f.name}」")
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("   + 新建文件夹并移入…", color = c.accent, fontWeight = FontWeight.SemiBold) },
                                        onClick = {
                                            menuToken = null
                                            onNewFolderWithSource(entry.page.key)
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("修改显示别名") },
                                    leadingIcon = { Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(18.dp)) },
                                    onClick = { menuToken = null; onRenameSource(entry.page) },
                                )
                                if (entries.size > 1) {
                                    DropdownMenuItem(
                                        text = { Text("仅从顶栏收起") },
                                        leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null, modifier = Modifier.size(18.dp)) },
                                        onClick = {
                                            menuToken = null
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
                                        onClick = { menuToken = null; settings.updateShowMangaTab(false); onToast("已关闭「漫画」入口") },
                                    )
                                    HomeSource.novel -> DropdownMenuItem(
                                        text = { Text("关闭「小说」入口", color = c.danger) },
                                        leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                                        onClick = { menuToken = null; settings.updateShowNovelTab(false); onToast("已关闭「小说」入口") },
                                    )
                                    is PluginStore.Installed -> {
                                        val pl = entry.page.target
                                        DropdownMenuItem(
                                            text = { Text("停用该插件", color = c.danger) },
                                            leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                                            onClick = { menuToken = null; app.plugins.setEnabled(pl.id, false); onToast("已停用「${entry.page.label}」") },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("彻底卸载插件", color = c.danger) },
                                            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                                            onClick = { menuToken = null; app.plugins.remove(pl.id); onToast("已卸载「${pl.name}」") },
                                        )
                                    }
                                    is CMSSite -> {
                                        val site = entry.page.target
                                        DropdownMenuItem(
                                            text = { Text("停用采集站", color = c.danger) },
                                            leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                                            onClick = { menuToken = null; app.cms.setEnabled(site.key, false); onToast("已停用「${entry.page.label}」") },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("删除采集站", color = c.danger) },
                                            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                                            onClick = { menuToken = null; app.cms.remove(site.key); onToast("已删除「${site.name}」") },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is HomeTopEntry.Folder -> {
                        val lockedNow = entry.folder.locked && entry.folder.id !in settings.unlockedFolderIds
                        ChannelTab(
                            label = entry.folder.name,
                            on = on,
                            superscript = superscript,
                            showSlash = i > 0,
                            leadingIcon = folderIconVector(entry.folder.icon, lockedNow),
                            badgeText = if (lockedNow) "锁" else "${entry.members.size}",
                            onClick = { onSelectFolder(entry.folder, entry.members) },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                menuToken = entry.token
                            },
                        )
                        DropdownMenu(
                            expanded = menuToken == entry.token,
                            onDismissRequest = { menuToken = null },
                        ) {
                            DropdownMenuItem(
                                text = { Text("编辑文件夹") },
                                leadingIcon = { Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(18.dp)) },
                                onClick = { menuToken = null; val action = { onEditFolder(entry.folder) }; if (onFolderSensitive != null) onFolderSensitive(entry.folder, action) else action() },
                            )
                            DropdownMenuItem(
                                text = { Text("添加 / 移出片源") },
                                leadingIcon = { Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp)) },
                                onClick = { menuToken = null; val action = { onEditFolder(entry.folder) }; if (onFolderSensitive != null) onFolderSensitive(entry.folder, action) else action() },
                            )
                            DropdownMenuItem(
                                text = { Text("仅搜此文件夹") },
                                leadingIcon = { Icon(Icons.Filled.Search, null, tint = c.accent, modifier = Modifier.size(18.dp)) },
                                onClick = { menuToken = null; val action = { onSearchFolder(entry.folder.id) }; if (onFolderSensitive != null) onFolderSensitive(entry.folder, action) else action() },
                            )
                            DropdownMenuItem(
                                text = { Text("整组停用片源") },
                                leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    menuToken = null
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
                                    menuToken = null
                                    val action = { if (!entry.folder.locked) settings.updateFolder(entry.folder.copy(locked = true)) else { settings.markFolderUnlocked(entry.folder.id, true); settings.updateFolder(entry.folder.copy(locked = false)); settings.markFolderUnlocked(entry.folder.id, false) } }
                                    if (entry.folder.locked && onFolderSensitive != null) onFolderSensitive(entry.folder, action) else if (!entry.folder.locked && onFolderEnableLock != null) onFolderEnableLock(entry.folder, action) else action()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("置顶此文件夹") },
                                leadingIcon = { Icon(Icons.Outlined.PushPin, null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    menuToken = null
                                    settings.pinTopBarToken(entry.token, visibleTokens)
                                    onToast("已置顶「${entry.folder.name}」")
                                },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("解散文件夹", color = c.danger) },
                                leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = c.danger, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    menuToken = null
                                    val action = { settings.dissolveFolder(entry.folder.id); onToast("已解散「${entry.folder.name}」，片源已放回顶栏") }
                                    if (onFolderSensitive != null) onFolderSensitive(entry.folder, action) else action()
                                },
                            )
                        }
                    }

                is HomeTopEntry.Group -> {
                    ChannelTab(
                        label = entry.group.label,
                        on = on,
                        superscript = superscript,
                        showSlash = i > 0,
                        leadingIcon = folderIconVector(entry.group.icon, false),
                        badgeText = "${entry.members.size}",
                        onClick = { onSelectGroup(entry) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            menuToken = entry.token
                        },
                    )
                    DropdownMenu(
                        expanded = menuToken == entry.token,
                        onDismissRequest = { menuToken = null },
                    ) {
                        DropdownMenuItem(
                            text = { Text("仅搜此大类") },
                            leadingIcon = { Icon(Icons.Filled.Search, null, tint = c.accent, modifier = Modifier.size(18.dp)) },
                            onClick = { menuToken = null; onSearchFolder(entry.token) },
                        )
                        DropdownMenuItem(
                            text = { Text("置顶此大类") },
                            leadingIcon = { Icon(Icons.Outlined.PushPin, null, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                menuToken = null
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
                                menuToken = null
                                val pIds = entry.members.mapNotNull { (it.target as? PluginStore.Installed)?.id }
                                if (pIds.isNotEmpty()) app.plugins.setEnabledBatch(pIds.toSet(), false)
                                onToast("已整组停用「${entry.group.label}」片源")
                            },
                        )
                    }
                }
            }
        }
    }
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
) {
    val c = IdjThemeColors
    val app = IdjApp.instance
    val settings = app.settings
    val haptic = LocalHapticFeedback.current
    var memberMenuKey by remember { mutableStateOf<String?>(null) }

    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        contentPadding = PaddingValues(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(members, key = { it.key }) { m ->
            val on = m.key == activeKey
            Box {
                Box(
                    Modifier.clip(CircleShape)
                        .background(if (on) c.accentSoft else c.card)
                        .border(if (on) 1.dp else 0.8.dp, if (on) c.accent.copy(alpha = 0.55f) else c.cardBorder, CircleShape)
                        .combinedClickable(
                            onClick = { onSelectMember(m) },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                memberMenuKey = m.key
                            },
                        )
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Text(m.label, color = if (on) c.accent else c.secondary, fontSize = 12.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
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
            Box(
                Modifier.clip(CircleShape).background(c.card).border(0.8.dp, c.cardBorder, CircleShape)
                    .clickable(onClick = onManageFolder).padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text("+ 管理", color = c.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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

/**
 * Editorial channel title tab. Selected: 30 sp Serif w400 ink title with a
 * hand-drawn accent wave exactly as wide as the measured title text.
 * Unselected: 14 sp superscript outline capsule (top roughly level with the
 * big title) preceded by a thin slash separator. Switching morphs font size,
 * raise, capsule padding/border and the wave together on one spring, so the
 * tapped name drops and grows into the title while the old title shrinks and
 * rises into the superscript row. On the tablet rail ([superscript] off) the
 * capsules stay baseline-aligned instead of rising.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelTab(
    label: String,
    on: Boolean,
    leadingIcon: ImageVector? = null,
    badgeText: String? = null,
    superscript: Boolean = true,
    showSlash: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val c = IdjThemeColors
    val density = LocalDensity.current
    val fRaw by animateFloatAsState(if (on) 1f else 0f, DS.select(), label = "channelMorph")
    // DS.select() is an underdamped spring: f overshoots past [0,1], and the
    // derived capsule padding would go negative (IllegalArgumentException).
    val f = fRaw.coerceIn(0f, 1f)
    val textColor by animateColorAsState(
        if (on) c.text else c.secondary, tween(240), label = "channelColor",
    )
    var textWidthPx by remember(label) { mutableStateOf(0) }
    val fontSp = lerp(14f, 30f, f)
    val capsuleAlpha = (1f - f).coerceIn(0f, 1f)
    val raiseDp = if (superscript) lerp(11f, 0f, f) else 0f
    val capsulePadDp = lerp(9f, 0f, f)
    val iconDp = lerp(13f, 16f, f)
    Box(
        Modifier.heightIn(min = 60.dp).widthIn(min = 44.dp)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .semantics { contentDescription = "home.channel.$label"; selected = on },
        contentAlignment = Alignment.BottomStart,
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            if (showSlash) {
                // Slash slot (9dp + 8dp gap) collapses with the morph so the
                // selected title's left spacing matches an unselected tab's
                // rhythm instead of leaving a 17dp phantom gap.
                Box(
                    Modifier.offset(y = (-raiseDp / 2f).dp)
                        .padding(bottom = 10.dp)
                        .width((17f * (1f - f)).dp)
                        .height(16.dp)
                        .clipToBounds(),
                ) {
                    Box(
                        Modifier.size(9.dp, 16.dp)
                        .drawBehind {
                            drawLine(
                                color = c.tertiary.copy(alpha = 0.55f * capsuleAlpha),
                                start = Offset(0f, size.height),
                                end = Offset(size.width, 0f),
                                strokeWidth = 1.dp.toPx(),
                                cap = androidx.compose.ui.graphics.StrokeCap.Round,
                            )
                        },
                    )
                }
            }
            Column(Modifier.offset(y = (-raiseDp).dp)) {
                Box(
                    Modifier.clip(CircleShape)
                        .border(
                            1.dp,
                            c.hairline.copy(alpha = c.hairline.alpha * capsuleAlpha),
                            CircleShape,
                        )
                        .padding(
                            horizontal = capsulePadDp.dp,
                            vertical = lerp(3f, 0f, f).dp,
                        ),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (leadingIcon != null) {
                            Icon(
                                leadingIcon,
                                null,
                                tint = if (on) c.accent else c.secondary,
                                modifier = Modifier.size(iconDp.dp),
                            )
                            Spacer(Modifier.width(3.dp))
                        }
                        Text(
                            label,
                            color = textColor,
                            fontSize = fontSp.sp,
                            lineHeight = (fontSp * 1.12f).sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Normal,
                            letterSpacing = (-0.3f * f).sp,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.onSizeChanged { textWidthPx = it.width },
                        )
                        if (badgeText != null) {
                            Spacer(Modifier.width(4.dp))
                            Box(
                                Modifier.clip(CircleShape)
                                    .background(if (on) c.accent else c.card)
                                    .padding(horizontal = 6.dp, vertical = 1.5.dp),
                            ) {
                                Text(
                                    badgeText,
                                    color = if (on) c.onAccent else c.secondary,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
                // Wave under the title only, as wide as the measured title text
                // (onSizeChanged above), so it stretches with the morph.
                androidx.compose.foundation.Canvas(
                    Modifier
                        .padding(
                            start = (capsulePadDp + if (leadingIcon != null) iconDp + 3f else 0f).dp,
                        )
                        .width(with(density) { textWidthPx.toDp() })
                        .height(7.dp)
                        .graphicsLayer { alpha = f.coerceIn(0f, 1f) },
                ) {
                    if (size.width <= 0f) return@Canvas
                    val amp = 2.0.dp.toPx()
                    val mid = size.height / 2f
                    val wavelength = 20.dp.toPx()
                    val steps = maxOf(16, (size.width / 4f).toInt())
                    val path = androidx.compose.ui.graphics.Path()
                    for (k in 0..steps) {
                        val t = k.toFloat() / steps
                        val x = size.width * t
                        // Ends taper slightly, like a hand-drawn underline.
                        val taper = kotlin.math.sqrt(
                            kotlin.math.sin(kotlin.math.PI * t).toFloat().coerceAtLeast(0f),
                        )
                        val y = mid + kotlin.math.sin(
                            x / wavelength * 2.0 * kotlin.math.PI,
                        ).toFloat() * amp * taper
                        if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = c.accent,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                            width = 2.5.dp.toPx(),
                            cap = androidx.compose.ui.graphics.StrokeCap.Round,
                        ),
                    )
                }
            }
        }
    }
}
