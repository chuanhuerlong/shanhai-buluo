package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 累计在线时钟：1 游戏日 = 6 小时累计前台在线时长，退出/后台暂停。
 * 日期由累计在线毫秒推导，兽潮到点排队自动发动、T-15/T-5 在线分钟征兆窗口、
 * 暂停不推进、旧档（v4 锚点版/v3 手动版）迁移。全部用注入的在线增量验证，不真等。
 */
class DefenseClockTest {

    private val day = DefenseConfig.DAY_ONLINE_MS
    private val min = 60_000L
    private val hour = 60 * min

    private fun newState(): PlayerState = SaveManager.newGame()

    /** 新档：第 1 年正月初一，累计在线 0 */
    private fun startedState(): PlayerState {
        val s = newState()
        val r = DefenseClock.sync(s)
        assertFalse(r.migrated)
        assertEquals(0L, s.clockOnlineMs)
        assertEquals(1, s.calendarYear)
        assertEquals(1, s.calendarDay)
        return s
    }

    /** 模拟旧档：无累计在线时长字段（v4 锚点版/v3 手动版读入后的状态） */
    private fun oldSaveState(year: Int, dayOfYear: Int): PlayerState {
        val s = newState()
        s.clockOnlineMs = -1L
        s.calendarYear = year
        s.calendarDay = dayOfYear
        s.clockMaxDayIndex = DefenseClock.dayIndexOf(year, dayOfYear)
        s.lastProductionDayIndex = DefenseClock.dayIndexOf(year, dayOfYear)
        return s
    }

    // ---------------- 时钟推导 ----------------

    @Test
    fun day_online_ms_is_six_hours() {
        assertEquals(6L * 60 * 60 * 1000, DefenseConfig.DAY_ONLINE_MS)
        assertEquals(15L * 60 * 1000, DefenseConfig.OMEN_ENV_LEAD_MS)
        assertEquals(5L * 60 * 1000, DefenseConfig.OMEN_QUAKE_LEAD_MS)
    }

    @Test
    fun elapsed_online_derives_date() {
        val s = startedState()
        // 累计在线不足 6 小时不进日
        DefenseClock.advance(s, day - min)
        assertEquals(1, s.calendarYear)
        assertEquals(1, s.calendarDay)
        // 累计满 6 小时进第 2 天
        DefenseClock.advance(s, min)
        assertEquals(2, s.calendarDay)
        DefenseClock.advance(s, day * 2 + hour)
        assertEquals(4, s.calendarDay)
        // 元宵第 5 天：累计在线满 4 个游戏日（24 小时在线）时发动
        val r = DefenseClock.advance(s, day - hour)
        assertEquals(5, s.calendarDay)
        assertEquals(listOf(105), s.pendingDefenseKeys)
        assertEquals("yuanxiao", r.newlyQueued.single().festival.id)
        assertEquals(day * 4, r.newlyQueued.single().triggerOnlineMs)
    }

    @Test
    fun pause_does_not_advance() {
        val s = startedState()
        // 累计在线到元宵发动前 1 在线分钟（地震征兆段）
        DefenseClock.advance(s, day * 4 - min)
        assertEquals(4, s.calendarDay)
        assertTrue(s.pendingDefenseKeys.isEmpty())
        // 退出/后台暂停：不喂增量、反复同步，日期/队列/征兆全部冻结，不产生离线排队
        repeat(3) {
            val r = DefenseClock.sync(s)
            assertEquals(4, s.calendarDay)
            assertTrue(s.pendingDefenseKeys.isEmpty())
            assertTrue(r.newlyQueued.isEmpty())
            assertEquals(DefenseClock.OmenPhase.QUAKE, r.omen?.phase)
            assertEquals(day * 4 - 5 * min, r.omen?.phaseStartOnlineMs)
        }
        // 零/负增量不推进、不回退
        DefenseClock.advance(s, 0L)
        DefenseClock.advance(s, -hour)
        assertEquals(day * 4 - min, s.clockOnlineMs)
        assertEquals(4, s.calendarDay)
        // 回来继续在线满最后 1 分钟：到点排队发动
        DefenseClock.advance(s, min)
        assertEquals(5, s.calendarDay)
        assertEquals(listOf(105), s.pendingDefenseKeys)
    }

    @Test
    fun cross_year_rollover() {
        val s = startedState()
        // 第 45 天除夕到点排队
        DefenseClock.advance(s, day * 44)
        assertEquals(1, s.calendarYear)
        assertEquals(45, s.calendarDay)
        assertTrue(145 in s.pendingDefenseKeys)
        // 再在线一个游戏日进入第 2 年正月初一
        DefenseClock.advance(s, day)
        assertEquals(2, s.calendarYear)
        assertEquals(1, s.calendarDay)
        // 第 2 年元宵在累计在线 49 个游戏日时发动
        DefenseClock.advance(s, day * 4)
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
        assertEquals(4L, DefenseClock.dayIndexAt(day * 4 + hour))
    }

