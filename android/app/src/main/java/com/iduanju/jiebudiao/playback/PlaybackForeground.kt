package com.iduanju.jiebudiao.playback

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

internal abstract class PlaybackForeground<ServiceType : Service>(
    private val serviceClass: Class<out ServiceType>,
    val notificationId: Int,
) {
    internal var active: ServiceType? = null
        private set
    private var pending: CompletableDeferred<Boolean>? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var generation = 0L
    private val timeout = Runnable {
        finishPreparation()
        active?.let(::onPreparationTimeout)
    }
    protected abstract fun onPreparationTimeout(service: ServiceType)
    var preparing = false
        private set

    @Suppress("DEPRECATION")
    fun beginPreparation(context: Context): Long {
        finishPreparation()
        generation++
        val app = context.applicationContext
        preparing = true
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "idj:resolve").apply { acquire(60_000L) }
        val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        wifiLock = wifi?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "idj:resolve")?.apply { acquire() }
        handler.postDelayed(timeout, 60_000L)
        return generation
    }

    suspend fun prepare(context: Context, ticket: Long = beginPreparation(context)): Boolean {
        if (ticket != generation || !preparing) return false
        if (active != null) return true
        val request = CompletableDeferred<Boolean>()
        pending = request
        try {
            val intent = Intent(context, serviceClass).setAction(PREPARE).putExtra(REQUEST, ticket)
            ContextCompat.startForegroundService(context, intent)
            return withTimeoutOrNull(4_500L) { request.await() } == true && generation == ticket
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: IllegalStateException) {
            return false
        } catch (_: SecurityException) {
            return false
        } finally {
            if (pending === request) finishPreparation()
        }
    }

    fun promote(service: ServiceType, startId: Int, intent: Intent?, notification: Notification?) {
        val request = pending
        if (request == null || intent?.getLongExtra(REQUEST, -1L) != generation) {
            if (active == null && request == null) service.stopSelf(startId)
            return
        }
        val promoted = notification != null && try {
            ServiceCompat.startForeground(service, notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            true
        } catch (_: IllegalStateException) {
            false
        } catch (_: SecurityException) {
            false
        }
        if (!promoted) {
            service.stopSelf(startId)
            finishPreparation()
            return
        }
        active = service
        pending = null
        request.complete(true)
    }

    fun foregroundChanged(service: ServiceType, foreground: Boolean) {
        if (foreground) {
            active = service
            val request = pending
            pending = null
            finishPreparation()
            request?.complete(true)
        } else if (active === service) {
            active = null
            finishPreparation()
        }
    }

    fun finishPreparation() {
        preparing = false
        releaseLocks()
        val request = pending
        pending = null
        request?.complete(false)
    }

    private fun releaseLocks() {
        if (wakeLock == null) return
        handler.removeCallbacks(timeout)
        wifiLock?.release()
        wifiLock = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    companion object {
        const val PREPARE = "com.iduanju.jiebudiao.playback.PREPARE"
        private const val REQUEST = "preparationId"
    }
}
