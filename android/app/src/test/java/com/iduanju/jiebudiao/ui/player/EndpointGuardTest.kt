package com.iduanju.jiebudiao.ui.player

import com.iduanju.jiebudiao.core.plugin.PluginMedia
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Endpoint-stream request gate: an IP literal passes only as the exact granted
 * endpoint; a domain passes only on the plugin media whitelist over the
 * standard scheme/port pair. Redirects / HLS sub-resources to an arbitrary
 * public domain or non-standard port must not ride the endpoint grant.
 */
class EndpointGuardTest {

    private val granted = "http://203.0.113.7:8080"
    private fun allowed(url: String): Boolean = endpointRequestAllowed(
        url.toHttpUrl(),
        isGrantedEndpoint = { "${it.scheme}://${it.host}:${it.port}" == granted },
        isWhitelistedDomain = { it == "cdn.example.com" || it.endsWith(".cdn.example.com") },
    )

    @Test
    fun grantedEndpointPassesAndOtherIpPortSchemeDoNot() {
        assertTrue(allowed("http://203.0.113.7:8080/movie.mp4"))
        assertFalse(allowed("http://203.0.113.7:2375/movie.mp4"))
        assertFalse(allowed("https://203.0.113.7:8080/movie.mp4"))
        assertFalse(allowed("http://198.51.100.9:8080/movie.mp4"))
        assertFalse(allowed("http://192.168.1.1:8080/movie.mp4"))
    }

    @Test
    fun domainMustBeWhitelistedOnStandardPair() {
        assertTrue(allowed("https://cdn.example.com/seg.ts"))
        assertTrue(allowed("https://a.cdn.example.com/seg.ts"))
        assertTrue(allowed("http://cdn.example.com/subs.vtt"))
        // The diagnosed escape: arbitrary domain / non-standard port.
        assertFalse(allowed("http://evil.example:2375/seg.ts"))
        assertFalse(allowed("https://evil.example/seg.ts"))
        assertFalse(allowed("https://cdn.example.com:2375/seg.ts"))
        assertFalse(allowed("https://cdn.example.com:80/seg.ts"))
        assertFalse(allowed("http://cdn.example.com:443/seg.ts"))
        assertFalse(allowed("https://localhost/seg.ts"))
        assertFalse(allowed("https://box.local/seg.ts"))
        assertFalse(allowed("https://user:pass@cdn.example.com/seg.ts"))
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
