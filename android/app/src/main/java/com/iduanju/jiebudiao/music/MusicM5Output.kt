package com.iduanju.jiebudiao.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.GlassMenuItem
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

private enum class OutputSheet { Sources, Quality, Chain, Device }

@Composable
internal fun MusicM5OutputPage(listState: LazyListState, pad: Dp, bottom: Dp, onManage: () -> Unit, onBack: () -> Unit) {
    val app = IdjApp.instance
    val player = app.musicPlayer
    val store = app.musicStore
    val quality = store.settings.preferredQuality
    val catalogs = musicCatalogs(app)
    val selected = catalogs.selectedCatalog(store.catalogId)
    val track = player.currentTrack?.takeIf { player.hasActiveSession }
    val report = track?.let { rememberMusicM5Playback(player, it.id) }
    val device = report?.device
    val colors = IdjThemeColors
    var sheet by rememberSaveable { mutableStateOf<OutputSheet?>(null) }
    val dismiss = { sheet = null }
    val notice = when {
        report == null -> "暂无播放"
        report.loading -> "正在读取播放信息"
        report.failed -> "播放异常"
        report.input == null && report.output == null && device == null -> "暂无播放链路数据"
        else -> null
    }

    BackHandler(enabled = !player.showFullPlayer && !app.audiobookPlayer.showPlayer) {
        if (sheet != null) dismiss() else onBack()
    }
    Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = (pad - 12.dp).coerceAtLeast(0.dp), end = pad),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "返回上一级", Modifier.size(28.dp), tint = colors.text)
            }
            Text("音质与输出", Modifier.weight(1f).semantics { heading() }, color = colors.text, style = IdjType.heroTitle,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(.38f).clickable(role = Role.Button, onClickLabel = "切换浏览音源") {
                sheet = OutputSheet.Sources
            }.heightIn(min = 48.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Layers, null, Modifier.size(18.dp), tint = colors.accent)
                Text(selected?.name ?: "添加音源", Modifier.padding(start = 5.dp), color = colors.accent, style = IdjType.action,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = pad, end = pad, bottom = bottom + 12.dp)) {
            if (track != null && report != null) item("playing") {
                val status = when {
                    report.failed -> "播放异常"
                    report.loading -> "加载中"
                    report.playing -> "正在播放"
                    else -> "已暂停"
                }
                OutputHeading("当前播放", status)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                    YMCoverImage(track.coverURL, Modifier.size(46.dp), corner = 10.dp)
                    val origin = if (track.libraryLocal) "本地音乐" else track.sourceDisplayLabel
                    OutputLabel(track.title, listOf(track.artist, origin).filter { it.isNotBlank() }.joinToString(" · "))
                }
                HorizontalDivider(color = colors.hairline)
            }
            item("quality") {
                OutputRow(Icons.Outlined.Tune, "首选音质", null, quality.label) { sheet = OutputSheet.Quality }
                HorizontalDivider(color = colors.hairline)
            }
            if (notice != null) item("notice") {
                Text(notice, Modifier.fillMaxWidth().padding(top = 16.dp).background(colors.selectionFill, RoundedCornerShape(12.dp))
                    .padding(12.dp), color = colors.accent, style = IdjType.action)
            } else if (report != null) item("chain") {
                PlaybackChain(quality, report, player.fxStore.settings) { sheet = OutputSheet.Chain }
            }
            if (device != null) item("device") {
                Spacer(Modifier.height(14.dp))
                OutputHeading("输出设备", if (report.playing) "正在使用" else "暂停前使用")
                OutputRow(Icons.Outlined.Headphones, device.name, device.route, "设备详情") { sheet = OutputSheet.Device }
            }
        }
    }

    when (sheet) {
        OutputSheet.Sources -> GlassBottomSheet(dismiss, title = "切换浏览音源", doneText = "关闭", scroll = true) {
            if (catalogs.isEmpty()) OutputNote("暂无可用音源")
            Column(Modifier.selectableGroup()) {
                catalogs.forEach { source ->
                    OutputChoice(source.name, null, source.id == selected?.id) {
                        store.selectCatalog(source.id)
                        dismiss()
                    }
                }
            }
            GlassMenuItem("管理音源与账号", icon = Icons.Outlined.Layers) {
                dismiss()
                onManage()
            }
        }
        OutputSheet.Quality -> GlassBottomSheet(dismiss, title = "首选音质", doneText = "关闭", scroll = true) {
            OutputNote("本地与 NAS 使用原始音质。")
            Column(Modifier.selectableGroup()) {
                MusicAudioQuality.entries.forEach { option ->
                    val detail = when (option) {
                        MusicAudioQuality.STANDARD -> "128 kbps"
                        MusicAudioQuality.EXHIGH -> "320 kbps"
                        MusicAudioQuality.LOSSLESS, MusicAudioQuality.HIRES -> null
                    }
                    OutputChoice(option.label, detail, option == quality) {
                        dismiss()
                        if (option == store.settings.preferredQuality) return@OutputChoice
                        if (player.hasActiveSession && AppAudioArbiter.activeOwner == AppAudioArbiter.Owner.MUSIC) {
                            player.switchQuality(option)
                        } else {
                            store.updateSettings { it.copy(preferredQualityId = option.id) }
                        }
                    }
                }
            }
        }
        OutputSheet.Chain -> GlassBottomSheet(dismiss, title = "链路说明", doneText = "关闭", scroll = true) {
            track?.let { OutputNote(it.title) }
            OutputNote("首选音质是请求档位，实际音质取决于音源返回的版本。")
            OutputNote(notice ?: outputNote(report?.output))
            if (device != null) GlassMenuItem(device.name, icon = Icons.Outlined.Headphones) { sheet = OutputSheet.Device }
        }
        OutputSheet.Device -> GlassBottomSheet(dismiss, title = "输出设备", doneText = "关闭", scroll = true) {
            if (device == null) OutputNote(notice ?: "当前设备信息未回报。") else {
                OutputNote(device.name)
                OutputNote(listOfNotNull(device.route, report.output).joinToString(" · "))
                OutputNote(outputNote(report.output))
            }
        }
        null -> Unit
    }
}

