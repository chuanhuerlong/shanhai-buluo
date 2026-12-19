package com.shanhai.tribe.ui.campaign

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.component.CostRow
import com.shanhai.tribe.ui.component.NavBar
import com.shanhai.tribe.ui.component.RoundButton
import com.shanhai.tribe.ui.component.StarsBadge
import com.shanhai.tribe.ui.component.UiBtnStyle
import com.shanhai.tribe.ui.component.UiButton
import com.shanhai.tribe.ui.component.UiPanel
import com.shanhai.tribe.ui.component.textBacking
import com.shanhai.tribe.ui.component.uiTextStyle
import com.shanhai.tribe.ui.theme.C
import com.shanhai.tribe.ui.theme.buildingColor

@Composable
fun CampaignScreen(store: GameStore) {
    store.frame
    val s = store.state
    val totalStars = s.levelStars.values.sum()
    var selectedLevel by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("战役地图", style = uiTextStyle(22.sp, C.GOLD, true))
            Spacer(Modifier.weight(1f))
            Text("总星数 $totalStars/72", style = uiTextStyle(16.sp, C.TEXT, true))
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            for (ch in 0 until 4) {
                Column {
                    Text(
                        "第${ch + 1}章  ${GameConfig.CHAPTER_NAMES[ch]}",
                        style = uiTextStyle(14.sp, C.GOLD, true),
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    ChapterRow(store, ch) { selectedLevel = it }
                }
            }
        }
        NavBar(store, Modifier.fillMaxWidth())
    }
    selectedLevel?.let { id -> LevelDetailPanel(store, id) { selectedLevel = null } }
}

/** 章节行：章节背景 + 关卡节点圆形按钮连线（横向可滚动） */
@Composable
private fun ChapterRow(store: GameStore, ch: Int, onSelect: (Int) -> Unit) {
    val ctx = LocalContext.current
    val bg = ArtAssets.background(ctx, GameConfig.chapterBg(ch + 1))
    Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp))) {
        if (bg != null) {
            Image(bitmap = bg, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Box(Modifier.fillMaxSize().background(C.BG_DEEP))
        }
        Box(Modifier.fillMaxSize().background(Color(0x55000000)))
        Row(
            Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 0 until 6) {
                val id = ch * 6 + 1 + i
                if (i > 0) {
                    Box(
                        Modifier.width(16.dp).height(3.dp)
                            .background(if (store.state.levelStars[id - 1] ?: 0 > 0) C.GOLD else C.GOLD.copy(alpha = 0.35f))
                    )
                }
                LevelNode(store, id, onSelect)
            }
        }
    }
}

@Composable
private fun LevelNode(store: GameStore, id: Int, onSelect: (Int) -> Unit) {
    val stars = store.state.levelStars[id] ?: 0
    val unlocked = id == 1 || (store.state.levelStars[id - 1] ?: 0) > 0
    val cfg = GameConfig.levelConfig(id)
    Column(
        Modifier.width(96.dp).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        RoundButton(
            "$id",
            enabled = unlocked,
            onClick = { onSelect(id) },
            size = 52.dp, fontSize = 18.sp
        )
        Text(
            cfg.name,
            color = if (unlocked) C.TEXT else C.TEXT_DIM,
            fontSize = 9.sp, maxLines = 1,
            modifier = Modifier.textBacking(alpha = 0.5f, corner = 4, padH = 4, padV = 1)
        )
        StarsBadge(stars, locked = !unlocked, modifier = Modifier.padding(top = 2.dp), height = 15.dp)
    }
}

/** 关卡详情面板：敌方构成 + 奖励预览 + 开始战斗 */
@Composable
private fun LevelDetailPanel(store: GameStore, id: Int, onClose: () -> Unit) {
    val cfg = GameConfig.levelConfig(id)
    val unlocked = id == 1 || (store.state.levelStars[id - 1] ?: 0) > 0
    val ctx = LocalContext.current
    Box(
        Modifier.fillMaxSize().background(Color(0x99000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() },
        contentAlignment = Alignment.Center
    ) {
        UiPanel(
            Modifier.width(460.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { /* 吞掉点击 */ }
        ) {
            Text("${cfg.name}（第${cfg.chapter}章）", style = uiTextStyle(22.sp, C.GOLD, true))
            Text("时限 ${cfg.timeLimitSec}s", color = C.TEXT, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            Text("敌方构成", style = uiTextStyle(14.sp, C.TEXT, true))
            for (sp in cfg.spawns) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                    val bmp = ArtAssets.building(ctx, GameConfig.buildingConfig(sp.type).art)
                    if (bmp != null) {
                        Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(24.dp))
                    } else {
                        Box(Modifier.size(24.dp).background(buildingColor(sp.type), RoundedCornerShape(4.dp)))
                    }
                    Text(" ${GameConfig.buildingConfig(sp.type).name} Lv.${sp.level}", color = C.TEXT, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("奖励预览（每星）", style = uiTextStyle(14.sp, C.TEXT, true))
            CostRow(cfg.reward, true)
            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                UiButton(
                    "开始战斗", UiBtnStyle.PRIMARY,
                    enabled = unlocked,
                    onClick = {
                        store.startBattle(id)
                        onClose()
                    },
                    width = 180.dp, height = 52.dp, fontSize = 16.sp
                )
                UiButton("关闭", UiBtnStyle.SECONDARY, onClick = onClose, width = 120.dp, height = 52.dp, fontSize = 15.sp)
            }
        }
    }
}
