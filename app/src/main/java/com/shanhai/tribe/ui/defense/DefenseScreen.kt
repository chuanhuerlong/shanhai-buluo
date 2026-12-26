package com.shanhai.tribe.ui.defense

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
                        "统御 ${engine.commandUsed()}/${engine.commandCap}　" +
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
                            val cost = DefenseConfig.commandCost(type)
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
                                        "池中 $count · 统御 $cost",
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
                    if (!engine.started) {
                        UiButton(
                            "开始防守", UiBtnStyle.PRIMARY,
                            onClick = { engine.start() },
                            width = 130.dp, height = 52.dp, fontSize = 16.sp
                        )
                    } else {
                        UiButton(
                            if (store.defenseSpeed > 1f) "2x" else "1x", UiBtnStyle.SECONDARY,
                            onClick = { store.defenseSpeed = if (store.defenseSpeed > 1f) 1f else 2f },
                            width = 70.dp, height = 52.dp, fontSize = 16.sp
                        )
                    }
                }
                val poolTotal = BeastType.entries.sumOf { store.state.beast(it).count }
                Text(
                    when {
                        selected != null -> "已选${GameConfig.beastConfig(selected!!).name}，点地图空地部署"
                        poolTotal <= 0 -> "异兽池是空的——没有训练异兽，只能靠防御塔硬扛"
                        !engine.started -> "先部署守卫，再点开始防守；战斗中也可继续部署"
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
                            if (r.won) "守住了！" else "大殿被摧毁",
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
                                if (!r.won) append("\n防守失败，游戏重来：保留上一局 20% 资源、随机 20% 建筑、兵种等级 20%")
                            },
                            color = C.TEXT, fontSize = 14.sp, textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(16.dp))
                        if (r.won) {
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
    Canvas(
        Modifier.fillMaxSize().pointerInput(engine) {
            detectTapGestures { offset ->
                val (scaleF, ox, oy) = fitTransform(size.width.toFloat(), size.height.toFloat())
                val wx = (offset.x - ox) / scaleF
                val wy = (offset.y - oy) / scaleF
                val (gx, gy) = GameConfig.worldToGridF(wx, wy)
                onTapCell(gx.roundToInt(), gy.roundToInt())
            }
        }
    ) {
        val (scaleF, ox, oy) = fitTransform(size.width, size.height)
        withTransform({
            translate(ox, oy)
            scale(scaleF, scaleF, Offset.Zero)
        }) {
            drawGround()
            // 建筑与单位按 gx+gy 排序绘制（等距遮挡）
            val drawables = mutableListOf<Pair<Float, () -> Unit>>()
            for (b in engine.buildings) {
                drawables.add((b.gx + b.gy).toFloat() to { drawDefenseBuilding(engine, b, context) })
            }
            for (u in engine.enemies + engine.guards) {
                if (!u.dead) drawables.add((u.gx + u.gy + 0.5f) to { drawUnit(u, context) })
            }
            drawables.sortedBy { it.first }.forEach { it.second() }
            for (p in engine.projectiles) {
                val (px, py) = GameConfig.gridToWorld(p.gx, p.gy)
                drawCircle(C.GOLD, radius = 5f, center = Offset(px, py - 30f))
            }
        }
    }
}

/** 世界坐标（基地网格）→ 屏幕的等比适配变换 */
private fun fitTransform(w: Float, h: Float): Triple<Float, Float, Float> {
    // 世界范围约 x:240..2160, y:120..760（含建筑高度余量）
    val scaleF = minOf(w / 2050f, h / 720f)
    val ox = w / 2f - 1200f * scaleF
    val oy = h / 2f - 430f * scaleF
    return Triple(scaleF, ox, oy)
}

private fun DrawScope.drawGround() {
    val n = GameConfig.GRID_N
    val top = GameConfig.gridToWorld(0, 0)
    val right = GameConfig.gridToWorld(n - 1, 0)
    val bottom = GameConfig.gridToWorld(n - 1, n - 1)
    val left = GameConfig.gridToWorld(0, n - 1)
    val island = Path().apply {
        moveTo(top.first, top.second - GameConfig.TILE_H / 2f)
        lineTo(right.first + GameConfig.TILE_W / 2f, right.second)
        lineTo(bottom.first, bottom.second + GameConfig.TILE_H / 2f)
        lineTo(left.first - GameConfig.TILE_W / 2f, left.second)
        close()
    }
    drawPath(island, Color(0xFF2E4A34))
    drawPath(island, Color(0xFF1E3324), style = Stroke(3f))
    // 网格线
    val lineColor = Color(0x22FFFFFF)
    for (i in 0 until n) {
        val a = GameConfig.gridToWorld(i, 0)
        val b = GameConfig.gridToWorld(i, n - 1)
        drawLine(lineColor, Offset(a.first, a.second), Offset(b.first, b.second), strokeWidth = 1f)
        val c = GameConfig.gridToWorld(0, i)
        val d = GameConfig.gridToWorld(n - 1, i)
        drawLine(lineColor, Offset(c.first, c.second), Offset(d.first, d.second), strokeWidth = 1f)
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
    // 占位底座
    val slab = Path().apply {
        moveTo(cx, cy - hh - 7f)
        lineTo(cx + hw + 7f, cy)
        lineTo(cx, cy + hh + 7f)
        lineTo(cx - hw - 7f, cy)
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
    val artW = GameConfig.TILE_W * b.fw
    val img = ArtAssets.buildingIso(context, cfg.art)
    val artH = if (img != null) artW * img.height / img.width else artW * 0.62f
    if (img != null) {
        withTransform({
            translate(cx, cy + hh)
            scale(artW / img.width, artH / img.height, Offset.Zero)
            translate(-img.width / 2f, -img.height.toFloat())
        }) {
            drawImage(img, alpha = if (b.hitFlash > 0f) 0.6f else 1f)
        }
    } else {
        drawRoundRect(
            buildingColor(b.type),
            topLeft = Offset(cx - artW / 2f, cy + hh - artH),
            size = Size(artW, artH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f)
        )
    }
    if (b.hp < b.maxHp) {
        drawHpBar(cx, cy + hh - artH - 14f, 64f, (b.hp / b.maxHp).coerceIn(0f, 1f), C.GREEN)
    }
}

private fun DrawScope.drawUnit(u: DefenseEngine.Unit, context: android.content.Context) {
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
        val flip = (u.facing > 0) == cfg.artFacesRight
        withTransform({
            translate(cx, cy - lift)
            scale((if (flip) -1f else 1f) * size / img.width, size / img.height, Offset.Zero)
            translate(-img.width / 2f, -img.height.toFloat())
        }) {
            drawImage(img, alpha = if (u.hitFlash > 0.5f) 0.55f else 1f)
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
