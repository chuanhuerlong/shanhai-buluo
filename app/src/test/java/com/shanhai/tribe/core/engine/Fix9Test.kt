package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** fix9：升灵台互斥（一次一种）+ 训练队列整体加速阶梯计价（v2.0 起改收仙晶） */
class Fix9Test {

    @Test
    fun altar_only_one_upgrade_at_a_time() {
        val s = SaveManager.newGame()
        s.buildings.first { it.type == BuildingType.ALTAR }.level = 5
        s.resources = s.resources.copy(jade = 100_000, wood = 100_000, dew = 100_000, crystal = 100_000)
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
    fun training_queue_accelerate_tiered_cost() {
        fun cost(min: Long) = EconomyEngine.trainingQueueAccelerateCost(min * 60_000L).crystal
        assertEquals(2, cost(1))      // 0~5 分：2 仙晶/分
        assertEquals(10, cost(5))
        assertEquals(35, cost(30))    // 5~30 分：1 仙晶/分
        assertEquals(80, cost(120))   // 30~120 分：0.5 仙晶/分
        assertEquals(110, cost(240))  // 120 分以上：0.25 仙晶/分
        assertEquals(2, EconomyEngine.trainingQueueAccelerateCost(0L).crystal) // 不足1分钟按1分钟×2仙晶
    }

    @Test
    fun accelerate_whole_queue_completes_all() {
        val s = SaveManager.newGame()
        s.buildings.first { it.type == BuildingType.BEAST_CAMP }.level = 5
        s.buildings.first { it.type == BuildingType.BEAST_NEST }.level = 3 // 解锁穷奇
        s.resources = s.resources.copy(jade = 100_000, wood = 100_000, dew = 100_000, crystal = 100_000)
        val now = 1_000_000L
        assertTrue(
            EconomyEngine.startTrainBatch(
                s, listOf(BeastType.NINE_TAIL_FOX, BeastType.QIONGQI, BeastType.NINE_TAIL_FOX), now
            )
        )
        val crystalBefore = s.resources.crystal
        assertTrue(EconomyEngine.accelerateTraining(s, 0, now))
        assertTrue(s.trainingQueue.isEmpty())
        assertEquals(4, s.beast(BeastType.NINE_TAIL_FOX).count) // 初始2+队列2
        assertEquals(1, s.beast(BeastType.QIONGQI).count)
        // 扣费 = 按剩余总时长阶梯价
        val remaining = EconomyEngine.trainingQueueRemainingMs(s, now)
        assertEquals(0L, remaining)
        assertTrue(s.resources.crystal < crystalBefore)
        // 空队列加速拒绝
        assertFalse(EconomyEngine.accelerateTraining(s, 0, now))
    }
}
