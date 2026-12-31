package com.iduanju.jiebudiao.playback

import android.os.SystemClock

internal object SleepTimer {
    fun deadline(minutes: Int, nowMs: Long = SystemClock.elapsedRealtime()): Long = nowMs + minutes * 60_000L

    fun secondsLeft(deadline: Long, nowMs: Long = SystemClock.elapsedRealtime()): Int =
        (((deadline - nowMs).coerceAtLeast(0L) + 999L) / 1000L).toInt()
}
