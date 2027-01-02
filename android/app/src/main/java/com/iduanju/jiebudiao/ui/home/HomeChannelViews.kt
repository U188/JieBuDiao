package com.iduanju.jiebudiao.ui.home

import com.iduanju.jiebudiao.ui.theme.LocalHomeWallpaper
import com.iduanju.jiebudiao.ui.theme.wallGlass
import com.iduanju.jiebudiao.ui.theme.wallHeaderInk

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Camera
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.cms.CMSSite
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.homeSkin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 「筛选」 and the channel chevron open the same 频道 sheet. */
internal val HomeChannelSheetOpen = mutableStateOf(false)

/** Sub-tab chosen from the 频道 sheet, per home page label. */
object HomeSubSel { val map = androidx.compose.runtime.mutableStateMapOf<String, Int>() }
/** One-shot request from another tab (我的 → 漫画) to show a home source page. */
object HomeJump { var label by androidx.compose.runtime.mutableStateOf<String?>(null) }

@Composable
internal fun ChannelMasthead(
    modifier: Modifier = Modifier,
    entries: List<HomeTopEntry>,
    active: HomeTopEntry,
    menu: ChannelMenuState,
    onEditFolder: (com.iduanju.jiebudiao.data.HomeFolder) -> Unit,
    onNewFolderWithSource: (String) -> Unit,
    onRenameSource: (HomePageRef) -> Unit,
    onFind: (() -> Unit)?,
    onSearch: () -> Unit,
    onOpenChannelSheet: () -> Unit,
    channelButtonLabel: String,
    onSearchFolder: (String) -> Unit,
    onToast: (String) -> Unit,
    onFolderSensitive: (com.iduanju.jiebudiao.data.HomeFolder, () -> Unit) -> Unit,
    onFolderEnableLock: (com.iduanju.jiebudiao.data.HomeFolder, () -> Unit) -> Unit,
) {
    val app = IdjApp.instance
    val scope = rememberCoroutineScope()
    val settings = app.settings
    val colors = IdjThemeColors
    val wallpaper = LocalHomeWallpaper.current
    val header = wallpaper?.colors ?: homeSkin.headerColors
    @Composable fun Modifier.control() = if (wallpaper == null) ymControlSurface(CircleShape, floating = false, panel = header.card)
        else wallGlass(CircleShape, lens = true)
    val controlInk = header.secondary
    val haptics = rememberHaptics()
    val visibleTokens = remember(entries) { entries.map { it.token } }
    var menuToken by menu.optionsToken
    var subFolderExpanded by remember(menuToken) { mutableStateOf(false) }

    @Composable
    fun PinAction(entry: HomeTopEntry) {
        val position = entries.firstMovableIndex
        if (visibleTokens.indexOf(entry.token) <= position) return
        DropdownMenuItem(
            text = { Text(entries.pinActionTitle) },
            leadingIcon = { Icon(Icons.Outlined.PushPin, null, modifier = Modifier.size(18.dp)) },
            onClick = {
                menuToken = null
                if (entry is HomeTopEntry.Group) settings.setHomeHiddenBatch(entry.members.map { it.key }, false)
                settings.pinTopBarToken(entry.token, visibleTokens, position)
                onToast(if (position == 0) "已置顶「${entry.title}」" else "已将「${entry.title}」移到第二位")
            },
        )
    }

    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            Box(Modifier.onSizeChanged { menu.titleWidth.intValue = it.width }) {
                ChannelTab(
                    token = active.token,
                    label = active.title,
                    onClick = {
                        haptics.select()
                        if (entries.any { it.token != active.token }) menu.expanded = true else onOpenChannelSheet()
                    },
                    onLongClick = {
                        haptics.longPress()
                        menuToken = active.token
                    },
                )
                entries.firstOrNull { it.token == menuToken }?.let { entry ->
                    when (entry) {
                        is HomeTopEntry.Source -> DropdownMenu(
                            expanded = menuToken == entry.token,
                            onDismissRequest = { menuToken = null },
                        ) {
                            if (entry.page.canHideFromHome) {
                                PinAction(entry)
                                DropdownMenuItem(
                                    text = { Text(if (subFolderExpanded) "加入文件夹 ▾" else "加入文件夹 ▸") },
                                    leadingIcon = { Icon(Icons.Outlined.Folder, null, tint = colors.accent, modifier = Modifier.size(18.dp)) },
                                    onClick = { subFolderExpanded = !subFolderExpanded },
                                )
                                if (subFolderExpanded) {
                                    settings.homeFolders.filter { !it.locked || it.id in settings.unlockedFolderIds }.forEach { f ->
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
                                        text = { Text("   + 新建文件夹并移入…", color = colors.accent, fontWeight = FontWeight.SemiBold) },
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
                                        text = { Text("关闭「漫画」入口", color = colors.danger) },
                                        leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, tint = colors.danger, modifier = Modifier.size(18.dp)) },
                                        onClick = { menuToken = null; settings.updateShowMangaTab(false); onToast("已关闭「漫画」入口") },
                                    )
                                    HomeSource.novel -> DropdownMenuItem(
                                        text = { Text("关闭「小说」入口", color = colors.danger) },
                                        leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, tint = colors.danger, modifier = Modifier.size(18.dp)) },
                                        onClick = { menuToken = null; settings.updateShowNovelTab(false); onToast("已关闭「小说」入口") },
                                    )
                                    is PluginStore.Installed -> {
                                        val pl = entry.page.target
                                        DropdownMenuItem(
                                            text = { Text("停用该插件", color = colors.danger) },
                                            leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, tint = colors.danger, modifier = Modifier.size(18.dp)) },
                                            onClick = { menuToken = null; app.plugins.setEnabled(pl.id, false); onToast("已停用「${entry.page.label}」") },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("彻底卸载插件", color = colors.danger) },
                                            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = colors.danger, modifier = Modifier.size(18.dp)) },
                                            onClick = {
                                                menuToken = null
                                                scope.launch {
                                                    try {
                                                        withContext(Dispatchers.IO) { app.plugins.remove(pl.id) }
                                                    } catch (cancelled: CancellationException) {
                                                        throw cancelled
                                                    } catch (_: Exception) {
                                                        onToast("卸载「${pl.name}」失败，请重试")
                                                        return@launch
                                                    }
                                                    onToast("已卸载「${pl.name}」")
                                                }
                                            },
                                        )
                                    }
                                    is CMSSite -> {
                                        val site = entry.page.target
                                        DropdownMenuItem(
                                            text = { Text("停用采集站", color = colors.danger) },
                                            leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, tint = colors.danger, modifier = Modifier.size(18.dp)) },
                                            onClick = { menuToken = null; app.cms.setEnabled(site.key, false); onToast("已停用「${entry.page.label}」") },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("删除采集站", color = colors.danger) },
                                            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = colors.danger, modifier = Modifier.size(18.dp)) },
                                            onClick = { menuToken = null; app.cms.remove(site.key); onToast("已删除「${site.name}」") },
                                        )
                                    }
                                }
                            } else {
                                DropdownMenuItem(text = { Text("管理频道") }, onClick = { menuToken = null; onOpenChannelSheet() })
                            }
                        }
                        is HomeTopEntry.Folder -> DropdownMenu(
                            expanded = menuToken == entry.token,
                            onDismissRequest = { menuToken = null },
                        ) {
                            DropdownMenuItem(
                                text = { Text("编辑文件夹") },
                                leadingIcon = { Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(18.dp)) },
                                onClick = { menuToken = null; val action = { onEditFolder(entry.folder) }; onFolderSensitive(entry.folder, action) },
                            )
                            DropdownMenuItem(
                                text = { Text("仅搜此文件夹") },
                                leadingIcon = { Icon(Icons.Filled.Search, null, tint = colors.accent, modifier = Modifier.size(18.dp)) },
                                onClick = { menuToken = null; val action = { onSearchFolder(entry.folder.id) }; onFolderSensitive(entry.folder, action) },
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
                                    onFolderSensitive(entry.folder, action)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(if (entry.folder.locked) "关闭隐私锁" else "开启隐私锁") },
                                leadingIcon = { Icon(if (entry.folder.locked) Icons.Outlined.LockOpen else Icons.Outlined.Lock, null, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    menuToken = null
                                    val action = { if (!entry.folder.locked) settings.updateFolder(entry.folder.copy(locked = true)) else { settings.markFolderUnlocked(entry.folder.id, true); settings.updateFolder(entry.folder.copy(locked = false)); settings.markFolderUnlocked(entry.folder.id, false) } }
                                    if (entry.folder.locked) onFolderSensitive(entry.folder, action) else onFolderEnableLock(entry.folder, action)
                                },
                            )
                            PinAction(entry)
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("解散文件夹", color = colors.danger) },
                                leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = colors.danger, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    menuToken = null
                                    val action = { settings.dissolveFolder(entry.folder.id); onToast("已解散「${entry.folder.name}」，片源已放回顶栏") }
                                    onFolderSensitive(entry.folder, action)
                                },
                            )
                        }
                        is HomeTopEntry.Group -> DropdownMenu(
                            expanded = menuToken == entry.token,
                            onDismissRequest = { menuToken = null },
                        ) {
                            DropdownMenuItem(
                                text = { Text("仅搜此大类") },
                                leadingIcon = { Icon(Icons.Filled.Search, null, tint = colors.accent, modifier = Modifier.size(18.dp)) },
                                onClick = { menuToken = null; onSearchFolder(entry.token) },
                            )
                            PinAction(entry)
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("整组停用片源", color = colors.danger) },
                                leadingIcon = { Icon(Icons.Outlined.PauseCircle, null, tint = colors.danger, modifier = Modifier.size(18.dp)) },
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
        if (onFind != null) {
            Box(Modifier.size(44.dp, 48.dp).pressClick(label = "筛选找片", onClick = onFind), contentAlignment = Alignment.CenterEnd) {
                Box(Modifier.size(32.dp).control(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Camera, null, tint = controlInk, modifier = Modifier.size(18.dp))
                }
            }
        }
        Box(
            Modifier.size(48.dp).testTag("home.search").pressClick(label = "搜索当前频道", onClick = onSearch)
                .padding(end = 4.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Box(Modifier.size(32.dp).control(), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Search, null, tint = controlInk, modifier = Modifier.size(17.dp))
            }
        }
        Box(
            Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("home.filter")
                .pressClick(label = "筛选与全部频道", onClick = onOpenChannelSheet),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier.heightIn(min = 28.dp).control().padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(Icons.Filled.FilterList, null, tint = controlInk, modifier = Modifier.size(12.dp))
                Text(channelButtonLabel, color = controlInk, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    val c = homeSkin.headerColors
    val app = IdjApp.instance
    val settings = app.settings
    val haptic = LocalHapticFeedback.current
    var memberMenuKey by remember { mutableStateOf<String?>(null) }

    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = horizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(members, key = { it.key }) { m ->
            val on = m.key == activeKey
            Box {
                Box(
                    Modifier.clip(CircleShape)
                        .background(if (on) c.selectionFill else c.card)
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
                            text = { Text("停用该插件", color = IdjThemeColors.danger) },
                            onClick = { memberMenuKey = null; app.plugins.setEnabled(pl.id, false) },
                        )
                    }
                    (m.target as? CMSSite)?.let { site ->
                        DropdownMenuItem(
                            text = { Text("停用采集站", color = IdjThemeColors.danger) },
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelTab(token: String, label: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    val skin = homeSkin
    val colors = skin.headerColors
    val interaction = remember { MutableInteractionSource() }
    val reduceMotion = LocalReduceMotion.current
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val activeTextStyle = LocalTextStyle.current.copy(
        fontSize = 27.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.ExtraBold,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )
    val measuredWidth = textMeasurer.measure(label, style = activeTextStyle, maxLines = 1).size.width
    val labelWidth = with(density) { measuredWidth.toDp() + 18.dp }
    val markerColor = skin.headerMarker
    val selection = remember { Animatable(1f) }
    var lastToken by remember { mutableStateOf(token) }
    LaunchedEffect(token, reduceMotion) {
        val changed = token != lastToken
        lastToken = token
        if (reduceMotion) selection.snapTo(1f) else if (changed) {
            selection.snapTo(0f)
            selection.animateTo(1f, spring(dampingRatio = 0.68f, stiffness = 520f))
        }
    }
    Box(
        Modifier
            .height(56.dp)
            .pressScale(interaction, scale = 0.88f, dim = 0.65f)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = "切换频道",
                onClick = onClick,
                onLongClickLabel = "频道选项",
                onLongClick = onLongClick,
            )
            .semantics {
                selected = true
                heading()
            }
            .padding(horizontal = 5.dp)
            .width(labelWidth),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(labelWidth)
                .height(52.dp)
                .clearAndSetSemantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .width(labelWidth + 12.dp)
                    .height(52.dp)
                    .offset(x = (-6).dp)
                    .graphicsLayer {
                        val selectedProgress = selection.value
                        alpha = selectedProgress
                        scaleX = 0.84f + selectedProgress * 0.16f
                        scaleY = 0.78f + selectedProgress * 0.22f
                        rotationZ = (1f - selectedProgress) * -2.4f
                    }
                    .drawBehind {
                        val selectedProgress = selection.value.coerceIn(0f, 1f)
                        if (selectedProgress > 0f) {
                            drawScribbleEllipse(
                                markerColor.copy(alpha = selectedProgress * 0.24f),
                                strokeWidth = 1.8.dp.toPx(),
                                seed = 11,
                                inset = 0.8.dp.toPx(),
                            )
                            drawScribbleEllipse(
                                markerColor.copy(alpha = selectedProgress * 0.88f),
                                strokeWidth = 1.25.dp.toPx(),
                                seed = 29,
                                inset = 1.8.dp.toPx(),
                            )
                        }
                    },
            )
            Text(
                label,
                modifier = Modifier.graphicsLayer {
                    val selectedProgress = selection.value
                    alpha = selectedProgress
                    scaleX = 0.82f + selectedProgress * 0.18f
                    scaleY = 0.82f + selectedProgress * 0.18f
                    translationY = (1f - selectedProgress) * 4.dp.toPx()
                },
                style = activeTextStyle,
                color = colors.text.wallHeaderInk(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
