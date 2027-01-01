package com.shanhai.tribe.ui.battle

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.engine.BattleEngine
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.render.SpriteDraw.drawBeast
import com.shanhai.tribe.core.render.Camera
import com.shanhai.tribe.core.render.Viewport
import com.shanhai.tribe.core.render.panDeltaForScreenDrag
import com.shanhai.tribe.core.render.unapplyCamera
import com.shanhai.tribe.core.render.withWorldCamera
import com.shanhai.tribe.core.render.visibleDesignRect
import com.shanhai.tribe.core.render.visibleDesignSize
import com.shanhai.tribe.ui.animation.AnimationStateMapper
import com.shanhai.tribe.ui.animation.CreatureAnimationState
import com.shanhai.tribe.ui.animation.CreaturePoseSolver
import com.shanhai.tribe.ui.animation.CreatureRigs
import com.shanhai.tribe.ui.animation.drawBeastRig
import com.shanhai.tribe.ui.base.TerrainRenderer
import com.shanhai.tribe.core.render.drawWorldText
import com.shanhai.tribe.core.render.drawWorldTextBacked
import com.shanhai.tribe.core.render.withWorld
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.component.NineSliceImage
import com.shanhai.tribe.ui.component.RoundButton
import com.shanhai.tribe.ui.component.SLICE_CARD
import com.shanhai.tribe.ui.component.StarsBadge
import com.shanhai.tribe.ui.component.UiBtnStyle
import com.shanhai.tribe.ui.component.UiButton
import com.shanhai.tribe.ui.component.UiPanel
import com.shanhai.tribe.ui.component.drawUiBarWorld
import com.shanhai.tribe.ui.component.textBacking
import com.shanhai.tribe.ui.component.uiGrayFilter
import com.shanhai.tribe.ui.component.uiTextStyle
import com.shanhai.tribe.ui.resStr
import com.shanhai.tribe.ui.theme.C
import com.shanhai.tribe.ui.theme.beastChar
import com.shanhai.tribe.ui.theme.beastColor
import com.shanhai.tribe.ui.theme.buildingColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private class Floater(val kind: BattleEngine.EventKind, val x: Float, val y: Float, val value: Float) {
    val bornAt = System.currentTimeMillis()
}

@Composable
fun BattleScreen(store: GameStore) {
    store.frame
    val tm = rememberTextMeasurer()
    val context = LocalContext.current
    val battle = store.battle
    if (battle == null) {
        LaunchedEffect(Unit) { store.leaveBattle() }
        return
    }
    var selected by remember { mutableStateOf<BeastType?>(null) }
    var selectedBuildingId by remember { mutableStateOf<Int?>(null) }
    var invalidCell by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var invalidAt by remember { mutableStateOf(0L) }
    var lastFxFrame by remember { mutableStateOf(-1L) }
    val floaters = remember { mutableStateListOf<Floater>() }

    LaunchedEffect(store.frame) {
        if (lastFxFrame != store.frame && store.battleFx.isNotEmpty()) {
            lastFxFrame = store.frame
            for (e in store.battleFx) {
                when (e.kind) {
                    BattleEngine.EventKind.HIT_BUILDING,
                    BattleEngine.EventKind.HIT_UNIT,
                    BattleEngine.EventKind.HEAL,
                    BattleEngine.EventKind.SHIELD,
                    BattleEngine.EventKind.BURN -> floaters.add(Floater(e.kind, e.x, e.y, e.value))
                    else -> {}
                }
            }
        }
        val now = System.currentTimeMillis()
        floaters.removeAll { now - it.bornAt > 900 }
    }

    Box(Modifier.fillMaxSize()) {
        BattleCanvas(
            store, battle, tm, context, floaters, selected, selectedBuildingId,
            invalidCell, invalidAt
        ) { gx, gy ->
            if (store.battlePaused) {
                store.battlePaused = false
                return@BattleCanvas
            }
            val building = battle.buildingAt(gx, gy)
            if (building != null) {
                selectedBuildingId = building.id
                if (selected != null) {
                    invalidCell = gx to gy
                    invalidAt = System.currentTimeMillis()
                    store.showToast("建筑占位及周围 1 格为红区，无法部署")
                }
                return@BattleCanvas
            }
            val type = selected
            if (type == null) {
                store.showToast("先点选底部异兽卡，再点空地部署")
                return@BattleCanvas
            }
            if (store.deploy(type, gx, gy)) {
                if (!battle.canDeploy(type)) selected = null
            } else {
                invalidCell = gx to gy
                invalidAt = System.currentTimeMillis()
            }
        }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            BattleHud(store, battle)
            Spacer(Modifier.weight(1f))
            DeployTray(
                store, battle, selected,
                onSelect = { selected = if (selected == it) null else it },
                onStart = {
                    if (battle.startCombat()) {
                        selectedBuildingId = null
                    }
                }
            )
        }
        battle.result?.let { ResultOverlay(store, it) }
    }
}

