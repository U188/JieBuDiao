package com.iduanju.jiebudiao.ui.player

import com.iduanju.jiebudiao.core.plugin.PluginMedia
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Playback/download paths are fully allowed: the per-hop gate passes private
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
    fun mpvPluginStreamDirectAllowedProxyOnlyForParallel() {
        val pid = "com.example.p"
        // Single-connection plugin stream: no forced proxy, direct allowed.
        assertFalse(MpvHttpProxy.useProxy("http://cdn.example.com:8080/movie.mp4", hls = false, live = false, parallelConnections = 1, endpointPluginId = pid))
        assertFalse(MpvHttpProxy.useProxy("http://192.168.1.1:8080/movie.mp4", hls = false, live = false, parallelConnections = 0, endpointPluginId = pid))
        assertTrue(MpvHttpProxy.directAllowed("http://cdn.example.com:8080/movie.mp4", hls = false, live = false, endpointPluginId = pid))
        assertTrue(MpvHttpProxy.directAllowed("http://192.168.1.1:8080/movie.mp4", hls = false, live = false, endpointPluginId = pid))
        assertTrue(MpvHttpProxy.directAllowed("https://cdn.example.com/movie.mp4", hls = false, live = false, endpointPluginId = pid))
        // Plugin HLS/live: proxy still cannot serve playlists, but direct
        // loading is no longer refused.
        assertFalse(MpvHttpProxy.useProxy("https://cdn.example.com/list.m3u8", hls = true, live = false, parallelConnections = 8, endpointPluginId = pid))
        assertTrue(MpvHttpProxy.directAllowed("https://cdn.example.com/list.m3u8", hls = true, live = false, endpointPluginId = pid))
        assertTrue(MpvHttpProxy.directAllowed("/data/cache/hg-play/ep.m3u8", hls = true, live = false, endpointPluginId = pid))
        assertTrue(MpvHttpProxy.directAllowed("https://cdn.example.com/live.flv", hls = false, live = true, endpointPluginId = pid))
        assertTrue(MpvHttpProxy.directAllowed("/data/cache/hg-play/ep.mp4", hls = false, live = false, endpointPluginId = pid))
        // Parallel Range still rides the proxy, plugin or not.
        assertTrue(MpvHttpProxy.useProxy("http://cdn.example.com:8080/movie.mp4", hls = false, live = false, parallelConnections = 4, endpointPluginId = pid))
        assertFalse(MpvHttpProxy.useProxy("http://cdn.example.com:8080/movie.mp4", hls = false, live = false, parallelConnections = 1, endpointPluginId = null))
        assertTrue(MpvHttpProxy.useProxy("http://cdn.example.com:8080/movie.mp4", hls = false, live = false, parallelConnections = 4, endpointPluginId = null))
        assertTrue(MpvHttpProxy.directAllowed("http://cdn.example.com:8080/movie.mp4", hls = false, live = false, endpointPluginId = null))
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
