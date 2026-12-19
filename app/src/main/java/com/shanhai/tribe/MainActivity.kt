package com.shanhai.tribe

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.shanhai.tribe.ui.GameApp
import com.shanhai.tribe.ui.GameStore

class MainActivity : ComponentActivity() {

    private lateinit var store: GameStore

    override fun onCreate(savedInstanceState: Bundle?) {
        // 全面屏：内容延伸至系统栏区域，深色背景配浅色系统图标
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        store = GameStore(applicationContext)
        setContent {
            GameApp(store)
        }
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // 状态栏/导航栏被滑出后，恢复焦点立即再次隐藏（沉浸式）
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
        }
    }

    override fun onStop() {
        super.onStop()
        // 退到后台立即落盘，保证离线进度不丢失
        if (::store.isInitialized) store.saveNow()
    }
}
