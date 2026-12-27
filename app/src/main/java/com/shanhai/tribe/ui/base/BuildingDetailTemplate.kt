package com.shanhai.tribe.ui.base

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.config.TestMode
import com.shanhai.tribe.core.engine.EconomyEngine
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.component.CostRow
import com.shanhai.tribe.ui.component.UiBar
import com.shanhai.tribe.ui.component.UiBarKind
import com.shanhai.tribe.ui.component.UiBtnStyle
import com.shanhai.tribe.ui.component.UiButton
import com.shanhai.tribe.ui.component.UiPanel
import com.shanhai.tribe.ui.component.gapStr
import com.shanhai.tribe.ui.component.uiTextStyle
import com.shanhai.tribe.ui.theme.C
import com.shanhai.tribe.ui.theme.buildingColor

/**
 * 建筑详情页统一模版（2026-12-27 用户手绘图定版，标准见 README/GOAL.md）：
 * 所有建筑详情页（通用/异兽巢/升灵台/兽营及以后新增建筑）必须套此骨架，
 * 不得自创尺寸与布局；功能区按建筑类型填充 [content]。
 *
 * 骨架：居中大圆角面板，约占屏宽 60% × 屏高 70%，外围 HUD 不变；
 * 左上建筑缩略图 + 名称 + Lv，右上关闭 ×；中部功能区；
 * 左下升级费用（施工中为进度/倒计时），右下升级按钮（施工中为加速）。
 * 点面板外空白关闭。
 */
object BuildingDetailTemplate {
    const val WIDTH_FRACTION = 0.60f
    const val HEIGHT_FRACTION = 0.70f
    /** 设计基准屏高/屏宽（dp）：实际屏幕按此等比缩放详情页全部尺寸与字号 */
    const val DESIGN_HEIGHT_DP = 400f
    const val DESIGN_WIDTH_DP = 760f
}

/** 详情页等比缩放系数（以屏高为基准，兼顾屏宽；矮屏/宽屏手机完整显示不滚动） */
val LocalDetailScale = compositionLocalOf { 1f }

/** 详情页尺寸：设计 dp × 缩放系数 */
@Composable fun ds(v: Float): Dp = (v * LocalDetailScale.current).dp

/** 详情页字号：设计 sp × 缩放系数 */
@Composable fun fs(v: Float): TextUnit = (v * LocalDetailScale.current).sp

@Composable
fun BuildingDetailScaffold(
    store: GameStore,
    b: BuildingState,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    store.frame
    val cfg = GameConfig.buildingConfig(b.type)
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color(0x66000000)).clickable { onClose() },
        contentAlignment = Alignment.Center
    ) {
        // 等比缩放：屏高/屏宽任一不足都缩小；超宽屏面板加宽、矮屏面板加高，保证完整显示
        val scale = minOf(
            maxHeight.value / BuildingDetailTemplate.DESIGN_HEIGHT_DP,
            maxWidth.value / BuildingDetailTemplate.DESIGN_WIDTH_DP
        ).coerceIn(0.68f, 1.12f)
        val aspect = maxWidth.value / maxHeight.value
        val widthFraction = if (aspect > 2.0f) 0.68f else BuildingDetailTemplate.WIDTH_FRACTION
        val heightFraction = if (maxHeight.value < 380f) 0.84f else BuildingDetailTemplate.HEIGHT_FRACTION
        CompositionLocalProvider(LocalDetailScale provides scale) {
        UiPanel(
            Modifier.fillMaxWidth(widthFraction)
                .fillMaxHeight(heightFraction)
                .clickable(enabled = false) {},
            paddingH = ds(30f), paddingV = ds(8f)
        ) {
            // 头部：缩略图 + 名称 + Lv / 右上关闭 ×
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val bmp = ArtAssets.buildingIso(LocalContext.current, cfg.art)
                Box(Modifier.size(ds(36f)), contentAlignment = Alignment.Center) {
                    if (bmp != null) Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(ds(34f)))
                    // 新建筑无美术素材：色块+首字兜底，缺图不崩
                    else Box(Modifier.size(ds(34f)).background(buildingColor(b.type), RoundedCornerShape(ds(8f))),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(cfg.name.take(1), style = uiTextStyle(fs(16f), Color.White, true),
                            textAlign = TextAlign.Center)
                    }
                }
                Text(
                    if (b.level <= 0) "${cfg.name}  施工中" else "${cfg.name}  Lv.${b.level}",
                    style = uiTextStyle(fs(18f), C.GOLD, true),
                    modifier = Modifier.weight(1f).padding(start = ds(10f))
                )
                Box(
                    Modifier.size(ds(32f)).background(C.PANEL, CircleShape).clickable { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("✕", style = uiTextStyle(fs(17f), C.TEXT, true), textAlign = TextAlign.Center)
                }
            }
            Spacer(Modifier.height(ds(4f)))
            // 中部功能区（按建筑类型填充，占满剩余高度）
            Column(Modifier.weight(1f).fillMaxWidth()) { content() }
            Spacer(Modifier.height(ds(4f)))
            // 底部：左下升级费用 / 右下升级按钮
            BuildingUpgradeFooter(store, b)
        }
        }
    }
}

