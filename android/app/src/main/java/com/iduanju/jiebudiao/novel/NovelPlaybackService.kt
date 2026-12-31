package com.iduanju.jiebudiao.novel

import com.iduanju.jiebudiao.playback.AudioForeground
import com.iduanju.jiebudiao.playback.AudioPlaybackService

internal class NovelPlaybackService : AudioPlaybackService(Companion, "idj-novel", "小说朗读") {
    override val session get() = NovelPlayback.session?.takeIf { NovelPlayback.state?.video == false }
    override val title get() = NovelPlayback.state?.title
    override val artist get() = NovelPlayback.state?.queue?.book

    companion object : AudioForeground(NovelPlaybackService::class.java, 1004)
}
