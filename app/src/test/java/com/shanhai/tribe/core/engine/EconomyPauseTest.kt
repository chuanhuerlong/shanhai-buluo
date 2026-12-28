package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.model.TrainingItem
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 双轨时钟（v2.0，EconomyEngine 部分）：建造/研究/训练走真实时间离线运行，
 * 自然产出统一实时通道离线照常结算（v5.0 离线采集封顶 12 小时、受仓库上限封顶）；
 * 只有兽潮农历时钟前台推进（DefenseClockTest）。
 */
class EconomyPauseTest {

    private val t0 = 1_800_000_000_000L
    private val dayMs = 24L * 3600 * 1000

    private fun fresh(): com.shanhai.tribe.core.model.PlayerState {
        val s = SaveManager.newGame()
        s.achievements.addAll(GameConfig.ACHIEVEMENTS.map { it.id }) // 隔离成就奖励干扰
        s.lastSeenAt = t0 - 1000
        EconomyEngine.tick(s, t0)
        s.resources = Resources(0, 0, 0)
        return s
    }

    @Test
    fun offline_timers_and_production_run() {
        val s = fresh()
        val perHour = EconomyEngine.productionPerHour(s)
        assertTrue(perHour.jade > 0)

        // 进行中的计时：木屋升级（共 60 秒）、训练（剩 30 秒）、九尾狐升级（共 60 秒）
        val lodge = s.buildings.first { it.type == BuildingType.WOOD_LODGE }
        lodge.buildStartAt = t0 - 10_000
        lodge.buildDurationMs = 60_000
        val foxBefore = s.beast(BeastType.NINE_TAIL_FOX).count
        s.trainingQueue.add(TrainingItem(BeastType.NINE_TAIL_FOX, t0 + 30_000, 30_000))
        val fox = s.beast(BeastType.NINE_TAIL_FOX)
        fox.upgradeStartAt = t0 - 5_000
        fox.upgradeDurationMs = 60_000
        val foxLevel = fox.level

        // 切后台落盘 -> 离线 10 天 -> 打开游戏：计时全部到期完成，
        // 产出按离线封顶 12 小时量结算（受仓库上限封顶）
        EconomyEngine.onPause(s, t0)
        val reopen = t0 + 10 * dayMs
        EconomyEngine.onResume(s, reopen)
        EconomyEngine.tick(s, reopen)

        assertEquals(2, lodge.level)
        assertTrue(s.trainingQueue.isEmpty())
        assertEquals(foxBefore + 1, fox.count)
        assertEquals(foxLevel + 1, fox.level)
        val cap = GameConfig.storageCap(s)
        assertEquals(minOf(perHour.jade * 12, cap.jade), s.resources.jade)
        assertEquals(minOf(perHour.wood * 12, cap.wood), s.resources.wood)
        assertEquals(minOf(perHour.dew * 12, cap.dew), s.resources.dew)
    }

    @Test
    fun production_accumulates_realtime_online_and_offline() {
        val s = fresh()
        val perHour = EconomyEngine.productionPerHour(s)
        // 在线 1 小时：按小时产量结算
        EconomyEngine.tick(s, t0 + 3600_000)
        assertEquals(perHour.jade, s.resources.jade)
        assertEquals(perHour.wood, s.resources.wood)
        assertEquals(perHour.dew, s.resources.dew)
        // 切后台 2 小时再回来：离线产出照常补结算（v2.0）
        EconomyEngine.onPause(s, t0 + 3600_000)
        val reopen = t0 + 3600_000 + 2 * 3600_000
        EconomyEngine.onResume(s, reopen)
        EconomyEngine.tick(s, reopen)
        assertEquals(perHour.jade * 3, s.resources.jade)
        assertEquals(perHour.wood * 3, s.resources.wood)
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
