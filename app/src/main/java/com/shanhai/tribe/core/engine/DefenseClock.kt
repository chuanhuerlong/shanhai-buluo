package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.DefenseConfig.Festival
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources

/**
 * 防守模式时钟（纯逻辑，UI 只负责前台累加与展示/触发）。
 *
 * - 累计前台在线时长推进、退出/后台暂停：1 游戏日 =
 *   [DefenseConfig.DAY_ONLINE_MS]（2 小时，v2.0）累计前台在线时长
 *   （时间尺度只写这一处常量，改尺度改它即可）。存档只保存累计在线毫秒 [PlayerState.clockOnlineMs]，
 *   当前绝对天序号 = floor(clockOnlineMs / DAY_ONLINE_MS)，第 1 年正月初一为 0；
 *   节日兽潮在该日开始的累计在线时刻（dayIndex × DAY_ONLINE_MS）发动。
 *   App 在前台时由上层每秒把单调时钟增量喂给 [advance]；切后台/退出即暂停，
 *   下次打开从暂停处继续，不结算离线流逝、不产生离线排队兽潮
 *   （退出瞬间已有到期未打的队列保留在存档中，下次打开立即发动）。
 * - 兽潮到点直接排入 [PlayerState.pendingDefenseKeys]，由上层立即依次发动
 *   （不弹确认、不用玩家同意）；战役/防守战斗中到点则排队，结算后立即发动，
 *   任何一场都不丢弃。
 * - 发动前征兆只保留最后 15 秒（地震 2 秒 → 正常画面 → 过场视频，见
 *   DefenseConfig.FINAL_OMEN_MS 与 ui/defense/OmenOverlay）；无提前环境征兆。
 * - 战力预算在最终征兆开始时锁定（上层调用 lockBudget）。
 * - v2.0 双轨时钟：本时钟只管兽潮农历（前台在线推进）；建造/研究/训练与
 *   自然产出走真实时间离线运行（EconomyEngine），游戏日不再额外发产出
 *   （废双通道）。兽潮发动前 5 分钟（在线时长口径）可弹倒计时提示，
 *   见 [nextFestival] 与 BaseScreen 征兆提示条（可关闭）。
 * - 累计在线时长与系统时钟无关，改系统时间不影响日期；另保留
 *   clockMaxDayIndex 高水位防回退（例如日后调大 DAY_ONLINE_MS 时日期不倒退）。
 * - 旧档迁移（v4 锚点版 / v3 手动推进版，无累计在线时长）：保留存档中的
 *   当前日期/年份/已打/兽潮队列，累计在线时长从当前日期对应的天序号起点
 *   开始计（当天已过的部分清零，离线期间按旧锚点本应流逝的天数不结算、
 *   不补排兽潮）；当前日期之前未打且不在队列的节日视为已过去、不补打，
 *   今天正逢节日未打则立即排队。
 */
object DefenseClock {

    /** 一场具体的节日兽潮（某年某节日） */
    data class FestivalInstance(
        val festival: Festival,
        val year: Int,
        /** 节日键 year*100+day */
        val key: Int,
        /** 节日当天的绝对天序号 */
        val dayIndex: Long,
        /** 发动时刻（累计前台在线毫秒，节日当天开始处） */
        val triggerOnlineMs: Long
    )

    data class SyncResult(
        /** 本次结算的经营产出（无流逝整日时为 ZERO） */
        val gained: Resources,
        /** 本次结算覆盖的流逝游戏日数（产出封顶前的实际天数） */
        val elapsedDays: Long,
        /** 本次新排入队列的兽潮（按日期升序） */
        val newlyQueued: List<FestivalInstance>,
        /** 日期是否较上次同步推进 */
        val dayChanged: Boolean,
        /** 是否刚完成旧档迁移 */
        val migrated: Boolean
    )

    fun defendedKey(year: Int, day: Int): Int = year * 100 + day

    /**
     * 下一场未发动兽潮（v2.0 五分钟征兆提示用）：从当前累计在线时刻起，
     * 找 triggerOnlineMs 在未来最近的一场（排除已守住/已排队/进行中）。
     * 返回 null 表示本年剩余节日均已处理（跨年由上层下次同步再算）。
     */
    fun nextFestival(state: PlayerState): FestivalInstance? {
        if (state.clockOnlineMs < 0L) return null
        val curYear = yearOf(dayIndexAt(state.clockOnlineMs))
        var best: FestivalInstance? = null
        for (year in curYear..curYear + 1) {
            for (f in DefenseConfig.FESTIVALS) {
                val inst = instance(f, year)
                if (inst.triggerOnlineMs <= state.clockOnlineMs) continue
                if (inst.key in state.defendedKeys || inst.key in state.pendingDefenseKeys ||
                    inst.key == state.defenseInProgressKey) continue
                if (best == null || inst.triggerOnlineMs < best.triggerOnlineMs) best = inst
            }
        }
        return best
    }

