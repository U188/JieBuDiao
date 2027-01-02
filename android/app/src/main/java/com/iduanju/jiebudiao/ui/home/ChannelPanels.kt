package com.iduanju.jiebudiao.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.data.HomeFolder
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

@Composable
internal fun ChannelActions(
    selected: ChannelSelection,
    entries: List<HomeTopEntry>,
    onEdit: (HomeFolder) -> Unit,
    onCreate: (List<String>) -> Unit,
    onRename: (HomePageRef) -> Unit,
    onDismiss: () -> Unit,
) {
    val settings = IdjApp.instance.settings
    val parent = selected.parent?.let { owner -> entries.firstOrNull { it.token == owner.token } }
    val entry = if (selected.parent == null) entries.firstOrNull { it.token == selected.entry.token } else selected.entry
    val index = parent?.pages?.indexOfFirst { it.key == selected.entry.token } ?: entries.indexOf(entry)
    val lastIndex = parent?.pages?.lastIndex ?: entries.lastIndex
    val folder = (parent as? HomeTopEntry.Folder)?.folder ?: (entry as? HomeTopEntry.Folder)?.folder
    if (entry == null || index < 0 || (selected.sorting && lastIndex == 0) || (selected.parent != null && parent == null) ||
        (folder?.requiresUnlock == true && (parent != null || !selected.sorting))) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    var choosing by remember { mutableStateOf(false) }
    var dissolve by remember { mutableStateOf(false) }
    val destinations = settings.homeFolders.filterNot { it.requiresUnlock }
    fun moveTo(target: Int) {
        settings.moveChannel(entries, parent, index, target)
        onDismiss()
    }
    if (dissolve && entry is HomeTopEntry.Folder) {
        GlassAlert(onDismiss, "解散「${entry.title}」？", message = "片源将回到首页，按类型自动归组。不会删除片源。",
            actions = listOf(DialogAction("取消", onClick = onDismiss), DialogAction("确认解散", ButtonTone.Danger) {
                settings.dissolveFolder(entry.folder.id)
                onDismiss()
            }))
        return
    }
    val title = if (entry is HomeTopEntry.Source && entry.page.rawLabel != entry.title) "${entry.title} · ${entry.page.rawLabel}" else entry.title
    GlassBottomSheet(onDismiss, title = if (choosing) "移入文件夹" else title, doneText = "关闭", scroll = true) {
        if (choosing && entry is HomeTopEntry.Source) {
            destinations.forEach { target ->
                ChannelOption(target.name, Icons.Outlined.Folder) {
                    settings.moveSourceToFolder(entry.page.key, target.id)
                    onDismiss()
                }
            }
            return@GlassBottomSheet
        }
        if (index > 0 && (parent == null || selected.sorting)) {
            ChannelOption(if (parent == null) "置顶" else "组内置顶", Icons.Rounded.VerticalAlignTop) { moveTo(0) }
        }
        if (selected.sorting) {
            if (index > 1) ChannelOption("上移一位", Icons.Rounded.KeyboardArrowUp) { moveTo(index - 1) }
            if (index < lastIndex) ChannelOption("下移一位", Icons.Rounded.KeyboardArrowDown) { moveTo(index + 1) }
            return@GlassBottomSheet
        }
        when (entry) {
            is HomeTopEntry.Folder -> {
                ChannelOption("编辑文件夹", Icons.Outlined.Edit) { onDismiss(); onEdit(entry.folder) }
                ChannelOption("解散文件夹", Icons.Outlined.FolderOff, true) { dissolve = true }
            }
            is HomeTopEntry.Group -> {
                val keys = entry.members.map { it.key }
                ChannelOption("转为自定义文件夹", Icons.Outlined.Folder) { onDismiss(); onCreate(keys) }
                if (entries.size > 1) ChannelOption("收起整组", Icons.Rounded.VisibilityOff) {
                    settings.setHomeHiddenBatch(keys, true)
                    onDismiss()
                }
            }
            is HomeTopEntry.Source -> {
                val page = entry.page
                ChannelOption("修改显示别名", Icons.Outlined.Edit) { onDismiss(); onRename(page) }
                if (parent is HomeTopEntry.Folder) {
                    ChannelOption("移出文件夹", Icons.Outlined.Folder) { settings.removeSourceFromFolder(page.key); onDismiss() }
                } else {
                    if (destinations.isNotEmpty()) ChannelOption("移入文件夹", Icons.Outlined.Folder) { choosing = true }
                    if (parent != null || entries.size > 1) ChannelOption("从首页收起", Icons.Rounded.VisibilityOff) {
                        settings.setHomeHidden(page.key, true)
                        onDismiss()
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelOption(title: String, icon: ImageVector, danger: Boolean = false, onClick: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().pressClick(onClick = onClick).heightIn(min = 54.dp).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = if (danger) colors.danger else colors.secondary)
        Text(title, color = if (danger) colors.danger else colors.text, fontSize = 15.sp)
    }
}

@Composable
internal fun ChannelPreferences(onManagePassword: () -> Unit, onDismiss: () -> Unit) {
    val settings = IdjApp.instance.settings
    GlassBottomSheet(onDismiss, title = "功能与导航", doneText = "完成", scroll = true) {
        ToggleRow("漫画入口", settings.showMangaTab, settings::updateShowMangaTab)
        ToggleRow("苹果 CMS 采集站", settings.enableCMS, settings::updateEnableCMS)
        ToggleRow("底部小说", settings.showNovelTab, settings::updateShowNovelTab)
        ToggleRow("底部音乐", settings.showMusicTab, settings::updateShowMusicTab)
        ToggleRow("底部 TVBox", settings.showTVBoxTab, settings::updateShowTVBoxTab)
        HorizontalDivider(color = IdjThemeColors.hairline)
        ChannelOption("文件夹备用密码", Icons.Outlined.Lock) { onDismiss(); onManagePassword() }
    }
}

@Composable
internal fun ChannelAliasEditor(page: HomePageRef, onDismiss: () -> Unit) {
    val settings = IdjApp.instance.settings
    var draft by remember(page.key) { mutableStateOf(settings.homeAliases[page.key].orEmpty()) }
    GlassBottomSheet(onDismiss, title = "显示别名", doneText = "取消", scroll = true) {
        GlassTextField(draft, { draft = it.take(24) }, placeholder = page.rawLabel, supporting = "留空恢复为「${page.rawLabel}」")
        GlassButton("保存", Modifier.fillMaxWidth().padding(top = 14.dp)) {
            settings.setSourceAlias(page.key, draft)
            onDismiss()
        }
    }
}

@Composable
internal fun HomeFolderEditorDialog(
    initialFolder: HomeFolder?,
    seedSourceKeys: List<String>,
    allSources: List<HomePageRef>,
    onDismiss: () -> Unit,
    onSave: (HomeFolder) -> Unit,
) {
    if (initialFolder?.requiresUnlock == true) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val colors = IdjThemeColors
    val settings = IdjApp.instance.settings
    val candidates = remember(allSources, settings.homeFolders, initialFolder) {
        val assigned = settings.homeFolders.filterNot { it.id == initialFolder?.id }.flatMap { it.sourceKeys }.toSet()
        allSources.filter { it.canHideFromHome && it.key !in assigned }
    }
    val names = remember(candidates, settings.homeAliases) { channelNames(candidates) }
    val selected = remember { (initialFolder?.sourceKeys ?: seedSourceKeys).distinct().toMutableStateList() }
    var name by remember {
        val type = if (seedSourceKeys.size > 1) candidates.firstOrNull { it.key in seedSourceKeys }?.let { HomeTypeGroup.ofPage(it) } else null
        mutableStateOf(initialFolder?.name ?: type?.label.orEmpty())
    }
    var locked by remember { mutableStateOf(initialFolder?.locked == true) }
    var filter by remember { mutableStateOf("") }
    val filtered = candidates.filter { it.channelMatches(filter.trim()) }
    GlassBottomSheet(onDismiss, title = if (initialFolder == null) "新建文件夹" else "编辑文件夹", doneText = "取消") {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            item {
                GlassTextField(name, { name = it.take(20) }, placeholder = "文件夹名称")
                ToggleRow("锁定文件夹", locked, { locked = it })
                if (candidates.size > 6) GlassSearchField(filter, { filter = it }, placeholder = "搜索片源")
                Text("选择片源 · 已在其他文件夹的片源需先移出", Modifier.padding(vertical = 12.dp), fontSize = 13.sp, color = colors.secondary)
            }
            if (filtered.isEmpty()) item {
                Text(if (filter.isBlank()) "暂无可移入的片源" else "没有匹配的片源", Modifier.padding(vertical = 18.dp), color = colors.secondary)
            }
            items(filtered, key = { it.key }) { page ->
                CheckRow(names.getValue(page.key), page.key in selected, { checked ->
                    if (checked) selected.add(page.key) else selected.remove(page.key)
                }, note = if (settings.isHiddenOnHome(page.key)) "会恢复显示" else null)
            }
        }
        GlassButton("保存", Modifier.fillMaxWidth().padding(top = 14.dp), enabled = selected.isNotEmpty() && name.isNotBlank()) {
            val folder = initialFolder ?: HomeFolder(id = "new", name = name)
            onSave(folder.copy(name = name.trim(), locked = locked, sourceKeys = selected.toList()))
        }
    }
}
