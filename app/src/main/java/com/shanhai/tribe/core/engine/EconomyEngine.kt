package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.config.TestMode
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.model.TrainingItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 经济引擎：资源产出、建造/升级、训练、养成、每日任务、成就。
 * 时间戳驱动，纯逻辑，UI 只需周期性调用 [tick]。
 *
 * 退出/后台时间暂停：小时产出只按前台在线时长累计，离线不产出；
 * 建造/升级/训练/异兽升级计时同样暂停。打开游戏/回到前台时先调用
 * [onResume] 把离线间隔从各计时时间戳中剔除，再 [tick]。
 * 每日任务仍按真实日历日期刷新（与游戏时钟无关）。
 */
object EconomyEngine {

    /**
     * 单次 tick 产出结算的时长封顶：离线间隔已由 [onResume] 剔除，
     * 这里只兜底前台卡顿/系统时钟跳变，避免一次结算出天量产出。
     */
    private const val TICK_ELAPSED_CAP_MS = 24L * 3600 * 1000

    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun todayStr(now: Long) = dayFormat.format(Date(now))

    /** 每小时总产量（只算已完成建造的资源建筑）；单位：资源/小时，见 GameConfig.producePerHour */
    fun productionPerHour(state: PlayerState): Resources {
        var jade = 0f
        var wood = 0f
        var dew = 0f
        for (b in state.buildings) {
            if (b.buildStartAt > 0) continue
            val cfg = GameConfig.buildingConfig(b.type)
            val perHour = cfg.producePerHour.getOrNull(b.level - 1) ?: 0
            when (cfg.produceType) {
                com.shanhai.tribe.core.model.ResourceType.JADE -> jade += perHour
                com.shanhai.tribe.core.model.ResourceType.WOOD -> wood += perHour
                com.shanhai.tribe.core.model.ResourceType.DEW -> dew += perHour
                null -> {}
            }
        }
        return Resources(jade.toInt(), wood.toInt(), dew.toInt())
    }

    /**
     * 小时产量换算的小数余数（按玉/木/露顺序）：tick 间隔 250ms 时单次产量不足 1，
     * 直接 toInt 会永远为 0，需跨 tick 累积；不落盘，重启最多损失 <1 单位。
     */
    private val carry = floatArrayOf(0f, 0f, 0f)

    private fun takeInt(value: Float, i: Int): Int {
        val sum = value + carry[i]
        val whole = sum.toInt()
        carry[i] = sum - whole
        return whole
    }

    /**
     * 打开游戏/回到前台时调用（在 [tick] 之前）：剔除离线/后台间隔，
     * 使小时产出与建造/训练等计时在退出期间暂停——
     * 把进行中的建造/升级开始时刻、训练完成时刻、异兽升级开始时刻
     * 整体后移离线间隔，剩余时长与退出瞬间一致；产出基准重置为现在，
     * 离线期间不产出。系统时钟倒流（间隔为负）时只重置基准、不回拨计时。
     */
    fun onResume(state: PlayerState, now: Long) {
        if (state.lastSeenAt == 0L) {
            state.lastSeenAt = now
            return
        }
        val gap = now - state.lastSeenAt
        if (gap > 0) {
            for (b in state.buildings) {
                if (b.buildStartAt > 0) b.buildStartAt += gap
            }
            state.trainingQueue = state.trainingQueue
                .map { it.copy(finishAt = it.finishAt + gap) }
                .toMutableList()
            for (bs in state.beasts) {
                if (bs.upgradeStartAt > 0) bs.upgradeStartAt += gap
            }
        }
        state.lastSeenAt = now
    }

    /**
     * 切后台/退出时调用（落盘之前）：把小时产出结算到暂停瞬间，
     * 使 [onResume] 测得的间隔恰为离线/后台时长，计时后移不重不漏。
     */
    fun onPause(state: PlayerState, now: Long) {
        if (state.lastSeenAt == 0L) {
            state.lastSeenAt = now
            return
        }
        settleProduction(state, now)
    }

    /** 小时产出结算到 [now]（产量单位 /小时，带小数余数累积） */
    private fun settleProduction(state: PlayerState, now: Long) {
        val elapsed = (now - state.lastSeenAt).coerceIn(0, TICK_ELAPSED_CAP_MS)
        if (elapsed <= 0) {
            if (now > state.lastSeenAt) state.lastSeenAt = now
            return
        }
        val perHour = productionPerHour(state)
        val hours = elapsed / 3_600_000f
        val gain = Resources(
            takeInt(perHour.jade * hours, 0),
            takeInt(perHour.wood * hours, 1),
            takeInt(perHour.dew * hours, 2)
        ).capAt(GameConfig.storageCap(state))
        if (gain.jade > 0 || gain.wood > 0 || gain.dew > 0) {
            state.resources = (state.resources + gain).capAt(GameConfig.storageCap(state))
            state.earnedTotal = state.earnedTotal + gain
            bumpTask(state, "collect_jade", gain.jade)
            bumpTask(state, "collect_wood", gain.wood)
            bumpTask(state, "collect_dew", gain.dew)
        }
        state.lastSeenAt = now
    }

