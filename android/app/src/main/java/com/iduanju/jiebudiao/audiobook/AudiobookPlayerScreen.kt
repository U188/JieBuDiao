package com.iduanju.jiebudiao.audiobook

import androidx.lifecycle.viewModelScope

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.music.*
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.launch

@Composable
internal fun AudiobookMiniPlayer(modifier: Modifier, collapse: State<Float>, width: Dp, shift: Dp) {
    val player = IdjApp.instance.audiobookPlayer
    val book = player.book ?: return
    if (player.dismissed) return
    val key = "audiobook-${book.key}"
    val scrub = remember(key, player.chapterId, player.durationMs) { mutableStateOf<AudioScrub?>(null) }
    AudioMiniPlayerBar(key, book.title, book.cover, { player.showPlayer = true }, player::stop, modifier,
        collapse, width, shift, "audiobookMini", dismissLabel = "停止收听",
        subtitle = {
            val preview = scrub.value
            if (preview != null) MiniScrubPreview(preview, player.durationMs / 1000.0, ::listeningTime)
            else Text(player.error ?: player.chapter?.title ?: "正在加载…", fontSize = 12.sp, lineHeight = 17.sp,
                color = IdjThemeColors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }, actions = { previous, next ->
            MiniTransport(key, "audiobookMini", player.playing, player.loading, player::toggle,
                if (previous) player::previous else null, if (next) player::next else null,
                player.hasPrevious, player.hasNext, "上一章", "下一章",
                canCancelLoading = true)
        }, progress = if (!player.canSeek) null else ({ controls -> ChapterProgress(player, scrub, controls) }))
}

private enum class ListeningSheet { Chapters, Speed, Sleep }

private fun listeningTime(seconds: Double) = audioTime(seconds.toLong() * 1000L)

@Composable
private fun ChapterProgress(player: AudiobookPlayerController, scrub: MutableState<AudioScrub?>, miniControls: MiniControls? = null) {
    val mini = miniControls != null
    val bookKey = player.book?.key
    val chapter = player.chapterId
    val durationMs = player.durationMs
    AudioScrubber({ player.positionMs / 1000.0 }, durationMs / 1000.0, scrub,
        enabled = player.canSeek && player.showPlayer != mini, miniControls = miniControls, format = ::listeningTime) { seconds ->
        if (!player.canSeek || player.showPlayer == mini || player.chapterId != chapter || player.book?.key != bookKey ||
            player.durationMs != durationMs) return@AudioScrubber false
        player.seek((seconds * 1000).toLong())
        true
    }
}

@Composable
fun AudiobookPlayerOverlay(onDismissDragProgress: (Float) -> Unit = {}) {
    val app = IdjApp.instance
    val player = app.audiobookPlayer
    val book = player.book
    val mediaKey = book?.let { "audiobook-${it.key}" }
    val dismiss = { player.showPlayer = false }
    AudioPlayerOverlay(player.showPlayer && book != null, mediaKey, dismiss, onDismissDragProgress) {
        if (book == null || mediaKey == null) return@AudioPlayerOverlay
        val colors = IdjThemeColors
        val wide = LocalLayoutMetrics.current.widthDp >= 720
        val canSeek = player.showPlayer && player.canSeek
        val scrub = remember(mediaKey, player.chapterId, player.durationMs, canSeek) { mutableStateOf<AudioScrub?>(null) }
        var sheet by remember(mediaKey) { mutableStateOf<ListeningSheet?>(null) }
        val close = { sheet = null }
        val chapters = { sheet = ListeningSheet.Chapters }
        AudioNowPlaying(book.cover, dismiss, Modifier.testTag("audiobookPlayer"), header = {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val source = app.plugins.audiobookPlugins().firstOrNull { it.id == book.pluginId }?.name
                val credit = listOfNotNull(book.narratorCredit().takeIf { it.isNotBlank() }, source).joinToString(" · ")
                Text(credit.ifBlank { "听书" }, style = MusicType.credit, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (player.currentIndex >= 0) Text("${player.currentIndex + 1} / ${player.directory.chapters.size}${if (player.directory.hasMore) "+" else ""} 章",
                    color = colors.secondary, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 1)
            }
            if (!wide) IconButton(onClick = chapters) { Icon(Icons.AutoMirrored.Filled.QueueMusic, "章节目录", tint = colors.text) }
            IconButton(onClick = player::stop) { Icon(Icons.Default.Close, "停止收听", tint = colors.secondary) }
        }, page = { modifier, _ ->
            val open = if (wide) Modifier else Modifier.clickable(onClickLabel = "章节目录", onClick = chapters)
            BoxWithConstraints(modifier.then(open).padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                val width = minOf(248.dp, maxWidth, maxHeight * .73f)
                if (width > 0.dp) AudiobookJacket(book, Modifier.width(width).testTag("audiobookPlayerCover")
                    .continuitySharedElement("$mediaKey-cover"), featured = true)
                AudioScrubReadout(scrub, ::listeningTime) { player.positionMs / 1000.0 }
            }
        }, sidePanel = if (wide) ({ modifier -> AudiobookChapters(player, modifier) }) else null) { compact, height ->
            AudioPlayerTitle(mediaKey, book.title, compact)
            Text(player.chapter?.title ?: "正在加载章节…", Modifier.padding(top = 6.dp), style = MusicType.credit,
                color = colors.secondary, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
            player.error?.let { Text(it, color = colors.danger, style = MusicType.credit, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            ChapterProgress(player, scrub)
            AudioTransport(mediaKey, compact, height, player.playing, player.loading, player::toggle, player::previous, player::next,
                player.hasPrevious && !player.loading, player.hasNext && !player.loading, "上一章", "下一章",
                failed = player.error != null, canCancelLoading = true,
                leading = { ChapterSkip(player, forward = false, enabled = canSeek) },
                trailing = { ChapterSkip(player, forward = true, enabled = canSeek) })
            AudioPlayerTools {
                PlayerTool(Icons.Default.Speed, "${app.audiobookStore.speed}× 倍速") { sheet = ListeningSheet.Speed }
                val remaining = if (player.sleepPresetMinutes == 0) "本章结束" else player.sleepRemainingSec?.let { fmtSec(it.toDouble()) }
                SleepTool(remaining) { sheet = ListeningSheet.Sleep }
            }
        }
        when (sheet) {
            ListeningSheet.Chapters -> PlayerBottomSheet("章节目录", close, scroll = false) {
                AudiobookChapters(player, Modifier.fillMaxWidth().heightIn(max = 440.dp), close)
            }
            ListeningSheet.Speed -> PlayerBottomSheet("播放倍速", close) {
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(.5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f).forEach { speed ->
                        M5Choice("${speed}×", null, app.audiobookStore.speed == speed) { player.setSpeed(speed); close() }
                    }
                }
            }
            ListeningSheet.Sleep -> PlayerBottomSheet("睡眠定时", close) {
                val active = player.sleepPresetMinutes
                fun set(minutes: Int?) { player.setSleep(minutes); close() }
                val left = player.sleepRemainingSec
                if (active != null && active > 0 && left != null) SleepHorizon(left, 1f - left / (active * 60f), "剩余时间")
                M5Choice("播完本章", null, active == 0) { set(0) }
                AudioSleepTimer(active, listOf(15, 30, 60, 90), active, ::set, { set(null) })
            }
            null -> Unit
        }
    }
}

@Composable
private fun ChapterSkip(player: AudiobookPlayerController, forward: Boolean, enabled: Boolean) {
    val seconds = AudiobookSkipMs / 1000
    val label = (if (forward) "前进" else "后退") + " $seconds 秒"
    val ink = if (enabled) IdjThemeColors.text else IdjThemeColors.disabled
    IconButton(onClick = { player.seek(player.positionMs + if (forward) AudiobookSkipMs else -AudiobookSkipMs) }, enabled = enabled) {
        Box(Modifier.clearAndSetSemantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Replay, null, Modifier.size(36.dp).graphicsLayer { scaleX = if (forward) -1f else 1f }, tint = ink)
            val size = with(LocalDensity.current) { 11.dp.toSp() }
            Text("$seconds", Modifier.offset(y = 2.dp), color = ink, fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size)
        }
    }
}

@Composable
private fun AudiobookChapters(
    player: AudiobookPlayerController,
    modifier: Modifier,
    onSelected: () -> Unit = {},
) {
    val book = player.book ?: return
    val colors = IdjThemeColors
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
    LaunchedEffect(book.key, descending, player.chapterId, player.currentIndex >= 0) {
        list.locateAudiobookChapter(chapters, player.chapterId, immediate = true)
    }
    Column(modifier) {
        Text("已听 ${listened.size} / ${if (player.directory.hasMore) book.chapterCount.takeIf { it > 0 }?.toString() ?: "${chapters.size}+" else chapters.size.toString()} 章", color = colors.secondary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { descending = !descending }, colors = actionColors) { Text(if (descending) "倒序" else "正序") }
            TextButton(enabled = player.currentIndex >= 0, colors = actionColors, onClick = {
                scope.launch { list.locateAudiobookChapter(chapters, player.chapterId, immediate = false) }
            }) { Text("定位当前章") }
        }
        LazyColumn(state = list, modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(chapters, key = { it.id }) { ch ->
                AudiobookChapterRow(ch, ch.id == player.chapterId, ch.id in listened) {
                    player.start(book, ch, player.directory)
                    onSelected()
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
