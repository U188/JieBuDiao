package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.GlassSwitch
import com.iduanju.jiebudiao.ui.components.GlassToast
import com.iduanju.jiebudiao.ui.profile.PluginLoginDialog
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin

@Composable
internal fun M5Accounts(
    list: LazyListState, padding: PaddingValues, catalogs: List<MusicCatalogSource>, current: MusicCatalogSource?,
    open: (M5Page) -> Unit, chooseSource: () -> Unit,
) {
    val app = IdjApp.instance
    val store = app.musicStore
    val vm: MusicSettingsViewModel = viewModel(key = "m5-accounts")
    val colors = IdjThemeColors
    val toned = homeSkin.musicToned
    val go = LocalNavigate.current
    val plugins = app.plugins.plugins.filter { it.type == "music" }
    val duplicates = plugins.groupingBy { it.name }.eachCount()
    val usable = catalogs.mapTo(mutableSetOf()) { it.id }
    var loginId by rememberSaveable { mutableStateOf<String?>(null) }
    var logoutId by rememberSaveable { mutableStateOf<String?>(null) }
    M5List(list, padding) {
        item("catalog") {
            M5Card(featured = true) {
                if (current == null) {
                    M5Heading("暂无可用音源")
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        if (toned) {
                            SettingsJacket(catalogs.indexOf(current), 72.dp)
                        } else Box(Modifier.rotate(-8f).size(62.dp, 76.dp).background(colors.accent, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center) {
                            Text(current.name.take(1), style = IdjType.heroTitle, color = colors.onAccent)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            if (toned) M5Note("当前浏览音源")
                            Text(current.name, style = if (toned) IdjType.heroTitle else IdjType.masthead, color = colors.text,
                                maxLines = if (toned) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                            if (catalogs.size > 1) M5PrimaryAction(if (toned) "切换音源" else "切换浏览音源", action = chooseSource)
                        }
                    }
                }
            }
        }
        item("plugins") {
            M5Heading("音乐插件") { M5Action("管理插件") { go("plugins") } }
            if (plugins.isEmpty()) M5Note("可在插件管理中添加音乐音源。")
        }
        items(plugins, key = { "plugin:${it.id}" }) { plugin ->
            AccountCard(plugin, duplicates[plugin.name] != 1, current?.id == plugin.id, vm,
                login = { loginId = plugin.id }, logout = { logoutId = plugin.id })
        }
        item("extensions") {
            val browsable = app.musicFreeStore.plugins.count { it.pluginID in usable }
            val resolvers = app.lxMusicStore.sources.count { it.enabled }
            M5Heading("扩展与个人曲库")
            Spacer(Modifier.height(14.dp))
            val links: @Composable ColumnScope.() -> Unit = {
                SettingsLink(Icons.Outlined.Layers, "MusicFree", "$browsable 个可浏览") { open(M5Page.MusicFree) }
                SettingsDivider()
                SettingsLink(Icons.Outlined.GraphicEq, "洛雪音源", "$resolvers 个解析源") { open(M5Page.LX) }
                SettingsDivider()
                SettingsLink(Icons.Outlined.Storage, "个人 NAS", "${store.nasConfigs.size} 台", "已同步 ${store.nasTracks.size} 首") { open(M5Page.NAS) }
            }
            if (toned) SettingsPanel(links) else M5Card(content = links)
        }
    }
    loginId?.let { id ->
        PluginLoginDialog(pluginId = id, onDismiss = { loginId = null }, onLoggedIn = {
            loginId = null
            GlassToast.show("登录成功")
            if (app.plugins.hasCapability(id, "accountPlaylists")) vm.launch { store.syncCloudPlaylists() }
        })
    }
    plugins.find { it.id == logoutId }?.let { plugin ->
        M5Confirm("退出登录？", "将退出 ${plugin.name}，不会停用插件。", "退出登录", { logoutId = null }) {
            vm.logout(plugin.id)
        }
    }
}

@Composable
private fun AccountCard(
    plugin: PluginStore.Installed, duplicate: Boolean, current: Boolean,
    vm: MusicSettingsViewModel, login: () -> Unit, logout: () -> Unit,
) {
    val app = IdjApp.instance
    val accounts = app.pluginAccounts
    val id = plugin.id
    val profile = accounts.profile(id)
    val manifest = app.plugins.manifest(id)
    val syncing = id in accounts.syncing || app.musicStore.syncingCloudPlaylists
    val signingOut = id in vm.signingOut
    val cloudError = id in app.musicStore.cloudSyncFailures
    val syncNote = if (cloudError) "歌单同步失败，请检查网络或重新登录" else accounts.lastSyncNote[id]
    val failed = cloudError || syncNote?.startsWith("同步未生效") == true
    M5Card {
        M5Heading(plugin.name, item = true) {
            GlassSwitch(plugin.enabled, { app.plugins.setEnabled(id, it) }, enabled = !signingOut, label = "启用${plugin.name}")
        }
        val status = when {
            !plugin.enabled -> "已停用"
            signingOut -> "正在退出登录"
            profile != null -> "已登录 · ${profile.nickname}"
            manifest?.login == true -> "未登录"
            else -> "无需登录"
        }
        M5Note("$status · v${plugin.version}" + if (duplicate) " · $id" else "")
        if (plugin.enabled && !signingOut) {
            if (current) Text("当前音源", style = IdjType.meta, color = IdjThemeColors.accent)
            if (manifest?.login == true) {
                M5Actions {
                    if (profile != null && app.plugins.knownCapability(id, "accountPlaylists")) {
                        M5Action(if (syncing) "同步中" else if (failed) "重试同步" else "同步歌单", !syncing) {
                            vm.launch { accounts.syncAccount(id, force = true) }
                        }
                    }
                    M5Action(if (profile == null) "登录账号" else "重新登录", !syncing, action = login)
                    if (profile != null) M5Action("退出登录", enabled = !syncing, danger = true, action = logout)
                }
            }
            if (profile != null) syncNote?.takeUnless { syncing }?.let { M5Note(it, error = failed) }
            else manifest?.loginInstructions?.takeIf { it.isNotBlank() }?.let { M5Note(it) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun M5Actions(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}
