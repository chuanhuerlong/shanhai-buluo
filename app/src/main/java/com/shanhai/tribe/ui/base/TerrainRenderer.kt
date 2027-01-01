package com.shanhai.tribe.ui.base

import android.content.Context
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.ui.ArtAssets
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * 地形渲染（基地/防守/进攻共用，fix6 整张世界底图）：
 * 一张完整绘画的等距世界底图（中央空菱形草地+金色符文边，左上山谷、
 * 右上高山瀑布、左下松竹林与海港、右下丘陵），底图菱形四顶点标定后
 * 仿射映射到网格世界坐标，底图作为世界层随镜头拖动缩放；建筑/单位/
 * 网格高亮按原世界坐标绘制在底图空地上，点选逆变换不变。
 * 底图四边镜像扩展（羽化融合）以便最小缩放填满宽屏不露黑边；
 * 镜头平移钳制在底图边界内（见 Camera.clampedToBounds）。
 * 放大时底图草地发糊，菱形内叠加高清棋盘格草地层（随 zoom 淡入、
 * 边缘羽化）缓解；十字石板路在高倍率下被草地层盖住，属可接受取舍。
 */
object TerrainRenderer {

    data class Spec(
        val name: String,
        val gridN: Int,
        val tileW: Float,
        val tileH: Float,
        val originX: Float,
        val originY: Float
    ) {
        fun gridToWorld(gx: Float, gy: Float): Pair<Float, Float> =
            (originX + (gx - gy) * tileW / 2f) to (originY + (gx + gy) * tileH / 2f)

        /** 空地菱形中心（世界坐标） */
        val centerX: Float get() = originX
        val centerY: Float get() = originY + (gridN - 1) * tileH / 2f
        val halfW: Float get() = gridN * tileW / 2f
        val halfH: Float get() = gridN * tileH / 2f

        /**
         * 底图在世界坐标中的矩形。标定：原图 2048×1152，菱形顶点
         * 上(1014,263) 左(354,574) 右(1694,574) 下(1020,954)，中心(1020,572)，
         * 半宽 670px、半高 345.5px；镜像扩展后 2816×1408（四边 pad 384/128），
         * 菱形中心移至 (1404,700)。底图矩形相对菱形中心/半宽/半高系数如下。
         */
        val plateRect: Rect
            get() = Rect(
                centerX + PLATE_L * halfW, centerY + PLATE_T * halfH,
                centerX + PLATE_R * halfW, centerY + PLATE_B * halfH
            )
    }

    // 扩展底图四边相对菱形中心/半宽/半高的系数（标定值，见 Spec.plateRect）
    private const val PLATE_L = -1404f / 670f
    private const val PLATE_R = 1412f / 670f
    private const val PLATE_T = -700f / 345.5f
    private const val PLATE_B = 708f / 345.5f

    /** 基地/防守：60×60 空地 */
    val BASE = Spec("base", GameConfig.GRID_N, GameConfig.TILE_W, GameConfig.TILE_H,
        GameConfig.GRID_OX, GameConfig.GRID_OY)

    /** 进攻战场：18×18 空地，同一底图（坐标以战场中心为原点） */
    val BATTLE = Spec("battle", GameConfig.BATTLE_GRID_N, GameConfig.BATTLE_TILE_W,
        GameConfig.BATTLE_TILE_H, 0f, -(GameConfig.BATTLE_GRID_N - 1) * GameConfig.BATTLE_TILE_H / 2f)

    /** 高清草地层开始淡入 / 完全不透明的 zoom */
    private const val HD_FADE_IN = 1.2f
    private const val HD_FULL = 3.0f
    private const val HD_MAX_ALPHA = 215

    /**
     * 后层：整张世界底图 + 高倍率菱形内高清棋盘格草地（建筑/单位之前）。
     * S21 hellAlpha>0 时叠加「刀山火海/森罗地狱」地狱底图（与世界底图
     * 同画布同标定，菱形焦黑、山变刀山、海变火海），随征兆溶解渐入、
     * 防守全程保持、成功后渐退；高清草地同步黑化为焦土棋盘格。
     */
    fun DrawScope.drawTerrainBack(
        context: Context, spec: Spec, visible: Rect, zoom: Float, hellAlpha: Float = 0f
    ) {
        val plate = spec.plateRect
        // 底图外兜底：深绿填满可见区（正常钳制下不应露出）
        drawRect(
            color = androidx.compose.ui.graphics.Color(0xFF3E7A3A),
            topLeft = androidx.compose.ui.geometry.Offset(visible.left, visible.top),
            size = androidx.compose.ui.geometry.Size(visible.width, visible.height)
        )
        val img = ArtAssets.terrain(context, "world_plate")
        if (img != null) {
            drawImage(
                img,
                dstOffset = IntOffset(plate.left.roundToInt(), plate.top.roundToInt()),
                dstSize = IntSize(plate.width.roundToInt(), plate.height.roundToInt()),
                filterQuality = FilterQuality.High
            )
        }
        if (hellAlpha > 0.01f) {
            val hell = ArtAssets.festival(context, "zhongyuan_hell_plate")
            if (hell != null) {
                drawImage(
                    hell,
                    dstOffset = IntOffset(plate.left.roundToInt(), plate.top.roundToInt()),
                    dstSize = IntSize(plate.width.roundToInt(), plate.height.roundToInt()),
                    alpha = hellAlpha.coerceIn(0f, 1f),
                    filterQuality = FilterQuality.High
                )
            } else {
                // 素材缺失兜底：血色暗幕压暗山海（不硬切，alpha 渐进）
                drawRect(
                    color = androidx.compose.ui.graphics.Color(0xFF2A0605)
                        .copy(alpha = 0.72f * hellAlpha),
                    topLeft = androidx.compose.ui.geometry.Offset(visible.left, visible.top),
                    size = androidx.compose.ui.geometry.Size(visible.width, visible.height)
                )
            }
        }
        if (zoom > HD_FADE_IN) drawHdGrass(spec, visible, zoom, hellAlpha)
    }

