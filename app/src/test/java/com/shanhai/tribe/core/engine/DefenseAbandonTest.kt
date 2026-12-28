package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.model.BeastType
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
 * 兽潮进行时中断（v2.0 断点保护限 3 次：暂停保留重新发动；
 * 保护用尽才判负重开保留 20%）：防守开始写标记落盘、正常结算后清除；
 * 切后台同进程返回不判负；无标记（含旧档）正常。
 * 存档 JSON 往返需 org.json 真实现，JVM 单测以状态字段模拟读档结果。
 */
class DefenseAbandonTest {

    private val day = DefenseConfig.DAY_ONLINE_MS

    private fun victoryResult() = DefenseEngine.DefenseResult(
        won = true, destroyedUids = emptyList(), destroyedTypes = emptyList(),
        guardDeaths = 0, survivors = emptyMap(), enemiesKilled = 3,
        reward = Resources(10, 0, 0), timeLeft = 100f
    )

    /** 富裕的进行中状态：中元（第 31 天，v5.0）兽潮已开始，队列里还有中秋未开始 */
    private fun inProgressState(): PlayerState {
        val s = SaveManager.newGame()
        s.resources = Resources(1000, 500, 200)
        s.beast(BeastType.NINE_TAIL_FOX).level = 10
        s.calendarYear = 1
        s.calendarDay = 31
        s.clockOnlineMs = day * 30
        s.clockMaxDayIndex = 30
        s.lastProductionDayIndex = 30
        s.pendingDefenseKeys = mutableListOf(135)
        DefenseFlow.markDefenseStarted(s, 131)
        return s
    }

    @Test
    fun marker_written_on_start_and_cleared_on_victory() {
        val s = SaveManager.newGame()
        assertEquals(0, s.defenseInProgressKey)
        DefenseClock.advance(s, day * 3) // 元宵到点排队
        assertEquals(listOf(104), s.pendingDefenseKeys)
        // 防守真正开始：出队 + 写标记（GameStore 随即落盘）
        s.pendingDefenseKeys.remove(104)
        DefenseFlow.markDefenseStarted(s, 104)
        assertEquals(104, s.defenseInProgressKey)
        // 守住正常结算：标记清除，之后退出不判负
        DefenseFlow.applyVictory(s, victoryResult(), festivalKey = 104)
        assertEquals(0, s.defenseInProgressKey)
        assertNull(DefenseFlow.checkAbandonedDefense(s, seed = 1L))
    }

    @Test
    fun startup_with_marker_judges_defeat_and_restarts_20pct() {
        val s = inProgressState()
        s.defenseBreakpointsUsed = 3 // v2.0 断点保护已用尽
        // 模拟进程被杀后重进：新进程读档（标记未清除）→ 启动判定
        val abandoned = DefenseFlow.checkAbandonedDefense(s, seed = 42L)
        assertNotNull(abandoned)
        abandoned!!
        assertEquals(131, abandoned.festivalKey)
        val r = abandoned.restartState
        // 保留 20%：资源 / 建筑座数 / 兵种等级，与大殿倒同一流程
        assertEquals(Resources(200, 100, 40), r.resources)
        // newGame 共 5 座建筑（含大殿），候选 4 座 → 保留 round(4*0.2)=1 座待放置
        assertEquals(1, r.pendingBuildings.size)
        assertEquals(10, r.beast(BeastType.NINE_TAIL_FOX).level) // v5.0 保存等级保留、门控压制
        // 重开状态：标记清除、队列清空（未开始的中秋随重开清空）、日历回正月初一
        assertEquals(0, r.defenseInProgressKey)
        assertTrue(r.pendingDefenseKeys.isEmpty())
        assertEquals(1, r.calendarYear)
        assertEquals(1, r.calendarDay)
        assertEquals(0L, r.clockOnlineMs)
        // 提示文案：写明离场陷落与节日，不写倒计时
        assertTrue(abandoned.message.contains("兽潮未退便离场，部落已陷落"))
        assertTrue(abandoned.message.contains("中元"))
        assertFalse(abandoned.message.contains("分钟"))
        // 重开落盘后再启动不重复判负
        assertNull(DefenseFlow.checkAbandonedDefense(r, seed = 43L))
    }

