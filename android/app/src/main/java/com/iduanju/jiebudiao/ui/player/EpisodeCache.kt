package com.iduanju.jiebudiao.ui.player

import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGEpisode
import com.iduanju.jiebudiao.core.hongguo.HGResolvedVideo
import com.iduanju.jiebudiao.core.hongguo.HGStream
import com.iduanju.jiebudiao.core.hongguo.HGStreamKind
import com.iduanju.jiebudiao.core.hongguo.HGSubtitle
import com.iduanju.jiebudiao.core.tvbox.TVBoxId
import com.iduanju.jiebudiao.core.util.replaceAtomically
import com.iduanju.jiebudiao.data.Catalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * A ready-to-open episode: a decrypted local file, a decrypting stream (`idjcenc://`), a local playlist or a direct
 * address. [kind] null = let the player infer it.
 */
data class Playable(
    val uri: String, val quality: String?, val codec: String, val encrypted: Boolean, val hls: Boolean = false,
    val headers: Map<String, String> = emptyMap(), val note: String? = null,
    val kind: MediaKind? = null, val subtitles: List<HGSubtitle> = emptyList(), val live: Boolean = false,
    /** [kind] came from the response, not from the address. */
    val sniffed: Boolean = false,
    /** May lead into the local network. */
    val lan: Boolean = true,
    /** Plugin-declared parallel Range fetching (0 = off). */
    val parallelConnections: Int = 0,
    val parallelBlockBytes: Int = 0,
    /**
     * Adaptive ceiling for [parallelConnections] ([AdaptiveConnections.ceilingFor] on the
     * raw plugin declaration, computed in [EpisodeCache.open]): declared counts are
     * honoured up to 96 (declared 48 caps at 48, 96 at 96, declared 6 caps at 6,
     * never pulled up), the undeclared default path keeps its historic ceiling
     * of 8. Carried separately because the effective
     * connection count alone cannot distinguish undeclared (effective 4, ceiling 8)
     * from a declared 4 (ceiling 4). 0 = unset (local/decrypting paths, or a Playable
     * built outside [EpisodeCache.open]); consumers then derive the historic ceiling
     * from [parallelConnections].
     */
    val parallelCeiling: Int = 0,
    /** Stream bitrate in bits per second ([StartupBitratePolicy.estimateBitrateBps]); 0 = unknown. */
    val bitrateBps: Long = 0,
    /**
     * Parallel Range connections playback should start at ([StartupBitratePolicy.startupLimitFor]);
     * only meaningful when [parallelConnections] > 1. 0 = no startup override (local/decrypting paths).
     */
    val startupConnections: Int = 0,
    /** Measured sniff time in [EpisodeCache.open] (0 = guess hit / CENC); null = not measured (e.g. from disk). */
    val sniffMs: Long? = null,
    /** Measured local-playlist preparation time; set only when an HLS VOD playlist attempt ran. */
    val plMs: Long? = null,
    /** The stream is a preview/incomplete fragment (HGStream.preview), not a whole episode. */
    val preview: Boolean = false,
    /**
     * [kind] is only a fallback: sniffing threw, so the main resource may really be a
     * manifest wearing a progressive label. Such a resource must not be disk-cached
     * under any key until a sniff actually identifies it (see
     * [PlaybackCacheKeys.isManifestRequest]).
     */
    val kindUnknown: Boolean = false,
    /**
     * Stable playback cache key (C4, [PlaybackCacheKeys.episodeKey]): identifies the episode
     * stream across signed-URL refreshes so disk and memory caches survive re-resolves.
     * Null = legacy behaviour (cache key is the URL itself).
     */
    val cacheKey: String? = null,
    /**
     * Plugin id when this stream came from a plugin vid. Playback/download
     * paths are fully allowed, so attribution no longer gates any fetch; it is
     * carried for callers that still key behaviour off it, and [lan] keeps the
     * stream's own semantics.
     */
    val endpointPluginId: String? = null,
    /** Exact origin of a registered HGStream Python proxy (scheme, host, port). */
    val pythonProxyOrigin: String? = null,
    val declaredParallelRange: Boolean = false,
    val sourceVid: String? = null,
) {
    internal val rangePlayback = if (declaredParallelRange) RangePlayback() else null
}

internal object StartupBitratePolicy {
    /** At or above this bitrate a stream starts at the connection maximum. */
    const val HIGH_BITRATE_BPS = 2_000_000L

    /**
     * The stream's bitrate in bits per second: the declared bitrate when the source
     * provides one, else file size over duration, else 0 (unknown).
     */
    fun estimateBitrateBps(sizeBytes: Long, durationSec: Int, declaredBitrate: Int): Long = when {
        declaredBitrate > 0 -> declaredBitrate.toLong()
        sizeBytes > 0 && durationSec > 0 -> sizeBytes * 8 / durationSec
        else -> 0L
    }

    /**
     * Parallel connections to start at for [bitrateBps] under adaptive [ceiling]:
     * unknown (<= 0) or high bitrate starts at the maximum, low bitrate at the normal
     * start count; the ceiling clamps both.
     */
    fun startupLimitFor(bitrateBps: Long, ceiling: Int): Int =
        if (bitrateBps <= 0L || bitrateBps >= HIGH_BITRATE_BPS) minOf(AdaptiveConnections.MAX_CONNECTIONS, ceiling)
        else minOf(AdaptiveConnections.START_CONNECTIONS, ceiling)
}

