package com.iduanju.jiebudiao

import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.webkit.WebView
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.viewinterop.AndroidView
import com.iduanju.jiebudiao.ui.components.PluginLoginViewport
import com.iduanju.jiebudiao.ui.theme.IdjTheme
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Local fixture for generic plugin page layout; never opens a live account. */
class MusicLoginSmokeTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val ins get() = InstrumentationRegistry.getInstrumentation()

    @Test fun desktopViewportSurvivesLateMetaReplacement() {
        org.junit.Assume.assumeTrue(ins.targetContext.packageName == "com.iduanju.jiebudiao.audiobooktest" && Build.VERSION.SDK_INT >= 29)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent {
                IdjTheme(dark = true) { AndroidView(factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.builtInZoomControls = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        webViewClient = object : android.webkit.WebViewClient() {
                            override fun onPageFinished(view: WebView, url: String?) { PluginLoginViewport.fit(view) }
                        }
                    }
                }) }
            } }
            val webRef = AtomicReference<WebView>()
            ui.waitUntil(15_000) {
                ins.runOnMainSync { webRef.set(WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull(::findWeb)) }
                webRef.get() != null
            }
            val web = webRef.get()
            // Deterministic regression: late SPA viewport replacements must not disable zoom again.
            ins.runOnMainSync {
                web.loadDataWithBaseURL("https://example.com/", """<!doctype html><html><head>
                    <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
                    </head><body style="margin:0;width:1440px"><h1>Desktop login fixture</h1>
                    <button style="position:absolute;right:0">Login</button></body></html>""", "text/html", "UTF-8", null)
            }
            ui.waitUntil(15_000) {
                // evaluateJavascript can return null while the old document is being replaced.
                runCatching { evaluate(web).let {
                    it.optString("host") == "example.com" && it.optString("ready") == "complete" &&
                        it.optString("viewport").contains("user-scalable=yes") && it.optDouble("width") >= 1440
                } }.getOrDefault(false)
            }
            execute(web, "document.querySelector('meta[name=viewport]').content='width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no'")
            ui.waitUntil(5_000) { evaluate(web).optString("viewport").contains("user-scalable=yes") }
            ins.runOnMainSync { PluginLoginViewport.fit(web) }
            waitForFit(web)
            val fixture = evaluate(web)
            ins.runOnMainSync { web.zoomBy(1.5f) }
            ui.waitUntil(10_000) { evaluate(web).optDouble("visible") < fixture.getDouble("visible") * .85 }
            ins.runOnMainSync { PluginLoginViewport.fit(web) }
            waitForFit(web)
        }
    }

    private fun waitForFit(web: WebView) {
        var stableSince = 0L
        ui.waitUntil(15_000) {
            val fits = runCatching { evaluate(web).let {
                val ratio = it.optDouble("visible") / it.optDouble("width")
                ratio in .97..1.04
            } }.getOrDefault(false)
            val now = android.os.SystemClock.elapsedRealtime()
            if (!fits) stableSince = 0L
            else if (stableSince == 0L) stableSince = now
            fits && now - stableSince >= 1500L
        }
    }

    private fun findWeb(view: View): WebView? {
        if (view is WebView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findWeb(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun evaluate(view: WebView): JSONObject {
        val result = JSONObject(execute(view, """JSON.stringify({
        viewport:document.querySelector('meta[name="viewport"]')?.content || '',
        width:Math.max(document.documentElement.scrollWidth, document.body?.scrollWidth || 0),
        visible:window.visualViewport?.width || innerWidth, height:innerHeight,
        host:location.hostname, ready:document.readyState, textLength:document.body?.innerText.length || 0
    })""").let { org.json.JSONArray("[$it]").getString(0) })
        ins.runOnMainSync { result.put("nativeWidth", view.width).put("nativeHeight", view.height) }
        return result
    }

    private fun execute(view: WebView, script: String): String {
        val done = CountDownLatch(1)
        val value = AtomicReference<String>()
        ins.runOnMainSync { view.evaluateJavascript(script) { value.set(it); done.countDown() } }
        check(done.await(5, TimeUnit.SECONDS)) { "WebView JavaScript timed out" }
        return value.get()
    }

}