    // ---------------- 到期排队与产出 ----------------

    @Test
    fun multiple_festivals_queue_in_order_when_online_jumps() {
        val s = startedState()
        // 一次在线推进 22 个游戏日（长时在线/尺度调小等跳变）：五场依次排队不丢弃
        val r = DefenseClock.advance(s, day * 22)
        assertEquals(23, s.calendarDay)
        assertEquals(listOf(105, 110, 115, 119, 123), s.pendingDefenseKeys)
        assertEquals(
            listOf("yuanxiao", "qingming", "duanwu", "qixi", "zhongyuan"),
            r.newlyQueued.map { it.festival.id }
        )
        // 重复同步不重复排队，暂停期间队列原样保留
        val again = DefenseClock.sync(s)
        assertTrue(again.newlyQueued.isEmpty())
        assertEquals(5, s.pendingDefenseKeys.size)
        // 队首为最早一场
        assertEquals(105, DefenseClock.peekQueue(s)?.key)
    }

    @Test
    fun production_settled_by_online_days_capped() {
        val s = startedState()
        val perHour = EconomyEngine.productionPerHour(s)
        assertTrue(perHour.jade > 0)
        s.resources = Resources(0, 0, 0) // 避开仓储上限
        // 一次跳变 10 个游戏日：产出只按封顶 3 天量结算，日期照常推进
        val r = DefenseClock.advance(s, day * 10)
        assertEquals(11, s.calendarDay)
        assertEquals(10L, r.elapsedDays)
        val expectedJade = (perHour.jade * DefenseConfig.DAY_PRODUCTION_HOURS *
            DefenseConfig.PRODUCTION_SETTLE_CAP_DAYS).toInt()
        assertEquals(expectedJade, r.gained.jade)
        assertEquals(expectedJade, s.resources.jade)
        // 正常在线流逝 1 个游戏日：按 1 天量结算
        val r2 = DefenseClock.advance(s, day)
        assertEquals(1L, r2.elapsedDays)
        assertEquals(
            (perHour.jade * DefenseConfig.DAY_PRODUCTION_HOURS).toInt(), r2.gained.jade
        )
        // 暂停/同一天内重复同步不重复结算、不产出
        val r3 = DefenseClock.sync(s)
        assertEquals(0L, r3.elapsedDays)
        assertEquals(0, r3.gained.jade)
        val r4 = DefenseClock.advance(s, hour)
        assertEquals(0L, r4.elapsedDays)
        assertEquals(0, r4.gained.jade)
    }

    @Test
    fun defended_and_active_festivals_not_requeued() {
        val s = startedState()
        DefenseClock.advance(s, day * 4) // 元宵排队
        assertEquals(listOf(105), s.pendingDefenseKeys)
        // 发动后（从队列取出、active 中）同步不重复排队
        s.pendingDefenseKeys.remove(105)
        DefenseClock.advance(s, hour, activeDefenseKey = 105)
        assertTrue(s.pendingDefenseKeys.isEmpty())
        // App 中途被杀（无 active）：下次打开重新排队补打
        DefenseClock.sync(s)
        assertEquals(listOf(105), s.pendingDefenseKeys)
        // 守住后永不再排
        s.defendedKeys.add(105)
        s.pendingDefenseKeys.clear()
        DefenseClock.advance(s, day * 2)
        assertTrue(s.pendingDefenseKeys.isEmpty())
    }

    @Test
    fun high_water_prevents_date_regress() {
        val s = startedState()
        DefenseClock.advance(s, day * 3) // 第 4 天
        assertEquals(4, s.calendarDay)
        // 累计在线被外部改小（如日后调大 DAY_ONLINE_MS 后旧累计映射到更早日期）：
        // 日期不回退，累计时长补到高水位那天开始处
        s.clockOnlineMs = day
        DefenseClock.sync(s)
        assertEquals(4, s.calendarDay)
        assertEquals(day * 3, s.clockOnlineMs)
        // 之后继续在线正常进第 5 天，元宵照常到点
        DefenseClock.advance(s, day)
        assertEquals(5, s.calendarDay)
        assertEquals(listOf(105), s.pendingDefenseKeys)
    }

    // ---------------- 征兆窗口与预算锁定（在线时钟） ----------------

