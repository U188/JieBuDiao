package com.iduanju.jiebudiao.ui.player

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf
import com.iduanju.jiebudiao.IdjApp

/**
 * 起播（rebuffer 后重新起播）缓冲按内容形态分三条，默认值不同：
 * 短剧集短、切换频繁，恢复要快；长视频宁可多攒一点少卡；直播在延迟与抗抖之间取中。
 */
enum class ResumeBufferKind(val defaultMs: Int) {
    ShortDrama(500),
    LongVideo(2500),
    Live(1000),
}

/**
 * 纯分类函数（无 Android 依赖，可单测）：调用方先把来源判定成布尔/插件 type 字符串再传入。
 *
 * 优先级：直播信号 [isLive] → [ResumeBufferKind.Live]；回看 [isReplay]（直播频道的
 * catch-up 点播）→ [ResumeBufferKind.LongVideo]；插件 type `shortdrama`/`video`/`live`
 * 分别对应三条；红果（原生短剧源）→ [ResumeBufferKind.ShortDrama]；其余一律
 * [ResumeBufferKind.LongVideo]，包括 CMS / TVBox 点播 / direct / TG / 小说视频 /
 * 未知插件 type，以及黄果——黄果是原生源（HuangguoClient，无插件 type），子源
 * ai/video/legacy 内容混合（AI短剧、视频站连续剧等），不全是短剧，保守归长视频。
 *
 * [isLive] 指「正在播直播信号」（如 PlayerSession.live），不是直播频道列表本身：
 * 回看时传 `isLive=false, isReplay=true`。
 */
fun resolveResumeBufferKind(
    isLive: Boolean = false,
    isReplay: Boolean = false,
    pluginType: String? = null,
    isHongguo: Boolean = false,
    isHuangguo: Boolean = false,
): ResumeBufferKind = when {
    isLive -> ResumeBufferKind.Live
    isReplay -> ResumeBufferKind.LongVideo
    pluginType?.trim()?.lowercase() == "shortdrama" -> ResumeBufferKind.ShortDrama
    pluginType?.trim()?.lowercase() == "video" -> ResumeBufferKind.LongVideo
    pluginType?.trim()?.lowercase() == "live" -> ResumeBufferKind.Live
    isHongguo -> ResumeBufferKind.ShortDrama
    isHuangguo -> ResumeBufferKind.LongVideo
    else -> ResumeBufferKind.LongVideo
}

/**
 * 播放缓冲偏好，存 SharedPreferences("idj") 的 `stv.player.*` 键（仿 [DanmakuPrefs]）。
 *
 * - [resumeBufferMs]：卡顿恢复（rebuffer）后重新起播所需的缓冲时长，按
 *   [ResumeBufferKind] 分三条存（`.shortdrama` / `.video` / `.live`）；
 * - [maxPrebufferMb]：预缓冲上限（MB）。
 *
 * 每条都只取合法区间内的值，区间内原样保留（不吸附到步进格点）：缺失或区间外
 * （旧版本残留、手工改 prefs）经 normalize 回该条默认值，setter 也先 normalize
 * 再落盘，prefs 里不会出现区间外的值。默认值本身不落盘。
 *
 * 迁移：旧单值键 `stv.player.resumeBufferMs` 保留不删（降级兼容）。某条新键缺失
 * 且旧键存在且合法时，旧值种子到缺失的条并写盘（全缺失种子三条、部分存在只补
 * 缺失条，旧值优先于新默认）；旧值非法/错类型时缺失条用各自默认且不写盘；
 * 无旧键时三条直接用新默认。已存在的新键（哪怕非法/错类型）不被旧值覆盖，
 * 按自身语义回该条默认。
 *
 * 缓冲偏好与本机内存/网络状况相关，全部键在 SyncPrefKeys 里登记为设备本地，
 * 不参与同步/备份。
 */
