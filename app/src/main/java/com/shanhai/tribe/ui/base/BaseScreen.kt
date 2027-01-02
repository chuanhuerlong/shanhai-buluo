package com.shanhai.tribe.ui.base

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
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
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.TestMode
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.engine.EconomyEngine
import com.shanhai.tribe.core.model.BuildingSelection
import com.shanhai.tribe.core.model.ObstacleState
import com.shanhai.tribe.core.model.ObstacleType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.ResourceType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.render.Camera
import com.shanhai.tribe.core.render.Viewport
import com.shanhai.tribe.core.render.drawWorldText
import com.shanhai.tribe.core.render.panDeltaForScreenDrag
import com.shanhai.tribe.core.render.unapplyCamera
import com.shanhai.tribe.core.render.visibleDesignRect
import com.shanhai.tribe.core.render.visibleDesignSize
import com.shanhai.tribe.core.render.withWorldCamera
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.MoveState
import com.shanhai.tribe.ui.PlaceState
import com.shanhai.tribe.ui.Screen
import com.shanhai.tribe.ui.component.CostRow
import com.shanhai.tribe.ui.component.costStr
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
    store.frame
    val tm = rememberTextMeasurer()
    val context = LocalContext.current
    var buildPanelOpen by remember { mutableStateOf(false) }
    /** 建造面板耗材筛选（null=全部；fix12 右侧竖长面板） */
    var buildFilter by remember { mutableStateOf<ResourceType?>(null) }
    /** 筛选浮窗开关（fix13 点空白关闭：浮窗开时先关浮窗，再点空白关面板） */
    var buildFilterOpen by remember { mutableStateOf(false) }
    var chiefOpen by remember { mutableStateOf(false) }
    /** fix15 升级二次确认：待确认建筑 uid（详情页与建造页内升级统一弹窗） */
    var pendingUpgradeUid by remember { mutableStateOf<Int?>(null) }
    val requestUpgrade: (Int) -> Unit = { uid ->
        val info = EconomyEngine.upgradeConfirm(store.state, uid)
        when {
            info == null -> store.showToast("无法升级：正在施工/已达上限")
            info.type != BuildingType.WALL && !GameConfig.workerAvailable(store.state) ->
                store.showToast("匠人都在施工（${GameConfig.workersBusy(store.state)}/${GameConfig.workerCap(store.state)}），等一处完工或升级大殿增员")
            else -> pendingUpgradeUid = uid
        }
    }
    /** 选中/详情状态机：点建筑只选中，点「详情」按钮才打开二级页，点空白一并清除 */
    val selection = remember { BuildingSelection() }
    val selUid = store.selectedBuildingUid
    val sel = selUid?.let { uid -> store.state.buildings.firstOrNull { it.uid == uid } }
    val beastBuilding = sel?.takeIf {
        selection.detailUid == it.uid &&
            (it.type == BuildingType.BEAST_NEST || it.type == BuildingType.ALTAR || it.type == BuildingType.BEAST_CAMP)
    }

    Box(Modifier.fillMaxSize()) {
        BaseCanvas(store, tm, context, selection)
        // HUD（按手绘图）：左上首领圆钮+计时器，右上三资源，左下战役，右下建造，中间全是基地
        BoxWithConstraints(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            // 左上：首领/等级/设置圆钮 + 匠人（fix12：圆钮右侧顶部小字，效果同计时器，无胶囊）
            Row(Modifier.align(Alignment.TopStart), verticalAlignment = Alignment.Top) {
                ChiefButton(store) { chiefOpen = true }
                WorkerText(store, Modifier.offset(y = (-9).dp).padding(start = 10.dp))
            }
            // 计时器：贴屏幕顶边小字（无背景胶囊）
            TimerText(store, Modifier.align(Alignment.TopCenter).offset(y = (-9).dp))
            // 护盾剩余（shieldUntilAt 未到期时显示在计时器下方）
            ShieldText(store, Modifier.align(Alignment.TopCenter).offset(y = 14.dp))
            // v2.0 兽潮五分钟征兆提示（可关闭；在线时长口径）
            OmenPopupBanner(store, Modifier.align(Alignment.TopCenter).offset(y = 44.dp))
            // 右上：三资源竖排胶囊
            Column(
                Modifier.align(Alignment.TopEnd),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.End
            ) {
                val s = store.state
                val cap = GameConfig.storageCap(s)
                val prod = EconomyEngine.productionPerHour(s)
                ResourceCapsule("lingyu", "灵玉", s.resources.jade, cap.jade, prod.jade)
                ResourceCapsule("lingmu", "灵木", s.resources.wood, cap.wood, prod.wood)
                ResourceCapsule("linglu", "灵露", s.resources.dew, cap.dew, prod.dew)
                // fix12：右上只剩三资源（删仙晶与匠人胶囊，匠人移左上顶部）
            }
            // 左下：战役大方钮
            BigSquareButton("战役", Modifier.align(Alignment.BottomStart)) { store.goto(Screen.CAMPAIGN) }
            // 右下：选中建筑时名称/等级方钮出现在建造左侧（同款 UI 同尺寸），点它才开二级页
            Row(
                Modifier.align(Alignment.BottomEnd),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val selOb = store.selectedObstacleUid?.let { uid -> store.state.obstacles.firstOrNull { it.uid == uid } }
                if (selOb != null && sel == null && store.place == null && store.move == null && !buildPanelOpen) {
                    BigSquareButton("${selOb.type.label}\n铲除 木${selOb.type.clearWood}", Modifier) {
                        store.clearSelectedObstacle()
                    }
                }
                if (sel != null && store.place == null && store.move == null && !buildPanelOpen) {
                    val selCfg = GameConfig.buildingConfig(sel.type)
                    // fix16 城墙合并计数：选中钮直接显示同等级段数
                    val selLabel = when {
                        sel.level <= 0 -> "${selCfg.name}\n施工中"
                        sel.type == BuildingType.WALL -> {
                            val same = EconomyEngine.wallLevelCounts(store.state)[sel.level] ?: 1
                            "${selCfg.name}\nLv.${sel.level} ×$same"
                        }
                        else -> "${selCfg.name}\nLv.${sel.level}"
                    }
                    BigSquareButton(selLabel, Modifier) { selection.openDetail() }
                }
                BigSquareButton("建造", Modifier) { buildPanelOpen = true }
            }
            // 底部中央：放置/移动条（避开四角按钮）；建造菜单改右侧竖长面板（fix12，见下）
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .padding(horizontal = 120.dp)
                    .fillMaxWidth()
            ) {
                when {
                    store.place != null -> PlaceModeBar(store)
                    store.move != null -> MoveModeBar(store)
                }
            }
        }
        // fix13 点空白关闭建造面板：面板外透明遮罩接管点击（不误触选中建筑/移镜头）；
        // 筛选浮窗打开时先关浮窗，再点空白才关面板。面板内滚动/点击由面板自身消费，不受影响。
        if (buildPanelOpen && store.place == null && store.move == null) {
            Box(
                Modifier.fillMaxSize().clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null
                ) {
                    if (buildFilterOpen) buildFilterOpen = false else buildPanelOpen = false
                }
            )
        }
        // 建造面板（fix12）：右侧向左弹出竖长面板，约屏宽 22%，顶部「选择建筑」+筛选，列表式条目
        AnimatedVisibility(
            visible = buildPanelOpen && store.place == null && store.move == null,
            enter = slideInHorizontally(tween(220)) { it },
            exit = slideOutHorizontally(tween(180)) { it },
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            BuildSidePanel(
                store,
                filter = buildFilter,
                onFilterChange = { buildFilter = it },
                filterOpen = buildFilterOpen,
                onFilterOpenChange = { buildFilterOpen = it },
                onPick = { type -> store.startPlace(type); buildPanelOpen = false; buildFilterOpen = false },
                onPickPending = { index -> store.startPlacePending(index); buildPanelOpen = false; buildFilterOpen = false },
                onUpgradeRequest = requestUpgrade,
                onClose = { buildPanelOpen = false; buildFilterOpen = false }
            )
        }
        // 异兽建筑二级页（异兽巢训练 / 升灵台升级 / 兽营存放）
        if (beastBuilding != null && store.place == null && store.move == null) {
            BeastBuildingPanel(store, beastBuilding, { selection.closeDetail(); store.selectedBuildingUid = null }, requestUpgrade)
        }
        // 通用建筑详情页（统一模版居中面板）
        if (sel != null && selection.detailOpen && beastBuilding == null &&
            store.place == null && store.move == null && !buildPanelOpen
        ) {
            BuildingInfoPanel(store, sel, { selection.closeDetail(); store.selectedBuildingUid = null }, requestUpgrade)
        }
        if (chiefOpen) ChiefPanel(store) { chiefOpen = false }
        // fix15 升级二次确认弹窗（最上层；点空白/取消不升级）
        pendingUpgradeUid?.let { uid ->
            val info = EconomyEngine.upgradeConfirm(store.state, uid)
            if (info == null) {
                pendingUpgradeUid = null
            } else {
                UpgradeConfirmDialog(
                    store, info,
                    onCancel = { pendingUpgradeUid = null },
                    onConfirm = { pendingUpgradeUid = null; store.upgradeBuilding(uid) }
                )
            }
        }
        val hint = when {
            store.place?.type == BuildingType.WALL && store.place?.pendingIndex == -1 ->
                "城墙连续放置：按住预览拖到任意方向拐弯 · 点 ✓ 放下沿该方向继续 · ✕ 退出"
            store.place != null -> "按住建筑拖动 · 拖空白移镜头 · 点 ✓ 确认 / ✕ 取消"
            store.move != null -> "移动中：松手落位 · 点空白处或「取消」退出"
            else -> null
        }
        if (hint != null) {
            Surface(
                modifier = Modifier.align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 26.dp),
                shape = RoundedCornerShape(18.dp), color = C.PANEL
            ) {
                Text(hint, color = C.GOLD, fontSize = 14.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            }
        }
    }
}

