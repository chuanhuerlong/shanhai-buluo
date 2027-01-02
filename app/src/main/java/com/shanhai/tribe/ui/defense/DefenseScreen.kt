package com.shanhai.tribe.ui.defense

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.engine.DefenseEngine
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.render.Camera
import com.shanhai.tribe.core.render.Viewport
import com.shanhai.tribe.core.render.visibleDesignRect
import com.shanhai.tribe.core.render.visibleDesignSize
import com.shanhai.tribe.core.render.SpriteDraw.drawBeast
import com.shanhai.tribe.ui.animation.AnimationStateMapper
import com.shanhai.tribe.ui.animation.BuildingAnimation
import com.shanhai.tribe.ui.animation.CreatureAnimationState
import com.shanhai.tribe.ui.animation.CreaturePoseSolver
import com.shanhai.tribe.ui.animation.CreatureRigs
import com.shanhai.tribe.ui.animation.drawBeastRig
import com.shanhai.tribe.ui.base.TerrainRenderer
import com.shanhai.tribe.core.render.panDeltaForScreenDrag
import com.shanhai.tribe.core.render.unapplyCamera
import com.shanhai.tribe.core.render.withWorldCamera
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.component.UiBtnStyle
import com.shanhai.tribe.ui.component.UiButton
import com.shanhai.tribe.ui.component.UiPanel
import com.shanhai.tribe.ui.component.uiTextStyle
import com.shanhai.tribe.ui.resStr
import com.shanhai.tribe.ui.theme.C
import com.shanhai.tribe.ui.theme.buildingColor
import kotlin.math.roundToInt

/**
 * 防守界面：俯视网格呈现玩家自己的基地布局，兽潮自边缘进攻。
 * 点选底部守卫卡后点地图部署（与进攻共用异兽池，受统御值上限约束）；
 * 敌方单位带红圈标记，守卫带绿圈。
 */
