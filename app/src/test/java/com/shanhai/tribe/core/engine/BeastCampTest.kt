package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 兽营容量 / 训练入营 / 升灵台升级 / 60×60 网格 */
class BeastCampTest {

    @Test
    fun grid_is_60_and_new_game_has_camp_and_altar() {
        assertEquals(60, GameConfig.GRID_N)
        val s = SaveManager.newGame()
        assertEquals(60, s.gridSize)
        assertTrue(s.buildings.any { it.type == BuildingType.BEAST_CAMP && it.level == 1 && it.placed() })
        assertTrue(s.buildings.any { it.type == BuildingType.ALTAR && it.level == 1 && it.placed() })
        // 初始布局全部在界内且互不重叠
        for (b in s.buildings) {
            assertTrue(EconomyEngine.canPlaceAt(s, b.type, b.gridX, b.gridY, ignoreUid = b.uid))
        }
        assertEquals(20, GameConfig.campCapacity(s)) // v5.0 TH1 军营人口 20
    }

    @Test
    fun camp_capacity_scales_with_level() {
        val s = SaveManager.newGame()
        val camp = s.buildings.first { it.type == BuildingType.BEAST_CAMP }
        // v5.0 军营人口由大殿等级决定（兽营等级不决定容量）
        camp.level = 10
        assertEquals(20, GameConfig.campCapacity(s))
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 5
        assertEquals(75, GameConfig.campCapacity(s))
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 15
        assertEquals(290, GameConfig.campCapacity(s))
        s.buildings.remove(camp)
        assertEquals(0, GameConfig.campCapacity(s))
    }

    @Test
    fun training_blocked_when_prequest_full_or_camp_missing() {
        val s = SaveManager.newGame()
        s.resources = Resources(9999, 9999, 9999)
        // 预队列：营满仍可训第二波；预队列填满（=军营人口20）后不可再训
        s.beast(BeastType.NINE_TAIL_FOX).count = 20
        assertTrue(EconomyEngine.canTrain(s, BeastType.NINE_TAIL_FOX))
        repeat(20) { assertTrue(EconomyEngine.startTrain(s, BeastType.NINE_TAIL_FOX, 1000L)) }
        assertFalse(EconomyEngine.canTrain(s, BeastType.NINE_TAIL_FOX))
        // 无兽营不可训练
        val s2 = SaveManager.newGame()
        s2.resources = Resources(9999, 9999, 9999)
        s2.buildings.removeAll { it.type == BuildingType.BEAST_CAMP }
        assertFalse(EconomyEngine.canTrain(s2, BeastType.NINE_TAIL_FOX))
    }

    @Test
    fun beast_upgrade_requires_spirit_altar() {
        val s = SaveManager.newGame()
        s.resources = Resources(9999, 9999, 9999)
        // v5.0 大殿 Lv.1 异兽最高 Lv.1，不可升级；升大殿+升灵台后可升级
        assertFalse(EconomyEngine.canUpgradeBeast(s, BeastType.NINE_TAIL_FOX))
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 5
        s.buildings.first { it.type == BuildingType.ALTAR }.level = 5
        assertTrue(EconomyEngine.canUpgradeBeast(s, BeastType.NINE_TAIL_FOX))
        s.buildings.removeAll { it.type == BuildingType.ALTAR }
        assertFalse(EconomyEngine.canUpgradeBeast(s, BeastType.NINE_TAIL_FOX))
    }

    @Test
    fun guard_spawns_from_camp_and_rallies() {
        val s = SaveManager.newGame()
        val camp = s.buildings.first { it.type == BuildingType.BEAST_CAMP }
        val engine = DefenseEngine(s, DefenseConfig.festivalById("yuanxiao")!!, budget = 55f)
        assertTrue(engine.deployGuard(BeastType.NINE_TAIL_FOX, 10, 10))
        val g = engine.guards.first()
        // 出场位置在兽营外围空地，集结点为部署点
        assertTrue(g.gx >= camp.gridX - 1 && g.gx <= camp.gridX + 4)
        assertTrue(g.gy >= camp.gridY - 1 && g.gy <= camp.gridY + 4)
        assertEquals(10f, g.rallyGx, 0.01f)
        engine.start()
        var t = 0f
        while (g.rallyGx >= 0f && t < 60f) { engine.tick(0.1f); t += 0.1f }
        assertTrue("守卫应奔赴集结点", g.rallyGx < 0f)
    }

    @Test
    fun migration_offset_math() {
        // 40→60 居中偏移 +10：旧坐标 (18,20) → (28,30)，仍在界内
        val off = (GameConfig.GRID_N - 40) / 2
        assertEquals(10, off)
        val s = PlayerState()
        s.buildings.add(BuildingState(1, BuildingType.TOWN_HALL, 1, gridX = 18 + off, gridY = 20 + off, footprintW = 4, footprintH = 4))
        assertTrue(EconomyEngine.canPlaceAt(s, BuildingType.TOWN_HALL, 28, 30, ignoreUid = 1))
    }
}