@Composable
private fun ChiefButton(store: GameStore, onClick: () -> Unit) {
    store.frame
    val hallLv = GameConfig.townHallLevel(store.state)
    Box(
        Modifier.size(78.dp)
            .background(C.JADE, CircleShape)
            .border(3.dp, C.GOLD, CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("首领", style = uiTextStyle(17.sp, C.TEXT, true))
            Text("Lv.$hallLv · 设置", color = C.TEXT, fontSize = 10.sp)
        }
    }
}

@Composable
private fun TimerText(store: GameStore, modifier: Modifier = Modifier) {
    store.frame
    val s = store.state
    Text(
        DefenseConfig.dateLabel(s.calendarYear, s.calendarDay),
        style = uiTextStyle(11.sp, C.GOLD, true),
        modifier = modifier.padding(top = 1.dp)
    )
}

/** 匠人占用（fix12：首领圆钮右侧顶部小字，与计时器同款，无胶囊） */
@Composable
private fun WorkerText(store: GameStore, modifier: Modifier = Modifier) {
    store.frame
    val s = store.state
    Text(
        "匠人 ${GameConfig.workersBusy(s)}/${GameConfig.workerCap(s)}",
        style = uiTextStyle(11.sp, C.GOLD, true),
        modifier = modifier.padding(top = 1.dp), maxLines = 1
    )
}

/** 基地护盾剩余时间（无护盾不显示） */
@Composable
private fun ShieldText(store: GameStore, modifier: Modifier = Modifier) {
    store.frame
    val leftMs = store.state.shieldUntilAt - System.currentTimeMillis()
    if (leftMs <= 0) return
    val leftSec = leftMs / 1000
    val label = when {
        leftSec >= 3600 -> "护盾剩余 ${leftSec / 3600}时${(leftSec % 3600) / 60}分"
        leftSec >= 60 -> "护盾剩余 ${leftSec / 60}分${leftSec % 60}秒"
        else -> "护盾剩余 ${leftSec}秒"
    }
    Surface(shape = RoundedCornerShape(50), color = C.PANEL, modifier = modifier) {
        Text(label, style = uiTextStyle(12.sp, C.DEW, true),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp), maxLines = 1)
    }
}