    /** 主循环推进：前台在线产出、建造/升级/训练完成、每日刷新、成就检查 */
    fun tick(state: PlayerState, now: Long) {
        if (state.lastSeenAt == 0L) state.lastSeenAt = now
        if (now - state.lastSeenAt >= 1000) settleProduction(state, now)
        completeBuilds(state, now)
        completeTraining(state, now)
        completeBeastUpgrades(state, now)
        refreshDaily(state, now)
        checkAchievements(state)
    }

    private fun completeBuilds(state: PlayerState, now: Long) {
        for (b in state.buildings) {
            if (b.buildStartAt > 0 && now - b.buildStartAt >= b.buildDurationMs) {
                b.level += 1
                b.buildStartAt = 0
                b.buildDurationMs = 0
                b.popStartAt = now
                state.upgradesTotal += 1
                bumpTask(state, "upgrade_1", 1)
                bumpTask(state, "upgrade_2", 1)
            }
        }
    }

    private fun completeTraining(state: PlayerState, now: Long) {
        val done = state.trainingQueue.filter { it.finishAt <= now }
        if (done.isEmpty()) return
        state.trainingQueue.removeAll(done)
        for (t in done) {
            state.beast(t.type).count += 1
            state.trainedTotal += 1
            bumpTask(state, "train_1", 1)
            bumpTask(state, "train_2", 1)
        }
    }

    private fun completeBeastUpgrades(state: PlayerState, now: Long) {
        for (bs in state.beasts) {
            if (bs.upgradeStartAt > 0 && now - bs.upgradeStartAt >= bs.upgradeDurationMs) {
                bs.level += 1
                bs.upgradeStartAt = 0
                bs.upgradeDurationMs = 0
                state.beastUpgradesTotal += 1
            }
        }
    }

    private fun refreshDaily(state: PlayerState, now: Long) {
        val today = todayStr(now)
        if (state.dailyDate != today) {
            state.dailyDate = today
            state.dailyTaskIds = GameConfig.todayTaskIds(now / 86400000L).toMutableList()
            state.dailyProgress.clear()
            state.dailyClaimed.clear()
        }
    }

    // ---------------- 建造 / 升级 ----------------

    fun buildCost(type: BuildingType): Resources = GameConfig.buildingConfig(type).cost[0]

    /** 网格摆放合法性：边界内 + 不与其它建筑占格重叠（ignoreUid 用于移动自检） */
    fun canPlaceAt(state: PlayerState, type: BuildingType, gx: Int, gy: Int, ignoreUid: Int = -1): Boolean {
        val (fw, fh) = GameConfig.footprint(type)
        if (gx < 0 || gy < 0 || gx + fw > GameConfig.GRID_N || gy + fh > GameConfig.GRID_N) return false
        return state.buildings.none {
            it.uid != ignoreUid && it.placed() &&
                GameConfig.rectsOverlap(
                    gx, gy, fw, fh,
                    it.gridX, it.gridY, GameConfig.footprintOf(it).first, GameConfig.footprintOf(it).second
                )
        } && !ObstacleEngine.overlapsObstacle(state, gx, gy, fw, fh)
    }

    fun canBuild(state: PlayerState, type: BuildingType, gx: Int, gy: Int): Boolean =
        canPlaceAt(state, type, gx, gy) &&
            state.buildings.count { it.type == type } < GameConfig.buildingMaxCount(type, GameConfig.townHallLevel(state)) &&
            TestMode.canAfford(state, buildCost(type))

    /** 放置模式初始预览位：从岛中心螺旋向外找第一个可放空位，兜底岛中心 */
    fun placeableSpot(state: PlayerState, type: BuildingType): Pair<Int, Int> {
        val (fw, fh) = GameConfig.footprint(type)
        val c = GameConfig.GRID_N / 2
        for (r in 0..GameConfig.GRID_N) {
            for (dy in -r..r) for (dx in -r..r) {
                if (kotlin.math.max(kotlin.math.abs(dx), kotlin.math.abs(dy)) != r) continue
                val gx = c + dx - fw / 2
                val gy = c + dy - fh / 2
                if (canPlaceAt(state, type, gx, gy)) return gx to gy
            }
        }
        return (c - fw / 2) to (c - fh / 2)
    }

