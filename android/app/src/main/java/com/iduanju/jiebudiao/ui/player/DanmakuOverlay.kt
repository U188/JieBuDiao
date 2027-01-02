package com.iduanju.jiebudiao.ui.player

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.*
import com.iduanju.jiebudiao.core.live.LiveDanmaku
import com.iduanju.jiebudiao.core.live.LiveDanmakuBridge
import com.iduanju.jiebudiao.core.plugin.PluginVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil

private data class DanmakuPreviewSample(
    val text: String,
    val color: Color,
    val phaseOffset: Double,
)

private val PREVIEW_SAMPLES = listOf(
    DanmakuPreviewSample("前方高能！名场面来了", Color.White, 0.14),
    DanmakuPreviewSample("这段演技太绝了", Color.White, 0.34),
    DanmakuPreviewSample("彩色弹幕效果预览", Color(0xFFFFC857), 0.52),
    DanmakuPreviewSample("节奏好紧凑根本停不下来", Color.White, 0.70),
    DanmakuPreviewSample("字号与透明度实时预览", Color.White, 0.86),
)

private data class DanmakuSpriteKey(
    val text: String,
    val badge: String,
    val bold: Boolean,
    val colorArgb: Int,
)

private class DanmakuSprite(
    val bitmap: ImageBitmap,
    val widthPx: Int,
    val heightPx: Int,
)

/**
 * Bounded LRU bitmap sprite cache for high-FPS Android danmaku.
 * Rasterizes each unique comment (stroke + fill + optional ×N badge) ONCE on Android's native Canvas so every
 * 60/90/120 Hz draw pass emits a single GPU `drawImage` per visible comment with zero per-frame shaping or shadow shaders.
 */
private class DanmakuSpriteCache(
    private val fontPx: Float,
    private val badgeGapPx: Float,
    private val maxEntries: Int = 160,
    private val live: Boolean = false,
) {
    private val cache = object : LinkedHashMap<DanmakuSpriteKey, DanmakuSprite>(maxEntries + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<DanmakuSpriteKey, DanmakuSprite>?): Boolean =
            !live && size > maxEntries
    }

    // A room can continuously supply unique, very wide strings. Count pixels as well as entries.
    private var livePixels = 0L
    private val strokeWidthPx = (fontPx * 0.14f).coerceIn(2.2f, 5.5f)
    private val padPx = ceil(strokeWidthPx + 2f).toInt()
    private val normalTypeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    private val boldTypeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        strokeWidth = strokeWidthPx
        color = android.graphics.Color.argb(215, 0, 0, 0)
        textSize = fontPx
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textSize = fontPx
    }
    private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        strokeWidth = (strokeWidthPx * 0.85f).coerceAtLeast(2.0f)
        color = android.graphics.Color.argb(215, 0, 0, 0)
        textSize = fontPx * 0.8f
        typeface = boldTypeface
    }
    private val badgeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textSize = fontPx * 0.8f
        typeface = boldTypeface
        color = android.graphics.Color.rgb(0xFF, 0xB3, 0x47)
    }

    fun getOrRender(text: String, badge: String, bold: Boolean, colorArgb: Int): DanmakuSprite? {
        val key = DanmakuSpriteKey(text, badge, bold, colorArgb)
        cache[key]?.let { return it }

        val tf = if (bold) boldTypeface else normalTypeface
        strokePaint.typeface = tf
        fillPaint.typeface = tf
        fillPaint.color = colorArgb

        val fm = fillPaint.fontMetrics
        val textW = fillPaint.measureText(text)
        val badgeW = if (badge.isNotEmpty()) badgeFillPaint.measureText(badge) else 0f
        val extraBadgeW = if (badge.isNotEmpty()) badgeGapPx + badgeW else 0f
        val contentH = fm.descent - fm.ascent

        val bmpW = ceil(textW + extraBadgeW).toInt().coerceAtLeast(1) + padPx * 2
        val bmpH = ceil(contentH).toInt().coerceAtLeast(1) + padPx * 2
        if (live) {
            val pixels = bmpW.toLong() * bmpH
            if (pixels > 1024 * 1024 || bmpW > 8192) return null
            val oldest = cache.values.iterator()
            while (cache.size >= maxEntries || livePixels + pixels > 4L * 1024 * 1024) {
                val evicted = oldest.next()
                livePixels -= evicted.widthPx.toLong() * evicted.heightPx
                oldest.remove()
            }
            livePixels += pixels
        }
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val baselineY = padPx - fm.ascent

        canvas.drawText(text, padPx.toFloat(), baselineY, strokePaint)
        canvas.drawText(text, padPx.toFloat(), baselineY, fillPaint)
        if (badge.isNotEmpty()) {
            val bx = padPx + textW + badgeGapPx
            val bfm = badgeFillPaint.fontMetrics
            val badgeBaseline = (bmpH - (bfm.descent - bfm.ascent)) * 0.5f - bfm.ascent
            canvas.drawText(badge, bx, badgeBaseline, badgeStrokePaint)
            canvas.drawText(badge, bx, badgeBaseline, badgeFillPaint)
        }

        val sprite = DanmakuSprite(bmp.asImageBitmap(), bmpW, bmpH)
        cache[key] = sprite
        return sprite
    }

    fun clear() {
        cache.clear()
        livePixels = 0L
    }
}

