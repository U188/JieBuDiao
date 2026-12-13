package com.iduanju.jiebudiao.novel

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Headers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginNovelRedirectOriginTest {
    @Test fun originIncludesSchemeHostAndPort() {
        fun same(from: String, to: String) =
            sameOriginForNovelRedirect(from.toHttpUrl(), to.toHttpUrl())

        assertTrue(same("https://audio.example/path", "https://audio.example/next"))
        assertFalse(same("https://audio.example/path", "https://audio.example:8443/next"))
        assertFalse(same("http://audio.example/path", "https://audio.example/path"))
        assertFalse(same("https://audio.example/path", "http://audio.example/path"))
        assertFalse(same("https://audio.example/path", "https://other.example/path"))
    }

    @Test fun actualRedirectHeadersRemoveCredentialsAndRetainMediaHeaders() {
        val original = Headers.Builder().add("Authorization", "Bearer x").add("Proxy-Authorization", "Basic x")
            .add("Cookie2", "c").add("X-API-Key", "k").add("User-Agent", "ua").add("Accept", "audio/*")
            .add("Range", "bytes=0-").build()
        val crossOrigin = stripCredentialRedirectHeaders(original, sameOrigin = false)
        listOf("Authorization", "Proxy-Authorization", "Cookie2", "X-API-Key").forEach { assertTrue(crossOrigin[it] == null) }
        assertEquals("ua", crossOrigin["User-Agent"])
        assertEquals("audio/*", crossOrigin["Accept"])
        assertEquals("bytes=0-", crossOrigin["Range"])
        assertEquals("Bearer x", stripCredentialRedirectHeaders(original, true)["Authorization"])
    }
}
