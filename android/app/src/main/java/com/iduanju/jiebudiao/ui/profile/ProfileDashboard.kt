package com.iduanju.jiebudiao.ui.profile

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.R
import com.iduanju.jiebudiao.data.WatchProgress
import com.iduanju.jiebudiao.ui.LocalBottomInset
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.Routes
import com.iduanju.jiebudiao.ui.components.GlassTextButton
import com.iduanju.jiebudiao.ui.components.pressClick
import com.iduanju.jiebudiao.ui.components.rowClick
import com.iduanju.jiebudiao.ui.detail.clockText
import com.iduanju.jiebudiao.ui.library.LibrarySources
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin

private enum class ProfileTool(val title: String, val hint: String, val icon: ImageVector, val route: String) {
    Playback("播放与弹幕", "倍速 · 连播 · 缓冲", Icons.Outlined.OndemandVideo, "playback-settings"),
    Filter("内容与过滤", "可见性 · 过滤词", Icons.Outlined.FilterAlt, "content-filter"),
    Navigation("界面与导航", "底栏 · 外观 · 电视版", Icons.Outlined.Dashboard, "sources"),
    Backup("备份与同步", "WebDAV · 导出", ProfileIcons.cloud, "webdav"),
    Storage("存储与诊断", "缓存 · 运行日志", ProfileIcons.server, "profile-storage"),
    About("关于与更新", "版本 · 开源许可", Icons.Outlined.Info, "profile-about"),
}

