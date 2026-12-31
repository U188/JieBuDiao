package com.iduanju.jiebudiao.tvbox.runtime

import android.content.Context
import com.iduanju.jiebudiao.core.tvbox.PyEngine
import com.iduanju.jiebudiao.core.tvbox.ScriptHost
import com.iduanju.jiebudiao.core.util.ProviderException
import com.chaquo.python.PyException
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Embedded CPython (Chaquopy), started on first use on the calling spider thread. */
object PyRuntime {
    const val INCLUDED = true
    fun create(ctx: Context): PyEngine? = Engine(ctx.applicationContext)

    private class Engine(private val ctx: Context) : PyEngine {
        private val runner: PyObject by lazy {
            if (!Python.isStarted()) Python.start(AndroidPlatform(ctx))
            Python.getInstance().getModule("idj_runner")
        }

        private fun <T> guard(f: () -> T): T = try { f() } catch (e: PyException) { throw ProviderException.unsupported(e.message.orEmpty().substringAfter("RuntimeError: ").lineSequence().first().take(200)) }

        override fun load(key: String, source: String, ext: String, siteKey: String, url: String, host: ScriptHost) {
            PyHost.bind(key, siteKey, host)
            try {
                PyHost.withKey(key) { guard { runner.callAttr("load", key, source, ext, siteKey, url) } }
            } catch (failure: Throwable) {
                PyHost.unbind(key)
                throw failure
            }
        }

        override fun call(key: String, method: String, argsJson: String): String = PyHost.withKey(key) {
            guard { runner.callAttr("call", key, method, argsJson).toString() }
        }

        override fun unload(key: String) {
            runCatching { PyHost.withKey(key) { runner.callAttr("unload", key) } }
            PyHost.unbind(key)
        }
    }
}

/** Entry point of `_idj_host.call`; scripts may call it from their own worker threads as well. */
object PyHost {
    private data class Binding(val siteKey: String, val host: ScriptHost)
    private val current = ThreadLocal<String>()
    private val bindings = ConcurrentHashMap<String, Binding>()

    fun bind(key: String, siteKey: String, host: ScriptHost) { bindings[key] = Binding(siteKey, host) }
    fun unbind(key: String) { bindings.remove(key) }

    internal fun <Result> withKey(key: String, block: () -> Result): Result {
        val previous = current.get()
        current.set(key)
        return try {
            block()
        } finally {
            if (previous == null) current.remove() else current.set(previous)
        }
    }

    private fun hostFor(args: String): ScriptHost? {
        current.get()?.let { return bindings[it]?.host }
        val fields = runCatching { JSONObject(args) }.getOrNull() ?: return null
        if (fields.has("_idj_instance")) return bindings[fields.optString("_idj_instance")]?.host
        val site = fields.optString("siteKey").ifEmpty { fields.optString("ns") }
        return bindings.values.singleOrNull { site.isEmpty() || it.siteKey == site }?.host
    }

    @JvmStatic fun call(name: String, args: String): String {
        val host = hostFor(args) ?: return "{\"e\":\"找不到唯一的脚本实例\"}"
        return host.call(name, args)
    }
}
