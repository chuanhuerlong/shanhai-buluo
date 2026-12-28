package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.ResourceType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix13 建造页逻辑：只显示当前能新建的（未达数量上限）与能升级的
 * （已放置/未施工/未满级/未被大殿门控卡住的实例），新建与升级都在本页进行。
 * 条目耗材/耗时口径：新建=buildCost+timeSec[0]，升级=upgradeCost(state,b)
 * （含灵韵光环折扣）+timeSec[level]；筛选按条目耗材同时作用于新建与升级。
 */
class Fix13Test {

    private fun rich() = SaveManager.newGame().also {
        it.resources = Resources(jade = 10_000_000, wood = 10_000_000, dew = 10_000_000)
    }

    private fun addBuilding(
        s: com.shanhai.tribe.core.model.PlayerState,
        type: BuildingType, level: Int, gx: Int, gy: Int, buildStartAt: Long = 0L
    ): BuildingState {
        val (fw, fh) = GameConfig.footprint(type)
        val b = BuildingState(
            uid = s.nextUid++, type = type, level = level,
            gridX = gx, gridY = gy, footprintW = fw, footprintH = fh,
            buildStartAt = buildStartAt, buildDurationMs = if (buildStartAt > 0) 60_000L else 0L
        )
        s.buildings.add(b)
        return b
    }

    @Test
    fun new_entries_only_below_max_count() {
        val s = rich()
        val entries = EconomyEngine.buildPanelEntries(s)
        val newTypes = entries.filter { !it.isUpgrade }.map { it.type }
        // 新局已各有 1 座且上限 1 的类型不再显示新建
        for (capped in listOf(
            BuildingType.TOWN_HALL, BuildingType.JADE_MINE, BuildingType.WOOD_LODGE,
            BuildingType.DEW_SPRING, BuildingType.BEAST_NEST, BuildingType.BEAST_CAMP,
            BuildingType.ALTAR
        )) {
            assertFalse("$capped 已达上限不应有新建条目", capped in newTypes)
        }
        // 未建的塔/存储/城墙/匠人小屋显示新建，耗材/耗时为建造口径
        for (type in listOf(
            BuildingType.QINGLUAN_TOWER, BuildingType.DEW_STORAGE,
            BuildingType.WALL, BuildingType.WORKER_HUT
        )) {
            val e = entries.first { it.type == type && !it.isUpgrade }
            assertEquals(EconomyEngine.buildCost(type), e.cost)
            assertEquals(GameConfig.buildingConfig(type).timeSec[0], e.timeSec)
            assertEquals(0, e.fromLevel)
            assertTrue(e.owned < e.maxCount)
        }
        // 建满上限后新建条目消失（存储建筑上限 2）
        addBuilding(s, BuildingType.DEW_STORAGE, 1, 10, 10)
        addBuilding(s, BuildingType.DEW_STORAGE, 1, 14, 10)
        assertFalse(
            EconomyEngine.buildPanelEntries(s).any { it.type == BuildingType.DEW_STORAGE && !it.isUpgrade }
        )
    }

    @Test
    fun upgrade_entries_exclude_capped_constructing_and_hall_gated() {
        val s = rich()
        // 新局大殿 Lv.1：非大殿建筑 Lv.1 被大殿门控卡住，不显示升级；大殿本身可升
        var upgrades = EconomyEngine.buildPanelEntries(s).filter { it.isUpgrade }
        assertEquals(
            listOf(BuildingType.TOWN_HALL),
            upgrades.map { it.type }
        )
        // 大殿升到 Lv.3 后，Lv.1 的资源/功能建筑出现升级条目
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 3
        upgrades = EconomyEngine.buildPanelEntries(s).filter { it.isUpgrade }
        assertTrue(upgrades.any { it.type == BuildingType.JADE_MINE && it.fromLevel == 1 })
        assertTrue(upgrades.any { it.type == BuildingType.BEAST_NEST })
        // 施工中的实例不显示
        val mine = s.buildings.first { it.type == BuildingType.JADE_MINE }
        mine.buildStartAt = 1_000_000L
        upgrades = EconomyEngine.buildPanelEntries(s).filter { it.isUpgrade }
        assertFalse(upgrades.any { it.upgradeUid == mine.uid })
        mine.buildStartAt = 0L
        // 升到大殿门控上限（Lv.3=大殿等级）后不显示
        mine.level = 3
        upgrades = EconomyEngine.buildPanelEntries(s).filter { it.isUpgrade }
        assertFalse(upgrades.any { it.upgradeUid == mine.uid })
        // 未放置（grid=-1）的实例不显示
        val unplaced = addBuilding(s, BuildingType.WALL, 1, -1, -1)
        assertFalse(
            EconomyEngine.buildPanelEntries(s).any { it.upgradeUid == unplaced.uid }
        )
    }

