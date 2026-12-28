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
 * 时间推进与兽潮排队在 [DefenseClock]：1 游戏日 = 6 小时累计前台在线时长，
 * 退出/后台暂停；兽潮到点直接发动、不用玩家同意。战力预算在 T-15 在线分钟
 * 征兆时锁定，之后临时拆塔/派兵出征都不减压；错过征兆则发动时锁定。
 *
 * - 守住：被摧毁建筑永久移除（花资源重建、等级清零），存活守卫返还异兽池，
 *   战死守卫永久消失，按预算发放奖励，该场记入已守住、队列中移除；
 * - 大殿被摧毁即防守失败，游戏重来：仅保留上一局 20% 资源、
 *   随机 20% 座建筑（不含大殿、等级保留、待放置）、兵种等级 20% 折算，
 *   时钟锚点重置为重开时刻、第 1 年正月初一。
 * - 兽潮进行时切后台/进程被杀（v2.0 容错）：暂停存档保留、恢复时该场兽潮
 *   重新发动（断点保护限 3 次，[PlayerState.defenseBreakpointsUsed]），
 *   只有大殿真实血量归零才触发重开惩罚；断点保护用尽后再中断才判负重开。
 *   注：断点保留的是「该场兽潮未结算」状态，恢复后整场重打，
 *   不是逐单位血量/位置的精确快照（已部署守卫在中断时已从兽营扣除的，
 *   重打时按兽营现存重新部署）。
 */
object DefenseFlow {

    fun defendedKey(year: Int, day: Int): Int = DefenseClock.defendedKey(year, day)

    /**
     * 防守真正开始（进入防守战）时写入进行中标记；调用方必须随即落盘，
     * 不能只存内存——进程被杀/退出后靠存档中的标记判负。
     */
    fun markDefenseStarted(state: PlayerState, festivalKey: Int) {
        require(festivalKey != 0) { "festivalKey 不能为 0" }
        state.defenseInProgressKey = festivalKey
    }

    /**
     * 正常结算后清除进行中标记；调用方随即落盘。
     * 只清除本场标记（[festivalKey] 与标记一致时），不误清下一场已写入的标记。
     * 大殿倒的清除点在重开新局落盘时（新局标记为 0），结算画面退出仍判负，
     * 不能靠退出结算屏逃掉失败。
     */
    fun clearDefenseInProgress(state: PlayerState, festivalKey: Int) {
        if (state.defenseInProgressKey == festivalKey) state.defenseInProgressKey = 0
    }

    /** 启动判负结果：重开后的新局状态 + 提示文案（不写倒计时） */
    data class AbandonedDefense(
        /** 退出时正在打的兽潮节日键 */
        val festivalKey: Int,
        /** 按保留 20% 折算重开的新局状态（标记已清除，调用方落盘） */
        val restartState: PlayerState,
        /** 给玩家的失败重开提示文案 */
        val message: String
    )

    /**
     * 新进程启动读档判定（进入主界面前调用）：标记未清除 = 上次在兽潮进行时
     * 退出/进程被杀，直接判定防守失败，按大殿被摧毁同一流程重开（保留 20% 资源/
     * 随机 20% 建筑/兵种等级 20% 折算，队列清空按现有重开逻辑）。
     * 无标记（正常退出/旧档）返回 null，正常进入游戏；队列中尚未开始的兽潮不受影响。
     * 同进程切后台返回不走这里（GameStore 实例与防守战都在内存中继续）。
     */
    fun checkAbandonedDefense(state: PlayerState, seed: Long): AbandonedDefense? {
        val key = state.defenseInProgressKey
        if (key == 0) return null
        val festivalName = DefenseClock.instanceOfKey(key)?.festival?.name
        // v2.0 断点保护：前 3 次中断暂停保留——该场兽潮重新排队发动，
        // 不判负、不重开；只有大殿真实血量归零才走重开惩罚。
        if (state.defenseBreakpointsUsed < DefenseConfig.DEFENSE_BREAKPOINT_LIMIT) {
            state.defenseBreakpointsUsed += 1
            state.defenseInProgressKey = 0
            if (key !in state.pendingDefenseKeys) state.pendingDefenseKeys.add(0, key)
            val left = DefenseConfig.DEFENSE_BREAKPOINT_LIMIT - state.defenseBreakpointsUsed
            val message = "${festivalName ?: "兽潮"}进行时中断，已暂停保留（断点保护剩余 $left 次）。\n" +
                "该场兽潮将重新发动，请重新部署守卫迎战；只有大殿被摧毁才会重开。"
            return AbandonedDefense(key, state, message)
        }
        val restart = buildRestartState(state, seed)
        val message = if (festivalName != null) {
            "兽潮未退便离场，部落已陷落。\n${festivalName}兽潮进行时退出且断点保护已用尽，防守判定失败——" +
                "已按保留上一局 20% 资源、随机 20% 建筑、兵种等级 20% 重开新局。"
        } else {
            "兽潮未退便离场，部落已陷落。\n兽潮进行时退出且断点保护已用尽，防守判定失败——" +
                "已按保留上一局 20% 资源、随机 20% 建筑、兵种等级 20% 重开新局。"
        }
        return AbandonedDefense(key, restart, message)
    }

