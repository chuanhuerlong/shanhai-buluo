package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 自动计时时钟：1 游戏日 = 1 真实日（24 小时），锚点推导日期，
 * 兽潮到点排队自动发动、T-15/T-5 征兆窗口、离线结算、时间倒流不回退、旧档迁移。
 * 全部用注入的假时间戳验证，不真等。
 */
class DefenseClockTest {

    private val day = DefenseConfig.DAY_MS
    private val min = 60_000L
    /** 假开局时刻：某日 16:40，节日兽潮应在第 N 天 16:40 发动 */
    private val t0 = 1_800_000_000_000L

    private fun newState(): PlayerState = SaveManager.newGame()

    /** 在 t0 开局（锚点初始化）的新档 */
    private fun startedState(): PlayerState {
        val s = newState()
        val r = DefenseClock.sync(s, t0)
        assertTrue(r.migrated)
        assertEquals(t0, s.clockAnchorEpochMs)
        assertEquals(0L, s.clockAnchorDayIndex)
        return s
    }

    // ---------------- 时钟推导 ----------------

    @Test
    fun day_ms_is_one_real_day() {
        assertEquals(24L * 60 * 60 * 1000, DefenseConfig.DAY_MS)
        assertEquals(15L * 60 * 1000, DefenseConfig.OMEN_ENV_LEAD_MS)
        assertEquals(5L * 60 * 1000, DefenseConfig.OMEN_QUAKE_LEAD_MS)
    }

    @Test
    fun elapsed_time_derives_date() {
        val s = startedState()
        // 同一天内不进日
        DefenseClock.sync(s, t0 + 23 * 60 * min)
        assertEquals(1, s.calendarYear)
        assertEquals(1, s.calendarDay)
        // 满 24 小时进第 2 天（锚点时分秒为每日界限）
        DefenseClock.sync(s, t0 + day)
        assertEquals(2, s.calendarDay)
        DefenseClock.sync(s, t0 + day * 3 + 60 * min)
        assertEquals(4, s.calendarDay)
        // 元宵第 5 天：开局后 4 个真实日的锚点时刻发动
        val r = DefenseClock.sync(s, t0 + day * 4)
        assertEquals(5, s.calendarDay)
        assertEquals(listOf(105), s.pendingDefenseKeys)
        assertEquals("yuanxiao", r.newlyQueued.single().festival.id)
        assertEquals(t0 + day * 4, r.newlyQueued.single().triggerEpochMs)
    }

    @Test
    fun cross_year_rollover() {
        val s = startedState()
        // 第 45 天除夕到点排队
        DefenseClock.sync(s, t0 + day * 44)
        assertEquals(1, s.calendarYear)
        assertEquals(45, s.calendarDay)
        assertTrue(145 in s.pendingDefenseKeys)
        // 再过一天进入第 2 年正月初一
        DefenseClock.sync(s, t0 + day * 45)
        assertEquals(2, s.calendarYear)
        assertEquals(1, s.calendarDay)
        // 第 2 年元宵在开局后 49 个真实日发动
        DefenseClock.sync(s, t0 + day * 49)
        assertEquals(2, s.calendarYear)
        assertEquals(5, s.calendarDay)
        assertTrue(205 in s.pendingDefenseKeys)
    }

    @Test
    fun day_index_math() {
        assertEquals(0L, DefenseClock.dayIndexOf(1, 1))
        assertEquals(44L, DefenseClock.dayIndexOf(1, 45))
        assertEquals(45L, DefenseClock.dayIndexOf(2, 1))
        assertEquals(2, DefenseClock.yearOf(45))
        assertEquals(1, DefenseClock.dayOf(45))
        assertEquals(145, DefenseClock.keyOfDayIndex(44))
    }

    // ---------------- 离线排队与产出 ----------------

    @Test
    fun offline_multiple_festivals_queue_in_order() {
        val s = startedState()
        // 离线 23 个真实日：元宵/清明/端午/七夕/中元全部错过，依次排队不丢弃
        val r = DefenseClock.sync(s, t0 + day * 22)
        assertEquals(23, s.calendarDay)
        assertEquals(listOf(105, 110, 115, 119, 123), s.pendingDefenseKeys)
        assertEquals(
            listOf("yuanxiao", "qingming", "duanwu", "qixi", "zhongyuan"),
            r.newlyQueued.map { it.festival.id }
        )
        // 重复同步不重复排队
        val again = DefenseClock.sync(s, t0 + day * 22 + 60 * min)
        assertTrue(again.newlyQueued.isEmpty())
        assertEquals(5, s.pendingDefenseKeys.size)
        // 队首为最早一场
        assertEquals(105, DefenseClock.peekQueue(s)?.key)
    }

