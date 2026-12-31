package com.iduanju.jiebudiao.ui.player

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.ceil

internal enum class SkipPart(val title: String) {
    Intro("片头"), Outro("片尾");

    fun lengthAt(positionMs: Long, durationMs: Long): Long =
        if (this == Intro) positionMs else durationMs - positionMs
}

internal data class EpisodeMarks(val intro: Long = 0L, val outro: Long = 0L) {
    operator fun get(part: SkipPart): Long = if (part == SkipPart.Intro) intro else outro

    fun with(part: SkipPart, lengthMs: Long): EpisodeMarks =
        if (part == SkipPart.Intro) copy(intro = lengthMs) else copy(outro = lengthMs)

    fun validFor(durationMs: Long): Boolean = intro + outro < durationMs &&
        intro <= limit(durationMs) && outro <= limit(durationMs)

    fun region(positionMs: Long, durationMs: Long): SkipPart? = when {
        !validFor(durationMs) -> null
        positionMs < intro -> SkipPart.Intro
        outro > 0L && positionMs >= durationMs - outro -> SkipPart.Outro
        else -> null
    }

    fun introTarget(startMs: Long, positionMs: Long, durationMs: Long): Long? =
        intro.takeIf { startMs == 0L && positionMs < intro && validFor(durationMs) }

    fun endingAt(durationMs: Long, autoNext: Boolean, hasNext: Boolean, sleepAfterEpisode: Boolean): Long? {
        if (outro == 0L || !autoNext || !hasNext || sleepAfterEpisode || !validFor(durationMs)) return null
        return durationMs - outro
    }

    companion object {
        fun limit(durationMs: Long): Long = minOf(durationMs / 4, 600_000L)

        fun countdown(remainingMs: Long, speed: Float): Int? =
            ceil(remainingMs / (speed * 1_000.0)).toInt().takeIf { it in 1..5 }

        fun markerAt(positionMs: Long, durationMs: Long): SkipPart? {
            val range = 1_000L..limit(durationMs)
            return when {
                positionMs in range -> SkipPart.Intro
                durationMs - positionMs in range -> SkipPart.Outro
                else -> null
            }
        }
    }
}

internal class SkipNotice(val text: String, val action: String, val onClick: () -> Unit)

internal class PlayerSkip(private val context: Context, private val session: PlayerSession) {
    var marks by mutableStateOf(PlayerPrefs.getEpisodeMarks(context, session.seriesId))
        private set
    var available by mutableStateOf(false)
    var editing by mutableStateOf<SkipPart?>(null)
    var notice by mutableStateOf<SkipNotice?>(null)
    var scrubbing = false
    private var introPending = false
    private var keepOutro by mutableStateOf(false)
    private val clock get() = session.clock

    fun beginEpisode(allowIntro: Boolean) {
        introPending = allowIntro
        keepOutro = false
        editing = null
        notice = null
    }

    fun onSeek(positionMs: Long) {
        introPending = false
        if (marks.region(positionMs, clock.dur) == SkipPart.Outro) keepOutro = true
        notice = null
    }

    fun onTimeline(durationMs: Long, startMs: Long): Long? {
        if (!available) return null
        if (marks.region(startMs, durationMs) == SkipPart.Outro) keepOutro = true
        if (!introPending) return null
        introPending = false
        val target = marks.introTarget(startMs, session.active.currentPosition, durationMs) ?: return null
        session.seekTo(target)
        notice = SkipNotice("已跳过片头 ${fmtClock(target)}", "回看") { session.seekTo(0L) }
        return target
    }

    val endingAt: Long? get() {
        if (!available || keepOutro || marks.outro == 0L) return null
        return marks.endingAt(clock.dur, session.autoNext, session.hasNext, session.sleepMode == -1)
    }

    val countdown: Int? get() {
        val remaining = (endingAt ?: return null) - clock.pos
        val speed = if (session.holding || session.holdLocked) session.holdSpeed else session.speed
        return EpisodeMarks.countdown(remaining, speed)
    }

    fun continueWatching() { keepOutro = true }

    fun markHere(part: SkipPart) {
        val position = clock.activeSeekTargetMs() ?: session.active.currentPosition
        val length = part.lengthAt(position, clock.dur)
        if (length !in 1_000L..EpisodeMarks.limit(clock.dur)) {
            session.hint = "当前位置不在${part.title}范围内"
            return
        }
        change(part, length)
    }

    fun adjust(part: SkipPart, deltaMs: Long) {
        val length = marks[part] + deltaMs
        if (length in 1_000L..EpisodeMarks.limit(clock.dur)) save(part, length)
    }

    fun clear(part: SkipPart) = change(part, 0L)

    private fun change(part: SkipPart, lengthMs: Long) {
        val previous = marks[part]
        editing = null
        save(part, lengthMs)
        val message = if (lengthMs == 0L) "已清除${part.title}" else "已设置${part.title} ${fmtClock(lengthMs)}"
        notice = SkipNotice(message, "撤销") { save(part, previous) }
    }

    private fun save(part: SkipPart, lengthMs: Long) {
        if (part == SkipPart.Intro) introPending = false else keepOutro = true
        marks = marks.with(part, lengthMs)
        PlayerPrefs.setEpisodeMark(context, session.seriesId, part, lengthMs)
    }
}
