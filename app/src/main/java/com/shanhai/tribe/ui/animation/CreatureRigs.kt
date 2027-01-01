package com.shanhai.tribe.ui.animation

import com.shanhai.tribe.core.model.BeastType
import kotlin.math.PI
import kotlin.math.sin

/**
 * 美术升级 S10/S13：10 种异兽的自研骨骼配置（免费路线，配置驱动）。
 *
 * 每只异兽 = 骨架（root/body/head/tail[/tail2/wing/seg]/legF/legB，按体型增减）
 * + 五动作片段（idle/walk/attack/hit/death，skill 为 attack 增强版）
 * + 部件绑定（精灵图区域切片，srcRect 为相对整图的比例坐标）。
 * 精灵原图均为朝右（头 +x、尾 -x），切片静息位置与整图完全重合，
 * 骨骼增量变换绕骨骼静息点旋转/缩放切片；朝向镜像由绘制层统一处理。
 * 切片区域按现有 512×512 精灵的体型目测标定（见报告限制说明），改数值即可微调。
 */

/** 部件切片绑定：[bone] 驱动，srcRect 为整图比例坐标，[order] 越小越先画（靠后） */
data class PartSlice(
    val bone: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val order: Int
) {
    init {
        require(left in 0f..1f && right in 0f..1f && left < right) { "bad slice x $left..$right" }
        require(top in 0f..1f && bottom in 0f..1f && top < bottom) { "bad slice y $top..$bottom" }
    }
}

/** 一只异兽的完整骨骼美术配置 */
class CreatureRig(
    val beast: BeastType,
    val rig: Rig,
    parts: List<PartSlice>,
    /** >0 时按此 fps 步进采样（序列帧对照路径，九尾狐 12fps）；0=连续骨骼采样 */
    val steppedFps: Float = 0f
) {
    /** 按绘制顺序排好的部件 */
    val parts: List<PartSlice> = parts.sortedBy { it.order }

    init {
        require(parts.isNotEmpty()) { "rig $beast needs parts" }
        for (p in parts) require(rig.bone(p.bone) != null) { "part bone ${p.bone} not in rig $beast" }
    }

    fun clipFor(state: CreatureAnimationState): Clip {
        val name = CreatureArtConfigs.of(beast).animations[state] ?: "idle"
        return rig.clip(name) ?: rig.clip("idle")!!
    }
}

