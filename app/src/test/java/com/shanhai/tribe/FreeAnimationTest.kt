package com.shanhai.tribe

import com.shanhai.tribe.core.engine.BattleEngine
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.ui.animation.AnimationStateMapper
import com.shanhai.tribe.ui.animation.Bone
import com.shanhai.tribe.ui.animation.BonePose
import com.shanhai.tribe.ui.animation.BoneSolver
import com.shanhai.tribe.ui.animation.Clip
import com.shanhai.tribe.ui.animation.CreatureAnimationState
import com.shanhai.tribe.ui.animation.CreatureRigs
import com.shanhai.tribe.ui.animation.FrameSequencePlayer
import com.shanhai.tribe.ui.animation.Keyframe
import com.shanhai.tribe.ui.animation.Rig
import com.shanhai.tribe.ui.animation.SpriteAnimationPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs

/** 美术升级 S9-S13 免费动画单测：骨骼求解/插值/循环/混合/配置齐全/序列帧对照 */
class FreeAnimationTest {

    private fun eps(expected: Float, actual: Float, tol: Float = 0.001f) =
        assertTrue("expected $expected got $actual", abs(expected - actual) <= tol)

    @Test fun hierarchyComposition() {
        // root(0,0) → body(0,-0.5) → head(+0.3,-0.2)：静息世界 = 逐级相加
        val rig = Rig(
            listOf(
                Bone("root"),
                Bone("body", "root", 0f, -0.5f),
                Bone("head", "body", 0.3f, -0.2f)
            ),
            emptyMap()
        )
        val rest = rig.restWorld
        eps(0.3f, rest.getValue("head").x); eps(-0.7f, rest.getValue("head").y)

        // body 旋转 90°（顺时针，y 向下）：head 局部 (+0.3,-0.2) → 世界偏移 (+0.2,+0.3)
        val posed = BoneSolver.solveWorld(rig, mapOf("body" to BonePose(rotDeg = 90f)))
        eps(0.2f, posed.getValue("head").x)
        eps(-0.5f + 0.3f, posed.getValue("head").y)
        eps(90f, posed.getValue("head").rotDeg)

        // body 缩放 2：head 偏移翻倍，缩放复合
        val scaled = BoneSolver.solveWorld(rig, mapOf("body" to BonePose(scale = 2f)))
        eps(0.6f, scaled.getValue("head").x)
        eps(-0.5f - 0.4f, scaled.getValue("head").y)
        eps(2f, scaled.getValue("head").scale)
    }

    @Test fun rigValidation() {
        try {
            Rig(listOf(Bone("a", "missing")), emptyMap()); fail("missing parent should throw")
        } catch (e: IllegalArgumentException) { /* ok */ }
        try {
            Rig(listOf(Bone("a", "b"), Bone("b", "a")), emptyMap()); fail("cycle should throw")
        } catch (e: IllegalArgumentException) { /* ok */ }
        try {
            Rig(listOf(Bone("a"), Bone("a")), emptyMap()); fail("duplicate should throw")
        } catch (e: IllegalArgumentException) { /* ok */ }
        // 子在父前声明也能拓扑排序
        val rig = Rig(listOf(Bone("head", "body", 0.1f, 0f), Bone("body")), emptyMap())
        assertEquals(listOf("body", "head"), rig.orderedBones.map { it.name })
    }

    @Test fun keyframeInterpolationAndClamp() {
        val clip = Clip(1f, loop = false, tracks = mapOf(
            "body" to listOf(Keyframe(0f, dx = 0f), Keyframe(1f, dx = 0.2f, rotDeg = 10f))
        ))
        val rig = Rig(listOf(Bone("body")), mapOf("c" to clip))
        eps(0f, BoneSolver.sampleLocal(rig, clip, 0f).getValue("body").dx)
        // 段中点 smoothstep(0.5)=0.5
        val mid = BoneSolver.sampleLocal(rig, clip, 0.5f).getValue("body")
        eps(0.1f, mid.dx); eps(5f, mid.rotDeg)
        // 非循环钳制：超时停末帧，负时间停首帧
        eps(0.2f, BoneSolver.sampleLocal(rig, clip, 5f).getValue("body").dx)
        eps(0f, BoneSolver.sampleLocal(rig, clip, -1f).getValue("body").dx)
        eps(1f, BoneSolver.clipTime(clip, 5f))
    }

