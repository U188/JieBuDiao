@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.iduanju.jiebudiao.ui.player

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.cms.MacCMS
import com.iduanju.jiebudiao.core.hls.RoUdPng
import com.iduanju.jiebudiao.core.hongguo.HGNet
import com.iduanju.jiebudiao.core.hongguo.HGStreamKind
import com.iduanju.jiebudiao.core.hongguo.HGSubtitle
import com.iduanju.jiebudiao.core.tvbox.TVBoxNet
import com.iduanju.jiebudiao.core.tvbox.TVBoxUrl
import com.iduanju.jiebudiao.tvbox.LanNetworkBinding
import com.iduanju.jiebudiao.tvbox.TVBoxMediaGuard
import com.iduanju.jiebudiao.tvbox.TVBoxMediaProxyGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit

internal fun sameOriginForPluginRedirect(from: HttpUrl, to: HttpUrl): Boolean =
    from.scheme == to.scheme && from.host == to.host && from.port == to.port

internal fun isCredentialRedirectHeader(name: String): Boolean {
    val lower = name.lowercase(java.util.Locale.ROOT)
    if (lower in setOf("authorization", "proxy-authorization", "cookie", "cookie2", "referer")) return true
    return Regex("(^|[-_])(token|key|secret|auth|session|password|passwd|pwd)([-_]|$)|api[-_]?key").containsMatchIn(lower)
}

internal fun redirectHeaders(headers: Map<String, String>, sameOrigin: Boolean): Map<String, String> =
    if (sameOrigin) headers else headers.filterKeys { !isCredentialRedirectHeader(it) }

/**
 * Redirect follower for an ordinary attributed plugin stream: playback/download paths are
 * fully allowed — userinfo, localhost / `.local` / `.lan`, private IPs,
 * undeclared domains, unauthorized endpoints, non-standard ports and plain http
 * never refuse a request or redirect hop (playback body, HLS sub-resources,
 * subtitles, Range blocks, cache write-through, warm downloads).
 * Only the http/https scheme is retained; hops are followed manually so
 * credentials do not cross to a different host. With a Python origin, check
 * every request before connecting, including each manually resolved hop.
 */
private class StreamRedirects(private val pythonOrigin: PythonProxyOrigin? = null) : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): Response {
        var request = chain.request()
        var hops = 0
        while (true) {
            val url = request.url
            if (pythonOrigin != null && !pythonOrigin.matches(url)) throw IOException("Python proxy request outside its registered origin")
            if (url.scheme != "https" && url.scheme != "http") {
                throw IOException("不支持的媒体协议：${url.scheme}://${url.host}:${url.port}")
            }
            val response = chain.proceed(request)
            if (response.code !in REDIRECT_CODES) return response
            val location = response.header("Location")
            if (location.isNullOrBlank() || hops++ >= MAX_REDIRECTS) return response
            val next = url.resolve(location) ?: return response
            response.close()
            // Credentials are scoped to an origin (scheme, host, and effective port).
            val sameOrigin = sameOriginForPluginRedirect(url, next)
            // Never let redirect-provided URL userinfo synthesize/replace Authorization.
            val safeNext = next.newBuilder().username("").password("").build()
            val builder = request.newBuilder().url(safeNext)
            if (!sameOrigin) {
                val safeHeaders = redirectHeaders(request.headers.names().associateWith { request.header(it).orEmpty() }, sameOrigin = false)
                request.headers.names().filter { it !in safeHeaders }.forEach(builder::removeHeader)
            }
            request = builder.build()
        }
    }

    private companion object {
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        const val MAX_REDIRECTS = 20
    }
}

/** Python proxies are one registered local origin. Every redirect hop stays on it. */
internal data class PythonProxyOrigin(val scheme: String, val host: String, val port: Int) {
    fun matches(url: HttpUrl): Boolean = scheme == url.scheme && host == url.host && port == url.port && url.username.isEmpty() && url.password.isEmpty()

