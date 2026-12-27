package com.iduanju.jiebudiao.music

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.profile.PluginLoginDialog
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

/** Navigation route builders for Music secondary pages. */
object MusicRoutes {
    fun artist(name: String, artistId: String?, sourceId: String, cover: String = ""): String =
        "music/artist?name=${Uri.encode(name)}&id=${Uri.encode(artistId.orEmpty())}&src=${Uri.encode(sourceId)}&cover=${Uri.encode(cover)}"

    fun album(name: String, albumId: String?, artist: String, artistId: String?, sourceId: String, cover: String = ""): String =
        "music/album?name=${Uri.encode(name)}&id=${Uri.encode(albumId.orEmpty())}&artist=${Uri.encode(artist)}&aid=${Uri.encode(artistId.orEmpty())}&src=${Uri.encode(sourceId)}&cover=${Uri.encode(cover)}"

    fun chart(chartId: String): String = "music/chart/${Uri.encode(chartId)}"
    fun playlist(playlistId: String): String = "music/playlist/${Uri.encode(playlistId)}"
}

internal enum class MusicSourcePage(val route: String, val title: String) {
    Accounts("music/settings", "音源与账号"),
    MusicFree("music/settings/musicfree", "MusicFree"),
    LX("music/settings/lx", "洛雪音源"),
    NAS("music/settings/nas", "个人 NAS"),
}

