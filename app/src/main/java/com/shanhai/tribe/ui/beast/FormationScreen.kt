package com.shanhai.tribe.ui.beast

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.render.SpriteDraw.drawBeast
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.component.NavBar
import com.shanhai.tribe.ui.component.UiBtnStyle
import com.shanhai.tribe.ui.component.UiButton
import com.shanhai.tribe.ui.component.UiCard
import com.shanhai.tribe.ui.component.UiPanel
import com.shanhai.tribe.ui.component.textBacking
import com.shanhai.tribe.ui.component.uiGrayFilter
import com.shanhai.tribe.ui.component.uiTextStyle
import com.shanhai.tribe.ui.theme.C
import com.shanhai.tribe.ui.theme.beastChar
import com.shanhai.tribe.ui.theme.beastColor
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 阵型页：拖拽指派 + 磁吸 + 交换 + 实时加成预览。
 *
 * 坐标方案：本页为纯 dp 布局页面（无世界/视口层），拖拽层统一使用**窗口屏幕像素坐标**：
 * 槽位卡与列表项经 boundsInWindow 上报窗口矩形，拖拽指针偏移换算为窗口坐标后做
 * 包含/最近距离判定，幽灵贴图按窗口坐标回贴到根 Box（换算回根局部坐标）。
 * 不引入 Viewport.worldToScreen/screenToWorld：页面无等比世界映射需求，屏幕坐标
 * 本身即唯一坐标系，避免双层换算产生累积偏移。
 */
@Composable
fun FormationScreen(store: GameStore) {
    store.frame
    val context = LocalContext.current
    val density = LocalDensity.current
    val magnetPx = with(density) { 120.dp.toPx() }

    var selectedType by remember { mutableStateOf<BeastType?>(null) }
    var selectedSlot by remember { mutableStateOf<Int?>(null) }
    var targetSlot by remember { mutableStateOf<Int?>(null) }
    var drag by remember { mutableStateOf<DragState?>(null) }
    val slotBounds = remember { mutableStateMapOf<Int, Rect>() }
    val itemBounds = remember { mutableStateMapOf<BeastType, Rect>() }
    var rootBounds by remember { mutableStateOf(Rect.Zero) }

    /** 磁吸：最近的合法槽位中心，距离 ≤ magnetPx 才吸附 */
    fun nearestLegal(type: BeastType, x: Float, y: Float): Int? {
        var best = -1
        var bestD = Float.MAX_VALUE
        for (i in 0 until 5) {
            if (!GameConfig.isLegalForSlot(type, i)) continue
            val r = slotBounds[i] ?: continue
            val d = hypot(x - r.center.x, y - r.center.y)
            if (d < bestD) {
                bestD = d
                best = i
            }
        }
        return if (best >= 0 && bestD <= magnetPx) best else null
    }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { rootBounds = it.boundsInWindow() }
    ) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("阵型部署", style = uiTextStyle(20.sp, C.GOLD, true))
                Spacer(Modifier.weight(1f))
                Text("拖拽异兽到格子 · 点选查看加成", color = C.TEXT_DIM, fontSize = 11.sp)
            }
            // 阵型 5 格横排（先锋×2 / 中坚×2 / 后阵×1）；槽位卡固定宽，锁 0.86 宽高比
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.Top
            ) {
                for (i in 0 until 5) {
                    val legal = drag?.let { GameConfig.isLegalForSlot(it.type, i) } ?: true
                    Column(
                        Modifier.width(110.dp).padding(horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        FormationSlotCard(
                            store, i,
                            selected = selectedSlot == i,
                            dragLegal = drag != null && legal,
                            dragTarget = drag != null && targetSlot == i,
                            onPositioned = { slotBounds[i] = it },
                            onClick = {
                                selectedSlot = i
                                if (selectedType == null) selectedType = store.state.formation[i]
                            }
                        )
                        Text(slotBonusText(i), color = C.GOLD, fontSize = 8.sp, textAlign = TextAlign.Center)
                    }
                }
            }
            // 实时预览：选中/拖动异兽时显示 基础 → 加成后 属性差异
            val previewType = drag?.type ?: selectedType
            val previewSlot = drag?.let { targetSlot } ?: selectedSlot
            if (previewType != null) {
                FormationPreview(store, previewType, previewSlot, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            }
            Spacer(Modifier.weight(1f))
            // 底部异兽列表（拖拽源 + 点选）
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (type in BeastType.entries) {
                    BeastListCard(
                        store, type,
                        selected = selectedType == type && drag == null,
                        onPositioned = { itemBounds[type] = it },
                        onClick = { selectedType = if (selectedType == type) null else type },
                        drag = drag,
                        onDragStart = { off ->
                            val r = itemBounds[type]
                            if (r != null) {
                                val wx = r.left + off.x
                                val wy = r.top + off.y
                                drag = DragState(type, wx, wy)
                                selectedType = type
                                targetSlot = nearestLegal(type, wx, wy)
                            }
                        },
                        onDrag = { dx, dy ->
                            val d = drag
                            if (d != null) {
                                val nx = d.x + dx
                                val ny = d.y + dy
                                drag = d.copy(x = nx, y = ny)
                                targetSlot = nearestLegal(type, nx, ny)
                            }
                        },
                        onDragEnd = {
                            val d = drag
                            drag = null
                            if (d != null) {
                                val t = nearestLegal(d.type, d.x, d.y)
                                if (t != null) {
                                    store.assignFormation(t, d.type)
                                    selectedSlot = t
                                    selectedType = d.type
                                    targetSlot = t
                                } else {
                                    store.showToast("未放入槽位")
                                }
                            }
                        },
                        onDragCancel = { drag = null }
                    )
                }
            }
            NavBar(store, Modifier.fillMaxWidth())
        }
        // 拖拽幽灵贴图（窗口 px → 根局部 px）
        drag?.let { d ->
            val img = ArtAssets.beast(context, GameConfig.beastConfig(d.type).art)
            val half = with(density) { 22.dp.toPx() }.roundToInt()
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (d.x - rootBounds.left).roundToInt() - half,
                            (d.y - rootBounds.top).roundToInt() - half
                        )
                    }
                    .size(44.dp)
            ) {
                if (img != null) {
                    Image(bitmap = img, contentDescription = null, modifier = Modifier.fillMaxSize(), alpha = 0.85f)
                } else {
                    Box(Modifier.fillMaxSize().background(beastColor(d.type), RoundedCornerShape(22.dp)), contentAlignment = Alignment.Center) {
                        Text(beastChar(d.type), color = Color.White, fontSize = 18.sp)
                    }
                }
            }
        }
    }
}

