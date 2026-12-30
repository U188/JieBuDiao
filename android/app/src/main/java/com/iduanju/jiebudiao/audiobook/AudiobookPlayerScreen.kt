package com.iduanju.jiebudiao.audiobook

import androidx.lifecycle.viewModelScope

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.music.*
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjColors
import com.iduanju.jiebudiao.ui.theme.IdjDarkColors
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.launch

@Composable
fun AudiobookMiniPlayer(modifier: Modifier = Modifier) {
    val player = IdjApp.instance.audiobookPlayer
    val book = player.book ?: return
    if (player.dismissed) return
    val key = "audiobook-${book.key}"
    val compact = LocalLayoutMetrics.current.widthDp < 360
    AudioMiniPlayerBar(key, book.title, book.cover, { player.showPlayer = true }, player::stop, modifier, "audiobookMini",
        subtitle = {
            Text(player.error ?: player.chapter?.title ?: "正在加载…", fontSize = 12.sp, lineHeight = 17.sp,
                color = YMColors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }, actions = {
            MiniTransport(key, "audiobookMini", player.playing, player.loading, player::toggle,
                if (compact) null else player::previous, player::next, player.hasPrevious, player.hasNext, "上一章", "下一章",
                canCancelLoading = true)
        })
}

@Composable
fun AudiobookPlayerOverlay(onDismissDragProgress: (Float) -> Unit = {}) {
    val app = IdjApp.instance
    val player = app.audiobookPlayer
    val book = player.book
    var chapterMenu by remember(book?.key) { mutableStateOf(false) }
    var speedMenu by remember(book?.key) { mutableStateOf(false) }
    var timerMenu by remember(book?.key) { mutableStateOf(false) }
    val wide = LocalLayoutMetrics.current.widthDp >= 720
    AudioPlayerSurface(player.showPlayer && book != null, book?.let { "audiobook-${it.key}" },
        { player.showPlayer = false }, onDismissDragProgress) {
        if (book == null) return@AudioPlayerSurface
        val key = "audiobook-${book.key}"
        YMDreamField(book.cover, player.playing, dimForLyrics = false)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp)
            .testTag("audiobookPlayer")) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { player.showPlayer = false }) { Icon(Icons.Default.KeyboardArrowDown, "收起", tint = Color.White) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(app.plugins.audiobookPlugins().firstOrNull { it.id == book.pluginId }?.name ?: "听书", color = IdjThemeColors.ornamentGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("${player.currentIndex + 1} / ${player.directory.chapters.size}${if (player.directory.hasMore) "+" else ""} 章", color = Color.White.copy(alpha = .72f), fontSize = 11.sp)
                }
                IconButton(onClick = { chapterMenu = true }) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "章节目录", tint = Color.White) }
                IconButton(onClick = player::stop) { Icon(Icons.Default.Close, "停止收听", tint = Color.White.copy(alpha = .78f)) }
            }
            if (wide) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(.46f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                        YMVinylTurntable(book.cover, player.playing, size = 270.dp, coverModifier = Modifier.continuitySharedElement("$key-cover"))
                        AudiobookTransport(player, key, { speedMenu = true }, { timerMenu = true })
                    }
                    AudiobookChapters(player, Modifier.weight(.54f).fillMaxHeight(), colors = IdjDarkColors)
                }
            } else {
                Box(Modifier.weight(1f).fillMaxWidth().clickable { chapterMenu = true }, contentAlignment = Alignment.Center) {
                    BoxWithConstraints {
                        val size = minOf(248.dp, maxWidth, maxHeight).coerceAtLeast(1.dp)
                        YMDoodleCoverHalo(book.cover, player.playing, size = size, coverModifier = Modifier.testTag("audiobookPlayerCover").continuitySharedElement("$key-cover"))
                    }
                }
                AudiobookTransport(player, key, { speedMenu = true }, { timerMenu = true })
            }
        }
        if (chapterMenu) GlassBottomSheet({ chapterMenu = false }, title = "章节目录") {
            AudiobookChapters(player, Modifier.fillMaxWidth().heightIn(max = 440.dp)) { chapterMenu = false }
        }
        if (speedMenu) AlertDialog(onDismissRequest = { speedMenu = false }, containerColor = Color(0xFF141418),
            title = { Text("播放倍速", color = Color.White) }, text = {
                Column { listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f).forEach { speed ->
                    TextButton(onClick = { player.setSpeed(speed); speedMenu = false }, modifier = Modifier.fillMaxWidth()) {
                        Text("${speed}×", color = if (app.audiobookStore.speed == speed) IdjThemeColors.ornamentGold else Color.White)
                    }
                } }
            }, confirmButton = { TextButton(onClick = { speedMenu = false }) { Text("关闭") } })
        if (timerMenu) AlertDialog(onDismissRequest = { timerMenu = false }, containerColor = Color(0xFF141418),
            title = { Text("睡眠定时", color = Color.White) }, text = {
                Column { listOf(null to "关闭定时", 0 to "播完本章", 15 to "15 分钟", 30 to "30 分钟", 60 to "60 分钟", 90 to "90 分钟").forEach { (minutes, label) ->
                    TextButton(onClick = { player.setSleep(minutes); timerMenu = false }, modifier = Modifier.fillMaxWidth()) { Text(label, color = Color.White) }
                } }
            }, confirmButton = { TextButton(onClick = { timerMenu = false }) { Text("关闭") } })
    }
}

