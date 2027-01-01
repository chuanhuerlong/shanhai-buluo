package com.shanhai.tribe.ui.animation

import com.shanhai.tribe.core.model.BeastType
import kotlin.math.PI
import kotlin.math.sin

/**
 * 关节动画重做（真机反馈「蠕动的贴图」后）：离线部件拆分 + 真实关节旋转。
 *
 * 与上一版的根本区别：
 * - 部件图由 tools/segment_beast_parts.py 离线按解剖多边形拆分，每像素只归
 *   一个部件（互斥分区），不再用重叠矩形切片——旋转时无重影/残影；
 * - 每个部件绕其真实关节枢轴（髋/肩/颈/翼根/尾根/下颚铰链）旋转，
 *   M = T(pivot) R(θ) T(-pivot)；
 * - 禁止整图/躯干缩放挤压：全部关键帧 scale=1（单测断言），呼吸感只靠
 *   头/尾/翼的关节微动与躯干小幅平移；
 * - 逐只按属性适配：九尾狐 9 尾×2 段相位波浪、穷奇/应龙/朱雀双段翼扇动、
 *   饕餮下颚开合、玄武沉稳+蛇头颈、烛龙分段蛇行、四足对角步态交替迈步。
 * 部件 bbox/枢轴数据见 CreaturePartData（脚本生成），战斗逻辑/数值/存档不动。
 */

/** 部件绑定：[bone] 驱动，bbox 与枢轴为相对 512 精灵的比例坐标，[order] 越小越先画 */
data class PartSlice(
    val bone: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val order: Int,
    /** 关节枢轴（比例坐标，精灵左上原点） */
    val pivotX: Float,
    val pivotY: Float
) {
    init {
        require(left in 0f..1f && right in 0f..1f && left < right) { "bad slice x $left..$right" }
        require(top in 0f..1f && bottom in 0f..1f && top < bottom) { "bad slice y $top..$bottom" }
    }
}

