package com.iduanju.jiebudiao.plugin

import com.iduanju.jiebudiao.core.plugin.PluginEngine
import com.whl.quickjs.android.QuickJSLoader
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.JSObject
import com.whl.quickjs.wrapper.QuickJSContext

private val quickJsLoader by lazy { QuickJSLoader.init() }

internal fun newQuickContext(memoryMb: Int, stackMb: Int): QuickJSContext {
    quickJsLoader
    val context = QuickJSContext.create()
    try {
        context.setMemoryLimit(memoryMb * 1024 * 1024)
        context.setMaxStackSize(stackMb * 1024 * 1024)
        return context
    } catch (failure: Throwable) {
        runCatching { context.destroy() }
        throw failure
    }
}

internal fun plainJsValue(value: Any?): Any? = if (value is JSObject) {
    try { value.toString() } finally { value.release() }
} else value

/** QuickJS (wang.harlon.quickjs wrapper-android) behind the idj1 [PluginEngine] contract. Thread-confined to the plugin thread. */
class QuickJSEngine : PluginEngine {
    private val ctx = newQuickContext(64, 1)

    override fun install(hostRaw: (String, String) -> String?) {
        // QuickJSContext caches and owns `globalObject` for its lifetime (released in `ctx.destroy()`).
        // Never call `release()` on `globalObject`, or the next QuickJS GC sweep frees it and aborts under Scudo.
        ctx.globalObject.setProperty("__hostRaw", JSCallFunction { args -> hostRaw(args.getOrNull(0)?.toString() ?: "", args.getOrNull(1)?.toString() ?: "null") })
    }

    override fun eval(src: String, name: String): Any? = plainJsValue(ctx.evaluate(src, name))

    override fun close() { runCatching { ctx.destroy() } }

}
