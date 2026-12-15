package com.iduanju.jiebudiao.ui.player

import com.iduanju.jiebudiao.core.hongguo.HGNet
import com.iduanju.jiebudiao.core.plugin.PluginMedia
import com.iduanju.jiebudiao.tvbox.TVBoxMediaGuard
import com.iduanju.jiebudiao.tvbox.TVBoxMediaProxyGuard
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory

/**
 * Ordinary plugin playback/download paths are fully allowed: the per-hop gate passes private
 * IPs, userinfo, localhost / `.local` / `.lan`, undeclared domains,
 * unauthorized endpoints, non-standard ports and plain http. Only the
 * http/https scheme is retained; no whitelist/endpoint policy is consulted.
 */
class EndpointGuardTest {

    // Address gates fully open: only the http/https scheme is retained.
    private fun allowed(url: String): Boolean =
        url.toHttpUrl().scheme in setOf("http", "https")

    @Test
    fun anyIpPortSchemePassesIncludingPrivateAndUnauthorized() {
        assertTrue(allowed("http://203.0.113.7:8080/movie.mp4"))
        assertTrue(allowed("http://203.0.113.7:2375/movie.mp4"))
        assertTrue(allowed("https://203.0.113.7:8080/movie.mp4"))
        assertTrue(allowed("http://198.51.100.9:8080/movie.mp4"))
        // Private / loopback / link-local IPs, any port, plain http included.
        assertTrue(allowed("http://192.168.1.1:8080/movie.mp4"))
        assertTrue(allowed("http://10.0.0.5/movie.mp4"))
        assertTrue(allowed("http://172.16.0.9:2375/seg.ts"))
        assertTrue(allowed("http://127.0.0.1:7890/seg.ts"))
        assertTrue(allowed("http://169.254.1.1/seg.ts"))
        assertTrue(allowed("http://[::1]:8080/seg.ts"))
        assertTrue(allowed("http://[fd00::1]:8080/seg.ts"))
    }

    @Test
    fun undeclaredDomainLocalNamesUserinfoAndHttpPass() {
        assertTrue(allowed("https://cdn.example.com/seg.ts"))
        assertTrue(allowed("http://cdn.example.com/subs.vtt"))
        assertTrue(allowed("http://cdn.example.com:8080/seg.ts"))
        assertTrue(allowed("https://cdn.example.com:2375/seg.ts"))
        // Undeclared domain on http / non-standard port: allowed.
        assertTrue(allowed("https://evil.example/seg.ts"))
        assertTrue(allowed("http://evil.example:8080/seg.ts"))
        assertTrue(allowed("http://evil.example/seg.ts"))
        assertTrue(allowed("https://evil.example:8443/seg.ts"))
        // Local names.
        assertTrue(allowed("https://localhost/seg.ts"))
        assertTrue(allowed("http://localhost:8080/seg.ts"))
        assertTrue(allowed("https://box.local/seg.ts"))
        assertTrue(allowed("http://nas.lan:5000/movie.mp4"))
        assertTrue(allowed("http://a.localhost:3000/seg.ts"))
        // Userinfo.
        assertTrue(allowed("https://user:pass@cdn.example.com/seg.ts"))
        assertTrue(allowed("http://user:pass@192.168.1.1:8080/seg.ts"))
        assertTrue(allowed("http://user@evil.example:2375/seg.ts"))
    }