/** 兽潮发动前 5 分钟倒计时提示（v2.0，可关闭；chief 面板可整体开关） */
@Composable
private fun OmenPopupBanner(store: GameStore, modifier: Modifier = Modifier) {
    store.frame
    val s = store.state
    if (!s.omenPopupEnabled) return
    val next = com.shanhai.tribe.core.engine.DefenseClock.nextFestival(s) ?: return
    val leftMs = next.triggerOnlineMs - s.clockOnlineMs
    if (leftMs !in 1..300_000L) return
    if (s.omenPopupDismissedKey == next.key) return
    Surface(shape = RoundedCornerShape(50), color = C.PANEL, modifier = modifier) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${next.festival.name}兽潮约 ${leftMs / 60000}分${(leftMs % 60000) / 1000}秒后发动（在线计时）",
                style = uiTextStyle(12.sp, C.GOLD, true), maxLines = 1
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "关闭", style = uiTextStyle(12.sp, C.TEXT_DIM, true),
                modifier = Modifier.clickable { store.dismissOmenPopup(next.key) }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun ResourceCapsule(iconId: String, name: String, value: Int, cap: Int, perHour: Int) {
    Surface(shape = RoundedCornerShape(50), color = C.PANEL) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ResIcon(iconId, name, size = 20.dp)
            Spacer(Modifier.width(6.dp))
            Column {
                Text(if (TestMode.enabled) "$name ∞" else if (cap > 0) "$name $value/$cap" else "$name $value", style = uiTextStyle(14.sp, C.TEXT, true), maxLines = 1, softWrap = false)
                if (perHour > 0) Text("+$perHour/时", color = C.TEXT_DIM, fontSize = 9.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun BigSquareButton(text: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(69.dp)
            .background(C.JADE, RoundedCornerShape(12.dp))
            .border(2.dp, C.GOLD, RoundedCornerShape(12.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        // 两行文字（建筑名+等级）：缩小字号并居中，保证 69dp 方钮内完整显示
        val multiLine = text.contains('\n')
        Text(
            text,
            style = uiTextStyle(if (multiLine) 14.sp else 17.sp, C.TEXT, true),
            textAlign = TextAlign.Center,
            lineHeight = if (multiLine) 17.sp else 20.sp,
            maxLines = 2
        )
    }
}

/** 首领面板：首领/大殿等级/设置（音效开关）+ 任务成就入口 */
@Composable
private fun ChiefPanel(store: GameStore, onClose: () -> Unit) {
    store.frame
    val s = store.state
    Box(
        Modifier.fillMaxSize().background(Color(0x99000000)).clickable { onClose() },
        contentAlignment = Alignment.Center
    ) {
        UiPanel(Modifier.width(440.dp).fillMaxHeight(0.94f).clickable(enabled = false) {}, paddingH = 24.dp, paddingV = 16.dp) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("部落首领", style = uiTextStyle(22.sp, C.GOLD, true), modifier = Modifier.weight(1f))
                UiButton("关闭", UiBtnStyle.SECONDARY, onClick = onClose, width = 76.dp, height = 40.dp, fontSize = 13.sp)
            }
            Spacer(Modifier.height(10.dp))
            Text("大殿等级 Lv.${GameConfig.townHallLevel(s)}　兽营人口 ${GameConfig.campBeastTotal(s)}/${GameConfig.campCapacity(s)}（${GameConfig.campBeastCount(s)} 只）",
                color = C.TEXT, fontSize = 14.sp)
            Text("防守胜场 ${s.defenseWinsTotal}　战役胜利 ${s.winsTotal}", color = C.TEXT_DIM, fontSize = 13.sp)
            Text("匠人 ${GameConfig.workersBusy(s)}/${GameConfig.workerCap(s)} 施工中　断点保护已用 ${s.defenseBreakpointsUsed}/3",
                color = C.TEXT_DIM, fontSize = 13.sp)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                UiButton(if (s.soundOn) "音效：开" else "音效：关", UiBtnStyle.SECONDARY,
                    onClick = { store.toggleSound() }, width = 130.dp, height = 48.dp, fontSize = 14.sp)
                UiButton("任务", UiBtnStyle.SECONDARY,
                    onClick = { onClose(); store.taskTab = 0; store.goto(Screen.TASKS) },
                    width = 110.dp, height = 48.dp, fontSize = 14.sp)
                UiButton(if (s.omenPopupEnabled) "兽潮提示：开" else "兽潮提示：关", UiBtnStyle.SECONDARY,
                    onClick = { store.toggleOmenPopup() }, width = 150.dp, height = 48.dp, fontSize = 14.sp)
                UiButton("成就", UiBtnStyle.SECONDARY,
                    onClick = { onClose(); store.taskTab = 1; store.goto(Screen.TASKS) },
                    width = 110.dp, height = 48.dp, fontSize = 14.sp)
            }
            if (TestMode.enabled) {
                Spacer(Modifier.height(14.dp))
                Text("【测试版 v1.0.6】资源无限 · 手动触发兽潮（中元=地图内生鬼·无视频）", style = uiTextStyle(15.sp, C.GOLD, true))
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DefenseConfig.FESTIVALS.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { f ->
                                UiButton(f.name, UiBtnStyle.PRIMARY,
                                    onClick = { onClose(); store.debugTriggerDefense(f.id) },
                                    width = 128.dp, height = 46.dp, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

// ---------------- 基地画布：手势 ----------------
//
// 手势分工（普通状态）：单指平移 / 双指缩放 → detectTransformGestures；
// 点选 → detectTapGestures；长按 350ms（位移 ≤ 12dp）→ 自定义手势块进入移动模式。
// 移动模式下：长按手势块消费全部事件（相机禁用），主指拖动吸附、第二指点空白取消、松手落位。
// 放置模式下：单指拖动预览、双指缩放+平移相机（自定义块接管），点选命中 ✓/✕ 或移动预览。

@Composable
private fun BaseCanvas(store: GameStore, tm: TextMeasurer, context: Context, selection: BuildingSelection) {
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
                        val vp = Viewport.create(size.width.toFloat(), size.height.toFloat())
                        val candZoom = (store.camZoom * zoom)
                            .coerceIn(GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX)
                        val (visW, visH) = vp.visibleDesignSize(GameConfig.BASE_W, GameConfig.BASE_H, candZoom)
                        val cam = Camera(
                            candZoom,
                            store.camPan + vp.panDeltaForScreenDrag(pan, GameConfig.BASE_W, GameConfig.BASE_H)
                        ).clampedToBounds(
                            GameConfig.BASE_W, GameConfig.BASE_H,
                            GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX,
                            TerrainRenderer.BASE.plateRect, visW, visH
                        )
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
                        store.move == null -> onBaseTap(store, off, size, selection)
                    }
                }
            }
    ) {
        val vp = Viewport.create(size.width, size.height)
        // 地形：无背景层，整片桃花谷地形随镜头一起动（空地是密林中开辟的一块）
        drawRect(Color(0xFF4F9448))
        // S18 中元转场镜头轻推（1.0→1.06，只作用绘制不改玩家镜头状态）
        val pushZoom = store.finalOmenInst?.takeIf {
            com.shanhai.tribe.ui.defense.FestivalEnvironment.configFor(it.festival.id) != null
        }?.let {
            com.shanhai.tribe.ui.defense.FestivalEnvironment.transition(
                (DefenseConfig.FINAL_OMEN_MS / 1000f - store.finalOmenLeftSec)
            ).pushZoom
        } ?: 1f
        val cam = Camera(store.camZoom * pushZoom, store.camPan)
        val visible = vp.visibleDesignRect(GameConfig.BASE_W, GameConfig.BASE_H, cam, size.width, size.height)
        withWorldCamera(vp, GameConfig.BASE_W, GameConfig.BASE_H, cam) {
            drawScene(store, tm, context, visible)
        }
    }
}

/**
 * 放置模式手势（fix13 + fix16 跟手）：按下点命中待放建筑占地（含图腾
 * 范围放宽/✓✕按钮）才拖建筑；拖空白处单指平移镜头（同普通状态
 * panDeltaForScreenDrag+clampedToBounds，1:1 跟手）；双指缩放+平移
 * 保持。点选 ✓/✕ 与点空白移预览由 tap 块处理，不变。
 * fix16：拖建筑时记录按下点抓取偏移，预览按偏移实时跟手吸附到任意
 * 方向格（手指到哪预览到哪、拐弯自然），不再把预览中心跳到手指格；
 * 建筑拖动启动阈值降到 2px（近乎按下即跟手），镜头拖动仍用 touchSlop
 * 防误触点选。
 */
private suspend fun PointerInputScope.placeModeGestures(store: GameStore) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val startPos = down.position
        // 按下点决定本手势拖建筑还是移镜头（中途不切换，避免镜头/建筑跳变）
        val dragBuilding = hitPlacePreview(store, startPos, size)
        // fix16 抓取点网格浮点坐标（拖动中保持与预览中心的偏移）
        val grabWorld = canvasToWorld(startPos, size, store)
        val grabGrid = GameConfig.worldToGridF(grabWorld.x, grabWorld.y)
        val grabPlace = store.place
        var dragStarted = false
        var lastPos = startPos
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) break
            if (pressed.size >= 2) {
                dragStarted = true
                val vp = Viewport.create(size.width.toFloat(), size.height.toFloat())
                val pan = event.calculatePan()
                val candZoom = (store.camZoom * event.calculateZoom())
                    .coerceIn(GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX)
                val (visW, visH) = vp.visibleDesignSize(GameConfig.BASE_W, GameConfig.BASE_H, candZoom)
                val cam = Camera(
                    candZoom,
                    store.camPan + vp.panDeltaForScreenDrag(pan, GameConfig.BASE_W, GameConfig.BASE_H)
                ).clampedToBounds(
                    GameConfig.BASE_W, GameConfig.BASE_H,
                    GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX,
                    TerrainRenderer.BASE.plateRect, visW, visH
                )
                store.camZoom = cam.zoom
                store.camPan = cam.pan
                event.changes.forEach { it.consume() }
                lastPos = pressed.first().position
            } else {
                val c = pressed.first()
                if (!dragStarted) {
                    // fix16：拖建筑 2px 即启动实时跟手；拖镜头保持 touchSlop
                    val threshold = if (dragBuilding) 2f else viewConfiguration.touchSlop
                    dragStarted = (c.position - startPos).getDistance() > threshold
                    if (!dragStarted) lastPos = c.position
                }
                if (dragStarted) {
                    if (dragBuilding) {
                        onPlaceDrag(store, c.position, size, grabPlace, grabGrid)
                    } else {
                        // 拖空白：单指平移镜头，建筑预览留在原地
                        val delta = c.position - lastPos
                        val vp = Viewport.create(size.width.toFloat(), size.height.toFloat())
                        val (visW, visH) = vp.visibleDesignSize(GameConfig.BASE_W, GameConfig.BASE_H, store.camZoom)
                        val cam = Camera(
                            store.camZoom,
                            store.camPan + vp.panDeltaForScreenDrag(delta, GameConfig.BASE_W, GameConfig.BASE_H)
                        ).clampedToBounds(
                            GameConfig.BASE_W, GameConfig.BASE_H,
                            GameConfig.CAM_ZOOM_MIN, GameConfig.CAM_ZOOM_MAX,
                            TerrainRenderer.BASE.plateRect, visW, visH
                        )
                        store.camPan = cam.pan
                    }
                    lastPos = c.position
                    c.consume()
                }
            }
        }
    }
}

/**
 * 按下点是否命中待放建筑（fix13）：预览占地 footprint（四边放宽 0.75 格）、
 * 建筑图腾范围（贴图高出占地，按图腾包围盒判定）、跟随的 ✓/✕ 按钮，
 * 任一命中即拖建筑；低缩放下图腾屏幕尺寸小，包围盒半宽/半高至少约 76 屏幕像素，
 * 保证手指按住建筑能拖（拖离建筑 76px 外的空白才移镜头）。
 */
