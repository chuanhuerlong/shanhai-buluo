package com.shanhai.tribe.ui.campaign

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.render.Camera
import com.shanhai.tribe.core.render.Viewport
import com.shanhai.tribe.core.render.drawBgCover
import com.shanhai.tribe.core.render.drawWorldText
import com.shanhai.tribe.core.render.drawWorldTextBacked
import com.shanhai.tribe.core.render.unapplyCamera
import com.shanhai.tribe.core.render.withWorldCamera
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.component.CostRow
import com.shanhai.tribe.ui.Screen
import com.shanhai.tribe.ui.component.UiBtnStyle
import com.shanhai.tribe.ui.component.UiButton
import com.shanhai.tribe.ui.component.UiPanel
import com.shanhai.tribe.ui.component.uiGrayFilter
import com.shanhai.tribe.ui.component.uiTextStyle
import com.shanhai.tribe.ui.theme.C
import com.shanhai.tribe.ui.theme.buildingColor
import kotlin.math.hypot

private const val MAP_W = 1800f
private const val MAP_H = 1000f
private const val MAP_ZOOM_MIN = 0.85f
private const val MAP_ZOOM_MAX = 2.2f

private fun nodePositions(chapter: Int): List<Offset> {
    val shift = (chapter - 1) * 18f
    return listOf(
        Offset(210f, 770f - shift),
        Offset(405f, 625f + shift),
        Offset(625f, 700f - shift),
        Offset(835f, 505f + shift),
        Offset(1080f, 575f - shift),
        Offset(1375f, 335f + shift)
    )
}

@Composable
fun CampaignScreen(store: GameStore) {
    store.frame
    var chapter by remember { mutableStateOf(1) }
    var selectedLevel by remember { mutableStateOf<Int?>(null) }
    var camera by remember { mutableStateOf(Camera()) }
    LaunchedEffect(chapter) { camera = Camera() }

    Box(Modifier.fillMaxSize()) {
        CampaignCanvas(store, chapter, camera, { camera = it }) { id ->
            val unlocked = id == 1 || (store.state.levelStars[id - 1] ?: 0) > 0
            if (unlocked) selectedLevel = id else store.showToast("先通关前一关解锁")
        }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("战役地图", style = uiTextStyle(22.sp, C.GOLD, true))
                Spacer(Modifier.width(16.dp))
                Text("总星数 ${store.state.levelStars.values.sum()}/72", style = uiTextStyle(15.sp, C.TEXT, true))
                Spacer(Modifier.weight(1f))
                Text("拖动平移 · 双指缩放", color = C.TEXT_DIM, fontSize = 11.sp)
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (ch in 1..4) {
                    UiButton(
                        "第${ch}章 ${GameConfig.CHAPTER_NAMES[ch - 1]}",
                        if (ch == chapter) UiBtnStyle.PRIMARY else UiBtnStyle.SECONDARY,
                        onClick = { chapter = ch },
                        modifier = Modifier.weight(1f), height = 44.dp, fontSize = 13.sp
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(12.dp)) {
                UiButton("返回基地", UiBtnStyle.SECONDARY, onClick = { store.goto(Screen.BASE) }, width = 140.dp, height = 48.dp, fontSize = 15.sp)
            }
        }
    }
    selectedLevel?.let { id -> LevelDetailPanel(store, id) { selectedLevel = null } }
}

