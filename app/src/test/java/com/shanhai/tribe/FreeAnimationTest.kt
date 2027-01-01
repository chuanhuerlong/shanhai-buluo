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
                listOf("root", "body", "head", "tail", "legF", "legB")))
            val partBones = cr.parts.map { it.bone }.toSet()
            assertTrue("$beast parts", partBones.containsAll(listOf("body", "head", "tail")))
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
        // 九尾狐多尾骨 + 序列帧步进；应龙/朱雀/穷奇有翼；烛龙分段；玄武少动
        val fox = CreatureRigs.of(BeastType.NINE_TAIL_FOX)
        assertTrue(fox.rig.bone("tail2") != null)
        eps(12f, fox.steppedFps)
        for (b in listOf(BeastType.YINGLONG, BeastType.ZHUQUE, BeastType.QIONGQI)) {
            assertTrue("$b wing", CreatureRigs.of(b).rig.bone("wing") != null)
        }
        assertTrue(CreatureRigs.of(BeastType.ZHULONG).rig.bone("seg") != null)
        fun idleTailAmp(b: BeastType): Float {
            val cr = CreatureRigs.of(b)
            return cr.rig.clip("idle")!!.tracks.getValue("tail").maxOf { abs(it.rotDeg) }
        }
        assertTrue("xuanwu moves less than fox",
            idleTailAmp(BeastType.XUANWU) < idleTailAmp(BeastType.NINE_TAIL_FOX))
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
