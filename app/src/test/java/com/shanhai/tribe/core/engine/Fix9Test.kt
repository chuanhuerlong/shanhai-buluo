package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** fix9：升灵台互斥（一次一种）+ 训练队列整体加速（fix12 起收整队耗材×10） */
class Fix9Test {

    @Test
    fun altar_only_one_upgrade_at_a_time() {
        val s = SaveManager.newGame()
        s.buildings.first { it.type == BuildingType.ALTAR }.level = 5
        s.buildings.first { it.type == BuildingType.TOWN_HALL }.level = 5 // v5.0 大殿门控
        s.resources = s.resources.copy(jade = 100_000, wood = 100_000, dew = 100_000)
        assertNull(EconomyEngine.altarBusyBeast(s))
        assertTrue(EconomyEngine.startBeastUpgrade(s, BeastType.NINE_TAIL_FOX, 1_000L))
        assertEquals(BeastType.NINE_TAIL_FOX, EconomyEngine.altarBusyBeast(s))
        // 忙碌期间：其他异兽升级/进化、自身进化全部拒绝（无队列不能并发）
        assertFalse(EconomyEngine.canUpgradeBeast(s, BeastType.QIONGQI))
        assertFalse(EconomyEngine.startBeastUpgrade(s, BeastType.QIONGQI, 2_000L))
        assertFalse(EconomyEngine.canEvolve(s, BeastType.QIONGQI))
        assertFalse(EconomyEngine.evolve(s, BeastType.QIONGQI, 2_000L))
        assertFalse(EconomyEngine.canEvolve(s, BeastType.NINE_TAIL_FOX))
        // 任务完成后恢复可用
        EconomyEngine.accelerateBeastUpgrade(s, BeastType.NINE_TAIL_FOX, 3_000L)
        assertNull(EconomyEngine.altarBusyBeast(s))
        assertTrue(EconomyEngine.canUpgradeBeast(s, BeastType.QIONGQI))
    }

    @Test
    fun training_queue_accelerate_cost_is_dew_times_10() {
        // fix12：整队加速 = 队列全部训练耗材（灵露）合计×10，与剩余时长无关
        val s = SaveManager.newGame()
        s.buildings.first { it.type == BuildingType.BEAST_CAMP }.level = 5
        s.buildings.first { it.type == BuildingType.BEAST_NEST }.level = 3
        s.resources = s.resources.copy(jade = 100_000, wood = 100_000, dew = 100_000)
        assertEquals(0, EconomyEngine.trainingQueueAccelerateCost(s).dew) // 空队列为 0
        val now = 1_000_000L
        assertTrue(EconomyEngine.startTrainBatch(
            s, listOf(BeastType.NINE_TAIL_FOX, BeastType.QIONGQI), now))
        val expected = (com.shanhai.tribe.core.config.GameConfig.beastConfig(BeastType.NINE_TAIL_FOX).trainDew +
            com.shanhai.tribe.core.config.GameConfig.beastConfig(BeastType.QIONGQI).trainDew) * 10
        val cost = EconomyEngine.trainingQueueAccelerateCost(s)
        assertEquals(expected, cost.dew)
        assertEquals(0, cost.jade); assertEquals(0, cost.wood)
    }

    @Test
    fun accelerate_whole_queue_completes_all() {
        val s = SaveManager.newGame()
        s.buildings.first { it.type == BuildingType.BEAST_CAMP }.level = 5
        s.buildings.first { it.type == BuildingType.BEAST_NEST }.level = 3 // 解锁穷奇
        s.resources = s.resources.copy(jade = 100_000, wood = 100_000, dew = 100_000)
        val now = 1_000_000L
        assertTrue(
            EconomyEngine.startTrainBatch(
                s, listOf(BeastType.NINE_TAIL_FOX, BeastType.QIONGQI, BeastType.NINE_TAIL_FOX), now
            )
        )
        val dewBefore = s.resources.dew
        val expectedCost = EconomyEngine.trainingQueueAccelerateCost(s).dew
        assertTrue(EconomyEngine.accelerateTraining(s, 0, now))
        assertTrue(s.trainingQueue.isEmpty())
        assertEquals(4, s.beast(BeastType.NINE_TAIL_FOX).count) // 初始2+队列2
        assertEquals(1, s.beast(BeastType.QIONGQI).count)
        // 扣费 = 整队训练耗材（灵露）合计×10
        assertEquals(dewBefore - expectedCost, s.resources.dew)
        // 空队列加速拒绝
        assertFalse(EconomyEngine.accelerateTraining(s, 0, now))
    }
}
