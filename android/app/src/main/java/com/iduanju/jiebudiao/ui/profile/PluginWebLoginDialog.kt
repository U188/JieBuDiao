package com.iduanju.jiebudiao.ui.profile

import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.plugin.PluginCookieImportPolicy
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Visible login view bound to a named AndroidX WebKit profile, never CookieManager.getInstance(). */
@Composable
internal fun PluginWebLoginDialog(pluginId: String, loginUrl: String, onDismiss: () -> Unit, onVerified: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val colors = IdjThemeColors
    var webView by remember { mutableStateOf<WebView?>(null) }
    val latestWebView by rememberUpdatedState(webView)
    var pageUrl by remember { mutableStateOf(loginUrl) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var cleanedUp by remember { mutableStateOf(false) }
    val navigationRules = remember(pluginId) {
        val manifest = IdjApp.instance.plugins.manifest(pluginId)
        (manifest?.cookieDomains.orEmpty().ifEmpty { manifest?.httpDomains.orEmpty() }) +
            IdjApp.instance.plugins.extraDomains(pluginId)
    }
    val profileName = remember(pluginId) {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(pluginId.toByteArray())
        "idj-plugin-" + digest.take(12).joinToString("") { "%02x".format(it) } + "-" + java.util.UUID.randomUUID().toString()
    }

    fun disposeAndClear(w: WebView?) {
        if (cleanedUp) return
        cleanedUp = true
        webView = null
        w?.stopLoading()
        w?.webChromeClient = null
        // WebView.webViewClient is non-null; replace it without navigating or invoking app code.
        w?.webViewClient = WebViewClient()
        w?.removeAllViews()
        w?.destroy()
        runCatching {
            val profile = ProfileStore.getInstance().getProfile(profileName) ?: return@runCatching
            profile.cookieManager.removeAllCookies {
                runCatching {
                    profile.cookieManager.flush()
                    profile.webStorage.deleteAllData()
                    ProfileStore.getInstance().deleteProfile(profileName)
                }
            }
        }
    }

    DisposableEffect(profileName) {
        onDispose { disposeAndClear(latestWebView) }
    }

    Dialog(
        onDismissRequest = { disposeAndClear(webView); onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Column(
            Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.92f)
                .background(colors.surface, RoundedCornerShape(20.dp))
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("网页登录", color = colors.text, fontSize = 18.sp)
            Text(pageUrl, color = colors.secondary, fontSize = 11.sp, maxLines = 1)
            message?.let { Text(it, color = colors.danger, fontSize = 12.sp) }
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { context ->
                    WebView(context).apply {
                        val profile = ProfileStore.getInstance().getOrCreateProfile(profileName)
                        WebViewCompat.setProfile(this, profile.name)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        IdjApp.instance.plugins.manifest(pluginId)?.loginUserAgent
                            ?.takeIf(String::isNotBlank)
                            ?.let { settings.userAgentString = it }
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { pageUrl = url.orEmpty() }
                            override fun onPageFinished(view: WebView, url: String?) {
                                pageUrl = url.orEmpty()
                                PluginLoginViewport.fitAfterPageLoad(view)
                            }
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val allowed = PluginCookieImportPolicy.allowsLoginNavigation(
                                    navigationRules, loginUrl, request.url.toString(),
                                )
                                if (allowed) {
                                    message = null
                                } else {
                                    val domain = request.url.host ?: request.url.toString()
                                    message = "已拦截未授权的登录跳转：$domain"
                                }
                                return !allowed
                            }
                        }
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        loadUrl(loginUrl)
                        webView = this
                    }
                },
                    update = { view -> PluginLoginViewport.fit(view) },
                )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(if (busy) "校验中…" else "我已登录", enabled = !busy, size = ButtonSize.Small) {
                    val view = webView ?: return@GlassButton
                    busy = true
                    val cookies = runCatching {
                        val profile = WebViewCompat.getProfile(view)
                        val manager = profile.cookieManager
                        IdjApp.instance.plugins.authorizedCookieProbeUrls(pluginId).associateWithNotNull { manager.getCookie(it) }
                    }.getOrDefault(emptyMap())
                    scope.launch {
                        runCatching {
                            val imported = withContext(Dispatchers.IO) {
                                IdjApp.instance.plugins.importProfileCookies(pluginId, cookies)
                            }
                            val account = if (imported > 0) {
                                IdjApp.instance.pluginAccounts.refreshProfile(
                                    pluginId,
                                    pullAfter = true,
                                    fresh = true,
                                )
                            } else null
                            busy = false
                            if (account != null) {
                                disposeAndClear(view)
                                onVerified(account.nickname)
                            } else {
                                message = if (imported == 0) {
                                    "未检测到插件声明域的 Cookie，请检查登录状态后重试。"
                                } else {
                                    "Cookie 已导入，但插件未确认有效账号。"
                                }
                            }
                        }.onFailure {
                            busy = false
                            message = it.message ?: "网页登录校验失败，请重试。"
                        }
                    }
                }
                GlassButton("关闭", tone = ButtonTone.Glass, size = ButtonSize.Small) { disposeAndClear(webView); onDismiss() }
            }
        }
    }
}

private fun <K, V : Any> Iterable<K>.associateWithNotNull(value: (K) -> V?): Map<K, V> =
    mapNotNull { key -> value(key)?.let { key to it } }.toMap()
