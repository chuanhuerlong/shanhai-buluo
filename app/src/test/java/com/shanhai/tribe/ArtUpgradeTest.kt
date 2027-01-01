package com.shanhai.tribe

import com.shanhai.tribe.core.engine.BattleEngine
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.ui.animation.AnimationStateMapper
import com.shanhai.tribe.ui.animation.BuildingAnimation
import com.shanhai.tribe.ui.animation.BuildingAnimState
import com.shanhai.tribe.ui.animation.CreatureAnimationState
import com.shanhai.tribe.ui.animation.CreatureArtConfigs
import com.shanhai.tribe.ui.animation.CreaturePoseSolver
import com.shanhai.tribe.ui.animation.CreatureRendererKind
import com.shanhai.tribe.ui.animation.ParticleSystem
import com.shanhai.tribe.ui.animation.RenderDepth
import com.shanhai.tribe.ui.animation.ScreenShake
import com.shanhai.tribe.ui.animation.SpriteAnimationPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** 美术升级 S1-S7 纯逻辑单测：状态映射/优先级/姿态/粒子/深度/建筑状态 */
class ArtUpgradeTest {

    @Test fun battleStateMapping() {
        assertEquals(CreatureAnimationState.MOVE,
            AnimationStateMapper.fromBattle(BattleEngine.UnitState.March, false, 0f))
        assertEquals(CreatureAnimationState.ATTACK,
            AnimationStateMapper.fromBattle(BattleEngine.UnitState.Windup, false, 0f))
        assertEquals(CreatureAnimationState.IDLE,
            AnimationStateMapper.fromBattle(BattleEngine.UnitState.Engage, false, 0f))
        // 受击打断攻击，死亡锁定最高
        assertEquals(CreatureAnimationState.HIT,
            AnimationStateMapper.fromBattle(BattleEngine.UnitState.Hit, false, 0.9f))
        assertEquals(CreatureAnimationState.DEATH,
            AnimationStateMapper.fromBattle(BattleEngine.UnitState.March, true, 0.9f))
    }

    @Test fun priorityResolve() {
        assertEquals(CreatureAnimationState.DEATH, AnimationStateMapper.resolve(
            listOf(CreatureAnimationState.MOVE, CreatureAnimationState.DEATH, CreatureAnimationState.HIT)))
        assertEquals(CreatureAnimationState.ATTACK, AnimationStateMapper.resolve(
            listOf(CreatureAnimationState.IDLE, CreatureAnimationState.ATTACK, CreatureAnimationState.MOVE)))
        assertEquals(CreatureAnimationState.IDLE, AnimationStateMapper.resolve(emptyList()))
        assertTrue(AnimationStateMapper.isLooping(CreatureAnimationState.IDLE))
        assertTrue(!AnimationStateMapper.isLooping(CreatureAnimationState.DEATH))
    }

    @Test fun defenseMapping() {
        assertEquals(CreatureAnimationState.MOVE,
            AnimationStateMapper.fromDefense(false, 0f, moving = true, attacking = false))
        assertEquals(CreatureAnimationState.HIT,
            AnimationStateMapper.fromDefense(false, 0.9f, moving = true, attacking = true))
        assertEquals(CreatureAnimationState.DEATH,
            AnimationStateMapper.fromDefense(true, 0.9f, moving = true, attacking = true))
    }

    @Test fun poseSolver() {
        val idle = CreaturePoseSolver.solve(CreatureAnimationState.IDLE, 1f, 1f)
        assertEquals(0f, idle.bobAmp); assertTrue(idle.breathAmp > 0f)
        val move = CreaturePoseSolver.solve(CreatureAnimationState.MOVE, 1f, 1f)
        assertTrue(move.bobAmp > 0f)
        val windup = CreaturePoseSolver.solve(CreatureAnimationState.ATTACK, 0f, 0f, attackPhase = 0.2f)
        assertTrue(windup.leanDeg > 0f && windup.lunge == 0f)
        val strike = CreaturePoseSolver.solve(CreatureAnimationState.ATTACK, 0f, 0f, attackPhase = 0.5f)
        assertTrue(strike.lunge > 0f)
        val death = CreaturePoseSolver.solve(CreatureAnimationState.DEATH, 0f, 0.6f)
        assertEquals(0f, death.alpha, 0.001f); assertTrue(death.squashY < 1f)
    }

    @Test fun artConfigsCoverAllBeasts() {
        assertEquals(BeastType.entries.size, CreatureArtConfigs.all().size)
        // S9-S13 免费路线：全部自研骨骼切片，动画名齐全
        for (cfg in CreatureArtConfigs.all()) {
            assertEquals(CreatureRendererKind.SKELETON, cfg.renderer)
            assertEquals(CreatureAnimationState.entries.size, cfg.animations.size)
        }
    }

    @Test fun particleLifecycleAndCap() {
        val ps = ParticleSystem(maxParticles = 50)
        ps.burst(0f, 0f, 200, androidx.compose.ui.graphics.Color.Red, random = Random(1))
        assertTrue(ps.active.size <= 50)
        ps.update(10f)
        assertEquals(0, ps.active.size)
        ps.burst(0f, 0f, 10, androidx.compose.ui.graphics.Color.Red, random = Random(2))
        assertEquals(10, ps.active.size)
        ps.clear(); assertEquals(0, ps.active.size)
    }

    @Test fun spriteFramesAndShake() {
        assertEquals(0, SpriteAnimationPlayer.frameIndex(0f, 8, 12f, loop = false))
        assertEquals(7, SpriteAnimationPlayer.frameIndex(10f, 8, 12f, loop = false))
        assertEquals(0, SpriteAnimationPlayer.frameIndex(8f / 12f, 8, 12f, loop = true))
        assertTrue(SpriteAnimationPlayer.isFinished(1f, 8, 12f))
        assertEquals(0f, ScreenShake.offset(5f, 10f).x, 0.001f)
        assertTrue(ScreenShake.offset(0.01f, 10f).getDistance() > 0f)
    }

    @Test fun depthAndBuildingStates() {
        val sorted = listOf(
            RenderDepth(1, 10f, 2), RenderDepth(1, 10f, 1), RenderDepth(0, 99f, 9), RenderDepth(1, 5f, 7)
        ).sorted()
        assertEquals(listOf(9, 7, 1, 2), sorted.map { it.stableId })
        assertEquals(BuildingAnimState.NORMAL, BuildingAnimation.damageState(1f, false))
        assertEquals(BuildingAnimState.DAMAGED_1, BuildingAnimation.damageState(0.5f, false))
        assertEquals(BuildingAnimState.DAMAGED_2, BuildingAnimation.damageState(0.2f, false))
        assertEquals(BuildingAnimState.DESTROYED, BuildingAnimation.damageState(0.9f, true))
        assertTrue(BuildingAnimation.smokeIntensity(BuildingAnimState.DAMAGED_2) >
            BuildingAnimation.smokeIntensity(BuildingAnimState.DAMAGED_1))
    }
}