    @Test fun loopWrapAndSeamless() {
        val clip = Clip(2f, loop = true, tracks = mapOf(
            "body" to listOf(Keyframe(0f, rotDeg = 0f), Keyframe(1f, rotDeg = 20f))
        ))
        val rig = Rig(listOf(Bone("body")), mapOf("c" to clip))
        eps(0.5f, BoneSolver.clipTime(clip, 4.5f))
        // t=1.5 在末帧(1s,20°)与首帧跨界(2s,0°)正中 → 10°
        eps(10f, BoneSolver.sampleLocal(rig, clip, 1.5f).getValue("body").rotDeg)
        // 循环等价：t 与 t+duration 采样一致
        eps(
            BoneSolver.sampleLocal(rig, clip, 0.3f).getValue("body").rotDeg,
            BoneSolver.sampleLocal(rig, clip, 6.3f).getValue("body").rotDeg
        )
    }

    @Test fun crossfadeBlend() {
        val rig = Rig(listOf(Bone("body")), emptyMap())
        val idle = Clip(2f, loop = true, tracks = mapOf("body" to listOf(Keyframe(0f, dx = 0f))))
        val attack = Clip(0.5f, loop = false, tracks = mapOf("body" to listOf(Keyframe(0f, dx = 0.2f))))
        eps(0f, BoneSolver.sampleBlendedWorld(rig, idle, 0f, attack, 0f, 0f).getValue("body").x)
        eps(0.2f, BoneSolver.sampleBlendedWorld(rig, idle, 0f, attack, 0f, 1f).getValue("body").x)
        eps(0.1f, BoneSolver.sampleBlendedWorld(rig, idle, 0f, attack, 0f, 0.5f).getValue("body").x)
        // 权重钳制
        eps(0.2f, BoneSolver.sampleBlendedWorld(rig, idle, 0f, attack, 0f, 2f).getValue("body").x)
    }

    @Test fun allBeastsHaveRigsAndFiveClips() {
        assertEquals(BeastType.entries.size, CreatureRigs.all().size)
        val required = listOf("idle", "walk", "attack", "hit", "death")
        for (beast in BeastType.entries) {
            val cr = CreatureRigs.of(beast)
            for (name in required + "skill") {
                assertTrue("$beast missing clip $name", cr.rig.clip(name) != null)
            }
            assertTrue("$beast idle loops", cr.rig.clip("idle")!!.loop)
            assertTrue("$beast walk loops", cr.rig.clip("walk")!!.loop)
            assertFalse("$beast attack no loop", cr.rig.clip("attack")!!.loop)
            assertFalse("$beast death no loop", cr.rig.clip("death")!!.loop)
            // 骨骼齐全：root/body/head/tail/双腿；部件绑定合法且覆盖头/身/尾
            val boneNames = cr.rig.bones.map { it.name }.toSet()
            assertTrue("$beast bones", boneNames.containsAll(
                listOf("root", "body", "head", "legFR", "legFL")))
            val partBones = cr.parts.map { it.bone }.toSet()
            assertTrue("$beast parts", partBones.containsAll(listOf("body", "head")))
            // 每个状态都能取到片段（skill 复用增强版 attack）
            for (state in CreatureAnimationState.entries) {
                assertTrue("$beast clipFor $state", cr.clipFor(state).duration > 0f)
            }
            // 任意时刻采样不崩、世界变换有限
            for (state in CreatureAnimationState.entries) {
                val world = BoneSolver.sampleWorld(cr.rig, cr.clipFor(state), 0.37f)
                assertEquals(cr.rig.bones.size, world.size)
                for ((_, wt) in world) {
                    assertTrue(wt.x.isFinite() && wt.y.isFinite() && wt.scale > 0f)
                }
            }
        }
    }