/** 模版底部：升级费用（左）+ 升级按钮（右）；施工中显示进度与加速 */
@Composable
private fun BuildingUpgradeFooter(store: GameStore, b: BuildingState) {
    store.frame
    val cfg = GameConfig.buildingConfig(b.type)
    val now = System.currentTimeMillis()
    if (b.buildStartAt > 0) {
        val leftMs = (b.buildDurationMs - (now - b.buildStartAt)).coerceAtLeast(0)
        val pct = ((now - b.buildStartAt).toFloat() / b.buildDurationMs).coerceIn(0f, 1f)
        Column {
            UiBar(pct, UiBarKind.PROGRESS, Modifier.fillMaxWidth(), height = ds(14f))
            Spacer(Modifier.height(ds(6f)))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("施工中… 剩余 ${leftMs / 1000}s", color = C.GOLD, fontSize = fs(13f),
                    modifier = Modifier.weight(1f))
                val acc = EconomyEngine.accelerateCost(leftMs)
                UiButton(
                    "加速 玉${acc.jade}", UiBtnStyle.PRIMARY,
                    enabled = TestMode.canAfford(store.state, acc),
                    onClick = { store.accelerateBuild(b.uid) },
                    width = ds(150f), height = ds(40f), exactHeight = true, fontSize = fs(14f)
                )
            }
        }
    } else if (b.level < cfg.maxLevel) {
        // fix8 语义：cost[level]=升到 level+1 造价、timeSec[level]=升到 level+1 耗时；
        // 灵韵 15B 光环内塔造价 -12%（upgradeCost(state,b) 重载，与扣费一致）
        val cost = EconomyEngine.upgradeCost(store.state, b)
        val discounted = cost != EconomyEngine.upgradeCost(b.type, b.level)
        val affordable = TestMode.canAfford(store.state, cost)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("升级费用${if (discounted) "（灵韵光环 -12%）" else ""} · 耗时 ${cfg.timeSec.getOrNull(b.level) ?: 0}s",
                    color = C.TEXT_DIM, fontSize = fs(11f))
                CostRow(cost, affordable, iconSize = ds(14f), textSize = fs(12f))
            }
            UiButton(
                "升级", UiBtnStyle.PRIMARY,
                onClick = {
                    if (affordable) store.upgradeBuilding(b.uid)
                    else store.showToast("资源不足：还差${gapStr(store.state.resources, cost)}")
                },
                width = ds(150f), height = ds(40f), exactHeight = true, fontSize = fs(16f)
            )
        }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("已达最高等级", color = C.GOLD, fontSize = fs(13f), modifier = Modifier.weight(1f))
            UiButton("升级", UiBtnStyle.PRIMARY, enabled = false, onClick = {},
                width = ds(150f), height = ds(40f), exactHeight = true, fontSize = fs(16f))
        }
    }
}
