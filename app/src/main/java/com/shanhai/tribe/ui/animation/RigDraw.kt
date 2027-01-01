package com.shanhai.tribe.ui.animation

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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/**
 * 关节动画绘制：离线拆分的部件图按骨骼世界变换逐件绘制。
 * 每件绕其关节枢轴旋转（M = T(pivot) R(θ) T(-pivot)）并平移到骨骼世界位置；
 * 静息姿态与整图逐像素重合（离线校验 diff=0）。无任何缩放挤压。
 * 脚底锚点与 SpriteDraw.drawBeast 一致：(x, y) 为脚底中心，绘制宽 w（高同为 w）；
 * facing<0 水平镜像；死亡按 stateTime 淡出。
 * 返回 false 表示部件图缺失，调用方回退 SpriteDraw.drawBeast 整图绘制。
 */
fun DrawScope.drawBeastRig(
    /** 骨骼名→部件图（ArtAssets.beastParts 加载，缺任一件传 null 走回退） */
    partImages: Map<String, ImageBitmap>?,
    x: Float,
    y: Float,
    w: Float,
    /** 动画时钟秒（相位偏移由调用方加），驱动循环动作与混合基准 */
    t: Float,
    /** 朝向：1 右 / -1 左（与 drawBeast 同口径） */
    facing: Int = 1,
    state: CreatureAnimationState = CreatureAnimationState.IDLE,
    /** 当前状态已持续秒（死亡淡出与切换混合用） */
    stateTime: Float = 0f,
    rig: CreatureRig,
    alpha: Float = 1f,
    /** 受击闪白 0..1 */
    flash: Float = 0f,
    /** 出场缩放（整单位均匀缩放，非躯干挤压） */
    pop: Float = 1f,
    /** 片段采样时刻；默认同 stateTime，攻击可传 attackAnimT×片段时长对齐命中帧 */
    clipTime: Float = stateTime
): Boolean {
    if (w <= 0f || rig.parts.isEmpty() || partImages == null) return false
    if (rig.parts.any { partImages[it.bone] == null }) return false

    val clip = rig.clipFor(state)
    // 循环动作以全局时钟采样（stateTime 在防守侧无状态机时不可靠）；非循环用 clipTime
    val sampleT = if (clip.loop) t else clipTime

    // 动作切换混合：非循环动作入场 0.15s 内从 idle 姿态 crossfade
    val fadeDur = 0.15f
    val world: Map<String, WorldTransform> =
        if (!clip.loop && clipTime < fadeDur && state != CreatureAnimationState.DEATH) {
            val idle = rig.rig.clip("idle")
            if (idle != null) {
                BoneSolver.sampleBlendedWorld(
                    rig.rig, idle, t, clip, sampleT,
                    weight = (clipTime / fadeDur).coerceIn(0f, 1f)
                )
            } else {
                BoneSolver.sampleWorld(rig.rig, clip, sampleT)
            }
        } else {
            BoneSolver.sampleWorld(rig.rig, clip, sampleT)
        }

    var a = alpha.coerceIn(0f, 1f)
    if (state == CreatureAnimationState.DEATH) {
        a *= 1f - (stateTime / clip.duration).coerceIn(0f, 1f)
    }
    if (a <= 0f && flash <= 0f) return true // 已淡出完毕，视为绘制成功（不回退整图）

    val rest = rig.rig.restWorld

    fun drawParts(partAlpha: Float, filter: ColorFilter?) {
        if (partAlpha <= 0f) return
        withTransform({
            translate(x, y)
            if (facing < 0) scale(-1f, 1f, Offset.Zero)
            if (pop != 1f) scale(pop, pop, Offset.Zero)
        }) {
            for (part in rig.parts) {
                val img = partImages[part.bone] ?: continue
                val wt = world[part.bone] ?: continue
                val rt = rest[part.bone] ?: continue
                // 枢轴在脚底原点坐标系的位置（比例单位→像素）
                val pivot = Offset((part.pivotX - 0.5f) * w, (part.pivotY - 1f) * w)
                withTransform({
                    // 骨骼世界位置增量平移 + 绕关节枢轴旋转（无缩放）
                    translate((wt.x - rt.x) * w, (wt.y - rt.y) * w)
                    rotate(wt.rotDeg - rt.rotDeg, pivot)
                }) {
                    drawImage(
                        image = img,
                        dstOffset = IntOffset(
                            ((part.left - 0.5f) * w).roundToInt(),
                            ((part.top - 1f) * w).roundToInt()
                        ),
                        dstSize = IntSize(
                            ((part.right - part.left) * w).roundToInt().coerceAtLeast(1),
                            ((part.bottom - part.top) * w).roundToInt().coerceAtLeast(1)
                        ),
                        alpha = partAlpha,
                        colorFilter = filter
                    )
                }
            }
        }
    }

    drawParts(a, null)
    if (flash > 0f) {
        drawParts(flash.coerceIn(0f, 1f) * a,
            ColorFilter.tint(Color.White, BlendMode.SrcIn))
    }
    return true
}
