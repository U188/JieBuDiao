package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjDarkColors
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.iduanju.jiebudiao.data.AppBackup
import com.iduanju.jiebudiao.ui.Routes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private class FavoriteItem(val sid: String, val title: String, val cover: String, val addedAt: Long)

/**
 * Editorial 我的: serif masthead (我的 / PERSONAL), continue-watching shelf,
 * favourites as two-column wide cards, then every entry as a numbered
 * contents list (01…, serif row titles, tracked English captions, real
 * trailing counts, hairline rules). No account / membership source exists,
 * so none is shown; counts live on the catalog rows themselves.
 */
@Composable
fun ProfileScreen(onOpenDetail: (String) -> Unit = {}) {
    val c = IdjThemeColors
    val ia = IdjApp.instance
    val lib = ia.library
    val go = LocalNavigate.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val vm: ProfileViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "profile")
    val scope = vm.scope
    val appCtx = ctx.applicationContext
    var message by vm::message
    var editUpdateMirror by remember { mutableStateOf(false) }
    var showStartupLog by remember { mutableStateOf(false) }
    var showCrashLog by remember { mutableStateOf(false) }
    var showReleaseList by remember { mutableStateOf(false) }
    var backupBusy by vm::backupBusy
    // Most rows sit far above the footer that shows the outcome, so it is also announced as a toast.
    val notify: (String) -> Unit = { message = it; GlassToast.show(it, long = true) }

    val exportBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null || backupBusy) return@rememberLauncherForActivityResult
        backupBusy = true
        scope.launch { try {
            runCatching {
                val bytes = AppBackup.createBackupData(appCtx)
                withContext(Dispatchers.IO) {
                    appCtx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("无法写入目标文件")
                }
                val kb = maxOf(1, bytes.size / 1024)
                "已导出完整备份（$kb KB）"
            }.onSuccess(notify).onFailure { notify("备份导出失败：${it.message ?: "未知错误"}") }
            } finally { backupBusy = false }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || backupBusy) return@rememberLauncherForActivityResult
        backupBusy = true
        scope.launch { try {
            runCatching {
                val bytes = withContext(Dispatchers.IO) {
                    appCtx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("无法读取备份文件")
                }
                AppBackup.restore(appCtx, bytes).toastText
            }.onSuccess(notify).onFailure { notify("恢复失败：${it.message ?: "文件无效"}") }
            } finally { backupBusy = false }
        }
    }

    val watching by remember { derivedStateOf { lib.continueWatching.take(10) } }
    val favorites by remember {
        derivedStateOf { lib.favorites.entries.sortedByDescending { it.value.third }.take(6).map { FavoriteItem(it.key, it.value.first, it.value.second, it.value.third) } }
    }
    val ver = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
    val metrics = LocalLayoutMetrics.current

    val favoritesBlock: @Composable (Int) -> Unit = { favCols ->
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionHeader2("我的收藏", "FAVORITES") {
                Text(
                    if (lib.favorites.isEmpty()) "全部 0" else "管理 · 全部 ${lib.favorites.size}",
                    color = c.secondary,
                    fontFamily = FontFamily.Serif,
                    fontStyle = FontStyle.Italic,
                    fontSize = 13.sp,
                    modifier = Modifier.pressClick { go("library/favorites") },
                )
            }
            if (favorites.isEmpty()) Text("在详情页或播放页点 ♥ 收藏 · 长按卡片可移出", color = c.secondary, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp))
            else Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                favorites.take(favCols * 2).chunked(favCols).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { f ->
                            FavoriteShelfCell(
                                title = f.title,
                                cover = f.cover,
                                meta = lib.progress(f.sid)?.resumeLabel ?: "未观看",
                                addedAt = f.addedAt,
                                modifier = Modifier.weight(1f),
                                onOpenDetail = { onOpenDetail(f.sid) },
                                onPlay = {
                                    val ep = lib.progress(f.sid)?.episodeNumber ?: 1
                                    go(Routes.player(f.sid, ep))
                                },
                                onRemove = {
                                    lib.removeFavorite(f.sid)
                                    notify("已移出收藏")
                                },
                            )
                        }
                        repeat(favCols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }

    val libraryGroupBlock: @Composable () -> Unit = {
        CatalogSection("片库", "LIBRARY") {
            CatalogRow(1, "观看历史", "HISTORY", trailing = lib.history.size.takeIf { it > 0 }?.toString()) { go("library/history") }
            CatalogRow(2, "我的收藏", "FAVORITES", trailing = "${lib.favorites.size}") { go("library/favorites") }
        }
    }

    val contentGroupBlock: @Composable () -> Unit = {
        CatalogSection("内容", "CONTENT") {
            CatalogRow(1, "漫画", "MANGA", trailing = ia.manga.favorites.size.takeIf { it > 0 }?.let { "收藏 $it" }) { go("home/manga") }
            CatalogRow(2, "小说", "NOVEL", sub = "TXT、阅读书源、搜索与发现") { go("novel") }
            CatalogRow(3, "听书", "AUDIOBOOK", sub = "有声书搜索、章节播放与断点续听",
                trailing = "${ia.plugins.audiobookPlugins().size} 源") { go("audiobook") }
            val loggedMusic = ia.musicStore.sourcePrefs.count { !it.customCookie.isNullOrBlank() }
            val totalMusicSrc = ia.musicStore.enabledOnlineSources.size + ia.musicStore.nasConfigs.size
            CatalogRow(
                4, "音乐与音源设置", "MUSIC",
                sub = "账号登录、音源优先级、个人 NAS 与缓存",
                trailing = if (loggedMusic > 0) "已登 $loggedMusic · $totalMusicSrc 源" else "$totalMusicSrc 源",
            ) { go("music/settings") }
            CatalogRow(5, "下载管理", "DOWNLOADS", trailing = "暂未支持") { notify("Android 版暂不支持离线下载") }
        }
    }

    val backupGroupBlock: @Composable () -> Unit = {
        CatalogSection("数据备份与迁移", "BACKUP") {
            CatalogRow(
                1, "WebDAV 多端同步", "WEBDAV",
                trailing = ia.webdav.statusBadge ?: "未配置",
                sub = "iOS / Android 双向合并进度、收藏与已装插件",
            ) { go("webdav") }
            CatalogRow(
                2, if (backupBusy) "正在处理备份…" else "导出完整备份（.idjbackup）", "EXPORT",
                sub = "无损打包插件、采集站、TVBox、进度、收藏与书源",
            ) {
                if (!backupBusy) {
                    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                    exportBackupLauncher.launch("戒不掉备份-$stamp.${AppBackup.FILE_EXTENSION}")
                }
            }
            CatalogRow(
                3, "从备份文件恢复", "RESTORE",
                sub = "智能合并导入，不覆盖本机更新的观看进度",
            ) {
                if (!backupBusy) importBackupLauncher.launch(arrayOf("*/*"))
            }
        }
    }

    val manageGroupBlock: @Composable () -> Unit = {
        CatalogSection("管理", "MANAGE") {
            val adult = ia.cms.adultUnlocked
            val n = ia.plugins.plugins.count { !it.adult || adult } + if (ia.settings.enableCMS) ia.cms.sites.count { !it.adult || adult } else 0
            CatalogRow(1, "片源管理", "SOURCES", trailing = if (n > 0) "$n 个片源" else "插件驱动") { go("sources") }
            CatalogRow(2, "插件", "PLUGINS", trailing = n.takeIf { it > 0 }?.let { "$it 个" }) { go("plugins") }
            CatalogRow(3, "播放设置", "PLAYBACK", sub = "倍速、连播、缓存与缓冲") { go("playback-settings") }
            CatalogRow(4, "起播性能日志", "STARTUP LOG", sub = "最近 100 条起播分段计时") { showStartupLog = true }
            CatalogRow(5, "崩溃日志", "CRASH LOG", sub = "未捕获异常与堆栈记录") { showCrashLog = true }
            CatalogRow(6, "开源许可", "LICENSES") { go("licenses") }
            val up = ia.updater
            CatalogRow(7, "检查更新", "UPDATE", trailing = if (up.checking) "检查中…" else up.currentVersion.joinToString(".")) {
                scope.launch { up.manualCheck()?.let(notify) }
            }
            CatalogRow(
                8, "版本列表与回退", "RELEASES",
                sub = "查看所有 Android 历史版本，更新异常时可下载旧版回退",
            ) { showReleaseList = true }
            CatalogSwitchRow(
                9, "自动检测更新", "AUTO UPDATE",
                "启动时自动检查 GitHub 新版本，关闭后仍可手动检查",
                up.autoCheckEnabled,
            ) { enabled ->
                up.updateAutoCheckEnabled(enabled)
                notify(if (enabled) "已开启启动自动检测更新" else "已关闭自动检测更新")
            }
            CatalogRow(
                10, "更新加速镜像", "MIRROR",
                sub = "国内更新可配置 GitHub 镜像前缀，下载强制校验 SHA-256",
                trailing = up.mirrorLabel,
            ) { editUpdateMirror = true }
        }
    }

    val maintenanceGroupBlock: @Composable () -> Unit = {
        CatalogSection("维护", "MAINTENANCE") {
            CatalogActRow(1, "重载插件运行时", "RELOAD", scope, notify) {
                withContext(Dispatchers.IO) { ia.plugins.reloadFromDisk() }
                "已重载所有插件运行时"
            }
            CatalogActRow(2, "清空封面缓存", "COVER CACHE", scope, notify) {
                coil.Coil.imageLoader(appCtx).let { l -> l.memoryCache?.clear(); withContext(Dispatchers.IO) { l.diskCache?.clear() } }; "封面缓存已清空"
            }
            CatalogActRow(3, "清空播放缓存", "PLAY CACHE", scope, notify) { withContext(Dispatchers.IO) { java.io.File(appCtx.cacheDir, "hg-play").deleteRecursively() }; "播放缓存已清空" }
        }
    }

    val footerBlock: @Composable () -> Unit = {
        Text(
            message ?: "所有数据由本机直连上游，观看记录和收藏只保存在本机。\n戒不掉 $ver",
            color = if (message != null) c.accent else c.secondary,
            fontFamily = FontFamily.Serif,
            fontStyle = FontStyle.Italic,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }

    if (metrics.tier == SizeTier.Expanded) {
        Box(Modifier.fillMaxSize().background(c.bg).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 1240.dp).fillMaxSize().padding(top = 12.dp)) {
                ProfileMasthead(ver, Modifier.padding(horizontal = metrics.pagePadding).padding(bottom = 18.dp))
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    LazyColumn(
                        Modifier.weight(0.42f).fillMaxHeight(),
                        contentPadding = PaddingValues(bottom = rootBottomInset() + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        if (watching.isNotEmpty()) item("watching", "shelf") {
                            ContinueShelf(watching, onOpenDetail, { go("library/history") }) { lib.removeProgress(it) }
                        }
                        item("favorites", "header") { favoritesBlock(2) }
                        item("library", "group") { libraryGroupBlock() }
                    }
                    LazyColumn(
                        Modifier.weight(0.58f).fillMaxHeight(),
                        contentPadding = PaddingValues(bottom = rootBottomInset() + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        item("content", "group") { contentGroupBlock() }
                        item("backup", "group") { backupGroupBlock() }
                        item("look", "group") { CatalogSection("外观", "APPEARANCE") { AppearanceRows() } }
                        item("manage", "group") { manageGroupBlock() }
                        item("maintenance", "group") { maintenanceGroupBlock() }
                        item("footer", "footer") { footerBlock() }
                    }
                }
            }
        }
    } else {
        Box(Modifier.fillMaxSize().background(c.bg).statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = if (metrics.tier == SizeTier.Medium) 740.dp else androidx.compose.ui.unit.Dp.Unspecified).fillMaxSize(),
                contentPadding = PaddingValues(top = 12.dp, bottom = rootBottomInset() + 12.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                item("title", "title") { ProfileMasthead(ver, Modifier.padding(horizontal = 16.dp)) }
                if (watching.isNotEmpty()) item("watching", "shelf") { ContinueShelf(watching, onOpenDetail, { go("library/history") }) { lib.removeProgress(it) } }
                item("favorites", "header") { favoritesBlock(if (metrics.tier == SizeTier.Medium) 3 else 2) }
                item("library", "group") { libraryGroupBlock() }
                item("content", "group") { contentGroupBlock() }
                item("backup", "group") { backupGroupBlock() }
                item("look", "group") { CatalogSection("外观", "APPEARANCE") { AppearanceRows() } }
                item("manage", "group") { manageGroupBlock() }
                item("maintenance", "group") { maintenanceGroupBlock() }
                item("footer", "footer") { footerBlock() }
            }
        }
    }

    if (showStartupLog) StartupLogDialog({ showStartupLog = false }, notify)

    if (showCrashLog) CrashLogDialog({ showCrashLog = false }, notify)
    if (showReleaseList) {
        com.iduanju.jiebudiao.update.ReleaseListDialog(ia.updater) { showReleaseList = false }
    }

    if (editUpdateMirror) {
        var mirrorDraft by remember(ia.updater.mirrorPrefix) { mutableStateOf(ia.updater.mirrorPrefix) }
        var mirrorErr by remember { mutableStateOf<String?>(null) }
        GlassAlert(
            onDismissRequest = { editUpdateMirror = false },
            title = "更新加速镜像",
            message = "留空则直连 GitHub；通过镜像下载安装包时会强制校验官方 SHA-256 与系统签名。",
            actions = listOf(
                DialogAction("保存", ButtonTone.Primary) {
                    val err = ia.updater.setMirrorPrefix(mirrorDraft)
                    if (err != null) {
                        mirrorErr = err
                    } else {
                        editUpdateMirror = false
                        notify(if (ia.updater.mirrorPrefix.isEmpty()) "已恢复直连 GitHub 更新" else "已保存更新加速镜像：${ia.updater.mirrorLabel}")
                    }
                },
                DialogAction("取消") { editUpdateMirror = false },
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassTextField(
                    value = mirrorDraft,
                    onValueChange = { mirrorDraft = it; mirrorErr = null },
                    placeholder = "https://gh-proxy.com/（留空直连）",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton("直连", tone = ButtonTone.Glass, size = ButtonSize.Small) { mirrorDraft = ""; mirrorErr = null }
                    GlassButton("gh-proxy.com", tone = ButtonTone.Glass, size = ButtonSize.Small) { mirrorDraft = "https://gh-proxy.com/"; mirrorErr = null }
                    GlassButton("ghfast.top", tone = ButtonTone.Glass, size = ButtonSize.Small) { mirrorDraft = "https://ghfast.top/"; mirrorErr = null }
                }
                mirrorErr?.let { Text(it, color = c.accentWarm, fontSize = 12.sp) }
            }
        }
    }
}