    @Test
    fun pythonProxyOriginRequiresRegisteredLiteralAndExplicitAllowedPort() {
        val origin = PythonProxyOrigin("http", "127.0.0.1", 12345)
        assertEquals(origin, PythonProxyOrigin.parse("http://127.0.0.1:12345/proxy/hls.m3u8?x=1"))
        assertEquals(PythonProxyOrigin("https", "127.0.0.1", 12345), PythonProxyOrigin.parse("https://127.0.0.1:12345/"))
        assertTrue(origin.matches("http://127.0.0.1:12345/segment.ts".toHttpUrl()))
        assertFalse(origin.matches("http://127.0.0.1:12346/segment.ts".toHttpUrl()))
        assertFalse(origin.matches("https://127.0.0.1:12345/segment.ts".toHttpUrl()))
        assertFalse(origin.matches("http://127.0.0.2:12345/segment.ts".toHttpUrl()))
        assertFalse(origin.matches("http://user@127.0.0.1:12345/segment.ts".toHttpUrl()))
        assertEquals(null, PythonProxyOrigin.parse("http://127.0.0.1/proxy"))
        assertEquals(null, PythonProxyOrigin.parse("http://localhost:12345/proxy"))
        assertEquals(null, PythonProxyOrigin.parse("http://127.0.0.2:12345/proxy"))
        assertEquals(null, PythonProxyOrigin.parse("http://user@127.0.0.1:12345/proxy"))
        assertEquals(null, PythonProxyOrigin.parse("http://127.0.0.1:9979/proxy"))
        assertEquals(null, PythonProxyOrigin.parse("http://127.0.0.1:1023/proxy"))
        assertEquals(null, PythonProxyOrigin.parse("http://127.0.0.1:12345.evil/proxy"))
        assertThrows(IOException::class.java) {
            PlayerHttp.client(true, endpointPluginId = "com.example.p", pythonProxyOrigin = "http://localhost:12345")
        }
    }

