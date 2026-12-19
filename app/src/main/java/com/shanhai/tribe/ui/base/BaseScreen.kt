package com.shanhai.tribe.ui.base

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.engine.EconomyEngine
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.render.Viewport
import com.shanhai.tribe.core.render.drawWorldText
import com.shanhai.tribe.core.render.withWorld
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.Screen
import com.shanhai.tribe.ui.component.CostRow
import com.shanhai.tribe.ui.component.ResIcon
import com.shanhai.tribe.ui.component.RoundButton
import com.shanhai.tribe.ui.component.RoundIconButton
import com.shanhai.tribe.ui.component.UiBar
import com.shanhai.tribe.ui.component.UiBarKind
import com.shanhai.tribe.ui.component.UiButton
import com.shanhai.tribe.ui.component.UiBtnStyle
import com.shanhai.tribe.ui.component.UiCard
import com.shanhai.tribe.ui.component.NineSliceImage
import com.shanhai.tribe.ui.component.SLICE_RESBAR
import com.shanhai.tribe.ui.component.UiPanel
import com.shanhai.tribe.ui.component.drawUiBarWorld
import com.shanhai.tribe.ui.component.gapStr
import com.shanhai.tribe.ui.component.rememberShake
import com.shanhai.tribe.ui.component.uiTextStyle
import com.shanhai.tribe.ui.theme.C
import com.shanhai.tribe.ui.theme.buildingColor
import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun BaseScreen(store: GameStore) {
    // 订阅帧计数：PlayerState 内部字段变更不触发重组，靠每帧计数刷新
    store.frame
    val tm = rememberTextMeasurer()
    val context = LocalContext.current
    var buildPanelOpen by remember { mutableStateOf(false) }
    val selUid = store.selectedBuildingUid
    val sel = selUid?.let { uid -> store.state.buildings.firstOrNull { it.uid == uid } }

    Box(Modifier.fillMaxSize()) {
        // 游戏画布铺满全屏（含系统栏区域），世界坐标经统一 Viewport 等比映射
        BaseCanvas(store, tm, context)
        // HUD 层：避开系统栏（手势条/刘海）+ 四边安全边距
        BoxWithConstraints(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = maxWidth * 0.05f, vertical = maxHeight * 0.02f)
            ) {
                TopBar(store, onAdd = { buildPanelOpen = true })
                Spacer(Modifier.weight(1f))
                when {
                    store.buildMode != null -> BuildModeBar(store)
                    sel != null -> BuildingInfoPanel(store, sel)
                    buildPanelOpen -> BuildPanel(
                        store,
                        onPick = { type ->
                            store.buildMode = type
                            buildPanelOpen = false
                        },
                        onClose = { buildPanelOpen = false }
                    )
                    else -> BottomBar(store, onBuild = { buildPanelOpen = true })
                }
            }
        }
        store.buildMode?.let { type ->
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 8.dp),
                shape = RoundedCornerShape(18.dp),
                color = C.PANEL
            ) {
                Text(
                    "点击空地放置「${GameConfig.buildingConfig(type).name}」",
                    color = C.GOLD,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }
    }
}

// ---------------- 顶部栏（高 56dp） ----------------

