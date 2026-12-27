package com.shanhai.tribe.ui.base

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.config.TestMode
import com.shanhai.tribe.core.engine.EconomyEngine
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.component.CostRow
import com.shanhai.tribe.ui.component.StarIcons
import com.shanhai.tribe.ui.component.UiBar
import com.shanhai.tribe.ui.component.UiBarKind
import com.shanhai.tribe.ui.component.UiBtnStyle
import com.shanhai.tribe.ui.component.UiButton
import com.shanhai.tribe.ui.component.UiCard
import com.shanhai.tribe.ui.component.gapStr
import com.shanhai.tribe.ui.component.uiGrayFilter
import com.shanhai.tribe.ui.component.uiTextStyle
import com.shanhai.tribe.ui.theme.C
import com.shanhai.tribe.ui.theme.beastChar
import com.shanhai.tribe.ui.theme.beastColor

/**
 * 异兽建筑详情页（套 [BuildingDetailScaffold] 统一模版，2026-12-27 手绘图）：
 * 异兽巢=训练队列行 + 8 格异兽卡网格；升灵台=顶部升级任务条 + 8 格异兽卡
 * （带费用）+ 右侧升级前后数值预览大卡；兽营=容量条 + 8 格异兽卡网格。
 * 点卡选中，功能区底部为选中异兽的操作行。
 */
@Composable
fun BeastBuildingPanel(store: GameStore, b: BuildingState, onClose: () -> Unit) {
    store.frame
    val s = store.state
    var selected by remember(b.uid) {
        mutableStateOf(
            BeastType.entries.firstOrNull { GameConfig.isBeastUnlocked(s, it) } ?: BeastType.NINE_TAIL_FOX
        )
    }
    // 批量训练待选清单（长按异兽卡加入，点清单芯片移除一只）
    var pending by remember(b.uid) { mutableStateOf<Map<BeastType, Int>>(emptyMap()) }
    BuildingDetailScaffold(store, b, onClose) {
        when (b.type) {
            BuildingType.BEAST_NEST -> {
                TrainingQueueRow(store)
                Spacer(Modifier.height(ds(6f)))
                BeastCardGrid(store, selected, showCost = false, pending = pending,
                    onSelect = { selected = it },
                    onLongPress = { type ->
                        selected = type
                        pending = pending + (type to (pending[type] ?: 0) + 1)
                    })
                Spacer(Modifier.height(ds(6f)))
                NestActionRow(store, selected, pending,
                    onRemoveOne = { type ->
                        val n = (pending[type] ?: 0) - 1
                        pending = if (n <= 0) pending - type else pending + (type to n)
                    },
                    onClear = { pending = emptyMap() },
                    onTrainBatch = {
                        val list = pending.flatMap { (type, n) -> List(n) { type } }
                        if (store.trainBatch(list)) pending = emptyMap()
                    })
            }
            BuildingType.ALTAR -> {
                AltarTaskBar(store, selected)
                Spacer(Modifier.height(ds(6f)))
                Row(Modifier.weight(1f)) {
                    Column(Modifier.weight(1.55f)) {
                        BeastCardGrid(store, selected, showCost = true, onSelect = { selected = it })
                    }
                    Spacer(Modifier.width(ds(10f)))
                    AltarPreviewCard(store, selected, Modifier.weight(1f).fillMaxHeight())
                }
                Spacer(Modifier.height(ds(6f)))
                AltarActionRow(store, selected)
            }
            else -> { // BEAST_CAMP
                val cap = GameConfig.campCapacity(s).coerceAtLeast(1)
                Text(
                    "存放 ${GameConfig.campBeastTotal(s)}/${GameConfig.campCapacity(s)} 只 · 进攻部署与防守守卫都从兽营调用",
                    color = C.TEXT_DIM, fontSize = fs(12f)
                )
                Spacer(Modifier.height(ds(4f)))
                UiBar(
                    (GameConfig.campBeastTotal(s).toFloat() / cap).coerceIn(0f, 1f),
                    UiBarKind.PROGRESS, Modifier.fillMaxWidth(), height = ds(12f)
                )
                Spacer(Modifier.height(ds(6f)))
                BeastCardGrid(store, selected, showCost = false, onSelect = { selected = it })
                Spacer(Modifier.height(ds(6f)))
                SelectedBeastLine(store, selected)
            }
        }
    }
}

