package com.shanhai.tribe

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.Toast
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.ui.GameApp
import com.shanhai.tribe.ui.GameStore
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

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
        // 崩溃日志：未捕获异常落盘，下次启动展示堆栈（真机闪退可截图定位），
        // 展示后点「继续」清除并正常进入游戏
        val crashFile = File(filesDir, "crash.log")
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                crashFile.writeText(sw.toString())
            }
            previousHandler?.uncaughtException(thread, e)
        }
        val lastCrash = runCatching {
            if (crashFile.exists()) crashFile.readText().takeIf { it.isNotBlank() } else null
        }.getOrNull()
        store = retainedStore ?: GameStore(applicationContext).also { retainedStore = it }
        handleDebugIntent(intent)
        setContent {
            var showCrash by remember { mutableStateOf(lastCrash != null) }
            if (showCrash && lastCrash != null) {
                // fix10：深色底 + 浅色字（旧版默认深色字压深底难读）
                Column(
                    Modifier.fillMaxSize().background(ComposeColor(0xFF1A140E)).padding(24.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text("上次启动崩溃日志（长按可选中复制，或点复制/分享发给开发者）",
                        fontSize = 18.sp, color = ComposeColor(0xFFFFD98A))
                    Row {
                        Button(onClick = {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("crash.log", lastCrash))
                            Toast.makeText(this@MainActivity, "崩溃日志已复制", Toast.LENGTH_SHORT).show()
                        }) { Text("复制日志") }
                        Spacer(Modifier.width(12.dp))
                        Button(onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "山海部落崩溃日志")
                                putExtra(Intent.EXTRA_TEXT, lastCrash)
                            }
                            startActivity(Intent.createChooser(intent, "分享崩溃日志"))
                        }) { Text("分享") }
                        Spacer(Modifier.width(12.dp))
                        Button(onClick = {
                            runCatching { crashFile.delete() }
                            showCrash = false
                        }) { Text("清除并继续") }
                    }
                    SelectionContainer {
                        Text(lastCrash, fontSize = 12.sp, color = ComposeColor(0xFFF2E8D5))
                    }
                }
            } else {
                GameApp(store)
            }
        }
        hideSystemBars()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::store.isInitialized) handleDebugIntent(intent)
    }

    /**
     * 调试触发入口（shanhai-debug CLI）：解析 debug_festival extra 触发兽潮征兆。
     * 双重守卫：仅测试版包名（.test）才调用，正式版收到 extra 直接忽略；
     * debugTriggerDefense 内部另有 TestMode 判定。处理后移除 extra 防重建重触发。
     */
    private fun handleDebugIntent(intent: Intent?) {
        val festivalId = intent?.getStringExtra("debug_festival") ?: return
        intent.removeExtra("debug_festival")
        if (!packageName.endsWith(".test")) return
        store.debugTriggerDefense(festivalId)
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