@Composable
private fun TopBar(store: GameStore, onAdd: () -> Unit) {
    // BoxWithConstraints 子组合不会随父级重组合，需在此直接订阅帧状态驱动 HUD 刷新
    store.frame
    val s = store.state
    val cap = GameConfig.storageCap(s)
    val prod = EconomyEngine.productionPerHour(s)
    Row(
        Modifier.fillMaxWidth().height(56.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 左：玩家头像 + 等级（部落等级 = 大殿等级）
        RoundButton("山", size = 44.dp, fontSize = 18.sp, onClick = { store.showToast("部落首领") })
        val hallLv = s.buildings.firstOrNull { it.type == BuildingType.TOWN_HALL }?.level ?: 1
        Text("Lv.$hallLv", style = uiTextStyle(14.sp, C.GOLD, true), modifier = Modifier.padding(start = 6.dp))
        Spacer(Modifier.width(12.dp))
        // 中：资源条 ×3（图标 + 数字 + 加号）
        ResBar("lingyu", "灵玉", s.resources.jade, cap.jade, prod.jade, Modifier.weight(1f), onAdd)
        Spacer(Modifier.width(8.dp))
        ResBar("lingmu", "灵木", s.resources.wood, cap.wood, prod.wood, Modifier.weight(1f), onAdd)
        Spacer(Modifier.width(8.dp))
        ResBar("linglu", "灵露", s.resources.dew, cap.dew, prod.dew, Modifier.weight(1f), onAdd)
        Spacer(Modifier.width(12.dp))
        // 右：设置圆形按钮
        RoundButton("设", size = 44.dp, fontSize = 16.sp, onClick = { store.showToast("设置功能开发中") })
    }
}

@Composable
private fun ResBar(
    iconId: String,
    name: String,
    value: Int,
    cap: Int,
    perHour: Int,
    mod: Modifier,
    onAdd: () -> Unit
) {
    val bmp = ArtAssets.ui(LocalContext.current, "resource_bar")
    Box(mod.height(40.dp)) {
        if (bmp != null) {
            NineSliceImage(bmp, SLICE_RESBAR, Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize().background(C.PANEL, RoundedCornerShape(12.dp)))
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            ResIcon(iconId, name, size = 20.dp)
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Text("$value/$cap", style = uiTextStyle(16.sp, C.TEXT, true), maxLines = 1)
                Text("+$perHour/时", color = C.TEXT_DIM, fontSize = 9.sp)
            }
            Text(
                "+",
                style = uiTextStyle(16.sp, C.GOLD, true),
                modifier = Modifier.clickable { onAdd() }.padding(horizontal = 6.dp)
            )
        }
    }
}

// ---------------- 基地画布 ----------------

@Composable
private fun BaseCanvas(store: GameStore, tm: TextMeasurer, context: Context) {
    Canvas(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures { off ->
                val vp = Viewport.create(size.width.toFloat(), size.height.toFloat())
                val w = vp.screenToWorld(off.x, off.y, GameConfig.BASE_W, GameConfig.BASE_H)
                val vx = w.x
                val vy = w.y
                // 先判断是否点到建筑
                val hit = store.state.buildings.firstOrNull {
                    val p = GameConfig.SLOT_POS.getOrNull(it.slot) ?: return@firstOrNull false
                    abs(vx - p.first) <= 40f && vy >= GameConfig.GROUND_Y - 95f && vy <= GameConfig.GROUND_Y + 12f
                }
                if (hit != null) {
                    store.buildMode = null
                    store.selectedBuildingUid = hit.uid
                    return@detectTapGestures
                }
                // 建造模式下点击空槽放置
                store.buildMode?.let { type ->
                    val slot = GameConfig.SLOT_POS.indexOfFirst { (sx, _) ->
                        abs(vx - sx) <= 40f && abs(vy - GameConfig.GROUND_Y) <= 46f
                    }
                    if (slot >= 0) store.build(type, slot)
                }
            }
        }
    ) {
        val vp = Viewport.create(size.width, size.height)
        withWorld(vp, GameConfig.BASE_W, GameConfig.BASE_H) {
            drawScene(store, tm, context)
        }
    }
}

private fun DrawScope.drawScene(store: GameStore, tm: TextMeasurer, context: Context) {
    // 在绘制块内订阅帧状态：Canvas 仅在绘制块读取的快照状态变化时重绘
    store.frame
    val now = System.currentTimeMillis()
    // 章节背景（青丘）：地面线在素材 82% 高度处，对齐世界 GROUND_Y
    val bg = ArtAssets.background(context, GameConfig.BASE_BG)
    if (bg != null) {
        val k = GameConfig.GROUND_Y / (bg.height * 0.82f)
        withTransform({
            translate((GameConfig.BASE_W - bg.width * k) / 2f, 0f)
            scale(k, k, Offset.Zero)
        }) {
            drawImage(bg)
        }
    } else {
        drawRect(
            Brush.verticalGradient(listOf(Color(0xFF35536B), Color(0xFF22384A))),
            size = Size(GameConfig.BASE_W, GameConfig.GROUND_Y)
        )
        drawCircle(Color(0x44FFE9B0), radius = 46f, center = Offset(GameConfig.BASE_W - 150f, 84f))
        val m = Path().apply {
            moveTo(0f, GameConfig.GROUND_Y)
            lineTo(170f, 210f); lineTo(330f, GameConfig.GROUND_Y)
            lineTo(560f, 170f); lineTo(800f, GameConfig.GROUND_Y)
            lineTo(1050f, 230f); lineTo(GameConfig.BASE_W, GameConfig.GROUND_Y)
            close()
        }
        drawPath(m, Color(0xFF24384A))
    }
    // 地面
    drawRect(C.GROUND, topLeft = Offset(0f, GameConfig.GROUND_Y), size = Size(GameConfig.BASE_W, GameConfig.BASE_H - GameConfig.GROUND_Y))
    drawRect(C.GROUND_DARK, topLeft = Offset(0f, GameConfig.GROUND_Y + 22f), size = Size(GameConfig.BASE_W, GameConfig.BASE_H - GameConfig.GROUND_Y - 22f))
    // 槽位
    val occupied = store.state.buildings.map { it.slot }.toSet()
    GameConfig.SLOT_POS.forEachIndexed { i, (x, y) ->
        val active = store.buildMode != null && i !in occupied
        drawCircle(
            color = if (active) Color(0x99FFFFFF) else Color(0x22FFFFFF),
            radius = 22f, center = Offset(x, y),
            style = Stroke(1.6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 7f)))
        )
    }
    // 建筑
    store.state.buildings.forEach { drawBuilding(it, now, tm, context) }
}