    /** 绝对天序号：第 1 年正月初一为 0 */
    fun dayIndexOf(year: Int, day: Int): Long =
        (year - 1).coerceAtLeast(0).toLong() * DefenseConfig.YEAR_DAYS + (day - 1).coerceIn(0, DefenseConfig.YEAR_DAYS - 1)

    fun yearOf(dayIndex: Long): Int = (dayIndex / DefenseConfig.YEAR_DAYS).toInt() + 1

    fun dayOf(dayIndex: Long): Int = (dayIndex % DefenseConfig.YEAR_DAYS).toInt() + 1

    fun keyOfDayIndex(dayIndex: Long): Int = defendedKey(yearOf(dayIndex), dayOf(dayIndex))

    /** 累计在线时长推导的绝对天序号 */
    fun dayIndexAt(onlineMs: Long): Long =
        onlineMs.coerceAtLeast(0L) / DefenseConfig.DAY_ONLINE_MS

    /** 节日键 → (年份, 节日)；键非法返回 null */
    fun instanceOfKey(key: Int): FestivalInstance? {
        val year = key / 100
        val festival = DefenseConfig.festivalOn(key % 100) ?: return null
        if (year < 1) return null
        return instance(festival, year)
    }

    private fun instance(festival: Festival, year: Int): FestivalInstance {
        val idx = dayIndexOf(year, festival.day)
        return FestivalInstance(
            festival = festival,
            year = year,
            key = defendedKey(year, festival.day),
            dayIndex = idx,
            triggerOnlineMs = idx * DefenseConfig.DAY_ONLINE_MS
        )
    }

    /**
     * 前台在线时长累加并同步：上层在 App 前台时每秒调用，
     * [deltaMs] 为单调时钟测得的前台流逝（后台/退出期间不调用，时钟即暂停）。
     * 负增量按 0 处理，累计时长永不回退。
     */
    fun advance(state: PlayerState, deltaMs: Long, activeDefenseKey: Int = 0): SyncResult {
        val migrated = ensureMigrated(state)
        state.clockOnlineMs += deltaMs.coerceAtLeast(0L)
        return syncInternal(state, activeDefenseKey, migrated)
    }

    /**
     * 时钟同步（不累加时长）：旧档迁移 → 日期推导 → 产出结算 → 到期兽潮排队。
     * 打开游戏/回到前台/战斗结算后调用；
     * 暂停期间反复调用结果不变（不推进日期、不产生新队列）。
     *
     * [activeDefenseKey] 为正在打的防守战节日键：该场已从队列取出，
     * 同步时不得因「已到点未守住」被重复排队。存档中的进行中标记
     * [PlayerState.defenseInProgressKey] 同样排除排队：兽潮进行时退出/进程被杀
     * 不再补打，新进程启动读档直接判负重开（DefenseFlow.checkAbandonedDefense，
     * 在同步之前完成）；同进程切后台返回时标记与 activeDefenseKey 一致，防守继续。
     */
    fun sync(state: PlayerState, activeDefenseKey: Int = 0): SyncResult =
        syncInternal(state, activeDefenseKey, ensureMigrated(state))

