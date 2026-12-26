package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.DefenseConfig.Festival
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.PendingBuilding
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import kotlin.random.Random

/**
 * 农历时间线推进与防守结算流程（纯逻辑，UI 只负责展示与触发）。
 *
 * - 推进一天：结算一日经营产出，日期 +1（第 45 天后进入下一年）；
 * - 预兆日（节日的前一天）锁定兽潮战力预算，之后临时拆塔/派兵出征都不减压；
 * - 节日当天必须先迎战兽潮，未守住前不能继续推进；
 * - 守住：被摧毁建筑永久移除（花资源重建、等级清零），存活守卫返还异兽池，
 *   战死守卫永久消失，按预算发放奖励；
 * - 大殿被摧毁即防守失败，游戏重来：仅保留上一局 20% 资源、
 *   随机 20% 座建筑（不含大殿、等级保留、待放置）、兵种等级 20% 折算。
 */
object DefenseFlow {

    data class AdvanceResult(
        val gained: Resources,
        /** 今天是预兆日时，明天的节日 */
        val omenFestival: Festival?,
        /** 今天是节日且尚未迎战 */
        val pendingFestival: Festival?
    )

    fun defendedKey(year: Int, day: Int): Int = year * 100 + day

    /** 今天是节日且尚未守住 */
    fun pendingFestival(state: PlayerState): Festival? {
        val f = DefenseConfig.festivalOn(state.calendarDay) ?: return null
        return if (state.lastDefendedKey == defendedKey(state.calendarYear, state.calendarDay)) null else f
    }

    /** 预兆日锁定预算（幂等：同一节日只锁一次） */
    fun lockBudgetIfOmen(state: PlayerState): Festival? {
        val f = DefenseConfig.omenFestivalOn(state.calendarDay) ?: return null
        if (state.lockedWaveFestival != f.id) {
            state.lockedWaveFestival = f.id
            state.lockedWaveBudget = DefenseConfig.waveBudget(state, f)
        }
        return f
    }

    /** 本场兽潮预算：优先用预兆日锁定值，无锁定则现场计算 */
    fun budgetFor(state: PlayerState, festival: Festival): Float =
        if (state.lockedWaveFestival == festival.id && state.lockedWaveBudget > 0f) {
            state.lockedWaveBudget
        } else {
            DefenseConfig.waveBudget(state, festival)
        }

    /**
     * 推进一天。节日当天未迎战时返回 null（必须先防守）。
     * 出征/战役结算不推进日期，日期只由本方法推进。
     */
    fun advanceDay(state: PlayerState): AdvanceResult? {
        if (pendingFestival(state) != null) return null
        // 一日经营产出
        val perHour = EconomyEngine.productionPerHour(state)
        val gained = Resources(
            (perHour.jade * DefenseConfig.DAY_PRODUCTION_HOURS).toInt(),
            (perHour.wood * DefenseConfig.DAY_PRODUCTION_HOURS).toInt(),
            (perHour.dew * DefenseConfig.DAY_PRODUCTION_HOURS).toInt()
        )
        state.resources = (state.resources + gained).capAt(GameConfig.storageCap(state))
        state.earnedTotal = state.earnedTotal + gained
        // 日期推进
        if (state.calendarDay >= DefenseConfig.YEAR_DAYS) {
            state.calendarYear += 1
            state.calendarDay = 1
        } else {
            state.calendarDay += 1
        }
        val omen = lockBudgetIfOmen(state)
        return AdvanceResult(gained, omen, pendingFestival(state))
    }

    /** 守住结算：永久移除被摧毁建筑、返还存活守卫、发奖励、标记已守住 */
    fun applyVictory(state: PlayerState, result: DefenseEngine.DefenseResult) {
        require(result.won) { "applyVictory 只处理守住结算" }
        val destroyed = result.destroyedUids.toSet()
        state.buildings.removeAll { it.uid in destroyed }
        for ((type, count) in result.survivors) {
            state.beast(type).count += count
        }
        state.resources = (state.resources + result.reward).capAt(GameConfig.storageCap(state))
        state.earnedTotal = state.earnedTotal + result.reward
        state.defenseWinsTotal += 1
        state.lastDefendedKey = defendedKey(state.calendarYear, state.calendarDay)
        state.lockedWaveBudget = 0f
        state.lockedWaveFestival = ""
    }

    /**
     * 防守失败（大殿被摧毁）后重开新局：
     * 资源保留 20%；建筑随机保留 20% 座（不含大殿、等级保留、进入待放置清单）；
     * 兵种等级 20% 折算、解锁保留、库存清零；大殿 1 级；日历回到第 1 年正月初一。
     */
    fun buildRestartState(old: PlayerState, seed: Long): PlayerState {
        val s = SaveManager.newGame()
        s.resources = DefenseConfig.retainedResources(old.resources)
        s.earnedTotal = Resources.ZERO
        // 建筑：随机保留 20% 座（不含大殿），以待放置形式发放
        val candidates = old.buildings.filter {
            it.type != com.shanhai.tribe.core.model.BuildingType.TOWN_HALL && it.level > 0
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
        // 新手异兽库存清零（重开不白送），日期重置由 newGame 默认值保证
        s.calendarYear = 1
        s.calendarDay = 1
        s.lastDefendedKey = 0
        s.lockedWaveBudget = 0f
        s.lockedWaveFestival = ""
        s.defenseWinsTotal = 0
        s.soundOn = old.soundOn
        return s
    }
}