private fun DrawScope.drawBuilding(b: BuildingState, now: Long, tm: TextMeasurer, context: Context) {
    val (cx, cy) = GameConfig.SLOT_POS.getOrNull(b.slot) ?: return
    val w = if (b.type == BuildingType.TOWN_HALL) 126f else 88f
    val t = now / 1000f

    // 受击抖动：±3 世界像素，uid 做相位（不用 Random）
    val jx = if (b.hitFlash > 0f) 3f * b.hitFlash * sin(now * 0.045 + b.uid * 2.17).toFloat() else 0f
    val jy = if (b.hitFlash > 0f) 3f * b.hitFlash * cos(now * 0.038 + b.uid * 1.61).toFloat() else 0f
    // 施工生长：按进度 0.6→1
    val pct = if (b.buildStartAt > 0) ((now - b.buildStartAt).toFloat() / b.buildDurationMs).coerceIn(0f, 1f) else 1f
    val growth = if (b.buildStartAt > 0) 0.6f + 0.4f * pct else 1f
    // 建造/升级完成 pop：400ms 正弦脉冲 1→1.1→1，脉冲结束后恒为 1
    val pop = if (b.popStartAt > 0L) {
        1f + 0.1f * sin((PI * (now - b.popStartAt).coerceIn(0L, 400L) / 400f).toFloat()).toFloat()
    } else 1f
    val total = growth * pop
    // 待机光效：alpha 微脉冲 ≤±5%，uid 相位错开各栋
    val glow = 1f + 0.05f * sin(t * 1.2f + b.uid * 0.7f)

    // 底座阴影
    drawOval(Color(0x33000000), topLeft = Offset(cx + jx - w * 0.42f * growth, cy - 8f), size = Size(w * 0.84f * growth, 16f))
    // 贴图（脚底锚点）
    val img = ArtAssets.building(context, GameConfig.buildingConfig(b.type).art)
    if (img != null) {
        withTransform({
            translate(cx + jx, cy + jy)
            scale(w * total / img.width, w * total / img.height, Offset.Zero)
            translate(-img.width / 2f, -img.height.toFloat())
        }) {
            drawImage(img, alpha = glow)
        }
    } else {
        drawRoundRect(
            buildingColor(b.type),
            topLeft = Offset(cx + jx - w * total / 2f, cy + jy - w * 0.75f * total),
            size = Size(w * total, w * 0.75f * total),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f)
        )
    }

    // 施工/升级进行中：头顶进度条 + 倒计时
    if (b.buildStartAt > 0) {
        val pct = ((now - b.buildStartAt).toFloat() / b.buildDurationMs).coerceIn(0f, 1f)
        val leftSec = ((b.buildDurationMs - (now - b.buildStartAt)) / 1000).coerceAtLeast(0)
        drawRect(Color(0x88000000), topLeft = Offset(cx - w / 2f, cy - w), size = Size(w, w))
        val pImg = ArtAssets.ui(context, "progress_bar")
        drawUiBarWorld(pImg, cx, cy - w - 26f, 64f, 18f, pct)
        drawWorldText(tm, "${leftSec}s", cx, cy - w - 40f, 11.sp, C.GOLD, true)
    }

    // 名称与等级
    drawWorldText(tm, GameConfig.buildingConfig(b.type).name, cx, cy + 26f, 11.sp, C.TEXT)
    if (b.buildStartAt <= 0) {
        drawWorldText(tm, "Lv.${b.level}", cx, cy - w - 10f, 11.sp, C.GOLD, bold = true)
    }
}

