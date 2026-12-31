package com.shanhai.tribe.ui.animation

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * 美术升级 S5：战斗特效系统（表现层，由战斗事件驱动，不决定伤害）。
 * 粒子对象池 + 数量上限 + 生命周期；序列帧播放器（帧索引纯函数）；
 * 受击闪白与屏幕震动衰减。弹道保留现有程序化绘制。
 */

class ParticleSystem(private val maxParticles: Int = 240) {
    class Particle {
        var x = 0f; var y = 0f; var vx = 0f; var vy = 0f
        var life = 0f; var maxLife = 1f; var size = 4f
        var color: Color = Color.White
        var gravity = 0f
        val alive: Boolean get() = life > 0f
        val alpha: Float get() = (life / maxLife).coerceIn(0f, 1f)
    }

    private val pool = ArrayDeque<Particle>()
    val active = mutableListOf<Particle>()

    fun burst(
        x: Float, y: Float, count: Int, color: Color,
        speed: Float = 90f, lifeSec: Float = 0.5f, size: Float = 4f,
        gravity: Float = 160f, random: Random = Random.Default
    ) {
        repeat(count) {
            if (active.size >= maxParticles) return
            val p = pool.removeLastOrNull() ?: Particle()
            val angle = random.nextFloat() * (Math.PI * 2).toFloat()
            val sp = speed * (0.35f + random.nextFloat() * 0.85f)
            p.x = x; p.y = y
            p.vx = cos(angle) * sp; p.vy = sin(angle) * sp - speed * 0.35f
            p.maxLife = lifeSec * (0.6f + random.nextFloat() * 0.7f)
            p.life = p.maxLife
            p.size = size * (0.6f + random.nextFloat() * 0.9f)
            p.color = color; p.gravity = gravity
            active.add(p)
        }
    }

    fun update(dt: Float) {
        if (dt <= 0f) return
        val it = active.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life -= dt
            if (!p.alive) {
                it.remove()
                if (pool.size < maxParticles) pool.addLast(p)
            } else {
                p.vy += p.gravity * dt
                p.x += p.vx * dt; p.y += p.vy * dt
            }
        }
    }

    fun DrawScope.draw() {
        for (p in active) {
            drawCircle(p.color.copy(alpha = p.alpha * 0.85f), radius = p.size, center = Offset(p.x, p.y))
        }
    }

    fun clear() {
        pool.addAll(active); active.clear()
    }
}

/** 序列帧播放器：帧索引为纯函数，供爆炸/烟雾等序列帧素材使用 */
object SpriteAnimationPlayer {
    fun frameIndex(elapsedSec: Float, frameCount: Int, fps: Float, loop: Boolean): Int {
        if (frameCount <= 0 || fps <= 0f) return 0
        val raw = (elapsedSec.coerceAtLeast(0f) * fps).toInt()
        return if (loop) raw % frameCount else raw.coerceAtMost(frameCount - 1)
    }

    fun isFinished(elapsedSec: Float, frameCount: Int, fps: Float): Boolean =
        frameCount > 0 && fps > 0f && elapsedSec * fps >= frameCount
}

/** 屏幕震动：振幅指数衰减，偏移为纯函数（地震征兆与重击共用） */
object ScreenShake {
    fun offset(elapsedSec: Float, amplitude: Float, decayPerSec: Float = 6f): Offset {
        if (amplitude <= 0f) return Offset.Zero
        val amp = amplitude * kotlin.math.exp(-decayPerSec * elapsedSec.coerceAtLeast(0f))
        if (amp < 0.1f) return Offset.Zero
        return Offset(
            amp * sin(elapsedSec * 71f),
            amp * cos(elapsedSec * 83f) * 0.7f
        )
    }
}

/** 建筑动画状态（S4）：主体 PNG 不变，状态决定叠加表现 */
enum class BuildingAnimState { NORMAL, DAMAGED_1, DAMAGED_2, DESTROYED, WORKING, FULL }

object BuildingAnimation {
    fun damageState(hpRatio: Float, dead: Boolean): BuildingAnimState = when {
        dead || hpRatio <= 0f -> BuildingAnimState.DESTROYED
        hpRatio < 0.35f -> BuildingAnimState.DAMAGED_2
        hpRatio < 0.7f -> BuildingAnimState.DAMAGED_1
        else -> BuildingAnimState.NORMAL
    }

    /** 受损冒烟强度 0..1（粒子发射率依据） */
    fun smokeIntensity(state: BuildingAnimState): Float = when (state) {
        BuildingAnimState.DAMAGED_1 -> 0.35f
        BuildingAnimState.DAMAGED_2 -> 0.8f
        BuildingAnimState.DESTROYED -> 0.5f
        else -> 0f
    }

    /** 资源建筑工作浮动（像素，世界单位）：缓慢呼吸式上下 */
    fun workingBob(t: Float, working: Boolean): Float =
        if (working) 1.6f * sin(t * 2.2f) else 0f

    /** 防御塔部件朝向角（度）：朝目标方向，-90 为正上方基准 */
    fun turretAngleDeg(fromX: Float, fromY: Float, toX: Float, toY: Float): Float =
        Math.toDegrees(kotlin.math.atan2((toY - fromY).toDouble(), (toX - fromX).toDouble())).toFloat()
}
