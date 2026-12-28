package com.shanhai.tribe.core

import com.shanhai.tribe.ui.base.BuildingDetailTemplate
import com.shanhai.tribe.ui.base.detailLayout
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix10 详情页缩放：任意屏幕/内容高度下，面板必须完整容纳内容
 * （不裁切、不压扁、不滚动），且面板不超出屏幕。
 * 内容设计高取各详情页实际预算：兽营 118 / 通用 150 / 升灵台 251~259 /
 * 异兽巢 266（训练中）~311（队列+10 类待选芯片极端情况）。
 */
class DetailLayoutTest {

    private val screens = listOf(
        914f to 411f,   // 2400×1080 @420dpi（模拟器验收机）
        800f to 360f,   // 2400×1080 @480dpi
        640f to 360f,   // 720p 横屏
        731f to 411f,   // 常见 19.5:9 手机
        960f to 540f,   // 平板横屏
        533f to 320f    // 小屏横屏
    )
    private val contents = listOf(118f, 150f, 251f, 259f, 266f, 311f)

    @Test
    fun panelAlwaysFitsContentAndScreen() {
        for ((w, h) in screens) for (content in contents) for (constructing in listOf(false, true)) {
            val l = detailLayout(w, h, content, constructing)
            val required = BuildingDetailTemplate.CHROME_HEIGHT_DP +
                (if (constructing) BuildingDetailTemplate.CONSTRUCTING_EXTRA_DP else 0f) +
                content + BuildingDetailTemplate.SAFETY_DP
            // 面板高恰好容纳全部内容设计高
            assertTrue("panelH ${l.panelHeightDp} < required*scale ${required * l.scale}",
                l.panelHeightDp >= required * l.scale - 0.01f)
            // 面板不超出屏幕（宽 ≤76%、高 ≤95%）
            assertTrue(l.panelWidthDp <= w * BuildingDetailTemplate.MAX_WIDTH_FRACTION + 0.01f)
            assertTrue(l.panelHeightDp <= h * BuildingDetailTemplate.MAX_HEIGHT_FRACTION + 0.01f)
            // 设计宽完整放得进面板宽（横向不裁切）
            assertTrue(l.panelWidthDp >= BuildingDetailTemplate.DESIGN_WIDTH_DP * l.scale - 0.01f)
            assertTrue(l.scale > 0f && l.scale <= BuildingDetailTemplate.MAX_SCALE)
        }
    }

    @Test
    fun altarOnEmulatorUsesMostOfScreenHeight() {
        // 旧版面板固定占屏高 70% 导致裁切；fix10 升灵台应长高到接近 95% 上限
        val l = detailLayout(914f, 411f, 251f)
        assertTrue(l.panelHeightDp > 411f * 0.85f)
        assertTrue(l.scale > 0.9f)
    }

    @Test
    fun largeFontScaleShrinksToStillFit() {
        val normal = detailLayout(914f, 411f, 266f, fontScale = 1f)
        val large = detailLayout(914f, 411f, 266f, fontScale = 1.3f)
        assertTrue(large.scale < normal.scale)
        assertTrue(large.panelHeightDp <= 411f * BuildingDetailTemplate.MAX_HEIGHT_FRACTION + 0.01f)
    }

    @Test
    fun campPanelIsShorterThanAltarPanel() {
        val camp = detailLayout(914f, 411f, 118f)
        val altar = detailLayout(914f, 411f, 251f)
        assertTrue(camp.panelHeightDp < altar.panelHeightDp)
    }
}
