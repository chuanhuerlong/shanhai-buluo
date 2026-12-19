package com.shanhai.tribe.core.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate

/** 设计世界在视口窗口内的等比适配：缩放系数 + 居中偏移 */
data class WorldFit(val scale: Float, val dx: Float, val dy: Float)

/**
 * 统一视口：把"窗口世界"（高固定 1080、宽随屏幕宽高比并钳制 16:9~21:9）等比映射到屏幕。
 *
 * 各游戏画面保留自己的设计世界尺寸（基地 1200×450 / 战斗 2000×900），
 * 经 [fit] 等比居中适配进窗口。在 16:9~21:9 屏幕上与旧版逐屏 transform 数学等价
 * （像素级一致）；宽于 21:9 的屏幕窗口不再变宽，两侧 letterbox。
 */
data class Viewport(
    val worldW: Float,
    val worldH: Float,
    val scale: Float,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f
) {
    /** 设计世界 → 窗口世界的等比适配（保持宽高比并居中），可预留上下 HUD 带 */
    fun fit(designW: Float, designH: Float, topInset: Float = 0f, bottomInset: Float = 0f): WorldFit {
        val availH = (worldH - topInset - bottomInset).coerceAtLeast(designH * 0.1f)
        val f = minOf(worldW / designW, availH / designH)
        return WorldFit(f, (worldW - designW * f) / 2f, topInset + (availH - designH * f) / 2f)
    }

    /** 屏幕坐标 → 设计世界坐标（补偿窗口 letterbox 与适配偏移） */
    fun screenToWorld(
        sx: Float, sy: Float, designW: Float, designH: Float,
        topInset: Float = 0f, bottomInset: Float = 0f
    ): Offset {
        val f = fit(designW, designH, topInset, bottomInset)
        val inv = 1f / (scale * f.scale)
        return Offset(
            (sx - offsetX) * inv - f.dx / f.scale,
            (sy - offsetY) * inv - f.dy / f.scale
        )
    }

    /** 设计世界坐标 → 屏幕坐标 */
    fun worldToScreen(
        wx: Float, wy: Float, designW: Float, designH: Float,
        topInset: Float = 0f, bottomInset: Float = 0f
    ): Offset {
        val f = fit(designW, designH, topInset, bottomInset)
        return Offset(
            (wx * f.scale + f.dx) * scale + offsetX,
            (wy * f.scale + f.dy) * scale + offsetY
        )
    }

    companion object {
        /** 按屏幕像素尺寸创建视口 */
        fun create(screenW: Float, screenH: Float): Viewport {
            val aspect = (screenW / screenH).coerceIn(16f / 9f, 21f / 9f)
            val worldH = 1080f
            val worldW = 1080f * aspect
            val scale = screenH / 1080f
            return Viewport(
                worldW = worldW,
                worldH = worldH,
                scale = scale,
                offsetX = (screenW - worldW * scale) / 2f,
                offsetY = (screenH - worldH * scale) / 2f
            )
        }
    }
}

/** 应用视口变换：设计世界坐标内的绘制块，经等比适配 + 窗口映射后绘制到屏幕 */
fun DrawScope.withWorld(
    vp: Viewport, designW: Float, designH: Float,
    topInset: Float = 0f, bottomInset: Float = 0f,
    block: DrawScope.() -> Unit
) {
    val f = vp.fit(designW, designH, topInset, bottomInset)
    // 注意：DrawScope.scale 的 pivot 默认是画布中心，必须显式传 Offset.Zero，
    // 否则世界内容会被绕屏幕中心缩放平移出可视区域
    translate(vp.offsetX, vp.offsetY) {
        scale(vp.scale, vp.scale, Offset.Zero) {
            translate(f.dx, f.dy) {
                scale(f.scale, f.scale, Offset.Zero) {
                    block()
                }
            }
        }
    }
}
