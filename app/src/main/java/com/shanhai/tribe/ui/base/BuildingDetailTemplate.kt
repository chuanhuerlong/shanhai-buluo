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
import androidx.compose.ui.platform.LocalDensity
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
import com.shanhai.tribe.ui.component.costStr
import com.shanhai.tribe.ui.component.gapStr
import com.shanhai.tribe.ui.component.uiTextStyle
import com.shanhai.tribe.ui.theme.C
import com.shanhai.tribe.ui.theme.buildingColor

/**
 * 建筑详情页统一模版（2026-12-27 用户手绘图定版，标准见 README/GOAL.md）：
 * 所有建筑详情页（通用/异兽巢/升灵台/兽营及以后新增建筑）必须套此骨架，
 * 不得自创尺寸与布局；功能区按建筑类型填充 [content]。
 *
 * 骨架：居中大圆角面板；左上建筑缩略图 + 名称 + Lv，右上关闭 ×；
 * 中部功能区；左下升级费用（施工中为进度/倒计时），右下升级按钮
 * （施工中为加速）。点面板外空白关闭。
 *
 * fix10 缩放策略（修 2400×1080 验收裁切：旧版面板固定占屏高 70%，
 * 内容设计高却远超面板，预览条/按钮行被裁、训练按钮被压扁）：
 * 调用方按实际内容（队列行数/待选芯片行数/任务条状态等）申报
 * contentDesignHeight（设计 dp），缩放系数由「面板可用高 ÷ 内容所需
 * 设计高」与「面板可用宽 ÷ 设计宽」取小反推，面板高 = 所需设计高 ×
 * 缩放、面板宽 ≤ 屏宽 76% 且 ≤ 设计宽 660×缩放。内容多时整体等比
 * 缩小、面板长高（最高占屏高 95%），保证全部内容完整显示、不裁切、
 * 不压扁、不滚动；内容少（兽营/通用）时面板随之变矮，不留大片空白。
 * 系统大字体（fontScale>1）时再等比缩小，避免文字撑爆预算高度。
 */
object BuildingDetailTemplate {
    /** 面板设计宽（dp）：内宽 = 600 - 左右内边距 60 = 540 */
    const val DESIGN_WIDTH_DP = 600f
    /** 高度有富余时面板最多加宽到的设计宽（卡片更宽、芯片少换行） */
    const val MAX_DESIGN_WIDTH_DP = 660f
    const val MAX_WIDTH_FRACTION = 0.76f
    const val MAX_HEIGHT_FRACTION = 0.95f
    const val MAX_SCALE = 1.12f
    /** 骨架固定高（设计 dp）：上下内边距 20 + 头部 32 + 间隔 3+3 + 底部 40 */
    const val CHROME_HEIGHT_DP = 98f
    /** 施工中底部更高：进度条 12 + 间隔 4 + 行 40 = 56（比常态多 16） */
    const val CONSTRUCTING_EXTRA_DP = 16f
    /** 预算安全余量（设计 dp），吸收行高取整误差 */
    const val SAFETY_DP = 8f
    /** 通用详情功能区设计高（简介 2 行 + 数值/分支按钮，最多约 146） */
    const val GENERIC_CONTENT_DP = 150f
}

/** 详情页布局结果：等比缩放系数 + 面板实际宽高（dp） */
data class DetailLayout(val scale: Float, val panelWidthDp: Float, val panelHeightDp: Float)

/**
 * 按内容所需设计高反推缩放与面板尺寸（纯函数，单测覆盖）。
 * 保证：所需设计高 × scale ≤ 屏高 95%，设计宽 × scale ≤ 屏宽 76%，
 * 面板高恰好容纳全部内容（不裁切），面板不超出屏幕。
 */
