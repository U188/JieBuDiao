package com.iduanju.jiebudiao.music

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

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
object AppAudioArbiter {
    enum class Owner { NONE, MUSIC, VIDEO, NOVEL_TTS, NOVEL_AUDIO, AUDIOBOOK }

    /** Spoken-audio engines register cancellation hooks, including pending chapter resolution. */
    val interruptionHooks = mutableMapOf<Any, Pair<Owner, () -> Unit>>()

    interface MusicHooks {
        fun isPlaying(): Boolean
        fun fadeOutAndPause()
        fun fadeInAndResume()
    }

    interface VideoHooks {
        fun pauseForMusicTakeover()
    }

    const val SMART_RESUME_THRESHOLD_MS = 180_000L
    private const val POLICY_KEY = "stv.music.resumePolicy"

    private var appContext: Context? = null

    var resumePolicy by mutableStateOf(MusicResumePolicy.SMART)
        private set

    var activeOwner by mutableStateOf(Owner.NONE)
        private set

    var appInForeground: Boolean = true
        internal set

    var musicInterruptedAtMs: Long? = null
        private set
    var musicInterruptedBy: Owner? = null
        private set

    private var headphoneUnpluggedDuringInterrupt = false

    var musicHooks: MusicHooks? = null
    var videoHooks: VideoHooks? = null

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

    fun lifecycleObserver(): DefaultLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) { appInForeground = true }
        override fun onStop(owner: LifecycleOwner) { appInForeground = false }
    }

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

    fun claim(owner: Owner, nowMs: Long = System.currentTimeMillis()) {
        val previous = activeOwner
        if (previous != owner) {
            clearPendingResume()
            activeOwner = owner // Old players may synchronously call release() while being paused.
            interruptionHooks.values.toList().forEach { (other, pause) -> if (other != owner) pause() }
            if (owner == Owner.AUDIOBOOK && previous == Owner.VIDEO) videoHooks?.pauseForMusicTakeover()
        }
        if (owner == Owner.MUSIC) {
            if (previous == Owner.VIDEO) {
                videoHooks?.pauseForMusicTakeover()
            }
            activeOwner = Owner.MUSIC
            clearPendingResume()
            return
        }

        if (musicHooks?.isPlaying() == true) {
            musicInterruptedAtMs = nowMs
            musicInterruptedBy = owner
            headphoneUnpluggedDuringInterrupt = false
            musicHooks?.fadeOutAndPause()
        }
        activeOwner = owner
    }

    fun release(owner: Owner, nowMs: Long = System.currentTimeMillis(), inForeground: Boolean = appInForeground) {
        if (activeOwner != owner) return
        val started = musicInterruptedAtMs
        val shouldResume = if (started != null && musicInterruptedBy == owner) {
            val res = shouldAutoResumeMusic(
                policy = resumePolicy,
                wasPlayingBeforeInterrupt = true,
                elapsedMs = nowMs - started,
                appInForeground = inForeground,
                headphoneUnplugged = headphoneUnpluggedDuringInterrupt,
            )
            clearPendingResume()
            res
        } else {
            false
        }

        if (activeOwner == owner) {
            activeOwner = if (shouldResume) Owner.MUSIC else Owner.NONE
        }
        if (shouldResume) {
            musicHooks?.fadeInAndResume()
        }
    }

    fun handleHeadphoneUnplugged() {
        headphoneUnpluggedDuringInterrupt = true
        clearPendingResume()
    }

    fun clearPendingResume() {
        musicInterruptedAtMs = null
        musicInterruptedBy = null
    }
}
