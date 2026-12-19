package com.shanhai.tribe.ui.battle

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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.engine.BattleEngine
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.render.SpriteDraw.drawBeast
import com.shanhai.tribe.core.render.Viewport
import com.shanhai.tribe.core.render.drawBgCover
import com.shanhai.tribe.core.render.drawWorldText
import com.shanhai.tribe.core.render.drawWorldTextBacked
import com.shanhai.tribe.core.render.withWorld
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.GameStore
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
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
    val floaters = remember { mutableStateListOf<Floater>() }
    /** HUD 占位带（窗口像素）：战斗世界适配进两者之间的可视带，避免被遮挡 */
    var hudBottomPx by remember { mutableStateOf(Float.NaN) }
    var trayTopPx by remember { mutableStateOf(Float.NaN) }

    LaunchedEffect(store.frame) {
        if (store.battleFx.isNotEmpty()) {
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
        // 游戏画布铺满全屏（含系统栏区域），世界坐标经统一 Viewport 等比映射，
        // 并适配进 HUD 与部署托盘之间的可视带
        BattleCanvas(store, battle, tm, context, floaters, selected, hudBottomPx, trayTopPx) { vx ->
            if (store.battlePaused) {
                store.battlePaused = false
                return@BattleCanvas
            }
            // 点击部署：优先部署已选兵种，其次按阵型顺序（先锋→中坚→后阵），最后回退任意可部署
            val type = selected?.takeIf { battle.canDeploy(it) }
                ?: store.state.formation.firstOrNull { it != null && battle.canDeploy(it) }
                ?: BeastType.entries.firstOrNull { battle.canDeploy(it) }
            if (type != null && store.deploy(type, vx)) {
                if (battle.canDeploy(type)) selected = type else selected = null
            }
        }
        // HUD 层：避开系统栏（手势条/刘海）+ 四边安全边距
        BoxWithConstraints(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = maxWidth * 0.05f, vertical = maxHeight * 0.02f)
            ) {
                Box(Modifier.onGloballyPositioned { hudBottomPx = it.boundsInWindow().bottom }) {
                    BattleHud(store, battle)
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.onGloballyPositioned { trayTopPx = it.boundsInWindow().top }) {
                    DeployTray(store, battle, selected) { selected = it }
                }
            }
        }
        battle.result?.let { ResultOverlay(store, it) }
    }
}

// ---------------- 顶部 HUD：暂停 / 倒计时+星级 / 速度 ----------------

