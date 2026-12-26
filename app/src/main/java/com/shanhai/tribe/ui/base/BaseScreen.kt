package com.shanhai.tribe.ui.base

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.engine.DefenseFlow
import com.shanhai.tribe.core.engine.EconomyEngine
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.render.Camera
import com.shanhai.tribe.core.render.Viewport
import com.shanhai.tribe.core.render.drawBgCover
import com.shanhai.tribe.core.render.drawWorldText
import com.shanhai.tribe.core.render.drawWorldTextBacked
import com.shanhai.tribe.core.render.unapplyCamera
import com.shanhai.tribe.core.render.withWorldCamera
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.MoveState
import com.shanhai.tribe.ui.PlaceState
import com.shanhai.tribe.ui.Screen
import com.shanhai.tribe.ui.component.CostRow
import com.shanhai.tribe.ui.component.ResIcon
import com.shanhai.tribe.ui.component.RoundButton
import com.shanhai.tribe.ui.component.RoundIconButton
import com.shanhai.tribe.ui.component.SLICE_RESBAR
import com.shanhai.tribe.ui.component.UiBar
import com.shanhai.tribe.ui.component.UiBarKind
import com.shanhai.tribe.ui.component.UiBtnStyle
import com.shanhai.tribe.ui.component.UiButton
import com.shanhai.tribe.ui.component.UiCard
import com.shanhai.tribe.ui.component.UiPanel
import com.shanhai.tribe.ui.component.drawNineSlice
import com.shanhai.tribe.ui.component.drawUiBarWorld
import com.shanhai.tribe.ui.component.gapStr
import com.shanhai.tribe.ui.component.rememberShake
import com.shanhai.tribe.ui.component.textBacking
import com.shanhai.tribe.ui.component.uiGrayFilter
import com.shanhai.tribe.ui.component.uiTextStyle
import com.shanhai.tribe.ui.theme.C
import com.shanhai.tribe.ui.theme.buildingColor
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.roundToInt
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
                if (store.place == null && store.move == null) {
                    CalendarBar(store)
                    Spacer(Modifier.height(8.dp))
                }
                when {
                    store.place != null -> PlaceModeBar(store)
                    store.move != null -> MoveModeBar(store)
                    sel != null -> BuildingInfoPanel(store, sel)
                    buildPanelOpen -> BuildPanel(
                        store,
                        onPick = { type ->
                            store.startPlace(type)
                            buildPanelOpen = false
                        },
                        onPickPending = { index ->
                            store.startPlacePending(index)
                            buildPanelOpen = false
                        },
                        onClose = { buildPanelOpen = false }
                    )
                    else -> BottomBar(store, onBuild = { buildPanelOpen = true })
                }
            }
        }
        // 顶部操作提示（放置/移动模式）
        val hint = when {
            store.place != null -> "拖动预览至目标位置 · 点 ✓ 确认 / ✕ 取消"
            store.move != null -> "移动中：松手落位 · 点空白处或「取消」退出"
            else -> null
        }
        if (hint != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 8.dp),
                shape = RoundedCornerShape(18.dp),
                color = C.PANEL
            ) {
                Text(
                    hint,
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
        Text(
            "Lv.$hallLv",
            style = uiTextStyle(14.sp, C.GOLD, true),
            modifier = Modifier.padding(start = 6.dp).textBacking(alpha = 0.55f, corner = 5, padH = 5, padV = 1)
        )
        Spacer(Modifier.weight(1f))
        // 中：资源条 ×3（宽度随内容自适应，最小 150dp，数字不溢出）
        ResBar("lingyu", "灵玉", s.resources.jade, cap.jade, prod.jade, onAdd)
        Spacer(Modifier.width(10.dp))
        ResBar("lingmu", "灵木", s.resources.wood, cap.wood, prod.wood, onAdd)
        Spacer(Modifier.width(10.dp))
        ResBar("linglu", "灵露", s.resources.dew, cap.dew, prod.dew, onAdd)
        Spacer(Modifier.weight(1f))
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
    onAdd: () -> Unit
) {
    val bmp = ArtAssets.ui(LocalContext.current, "resource_bar")
    Row(
        Modifier
            .widthIn(min = 150.dp)
            .height(40.dp)
            .drawBehind {
                if (bmp != null) drawNineSlice(bmp, SLICE_RESBAR) else drawRect(C.PANEL)
            }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ResIcon(iconId, name, size = 20.dp)
        Column(Modifier.padding(start = 6.dp)) {
            Text("$value/$cap", style = uiTextStyle(16.sp, C.TEXT, true), maxLines = 1, softWrap = false)
            Text("+$perHour/时", color = C.TEXT_DIM, fontSize = 9.sp, maxLines = 1)
        }
        Text(
            "+",
            style = uiTextStyle(16.sp, C.GOLD, true),
            modifier = Modifier.clickable { onAdd() }.padding(horizontal = 6.dp)
        )
    }
}

// ---------------- 基地画布：手势 ----------------
//
// 手势分工（普通状态）：单指平移 / 双指缩放 → detectTransformGestures；
// 点选 → detectTapGestures；长按 350ms（位移 ≤ 12dp）→ 自定义手势块进入移动模式。
// 移动模式下：长按手势块消费全部事件（相机禁用），主指拖动吸附、第二指点空白取消、松手落位。
// 放置模式下：单指拖动预览、双指缩放+平移相机（自定义块接管），点选命中 ✓/✕ 或移动预览。

@Composable
private fun BaseCanvas(store: GameStore, tm: TextMeasurer, context: Context) {
    val density = LocalDensity.current
    val longPressSlopPx = with(density) { GameConfig.LONG_PRESS_SLOP_DP.dp.toPx() }
    val placing = store.place != null
    val moving = store.move != null
    Canvas(
        Modifier.fillMaxSize()
            .pointerInput(placing, moving) {
                when {
                    placing -> placeModeGestures(store)
                    moving -> {} // 移动模式：相机禁用，拖拽由长按手势块接管
                    else -> detectTransformGestures { _, pan, zoom, _ ->
                        val cam = Camera(store.camZoom * zoom, store.camPan + pan)
                            .clamped(GameConfig.BASE_W, GameConfig.BASE_H, GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX)
                        store.camZoom = cam.zoom
                        store.camPan = cam.pan
                    }
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val downNanos = System.nanoTime()
                    var moveGesturing = false
                    var otherActive = false
                    while (true) {
                        // 手指静止时无指针事件：用超时等待驱动 350ms 长按计时
                        val event = if (!moveGesturing) {
                            val remainMs = (GameConfig.LONG_PRESS_MS -
                                (System.nanoTime() - downNanos) / 1_000_000L).coerceAtLeast(1L)
                            withTimeoutOrNull(remainMs) { awaitPointerEvent() }
                        } else {
                            awaitPointerEvent()
                        }
                        if (event == null) {
                            // 350ms 静止到期：命中建筑则进入移动模式，否则放弃接管
                            if (store.place == null && store.move == null && onLongPress(store, downPos, size)) {
                                moveGesturing = true
                                continue
                            }
                            break
                        }
                        val main = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (moveGesturing) {
                            // 移动模式（本手势触发）：消费全部事件，屏蔽平移/缩放/点选
                            event.changes.forEach { it.consume() }
                            if (!main.pressed) {
                                store.dropMove()
                                break
                            }
                            val other = event.changes.firstOrNull { it.id != down.id && it.pressed }
                            if (other != null) {
                                if (!otherActive) {
                                    otherActive = true
                                    // 第二指点空白：取消移动（建筑回原位）
                                    if (!hitMovingPreview(store, other.position, size)) {
                                        store.cancelMove()
                                        break
                                    }
                                }
                            } else {
                                otherActive = false
                                onMoveDrag(store, main.position, size)
                            }
                            continue
                        }
                        // 长按检测阶段
                        if (!main.pressed) break // 快速抬起 → 点选由 tap 块处理
                        if (event.changes.any { it.isConsumed }) break // 平移/缩放手势已接管
                        val dist = (main.position - downPos).getDistance()
                        if (dist > longPressSlopPx) break // 位移超阈值 → 视为平移
                        if (System.nanoTime() - downNanos >= GameConfig.LONG_PRESS_MS * 1_000_000L) {
                            if (store.place == null && store.move == null && onLongPress(store, main.position, size)) {
                                moveGesturing = true
                                event.changes.forEach { it.consume() }
                            } else {
                                break // 长按落空（无建筑/模式冲突）：不再接管
                            }
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { off ->
                    when {
                        store.place != null -> onPlaceTap(store, off, size)
                        store.move == null -> onBaseTap(store, off, size)
                    }
                }
            }
    ) {
        val vp = Viewport.create(size.width, size.height)
        // 背景图按 Crop 铺满整个画布（作外围远景，覆盖视口适配留下的 letterbox 带）
        ArtAssets.background(context, GameConfig.BASE_BG)?.let { drawBgCover(it) }
        withWorldCamera(vp, GameConfig.BASE_W, GameConfig.BASE_H, Camera(store.camZoom, store.camPan)) {
            drawScene(store, tm, context)
        }
    }
}

/** 放置模式：单指拖动预览，双指缩放+平移相机（本块消费事件，屏蔽点选误触） */
private suspend fun PointerInputScope.placeModeGestures(store: GameStore) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val startPos = down.position
        var dragStarted = false
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            if (pressed.size >= 2) {
                dragStarted = true
                val cam = Camera(
                    store.camZoom * event.calculateZoom(),
                    store.camPan + event.calculatePan()
                ).clamped(GameConfig.BASE_W, GameConfig.BASE_H, GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX)
                store.camZoom = cam.zoom
                store.camPan = cam.pan
                event.changes.forEach { it.consume() }
            } else {
                val c = pressed.first()
                if (!dragStarted) {
                    dragStarted = (c.position - startPos).getDistance() > viewConfiguration.touchSlop
                }
                if (dragStarted) {
                    onPlaceDrag(store, c.position, size)
                    c.consume()
                }
            }
        }
    }
}

/** 屏幕坐标 → 世界坐标（含相机逆变换） */
private fun canvasToWorld(off: Offset, canvasSize: IntSize, store: GameStore): Offset {
    val vp = Viewport.create(canvasSize.width.toFloat(), canvasSize.height.toFloat())
    val q = vp.screenToWorld(off.x, off.y, GameConfig.BASE_W, GameConfig.BASE_H)
    return vp.unapplyCamera(q, GameConfig.BASE_W, GameConfig.BASE_H, Camera(store.camZoom, store.camPan))
}

/** 世界点吸附：以占地中心对齐网格，返回左上格 */
private fun snapToGrid(p: Offset, fw: Int, fh: Int): Pair<Int, Int> {
    val (gxf, gyf) = GameConfig.worldToGridF(p.x, p.y)
    return (gxf - (fw - 1) / 2f).roundToInt() to (gyf - (fh - 1) / 2f).roundToInt()
}

private fun onBaseTap(store: GameStore, off: Offset, canvasSize: IntSize) {
    val p = canvasToWorld(off, canvasSize, store)
    // 建筑命中（排序靠前的优先）
    val hit = store.state.buildings
        .filter { it.placed() }
        .sortedByDescending { it.gridX + it.gridY }
        .firstOrNull { hitBuilding(it, p.x, p.y) }
    store.selectedBuildingUid = hit?.uid
}

/** 长按：命中建筑则进入移动模式。返回是否已接管手势 */
private fun onLongPress(store: GameStore, off: Offset, canvasSize: IntSize): Boolean {
    val p = canvasToWorld(off, canvasSize, store)
    val hit = store.state.buildings
        .filter { it.placed() }
        .sortedByDescending { it.gridX + it.gridY }
        .firstOrNull { hitBuilding(it, p.x, p.y) } ?: return false
    store.startMove(hit.uid)
    return true
}

private fun onMoveDrag(store: GameStore, off: Offset, canvasSize: IntSize) {
    val m = store.move ?: return
    val b = store.state.buildings.firstOrNull { it.uid == m.uid } ?: return
    val p = canvasToWorld(off, canvasSize, store)
    val (fw, fh) = GameConfig.footprintOf(b)
    val (gx, gy) = snapToGrid(p, fw, fh)
    store.moveDragTo(gx, gy)
}

/** 第二指落点是否命中移动中的建筑（命中则忽略该指，不取消移动） */
private fun hitMovingPreview(store: GameStore, off: Offset, canvasSize: IntSize): Boolean {
    val m = store.move ?: return false
    val b = store.state.buildings.firstOrNull { it.uid == m.uid } ?: return false
    val p = canvasToWorld(off, canvasSize, store)
    val (fw, fh) = GameConfig.footprintOf(b)
    val (gxf, gyf) = GameConfig.worldToGridF(p.x, p.y)
    return gxf >= m.curGX - 0.5f && gxf <= m.curGX + fw - 0.5f &&
        gyf >= m.curGY - 0.5f && gyf <= m.curGY + fh - 0.5f
}

private fun onPlaceDrag(store: GameStore, off: Offset, canvasSize: IntSize) {
    val place = store.place ?: return
    val p = canvasToWorld(off, canvasSize, store)
    val (fw, fh) = GameConfig.footprint(place.type)
    val (gx, gy) = snapToGrid(p, fw, fh)
    store.movePlaceTo(gx, gy)
}

/** 放置模式点选：命中跟随预览的 ✓/✕ 按钮则确认/取消，否则预览移到该格 */
private fun onPlaceTap(store: GameStore, off: Offset, canvasSize: IntSize) {
    val place = store.place ?: return
    val p = canvasToWorld(off, canvasSize, store)
    val (cc, cd) = placeButtonsWorld(place)
    if ((p - cc).getDistance() <= GameConfig.PLACE_BTN_R * 1.4f) {
        store.confirmPlace()
        return
    }
    if ((p - cd).getDistance() <= GameConfig.PLACE_BTN_R * 1.4f) {
        store.cancelPlace()
        return
    }
    val (fw, fh) = GameConfig.footprint(place.type)
    val (gx, gy) = snapToGrid(p, fw, fh)
    store.movePlaceTo(gx, gy)
}

/** 确认/取消按钮世界坐标（跟随预览，位于占地平台左右两肩上方） */
private fun placeButtonsWorld(place: PlaceState): Pair<Offset, Offset> {
    val (fw, fh) = GameConfig.footprint(place.type)
    val (cx, cy) = GameConfig.gridToWorld(place.gx + (fw - 1) / 2f, place.gy + (fh - 1) / 2f)
    val (hw, hh) = GameConfig.TILE_W * (fw + fh) / 4f to GameConfig.TILE_H * (fw + fh) / 4f
    return Offset(cx - hw - GameConfig.PLACE_BTN_R - 8f, cy - hh - GameConfig.PLACE_BTN_R - 8f) to
        Offset(cx + hw + GameConfig.PLACE_BTN_R + 8f, cy - hh - GameConfig.PLACE_BTN_R - 8f)
}

private fun hitBuilding(b: BuildingState, wx: Float, wy: Float): Boolean {
    val (fw, fh) = GameConfig.footprintOf(b)
    val (gxf, gyf) = GameConfig.worldToGridF(wx, wy)
    return gxf >= b.gridX - 0.5f && gxf <= b.gridX + fw - 0.5f &&
        gyf >= b.gridY - 0.5f && gyf <= b.gridY + fh - 0.5f
}

// ---------------- 基地画布：场景绘制 ----------------

private fun DrawScope.drawScene(store: GameStore, tm: TextMeasurer, context: Context) {
    // 在绘制块内订阅帧状态：Canvas 仅在绘制块读取的快照状态变化时重绘
    store.frame
    val now = System.currentTimeMillis()
    // 40×40 草砖岛 + 网格 + 泥土边缘（预渲染位图，按岛包围盒贴回世界）
    GroundRenderer.baseGround(context)?.let { bmp ->
        val (minX, minY, w, h) = GroundRenderer.islandRect()
        drawImage(
            bmp,
            dstOffset = IntOffset(minX.roundToInt(), minY.roundToInt()),
            dstSize = IntSize(w.roundToInt(), h.roundToInt())
        )
    }
    // 装饰（避开建筑占地，按格哈希确定性散布）
    drawDecor(store, context)
    // 建筑：后 → 前，选中建筑最后绘制（压顶显示）；移动中的建筑跳过原位
    val selUid = store.selectedBuildingUid
    val moving = store.move
    store.state.buildings
        .filter { it.placed() && it.uid != moving?.uid }
        .sortedBy { it.gridX + it.gridY }
        .forEach { drawBuildingIso(it, now, tm, context, it.uid == selUid) }
    // 移动预览（最上层）：绿/红占格 + 放大建筑 + 深投影；回弹动画滑回原位
    moving?.let { m ->
        store.state.buildings.firstOrNull { it.uid == m.uid }?.let { b ->
            drawMovePreview(store, b, m, now, tm, context)
        }
    }
    // 放置预览（最上层）：绿/红占格 + 半透明建筑 + 跟随按钮
    store.place?.let { p -> drawPlacePreview(store, p, now, tm, context) }
}

private fun DrawScope.drawDecor(store: GameStore, context: Context) {
    val occupied = store.state.buildings.filter { it.placed() }
    fun blocked(gx: Int, gy: Int): Boolean = occupied.any { b ->
        val (fw, fh) = GameConfig.footprintOf(b)
        gx >= b.gridX && gx < b.gridX + fw && gy >= b.gridY && gy < b.gridY + fh
    }
    for (gy in 1 until GameConfig.GRID_N - 1) {
        for (gx in 1 until GameConfig.GRID_N - 1) {
            if (blocked(gx, gy)) continue
            val h = ((gx * 73856093) xor (gy * 19349663)) and 0x7FFFFFFF
            when {
                h % 89 == 0 -> drawDecorArt(context, "decor_pine", gx, gy, 1.7f)
                h % 97 == 0 -> drawDecorArt(context, "decor_rock", gx, gy, 1.0f)
                h % 83 == 0 -> drawDecorArt(context, "decor_bush", gx, gy, 1.3f)
                h % 79 == 0 -> drawDecorArt(context, "decor_peach", gx, gy, 1.6f)
                h % 73 == 0 -> drawDecorArt(context, "decor_bamboo", gx, gy, 1.6f)
            }
        }
    }
}

private fun DrawScope.drawDecorArt(context: Context, id: String, gx: Int, gy: Int, mult: Float) {
    val img = ArtAssets.tile(context, id) ?: return
    val (cx, cy) = GameConfig.gridToWorld(gx, gy)
    val w = GameConfig.TILE_W * mult
    val h = GameConfig.TILE_ART_H * mult
    withTransform({
        translate(cx, cy + GameConfig.TILE_H / 2f)
        scale(w / img.width, h / img.height, Offset.Zero)
        translate(-img.width / 2f, -img.height.toFloat())
    }) {
        drawImage(img)
    }
}

/** 绿/红占格预览：合法绿色半透明，冲突/越界红色 */
private fun DrawScope.drawFootprint(gx: Int, gy: Int, fw: Int, fh: Int, ok: Boolean) {
    val fill = if (ok) Color(0x5050C878) else Color(0x50E05050)
    for (dy in 0 until fh) {
        for (dx in 0 until fw) {
            val (tx, ty) = GameConfig.gridToWorld(gx + dx, gy + dy)
            val cell = footprintCell(tx, ty)
            drawPath(cell, fill)
        }
    }
}

/** 占位描边（叠加在预览贴图上方，保证绿/红信号始终可见） */
private fun DrawScope.drawFootprintStroke(gx: Int, gy: Int, fw: Int, fh: Int, ok: Boolean) {
    val edge = if (ok) Color(0xFF50C878) else Color(0xFFE05050)
    for (dy in 0 until fh) {
        for (dx in 0 until fw) {
            val (tx, ty) = GameConfig.gridToWorld(gx + dx, gy + dy)
            drawPath(footprintCell(tx, ty), edge, style = Stroke(2f))
        }
    }
}

private fun footprintCell(tx: Float, ty: Float): Path = Path().apply {
    moveTo(tx, ty - GameConfig.TILE_H / 2f)
    lineTo(tx + GameConfig.TILE_W / 2f, ty)
    lineTo(tx, ty + GameConfig.TILE_H / 2f)
    lineTo(tx - GameConfig.TILE_W / 2f, ty)
    close()
}

private fun DrawScope.drawBuildingIso(
    b: BuildingState,
    now: Long,
    tm: TextMeasurer,
    context: Context,
    selected: Boolean = false,
    lifted: Boolean = false,
    alpha: Float = 1f
) {
    val cfg = GameConfig.buildingConfig(b.type)
    val (fw, fh) = GameConfig.footprintOf(b)
    val (cx, cy) = GameConfig.buildingCenter(b)
    val (hw, hh) = GameConfig.buildingSlabHalf(b)
    val t = now / 1000f

    // 施工生长：按进度 0.6→1
    val pct = if (b.buildStartAt > 0) ((now - b.buildStartAt).toFloat() / b.buildDurationMs).coerceIn(0f, 1f) else 1f
    val growth = if (b.buildStartAt > 0) 0.6f + 0.4f * pct else 1f
    // 建造/升级完成 pop：400ms 正弦脉冲 1→1.1→1
    val pop = if (b.popStartAt > 0L) {
        1f + 0.1f * sin((PI * (now - b.popStartAt).coerceIn(0L, 400L) / 400f).toFloat()).toFloat()
    } else 1f
    val total = growth * pop * (if (lifted) GameConfig.MOVE_LIFT_SCALE else 1f)
    // 待机光效：alpha 微脉冲 ≤±5%，uid 相位错开各栋
    val glow = 1f + 0.05f * sin(t * 1.2f + b.uid * 0.7f)

    // 移动/放置离地：加深投影（底座周围阴影环 + 底座变暗）
    if (lifted) {
        drawOval(
            Color(0x40000000),
            topLeft = Offset(cx - hw - 18f, cy - hh - 16f),
            size = Size((hw + 18f) * 2f, (hh + 16f) * 2f)
        )
    }

    // 占位底座（平行四边形平台，超出占地半格作视觉外沿）
    val slab = Path().apply {
        moveTo(cx, cy - hh - 7f)
        lineTo(cx + hw + 7f, cy)
        lineTo(cx, cy + hh + 7f)
        lineTo(cx - hw - 7f, cy)
        close()
    }
    drawPath(slab, when {
        lifted -> Color(0x80302818)
        selected -> Color(0x66D9B36A)
        else -> Color(0x50443626)
    })
    drawPath(slab, if (selected && !lifted) C.GOLD else Color(0x66352818), style = Stroke(2f))

    // 等距贴图：底边对齐到底座前角（建筑脚底锚点），宽度按占位宽
    val artW = GameConfig.TILE_W * fw * total
    val img = ArtAssets.buildingIso(context, cfg.art)
    val artH = if (img != null) artW * img.height / img.width else artW * 0.62f
    if (img != null) {
        withTransform({
            translate(cx, cy + hh)
            scale(artW / img.width, artH / img.height, Offset.Zero)
            translate(-img.width / 2f, -img.height.toFloat())
        }) {
            drawImage(img, alpha = glow * alpha)
        }
    } else {
        drawRoundRect(
            buildingColor(b.type),
            topLeft = Offset(cx - artW / 2f, cy + hh - artH),
            size = Size(artW, artH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f),
            alpha = glow * alpha
        )
    }

    // 施工/升级进行中：头顶进度条 + 倒计时
    if (b.buildStartAt > 0 && !lifted) {
        val leftSec = ((b.buildDurationMs - (now - b.buildStartAt)) / 1000).coerceAtLeast(0)
        val pImg = ArtAssets.ui(context, "progress_bar")
        drawUiBarWorld(pImg, cx, cy - hh - 46f, 110f, 20f, pct)
        drawWorldText(tm, "${leftSec}s", cx, cy - hh - 62f, 13.sp, C.GOLD, true)
    }

    // 平时：小等级徽章（未选中时显示）
    if (!selected && !lifted && b.buildStartAt <= 0) {
        val bx = cx + hw + 8f
        val by = cy - 6f
        drawCircle(Color(0xE01E232E), radius = 13f, center = Offset(bx, by))
        drawCircle(C.GOLD, radius = 13f, center = Offset(bx, by), style = Stroke(1.5f))
        val layout = tm.measure(
            AnnotatedString("${b.level}"),
            TextStyle(color = C.GOLD, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        )
        drawText(layout, topLeft = Offset(bx - layout.size.width / 2f, by - layout.size.height / 2f))
    }

    if (!selected) return

    // 选中：占格菱形高亮 + 防御塔射程圈 + 名称/等级标签
    for (dy in 0 until fh) {
        for (dx in 0 until fw) {
            val (tx, ty) = GameConfig.gridToWorld(b.gridX + dx, b.gridY + dy)
            val cell = Path().apply {
                moveTo(tx, ty - GameConfig.TILE_H / 2f)
                lineTo(tx + GameConfig.TILE_W / 2f, ty)
                lineTo(tx, ty + GameConfig.TILE_H / 2f)
                lineTo(tx - GameConfig.TILE_W / 2f, ty)
                close()
            }
            drawPath(cell, Color(0x40FFD76A))
            drawPath(cell, C.GOLD, style = Stroke(1.6f))
        }
    }
    if (cfg.rangeCells > 0f) {
        val rw = GameConfig.TILE_W * GameConfig.SQRT2 * cfg.rangeCells
        val rh = GameConfig.TILE_H * GameConfig.SQRT2 * cfg.rangeCells
        drawOval(Color(0x2EFF9A3C), topLeft = Offset(cx - rw / 2f, cy - rh / 2f), size = Size(rw, rh))
        drawOval(Color(0xAAFF9A3C), topLeft = Offset(cx - rw / 2f, cy - rh / 2f), size = Size(rw, rh), style = Stroke(2f))
    }
    // 选中：名称/等级标签锚在建筑顶部上方（脚底下方会被信息面板遮挡）；
    // 施工中不显示标签，头顶进度条/倒计时已表明身份
    if (b.buildStartAt <= 0) {
        drawWorldTextBacked(tm, cfg.name, cx, cy + hh - artH - 34f, 17.sp, C.TEXT)
        drawWorldTextBacked(tm, "Lv.${b.level}", cx, cy + hh - artH - 10f, 14.sp, C.GOLD, bold = true)
    }
}

private fun DrawScope.drawPlacePreview(
    store: GameStore,
    p: PlaceState,
    now: Long,
    tm: TextMeasurer,
    context: Context
) {
    val (fw, fh) = GameConfig.footprint(p.type)
    val ok = EconomyEngine.canPlaceAt(store.state, p.type, p.gx, p.gy)
    drawFootprint(p.gx, p.gy, fw, fh, ok)
    val ghost = BuildingState(
        uid = -1, type = p.type, level = 1,
        gridX = p.gx, gridY = p.gy, footprintW = fw, footprintH = fh
    )
    drawBuildingIso(ghost, now, tm, context, selected = false, lifted = true, alpha = 0.8f)
    drawFootprintStroke(p.gx, p.gy, fw, fh, ok)
    // 确认/取消按钮（跟随预览）
    val (cc, cd) = placeButtonsWorld(p)
    drawPlaceBtn(cc, isConfirm = true)
    drawPlaceBtn(cd, isConfirm = false)
}

private fun DrawScope.drawMovePreview(
    store: GameStore,
    b: BuildingState,
    m: MoveState,
    now: Long,
    tm: TextMeasurer,
    context: Context
) {
    val (fw, fh) = GameConfig.footprintOf(b)
    if (m.revertAt > 0L) {
        // 回弹动画：从落点滑回原位（缓出），结束后由帧循环清空移动状态
        val t = ((now - m.revertAt).toFloat() / GameConfig.MOVE_REVERT_MS).coerceIn(0f, 1f)
        val e = t * t
        val gx = m.revertFromGX + (m.fromGX - m.revertFromGX) * e
        val gy = m.revertFromGY + (m.fromGY - m.revertFromGY) * e
        drawFootprint(gx.roundToInt(), gy.roundToInt(), fw, fh, ok = false)
        drawBuildingIso(b.copy(gridX = gx.roundToInt(), gridY = gy.roundToInt()), now, tm, context, lifted = true)
        drawFootprintStroke(gx.roundToInt(), gy.roundToInt(), fw, fh, ok = false)
        return
    }
    val ok = EconomyEngine.canPlaceAt(store.state, b.type, m.curGX, m.curGY, ignoreUid = b.uid)
    drawFootprint(m.curGX, m.curGY, fw, fh, ok)
    drawBuildingIso(b.copy(gridX = m.curGX, gridY = m.curGY), now, tm, context, lifted = true)
    drawFootprintStroke(m.curGX, m.curGY, fw, fh, ok)
}

/** 跟随预览的圆形确认(✓)/取消(✕)按钮（世界坐标） */
private fun DrawScope.drawPlaceBtn(c: Offset, isConfirm: Boolean) {
    val col = if (isConfirm) Color(0xFF3E8E5A) else Color(0xFFC94B4B)
    drawCircle(Color(0xE01E232E), radius = GameConfig.PLACE_BTN_R + 2f, center = c)
    drawCircle(col, radius = GameConfig.PLACE_BTN_R, center = c)
    drawCircle(Color.White, radius = GameConfig.PLACE_BTN_R, center = c, style = Stroke(2f))
    val r = GameConfig.PLACE_BTN_R * 0.45f
    if (isConfirm) {
        drawLine(Color.White, Offset(c.x - r, c.y), Offset(c.x - r * 0.35f, c.y + r * 0.6f), strokeWidth = 3.5f)
        drawLine(Color.White, Offset(c.x - r * 0.35f, c.y + r * 0.6f), Offset(c.x + r * 0.9f, c.y - r * 0.65f), strokeWidth = 3.5f)
    } else {
        drawLine(Color.White, Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r), strokeWidth = 3.5f)
        drawLine(Color.White, Offset(c.x + r, c.y - r), Offset(c.x - r, c.y + r), strokeWidth = 3.5f)
    }
}

// ---------------- 农历日历条 ----------------

@Composable
private fun CalendarBar(store: GameStore) {
    store.frame
    val s = store.state
    val pending = DefenseFlow.pendingFestival(s)
    val omen = DefenseConfig.omenFestivalOn(s.calendarDay)
    val next = DefenseConfig.nextFestival(s.calendarDay)
    UiPanel(Modifier.fillMaxWidth(), paddingH = 16.dp, paddingV = 8.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    DefenseConfig.dateLabel(s.calendarYear, s.calendarDay),
                    style = uiTextStyle(14.sp, C.GOLD, true)
                )
                Text(
                    when {
                        pending != null -> "${pending.name}兽潮已至！大殿被摧毁即游戏重来"
                        omen != null -> "预兆：${omen.omen}。明日${omen.name}兽潮，战力预算已锁定，备好守卫异兽"
                        next != null -> "下一节日：${next.first.name}（第${next.first.day}天，还有 ${next.second} 天）"
                        else -> "今年节日已过完，推进到下一年"
                    },
                    color = if (pending != null || omen != null) C.HP else C.TEXT_DIM,
                    fontSize = 11.sp, maxLines = 1
                )
            }
            UiButton(
                if (pending != null) "迎战兽潮" else "推进一天",
                UiBtnStyle.PRIMARY,
                onClick = { store.advanceDay() },
                width = 120.dp, height = 44.dp, fontSize = 14.sp
            )
        }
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
private fun PlaceModeBar(store: GameStore) {
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        UiPanel(Modifier.weight(1f).fillMaxSize(), paddingH = 16.dp, paddingV = 12.dp) {
            Text("放置模式：拖动预览，点 ✓ 确认", style = uiTextStyle(14.sp, C.GOLD, true))
        }
        Spacer(Modifier.width(8.dp))
        UiButton("确认", UiBtnStyle.PRIMARY, onClick = { store.confirmPlace() }, width = 88.dp, height = 48.dp, fontSize = 14.sp)
        Spacer(Modifier.width(8.dp))
        UiButton("取消", UiBtnStyle.SECONDARY, onClick = { store.cancelPlace() }, width = 88.dp, height = 48.dp, fontSize = 14.sp)
    }
}

