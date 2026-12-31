package com.iduanju.jiebudiao.ui.tv

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.iduanju.jiebudiao.observeHostLifecycle
import com.iduanju.jiebudiao.ui.theme.IdjTheme
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.bundledSkins

/**
 * 电视端入口（Android TV 桌面的 Leanback 入口）：横屏全屏、常亮，固定深色主题。
 * 自动多端同步：启动时与切到后台时各触发一次（需在 WebDAV 页开启）。
 */
class TvActivity : ComponentActivity() {
    internal var onBackKey: ((androidx.compose.ui.input.key.KeyEvent) -> Unit)? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handleBackKey = onBackKey
        if (handleBackKey == null) return super.dispatchKeyEvent(event)
        if (event.keyCode != KeyEvent.KEYCODE_BACK && event.keyCode != KeyEvent.KEYCODE_ESCAPE) {
            return super.dispatchKeyEvent(event)
        }
        // 完整消费返回按键序列，避免松键后又触发系统返回。
        handleBackKey(androidx.compose.ui.input.key.KeyEvent(event))
        return true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observeHostLifecycle()
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        TvDebugBridge.install()
        setContent {
            IdjTheme(dark = true, skinId = bundledSkins.original.id) {
                Surface(Modifier.fillMaxSize(), color = IdjThemeColors.bg) { TvRoot() }
            }
        }
    }
}

@Composable
private fun TvRoot() {
    val activity = LocalContext.current as? TvActivity ?: return
    TvApp(activity)
}