/**
 * Playback cache-key space (C4). Keys must be stable across re-resolves of the same episode
 * stream: signed URLs rotate, and the streamId ordinal (`p$i`) is not stable across resolves,
 * so neither may enter the key. The key is built from the episode id plus the stream's
 * quality/codec/dimensions/size and a file identity taken from the URL (path plus the
 * non-volatile query parameters). The file identity always enters the key: without it, two
 * different encodes sharing vid/quality/codec/dimensions/size — or two files distinguished
 * only by query on a generic path — would share one key and SimpleCache would splice their
 * spans by position. Host and signature parameters stay out, so a signed-URL refresh (or a
 * CDN host rotation) for the same file still hits the same key.
 */
internal object PlaybackCacheKeys {
    fun episodeKey(vid: String, stream: HGStream): String {
        val base = "$vid|${stream.quality.orEmpty()}|${stream.codec}|${stream.width}|${stream.height}|${stream.sizeBytes}"
        return "idj1:" + md5(base + "|" + md5(fileIdentity(stream.url)))
    }

    /**
     * The episode key for a stream of [kind], or null when the kind must not carry one.
     * Only a progressive main resource may be written through under the stable episode
     * key: an HLS/DASH/SmoothStreaming manifest cached under a stable key would survive
     * its signed segment URLs and replay with expired segment addresses. A
     * sniff-failure fallback ([kindUnknown]) carries no key either: the resource may
     * be an extensionless manifest, and caching it under the episode key would poison
     * every later re-resolve of the episode.
     */
    fun episodeKeyForKind(vid: String, stream: HGStream, kind: MediaKind?, kindUnknown: Boolean = false): String? =
        if (kind == MediaKind.Progressive && !kindUnknown) episodeKey(vid, stream) else null

    /** URL without query/fragment: the stable path part of a signed address. */
    fun urlPath(url: String): String = url.substringBefore('?').substringBefore('#')

    /**
     * File identity of [url] for keying: the path (scheme/host excluded, so CDN host
     * rotation keeps the key) plus the query parameters that identify the file. Volatile
     * signing/expiry parameters are dropped so a signature refresh keeps the key; every
     * other parameter stays, so files distinguished only by query do not collide. When
     * in doubt a parameter is kept — a needless key change costs a cache miss, a dropped
     * file-identifying parameter costs spliced, corrupt playback.
     */
    fun fileIdentity(url: String): String {
        val noFragment = url.substringBefore('#')
        val pathPart = noFragment.substringBefore('?')
        val afterScheme = pathPart.substringAfter("://", pathPart)
        val path = if (afterScheme === pathPart) pathPart else "/" + afterScheme.substringAfter('/', "")
        val query = noFragment.substringAfter('?', "")
        val stable = query.split('&').filter { it.isNotEmpty() }.mapNotNull { pair ->
            val name = pair.substringBefore('=')
            if (isVolatileParam(name)) null else pair
        }.sorted()
        return if (stable.isEmpty()) path else path + "?" + stable.joinToString("&")
    }

    private val volatileParams = setOf(
        "sig", "sign", "signature", "token", "access_token", "auth", "auth_key", "authkey",
        "expires", "expire", "exp", "expiry", "deadline", "timestamp", "ts", "t",
        "wssecret", "wstime", "policy", "credential", "session", "key-pair-id",
    )

    private fun isVolatileParam(name: String): Boolean {
        val n = name.lowercase()
        return n in volatileParams || "signature" in n || n.startsWith("x-amz-") || n.startsWith("x-goog-") ||
            n.startsWith("q-sign-") || n.startsWith("q-key-")
    }

    /** Playlist/manifest addresses (HLS, DASH, SmoothStreaming), by path or query hint. */
    fun isManifestUri(uri: String): Boolean {
        val path = uri.substringBefore('#').substringBefore('?').lowercase()
        when (path.substringAfterLast('/').substringAfterLast('.', "")) {
            "m3u8", "m3u", "mpd", "ism", "isml" -> return true
        }
        if (path.endsWith("/manifest") && ".ism" in path) return true
        val query = uri.substringAfter('?', "").substringBefore('#').lowercase()
        return ".m3u8" in query || "type=m3u8" in query || "format=m3u8" in query || ".mpd" in query
    }

    /**
     * Whether one request must bypass the disk cache entirely — neither read from it
     * nor written through to it. Manifests are mutable indexes into segment URLs
     * whose signatures expire: a manifest cached under a stable (unsigned) URL is
     * replayed on the next play, its segments answer 403, the error policy does not
     * retry 4xx, and a re-resolve returns the same stable manifest URL and hits the
     * same stale copy again. Merely keeping manifests off the episode key (see
     * [cacheKeyFor]) does not prevent that; only bypassing the cache does. A request
     * is a manifest request when its URI looks like one ([isManifestUri]), when it
     * is the main resource of a manifest kind (the extensionless playlist a sniff
     * identified by content), when it is the main resource of a sniff-failure
     * fallback ([kindUnknown] — possibly an extensionless manifest), or when it is
     * a sub-request of a manifest source that is not positively a media
     * segment/key/subtitle (a variant playlist may be extensionless too; bypassing
     * an unidentifiable segment costs a cache miss, caching a playlist costs
     * playback).
     */
    fun isManifestRequest(uri: String, targetUrl: String?, mainKind: MediaKind?, kindUnknown: Boolean = false): Boolean {
        if (isManifestUri(uri)) return true
        val manifestKind = mainKind == MediaKind.Hls || mainKind == MediaKind.Dash || mainKind == MediaKind.Ss
        if (uri == targetUrl) return manifestKind || kindUnknown
        return manifestKind && !isCacheableSegmentUri(uri)
    }