@Composable
private fun BattleHud(store: GameStore, battle: BattleEngine) {
    store.frame
    Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically) {
        if (battle.started) {
            RoundButton(
                if (store.battlePaused) "续" else "暂",
                size = 44.dp, fontSize = 16.sp,
                onClick = { store.battlePaused = !store.battlePaused }
            )
        } else {
            RoundButton("撤", size = 44.dp, fontSize = 16.sp, onClick = { store.leaveBattle() })
        }
        Column(Modifier.weight(1f).padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val t = battle.timeLeft.toInt().coerceAtLeast(0)
            Text(
                if (battle.started) "${t / 60}:${(t % 60).toString().padStart(2, '0')}" else "部署阶段",
                style = uiTextStyle(17.sp, if (battle.started && t < 30) C.RED else C.GOLD, true),
                modifier = Modifier.textBacking(alpha = 0.55f, corner = 5, padH = 8, padV = 1)
            )
            Text(
                if (battle.started)
                    "我方 ${battle.units.size} · 敌建 ${battle.buildings.count { !it.dead }}"
                else
                    "已部署 ${battle.deployedCount} · 红区不可部署",
                color = C.TEXT_DIM, fontSize = 9.sp, maxLines = 1,
                modifier = Modifier.textBacking(alpha = 0.5f, corner = 4, padH = 6, padV = 1)
            )
        }
        if (battle.started) {
            RoundButton(
                if (store.battleSpeed >= 2f) "2x" else "1x",
                size = 44.dp, fontSize = 14.sp,
                onClick = { store.battleSpeed = if (store.battleSpeed >= 2f) 1f else 2f }
            )
        } else {
            RoundButton("驻", size = 44.dp, fontSize = 14.sp, onClick = { store.leaveBattle() })
        }
    }
}

@Composable
private fun BattleCanvas(
    store: GameStore,
    battle: BattleEngine,
    tm: TextMeasurer,
    context: Context,
    floaters: List<Floater>,
    selected: BeastType?,
    selectedBuildingId: Int?,
    invalidCell: Pair<Int, Int>?,
    invalidAt: Long,
    onTap: (Int, Int) -> Unit
) {
    // 镜头与基地页一致：双指缩放、单指拖动平移；点选部署与拖动由手势系统区分
    var camZoom by remember(battle) { mutableStateOf(1.2f) }
    var camPan by remember(battle) { mutableStateOf(Offset.Zero) }
    Canvas(
        Modifier.fillMaxSize()
            .pointerInput(battle) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val vp = Viewport.create(size.width.toFloat(), size.height.toFloat())
                    val candZoom = (camZoom * zoom)
                        .coerceIn(GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX)
                    val (visW, visH) = vp.visibleDesignSize(GameConfig.BATTLE_W, GameConfig.BATTLE_H, candZoom)
                    val pr = TerrainRenderer.BATTLE.plateRect
                    val cam = Camera(
                        candZoom,
                        camPan + vp.panDeltaForScreenDrag(pan, GameConfig.BATTLE_W, GameConfig.BATTLE_H)
                    ).clampedToBounds(
                        GameConfig.BATTLE_W, GameConfig.BATTLE_H,
                        GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX,
                        androidx.compose.ui.geometry.Rect(
                            pr.left + GameConfig.BATTLE_ORIGIN_X, pr.top + GameConfig.BATTLE_ORIGIN_Y,
                            pr.right + GameConfig.BATTLE_ORIGIN_X, pr.bottom + GameConfig.BATTLE_ORIGIN_Y
                        ), visW, visH
                    )
                    camZoom = cam.zoom
                    camPan = cam.pan
                }
            }
            .pointerInput(battle) {
            detectTapGestures { off ->
                val vp = Viewport.create(size.width.toFloat(), size.height.toFloat())
                val q = vp.screenToWorld(off.x, off.y, GameConfig.BATTLE_W, GameConfig.BATTLE_H)
                val world = vp.unapplyCamera(q, GameConfig.BATTLE_W, GameConfig.BATTLE_H, Camera(camZoom, camPan))
                val (fx, fy) = GameConfig.battleWorldToGridF(
                    world.x - GameConfig.BATTLE_ORIGIN_X,
                    world.y - GameConfig.BATTLE_ORIGIN_Y
                )
                val gx = fx.roundToInt()
                val gy = fy.roundToInt()
                if (gx in 0 until GameConfig.BATTLE_GRID_N && gy in 0 until GameConfig.BATTLE_GRID_N) onTap(gx, gy)
            }
        }
    ) {
        store.frame
        drawRect(Color(0xFF4F9448))
        val vp = Viewport.create(size.width, size.height)
        val cam = Camera(camZoom, camPan)
        // 可见矩形换算到战场中心原点坐标（地形视口裁剪）
        val visibleDesign = vp.visibleDesignRect(GameConfig.BATTLE_W, GameConfig.BATTLE_H, cam, size.width, size.height)
        val visible = androidx.compose.ui.geometry.Rect(
            visibleDesign.left - GameConfig.BATTLE_ORIGIN_X, visibleDesign.top - GameConfig.BATTLE_ORIGIN_Y,
            visibleDesign.right - GameConfig.BATTLE_ORIGIN_X, visibleDesign.bottom - GameConfig.BATTLE_ORIGIN_Y
        )
        withWorldCamera(vp, GameConfig.BATTLE_W, GameConfig.BATTLE_H, cam) {
            translate(GameConfig.BATTLE_ORIGIN_X, GameConfig.BATTLE_ORIGIN_Y) {
                drawBattleScene(store, battle, tm, context, visible, camZoom, floaters, selected, selectedBuildingId, invalidCell, invalidAt)
            }
        }
    }
}