    private fun syncInternal(state: PlayerState, activeDefenseKey: Int, migrated: Boolean): SyncResult {
        val onlineMs = state.clockOnlineMs.coerceAtLeast(0L)
        state.clockOnlineMs = onlineMs

        var curIdx = dayIndexAt(onlineMs)
        if (curIdx < state.clockMaxDayIndex) {
            // 高水位防回退：日期不倒退，累计时长补到高水位那天开始处
            curIdx = state.clockMaxDayIndex
            state.clockOnlineMs = curIdx * DefenseConfig.DAY_ONLINE_MS
        }
        val dayChanged = curIdx > state.clockMaxDayIndex
        state.clockMaxDayIndex = curIdx
        state.calendarYear = yearOf(curIdx)
        state.calendarDay = dayOf(curIdx)
        // v5.0 历史最高大殿只升不降
        state.historicalMaxHall = maxOf(state.historicalMaxHall, GameConfig.townHallLevel(state))

        // ---- 经营产出（v2.0 废双通道）：游戏日不再额外发产出，
        // 自然产出只走 EconomyEngine 实时通道（离线照常、封顶仓库/暂存）。
        val gained = Resources.ZERO
        var elapsedDays = 0L
        if (state.lastProductionDayIndex < 0L) state.lastProductionDayIndex = curIdx
        if (curIdx > state.lastProductionDayIndex) {
            elapsedDays = curIdx - state.lastProductionDayIndex
            state.lastProductionDayIndex = curIdx
        }

        // ---- 到期兽潮排队：所有已到点、未守住、未在队列/未在打的节日 ----
        // 迁移时已把当前日期之前的节日标记为已过去，故从第 1 年扫起不会误排；
        // 年数现实量级下每秒扫描开销可忽略。
        val newlyQueued = mutableListOf<FestivalInstance>()
        for (year in 1..yearOf(curIdx)) {
            for (festival in DefenseConfig.FESTIVALS) {
                val inst = instance(festival, year)
                if (inst.triggerOnlineMs > state.clockOnlineMs) continue
                if (inst.key in state.defendedKeys) continue
                if (inst.key in state.pendingDefenseKeys) continue
                if (inst.key == activeDefenseKey) continue
                // 进行中标记存在 = 该场正在打（或退出判负待处理），绝不重新排队补打
                if (inst.key == state.defenseInProgressKey) continue
                state.pendingDefenseKeys.add(inst.key)
                newlyQueued.add(inst)
            }
        }
        state.pendingDefenseKeys.sortBy { dayIndexOf(it / 100, it % 100) }
        newlyQueued.sortBy { it.dayIndex }

        return SyncResult(gained, elapsedDays, newlyQueued, dayChanged, migrated)
    }

    /** 最终征兆开始时锁定预算（幂等：同一场只锁一次，征兆期间拆塔/派兵不减压） */
    fun lockBudget(state: PlayerState, inst: FestivalInstance) {
        if (state.lockedWaveKey == inst.key && state.lockedWaveBudget > 0f) return
        state.lockedWaveKey = inst.key
        state.lockedWaveFestival = inst.festival.id
        state.lockedWaveBudget = DefenseConfig.waveBudget(state, inst.festival, inst.year)
    }

    /** 本场兽潮预算：优先用征兆开始时锁定值；未锁则发动时按当时状态锁定 */
    fun budgetFor(state: PlayerState, inst: FestivalInstance): Float {
        if (state.lockedWaveKey == inst.key && state.lockedWaveBudget > 0f) {
            return state.lockedWaveBudget
        }
        lockBudget(state, inst)
        return state.lockedWaveBudget
    }

    /** 队列队首（下一场要打的兽潮），无则 null */
    fun peekQueue(state: PlayerState): FestivalInstance? =
        state.pendingDefenseKeys.firstOrNull()?.let { instanceOfKey(it) }

    /**
     * 旧档迁移（clockOnlineMs < 0 表示 v4 锚点版/v3 手动版存档或未初始化）：
     * 保留存档当前日期/年份/已打/队列，累计在线时长从当前日期天序号起点开始计
     * （当天已过的部分清零）；当前日期之前未打且不在队列的节日不补打；
     * 今天正逢节日未打则触发时刻即当前累计时刻，sync 会立即排队发动。
     * 返回是否刚完成迁移。
     */
    /**
     * v5.0 兽潮日迁移：旧节日日（元宵5/清明10/端午15/七夕19/中元23/中秋28/重阳33/
     * 冬至39/除夕45）映射到新日（4/8/13/17/31/35/40/22/45），已守住/队列/进行中/
     * 锁定键同步改写，避免旧键在新日历下失效或重复发动。普通兽潮（26 日）为新增，
     * 当前日期已越过 26 日的旧档视为已过去（标记已守住不补打）。
     * 幂等：新键日不在旧日集合中（45 除夕不变），重复调用无副作用。
     */
    private val OLD_TO_NEW_DAY = mapOf(
        5 to 4, 10 to 8, 15 to 13, 19 to 17, 23 to 31, 28 to 35, 33 to 40, 39 to 22
    )

