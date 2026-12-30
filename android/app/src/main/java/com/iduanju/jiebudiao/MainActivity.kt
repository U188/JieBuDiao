package com.iduanju.jiebudiao

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import com.iduanju.jiebudiao.ui.RootScreen
import com.iduanju.jiebudiao.ui.theme.IdjTheme
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

object PipHost {
    val isInPip = mutableStateOf(false)
    var onUserLeaveHint: (() -> Unit)? = null
}

class MainActivity : ComponentActivity() {
    private val incomingRoute = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        incomingRoute.value = intent?.getStringExtra("route")
        if (com.iduanju.jiebudiao.ui.tv.TvModePrefs.shouldRedirectToTv(this, intent)) {
            com.iduanju.jiebudiao.ui.tv.TvModePrefs.openTvActivity(this)
            return
        }
        enableEdgeToEdge()
        val defaultOrientation = com.iduanju.jiebudiao.ui.player.defaultAppOrientation(this)
        if (requestedOrientation != defaultOrientation) runCatching { requestedOrientation = defaultOrientation }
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
            IdjTheme(skinId = IdjApp.instance.settings.skinId) {
                Surface(Modifier.fillMaxSize(), color = IdjThemeColors.bg) {
                    RootScreen(initialRoute = incomingRoute.value)
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingRoute.value = intent.getStringExtra("route")
        if (incomingRoute.value == "audiobook/player") {
            IdjApp.instance.audiobookPlayer.showPlayer = IdjApp.instance.audiobookPlayer.book != null
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        PipHost.onUserLeaveHint?.invoke()
    }

    override fun onStop() {
        super.onStop()
        com.iduanju.jiebudiao.ui.components.GlassRenderSafety.cancelPendingStartupProbe()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!com.iduanju.jiebudiao.ui.player.isPlayerWindowActive()) {
            val want = com.iduanju.jiebudiao.ui.player.defaultAppOrientation(newConfig.smallestScreenWidthDp)
            if (requestedOrientation != want) runCatching { requestedOrientation = want }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        PipHost.isInPip.value = isInPictureInPictureMode
    }
}
