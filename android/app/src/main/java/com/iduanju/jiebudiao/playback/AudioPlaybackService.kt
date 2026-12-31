@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.iduanju.jiebudiao.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.Player
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.MediaStyleNotificationHelper

internal open class AudioForeground(
    service: Class<out AudioPlaybackService>, notificationId: Int,
) : PlaybackForeground<AudioPlaybackService>(service, notificationId) {
    override fun onPreparationTimeout(service: AudioPlaybackService) = service.refreshNotification()

    fun cancelPreparation() {
        if (!preparing) return
        finishPreparation()
        active?.refreshNotification()
    }
}

internal abstract class AudioPlaybackService(
    private val foreground: AudioForeground,
    private val channel: String,
    private val channelName: String,
) : MediaSessionService() {
    protected abstract val session: MediaSession?
    protected abstract val title: String?
    protected abstract val artist: String?

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channel, channelName, NotificationManager.IMPORTANCE_LOW)
            )
        }
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this)
            .setNotificationId(foreground.notificationId).setChannelId(channel).build())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val current = session
        if (current != null && current !in sessions) addSession(current)
        if (intent?.action == PlaybackForeground.PREPARE) {
            val notification = current?.let {
                NotificationCompat.Builder(this, channel)
                    .setSmallIcon(android.R.drawable.ic_media_play)
                    .setContentTitle(title).setContentText(artist)
                    .setContentIntent(it.sessionActivity)
                    .setStyle(MediaStyleNotificationHelper.MediaStyle(it))
                    .setOnlyAlertOnce(true).setOngoing(true).build()
            }
            foreground.promote(this, startId, intent, notification)
            return START_NOT_STICKY
        }
        if (current == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun isPlaybackOngoing(): Boolean = foreground.preparing || super.isPlaybackOngoing()

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        if (session !== this.session) return
        if (foreground.preparing && (!startInForegroundRequired || !session.player.playWhenReady ||
                session.player.playbackState !in Player.STATE_BUFFERING..Player.STATE_READY)) return
        super.onUpdateNotification(session, startInForegroundRequired)
        foreground.foregroundChanged(this, startInForegroundRequired)
    }

    fun refreshNotification() {
        val current = session
        val player = current?.player
        val playing = player != null && player.playWhenReady && player.playbackState in Player.STATE_BUFFERING..Player.STATE_READY
        if (!playing) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            foreground.foregroundChanged(this, false)
            stopSelf()
        }
        if (current != null) onUpdateNotification(current, playing)
    }

    override fun onDestroy() {
        foreground.foregroundChanged(this, false)
        super.onDestroy()
    }
}
