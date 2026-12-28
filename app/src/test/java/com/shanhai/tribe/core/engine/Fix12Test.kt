package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix12：删除仙晶（货币/来源/存档字段），加速改收对应耗材×10：
 * 建筑建造/升级=该次耗材×10；训练整队=队列全部训练耗材（灵露）合计×10；
 * 异兽升级/进化=该次耗材×10。建造面板耗材筛选分类覆盖全部建筑。
 */
class Fix12Test {

    private fun rich() = SaveManager.newGame().also {
        it.resources = Resources(jade = 10_000_000, wood = 10_000_000, dew = 10_000_000)
    }

    @Test
    fun build_accelerate_costs_build_material_times_10() {
        val s = rich()
        val now = 1_000_000L
        // v5.0 城墙瞬时建成无加速，改用防御塔验证建造加速
        val (gx, gy) = EconomyEngine.placeableSpot(s, BuildingType.QINGLUAN_TOWER)
        assertTrue(EconomyEngine.startBuild(s, BuildingType.QINGLUAN_TOWER, gx, gy, now))
        val wall = s.buildings.first { it.type == BuildingType.QINGLUAN_TOWER }
        val expected = EconomyEngine.buildCost(BuildingType.QINGLUAN_TOWER) * 10
        assertEquals(expected, EconomyEngine.buildAccelerateCost(s, wall))
        val before = s.resources
        assertTrue(EconomyEngine.accelerateBuild(s, wall.uid, now))
        assertEquals(before - expected, s.resources)
        assertEquals(1, wall.level) // 加速完工
        assertEquals(0L, wall.buildStartAt)
    }

    @Test
    fun upgrade_accelerate_costs_upgrade_material_times_10() {
        val s = rich()
        val now = 1_000_000L
        val hall = s.buildings.first { it.type == BuildingType.TOWN_HALL }
        val upgradeCost = EconomyEngine.upgradeCost(s, hall)
        assertTrue(EconomyEngine.startUpgrade(s, hall.uid, now))
        assertEquals(upgradeCost * 10, EconomyEngine.buildAccelerateCost(s, hall))
        val before = s.resources
        assertTrue(EconomyEngine.accelerateBuild(s, hall.uid, now))
        assertEquals(before - upgradeCost * 10, s.resources)
        assertEquals(2, hall.level)
    }

    @Test
    fun accelerate_insufficient_resources_rejected_without_charge() {
        val s = SaveManager.newGame()
        val now = 1_000_000L
        // 资源刚够建造费，加速费（×10）必然不足
        s.resources = EconomyEngine.buildCost(BuildingType.QINGLUAN_TOWER)
        val (gx, gy) = EconomyEngine.placeableSpot(s, BuildingType.QINGLUAN_TOWER)
        assertTrue(EconomyEngine.startBuild(s, BuildingType.QINGLUAN_TOWER, gx, gy, now))
        val wall = s.buildings.first { it.type == BuildingType.QINGLUAN_TOWER }
        val before = s.resources
        assertFalse(EconomyEngine.accelerateBuild(s, wall.uid, now))
        assertEquals(before, s.resources) // 不扣费
        assertTrue(wall.buildStartAt > 0L) // 仍在施工
    }

    @Test
    fun beast_upgrade_accelerate_costs_material_times_10() {
        val s = rich()
        s.buildings.first { it.type == BuildingType.ALTAR }.level = 5
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 5 // v5.0 大殿门控
        val now = 1_000_000L
        val base = GameConfig.beastUpgradeCost(s.beast(BeastType.NINE_TAIL_FOX).level)
        assertTrue(EconomyEngine.startBeastUpgrade(s, BeastType.NINE_TAIL_FOX, now))
        assertEquals(base * 10, EconomyEngine.beastAccelerateCost(s, BeastType.NINE_TAIL_FOX))
        val before = s.resources
        assertTrue(EconomyEngine.accelerateBeastUpgrade(s, BeastType.NINE_TAIL_FOX, now))
        assertEquals(before - base * 10, s.resources)
        assertEquals(2, s.beast(BeastType.NINE_TAIL_FOX).level)
    }

    @Test
    fun beast_evolve_accelerate_costs_material_times_10() {
        val s = rich()
        s.buildings.first { it.type == BuildingType.ALTAR }.level = 5
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 15
        s.beast(BeastType.NINE_TAIL_FOX).level = 15 // v5.0 进化需满级
        val now = 1_000_000L
        val base = GameConfig.evolutionCost(s.beast(BeastType.NINE_TAIL_FOX).stars)
        assertTrue(EconomyEngine.evolve(s, BeastType.NINE_TAIL_FOX, now))
        assertEquals(base * 10, EconomyEngine.beastAccelerateCost(s, BeastType.NINE_TAIL_FOX))
        val before = s.resources
        assertTrue(EconomyEngine.accelerateBeastUpgrade(s, BeastType.NINE_TAIL_FOX, now))
        assertEquals(before - base * 10, s.resources)
        assertEquals(2, s.beast(BeastType.NINE_TAIL_FOX).stars)
    }

    @Test
    fun old_save_crystal_field_ignored() {
        val s = rich()
        s.resources = Resources(jade = 111, wood = 222, dew = 333)
        s.earnedTotal = Resources(jade = 444, wood = 555, dew = 666)
        val json = SaveManager.toJson(s)
        // 模拟 fix11 旧档：resources/earnedTotal 带 crystal 字段
        json.getJSONObject("resources").put("crystal", 9999)
        json.optJSONObject("earnedTotal")?.put("crystal", 8888)
        val loaded = SaveManager.fromJson(json) // 不崩
        assertEquals(Resources(111, 222, 333), loaded.resources)
        // 新档不再写 crystal
        val out = SaveManager.toJson(loaded)
        assertFalse(out.getJSONObject("resources").has("crystal"))
    }

    @Test
    fun build_filter_categories_cover_all_buildings() {
        // 建造面板按耗材筛选：每座建筑建造耗材至少含一种资源，必归入某个分类
        for (type in BuildingType.entries) {
            val cost = EconomyEngine.buildCost(type)
            assertTrue("$type 建造耗材为空", cost.jade > 0 || cost.wood > 0 || cost.dew > 0)
        }
    }
}
