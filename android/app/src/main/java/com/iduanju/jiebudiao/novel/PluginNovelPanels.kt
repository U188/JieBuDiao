package com.iduanju.jiebudiao.novel

import androidx.lifecycle.viewModelScope

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.PluginNovelBridge
import com.iduanju.jiebudiao.core.plugin.PluginNovelReview
import com.iduanju.jiebudiao.core.util.ProviderException
import com.iduanju.jiebudiao.music.AppAudioArbiter
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.HttpUrl
import java.io.IOException
import java.util.concurrent.TimeUnit

internal fun sameOriginForNovelRedirect(from: HttpUrl, to: HttpUrl): Boolean =
    from.scheme == to.scheme && from.host == to.host && from.port == to.port

private fun isNovelCredentialHeader(name: String): Boolean {
    val lower = name.lowercase(java.util.Locale.ROOT)
    if (lower in setOf("authorization", "proxy-authorization", "cookie", "cookie2", "referer")) return true
    return Regex("(^|[-_])(token|key|secret|auth|session)([-_]|$)|api[-_]?key").containsMatchIn(lower)
}

internal fun stripCredentialRedirectHeaders(headers: okhttp3.Headers, sameOrigin: Boolean): okhttp3.Headers {
    if (sameOrigin) return headers
    val builder = headers.newBuilder()
    headers.names().filter(::isNovelCredentialHeader).forEach(builder::removeAll)
    return builder.build()
}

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
    val scope = rememberCoroutineScope()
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

    LaunchedEffect(pluginId, bookId, chapterId, tab) {
        val lk = "$pluginId|$bookId|$chapterId|$tab"
        if (vm.loadedKey == lk) return@LaunchedEffect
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
                reviews = withContext(Dispatchers.IO) { plugin.reviews(bookId, 1) }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) {
            error = message(e)
            vm.loadedKey = null
        } finally {
            if (g == vm.gen) busy = false
        }
        }
    }

    fun selectPara(index: Int) {
        if (busy) return
        selectedPara = index
        vm.scope.launch {
            busy = true
            error = null
            try {
                val plugin = withContext(Dispatchers.IO) { PluginNovelBridge.of(pluginId) }
                    ?: throw ProviderException.upstream("插件未启用")
                paraComments = withContext(Dispatchers.IO) { plugin.paragraphComments(bookId, chapterId, index) }
            } catch (e: Exception) {
                error = message(e)
            } finally {
                busy = false
            }
        }
    }

    GlassBottomSheet(onDismiss, title = "只读评论 · $bookTitle", contentPadding = PaddingValues(horizontal = 16.dp)) {
        Column(Modifier.height(440.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasPara) {
                    ToneChip("段评", tab == 0, small = true) { if (tab != 0) { tab = 0; paraComments = emptyList() } }
                }
                if (hasReviews) {
                    ToneChip("书评", tab == 1, small = true) { if (tab != 1) { tab = 1; reviews = emptyList() } }
                }
                Spacer(Modifier.weight(1f))
                Text("只读", color = c.tertiary, fontSize = 11.sp)
            }
            Text(chapterTitle, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (busy) GlassLoadingBar(Modifier.padding(vertical = 8.dp))
            error?.let { Text(it, color = c.danger, fontSize = 13.sp) }
            if (tab == 0) {
                val withComments = paragraphs.filter { it.third > 0 }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for ((idx, _, count) in (if (withComments.isEmpty()) paragraphs.take(24) else withComments)) {
                        ToneChip(
                            if (count > 0) "第${idx + 1}段 ($count)" else "第${idx + 1}段",
                            selectedPara == idx,
                            small = true,
                        ) {
                            selectPara(idx)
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
internal class PluginNovelAudioState(private val appContext: Context, private val scope: CoroutineScope) {
    var playing by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var tones by mutableStateOf<List<Pair<String, String>>>(emptyList()); private set
    var duration by mutableLongStateOf(0L); private set
    var position by mutableLongStateOf(0L); private set
    var loadedKey by mutableStateOf(""); private set

    private var player: ExoPlayer? = null
    private var loadJob: Job? = null
    private var loadGen = 0

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        return ExoPlayer.Builder(appContext).setHandleAudioBecomingNoisy(true).build().apply {
            addListener(object : Player.Listener {
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                        AppAudioArbiter.handleHeadphoneUnplugged()
                    }
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) {
                        val d = this@apply.duration
                        if (d > 0) this@PluginNovelAudioState.duration = d
                        busy = false
                    } else if (state == Player.STATE_ENDED) {
                        finish()
                    }
                }

                override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                    error = e.message ?: "音频播放失败"
                    finish()
                }
            })
            player = this
        }
    }

    /**
     * Media client for plugin novel audio: playback fully allowed — no
     * declared-scope/whitelist/endpoint per-hop check and no private-resolution
     * DNS filtering; private IPs, undeclared domains, userinfo, non-standard
     * ports and plain http all pass. Redirects are still followed manually so
     * credentials do not cross hosts or downgrade https->http.
     */
    private fun mediaClient(): OkHttpClient {
        return OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false)
            .addInterceptor { chain ->
                var request = chain.request()
                var hops = 0
                while (true) {
                    val response = chain.proceed(request)
                    if (response.code !in listOf(301, 302, 303, 307, 308)) return@addInterceptor response
                    val location = response.header("Location")
                    response.close()
                    if (hops++ >= 5 || location == null) throw IOException("音频重定向异常")
                    val next = request.url.resolve(location) ?: throw IOException("音频重定向地址无效")
                    val safeHeaders = stripCredentialRedirectHeaders(request.headers, sameOriginForNovelRedirect(request.url, next))
                    request = request.newBuilder().url(next).headers(safeHeaders).build()
                }
                @Suppress("UNREACHABLE_CODE")
                throw IOException("音频重定向异常")
            }.build()
    }

    fun toggle(pluginId: String, bookId: String, chapterId: String, toneId: String?) {
        val key = "$pluginId|$bookId|$chapterId|${toneId.orEmpty()}"
        val current = player
        if (key == loadedKey && playing) {
            if (busy) stop() else {
                current?.pause()
                finish(manual = true)
            }
            return
        }
        AppAudioArbiter.interruptionHooks[this] = AppAudioArbiter.Owner.NOVEL_AUDIO to { stop() }
        AppAudioArbiter.claim(AppAudioArbiter.Owner.NOVEL_AUDIO, speaker = this)
        playing = true
        if (key == loadedKey && current != null && error == null) {
            if (current.playbackState == Player.STATE_ENDED) current.seekTo(0)
            current.play()
            return
        }
        current?.stop()
        loadJob?.cancel()
        val gen = ++loadGen
        loadedKey = key
        busy = true
        error = null
        duration = 0L
        position = 0L
        loadJob = scope.launch {
            try {
                val audio = withContext(Dispatchers.IO) {
                    val plugin = PluginNovelBridge.of(pluginId) ?: throw ProviderException.upstream("插件未启用")
                    plugin.audio(bookId, chapterId, toneId)
                }
                if (gen != loadGen) return@launch
                tones = audio.tones.map { it.id to it.name }
                duration = audio.durationMs.coerceAtLeast(0L)
                val factory = OkHttpDataSource.Factory(mediaClient())
                    .setDefaultRequestProperties(audio.headers)
                val source = DefaultMediaSourceFactory(appContext)
                    .setDataSourceFactory(factory)
                    .createMediaSource(MediaItem.fromUri(audio.url))
                val p = ensurePlayer()
                p.setMediaSource(source)
                p.prepare()
                p.play()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (gen != loadGen) return@launch
                error = failure.message ?: "取音频失败"
                finish()
            }
        }
    }

    private fun finish(manual: Boolean = false) {
        playing = false
        busy = false
        AppAudioArbiter.release(AppAudioArbiter.Owner.NOVEL_AUDIO,
            inForeground = !manual && AppAudioArbiter.appInForeground, speaker = this)
    }

    fun stop() {
        loadJob?.cancel()
        loadGen++
        loadedKey = ""
        runCatching { player?.stop() }
        finish(manual = true)
    }

    fun pollPosition() {
        val p = player ?: return
        position = p.currentPosition.coerceAtLeast(0L)
        val d = p.duration
        if (d > 0) duration = d
    }

    fun release() {
        AppAudioArbiter.interruptionHooks.remove(this)
        loadJob?.cancel()
        loadGen++
        finish()
        runCatching { player?.release() }
        player = null
        playing = false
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
    LaunchedEffect(state) {
        while (true) {
            state.pollPosition()
            kotlinx.coroutines.delay(500)
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(chapterTitle, color = c.secondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(c.accentSoft)
                    .clickable { state.toggle(pluginId, bookId, chapterId, toneId) }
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
                        if (id != toneId && state.playing) state.toggle(pluginId, bookId, chapterId, id)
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
    }
}
