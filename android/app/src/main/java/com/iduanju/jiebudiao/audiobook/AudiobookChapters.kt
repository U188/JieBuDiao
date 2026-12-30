package com.iduanju.jiebudiao.audiobook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.Audiobook
import com.iduanju.jiebudiao.core.plugin.AudiobookChapter
import com.iduanju.jiebudiao.core.plugin.AudiobookDirectory
import com.iduanju.jiebudiao.core.plugin.AudiobookProgress
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.homeSkin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlin.coroutines.coroutineContext

internal fun AudiobookDirectory.missing(id: String) = !hasMore && chapters.none { it.id == id }

internal fun AudiobookDirectory.orderedChapters(descending: Boolean) =
    if (descending && !hasMore) chapters.asReversed() else chapters

internal fun AudiobookDirectory.indexOfChapter(id: String?, descending: Boolean) =
    orderedChapters(descending).indexOfFirst { it.id == id }

internal enum class ChapterRequest { Page, Locate, Reverse }

internal suspend fun AudiobookDirectory.loadUntil(
    action: ChapterRequest, target: String?, loadPage: suspend (AudiobookDirectory) -> AudiobookDirectory,
): AudiobookDirectory {
    var page = this
    while (page.hasMore) {
        if (action == ChapterRequest.Locate) {
            val found = if (target == null) page.chapters.isNotEmpty() else page.chapters.any { it.id == target }
            if (found) break
        }
        coroutineContext.ensureActive()
        val next = loadPage(page)
        check(next.nextPage > page.nextPage) { "目录分页没有前进，请重试" }
        page = next
        if (action == ChapterRequest.Page) break
    }
    return page
}

@Composable
internal fun AudiobookChapters(
    book: Audiobook, directory: AudiobookDirectory, modifier: Modifier, onPage: (AudiobookDirectory) -> Unit,
    initialChapterId: String? = null, detail: (@Composable (() -> Unit) -> Unit)? = null, onSelected: () -> Unit = {},
) {
    val app = IdjApp.instance
    val player = app.audiobookPlayer
    val colors = IdjThemeColors
    val last = app.audiobookStore.progress(book)
    val listened = app.audiobookStore.listenedChapters(book)
    val currentId = player.chapterId.takeIf { player.visible && player.book?.key == book.key }
    val anchor = currentId ?: last?.chapterId
    val inPlayer = detail == null
    val headers = if (inPlayer) 0 else 2
    val directoryTop = if (inPlayer) 0 else 1
    val list = rememberLazyListState(if (initialChapterId != null) directoryTop else 0)
    val pastHeader by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 1 } }
    val edge = if (inPlayer) 0.dp else 16.dp
    var reverse by rememberSaveable { mutableStateOf(false) }
    val descending = reverse && !directory.hasMore
    var target by rememberSaveable { mutableStateOf(initialChapterId?.takeIf { it.isNotBlank() } ?: anchor) }
    var request by rememberSaveable {
        mutableStateOf(when {
            initialChapterId != null -> ChapterRequest.Locate
            !inPlayer && directory.chapters.isEmpty() && directory.hasMore -> ChapterRequest.Page
            else -> null
        })
    }
    var failure by rememberSaveable { mutableStateOf<String?>(null) }
    val waiting = inPlayer && player.loading && player.currentIndex < 0
    val canNavigate = !waiting && (request == null || request == ChapterRequest.Page && failure != null)
    val shown = directory.orderedChapters(reverse)
    val missing = remember(target, directory) { target?.let { directory.missing(it) } == true }

    fun cancelRequest() {
        request = null
        failure = null
    }
    fun changeOrder() {
        cancelRequest()
        if (!descending && directory.hasMore) {
            request = ChapterRequest.Reverse
        } else {
            reverse = !descending
            list.requestScrollToItem(directoryTop)
        }
    }
    LaunchedEffect(request, failure) {
        val action = request ?: return@LaunchedEffect
        if (failure != null) return@LaunchedEffect
        try {
            val loaded = directory.loadUntil(action, target) { before ->
                val next = runInterruptible(Dispatchers.IO) {
                    before.append(app.plugins.audiobook(book.pluginId).chapters(book.id, before))
                }
                if (request != action) throw CancellationException()
                onPage(next)
                next
            }
            when (action) {
                ChapterRequest.Page -> Unit
                ChapterRequest.Locate -> {
                    val index = loaded.indexOfChapter(target, descending)
                    list.requestScrollToItem(if (index < 0) directoryTop else headers + index)
                }
                ChapterRequest.Reverse -> {
                    reverse = true
                    list.requestScrollToItem(directoryTop)
                }
            }
            request = null
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { if (request == action) failure = audioError(error) }
    }
    if (inPlayer) {
        val loaded = player.currentIndex >= 0
        LaunchedEffect(currentId, loaded) {
            if (loaded) {
                target = currentId
                val index = directory.indexOfChapter(currentId, descending)
                if (index >= 0) list.requestScrollToItem(index)
            }
        }
    }

    val toolbar: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(horizontal = edge)) {
            ChapterActions(book, directory, listened.size, descending, canNavigate, changeOrder = ::changeOrder) {
                target = anchor
                failure = null
                request = ChapterRequest.Locate
            }
            if (missing) Text("指定章节已不在目录中，请重新选择", style = audiobookByline, color = colors.warning)
            if (request == ChapterRequest.Reverse || request == ChapterRequest.Locate) {
                val action = if (request == ChapterRequest.Reverse) "倒序需加载完整目录" else "定位章节"
                val progress = if (book.chapterCount > 0) "$action · 已加载 ${directory.chapters.size} 章" else action
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(progress, Modifier.weight(1f), style = audiobookByline, color = colors.secondary)
                    GlassTextButton("取消", onClick = ::cancelRequest)
                }
                ChapterLoadStatus(failure) { failure = null }
            } else if (waiting) GlassLoadingBar(Modifier.padding(vertical = 8.dp))
        }
    }
    Column(modifier.testTag("audiobookChapters")) {
        if (inPlayer) toolbar()
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list, contentPadding = PaddingValues(bottom = 16.dp)) {
            if (detail != null) {
                item("details") { detail { list.requestScrollToItem(1) } }
                item("directory") { toolbar() }
            }
            itemsIndexed(shown, key = { _, chapter -> "chapter:${chapter.id}" }, contentType = { _, _ -> "chapter" }) { index, chapter ->
                AudiobookChapterRow(chapter, currentId == chapter.id, last?.takeIf { it.chapterId == chapter.id },
                    chapter.id in listened, index == 0, index == shown.lastIndex, Modifier.padding(horizontal = edge)) {
                    cancelRequest()
                    if (chapter.id == currentId && (player.playing || player.loading)) player.showPlayer = true
                    else player.start(book, chapter, directory)
                    target = chapter.id
                    onSelected()
                }
            }
            item("paging") {
                Column(Modifier.fillMaxWidth().padding(horizontal = edge).padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    when {
                        request == ChapterRequest.Page -> ChapterLoadStatus(failure) { failure = null }
                        directory.hasMore && request == null && !waiting -> GlassTextButton("加载更多章节") {
                            request = ChapterRequest.Page
                        }
                        !directory.hasMore && shown.isEmpty() -> Text("暂无章节", color = colors.secondary)
                    }
                }
            }
        }
        if (!inPlayer && pastHeader) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                GlassTextButton("回到详情", icon = Icons.Rounded.ArrowUpward) { list.requestScrollToItem(0) }
                GlassTextButton("章节目录", icon = Icons.AutoMirrored.Rounded.FormatListBulleted) { list.requestScrollToItem(1) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChapterActions(
    book: Audiobook, directory: AudiobookDirectory, heard: Int, descending: Boolean, enabled: Boolean,
    changeOrder: () -> Unit, locate: () -> Unit,
) {
    val colors = IdjThemeColors
    val total = when {
        !directory.hasMore -> directory.chapters.size
        book.chapterCount > 0 -> book.chapterCount
        else -> null
    }
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
            Text("章节目录", style = audiobookHeading, color = colors.text)
            Text(if (total == null) "已听 $heard 章 · 已加载 ${directory.chapters.size} 章" else "已听 $heard / $total 章",
                color = colors.secondary, style = audiobookByline)
        }
        Row {
            GlassTextButton(if (descending) "倒序" else "正序", enabled = enabled, icon = Icons.Rounded.SwapVert, onClick = changeOrder)
            GlassTextButton("定位", enabled = enabled, icon = Icons.Rounded.MyLocation, onClick = locate)
        }
    }
}

