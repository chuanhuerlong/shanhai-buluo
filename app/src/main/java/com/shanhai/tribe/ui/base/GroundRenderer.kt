package com.shanhai.tribe.ui.base

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.ui.ArtAssets
import kotlin.math.roundToInt

/**
 * 基地地面预渲染：40×40 草砖岛 + 网格线 + 泥土边缘/投影。
 * 静态内容，一次生成全局缓存；位图覆盖岛包围盒（世界单位），分辨率 1.5px/世界单位。
 */
object GroundRenderer {

    private const val K = 1.5f
    /** 泥土边缘外扩（世界单位） */
    private const val RIM = 14f
    /** 岛投影下移（世界单位） */
    private const val SHADOW_DY = 12f

    @Volatile
    private var cached: ImageBitmap? = null

    /** 岛包围盒（世界单位，含边缘余量）：绘制时作为位图目标矩形 */
    fun islandRect(): FloatArray {
        val top = GameConfig.gridToWorld(0, 0)
        val right = GameConfig.gridToWorld(GameConfig.GRID_N - 1, 0)
        val bottom = GameConfig.gridToWorld(GameConfig.GRID_N - 1, GameConfig.GRID_N - 1)
        val left = GameConfig.gridToWorld(0, GameConfig.GRID_N - 1)
        val margin = RIM + SHADOW_DY + 10f
        val minX = left.first - GameConfig.TILE_W / 2f - margin
        val maxX = right.first + GameConfig.TILE_W / 2f + margin
        val minY = top.second - GameConfig.TILE_H / 2f - margin
        val maxY = bottom.second + GameConfig.TILE_H / 2f + margin
        return floatArrayOf(minX, minY, maxX - minX, maxY - minY)
    }

    fun baseGround(context: Context): ImageBitmap? =
        cached ?: synchronized(this) { cached ?: render(context).also { cached = it } }

    private fun render(context: Context): ImageBitmap? {
        val tile = ArtAssets.tile(context, "tile_grass")?.asAndroidBitmap() ?: return null
        val stone = ArtAssets.tile(context, "tile_stone")?.asAndroidBitmap()
        val dirt = ArtAssets.tile(context, "tile_dirt")?.asAndroidBitmap()
        val (minX, minY, w, h) = islandRect()
        val bw = (w * K).roundToInt()
        val bh = (h * K).roundToInt()
        if (bw <= 0 || bh <= 0) return null
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val cv = AndroidCanvas(bmp)
        val filter = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        fun px(wx: Float) = (wx - minX) * K
        fun py(wy: Float) = (wy - minY) * K

        // 岛四角（菱形顶点，格中心外扩半格）
        val top = GameConfig.gridToWorld(0, 0)
        val right = GameConfig.gridToWorld(GameConfig.GRID_N - 1, 0)
        val bottom = GameConfig.gridToWorld(GameConfig.GRID_N - 1, GameConfig.GRID_N - 1)
        val left = GameConfig.gridToWorld(0, GameConfig.GRID_N - 1)
        val tipT = floatArrayOf(top.first, top.second - GameConfig.TILE_H / 2f)
        val tipR = floatArrayOf(right.first + GameConfig.TILE_W / 2f, right.second)
        val tipB = floatArrayOf(bottom.first, bottom.second + GameConfig.TILE_H / 2f)
        val tipL = floatArrayOf(left.first - GameConfig.TILE_W / 2f, left.second)

        fun rimPath(expand: Float, dropY: Float): AndroidPath = AndroidPath().apply {
            moveTo(px(tipT[0]), py(tipT[1] - expand + dropY))
            lineTo(px(tipR[0] + expand), py(tipR[1] + dropY))
            lineTo(px(tipB[0]), py(tipB[1] + expand + dropY))
            lineTo(px(tipL[0] - expand), py(tipL[1] + dropY))
            close()
        }

        // 岛投影（悬空感）+ 泥土边缘
        cv.drawPath(rimPath(RIM + 6f, SHADOW_DY), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x30201A10 })
        cv.drawPath(rimPath(RIM, 0f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4A3A28.toInt() })

        // 草砖铺地（行内后→前），按格哈希点缀石砖/土路
        val artW = GameConfig.TILE_W * K
        val artH = GameConfig.TILE_ART_H * K
        val artDy = GameConfig.TILE_ART_DY * K
        for (gy in 0 until GameConfig.GRID_N) {
            for (gx in 0 until GameConfig.GRID_N) {
                val (cx, cy) = GameConfig.gridToWorld(gx, gy)
                val hsh = ((gx * 73856093) xor (gy * 19349663)) and 0x7FFFFFFF
                val img = when {
                    stone != null && hsh % 89 == 0 -> stone
                    dirt != null && hsh % 83 == 0 -> dirt
                    else -> tile
                }
                val leftPx = px(cx - GameConfig.TILE_W / 2f)
                val topPx = py(cy + artDy - GameConfig.TILE_ART_H / 2f)
                cv.drawBitmap(img, null, RectF(leftPx, topPx, leftPx + artW, topPx + artH), filter)
            }
        }

        // 网格线（沿格边界的对角线，淡白）
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x1EFFFFFF
            strokeWidth = 1.2f * K
        }
        for (k in 0..GameConfig.GRID_N) {
            val a = GameConfig.gridToWorld(k, 0)
            val b = GameConfig.gridToWorld(k, GameConfig.GRID_N)
            cv.drawLine(px(a.first), py(a.second), px(b.first), py(b.second), line)
            val c = GameConfig.gridToWorld(0, k)
            val d = GameConfig.gridToWorld(GameConfig.GRID_N, k)
            cv.drawLine(px(c.first), py(c.second), px(d.first), py(d.second), line)
        }
        return bmp.asImageBitmap()
    }
}