@Composable
private fun BattleHud(store: GameStore, battle: BattleEngine) {
    // BoxWithConstraints 子组合不会随父级重组合，需在此直接订阅帧状态驱动 HUD 刷新
    store.frame
    Row(
        Modifier.fillMaxWidth().height(56.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RoundButton(
            if (store.battlePaused) "续" else "暂",
            size = 44.dp, fontSize = 16.sp,
            onClick = { store.battlePaused = !store.battlePaused }
        )
        Column(Modifier.weight(1f).padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val t = battle.timeLeft.toInt().coerceAtLeast(0)
            Text(
                "${t / 60}:${(t % 60).toString().padStart(2, '0')}",
                style = uiTextStyle(16.sp, if (t < 30) C.RED else C.TEXT, true),
                modifier = Modifier.textBacking(alpha = 0.5f, corner = 5, padH = 6, padV = 1)
            )
            Text(
                "灵露 ${battle.dew.toInt()} · 我方 ${battle.units.size} · 敌建 ${battle.buildings.count { !it.dead }} · 剩时≥40%二星，少阵亡三星",
                color = C.TEXT_DIM, fontSize = 9.sp, maxLines = 1,
                modifier = Modifier.textBacking(alpha = 0.5f, corner = 4, padH = 6, padV = 1)
            )
        }
        RoundButton(
            if (store.battleSpeed >= 2f) "2x" else "1x",
            size = 44.dp, fontSize = 14.sp,
            onClick = { store.battleSpeed = if (store.battleSpeed >= 2f) 1f else 2f }
        )
    }
}

// ---------------- 战斗画布 ----------------

@Composable
private fun BattleCanvas(
    store: GameStore,
    battle: BattleEngine,
    tm: TextMeasurer,
    context: Context,
    floaters: List<Floater>,
    selected: BeastType?,
    hudBottomPx: Float,
    trayTopPx: Float,
    onTap: (Float) -> Unit
) {
    Canvas(
        // pointerInput 的块在首帧创建时捕获 inset（此时为 NaN）；必须把 inset 列入键，
        // 布局测量完成后重启手势块，否则点击会按无 HUD 带的旧映射换算而落空
        Modifier.fillMaxSize().pointerInput(battle, hudBottomPx, trayTopPx) {
            detectTapGestures { off ->
                val vp = Viewport.create(size.width.toFloat(), size.height.toFloat())
                val w = vp.screenToWorld(
                    off.x, off.y, GameConfig.BATTLE_W, GameConfig.BATTLE_H,
                    topInsetOf(vp, hudBottomPx),
                    bottomInsetOf(vp, size.height.toFloat(), trayTopPx)
                )
                if (w.x <= GameConfig.DEPLOY_X_MAX) onTap(w.x)
            }
        }
    ) {
        val vp = Viewport.create(size.width, size.height)
        // 背景图先按 Crop 铺满整个画布，覆盖宽高比适配留下的两侧 letterbox 带（不露黑）
        val chapter = GameConfig.levelConfig(store.battleLevelId).chapter
        ArtAssets.background(context, GameConfig.chapterBg(chapter))?.let { drawBgCover(it) }
        val topInset = topInsetOf(vp, hudBottomPx)
        val bottomInset = bottomInsetOf(vp, size.height, trayTopPx)
        withWorld(vp, GameConfig.BATTLE_W, GameConfig.BATTLE_H, topInset, bottomInset) {
            drawBattleScene(store, battle, vp, tm, context, floaters, selected, topInset, bottomInset)
        }
    }
}

private fun topInsetOf(vp: Viewport, hudBottomPx: Float): Float =
    hudBottomPx.takeUnless { it.isNaN() }?.div(vp.scale) ?: 0f

private fun bottomInsetOf(vp: Viewport, canvasH: Float, trayTopPx: Float): Float =
    trayTopPx.takeUnless { it.isNaN() }?.let { (canvasH - it) / vp.scale } ?: 0f

private fun DrawScope.drawBattleScene(
    store: GameStore,
    battle: BattleEngine,
    vp: Viewport,
    tm: TextMeasurer,
    context: Context,
    floaters: List<Floater>,
    selected: BeastType?,
    topInset: Float,
    bottomInset: Float
) {
    // 在绘制块内订阅帧状态：Canvas 仅在绘制块读取的快照状态变化时重绘
    store.frame
    // 章节背景：地面线在素材 82% 高度处，对齐世界 BATTLE_GROUND
    val chapter = GameConfig.levelConfig(store.battleLevelId).chapter
    val bg = ArtAssets.background(context, GameConfig.chapterBg(chapter))
    if (bg != null) {
        val k = GameConfig.BATTLE_GROUND / (bg.height * 0.82f)
        withTransform({
            translate((GameConfig.BATTLE_W - bg.width * k) / 2f, 0f)
            scale(k, k, Offset.Zero)
        }) {
            drawImage(bg)
        }
    } else {
        drawRect(
            Brush.verticalGradient(listOf(Color(0xFF3A5870), Color(0xFF24384A))),
            size = Size(GameConfig.BATTLE_W, GameConfig.BATTLE_GROUND)
        )
        val m = Path().apply {
            moveTo(0f, GameConfig.BATTLE_GROUND)
            lineTo(380f, 420f); lineTo(760f, GameConfig.BATTLE_GROUND)
            lineTo(1300f, 380f); lineTo(GameConfig.BATTLE_W, GameConfig.BATTLE_GROUND)
            close()
        }
        drawPath(m, Color(0xFF22323F))
    }
    // 地面
    drawRect(C.GROUND, topLeft = Offset(0f, GameConfig.BATTLE_GROUND), size = Size(GameConfig.BATTLE_W, GameConfig.BATTLE_H - GameConfig.BATTLE_GROUND))
    drawRect(C.GROUND_DARK, topLeft = Offset(0f, GameConfig.BATTLE_GROUND + 26f), size = Size(GameConfig.BATTLE_W, GameConfig.BATTLE_H - GameConfig.BATTLE_GROUND - 26f))
    // 部署区
    drawRect(C.DEPLOY_ZONE, topLeft = Offset(0f, 0f), size = Size(GameConfig.DEPLOY_X_MAX, GameConfig.BATTLE_H))
    // 敌方建筑（贴图，脚底锚点，血条 ui_hp_bar 悬浮头顶）
    val hpBarImg = ArtAssets.ui(context, "hp_bar")
    val battleT = battle.level.timeLimitSec - battle.timeLeft
    for (b in battle.buildings) {
        if (b.dead) continue
        val w = if (b.type == BuildingType.TOWN_HALL) 110f else 74f
        // 受击抖动：±3 世界像素，id 做相位（不用 Random）
        val jx = if (b.hitFlash > 0f) 3f * b.hitFlash * sin(battleT * 45f + b.id * 2.17f) else 0f
        val jy = if (b.hitFlash > 0f) 3f * b.hitFlash * cos(battleT * 38f + b.id * 1.61f) else 0f
        // 待机光效：alpha 微脉冲 ≤±5%，id 相位错开各栋
        val glow = 1f + 0.05f * sin(battleT * 1.2f + b.id * 0.7f)
        val img = ArtAssets.building(context, GameConfig.buildingConfig(b.type).art)
        if (img != null) {
            withTransform({
                translate(b.x + jx, b.y + jy)
                scale(w / img.width, w / img.height, Offset.Zero)
                translate(-img.width / 2f, -img.height.toFloat())
            }) {
                drawImage(img, alpha = glow)
            }
        } else {
            drawRect(buildingColor(b.type), topLeft = Offset(b.x + jx - w / 2, b.y + jy - 70f), size = Size(w, 70f))
            val roof = Path().apply {
                moveTo(b.x + jx - w / 2 - 10f, b.y + jy - 68f); lineTo(b.x + jx, b.y + jy - 92f); lineTo(b.x + jx + w / 2 + 10f, b.y + jy - 68f); close()
            }
            drawPath(roof, buildingColor(b.type).copy(alpha = 0.75f))
        }
        // 灼烧
        if (b.burnLeft > 0) drawCircle(Color(0x88FF6A3D), radius = 22f, center = Offset(b.x, b.y - w + 20f))
        // 血条（贴图按比例裁剪）
        val hpRatio = (b.hp / b.maxHp).coerceIn(0f, 1f)
        drawUiBarWorld(hpBarImg, b.x, b.y - w - 34f, 64f, 18f, hpRatio)
        if (b.type == BuildingType.TOWN_HALL) {
            drawWorldTextBacked(tm, "大殿", b.x, b.y + 22f, 13.sp, C.GOLD, true)
        }
    }
    // 异兽单位（贴图，脚底锚点，朝左翻转，血条 ui_hp_bar 悬浮头顶）
    // 血条高度换算：世界单位 = 4 屏幕像素 / 复合缩放，保证渲染后恒为 4px
    val barH = 4f / (vp.scale * vp.fit(GameConfig.BATTLE_W, GameConfig.BATTLE_H, topInset, bottomInset).scale)
    for (u in battle.units) {
        drawCircle(Color(0x33000000), radius = 17f, center = Offset(u.x, u.y + 16f))
        val img = ArtAssets.beast(context, GameConfig.beastConfig(u.type).art)
        if (img != null) {
            drawBeastSprite(img, u, battleT)
        } else {
            val color = beastColor(u.type)
            drawCircle(color, radius = 16f, center = Offset(u.x, u.y))
            drawCircle(Color(0xFF20303F), radius = 16f, center = Offset(u.x, u.y), style = androidx.compose.ui.graphics.drawscope.Stroke(2.4f))
            drawWorldText(tm, beastChar(u.type), u.x, u.y - 9f, 13.sp, Color.White, true)
        }
        if (u.shield > 0f) drawCircle(C.DEW, radius = 20f, center = Offset(u.x, u.y), style = androidx.compose.ui.graphics.drawscope.Stroke(2.5f))
        val hpRatio = (u.hp / u.maxHp).coerceIn(0f, 1f)
        if (hpBarImg != null) {
            drawUiBarWorld(hpBarImg, u.x, u.y - 88f, 46f, 12f, hpRatio)
        } else {
            drawRect(C.HP_BG, topLeft = Offset(u.x - 16f, u.y - 26f), size = Size(32f, barH))
            drawRect(C.HP, topLeft = Offset(u.x - 16f, u.y - 26f), size = Size(32f * hpRatio, barH))
        }
    }
    // 弹道
    for (p in battle.projectiles) {
        drawCircle(Color(0xFFFFE082), radius = 5f, center = Offset(p.x, p.y))
        drawCircle(Color(0x88FFE082), radius = 9f, center = Offset(p.x, p.y))
    }
    // 飘字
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
        drawWorldText(tm, txt, f.x, f.y - 46f - age * 30f, 13.sp, c.copy(alpha = alpha), true)
    }
    // 部署引导
    if (battle.result == null && !store.battlePaused) {
        val hint = if (selected != null)
            "点击左侧部署区，派出${GameConfig.beastConfig(selected).name}"
        else "点击左侧部署区派出异兽（自动选择可部署兵种）"
        drawWorldText(tm, hint, GameConfig.DEPLOY_X_MAX / 2f, 120f, 15.sp, C.GOLD, true)
    }
    // 暂停遮罩
    if (store.battlePaused && battle.result == null) {
        drawRect(Color(0x66000000), size = Size(GameConfig.BATTLE_W, GameConfig.BATTLE_H))
        drawWorldText(tm, "已暂停 · 点击战场继续", GameConfig.BATTLE_W / 2f, GameConfig.BATTLE_H / 2f, 36.sp, C.GOLD, true)
    }
}

