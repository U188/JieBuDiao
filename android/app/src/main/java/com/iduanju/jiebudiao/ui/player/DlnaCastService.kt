package com.iduanju.jiebudiao.ui.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import java.util.concurrent.ConcurrentHashMap

/** Owns the Wi-Fi performance lock and visible foreground lifetime of active DLNA proxy servers. */
internal class DlnaCastService : Service() {
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, notification())
        wifiLock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "idj-dlna-cast")?.apply { setReferenceCounted(false); acquire() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (tokens.isEmpty()) stopSelf(startId)
        return START_NOT_STICKY
    }
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (wifiLock?.isHeld == true) wifiLock?.release()
        wifiLock = null
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "DLNA 投屏", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun notification(): Notification = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_upload)
        .setContentTitle("正在 DLNA 投屏")
        .setContentText("保持网络连接以继续播放")
        .setOngoing(true)
        .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
        .build()

    companion object {
        private const val CHANNEL = "dlna-cast"
        private const val NOTIFICATION_ID = 348
        private val tokens = ConcurrentHashMap.newKeySet<String>()

        @Synchronized fun start(context: Context, token: String) {
            tokens += token
            val intent = Intent(context, DlnaCastService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
        }

        @Synchronized fun stop(context: Context, token: String) {
            if (tokens.remove(token) && tokens.isEmpty()) context.stopService(Intent(context, DlnaCastService::class.java))
        }
    }
}