    @Test fun beastSpecificRigFeatures() {
        // 九尾狐 9 尾 × 2 段独立骨骼；应龙/朱雀/穷奇双段翼；烛龙分段；饕餮下颚；玄武蛇头颈
        val fox = CreatureRigs.of(BeastType.NINE_TAIL_FOX)
        for (i in 1..9) {
            assertTrue("fox tail$i", fox.rig.bone("tail$i") != null)
            assertTrue("fox tailTip$i", fox.rig.bone("tailTip$i") != null)
            assertEquals("tail$i", fox.rig.bone("tailTip$i")!!.parent)
        }
        for (b in listOf(BeastType.YINGLONG, BeastType.ZHUQUE, BeastType.QIONGQI)) {
            val cr = CreatureRigs.of(b)
            assertTrue("$b wing", cr.rig.bone("wing") != null)
            assertTrue("$b wingTip", cr.rig.bone("wingTip") != null)
            assertEquals("wing", cr.rig.bone("wingTip")!!.parent)
        }
        assertTrue(CreatureRigs.of(BeastType.ZHULONG).rig.bone("seg") != null)
        assertTrue(CreatureRigs.of(BeastType.TAOTIE).rig.bone("jaw") != null)
        assertEquals("head", CreatureRigs.of(BeastType.TAOTIE).rig.bone("jaw")!!.parent)
        assertTrue(CreatureRigs.of(BeastType.XUANWU).rig.bone("snake") != null)
        // 玄武 idle 头摆幅小于九尾狐（沉稳）
        fun idleHeadAmp(b: BeastType): Float {
            val cr = CreatureRigs.of(b)
            return cr.rig.clip("idle")!!.tracks.getValue("head").maxOf { abs(it.rotDeg) }
        }
        assertTrue("xuanwu steadier than fox",
            idleHeadAmp(BeastType.XUANWU) < idleHeadAmp(BeastType.NINE_TAIL_FOX))
        // skill 是 attack 增强：时长更长、身体前冲更大
        val cr = CreatureRigs.of(BeastType.QILIN)
        fun maxBodyDx(name: String) =
            cr.rig.clip(name)!!.tracks.getValue("body").maxOf { it.dx }
        assertTrue(cr.rig.clip("skill")!!.duration > cr.rig.clip("attack")!!.duration)
        assertTrue(maxBodyDx("skill") > maxBodyDx("attack"))
        // 死亡片段 root 明显翻倒（玄武除外只下沉小角度）
        fun deathRot(b: BeastType) = CreatureRigs.of(b).rig.clip("death")!!
            .tracks.getValue("root").maxOf { it.rotDeg }
        assertTrue(deathRot(BeastType.QILIN) > 50f)
        assertTrue(deathRot(BeastType.XUANWU) < deathRot(BeastType.QILIN))
    }

    @Test fun jointAnimationAcceptance() {
        // 禁止整图/躯干缩放挤压：全部异兽全部片段关键帧 scale 恒为 1
        for (beast in BeastType.entries) {
            val cr = CreatureRigs.of(beast)
            for ((clipName, clip) in cr.rig.clips) {
                for ((bone, keys) in clip.tracks) {
                    for (k in keys) {
                        assertEquals("$beast $clipName $bone scale", 1f, k.scale, 0.0001f)
                    }
                }
            }
            // 部件枢轴在精灵范围内、部件骨骼唯一、四肢齐全（朱雀双腿）
            assertEquals("$beast part bones unique",
                cr.parts.size, cr.parts.map { it.bone }.toSet().size)
            for (part in cr.parts) {
                assertTrue("$beast ${part.bone} pivot x", part.pivotX in 0f..1f)
                assertTrue("$beast ${part.bone} pivot y", part.pivotY in 0f..1f)
            }
            val bones = cr.rig.bones.map { it.name }.toSet()
            assertTrue("$beast front legs", bones.containsAll(listOf("legFR", "legFL")))
            if (beast != BeastType.ZHUQUE) {
                assertTrue("$beast hind legs", bones.containsAll(listOf("legHR", "legHL")))
            }
        }
        // 九尾独立不同步：idle 某时刻 9 条尾转角互不相同（相位差波浪）
        val fox = CreatureRigs.of(BeastType.NINE_TAIL_FOX)
        val idle = fox.rig.clip("idle")!!
        val tailRots = (1..9).map {
            BoneSolver.sampleLocal(fox.rig, idle, 0.4f).getValue("tail$it").rotDeg
        }
        assertTrue("fox tails phase spread",
            tailRots.max() - tailRots.min() > 8f)
        assertEquals(9, tailRots.map { (it * 10).toInt() }.toSet().size)
        // 穷奇翼独立扇动：walk 中翼根/翼尖转角随时间变化且翼尖相位滞后
        val qq = CreatureRigs.of(BeastType.QIONGQI)
        val walk = qq.rig.clip("walk")!!
        val wingAt = { t: Float -> BoneSolver.sampleLocal(qq.rig, walk, t).getValue("wing").rotDeg }
        val tipAt = { t: Float -> BoneSolver.sampleLocal(qq.rig, walk, t).getValue("wingTip").rotDeg }
        assertTrue("wing flaps", abs(wingAt(0.1f) - wingAt(0.35f)) > 10f)
        assertTrue("wingTip follows with lag", abs(tipAt(0f) - wingAt(0f)) > 2f)
        // 四肢对角步态：右前与左前反相（某时刻转角异号）
        val qilin = CreatureRigs.of(BeastType.QILIN)
        val qwalk = qilin.rig.clip("walk")!!
        val pose = BoneSolver.sampleLocal(qilin.rig, qwalk, qwalk.duration * 0.25f)
        val fr = pose.getValue("legFR").rotDeg
        val fl = pose.getValue("legFL").rotDeg
        val hl = pose.getValue("legHL").rotDeg
        assertTrue("diagonal gait FR vs FL opposite", fr * fl < 0f)
        assertTrue("diagonal gait FR with HL", fr * hl > 0f)
        // 饕餮攻击下颚先张后合：蓄力转角为正（张）、打击转角为负（合）
        val tt = CreatureRigs.of(BeastType.TAOTIE)
        val atk = tt.rig.clip("attack")!!
        val jawWind = BoneSolver.sampleLocal(tt.rig, atk, atk.duration * 0.33f).getValue("jaw").rotDeg
        val jawHit = BoneSolver.sampleLocal(tt.rig, atk, atk.duration * 0.58f).getValue("jaw").rotDeg
        assertTrue("jaw opens then snaps", jawWind > 8f && jawHit < 0f)
    }