@Composable
private fun OutputHeading(title: String, status: String) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, color = colors.text, style = IdjType.action, fontWeight = FontWeight.Bold)
        Spacer(Modifier.size(6.dp).background(colors.accent, CircleShape))
        Text(status, Modifier.padding(start = 5.dp), color = colors.accent, style = IdjType.meta, fontWeight = FontWeight.SemiBold)
    }
    HorizontalDivider(color = colors.hairline)
}

@Composable
private fun RowScope.OutputLabel(title: String, detail: String?) {
    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
        Text(title, color = IdjThemeColors.text, style = IdjType.category, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!detail.isNullOrBlank()) Text(detail, color = IdjThemeColors.secondary, style = IdjType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun OutputRow(icon: ImageVector, label: String, detail: String?, value: String, onClick: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(36.dp).background(colors.selectionFill, RoundedCornerShape(10.dp)).padding(8.dp), tint = colors.accent)
        OutputLabel(label, detail)
        Text(value, Modifier.widthIn(max = 128.dp), color = colors.accent, style = IdjType.action, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End)
    }
}

@Composable
private fun OutputChoice(title: String, detail: String?, active: Boolean, select: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().selectable(active, role = Role.RadioButton, onClick = select).heightIn(min = 54.dp)
        .padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = IdjType.category, color = if (active) colors.accent else colors.text)
            if (detail != null) Text(detail, style = IdjType.meta, color = colors.secondary)
        }
        if (active) Icon(Icons.Outlined.Check, null, Modifier.size(22.dp).background(colors.accent, CircleShape).padding(3.dp),
            tint = colors.onAccent)
    }
    HorizontalDivider(color = colors.hairline)
}

private fun outputNote(output: String?) = if (output == null) "暂无输出格式"
    else "输出格式指播放器交给系统的格式，不代表设备最终采样率或蓝牙编码。"

@Composable
private fun OutputNote(text: String) {
    Text(text, Modifier.padding(vertical = 8.dp), color = IdjThemeColors.secondary, style = IdjType.body.copy(fontSize = 14.sp))
}

@Composable
private fun PlaybackChain(quality: MusicAudioQuality, report: MusicM5Playback, effects: MusicFXSettings, explain: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("实际播放链路", Modifier.weight(1f).semantics { heading() }, style = IdjType.action, fontWeight = FontWeight.Bold,
            color = colors.text)
        Row(Modifier.clickable(role = Role.Button, onClick = explain).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Info, null, Modifier.size(16.dp), tint = colors.accent)
            Text("链路说明", Modifier.padding(start = 5.dp), style = IdjType.action, color = colors.accent)
        }
    }
    HorizontalDivider(color = colors.hairline)
    Row(Modifier.fillMaxWidth().padding(vertical = 11.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        OutputSummary("所选音质", quality.label, Modifier.weight(2f))
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.padding(horizontal = 6.dp).size(17.dp), tint = colors.accent)
        OutputSummary(if (report.playing) "本次输出" else "暂停前输出", report.output ?: "未回报", Modifier.weight(3f))
    }
    val steps = buildList {
        report.input?.let { add(Triple("音源返回", "输入格式", it)) }
        report.output?.let {
            add(Triple("播放器解码", "交给系统的格式", it))
            add(Triple("音效处理", "当前均衡器设置", if (effects.on) effects.preset else "未启用"))
        }
        report.device?.let { add(Triple("系统输出", "设备路由", it.route)) }
    }
    HorizontalDivider(color = colors.hairline)
    steps.forEachIndexed { index, (label, detail, value) ->
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(18.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                if (index > 0) Spacer(Modifier.align(Alignment.TopCenter).width(1.dp).fillMaxHeight(.5f).background(colors.hairline))
                if (index < steps.lastIndex) Spacer(Modifier.align(Alignment.BottomCenter).width(1.dp).fillMaxHeight(.5f).background(colors.hairline))
                Spacer(Modifier.size(9.dp).background(colors.accent, CircleShape))
            }
            Column(Modifier.weight(1f).padding(horizontal = 7.dp, vertical = 9.dp)) {
                Text(label, color = colors.text, style = IdjType.action, fontWeight = FontWeight.SemiBold)
                Text(detail, color = colors.secondary, style = IdjType.meta)
            }
            Text(value, Modifier.weight(1f), textAlign = TextAlign.End, color = colors.accent, style = IdjType.action,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
    HorizontalDivider(color = colors.hairline)
}

@Composable
private fun OutputSummary(label: String, value: String, modifier: Modifier) {
    Column(modifier.fillMaxHeight().background(IdjThemeColors.selectionFill, RoundedCornerShape(10.dp)).padding(9.dp),
        verticalArrangement = Arrangement.Center) {
        Text(label, style = IdjType.meta, color = IdjThemeColors.secondary)
        Text(value, style = IdjType.action, color = IdjThemeColors.accent, fontWeight = FontWeight.Bold)
    }
}