    /** Segment/key/subtitle addresses by extension; anything else under a manifest source may be a playlist. */
    fun isCacheableSegmentUri(uri: String): Boolean {
        val ext = uri.substringBefore('#').substringBefore('?').lowercase().substringAfterLast('/').substringAfterLast('.', "")
        return ext in segmentExtensions
    }

    private val segmentExtensions = setOf(
        "ts", "m2ts", "mts", "m4s", "mp4", "m4v", "mov", "mkv", "webm", "flv", "f4v",
        "aac", "mp3", "m4a", "flac", "ogg", "opus", "wav", "cmfv", "cmfa", "cmfs",
        "vtt", "webvtt", "srt", "ttml", "dfxp", "key", "bin",
    )

    /**
     * The cache key for one request: the episode key only for a progressive main resource
     * ([uri] == [targetUrl] and not a manifest) when one exists; everything else (HLS
     * segments, keys, or no episode key) keeps the default key (the URI), so segments
     * never collide with the main resource's key. Manifest requests never reach this
     * decision in playback — [isManifestRequest] bypasses the cache for them first;
     * the manifest branch here is defense in depth for any caller that does not.
     */
    fun cacheKeyFor(uri: String, targetUrl: String?, cacheKey: String?): String =
        if (!cacheKey.isNullOrEmpty() && uri == targetUrl && !isManifestUri(uri)) cacheKey else uri

    /**
     * The one CacheKeyFactory shared by playback reads (PlayerSources) and head warm-up
     * (MediaHeadCache.warm), so warm writes and playback reads always land on the same key.
     * Requests whose DataSpec carries an explicit key keep Media3's default handling.
     */
    fun keyFactory(targetUrl: String?, cacheKey: String?): androidx.media3.datasource.cache.CacheKeyFactory =
        androidx.media3.datasource.cache.CacheKeyFactory { spec ->
            val uri = spec.uri.toString()
            val key = cacheKeyFor(uri, targetUrl, cacheKey)
            if (key == uri) androidx.media3.datasource.cache.CacheKeyFactory.DEFAULT.buildCacheKey(spec) else key
        }

    private fun md5(s: String): String =
        java.security.MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

internal class VideoCacheEntry<Value>(val value: Value, val at: Long = android.os.SystemClock.elapsedRealtime()) {
    fun fresh(ttl: Long) = android.os.SystemClock.elapsedRealtime() - at < ttl
}

internal fun <Value> ConcurrentHashMap<String, VideoCacheEntry<Value>>.putRecent(
    key: String, value: Value, ttl: Long, limit: Int,
) = synchronized(this) {
    val entry = VideoCacheEntry(value)
    forEach { (id, hit) -> if (entry.at - hit.at >= ttl) remove(id, hit) }
    if (size >= limit && !containsKey(key)) {
        entries.minByOrNull { it.value.at }?.let { remove(it.key, it.value) }
    }
    this[key] = entry
}

/**
 * Resolving, opening and warming up episodes.
 *
 * - [resolve] keeps the provider's answer for a few minutes (signed addresses expire), so 画质 / 线路 switches and the
 *   next episode start without another round trip;
 * - [open] turns one stream into a [Playable]: ad-stripped local playlist for VOD HLS, decrypt-while-downloading for
 *   CENC, the address itself otherwise;
 * - [warm] prepares the next episode (resolve + first bytes), [preload] downloads an encrypted one completely.
 */
object EpisodeCache {
    private const val RESOLVE_TTL_MS = 3 * 60_000L
    private const val WARM_BYTES = 1_500_000L
    private const val CENC_WARM_BYTES = 2_000_000L

    private val work = SupervisorJob()
    private val scope = CoroutineScope(work + Dispatchers.IO)

