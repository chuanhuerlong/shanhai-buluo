package com.shanhai.tribe.ui.task

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.engine.EconomyEngine
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.component.CostRow
import com.shanhai.tribe.ui.Screen
import com.shanhai.tribe.ui.component.ResIcon
import com.shanhai.tribe.ui.component.UiBar
import com.shanhai.tribe.ui.component.UiBarKind
import com.shanhai.tribe.ui.component.UiBtnStyle
import com.shanhai.tribe.ui.component.UiButton
import com.shanhai.tribe.ui.component.UiPanel
import com.shanhai.tribe.ui.component.uiTextStyle
import com.shanhai.tribe.ui.resStr
import com.shanhai.tribe.ui.theme.C

@Composable
fun TaskScreen(store: GameStore) {
    store.frame
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("每日任务与成就", style = uiTextStyle(22.sp, C.GOLD, true))
            Spacer(Modifier.weight(1f))
            TabChip("每日任务", store.taskTab == 0, Modifier.padding(end = 6.dp)) { store.taskTab = 0 }
            TabChip("成就", store.taskTab == 1) { store.taskTab = 1 }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (store.taskTab == 0) DailyTasks(store) else Achievements(store)
        }
        Row(Modifier.fillMaxWidth().padding(12.dp)) {
            UiButton("返回基地", UiBtnStyle.SECONDARY, onClick = { store.goto(Screen.BASE) }, width = 140.dp, height = 48.dp, fontSize = 15.sp)
        }
    }
}

@Composable
private fun TabChip(label: String, active: Boolean, mod: Modifier = Modifier, onClick: () -> Unit) {
    if (active) {
        UiButton(label, UiBtnStyle.SECONDARY, onClick = onClick, width = 110.dp, height = 40.dp, fontSize = 14.sp, modifier = mod)
    } else {
        Box(
            mod.width(110.dp).height(40.dp).background(C.BG_DEEP, RoundedCornerShape(12.dp)).clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = C.TEXT_DIM, fontSize = 14.sp)
        }
    }
}

@Composable
private fun DailyTasks(store: GameStore) {
    // 订阅帧计数：任务进度条/领取按钮状态随生产等实时刷新
    store.frame
    val s = store.state
    Text("每日 0 点刷新，完成任务领取奖励", color = C.TEXT_DIM, fontSize = 11.sp)
    for (id in s.dailyTaskIds) {
        val def = GameConfig.dailyTask(id)
        val progress = (s.dailyProgress[id] ?: 0).coerceAtMost(def.target)
        val claimed = id in s.dailyClaimed
        val canClaim = EconomyEngine.canClaimTask(s, id)
        // 任务行面板：最小高 72dp，左图标 / 中文字 / 右按钮，内容 padding 水平 28dp 垂直 14dp
        UiPanel(Modifier.fillMaxWidth().heightIn(min = 72.dp), paddingH = 28.dp, paddingV = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ResIcon("renwu", "任务", size = 34.dp)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(def.name, color = C.TEXT, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                    UiBar(progress.toFloat() / def.target, UiBarKind.PROGRESS, Modifier.fillMaxWidth(), height = 12.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$progress/${def.target}", color = C.TEXT_DIM, fontSize = 11.sp)
                        Spacer(Modifier.width(10.dp))
                        Text("奖励：", color = C.TEXT_DIM, fontSize = 11.sp)
                        CostRow(GameConfig.dailyReward(s, def), true, iconSize = 12.dp, textSize = 11.sp)
                    }
                }
                UiButton(
                    if (claimed) "已领取" else "领取",
                    UiBtnStyle.PRIMARY,
                    enabled = canClaim,
                    onClick = { store.claimTask(id) },
                    width = 96.dp, height = 44.dp, fontSize = 14.sp
                )
            }
        }
    }
}

@Composable
private fun Achievements(store: GameStore) {
    // 订阅帧计数：成就达成后即时点亮
    store.frame
    val s = store.state
    Text("达成条件后自动发放奖励", color = C.TEXT_DIM, fontSize = 11.sp)
    for (def in GameConfig.ACHIEVEMENTS) {
        val unlocked = def.id in s.achievements
        // 成就行面板：最小高 72dp，左图标 / 中文字 / 右奖励
        UiPanel(Modifier.fillMaxWidth().heightIn(min = 72.dp), paddingH = 28.dp, paddingV = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ResIcon("chengjiu", "成就", size = 34.dp, dimmed = !unlocked)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(def.name, style = uiTextStyle(14.sp, if (unlocked) C.GOLD else C.TEXT, true))
                    Text(def.desc, color = C.TEXT_DIM, fontSize = 11.sp)
                }
                Box(Modifier.widthIn(min = 120.dp), contentAlignment = Alignment.CenterEnd) {
                    Text(
                        if (unlocked) "✓ ${resStr(def.reward)}" else resStr(def.reward),
                        color = if (unlocked) C.JADE else C.TEXT_DIM,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}