@Composable
private fun CampaignCanvas(
    store: GameStore,
    chapter: Int,
    camera: Camera,
    onCamera: (Camera) -> Unit,
    onNode: (Int) -> Unit
) {
    val context = LocalContext.current
    val tm = rememberTextMeasurer()
    val cameraState = rememberUpdatedState(camera)
    val onCameraState = rememberUpdatedState(onCamera)
    val onNodeState = rememberUpdatedState(onNode)
    Canvas(
        Modifier.fillMaxSize()
            .pointerInput(chapter) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val vp = Viewport.create(size.width.toFloat(), size.height.toFloat())
                    val fit = vp.fit(MAP_W, MAP_H)
                    val cur = cameraState.value
                    val k = vp.scale * fit.scale
                    val next = Camera(
                        cur.zoom * zoom,
                        cur.pan + Offset(pan.x / k, pan.y / k)
                    ).clamped(MAP_W, MAP_H, MAP_ZOOM_MIN, MAP_ZOOM_MAX)
                    onCameraState.value(next)
                }
            }
            .pointerInput(chapter) {
                detectTapGestures { off ->
                    val vp = Viewport.create(size.width.toFloat(), size.height.toFloat())
                    val world = vp.screenToWorld(off.x, off.y, MAP_W, MAP_H)
                    val p = vp.unapplyCamera(world, MAP_W, MAP_H, cameraState.value)
                    val idx = nodePositions(chapter).indexOfFirst { hypot(it.x - p.x, it.y - p.y) <= 82f }
                    if (idx >= 0) onNodeState.value((chapter - 1) * 6 + idx + 1)
                }
            }
    ) {
        store.frame
        ArtAssets.background(context, GameConfig.chapterBg(chapter))?.let { drawBgCover(it) }
        drawRect(Color(0x44000000))
        val vp = Viewport.create(size.width, size.height)
        withWorldCamera(vp, MAP_W, MAP_H, camera) {
            drawCampaignMap(store, chapter, tm, context)
        }
    }
}

private fun DrawScope.drawCampaignMap(store: GameStore, chapter: Int, tm: TextMeasurer, context: android.content.Context) {
    val points = nodePositions(chapter)
    drawMapArt(context, "map_mountain", Offset(170f, 250f), 250f, alpha = 0.72f)
    drawMapArt(context, "map_mountain", Offset(1510f, 690f), 290f, alpha = 0.68f)
    drawMapArt(context, "map_mountain", Offset(1030f, 160f), 210f, alpha = 0.55f)
    drawMapArt(context, "map_signpost", Offset(285f, 825f), 120f)
    drawMapArt(context, "map_flag", Offset(1445f, 245f), 130f)
    drawMapArt(context, "map_chest", Offset(1265f, 260f), 105f, alpha = 0.9f)

    val path = windingPath(points)
    drawPath(path, Color(0x66201510), style = Stroke(width = 74f, cap = StrokeCap.Round))
    drawPath(path, Color(0xFF8A6A43), style = Stroke(width = 54f, cap = StrokeCap.Round))
    drawPath(path, Color(0xFFB08A57), style = Stroke(width = 34f, cap = StrokeCap.Round))

    for (i in points.indices) {
        val id = (chapter - 1) * 6 + i + 1
        val stars = store.state.levelStars[id] ?: 0
        val unlocked = id == 1 || (store.state.levelStars[id - 1] ?: 0) > 0
        val current = unlocked && stars == 0
        val p = points[i]
        if (current) {
            drawCircle(Color(0x33FFD76A), radius = 86f, center = p)
            drawCircle(C.GOLD.copy(alpha = 0.65f), radius = 76f, center = p, style = Stroke(3f))
        }
        if (ArtAssets.mapArt(context, if (unlocked) "map_node" else "map_node_locked") != null) {
            drawMapArt(context, if (unlocked) "map_node" else "map_node_locked", p, 142f, if (unlocked) null else uiGrayFilter)
        } else {
            drawCircle(if (unlocked) C.GOLD else C.TEXT_DIM, radius = 58f, center = p)
        }
        if (stars > 0) drawMapArt(context, "map_flag", p + Offset(48f, -48f), 62f)
        drawWorldTextBacked(tm, "$id", p.x, p.y - 20f, 30.sp, if (unlocked) C.TEXT else C.TEXT_DIM, true)
        drawWorldTextBacked(
            tm, GameConfig.levelConfig(id).name, p.x, p.y + 70f, 16.sp,
            if (unlocked) C.TEXT else C.TEXT_DIM, true
        )
        drawWorldText(
            tm, "★".repeat(stars) + "☆".repeat(3 - stars), p.x, p.y + 94f, 20.sp,
            if (unlocked) C.GOLD else C.TEXT_DIM, true
        )
    }
}