    private suspend fun <Result> cacheTask(block: suspend CoroutineScope.() -> Result): Result {
        currentCoroutineContext().ensureActive()
        val task = scope.async(block = block)
        return try { task.await() } finally { task.cancel() }
    }
    private val resolved = ConcurrentHashMap<String, VideoCacheEntry<HGResolvedVideo>>()
    private class Resolving(val vid: String, val task: Deferred<HGResolvedVideo>)
    private val resolving = ConcurrentHashMap<String, Resolving>()
    private val inflight = ConcurrentHashMap<String, Deferred<Playable>>()
    /** Opened Playables by vid. Presence means "opened", not "head bytes downloaded" — see [warmTracker]. */
    private val ready = ConcurrentHashMap<String, VideoCacheEntry<Playable>>()
    /** Head-byte warm-up progress per vid; gates the startup-log `ready` label. */
    private val warmTracker = WarmTracker()
    /** Decrypted episodes on disk by vid, so a re-watch needs no network at all. */
    private val disk = ConcurrentHashMap<String, File>()
    @Volatile private var indexed = false
    private val firstFrames = object : android.util.LruCache<String, android.graphics.Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap): Int = value.allocationByteCount
    }
    private var firstFrameGeneration = 0L

    internal fun trimMemory() {
        if (!PlayerSession.hasActiveSession) CencStore.focus(null)
        synchronized(firstFrames) {
            firstFrameGeneration++
            firstFrames.evictAll()
        }
        ready.clear()
        resolved.clear()
        SharedRangeBlockCache.trimMemory()
    }
    private val done = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** vids whose encrypted file is now complete on disk (seek thumbnails can be read from it). */
    val completed: SharedFlow<String> get() = done

    /** Where the app's own playlists and decrypted episodes live. */
    val folder: String by lazy { dir().canonicalPath + File.separator }
    private fun dir(): File = File(IdjApp.instance.cacheDir, "hg-play").apply { mkdirs() }

    internal fun diskBytes(): Long = dir().walkTopDown().filter { it.isFile }.sumOf { it.length() } + MediaHeadCache.diskBytes()
    /** TVBox ids may be whole addresses: long ones keep a readable head and a hash, so names stay short and distinct. */
    private fun safeName(vid: String) = vid.replace(Regex("[^A-Za-z0-9_-]"), "_").let { if (it.length <= 80) it else it.take(47) + "-" + md5(vid) }
    private fun safePart(s: String?) = s.orEmpty().replace(Regex("[^A-Za-z0-9_-]"), "").take(24).ifEmpty { "q" }
    internal fun md5(s: String): String = java.security.MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun key(ep: HGEpisode) = ep.vid + "|" + (ep.media?.hashCode() ?: 0)

    /** Plugin id of a plugin episode vid (`plugin:<id>:<b64>:<b64>`, PluginVideo.parseEp), or null. */
    private fun pluginIdOf(vid: String): String? {
        val parts = vid.split(":")
        return if (parts.size == 4 && parts[0] == "plugin" && parts[1].isNotEmpty()) parts[1] else null
    }

    // ── lookup ──────────────────────────────────────────────────────────────────────────────────────────

    /** Off the main thread, once: what earlier sessions left on disk. */
    @Synchronized fun index() {
        if (indexed) return
        indexed = true
        val now = System.currentTimeMillis()
        dir().listFiles()?.forEach { f ->
            when {
                f.name.endsWith(".part") && now - f.lastModified() > 10 * 60_000L -> f.delete()
                f.name.endsWith(".mp4") && f.length() > 0 -> disk[f.name.substringBefore('.')] = f
                f.name.endsWith(".m3u8") && now - f.lastModified() > 24 * 3600_000L -> f.delete()
            }
        }
    }

    suspend fun clear(): Boolean {
        if (PlayerSession.hasActiveSession) return false
        val pending = work.children.toList()
        pending.forEach { it.cancel() }
        pending.joinAll()
        return clearFiles()
    }

    @Synchronized private fun clearFiles(): Boolean {
        if (PlayerSession.hasActiveSession || work.children.any() || !CencStore.clearIfIdle()) return false
        ready.clear()
        resolved.clear()
        disk.clear()
        warmTracker.clear()
        SharedRangeBlockCache.clearCompleted()
        val mediaCleared = MediaHeadCache.clear()
        val files = dir().listFiles() ?: return false
        var cleared = mediaCleared
        for (file in files) if (!file.deleteRecursively()) cleared = false
        synchronized(firstFrames) { firstFrames.evictAll() }
        return cleared
    }

    /** Zero-latency lookup: a complete local file, or something opened a moment ago. */
    fun peek(vid: String): Playable? {
        ready[vid]?.let { hit ->
            val p = hit.value
            if (p.uri.startsWith("/")) {
                if ((!p.hls || hit.fresh(RESOLVE_TTL_MS)) && File(p.uri).length() > 0) return p
                ready.remove(vid, hit)
            } else if (p.uri.startsWith("$CENC_SCHEME://")) {
                val id = p.uri.removePrefix("$CENC_SCHEME://")
                val cf = CencStore.get(id)
                when {
                    cf == null || cf.isClosed -> ready.remove(vid, hit)
                    cf.complete && cf.target.length() > 0 -> {
                        val local = Playable(cf.target.absolutePath, p.quality, p.codec, true, subtitles = p.subtitles, sniffMs = p.sniffMs, plMs = p.plMs, preview = p.preview, bitrateBps = p.bitrateBps)
                        ready.replace(vid, hit, VideoCacheEntry(local))
                        return local
                    }
                    cf.isFailed || !hit.fresh(RESOLVE_TTL_MS) -> {
                        ready.remove(vid, hit)
                    }
                    else -> return p
                }
            } else if (hit.fresh(RESOLVE_TTL_MS)) return p else ready.remove(vid, hit)
        }
        val f = disk[safeName(vid)] ?: return null
        if (f.length() <= 0) { disk.remove(safeName(vid)); return null }
        val parts = f.name.removeSuffix(".mp4").split('.')
        return Playable(f.absolutePath, parts.getOrNull(1)?.takeIf { it != "q" }, parts.getOrNull(2).orEmpty(), true)
    }

    /** The streams of an episode that was already resolved and is still valid. */
    fun peekResolved(ep: HGEpisode): HGResolvedVideo? = resolved[key(ep)]?.takeIf { it.fresh(RESOLVE_TTL_MS) }?.value

    /** Decoded first video frame, for instant swipe-back and next-episode previews. */
    fun peekFirstFrame(vid: String): android.graphics.Bitmap? = synchronized(firstFrames) { firstFrames.get(vid) }

    /** Extract and cache frame 0 from a local video file off the main thread. */
    fun cacheFirstFrame(vid: String, localPath: String) {
        if (!localPath.startsWith("/")) return
        val generation = synchronized(firstFrames) {
            if (firstFrames.get(vid) != null) return
            firstFrameGeneration
        }
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(localPath)
            val bmp = if (android.os.Build.VERSION.SDK_INT >= 27) {
                r.getScaledFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 360, 640)
            } else {
                val width = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return
                val height = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return
                if (width <= 0 || height <= 0 || width.toLong() * height > 1280L * 720) return
                r.getFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            if (bmp != null) synchronized(firstFrames) {
                if (generation == firstFrameGeneration && File(localPath).isFile) firstFrames.put(vid, bmp)
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { r.release() }
        }
    }

    // ── resolve / open ──────────────────────────────────────────────────────────────────────────────────

    fun resolve(ep: HGEpisode, force: Boolean = false): Deferred<HGResolvedVideo> = synchronized(resolving) {
        Catalog.requireSource(ep.vid)
        val k = key(ep)
        if (force) {
            resolved.remove(k)
            resolving.remove(k)?.task?.cancel()
        } else {
            peekResolved(ep)?.let { return@synchronized CompletableDeferred(it) }
        }
        resolving[k]?.task?.takeIf { it.isActive } ?: scope.async(start = CoroutineStart.LAZY) {
            val r = if (TVBoxId.isTVBox(ep.vid)) runInterruptible { com.iduanju.jiebudiao.data.Catalog.resolve(ep, force) } else com.iduanju.jiebudiao.data.Catalog.resolve(ep, force)
            synchronized(resolving) {
                ensureActive()
                if (r.streams.isNotEmpty()) resolved.putRecent(k, r, RESOLVE_TTL_MS, 96)
            }
            r
        }.also { task ->
            val entry = Resolving(ep.vid, task)
            resolving[k] = entry
            task.invokeOnCompletion { resolving.remove(k, entry) }
            task.start()
        }
    }

    /** TVBox resolving occupies the site's one thread or a hidden page: what nobody is going to play any more ends at once. */
    fun abandon(keep: String?) { resolving.values.filter { it.vid != keep && TVBoxId.isTVBox(it.vid) }.forEach { it.task.cancel() } }

    /** [live] streams are always played from their own address: a rewritten playlist would be a snapshot. */
    suspend fun open(vid: String, s: HGStream, live: Boolean = false, forceSniff: Boolean = false, durationSec: Int = 0, onStatus: (String) -> Unit = {}): Playable = cacheTask {
        Catalog.requireSource(vid)
        // D2 pass-through: the stream's bitrate rides on every Playable this open returns.
        val bitrateBps = StartupBitratePolicy.estimateBitrateBps(s.sizeBytes, durationSec, s.bitrate)
        // Keep the Python proxy scope independent of ordinary plugin attribution.
        val endpointPluginId = pluginIdOf(vid)
        val pythonProxyOrigin = s.pythonProxyOrigin
        if (pythonProxyOrigin != null) {
            val origin = PythonProxyOrigin.parse(pythonProxyOrigin)
            val target = s.url.toHttpUrlOrNull()
            if (origin == null || target == null || !origin.matches(target)) throw java.io.IOException("Python proxy target escaped its registered origin")
        }
        val effLan = s.lan
        // CencStore has its own downloader without this origin scope. Python
        // playerContent currently returns clear media/HLS; fail closed here.
        if (pythonProxyOrigin != null && s.kind == HGStreamKind.mp4Cenc) throw java.io.IOException("Python 代理流不支持 CENC 下载")
        // CENC plays from a local/decrypting file: bitrate passes through, no parallel-Range startup limit applies.
        if (s.key.isNotEmpty() && s.kind == HGStreamKind.mp4Cenc) return@cacheTask openCenc(vid, s, endpointPluginId, effLan).copy(sniffMs = 0L, bitrateBps = bitrateBps, lan = effLan, endpointPluginId = endpointPluginId).also { StartupLog.recordSniff(vid, 0L, false, MediaKind.Progressive.name) }
        val sniffStart = StartupLog.now()
        var kind = if (forceSniff) null else MediaKinds.guess(s.url, s.format, s.kind)
        val sniffed = kind == null
        val rangeCandidate = !live && s.parallelConnections > 1 && s.sizeBytes !in 1..ParallelRangePolicy.SMALL_FILE_BYTES
        // A sniff that threw identifies nothing: the Progressive below is a guess, and
        // the resource may be an extensionless manifest. kindUnknown keeps it out of
        // the disk cache (no episode key, manifest bypass) until a sniff succeeds.
        var kindUnknown = false
        if (kind == null) kind = try {
            runInterruptible {
                MediaKinds.sniff(s.url, s.headers, effLan, if (live) 3_000 else 4_000,
                    { StartupLog.recordHttp(vid, it) }, endpointPluginId, pythonProxyOrigin,
                    rangeProbeKey = if (rangeCandidate) PlaybackCacheKeys.episodeKey(vid, s) else null)
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            android.util.Log.i("IDJ", "sniff failed: ${e.javaClass.simpleName}"); kindUnknown = true; MediaKind.Progressive
        }
        // A guess hit costs no request: sniffMs=0, sniffed=false.
        val sniffMs = if (sniffed) StartupLog.now() - sniffStart else 0L
        StartupLog.recordSniff(vid, sniffMs, sniffed, kind.name)
        // C1 default-enable + C4 stable cache key, computed once here so every downstream
        // consumer (Exo sources and warm-up) inherits the same effective values.
        val (effConnections, effBlockBytes) = ParallelRangePolicy.effective(kind, live, s.parallelConnections, s.parallelBlockBytes, s.sizeBytes)
        // The ceiling rides along as the third effective value: it must come from the
        // raw declaration, not effConnections — ceilingFor(4) would read the undeclared
        // default path (effective 4) as a declared 4 and clamp it at 4 instead of its
        // historic 8, while a declared 6/48/96 must cap at exactly 6/48/96 (方案A:
        // the plugin declaration is the control, never pulled up to 8/96).
        val parallelCeiling = AdaptiveConnections.ceilingFor(s.parallelConnections)
        val declaredRange = rangeCandidate && kind == MediaKind.Progressive
        val startupConnections = if (declaredRange) AdaptiveConnections.MIN_NORMAL_CONNECTIONS
            else StartupBitratePolicy.startupLimitFor(bitrateBps, parallelCeiling)
        var plMs: Long? = null
        if (kind == MediaKind.Hls && !live) {
            onStatus("解析播放列表…")
            val plStart = StartupLog.now()
            val local = localPlaylist(vid, s, endpointPluginId)
            // Recorded even when localPlaylist returns null at once (near 0): the attempt really cost that.
            plMs = StartupLog.now() - plStart
            local?.let { return@cacheTask it.copy(sniffed = sniffed, sniffMs = sniffMs, plMs = plMs, bitrateBps = bitrateBps, startupConnections = startupConnections, parallelCeiling = parallelCeiling, parallelConnections = effConnections, parallelBlockBytes = effBlockBytes) }
        }
        // Episode key only for progressive streams: a remote HLS/DASH manifest must keep
        // its default (signed-URL) key, never the stable episode key (see episodeKeyForKind).
        Playable(s.url, s.quality, s.codec, false, hls = kind == MediaKind.Hls, headers = s.headers, kind = kind, subtitles = s.subtitles, live = live, sniffed = sniffed, lan = effLan, endpointPluginId = endpointPluginId, parallelConnections = effConnections, parallelBlockBytes = effBlockBytes, parallelCeiling = parallelCeiling, bitrateBps = bitrateBps, startupConnections = startupConnections, sniffMs = sniffMs, plMs = plMs, preview = s.preview, kindUnknown = kindUnknown, cacheKey = PlaybackCacheKeys.episodeKeyForKind(vid, s, kind, kindUnknown), pythonProxyOrigin = pythonProxyOrigin, declaredParallelRange = declaredRange, sourceVid = vid)
    }

    private fun hexToBytes(hex: String): ByteArray? {
        val clean = hex.trim()
        if (clean.length % 2 != 0 || clean.isEmpty()) return null
        return runCatching {
            ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }.getOrNull()
    }

    /**
     * iOS serves the ad-stripped playlist from its loopback proxy; here it is written to a local file. Null when there
     * is nothing to strip or the playlist must stay as it is (live, separate audio renditions): play the address itself.
     */
    private fun localPlaylist(vid: String, s: HGStream, endpointPluginId: String? = null): Playable? {
        Catalog.requireSource(vid)
        val pythonProxyOrigin = s.pythonProxyOrigin
        val hasInline = !s.hlsManifest.isNullOrBlank()
        val hasHlsKey = s.key.isNotEmpty() && s.kind == HGStreamKind.hls
        if (!hasInline && !hasHlsKey && !com.iduanju.jiebudiao.core.hls.HLSAdFilter.enabled) return null
        val headers = PlayerHttp.safe(s.headers)
        var renditions = false
        val prep = try {
            com.iduanju.jiebudiao.core.hls.HLSLocal.prepare(s.url) { u ->
                if (hasInline && u == s.url) {
                    s.hlsManifest!!
                } else {
                    PlayerHttp.quick(s.lan, 5_000, u, endpointPluginId, pythonProxyOrigin).newCall(Request.Builder().url(u).apply { headers.forEach { (k, v) -> header(k, v) } }.build()).execute().use { resp ->
                        if (!resp.isSuccessful) throw java.io.IOException("播放列表 HTTP ${resp.code}")
                        PlayerHttp.playlist(resp).also { if (Regex("#EXT-X-MEDIA:[^\\n]*TYPE=AUDIO[^\\n]*URI=").containsMatchIn(it)) renditions = true }
                    }
                }
            }
        } catch (e: Exception) { android.util.Log.i("IDJ", "playlist prepare failed: ${e.javaClass.simpleName}"); return null }
        var text = prep.text
        if (renditions || !text.trimStart('﻿').startsWith("#EXTM3U")) return null
        if (!hasInline && "#EXT-X-ENDLIST" !in text && "#EXT-X-PLAYLIST-TYPE:VOD" !in text) return null
        val keyBytes = if (hasHlsKey) hexToBytes(s.key)?.takeIf { it.size == 16 } else null
        if (keyBytes != null) {
            val kf = File(dir(), safeName(vid) + "-" + md5(s.url).take(8) + ".key")
            kf.replaceAtomically { it.writeBytes(keyBytes) }
            val keyUri = android.net.Uri.fromFile(kf).toString()
            text = text.lines().joinToString("\n") { line ->
                if (line.trim().uppercase().startsWith("#EXT-X-KEY:")) {
                    line.replace(Regex("""URI\s*=\s*"[^"]+"""", RegexOption.IGNORE_CASE), """URI="$keyUri"""")
                } else line
            }
        }
        val f = File(dir(), safeName(vid) + "-" + md5(s.url).take(8) + ".m3u8")
        f.replaceAtomically { it.writeText(text) }
        val note = if (prep.removed > 0) "已去广告 ${prep.removed} 段 · ${prep.removedSeconds.toInt()}s" else null
        // Local HLS playlist: no episode key — its segments keep default URI keys and the
        // playlist file itself is read locally, never written through the disk cache.
        return Playable(f.absolutePath, s.quality, s.codec, false, hls = true, headers = s.headers, note = note, kind = MediaKind.Hls, subtitles = s.subtitles, lan = s.lan, endpointPluginId = endpointPluginId, preview = s.preview, cacheKey = PlaybackCacheKeys.episodeKeyForKind(vid, s, MediaKind.Hls), pythonProxyOrigin = pythonProxyOrigin)
    }

    private fun openCenc(vid: String, s: HGStream, endpointPluginId: String? = null, lan: Boolean = s.lan): Playable {
        val f = File(dir(), "${safeName(vid)}.${safePart(s.quality)}.${safePart(s.codec)}.mp4")
        if (f.length() > 0) return Playable(f.absolutePath, s.quality, s.codec, true, subtitles = s.subtitles, preview = s.preview)
        val id = md5(f.name)
        val urls = listOfNotNull(s.url, s.backupURL?.takeIf { it.isNotBlank() && it != s.url })
        // The decrypting download carries the same endpoint attribution as playback.
        CencStore.open(id, urls, endpointPluginId, lan) {
            CencFile(id, urls, mapOf("User-Agent" to "com.phoenix.read/73932"), s.key, f, endpointPluginId, lan, vid) { file ->
                disk[safeName(vid)] = file
                scope.launch { cacheFirstFrame(vid, file.absolutePath) }
                trimWhenIdle()
                done.tryEmit(vid)
            }
        }
        return Playable("$CENC_SCHEME://$id", s.quality, s.codec, true, kind = MediaKind.Progressive, subtitles = s.subtitles, preview = s.preview)
    }

    /** Remembers what the player opened, so coming back to the episode is instant. */
    fun remember(vid: String, p: Playable) { if (!p.live) ready.putRecent(vid, p, RESOLVE_TTL_MS, 96) }

    internal fun invalidatePlugin(pluginId: String) {
        fun matches(vid: String) = Catalog.accountPluginId(vid) == pluginId
        synchronized(inflight) {
            inflight.keys.filter(::matches).forEach { inflight.remove(it)?.cancel() }
            ready.keys.filter(::matches).forEach {
                ready.remove(it)
                warmTracker.reset(it)
            }
            synchronized(resolving) {
                resolving.entries.filter { matches(it.value.vid) }.forEach { resolving.remove(it.key)?.task?.cancel() }
                resolved.keys.removeAll { matches(it.substringBeforeLast('|')) }
            }
        }
        PlayerNextDrama.invalidatePlugin(pluginId)
        PlayerSession.invalidatePlugin(pluginId)
    }

    fun forget(ep: HGEpisode) {
        warmTracker.reset(ep.vid)
        val prev = ready.remove(ep.vid)?.value
        if (prev != null && prev.uri.startsWith("$CENC_SCHEME://")) {
            CencStore.remove(prev.uri.removePrefix("$CENC_SCHEME://"))
        }
        resolved.remove(key(ep))
        synchronized(inflight) { inflight.remove(ep.vid)?.cancel() }
        synchronized(resolving) { resolving.remove(key(ep))?.task?.cancel() }
    }

    /** A cached file that does not play: download it again next time. */
    fun discard(ep: HGEpisode, path: String) {
        forget(ep)
        disk.remove(safeName(ep.vid))
        scope.launch { runCatching { File(path).takeIf { it.parentFile == dir() }?.delete() } }
    }

    // ── warm-up ─────────────────────────────────────────────────────────────────────────────────────────

    /** Head-byte warm-up progress of [vid]; [WarmState.Done] only after its download finished. */
    fun warmState(vid: String): WarmState = warmTracker.state(vid)

    /**
     * Startup-log `cache` label for [vid]: `ready` only when its head bytes are local (warm
     * done or a complete local file), `opened` when a Playable exists but the download has
     * not finished, `cold` when nothing was opened.
     */
    fun cacheLabel(vid: String): String {
        val p = peek(vid) ?: return "cold"
        return warmTracker.label(
            vid,
            opened = true,
            localComplete = p.uri.startsWith("/") && !p.hls,
            streamingDecrypt = p.uri.startsWith("$CENC_SCHEME://"),
        )
    }

    /**
     * Resolve + best stream + open, shared by everyone asking for the same episode. The opened
     * Playable is remembered for instant playback, but that alone is not readiness: only
     * [warm] finishing its byte download marks the episode warm (see [cacheLabel]).
     */
    fun get(ep: HGEpisode, prefer: String? = null): Deferred<Playable> = synchronized(inflight) {
        peek(ep.vid)?.takeIf { prefer == null || it.quality == prefer }?.let { return@synchronized CompletableDeferred(it) }
        val generation = CencStore.generation
        inflight[ep.vid]?.takeIf { it.isActive } ?: scope.async(start = CoroutineStart.LAZY) {
            val r = resolve(ep).await()
            val s = DecoderCaps.pick(r.streams, prefer) ?: throw Exception(r.err ?: "无可用流")
            open(ep.vid, s, durationSec = ep.duration.takeIf { it > 0 } ?: r.duration.toInt()).also { p ->
                synchronized(inflight) {
                    ensureActive()
                    remember(ep.vid, p)
                }
                if (p.uri.startsWith("$CENC_SCHEME://")) CencStore.prefetch(p.uri.removePrefix("$CENC_SCHEME://"), CENC_WARM_BYTES, generation)
                else if (p.uri.startsWith("/") && !p.hls) scope.launch { cacheFirstFrame(ep.vid, p.uri) }
            }
        }.also { task ->
            inflight[ep.vid] = task
            task.invokeOnCompletion { inflight.remove(ep.vid, task) }
            task.start()
        }
    }

    /**
     * Next-episode warm-up: resolved, opened, and its first bytes local. Returns true only when
     * the byte download ran to completion ([WarmState.Done]); any failure or abort leaves the
     * episode [WarmState.Failed] and merely opened. Cancelling the caller stops the byte
     * prefetch but never the shared resolve/open task, which runs on [scope] for other callers.
     */
    suspend fun warm(ep: HGEpisode, prefer: String? = null): Boolean {
        if (Catalog.reenableAction(ep.vid) != null) return false
        currentCoroutineContext().ensureActive()
        warmTracker.begin(ep.vid)
        var success: Boolean? = false
        return try {
            val opened = get(ep, prefer).await()
            if (opened.declaredParallelRange) {
                success = null
                return false
            }
            cacheTask { warmBytes(opened) }.also { success = it }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        } finally {
            success?.let { warmTracker.complete(ep.vid, it) } ?: warmTracker.reset(ep.vid)
        }
    }

    /** The cancellable byte-prefetch half of [warm]: true when the head bytes are local. */
    private suspend fun warmBytes(p: Playable): Boolean {
        val ctx = IdjApp.instance
        return when {
            // Nothing to fetch: live plays from its address, CENC prefetches via its store, a local file is already here.
            p.live || p.uri.startsWith("$CENC_SCHEME://") || (p.uri.startsWith("/") && !p.hls) -> true
            p.hls && p.uri.startsWith("/") -> {
                val segments = firstSegments(p.uri)
                // Segments keep their default (URI) keys, exactly as playback reads them:
                // the episode key belongs to the main resource only (see cacheKeyFor).
                segments.isNotEmpty() && segments.all { MediaHeadCache.warm(ctx, it, p.headers, 0L, lan = p.lan, endpointPluginId = p.endpointPluginId, pythonProxyOrigin = p.pythonProxyOrigin, sourceVid = p.sourceVid) }
            }
            // Pass the episode key so the warm write and the playback read share one key (C4).
            // A sniff-failure fallback is not warmed: it may be a manifest, and manifests
            // are never written through (see PlaybackCacheKeys.isManifestRequest).
            p.kind == MediaKind.Progressive && !p.kindUnknown -> MediaHeadCache.warm(ctx, p.uri, p.headers, WARM_BYTES, p.cacheKey, p.lan, p.endpointPluginId, p.pythonProxyOrigin, sourceVid = p.sourceVid)
            // Remote HLS without a local playlist: opened, but no head bytes were prefetched.
            else -> false
        }
    }

    /** [warm], then the whole file for encrypted episodes (short dramas are small; the swipe preview needs a frame). */
    suspend fun preload(ep: HGEpisode, prefer: String? = null) {
        val generation = CencStore.generation
        if (!warm(ep, prefer)) return
        currentCoroutineContext().ensureActive()
        val p = peek(ep.vid) ?: return
        if (p.uri.startsWith("$CENC_SCHEME://")) CencStore.prefetch(p.uri.removePrefix("$CENC_SCHEME://"), Long.MAX_VALUE, generation)
    }

    /** init segment + the first media segment of a local playlist. */
    private fun firstSegments(path: String): List<String> = runCatching {
        val out = ArrayList<String>(3)
        File(path).useLines { lines ->
            for (l in lines) {
                val t = l.trim()
                if (t.startsWith("#EXT-X-MAP:") || t.startsWith("#EXT-X-KEY:")) Regex("URI=\"([^\"]+)\"").find(t)?.let { out.add(it.groupValues[1]) }
                else if (t.startsWith("#EXT-X-BYTERANGE")) return@useLines
                else if (t.isNotEmpty() && !t.startsWith("#")) { out.add(t); return@useLines }
            }
        }
        out.filter { it.startsWith("http", true) }
    }.getOrDefault(emptyList())

    private val trimLock = Any()
    private var trimming = false
    private var trimRequested = false

    internal fun trimWhenIdle() {
        if (PlayerSession.hasActiveSession) return
        synchronized(trimLock) {
            trimRequested = true
            if (trimming) return
            trimming = true
        }
        scope.launch {
            val self = coroutineContext.job
            while (!PlayerSession.hasActiveSession) {
                ensureActive()
                synchronized(trimLock) { trimRequested = false }
                val pending = work.children.filter { it !== self }.toList()
                if (pending.isEmpty() && trim()) break
                pending.joinAll()
            }
        }.invokeOnCompletion { failure ->
            val again = synchronized(trimLock) {
                trimming = false
                trimRequested
            }
            if (failure == null && again) trimWhenIdle()
        }
    }

    @Synchronized private fun trim(): Boolean {
        if (PlayerSession.hasActiveSession) return true
        if (work.children.count() > 1) return false
        val extensions = setOf("mp4", "m3u8", "key")
        val files = dir().listFiles()?.filter { it.isFile && it.extension in extensions } ?: return true
        var total = files.sumOf { it.length() }
        val budget = IdjApp.instance.settings.playbackCacheMB.toLong() shl 20
        if (total <= budget) return true
        for (file in files.sortedWith(compareBy<File> { it.extension == "key" }.thenBy { it.lastModified() })) {
            if (total <= budget || PlayerSession.hasActiveSession) break
            if (work.children.count() > 1) return false
            if (file.extension == "key" && File(file.parentFile, file.nameWithoutExtension + ".m3u8").exists()) continue
            val bytes = file.length()
            if (file.extension == "mp4" && !CencStore.releaseIfIdle(md5(file.name))) continue
            if (!file.delete()) continue
            total -= bytes
            disk.remove(file.name.substringBefore('.'), file)
        }
        return true
    }
}
