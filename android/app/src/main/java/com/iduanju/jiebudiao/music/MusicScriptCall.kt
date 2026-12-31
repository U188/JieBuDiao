package com.iduanju.jiebudiao.music

import com.iduanju.jiebudiao.plugin.newQuickContext
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.QuickJSContext
import kotlinx.coroutines.runInterruptible
import okhttp3.Call
import okhttp3.Response
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal const val MUSIC_SCRIPT_MAX_BYTES = 4 shl 20

internal fun Response.musicScriptText(): String {
    val content = body ?: return ""
    if (request.method == "HEAD") return ""
    check(content.contentLength() <= MUSIC_SCRIPT_MAX_BYTES && !content.source().request(MUSIC_SCRIPT_MAX_BYTES + 1L)) {
        "音源响应超过 4 MB"
    }
    return content.string()
}

private val musicScripts = ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS, ArrayBlockingQueue(32)) { task ->
    Thread(task, "music-qjs").apply { isDaemon = true }
}.apply { allowCoreThreadTimeOut(true) }

internal class MusicScriptCall {
    var requests = 0
    @Volatile private var cancelled = false
    @Volatile private var request: Call? = null

    fun <Result> execute(call: Call, read: (Response) -> Result): Result {
        request = call
        return try {
            check(!cancelled)
            call.execute().use(read)
        } finally { request = null }
    }

    suspend fun run(
        timeoutSec: Long, hostName: String,
        handle: (String, String, MusicScriptCall) -> String,
        evaluate: (QuickJSContext) -> Any?,
    ): Any? = runInterruptible {
        val task = FutureTask {
            val context = newQuickContext(64, 2)
            try {
                context.globalObject.setProperty(hostName, JSCallFunction { args ->
                    if (cancelled) "__ERR__调用已取消"
                    else handle(args.getOrNull(0)?.toString().orEmpty(), args.getOrNull(1)?.toString() ?: "{}", this)
                })
                evaluate(context)
            } finally { runCatching { context.destroy() } }
        }
        musicScripts.execute(task)
        try {
            task.get(timeoutSec, TimeUnit.SECONDS)
        } finally {
            cancelled = true
            request?.cancel()
            if (task.cancel(true)) musicScripts.remove(task)
        }
    }
}
