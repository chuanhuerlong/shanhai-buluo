package com.shanhai.tribe.ui.base

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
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
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.component.CostRow
import com.shanhai.tribe.ui.component.StarIcons
import com.shanhai.tribe.ui.component.UiBar
import com.shanhai.tribe.ui.component.UiBarKind
import com.shanhai.tribe.ui.component.UiBtnStyle
import com.shanhai.tribe.ui.component.UiButton
import com.shanhai.tribe.ui.component.costStr
import com.shanhai.tribe.ui.component.gapStr
import com.shanhai.tribe.ui.component.uiGrayFilter
import com.shanhai.tribe.ui.component.uiTextStyle
import com.shanhai.tribe.ui.theme.C
import com.shanhai.tribe.ui.theme.beastChar
import com.shanhai.tribe.ui.theme.beastColor
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 异兽建筑详情页（套 [BuildingDetailScaffold] 统一模版）：
 * 异兽巢=训练队列行（只显示队首倒计时）+ 10 格异兽卡网格（5 列 × 2 行，长按持续加选）
 * + 待选芯片 FlowRow + 训练/加速队首按钮列；
 * 升灵台=顶部升级/进化任务条 + 10 格异兽卡（带费用）+ 数值预览条（含护甲）；
 * 兽营=人口容量条 + 只显示已训练好（count>0）的异兽卡，空营显示空状态文案。
 * 点卡选中，功能区底部为选中异兽的操作行。
 */
