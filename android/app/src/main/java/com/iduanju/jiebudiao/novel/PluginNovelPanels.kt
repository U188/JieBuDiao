package com.iduanju.jiebudiao.novel

import androidx.lifecycle.viewModelScope

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.novel.LegadoSourceType
import com.iduanju.jiebudiao.core.novel.NovelMedia
import com.iduanju.jiebudiao.core.novel.NovelSource
import com.iduanju.jiebudiao.core.plugin.PluginNovelAudio
import com.iduanju.jiebudiao.core.plugin.PluginNovelBridge
import com.iduanju.jiebudiao.core.plugin.PluginNovelReview
import com.iduanju.jiebudiao.core.util.ProviderException
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * idj1 小说插件的只读评论抽屉（SPEC_ZH §6.6）：段评与书评都是只读，不发评、不点赞。
 * 插件运行时只在 IO 线程按需解析，避免阻塞组合期主线程。
 */
@Composable
internal fun PluginNovelCommentsSheet(
    pluginId: String,
    capabilities: Set<String>,
    bookId: String,
    chapterId: String,
    bookTitle: String,
    chapterTitle: String,
    onDismiss: () -> Unit,
) {
    val c = IdjThemeColors
    val hasPara = "paragraphComments" in capabilities
    val hasReviews = "reviews" in capabilities
    val vm: PluginNovelReviewViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "plugin-novel-review")
    remember(vm, pluginId, bookId, chapterId) { vm.bind("$pluginId|$bookId|$chapterId"); vm.initOnce(if (hasPara) 0 else 1) }
    var tab by vm::tab
    var paragraphs by vm::paragraphs
    var paragraphsKey by vm::paragraphsKey
    var selectedPara by vm::selectedPara
    var paraComments by vm::paraComments
    var reviews by vm::reviews
    var busy by vm::busy
    var error by vm::error

    fun message(e: Exception) = (e as? ProviderException)?.message ?: e.message ?: "加载失败"

    fun load(page: Int = 1) {
        val lk = "$pluginId|$bookId|$chapterId|$tab"
        vm.loadedKey = lk
        vm.loadJob?.cancel()
        val g = ++vm.gen
        vm.loadJob = vm.scope.launch {
        busy = true
        error = null
        try {
            val plugin = withContext(Dispatchers.IO) { PluginNovelBridge.of(pluginId) }
                ?: throw ProviderException.upstream("插件未启用")
            if (tab == 0) {
                val pKey = "$pluginId|$bookId|$chapterId"
                if (paragraphsKey != pKey || paragraphs.isEmpty()) {
                    val content = withContext(Dispatchers.IO) { plugin.content(bookId, chapterId) }
                    paragraphs = content.paragraphs.mapIndexed { i, text ->
                        Triple(
                            content.paragraphIndices.getOrElse(i) { i },
                            text,
                            content.commentCounts.getOrElse(i) { 0 },
                        )
                    }
                    paragraphsKey = pKey
                    selectedPara = paragraphs.firstOrNull { it.third > 0 }?.first
                        ?: paragraphs.firstOrNull()?.first ?: 0
                }
                paraComments = withContext(Dispatchers.IO) {
                    plugin.paragraphComments(bookId, chapterId, selectedPara)
                }
            } else {
                val (batch, more) = withContext(Dispatchers.IO) { plugin.reviews(bookId, page) }
                val prior = if (page == 1) emptyList() else reviews
                reviews = (prior + batch).distinctBy { it.id }
                vm.reviewPage = page
                vm.hasMore = more && reviews.size > prior.size
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) {
            error = message(e)
            if (page == 1) vm.loadedKey = null
        } finally {
            if (g == vm.gen) busy = false
        }
        }
    }

    LaunchedEffect(pluginId, bookId, chapterId, tab) {
        if (vm.loadedKey != "$pluginId|$bookId|$chapterId|$tab") load()
    }

    GlassBottomSheet(onDismiss, title = "只读评论 · $bookTitle", contentPadding = PaddingValues(horizontal = 16.dp)) {
        Column(Modifier.height(440.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasPara) {
                    ToneChip("段评", tab == 0, small = true) { if (tab != 0) { tab = 0; paraComments = emptyList() } }
                }
                if (hasReviews) {
                    ToneChip("书评", tab == 1, small = true) { if (tab != 1) { tab = 1; reviews = emptyList(); vm.reviewPage = 0; vm.hasMore = false } }
                }
                Spacer(Modifier.weight(1f))
                Text("只读", color = c.tertiary, fontSize = 11.sp)
            }
            Text(chapterTitle, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (busy) GlassLoadingBar(Modifier.padding(vertical = 8.dp))
            error?.let { message ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(message, Modifier.weight(1f), color = c.danger, fontSize = 13.sp)
                    GlassTextButton("重试") { load(if (tab == 0) 1 else vm.reviewPage + 1) }
                }
            }
            if (tab == 0) {
                val withComments = paragraphs.filter { it.third > 0 }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(withComments.ifEmpty { paragraphs }) { (idx, _, count) ->
                        ToneChip(
                            if (count > 0) "第${idx + 1}段 ($count)" else "第${idx + 1}段",
                            selectedPara == idx,
                            small = true,
                        ) {
                            if (!busy) {
                                selectedPara = idx
                                paraComments = emptyList()
                                load()
                            }
                        }
                    }
                }
                paragraphs.firstOrNull { it.first == selectedPara }?.let { (_, text, _) ->
                    Text(
                        text,
                        color = c.secondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.card)
                            .padding(10.dp),
                    )
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(paraComments, key = { it.id }) { row -> CommentRow(row) }
                    if (!busy && paraComments.isEmpty() && error == null) {
                        item { Text("这一段还没有段评", color = c.tertiary, fontSize = 12.sp) }
                    }
                }
            } else {
                LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(reviews, key = { it.id }) { row -> CommentRow(row) }
                    if (!busy && error == null && vm.hasMore) item {
                        GlassTextButton("加载更多书评") { load(vm.reviewPage + 1) }
                    }
                    if (!busy && reviews.isEmpty() && error == null) {
                        item { Text("还没有书评", color = c.tertiary, fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentRow(row: PluginNovelReview) {
    val c = IdjThemeColors
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(row.author.ifEmpty { "匿名" }, color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            row.rating?.let { Text(String.format("%.1f", it), color = c.tertiary, fontSize = 11.sp) }
            Spacer(Modifier.weight(1f))
            if (row.likes > 0) Text("${row.likes} 赞", color = c.tertiary, fontSize = 10.5.sp)
        }
        Text(row.content, color = c.secondary, fontSize = 12.5.sp, lineHeight = 18.sp)
    }
}

/**
 * 听书播放器状态容器：生命周期挂在阅读器顶层（不随底部菜单收起销毁），同时支持 Progressive 与 HLS 流。
 */
@Stable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PluginNovelAudioState(private val appContext: Context, private val source: NovelSource, private val book: String) {
    private var queue by mutableStateOf<NovelPlayback.Queue?>(null)
    private val active get() = NovelPlayback.state?.takeIf { it.queue === queue }
    val loadedKey get() = active?.queue?.key
    val playing get() = active != null && NovelPlayback.audioRequested
    val busy get() = playing && active?.media == null
    val error get() = active?.failure
    private var audio by mutableStateOf(mutableStateOf<PluginNovelAudio?>(null))
    val tones get() = audio.value?.tones.orEmpty()
    var duration by mutableLongStateOf(0L); private set
    var position by mutableLongStateOf(0L); private set

    fun toggle(pluginId: String, bookId: String, chapterId: String, chapterTitle: String, toneId: String?) {
        val key = "$pluginId|$bookId|$chapterId|${toneId.orEmpty()}"
        if (key == loadedKey && error == null) {
            if (playing) NovelPlayback.player?.pause() else NovelPlayback.player?.play()
            return
        }
        position = 0L
        duration = 0L
        val resolved = mutableStateOf<PluginNovelAudio?>(null)
        audio = resolved
        val request = NovelPlayback.Queue(key, book, LegadoSourceType.audio, listOf(chapterTitle), source = source, readerAudio = true, resolve = {
            SourceMemo.requireEnabled(source)
            val plugin = PluginNovelBridge.of(pluginId) ?: throw ProviderException.upstream("插件未启用")
            val result = plugin.audio(bookId, chapterId, toneId)
            resolved.value = result
            NovelMedia(result.url, result.headers, LegadoSourceType.audio)
        })
        queue = request
        NovelPlayback.start(appContext, request, 0, null)
    }

    fun pollPosition() {
        if (active?.media == null) return
        val player = NovelPlayback.player ?: return
        position = player.currentPosition.coerceAtLeast(0L)
        duration = player.duration.takeIf { it > 0 } ?: audio.value?.durationMs ?: 0L
    }

    fun release() {
        if (active != null) NovelPlayback.stop()
        queue = null
    }
}

/**
 * 插件有声书 / AI 音色播放条（`audioPlay`）。播放器由阅读器顶层 [PluginNovelAudioState] 持有，
 * 收起底部菜单后继续播放，退出阅读器时统一释放。
 */
@Composable
internal fun PluginNovelListenPanel(
    state: PluginNovelAudioState,
    pluginId: String,
    bookId: String,
    chapterId: String,
    chapterTitle: String,
    toneId: String?,
    onToneChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = IdjThemeColors
    val selected = state.loadedKey == "$pluginId|$bookId|$chapterId|${toneId.orEmpty()}"
    VisibleEffect(state, selected, state.playing) {
        if (!selected) return@VisibleEffect
        do {
            state.pollPosition()
            if (!state.playing) break
            kotlinx.coroutines.delay(500)
        } while (state.playing)
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(chapterTitle, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(c.accentSoft)
                    .clickable { state.toggle(pluginId, bookId, chapterId, chapterTitle, toneId) }
                    .testTag("novel.plugin.audio.toggle"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (selected && state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (selected && state.playing) "暂停" else "播放",
                    tint = c.accent,
                )
            }
            if (selected) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (state.busy) GlassLoadingBar()
                state.error?.let { Text(it, color = c.danger, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                if (state.duration > 0) {
                    val fraction = (state.position.toFloat() / state.duration.toFloat()).coerceIn(0f, 1f)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(c.hairline),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(fraction)
                                .height(4.dp)
                                .background(c.accent),
                        )
                    }
                    Text("${state.position / 1000}s / ${state.duration / 1000}s", color = c.tertiary, fontSize = 10.5.sp)
                }
            }
        }
        if (state.tones.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((id, name) in state.tones) {
                    ToneChip(name, id == toneId, small = true) {
                        if (id != toneId && state.playing) state.toggle(pluginId, bookId, chapterId, chapterTitle, id)
                        onToneChange(id)
                    }
                }
            }
        }
        Text("音频由插件提供；收起菜单后会继续播放，仅当前账号有权访问的章节可播放", color = c.tertiary, fontSize = 10.5.sp)
    }
}


/** Read-only comment sheet state; survives rotation so chapter content is not re-fetched. */
internal class PluginNovelReviewViewModel : androidx.lifecycle.ViewModel() {
    var tab by mutableIntStateOf(0)
    var paragraphs by mutableStateOf<List<Triple<Int, String, Int>>>(emptyList())
    var paragraphsKey by mutableStateOf("")
    var selectedPara by mutableStateOf(0)
    var paraComments by mutableStateOf<List<PluginNovelReview>>(emptyList())
    var reviews by mutableStateOf<List<PluginNovelReview>>(emptyList())
    var reviewPage = 0
    var hasMore by mutableStateOf(false)
    var busy by mutableStateOf(true)
    var error by mutableStateOf<String?>(null)
    private var inited = false
    var loadedKey: String? = null
    var loadJob: kotlinx.coroutines.Job? = null
    var gen = 0
    val scope: CoroutineScope get() = viewModelScope
    fun initOnce(t: Int) { if (!inited) { inited = true; tab = t } }
    private var boundKey: String? = null

    /** One shared instance per host entry: a new plugin/book/chapter cancels old work and starts clean. */
    fun bind(key: String) {
        if (boundKey == key) return
        boundKey = key
        gen++; loadJob?.cancel(); loadJob = null; loadedKey = null; inited = false
        paragraphs = emptyList(); paragraphsKey = ""; selectedPara = 0
        paraComments = emptyList(); reviews = emptyList(); busy = true; error = null
        reviewPage = 0; hasMore = false
    }
}
