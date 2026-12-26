package com.shanhai.tribe.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.ui.base.BaseScreen
import com.shanhai.tribe.ui.battle.BattleScreen
import com.shanhai.tribe.ui.beast.BeastScreen
import com.shanhai.tribe.ui.beast.FormationScreen
import com.shanhai.tribe.ui.campaign.CampaignScreen
import com.shanhai.tribe.ui.defense.DefenseScreen
import com.shanhai.tribe.ui.defense.OmenOverlay
import com.shanhai.tribe.ui.defense.quakeOffset
import com.shanhai.tribe.ui.task.TaskScreen
import com.shanhai.tribe.ui.theme.C
import kotlinx.coroutines.delay

/** 应用根：帧循环驱动 + 屏幕切换 + 全局提示 */
@Composable
fun GameApp(store: GameStore) {
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { t ->
                if (last != 0L) store.frameTick((t - last) / 1_000_000_000f)
                last = t
            }
        }
    }
    LaunchedEffect(store.toast) {
        if (store.toast.isNotEmpty()) {
            delay(2200)
            store.toast = ""
        }
    }
    // 兽潮征兆地震段：根容器间歇抖屏（逐帧重组仅在征兆期间）
    val density = LocalDensity.current.density
    if (store.omen != null) store.frame
    val shake = quakeOffset(store, density)
    Box(
        Modifier.fillMaxSize().background(C.BG)
            .offset { shake }
    ) {
        // 各页根背景与背景图一致：统一用基地背景图 Crop 铺满 + 半透明压暗（画布页会自行盖满）
        val bg = ArtAssets.background(LocalContext.current, GameConfig.BASE_BG)
        if (bg != null) {
            Image(
                bitmap = bg, contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(Modifier.fillMaxSize().background(Color(0x66000000)))
        }
        when (store.screen) {
            Screen.BASE -> BaseScreen(store)
            Screen.BATTLE -> BattleScreen(store)
            Screen.DEFENSE -> DefenseScreen(store)
            Screen.CAMPAIGN -> CampaignScreen(store)
            Screen.BEAST -> BeastScreen(store)
            Screen.FORMATION -> FormationScreen(store)
            Screen.TASKS -> TaskScreen(store)
        }
        // 兽潮征兆全屏 overlay（任意页面可见，不拦截触摸）
        OmenOverlay(store)
        if (store.toast.isNotEmpty()) {
            Surface(
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 52.dp),
                shape = RoundedCornerShape(20.dp),
                color = C.PANEL_LIGHT
            ) {
                Text(
                    store.toast,
                    color = C.TEXT,
                    fontSize = 15.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }
        }
    }
}