private data class DanmakuPreparedLayout(
    val placed: List<DanmakuLayout.Placed> = emptyList(),
    val colorArgb: IntArray = IntArray(0),
)

@Composable
private fun prepareVodComments(
    raw: List<HGDanmaku>,
    blockWords: List<String>,
    mergeDuplicates: Boolean,
): List<HGDanmaku> {
    if (raw.isEmpty() || (blockWords.isEmpty() && !mergeDuplicates)) return raw
    val result = remember(raw, blockWords, mergeDuplicates) { mutableStateOf<List<HGDanmaku>>(emptyList()) }
    LaunchedEffect(result) {
        result.value = withContext(Dispatchers.Default) {
            val filtered = if (blockWords.isEmpty()) raw else raw.filter { item ->
                ensureActive()
                val display = DanmakuText.display(item.text)
                blockWords.none { word ->
                    item.text.contains(word, ignoreCase = true) || display.contains(word, ignoreCase = true)
                }
            }
            if (mergeDuplicates) DanmakuMerger.merge(filtered) { ensureActive() } else filtered
        }
    }
    return result.value
}

private fun buildDanmakuLayout(
    prepared: List<HGDanmaku>,
    rows: Int,
    widthDp: Float,
    fontSp: Float,
    duration: Double,
    likesPriority: Boolean,
): DanmakuPreparedLayout {
    if (prepared.isEmpty() || widthDp <= 0f) return DanmakuPreparedLayout()
    val placed = DanmakuLayout.layout(prepared, rows, widthDp, fontSp, duration, likesPriority)
    val colors = IntArray(placed.size) { idx ->
        runCatching { android.graphics.Color.parseColor(placed[idx].item.color) }
            .getOrDefault(android.graphics.Color.WHITE)
    }
    return DanmakuPreparedLayout(placed, colors)
}

private fun liveSeconds() = System.nanoTime() / 1e9

/** Mutate only on the collector thread. Publish bursts together, and sleep indefinitely in empty rooms. */
@Composable
private fun liveWindow(seriesId: String, config: LiveDanmaku, enabled: Boolean): State<List<HGDanmaku>> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val items = remember(seriesId, config, enabled, lifecycle) { mutableStateOf<List<HGDanmaku>>(emptyList()) }
    if (enabled) LaunchedEffect(seriesId, config, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val window = ArrayDeque<HGDanmaku>()
            val changed = Channel<Unit>(Channel.CONFLATED)
            val publish = launch {
                while (isActive) {
                    val oldest = window.firstOrNull()
                    if (oldest == null) changed.receive()
                    else {
                        val remaining = (oldest.time + 16.0 - liveSeconds()) * 1000
                        withTimeoutOrNull(remaining.toLong().coerceAtLeast(1)) { changed.receive() }
                    }
                    delay(120)
                    changed.tryReceive()
                    val cutoff = liveSeconds() - 16.0
                    while (window.isNotEmpty() && window.first().time <= cutoff) window.removeFirst()
                    items.value = window.toList()
                }
            }
            try {
                val pluginId = PluginVideo.pluginId(seriesId)
                fun report(status: String) {
                    if (pluginId != null) IdjApp.instance.plugins.log(pluginId, "直播弹幕：$status")
                }
                LiveDanmakuBridge.messages(config, ::report).catch { report("接收停止") }.collect { message ->
                    if (window.size >= 480) window.removeFirst()
                    window.addLast(message)
                    changed.trySend(Unit)
                }
            } finally {
                publish.cancel()
                items.value = emptyList()
            }
        }
    }
    return items
}