internal class PlaybackSettingsStore(
    private val sp: SharedPreferences,
    private val defaultMb: Int = DEFAULT_MAX_PREBUFFER_MB,
) {

    private val resumeBufferMsStates: Map<ResumeBufferKind, MutableIntState> =
        loadResumeBufferMs(sp).mapValues { (_, value) -> mutableIntStateOf(value) }
    private val maxPrebufferMbState = mutableIntStateOf(
        normalizeMaxPrebufferMb(runCatching { sp.getInt(KEY_MAX_PREBUFFER_MB, defaultMb) }.getOrDefault(defaultMb), defaultMb),
    )

    /** 当前值（Compose state，UI 读它即可随 setter 重组）。 */
    fun resumeBufferMs(kind: ResumeBufferKind): Int = resumeBufferMsStates.getValue(kind).intValue
    val maxPrebufferMb: Int get() = maxPrebufferMbState.intValue

    fun setResumeBufferMs(kind: ResumeBufferKind, value: Int) {
        val v = normalizeResumeBufferMs(kind, value)
        resumeBufferMsStates.getValue(kind).intValue = v
        sp.edit().putInt(keyFor(kind), v).apply()
    }

    fun setMaxPrebufferMb(value: Int) {
        val v = normalizeMaxPrebufferMb(value, defaultMb)
        maxPrebufferMbState.intValue = v
        sp.edit().putInt(KEY_MAX_PREBUFFER_MB, v).apply()
    }

    companion object {
        /** 旧单值键：只作迁移种子与降级兼容保留，不再写入。 */
        const val KEY_RESUME_BUFFER_MS = "stv.player.resumeBufferMs"
        const val KEY_RESUME_BUFFER_MS_SHORTDRAMA = "stv.player.resumeBufferMs.shortdrama"
        const val KEY_RESUME_BUFFER_MS_VIDEO = "stv.player.resumeBufferMs.video"
        const val KEY_RESUME_BUFFER_MS_LIVE = "stv.player.resumeBufferMs.live"
        const val KEY_MAX_PREBUFFER_MB = "stv.player.maxPrebufferMb"

        /** 旧单值默认（= 短剧条默认），仅作旧键迁移读取的兜底默认值保留。 */
        const val DEFAULT_RESUME_BUFFER_MS = 500
        const val DEFAULT_MAX_PREBUFFER_MB = 150

        const val RESUME_MIN_MS = 500
        const val RESUME_MAX_MS = 5000
        const val PREBUFFER_MIN_MB = 64
        const val PREBUFFER_MAX_MB = 512

        fun keyFor(kind: ResumeBufferKind): String = when (kind) {
            ResumeBufferKind.ShortDrama -> KEY_RESUME_BUFFER_MS_SHORTDRAMA
            ResumeBufferKind.LongVideo -> KEY_RESUME_BUFFER_MS_VIDEO
            ResumeBufferKind.Live -> KEY_RESUME_BUFFER_MS_LIVE
        }

        /** 区间内原样保留，区间外回该条默认值（不吸附格点）。 */
        fun normalizeResumeBufferMs(kind: ResumeBufferKind, value: Int): Int =
            if (value in RESUME_MIN_MS..RESUME_MAX_MS) value else kind.defaultMs

        fun normalizeMaxPrebufferMb(value: Int, defaultMb: Int = DEFAULT_MAX_PREBUFFER_MB): Int =
            if (value in PREBUFFER_MIN_MB..PREBUFFER_MAX_MB) value else defaultMb

        /**
         * 读三条起播缓冲并做旧单值迁移：新键缺失且旧值合法时种子旧值并写盘；
         * 其余情况（无旧键、旧值非法/错类型）缺失条用各自默认且不写盘。
         */
        private fun loadResumeBufferMs(sp: SharedPreferences): Map<ResumeBufferKind, Int> {
            val legacySeed: Int? = if (sp.contains(KEY_RESUME_BUFFER_MS)) {
                runCatching { sp.getInt(KEY_RESUME_BUFFER_MS, DEFAULT_RESUME_BUFFER_MS) }
                    .getOrNull()
                    ?.takeIf { it in RESUME_MIN_MS..RESUME_MAX_MS }
            } else {
                null
            }
            val values = mutableMapOf<ResumeBufferKind, Int>()
            val seeds = mutableMapOf<String, Int>()
            for (kind in ResumeBufferKind.entries) {
                val key = keyFor(kind)
                values[kind] = when {
                    sp.contains(key) -> normalizeResumeBufferMs(
                        kind,
                        runCatching { sp.getInt(key, kind.defaultMs) }.getOrDefault(kind.defaultMs),
                    )
                    legacySeed != null -> legacySeed.also { seeds[key] = it }
                    else -> kind.defaultMs
                }
            }
            if (seeds.isNotEmpty()) {
                val editor = sp.edit()
                seeds.forEach { (key, value) -> editor.putInt(key, value) }
                editor.apply()
            }
            return values
        }
    }
}

/**
 * [PlaybackSettingsStore] 的进程级门面：store 懒加载，类初始化期不触 [IdjApp]，
 * 只有真正读/写偏好时才取 SharedPreferences（常量访问不触发）。
 */
object PlaybackSettings {

    const val RESUME_MIN_MS = PlaybackSettingsStore.RESUME_MIN_MS
    const val RESUME_MAX_MS = PlaybackSettingsStore.RESUME_MAX_MS
    const val PREBUFFER_MIN_MB = PlaybackSettingsStore.PREBUFFER_MIN_MB
    const val PREBUFFER_MAX_MB = PlaybackSettingsStore.PREBUFFER_MAX_MB

    private val store by lazy {
        val app = IdjApp.instance
        val memory = app.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val defaultMb = when {
            memory.isLowRamDevice || memory.memoryClass <= 192 -> PREBUFFER_MIN_MB
            memory.memoryClass < BufferPolicy.MEMORY_CLASS_HIGH_MB -> 96
            else -> PlaybackSettingsStore.DEFAULT_MAX_PREBUFFER_MB
        }
        PlaybackSettingsStore(app.getSharedPreferences("idj", Context.MODE_PRIVATE), defaultMb)
    }

    fun resumeBufferMs(kind: ResumeBufferKind): Int = store.resumeBufferMs(kind)
    fun setResumeBufferMs(kind: ResumeBufferKind, value: Int) = store.setResumeBufferMs(kind, value)

    val maxPrebufferMb: Int get() = store.maxPrebufferMb

    fun setMaxPrebufferMb(value: Int) = store.setMaxPrebufferMb(value)
}
