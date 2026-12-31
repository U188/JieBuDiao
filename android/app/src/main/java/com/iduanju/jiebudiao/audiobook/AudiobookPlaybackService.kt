package com.iduanju.jiebudiao.audiobook

import android.content.Intent
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.playback.AudioForeground
import com.iduanju.jiebudiao.playback.AudioPlaybackService

internal class AudiobookPlaybackService : AudioPlaybackService(Companion, "idj-audiobook", "听书播放") {
    private val controller get() = IdjApp.instance.audiobookPlayer
    override val session get() = controller.mediaSession
    override val title get() = controller.chapter?.title ?: controller.book?.title
    override val artist get() = controller.book?.narrator?.ifBlank { controller.book?.author }

    override fun onTaskRemoved(rootIntent: Intent?) {
        controller.saveProgress()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        controller.saveProgress()
        super.onDestroy()
    }

    companion object : AudioForeground(AudiobookPlaybackService::class.java, 1003)
}