/** 一只异兽的完整关节配置：骨架由部件枢轴自动生成，动作片段逐只参数化 */
class CreatureRig(
    val beast: BeastType,
    val rig: Rig,
    parts: List<PartSlice>
) {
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
    private val rigs: Map<BeastType, CreatureRig> =
        BeastType.entries.associateWith { build(it) }

    fun of(beast: BeastType): CreatureRig = rigs.getValue(beast)
    fun all(): Collection<CreatureRig> = rigs.values

    // ---- 逐只属性参数 ----

    private enum class AttackStyle { LUNGE, JAW, WING_SLAM, HEAD_STRIKE, STOMP, SNAKE_STRIKE }

    private data class Profile(
        val walkDur: Float = 0.62f,          // 步态周期秒
        val gaitAmp: Float = 20f,            // 腿摆幅（度，绕髋/肩）
        val bodyBob: Float = 0.012f,         // 躯干起伏（比例单位，仅平移）
        val headAmp: Float = 3f,             // 头部摆幅（度，绕颈）
        val tailAmp: Float = 9f,             // 尾根摆幅（度）
        val tailTipAmp: Float = 12f,         // 尾尖附加摆幅（度，相位滞后）
        val wingRootAmp: Float = 0f,         // 翼根扇幅（度，idle；walk/attack 放大）
        val wingTipAmp: Float = 0f,          // 翼尖附加扇幅（度，相位滞后）
        val flying: Boolean = false,
        val attack: AttackStyle = AttackStyle.LUNGE,
        val attackAmp: Float = 1f,
        val deathRot: Float = 62f,
        val idleDur: Float = 2.6f
    )

    private fun profile(beast: BeastType): Profile = when (beast) {
        // 九尾狐：灵巧，尾波浪为主角，步态轻快
        BeastType.NINE_TAIL_FOX -> Profile(
            walkDur = 0.52f, gaitAmp = 22f, headAmp = 4f,
            tailAmp = 13f, tailTipAmp = 17f, attackAmp = 1.15f, idleDur = 2.2f)
        // 穷奇：虎身双翼，翼扇有力，扑击
        BeastType.QIONGQI -> Profile(
            walkDur = 0.58f, gaitAmp = 20f, headAmp = 3f, tailAmp = 11f,
            wingRootAmp = 16f, wingTipAmp = 20f, attack = AttackStyle.WING_SLAM)
        // 饕餮：重装慢动，下颚开合是主角
        BeastType.TAOTIE -> Profile(
            walkDur = 0.85f, gaitAmp = 11f, bodyBob = 0.008f, headAmp = 2f,
            tailAmp = 6f, attack = AttackStyle.JAW, attackAmp = 1.2f, idleDur = 3.2f)
        // 白泽：祥瑞沉稳，头角微晃、尾带飘动
        BeastType.BAIZE -> Profile(
            walkDur = 0.68f, gaitAmp = 17f, headAmp = 3.5f, tailAmp = 8f,
            attack = AttackStyle.STOMP, idleDur = 3.0f)
        // 玄武：极沉稳，龟头+蛇头颈探动，四肢小幅
        BeastType.XUANWU -> Profile(
            walkDur = 1.05f, gaitAmp = 9f, bodyBob = 0.005f, headAmp = 2.5f,
            tailAmp = 0f, attack = AttackStyle.SNAKE_STRIKE, deathRot = 16f, idleDur = 3.6f)
        // 应龙：飞行，翼扇+长尾波浪+颈探
        BeastType.YINGLONG -> Profile(
            walkDur = 0.55f, gaitAmp = 10f, bodyBob = 0.026f, headAmp = 4f,
            tailAmp = 12f, tailTipAmp = 15f, wingRootAmp = 20f, wingTipAmp = 24f,
            flying = true, attack = AttackStyle.WING_SLAM)
        // 朱雀：飞行，翼+尾羽，腿弱
        BeastType.ZHUQUE -> Profile(
            walkDur = 0.5f, gaitAmp = 7f, bodyBob = 0.028f, headAmp = 4f,
            tailAmp = 11f, tailTipAmp = 14f, wingRootAmp = 22f, wingTipAmp = 26f,
            flying = true, attack = AttackStyle.WING_SLAM, idleDur = 2.3f)
        // 祸斗：火焰鬃尾，凶猛扑击
        BeastType.HUODAO -> Profile(
            walkDur = 0.54f, gaitAmp = 22f, headAmp = 4f, tailAmp = 12f,
            attackAmp = 1.2f, idleDur = 2.1f)
        // 烛龙：分段蛇行，头颈打击
        BeastType.ZHULONG -> Profile(
            walkDur = 0.72f, gaitAmp = 12f, headAmp = 5f, tailAmp = 10f,
            attack = AttackStyle.HEAD_STRIKE, idleDur = 2.8f)
        // 麒麟：圣兽，践踏攻击，尾流苏飘动
        BeastType.QILIN -> Profile(
            walkDur = 0.66f, gaitAmp = 18f, headAmp = 3.5f, tailAmp = 9f,
            attack = AttackStyle.STOMP, idleDur = 2.9f)
    }

    // ---- 骨架生成：枢轴即骨骼位置，父子按解剖层级 ----

    /** 父骨骼：翼尖挂翼根、尾尖挂尾根、下颚挂头、烛龙后段挂中段，其余挂躯干 */
    private fun parentOf(bone: String): String = when {
        bone == "body" -> "root"
        bone == "wingTip" -> "wing"
        bone == "jaw" -> "head"
        bone.startsWith("tailTip") -> "tail" + bone.removePrefix("tailTip")
        else -> "body"
    }

    private fun build(beast: BeastType): CreatureRig {
        val parts = CreaturePartData.parts.getValue(beast)
        val pivot = parts.associate { it.bone to (it.pivotX to it.pivotY) }
        val bones = mutableListOf(Bone("root"))
        // 父在子前：先 body，再一级部件，最后二级部件（wingTip/tailTip/jaw）
        val ordered = parts.sortedBy { if (parentOf(it.bone) == "body" || it.bone == "body") 0 else 1 }
        for (p in ordered) {
            val parent = parentOf(p.bone)
            val (px, py) = pivot.getValue(p.bone)
            val (qx, qy) = if (parent == "root") (0.5f to 1f) else pivot.getValue(parent)
            // 骨骼坐标系：原点脚底中心，x 右 y 下，比例单位（与 RigDraw 一致）
            bones += Bone(p.bone, parent, px - qx, py - qy)
        }
        return CreatureRig(beast, Rig(bones, clips(beast, parts.map { it.bone }.toSet())), parts)
    }

    // ---- 动作片段 ----

    private fun kf(t: Float, dx: Float = 0f, dy: Float = 0f, rot: Float = 0f) =
        Keyframe(t, dx, dy, rot, scale = 1f) // 禁止缩放挤压：scale 恒为 1

    /** 正弦轨道：duration 内 cycles 周期，phase 为周期相位 0..1（只旋转/平移） */
    private fun sine(
        duration: Float, cycles: Float,
        dxAmp: Float = 0f, dyAmp: Float = 0f, rotAmp: Float = 0f, phase: Float = 0f
    ): List<Keyframe> {
        val steps = 12
        return (0..steps).map { i ->
            val f = i.toFloat() / steps
            val s = sin(((f * cycles + phase) * 2.0 * PI).toFloat())
            kf(duration * f, dx = dxAmp * s, dy = dyAmp * s, rot = rotAmp * s)
        }
    }

    private fun clips(beast: BeastType, boneNames: Set<String>): Map<String, Clip> {
        val p = profile(beast)
        val tails = boneNames.filter { it.startsWith("tail") && !it.startsWith("tailTip") }
            .sortedBy { it.removePrefix("tail").toIntOrNull() ?: 0 }
        val tailTips = boneNames.filter { it.startsWith("tailTip") }
            .sortedBy { it.removePrefix("tailTip").toIntOrNull() ?: 0 }
        val hasWing = "wing" in boneNames
        val legs = listOf("legFR", "legHL", "legFL", "legHR").filter { it in boneNames }

        // idle：呼吸只靠关节微动——头微晃、尾波浪（逐尾相位差）、翼慢扇、躯干微平移
        val idle = Clip(p.idleDur, loop = true, tracks = buildMap {
            put("body", sine(p.idleDur, 1f, dyAmp = p.bodyBob * 0.45f))
            put("head", sine(p.idleDur, 1f, rotAmp = p.headAmp, phase = 0.2f))
            tails.forEachIndexed { i, b ->
                put(b, sine(p.idleDur, 1f, rotAmp = p.tailAmp, phase = i * 0.09f))
            }
            tailTips.forEachIndexed { i, b ->
                put(b, sine(p.idleDur, 1f, rotAmp = p.tailTipAmp, phase = i * 0.09f + 0.14f))
            }
            if (hasWing) {
                put("wing", sine(p.idleDur, 1f, rotAmp = p.wingRootAmp * 0.55f, phase = 0.1f))
                if ("wingTip" in boneNames)
                    put("wingTip", sine(p.idleDur, 1f, rotAmp = p.wingTipAmp * 0.55f, phase = 0.24f))
                if ("wingFar" in boneNames)
                    put("wingFar", sine(p.idleDur, 1f, rotAmp = p.wingRootAmp * 0.45f, phase = 0.16f))
            }
            if ("jaw" in boneNames) put("jaw", sine(p.idleDur, 1f, rotAmp = 4f, phase = 0.3f))
            if ("snake" in boneNames) put("snake", sine(p.idleDur, 1f, rotAmp = 7f, dxAmp = 0.008f, phase = 0.35f))
            if ("seg" in boneNames) put("seg", sine(p.idleDur, 1f, rotAmp = 2.5f, phase = 0.4f))
        })

        // walk：四足对角步态（右前+左后 / 左前+右后 交替），飞行兽翼扇为主、腿收拢微摆
        val wd = p.walkDur
        val walk = Clip(wd, loop = true, tracks = buildMap {
            put("body", sine(wd, 2f, dyAmp = p.bodyBob, rotAmp = if (p.flying) 1.5f else 1f))
            put("head", sine(wd, 2f, rotAmp = p.headAmp * 0.8f, dyAmp = 0.006f, phase = 0.15f))
            legs.forEach { b ->
                val phase = if (b == "legFR" || b == "legHL") 0f else 0.5f
                // 绕髋/肩摆动 + 抬腿（dy 相位错开，摆向前时抬起）
                put(b, (0..12).map { i ->
                    val f = i / 12f
                    val a = (f + phase) * 2.0 * PI
                    kf(wd * f, rot = (p.gaitAmp * sin(a)).toFloat(),
                        dy = (-0.014f * maxOf(0.0, kotlin.math.cos(a))).toFloat())
                })
            }
            tails.forEachIndexed { i, b ->
                // 行走时尾拖后：恒定后偏 + 波浪
                put(b, sine(wd, 1f, rotAmp = p.tailAmp * 0.8f, phase = i * 0.09f + 0.2f)
                    .map { it.copy(rotDeg = it.rotDeg - 5f) })
            }
            tailTips.forEachIndexed { i, b ->
                put(b, sine(wd, 1f, rotAmp = p.tailTipAmp * 0.85f, phase = i * 0.09f + 0.34f)
                    .map { it.copy(rotDeg = it.rotDeg - 7f) })
            }
            if (hasWing) {
                val rootAmp = if (p.flying) p.wingRootAmp * 1.5f else p.wingRootAmp * 0.7f
                val tipAmp = if (p.flying) p.wingTipAmp * 1.4f else p.wingTipAmp * 0.7f
                put("wing", sine(wd, 1f, rotAmp = rootAmp, phase = 0.05f))
                if ("wingTip" in boneNames) put("wingTip", sine(wd, 1f, rotAmp = tipAmp, phase = 0.19f))
                if ("wingFar" in boneNames) put("wingFar", sine(wd, 1f, rotAmp = rootAmp * 0.85f, phase = 0.11f))
            }
            if ("jaw" in boneNames) put("jaw", sine(wd, 2f, rotAmp = 3f))
            if ("snake" in boneNames) put("snake", sine(wd, 1f, rotAmp = 8f, dxAmp = 0.01f, phase = 0.3f))
            if ("seg" in boneNames) put("seg", sine(wd, 1f, rotAmp = 4.5f, phase = 0.25f))
        })

        // attack：蓄力→打击→回位，逐只风格；skill 为幅度增强版
        val attack = attackClip(p, boneNames, tails, tailTips, amp = 1f, dur = 0.55f)
        val skill = attackClip(p, boneNames, tails, tailTips, amp = 1.55f, dur = 0.8f)

        val hit = Clip(0.3f, loop = false, tracks = buildMap {
            put("body", listOf(kf(0f), kf(0.07f, dx = -0.045f, rot = 5f), kf(0.3f)))
            put("head", listOf(kf(0f), kf(0.07f, rot = 11f), kf(0.3f)))
            tails.forEach { b -> put(b, listOf(kf(0f), kf(0.07f, rot = -13f), kf(0.3f))) }
            tailTips.forEach { b -> put(b, listOf(kf(0f), kf(0.1f, rot = -16f), kf(0.3f))) }
            if (hasWing) {
                put("wing", listOf(kf(0f), kf(0.07f, rot = 15f), kf(0.3f)))
                if ("wingTip" in boneNames) put("wingTip", listOf(kf(0f), kf(0.1f, rot = 18f), kf(0.3f)))
            }
            if ("jaw" in boneNames) put("jaw", listOf(kf(0f), kf(0.07f, rot = 10f), kf(0.3f)))
            if ("snake" in boneNames) put("snake", listOf(kf(0f), kf(0.07f, dx = -0.03f, rot = 12f), kf(0.3f)))
        })

        val death = Clip(0.7f, loop = false, tracks = buildMap {
            put("root", listOf(
                kf(0f), kf(0.45f, dy = 0.012f, rot = p.deathRot * 0.85f),
                kf(0.7f, dy = 0.028f, rot = p.deathRot)))
            put("head", listOf(kf(0f), kf(0.7f, rot = 16f)))
            tails.forEach { b -> put(b, listOf(kf(0f), kf(0.7f, rot = -18f))) }
            tailTips.forEach { b -> put(b, listOf(kf(0f), kf(0.7f, rot = -24f))) }
            if (hasWing) {
                put("wing", listOf(kf(0f), kf(0.7f, rot = 24f)))
                if ("wingTip" in boneNames) put("wingTip", listOf(kf(0f), kf(0.7f, rot = 30f)))
            }
            if ("jaw" in boneNames) put("jaw", listOf(kf(0f), kf(0.7f, rot = 14f)))
            if ("snake" in boneNames) put("snake", listOf(kf(0f), kf(0.7f, rot = 26f, dy = 0.03f)))
            legs.forEachIndexed { i, b ->
                put(b, listOf(kf(0f), kf(0.7f, rot = if (i % 2 == 0) 20f else -16f)))
            }
        })

        return mapOf(
            "idle" to idle, "walk" to walk, "attack" to attack,
            "skill" to skill, "hit" to hit, "death" to death
        )
    }

    private fun attackClip(
        p: Profile, boneNames: Set<String>,
        tails: List<String>, tailTips: List<String>,
        amp: Float, dur: Float
    ): Clip {
        val a = p.attackAmp * amp
        val t1 = dur * 0.33f; val t2 = dur * 0.58f // 蓄力峰 / 打击峰
        fun strike(windRot: Float, hitRot: Float, windDx: Float = 0f, hitDx: Float = 0f, delay: Float = 0f) =
            listOf(
                kf(0f),
                kf(t1 + delay, dx = windDx * a, rot = windRot * a),
                kf(t2 + delay, dx = hitDx * a, rot = hitRot * a),
                kf(dur)
            )
        return Clip(dur, loop = false, tracks = buildMap {
            when (p.attack) {
                AttackStyle.LUNGE -> {
                    put("body", strike(4f, -6f, windDx = -0.035f, hitDx = 0.09f))
                    put("head", strike(7f, -12f, windDx = -0.02f, hitDx = 0.06f))
                    if ("legFR" in boneNames) put("legFR", strike(14f, -26f))
                    if ("legFL" in boneNames) put("legFL", strike(8f, -16f, delay = dur * 0.05f))
                }
                AttackStyle.JAW -> {
                    // 饕餮：先张颚蓄力，打击瞬间合颚咬合+头前探
                    put("body", strike(3f, -4f, windDx = -0.02f, hitDx = 0.055f))
                    put("head", strike(5f, -8f, windDx = -0.015f, hitDx = 0.045f))
                    if ("jaw" in boneNames) put("jaw", strike(14f, -6f))
                }
                AttackStyle.WING_SLAM -> {
                    put("body", strike(4f, -7f, windDx = -0.03f, hitDx = 0.07f))
                    put("head", strike(6f, -11f, hitDx = 0.05f))
                    put("wing", strike(26f, -30f))
                    if ("wingTip" in boneNames) put("wingTip", strike(20f, -26f, delay = dur * 0.06f))
                    if ("wingFar" in boneNames) put("wingFar", strike(22f, -24f, delay = dur * 0.04f))
                }
                AttackStyle.HEAD_STRIKE -> {
                    // 烛龙：头颈后仰蓄力→闪电前探，分段依次跟随
                    put("body", strike(3f, -5f, hitDx = 0.05f))
                    put("head", strike(13f, -15f, windDx = -0.045f, hitDx = 0.11f))
                    if ("seg" in boneNames) put("seg", strike(6f, -8f, delay = dur * 0.05f))
                }
                AttackStyle.STOMP -> {
                    // 白泽/麒麟：前腿高抬践踏，头角下压
                    put("body", strike(-3f, 4f, hitDx = 0.04f))
                    put("head", strike(-7f, 9f, hitDx = 0.04f))
                    if ("legFR" in boneNames) put("legFR", strike(-38f, 16f))
                    if ("legFL" in boneNames) put("legFL", strike(-30f, 12f, delay = dur * 0.05f))
                }
                AttackStyle.SNAKE_STRIKE -> {
                    // 玄武：蛇头颈闪电探出，龟身稳住
                    put("body", strike(1.5f, -2f, hitDx = 0.025f))
                    put("head", strike(4f, -6f, hitDx = 0.03f))
                    if ("snake" in boneNames)
                        put("snake", strike(11f, -13f, windDx = -0.04f, hitDx = 0.13f))
                }
            }
            // 尾部统一：蓄力收紧（向内卷）、打击展开甩出，逐尾延迟形成波浪
            tails.forEachIndexed { i, b ->
                put(b, strike(-11f, 15f, delay = dur * 0.03f * i))
            }
            tailTips.forEachIndexed { i, b ->
                put(b, strike(-15f, 20f, delay = dur * 0.03f * i + dur * 0.05f))
            }
            if ("legHR" in boneNames && p.attack != AttackStyle.STOMP)
                put("legHR", strike(-8f, 10f))
            if ("legHL" in boneNames && p.attack != AttackStyle.STOMP)
                put("legHL", strike(-6f, 8f, delay = dur * 0.04f))
        })
    }
}