private fun DrawScope.drawBattleScene(
    store: GameStore,
    battle: BattleEngine,
    tm: TextMeasurer,
    context: Context,
    visible: androidx.compose.ui.geometry.Rect,
    camZoom: Float,
    floaters: List<Floater>,
    selected: BeastType?,
    selectedBuildingId: Int?,
    invalidCell: Pair<Int, Int>?,
    invalidAt: Long
) {
    val battleT = battle.level.timeLimitSec - battle.timeLeft
    with(TerrainRenderer) { drawTerrainBack(context, TerrainRenderer.BATTLE, visible, camZoom) }
    if (!battle.started || selected != null) drawDeployRedZones(battle)
    selectedBuildingId?.let { id -> battle.buildings.firstOrNull { it.id == id && !it.dead } }?.let { b ->
        if (b.rangeCells > 0f) drawRangeCells(b)
    }

    val wallCells = battle.buildings
        .filter { it.type == BuildingType.WALL && !it.dead }
        .map { it.gx to it.gy }.toSet()
    for (b in battle.buildings.filter { !it.dead }.sortedBy { it.gy + it.gx }) {
        drawBattleBuilding(b, battleT, tm, context, b.id == selectedBuildingId, wallCells)
    }
    for (u in battle.units.sortedBy { it.gy + it.gx }) {
        drawBattleUnit(u, battleT, tm, context)
    }
    // 敌方机关俑营木石甲士（fix8：此前只参与战斗不绘制，玩家看不见拦截者）
    for (d in battle.defenders.filter { !it.dead }.sortedBy { it.gy + it.gx }) {
        drawBattleDefender(d, tm, context)
    }
    for (p in battle.projectiles) {
        drawCircle(Color(0xFFFFE082), radius = 5f, center = Offset(p.x, p.y))
        drawCircle(Color(0x88FFE082), radius = 10f, center = Offset(p.x, p.y))
    }

    with(TerrainRenderer) { drawTerrainFront(context, TerrainRenderer.BATTLE, visible, camZoom) }
    val now = System.currentTimeMillis()
    for (f in floaters) {
        val age = (now - f.bornAt) / 1000f
        val alpha = (1f - age / 0.9f).coerceIn(0f, 1f)
        val (txt, c) = when (f.kind) {
            BattleEngine.EventKind.HEAL -> "+${f.value.toInt()}" to C.GREEN
            BattleEngine.EventKind.SHIELD -> "护盾" to C.DEW
            BattleEngine.EventKind.BURN -> "灼烧" to Color(0xFFFF6A3D)
            else -> "-${f.value.toInt()}" to Color(0xFFFF9A9A)
        }
        drawWorldText(tm, txt, f.x, f.y - 58f - age * 30f, 14.sp, c.copy(alpha = alpha), true)
    }

    invalidCell?.let { (gx, gy) ->
        val age = (now - invalidAt) / 1000f
        if (age < 0.65f) {
            val alpha = (1f - age / 0.65f).coerceIn(0f, 1f)
            val (cx, cy) = GameConfig.battleGridToWorld(gx, gy)
            drawPath(battleCell(cx, cy), Color(0xCCFF4040).copy(alpha = alpha))
            drawPath(battleCell(cx, cy), Color(0xFFFF9090).copy(alpha = alpha), style = Stroke(3f))
        }
    }

    if (battle.result == null && (!battle.started || selected != null)) {
        val hint = if (selected != null) "点空地连续部署${GameConfig.beastConfig(selected).name} · 再点卡片取消"
        else "先点底部异兽卡，再点空地部署 · 点建筑查看射程"
        drawWorldTextBacked(tm, hint, 0f, 360f, 17.sp, C.GOLD, true)
    }
    if (store.battlePaused && battle.result == null) {
        drawRect(Color(0x66000000), topLeft = Offset(-1000f, -540f), size = Size(2000f, 1080f))
        drawWorldText(tm, "已暂停 · 点击战场继续", 0f, -20f, 34.sp, C.GOLD, true)
    }
}

