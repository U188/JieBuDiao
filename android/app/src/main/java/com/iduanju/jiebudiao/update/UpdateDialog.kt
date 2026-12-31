package com.iduanju.jiebudiao.update

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.update.AppRelease
import com.iduanju.jiebudiao.ui.components.ButtonTone
import com.iduanju.jiebudiao.ui.components.DialogAction
import com.iduanju.jiebudiao.ui.components.GlassAlert
import com.iduanju.jiebudiao.ui.components.GlassBottomSheet
import com.iduanju.jiebudiao.ui.components.GlassTextButton
import com.iduanju.jiebudiao.ui.components.GlassProgressBar
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.launch

/** 发现新版本 / 回退历史版本: notes, then 下载 → progress → 安装 (system installer). */
@Composable
fun UpdateDialog(u: AppUpdater) {
    val r = u.offer ?: return
    val c = IdjThemeColors
    var hint by remember(r.tag) { mutableStateOf<String?>(null) }
    val phase = u.phase
    val downloading = phase is AppUpdater.Phase.Downloading
    val notes = remember(r.tag) { AppRelease.plainNotes(r.notes).ifBlank { r.name } }
    val cmp = remember(r.tag, u.currentVersion) { AppRelease.compare(r.version, u.currentVersion) }
    val isDowngrade = cmp < 0
    val isSame = cmp == 0
    val title = when {
        isDowngrade -> "回退到版本 ${r.versionName}"
        isSame -> "重新安装 ${r.versionName}"
        else -> "发现新版本 ${r.versionName}"
    }
    val idleLabel = when {
        isDowngrade -> "下载旧版"
        isSame -> "下载重装"
        else -> "更新"
    }
    val confirm = when (phase) {
        is AppUpdater.Phase.Downloading -> DialogAction("下载中…", ButtonTone.Primary, loading = true) {}
        is AppUpdater.Phase.Ready -> DialogAction("安装", ButtonTone.Primary) {
            hint = u.install(phase.file)
        }
        is AppUpdater.Phase.Failed -> DialogAction("重试", ButtonTone.Primary) { u.downloadAsync(r) }
        AppUpdater.Phase.Idle -> DialogAction(idleLabel, ButtonTone.Primary) { u.downloadAsync(r) }
    }
    GlassAlert(
        onDismissRequest = { if (phase !is AppUpdater.Phase.Downloading) u.dismiss() },
        title = title,
        icon = Icons.Outlined.SystemUpdate,
        dismissible = !downloading,
        message = buildString {
            append("当前 ${u.currentVersion.joinToString(".")} · 安装包 ${"%.1f".format(r.apkSize / 1048576.0)} MB")
            if (u.mirrorPrefix.isNotEmpty() && !r.sha256.isNullOrBlank()) append(" · 镜像加速（SHA-256 校验）")
        },
        actions = buildList {
            add(confirm)
            if (downloading) {
                add(DialogAction("取消下载", onClick = u::cancelDownload))
            } else {
                add(DialogAction(if (isDowngrade || isSame) "取消" else "稍后") { u.dismiss() })
                if (!isDowngrade && !isSame) {
                    add(DialogAction("忽略此版本", ButtonTone.Plain) { u.ignore(r) })
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (isDowngrade) {
                Text(
                    "卸载会清除本机数据和应用内下载的安装包。如无法覆盖降级，请先在「我的 → 备份与同步」导出备份，另行保存旧版 APK 后再卸载。",
                    color = c.warning,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                )
            }
            when (phase) {
                is AppUpdater.Phase.Downloading -> {
                    if (phase.total > 0) {
                        val fraction = (phase.read.toFloat() / phase.total).coerceIn(0f, 1f)
                        GlassProgressBar({ fraction }, height = 5.dp)
                        Text("正在下载 ${(fraction * 100).toInt()}%", color = c.secondary, style = IdjType.meta)
                    } else {
                        Text("已下载 ${phase.read / 1024} KB", color = c.secondary, style = IdjType.meta)
                    }
                }
                is AppUpdater.Phase.Failed -> Text(phase.message, color = c.danger, fontSize = 13.sp, lineHeight = 18.sp)
                else -> {}
            }
            hint?.let { Text(it, color = c.accent, fontSize = 13.sp, lineHeight = 18.sp) }
            Text(notes, color = c.text, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}

/** Android 历史版本列表：支持查看全部 Android 发布版本，点击即可升级或下载旧版回退。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReleaseListDialog(u: AppUpdater, onDismiss: () -> Unit) {
    val c = IdjThemeColors
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var releases by remember { mutableStateOf<List<AppRelease>>(emptyList()) }

    fun reload() {
        loading = true
        error = null
        scope.launch {
            runCatching { u.fetchReleaseList() }
                .onSuccess { releases = it }
                .onFailure { error = it.message ?: "获取版本列表失败" }
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    GlassBottomSheet(onDismiss, title = "Android 版本", doneText = "关闭") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("当前版本 ${u.currentVersion.joinToString(".")}", Modifier.weight(1f), color = c.secondary, style = IdjType.meta)
            GlassTextButton(if (loading) "刷新中…" else "刷新", enabled = !loading) { reload() }
        }
        error?.let { Text(it, color = c.danger, fontSize = 13.sp, lineHeight = 18.sp) }
        when {
            loading && releases.isEmpty() -> {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp, color = c.accent)
                }
            }
            releases.isEmpty() && error == null -> {
                Text("暂无可用的 Android 发布版本", color = c.secondary, fontSize = 13.sp)
            }
            releases.isNotEmpty() -> {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().padding(top = if (error != null) 10.dp else 0.dp).weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(releases, key = { _, item -> item.tag }) { index, rel ->
                        val cmp = AppRelease.compare(rel.version, u.currentVersion)
                        val isCurrent = cmp == 0
                        val isOlder = cmp < 0
                        val badge = when {
                            isCurrent -> "当前"
                            index == 0 -> "最新"
                            isOlder -> "历史"
                            else -> "新版"
                        }
                        val actionText = when {
                            isOlder -> "回退"
                            isCurrent -> "重装"
                            else -> "更新"
                        }
                        val date = rel.publishedAt.take(10)
                        val notes = remember(rel.tag) { AppRelease.plainNotes(rel.notes).ifBlank { rel.name } }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.surface.copy(alpha = 0.65f))
                                .border(
                                    width = if (isCurrent) 1.dp else 0.6.dp,
                                    color = if (isCurrent) c.accent.copy(alpha = 0.65f) else c.hairline,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable {
                                    onDismiss()
                                    u.selectRelease(rel)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                itemVerticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        "v${rel.versionName}",
                                        color = c.text,
                                        style = IdjType.category,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        badge,
                                        color = if (isCurrent || index == 0) c.accent else c.secondary,
                                        style = IdjType.dockLabel,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (date.isNotEmpty()) {
                                        Text(date, color = c.tertiary, style = IdjType.meta)
                                    }
                                    Text(
                                        actionText,
                                        color = c.accent,
                                        style = IdjType.meta,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            Text(
                                "${"%.1f".format(rel.apkSize / 1048576.0)} MB · ${rel.apkName}",
                                color = c.tertiary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                notes,
                                color = c.secondary,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
