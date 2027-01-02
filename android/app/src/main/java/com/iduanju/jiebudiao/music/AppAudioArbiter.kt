package com.iduanju.jiebudiao.music

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Policy controlling whether background music automatically resumes after a video / TTS / audiobook finishes. */
enum class MusicResumePolicy(val key: String, val label: String, val detail: String) {
    SMART("smart", "智能恢复", "中断不超过 3 分钟时续播"),
    ALWAYS("always", "总是恢复", "不限中断时长"),
    MANUAL("manual", "仅手动恢复", "中断后保持暂停");

    companion object {
        fun fromKey(raw: String?): MusicResumePolicy = entries.firstOrNull { it.key == raw } ?: SMART
    }
}

/**
 * Global single-app audio arbiter coordinating Music, Video (incl. PiP), Novel TTS, and Novel Audiobook.
 * 1:1 behavioral mirror of iOS `AppAudioArbiter.swift`.
 */
object AppAudioArbiter : DefaultLifecycleObserver {
    enum class Owner { NONE, MUSIC, VIDEO, NOVEL_TTS, NOVEL_AUDIO, AUDIOBOOK }

    /** Spoken-audio engines register cancellation hooks, including pending chapter resolution. */
    val interruptionHooks = mutableMapOf<Any, Pair<Owner, () -> Unit>>()

    interface MusicHooks {
        fun isPlaying(): Boolean
        fun canResume(): Boolean
        fun fadeOutAndPause()
        fun fadeInAndResume()
    }

    const val SMART_RESUME_THRESHOLD_MS = 180_000L
    private const val POLICY_KEY = "stv.music.resumePolicy"

    private var appContext: Context? = null

    var resumePolicy by mutableStateOf(MusicResumePolicy.SMART)
        private set

    var activeOwner by mutableStateOf(Owner.NONE)
        private set
    private var activeSpeaker: Any? = null

    private val startedHosts = MutableStateFlow(0)
    val appInForeground get() = startedHosts.value > 0

    internal suspend fun waitForProgressTick(visibleMs: Long, backgroundMs: Long) {
        if (appInForeground) delay(visibleMs)
        else withTimeoutOrNull(backgroundMs) { startedHosts.first { it > 0 } }
    }

    var musicInterruptedAtMs: Long? = null
        private set
    var musicInterruptedBy: Owner? = null
        private set

    private var headphoneUnpluggedDuringInterrupt = false

    var musicHooks: MusicHooks? = null

    fun init(ctx: Context) {
        appContext = ctx.applicationContext
        reloadFromPrefs()
    }

    fun reloadFromPrefs() {
        val sp = appContext?.getSharedPreferences("idj", Context.MODE_PRIVATE) ?: return
        resumePolicy = MusicResumePolicy.fromKey(sp.getString(POLICY_KEY, null))
    }

    fun updatePolicy(policy: MusicResumePolicy) {
        resumePolicy = policy
        appContext?.getSharedPreferences("idj", Context.MODE_PRIVATE)
            ?.edit()?.putString(POLICY_KEY, policy.key)?.apply()
    }

    override fun onStart(owner: LifecycleOwner) { startedHosts.value++ }
    override fun onStop(owner: LifecycleOwner) { startedHosts.value-- }

    /** Pure decision helper for unit tests and runtime evaluation. */
    fun shouldAutoResumeMusic(
        policy: MusicResumePolicy,
        wasPlayingBeforeInterrupt: Boolean,
        elapsedMs: Long,
        appInForeground: Boolean,
        headphoneUnplugged: Boolean,
    ): Boolean {
        if (!wasPlayingBeforeInterrupt || !appInForeground || headphoneUnplugged) return false
        return when (policy) {
            MusicResumePolicy.MANUAL -> false
            MusicResumePolicy.ALWAYS -> true
            MusicResumePolicy.SMART -> elapsedMs in 0L..SMART_RESUME_THRESHOLD_MS
        }
    }

    fun claim(owner: Owner, nowMs: Long = SystemClock.elapsedRealtime(), speaker: Any? = null) {
        val previous = activeOwner
        if (previous == owner && activeSpeaker === speaker) return
        if (previous != owner) clearPendingResume()
        activeOwner = owner
        activeSpeaker = speaker
        interruptionHooks.toMap().forEach { (key, hook) ->
            if (hook.first != owner || speaker != null && key !== speaker) hook.second()
        }

        if (previous == Owner.MUSIC && musicHooks?.isPlaying() == true) {
            musicInterruptedAtMs = nowMs
            musicInterruptedBy = owner
            headphoneUnpluggedDuringInterrupt = false
            musicHooks?.fadeOutAndPause()
        }
    }

    fun release(owner: Owner, nowMs: Long = SystemClock.elapsedRealtime(), inForeground: Boolean = appInForeground, speaker: Any? = null) {
        if (activeOwner != owner || activeSpeaker !== speaker) return
        activeSpeaker = null
        val started = musicInterruptedAtMs
        val music = musicHooks
        val shouldResume = started != null && musicInterruptedBy == owner &&
            shouldAutoResumeMusic(
                policy = resumePolicy,
                wasPlayingBeforeInterrupt = true,
                elapsedMs = nowMs - started,
                appInForeground = inForeground,
                headphoneUnplugged = headphoneUnpluggedDuringInterrupt,
            ) && music?.canResume() == true
        clearPendingResume()
        activeOwner = if (shouldResume) Owner.MUSIC else Owner.NONE
        if (shouldResume) music.fadeInAndResume()
    }

    fun handleHeadphoneUnplugged() {
        headphoneUnpluggedDuringInterrupt = true
        clearPendingResume()
        if (activeOwner == Owner.VIDEO) {
            interruptionHooks.values.filter { it.first == Owner.VIDEO }.forEach { it.second() }
        } else activeSpeaker?.let { interruptionHooks[it]?.second?.invoke() }
    }

    fun clearPendingResume() {
        musicInterruptedAtMs = null
        musicInterruptedBy = null
    }
}
