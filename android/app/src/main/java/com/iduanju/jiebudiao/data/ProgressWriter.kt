package com.iduanju.jiebudiao.data

import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class ProgressWriter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private var pending: (() -> SharedPreferences.Editor)? = null
    private var timer: Job? = null
    private var writing: Job? = null
    val dirty get() = pending != null || writing?.isActive == true

    fun schedule(encode: () -> SharedPreferences.Editor) {
        pending = encode
        if (timer == null) timer = scope.launch {
            delay(500)
            timer = null
            flush()
        }
    }

    fun cancel() {
        pending = null
        timer?.cancel()
        timer = null
        writing?.cancel()
        writing = null
    }

    fun flush() {
        val encode = pending ?: return
        cancel()
        writing = scope.launch {
            withContext(disk) { encode() }.apply()
        }
    }

    suspend fun flushForBackup() {
        repeat(2) {
            flush()
            writing?.join()
            if (!dirty) return
        }
    }
}
