package com.iduanju.jiebudiao.tvbox.runtime

import com.iduanju.jiebudiao.core.tvbox.JsEngine
import com.iduanju.jiebudiao.core.tvbox.SpiderErrors
import com.iduanju.jiebudiao.plugin.newQuickContext
import com.iduanju.jiebudiao.plugin.plainJsValue
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.ModuleLoader
import org.json.JSONObject

/** QuickJS behind the script-spider contract: ES modules through [modules], one context on the spider's own thread. */
class QuickJsTvEngine : JsEngine {
    private val ctx = newQuickContext(160, 4)
    private var closed = false

    override fun install(call: (String, String) -> String) {
        ctx.globalObject.setProperty("__tv", JSCallFunction { a -> call(a.getOrNull(0)?.toString().orEmpty(), a.getOrNull(1)?.toString().orEmpty()) })
    }

    override fun modules(normalize: (base: String, name: String) -> String, load: (name: String) -> String) {
        ctx.setModuleLoader(object : ModuleLoader() {
            override fun isBytecodeMode() = false
            override fun getModuleBytecode(name: String?): ByteArray? = null
            // a Java exception must not cross the native module callback: the module itself throws instead
            override fun getModuleStringCode(name: String?): String = try { load(name.orEmpty()) } catch (e: Throwable) { "throw new Error(" + JSONObject.quote(SpiderErrors.text(e)) + ");" }
            override fun moduleNormalizeName(base: String?, name: String?): String = normalize(base.orEmpty(), name.orEmpty())
        })
    }

    override fun script(code: String, name: String): Any? = plainJsValue(ctx.evaluate(code, name))
    override fun module(code: String, name: String) { plainJsValue(ctx.evaluateModule(code, name)) }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { ctx.destroy() }
    }

}
