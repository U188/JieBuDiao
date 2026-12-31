package com.iduanju.jiebudiao.music

import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.playback.AudioForeground
import com.iduanju.jiebudiao.playback.AudioPlaybackService

internal class MusicPlaybackService : AudioPlaybackService(Companion, "idj-music", "音乐播放") {
    private val controller get() = IdjApp.instance.musicPlayer
    override val session get() = controller.mediaSession
    override val title get() = controller.currentTrack?.title
    override val artist get() = controller.currentTrack?.artist

    companion object : AudioForeground(MusicPlaybackService::class.java, 1002)
}