fun detailLayout(
    screenWidthDp: Float,
    screenHeightDp: Float,
    contentDesignHeightDp: Float,
    constructing: Boolean = false,
    fontScale: Float = 1f
): DetailLayout {
    val required = BuildingDetailTemplate.CHROME_HEIGHT_DP +
        (if (constructing) BuildingDetailTemplate.CONSTRUCTING_EXTRA_DP else 0f) +
        contentDesignHeightDp + BuildingDetailTemplate.SAFETY_DP
    val scale = minOf(
        screenWidthDp * BuildingDetailTemplate.MAX_WIDTH_FRACTION /
            BuildingDetailTemplate.DESIGN_WIDTH_DP,
        screenHeightDp * BuildingDetailTemplate.MAX_HEIGHT_FRACTION / required,
        BuildingDetailTemplate.MAX_SCALE
    ) / fontScale.coerceAtLeast(1f)
    val panelWidth = minOf(
        screenWidthDp * BuildingDetailTemplate.MAX_WIDTH_FRACTION,
        BuildingDetailTemplate.MAX_DESIGN_WIDTH_DP * scale
    ).coerceAtLeast(BuildingDetailTemplate.DESIGN_WIDTH_DP * scale)
    return DetailLayout(scale, panelWidth, required * scale)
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
    /** fix15：点升级先弹二次确认（由 BaseScreen 统一弹窗），不直接升级 */
    onUpgradeRequest: (Int) -> Unit,
    /** 功能区内容设计高（设计 dp），调用方按实际行数申报，见模版说明 */
    contentDesignHeightDp: Float = BuildingDetailTemplate.GENERIC_CONTENT_DP,
    content: @Composable ColumnScope.() -> Unit
) {
    store.frame
    val cfg = GameConfig.buildingConfig(b.type)
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color(0x66000000)).clickable { onClose() },
        contentAlignment = Alignment.Center
    ) {
        val layout = detailLayout(
            screenWidthDp = maxWidth.value,
            screenHeightDp = maxHeight.value,
            contentDesignHeightDp = contentDesignHeightDp,
            constructing = b.buildStartAt > 0,
            fontScale = LocalDensity.current.fontScale
        )
        CompositionLocalProvider(LocalDetailScale provides layout.scale) {
        UiPanel(
            Modifier.width(layout.panelWidthDp.dp)
                .height(layout.panelHeightDp.dp)
                .clickable(enabled = false) {},
            paddingH = ds(30f), paddingV = ds(10f)
        ) {
            // 头部：缩略图 + 名称 + Lv / 右上关闭 ×（高 32 设计 dp）
            Row(Modifier.fillMaxWidth().height(ds(32f)), verticalAlignment = Alignment.CenterVertically) {
                val bmp = ArtAssets.buildingIso(LocalContext.current, cfg.art)
                Box(Modifier.size(ds(32f)), contentAlignment = Alignment.Center) {
                    if (bmp != null) Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(ds(30f)))
                    // 新建筑无美术素材：色块+首字兜底，缺图不崩
                    else Box(Modifier.size(ds(30f)).background(buildingColor(b.type), RoundedCornerShape(ds(8f))),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(cfg.name.take(1), style = uiTextStyle(fs(15f), Color.White, true),
                            textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
                Text(
                    if (b.level <= 0) "${cfg.name}  施工中" else "${cfg.name}  Lv.${b.level}",
                    style = uiTextStyle(fs(18f), C.GOLD, true).copy(lineHeight = fs(20f)),
                    maxLines = 1,
                    modifier = Modifier.weight(1f).padding(start = ds(10f))
                )
                Box(
                    Modifier.size(ds(30f)).background(C.PANEL, CircleShape).clickable { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("✕", style = uiTextStyle(fs(16f), C.TEXT, true).copy(lineHeight = fs(18f)),
                        textAlign = TextAlign.Center, maxLines = 1)
                }
            }
            Spacer(Modifier.height(ds(3f)))
            // 中部功能区（按建筑类型填充；高度按申报的设计高预算，不裁切）
            Column(Modifier.weight(1f).fillMaxWidth()) { content() }
            Spacer(Modifier.height(ds(3f)))
            // 底部：左下升级费用 / 右下升级按钮
            BuildingUpgradeFooter(store, b, onUpgradeRequest)
        }
        }
    }
}

/** 模版底部：升级费用（左）+ 升级按钮（右）；施工中显示进度与加速 */
@Composable
private fun BuildingUpgradeFooter(store: GameStore, b: BuildingState, onUpgradeRequest: (Int) -> Unit) {
    store.frame
    val cfg = GameConfig.buildingConfig(b.type)
    val now = System.currentTimeMillis()
    if (b.buildStartAt > 0) {
        val leftMs = (b.buildDurationMs - (now - b.buildStartAt)).coerceAtLeast(0)
        val pct = ((now - b.buildStartAt).toFloat() / b.buildDurationMs).coerceIn(0f, 1f)
        Column {
            UiBar(pct, UiBarKind.PROGRESS, Modifier.fillMaxWidth(), height = ds(12f))
            Spacer(Modifier.height(ds(4f)))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("施工中… 剩余 ${leftMs / 1000}s", color = C.GOLD, fontSize = fs(13f), lineHeight = fs(15f), maxLines = 1,
                    modifier = Modifier.weight(1f))
                // fix12：加速显示该次建造/升级耗材×10，不足时点击出对应资源提示（不禁用）
                val acc = EconomyEngine.buildAccelerateCost(store.state, b)
                val accLabel = "加速 ${costStr(acc)}"
                UiButton(
                    accLabel, UiBtnStyle.PRIMARY,
                    onClick = { store.accelerateBuild(b.uid) },
                    width = ds(210f), height = ds(40f), exactHeight = true,
                    fontSize = fs(if (accLabel.length > 14) 11f else 14f)
                )
            }
        }
    } else if (b.level < cfg.maxLevel) {
        // fix8 语义：cost[level]=升到 level+1 造价、timeSec[level]=升到 level+1 耗时；
        // 灵韵 15B 全局减费 -8%（upgradeCost(state,b) 重载，与扣费一致）
        val cost = EconomyEngine.upgradeCost(store.state, b)
        val discounted = cost != EconomyEngine.upgradeCost(b.type, b.level)
        val affordable = TestMode.canAfford(store.state, cost)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("升级费用${if (discounted) "（灵韵减费 -8%）" else ""} · 耗时 ${cfg.timeSec.getOrNull(b.level) ?: 0}s",
                    color = C.TEXT_DIM, fontSize = fs(11f), lineHeight = fs(13f), maxLines = 1)
                CostRow(cost, affordable, iconSize = ds(14f), textSize = fs(12f))
            }
            UiButton(
                "升级", UiBtnStyle.PRIMARY,
                onClick = {
                    // fix15：二次确认弹窗，确认后才真正升级
                    if (affordable) onUpgradeRequest(b.uid)
                    else store.showToast("资源不足：还差${gapStr(store.state.resources, cost)}")
                },
                width = ds(150f), height = ds(40f), exactHeight = true, fontSize = fs(16f)
            )
        }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("已达最高等级", color = C.GOLD, fontSize = fs(13f), lineHeight = fs(15f), maxLines = 1, modifier = Modifier.weight(1f))
            UiButton("升级", UiBtnStyle.PRIMARY, enabled = false, onClick = {},
                width = ds(150f), height = ds(40f), exactHeight = true, fontSize = fs(16f))
        }
    }
}