/** 异兽巢：训练队列行（队列格 + 剩余时间 + 加速） */
@Composable
private fun TrainingQueueRow(store: GameStore) {
    store.frame
    val s = store.state
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("训练队列 ${s.trainingQueue.size}/${GameConfig.trainingQueueCap(s)}：",
            color = C.TEXT, fontSize = fs(13f))
        if (s.trainingQueue.isEmpty()) {
            Text("空闲 · 兽营 ${GameConfig.campBeastTotal(s)}/${GameConfig.campCapacity(s)}",
                color = C.TEXT_DIM, fontSize = fs(12f))
        }
        s.trainingQueue.forEachIndexed { i, t ->
            val leftMs = (t.finishAt - System.currentTimeMillis()).coerceAtLeast(0)
            Box(Modifier.padding(start = ds(6f)).background(C.PANEL, RoundedCornerShape(ds(8f)))
                .padding(horizontal = ds(8f), vertical = ds(4f))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${GameConfig.beastConfig(t.type).name} ${leftMs / 1000}s",
                        color = C.GOLD, fontSize = fs(12f))
                    Text(" 加速玉${EconomyEngine.accelerateCost(leftMs).jade}",
                        color = C.DEW, fontSize = fs(12f),
                        modifier = Modifier.clickable { store.accelerateTrain(i) }.padding(ds(4f)))
                }
            }
        }
    }
}