    @Test
    fun upgrade_entry_excluded_at_max_level() {
        val s = rich()
        val hall = s.buildings.first { it.type == BuildingType.TOWN_HALL }
        hall.level = 15
        // 大殿满级：无升级条目；其余 Lv.1 建筑可升（门控放开到 15）
        val upgrades = EconomyEngine.buildPanelEntries(s).filter { it.isUpgrade }
        assertFalse(upgrades.any { it.type == BuildingType.TOWN_HALL })
        assertTrue(upgrades.any { it.type == BuildingType.ALTAR })
        // 满级塔不显示升级
        val tower = addBuilding(s, BuildingType.QINGLUAN_TOWER, 15, 10, 10)
        assertFalse(
            EconomyEngine.buildPanelEntries(s).any { it.upgradeUid == tower.uid }
        )
    }

    @Test
    fun upgrade_entry_cost_and_time_match_upgrade_semantics() {
        val s = rich()
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 5
        val nest = s.buildings.first { it.type == BuildingType.BEAST_NEST }
        nest.level = 2
        val e = EconomyEngine.buildPanelEntries(s).first { it.upgradeUid == nest.uid }
        assertEquals(2, e.fromLevel)
        assertEquals(EconomyEngine.upgradeCost(s, nest), e.cost)
        assertEquals(GameConfig.buildingConfig(BuildingType.BEAST_NEST).timeSec[2], e.timeSec)
        // 与实际扣费口径一致：startUpgrade 扣的正是条目耗材，耗时 timeSec[level]
        val before = s.resources
        assertTrue(EconomyEngine.startUpgrade(s, nest.uid, 2_000_000L))
        assertEquals(before - e.cost, s.resources)
        assertEquals(e.timeSec * 1000L, nest.buildDurationMs)
        // 施工后条目即时从列表消失
        assertFalse(
            EconomyEngine.buildPanelEntries(s).any { it.upgradeUid == nest.uid }
        )
    }

    @Test
    fun upgrade_entry_cost_includes_lingyun_aura_discount() {
        val s = rich()
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 15
        // v5.0 15 级 B 分支灵韵星盘全局升级灵木 -8%
        val disk = addBuilding(s, BuildingType.LINGYUN_DISK, 15, 20, 20)
        disk.branch = 2
        val tower = addBuilding(s, BuildingType.QINGLUAN_TOWER, 3, 23, 20)
        val e = EconomyEngine.buildPanelEntries(s).first { it.upgradeUid == tower.uid }
        assertEquals(EconomyEngine.upgradeCost(s, tower), e.cost)
        assertEquals(EconomyEngine.upgradeCost(BuildingType.QINGLUAN_TOWER, 3).let { it.copy(wood = (it.wood * 0.92f).toInt()) }, e.cost)
    }

    @Test
    fun filter_applies_to_both_new_and_upgrade_entries() {
        val s = rich()
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 5
        for (filter in ResourceType.entries) {
            val entries = EconomyEngine.buildPanelEntries(s, filter)
            assertTrue("$filter 筛选后条目耗材须含该资源", entries.all { it.cost.get(filter) > 0 })
            // 筛选结果 = 全量条目按耗材过滤（新建与升级同口径）
            val expected = EconomyEngine.buildPanelEntries(s).filter { it.cost.get(filter) > 0 }
            assertEquals(expected, entries)
        }
        // 灵露耗材下同时存在新建与升级条目（升灵台升级耗灵露口径以实际配置为准时至少新建有）
        val dew = EconomyEngine.buildPanelEntries(s, ResourceType.DEW)
        assertTrue(dew.any { !it.isUpgrade })
    }

    @Test
    fun entries_shown_regardless_of_resources_or_workers() {
        // 资源为 0 / 匠人全忙也不排除条目（置灰可点出提示，口径只看上限/等级/施工/门控）
        val s = SaveManager.newGame()
        s.resources = Resources.ZERO
        val entries = EconomyEngine.buildPanelEntries(s)
        assertTrue(entries.any { !it.isUpgrade })
        assertTrue(entries.any { it.isUpgrade && it.type == BuildingType.TOWN_HALL })
    }
}