@Composable
private fun MoveModeBar(store: GameStore) {
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        UiPanel(Modifier.weight(1f).fillMaxSize(), paddingH = 16.dp, paddingV = 12.dp) {
            Text("移动中：拖到目标位置松手落位", style = uiTextStyle(14.sp, C.GOLD, true))
        }
        Spacer(Modifier.width(8.dp))
        UiButton("取消", UiBtnStyle.SECONDARY, onClick = { store.cancelMove() }, width = 88.dp, height = 48.dp, fontSize = 14.sp)
    }
}

// ---------------- 建造菜单（底部横排建筑卡） ----------------

@Composable
private fun BuildPanel(
    store: GameStore,
    onPick: (BuildingType) -> Unit,
    onPickPending: (Int) -> Unit,
    onClose: () -> Unit
) {
    // 订阅帧计数：资源随产出变化，卡片可负担状态需刷新
    store.frame
    val s = store.state
    val hallLv = GameConfig.townHallLevel(s)
    UiPanel(Modifier.fillMaxWidth(), paddingH = 16.dp, paddingV = 12.dp) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("选择建筑（大殿 Lv.$hallLv）", style = uiTextStyle(16.sp, C.GOLD, true), modifier = Modifier.weight(1f))
            UiButton("关闭", UiBtnStyle.SECONDARY, onClick = onClose, width = 76.dp, height = 40.dp, fontSize = 13.sp)
        }
        if (s.pendingBuildings.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("重开保留建筑（免费放置，等级保留）", color = C.GOLD, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                s.pendingBuildings.forEachIndexed { index, pb ->
                    val cfg = GameConfig.buildingConfig(pb.type)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = C.PANEL_LIGHT,
                        modifier = Modifier.width(110.dp).clickable { onPickPending(index) }
                    ) {
                        Column(
                            Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(cfg.name, color = C.TEXT, fontSize = 12.sp, maxLines = 1)
                            Text("Lv.${pb.level} · 免费", color = C.GOLD, fontSize = 10.sp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (type in BuildingType.entries) {
                val cfg = GameConfig.buildingConfig(type)
                val cost = EconomyEngine.buildCost(type)
                val owned = s.buildings.count { it.type == type }
                val maxCount = GameConfig.buildingMaxCount(type, hallLv)
                val capped = owned >= maxCount
                val affordable = s.resources.canAfford(cost)
                val (fw, fh) = GameConfig.footprint(type)
                BuildCard(
                    type = type,
                    name = cfg.name,
                    art = cfg.art,
                    cost = cost,
                    fpText = "$fw×$fh",
                    capped = capped,
                    affordable = affordable,
                    onClick = { onPick(type) }
                )
            }
        }
    }
}

@Composable
private fun BuildCard(
    type: BuildingType,
    name: String,
    art: String,
    cost: Resources,
    fpText: String,
    capped: Boolean,
    affordable: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val bmp = ArtAssets.buildingIso(context, art)
    val enabled = !capped && affordable
    val dim = !enabled
    UiCard(
        Modifier.width(96.dp).clickable(enabled = enabled) { onClick() },
        paddingH = 10.dp, paddingV = 8.dp
    ) {
        Box(Modifier.fillMaxWidth().height(38.dp), contentAlignment = Alignment.Center) {
            if (bmp != null) {
                Image(
                    bitmap = bmp, contentDescription = name, modifier = Modifier.size(36.dp),
                    colorFilter = if (dim) uiGrayFilter else null,
                    alpha = if (dim) 0.55f else 1f
                )
            } else {
                Box(Modifier.size(36.dp).background(buildingColor(type), RoundedCornerShape(6.dp)))
            }
        }
        if (capped) {
            Text(
                "已达上限",
                style = uiTextStyle(10.sp, C.GOLD, true),
                modifier = Modifier.fillMaxWidth().textBacking(alpha = 0.5f, corner = 3, padH = 3, padV = 1),
                textAlign = TextAlign.Center
            )
        } else {
            Text(
                name,
                color = if (affordable) C.TEXT else C.TEXT_DIM,
                fontSize = 11.sp, maxLines = 1, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                fpText,
                color = C.TEXT_DIM, fontSize = 9.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(2.dp))
        CostRow(cost, affordable = affordable, iconSize = 11.dp, textSize = 10.sp)
    }
}

// ---------------- 建筑信息面板 ----------------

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
            val bmp = ArtAssets.buildingIso(LocalContext.current, cfg.art)
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                if (bmp != null) Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(34.dp))
                else Box(Modifier.size(34.dp).background(buildingColor(b.type), RoundedCornerShape(6.dp)))
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(
                    if (b.buildStartAt > 0 && b.level <= 0) "${cfg.name}  施工中" else "${cfg.name}  Lv.${b.level}",
                    style = uiTextStyle(16.sp, C.GOLD, true)
                )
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