// ---------------- 异兽贴图 ----------------

/** 脚底锚点绘制异兽贴图：呼吸 / 行进起伏 / 蓄力后仰 / 前冲 / 受击闪白，朝左时水平翻转（共享实现 SpriteDraw） */
private fun DrawScope.drawBeastSprite(
    img: androidx.compose.ui.graphics.ImageBitmap,
    u: BattleEngine.Unit,
    battleT: Float
) {
    val w = 80f
    val march = u.state == BattleEngine.UnitState.March
    // 出场缩放
    val pop = if (u.state == BattleEngine.UnitState.Spawn) {
        0.3f + 0.7f * (u.stateTime / 0.25f).coerceIn(0f, 1f)
    } else 1f
    // 蓄力后仰 8°（Windup 0-0.3）
    val lean = if (u.state == BattleEngine.UnitState.Windup) {
        8f * (u.attackAnimT / 0.3f).coerceIn(0f, 1f)
    } else 0f
    // 前冲 20 世界像素（Hit 0.3-0.5）→ 回位（Recover 0.5-1.0）
    val lunge = when {
        u.state == BattleEngine.UnitState.Hit && u.attackAnimT >= 0.3f ->
            20f * ((u.attackAnimT - 0.3f) / 0.2f).coerceIn(0f, 1f)
        u.state == BattleEngine.UnitState.Recover ->
            20f * (1f - (u.attackAnimT - 0.5f) / 0.5f).coerceIn(0f, 1f)
        else -> 0f
    }
    drawBeast(
        img, u.x, u.y, w, battleT,
        facing = u.facing,
        bobAmp = if (march) 2f else 0f,
        pop = pop,
        leanDeg = lean,
        lunge = lunge,
        flashAlpha = u.hitFlash * 0.7f
    )
}