private fun DrawScope.drawDeployRedZones(battle: BattleEngine) {
    val n = GameConfig.BATTLE_GRID_N
    for (b in battle.buildings) {
        if (b.dead) continue
        for (gy in (b.gy - 1).coerceAtLeast(0) until (b.gy + b.fh + 1).coerceAtMost(n)) {
            for (gx in (b.gx - 1).coerceAtLeast(0) until (b.gx + b.fw + 1).coerceAtMost(n)) {
                val (cx, cy) = GameConfig.battleGridToWorld(gx, gy)
                val inside = gx in b.gx until b.gx + b.fw && gy in b.gy until b.gy + b.fh
                drawPath(battleCell(cx, cy), if (inside) Color(0x55FF4040) else Color(0x33FF4040))
                drawPath(battleCell(cx, cy), Color(0x66FF6A6A), style = Stroke(1f))
            }
        }
    }
}

private fun DrawScope.drawRangeCells(b: BattleEngine.Building) {
    val n = GameConfig.BATTLE_GRID_N
    for (gy in 0 until n) for (gx in 0 until n) {
        if (hypot(gx - b.centerX, gy - b.centerY) <= b.rangeCells) {
            val (cx, cy) = GameConfig.battleGridToWorld(gx, gy)
            drawPath(battleCell(cx, cy), Color(0x2BFF9A3C))
        }
    }
    val (cx, cy) = GameConfig.battleGridToWorld(b.centerX, b.centerY)
    val rw = GameConfig.BATTLE_TILE_W * GameConfig.SQRT2 * b.rangeCells
    val rh = GameConfig.BATTLE_TILE_H * GameConfig.SQRT2 * b.rangeCells
    drawOval(
        Color(0xCCFF9A3C),
        topLeft = Offset(cx - rw / 2f, cy - rh / 2f),
        size = Size(rw, rh),
        style = Stroke(2.5f)
    )
}

