package com.iduanju.jiebudiao.plugin

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [PluginStore.download] builds a fresh request via [PluginStore.downloadRequest] on every
 * redirect hop (0..5), so asserting the header on the constructed request covers each hop:
 * no hop can reuse a headerless request, and the header follows redirects to any host.
 */
class PluginStoreDownloadRequestTest {

    @Test fun downloadRequestCarriesClientHeader() {
        val request = PluginStore.downloadRequest("https://example.com/subscription.json".toHttpUrl())
        assertEquals("JieBuDiao-App/1", request.header("X-JieBuDiao-Client"))
        assertEquals(listOf("JieBuDiao-App/1"), request.headers("X-JieBuDiao-Client"))
    }
}