    /**
     * 守住结算：永久移除被摧毁建筑、返还存活守卫、发奖励、标记已守住。
     * [festivalKey] 为本场节日键（排队补打时日历可能已越过节日当天，
     * 不能用当前日期推导）；缺省按当前日期（兼容旧调用）。
     * 锁定预算只在本场正是锁定对象时清除，不影响已为下一场锁定的预算。
     */
    /**
     * 返回本次授予的战后护盾小时数（0=未授予）：按总案 2.3，建筑损失>=70%或守军全灭
     * 14h，建筑损失>=30%或守军阵亡>=50% 8h，写入 state.shieldUntilAt
     * （GameConfig.applyDefenseShield，取较晚者不缩短已有盾）。
     */
    fun applyVictory(
        state: PlayerState,
        result: DefenseEngine.DefenseResult,
        festivalKey: Int = defendedKey(state.calendarYear, state.calendarDay),
        nowMs: Long = System.currentTimeMillis()
    ): Int {
        // v5.0：守住（100% 奖励）与失败但大殿未毁（35% 奖励）都走本结算、不重开；
        // 只有大殿归零才走 buildRestartState 重开。
        require(result.won || result.hallAlive) { "大殿归零应走重开流程" }
        val destroyed = result.destroyedUids.toSet()
        state.buildings.removeAll { it.uid in destroyed }
        for ((type, count) in result.survivors) {
            state.beast(type).count += count
        }
        // 中元/除夕首次击败额外灵玉（30×TH / 60×TH，只发一次，跨年/重开保留记录）
        var reward = result.reward
        if (result.won) {
            val festival = DefenseClock.instanceOfKey(festivalKey)?.festival
            if (festival != null && festival.id !in state.waveFirstWinFestivals) {
                val bonusJade = DefenseConfig.waveFirstWinJade(
                    festival, GameConfig.townHallLevel(state)
                )
                if (bonusJade > 0) {
                    reward += Resources(jade = bonusJade)
                    state.waveFirstWinFestivals.add(festival.id)
                }
            }
        }
        // 只封顶增量、不没收超容量存量（初始灵玉 1500 > 基础容量 400）
        state.resources = state.resources.addCapped(reward, GameConfig.storageCap(state))
        state.earnedTotal = state.earnedTotal + reward
        if (result.won) state.defenseWinsTotal += 1
        state.defendedKeys.add(festivalKey)
        state.lastDefendedKey = festivalKey
        state.pendingDefenseKeys.remove(festivalKey)
        // 守住正常结算：清除本场进行中标记（调用方随即落盘），之后退出不判负
        clearDefenseInProgress(state, festivalKey)
        if (state.lockedWaveKey == festivalKey) {
            state.lockedWaveBudget = 0f
            state.lockedWaveFestival = ""
            state.lockedWaveKey = 0
        }
        // 战后保护盾：守卫战死永久消失，防车轮战清光兽营（总案 2.3）
        return GameConfig.applyDefenseShield(
            state, result.destroyedRatio, result.guardLossRatio, nowMs
        )
    }

    /**
     * 防守失败（大殿被摧毁）后重开新局：
     * 资源保留 20%；建筑随机保留 20% 座（不含大殿、等级保留、进入待放置清单）；
     * 兵种等级 20% 折算、解锁保留、库存清零；大殿 1 级；
     * 累计在线时长清零、第 1 年正月初一，兽潮队列与已打记录清空。
     */
    fun buildRestartState(
        old: PlayerState, seed: Long, nowMs: Long = System.currentTimeMillis()
    ): PlayerState {
        val s = SaveManager.newGame()
        // 重开即正常结算落点：进行中标记清除（大殿倒/兽潮中退出判负都走这里），
        // 调用方落盘后下次启动不再重复判负
        s.defenseInProgressKey = 0
        s.resources = DefenseConfig.retainedResources(old.resources)
        s.earnedTotal = Resources.ZERO
        // v5.0：历史最高大殿（只升不降）、12 小时新手保护、首胜记录保留
        s.historicalMaxHall = maxOf(old.historicalMaxHall, GameConfig.townHallLevel(old))
        s.restartProtectionUntilAt = nowMs + 12L * 3600 * 1000
        s.waveFirstWinFestivals = old.waveFirstWinFestivals.toMutableSet()
        // 建筑（v5.0）：普通/防御建筑与城墙各保留 20%（不含大殿），以待放置形式发放；
        // 陷阱单机无此系统，不保留（跳过）。
        val rnd = Random(seed)
        val nonWall = old.buildings.filter {
            it.type != BuildingType.TOWN_HALL && it.type != BuildingType.WALL && it.level > 0
        }
        val walls = old.buildings.filter { it.type == BuildingType.WALL && it.level > 0 }
        val kept = nonWall.shuffled(rnd).take(DefenseConfig.retainedBuildingCount(nonWall.size)) +
            walls.shuffled(rnd).take(DefenseConfig.retainedBuildingCount(walls.size))
        if (kept.isNotEmpty()) {
            s.pendingBuildings = kept.map { PendingBuilding(it.type, it.level) }.toMutableList()
        }
        // 兵种（v5.0）：保存等级/星级保留不折算，靠双重门控
        // min(保存值, 当前大殿上限) 压制，升本后自动无损恢复；解锁保留、库存清零。
        // 注：旧口径等级 20% 折算被 v5.0 门控口径取代。
        for (bs in s.beasts) {
            val oldBs = old.beasts.firstOrNull { it.type == bs.type }
            if (oldBs != null) {
                bs.level = oldBs.level
                bs.stars = oldBs.stars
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
        DefenseClock.resetForRestart(s)
        return s
    }
}