private fun DrawScope.drawBattleBuilding(
    b: BattleEngine.Building,
    battleT: Float,
    tm: TextMeasurer,
    context: Context,
    selected: Boolean,
    wallCells: Set<Pair<Int, Int>> = emptySet()
) {
    val cfg = GameConfig.buildingConfig(b.type)
    val (cx, cy) = b.x to b.y
    val hw = GameConfig.BATTLE_TILE_W * (b.fw + b.fh) / 4f
    val hh = GameConfig.BATTLE_TILE_H * (b.fw + b.fh) / 4f
    val jx = if (b.hitFlash > 0f) 3f * b.hitFlash * sin(battleT * 45f + b.id * 2.17f) else 0f
    val jy = if (b.hitFlash > 0f) 3f * b.hitFlash * cos(battleT * 38f + b.id * 1.61f) else 0f
    val (overX, overY) = GameConfig.slabOverhang(hw)
    val slab = Path().apply {
        moveTo(cx, cy - hh - overY)
        lineTo(cx + hw + overX, cy)
        lineTo(cx, cy + hh + overY)
        lineTo(cx - hw - overX, cy)
        close()
    }
    drawPath(slab, if (selected) Color(0x66D9B36A) else Color(0x50443626))
    drawPath(slab, if (selected) C.GOLD else Color(0x66352818), style = Stroke(2f))

    // fix15 对齐占地 + fix16 城墙墙体锚点/朝向镜像（同基地页口径）
    val draw = GameConfig.buildingArtDraw(cfg.art, hw * 2f)
    val artW = draw.artW
    val flip = b.type == BuildingType.WALL &&
        GameConfig.wallFlipX(wallCells, b.gx, b.gy)
    val dx = if (flip) -draw.dx else draw.dx
    val dy = draw.dy
    val img = ArtAssets.buildingIso(context, cfg.art)
    val artH = if (img != null) artW * img.height / img.width else artW * 0.62f
    if (img != null) {
        withTransform({
            translate(cx + dx + jx, cy + hh + dy + jy)
            scale((if (flip) -artW else artW) / img.width, artH / img.height, Offset.Zero)
            translate(-img.width / 2f, -img.height.toFloat())
        }) {
            drawImage(img)
        }
    } else {
        drawRoundRect(
            buildingColor(b.type),
            topLeft = Offset(cx + dx + jx - artW / 2f, cy + hh + dy + jy - artH),
            size = Size(artW, artH),
            cornerRadius = CornerRadius(8f)
        )
    }
    if (b.burnLeft > 0f) drawCircle(Color(0x88FF6A3D), radius = 20f, center = Offset(cx, cy - artH + 20f))
    val hpBarImg = ArtAssets.ui(context, "hp_bar")
    drawUiBarWorld(hpBarImg, cx, cy - hh - artH - 16f, 72f, 18f, (b.hp / b.maxHp).coerceIn(0f, 1f))
    if (selected) {
        val mode = when (cfg.airGround) {
            GameConfig.AirGround.AIR -> "仅空军"
            GameConfig.AirGround.GROUND -> "仅地面"
            GameConfig.AirGround.BOTH -> "无差别"
        }
        drawWorldTextBacked(tm, "${cfg.name} Lv.${b.level} · $mode", cx, cy - hh - artH - 48f, 14.sp, C.GOLD, true)
    }
}

private fun DrawScope.drawBattleUnit(u: BattleEngine.Unit, battleT: Float, tm: TextMeasurer, context: Context) {
    val cfg = GameConfig.beastConfig(u.type)
    val lift = if (u.flying) 22f else 0f
    drawCircle(Color(0x33000000), radius = if (u.flying) 13f else 18f, center = Offset(u.x, u.y + 12f))
    val img = ArtAssets.beast(context, cfg.art)
    if (img != null) {
        val w = 82f
        // S12 免费动画：逻辑状态→动画状态→自研骨骼切片绘制（失败回退整图精灵）
        val animState = AnimationStateMapper.fromBattle(u.state, u.dead, u.hitFlash)
        val pose = CreaturePoseSolver.solve(
            animState, battleT + u.id * 0.37f, u.stateTime,
            attackPhase = (u.attackAnimT / 1.0f).coerceIn(0f, 1f),
            hitFlash = u.hitFlash, flying = u.flying
        )
        val pop = if (u.state == BattleEngine.UnitState.Spawn) {
            0.3f + 0.7f * (u.stateTime / 0.25f).coerceIn(0f, 1f)
        } else pose.pop
        val rig = CreatureRigs.of(u.type)
        // 攻击片段与 attackAnimT（0..1 攻击周期）对齐，命中帧落在片段打击点
        val clipTime = when (animState) {
            CreatureAnimationState.ATTACK, CreatureAnimationState.SKILL ->
                u.attackAnimT.coerceIn(0f, 1f) * rig.clipFor(animState).duration
            else -> u.stateTime
        }
        val drawn = drawBeastRig(
            ArtAssets.beastParts(context, cfg.art, rig.parts.map { it.bone }), u.x, u.y - lift, w, battleT + u.id * 0.37f,
            facing = if (cfg.artFacesRight) -u.facing else u.facing,
            state = animState, stateTime = u.stateTime, rig = rig,
            alpha = if (animState == CreatureAnimationState.DEATH) 1f else pose.alpha,
            flash = pose.flashAlpha, pop = pop, clipTime = clipTime
        )
        if (!drawn) {
            drawBeast(
                img, u.x, u.y - lift, w, battleT + u.id * 0.37f,
                facing = if (cfg.artFacesRight) -u.facing else u.facing,
                breathAmp = pose.breathAmp,
                bobAmp = pose.bobAmp, bobHz = pose.bobHz,
                pop = pop, leanDeg = pose.leanDeg, lunge = pose.lunge,
                flashAlpha = pose.flashAlpha, alpha = pose.alpha
            )
        }
    } else {
        drawCircle(beastColor(u.type), radius = 17f, center = Offset(u.x, u.y - lift))
        drawWorldText(tm, beastChar(u.type), u.x, u.y - lift - 10f, 14.sp, Color.White, true)
    }
    if (u.shield > 0f) drawCircle(C.DEW, radius = 22f, center = Offset(u.x, u.y - lift), style = Stroke(2.5f))
    val hpBarImg = ArtAssets.ui(context, "hp_bar")
    drawUiBarWorld(hpBarImg, u.x, u.y - lift - 92f, 48f, 12f, (u.hp / u.maxHp).coerceIn(0f, 1f))
}

