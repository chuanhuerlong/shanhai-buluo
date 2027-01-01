package com.shanhai.tribe.ui.animation

import kotlin.math.cos
import kotlin.math.sin

/**
 * 美术升级 S11：自研程序化骨骼求解器（免费路线，纯 Kotlin，无 Android/Compose 依赖）。
 *
 * 坐标口径（与 SpriteDraw.drawBeast 一致）：原点在脚底中心，x 向右（精灵原图朝向），
 * y 向下（屏幕坐标），单位为「相对精灵绘制宽 w 的比例」——绘制时乘以 w 即得世界单位。
 * 骨骼 rest 位置是相对父骨骼的局部偏移；关键帧 dx/dy/rotDeg/scale 是相对 rest 的增量。
 * 旋转为度，正值在屏幕坐标下为顺时针；缩放为均匀缩放（复合精确，无剪切）。
 */

/** 骨骼：[parent] 为父骨骼名，null=根骨骼；rest 为相对父骨骼的静息局部变换 */
data class Bone(
    val name: String,
    val parent: String? = null,
    val restX: Float = 0f,
    val restY: Float = 0f,
    val restRotDeg: Float = 0f
)

/** 关键帧：相对骨骼 rest 的增量（dx/dy 比例单位，rotDeg 度，scale 乘子） */
data class Keyframe(
    val time: Float,
    val dx: Float = 0f,
    val dy: Float = 0f,
    val rotDeg: Float = 0f,
    val scale: Float = 1f
)

/** 动作片段：[tracks] 为骨骼名→关键帧列表（任意顺序，采样时按时间排序） */
data class Clip(
    val duration: Float,
    val loop: Boolean,
    val tracks: Map<String, List<Keyframe>>
) {
    init {
        require(duration > 0f) { "clip duration must be > 0" }
    }
}

/** 骨骼局部姿态增量（采样/混合的中间量） */
data class BonePose(
    val dx: Float = 0f,
    val dy: Float = 0f,
    val rotDeg: Float = 0f,
    val scale: Float = 1f
) {
    companion object { val IDENTITY = BonePose() }
}

/** 骨骼世界变换（比例单位，相对脚底原点） */
data class WorldTransform(
    val x: Float,
    val y: Float,
    val rotDeg: Float,
    val scale: Float
)

/**
 * 骨架：骨骼集合 + 动作片段表（键为动作名 idle/walk/attack/skill/hit/death）。
 * 构造时校验：骨骼名唯一、父骨骼存在、无环；[orderedBones] 为父在子前的拓扑序。
 */
class Rig(
    val bones: List<Bone>,
    val clips: Map<String, Clip>
) {
    val orderedBones: List<Bone>
    private val byName: Map<String, Bone>

    init {
        require(bones.isNotEmpty()) { "rig needs at least one bone" }
        byName = bones.associateBy { it.name }
        require(byName.size == bones.size) { "duplicate bone name" }
        for (b in bones) {
            require(b.parent == null || b.parent in byName) { "bone ${b.name} parent ${b.parent} missing" }
        }
        val ordered = mutableListOf<Bone>()
        val done = mutableSetOf<String>()
        fun visit(b: Bone, stack: Set<String>) {
            if (b.name in done) return
            require(b.name !in stack) { "bone cycle at ${b.name}" }
            b.parent?.let { visit(byName.getValue(it), stack + b.name) }
            done += b.name
            ordered += b
        }
        bones.forEach { visit(it, emptySet()) }
        orderedBones = ordered
    }

    fun bone(name: String): Bone? = byName[name]
    fun clip(name: String): Clip? = clips[name]

    /** 静息世界变换（无关键帧增量），绘制切片以此为枢轴基准 */
    val restWorld: Map<String, WorldTransform> by lazy {
        BoneSolver.solveWorld(this, emptyMap())
    }
}

object BoneSolver {

    /** 片段内时间：循环取模，非循环钳制到 [0, duration] */
    fun clipTime(clip: Clip, time: Float): Float {
        if (time <= 0f) return 0f
        return if (clip.loop) {
            val t = time % clip.duration
            if (t < 0f) t + clip.duration else t
        } else {
            time.coerceAtMost(clip.duration)
        }
    }

    /**
     * 采样一条轨道在 [time]（已按片段循环/钳制处理）的局部姿态。
     * 段内 smoothstep 缓动插值；循环片段首尾之间跨界插值（末帧→首帧+duration），保证无缝。
     */
    fun sampleTrack(keys: List<Keyframe>, time: Float, clip: Clip): BonePose {
        if (keys.isEmpty()) return BonePose.IDENTITY
        val sorted = keys.sortedBy { it.time }
        if (sorted.size == 1) return sorted[0].toPose()
        val t = clipTime(clip, time)
        val first = sorted.first()
        val last = sorted.last()
        return when {
            t < first.time -> if (clip.loop) {
                // 跨界段：last（time-duration）→ first
                lerpPose(last.toPose(), first.toPose(),
                    frac(t, last.time - clip.duration, first.time))
            } else first.toPose()
            t >= last.time -> if (clip.loop && t > last.time) {
                // 跨界段：last → first（time+duration）
                lerpPose(last.toPose(), first.toPose(),
                    frac(t, last.time, first.time + clip.duration))
            } else last.toPose()
            else -> {
                var i = 0
                while (i < sorted.size - 2 && sorted[i + 1].time <= t) i++
                val a = sorted[i]
                val b = sorted[i + 1]
                lerpPose(a.toPose(), b.toPose(), frac(t, a.time, b.time))
            }
        }
    }