@Composable
internal fun MusicSettingsScreen(page: MusicSourcePage, onBack: () -> Unit) {
    val app = IdjApp.instance
    val store = app.musicStore
    val musicFree = app.musicFreeStore
    val lx = app.lxMusicStore
    val vm: MusicSettingsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "music-settings")
    val pad = LocalLayoutMetrics.current.editorialPadding
    val bottom = rootBottomInset()
    val go = LocalNavigate.current
    val catalogs = musicCatalogs(app)
    val current = catalogs.selectedCatalog(store.catalogId)?.id
    var adding by vm.adding
    var loginId by rememberSaveable { mutableStateOf<String?>(null) }

    fun sync(config: MusicNASConfig) {
        vm.launch {
            GlassToast.show("正在同步 ${config.name}…")
            val tracks = MusicProviderHub.fetchNASTracks(config)
            if (config !in store.nasConfigs) return@launch
            if (tracks.isNotEmpty()) store.updateNASTracks(tracks, config.id)
            GlassToast.show(if (tracks.isEmpty()) "未获取到歌曲，请核对地址与凭证" else "已同步 ${tracks.size} 首歌曲")
        }
    }

    Box(Modifier.fillMaxSize().background(YMColors.base).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
            MusicSecondaryTopBar(page.title, onBack)
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pad, end = pad, bottom = bottom + 14.dp)) {
                when (page) {
                    MusicSourcePage.Accounts -> {
                        item("plugins") {
                            SettingsGroup("音乐插件") {
                                app.plugins.plugins.filter { it.type == "music" }.forEach { plugin ->
                                    key(plugin.id) {
                                        AccountRow(plugin, current == plugin.id, vm) { loginId = plugin.id }
                                        SettingsDivider()
                                    }
                                }
                                SettingsLink(Icons.Outlined.Add, "管理插件", hint = "导入 .idjplugin 或添加订阅") { go("plugins") }
                            }
                        }
                        item("extensions") {
                            SettingsGroup("扩展音源") {
                                val summary = when {
                                    musicFree.subscriptions.isNotEmpty() -> "${musicFree.subscriptions.size} 个订阅"
                                    musicFree.plugins.isNotEmpty() -> "${musicFree.plugins.size} 个插件"
                                    else -> "未导入"
                                }
                                SettingsLink(Icons.Outlined.Layers, "MusicFree", summary) { go(MusicSourcePage.MusicFree.route) }
                                SettingsDivider()
                                SettingsLink(Icons.Outlined.GraphicEq, "洛雪音源", if (lx.sources.isEmpty()) "未导入" else "${lx.sources.size} 个音源") {
                                    go(MusicSourcePage.LX.route)
                                }
                            }
                        }
                        item("personal") {
                            SettingsGroup("个人音乐库") {
                                SettingsLink(Icons.Outlined.Storage, "个人 NAS", if (current == MusicCatalogSource.NAS_ID) "当前音源" else "${store.nasConfigs.size} 台",
                                    if (store.nasConfigs.isEmpty()) "连接个人音乐服务器" else "已同步 ${store.nasTracks.size} 首") {
                                    go(MusicSourcePage.NAS.route)
                                }
                            }
                            Text("在发现或搜索页右上角，可以直接切换音源。", Modifier.padding(top = 14.dp),
                                style = IdjType.meta, color = YMColors.secondary)
                        }
                    }
                    MusicSourcePage.MusicFree -> {
                        item("import") {
                            SourceBanner(musicFree.plugins.count { it.enabled }, "个插件已启用", "导入插件或订阅", Icons.Outlined.Layers) { adding = true }
                        }
                        sourceGroup("订阅", musicFree.subscriptions, { it.id }) { _, subscription ->
                            SourceActions(Icons.Outlined.Refresh, subscription.name, "${subscription.pluginCount} 个插件",
                                Uri.parse(subscription.url).host.orEmpty(), removeLabel = "移除订阅", removeNote = "已导入的插件会保留。",
                                onRemove = { musicFree.removeSubscription(subscription.id) }) { close ->
                                GlassMenuItem("更新订阅", icon = Icons.Outlined.Refresh) {
                                    close()
                                    vm.launch {
                                        runCatching { musicFree.refreshSubscription(subscription) }
                                            .onSuccess { GlassToast.show("已更新 ${it.plugins.size} 个插件") }
                                            .onFailure { GlassToast.show("订阅更新失败：${it.message}") }
                                    }
                                }
                            }
                        }
                        sourceGroup("已导入插件", musicFree.plugins, { it.pluginID }) { index, plugin ->
                            val canSelect = catalogs.any { it.id == plugin.pluginID }
                            ExtensionRow(Icons.Outlined.Layers, plugin.name, plugin.capabilityBadges, listOf(plugin.author, "v${plugin.version}"),
                                plugin.enabled, { musicFree.setEnabled(plugin.id, it) },
                                onPromote = if (index == 0) null else ({ musicFree.promote(plugin.id) }),
                                onRefresh = if ((plugin.sourceURL ?: plugin.srcUrl).isNullOrBlank()) null else ({
                                    vm.refresh { musicFree.refresh(plugin).name }
                                }),
                                onDelete = { musicFree.remove(plugin.id) }, catalogId = plugin.pluginID.takeIf { canSelect }, current = current)
                        }
                        item { SourceNote("支持 .js 插件和 plugins.json 订阅。只有支持搜歌、榜单或歌单推荐的插件才能设为当前音源。") }
                    }
                    MusicSourcePage.LX -> {
                        item("import") {
                            SourceBanner(lx.sources.count { it.enabled }, "个音源已启用", "导入音源", Icons.Outlined.GraphicEq) { adding = true }
                            if (lx.sources.isNotEmpty()) SettingsGroup("播放解析") {
                                SettingsToggle(Icons.Outlined.GraphicEq, "优先使用洛雪音源", lx.preferLXSource,
                                    if (lx.preferLXSource) "播放时先尝试已启用的洛雪音源。" else "仅在原音源播放失败或只能试听时使用。", lx::setPrefer)
                            }
                        }
                        sourceGroup("解析顺序", lx.sources, { it.id }) { index, source ->
                            ExtensionRow(Icons.Outlined.GraphicEq, source.name, source.platformBadges, listOf(source.author, "v${source.version}", source.qualitySummary),
                                source.enabled, { lx.setEnabled(source.id, it) },
                                onPromote = if (index == 0) null else ({ lx.promote(source.id) }),
                                onRefresh = if (source.sourceURL.isNullOrBlank()) null else ({ vm.refresh { lx.refresh(source).name } }),
                                onDelete = { lx.remove(source.id) })
                        }
                        item { SourceNote("洛雪只提供播放解析，搜歌和榜单仍由当前曲库提供。可在音源菜单中置顶。") }
                    }
                    MusicSourcePage.NAS -> {
                        item("add") {
                            SourceBanner(store.nasTracks.size, "首已同步", "添加 NAS", Icons.Outlined.Storage,
                                store.nasTracks.firstOrNull()?.coverURL.orEmpty()) { adding = true }
                        }
                        sourceGroup("音乐服务器", store.nasConfigs, { it.id }) { _, config ->
                            val count = store.nasTrackCount(config.id)
                            val address = Uri.parse(config.serverURL).authority?.substringAfterLast('@').orEmpty()
                            SourceActions(Icons.Outlined.Storage, config.name, if (count == 0) "待同步" else "$count 首",
                                listOf(config.kind.label, address).filter { it.isNotBlank() }.joinToString(" · "),
                                removeLabel = "删除服务器", removeNote = "仅移除本机配置与歌曲索引，不会删除服务器上的文件。",
                                onRemove = { store.deleteNAS(config.id) }) { close ->
                                GlassMenuItem("同步歌曲", icon = Icons.Outlined.Refresh) {
                                    close()
                                    sync(config)
                                }
                            }
                        }
                        item("catalog") {
                            if (store.nasConfigs.isNotEmpty()) SettingsGroup("浏览音源") {
                                SettingsLink(Icons.Outlined.Album, "个人 NAS", if (current == MusicCatalogSource.NAS_ID) "当前音源" else "设为当前",
                                    "在发现和搜索中浏览已同步的歌曲") { store.selectCatalog(MusicCatalogSource.NAS_ID) }
                            }
                            SourceNote("支持 Navidrome、Emby 和飞牛音乐。同步只读取歌曲信息，不下载音频。")
                        }
                    }
                }
            }
        }
    }

    loginId?.let { id ->
        PluginLoginDialog(pluginId = id, onDismiss = { loginId = null }, onLoggedIn = {
            loginId = null
            GlassToast.show("登录成功")
            vm.launch { store.syncCloudPlaylists() }
        })
    }
    if (adding) when (page) {
        MusicSourcePage.MusicFree, MusicSourcePage.LX -> MusicImportSheet(page, vm) { adding = false }
        MusicSourcePage.NAS -> MusicAddNASDialog({ adding = false }) { config ->
            adding = false
            store.saveNAS(config)
            sync(config)
        }
        MusicSourcePage.Accounts -> Unit
    }
}