    @Test
    fun offline_production_capped_at_three_days() {
        val s = startedState()
        val perHour = EconomyEngine.productionPerHour(s)
        assertTrue(perHour.jade > 0)
        s.resources = com.shanhai.tribe.core.model.Resources(0, 0, 0) // 避开仓储上限
        val before = s.resources
        // 离线 10 天：产出只按封顶 3 天量结算，日期照常推进 10 天
        val r = DefenseClock.sync(s, t0 + day * 10)
        assertEquals(11, s.calendarDay)
        assertEquals(10L, r.elapsedDays)
        val expectedJade = (perHour.jade * DefenseConfig.DAY_PRODUCTION_HOURS *
            DefenseConfig.OFFLINE_PRODUCTION_CAP_DAYS).toInt()
        assertEquals(expectedJade, r.gained.jade)
        assertEquals(before.jade + expectedJade, s.resources.jade)
        // 在线流逝 1 天：按 1 天量结算
        val r2 = DefenseClock.sync(s, t0 + day * 11)
        assertEquals(1L, r2.elapsedDays)
        assertEquals(
            (perHour.jade * DefenseConfig.DAY_PRODUCTION_HOURS).toInt(), r2.gained.jade
        )
        // 同一天内重复同步不重复结算
        val r3 = DefenseClock.sync(s, t0 + day * 11 + 60 * min)
        assertEquals(0L, r3.elapsedDays)
        assertEquals(0, r3.gained.jade)
    }

    @Test
    fun defended_and_active_festivals_not_requeued() {
        val s = startedState()
        DefenseClock.sync(s, t0 + day * 4) // 元宵排队
        assertEquals(listOf(105), s.pendingDefenseKeys)
        // 发动后（从队列取出、active 中）同步不重复排队
        s.pendingDefenseKeys.remove(105)
        DefenseClock.sync(s, t0 + day * 4 + 60 * min, activeDefenseKey = 105)
        assertTrue(s.pendingDefenseKeys.isEmpty())
        // App 中途被杀（无 active）：重新排队补打
        DefenseClock.sync(s, t0 + day * 4 + 120 * min)
        assertEquals(listOf(105), s.pendingDefenseKeys)
        // 守住后永不再排
        s.defendedKeys.add(105)
        s.pendingDefenseKeys.clear()
        DefenseClock.sync(s, t0 + day * 6)
        assertTrue(s.pendingDefenseKeys.isEmpty())
    }

    // ---------------- 时间倒流 ----------------

    @Test
    fun clock_rollback_does_not_regress_date() {
        val s = startedState()
        DefenseClock.sync(s, t0 + day * 3) // 第 4 天
        assertEquals(4, s.calendarDay)
        // 系统时间倒流 2 天：日期不回退，锚点同量前移
        DefenseClock.sync(s, t0 + day * 1)
        assertEquals(4, s.calendarDay)
        assertEquals(t0 - day * 2, s.clockAnchorEpochMs)
        // 倒流后时间继续流逝：再过 1 天正常进第 5 天，元宵照常到点
        DefenseClock.sync(s, t0 + day * 2)
        assertEquals(5, s.calendarDay)
        assertEquals(listOf(105), s.pendingDefenseKeys)
    }

    // ---------------- 征兆窗口与预算锁定 ----------------

    @Test
    fun omen_windows_boundaries() {
        val s = startedState()
        val trigger = t0 + day * 4 // 元宵发动时刻
        // T-15 分钟前 1 秒：无征兆
        assertNull(DefenseClock.sync(s, trigger - 15 * min - 1000).omen)
        // T-15 分钟整：环境征兆开始，预算锁定
        val env = DefenseClock.sync(s, trigger - 15 * min)
        assertEquals(DefenseClock.OmenPhase.ENV, env.omen?.phase)
        assertEquals("yuanxiao", env.omen?.festival?.id)
        assertEquals(105, s.lockedWaveKey)
        assertTrue(s.lockedWaveBudget > 0f)
        // 环境征兆持续 10 秒：+9 秒仍在，+10 秒结束（两段之间安静）
        assertEquals(
            DefenseClock.OmenPhase.ENV,
            DefenseClock.sync(s, trigger - 15 * min + 9_000).omen?.phase
        )
        assertNull(DefenseClock.sync(s, trigger - 15 * min + 10_000).omen)
        assertNull(DefenseClock.sync(s, trigger - 10 * min).omen)
        // T-5 分钟整：地震征兆开始
        assertEquals(
            DefenseClock.OmenPhase.QUAKE,
            DefenseClock.sync(s, trigger - 5 * min).omen?.phase
        )
        assertEquals(
            DefenseClock.OmenPhase.QUAKE,
            DefenseClock.sync(s, trigger - 1000).omen?.phase
        )
        // 到点：征兆结束，兽潮排队发动
        val at = DefenseClock.sync(s, trigger)
        assertNull(at.omen)
        assertEquals(listOf(105), s.pendingDefenseKeys)
    }