/** Keep existing lanes stable as old messages expire. Only new arrivals need text shaping and scheduling. */
private class LiveLanes {
    private var last: HGDanmaku? = null
    private val visible = mutableListOf<DanmakuLayout.Placed>()
    private val duplicates = mutableMapOf<String, Int>()

    fun update(
        window: List<HGDanmaku>, blockWords: List<String>, merge: Boolean, rows: Int,
        width: Float, font: Float, duration: Double, likesPriority: Boolean,
    ): DanmakuPreparedLayout {
        val start = window.indexOfLast { it === last } + 1
        if (start == 0) visible.clear()
        last = window.lastOrNull()
        val cutoff = liveSeconds() - duration
        if (start == 0) duplicates.clear()
        val expired = visible.indexOfFirst { it.item.time > cutoff }.let { if (it < 0) visible.size else it }
        if (expired > 0) {
            visible.subList(0, expired).clear()
            val entries = duplicates.entries.iterator()
            while (entries.hasNext()) {
                val entry = entries.next()
                if (entry.value < expired) entries.remove() else entry.setValue(entry.value - expired)
            }
        }
        val tails = arrayOfNulls<DanmakuLayout.Placed>(rows)
        for (p in visible) tails[p.lane] = p
        for (i in start until window.size) {
            val item = window[i]
            if (item.time <= cutoff || width <= 0f) continue
            if (blockWords.isNotEmpty()) {
                val display = DanmakuText.display(item.text)
                if (blockWords.any { item.text.contains(it, true) || display.contains(it, true) }) continue
            }
            // Streaming duplicates update an existing badge, never restart its scroll or replay a dropped line.
            val key = if (merge) DanmakuMerger.normalize(item.text) else ""
            val match = if (key.isEmpty()) null else duplicates[key]
            if (match != null) {
                val old = visible[match]
                if (item.time - old.item.time <= 12.0) {
                    val merged = old.item.copy(count = old.item.count + 1)
                    val replacement = DanmakuLayout.layout(listOf(merged), 1, width, font, duration, likesPriority).single().copy(lane = old.lane)
                    visible[match] = replacement
                    if (tails[old.lane] === old) tails[old.lane] = replacement
                    continue
                }
            }
            val candidate = DanmakuLayout.layout(listOf(item), 1, width, font, duration, likesPriority).single()
            val lane = tails.indexOfFirst { prev ->
                prev == null || item.time - prev.item.time >= DanmakuLayout.requiredGap(prev.width, candidate.width, width, duration)
            }
            if (lane < 0) continue
            if (key.isNotEmpty()) duplicates[key] = visible.size
            val placed = candidate.copy(lane = lane)
            tails[lane] = placed
            visible.add(placed)
        }
        return DanmakuPreparedLayout(visible.toList(), IntArray(visible.size) { android.graphics.Color.parseColor(visible[it].item.color) })
    }
}

@Composable
private fun liveClock(end: Double?): DoubleState {
    val clock = remember { mutableDoubleStateOf(liveSeconds()) }
    LaunchedEffect(end) {
        if (end == null) return@LaunchedEffect
        clock.doubleValue = liveSeconds()
        while (isActive && clock.doubleValue < end) withFrameNanos { clock.doubleValue = liveSeconds() }
    }
    return clock
}

private fun List<DanmakuLayout.Placed>.firstUnexpired(time: Double, duration: Double): Int {
    var low = 0
    var high = size
    while (low < high) {
        val middle = (low + high) ushr 1
        if (this[middle].item.time + duration <= time) low = middle + 1 else high = middle
    }
    return low
}