object CreatureRigs {
    private val rigs: Map<BeastType, CreatureRig> = mapOf(
        // 九尾狐：双层尾巴切片（上/下两组尾）相位错开摆动；序列帧步进对照路径
        BeastType.NINE_TAIL_FOX to build(
            BeastType.NINE_TAIL_FOX,
            Profile(
                agility = 1.15f, tail2 = true, steppedFps = 12f,
                head = slice(0.56f, 0.14f, 0.99f, 0.62f, 3),
                body = slice(0.30f, 0.28f, 0.78f, 0.88f, 2),
                tail = slice(0.02f, 0.30f, 0.40f, 0.90f, 0),
                tail2Slice = slice(0.04f, 0.12f, 0.44f, 0.52f, 0)
            )
        ),
        // 穷奇：虎身双翼，翼骨扑动
        BeastType.QIONGQI to build(
            BeastType.QIONGQI,
            Profile(
                agility = 1.0f, wing = true,
                head = slice(0.58f, 0.10f, 1.00f, 0.66f, 3),
                wingSlice = slice(0.34f, 0.04f, 0.78f, 0.50f, 1)
            )
        ),
        // 饕餮：巨口占右半身，重装慢动
        BeastType.TAOTIE to build(
            BeastType.TAOTIE,
            Profile(
                agility = 0.55f, legSwing = 0.5f,
                head = slice(0.42f, 0.12f, 1.00f, 0.88f, 3),
                body = slice(0.10f, 0.25f, 0.62f, 0.90f, 2),
                tail = slice(0.00f, 0.35f, 0.22f, 0.80f, 0)
            )
        ),
        // 玄武：重甲龟身少动，背上蛇身借 tail 骨摆动，死亡只下沉不翻倒
        BeastType.XUANWU to build(
            BeastType.XUANWU,
            Profile(
                agility = 0.35f, legSwing = 0.4f, deathRot = 22f,
                headDx = 0.32f, headDy = -0.02f, tailDx = 0.12f, tailDy = -0.36f,
                head = slice(0.62f, 0.38f, 0.98f, 0.78f, 3),
                body = slice(0.08f, 0.30f, 0.84f, 0.90f, 2),
                tail = slice(0.28f, 0.06f, 0.74f, 0.44f, 3)
            )
        ),
        // 应龙：翼+长尾，飞行起伏
        BeastType.YINGLONG to build(
            BeastType.YINGLONG,
            Profile(
                agility = 1.0f, wing = true, tail2 = true, flying = true,
                head = slice(0.60f, 0.06f, 1.00f, 0.55f, 3),
                wingSlice = slice(0.30f, 0.02f, 0.72f, 0.55f, 1),
                tail = slice(0.00f, 0.25f, 0.32f, 0.92f, 0),
                tail2Slice = slice(0.02f, 0.10f, 0.36f, 0.50f, 0)
            )
        ),
        // 朱雀：大翼+尾羽，腿部弱摆、翼扑为主
        BeastType.ZHUQUE to build(
            BeastType.ZHUQUE,
            Profile(
                agility = 1.2f, wing = true, tail2 = true, flying = true, legSwing = 0.3f,
                head = slice(0.62f, 0.10f, 1.00f, 0.58f, 3),
                wingSlice = slice(0.22f, 0.08f, 0.70f, 0.62f, 1),
                tail = slice(0.00f, 0.30f, 0.38f, 0.95f, 0),
                tail2Slice = slice(0.02f, 0.12f, 0.40f, 0.52f, 0)
            )
        ),
        // 烛龙：长身分段（seg 中段）+鬃毛大头切片，段间相位波浪
        BeastType.ZHULONG to build(
            BeastType.ZHULONG,
            Profile(
                agility = 0.8f, tail2 = true, seg = true,
                head = slice(0.48f, 0.04f, 1.00f, 0.60f, 3),
                body = slice(0.38f, 0.28f, 0.82f, 0.88f, 2),
                segSlice = slice(0.18f, 0.30f, 0.55f, 0.85f, 1),
                tail = slice(0.00f, 0.35f, 0.30f, 0.92f, 0),
                tail2Slice = slice(0.02f, 0.15f, 0.34f, 0.55f, 0)
            )
        ),
        // 白泽：鹿角鬃毛随头骨
        BeastType.BAIZE to build(
            BeastType.BAIZE,
            Profile(
                agility = 0.9f,
                head = slice(0.42f, 0.02f, 0.98f, 0.60f, 3),
                tail = slice(0.04f, 0.30f, 0.34f, 0.85f, 0)
            )
        ),
        // 祸斗：火焰鬃毛与火尾
        BeastType.HUODAO to build(
            BeastType.HUODAO,
            Profile(
                agility = 1.1f,
                head = slice(0.52f, 0.06f, 1.00f, 0.66f, 3),
                tail = slice(0.00f, 0.05f, 0.36f, 0.70f, 0)
            )
        ),
        // 麒麟：角鬃随头骨，尾带流苏
        BeastType.QILIN to build(
            BeastType.QILIN,
            Profile(
                agility = 0.95f,
                head = slice(0.48f, 0.02f, 0.98f, 0.62f, 3),
                tail = slice(0.02f, 0.15f, 0.36f, 0.80f, 0)
            )
        )
    )

    fun of(beast: BeastType): CreatureRig = rigs.getValue(beast)
    fun all(): Collection<CreatureRig> = rigs.values

    // ---- 配置构建 ----

    private fun slice(l: Float, t: Float, r: Float, b: Float, order: Int) =
        PartSlice("", l, t, r, b, order) // bone 名在 build 时绑定

    private data class Profile(
        val agility: Float = 1f,
        val legSwing: Float = 1f,
        val flying: Boolean = false,
        val wing: Boolean = false,
        val tail2: Boolean = false,
        val seg: Boolean = false,
        val deathRot: Float = 66f,
        val steppedFps: Float = 0f,
        val headDx: Float = 0.30f,
        val headDy: Float = -0.24f,
        val tailDx: Float = -0.27f,
        val tailDy: Float = -0.08f,
        val head: PartSlice = slice(0.60f, 0.08f, 1.00f, 0.64f, 3),
        val body: PartSlice = slice(0.24f, 0.20f, 0.80f, 0.88f, 2),
        val tail: PartSlice = slice(0.00f, 0.10f, 0.34f, 0.90f, 0),
        val tail2Slice: PartSlice = slice(0.02f, 0.04f, 0.40f, 0.55f, 0),
        val wingSlice: PartSlice = slice(0.28f, 0.02f, 0.74f, 0.54f, 1),
        val segSlice: PartSlice = slice(0.18f, 0.30f, 0.55f, 0.85f, 1),
        val legF: PartSlice = slice(0.50f, 0.52f, 0.92f, 1.00f, 1),
        val legB: PartSlice = slice(0.08f, 0.52f, 0.50f, 1.00f, 1)
    )