/** Serif masthead: tracked PERSONAL over a large 我的, version folio at the right, hairline foot. */
@Composable
internal fun ProfileMasthead(version: String, modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("PERSONAL", color = c.accent, fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.22.em, maxLines = 1)
            Box(Modifier.weight(1f).height(0.7.dp).background(c.hairline))
            if (version.isNotEmpty()) Text(
                "戒不掉 $version", color = c.secondary, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 12.sp, maxLines = 1,
            )
        }
        Text(
            "我的", color = c.text, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Normal, fontSize = 40.sp,
            modifier = Modifier.padding(top = 6.dp).semantics { heading() },
        )
    }
}

/** Contents-list section: editorial head, then numbered rows on hairlines — no card frame. */
@Composable
internal fun CatalogSection(title: String, english: String, rows: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        SectionHeader2(title, english, inset = 0.dp)
        Spacer(Modifier.height(4.dp))
        rows()
    }
}

@Composable
private fun CatalogNumber(index: Int) {
    Text(
        "%02d".format(index), color = IdjThemeColors.accent, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
        fontSize = 14.sp, maxLines = 1, modifier = Modifier.width(36.dp),
    )
}

/** One contents row: 01 · serif title + tracked English caption · real trailing count · chevron. */
@Composable
internal fun CatalogRow(index: Int, title: String, english: String, sub: String? = null, trailing: String? = null, onClick: () -> Unit) {
    val c = IdjThemeColors
    Column {
        Row(
            Modifier.fillMaxWidth().rowClick(onClick = onClick).heightIn(min = 56.dp).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CatalogNumber(index)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 17.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        english, color = c.secondary, fontSize = 9.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.16.em,
                        maxLines = 1, modifier = Modifier.padding(start = 8.dp),
                    )
                }
                sub?.let { Text(it, color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp)) }
            }
            trailing?.let {
                Text(
                    it, color = c.secondary, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 14.sp,
                    maxLines = 1, modifier = Modifier.padding(start = 10.dp),
                )
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = c.accent, modifier = Modifier.size(16.dp).padding(start = 2.dp))
        }
        Hairline()
    }
}

