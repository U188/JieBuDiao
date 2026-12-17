package com.iduanju.jiebudiao.ui.components

import android.webkit.WebView
import org.json.JSONObject
import java.util.WeakHashMap

/** Fit desktop login pages without CSS transforms (which break fixed dialogs and hit testing). */
internal object PluginLoginViewport {
    // Main-thread only. A resize/reset supersedes pending work from an earlier fit.
    private val generations = WeakHashMap<WebView, Int>()

    /** Re-run after redirects and client-rendered pages have had time to establish their layout. */
    fun fitAfterPageLoad(view: WebView) {
        for (delay in listOf(0L, 250L, 750L, 1_500L, 3_000L)) {
            view.postDelayed({
                if (view.isAttachedToWindow) fit(view)
            }, delay)
        }
    }

    fun fit(view: WebView) {
        if (view.width <= 0) return
        val token = (generations[view] ?: 0) + 1
        generations[view] = token
        val widthDp = view.width / view.resources.displayMetrics.density
        view.evaluateJavascript(script(widthDp)) { raw ->
            val layoutWidth = raw?.toFloatOrNull() ?: return@evaluateJavascript
            if (layoutWidth <= 0 || generations[view] != token) return@evaluateJavascript
            // Updating meta viewport is asynchronous. Measuring native scale immediately can
            // double-apply the initial zoom. Wait for layout, then compare CSS-pixel widths.
            for (delay in listOf(150L, 500L, 1000L)) view.postDelayed({
                if (generations[view] == token && view.isAttachedToWindow) correctScale(view, token)
            }, delay)
        }
    }

    private fun correctScale(view: WebView, token: Int) {
        view.evaluateJavascript("""
            (function() {
              if (!window.__idjLoginViewport || !document.body) return null;
              var width = Math.min(2560, Math.max(1024, document.documentElement.scrollWidth, document.body.scrollWidth));
              return {width:width, visible:window.visualViewport ? window.visualViewport.width : innerWidth};
            })();
        """.trimIndent()) { raw ->
            if (generations[view] != token || !view.isAttachedToWindow) return@evaluateJavascript
            val measure = runCatching { JSONObject(raw ?: "") }.getOrNull() ?: return@evaluateJavascript
            val width = measure.optDouble("width")
            val visible = measure.optDouble("visible")
            val ratio = (visible / width).toFloat()
            if (ratio.isFinite() && ratio > 0 && kotlin.math.abs(ratio - 1f) > .015f) {
                view.zoomBy(ratio.coerceIn(.01f, 100f))
            }
        }
    }

    internal fun script(widthDp: Float): String {
        val width = widthDp.coerceIn(200f, 2000f).toInt()
        return """
            (function() {
              if (!document.head || !document.documentElement) return 0;
              var previous = window.__idjLoginViewport;
              if (previous && previous.observer) previous.observer.disconnect();
              var root = document.documentElement;
              var body = document.body;
              var layout = Math.min(2560, Math.max(1024, root.scrollWidth || 0, body ? body.scrollWidth : 0));
              var scale = Math.min(1, $width / layout);
              var value = 'width=' + layout + ', initial-scale=' + scale + ', minimum-scale=0.1, maximum-scale=5, user-scalable=yes';
              function apply() {
                var nodes = document.querySelectorAll('meta[name="viewport"]');
                if (!nodes.length) {
                  var node = document.createElement('meta'); node.name = 'viewport'; document.head.appendChild(node);
                  nodes = [node];
                }
                for (var i = 0; i < nodes.length; i++) {
                  if (nodes[i].getAttribute('content') !== value) nodes[i].setAttribute('content', value);
                }
              }
              apply();
              var observer = new MutationObserver(apply);
              observer.observe(document.head, { childList:true, subtree:true, attributes:true, attributeFilter:['content'] });
              window.__idjLoginViewport = { observer:observer, width:layout };
              return layout;
            })();
        """.trimIndent()
    }
}