@Composable
fun ProfileScreen() {
    val app = IdjApp.instance
    val colors = IdjThemeColors
    val go = LocalNavigate.current
    val recent by remember { derivedStateOf { app.library.history.maxByOrNull { it.updatedAt } } }
    val plugins = app.plugins.plugins.count { !it.adult || app.cms.adultUnlocked }
    val favorites = app.library.favorites.size + app.tvbox.state.channelStars.size + app.tvbox.state.favorites.distinct().size
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding().padding(bottom = LocalBottomInset.current),
        contentAlignment = Alignment.TopCenter) {
        val large = LocalDensity.current.fontScale > 1.15f
        val narrow = maxWidth < 350.dp
        val compact = maxHeight < 610.dp
        val gap = if (compact) 16.dp else 24.dp
        val coverHeight = (maxHeight * .25f).coerceIn(112.dp, 215.dp)
        val tileHeight = if (large) 148.dp else (maxHeight * .18f).coerceIn(95.dp, 156.dp)
        val rowHeight = (maxHeight * .112f).coerceIn(56.dp, 92.dp)
        Column(Modifier.widthIn(max = 740.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 55.dp else 72.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("我的", Modifier.weight(1f).semantics { heading() }, color = colors.text,
                    style = IdjType.masthead, fontSize = 28.sp, lineHeight = 36.sp)
                GlassTextButton("观看历史", icon = ProfileIcons.history, color = colors.secondary, fontSize = 14.sp) { go("library/history") }
            }
            recent?.let { progress ->
                RecentWatchCard(progress, coverHeight)
                Spacer(Modifier.height(gap))
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ProfileTile("插件", if (plugins == 0) "导入与订阅" else "已安装 $plugins 个", R.drawable.profile_plugins, tileHeight, true, narrow || large) {
                    go("plugins")
                }
                ProfileTile("我的收藏", if (favorites == 0) "影视与直播" else "$favorites 项收藏", R.drawable.profile_favorites, tileHeight, false, narrow || large) {
                    go("library/favorites")
                }
            }
            ProfileSection("设置与管理", compact = compact)
            ProfileCard {
                ProfileTool.entries.chunked(2).forEachIndexed { index, pair ->
                    if (index > 0) Spacer(Modifier.padding(horizontal = 15.dp).fillMaxWidth().height(1.dp).background(colors.hairline))
                    Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                        pair.forEachIndexed { column, tool ->
                            if (column > 0) Spacer(Modifier.width(1.dp).fillMaxHeight(.5f).background(colors.hairline))
                            ToolCell(tool, rowHeight, large, narrow) { go(tool.route) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun RowScope.ToolCell(tool: ProfileTool, rowHeight: Dp, large: Boolean, narrow: Boolean, onClick: () -> Unit) {
    val colors = IdjThemeColors
    val skin = homeSkin
    val tint = when (tool) {
        ProfileTool.Playback, ProfileTool.Storage -> skin.clay
        ProfileTool.Filter, ProfileTool.About -> skin.jade
        ProfileTool.Navigation -> skin.iris
        ProfileTool.Backup -> skin.slate
    }
    val cell = Modifier.weight(1f).fillMaxHeight().heightIn(min = rowHeight).rowClick(onClick = onClick)
        .padding(start = 11.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)
    if (large) {
        Column(cell, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            Icon(tool.icon, null, Modifier.size(22.dp), tint = tint)
            Text(tool.title, color = colors.text, style = profileRowTitle, fontSize = 15.sp)
        }
    } else {
        Row(cell, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(tool.icon, null, Modifier.size(21.dp), tint = tint)
            Column {
                Text(tool.title, color = colors.text, style = profileRowTitle, fontSize = if (narrow) 14.sp else 16.sp)
                if (!narrow) Text(tool.hint, Modifier.padding(top = 4.dp), color = colors.secondary,
                    style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun RowScope.ProfileTile(title: String, count: String, illustration: Int, height: Dp, accent: Boolean, compactArt: Boolean, onClick: () -> Unit) {
    val colors = IdjThemeColors
    val skin = homeSkin
    val background = Brush.linearGradient(if (accent) skin.spotlight else skin.favorites)
    Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = height).pressClick(onClick = onClick)
        .profileLayer().background(background)) {
        val artHeight = height * if (compactArt) .48f else .72f
        Image(painterResource(illustration), null, Modifier.align(Alignment.BottomEnd).offset(x = 3.dp, y = 7.dp)
            .fillMaxWidth(.53f).height(artHeight), alignment = Alignment.BottomEnd, alpha = if (colors.dark) .87f else 1f,
            colorFilter = profileArtFilter)
        Column(Modifier.padding(start = 14.dp, end = 8.dp, top = 14.dp, bottom = if (compactArt) artHeight else 28.dp)) {
            Text(title, color = if (accent) skin.spotInk else skin.favoriteInk, style = IdjType.navigationTitle)
            Text(count, Modifier.padding(top = 4.dp), color = if (accent) skin.spotDetail else skin.favoriteDetail, style = IdjType.meta)
        }
    }
}

@Composable
private fun RecentWatchCard(progress: WatchProgress, height: Dp) {
    val go = LocalNavigate.current
    val source = LibrarySources(IdjApp.instance)[progress.seriesId]
    val live = source.live || progress.isLive
    val subtitle = when {
        source.unavailable -> "片源已失效 · 查看历史"
        live -> listOf(source.name, progress.episodeTitle).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        else -> buildString {
            append("第 ${progress.episodeNumber} 集　${clockText(progress.seconds)}")
            if (progress.duration > 0) append(" / ${clockText(progress.duration)}")
        }
    }
    Box(Modifier.fillMaxWidth().heightIn(min = height).profileLayer(hero = true)) {
        Image(painterResource(R.drawable.profile_coast), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        if (progress.cover.isNotBlank()) AsyncImage(progress.cover, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0xEB191F24), Color(0x99232A30), Color.Transparent)))
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x8F161D24)))))
        Row(Modifier.fillMaxWidth().padding(start = 17.dp, end = 17.dp, top = 14.dp, bottom = 24.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f).heightIn(min = height - 38.dp).rowClick {
                go(if (source.unavailable) "library/history" else Routes.detail(progress.seriesId))
            }.padding(end = 12.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(ProfileIcons.history, null, Modifier.size(15.dp), tint = Color.White)
                    Text("最近观看", color = Color.White, style = profileSubtitle)
                }
                Column {
                    Text(progress.title, color = Color.White, style = profileHeroTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, Modifier.padding(top = 4.dp), color = Color.White, style = profileSubtitle,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!source.unavailable) Box(Modifier.size(48.dp).pressClick(label = if (live) "进入直播" else "继续播放") {
                go(Routes.resume(progress))
            }.background(Color.White.copy(alpha = .94f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (live) Icons.Outlined.LiveTv else Icons.Filled.PlayArrow, null, Modifier.size(25.dp), tint = Color(0xFF1E2B34))
            }
        }
        if (!live && progress.duration > 0) Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 17.dp, vertical = 13.dp)
            .fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = .32f))) {
            Spacer(Modifier.fillMaxWidth(progress.fraction).fillMaxHeight().background(Color.White))
        }
    }
}