    @Test
    fun expired_omen_skipped_when_opening_late() {
        val s = startedState()
        val trigger = t0 + day * 4
        // T-14 分钟才打开：环境征兆已过期，不补播
        assertNull(DefenseClock.sync(s, trigger - 14 * min).omen)
        // T-3 分钟打开：地震段进行中，正常显示
        assertEquals(
            DefenseClock.OmenPhase.QUAKE,
            DefenseClock.sync(s, trigger - 3 * min).omen?.phase
        )
        // 完全离线错过：打开即排队，无征兆
        val s2 = startedState()
        val r = DefenseClock.sync(s2, trigger + 60 * min)
        assertNull(r.omen)
        assertEquals(listOf(105), s2.pendingDefenseKeys)
    }

    @Test
    fun zhongyuan_omen_longer_and_darker() {
        val zhongyuan = DefenseConfig.festivalById("zhongyuan")!!
        val yuanxiao = DefenseConfig.festivalById("yuanxiao")!!
        val chuxi = DefenseConfig.festivalById("chuxi")!!
        assertTrue(zhongyuan.omenEnvDurationMs > yuanxiao.omenEnvDurationMs)
        assertTrue(zhongyuan.omenDarkness > yuanxiao.omenDarkness)
        assertEquals(DefenseConfig.OmenKind.GHOST_GATE, zhongyuan.omenKind)
        // 除夕抖屏最强
        assertEquals(
            DefenseConfig.FESTIVALS.maxOf { it.quakeAmplitudeDp }, chuxi.quakeAmplitudeDp, 0.001f
        )
        // 每节日征兆变体齐全且文案不含倒计时
        assertEquals(9, DefenseConfig.FESTIVALS.map { it.omenKind }.toSet().size)
        for (f in DefenseConfig.FESTIVALS) {
            assertFalse(f.omenCaption.contains("分钟"))
            assertFalse(f.quakeCaption.contains("分钟"))
        }
    }

    @Test
    fun quake_burst_intermittent() {
        val s = startedState()
        val trigger = t0 + day * 4
        val omen = DefenseClock.sync(s, trigger - 5 * min).omen!!
        val start = trigger - 5 * min
        // 每 10 秒周期前 4 秒抖动、后段平静
        assertTrue(DefenseClock.quakeBurstActive(omen, start))
        assertTrue(DefenseClock.quakeBurstActive(omen, start + 3_999))
        assertFalse(DefenseClock.quakeBurstActive(omen, start + 4_000))
        assertFalse(DefenseClock.quakeBurstActive(omen, start + 9_999))
        assertTrue(DefenseClock.quakeBurstActive(omen, start + 10_000))
        // 环境段不抖
        val envOmen = DefenseClock.OmenState(omen.instance, DefenseClock.OmenPhase.ENV, start)
        assertFalse(DefenseClock.quakeBurstActive(envOmen, start))
    }

    @Test
    fun budget_locked_at_omen_not_relocked() {
        val s = startedState()
        val trigger = t0 + day * 4
        DefenseClock.sync(s, trigger - 15 * min)
        val locked = s.lockedWaveBudget
        assertTrue(locked > 0f)
        // 征兆后拆塔/变强都不改锁定值
        s.buildings.clear()
        DefenseClock.sync(s, trigger - 5 * min)
        assertEquals(locked, s.lockedWaveBudget, 0.001f)
        val inst = DefenseClock.instanceOfKey(s, 105)!!
        assertEquals(locked, DefenseClock.budgetFor(s, inst), 0.001f)
    }

    @Test
    fun budget_locked_at_launch_when_omen_missed_offline() {
        val s = startedState()
        // 离线错过征兆与发动时刻：打开排队，未锁定
        DefenseClock.sync(s, t0 + day * 6)
        assertEquals(listOf(105), s.pendingDefenseKeys)
        assertEquals(0, s.lockedWaveKey)
        // 发动时按当时状态锁定
        val inst = DefenseClock.peekQueue(s)!!
        val budget = DefenseClock.budgetFor(s, inst)
        assertTrue(budget > 0f)
        assertEquals(105, s.lockedWaveKey)
        assertEquals(
            DefenseConfig.waveBudget(s, inst.festival, inst.year), budget, 0.001f
        )
    }

    // ---------------- 旧档迁移 ----------------

