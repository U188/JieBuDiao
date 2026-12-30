package com.iduanju.jiebudiao.audiobook

import androidx.lifecycle.viewModelScope

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.*
import com.iduanju.jiebudiao.ui.components.PosterShape
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import kotlinx.coroutines.*

internal fun audiobookDetailRoute(book: Audiobook) = "audiobook/book/${Uri.encode(book.pluginId)}/${Uri.encode(book.id)}"

internal fun audioTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%02d:%02d".format(seconds / 60, seconds % 60)
}

internal fun audioError(e: Exception) = (e as? PluginException)?.friendly ?: e.message ?: "加载失败，请重试"

internal suspend fun LazyListState.locateAudiobookChapter(
    chapters: List<AudiobookChapter>, target: String?, immediate: Boolean, headerCount: Int = 0,
): Boolean {
    val index = chapters.indexOfFirst { it.id == target }
    if (index < 0) return false
    if (immediate) requestScrollToItem(index + headerCount) else animateScrollToItem(index + headerCount)
    return true
}

@Composable
internal fun AudiobookChapterRow(chapter: AudiobookChapter, active: Boolean, heard: Boolean, onPlay: () -> Unit) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.card)
        .clickable(onClick = onPlay).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(chapter.title, color = when { active -> colors.accent; heard -> colors.secondary; else -> colors.text })
            if (chapter.durationMs > 0 || chapter.isVip) Text(listOfNotNull(if (chapter.durationMs > 0) audioTime(chapter.durationMs) else null,
                if (chapter.isVip) "付费章节" else null).joinToString(" · "), color = colors.tertiary, fontSize = 12.sp)
        }
        if (heard) Icon(Icons.Default.CheckCircle, "已听完", tint = colors.secondary, modifier = Modifier.padding(end = 8.dp))
        Icon(if (active) Icons.Default.GraphicEq else Icons.Default.PlayArrow, "播放章节", tint = colors.accent)
    }
}

