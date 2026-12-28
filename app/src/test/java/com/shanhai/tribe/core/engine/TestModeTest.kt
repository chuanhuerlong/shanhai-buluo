package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.config.TestMode
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 测试版无限资源：零余额下所有扣费路径恒过且不扣费；正式版（enabled=false）照常收费 */
class TestModeTest {

    @After
    fun reset() {
        TestMode.enabled = false
    }

    @Test
    fun unlimited_all_spend_paths_pass_with_zero_balance() {
        TestMode.enabled = true
        val s = SaveManager.newGame()
        s.resources = Resources(0, 0, 0)
        val now = 1_000_000L
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 15 // v2.0 大殿门控

        // 建造（防御塔，初始无）
        val (gx, gy) = EconomyEngine.placeableSpot(s, BuildingType.QINGLUAN_TOWER)
        assertTrue(EconomyEngine.canBuild(s, BuildingType.QINGLUAN_TOWER, gx, gy))
        assertTrue(EconomyEngine.startBuild(s, BuildingType.QINGLUAN_TOWER, gx, gy, now))
        val tower = s.buildings.first { it.type == BuildingType.QINGLUAN_TOWER }
        // 加速建造
        assertTrue(EconomyEngine.accelerateBuild(s, tower.uid, now))
        // 升级建筑
        assertTrue(EconomyEngine.startUpgrade(s, tower.uid, now))
        assertTrue(EconomyEngine.accelerateBuild(s, tower.uid, now))

        // 训练 + 加速训练
        assertTrue(EconomyEngine.canTrain(s, BeastType.NINE_TAIL_FOX))
        assertTrue(EconomyEngine.startTrain(s, BeastType.NINE_TAIL_FOX, now))
        assertTrue(EconomyEngine.accelerateTraining(s, 0, now))

        // 异兽升级 + 加速（v5.0 升灵台等级门控）
        s.buildings.first { it.type == BuildingType.ALTAR }.level = 5
        assertTrue(EconomyEngine.startBeastUpgrade(s, BeastType.NINE_TAIL_FOX, now))
        assertTrue(EconomyEngine.accelerateBeastUpgrade(s, BeastType.NINE_TAIL_FOX, now))

        // 进化（满级 + 升灵台等级足够）
        val bs = s.beast(BeastType.NINE_TAIL_FOX)
        bs.level = GameConfig.beastConfig(BeastType.NINE_TAIL_FOX).maxLevel
        assertTrue(EconomyEngine.canEvolve(s, BeastType.NINE_TAIL_FOX))
        assertTrue(EconomyEngine.evolve(s, BeastType.NINE_TAIL_FOX))

        // 全程零扣费
        assertEquals(Resources(0, 0, 0), s.resources)
    }

    @Test
    fun unlimited_battle_deploy_no_battle_dew() {
        TestMode.enabled = true
        val s = SaveManager.newGame()
        s.resources = Resources(0, 0, 0)
        val battle = BattleEngine(GameConfig.levelConfig(1), s)
        assertTrue(battle.canDeploy(BeastType.NINE_TAIL_FOX))
        // 找一个可部署格
        var deployed = false
        outer@ for (gy in 0 until GameConfig.BATTLE_GRID_N) {
            for (gx in 0 until GameConfig.BATTLE_GRID_N) {
                if (!battle.isDeployBlocked(gx, gy)) {
                    deployed = battle.deploy(BeastType.NINE_TAIL_FOX, gx, gy)
                    break@outer
                }
            }
        }
        assertTrue(deployed)
    }

    @Test
    fun formal_mode_still_charges() {
        TestMode.enabled = false
        val s = SaveManager.newGame()
        s.resources = Resources(0, 0, 0)
        val (gx, gy) = EconomyEngine.placeableSpot(s, BuildingType.QINGLUAN_TOWER)
        assertFalse(EconomyEngine.canBuild(s, BuildingType.QINGLUAN_TOWER, gx, gy))
        assertFalse(EconomyEngine.canTrain(s, BeastType.NINE_TAIL_FOX))
        assertFalse(TestMode.canAfford(s, Resources(1, 0, 0)))
    }

    @Test
    fun final_omen_timing_15s_quake2s_video_last4s() {
        assertEquals(15_000L, DefenseConfig.FINAL_OMEN_MS)
        assertEquals(2_000L, DefenseConfig.OMEN_QUAKE_MS)
        assertEquals(4_000L, DefenseConfig.OMEN_VIDEO_MS)
    }
}