@Composable
private fun mediaClock(player: Player, placed: List<DanmakuLayout.Placed>, duration: Double): DoubleState {
    val clockState = remember(player) { mutableDoubleStateOf(player.currentPosition / 1000.0) }
    var epoch by remember(player) { mutableIntStateOf(0) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)) {
                    clockState.doubleValue = player.currentPosition / 1000.0
                    epoch++
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME) epoch++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    // Smooth VSync-interpolated media clock anchored to ExoPlayer position so 90/120Hz phones never micro-stutter.
    // Completely idle (0 Hz) when paused or empty.
    LaunchedEffect(player, placed, duration, epoch) {
        var est = player.currentPosition / 1000.0
        var lastRaw = est
        var lastFrameNs = 0L
        var visibleUntil = Double.NEGATIVE_INFINITY
        clockState.doubleValue = est
        val rate = player.playbackParameters.speed.toDouble().coerceAtLeast(0.1)
        while (isActive && player.isPlaying) {
            if (est >= visibleUntil) {
                val next = placed.getOrNull(placed.firstUnexpired(est, duration)) ?: break
                val waitMs = ((next.item.time - est) * 1000 / rate).toLong()
                if (waitMs > 50) {
                    delay(waitMs - 32)
                    est = player.currentPosition / 1000.0
                    clockState.doubleValue = est
                    lastRaw = est
                    lastFrameNs = 0L
                    continue
                }
                visibleUntil = next.item.time + duration
            }
            withFrameNanos { frameNs ->
                val rawSec = player.currentPosition / 1000.0
                if (!player.isPlaying || lastFrameNs == 0L) {
                    est = rawSec
                    lastRaw = rawSec
                    lastFrameNs = frameNs
                } else {
                    val dt = (frameNs - lastFrameNs).coerceIn(0L, 100_000_000L) / 1_000_000_000.0
                    lastFrameNs = frameNs
                    est += dt * rate
                    if (abs(rawSec - lastRaw) > 0.001) {
                        val drift = abs(rawSec - est)
                        est = if (drift > 0.35) rawSec else est + (rawSec - est) * 0.22
                        lastRaw = rawSec
                    } else if (est > rawSec + 0.35) {
                        est = rawSec + 0.35
                    }
                }
                clockState.doubleValue = est
            }
        }
    }

    return clockState
}

@Composable
private fun vodWindow(
    seriesId: String, vid: String, externalUrl: String?, externalLan: Boolean,
    externalEndpointPluginId: String?, onStatus: (String) -> Unit,
): List<HGDanmaku> {
    // Episode ids can repeat across seasons. Include the owning series and
    // source address so auto-next never reuses the previous season's bullets.
    var raw by remember(seriesId, vid, externalUrl, externalEndpointPluginId) { mutableStateOf<List<HGDanmaku>>(emptyList()) }
    LaunchedEffect(seriesId, vid, externalUrl, externalEndpointPluginId) {
        raw = emptyList()
        if (vid.isEmpty() || (externalUrl == null && !seriesId.all { it.isDigit() } && !PluginVideo.isPlugin(seriesId))) {
            return@LaunchedEffect
        }
        onStatus("弹幕加载中…")
        val r = withContext(Dispatchers.IO) {
            when {
                externalUrl != null -> ExternalDanmaku.fetch(externalUrl, externalLan, externalEndpointPluginId)
                PluginVideo.isPlugin(seriesId) -> PluginDanmaku.fetch(seriesId, vid)
                else -> DanmakuPrefs.client.fetch(seriesId, vid)
            }
        }
        raw = r.items
        onStatus(if (r.items.isEmpty()) r.notice else r.notice.ifEmpty { "本集 ${r.items.size} 条" })
    }

    return raw
}