/** 木石甲士/镇岳巨灵：优先画建模素材（unit_jiashi/unit_juling），缺图回退色块+字 */
private fun DrawScope.drawBattleDefender(d: BattleEngine.Unit, tm: TextMeasurer, context: Context) {
    val w = if (d.isGiant) 92f else 58f
    val img = ArtAssets.unit(context, if (d.isGiant) "juling" else "jiashi")
    drawCircle(Color(0x33000000), radius = w * 0.36f, center = Offset(d.x, d.y + 12f))
    if (img != null) {
        val h = w * img.height / img.width
        withTransform({
            translate(d.x, d.y + 14f)
            scale(w / img.width, h / img.height, Offset.Zero)
            translate(-img.width / 2f, -img.height.toFloat())
        }) { drawImage(img) }
        if (d.hitFlash > 0f) drawCircle(Color(0x55FFFFFF), radius = w * 0.4f, center = Offset(d.x, d.y - h / 2f + 12f))
        if (d.shield > 0f) drawCircle(C.DEW, radius = w * 0.52f, center = Offset(d.x, d.y - h / 2f + 12f), style = Stroke(2.5f))
        val hpBarImg = ArtAssets.ui(context, "hp_bar")
        drawUiBarWorld(hpBarImg, d.x, d.y - h - 2f, 48f, 12f, (d.hp / d.maxHp).coerceIn(0f, 1f))
        return
    }
    val bw = if (d.isGiant) 62f else 40f
    val bh = if (d.isGiant) 74f else 50f
    drawRoundRect(
        if (d.hitFlash > 0f) Color(0xFFB8C4C9) else Color(0xFF5E737C),
        topLeft = Offset(d.x - bw / 2f, d.y - bh + 12f),
        size = Size(bw, bh),
        cornerRadius = CornerRadius(8f)
    )
    drawWorldText(tm, if (d.isGiant) "巨" else "甲", d.x, d.y - bh / 2f, if (d.isGiant) 24.sp else 17.sp, Color.White, true)
    val hpBarImg = ArtAssets.ui(context, "hp_bar")
    drawUiBarWorld(hpBarImg, d.x, d.y - bh - 6f, 48f, 12f, (d.hp / d.maxHp).coerceIn(0f, 1f))
}

private fun battleCell(cx: Float, cy: Float): Path = Path().apply {
    moveTo(cx, cy - GameConfig.BATTLE_TILE_H / 2f)
    lineTo(cx + GameConfig.BATTLE_TILE_W / 2f, cy)
    lineTo(cx, cy + GameConfig.BATTLE_TILE_H / 2f)
    lineTo(cx - GameConfig.BATTLE_TILE_W / 2f, cy)
    close()
}