/** Contents row that owns a switch; the whole row toggles. */
@Composable
private fun CatalogSwitchRow(index: Int, title: String, english: String, sub: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    val c = IdjThemeColors
    val haptics = rememberHaptics()
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Column {
        Row(
            Modifier.fillMaxWidth().pressWash(src).toggleable(on, src, null, role = Role.Switch) { haptics.toggle(it); onChange(it) }
                .heightIn(min = 56.dp).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CatalogNumber(index)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text(english, color = c.secondary, fontSize = 9.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.16.em, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                }
                sub?.let { Text(it, color = c.secondary, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp)) }
            }
            Spacer(Modifier.width(10.dp))
            GlassSwitch(on, null)
        }
        Hairline()
    }
}

/**
 * Favourite as a wide card straight on the page — no frame, theme thumb
 * radius, 1.55 landscape cover centre-cropped, serif title on one line,
 * then a meta row: real watch state on the left, the real favourited date
 * as a gold serif-italic number on the right (favourites carry no rating,
 * so none is invented). Long-press menu (立即播放 / 查看详情 / 移出收藏) as before.
 */
@Composable
private fun FavoriteShelfCell(
    title: String,
    cover: String,
    meta: String,
    addedAt: Long,
    modifier: Modifier = Modifier,
    onOpenDetail: () -> Unit,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
) {
    val c = IdjThemeColors
    var menu by remember { mutableStateOf(false) }
    val addedLabel = remember(addedAt) {
        if (addedAt > 0L) SimpleDateFormat("MM.dd", Locale.US).format(Date(addedAt)) else null
    }
    Box(modifier) {
        Column(
            Modifier.pressLongClick(scale = 0.97f, label = title, longLabel = "收藏操作", onLongClick = { menu = true }, onClick = onOpenDetail),
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(1.55f).clip(RoundedCornerShape(c.radiusThumb)).background(c.thumb)) {
                AsyncImage(cover, null, Modifier.fillMaxSize(), alignment = Alignment.Center, contentScale = ContentScale.Crop)
            }
            Text(
                title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 15.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 3.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    meta, color = c.secondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(bottom = 1.dp),
                )
                if (addedLabel != null) {
                    Text(
                        addedLabel, color = c.gold, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
                        fontSize = 15.sp, lineHeight = 17.sp, maxLines = 1,
                    )
                    Text(
                        "收藏", color = c.secondary, fontSize = 10.5.sp, maxLines = 1,
                        modifier = Modifier.padding(start = 4.dp, bottom = 1.dp),
                    )
                }
            }
        }
        GlassMenu(menu, { menu = false }) {
            GlassMenuItem("立即播放", icon = Icons.Outlined.PlayArrow, staggerIndex = 0) { menu = false; onPlay() }
            GlassMenuItem("查看详情", icon = Icons.Outlined.Info, staggerIndex = 1) { menu = false; onOpenDetail() }
            GlassMenuItem("移出收藏", icon = Icons.Outlined.Delete, destructive = true, staggerIndex = 2) { menu = false; onRemove() }
        }
    }
}

