package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PendingBuilding
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import kotlin.random.Random

/**
 * 防守结算与重开流程（纯逻辑，UI 只负责展示与触发）。
 *
 * 时间推进与兽潮排队在 [DefenseClock]：1 游戏日 = 1 真实日自动计时，
 * 兽潮到点直接发动、不用玩家同意。战力预算在 T-15 分钟征兆时锁定，
 * 之后临时拆塔/派兵出征都不减压；离线错过征兆则发动时锁定。
 *
 * - 守住：被摧毁建筑永久移除（花资源重建、等级清零），存活守卫返还异兽池，
 *   战死守卫永久消失，按预算发放奖励，该场记入已守住、队列中移除；
 * - 大殿被摧毁即防守失败，游戏重来：仅保留上一局 20% 资源、
 *   随机 20% 座建筑（不含大殿、等级保留、待放置）、兵种等级 20% 折算，
 *   时钟锚点重置为重开时刻、第 1 年正月初一。
 */
object DefenseFlow {

    fun defendedKey(year: Int, day: Int): Int = DefenseClock.defendedKey(year, day)

    /**
     * 守住结算：永久移除被摧毁建筑、返还存活守卫、发奖励、标记已守住。
     * [festivalKey] 为本场节日键（离线排队补打时日历可能已越过节日当天，
     * 不能用当前日期推导）；缺省按当前日期（兼容旧调用）。
     * 锁定预算只在本场正是锁定对象时清除，不影响已为下一场锁定的预算。
     */
    fun applyVictory(
        state: PlayerState,
        result: DefenseEngine.DefenseResult,
        festivalKey: Int = defendedKey(state.calendarYear, state.calendarDay)
    ) {
        require(result.won) { "applyVictory 只处理守住结算" }
        val destroyed = result.destroyedUids.toSet()
        state.buildings.removeAll { it.uid in destroyed }
        for ((type, count) in result.survivors) {
            state.beast(type).count += count
        }
        state.resources = (state.resources + result.reward).capAt(GameConfig.storageCap(state))
        state.earnedTotal = state.earnedTotal + result.reward
        state.defenseWinsTotal += 1
        state.defendedKeys.add(festivalKey)
        state.lastDefendedKey = festivalKey
        state.pendingDefenseKeys.remove(festivalKey)
        if (state.lockedWaveKey == festivalKey) {
            state.lockedWaveBudget = 0f
            state.lockedWaveFestival = ""
            state.lockedWaveKey = 0
        }
    }

    /**
     * 防守失败（大殿被摧毁）后重开新局：
     * 资源保留 20%；建筑随机保留 20% 座（不含大殿、等级保留、进入待放置清单）；
     * 兵种等级 20% 折算、解锁保留、库存清零；大殿 1 级；
     * 时钟锚点重置为重开时刻 [now]、第 1 年正月初一，兽潮队列与已打记录清空。
     */
    fun buildRestartState(old: PlayerState, seed: Long, now: Long = System.currentTimeMillis()): PlayerState {
        val s = SaveManager.newGame()
        s.resources = DefenseConfig.retainedResources(old.resources)
        s.earnedTotal = Resources.ZERO
        // 建筑：随机保留 20% 座（不含大殿），以待放置形式发放
        val candidates = old.buildings.filter {
            it.type != BuildingType.TOWN_HALL && it.level > 0
        }
        val keepCount = DefenseConfig.retainedBuildingCount(candidates.size)
        if (keepCount > 0) {
            val rnd = Random(seed)
            s.pendingBuildings = candidates.shuffled(rnd).take(keepCount)
                .map { PendingBuilding(it.type, it.level) }
                .toMutableList()
        }
        // 兵种：等级 20% 折算、解锁保留、库存清零
        for (bs in s.beasts) {
            val oldBs = old.beasts.firstOrNull { it.type == bs.type }
            if (oldBs != null) {
                bs.level = DefenseConfig.retainedBeastLevel(oldBs.level)
                bs.stars = 1
                bs.count = 0
            }
        }
        s.retainedUnlocks = old.retainedUnlocks.toMutableSet()
        for (bs in old.beasts) {
            if (GameConfig.isBeastUnlocked(old, bs.type)) s.retainedUnlocks.add(bs.type)
        }
        s.defenseWinsTotal = 0
        s.soundOn = old.soundOn
        // 新手异兽库存清零（重开不白送）
        for (bs in s.beasts) bs.count = 0
        DefenseClock.resetForRestart(s, now)
        return s
    }
}
