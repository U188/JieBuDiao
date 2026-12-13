package com.iduanju.jiebudiao.core.plugin

import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object PluginImageHttp {
    private const val CALL_TIMEOUT_SECONDS = 20L

    private val systemHttp = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(CookieJar.NO_COOKIES)
        .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()
    private val tlsHttp by lazy { PluginTls.clientFrom(systemHttp) }

    /**
     * 地址门全放行：任意 http/https 地址均可请求。HTTPS 默认端口走 ISRG 兼容
     * TLS，其余（http、私网 IP、非标准端口等）走系统客户端；每一跳重新选择。
     */
    fun clientForAuthorizedUrl(url: HttpUrl): OkHttpClient =
        if (PluginTls.appliesTo(url)) tlsHttp else systemHttp
}
