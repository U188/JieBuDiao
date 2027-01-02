package com.iduanju.jiebudiao.ui.player

import android.content.Context
import com.iduanju.jiebudiao.core.hongguo.HGStream
import com.iduanju.jiebudiao.core.tvbox.HttpIn
import com.iduanju.jiebudiao.core.tvbox.LocalServer
import com.iduanju.jiebudiao.core.tvbox.ProxyReply
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID
import java.security.SecureRandom
import java.util.LinkedHashMap

/** A per-cast capability URL map; renderer never learns source credentials or source URLs. */
internal class DlnaProxy internal constructor(
    private val context: Context?,
    private val server: LocalServer,
    private val token: String,
    private val address: String,
    private val stream: HGStream,
    private val endpointPluginId: String?,
    private val allowedClient: String,
) {
    private val resourceLock = Any()
    @Volatile private var lastTraffic = -TRAFFIC_WINDOW_MS
    internal fun recentTraffic() = android.os.SystemClock.elapsedRealtime() - lastTraffic < TRAFFIC_WINDOW_MS
    private val resources = HashMap<String, URI>()
    private val resourceIds = LinkedHashMap<URI, String>(32, 0.75f, true)
    private val currentManifestUris = LinkedHashSet<URI>()
    private var coverUri: URI? = null
    private val inlineManifest = stream.hlsManifest
    private val manifest = inlineManifest?.let { register(URI(stream.url), primary = true) }
    private val main = manifest ?: register(URI(stream.url), primary = true)
    val url: String get() = "http://$address:${server.port}/$token/$main"

    internal fun register(uri: URI, primary: Boolean = false): String = synchronized(resourceLock) {
        resourceIds[uri]?.let { id ->
            trimResources()
            return@synchronized id
        }
        val id = UUID.randomUUID().toString().replace("-", "")
        resourceIds[uri] = id
        resources[id] = uri
        trimResources()
        id
    }

    private fun registerCurrent(uri: URI): String = synchronized(resourceLock) {
        currentManifestUris += uri
        register(uri)
    }

    private fun rewriteCurrentManifest(text: String, base: URI): String = synchronized(resourceLock) {
        currentManifestUris.clear()
        rewriteHls(text, base) { uri -> "http://$address:${server.port}/$token/${registerCurrent(uri)}" }
    }

    private fun trimResources() {
        while (resourceIds.size > MAX_RESOURCES) {
            // Preserve the initial resource, current cover, and URIs in the manifest being
            // rewritten. If that manifest alone exceeds capacity, its oldest URLs can expire.
            val initialUri = runCatching { URI(stream.url) }.getOrNull()
            val evict = resourceIds.entries.firstOrNull { (uri, _) ->
                uri != initialUri && uri != coverUri && uri !in currentManifestUris
            } ?: resourceIds.entries.firstOrNull { (uri, _) ->
                uri != initialUri && uri != coverUri
            }
                ?: return
            resourceIds.remove(evict.key)
            resources.remove(evict.value)
            currentManifestUris.remove(evict.key)
        }
    }

    fun cover(url: String?): String? = url?.let { value -> runCatching {
        val uri = URI(value)
        synchronized(resourceLock) {
            coverUri = uri
            "http://$address:${server.port}/$token/${register(uri)}"
        }
    }.getOrNull() }
    fun stop() = synchronized(resourceLock) {
        server.stop(); resources.clear(); resourceIds.clear(); currentManifestUris.clear(); coverUri = null
        context?.let { DlnaCastService.stop(it, token) }
    }

    internal fun handle(req: HttpIn): ProxyReply {
        if (req.remote.hostAddress != allowedClient) return ProxyReply.text("forbidden", 403)
        if (req.method !in setOf("GET", "HEAD")) return ProxyReply.text("method not allowed", 405)
        val parts = req.path.trim('/').split('/')
        if (parts.size != 2 || parts[0] != token) return ProxyReply.text("not found", 404)
        val source = synchronized(resourceLock) {
            resources[parts[1]]?.also { resourceIds[it] }
        } ?: return ProxyReply.text("not found", 404)
        if (parts[1] == manifest && inlineManifest != null) {
            val rewritten = rewriteCurrentManifest(inlineManifest, URI(stream.url))
            val bytes = rewritten.toByteArray(StandardCharsets.UTF_8)
            return hlsReply(200, req.method, bytes)
        }
        val cleanUrl = cleanSourceUrl(source)
        val sameOrigin = sameOriginForResource(URI(stream.url), source)
        val knownHls = shouldReadAsHls(stream, source, "")
        val upstreamMethod = if (req.method == "HEAD" && knownHls) "GET" else req.method
        val request = Request.Builder().url(cleanUrl).method(upstreamMethod, null)
        // Keep byte ranges over the wire; OkHttp's transparent gzip would invalidate lengths/ranges.
        resourceRequestHeaders(stream.headers, req.headers["range"], sameOrigin).forEach { (k, v) -> request.header(k, v) }
        if (sameOrigin && source.rawUserInfo != null) {
            val decodedUserInfo = source.userInfo ?: source.rawUserInfo
            request.header("Authorization", "Basic " + android.util.Base64.encodeToString(decodedUserInfo.toByteArray(StandardCharsets.UTF_8), android.util.Base64.NO_WRAP))
        }
        val client = PlayerHttp.proxyClient(stream.lan, cleanUrl, endpointPluginId, stream.pythonProxyOrigin)
        var response = client.newCall(request.build()).execute()
        var fetchedAsGet = upstreamMethod == "GET"
        if (req.method == "HEAD" && upstreamMethod == "HEAD" && shouldReadAsHls(stream, source, response.header("Content-Type").orEmpty())) {
            response.close()
            response = client.newCall(request.method("GET", null).build()).execute()
            fetchedAsGet = true
        }
        var responseHandedOff = false
        try {
            val responseType = response.header("Content-Type").orEmpty()
            val playlistProbe = if (fetchedAsGet) response.peekBody(minOf(16 * 1024L, MAX_HLS_HEAD_BYTES.toLong())).bytes() else ByteArray(0)
            val hls = shouldReadAsHls(stream, source, responseType, playlistProbe)
            if (hls) {
                val body = response.body?.byteStream()?.let { readBounded(it, MAX_HLS_HEAD_BYTES) } ?: ByteArray(0)
                if (body.size > MAX_HLS_HEAD_BYTES) {
                    return ProxyReply(502, "application/vnd.apple.mpegurl", ByteArrayInputStream(ByteArray(0)), mapOf("Cache-Control" to "no-store"), 0)
                }
                val text = body.toString(StandardCharsets.UTF_8)
                if (!text.trimStart('\uFEFF', ' ', '\r', '\n', '\t').startsWith("#EXTM3U")) {
                    val headers = responseHeaders(response).toMutableMap().apply { put("Cache-Control", "no-store") }
                    return ProxyReply(response.code, responseType.ifEmpty { "application/octet-stream" }, ByteArrayInputStream(body), headers, body.size.toLong())
                }
                val rewritten = rewriteCurrentManifest(text, source)
                val bytes = rewritten.toByteArray(StandardCharsets.UTF_8)
                return hlsReply(response.code, req.method, bytes)
            }
            val length = response.header("Content-Length")?.toLongOrNull() ?: response.body?.contentLength() ?: -1L
            val headers = responseHeaders(response).toMutableMap()
            val input = response.body?.byteStream() ?: ByteArrayInputStream(ByteArray(0))
            val tracked = if (!response.isSuccessful) input else object : java.io.FilterInputStream(input) {
                override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
                    val bytes = super.read(buffer, offset, count)
                    if (bytes > 0) lastTraffic = android.os.SystemClock.elapsedRealtime()
                    return bytes
                }
            }
            val reply = ProxyReply(response.code, responseType.ifEmpty { "application/octet-stream" }, tracked, headers, length)
            responseHandedOff = true
            return reply
        } finally {
            if (!responseHandedOff) response.close()
        }
    }

    internal val resourceCount: Int get() = synchronized(resourceLock) { resources.size }
    internal fun hasResource(id: String): Boolean = synchronized(resourceLock) { id in resources }

    private fun responseHeaders(response: okhttp3.Response): Map<String, String> = linkedMapOf<String, String>().also { headers ->
        listOf("Content-Range", "Accept-Ranges", "Content-Length", "ETag", "Last-Modified", "Cache-Control").forEach { k -> response.header(k)?.let { headers[k] = it } }
    }

    private fun hlsReply(code: Int, method: String, bytes: ByteArray) = ProxyReply(
        code, "application/vnd.apple.mpegurl", if (method == "HEAD") ByteArrayInputStream(ByteArray(0)) else ByteArrayInputStream(bytes),
        mapOf("Cache-Control" to "no-store"), bytes.size.toLong()
    ).also {
        if (method == "GET" && code in 200..299 && bytes.isNotEmpty()) lastTraffic = android.os.SystemClock.elapsedRealtime()
    }

    companion object {
        private const val TRAFFIC_WINDOW_MS = 30_000L
        internal const val MAX_RESOURCES = 512
        internal const val MAX_HLS_HEAD_BYTES = 2 * 1024 * 1024

        internal fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray {
            val output = java.io.ByteArrayOutputStream(minOf(maxBytes, 8192))
            val buffer = ByteArray(8192)
            while (output.size() <= maxBytes) {
                val remaining = maxBytes + 1 - output.size()
                val count = input.read(buffer, 0, minOf(buffer.size, remaining))
                if (count < 0) break
                output.write(buffer, 0, count)
            }
            return output.toByteArray()
        }
        fun start(context: Context, stream: HGStream, endpointPluginId: String?, controlUrl: String): DlnaProxy {
            val source = runCatching { URI(stream.url) }.getOrNull()
            val validScheme = source?.scheme?.lowercase() in setOf("http", "https")
            val validHost = !source?.host.isNullOrBlank()
            val validPort = source?.port == -1 || source?.port in 1..65535
            if (!validScheme || !validHost || !validPort) {
                android.util.Log.w("DLNA", "Cast source rejected: parsed=${source != null}, scheme=${source?.scheme?.lowercase().orEmpty()}, hostPresent=$validHost, portValid=$validPort, kind=${stream.kind}, pythonProxy=${stream.pythonProxyOrigin != null}")
                throw IllegalArgumentException("当前视频地址无法通过 DLNA 代理播放")
            }
            val token = newToken()
            val ip = wifiIpv4(context) ?: throw IllegalStateException("无法获取手机 Wi-Fi IPv4 地址")
            lateinit var proxy: DlnaProxy
            val bound = LocalServer("dlna-proxy", false, 18980..18995) { proxy.handle(it) }
            val allowed = URI(controlUrl).host?.let { runCatching { java.net.InetAddress.getByName(it).hostAddress }.getOrNull() } ?: throw IllegalStateException("无效的投屏设备地址")
            proxy = DlnaProxy(context.applicationContext, bound, token, ip, stream, endpointPluginId, allowed)
            if (bound.start() == 0) throw IllegalStateException("无法启动投屏代理")
            try {
                DlnaCastService.start(context, token)
            } catch (t: Throwable) {
                proxy.stop()
                throw t
            }
            return proxy
        }

        internal fun newToken(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }

        internal fun wifiIpv4(context: Context): String? {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
            @Suppress("DEPRECATION")
            val legacy = wifi?.connectionInfo?.ipAddress ?: 0
            if (legacy != 0) return listOf(legacy and 255, legacy shr 8 and 255, legacy shr 16 and 255, legacy shr 24 and 255).joinToString(".")
            return runCatching { NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress && !it.isLoopbackAddress }?.hostAddress }.getOrNull()
        }

        internal fun rewriteHls(text: String, base: URI, local: (URI) -> String): String = text.lineSequence().joinToString("\n") { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                Regex("URI=\"([^\"]+)\"").replace(line) { m -> "URI=\"${local(base.resolve(m.groupValues[1]))}\"" }
            } else local(base.resolve(trimmed))
        }

        internal fun shouldReadAsHls(stream: HGStream, source: URI, contentType: String, prefix: ByteArray = ByteArray(0)): Boolean {
            val initial = runCatching { URI(stream.url) == source }.getOrDefault(false)
            val signature = prefix.toString(StandardCharsets.UTF_8).trimStart('\uFEFF', ' ', '\r', '\n', '\t').startsWith("#EXTM3U")
            return (initial && (stream.kind == com.iduanju.jiebudiao.core.hongguo.HGStreamKind.hls || stream.format?.lowercase() in setOf("hls", "m3u8"))) ||
                signature ||
                contentType.substringBefore(';').contains("mpegurl", ignoreCase = true) ||
                source.path.substringAfterLast('/', "").endsWith(".m3u8", true)
        }

        internal fun resourceRequestHeaders(streamHeaders: Map<String, String>, range: String?, sameOrigin: Boolean = true): Map<String, String> =
            linkedMapOf<String, String>().apply {
                putAll(if (sameOrigin) streamHeaders else streamHeaders.filterKeys { !com.iduanju.jiebudiao.core.plugin.PluginHost.isCredentialHeader(it) })
                put("Accept-Encoding", "identity")
                range?.let { put("Range", it) }
            }

        internal fun sameOriginForResource(from: URI, to: URI): Boolean {
            fun effectivePort(uri: URI): Int = uri.port.takeIf { it >= 0 } ?: when (uri.scheme?.lowercase()) {
                "http" -> 80
                "https" -> 443
                else -> -1
            }
            return from.scheme?.equals(to.scheme, ignoreCase = true) == true &&
                from.host?.equals(to.host, ignoreCase = true) == true &&
                effectivePort(from) == effectivePort(to)
        }

        internal fun cleanSourceUrl(source: URI): String {
            val authority = source.rawAuthority ?: throw IllegalArgumentException("Source URI must be hierarchical")
            val hostAuthority = authority.substringAfterLast('@')
            return buildString {
                append(source.scheme).append("://").append(hostAuthority)
                append(source.rawPath.orEmpty())
                source.rawQuery?.let { append('?').append(it) }
                source.rawFragment?.let { append('#').append(it) }
            }
        }
    }
}
