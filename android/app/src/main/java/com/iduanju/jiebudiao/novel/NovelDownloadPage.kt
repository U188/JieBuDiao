package com.iduanju.jiebudiao.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.core.novel.*
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun NovelDownloadPage(
    book: NovelHit, source: NovelSource, chapters: List<NovelChapter>, current: Int, prefetch: Int, vm: NovelViewModel,
    cached: suspend () -> Set<Int>, onPrefetch: (Int) -> Unit, onDownload: (IntRange) -> Unit, onBack: () -> Unit,
) = NovelWindow(onBack) {
    val colors = IdjThemeColors
    val key = "${source.id}|${book.url}"
    val active = key == vm.downloadKey
    val running = active && vm.downloadBusy
    val issue = vm.downloadError.takeIf { active }
    val total = chapters.size
    val start = current.coerceIn(0, chapters.lastIndex.coerceAtLeast(0))
    var stored by remember(key, chapters) { mutableStateOf<Set<Int>?>(null) }
    LaunchedEffect(key, chapters, running) { stored = cached() }
    NovelHeader("缓存与下载", onBack)
    if (stored == null) { GlassLoadingBar(); return@NovelWindow }
    if (total == 0) { NovelNotice("没有可缓存的章节"); return@NovelWindow }
    val existing = stored.orEmpty()
    val downloaded = if (running) existing + vm.downloadPlan.take(vm.downloadDone) else existing
    val size = downloaded.size
    val segments = minOf(44, total)
    val filled = downloaded.mapTo(HashSet()) { it * segments / total }
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        NovelPanel {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                NovelCover(book, 68.dp)
                Column(Modifier.weight(1f)) {
                    Text(book.name, color = colors.text, style = IdjType.sectionTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(source.name, Modifier.padding(top = 6.dp), color = colors.secondary, style = IdjType.action)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${100 * size / total}%", style = IdjType.masthead, color = colors.text)
                Text("已缓存 $size / $total 章", color = colors.secondary, style = IdjType.meta)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(segments) { index -> Box(Modifier.weight(1f).height(23.dp)
                    .background(if (index in filled) colors.accent else colors.hairline, RoundedCornerShape(3.dp))) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("第 1 章", color = colors.tertiary, style = IdjType.meta)
                Text("第 $total 章", color = colors.tertiary, style = IdjType.meta)
            }
        }
        if (running || issue != null) {
            Text("${issue ?: "正在下载"} · 本次 ${vm.downloadDone} / ${vm.downloadPlan.size} 章",
                style = IdjType.action, color = if (issue == null || issue == "已暂停") colors.secondary else colors.danger)
        } else if (vm.downloadBusy) Text("另一本书正在下载", style = IdjType.action, color = colors.secondary)
        else if (size == total) Text("已缓存全本", style = IdjType.action, color = colors.secondary)
        val ranges = listOf(50, 200).filter { amount ->
            val pending = (start until minOf(start + amount, total)).count { it !in downloaded }
            pending > 0 && pending < total - size && (amount == 50 || start + 50 < total)
        }
        if (!vm.downloadBusy && ranges.isNotEmpty()) {
            Text("从第 ${start + 1} 章起", Modifier.padding(top = 10.dp), color = colors.text, style = IdjType.sectionTitle)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ranges.forEach { amount -> GlassButton("后 $amount 章", Modifier.weight(1f), ButtonTone.Glass, shape = CircleShape) {
                    onDownload(start until minOf(total, start + amount))
                } }
            }
        }
        Text("提前缓存", Modifier.padding(top = 10.dp), color = colors.text, style = IdjType.sectionTitle)
        NovelStrip(listOf(0, 3, 10, 20), prefetch, { if (it == 0) "关闭" else "$it 章" }, onSelect = onPrefetch)
        Text("仅缓存有阅读权限的章节，下载时请保持应用在前台。", style = IdjType.meta, color = colors.tertiary)
    }
    if (running || size < total && !vm.downloadBusy) {
        val resume = issue != null && vm.downloadRange.any { it in chapters.indices && it !in existing }
        val label = when { running -> "暂停下载"; !resume -> "下载全本"; issue == "已暂停" -> "继续下载"; else -> "重试下载" }
        GlassButton(label, Modifier.padding(16.dp).fillMaxWidth(), shape = CircleShape) {
            if (running) vm.downloadJob?.cancel() else onDownload(if (resume) vm.downloadRange else chapters.indices)
        }
    }
}