/** 拖拽状态：窗口屏幕像素坐标 */
private data class DragState(val type: BeastType, val x: Float, val y: Float)

// ---------------- 槽位卡 ----------------

@Composable
private fun FormationSlotCard(
    store: GameStore,
    i: Int,
    selected: Boolean,
    dragLegal: Boolean,
    dragTarget: Boolean,
    onPositioned: (Rect) -> Unit,
    onClick: () -> Unit
) {
    val slot = GameConfig.FORMATION_SLOTS[i]
    val assigned = store.state.formation[i]
    val border = when {
        dragTarget -> BorderStroke(3.dp, C.GOLD)
        selected || dragLegal -> BorderStroke(2.dp, C.GOLD)
        else -> null
    }
    UiCard(
        Modifier
            .width(110.dp)
            .onGloballyPositioned { onPositioned(it.boundsInWindow()) }
            .then(if (border != null) Modifier.border(border, RoundedCornerShape(12.dp)) else Modifier)
            .clickable { onClick() },
        paddingH = 12.dp, paddingV = 12.dp
    ) {
        Text(
            "${slot.role.label} ${i + 1}号",
            style = uiTextStyle(11.sp, C.GOLD, true),
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
        Box(Modifier.fillMaxWidth().height(40.dp).padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
            if (assigned != null) {
                BeastIdleThumb(assigned, 38.dp, store)
            } else {
                Text("空", color = C.TEXT_DIM, fontSize = 11.sp)
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                if (assigned != null) GameConfig.beastConfig(assigned).name else "未指派",
                color = if (assigned != null) C.TEXT else C.TEXT_DIM,
                fontSize = 9.sp, maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.textBacking(alpha = 0.5f, corner = 4, padH = 4, padV = 1)
            )
        }
    }
}

/** 槽位异兽微缩贴图：Idle 呼吸动画（复用 SpriteDraw，仅呼吸/翻转，不播攻击） */
@Composable
private fun BeastIdleThumb(type: BeastType, size: androidx.compose.ui.unit.Dp, store: GameStore) {
    val img = ArtAssets.beast(LocalContext.current, GameConfig.beastConfig(type).art)
    Canvas(Modifier.size(size)) {
        // 订阅帧计数驱动逐帧重绘；动画时间取墙钟，呼吸 ±3%
        store.frame
        if (img != null) {
            val t = (System.currentTimeMillis() % 60_000L) / 1000f
            drawBeast(img, this.size.width / 2f, this.size.height, this.size.width, t, facing = -1)        }
    }
}

// ---------------- 实时加成预览 ----------------

@Composable
private fun FormationPreview(store: GameStore, type: BeastType, slotIndex: Int?, modifier: Modifier) {
    val cfg = GameConfig.beastConfig(type)
    val bs = store.state.beast(type)
    val slot = slotIndex?.let { GameConfig.FORMATION_SLOTS.getOrNull(it) }
    val legal = slotIndex == null || GameConfig.isLegalForSlot(type, slotIndex)

    val baseHp = cfg.hp(bs.level, bs.stars)
    val baseAtk = cfg.atk(bs.level, bs.stars)
    val baseInterval = cfg.atkInterval
    val baseRange = cfg.range
    val hp = baseHp * (slot?.hpMul ?: 1f)
    val atk = baseAtk * (slot?.atkMul ?: 1f)
    val interval = baseInterval / (slot?.atkSpeedMul ?: 1f)
    val range = baseRange + (slot?.rangeAdd ?: 0f)

    UiPanel(modifier.fillMaxWidth(), paddingH = 16.dp, paddingV = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${cfg.name}  Lv.${bs.level}",
                style = uiTextStyle(13.sp, C.GOLD, true),
                modifier = Modifier.weight(1f)
            )
            Text(
                if (slot == null) "目标：未选槽位（显示基础值）"
                else if (legal) "目标：${slot.role.label}${slotIndex!! + 1}号"
                else "目标槽位不合法",
                color = if (slot != null && !legal) C.RED else C.TEXT_DIM,
                fontSize = 10.sp
            )
            if (slotIndex != null) {
                Spacer(Modifier.width(8.dp))
                UiButton("清空", UiBtnStyle.SECONDARY, onClick = { store.assignFormation(slotIndex, null) }, width = 64.dp, height = 32.dp, fontSize = 12.sp)
            }
        }
        if (slot != null && !legal) {
            Text("后阵仅限远程兵种（朱雀/烛龙/白泽）", color = C.RED, fontSize = 10.sp)
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatDiff("生命", baseHp, hp, betterWhenLower = false)
            StatDiff("攻击", baseAtk, atk, betterWhenLower = false)
            StatDiff("攻速间隔", baseInterval, interval, betterWhenLower = true)
            StatDiff("射程", baseRange, range, betterWhenLower = false)
        }
    }
}

