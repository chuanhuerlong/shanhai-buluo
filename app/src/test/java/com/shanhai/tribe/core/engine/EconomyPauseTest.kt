package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.model.TrainingItem
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 退出/后台时间暂停（EconomyEngine 部分）：小时产出只按前台在线时长累计，
 * 离线不产出；建造/升级/训练/异兽升级计时离线冻结，回来剩余时长不变。
 */
class EconomyPauseTest {

    private val t0 = 1_800_000_000_000L
    private val dayMs = 24L * 3600 * 1000

    @Test
    fun offline_no_production_and_timers_frozen() {
        val s = SaveManager.newGame()
        // 先 tick 一次结算每日任务/成就等一次性状态，避免干扰资源断言
        s.lastSeenAt = t0 - 1000
        EconomyEngine.tick(s, t0)
        s.resources = Resources(0, 0, 0)
        val perHour = EconomyEngine.productionPerHour(s)
        assertTrue(perHour.jade > 0)

        // 进行中的计时：木屋升级（已过 10 秒/共 60 秒）、训练（剩 30 秒）、
        // 九尾狐升级（已过 5 秒/共 60 秒）
        val lodge = s.buildings.first { it.type == BuildingType.WOOD_LODGE }
        lodge.buildStartAt = t0 - 10_000
        lodge.buildDurationMs = 60_000
        val foxBefore = s.beast(BeastType.NINE_TAIL_FOX).count
        s.trainingQueue.add(TrainingItem(BeastType.NINE_TAIL_FOX, t0 + 30_000, 30_000))
        val fox = s.beast(BeastType.NINE_TAIL_FOX)
        fox.upgradeStartAt = t0 - 5_000
        fox.upgradeDurationMs = 60_000
        val foxLevel = fox.level

        // 切后台落盘 -> 离线 10 天 -> 打开游戏
        EconomyEngine.onPause(s, t0)
        val reopen = t0 + 10 * dayMs
        EconomyEngine.onResume(s, reopen)
        EconomyEngine.tick(s, reopen)

        // 离线不产出、计时不推进：资源为零，升级/训练均未完成，剩余时长与退出时一致
        assertEquals(Resources(0, 0, 0), s.resources)
        assertEquals(1, lodge.level)
        assertEquals(reopen - 10_000, lodge.buildStartAt)
        assertEquals(1, s.trainingQueue.size)
        assertEquals(reopen + 30_000, s.trainingQueue.single().finishAt)
        assertEquals(foxBefore, fox.count)
        assertEquals(foxLevel, fox.level)
        assertEquals(reopen - 5_000, fox.upgradeStartAt)

        // 回来在线 50 秒：木屋升级（剩 50 秒）与训练（剩 30 秒）完成，
        // 产出只按这 50 秒在线时长结算（远小于 1 小时量）
        EconomyEngine.tick(s, reopen + 50_000)
        assertEquals(2, lodge.level)
        assertTrue(s.trainingQueue.isEmpty())
        assertEquals(foxBefore + 1, fox.count)
        assertEquals(foxLevel, fox.level) // 异兽升级还剩 5 秒
        // fix8 新产出灵玉 5/h：50 秒在线不足 1 灵玉（旧口径 >0 已过期），
        // 只断言未超 1 小时量；满 1 小时在线后应恰得 perHour.jade
        assertTrue(s.resources.jade <= 1)
        assertTrue(s.resources.jade < perHour.jade)

        // 再在线 6 秒：异兽升级完成
        EconomyEngine.tick(s, reopen + 56_000)
        assertEquals(foxLevel + 1, fox.level)
        // 累计在线满 1 小时：灵玉恰按 5/h 结算（存储容量未封顶此量）
        EconomyEngine.tick(s, reopen + 3600_000)
        assertEquals(perHour.jade, s.resources.jade)
    }

    @Test
    fun foreground_production_accumulates_by_online_time() {
        val s = SaveManager.newGame()
        s.lastSeenAt = t0 - 1000
        EconomyEngine.tick(s, t0)
        s.resources = Resources(0, 0, 0)
        val perHour = EconomyEngine.productionPerHour(s)
        // 前台在线 1 小时：按小时产量结算
        EconomyEngine.tick(s, t0 + 3600_000)
        assertEquals(perHour.jade, s.resources.jade)
        assertEquals(perHour.wood, s.resources.wood)
        assertEquals(perHour.dew, s.resources.dew)
        // 切后台 3 天再回来：不补产出
        EconomyEngine.onPause(s, t0 + 3600_000)
        val reopen = t0 + 3600_000 + 3 * dayMs
        EconomyEngine.onResume(s, reopen)
        EconomyEngine.tick(s, reopen)
        assertEquals(perHour.jade, s.resources.jade)
    }

    @Test
    fun on_resume_clock_rollback_does_not_rewind_timers() {
        val s = SaveManager.newGame()
        val lodge = s.buildings.first { it.type == BuildingType.WOOD_LODGE }
        lodge.buildStartAt = t0 - 10_000
        lodge.buildDurationMs = 60_000
        s.lastSeenAt = t0
        s.resources = Resources(0, 0, 0)
        // 系统时钟倒流一天后打开：计时不回拨、不产生负产出
        EconomyEngine.onResume(s, t0 - dayMs)
        assertEquals(t0 - 10_000, lodge.buildStartAt)
        EconomyEngine.tick(s, t0 - dayMs)
        assertEquals(Resources(0, 0, 0), s.resources)
        assertEquals(1, lodge.level)
    }
}
