package com.iduanju.jiebudiao.ui.player

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginStreamRedirectOriginTest {
    @Test fun originIncludesSchemeHostAndPort() {
        fun same(from: String, to: String) =
            sameOriginForPluginRedirect(from.toHttpUrl(), to.toHttpUrl())

        assertTrue(same("https://media.example/path", "https://media.example/next"))
        assertFalse(same("https://media.example/path", "http://media.example/path"))
        assertFalse(same("https://media.example/path", "https://media.example:8443/next"))
        assertFalse(same("http://media.example/path", "https://media.example/path"))
        assertFalse(same("https://media.example/path", "https://other.example/path"))
    }

    @Test fun redirectHeaderPolicyDropsCredentialSemanticsOnlyAcrossOrigin() {
        val headers = linkedMapOf("Authorization" to "Bearer x", "Proxy-Authorization" to "Basic x", "Cookie2" to "x",
            "X-API-Key" to "secret", "X-Session-Token" to "session", "User-Agent" to "ua", "Accept" to "video/*", "Range" to "bytes=0-")
        val stripped = redirectHeaders(headers, sameOrigin = false)
        assertEquals(setOf("User-Agent", "Accept", "Range"), stripped.keys)
        assertEquals(headers, redirectHeaders(headers, sameOrigin = true))
        assertEquals("ua", stripped["User-Agent"])
    }

}