    @Test fun stateMappingUnchanged() {
        // S9-S13 不动状态映射口径（与 ArtUpgradeTest 同断言，防回归）
        assertEquals(CreatureAnimationState.MOVE,
            AnimationStateMapper.fromBattle(BattleEngine.UnitState.March, false, 0f))
        assertEquals(CreatureAnimationState.ATTACK,
            AnimationStateMapper.fromBattle(BattleEngine.UnitState.Hit, false, 0f))
        assertEquals(CreatureAnimationState.DEATH,
            AnimationStateMapper.fromDefense(true, 0f, moving = true, attacking = true))
        assertTrue(AnimationStateMapper.isLooping(CreatureAnimationState.MOVE))
        assertFalse(AnimationStateMapper.isLooping(CreatureAnimationState.ATTACK))
    }

    @Test fun frameSequencePlayerLogic() {
        var completed = 0
        val player = FrameSequencePlayer(frameCount = 8, fps = 12f, loop = false) { completed++ }
        assertEquals(0, player.frame)
        assertEquals(3, player.update(0.25f)) // 0.25*12=3
        assertFalse(player.finished)
        assertEquals(7, player.update(1f)) // 播完停末帧
        assertTrue(player.finished)
        assertEquals(1, completed)
        player.update(1f) // 完成后不再重复回调
        assertEquals(1, completed)
        player.reset()
        assertEquals(0, player.frame); assertFalse(player.finished)

        val looping = FrameSequencePlayer(frameCount = 8, fps = 12f, loop = true)
        assertEquals(0, looping.update(8f / 12f)) // 整周期回 0
        assertFalse(looping.finished)

        // 与既有 SpriteAnimationPlayer 纯函数口径一致（对照）
        for (t in listOf(0f, 0.1f, 0.5f, 0.66f, 2f)) {
            assertEquals(
                SpriteAnimationPlayer.frameIndex(t, 8, 12f, loop = true),
                FrameSequencePlayer.frameAt(t, 8, 12f, loop = true))
            assertEquals(
                SpriteAnimationPlayer.frameIndex(t, 8, 12f, loop = false),
                FrameSequencePlayer.frameAt(t, 8, 12f, loop = false))
        }
        // 步进量化：帧内任意时刻都落到帧起始
        eps(0.25f, FrameSequencePlayer.steppedTime(0.29f, 12f))
        eps(0.29f, FrameSequencePlayer.steppedTime(0.29f, 0f))
    }
}