@Composable
private fun AccountRow(plugin: PluginStore.Installed, current: Boolean, vm: MusicSettingsViewModel, login: () -> Unit) {
    val app = IdjApp.instance
    val accounts = app.pluginAccounts
    val profile = accounts.profile(plugin.id)
    val manifest = app.plugins.manifest(plugin.id)
    val hint = when {
        !plugin.enabled -> "已停用"
        profile != null -> profile.nickname.ifBlank { "已登录" }
        manifest?.login == true -> "未登录"
        else -> "v${plugin.version}"
    }
    SourceActions(Icons.Outlined.Album, plugin.name, if (current) "当前音源" else "", hint) { close ->
        SettingsToggle(Icons.Outlined.PowerSettingsNew, "启用插件", plugin.enabled) { app.plugins.setEnabled(plugin.id, it) }
        if (plugin.enabled) {
            CatalogAction(plugin.id, current, close)
            if (manifest?.login == true) {
                GlassMenuDivider()
                GlassMenuItem(if (profile == null) "登录账号" else "重新登录", icon = Icons.Outlined.Person) {
                    close()
                    login()
                }
                if (profile != null) {
                    val syncing = plugin.id in accounts.syncing
                    GlassMenuItem(if (syncing) "同步中…" else "同步云歌单", icon = Icons.Outlined.Refresh, enabled = !syncing) {
                        close()
                        vm.launch {
                            accounts.syncAccount(plugin.id, force = true)
                            accounts.lastSyncNote[plugin.id]?.let { GlassToast.show(it) }
                        }
                    }
                    GlassMenuItem("退出登录", destructive = true) {
                        close()
                        vm.launch {
                            accounts.logout(plugin.id)
                            GlassToast.show("已退出 ${plugin.name}")
                        }
                    }
                } else if (!manifest.loginInstructions.isNullOrBlank()) {
                    Text(manifest.loginInstructions.orEmpty(), Modifier.padding(12.dp), style = IdjType.meta, color = YMColors.secondary)
                }
            }
        }
    }
}