    private fun build(beast: BeastType, p: Profile): CreatureRig {
        val bones = mutableListOf(
            Bone("root"),
            Bone("body", "root", -0.02f, -0.44f),
            Bone("head", "body", p.headDx, p.headDy),
            Bone("tail", "body", p.tailDx, p.tailDy)
        )
        if (p.tail2) bones += Bone("tail2", "body", -0.24f, -0.20f)
        if (p.seg) bones += Bone("seg", "body", -0.16f, 0.05f)
        if (p.wing) bones += Bone("wing", "body", -0.04f, -0.26f)
        bones += Bone("legF", "body", 0.19f, 0.17f)
        bones += Bone("legB", "body", -0.19f, 0.17f)

        val parts = mutableListOf(
            p.tail.copy(bone = "tail"),
            p.legB.copy(bone = "legB"),
            p.legF.copy(bone = "legF"),
            p.body.copy(bone = "body"),
            p.head.copy(bone = "head")
        )
        if (p.tail2) parts += p.tail2Slice.copy(bone = "tail2")
        if (p.seg) parts += p.segSlice.copy(bone = "seg")
        if (p.wing) parts += p.wingSlice.copy(bone = "wing")

        return CreatureRig(beast, Rig(bones, clips(p)), parts, p.steppedFps)
    }

    private fun kf(t: Float, dx: Float = 0f, dy: Float = 0f, rot: Float = 0f, scale: Float = 1f) =
        Keyframe(t, dx, dy, rot, scale)

    /** 正弦轨道：duration 内 cycles 个周期，phase 为周期相位 0..1 */
    private fun sine(
        duration: Float, cycles: Float,
        dyAmp: Float = 0f, rotAmp: Float = 0f, scaleAmp: Float = 0f, phase: Float = 0f
    ): List<Keyframe> {
        val steps = 8
        return (0..steps).map { i ->
            val f = i.toFloat() / steps
            val s = sin(((f * cycles + phase) * 2.0 * PI).toFloat())
            kf(duration * f, dy = dyAmp * s, rot = rotAmp * s, scale = 1f + scaleAmp * s)
        }
    }

