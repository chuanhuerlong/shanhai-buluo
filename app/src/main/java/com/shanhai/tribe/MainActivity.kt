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

    companion object {
        /**
         * 同进程保留的 GameStore：Activity 重建（配置变化等）复用同一实例，
         * 防守战在内存中继续、切后台返回不判负；进程被杀后静态引用随进程消失，
         * 新进程新建 store 时启动读档发现「防守进行中」标记即判负重开
         * （兽潮进行时退出 = 防守失败）。store 只持有 applicationContext，无 Activity 泄漏。
         */
        private var retainedStore: GameStore? = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 全面屏：内容延伸至系统栏区域，深色背景配浅色系统图标
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        store = retainedStore ?: GameStore(applicationContext).also { retainedStore = it }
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