    private fun migrateFestivalDays(state: PlayerState) {
        fun remap(key: Int): Int {
            val newDay = OLD_TO_NEW_DAY[key % 100] ?: return key
            return (key / 100) * 100 + newDay
        }
        state.defendedKeys = state.defendedKeys.map { remap(it) }.toMutableSet()
        state.pendingDefenseKeys = state.pendingDefenseKeys.map { remap(it) }.distinct().toMutableList()
        if (state.defenseInProgressKey != 0) {
            state.defenseInProgressKey = remap(state.defenseInProgressKey)
        }
        if (state.lockedWaveKey != 0) state.lockedWaveKey = remap(state.lockedWaveKey)
        if (state.lastDefendedKey != 0) state.lastDefendedKey = remap(state.lastDefendedKey)
        if (state.omenPopupDismissedKey != 0) {
            state.omenPopupDismissedKey = remap(state.omenPopupDismissedKey)
        }
        // 普通兽潮新增：已越过 26 日的年份标记已过去，不补打
        val curIdx = if (state.clockOnlineMs >= 0L) dayIndexAt(state.clockOnlineMs)
            else dayIndexOf(state.calendarYear, state.calendarDay)
        for (year in 1..yearOf(curIdx)) {
            val k = defendedKey(year, 26)
            if (dayIndexOf(year, 26) < curIdx && k !in state.pendingDefenseKeys &&
                k != state.defenseInProgressKey) state.defendedKeys.add(k)
        }
    }

    private fun ensureMigrated(state: PlayerState): Boolean {
        migrateFestivalDays(state)
        if (state.clockOnlineMs >= 0L) {
            // v2.0 尺度迁移：旧档累计在线按 6 小时/日计，等比换算到 2 小时/日，
            // 保持当前天序号与当天进度比例不变（不跳日、不补排兽潮）。
            if (!state.clockScaleV2) {
                val dayIdx = state.clockOnlineMs / DefenseConfig.OLD_DAY_ONLINE_MS
                val fracMs = state.clockOnlineMs % DefenseConfig.OLD_DAY_ONLINE_MS
                state.clockOnlineMs = dayIdx * DefenseConfig.DAY_ONLINE_MS +
                    fracMs * DefenseConfig.DAY_ONLINE_MS / DefenseConfig.OLD_DAY_ONLINE_MS
                state.clockScaleV2 = true
                return true
            }
            return false
        }
        val idx = maxOf(dayIndexOf(state.calendarYear, state.calendarDay), state.clockMaxDayIndex)
        state.clockOnlineMs = idx * DefenseConfig.DAY_ONLINE_MS
        state.clockScaleV2 = true
        state.clockMaxDayIndex = idx
        state.lastProductionDayIndex = idx
        if (state.lastDefendedKey != 0) state.defendedKeys.add(state.lastDefendedKey)
        for (year in 1..yearOf(idx)) {
            for (festival in DefenseConfig.FESTIVALS) {
                val key = defendedKey(year, festival.day)
                if (dayIndexOf(year, festival.day) < idx && key !in state.pendingDefenseKeys) {
                    state.defendedKeys.add(key)
                }
            }
        }
        // v3 旧档预兆日锁定预算迁移：锁定的是今天或明天的节日
        if (state.lockedWaveKey == 0 && state.lockedWaveFestival.isNotEmpty() && state.lockedWaveBudget > 0f) {
            val f = DefenseConfig.festivalById(state.lockedWaveFestival)
            if (f != null) {
                state.lockedWaveKey = when {
                    f.day == state.calendarDay -> defendedKey(state.calendarYear, f.day)
                    f.day == state.calendarDay + 1 -> defendedKey(state.calendarYear, f.day)
                    else -> 0
                }
                if (state.lockedWaveKey == 0) {
                    state.lockedWaveBudget = 0f
                    state.lockedWaveFestival = ""
                }
            }
        }
        return true
    }

    /** 重开新局时钟重置：累计在线时长清零、第 1 年正月初一，队列/已打/锁定清空 */
    fun resetForRestart(state: PlayerState) {
        state.calendarYear = 1
        state.calendarDay = 1
        state.clockOnlineMs = 0L
        state.clockScaleV2 = true
        state.clockMaxDayIndex = 0L
        state.lastProductionDayIndex = 0L
        state.defendedKeys.clear()
        state.pendingDefenseKeys.clear()
        state.defenseInProgressKey = 0
        state.lastDefendedKey = 0
        state.lockedWaveBudget = 0f
        state.lockedWaveFestival = ""
        state.lockedWaveKey = 0
    }
}