// ---------------- 部署托盘（高 88dp）：ui_card + 冷却遮罩 + 撤退 ----------------

@Composable
private fun DeployTray(store: GameStore, battle: BattleEngine, selected: BeastType?, onSelect: (BeastType) -> Unit) {
    store.frame
    Row(
        Modifier.fillMaxWidth().height(88.dp).padding(vertical = 4.dp),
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
                Box(Modifier.width(64.dp).fillMaxHeight()) {
                    if (cardImg != null) {
                        NineSliceImage(
                            cardImg, SLICE_CARD, Modifier.fillMaxSize(),
                            colorFilter = if (unlocked && can) null else uiGrayFilter,
                            alpha = if (unlocked && can) 1f else 0.6f
                        )
                    }
                    Column(
                        Modifier.fillMaxSize().clickable(enabled = can) { onSelect(type) }.padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp, contentDescription = null, modifier = Modifier.size(30.dp),
                                    colorFilter = if (unlocked) null else uiGrayFilter,
                                    alpha = if (unlocked) 1f else 0.6f
                                )
                            } else {
                                Text(beastChar(type), color = if (unlocked) androidx.compose.ui.graphics.Color.White else C.TEXT_DIM, fontSize = 14.sp)
                            }
                        }
                        Text(
                            cfg.name,
                            color = if (unlocked) C.TEXT else C.TEXT_DIM,
                            fontSize = 9.sp, maxLines = 1,
                            modifier = Modifier.textBacking(alpha = 0.5f, corner = 4, padH = 4, padV = 1)
                        )
                        Text(
                            if (!unlocked) "未解锁" else "露${cfg.trainDew}·存${bs.count}",
                            color = if (can) C.DEW else C.TEXT_DIM,
                            fontSize = 8.sp, maxLines = 1,
                            modifier = Modifier.textBacking(alpha = 0.5f, corner = 4, padH = 4, padV = 1)
                        )
                    }
                    // 冷却遮罩：不可部署时加深
                    if (!can) {
                        Box(
                            Modifier.fillMaxSize().background(Color(0x66000000))
                                .clickable { store.showToast("无法部署${cfg.name}") }
                        )
                    }
                    if (type == selected && can) {
                        Box(Modifier.fillMaxSize().background(Color(0x22FFFFFF)))
                    }
                }
            }
        }
        UiButton(
            "撤退", UiBtnStyle.SECONDARY,
            onClick = { store.leaveBattle() },
            width = 96.dp, height = 56.dp, fontSize = 15.sp,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

// ---------------- 结算 ----------------

@Composable
private fun ResultOverlay(store: GameStore, r: BattleEngine.BattleResult) {
    Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
        UiPanel(Modifier.width(430.dp)) {
            Text(
                if (r.won) "战 斗 胜 利" else "战 斗 失 败",
                style = uiTextStyle(22.sp, if (r.won) C.GOLD else C.RED, true),
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))
            StarsBadge(r.stars, locked = !r.won, modifier = Modifier.align(Alignment.CenterHorizontally), height = 30.dp)
            Spacer(Modifier.height(4.dp))
            Text(
                "摧毁建筑 ${r.destroyed}  部署 ${r.deployed}  阵亡 ${r.lost}",
                color = C.TEXT, fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
            )
            if (r.won) {
                Text(
                    "战利品：${resStr(r.reward)}",
                    color = C.JADE, fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp), textAlign = TextAlign.Center
                )
            }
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