    fun startBuild(state: PlayerState, type: BuildingType, gx: Int, gy: Int, now: Long): Boolean {
        if (!canBuild(state, type, gx, gy)) return false
        val cfg = GameConfig.buildingConfig(type)
        TestMode.spend(state, buildCost(type))
        val duration = cfg.timeSec[0] * 1000L
        val (fw, fh) = GameConfig.footprint(type)
        state.buildings.add(BuildingState(
            uid = state.nextUid++, type = type, level = 0,
            gridX = gx, gridY = gy, footprintW = fw, footprintH = fh,
            buildStartAt = now, buildDurationMs = duration
        ))
        return true
    }

    fun upgradeCost(type: BuildingType, level: Int): Resources =
        GameConfig.buildingConfig(type).cost[level - 1]

    fun canUpgrade(state: PlayerState, b: BuildingState): Boolean {
        val cfg = GameConfig.buildingConfig(b.type)
        return b.buildStartAt == 0L && b.level < cfg.maxLevel &&
            TestMode.canAfford(state, upgradeCost(b.type, b.level))
    }

    fun startUpgrade(state: PlayerState, uid: Int, now: Long): Boolean {
        val b = state.buildings.firstOrNull { it.uid == uid } ?: return false
        if (!canUpgrade(state, b)) return false
        val cfg = GameConfig.buildingConfig(b.type)
        TestMode.spend(state, upgradeCost(b.type, b.level))
        b.buildStartAt = now
        b.buildDurationMs = cfg.timeSec[b.level - 1] * 1000L
        return true
    }

    // ---------------- 训练 / 养成 ----------------

    fun canTrain(state: PlayerState, type: BeastType): Boolean {
        val cfg = GameConfig.beastConfig(type)
        val bs = state.beast(type)
        return GameConfig.isBeastUnlocked(state, type) &&
            bs.upgradeStartAt == 0L &&
            // 训练产出进兽营：现存 + 队列预留不得超过兽营容量（满营/无兽营不可训练）
            GameConfig.campBeastTotal(state) + state.trainingQueue.size < GameConfig.campCapacity(state) &&
            state.trainingQueue.size < GameConfig.trainingQueueCap(state) &&
            (TestMode.enabled || state.resources.dew >= cfg.trainDew)
    }

    fun startTrain(state: PlayerState, type: BeastType, now: Long): Boolean {
        if (!canTrain(state, type)) return false
        val cfg = GameConfig.beastConfig(type)
        if (!TestMode.enabled) state.resources = state.resources.with(com.shanhai.tribe.core.model.ResourceType.DEW, state.resources.dew - cfg.trainDew)
        val duration = cfg.trainSec * 1000L
        state.trainingQueue.add(TrainingItem(type, now + duration, duration))
        return true
    }

    /**
     * 批量训练（fix7）：整批校验后一次性入队扣费——全部已解锁、兽营容量
     * （现存+队列+整批）与队列上限、灵露总额任一不满足整批拒绝不扣费。
     * 队列内顺序训练：完成时刻在现有队列尾部之后逐个顺延。
     */
    fun canTrainBatch(state: PlayerState, types: List<BeastType>): Boolean {
        if (types.isEmpty()) return false
        if (types.any { !GameConfig.isBeastUnlocked(state, it) || state.beast(it).upgradeStartAt != 0L }) return false
        if (GameConfig.campBeastTotal(state) + state.trainingQueue.size + types.size > GameConfig.campCapacity(state)) return false
        if (state.trainingQueue.size + types.size > GameConfig.trainingQueueCap(state)) return false
        val totalDew = types.sumOf { GameConfig.beastConfig(it).trainDew }
        return TestMode.enabled || state.resources.dew >= totalDew
    }

    fun startTrainBatch(state: PlayerState, types: List<BeastType>, now: Long): Boolean {
        if (!canTrainBatch(state, types)) return false
        val totalDew = types.sumOf { GameConfig.beastConfig(it).trainDew }
        if (!TestMode.enabled) state.resources = state.resources.with(
            com.shanhai.tribe.core.model.ResourceType.DEW, state.resources.dew - totalDew
        )
        var tail = maxOf(now, state.trainingQueue.maxOfOrNull { it.finishAt } ?: now)
        for (type in types) {
            val duration = GameConfig.beastConfig(type).trainSec * 1000L
            tail += duration
            state.trainingQueue.add(TrainingItem(type, tail, duration))
        }
        return true
    }

