package com.iduanju.jiebudiao

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.iduanju.jiebudiao.music.AppAudioArbiter
import com.iduanju.jiebudiao.ui.RootScreen
import com.iduanju.jiebudiao.ui.theme.IdjTheme
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class PipHost {
    val isInPip = mutableStateOf(false)
    var onUserLeaveHint: (() -> Unit)? = null
}

internal val android.app.Activity?.pipHost get() = (this as? MainActivity)?.pip

internal fun android.app.Activity?.inPipMode(): Boolean = pipHost?.isInPip?.value == true ||
    (android.os.Build.VERSION.SDK_INT >= 24 && this?.isInPictureInPictureMode == true)

internal val android.app.Activity.inMultiWindow: Boolean
    get() = android.os.Build.VERSION.SDK_INT >= 24 && isInMultiWindowMode

internal class RouteRequest(val route: String)

internal fun ComponentActivity.observeHostLifecycle() {
    val webdav = IdjApp.instance.webdav
    lifecycle.addObserver(object : DefaultLifecycleObserver {
        private var startup: kotlinx.coroutines.Job? = null

        override fun onStart(owner: LifecycleOwner) {
            AppAudioArbiter.onStart(owner)
            IdjApp.instance.plugins.resumeSessionBudget()
            IdjApp.instance.tvbox.engine.resumeSessionBudget()
            startup = owner.lifecycleScope.launch {
                delay(2_200L)
                webdav.autoSyncIfNeeded()
            }
        }

        override fun onStop(owner: LifecycleOwner) {
            AppAudioArbiter.onStop(owner)
            startup?.cancel()
            startup = null
        }
    })
}

class MainActivity : ComponentActivity() {
    internal val pip = PipHost()
    private val pendingRoutes = mutableStateListOf<RouteRequest>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pip.isInPip.value = inPipMode()
        if (savedInstanceState == null) {
            intent?.getStringExtra("route")?.let { pendingRoutes.add(RouteRequest(it)) }
        } else {
            savedInstanceState.getStringArrayList("pendingRoutes")?.mapTo(pendingRoutes, ::RouteRequest)
        }
        if (pendingRoutes.isEmpty() && com.iduanju.jiebudiao.ui.tv.TvModePrefs.shouldRedirectToTv(this, intent)) {
            com.iduanju.jiebudiao.ui.tv.TvModePrefs.openTvActivity(this)
            return
        }
        observeHostLifecycle()
        enableEdgeToEdge()
        val defaultOrientation = com.iduanju.jiebudiao.ui.player.defaultAppOrientation(this)
        if (!inMultiWindow && requestedOrientation != defaultOrientation) runCatching { requestedOrientation = defaultOrientation }
        if(BuildConfig.DEBUG) {
            com.iduanju.jiebudiao.ui.UiEvidence.keepChrome=intent?.getBooleanExtra("qaKeepChrome",false) ?: false
            com.iduanju.jiebudiao.ui.UiEvidence.page=intent?.getStringExtra("qaPage").orEmpty()
            if(com.iduanju.jiebudiao.ui.UiEvidence.page=="novel")com.iduanju.jiebudiao.ui.home.HomeJump.label="小说"
            com.iduanju.jiebudiao.ui.UiEvidence.panel=intent?.getStringExtra("qaPanel")
            com.iduanju.jiebudiao.ui.UiEvidence.scroll=intent?.getBooleanExtra("qaScroll",false) ?: false
            com.iduanju.jiebudiao.ui.UiEvidence.landscape=intent?.getBooleanExtra("qaLandscape",false) ?: false
            com.iduanju.jiebudiao.ui.UiEvidence.switchEpisode=intent?.getBooleanExtra("qaSwitch",false) ?: false
        }
        com.iduanju.jiebudiao.ui.components.GlassRenderSafety.beginStartupRenderProbe()
        setContent {
            IdjTheme(skin = IdjApp.instance.settings.skins.current) {
                Surface(Modifier.fillMaxSize(), color = IdjThemeColors.bg) {
                    RootScreen(pendingRoutes.firstOrNull()) { pendingRoutes.remove(it) }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("route")?.let { pendingRoutes.add(RouteRequest(it)) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("pendingRoutes", pendingRoutes.mapTo(ArrayList()) { it.route })
        super.onSaveInstanceState(outState)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pip.onUserLeaveHint?.invoke()
    }

    override fun onStop() {
        super.onStop()
        com.iduanju.jiebudiao.ui.components.GlassRenderSafety.cancelPendingStartupProbe()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!inMultiWindow && !com.iduanju.jiebudiao.ui.player.isPlayerWindowActive()) {
            val want = com.iduanju.jiebudiao.ui.player.defaultAppOrientation(newConfig.smallestScreenWidthDp)
            if (requestedOrientation != want) runCatching { requestedOrientation = want }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pip.isInPip.value = isInPictureInPictureMode
    }
}