/** iOS `ContinueRow`: 112×150 covers with the resume label and progress on the poster; long press deletes the record. */
@Composable
private fun ContinueShelf(list: List<WatchProgress>, onOpen: (String) -> Unit, onAll: () -> Unit, onRemove: (String) -> Unit) {
    val c = IdjThemeColors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader2("继续观看", "CONTINUE") {
            Text(
                "全部", color = c.secondary, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 13.sp,
                modifier = Modifier.pressClick(onClick = onAll),
            )
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(list, key = { it.seriesId }, contentType = { "watching" }) { p -> ContinueCover(p, onOpen, onRemove, Modifier.animateItem()) }
        }
    }
}

private val CoverScrim = Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(0.7f))

@Composable
private fun ContinueCover(p: WatchProgress, onOpen: (String) -> Unit, onRemove: (String) -> Unit, modifier: Modifier) {
    val c = IdjThemeColors
    var menu by remember { mutableStateOf(false) }
    Box(modifier.width(112.dp)) {
        Column(Modifier.pressLongClick(label = "${p.title}，${p.resumeLabel}", longLabel = "删除观看记录", onLongClick = { menu = true }) { onOpen(p.seriesId) },
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(112.dp, 150.dp).clip(RoundedCornerShape(c.radiusThumb)).background(c.thumb)) {
                AsyncImage(p.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.matchParentSize().background(CoverScrim))
                Column(Modifier.align(Alignment.BottomCenter).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(p.resumeLabel, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    GlassProgressBar({ p.fraction }, height = 3.dp, colors = IdjDarkColors)
                }
            }
            Text(p.title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        GlassMenu(menu, { menu = false }) {
            GlassMenuItem("删除观看记录", icon = Icons.Outlined.Delete, destructive = true) { menu = false; onRemove(p.seriesId) }
        }
    }
}

/** Plain library cell: 3:4 cover + one title line. */
@Composable
internal fun CoverCell(title: String, cover: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = IdjThemeColors
    Column(modifier.pressClick(0.97f, label = title, onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(c.radiusThumb)).background(c.thumb)) {
            AsyncImage(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(title, color = c.text, fontFamily = FontFamily.Serif, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 玻璃质感 + 通透度 + 电视端模式切换 as catalog rows 01/02; its own scope so dragging the slider recomposes only these rows. */
@Composable
private fun AppearanceRows() {
    val c = IdjThemeColors
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var confirmTvSwitch by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CatalogNumber(1)
                Text("玻璃质感", color = c.text, fontFamily = FontFamily.Serif, fontSize = 17.sp, maxLines = 1)
                Text(
                    "GLASS", color = c.secondary, fontSize = 9.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.16.em,
                    maxLines = 1, modifier = Modifier.padding(start = 8.dp),
                )
            }
            Box(Modifier.padding(start = 36.dp)) {
                SegmentedTabs(GlassStyle.entries, GlassStylePref.style, { it.label }, { GlassStylePref.update(it) })
            }
            if (GlassStylePref.style == GlassStyle.LIQUID) {
                val strength = GlassStylePref.strength
                Row(Modifier.fillMaxWidth().padding(start = 36.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("通透度", color = c.text, fontFamily = FontFamily.Serif, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text("${(strength * 100).roundToInt()}%", color = c.secondary, fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 13.sp)
                }
                Box(Modifier.padding(start = 36.dp)) {
                    GlassSlider(strength, { GlassStylePref.updateStrength(it) }, Modifier.testTag("profile.glass.strength"),
                        label = "通透度", valueText = { "${(it * 100).roundToInt()}%" })
                }
            }
        }
        Hairline()
        CatalogRow(
            2, "切换为电视版界面", "TV MODE",
            sub = "横屏大字高对比焦点，适配电视与机顶盒遥控器",
        ) {
            confirmTvSwitch = true
        }
    }
    if (confirmTvSwitch) {
        GlassAlert(
            onDismissRequest = { confirmTvSwitch = false },
            title = "切换为电视版界面？",
            message = "将进入横屏遥控器布局。随时可在左侧栏「我的 → 切换为触屏手机/平板界面」一键切回。",
            actions = listOf(
                DialogAction("进入电视版", ButtonTone.Primary) {
                    confirmTvSwitch = false
                    com.iduanju.jiebudiao.ui.tv.TvModePrefs.switchToTvUi(ctx)
                },
                DialogAction("取消") { confirmTvSwitch = false },
            ),
        )
    }
}

/** Maintenance contents row: runs [work] and reports its message in the footer. */
@Composable
private fun CatalogActRow(index: Int, title: String, english: String, scope: kotlinx.coroutines.CoroutineScope,
    onDone: (String) -> Unit, work: suspend () -> String) =
CatalogRow(index, title, english) { scope.launch { onDone(runCatching { work() }.getOrElse { it.message ?: "失败" }) } }