/** 单条属性差异：基础值 → 加成后值，正值玉绿 / 负值朱红（间隔类取反） */
@Composable
private fun StatDiff(label: String, base: Float, after: Float, betterWhenLower: Boolean) {
    val better = if (betterWhenLower) after < base else after > base
    val worse = if (betterWhenLower) after > base else after < base
    val color = when {
        worse -> C.RED
        better -> C.JADE
        else -> C.TEXT_DIM
    }
    Column {
        Text(label, color = C.TEXT_DIM, fontSize = 9.sp)
        Text(
            "${fmt(base)} → ${fmt(after)}",
            style = uiTextStyle(11.sp, color, true)
        )
    }
}

private fun fmt(v: Float): String = if (v == v.toInt().toFloat()) v.toInt().toString() else "%.1f".format(v)

// ---------------- 底部异兽列表 ----------------

@Composable
private fun BeastListCard(
    store: GameStore,
    type: BeastType,
    selected: Boolean,
    onPositioned: (Rect) -> Unit,
    onClick: () -> Unit,
    drag: DragState?,
    onDragStart: (androidx.compose.ui.geometry.Offset) -> Unit,
    onDrag: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit
) {
    val cfg = GameConfig.beastConfig(type)
    val bs = store.state.beast(type)
    val unlocked = GameConfig.isBeastUnlocked(store.state, type)
    val isDragging = drag?.type == type
    val img = ArtAssets.beast(LocalContext.current, cfg.art)
    UiCard(
        Modifier
            .width(72.dp)
            .then(if (selected) Modifier.border(2.dp, C.GOLD, RoundedCornerShape(12.dp)) else Modifier)
            .onGloballyPositioned { onPositioned(it.boundsInWindow()) }
            .pointerInput(type) {
                detectDragGestures(
                    onDragStart = { onDragStart(it) },
                    onDrag = { change, amount ->
                        change.consume()
                        onDrag(amount.x, amount.y)
                    },
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragCancel() }
                )
            }
            .clickable { onClick() },
        paddingH = 12.dp, paddingV = 10.dp
    ) {
        Box(Modifier.fillMaxWidth().height(34.dp), contentAlignment = Alignment.Center) {
            if (img != null) {
                Image(
                    bitmap = img, contentDescription = null, modifier = Modifier.size(30.dp),
                    colorFilter = if (unlocked) null else uiGrayFilter,
                    alpha = if (unlocked) 1f else 0.5f
                )
            } else {
                Box(Modifier.size(30.dp).background(beastColor(type), RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                    Text(beastChar(type), color = Color.White, fontSize = 13.sp)
                }
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                cfg.name,
                color = if (unlocked) C.TEXT else C.TEXT_DIM,
                fontSize = 9.sp, maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.textBacking(alpha = 0.5f, corner = 4, padH = 4, padV = 1)
            )
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                "攻${cfg.baseAtk.toInt()} 血${cfg.baseHp.toInt()}",
                color = if (isDragging) C.GOLD else C.TEXT_DIM,
                fontSize = 8.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.textBacking(alpha = 0.5f, corner = 4, padH = 4, padV = 1)
            )
        }
    }
}

private fun slotBonusText(i: Int): String {
    val s = GameConfig.FORMATION_SLOTS[i]
    val sb = StringBuilder()
    if (s.hpMul > 1f) sb.append("生命+${((s.hpMul - 1f) * 100).roundToInt()}% ")
    if (s.atkMul > 1f) sb.append("攻击+${((s.atkMul - 1f) * 100).roundToInt()}% ")
    if (s.rangeAdd > 0f) sb.append("射程+${s.rangeAdd.toInt()} ")
    if (s.atkSpeedMul > 1f) sb.append("攻速+${((s.atkSpeedMul - 1f) * 100).roundToInt()}%")
    return sb.toString().trim().ifEmpty { "无加成" }
}