// ---------------- 底部栏（高 72dp） ----------------

@Composable
private fun BottomBar(store: GameStore, onBuild: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(72.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 左：任务 / 成就圆形按钮
        RoundIconButton("renwu", "任务", "任务", size = 48.dp, onClick = {
            store.taskTab = 0
            store.goto(Screen.TASKS)
        })
        Spacer(Modifier.width(8.dp))
        RoundIconButton("chengjiu", "成就", "成就", size = 48.dp, onClick = {
            store.taskTab = 1
            store.goto(Screen.TASKS)
        })
        Spacer(Modifier.weight(1f))
        // 中：主按钮「出征」
        UiButton("出征", UiBtnStyle.PRIMARY, onClick = { store.goto(Screen.CAMPAIGN) }, width = 200.dp, height = 60.dp, fontSize = 20.sp)
        Spacer(Modifier.weight(1f))
        // 右：异兽 / 阵型 / 建造圆形按钮
        RoundButton("兽", size = 48.dp, fontSize = 16.sp, onClick = { store.goto(Screen.BEAST) })
        Spacer(Modifier.width(8.dp))
        RoundButton("阵", size = 48.dp, fontSize = 16.sp, onClick = { store.goto(Screen.FORMATION) })
        Spacer(Modifier.width(8.dp))
        RoundButton("建", size = 48.dp, fontSize = 16.sp, onClick = onBuild)
    }
}

@Composable
private fun BuildModeBar(store: GameStore) {
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        UiPanel(Modifier.weight(1f).fillMaxSize(), paddingH = 16.dp, paddingV = 12.dp) {
            Text("建造模式：点击空地放置", style = uiTextStyle(14.sp, C.GOLD, true))
        }
        Spacer(Modifier.width(8.dp))
        UiButton("取消", UiBtnStyle.SECONDARY, onClick = { store.buildMode = null }, width = 88.dp, height = 48.dp, fontSize = 14.sp)
    }
}

@Composable
private fun BuildPanel(store: GameStore, onPick: (BuildingType) -> Unit, onClose: () -> Unit) {
    UiPanel(Modifier.fillMaxWidth(), paddingH = 16.dp, paddingV = 12.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("选择建筑（每种限一座）", style = uiTextStyle(16.sp, C.GOLD, true), modifier = Modifier.weight(1f))
            UiButton("关闭", UiBtnStyle.SECONDARY, onClick = onClose, width = 76.dp, height = 40.dp, fontSize = 13.sp)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (type in BuildingType.entries) {
                val cfg = GameConfig.buildingConfig(type)
                val owned = store.state.buildings.any { it.type == type }
                val cost = EconomyEngine.buildCost(type)
                val bmp = ArtAssets.building(LocalContext.current, cfg.art)
                UiCard(
                    Modifier.width(84.dp).clickable(enabled = !owned) { onPick(type) },
                    paddingH = 12.dp, paddingV = 10.dp
                ) {
                    Box(Modifier.fillMaxWidth().height(32.dp), contentAlignment = Alignment.Center) {
                        if (bmp != null) {
                            Image(
                                bitmap = bmp, contentDescription = null, modifier = Modifier.size(30.dp),
                                colorFilter = if (owned) com.shanhai.tribe.ui.component.uiGrayFilter else null,
                                alpha = if (owned) 0.6f else 1f
                            )
                        } else {
                            Box(Modifier.size(30.dp).background(buildingColor(type), RoundedCornerShape(6.dp)))
                        }
                    }
                    Text(
                        if (owned) "${cfg.name}✓" else cfg.name,
                        color = if (owned) C.TEXT_DIM else C.TEXT,
                        fontSize = 11.sp, maxLines = 1, modifier = Modifier.fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                    Text(shortCost(cost), color = C.TEXT_DIM, fontSize = 9.sp)
                }
            }
        }
    }
}

private fun shortCost(r: Resources): String {
    val sb = StringBuilder()
    if (r.jade > 0) sb.append("玉${r.jade} ")
    if (r.wood > 0) sb.append("木${r.wood} ")
    if (r.dew > 0) sb.append("露${r.dew}")
    return sb.toString().trim()
}

