package com.shanhai.tribe.ui.beast

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.engine.EconomyEngine
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.Screen
import com.shanhai.tribe.ui.component.CostRow
import com.shanhai.tribe.ui.component.NavBar
import com.shanhai.tribe.ui.component.StarIcons
import com.shanhai.tribe.ui.component.UiBar
import com.shanhai.tribe.ui.component.UiBarKind
import com.shanhai.tribe.ui.component.UiBtnStyle
import com.shanhai.tribe.ui.component.UiButton
import com.shanhai.tribe.ui.component.UiCard
import com.shanhai.tribe.ui.component.UiPanel
import com.shanhai.tribe.ui.component.gapStr
import com.shanhai.tribe.ui.component.rememberShake
import com.shanhai.tribe.ui.component.uiGrayFilter
import com.shanhai.tribe.ui.component.uiTextStyle
import com.shanhai.tribe.ui.theme.C
import com.shanhai.tribe.ui.theme.beastChar
import com.shanhai.tribe.ui.theme.beastColor

@Composable
fun BeastScreen(store: GameStore) {
    store.frame
    val s = store.state
    var selectedType by remember {
        mutableStateOf(
            BeastType.entries.firstOrNull { GameConfig.isBeastUnlocked(s, it) } ?: BeastType.NINE_TAIL_FOX
        )
    }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        // 标题栏
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("异兽养成", style = uiTextStyle(22.sp, C.GOLD, true))
            Spacer(Modifier.weight(1f))
            Text("灵露 ${s.resources.dew}", style = uiTextStyle(16.sp, C.DEW, true))
            Text(
                "　训练队列 ${s.trainingQueue.size}/${GameConfig.trainingQueueCap(s)}",
                color = C.TEXT_DIM, fontSize = 12.sp
            )
        }
        // 训练队列（进度条 + 倒计时 + 加速）
        if (s.trainingQueue.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                s.trainingQueue.forEachIndexed { i, t ->
                    val leftMs = (t.finishAt - System.currentTimeMillis()).coerceAtLeast(0)
                    val pct = if (t.durationMs > 0) (1f - leftMs.toFloat() / t.durationMs).coerceIn(0f, 1f) else 0f
                    val cfg = GameConfig.beastConfig(t.type)
                    val bmp = ArtAssets.beast(LocalContext.current, cfg.art)
                    UiCard(Modifier.width(100.dp), paddingH = 12.dp, paddingV = 10.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (bmp != null) {
                                Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(24.dp))
                            } else {
                                Box(Modifier.size(24.dp).background(beastColor(t.type), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                    Text(beastChar(t.type), color = Color.White, fontSize = 11.sp)
                                }
                            }
                            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                                Text(cfg.name, color = C.TEXT, fontSize = 11.sp, maxLines = 1)
                                Text("${leftMs / 1000}s", color = C.GOLD, fontSize = 10.sp)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        UiBar(pct, UiBarKind.PROGRESS, Modifier.fillMaxWidth(), height = 10.dp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "加速 玉${EconomyEngine.accelerateCost(leftMs).jade}",
                            color = C.DEW, fontSize = 10.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { store.accelerateTrain(i) }
                                .padding(vertical = 2.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            // 左：异兽列表（ui_card 网格列）
            Column(
                Modifier.width(132.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (type in BeastType.entries) {
                    BeastMiniCard(store, type, selectedType == type) { selectedType = type }
                }
            }
            Spacer(Modifier.width(10.dp))
            // 右：详情面板
            BeastDetailPanel(store, selectedType, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        NavBar(store, Modifier.fillMaxWidth())
    }
}

@Composable
private fun BeastMiniCard(store: GameStore, type: BeastType, selected: Boolean, onClick: () -> Unit) {
    // 订阅帧计数：数量/等级随训练完成等状态变更而刷新
    store.frame
    val s = store.state
    val cfg = GameConfig.beastConfig(type)
    val bs = s.beast(type)
    val unlocked = GameConfig.isBeastUnlocked(s, type)
    val img = ArtAssets.beast(LocalContext.current, cfg.art)
    UiCard(
        Modifier.width(120.dp)
            .then(if (selected) Modifier.border(2.dp, C.GOLD, RoundedCornerShape(12.dp)) else Modifier)
            .clickable { onClick() },
        paddingH = 12.dp, paddingV = 10.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                if (img != null) {
                    Image(
                        bitmap = img, contentDescription = null, modifier = Modifier.size(34.dp),
                        colorFilter = if (unlocked) null else uiGrayFilter,
                        alpha = if (unlocked) 1f else 0.6f
                    )
                } else {
                    Box(Modifier.size(34.dp).background(beastColor(type), RoundedCornerShape(17.dp)), contentAlignment = Alignment.Center) {
                        Text(beastChar(type), color = Color.White, fontSize = 15.sp)
                    }
                }
            }
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Text(cfg.name, style = uiTextStyle(14.sp, if (unlocked) C.TEXT else C.TEXT_DIM, true), maxLines = 1)
                Text("Lv.${bs.level}", color = C.GOLD, fontSize = 11.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StarIcons(bs.stars, size = 9.dp)
                    Text(" ×${bs.count}", color = C.TEXT_DIM, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun BeastDetailPanel(store: GameStore, type: BeastType, mod: Modifier = Modifier) {
    // 订阅帧计数：升级进度条/倒计时/加速按钮需逐帧刷新
    store.frame
    val s = store.state
    val cfg = GameConfig.beastConfig(type)
    val bs = s.beast(type)
    val unlocked = GameConfig.isBeastUnlocked(s, type)
    val shake = rememberShake()
    UiPanel(mod.fillMaxHeight(), paddingH = 20.dp, paddingV = 16.dp) {
        Row {
            // 大图
            Box(Modifier.size(110.dp), contentAlignment = Alignment.Center) {
                val img = ArtAssets.beast(LocalContext.current, cfg.art)
                if (img != null) {
                    Image(
                        bitmap = img, contentDescription = null, modifier = Modifier.size(100.dp),
                        colorFilter = if (unlocked) null else uiGrayFilter,
                        alpha = if (unlocked) 1f else 0.6f
                    )
                } else {
                    Box(Modifier.size(100.dp).background(beastColor(type), RoundedCornerShape(50.dp)), contentAlignment = Alignment.Center) {
                        Text(beastChar(type), color = Color.White, fontSize = 34.sp)
                    }
                }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(cfg.name, style = uiTextStyle(22.sp, C.GOLD, true))
                Text(
                    "Lv.${bs.level}/${cfg.maxLevel}  ★${bs.stars}/${cfg.maxStars}  库存 ${bs.count}",
                    color = C.TEXT, fontSize = 13.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "生命 ${cfg.hp(bs.level, bs.stars).toInt()}　攻击 ${cfg.atk(bs.level, bs.stars).toInt()}",
                    color = C.TEXT, fontSize = 12.sp
                )
                Text(
                    "攻速 ${cfg.atkInterval}s　移速 ${cfg.moveSpeed.toInt()}　射程 ${cfg.range.toInt()}",
                    color = C.TEXT_DIM, fontSize = 11.sp
                )
                Text("【${cfg.skillName}】${cfg.skillDesc}", color = C.TEXT_DIM, fontSize = 11.sp)
                if (!unlocked) {
                    Text("需异兽巢 Lv.${cfg.unlockNestLevel} 解锁训练", color = C.RED, fontSize = 11.sp)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (bs.upgradeStartAt > 0) {
            // 升级中：进度条 + 倒计时，主按钮变「加速」
            val now = System.currentTimeMillis()
            val leftMs = (bs.upgradeDurationMs - (now - bs.upgradeStartAt)).coerceAtLeast(0)
            val pct = ((now - bs.upgradeStartAt).toFloat() / bs.upgradeDurationMs).coerceIn(0f, 1f)
            Text("升级中… 剩余 ${leftMs / 1000}s", color = C.GOLD, fontSize = 13.sp)
            UiBar(pct, UiBarKind.PROGRESS, Modifier.fillMaxWidth(), height = 16.dp)
            Spacer(Modifier.height(8.dp))
            val acc = EconomyEngine.accelerateCost(leftMs)
            UiButton(
                "加速 玉${acc.jade}", UiBtnStyle.PRIMARY,
                enabled = s.resources.canAfford(acc),
                onClick = { store.accelerateBeast(type) },
                width = 180.dp, height = 48.dp, fontSize = 15.sp
            )
        } else {
            val upCost = GameConfig.beastUpgradeCost(bs.level)
            val affordable = s.resources.canAfford(upCost)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                // 主按钮：升级（不足时抖动 + 朱红提示）
                Box(Modifier.graphicsLayer { translationX = shake.first }) {
                    UiButton(
                        if (bs.level >= cfg.maxLevel) "已满级" else "升级",
                        UiBtnStyle.PRIMARY,
                        enabled = bs.level < cfg.maxLevel,
                        onClick = {
                            if (affordable) store.upgradeBeast(type)
                            else {
                                shake.second()
                                store.showToast("资源不足：还差${gapStr(s.resources, upCost)}")
                            }
                        },
                        width = 130.dp, height = 48.dp, fontSize = 15.sp
                    )
                }
                // 次按钮：训练 / 进化 / 上阵
                UiButton(
                    "训练 露${cfg.trainDew}",
                    UiBtnStyle.SECONDARY,
                    enabled = EconomyEngine.canTrain(s, type),
                    onClick = { store.train(type) },
                    width = 130.dp, height = 48.dp, fontSize = 13.sp
                )
                val canEvo = EconomyEngine.canEvolve(s, type)
                val evoCost = GameConfig.evolutionCost(bs.stars)
                UiButton(
                    if (bs.level >= cfg.maxLevel && bs.stars < cfg.maxStars) "进化 玉${evoCost.jade}" else "进化(满级解锁)",
                    UiBtnStyle.SECONDARY,
                    enabled = canEvo,
                    onClick = { store.evolve(type) },
                    width = 150.dp, height = 48.dp, fontSize = 13.sp
                )
                UiButton(
                    "上阵", UiBtnStyle.SECONDARY,
                    enabled = unlocked,
                    onClick = { store.goto(Screen.FORMATION) },
                    width = 100.dp, height = 48.dp, fontSize = 15.sp
                )
            }
            Spacer(Modifier.height(6.dp))
            CostRow(upCost, affordable)
        }
    }
}
