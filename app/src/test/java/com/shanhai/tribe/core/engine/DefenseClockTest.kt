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
    fun day_online_ms_is_two_hours() {
        assertEquals(2L * 60 * 60 * 1000, DefenseConfig.DAY_ONLINE_MS) // v2.0
        // 征兆只保留发动前 15 秒（T-15/T-5 分钟环境征兆已删除）
        assertEquals(15_000L, DefenseConfig.FINAL_OMEN_MS)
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
        DefenseClock.advance(s, day + hour)
        assertEquals(3, s.calendarDay)
        // 元宵第 4 天（v5.0）：累计在线满 3 个游戏日时发动
        val r = DefenseClock.advance(s, day - hour)
        assertEquals(4, s.calendarDay)
        assertEquals(listOf(104), s.pendingDefenseKeys)
        assertEquals("yuanxiao", r.newlyQueued.single().festival.id)
        assertEquals(day * 3, r.newlyQueued.single().triggerOnlineMs)
    }

    @Test
    fun pause_does_not_advance() {
        val s = startedState()
        // 累计在线到元宵（第 4 天）发动前 1 在线分钟
        DefenseClock.advance(s, day * 3 - min)
        assertEquals(3, s.calendarDay)
        assertTrue(s.pendingDefenseKeys.isEmpty())
        // 退出/后台暂停：不喂增量、反复同步，日期/队列全部冻结，不产生离线排队
        repeat(3) {
            val r = DefenseClock.sync(s)
            assertEquals(3, s.calendarDay)
            assertTrue(s.pendingDefenseKeys.isEmpty())
            assertTrue(r.newlyQueued.isEmpty())
        }
        // 零/负增量不推进、不回退
        DefenseClock.advance(s, 0L)
        DefenseClock.advance(s, -hour)
        assertEquals(day * 3 - min, s.clockOnlineMs)
        assertEquals(3, s.calendarDay)
        // 回来继续在线满最后 1 分钟：到点排队发动
        DefenseClock.advance(s, min)
        assertEquals(4, s.calendarDay)
        assertEquals(listOf(104), s.pendingDefenseKeys)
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
        // 第 2 年元宵（第 4 天）在累计在线 48 个游戏日时发动
        DefenseClock.advance(s, day * 3)
        assertEquals(2, s.calendarYear)
        assertEquals(4, s.calendarDay)
        assertTrue(204 in s.pendingDefenseKeys)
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
        // 一次在线推进 30 个游戏日（长时在线/尺度调小等跳变）：七场依次排队不丢弃（v5.0 日历）
        val r = DefenseClock.advance(s, day * 30)
        assertEquals(31, s.calendarDay)
        assertEquals(listOf(104, 108, 113, 117, 122, 126, 131), s.pendingDefenseKeys)
        assertEquals(
            listOf("yuanxiao", "qingming", "duanwu", "qixi", "dongzhi", "putong", "zhongyuan"),
            r.newlyQueued.map { it.festival.id }
        )
        // 重复同步不重复排队，暂停期间队列原样保留
        val again = DefenseClock.sync(s)
        assertTrue(again.newlyQueued.isEmpty())
        assertEquals(7, s.pendingDefenseKeys.size)
        // 队首为最早一场
        assertEquals(104, DefenseClock.peekQueue(s)?.key)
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
        DefenseClock.advance(s, day * 3) // 元宵排队
        assertEquals(listOf(104), s.pendingDefenseKeys)
        // 发动后（从队列取出、active 中）同步不重复排队
        s.pendingDefenseKeys.remove(104)
        DefenseClock.advance(s, hour, activeDefenseKey = 104)
        assertTrue(s.pendingDefenseKeys.isEmpty())
        // App 中途被杀（无 active）：下次打开重新排队补打
        DefenseClock.sync(s)
        assertEquals(listOf(104), s.pendingDefenseKeys)
        // 守住后永不再排
        s.defendedKeys.add(104)
        s.pendingDefenseKeys.clear()
        DefenseClock.advance(s, day * 2)
        assertTrue(s.pendingDefenseKeys.isEmpty())
    }

    @Test
    fun high_water_prevents_date_regress() {
        val s = startedState()
        DefenseClock.advance(s, day * 2) // 第 3 天
        assertEquals(3, s.calendarDay)
        // 累计在线被外部改小（如日后调大 DAY_ONLINE_MS 后旧累计映射到更早日期）：
        // 日期不回退，累计时长补到高水位那天开始处
        s.clockOnlineMs = day
        DefenseClock.sync(s)
        assertEquals(3, s.calendarDay)
        assertEquals(day * 2, s.clockOnlineMs)
        // 之后继续在线正常进第 4 天，元宵照常到点
        DefenseClock.advance(s, day)
        assertEquals(4, s.calendarDay)
        assertEquals(listOf(104), s.pendingDefenseKeys)
    }

    // ---------------- 征兆时序与预算锁定 ----------------

    @Test
    fun omen_timing_earthquake_then_wait_then_video() {
        // 发动前 15 秒：先地震 2 秒，正常画面等待，最后 4 秒过场视频，结束开打
        assertEquals(15_000L, DefenseConfig.FINAL_OMEN_MS)
        assertEquals(2_000L, DefenseConfig.OMEN_QUAKE_MS)
        assertEquals(4_000L, DefenseConfig.OMEN_VIDEO_MS)
        assertTrue(DefenseConfig.OMEN_QUAKE_MS + DefenseConfig.OMEN_VIDEO_MS < DefenseConfig.FINAL_OMEN_MS)
        // 八节日视频映射；中元动态环境层、普通兽潮仅地震，均无视频
        assertEquals(
            DefenseConfig.FESTIVALS.filter { it.hasOmenVideo }.map { it.id }.toSet(),
            DefenseConfig.OMEN_VIDEO_ASSETS.keys
        )
        for (f in DefenseConfig.FESTIVALS.filter { it.hasOmenVideo }) {
            assertEquals("video/${f.id}_omen.mp4", DefenseConfig.OMEN_VIDEO_ASSETS[f.id])
        }
        assertNull(DefenseConfig.OMEN_VIDEO_ASSETS["putong"])
    }

    @Test
    fun quake_amplitude_by_festival() {
        val byId = DefenseConfig.FESTIVALS.associateBy { it.id }
        // 除夕抖屏最强，其次中元、重阳；元宵最轻
        assertEquals(DefenseConfig.FESTIVALS.maxOf { it.quakeAmplitudeDp },
            byId.getValue("chuxi").quakeAmplitudeDp, 0.001f)
        assertTrue(byId.getValue("chuxi").quakeAmplitudeDp > byId.getValue("zhongyuan").quakeAmplitudeDp)
        assertTrue(byId.getValue("zhongyuan").quakeAmplitudeDp > byId.getValue("chongyang").quakeAmplitudeDp)
        assertTrue(byId.getValue("chongyang").quakeAmplitudeDp > byId.getValue("yuanxiao").quakeAmplitudeDp)
        assertTrue(DefenseConfig.FESTIVALS.all { it.quakeAmplitudeDp > 0f })
    }

    @Test
    fun budget_locked_at_final_omen_not_relocked() {
        val s = startedState()
        val inst = DefenseClock.instanceOfKey(104)!!
        DefenseClock.lockBudget(s, inst)
        val locked = s.lockedWaveBudget
        assertTrue(locked > 0f)
        // 锁定后拆塔/变强都不改锁定值，重复锁定不重算
        s.buildings.clear()
        DefenseClock.lockBudget(s, inst)
        assertEquals(locked, s.lockedWaveBudget, 0.001f)
        assertEquals(locked, DefenseClock.budgetFor(s, inst), 0.001f)
    }

    @Test
    fun budget_locked_at_launch_when_omen_missed() {
        val s = startedState()
        // 在线跳变越过征兆与发动时刻：排队，未锁定
        DefenseClock.advance(s, day * 5)
        assertEquals(listOf(104), s.pendingDefenseKeys)
        assertEquals(0, s.lockedWaveKey)
        // 发动时按当时状态锁定
        val inst = DefenseClock.peekQueue(s)!!
        val budget = DefenseClock.budgetFor(s, inst)
        assertTrue(budget > 0f)
        assertEquals(104, s.lockedWaveKey)
        assertEquals(
            DefenseConfig.waveBudget(s, inst.festival, inst.year), budget, 0.001f
        )
    }

    // ---------------- 旧档迁移 ----------------

    @Test
    fun migration_from_v4_anchor_save_keeps_date_defended_and_queue() {
        // v4 锚点版旧档：第 2 年第 20 天，旧键已守住清明（210→208），七夕（219→217）已排队未打。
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
        assertEquals(listOf(217), s.pendingDefenseKeys) // 旧键 219 迁移为新日 217
        assertTrue(r.newlyQueued.isEmpty())
        assertTrue(208 in s.defendedKeys) // 旧键 210 迁移为 208
        // 之后按累计在线推进：再在线 2 个游戏日冬至（第 22 天）到点，排在七夕之后
        DefenseClock.advance(s, day * 2 - 1000)
        assertEquals(listOf(217), s.pendingDefenseKeys)
        DefenseClock.advance(s, 1000)
        assertEquals(22, s.calendarDay)
        assertEquals(listOf(217, 222), s.pendingDefenseKeys)
    }

    @Test
    fun migration_on_festival_day_queues_immediately() {
        // 旧档停在节日当天未迎战：迁移后立即排队发动（触发时刻即当天起点）
        val s = oldSaveState(1, 31) // v5.0 中元第 31 天
        s.lastDefendedKey = 119 // 旧七夕键迁移为 117
        DefenseClock.sync(s)
        assertEquals(listOf(131), s.pendingDefenseKeys)
        assertEquals(30L * day, s.clockOnlineMs)
        // 旧档节日当天已守住（旧中元键 123 迁移为 131）：不重复发动
        val s2 = oldSaveState(1, 31)
        s2.lastDefendedKey = 123
        DefenseClock.sync(s2)
        assertTrue(s2.pendingDefenseKeys.isEmpty())
        // 旧档节日当天已在队列（旧键 123）：迁移保留队列，不重复排
        val s3 = oldSaveState(1, 31)
        s3.pendingDefenseKeys.add(123)
        val r3 = DefenseClock.sync(s3)
        assertEquals(listOf(131), s3.pendingDefenseKeys)
        assertTrue(r3.newlyQueued.isEmpty())
    }

    @Test
    fun migration_keeps_locked_budget() {
        // v4 旧档已锁定中元预算且已排队：迁移后沿用
        val s = oldSaveState(1, 31)
        s.pendingDefenseKeys.add(123) // 旧中元键迁移为 131
        s.lockedWaveKey = 123
        s.lockedWaveFestival = "zhongyuan"
        s.lockedWaveBudget = 777f
        DefenseClock.sync(s)
        val inst = DefenseClock.peekQueue(s)!!
        assertEquals(777f, DefenseClock.budgetFor(s, inst), 0.001f)

        // v3 手动版旧档预兆日已锁定明天中元的预算（无节日键）：迁移补键后沿用
        val s2 = oldSaveState(1, 30)
        s2.lockedWaveFestival = "zhongyuan"
        s2.lockedWaveBudget = 777f
        DefenseClock.sync(s2)
        assertEquals(131, s2.lockedWaveKey)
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
        // 重开后累计在线 3 个游戏日元宵发动；暂停期间不推进
        DefenseClock.sync(s)
        assertEquals(1, s.calendarDay)
        DefenseClock.advance(s, day * 3)
        assertEquals(listOf(104), s.pendingDefenseKeys)
    }

    @Test
    fun victory_marks_defended_and_clears_only_own_lock() {
        val s = startedState()
        DefenseClock.advance(s, day * 30) // 排队 7 场至中元
        assertEquals(7, s.pendingDefenseKeys.size)
        // 为下一场（中秋）预先锁定预算不应被本场结算清掉
        s.lockedWaveKey = 135
        s.lockedWaveFestival = "zhongqiu"
        s.lockedWaveBudget = 555f
        val result = DefenseEngine.DefenseResult(
            won = true, destroyedUids = emptyList(), destroyedTypes = emptyList(),
            guardDeaths = 0, survivors = emptyMap(), enemiesKilled = 3,
            reward = Resources(10, 0, 0), timeLeft = 100f
        )
        DefenseFlow.applyVictory(s, result, festivalKey = 104)
        assertTrue(104 in s.defendedKeys)
        assertEquals(104, s.lastDefendedKey)
        assertEquals(listOf(108, 113, 117, 122, 126, 131), s.pendingDefenseKeys)
        assertEquals(555f, s.lockedWaveBudget, 0.001f)
        // 结算锁定对象本身时清除锁定
        DefenseFlow.applyVictory(s, result, festivalKey = 135)
        assertEquals(0, s.lockedWaveKey)
        assertEquals(0f, s.lockedWaveBudget, 0.001f)
        assertNotNull(DefenseClock.peekQueue(s))
    }
}
