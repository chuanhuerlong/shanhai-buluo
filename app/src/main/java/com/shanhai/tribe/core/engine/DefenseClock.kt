package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.DefenseConfig.Festival
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources

/**
 * 防守模式自动计时时钟（纯逻辑，UI 只负责展示与触发）。
 *
 * - 时间自动流逝、永不停：1 游戏日 = [DefenseConfig.DAY_MS]（24 小时）真实时间，
 *   一年 45 个真实日，App 关闭期间照常流逝。每日界限以开局时刻为锚点，
 *   节日兽潮在该日锚点时刻（开局的时分秒）发动。日期由存档锚点推导：
 *   当前绝对天序号 = clockAnchorDayIndex + floor((now - clockAnchorEpochMs) / DAY_MS)，
 *   其中 clockAnchorEpochMs 是锚点那一天开始的真实时刻。
 * - 兽潮在节日当天开始的时刻到点，直接排入 [PlayerState.pendingDefenseKeys]，
 *   由上层立即依次发动（不弹确认、不用玩家同意）；战役/防守战斗中到点则排队，
 *   结算后立即发动，任何一场都不丢弃。离线错过的多场同样排队。
 * - 发动前征兆（无倒计时）：T-15 真实分钟环境征兆持续数秒（阴天变暗 + 节日变体），
 *   T-5 真实分钟起地震抖屏间歇重复至发动。过期征兆直接跳过，不补播。
 * - 战力预算在 T-15 征兆时锁定；离线错过征兆则发动时按当时状态锁定。
 * - 经营产出按流逝游戏日结算（每游戏日 [DefenseConfig.DAY_PRODUCTION_HOURS] 小时量），
 *   可离线累计，单次结算封顶 [DefenseConfig.OFFLINE_PRODUCTION_CAP_DAYS] 天量；
 *   日期推进与兽潮队列不封顶。EconomyEngine 的实时/离线小时产出照旧并行。
 * - 系统时间倒流时日期不回退：检测到 now < 上次同步时刻则把锚点同量前移，
 *   已流逝时长不变；另有 clockMaxDayIndex 高水位兜底。不做防改时间作弊。
 * - 旧档（手动推进版，无锚点）迁移：以当前真实时间为锚点，保留当前日期/年份/
 *   已打节日，之后自动计时；迁移前已过去的节日不补打，今天正逢节日未打则立即排队。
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
        /** 发动时刻（节日当天开始的真实时间戳） */
        val triggerEpochMs: Long
    )

    enum class OmenPhase { ENV, QUAKE }

    /** 当前征兆：环境段（T-15 起数秒）或地震段（T-5 起至发动） */
    data class OmenState(
        val instance: FestivalInstance,
        val phase: OmenPhase,
        /** 本段开始时刻 */
        val phaseStartEpochMs: Long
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
        /** 是否刚完成旧档迁移/新档锚点初始化 */
        val migrated: Boolean
    )

    fun defendedKey(year: Int, day: Int): Int = year * 100 + day

    /** 绝对天序号：第 1 年正月初一为 0 */
    fun dayIndexOf(year: Int, day: Int): Long =
        (year - 1).coerceAtLeast(0).toLong() * DefenseConfig.YEAR_DAYS + (day - 1).coerceIn(0, DefenseConfig.YEAR_DAYS - 1)

    fun yearOf(dayIndex: Long): Int = (dayIndex / DefenseConfig.YEAR_DAYS).toInt() + 1

    fun dayOf(dayIndex: Long): Int = (dayIndex % DefenseConfig.YEAR_DAYS).toInt() + 1

    fun keyOfDayIndex(dayIndex: Long): Int = defendedKey(yearOf(dayIndex), dayOf(dayIndex))

    /** 节日键 → (年份, 节日)；键非法返回 null */
    fun instanceOfKey(state: PlayerState, key: Int): FestivalInstance? {
        val year = key / 100
        val festival = DefenseConfig.festivalOn(key % 100) ?: return null
        if (year < 1) return null
        return instance(state, festival, year)
    }

    private fun instance(state: PlayerState, festival: Festival, year: Int): FestivalInstance {
        val idx = dayIndexOf(year, festival.day)
        return FestivalInstance(
            festival = festival,
            year = year,
            key = defendedKey(year, festival.day),
            dayIndex = idx,
            triggerEpochMs = state.clockAnchorEpochMs + (idx - state.clockAnchorDayIndex) * DefenseConfig.DAY_MS
        )
    }

    /** 锚点推导的当前绝对天序号（未做不回退修正） */
    fun rawDayIndexAt(state: PlayerState, now: Long): Long {
        if (state.clockAnchorEpochMs == 0L) return dayIndexOf(state.calendarYear, state.calendarDay)
        val elapsed = now - state.clockAnchorEpochMs
        val days = if (elapsed >= 0) elapsed / DefenseConfig.DAY_MS
        else -((-elapsed + DefenseConfig.DAY_MS - 1) / DefenseConfig.DAY_MS)
        return state.clockAnchorDayIndex + days
    }

    /**
     * 时钟同步：迁移/倒流修正 → 日期推导 → 产出结算 → 到期兽潮排队 →
     * T-15 预算锁定 → 征兆判定。AppRoot 层每秒调用一次。
     *
     * [activeDefenseKey] 为正在打的防守战节日键：该场已从队列取出，
     * 同步时不得因「已到点未守住」被重复排队；App 中途被杀则下次打开重新排队补打。
     */
    fun sync(state: PlayerState, now: Long, activeDefenseKey: Int = 0): SyncResult {
        var migrated = false
        if (state.clockAnchorEpochMs == 0L) {
            migrate(state, now)
            migrated = true
        } else if (state.clockLastSyncEpochMs > 0L && now < state.clockLastSyncEpochMs) {
            // 系统时间倒流：锚点同量前移，已流逝时长与日期保持不变
            state.clockAnchorEpochMs -= (state.clockLastSyncEpochMs - now)
        }

        var curIdx = rawDayIndexAt(state, now)
        if (curIdx < state.clockMaxDayIndex) {
            // 高水位兜底：日期不回退，锚点修正为「高水位那天刚开始」
            curIdx = state.clockMaxDayIndex
            state.clockAnchorEpochMs = now - (curIdx - state.clockAnchorDayIndex) * DefenseConfig.DAY_MS
        }
        val dayChanged = curIdx > state.clockMaxDayIndex
        state.clockMaxDayIndex = curIdx
        state.clockLastSyncEpochMs = now
        state.calendarYear = yearOf(curIdx)
        state.calendarDay = dayOf(curIdx)

        // ---- 经营产出：按流逝游戏日结算，封顶 3 天量 ----
        var gained = Resources.ZERO
        var elapsedDays = 0L
        if (state.lastProductionDayIndex < 0L) state.lastProductionDayIndex = curIdx
        if (curIdx > state.lastProductionDayIndex) {
            elapsedDays = curIdx - state.lastProductionDayIndex
            val settleDays = minOf(elapsedDays, DefenseConfig.OFFLINE_PRODUCTION_CAP_DAYS.toLong())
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

        // ---- 到期兽潮排队：锚点之后（含锚点当天）所有已到点、未守住、未在队列/未在打的节日 ----
        val newlyQueued = mutableListOf<FestivalInstance>()
        val firstYear = yearOf(state.clockAnchorDayIndex)
        val lastYear = yearOf(curIdx)
        for (year in firstYear..lastYear) {
            for (festival in DefenseConfig.FESTIVALS) {
                val inst = instance(state, festival, year)
                if (inst.triggerEpochMs > now) continue
                if (inst.dayIndex < state.clockAnchorDayIndex) continue
                if (inst.key in state.defendedKeys) continue
                if (inst.key in state.pendingDefenseKeys) continue
                if (inst.key == activeDefenseKey) continue
                state.pendingDefenseKeys.add(inst.key)
                newlyQueued.add(inst)
            }
        }
        if (newlyQueued.isNotEmpty()) {
            state.pendingDefenseKeys.sortBy { dayIndexOf(it / 100, it % 100) }
            newlyQueued.sortBy { it.dayIndex }
        }

        // ---- 下一场未发动兽潮：T-15 锁预算 + 征兆判定 ----
        val next = nextUpcoming(state, now, activeDefenseKey)
        if (next != null && now >= next.triggerEpochMs - DefenseConfig.OMEN_ENV_LEAD_MS) {
            lockBudget(state, next)
        }
        val omen = next?.let { omenOf(it, now) }

        return SyncResult(gained, elapsedDays, newlyQueued, omen, dayChanged, migrated)
    }

    /** 下一场尚未到点的兽潮（未守住、未排队、未在打）；跨年自动找下一年元宵 */
    fun nextUpcoming(state: PlayerState, now: Long, activeDefenseKey: Int = 0): FestivalInstance? {
        if (state.clockAnchorEpochMs == 0L) return null
        val curYear = yearOf(maxOf(rawDayIndexAt(state, now), state.clockMaxDayIndex))
        var best: FestivalInstance? = null
        for (year in (curYear - 1).coerceAtLeast(1)..curYear + 1) {
            for (festival in DefenseConfig.FESTIVALS) {
                val inst = instance(state, festival, year)
                if (inst.triggerEpochMs <= now) continue
                if (inst.key in state.defendedKeys) continue
                if (inst.key in state.pendingDefenseKeys) continue
                if (inst.key == activeDefenseKey) continue
                if (best == null || inst.triggerEpochMs < best.triggerEpochMs) best = inst
            }
        }
        return best
    }

    /**
     * 征兆窗口判定（纯函数，边界含左不含右）：
     * - 环境段：[trigger-15min, trigger-15min+持续时长)
     * - 地震段：[trigger-5min, trigger)
     * - 两段之间与过期后均为 null（过期征兆跳过，不补播）
     */
    fun omenOf(inst: FestivalInstance, now: Long): OmenState? {
        val trigger = inst.triggerEpochMs
        val envStart = trigger - DefenseConfig.OMEN_ENV_LEAD_MS
        val envEnd = envStart + inst.festival.omenEnvDurationMs
        val quakeStart = trigger - DefenseConfig.OMEN_QUAKE_LEAD_MS
        return when {
            now in envStart until envEnd -> OmenState(inst, OmenPhase.ENV, envStart)
            now in quakeStart until trigger -> OmenState(inst, OmenPhase.QUAKE, quakeStart)
            else -> null
        }
    }

    /** 地震抖屏间歇判定：每 [DefenseConfig.QUAKE_PERIOD_MS] 周期前段抖动 */
    fun quakeBurstActive(omen: OmenState, now: Long): Boolean {
        if (omen.phase != OmenPhase.QUAKE) return false
        val t = now - omen.phaseStartEpochMs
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

    /** 本场兽潮预算：优先用 T-15 锁定值；离线错过征兆则发动时按当时状态锁定 */
    fun budgetFor(state: PlayerState, inst: FestivalInstance): Float {
        if (state.lockedWaveKey == inst.key && state.lockedWaveBudget > 0f) {
            return state.lockedWaveBudget
        }
        lockBudget(state, inst)
        return state.lockedWaveBudget
    }

    /** 队列队首（下一场要打的兽潮），无则 null */
    fun peekQueue(state: PlayerState): FestivalInstance? =
        state.pendingDefenseKeys.firstOrNull()?.let { instanceOfKey(state, it) }

    /** 旧档/新档锚点初始化：以当前真实时间为锚点，保留当前日期/年份/已打节日 */
    private fun migrate(state: PlayerState, now: Long) {
        val idx = dayIndexOf(state.calendarYear, state.calendarDay)
        state.clockAnchorEpochMs = now
        state.clockAnchorDayIndex = idx
        state.clockMaxDayIndex = idx
        state.clockLastSyncEpochMs = now
        state.lastProductionDayIndex = idx
        if (state.lastDefendedKey != 0) state.defendedKeys.add(state.lastDefendedKey)
        // 迁移前已过去的节日不补打（手动推进版里跳过/打过的都算已过）；
        // 今天正逢节日且未打：触发时刻即锚点时刻，sync 会立即排队发动。
        for (year in 1..state.calendarYear) {
            for (festival in DefenseConfig.FESTIVALS) {
                if (dayIndexOf(year, festival.day) < idx) {
                    state.defendedKeys.add(defendedKey(year, festival.day))
                }
            }
        }
        // 旧档预兆日锁定预算迁移：锁定的是今天或明天的节日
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
    }

    /** 重开新局时钟重置：锚点 = 重开时刻、第 1 年正月初一，队列/已打/锁定清空 */
    fun resetForRestart(state: PlayerState, now: Long) {
        state.calendarYear = 1
        state.calendarDay = 1
        state.clockAnchorEpochMs = now
        state.clockAnchorDayIndex = 0L
        state.clockMaxDayIndex = 0L
        state.clockLastSyncEpochMs = now
        state.lastProductionDayIndex = 0L
        state.defendedKeys.clear()
        state.pendingDefenseKeys.clear()
        state.lastDefendedKey = 0
        state.lockedWaveBudget = 0f
        state.lockedWaveFestival = ""
        state.lockedWaveKey = 0
    }
}
