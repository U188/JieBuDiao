package com.iduanju.jiebudiao.core.plugin

import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class PluginInstallHttpTest {
    @Test fun `install client uses isolated compatibility TLS without redirects or cookies`() {
        val defaultClient = OkHttpClient()
        val install = PluginInstallHttp.client
        val imageTls = PluginImageHttp.clientForAuthorizedUrl("https://covers.example.test/".toHttpUrl())

        assertFalse(install.followRedirects)
        assertFalse(install.followSslRedirects)
        assertSame(CookieJar.NO_COOKIES, install.cookieJar)
        assertSame(defaultClient.hostnameVerifier, install.hostnameVerifier)
        assertNotSame(imageTls.connectionPool, install.connectionPool)
    }

    @Test fun `install client allows http private userinfo and non-standard ports`() {
        // Address gates are open: these reach the network layer (loopback
        // discard port refuses) instead of the old HTTPS:443 gate rejection.
        for (url in listOf(
            "http://127.0.0.1:9/plugin.json",
            "https://127.0.0.1:8443/plugin.json",
            "http://user:pass@127.0.0.1:9/plugin.json",
            "http://localhost:9/plugin.json",
        )) {
            assertThrows(url, IOException::class.java) {
                PluginInstallHttp.client.newCall(Request.Builder().url(url).build()).execute().close()
            }
        }
        assertThrows(IOException::class.java) {
            PluginInstallHttp.updateClient.newCall(
                Request.Builder().url("http://127.0.0.1:9/update.json").build()
            ).execute().close()
        }
    }
}