private fun hitPlacePreview(store: GameStore, off: Offset, canvasSize: IntSize): Boolean {
    val place = store.place ?: return false
    val p = canvasToWorld(off, canvasSize, store)
    val (cc, cd) = placeButtonsWorld(place)
    if ((p - cc).getDistance() <= GameConfig.PLACE_BTN_R * 1.4f) return true
    if ((p - cd).getDistance() <= GameConfig.PLACE_BTN_R * 1.4f) return true
    val (fw, fh) = GameConfig.footprint(place.type)
    val (gxf, gyf) = GameConfig.worldToGridF(p.x, p.y)
    val pad = 0.75f
    if (gxf >= place.gx - 0.5f - pad && gxf <= place.gx + fw - 0.5f + pad &&
        gyf >= place.gy - 0.5f - pad && gyf <= place.gy + fh - 0.5f + pad
    ) return true
    // 图腾包围盒：中心在占地中心上方约 1/4 贴图宽处
    val (cx, cy) = GameConfig.gridToWorld(place.gx + (fw - 1) / 2f, place.gy + (fh - 1) / 2f)
    val vp = Viewport.create(canvasSize.width.toFloat(), canvasSize.height.toFloat())
    val worldPerPx = 1f / (vp.scale * vp.fit(GameConfig.BASE_W, GameConfig.BASE_H).scale * store.camZoom)
    val minHalf = 76f * worldPerPx
    val halfW = maxOf(GameConfig.TILE_W * fw / 2f + 24f, minHalf)
    val halfH = maxOf(GameConfig.TILE_W * fw * 0.6f, minHalf)
    val centerY = cy - GameConfig.TILE_W * fw * 0.25f
    return kotlin.math.abs(p.x - cx) <= halfW && kotlin.math.abs(p.y - centerY) <= halfH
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

private fun onBaseTap(store: GameStore, off: Offset, canvasSize: IntSize, selection: BuildingSelection) {
    val p = canvasToWorld(off, canvasSize, store)
    // 建筑命中（排序靠前的优先）
    val hit = store.state.buildings
        .filter { it.placed() }
        .sortedByDescending { it.gridX + it.gridY }
        .firstOrNull { hitBuilding(it, p.x, p.y) }
    // 点选（含点空白）先关详情并清标记，再设选中：下次点建筑只选中不开详情
    selection.tapBuilding(hit?.uid)
    store.selectedBuildingUid = selection.selectedUid
    // 未命中建筑时点选障碍物（实体占格），点空白一并取消障碍物选中
    store.selectedObstacleUid = if (hit == null) {
        val (gxf, gyf) = GameConfig.worldToGridF(p.x, p.y)
        store.state.obstacles
            .sortedByDescending { it.gridX + it.gridY }
            .firstOrNull {
                gxf >= it.gridX - 0.5f && gxf <= it.gridX + it.type.footprint - 0.5f &&
                    gyf >= it.gridY - 0.5f && gyf <= it.gridY + it.type.footprint - 0.5f
            }?.uid
    } else null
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

/**
 * 放置拖动（fix16 跟手吸附）：以按下时的预览格与抓取点为基准，
 * 预览保持抓取偏移实时跟随手指、吸附到任意方向最近格；城墙拖动
 * 换格同时更新放置方向（GameStore.movePlaceTo），拐弯后放下沿
 * 新方向连续续放。grabPlace 为按下时预览快照（拖动中预览格变化
 * 不影响偏移基准）。
 */
private fun onPlaceDrag(
    store: GameStore,
    off: Offset,
    canvasSize: IntSize,
    grabPlace: PlaceState?,
    grabGrid: Pair<Float, Float>
) {
    val place = store.place ?: return
    val base = grabPlace ?: place
    val p = canvasToWorld(off, canvasSize, store)
    val (fingerGxF, fingerGyF) = GameConfig.worldToGridF(p.x, p.y)
    val (fw, fh) = GameConfig.footprint(place.type)
    val (gx, gy) = EconomyEngine.placeDragTarget(
        base.gx, base.gy, grabGrid.first, grabGrid.second,
        fingerGxF, fingerGyF, fw, fh
    )
    if (gx != place.gx || gy != place.gy) store.movePlaceTo(gx, gy)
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

private fun DrawScope.drawScene(store: GameStore, tm: TextMeasurer, context: Context, visible: androidx.compose.ui.geometry.Rect) {
    // 在绘制块内订阅帧状态：Canvas 仅在绘制块读取的快照状态变化时重绘
    store.frame
    val now = System.currentTimeMillis()
    // 桃花谷地形后层：地面+后排密林（建筑之前）
    // S21：背景山海黑化刀山火海（征兆渐入/成功后渐退，防守画面同口径）
    val terrainHell = when {
        store.finalOmenInst != null &&
            com.shanhai.tribe.ui.defense.FestivalEnvironment.configFor(
                store.finalOmenInst!!.festival.id) != null ->
            com.shanhai.tribe.ui.defense.FestivalEnvironment.hellAlpha(
                com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.OMEN,
                (DefenseConfig.FINAL_OMEN_MS / 1000f - store.finalOmenLeftSec).coerceIn(0f, 15f))
        store.zhongyuanDark == 2 ->
            com.shanhai.tribe.ui.defense.FestivalEnvironment.hellAlpha(
                com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.RETREAT,
                store.zhongyuanRetreatSec)
        else -> 0f
    }
    with(TerrainRenderer) {
        drawTerrainBack(context, TerrainRenderer.BASE, visible, store.camZoom, terrainHell)
    }
    // S15 节日动态环境层（中元验证）：远景+地面符文在建筑之前（世界坐标），
    // 幽冥灯装饰进下方同一 Y 排序队列；屏幕色调/雾/粒子在 OmenOverlay。
    val omenCfg = store.finalOmenInst?.let {
        com.shanhai.tribe.ui.defense.FestivalEnvironment.configFor(it.festival.id)
    }
    // S21 暗黑阶段：征兆渐入刀山火海；防守成功回基地后渐退恢复
    val darkStage = when {
        omenCfg != null -> com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.OMEN
        store.zhongyuanDark == 2 -> com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.RETREAT
        else -> com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.NONE
    }
    val envCfg = omenCfg ?: if (darkStage !=
        com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.NONE)
        com.shanhai.tribe.ui.defense.FestivalEnvironment.ZHONGYUAN else null
    val envElapsed = when (darkStage) {
        com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.OMEN ->
            (DefenseConfig.FINAL_OMEN_MS / 1000f - store.finalOmenLeftSec).coerceIn(0f, 15f)
        com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.RETREAT ->
            12f + store.zhongyuanRetreatSec // 锚点鬼火残留随渐退消散
        else -> 0f
    }
    val envPhase = if (envCfg != null)
        com.shanhai.tribe.ui.defense.FestivalEnvironment.darkPhase(
            darkStage,
            if (darkStage == com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.RETREAT)
                store.zhongyuanRetreatSec else envElapsed
        ) else null
    val hellAlpha = com.shanhai.tribe.ui.defense.FestivalEnvironment.hellAlpha(
        darkStage,
        if (darkStage == com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.RETREAT)
            store.zhongyuanRetreatSec else envElapsed
    )
    if (envCfg != null && envPhase != null) {
        with(com.shanhai.tribe.ui.defense.FestivalEnvironment) {
            drawBackdrop(envCfg, envPhase.backdrop, envElapsed, context, visible)
            drawGround(
                envCfg, envPhase.ground, envElapsed, visible,
                pulse = envPhase.pulse,
                quakeWave = if (envElapsed < 2f) envElapsed / 2f else 0f,
                context = context, hellAlpha = hellAlpha
            )
        }
    }
    // S19 地图事件：锚点（坟地/裂隙/池边/建筑阴影）地面层在建筑之前；
    // 鬼影/村民/锚点粒子进下方同一 Y 排序队列（世界坐标，能被建筑遮挡）。
    val ambientSec = now / 1000f
    val mapAnchors = if (envCfg != null) com.shanhai.tribe.ui.defense.ZhongyuanMapEvent.anchors(
        store.state.buildings.filter { it.placed() }.map { it.gridX to it.gridY }
    ) else emptyList()
    if (envCfg != null) {
        with(com.shanhai.tribe.ui.defense.ZhongyuanMapEvent) {
            drawAnchorGround(envCfg, mapAnchors, envElapsed)
        }
    }
    // 建筑与障碍物实体同深度排序绘制（后 → 前）；移动中的建筑跳过原位
    val selUid = store.selectedBuildingUid
    val moving = store.move
    val drawables = mutableListOf<Pair<Int, () -> Unit>>()
    store.state.obstacles.forEach { ob ->
        drawables.add((ob.gridX + ob.gridY) to { drawObstacle(store, context, ob) })
    }
    // fix16 城墙朝向：沿 gx 相接的墙段水平镜像绘制（素材长轴沿 gy）
    val wallCells = store.state.buildings
        .filter { it.type == BuildingType.WALL && it.placed() }
        .map { it.gridX to it.gridY }.toSet()
    store.state.buildings
        .filter { it.placed() && it.uid != moving?.uid }
        .forEach { b ->
            val flip = b.type == BuildingType.WALL &&
                GameConfig.wallFlipX(wallCells, b.gridX, b.gridY)
            drawables.add((b.gridX + b.gridY) to {
                drawBuildingIso(b, now, tm, context, b.uid == selUid, flipX = flip,
                    envRim = envPhase?.decor ?: 0f)
            })
        }
    if (envCfg != null && envPhase != null && envPhase.decor > 0.01f) {
        com.shanhai.tribe.ui.defense.FestivalEnvironment.DECOR_CELLS
            .forEachIndexed { idx, (gx, gy) ->
                drawables.add((gx + gy) to {
                    with(com.shanhai.tribe.ui.defense.FestivalEnvironment) {
                        drawDecor(envCfg, idx, gx, gy, envPhase.decor, envElapsed, context)
                    }
                })
            }
    }
    // S19 村民：平时游走（无征兆也存在），中元征兆中回头/突变/惊逃
    for (vi in 0 until com.shanhai.tribe.ui.defense.ZhongyuanMapEvent.VILLAGER_COUNT) {
        val vs = com.shanhai.tribe.ui.defense.ZhongyuanMapEvent.villager(
            vi, ambientSec,
            if (darkStage == com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.OMEN)
                envElapsed else null
        )
        drawables.add(vs.depth.roundToInt() to {
            with(com.shanhai.tribe.ui.defense.ZhongyuanMapEvent) {
                drawVillager(vs, if (darkStage ==
                    com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.OMEN)
                    envElapsed else ambientSec, context)
            }
        })
    }
    if (envCfg != null &&
        darkStage == com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.OMEN) {
        // 鬼影实体三来源（钻地/飞入/突变），深度进同一排序
        com.shanhai.tribe.ui.defense.ZhongyuanMapEvent.ghostsAt(envElapsed, ambientSec)
            .forEach { g ->
                drawables.add(g.depth.roundToInt() to {
                    with(com.shanhai.tribe.ui.defense.ZhongyuanMapEvent) {
                        drawGhost(g, envElapsed, context)
                    }
                })
            }
    }
    if (envCfg != null) {
        // 锚点鬼火/纸钱：从锚点冒出，按锚点深度排序；渐退期随暗黑消散
        com.shanhai.tribe.ui.defense.ZhongyuanMapEvent
            .anchoredParticles(mapAnchors, envElapsed)
            .forEach { p ->
                val pp = if (darkStage ==
                    com.shanhai.tribe.ui.defense.FestivalEnvironment.DarkStage.RETREAT)
                    p.copy(alpha = p.alpha * hellAlpha) else p
                drawables.add(pp.anchor.depth.roundToInt() to {
                    with(com.shanhai.tribe.ui.defense.ZhongyuanMapEvent) {
                        drawAnchoredParticle(envCfg, pp, envElapsed, context)
                    }
                })
            }
    }
    drawables.sortedBy { it.first }.forEach { it.second() }
    // 地形前层：南侧前排树遮挡建筑脚（部落冲突式遮边）
    with(TerrainRenderer) { drawTerrainFront(context, TerrainRenderer.BASE, visible, store.camZoom) }
    // 移动预览（最上层）：绿/红占格 + 放大建筑 + 深投影；回弹动画滑回原位
    moving?.let { m ->
        store.state.buildings.firstOrNull { it.uid == m.uid }?.let { b ->
            drawMovePreview(store, b, m, now, tm, context)
        }
    }
    // 放置预览（最上层）：绿/红占格 + 半透明建筑 + 跟随按钮
    store.place?.let { p -> drawPlacePreview(store, p, now, tm, context) }
}

/** 障碍物实体绘制（杂草/树木/石块），选中时画金色占格描边 */
private fun DrawScope.drawObstacle(store: GameStore, context: Context, ob: ObstacleState) {
    val f = ob.type.footprint
    if (store.selectedObstacleUid == ob.uid) {
        drawFootprint(ob.gridX, ob.gridY, f, f, ok = true)
        drawFootprintStroke(ob.gridX, ob.gridY, f, f, ok = true)
    }
    val (art, mult) = when (ob.type) {
        ObstacleType.WEED -> "decor_bush" to 1.3f
        ObstacleType.TREE -> (if (ob.uid % 2 == 0) "decor_pine" else "decor_peach") to 3.2f
        ObstacleType.ROCK -> "decor_rock" to 2.0f
    }
    // 以占地中心为锚点绘制（多格障碍物居中）
    val cx = ob.gridX + (f - 1) / 2f
    val cy = ob.gridY + (f - 1) / 2f
    val img = ArtAssets.tile(context, art) ?: return
    val (wx, wy) = GameConfig.gridToWorld(cx, cy)
    val w = GameConfig.TILE_W * mult
    val h = GameConfig.TILE_ART_H * mult
    withTransform({
        translate(wx, wy + GameConfig.TILE_H / 2f)
        scale(w / img.width, h / img.height, Offset.Zero)
        translate(-img.width / 2f, -img.height.toFloat())
    }) {
        drawImage(img, filterQuality = FilterQuality.High)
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
    alpha: Float = 1f,
    /** fix16 城墙沿 gx 相接时水平镜像（素材长轴沿 gy） */
    flipX: Boolean = false,
    /** S16 节日环境层强度 0..1：建筑幽蓝光晕 rim（与暗色异象分离） */
    envRim: Float = 0f
) {
    val cfg = GameConfig.buildingConfig(b.type)
    val (fw, fh) = GameConfig.footprintOf(b)
    val (cx, cy) = GameConfig.buildingCenter(b)
    val (hw, hh) = GameConfig.buildingSlabHalf(b)
    val t = now / 1000f

    // 施工进度（头顶进度条用）；fix15 施工中改统一施工建模，不再缩放生长
    val pct = if (b.buildStartAt > 0) ((now - b.buildStartAt).toFloat() / b.buildDurationMs).coerceIn(0f, 1f) else 1f
    // 建造/升级完成 pop：400ms 正弦脉冲 1→1.1→1
    val pop = if (b.popStartAt > 0L) {
        1f + 0.1f * sin((PI * (now - b.popStartAt).coerceIn(0L, 400L) / 400f).toFloat()).toFloat()
    } else 1f
    val total = pop * (if (lifted) GameConfig.MOVE_LIFT_SCALE else 1f)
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

    // 占位底座（菱形平台，fix16 外沿按占地比例：旧固定 +7 对 1×1
    // 城墙宽出占地 29%，是墙段与占地菱形错位的一大来源）
    val (overX, overY) = GameConfig.slabOverhang(hw)
    val slab = Path().apply {
        moveTo(cx, cy - hh - overY)
        lineTo(cx + hw + overX, cy)
        lineTo(cx, cy + hh + overY)
        lineTo(cx - hw - overX, cy)
        close()
    }
    drawPath(slab, when {
        lifted -> Color(0x80302818)
        selected -> Color(0x66D9B36A)
        else -> Color(0x50443626)
    })
    drawPath(slab, if (selected && !lifted) C.GOLD else Color(0x66352818), style = Stroke(2f))

    // 等距贴图（fix15 对齐占地 + fix16 城墙墙体锚点）：施工中统一施工
    // 建模；按素材实测几何缩放+平移，使底座宽=占地宽、对齐锚点与占地
    // 中心重合（城墙锚点为墙体底面中心，整图东南移使墙体居中格内；
    // 镜像时横向平移取反）。施工素材缺失时回退本体建模，缺图不崩。
    val artId = GameConfig.displayArt(b)
    val draw = GameConfig.buildingArtDraw(artId, hw * 2f)
    val artW = draw.artW * total
    val dx = (if (flipX) -draw.dx else draw.dx) * total
    val dy = draw.dy * total
    val img = ArtAssets.buildingIso(context, artId)
        ?: if (artId != cfg.art) ArtAssets.buildingIso(context, cfg.art) else null
    val artH = if (img != null) artW * img.height / img.width else artW * 0.62f
    if (envRim > 0.01f && !lifted) {
        // S16 幽蓝 rim：贴图后光晕 + 底座地面光，让建筑从暗色异象中浮起
        val haloC = Offset(cx + dx, cy + hh + dy - artH * 0.52f)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFF5FD4FF).copy(alpha = 0.16f * envRim), Color.Transparent),
                center = haloC, radius = artW * 0.66f
            ),
            radius = artW * 0.66f, center = haloC
        )
        drawOval(
            brush = Brush.radialGradient(
                listOf(Color(0xFF5FD4FF).copy(alpha = 0.20f * envRim), Color.Transparent),
                center = Offset(cx, cy), radius = hw * 1.25f
            ),
            topLeft = Offset(cx - hw * 1.25f, cy - hh * 1.25f),
            size = Size(hw * 2.5f, hh * 2.5f)
        )
    }
    if (img != null) {
        withTransform({
            translate(cx + dx, cy + hh + dy)
            scale(
                (if (flipX) -artW else artW) / img.width,
                artH / img.height, Offset.Zero
            )
            translate(-img.width / 2f, -img.height.toFloat())
        }) {
            drawImage(img, alpha = glow * alpha, filterQuality = FilterQuality.High)
        }
    } else {
        // 新建筑无美术素材：色块+首字兜底，缺图不崩
        drawRoundRect(
            buildingColor(b.type),
            topLeft = Offset(cx + dx - artW / 2f, cy + hh + dy - artH),
            size = Size(artW, artH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f),
            alpha = glow * alpha
        )
        drawWorldText(tm, cfg.name.take(1), cx, cy + hh + dy - artH / 2f, 28.sp, Color.White, true)
    }

    // 施工/升级进行中：头顶进度条 + 倒计时
    if (b.buildStartAt > 0 && !lifted) {
        val leftSec = ((b.buildDurationMs - (now - b.buildStartAt)) / 1000).coerceAtLeast(0)
        val pImg = ArtAssets.ui(context, "progress_bar")
        drawUiBarWorld(pImg, cx, cy - hh - 46f, 110f, 20f, pct)
        drawWorldText(tm, "${leftSec}s", cx, cy - hh - 62f, 13.sp, C.GOLD, true)
    }

    if (!selected) return

    // 选中：占格菱形高亮 + 防御塔射程圈（名称/等级只在右下按钮显示）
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
    // fix16 预览朝向：连续放置按当前方向（gx 向镜像），拐弯拖动时
    // 预览段实时转向；重开保留段按相邻墙段判定
    val flip = p.type == BuildingType.WALL && if (p.pendingIndex == -1) {
        p.dirX != 0
    } else {
        val cells = store.state.buildings
            .filter { it.type == BuildingType.WALL && it.placed() }
            .map { it.gridX to it.gridY }.toSet()
        GameConfig.wallFlipX(cells, p.gx, p.gy)
    }
    drawBuildingIso(
        ghost, now, tm, context, selected = false, lifted = true, alpha = 0.8f,
        flipX = flip
    )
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
    // fix16 移动中的墙段按目标格相邻墙段判定朝向
    val flip = b.type == BuildingType.WALL && GameConfig.wallFlipX(
        store.state.buildings
            .filter { it.type == BuildingType.WALL && it.placed() && it.uid != b.uid }
            .map { it.gridX to it.gridY }.toSet(),
        m.curGX, m.curGY
    )
    drawBuildingIso(
        b.copy(gridX = m.curGX, gridY = m.curGY), now, tm, context,
        lifted = true, flipX = flip
    )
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

/**
 * 升级二次确认弹窗（fix15）：详情页与建造页内升级统一口径。
 * 显示建筑名、Lv.x→Lv.y、实际耗材（含灵韵折扣）、耗时与匠人占用；
 * 点空白/「取消」不升级，「确认升级」才真正扣费施工。
 */
@Composable
private fun UpgradeConfirmDialog(
    store: GameStore,
    info: EconomyEngine.UpgradeConfirm,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    store.frame
    val cfg = GameConfig.buildingConfig(info.type)
    val affordable = TestMode.canAfford(store.state, info.cost)
    Box(
        Modifier.fillMaxSize().background(Color(0x99000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null
            ) { onCancel() },
        contentAlignment = Alignment.Center
    ) {
        UiPanel(
            Modifier.width(420.dp).clickable(enabled = false) {},
            paddingH = 24.dp, paddingV = 18.dp
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text("确认升级？", style = uiTextStyle(20.sp, C.GOLD, true))
                Spacer(Modifier.height(10.dp))
                Text(
                    "${cfg.name}　Lv.${info.fromLevel} → Lv.${info.toLevel}",
                    style = uiTextStyle(16.sp, C.TEXT, true), maxLines = 1
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("耗材 ", color = C.TEXT_DIM, fontSize = 13.sp)
                    CostRow(info.cost, affordable, iconSize = 16.dp, textSize = 14.sp)
                    Text(
                        "　耗时 ${fmtBuildDuration(info.timeSec)}",
                        color = C.TEXT_DIM, fontSize = 13.sp, maxLines = 1
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    // fix16 合并条目点击只升其中一段，确认弹窗明示同级段数
                    if (info.type == BuildingType.WALL) {
                        val same = EconomyEngine.wallLevelCounts(store.state)[info.fromLevel] ?: 1
                        "城墙升级瞬时完成，不占匠人；同为 Lv.${info.fromLevel} 共 $same 段，本次只升级其中一段"
                    }
                    else "施工占用 1 名匠人（当前 ${GameConfig.workersBusy(store.state)}/${GameConfig.workerCap(store.state)}）",
                    color = C.TEXT_DIM, fontSize = 12.sp, maxLines = 1
                )
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    UiButton(
                        "取消", UiBtnStyle.SECONDARY, onClick = onCancel,
                        width = 110.dp, height = 48.dp, fontSize = 15.sp
                    )
                    Spacer(Modifier.width(12.dp))
                    UiButton(
                        "确认升级", UiBtnStyle.PRIMARY, onClick = onConfirm,
                        width = 140.dp, height = 48.dp, fontSize = 15.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaceModeBar(store: GameStore) {
    store.frame
    val place = store.place
    val label = if (place?.type == BuildingType.WALL && place.pendingIndex == -1) {
        val owned = store.state.buildings.count { it.type == BuildingType.WALL }
        val cap = GameConfig.buildingMaxCount(BuildingType.WALL, GameConfig.townHallLevel(store.state))
        val cost = EconomyEngine.buildCost(BuildingType.WALL)
        "城墙连续放置中（已建 $owned/$cap · 单段${costStr(cost)}）：按住预览拖动拐弯，点 ✓ 放下沿该方向继续，✕ 退出"
    } else {
        "放置模式：按住建筑拖动，拖空白移镜头，点 ✓ 确认"
    }
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        UiPanel(Modifier.weight(1f).fillMaxSize(), paddingH = 16.dp, paddingV = 12.dp) {
            Text(label, style = uiTextStyle(14.sp, C.GOLD, true), maxLines = 1)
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

// ---------------- 建造面板（fix12 右侧竖长面板 + fix13 新建/升级条目） ----------------

/**
 * 右侧向左弹出的竖长建造面板（fix12 形态 + fix13 逻辑）：
 * - 面板固定宽度（屏宽 24%，208~320dp），筛选浮窗 Box overlay 悬浮在面板左侧，
 *   打开/关闭浮窗不改变面板位置与宽度（fix13 修筛选挤压详情页）；
 * - 只显示当前能新建的与能升级的（EconomyEngine.buildPanelEntries 口径），
 *   新建点选进放置流程，升级点选先弹二次确认（fix15，与详情页一致）；
 * - 筛选按条目耗材分类，同时作用于新建与升级，状态跨开关保留；
 * - 重开保留建筑置顶免费放置，不受筛选。
 */
@Composable
private fun BuildSidePanel(
    store: GameStore,
    filter: ResourceType?,
    onFilterChange: (ResourceType?) -> Unit,
    filterOpen: Boolean,
    onFilterOpenChange: (Boolean) -> Unit,
    onPick: (BuildingType) -> Unit,
    onPickPending: (Int) -> Unit,
    /** fix15：建造页内升级同样先弹二次确认，与详情页一致 */
    onUpgradeRequest: (Int) -> Unit,
    onClose: () -> Unit
) {
    // 订阅帧计数：资源随产出变化，条目可负担状态需刷新；升级施工后条目即时消失
    store.frame
    val s = store.state
    val hallLv = GameConfig.townHallLevel(s)
    val entries = EconomyEngine.buildPanelEntries(s, filter)
    BoxWithConstraints(Modifier.fillMaxHeight()) {
        // 面板固定宽度：不随筛选浮窗出现而被挤（fix13）
        val panelW = (maxWidth * 0.24f).coerceIn(208.dp, 320.dp)
        // 外层预留浮窗宽度（150+8），面板贴右；浮窗 overlay 悬浮覆盖左侧区域
        Box(Modifier.fillMaxHeight().width(panelW + 158.dp)) {
            Surface(
                color = C.PANEL,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(panelW)
                    .border(1.dp, C.GOLD)
                    // 面板内空白点击自消费，不穿透到外层关闭遮罩（fix13）
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null
                    ) {}
            ) {
                Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 10.dp)) {
                    // 顶部：关闭 + 选择建筑（居中）
                    Box(Modifier.fillMaxWidth()) {
                        Text(
                            "✕", style = uiTextStyle(16.sp, C.TEXT, true),
                            modifier = Modifier.align(Alignment.CenterStart)
                                .clickable { onClose() }.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                        Text(
                            "选择建筑", style = uiTextStyle(19.sp, C.GOLD, true),
                            modifier = Modifier.align(Alignment.Center), maxLines = 1
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    // 大殿等级 + 筛选按钮（绿色，效果图同款）
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("大殿 Lv.$hallLv", color = C.TEXT_DIM, fontSize = 11.sp, maxLines = 1,
                            modifier = Modifier.weight(1f))
                        Surface(
                            shape = RoundedCornerShape(6.dp), color = Color(0xFF1E9E4A),
                            modifier = Modifier.clickable { onFilterOpenChange(!filterOpen) }
                        ) {
                            Text(
                                if (filter == null) "筛选 ▾" else "${filter.label}耗材 ▾",
                                style = uiTextStyle(13.sp, Color.White, true),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                maxLines = 1
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        // 重开保留建筑（免费放置，等级保留）：始终置顶，不受筛选影响
                        if (s.pendingBuildings.isNotEmpty()) {
                            Text("重开保留建筑（免费放置）", color = C.GOLD, fontSize = 11.sp, maxLines = 1)
                            // fix16：同等级保留城墙合并一条计数，点击放置其中一段
                            for (group in EconomyEngine.pendingBuildGroups(s)) {
                                val cfg = GameConfig.buildingConfig(group.type)
                                BuildListEntry(
                                    type = group.type, name = cfg.name, art = cfg.art,
                                    badgeText = if (group.count > 1) "×${group.count} 段" else null,
                                    badgeUpgrade = false,
                                    countText = if (group.count > 1) {
                                        "Lv.${group.level} · 同级 ${group.count} 段合并"
                                    } else {
                                        "Lv.${group.level}"
                                    },
                                    cost = Resources.ZERO,
                                    freeText = "免费", timeText = null, dim = false, affordable = true
                                ) { onPickPending(group.index) }
                            }
                        }
                        // fix13 只显示能新建/能升级；fix16 同等级城墙升级合并
                        // 一条并计数（徽标 ×N 段），点击只升其中一段
                        for (entry in entries) {
                            val cfg = GameConfig.buildingConfig(entry.type)
                            val affordable = TestMode.canAfford(s, entry.cost)
                            val (fw, fh) = GameConfig.footprint(entry.type)
                            BuildListEntry(
                                type = entry.type, name = cfg.name, art = cfg.art,
                                badgeText = when {
                                    entry.isUpgrade && entry.count > 1 ->
                                        "升级 Lv.${entry.fromLevel}→Lv.${entry.fromLevel + 1} ×${entry.count}段"
                                    entry.isUpgrade ->
                                        "升级 Lv.${entry.fromLevel}→Lv.${entry.fromLevel + 1}"
                                    else -> "新建"
                                },
                                badgeUpgrade = entry.isUpgrade,
                                countText = when {
                                    entry.isUpgrade && entry.count > 1 ->
                                        "同级 ${entry.count} 段合并 · 总量 ${entry.owned}/${entry.maxCount}"
                                    entry.isUpgrade -> "数量 ${entry.owned}/${entry.maxCount}"
                                    else -> "数量 ${entry.owned}/${entry.maxCount} · $fw×$fh"
                                },
                                cost = entry.cost, freeText = null,
                                timeText = fmtBuildDuration(entry.timeSec),
                                dim = !affordable, affordable = affordable
                            ) {
                                // 资源不足置灰但可点：走 toast 提示，不禁用到无反馈
                                val uid = entry.upgradeUid
                                if (uid != null) {
                                    // fix15：页内升级先弹二次确认（与详情页一致），
                                    // 确认后施工、条目即时从列表消失；资源不足 toast 缺口
                                    if (affordable) onUpgradeRequest(uid)
                                    else store.showToast("资源不足，无法升级${cfg.name}：还差${gapStr(s.resources, entry.cost)}")
                                } else if (affordable) {
                                    onPick(entry.type)
                                } else {
                                    store.showToast("资源不足，无法新建${cfg.name}：还差${gapStr(s.resources, entry.cost)}")
                                }
                            }
                        }
                        if (entries.isEmpty() && s.pendingBuildings.isEmpty()) {
                            Text(
                                if (filter == null) "当前没有可新建或可升级的建筑\n升级大殿可解锁更多"
                                else "该耗材分类下暂无可新建/升级条目",
                                color = C.TEXT_DIM, fontSize = 12.sp,
                                modifier = Modifier.padding(vertical = 18.dp, horizontal = 4.dp)
                            )
                        }
                    }
                }
            }
            // 筛选浮窗：悬浮覆盖在面板左侧（overlay），不参与面板布局（fix13）
            if (filterOpen) {
                Box(Modifier.align(Alignment.TopStart)) {
                    BuildFilterPopup(filter) { picked ->
                        onFilterChange(picked)
                        onFilterOpenChange(false)
                    }
                }
            }
        }
    }
}

/** 建造/升级耗时文案：秒 → s/分/时 */
private fun fmtBuildDuration(sec: Int): String = when {
    sec < 60 -> "${sec}s"
    sec < 3600 -> if (sec % 60 == 0) "${sec / 60}分" else "${sec / 60}分${sec % 60}s"
    sec % 3600 == 0 -> "${sec / 3600}时"
    else -> "${sec / 3600}时${(sec % 3600) / 60}分"
}

/** 筛选浮窗（面板左侧 overlay）：全部/灵玉耗材/灵木耗材/灵露耗材，选中绿底+✓ */
@Composable
private fun BuildFilterPopup(current: ResourceType?, onPick: (ResourceType?) -> Unit) {
    val options: List<Pair<ResourceType?, String>> = listOf(
        null to "全部",
        ResourceType.JADE to "灵玉耗材",
        ResourceType.WOOD to "灵木耗材",
        ResourceType.DEW to "灵露耗材"
    )
    Surface(
        shape = RoundedCornerShape(10.dp), color = C.PANEL,
        modifier = Modifier.padding(top = 64.dp).width(150.dp).border(1.dp, C.GOLD, RoundedCornerShape(10.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null
            ) {}
    ) {
        Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((value, label) in options) {
                val selected = value == current
                Surface(
                    shape = RoundedCornerShape(7.dp),
                    color = if (selected) Color(0xFF1E9E4A) else C.PANEL_LIGHT,
                    modifier = Modifier.fillMaxWidth().clickable { onPick(value) }
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when (value) {
                            ResourceType.JADE -> ResIcon("lingyu", "灵玉", size = 16.dp)
                            ResourceType.WOOD -> ResIcon("lingmu", "灵木", size = 16.dp)
                            ResourceType.DEW -> ResIcon("linglu", "灵露", size = 16.dp)
                            null -> Spacer(Modifier.width(16.dp))
                        }
                        Spacer(Modifier.width(7.dp))
                        Text(label, style = uiTextStyle(14.sp, C.TEXT, true),
                            modifier = Modifier.weight(1f), maxLines = 1)
                        if (selected) Text("✓", style = uiTextStyle(14.sp, Color.White, true))
                    }
                }
            }
        }
    }
}

/**
 * 建造列表条目（fix13）：左圆缩略图 + 右侧名称/新建·升级徽标/数量/耗时/耗材。
 * 资源不足置灰但仍可点（点击出 toast 提示）。
 */
@Composable
private fun BuildListEntry(
    type: BuildingType,
    name: String,
    art: String,
    badgeText: String?,
    badgeUpgrade: Boolean,
    countText: String,
    cost: Resources,
    freeText: String?,
    timeText: String?,
    dim: Boolean,
    affordable: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val bmp = ArtAssets.buildingIso(context, art)
    Surface(
        shape = RoundedCornerShape(10.dp), color = C.PANEL_LIGHT,
        modifier = Modifier.fillMaxWidth().clickable { onClick() }
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(48.dp).background(C.BG_DEEP, CircleShape)
                    .border(1.5.dp, C.GOLD, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp, contentDescription = name, modifier = Modifier.size(42.dp),
                        colorFilter = if (dim) uiGrayFilter else null,
                        alpha = if (dim) 0.55f else 1f
                    )
                } else {
                    Box(
                        Modifier.size(42.dp).background(buildingColor(type), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(name.take(1), style = uiTextStyle(17.sp, Color.White, true))
                    }
                }
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                // 第一行：名称（完整显示）+ 耗材；第二行：新建/升级徽标 + 数量/耗时
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, style = uiTextStyle(15.sp, if (dim) C.TEXT_DIM else C.TEXT, true),
                        maxLines = 1, modifier = Modifier.weight(1f))
                    if (timeText != null) {
                        Text("$timeText ", color = C.TEXT_DIM, fontSize = 10.sp, maxLines = 1)
                    }
                    if (freeText != null) {
                        Text(freeText, style = uiTextStyle(11.sp, C.GOLD, true), maxLines = 1)
                    } else {
                        CostRow(cost, affordable = affordable, iconSize = 12.dp, textSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (badgeText != null) {
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = if (badgeUpgrade) Color(0xFF8A6D1F) else Color(0xFF1E9E4A)
                        ) {
                            Text(badgeText, style = uiTextStyle(10.sp, Color.White, true),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), maxLines = 1)
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(countText, color = C.TEXT_DIM, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }
}

// ---------------- 建筑信息面板 ----------------

@Composable
private fun BuildingInfoPanel(
    store: GameStore, b: BuildingState, onClose: () -> Unit, onUpgradeRequest: (Int) -> Unit
) {
    // 通用建筑详情页：套统一模版，功能区=简介+数值
    store.frame
    val cfg = GameConfig.buildingConfig(b.type)
    BuildingDetailScaffold(store, b, onClose, onUpgradeRequest) {
        Text(cfg.desc, color = C.TEXT_DIM, fontSize = fs(13f), lineHeight = fs(16f))
        Spacer(Modifier.height(ds(8f)))
        when {
            GameConfig.isStorageBuilding(b.type) && cfg.produceType != null -> {
                // 存储建筑（寒玉池/储木坊/藏玉阁）：单座容量 + 全基地该资源总容量
                Text("单座存储容量：${cfg.storageCapEach.getOrNull(b.level - 1) ?: 0} ${cfg.produceType.label}",
                    color = C.TEXT, fontSize = fs(14f), lineHeight = fs(17f))
                Text("全基地${cfg.produceType.label}容量：${GameConfig.storageCap(store.state).get(cfg.produceType)}",
                    color = C.TEXT_DIM, fontSize = fs(12f), lineHeight = fs(15f))
                if (b.level < cfg.maxLevel) {
                    Text("升级后单座容量：${cfg.storageCapEach.getOrNull(b.level) ?: 0} ${cfg.produceType.label}",
                        color = C.DEW, fontSize = fs(12f), lineHeight = fs(15f))
                }
            }
            GameConfig.isResourceBuilding(b.type) && cfg.produceType != null -> {
                Text("产出：${cfg.producePerHour.getOrNull(b.level - 1) ?: 0} ${cfg.produceType.label}/时",
                    color = C.TEXT, fontSize = fs(14f), lineHeight = fs(17f))
                Text("全基地总产：${EconomyEngine.productionPerHour(store.state).get(cfg.produceType)}/时",
                    color = C.TEXT_DIM, fontSize = fs(12f), lineHeight = fs(15f))
                if (b.level < cfg.maxLevel) {
                    Text("升级后产出：${cfg.producePerHour.getOrNull(b.level) ?: 0} ${cfg.produceType.label}/时",
                        color = C.DEW, fontSize = fs(12f), lineHeight = fs(15f))
                }
            }
            b.type == BuildingType.TOWN_HALL -> {
                val cap = GameConfig.storageCap(store.state)
                Text("仓库容量：玉${cap.jade} 木${cap.wood} 露${cap.dew}", color = C.TEXT, fontSize = fs(14f), lineHeight = fs(17f))
                Text("大殿等级决定军营人口${GameConfig.campPopCap(GameConfig.townHallLevel(store.state))}/塔总上限${GameConfig.towerTotalCap(GameConfig.townHallLevel(store.state))}/城墙${GameConfig.wallCap(GameConfig.townHallLevel(store.state))}/采集器每种${GameConfig.collectorCap(GameConfig.townHallLevel(store.state))}、统御（当前 ${GameConfig.commandCap(store.state)}）与匠人数（${GameConfig.workerCap(store.state)} 名）；非大殿建筑等级不超过大殿",
                    color = C.TEXT_DIM, fontSize = fs(12f), lineHeight = fs(15f))
            }
            GameConfig.isTower(b.type) -> {
                val dmg = cfg.damage.getOrNull(b.level - 1) ?: 0
                Text(
                    "生命 ${cfg.hp.getOrNull(b.level - 1) ?: 0}" +
                        if (dmg > 0) "　伤害 $dmg　射程 ${cfg.rangeCells} 格" else "　辅助/召唤型防御塔",
                    color = C.TEXT, fontSize = fs(14f), lineHeight = fs(17f)
                )
                Text("防御等级合计：${GameConfig.defenseTotalLevel(store.state)}（异兽生命 +${minOf(30f, GameConfig.defenseTotalLevel(store.state) * 0.1f)}%，上限 +30%）",
                    color = C.TEXT_DIM, fontSize = fs(12f), lineHeight = fs(15f))
                Spacer(Modifier.height(ds(8f)))
                if (b.level >= 15) {
                    // 15 级分支选择：A=1 / B=2 专名按钮，当前分支高亮；可随时切换（假设）
                    val names = GameConfig.branchNames(b.type)
                    val curName = when (b.branch) {
                        1 -> names?.first ?: "A"; 2 -> names?.second ?: "B"; else -> "未选（默认A）"
                    }
                    Text("15 级分支（当前：$curName；首次免费，切换耗木${GameConfig.BRANCH_SWITCH_WOOD}+12时冷却）",
                        color = C.GOLD, fontSize = fs(13f), lineHeight = fs(16f))
                    Spacer(Modifier.height(ds(6f)))
                    Row(horizontalArrangement = Arrangement.spacedBy(ds(10f))) {
                        UiButton(
                            (names?.first ?: "分支A") + if (b.branch == 1) " ✓" else "",
                            if (b.branch == 1) UiBtnStyle.PRIMARY else UiBtnStyle.SECONDARY,
                            onClick = { store.setBranch(b.uid, 1) },
                            width = ds(130f), height = ds(44f), exactHeight = true, fontSize = fs(14f)
                        )
                        UiButton(
                            (names?.second ?: "分支B") + if (b.branch == 2) " ✓" else "",
                            if (b.branch == 2) UiBtnStyle.PRIMARY else UiBtnStyle.SECONDARY,
                            onClick = { store.setBranch(b.uid, 2) },
                            width = ds(130f), height = ds(44f), exactHeight = true, fontSize = fs(14f)
                        )
                    }
                } else {
                    Text("Lv.15 解锁分支选择（A/B 二选一）", color = C.TEXT_DIM, fontSize = fs(12f), lineHeight = fs(15f))
                }
            }
            b.type == BuildingType.WALL -> {
                // fix16 详情页城墙合并计数：总量 + 各等级段数分布，
                // 不再一段一栏；底部升级只升当前选中这一段（二次确认）
                val counts = EconomyEngine.wallLevelCounts(store.state)
                val total = counts.values.sum()
                val cap = GameConfig.buildingMaxCount(
                    BuildingType.WALL, GameConfig.townHallLevel(store.state)
                )
                Text(
                    "生命 ${cfg.hp.getOrNull(b.level - 1) ?: 0}　城墙总计 $total/$cap 段",
                    color = C.TEXT, fontSize = fs(14f), lineHeight = fs(17f)
                )
                Spacer(Modifier.height(ds(6f)))
                Text(
                    counts.entries.joinToString("　") { (lv, n) ->
                        if (lv == b.level) "Lv.$lv ×$n（当前）" else "Lv.$lv ×$n"
                    },
                    color = C.GOLD, fontSize = fs(13f), lineHeight = fs(16f)
                )
                Spacer(Modifier.height(ds(6f)))
                Text(
                    "同等级城墙合并显示；升级只升当前这一段，瞬时完成不占匠人",
                    color = C.TEXT_DIM, fontSize = fs(12f), lineHeight = fs(15f)
                )
            }
            else -> {
                Text("生命 ${cfg.hp.getOrNull(b.level - 1) ?: 0}", color = C.TEXT, fontSize = fs(14f), lineHeight = fs(17f))
            }
        }
    }
}
