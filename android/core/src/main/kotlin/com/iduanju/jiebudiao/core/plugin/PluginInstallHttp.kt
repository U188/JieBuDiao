package com.iduanju.jiebudiao.core.plugin

import okhttp3.CookieJar
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 用于插件/订阅安装下载的客户端（手动校验跳转、无 Cookie）。地址门全放行：
 * 任意 http/https 地址（userinfo、私网 IP、未声明域名、非标准端口）均可请求；
 * HTTPS 默认端口仍走 ISRG Root X1 兼容 TLS（系统证书链失败时回退），其余地址
 * 走系统客户端，不再被 TLS 客户端的 HTTPS:443 限制拦截。
 */
object PluginInstallHttp {
    private const val CALL_TIMEOUT_SECONDS = 20L

    private val systemHttp = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(CookieJar.NO_COOKIES)
        .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    /**
     * Wraps [base] so HTTPS:443 requests keep the ISRG compatibility client
     * while every other http/https address proceeds on [base] itself.
     * PluginTls.clientFrom hard-rejects non-HTTPS:443, so it can no longer be
     * the sole client now that address gates are open.
     */
    private fun unrestricted(base: OkHttpClient, allowHttpsRedirects: Boolean = false): OkHttpClient {
        val tlsHttp by lazy { PluginTls.clientFrom(base, allowHttpsRedirects) }
        return base.newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                if (PluginTls.appliesTo(request.url)) tlsHttp.newCall(request).execute()
                else chain.proceed(request)
            }
            .build()
    }

    val client: OkHttpClient by lazy { unrestricted(systemHttp) }

    /** 用于应用更新检查与 APK 下载的客户端（允许同协议 HTTPS 302 跳转，兼容旧设备 ISRG Root X1；地址不限）。 */
    val updateClient: OkHttpClient by lazy {
        val base = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .cookieJar(CookieJar.NO_COOKIES)
            .build()
        unrestricted(base, allowHttpsRedirects = true)
    }
}