    /** 采样整个片段：每根骨骼的局部姿态增量（无轨道的骨骼为 IDENTITY） */
    fun sampleLocal(rig: Rig, clip: Clip, time: Float): Map<String, BonePose> =
        rig.orderedBones.associate { bone ->
            bone.name to (clip.tracks[bone.name]?.let { sampleTrack(it, time, clip) }
                ?: BonePose.IDENTITY)
        }

    /**
     * 世界变换求解：父子复合平移/旋转/均匀缩放。
     * world = parentWorld ∘ (rest + pose)：局部偏移先经父旋转/缩放，再加父平移。
     */
    fun solveWorld(rig: Rig, local: Map<String, BonePose>): Map<String, WorldTransform> {
        val out = LinkedHashMap<String, WorldTransform>(rig.orderedBones.size)
        for (bone in rig.orderedBones) {
            val pose = local[bone.name] ?: BonePose.IDENTITY
            val lx = bone.restX + pose.dx
            val ly = bone.restY + pose.dy
            val lrot = bone.restRotDeg + pose.rotDeg
            val parent = bone.parent?.let { out[it] }
            out[bone.name] = if (parent == null) {
                WorldTransform(lx, ly, lrot, pose.scale)
            } else {
                val rad = Math.toRadians(parent.rotDeg.toDouble())
                val c = cos(rad).toFloat()
                val s = sin(rad).toFloat()
                WorldTransform(
                    x = parent.x + (lx * c - ly * s) * parent.scale,
                    y = parent.y + (lx * s + ly * c) * parent.scale,
                    rotDeg = parent.rotDeg + lrot,
                    scale = parent.scale * pose.scale
                )
            }
        }
        return out
    }

    /** 采样 + 求解一步到位 */
    fun sampleWorld(rig: Rig, clip: Clip, time: Float): Map<String, WorldTransform> =
        solveWorld(rig, sampleLocal(rig, clip, time))

    /** 局部姿态混合（crossfade）：weight 0=全 a，1=全 b；缩放按乘性插值 */
    fun blendLocal(
        a: Map<String, BonePose>,
        b: Map<String, BonePose>,
        weight: Float
    ): Map<String, BonePose> {
        val w = weight.coerceIn(0f, 1f)
        if (w <= 0f) return a
        if (w >= 1f) return b
        return (a.keys + b.keys).associateWith { name ->
            lerpPose(a[name] ?: BonePose.IDENTITY, b[name] ?: BonePose.IDENTITY, w)
        }
    }

    /**
     * 动作切换混合采样：from 片段在 [fromTime] 的姿态与 to 片段在 [toTime] 的姿态
     * 按 [weight]（0..1）混合后求解世界变换。weight 由调用方按切换后时长推进
     * （如 min(1, stateTime / 0.15f)）。
     */
    fun sampleBlendedWorld(
        rig: Rig,
        from: Clip, fromTime: Float,
        to: Clip, toTime: Float,
        weight: Float
    ): Map<String, WorldTransform> = solveWorld(
        rig,
        blendLocal(sampleLocal(rig, from, fromTime), sampleLocal(rig, to, toTime), weight)
    )

    private fun Keyframe.toPose() = BonePose(dx, dy, rotDeg, scale)

    private fun frac(t: Float, a: Float, b: Float): Float =
        if (b <= a) 1f else ((t - a) / (b - a)).coerceIn(0f, 1f)

    private fun lerpPose(a: BonePose, b: BonePose, f: Float): BonePose {
        val e = f * f * (3f - 2f * f) // smoothstep
        return BonePose(
            dx = a.dx + (b.dx - a.dx) * e,
            dy = a.dy + (b.dy - a.dy) * e,
            rotDeg = a.rotDeg + (b.rotDeg - a.rotDeg) * e,
            scale = a.scale + (b.scale - a.scale) * e
        )
    }
}

/**
 * 序列帧播放器纯逻辑（S12 对照路径）：帧数/fps/循环/完成回调。
 * 与 Effects.SpriteAnimationPlayer 的纯函数帧索引等价，这里是有状态版本，
 * 供需要「播完回调」的场合与单测对照；不依赖任何帧图片资源。
 */
class FrameSequencePlayer(
    val frameCount: Int,
    val fps: Float,
    val loop: Boolean,
    private val onComplete: (() -> Unit)? = null
) {
    init {
        require(frameCount > 0) { "frameCount must be > 0" }
        require(fps > 0f) { "fps must be > 0" }
    }

    var elapsed: Float = 0f
        private set
    var finished: Boolean = false
        private set

    val frame: Int
        get() {
            val raw = (elapsed * fps).toInt()
            return if (loop) raw % frameCount else raw.coerceAtMost(frameCount - 1)
        }

    /** 推进 dt 秒，返回当前帧索引；非循环播完时触发一次 onComplete 并停在末帧 */
    fun update(dt: Float): Int {
        if (dt > 0f && !finished) {
            elapsed += dt
            if (!loop && elapsed * fps >= frameCount) {
                finished = true
                onComplete?.invoke()
            }
        }
        return frame
    }

    fun reset() {
        elapsed = 0f
        finished = false
    }

    companion object {
        /** 无状态帧索引（与 SpriteAnimationPlayer.frameIndex 同口径） */
        fun frameAt(elapsedSec: Float, frameCount: Int, fps: Float, loop: Boolean): Int {
            if (frameCount <= 0 || fps <= 0f) return 0
            val raw = (elapsedSec.coerceAtLeast(0f) * fps).toInt()
            return if (loop) raw % frameCount else raw.coerceAtMost(frameCount - 1)
        }

        /** 把连续时间量化到序列帧步进（骨骼采样模拟序列帧用）：返回帧起始时刻 */
        fun steppedTime(elapsedSec: Float, fps: Float): Float =
            if (fps <= 0f) elapsedSec
            else (elapsedSec.coerceAtLeast(0f) * fps).toInt() / fps
    }
}