    /** 前层：底图南侧林带已在底图内，无需前景遮边层（保留入口兼容三画面） */
    fun DrawScope.drawTerrainFront(context: Context, spec: Spec, visible: Rect, zoom: Float) {
        // no-op：整张底图方案下前景与背景同图，避免裁切贴图接缝
    }

    /**
     * 菱形内高清棋盘格草地：随 zoom 淡入，边缘 2 格羽化（逐格 alpha 递减），
     * 颜色取底图草地明暗两档，放大时替代发糊的底图草地。
     */
    private fun DrawScope.drawHdGrass(spec: Spec, visible: Rect, zoom: Float, hellAlpha: Float = 0f) {
        val t = ((zoom - HD_FADE_IN) / (HD_FULL - HD_FADE_IN)).coerceIn(0f, 1f)
        val baseAlpha = (HD_MAX_ALPHA * t).roundToInt()
        if (baseAlpha <= 0) return
        val n = spec.gridN
        val cv = drawContext.canvas.nativeCanvas
        cv.save()
        // 裁剪到菱形内（格 -0.5..n-0.5），羽化靠逐格 alpha
        val clip = AndroidPath()
        val top = spec.gridToWorld(-0.5f, -0.5f)
        val right = spec.gridToWorld(n - 0.5f, -0.5f)
        val bottom = spec.gridToWorld(n - 0.5f, n - 0.5f)
        val left = spec.gridToWorld(-0.5f, n - 0.5f)
        clip.moveTo(top.first, top.second)
        clip.lineTo(right.first, right.second)
        clip.lineTo(bottom.first, bottom.second)
        clip.lineTo(left.first, left.second)
        clip.close()
        cv.clipPath(clip)
        // S21：暗黑期草地黑化为焦土（绿→焦黑褐，随 hellAlpha 插值不跳变）
        fun lerpColor(a: Int, b: Int, t: Float): Int {
            fun ch(c: Int, sh: Int) = (c shr sh) and 0xFF
            var out = 0xFF shl 24
            for (sh in listOf(16, 8, 0)) {
                out = out or ((ch(a, sh) + (ch(b, sh) - ch(a, sh)) * t).toInt() shl sh)
            }
            return out
        }
        val hk = hellAlpha.coerceIn(0f, 1f)
        val light = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lerpColor(0xFF93D354.toInt(), 0xFF4A3A30.toInt(), hk)
        }
        val dark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lerpColor(0xFF7FC244.toInt(), 0xFF382A24.toInt(), hk)
        }
        val path = AndroidPath()
        // 视口内格范围（世界矩形四角逆变换）
        fun worldToGrid(wx: Float, wy: Float): Pair<Float, Float> {
            val a = (wx - spec.originX) / (spec.tileW / 2f)
            val b = (wy - spec.originY) / (spec.tileH / 2f)
            return ((a + b) / 2f) to ((b - a) / 2f)
        }
        val corners = listOf(
            worldToGrid(visible.left, visible.top), worldToGrid(visible.right, visible.top),
            worldToGrid(visible.left, visible.bottom), worldToGrid(visible.right, visible.bottom)
        )
        val gx0 = maxOf(0, floor(corners.minOf { it.first }).toInt() - 1)
        val gx1 = minOf(n - 1, floor(corners.maxOf { it.first }).toInt() + 1)
        val gy0 = maxOf(0, floor(corners.minOf { it.second }).toInt() - 1)
        val gy1 = minOf(n - 1, floor(corners.maxOf { it.second }).toInt() + 1)
        for (gy in gy0..gy1) for (gx in gx0..gx1) {
            // 边缘 2 格羽化
            val edge = minOf(gx, gy, n - 1 - gx, n - 1 - gy)
            val feather = ((edge + 1) / 3f).coerceIn(0f, 1f)
            val alpha = (baseAlpha * feather).roundToInt()
            if (alpha <= 0) continue
            val paint = if ((gx + gy) % 2 == 0) light else dark
            paint.alpha = alpha
            val (cx, cy) = spec.gridToWorld(gx.toFloat(), gy.toFloat())
            path.reset()
            path.moveTo(cx, cy - spec.tileH / 2f)
            path.lineTo(cx + spec.tileW / 2f, cy)
            path.lineTo(cx, cy + spec.tileH / 2f)
            path.lineTo(cx - spec.tileW / 2f, cy)
            path.close()
            cv.drawPath(path, paint)
        }
        // 极淡网格线辅助布局感知（随草地层淡入）
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt(); alpha = (26 * t).roundToInt()
            strokeWidth = 1.2f; style = Paint.Style.STROKE
        }
        for (k in 0..n) {
            val a = spec.gridToWorld(k - 0.5f, -0.5f)
            val b = spec.gridToWorld(k - 0.5f, n - 0.5f)
            cv.drawLine(a.first, a.second, b.first, b.second, gridPaint)
            val c = spec.gridToWorld(-0.5f, k - 0.5f)
            val d = spec.gridToWorld(n - 0.5f, k - 0.5f)
            cv.drawLine(c.first, c.second, d.first, d.second, gridPaint)
        }
        cv.restore()
    }
}