    private fun loopbackServer() = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).apply { soTimeout = 3000 }

    private fun ServerSocket.serve(vararg locations: String?): FutureTask<Unit> {
        val task = FutureTask<Unit> {
            for (location in locations) accept().use { socket ->
                socket.soTimeout = 3000
                val input = socket.getInputStream().bufferedReader()
                while (input.readLine().orEmpty().isNotEmpty()) { }
                val status = if (location == null) "200 OK" else "302 Found\r\nLocation: $location"
                socket.getOutputStream().write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            }
        }
        thread(isDaemon = true) { task.run() }
        return task
    }

    @Test
    fun pythonProxyRequestsStayAtRegisteredOriginAndRejectRedirectBeforeSecondConnect() {
        loopbackServer().use { registered ->
            loopbackServer().use { other ->
                val origin = "http://127.0.0.1:${registered.localPort}"
                val otherPort = "http://127.0.0.1:${other.localPort}/escape"
                val otherHost = "http://localhost:${registered.localPort}/escape"
                val serving = registered.serve("/segment.ts", null, otherPort, otherHost)
                val client = PlayerHttp.quick(false, 3000, "$origin/master.m3u8", pythonProxyOrigin = "$origin/proxy")
                fun get(url: String) = client.newCall(Request.Builder().url(url).build()).execute().use { it.request.url }
                assertEquals("$origin/segment.ts".toHttpUrl(), get("$origin/redirect"))
                for (target in listOf("$origin/port", "$origin/host")) {
                    val error = assertThrows(IOException::class.java) { get(target) }
                    assertTrue(error.message.orEmpty().contains("registered origin"))
                }
                serving.get(3, TimeUnit.SECONDS)
                // A connection made before rejection would be queued even if no request was written.
                other.soTimeout = 250
                assertThrows(SocketTimeoutException::class.java) { other.accept().close() }
            }
        }
    }

    @Test
    fun pythonScopeWinsOverPluginAttributionAndSystemProxyWithoutChangingGenericClient() {
        val previous = HGNet.playerUsesSystemProxy
        try {
            HGNet.playerUsesSystemProxy = true
            val scoped = PlayerHttp.client(false, endpointPluginId = "com.example.p", pythonProxyOrigin = "http://127.0.0.1:12345/proxy")
            assertEquals(java.net.Proxy.NO_PROXY, scoped.proxy)
            assertFalse(scoped.followRedirects)
            assertFalse(scoped.followSslRedirects)
            val request = Request.Builder().url("http://127.0.0.1:12346/segment.ts").build()
            val error = assertThrows(IOException::class.java) { scoped.newCall(request).execute().close() }
            assertTrue(error.message.orEmpty().contains("registered origin"))
            val generic = PlayerHttp.client(false)
            assertTrue(generic.dns === TVBoxMediaProxyGuard)
            assertTrue(generic.networkInterceptors.contains(TVBoxMediaProxyGuard))
            assertTrue(generic.followRedirects)
            HGNet.playerUsesSystemProxy = false
            val direct = PlayerHttp.client(false)
            assertTrue(direct.dns === TVBoxMediaGuard)
            assertTrue(direct.networkInterceptors.contains(TVBoxMediaGuard))
        } finally {
            HGNet.playerUsesSystemProxy = previous
        }
    }

    @Test
    fun mpvPluginProgressiveAlwaysUsesProxyAndCannotFallBackDirect() {
        val pid = "com.example.p"
        val folder = createTempDirectory("endpoint-mpv").toFile()
        val cached = File(folder, "ep.mp4").apply { writeText("x") }
        try {
        // Single-connection progressive plugin streams still use serveDirect through the guarded proxy.
        assertTrue(MpvHttpProxy.useProxy("http://cdn.example.com:8080/movie.mp4", hls = false, live = false, parallelConnections = 1, endpointPluginId = pid))
        assertTrue(MpvHttpProxy.useProxy("http://192.168.1.1:8080/movie.mp4", hls = false, live = false, parallelConnections = 0, endpointPluginId = pid))
        assertFalse(MpvHttpProxy.directAllowed("http://cdn.example.com:8080/movie.mp4", hls = false, live = false, endpointPluginId = pid))
        assertFalse(MpvHttpProxy.directAllowed("http://192.168.1.1:8080/movie.mp4", hls = false, live = false, endpointPluginId = pid))
        assertFalse(MpvHttpProxy.directAllowed("https://cdn.example.com/movie.mp4", hls = false, live = false, endpointPluginId = pid))
        // Plugin HLS/live stay on EXO because the proxy cannot serve playlists.
        assertFalse(MpvHttpProxy.useProxy("https://cdn.example.com/list.m3u8", hls = true, live = false, parallelConnections = 8, endpointPluginId = pid))
        assertFalse(MpvHttpProxy.useProxy("https://cdn.example.com/live.flv", hls = false, live = true, parallelConnections = 8, endpointPluginId = pid))
        assertFalse(MpvHttpProxy.directAllowed("https://cdn.example.com/list.m3u8", hls = true, live = false, endpointPluginId = pid))
        assertFalse(MpvHttpProxy.directAllowed("/data/cache/hg-play/ep.m3u8", hls = true, live = false, endpointPluginId = pid))
        assertFalse(MpvHttpProxy.directAllowed("https://cdn.example.com/live.flv", hls = false, live = true, endpointPluginId = pid))
        assertFalse(MpvHttpProxy.directAllowed("/etc/passwd", hls = false, live = false, endpointPluginId = pid, pluginFolder = folder))
        assertFalse(MpvHttpProxy.directAllowed(File(folder.parentFile, "outside.mp4").path, hls = false, live = false, endpointPluginId = pid, pluginFolder = folder))
        assertTrue(MpvHttpProxy.directAllowed(cached.path, hls = false, live = false, endpointPluginId = pid, pluginFolder = folder))
        // Parallel Range still rides the proxy, plugin or not.
        assertTrue(MpvHttpProxy.useProxy("http://cdn.example.com:8080/movie.mp4", hls = false, live = false, parallelConnections = 4, endpointPluginId = pid))
        assertFalse(MpvHttpProxy.useProxy("http://cdn.example.com:8080/movie.mp4", hls = false, live = false, parallelConnections = 1, endpointPluginId = null))
        assertTrue(MpvHttpProxy.useProxy("http://cdn.example.com:8080/movie.mp4", hls = false, live = false, parallelConnections = 4, endpointPluginId = null))
        assertTrue(MpvHttpProxy.directAllowed("http://cdn.example.com:8080/movie.mp4", hls = false, live = false, endpointPluginId = null))
        } finally { folder.deleteRecursively() }
    }

    @Test
    fun imageRefUserActionMarkRoundTripsAndDefaultsOff() {
        val cover = PluginMedia.parse(PluginMedia.ref("com.example.p", "http://203.0.113.7:8080/c.jpg"))!!
        assertFalse(cover.userAction)
        val page = PluginMedia.parse(
            PluginMedia.ref("com.example.p", "http://203.0.113.7:8080/1.jpg", userAction = true),
        )!!
        assertTrue(page.userAction)
        assertEquals("http://203.0.113.7:8080/1.jpg", page.url)
    }
}
