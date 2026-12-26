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
 *   [DefenseConfig.DAY_ONLINE_MS]（6 小时）累计前台在线时长
 *   （时间尺度只写这一处常量，改尺度改它即可）。存档只保存累计在线毫秒 [PlayerState.clockOnlineMs]，
 *   当前绝对天序号 = floor(clockOnlineMs / DAY_ONLINE_MS)，第 1 年正月初一为 0；
 *   节日兽潮在该日开始的累计在线时刻（dayIndex × DAY_ONLINE_MS）发动。
 *   App 在前台时由上层每秒把单调时钟增量喂给 [advance]；切后台/退出即暂停，
 *   下次打开从暂停处继续，不结算离线流逝、不产生离线排队兽潮
 *   （退出瞬间已有到期未打的队列保留在存档中，下次打开立即发动）。
 * - 兽潮到点直接排入 [PlayerState.pendingDefenseKeys]，由上层立即依次发动
 *   （不弹确认、不用玩家同意）；战役/防守战斗中到点则排队，结算后立即发动，
 *   任何一场都不丢弃。
 * - 发动前征兆（无倒计时，均按累计在线时钟计）：T-15 在线分钟环境征兆持续
 *   数秒（阴天变暗 + 节日变体），T-5 在线分钟起地震抖屏间歇重复至发动。
 *   暂停期间征兆窗口随之冻结，回来继续；过期征兆直接跳过，不补播。
 * - 战力预算在 T-15 征兆时锁定；错过征兆则发动时按当时状态锁定。
 * - 经营产出按累计在线流逝的游戏日结算（每游戏日
 *   [DefenseConfig.DAY_PRODUCTION_HOURS] 小时量），单次结算封顶
 *   [DefenseConfig.PRODUCTION_SETTLE_CAP_DAYS] 天量——在线推进下正常逐日结算、
 *   封顶基本不触发，只作时间尺度常量调小等异常跳变的兜底；日期推进与兽潮
 *   队列不封顶。EconomyEngine 小时产出同样只按前台在线时长累计，
 *   离线不产出（见 EconomyEngine.onResume）。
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

    enum class OmenPhase { ENV, QUAKE }

    /** 当前征兆：环境段（T-15 起数秒）或地震段（T-5 起至发动） */
    data class OmenState(
        val instance: FestivalInstance,
        val phase: OmenPhase,
        /** 本段开始时刻（累计前台在线毫秒） */
        val phaseStartOnlineMs: Long
    ) {
        val festival: Festival get() = instance.festival
    }

    data class SyncResult(
        /** 本次结算的经营产出（无流逝整日时为 ZERO） */
        val gained: Resources,
        /** 本次结算覆盖的流逝游戏日数（产出封顶前的实际天数） */
        val elapsedDays: Long,
        /** 本次新排入队列的兽潮（按日期升序） */
        val newlyQueued: List<FestivalInstance>,
        /** 当前征兆（无则 null） */
        val omen: OmenState?,
        /** 日期是否较上次同步推进 */
        val dayChanged: Boolean,
        /** 是否刚完成旧档迁移 */
        val migrated: Boolean
    )

    fun defendedKey(year: Int, day: Int): Int = year * 100 + day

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
     * 时钟同步（不累加时长）：旧档迁移 → 日期推导 → 产出结算 → 到期兽潮排队 →
     * T-15 预算锁定 → 征兆判定。打开游戏/回到前台/战斗结算后调用；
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

        // ---- 经营产出：按累计在线流逝的游戏日结算，单次封顶 3 天量 ----
        var gained = Resources.ZERO
        var elapsedDays = 0L
        if (state.lastProductionDayIndex < 0L) state.lastProductionDayIndex = curIdx
        if (curIdx > state.lastProductionDayIndex) {
            elapsedDays = curIdx - state.lastProductionDayIndex
            val settleDays = minOf(elapsedDays, DefenseConfig.PRODUCTION_SETTLE_CAP_DAYS.toLong())
            val perHour = EconomyEngine.productionPerHour(state)
            val hours = DefenseConfig.DAY_PRODUCTION_HOURS * settleDays
            gained = Resources(
                (perHour.jade * hours).toInt(),
                (perHour.wood * hours).toInt(),
                (perHour.dew * hours).toInt()
            )
            state.resources = (state.resources + gained).capAt(GameConfig.storageCap(state))
            state.earnedTotal = state.earnedTotal + gained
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

        // ---- 下一场未发动兽潮：T-15 锁预算 + 征兆判定 ----
        val next = nextUpcoming(state, activeDefenseKey)
        if (next != null && state.clockOnlineMs >= next.triggerOnlineMs - DefenseConfig.OMEN_ENV_LEAD_MS) {
            lockBudget(state, next)
        }
        val omen = next?.let { omenOf(it, state.clockOnlineMs) }

        return SyncResult(gained, elapsedDays, newlyQueued, omen, dayChanged, migrated)
    }

    /** 下一场尚未到点的兽潮（未守住、未排队、未在打）；跨年自动找下一年元宵 */
    fun nextUpcoming(state: PlayerState, activeDefenseKey: Int = 0): FestivalInstance? {
        if (state.clockOnlineMs < 0L) return null
        val curYear = yearOf(maxOf(dayIndexAt(state.clockOnlineMs), state.clockMaxDayIndex))
        var best: FestivalInstance? = null
        for (year in (curYear - 1).coerceAtLeast(1)..curYear + 1) {
            for (festival in DefenseConfig.FESTIVALS) {
                val inst = instance(festival, year)
                if (inst.triggerOnlineMs <= state.clockOnlineMs) continue
                if (inst.key in state.defendedKeys) continue
                if (inst.key in state.pendingDefenseKeys) continue
                if (inst.key == activeDefenseKey) continue
                if (inst.key == state.defenseInProgressKey) continue
                if (best == null || inst.triggerOnlineMs < best.triggerOnlineMs) best = inst
            }
        }
        return best
    }

    /**
     * 征兆窗口判定（纯函数，边界含左不含右，时刻均为累计在线毫秒）：
     * - 环境段：[trigger-15min, trigger-15min+持续时长)
     * - 地震段：[trigger-5min, trigger)
     * - 两段之间与过期后均为 null（过期征兆跳过，不补播）
     */
    fun omenOf(inst: FestivalInstance, onlineMs: Long): OmenState? {
        val trigger = inst.triggerOnlineMs
        val envStart = trigger - DefenseConfig.OMEN_ENV_LEAD_MS
        val envEnd = envStart + inst.festival.omenEnvDurationMs
        val quakeStart = trigger - DefenseConfig.OMEN_QUAKE_LEAD_MS
        return when {
            onlineMs in envStart until envEnd -> OmenState(inst, OmenPhase.ENV, envStart)
            onlineMs in quakeStart until trigger -> OmenState(inst, OmenPhase.QUAKE, quakeStart)
            else -> null
        }
    }

    /** 地震抖屏间歇判定：每 [DefenseConfig.QUAKE_PERIOD_MS] 在线周期前段抖动 */
    fun quakeBurstActive(omen: OmenState, onlineMs: Long): Boolean {
        if (omen.phase != OmenPhase.QUAKE) return false
        val t = onlineMs - omen.phaseStartOnlineMs
        if (t < 0) return false
        return (t % DefenseConfig.QUAKE_PERIOD_MS) < omen.festival.quakeBurstMs
    }

    /** T-15 征兆时锁定预算（幂等：同一场只锁一次，之后拆塔/派兵不减压） */
    fun lockBudget(state: PlayerState, inst: FestivalInstance) {
        if (state.lockedWaveKey == inst.key && state.lockedWaveBudget > 0f) return
        state.lockedWaveKey = inst.key
        state.lockedWaveFestival = inst.festival.id
        state.lockedWaveBudget = DefenseConfig.waveBudget(state, inst.festival, inst.year)
    }

    /** 本场兽潮预算：优先用 T-15 锁定值；错过征兆则发动时按当时状态锁定 */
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
    private fun ensureMigrated(state: PlayerState): Boolean {
        if (state.clockOnlineMs >= 0L) return false
        val idx = maxOf(dayIndexOf(state.calendarYear, state.calendarDay), state.clockMaxDayIndex)
        state.clockOnlineMs = idx * DefenseConfig.DAY_ONLINE_MS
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
