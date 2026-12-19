package com.shanhai.tribe.core.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.PI
import kotlin.math.sin

/**
 * 异兽贴图通用绘制（战斗画布与阵型槽位共用）：
 * 脚底锚点、朝左水平翻转、呼吸缩放、行进起伏、出场 pop、蓄力后仰、前冲、受击闪白。
 * 全部为表现层参数，由调用方按自身状态计算；Idle 动画 = 仅呼吸（breathAmp/breathHz）。
 */
object SpriteDraw {

    fun DrawScope.drawBeast(
        img: ImageBitmap,
        x: Float,
        y: Float,
        w: Float,
        /** 动画时间（秒），驱动呼吸/起伏 */
        t: Float,
        /** 朝向：1 右 / -1 左 */
        facing: Int = 1,
        breathAmp: Float = 0.03f,
        breathHz: Float = 0.5f,
        bobAmp: Float = 0f,
        bobHz: Float = 1.8f,
        /** 出场缩放 0..1 */
        pop: Float = 1f,
        /** 蓄力后仰角度（度） */
        leanDeg: Float = 0f,
        /** 前冲位移（世界单位，x 方向） */
        lunge: Float = 0f,
        /** 受击闪白 0..1 */
        flashAlpha: Float = 0f,
        alpha: Float = 1f,
        filter: ColorFilter? = null
    ) {
        val breath = 1f + breathAmp * sin((t * 2.0 * PI * breathHz).toFloat())
        val bob = bobAmp * sin((t * 2.0 * PI * bobHz).toFloat())

        fun drawBody(a: Float, f: ColorFilter?) {
            withTransform({
                translate(x, y)
                if (facing < 0) scale(-1f, 1f, Offset.Zero)
                translate(lunge, 0f)
                rotate(leanDeg, Offset.Zero)
                translate(0f, bob)
                scale(breath * pop, breath * pop, Offset.Zero)
                translate(-w / 2f, -w)
                scale(w / img.width, w / img.height, Offset.Zero)
            }) {
                drawImage(img, alpha = a, colorFilter = f)
            }
        }

        drawBody(alpha, filter)
        if (flashAlpha > 0f) {
            drawBody(flashAlpha.coerceIn(0f, 1f), ColorFilter.tint(Color.White, BlendMode.SrcIn))
        }
    }
}
