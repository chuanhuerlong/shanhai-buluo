package com.shanhai.tribe

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
    }

    override fun onStop() {
        super.onStop()
        // 退到后台立即落盘，保证离线进度不丢失
        if (::store.isInitialized) store.saveNow()
    }
}