    @Test
    fun omen_windows_boundaries() {
        val s = startedState()
        val trigger = day * 4 // 元宵发动累计在线时刻
        // T-15 在线分钟前 1 秒：无征兆
        assertNull(DefenseClock.advance(s, trigger - 15 * min - 1000).omen)
        // T-15 在线分钟整：环境征兆开始，预算锁定
        val env = DefenseClock.advance(s, 1000)
        assertEquals(DefenseClock.OmenPhase.ENV, env.omen?.phase)
        assertEquals("yuanxiao", env.omen?.festival?.id)
        assertEquals(trigger - 15 * min, env.omen?.phaseStartOnlineMs)
        assertEquals(105, s.lockedWaveKey)
        assertTrue(s.lockedWaveBudget > 0f)
        // 环境征兆持续 10 秒：+9 秒仍在，+10 秒结束（两段之间安静）
        assertEquals(
            DefenseClock.OmenPhase.ENV,
            DefenseClock.advance(s, 9_000).omen?.phase
        )
        assertNull(DefenseClock.advance(s, 1_000).omen)
        assertNull(DefenseClock.advance(s, 5 * min - 10_000).omen) // T-10 分钟
        // T-5 在线分钟整：地震征兆开始
        assertEquals(
            DefenseClock.OmenPhase.QUAKE,
            DefenseClock.advance(s, 5 * min).omen?.phase
        )
        assertEquals(
            DefenseClock.OmenPhase.QUAKE,
            DefenseClock.advance(s, 5 * min - 1000).omen?.phase
        )
        // 到点：征兆结束，兽潮排队发动
        val at = DefenseClock.advance(s, 1000)
        assertNull(at.omen)
        assertEquals(listOf(105), s.pendingDefenseKeys)
    }

    @Test
    fun omen_freezes_during_pause_and_expired_skipped() {
        val s = startedState()
        val trigger = day * 4
        // 在线到环境征兆开始后 5 秒，退出暂停：征兆冻结不消失、不推进
        DefenseClock.advance(s, trigger - 15 * min + 5_000)
        repeat(3) {
            val r = DefenseClock.sync(s)
            assertEquals(DefenseClock.OmenPhase.ENV, r.omen?.phase)
            assertEquals(trigger - 15 * min, r.omen?.phaseStartOnlineMs)
        }
        // 回来再在线 5 秒，环境段满 10 秒结束
        assertNull(DefenseClock.advance(s, 5_000).omen)
        // T-14 分钟（环境段已过期）暂停再回来：不补播
        DefenseClock.advance(s, min - 10_000)
        assertNull(DefenseClock.sync(s).omen)
        // T-3 分钟：地震段进行中，正常显示
        assertEquals(
            DefenseClock.OmenPhase.QUAKE,
            DefenseClock.advance(s, 11 * min).omen?.phase
        )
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
        val trigger = day * 4
        val omen = DefenseClock.advance(s, trigger - 5 * min).omen!!
        val start = trigger - 5 * min
        // 每 10 在线秒周期前 4 秒抖动、后段平静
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
        val trigger = day * 4
        DefenseClock.advance(s, trigger - 15 * min)
        val locked = s.lockedWaveBudget
        assertTrue(locked > 0f)
        // 征兆后拆塔/变强都不改锁定值
        s.buildings.clear()
        DefenseClock.advance(s, 10 * min)
        assertEquals(locked, s.lockedWaveBudget, 0.001f)
        val inst = DefenseClock.instanceOfKey(105)!!
        assertEquals(locked, DefenseClock.budgetFor(s, inst), 0.001f)
    }