/** 8 格异兽卡网格（4 列 × 2 行），点卡选中 */
@Composable
private fun BeastCardGrid(
    store: GameStore, selected: BeastType, showCost: Boolean,
    pending: Map<BeastType, Int> = emptyMap(),
    onSelect: (BeastType) -> Unit,
    onLongPress: ((BeastType) -> Unit)? = null
) {
    store.frame
    Column(
        Modifier.height(ds(104f)),
        verticalArrangement = Arrangement.spacedBy(ds(6f))
    ) {
        BeastType.entries.chunked(4).forEach { rowTypes ->
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(ds(6f))) {
                rowTypes.forEach { type ->
                    BeastCard(store, type, selected == type, showCost, Modifier.weight(1f).fillMaxHeight(),
                        pendingCount = pending[type] ?: 0,
                        onClick = { onSelect(type) },
                        onLongClick = onLongPress?.let { lp -> { lp(type) } })
                }
                repeat(4 - rowTypes.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BeastCard(
    store: GameStore, type: BeastType, selected: Boolean, showCost: Boolean,
    modifier: Modifier, pendingCount: Int = 0,
    onClick: () -> Unit, onLongClick: (() -> Unit)? = null
) {
    store.frame
    val s = store.state
    val cfg = GameConfig.beastConfig(type)
    val bs = s.beast(type)
    val unlocked = GameConfig.isBeastUnlocked(s, type)
    val img = ArtAssets.beast(LocalContext.current, cfg.art)
    // 异兽卡用紧凑圆角卡（不用 UiCard 九宫格大框，避免撑爆模版高度）
    Box(
        modifier
            .background(C.PANEL, RoundedCornerShape(ds(12f)))
            .border(if (selected) ds(2f) else ds(1f), if (selected) C.GOLD else C.TEXT_DIM, RoundedCornerShape(ds(12f)))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = ds(4f), vertical = ds(5f))
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.size(ds(30f)), contentAlignment = Alignment.Center) {
                if (img != null) {
                    Image(bitmap = img, contentDescription = null, modifier = Modifier.size(ds(28f)),
                        colorFilter = if (unlocked) null else uiGrayFilter,
                        alpha = if (unlocked) 1f else 0.6f)
                } else {
                    Box(Modifier.size(ds(28f)).background(beastColor(type), RoundedCornerShape(ds(14f))),
                        contentAlignment = Alignment.Center
                    ) { Text(beastChar(type), color = Color.White, fontSize = fs(13f)) }
                }
            }
            Column(Modifier.padding(start = ds(4f))) {
            Text(cfg.name, style = uiTextStyle(fs(12f), if (unlocked) C.TEXT else C.TEXT_DIM, true), maxLines = 1)
            Text("Lv.${bs.level} · ×${bs.count}", color = C.GOLD, fontSize = fs(11f), maxLines = 1)
            StarIcons(bs.stars, size = ds(8f))
            if (showCost) {
                val cost = GameConfig.beastUpgradeCost(bs.level)
                Text(if (bs.level >= cfg.maxLevel) "已满级" else "费用 露${cost.dew} 木${cost.wood}",
                    color = C.DEW, fontSize = fs(11f), maxLines = 1)
            } else if (!unlocked) {
                Text("巢Lv.${cfg.unlockNestLevel}解锁", color = C.RED, fontSize = fs(11f), maxLines = 1)
            }
            }
        }
        // 待训角标悬浮右上角，不挤压卡片内容行
        if (pendingCount > 0) Text(
            "待训×$pendingCount", color = C.GOLD,
            style = uiTextStyle(fs(11f), C.GOLD, true), maxLines = 1,
            modifier = Modifier.align(Alignment.TopEnd)
                .background(C.PANEL, RoundedCornerShape(ds(6f)))
                .padding(horizontal = ds(4f), vertical = ds(1f))
        )
    }
}

/** 选中异兽信息行 */
@Composable
private fun SelectedBeastLine(store: GameStore, type: BeastType) {
    store.frame
    val s = store.state
    val cfg = GameConfig.beastConfig(type)
    val bs = s.beast(type)
    Text(
        "${cfg.name} Lv.${bs.level}/${cfg.maxLevel} ★${bs.stars}/${cfg.maxStars} · 营中 ${bs.count} 只 · " +
            "生命 ${cfg.hp(bs.level, bs.stars).toInt()} 攻击 ${cfg.atk(bs.level, bs.stars).toInt()} · " +
            "【${cfg.skillName}】${cfg.skillDesc}",
        color = C.TEXT_DIM, fontSize = fs(12f)
    )
}

/** 异兽巢操作行：长按异兽卡批量加入待选清单，点「训练」整批入队扣费 */
@Composable
private fun NestActionRow(
    store: GameStore, type: BeastType, pending: Map<BeastType, Int>,
    onRemoveOne: (BeastType) -> Unit, onClear: () -> Unit, onTrainBatch: () -> Unit
) {
    store.frame
    val s = store.state
    val list = pending.flatMap { (t, n) -> List(n) { t } }
    val totalDew = list.sumOf { GameConfig.beastConfig(it).trainDew }
    val totalSec = list.sumOf { GameConfig.beastConfig(it).trainSec }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (list.isEmpty()) {
                Text("长按异兽卡批量加入队列，再点训练（点选看详情）",
                    color = C.TEXT_DIM, fontSize = fs(12f), maxLines = 1)
                SelectedBeastLine(store, type)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(ds(6f))) {
                    pending.forEach { (t, n) ->
                        Box(Modifier.background(C.PANEL, RoundedCornerShape(ds(8f)))
                            .border(ds(1f), C.GOLD, RoundedCornerShape(ds(8f)))
                            .clickable { onRemoveOne(t) }
                            .padding(horizontal = ds(8f), vertical = ds(3f))) {
                            Text("${GameConfig.beastConfig(t).name}×$n ✕",
                                color = C.GOLD, fontSize = fs(12f), maxLines = 1)
                        }
                    }
                }
                Text("待训 ${list.size} 只 · 总费用 露$totalDew · 总时长 ${totalSec}s" +
                    if (EconomyEngine.canTrainBatch(s, list)) "" else "（容量/队列/灵露不足，整批无法入队）",
                    color = if (EconomyEngine.canTrainBatch(s, list)) C.TEXT_DIM else C.RED,
                    fontSize = fs(12f), maxLines = 1)
            }
        }
        if (list.isNotEmpty()) {
            UiButton("清空", UiBtnStyle.SECONDARY, onClick = onClear,
                width = ds(76f), height = ds(46f), exactHeight = true, fontSize = fs(14f))
            Spacer(Modifier.width(ds(8f)))
        }
        UiButton(
            if (list.isEmpty()) "训练" else "训练 ×${list.size}",
            UiBtnStyle.PRIMARY,
            enabled = list.isNotEmpty() && EconomyEngine.canTrainBatch(s, list),
            onClick = onTrainBatch,
            width = ds(150f), height = ds(46f), exactHeight = true, fontSize = fs(15f)
        )
    }
}