@Composable
fun DefenseScreen(store: GameStore) {
    store.frame
    val context = LocalContext.current
    val engine = store.defense
    var selected by remember { mutableStateOf<BeastType?>(null) }

    Box(Modifier.fillMaxSize().background(C.BG_DEEP)) {
        if (engine == null) {
            Text(
                "无进行中的防守战",
                color = C.TEXT,
                modifier = Modifier.align(Alignment.Center)
            )
            return@Box
        }
        DefenseCanvas(store, engine) { gx, gy ->
            val type = selected
            if (type != null) store.deployGuard(type, gx, gy)
        }
        Column(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // 顶部信息条
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${engine.festival.name}兽潮 · ${DefenseConfig.dateLabel(engine.festivalYear, engine.festival.day)}",
                    style = uiTextStyle(16.sp, C.GOLD, true),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "兽潮剩余 ${engine.enemiesRemaining}/${engine.totalEnemies}　" +
                        "统御(人口) ${engine.commandUsed()}/${engine.commandCap}　" +
                        "时间 ${engine.timeLeft.toInt()}s",
                    color = C.TEXT, fontSize = 13.sp
                )
            }
            if (engine.festival.winter) {
                Text("寒潮：防御塔攻速降低", color = C.DEW, fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
            // 底部：守卫部署卡 + 开始/倍速
            if (engine.result == null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (type in BeastType.entries) {
                            val count = store.state.beast(type).count
                            val unlocked = GameConfig.isBeastUnlocked(store.state, type)
                            if (!unlocked && count <= 0) continue
                            val cfg = GameConfig.beastConfig(type)
                            // 统御按人口计：每只守卫占 housingSpace 点统御
                            val cost = cfg.housingSpace
                            val enabled = engine.canDeploy(type)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected == type) C.GOLD else C.PANEL_LIGHT,
                                modifier = Modifier.width(86.dp)
                                    .clickable { selected = if (selected == type) null else type }
                            ) {
                                Column(
                                    Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        cfg.name,
                                        color = if (selected == type) C.INK else C.TEXT,
                                        fontSize = 13.sp, maxLines = 1
                                    )
                                    Text(
                                        "池中 $count · 人口$cost",
                                        color = when {
                                            selected == type -> C.INK
                                            enabled -> C.TEXT_DIM
                                            else -> C.HP
                                        },
                                        fontSize = 10.sp, maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    // 无开始防守按钮：征兆结束自动开打，这里只有倍速
                    UiButton(
                        if (store.defenseSpeed > 1f) "2x" else "1x", UiBtnStyle.SECONDARY,
                        onClick = { store.defenseSpeed = if (store.defenseSpeed > 1f) 1f else 2f },
                        width = 70.dp, height = 52.dp, fontSize = 16.sp
                    )
                }
                val poolTotal = BeastType.entries.sumOf { store.state.beast(it).count }
                Text(
                    when {
                        selected != null -> "已选${GameConfig.beastConfig(selected!!).name}，点地图空地部署"
                        poolTotal <= 0 -> "异兽池是空的——没有训练异兽，只能靠防御塔硬扛"
                        !engine.started -> "兽潮进攻中，点选守卫卡再点空地部署"
                        else -> "兽潮进攻中，可继续部署守卫救火"
                    },
                    color = C.TEXT_DIM, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
        // 结算面板
        engine.result?.let { r ->
            Box(Modifier.fillMaxSize().background(Color(0x88000000)), contentAlignment = Alignment.Center) {
                UiPanel(Modifier.width(420.dp), paddingH = 24.dp, paddingV = 20.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            when {
                                r.won -> "守住了！"
                                r.hallAlive -> "兽潮未清完"
                                else -> "大殿被摧毁"
                            },
                            style = uiTextStyle(24.sp, if (r.won) C.GOLD else C.HP, true),
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            buildString {
                                append("击杀兽潮 ${r.enemiesKilled} 只 · 守卫战死 ${r.guardDeaths} 只（永久消失）\n")
                                if (r.destroyedTypes.isEmpty()) {
                                    append("建筑无损")
                                } else {
                                    append("被摧毁建筑 ${r.destroyedTypes.size} 座：")
                                    append(r.destroyedTypes.joinToString("、") {
                                        GameConfig.buildingConfig(it).name
                                    })
                                    if (r.won) append("\n（永久摧毁，需花资源重建，等级清零）")
                                }
                                if (r.won) append("\n奖励：${resStr(r.reward)}")
                                if (!r.won && r.hallAlive) append("\n大殿未毁，发放 35% 奖励：${resStr(r.reward)}（被摧毁建筑永久消失）")
                                if (!r.won && !r.hallAlive) append("\n防守失败，游戏重来：保留上一局 20% 资源与建筑、异兽等级星级保留受大殿门控，12 小时新手保护")
                            },
                            color = C.TEXT, fontSize = 14.sp, textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(16.dp))
                        if (r.won || r.hallAlive) {
                            UiButton(
                                if (store.state.pendingDefenseKeys.isNotEmpty()) "迎战下一场兽潮" else "返回基地",
                                UiBtnStyle.PRIMARY,
                                onClick = { store.leaveDefense() },
                                width = 180.dp, height = 52.dp, fontSize = 16.sp
                            )
                        } else {
                            UiButton(
                                "重开新局", UiBtnStyle.PRIMARY,
                                onClick = { store.restartAfterDefeat() },
                                width = 180.dp, height = 52.dp, fontSize = 16.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DefenseCanvas(
    store: GameStore,
    engine: DefenseEngine,
    onTapCell: (Int, Int) -> Unit
) {
    store.frame
    val context = LocalContext.current
    // 镜头与基地页一致：双指缩放、单指拖动平移；初始对准基地中心（大殿一带）
    var camZoom by remember(engine) { mutableStateOf(1.35f) }
    var camPan by remember(engine) { mutableStateOf(Offset.Zero) }
    Canvas(
        Modifier.fillMaxSize()
            .pointerInput(engine) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val vp = Viewport.create(size.width.toFloat(), size.height.toFloat())
                    val candZoom = (camZoom * zoom)
                        .coerceIn(GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX)
                    val (visW, visH) = vp.visibleDesignSize(GameConfig.BASE_W, GameConfig.BASE_H, candZoom)
                    val cam = Camera(
                        candZoom,
                        camPan + vp.panDeltaForScreenDrag(pan, GameConfig.BASE_W, GameConfig.BASE_H)
                    ).clampedToBounds(
                        GameConfig.BASE_W, GameConfig.BASE_H,
                        GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX,
                        TerrainRenderer.BASE.plateRect, visW, visH
                    )
                    camZoom = cam.zoom
                    camPan = cam.pan
                }
            }
            .pointerInput(engine) {
                detectTapGestures { offset ->
                    val vp = Viewport.create(size.width.toFloat(), size.height.toFloat())
                    val q = vp.screenToWorld(offset.x, offset.y, GameConfig.BASE_W, GameConfig.BASE_H)
                    val world = vp.unapplyCamera(q, GameConfig.BASE_W, GameConfig.BASE_H, Camera(camZoom, camPan))
                    val (gx, gy) = GameConfig.worldToGridF(world.x, world.y)
                    onTapCell(gx.roundToInt(), gy.roundToInt())
                }
            }
    ) {
        drawRect(Color(0xFF4F9448))
        val vp = Viewport.create(size.width, size.height)
        val cam = Camera(camZoom, camPan)
        val visible = vp.visibleDesignRect(GameConfig.BASE_W, GameConfig.BASE_H, cam, size.width, size.height)
        withWorldCamera(vp, GameConfig.BASE_W, GameConfig.BASE_H, cam) {
            // S21：中元防守全程暗黑——背景刀山火海保持，成功后渐退恢复
            val darkStage = when (store.zhongyuanDark) {
                1 -> FestivalEnvironment.DarkStage.DEFENSE
                2 -> FestivalEnvironment.DarkStage.RETREAT
                else -> FestivalEnvironment.DarkStage.NONE
            }
            val darkT = if (darkStage == FestivalEnvironment.DarkStage.RETREAT)
                store.zhongyuanRetreatSec else engine.elapsed
            val hellAlpha = FestivalEnvironment.hellAlpha(darkStage, darkT)
            val darkPhase = FestivalEnvironment.darkPhase(darkStage, darkT)
            val darkCfg = FestivalEnvironment.ZHONGYUAN
            with(TerrainRenderer) {
                drawTerrainBack(context, TerrainRenderer.BASE, visible, camZoom, hellAlpha)
            }
            val darkAnchors = if (darkStage != FestivalEnvironment.DarkStage.NONE)
                ZhongyuanMapEvent.anchors(
                    engine.buildings.filter { !it.dead }.map { it.gx to it.gy }
                ) else emptyList()
            if (darkStage != FestivalEnvironment.DarkStage.NONE) {
                with(FestivalEnvironment) {
                    drawGround(darkCfg, darkPhase.ground, 12f + engine.elapsed,
                        visible, pulse = 0f, quakeWave = 0f, context = context, hellAlpha = hellAlpha)
                }
                with(ZhongyuanMapEvent) {
                    // 锚点地面层残留（elapsed 固定高潮段，强度随渐退缩放）
                    drawAnchorGround(darkCfg, darkAnchors, 12f + engine.elapsed)
                }
            }
            // 建筑与单位按 gx+gy 排序绘制（等距遮挡）
            val drawables = mutableListOf<Pair<Float, () -> Unit>>()
            if (darkStage != FestivalEnvironment.DarkStage.NONE &&
                darkPhase.decor > 0.01f) {
                FestivalEnvironment.DECOR_CELLS.forEachIndexed { idx, (gx, gy) ->
                    drawables.add((gx + gy).toFloat() to {
                        with(FestivalEnvironment) {
                            drawDecor(darkCfg, idx, gx, gy, darkPhase.decor,
                                12f + engine.elapsed, context)
                        }
                    })
                }
                // 鬼火锚点残留：防守全程从锚点冒出（钳制菱形内）
                ZhongyuanMapEvent.anchoredParticles(darkAnchors, 12f + engine.elapsed)
                    .forEach { pt ->
                        val pp = pt.copy(alpha = pt.alpha *
                            (if (darkStage == FestivalEnvironment.DarkStage.RETREAT)
                                hellAlpha else 1f))
                        drawables.add(pp.anchor.depth to {
                            with(ZhongyuanMapEvent) {
                                drawAnchoredParticle(darkCfg, pp,
                                    12f + engine.elapsed, context)
                            }
                        })
                    }
            }
            for (b in engine.buildings) {
                drawables.add((b.gx + b.gy).toFloat() to { drawDefenseBuilding(engine, b, context) })
            }
            for (u in engine.enemies + engine.guards) {
                if (!u.dead) drawables.add((u.gx + u.gy + 0.5f) to { drawUnit(u, context, engine.elapsed) })
            }
            drawables.sortedBy { it.first }.forEach { it.second() }
            with(TerrainRenderer) { drawTerrainFront(context, TerrainRenderer.BASE, visible, camZoom) }
            for (p in engine.projectiles) {
                val (px, py) = GameConfig.gridToWorld(p.gx, p.gy)
                drawCircle(C.GOLD, radius = 5f, center = Offset(px, py - 30f))
            }
        }
    }
}

private fun DrawScope.drawDefenseBuilding(
    engine: DefenseEngine,
    b: DefenseEngine.DBuilding,
    context: android.content.Context
) {
    val cfg = GameConfig.buildingConfig(b.type)
    val (cx, cy) = GameConfig.gridToWorld(b.centerX, b.centerY)
    val hw = GameConfig.TILE_W * (b.fw + b.fh) / 4f
    val hh = GameConfig.TILE_H * (b.fw + b.fh) / 4f
    // 占位底座（fix16 外沿按占地比例，同基地页）
    val (overX, overY) = GameConfig.slabOverhang(hw)
    val slab = Path().apply {
        moveTo(cx, cy - hh - overY)
        lineTo(cx + hw + overX, cy)
        lineTo(cx, cy + hh + overY)
        lineTo(cx - hw - overX, cy)
        close()
    }
    drawPath(slab, if (b.dead) Color(0xFF2A2A2A) else Color(0x50443626))
    drawPath(slab, Color(0x66352818), style = Stroke(2f))
    if (b.dead) {
        // 废墟标记
        drawLine(C.HP, Offset(cx - 16f, cy - 16f), Offset(cx + 16f, cy + 16f), strokeWidth = 5f)
        drawLine(C.HP, Offset(cx + 16f, cy - 16f), Offset(cx - 16f, cy + 16f), strokeWidth = 5f)
        return
    }
    // 防御塔射程圈（淡显，布局参考）
    if (cfg.rangeCells > 0f) {
        val rw = GameConfig.TILE_W * GameConfig.SQRT2 * cfg.rangeCells
        val rh = GameConfig.TILE_H * GameConfig.SQRT2 * cfg.rangeCells
        drawOval(Color(0x14FF9A3C), topLeft = Offset(cx - rw / 2f, cy - rh / 2f), size = Size(rw, rh))
    }
    // fix15 对齐占地 + fix16 城墙墙体锚点/朝向镜像（同基地页口径）
    val draw = GameConfig.buildingArtDraw(cfg.art, hw * 2f)
    val artW = draw.artW
    val flip = b.type == BuildingType.WALL && GameConfig.wallFlipX(
        engine.buildings.filter { it.type == BuildingType.WALL && !it.dead }
            .map { it.gx to it.gy }.toSet(), b.gx, b.gy
    )
    val dx = if (flip) -draw.dx else draw.dx
    val dy = draw.dy
    val img = ArtAssets.buildingIso(context, cfg.art)
    val artH = if (img != null) artW * img.height / img.width else artW * 0.62f
    if (img != null) {
        withTransform({
            translate(cx + dx, cy + hh + dy)
            scale((if (flip) -artW else artW) / img.width, artH / img.height, Offset.Zero)
            translate(-img.width / 2f, -img.height.toFloat())
        }) {
            drawImage(img, alpha = if (b.hitFlash > 0f) 0.6f else 1f, filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
        }
    } else {
        drawRoundRect(
            buildingColor(b.type),
            topLeft = Offset(cx + dx - artW / 2f, cy + hh + dy - artH),
            size = Size(artW, artH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f)
        )
    }
    // S4 建筑受损表现：按血量阶段叠加烟雾（主体 PNG 不变）
    val smoke = BuildingAnimation.smokeIntensity(
        BuildingAnimation.damageState(if (b.maxHp > 0f) b.hp / b.maxHp else 0f, b.dead)
    )
    if (smoke > 0f) {
        val t = engine.elapsed
        for (i in 0 until 3) {
            val phase = ((t * 0.35f + i / 3f) % 1f)
            drawCircle(
                Color(0xFF3A3A3A).copy(alpha = smoke * 0.4f * (1f - phase)),
                radius = 8f + 16f * phase,
                center = Offset(cx + (i - 1) * 14f, cy - artH * 0.55f - 34f * phase)
            )
        }
    }
    if (b.hp < b.maxHp) {
        drawHpBar(cx, cy + hh - artH - 14f, 64f, (b.hp / b.maxHp).coerceIn(0f, 1f), C.GREEN)
    }
}

private fun DrawScope.drawUnit(u: DefenseEngine.Unit, context: android.content.Context, elapsed: Float) {
    val (cx, cy) = GameConfig.gridToWorld(u.gx, u.gy)
    val lift = if (u.flying) 34f else 0f
    // 阵营标记圈：敌方红、守卫绿
    drawOval(
        if (u.isGuard) Color(0xAA3FA85C) else Color(0xAAE05A5A),
        topLeft = Offset(cx - 20f, cy - 8f),
        size = Size(40f, 16f),
        style = Stroke(3f)
    )
    val cfg = GameConfig.beastConfig(u.beastType)
    val img = ArtAssets.beast(context, cfg.art)
    val size = if (u.boss) 110f else 58f
    if (img != null) {
        // S12 免费动画：防守单位自研骨骼切片绘制（失败回退整图精灵）
        val moving = u.path.isNotEmpty()
        val animState = AnimationStateMapper.fromDefense(u.dead, u.hitFlash, moving, u.cooldown <= 0f && !moving)
        val pose = CreaturePoseSolver.solve(
            animState, elapsed + u.id * 0.41f, elapsed,
            hitFlash = u.hitFlash, flying = u.flying
        )
        val rig = CreatureRigs.of(u.beastType)
        // 防守无显式状态计时：攻击按片段时长循环，受击按 hitFlash 衰减反推，死亡已淡出
        val clipTime = when (animState) {
            CreatureAnimationState.ATTACK ->
                (elapsed + u.id * 0.41f) % rig.clipFor(animState).duration
            CreatureAnimationState.HIT ->
                (1f - u.hitFlash.coerceIn(0f, 1f)) * rig.clipFor(animState).duration
            else -> elapsed
        }
        val drawn = drawBeastRig(
            ArtAssets.beastParts(context, cfg.art, rig.parts.map { it.bone }), cx, cy - lift, size, elapsed + u.id * 0.41f,
            facing = if (cfg.artFacesRight) -u.facing else u.facing,
            state = animState, stateTime = elapsed, rig = rig,
            alpha = pose.alpha, flash = pose.flashAlpha, clipTime = clipTime
        )
        if (!drawn) {
            drawBeast(
                img, cx, cy - lift, size, elapsed + u.id * 0.41f,
                facing = if (cfg.artFacesRight) -u.facing else u.facing,
                breathAmp = pose.breathAmp, bobAmp = pose.bobAmp, bobHz = pose.bobHz,
                leanDeg = pose.leanDeg, flashAlpha = pose.flashAlpha, alpha = pose.alpha
            )
        }
    } else {
        drawCircle(
            if (u.isGuard) C.GREEN else C.HP,
            radius = size / 3f,
            center = Offset(cx, cy - lift - size / 3f)
        )
    }
    if (u.shield > 0f) {
        drawCircle(Color(0x885BB8FF), radius = size * 0.55f, center = Offset(cx, cy - lift - size / 2f), style = Stroke(3f))
    }
    drawHpBar(
        cx, cy - lift - size - 12f, if (u.boss) 84f else 46f,
        (u.hp / u.maxHp).coerceIn(0f, 1f),
        if (u.isGuard) C.GREEN else C.HP
    )
}

private fun DrawScope.drawHpBar(cx: Float, cy: Float, width: Float, ratio: Float, color: Color) {
    drawRoundRect(
        C.HP_BG,
        topLeft = Offset(cx - width / 2f, cy),
        size = Size(width, 7f),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f)
    )
    if (ratio > 0f) {
        drawRoundRect(
            color,
            topLeft = Offset(cx - width / 2f, cy),
            size = Size(width * ratio, 7f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f)
        )
    }
}