    @Test
    fun budget_locked_at_launch_when_omen_missed() {
        val s = startedState()
        // 在线跳变越过征兆与发动时刻：排队，未锁定
        DefenseClock.advance(s, day * 6)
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
    fun migration_from_v4_anchor_save_keeps_date_defended_and_queue() {
        // v4 锚点版旧档：第 2 年第 20 天，已守住清明（210），七夕（219）已排队未打。
        // 迁移保留存档日期/年份/已打/队列，累计在线从第 20 天天序号起点开始计
        // （当天已过部分清零，离线按旧锚点应流逝的天数不结算、不补排）。
        val s = oldSaveState(2, 20)
        s.defendedKeys.addAll(listOf(105, 110, 115, 119, 123, 128, 133, 139, 145, 205, 210, 215))
        s.lastDefendedKey = 210
        s.pendingDefenseKeys.add(219)
        val idx = DefenseClock.dayIndexOf(2, 20)
        val r = DefenseClock.sync(s)
        assertTrue(r.migrated)
        assertEquals(idx * day, s.clockOnlineMs)
        assertEquals(2, s.calendarYear)
        assertEquals(20, s.calendarDay)
        // 队列保留且不重复排队，过去的节日不补打
        assertEquals(listOf(219), s.pendingDefenseKeys)
        assertTrue(r.newlyQueued.isEmpty())
        assertTrue(210 in s.defendedKeys)
        // 之后按累计在线推进：再在线 3 个游戏日中元（第 23 天）到点，排在七夕之后
        DefenseClock.advance(s, day * 3 - 1000)
        assertEquals(listOf(219), s.pendingDefenseKeys)
        DefenseClock.advance(s, 1000)
        assertEquals(23, s.calendarDay)
        assertEquals(listOf(219, 223), s.pendingDefenseKeys)
    }

    @Test
    fun migration_on_festival_day_queues_immediately() {
        // 旧档停在节日当天未迎战：迁移后立即排队发动（触发时刻即当天起点）
        val s = oldSaveState(1, 23)
        s.lastDefendedKey = 119
        DefenseClock.sync(s)
        assertEquals(listOf(123), s.pendingDefenseKeys)
        assertEquals(22L * day, s.clockOnlineMs)
        // 旧档节日当天已守住：不重复发动
        val s2 = oldSaveState(1, 23)
        s2.lastDefendedKey = 123
        DefenseClock.sync(s2)
        assertTrue(s2.pendingDefenseKeys.isEmpty())
        // 旧档节日当天已在队列（退出瞬间到期未打）：保留队列，不重复排
        val s3 = oldSaveState(1, 23)
        s3.pendingDefenseKeys.add(123)
        val r3 = DefenseClock.sync(s3)
        assertEquals(listOf(123), s3.pendingDefenseKeys)
        assertTrue(r3.newlyQueued.isEmpty())
    }

    @Test
    fun migration_keeps_locked_budget() {
        // v4 旧档已锁定中元预算且已排队：迁移后沿用
        val s = oldSaveState(1, 23)
        s.pendingDefenseKeys.add(123)
        s.lockedWaveKey = 123
        s.lockedWaveFestival = "zhongyuan"
        s.lockedWaveBudget = 777f
        DefenseClock.sync(s)
        val inst = DefenseClock.peekQueue(s)!!
        assertEquals(777f, DefenseClock.budgetFor(s, inst), 0.001f)

        // v3 手动版旧档预兆日已锁定明天中元的预算（无节日键）：迁移补键后沿用
        val s2 = oldSaveState(1, 22)
        s2.lockedWaveFestival = "zhongyuan"
        s2.lockedWaveBudget = 777f
        DefenseClock.sync(s2)
        assertEquals(123, s2.lockedWaveKey)
        assertEquals(777f, s2.lockedWaveBudget, 0.001f)
        DefenseClock.advance(s2, day)
        val inst2 = DefenseClock.peekQueue(s2)!!
        assertEquals(777f, DefenseClock.budgetFor(s2, inst2), 0.001f)
    }

    // ---------------- 重开与结算 ----------------

    @Test
    fun restart_resets_online_clock() {
        val old = startedState()
        DefenseClock.advance(old, day * 30)
        assertTrue(old.pendingDefenseKeys.isNotEmpty())
        val s = DefenseFlow.buildRestartState(old, seed = 1L)
        assertEquals(1, s.calendarYear)
        assertEquals(1, s.calendarDay)
        assertEquals(0L, s.clockOnlineMs)
        assertEquals(0L, s.clockMaxDayIndex)
        assertTrue(s.pendingDefenseKeys.isEmpty())
        assertTrue(s.defendedKeys.isEmpty())
        assertEquals(0, s.lockedWaveKey)
        // 重开后累计在线 4 个游戏日元宵发动；暂停期间不推进
        DefenseClock.sync(s)
        assertEquals(1, s.calendarDay)
        DefenseClock.advance(s, day * 4)
        assertEquals(listOf(105), s.pendingDefenseKeys)
    }

    @Test
    fun victory_marks_defended_and_clears_only_own_lock() {
        val s = startedState()
        DefenseClock.advance(s, day * 22) // 排队 5 场至中元
        assertEquals(5, s.pendingDefenseKeys.size)
        // 为下一场（中秋）预先锁定预算不应被本场结算清掉
        s.lockedWaveKey = 128
        s.lockedWaveFestival = "zhongqiu"
        s.lockedWaveBudget = 555f
        val result = DefenseEngine.DefenseResult(
            won = true, destroyedUids = emptyList(), destroyedTypes = emptyList(),
            guardDeaths = 0, survivors = emptyMap(), enemiesKilled = 3,
            reward = Resources(10, 0, 0), timeLeft = 100f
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