/** 升灵台顶部任务条：暂无升级任务 / 升级中进度 */
@Composable
private fun AltarTaskBar(store: GameStore, type: BeastType) {
    store.frame
    val bs = store.state.beast(type)
    val cfg = GameConfig.beastConfig(type)
    if (bs.upgradeStartAt > 0) {
        val now = System.currentTimeMillis()
        val leftMs = (bs.upgradeDurationMs - (now - bs.upgradeStartAt)).coerceAtLeast(0)
        val pct = ((now - bs.upgradeStartAt).toFloat() / bs.upgradeDurationMs).coerceIn(0f, 1f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${cfg.name} 升级中… 剩余 ${leftMs / 1000}s", color = C.GOLD, fontSize = fs(13f))
            Spacer(Modifier.width(ds(10f)))
            UiBar(pct, UiBarKind.PROGRESS, Modifier.weight(1f), height = ds(14f))
            Spacer(Modifier.width(ds(10f)))
            UiButton(
                "加速 玉${EconomyEngine.accelerateCost(leftMs).jade}", UiBtnStyle.PRIMARY,
                onClick = { store.accelerateBeast(type) },
                width = ds(140f), height = ds(38f), exactHeight = true, fontSize = fs(13f)
            )
        }
    } else {
        Box(
            Modifier.fillMaxWidth().background(Color(0xFFF2C94C), RoundedCornerShape(ds(10f)))
                .padding(horizontal = ds(14f), vertical = ds(7f))
        ) {
            Text("暂无升级任务", style = uiTextStyle(fs(14f), Color(0xFF5A4310), true),
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** 升灵台右侧大卡：升级前后数值预览 */
@Composable
private fun AltarPreviewCard(store: GameStore, type: BeastType, modifier: Modifier) {
    store.frame
    val s = store.state
    val cfg = GameConfig.beastConfig(type)
    val bs = s.beast(type)
    val img = ArtAssets.beast(LocalContext.current, cfg.art)
    Box(
        modifier.background(C.PANEL, RoundedCornerShape(ds(14f)))
            .border(ds(1f), C.GOLD, RoundedCornerShape(ds(14f)))
            .padding(horizontal = ds(10f), vertical = ds(4f))
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.size(ds(22f)), contentAlignment = Alignment.Center) {
                if (img != null) Image(bitmap = img, contentDescription = null, modifier = Modifier.size(ds(20f)))
                else Box(Modifier.size(ds(20f)).background(beastColor(type), RoundedCornerShape(ds(10f))),
                    contentAlignment = Alignment.Center
                ) { Text(beastChar(type), color = Color.White, fontSize = fs(18f)) }
            }
            Text("${cfg.name} Lv.${bs.level} ★${bs.stars}", style = uiTextStyle(fs(14f), C.GOLD, true), maxLines = 1)
            Spacer(Modifier.height(ds(2f)))
            if (bs.level < cfg.maxLevel) {
                Text("生命 ${cfg.hp(bs.level, bs.stars).toInt()}→${cfg.hp(bs.level + 1, bs.stars).toInt()}　攻击 ${cfg.atk(bs.level, bs.stars).toInt()}→${cfg.atk(bs.level + 1, bs.stars).toInt()}",
                    color = C.TEXT, fontSize = fs(12f), maxLines = 1)
            } else {
                Text("已满级　生命 ${cfg.hp(bs.level, bs.stars).toInt()}　攻击 ${cfg.atk(bs.level, bs.stars).toInt()}",
                    color = C.TEXT, fontSize = fs(12f), maxLines = 1)
            }
        }
    }
}

/** 升灵台操作行：升级 / 进化 */
@Composable
private fun AltarActionRow(store: GameStore, type: BeastType) {
    store.frame
    val s = store.state
    val cfg = GameConfig.beastConfig(type)
    val bs = s.beast(type)
    if (bs.upgradeStartAt > 0) return
    val upCost = GameConfig.beastUpgradeCost(bs.level)
    val affordable = TestMode.canAfford(s, upCost)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("升级费用", color = C.TEXT_DIM, fontSize = fs(11f))
            CostRow(upCost, affordable, iconSize = ds(14f), textSize = fs(12f))
        }
        UiButton(
            if (bs.level >= cfg.maxLevel) "已满级" else "升级异兽",
            UiBtnStyle.PRIMARY,
            enabled = bs.level < cfg.maxLevel,
            onClick = {
                if (affordable) store.upgradeBeast(type)
                else store.showToast("资源不足：还差${gapStr(s.resources, upCost)}")
            },
            width = ds(140f), height = ds(46f), exactHeight = true, fontSize = fs(15f)
        )
        Spacer(Modifier.width(ds(10f)))
        val evoCost = GameConfig.evolutionCost(bs.stars)
        UiButton(
            if (bs.level >= cfg.maxLevel && bs.stars < cfg.maxStars) "进化 玉${evoCost.jade}" else "进化(满级解锁)",
            UiBtnStyle.SECONDARY,
            enabled = EconomyEngine.canEvolve(s, type),
            onClick = { store.evolve(type) },
            width = ds(160f), height = ds(46f), exactHeight = true, fontSize = fs(13f)
        )
    }
}