@Composable
fun BeastBuildingPanel(store: GameStore, b: BuildingState, onClose: () -> Unit, onUpgradeRequest: (Int) -> Unit) {
    store.frame
    val s = store.state
    var selected by remember(b.uid) {
        mutableStateOf(
            BeastType.entries.firstOrNull { GameConfig.isBeastUnlocked(s, it) } ?: BeastType.NINE_TAIL_FOX
        )
    }
    // 批量训练待选清单（长按异兽卡持续加入，点清单芯片移除一只）
    var pending by remember(b.uid) { mutableStateOf<Map<BeastType, Int>>(emptyMap()) }

    /**
     * 待选清单加一只（人口口径校验）：队列人口 / 兽营容量人口 / 灵露 / 麒麟限带
     * 任一不足即拒绝并提示，返回 false 让长按连加停下。
     */
    fun tryAddPending(type: BeastType): Boolean {
        val cfg = GameConfig.beastConfig(type)
        val pendingPop = pending.entries.sumOf { (t, n) -> GameConfig.beastConfig(t).housingSpace * n }
        val pendingDew = pending.entries.sumOf { (t, n) -> GameConfig.beastConfig(t).trainDew * n }
        val queuePop = GameConfig.trainingQueuePopulation(s)
        val reason = when {
            !GameConfig.isBeastUnlocked(s, type) ->
                "${cfg.name}未解锁（异兽巢 Lv.${cfg.unlockNestLevel} 解锁）"
            s.beast(type).upgradeStartAt != 0L -> "${cfg.name}正在升灵台升级/进化中，暂不能训练"
            type == BeastType.QILIN &&
                s.beast(type).count + s.trainingQueue.count { it.type == type } +
                (pending[type] ?: 0) + 1 > GameConfig.maxQilin(s) ->
                "麒麟限带 ${GameConfig.maxQilin(s)} 只（营中+队列+待选已满）"
            queuePop + pendingPop + cfg.housingSpace > GameConfig.trainingQueueCap(s) ->
                "训练队列人口已满（${queuePop + pendingPop}/${GameConfig.trainingQueueCap(s)}），升级异兽巢扩容"
            GameConfig.campBeastTotal(s) + queuePop + pendingPop + cfg.housingSpace >
                GameConfig.campCapacity(s) ->
                "兽营容量人口不足（${GameConfig.campBeastTotal(s) + queuePop + pendingPop}/${GameConfig.campCapacity(s)}），升级兽营扩容"
            !TestMode.enabled && pendingDew + cfg.trainDew > s.resources.dew ->
                "灵露不足（待选需露${pendingDew + cfg.trainDew}，现有露${s.resources.dew}）"
            else -> null
        }
        if (reason != null) {
            store.showToast(reason)
            return false
        }
        selected = type
        pending = pending + (type to (pending[type] ?: 0) + 1)
        return true
    }

    // fix10：按当前状态申报功能区设计高（设计 dp，与下方各控件尺寸一一对应）：
    // 网格 118（行高 56×2 + 间隔 6）；间隔 5
    val contentDesignHeight = when (b.type) {
        BuildingType.BEAST_NEST -> {
            // 队列行 23 + 排队明细 2 行 28（无排队时 0）
            val queueH = 23f + if (s.trainingQueue.size > 1) 28f else 0f
            // 操作行：按钮列 44+5+38=87；左侧待选芯片按每行 3 个保守估行数
            // （芯片高 21、行距 4）+ 间隔 4 + 汇总/清空行 32；无待选时提示+选中行约 62
            val leftH = if (pending.isEmpty()) 62f else {
                val rows = (pending.size + 2) / 3
                rows * 21f + (rows - 1) * 4f + 4f + 32f
            }
            queueH + 5f + 118f + 5f + maxOf(87f, leftH)
        }
        // 任务条 30（忙碌 38）+ 网格 118 + 预览条 44 + 操作行 44
        BuildingType.ALTAR ->
            (if (EconomyEngine.altarBusyBeast(s) != null) 38f else 30f) +
                5f + 118f + 5f + 44f + 5f + 44f
        else -> 118f // 兽营缩略图网格 / 空状态
    }
    BuildingDetailScaffold(store, b, onClose, onUpgradeRequest, contentDesignHeightDp = contentDesignHeight) {
        when (b.type) {
            BuildingType.BEAST_NEST -> {
                TrainingQueueRow(store)
                Spacer(Modifier.height(ds(5f)))
                BeastCardGrid(store, BeastType.entries, selected, showCost = false, pending = pending,
                    onSelect = { selected = it },
                    onHoldAdd = { tryAddPending(it) })
                Spacer(Modifier.height(ds(5f)))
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
                Spacer(Modifier.height(ds(5f)))
                BeastCardGrid(store, BeastType.entries, selected, showCost = true,
                    onSelect = { selected = it })
                Spacer(Modifier.height(ds(5f)))
                AltarPreviewStrip(store, selected)
                Spacer(Modifier.height(ds(5f)))
                AltarActionRow(store, selected)
            }
            else -> { // BEAST_CAMP（fix9）：只展示已训练异兽的缩略图和对应数量，不带其他简介
                val owned = BeastType.entries.filter { s.beast(it).count > 0 }
                if (owned.isEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().height(ds(118f))
                            .background(C.PANEL, RoundedCornerShape(ds(12f))),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "兽营空空如也——去异兽巢长按异兽卡批量训练吧",
                            color = C.TEXT_DIM, fontSize = fs(13f), lineHeight = fs(15f), textAlign = TextAlign.Center
                        )
                    }
                } else {
                    CampThumbGrid(store, owned)
                }
            }
        }
    }
}