    private fun clips(p: Profile): Map<String, Clip> {
        val a = p.agility
        val bob = if (p.flying) 0.030f else 0.016f

        val idle = Clip(2.4f, loop = true, tracks = buildMap {
            put("body", sine(2.4f, 1f, dyAmp = 0.006f * a, scaleAmp = 0.018f * a))
            put("head", sine(2.4f, 1f, rotAmp = 2.2f * a, phase = 0.25f))
            put("tail", sine(2.4f, 1f, rotAmp = 7f * a, phase = 0.1f))
            if (p.tail2) put("tail2", sine(2.4f, 1f, rotAmp = 9f * a, phase = 0.28f))
            if (p.seg) put("seg", sine(2.4f, 1f, rotAmp = 3f * a, phase = 0.4f))
            if (p.wing) put("wing", sine(2.4f, 1f, rotAmp = 3.5f * a, phase = 0.15f))
        })

        val walk = Clip(0.6f, loop = true, tracks = buildMap {
            put("body", sine(0.6f, 2f, dyAmp = bob * a))
            put("head", sine(0.6f, 2f, dyAmp = 0.008f * a, rotAmp = 3f * a, phase = 0.12f))
            put("legF", sine(0.6f, 1f, rotAmp = 24f * p.legSwing))
            put("legB", sine(0.6f, 1f, rotAmp = 24f * p.legSwing, phase = 0.5f))
            put("tail", sine(0.6f, 1f, rotAmp = 10f * a, phase = 0.2f))
            if (p.tail2) put("tail2", sine(0.6f, 1f, rotAmp = 12f * a, phase = 0.38f))
            if (p.seg) put("seg", sine(0.6f, 1f, rotAmp = 5f * a, phase = 0.25f))
            if (p.wing) put("wing", sine(0.6f, 1f, rotAmp = (if (p.flying) 26f else 6f) * a, phase = 0.05f))
        })

        val attack = Clip(0.55f, loop = false, tracks = buildMap {
            // 蓄力后撤 → 前冲打击 → 回位（与 CreaturePoseSolver 攻击相位口径一致）
            put("body", listOf(
                kf(0f), kf(0.18f, dx = -0.035f * a, rot = 4f * a),
                kf(0.32f, dx = 0.085f * a, rot = -6f * a), kf(0.55f)
            ))
            put("head", listOf(
                kf(0f), kf(0.18f, dx = -0.02f * a, rot = 6f * a),
                kf(0.32f, dx = 0.055f * a, rot = -10f * a), kf(0.55f)
            ))
            put("tail", listOf(
                kf(0f), kf(0.18f, rot = -8f * a), kf(0.32f, rot = 12f * a), kf(0.55f)
            ))
            if (p.tail2) put("tail2", listOf(
                kf(0f), kf(0.22f, rot = -10f * a), kf(0.38f, rot = 14f * a), kf(0.55f)
            ))
            if (p.seg) put("seg", listOf(
                kf(0f), kf(0.18f, rot = -4f * a), kf(0.32f, rot = 6f * a), kf(0.55f)
            ))
            if (p.wing) put("wing", listOf(
                kf(0f), kf(0.18f, rot = 8f * a), kf(0.32f, rot = -16f * a), kf(0.55f)
            ))
            put("legF", listOf(kf(0f), kf(0.32f, rot = -12f * p.legSwing), kf(0.55f)))
            put("legB", listOf(kf(0f), kf(0.32f, rot = 10f * p.legSwing), kf(0.55f)))
        })

        // skill = attack 增强：幅度 ×1.6、时长拉长、身体放大 pop
        val skill = Clip(0.8f, loop = false, tracks = attack.tracks.mapValues { (bone, keys) ->
            keys.map { k ->
                Keyframe(
                    time = k.time * (0.8f / 0.55f),
                    dx = k.dx * 1.6f, dy = k.dy * 1.6f, rotDeg = k.rotDeg * 1.6f,
                    scale = if (bone == "body") {
                        when {
                            k.time == 0f || k.time >= 0.55f -> 1f
                            k.time < 0.3f -> 1.06f
                            else -> 1.12f
                        }
                    } else k.scale
                )
            }
        })

        val hit = Clip(0.3f, loop = false, tracks = buildMap {
            put("body", listOf(
                kf(0f), kf(0.07f, dx = -0.05f * a, rot = 7f * a, scale = 0.94f), kf(0.3f)
            ))
            put("head", listOf(kf(0f), kf(0.07f, rot = 12f * a), kf(0.3f)))
            put("tail", listOf(kf(0f), kf(0.07f, rot = -10f * a), kf(0.3f)))
            if (p.wing) put("wing", listOf(kf(0f), kf(0.07f, rot = 14f * a), kf(0.3f)))
        })

        val death = Clip(0.7f, loop = false, tracks = buildMap {
            // 绕脚底前倒 + 下沉（淡出由绘制层 alpha 处理）
            put("root", listOf(
                kf(0f), kf(0.45f, dy = 0.015f, rot = p.deathRot * 0.85f),
                kf(0.7f, dy = 0.03f, rot = p.deathRot)
            ))
            put("body", listOf(kf(0f), kf(0.7f, scale = 0.92f)))
            put("head", listOf(kf(0f), kf(0.7f, rot = 14f)))
            put("tail", listOf(kf(0f), kf(0.7f, rot = -16f)))
            if (p.tail2) put("tail2", listOf(kf(0f), kf(0.7f, rot = -20f)))
            if (p.wing) put("wing", listOf(kf(0f), kf(0.7f, rot = 22f)))
            put("legF", listOf(kf(0f), kf(0.7f, rot = 18f * p.legSwing)))
            put("legB", listOf(kf(0f), kf(0.7f, rot = -14f * p.legSwing)))
        })

        return mapOf(
            "idle" to idle, "walk" to walk, "attack" to attack,
            "skill" to skill, "hit" to hit, "death" to death
        )
    }
}