@Composable
private fun BuildingInfoPanel(store: GameStore, b: BuildingState) {
    // 订阅帧计数：施工进度/倒计时/加速按钮需随状态逐帧刷新（b 内部字段变更不触发重组）
    store.frame
    val cfg = GameConfig.buildingConfig(b.type)
    val now = System.currentTimeMillis()
    val inProgress = b.buildStartAt > 0
    val shake = rememberShake()
    UiPanel(Modifier.fillMaxWidth(), paddingH = 16.dp, paddingV = 12.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val bmp = ArtAssets.building(LocalContext.current, cfg.art)
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                if (bmp != null) Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(34.dp))
                else Box(Modifier.size(34.dp).background(buildingColor(b.type), RoundedCornerShape(6.dp)))
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text("${cfg.name}  Lv.${b.level}", style = uiTextStyle(16.sp, C.GOLD, true))
                Text(cfg.desc, color = C.TEXT_DIM, fontSize = 11.sp, maxLines = 1)
            }
            UiButton("关闭", UiBtnStyle.SECONDARY, onClick = { store.selectedBuildingUid = null }, width = 76.dp, height = 40.dp, fontSize = 13.sp)
        }
        Spacer(Modifier.height(8.dp))
        when {
            cfg.produceType != null -> {
                Row {
                    Text("产出：${cfg.producePerHour.getOrNull(b.level - 1) ?: 0} ${cfg.produceType.label}/时", color = C.TEXT, fontSize = 12.sp)
                    Text(
                        "　总产：${EconomyEngine.productionPerHour(store.state).get(cfg.produceType)}/时",
                        color = C.TEXT_DIM, fontSize = 11.sp
                    )
                }
            }
            b.type == BuildingType.TOWN_HALL -> {
                val cap = GameConfig.storageCap(store.state)
                Text("仓库容量：玉${cap.jade} 木${cap.wood} 露${cap.dew}", color = C.TEXT, fontSize = 12.sp)
            }
            b.type == BuildingType.BEAST_NEST -> {
                val cap = GameConfig.trainingQueueCap(store.state)
                Text("训练队列：${store.state.trainingQueue.size}/$cap", color = C.TEXT, fontSize = 12.sp)
                store.state.trainingQueue.forEach {
                    val left = ((it.finishAt - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
                    Text("· ${GameConfig.beastConfig(it.type).name} 剩余 ${left}s", color = C.TEXT_DIM, fontSize = 11.sp)
                }
            }
            else -> {
                Text("防御等级合计：${GameConfig.defenseTotalLevel(store.state)}（异兽生命 +${GameConfig.defenseTotalLevel(store.state) * 0.5f}%）", color = C.TEXT, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (inProgress) {
            // 进行中：进度条 + 倒计时，主按钮变「加速」
            val pct = ((now - b.buildStartAt).toFloat() / b.buildDurationMs).coerceIn(0f, 1f)
            val leftMs = (b.buildDurationMs - (now - b.buildStartAt)).coerceAtLeast(0)
            UiBar(pct, UiBarKind.PROGRESS, Modifier.fillMaxWidth(), height = 16.dp)
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("施工中… 剩余 ${leftMs / 1000}s", color = C.GOLD, fontSize = 13.sp, modifier = Modifier.weight(1f))
                val acc = EconomyEngine.accelerateCost(leftMs)
                UiButton(
                    "加速 玉${acc.jade}", UiBtnStyle.PRIMARY,
                    enabled = store.state.resources.canAfford(acc),
                    onClick = { store.accelerateBuild(b.uid) },
                    width = 150.dp, height = 44.dp, fontSize = 14.sp
                )
            }
        } else if (b.level < cfg.maxLevel) {
            val cost = EconomyEngine.upgradeCost(b.type, b.level)
            val affordable = store.state.resources.canAfford(cost)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("升级耗时 ${cfg.timeSec.getOrNull(b.level - 1) ?: 0}s", color = C.TEXT_DIM, fontSize = 11.sp)
                    CostRow(cost, affordable)
                }
                Box(Modifier.graphicsLayer { translationX = shake.first }) {
                    UiButton(
                        "升级", UiBtnStyle.PRIMARY,
                        onClick = {
                            if (affordable) store.upgradeBuilding(b.uid)
                            else {
                                shake.second()
                                store.showToast("资源不足：还差${gapStr(store.state.resources, cost)}")
                            }
                        },
                        width = 150.dp, height = 44.dp, fontSize = 16.sp
                    )
                }
            }
        } else {
            Text("已达最高等级", color = C.GOLD, fontSize = 13.sp)
        }
    }
}