private fun windingPath(points: List<Offset>): Path = Path().apply {
    moveTo(points.first().x, points.first().y)
    for (i in 1 until points.size) {
        val p0 = points[i - 1]
        val p1 = points[i]
        val dx = (p1.x - p0.x) * 0.45f
        cubicTo(p0.x + dx, p0.y, p1.x - dx, p1.y, p1.x, p1.y)
    }
}

private fun DrawScope.drawMapArt(
    context: android.content.Context,
    id: String,
    center: Offset,
    size: Float,
    filter: ColorFilter? = null,
    alpha: Float = 1f
) {
    val img = ArtAssets.mapArt(context, id) ?: return
    drawMapBitmap(img, center, size, filter, alpha)
}

private fun DrawScope.drawMapBitmap(
    img: ImageBitmap,
    center: Offset,
    size: Float,
    filter: ColorFilter?,
    alpha: Float
) {
    withTransform({
        translate(center.x - size / 2f, center.y - size / 2f)
        scale(size / img.width, size / img.height, Offset.Zero)
    }) {
        drawImage(img, alpha = alpha, colorFilter = filter)
    }
}

@Composable
private fun LevelDetailPanel(store: GameStore, id: Int, onClose: () -> Unit) {
    val cfg = GameConfig.levelConfig(id)
    val ctx = LocalContext.current
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp - 32.dp
    val grouped = cfg.spawns.groupBy { it.type to it.level }.entries.sortedWith(
        compareBy<Map.Entry<Pair<com.shanhai.tribe.core.model.BuildingType, Int>, List<GameConfig.EnemySpawn>>> {
            GameConfig.buildingConfig(it.key.first).name
        }.thenBy { it.key.second }
    )
    Box(
        Modifier.fillMaxSize().background(Color(0xAA000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() },
        contentAlignment = Alignment.Center
    ) {
        UiPanel(
            Modifier.width(560.dp)
                .height(maxHeight)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("${cfg.name}（第${cfg.chapter}章）", style = uiTextStyle(22.sp, C.GOLD, true))
                Text("时限 ${cfg.timeLimitSec}s · 敌方生命 ×${"%.2f".format(cfg.enemyHpMul)}", color = C.TEXT_DIM, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Text("敌方构成", style = uiTextStyle(14.sp, C.TEXT, true))
                for ((key, list) in grouped) {
                    val (type, level) = key
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                        val bmp = ArtAssets.buildingIso(ctx, GameConfig.buildingConfig(type).art)
                        if (bmp != null) {
                            Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(28.dp))
                        } else {
                            // 新建筑无美术素材：色块+首字兜底
                            Box(Modifier.size(28.dp).background(buildingColor(type), RoundedCornerShape(4.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(GameConfig.buildingConfig(type).name.take(1),
                                    color = Color.White, fontSize = 13.sp)
                            }
                        }
                        Text(
                            " ${GameConfig.buildingConfig(type).name} Lv.$level ×${list.size}",
                            color = C.TEXT, fontSize = 12.sp
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("资源战利品预览", style = uiTextStyle(14.sp, C.TEXT, true))
                CostRow(GameConfig.lootPreview(cfg), true)
                Text(
                    "仅资源建筑产出战利品；大殿被摧毁时，资源战利品额外 +20%",
                    color = C.TEXT_DIM, fontSize = 10.sp
                )
                Spacer(Modifier.height(8.dp))
                Text("三星条件", style = uiTextStyle(14.sp, C.TEXT, true))
                Text("★ 摧毁大殿　★★ 剩余时间 ≥40%　★★★ 且阵亡 ≤20%", color = C.TEXT, fontSize = 11.sp)
                Spacer(Modifier.height(12.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    UiButton(
                        "开始战斗", UiBtnStyle.PRIMARY,
                        onClick = { store.startBattle(id); onClose() },
                        width = 190.dp, height = 52.dp, fontSize = 16.sp
                    )
                    UiButton("关闭", UiBtnStyle.SECONDARY, onClick = onClose, width = 120.dp, height = 52.dp, fontSize = 15.sp)
                }
            }
        }
    }
}