    @Test
    fun migration_from_manual_save_keeps_date_and_defended() {
        // 手动推进版旧档：第 2 年第 20 天，上次守住清明（第 2 年第 10 天），无时钟锚点
        val s = newState()
        s.calendarYear = 2
        s.calendarDay = 20
        s.lastDefendedKey = 210
        val now = t0 + 12345L
        val r = DefenseClock.sync(s, now)
        assertTrue(r.migrated)
        assertEquals(now, s.clockAnchorEpochMs)
        assertEquals(2, s.calendarYear)
        assertEquals(20, s.calendarDay)
        // 已过去的节日不补打，队列为空
        assertTrue(s.pendingDefenseKeys.isEmpty())
        assertTrue(210 in s.defendedKeys)
        // 之后自动计时：3 个真实日后中元（第 23 天）锚点时刻发动
        DefenseClock.sync(s, now + day * 3 - 1000)
        assertTrue(s.pendingDefenseKeys.isEmpty())
        DefenseClock.sync(s, now + day * 3)
        assertEquals(23, s.calendarDay)
        assertEquals(listOf(223), s.pendingDefenseKeys)
    }

    @Test
    fun migration_on_festival_day_queues_immediately() {
        // 旧档停在节日当天未迎战：迁移后立即排队发动
        val s = newState()
        s.calendarYear = 1
        s.calendarDay = 23
        s.lastDefendedKey = 119
        DefenseClock.sync(s, t0)
        assertEquals(listOf(123), s.pendingDefenseKeys)
        // 旧档节日当天已守住：不重复发动
        val s2 = newState()
        s2.calendarYear = 1
        s2.calendarDay = 23
        s2.lastDefendedKey = 123
        DefenseClock.sync(s2, t0)
        assertTrue(s2.pendingDefenseKeys.isEmpty())
    }

    @Test
    fun migration_keeps_old_locked_budget() {
        // 旧档预兆日已锁定明天中元的预算
        val s = newState()
        s.calendarYear = 1
        s.calendarDay = 22
        s.lockedWaveFestival = "zhongyuan"
        s.lockedWaveBudget = 777f
        DefenseClock.sync(s, t0)
        assertEquals(123, s.lockedWaveKey)
        assertEquals(777f, s.lockedWaveBudget, 0.001f)
        // 到点发动时沿用旧锁定值
        DefenseClock.sync(s, t0 + day)
        val inst = DefenseClock.peekQueue(s)!!
        assertEquals(777f, DefenseClock.budgetFor(s, inst), 0.001f)
    }

    // ---------------- 重开与结算 ----------------

    @Test
    fun restart_resets_clock_anchor() {
        val old = startedState()
        DefenseClock.sync(old, t0 + day * 30)
        assertTrue(old.pendingDefenseKeys.isNotEmpty())
        val restartAt = t0 + day * 31 + 999L
        val s = DefenseFlow.buildRestartState(old, seed = 1L, now = restartAt)
        assertEquals(1, s.calendarYear)
        assertEquals(1, s.calendarDay)
        assertEquals(restartAt, s.clockAnchorEpochMs)
        assertEquals(0L, s.clockAnchorDayIndex)
        assertTrue(s.pendingDefenseKeys.isEmpty())
        assertTrue(s.defendedKeys.isEmpty())
        assertEquals(0, s.lockedWaveKey)
        // 重开后 4 个真实日元宵发动
        DefenseClock.sync(s, restartAt + day * 4)
        assertEquals(listOf(105), s.pendingDefenseKeys)
    }

    @Test
    fun victory_marks_defended_and_clears_only_own_lock() {
        val s = startedState()
        DefenseClock.sync(s, t0 + day * 22) // 离线排队 5 场至中元
        assertEquals(5, s.pendingDefenseKeys.size)
        // 为下一场（中秋）预先锁定预算不应被本场结算清掉
        s.lockedWaveKey = 128
        s.lockedWaveFestival = "zhongqiu"
        s.lockedWaveBudget = 555f
        val result = DefenseEngine.DefenseResult(
            won = true, destroyedUids = emptyList(), destroyedTypes = emptyList(),
            guardDeaths = 0, survivors = emptyMap(), enemiesKilled = 3,
            reward = com.shanhai.tribe.core.model.Resources(10, 0, 0), timeLeft = 100f
        )
        DefenseFlow.applyVictory(s, result, festivalKey = 105)
        assertTrue(105 in s.defendedKeys)
        assertEquals(105, s.lastDefendedKey)
        assertEquals(listOf(110, 115, 119, 123), s.pendingDefenseKeys)
        assertEquals(555f, s.lockedWaveBudget, 0.001f)
        // 结算锁定对象本身时清除锁定
        DefenseFlow.applyVictory(s, result, festivalKey = 128)
        assertEquals(0, s.lockedWaveKey)
        assertEquals(0f, s.lockedWaveBudget, 0.001f)
        assertNotNull(DefenseClock.peekQueue(s))
    }
}