/** 兽营缩略图网格（fix9）：每格只有异兽缩略图 + 数量，无名称/等级/简介 */
@Composable
private fun CampThumbGrid(store: GameStore, owned: List<BeastType>) {
    store.frame
    val s = store.state
    Column(Modifier.height(ds(118f)), verticalArrangement = Arrangement.spacedBy(ds(6f))) {
        val rows = owned.chunked(5)
        rows.forEach { rowTypes ->
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(ds(6f))) {
                rowTypes.forEach { type ->
                    val cfg = GameConfig.beastConfig(type)
                    val img = ArtAssets.beast(LocalContext.current, cfg.art)
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .background(C.PANEL, RoundedCornerShape(ds(12f)))
                            .border(ds(1f), C.TEXT_DIM, RoundedCornerShape(ds(12f))),
                        contentAlignment = Alignment.Center
                    ) {
                        if (img != null) {
                            Image(bitmap = img, contentDescription = cfg.name,
                                modifier = Modifier.size(ds(44f)))
                        } else {
                            Box(Modifier.size(ds(40f)).background(beastColor(type), RoundedCornerShape(ds(20f))),
                                contentAlignment = Alignment.Center
                            ) { Text(beastChar(type), color = Color.White, fontSize = fs(16f)) }
                        }
                        Text(
                            "×${s.beast(type).count}", color = C.GOLD,
                            style = uiTextStyle(fs(13f), C.GOLD, true), maxLines = 1,
                            modifier = Modifier.align(Alignment.BottomEnd)
                                .background(C.PANEL, RoundedCornerShape(ds(6f)))
                                .padding(horizontal = ds(4f), vertical = ds(1f))
                        )
                    }
                }
                repeat(5 - rowTypes.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        repeat(2 - rows.size) { Spacer(Modifier.weight(1f)) }
    }
}

/**
 * 异兽巢训练队列行：训练依次进行，只显示队首（正在训练那只）的倒计时；
 * 其余只显示排队种类/只数，不显示各自倒计时。加速按钮在操作行（训练按钮正下方）。
 */
@Composable
private fun TrainingQueueRow(store: GameStore) {
    store.frame
    val s = store.state
    val queue = s.trainingQueue
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "训练队列 人口${GameConfig.trainingQueuePopulation(s)}/${GameConfig.trainingQueueCap(s)}：",
                color = C.TEXT, fontSize = fs(13f), lineHeight = fs(15f), maxLines = 1
            )
            if (queue.isEmpty()) {
                Text(
                    "空闲 · 兽营人口 ${GameConfig.campBeastTotal(s)}/${GameConfig.campCapacity(s)}" +
                        "（${GameConfig.campBeastCount(s)} 只）",
                    color = C.TEXT_DIM, fontSize = fs(12f), lineHeight = fs(14f), maxLines = 1
                )
            } else {
                val head = queue.first()
                val leftMs = (head.finishAt - System.currentTimeMillis()).coerceAtLeast(0)
                Box(
                    Modifier.padding(start = ds(6f)).background(C.PANEL, RoundedCornerShape(ds(8f)))
                        .padding(horizontal = ds(8f), vertical = ds(4f))
                ) {
                    Text(
                        "${GameConfig.beastConfig(head.type).name} 训练中 ${fmtSec(leftMs / 1000)}",
                        color = C.GOLD, fontSize = fs(12f), lineHeight = fs(14f), maxLines = 1
                    )
                }
                val rest = queue.drop(1)
                if (rest.isNotEmpty()) {
                    Text(
                        "　排队 ${rest.size} 只",
                        color = C.TEXT_DIM, fontSize = fs(12f), lineHeight = fs(14f), maxLines = 1
                    )
                }
            }
        }
        val rest = queue.drop(1)
        if (rest.isNotEmpty()) {
            val grouped = rest.groupingBy { it.type }.eachCount()
                .entries.sortedBy { it.key.ordinal }
                .joinToString(" · ") { (t, n) -> "${GameConfig.beastConfig(t).name}×$n" }
            Text("排队中：$grouped", color = C.TEXT_DIM, fontSize = fs(11f), lineHeight = fs(13f), maxLines = 2)
        }
    }
}

/** 秒数文案：≥60 秒显示「X分Y秒」 */
private fun fmtSec(sec: Long): String =
    if (sec >= 60) "${sec / 60}分${sec % 60}秒" else "${sec}秒"