@Composable
private fun CatalogAction(id: String, current: Boolean, close: () -> Unit) {
    GlassMenuItem(if (current) "当前音源" else "用作当前音源", selected = current, icon = Icons.Outlined.GraphicEq) {
        IdjApp.instance.musicStore.selectCatalog(id)
        close()
    }
}

@Composable
private fun SourceBanner(count: Int, unit: String, action: String, icon: ImageVector, cover: String = "", onAdd: () -> Unit) {
    val colors = IdjThemeColors
    val shape = RoundedCornerShape(20.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 10.dp).clip(shape)
        .background(Brush.horizontalGradient(listOf(colors.selectionFill, colors.surface)))) {
        val artSize = minOf(maxWidth * .3f, 134.dp)
        val showArt = maxWidth >= 300.dp * LocalDensity.current.fontScale
        if (showArt) {
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 18.dp).size(artSize).rotate(9f)
                .clip(RoundedCornerShape(12.dp)).background(colors.surface).padding(4.dp), contentAlignment = Alignment.Center) {
                if (cover.isNotBlank()) YMCoverImage(cover, Modifier.fillMaxSize(), corner = 9.dp)
                else Box(Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp))
                    .background(Brush.linearGradient(listOf(colors.accent, colors.accent.copy(.64f)))), contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(artSize * .58f), tint = colors.onAccent)
                }
            }
        }
        Column(Modifier.padding(start = 18.dp, end = if (showArt) artSize + 22.dp else 18.dp, top = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(count.toString(), Modifier.alignByBaseline(), color = colors.text,
                    style = IdjType.heroTitle.copy(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold))
                Text(unit, Modifier.alignByBaseline(), style = IdjType.action, color = colors.secondary)
            }
            GlassButton(action, icon = Icons.Outlined.Add, shape = CircleShape, onClick = onAdd)
        }
    }
}

@Composable
private fun SourceNote(text: String) {
    Text(text, Modifier.padding(start = 3.dp, top = 14.dp, end = 3.dp), style = IdjType.meta, color = IdjThemeColors.secondary)
}

private fun <Entry> LazyListScope.sourceGroup(
    title: String, entries: List<Entry>, id: (Entry) -> String, content: @Composable (Int, Entry) -> Unit,
) {
    if (entries.isEmpty()) return
    item(title) {
        Text("$title · ${entries.size}", Modifier.padding(start = 3.dp, top = 22.dp, bottom = 9.dp),
            style = IdjType.category.copy(fontWeight = FontWeight.SemiBold), color = IdjThemeColors.text)
    }
    itemsIndexed(entries, key = { _, entry -> "$title:${id(entry)}" }) { index, entry ->
        val top = if (index == 0) 17.dp else 0.dp
        val bottom = if (index == entries.lastIndex) 17.dp else 0.dp
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom)).background(IdjThemeColors.surface)) {
            if (index > 0) SettingsDivider()
            content(index, entry)
        }
    }
}