    @Test
    fun no_marker_normal_startup_queue_untouched() {
        val s = SaveManager.newGame()
        s.pendingDefenseKeys = mutableListOf(104)
        // 无标记（正常退出/旧档缺失字段取 0）：不判负，队列中未开始兽潮不受影响
        assertEquals(0, PlayerState().defenseInProgressKey)
        assertNull(DefenseFlow.checkAbandonedDefense(s, seed = 1L))
        assertEquals(listOf(104), s.pendingDefenseKeys)
        assertEquals(Resources(1500, 1200, 300), s.resources)
    }

    @Test
    fun same_process_background_return_does_not_judge_or_requeue() {
        // 逻辑层模拟切后台同进程返回：store/防守战在内存中，
        // onPause 落盘、onResume 只做时钟同步（带 activeDefenseKey），不走启动判定
        val s = SaveManager.newGame()
        DefenseClock.advance(s, day * 3)
        s.pendingDefenseKeys.remove(104)
        DefenseFlow.markDefenseStarted(s, 104)
        // 切后台再回来：同步 + 继续累加在线时长
        DefenseClock.sync(s, activeDefenseKey = 104)
        DefenseClock.advance(s, 30 * 60_000L, activeDefenseKey = 104)
        // 不判负、不重复排队，标记保持（防守继续）
        assertEquals(104, s.defenseInProgressKey)
        assertFalse(104 in s.pendingDefenseKeys)
        // 打完守住后正常清除
        DefenseFlow.applyVictory(s, victoryResult(), festivalKey = 104)
        assertEquals(0, s.defenseInProgressKey)
    }

    @Test
    fun marker_present_never_requeues_for_replay() {
        // 与旧 activeDefenseKey 补打逻辑的冲突点：标记存在时即使同步不带
        // activeDefenseKey（新进程路径的防御层），也不得把该场重新排队补打
        val s = inProgressState()
        s.pendingDefenseKeys.clear()
        DefenseClock.sync(s)
        DefenseClock.advance(s, day)
        assertFalse(131 in s.pendingDefenseKeys)
        assertEquals(131, s.defenseInProgressKey)
    }

    @Test
    fun clear_only_own_marker() {
        val s = SaveManager.newGame()
        DefenseFlow.markDefenseStarted(s, 135)
        // 结算上一场（104）不得误清下一场已写入的标记
        DefenseFlow.clearDefenseInProgress(s, 104)
        assertEquals(135, s.defenseInProgressKey)
        DefenseFlow.applyVictory(s, victoryResult(), festivalKey = 104)
        assertEquals(135, s.defenseInProgressKey)
        DefenseFlow.clearDefenseInProgress(s, 135)
        assertEquals(0, s.defenseInProgressKey)
    }

    @Test
    fun defeat_settlement_screen_exit_still_judged() {
        // 大殿倒但尚未点「重开新局」就退出：标记未清（清除点在重开落盘），
        // 下次启动仍判负重开，不能靠退出结算屏逃掉失败
        val s = inProgressState()
        assertNotNull(DefenseFlow.checkAbandonedDefense(s, seed = 7L))
        // 点了重开新局则标记清除
        val r = DefenseFlow.buildRestartState(s, seed = 7L)
        assertEquals(0, r.defenseInProgressKey)
        assertNull(DefenseFlow.checkAbandonedDefense(r, seed = 8L))
    }

    @Test
    fun invalid_marker_key_still_judges_with_generic_message() {
        val s = SaveManager.newGame()
        s.resources = Resources(500, 500, 500)
        s.defenseInProgressKey = 999 // 非法节日键（存档损坏/未来版本）
        s.defenseBreakpointsUsed = 3
        val abandoned = DefenseFlow.checkAbandonedDefense(s, seed = 1L)
        assertNotNull(abandoned)
        assertTrue(abandoned!!.message.contains("兽潮未退便离场，部落已陷落"))
        assertEquals(Resources(100, 100, 100), abandoned.restartState.resources)
    }
}
