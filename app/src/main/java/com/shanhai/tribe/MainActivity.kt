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

    override fun onResume() {
        super.onResume()
        // 回到前台：防守时钟/产出从暂停处继续，后台时长不计入
        if (::store.isInitialized) store.onForeground()
    }

    override fun onPause() {
        super.onPause()
        // 切后台/退出：累加在线时长到暂停瞬间并落盘，时钟随之冻结
        if (::store.isInitialized) store.onBackground()
    }

    override fun onStop() {
        super.onStop()
        // 退到后台立即落盘兜底（onPause 已落盘，此处防异常路径丢档）
        if (::store.isInitialized) store.saveNow()
    }
}
