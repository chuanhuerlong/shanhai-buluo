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
 * 美术升级 S12：骨骼切片绘制（免费路线）。
 * 按 BoneSolver 世界变换把精灵图区域切片分片绘制：每片绕其骨骼静息点
 * 旋转/缩放并平移增量，静息姿态与整图绘制逐像素重合。
 * 脚底锚点与 SpriteDraw.drawBeast 一致：(x, y) 为脚底中心，绘制宽 w（高同为 w，
 * 精灵为正方形）；facing<0 水平镜像；死亡按 stateTime 淡出。
 * 返回 false 表示无法绘制（无图/尺寸非法），调用方回退 SpriteDraw.drawBeast。
 */
fun DrawScope.drawBeastRig(
    img: ImageBitmap,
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
    /** 出场/技能缩放 */
    pop: Float = 1f,
    /** 片段采样时刻；默认同 stateTime，攻击可传 attackAnimT×片段时长对齐命中帧 */
    clipTime: Float = stateTime
): Boolean {
    if (w <= 0f || img.width <= 0 || img.height <= 0 || rig.parts.isEmpty()) return false

    val clip = rig.clipFor(state)
    // 循环动作以全局时钟采样（stateTime 在防守侧无状态机时不可靠）；非循环用 clipTime
    var sampleT = if (clip.loop) t else clipTime
    if (rig.steppedFps > 0f) {
        // 序列帧对照路径（九尾狐）：帧索引步进采样，模拟 12fps 序列帧节奏
        sampleT = FrameSequencePlayer.steppedTime(sampleT, rig.steppedFps)
    }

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
                val wt = world[part.bone] ?: continue
                val rt = rest[part.bone] ?: continue
                val srcX = (part.left * img.width).roundToInt().coerceIn(0, img.width - 1)
                val srcY = (part.top * img.height).roundToInt().coerceIn(0, img.height - 1)
                val srcW = ((part.right - part.left) * img.width).roundToInt()
                    .coerceIn(1, img.width - srcX)
                val srcH = ((part.bottom - part.top) * img.height).roundToInt()
                    .coerceIn(1, img.height - srcY)
                val pivot = Offset(rt.x * w, rt.y * w)
                val dScale = if (rt.scale != 0f) wt.scale / rt.scale else 1f
                withTransform({
                    translate((wt.x - rt.x) * w, (wt.y - rt.y) * w)
                    rotate(wt.rotDeg - rt.rotDeg, pivot)
                    if (dScale != 1f) scale(dScale, dScale, pivot)
                }) {
                    drawImage(
                        image = img,
                        srcOffset = IntOffset(srcX, srcY),
                        srcSize = IntSize(srcW, srcH),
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