/** 异兽卡网格（5 列 × 2 行，10 只完整显示不滚动），点卡选中；异兽巢长按持续加选 */
@Composable
private fun BeastCardGrid(
    store: GameStore, types: List<BeastType>, selected: BeastType, showCost: Boolean,
    pending: Map<BeastType, Int> = emptyMap(),
    onSelect: (BeastType) -> Unit,
    onHoldAdd: ((BeastType) -> Boolean)? = null
) {
    store.frame
    Column(
        Modifier.height(ds(118f)),
        verticalArrangement = Arrangement.spacedBy(ds(6f))
    ) {
        val rows = types.chunked(5)
        rows.forEach { rowTypes ->
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(ds(6f))) {
                rowTypes.forEach { type ->
                    BeastCard(store, type, selected == type, showCost, Modifier.weight(1f).fillMaxHeight(),
                        pendingCount = pending[type] ?: 0,
                        onClick = { onSelect(type) },
                        onHoldAdd = onHoldAdd?.let { add -> { add(type) } })
                }
                repeat(5 - rowTypes.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        // 不足两行时补空行，保持卡片高度与满格一致
        repeat(2 - rows.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun BeastCard(
    store: GameStore, type: BeastType, selected: Boolean, showCost: Boolean,
    modifier: Modifier, pendingCount: Int = 0,
    onClick: () -> Unit, onHoldAdd: (() -> Boolean)? = null
) {
    store.frame
    val s = store.state
    val cfg = GameConfig.beastConfig(type)
    val bs = s.beast(type)
    val unlocked = GameConfig.isBeastUnlocked(s, type)
    val img = ArtAssets.beast(LocalContext.current, cfg.art)
    // 手势回调随重组刷新（长按连加要读到最新待选清单），手势块本身不重启
    val currentClick by rememberUpdatedState(onClick)
    val currentHoldAdd by rememberUpdatedState(onHoldAdd)
    // 异兽卡用紧凑圆角卡（不用 UiCard 九宫格大框，避免撑爆模版高度）
    Box(
        modifier
            .background(C.PANEL, RoundedCornerShape(ds(12f)))
            .border(if (selected) ds(2f) else ds(1f), if (selected) C.GOLD else C.TEXT_DIM, RoundedCornerShape(ds(12f)))
            .pointerInput(type) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // 消费事件，防止点卡冒泡到面板外层点击关闭
                    down.consume()
                    val slop = viewConfiguration.touchSlop
                    var longPressed = false
                    var tapped = false
                    // 等长按触发或抬起：快速抬起=点选选中，长按=持续加选
                    val deadline = System.nanoTime() +
                        viewConfiguration.longPressTimeoutMillis * 1_000_000L
                    while (true) {
                        val remainMs = (deadline - System.nanoTime()) / 1_000_000L
                        if (remainMs <= 0) {
                            longPressed = true
                            break
                        }
                        val event = withTimeoutOrNull(remainMs) { awaitPointerEvent() }
                        if (event == null) {
                            longPressed = true
                            break
                        }
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) {
                            tapped = (change.position - down.position).getDistance() <= slop * 2
                            break
                        }
                        if ((change.position - down.position).getDistance() > slop * 2) break
                    }
                    if (tapped) {
                        currentClick()
                    } else if (longPressed) {
                        // 按住不放持续加选：先加一只，之后约每 180ms 一只，
                        // 松手/滑出卡片/撞上限（加选返回 false）即停
                        var keepAdding = currentHoldAdd?.invoke() ?: false
                        while (true) {
                            val event = withTimeoutOrNull(180L) { awaitPointerEvent() }
                            if (event == null) {
                                if (keepAdding) keepAdding = currentHoldAdd?.invoke() ?: false
                                continue
                            }
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) break
                            change.consume()
                            if ((change.position - down.position).getDistance() > slop * 3) break
                        }
                    }
                }
            }
            .padding(horizontal = ds(4f), vertical = ds(3f))
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.size(ds(26f)), contentAlignment = Alignment.Center) {
                if (img != null) {
                    Image(bitmap = img, contentDescription = null, modifier = Modifier.size(ds(24f)),
                        colorFilter = if (unlocked) null else uiGrayFilter,
                        alpha = if (unlocked) 1f else 0.6f)
                } else {
                    Box(Modifier.size(ds(24f)).background(beastColor(type), RoundedCornerShape(ds(12f))),
                        contentAlignment = Alignment.Center
                    ) { Text(beastChar(type), color = Color.White, fontSize = fs(12f)) }
                }
            }
            Column(Modifier.padding(start = ds(3f))) {
                Text(cfg.name, style = uiTextStyle(fs(11f), if (unlocked) C.TEXT else C.TEXT_DIM, true)
                        .copy(lineHeight = fs(12.5f)), maxLines = 1)
                Text("Lv.${bs.level} · ×${bs.count}", color = C.GOLD, fontSize = fs(10f), lineHeight = fs(11.5f), maxLines = 1)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StarIcons(bs.stars, size = ds(7f))
                    Text(" 人口${cfg.housingSpace}", color = C.TEXT_DIM, fontSize = fs(9f), lineHeight = fs(10.5f), maxLines = 1)
                }
                if (showCost) {
                    val cost = GameConfig.beastUpgradeCost(bs.level)
                    Text(if (bs.level >= cfg.maxLevel) "已满级" else "费用 ${costStr(cost)}",
                        color = C.DEW, fontSize = fs(10f), lineHeight = fs(11.5f), maxLines = 1)
                } else if (!unlocked) {
                    Text("巢Lv.${cfg.unlockNestLevel}解锁", color = C.RED, fontSize = fs(10f), lineHeight = fs(11.5f), maxLines = 1)
                }
            }
        }
        // 待训角标悬浮右上角，不挤压卡片内容行
        if (pendingCount > 0) Text(
            "待训×$pendingCount", color = C.GOLD,
            style = uiTextStyle(fs(10f), C.GOLD, true), maxLines = 1,
            modifier = Modifier.align(Alignment.TopEnd)
                .background(C.PANEL, RoundedCornerShape(ds(6f)))
                .padding(horizontal = ds(3f), vertical = ds(1f))
        )
    }
}

