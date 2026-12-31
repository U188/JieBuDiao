package com.iduanju.jiebudiao.playback

import com.iduanju.jiebudiao.core.plugin.PluginHost
import okhttp3.HttpUrl
import okhttp3.Request

internal fun Request.redirectMedia(next: HttpUrl): Request {
    val target = next.newBuilder().username("").password("").build()
    val builder = newBuilder().url(target)
    if (!PluginHost.sameHttpOrigin(url, target)) {
        headers.names().filter { PluginHost.isCredentialHeader(it) }.forEach(builder::removeHeader)
    }
    return builder.build()
}