@Composable
private fun ChapterLoadStatus(failure: String?, retry: () -> Unit) {
    if (failure == null) {
        GlassLoadingBar(Modifier.padding(vertical = 8.dp))
    } else {
        Text(failure, color = IdjThemeColors.danger, style = IdjType.body)
        GlassTextButton("重试", onClick = retry)
    }
}

@Composable
private fun AudiobookChapterRow(
    chapter: AudiobookChapter, active: Boolean, last: AudiobookProgress?, heard: Boolean, first: Boolean, end: Boolean,
    modifier: Modifier, onPlay: () -> Unit,
) {
    val colors = IdjThemeColors
    val activeInk = homeSkin.audioDetail
    val top = if (first) 16.dp else 0.dp
    val bottom = if (end) 16.dp else 0.dp
    val status = buildList {
        if (active) add("当前") else if (last != null) add("上次 · ${audioTime(last.positionMs)}")
        if (heard) add("已听完")
        if (chapter.isVip) add("付费章节")
        if (chapter.durationMs > 0) add(audioTime(chapter.durationMs))
    }
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom))
        .background(if (active) colors.selectionFill else colors.surface)
        .clickable(role = Role.Button, onClickLabel = "播放章节", onClick = onPlay)) {
        if (!first) Hairline(Modifier.padding(horizontal = 14.dp))
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(chapter.title, style = audiobookListTitle,
                    color = when { active -> activeInk; heard -> colors.secondary; else -> colors.text })
                if (status.isNotEmpty()) Text(status.joinToString(" · "), style = audiobookByline,
                    color = if (chapter.isVip) colors.warning else colors.secondary)
            }
            Icon(if (active) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow, null, Modifier.size(21.dp),
                tint = if (active) activeInk else colors.accent)
        }
    }
}
