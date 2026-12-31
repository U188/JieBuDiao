package com.iduanju.jiebudiao.ui.player

import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.iduanju.jiebudiao.playback.PlaybackForeground

internal class VideoPlaybackService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        promote(this, startId, intent, PlayerMediaSession.notification)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        foregroundChanged(this, false)
        super.onDestroy()
    }

    companion object : PlaybackForeground<VideoPlaybackService>(VideoPlaybackService::class.java, 0x1D0A) {
        override fun onPreparationTimeout(service: VideoPlaybackService) = stop()

        fun stop() {
            finishPreparation()
            val service = active ?: return
            foregroundChanged(service, false)
            ServiceCompat.stopForeground(service, ServiceCompat.STOP_FOREGROUND_DETACH)
            service.stopSelf()
        }
    }
}