@Composable
private fun DeployTray(
    store: GameStore,
    battle: BattleEngine,
    selected: BeastType?,
    onSelect: (BeastType) -> Unit,
    onStart: () -> Unit
) {
    store.frame
    Row(
        Modifier.fillMaxWidth().height(92.dp).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (type in BeastType.entries) {
                val cfg = GameConfig.beastConfig(type)
                val bs = store.state.beast(type)
                val can = battle.canDeploy(type)
                val unlocked = GameConfig.isBeastUnlocked(store.state, type)
                val bmp = ArtAssets.beast(LocalContext.current, cfg.art)
                val cardImg = ArtAssets.ui(LocalContext.current, "card")
                Box(Modifier.width(70.dp).fillMaxHeight()) {
                    if (cardImg != null) {
                        NineSliceImage(
                            cardImg, SLICE_CARD, Modifier.fillMaxSize(),
                            colorFilter = if (unlocked && can) null else uiGrayFilter,
                            alpha = if (unlocked && can) 1f else 0.55f
                        )
                    }
                    Column(
                        Modifier.fillMaxSize().clickable(enabled = can) { onSelect(type) }.padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp, contentDescription = null, modifier = Modifier.size(32.dp),
                                    colorFilter = if (unlocked) null else uiGrayFilter,
                                    alpha = if (unlocked) 1f else 0.6f
                                )
                            } else {
                                Text(beastChar(type), color = C.TEXT, fontSize = 14.sp)
                            }
                        }
                        Text(cfg.name, color = if (unlocked) C.TEXT else C.TEXT_DIM, fontSize = 9.sp, maxLines = 1)
                        Text(
                            when (cfg.targetPref) {
                                GameConfig.TargetPref.DEFENSE -> "优先塔"
                                GameConfig.TargetPref.RESOURCE -> "优先资源"
                                GameConfig.TargetPref.FOLLOW_ALLY -> "跟随友军"
                                GameConfig.TargetPref.NEAREST -> "最近目标"
                            },
                            color = if (can) C.GOLD else C.TEXT_DIM, fontSize = 8.sp, maxLines = 1
                        )
                        Text(
                            if (!unlocked) "未解锁" else "露${cfg.trainDew}·存${bs.count}·人口${cfg.housingSpace}",
                            color = if (can) C.DEW else C.TEXT_DIM, fontSize = 8.sp, maxLines = 1
                        )
                    }
                    if (!can) {
                        Box(Modifier.fillMaxSize().background(Color(0x55000000)).clickable { store.showToast("无法部署${cfg.name}") })
                    }
                    if (type == selected && can) {
                        Box(Modifier.fillMaxSize().background(Color(0x33FFD76A)))
                    }
                }
            }
        }
        if (!battle.started) {
            UiButton(
                "开战", UiBtnStyle.PRIMARY,
                enabled = battle.deployedCount > 0,
                onClick = onStart,
                width = 92.dp, height = 60.dp, fontSize = 17.sp,
                modifier = Modifier.padding(start = 8.dp)
            )
        } else {
            UiButton(
                "结束战斗", UiBtnStyle.SECONDARY,
                onClick = { battle.endBattle() },
                width = 92.dp, height = 60.dp, fontSize = 16.sp,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

@Composable
private fun ResultOverlay(store: GameStore, r: BattleEngine.BattleResult) {
    Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
        UiPanel(Modifier.width(540.dp)) {
            Text(
                if (r.won) "战 斗 胜 利" else "战 斗 失 败",
                style = uiTextStyle(22.sp, if (r.won) C.GOLD else C.RED, true),
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            StarsBadge(r.stars, locked = !r.won, modifier = Modifier.align(Alignment.CenterHorizontally), height = 30.dp)
            Spacer(Modifier.height(4.dp))
            Text(
                "摧毁建筑 ${r.destroyed}  部署 ${r.deployed}  阵亡 ${r.lost}",
                color = C.TEXT, fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text("战利品来源", style = uiTextStyle(14.sp, C.TEXT, true))
            if (r.lootEntries.isEmpty()) {
                Text("未摧毁资源建筑，无资源战利品", color = C.TEXT_DIM, fontSize = 12.sp)
            } else {
                for (entry in r.lootEntries) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(
                            if (entry.type == BuildingType.TOWN_HALL) entry.source
                            else "${entry.source} Lv.${entry.level}",
                            color = if (entry.type == BuildingType.TOWN_HALL) C.GOLD else C.TEXT,
                            fontSize = 12.sp, modifier = Modifier.weight(1f)
                        )
                        Text(resStr(entry.amount), color = C.JADE, fontSize = 12.sp)
                    }
                }
            }
            Text(
                "合计：${resStr(r.reward)}",
                color = C.GOLD, fontSize = 14.sp,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp), textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))
            UiButton(
                "返回战役", UiBtnStyle.PRIMARY,
                onClick = { store.leaveBattle() },
                width = 200.dp, height = 52.dp, fontSize = 16.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}

