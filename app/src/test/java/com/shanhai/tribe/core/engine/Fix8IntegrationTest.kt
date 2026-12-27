package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix8 整合收尾：超容量库存只封顶增量不没收、游戏日产出镜像暂存、
 * 灵韵 15B 光环内塔升级 -12%、分支专名、每日收集任务下调。
 */
class Fix8IntegrationTest {

    @Test
    fun add_capped_preserves_over_cap_stock() {
        val cap = Resources(jade = 400, wood = 1500, dew = 1500)
        // 初始灵玉 1500 > 基础容量 400：增量不叠加、存量不没收
        assertEquals(
            Resources(1500, 1500, 1500),
            Resources(1500, 1200, 300).addCapped(Resources(100, 500, 2000), cap)
        )
        assertEquals(Resources(400, 0, 0), Resources(300, 0, 0).addCapped(Resources(200, 0, 0), cap))
    }

    @Test
    fun defense_victory_reward_does_not_confiscate_over_cap_jade() {
        val s = SaveManager.newGame() // 初始灵玉 1500 > 基础容量 400
        val result = DefenseEngine.DefenseResult(
            won = true, destroyedUids = emptyList(), destroyedTypes = emptyList(),
            guardDeaths = 0, survivors = emptyMap(), enemiesKilled = 1,
            reward = Resources(100, 0, 0), timeLeft = 10f
        )
        DefenseFlow.applyVictory(s, result, festivalKey = 105, nowMs = 0L)
        assertEquals(1500, s.resources.jade)
    }

    @Test
    fun defense_clock_production_mirrors_producer_stored() {
        val s = SaveManager.newGame()
        s.resources = Resources(0, 0, 0)
        s.producerStored = Resources.ZERO
        DefenseClock.sync(s) // 迁移/初始化，不结算
        val r = DefenseClock.advance(s, DefenseConfig.DAY_ONLINE_MS)
        assertTrue(r.gained.jade > 0)
        // 镜像 = 本次产出（未超 bufferCap 时），且不超过 resources
        assertEquals(r.gained.jade, s.producerStored.jade)
        assertTrue(s.producerStored.wood <= s.resources.wood)
        assertTrue(s.producerStored.dew <= s.resources.dew)
    }

    @Test
    fun lingyun_15b_aura_discounts_tower_upgrade_12_percent() {
        val s = PlayerState()
        s.resources = Resources(999_999, 999_999, 999_999)
        val disk = BuildingState(1, BuildingType.LINGYUN_DISK, 15, gridX = 10, gridY = 10, branch = 2)
        val near = BuildingState(2, BuildingType.QINGLUAN_TOWER, 1, gridX = 13, gridY = 10)
        val far = BuildingState(3, BuildingType.QINGLUAN_TOWER, 1, gridX = 30, gridY = 10)
        val nonTower = BuildingState(4, BuildingType.JADE_MINE, 1, gridX = 13, gridY = 13)
        s.buildings.addAll(listOf(disk, near, far, nonTower))
        val base = EconomyEngine.upgradeCost(BuildingType.QINGLUAN_TOWER, 1)
        assertEquals(base * 0.88f, EconomyEngine.upgradeCost(s, near))
        assertEquals(base, EconomyEngine.upgradeCost(s, far))
        // 非塔不打折；灵韵自身不吃自身光环
        assertEquals(
            EconomyEngine.upgradeCost(BuildingType.JADE_MINE, 1),
            EconomyEngine.upgradeCost(s, nonTower)
        )
        assertEquals(
            EconomyEngine.upgradeCost(BuildingType.LINGYUN_DISK, 15),
            EconomyEngine.upgradeCost(s, disk)
        )
        // A 分支（周天星斗）无折扣
        disk.branch = 1
        assertEquals(base, EconomyEngine.upgradeCost(s, near))
        // 扣费走折扣价
        disk.branch = 2
        val before = s.resources
        assertTrue(EconomyEngine.startUpgrade(s, near.uid, 1000L))
        assertEquals(before - base * 0.88f, s.resources)
    }

    @Test
    fun branch_names_for_seven_towers() {
        assertEquals("疾风凰影" to "碎空青羽", GameConfig.branchNames(BuildingType.QINGLUAN_TOWER))
        assertEquals("九霄雷狱" to "轰天战鼓", GameConfig.branchNames(BuildingType.LEI_DRUM))
        assertEquals("焚海龙炮" to "定海神针", GameConfig.branchNames(BuildingType.XUANWU_CANNON))
        assertEquals("玄冰净土" to "碎玉寒莲", GameConfig.branchNames(BuildingType.HANYU_TOWER))
        assertEquals("镇岳巨灵" to "千机战偶", GameConfig.branchNames(BuildingType.YONG_CAMP))
        assertEquals("万蛊蚀心" to "焚天毒火", GameConfig.branchNames(BuildingType.CHIZHANG_DING))
        assertEquals("周天星斗" to "聚宝司南", GameConfig.branchNames(BuildingType.LINGYUN_DISK))
        assertNull(GameConfig.branchNames(BuildingType.TOWN_HALL))
    }

    @Test
    fun daily_collect_targets_reachable_at_new_production() {
        // Lv.1 单座玉 5/h、木/露 20/h：目标约 2 小时前台在线可达（自拟）
        assertEquals(10, GameConfig.dailyTask("collect_jade").target)
        assertEquals(40, GameConfig.dailyTask("collect_wood").target)
        assertEquals(40, GameConfig.dailyTask("collect_dew").target)
    }
}