@Composable
private fun AudiobookTransport(player: AudiobookPlayerController, key: String, onSpeed: () -> Unit, onTimer: () -> Unit) {
    val book = player.book ?: return
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(book.title, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.continuitySharedElement("$key-title"))
        Text(player.chapter?.title ?: "正在加载章节…", fontSize = 13.5.sp, color = Color.White.copy(alpha = .82f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        player.error?.let { message -> TextButton(onClick = player::resume) { Text("$message · 重试", color = IdjThemeColors.ornamentGold) } }
        val chapter = player.chapterId
        val duration = player.durationMs.coerceAtLeast(0) / 1000.0
        val scrub = remember(key, chapter, duration) { mutableStateOf<AudioScrub?>(null) }
        AudioScrubber({ player.positionMs / 1000.0 }, duration, scrub, enabled = !player.loading,
            active = IdjThemeColors.ornamentGold, inactive = Color.White.copy(alpha = .22f), timeColor = Color.White.copy(alpha = .65f),
            format = { seconds ->
                val total = seconds.toLong()
                if (total >= 3600) "%d:%02d:%02d".format(total / 3600, total / 60 % 60, total % 60) else fmtSec(seconds)
            }) { seconds ->
            if (player.loading || player.chapterId != chapter || player.book?.key != book.key) return@AudioScrubber false
            player.seek((seconds * 1000).toLong())
            true
        }
        AudioTransport(key, player.playing, player.loading, player::toggle, player::previous, player::next,
            player.hasPrevious && !player.loading, player.hasNext && !player.loading, "上一章", "下一章", canCancelLoading = true,
            leading = { IconButton(onClick = { player.seek(player.positionMs - 15_000) }, enabled = !player.loading) { Icon(Icons.Default.Replay10, "后退 15 秒", tint = Color.White) } },
            trailing = { IconButton(onClick = { player.seek(player.positionMs + 15_000) }, enabled = !player.loading) { Icon(Icons.Default.Forward10, "前进 15 秒", tint = Color.White) } })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onClick = onSpeed) { Text("${IdjApp.instance.audiobookStore.speed}× 倍速", color = IdjThemeColors.ornamentGold) }
            TextButton(onClick = onTimer) { Icon(Icons.Default.Bedtime, null, Modifier.size(18.dp), tint = IdjThemeColors.ornamentGold); Text(player.sleepLabel, color = IdjThemeColors.ornamentGold) }
        }
    }
}

@Composable
private fun AudiobookChapters(
    player: AudiobookPlayerController,
    modifier: Modifier,
    colors: IdjColors = IdjThemeColors,
    onSelected: () -> Unit = {},
) {
    val book = player.book ?: return
    val actionColors = ButtonDefaults.textButtonColors(
        contentColor = colors.accent,
        disabledContentColor = colors.secondary.copy(alpha = .38f),
    )
    var descending by remember(book.key) { mutableStateOf(false) }
    val loadVm: AudiobookChapterLoadViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "audiobook-chapters")
    remember(loadVm, book.key) { loadVm.bind(book.key) }
    val busy = loadVm.busy
    val error = loadVm.error
    val chapters = if (descending) player.directory.chapters.asReversed() else player.directory.chapters
    val listened = IdjApp.instance.audiobookStore.listenedChapters(book)
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(book.key, descending) {
        val index = chapters.indexOfFirst { it.id == player.chapterId }
        if (index >= 0) list.scrollToItem(index)
    }
    Column(modifier) {
        Text("已听 ${listened.size} / ${if (player.directory.hasMore) book.chapterCount.takeIf { it > 0 }?.toString() ?: "${chapters.size}+" else chapters.size.toString()} 章", color = colors.secondary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { descending = !descending }, colors = actionColors) { Text(if (descending) "倒序" else "正序") }
            TextButton(onClick = { scope.launch { chapters.indexOfFirst { it.id == player.chapterId }.takeIf { it >= 0 }?.let { list.animateScrollToItem(it) } } }, colors = actionColors) { Text("定位当前章") }
        }
        LazyColumn(state = list, modifier = Modifier.weight(1f)) {
            items(chapters, key = { it.id }) { ch ->
                val heard = ch.id in listened
                Row(Modifier.fillMaxWidth().clickable { player.start(book, ch, player.directory); onSelected() }.padding(vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(ch.title, color = when { ch.id == player.chapterId -> colors.accent; heard -> colors.secondary; else -> colors.text }, modifier = Modifier.weight(1f))
                    if (heard) Icon(Icons.Default.CheckCircle, "已听完", tint = colors.secondary, modifier = Modifier.padding(start = 8.dp))
                }
            }
            if (player.directory.hasMore) item {
                TextButton(enabled = !busy, colors = actionColors, onClick = { loadVm.run { player.loadMoreChapters() } }) { Text(if (busy) "加载中…" else "加载更多章节") }
            }
            error?.let { item { Text(it, color = colors.danger) } }
        }
    }
}


/** "Load more chapters" state; runs in viewModelScope so rotation never cancels it. Player data is app-level. */
internal class AudiobookChapterLoadViewModel : androidx.lifecycle.ViewModel() {
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private var job: kotlinx.coroutines.Job? = null
    private var boundKey: String? = null

    /** One shared instance per host entry: switching book drops the previous load-more. */
    fun bind(key: String) {
        if (boundKey == key) return
        boundKey = key
        job?.cancel(); job = null; busy = false; error = null
    }

    fun run(block: suspend () -> Unit) {
        if (busy) return
        job = viewModelScope.launch {
            busy = true; error = null
            try { block() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error = audioError(e) }
            finally { busy = false }
        }
    }
}