@Composable
internal fun AudioCover(book: Audiobook, modifier: Modifier) {
    Box(modifier.clip(PosterShape).background(IdjThemeColors.card), contentAlignment = Alignment.Center) {
        if (book.cover.isBlank()) Icon(Icons.Default.Headphones, book.title, tint = IdjThemeColors.accent, modifier = Modifier.size(32.dp))
        else AsyncImage(book.cover, book.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
fun AudiobookDetailScreen(
    pluginId: String, bookId: String, openDirectory: Boolean = false, initialChapterId: String = "", onBack: () -> Unit,
) {
    val app = IdjApp.instance
    val scope = rememberCoroutineScope()
    val vm: AudiobookDetailViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "audiobook-detail-$pluginId-$bookId")
    var book by vm::book
    var directory by vm::directory
    var busy by vm::busy
    var error by vm::error
    var descending by rememberSaveable { mutableStateOf(false) }
    var retry by rememberSaveable { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    val player = app.audiobookPlayer
    var locating by vm::locating
    val plugin = app.plugins.audiobookPlugins().firstOrNull { it.id == pluginId }
    val listened = book?.let { app.audiobookStore.listenedChapters(it) }.orEmpty()

    suspend fun loadPage() {
        val provider = runInterruptible(Dispatchers.IO) { app.plugins.audiobook(pluginId) }
        val result = runInterruptible(Dispatchers.IO) { provider.chapters(bookId, directory) }
        directory = directory.append(result)
    }
    LaunchedEffect(pluginId, bookId, plugin?.version, plugin?.enabled, retry) {
        val k = "$pluginId|$bookId|${plugin?.version}|${plugin?.enabled}|$retry"
        if (vm.detailKey != k) { vm.detailKey = k; vm.scope.launch {
        busy = true; error = null
        try {
            book = runInterruptible(Dispatchers.IO) { app.plugins.audiobook(pluginId).detail(bookId) }
            if (directory.chapters.isEmpty()) loadPage()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            error = audioError(e)
            if (plugin == null) { book = null; directory = AudiobookDirectory() }
        }
        finally { busy = false }
        } }
    }
    fun loadMore() {
        if (busy) return
        vm.scope.launch {
            busy = true; error = null
            try { loadPage() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = audioError(e) }
            finally { busy = false }
        }
    }
    var pendingDirectory by rememberSaveable { mutableStateOf(openDirectory) }
    fun locateChapter(selected: Audiobook, immediate: Boolean) {
        scope.launch {
            locating = true; busy = true; error = null
            try {
                val target = initialChapterId.takeIf { immediate && it.isNotBlank() }
                    ?: player.chapterId.takeIf { player.book?.key == selected.key && !it.isNullOrBlank() }
                    ?: app.audiobookStore.progress(selected)?.chapterId?.takeIf { it.isNotBlank() }
                    ?: directory.chapters.firstOrNull()?.id
                while (target != null && directory.hasMore && directory.chapters.none { it.id == target }) loadPage()
                val chapters = if (descending) directory.chapters.asReversed() else directory.chapters
                if (!list.locateAudiobookChapter(chapters, target, immediate, headerCount = 1)) {
                    if (target != null) error = "上次章节已不在当前目录中"
                    list.requestScrollToItem(chapters.size + 1)
                }
                pendingDirectory = false
            } catch (failure: CancellationException) { throw failure }
            catch (failure: Exception) {
                error = audioError(failure)
                list.requestScrollToItem(directory.chapters.size + 1)
            } finally { locating = false; busy = false }
        }
    }
    LaunchedEffect(book?.key, busy, error) {
        if (pendingDirectory && !busy && error == null) book?.let { locateChapter(it, immediate = true) }
    }
    val shown = if (descending) directory.chapters.asReversed() else directory.chapters
    Column(Modifier.fillMaxSize().background(IdjThemeColors.bg).statusBarsPadding().testTag("audiobookDetail")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = IdjThemeColors.text) }
            Text("书籍详情", color = IdjThemeColors.text, fontWeight = FontWeight.SemiBold)
        }
        LazyColumn(state = list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 160.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // One stable header item keeps chapter indices valid for “locate”.
            item(key = "header") {
                book?.let { b ->
                    val progress = app.audiobookStore.progress(b)
                    Row(Modifier.padding(vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        AudioCover(b, Modifier.size(108.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(b.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = IdjThemeColors.text)
                            if (b.author.isNotBlank()) Text("作者：${b.author}", color = IdjThemeColors.secondary)
                            if (b.narrator.isNotBlank()) Text("主播：${b.narrator}", color = IdjThemeColors.secondary)
                            if (b.chapterCount > 0) Text("共 ${b.chapterCount} 章", color = IdjThemeColors.tertiary)
                        }
                    }
                    if (b.description.isNotBlank()) Text(b.description, color = IdjThemeColors.secondary, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    progress?.let { Text("上次：${it.chapterTitle} · ${audioTime(it.positionMs)}", color = IdjThemeColors.accent, modifier = Modifier.padding(top = 12.dp)) }
                    val favorite = app.audiobookStore.isFavorite(b)
                    TextButton(onClick = { app.audiobookStore.toggleFavorite(b) }, modifier = Modifier.testTag("audiobookFavorite")) {
                        Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null)
                        Text(if (favorite) "已收藏" else "加入收藏")
                    }
                    Text("已听 ${listened.size} / ${if (directory.hasMore) b.chapterCount.takeIf { it > 0 }?.toString() ?: "${directory.chapters.size}+" else directory.chapters.size.toString()} 章", color = IdjThemeColors.secondary)
                    Button(onClick = { player.start(b, directory = directory) }, enabled = directory.chapters.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                        Icon(Icons.Default.PlayArrow, null)
                        Text(if (progress == null) "开始收听" else "继续收听")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("目录 · ${directory.chapters.size}${if (directory.hasMore) "+" else ""}", color = IdjThemeColors.text, modifier = Modifier.weight(1f))
                        TextButton(onClick = { descending = !descending }) { Text(if (descending) "倒序" else "正序") }
                        TextButton(enabled = !busy && !locating, onClick = { locateChapter(b, immediate = false) }) { Text("定位") }
                    }
                }
            }
            items(shown, key = { "chapter:${it.id}" }) { ch ->
                val active = player.book?.pluginId == pluginId && player.book?.id == bookId && player.chapterId == ch.id
                AudiobookChapterRow(ch, active, ch.id in listened) { book?.let { player.start(it, ch, directory) } }
            }
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { message -> item {
                Text(message, color = IdjThemeColors.danger)
                TextButton(onClick = { if (book == null || directory.chapters.isEmpty()) retry++ else loadMore() }, enabled = !busy) { Text("重试") }
            } }
            if (directory.hasMore && !busy && book != null && error == null) item { TextButton(onClick = ::loadMore) { Text("加载更多章节") } }
            if (!busy && directory.chapters.isEmpty() && error == null) item { Text("暂无章节", color = IdjThemeColors.secondary) }
        }
    }
}


/** Detail/directory state for [AudiobookDetailScreen]; survives rotation. Work here must not capture the Activity. */
internal class AudiobookDetailViewModel : androidx.lifecycle.ViewModel() {
    var book by mutableStateOf<Audiobook?>(null)
    var directory by mutableStateOf(AudiobookDirectory())
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var locating by mutableStateOf(false)
    /** Params of the last started detail load; rotation with the same params does not reload. */
    var detailKey: String? = null
    val scope: kotlinx.coroutines.CoroutineScope get() = viewModelScope
}
