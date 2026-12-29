package com.iduanju.jiebudiao.music

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.MediaStyleNotificationHelper
import com.iduanju.jiebudiao.IdjApp
import kotlinx.coroutines.CompletableDeferred

/**
 * Dedicated background Media3 service for serverless music playback.
 * Keeps playback alive with lock-screen / Bluetooth / headset controls and media notification.
 */
@OptIn(UnstableApi::class)
class MusicPlaybackService : MediaSessionService() {
    private val controller get() = IdjApp.instance.musicPlayer
    private var preparing = false

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "音乐播放", NotificationManager.IMPORTANCE_LOW)
            )
        }
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this)
            .setNotificationId(NOTIFICATION_ID).setChannelId(CHANNEL).build())
        active = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val session = controller.mediaSession ?: run {
            pending?.complete(false)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (session !in sessions) addSession(session)
        if (intent?.action == PREPARE) {
            val request = pending
            if (request == null) {
                if (!isPlaybackOngoing) stopSelf(startId)
            } else {
                request.complete(isPlaybackOngoing || beginPreparation(session))
            }
            return START_NOT_STICKY
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun beginPreparation(session: MediaSession): Boolean {
        val track = controller.currentTrack ?: return false
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(track.title).setContentText(track.artist)
            .setContentIntent(session.sessionActivity)
            .setStyle(MediaStyleNotificationHelper.MediaStyle(session))
            .setOnlyAlertOnce(true).setOngoing(true).build()
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } catch (_: IllegalStateException) {
            stopSelf()
            return false
        }
        preparing = true
        return true
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = controller.mediaSession

    override fun isPlaybackOngoing(): Boolean = preparing || super.isPlaybackOngoing()

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        if (controller.resolvingTrack || (preparing && !startInForegroundRequired && controller.isLoading)) return
        super.onUpdateNotification(session, startInForegroundRequired)
        preparing = false
    }

    private fun endPreparation() {
        if (!preparing && !controller.resolvingTrack) return
        preparing = false
        controller.mediaSession?.let { super.onUpdateNotification(it, false) }
    }

    override fun onDestroy() {
        if (active === this) active = null
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 1002
        private const val CHANNEL = "idj-music"
        private const val PREPARE = "com.iduanju.jiebudiao.music.PREPARE"
        private var pending: CompletableDeferred<Boolean>? = null
        private var active: MusicPlaybackService? = null

        internal val connected: Boolean get() = active != null

        internal suspend fun prepare(context: Context): Boolean {
            val service = active
            if (service != null && service.isPlaybackOngoing) {
                service.preparing = true
                return true
            }
            val request = CompletableDeferred<Boolean>()
            pending = request
            try {
                val intent = Intent(context, MusicPlaybackService::class.java).setAction(PREPARE)
                try {
                    ContextCompat.startForegroundService(context, intent)
                } catch (_: IllegalStateException) {
                    return false
                }
                return request.await()
            } finally {
                if (pending === request) pending = null
            }
        }

        internal fun cancelPreparation() {
            active?.endPreparation()
        }
    }
}