    fun canUpgradeBeast(state: PlayerState, type: BeastType): Boolean {
        val bs = state.beast(type)
        val cfg = GameConfig.beastConfig(type)
        return bs.level < cfg.maxLevel && bs.upgradeStartAt == 0L &&
            GameConfig.altarLevel(state) >= 1 &&
            TestMode.canAfford(state, GameConfig.beastUpgradeCost(bs.level))
    }

    fun startBeastUpgrade(state: PlayerState, type: BeastType, now: Long): Boolean {
        if (!canUpgradeBeast(state, type)) return false
        val bs = state.beast(type)
        TestMode.spend(state, GameConfig.beastUpgradeCost(bs.level))
        bs.upgradeStartAt = now
        bs.upgradeDurationMs = GameConfig.beastUpgradeTimeSec(bs.level) * 1000L
        return true
    }

    fun canEvolve(state: PlayerState, type: BeastType): Boolean {
        val bs = state.beast(type)
        val cfg = GameConfig.beastConfig(type)
        return bs.level >= cfg.maxLevel && bs.stars < cfg.maxStars &&
            bs.upgradeStartAt == 0L &&
            GameConfig.altarLevel(state) >= bs.stars + 1 &&
            TestMode.canAfford(state, GameConfig.evolutionCost(bs.stars))
    }

    fun evolve(state: PlayerState, type: BeastType): Boolean {
        if (!canEvolve(state, type)) return false
        val bs = state.beast(type)
        TestMode.spend(state, GameConfig.evolutionCost(bs.stars))
        bs.stars += 1
        bs.level = 1
        state.evolutionsTotal += 1
        return true
    }

    // ---------------- 加速 ----------------

    /** 加速花费：剩余时间每满 1 分钟收 [GameConfig.ACCEL_JADE_PER_MINUTE] 灵玉，至少 1 灵玉 */
    fun accelerateCost(remainingMs: Long): Resources =
        Resources(jade = ((remainingMs / 60_000L).toInt().coerceAtLeast(1)) * GameConfig.ACCEL_JADE_PER_MINUTE)

    fun accelerateBuild(state: PlayerState, uid: Int, now: Long): Boolean {
        val b = state.buildings.firstOrNull { it.uid == uid } ?: return false
        if (b.buildStartAt <= 0L) return false
        val remaining = (b.buildDurationMs - (now - b.buildStartAt)).coerceAtLeast(0L)
        val cost = accelerateCost(remaining)
        if (!TestMode.canAfford(state, cost)) return false
        TestMode.spend(state, cost)
        completeBuilds(state, now + remaining + 1)
        return true
    }

    fun accelerateTraining(state: PlayerState, index: Int, now: Long): Boolean {
        val t = state.trainingQueue.getOrNull(index) ?: return false
        val remaining = (t.finishAt - now).coerceAtLeast(0L)
        val cost = accelerateCost(remaining)
        if (!TestMode.canAfford(state, cost)) return false
        TestMode.spend(state, cost)
        completeTraining(state, now + remaining + 1)
        return true
    }

    fun accelerateBeastUpgrade(state: PlayerState, type: BeastType, now: Long): Boolean {
        val bs = state.beasts.firstOrNull { it.type == type } ?: return false
        if (bs.upgradeStartAt <= 0L) return false
        val remaining = (bs.upgradeDurationMs - (now - bs.upgradeStartAt)).coerceAtLeast(0L)
        val cost = accelerateCost(remaining)
        if (!TestMode.canAfford(state, cost)) return false
        TestMode.spend(state, cost)
        completeBeastUpgrades(state, now + remaining + 1)
        return true
    }

    // ---------------- 每日任务 / 成就 ----------------

    fun bumpTask(state: PlayerState, id: String, amount: Int) {
        if (id !in state.dailyTaskIds) return
        state.dailyProgress[id] = (state.dailyProgress[id] ?: 0) + amount
    }

    fun canClaimTask(state: PlayerState, id: String): Boolean {
        if (id !in state.dailyTaskIds || id in state.dailyClaimed) return false
        return (state.dailyProgress[id] ?: 0) >= GameConfig.dailyTask(id).target
    }

    fun claimTask(state: PlayerState, id: String): Resources {
        if (!canClaimTask(state, id)) return Resources.ZERO
        state.dailyClaimed.add(id)
        state.tasksDoneTotal += 1
        val reward = GameConfig.dailyTask(id).reward
        state.resources = state.resources + reward
        state.earnedTotal = state.earnedTotal + reward
        return reward
    }

    fun checkAchievements(state: PlayerState) {
        for (def in GameConfig.ACHIEVEMENTS) {
            if (def.id in state.achievements) continue
            if (def.predicate(state)) {
                state.achievements.add(def.id)
                state.resources = state.resources + def.reward
                state.earnedTotal = state.earnedTotal + def.reward
            }
        }
    }
}