/** Scrolling bullet-comment layer synced to the player clock (iOS DanmakuOverlay). Never intercepts touches. */
@Composable
fun DanmakuOverlay(
    player: Player,
    seriesId: String,
    vid: String,
    laneTop: Dp,
    bottomLimit: Dp,
    previewActive: Boolean = false,
    /** Comments address delivered by the stream itself (TVBox); wins over the official 红果 comments. */
    externalUrl: String? = null,
    externalLan: Boolean = true,
    externalEndpointPluginId: String? = null,
    liveConfig: LiveDanmaku? = null,
    liveEnabled: Boolean = false,
    onStatus: (String) -> Unit,
) {
    val live = liveConfig?.let { liveWindow(seriesId, it, liveEnabled) }
    val raw = if (live == null) vodWindow(seriesId, vid, externalUrl, externalLan, externalEndpointPluginId, onStatus) else emptyList()
    val areaFraction = DanmakuPrefs.areaFraction
    val fontSp = DanmakuPrefs.fontSp
    val duration = DanmakuPrefs.durationSec
    val avoidSubtitle = DanmakuPrefs.avoidSubtitle
    val blockColor = DanmakuPrefs.blockColor
    val mergeDuplicates = DanmakuPrefs.mergeDuplicates
    val likesPriority = DanmakuPrefs.likesPriority
    val blockWords = DanmakuPrefs.blockWords
    val prepared = prepareVodComments(raw, blockWords, mergeDuplicates)

    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    val currentDuration by rememberUpdatedState(duration)
    val previewPhaseState = remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(previewActive) {
        if (!previewActive) return@LaunchedEffect
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { frameNs ->
                val dtSec = if (lastNs == 0L) 0.0 else (frameNs - lastNs).coerceIn(0L, 100_000_000L) / 1_000_000_000.0
                lastNs = frameNs
                previewPhaseState.doubleValue = (previewPhaseState.doubleValue + dtSec / currentDuration) % 1.0
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wPx = with(density) { maxWidth.toPx() }
        val fontPx = with(density) { fontSp.sp.toPx() }
        val badgeGapPx = with(density) { 4.dp.toPx() }
        val laneH = fontSp * 1.55f
        val availableH = (maxHeight - laneTop).value.coerceAtLeast(0f)
        val subtitleGuard = if (avoidSubtitle) maxOf(maxHeight.value * 0.18f, 72f) else 0f
        val baseBottom = minOf(bottomLimit.value, maxHeight.value * 0.08f)
        val bottomReserve = if (avoidSubtitle) maxOf(subtitleGuard, baseBottom) else baseBottom
        val usableH = (availableH - bottomReserve).coerceAtLeast(laneH)
        val maxRows = (usableH / laneH).toInt().coerceIn(1, 40)
        val targetH = (availableH * areaFraction).coerceAtMost(usableH).coerceAtLeast(laneH)
        val rows = (targetH / laneH).toInt().coerceIn(1, maxRows)

        val layoutData = if (live != null) key(live, rows, maxWidth, fontSp, duration, blockWords, mergeDuplicates, likesPriority) {
            val width = maxWidth.value
            if (live.value.isEmpty()) {
                DanmakuPreparedLayout()
            } else {
                val data by produceState(DanmakuPreparedLayout(), live) {
                    val lanes = LiveLanes()
                    snapshotFlow { live.value }.collect { batch ->
                        value = if (batch.isEmpty()) DanmakuPreparedLayout() else withContext(Dispatchers.Default) {
                            lanes.update(batch, blockWords, mergeDuplicates, rows, width, fontSp, duration, likesPriority)
                        }
                    }
                }
                if (previewActive) DanmakuPreparedLayout() else data
            }
        } else if (prepared.size <= 250) {
            remember(prepared, rows, maxWidth, fontSp, duration, likesPriority) {
                buildDanmakuLayout(prepared, rows, maxWidth.value, fontSp, duration, likesPriority)
            }
        } else {
            val data = remember(prepared) { mutableStateOf(DanmakuPreparedLayout()) }
            LaunchedEffect(data, maxWidth, rows, fontSp, duration, likesPriority) {
                data.value = withContext(Dispatchers.Default) {
                    buildDanmakuLayout(prepared, rows, maxWidth.value, fontSp, duration, likesPriority)
                }
            }
            data.value
        }
        val placed = layoutData.placed
        val colorArgb = layoutData.colorArgb
        if (placed.isEmpty() && !previewActive) return@BoxWithConstraints

        val clockState = if (live == null) mediaClock(player, placed, duration)
            else liveClock(placed.lastOrNull()?.item?.time?.plus(duration))
        val spriteCache = remember(fontPx, badgeGapPx, live) { DanmakuSpriteCache(fontPx, badgeGapPx, live = live != null) }
        DisposableEffect(spriteCache) { onDispose { spriteCache.clear() } }

        val areaLabel = DanmakuPrefs.AREA_LABELS[DanmakuPrefs.areaLevel.coerceIn(0, 4)]
        val guideText = "弹幕显示区域 · $areaLabel"
        val guideStyle = remember { TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium) }
        val guideLayout = remember(guideText, previewActive) {
            if (previewActive) measurer.measure(guideText, guideStyle) else null
        }
        val dashEffect = remember(density) {
            with(density) { PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f) }
        }

        val previewLanes = remember(rows) {
            intArrayOf(0, rows / 4, rows / 2, 3 * rows / 4, rows - 1)
        }
        Canvas(Modifier.fillMaxSize()) {
            val opacity = DanmakuPrefs.opacity
            val t = clockState.doubleValue
            val laneTopPx = laneTop.toPx()
            val laneHPx = laneH.dp.toPx()

            if (previewActive) {
                val areaHeightPx = rows * laneHPx
                drawRect(
                    color = Color.White.copy(alpha = 0.06f),
                    topLeft = Offset(0f, laneTopPx),
                    size = Size(size.width, areaHeightPx),
                )
            }

            var i = placed.firstUnexpired(t, duration)
            while (i < placed.size) {
                val idx = i
                val p = placed[idx]
                if (p.item.time > t) break
                i++
                val elapsed = t - p.item.time
                if (elapsed < 0 || elapsed >= duration || p.lane >= rows) continue
                val merged = p.item.count > 1
                val argb = if (blockColor) android.graphics.Color.WHITE else colorArgb[idx]
                val sprite = spriteCache.getOrRender(
                    text = p.text,
                    badge = if (merged) p.badge else "",
                    bold = merged || p.item.likes >= 50,
                    colorArgb = argb,
                ) ?: continue
                val travelW = maxOf(p.width.dp.toPx(), sprite.widthPx.toFloat())
                val x = wPx - (elapsed / duration).toFloat() * (wPx + travelW)
                val y = laneTopPx + laneHPx / 2f + p.lane * laneHPx
                drawImage(
                    image = sprite.bitmap,
                    topLeft = Offset(x, y - sprite.heightPx / 2f),
                    alpha = opacity,
                )
            }

            if (previewActive) {
                val previewPhase = previewPhaseState.doubleValue
                PREVIEW_SAMPLES.forEachIndexed { idx, sample ->
                    val argb = if (blockColor) android.graphics.Color.WHITE else sample.color.toArgb()
                    val sprite = spriteCache.getOrRender(sample.text, "", bold = false, colorArgb = argb) ?: return@forEachIndexed
                    val progress = ((previewPhase + sample.phaseOffset) % 1.0).toFloat()
                    val x = wPx - progress * (wPx + sprite.widthPx)
                    val y = laneTopPx + laneHPx / 2f + previewLanes[idx] * laneHPx
                    drawImage(
                        image = sprite.bitmap,
                        topLeft = Offset(x, y - sprite.heightPx / 2f),
                        alpha = opacity,
                    )
                }

                val areaBottomPx = laneTopPx + rows * laneHPx
                drawLine(
                    color = Color.White.copy(alpha = 0.45f),
                    start = Offset(0f, areaBottomPx),
                    end = Offset(size.width, areaBottomPx),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = dashEffect,
                )
                guideLayout?.let { label ->
                    val padH = 10.dp.toPx()
                    val padV = 4.dp.toPx()
                    val pillW = label.size.width + padH * 2f
                    val pillH = label.size.height + padV * 2f
                    val pillX = (size.width - pillW) / 2f
                    val maxPillY = (size.height - pillH - 4.dp.toPx()).coerceAtLeast(laneTopPx + 2.dp.toPx())
                    val pillY = (areaBottomPx - pillH / 2f).coerceIn(laneTopPx + 2.dp.toPx(), maxPillY)
                    val radius = CornerRadius(pillH / 2f, pillH / 2f)
                    drawRoundRect(
                        color = Color(0xFF14161B).copy(alpha = 0.78f),
                        topLeft = Offset(pillX, pillY),
                        size = Size(pillW, pillH),
                        cornerRadius = radius,
                    )
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.35f),
                        topLeft = Offset(pillX, pillY),
                        size = Size(pillW, pillH),
                        cornerRadius = radius,
                        style = Stroke(width = 0.8.dp.toPx()),
                    )
                    drawText(
                        label,
                        color = Color.White.copy(alpha = 0.92f),
                        topLeft = Offset(pillX + padH, pillY + padV),
                    )
                }
            }
        }
    }
}
