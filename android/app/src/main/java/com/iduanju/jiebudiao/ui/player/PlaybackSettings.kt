package com.iduanju.jiebudiao.ui.player

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableIntStateOf
import com.iduanju.jiebudiao.IdjApp

/**
 * 播放缓冲偏好，存 SharedPreferences("idj") 的 `stv.player.*` 键（仿 [DanmakuPrefs]）。
 *
 * - [resumeBufferMs]：卡顿恢复（rebuffer）后重新起播所需的缓冲时长；
 * - [maxPrebufferMb]：预缓冲上限（MB）。
 *
 * 两项都只取合法集内的值：缺失或非法（旧版本残留、手工改 prefs）经 normalize 回默认值，
 * setter 也先 normalize 再落盘，prefs 里不会出现合法集外的值。
 * 缓冲偏好与本机内存/网络状况相关，两键在 SyncPrefKeys 里登记为设备本地，不参与同步/备份。
 */
internal class PlaybackSettingsStore(private val sp: SharedPreferences) {

    private val resumeBufferMsState = mutableIntStateOf(
        normalizeResumeBufferMs(runCatching { sp.getInt(KEY_RESUME_BUFFER_MS, DEFAULT_RESUME_BUFFER_MS) }
            .getOrDefault(DEFAULT_RESUME_BUFFER_MS)),
    )
    private val maxPrebufferMbState = mutableIntStateOf(
        normalizeMaxPrebufferMb(runCatching { sp.getInt(KEY_MAX_PREBUFFER_MB, DEFAULT_MAX_PREBUFFER_MB) }
            .getOrDefault(DEFAULT_MAX_PREBUFFER_MB)),
    )

    /** 当前值（Compose state，UI 读它即可随 setter 重组）。 */
    val resumeBufferMs: Int get() = resumeBufferMsState.intValue
    val maxPrebufferMb: Int get() = maxPrebufferMbState.intValue

    fun setResumeBufferMs(value: Int) {
        val v = normalizeResumeBufferMs(value)
        resumeBufferMsState.intValue = v
        sp.edit().putInt(KEY_RESUME_BUFFER_MS, v).apply()
    }

    fun setMaxPrebufferMb(value: Int) {
        val v = normalizeMaxPrebufferMb(value)
        maxPrebufferMbState.intValue = v
        sp.edit().putInt(KEY_MAX_PREBUFFER_MB, v).apply()
    }

    companion object {
        const val KEY_RESUME_BUFFER_MS = "stv.player.resumeBufferMs"
        const val KEY_MAX_PREBUFFER_MB = "stv.player.maxPrebufferMb"

        const val DEFAULT_RESUME_BUFFER_MS = 500
        const val DEFAULT_MAX_PREBUFFER_MB = 150

        val RESUME_OPTIONS_MS = listOf(500, 1000, 2500, 5000)
        val PREBUFFER_OPTIONS_MB = listOf(64, 100, 150, 256)

        fun normalizeResumeBufferMs(value: Int): Int =
            if (value in RESUME_OPTIONS_MS) value else DEFAULT_RESUME_BUFFER_MS

        fun normalizeMaxPrebufferMb(value: Int): Int =
            if (value in PREBUFFER_OPTIONS_MB) value else DEFAULT_MAX_PREBUFFER_MB
    }
}

/**
 * [PlaybackSettingsStore] 的进程级门面：store 懒加载，类初始化期不触 [IdjApp]，
 * 只有真正读/写偏好时才取 SharedPreferences（常量访问不触发）。
 */
object PlaybackSettings {

    val RESUME_OPTIONS_MS: List<Int> get() = PlaybackSettingsStore.RESUME_OPTIONS_MS
    val PREBUFFER_OPTIONS_MB: List<Int> get() = PlaybackSettingsStore.PREBUFFER_OPTIONS_MB

    private val store by lazy {
        PlaybackSettingsStore(IdjApp.instance.getSharedPreferences("idj", Context.MODE_PRIVATE))
    }

    val resumeBufferMs: Int get() = store.resumeBufferMs
    val maxPrebufferMb: Int get() = store.maxPrebufferMb

    fun setResumeBufferMs(value: Int) = store.setResumeBufferMs(value)
    fun setMaxPrebufferMb(value: Int) = store.setMaxPrebufferMb(value)
}