/** 费用短文案：只列非零项（玉/木/露） */
private fun costStr(c: Resources): String = buildString {
    if (c.jade > 0) append("玉${c.jade} ")
    if (c.wood > 0) append("木${c.wood} ")
    if (c.dew > 0) append("露${c.dew}")
}.trim().ifEmpty { "免费" }

/** 选中异兽信息行 */
@Composable
private fun SelectedBeastLine(store: GameStore, type: BeastType) {
    store.frame
    val s = store.state
    val cfg = GameConfig.beastConfig(type)
    val bs = s.beast(type)
    Text(
        "${cfg.name} Lv.${bs.level}/${cfg.maxLevel} ★${bs.stars}/${cfg.maxStars} · 营中 ${bs.count} 只 · " +
            "人口${cfg.housingSpace} · 生命 ${cfg.hp(bs.level, bs.stars).toInt()} " +
            "攻击 ${cfg.atk(bs.level, bs.stars).toInt()} 护甲 ${cfg.armor.toInt()} · " +
            "【${cfg.skillName}】${cfg.skillDesc}",
        color = C.TEXT_DIM, fontSize = fs(12f), lineHeight = fs(14f)
    )
}

/**
 * 异兽巢操作行：左侧待选芯片 FlowRow 换行完整显示（不滚动、不被按钮裁掉）+ 汇总/清空；
 * 右侧按钮列：训练按钮，下方固定一个「加速队首」按钮（无训练中时置灰占位，布局不跳）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NestActionRow(
    store: GameStore, type: BeastType, pending: Map<BeastType, Int>,
    onRemoveOne: (BeastType) -> Unit, onClear: () -> Unit, onTrainBatch: () -> Unit
) {
    store.frame
    val s = store.state
    val list = pending.flatMap { (t, n) -> List(n) { t } }
    val totalDew = list.sumOf { GameConfig.beastConfig(it).trainDew }
    val totalSec = list.sumOf { EconomyEngine.trainSeconds(s, it) } // v5.0 训练时长公式
    val totalPop = list.sumOf { GameConfig.beastConfig(it).housingSpace }
    val canBatch = list.isNotEmpty() && EconomyEngine.canTrainBatch(s, list)
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            if (list.isEmpty()) {
                Text("长按异兽卡持续加入待选，再点训练（点芯片移除一只）",
                    color = C.TEXT_DIM, fontSize = fs(12f), lineHeight = fs(14f), maxLines = 1)
                SelectedBeastLine(store, type)
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(ds(6f)),
                    verticalArrangement = Arrangement.spacedBy(ds(4f))
                ) {
                    pending.entries.sortedBy { it.key.ordinal }.forEach { (t, n) ->
                        Box(Modifier.background(C.PANEL, RoundedCornerShape(ds(8f)))
                            .border(ds(1f), C.GOLD, RoundedCornerShape(ds(8f)))
                            .clickable { onRemoveOne(t) }
                            .padding(horizontal = ds(8f), vertical = ds(3f))) {
                            Text("${GameConfig.beastConfig(t).name}×$n ✕",
                                color = C.GOLD, fontSize = fs(12f), lineHeight = fs(14f), maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(ds(4f)))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "待训 ${list.size} 只 · 人口$totalPop · 总费用 露$totalDew · 总时长 ${fmtSec(totalSec.toLong())}" +
                            if (canBatch) "" else "（容量/队列/灵露不足，整批无法入队）",
                        color = if (canBatch) C.TEXT_DIM else C.RED,
                        fontSize = fs(12f), lineHeight = fs(14f), maxLines = 2,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(ds(6f)))
                    UiButton("清空", UiBtnStyle.SECONDARY, onClick = onClear,
                        width = ds(64f), height = ds(32f), exactHeight = true, fontSize = fs(13f))
                }
            }
        }
        Spacer(Modifier.width(ds(10f)))
        Column {
            UiButton(
                if (list.isEmpty()) "训练" else "训练 ×${list.size}",
                UiBtnStyle.PRIMARY,
                enabled = canBatch,
                onClick = onTrainBatch,
                width = ds(150f), height = ds(44f), exactHeight = true, fontSize = fs(15f)
            )
            Spacer(Modifier.height(ds(5f)))
            // 加速固定在训练按钮正下方（fix9 整队完成）：费用=整队训练耗材（灵露）合计×10（fix12）
            if (s.trainingQueue.isNotEmpty()) {
                val acc = EconomyEngine.trainingQueueAccelerateCost(s)
                UiButton(
                    "加速整队 ${costStr(acc)}", UiBtnStyle.SECONDARY,
                    onClick = { store.accelerateTrain() },
                    width = ds(170f), height = ds(40f), exactHeight = true, fontSize = fs(13f)
                )
            } else {
                UiButton(
                    "加速整队", UiBtnStyle.SECONDARY,
                    enabled = false, onClick = {},
                    width = ds(150f), height = ds(40f), exactHeight = true, fontSize = fs(13f)
                )
            }
        }
    }
}

/** 升灵台顶部任务条：暂无升级/进化任务 / 进行中进度（进化与升级同走计时，evolving 区分） */
@Composable
private fun AltarTaskBar(store: GameStore, type: BeastType) {
    store.frame
    // fix9：升灵台一次只能进行一种升级，任务条显示当前忙碌的异兽（不随选中变化）
    val busyType = EconomyEngine.altarBusyBeast(store.state) ?: type
    val bs = store.state.beast(busyType)
    val cfg = GameConfig.beastConfig(busyType)
    if (bs.upgradeStartAt > 0) {
        val now = System.currentTimeMillis()
        val leftMs = (bs.upgradeDurationMs - (now - bs.upgradeStartAt)).coerceAtLeast(0)
        val pct = ((now - bs.upgradeStartAt).toFloat() / bs.upgradeDurationMs).coerceIn(0f, 1f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${cfg.name} ${if (bs.evolving) "进化中" else "升级中"}… 剩余 ${fmtSec(leftMs / 1000)}",
                color = C.GOLD, fontSize = fs(13f), lineHeight = fs(15f), maxLines = 1
            )
            Spacer(Modifier.width(ds(10f)))
            UiBar(pct, UiBarKind.PROGRESS, Modifier.weight(1f), height = ds(14f))
            Spacer(Modifier.width(ds(10f)))
            // fix12：加速显示该次升级/进化耗材×10
            val accLabel = "加速 ${costStr(EconomyEngine.beastAccelerateCost(store.state, busyType))}"
            UiButton(
                accLabel, UiBtnStyle.PRIMARY,
                onClick = { store.accelerateBeast(busyType) },
                width = ds(230f), height = ds(38f), exactHeight = true,
                fontSize = fs(if (accLabel.length > 16) 11f else 13f)
            )
        }
    } else {
        Box(
            Modifier.fillMaxWidth().background(Color(0xFFF2C94C), RoundedCornerShape(ds(10f)))
                .padding(horizontal = ds(14f), vertical = ds(7f))
        ) {
            Text("暂无升级/进化任务", style = uiTextStyle(fs(14f), Color(0xFF5A4310), true).copy(lineHeight = fs(16f)), maxLines = 1,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** 升灵台数值预览条：升级前后生命/攻击 + 护甲 + 技能 */
@Composable
private fun AltarPreviewStrip(store: GameStore, type: BeastType) {
    store.frame
    val s = store.state
    val cfg = GameConfig.beastConfig(type)
    val bs = s.beast(type)
    val img = ArtAssets.beast(LocalContext.current, cfg.art)
    Box(
        Modifier.fillMaxWidth().background(C.PANEL, RoundedCornerShape(ds(14f)))
            .border(ds(1f), C.GOLD, RoundedCornerShape(ds(14f)))
            .padding(horizontal = ds(10f), vertical = ds(5f))
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(ds(32f)), contentAlignment = Alignment.Center) {
                if (img != null) Image(bitmap = img, contentDescription = null, modifier = Modifier.size(ds(30f)))
                else Box(Modifier.size(ds(30f)).background(beastColor(type), RoundedCornerShape(ds(15f))),
                    contentAlignment = Alignment.Center
                ) { Text(beastChar(type), color = Color.White, fontSize = fs(15f)) }
            }
            Spacer(Modifier.width(ds(8f)))
            Column {
                val stats = if (bs.level < cfg.maxLevel) {
                    "生命 ${cfg.hp(bs.level, bs.stars).toInt()}→${cfg.hp(bs.level + 1, bs.stars).toInt()}" +
                        "　攻击 ${cfg.atk(bs.level, bs.stars).toInt()}→${cfg.atk(bs.level + 1, bs.stars).toInt()}"
                } else {
                    "已满级　生命 ${cfg.hp(bs.level, bs.stars).toInt()}　攻击 ${cfg.atk(bs.level, bs.stars).toInt()}"
                }
                Text(
                    "${cfg.name} Lv.${bs.level} ★${bs.stars} · 人口${cfg.housingSpace} · $stats · 护甲 ${cfg.armor.toInt()}",
                    style = uiTextStyle(fs(12.5f), C.TEXT, true).copy(lineHeight = fs(14.5f)), maxLines = 1
                )
                Text("【${cfg.skillName}】${cfg.skillDesc}",
                    color = C.TEXT_DIM, fontSize = fs(10.5f), lineHeight = fs(12.5f), maxLines = 1)
            }
        }
    }
}

/** 升灵台操作行（fix9）：左下只显示费用和时间；升灵台忙碌时升级/进化禁用并提示互斥 */
@Composable
private fun AltarActionRow(store: GameStore, type: BeastType) {
    store.frame
    val s = store.state
    val cfg = GameConfig.beastConfig(type)
    val bs = s.beast(type)
    val busy = EconomyEngine.altarBusyBeast(s)
    val upCost = GameConfig.beastUpgradeCost(bs.level)
    val affordable = TestMode.canAfford(s, upCost)
    val evoCost = GameConfig.evolutionCost(bs.stars)
    val canEvolve = EconomyEngine.canEvolve(s, type)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (busy != null) {
                Text(
                    "${GameConfig.beastConfig(busy).name}升级/进化中 · 一次只能进行一种",
                    color = C.GOLD, fontSize = fs(12f), lineHeight = fs(14f), maxLines = 1
                )
            }
            Text(
                "升级 ${costStr(upCost)} · ${fmtSec(GameConfig.beastUpgradeTimeSec(bs.level).toLong())}",
                color = C.TEXT_DIM, fontSize = fs(12f), lineHeight = fs(14f), maxLines = 1
            )
            Text(
                if (bs.stars >= cfg.maxStars) "进化 已满星"
                else "进化 ${costStr(evoCost)} · ${fmtSec(GameConfig.evolutionTimeSec(bs.stars).toLong())}",
                color = if (canEvolve) C.DEW else C.TEXT_DIM, fontSize = fs(12f), lineHeight = fs(14f), maxLines = 1
            )
        }
        UiButton(
            if (bs.level >= cfg.maxLevel) "已满级" else "升级异兽",
            UiBtnStyle.PRIMARY,
            enabled = busy == null && bs.level < cfg.maxLevel,
            onClick = {
                if (affordable) store.upgradeBeast(type)
                else store.showToast("资源不足：还差${gapStr(s.resources, upCost)}")
            },
            width = ds(130f), height = ds(46f), exactHeight = true, fontSize = fs(15f)
        )
        Spacer(Modifier.width(ds(10f)))
        UiButton(
            if (bs.stars >= cfg.maxStars) "已满星" else "进化 ★${bs.stars}→${bs.stars + 1}",
            UiBtnStyle.SECONDARY,
            enabled = busy == null && canEvolve,
            onClick = { store.evolve(type) },
            width = ds(150f), height = ds(46f), exactHeight = true, fontSize = fs(14f)
        )
    }
}
