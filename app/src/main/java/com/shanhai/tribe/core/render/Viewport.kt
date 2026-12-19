package com.shanhai.tribe.core.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/** 设计世界在视口窗口内的等比适配：缩放系数 + 居中偏移 */
data class WorldFit(val scale: Float, val dx: Float, val dy: Float)

/** 基地相机：绕设计世界中心缩放 + 平移（世界单位） */
data class Camera(val zoom: Float = 1f, val pan: Offset = Offset.Zero) {
    /**
     * 钳制：zoom 限制在 [minZoom, maxZoom]；pan 保证可视窗口不越出设计世界边界，
     * zoom <= 1 时可视区覆盖整个世界，pan 强制归零。
     */
    fun clamped(designW: Float, designH: Float, minZoom: Float, maxZoom: Float): Camera {
        val z = zoom.coerceIn(minZoom, maxZoom)
        val k = (1f - 1f / z.coerceAtLeast(1f)).coerceAtLeast(0f)
        val hw = designW / 2f * k
        val hh = designH / 2f * k
        return Camera(z, Offset(pan.x.coerceIn(-hw, hw), pan.y.coerceIn(-hh, hh)))
    }
}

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

/**
 * 背景图按 ContentScale.Crop 语义铺满整个画布：等比放大居中裁切，
 * 覆盖视口适配/宽高比钳制留下的 letterbox 区域，保证不露黑。
 * 在世界内容绘制之前调用，世界内容盖在其上。
 */
fun DrawScope.drawBgCover(img: ImageBitmap) {
    val s = maxOf(size.width / img.width, size.height / img.height)
    val w = img.width * s
    val h = img.height * s
    drawImage(
        img,
        dstOffset = IntOffset(((size.width - w) / 2f).roundToInt(), ((size.height - h) / 2f).roundToInt()),
        dstSize = IntSize(w.roundToInt(), h.roundToInt())
    )
}

/** 应用视口变换 + 基地相机（先平移后绕世界中心缩放）的绘制块 */
fun DrawScope.withWorldCamera(
    vp: Viewport, designW: Float, designH: Float, cam: Camera,
    topInset: Float = 0f, bottomInset: Float = 0f,
    block: DrawScope.() -> Unit
) {
    withWorld(vp, designW, designH, topInset, bottomInset) {
        translate(cam.pan.x, cam.pan.y) {
            scale(cam.zoom, cam.zoom, Offset(designW / 2f, designH / 2f)) {
                block()
            }
        }
    }
}

/** 逆相机变换：适配后的世界坐标 → 设计世界坐标（命中测试用） */
fun Viewport.unapplyCamera(q: Offset, designW: Float, designH: Float, cam: Camera): Offset {
    val pivotX = designW / 2f
    val pivotY = designH / 2f
    return Offset(
        pivotX + (q.x - cam.pan.x - pivotX) / cam.zoom,
        pivotY + (q.y - cam.pan.y - pivotY) / cam.zoom
    )
}