    companion object {
        private val authority = Regex("(?i)^https?://127\\.0\\.0\\.1:([0-9]{1,5})(?:[/?#]|$)")

        fun parse(value: String): PythonProxyOrigin? {
            if (value.any { it <= ' ' || it == '\\' || it == '\u007f' }) return null
            val explicitPort = authority.find(value)?.groupValues?.get(1)?.toIntOrNull() ?: return null
            val url = value.toHttpUrlOrNull() ?: return null
            if (url.host != "127.0.0.1" || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
            if (explicitPort !in 1024..65535 || explicitPort == 9979 || url.port != explicitPort) return null
            return PythonProxyOrigin(url.scheme, url.host, url.port)
        }
    }
}

/** One HTTP client for everything the player fetches (playlists, media, keys, subtitles), so connections are reused. */
internal object PlayerHttp {
    private val direct = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
        .connectionPool(ConnectionPool(8, 3, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()
    private val system = direct.newBuilder().proxySelector(TVBoxNet.LAN_DIRECT_PROXY_SELECTOR).build()
    private fun guarded(c: OkHttpClient, guard: com.iduanju.jiebudiao.tvbox.TVBoxAddressGuard) =
        c.newBuilder().dns(guard).addNetworkInterceptor(guard).build()
    private val guardedDirect by lazy { guarded(direct, TVBoxMediaGuard) }
    // The system-proxy client gets the proxy-aware guard, so a loopback/LAN
    // system proxy (127.0.0.1:7890) is not mistaken for a LAN target; the
    // direct client above keeps the strict guard with no proxy exemption.
    private val guardedSystem by lazy { guarded(system, TVBoxMediaProxyGuard) }
    val client: OkHttpClient get() = if (HGNet.playerUsesSystemProxy) system else direct
    /**
     * [pythonProxyOrigin] takes priority over attribution: a direct client whose
     * every request and manual redirect stays on the registered origin. This
     * also scopes HLS playlists, segments, keys and subtitles to that origin;
     * external CDN resources in a Python proxy playlist are refused.
     *
     * [lan] = false: never into the local network (TVBox configs without that permission).
     * [endpointPluginId] set: an attributed plugin stream (every plugin stream) —
     * fully allowed whatever [lan] says, on the plain direct/system base with no
     * TVBoxMediaGuard/TVBoxMediaProxyGuard DNS private-resolution filtering (those
     * guards stay untouched for the non-plugin no-LAN path below), plus
     * manual redirect following per request/hop (scheme only), with OkHttp
     * auto-redirects off so hops keep credential hygiene. Attribution arrives
     * explicitly via [endpointPluginId] from the plugin vid in EpisodeCache;
     * it is never inferred from the target address.
     */
    fun client(lan: Boolean, targetUrl: String? = null, endpointPluginId: String? = null, pythonProxyOrigin: String? = null): OkHttpClient {
        if (pythonProxyOrigin != null || endpointPluginId != null) {
            val pythonOrigin = pythonProxyOrigin?.let { PythonProxyOrigin.parse(it) ?: throw IOException("Invalid Python proxy origin") }
            val base = if (pythonOrigin != null) direct else client
            return base.newBuilder()
                .followRedirects(false).followSslRedirects(false)
                .addInterceptor(StreamRedirects(pythonOrigin))
                .build()
        }
        val baseClient = if (lan) client else if (HGNet.playerUsesSystemProxy) guardedSystem else guardedDirect
        if (lan && !targetUrl.isNullOrBlank() && TVBoxNet.isPrivateAddress(targetUrl) && !TVBoxNet.isLoopback(TVBoxUrl.host(targetUrl))) {
            val sf = runCatching { LanNetworkBinding.socketFactory(IdjApp.instance, preferPhysical = false) }.getOrNull()
            if (sf != null) return direct.newBuilder().socketFactory(sf).build()
        }
        return baseClient
    }

    /** Proxy requests need manual redirect hops so stream credentials cannot cross origins. */
    fun proxyClient(lan: Boolean, targetUrl: String?, endpointPluginId: String?, pythonProxyOrigin: String?): OkHttpClient {
        val origin = pythonProxyOrigin?.let { PythonProxyOrigin.parse(it) ?: throw IOException("Invalid Python proxy origin") }
        return client(lan, targetUrl, endpointPluginId, pythonProxyOrigin).newBuilder()
            .followRedirects(false).followSslRedirects(false)
            .addInterceptor(StreamRedirects(origin)).build()
    }

    /**
     * Range workers need one OkHttp request slot per connection they may open; the default
     * per-host limit is only 5. Sized to the adaptive [ceiling] itself (48 for a
     * declared-48 source, 96 for a declared 96, 8 for the undeclared default path,
     * 6 for a declared 6), not the initial count:
     * sizing to the start count would clamp AdaptiveConnections there even after it grows on
     * a throttled CDN. [ceiling] <= 0 = unset, keeping the historic undeclared capacity of 8.
     */
    fun rangeClient(lan: Boolean, targetUrl: String?, ceiling: Int, endpointPluginId: String? = null, pythonProxyOrigin: String? = null): OkHttpClient {
        val count = if (ceiling > 0) ceiling.coerceIn(1, AdaptiveConnections.MAX_CONNECTIONS)
            else AdaptiveConnections.UNDECLARED_CEILING
        val dispatcher = Dispatcher().apply {
            maxRequests = maxOf(64, count)
            maxRequestsPerHost = count
        }
        return client(lan, targetUrl, endpointPluginId, pythonProxyOrigin).newBuilder()
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(count, 3, TimeUnit.MINUTES))
            .build()
    }
    /** Same pool with a short overall limit (sniffing). */
    fun quick(lan: Boolean, ms: Long, targetUrl: String? = null, endpointPluginId: String? = null, pythonProxyOrigin: String? = null): OkHttpClient =
        client(lan, targetUrl, endpointPluginId, pythonProxyOrigin).newBuilder().callTimeout(ms, TimeUnit.MILLISECONDS).build()

    /**
     * A playlist and nothing else: many addresses only mention `m3u8`, and what answers may be the whole film or a stream that
     * never ends.
     */
    fun playlist(resp: Response): String {
        val peek = resp.peekBody(64).bytes()
        val isPng = RoUdPng.isPng(peek)
        if (!isPng) {
            val start = String(peek, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\r', '\n', '\t')
            if (!start.startsWith("#EXTM3U")) throw IOException("不是播放列表")
        }
        val raw = TVBoxNet.capped(resp.body!!.byteStream(), MAX_PLAYLIST)
        val decoded = if (isPng) RoUdPng.unwrap(raw, MAX_PLAYLIST) else raw
        val text = String(decoded, Charsets.UTF_8)
        if (!text.trimStart('\uFEFF', ' ', '\r', '\n', '\t').startsWith("#EXTM3U")) throw IOException("不是播放列表")
        return text
    }

    private const val MAX_PLAYLIST = 8 shl 20

    /** Header values come from configs; OkHttp rejects control / non-ASCII characters, and the player sets its own ranges. */
    fun safe(headers: Map<String, String>): Map<String, String> = headers.entries
        .filter { (k, _) -> k.isNotBlank() && !k.equals("range", true) && k.all { it.code in 0x21..0x7e && it != ':' } }
        .associate { (k, v) ->
            k to v.trim().filter { it == '\t' || it.code >= 0x20 && it.code != 0x7f }
                .map { if (it.code <= 0x7e) it.toString() else Uri.encode(it.toString()) }.joinToString("")
        }

    fun rangeHeaders(headers: Map<String, String>): Map<String, String> = safe(headers).let { safe ->
        if (safe.keys.any { it.equals("User-Agent", true) }) safe else safe + ("User-Agent" to MacCMS.UA)
    }
}

/** Container families that need their own media source. */
enum class MediaKind(val mime: String?) {
    Hls(MimeTypes.APPLICATION_M3U8), Dash(MimeTypes.APPLICATION_MPD), Ss(MimeTypes.APPLICATION_SS),
    Rtsp(MimeTypes.APPLICATION_RTSP), Progressive(null),
}

internal object MediaKinds {
    private val progressive = setOf(
        "mp4", "m4v", "mov", "mkv", "webm", "flv", "f4v", "ts", "m2ts", "mts", "avi", "mpg", "mpeg", "3gp", "wmv", "vob",
        "mp3", "m4a", "aac", "flac", "ogg", "opus", "wav",
    )

    /** From the source's hint, the scheme and the path; null = only the response can tell. */
    fun guess(url: String, format: String? = null, kind: HGStreamKind? = null): MediaKind? {
        val scheme = url.substringBefore("://", "").lowercase()
        if (scheme == "rtsp") return MediaKind.Rtsp
        if (scheme.startsWith("rtmp") || scheme == "udp" || scheme == "rtp") return MediaKind.Progressive
        if (kind == HGStreamKind.hls) return MediaKind.Hls
        byMime(format)?.let { return it }
        val path = url.substringBefore('#').substringBefore('?').lowercase()
        when (path.substringAfterLast('/').substringAfterLast('.', "")) {
            "m3u8", "m3u" -> return MediaKind.Hls
            "mpd" -> return MediaKind.Dash
            "ism", "isml" -> return MediaKind.Ss
            in progressive -> return MediaKind.Progressive
        }
        if (path.endsWith("/manifest") && ".ism" in path) return MediaKind.Ss
        val query = url.substringAfter('?', "").lowercase()
        return when {
            ".m3u8" in query || "type=m3u8" in query || "format=m3u8" in query -> MediaKind.Hls
            ".mpd" in query -> MediaKind.Dash
            "mime_type=video_mp4" in query || ".mp4" in query || ".flv" in query -> MediaKind.Progressive
            else -> null
        }
    }

    private fun byMime(mime: String?): MediaKind? {
        val m = mime?.lowercase()?.substringBefore(';')?.trim().orEmpty()
        return when {
            m.isEmpty() -> null
            "mpegurl" in m || m == "hls" || m == "m3u8" -> MediaKind.Hls
            "dash+xml" in m || m == "dash" || m == "mpd" -> MediaKind.Dash
            "ms-sstr" in m || m == "ss" -> MediaKind.Ss
            m == "flv" || m == "mp4" || m == "ts" || m == "mkv" -> MediaKind.Progressive
            m.startsWith("video/") || m.startsWith("audio/") -> MediaKind.Progressive
            else -> null
        }
    }

    /** One small request within [ms]: content type, final address after redirects, then the first bytes. [onHttp] receives the final answer's status code (including 4xx/5xx). */
    fun sniff(url: String, headers: Map<String, String>, lan: Boolean, ms: Long, onHttp: (Int) -> Unit = {}, endpointPluginId: String? = null, pythonProxyOrigin: String? = null, rangeProbeKey: String? = null): MediaKind {
        val client = PlayerHttp.quick(lan, ms, url, endpointPluginId, pythonProxyOrigin)
        val until = System.nanoTime() + ms * 1_000_000
        val probeBytes = if (rangeProbeKey == null) 1024 else SharedRangeBlockCache.PROBE_BYTES
        val requestHeaders = PlayerHttp.rangeHeaders(headers)
        fun request(ranged: Boolean) = Request.Builder().url(url)
            .apply { if (ranged) header("Range", "bytes=0-${probeBytes - 1}") }
            .apply { requestHeaders.forEach { (name, value) -> header(name, value) } }.build()
        val first = client.newCall(request(true)).execute()
        // Playlist scripts and some live servers refuse range requests outright.
        val answer = if (first.isSuccessful || first.code !in setOf(400, 403, 405, 416)) first else {
            first.close()
            client.newCall(request(false)).apply { timeout().timeout((until - System.nanoTime()).coerceAtLeast(1_000_000), TimeUnit.NANOSECONDS) }.execute()
        }
        val detected = answer.use { resp ->
            onHttp(resp.code)
            if (!resp.isSuccessful) return MediaKind.Progressive
            val type = resp.header("Content-Type")
            byMime(type)?.takeIf { it != MediaKind.Progressive }?.let { return it }
            val buf = ByteArray(probeBytes)
            var n = 0
            val input = resp.body?.byteStream() ?: return@use MediaKind.Progressive
            while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
            if (RoUdPng.isPng(buf, n)) {
                val full = java.io.ByteArrayOutputStream(maxOf(n, 4096)).apply {
                    write(buf, 0, n)
                    val chunk = ByteArray(16_384)
                    var total = n
                    while (total < (2 shl 20)) {
                        val r = input.read(chunk)
                        if (r < 0) break
                        write(chunk, 0, r)
                        total += r
                    }
                }.toByteArray()
                val unwrapped = String(RoUdPng.unwrap(full, 2 shl 20), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\r', '\n', '\t')
                if (unwrapped.startsWith("#EXTM3U")) return MediaKind.Hls
            }
            val text = String(buf, 0, n, Charsets.ISO_8859_1).trimStart('﻿', ' ', '\r', '\n', '\t', 'ï', '»', '¿')
            when {
                text.startsWith("#EXTM3U") -> MediaKind.Hls
                "<MPD" in text -> MediaKind.Dash
                "SmoothStreamingMedia" in text -> MediaKind.Ss
                else -> guess(resp.request.url.toString()) ?: MediaKind.Progressive
            }
        }
        if (rangeProbeKey != null && detected == MediaKind.Progressive) {
            SharedRangeBlockCache.rememberProbe(url, requestHeaders, rangeProbeKey, answer)
        }
        return detected
    }
}

/**
 * Picks the next eviction victim (C4): the least-recently-used key that is not [activeKey],
 * or null when [total] is already within [max] (eviction stops at the cap) or only the
 * active key remains. Pure so the protection rule is unit-testable without a real cache.
 */
internal fun pickEvictionKey(lruOrder: List<String>, sizes: Map<String, Long>, activeKey: String?, total: Long, max: Long): String? {
    if (total <= max) return null
    return lruOrder.firstOrNull { it != activeKey && (sizes[it] ?: 0L) > 0L }
}

/**
 * LRU evictor that never evicts the currently playing episode's key (C4): a long episode
 * must not have its own spans evicted by the next episode's warm-up. Thin wrapper — the
 * victim choice itself is [pickEvictionKey]. SimpleCache disk behaviour (span commit,
 * restart recovery) cannot be exercised by the local unit-test stack; it is verified on
 * device, and only the key/eviction logic is unit-tested here.
 */
internal class ActiveProtectedEvictor(
    private val maxBytes: Long,
    private val activeKeyProvider: () -> String?,
) : androidx.media3.datasource.cache.CacheEvictor {
    // Least-recently-used first; touched/added keys move to the tail.
    private val lruOrder = ArrayList<String>()
    // False until the pre-existing on-disk keys have been folded into lruOrder. Media3's
    // onCacheInitialized() receives no Cache, so the rebuild happens on the first
    // cache-bearing callback (or eagerly via seedFromCache right after SimpleCache opens).
    private var seeded = false

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() {
        // No Cache handle here; mark unseeded so the first callback rebuilds the order
        // (and therefore the byte total evict() computes) from cache.getKeys().
        seeded = false
        lruOrder.clear()
    }

    /**
     * Rebuilds the LRU order from the spans a previous process left on disk and enforces
     * the cap immediately, so the byte limit holds across restarts — including orphaned
     * keys from an older key scheme, which no current session would ever touch.
     */
    fun seedFromCache(cache: androidx.media3.datasource.cache.Cache) {
        ensureSeeded(cache)
        evict(cache)
    }

    private fun ensureSeeded(cache: androidx.media3.datasource.cache.Cache) {
        if (seeded) return
        seeded = true
        // Oldest last-touch first (LRU head); keys holding no cached bytes are not
        // eviction candidates and stay out of the order. Key name breaks timestamp ties
        // deterministically (spans restored from disk may share a touch time).
        val rebuilt = cache.getKeys().mapNotNull { key ->
            val cached = cache.getCachedSpans(key).filter { it.isCached }
            if (cached.isEmpty()) null else key to (cached.maxOfOrNull { it.lastTouchTimestamp } ?: Long.MIN_VALUE)
        }.sortedWith(compareBy({ it.second }, { it.first })).map { it.first }
        lruOrder.clear()
        lruOrder.addAll(rebuilt)
    }

    override fun onSpanAdded(cache: androidx.media3.datasource.cache.Cache, span: androidx.media3.datasource.cache.CacheSpan) {
        ensureSeeded(cache)
        touch(span.key)
        evict(cache)
    }

    override fun onSpanRemoved(cache: androidx.media3.datasource.cache.Cache, span: androidx.media3.datasource.cache.CacheSpan) {
        if (cache.getCachedSpans(span.key).none { it.isCached }) lruOrder.remove(span.key)
    }

    override fun onSpanTouched(cache: androidx.media3.datasource.cache.Cache, oldSpan: androidx.media3.datasource.cache.CacheSpan, newSpan: androidx.media3.datasource.cache.CacheSpan) {
        ensureSeeded(cache)
        touch(newSpan.key)
    }

    override fun onStartFile(cache: androidx.media3.datasource.cache.Cache, key: String, position: Long, length: Long) {
        ensureSeeded(cache)
        touch(key)
        evict(cache, incomingBytes = length)
    }

    private fun touch(key: String) {
        lruOrder.remove(key)
        lruOrder.add(key)
    }

    private fun evict(cache: androidx.media3.datasource.cache.Cache, incomingBytes: Long = 0L) {
        ensureSeeded(cache)
        while (true) {
            val sizes = lruOrder.associateWith { key -> cache.getCachedSpans(key).filter { it.isCached }.sumOf { it.length } }
            val total = sizes.values.sum()
            val victim = pickEvictionKey(lruOrder, sizes, activeKeyProvider(), total + incomingBytes, maxBytes) ?: return
            cache.removeResource(victim)
            lruOrder.remove(victim)
        }
    }
}

/**
 * First bytes of the next episode, so its start needs no round trip. Playback reads it and
 * (C4) now also writes through it, so a re-watch or a signed-URL refresh reuses the bytes.
 */
internal object MediaHeadCache {
    private const val MAX_BYTES = 96L shl 20
    private var opened = false
    private var cache: SimpleCache? = null
    @Volatile private var activeKey: String? = null

    /** Marks the playing episode's key as eviction-protected (set from PlayerSession's Exo branch). */
    fun setActiveKey(key: String?) { activeKey = key }

    private val directory get() = File(IdjApp.instance.cacheDir, "media-head")

    fun diskBytes(): Long = cache?.cacheSpace ?: directory.walkTopDown().filter { it.extension == "exo" }.sumOf { it.length() }

    @Synchronized fun get(): SimpleCache? {
        if (!opened) {
            opened = true
            val app = IdjApp.instance
            val evictor = ActiveProtectedEvictor(MAX_BYTES) { activeKey }
            cache = runCatching { SimpleCache(directory, evictor, StandaloneDatabaseProvider(app)) }
                .onFailure { android.util.Log.w("IDJ", "media head cache unavailable", it) }.getOrNull()
                // Fold last session's spans into the evictor now (onCacheInitialized gets no
                // Cache), so the 96MiB cap is enforced from startup, not from first touch.
                ?.also { runCatching { evictor.seedFromCache(it) } }
        }
        return cache
    }

    fun clear(): Boolean {
        val media = get() ?: return false
        media.getKeys().forEach { media.removeResource(it) }
        return media.cacheSpace == 0L
    }

    /**
     * Fetches [bytes] of [url] (all of it when 0). True only when the CacheWriter ran to
     * completion; failures and aborts return false (cancellation still propagates).
     * [cacheKey] is the episode key for the main resource, written through the same key
     * factory playback reads with ([PlaybackCacheKeys.keyFactory]), so warm and play share
     * one key; segment warms pass null and keep default URI keys.
     */
    suspend fun warm(context: Context, url: String, headers: Map<String, String>, bytes: Long, cacheKey: String? = null, lan: Boolean = true, endpointPluginId: String? = null, pythonProxyOrigin: String? = null): Boolean {
        if (!url.startsWith("http", true)) return false
        // Manifests are never written through: a cached playlist replays expired
        // segment signatures (see PlaybackCacheKeys.isManifestRequest).
        if (PlaybackCacheKeys.isManifestUri(url)) return false
        val c = get() ?: return false
        val spec = DataSpec.Builder().setUri(url).apply { if (bytes > 0) setPosition(0).setLength(bytes) }.build()
        val source = CacheDataSource.Factory().setCache(c).setCacheKeyFactory(PlaybackCacheKeys.keyFactory(url, cacheKey)).setUpstreamDataSourceFactory(PlayerSources.http(headers, lan, url, endpointPluginId, pythonProxyOrigin)).createDataSource()
        return try {
            runInterruptible(Dispatchers.IO) { CacheWriter(source, spec, null, null).cache() }
            true
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { android.util.Log.i("IDJ", "warm-up skipped: ${e.javaClass.simpleName}"); false }
    }
}

internal object PlayerSources {
    fun http(headers: Map<String, String>, lan: Boolean = true, targetUrl: String? = null, endpointPluginId: String? = null, pythonProxyOrigin: String? = null): DataSource.Factory {
        val safe = PlayerHttp.safe(headers)
        // OkHttp (HTTP/2) like iOS URLSession: some CDNs behind Cloudflare 403 HttpURLConnection (HTTP/1.1 only).
        return OkHttpDataSource.Factory(PlayerHttp.client(lan, targetUrl, endpointPluginId, pythonProxyOrigin))
            .setUserAgent(safe.entries.firstOrNull { it.key.equals("user-agent", true) }?.value ?: MacCMS.UA)
            .setDefaultRequestProperties(safe.filterKeys { !it.equals("user-agent", true) })
    }

    private fun data(context: Context, headers: Map<String, String>, live: Boolean, lan: Boolean, targetUrl: String? = null, parallelConnections: Int = 0, parallelBlockBytes: Int = 0, cacheKey: String? = null, mainKind: MediaKind? = null, kindUnknown: Boolean = false, startupConnections: Int = 0, bitrateBps: Long = 0L, parallelCeiling: Int = 0, endpointPluginId: String? = null, pythonProxyOrigin: String? = null, rangePlayback: RangePlayback? = null): DataSource.Factory {
        val http = http(headers, lan, targetUrl, endpointPluginId, pythonProxyOrigin)
        val local = DefaultDataSource.Factory(context, http)
        return DataSource.Factory {
            RoutingDataSource(
                files = { (pythonProxyOrigin == null && lan) || runCatching { File(it.path.orEmpty()).canonicalPath.startsWith(EpisodeCache.folder) }.getOrDefault(false) },
                local = { local.createDataSource() },
                pythonProxy = pythonProxyOrigin != null,
                http = { requestUrl ->
                    // 渐进式文件并行分块拉取（C1 默认启用，EpisodeCache 已算有效值；不支持 Range 时数据源内部回落普通 HTTP）。
                    // The Playable's ceiling (from the raw declaration) sizes both the
                    // OkHttp dispatcher/pool and the data source's adaptive cap, so a
                    // declared 48 really gets 48 slots (declared 96 gets 96) and a
                    // declared 6 stays at 6.
                    // Unset (0, Playable built outside EpisodeCache.open) derives the
                    // historic ceiling from the effective count, as before.
                    val ceiling = if (parallelCeiling > 0) parallelCeiling
                        else AdaptiveConnections.ceilingFor(parallelConnections)
                    val upstream: DataSource.Factory = if (parallelConnections > 1 && !live && (rangePlayback == null || requestUrl == targetUrl)) {
                        ParallelRangeDataSource.Factory(
                            PlayerHttp.rangeClient(lan, targetUrl, ceiling, endpointPluginId, pythonProxyOrigin),
                            if (rangePlayback != null) PlayerHttp.rangeHeaders(headers) else PlayerHttp.safe(headers),
                            parallelConnections, parallelBlockBytes, http, cacheKey = cacheKey,
                            // D2/D3: the Playable's startup connection tier and stream
                            // bitrate ride into every range source this factory builds.
                            startLimit = startupConnections, bitrateBps = bitrateBps,
                            ceiling = ceiling, rangePlayback = rangePlayback,
                        )
                    } else http
                    val c = if (live) null else MediaHeadCache.get()
                    // C4: write-through is on (no null write sink): playback fills the cache
                    // under the episode key for the main URI; segments keep default keys via
                    // the shared factory. Manifest requests bypass the cache entirely
                    // (neither read nor written): a playlist cached under its stable URL
                    // would replay expired segment signatures, and keeping it off the
                    // episode key alone does not stop that (see isManifestRequest). Live
                    // never reaches here (c == null). SimpleCache disk integration is
                    // device-verified; unit tests cover the key/bypass logic.
                    val base = if (c == null) upstream.createDataSource()
                    else ManifestBypassingDataSource(
                        cached = { CacheDataSource.Factory().setCache(c).setCacheKeyFactory(PlaybackCacheKeys.keyFactory(targetUrl, cacheKey)).setUpstreamDataSourceFactory(upstream)
                            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR).createDataSource() },
                        direct = { upstream.createDataSource() },
                        bypass = { uri -> PlaybackCacheKeys.isManifestRequest(uri, targetUrl, mainKind, kindUnknown) },
                    )
                    RoUdUnwrappingDataSource(base)
                },
            )
        }
    }

    /** Refused addresses do not come back by retrying; failing at once lets the player switch source. */
    private val errorPolicy = object : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val code = (info.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            return if (code != null && code in 400..499 && code != 408 && code != 416 && code != 429) C.TIME_UNSET else super.getRetryDelayMsFor(info)
        }
    }

    /**
     * The MediaItem for [p]: same uri/mime/subtitle mapping as playback, with the Playable
     * itself as tag so the preload manager's factory can rebuild the full media source.
     */
    fun mediaItem(p: Playable): MediaItem {
        val uri = if (p.uri.startsWith("/")) Uri.fromFile(File(p.uri)) else Uri.parse(p.uri)
        val kind = p.kind ?: if (p.hls) MediaKind.Hls else null
        return MediaItem.Builder().setUri(uri)
            .apply { kind?.mime?.let { setMimeType(it) } }
            .setSubtitleConfigurations(p.subtitles.mapNotNull(::subtitle).mapIndexed { i, s -> if (i == 0) s.buildUpon().setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build() else s })
            .setTag(p)
            .build()
    }

    fun create(context: Context, p: Playable): MediaSource {
        val extractors = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES)
        // Belt and braces with EpisodeCache: only a progressive main resource may carry
        // the episode key into the cache, and manifest requests bypass the cache
        // entirely (see isManifestRequest).
        return DefaultMediaSourceFactory(data(context, p.headers, p.live, p.lan, p.uri, p.parallelConnections, p.parallelBlockBytes, if (p.kind == MediaKind.Progressive) p.cacheKey else null, p.kind, p.kindUnknown, p.startupConnections, p.bitrateBps, p.parallelCeiling, p.endpointPluginId, p.pythonProxyOrigin, p.rangePlayback), extractors)
            .setLoadErrorHandlingPolicy(errorPolicy).createMediaSource(mediaItem(p))
    }

    /** Factory for DefaultPreloadManager: rebuilds the per-Playable source from the MediaItem tag. */
    fun preloadFactory(context: Context): MediaSource.Factory {
        val fallback = DefaultMediaSourceFactory(context)
        return object : MediaSource.Factory {
            override fun createMediaSource(mediaItem: MediaItem): MediaSource =
                (mediaItem.localConfiguration?.tag as? Playable)?.let { create(context, it) } ?: fallback.createMediaSource(mediaItem)
            override fun getSupportedTypes(): IntArray = fallback.supportedTypes
            override fun setDrmSessionManagerProvider(provider: androidx.media3.exoplayer.drm.DrmSessionManagerProvider): MediaSource.Factory =
                apply { fallback.setDrmSessionManagerProvider(provider) }
            override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory =
                apply { fallback.setLoadErrorHandlingPolicy(policy) }
        }
    }

    private fun subtitle(s: HGSubtitle): MediaItem.SubtitleConfiguration? {
        if (s.url.isBlank()) return null
        val hint = (s.format.orEmpty() + " " + s.url.substringBefore('?').substringAfterLast('.')).lowercase()
        val mime = when {
            "vtt" in hint -> MimeTypes.TEXT_VTT
            "ass" in hint || "ssa" in hint -> MimeTypes.TEXT_SSA
            "ttml" in hint || "dfxp" in hint || "xml" in hint -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        return MediaItem.SubtitleConfiguration.Builder(Uri.parse(s.url)).setMimeType(mime).setLabel(s.name.ifBlank { null })
            .setLanguage(s.language?.ifBlank { null }).setId("ext:" + s.url.hashCode()).build()
    }
}

/**
 * Picks the delegate per request: manifest requests ([bypass]) go straight to the
 * upstream, everything else goes through the write-through cache. Manifests must
 * not be read from or written to the disk cache — a cached playlist replays
 * expired segment signatures (see [PlaybackCacheKeys.isManifestRequest]). Entries
 * a previous version cached under a manifest key are simply never read again and
 * age out through the evictor.
 */
internal class ManifestBypassingDataSource(
    private val cached: () -> DataSource,
    private val direct: () -> DataSource,
    private val bypass: (String) -> Boolean,
) : DataSource {
    private val listeners = ArrayList<TransferListener>(2)
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) { listeners.add(transferListener) }

    override fun open(dataSpec: DataSpec): Long {
        val source = if (bypass(dataSpec.uri.toString())) direct() else cached()
        listeners.forEach(source::addTransferListener)
        current = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = checkNotNull(current).read(buffer, offset, length)
    override fun getUri(): Uri? = current?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()
    override fun close() { try { current?.close() } finally { current = null } }
}

/**
 * Picks the delegate by scheme when a request is opened (local playlist, network segment, decrypting stream …). [files]: which
 * local addresses may be read (a playlist of an unknown source may name any).
 */
private class RoutingDataSource(private val files: (Uri) -> Boolean, private val local: () -> DataSource, private val pythonProxy: Boolean = false, private val http: (String) -> DataSource) : DataSource {
    private val listeners = ArrayList<TransferListener>(2)
    private var current: DataSource? = null
    /** Startup generation this source was created for, so a late open cannot land on the next episode's trace. */
    private val startupGen = StartupLog.generation()

    override fun addTransferListener(transferListener: TransferListener) { listeners.add(transferListener) }

    override fun open(dataSpec: DataSpec): Long {
        val openStart = StartupLog.now()
        val scheme = dataSpec.uri.scheme?.lowercase()
        try {
            // DefaultDataSource also supports transports (e.g. UDP) outside OkHttp.
            if (pythonProxy && scheme != "http" && scheme != "https" && scheme != "file" && scheme != null) {
                throw IOException("Python 代理流不支持该媒体协议")
            }
            val source = when (scheme) {
                CENC_SCHEME -> CencDataSource()
                "tdfile" -> throw IOException("公开频道媒体播放功能已移除")
                "http", "https" -> http(dataSpec.uri.toString())
                null, "file", "content", "asset", "rawresource", "android.resource" -> if (files(dataSpec.uri)) local() else throw IOException("不支持的播放地址")
                else -> local()
            }
            listeners.forEach(source::addTransferListener)
            current = source
            val length = source.open(dataSpec)
            val openElapsed = StartupLog.now() - openStart
            if (scheme == "http" || scheme == "https") StartupLog.markHttpOpen(startupGen)
            // Exo has no separate length-probe round trip: the length discovery is fused into open, so a known
            // length records the open elapsed as the probe time. LENGTH_UNSET keeps probeMs unset ("-").
            // The ParallelRange path records its real probe inside open (SharedRangeBlockCache) before this
            // returns, and first-record-wins keeps that value.
            if (length > 0L) StartupLog.recordProbe(startupGen, openElapsed)
            return length
        } finally {
            // Recorded even when open throws; first-record-wins keeps later opens out of the startup trace.
            StartupLog.recordOpen(startupGen, StartupLog.now() - openStart)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = checkNotNull(current).read(buffer, offset, length)
    override fun getUri(): Uri? = current?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()
    override fun close() { try { current?.close() } finally { current = null } }
}

/**
 * Transparently unwraps PNG `roUd`-encapsulated HLS playlists / MPEG-TS segments while keeping zero buffering
 * overhead for all ordinary streams (only activates when the first 8 bytes match PNG magic `\x89PNG\r\n\x1a\n`).
 */
private class RoUdUnwrappingDataSource(private val upstream: DataSource) : DataSource {
    private var headBuf: ByteArray? = null
    private var headLen = 0
    private var headPos = 0
    private var unwrapped: ByteArray? = null
    private var unwrappedPos = 0

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        headBuf = null; headLen = 0; headPos = 0; unwrapped = null; unwrappedPos = 0
        val upstreamLen = upstream.open(dataSpec)
        if (dataSpec.position > 0L) return upstreamLen
        val peek = ByteArray(8)
        var got = 0
        while (got < 8) {
            val n = upstream.read(peek, got, 8 - got)
            if (n == C.RESULT_END_OF_INPUT) break
            got += n
        }
        if (RoUdPng.isPng(peek, got)) {
            val maxBytes = 32 shl 20
            val out = java.io.ByteArrayOutputStream(maxOf(65_536, if (upstreamLen > 0 && upstreamLen <= maxBytes) upstreamLen.toInt() else 65_536))
            out.write(peek, 0, got)
            val tmp = ByteArray(32_768)
            var total = got
            while (total < maxBytes) {
                val n = upstream.read(tmp, 0, minOf(tmp.size, maxBytes - total))
                if (n == C.RESULT_END_OF_INPUT) break
                out.write(tmp, 0, n)
                total += n
            }
            val decoded = RoUdPng.unwrap(out.toByteArray(), maxBytes)
            unwrapped = decoded
            unwrappedPos = 0
            return decoded.size.toLong()
        }
        headBuf = peek
        headLen = got
        headPos = 0
        return upstreamLen
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        unwrapped?.let { data ->
            if (unwrappedPos >= data.size) return C.RESULT_END_OF_INPUT
            val take = minOf(length, data.size - unwrappedPos)
            System.arraycopy(data, unwrappedPos, buffer, offset, take)
            unwrappedPos += take
            return take
        }
        headBuf?.let { hb ->
            if (headPos < headLen) {
                val take = minOf(length, headLen - headPos)
                System.arraycopy(hb, headPos, buffer, offset, take)
                headPos += take
                if (headPos >= headLen) headBuf = null
                return take
            }
            headBuf = null
        }
        return upstream.read(buffer, offset, length)
    }

    override fun getUri(): Uri? = upstream.uri
    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders
    override fun close() {
        headBuf = null; headLen = 0; headPos = 0; unwrapped = null; unwrappedPos = 0
        upstream.close()
    }
}

/** First-use costs of the player (codec lists, native FFmpeg, HTTP client), paid in the background after launch. */
internal object PlayerWarmup {
    fun run() {
        runCatching { PlayerHttp.client }
        runCatching { androidx.media3.decoder.ffmpeg.FfmpegLibrary.isAvailable() }
        for (mime in listOf(MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265, MimeTypes.AUDIO_AAC))
            runCatching { androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(mime, false, false) }
        runCatching { EpisodeCache.index() }
    }
}

/** The tuned player every screen uses. */
internal object PlayerFactory {
    /**
     * A player and the preload manager sharing its renderers, load control and media-source factory.
     * [currentPlayingIndex] mirrors the playing episode for the manager's status control, which
     * Media3 only ever feeds the absolute ranking index (see [PreloadPolicy.statusForIndex]);
     * it is read on the preload thread, hence atomic. Update it through [setCurrentPlayingIndex]
     * so the control, the manager's ranking and re-staging never disagree.
     */
    class PlayerWithPreload(
        val player: ExoPlayer,
        val preloadManager: androidx.media3.exoplayer.source.preload.DefaultPreloadManager,
        val currentPlayingIndex: java.util.concurrent.atomic.AtomicInteger,
    ) {
        /** Moves the playing position and re-stages preloads around it (distances, not absolute indices). */
        fun setCurrentPlayingIndex(index: Int) {
            currentPlayingIndex.set(index)
            preloadManager.setCurrentPlayingIndex(index)
            preloadManager.invalidate()
        }
    }

    fun create(context: Context, kind: ResumeBufferKind = ResumeBufferKind.LongVideo): ExoPlayer =
        applySettings(ExoPlayer.Builder(context, DecoderCaps.renderers(context)))
            .setLoadControl(loadControl(context, kind))
            .build()

    /**
     * Builds the player together with its DefaultPreloadManager so next-episode preloads reuse
     * the player's components instead of a second stack. Staging comes from [PreloadPolicy]
     * (the playlist-model PreloadConfiguration does not apply to single-source playback).
     * Release the manager before the player.
     */
    fun createWithPreload(
        context: Context,
        kind: ResumeBufferKind = ResumeBufferKind.LongVideo,
        kindProvider: (() -> ResumeBufferKind)? = null,
    ): PlayerWithPreload {
        // The control receives the absolute index passed to add(item, index); PreloadPolicy
        // converts it to a distance from this live playing index (Media3 never does).
        val currentPlayingIndex = java.util.concurrent.atomic.AtomicInteger(-1)
        val builder = androidx.media3.exoplayer.source.preload.DefaultPreloadManager.Builder(
            context,
            PreloadPolicy.statusControl { currentPlayingIndex.get() },
        )
            .setRenderersFactory(DecoderCaps.renderers(context))
            .setLoadControl(loadControl(context, kind, kindProvider))
            .setMediaSourceFactory(PlayerSources.preloadFactory(context))
        val manager = builder.build()
        val player = builder.buildExoPlayer(applySettings(ExoPlayer.Builder(context)))
        return PlayerWithPreload(player, manager, currentPlayingIndex)
    }

    /** The PlayerFactory settings every ExoPlayer gets, whichever builder path constructs it. */
    private fun applySettings(builder: ExoPlayer.Builder): ExoPlayer.Builder = builder
        // Within a second a key frame is taken (instant); otherwise the exact position is decoded.
        .setSeekParameters(SeekParameters(1_000_000L, 1_000_000L))
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)

    /**
     * Cold start after 1.5 s of media ([BufferPolicy.BUFFER_FOR_PLAYBACK_MS], the only
     * cold threshold); post-start resumes (seek and rebuffer alike) wait for the user's
     * resume setting for [kind] (PlaybackSettings.resumeBufferMs(kind)), and the prebuffer
     * byte ceiling is the user's
     * [PlaybackSettings.maxPrebufferMb]. Settings are read here at build time — a new
     * playback session builds a fresh control, so changes apply without an app restart;
     * within a session the resume setting is also read dynamically by
     * [AdaptiveLoadControl]'s provider, while the byte ceiling and the delegate's
     * after-rebuffer value below take effect from the next session. [kindProvider],
     * when given, re-reads the session's current kind per judgement (a live
     * channel list switching to replay reclassifies Live → LongVideo without
     * rebuilding the player); the delegate's snapshot stays [kind]. Main playback
     * and the preload manager build through here with their session kind; novel
     * video takes the LongVideo default. The byte ceiling is a per-player target over the shared allocator
     * pool (a shared-pool total calibre, not a precise per-stream ahead figure), and
     * the largest tier is applied as set with no silent low-memory capping.
     */
    fun loadControl(
        context: Context,
        kind: ResumeBufferKind = ResumeBufferKind.LongVideo,
        kindProvider: (() -> ResumeBufferKind)? = null,
    ): AdaptiveLoadControl {
        // 泛型 getSystemService(Class) 是 API 23 才有的，Android 5 上要用字符串版本
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mb = if (am.isLowRamDevice) 128 else am.memoryClass
        val delegate = DefaultLoadControl.Builder()
            .setAllocator(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
            .setBufferDurationsMs(
                BufferPolicy.MIN_BUFFER_MS, BufferPolicy.MAX_BUFFER_MS,
                BufferPolicy.BUFFER_FOR_PLAYBACK_MS, PlaybackSettings.resumeBufferMs(kind),
            )
            .setTargetBufferBytes(BufferPolicy.prebufferBytes(PlaybackSettings.maxPrebufferMb))
            // Byte ceiling vs duration cap: whichever binds first stops loading.
            .setPrioritizeTimeOverSizeThresholds(false)
            .apply { if (mb >= BufferPolicy.MEMORY_CLASS_HIGH_MB) setBackBuffer(BufferPolicy.BACK_BUFFER_MS, true) }
            .build()
        // Wrapped so post-start resumes follow the user's resume setting uniformly
        // (see AdaptiveLoadControl); cold start is the delegate's 1.5 s alone. Player
        // and preload manager keep sharing this one instance, exactly as they shared
        // the bare DefaultLoadControl; the wrapper's latch state is keyed by PlayerId,
        // so preload lifecycle events cannot reset the main player's gate. The resume
        // provider reads the kind's setting dynamically per judgement (never a
        // construction-time snapshot), so a settings change — or a kind change via
        // kindProvider — applies at the next seek/stall in the same session.
        return AdaptiveLoadControl(delegate, resumeMsProvider = {
            PlaybackSettings.resumeBufferMs(kindProvider?.invoke() ?: kind).toLong()
        })
    }
}