@Composable
private fun ExtensionRow(
    icon: ImageVector, name: String, badges: List<String>, metadata: List<String>, enabled: Boolean, onEnabled: (Boolean) -> Unit,
    onPromote: (() -> Unit)?, onRefresh: (() -> Unit)?, onDelete: () -> Unit,
    catalogId: String? = null, current: String? = null,
) {
    val status = when {
        !enabled -> "已停用"
        catalogId != null && catalogId == current -> "当前音源"
        else -> "已启用"
    }
    val detail = metadata.filter { it.isNotBlank() }.joinToString(" · ")
    SourceActions(icon, name, status, badges.joinToString(" · "), detail = detail, onRemove = onDelete) { close ->
        SettingsToggle(Icons.Outlined.PowerSettingsNew, "启用", enabled, onChange = onEnabled)
        if (catalogId != null) CatalogAction(catalogId, current == catalogId, close)
        if (onPromote != null) GlassMenuItem("置顶", icon = Icons.Outlined.ArrowUpward) { close(); onPromote() }
        if (onRefresh != null) GlassMenuItem("更新", icon = Icons.Outlined.Refresh) { close(); onRefresh() }
    }
}

@Composable
private fun SourceActions(
    icon: ImageVector, title: String, value: String, hint: String, detail: String = "",
    removeLabel: String = "移除", removeNote: String = "移除后将不再使用此音源。", onRemove: (() -> Unit)? = null,
    actions: @Composable (close: () -> Unit) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    SettingsLink(icon, title, value, hint.ifBlank { detail }, valueIcon = if (value == "当前音源") Icons.Outlined.Check else null) { open = true }
    if (!open) return
    var removing by rememberSaveable { mutableStateOf(false) }
    val close = { open = false }
    PlayerBottomSheet(if (removing) "确认$removeLabel" else title, close, onBack = if (removing) ({ removing = false }) else null) {
        if (removing && onRemove != null) {
            Text("移除「$title」？$removeNote", style = IdjType.body, color = IdjThemeColors.secondary)
            GlassButton("确认$removeLabel", Modifier.fillMaxWidth(), ButtonTone.Danger) { close(); onRemove() }
        } else {
            Text(listOf(detail, hint).filter { it.isNotBlank() }.joinToString("\n"), Modifier.padding(horizontal = 12.dp),
                style = IdjType.meta, color = IdjThemeColors.secondary)
            Column {
                actions(close)
                if (onRemove != null) GlassMenuItem(removeLabel, icon = Icons.Outlined.DeleteOutline, destructive = true) { removing = true }
            }
        }
    }
}

@Composable
private fun MusicImportSheet(page: MusicSourcePage, vm: MusicSettingsViewModel, dismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val free = page == MusicSourcePage.MusicFree
    val busy = vm.importing
    var url by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importSource(free, file = uri)
    }
    PlayerBottomSheet("导入${page.title}", { vm.importError = null; dismiss() }) {
        val format = if (free) "支持 .js 插件和 plugins.json 订阅。" else "支持洛雪自定义音源 .js 文件。"
        Text(format + "请仅使用可信来源。", style = IdjType.body, color = IdjThemeColors.secondary)
        GlassTextField(url, { url = it; vm.importError = null }, enabled = !busy, label = "链接", error = vm.importError,
            placeholder = if (free) "https://…/plugins.json 或 index.js" else "https://…/source.js")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassButton("剪贴板导入", Modifier.weight(1f), ButtonTone.Tinted, icon = Icons.Outlined.ContentPaste, enabled = !busy) {
                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                val clip = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                vm.importError = null
                when {
                    clip.isEmpty() -> vm.importError = "剪贴板为空"
                    !clip.contains('\n') && (clip.startsWith("https://") || clip.startsWith("http://")) -> url = clip
                    else -> vm.importSource(free, script = clip)
                }
            }
            GlassButton("本地 .js 文件", Modifier.weight(1f), ButtonTone.Tinted, icon = Icons.Outlined.Description, enabled = !busy) {
                picker.launch(arrayOf("*/*"))
            }
        }
        GlassButton(if (busy) "正在校验…" else "链接导入", Modifier.fillMaxWidth(), enabled = busy || url.isNotBlank(), loading = busy) {
            vm.importSource(free, url = url.trim())
        }
    }
}
